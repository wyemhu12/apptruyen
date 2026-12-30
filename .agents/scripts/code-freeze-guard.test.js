import test from "node:test";
import assert from "node:assert/strict";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { spawnSync } from "node:child_process";
import { fileURLToPath } from "node:url";
import { ARTIFACT_ROOT } from "./guard-paths.js";
import { evaluateToolEvent } from "./code-freeze-guard.js";

const REPO_ROOT = path.resolve(fileURLToPath(import.meta.url), "..", "..", "..");

function makeRepoWithPlan(planContent = null) {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), "apptruyen-cfg-"));
  fs.mkdirSync(path.join(dir, "docs", "plans"), { recursive: true });
  fs.mkdirSync(path.join(dir, "app", "src", "main", "java", "com", "personal", "apptruyen", "ui", "theme"), {
    recursive: true,
  });
  fs.mkdirSync(path.join(dir, "app", "src", "main", "java", "com", "personal", "apptruyen", "ui", "components"), {
    recursive: true,
  });
  fs.mkdirSync(path.join(dir, "app", "src", "main", "java", "com", "personal", "apptruyen", "ui", "home"), {
    recursive: true,
  });
  fs.mkdirSync(path.join(dir, "app", "src", "test", "java", "com", "personal", "apptruyen"), { recursive: true });

  fs.writeFileSync(
    path.join(dir, "app", "src", "main", "java", "com", "personal", "apptruyen", "ui", "theme", "Color.kt"),
    "val Primary = Color(0xFF111111)\nval Secondary = Color(0xFF333333)\n",
    "utf8",
  );
  fs.writeFileSync(
    path.join(dir, "app", "src", "main", "java", "com", "personal", "apptruyen", "ui", "theme", "ThemeViewModel.kt"),
    "@HiltViewModel\nclass ThemeViewModel { val dark = false }\n",
    "utf8",
  );
  fs.writeFileSync(
    path.join(dir, "app", "src", "main", "java", "com", "personal", "apptruyen", "ui", "components", "Banner.kt"),
    "LaunchedEffect(Unit) { load() }\n",
    "utf8",
  );
  fs.writeFileSync(
    path.join(dir, "app", "src", "test", "java", "com", "personal", "apptruyen", "SampleTest.kt"),
    "assertEquals(1, 1)\nassertEquals(2, 2)\n",
    "utf8",
  );

  if (planContent) {
    fs.writeFileSync(path.join(dir, "docs", "plans", "2026-12-08-sample-implementation-plan.md"), planContent, "utf8");
  }
  return dir;
}

const APPROVED_PLAN = `# Plan: Home Update

- **Status**: Approved

## Technical Plan

- \`[MODIFY]\` \`app/src/main/java/com/personal/apptruyen/ui/home/HomeScreen.kt\`

## Audit History

### Audit Run 1
**Verdict**: APPROVED

[PLAN_APPROVED]
`;

test("TC-01/TC-02: Read & Write evaluation order handles secrets, ARTIFACT_ROOT, .gemini internal, and outside-repo paths", () => {
  const repo = makeRepoWithPlan();
  try {
    // Secrets -> deny (including inside ARTIFACT_ROOT and outside repo)
    for (const secretTarget of [
      "keystore.properties",
      "local.properties",
      "../outside/.env",
      path.join(ARTIFACT_ROOT, "conv-1", ".env"),
      ".gemini/settings.json",
      path.join(os.homedir(), ".gemini", "config", "settings.json"),
    ]) {
      const readRes = evaluateToolEvent({ toolCall: { name: "read_file", args: { Path: secretTarget } } }, repo);
      assert.equal(readRes.decision, "deny", `Expected read deny for ${secretTarget}`);
      const writeRes = evaluateToolEvent(
        { toolCall: { name: "write_file", args: { Path: secretTarget, Content: "x" } } },
        repo,
      );
      assert.equal(writeRes.decision, "deny", `Expected write deny for ${secretTarget}`);
    }

    // Valid artifact inside ARTIFACT_ROOT -> allow; dangerous extension inside ARTIFACT_ROOT -> ask
    const validArtifact = path.join(ARTIFACT_ROOT, "conv-1", "implementation_plan.md");
    assert.equal(
      evaluateToolEvent({ toolCall: { name: "read_file", args: { Path: validArtifact } } }, repo).decision,
      "allow",
    );
    assert.equal(
      evaluateToolEvent({ toolCall: { name: "write_file", args: { Path: validArtifact, Content: "# Plan" } } }, repo)
        .decision,
      "allow",
    );
    const badArtifact = path.join(ARTIFACT_ROOT, "conv-1", "scratch", "run.ps1");
    assert.equal(
      evaluateToolEvent({ toolCall: { name: "write_file", args: { Path: badArtifact, Content: "echo 1" } } }, repo)
        .decision,
      "ask",
    );

    // Retired root UNFROZEN_FILES & outside-repo non-secret -> ask
    assert.equal(
      evaluateToolEvent(
        { toolCall: { name: "write_file", args: { Path: "implementation_plan.md", Content: "# X" } } },
        repo,
      ).decision,
      "ask",
    );
    assert.equal(
      evaluateToolEvent({ toolCall: { name: "read_file", args: { Path: "../outside/notes.txt" } } }, repo).decision,
      "ask",
    );
  } finally {
    fs.rmSync(repo, { recursive: true, force: true });
  }
});

test("TC-03/TC-04/TC-05: enforces Plan Scope Guard, Test Integrity signals, sensitive paths, and non-.md docs block", () => {
  const repo = makeRepoWithPlan(APPROVED_PLAN);
  try {
    // Declared non-sensitive file -> allow
    const allowedDeclared = evaluateToolEvent(
      {
        toolCall: {
          name: "write_file",
          args: { Path: "app/src/main/java/com/personal/apptruyen/ui/home/HomeScreen.kt", Content: "// ok" },
        },
      },
      repo,
    );
    assert.equal(allowedDeclared.decision, "allow");

    // Undeclared file -> ask even when plan is Approved
    const undeclared = evaluateToolEvent(
      {
        toolCall: {
          name: "write_file",
          args: { Path: "app/src/main/java/com/personal/apptruyen/ui/home/OtherScreen.kt", Content: "// no" },
        },
      },
      repo,
    );
    assert.equal(undeclared.decision, "ask");

    // Test file weakening triggers diagnostic signals (force_ask even if approved)
    const testWeakened = evaluateToolEvent(
      {
        toolCall: {
          name: "edit_file",
          args: {
            Path: "app/src/test/java/com/personal/apptruyen/SampleTest.kt",
            Target: "assertEquals(1, 1)\nassertEquals(2, 2)",
            Replacement: "@Disabled\nassertTrue(true)",
          },
        },
      },
      repo,
    );
    assert.equal(testWeakened.decision, "force_ask");
    assert.match(testWeakened.reason, /fewer assertion/);
    assert.match(testWeakened.reason, /@Disabled/);

    // Non-.md inside docs/ -> ask
    assert.equal(
      evaluateToolEvent({ toolCall: { name: "write_file", args: { Path: "docs/exploit.js", Content: "1" } } }, repo)
        .decision,
      "ask",
    );
    // Windows trailing dot -> ask
    assert.equal(
      evaluateToolEvent({ toolCall: { name: "write_file", args: { Path: "AGENTS.md.", Content: "1" } } }, repo)
        .decision,
      "ask",
    );

    // V3.1 Ask-Once: declared guarded file (non-secret) allows after approval, undeclared stays force_ask
    const guardedPlan = `# Plan: Guarded Update

- **Status**: Approved

## Technical Plan

- \`[MODIFY]\` \`app/src/main/java/com/personal/apptruyen/data/local/AppDatabase.kt\`
- \`[MODIFY]\` \`app/src/test/java/com/personal/apptruyen/SampleTest.kt\`
- \`[MODIFY]\` \`docs/AGENTS.md\`

## Audit History

### Audit Run 1
CRITIC_VERDICT: AGREE

[PLAN_APPROVED]
`;
    const guardedRepo = makeRepoWithPlan(guardedPlan);
    try {
      assert.equal(
        evaluateToolEvent(
          {
            toolCall: {
              name: "write_file",
              args: { Path: "app/src/main/java/com/personal/apptruyen/data/local/AppDatabase.kt", Content: "// ok" },
            },
          },
          guardedRepo,
        ).decision,
        "allow",
      );
      assert.equal(
        evaluateToolEvent(
          {
            toolCall: {
              name: "write_file",
              args: { Path: "docs/AGENTS.md", Content: "# ok" },
            },
          },
          guardedRepo,
        ).decision,
        "allow",
      );
      assert.equal(
        evaluateToolEvent(
          {
            toolCall: {
              name: "write_file",
              args: { Path: "app/src/main/AndroidManifest.xml", Content: "<manifest/>" },
            },
          },
          guardedRepo,
        ).decision,
        "force_ask",
      );
      assert.equal(
        evaluateToolEvent(
          {
            toolCall: {
              name: "edit_file",
              args: {
                Path: "app/src/test/java/com/personal/apptruyen/SampleTest.kt",
                Target: "assertEquals(1, 1)",
                Replacement: "assertEquals(1, 1)\nassertEquals(3, 3)",
              },
            },
          },
          guardedRepo,
        ).decision,
        "allow",
      );
    } finally {
      fs.rmSync(guardedRepo, { recursive: true, force: true });
    }
  } finally {
    fs.rmSync(repo, { recursive: true, force: true });
  }
});

test("TC-08: Fast-Track via evaluateToolEvent allows pure Color.kt edit and blocks ThemeViewModel.kt & removing LaunchedEffect", () => {
  const repo = makeRepoWithPlan();
  try {
    const okFastTrack = evaluateToolEvent(
      {
        toolCall: {
          name: "edit_file",
          args: {
            Path: "app/src/main/java/com/personal/apptruyen/ui/theme/Color.kt",
            Target: "val Primary = Color(0xFF111111)",
            Replacement: "val Primary = Color(0xFF222222)",
          },
        },
      },
      repo,
    );
    assert.equal(okFastTrack.decision, "allow");

    const blockedVm = evaluateToolEvent(
      {
        toolCall: {
          name: "edit_file",
          args: {
            Path: "app/src/main/java/com/personal/apptruyen/ui/theme/ThemeViewModel.kt",
            Target: "val dark = false",
            Replacement: "val dark = true",
          },
        },
      },
      repo,
    );
    assert.equal(blockedVm.decision, "ask");

    const blockedEffectRemoval = evaluateToolEvent(
      {
        toolCall: {
          name: "edit_file",
          args: {
            Path: "app/src/main/java/com/personal/apptruyen/ui/components/Banner.kt",
            Target: "LaunchedEffect(Unit) { load() }",
            Replacement: "// removed",
          },
        },
      },
      repo,
    );
    assert.equal(blockedEffectRemoval.decision, "ask");
  } finally {
    fs.rmSync(repo, { recursive: true, force: true });
  }
});

test("TC-12 & Wiring Probe 1: live hooks.json command and direct --event pre/post CLI fallback", () => {
  const agentsDir = path.join(REPO_ROOT, ".agents");
  const hooksJson = JSON.parse(fs.readFileSync(path.join(agentsDir, "hooks.json"), "utf8"));
  const matcher = hooksJson["code-freeze-guard"].PreToolUse[0].matcher;
  assert.match(matcher, /\bread_file\b/);
  assert.match(matcher, /\bview_file\b/);

  const proxyPath = path.resolve(agentsDir, "..", "scripts", "code-freeze-guard.mjs");

  const runProxy = (payloadStr) =>
    spawnSync(process.execPath, [proxyPath], {
      cwd: agentsDir,
      input: payloadStr,
      encoding: "utf8",
    });

  // 1. Read secret -> deny
  const secretRun = runProxy(
    JSON.stringify({
      workspacePaths: [REPO_ROOT],
      toolCall: { name: "read_file", args: { Path: "keystore.properties" } },
    }),
  );
  assert.equal(secretRun.status, 0);
  assert.equal(JSON.parse(secretRun.stdout).decision, "deny");

  // 2. Write docs markdown -> allow
  const docsRun = runProxy(
    JSON.stringify({
      workspacePaths: [REPO_ROOT],
      toolCall: { name: "write_file", args: { Path: "docs/architecture.md", Content: "# Arch" } },
    }),
  );
  assert.equal(docsRun.status, 0);
  assert.equal(JSON.parse(docsRun.stdout).decision, "allow");

  // 3. Malformed JSON -> force_ask [PAYLOAD_UNREADABLE]
  const badJsonRun = runProxy("{not valid json");
  assert.equal(badJsonRun.status, 0);
  const badOut = JSON.parse(badJsonRun.stdout);
  assert.equal(badOut.decision, "force_ask");
  assert.match(badOut.reason, /\[PAYLOAD_UNREADABLE\]/);

  // 4. Direct --event post / --event pre CLI fallback
  const directScript = path.join(agentsDir, "scripts", "code-freeze-guard.js");
  const postRun = spawnSync(process.execPath, [directScript, "--event", "post"], {
    cwd: agentsDir,
    input: "{}",
    encoding: "utf8",
  });
  assert.equal(postRun.status, 0);
  assert.equal(postRun.stdout.trim(), "{}");

  const preRun = spawnSync(process.execPath, [directScript, "--event", "pre"], {
    cwd: agentsDir,
    input: JSON.stringify({
      workspacePaths: [REPO_ROOT],
      toolCall: { name: "read_file", args: { Path: "local.properties" } },
    }),
    encoding: "utf8",
  });
  assert.equal(preRun.status, 0);
  assert.equal(JSON.parse(preRun.stdout).decision, "deny");
});
