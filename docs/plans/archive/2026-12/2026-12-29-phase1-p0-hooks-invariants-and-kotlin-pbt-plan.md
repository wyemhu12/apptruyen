# Plan: Đợt 1 (P0) — Hook Security Hardening, Tier 2 Invariants Gate, and Kotlin Property-Based Testing

- **Status**: Completed
- **Revision**: 2
- **Date**: 2026-12-29
- **Author**: Technical Planner (`[PLANNER_MODEL: Gemini 4 Neon (XHigh)]`)
- **Risk Tier**: Tier 2 — High-Risk (modifies `.agents/**`, `scripts/verify-plan.mjs`, `app/build.gradle.kts`, `BaseScraper.kt`, `SsTruyenScraper.kt`, `WikidichScraper.kt`, `StoryRepository.kt`, `WebViewContentLoader.kt`)

## Goal

Adopt Đợt 1 (P0 + Hook Security Hardening) engineering and governance upgrades into AppTruyen across four tightly scoped workstreams:

1. **Workstream 1A — Hook & Command-Policy Security Hardening (`.agents/scripts/`)**: Close three concrete security bypasses in `command-policy.js` (`isReadCmdlet()` quoted positional paths, `evaluateGradle()` BatBadBut `cmd.exe /c` metacharacters and quoted flags/tasks, and comma-delimited secret references) and replace regex `.*` + naive `split(";")` in `post-tool-use.js:isVerificationCommand()` with quote-aware segmentation, strict tokenization, and a mandatory full build/test/lint task gate.
2. **Workstream 1B — Tier 2 `Invariants (requires / ensures)` Plan Gate**: Update `planner/agent.md`, `reviewer/agent.md` (strictly `<= 3,800` chars), and `scripts/verify-plan.mjs` with a backward-compatible CRLF-safe `checkTestContractInvariants()` check (`PASS` / `INFO` / `WARN` `MISSING_INVARIANTS`) plus unit and CLI tests in `verify-scripts.test.js`.
3. **Workstream 1C — Kotlin Property-Based Testing (`kotest-property:6.3.0`) + Targeted Edge-Case Fixes**: Add standalone `io.kotest:kotest-property:6.3.0` on JUnit 5, fix three verified security/sanitization edge-case bugs (`localhost` prefix spoofing across `BaseScraper` + `SsTruyenScraper` + `WikidichScraper` + `StoryRepository`, single-pass nested tag recombination in `BaseScraper.cleanHtml()`, and malformed DNS label / userinfo acceptance in `WebViewContentLoader`), and add seven deterministic `*PropertyTest.kt` suites covering all eight target Kotlin modules.
4. **Workstream 1D — CoALA Memory & Documentation Sync**: Record Đợt 1 lessons learned in `docs/memory/episodes/governance-build-ci.md` (keeping `docs/memory/INDEX.md` `<= 8,192` bytes) and synchronize `docs/changelog.md`, `docs/progress.md`, and `docs/plans/INDEX.md`.

## Out of Scope

- **Đợt 2 (P1)**: Kotlin `@JvmInline value class` nominal types and `pl.droidsonroids.pitest:0.3.0` on-demand mutation testing.
- **Đợt 3 (P2)**: Automated Architecture Fitness Gate (`AF-AT-*`), Docs↔Build/Host Parity Gate, and Kotlin `extraWarnings` / Lint ratchet.
- **PowerShell 7 installation**: `pwsh.exe` is already installed on this Windows host; all project verification commands continue targeting PowerShell 5.1 syntax (`;` chaining).
- **App runtime UI/schema/manifest changes**: Zero edits to `AndroidManifest.xml`, `AppDatabase` or Room migrations, Compose screens, ViewModels, or Vietnamese `strings.xml`.
- **Release packaging**: Never run `assembleRelease` or `bundleRelease`.
- **Non-buggy PBT target modules**: `NavigationUtils.kt`, `TextReplacementHelper.kt`, `BackupRepository.kt`, `TtsAuthorNoteSkipHelper.kt`, `VieNeuTextChunker.kt`, and `TtsPlaybackStateMachine.kt` exhibited zero production invariant defects during source inspection and remain untouched in `src/main/`.

## Skills Loaded & Applied

- **`.agents/rules/01-workflow.md`** — Applied Tier 2 High-Risk routing, governance character/byte caps (`@reviewer <= 3,800`, `@planner <= 10,000`, `always_on <= 6,000`), Test Failure Triage rules (zero test weakening, zero new `try/catch` in existing test edits), and V3.1 Ask-Once scope declaration.
- **`.agents/rules/02-scraping.md`** — Applied scraper invariants: keep `BaseScraper` pure helpers unit-testable offline, preserve HTTPS upgrade + `MockWebServer` localhost compatibility, and enforce strict `WebViewContentLoader` domain/URL boundaries.
- **`.agents/rules/03-vietnamese-ui.md`** — Applied STE-lite documentation standards (active voice, canonical terminology, zero banned fluff words, POSIX links) for `docs/**` updates.
- **Subtree Contracts** — Read `app/src/main/java/com/personal/apptruyen/data/AGENTS.md`, `app/src/main/java/com/personal/apptruyen/tts/AGENTS.md`, and `app/src/main/java/com/personal/apptruyen/ui/AGENTS.md` (zero circular dependencies, zero `!!`/`GlobalScope`/`runBlocking` in `src/main/`, deterministic virtual-time tests with zero `Thread.sleep`).
- **`.agents/skills/apptruyen-investigate/SKILL.md`** — Executed read-only `/blast-radius` caller enumeration across `app/src/main`, `app/src/test`, `.agents/`, and `scripts/`, plus CoALA episodic recall from `docs/memory/INDEX.md` and `docs/memory/episodes/governance-build-ci.md`.

## Assumptions & Dependencies

### Grounded Evidence (`[SRC]`, `[CMD]`, `[URL]`)

- `[SRC]` `.agents/scripts/command-policy.js:380` — `if (t.quoted) continue;` inside `isReadCmdlet()` skips `isSafeReadPath()` for every quoted positional argument (allowing `Get-Content "C:\Windows\win.ini"` and `Get-Content "..\outside.txt"`).
- `[SRC]` `.agents/scripts/command-policy.js:222-270` — `evaluateGradle()` does not reject quoted executable/flags/tasks (`tokens[i].quoted`) and allows `^`, `%`, `!`, `,` inside quoted `--tests`/`--configuration`/`--dependency` values passed to `gradlew.bat` (`cmd.exe /c` BatBadBut / PowerShell 5.1 array splitting).
- `[SRC]` `.agents/scripts/command-policy.js:87-105` — `SECRET_REFERENCE_RE` anchors `.env` only on `(?:^|[\s\\/:-])`, and `tokenReferencesSecret()` splits only on `/[:=]/`, missing comma-delimited or quoted forms such as `Get-Content "foo,.env"` and `Get-Content a,.env.local`.
- `[SRC]` `.agents/scripts/hooks/post-tool-use.js:23,63-70` — `isVerificationCommand()` uses `GRADLE_VERIFY_RE` with greedy `.*` and naive `trimmed.split(";")`, does not reject `&`/`&&`/`||`/`$(`/`@(`/unmatched quotes/control chars, accepts quoted `; .\gradlew.bat testDebugUnitTest` inside `echo "..."`, and allows standalone `ktlintCheck` to clear `dirty`.
- `[SRC]` `.agents/scripts/hooks/hooks.test.js:44-45` — Existing assertions test `".\\gradlew.bat ktlintCheck; .\\gradlew.bat testDebugUnitTest"` (`true`) and `".\\gradlew.bat testDebugUnitTest; echo hi"` (`false`). No existing test expects standalone `ktlintCheck` to clear `dirty`, so zero Loại C edits to existing assertions are required.
- `[SRC]` `.agents/scripts/guard-paths.js:343` — `assessTestIntegrity()` flags any existing test edit with positive delta of `/\btry\s*\{|\brunCatching\s*\{/g`. New Node `node:test` temp-dir cases in `verify-scripts.test.js` and `hooks.test.js` MUST use `t.after(() => fs.rmSync(...))` instead of `try { ... } finally { ... }`.
- `[SRC]` `.agents/agents/planner/agent.md:1-39` and `.agents/agents/reviewer/agent.md:1-40` — Current sizes measured via `[CMD]`: `planner/agent.md` = `1,608` chars / `1,610` bytes (cap `<= 10,000` chars); `reviewer/agent.md` = `2,526` chars / `2,530` bytes (strict cap `<= 3,800` chars); `docs/memory/INDEX.md` = `1,135` chars / `1,139` bytes (cap `<= 8,192` bytes).
- `[SRC]` `scripts/verify-plan.mjs:19-56` — Exports `REQUIRED_SECTIONS` and `verifyPlanContent(markdown)` returning `{ ok, errors, criticRequired }`; lacks `checkTestContractInvariants()` and `warnings`.
- `[SRC]` `app/src/main/java/com/personal/apptruyen/data/remote/BaseScraper.kt:216-223,356-366` — `cleanHtml()` runs `CLEAN_TAG_REGEX` in a single pass (leaving recombined tags like `<scr<script>ipt>` intact); `validateCoverUrl()` uses naive `startsWith("http://localhost")` / `startsWith("http://127.0.0.1")` (allowing `http://localhost.evil.com/...` and `http://127.0.0.1.evil.com/...` to skip HTTPS upgrade) and accepts `startsWith("http")` without checking `http://` or `https://`.
- `[SRC]` `app/src/main/java/com/personal/apptruyen/data/remote/SsTruyenScraper.kt:658-664`, `app/src/main/java/com/personal/apptruyen/data/remote/WikidichScraper.kt:827-835`, and `app/src/main/java/com/personal/apptruyen/data/repository/StoryRepository.kt:967-977` — All three sibling HTTP→HTTPS upgrade helpers duplicate the identical `startsWith("http://localhost")` / `startsWith("http://127.0.0.1")` prefix bug.
- `[SRC]` `app/src/main/java/com/personal/apptruyen/data/remote/WebViewContentLoader.kt:46-66` — `isAllowedDomain()` uses `trimEnd('.')` and `endsWith(".$normalizedDomain")` without validating DNS labels, so malformed hosts such as `".sstruyen.pics"`, `"a..sstruyen.pics"`, `"sstruyen.pics.."`, and `"evil.com/.sstruyen.pics"` falsely pass; `isAllowedUrl()` does not reject non-null `uri.userInfo` (such as `https://evil.com@sstruyen.pics/doc`).
- `[SRC]` `app/src/main/java/com/personal/apptruyen/ui/auth/SourceLoginScreen.kt:231` and `app/src/main/java/com/personal/apptruyen/data/remote/auth/SourceAuthManager.kt:56` — `SourceLoginScreen` calls `WebViewContentLoader.isAllowedDomain(uri.host, config.allowlistHosts)` with standard DNS domains (`wikicv.org`, `wikicv.net`, `forum.dichtienghoa.com`), fully compatible with RFC-1123 host-label validation.
- `[SRC]` Inspected target Kotlin modules with zero production defects requiring code edits: `NavigationUtils.kt:1-54`, `TextReplacementHelper.kt:1-227`, `BackupRepository.kt:83-107`, `TtsAuthorNoteSkipHelper.kt:1-446` (+ `TtsAuthorNotePatterns.kt:1-436`), `VieNeuTextChunker.kt:1-506`, and `TtsPlaybackStateMachine.kt:1-181`.
- `[CMD]` Baseline governance check: `node --test .agents/scripts/*.test.js .agents/scripts/hooks/*.test.js; node scripts/verify-docs.mjs; node scripts/sync-plans-index.mjs --check` -> `21/21 pass`, `always_on rule chars: 5385 / 6000`, `DOCS_VERIFIED OK`, `[sync-plans-index] PASS`.
- `[URL]` Kotest 6.3.0 Maven Central / GitHub Release (`v6.3.0`, released Dec 2026) and Kotest standalone `kotest-property` docs (`https://github.com/kotest/kotest/releases/tag/v6.3.0`, `https://kotest.io/docs/proptest/property-test-config.html`): `io.kotest:kotest-property:6.3.0` requires Kotlin `>= 2.2` and JDK `>= 11`, resolves `kotest-property-jvm:6.3.0` via Gradle Module Metadata, and runs standalone inside JUnit 5 `@Test` + `runTest { checkAll(...) }` without `kotest-runner-junit5`.

### Blast-Radius Analysis (`/blast-radius`)

| Target File / Symbol | Direct Callers (`src/main` / scripts) | Affected Tests | State / Persistence / Security Contract Impact |
| :--- | :--- | :--- | :--- |
| `.agents/scripts/command-policy.js` (`evaluateCommand`, `tokenizeCommand`) | `.agents/scripts/code-freeze-guard.js:20,267`; new import in `.agents/scripts/hooks/post-tool-use.js` | `.agents/scripts/command-policy.test.js`, `.agents/scripts/code-freeze-guard.test.js`, `.agents/scripts/hooks/hooks.test.js` | Hardens PreToolUse shell allowlist; keeps all documented PowerShell 5.1 verification commands auto-allowed. |
| `.agents/scripts/hooks/post-tool-use.js` (`isVerificationCommand`) | `.agents/scripts/hooks/post-tool-use.js:86` (invoked by `.agents/hooks.json` PostToolUse hook) | `.agents/scripts/hooks/hooks.test.js` | Controls `.verify_state.json` `dirty` flag checked by `stop-gate.js`; standalone `ktlintCheck` no longer clears `dirty`. |
| `scripts/verify-plan.mjs` (`verifyPlanContent`, `checkTestContractInvariants`) | CLI `node scripts/verify-plan.mjs <plan>` (used by `@planner`, `@reviewer`, CI) | `.agents/scripts/verify-scripts.test.js` | Additive `warnings` + `invariantsCheck` fields; `ok` and exit code `0` stay 100% backward compatible for existing and archived plans. |
| `app/build.gradle.kts` (`dependencies`) | Gradle `testDebugUnitTest` classpath only (`testImplementation`) | All 51 existing suites + 7 new `*PropertyTest.kt` suites | Zero APK/DEX/runtime impact (`testImplementation` only); no ProGuard, Room, or Compose impact. |
| `app/src/main/java/com/personal/apptruyen/data/remote/BaseScraper.kt` (`cleanHtml`, `validateCoverUrl`, new `isLocalhostHttpUrl`) | `BaseScraper.extractChapterText:247`; `SsTruyenScraper.kt:155,380,658,686`; `WikidichScraper.kt:830`; `StoryRepository.kt:956,967,1003,1010` | `LacaTruyenApiTest.kt`, `SsTruyenScraperTest.kt`, `WikidichScraperTest.kt`, `StoryRepositoryTest.kt`, new `ScraperSecurityPropertyTest.kt` | Preserves `MockWebServer` `http://localhost` / `http://127.0.0.1` tests; enforces HTTPS upgrade on spoofed hosts and fixed-point HTML stripping; zero Room schema changes. |
| `app/src/main/java/com/personal/apptruyen/data/remote/WebViewContentLoader.kt` (`isAllowedDomain`, `isAllowedUrl`) | `WebViewContentLoader.loadContent:116,151`; `ui/auth/SourceLoginScreen.kt:231` | `WebViewContentLoaderTest.kt`, new `ScraperSecurityPropertyTest.kt` | Hardens both headless chapter WebView and Wikidich SSO login WebView against malformed host labels and URL userinfo spoofing; zero valid domain regressions. |

## Verified Versions

| Dependency / Tool | Verified Version | Scope / Verification Source |
| :--- | :--- | :--- |
| `io.kotest:kotest-property` | `6.3.0` | **NEW (`testImplementation` only)** — Verified latest stable release on Maven Central (published Dec 18–19, 2026; GitHub tag `v6.3.0`). Requires Kotlin `>= 2.2` and JDK `>= 11`; Gradle Module Metadata resolves `kotest-property-jvm:6.3.0` automatically. Standalone with JUnit 5 (no `kotest-runner-junit5` or `kotest-assertions-core` needed). |
| Kotlin | `2.4.21` (JVM 17) | Existing pinned (`build.gradle.kts:4`, `app/build.gradle.kts:64-67`) |
| JUnit Jupiter | `5.11.4` (`useJUnitPlatform()`) | Existing pinned (`app/build.gradle.kts:183-184,200`) |
| `kotlinx-coroutines-test` | `1.11.0` | Existing pinned (`app/build.gradle.kts:186`) |
| `okhttp3` / `mockwebserver3` | `5.3.2` | Existing pinned (`app/build.gradle.kts:152,187`) |
| `org.json:json` | `20260522` | Existing pinned (`app/build.gradle.kts:188`) |
| `org.jlleitschuh.gradle.ktlint` | `14.2.0` | Existing pinned (`build.gradle.kts:10`) |

## Caller-First Design Sketch

### 1A. `.agents/scripts/command-policy.js` & `.agents/scripts/hooks/post-tool-use.js`

```js
// command-policy.js — exported shared constants for Gradle verification parity
export const GRADLE_SAFE_FLAG_RE =
  /^(?:--info|--stacktrace|--no-daemon|--offline|--console=plain|--rerun-tasks|--continue|--tests|--configuration|--dependency|-q|--quiet|--warning-mode=\w+)$/;
export const GRADLE_VALUE_FLAGS = new Set(["--tests", "--configuration", "--dependency"]);
export const GRADLE_BAT_UNSAFE_VALUE_RE = /[\^%!,]/;

const SECRET_REFERENCE_RE =
  /keystore|\.jks\b|local\.properties|(?:^|[\s\\/:"',=;-])\.env(?:\b|\.)|printenv|\benv:|Get-ChildItem\s+env|\.ssh\b|\.claude\b|git-credentials|\.gradle[\\/]gradle\.properties|hkcu:|hklm:|\.android\b|adbkey|\.config[\\/]gh\b|\bgoogle-services\.json\b|\bid_(?:rsa|ed25519|ecdsa|dsa)\b/i;

function tokenReferencesSecret(tok) {
  if (isSecretPath(tok)) return true;
  return String(tok)
    .split(/[:=,]/)
    .some((part) => {
      const trimmed = part.trim();
      return Boolean(trimmed) && isSecretPath(trimmed);
    });
}

// evaluateGradle(tokens, isPlanApproved):
// 1. Reject quoted executable (`tokens[0].quoted`) with `{ decision: "ask", reason: ... }`.
// 2. Reject quoted flags/tasks (`tokens[i].quoted`) inside the loop.
// 3. For `GRADLE_VALUE_FLAGS` values (quoted or unquoted): trim first (`const val = tokens[i].text.trim()`),
//    then reject empty/blank, leading `-`, `GRADLE_BAT_UNSAFE_VALUE_RE` (`^`, `%`, `!`, `,`),
//    or any known Gradle task name (`ALL_KNOWN_GRADLE_TASKS.has(val.replace(/^(?::?[\w-]+)*:/, ""))`).

// isReadCmdlet(tokens, repoRoot):
// 1. Reject quoted cmdlet name (`tokens[0].quoted`).
// 2. Track `sawPattern` and `sawPath`.
// 3. Only parse `-flag` when `!t.quoted && t.text.startsWith("-")`.
//    - In `-path` / `-literalpath`: consume next token, require `isSafeReadPath(tokens[i].text, repoRoot)`, and set `sawPath = true`.
// 4. Allow `-pattern` ONLY when `cmd === "select-string"`; set `sawPattern = true`.
// 5. Reject `-filter` values containing `/`, `\`, or `..`.
// 6. For every positional argument (QUOTED OR UNQUOTED):
//    - If `cmd === "select-string" && !sawPattern`: treat this first positional arg as pattern (`sawPattern = true`).
//    - Otherwise: require `isSafeReadPath(t.text, repoRoot)` and set `sawPath = true`; reject immediately if false.
// 7. If `cmd === "select-string" && !sawPath`: return false.
// 8. In `isSafeRepoOperand()`: also reject `hasUnsafeWindowsPathQuirks(raw)` and drive-relative `^[A-Za-z]:(?![\\/])`.
```

```js
// post-tool-use.js — strict quote-aware verification command parser
const FULL_VERIFY_TASKS = new Set([
  "compileDebugKotlin",
  "testDebugUnitTest",
  "assembleDebug",
  "lint",
  "lintDebug",
]);
const ALLOWED_VERIFY_TASKS = new Set([
  ...FULL_VERIFY_TASKS,
  "ktlintCheck",
  "compileDebugUnitTestKotlin",
]);

function splitTopLevelSemicolonsStrict(command) {
  // Tracks `inDouble` and `inSingle` (mutually exclusive); splits only on unquoted `;`;
  // returns null if either quote remains unmatched at EOF.
}

export function isVerificationCommand(rawCommand) {
  if (typeof rawCommand !== "string") return false;
  if (/[\r\n\u0085\u2028\u2029\u0000]/.test(rawCommand)) return false;
  if (/[^\t\x20-\x7E]/.test(rawCommand)) return false;
  const trimmed = rawCommand.trim();
  if (!trimmed || /[|<>&`]|\$\(|@\(/.test(trimmed)) return false;

  const segments = splitTopLevelSemicolonsStrict(trimmed);
  if (!segments || segments.length === 0) return false;
  const last = segments[segments.length - 1];
  const tokens = tokenizeCommand(last);
  if (!tokens || tokens.length < 2 || tokens[0].quoted) return false;

  const exe = tokens[0].text.replace(/\\/g, "/").replace(/^\.\//, "").toLowerCase();
  if (exe !== "gradlew" && exe !== "gradlew.bat") return false;

  let sawFullVerifyTask = false;
  for (let i = 1; i < tokens.length; i += 1) {
    if (tokens[i].quoted) return false;
    const token = tokens[i].text;
    if (token.startsWith("-")) {
      if (!GRADLE_SAFE_FLAG_RE.test(token)) return false;
      if (GRADLE_VALUE_FLAGS.has(token)) {
        i += 1;
        if (i >= tokens.length) return false;
        const val = tokens[i].text.trim();
        if (!val || val.startsWith("-") || GRADLE_BAT_UNSAFE_VALUE_RE.test(val)) return false;
      }
      continue;
    }
    const taskName = token.replace(/^(?::?[\w-]+)*:/, "");
    if (!ALLOWED_VERIFY_TASKS.has(taskName)) return false;
    if (FULL_VERIFY_TASKS.has(taskName)) sawFullVerifyTask = true;
  }
  return sawFullVerifyTask;
}
```

### 1B. `scripts/verify-plan.mjs` (`checkTestContractInvariants`)

```js
// scripts/verify-plan.mjs
const CLOSED_PLAN_STATUSES = new Set(["completed", "superseded"]);

export function checkTestContractInvariants(markdown, criticRequired = false, options = {}) {
  const text = String(markdown || "");
  const headerStatus = options.status !== undefined ? options.status : parsePlanHeader(text).status;
  if (!criticRequired) {
    return { status: "INFO", code: null, message: "Non-Tier-2 plan; invariants check informational." };
  }
  if (headerStatus && CLOSED_PLAN_STATUSES.has(String(headerStatus).toLowerCase())) {
    return { status: "INFO", code: null, message: "Closed plan; invariants warning skipped." };
  }
  const lines = text.replace(/\r\n/g, "\n").replace(/\r/g, "\n").split("\n");
  // Fence-aware scan: collect lines strictly AFTER `^##\s+Test Contract\b` until next `^##\s+`.
  const body = bodyLines.join("\n");
  const hasRequires = /\brequires\b/i.test(body);
  const hasEnsures = /\bensures\b/i.test(body);
  if (hasRequires && hasEnsures) {
    return { status: "PASS", code: null, message: "Test Contract defines requires and ensures invariants." };
  }
  const missing = [!hasRequires && "requires", !hasEnsures && "ensures"].filter(Boolean);
  return {
    status: "WARN",
    code: "MISSING_INVARIANTS",
    message: `Tier 2 plan ## Test Contract is missing invariant keyword(s): ${missing.join(", ")}`,
  };
}
// verifyPlanContent(markdown) returns `{ ok, errors, warnings, criticRequired, invariantsCheck }`.
// CLI logs each warning via `console.warn(\`WARN [MISSING_INVARIANTS]: ${w}\`)` and keeps exit code 0 when `ok === true`.
```

### 1C. Kotlin Security/Sanitization Fixes & Kotest Property Suite Pattern

```kotlin
// BaseScraper.kt — bounded fixed-point HTML stripping + exact localhost URL predicate
protected fun cleanHtml(html: String): String {
    var cleaned =
        html
            .replace(CLEAN_BR_REGEX, "\n")
            .replace(CLEAN_P_OPEN_REGEX, "\n")
            .replace("</p>", "\n", ignoreCase = true)
    for (pass in 0 until MAX_CLEAN_HTML_PASSES) {
        val next = cleaned.replace(CLEAN_TAG_REGEX, "")
        if (next == cleaned) break
        cleaned = next
    }
    if (CLEAN_TAG_REGEX.containsMatchIn(cleaned)) {
        cleaned = cleaned.replace("<", "").replace(">", "")
    }
    return cleaned.replace(CLEAN_NEWLINES_REGEX, "\n\n").trim()
}

protected fun validateCoverUrl(url: String?): String {
    val valid =
        url?.trim()?.takeIf {
            it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true)
        } ?: return ""
    return when {
        valid.startsWith("https://", ignoreCase = true) -> "https://${valid.substring(8)}"
        isLocalhostHttpUrl(valid) -> valid
        else -> "https://${valid.substring(7)}"
    }
}

companion object {
    const val MAX_CLEAN_HTML_PASSES = 16
    val CLEAN_BR_REGEX = Regex("<br\\s*/?>", RegexOption.IGNORE_CASE)
    val CLEAN_P_OPEN_REGEX = Regex("<p[^>]*>", RegexOption.IGNORE_CASE)

    internal fun isLocalhostHttpUrl(url: String): Boolean {
        val httpUrl = url.trim().toHttpUrlOrNull() ?: return false
        if (httpUrl.scheme != "http") return false
        val host = httpUrl.host.lowercase(Locale.ROOT)
        return host == "localhost" || host == "127.0.0.1"
    }
}

// WikidichScraper.kt (`internal fun fixUrl`), SsTruyenScraper.kt (`upgradeLegacyHttpUrl`),
// and StoryRepository.kt (`upgradeToHttps`) all `.trim()`, match `http://` / `https://` with
// `ignoreCase = true` + `substring(7)` / `substring(8)`, and delegate localhost checks to
// `BaseScraper.isLocalhostHttpUrl(trimmed)`:
internal fun fixUrl(url: String): String {
    val trimmed = url.trim()
    return when {
        trimmed.startsWith("https://", ignoreCase = true) -> "https://${trimmed.substring(8)}"
        BaseScraper.isLocalhostHttpUrl(trimmed) -> trimmed
        trimmed.startsWith("http://", ignoreCase = true) -> "https://${trimmed.substring(7)}"
        trimmed.startsWith("//") -> "https:$trimmed"
        trimmed.startsWith("/") -> "$baseUrl$trimmed"
        else -> "$baseUrl/$trimmed"
    }
}
```

```kotlin
// WebViewContentLoader.kt — RFC-1123 host-label validation & userInfo rejection
private val VALID_HOST_LABEL_REGEX = Regex("^[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?$")

fun isAllowedUrl(
    url: String?,
    allowedDomains: Collection<String> = ALLOWED_DOMAINS,
): Boolean {
    if (url.isNullOrBlank()) return false
    val uri = runCatching { URI(url.trim()) }.getOrNull() ?: return false
    if (!uri.scheme.equals("https", ignoreCase = true)) return false
    if (uri.rawUserInfo != null) return false
    return isAllowedDomain(uri.host, allowedDomains)
}

fun isAllowedDomain(
    host: String?,
    allowedDomains: Collection<String> = ALLOWED_DOMAINS,
): Boolean {
    val raw = host?.trim()?.lowercase(Locale.ROOT) ?: return false
    if (raw.isEmpty()) return false
    val normalizedHost = if (raw.endsWith('.')) raw.dropLast(1) else raw
    if (normalizedHost.isEmpty() || normalizedHost.length > 253) return false
    if (!normalizedHost.split('.').all { VALID_HOST_LABEL_REGEX.matches(it) }) return false
    return allowedDomains.any { domain ->
        val normalizedDomain = domain.trim().lowercase(Locale.ROOT).trimEnd('.')
        normalizedDomain.isNotEmpty() &&
            (normalizedHost == normalizedDomain || normalizedHost.endsWith(".$normalizedDomain"))
    }
}
```

```kotlin
// Standard deterministic JUnit 5 + kotest-property:6.3.0 pattern (all 7 *PropertyTest.kt files)
@Test
fun `property name`() =
    runTest {
        checkAll(PropTestConfig(seed = 20261229L, iterations = 100), generator1, generator2) { a, b ->
            assertEquals(expected, actual)
        }
    }
```

## Technical Plan

### Workstream 1A — Hook & Command-Policy Security Hardening

- `[MODIFY]` `.agents/scripts/command-policy.js`
  - Import `hasUnsafeWindowsPathQuirks` from `./guard-paths.js`; export `GRADLE_SAFE_FLAG_RE`, `GRADLE_VALUE_FLAGS`, and `GRADLE_BAT_UNSAFE_VALUE_RE`.
  - Harden `isSafeRepoOperand()` with `hasUnsafeWindowsPathQuirks(raw)` and drive-relative rejection (`^[A-Za-z]:(?![\\/])`).
  - Harden `isReadCmdlet()`: remove `if (t.quoted) continue;`, reject quoted cmdlet names, parse `-flag` only when `!t.quoted`, set `sawPath = true` inside `-path` / `-literalpath` after `isSafeReadPath()` succeeds as well as on positional path args, scope `-pattern` and first positional pattern exclusively to `select-string`, validate all path arguments (quoted or unquoted) via `isSafeReadPath()`, block `..` in `-filter`, and require `sawPath` on `select-string`.
  - Harden `evaluateGradle()`: reject quoted executable, flags, and tasks (`tokens[i].quoted`), trim `--tests`/`--configuration`/`--dependency` values (`const val = tokens[i].text.trim()`), and reject empty/blank values, leading `-`, `^`/`%`/`!`/`,` (`GRADLE_BAT_UNSAFE_VALUE_RE`), or any known Gradle task name (quoted or unquoted).
  - Harden `SECRET_REFERENCE_RE` and `tokenReferencesSecret()`: split on `/[:=,]/` with `.trim()` and match comma/quote/equals-delimited `.env`, `google-services.json`, and `id_*` key references as `deny`.
- `[MODIFY]` `.agents/scripts/command-policy.test.js`
  - Add positive and negative probes covering quoted repo paths (`Get-Content "docs/architecture.md"` -> `allow`), quoted outside/traversal paths (`Get-Content "C:\Windows\win.ini"`, `Get-Content "..\outside.txt"` -> `ask`), `Select-String` named and positional path probes (`Select-String -Pattern "foo" "docs/architecture.md"` -> `allow`; `Select-String -Pattern "foo" -Path "docs/architecture.md"` -> `allow`; `Select-String -LiteralPath "docs/architecture.md" -Pattern "foo"` -> `allow`; `Select-String "foo" "C:\Windows\win.ini"` -> `ask`; `Select-String -Pattern "foo" "..\outside.txt"` -> `ask`; `Select-String -Pattern "foo" -Path "..\outside.txt"` -> `ask`; `Select-String -Pattern "foo"` -> `ask`), Gradle BatBadBut / `,` / padded-value / quoted-task probes (`--tests "Foo^bar"`, `--tests "Foo%OS%"`, `--tests "Foo!OS!"`, `--tests "Foo,bar"`, `--tests " -x"`, `--tests " assembleRelease"`, `.\gradlew.bat "testDebugUnitTest"`, `".\gradlew.bat" testDebugUnitTest` -> `ask`), and comma-delimited secrets (`Get-Content "foo,.env"`, `Get-Content a,.env.local` -> `deny`). Preserve all existing assertions with zero new `try/catch`.
- `[MODIFY]` `.agents/scripts/hooks/post-tool-use.js`
  - Import `GRADLE_BAT_UNSAFE_VALUE_RE`, `GRADLE_SAFE_FLAG_RE`, `GRADLE_VALUE_FLAGS`, and `tokenizeCommand` from `../command-policy.js`.
  - Remove `GRADLE_VERIFY_RE` and rewrite `isVerificationCommand()` using strict ASCII/control-char rejection, shell operator rejection (`|`, `<`, `>`, `` ` ``, `&`, `&&`, `||`, `$(`, `@(`), quote-aware top-level `;` segmentation rejecting unmatched `"` or `'`, strict tokenization of the last segment, unquoted `gradlew`/`gradlew.bat` + safe flags/tasks validation, and requiring at least one task in `FULL_VERIFY_TASKS` (`compileDebugKotlin`, `testDebugUnitTest`, `assembleDebug`, `lint`, `lintDebug`).
- `[MODIFY]` `.agents/scripts/hooks/hooks.test.js`
  - Add positive probes (`.\gradlew.bat :app:compileDebugKotlin`, `.\gradlew.bat :app:lint`, `.\gradlew.bat lintDebug --no-daemon`, `.\gradlew.bat ktlintCheck testDebugUnitTest`, `.\gradlew.bat testDebugUnitTest --tests com.personal.apptruyen.FooTest`) and negative probes (standalone `.\gradlew.bat ktlintCheck`, `.\gradlew.bat compileDebugUnitTestKotlin`, `.\gradlew.bat tasks --tests testDebugUnitTest`, `echo "a; .\gradlew.bat testDebugUnitTest"`, `echo 'a; .\gradlew.bat testDebugUnitTest'`, `.\gradlew.bat testDebugUnitTest && echo hi`, `.\gradlew.bat testDebugUnitTest || echo hi`, `.\gradlew.bat testDebugUnitTest & echo hi`, `.\gradlew.bat testDebugUnitTest $(whoami)`, `.\gradlew.bat testDebugUnitTest --tests "Foo%OS%"`, `.\gradlew.bat "testDebugUnitTest"`, unmatched quotes, newlines). Preserve all existing assertions with zero new `try/catch`.

### Workstream 1B — Tier 2 `Invariants (requires / ensures)` Plan Gate

- `[MODIFY]` `.agents/agents/planner/agent.md`
  - Update section 2 item 7 to require explicit `Invariants (requires / ensures)` inside `## Test Contract` for logic, security, concurrency, persistence, scraper, or governance plans (projected size `~1,785` chars, cap `<= 10,000`).
- `[MODIFY]` `.agents/agents/reviewer/agent.md`
  - Update section 2 `[MAJOR]` rubric to include missing `Invariants (requires / ensures)` in `## Test Contract` for Tier 2 / logic / security plans (projected size `~2,609` chars, strict cap `<= 3,800`).
- `[MODIFY]` `scripts/verify-plan.mjs`
  - Import `parsePlanHeader` from `../.agents/scripts/plan-scope.js`.
  - Export `checkTestContractInvariants(markdown, criticRequired, options)` with CRLF-safe, fence-aware line scanning strictly after `^##\s+Test Contract\b` until next `^##\s+`, returning `PASS` / `INFO` / `WARN` (`MISSING_INVARIANTS`).
  - Include `warnings` and `invariantsCheck` in `verifyPlanContent()` return object without failing `ok` or exit code `0`; emit `WARN [MISSING_INVARIANTS]: ...` via `console.warn` in CLI mode.
- `[MODIFY]` `.agents/scripts/verify-scripts.test.js`
  - Add unit tests for `checkTestContractInvariants()` and `verifyPlanContent()` covering: Tier 2 open plan with both `requires` and `ensures` (`PASS`, 0 warnings), Tier 2 open plan missing either/both (`WARN` `MISSING_INVARIANTS`, `ok === true`), heading-only false-pass probe (`## Test Contract (requires / ensures)` with empty body -> `WARN`), CRLF (`\r\n`) input (`PASS`), non-Tier-2 plan (`INFO`), `Completed` / `Superseded` Tier 2 plan (`INFO`), and CLI `spawnSync` probe verifying exit code `0` + `MISSING_INVARIANTS` warning on stderr using `t.after(...)` cleanup (zero new `try/catch`).

### Workstream 1C — Kotlin Property-Based Testing (`kotest-property:6.3.0`) + Targeted Edge-Case Fixes

- `[MODIFY]` `app/build.gradle.kts`
  - Add `testImplementation("io.kotest:kotest-property:6.3.0")` under `// Testing`.
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/data/remote/BaseScraper.kt`
  - Add `MAX_CLEAN_HTML_PASSES = 16`, add `RegexOption.IGNORE_CASE` to `CLEAN_BR_REGEX` and `CLEAN_P_OPEN_REGEX`, and add `internal fun isLocalhostHttpUrl(url: String): Boolean` (using `okhttp3.HttpUrl.Companion.toHttpUrlOrNull()` and `Locale.ROOT`) in `companion object`.
  - Update `cleanHtml()` to strip tags to a bounded fixed point (`for (pass in 0 until MAX_CLEAN_HTML_PASSES)` with case-insensitive `</p>`, plus fallback `<`/`>` strip if tags remain after `MAX_CLEAN_HTML_PASSES`).
  - Update `validateCoverUrl()` to require `http://` or `https://` (case-insensitive), normalize scheme to lowercase, and delegate localhost exemption to `isLocalhostHttpUrl()`.
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/data/remote/SsTruyenScraper.kt`
  - Update `upgradeLegacyHttpUrl()` to `.trim()`, normalize `https://`/`http://` case-insensitively (`substring(8)`/`substring(7)`), and delegate localhost exemption to `BaseScraper.isLocalhostHttpUrl(trimmed)`.
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/data/remote/WikidichScraper.kt`
  - Change `fixUrl()` visibility from `private` to `internal` (for direct offline testing without mirror tests), `.trim()` input, match `https://`/`http://` with `ignoreCase = true` + `substring(8)`/`substring(7)` (preserving `//`, `/`, and relative URL branches), and delegate localhost exemption to `BaseScraper.isLocalhostHttpUrl(trimmed)`.
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/data/repository/StoryRepository.kt`
  - Update `upgradeToHttps()` to normalize `https://`/`http://` case-insensitively and delegate localhost exemption to `BaseScraper.isLocalhostHttpUrl(trimmed)`.
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/data/remote/WebViewContentLoader.kt`
  - Add `VALID_HOST_LABEL_REGEX`, update `isAllowedDomain()` to allow at most one trailing dot and validate every DNS label, and update `isAllowedUrl()` to reject non-null `uri.rawUserInfo`.
- `[NEW]` `app/src/test/java/com/personal/apptruyen/data/remote/ScraperSecurityPropertyTest.kt`
  - Property + edge-case tests (`PropTestConfig(seed = 20261229L, iterations = 100)`) for `BaseScraper.cleanHtml()` (zero surviving `<...>` tags, nested `<scr<script>ipt>`, idempotence, no `\n\n\n`, trimmed), `BaseScraper.isLocalhostHttpUrl()` + `validateCoverUrl()` + `SsTruyenScraper.upgradeLegacyHttpUrl()` + `WikidichScraper.fixUrl()` + `StoryRepository.upgradeToHttps()` (spoofed `localhost.evil.com`, `127.0.0.1.evil.com`, `localhost@evil.com`, uppercase `HTTP://`, valid `localhost`/`127.0.0.1` ports), and `WebViewContentLoader.isAllowedDomain()` / `isAllowedUrl()` (valid subdomains, deprecated `tangthuvien.*`, malformed dots/slashes, non-HTTPS schemes, `userInfo` injection).
- `[NEW]` `app/src/test/java/com/personal/apptruyen/ui/navigation/NavigationUtilsPropertyTest.kt`
  - Property tests (`iterations = 100`) for `encodeUrl`/`decodeUrl` and `encodeRouteParam`/`decodeRouteParam` round-trip on arbitrary non-blank Unicode/Vietnamese/URL strings, URL-safe output alphabet (`[A-Za-z0-9_-]`, zero `/`, `+`, `?`, `#`, `&`, `=`), blank sentinel handling, and non-throwing totality on arbitrary fuzzed decoder inputs.
- `[NEW]` `app/src/test/java/com/personal/apptruyen/util/TextReplacementHelperPropertyTest.kt`
  - Property tests (`iterations = 100`) for `parseReplacementItems(serializeReplacementItems(list)) == list` round-trip, non-throwing totality on arbitrary JSON strings, disabled no-op preservation, dot-character (`·`, `•`, `⋅`) removal when enabled, blank `from` skip invariance, case-sensitive vs case-insensitive rule behavior, and `applyAllReplacementItems` composition ordering.
- `[NEW]` `app/src/test/java/com/personal/apptruyen/data/repository/BackupMergePropertyTest.kt`
  - Property tests (`iterations = 100`) for `BackupRepository.mergeStoryReplacements`: blank identity (`merge("", y) == y`, `merge(x, "") == x`), idempotence (`parse(merge(x, x)) == parse(x)`), existing-wins prefix preservation, union key completeness, uniqueness preservation when `existing` has unique keys, and key-set associativity across three lists.
- `[NEW]` `app/src/test/java/com/personal/apptruyen/util/TtsAuthorNoteSkipHelperPropertyTest.kt`
  - Property tests (`iterations = 75`) for `computeTailScanStartIndex()` bounds (index `0` always protected), `filterChapterForTts()` non-empty guarantee (`ttsParagraphs.size in 1..input.size`), `skippedInlineIndices` bounds and `< ttsParagraphs.size` speakable guarantee, disabled no-op preservation (`result.ttsContent === processedContent`, `result.ttsParagraphs == splitParagraphs`, `result.skippedParagraphCount == 0`, `result.skippedInlineIndices.isEmpty()`), `sanitizeCustomMarkers()` idempotence/length/uniqueness, and `parseAllStoryConfigs`/`serializeAllStoryConfigs`/`mergeStoryConfigsJson` round-trip, clamping (`0..5`), and totality.
- `[NEW]` `app/src/test/java/com/personal/apptruyen/tts/vieneu/VieNeuTextChunkerPropertyTest.kt`
  - Property tests (`iterations = 75`) for `preprocessForVieNeu()` idempotence and separator/double-space absence, `splitIntoSentences()` non-empty trimmed output and non-whitespace character preservation, `splitTextIntoChunksWithGaps()` `gaps.size == (chunks.size - 1).coerceAtLeast(0)` + valid gap labels + parity with `splitTextIntoChunks()`, `syllableCount() >= 0` & `maxExpectedFrames() >= 13`, and `edgeSilence()`/`pausePadSamples()` bounds (`lead >= 0`, `tail >= 0`, `lead + tail <= wav.size`, `0 <= pad <= (pauseSeconds * sampleRate).toInt()`).
- `[NEW]` `app/src/test/java/com/personal/apptruyen/tts/TtsPlaybackStateMachinePropertyTest.kt`
  - Property tests (`iterations = 75`) for random action sequences (`Play`, `Pause`, `Stop`, `StartAutoAdvance`, `ContentLoaded`, `AdvanceTime`) on `TtsPlaybackStateMachine` inside `runTest` verifying `playWhenReady == isActiveOrBuffering`, `suppressNextPlay` only reachable in `Paused` after `PausedDuringAutoAdvance -> ContentLoaded` and consumed one-shot on next `onPlayRequested()`, exact timeout firing only while still `BufferingAutoAdvance`, calling `sm.onStopRequested()` at the end of every `checkAll` iteration so no 10s timeout coroutine leaks across iterations, plus pure companion invariants for `findNextSpeakableIndex`, `findPrevSpeakableIndex`, and `shouldProcessUtteranceDone`.

### Workstream 1D — CoALA Memory & Documentation

- `[MODIFY]` `docs/memory/episodes/governance-build-ci.md`
  - Append a concise dated episodic entry recording the Đợt 1 lessons learned (quoted PowerShell positional path bypass, BatBadBut `gradlew.bat` value hardening, quote-aware `post-tool-use.js` verification parser, Tier 2 `requires`/`ensures` plan gate, and `kotest-property` standalone JUnit 5 adoption + URL/HTML edge-case catches). Keep `docs/memory/INDEX.md` untouched (`1,139` bytes `<= 8,192` bytes).
- `[MODIFY]` `docs/changelog.md`
  - Add a concise Đợt 1 summary under `## [Unreleased]`.
- `[MODIFY]` `docs/progress.md`
  - Add Đợt 1 completion line and update `Cập nhật lần cuối` date.
- `[MODIFY]` `docs/plans/INDEX.md`
  - Regenerate via `node scripts/sync-plans-index.mjs` upon plan closure.

## Risks -> Technical Controls

| Risk | Severity | Technical Control |
| :--- | :--- | :--- |
| Hardening `isReadCmdlet()` or `evaluateGradle()` blocks legitimate verification commands | High | Preserve `Get-Content "docs/architecture.md"`, `Select-String -Pattern "x" docs/architecture.md`, and all `gradlew.bat` verification commands in `command-policy.test.js`; run full Node test suite before Android Gradle checks. |
| `post-tool-use.js` rejecting standalone `ktlintCheck` breaks existing tests or stop-gate flow | Medium | Verified `hooks.test.js:44` ends in `testDebugUnitTest` (unaffected); standard Android gate ends in `assembleDebug` (in `FULL_VERIFY_TASKS`). |
| `reviewer/agent.md` exceeds strict `3,800`-char governance budget | High | Measured exact baseline (`2,526` chars); planned addition is `~83` chars (`~2,609 <= 3,800`), enforced automatically by `node scripts/verify-docs.mjs`. |
| `verify-plan.mjs` invariants check breaks backward compatibility on existing or archived plans | High | Non-blocking `WARN` (`MISSING_INVARIANTS`) only on open Tier 2 plans; `INFO` on non-Tier-2 and `Completed`/`Superseded` plans; `ok` and exit code `0` unchanged. |
| `io.kotest:kotest-property:6.3.0` Gradle resolution or Kotlin `2.4.21` binary/coroutines mismatch | Medium | Verified Kotlin `>= 2.2` / JDK `>= 11` compatibility; if Gradle resolution reveals a transitive conflict, verify with `.\gradlew.bat testDebugUnitTest --stacktrace` and pin `6.2.7` only if `6.3.0` fails to resolve. |
| Unbounded PBT iterations slow down `testDebugUnitTest` or flake on random seeds | Medium | Cap iterations at `75–100` per property with fixed `PropTestConfig(seed = ..., iterations = ...)` (deterministic, offline, zero `Thread.sleep`, virtual `TestScope` time). |
| `assessTestIntegrity()` blocks existing `.test.js` edits due to `try { ... } finally` | Medium | Use `node:test` `t.after(...)` for temp-dir cleanup in `verify-scripts.test.js` and `hooks.test.js`; strictly add assertions without removing or relaxing any existing check. |
| `BaseScraper.isLocalhostHttpUrl()` breaks `MockWebServer` tests using `http://localhost:<port>` or `http://127.0.0.1:<port>` | High | `toHttpUrlOrNull()` parses every valid `http://localhost[:port]` and `http://127.0.0.1[:port]` URL with exact `host` check; verified against `SsTruyenScraperTest`, `WikidichScraperTest`, `StoryRepositoryTest`, and `LacaTruyenApiTest`. |

## Verification Plan

### 1. Governance & Hook Verification Gate (PowerShell 5.1)

```powershell
node --test .agents/scripts/*.test.js .agents/scripts/hooks/*.test.js; node scripts/verify-docs.mjs; node scripts/sync-plans-index.mjs --check
```

### 2. Android Build, Style, Lint & Unit/Property Test Gate (PowerShell 5.1)

```powershell
.\gradlew.bat ktlintCheck; .\gradlew.bat :app:lint; .\gradlew.bat testDebugUnitTest; .\gradlew.bat assembleDebug
```

### 3. Character/Byte Budget Spot-Check (PowerShell 5.1)

```powershell
foreach ($f in @('.agents/agents/planner/agent.md', '.agents/agents/reviewer/agent.md', 'docs/memory/INDEX.md')) { $c = [System.IO.File]::ReadAllText((Resolve-Path $f)); Write-Output "$f : chars=$($c.Length) bytes=$([System.Text.Encoding]::UTF8.GetByteCount($c))" }
```

### 4. Plan Closure Sequence (After All Gates Pass)

1. Update this plan's header status line in one single-chunk edit to `Completed`.
2. Move this plan from `docs/plans/active/2026-12-29-phase1-p0-hooks-invariants-and-kotlin-pbt-plan.md` to `docs/plans/archive/2026-12/2026-12-29-phase1-p0-hooks-invariants-and-kotlin-pbt-plan.md`.
3. Run `node scripts/sync-plans-index.mjs` to update `docs/plans/INDEX.md`.
4. Re-run the full Governance Verification Gate (`node --test .agents/scripts/*.test.js .agents/scripts/hooks/*.test.js; node scripts/verify-docs.mjs; node scripts/sync-plans-index.mjs --check`) and confirm all checks pass.

## Test Contract

### Invariants (`requires` / `ensures`)

| Workstream / Module | `requires` (Preconditions) | `ensures` (Postconditions & Safety Invariants) |
| :--- | :--- | :--- |
| **1A — `command-policy.js` (`isReadCmdlet`, `evaluateGradle`, `tokenReferencesSecret`)** | Arbitrary ASCII command string and valid `repoRoot` path. | Every read-cmdlet path operand (named `-Path`/`-LiteralPath` or positional, quoted or unquoted, excluding `select-string` pattern arg) satisfies `isSafeReadPath(path, repoRoot)` and sets `sawPath = true` (requiring `sawPath` on `select-string`); `gradlew`/`gradlew.bat` executable, flags, and tasks are unquoted, and trimmed `--tests`/`--configuration`/`--dependency` values are non-blank, do not start with `-`, contain none of `^`, `%`, `!`, `,`, and do not match known Gradle task names; any comma/colon/equals/quote-delimited secret token resolves to `decision === "deny"`. |
| **1A — `post-tool-use.js` (`isVerificationCommand`)** | Arbitrary `rawCommand` value (string or non-string). | Returns `true` iff `rawCommand` is ASCII with no control chars, no shell operators (`\|`, `<`, `>`, `` ` ``, `&`, `$(`, `@(`), balanced single/double quotes across top-level `;` segments, and the final segment tokenizes to unquoted `gradlew`/`gradlew.bat` with whitelisted flags/values and at least one task in `{compileDebugKotlin, testDebugUnitTest, assembleDebug, lint, lintDebug}`. |
| **1B — `verify-plan.mjs` (`checkTestContractInvariants`)** | Plan markdown string (LF or CRLF), boolean `criticRequired`, optional `{ status }`. | Scans strictly after `^##\s+Test Contract\b` until next `^##\s+` outside fenced code blocks; returns `INFO` when `!criticRequired` or status is `Completed`/`Superseded`; returns `PASS` iff body contains both `/\brequires\b/i` and `/\bensures\b/i`; returns `WARN` (`MISSING_INVARIANTS`) otherwise without setting `ok = false` or non-zero exit code. |
| **1C — `BaseScraper` + URL Upgrade Parity (`SsTruyenScraper`, `WikidichScraper`, `StoryRepository`)** | Arbitrary HTML string for `cleanHtml()`; arbitrary nullable/raw URL string for `validateCoverUrl()`, `upgradeLegacyHttpUrl()`, `fixUrl()`, `upgradeToHttps()`. | `cleanHtml(s)` contains zero `<[^>]+>` tag matches, zero `\n\n\n`, is trimmed, and is idempotent (`cleanHtml(cleanHtml(s)) == cleanHtml(s)`); `isLocalhostHttpUrl(u)` returns `true` iff `toHttpUrlOrNull()` parses `scheme == "http"` and exact `host in {"localhost", "127.0.0.1"}`; non-localhost `http://` URLs (including `localhost.evil.com`, `127.0.0.1.evil.com`, `localhost@evil.com`) are always upgraded to `https://`. |
| **1C — `WebViewContentLoader` (`isAllowedDomain`, `isAllowedUrl`)** | Arbitrary nullable host or URL string and non-empty `allowedDomains`. | `isAllowedDomain` accepts only valid RFC-1123 dot-separated DNS labels (with at most one optional trailing dot) equal to or strictly subdomain-bounded by an entry in `allowedDomains`, rejecting `tangthuvien.*`, leading/double dots, and slash/whitespace injection; `isAllowedUrl` additionally requires `https` scheme and `uri.rawUserInfo == null`. |
| **1C — `NavigationUtils`** | Arbitrary Unicode string `s` (valid codepoints) or fuzzed route input `raw`. | For non-blank `s`: `decodeUrl(encodeUrl(s)) == s`, `decodeRouteParam(encodeRouteParam(s)) == s`, and encoded outputs contain only URL-safe `[A-Za-z0-9_-]` (never `/`, `+`, `?`, `#`, `&`, `=`); for blank `s`: encodes to `"_"` and decodes to `""`; decoders never throw on arbitrary strings. |
| **1C — `TextReplacementHelper`** | Arbitrary `text`, booleans, and `List<TextReplacementItem>` (valid UTF-8 strings). | `parseReplacementItems(serializeReplacementItems(items)) == items`; `parseReplacementItems(anyString)` never throws; `enabled == false` returns input verbatim; `enabled == true` strips all `·`, `•`, `⋅` before custom items, ignores blank `from`, and enforces `caseSensitive` semantics; `applyAllReplacementItems` applies global before per-story. |
| **1C — `BackupRepository.mergeStoryReplacements`** | Two JSON strings (`existingJson`, `backupJson`) serialized from `TextReplacementItem` lists or blank. | Blank identity (`merge("", y) == y`, `merge(x, "") == x`); idempotence on valid JSON (`parse(merge(x, x)) == parse(x)`); existing items appear intact in order as a prefix; merged key-set equals union of `(normalizedFrom, caseSensitive)` keys with zero duplicates added from backup and key-set associativity across 3 inputs. |
| **1C — `TtsAuthorNoteSkipHelper`** | Non-empty `splitParagraphs: List<String>`, `globalSkipEnabled: Boolean`, optional `StoryTtsEndSkipConfig`, or arbitrary config JSON. | `computeTailScanStartIndex(n)` protects index `0` (`>= 1`); `filterChapterForTts()` always yields `1 <= ttsParagraphs.size <= splitParagraphs.size`, `skippedParagraphCount >= 0`, `skippedInlineIndices` strictly in-bounds and `< ttsParagraphs.size`, and when disabled (`!globalSkipEnabled && storyConfig?.enabled != true`) guarantees `result.ttsContent === processedContent`, `result.ttsParagraphs == splitParagraphs` (value equality), `result.skippedParagraphCount == 0`, and `result.skippedInlineIndices.isEmpty()`; `sanitizeCustomMarkers()` is idempotent with every item trimmed and length `>= 2`; config JSON serialization round-trips and clamps `skipLastParagraphs` to `0..5` without throwing. |
| **1C — `VieNeuTextChunker`** | Arbitrary Unicode text, `maxChars >= 16`, arbitrary phoneme string, and finite `FloatArray` PCM with `sampleRate > 0`, `pauseSeconds >= 0f`. | `preprocessForVieNeu()` is idempotent with zero 3+ separator runs or double spaces; `splitIntoSentences()` preserves every non-whitespace char in order; `splitTextIntoChunksWithGaps()` satisfies `gaps.size == (chunks.size - 1).coerceAtLeast(0)`, all gaps in `{"para", "sentence", "minor"}`, and chunk equality with `splitTextIntoChunks()`; `syllableCount >= 0`, `maxExpectedFrames >= 13`; `edgeSilence()` satisfies `lead >= 0`, `tail >= 0`, `lead + tail <= wav.size`; `pausePadSamples()` is in `0..(pauseSeconds * sampleRate).toInt()`. |
| **1C — `TtsPlaybackStateMachine`** | Random sequences of `{Play, Pause, Stop, StartAutoAdvance, ContentLoaded, AdvanceTime(ms)}` on `TestScope`, plus arbitrary indices and `skippedIndices: Set<Int>`. | After every transition: `playWhenReady == isActiveOrBuffering == (state in {Playing, BufferingAutoAdvance})`; `suppressNextPlay` is `true` only in `Paused` immediately following `PausedDuringAutoAdvance -> ContentLoaded` and is consumed one-shot on `onPlayRequested()` returning `false`; timeout fires at most once and only while still `BufferingAutoAdvance`; each `checkAll` iteration ends with `sm.onStopRequested()` so zero 10s timeout jobs leak across iterations; `findNextSpeakableIndex`/`findPrevSpeakableIndex` return the nearest non-skipped in-bounds index or `null` iff none exists. |

### Test Case Matrix & Integrity Guarantees

- **TC-1A-01 (`command-policy.test.js`)**: Quoted read-cmdlet path bypasses (`"C:\Windows\win.ini"`, `"..\outside.txt"`, `Select-String "foo" "C:\Windows\win.ini"`, `Select-String -Pattern "foo" "..\outside.txt"`, `Select-String -Pattern "foo" -Path "..\outside.txt"`, `Select-String -Pattern "foo"` -> `ask`), valid quoted/named repo reads (`Get-Content "docs/architecture.md"`, `Select-String -Pattern "foo" "docs/architecture.md"`, `Select-String -Pattern "foo" -Path "docs/architecture.md"`, `Select-String -LiteralPath "docs/architecture.md" -Pattern "foo"` -> `allow`), BatBadBut/`,`/padded-value/quoted Gradle probes (`^`, `%`, `!`, `,`, `" -x"`, `" assembleRelease"`, quoted exe/flag/task -> `ask`), and comma-delimited secrets (`"foo,.env"`, `a,.env.local` -> `deny`).
- **TC-1A-02 (`hooks.test.js`)**: Positive `isVerificationCommand()` probes (`compileDebugKotlin`, `lint`, `lintDebug`, `testDebugUnitTest`, `assembleDebug`, chained `ktlintCheck; ...`, multi-task `ktlintCheck testDebugUnitTest`) and negative probes (standalone `ktlintCheck`, `tasks --tests testDebugUnitTest`, quoted `;` inside `echo "..."` and `echo '...'`, `&&`/`||`/`&`/`|`/`<`/`>`/`` ` ``/`$(`, unmatched quotes, newlines, BatBadBut `--tests` chars, quoted tasks). Zero Loại C edits to existing assertions.
- **TC-1B-01 (`verify-scripts.test.js`)**: Unit tests for `checkTestContractInvariants()` (`PASS`, `INFO` for non-Tier-2, `INFO` for `Completed`/`Superseded`, `WARN` `MISSING_INVARIANTS` when missing `requires`, `ensures`, or both, heading-only false-pass guard, CRLF line endings) + CLI `spawnSync` probe verifying exit code `0` and stderr warning using `t.after(...)`.
- **TC-1C-01..07 (`*PropertyTest.kt`)**: Seven standalone JUnit 5 + `kotest-property:6.3.0` suites covering all invariants in the table above with `PropTestConfig(seed = ..., iterations = 75..100)`, zero `Thread.sleep`, zero network calls, zero `!!`, zero `try/catch` in tests, zero `@Disabled`/`@Ignore`.
- **Test Integrity**: Zero assertions removed or weakened across all 21 existing Node governance tests and all 501 existing Android unit tests; zero new `try/catch` blocks added to any modified test file.

## Audit History

### Audit Run 1

- **Reviewer**: Independent Architecture Reviewer (`[REVIEWER_MODEL: Gemini 4 Neon (XHigh)]`)
- **Mode**: Primary Architecture Review (`CRITIC_REQUIRED yes`)
- **Verification Commands**:
  - `[CMD]` `node scripts/verify-plan.mjs docs/plans/active/2026-12-29-phase1-p0-hooks-invariants-and-kotlin-pbt-plan.md` -> `CRITIC_REQUIRED yes`, `PLAN_VERIFIED OK` (exit 0)
  - `[CMD]` `node scripts/verify-docs.mjs` -> `always_on rule chars: 5385 / 6000`, `DOCS_VERIFIED OK` (exit 0)
  - `[CMD]` `node --test .agents/scripts/*.test.js .agents/scripts/hooks/*.test.js` -> `21/21 pass` (exit 0)
  - `[CMD]` Governance baseline budgets -> `planner/agent.md` = `1,608` chars (`<= 10,000`), `reviewer/agent.md` = `2,526` chars (`<= 3,800`), `docs/memory/INDEX.md` = `1,139` bytes (`<= 8,192`)
- **Summary**: `0` `[BLOCKER]`, `3` `[MAJOR]`, `3` `[MINOR]`

#### Critic Findings

| ID | Status | Severity | Source Evidence (`file:line`) | Finding & Required Resolution |
| :--- | :--- | :--- | :--- | :--- |
| F-01 | `DEFECT` | `[MAJOR]` | `[SRC]` `app/src/main/java/com/personal/apptruyen/data/remote/WikidichScraper.kt:827-835` | `WikidichScraper.fixUrl()` uses case-sensitive `url.startsWith("https://")`, `url.startsWith("http://")`, `url.removePrefix("http://")`, and no `.trim()`. Plan lines 254-255 & 352 only delegate localhost detection to `BaseScraper.isLocalhostHttpUrl(url)`, so `"HTTP://example.com/a.jpg"` or `"HTTP://localhost.evil.com/a.jpg"` falls through to `else -> "$baseUrl/$url"` (`"https://wikicv.org/HTTP://..."`), contradicting TC-1C-01 (line 358) and Test Contract (line 425). **Fix**: Update `## Caller-First Design Sketch` and `## Technical Plan` (`WikidichScraper.kt`) so `internal fun fixUrl()` trims input, handles `https://` and `http://` with `ignoreCase = true` + `substring(8)`/`substring(7)` (matching `BaseScraper.validateCoverUrl()`), and delegates localhost checks to `BaseScraper.isLocalhostHttpUrl(trimmed)`. |
| F-02 | `DEFECT` | `[MAJOR]` | `[SRC]` `.agents/scripts/command-policy.js:372-388` | In the `isReadCmdlet()` design sketch (plan lines 107-116) and Technical Plan (line 307), `sawPath = true` is only set for positional arguments, omitting `sawPath = true` in the `-path` / `-literalpath` branch (`command-policy.js:383-387`). With step 7 (`if (cmd === "select-string" && !sawPath) return false;`), valid read-only commands such as `Select-String -Pattern "foo" -Path "docs/architecture.md"` and `Select-String -LiteralPath "docs/architecture.md" -Pattern "foo"` will be falsely rejected (`ask`). **Fix**: Specify `sawPath = true` inside the `-path` / `-literalpath` handler after `isSafeReadPath()` succeeds, and add named `-Path` positive/negative probes (`allow` for repo path, `ask` for outside path or missing path) in `command-policy.test.js`. |
| F-03 | `DEFECT` | `[MAJOR]` | `[SRC]` `app/src/main/java/com/personal/apptruyen/util/TtsAuthorNoteSkipHelper.kt:332,381-386` | Plan lines 366 & 430 assert `"disabled no-op reference identity"` / `"exact reference preservation when disabled"` while keeping `TtsAuthorNoteSkipHelper.kt` in `## Out of Scope`. In live code, `filterChapterForTts()` allocates a fresh list via `splitParagraphs.take(finalCutIndex).toMutableList()` at line 332 for `size >= 2`, so `result.ttsContent === processedContent` holds (line 382), while `result.ttsParagraphs` is value-equal (`==`) rather than reference-identical (`===`). **Fix**: Align `## Technical Plan` and `## Test Contract` to assert `result.ttsContent === processedContent`, `result.ttsParagraphs == splitParagraphs`, `result.skippedParagraphCount == 0`, and `result.skippedInlineIndices.isEmpty()` when disabled. |
| F-04 | `RISK_DISMISSED` | `INFO` | `[SRC]` `.agents/agents/reviewer/agent.md:1-40`, `.agents/scripts/hooks/hooks.test.js:44-45`, `.agents/scripts/hooks/stop-gate.js:24` | Verified governance budgets (`reviewer/agent.md` projected `~2,609 <= 3,800` chars; `planner/agent.md` `~1,785 <= 10,000`; `always_on` untouched at `5,385 / 6,000`; `docs/memory/INDEX.md` untouched at `1,139 / 8,192` bytes) and `post-tool-use.js` parity (`hooks.test.js:44` ends in `testDebugUnitTest`; `stop-gate.js:24` ends in `assembleDebug`), requiring zero Loại C edits to existing tests. |
| F-05 | `RISK_DISMISSED` | `INFO` | `[SRC]` `app/src/main/java/com/personal/apptruyen/ui/auth/SourceLoginScreen.kt:231`, `app/src/main/java/com/personal/apptruyen/data/remote/auth/SourceAuthManager.kt:56`, `app/src/test/java/com/personal/apptruyen/data/remote/WebViewContentLoaderTest.kt:11-41` | Verified `WebViewContentLoader.isAllowedDomain()` RFC-1123 host-label regex (single trailing dot allowed, `<= 253` chars, 1–63 char labels) and `uri.rawUserInfo != null` check remain 100% compatible with Wikidich SSO hosts (`wikicv.org`, `wikicv.net`, `forum.dichtienghoa.com`) and all existing `WebViewContentLoaderTest` assertions while blocking malformed dots, slashes, and userinfo spoofing. |
| F-06 | `RISK_DISMISSED` | `INFO` | `[SRC]` `app/build.gradle.kts:183-188,200`, `.agents/scripts/guard-paths.js:343`, `[URL]` Maven Central `io.kotest:kotest-property:6.3.0` (Dec 19, 2026) | Verified `io.kotest:kotest-property:6.3.0` exists on Maven Central (`kotest-property-jvm`, Kotlin `>= 2.2`, JDK 17), runs standalone on JUnit 5 `useJUnitPlatform()` with `PropTestConfig(seed = ..., iterations = ...)`, and `t.after(...)` cleanup in modified `.test.js` suites prevents `assessTestIntegrity()` `try/catch` triggers. |

#### Minor Notes (Non-Blocking)

- `[MINOR]` `[SRC]` `.agents/scripts/command-policy.js:238-245`: Trim `GRADLE_VALUE_FLAGS` value (`const val = tokens[i].text.trim()`) inside `evaluateGradle()` (matching the `post-tool-use.js` sketch) so leading whitespace in a quoted value such as `--tests " -x"` or `--tests " assembleRelease"` cannot bypass `startsWith("-")` or `ALL_KNOWN_GRADLE_TASKS`.
- `[MINOR]` `[SRC]` `app/src/main/java/com/personal/apptruyen/data/remote/BaseScraper.kt:395-396`: Consider adding `RegexOption.IGNORE_CASE` to `CLEAN_BR_REGEX` and `CLEAN_P_OPEN_REGEX` for parity with case-insensitive `"</p>"` replacement.
- `[MINOR]` `[SRC]` `app/src/main/java/com/personal/apptruyen/tts/TtsPlaybackStateMachine.kt:55-64`: Ensure `TtsPlaybackStateMachinePropertyTest` invokes `sm.onStopRequested()` (or scopes a fresh child `Job`) at the end of every `checkAll` iteration inside `runTest` so uncancelled 10s timeout jobs do not leak across iterations.

#### S1–S6 Audit Summary

- **S1 — Scope & Blast Radius**: PASS. All 25 modified/new files are explicitly declared as single concrete relative paths under `## Technical Plan`; zero undeclared files or runtime UI/Room/Manifest changes.
- **S2 — Architecture & Stack Invariants**: PASS. Preserves Clean Architecture (`data/repository` -> `data/remote` helper reuse), zero XML/Koin/Retrofit, zero `!!`/`GlobalScope`/`runBlocking`, offline-only deterministic tests, and zero Mirror Tests.
- **S3 — Security & Hook Hardening (1A / 1C)**: NEEDS FIX (`F-01`, `F-02`). `post-tool-use.js`, `WebViewContentLoader`, BatBadBut value checks, and comma-delimited secret guards are solid; `WikidichScraper.fixUrl()` case-sensitivity (`F-01`) and `isReadCmdlet()` `-path`/`-literalpath` `sawPath` tracking (`F-02`) must be fixed before approval.
- **S4 — Plan Gate & Governance Budgets (1B / 1D)**: PASS. `checkTestContractInvariants()` is CRLF-safe, fence-aware, heading-only protected, and backward compatible (`WARN` only, exit 0); all agent/rule/memory byte & char caps pass with margin; plan closure order (`Completed` -> archive -> `sync-plans-index.mjs` -> re-verify) is sound.
- **S5 — Test Contract & Property Invariants (1C)**: NEEDS FIX (`F-01`, `F-03`). Six of seven PBT contracts match live production code mathematically (`NavigationUtils`, `TextReplacementHelper`, `BackupRepository.mergeStoryReplacements`, `VieNeuTextChunker`, `TtsPlaybackStateMachine`, `WebViewContentLoader`); `WikidichScraper.fixUrl()` uppercase `HTTP://` (`F-01`) and `TtsAuthorNoteSkipHelper` disabled list reference identity (`F-03`) require alignment.
- **S6 — Verification & Test Integrity**: PASS. Verification gates use PowerShell 5.1 `;` chaining, zero test weakening, `t.after(...)` cleanup in modified Node tests, and fixed deterministic seeds (`75–100` iterations) with zero `Thread.sleep`.

[CHANGES_REQUESTED]

### Audit Run 2

- **Reviewer**: Independent Architecture Reviewer (`[REVIEWER_MODEL: Gemini 4 Neon (XHigh)]`)
- **Mode**: Primary Architecture Review — Revision 2 Re-Verification (`CRITIC_REQUIRED yes`)
- **Verification Commands**:
  - `[CMD]` `node scripts/verify-plan.mjs docs/plans/active/2026-12-29-phase1-p0-hooks-invariants-and-kotlin-pbt-plan.md` -> `CRITIC_REQUIRED yes`, `PLAN_VERIFIED OK` (exit 0)
  - `[CMD]` `node scripts/verify-docs.mjs` -> `always_on rule chars: 5385 / 6000`, `DOCS_VERIFIED OK` (exit 0)
  - `[CMD]` `node --test .agents/scripts/*.test.js .agents/scripts/hooks/*.test.js` -> `21/21 pass` (exit 0)
- **Summary**: `0` `[BLOCKER]`, `0` `[MAJOR]`, `0` `[MINOR]` (all 3 `[MAJOR]` findings F-01..F-03 and all 3 `[MINOR]` notes from Audit Run 1 resolved and verified)

#### Critic Findings

| ID | Status | Severity | Source Evidence (`file:line`) | Verification Outcome |
| :--- | :--- | :--- | :--- | :--- |
| F-07 | `RISK_DISMISSED` | `INFO` | `[SRC]` `app/src/main/java/com/personal/apptruyen/data/remote/WikidichScraper.kt:827-835`, `app/src/main/java/com/personal/apptruyen/data/remote/SsTruyenScraper.kt:658-664`, `app/src/main/java/com/personal/apptruyen/data/repository/StoryRepository.kt:967-977`, `app/src/main/java/com/personal/apptruyen/data/remote/BaseScraper.kt:395-396` | **F-01 + Minor #2 resolved**: Revision 2 updates `WikidichScraper.fixUrl()`, `SsTruyenScraper.upgradeLegacyHttpUrl()`, and `StoryRepository.upgradeToHttps()` to `.trim()`, match `https://` and `http://` with `ignoreCase = true` + `substring(8)`/`substring(7)`, and delegate localhost detection to `BaseScraper.isLocalhostHttpUrl(trimmed)` (preserving `//`, `/`, and relative URL branches in `fixUrl()`). `BaseScraper` also adds `RegexOption.IGNORE_CASE` to `CLEAN_BR_REGEX` and `CLEAN_P_OPEN_REGEX`. |
| F-08 | `RISK_DISMISSED` | `INFO` | `[SRC]` `.agents/scripts/command-policy.js:222-270,372-388`, `.agents/scripts/command-policy.test.js:9-98` | **F-02 + Minor #1 resolved**: Revision 2 sets `sawPath = true` inside `-path` / `-literalpath` after `isSafeReadPath()` succeeds (alongside positional path arguments), adds named `-Path`/`-LiteralPath` positive & negative probes in `command-policy.test.js`, and trims `GRADLE_VALUE_FLAGS` values (`const val = tokens[i].text.trim()`) in `evaluateGradle()` with `" -x"` / `" assembleRelease"` probes. |
| F-09 | `RISK_DISMISSED` | `INFO` | `[SRC]` `app/src/main/java/com/personal/apptruyen/util/TtsAuthorNoteSkipHelper.kt:332,381-386`, `app/src/main/java/com/personal/apptruyen/tts/TtsPlaybackStateMachine.kt:55-64` | **F-03 + Minor #3 resolved**: Revision 2 aligns `TtsAuthorNoteSkipHelperPropertyTest` and `## Test Contract` with live code (`result.ttsContent === processedContent`, `result.ttsParagraphs == splitParagraphs`, `skippedParagraphCount == 0`, `skippedInlineIndices.isEmpty()` when disabled) and mandates `sm.onStopRequested()` at the end of every `checkAll` iteration in `TtsPlaybackStateMachinePropertyTest` to prevent 10s timeout coroutine leaks. |

#### S1–S6 Audit Summary

- **S1 — Scope & Blast Radius**: PASS. All 25 modified/new files are explicitly declared under `## Technical Plan` as single concrete relative paths; zero undeclared runtime, UI, Room, or Manifest edits.
- **S2 — Architecture & Stack Invariants**: PASS. Clean Architecture boundaries (`data/repository` -> `data/remote`), offline-only deterministic tests, zero `!!`/`GlobalScope`/`runBlocking`, zero XML/Koin/Retrofit, zero Mirror Tests.
- **S3 — Security & Hook Hardening (1A / 1C)**: PASS. All `command-policy.js` (quoted read paths, named/positional `Select-String`, BatBadBut + whitespace-trimmed Gradle flag values, comma-delimited secrets), `post-tool-use.js` (quote-aware `;` parser + full verification task gate), `BaseScraper`/`WikidichScraper`/`SsTruyenScraper`/`StoryRepository` (case-insensitive URL upgrade + exact localhost host check + fixed-point `cleanHtml`), and `WebViewContentLoader` (RFC-1123 labels + `rawUserInfo == null`) hardening controls are complete and verified.
- **S4 — Plan Gate & Governance Budgets (1B / 1D)**: PASS. `checkTestContractInvariants()` is CRLF-safe, fence-aware, heading-only protected, and backward compatible (`WARN` only, exit 0); all agent/rule/memory caps pass with margin (`reviewer/agent.md ~2,609 <= 3,800`, `planner/agent.md ~1,785 <= 10,000`, `always_on = 5,385 <= 6,000`, `docs/memory/INDEX.md = 1,139 <= 8,192`).
- **S5 — Test Contract & Property Invariants (1C)**: PASS. Every property invariant across all 7 `*PropertyTest.kt` suites and all 3 Node test suites is verified mathematically against live production code.
- **S6 — Verification & Test Integrity**: PASS. PowerShell 5.1 verification commands, `t.after(...)` cleanup in modified Node tests (zero new `try/catch`), deterministic fixed seeds (`75–100` iterations), zero `Thread.sleep`, zero test weakening, and valid closure order.

[AWAITING_CRITIC]

### Audit Run 3 (Independent Critic Pass)

- **Reviewer**: Independent Architecture Reviewer (`[REVIEWER_MODEL: Gemini 4 Neon (XHigh)]`)
- **Mode**: Fresh Independent Critic Pass (`CRITIC_REQUIRED yes`)
- **Verification Commands**:
  - `[CMD]` `node scripts/verify-plan.mjs docs/plans/active/2026-12-29-phase1-p0-hooks-invariants-and-kotlin-pbt-plan.md` -> `CRITIC_REQUIRED yes`, `PLAN_VERIFIED OK` (exit 0)
  - `[CMD]` `node scripts/verify-docs.mjs` -> `always_on rule chars: 5385 / 6000`, `DOCS_VERIFIED OK` (exit 0)
  - `[CMD]` `node --test .agents/scripts/*.test.js .agents/scripts/hooks/*.test.js` -> `21/21 pass` (exit 0)
- **Summary**: `0` `[BLOCKER]`, `0` `[MAJOR]`, `0` `[MINOR]` (`6` `RISK_DISMISSED`)

CRITIC_VERDICT: AGREE

#### Critic Findings

| ID | Status | Severity | Source Evidence (`file:line`) | Independent Adversarial Verification |
| :--- | :--- | :--- | :--- | :--- |
| C-01 | `RISK_DISMISSED` | `INFO` | `[SRC]` `.agents/scripts/command-policy.js:87-105,194-270,372-415`, `.agents/scripts/guard-paths.js:146-176`, `.agents/scripts/command-policy.test.js:9-98` | Verified named `-Path`/`-LiteralPath` + positional `Select-String` path validation, quoted `-Flag` rejection, Windows path quirk & drive-relative blocking, trimmed BatBadBut-hardened Gradle value checks, and comma/colon/equals/quote-delimited secret denial with zero regressions. |
| C-02 | `RISK_DISMISSED` | `INFO` | `[SRC]` `.agents/scripts/hooks/post-tool-use.js:23,63-70`, `.agents/scripts/hooks/stop-gate.js:24`, `.agents/scripts/hooks/hooks.test.js:44-45` | Verified quote-aware `isVerificationCommand()` across chained PowerShell 5.1 Gradle commands, standalone `ktlintCheck` exclusion, shell-operator rejection, and full compatibility with `stop-gate.js:24` and `hooks.test.js:44-45`. |
| C-03 | `RISK_DISMISSED` | `INFO` | `[SRC]` `scripts/verify-plan.mjs:19-56`, `.agents/scripts/plan-scope.js:33-98`, `.agents/scripts/verify-scripts.test.js:13-102`, `.agents/agents/reviewer/agent.md:1-40` | Verified CRLF-safe, fence-aware `checkTestContractInvariants()` backward compatibility (`ok === true`, exit code `0`, `INFO` on closed/non-Tier-2 plans, heading-only guard) and `reviewer/agent.md <= 3,800` chars budget. |
| C-04 | `RISK_DISMISSED` | `INFO` | `[SRC]` `BaseScraper.kt:216-223,356-399`, `SsTruyenScraper.kt:658-664`, `WikidichScraper.kt:678,827-835`, `StoryRepository.kt:967-990`, `WebViewContentLoader.kt:46-66`, `SourceLoginScreen.kt:231` | Verified all 4 localhost URL-upgrade sites unify onto `BaseScraper.isLocalhostHttpUrl(trimmed)` with case-insensitive scheme handling, `BaseScraper.cleanHtml()` fixed-point termination/idempotence, and `WebViewContentLoader` RFC-1123 + `rawUserInfo == null` compatibility. |
| C-05 | `RISK_DISMISSED` | `INFO` | `[SRC]` `app/build.gradle.kts:182-201`, `settings.gradle.kts:14-19`, `NavigationUtils.kt`, `TextReplacementHelper.kt`, `BackupRepository.kt`, `TtsAuthorNoteSkipHelper.kt`, `VieNeuTextChunker.kt`, `TtsPlaybackStateMachine.kt` | Verified Maven Central availability of `io.kotest:kotest-property:6.3.0` on JUnit 5 and exact mathematical parity of all 7 `*PropertyTest.kt` contracts against live production code. |
| C-06 | `RISK_DISMISSED` | `INFO` | `[SRC]` `.agents/scripts/guard-paths.js:318-357`, `.agents/scripts/code-freeze-guard.js:330-399`, `.agents/scripts/plan-scope.js:347-379`, `scripts/sync-plans-index.mjs:1-96` | Verified all 25 declared files in `## Technical Plan`, zero secrets, `t.after(...)` Test Integrity safety (zero new `try/catch`), and closure ordering alignment. |

#### S1–S6 Audit Summary

- **S1 — Scope & Blast Radius**: PASS (all 25 files explicitly declared).
- **S2 — Architecture & Stack Invariants**: PASS.
- **S3 — Security & Hook Hardening (1A / 1C)**: PASS.
- **S4 — Plan Gate & Governance Budgets (1B / 1D)**: PASS.
- **S5 — Test Contract & Property Invariants (1C)**: PASS.
- **S6 — Verification & Test Integrity**: PASS.

[PLAN_APPROVED]
