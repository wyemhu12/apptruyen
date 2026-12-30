---
trigger: always_on
description: Core AppTruyen invariants, immutable Android stack, architecture boundaries, and safe git discipline.
---

# Core Rules

## Communication & Role

- **Language**: Vietnamese for user reporting; English for code, comments, KDoc, and commits. ALL AppTruyen UI text MUST be 100% Vietnamese (never expose raw English exceptions).
- **Tone & STE-lite**: Professional, concise. **1 concept = 1 term**; **Active voice**; **1 sentence = 1 idea**; keep `Untouchables` (code, paths, symbols, CLI, exact errors); advisory only.
- **Roles**: User = PM & QA (zero code touch). AI = Orchestrator & Lead Android Developer after `[PLAN_APPROVED]`.

## Immutable Stack & Architecture

- **Stack**: AppTruyen (`com.personal.apptruyen`), Kotlin `2.4.21` (JVM 17), Coroutines `1.11.0`, Compose BOM `2026.05.01` + Material 3 (NO XML layouts), Navigation Compose `2.9.8`, `minSdk 26` / `compileSdk 36` / `targetSdk 36`, AGP `9.4.1`, Gradle `9.6.0`, KSP `2.3.12`, Room 3.0 (`androidx.room3:3.0.3` + `sqlite-bundled:2.7.1`, `AppDatabase` v9), DataStore `1.2.1`, Hilt `2.60.1`, OkHttp `5.3.2` (`ResilientDohDns`) + Jsoup `1.22.2` (NO Retrofit), Coil `3.4.0`, Media3 `1.11.1`, Timber `5.0.1`, `kotlinx-serialization-json` `1.11.0`.
- **Sources**: Active: **SsTruyện** (`sstruyen.pics`) and **Wikidich** (`wikicv.org`). Deprecated sources remain offline DB readable only.
- **Boundaries**: `Screen -> ViewModel -> Repository (I*Repository) -> (Scraper | Room | DataStore)`. `ReaderScreen` uses MVI (`ReaderIntent`).

## Core Coding Invariants

- **Kotlin Safety**: NO `!!`, NO `GlobalScope`, NO `runBlocking` in `src/main/`, NO silent `catch`. ALWAYS rethrow `CancellationException`.
- **Compose**: Render `StateFlow` via `collectAsStateWithLifecycle()`; child composables NEVER receive a `ViewModel`.
- **Token Efficiency**: Locate lines first; use PowerShell 5.1 `;` chaining (never `&&`); cap `git log -n 10`.
- **BANNED Mutating Git**: Never run `git init`, `add`, `commit`, `push`, `reset`, `rebase`, `checkout`, `switch`, `branch -D`, `merge`, `stash`.
- **ALLOWED Read-Only Git**: `git status`, `diff`, `log`, `show`, `blame`, `grep`, `ls-files`, `rev-parse`.
- **Freshness**: Release APK `apptruyenv<version>.apk` (`assembleRelease` ONLY on explicit request). Verify latest docs & live HTML before changing deps/scrapers.
