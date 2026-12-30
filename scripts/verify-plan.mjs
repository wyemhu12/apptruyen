import fs from "node:fs";
import path from "node:path";
import { pathToFileURL } from "node:url";
import {
  CRITIC_TRIGGER_RE,
  parsePlanHeader,
  parseTechnicalPlanFilesWithDiagnostics,
} from "../.agents/scripts/plan-scope.js";

const CLOSED_PLAN_STATUSES = new Set(["completed", "superseded"]);

export const REQUIRED_SECTIONS = Object.freeze([
  "Out of Scope",
  "Skills Loaded & Applied",
  "Assumptions & Dependencies",
  "Verified Versions",
  "Technical Plan",
  "Verification Plan",
  "Test Contract",
]);

export function checkTestContractInvariants(markdown, criticRequired = false, options = {}) {
  const text = String(markdown || "");
  const headerStatus = options.status !== undefined ? options.status : parsePlanHeader(text).status;
  if (!criticRequired) {
    return { status: "INFO", code: null, message: "Non-Tier-2 plan; invariants check informational." };
  }
  if (headerStatus && CLOSED_PLAN_STATUSES.has(String(headerStatus).toLowerCase())) {
    return { status: "INFO", code: null, message: "Closed plan; invariants warning skipped." };
  }

  const lines = text.replace(/\r\n/g, "\n").replace(/\r/g, "\n").split("\n");
  let fenceChar = null;
  let fenceLen = 0;
  let inTestContract = false;
  const bodyLines = [];

  for (const line of lines) {
    if (fenceChar === null) {
      const open = line.match(/^\s*(`{3,}|~{3,})(.*)$/);
      if (open) {
        const seq = open[1];
        if (!(seq[0] === "`" && open[2].includes("`"))) {
          fenceChar = seq[0];
          fenceLen = seq.length;
          if (inTestContract) bodyLines.push(line);
          continue;
        }
      }
    } else {
      const closeRe = new RegExp(`^\\s*${fenceChar}{${fenceLen},}\\s*$`);
      if (closeRe.test(line)) {
        fenceChar = null;
        fenceLen = 0;
      }
      if (inTestContract) bodyLines.push(line);
      continue;
    }

    if (!inTestContract) {
      if (/^##\s+Test Contract\b/.test(line)) {
        inTestContract = true;
      }
      continue;
    }

    if (/^##\s+/.test(line)) {
      break;
    }
    bodyLines.push(line);
  }

  const body = bodyLines.join("\n");
  const hasRequires = /\brequires\b/i.test(body);
  const hasEnsures = /\bensures\b/i.test(body);
  if (hasRequires && hasEnsures) {
    return { status: "PASS", code: null, message: "Test Contract defines requires and ensures invariants." };
  }
  const missing = [!hasRequires && "requires", !hasEnsures && "ensures"].filter(Boolean);
  return {
    status: "WARN",
    code: "MISSING_INVARIANTS",
    message: `Tier 2 plan ## Test Contract is missing invariant keyword(s): ${missing.join(", ")}`,
  };
}

export function verifyPlanContent(markdown) {
  const text = String(markdown || "");
  const errors = [];

  for (const heading of REQUIRED_SECTIONS) {
    const escaped = heading.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
    const re = new RegExp(`^##\\s+${escaped}\\b`, "m");
    if (!re.test(text)) {
      errors.push(`Missing required section: ## ${heading}`);
    }
  }

  const { files, invalidEntries } = parseTechnicalPlanFilesWithDiagnostics(text);
  for (const invalid of invalidEntries) {
    errors.push(`Invalid file declaration in Technical Plan (must be a single concrete relative path): ${invalid}`);
  }
  if (files.length === 0) {
    errors.push("Technical Plan must declare at least one valid `- `[NEW|MODIFY|DELETE]` `<path>`` bullet");
  }

  const criticRequired = CRITIC_TRIGGER_RE.test(text);
  const invariantsCheck = checkTestContractInvariants(text, criticRequired);
  const warnings = invariantsCheck.status === "WARN" ? [invariantsCheck.message] : [];
  return { ok: errors.length === 0, errors, warnings, criticRequired, invariantsCheck };
}

if (process.argv[1] && import.meta.url === pathToFileURL(path.resolve(process.argv[1])).href) {
  const planPath = process.argv[2];
  if (!planPath || !fs.existsSync(planPath) || !fs.statSync(planPath).isFile()) {
    console.error("Usage: node scripts/verify-plan.mjs <plan-markdown-path>");
    process.exit(1);
  }
  const result = verifyPlanContent(fs.readFileSync(planPath, "utf8"));
  console.log(`CRITIC_REQUIRED ${result.criticRequired ? "yes" : "no"}`);
  for (const warning of result.warnings) {
    console.warn(`WARN [${result.invariantsCheck.code}]: ${warning}`);
  }
  if (!result.ok) {
    for (const err of result.errors) console.error(`ERROR: ${err}`);
    process.exit(1);
  }
  console.log("PLAN_VERIFIED OK");
}
