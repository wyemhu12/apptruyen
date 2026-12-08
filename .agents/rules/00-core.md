---
trigger: always_on
description: Core AppTruyen (com.personal.apptruyen) invariants, immutable Android stack, architectural boundaries, and git/freshness rules.
---

# 00 — Core Project Rules

<important>
- **Communication:** Reply concisely in Vietnamese when chatting with the user; write code, comments, KDoc, commit messages, and technical specs in clear English. All AppTruyen UI text MUST be 100% Vietnamese.
- **Roles:** User = PM/QA (no direct code edits); AI = Orchestrator during planning/review and Lead Android Developer after `[PLAN_APPROVED]`.
- **Git Safety:** NEVER execute mutating git commands (`init`, `add`, `commit`, `push`, `reset`, `rebase`, `checkout`, `switch`, `branch -D`, `merge`, `stash`). Only read-only `git status`, `diff`, `log`, `show`, `blame`, `branch` listing, and `rev-parse` are allowed.
- **Release & Freshness:** Release APK naming is `apptruyenv<version>.apk` (build `assembleRelease` ONLY on explicit User request). Verify latest library docs online and inspect live source HTML before modifying dependencies or scrapers.
</important>

## Immutable Stack Baseline
- App/Package: **AppTruyen** (`com.personal.apptruyen`); Kotlin `2.4.21` (JVM 17), Coroutines `1.11.0` + Flow/StateFlow, Jetpack Compose BOM `2026.05.01` + Material 3 (NO XML layouts), Navigation Compose `2.9.8`, `kotlinx-collections-immutable` `0.3.8`.
- `minSdk = 26`, `compileSdk = 36`, `targetSdk = 36`, AGP `9.4.1`, Gradle `9.6.0`, KSP `2.3.12`.
- Room 3.0 (`androidx.room3:3.0.3` + `sqlite-bundled:2.7.1`, `AppDatabase` v9, `DatabaseTransactionRunner`; NO raw SQLite), DataStore `1.2.1`, Dagger Hilt `2.60.1` (NO Koin/manual DI).
- HTTP & Parsing: OkHttp `5.3.2` (`ResilientDohDns`) + Jsoup `1.22.2` (NO Retrofit for scraping); Coil `3.4.0`; Media3 `1.11.1` (`MediaSessionService` + `SimpleBasePlayer`) + Android `TextToSpeech`; Timber `5.0.1`; `kotlinx-serialization-json` `1.11.0`.
- Active Story Sources (single active source mode): **SsTruyện** (`sstruyen.pics`, default) and **Wikidich** (`wikicv.org`). Deprecated sources (`tangthuvien`, `truyencom`, `truyenfull`, `metruyenchu`) keep offline Room DB readability only; `tangthuvien.org`/`.vn` network hosts remain blocked.

## Architectural Boundaries
- `Screen → ViewModel → Repository (I*Repository) → (Scraper | Room | DataStore)`.
- Clean Architecture + MVVM across features; `ReaderScreen` / `ReaderViewModel` uses MVI (`ReaderIntent` → `onIntent()`).
- Composables render `StateFlow` via `collectAsStateWithLifecycle()` and emit callbacks/intents; child composables NEVER receive a `ViewModel`; `ui/components/` holds zero business logic.
- ViewModels NEVER depend on `Context` (except TTS service binding) and NEVER call scrapers or DAOs directly.

## Token & Scope Efficiency
- Locate lines first, read targeted ranges; cap `git log -n 10`; redirect verbose Gradle output via `Tee-Object -FilePath build\test-output.txt`; use Windows PowerShell 5.1 `;` chaining (NEVER `&&`).
- Minimal diff strictly scoped to approved `## Technical Plan` files (see `05-plan-review.md`); outside approved plans, only `docs/**/*.md` and `<= 40`-line Fast-Track pure UI/strings edits are allowed.
