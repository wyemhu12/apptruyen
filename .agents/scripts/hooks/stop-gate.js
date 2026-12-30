import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";
import { STOP_REMINDER_TTL_MS, markConversationReminded, readConversationVerifyState } from "./verify-state.js";

export function evaluateStopGate(payload, options = {}) {
  if (!payload || typeof payload !== "object" || Array.isArray(payload)) return {};
  if (payload.terminationReason !== "NO_TOOL_CALL") return {};
  if (payload.continuationActive === true) return {};
  if (payload.fullyIdle === false) return {};
  const convId = payload.conversationId ?? payload.conversation_id;
  const artifactDir = payload.artifactDirectoryPath ?? payload.artifact_directory_path;
  const state = readConversationVerifyState(artifactDir, convId, options);
  if (!state || !state.dirty || state.editedFiles.length === 0) return {};
  if (typeof state.lastEditAt !== "number" || state.remindedEditAt === state.lastEditAt) return {};
  const nowMs = options.nowMs ?? Date.now();
  if (nowMs - state.lastEditAt > STOP_REMINDER_TTL_MS) return {};
  markConversationReminded(artifactDir, convId, state.lastEditAt, options);
  const extra = state.editedFiles.length > 3 ? ` (+${state.editedFiles.length - 3} more)` : "";
  return {
    decision: "continue",
    reason: [
      `[AppTruyen Stop Gate] Unverified edits in app/src/main/ (${state.editedFiles.length} file(s)):`,
      `- ${state.editedFiles.slice(0, 3).join(", ")}${extra}`,
      "Run `.\\gradlew.bat ktlintCheck; .\\gradlew.bat :app:lint; .\\gradlew.bat testDebugUnitTest; .\\gradlew.bat assembleDebug` before finishing.",
    ].join("\n"),
  };
}

export function runStopGateHook(rawStdin, options = {}) {
  try {
    if (!rawStdin || !rawStdin.trim()) return { stdout: "{}", exitCode: 0 };
    return { stdout: JSON.stringify(evaluateStopGate(JSON.parse(rawStdin), options)), exitCode: 0 };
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
  const res = runStopGateHook(raw);
  process.stdout.write(res.stdout);
  process.exitCode = res.exitCode;
}
