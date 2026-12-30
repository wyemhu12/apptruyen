# Plan: Phase 3 Backend Hardening & Phase 4 Core Screens UX/UI Polish

- **Status**: Completed
- **Date**: 2026-12-26
- **Risk Tier**: Tier 2 High-Risk (`TtsService`, `DownloadService`, `BaseScraper`, `data/remote/auth/`, `BackupRepository`)

## Out of Scope

- Room database schema version bumps or migrations (`AppDatabase` remains at v9 with `androidx.room3:3.0.3` + `sqlite-bundled:2.7.1`).
- Adding new story sources or modifying `ScraperModule.kt` / `StorySource` registration.
- Splitting oversized UI/ViewModel files into multi-file modules (deferred to Phase 5 refactor).
- `ReaderScreen` / `ReaderViewModel` MVI changes (completed in Phase 1+2).
- Release APK builds (`assembleRelease` runs only on explicit user request).
- Changes to `AndroidManifest.xml`, `network_security_config`, or `.agents/**` governance files.

## Skills Loaded & Applied

- `.agents/rules/00-core.md` & `.agents/rules/01-workflow.md` — Enforced Tier 2 Zero-Self-Execution planning contract, 100% Vietnamese UI strings, Kotlin safety (no `!!`, `GlobalScope`, `runBlocking`, or silent `catch`; always rethrow `CancellationException`), and verification gates.
- `.agents/rules/02-scraping.md` — Enforced `BaseScraper` inheritance, Wikidich rate-limit fail-fast on HTTP `403`/`429`/`503`, zero cookie logging, and offline `MockWebServer` unit tests.
- `app/src/main/java/com/personal/apptruyen/data/AGENTS.md` — Enforced Room 3.0 transaction safety, guarded `data/remote/auth/` handling, and `CancellationException` propagation.
- `app/src/main/java/com/personal/apptruyen/tts/AGENTS.md` — Enforced deterministic Media3/VieNeu teardown, native ONNX session cleanup, and off-Main I/O.
- `app/src/main/java/com/personal/apptruyen/ui/AGENTS.md` — Enforced Compose-only Material 3 UI, `collectAsStateWithLifecycle()`, `48.dp` touch targets, and pure presentational components.
- `docs/memory/INDEX.md` + `docs/memory/episodes/{scraper-network,room-data-tts,compose-ui-coroutines}.md` — Applied prior lessons: `LazyScrollHelpers.shouldTriggerLoadMore`, `FadeInListItem` (no per-item `AnimatedVisibility`), `WebViewContentLoader.isAllowedDomain` dot-boundary checks, `StateFlow` MockK stubbing, `withWriteTransaction` merge safety, and `TextReplacementHelper` JSON serialization.

## Assumptions & Dependencies

- `[SRC]` `app/src/main/java/com/personal/apptruyen/tts/vieneu/VieNeuModelManager.kt:110-112` calls synchronous `refreshStatus()` inside `init` on the constructing thread (Main during Hilt injection); `SettingsViewModel.kt:119` also calls `vieNeuModelManager.refreshStatus()` directly on Main inside `init`. `runDownloadLocked()` (`VieNeuModelManager.kt:378`) already holds `modelOperationMutex` on `Dispatchers.IO`, so it must call `refreshStatus()` directly (never re-enter `modelOperationMutex`).
- `[SRC]` `app/src/main/java/com/personal/apptruyen/tts/vieneu/VieNeuTtsBackend.kt:70-163` calls `modelManager.refreshStatus()` synchronously in `initialize()` and calls `modelManager.loadVoice(voiceIdSnapshot)` inside `serviceScope.launch` (which runs on `Dispatchers.Main.immediate` per `TtsService.kt:121`). `TtsService.kt:489-545` already handles asynchronous `TtsEngineCallbacks.onReady`/`onError` via `mainHandler.post` and `pendingPlayOnInit`.
- `[SRC]` `app/src/main/java/com/personal/apptruyen/tts/vieneu/VieNeuOnnxSynthesizer.kt:264-370,693-707` increments `loadGeneration` inside `ensureLoaded()` (`line 345`) and does not check `currentCoroutineContext().ensureActive()` after native `ortEnv.createSession(...)` calls; furthermore, `pre`/`dec`/`ac`/`codec` local vals (`lines 322-327`) are only assigned to `sessPre`/`sessDec`/`sessAc`/`sessCodecStep` at `lines 339-342`, so mid-flight failure/cancellation leaks already-created sessions and causes `TtsService.onDestroy()`'s `unloadIfGenerationMatches(synthGen)` (`TtsService.kt:315-321`) to skip unloading when `loadGeneration` incremented.
- `[SRC]` `app/src/main/java/com/personal/apptruyen/tts/TtsService.kt:284-331` returns `START_STICKY` in `onStartCommand()` (`line 290`) and does not clear `mainHandler` callbacks or call `stateMachine.onStopRequested()` in `onDestroy()` before releasing `mediaSession`/`ttsPlayer`.
- `[SRC]` `app/src/main/java/com/personal/apptruyen/download/DownloadService.kt:126-132,279,432-497` accesses `wakeLock` without synchronization across Main (`acquireWakeLock`/`releaseWakeLock`) and `Dispatchers.IO` (`renewWakeLock`), uses `storyTitle.hashCode()` for completion/cancellation notification IDs (`lines 443,460`), and calls `context.startService(intent)` in `cancelDownload()` without a `try/catch` guard.
- `[SRC]` `app/src/main/java/com/personal/apptruyen/data/remote/BaseScraper.kt:68-107` treats HTTP `429` and `500..599` as retryable for all subclasses, causing `WikidichScraper` (`fetchDocumentWithRetry` and `fetchAjaxFragment` at `WikidichScraper.kt:813`) to retry `429`/`503` 3 times instead of failing fast. `DownloadRepository.fetchChapterWithRetry()` (`DownloadRepository.kt:135-170`) also retries non-retryable `ScraperException`s (`ParseException`, permanent `4xx`) and amplifies retries on top of `BaseScraper.fetchDocumentWithRetry()`.
- `[SRC]` `app/src/main/java/com/personal/apptruyen/data/remote/auth/SourceAuthManager.kt:148-167` passes extracted cookie tokens directly into OkHttp `.header("Cookie", ...)` without validating RFC 7230 / OkHttp header characters (`\r`, `\n`, control chars `< 0x20` or `>= 0x7F`, whitespace, `;`), which throws uncaught `IllegalArgumentException`.
- `[SRC]` `app/src/main/java/com/personal/apptruyen/data/repository/BackupRepository.kt:389,405-485` rejects `chapterNum <= 0` (`line 389`), inserts `data.chapters` and `data.readingProgress` without verifying `storyId` exists in `stories` (risking `FOREIGN KEY constraint failed`), and overwrites/drops backup `storyCustomReplacements` via `existing.storyCustomReplacements.ifBlank { storyBackup.storyCustomReplacements }` (`lines 433-434`). `StoryDao.getAllStoriesOnce()` (`StoryDao.kt:71`) and `TextReplacementHelper.parseReplacementItems` / `serializeReplacementItems` (`TextReplacementHelper.kt:95-134`) already exist for safe FK checks and JSON rule merging.
- `[SRC]` `app/src/main/java/com/personal/apptruyen/data/remote/WebViewContentLoader.kt:107-141` checks only `isAllowedDomain(host)` without enforcing `https` scheme or setting `allowFileAccess = false` / `allowContentAccess = false`. `SsTruyenScraper.getChapterContent()` (`SsTruyenScraper.kt:648-655`) passes legacy `http://` `/chuong-` URLs verbatim without upgrading to `https://`.
- `[SRC]` Core UI screens & ViewModels inspected line-by-line: `ExploreScreen.kt:238-395`, `ExploreViewModel.kt:36-269`, `SearchScreen.kt:423,489-573,1043`, `SearchViewModel.kt:50-629`, `StoryDetailScreen.kt:78-735`, `StoryDetailViewModel.kt:44-485`, `DownloadsScreen.kt:140-417`, `DownloadsViewModel.kt:20-96`, `HomeScreen.kt:126-399,656-662`, `HomeViewModel.kt:66-150`, `ReadingStatsScreen.kt:160-326`, `ReadingStatsViewModel.kt:21-93`, `ShimmerEffect.kt:150-200`, `StoryCardPremium.kt:75-85,335-466`, `SettingsScreen.kt:53,664-843`.
- `[CMD]` All existing test suites enumerated via `Get-ChildItem -Path app/src/test -Recurse -File` and verified against `git grep` caller scans for every symbol touched.

## Verified Versions

- Kotlin `2.4.21` (JVM 17), Coroutines `1.11.0`, `kotlinx-serialization-json` `1.11.0`, `kotlinx-collections-immutable` `0.3.8` (`app/build.gradle.kts`, `build.gradle.kts`)
- AGP `9.4.1`, Gradle `9.6.0`, KSP `2.3.12`, ktlint plugin `14.2.0` (`build.gradle.kts`, `gradle/wrapper/gradle-wrapper.properties`)
- Compose BOM `2026.05.01`, Material 3, Navigation Compose `2.9.8`, Lifecycle `2.10.0`, `compileSdk 36` / `targetSdk 36` / `minSdk 26` (`app/build.gradle.kts`)
- Hilt `2.60.1`, Room 3.0 (`androidx.room3:3.0.3` + `androidx.sqlite:sqlite-bundled:2.7.1`), DataStore `1.2.1` (`app/build.gradle.kts`)
- OkHttp `5.3.2` + `mockwebserver3:5.3.2`, Jsoup `1.22.2`, Coil `3.4.0`, Media3 `1.11.1`, ONNX Runtime `1.32.0`, JNA `5.19.1`, Timber `5.0.1` (`app/build.gradle.kts`)
- JUnit Jupiter `5.11.4`, MockK `1.14.11`, Coroutines Test `1.11.0` (`app/build.gradle.kts`)

## Caller-First Design Sketch

### Part A — Phase 3: Backend Hardening (Tier 2)

1. **Off-Main VieNeu Disk I/O (`VieNeuModelManager`, `VieNeuTtsBackend`, `SettingsViewModel`)**:
   - `IVieNeuModelManager`: add `suspend fun refreshStatusAsync() { refreshStatus() }` so existing mocks remain source-compatible while `VieNeuModelManager` overrides it with `withContext(ioDispatcher) { modelOperationMutex.withLock { refreshStatus() } }`.
   - `VieNeuModelManager`: add injectable `ioDispatcher: CoroutineDispatcher = Dispatchers.IO` to `internal constructor` (`@Inject constructor` keeps default `Dispatchers.IO`) and use `ioDispatcher` across **all** coroutine entry points (`init`, `refreshStatusAsync()`, `startDownload()`, and `deleteModels()`, replacing hardcoded `Dispatchers.IO` at lines `184` and `197`).
     - Add `private val explicitOperationStarted = AtomicBoolean(false)` and `@Volatile private var initScanJob: Job? = null`.
     - In `init`: launch `initScanJob = appScope.launch(ioDispatcher) { if (explicitOperationStarted.get()) return@launch; modelOperationMutex.withLock { if (explicitOperationStarted.get()) return@withLock; refreshStatus() } }` so Hilt injection never blocks Main.
     - At the synchronous start of `startDownload()`, `deleteModels()`, and `refreshStatusAsync()`: set `explicitOperationStarted.set(true)` and call `initScanJob?.cancel()`, guaranteeing the cold-start `init` scan can never acquire `modelOperationMutex` afterward and overwrite a fast `Error` state (e.g., low disk space in `VieNeuModelManagerTest:166-180`) with `NotDownloaded`.
     - Keep `runDownloadLocked()` calling `refreshStatus()` directly since it already holds `modelOperationMutex`.
   - `SettingsViewModel.init`: replace `vieNeuModelManager.refreshStatus()` (`line 119`) with `viewModelScope.launch { vieNeuModelManager.refreshStatusAsync() }`.
   - `VieNeuTtsBackend`: add injectable `ioDispatcher: CoroutineDispatcher = Dispatchers.IO` and `@Volatile private var initJob: Job? = null`.
     - `initialize(callbacks)`: stores `this.callbacks = callbacks`, cancels prior `initJob?.cancel()`, launches `initJob = serviceScope.launch` that executes `withContext(ioDispatcher) { modelManager.refreshStatusAsync() }`, checks `currentCoroutineContext().ensureActive()` AND stale-callback guard `if (this@VieNeuTtsBackend.callbacks !== callbacks) return@launch`, validates deleting/G2P/ready flags, bumps synthesizer/phonemizer generations, resolves `selectedVoiceId`, and dispatches `callbacks.onReady(...)` or `callbacks.onError(...)` (rethrowing `CancellationException`; also re-checking `this@VieNeuTtsBackend.callbacks === callbacks` before invoking `callbacks.onError(...)` in `catch (e: Throwable)`).
     - `speak(text, utteranceId)`: awaits `initJob?.join()` inside `synthesisJob` before reading `selectedVoiceId` and checking model readiness, then loads the voice off Main via `withContext(ioDispatcher) { modelManager.loadVoice(voiceIdSnapshot) }`.
     - `shutdown()`: cancels `initJob?.cancel(); initJob = null` before clearing `callbacks = null`.

2. **DownloadService Thread Safety, Notification ID Safety & Background Cancel Guard (`DownloadService`)**:
   - Guard `wakeLock` with `private val wakeLockLock = Any()` across `acquireWakeLock()`, `renewWakeLock(jobToken: Long)`, and `releaseWakeLock()`. Mark `@Volatile private var activeDownloadToken: Long = 0L`. In `renewWakeLock(jobToken)`, inside `synchronized(wakeLockLock)`, return immediately unless `activeDownloadToken == jobToken && wakeLock != null`, eliminating any Main/IO race that could re-acquire a released WakeLock.
   - Add deterministic `internal fun completionNotificationId(storyId: String): Int = COMPLETION_NOTIFICATION_ID_BASE + ((storyId.hashCode() and 0x7FFFFFFF) % COMPLETION_NOTIFICATION_ID_RANGE)` (`10_000..1_009_999`), guaranteeing zero collision with `DownloadService.NOTIFICATION_ID` (`3001`) or `TtsService` (`1001`) and safe handling of `Int.MIN_VALUE`. Pass `storyId` into `sendCompletionNotification(...)` and `sendCancellationNotification(...)`.
   - Add internal testable seam `internal fun cancelDownloadInternal(context: Context, intent: Intent)` wrapping `context.startService(intent)` in `try/catch (e: Exception)` logging `Timber.w(e, ...)` so API 31+ `BackgroundServiceStartNotAllowedException` never crashes when the service is already stopped; public `fun cancelDownload(context: Context)` constructs the `ACTION_CANCEL` `Intent` and delegates to `cancelDownloadInternal(context, intent)` (enabling pure JVM unit testing in `DownloadServiceTest` without Robolectric).

3. **TtsService Teardown Hardening & ONNX Unload Race (`TtsService`, `VieNeuOnnxSynthesizer`)**:
   - `TtsService.onStartCommand()`: return `START_NOT_STICKY`; if `intent == null && paragraphs.isEmpty() && !stateMachine.isActiveOrBuffering`, call `stopSelf(startId)`.
   - `TtsService.onDestroy()`: call `mainHandler.removeCallbacksAndMessages(null)`, `mediaButtonHandler.removeCallbacksAndMessages(null)`, and `stateMachine.onStopRequested()` BEFORE `serviceScope.cancel()` and before releasing `mediaSession`/`ttsPlayer`; then after shutting down `vieNeuBackend`/`audioTrackStreamPlayer`/`systemBackend` and setting `activeBackend = null`, call `mainHandler.removeCallbacksAndMessages(null)` and `mediaButtonHandler.removeCallbacksAndMessages(null)` a second time so no late binder-thread Android `TextToSpeech` callback lingers post-destroy.
   - `VieNeuOnnxSynthesizer`: separate `loadGeneration` (owned by service lifecycle: bumped ONLY by `bumpLoadGeneration()` in `VieNeuTtsBackend.initialize()`) from `private val streamEpoch = AtomicLong(0L)` (incremented in `ensureLoaded()` and `unloadLocked()` to invalidate stale `synthesizeStream` loops; switch `synthesizeStream()` at `lines 455, 558, 636` from `loadGeneration.get()` to `streamEpoch.get()`).
     - Inside `ensureLoaded()` under `sessionMutex.withLock`: call `currentCoroutineContext().ensureActive()` before session creation, assign `sessPre`, `sessDec`, `sessAc`, `sessCodecStep` incrementally as each `createSession()` returns (so `catch (e: Throwable) { unloadLocked(); throw e }` closes every partially created native session), and call `currentCoroutineContext().ensureActive()` again before committing `loaded = true` and `streamEpoch.incrementAndGet()`.
     - Because `ensureLoaded()` no longer increments `loadGeneration`, `TtsService.onDestroy()`'s `unloadIfGenerationMatches(synthGen)` still matches and unloads even if `ensureLoaded()` finished concurrently, while a newly started `TtsService` calling `bumpLoadGeneration()` safely preserves sessions for reuse. Add an internal pure helper/hook to unit-test generation matching & mid-load cancellation cleanup cleanly on JVM.

4. **Wikidich Rate-Limit Fail-Fast & Retry Amplification Elimination (`StorySource`, `BaseScraper`, `WikidichScraper`, `DownloadRepository`)**:
   - `StorySource`: add `val handlesInternalRetries: Boolean get() = false`.
   - `BaseScraper`: override `override val handlesInternalRetries: Boolean = true`; add `protected open val nonRetryableHttpCodes: Set<Int> = emptySet()` and make `protected open fun isRetryableScraperException(e: ScraperException): Boolean` return `false` when `e is ScraperException.HttpException && e.statusCode in nonRetryableHttpCodes`.
   - `WikidichScraper`: override `override val nonRetryableHttpCodes: Set<Int> = setOf(403, 429, 503)` so both `BaseScraper.fetchDocumentWithRetry()` and `WikidichScraper.fetchAjaxFragment()` fail fast after 1 attempt with zero backoff on Cloudflare/Wikidich rate-limits.
   - `DownloadRepository`:
     - Add `internal fun isRetryableDownloadError(source: StorySource, error: Throwable?): Boolean` returning `false` for `LoginRequiredException`, `CircuitOpenException`, `ParseException`, `UnknownException`, Wikidich `RATE_LIMIT_HTTP_CODES`, and permanent `4xx` (`statusCode in 400..499 && statusCode != 408 && statusCode != 429`).
     - In `fetchChapterWithRetry()`: cap attempts to `val maxAttempts = if (source.handlesInternalRetries) 1 else MAX_RETRY_ATTEMPTS` (eliminating 3x3 retry amplification for `BaseScraper` subclasses while keeping retry behavior intact for custom/mock `StorySource` implementations), and fail fast immediately when `!isRetryableDownloadError(source, e)`.
     - Only append chapters with retryable errors (`isRetryableDownloadError(source, outcome.error)`) to `failedChapters` so the end-of-session `retryPass` never retries permanent `404`/`ParseException`/rate-limit failures.

5. **Malformed Cookie Paste Validation (`SourceAuthManager`)**:
   - Add `internal fun isValidHeaderCookieToken(token: String): Boolean` rejecting empty tokens, whitespace, `;`, control chars `<= 0x20`, and non-ASCII/DEL `>= 0x7F`.
   - In `importCookies()`, validate `isValidHeaderCookieToken(token)` before constructing `Request.Builder().header("Cookie", ...)` and return `SessionVerifyResult.InvalidCookie("Chuỗi cookie chứa ký tự không hợp lệ")` if invalid; also catch `IllegalArgumentException` around request building/execution as fallback (never logging raw cookie strings).

6. **BackupRepository Orphan FK Guard & Smart Replacement Merge (`BackupRepository`)**:
   - Phase 1 (`BackupRepository.kt:389`): allow `chapterNum >= 0` (`if (chapterNum == null || chapterNum < 0)`) to support prologue Chapter 0 (`chuong-0`) while rejecting negative/non-numeric entries.
   - Phase 2a: after inserting/updating `data.stories`, construct `validStoryIds = storyDao.getAllStoriesOnce().mapTo(HashSet()) { it.id }.apply { data.stories.forEach { add(it.id) } }`; filter `data.chapters` and `data.readingProgress` to `it.storyId in validStoryIds` (logging skipped orphan count with `Timber.w`), and skip Phase 2b ZIP entries whose `storyId !in validStoryIds`.
   - Add `internal fun mergeStoryReplacements(existingJson: String, backupJson: String): String`: combines `TextReplacementHelper.parseReplacementItems(existingJson)` and `parseReplacementItems(backupJson)`, preserving existing order and entries while appending non-duplicate backup rules (deduplicated by `(if (caseSensitive) from else from.lowercase(Locale.ROOT), caseSensitive)`), falling back gracefully when either side is blank or legacy non-JSON.

7. **WebView Scheme Hardening & Legacy HTTPS Upgrade (`WebViewContentLoader`, `SsTruyenScraper`)**:
   - `WebViewContentLoader`: add `fun isAllowedUrl(url: String?, allowedDomains: Collection<String> = ALLOWED_DOMAINS): Boolean` requiring `uri.scheme.equals("https", ignoreCase = true)` AND `isAllowedDomain(uri.host, allowedDomains)`. Enforce `isAllowedUrl(...)` in both `loadContent(url)` and `shouldOverrideUrlLoading(...)`; explicitly set `settings.allowFileAccess = false` and `settings.allowContentAccess = false`.
   - `SsTruyenScraper`: add `internal fun upgradeLegacyHttpUrl(url: String): String` upgrading `http://` to `https://` for non-localhost/non-`127.0.0.1` hosts and apply it in `getChapterContent()` for both legacy `/chuong-` and normalized routes.

### Part B — Phase 4: Core Screens UX/UI Polish

8. **Explore (`ExploreViewModel`, `ExploreScreen`)**:
   - `ExploreState`: add `loadMoreError: String? = null` and `refreshError: String? = null`; add `retryLoadMore()` and `clearRefreshError()`. Log genre-load catch with `Timber.w`.
   - Pagination error state machine: on page 2+ exception in `loadMore()`, set `isLoadingMore = false, canLoadMore = false, loadMoreError = (e as? ScraperException)?.message ?: "Không thể tải thêm truyện. Vui lòng thử lại."` while leaving `error` untouched (prevents infinite `shouldTriggerLoadMore` loops and preserves `ExploreViewModelTest:159`). In `retryLoadMore()`, guard `if (_state.value.isLoadingMore || _state.value.loadMoreError == null) return`, update `_state.update { it.copy(canLoadMore = true, loadMoreError = null) }`, and call `loadMore()`. Clear `loadMoreError = null` on all page-1 reloads/resets (`loadFirstPage`, `pullToRefresh`, `handleActiveSourceSwitched`) and at the start of `loadMore()`.
   - `ExploreScreen`: add `SnackbarHost` for transient `refreshError` on non-empty list; render Wikidich login banner above empty/error branches and show `"Đăng nhập Wikidich"` CTA when page-1 fails with `loginRequiredSources.contains("wikidich")`; add full-span pagination error footer with `"Thử lại"` button for `loadMoreError`; raise banner dismiss `IconButton` to `48.dp`.

9. **Search (`SearchViewModel`, `SearchScreen`)**:
   - `SearchState`: add `loadMoreError: String? = null` and `retryLoadMore()`.
   - Pagination error state machine: on page 2+ exception in `loadMoreFilterResults()`, set `isLoadingMore = false, canLoadMore = false, loadMoreError = (e as? ScraperException)?.message ?: "Không thể tải thêm truyện. Vui lòng thử lại."` while leaving `error` untouched (loaded results stay visible, zero infinite retry loop). In `retryLoadMore()`, guard `if (_state.value.isLoadingMore || _state.value.loadMoreError == null) return`, update `_state.update { it.copy(canLoadMore = true, loadMoreError = null) }`, and call `loadMoreFilterResults()`. Clear `loadMoreError = null` on all page-1 reloads/resets (`search`, `browseByGenre`, `browseByFilterOnly`, `clearFilter`, `handleActiveSourceSwitched`) and at the start of `loadMoreFilterResults()`.
   - `SearchScreen`: add pagination error footer with `"Thử lại"` button; center error `Text` (`TextAlign.Center`) and retry either keyword search or active filter browse; distinguish `"Hiển thị X truyện"` (filter browse when `submittedQuery.isBlank()`) vs `"Tìm thấy X truyện"` (keyword search); raise banner dismiss & history delete `IconButton`s to `48.dp`.

10. **StoryDetail (`StoryDetailViewModel`, `StoryDetailScreen`)**:
    - `DetailState`: add `isLoadingMoreChapters: Boolean = false` and `snackbarMessage: String? = null`; add `clearSnackbarMessage()`. Emit Snackbar `"Các chương này đã được tải đầy đủ"` when target chapters are already downloaded, and emit Snackbar (instead of wiping screen via `error`) when `DownloadService.startDownload()` returns `false`.
    - `StoryDetailScreen`: hoist `LazyListState`, replace inline `index == displayedChapters.size - 10` `LaunchedEffect` with `derivedStateOf` + `shouldTriggerLoadMore(...)`; show bottom spinner only when `state.isLoadingMoreChapters`; show collapsed story title + surface background in `TopAppBar` once scrolled past `HeroSection`; promote `"Tiếp tục đọc (Chương X)"` to primary `Button` (and `"Đọc từ đầu"` to `OutlinedButton`) when `lastReadChapter != null`; show `isPreparingDownload` indicator & disable download buttons while preparing; render Vietnamese empty state `"Không tìm thấy chương phù hợp"` when chapter search yields 0 results; raise cancel download `IconButton` to `48.dp`.

11. **Downloads (`DownloadsViewModel`, `DownloadsScreen`)**:
    - Add `enum class DownloadSortOption(val label: String)`: `RECENT("Gần đây")` (preserves Room's `addedTimestamp DESC` order since `Story` domain model at `Story.kt:6-18` does not carry `addedTimestamp`), `ALPHA_ASC("A → Z")`, `SIZE_DESC("Dung lượng")`, `CHAPTERS_DESC("Số chương")`. Add `isLoading: StateFlow<Boolean>` (initially `true`, flips `false` on first DB emission), `sortOption: StateFlow<DownloadSortOption>`, `setSortOption()`, `snackbarMessage: StateFlow<String?>`, and `clearSnackbarMessage()`.
    - `DownloadsScreen`: show shimmer skeleton while `isLoading && allDownloads.isEmpty()`; add horizontally scrollable sort chips; fix `LazyColumn` key to `"${it.story.sourceId}:${it.story.id}"`; use `SubcomposeAsyncImage` with shimmer + gradient fallback, author line, and source badge; use non-clipping stacked/wrapped delete confirmation dialog buttons; fix `DefaultLocale` lint using `Locale.US` in `formatSize()`.

12. **Home (`HomeViewModel`, `HomeScreen`)**:
    - Add `isLoading: StateFlow<Boolean>` backed by eager `init` collection of `readingProgressRepository.getRecentlyReadStories()` into an internal `_rawRecentlyRead: MutableStateFlow<List<Story>>` (setting `_isLoading.value = false` on first emission deterministically in both UI and `HomeViewModelTest`, without depending on `SharingStarted.WhileSubscribed(5000)` timing). Add `refreshError: StateFlow<String?>` + `clearRefreshError()` (replaces silent `Timber.d` on refresh failure), and `restoreToReadingList(progress: ReadingProgress)` for Undo.
    - `HomeScreen`: show shimmer while `isLoading`; show Snackbar for `refreshError`; make sort chips horizontally scrollable; snapshot `progressMap[story.id]` before delete and offer `"Hoàn tác"` Snackbar action calling `restoreToReadingList(previousProgress)`; set `contentDescription = "Xóa ${story.title} khỏi lịch sử đọc"`; unify `formatReadingTime` to `"Xh Yp"` / `"Yp"`.

13. **ReadingStats (`ReadingStatsViewModel`, `ReadingStatsScreen`)**:
    - Add `error: String? = null` and `val hasAnyStats: Boolean` to `StatsState`; wrap `loadStats()` in `try/catch` (rethrowing `CancellationException`, logging `Timber.w`).
    - `ReadingStatsScreen`: render error state with `"Thử lại"` and Vietnamese empty state when `!state.hasAnyStats`; fix `WeeklyBarChart` overflow by isolating the bar inside `Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.BottomCenter)` below fixed value label; unify duration formatting (`"Xh Yp"`).

14. **Shared Components & Settings Crash Logs (`ShimmerEffect`, `StoryCardPremium`, `SettingsScreen`)**:
    - `ShimmerEffect.kt`: reorder `ShimmerStoryGrid(modifier: Modifier = Modifier, count: Int = 6)` to fix `ModifierParameter` lint and compute adaptive columns (`>= 2` at `150.dp` min tile width via `BoxWithConstraints`) matching `ExploreScreen`.
    - `StoryCardPremium.kt`: re-enable Material 3 `ripple()` (remove `indication = null`, clip card bounds), replace `"ch"` with `"chương"` in `StoryCardGrid`, and use high-contrast source badge backgrounds (`#1565C0` / `#B45309` at `0.92f` alpha with bold white text).
    - `SettingsScreen.kt`: add `showAllCrashLogs` expandable toggle (`"Xem thêm (X lỗi khác)"` / `"Thu gọn"`) and `scope.launch { snackbarHostState.showSnackbar("Đã sao chép nhật ký lỗi") }` on crash-log copy.

## Technical Plan

### Part A — Backend Hardening (Production)
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/tts/vieneu/VieNeuModelManager.kt`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/tts/vieneu/VieNeuTtsBackend.kt`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/tts/vieneu/VieNeuOnnxSynthesizer.kt`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/tts/TtsService.kt`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/ui/settings/SettingsViewModel.kt`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/download/DownloadService.kt`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/data/remote/StorySource.kt`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/data/remote/BaseScraper.kt`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/data/remote/WikidichScraper.kt`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/data/repository/DownloadRepository.kt`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/data/remote/auth/SourceAuthManager.kt`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/data/repository/BackupRepository.kt`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/data/remote/WebViewContentLoader.kt`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/data/remote/SsTruyenScraper.kt`

### Part B — Core Screens UX/UI Polish (Production)
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/ui/explore/ExploreViewModel.kt`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/ui/explore/ExploreScreen.kt`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/ui/search/SearchViewModel.kt`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/ui/search/SearchScreen.kt`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/ui/detail/StoryDetailViewModel.kt`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/ui/detail/StoryDetailScreen.kt`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/ui/downloads/DownloadsViewModel.kt`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/ui/downloads/DownloadsScreen.kt`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/ui/home/HomeViewModel.kt`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/ui/home/HomeScreen.kt`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/ui/stats/ReadingStatsViewModel.kt`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/ui/stats/ReadingStatsScreen.kt`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/ui/components/ShimmerEffect.kt`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/ui/components/StoryCardPremium.kt`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/ui/settings/SettingsScreen.kt`

### Unit Tests & Docs
- `[MODIFY]` `app/src/test/java/com/personal/apptruyen/tts/vieneu/VieNeuModelManagerTest.kt`
- `[MODIFY]` `app/src/test/java/com/personal/apptruyen/tts/vieneu/VieNeuTtsBackendTest.kt`
- `[MODIFY]` `app/src/test/java/com/personal/apptruyen/tts/vieneu/VieNeuOnnxSynthesizerFlushTest.kt`
- `[MODIFY]` `app/src/test/java/com/personal/apptruyen/ui/settings/SettingsViewModelTest.kt`
- `[MODIFY]` `app/src/test/java/com/personal/apptruyen/download/DownloadServiceTest.kt`
- `[MODIFY]` `app/src/test/java/com/personal/apptruyen/data/remote/WikidichScraperTest.kt`
- `[MODIFY]` `app/src/test/java/com/personal/apptruyen/data/repository/DownloadRepositoryTest.kt`
- `[MODIFY]` `app/src/test/java/com/personal/apptruyen/data/remote/auth/SourceAuthManagerTest.kt`
- `[MODIFY]` `app/src/test/java/com/personal/apptruyen/data/repository/BackupRepositoryTest.kt`
- `[MODIFY]` `app/src/test/java/com/personal/apptruyen/data/remote/WebViewContentLoaderTest.kt`
- `[MODIFY]` `app/src/test/java/com/personal/apptruyen/data/remote/SsTruyenScraperTest.kt`
- `[MODIFY]` `app/src/test/java/com/personal/apptruyen/ui/explore/ExploreViewModelTest.kt`
- `[MODIFY]` `app/src/test/java/com/personal/apptruyen/ui/search/SearchViewModelTest.kt`
- `[MODIFY]` `app/src/test/java/com/personal/apptruyen/ui/detail/StoryDetailViewModelTest.kt`
- `[MODIFY]` `app/src/test/java/com/personal/apptruyen/ui/downloads/DownloadsViewModelTest.kt`
- `[MODIFY]` `app/src/test/java/com/personal/apptruyen/ui/home/HomeViewModelTest.kt`
- `[MODIFY]` `app/src/test/java/com/personal/apptruyen/ui/stats/ReadingStatsViewModelTest.kt`
- `[MODIFY]` `docs/progress.md`
- `[MODIFY]` `docs/changelog.md`

## Verification Plan

1. **Plan Verification Gate**:
   - `node scripts/verify-plan.mjs docs/plans/active/2026-12-26-phase3-4-backend-hardening-and-ux-polish-implementation-plan.md` -> must emit `CRITIC_REQUIRED yes` and `PLAN_VERIFIED OK`.
2. **Android Build, Lint & Unit Test Gate (PowerShell 5.1)**:
   - `.\gradlew.bat ktlintCheck; .\gradlew.bat :app:lint; .\gradlew.bat testDebugUnitTest; .\gradlew.bat assembleDebug` -> zero ktlint violations, zero lint errors (including resolved `DefaultLocale` and `ModifierParameter` warnings), 100% unit tests passing, debug APK builds cleanly.
3. **Governance Gate (after closing plan to `docs/plans/archive/2026-12/`)**:
   - `node --test .agents/scripts/*.test.js .agents/scripts/hooks/*.test.js; node scripts/verify-docs.mjs; node scripts/sync-plans-index.mjs --check`

## Test Contract

- **`VieNeuModelManagerTest`**: verifies `init` does not block synchronously on caller thread and dispatches `refreshStatus` via injected `ioDispatcher`/`appScope`, `startDownload()`/`deleteModels()`/`refreshStatusAsync()` all execute on `ioDispatcher` and cancel/suppress `initScanJob` so a fast `Error` state from `startDownload()` is never overwritten to `NotDownloaded`, and `refreshStatusAsync()` serializes safely without clobbering `Downloading`/`Deleting`.
- **`VieNeuTtsBackendTest`**: updates all 4 existing tests (5 `VieNeuTtsBackend` instantiations) to inject `StandardTestDispatcher(testScheduler)` as `ioDispatcher` and calls `advanceUntilIdle()` after `initialize()` in `missing native G2P triggers automatic system fallback with Vietnamese guidance`; adds tests verifying `initialize()` and `speak()` offload `refreshStatusAsync()` and `loadVoice()` onto `ioDispatcher`, `speak()` awaits in-flight `initialize()` before loading voice, and `shutdown()` suppresses stale `initialize()` callbacks (`this.callbacks !== callbacks`).
- **`VieNeuOnnxSynthesizerFlushTest`**: verifies `loadGeneration` stays stable across `ensureLoaded()` (bumped only by `bumpLoadGeneration()`), `unloadIfGenerationMatches()` unloads matching generation, skips mismatched generation after `bumpLoadGeneration()`, `streamEpoch` invalidates stale streams on reload/unload, and `ensureLoaded()` honours coroutine cancellation without leaving `loaded = true`.
- **`SettingsViewModelTest`**: verifies `SettingsViewModel` invokes `vieNeuModelManager.refreshStatusAsync()` instead of synchronous `refreshStatus()` during `init`.
- **`DownloadServiceTest`**: verifies `completionNotificationId(storyId)` is deterministic, always `>= 10_000` (never collides with `3001` or `1001`), handles `Int.MIN_VALUE`-hash inputs safely, and distinguishes distinct `storyId`s; verifies `cancelDownloadInternal(mockContext, mockIntent)` catches `IllegalStateException` without throwing on pure JVM JUnit 5.
- **`WikidichScraperTest`**: verifies `fetchDocumentWithRetry()` and `fetchAjaxFragment()` fail fast after exactly 1 HTTP request on HTTP `403`, `429`, and `503` (zero retry amplification).
- **`DownloadRepositoryTest`**: verifies `handlesInternalRetries = true` caps `fetchChapterWithRetry` to 1 attempt per pass, non-retryable errors (`ParseException`, HTTP `404`, HTTP `403`, Wikidich `403`/`429`/`503`) fail fast in 1 attempt and are excluded from `retryPass`, while preserving all existing retry/backoff/Wikidich tests.
- **`SourceAuthManagerTest`**: verifies `importCookies()` rejects malformed cookie strings containing `\r`, `\n`, control chars, whitespace, non-ASCII chars, or `;` with `SessionVerifyResult.InvalidCookie("Chuỗi cookie chứa ký tự không hợp lệ")` and zero HTTP requests.
- **`BackupRepositoryTest`**: verifies Phase 2a filters orphan `chapters` and `readingProgress` whose `storyId` is missing from both backup and DB; verifies `mergeStoryReplacements` merges non-duplicate existing + backup JSON rules preserving existing order; verifies `chapters/<storyId>/0.txt` (Chapter 0) is accepted while negative/invalid names are rejected.
- **`WebViewContentLoaderTest`**: verifies `isAllowedUrl()` accepts only `https://` URLs on allowed domains/subdomains and blocks `http://`, `file://`, `content://`, `javascript:`, `data:`, and disallowed hosts.
- **`SsTruyenScraperTest`**: verifies `upgradeLegacyHttpUrl()` upgrades `http://sstruyen.net/...` and `http://sstruyen.pics/...` to `https://...` while leaving `http://localhost` and `http://127.0.0.1` untouched.
- **`ExploreViewModelTest`**: verifies page 2+ failure sets `isLoadingMore = false`, `canLoadMore = false`, `loadMoreError != null` while preserving loaded stories and leaving `error == null`, `retryLoadMore()` resets `canLoadMore = true`/`loadMoreError = null` and recovers cleanly (no-op when `loadMoreError == null`), and `pullToRefresh()` failure on non-empty list populates `refreshError` (not full-screen `error`) and clears via `clearRefreshError()`.
- **`SearchViewModelTest`**: verifies page 2+ failure sets `isLoadingMore = false`, `canLoadMore = false`, `loadMoreError != null` while preserving existing results and leaving `error == null`, and `retryLoadMore()` reloads the next page cleanly (no-op when `loadMoreError == null`).
- **`StoryDetailViewModelTest`**: verifies `isLoadingMoreChapters` lifecycle, Snackbar emission (`"Các chương này đã được tải đầy đủ"`) when target chapters are already downloaded, and Snackbar emission (without setting full-screen `error`) when `DownloadService.startDownload()` returns `false`.
- **`DownloadsViewModelTest`**: verifies `isLoading` transitions `true -> false` on initial DB emission, `DownloadSortOption` (`RECENT`, `ALPHA_ASC`, `SIZE_DESC`, `CHAPTERS_DESC`) ordering, and Vietnamese `snackbarMessage` feedback on delete success.
- **`HomeViewModelTest`**: verifies `isLoading` transitions `true -> false`, `refresh()` failure populates `refreshError` (cleared by `clearRefreshError()`), and `restoreToReadingList(progress)` calls `readingProgressRepository.saveReadingProgress(progress)`.
- **`ReadingStatsViewModelTest`**: verifies `loadStats()` catches repository exceptions into Vietnamese `error` state (and rethrows `CancellationException`), and verifies `hasAnyStats` for empty vs non-empty stats.

## Audit History

### Audit Run 1
- **Reviewer**: `@reviewer` (`[REVIEWER_MODEL: Gemini 4 Neon (High)]`)
- **Date**: 2026-12-26
- **Mode**: Primary Architecture Review
- **Plan Gate**: `[CMD] node scripts/verify-plan.mjs docs/plans/active/2026-12-26-phase3-4-backend-hardening-and-ux-polish-implementation-plan.md` -> `CRITIC_REQUIRED yes`, `PLAN_VERIFIED OK`

#### Critic Findings

| # | Disposition | Severity | Target (`file:line`) | Finding Summary |
| :--- | :---: | :---: | :--- | :--- |
| 1 | `DEFECT` | `[MAJOR]` | `app/src/main/java/com/personal/apptruyen/tts/vieneu/VieNeuModelManager.kt:110-160,184,197` & `app/src/test/java/com/personal/apptruyen/tts/vieneu/VieNeuModelManagerTest.kt:166-180` | Async `init` scan can acquire `modelOperationMutex` after an immediate `startDownload()` fails with `Error`, and `refreshStatus()` only skips `Downloading`/`Verifying`/`Deleting` (not `Error`), silently overwriting `Error` with `NotDownloaded` and breaking `VieNeuModelManagerTest:166-180`. Also `startDownload()`/`:184` and `deleteModels()`/`:197` still hardcode `Dispatchers.IO` instead of `ioDispatcher`. |
| 2 | `DEFECT` | `[MAJOR]` | `app/src/main/java/com/personal/apptruyen/tts/vieneu/VieNeuTtsBackend.kt:70-137` & `app/src/test/java/com/personal/apptruyen/tts/vieneu/VieNeuTtsBackendTest.kt:120-137,196-225,277-311,328-352` | Making `initialize()` async with default `ioDispatcher = Dispatchers.IO` breaks all 4 existing `VieNeuTtsBackendTest` tests (test 1 asserts `callbacks.lastErrorFallback` synchronously without advancing `TestScope`, and tests 2–4 hop onto real `Dispatchers.IO` while advancing virtual time). Also `initJob` needs a stale-callback identity check (`if (this.callbacks !== callbacks) return@launch`) after `withContext(ioDispatcher)`. |
| 3 | `DEFECT` | `[MAJOR]` | `app/src/main/java/com/personal/apptruyen/ui/explore/ExploreViewModel.kt:174-224`, `ExploreScreen.kt:52-72`, `ExploreViewModelTest.kt:129-168`, `SearchViewModel.kt:568-634` | Plan omits the `canLoadMore` transition on pagination error vs `retryLoadMore()`. Leaving `canLoadMore = true` on `loadMore()` failure causes infinite `shouldTriggerLoadMore` retry loops and breaks `ExploreViewModelTest:159`; setting `canLoadMore = false` without resetting `canLoadMore = true, loadMoreError = null` inside `retryLoadMore()` makes `retryLoadMore()` a silent no-op. |
| 4 | `DEFECT` | `[MAJOR]` | `app/src/main/java/com/personal/apptruyen/download/DownloadService.kt:126-132`, `app/build.gradle.kts:1-216`, `DownloadServiceTest.kt:1-105` | `app/build.gradle.kts` has no Robolectric or `unitTests.isReturnDefaultValues = true`. Wrapping only `context.startService(intent)` in `try/catch` means calling `DownloadService.cancelDownload(mockContext)` on JVM JUnit 5 throws `RuntimeException` inside `Intent(context, DownloadService::class.java)` before reaching `startService()`. Needs a clean internal testable seam (e.g., `intentFactory` / `cancelDownloadInternal(context, intent)`). |
| 5 | `RISK_DISMISSED` | `—` | `app/src/main/java/com/personal/apptruyen/data/repository/BackupRepository.kt:77,389,405-485`, `StoryDao.kt:71`, `app/build.gradle.kts:183`, `BackupRepositoryTest.kt:99,305-380` | Verified `org.json:json:20260522` is present in `testImplementation`, `StoryDao.getAllStoriesOnce()` exists, `CHAPTER_ENTRY_REGEX` (`\\d+`) already accepts `0`, and building `validStoryIds` from `storyDao.getAllStoriesOnce()` + `data.stories` preserves all existing `BackupRepositoryTest` cases while blocking FK orphans. |
| 6 | `RISK_DISMISSED` | `—` | `app/src/main/java/com/personal/apptruyen/data/remote/BaseScraper.kt:68-107`, `WikidichScraper.kt:813`, `DownloadRepository.kt:135-170`, `DownloadRepositoryTest.kt:70,238-277,350-367,625-680` | Verified `StorySource.handlesInternalRetries = false` default keeps all MockK `StorySource` tests in `DownloadRepositoryTest` (`2_250L`, `62_000L`, `12`-error HTTP `429` abort on `sstruyen`) intact while real `BaseScraper` subclasses override `true` to eliminate 3x3 retry amplification and `WikidichScraper` fails fast on `403`/`429`/`503`. |
| 7 | `RISK_DISMISSED` | `—` | `app/src/main/java/com/personal/apptruyen/tts/vieneu/VieNeuOnnxSynthesizer.kt:238,322-345,455,558,636,700-707`, `TtsService.kt:315-321` | Verified decoupling `loadGeneration` (lifecycle ownership via `bumpLoadGeneration()`) from `streamEpoch` (stream invalidation on `ensureLoaded()`/`unloadLocked()`) resolves the `TtsService.onDestroy()` ONNX leak without breaking rapid service-restart session reuse. |

#### Required Fixes Before Re-Review (`[MAJOR]`)
1. **`VieNeuModelManager` (`Part A #1` + `VieNeuModelManagerTest`)**:
   - Inject and use `ioDispatcher` across ALL coroutine entry points (`init`, `refreshStatusAsync()`, `startDownload()`, and `deleteModels()`).
   - Prevent the async `init` scan from clobbering subsequent operations (e.g., store `initScanJob` and cancel it or gate `init`'s `refreshStatus()` behind an `AtomicBoolean` set synchronously at the start of `startDownload()`, `deleteModels()`, and `refreshStatusAsync()`), so a fast `Error` state from `startDownload()` can never be overwritten to `NotDownloaded`.
2. **`VieNeuTtsBackend` (`Part A #1` + `VieNeuTtsBackendTest`)**:
   - Explicitly add a stale-callback guard (`if (this.callbacks !== callbacks) return@launch`) after `withContext(ioDispatcher)` in `initialize()` so a cancelled/replaced backend cannot deliver stale callbacks.
   - Explicitly specify updating all 4 existing `VieNeuTtsBackend` instantiations in `VieNeuTtsBackendTest` to inject the `TestScope` dispatcher as `ioDispatcher` and call `advanceUntilIdle()` after `initialize()` in `missing native G2P triggers automatic system fallback with Vietnamese guidance`.
3. **`ExploreViewModel` & `SearchViewModel` (`Part B #8 & #9`)**:
   - Specify the exact pagination-error state machine: on page 2+ exception, set `isLoadingMore = false, canLoadMore = false, loadMoreError = <Vietnamese message>` (leaving `error` untouched so loaded stories stay visible and `ExploreViewModelTest:159` passes without infinite `shouldTriggerLoadMore` loops).
   - In `retryLoadMore()`, guard `if (isLoadingMore || loadMoreError == null) return`, reset `canLoadMore = true, loadMoreError = null`, then invoke `loadMore()` / `loadMoreFilterResults()`.
   - Clear `loadMoreError = null` on all page-1 reloads/resets (`loadFirstPage`, `pullToRefresh`, `search`, `browseByGenre`, `browseByFilterOnly`, `clearFilter`, `handleActiveSourceSwitched`).
4. **`DownloadService` (`Part A #2` + `DownloadServiceTest`)**:
   - Add an internal testable seam (e.g., `internal fun cancelDownload(context: Context, intentFactory: (Context) -> Intent = { ... })` or `internal fun cancelDownloadInternal(context: Context, intent: Intent)`) with public `fun cancelDownload(context: Context)` delegating to it, so JVM `DownloadServiceTest` can verify `IllegalStateException` from `context.startService(...)` is caught without failing on unmocked `android.content.Intent.<init>`.

#### Advisory Notes (`[MINOR]` — Non-Blocking)
- `VieNeuOnnxSynthesizer.kt:455,558,636`: explicitly note switching `synthesizeStream()` from `loadGeneration.get()` to `streamEpoch.get()`.
- `TtsService.kt:286-315`: invoke `mainHandler.removeCallbacksAndMessages(null)` again after `activeBackend = null` (or shut down backends before clearing handlers) so no late Android TTS callback queued from binder threads lingers.
- `HomeViewModel.kt:85-95`: `rawRecentlyRead` uses `SharingStarted.WhileSubscribed(5000)`, so ensure `isLoading` transitions `true -> false` predictably in both UI and `HomeViewModelTest` (e.g., observe in `init` or document collector requirement in Test Contract).
- `DownloadsViewModel.kt`: specify exact Vietnamese labels for `DownloadSortOption` (`"Gần đây"`, `"A → Z"`, `"Dung lượng"`, `"Số chương"`) and note `RECENT` preserves Room's `addedTimestamp DESC` order (`Story` domain model at `Story.kt:6-18` has no `addedTimestamp`).

#### S1–S6 Mental Simulation Summary
| Scenario | Status | `[SRC]` Evidence |
| :--- | :---: | :--- |
| **S1** Cold Start, Build & Toolchain | `PASS` | `app/build.gradle.kts:22-29,91,179-183`; `ShimmerEffect.kt:150`; `DownloadsScreen.kt:412-417` (resolves `ModifierParameter` and `DefaultLocale` lint warnings; zero XML/Retrofit/`!!`/`GlobalScope`) |
| **S2** Lifecycle, Process Death & Foreground Services | `FAIL` | `DownloadService.kt:126-132` (missing JVM-testable seam for `cancelDownload`), `TtsService.kt:284-331` (`START_NOT_STICKY` + `onDestroy` teardown verified) |
| **S3** Room 3 Database, Migrations & ZIP Backup/Restore | `PASS` | `BackupRepository.kt:77,389,405-485`, `StoryDao.kt:71`, `TextReplacementHelper.kt:95-134` (FK orphan filter + Chapter 0 + JSON replacement merge safe; no schema bump) |
| **S4** Concurrency, Single-Source State & Cross-Task Flow | `FAIL` | `VieNeuModelManager.kt:110-160,184,197` (`init` vs `startDownload()` `Error` overwrite race + hardcoded `Dispatchers.IO`); `VieNeuTtsBackend.kt:70-137` (`VieNeuTtsBackendTest` async breakage + stale-callback guard); `ExploreViewModel.kt:174-224` & `SearchViewModel.kt:568-634` (`canLoadMore`/`retryLoadMore` contract gap) |
| **S5** Security, Cookies, WebView & Cleartext Boundary | `PASS` | `SourceAuthManager.kt:148-167` (RFC 7230 token validation, zero cookie logging); `WebViewContentLoader.kt:107-141` (`https`-only + `allowFileAccess/allowContentAccess = false`); `SsTruyenScraper.kt:648-655` (legacy HTTPS upgrade) |
| **S6** Offline-First Resilience, DNS/DoH & Source Failures | `PASS` | `BaseScraper.kt:68-107`, `WikidichScraper.kt:813`, `DownloadRepository.kt:135-170` (Wikidich `403`/`429`/`503` fail-fast + elimination of 3x3 retry amplification) |

#### Verdict
`4` `[MAJOR]` findings require plan updates before Independent Critic Pass.

### Audit Run 2
- **Reviewer**: `@reviewer` (`[REVIEWER_MODEL: Gemini 4 Neon (High)]`)
- **Date**: 2026-12-26
- **Mode**: Primary Architecture Re-Review
- **Plan Gate**: `[CMD] node scripts/verify-plan.mjs docs/plans/active/2026-12-26-phase3-4-backend-hardening-and-ux-polish-implementation-plan.md` -> `CRITIC_REQUIRED yes`, `PLAN_VERIFIED OK`
- **Prior Findings Verification**: All `4/4` `[MAJOR]` findings and `4/4` `[MINOR]` notes from Audit Run 1 verified resolved with zero regressions.

#### Critic Findings

| # | Disposition | Severity | Target (`file:line`) | Finding Summary |
| :--- | :---: | :---: | :--- | :--- |
| 1 | `RISK_DISMISSED` | `—` | `app/src/main/java/com/personal/apptruyen/tts/vieneu/VieNeuModelManager.kt:110-160,184,197` & `VieNeuModelManagerTest.kt:166-180` | Resolved Audit Run 1 `[MAJOR]` #1: `ioDispatcher` now governs all 4 entry points (`init`, `refreshStatusAsync`, `startDownload`, `deleteModels`), and `explicitOperationStarted: AtomicBoolean` + `initScanJob?.cancel()` prevent the cold-start `init` scan from overwriting a fast `Error` state with `NotDownloaded`. |
| 2 | `RISK_DISMISSED` | `—` | `app/src/main/java/com/personal/apptruyen/tts/vieneu/VieNeuTtsBackend.kt:70-137` & `VieNeuTtsBackendTest.kt:120-137,196-225,277-311,328-352` | Resolved Audit Run 1 `[MAJOR]` #2: `initialize()` enforces `ensureActive()` plus stale-callback identity checks (`this@VieNeuTtsBackend.callbacks !== callbacks`) on both normal and `catch` paths, and `VieNeuTtsBackendTest` explicitly injects `StandardTestDispatcher(testScheduler)` across all 5 existing instantiations plus `advanceUntilIdle()` for async `initialize()`. |
| 3 | `RISK_DISMISSED` | `—` | `app/src/main/java/com/personal/apptruyen/ui/explore/ExploreViewModel.kt:174-224`, `ExploreScreen.kt:52-72`, `ExploreViewModelTest.kt:129-168`, `SearchViewModel.kt:568-634` | Resolved Audit Run 1 `[MAJOR]` #3: Both ViewModels set `isLoadingMore = false, canLoadMore = false, loadMoreError = <Vietnamese>` (preserving `error = null`, `ExploreViewModelTest:159`, and preventing `shouldTriggerLoadMore` loops), reset `canLoadMore = true, loadMoreError = null` inside guarded `retryLoadMore()`, and clear `loadMoreError` on all page-1 reloads. |
| 4 | `RISK_DISMISSED` | `—` | `app/src/main/java/com/personal/apptruyen/download/DownloadService.kt:126-132`, `app/build.gradle.kts:1-216`, `DownloadServiceTest.kt:1-105` | Resolved Audit Run 1 `[MAJOR]` #4: `internal fun cancelDownloadInternal(context: Context, intent: Intent)` cleanly isolates `context.startService(intent)` inside `try/catch` for pure JVM JUnit 5 testing without hitting unmocked `android.content.Intent.<init>`. |
| 5 | `RISK_DISMISSED` | `—` | `VieNeuOnnxSynthesizer.kt:455,558,636`, `TtsService.kt:286-315`, `HomeViewModel.kt:85-95`, `DownloadsViewModel.kt`, `Story.kt:6-18` | Verified all 4 `[MINOR]` notes addressed cleanly (`streamEpoch` in `synthesizeStream`, second handler clear after `activeBackend = null`, eager `_rawRecentlyRead` init collection for deterministic `HomeViewModel.isLoading`, and Vietnamese `DownloadSortOption` labels preserving Room `addedTimestamp DESC`). |

#### S1–S6 Mental Simulation Summary
| Scenario | Status | `[SRC]` Evidence |
| :--- | :---: | :--- |
| **S1** Cold Start, Build & Toolchain | `PASS` | `app/build.gradle.kts:22-29,91,179-183`; `ShimmerEffect.kt:150`; `DownloadsScreen.kt:412-417` (resolves `ModifierParameter` and `DefaultLocale` lint warnings; zero XML/Retrofit/`!!`/`GlobalScope`) |
| **S2** Lifecycle, Process Death & Foreground Services | `PASS` | `DownloadService.kt:126-132,279,432-497` (`wakeLockLock` + `cancelDownloadInternal` seam + deterministic notification IDs); `TtsService.kt:284-331` (`START_NOT_STICKY` + two-pass handler clear + `stateMachine.onStopRequested()`) |
| **S3** Room 3 Database, Migrations & ZIP Backup/Restore | `PASS` | `BackupRepository.kt:77,389,405-485`, `StoryDao.kt:71`, `TextReplacementHelper.kt:95-134` (FK orphan filter + Chapter 0 + JSON replacement merge safe; no schema bump) |
| **S4** Concurrency, Single-Source State & Cross-Task Flow | `PASS` | `VieNeuModelManager.kt:110-197`, `VieNeuTtsBackend.kt:70-137`, `VieNeuOnnxSynthesizer.kt:322-345,455,558,636,700-707`, `ExploreViewModel.kt:174-224`, `SearchViewModel.kt:568-634`, `HomeViewModel.kt:85-95` (zero mutex/init races, stale-callback guards, clean `streamEpoch` separation, deterministic pagination retry) |
| **S5** Security, Cookies, WebView & Cleartext Boundary | `PASS` | `SourceAuthManager.kt:148-167` (RFC 7230 token validation, zero cookie logging); `WebViewContentLoader.kt:107-141` (`https`-only + `allowFileAccess/allowContentAccess = false`); `SsTruyenScraper.kt:648-655` (legacy HTTPS upgrade) |
| **S6** Offline-First Resilience, DNS/DoH & Source Failures | `PASS` | `BaseScraper.kt:68-107`, `WikidichScraper.kt:813`, `DownloadRepository.kt:135-170` (Wikidich `403`/`429`/`503` fail-fast + elimination of 3x3 retry amplification) |

#### Verdict
`0` `[BLOCKER]`, `0` `[MAJOR]`, `0` `[MINOR]`. Ready for fresh Independent Critic Pass.

[AWAITING_CRITIC]

### Audit Run 3 (Independent Critic Pass)
- **Reviewer**: `@reviewer` (`[REVIEWER_MODEL: Gemini 4 Neon (High)]`)
- **Date**: 2026-12-26
- **Mode**: Fresh Independent Critic Pass
- **Plan Gate**: `[CMD] node scripts/verify-plan.mjs docs/plans/active/2026-12-26-phase3-4-backend-hardening-and-ux-polish-implementation-plan.md` -> `CRITIC_REQUIRED yes`, `PLAN_VERIFIED OK`

CRITIC_VERDICT: AGREE

#### Critic Findings

| # | Disposition | Severity | Target (`file:line`) | Finding Summary |
| :--- | :---: | :---: | :--- | :--- |
| 1 | `RISK_DISMISSED` | `—` | `app/src/main/java/com/personal/apptruyen/tts/TtsService.kt:284-331`, `app/src/main/java/com/personal/apptruyen/tts/TtsPlaybackStateMachine.kt:132-136`, `app/src/main/java/com/personal/apptruyen/tts/vieneu/VieNeuOnnxSynthesizer.kt:235-370,455,558,636,693-707` | Independently verified `stateMachine.onStopRequested()` is synchronous state cleanup with zero callbacks, making pre-cancel invocation + two-pass handler clear safe in `TtsService.onDestroy()`; decoupling `loadGeneration` from `streamEpoch` and incremental `sessPre`/`sessDec`/`sessAc`/`sessCodecStep` assignment closes both mid-load native leaks and `unloadIfGenerationMatches()` mismatches. |
| 2 | `RISK_DISMISSED` | `—` | `app/src/main/java/com/personal/apptruyen/tts/vieneu/VieNeuModelManager.kt:110-197,378`, `app/src/main/java/com/personal/apptruyen/ui/reader/ReaderViewModel.kt:621`, `app/src/main/java/com/personal/apptruyen/ui/settings/SettingsViewModel.kt:119`, `app/src/main/java/com/personal/apptruyen/tts/vieneu/VieNeuTtsBackend.kt:70-163` | Independently verified `ReaderViewModel.kt:621` already runs `vieNeuModelManager.refreshStatus()` on `workDispatcher` and `runDownloadLocked()` already holds `modelOperationMutex`; retaining `refreshStatus()` while adding `refreshStatusAsync()` offloads `SettingsViewModel` and `VieNeuTtsBackend` cleanly, and `explicitOperationStarted` + `initScanJob?.cancel()` prevents cold-start overwrite of fast `Error` states. |
| 3 | `RISK_DISMISSED` | `—` | `app/src/main/java/com/personal/apptruyen/download/DownloadService.kt:126-132,212-345,432-497`, `app/src/test/java/com/personal/apptruyen/download/DownloadServiceTest.kt:1-105` | Independently verified `synchronized(wakeLockLock)` + `@Volatile activeDownloadToken` closes the Main/IO WakeLock re-acquire race on cancel/restart, `completionNotificationId(storyId)` (`10_000..1_009_999`) avoids `NOTIFICATION_ID` (`3001`), `TtsService` (`1001`), and `Int.MIN_VALUE`, and `cancelDownloadInternal(context, intent)` safely catches API 31+ `BackgroundServiceStartNotAllowedException` with pure-JVM testability. |
| 4 | `RISK_DISMISSED` | `—` | `app/src/main/java/com/personal/apptruyen/data/remote/StorySource.kt:12-16`, `app/src/main/java/com/personal/apptruyen/data/remote/BaseScraper.kt:68-107`, `app/src/main/java/com/personal/apptruyen/data/remote/WikidichScraper.kt:813`, `app/src/main/java/com/personal/apptruyen/data/repository/DownloadRepository.kt:135-170,236-340`, `app/src/test/java/com/personal/apptruyen/data/repository/DownloadRepositoryTest.kt:210-460,625-680` | Independently verified via `git grep` that `BaseScraper.isRetryableScraperException` has zero external test callers (safe `protected open` conversion); `StorySource.handlesInternalRetries = false` preserves all existing MockK `DownloadRepositoryTest` timings (`2_250L`, `62_000L`, `12`-error `429` abort) while eliminating 3x3 retry amplification for `BaseScraper` subclasses and enforcing Wikidich `403`/`429`/`503` fail-fast. |
| 5 | `RISK_DISMISSED` | `—` | `app/src/main/java/com/personal/apptruyen/data/repository/BackupRepository.kt:389,405-555`, `app/src/test/java/com/personal/apptruyen/data/repository/BackupRepositoryTest.kt:99`, `app/src/main/java/com/personal/apptruyen/util/TextReplacementHelper.kt:95-134` | Independently verified `BackupRepositoryTest.kt:99` already stubs `storyDao.getAllStoriesOnce()` in `@BeforeEach`, so `validStoryIds` FK orphan filtering across `data.chapters`, `data.readingProgress`, and Phase 2b ZIP entries passes all existing tests; Chapter 0 (`chapterNum < 0`) and `TextReplacementHelper` JSON rule merge are safe with no schema bump. |
| 6 | `RISK_DISMISSED` | `—` | `app/src/main/java/com/personal/apptruyen/data/remote/auth/SourceAuthManager.kt:148-167`, `app/src/main/java/com/personal/apptruyen/data/remote/WebViewContentLoader.kt:46-141`, `app/src/main/java/com/personal/apptruyen/ui/auth/SourceLoginScreen.kt:231`, `app/src/main/java/com/personal/apptruyen/data/remote/SsTruyenScraper.kt:648-655` | Independently verified `isValidHeaderCookieToken` blocks RFC 7230/OkHttp illegal header characters and `;` injection without logging cookies; adding `WebViewContentLoader.isAllowedUrl()` (`https` + `isAllowedDomain`) while preserving `isAllowedDomain()` keeps `SourceLoginScreen.kt:231` intact; `upgradeLegacyHttpUrl()` preserves localhost/`127.0.0.1` for `MockWebServer` tests. |
| 7 | `RISK_DISMISSED` | `—` | `app/src/main/java/com/personal/apptruyen/ui/components/ShimmerEffect.kt:150`, `app/src/main/java/com/personal/apptruyen/ui/explore/ExploreScreen.kt:243`, `app/src/main/java/com/personal/apptruyen/ui/detail/StoryDetailViewModel.kt:445-485`, `app/src/test/java/com/personal/apptruyen/ui/detail/StoryDetailViewModelTest.kt:238-241`, `app/src/main/java/com/personal/apptruyen/data/repository/IReadingProgressRepository.kt:15` | Independently verified `ExploreScreen.kt:243` is the sole `ShimmerStoryGrid` caller and uses named arguments (safe parameter reorder for `ModifierParameter` lint); `StoryDetailViewModelTest` has no assertion requiring full-screen `error` when `startDownload() == false`; `IReadingProgressRepository.saveReadingProgress` exists for Home Undo; all new UI copy is 100% Vietnamese. |

#### Advisory Notes (`[MINOR]` — Non-Blocking)
- `VieNeuTtsBackend.kt:136-163`: inside `speak()` after `initJob?.join()`, mirror `initialize()` by checking `if (this@VieNeuTtsBackend.callbacks !== currentCallbacks) return@launch` before invoking `currentCallbacks.onError(...)` on both the readiness guard and `catch (e: Throwable)` paths.
- `SettingsScreen.kt:47-60,832`: add `val coroutineScope = rememberCoroutineScope()` alongside `snackbarHostState` when wiring `"Đã sao chép nhật ký lỗi"` Snackbar feedback on crash-log copy.

#### S1–S6 Mental Simulation Summary
| Scenario | Status | `[SRC]` Evidence |
| :--- | :---: | :--- |
| **S1** Cold Start, Build & Toolchain | `PASS` | `ShimmerEffect.kt:150` + `ExploreScreen.kt:243` (named-arg safe `ModifierParameter` fix); `DownloadsScreen.kt:412-417` (`Locale.US` `DefaultLocale` fix); zero XML/Retrofit/`!!`/`GlobalScope` |
| **S2** Lifecycle, Process Death & Foreground Services | `PASS` | `DownloadService.kt:126-132,212-345,432-497` (`wakeLockLock`, deterministic notification IDs, `cancelDownloadInternal` API 31+ guard); `TtsService.kt:284-331` + `TtsPlaybackStateMachine.kt:132-136` (`START_NOT_STICKY` + safe teardown) |
| **S3** Room 3 Database, Migrations & ZIP Backup/Restore | `PASS` | `BackupRepository.kt:389,405-555`, `BackupRepositoryTest.kt:99`, `TextReplacementHelper.kt:95-134` (FK orphan filter + Chapter 0 + JSON replacement merge; zero schema bump) |
| **S4** Concurrency, Single-Source State & Cross-Task Flow | `PASS` | `VieNeuModelManager.kt:110-197`, `ReaderViewModel.kt:621`, `VieNeuTtsBackend.kt:70-163`, `VieNeuOnnxSynthesizer.kt:235-370,455,558,636`, `ExploreViewModel.kt:174-224`, `SearchViewModel.kt:568-634`, `HomeViewModel.kt:66-150`, `StoryDetailViewModel.kt:330-485` |
| **S5** Security, Cookies, WebView & Cleartext Boundary | `PASS` | `SourceAuthManager.kt:148-167`, `WebViewContentLoader.kt:46-141`, `SourceLoginScreen.kt:231`, `SsTruyenScraper.kt:648-655` |
| **S6** Offline-First Resilience, DNS/DoH & Source Failures | `PASS` | `StorySource.kt:12-16`, `BaseScraper.kt:68-107`, `WikidichScraper.kt:813`, `DownloadRepository.kt:135-170,236-340`, `DownloadRepositoryTest.kt:210-460,625-680` |

#### Verdict
`0` `[BLOCKER]`, `0` `[MAJOR]`, `2` `[MINOR]` (non-blocking implementation reminders). Independent Critic agrees — plan is approved for execution.

[PLAN_APPROVED]
