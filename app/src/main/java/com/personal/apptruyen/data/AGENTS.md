# Data, Room 3.0 & Scraper Contract (`data/`)

- **Room 3.0**: Use `androidx.room3:3.0.3` + `sqlite-bundled:2.7.1` (`AppDatabase` v9, `DatabaseTransactionRunner`); NO raw SQLite. Always plan Room migrations carefully (`AppDatabase`/`Migration` trigger Tier 2 Critic).
- **Scrapers**: Read `.agents/rules/02-scraping.md` and `docs/scraping.md` before editing scrapers. Extend `BaseScraper`, reuse Hilt `OkHttpClient` (`ResilientDohDns`) + Jsoup (NO Retrofit), and test offline with fixtures / `MockWebServer`.
- **Auth & Cookies**: `data/remote/cookie/` and `data/remote/auth/` are guarded. Never log cookies or export them into crash logs/backups.
- **Coroutines**: Always rethrow `CancellationException`. Never use `GlobalScope` or `runBlocking` in `src/main/`.
- **Structural Integrity & Deep Modules (`deslop-please` criteria)**: Zero circular dependencies across `data/` packages or Hilt bindings (`module-cycle`); avoid ad-hoc cross-feature/repository tangles (`tangle`); avoid thin pass-through wrappers (`shallow-module`) and external mutation of internal repository/cache/scraper fields (`field-leak`). Prefer first-principles refactors over mechanical band-aids.
- **Deterministic Time in Tests (`time-in-test`)**: Never use real `Thread.sleep` or wall-clock waits in unit tests; use `runTest`, `TestDispatcher`, injected `Clock`, and offline fixtures / `MockWebServer`.
- **Data/Infra Separation**: Repositories, scrapers, and helpers MUST NOT import Compose UI state; map failures to sealed `ScraperException` or typed domain errors for ViewModel/UI presentation.
- **Advisory Size Limits**: Advisory cap `<= 800` lines (soft targets: `Scraper` `400–600`, `Repository/util` `300–500`; functions `<= 100` lines) — **advisory only**; flag `[MINOR]` only when exceeding cap AND mixing distinct responsibilities (exempt: models/DTOs, constants, tests).
