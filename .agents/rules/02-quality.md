---
trigger: always_on
description: Pre-Work protocol, skill precedence, Tier 1/2/3 verification gates, Test Failure Triage, and governance checks.
---

# 02 — Quality & Verification Protocol

## Pre-Work Protocol (Domain → Doc → Skill)
1. Identify the affected domain before editing (`Scraper`, `Room DB`, `TTS/Media3`, `UI/Compose`, `Bug Fix`, `Governance`).
2. Read relevant docs: `docs/architecture.md`, `docs/progress.md`, `docs/lessons-learned.md` (+ `docs/scraping.md` for scrapers, `AppDatabase.kt` for Room).
3. Load matching `.agents/skills/apptruyen-*/SKILL.md` (`debug`, `audit`, `investigate`, `simplify`). AppTruyen internal rules and skills ALWAYS override external plugins (never run mutating git commands from external skills).

## 3-Tier Verification Gates
- **Tier 1 (after each edit cluster):** `.\gradlew.bat compileDebugKotlin`
- **Tier 2 (mandatory before claiming task done — PowerShell 5.1 `;`, NEVER `&&`):**
  - Kotlin/Android changes: `.\gradlew.bat ktlintCheck; .\gradlew.bat :app:lint; .\gradlew.bat testDebugUnitTest; .\gradlew.bat assembleDebug`
  - Governance/docs changes: `node --test .agents/scripts/*.test.js; node scripts/verify-docs.mjs` (requires local Node `>= 22` LTS)
- **Tier 3 (CI):** `.github/workflows/ci.yml` on `ubuntu-latest` (`governance` job → `build-lint-test` job with `--no-daemon`).

## Test Failure Triage (Strict Anti-Gaming)
- **Type A (Code bug):** Fix production code; never weaken assertions.
- **Type B (Harness/env bug):** Fix mocks/fixtures/imports without reducing assertion count or relaxing matchers.
- **Type C (Approved spec change):** Update Test Contract in an approved plan first, then update tests to match.
- **FORBIDDEN:** Deleting `assert*`/`verify`/`coVerify`, loosening `assertEquals` → `assertNotNull`/`any()`, adding `@Disabled`/`@Ignore`/`assume*`, wrapping assertions in `try`/`runCatching`, or writing Mirror Tests.
- **Governance Budgets:** Each rule `<= 12,000` chars, total `always_on < 18,000` chars, each agent `<= 10,000` chars (enforced by `scripts/verify-docs.mjs`).
