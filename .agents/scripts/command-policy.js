import fs from "node:fs";
import path from "node:path";
import { hasUnsafeWindowsPathQuirks, isSecretPath, resolveRealPath, toPosix } from "./guard-paths.js";

export const ACTIVE_SOURCE_HOSTS = Object.freeze([
  "sstruyen.pics",
  "api.sstruyen.pics",
  "file.sstruyen.pics",
  "wikicv.org",
]);

export const CURL_URL_RE = new RegExp(
  `^https://(${ACTIVE_SOURCE_HOSTS.map((h) => h.replace(/\./g, "\\.")).join("|")})(?:/[A-Za-z0-9._~/?=%-]*)?$`,
);

export const GRADLE_VERIFY_TASKS = new Set([
  "compileDebugKotlin",
  "compileDebugUnitTestKotlin",
  "ktlintCheck",
  "lint",
  "lintDebug",
  "testDebugUnitTest",
  "assembleDebug",
  "dependencies",
  "dependencyInsight",
  "tasks",
]);

export const GRADLE_POST_APPROVAL_TASKS = new Set(["ktlintFormat", "clean", "installDebug"]);
export const GRADLE_ALWAYS_ASK_TASKS = new Set(["assembleRelease", "bundleRelease"]);

export const GRADLE_SAFE_FLAG_RE =
  /^(?:--info|--stacktrace|--no-daemon|--offline|--console=plain|--rerun-tasks|--continue|--tests|--configuration|--dependency|-q|--quiet|--warning-mode=\w+)$/;

export const GRADLE_VALUE_FLAGS = new Set(["--tests", "--configuration", "--dependency"]);
export const GRADLE_BAT_UNSAFE_VALUE_RE = /[\^%!,]/;
const ALL_KNOWN_GRADLE_TASKS = new Set([
  ...GRADLE_VERIFY_TASKS,
  ...GRADLE_POST_APPROVAL_TASKS,
  ...GRADLE_ALWAYS_ASK_TASKS,
  "build",
  "check",
  "assemble",
  "bundle",
  "publish",
  "uninstallDebug",
  "uninstallRelease",
  "installRelease",
  "testReleaseUnitTest",
  "connectedDebugAndroidTest",
]);

const GIT_READONLY_SUBCOMMANDS = new Set(["status", "diff", "log", "show", "blame", "branch", "rev-parse", "grep", "ls-files"]);
const GIT_BRANCH_READONLY_FLAGS = new Set([
  "--list",
  "-l",
  "-a",
  "--all",
  "-r",
  "--remotes",
  "-v",
  "-vv",
  "--show-current",
]);
const GIT_REV_PARSE_FLAGS = new Set([
  "--abbrev-ref",
  "--short",
  "--show-toplevel",
  "--is-inside-work-tree",
  "--verify",
  "HEAD",
]);
const GIT_SAFE_FLAGS_RE =
  /^--(?:stat|shortstat|numstat|oneline|name-only|name-status|cached|staged|patch|no-color|graph|decorate|all|short|branch|porcelain(?:=v[12])?|(?:format|pretty)=(?:oneline|short|medium|full|fuller|reference|raw)|max-count=\d+|since=\S+|until=\S+|author=\S+|grep=\S+|follow)$|^-p$|^-w$|^-U\d+$|^-n\d*$|^-\d+$|^--$/;

const NETWORK_COMMANDS = new Set([
  "curl",
  "wget",
  "invoke-webrequest",
  "iwr",
  "invoke-restmethod",
  "irm",
  "start-bitstransfer",
]);

const SAFE_SUFFIXES = [
  /\s*\|\s*Select-String\s+(?:-Pattern\s+)?"[\x20\x21\x23\x25-\x5F\x61-\x7E]*"(?:\s+-(?:Context\s+\d+|SimpleMatch|CaseSensitive))*\s*$/,
  /\s*\|\s*Select-Object\s+-(?:First|Last)\s+\d+\s*$/,
  /\s*\|\s*Tee-Object\s+-FilePath\s+build[\\/][\w.-]+\.txt\s*$/,
  /\s+2>&1\s*$/,
];

const SHELL_ESCAPE_HATCHES_RE = /&&|\|\||[;|&<>`]|\$\(|@\(|>>?|\btee\b|\bOut-File\b|\bSet-Content\b|\bAdd-Content\b/i;
const MUTATING_FLAGS_RE = /--fix\b|--write\b|--force\b|--output\b|(?:^|\s)-i\b/;
const SECRET_REFERENCE_RE =
  /keystore|\.jks\b|local\.properties|(?:^|[\s\\/:"',=;-])\.env(?:\b|\.)|printenv|\benv:|Get-ChildItem\s+env|\.ssh\b|\.claude\b|git-credentials|\.gradle[\\/]gradle\.properties|hkcu:|hklm:|\.android\b|adbkey|\.config[\\/]gh\b|\bgoogle-services\.json\b|\bid_(?:rsa|ed25519|ecdsa|dsa)\b/i;

const RESERVED_DEVICE_RE = /^(?:nul|con|prn|aux|com[1-9]|lpt[1-9])(?:\..*)?$/i;
const READ_CMDLETS = new Set([
  "get-content",
  "get-childitem",
  "select-string",
  "test-path",
  "get-item",
  "resolve-path",
]);

function tokenReferencesSecret(tok) {
  if (isSecretPath(tok)) return true;
  return String(tok)
    .split(/[:=,]/)
    .some((part) => {
      const trimmed = part.trim();
      return Boolean(trimmed) && isSecretPath(trimmed);
    });
}

export function stripSafeSuffixes(command) {
  let current = command;
  let changed = true;
  while (changed) {
    changed = false;
    for (const suffix of SAFE_SUFFIXES) {
      const next = current.replace(suffix, "");
      if (next !== current) {
        current = next.trim();
        changed = true;
      }
    }
  }
  return current;
}

function splitTopLevelSemicolons(command) {
  const segments = [];
  let current = "";
  let inDoubleQuote = false;

  for (let i = 0; i < command.length; i += 1) {
    const ch = command[i];
    if (ch === '"') {
      inDoubleQuote = !inDoubleQuote;
      current += ch;
    } else if (ch === ";" && !inDoubleQuote) {
      const trimmed = current.trim();
      if (trimmed) segments.push(trimmed);
      current = "";
    } else {
      current += ch;
    }
  }

  if (inDoubleQuote) return null;
  const tail = current.trim();
  if (tail) segments.push(tail);
  return segments;
}

export function tokenizeCommand(command) {
  const rawTokens = [];
  let i = 0;
  const len = command.length;

  while (i < len) {
    while (i < len && (command[i] === " " || command[i] === "\t")) {
      i += 1;
    }
    if (i >= len) break;

    if (command[i] === '"') {
      const start = i;
      i += 1;
      let closed = false;
      while (i < len) {
        if (command[i] === '"') {
          closed = true;
          i += 1;
          break;
        }
        if (command[i] === "$" || command[i] === "`") {
          return null;
        }
        i += 1;
      }
      if (!closed) return null;
      if (i < len && command[i] !== " " && command[i] !== "\t") {
        return null;
      }
      const inner = command.slice(start + 1, i - 1);
      if (!/^[\x20-\x7E]*$/.test(inner)) return null;
      rawTokens.push({ text: inner, quoted: true });
    } else {
      const start = i;
      while (i < len && command[i] !== " " && command[i] !== "\t") {
        if (command[i] === '"' || command[i] === "'") {
          return null;
        }
        i += 1;
      }
      const token = command.slice(start, i);
      if (token.startsWith("https://")) {
        if (!/^[A-Za-z0-9_./\\:=+?%~-]+$/.test(token)) return null;
      } else if (!/^[A-Za-z0-9_./\\:=+*-]+$/.test(token)) {
        return null;
      }
      rawTokens.push({ text: token, quoted: false });
    }
  }

  return rawTokens;
}

function isSafeRepoOperand(raw, repoRoot, { rejectColon = true, rejectTilde = false } = {}) {
  if (typeof raw !== "string" || !raw) return false;
  if (hasUnsafeWindowsPathQuirks(raw) || /^[A-Za-z]:(?![\\/])/.test(raw)) return false;
  if (rejectTilde ? /[*?[\]~$]/.test(raw) : /[*?[\]$]/.test(raw)) return false;
  if (rejectColon && raw.includes(":")) return false;
  if (!rejectColon && /^[A-Za-z]{2,}:/.test(raw)) return false;
  if (raw === "/dev/null") return false;
  if (raw.startsWith("\\\\") || raw.startsWith("//") || raw.startsWith("\\\\?\\")) return false;

  const segments = toPosix(raw).split("/");
  for (const seg of segments) {
    if (RESERVED_DEVICE_RE.test(seg)) return false;
  }

  const rootResolved = fs.existsSync(repoRoot) ? fs.realpathSync.native(path.resolve(repoRoot)) : path.resolve(repoRoot);
  const realTarget = resolveRealPath(toPosix(raw), rootResolved);
  const rel = toPosix(path.relative(rootResolved, realTarget));

  if (rel === ".." || rel.startsWith("../") || path.isAbsolute(rel) || /^[a-zA-Z]:/.test(rel)) {
    return false;
  }

  if (isSecretPath(rel)) {
    return false;
  }

  return true;
}

function isSafeGitOperand(raw, repoRoot) {
  return isSafeRepoOperand(raw, repoRoot, { rejectColon: true, rejectTilde: false });
}

function isSafeReadPath(raw, repoRoot) {
  return isSafeRepoOperand(raw, repoRoot, { rejectColon: false, rejectTilde: true });
}

function evaluateGradle(tokens, isPlanApproved) {
  if (!tokens || tokens.length < 2) return null;
  const exe = toPosix(tokens[0].text).replace(/^\.\//, "").toLowerCase();
  if (exe !== "gradlew" && exe !== "gradlew.bat") return null;
  if (tokens[0].quoted) {
    return { decision: "ask", reason: "Quoted Gradle executable is not allowed" };
  }

  let sawTask = false;
  let needsPostApproval = false;

  for (let i = 1; i < tokens.length; i += 1) {
    if (tokens[i].quoted) {
      return { decision: "ask", reason: `Quoted Gradle argument is not allowed: ${tokens[i].text}` };
    }
    const token = tokens[i].text;
    if (token.startsWith("-")) {
      if (!GRADLE_SAFE_FLAG_RE.test(token)) {
        return { decision: "ask", reason: `Non-whitelisted Gradle flag: ${token}` };
      }
      if (GRADLE_VALUE_FLAGS.has(token)) {
        i += 1;
        if (i >= tokens.length) {
          return { decision: "ask", reason: `Missing value for Gradle flag ${token}` };
        }
        const val = tokens[i].text.trim();
        if (!val || val.startsWith("-") || GRADLE_BAT_UNSAFE_VALUE_RE.test(val)) {
          return { decision: "ask", reason: `Invalid flag value after ${token}: ${tokens[i].text}` };
        }
        const normalizedAsTask = val.replace(/^(?::?[\w-]+)*:/, "");
        if (ALL_KNOWN_GRADLE_TASKS.has(normalizedAsTask)) {
          return { decision: "ask", reason: `Gradle task name not allowed as ${token} argument: ${val}` };
        }
      }
      continue;
    }

    const taskName = token.replace(/^(?::?[\w-]+)*:/, "");
    if (GRADLE_ALWAYS_ASK_TASKS.has(taskName)) {
      return { decision: "ask", reason: `Release Gradle task requires explicit User approval: ${taskName}` };
    }
    if (GRADLE_VERIFY_TASKS.has(taskName)) {
      sawTask = true;
      continue;
    }
    if (GRADLE_POST_APPROVAL_TASKS.has(taskName)) {
      sawTask = true;
      needsPostApproval = true;
      continue;
    }
    return { decision: "ask", reason: `Non-whitelisted Gradle task: ${token}` };
  }

  if (!sawTask) {
    return { decision: "ask", reason: "No Gradle task specified" };
  }
  if (needsPostApproval && !isPlanApproved) {
    return { decision: "ask", reason: "Post-approval Gradle task requires [PLAN_APPROVED]" };
  }
  return { decision: "allow", reason: "Whitelisted Gradle command" };
}

function isGitReadOnly(tokens, repoRoot) {
  if (!tokens || tokens.length < 2) return false;
  if (tokens[0].text.toLowerCase() !== "git") return false;
  const sub = tokens[1].text.toLowerCase();
  if (!GIT_READONLY_SUBCOMMANDS.has(sub)) return false;

  if (sub === "branch") {
    return tokens.slice(2).every((t) => !t.quoted && GIT_BRANCH_READONLY_FLAGS.has(t.text));
  }

  if (sub === "rev-parse") {
    return tokens.slice(2).every((t) => !t.quoted && GIT_REV_PARSE_FLAGS.has(t.text));
  }

  let sawDoubleDash = false;
  for (let i = 2; i < tokens.length; i += 1) {
    const token = tokens[i].text;
    if (!sawDoubleDash && token.startsWith("-")) {
      if (token === "--") {
        sawDoubleDash = true;
        continue;
      }
      if (token === "-n" && i + 1 < tokens.length && /^\d+$/.test(tokens[i + 1].text)) {
        i += 1;
        continue;
      }
      if (!GIT_SAFE_FLAGS_RE.test(token)) {
        return false;
      }
    } else if (!isSafeGitOperand(token, repoRoot)) {
      return false;
    }
  }
  return true;
}

function isAllowedNodeCommand(tokens) {
  if (!tokens || tokens.length < 2) return false;
  if (tokens[0].text.toLowerCase() !== "node") return false;

  if (tokens[1].text === "--test") {
    if (tokens.length < 3) return false;
    return tokens.slice(2).every((t) => {
      if (t.quoted) return false;
      const target = toPosix(t.text);
      return (
        !target.includes("..") &&
        /^\.agents\/scripts\/(?:hooks\/)?[a-z0-9*._-]+\.test\.js$/i.test(target)
      );
    });
  }

  const scriptPath = toPosix(tokens[1].text);
  if (scriptPath === "scripts/verify-docs.mjs") {
    return tokens.length === 2;
  }

  if (scriptPath === "scripts/sync-plans-index.mjs") {
    return tokens.length === 2 || (tokens.length === 3 && tokens[2].text === "--check");
  }

  if (scriptPath === "scripts/verify-plan.mjs") {
    if (tokens.length !== 3) return false;
    const planArg = toPosix(tokens[2].text);
    return (
      !planArg.includes("..") &&
      !planArg.includes("*") &&
      /^docs\/plans\/(?:active\/)?[a-z0-9._-]+\.md$/i.test(planArg)
    );
  }

  return false;
}

function isReadCmdlet(tokens, repoRoot) {
  if (!tokens || tokens.length === 0 || tokens[0].quoted) return false;
  const cmd = tokens[0].text.toLowerCase();
  if (!READ_CMDLETS.has(cmd)) return false;

  let sawPattern = false;
  let sawPath = false;

  for (let i = 1; i < tokens.length; i += 1) {
    const t = tokens[i];
    const text = t.text;
    if (!t.quoted && text.startsWith("-")) {
      const flag = text.toLowerCase();
      if (flag === "-path" || flag === "-literalpath") {
        i += 1;
        if (i >= tokens.length || !isSafeReadPath(tokens[i].text, repoRoot)) return false;
        sawPath = true;
        continue;
      }
      if (flag === "-totalcount" || flag === "-tail" || flag === "-depth" || flag === "-context") {
        i += 1;
        if (i >= tokens.length || !/^\d+$/.test(tokens[i].text)) return false;
        continue;
      }
      if (flag === "-filter") {
        i += 1;
        if (i >= tokens.length || /[/\\]/.test(tokens[i].text) || tokens[i].text.includes("..")) return false;
        continue;
      }
      if (flag === "-pattern") {
        if (cmd !== "select-string") return false;
        i += 1;
        if (i >= tokens.length) return false;
        sawPattern = true;
        continue;
      }
      if (
        ["-raw", "-recurse", "-file", "-directory", "-name", "-simplematch", "-casesensitive"].includes(flag)
      ) {
        continue;
      }
      if (flag === "-encoding" && i + 1 < tokens.length && tokens[i + 1].text.toLowerCase() === "utf8") {
        i += 1;
        continue;
      }
      return false;
    }
    if (cmd === "select-string" && !sawPattern) {
      sawPattern = true;
      continue;
    }
    if (!isSafeReadPath(text, repoRoot)) {
      return false;
    }
    sawPath = true;
  }
  if (cmd === "select-string" && !sawPath) return false;
  return true;
}

function isReadOnlyCurl(tokens) {
  if (!tokens || tokens.length < 3) return false;
  if (tokens[0].text.toLowerCase() !== "curl.exe") return false;
  if (tokens[1].text !== "-q") return false;

  let sawUrl = false;
  for (let i = 2; i < tokens.length; i += 1) {
    const token = tokens[i];
    if (token.quoted) return false;
    const text = token.text;

    if (/^-[sSI]+$/.test(text) || text === "--compressed") {
      continue;
    }
    if (text === "--max-time" || text === "-m") {
      i += 1;
      if (i >= tokens.length || !/^\d{1,3}$/.test(tokens[i].text) || tokens[i].quoted) return false;
      continue;
    }
    if (text === "-A" || text === "--user-agent") {
      i += 1;
      if (i >= tokens.length || !tokens[i].quoted || !/^[A-Za-z0-9 ./():,_+-]{1,200}$/.test(tokens[i].text)) {
        return false;
      }
      continue;
    }
    if (CURL_URL_RE.test(text)) {
      if (sawUrl) return false;
      sawUrl = true;
      continue;
    }
    return false;
  }

  return sawUrl;
}

export function evaluateCommand(commandLine, { isPlanApproved = false, repoRoot = process.cwd() } = {}) {
  const rawCommand = String(commandLine || "");
  if (!rawCommand.trim()) {
    return { decision: "ask", reason: "Empty command" };
  }

  if (/[\r\n\u0085\u2028\u2029\u0000]/.test(rawCommand)) {
    return { decision: "ask", reason: "Command contains newline or control characters" };
  }

  const nonAsciiMatch = /[^\t\x20-\x7E]/.exec(rawCommand);
  if (nonAsciiMatch) {
    const hex = nonAsciiMatch[0].charCodeAt(0).toString(16).toUpperCase().padStart(4, "0");
    return {
      decision: "ask",
      reason: `[NON_ASCII_COMMAND] Non-ASCII character U+${hex} at index ${nonAsciiMatch.index} cannot be parsed safely in PowerShell 5.1`,
    };
  }

  const command = rawCommand.trim();
  if (SECRET_REFERENCE_RE.test(command)) {
    return { decision: "deny", reason: `Command references signing material or secrets: ${command}` };
  }

  const segments = splitTopLevelSemicolons(command);
  if (!segments || segments.length === 0) {
    return { decision: "ask", reason: "Unbalanced quotes in command" };
  }

  if (segments.length > 1) {
    for (const seg of segments) {
      const dec = evaluateCommand(seg, { isPlanApproved, repoRoot });
      if (dec.decision !== "allow") {
        return dec;
      }
    }
    return { decision: "allow", reason: "All PowerShell command segments are whitelisted" };
  }

  const single = segments[0];
  const firstWord = single.trimStart().split(/[ \t]+/)[0].toLowerCase();
  const baseCmd = firstWord.replace(/\.exe$/, "");

  if (baseCmd === "curl") {
    if (firstWord === "curl.exe") {
      const base = stripSafeSuffixes(single);
      if (SHELL_ESCAPE_HATCHES_RE.test(base) || MUTATING_FLAGS_RE.test(base)) {
        return { decision: "ask", reason: "[CURL_NOT_ALLOWED] Shell escape or mutating flag in curl command" };
      }
      const tokens = tokenizeCommand(base);
      if (tokens && isReadOnlyCurl(tokens)) {
        return { decision: "allow", reason: "Read-only curl.exe to active story source host" };
      }
      return {
        decision: "ask",
        reason: "[CURL_NOT_ALLOWED] Only curl.exe -q to active story source hosts is auto-allowed",
      };
    }
    return {
      decision: "ask",
      reason: "[NETWORK_COMMAND] Network command requires approval; use curl.exe -q to an active source host",
    };
  }

  if (NETWORK_COMMANDS.has(baseCmd)) {
    return {
      decision: "ask",
      reason: "[NETWORK_COMMAND] Network command requires User approval",
    };
  }

  const base = stripSafeSuffixes(single);
  if (SHELL_ESCAPE_HATCHES_RE.test(base) || MUTATING_FLAGS_RE.test(base)) {
    return { decision: "ask", reason: "Command contains redirection, chaining, or a mutating flag" };
  }

  const tokens = tokenizeCommand(base);
  if (!tokens || tokens.length === 0) {
    return { decision: "ask", reason: "Command could not be safely tokenized" };
  }

  for (const tok of tokens) {
    if (tokenReferencesSecret(tok.text)) {
      return { decision: "deny", reason: `Command references secret path: ${tok.text}` };
    }
  }

  const gradleDecision = evaluateGradle(tokens, isPlanApproved);
  if (gradleDecision !== null) {
    return gradleDecision;
  }

  if (isGitReadOnly(tokens, repoRoot)) {
    return { decision: "allow", reason: `Read-only git ${tokens[1].text}` };
  }

  if (isAllowedNodeCommand(tokens)) {
    return { decision: "allow", reason: "Whitelisted Node governance verification command" };
  }

  if (isReadCmdlet(tokens, repoRoot)) {
    return { decision: "allow", reason: `Read-only PowerShell cmdlet ${tokens[0].text}` };
  }

  return { decision: "ask", reason: `Command outside read-only/verify allowlist: ${tokens[0].text}` };
}
