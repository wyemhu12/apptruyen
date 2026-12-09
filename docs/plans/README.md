# Kế Hoạch Triển Khai (`docs/plans/`)

Thư mục này lưu các kế hoạch triển khai (Implementation Plans) cho mọi task tính năng, refactor hoặc sửa lỗi phức tạp của **AppTruyen**. Plan do subagent `@planner` soạn theo cấu trúc **10 mục H2**, xác minh bằng `node scripts/verify-plan.mjs <plan>`, và được `@reviewer` (`Critic Floor >= 3`, kèm Independent Critic Pass khi `CRITIC_REQUIRED yes`) thẩm định trước khi code. Quy trình chi tiết: [`.agents/rules/05-plan-review.md`](../../.agents/rules/05-plan-review.md).

> **Lưu ý lịch sử**: 24 kế hoạch trước ngày `2026-12-08` là snapshot lịch sử bất biến (`Completed` / `Superseded` dùng header blockquote `> **Trạng thái**:`). `plan-scope.js` hỗ trợ tương thích ngược cả hai định dạng; mọi kế hoạch mới áp dụng template **10 mục H2** và header bullet `- **Status**:` ở cuối trang này.

Spec/thiết kế (nếu có) đặt ở [`docs/specs/`](../specs/).

## Quy Định Đặt Tên

- Định dạng: `YYYY-MM-DD-<task-name>-implementation-plan.md`
- Ví dụ: `2026-10-11-source-login-wikidich-implementation-plan.md`

## Code Freeze & Trạng Thái Phê Duyệt

- Code Freeze Guard (`scripts/code-freeze-guard.mjs` → `.agents/scripts/{code-freeze-guard,guard-paths,command-policy,plan-scope}.js`) quản lý trạng thái đóng băng code dựa trên toàn bộ plan trong thư mục này (trừ `README.md`).
- Codebase được mở khóa (chỉ cho các file không nhạy cảm khai báo bằng bullet `- \`[NEW|MODIFY|DELETE]\` \`<path>\`` trong `## Technical Plan`) khi và chỉ khi:
  1. KHÔNG có plan nào ở trạng thái blocking (`Draft`, `Ready for Review`, `Awaiting Critic`, `Changes Requested`, `In Progress`, hoặc thiếu header/thẻ cuối).
  2. Có ít nhất một plan thỏa mãn điều kiện kép: header là `Approved` VÀ dòng không trống cuối cùng là `[PLAN_APPROVED]`.
- Khi hoàn tất, đổi đúng dòng trạng thái header sang `Completed` (1 chunk duy nhất — `[APPROVED_PLAN_LOCKED]` khóa thân plan) để tự động tái đóng băng repo.
- Xác minh cấu trúc plan mới và kiểm tra kích hoạt Independent Critic Pass:
  ```powershell
  node scripts/verify-plan.mjs docs/plans/YYYY-MM-DD-<task>-implementation-plan.md
  ```

## Bảng Trạng Thái

| Ngày       | Kế hoạch                                                                                                   | Trạng thái   | Tóm tắt                                                                                     |
| :--------- | :--------------------------------------------------------------------------------------------------------- | :----------: | :------------------------------------------------------------------------------------------ |
| 2026-10-11 | [Khắc phục audit governance .agents/](./2026-10-11-governance-audit-remediation-implementation-plan.md)     | `Completed`  | Khắc phục toàn bộ 19 audit findings của Claude CLI và các lỗ hổng bảo mật/vòng đời.         |
| 2026-10-11 | [Đăng nhập nguồn truyện & WikidichScraper](./2026-10-11-source-login-wikidich-implementation-plan.md)      | `Superseded` | Đóng theo quyết định D3; tính năng đăng nhập Wikidich sẽ được lập plan mới sau.              |
| 2026-10-13 | [Đăng nhập nguồn, Wikidich & Gỡ TruyenFull, TruyenCom](./2026-10-13-source-auth-wikidich-remove-truyenfull-truyencom-implementation-plan.md) | `Completed`  | Tích hợp Wikidich, hạ tầng Source Auth (WebView + Paste Cookie), gỡ TruyenFull & TruyenCom. |
| 2026-10-13 | [Nâng cấp nguồn SsTruyen sang sstruyen.pics](./2026-10-13-sstruyen-pics-migration-implementation-plan.md) | `Completed`  | Chuyển tên miền sang sstruyen.pics (58.265 truyện), REST API danh sách chương, bộ lọc completed, sort=updatedAt, Tailwind prose, tương thích ngược 100% dữ liệu đã tải. |
| 2026-10-13 | [Sửa 3 lỗi nguồn SsTruyen (Số chương, Bộ lọc, Danh sách chương)](./2026-10-13-sstruyen-search-filter-chapters-fix-implementation-plan.md) | `Completed`  | Bổ sung dateModified span hiển thị số chương tìm kiếm, nạp trọn vẹn 93 thể loại qua REST API `/genres`, nạp `novelId` qua `/novels/{slug}` tải đầy đủ 100% chương không bị đứt đoạn. |
| 2026-10-13 | [Nâng cấp kiến trúc lớn (Media3, Room 3, Kotlin 2.4, AGP 9.4)](./2026-10-13-major-architecture-upgrades-implementation-plan.md) | `Completed`  | Nâng cấp toàn diện: Media3 Session (1.11.1), Room 3.0 KMP (3.0.3), Kotlin 2.4.21, AGP 9.4.0 và Gradle 9.6.0. |
| 2026-10-14 | [Tối ưu tốc độ tải chương truyện song song theo lô](./2026-10-14-parallel-chapter-download-implementation-plan.md) | `Completed` | Tải song song 4 chương/lô (bounded concurrency), tự động sắp xếp theo `chapterNumber` tăng dần trước khi lưu Room DB và phát tiến độ. |
| 2026-10-14 | [Tra cứu hình ảnh & hệ Pokémon khi đọc truyện](./2026-10-14-pokemon-image-hover-implementation-plan.md) | `Completed` | Nhận diện tên Pokémon đa ngôn ngữ (Việt/Romaji, Hán-Việt + đồng nhân, Anh, Trung, Nhật) bằng Trie longest-match-first, gạch chân nét đứt trên `ReaderScreen`, chạm mở hộp thoại xem ảnh/hệ/hình thái/ngôn ngữ, mặc định BẬT. |
| 2026-10-16 | [Điều tiết tốc độ tải Wikidich & Vượt chặn DNS WiFi công ty bằng DoH](./2026-10-16-wikidich-rate-limit-and-doh-implementation-plan.md) | `Completed` | Tải tuần tự 1 chương/lần kèm delay ngẫu nhiên 15–20s/chương và Fail-Fast trên HTTP 403/429/503 cho Wikidich; tích hợp `ResilientDohDns` (Cloudflare + Google DoH + System DNS fallback) vào `OkHttpClient`. |
| 2026-10-16 | [Khắc phục toàn diện Audit Phase 1 (Data Integrity, Backup/Restore, Services, TTS & Coroutines)](./2026-10-16-audit-remediation-phase1-implementation-plan.md) | `Completed` | Streaming ZIP backup/restore + Zip Bomb guard + `withWriteTransaction`, sửa `SettingsKeys.restoreSettingFromBackup`, sửa `getReadingStreak`, chiếu nhẹ `ChapterDao`, bảo vệ vòng đời & `onTimeout` `DownloadService`, đồng bộ `TtsService`, rethrow `CancellationException`. |
| 2026-10-16 | [Khắc phục toàn diện Audit Phase 2 (Reader, StoryDetail & TextFormatHelper)](./2026-10-16-audit-remediation-phase2-implementation-plan.md) | `Completed` | Khôi phục & bảo toàn `scrollPosition`, giữ độ sáng ở cấp gốc `ReaderScreen`, chặn crash `DownloadRangeDialog`, đồng bộ `settingsLoadedDeferred` + hủy `loadChapterJob` + giữ `contentCache` thô trên `Dispatchers.Default`, thống kê đọc theo `ON_RESUME`/`ON_PAUSE`, cố định `contentPadding`, `SelectionContainer` toàn danh sách, tìm kiếm chương `ChapterListPanel` & bảo vệ số thập phân/giờ/URL trong `TextFormatHelper`. |
| 2026-10-19 | [Khắc phục toàn diện Audit Phase 3 (Core Screens, Navigation, WebView, TTS & System)](./2026-10-19-audit-remediation-phase3-implementation-plan.md) | `Completed` | Biểu đồ 7 ngày động & giữ `FilterChip` trên `HomeScreen`, bảo vệ công tắc nguồn cuối cùng & đồng bộ đăng nhập Wikidich trên `SettingsScreen`, chặn vòng lặp `loadMore` vô tận, lọc độc lập số chương/trạng thái trên `SearchScreen`, mã hóa Base64 URL-safe `NavigationUtils`, kiểm tra tên miền chặt `isAllowedDomain` & dọn `WebView` trong `finally`, retry `WikidichScraper`, bảo vệ `CrashHandler`, đồng bộ `collectAsStateWithLifecycle`, `WindowInsets`, `GridCells.Adaptive` & `TtsManager`/`TtsService`. |
| 2026-10-19 | [Khắc phục Báo Cáo Kiểm Toán — Giai Đoạn 4 (Kiểm Thử, Build/Lint/ProGuard, Cookie/Cache & Tài Liệu)](./2026-10-19-audit-remediation-phase4-implementation-plan.md) | `Completed` | Bổ sung `TangThuVienScraperTest` (`MockWebServer`), xóa Mirror Tests (`TtsManagerTest`, `NavigationUtilsTest`, `StoryDetailViewModelTest`), chuẩn hóa `CookieTest`/`LacaTruyenApiTest`/`TestJsoup` & xóa `CryptoJS.kt`, bật `abortOnError = true` cho Android Lint + tinh chỉnh `proguard-rules.pro`, hoàn thiện `AndroidCookieStore.removeCookies` & `BaseScraper` Cache TTL 10 phút, khóa Cleartext HTTP, chuyển `android.util.Log` sang `Timber`, và đồng bộ tài liệu dự án. |
| 2026-10-23 | [Sửa lỗi nhảy cuối chương khi vuốt sang chương tiếp theo & hiển thị số chương Wikidich](./2026-10-23-fix-reader-scroll-and-wikidich-chapter-count-implementation-plan.md) | `Completed` | Chống kích hoạt `DisposableEffect.onDispose` khi đổi chương trên `ReaderScreen`, gắn `chapterNumber` vào `SaveScrollPosition` & thêm `restoreSavedScroll` trong `ReaderViewModel`; bổ sung `fetchTotalChaptersFromBookIndex` + `ajaxFragmentCache` + bật `enrichWithChapterCounts` trong `WikidichScraper.search()`, đồng bộ `updateTotalChaptersIfGreater` trong `StoryRepository` và hiển thị `effectiveTotalChapters` trên `StoryDetailScreen`/`HomeScreen`. |
| 2026-10-23 | [Nâng cấp Hệ thống Rules, Subagents & Skills theo Vikini Governance 2.0](./2026-10-23-adopt-vikini-governance-v2-implementation-plan.md) | `Completed` | Chuẩn hóa YAML frontmatter subagents (`model: pro`), Model Roster tháng 10/2026, Progressive Disclosure (`trigger: glob` cho `01-coding.md` & `03-ui.md`, tổng `always_on < 18.000` ký tự), tạo bộ 4 skills nội bộ (`apptruyen-debug`, `apptruyen-audit`, `apptruyen-investigate`, `apptruyen-simplify`) thay thế `.agents/workflows/`, gia cố `code-freeze-guard.js` (Layer 2 `.md`-only guard, Read Guard, bí danh công cụ, `formatHookOutput`) và đồng bộ 4 host nguồn truyện (`sstruyen.pics`, `api.sstruyen.pics`, `file.sstruyen.pics`, `wikicv.org`). |
| 2026-10-27 | [Lọc riêng "Truyện nam" & Sắp xếp "Mới nhất" nguồn Wikidich](./2026-10-27-wikidich-male-tag-and-newest-sort-implementation-plan.md) | `Completed` | Tách công tắc `Truyện nam` (`gender=5794f03dd7ced228f4419196`, mặc định BẬT) thành mục độc lập hoạt động song song với thể loại trên `ExploreScreen` và `SearchScreen` (`FilterBottomSheet` + `InputChip`), chuẩn hóa URL lọc Wikidich sang `qs=2` kèm `&so=4&vo=1` (sắp xếp Mới nhất), gỡ 4 tag giới tính khỏi danh sách thể loại chung của Wikidich và bổ sung 15 unit tests mới. |
| 2026-10-28 | [Sửa lỗi hiển thị ảnh bìa truyện Wikidich](./2026-10-28-fix-wikidich-cover-images-implementation-plan.md) | `Completed` | (Rev 4) Chuẩn hóa loại bỏ query `?o=1` trên `/photo/` bằng `HttpUrl`, duyệt `listOf(src, data-src)` lọc placeholder/SVG, gộp cover an toàn ở `StoryRepository`, bổ sung `CoilImageInterceptor` (UA `Chrome/122.0.0.0`, Referer theo domain, retry 502/503/504/timeout kèm đóng response & `addSuppressed`, không retry 429/403/isCanceled, Runtime Probe `CoilNet` log an toàn & đo `inFlight <= 4`), `buildImageOkHttpClient` và `ReadOnlyWikidichCookieJar` trên JVM, `ImageLoader` (DoH, Cookie chỉ đọc, timeout 30s, dispatcher 4 req/host best-effort) và `SingletonImageLoader.Factory` trên `AppTruyenApplication`. |
| 2026-10-28 | [Bộ lọc đơn nguồn đồng bộ 2 chiều, chuẩn hóa 19 thể loại & tìm kiếm Wikidich, chống nhảy cóc chương khi tải](./2026-10-28-single-source-filter-wikidich-search-and-download-retry-implementation-plan.md) | `Completed` | (Rev 6) Đơn nguồn hoạt động (`SourceIds.resolveSingleSource`, `observeActiveSource`/`setActiveSource`) đồng bộ 2 chiều giữa Cài đặt/Tìm kiếm/Khám phá; chuẩn hóa 19 thể loại `Loại hình` (`genre=<24-hex>`) + 7 nhãn `NON_MALE_WIKIDICH_GENDERS` và tìm kiếm server-side có phân trang trên `WikidichScraper`; nâng `MAX_RETRY_ATTEMPTS = 3` (exponential backoff), tách `persistDownloadedChapter`, thêm `retryPass` cuối phiên trong `DownloadRepository` và `.sortedBy { it.chapterNumber }` trong `StoryDetailViewModel`. |
| 2026-10-30 | [Gỡ bỏ nguồn Tàng Thư Viện (tangthuvien)](./2026-10-30-remove-tangthuvien-source-implementation-plan.md) | `Completed` | (Rev 2) Xóa `TangThuVienScraper` & `TangThuVienScraperTest`, gỡ `bindTangThuVien` khỏi `ScraperModule`, chặn `tangthuvien.org`/`tangthuvien.vn` trong `WebViewContentLoader.ALLOWED_DOMAINS` và `CoilImageInterceptor.BLOCKED_IMAGE_HOSTS`, chuyển `DEFAULT_SINGLE_SOURCE` sang `"sstruyen"`, đưa `"tangthuvien"` vào `DEPRECATED_SOURCES`, và bổ sung `deprecatedSourceIdForUrl` trong `StoryRepository.findCachedStory` bảo toàn 100% đọc offline. |
| 2026-10-30 | [Thay chữ phân biệt hoa thường & Thiết kế lại giao diện Từ điển thay chữ](./2026-10-30-text-replacement-case-sensitivity-and-dictionary-ui-implementation-plan.md) | `Completed` | (Rev 2) Thêm `TextReplacementItem(from, to, caseSensitive = false)` (`ignoreCase = !item.caseSensitive`), khóa nguyên tử `storyReplacementMutex` & `dataStore.edit` kèm `expected` chống TOCTOU, và shared UI `TextReplacementDictionaryDialog` (SummarySection + bảng "Từ điển" 4 cột có tìm kiếm + hộp thoại "Thông tin" có preview động), rút gọn `ReaderSettingsPanel.kt` xuống 531 dòng. |
| 2026-11-01 | [Hiển thị số chương đã tải trong màn hình Chi tiết truyện & Phần tải truyện](./2026-11-01-show-downloaded-chapter-count-in-detail-implementation-plan.md) | `Completed` | (Rev 2) Bổ sung `downloadedChapterCount`, `effectiveTotalChapters`, `downloadedSummaryText` vào `StoryDetailViewModel.DetailState` (lắng nghe Room DB qua `observeChapters`), tạo `DownloadedChaptersStatusBanner.kt` dưới nút `"Tải khoảng"` / `"Tải tất cả"`, hiển thị số chương đã tải trong `DownloadRangeDialog`, `HeroSection` và tiêu đề `"Danh sách chương"`, đồng bộ `isDownloaded` trong `StoryRepository.mergeAndInsertChapters`. |
| 2026-11-02 | [Tự động bỏ qua lời tác giả / phần cảm ơn ở cuối chương khi nghe TTS (Hướng 1 + Hướng 2)](./2026-11-02-tts-skip-author-note-implementation-plan.md) | `Completed` | (Rev 4) Bộ lọc `util/TtsAuthorNoteSkipHelper.kt` cắt đuôi chương TTS ở vùng đáy (25% cuối, min 3 max 12, giữ `index >= 1`) gồm Nhóm A1/A2, Nhóm B (đường kẻ có điều kiện lời tác giả theo sau + neo nội dung `normalizeForAnchor` khi bật auto-format), Nhóm C/D có ranh giới từ + negative lookbehind + guard thoại; đồng bộ `appliedTtsParagraphCount` & `isReloadingTtsForSeek` với `TtsService`; `StoryTtsEndSkipConfig` trong `SettingsDataStore` + `mergeStoryConfigsJson` cho Backup/Restore ZIP; UI bật/tắt trong `SettingsScreen` & `TtsAuthorNoteSkipSection.kt`, kèm 20 unit tests (`TC-01`..`TC-20`). |
| 2026-11-03 | [Khắc phục lỗi Logic Audit, Tối ưu độ mượt 60/120fps & Cải thiện UX (`UX-1`, `UX-5`, `UX-6`)](./2026-11-03-audit-fixes-smoothness-and-ux-improvements-implementation-plan.md) | `Completed` | (Rev 2) Khắc phục 7 nhóm lỗi logic (`L1`–`L7`: bảo vệ `onCleared`, `setContentPaused` & `updateContentPreservingState` cho TTS, chờ `crawlJob` trước khi tải & sửa `displayedChapterLimit`, `totalChaptersRead` trên Thống kê, `GenreCacheSnapshot` + `circuitBreaker` fallback, `markLoginRequired` khi tải ngầm, xóa mở rộng tiếng Anh trong `TtsTextPreprocessor`), tối ưu độ mượt (`S1`–`S4`: auto-scroll `withFrameNanos` + `dispatchRawDelta`, `contentType`, cache `PathEffect`, `animatedKeys`), và bổ sung Chọn giọng đọc TTS tiếng Việt (`UX-1`), Đảo chiều & Tìm nhanh chương (`UX-5`), Hộp thoại xác nhận xóa (`UX-6`). |
| 2026-11-08 | [Điều khiển TTS bằng nhấn đúp phím âm lượng khi tắt màn hình](./2026-11-08-volume-double-press-tts-controls-implementation-plan.md) | `Completed` | (Rev 3) Nhấn đúp Volume Up để qua chương, nhấn đúp Volume Down để tạm dừng/tiếp tục khi tắt màn hình bỏ túi (`TtsPocketModePolicy` + `TtsVolumeDoublePressController` với `holdGuardDelayMs = 80ms` chống giữ phím auto-repeat); nhấn đơn tăng/giảm âm lượng bình thường; rung phản hồi nhẹ (`TtsHapticFeedbackHelper`) và công tắc trong Cài đặt. |
| 2026-12-08 | [Cập nhật Hệ thống Rules, Agents, Skills & Governance theo chuẩn TaktWake](./2026-12-08-adopt-taktwake-governance-implementation-plan.md) | `Completed` | (Rev 3) Chuyển sang Gemini-Native MAS (`model: inherit`) + Independent Critic Pass (`Critic Floor >= 3`), tinh gọn `AGENTS.md` + 7 rules (`always_on` < 18.000 ký tự) + 3 subagents + 4 skills `apptruyen-*` đúng domain AppTruyen (2 nguồn SsTruyện & Wikidich), tách Code Freeze Guard thành 4 ESM modules + vá Read Guard trong `hooks.json` + bổ sung `scripts/verify-plan.mjs` & `scripts/verify-docs.mjs` + job CI `governance` và 5 bộ `node:test`. |
| 2026-12-08 | [Sửa lỗi nhảy cuộn khi quay lại & lọt lời tác giả / chữ ký nhúng-dịch TTS](./2026-12-08-fix-scroll-jump-and-tts-author-note-filter-implementation-plan.md) | `Completed` | (Rev 2) Thay thế per-item `AnimatedVisibility` bằng `FadeInListItem` (`graphicsLayer { alpha }`) + `BoundedAnimatedKeyStore` + `shouldTriggerLoadMore` + `initializeQueryIfNeeded` trên `ExploreScreen`/`SearchScreen`/`HomeScreen`/`DownloadsScreen`; tách `TtsAuthorNotePatterns.kt` chuẩn hóa cụm Unicode (ZWSP/fullwidth/NFD/`p. s:`), lọc ghép dòng/inline, mở rộng Nhóm D VietPhrase & Nhóm A3 chữ ký nhúng/dịch hai tầng kèm `skippedInlineIndices` và 4-arg atomic `updateContentPreservingState` trong `TtsService`/`TtsManager`/`ReaderViewModel`. |
| 2026-12-09 | [Bộ chọn System TTS Engine & VieNeu-TTS v3 Turbo Offline AI](./2026-12-09-vieneu-turbo-and-system-tts-engine-implementation-plan.md) | `Completed` | (Rev 4 + Independent Critic AGREE) Bổ sung bộ chọn System TTS Engine (`<queries>` `TTS_SERVICE`, `SystemTtsEngineCatalog`, `SystemTtsBackend`), tích hợp VieNeu-TTS v3 Turbo INT8 100% offline (`onnxruntime-android:1.32.0`, `jna:5.19.1@aar`, 8 tệp nhị phân xác thực SHA-256, giới hạn luồng CPU `2/4/6`, 54 direct `ByteBuffer` MOSS, `AudioTrackStreamPlayer` atomic refcount + zero-pad `< 0.50s`, tự xả RAM sau 3 phút) và workflow GitHub Actions `.github/workflows/build-sea-g2p-android.yml` biên dịch `libsea_g2p_rs.so` (arm64-v8a, 16 KB aligned). |


---

## Template (Chuẩn 10 Mục H2 — Xác Minh Bởi `scripts/verify-plan.mjs`)

BẮT BUỘC tuân thủ định dạng header chặt: H1 là dòng không trống đầu tiên của file, theo liền sau là khối metadata bullet `- **Status**:`:

```markdown
# Plan: <Task Title>

- **Status**: Ready for Review
- **Revision**: 1
- **Date**: YYYY-MM-DD
- **Planner**: @planner ([PLANNER_MODEL: <active-model>])

## Goal

## Out of Scope

## Skills Loaded & Applied

- `apptruyen-investigate`: ...

## Assumptions & Dependencies

- `[SRC]` `path/to/File.kt:10-25`: ...

## Verified Versions

| Library | Current | Proposed | Latest Verified | Source URL | Compatible |
| :--- | :--- | :--- | :--- | :--- | :---: |

## Caller-First Design Sketch

## Technical Plan

- `[NEW]` `app/src/main/java/com/personal/apptruyen/...`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/...`

### Steps
- [ ] Step 1: ...
- [ ] Step 2: ...

## Risks → Technical Controls

| Risk | Severity | Technical Control |
| :--- | :---: | :--- |

## Verification Plan

- Unit tests: `app/src/test/java/com/personal/apptruyen/...Test.kt`
- Commands: `.\gradlew.bat ktlintCheck; .\gradlew.bat :app:lint; .\gradlew.bat testDebugUnitTest; .\gradlew.bat assembleDebug`
- Wiring Probe & Negative Probe (if adding rule/guard/validation): ...

## Test Contract

| # | Behavior | Input | Expected Outcome / Vietnamese Error |
| :--- | :--- | :--- | :--- |

## Audit History

<!-- Reviewer appends "### Audit Run N" below. Do not edit sections above. -->
```
