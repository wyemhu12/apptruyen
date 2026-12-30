import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { isPathOutsideRepo, isSecretPath, resolveRealPath } from "../guard-paths.js";

export const DEFAULT_ARTIFACT_ROOTS = [
  path.resolve(os.homedir(), ".gemini", "antigravity", "brain"),
  path.resolve(os.homedir(), ".gemini", "antigravity", "artifacts"),
  path.resolve(os.homedir(), ".gemini", "antigravity-cli"),
  path.resolve(os.homedir(), ".gemini", "antigravity-ide"),
];

export const STOP_REMINDER_TTL_MS = 30 * 60 * 1000;
export const MAX_EDITED_FILES_PER_CONVERSATION = 50;
export const MAX_TRACKED_CONVERSATIONS = 20;

const UNSAFE_KEYS = new Set(["__proto__", "constructor", "prototype"]);

function isWithinRoot(candidate, root) {
  const c = String(candidate).replace(/\\/g, "/").toLowerCase().replace(/\/+$/, "");
  const r = String(root).replace(/\\/g, "/").toLowerCase().replace(/\/+$/, "");
  return Boolean(c && r && (c === r || c.startsWith(`${r}/`)));
}

function getCanonicalRoots(allowedRoots) {
  const roots = Array.isArray(allowedRoots) && allowedRoots.length > 0 ? allowedRoots : DEFAULT_ARTIFACT_ROOTS;
  return roots.filter((r) => typeof r === "string" && path.isAbsolute(r)).map((r) => resolveRealPath(r, r));
}

function sanitizeConvId(conversationId) {
  if (typeof conversationId !== "string") return null;
  const trimmed = conversationId.trim();
  if (!trimmed || trimmed.length > 128 || UNSAFE_KEYS.has(trimmed)) return null;
  return trimmed;
}

export function resolveSafeVerifyStatePath(artifactDirectoryPath, options = {}) {
  if (typeof artifactDirectoryPath !== "string") return null;
  const trimmed = artifactDirectoryPath.trim();
  if (!trimmed || !path.isAbsolute(trimmed)) return null;
  const repoRoot = options.repoRoot ?? process.cwd();
  const realDir = resolveRealPath(trimmed, repoRoot);
  const relDir = path.relative(path.resolve(repoRoot), realDir).replace(/\\/g, "/");
  if (!isPathOutsideRepo(relDir) || isSecretPath(trimmed) || isSecretPath(realDir)) return null;
  const roots = getCanonicalRoots(options.allowedRoots);
  if (!roots.some((r) => isWithinRoot(realDir, r))) return null;
  const stateFile = resolveRealPath(path.join(realDir, "scratch", ".verify_state.json"), repoRoot);
  const relState = path.relative(path.resolve(repoRoot), stateFile).replace(/\\/g, "/");
  if (!isPathOutsideRepo(relState) || isSecretPath(stateFile) || !roots.some((r) => isWithinRoot(stateFile, r))) {
    return null;
  }
  return stateFile;
}

function readAllStates(stateFile) {
  const map = Object.create(null);
  try {
    if (!fs.existsSync(stateFile)) return map;
    const parsed = JSON.parse(fs.readFileSync(stateFile, "utf8"));
    if (!parsed || typeof parsed !== "object" || Array.isArray(parsed)) return map;
    for (const key of Object.keys(parsed)) {
      if (UNSAFE_KEYS.has(key)) continue;
      const rec = parsed[key];
      if (!rec || typeof rec !== "object") continue;
      map[key] = {
        dirty: Boolean(rec.dirty),
        editedFiles: Array.isArray(rec.editedFiles) ? rec.editedFiles.slice(0, MAX_EDITED_FILES_PER_CONVERSATION) : [],
        lastEditAt: typeof rec.lastEditAt === "number" ? rec.lastEditAt : null,
        verifiedAt: typeof rec.verifiedAt === "number" ? rec.verifiedAt : null,
        remindedEditAt: typeof rec.remindedEditAt === "number" ? rec.remindedEditAt : null,
      };
    }
  } catch {
    return Object.create(null);
  }
  return map;
}

function writeAllStatesAtomic(stateFile, states) {
  const tmpFile = `${stateFile}.${process.pid}.${Date.now()}.${Math.random().toString(16).slice(2, 8)}.tmp`;
  try {
    fs.mkdirSync(path.dirname(stateFile), { recursive: true });
    const keys = Object.keys(states);
    let out = states;
    if (keys.length > MAX_TRACKED_CONVERSATIONS) {
      out = Object.create(null);
      keys
        .map((k) => ({ k, ts: Math.max(states[k].lastEditAt ?? 0, states[k].verifiedAt ?? 0) }))
        .sort((a, b) => b.ts - a.ts)
        .slice(0, MAX_TRACKED_CONVERSATIONS)
        .forEach(({ k }) => {
          out[k] = states[k];
        });
    }
    fs.writeFileSync(tmpFile, JSON.stringify(out, null, 2), "utf8");
    fs.renameSync(tmpFile, stateFile);
    return true;
  } catch {
    try {
      if (fs.existsSync(tmpFile)) fs.unlinkSync(tmpFile);
    } catch {
      // Ignore cleanup errors
    }
    return false;
  }
}

export function readConversationVerifyState(artifactDir, convIdRaw, options = {}) {
  const convId = sanitizeConvId(convIdRaw);
  if (!convId) return null;
  const stateFile = resolveSafeVerifyStatePath(artifactDir, options);
  if (!stateFile) return null;
  const all = readAllStates(stateFile);
  return Object.hasOwn(all, convId) ? all[convId] : null;
}

export function markConversationDirty(artifactDir, convIdRaw, repoRelFile, options = {}) {
  const convId = sanitizeConvId(convIdRaw);
  if (!convId || !repoRelFile) return false;
  const stateFile = resolveSafeVerifyStatePath(artifactDir, options);
  if (!stateFile) return false;
  const nowMs = options.nowMs ?? Date.now();
  const all = readAllStates(stateFile);
  const prev = Object.hasOwn(all, convId) ? all[convId] : null;
  const prevFiles = prev ? prev.editedFiles.filter((f) => f !== repoRelFile) : [];
  all[convId] = {
    dirty: true,
    editedFiles: [...prevFiles, repoRelFile].slice(-MAX_EDITED_FILES_PER_CONVERSATION),
    lastEditAt: Math.max(nowMs, (prev?.lastEditAt ?? 0) + 1),
    verifiedAt: prev?.verifiedAt ?? null,
    remindedEditAt: null,
  };
  return writeAllStatesAtomic(stateFile, all);
}

export function markConversationVerified(artifactDir, convIdRaw, options = {}) {
  const convId = sanitizeConvId(convIdRaw);
  if (!convId) return false;
  const stateFile = resolveSafeVerifyStatePath(artifactDir, options);
  if (!stateFile) return false;
  const nowMs = options.nowMs ?? Date.now();
  const all = readAllStates(stateFile);
  const prev = Object.hasOwn(all, convId) ? all[convId] : null;
  all[convId] = {
    dirty: false,
    editedFiles: [],
    lastEditAt: prev?.lastEditAt ?? null,
    verifiedAt: nowMs,
    remindedEditAt: null,
  };
  return writeAllStatesAtomic(stateFile, all);
}

export function markConversationReminded(artifactDir, convIdRaw, editTimestamp, options = {}) {
  const convId = sanitizeConvId(convIdRaw);
  if (!convId || typeof editTimestamp !== "number") return false;
  const stateFile = resolveSafeVerifyStatePath(artifactDir, options);
  if (!stateFile) return false;
  const all = readAllStates(stateFile);
  if (!Object.hasOwn(all, convId)) return false;
  all[convId] = { ...all[convId], remindedEditAt: editTimestamp };
  return writeAllStatesAtomic(stateFile, all);
}
