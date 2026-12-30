import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";

const REPO_ROOT = path.resolve(fileURLToPath(import.meta.url), "..", "..", "..", "..");
export const STALE_APPROVED_DAYS = 3;
const MS_PER_DAY = 86_400_000;
const DATED_PLAN_RE = /^(\d{4}-\d{2}-\d{2})-.+\.md$/i;
const STATUS_RE = /^\s*(?:[-*>]\s*)?\*{0,2}(?:Status|Trạng thái)\*{0,2}\s*:\s*\*{0,2}([^\r\n*]+?)\*{0,2}\s*$/i;

export function parsePlanStatus(head) {
  if (typeof head !== "string" || !head) return "Unknown";
  for (const line of head.replace(/^\uFEFF/, "").split(/\r?\n/).slice(0, 30)) {
    const m = STATUS_RE.exec(line);
    if (m && m[1]) return m[1].replace(/\*{1,2}/g, "").trim();
  }
  return "Unknown";
}

export function scanOpenPlans(options = {}) {
  const plansDir = options.plansDir ?? path.join(REPO_ROOT, "docs", "plans");
  const nowMs = options.nowMs ?? Date.now();
  const activeDir = path.join(plansDir, "active");
  if (!fs.existsSync(activeDir)) return [];
  const open = [];
  for (const entry of fs.readdirSync(activeDir).sort((a, b) => b.localeCompare(a))) {
    const lower = entry.toLowerCase();
    if (lower === "readme.md" || lower === "index.md" || lower === ".gitkeep") continue;
    const match = DATED_PLAN_RE.exec(entry);
    if (!match) continue;
    const full = path.join(activeDir, entry);
    const stat = fs.statSync(full);
    if (!stat.isFile()) continue;
    const fd = fs.openSync(full, "r");
    const buf = Buffer.alloc(4096);
    const n = fs.readSync(fd, buf, 0, buf.length, 0);
    fs.closeSync(fd);
    const status = parsePlanStatus(buf.subarray(0, n).toString("utf8"));
    if (status.toLowerCase() === "completed" || status.toLowerCase() === "superseded") continue;
    const [y, mo, d] = match[1].split("-").map(Number);
    const isStaleApproved =
      status.toLowerCase() === "approved" &&
      (nowMs - Date.UTC(y, mo - 1, d) > STALE_APPROVED_DAYS * MS_PER_DAY ||
        nowMs - stat.mtimeMs > STALE_APPROVED_DAYS * MS_PER_DAY);
    open.push({ relativePath: `docs/plans/active/${entry}`, status, isStaleApproved });
  }
  return open;
}

export function buildSessionStartOutput(openPlans) {
  if (!Array.isArray(openPlans) || openPlans.length === 0) return {};
  const lines = [`[AppTruyen] Open plans (${openPlans.length}):`];
  for (const p of openPlans.slice(0, 3)) {
    const stale = p.isStaleApproved ? " (stale >3d)" : "";
    lines.push(`- ${p.relativePath} [${p.status}]${stale}`);
  }
  if (openPlans.length > 3) lines.push(`(+${openPlans.length - 3} more)`);
  const message = lines.slice(0, 5).join("\n").slice(0, 360);
  return { injectSteps: [{ systemMessage: { systemMessage: message } }] };
}

export function runSessionStartHook(rawStdin, options = {}) {
  try {
    if (rawStdin && rawStdin.trim()) JSON.parse(rawStdin);
    return { stdout: JSON.stringify(buildSessionStartOutput(scanOpenPlans(options))), exitCode: 0 };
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
  const res = runSessionStartHook(raw);
  process.stdout.write(res.stdout);
  process.exitCode = res.exitCode;
}
