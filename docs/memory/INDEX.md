# AppTruyen CoALA Memory Index

> Single-read long-term memory hub (`<= 8,192` bytes). Read this index first during `/debug`, `/post-fix`, `/why`, and `/recall`, then open ONLY the matching `episodes/*.md` file.

## Episodic Memory (`docs/memory/episodes/`)

| Domain | File Globs | Focus | Link |
| :--- | :--- | :--- | :--- |
| **Scraper & Network** | `data/remote/**`, `di/ScraperModule.kt` | SsTruyện, Wikidich, DoH, selectors, cookies, rate limits | [scraper-network.md](./episodes/scraper-network.md) |
| **Room, Data & TTS** | `data/local/**`, `tts/**`, `download/**` | Room 3.0 migrations, Media3, VieNeu ONNX, AudioTrack | [room-data-tts.md](./episodes/room-data-tts.md) |
| **Compose UI & Coroutines** | `ui/**`, `util/**` | Vietnamese UI, StateFlow, MVI, `CancellationException` | [compose-ui-coroutines.md](./episodes/compose-ui-coroutines.md) |
| **Governance, Build & CI** | `.agents/**`, `scripts/**`, `.github/**`, `*.gradle.kts` | Hooks, Gradle 9.6, AGP 9.4, ktlint, CI | [governance-build-ci.md](./episodes/governance-build-ci.md) |

## Archive

- [Verbatim V1–V2 Lessons Archive](./archive/lessons-learned-v1-v2.md)
