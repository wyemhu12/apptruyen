import test from "node:test";
import assert from "node:assert/strict";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import {
  ARTIFACT_ROOT,
  assessTestIntegrity,
  getSensitiveCategory,
  hasUnsafeWindowsPathQuirks,
  isAntigravityArtifact,
  isDocsOrArtifactPath,
  isFastTrackEligible,
  isGeminiInternalPath,
  isInsideArtifactRoot,
  isPathOutsideRepo,
  isSecretPath,
  normalizeRepoPath,
  resolveRealPath,
} from "./guard-paths.js";

test("TC-01: isSecretPath blocks genuine secrets including .ssh/.git .example, pfx/der/id_*, and ignores .gemini/**", () => {
  const blocked = [
    "keystore.properties",
    "local.properties",
    "app/release.jks",
    "certs/cert.pfx",
    "certs/ca.der",
    "keys/server.key",
    "keys/id_ed25519",
    "keys/id_rsa.pub",
    ".env",
    ".env.local",
    ".ssh/id_ed25519",
    ".ssh/id_ed25519.example",
    ".git/config",
    ".git/config.example",
    ".gradle/gradle.properties",
    "app/google-services.json",
    "adbkey",
    "../outside/.env",
    path.join(ARTIFACT_ROOT, "conv-1", ".env"),
  ];
  for (const p of blocked) {
    assert.equal(isSecretPath(p), true, `Expected secret path blocked: ${p}`);
  }

  // .example is exempted for normal secrets (not .ssh/.git)
  assert.equal(isSecretPath(".env.example"), false);
  assert.equal(isSecretPath("local.properties.example"), false);
  assert.equal(isSecretPath("keystore.properties.example"), false);

  // .gemini/** is intentionally handled by isGeminiInternalPath AFTER ARTIFACT_ROOT check
  assert.equal(isSecretPath(".gemini/settings.json"), false);
  assert.equal(isSecretPath(path.join(ARTIFACT_ROOT, "conv-1", "walkthrough.md")), false);
  assert.equal(isGeminiInternalPath(".gemini/settings.json"), true);
  assert.equal(isGeminiInternalPath(path.join(os.homedir(), ".gemini", "config", "settings.json")), true);
});

test("TC-02: ARTIFACT_ROOT allows safe read/write and blocks dangerous extensions; root UNFROZEN_FILES retired", () => {
  const validMd = path.join(ARTIFACT_ROOT, "conv-123", "implementation_plan.md");
  const validScratchKt = path.join(ARTIFACT_ROOT, "conv-123", "scratch", "probe.kt");
  const dangerousPs1 = path.join(ARTIFACT_ROOT, "conv-123", "scratch", "run.ps1");
  const dangerousJs = path.join(ARTIFACT_ROOT, "conv-123", "scratch", "pwn.js");
  const outsideGemini = path.join(os.homedir(), ".gemini", "config", "settings.json");

  assert.equal(isInsideArtifactRoot(validMd), true);
  assert.equal(isAntigravityArtifact(validMd, { forWrite: false }), true);
  assert.equal(isAntigravityArtifact(validMd, { forWrite: true }), true);
  assert.equal(isAntigravityArtifact(validScratchKt, { forWrite: true }), true);
  assert.equal(isAntigravityArtifact(dangerousPs1, { forWrite: true }), false);
  assert.equal(isAntigravityArtifact(dangerousJs, { forWrite: true }), false);
  assert.equal(isInsideArtifactRoot(outsideGemini), false);

  // docs/**/*.md allowed; non-.md and root-level UNFROZEN_FILES rejected
  assert.equal(isDocsOrArtifactPath("docs/architecture.md"), true);
  assert.equal(isDocsOrArtifactPath("docs/plans/README.md"), true);
  assert.equal(isDocsOrArtifactPath("docs/exploit.js"), false);
  assert.equal(isDocsOrArtifactPath("implementation_plan.md"), false);
  assert.equal(isDocsOrArtifactPath("task.md"), false);
  assert.equal(isDocsOrArtifactPath("walkthrough.md"), false);
});

test("TC-03: getSensitiveCategory covers all 5 AppTruyen sensitive categories and assessTestIntegrity detects weakening", () => {
  assert.equal(getSensitiveCategory("app/src/main/AndroidManifest.xml"), "secret_security");
  assert.equal(getSensitiveCategory("app/src/main/res/xml/network_security_config.xml"), "secret_security");
  assert.equal(getSensitiveCategory("app/src/main/res/xml/backup_rules.xml"), "secret_security");
  assert.equal(getSensitiveCategory("app/src/main/res/xml/data_extraction_rules.xml"), "secret_security");
  assert.equal(
    getSensitiveCategory("app/src/main/java/com/personal/apptruyen/data/remote/cookie/AndroidCookieStore.kt"),
    "secret_security",
  );
  assert.equal(
    getSensitiveCategory("app/src/main/java/com/personal/apptruyen/data/remote/auth/SourceAuthManager.kt"),
    "secret_security",
  );

  assert.equal(
    getSensitiveCategory("app/src/main/java/com/personal/apptruyen/data/local/AppDatabase.kt"),
    "database_migration",
  );
  assert.equal(getSensitiveCategory("app/schemas/com.personal.apptruyen.data.local.AppDatabase/9.json"), "database_migration");

  assert.equal(getSensitiveCategory("app/build.gradle.kts"), "build_test_infra");
  assert.equal(getSensitiveCategory("gradle/wrapper/gradle-wrapper.properties"), "build_test_infra");
  assert.equal(getSensitiveCategory("app/proguard-rules.pro"), "build_test_infra");
  assert.equal(getSensitiveCategory("package.json"), "build_test_infra");

  assert.equal(getSensitiveCategory("app/src/test/java/com/personal/apptruyen/FooTest.kt"), "test_integrity");
  assert.equal(getSensitiveCategory("app/src/testDebug/java/com/personal/apptruyen/BarHelper.kt"), "test_integrity");
  assert.equal(getSensitiveCategory(".agents/scripts/guard-paths.test.js"), "test_integrity");

  assert.equal(getSensitiveCategory(".agents/rules/00-core.md"), "governance_infra");
  assert.equal(getSensitiveCategory("scripts/verify-docs.mjs"), "governance_infra");
  assert.equal(getSensitiveCategory("AGENTS.md"), "governance_infra");
  assert.equal(getSensitiveCategory(".claude/settings.json"), "governance_infra");
  assert.equal(getSensitiveCategory("CLAUDE.md"), "governance_infra");
  assert.equal(getSensitiveCategory(".mcp.json"), "governance_infra");
  assert.equal(getSensitiveCategory(".github/workflows/ci.yml"), "governance_infra");

  assert.equal(getSensitiveCategory("app/src/main/java/com/personal/apptruyen/ui/home/HomeScreen.kt"), null);

  const signals = assessTestIntegrity(
    "assertEquals(1, a)\nassertEquals(2, b)",
    "@Disabled\nassertTrue(a > 0)",
  );
  assert.ok(signals.some((s) => s.includes("fewer assertion")));
  assert.ok(signals.some((s) => s.includes("@Disabled")));
  assert.ok(signals.some((s) => s.includes("relaxes matcher")));
});

test("TC-04: hasUnsafeWindowsPathQuirks blocks trailing dot/space, ADS, UNC, and reserved device names", () => {
  const quirky = [
    "AGENTS.md.",
    "AGENTS.md ",
    "AGENTS.md::$DATA",
    ".agents./hooks.json",
    "\\\\server\\share\\a.md",
    "//server/share/a.md",
    "docs/NUL",
    "docs/CON.txt",
    "docs/COM1.md",
  ];
  for (const p of quirky) {
    assert.equal(hasUnsafeWindowsPathQuirks(p), true, `Expected quirk rejected: ${p}`);
  }
  assert.equal(hasUnsafeWindowsPathQuirks("docs/architecture.md"), false);
  assert.equal(hasUnsafeWindowsPathQuirks("D:\\AppTruyen\\docs\\architecture.md"), false);
});

test("TC-01/TC-02: normalizeRepoPath & resolveRealPath detect outside paths and symlink traversal", () => {
  const tmpBase = fs.mkdtempSync(path.join(os.tmpdir(), "apptruyen-gp-"));
  try {
    const repo = path.join(tmpBase, "repo");
    fs.mkdirSync(path.join(repo, "docs"), { recursive: true });
    const outsideSecret = path.join(tmpBase, "keystore.properties");
    fs.writeFileSync(outsideSecret, "storePassword=secret", "utf8");

    assert.equal(isPathOutsideRepo(normalizeRepoPath("../keystore.properties", repo)), true);
    assert.equal(normalizeRepoPath(path.join(repo, "docs", "architecture.md"), repo), "docs/architecture.md");
    assert.equal(isPathOutsideRepo(normalizeRepoPath("docs/architecture.md", repo)), false);

    // Attempt symlink/junction test when OS permits creating symlinks
    const linkPath = path.join(repo, "docs", "leak.md");
    let linked = false;
    try {
      fs.symlinkSync(outsideSecret, linkPath);
      linked = true;
    } catch {
      linked = false;
    }
    if (linked) {
      const real = resolveRealPath("docs/leak.md", repo);
      assert.equal(isSecretPath(real), true);
      assert.equal(isPathOutsideRepo(normalizeRepoPath("docs/leak.md", repo)), true);
    }
  } finally {
    fs.rmSync(tmpBase, { recursive: true, force: true });
  }
});

test("TC-08: isFastTrackEligible allows small pure UI/strings edits and blocks ThemeViewModel, side-effects, and allowMultiple", () => {
  assert.equal(
    isFastTrackEligible(
      "app/src/main/java/com/personal/apptruyen/ui/theme/Color.kt",
      "val Primary = Color(0xFF111111)",
      "val Primary = Color(0xFF222222)",
      1,
      { allowMultiple: false, matchCount: 1 },
    ),
    true,
  );
  assert.equal(
    isFastTrackEligible(
      "app/src/main/res/values/strings.xml",
      "<string name=\"ok\">OK</string>",
      "<string name=\"ok\">Đồng ý</string>",
      1,
      { allowMultiple: false, matchCount: 1 },
    ),
    true,
  );

  // Must block ThemeViewModel.kt inside ui/theme/!
  assert.equal(
    isFastTrackEligible(
      "app/src/main/java/com/personal/apptruyen/ui/theme/ThemeViewModel.kt",
      "val dark = false",
      "val dark = true",
      1,
      { allowMultiple: false, matchCount: 1 },
    ),
    false,
  );

  // Must scan BOTH targetText and replacementText (removing LaunchedEffect must NOT fast-track!)
  assert.equal(
    isFastTrackEligible(
      "app/src/main/java/com/personal/apptruyen/ui/components/Banner.kt",
      "LaunchedEffect(Unit) { load() }",
      "// removed",
      2,
      { allowMultiple: false, matchCount: 1 },
    ),
    false,
  );

  // Must reject allowMultiple, matchCount !== 1, and > 60 lines
  assert.equal(
    isFastTrackEligible(
      "app/src/main/java/com/personal/apptruyen/ui/theme/Color.kt",
      "val A = 1",
      "val A = 2",
      1,
      { allowMultiple: true, matchCount: 1 },
    ),
    false,
  );
  assert.equal(
    isFastTrackEligible(
      "app/src/main/java/com/personal/apptruyen/ui/theme/Color.kt",
      "val A = 1",
      "val A = 2",
      1,
      { allowMultiple: false, matchCount: 2 },
    ),
    false,
  );
  assert.equal(
    isFastTrackEligible(
      "app/src/main/java/com/personal/apptruyen/ui/theme/Color.kt",
      "val A = 1",
      "val A = 2",
      60,
      { allowMultiple: false, matchCount: 1 },
    ),
    true,
  );
  assert.equal(
    isFastTrackEligible(
      "app/src/main/java/com/personal/apptruyen/ui/theme/Color.kt",
      "val A = 1",
      "val A = 2",
      61,
      { allowMultiple: false, matchCount: 1 },
    ),
    false,
  );
});
