import fs from "node:fs";
import path from "node:path";

export const CANONICAL_STATUSES = Object.freeze([
  "Draft",
  "Ready for Review",
  "Awaiting Critic",
  "Changes Requested",
  "Approved",
  "In Progress",
  "Completed",
  "Superseded",
]);

export const CRITIC_TRIGGER_RE =
  /(AndroidManifest\.xml|AppDatabase|Migration|\.agents[\\/]|scripts[\\/](?:code-freeze-guard|verify-plan|verify-docs)\.m?js|data[\\/]remote[\\/](?:cookie|auth)|network_security_config|backup_rules|data_extraction_rules|BaseScraper|ScraperModule|TtsService|DownloadService|BackupRepository)/i;

const FULL_WRITE_TOOLS = new Set(["write_file", "write_to_file", "Write"]);
const CLOSED_STATUSES = new Set(["completed", "superseded"]);
const LOCKED_STATUSES = new Set(["approved", "in progress"]);
const FILE_ENTRY_RE = /^-\s+`\[(NEW|MODIFY|DELETE)\]`\s+`([^`]+)`/;
const UNSAFE_DECL_CHARS_RE = /[{}\*\?\s]/;

function normalizeLineEndings(text) {
  if (typeof text !== "string") return "";
  return text.replace(/\r\n/g, "\n").replace(/\r/g, "\n");
}

function stripBom(text) {
  if (typeof text !== "string") return "";
  return text.startsWith("\uFEFF") ? text.slice(1) : text;
}

export function parsePlanHeader(markdown) {
  const content = normalizeLineEndings(stripBom(String(markdown || "")));
  const lines = content.split("\n");

  let firstNonEmptyIdx = -1;
  for (let i = 0; i < lines.length; i += 1) {
    if (lines[i].trim() !== "") {
      firstNonEmptyIdx = i;
      break;
    }
  }

  if (firstNonEmptyIdx === -1 || !lines[firstNonEmptyIdx].startsWith("# ")) {
    return { status: null, statusLineIndex: null, h1LineIndex: null, headerBlock: null };
  }

  const h1LineIndex = firstNonEmptyIdx;
  let emptyLinesBetween = 0;
  let idx = h1LineIndex + 1;

  while (idx < lines.length && lines[idx].trim() === "") {
    emptyLinesBetween += 1;
    idx += 1;
  }

  if (emptyLinesBetween > 1 || idx >= lines.length) {
    return { status: null, statusLineIndex: null, h1LineIndex, headerBlock: null };
  }

  const firstMetaLine = lines[idx];
  let blockMode = null;
  if (firstMetaLine.startsWith(">")) {
    blockMode = "blockquote";
  } else if (firstMetaLine.startsWith("- ")) {
    blockMode = "bullet";
  } else {
    return { status: null, statusLineIndex: null, h1LineIndex, headerBlock: null };
  }

  const blockStart = idx;
  while (
    idx < lines.length &&
    (blockMode === "blockquote" ? lines[idx].startsWith(">") : lines[idx].startsWith("- "))
  ) {
    idx += 1;
  }
  const blockEnd = idx - 1;

  const statusRegex =
    blockMode === "blockquote"
      ? /^>\s*\*?\*?\s*(?:Trạng thái|Status)\s*\*?\*?\s*:\s*(.*?)$/i
      : /^-\s*\*?\*?\s*(?:Trạng thái|Status)\s*\*?\*?\s*:\s*(.*?)$/i;

  const statusMatches = [];
  for (let i = blockStart; i <= blockEnd; i += 1) {
    const match = statusRegex.exec(lines[i]);
    if (match) {
      const rawStatus = match[1].trim().replace(/^[*_`]+|[*_`]+$/g, "").trim();
      statusMatches.push({ index: i, rawStatus });
    }
  }

  if (statusMatches.length !== 1) {
    return { status: null, statusLineIndex: null, h1LineIndex, headerBlock: [blockStart, blockEnd] };
  }

  const matched = statusMatches[0];
  const canonicalMatch = CANONICAL_STATUSES.find(
    (s) => s.toLowerCase() === matched.rawStatus.toLowerCase(),
  );

  return {
    status: canonicalMatch || matched.rawStatus,
    statusLineIndex: matched.index,
    h1LineIndex,
    headerBlock: [blockStart, blockEnd],
  };
}

export function lastNonBlankLine(markdown) {
  const lines = normalizeLineEndings(stripBom(String(markdown || ""))).split("\n");
  for (let i = lines.length - 1; i >= 0; i -= 1) {
    const trimmed = lines[i].trim();
    if (trimmed !== "") return trimmed;
  }
  return "";
}

export function isUnlocking(markdown) {
  const header = parsePlanHeader(markdown);
  if (!header.status || header.status.toLowerCase() !== "approved") {
    return false;
  }
  return lastNonBlankLine(markdown) === "[PLAN_APPROVED]";
}

export function isClosed(markdown) {
  const header = parsePlanHeader(markdown);
  return Boolean(header.status && CLOSED_STATUSES.has(header.status.toLowerCase()));
}

export function parseTechnicalPlanFilesWithDiagnostics(markdown) {
  const lines = normalizeLineEndings(stripBom(String(markdown || ""))).split("\n");
  let fenceChar = null;
  let fenceLen = 0;
  let inTechnicalPlan = false;
  const files = [];
  const invalidEntries = [];

  for (const line of lines) {
    if (fenceChar === null) {
      const open = line.match(/^\s*(`{3,}|~{3,})(.*)$/);
      if (open) {
        const seq = open[1];
        if (!(seq[0] === "`" && open[2].includes("`"))) {
          fenceChar = seq[0];
          fenceLen = seq.length;
          continue;
        }
      }
    } else {
      const closeRe = new RegExp(`^\\s*${fenceChar}{${fenceLen},}\\s*$`);
      if (closeRe.test(line)) {
        fenceChar = null;
        fenceLen = 0;
      }
      continue;
    }

    if (!inTechnicalPlan) {
      if (/^##\s+Technical Plan\b/.test(line)) {
        inTechnicalPlan = true;
      }
      continue;
    }

    if (/^##\s+/.test(line)) {
      break;
    }

    const match = line.match(FILE_ENTRY_RE);
    if (!match) continue;

    const rawEntry = match[2].trim().replace(/\\/g, "/");
    if (
      !rawEntry ||
      UNSAFE_DECL_CHARS_RE.test(rawEntry) ||
      rawEntry.includes("..") ||
      rawEntry.startsWith("/") ||
      /^[a-zA-Z]:/.test(rawEntry)
    ) {
      invalidEntries.push(rawEntry);
      continue;
    }

    const normEntry = path.posix.normalize(rawEntry).replace(/^\.\//, "");
    if (
      !normEntry ||
      normEntry === "." ||
      normEntry === ".." ||
      normEntry.startsWith("../") ||
      path.posix.isAbsolute(normEntry)
    ) {
      invalidEntries.push(rawEntry);
      continue;
    }

    files.push(normEntry);
  }

  return { files, invalidEntries };
}

export function parseTechnicalPlanFiles(markdown) {
  return parseTechnicalPlanFilesWithDiagnostics(markdown).files;
}

export function containsPreApprovedMarkers(content) {
  const text = String(content || "");
  return (
    /\[PLAN_APPROVED\]/.test(text) ||
    /^(?:[-*>]\s*)*\*?\*?\s*(?:Status|Trạng thái)\s*\*?\*?\s*:\s*[*_`]*\s*(?:Approved|In Progress)\b/im.test(text) ||
    /\b(?:Status|Trạng thái)\b[\s*:`]*(?:Approved|In Progress)\b/i.test(text) ||
    /^\s*(?:Approved|In Progress)\s*$/im.test(text) ||
    /(?:^|[:*`])\s*(?:Approved|In Progress)\b/im.test(text)
  );
}

function hasExplicitApprovalSyntax(text) {
  const raw = String(text || "");
  return (
    /\[PLAN_APPROVED\]/.test(raw) ||
    /^(?:[-*>]\s*)*\*?\*?\s*(?:Status|Trạng thái)\s*\*?\*?\s*:\s*[*_`]*\s*(?:Approved|In Progress)\b/im.test(raw) ||
    /\b(?:Status|Trạng thái)\b[\s*:`]*(?:Approved|In Progress)\b/i.test(raw)
  );
}

function extractCriticTail(markdown) {
  const text = normalizeLineEndings(stripBom(String(markdown || "")));
  const awaitingMatches = [...text.matchAll(/\[AWAITING_CRITIC\]/gi)];
  if (awaitingMatches.length > 0) {
    const last = awaitingMatches[awaitingMatches.length - 1];
    return text.slice(last.index + last[0].length);
  }
  const auditMatches = [...text.matchAll(/^###\s+Audit Run\b.*$/gim)];
  if (auditMatches.length > 0) {
    const last = auditMatches[auditMatches.length - 1];
    return text.slice(last.index);
  }
  return "";
}

function simulatePlanEdit({ toolName, targetText, replacementText, fullContent, chunks, diskContent }) {
  const disk = normalizeLineEndings(stripBom(String(diskContent || "")));

  if (FULL_WRITE_TOOLS.has(toolName)) {
    const after = normalizeLineEndings(stripBom(String(fullContent ?? replacementText ?? "")));
    return { ok: true, afterContent: after, chunkCount: 0, singleLineEditIndex: null };
  }

  let normalizedChunks = [];
  if (Array.isArray(chunks) && chunks.length > 0) {
    normalizedChunks = chunks.map((c) => ({
      target: normalizeLineEndings(String(c?.targetContent ?? c?.TargetContent ?? c?.Target ?? c?.old_string ?? "")),
      replacement: normalizeLineEndings(
        String(c?.replacementContent ?? c?.ReplacementContent ?? c?.Replacement ?? c?.new_string ?? ""),
      ),
    }));
  } else if (typeof targetText === "string" && targetText.length > 0) {
    normalizedChunks = [
      {
        target: normalizeLineEndings(targetText),
        replacement: normalizeLineEndings(String(replacementText ?? "")),
      },
    ];
  } else {
    return { ok: false, afterContent: null, chunkCount: 0, singleLineEditIndex: null };
  }

  let current = disk;
  let singleLineEditIndex = null;

  for (let idx = 0; idx < normalizedChunks.length; idx += 1) {
    const { target, replacement } = normalizedChunks[idx];
    if (!target) {
      return { ok: false, afterContent: null, chunkCount: normalizedChunks.length, singleLineEditIndex: null };
    }
    const firstPos = current.indexOf(target);
    if (firstPos === -1) {
      return { ok: false, afterContent: null, chunkCount: normalizedChunks.length, singleLineEditIndex: null };
    }
    const secondPos = current.indexOf(target, firstPos + target.length);
    if (secondPos !== -1 && normalizedChunks.length === 1) {
      // Ambiguous multi-occurrence replace — cannot treat as a single-line header edit.
      current = current.split(target).join(replacement);
      singleLineEditIndex = -1;
      continue;
    }

    if (normalizedChunks.length === 1 && !target.includes("\n") && !replacement.includes("\n")) {
      singleLineEditIndex = current.slice(0, firstPos).split("\n").length - 1;
    }

    current = current.slice(0, firstPos) + replacement + current.slice(firstPos + target.length);
  }

  return {
    ok: true,
    afterContent: current,
    chunkCount: normalizedChunks.length,
    singleLineEditIndex,
  };
}

export function checkPlanWriteGuard({
  toolName = "",
  targetText = "",
  replacementText = "",
  fullContent,
  chunks,
  diskContent = "",
} = {}) {
  const disk = normalizeLineEndings(stripBom(String(diskContent || "")));
  const beforeHeader = parsePlanHeader(disk);
  const beforeStatus = beforeHeader.status ? beforeHeader.status.toLowerCase() : null;
  const beforeClosed = isClosed(disk);

  const sim = simulatePlanEdit({ toolName, targetText, replacementText, fullContent, chunks, diskContent: disk });

  // 1. Approved / In Progress plans are strictly locked except 1-chunk status header close -> Completed/Superseded.
  if (beforeStatus && LOCKED_STATUSES.has(beforeStatus)) {
    if (!FULL_WRITE_TOOLS.has(toolName) && sim.ok && sim.chunkCount === 1) {
      const beforeLines = disk.split("\n");
      const afterLines = sim.afterContent.split("\n");
      const afterHeader = parsePlanHeader(sim.afterContent);
      const afterStatus = afterHeader.status ? afterHeader.status.toLowerCase() : null;
      if (
        beforeLines.length === afterLines.length &&
        afterHeader.statusLineIndex === beforeHeader.statusLineIndex &&
        afterStatus &&
        CLOSED_STATUSES.has(afterStatus)
      ) {
        const beforeWithoutHeader = beforeLines.filter((_, i) => i !== beforeHeader.statusLineIndex).join("\n");
        const afterWithoutHeader = afterLines.filter((_, i) => i !== afterHeader.statusLineIndex).join("\n");
        if (beforeWithoutHeader === afterWithoutHeader) {
          return { decision: "allow", code: null, reason: "Closing approved plan status header" };
        }
      }
    }
    return {
      decision: "ask",
      code: "APPROVED_PLAN_LOCKED",
      reason:
        "[APPROVED_PLAN_LOCKED] Approved plan body is locked; only a single-chunk edit changing the header status line to Completed or Superseded is allowed.",
    };
  }

  // 2. Closed plans (Completed / Superseded) cannot be edited or reopened without User confirmation.
  if (beforeClosed) {
    return {
      decision: "ask",
      code: "PLAN_REOPEN",
      reason: "[PLAN_REOPEN] Editing or reopening a Completed/Superseded plan requires User confirmation.",
    };
  }

  const writtenText =
    fullContent !== undefined
      ? String(fullContent)
      : Array.isArray(chunks) && chunks.length > 0
        ? chunks.map((c) => String(c?.replacementContent ?? c?.ReplacementContent ?? c?.Replacement ?? c?.new_string ?? "")).join("\n")
        : String(replacementText ?? "");

  // Fallback when edit could not be simulated onto disk (e.g., partial payload or unfound target).
  if (!sim.ok) {
    if (containsPreApprovedMarkers(writtenText)) {
      return {
        decision: "ask",
        code: "PRE_APPROVED_GUARD",
        reason: "Single-Step Pre-Approved Guard: plan approval requires User confirmation.",
      };
    }
    if (
      disk.trim().length > 0 &&
      /^(?:[-*>]\s*)*\*?\*?\s*(?:Status|Trạng thái)\s*\*?\*?\s*:\s*[*_`]*\s*(?:Completed|Superseded)\b/im.test(writtenText)
    ) {
      return {
        decision: "ask",
        code: "CLOSE_BLOCKING_PLAN",
        reason: "[CLOSE_BLOCKING_PLAN] Closing an unapproved/open plan requires User confirmation.",
      };
    }
    return { decision: "allow", code: null, reason: "Plan draft/review edit allowed" };
  }

  const afterContent = sim.afterContent;
  const afterHeader = parsePlanHeader(afterContent);
  const afterStatus = afterHeader.status ? afterHeader.status.toLowerCase() : null;
  const beforeTag = lastNonBlankLine(disk) === "[PLAN_APPROVED]";
  const afterTag = lastNonBlankLine(afterContent) === "[PLAN_APPROVED]";

  // 3. Cannot self-close an open/blocking plan into Completed/Superseded.
  if (disk.trim().length > 0 && afterStatus && CLOSED_STATUSES.has(afterStatus)) {
    return {
      decision: "ask",
      code: "CLOSE_BLOCKING_PLAN",
      reason: "[CLOSE_BLOCKING_PLAN] Closing an unapproved/open plan requires User confirmation.",
    };
  }

  // 4. Detect approval attempts (Approved, In Progress, [PLAN_APPROVED]) and gate Critic Pass.
  const isAttemptingApproval =
    afterStatus === "approved" ||
    afterStatus === "in progress" ||
    (!beforeTag && afterTag) ||
    hasExplicitApprovalSyntax(writtenText);

  if (isAttemptingApproval) {
    const criticTail = extractCriticTail(afterContent);
    const hasCriticAgree = /^CRITIC_VERDICT:\s*AGREE\b/im.test(criticTail);

    if (CRITIC_TRIGGER_RE.test(afterContent) && beforeStatus !== "awaiting critic" && !hasCriticAgree) {
      return {
        decision: "ask",
        code: "CRITIC_PASS_REQUIRED",
        reason:
          "[CRITIC_PASS_REQUIRED] High-risk plan requires Independent Critic Pass (Awaiting Critic -> fresh @reviewer CRITIC_VERDICT: AGREE) before approval.",
        simulatedContent: afterContent,
      };
    }

    if (beforeStatus === "awaiting critic" && !hasCriticAgree) {
      return {
        decision: "ask",
        code: "CRITIC_VERDICT_MISSING",
        reason:
          "[CRITIC_VERDICT_MISSING] Plan is Awaiting Critic but no CRITIC_VERDICT: AGREE was found after the last [AWAITING_CRITIC] marker.",
        simulatedContent: afterContent,
      };
    }

    return {
      decision: "ask",
      code: "PRE_APPROVED_GUARD",
      reason: "Single-Step Pre-Approved Guard: plan approval requires User confirmation.",
      simulatedContent: afterContent,
    };
  }

  return { decision: "allow", code: null, reason: "Open plan draft/review edit allowed" };
}

export function getLatestPlanState(repoRoot) {
  const plansDir = path.join(repoRoot || process.cwd(), "docs", "plans");
  if (!fs.existsSync(plansDir)) {
    return {
      status: "frozen",
      allowedFiles: new Set(),
      activePlans: [],
      blockingPlans: [],
      reason: "No docs/plans directory",
    };
  }

  const activeDir = path.join(plansDir, "active");
  const activeEntries = fs.existsSync(activeDir)
    ? fs
        .readdirSync(activeDir)
        .filter((f) => {
          const lower = f.toLowerCase();
          return lower.endsWith(".md") && lower !== "readme.md" && lower !== "index.md";
        })
        .sort()
    : [];

  const scanDir = activeEntries.length > 0 ? activeDir : plansDir;
  const planFiles =
    activeEntries.length > 0
      ? activeEntries
      : fs
          .readdirSync(plansDir)
          .filter((f) => {
            const lower = f.toLowerCase();
            return lower.endsWith(".md") && lower !== "readme.md" && lower !== "index.md";
          })
          .sort();

  if (planFiles.length === 0) {
    return {
      status: "frozen",
      allowedFiles: new Set(),
      activePlans: [],
      blockingPlans: [],
      reason: "No plan files",
    };
  }

  const allowedFiles = new Set();
  const activePlans = [];
  const blockingPlans = [];

  for (const fileName of planFiles) {
    const content = fs.readFileSync(path.join(scanDir, fileName), "utf8");
    if (isClosed(content)) {
      continue;
    }

    if (isUnlocking(content)) {
      activePlans.push(fileName);
      for (const declared of parseTechnicalPlanFiles(content)) {
        allowedFiles.add(declared);
      }
      continue;
    }

    const header = parsePlanHeader(content);
    let reason = "[HEADER_MISSING]";
    if (header.status) {
      reason =
        header.status.toLowerCase() === "approved"
          ? "[TAG_NOT_LAST]"
          : `[STATUS_NOT_UNLOCKING:${header.status}]`;
    }
    blockingPlans.push({ name: fileName, reason });
  }

  if (blockingPlans.length > 0) {
    return {
      status: "frozen",
      allowedFiles: new Set(),
      activePlans,
      blockingPlans,
      reason: `Blocking plan(s): ${blockingPlans.map((b) => `${b.name} (${b.reason})`).join(", ")}`,
    };
  }

  if (activePlans.length === 0) {
    return {
      status: "frozen",
      allowedFiles: new Set(),
      activePlans: [],
      blockingPlans: [],
      reason: "All plans are Completed or Superseded",
    };
  }

  return {
    status: "approved",
    allowedFiles,
    activePlans,
    blockingPlans: [],
    reason: `Approved plan(s): ${activePlans.join(", ")}`,
  };
}
