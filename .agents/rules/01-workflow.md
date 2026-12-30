---
trigger: always_on
description: Risk-tiered planning, Orchestrator routing, Pre-Work child AGENTS.md triggers, and verification gates.
---

# Workflow, Routing & Verification Gates

## Risk Tiers & Antigravity 2.0 Routing

- **Orchestrator**: Plan/review on `Gemini 4 Neon (High)` (`inherit`); execute approved plans via `exit_plan_mode` (`Hydrogen`); run `research` / `browser` on `Model: "flash"`.
- **Tier 0 — Fast-Track Mode**: Direct `edit_file` (`<= 60` lines, pure `strings.xml`, `ui/theme/*.kt`, `ui/components/*.kt`, no ViewModel/side-effects).
- **Tier 1 — Standard Feature/Bugfix**: Native Plan Mode (`exit_plan_mode`), plan in `docs/plans/active/`, 1-click user `force_ask`.
- **Tier 2 — High-Risk** (`AndroidManifest.xml`, `AppDatabase`/Migrations, `cookie/`/`auth/`, `BaseScraper`/`ScraperModule`, `TtsService`, `DownloadService`, `BackupRepository`, `.agents/**`, `**/AGENTS.md`): **Zero-Self-Execution** via `@planner` <-> `@reviewer` (max 10 rounds), fresh Independent Critic (`CRITIC_VERDICT: AGREE` + `[PLAN_APPROVED]`), and 1-click V3.1 Ask-Once `force_ask`.
- **Code Freeze (`.agents/hooks.json`)**: `PreToolUse` enforces V3.1 Ask-Once on Plan Approval (1-click approval unlocks declared `[NEW]/[MODIFY]/[DELETE]` files including guarded files; secrets, undeclared guarded files, and test weakening stay blocked). Close `Status: Completed` to `docs/plans/archive/YYYY-MM/`, run `node scripts/sync-plans-index.mjs`. Never auto-invoke `@qa`.

## Mandatory Pre-Work Reading (`read_file` Required)

- `app/src/main/java/com/personal/apptruyen/ui/**` -> `app/src/main/java/com/personal/apptruyen/ui/AGENTS.md`.
- `app/src/main/java/com/personal/apptruyen/data/**` -> `app/src/main/java/com/personal/apptruyen/data/AGENTS.md` (+ `.agents/rules/02-scraping.md` for scrapers).
- `app/src/main/java/com/personal/apptruyen/tts/**` -> `app/src/main/java/com/personal/apptruyen/tts/AGENTS.md`.
- UI copy / `strings.xml` / `docs/**` -> `.agents/rules/03-vietnamese-ui.md`.
- Debugging -> `docs/memory/INDEX.md` + `.agents/skills/apptruyen-debug/SKILL.md` (`ARCHITECTURAL ALERT: 3 fixes failed` after 3 fails).
- Audits / Impact / Simplify -> `.agents/skills/apptruyen-audit/SKILL.md`, `apptruyen-investigate/SKILL.md`, `apptruyen-simplify/SKILL.md`.
- **Skill Precedence**: AppTruyen `.agents/` rules & skills override plugins.

## Verification, Triage & Governance Caps

- **Governance**: `node --test .agents/scripts/*.test.js .agents/scripts/hooks/*.test.js; node scripts/verify-docs.mjs; node scripts/sync-plans-index.mjs --check`
- **Android (PowerShell 5.1)**: `.\gradlew.bat ktlintCheck; .\gradlew.bat :app:lint; .\gradlew.bat testDebugUnitTest; .\gradlew.bat assembleDebug`
- **Test Failure Triage**: `Loại A` (fix app), `Loại B` (fix mock/harness), `Loại C` (approved spec change). Ban `@Disabled`/`@Ignore`/`.skip`/`.only` or weaker asserts without Loại C.
- **Caps**: Rules `<= 16,000` chars / `<= 24,000` bytes; `always_on <= 6,000` chars (0 tables); agents `<= 10,000` (`@reviewer <= 3,800`); `AGENTS.md <= 24,000` bytes.
