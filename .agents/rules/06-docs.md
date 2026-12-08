---
trigger: always_on
description: Mandatory documentation sync matrix and commit message template after code changes in AppTruyen.
---

# 06 — Documentation Sync & Commit Templates

## Update Matrix (What Changed → Required Doc Updates)
| Change | Required Doc Update |
| :--- | :--- |
| Add/delete files, dependencies, Room schema, or architecture | `docs/architecture.md` + `docs/changelog.md` (+ `docs/contributing.md` if architecture/conventions change) |
| Complete or add feature / milestone | `docs/progress.md` + `docs/changelog.md` |
| Modify scrapers, CSS selectors, or URL patterns | `docs/scraping.md` + `docs/changelog.md` |
| Fix non-trivial bug | `docs/lessons-learned.md` (Symptom · Root Cause · Fix · Prevention) + `docs/changelog.md` |
| Finish an implementation plan | Change plan header status to `Completed` (1 chunk) + update `docs/plans/README.md` |

## Commit Message Template (Provided to User — Never Self-Commit)
```text
[TYPE] Short imperative summary

Docs updated:
- architecture.md: <summary>
- progress.md: <summary>
- changelog.md: <summary>
```
`TYPE`: `feat` | `fix` | `refactor` | `docs` | `chore` | `test`
