import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";
import {
  GRADLE_BAT_UNSAFE_VALUE_RE,
  GRADLE_SAFE_FLAG_RE,
  GRADLE_VALUE_FLAGS,
  tokenizeCommand,
} from "../command-policy.js";
import { isPathOutsideRepo, isSecretPath, normalizeRepoPath, resolveRealPath } from "../guard-paths.js";
import { markConversationDirty, markConversationVerified } from "./verify-state.js";

const REPO_ROOT = path.resolve(fileURLToPath(import.meta.url), "..", "..", "..", "..");
const EDIT_TOOLS = new Set([
  "write_to_file",
  "replace_file_content",
  "multi_replace_file_content",
  "write_file",
  "edit_file",
  "Write",
  "Edit",
  "MultiEdit",
]);

const DLP_PATTERNS = [
  ["Google API key", /AIzaSy[0-9A-Za-z_-]{20,}/],
  ["Anthropic API key", /sk-ant-[0-9A-Za-z_-]{16,}/],
  ["Private key block", /-----BEGIN (?:[A-Z0-9 ]+ )?PRIVATE KEY-----/],
];

const FULL_VERIFY_TASKS = new Set([
  "compileDebugKotlin",
  "testDebugUnitTest",
  "assembleDebug",
  "lint",
  "lintDebug",
]);
const ALLOWED_VERIFY_TASKS = new Set([
  ...FULL_VERIFY_TASKS,
  "ktlintCheck",
  "compileDebugUnitTestKotlin",
]);

function stripKotlinCommentsAndStrings(code) {
  return code
    .replace(/\/\*[\s\S]*?\*\//g, (m) => m.replace(/[^\n]/g, " "))
    .replace(/\/\/[^\r\n]*/g, "")
    .replace(/"(?:\\.|[^"\\\r\n])*"/g, '""');
}

export function scanKotlinContent(relPath, content) {
  const norm = String(relPath).replace(/\\/g, "/");
  if (!content || typeof content !== "string") return [];
  const violations = [];
  const lines = content.split(/\r?\n/);
  for (let i = 0; i < lines.length; i += 1) {
    for (const [label, re] of DLP_PATTERNS) {
      if (re.test(lines[i])) {
        violations.push({ rule: "DLP_SECRET", line: i + 1, message: `Potential ${label} detected (value redacted)` });
      }
    }
  }
  if (!norm.endsWith(".kt") || !norm.includes("/src/main/")) return violations;
  const cleanedLines = stripKotlinCommentsAndStrings(content).split(/\r?\n/);
  for (let i = 0; i < cleanedLines.length; i += 1) {
    const l = cleanedLines[i];
    if (/!!/.test(l)) {
      violations.push({ rule: "NO_DOUBLE_BANG", line: i + 1, message: "Non-null assertion '!!' is banned in src/main/" });
    }
    if (/\bGlobalScope\b/.test(l)) {
      violations.push({ rule: "NO_GLOBAL_SCOPE", line: i + 1, message: "GlobalScope is banned in src/main/" });
    }
    if (/\brunBlocking\s*[({]/.test(l)) {
      violations.push({ rule: "NO_RUN_BLOCKING", line: i + 1, message: "runBlocking is banned in src/main/" });
    }
  }
  return violations;
}

function splitTopLevelSemicolonsStrict(command) {
  const segments = [];
  let current = "";
  let inDouble = false;
  let inSingle = false;

  for (let i = 0; i < command.length; i += 1) {
    const ch = command[i];
    if (ch === '"' && !inSingle) {
      inDouble = !inDouble;
      current += ch;
    } else if (ch === "'" && !inDouble) {
      inSingle = !inSingle;
      current += ch;
    } else if (ch === ";" && !inDouble && !inSingle) {
      const seg = current.trim();
      if (seg) segments.push(seg);
      current = "";
    } else {
      current += ch;
    }
  }

  if (inDouble || inSingle) return null;
  const tail = current.trim();
  if (tail) segments.push(tail);
  return segments;
}

export function isVerificationCommand(rawCommand) {
  if (typeof rawCommand !== "string") return false;
  if (/[\r\n\u0085\u2028\u2029\u0000]/.test(rawCommand)) return false;
  if (/[^\t\x20-\x7E]/.test(rawCommand)) return false;
  const trimmed = rawCommand.trim();
  if (!trimmed || /[|<>&`]|\$\(|@\(/.test(trimmed)) return false;

  const segments = splitTopLevelSemicolonsStrict(trimmed);
  if (!segments || segments.length === 0) return false;
  const last = segments[segments.length - 1];
  const tokens = tokenizeCommand(last);
  if (!tokens || tokens.length < 2 || tokens[0].quoted) return false;

  const exe = tokens[0].text.replace(/\\/g, "/").replace(/^\.\//, "").toLowerCase();
  if (exe !== "gradlew" && exe !== "gradlew.bat") return false;

  let sawFullVerifyTask = false;
  for (let i = 1; i < tokens.length; i += 1) {
    if (tokens[i].quoted) return false;
    const token = tokens[i].text;
    if (token.startsWith("-")) {
      if (!GRADLE_SAFE_FLAG_RE.test(token)) return false;
      if (GRADLE_VALUE_FLAGS.has(token)) {
        i += 1;
        if (i >= tokens.length) return false;
        const val = tokens[i].text.trim();
        if (!val || val.startsWith("-") || GRADLE_BAT_UNSAFE_VALUE_RE.test(val)) return false;
      }
      continue;
    }
    const taskName = token.replace(/^(?::?[\w-]+)*:/, "");
    if (!ALLOWED_VERIFY_TASKS.has(taskName)) return false;
    if (FULL_VERIFY_TASKS.has(taskName)) sawFullVerifyTask = true;
  }
  return sawFullVerifyTask;
}

export function runPostToolUseHook(rawStdin, options = {}) {
  try {
    if (!rawStdin || !rawStdin.trim()) return { stdout: "{}", exitCode: 0 };
    const root = JSON.parse(rawStdin);
    if (root.error) return { stdout: "{}", exitCode: 0 };
    const toolCall = root.toolCall && typeof root.toolCall === "object" ? root.toolCall : null;
    const toolName = toolCall?.name ?? root.tool_name;
    const args = toolCall?.args ?? root.tool_input ?? {};
    const convId = root.conversationId ?? root.conversation_id;
    const artifactDir = root.artifactDirectoryPath ?? root.artifact_directory_path;

    if (toolName === "run_command") {
      const cmd = args.CommandLine ?? args.Command ?? args.command;
      if (isVerificationCommand(cmd)) markConversationVerified(artifactDir, convId, options);
      return { stdout: "{}", exitCode: 0 };
    }
    const targetFile = args.TargetFile ?? args.AbsolutePath ?? args.Path ?? args.file_path ?? args.path;
    if (!toolName || !EDIT_TOOLS.has(toolName) || typeof targetFile !== "string") {
      return { stdout: "{}", exitCode: 0 };
    }
    const repoRoot = options.repoRoot ?? REPO_ROOT;
    const rel = normalizeRepoPath(targetFile, repoRoot);
    if (isPathOutsideRepo(rel) || isSecretPath(targetFile) || isSecretPath(rel)) {
      return { stdout: "{}", exitCode: 0 };
    }
    if (!rel.startsWith("app/src/main/")) return { stdout: "{}", exitCode: 0 };

    markConversationDirty(artifactDir, convId, rel, options);
    const abs = resolveRealPath(targetFile, repoRoot);
    const stat = fs.statSync(abs);
    if (!stat.isFile() || stat.size > 512 * 1024) return { stdout: "{}", exitCode: 0 };
    const violations = scanKotlinContent(rel, fs.readFileSync(abs, "utf8"));
    if (violations.length === 0) return { stdout: "{}", exitCode: 0 };
    const lines = [
      `Edit saved on ${rel}, but PostToolUse sensor flagged ${violations.length} issue(s):`,
      ...violations.slice(0, 18).map((v) => `- ${v.rule} L${v.line}: ${v.message}`),
    ];
    return { stdout: JSON.stringify({ overwriteResult: lines.join("\n") }), exitCode: 0 };
  } catch {
    return { stdout: "{}", exitCode: 0 };
  }
}

const isMain = process.argv[1] && path.resolve(process.argv[1]) === fileURLToPath(import.meta.url);
if (isMain) {
  let raw = "";
  try {
    raw = fs.readFileSync(0, "utf8");
  } catch {
    raw = "";
  }
  const res = runPostToolUseHook(raw);
  process.stdout.write(res.stdout);
  process.exitCode = res.exitCode;
}
