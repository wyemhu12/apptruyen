# Plan: Phase 5 — Refactor & Modularize Oversized UI & ViewModel Files

- **Status**: Completed
- **Date**: 2026-12-28
- **Risk Tier**: Tier 1 (Standard Refactor — UI Screens, Components, ViewModels & Unit Tests)

## Out of Scope

- Database schema updates or version bumps.
- Foreground audio playback or background download service logic changes.
- Remote scraper, networking, authentication, cookie, backup, or dependency injection module changes.
- Application manifest or security XML configuration changes.
- Release APK packaging (`assembleRelease` runs only on explicit user request).
- Changes to project governance scripts or rules.
- Behavioral changes, UI copy modifications (100% Vietnamese preserved verbatim), or changes to existing unit test assertions.

## Skills Loaded & Applied

- `apptruyen-audit` — Enforces file budgets (`Screen`/`Component` `<= 600` lines, `ViewModel`/`Delegate`/`Helper` `<= 450` lines), layer boundaries (child composables never receive a ViewModel), `collectAsStateWithLifecycle()`, and 100% Vietnamese UI copy.
- UI & Compose Contract (`app/src/main/java/com/personal/apptruyen/ui/AGENTS.md`) — Preserves MVI integrity for `ReaderScreen`/`ReaderViewModel`, pure presentational `ui/components/`, `modifier: Modifier = Modifier` first optional parameter, and safe coroutine handling.

## Assumptions & Dependencies

- Current oversized files under `app/src/main/java/com/personal/apptruyen/ui/`:
  - `reader/ReaderViewModel.kt` (1,767 lines)
  - `detail/StoryDetailScreen.kt` (1,161 lines)
  - `settings/SettingsScreen.kt` (1,121 lines)
  - `search/SearchScreen.kt` (1,101 lines)
  - `reader/ReaderScreen.kt` (956 lines)
  - `components/TextReplacementDictionaryDialog.kt` (832 lines)
  - `settings/TtsSettingsSection.kt` (771 lines)
  - `home/HomeScreen.kt` (696 lines)
  - `search/SearchViewModel.kt` (678 lines)
  - `reader/ReaderSettingsPanel.kt` (661 lines)
  - `detail/StoryDetailViewModel.kt` (600 lines)
- All Hilt `@Inject` constructors on `ReaderViewModel`, `SearchViewModel`, and `StoryDetailViewModel` remain unchanged.
- `ReaderViewModel` keeps `private val contentCache = ConcurrentHashMap<Int, ChapterContentResult>()` directly as a field for reflection compatibility with `ReaderViewModelTest`, and keeps `workDispatcher` and `timeProvider` directly on the ViewModel.
- `ReaderViewModel` preserves exact 3-arg vs 4-arg `updateContentPreservingState(...)` calls and exact 2-arg vs 3-arg `sendReplacementToGlobal(...)` calls for MockK compatibility.
- `SearchViewModel` preserves exact 5-arg vs 2-arg `searchStories(...)` calls for MockK compatibility.
- `ReaderScreen` keeps window brightness `LaunchedEffect`/`DisposableEffect`, system bar icon appearance `DisposableEffect`, `LocalLifecycleOwner` observer `DisposableEffect`, scroll restore + `snapshotFlow`, VSYNC auto-scroll, `NestedScrollConnection` double-swipe, and `BackHandler` at the root composable.
- All 495 existing unit tests pass unmodified alongside 2 new helper unit test files.

## Verified Versions

- Kotlin `2.4.21` (JVM 17), Coroutines `1.11.0`, `kotlinx-collections-immutable` `0.3.8`
- Compose BOM `2026.05.01`, Material 3, Navigation Compose `2.9.8`, Lifecycle `2.10.0`
- Hilt `2.60.1`, DataStore `1.2.1`, Coil `3.4.0`, Timber `5.0.1`
- AGP `9.4.1`, Gradle `9.6.0`, ktlint plugin `14.2.0`
- JUnit Jupiter `5.11.4`, MockK `1.14.11`, Coroutines Test `1.11.0`

## Technical Plan

- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/ui/reader/ReaderViewModel.kt`
- `[NEW]` `app/src/main/java/com/personal/apptruyen/ui/reader/ReaderIntent.kt`
- `[NEW]` `app/src/main/java/com/personal/apptruyen/ui/reader/ReaderTtsController.kt`
- `[NEW]` `app/src/main/java/com/personal/apptruyen/ui/reader/ReaderSettingsDelegate.kt`
- `[NEW]` `app/src/main/java/com/personal/apptruyen/ui/reader/ReaderChapterLoader.kt`
- `[NEW]` `app/src/main/java/com/personal/apptruyen/ui/reader/ReaderSessionTracker.kt`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/ui/search/SearchViewModel.kt`
- `[NEW]` `app/src/main/java/com/personal/apptruyen/ui/search/SearchFilterProcessor.kt`
- `[NEW]` `app/src/main/java/com/personal/apptruyen/ui/search/SearchQueryExecutor.kt`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/ui/detail/StoryDetailViewModel.kt`
- `[NEW]` `app/src/main/java/com/personal/apptruyen/ui/detail/StoryDetailChapterHelper.kt`
- `[NEW]` `app/src/main/java/com/personal/apptruyen/ui/detail/StoryDetailDownloadDelegate.kt`
- `[NEW]` `app/src/main/java/com/personal/apptruyen/ui/detail/StoryDetailReplacementDelegate.kt`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/ui/detail/StoryDetailScreen.kt`
- `[NEW]` `app/src/main/java/com/personal/apptruyen/ui/detail/StoryDetailSections.kt`
- `[NEW]` `app/src/main/java/com/personal/apptruyen/ui/detail/StoryDetailDialogs.kt`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/ui/settings/SettingsScreen.kt`
- `[NEW]` `app/src/main/java/com/personal/apptruyen/ui/settings/SettingsCommonComponents.kt`
- `[NEW]` `app/src/main/java/com/personal/apptruyen/ui/settings/SettingsReadingSections.kt`
- `[NEW]` `app/src/main/java/com/personal/apptruyen/ui/settings/SettingsDataSections.kt`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/ui/search/SearchScreen.kt`
- `[NEW]` `app/src/main/java/com/personal/apptruyen/ui/search/SearchFilterBottomSheet.kt`
- `[NEW]` `app/src/main/java/com/personal/apptruyen/ui/search/SearchHeaderAndHistory.kt`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/ui/reader/ReaderScreen.kt`
- `[NEW]` `app/src/main/java/com/personal/apptruyen/ui/reader/ReaderContentArea.kt`
- `[NEW]` `app/src/main/java/com/personal/apptruyen/ui/reader/ReaderOverlays.kt`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/ui/components/TextReplacementDictionaryDialog.kt`
- `[NEW]` `app/src/main/java/com/personal/apptruyen/ui/components/TextReplacementSummarySection.kt`
- `[NEW]` `app/src/main/java/com/personal/apptruyen/ui/components/TextReplacementEditDialog.kt`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/ui/settings/TtsSettingsSection.kt`
- `[NEW]` `app/src/main/java/com/personal/apptruyen/ui/settings/SystemTtsSettingsBlock.kt`
- `[NEW]` `app/src/main/java/com/personal/apptruyen/ui/settings/VieNeuTtsSettingsBlock.kt`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/ui/home/HomeScreen.kt`
- `[NEW]` `app/src/main/java/com/personal/apptruyen/ui/home/HomeReadingStatsTab.kt`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/ui/reader/ReaderSettingsPanel.kt`
- `[NEW]` `app/src/main/java/com/personal/apptruyen/ui/reader/ReaderDisplaySettingsSection.kt`
- `[NEW]` `app/src/test/java/com/personal/apptruyen/ui/search/SearchFilterProcessorTest.kt`
- `[NEW]` `app/src/test/java/com/personal/apptruyen/ui/detail/StoryDetailChapterHelperTest.kt`
- `[MODIFY]` `docs/progress.md`
- `[MODIFY]` `docs/changelog.md`

### Summary of Changes

1. **ReaderViewModel split (1,767 -> 6 files, each `<= 450` lines)**: Extract `ReaderIntent`, `ReaderSessionTracker`, `ReaderTtsController`, `ReaderSettingsDelegate`, and `ReaderChapterLoader` while keeping Hilt constructor, nested state/enums, `contentCache`, `workDispatcher`, `timeProvider`, and public API unchanged.
2. **SearchViewModel split (678 -> 3 files, each `<= 450` lines)**: Extract `ChapterCountFilter` + `SearchFilterProcessor` and `SearchQueryExecutor`; share `reapplyAfterFilterToggle()`.
3. **StoryDetailViewModel split (600 -> 4 files, each `<= 450` lines)**: Extract `StoryDetailChapterHelper`, `StoryDetailDownloadDelegate`, and `StoryDetailReplacementDelegate`.
4. **Screens & UI Components split (8 files -> each `<= 600` lines)**:
   - `StoryDetailScreen` -> `StoryDetailSections`, `StoryDetailDialogs`
   - `SettingsScreen` -> `SettingsCommonComponents`, `SettingsReadingSections`, `SettingsDataSections`
   - `SearchScreen` -> `SearchFilterBottomSheet`, `SearchHeaderAndHistory`
   - `ReaderScreen` -> `ReaderContentArea`, `ReaderOverlays`
   - `TextReplacementDictionaryDialog` -> `TextReplacementSummarySection`, `TextReplacementEditDialog`
   - `TtsSettingsSection` -> `SystemTtsSettingsBlock`, `VieNeuTtsSettingsBlock`
   - `HomeScreen` -> `HomeReadingStatsTab`
   - `ReaderSettingsPanel` -> `ReaderDisplaySettingsSection`
5. **New helper unit tests**: Add `SearchFilterProcessorTest` and `StoryDetailChapterHelperTest`.

## Verification Plan

1. Verify every `.kt` file under `app/src/main/java/com/personal/apptruyen/ui/` obeys file line budgets (`<= 450` for ViewModel/Delegate/Controller/Loader/Tracker/Executor/Processor/Helper; `<= 600` for Screen/Section/Dialog/Block/Panel/Tab/Area/Overlays/Sheet/Header).
2. Run Android verification gate: `.\gradlew.bat ktlintCheck; .\gradlew.bat :app:lint; .\gradlew.bat testDebugUnitTest; .\gradlew.bat assembleDebug`.
3. Update `docs/progress.md` and `docs/changelog.md`, close the plan to `docs/plans/archive/2026-12/`, sync the plans index, and run documentation and governance test gates.

## Test Contract

- All 495 existing unit tests pass without modification.
- `SearchFilterProcessorTest`: covers `hasAnyNonDefaultFilter` (default vs non-default flags, Wikidich vs SsTruyện `maleOnly`), `applyLocalFilters` (genre matching, chapter minimum, `completedOnly`, Wikidich Unicode NFC non-male exclusion), and `deduplicateStories` (compound `sourceId:id` dedup preserving first occurrence).
- `StoryDetailChapterHelperTest`: covers `filterAndSortChapters` (ascending/descending, blank vs title/number/`chương N` query, paging limit and `canLoadMore` boundary) and `resolveChapterUrlForReading` (exact URL hit, regex substitution with hash suffix, fallback to story URL / decoded route URL).

[PLAN_APPROVED]
