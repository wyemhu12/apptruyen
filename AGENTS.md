# AppTruyen — Agent Contract

AppTruyen (`com.personal.apptruyen`) is an offline-first Android novel reader and TTS audio app (Kotlin `2.4.21`, Jetpack Compose BOM `2026.05.01`, Material 3, Room 3.0 `androidx.room3:3.0.3` + `BundledSQLiteDriver`, Hilt `2.60.1`, OkHttp `5.3.2` + Jsoup `1.22.2`, Coil `3.4.0`, Media3 `1.11.1`, `minSdk 26` / `compileSdk 36` / `targetSdk 36`).

## Verification Gate (PowerShell 5.1)

- **Governance**: `node --test .agents/scripts/*.test.js .agents/scripts/hooks/*.test.js; node scripts/verify-docs.mjs; node scripts/sync-plans-index.mjs --check`
- **Android**: `.\gradlew.bat ktlintCheck; .\gradlew.bat :app:lint; .\gradlew.bat testDebugUnitTest; .\gradlew.bat assembleDebug`

## Governance & Memory Pointers

- **Hub**: [.agents/README.md](.agents/README.md) (`always_on` rules: `.agents/rules/00-core.md`, `.agents/rules/01-workflow.md`).
- **Memory**: [docs/memory/INDEX.md](docs/memory/INDEX.md) | **Plans**: [docs/plans/INDEX.md](docs/plans/INDEX.md)
- **Docs**: [docs/architecture.md](docs/architecture.md) · [docs/progress.md](docs/progress.md) · [docs/changelog.md](docs/changelog.md) · [docs/scraping.md](docs/scraping.md) · [docs/contributing.md](docs/contributing.md)

## Mandatory `read_file` Map Before Subtree Edits

- `app/src/main/java/com/personal/apptruyen/ui/**` -> [ui/AGENTS.md](app/src/main/java/com/personal/apptruyen/ui/AGENTS.md)
- `app/src/main/java/com/personal/apptruyen/data/**` -> [data/AGENTS.md](app/src/main/java/com/personal/apptruyen/data/AGENTS.md) (+ `.agents/rules/02-scraping.md` for scrapers)
- `app/src/main/java/com/personal/apptruyen/tts/**` -> [tts/AGENTS.md](app/src/main/java/com/personal/apptruyen/tts/AGENTS.md)
