import fs from "node:fs";
import path from "node:path";
import { pathToFileURL } from "node:url";
import {
  CRITIC_TRIGGER_RE,
  parseTechnicalPlanFilesWithDiagnostics,
} from "../.agents/scripts/plan-scope.js";

export const REQUIRED_SECTIONS = Object.freeze([
  "Out of Scope",
  "Skills Loaded & Applied",
  "Assumptions & Dependencies",
  "Verified Versions",
  "Technical Plan",
  "Verification Plan",
  "Test Contract",
]);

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
  return { ok: errors.length === 0, errors, criticRequired };
}

if (process.argv[1] && import.meta.url === pathToFileURL(path.resolve(process.argv[1])).href) {
  const planPath = process.argv[2];
  if (!planPath || !fs.existsSync(planPath) || !fs.statSync(planPath).isFile()) {
    console.error("Usage: node scripts/verify-plan.mjs <plan-markdown-path>");
    process.exit(1);
  }
  const result = verifyPlanContent(fs.readFileSync(planPath, "utf8"));
  console.log(`CRITIC_REQUIRED ${result.criticRequired ? "yes" : "no"}`);
  if (!result.ok) {
    for (const err of result.errors) console.error(`ERROR: ${err}`);
    process.exit(1);
  }
  console.log("PLAN_VERIFIED OK");
}
