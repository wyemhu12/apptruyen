---
name: apptruyen-investigate
description: Mandatory read-only architecture Q&A (/how, /why), session recall (/recall), and blast-radius analysis (/blast-radius) before editing shared AppTruyen modules.
---

# AppTruyen Investigate Protocol (Read-Only)

1. Identify target symbol/file across `data/repository/`, `data/remote/`, `data/local/`, `data/model/`, `tts/`, `download/`, `util/`, or `.agents/`, and enumerate EVERY caller in `app/src/main` and `app/src/test`.
2. Map affected Room 3 tables/migrations (`AppDatabase`, `StoryDao`, `ChapterDao`), `SettingsDataStore` keys (including Backup/Restore ZIP compatibility), active scrapers (`SsTruyenScraper`, `WikidichScraper`, `BaseScraper`), and `TtsService`/`DownloadService` contracts.
3. For `/recall`, check `git status`, `git log -n 10 --oneline`, `docs/progress.md`, and open plans in `docs/plans/`.
4. Produce a **Callers, State Contracts & Affected Tests** summary before proposing any modification in a plan. Never edit source files in this mode.
