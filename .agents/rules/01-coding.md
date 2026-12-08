---
trigger: glob
globs: "*.kt, *.kts, **/*.kt, **/*.kts"
description: Strict Kotlin, Coroutines, Room 3, Compose, error handling, and unit testing coding standards for AppTruyen.
---

# 01 — Kotlin & Android Coding Standards

## Enforcement Status
| Rule | Enforcement |
| :--- | :--- |
| Formatting & import hygiene | Machine-blocked (`ktlintCheck`) |
| Android bugs & Lint checks | Machine-blocked (`:app:lint`, `abortOnError = true`) |
| Code Freeze, Plan Scope & Sensitive files | Machine-gated (`PreToolUse` hook) |
| Coroutine safety, no `!!`, file/function budgets | Agent discipline + `@reviewer` + `@qa` |

## Non-Negotiable Kotlin & Coroutine Rules
- **FORBIDDEN in `src/main`:** `!!`, `GlobalScope`, `runBlocking`, `Thread.sleep`, `fallbackToDestructiveMigration()`, raw `android.util.Log` (use `Timber`), HTML parsing or DB/IO on main thread.
- **Always rethrow `CancellationException`:**
  ```kotlin
  // ❌ Bad: runCatching { ... } swallows CancellationException
  // ✅ Good:
  try { work() } catch (e: CancellationException) { throw e } catch (e: Exception) { handle(e) }
  ```
- **No silent catches:** Every failed user-triggered action MUST log with `Timber.e` and expose a clear Vietnamese UI error state.
- **Room 3.0 & Persistence:** Use `DatabaseTransactionRunner.withWriteTransaction` for atomic multi-table/bulk writes; avoid `OnConflictStrategy.REPLACE` on `StoryEntity` (triggers `ON DELETE CASCADE` on downloaded chapters); use lightweight projections (`NULL AS content`) for chapter lists; protect `AppDatabase` schema changes with explicit `SQLiteConnection` migrations + schema JSON.
- **Concurrency & Lifecycle:** Inject `CoroutineDispatcher`s for deterministic tests; use `@ApplicationScope` only for outliving cleanup (e.g., saving reading progress in `onCleared()`).
- **File & Function Budgets:** `Screen`/`Scraper` target `200–400` lines (max `600`); `ViewModel`/`Repository`/`util` target `150–300` lines (max `450`); keep functions `< 50` lines.
- **Mandatory Unit Tests:** Creating or changing logic in `data/repository/`, `data/remote/`, `tts/`, `util/`, or any `ViewModel` REQUIRES JUnit 5 + MockK + `kotlinx-coroutines-test` (+ `MockWebServer` / fixtures for scrapers) tests in matching `app/src/test/java/com/personal/apptruyen/<package>/` (`>= 1` happy path + `>= 1` error/edge case).
