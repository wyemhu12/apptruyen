---
name: apptruyen-audit
description: Audits Clean Architecture boundaries, Kotlin/Room 3/Scraper standards, Compose stability, 100% Vietnamese UI, and file budgets (/audit) in AppTruyen.
---

# AppTruyen Audit Protocol

1. Verify layer boundaries (`Screen → ViewModel → Repository → Scraper|Room|DataStore`), zero business logic in `ui/components/`, no `Context` in ViewModels (except TTS), and `ReaderScreen` MVI integrity.
2. Scan for banned APIs (`!!`, `GlobalScope`, `runBlocking` in `src/main`, `Thread.sleep`, `android.util.Log`, `fallbackToDestructiveMigration`, silent `catch`, swallowed `CancellationException`).
3. Audit Room 3 safety (`DatabaseTransactionRunner.withWriteTransaction`, `NULL AS content` chapter projections, no `REPLACE` triggering `ON DELETE CASCADE`), scraper resilience (`BaseScraper`, `ScraperException`, `ScraperCircuitBreaker`, `tangthuvien.org` blocked), and 100% Vietnamese UI + `ImmutableList` + `collectAsStateWithLifecycle()`.
4. Audit Vietnamese UI copy quality (`.agents/rules/03-vietnamese-ui.md`: STE-lite microcopy, 4 VI quality rules, canonical glossary) and Compose UX standards (`ui/AGENTS.md`: `ModalBottomSheet` vs `AlertDialog`, `Snackbar` recovery, Button loading/`>= 48.dp` touch targets, `WindowInsets`, Font Scale `1.3x`, Reduced Motion).
5. Audit structural & deep-module criteria (`deslop-please`): zero circular dependencies (`module-cycle`), no ad-hoc cross-feature/repository coupling (`tangle`), deterministic test clocks/timers (`time-in-test` — ban `Thread.sleep`/real delays in unit tests), `shallow-module` wide wrappers, `field-leak` external mutations of internal state, and first-principles refactor discipline.
6. Check file/function budgets (`<= 800` lines — soft targets: `Screen`/`Scraper` `400–600`, `ViewModel`/`Repository`/`util` `300–500`; functions `<= 100` lines) as **advisory only** — flag `[MINOR]` only when exceeding cap AND mixing distinct responsibilities (never `[BLOCKER]`/`[MAJOR]` on cohesive or exempt files: resources/`strings.xml`, models, constants, tests) — and run Tier 2 verify (`ktlintCheck`, `:app:lint`, `testDebugUnitTest`, `assembleDebug`, `node --test .agents/scripts/*.test.js`, `node scripts/verify-docs.mjs`).
7. Report findings grouped by `[BLOCKER]`, `[MAJOR]`, `[MINOR]` with `[SRC]` `file:line` references.
