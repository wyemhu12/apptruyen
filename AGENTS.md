# AppTruyen — Agent Contract

AppTruyen (`com.personal.apptruyen`) is a personal offline-first Android novel reader and TTS audio app (Kotlin `2.4.21`, Jetpack Compose BOM `2026.05.01`, Material 3, Room 3.0 `androidx.room3:3.0.3` + `BundledSQLiteDriver`, Hilt `2.60.1`, OkHttp `5.3.2` + Jsoup `1.22.2`, Coil `3.4.0`, Media3 `1.11.1`, `minSdk 26` / `compileSdk 36` / `targetSdk 36`, 2 active sources: **SsTruyện** `sstruyen.pics` and **Wikidich** `wikicv.org`).

## Core Invariants
1. **100% Vietnamese UI:** Every user-facing string (titles, buttons, Snackbars, Dialogs, errors, `contentDescription`) MUST be in Vietnamese; never expose raw English exceptions.
2. **Governance:** Follow [.agents/README.md](.agents/README.md) and `.agents/rules/00`–`06` (`@planner` → `verify-plan.mjs` → `@reviewer` → Independent Critic Pass when required → `[PLAN_APPROVED]`).
3. **Architecture & Stack:** Clean Architecture + MVVM (MVI for `ReaderScreen`), Jetpack Compose only (no XML layouts), Hilt DI, Coroutines + Flow, Room 3.0, OkHttp + Jsoup (no Retrofit for scraping).
4. **Git Read-Only:** NEVER run mutating `git` commands (`init`, `add`, `commit`, `push`, `reset`, `rebase`, `checkout`, `merge`, `stash`).
5. **No `!!` / No `GlobalScope` / No `runBlocking` in `src/main` / No silent `catch` / Always rethrow `CancellationException`.**

## Required Reading
- [docs/architecture.md](docs/architecture.md) · [docs/progress.md](docs/progress.md) · [docs/changelog.md](docs/changelog.md)
- [docs/scraping.md](docs/scraping.md) · [docs/contributing.md](docs/contributing.md) · [docs/lessons-learned.md](docs/lessons-learned.md) · [docs/plans/README.md](docs/plans/README.md)

## Mandatory Verification Commands
- **Governance:** `node --test .agents/scripts/*.test.js; node scripts/verify-docs.mjs`
- **Android (Windows PowerShell 5.1):** `.\gradlew.bat ktlintCheck; .\gradlew.bat :app:lint; .\gradlew.bat testDebugUnitTest; .\gradlew.bat assembleDebug`
