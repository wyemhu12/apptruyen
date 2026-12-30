import fs from "node:fs";
import path from "node:path";
import { pathToFileURL } from "node:url";

const MAX_RULE_CHARS = 16000;
const MAX_RULE_BYTES = 24000;
const MAX_ALWAYS_ON_TOTAL = 6000;
const MAX_AGENT_CHARS = 10000;
const MAX_REVIEWER_AGENT_CHARS = 3800;
const MAX_AGENTS_MD_BYTES = 24000;
const GFM_TABLE_SEPARATOR_RE = /^\s*\|(?:\s*:?-{3,}:?\s*\|)+\s*$/m;

function walkMarkdown(dir, out = []) {
  if (!fs.existsSync(dir)) return out;
  for (const entry of fs.readdirSync(dir, { withFileTypes: true })) {
    const full = path.join(dir, entry.name);
    if (entry.isDirectory()) walkMarkdown(full, out);
    else if (entry.name.endsWith(".md")) out.push(full);
  }
  return out;
}

function extractFrontmatter(content) {
  const fm = content.match(/^\uFEFF?---\r?\n([\s\S]*?)\r?\n---(?:\r?\n|$)/);
  return fm ? fm[1] : null;
}

function hasAlwaysOnFrontmatter(content) {
  const fm = extractFrontmatter(content);
  if (!fm) return false;
  return /^trigger:\s*always_on\b/m.test(fm);
}

function hasSequenceGlobsFrontmatter(content) {
  const fm = extractFrontmatter(content);
  if (!fm) return false;
  return /^globs:\s*\[/m.test(fm) || /^globs:\s*(?:#.*)?\r?\n[ \t]*-[ \t]+/m.test(fm);
}

function stripMarkdownCode(raw) {
  const lines = raw.split(/\r?\n/);
  const kept = [];
  let fenceChar = null;
  let fenceLen = 0;

  for (const line of lines) {
    if (fenceChar === null) {
      const open = line.match(/^\s*(`{3,}|~{3,})(.*)$/);
      if (open) {
        const seq = open[1];
        if (seq[0] === "`" && open[2].includes("`")) {
          kept.push(line);
          continue;
        }
        fenceChar = seq[0];
        fenceLen = seq.length;
        continue;
      }
      kept.push(line);
    } else {
      const closeRe = new RegExp(`^\\s*${fenceChar}{${fenceLen},}\\s*$`);
      if (closeRe.test(line)) {
        fenceChar = null;
        fenceLen = 0;
      }
    }
  }

  return kept.join("\n").replace(/(`+)(?:(?!\1)[^\r\n])+?\1/g, "");
}

function parseLinkDestination(rawInner) {
  const trimmed = rawInner.trim();
  if (!trimmed) return "";
  if (trimmed.startsWith("<")) {
    const endAngle = trimmed.indexOf(">");
    if (endAngle !== -1) {
      return trimmed.slice(1, endAngle).trim();
    }
  }
  return trimmed.replace(/\s+(?:"[^"]*"|'[^']*')\s*$/, "").trim();
}

export function existsExactCase(repoRoot, absTarget) {
  const resolvedRoot = path.resolve(repoRoot);
  const resolvedTarget = path.resolve(absTarget);
  if (!fs.existsSync(resolvedTarget)) return false;

  const rel = path.relative(resolvedRoot, resolvedTarget);
  if (rel === "") return true;

  let cursor;
  let segments;
  if (rel === ".." || rel.startsWith(`..${path.sep}`) || path.isAbsolute(rel)) {
    const parsed = path.parse(resolvedTarget);
    cursor = parsed.root;
    segments = resolvedTarget.slice(parsed.root.length).split(/[\\/]+/).filter(Boolean);
  } else {
    cursor = resolvedRoot;
    segments = rel.split(/[\\/]+/).filter(Boolean);
  }

  for (const seg of segments) {
    let entries;
    try {
      entries = fs.readdirSync(cursor);
    } catch {
      return false;
    }
    if (!entries.includes(seg)) {
      return false;
    }
    cursor = path.join(cursor, seg);
  }

  return true;
}

function collectOwnedSkillsMarkdown(repoRoot) {
  const skillsDir = path.join(repoRoot, ".agents", "skills");
  const out = [];
  if (!fs.existsSync(skillsDir)) return out;

  const readme = path.join(skillsDir, "README.md");
  if (fs.existsSync(readme)) out.push(readme);

  for (const entry of fs.readdirSync(skillsDir, { withFileTypes: true })) {
    if (entry.isDirectory() && entry.name.startsWith("apptruyen-")) {
      walkMarkdown(path.join(skillsDir, entry.name), out);
    }
  }
  return out;
}

export function verifyDocsTree(repoRoot = process.cwd()) {
  const errors = [];
  let alwaysOnChars = 0;

  const rulesDir = path.join(repoRoot, ".agents", "rules");
  for (const file of walkMarkdown(rulesDir)) {
    const content = fs.readFileSync(file, "utf8");
    const rel = path.relative(repoRoot, file).replace(/\\/g, "/");
    if (content.length > MAX_RULE_CHARS) {
      errors.push(`${rel} exceeds ${MAX_RULE_CHARS} chars (${content.length})`);
    }
    if (Buffer.byteLength(content, "utf8") > MAX_RULE_BYTES) {
      errors.push(`${rel} exceeds ${MAX_RULE_BYTES} UTF-8 bytes`);
    }
    if (hasAlwaysOnFrontmatter(content)) {
      alwaysOnChars += content.length;
      if (GFM_TABLE_SEPARATOR_RE.test(stripMarkdownCode(content))) {
        errors.push(`${rel} (always_on) must contain 0 GFM tables`);
      }
    }
    if (hasSequenceGlobsFrontmatter(content)) {
      errors.push(`${rel} frontmatter globs must be a comma-separated string, not a YAML sequence`);
    }
  }
  if (alwaysOnChars > MAX_ALWAYS_ON_TOTAL) {
    errors.push(`Total always_on rule chars (${alwaysOnChars}) must be <= ${MAX_ALWAYS_ON_TOTAL}`);
  }

  const agentsDir = path.join(repoRoot, ".agents", "agents");
  for (const file of walkMarkdown(agentsDir)) {
    const content = fs.readFileSync(file, "utf8");
    const rel = path.relative(repoRoot, file).replace(/\\/g, "/");
    const limit = /\/reviewer\/agent\.md$/i.test(rel) ? MAX_REVIEWER_AGENT_CHARS : MAX_AGENT_CHARS;
    if (content.length > limit) {
      errors.push(`${rel} exceeds ${limit} chars (${content.length})`);
    }
  }

  const rootAgentsCheck = path.join(repoRoot, "AGENTS.md");
  if (fs.existsSync(rootAgentsCheck) && Buffer.byteLength(fs.readFileSync(rootAgentsCheck, "utf8"), "utf8") > MAX_AGENTS_MD_BYTES) {
    errors.push(`AGENTS.md exceeds ${MAX_AGENTS_MD_BYTES} UTF-8 bytes`);
  }

  const mdFiles = [
    ...walkMarkdown(path.join(repoRoot, "docs")).filter(
      (f) => !path.relative(repoRoot, f).replace(/\\/g, "/").startsWith("docs/plans/archive/"),
    ),
    ...walkMarkdown(rulesDir),
    ...walkMarkdown(agentsDir),
    ...collectOwnedSkillsMarkdown(repoRoot),
  ];

  const agentsReadme = path.join(repoRoot, ".agents", "README.md");
  if (fs.existsSync(agentsReadme)) mdFiles.push(agentsReadme);

  const rootAgents = path.join(repoRoot, "AGENTS.md");
  if (fs.existsSync(rootAgents)) mdFiles.push(rootAgents);

  const linkRe = /\[[^\]]+\]\(([^)]+)\)/g;
  for (const file of mdFiles) {
    const rawContent = fs.readFileSync(file, "utf8");
    const content = stripMarkdownCode(rawContent);
    const relFile = path.relative(repoRoot, file).replace(/\\/g, "/");

    for (const match of content.matchAll(linkRe)) {
      const dest = parseLinkDestination(match[1]);
      if (!dest || /^(https?:|mailto:|file:|#)/i.test(dest)) continue;
      const cleanTarget = dest.split(/[?#]/)[0];
      if (!cleanTarget) continue;

      if (cleanTarget.includes("\\")) {
        errors.push(`Backslash not allowed in relative markdown link in ${relFile}: ${dest}`);
        continue;
      }

      const resolved = path.resolve(path.dirname(file), cleanTarget);
      if (!fs.existsSync(resolved)) {
        errors.push(`Broken link in ${relFile}: ${dest}`);
      } else if (!existsExactCase(repoRoot, resolved)) {
        errors.push(`Case mismatch in relative markdown link in ${relFile}: ${dest}`);
      }
    }
  }

  return { ok: errors.length === 0, errors, stats: { alwaysOnChars } };
}

if (process.argv[1] && import.meta.url === pathToFileURL(path.resolve(process.argv[1])).href) {
  const result = verifyDocsTree(process.cwd());
  console.log(`always_on rule chars: ${result.stats.alwaysOnChars} / ${MAX_ALWAYS_ON_TOTAL}`);
  if (!result.ok) {
    for (const err of result.errors) console.error(`ERROR: ${err}`);
    process.exit(1);
  }
  console.log("DOCS_VERIFIED OK");
}
