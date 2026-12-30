# Plan: Hoàn thiện UX/UI, Độ tương phản, Edge-to-Edge, Reader MVI, Cài đặt & Đăng nhập Nguồn (Phase 1+2)

> **Status**: Completed
> **Date**: 2026-12-26
> **Risk Tier**: Tier 1 (Standard Feature/Bugfix — UI, Theme, Navigation, ViewModels, Unit Tests)

## Out of Scope

- Backend audio/download/scraper/backup services deferred to Phase 3.
- Database schema changes and version bumps are excluded from this phase.
- Refactoring oversized files into sub-files (deferred to Phase 5).
- Home, Explore, Downloads, and ReadingStats visual polish (deferred to Phase 4).

## Skills Loaded & Applied

- `apptruyen-audit` — Verified layer boundaries, Vietnamese UI, Compose stability, edge-to-edge insets, WCAG contrast, and MVI invariants.
- `verification-before-completion` — Will run ktlint, Android Lint, JUnit unit tests, Debug build, and docs/plan verification scripts.

## Assumptions & Dependencies

- `ISystemTtsInspector` and `IVieNeuModelManager` are already bound in Hilt DI (`TtsModule.kt`) and ready to inject into `ReaderViewModel`.
- `SettingsKeys.FONT_FAMILY`, `SettingsKeys.LINE_SPACING`, and `SettingsKeys.AUTO_SCROLL_SPEED` already exist in `SettingsDataStore.kt`.
- Existing unit tests will be updated to stub `StateFlow` return values explicitly so MockK does not throw `KotlinNothingValueException`.
- All user-facing strings remain 100% Vietnamese; no raw English exceptions are exposed.

## Verified Versions

- Kotlin `2.4.21` (JVM 17), Coroutines `1.11.0`
- Compose BOM `2026.05.01`, Material 3, Navigation Compose `2.9.8`
- Hilt `2.60.1`, `androidx.hilt:hilt-navigation-compose:1.3.0`
- Lifecycle `2.10.0`, DataStore `1.2.1`
- `compileSdk 36`, `targetSdk 36`, `minSdk 26`, AGP `9.4.1`, Gradle `9.6.0`
- JUnit Jupiter `5.11.4`, MockK `1.14.11`, Coroutines Test `1.11.0`

## Technical Plan

- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/MainActivity.kt`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/ui/theme/Color.kt`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/ui/theme/Theme.kt`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/ui/theme/ReaderThemeColors.kt`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/ui/navigation/AppNavigation.kt`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/ui/splash/SplashScreen.kt`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/ui/search/SearchViewModel.kt`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/ui/search/SearchScreen.kt`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/ui/detail/StoryDetailScreen.kt`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/ui/reader/ReaderViewModel.kt`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/ui/reader/ReaderScreen.kt`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/ui/reader/TtsControlBar.kt`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/ui/reader/ReaderSettingsPanel.kt`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/ui/reader/ChapterNavigation.kt`
- `[NEW]` `app/src/main/java/com/personal/apptruyen/ui/reader/OfflineTtsVoiceDialog.kt`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/ui/settings/SettingsModels.kt`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/ui/settings/SettingsViewModel.kt`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/ui/settings/SettingsScreen.kt`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/ui/settings/TtsSettingsSection.kt`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/ui/auth/SourceLoginViewModel.kt`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/ui/auth/SourceLoginScreen.kt`
- `[MODIFY]` `app/src/test/java/com/personal/apptruyen/ui/reader/ReaderViewModelTest.kt`
- `[MODIFY]` `app/src/test/java/com/personal/apptruyen/ui/settings/SettingsViewModelTest.kt`
- `[MODIFY]` `app/src/test/java/com/personal/apptruyen/ui/search/SearchViewModelTest.kt`
- `[NEW]` `app/src/test/java/com/personal/apptruyen/ui/auth/SourceLoginViewModelTest.kt`
- `[MODIFY]` `docs/progress.md`
- `[MODIFY]` `docs/changelog.md`

### Summary of Changes

1. **Theme, Contrast & Entry Point**: Replace `collectAsState()` with `collectAsStateWithLifecycle()` in `MainActivity.kt`; add WCAG AA tokens (`PrimaryLightAccessible`, `ErrorDark`, `OnErrorDark`, `OnSurfaceVariant*`, `OutlineVariant*`, `SurfaceContainerHigh*`, `GradientAbout*`) in `Color.kt`; update `Theme.kt` with safe `findActivity()` helper; add `errorColor` to `ReaderThemeColors.kt`.
2. **Adaptive Navigation & Splash**: Keep `NavHost` at a single call site across compact and expanded widths in `AppNavigation.kt` (also guarding `windowSizeClass != null`); complete `SplashScreen` animations before navigation, add `navigationBarsPadding()`, and set dark-surface system bar icon appearance with safe restore on dispose.
3. **Search Autocomplete & Filter Sync**: Track `submittedQuery` in `SearchViewModel.kt`, call `viewModel.onQueryChange(it.text)` from `SearchScreen.kt` `TextField`, keep IME composition intact, show suggestions when editing a new query, and pass current `textFieldValue.text.trim().isNotBlank()` to `FilterBottomSheet`.
4. **StoryDetail Duplicate Key & Insets**: Key chapter items with `"${ch.chapterNumber}_${ch.url}_$index"`, add `imePadding()`/`navigationBarsPadding()`, and hide the jump FAB when `displayedChapters` is empty.
5. **Reader MVI, Edge-to-Edge, Conflicts & Offline Voice Dialog**: Add `OfflineTtsVoiceDialog.kt`; inject `ISystemTtsInspector` and `IVieNeuModelManager` into `ReaderViewModel.kt`; route all TTS actions through `ReaderIntent`; preload `catalogVoiceOptions` before playback; add end-of-story guards, Copy/Auto-scroll/TTS conflict guards, status/nav bar icon sync with `ReaderTheme`, proper insets on `ReaderScreen`/`TtsControlBar`/`ReaderSettingsPanel`, `FlowRow` font chips, brightness reset, wired chapter nav buttons, `Locale.US` formatting, and `Timber.w` on non-cancellation catches.
6. **Settings & Source Login UX**: Expose global `fontFamily`, `lineSpacing`, `autoFormatEnabled`, and `autoScrollSpeed` in `SettingsScreen.kt`; resolve 3 deprecation warnings and About card contrast; use `rememberSaveable` for import confirm dialog; decouple VieNeu preview tab from persisted engine mode in `TtsSettingsSection.kt` and stop falling back to stale voices on empty probe; isolate `pasteErrorMessage` in `SourceLoginViewModel.kt`; harden `SourceLoginScreen.kt` with `BackHandler`, load progress bar, Vietnamese error view, refresh button, logout confirmation, and fixed premature login detection.

## Verification Plan

- Run `node scripts/verify-plan.mjs docs/plans/active/2026-12-26-ux-ui-reader-settings-polish-implementation-plan.md` and confirm `CRITIC_REQUIRED no` and `PLAN_VERIFIED OK`.
- Run `.\gradlew.bat ktlintCheck :app:lint testDebugUnitTest assembleDebug --no-daemon` and confirm `BUILD SUCCESSFUL` with zero ktlint/lint errors and all unit tests passing.
- Run `node --test .agents/scripts/*.test.js .agents/scripts/hooks/*.test.js; node scripts/verify-docs.mjs; node scripts/sync-plans-index.mjs --check` after archiving the completed plan.

## Test Contract

- `ReaderViewModelTest`: verifies end-of-story guard (`NextChapter` and `LoadNextOnScroll`), all new TTS `ReaderIntent`s, Copy Mode / Auto-scroll / TTS conflict guards, `catalogVoiceOptions` preloading, and `isOfflineVoiceDialogVisible` / `DismissOfflineVoiceDialog` / `SwitchToVieNeuFromDialog`.
- `SettingsViewModelTest`: verifies reading and persisting `fontFamily`, `lineSpacing`, and `autoScrollSpeed`.
- `SearchViewModelTest`: verifies `searchSuggestions` filtering on `onQueryChange` and `submittedQuery` updates across `search`, `clearQuery`, `browseByGenre`, `browseByFilterOnly`, and `clearFilter`.
- `SourceLoginViewModelTest`: verifies `pasteErrorMessage` isolation from `errorMessage` and `clearMessages()`, `onPasteCookie` success/error, `onLoginDetected`, and `logout`.

[PLAN_APPROVED]
