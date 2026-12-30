import test from "node:test";
import assert from "node:assert/strict";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { spawnSync } from "node:child_process";
import { fileURLToPath } from "node:url";
import { checkTestContractInvariants, verifyPlanContent } from "../../scripts/verify-plan.mjs";
import { existsExactCase, verifyDocsTree } from "../../scripts/verify-docs.mjs";

const REPO_ROOT = path.resolve(fileURLToPath(import.meta.url), "..", "..", "..");

function buildPlan({ fileLine, omitTestContract = false }) {
  return `# Plan: Demo

- **Status**: Ready for Review

## Goal
Test goal.

## Out of Scope
None.

## Skills Loaded & Applied
- \`apptruyen-investigate\`

## Assumptions & Dependencies
- Checked.

## Verified Versions
- No dependency change.

## Caller-First Design Sketch
\`\`\`kotlin
fun demo()
\`\`\`

## Technical Plan
- ${fileLine}

## Risks -> Technical Controls
- Low risk.

## Verification Plan
- \`.\gradlew.bat ktlintCheck; .\gradlew.bat testDebugUnitTest; .\gradlew.bat assembleDebug\`

${omitTestContract ? "" : "## Test Contract\n- TC-01: works.\n"}
## Audit History
`;
}

test("TC-10 & Negative Probe 2: verify-plan.mjs checks 7 H2 headings, valid single-path bullets, and AppTruyen CRITIC_REQUIRED", () => {
  const highRiskFiles = [
    "`[MODIFY]` `app/src/main/java/com/personal/apptruyen/data/local/AppDatabase.kt`",
    "`[MODIFY]` `app/src/main/java/com/personal/apptruyen/data/remote/cookie/AndroidCookieStore.kt`",
    "`[MODIFY]` `.agents/rules/00-core.md`",
    "`[MODIFY]` `app/src/main/java/com/personal/apptruyen/tts/TtsService.kt`",
    "`[MODIFY]` `app/src/main/java/com/personal/apptruyen/data/remote/BaseScraper.kt`",
  ];
  for (const decl of highRiskFiles) {
    const res = verifyPlanContent(buildPlan({ fileLine: decl }));
    assert.equal(res.ok, true, `Expected valid plan for ${decl}: ${res.errors.join("; ")}`);
    assert.equal(res.criticRequired, true, `Expected criticRequired=true for ${decl}`);
  }

  const lowRisk = verifyPlanContent(
    buildPlan({ fileLine: "`[MODIFY]` `app/src/main/java/com/personal/apptruyen/ui/home/HomeScreen.kt`" }),
  );
  assert.equal(lowRisk.ok, true);
  assert.equal(lowRisk.criticRequired, false);

  const missingSection = verifyPlanContent(
    buildPlan({
      fileLine: "`[MODIFY]` `app/src/main/java/com/personal/apptruyen/ui/home/HomeScreen.kt`",
      omitTestContract: true,
    }),
  );
  assert.equal(missingSection.ok, false);
  assert.ok(missingSection.errors.some((e) => e.includes("Test Contract")));

  const badRangeDecl = verifyPlanContent(buildPlan({ fileLine: "`[MODIFY]` `.agents/rules/00..06`" }));
  assert.equal(badRangeDecl.ok, false);

  const badBraceDecl = verifyPlanContent(buildPlan({ fileLine: "`[MODIFY]` `.agents/rules/{00,01}.md`" }));
  assert.equal(badBraceDecl.ok, false);

  // CLI Negative Probe
  const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), "apptruyen-vp-"));
  try {
    const goodPath = path.join(tmpDir, "good.md");
    const badPath = path.join(tmpDir, "bad.md");
    fs.writeFileSync(goodPath, buildPlan({ fileLine: highRiskFiles[0] }), "utf8");
    fs.writeFileSync(
      badPath,
      buildPlan({
        fileLine: "`[MODIFY]` `.agents/rules/00..06`",
        omitTestContract: true,
      }),
      "utf8",
    );

    const script = path.join(REPO_ROOT, "scripts", "verify-plan.mjs");
    const okRun = spawnSync(process.execPath, [script, goodPath], { encoding: "utf8" });
    assert.equal(okRun.status, 0);
    assert.match(okRun.stdout, /CRITIC_REQUIRED yes/);
    assert.match(okRun.stdout, /PLAN_VERIFIED OK/);

    const failRun = spawnSync(process.execPath, [script, badPath], { encoding: "utf8" });
    assert.equal(failRun.status, 1);
  } finally {
    fs.rmSync(tmpDir, { recursive: true, force: true });
  }
});

test("TC-11 & Negative Probe 1: verify-docs.mjs enforces budgets, string globs, POSIX links, and multi-segment exact casing", () => {
  const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), "apptruyen-vd-"));
  try {
    fs.mkdirSync(path.join(tmpDir, ".agents", "rules"), { recursive: true });
    fs.mkdirSync(path.join(tmpDir, ".agents", "agents", "planner"), { recursive: true });
    fs.mkdirSync(path.join(tmpDir, ".agents", "skills", "apptruyen-debug"), { recursive: true });
    fs.mkdirSync(path.join(tmpDir, ".agents", "skills", "adaptive", "references"), { recursive: true });
    fs.mkdirSync(path.join(tmpDir, "docs"), { recursive: true });

    fs.writeFileSync(
      path.join(tmpDir, ".agents", "rules", "00-core.md"),
      "---\ntrigger: always_on\ndescription: Core\n---\n# Core\n",
      "utf8",
    );
    fs.writeFileSync(
      path.join(tmpDir, ".agents", "rules", "01-coding.md"),
      '---\ntrigger: glob\nglobs: "*.kt, **/*.kt"\ndescription: Coding\n---\n# Coding\n',
      "utf8",
    );
    fs.writeFileSync(path.join(tmpDir, ".agents", "agents", "planner", "agent.md"), "# Planner\n", "utf8");
    fs.writeFileSync(path.join(tmpDir, "docs", "architecture.md"), "# Architecture\n", "utf8");
    fs.writeFileSync(
      path.join(tmpDir, "AGENTS.md"),
      "# Contract\n- [arch](docs/architecture.md)\n- [planner](.agents/agents/planner/agent.md)\n",
      "utf8",
    );
    // Vendor official Android skill with an unrelated internal link should be ignored
    fs.writeFileSync(
      path.join(tmpDir, ".agents", "skills", "adaptive", "references", "vendor.md"),
      "[broken-vendor](does-not-exist.md)\n",
      "utf8",
    );

    const clean = verifyDocsTree(tmpDir);
    assert.equal(clean.ok, true, `Expected clean fixture to pass, got: ${clean.errors.join("; ")}`);
    assert.equal(existsExactCase(tmpDir, path.join(tmpDir, "docs", "architecture.md")), true);
    assert.equal(existsExactCase(tmpDir, path.join(tmpDir, "Docs", "architecture.md")), false);
    assert.equal(existsExactCase(tmpDir, path.join(tmpDir, ".agents", "agents", "planner", "AGENT.md")), false);

    // Inject every violation type and verify all are caught
    fs.writeFileSync(
      path.join(tmpDir, ".agents", "rules", "01-coding.md"),
      '---\ntrigger: glob\nglobs: ["*.kt"]\n---\n# Coding\n',
      "utf8",
    );
    fs.writeFileSync(
      path.join(tmpDir, ".agents", "rules", "02-huge.md"),
      `---\ntrigger: always_on\n---\n${"x".repeat(16050)}`,
      "utf8",
    );
    fs.writeFileSync(
      path.join(tmpDir, ".agents", "rules", "05-huge.md"),
      `---\ntrigger: always_on\n---\n${"y".repeat(6500)}`,
      "utf8",
    );
    fs.writeFileSync(
      path.join(tmpDir, ".agents", "agents", "planner", "agent.md"),
      "z".repeat(10050),
      "utf8",
    );
    fs.writeFileSync(
      path.join(tmpDir, "AGENTS.md"),
      [
        "[broken](docs/missing.md)",
        "[backslash](docs\\architecture.md)",
        "[bad-dir-case](Docs/architecture.md)",
        "[bad-file-case](.agents/agents/planner/AGENT.md)",
      ].join("\n"),
      "utf8",
    );

    const broken = verifyDocsTree(tmpDir);
    assert.equal(broken.ok, false);
    assert.ok(broken.errors.some((e) => e.includes("YAML sequence")));
    assert.ok(broken.errors.some((e) => e.includes("exceeds 16000")));
    assert.ok(broken.errors.some((e) => e.includes("must be <= 6000")));
    assert.ok(broken.errors.some((e) => e.includes("exceeds 10000")));
    assert.ok(broken.errors.some((e) => e.includes("Broken link")));
    assert.ok(broken.errors.some((e) => e.includes("Backslash")));
    assert.ok(broken.errors.some((e) => e.includes("Docs/architecture.md")));
    assert.ok(broken.errors.some((e) => e.includes("AGENT.md")));

    // CLI exit 1 verification
    const cliFail = spawnSync(process.execPath, [path.join(REPO_ROOT, "scripts", "verify-docs.mjs")], {
      cwd: tmpDir,
      encoding: "utf8",
    });
    assert.equal(cliFail.status, 1);
  } finally {
    fs.rmSync(tmpDir, { recursive: true, force: true });
  }
});

test("TC-1B-01: checkTestContractInvariants enforces non-blocking Tier 2 invariants warning, CRLF safety, and heading-only guard", (t) => {
  const tier2File = "`[MODIFY]` `.agents/rules/00-core.md`";
  const withInvariants = buildPlan({ fileLine: tier2File }).replace(
    "## Test Contract\n- TC-01: works.",
    "## Test Contract\n- requires: valid input\n- ensures: invariant holds",
  );
  const passRes = verifyPlanContent(withInvariants);
  assert.equal(passRes.ok, true);
  assert.equal(passRes.invariantsCheck.status, "PASS");
  assert.equal(passRes.warnings.length, 0);

  const crlfRes = checkTestContractInvariants(withInvariants.replace(/\n/g, "\r\n"), true);
  assert.equal(crlfRes.status, "PASS");

  const missingBoth = verifyPlanContent(buildPlan({ fileLine: tier2File }));
  assert.equal(missingBoth.ok, true);
  assert.equal(missingBoth.invariantsCheck.status, "WARN");
  assert.equal(missingBoth.invariantsCheck.code, "MISSING_INVARIANTS");
  assert.equal(missingBoth.warnings.length, 1);
  assert.match(missingBoth.warnings[0], /requires, ensures/);

  const missingEnsures = checkTestContractInvariants(
    buildPlan({ fileLine: tier2File }).replace("- TC-01: works.", "- requires: valid input"),
    true,
  );
  assert.equal(missingEnsures.status, "WARN");
  assert.match(missingEnsures.message, /ensures/);

  const headingOnly = checkTestContractInvariants(
    buildPlan({ fileLine: tier2File }).replace("## Test Contract\n- TC-01: works.", "## Test Contract (requires / ensures)\n- TC-01: works."),
    true,
  );
  assert.equal(headingOnly.status, "WARN");
  assert.equal(headingOnly.code, "MISSING_INVARIANTS");

  const nonTier2 = checkTestContractInvariants(
    buildPlan({ fileLine: "`[MODIFY]` `app/src/main/java/com/personal/apptruyen/ui/home/HomeScreen.kt`" }),
    false,
  );
  assert.equal(nonTier2.status, "INFO");

  const completed = checkTestContractInvariants(
    buildPlan({ fileLine: tier2File }).replace("- **Status**: Ready for Review", "- **Status**: Completed"),
    true,
  );
  assert.equal(completed.status, "INFO");

  const superseded = checkTestContractInvariants(
    buildPlan({ fileLine: tier2File }).replace("- **Status**: Ready for Review", "- **Status**: Superseded"),
    true,
  );
  assert.equal(superseded.status, "INFO");

  const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), "apptruyen-inv-"));
  t.after(() => fs.rmSync(tmpDir, { recursive: true, force: true }));
  const warnPlanPath = path.join(tmpDir, "warn.md");
  fs.writeFileSync(warnPlanPath, buildPlan({ fileLine: tier2File }), "utf8");
  const cliWarn = spawnSync(process.execPath, [path.join(REPO_ROOT, "scripts", "verify-plan.mjs"), warnPlanPath], {
    encoding: "utf8",
  });
  assert.equal(cliWarn.status, 0);
  assert.match(cliWarn.stdout, /CRITIC_REQUIRED yes/);
  assert.match(cliWarn.stdout, /PLAN_VERIFIED OK/);
  assert.match(cliWarn.stderr, /MISSING_INVARIANTS/);
});
