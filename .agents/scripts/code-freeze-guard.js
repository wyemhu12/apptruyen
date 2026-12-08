import fs from "node:fs";
import path from "node:path";
import { pathToFileURL } from "node:url";
import {
  assessTestIntegrity,
  getSensitiveCategory,
  hasUnsafeWindowsPathQuirks,
  isAntigravityArtifact,
  isDocsOrArtifactPath,
  isFastTrackEligible,
  isGeminiInternalPath,
  isInsideArtifactRoot,
  isPathOutsideRepo,
  isSecretPath,
  normalizeRepoPath,
  resolveRealPath,
  toPosix,
} from "./guard-paths.js";
import { evaluateCommand } from "./command-policy.js";
import { checkPlanWriteGuard, getLatestPlanState } from "./plan-scope.js";

const READ_TOOLS = new Set(["read_file", "view_file", "Read"]);
const FULL_WRITE_TOOLS = new Set(["write_file", "write_to_file", "Write"]);
const FAST_TRACK_TOOLS = new Set(["edit_file", "replace_file_content", "Edit"]);
const WRITE_TOOLS = new Set([
  "write_file",
  "write_to_file",
  "Write",
  "edit_file",
  "replace_file_content",
  "Edit",
  "multi_replace_file_content",
  "MultiEdit",
]);

function unwrapJsonString(value) {
  if (typeof value !== "string" || value.length < 2 || !value.startsWith('"') || !value.endsWith('"')) {
    return value;
  }
  try {
    const decoded = JSON.parse(value);
    return typeof decoded === "string" ? decoded : value;
  } catch {
    return value;
  }
}

function extractTargetPath(input) {
  const raw =
    input?.Path ??
    input?.path ??
    input?.TargetFile ??
    input?.AbsolutePath ??
    input?.file_path ??
    input?.target_file ??
    "";
  return typeof raw === "string" ? unwrapJsonString(raw) : "";
}

function extractChunks(input) {
  const rawList = Array.isArray(input?.ReplacementChunks)
    ? input.ReplacementChunks
    : Array.isArray(input?.Edits)
      ? input.Edits
      : Array.isArray(input?.edits)
        ? input.edits
        : null;
  if (!rawList || rawList.length === 0) return null;

  return rawList
    .filter((item) => item && typeof item === "object")
    .map((item) => ({
      targetContent: String(item.TargetContent ?? item.target_content ?? item.Target ?? item.target ?? item.old_string ?? ""),
      replacementContent: String(
        item.ReplacementContent ?? item.replacement_content ?? item.Replacement ?? item.replacement ?? item.new_string ?? item.content ?? "",
      ),
    }));
}

function extractTargetText(input, chunks) {
  if (chunks && chunks.length > 0) {
    return chunks.map((c) => c.targetContent).join("\n");
  }
  const raw =
    input?.Target ??
    input?.target ??
    input?.TargetContent ??
    input?.target_content ??
    input?.old_string ??
    input?.old_content;
  return typeof raw === "string" ? raw : "";
}

function extractWrittenContent(input, chunks) {
  if (chunks && chunks.length > 0) {
    return chunks.map((c) => c.replacementContent).join("\n");
  }
  const raw =
    input?.CodeContent ??
    input?.Content ??
    input?.content ??
    input?.Replacement ??
    input?.replacement ??
    input?.ReplacementContent ??
    input?.replacement_content ??
    input?.new_string ??
    input?.new_content;
  return typeof raw === "string" ? raw : "";
}

function countLines(text) {
  if (!text) return 0;
  return String(text).split(/\r?\n/).length;
}

function countOccurrences(haystack, needle) {
  if (!needle) return 0;
  let count = 0;
  let pos = 0;
  while (true) {
    const idx = haystack.indexOf(needle, pos);
    if (idx === -1) break;
    count += 1;
    pos = idx + needle.length;
  }
  return count;
}

function evaluatePathSecurity(rawTarget, toolName, repoRoot) {
  const isRead = READ_TOOLS.has(toolName);
  const trimmed = String(rawTarget || "").trim();
  if (!trimmed) {
    return { blocked: { decision: "ask", reason: `Missing target path for ${toolName} (fail-closed)` } };
  }

  if (hasUnsafeWindowsPathQuirks(rawTarget)) {
    return {
      blocked: {
        decision: "ask",
        reason: `Unsafe Windows path syntax rejected (fail-closed): ${rawTarget}`,
      },
    };
  }

  const realAbs = resolveRealPath(trimmed, repoRoot);
  const rel = normalizeRepoPath(trimmed, repoRoot);
  const rawPosix = toPosix(trimmed);
  const realPosix = toPosix(realAbs);

  // Strict Order Step 4: genuine secrets ALWAYS denied (including inside ARTIFACT_ROOT & outside repo).
  if (isSecretPath(rawPosix) || isSecretPath(realPosix) || isSecretPath(rel)) {
    return {
      blocked: {
        decision: "deny",
        reason: `Blocked ${isRead ? "reading" : "writing"} secret path: ${rawTarget}`,
      },
    };
  }

  // Strict Order Step 5: valid artifacts inside fixed ARTIFACT_ROOT (~/.gemini/antigravity/brain).
  if (isInsideArtifactRoot(realAbs)) {
    if (isRead) {
      return { blocked: { decision: "allow", reason: "Antigravity artifact read allowed" } };
    }
    if (isAntigravityArtifact(realAbs, { forWrite: true })) {
      return { blocked: { decision: "allow", reason: "Antigravity artifact write allowed" } };
    }
    return {
      blocked: {
        decision: "ask",
        reason: `Disallowed or executable file inside artifact directory: ${rawTarget}`,
      },
    };
  }

  // Strict Order Step 6: internal .gemini/** paths (in repo or outside ARTIFACT_ROOT) ALWAYS denied.
  if (isGeminiInternalPath(rel) || isGeminiInternalPath(realPosix) || isGeminiInternalPath(rawPosix)) {
    return {
      blocked: {
        decision: "deny",
        reason: `Blocked ${isRead ? "reading" : "writing"} internal .gemini path: ${rawTarget}`,
      },
    };
  }

  // Strict Order Step 7: any other path escaping repoRoot requires explicit User approval.
  if (isPathOutsideRepo(rel)) {
    return {
      blocked: {
        decision: "ask",
        reason: `${isRead ? "Read" : "Write"} path outside repository requires approval: ${rawTarget}`,
      },
    };
  }

  return { blocked: null, realAbs, rel };
}

export function evaluateToolEvent(event, repoRoot = process.cwd()) {
  const toolName = String(event?.toolCall?.name || event?.tool_name || "");
  const input =
    (event?.toolCall?.args && typeof event.toolCall.args === "object" ? event.toolCall.args : null) ||
    (event?.tool_input && typeof event.tool_input === "object" ? event.tool_input : null) ||
    {};

  if (READ_TOOLS.has(toolName)) {
    const rawTarget = extractTargetPath(input);
    const check = evaluatePathSecurity(rawTarget, toolName, repoRoot);
    if (check.blocked) return check.blocked;
    return { decision: "allow", reason: "Safe read operation" };
  }

  const planState = getLatestPlanState(repoRoot);
  const isPlanApproved = planState.status === "approved";

  if (toolName === "run_command") {
    const cmd = unwrapJsonString(input?.CommandLine ?? input?.command ?? input?.command_line ?? input?.Command ?? "");
    return evaluateCommand(cmd, { isPlanApproved, repoRoot });
  }

  if (WRITE_TOOLS.has(toolName)) {
    const rawTarget = extractTargetPath(input);
    const check = evaluatePathSecurity(rawTarget, toolName, repoRoot);
    if (check.blocked) return check.blocked;

    const { realAbs, rel } = check;
    const chunks = extractChunks(input);
    const targetText = extractTargetText(input, chunks);
    const content = extractWrittenContent(input, chunks);

    // Plans under docs/plans/*.md (excluding README.md) go through plan-scope write guard.
    if (/^docs\/plans\/.+\.md$/i.test(rel) && rel.toLowerCase() !== "docs/plans/readme.md") {
      let diskContent = "";
      if (fs.existsSync(realAbs) && fs.statSync(realAbs).isFile()) {
        diskContent = fs.readFileSync(realAbs, "utf8");
      }
      const guard = checkPlanWriteGuard({
        toolName,
        targetText,
        replacementText: content,
        fullContent: FULL_WRITE_TOOLS.has(toolName) ? content : undefined,
        chunks,
        diskContent,
      });
      return { decision: guard.decision, reason: guard.reason };
    }

    // Documentation markdown files inside docs/**/*.md remain writable during freeze.
    if (isDocsOrArtifactPath(rel)) {
      return { decision: "allow", reason: "Documentation markdown allowed" };
    }

    // Non-.md files inside docs/ are always blocked pending approval.
    if (/^docs\//i.test(rel)) {
      return {
        decision: "ask",
        reason: `Only .md files are allowed inside unfrozen documentation paths: ${rel}`,
      };
    }

    const sensitive = getSensitiveCategory(rel);
    if (sensitive === "test_integrity") {
      let oldContent = targetText || undefined;
      if (FULL_WRITE_TOOLS.has(toolName) && fs.existsSync(realAbs) && fs.statSync(realAbs).isFile()) {
        try {
          oldContent = fs.readFileSync(realAbs, "utf8");
        } catch {
          oldContent = undefined;
        }
      }
      const newContent = content || undefined;
      const signals = assessTestIntegrity(oldContent, newContent);
      return {
        decision: "ask",
        reason: [
          `Sensitive category (test_integrity) always requires approval: ${rel}`,
          `Signals: ${signals.length > 0 ? signals.join("; ") : "none detected"}`,
        ].join("\n"),
      };
    }

    if (sensitive) {
      return {
        decision: "ask",
        reason: `Sensitive category (${sensitive}) always requires approval: ${rel}`,
      };
    }

    if (isPlanApproved && planState.allowedFiles.has(rel)) {
      return { decision: "allow", reason: `Declared in approved Technical Plan: ${rel}` };
    }

    if (FAST_TRACK_TOOLS.has(toolName) && !chunks) {
      const allowMultiple = Boolean(
        input?.AllowMultiple || input?.allowMultiple || input?.replace_all || input?.ReplaceAll,
      );
      let matchCount = 0;
      if (targetText && fs.existsSync(realAbs) && fs.statSync(realAbs).isFile()) {
        try {
          const disk = fs.readFileSync(realAbs, "utf8").replace(/\r\n/g, "\n");
          matchCount = countOccurrences(disk, targetText.replace(/\r\n/g, "\n"));
        } catch {
          matchCount = 0;
        }
      }
      const changedLines = Math.max(countLines(targetText), countLines(content));
      if (isFastTrackEligible(rel, targetText, content, changedLines, { allowMultiple, matchCount })) {
        return { decision: "allow", reason: `Fast-Track pure UI/strings edit (${changedLines} lines)` };
      }
    }

    return {
      decision: "ask",
      reason: isPlanApproved
        ? `File not declared in approved Technical Plan: ${rel}`
        : `Code Freeze active (${planState.reason}): ${rel}`,
    };
  }

  return { decision: "allow", reason: "Non-guarded tool" };
}

export async function runCli(stdin = process.stdin, stdout = process.stdout, repoRoot) {
  let raw = "";
  try {
    for await (const chunk of stdin) raw += chunk;
    const stripped = raw.replace(/^\uFEFF/, "").trim();
    let event = {};
    if (stripped) {
      try {
        event = JSON.parse(stripped);
      } catch {
        stdout.write(
          JSON.stringify({
            decision: "force_ask",
            reason: "[PAYLOAD_UNREADABLE] Code Freeze Guard: invalid hook payload JSON — failing closed.",
          }),
        );
        return;
      }
    }
    const resolvedRoot =
      repoRoot !== undefined
        ? repoRoot
        : (typeof event?.workspacePaths?.[0] === "string" && event.workspacePaths[0].trim()) ||
          (typeof event?.cwd === "string" && event.cwd.trim()) ||
          process.cwd();
    const result = evaluateToolEvent(event, resolvedRoot);
    stdout.write(JSON.stringify(result));
  } catch (err) {
    const msg = err instanceof Error ? err.message : String(err);
    stdout.write(JSON.stringify({ decision: "force_ask", reason: `[GUARD_ERROR] ${msg}` }));
  }
}

if (process.argv[1] && import.meta.url === pathToFileURL(path.resolve(process.argv[1])).href) {
  const eventFlagIdx = process.argv.indexOf("--event");
  const eventMode = eventFlagIdx !== -1 ? process.argv[eventFlagIdx + 1] : null;
  if (eventMode === "post") {
    process.stdout.write("{}");
    process.exit(0);
  }
  await runCli();
}
