# Kiến trúc & Cấu trúc dự án

> **Cập nhật lần cuối:** 2026-12-13

## Tổng quan kiến trúc

```
┌─────────────────────────────────────────────────┐
│                   UI Layer                       │
│  (Jetpack Compose Screens + ViewModels)          │
│  HomeScreen, SearchScreen, StoryDetailScreen,    │
│  ReaderScreen (+ ReaderPokemonSupport Dialog),   │
│  DownloadsScreen, SettingsScreen,                │
│  SourceLoginScreen (WebView Auth + Paste Cookie) │
│  SettingsViewModel (DataStore persistence)        │
├─────────────────────────────────────────────────┤
│                Repository Layer                   │
│  IStoryRepository → StoryRepository (core)          │
│  ISourceAuthRepository → SourceAuthRepository     │
│  IDownloadRepository → DownloadRepository            │
│  ITextReplacementRepository → TextReplacementRepo    │
│  IReadingProgressRepository → ReadingProgressRepo    │
│  IPokemonRepository → PokemonRepository              │
├──────────────────────┬──────────────────────────┤
│    Remote Layer      │      Local Layer          │
│  StorySource (IF)    │   Room 3.0 Database v9    │
│  ├─ SsTruyenScraper  │   (Story/Chapter/         │
│  ├─ WikidichScraper  │    ReadingProgress/Stats  │
│  ├─ ResilientDohDns  │    + BundledSQLiteDriver) │
│  ├─ auth/ & cookie/  │   Assets:                 │
│  (OkHttp + Jsoup)    │   └─ pokemon_pokedex.json │
├──────────────────────┴──────────────────────────┤
│              Cross-cutting Concerns               │
│   Hilt DI │ TtsService (Media3) │ DownloadService │
│   Compose Navigation │ ScraperModule              │
└─────────────────────────────────────────────────┘
```

## Cấu trúc thư mục

```
app/src/main/
├── assets/
│   └── pokemon_pokedex.json     # Từ điển 1.025 loài Pokémon (1.309 hình thái, tên Việt/Hán-Việt/Anh/Trung/Nhật + đồng nhân)
├── jniLibs/arm64-v8a/
│   └── libsea_g2p_rs.so         # Thư viện native C ABI sea-g2p v0.11.0 (16 KB aligned, biên dịch qua GitHub Actions, gọi qua JNA)
└── java/com/personal/apptruyen/
├── di/                          # Hilt DI modules
│   ├── AppModule.kt             # Provides Room 3 DB (BundledSQLiteDriver), DatabaseTransactionRunner, DAOs, CoroutineScope, CookieStore, OkHttpClient (ResilientDohDns)
│   ├── CoilModule.kt            # Provides @Singleton ImageLoader (OkHttpNetworkFetcherFactory + buildImageOkHttpClient, MemoryCache 25%, DiskCache 50MB)
│   ├── RepositoryModule.kt      # @Binds IStoryRepository, ISourceAuthRepository, IPokemonRepository
│   ├── ScraperModule.kt         # @Binds @IntoSet: SsTruyen (sstruyen.pics) + Wikidich → Set<StorySource>
│   ├── TtsModule.kt             # @Binds ISystemTtsInspector, ISeaG2pPhonemizer, IVieNeuSynthesizer, IVieNeuModelManager, ISynthesisPerformanceHint
│   └── ApplicationScope.kt     # @Qualifier cho app-scoped CoroutineScope
├── data/
│   ├── model/                   # Domain models (không phụ thuộc Room)
│   │   ├── Story.kt
│   │   ├── Chapter.kt
│   │   ├── ChapterContentResult.kt  # Content + title trả từ scraper
│   │   ├── Genre.kt             # Thể loại truyện (name + slug + categoryId)
│   │   ├── BackupData.kt        # Serializable models cho backup/restore ZIP
│   │   ├── ReadingProgress.kt
│   │   ├── SourceAuth.kt        # SourceAuthConfig, SessionVerifyResult
│   │   └── PokemonModels.kt     # PokemonCatalog, PokemonEntry, PokemonForm, PokemonMatchRange, PokemonSelection
│   ├── local/                   # Room 3.0 database layer (androidx.room3)
│   │   ├── entity/              # Room entities (DB tables)
│   │   │   ├── StoryEntity.kt
│   │   │   ├── ChapterEntity.kt
│   │   │   ├── ReadingProgressEntity.kt
│   │   │   ├── ReadingStatsEntity.kt  # Thống kê đọc theo ngày
│   │   │   ├── SearchHistoryEntity.kt # Lịch sử tìm kiếm
│   │   │   └── DownloadStats.kt       # Data class kết quả thống kê tải
│   │   ├── StoryDao.kt                # Story CRUD + updateTotalChaptersIfGreater (đồng bộ đơn điệu tổng số chương)
│   │   ├── ChapterDao.kt              # Chiếu nhẹ (NULL AS content) cho truy vấn danh sách, phân trang cho backup
│   │   ├── ReadingProgressDao.kt
│   │   ├── ReadingStatsDao.kt         # DAO thống kê đọc
│   │   ├── SearchHistoryDao.kt        # DAO lịch sử tìm kiếm
│   │   ├── DatabaseTransactionRunner.kt # Seam thực thi withWriteTransaction nguyên tử
│   │   ├── SettingsDataStore.kt    # DataStore singleton (shared, SourceIds, getIntSafe, healCorruptedIntPreferences)
│   │   └── AppDatabase.kt          # Room 3 DB v9 + SQLiteConnection migrations
│   ├── remote/                  # Web scraping (multi-source) & auth
│   │   ├── StorySource.kt       # Interface chung cho mọi nguồn scrape
│   │   ├── BaseScraper.kt       # Abstract base — shared HTTP, cache TTL 10m (CACHE_TTL_MS), selective retry, HTTPS cover upgrade
│   │   ├── SsTruyenScraper.kt    # Scrape sstruyen.pics (extends BaseScraper)
│   │   ├── WikidichScraper.kt    # Scrape wikicv.org (fuzzySign + AJAX pagination + ajaxFragmentCache + fetchTotalChaptersFromBookIndex + extractCoverUrl)
│   │   ├── CoilImageInterceptor.kt # CoilImageInterceptor (BLOCKED_IMAGE_HOSTS chặn tangthuvien.org/.vn + DESKTOP_UA + Referer + retry 502/503/504/timeout + CoilNet probe), ReadOnlyWikidichCookieJar, buildImageOkHttpClient
│   │   ├── ResilientDohDns.kt    # DNS-over-HTTPS (Cloudflare 1.1.1.1/1.0.0.1 + Google 8.8.8.8 + System DNS fallback) vượt chặn DNS WiFi công ty
│   │   ├── ScraperException.kt  # Sealed error hierarchy (7 subtypes, LoginRequiredException, 100% thông báo tiếng Việt)
│   │   ├── ScraperCircuitBreaker.kt # Circuit breaker pattern (CLOSED/OPEN/HALF_OPEN)
│   │   ├── WebViewContentLoader.kt # Headless WebView fallback + strict isAllowedDomain + mainHandler cleanup
│   │   ├── auth/
│   │   │   └── SourceAuthManager.kt # Quản lý session cookie, verify, probe NO_COOKIES
│   │   └── cookie/
│   │       ├── CookieStore.kt       # Interface quản lý cookie
│   │       ├── AndroidCookieStore.kt # CookieManager wrapper an toàn (injectable provider + removeCookies host/wildcard)
│   │       └── WebViewCookieHandler.kt # Cookie sync & validation
│   └── repository/
│       ├── IStoryRepository.kt      # Interface — story/chapter core
│       ├── StoryRepository.kt       # Core: search, browse, detail, chapters, refresh (atomic merge, resolveSafeTotalChapters 3-way, upgradeToHttps)
│       ├── ISourceAuthRepository.kt # Interface — xác thực nguồn truyện
│       ├── SourceAuthRepository.kt  # Triển khai quản lý auth session, cookie
│       ├── IDownloadRepository.kt   # Interface — download ops
│       ├── DownloadRepository.kt    # Download: save, delete (atomic via DatabaseTransactionRunner), stats
│       ├── ITextReplacementRepository.kt  # Interface — text replacement
│       ├── TextReplacementRepository.kt   # Per-story + global text replacement
│       ├── IReadingProgressRepository.kt  # Interface — reading progress
│       ├── ReadingProgressRepository.kt   # Reading position, history
│       ├── IPokemonRepository.kt          # Interface — tra cứu tên Pokémon trong đoạn văn
│       ├── PokemonRepository.kt           # Lazy-load pokemon_pokedex.json + Mutex + Trie matcher trên Dispatchers.Default
│       ├── DownloadProgress.kt      # (top-level data class in StoryRepository.kt, processed = current + errors)
│       ├── ReadingStatsRepository.kt # Reading time, chapters read, streak (associateBy date + isActiveDay)
│       ├── SearchHistoryRepository.kt # Recent searches CRUD
│       └── BackupRepository.kt    # Backup/restore: streaming ZIP export & 2-phase import via SAF + Zip Bomb guard + withWriteTransaction
├── util/
│   ├── TextReplacementHelper.kt # Thay chữ: DOTS_TO_REMOVE + TextReplacementItem (caseSensitive) + custom JSON
│   ├── TextFormatHelper.kt      # Tự động format chương truyện (dấu câu, ngắt đoạn)
│   ├── TtsAuthorNotePatterns.kt # Regex, chuẩn hóa Unicode/cluster (ZWSP/fullwidth/NFD) và nhận diện lời tác giả + chữ ký nhúng/dịch
│   ├── TtsAuthorNoteSkipHelper.kt # Lọc bỏ lời tác giả cuối chương (MAX_TAIL=15, ghép dòng/inline) & chữ ký nguồn (skippedInlineIndices) cho TTS
│   ├── PokemonLookupHelper.kt   # Trie Longest-Match-First nhận diện tên Pokémon + từ điển Hán-Việt/đồng nhân
│   └── CrashHandler.kt         # UncaughtExceptionHandler (catch Throwable + finally defaultHandler) → local crash log files
├── tts/
│   ├── TtsEngineModels.kt       # TtsEngineMode, SystemTtsEngineInfo, TtsVoiceOption, ISystemTtsInspector, TtsEngineBackend/Callbacks
│   ├── SystemTtsEngineCatalog.kt # Liệt kê bộ máy TTS hệ thống (API 33+ ResolveInfoFlags) & dò giọng tiếng Việt offline (AtomicReference timeout cleanup)
│   ├── SystemTtsBackend.kt      # Backend Android TextToSpeech hỗ trợ chọn enginePackage, initGeneration guard, fallback mặc định thiết bị & TtsTextPreprocessor
│   ├── TtsManager.kt            # Service proxy (on-demand startService + mode-tagged pendingVoice + pendingSkippedParagraphIndices + 4-arg atomic updateContentPreservingState)
│   ├── TtsService.kt            # Media3 MediaSessionService + skippedParagraphIndices + 4-arg atomic update + conditional syncSilentPlayerState + unified isScreenCurrentlyOff
│   ├── TtsPlayer.kt             # Media3 SimpleBasePlayer (10 commands + timeline MediaItem + PLAYBACK_TYPE_REMOTE pocket volume routing)
│   ├── TtsPocketModePolicy.kt   # Pure Kotlin policy xác định isSessionActive, shouldEnablePocketMode, resolveDoublePressDownAction & shouldRunSilentPlayer
│   ├── TtsVolumeDoublePressController.kt # State machine nhấn đúp phím âm lượng khi tắt màn hình (debounce 450ms, holdGuard 80ms, chống giữ phím)
│   ├── TtsHapticFeedbackHelper.kt # Rung phản hồi xúc giác nhẹ (EFFECT_CLICK) khi nhận diện nhấn đúp phím âm lượng
│   ├── TtsPlaybackStateMachine.kt # State machine thuần Kotlin (auto-advance 10s, PausedDuringAutoAdvance, findNext/PrevSpeakableIndex)
│   ├── TtsTextPreprocessor.kt   # Xử lý text trước khi gửi System TTS (VieNeu giữ dấu ngoặc kép cho VieNeuTextChunker)
│   └── vieneu/                  # Engine AI VieNeu-TTS v3 Turbo INT8 100% offline (ONNX Runtime 1.32.0 + JNA 5.19.1)
│       ├── VieNeuModels.kt      # Inventory 8 tệp nhị phân SHA-256 (272.85 MB), VieNeuModelDownloadState, manifest 25 giọng, stripEncoderPadFrame (455)
│       ├── VieNeuModelManager.kt # Tải on-demand trên @ApplicationScope (CookieJar.NO_COOKIES + ResilientDohDns), xác thực SHA-256, modelOperationMutex + Deleting guard
│       ├── SeaG2pLibrary.kt     # JNA C ABI binding (8 hàm sea_g2p_*, UTF-8, UnsatisfiedLinkError safe)
│       ├── SeaG2pPhonemizer.kt  # Wrapper an toàn luồng (Mutex, ABI v1, borrowed last_error, free owned Pointer trong finally)
│       ├── VieNeuTextChunker.kt # Chia câu/chunk giữ hội thoại tiếng Việt, đếm âm tiết, giới hạn frame & tính khoảng nghỉ
│       ├── VieNeuBpeTokenizer.kt # ByteLevel BPE tokenizer thuần Kotlin (NFC, special tokens, GPT-2 regex, pair-array & string merges)
│       ├── NpyNpzLoader.kt      # Đọc streaming 32 KB .npy/.npz (<f2 float16, <f4, <f8) tránh tràn bộ nhớ Dalvik
│       ├── VieNeuSampler.kt     # RepetitionHistory (window 64, countsFor), speaker anchor LayerNorm, embedRows/embedRowInto, 4-acc matVecTranspose, SamplerScratch + sampleWithCounts
│       ├── MossStreamingCodec.kt # Giải mã MOSS 48 kHz streaming dùng 54 direct ByteBuffer + tái dùng codesBuf/lengthsBuf (không gọi tensor.value)
│       ├── VieNeuPerformanceHint.kt # ADPF PerformanceHintManager (API 31+ / setThreads API 34+), OrtWorkerTidDiscovery & createDedicatedAudioDispatcher
│       ├── VieNeuOnnxSynthesizer.kt # Phiên ONNX INT8 trên VieNeuSynthWorker (THREAD_PRIORITY_AUDIO, bounded spin allow_spinning=1/500us, ADPF CPU-only tracking, sessAc <=2 luồng)
│       ├── SonicPcmTimeStretcher.kt # Bộ nén mềm soft-knee -1 dBFS, raised-cosine fade-in/out 4 ms chống nổ DC & Media3 SonicAudioProcessor nội bộ
│       ├── AudioTrackStreamPlayer.kt # Streaming AudioTrack 48 kHz PCM_16BIT gốc 1.0x (3.0s) trên VieNeuAudioWriter (URGENT_AUDIO), preRollQueue bật/tắt màn hình & phục hồi underrun không flush()
│       └── VieNeuTtsBackend.kt  # TtsEngineBackend truyền live speed/lead & isScreenOffProvider, điều tiết động 4.5s (bật màn) / 7.0s (tắt màn), awaitDrain trước onDone & log telemetry (adpf/rebuffers)
├── download/
│   └── DownloadService.kt       # Foreground Service cho tải truyện (dataSync, ID=3001, song song TTS)
├── ui/
│   ├── navigation/
│   │   ├── AppNavigation.kt     # NavHost + Bottom Nav (animated, SourceLogin route, consumeWindowInsets)
│   │   └── NavigationUtils.kt   # Mã hóa/giải mã URL & route params an toàn (Base64 URL-safe + sentinel "_" + tiền tố "b64_")
│   ├── components/              # Shared UI components
│   │   ├── LazyScrollHelpers.kt # shouldTriggerLoadMore (chặn Frame-0), BoundedAnimatedKeyStore (saveable LRU 120) & FadeInListItem (graphicsLayer alpha)
│   │   ├── ShimmerEffect.kt     # Skeleton loading animations (MaterialTheme.colorScheme)
│   │   ├── AnimatedEmptyState.kt # Animated empty state
│   │   ├── StoryCardPremium.kt  # Premium list & grid cards (badges WD, TTV, SST, TC, TF)
│   │   └── TextReplacementDictionaryDialog.kt # Shared UI quản lý Từ điển thay chữ (SummarySection, DictionaryDialog bảng 4 cột + tìm kiếm, EditDialog "Thông tin" có preview)
│   ├── auth/                    # Đăng nhập nguồn truyện
│   │   ├── SourceLoginScreen.kt # WebView login flow + strict host/scheme navigation guard
│   │   ├── SourceLoginViewModel.kt # StateFlow + verify session
│   │   └── PasteCookieDialog.kt # Fallback dán cookie express.sid
│   ├── home/                    # Trang chủ (hoisted LazyListState, FadeInListItem, dynamic 7-day chart, hasReadingHistory)
│   ├── explore/                 # Khám Phá (Adaptive grid minSize=150.dp, FadeInListItem, shouldTriggerLoadMore, login banner)
│   │   ├── ExploreViewModel.kt  # Infinity scroll, pull-refresh, loginRequiredSources
│   │   └── ExploreScreen.kt
│   ├── search/                  # Tìm kiếm + bộ lọc (FadeInListItem, shouldTriggerLoadMore, initializeQueryIfNeeded, imePadding)
│   │   ├── SearchViewModel.kt   # loginRequiredSources StateFlow, browseByFilterOnly, idempotent initializeQueryIfNeeded
│   │   └── SearchScreen.kt
│   ├── detail/                  # Chi tiết truyện (hero header)
│   │   ├── StoryDetailScreen.kt # HeroSection, ActionButtonsSection, DownloadProgressCard, DownloadRangeDialog, đảo chiều & tìm nhanh chương
│   │   ├── StoryDetailViewModel.kt # StateFlow (DetailState + downloadedChapterCount + downloadedSummaryText)
│   │   ├── DownloadedChaptersStatusBanner.kt # Thẻ trạng thái số chương đã tải dưới nút tải truyện
│   │   └── DownloadNotificationHelper.kt # Tách notification logic ra khỏi VM
│   ├── reader/                  # Đọc chương + TTS controls
│   │   ├── ReaderScreen.kt      # Main reader composable (uses ReaderIntent MVI, LocalActivity)
│   │   ├── ReaderViewModel.kt   # MVI: ReaderIntent → onIntent() → state
│   │   ├── ReaderPokemonSupport.kt # ReaderParagraphItem (AnnotatedString + drawBehind gạch chân nét đứt) & PokemonLookupDialog
│   │   ├── TtsControlBar.kt     # TTS playback controls + speed/pitch
│   │   ├── ReaderSettingsPanel.kt # Font, theme, brightness, thay chữ, từ điển Pokémon, tự cuộn, bỏ qua lời tác giả TTS
│   │   ├── TtsAuthorNoteSkipSection.kt # Công tắc tổng + badge số đoạn đã cắt + cấu hình cắt đuôi chương TTS riêng cho từng truyện
│   │   ├── ChapterNavigation.kt # NextChapter + PrevChapter sections
│   │   └── ChapterListPanel.kt  # Slide-in chapter list panel (safeDrawingPadding + search filter)
│   ├── downloads/               # Quản lý tải (hoisted LazyListState, FadeInListItem, stats card + errorMessage Snackbar)
│   ├── settings/                # Cài đặt (grouped cards, tài khoản nguồn truyện, chọn bộ máy TTS hệ thống & VieNeu AI offline)
│   │   ├── SettingsModels.kt    # ReaderThemeOption, AppThemeMode, BackupState, SettingsState (ImmutableList), buildSettingsState
│   │   ├── TtsSettingsSection.kt # UI chọn chế độ TTS, System Engine Picker, Quản lý tải/xóa mô hình VieNeu, giọng đọc & giới hạn luồng CPU (2/4/6)
│   │   ├── VieNeuBatteryOptimizationCard.kt # Thẻ kiểm tra trạng thái tối ưu pin & nút mở nhanh cài đặt Pin Không hạn chế (LifecycleEventEffect ON_RESUME)
│   │   ├── SettingsScreen.kt
│   │   └── SettingsViewModel.kt # DataStore persistence, reactive getAuthState, intersect(ALL_SOURCES)
│   ├── splash/                  # Splash screen (loading, delay 800ms)
│   │   └── SplashScreen.kt      # Animated splash → navigate Home
│   ├── stats/                   # Thống kê đọc
│   │   ├── ReadingStatsViewModel.kt # Weekly data + streak + today
│   │   └── ReadingStatsScreen.kt    # Bar chart + stat cards ("Chuỗi ngày")
│   └── theme/                   # Material 3 theme + Google Fonts
│       ├── Color.kt             # Color tokens
│       ├── Theme.kt             # AppTruyenTheme composable
│       ├── ThemeViewModel.kt    # Dark mode toggle
│       ├── Type.kt              # Typography (NotoSerif + BeVietnamPro)
│       ├── ReaderThemeColors.kt # Centralized reader theme colors (3 themes)
│       └── PokemonTypeColors.kt # Token màu huy hiệu 18 hệ Pokémon & màu highlight theo 3 theme đọc truyện
├── AppTruyenApplication.kt      # Hilt Application
└── MainActivity.kt              # Single Activity + installSplashScreen()
```

### Governance & tài liệu (ngoài source)

```
.agents/                         # Hệ thống đa tác tử Gemini-Native MAS (chuẩn TaktWake) — xem .agents/README.md
├── rules/                       # 00-core, 01-workflow (always_on <= 6K), 02-scraping (model_decision)
├── agents/                      # planner/, reviewer/ (+ allowlist, evidence-bar, mental-simulation), qa/ (model: inherit)
├── scripts/                     # Modular Code Freeze Guard: code-freeze-guard.js, guard-paths.js, command-policy.js, plan-scope.js + 5 bộ node:test
├── hooks.json                   # PreToolUse (read/write/edit/run_command) → ../scripts/code-freeze-guard.mjs
└── skills/                      # README.md + 4 skills nội bộ (apptruyen-audit/debug/investigate/simplify) + 19 Android skills chính thức
scripts/
├── code-freeze-guard.mjs        # ESM proxy gốc cho PreToolUse hook
├── verify-plan.mjs              # Xác minh cấu trúc 10 H2 + CRITIC_REQUIRED yes/no
└── verify-docs.mjs              # Kiểm tra ngân sách ký tự rules/agents, globs chuỗi và link POSIX khớp chữ hoa/thường
docs/
├── plans/                       # Implementation plans (10 H2 + Audit History), README = index + template
├── specs/                       # Spec/thiết kế
├── lessons-learned.md           # Bài học sau mỗi bug fix
└── architecture.md, progress.md, changelog.md, scraping.md, contributing.md, ...
```

## Database Schema

### stories

| Column | Type | Mô tả |
|---|---|---|
| id (PK) | TEXT | `${sourceId}_$slug` (hoặc slug.numericId / slug trần cho dữ liệu cũ) |
| slug | TEXT | URL slug |
| title | TEXT | Tên truyện |
| author | TEXT | Tác giả |
| genres | TEXT | Thể loại (comma-separated) |
| description | TEXT | Mô tả |
| url | TEXT | Full URL |
| totalChapters | INT | Tổng số chương |
| coverImageUrl | TEXT | URL ảnh bìa |
| isInLibrary | BOOL | Đã thêm vào thư viện (**indexed**) |
| addedTimestamp | LONG | Thời gian thêm (0 = chưa add, set bởi addToLibrary()) |
| sourceId | TEXT | Nguồn truyện hoạt động: "sstruyen", "wikidich" (tương thích dữ liệu offline cũ từ "tangthuvien", "truyencom", "truyenfull", "metruyenchu") |
| status | TEXT | Trạng thái: "Hoàn thành", "Đang ra", etc. |
| storyReplacementsEnabled | BOOL | Bật/tắt thay chữ riêng cho truyện (default: false) |
| storyCustomReplacements | TEXT | Danh sách thay chữ riêng, JSON format giống global (default: "") |

### chapters

| Column | Type | Mô tả |
|---|---|---|
| storyId (PK) | TEXT | FK → stories.id |
| chapterNumber (PK) | INT | Số chương |
| title | TEXT | Tên chương |
| url | TEXT | Full URL |
| content | TEXT? | Nội dung (null = chưa tải) |
| isDownloaded | BOOL | Đã tải offline |
| downloadedTimestamp | LONG? | Thời gian tải |

### reading_progress

| Column | Type | Mô tả |
|---|---|---|
| storyId (PK) | TEXT | FK → stories.id |
| lastChapterNumber | INT | Chương đọc cuối |
| scrollPosition | INT | Vị trí scroll |
| lastReadTimestamp | LONG | Thời gian đọc (indexed) |

### reading_stats

| Column | Type | Mô tả |
|---|---|---|
| date (PK) | TEXT | Ngày "yyyy-MM-dd" |
| totalReadingTimeMs | LONG | Tổng ms đọc trong ngày |
| chaptersRead | INT | Số chương đọc |
| storiesRead | INT | Số truyện khác nhau |

## Luồng dữ liệu

1. **Tìm kiếm & Quản lý đơn nguồn (`activeSource`)**: User → SearchVM / ExploreVM / SettingsVM ↔ `SettingsDataStore` (`ENABLED_SOURCES` chuẩn hóa đơn nguồn qua `SourceIds.resolveSingleSource`, mặc định `"sstruyen"`) → `Repository.searchStories(query, page, genre, completedOnly, maleOnly)` → gọi duy nhất nguồn đang chọn (nếu `activeSource == "wikidich"` thì truyền đủ 5 tham số vào `/tim-kiem?q={encoded}&qs=1[&genre={id}][&gender=5794f03dd7ced228f4419196][&status=5794f03dd7ced228f4419191][&start={offset}]` kèm hậu kiểm `filterStories`; nếu SST thì gọi `search(query, page)`) → `List<Story>`
1b. **Lọc theo thể loại & Đối tượng độc giả (`maleOnly`)**: User → ExploreVM / SearchVM → `Repository.getStoriesByGenre(slug, page, minChapters, completedOnly, maleOnly)` / `getCompletedStories(page, maleOnly)` → gọi duy nhất nguồn đang chọn (`activeSources()` = 1 nguồn; bộ lọc `maleOnly` / `"Truyện nam"` chỉ hiển thị trên UI và chỉ có hiệu lực khi `activeSource == "wikidich"`, còn SST ẩn chip `"Truyện nam"` và bỏ qua `!maleOnly` trong `hasAnyNonDefaultFilter`; WD giữ nguyên `/tim-kiem?qs=2&{filter}[&gender=5794f03dd7ced228f4419196][&status=5794f03dd7ced228f4419191]&so=4&vo=1` với 19 thể loại nhóm `Loại hình` hoặc nhánh nhanh `/bang-xep-hang?so=5` khi `!maleOnly`) → `List<Story>`
2. **Chi tiết**: User → DetailVM → Repository → Room cache → miss → sourceFor(url) → Web + Cache Room
3. **Đọc online**: ReaderVM → Repository → check Room cache → miss → sourceFor(url) → Web
4. **Đọc offline**: ReaderVM → Repository → check Room cache → hit → return cached content
5. **Chi tiết offline**: DetailVM → Repository → Room cache hit (offline-first, web fallback)
6. **Tải**: DetailVM (sắp xếp `sortedBy { it.chapterNumber }` trước khi gửi) → DownloadService (ForegroundService) → `DownloadRepository.downloadChapters()` → chia lô 4 chương (`DOWNLOAD_BATCH_SIZE = 4`, hoặc 1 chương với Wikidich) → tải song song mỗi lô (`fetchChapterWithRetry` tối đa `MAX_RETRY_ATTEMPTS = 3` kèm exponential backoff `1000ms`/`2000ms`) → sắp xếp theo `chapterNumber` tăng dần (`sortedBy`) → tuần tự lưu Room DB qua `persistDownloadedChapter` (`saveChapterContent` + `updateChapterMetadata`) + gom chương lỗi tạm thời vào `failedChapters` để chạy 1 lượt tải bù (`retryPass` tuần tự cuối phiên, giữ nguyên nhịp nghỉ 15–20s cho Wikidich và dừng ngay nếu gặp lỗi xác thực/403/429/503) + emit `Flow<DownloadProgress>`
7. **TTS**: ReaderVM → TtsManager (proxy, mode-tagged `pendingVoice`) → TtsService (ForegroundService + Media3) → `SystemTtsBackend` (`TtsTextPreprocessor` → Android `TextToSpeech` theo `enginePackage`) HOẶC `VieNeuTtsBackend` (`VieNeuTextChunker` → `SeaG2pPhonemizer` → `VieNeuOnnxSynthesizer` + `MossStreamingCodec` → `AudioTrackStreamPlayer` 48 kHz, fallback tự động về `SystemTtsBackend` khi thiếu `libsea_g2p_rs.so`/mô hình)
8. **TTS ngầm**: TtsService + WakeLock + MediaSession → tai nghe controls + notification
9. **TTS auto-advance**: TtsService đọc xong → ReaderVM detect → auto load chương tiếp + play
10. **Settings**: SettingsVM ↔ DataStore ← ReaderVM đọc khi khởi tạo (tốc độ, cỡ chữ, giao diện)
11. **Auto-navigate & Scroll Restoration**: ReaderScreen `LaunchedEffect(currentChapterNumber, isLoading)` khôi phục `listState.scrollToItem(initialScrollIndex)` từ `ReadingProgress.scrollPosition` (nếu mở lại đúng chương đang đọc dở) trước khi lắng nghe `snapshotFlow { firstVisibleItemIndex }` (debounce 1s) lưu vị trí cuộn qua `ReaderIntent.SaveScrollPosition`; cuộn hết chương → `ReaderVM.loadNextChapterOnScroll()`
12. **Double-swipe**: NestedScrollConnection.onPostScroll → đếm overscroll (80dp/swipe) → 2 swipes → loadNext/PrevChapterOnScroll()
13. **Prev chapter scroll-to-end**: loadPrevChapterOnScroll() set scrollToEnd=true → ReaderScreen cuộn đến cuối chương trước
14. **Toggle bars & Brightness**: Tap paragraph → toggleBarsVisibility() → AnimatedVisibility slide overlay bars in/out (cố định `contentPadding` `64.dp`/`140.dp` chống nhảy chữ); độ sáng màn hình (`rememberSaveable` + `DisposableEffect`) quản lý ở cấp gốc `ReaderScreen`
15. **Reading Stats**: `LifecycleEventObserver` (`ON_RESUME`/`ON_PAUSE`) trên `ReaderScreen` + `ReaderVM.onCleared()` → `flushReadingSession()` ghi `recordReadingSession(durationMs)` (loại trừ thời gian tắt màn hình/background) và `recordChapterReadOnTransition()` trên cả 6 luồng chuyển chương
16. **TTS Pitch/Voice**: SettingsVM → DataStore persist → ReaderVM loadDefaultSettings (`CompletableDeferred` đồng bộ trước `loadChapter` đầu tiên) → TtsManager.setPitch/setVoice
20. **Auto-scroll**: ReaderSettingsPanel toggle → ReaderIntent.ToggleAutoScroll → LaunchedEffect VSYNC `withFrameNanos` + `listState.dispatchRawDelta(pxPerSecond * dtSeconds)` (`pxPerSecond = autoScrollSpeed * 24f`) → tự động tắt khi chạm đáy chương (`!listState.canScrollForward`) hoặc nhường khi người dùng đang chạm kéo (`listState.isScrollInProgress`)
21. **Backup/Restore**: SettingsScreen SAF → SettingsVM → BackupRepository.exportBackup(ZIP) / importBackup(ZIP) → metadata.json + chapters/{storyId}/{num}.txt
17. **Cancel Download**: UI cancel button → DetailVM.cancelDownload() → Job.cancel() → ensureActive() in repository
18. **Per-story Text Replacement & Raw Cache**: StoryDetailScreen / ReaderSettingsPanel (`TextReplacementSummarySection` + `TextReplacementDictionaryDialog` + `TextReplacementEditDialog`) → DetailVM / ReaderVM → `TextReplacementRepository` (`storyReplacementMutex`) → StoryDao → Room DB (`storyReplacementsEnabled` + `storyCustomReplacements` JSON với `caseSensitive: Boolean`) → `ReaderVM` giữ `contentCache` văn bản thô và chạy `processRawChapterContent` (`TextFormatHelper.formatChapter` + `TextReplacementHelper.applyAllReplacementItems` hỗ trợ `ignoreCase = !item.caseSensitive` + `splitIntoParagraphs`) trên `Dispatchers.Default`; bật/tắt format, thay chữ hoặc sửa `caseSensitive` gọi `reprocessCurrentChapter()` tức thì mà không tải lại mạng
19. **Gửi sang tổng**: `TextReplacementDictionaryDialog` 🌐 → `ReaderVM.sendReplacementToGlobal(from, to, caseSensitive)` → `TextReplacementRepository` (`dataStore.edit` nguyên tử, thêm mới hoặc cập nhật `caseSensitive` tại chỗ) + cập nhật `customReplacements` trong bộ nhớ + `reprocessCurrentChapter()` + `Snackbar` tiếng Việt
22. **Từ điển Pokémon khi đọc truyện**: `ReaderVM.refreshPokemonMatches(paragraphs, enabled)` → `PokemonRepository.findMatchesInParagraphs()` (lazy-load `assets/pokemon_pokedex.json` + Trie Longest-Match-First trên `Dispatchers.Default`, không đụng chuỗi gốc gửi sang TTS) → `paragraphPokemonMatches` → `ReaderParagraphItem` (render `AnnotatedString` + gạch chân nét đứt `drawBehind`) → chạm vào span tên Pokémon gửi `ReaderIntent.SelectPokemon` → mở `PokemonLookupDialog` (cuộn dọc `verticalScroll`, ảnh chính thức qua Coil 3, huy hiệu 18 hệ tiếng Việt, chuyển đổi hình thái & ngôn ngữ Hán-Việt / Việt / Trung / Anh)
23. **Bỏ qua lời tác giả / phần cảm ơn cuối chương khi nghe TTS (Hướng 1 + Hướng 2)**: `SettingsScreen` / `ReaderSettingsPanel` (`TtsAuthorNoteSkipSection`) ↔ `SettingsDataStore` (`TTS_SKIP_AUTHOR_NOTE_ENABLED` mặc định `true` + `STORY_TTS_END_SKIP_CONFIGS` JSON lưu cấu hình riêng từng truyện `StoryTtsEndSkipConfig(enabled, skipLastParagraphs, customMarkers)`) → `ReaderVM.processRawChapterContent` gọi `TtsAuthorNoteSkipHelper.filterChapterForTts` trên `workDispatcher` (chỉ quét vùng đáy 25% cuối chương, min 3 max 12 đoạn, luôn giữ lại ít nhất `index == 0`; nhận diện 4 nhóm A1/A2/B/C/D kèm ràng buộc hậu tố `isValidTailSuffixFrom`, negative lookbehind trước `"cầu ..."`, ngữ cảnh đăng chương `<= 30` ký tự cho `"canh 1..5"`, guard lời thoại và neo nội dung `findRawSeparatorCutIndex` khi `autoFormatEnabled = true`) → `ReaderScreen` giữ nguyên 100% đoạn văn hiển thị (`state.paragraphs`), trong khi `TtsManager.setContent` / `setContentForAutoAdvance` chỉ nhận `processedChapter.ttsContent` đã cắt phần lời tác giả cuối chương; nếu người dùng nhấn giữ (`ttsSeekAndPlay`) vào đoạn đã bị cắt ở cuối màn hình, `ReaderVM` tự động nạp lại toàn bộ `state.content` (kèm cờ `isReloadingTtsForSeek` chống nhảy chương nhầm) và đọc ngay đoạn đó.
24. **Điều khiển TTS bằng nhấn đúp phím âm lượng khi tắt màn hình bỏ túi (Pocket Mode)**: `SettingsScreen` ↔ `SettingsDataStore` (`TTS_VOLUME_DOUBLE_PRESS_ENABLED` mặc định `true`) → `TtsService.syncPlayerState()` / `screenStateReceiver` (`ACTION_SCREEN_OFF`, `ACTION_SCREEN_ON`) / `dataStore` collector gọi `refreshPocketMode()` → `TtsPocketModePolicy.shouldEnablePocketMode(isScreenOff, isFeatureEnabled, stateMachine.state)` → khi màn hình tắt và phiên nghe TTS đang hoạt động (`Playing`, `Paused`, `BufferingAutoAdvance`, `PausedDuringAutoAdvance`), `TtsPlayer` chuyển sang `DeviceInfo(PLAYBACK_TYPE_REMOTE)` + `COMMAND_ADJUST_DEVICE_VOLUME_WITH_FLAGS` để đón phím cứng Volume Up/Down về `TtsVolumeDoublePressController` (nhấn đúp Volume Up trong `450ms` + `holdGuardDelayMs = 80ms` → `skipNext()` + rung nhẹ `TtsHapticFeedbackHelper`; nhấn đúp Volume Down → `pause()` / `play()`; nhấn đơn 1 lần → tăng/giảm âm lượng `STREAM_MUSIC` sau `450ms`; nhấn giữ phím auto-repeat → `isHoldingBurst = true` chỉnh âm lượng liên tục từng nấc mà không nhảy chương và không sinh nấc âm lượng ma; khi màn hình bật sáng thì trả về `PLAYBACK_TYPE_LOCAL` 0ms delay).

## Dependencies chính

| Dependency | Version | Mục đích |
|---|---|---|
| AGP / Gradle Wrapper | 9.4.1 / 9.6.0 | Android Gradle Plugin & Build System |
| Kotlin | 2.4.21 | Language + Compose compiler + Serialization plugins |
| Google KSP | 2.3.12 | Symbol processing (Room 3 + Hilt) |
| Compose BOM | 2026.05.01 | UI framework |
| Hilt | 2.60.1 | Dependency injection |
| Room 3 (`androidx.room3`) | 3.0.3 | KMP SQLite database (coroutine-first, KSP mandatory) |
| SQLite Bundled (`sqlite-bundled`) | 2.7.1 | Bundled SQLite driver cho Room 3 |
| OkHttp | 5.3.2 | HTTP client |
| Jsoup | 1.22.2 | HTML parsing |
| Coil | 3.4.0 | Image loading (Kotlin Multiplatform) |
| Navigation Compose | 2.9.8 | Screen navigation |
| Lifecycle | 2.10.0 | ViewModel + compose lifecycle |
| DataStore | 1.2.1 | Preferences storage |
| Coroutines | 1.11.0 | Async operations |
| AndroidX Media3 (`media3-session`) | 1.11.1 | MediaSessionService + SimpleBasePlayer + DefaultMediaNotificationProvider |
| SplashScreen | 1.2.0 | Splash screen compat (Android 6+) |
| kotlinx-serialization | 1.11.0 | JSON serialization (backup) |
| kotlinx-collections-immutable | 0.3.8 | Compose stability (ImmutableList) |
| profileinstaller | 1.4.1 | Baseline Profiles |
| ktlint (gradle plugin) | 14.2.0 | Code style enforcement (hard guardrail) |
| Timber | 5.0.1 | Structured logging (observability) |
| compileSdk / targetSdk | 36 | Android SDK compilation target |
