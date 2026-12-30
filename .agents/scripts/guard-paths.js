import fs from "node:fs";
import os from "node:os";
import path from "node:path";

export const ARTIFACT_ROOT = path.resolve(os.homedir(), ".gemini/antigravity/brain");

const SAFE_SCRATCH_EXTENSIONS = new Set([".md", ".json", ".kt", ".txt", ".csv", ".sql"]);
const DANGEROUS_ARTIFACT_EXTENSIONS = new Set([
  ".exe",
  ".dll",
  ".bat",
  ".cmd",
  ".ps1",
  ".sh",
  ".vbs",
  ".jar",
  ".apk",
  ".js",
  ".mjs",
  ".cjs",
  ".kts",
  ".html",
  ".htm",
]);

const RESERVED_DEVICE_RE = /^(?:nul|con|prn|aux|com[1-9]|lpt[1-9])(?:\..*)?$/i;

// Priority 1: never exempted by .example
const STRICT_SECRET_PATTERNS = [/(^|\/)\.ssh(\/|$)/i, /(^|\/)\.git(\/|$)/i];

// Priority 2: exempted by .example; intentionally does NOT include .gemini/**
// so valid artifacts inside ARTIFACT_ROOT (~/.gemini/antigravity/brain) are never shadowed.
const SECRET_PATTERNS = [
  /(^|\/)\.env(?:[^/]*)?$/i,
  /(^|\/)local\.properties$/i,
  /(^|\/)keystore(?:[^/]*)?$/i,
  /\.(?:jks|keystore|key|pem|p12|pfx|der)$/i,
  /(^|\/)id_(?:rsa|ed25519|ecdsa|dsa)(?:[^/]*)?$/i,
  /(^|\/)adbkey(?:[^/]*)?$/i,
  /(^|\/)google-services\.json$/i,
  /(^|\/)\.gradle\/gradle\.properties$/i,
];

const GEMINI_INTERNAL_RE = /(^|\/)\.gemini(\/|$)/i;
const EXAMPLE_ALLOW_RE = /\.example$/i;

const SENSITIVE_RULES = [
  {
    category: "secret_security",
    patterns: [
      /(^|\/)AndroidManifest\.xml$/i,
      /(^|\/)res\/xml\/(?:network_security_config|backup_rules|data_extraction_rules)[\w-]*\.xml$/i,
      /(^|\/)data\/remote\/(?:cookie|auth)\/.+/i,
      /Crypto|Keystore/i,
    ],
  },
  {
    category: "database_migration",
    patterns: [
      /(^|\/)AppDatabase\.kt$/i,
      /(^|\/)app\/schemas\/.+/i,
      /Migration.*\.kt$/i,
    ],
  },
  {
    category: "build_test_infra",
    patterns: [
      /(^|\/)gradle\/.+/i,
      /\.gradle(?:\.kts)?$/i,
      /(^|\/)gradlew(?:\.bat)?$/i,
      /(^|\/)gradle\.properties$/i,
      /(^|\/)buildSrc\/.+/i,
      /(^|\/)lint(?:-baseline)?\.xml$/i,
      /(^|\/)\.editorconfig$/i,
      /(^|\/)\.git(?:attributes|ignore|modules)$/i,
      /(^|\/)(?:proguard|consumer)-rules\.pro$/i,
      /(^|\/)package(?:-lock)?\.json$/i,
    ],
  },
  {
    category: "test_integrity",
    patterns: [
      /(^|\/)src\/(?:test|androidTest|sharedTest|test[a-z0-9]+)\/.+/i,
      /Test\.(?:kt|java)$/i,
      /\.test\.(?:js|mjs|ts)$/i,
    ],
  },
  {
    category: "governance_infra",
    patterns: [
      /(^|\/)\.agents\/.+/i,
      /(^|\/)scripts\/.+\.m?js$/i,
      /(^|\/)\.github\/.+/i,
      /(^|\/)AGENTS\.md$/i,
      /(^|\/)\.claude\/.+/i,
      /(^|\/)CLAUDE(?:\.local)?\.md$/i,
      /(^|\/)\.mcp\.json$/i,
    ],
  },
];

export const FAST_TRACK_MAX_LINES = 60;

const FAST_TRACK_PATHS = [
  /(^|\/)res\/values[^/]*\/strings\.xml$/i,
  /(^|\/)ui\/theme\/.+\.kt$/i,
  /(^|\/)ui\/components\/.+\.kt$/i,
];

const FAST_TRACK_EXCLUDED_RE = /(?:ViewModel|State|Intent|Repository|UseCase|Manager|Service)\.kt$/i;

export const FAST_TRACK_FORBIDDEN_TOKENS = Object.freeze([
  "LaunchedEffect",
  "DisposableEffect",
  "SideEffect",
  "Intent(",
  "Manifest.permission",
  "Room",
  "DataStore",
  "OkHttp",
  "WebView",
  "TextToSpeech",
  "MediaSession",
  "CookieManager",
  "HttpURLConnection",
  "GlobalScope",
  "runBlocking",
  "viewModelScope",
  "CoroutineScope",
  "StateFlow",
  "MutableStateFlow",
  "HiltViewModel",
]);

export function toPosix(value) {
  return String(value || "").replace(/\\/g, "/");
}

function canonicalize(rawPath) {
  const trimmed = String(rawPath || "").trim();
  if (!trimmed) return "";
  return path.posix.normalize(toPosix(trimmed)).replace(/^\.\//, "");
}

function tryRealpath(absPath) {
  try {
    return fs.realpathSync.native(absPath);
  } catch {
    return absPath;
  }
}

export function hasUnsafeWindowsPathQuirks(rawPath) {
  if (typeof rawPath !== "string") return true;
  if (rawPath.includes("\0")) return true;
  const posix = toPosix(rawPath);

  if (posix.startsWith("//") || rawPath.startsWith("\\\\")) {
    return true;
  }

  const firstColon = posix.indexOf(":");
  if (firstColon !== -1) {
    if (firstColon !== 1 || !/^[a-zA-Z]$/.test(posix[0])) {
      return true;
    }
    if (posix.indexOf(":", 2) !== -1) {
      return true;
    }
  }

  const segments = posix.split("/");
  for (let i = 0; i < segments.length; i += 1) {
    const seg = segments[i];
    if (!seg || seg === "." || seg === "..") continue;
    if (i === 0 && /^[a-zA-Z]:$/.test(seg)) continue;
    if (seg.endsWith(".") || seg.endsWith(" ")) {
      return true;
    }
    if (RESERVED_DEVICE_RE.test(seg)) {
      return true;
    }
  }

  return false;
}

export function resolveRealPath(rawPath, repoRoot = process.cwd()) {
  const trimmed = String(rawPath || "").trim();
  const resolvedRoot = tryRealpath(path.resolve(String(repoRoot || process.cwd())));
  const candidate = path.resolve(resolvedRoot, trimmed);

  if (fs.existsSync(candidate)) {
    return tryRealpath(candidate);
  }

  // Walk up to nearest existing ancestor to catch symlinked parent directories on new-file writes.
  const pending = [];
  let cursor = candidate;
  while (true) {
    const parent = path.dirname(cursor);
    if (parent === cursor) {
      return candidate;
    }
    pending.unshift(path.basename(cursor));
    cursor = parent;
    if (fs.existsSync(cursor)) {
      return path.join(tryRealpath(cursor), ...pending);
    }
  }
}

export function normalizeRepoPath(rawPath, repoRoot = process.cwd()) {
  const trimmed = String(rawPath || "").trim();
  if (!trimmed) return "";

  const resolvedRoot = tryRealpath(path.resolve(String(repoRoot || process.cwd())));
  const realTarget = resolveRealPath(trimmed, resolvedRoot);
  const rel = toPosix(path.relative(resolvedRoot, realTarget));

  if (rel === "") return ".";
  return path.posix.normalize(rel).replace(/^\.\//, "");
}

export function isPathOutsideRepo(relPath) {
  const norm = canonicalize(relPath);
  if (!norm) return true;
  return (
    norm === ".." ||
    norm.startsWith("../") ||
    path.posix.isAbsolute(norm) ||
    /^[a-zA-Z]:/.test(norm)
  );
}

export function isSecretPath(rawOrRelPath) {
  const norm = canonicalize(rawOrRelPath);
  if (!norm || norm === ".") return false;

  if (STRICT_SECRET_PATTERNS.some((re) => re.test(norm))) {
    return true;
  }
  if (EXAMPLE_ALLOW_RE.test(norm)) {
    return false;
  }

  const base = path.posix.basename(norm);
  return SECRET_PATTERNS.some((re) => re.test(norm) || re.test(base));
}

export function isGeminiInternalPath(rawOrRelPath) {
  const norm = canonicalize(rawOrRelPath);
  if (!norm || norm === ".") return false;
  return GEMINI_INTERNAL_RE.test(norm);
}

export function isInsideArtifactRoot(realAbsPath) {
  if (typeof realAbsPath !== "string" || !realAbsPath.trim()) return false;
  if (!path.isAbsolute(realAbsPath)) return false;

  const realArtifactRoot = fs.existsSync(ARTIFACT_ROOT) ? tryRealpath(ARTIFACT_ROOT) : ARTIFACT_ROOT;
  const rel = toPosix(path.relative(realArtifactRoot, path.resolve(realAbsPath)));
  return (
    rel !== "" &&
    rel !== ".." &&
    !rel.startsWith("../") &&
    !path.isAbsolute(rel) &&
    !/^[a-zA-Z]:/.test(rel)
  );
}

export function isAntigravityArtifact(realAbsPath, { forWrite = false } = {}) {
  if (!isInsideArtifactRoot(realAbsPath)) return false;
  if (!forWrite) return true;

  const realArtifactRoot = fs.existsSync(ARTIFACT_ROOT) ? tryRealpath(ARTIFACT_ROOT) : ARTIFACT_ROOT;
  const rel = toPosix(path.relative(realArtifactRoot, path.resolve(realAbsPath)));
  const ext = path.extname(realAbsPath).toLowerCase();

  if (DANGEROUS_ARTIFACT_EXTENSIONS.has(ext)) return false;
  if (ext === ".md" || ext === ".json") return true;

  const parts = rel.split("/");
  return parts.includes("scratch") && SAFE_SCRATCH_EXTENSIONS.has(ext);
}

export function getSensitiveCategory(relPath) {
  const norm = canonicalize(relPath);
  if (!norm) return null;
  for (const rule of SENSITIVE_RULES) {
    if (rule.patterns.some((re) => re.test(norm))) {
      return rule.category;
    }
  }
  return null;
}

export function isDocsOrArtifactPath(relPath) {
  const norm = canonicalize(relPath);
  if (!norm || isPathOutsideRepo(norm)) return false;
  return /^docs\/.+\.md$/i.test(norm);
}

export function isFastTrackEligible(
  relPath,
  targetText,
  replacementText,
  changedLines,
  { allowMultiple = false, matchCount = 1 } = {},
) {
  if (!Number.isInteger(changedLines) || changedLines < 0 || changedLines > FAST_TRACK_MAX_LINES) return false;
  if (allowMultiple || matchCount !== 1) return false;

  const norm = canonicalize(relPath);
  if (!norm || isPathOutsideRepo(norm)) return false;
  if (getSensitiveCategory(norm) || isSecretPath(norm)) return false;
  if (FAST_TRACK_EXCLUDED_RE.test(norm)) return false;
  if (!FAST_TRACK_PATHS.some((re) => re.test(norm))) return false;

  const combined = `${String(targetText || "")}\n${String(replacementText || "")}`;
  return !FAST_TRACK_FORBIDDEN_TOKENS.some((tok) => combined.includes(tok));
}

export function assessTestIntegrity(oldContent, newContent) {
  if (oldContent === undefined || newContent === undefined) {
    return ["unavailable (payload carried partial or missing content)"];
  }
  const count = (str, regex) => (String(str).match(regex) ?? []).length;
  const delta = (regex) => count(newContent, regex) - count(oldContent, regex);
  const signals = [];

  const assertions =
    /\bassert(?:[A-Z]\w*)?\s*(?:<[^>\n]*>)?\s*[({]|\b(?:coVerify|verify)(?:Order|Sequence|All)?\s*(?:\([^)\n]*\))?\s*\{|\bexpect\s*\(/g;
  const assertionDelta = delta(assertions);
  if (assertionDelta < 0) {
    const diff = Math.abs(assertionDelta);
    signals.push(`${diff} fewer assertion/verify call${diff === 1 ? "" : "s"}`);
  }

  const disabled = [];
  if (delta(/@Disabled\b/g) > 0) disabled.push("@Disabled");
  if (delta(/@Ignore\b/g) > 0) disabled.push("@Ignore");
  if (delta(/@(?:EnabledIf|DisabledIf|EnabledOn|DisabledOn)\w*/g) > 0) disabled.push("@EnabledIf/@DisabledIf");
  if (delta(/\bassume(?:True|False|That)\s*\(/g) > 0) disabled.push("assume*()");
  if (delta(/\.(?:skip|only|todo)\b/g) > 0) disabled.push(".skip/.only/.todo");
  if (disabled.length > 0) signals.push(`adds ${disabled.join("/")}`);

  const strict =
    /\b(?:assertEquals|assertArrayEquals|assertIterableEquals|assertSame|assertLinesMatch|assertThrows|strictEqual|deepStrictEqual)\s*(?:<[^>\n]*>)?\s*[({]/g;
  const loose = /\b(?:assertNotNull|assertTrue|assertFalse|assertDoesNotThrow|ok)\s*\(|\bany\(\)/g;
  if (delta(strict) < 0 && delta(loose) > 0) signals.push("relaxes matcher strength");

  if (delta(/\btry\s*\{|\brunCatching\s*\{/g) > 0) signals.push("adds try/catch or runCatching block");

  return signals;
}

export function assessNewTestContent(newContent) {
  if (typeof newContent !== "string") return [];
  const disabled = [];
  if (/@Disabled\b/.test(newContent)) disabled.push("@Disabled");
  if (/@Ignore\b/.test(newContent)) disabled.push("@Ignore");
  if (/@(?:EnabledIf|DisabledIf|EnabledOn|DisabledOn)\w*/.test(newContent)) disabled.push("@EnabledIf/@DisabledIf");
  if (/\bassume(?:True|False|That)\s*\(/.test(newContent)) disabled.push("assume*()");
  if (/\.(?:skip|only|todo)\b/.test(newContent)) disabled.push(".skip/.only/.todo");
  return disabled.length > 0 ? [`adds ${disabled.join("/")}`] : [];
}
