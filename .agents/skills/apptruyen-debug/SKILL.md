---
name: apptruyen-debug
description: Structured root-cause debugging (/debug) and mandatory post-fix learning loop (/post-fix) with a 3-strike circuit breaker in AppTruyen.
---

# AppTruyen Debug & Post-Fix Protocol

1. Read `docs/memory/INDEX.md` first, then open only the matching `docs/memory/episodes/*.md` file (`scraper-network`, `room-data-tts`, `compose-ui-coroutines`, or `governance-build-ci`).
2. Reproduce reliably and isolate the Root Cause (no shotgun edits or symptom patches).
3. Perform Pattern Analysis across sibling modules (e.g., if `SsTruyenScraper` has a parsing/cache bug, check `WikidichScraper` & `BaseScraper`; if `ExploreViewModel` has a `loadMore` bug, check `SearchViewModel`).
4. Write a failing minimal JUnit 5 / MockK / `MockWebServer` test proving the bug, apply a minimal root-cause fix, and run Tier 2 verify (`ktlintCheck`, `:app:lint`, `testDebugUnitTest`, `assembleDebug`).
5. **Post-Fix Loop (`/post-fix`):** Append Symptom · Root Cause · Fix · Prevention Rule to the matching `docs/memory/episodes/<domain>.md` file (refresh `docs/memory/INDEX.md` if needed) and update `docs/changelog.md` (+ `docs/scraping.md` if selectors changed).
6. **Circuit Breaker:** After **3 failed fix attempts**, STOP immediately and emit `ARCHITECTURAL ALERT` with full diagnostic evidence.
