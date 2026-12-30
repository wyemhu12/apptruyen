import test from "node:test";
import assert from "node:assert/strict";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { evaluateMcpTool } from "../mcp-policy.js";
import { buildSessionStartOutput, parsePlanStatus, scanOpenPlans } from "./session-start.js";
import { isVerificationCommand, runPostToolUseHook, scanKotlinContent } from "./post-tool-use.js";
import { evaluateStopGate } from "./stop-gate.js";
import {
  STOP_REMINDER_TTL_MS,
  markConversationDirty,
  markConversationVerified,
  resolveSafeVerifyStatePath,
} from "./verify-state.js";

test("AppTruyen V3.1 Hooks: SessionStart, PostToolUse Kotlin sensors, Stop Gate, and MCP Policy", () => {
  const root = fs.mkdtempSync(path.join(os.tmpdir(), "apptruyen-hooks-"));
  try {
    const plansDir = path.join(root, "plans");
    const activeDir = path.join(plansDir, "active");
    fs.mkdirSync(activeDir, { recursive: true });
    fs.writeFileSync(path.join(activeDir, "2026-12-01-open.md"), "# Open\n- **Status**: Approved\n", "utf8");
    fs.writeFileSync(path.join(activeDir, "2026-12-18-done.md"), "# Done\n- **Status**: Completed\n", "utf8");

    assert.equal(parsePlanStatus("- **Status**: Approved"), "Approved");
    const open = scanOpenPlans({ plansDir, nowMs: Date.UTC(2026, 11, 19) });
    assert.equal(open.length, 1);
    assert.equal(open[0].isStaleApproved, true);
    assert.match(JSON.stringify(buildSessionStartOutput(open)), /\[AppTruyen\] Open plans \(1\):/);

    const fakeKey = "AIzaSy" + "1234567890abcdefghij1234";
    const ktViolations = scanKotlinContent(
      "app/src/main/java/Foo.kt",
      `val k = "${fakeKey}"\nval x = a!!\nGlobalScope.launch {}\nrunBlocking { }\n`,
    );
    const rules = new Set(ktViolations.map((v) => v.rule));
    assert.ok(rules.has("DLP_SECRET"));
    assert.ok(rules.has("NO_DOUBLE_BANG"));
    assert.ok(rules.has("NO_GLOBAL_SCOPE"));
    assert.ok(rules.has("NO_RUN_BLOCKING"));
    assert.equal(scanKotlinContent("app/src/main/java/Ok.kt", '// val x = a!!\nval s = "!!"\n').length, 0);

    assert.equal(isVerificationCommand(".\\gradlew.bat ktlintCheck; .\\gradlew.bat testDebugUnitTest"), true);
    assert.equal(isVerificationCommand(".\\gradlew.bat testDebugUnitTest; echo hi"), false);

    const allowedRoot = path.join(root, "brain");
    const repoRoot = path.join(root, "repo");
    const artifactDir = path.join(allowedRoot, "c1");
    fs.mkdirSync(path.join(repoRoot, "app", "src", "main", "java"), { recursive: true });
    fs.mkdirSync(artifactDir, { recursive: true });
    const opts = { allowedRoots: [allowedRoot], repoRoot, nowMs: 5_000 };

    assert.equal(resolveSafeVerifyStatePath(repoRoot, opts), null);
    assert.ok(resolveSafeVerifyStatePath(artifactDir, opts)?.includes(".verify_state.json"));
    assert.equal(markConversationDirty(artifactDir, "c1", "app/src/main/java/A.kt", opts), true);

    const stopPayload = {
      terminationReason: "NO_TOOL_CALL",
      continuationActive: false,
      fullyIdle: true,
      conversationId: "c1",
      artifactDirectoryPath: artifactDir,
    };
    assert.equal(evaluateStopGate(stopPayload, opts).decision, "continue");
    assert.deepEqual(evaluateStopGate(stopPayload, opts), {});
    assert.deepEqual(evaluateStopGate(stopPayload, { ...opts, nowMs: 5_000 + STOP_REMINDER_TTL_MS + 1 }), {});
    markConversationVerified(artifactDir, "c1", opts);
    assert.deepEqual(evaluateStopGate(stopPayload, opts), {});

    const badKt = path.join(repoRoot, "app", "src", "main", "java", "Bad.kt");
    fs.writeFileSync(badKt, "val z = foo!!\n", "utf8");
    const postRes = runPostToolUseHook(
      JSON.stringify({
        toolCall: { name: "write_file", args: { Path: badKt } },
        conversationId: "c1",
        artifactDirectoryPath: artifactDir,
      }),
      opts,
    );
    assert.equal(postRes.exitCode, 0);
    assert.match(postRes.stdout, /NO_DOUBLE_BANG/);

    assert.equal(evaluateMcpTool({ mcpServer: "gemini-api_gemini-api-docs", mcpTool: "gemini_search_docs" }).decision, "allow");
    assert.equal(evaluateMcpTool({ mcpServer: "unknown", mcpTool: "x" }).decision, "force_ask");
  } finally {
    fs.rmSync(root, { recursive: true, force: true });
  }
});

test("TC-1A-02: isVerificationCommand uses strict quote-aware parsing and requires a full verify task", () => {
  const valid = [
    ".\\gradlew.bat :app:compileDebugKotlin",
    ".\\gradlew.bat :app:lint",
    ".\\gradlew.bat lintDebug --no-daemon",
    ".\\gradlew.bat ktlintCheck testDebugUnitTest",
    ".\\gradlew.bat testDebugUnitTest --tests com.personal.apptruyen.FooTest",
    ".\\gradlew.bat ktlintCheck; .\\gradlew.bat :app:lint; .\\gradlew.bat testDebugUnitTest; .\\gradlew.bat assembleDebug",
    "./gradlew testDebugUnitTest --no-daemon",
  ];
  for (const cmd of valid) {
    assert.equal(isVerificationCommand(cmd), true, `Expected true for: ${cmd}`);
  }

  const invalid = [
    ".\\gradlew.bat ktlintCheck",
    ".\\gradlew.bat compileDebugUnitTestKotlin",
    ".\\gradlew.bat tasks --tests testDebugUnitTest",
    'echo "a; .\\gradlew.bat testDebugUnitTest"',
    "echo 'a; .\\gradlew.bat testDebugUnitTest'",
    ".\\gradlew.bat testDebugUnitTest && echo hi",
    ".\\gradlew.bat testDebugUnitTest || echo hi",
    ".\\gradlew.bat testDebugUnitTest & echo hi",
    ".\\gradlew.bat testDebugUnitTest $(whoami)",
    ".\\gradlew.bat testDebugUnitTest @(1)",
    '.\\gradlew.bat testDebugUnitTest --tests "Foo%OS%"',
    '.\\gradlew.bat testDebugUnitTest --tests "Foo^bar"',
    '.\\gradlew.bat testDebugUnitTest --tests "Foo!OS!"',
    '.\\gradlew.bat testDebugUnitTest --tests "Foo,bar"',
    '.\\gradlew.bat testDebugUnitTest --tests " -x"',
    '.\\gradlew.bat "testDebugUnitTest"',
    '".\\gradlew.bat" testDebugUnitTest',
    '.\\gradlew.bat testDebugUnitTest "unterminated',
    ".\\gradlew.bat testDebugUnitTest\necho hi",
    ".\\gradlew.bat testDebugUnitTest | Select-String PASS",
    ".\\gradlew.bat testDebugUnitTest > out.txt",
    ".\\gradlew.bat testDebugUnitTest `echo",
  ];
  for (const cmd of invalid) {
    assert.equal(isVerificationCommand(cmd), false, `Expected false for: ${cmd}`);
  }
});
