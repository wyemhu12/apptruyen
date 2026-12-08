---
name: apptruyen-simplify
description: Removes dead code and flattens control flow while preserving runtime behavior and keeping all AppTruyen tests green (/simplify).
---

# AppTruyen Simplify Protocol

1. Confirm Tier 2 checks pass (`ktlintCheck`, `testDebugUnitTest`, `assembleDebug`) before refactoring.
2. Delete unused helpers, redundant branches, and duplicate mappings without changing public contracts, Room/DataStore persistence, scraper/TTS semantics, or Vietnamese UI text.
3. Re-run Tier 2 verification to prove zero behavior regressions and keep diffs minimal.
