---
name: apptruyen-audit
description: Audits Clean Architecture boundaries, Kotlin/Room 3/Scraper standards, Compose stability, 100% Vietnamese UI, and file budgets (/audit) in AppTruyen.
---

# AppTruyen Audit Protocol

1. Verify layer boundaries (`Screen → ViewModel → Repository → Scraper|Room|DataStore`), zero business logic in `ui/components/`, no `Context` in ViewModels (except TTS), and `ReaderScreen` MVI integrity.
2. Scan for banned APIs (`!!`, `GlobalScope`, `runBlocking` in `src/main`, `Thread.sleep`, `android.util.Log`, `fallbackToDestructiveMigration`, silent `catch`, swallowed `CancellationException`).
3. Audit Room 3 safety (`DatabaseTransactionRunner.withWriteTransaction`, `NULL AS content` chapter projections, no `REPLACE` triggering `ON DELETE CASCADE`), scraper resilience (`BaseScraper`, `ScraperException`, `ScraperCircuitBreaker`, `tangthuvien.org` blocked), and 100% Vietnamese UI + `ImmutableList` + `collectAsStateWithLifecycle()`.
4. Check file/function budgets (`Screen`/`Scraper` <= 600, `ViewModel`/`Repository`/`util` <= 450, functions < 50 lines) and run Tier 2 verify (`ktlintCheck`, `:app:lint`, `testDebugUnitTest`, `assembleDebug`, `node --test .agents/scripts/*.test.js`, `node scripts/verify-docs.mjs`).
5. Report findings grouped by `[BLOCKER]`, `[MAJOR]`, `[MINOR]` with `[SRC]` `file:line` references.
