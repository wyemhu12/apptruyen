import test from "node:test";
import assert from "node:assert/strict";
import path from "node:path";
import { fileURLToPath } from "node:url";
import { evaluateCommand, tokenizeCommand } from "./command-policy.js";

const REPO_ROOT = path.resolve(fileURLToPath(import.meta.url), "..", "..", "..");

test("TC-09: allows safe PowerShell 5.1 verification, git read-only, node test/verify, cmdlets, and active source curl", () => {
  const allowedFrozen = [
    ".\\gradlew.bat :app:compileDebugKotlin",
    ".\\gradlew.bat ktlintCheck; .\\gradlew.bat testDebugUnitTest",
    ".\\gradlew.bat testDebugUnitTest --tests com.personal.apptruyen.*Test 2>&1 | Tee-Object -FilePath build\\test-output.txt",
    "git status",
    "git diff --stat",
    "git log -n 5 --oneline",
    "git branch -a",
    "node --test .agents/scripts/*.test.js; node scripts/verify-docs.mjs",
    "node scripts/verify-plan.mjs docs/plans/2026-12-08-adopt-taktwake-governance-implementation-plan.md",
    "Get-Content docs\\architecture.md",
    'curl.exe -q -s https://sstruyen.pics/ | Select-String "prose"',
    "curl.exe -q -s https://wikicv.org/",
    "curl.exe -q -s https://api.sstruyen.pics/genres",
    "curl.exe -q -s https://file.sstruyen.pics/cover.jpg",
  ];

  for (const cmd of allowedFrozen) {
    const res = evaluateCommand(cmd, { isPlanApproved: false, repoRoot: REPO_ROOT });
    assert.equal(res.decision, "allow", `Expected allow while frozen for: ${cmd} (got ${res.decision}: ${res.reason})`);
  }
});

test("TC-09: post-approval Gradle tasks require isPlanApproved and release tasks ALWAYS ask", () => {
  const postApprovalCmds = [
    ".\\gradlew.bat ktlintFormat",
    ".\\gradlew.bat clean; .\\gradlew.bat assembleDebug",
    ".\\gradlew.bat :app:installDebug",
  ];

  for (const cmd of postApprovalCmds) {
    const frozen = evaluateCommand(cmd, { isPlanApproved: false, repoRoot: REPO_ROOT });
    assert.equal(frozen.decision, "ask", `Expected ask while frozen: ${cmd}`);
    const approved = evaluateCommand(cmd, { isPlanApproved: true, repoRoot: REPO_ROOT });
    assert.equal(approved.decision, "allow", `Expected allow when approved: ${cmd} (${approved.reason})`);
  }

  for (const releaseCmd of [".\\gradlew.bat assembleRelease", ".\\gradlew.bat :app:bundleRelease"]) {
    assert.equal(evaluateCommand(releaseCmd, { isPlanApproved: false, repoRoot: REPO_ROOT }).decision, "ask");
    assert.equal(evaluateCommand(releaseCmd, { isPlanApproved: true, repoRoot: REPO_ROOT }).decision, "ask");
  }
});

test("TC-09: blocks shell bypasses, bad Gradle --tests arg, wildcards in read/git, deprecated curl hosts, non-ASCII, and denies secrets", () => {
  const asked = [
    ".\\gradlew.bat ktlintCheck; Remove-Item -Recurse .",
    ".\\gradlew.bat testDebugUnitTest --tests assembleRelease",
    "Get-Content l*.properties",
    "git diff --ext-diff",
    "git diff --no-index docs/architecture.md docs/progress.md",
    "git diff --output=AGENTS.md",
    "git diff C:/Windows/win.ini NUL",
    "git branch -D feature",
    "git add .",
    "git commit -m test",
    'git status -- "\u201D"',
    'Get-Content a"b"',
    "curl.exe -q -s https://tangthuvien.org/",
    "curl.exe -q -s https://example.com/",
    "curl https://sstruyen.pics/",
    "node -e console.log(1)",
    "node scripts/verify-plan.mjs docs/plans/*.md",
  ];

  for (const cmd of asked) {
    const res = evaluateCommand(cmd, { isPlanApproved: true, repoRoot: REPO_ROOT });
    assert.equal(res.decision, "ask", `Expected ask for: ${cmd} (got ${res.decision}: ${res.reason})`);
  }

  const nonAscii = evaluateCommand('git log --grep="\u201D"', { isPlanApproved: true, repoRoot: REPO_ROOT });
  assert.equal(nonAscii.decision, "ask");
  assert.match(nonAscii.reason, /\[NON_ASCII_COMMAND\]/);

  const denied = [
    "git show HEAD:.env",
    "Get-Content local.properties",
    "Get-Content keystore.properties",
  ];
  for (const cmd of denied) {
    const res = evaluateCommand(cmd, { isPlanApproved: true, repoRoot: REPO_ROOT });
    assert.equal(res.decision, "deny", `Expected deny for secret command: ${cmd} (got ${res.decision})`);
  }
});

test("tokenizeCommand permits '*' only in unquoted non-URL tokens and rejects mixed quotes", () => {
  assert.ok(tokenizeCommand("node --test .agents/scripts/*.test.js"));
  assert.equal(tokenizeCommand("curl.exe -q -s https://sstruyen.pics/*"), null);
  assert.equal(tokenizeCommand('foo a"b"'), null);
});

test("TC-1A-01: enforces quoted read-cmdlet path checks, Select-String named/positional rules, BatBadBut Gradle values, and comma secrets", () => {
  const allowed = [
    'Get-Content "docs/architecture.md"',
    'Select-String -Pattern "foo" "docs/architecture.md"',
    'Select-String -Pattern "foo" -Path "docs/architecture.md"',
    'Select-String -LiteralPath "docs/architecture.md" -Pattern "foo"',
  ];
  for (const cmd of allowed) {
    const res = evaluateCommand(cmd, { isPlanApproved: false, repoRoot: REPO_ROOT });
    assert.equal(res.decision, "allow", `Expected allow for: ${cmd} (got ${res.decision}: ${res.reason})`);
  }

  const asked = [
    'Get-Content "C:\\Windows\\win.ini"',
    'Get-Content "..\\outside.txt"',
    'Get-Content "docs/architecture.md" "C:\\Windows\\win.ini"',
    'Select-String "foo" "C:\\Windows\\win.ini"',
    'Select-String -Pattern "foo" "..\\outside.txt"',
    'Select-String -Pattern "foo" -Path "..\\outside.txt"',
    'Select-String -Pattern "foo"',
    'Get-ChildItem -Filter "..foo"',
    'Get-Content -Pattern "foo" "docs/architecture.md"',
    'Get-Content "C:relative.txt"',
    '.\\gradlew.bat testDebugUnitTest --tests "Foo^bar"',
    '.\\gradlew.bat testDebugUnitTest --tests "Foo%OS%"',
    '.\\gradlew.bat testDebugUnitTest --tests "Foo!OS!"',
    '.\\gradlew.bat testDebugUnitTest --tests "Foo,bar"',
    '.\\gradlew.bat testDebugUnitTest --tests " -x"',
    '.\\gradlew.bat testDebugUnitTest --tests " assembleRelease"',
    '.\\gradlew.bat "testDebugUnitTest"',
    '".\\gradlew.bat" testDebugUnitTest',
  ];
  for (const cmd of asked) {
    const res = evaluateCommand(cmd, { isPlanApproved: true, repoRoot: REPO_ROOT });
    assert.equal(res.decision, "ask", `Expected ask for: ${cmd} (got ${res.decision}: ${res.reason})`);
  }

  const denied = [
    'Get-Content "foo,.env"',
    "Get-Content a,.env.local",
    'Get-Content "foo,secret.pem"',
    'Get-Content "foo,google-services.json"',
    'Get-Content "foo,id_rsa"',
  ];
  for (const cmd of denied) {
    const res = evaluateCommand(cmd, { isPlanApproved: true, repoRoot: REPO_ROOT });
    assert.equal(res.decision, "deny", `Expected deny for secret command: ${cmd} (got ${res.decision}: ${res.reason})`);
  }
});
