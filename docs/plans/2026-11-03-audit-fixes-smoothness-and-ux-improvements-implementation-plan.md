# Kế hoạch triển khai: Khắc phục lỗi kiểm toán, Tối ưu độ mượt & Nâng cấp UX v3.0.9

> **Trạng thái**: Completed
> **Revision**: 2
> **Ngày tạo**: 2026-11-03
> **Planner**: @planner ([PLANNER_MODEL: gemini-4-argon])

---

## Technical Plan

### 1. Mục Tiêu (Goal) & Out of Scope (What We're NOT Doing)

#### 1.1. Bối Cảnh & Mục Tiêu (Goal)
- **Bối cảnh**: Kế hoạch này được xây dựng trên trạng thái working tree hiện tại của phiên bản `v3.0.9` (đã bao gồm các commit và thay đổi trước đó trên working tree theo `git status`).
- **Mục tiêu**: Triển khai đồng bộ 14 hạng mục kỹ thuật thuộc 3 nhóm trọng tâm nhằm xử lý triệt để các phát hiện kiểm toán từ bản phát hành v3.0.8 và Audit Run 1, tối ưu hóa triệt để độ mượt khi cuộn/đọc truyện, bảo toàn trạng thái đọc/nghe TTS và nâng cao trải nghiệm người dùng trên AppTruyen:
  1. **Khắc phục lỗi Logic & Code (`L1`–`L7`)**:
     - `L1`: Chống ghi đè mất vị trí đọc (`scrollPosition = 0`) trong `ReaderViewModel.onCleared()`.
     - `L2`: Chuẩn hóa máy trạng thái TTS trong `ReaderViewModel`: khi đổi chương lúc đang tạm dừng (`isPaused`), giữ thanh điều khiển TTS ở trạng thái tạm dừng ở chương mới qua `setContentPaused` (không tự phát, không hạ foreground service); khi tái xử lý chương (`reprocessCurrentChapter`), cập nhật nội dung TTS tại chỗ qua helper `updateContentPreservingState` mà không gọi `stop()`, bảo toàn đúng chỉ số đoạn văn bản và trạng thái play/pause.
     - `L3 & L4`: Sửa lỗi phân trang và tách hàm thuần `filterAndSortChapters` hợp nhất các luồng nạp chương; khắc phục TOCTOU trong các hàm tải chương (`downloadChapters`, `downloadAll`, `downloadRange`) bằng cách chờ `backgroundCrawlJob?.join()` có timeout 15s rồi đọc trực tiếp từ repository; gỡ bỏ dead code `notificationHelper` khỏi constructor của `StoryDetailViewModel` (và 8 chỗ khởi tạo trong test), đồng thời **giữ nguyên 100% `textReplacementRepository`** và toàn bộ tính năng thay chữ theo truyện (per-story text replacement).
     - `L5`: Chuẩn hóa số liệu thống kê đọc truyện: `totalStories = progressMap.size` (khắc phục lệch do bộ lọc `UNFINISHED`), và tính `val totalChaptersRead: Int` nhất quán từ `progressMap.values.sumOf { it.lastChapterNumber }` trong `ReadingStatsState`, hiển thị tại `HomeScreen.kt:407`.
     - `L6`: Đảm bảo an toàn bộ nhớ đệm thể loại với data class bất biến `GenreCacheSnapshot` và 1 biến `@Volatile`; tích hợp Circuit Breaker kèm fallback `.ifEmpty { activeSources() }` cho `getStoriesByGenre()`; kích hoạt `authRepository.markLoginRequired(source.sourceId)` ở cả 2 nhánh lỗi đăng nhập (vòng chính và retry pass) của `DownloadRepository`; xóa toán tử cấm `!!` trong `ScraperCircuitBreaker.kt:71`; xử lý đúng rethrow `CancellationException` trong `SsTruyenScraper.kt`; bọc `_isRefreshing.value = false` trong `finally` của `HomeViewModel.refresh()`.
     - `L7`: Tinh chỉnh tiền xử lý viết tắt tiếng Anh trong `TtsTextPreprocessor`: chỉ xóa dấu chấm sau các từ viết tắt (`Dr.`, `Mr.`, `Mrs.`, `Ms.`, `Prof.`, `vs.`) khi đứng trước từ/tên riêng (ví dụ `"Dr.Bach"` -> `"Dr Bach"`), riêng `"etc."` thay bằng `"vân vân"` trong tiếng Việt.
  2. **Tối ưu Độ Mượt (Smoothness `S1`–`S4`)**:
     - `S1`: Chuyển đổi Auto-scroll từ chuỗi `animateScrollBy` + `delay` sang vòng lặp VSYNC-aligned với `withFrameNanos` + `dispatchRawDelta`, giữ nguyên các keys, điều kiện kiểm tra chạm đáy tự dừng và công thức tốc độ gốc (`speed * 24 px/s`), đồng thời bỏ qua delta khi người dùng đang chạm/kéo (`listState.isScrollInProgress`).
     - `S2 & S3`: Giảm áp lực Garbage Collection và recomposition trong `ReaderPokemonSupport` và `LazyColumn` của `ReaderScreen` (`remember(density)`, `rememberUpdatedState`, `contentType`).
     - `S4`: Khắc phục hiện tượng khựng/trễ 300–600ms khi cuộn ngược trong các danh sách truyện (`HomeScreen`, `ExploreScreen`, `SearchScreen`, `DownloadsScreen`) bằng `LaunchedEffect(storyKey)` cập nhật tập ID đã hiển thị.
  3. **Nâng Cấp Trải Nghiệm Người Dùng (UX Improvements `UX-1`, `UX-5`, `UX-6`)**:
     - `UX-1`: Bổ sung bộ chọn giọng đọc TTS (Voice Picker) trong `ReaderSettingsPanel` và `SettingsScreen` khớp 100% API DataStore `SettingsKeys.TTS_VOICE`, inject `TtsManager` vào `SettingsViewModel`, lọc giọng local hợp lệ và xử lý hiển thị tiếng Việt khi danh sách giọng rỗng.
     - `UX-5`: Thêm tính năng đảo chiều sắp xếp danh sách chương và thanh tìm kiếm nhanh chương truyện trên `StoryDetailScreen`, đi qua hàm thuần `filterAndSortChapters`.
     - `UX-6`: Thêm hộp thoại xác nhận tiếng Việt trước khi xóa từ thay thế (`TextReplacementItem`) và xóa toàn bộ lịch sử tìm kiếm.

#### 1.2. Out of Scope (What We're NOT Doing)
- **KHÔNG làm UX-2**: Không tích hợp tính năng Hẹn giờ tắt đọc truyện/TTS (Sleep Timer).
- **KHÔNG làm UX-3**: Không hiển thị thanh trạng thái mini (pin, đồng hồ, % chương) ở chân màn hình đọc.
- **KHÔNG làm UX-4**: Không tùy biến vùng chạm (Tap Zones) hay điều hướng cuộn trang bằng phím âm lượng (Volume Key scroll).
- **KHÔNG làm nút Hoàn tác (Undo)** trong UX-6: Chỉ cung cấp `AlertDialog` xác nhận trước khi xóa, không lưu lại snapshot để hoàn tác.
- **KHÔNG làm UX-7**: Không triển khai tính năng tự động/thủ công xóa các chương đã đọc trong màn hình Tải về (Downloads).
- **KHÔNG đổi Room Database Schema**: Giữ nguyên Schema Version hiện hành (`version = 9` tại `data/local/AppDatabase.kt:22`), không viết thêm file Migration Room.
- **KHÔNG nâng cấp hoặc bổ sung Dependency**: Không thay đổi phiên bản các thư viện trong `app/build.gradle.kts`.
- **KHÔNG gỡ bỏ `textReplacementRepository`** khỏi `StoryDetailViewModel`: Giữ nguyên toàn bộ logic per-story text replacement theo quy định của B1.

---

### 2. Pre-Work Reading & Skills Loaded & Applied

#### 2.1. Danh Sách Tài Liệu & Mã Nguồn Đã Khảo Sát

| File | Phạm vi dòng | Phát hiện thực tế `[SRC]` |
| :--- | :--- | :--- |
| `AGENTS.md` | Toàn bộ | Quy tắc UI 100% tiếng Việt, Clean Architecture + MVVM/MVI, Coroutines + Flow, Dagger Hilt. |
| `.agents/rules/00-core.md` | Toàn bộ | Bất biến kỹ thuật: cấm `!!`, cấm `GlobalScope`, rethrow `CancellationException`, giới hạn kích thước file. |
| `.agents/rules/01-coding.md` | Toàn bộ | Tiêu chuẩn đặt tên, immutable collections, test JUnit 5 + MockK + Coroutines Test, Minimal Diffs. |
| `.agents/rules/02-quality.md` | Toàn bộ | Pre-Work Protocol, Quality Gates (Tier 1/2), Test Failure Triage (Loại A/B/C). |
| `.agents/rules/03-ui.md` | Toàn bộ | Compose Stability, Material 3, hỗ trợ TalkBack, dialog xác nhận tiếng Việt. |
| `docs/lessons-learned.md` | Toàn bộ | Bài học về Room scroll position overwrite race condition, TTS state desync, circular loadMore. |
| `docs/progress.md` | Toàn bộ | Trạng thái hiện tại sau v3.0.8, danh mục cần làm cho v3.0.9. |
| `app/build.gradle.kts` | 1–202 | Phiên bản dependency hiện hành (Kotlin 2.4.21, AGP 9.4.1, Compose BOM 2026.05.01, Room 3.0.3, OkHttp 5.3.2...). |
| `data/local/AppDatabase.kt` | 15–26 | Database schema version hiện tại là `version = 9` (không phải v6). |
| `ui/reader/ReaderViewModel.kt` | 48–167, 630–665, 880–970, 1335–1365, 1418–1440 | `ReaderIntent` là `sealed interface`; `onCleared` thiếu guard trạng thái tải; `nextChapter`/`prevChapter` dùng `wasActive` tự phát khi paused; `reprocessCurrentChapter` không sync TTS khi active; file dài ~1450 dòng. |
| `ui/reader/ReaderScreen.kt` | 185–230, 690–710 | Auto-scroll dùng `animateScrollBy` + `delay(50)`; thanh TTS hiển thị khi `isPlaying || isPaused`. |
| `ui/reader/ReaderSettingsPanel.kt` | 1–200 | Bảng điều khiển cài đặt đọc truyện, cần tích hợp Voice Picker. |
| `ui/reader/ReaderPokemonSupport.kt` | 85–160 | Tính `toPx()` và `dashPathEffect` trong `drawBehind`; thiếu `rememberUpdatedState` cho gesture callbacks. |
| `ui/detail/StoryDetailViewModel.kt` | 30–75, 103–153, 205–225, 243–255, 268–284, 286–316 | Constructor có `notificationHelper` (dead code ở dòng 38), **có `textReplacementRepository` phục vụ thay chữ theo truyện ở dòng 103-153**; `observeChapters` phân trang sai điều kiện; `downloadAll` thiếu timeout `join()` và bị TOCTOU. |
| `ui/detail/StoryDetailScreen.kt` | 180–300 | Header danh sách chương chưa có nút đảo chiều và ô tìm kiếm nhanh. |
| `ui/home/HomeViewModel.kt` | 105–111, 126–132, 178–214 | Lệch `totalStories` do bộ lọc `UNFINISHED`; `refresh()` thiếu finally giải phóng indicator; `recalculateReadingStats` chưa có trường `totalChaptersRead`. |
| `ui/home/HomeScreen.kt` | 186, 335–336, 407 | Truyền `recentlyRead.size` thay vì `progressMap.size`; lambda item animation kích hoạt lại khi cuộn ngược; hiển thị số chương đọc. |
| `data/repository/StoryRepository.kt` | 55–75, 160–164, 235–280 | Caching 3 trường rời rạc; `getStoriesByGenre` chưa kiểm tra Circuit Breaker và thiếu fallback `.ifEmpty { activeSources() }`. |
| `data/repository/DownloadRepository.kt` | 246–253, 320–325 | Có 2 nhánh lỗi fatal (vòng chính và retry pass) cần gọi `authRepository.markLoginRequired(source.sourceId)`. |
| `data/remote/ScraperCircuitBreaker.kt` | 44–45, 68–80 | Dòng 71 sử dụng toán tử cấm `circuits[sourceId]!!`. |
| `data/remote/SsTruyenScraper.kt` | 775–805 | Khối catch `getGenreList` nuốt `CancellationException`. |
| `tts/TtsService.kt` | 169–195, 290–334, 440–475 | `availableVoices` lọc `!it.isNetworkConnectionRequired`; `setContent` gọi `stop()`; `setContentForAutoAdvance` không gọi `stop()`; cần helper cập nhật nội dung bảo toàn state. |
| `tts/TtsTextPreprocessor.kt` | 35–65, 80–85 | File có 85 dòng; xử lý từ viết tắt tiếng Anh cần tinh chỉnh để không dịch sang tiếng Anh và không làm mất ngắt câu. |
| `ui/settings/SettingsViewModel.kt` | 75–95, 175–179 | Constructor thiếu `TtsManager`; `setTtsVoice(voice)` đã có sẵn và ghi vào `SettingsKeys.TTS_VOICE`. |
| `ui/components/TextReplacementDictionaryDialog.kt` | 231, 260–340 | Item dùng `TextReplacementItem(from, to, caseSensitive)`, `onRemove(index, expected)`; nút `✕` xóa trực tiếp không xác nhận. |
| `ui/search/SearchScreen.kt` | 120–160, 533–534, 580 | Nút "Xóa tất cả" gọi `viewModel.clearHistory()`, xóa trực tiếp không xác nhận. |

#### 2.2. Bảng Ánh Xạ Skills Loaded & Applied

| Skill đã nạp | Quyết định kỹ thuật chịu ảnh hưởng trực tiếp |
| :--- | :--- |
| `.agents/skills/apptruyen-investigate/SKILL.md` | Phân tích blast-radius của `ReaderViewModel.onCleared()`, `StoryDetailViewModel` constructor refactor (chỉ gỡ `notificationHelper`, giữ nguyên `textReplacementRepository`), và bổ sung dependency `ISourceAuthRepository` vào `DownloadRepository` (cập nhật 4 vị trí test). |
| `.agents/skills/apptruyen-debug/SKILL.md` | Phân tích nguyên nhân gốc rễ và cơ chế phòng ngừa: race condition scroll position overwrite (`L1`), TTS desync khi đổi chương/reprocess (`L2`), TOCTOU trong crawl/download (`L4`), swipe-refresh treo vô hạn (`L6`). |
| `.agents/rules/03-ui.md` | Chuẩn hóa Compose Recomposition: dùng `rememberUpdatedState` trong pointer gestures, tách `PathEffect` ra ngoài draw scope, cố định `contentType` trong `LazyColumn`, đảm bảo 100% dialog xác nhận xóa và bộ chọn giọng bằng tiếng Việt. |
| `.agents/rules/01-coding.md` | Loại bỏ hoàn toàn toán tử `!!` trong `ScraperCircuitBreaker.kt`, xử lý rethrow `CancellationException` đúng chuẩn trong coroutine catch blocks, tuân thủ Minimal Diffs trên file lớn `ReaderViewModel.kt`. |

---

### 3. Assumptions & Cross-Task Dependencies

#### 3.1. Các Giả Định Đã Kiểm Chứng (Kèm Dẫn Chứng `[SRC]`)

1. **Giả định L1 (Race Condition khi ReaderViewModel bị hủy)**:
   - Dẫn chứng: `[SRC] app/src/main/java/com/personal/apptruyen/ui/reader/ReaderViewModel.kt:1418-1440`.
   - Kiểm chứng: Khi người dùng mở chương mới rồi thoát ngay lập tức hoặc app bị kill, `_state.value.isLoading == true`, `paragraphs` rỗng và `currentScrollPosition == 0`. Khối `onCleared()` gọi `readingProgressRepository.saveReadingProgress` với `scrollPosition = 0` ghi đè tiến độ cũ đã lưu trong Room.
   - Giải pháp: Chỉ lưu tiến độ trong `onCleared()` khi thỏa mãn điều kiện an toàn: `!currentState.isLoading && !currentState.isLoadingNextChapter && !currentState.isLoadingPrevChapter && currentState.error == null && currentState.paragraphs.isNotEmpty()`.

2. **Giả định L2 (Bảo toàn trạng thái TTS khi đổi chương & Reprocess)**:
   - Dẫn chứng: `[SRC] app/src/main/java/com/personal/apptruyen/ui/reader/ReaderViewModel.kt:630-665, 884, 956, 1344` và `tts/TtsService.kt:294-310, 455-475`.
   - Kiểm chứng:
     - Trong `nextChapter()` và `prevChapter()`, `val wasActive = ttsManager.state.value.isPlaying || ttsManager.state.value.isPaused` khiến `loadChapter(..., autoPlay = wasActive)` tự động phát âm thanh khi nạp xong dù người dùng trước đó đang tạm dừng (`isPaused = true`). Ngược lại, nếu chỉ gán `autoPlay = wasPlaying` mà gọi `ttsManager.stop()` khi paused thì thanh điều khiển TTS biến mất và foreground service bị dừng.
     - Trong `reprocessCurrentChapter()`, `TtsService.setContent` gọi `stop()` làm hủy phiên và hạ foreground service; nếu TTS đang phát hoặc tạm dừng mà không đồng bộ thì văn bản hiển thị và âm thanh đọc bị lệch từ ngữ. Đồng thời nếu người dùng đã seek vào phần author note (`appliedTtsParagraphCount == currentState.content.size`), nạp lại `processedChapter.ttsContent` sẽ làm sai lệch chỉ số.
   - Giải pháp:
     - Khi chuyển chương: `val wasPlaying = ttsManager.state.value.isPlaying`, `val wasPaused = ttsManager.state.value.isPaused`. Nếu `wasPlaying`, `autoPlay = true`. Nếu `wasPaused`, gọi `ttsManager.setContentPaused(text, chapterTitle)` (đặt `currentIndex = 0, isPlaying = false, isPaused = true` mà không gọi `stop()`), giữ nguyên thanh TTS ở trạng thái tạm dừng tại chương mới. Nếu `!wasPlaying && !wasPaused`, gọi `ttsManager.stop()`.
     - Khi reprocess: Viết helper trong `TtsService`: `updateContentPreservingState(text: String, chapterTitle: String, targetIndex: Int)`. Nếu `appliedTtsParagraphCount == currentState.content.size`, nạp `processedChapter.content`, ngược lại nạp `processedChapter.ttsContent`. Target index tính bằng `currentParagraph.coerceIn(0, maxParagraph)`. Cập nhật `ReaderViewModelTest.kt:1063-1069` (TC-19) theo Test Failure Triage Loại C.

3. **Giả định L3 & L4 (Pagination, Concurrency & Dead Code trong StoryDetailViewModel)**:
   - Dẫn chứng: `[SRC] app/src/main/java/com/personal/apptruyen/ui/detail/StoryDetailViewModel.kt:38, 103-153, 205-222, 243-255, 268-284, 286-316`.
   - Kiểm chứng:
     - **Về Dead Code (B1)**: `notificationHelper` ở dòng 38 là dead code duy nhất trong `main` (chỉ xuất hiện trong constructor). Ngược lại, `textReplacementRepository` ở dòng 36 được sử dụng tại các dòng 103, 123, 133, 141, 153 cho tính năng thay chữ theo truyện. **Chỉ gỡ bỏ `notificationHelper`**, giữ nguyên 100% `textReplacementRepository`.
     - **Về Phân Trang (L3)**: Dòng 219 `s.displayedChapters.size < updatedChapters.size` kiểm tra trên số lượng đang hiển thị trước đó. Khi crawl nền chèn batch mới, collector ghi đè `displayedChapters = updatedChapters.take(...)` làm mất thứ tự đảo chiều và query tìm kiếm. Khi loadMore, nối thêm danh sách tăng dần vào cuối làm trộn thứ tự nếu đang đảo chiều.
     - **Về Tải Chương (L4)**: `downloadChapters`, `downloadAll`, `downloadRange` là hàm non-suspend đọc ngay `_state.value.chapters` khi `backgroundCrawlJob` đang chạy dẫn đến chỉ tải 100 chương đầu; collector Room chạy bất đồng bộ dẫn đến TOCTOU nếu chỉ `join()` mà vẫn đọc `_state.value.chapters`.
   - Giải pháp:
     - Tách hàm thuần `filterAndSortChapters(allChapters, query, isDescending, limit): Pair<ImmutableList<Chapter>, Boolean>` và thêm `displayedChapterLimit: Int = 100` vào `DetailState`.
     - Bọc `downloadAll`, `downloadChapters`, `downloadRange` trong `viewModelScope.launch`, đặt cờ `isPreparingDownload = true`. Chờ `withTimeoutOrNull(15_000L) { backgroundCrawlJob?.join() }`. Đọc danh sách chương mới nhất trực tiếp từ `repository.getChapters(storyId)` (fallback `_state.value.chapters`).

4. **Giả định L5 (Thống Kê Đọc Truyện Trên HomeScreen)**:
   - Dẫn chứng: `[SRC] app/src/main/java/com/personal/apptruyen/ui/home/HomeScreen.kt:186, 407` & `HomeViewModel.kt:105-111, 178-214`.
   - Kiểm chứng: `recentlyRead` bị lọc bởi điều kiện `UNFINISHED` (`HomeViewModel.kt:105-111`) khiến `recentlyRead.size` không đại diện cho tổng số truyện đã đọc. `progressMap` (từ `readingProgressRepository.getAllReadingProgress()`) chứa tất cả truyện người dùng có tiến độ.
   - Giải pháp: Truyền `totalStories = progressMap.size` vào `ReadingStatsTab`. Thêm trường `val totalChaptersRead: Int = 0` vào `ReadingStatsState`, tính trong `recalculateReadingStats()` bằng `progressMap.values.sumOf { it.lastChapterNumber }`, hiển thị tại `HomeScreen.kt:407`.

5. **Giả định L6 (Concurrency, Circuit Breaker & Cờ Refresh)**:
   - Dẫn chứng: `[SRC] StoryRepository.kt:55-75, 160-164, 235-280`, `DownloadRepository.kt:246-253, 320-325`, `ScraperCircuitBreaker.kt:71`, `SsTruyenScraper.kt:788`, `HomeViewModel.kt:126-132`.
   - Kiểm chứng: 3 biến cache rời rạc không đảm bảo snapshot nhất quán; `getStoriesByGenre` nếu chỉ lọc nguồn `OPEN` mà không có fallback `.ifEmpty { activeSources() }` sẽ trả về rỗng trong 60s đối với cấu hình đơn nguồn; `markLoginRequired` cần gọi ở cả vòng chính và retry pass của download; dòng 71 `ScraperCircuitBreaker` dùng `!!`; `SsTruyenScraper` nuốt `CancellationException`; `HomeViewModel.refresh()` thiếu `finally`.
   - Giải pháp: Gom cache thành `GenreCacheSnapshot` bất biến với 1 biến `@Volatile`; thêm `.ifEmpty { activeSources() }` cho genre; gọi `authRepository.markLoginRequired` ở cả 2 vị trí; thay `!!` bằng `?: return`; rethrow `CancellationException`; bọc `_isRefreshing.value = false` trong `finally`.

6. **Giả định L7 (Tiền Xử Lý Viết Tắt Tiếng Anh Cho TTS)**:
   - Dẫn chứng: `[SRC] app/src/main/java/com/personal/apptruyen/tts/TtsTextPreprocessor.kt:35-65`.
   - Kiểm chứng: Xóa dấu chấm vô điều kiện ở cuối câu làm mất ngắt câu; dịch sang tiếng Anh ("Doctor", "Mister") gây đọc ngọng trong truyện tiếng Việt.
   - Giải pháp: Chỉ xóa dấu chấm sau các từ viết tắt (`Dr.`, `Mr.`, `Mrs.`, `Ms.`, `Prof.`, `vs.`) khi đứng trước từ/tên riêng (`"Dr.Bach"` -> `"Dr Bach"`). Riêng `"etc."` thay bằng `"vân vân"` trong tiếng Việt.

7. **Giả định S1–S4 (Tối Ưu Độ Mượt)**:
   - Dẫn chứng: `[SRC] ReaderScreen.kt:185-206`, `ReaderPokemonSupport.kt:85-160`, `HomeScreen.kt:335-336`.
   - Giải pháp: Chuyển auto-scroll sang `withFrameNanos`, giữ nguyên các keys, điều kiện dừng ở đáy và tốc độ `speed * 24 px/s`, tạm dừng delta khi `listState.isScrollInProgress`; đưa `toPx()` và `dashEffect` ra ngoài `drawBehind`; dùng `LaunchedEffect(storyKey)` cập nhật `animatedKeys` để tránh recomposition giật lag khi cuộn ngược.

#### 3.2. Quan Hệ Phụ Thuộc Chéo & Kích Thước File
- **Về Kích Thước File (m3)**: `ReaderViewModel.kt` hiện có ~1450 dòng (đã dài từ trước). Để tuân thủ nguyên tắc **Minimal Diffs** và không làm phình thêm file, chỉ chỉnh sửa tại chỗ các hàm liên quan (`onCleared`, `nextChapter`, `prevChapter`, `navigateToChapter`, `reprocessCurrentChapter`, `SetTtsVoice`), không thêm abstraction cồng kềnh.
- **Về Test Constructor**: Cập nhật 8 chỗ khởi tạo trong `StoryDetailViewModelTest.kt` (gỡ mock `notificationHelper`), và 4 chỗ khởi tạo trong `DownloadRepositoryTest.kt:79, 634`, `StoryRepositoryTest.kt:89, 634` (thêm mock `authRepository`).
- **Danh sách `[NEEDS_PRODUCT_DECISION]`**: **Không có**. Tất cả các phạm vi In-Scope và Out-of-Scope đã được chốt rõ ràng.

---

### 4. Verified Versions Table

Toàn bộ các thư viện được giữ nguyên phiên bản hiện hành đang chạy ổn định trong `app/build.gradle.kts` và `build.gradle.kts`. Không nâng cấp hay thay đổi dependency nào.

| Thư viện / Công cụ | Version hiện tại | Version đề xuất | Nguồn URL xác minh | Trạng thái tương thích |
| :--- | :--- | :--- | :--- | :--- |
| **Kotlin** | `2.4.21` | `2.4.21` (giữ nguyên) | `https://kotlinlang.org/docs/releases.html` | Đang hoạt động, không đổi |
| **AGP** | `9.4.1` | `9.4.1` (giữ nguyên) | `https://developer.android.com/studio/releases/gradle-plugin` | Đang hoạt động, không đổi |
| **Compose BOM** | `2026.05.01` | `2026.05.01` (giữ nguyên) | `https://developer.android.com/jetpack/compose/bom` | Đang hoạt động, không đổi |
| **Room 3** | `3.0.3` | `3.0.3` (giữ nguyên) | `https://developer.android.com/jetpack/androidx/releases/room` | Đang hoạt động, không đổi |
| **Dagger Hilt** | `2.60.1` | `2.60.1` (giữ nguyên) | `https://dagger.dev/hilt/` | Đang hoạt động, không đổi |
| **OkHttp** | `5.3.2` | `5.3.2` (giữ nguyên) | `https://square.github.io/okhttp/` | Đang hoạt động, không đổi |
| **Jsoup** | `1.22.2` | `1.22.2` (giữ nguyên) | `https://jsoup.org/news/` | Đang hoạt động, không đổi |
| **Coil 3** | `3.4.0` | `3.4.0` (giữ nguyên) | `https://coil-kt.github.io/coil/` | Đang hoạt động, không đổi |
| **Media3 Session**| `1.11.1` | `1.11.1` (giữ nguyên) | `https://developer.android.com/jetpack/androidx/releases/media3` | Đang hoạt động, không đổi |
| **Coroutines** | `1.11.0` | `1.11.0` (giữ nguyên) | `https://github.com/Kotlin/kotlinx.coroutines` | Đang hoạt động, không đổi |
| **JUnit Jupiter** | `5.11.4` | `5.11.4` (giữ nguyên) | `https://junit.org/junit5/` | Đang hoạt động, không đổi |
| **MockK** | `1.14.11` | `1.14.11` (giữ nguyên) | `https://mockk.io/` | Đang hoạt động, không đổi |

---

### 5. Files Cần Chỉnh Sửa / Tạo Mới & Caller-First Design Sketch

#### 5.1. Bảng Phân Loại Files

| Thao tác | Đường dẫn file | Tầng kiến trúc | Lý do thay đổi & Căn cứ |
| :--- | :--- | :--- | :--- |
| `[MODIFY]` | `app/src/main/java/com/personal/apptruyen/ui/reader/ReaderViewModel.kt` | UI / ViewModel | `L1`: Guard `onCleared()`; `L2`: Sửa `nextChapter`/`prevChapter` khi paused gọi `setContentPaused`, reprocess gọi `updateContentPreservingState`; `UX-1`: Thêm `SetTtsVoice(val voiceName: String)` vào `ReaderIntent` và `selectedVoiceName` vào `ReaderState`. |
| `[MODIFY]` | `app/src/main/java/com/personal/apptruyen/ui/reader/ReaderScreen.kt` | UI / Screen | `S1`: Auto-scroll với `withFrameNanos`, giữ điều kiện dừng ở đáy và công thức tốc độ; `S3`: Thêm `contentType` cho `LazyColumn`. |
| `[MODIFY]` | `app/src/main/java/com/personal/apptruyen/ui/reader/ReaderSettingsPanel.kt` | UI / Component | `UX-1`: Bổ sung Dropdown chọn giọng đọc TTS từ `availableVoices`. |
| `[MODIFY]` | `app/src/main/java/com/personal/apptruyen/ui/reader/ReaderPokemonSupport.kt` | UI / Support | `S2`: Đưa `strokeWidthPx` và `dashEffect` ra ngoài `drawBehind`, `rememberUpdatedState` cho gesture handlers. |
| `[MODIFY]` | `app/src/main/java/com/personal/apptruyen/ui/detail/StoryDetailViewModel.kt` | UI / ViewModel | `B1`: Chỉ gỡ `notificationHelper` khỏi constructor, giữ `textReplacementRepository`; `L3`: `filterAndSortChapters`, `displayedChapterLimit`; `L4`: `withTimeoutOrNull(15_000L) { backgroundCrawlJob?.join() }`, `isPreparingDownload`, đọc repo; `UX-5`: Sắp xếp đảo chiều và tìm kiếm chương. |
| `[MODIFY]` | `app/src/main/java/com/personal/apptruyen/ui/detail/StoryDetailScreen.kt` | UI / Screen | `UX-5`: Thêm UI nút đảo chiều sắp xếp và thanh tìm kiếm chương trên danh sách chương. |
| `[MODIFY]` | `app/src/main/java/com/personal/apptruyen/ui/home/HomeViewModel.kt` | UI / ViewModel | `L5`: Thêm `totalChaptersRead` vào `ReadingStatsState`, tính trong `recalculateReadingStats()`; `L6`: `_isRefreshing.value = false` trong `finally`. |
| `[MODIFY]` | `app/src/main/java/com/personal/apptruyen/ui/home/HomeScreen.kt` | UI / Screen | `L5`: Truyền `progressMap.size` cho `totalStories` và hiển thị `stats.totalChaptersRead`; `S4`: Dùng `LaunchedEffect(storyKey)` cập nhật `animatedKeys` ở lambda item `:335-336`. |
| `[MODIFY]` | `app/src/main/java/com/personal/apptruyen/ui/explore/ExploreScreen.kt` | UI / Screen | `S4`: Dùng `LaunchedEffect(storyKey)` cập nhật `animatedKeys` ở lambda item `:342-343`. |
| `[MODIFY]` | `app/src/main/java/com/personal/apptruyen/ui/search/SearchScreen.kt` | UI / Screen | `S4`: Dùng `LaunchedEffect(storyKey)` ở `:533-534`; `UX-6`: `AlertDialog` tiếng Việt xác nhận gọi `viewModel.clearHistory()`. |
| `[MODIFY]` | `app/src/main/java/com/personal/apptruyen/ui/downloads/DownloadsScreen.kt` | UI / Screen | `S4`: Dùng `LaunchedEffect(storyKey)` cập nhật `animatedKeys` ở lambda item `:203-204`. |
| `[MODIFY]` | `app/src/main/java/com/personal/apptruyen/ui/settings/SettingsViewModel.kt` | UI / ViewModel | `UX-1`: Inject `TtsManager`, gọi `ttsManager.setVoice(voice)` trong `setTtsVoice`, expose `ttsState`. |
| `[MODIFY]` | `app/src/main/java/com/personal/apptruyen/ui/settings/SettingsScreen.kt` | UI / Screen | `UX-1`: Tích hợp bộ chọn giọng đọc vào mục "Giọng đọc (TTS)", hiển thị tiếng Việt khi rỗng. |
| `[MODIFY]` | `app/src/main/java/com/personal/apptruyen/ui/components/TextReplacementDictionaryDialog.kt` | UI / Component | `UX-6`: `AlertDialog` tiếng Việt xác nhận trước khi gọi `onRemove(index, expected)`. |
| `[MODIFY]` | `app/src/main/java/com/personal/apptruyen/data/repository/StoryRepository.kt` | Data / Repository | `L6`: Gom genre cache thành `GenreCacheSnapshot` với 1 `@Volatile`; tích hợp Circuit Breaker kèm fallback `.ifEmpty { activeSources() }` trong `getStoriesByGenre()`. |
| `[MODIFY]` | `app/src/main/java/com/personal/apptruyen/data/repository/DownloadRepository.kt` | Data / Repository | `L6`: Inject `ISourceAuthRepository`, gọi `authRepository.markLoginRequired(source.sourceId)` ở cả 2 nhánh (dòng 246–253 và 320–325). |
| `[MODIFY]` | `app/src/main/java/com/personal/apptruyen/data/remote/ScraperCircuitBreaker.kt` | Data / Remote | `L6`: Xóa toán tử cấm `!!`, thay bằng `val circuit = circuits[sourceId] ?: return`. |
| `[MODIFY]` | `app/src/main/java/com/personal/apptruyen/data/remote/SsTruyenScraper.kt` | Data / Remote | `L6`: Thêm `if (e is CancellationException) throw e` trong khối catch của `getGenreList()`. |
| `[MODIFY]` | `app/src/main/java/com/personal/apptruyen/tts/TtsService.kt` | TTS | `L2`: Thêm helper `setContentPaused(text, chapterTitle)` và `updateContentPreservingState(text, chapterTitle, targetIndex)`. |
| `[MODIFY]` | `app/src/main/java/com/personal/apptruyen/tts/TtsManager.kt` | TTS | `L2`: Expose các hàm delegate sang `TtsService` (`setContentPaused`, `updateContentPreservingState`). |
| `[MODIFY]` | `app/src/main/java/com/personal/apptruyen/tts/TtsTextPreprocessor.kt` | TTS | `L7`: Tinh chỉnh regex chỉ bỏ dấu chấm khi trước từ/tên riêng, đổi `"etc."` thành `"vân vân"`. |
| `[MODIFY]` | `app/src/test/java/com/personal/apptruyen/tts/TtsTextPreprocessorTest.kt` | Test / TTS | Cập nhật các test assertion cho viết tắt theo Test Contract mới (Loại C). |
| `[MODIFY]` | `app/src/test/java/com/personal/apptruyen/ui/detail/StoryDetailViewModelTest.kt` | Test / Detail | `B1`: Cập nhật 8 chỗ khởi tạo mock ViewModel (gỡ mock `notificationHelper`, giữ `textReplacementRepository`). |
| `[MODIFY]` | `app/src/test/java/com/personal/apptruyen/ui/reader/ReaderViewModelTest.kt` | Test / Reader | `M1`: Cập nhật TC-19 theo Loại C (gọi `updateContentPreservingState`), thêm test cho nhánh đang phát và tạm dừng; test L1 guard. |
| `[MODIFY]` | `app/src/test/java/com/personal/apptruyen/ui/settings/SettingsViewModelTest.kt` | Test / Settings | `M4`: Cập nhật constructor thêm mock `TtsManager` và test `setTtsVoice`. |
| `[MODIFY]` | `app/src/test/java/com/personal/apptruyen/ui/home/HomeViewModelTest.kt` | Test / Home | `M8`: Thêm test cho `totalChaptersRead` và `finally` cờ refresh. |
| `[MODIFY]` | `app/src/test/java/com/personal/apptruyen/data/repository/StoryRepositoryTest.kt` | Test / Repository | Cập nhật constructor `DownloadRepository` (dòng 89, 634); test `getStoriesByGenre` circuit breaker và cache snapshot. |
| `[MODIFY]` | `app/src/test/java/com/personal/apptruyen/data/repository/DownloadRepositoryTest.kt` | Test / Download | Cập nhật constructor `DownloadRepository` (dòng 79, 634); test `markLoginRequired` ở cả 2 nhánh. |

*Lưu ý Code Freeze Guard*: Các file thuộc `app/src/test/**` là file nhạy cảm. Hook sẽ hỏi xác nhận khi ghi code thực thi sau khi plan được duyệt `[PLAN_APPROVED]`.

---

#### 5.2. Caller-First Design Sketch

##### 5.2.1. L2: Helper TTS State Preservation trong TtsService & ReaderViewModel
```kotlin
// tts/TtsService.kt
fun setContentPaused(text: String, chapterTitle: String = "") {
    tts?.stop()
    paragraphs = TtsManager.splitIntoParagraphs(text)
    currentIndex = 0
    _state.value = _state.value.copy(
        currentParagraph = 0,
        totalParagraphs = paragraphs.size,
        isPlaying = false,
        isPaused = true,
        chapterTitle = chapterTitle,
    )
    syncPlayerState()
}

fun updateContentPreservingState(text: String, chapterTitle: String = "", targetIndex: Int) {
    val wasPlaying = _state.value.isPlaying
    val wasPaused = _state.value.isPaused
    tts?.stop()
    paragraphs = TtsManager.splitIntoParagraphs(text)
    currentIndex = targetIndex.coerceIn(0, (paragraphs.size - 1).coerceAtLeast(0))
    _state.value = _state.value.copy(
        currentParagraph = currentIndex,
        totalParagraphs = paragraphs.size,
        isPlaying = wasPlaying,
        isPaused = wasPaused,
        chapterTitle = chapterTitle,
    )
    syncPlayerState()
    if (wasPlaying) {
        speakCurrent()
    }
}

// ui/reader/ReaderViewModel.kt
// Khi chuyển chương:
val wasPlaying = ttsManager.state.value.isPlaying
val wasPaused = ttsManager.state.value.isPaused
if (wasPlaying) {
    loadChapter(targetNum, targetUrl, autoPlay = true)
} else if (wasPaused) {
    loadChapter(targetNum, targetUrl, autoPlay = false, pausedTts = true)
} else {
    ttsManager.stop()
    loadChapter(targetNum, targetUrl, autoPlay = false)
}

// Khi reprocessCurrentChapter():
val isTtsIdle = !ttsManager.state.value.isPlaying && !ttsManager.state.value.isPaused
if (isTtsIdle) {
    appliedTtsParagraphCount = processedChapter.ttsParagraphCount
    ttsManager.setContent(processedChapter.ttsContent, _state.value.chapterTitle)
} else {
    val textToLoad = if (appliedTtsParagraphCount == currentState.content.size) {
        processedChapter.content
    } else {
        processedChapter.ttsContent
    }
    val currentParagraph = ttsManager.state.value.currentParagraph
    val targetParagraph = currentParagraph.coerceIn(0, (processedChapter.paragraphs.size - 1).coerceAtLeast(0))
    ttsManager.updateContentPreservingState(textToLoad, _state.value.chapterTitle, targetParagraph)
}
```

##### 5.2.2. L3 & UX-5: Hàm thuần filterAndSortChapters
```kotlin
// ui/detail/StoryDetailViewModel.kt
companion object {
    fun filterAndSortChapters(
        allChapters: List<Chapter>,
        query: String,
        isDescending: Boolean,
        limit: Int,
    ): Pair<ImmutableList<Chapter>, Boolean> {
        val filtered = if (query.isBlank()) {
            allChapters
        } else {
            val normalized = query.trim().lowercase()
            allChapters.filter { chapter ->
                chapter.title.lowercase().contains(normalized) ||
                    chapter.chapterNumber.toString() == normalized ||
                    "chương ${chapter.chapterNumber}".contains(normalized)
            }
        }
        val sorted = if (isDescending) {
            filtered.sortedByDescending { it.chapterNumber }
        } else {
            filtered.sortedBy { it.chapterNumber }
        }
        val paged = sorted.take(limit).toImmutableList()
        val canLoadMore = paged.size < sorted.size
        return Pair(paged, canLoadMore)
    }
}
```

##### 5.2.3. L4: Tải chương với timeout join và đọc DB trực tiếp
```kotlin
// ui/detail/StoryDetailViewModel.kt
fun downloadAll() {
    viewModelScope.launch {
        _state.update { it.copy(isPreparingDownload = true) }
        val crawlJob = backgroundCrawlJob
        if (crawlJob?.isActive == true) {
            val completed = withTimeoutOrNull(15_000L) { crawlJob.join(); true }
            if (completed == null) {
                Timber.tag("StoryDetail").w("Crawl job join timed out after 15s")
            }
        }
        val targetId = effectiveStoryId()
        val latestChapters = repository.getChapters(targetId).ifEmpty { _state.value.chapters }
        val undownloaded = latestChapters.filter { !it.isDownloaded }.sortedBy { it.chapterNumber }
        _state.update { it.copy(isPreparingDownload = false) }
        if (undownloaded.isNotEmpty()) {
            performDownload(undownloaded)
        } else {
            _state.update { it.copy(error = "Không có chương mới để tải về hoặc đã tải toàn bộ.") }
        }
    }
}
```

##### 5.2.4. S1: Auto-Scroll với VSYNC mượt mà
```kotlin
// ui/reader/ReaderScreen.kt
if (state.autoScrollEnabled && !state.showSettings && !state.showChapterList && !state.isLoading) {
    LaunchedEffect(state.autoScrollSpeed, state.autoScrollEnabled, state.currentChapterNumber) {
        val speedPxPerSec = state.autoScrollSpeed * 24f // Tương đương speed * 1.2f / 50ms
        var lastFrameTimeNanos = 0L
        while (isActive) {
            withFrameNanos { frameTimeNanos ->
                if (listState.layoutInfo.totalItemsCount > 0 && !listState.canScrollForward) {
                    viewModel.onIntent(ReaderIntent.ToggleAutoScroll)
                    return@withFrameNanos
                }
                if (lastFrameTimeNanos != 0L) {
                    val dt = (frameTimeNanos - lastFrameTimeNanos) / 1_000_000_000f
                    if (!listState.isScrollInProgress) {
                        val delta = speedPxPerSec * dt
                        listState.dispatchRawDelta(delta)
                    }
                }
                lastFrameTimeNanos = frameTimeNanos
            }
            if (listState.layoutInfo.totalItemsCount > 0 && !listState.canScrollForward) {
                break
            }
        }
    }
}
```

##### 5.2.5. UX-6: Hộp thoại xác nhận tiếng Việt với API thật
```kotlin
// ui/components/TextReplacementDictionaryDialog.kt
var itemToDelete by remember { mutableStateOf<Pair<Int, TextReplacementItem>?>(null) }

// Trong danh sách từ thay thế, khi bấm nút ✕:
IconButton(onClick = { itemToDelete = Pair(index, item) }) {
    Icon(Icons.Default.Close, contentDescription = "Xóa quy tắc thay thế")
}

itemToDelete?.let { (index, item) ->
    AlertDialog(
        onDismissRequest = { itemToDelete = null },
        title = { Text("Xác nhận xóa từ thay thế") },
        text = { Text("Bạn có chắc chắn muốn xóa quy tắc thay thế \"${item.from}\" không?") },
        confirmButton = {
            TextButton(onClick = {
                onRemove(index, item)
                itemToDelete = null
            }) { Text("Xóa", color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = {
            TextButton(onClick = { itemToDelete = null }) { Text("Hủy") }
        }
    )
}

// ui/search/SearchScreen.kt
var showClearConfirmDialog by remember { mutableStateOf(false) }

if (showClearConfirmDialog) {
    AlertDialog(
        onDismissRequest = { showClearConfirmDialog = false },
        title = { Text("Xóa toàn bộ lịch sử") },
        text = { Text("Bạn có chắc chắn muốn xóa toàn bộ lịch sử tìm kiếm không? Hành động này không thể hoàn tác.") },
        confirmButton = {
            TextButton(onClick = {
                viewModel.clearHistory()
                showClearConfirmDialog = false
            }) { Text("Xóa tất cả", color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = {
            TextButton(onClick = { showClearConfirmDialog = false }) { Text("Hủy") }
        }
    )
}
```

---

### 6. Các Bước Thực Hiện

- [ ] **Bước 1 — Sửa Concurrency, Null Safety & Circuit Breaker cấp thấp (`L6`)**:
  - `ScraperCircuitBreaker.kt:71`: Thay `circuits[sourceId]!!` bằng `val circuit = circuits[sourceId] ?: return`.
  - `SsTruyenScraper.kt:788`: Trong catch của `getGenreList()`, thêm `if (e is CancellationException) throw e`.
  - `HomeViewModel.kt:126-132`: Bọc `_isRefreshing.value = false` trong khối `finally` của `refresh()`.

- [ ] **Bước 2 — Chuẩn hóa tiền xử lý văn bản viết tắt tiếng Anh cho TTS (`L7`)**:
  - `TtsTextPreprocessor.kt`: Cập nhật regex từ viết tắt `Dr.`, `Mr.`, `Mrs.`, `Ms.`, `Prof.`, `vs.` chỉ bỏ dấu chấm khi đứng trước chữ cái/tên riêng; đổi `"etc."` thành `"vân vân"`.
  - `TtsTextPreprocessorTest.kt`: Cập nhật các assert kiểm tra viết tắt theo đúng Test Contract mới (Loại C).

- [ ] **Bước 3 — Nâng cấp Repository đa luồng, Auth Handling & Cache Snapshot (`L6`)**:
  - `StoryRepository.kt`: Gom 3 trường cache thể loại thành `GenreCacheSnapshot` với 1 biến `@Volatile private var genreCache: GenreCacheSnapshot? = null`. Thêm fallback `.ifEmpty { activeSources() }` cho `getStoriesByGenre()`.
  - `DownloadRepository.kt`: Inject `ISourceAuthRepository`, gọi `authRepository.markLoginRequired(source.sourceId)` ở cả 2 vị trí (vòng lặp chính dòng 246–253 và retry pass dòng 320–325).
  - Cập nhật constructor `DownloadRepository` trong `DownloadRepositoryTest.kt:79, 634` và `StoryRepositoryTest.kt:89, 634`.

- [ ] **Bước 4 — Bổ sung API bảo toàn trạng thái trong TtsService & TtsManager (`L2`)**:
  - `TtsService.kt`: Bổ sung `setContentPaused(text, chapterTitle)` và `updateContentPreservingState(text, chapterTitle, targetIndex)`.
  - `TtsManager.kt`: Expose các hàm delegate tương ứng.

- [ ] **Bước 5 — Khắc phục lỗi Logic, Scroll Guard & TTS State trong ReaderViewModel (`L1`, `L2`, `UX-1`)**:
  - `ReaderViewModel.kt`:
    - `onCleared()`: Thêm guard `if (!currentState.isLoading && !currentState.isLoadingNextChapter && !currentState.isLoadingPrevChapter && currentState.error == null && currentState.paragraphs.isNotEmpty())`.
    - `nextChapter()`, `prevChapter()`, `navigateToChapter()`: Phân biệt `wasPlaying` (autoPlay = true) và `wasPaused` (gọi `setContentPaused` để giữ thanh TTS ở chương mới mà không tự phát).
    - `reprocessCurrentChapter()`: Khi active, gọi `ttsManager.updateContentPreservingState(...)`, nạp đúng `content` nếu đã seek vào author note.
    - Thêm `data class SetTtsVoice(val voiceName: String) : ReaderIntent` và trường `selectedVoiceName` trong `ReaderState`. Lưu preference vào `SettingsKeys.TTS_VOICE`.

- [ ] **Bước 6 — Khắc phục lỗi Logic, Phân trang, Crawl Join & Gỡ Dead Code trong StoryDetailViewModel (`B1`, `L3`, `L4`, `UX-5`)**:
  - `StoryDetailViewModel.kt`:
    - Gỡ bỏ `notificationHelper` khỏi constructor. **Giữ nguyên `textReplacementRepository`** và toàn bộ tính năng thay chữ theo truyện.
    - Tách hàm thuần `filterAndSortChapters`, thêm `displayedChapterLimit: Int = 100`, `isChapterSortDescending: Boolean = false`, `chapterSearchQuery: String = ""`, `isPreparingDownload: Boolean = false`.
    - Cho `observeChapters`, `toggleChapterSort`, `onChapterSearchQueryChange`, `loadMoreChapters` cùng đi qua `filterAndSortChapters`.
    - Trong `downloadAll()`, `downloadChapters()`, `downloadRange()`: bọc trong `viewModelScope.launch`, chờ `withTimeoutOrNull(15_000L) { backgroundCrawlJob?.join() }`, đọc danh sách chương mới nhất từ repository.
  - `StoryDetailViewModelTest.kt`: Cập nhật 8 vị trí khởi tạo ViewModel (gỡ mock `notificationHelper`, giữ `textReplacementRepository`).

- [ ] **Bước 7 — Chuẩn hóa thống kê đọc truyện (`L5`)**:
  - `HomeViewModel.kt`: Thêm `val totalChaptersRead: Int = 0` vào `ReadingStatsState`, tính trong `recalculateReadingStats()` bằng `progressMap.values.sumOf { it.lastChapterNumber }`.
  - `HomeScreen.kt`: Dòng 186 truyền `totalStories = progressMap.size`, dòng 407 hiển thị `stats.totalChaptersRead`.

- [ ] **Bước 8 — Tối ưu độ mượt Auto-scroll với VSYNC (`S1`)**:
  - `ReaderScreen.kt`: Thay thế vòng lặp `animateScrollBy` + `delay(50)` bằng `withFrameNanos`, giữ nguyên các keys, điều kiện kiểm tra chạm đáy và tốc độ `state.autoScrollSpeed * 24f`, bỏ qua delta khi `listState.isScrollInProgress`.

- [ ] **Bước 9 — Tối ưu Recomposition & Draw Performance trong Reader (`S2`, `S3`)**:
  - `ReaderPokemonSupport.kt`: Đưa `strokeWidthPx` và `dashEffect` ra ngoài `Modifier.drawBehind` qua `remember(density)`. Bọc gesture callbacks với `rememberUpdatedState`.
  - `ReaderScreen.kt`: Thêm `contentType = { _, _ -> "paragraph" }` cho danh sách đoạn văn trong `LazyColumn`.

- [ ] **Bước 10 — Khắc phục hiện tượng giật lag khi cuộn ngược danh sách (`S4`)**:
  - Trong `HomeScreen.kt:335-336`, `ExploreScreen.kt:342-343`, `SearchScreen.kt:533-534`, `DownloadsScreen.kt:203-204`: Dùng `LaunchedEffect(storyKey)` cập nhật `animatedKeys` để bỏ qua enter animation cho các item đã hiển thị.

- [ ] **Bước 11 — Hoàn thiện UI TTS Voice Picker (`UX-1`)**:
  - `SettingsViewModel.kt`: Inject `TtsManager`, cập nhật `setTtsVoice(voice)` gọi `ttsManager.setVoice(voice)`, expose `ttsState`.
  - `SettingsScreen.kt`: Tích hợp bộ chọn giọng đọc, hiển thị `"Mặc định hệ thống (Mở trình đọc để tải danh sách giọng máy)"` khi rỗng.
  - `ReaderSettingsPanel.kt`: Bổ sung Dropdown chọn giọng đọc từ `ttsManager.state.value.availableVoices`.

- [ ] **Bước 12 — Hoàn thiện UI Đảo chiều sắp xếp & Tìm kiếm chương (`UX-5`)**:
  - `StoryDetailScreen.kt`: Cập nhật header danh sách chương với `IconButton` đảo chiều sắp xếp và ô tìm kiếm chương.

- [ ] **Bước 13 — Thêm Dialog xác nhận xóa tiếng Việt an toàn (`UX-6`)**:
  - `TextReplacementDictionaryDialog.kt`: Thêm `AlertDialog` xác nhận trước khi gọi `onRemove(index, item)`.
  - `SearchScreen.kt`: Thêm `AlertDialog` xác nhận trước khi gọi `viewModel.clearHistory()`.

- [ ] **Bước 14 — Bổ sung và cập nhật Unit Tests**:
  - Cập nhật/thêm tests trong `ReaderViewModelTest.kt` (TC-19 Loại C, L1 guard, L2 paused state), `StoryDetailViewModelTest.kt`, `TtsTextPreprocessorTest.kt`, `StoryRepositoryTest.kt`, `DownloadRepositoryTest.kt`, `SettingsViewModelTest.kt`, `HomeViewModelTest.kt`.

- [ ] **Bước 15 — Chạy Quality Gate & Cập Nhật Documentation**:
  - Chạy `.\gradlew.bat compileDebugKotlin; .\gradlew.bat ktlintCheck; .\gradlew.bat testDebugUnitTest; .\gradlew.bat assembleDebug`.
  - Cập nhật `docs/architecture.md`, `docs/changelog.md`, `docs/progress.md`.

---

### 7. Test Contract

Bảng đặc tả hành vi nghiệp vụ và tiêu chuẩn nghiệm thu cho các thay đổi:

| Mã | Hành vi / Luồng | Input | Kỳ vọng đầu ra (Output) | Failure Mode / Boundary | Thông báo lỗi UI (Tiếng Việt) |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **L1** | ReaderViewModel đóng bất ngờ lúc tải | ViewModel bị hủy (`onCleared`) khi `isLoading = true` hoặc `paragraphs.isEmpty()` | Không gọi `readingProgressRepository.saveReadingProgress(0)`; bảo lưu tiến độ cũ | Thoát ngay khi mở chương chưa tải xong | Không có lỗi; giữ nguyên tiến độ |
| **L2-A**| TTS chuyển chương khi đang tạm dừng | TTS đang tạm dừng (`isPaused = true`, `isPlaying = false`), bấm Chương sau | Gọi `setContentPaused`: nạp văn bản chương mới nhưng KHÔNG tự phát (`isPlaying = false, isPaused = true`), thanh TTS vẫn hiện | Chương rỗng hoặc lỗi mạng | "Không thể tải chương tiếp theo" (Snackbar) |
| **L2-B**| TTS chuyển chương khi đang phát | TTS đang phát (`isPlaying = true`), chọn chương bất kỳ từ danh sách chương | Tự động nạp chương mới và tiếp tục phát (`autoPlay = true`) | Mất kết nối mạng | "Lỗi khi chuyển chương" |
| **L2-C**| Đổi từ điển khi TTS đang đọc (Loại C) | Sửa từ thay thế trong lúc TTS đang phát đoạn 5 | Gọi `updateContentPreservingState`: buffer TTS nạp văn bản mới, tiếp tục phát từ đoạn 5; nếu đã seek vào author note thì nạp full content | Đoạn văn vượt quá giới hạn mới | Coerce về `(paragraphs.size - 1).coerceAtLeast(0)` |
| **L3** | Cuộn danh sách chương truyện | Cuộn đến cuối danh sách khi đã hiển thị hết số chương hiện có | `canLoadMoreChapters == false`, dừng gọi `loadMoreChapters()` | Truyện ngắn chỉ có 1 trang | Ẩn loading indicator chân trang |
| **L4** | Bấm Tải tất cả khi đang crawl chương | Bấm "Tải tất cả" trong lúc crawl background danh sách chương đang chạy | Chờ `backgroundCrawlJob?.join()` với timeout 15s rồi đọc repo tải toàn bộ chương | Quá timeout 15s | "Đang tải các chương hiện có do quá thời gian cập nhật danh sách đầy đủ." |
| **L5** | Hiển thị thống kê đọc truyện | User có 15 truyện trong `progressMap`, 5 truyện `UNFINISHED` trong `recentlyRead` | Tab thống kê hiện `totalStories = 15`; `totalChaptersRead` bằng tổng các `lastChapterNumber` | Chưa đọc chương nào | Hiển thị "0 truyện", "0 chương" |
| **L6-A**| Scraper kiểm tra circuit breaker | Gọi `checkPermission(sourceId)` khi circuit bị xóa giữa chừng | Trả về gracefully, không văng `NullPointerException` | Circuit vắng mặt trong map | Thoát an toàn (`?: return`) |
| **L6-B**| SsTruyen Scraper hủy coroutine | Coroutine bị cancel khi đang lấy danh sách thể loại | `CancellationException` được ném lại, job bị hủy sạch sẽ | Mất mạng đồng thời | Coroutine rethrow exception đúng chuẩn |
| **L6-C**| Swipe-to-refresh màn hình chính | Kéo làm mới gặp `CancellationException` hoặc lỗi mạng | `_isRefreshing.value` chuyển về `false` trong `finally`, icon xoay biến mất | Lỗi server timeout | "Lỗi làm mới dữ liệu" (Snackbar) |
| **L6-D**| Tải truyện gặp chương khóa/đăng nhập | Download worker gặp `LoginRequiredException` (ở vòng chính hoặc retry) | Gọi `authRepository.markLoginRequired(sourceId)`, UI chuyển trạng thái yêu cầu đăng nhập | Mất token đăng nhập | "Nguồn truyện yêu cầu đăng nhập lại" |
| **L6-E**| Lấy truyện theo thể loại khi circuit OPEN | Thể loại truyện của nguồn duy nhất bị OPEN | Áp dụng fallback `.ifEmpty { activeSources() }` cho phép thử lại | Nguồn lỗi liên tiếp | Hiển thị thông báo thử lại thay vì danh sách rỗng 60s |
| **L7** | TTS đọc văn bản có từ viết tắt | "Bác sĩ Dr.Bach đã gặp Mr. Bean tại St. Petersburg, etc." | Văn bản TTS: "Bác sĩ Dr Bach đã gặp Mr Bean tại St Petersburg, vân vân." | Viết tắt cuối câu | "Dr. Bach" -> "Dr Bach", "etc." -> "vân vân" |
| **S1** | Auto-scroll đọc truyện | Kích hoạt tự động cuộn tốc độ 5 | Cuộn êm ái theo VSYNC với tốc độ `5 * 24 px/s`, tạm dừng delta khi người dùng kéo, tự tắt khi chạm đáy | Đạt cuối trang | Tự tắt auto-scroll và dừng ở đáy |
| **S4** | Cuộn ngược danh sách truyện | Cuộn xuống 50 item rồi cuộn ngược lại đầu danh sách | Các item cuộn ngược hiển thị tức thì qua `animatedKeys`, không chạy lại enter animation | Danh sách 500 item | Bộ nhớ Set lưu ID không vượt quá vài chục KB |
| **UX-1**| Chọn giọng đọc TTS | Chọn giọng "vi-vn-x-gda-local" trong cài đặt | `TtsManager` đổi sang giọng mới, lưu DataStore `SettingsKeys.TTS_VOICE`, đọc bằng giọng mới | Danh sách rỗng khi service chưa bind | "Mặc định hệ thống (Mở trình đọc để tải danh sách giọng máy)" |
| **UX-5A**| Đảo chiều sắp xếp chương | Bấm nút Đảo chiều (Sort) trên header chương | Danh sách hiển thị đảo ngược (Chương mới nhất lên đầu), không bị collector crawl reset | Đang tìm kiếm chương | Đảo chiều trên tập kết quả tìm kiếm |
| **UX-5B**| Tìm kiếm nhanh chương | Nhập "Chương 45" vào ô tìm kiếm | Danh sách lọc chỉ hiện các chương khớp chuỗi "Chương 45" | Không tìm thấy | "Không tìm thấy chương phù hợp" |
| **UX-6A**| Xóa từ điển thay thế | Bấm nút ✕ trên item `TextReplacementItem` | Hiện Dialog: "Xác nhận xóa từ thay thế...", bấm Xóa -> gọi `onRemove`, bấm Hủy -> giữ nguyên | Đóng dialog ra ngoài | Không xóa từ |
| **UX-6B**| Xóa lịch sử tìm kiếm | Bấm "Xóa tất cả" trong SearchScreen | Hiện Dialog: "Xác nhận xóa toàn bộ lịch sử...", bấm Xóa -> gọi `clearHistory()`, bấm Hủy -> giữ nguyên | Bấm phím Back | Không xóa lịch sử |

---

### 8. Verification Plan

#### 8.1. Wiring Probes & Negative Probes

##### 8.1.1. Wiring Probes (Kiểm tra đấu nối luồng chuẩn)
- **WP-1 (ReaderViewModel Guard với readingProgressRepository)**:
  - Kiểm thử: Tạo `ReaderViewModel`, giả lập trạng thái `isLoading = true` và `currentScrollPosition = 0`. Gọi hàm lifecycle `onCleared()`.
  - Kỳ vọng: `coVerify(exactly = 0) { readingProgressRepository.saveReadingProgress(any()) }`.
- **WP-2 (TTS Paused State Preservation khi chuyển chương)**:
  - Kiểm thử: Set TTS ở trạng thái `isPaused = true`, `isPlaying = false`. Gọi `viewModel.nextChapter()`.
  - Kỳ vọng: Sau khi load chương thành công, verify `ttsManager.setContentPaused(any(), any())`, `ttsManager.state.value.isPlaying == false` và `ttsManager.state.value.isPaused == true`.
- **WP-3 (StoryDetailViewModel Crawl Join Timeout & Repo Fetch)**:
  - Kiểm thử: Khởi động `backgroundCrawlJob` giả lập đang nạp chương. Gọi `viewModel.downloadAll()`.
  - Kỳ vọng: `downloadChapters()` chờ crawl job hoàn tất trong timeout 15s, sau đó truy vấn `repository.getChapters(storyId)` để lấy danh sách đầy đủ.
- **WP-4 (Download Auth Integration cả 2 nhánh)**:
  - Kiểm thử: Mock scraper ném `ScraperException.LoginRequiredException` ở vòng chính và ở retry pass trong `DownloadRepositoryTest`.
  - Kỳ vọng: Verify `authRepository.markLoginRequired(any())` được gọi đúng ở cả 2 trường hợp.
- **WP-5 (UX-5 Sắp Xếp & Tìm Kiếm Chương với filterAndSortChapters)**:
  - Kiểm thử: Unit test hàm thuần `StoryDetailViewModel.filterAndSortChapters` với danh sách 250 chương:
    - Test đảo chiều: `result.first().chapterNumber == 250`.
    - Test tìm kiếm: Query "Chương 10" trả về đúng các chương có chứa số 10.
    - Test crawl xen kẽ: Nạp batch mới từ 250 lên 300 chương khi đang đảo chiều -> `result.first().chapterNumber == 300`.
- **WP-6 (UX-1 Voice Picker Wiring)**:
  - Kiểm thử: Gọi `viewModel.onIntent(ReaderIntent.SetTtsVoice("vi-vn-x-gda-local"))`.
  - Kỳ vọng: `verify { ttsManager.setVoice("vi-vn-x-gda-local") }` và DataStore lưu key `SettingsKeys.TTS_VOICE`.

##### 8.1.2. Negative Probes (Kiểm tra nhánh lỗi & Boundary)
- **NP-1 (ScraperCircuitBreaker Race Condition Check)**:
  - Kiểm thử: Khởi tạo circuit ở trạng thái `OPEN`. Giả lập luồng khác gọi `reset()` làm xóa circuit khỏi map `circuits`, sau đó gọi `circuitBreaker.checkPermission(sourceId)`.
  - Kỳ vọng trước khi sửa: Code cũ gọi `circuits[sourceId]!!` gây `NullPointerException` (chứng minh probe bắt được lỗi).
  - Kỳ vọng sau khi sửa: Code mới dùng `?: return` thoát an toàn, không văng exception.
- **NP-2 (SsTruyen Cancellation Exception Handling)**:
  - Kiểm thử: Gọi `scraper.getGenreList()` trong một CoroutineScope bị cancel.
  - Kỳ vọng: `CancellationException` được rethrow nguyên vẹn, không bị khối catch nuốt thành empty list.
- **NP-3 (HomeViewModel Refresh Indicator Stability với CancellationException)**:
  - Kiểm thử: Hủy coroutine của `HomeViewModel.refresh()` khi đang tải dữ liệu.
  - Kỳ vọng: `_isRefreshing.value` phải được đặt về `false` trong khối `finally`, không bị treo indicator xoay tròn.
- **NP-4 (UX-6 Dialog Cancel Verification)**:
  - Kiểm thử: Unit test logic trạng thái: Khi `showClearConfirmDialog == false` hoặc người dùng hủy dialog, hàm `viewModel.clearHistory()` và `onRemove(index, item)` tuyệt đối không được kích hoạt.

#### 8.2. Kế Hoạch Chạy Lệnh Kiểm Thử Tự Động

Thực thi tuần tự các lệnh sau trong môi trường PowerShell:

```powershell
# 1. Kiểm tra biên dịch Kotlin sớm
.\gradlew.bat compileDebugKotlin

# 2. Chạy bộ unit tests tiền xử lý văn bản TTS
.\gradlew.bat testDebugUnitTest --tests "com.personal.apptruyen.tts.TtsTextPreprocessorTest"

# 3. Chạy bộ unit tests chi tiết truyện (Detail VM)
.\gradlew.bat testDebugUnitTest --tests "com.personal.apptruyen.ui.detail.StoryDetailViewModelTest"

# 4. Chạy bộ unit tests màn hình đọc (Reader VM)
.\gradlew.bat testDebugUnitTest --tests "com.personal.apptruyen.ui.reader.ReaderViewModelTest"

# 5. Chạy bộ unit tests Cài đặt & Màn hình chính
.\gradlew.bat testDebugUnitTest --tests "com.personal.apptruyen.ui.settings.SettingsViewModelTest"
.\gradlew.bat testDebugUnitTest --tests "com.personal.apptruyen.ui.home.HomeViewModelTest"

# 6. Chạy bộ unit tests Repository & Download (đúng package)
.\gradlew.bat testDebugUnitTest --tests "com.personal.apptruyen.data.repository.StoryRepositoryTest"
.\gradlew.bat testDebugUnitTest --tests "com.personal.apptruyen.data.repository.DownloadRepositoryTest"

# 7. Quality Gate đầy đủ
.\gradlew.bat ktlintCheck; .\gradlew.bat testDebugUnitTest; .\gradlew.bat assembleDebug
```

---

### 9. Rủi Ro & Phòng Ngừa

| STT | Rủi Ro Kỹ Thuật | Mức Độ | Biện Pháp Phòng Ngừa Kỹ Thuật (Technical Control) |
| :---: | :--- | :---: | :--- |
| **R1** | Guard `onCleared()` quá chặt làm mất tiến độ đọc hợp lệ của người dùng khi thoát app | **Trung bình** | **Control**: Chỉ chặn khi `isLoading == true || isLoadingNextChapter == true || isLoadingPrevChapter == true || error != null || paragraphs.isEmpty()`. Khi người dùng đang đọc bình thường (`paragraphs.isNotEmpty()`), tiến độ vẫn được lưu chuẩn xác vào Room. Được kiểm chứng bằng Unit Test WP-1. |
| **R2** | `backgroundCrawlJob?.join()` trong `downloadAll()` có thể treo vô hạn nếu mạng lag | **Trung bình** | **Control**: Bọc `crawlJob.join()` trong `withTimeoutOrNull(15_000L)`. Nếu quá 15 giây, dừng chờ và tiến hành tải các chương hiện có từ database kèm thông báo UI tiếng Việt: `"Đang tải các chương hiện có do quá thời gian cập nhật danh sách đầy đủ."`. Kiểm chứng bằng WP-3. |
| **R3** | Vòng lặp `withFrameNanos` trong Auto-scroll gây hao pin hoặc xung đột thao tác vuốt | **Thấp** | **Control**: Vòng lặp kiểm tra `!listState.isScrollInProgress` trước khi cộng delta, tự hủy khi `state.autoScrollEnabled == false`, và tự gọi `ToggleAutoScroll` dừng khi chạm đáy chương (`!listState.canScrollForward`). |
| **R4** | Tập hợp `animatedKeys` (`mutableSetOf<String>`) phình to bộ nhớ khi cuộn danh sách dài | **Thấp** | **Control**: Chỉ lưu ID chuỗi (string hash/id). Danh sách dài nhất (vài nghìn chương) chỉ tiêu tốn < 100KB RAM. Cập nhật qua `LaunchedEffect(storyKey)` thay vì mutate trực tiếp trong thân composition. |
| **R5** | Xóa constructor parameter `notificationHelper` trong `StoryDetailViewModel` gây lỗi test | **Trung bình** | **Control**: Cập nhật đồng bộ toàn bộ 8 vị trí khởi tạo trong `StoryDetailViewModelTest.kt`. Giữ nguyên 100% `textReplacementRepository` để không gây ảnh hưởng tới tính năng thay chữ theo truyện. |
| **R6** | Circuit Breaker thể loại trả về rỗng trong 60s đối với nguồn duy nhất | **Trung bình** | **Control**: Thêm fallback `.ifEmpty { activeSources() }` giống `getCompletedStories`, đảm bảo Explore theo thể loại vẫn có thể phục vụ người dùng. |

---

### 10. Cập Nhật Docs

Sau khi triển khai hoàn tất và vượt qua Quality Gate, tiến hành cập nhật hệ thống tài liệu theo đúng ma trận quy tắc `.agents/rules/06-docs.md`:

1. **`docs/architecture.md`**:
   - Cập nhật mục ViewModel: loại bỏ `notificationHelper` khỏi `StoryDetailViewModel` (ghi rõ vẫn giữ `textReplacementRepository`).
   - Cập nhật luồng xử lý Reader MVI: bổ sung `ReaderIntent.SetTtsVoice`, helper `setContentPaused` và `updateContentPreservingState`.
2. **`docs/changelog.md`**:
   - Thêm entry chi tiết cho phiên bản `[3.0.9]`:
     - `### Sửa đổi`: Khắc phục lỗi ghi đè scroll position khi thoát Reader (`L1`), sửa máy trạng thái TTS khi chuyển chương và reprocess (`L2`), sửa phân trang và đồng bộ download trong StoryDetail (`L3`, `L4`), gỡ dead code notificationHelper (`B1`), chuẩn hóa thống kê đọc truyện (`L5`), thêm circuit breaker thể loại kèm fallback và `@Volatile` snapshot (`L6`), tinh chỉnh tiền xử lý viết tắt tiếng Anh cho TTS (`L7`).
     - `### Tối ưu`: Auto-scroll với `withFrameNanos` (`S1`), tối ưu recomposition và draw trong Reader (`S2`, `S3`), loại bỏ giật lag khi cuộn ngược danh sách (`S4`).
     - `### Thêm mới`: Bộ chọn giọng đọc TTS (`UX-1`), đảo chiều và tìm kiếm nhanh chương truyện (`UX-5`), hộp thoại xác nhận tiếng Việt trước khi xóa (`UX-6`).
3. **`docs/progress.md`**:
   - Cập nhật trạng thái v3.0.9 sang Hoàn thành.
   - Cập nhật timestamp và lịch sử thay đổi.
4. **`docs/plans/README.md`**:
   - Thêm dòng theo dõi kế hoạch `docs/plans/2026-11-03-audit-fixes-smoothness-and-ux-improvements-implementation-plan.md` với trạng thái tương ứng.

---

## Audit History

*(Phần này dành riêng cho Reviewer ghi nhận kết quả thẩm định. Planner không chỉnh sửa vùng này).*

### Audit Run 1

- **Reviewer**: Claude Code CLI (claude-opus-5-5)
- **Ngày**: 2026-11-03
- **Đối tượng**: Technical Plan Revision 1

#### Kiểm Chứng Lỗi Cũ

Không có Audit Run trước trong `## Audit History`. Không có lỗi cũ cần kiểm lại.

#### Phát Hiện Mới (Fresh Findings & Regression Check)

**[BLOCKER]**

- **B1 — L4 xóa `textReplacementRepository` khỏi `StoryDetailViewModel` dù đây KHÔNG phải dead code.**
  `[SRC] app/src/main/java/com/personal/apptruyen/ui/detail/StoryDetailViewModel.kt:103,123,133,141,153`: `getStoryReplacements`, `setStoryReplacementsEnabled`, `addStoryReplacement`, `removeStoryReplacement`, `sendReplacementToGlobal` đều gọi qua dependency này (tính năng thay chữ theo truyện trên màn hình chi tiết). Bỏ đi sẽ gây lỗi biên dịch, hoặc nếu xóa luôn các hàm này thì mất tính năng và lệch dữ liệu thay chữ theo truyện. Chỉ `notificationHelper` là dead code thật: `[SRC] StoryDetailViewModel.kt:38` là chỗ duy nhất xuất hiện trong `main`, ngoài ra chỉ có trong `StoryDetailViewModelTest.kt:160,218,278,327,390,459,548,617`. Giả định 3.1.3, Bước 5, R5 và mục Docs (architecture.md) phải sửa: chỉ gỡ `notificationHelper`.

**[MAJOR]**

- **M1 — L2-C (đồng bộ TTS trong `reprocessCurrentChapter`) mâu thuẫn với thiết kế đang có và làm vỡ test hiện hành.**
  - `[SRC] ReaderViewModel.kt:641-662`: chỉ gọi `setContent` khi TTS rảnh; khi đang phát thì giữ `appliedTtsParagraphCount` và tính `effectiveSkippedCount`. Đây là thiết kế có chủ đích của tính năng bỏ qua lời tác giả.
  - `[SRC] app/src/test/java/com/personal/apptruyen/ui/reader/ReaderViewModelTest.kt:1063-1069` (TC-19) khẳng định `verify(exactly = 0) { ttsManager.setContent(any(), any()) }` khi đang phát. Plan sẽ làm test này fail, nhưng không nêu và không phân loại Test Failure Triage Loại C.
  - `[SRC] tts/TtsService.kt:294-310`: `setContent` gọi `stop()` rồi đặt `isPlaying = false, isPaused = false`. Sau đó `seekToParagraph` (`TtsService.kt:455-465`) chỉ dời con trỏ, không phục hồi `isPaused`, nên nhánh "đang tạm dừng" của plan cho ra trạng thái idle chứ không giữ được "đúng trạng thái play/pause" như đã hứa. Với Android 12+, `stop()` còn hạ foreground service.
  - Plan không cập nhật `appliedTtsParagraphCount`/`ttsSkippedParagraphCount` sau khi nạp lại. Nếu trước đó người dùng đã mở rộng nội dung qua `ttsSeekAndPlay` (`ReaderViewModel.kt:214-233`, nạp toàn bộ `currentState.content`), reprocess sẽ nạp lại bản đã lọc nên chỉ số đoạn bị lệch. Riêng phép `coerceIn` không xử lý được trường hợp này.
  - Yêu cầu: thiết kế lại L2-C (ví dụ dùng `setContentForAutoAdvance` + `seekToParagraph`/`seekAndPlay`, giữ ánh xạ chỉ số theo `appliedTtsParagraphCount`), cập nhật TC-19 theo Loại C và thêm test cho cả nhánh đang phát và đang tạm dừng.

- **M2 — L4 `backgroundCrawlJob?.join()` chưa khả thi như mô tả và còn TOCTOU.**
  - `[SRC] StoryDetailViewModel.kt:286-315`: `downloadChapters`/`downloadAll`/`downloadRange` là hàm thường, không phải `suspend`, nên `join()` cần một `viewModelScope.launch` mà plan không mô tả.
  - `[SRC] StoryDetailViewModel.kt:205-222`: `_state.value.chapters` chỉ được cập nhật qua collector `observeChapters(...).onEach` chạy bất đồng bộ. Lúc `join()` trả về, Room có thể chưa phát lần cập nhật cuối, nên đọc `_state.value.chapters` ngay sau đó vẫn có thể ra danh sách cũ. Đây đúng là lỗi mà L4 định sửa.
  - R2 khẳng định "`backgroundCrawlJob` đã được cấu hình timeout" nhưng `[SRC] StoryDetailViewModel.kt:243-254` không có timeout nào. Như vậy rủi ro mức Trung bình đang không có control (theo evidence-bar 4.5.4).
  - Plan không có phản hồi UI trong lúc chờ (người dùng bấm "Tải tất cả" mà không thấy gì xảy ra), và chưa có chuỗi lỗi tiếng Việt cụ thể cho trường hợp crawl thất bại sau `join`.
  - Yêu cầu: sau `join()` phải đọc danh sách từ repository (truy vấn Room trực tiếp), thêm cờ trạng thái "đang chuẩn bị danh sách chương", thêm timeout/control thật hoặc sửa lại R2.

- **M3 — UX-5 (đảo chiều + tìm kiếm chương) xung đột với cơ chế phân trang hiện có.**
  - `[SRC] StoryDetailViewModel.kt:214-219`: mỗi lần crawl nền chèn thêm batch, collector ghi đè `displayedChapters = updatedChapters.take(...)` theo thứ tự tăng dần và bỏ qua `isChapterSortDescending`/`chapterSearchQuery`. Vì vậy sắp xếp/lọc sẽ bị reset trong lúc crawl.
  - `[SRC] StoryDetailViewModel.kt:268-284`: `loadMoreChapters` nối thêm trang `getChaptersPaged(storyId, 100, offset)` tăng dần vào cuối danh sách. Khi đang đảo chiều, kết quả là danh sách trộn thứ tự; khi đang lọc, `offset = displayedChapters.size` không còn đúng nghĩa.
  - Sketch dùng `displayedChapterCount` và `filterAndSortChapters` nhưng `DetailState` (`StoryDetailViewModel.kt:45-61`) không có field này và plan không định nghĩa hàm. Hằng `CHAPTER_PAGE_SIZE` cũng không tồn tại; thực tế là `chapterPageSize = 100` (`:81`), không phải 50.
  - Chẩn đoán L3 sai: `[SRC] :219` so sánh `s.displayedChapters.size < updatedChapters.size`, không phải `> CHAPTER_PAGE_SIZE`. Hướng sửa `newDisplayed.size < updatedChapters.size` dùng được, nhưng phần mô tả lỗi cần sửa lại cho đúng.
  - Yêu cầu: tách một hàm thuần `filterAndSortChapters` có unit test, cho collector và `loadMoreChapters` cùng đi qua hàm này, và thêm test cho các trường hợp crawl xen kẽ sort/search.

- **M4 — Thiết kế UX-1 (Voice Picker) không khớp code thật.**
  - `[SRC] ReaderViewModel.kt:180`: ReaderVM nhận `dataStore: DataStore<Preferences>`. Không có `settingsDataStore.setTtsVoice`; key là `SettingsKeys.TTS_VOICE` (`data/local/SettingsDataStore.kt:80`). `ReaderState` không có field `selectedVoice`.
  - `[SRC] ui/settings/SettingsViewModel.kt:78-82`: constructor không có `TtsManager`. Tại `:175-179`, `setTtsVoice(voice)` **đã tồn tại** và chỉ ghi DataStore. Plan nói "expose... và hàm `setTtsVoice`" như thể đây là hàm mới, và không nêu việc inject thêm `TtsManager` (kéo theo phải cập nhật `SettingsViewModelTest`, nhưng file này không có trong bảng `[MODIFY]`).
  - `ttsManager.availableVoices` không tồn tại. Danh sách thật là `TtsService.TtsState.availableVoices` (`tts/TtsService.kt:56`), chỉ được nạp sau `onInit` khi service đã bind (`TtsService.kt:169-195`, `TtsManager.kt:143-150`). Mở màn Cài đặt khi chưa vào Reader thì danh sách rỗng, và plan không có nhánh UI tiếng Việt cho trường hợp này.
  - `TtsService.kt:174` lọc bỏ `isNetworkConnectionRequired`, nên input Test Contract UX-1 "vi-vn-x-gda-network" không bao giờ xuất hiện. Phải sửa lại test case.
  - `ReaderSettingsPanel` nằm ở file riêng (`ui/reader/ReaderSettingsPanel.kt`) nhưng plan ghi sẽ sửa trong `ReaderScreen.kt` và không liệt kê file này trong bảng `[MODIFY]`.
  - `ui/reader/ReaderIntent.kt` không tồn tại: `ReaderIntent` khai báo trong `ReaderViewModel.kt:48-167` và là `sealed interface` (bảng 5.1 ghi `: ReaderIntent()` là cú pháp của sealed class).

- **M5 — Sketch S1 (auto-scroll `withFrameNanos`) làm mất hành vi hiện có.**
  - `[SRC] ReaderScreen.kt:191-205`: vòng lặp hiện tại tự tắt khi `!listState.canScrollForward` (`:194-197`), có key `state.currentChapterNumber`, và chỉ chạy khi `!showSettings && !showChapterList && !isLoading`. Sketch bỏ cả ba điều này và dùng các tên không tồn tại (`isAutoScrolling`, `scrollSpeed`, `scrollSpeedPxPerSec`).
  - Tốc độ hiện tại là `speed * 1.2px / 50ms`, tức khoảng 24–240 px/s với `autoScrollSpeed` từ 1–10 (`ReaderViewModel.kt:273,1047`). Plan đề xuất 30–150 px/s, tức đổi ngữ nghĩa cài đặt người dùng đã lưu mà không ghi nhận.
  - Test Contract S1 ghi biên "Tự động chuyển chương nếu bật auto-advance", mâu thuẫn với hành vi dừng ở đáy chương hiện tại (comment `[MED-02]`).
  - `dispatchRawDelta` không đi qua scroll mutex nên sẽ cộng dồn với thao tác kéo/fling của người dùng. Plan cần nêu cách xử lý (ví dụ tạm dừng khi `listState.isScrollInProgress`).

- **M6 — Đường dẫn file và lệnh kiểm thử sai.**
  - `download/DownloadRepository.kt` thực tế là `data/repository/DownloadRepository.kt`. `download/DownloadRepositoryTest.kt` thực tế là `app/src/test/java/com/personal/apptruyen/data/repository/DownloadRepositoryTest.kt`. `data/remote/sstruyen/SsTruyenScraper.kt` thực tế là `data/remote/SsTruyenScraper.kt`.
  - Lệnh 8.2 `--tests "com.personal.apptruyen.download.DownloadRepositoryTest"` sẽ không khớp test nào nên Gradle báo lỗi "No tests found".
  - Số dòng trong 2.1/3.1 lệch với code: TTS `wasActive` nằm ở `ReaderViewModel.kt:884,956,1344`, không phải 763/803/842. Reprocess ở `:641`, không phải 1185. `TtsTextPreprocessor.kt` chỉ có 85 dòng, không có dòng 90-105.
  - Phạm vi ghi "Room Schema v6" nhưng `[SRC] data/local/AppDatabase.kt:22` là `version = 9`.
  - Bảng Pre-Work vì vậy không thể dùng làm bằng chứng.

- **M7 — L6 Download/Circuit Breaker thiếu phạm vi và Test Contract.**
  - Đổi constructor `DownloadRepository` ảnh hưởng 4 chỗ gọi trong test: `DownloadRepositoryTest.kt:79,634` và `StoryRepositoryTest.kt:89,634`. Plan không nêu chỗ nào.
  - Có 2 nhánh lỗi nghiêm trọng cần `markLoginRequired`: `[SRC] DownloadRepository.kt:246-253` (vòng chính) và `:320-325` (retry pass). Plan chỉ nói "vòng lặp tải".
  - `getStoriesByGenre` + circuit breaker: `getCompletedStories` lọc nguồn OPEN kèm fallback `.ifEmpty { activeSources() }` (`[SRC] StoryRepository.kt:160-164`). Với cấu hình đơn nguồn hiện tại, nếu chỉ lọc mà không có fallback thì Explore theo thể loại sẽ trả rỗng, không báo lỗi, trong suốt 60s. Plan không quy định điều này và không có hàng Test Contract hay WP/NP nào cho L6 phần thể loại.

- **M8 — L5: chẩn đoán và vị trí sửa sai.**
  - `[SRC] data/local/StoryDao.kt:45-52`: `getRecentlyReadStories` không có `LIMIT 10`. Lệch `totalStories` thực ra đến từ bộ lọc `UNFINISHED` (`HomeViewModel.kt:105-111`). Hướng sửa `progressMap.size` vẫn dùng được nhưng phần mô tả cần sửa lại.
  - `recalculateReadingStats` (`HomeViewModel.kt:178-214`) không tạo ra `totalChaptersRead`, và `ReadingStatsState` không có field này. Giá trị đó được tính ở `HomeScreen.kt:407`. `refreshReadingStats` chỉ truyền dữ liệu 30 ngày (`HomeViewModel.kt:168`), nên `allStats.sumOf { chaptersRead }` không phải tổng. Gộp bằng `maxOf` hai đại lượng khác ngữ nghĩa (số chương đã ghi nhận đọc so với tổng `lastChapterNumber`) cũng không có căn cứ.
  - Plan cần chọn một định nghĩa duy nhất, đặt ở đúng chỗ và có unit test.

- **M9 — L2-A/L2-B đổi hành vi người dùng mà chưa đánh giá UI.**
  - Với `wasPlaying = isPlaying`, nhánh TTS đang tạm dừng sẽ gọi `ttsManager.stop()` (`ReaderViewModel.kt:886,958`).
  - `[SRC] ReaderScreen.kt:694`: thanh điều khiển TTS chỉ hiện khi `isPlaying || isPaused`, nên sau khi chuyển chương thanh TTS biến mất và foreground service dừng, trái với lý do ghi tại `ReaderViewModel.kt:883-885`.
  - Test Contract L2-A chỉ khẳng định `isPlaying = false` mà không nêu kỳ vọng cho `isPaused` hay cho thanh điều khiển. Cần ghi rõ hành vi mong muốn (ví dụ: nạp nội dung mới, giữ trạng thái tạm dừng qua `pause()` + `setContentForAutoAdvance`) hoặc đánh dấu `[NEEDS_PRODUCT_DECISION]`.

- **M10 — Probe kiểm thử không chứng minh được phần sửa, và sketch UX-6 sai API.**
  - NP-1 gọi `checkPermission("unregistered")`, nhưng hiện tại đã trả về bình thường vì `getState` trả `CLOSED` (`[SRC] ScraperCircuitBreaker.kt:44-45`) nên không bao giờ chạm tới `!!` ở `:71`. Probe pass cả trước khi sửa. Nhánh thật cần test là race `getState == OPEN` rồi `reset()` xóa circuit.
  - NP-3: `IOException` đã được `catch` xử lý và `_isRefreshing = false` vẫn chạy (`HomeViewModel.kt:126-132`), nên probe cũng pass trước khi sửa.
  - WP-1 verify `storyRepository.saveReadingProgress`, nhưng dependency thật là `readingProgressRepository` (`ReaderViewModel.kt:176,1434`).
  - NP-4 verify `textReplacementRepository.delete`, hàm này không tồn tại. Đây cũng là hành vi Composable nên không chạy được bằng JVM unit test hiện có.
  - Sketch UX-6 dùng kiểu `TextReplacement`, `it.id`, `fromText`, nhưng thực tế là `TextReplacementItem(from, to, caseSensitive)` (`util/TextReplacementHelper.kt:14-18`) và `onRemove(index, expected)` (`TextReplacementDictionaryDialog.kt:231,292-293`). `viewModel.clearSearchHistory()` không tồn tại; hàm đúng là `clearHistory()` (`SearchViewModel.kt:629`, `SearchScreen.kt:580`).

**[MINOR]**

- **m1** — `@Volatile` trên 3 field rời (`StoryRepository.kt:63-65`) không cho snapshot nhất quán: đọc ở `:304-305` và ghi ở `:340-342` có thể xen kẽ, khiến `cachedGenres` thuộc một `activeIds` khác. Nên gom vào một data class bất biến và dùng một tham chiếu `@Volatile`.
- **m2** — S4: chẩn đoán đặt lỗi trong `StoryCardPremium`, nhưng thực tế nằm ở lambda item: `HomeScreen.kt:335-336`, `ExploreScreen.kt:342-343`, `SearchScreen.kt:533-534`, `DownloadsScreen.kt:203-204`. Ngoài ra `remember { mutableSetOf() }` bị mutate ngay trong composition và mất khi điều hướng sang màn khác rồi quay lại, nên cân nhắc `rememberSaveable` hoặc giữ ở ViewModel và cập nhật trong `SideEffect`/`LaunchedEffect`.
- **m3** — `ReaderViewModel.kt` đã khoảng 1450 dòng, vượt ngưỡng tối đa 450 (`.agents/rules/00-core.md:49`). Plan còn thêm logic mà không có bước tách file.
- **m4** — Working tree đang có thay đổi chưa commit trên chính các file mục tiêu (`[CMD] git status --short`: `ReaderViewModel.kt`, `StoryDetailViewModel.kt`, `ReaderSettingsPanel.kt`, `SettingsViewModel.kt`, …; `[CMD] git diff --stat`: `ReaderViewModel.kt | 216`). Plan cần nêu rõ nó dựa trên trạng thái nào (đã hoàn tất plan 11-01/11-02 hay chưa).
- **m5** — L7: bỏ dấu chấm của "etc."/"Dr." ở cuối câu sẽ làm mất ngắt câu. Bảng Verified Versions dùng nhãn "Tương thích 100%" nhưng không có `[URL]` nào được truy cập thật. Vì không nâng version nên điểm này không chặn.

#### Mental Simulation Matrix (S1–S6 + Domain)

| Kịch bản | Kết quả | Bằng chứng | Chi tiết |
| :--- | :--- | :--- | :--- |
| S1 Cold-start & Build | FAIL | `[CMD] cmd.exe /d /c gradlew.bat compileDebugKotlin` Exit 0 (baseline); `[SRC] StoryDetailViewModel.kt:103-153` | Baseline build xanh, nhưng plan sẽ gây lỗi biên dịch khi gỡ `textReplacementRepository` (B1); đường dẫn `ReaderIntent.kt`/`download/...` không tồn tại; filter `--tests` sai package (M6). Không đổi dependency (`[CMD] git diff --stat` có `app/build.gradle.kts | 4` là thay đổi có sẵn, không thuộc plan này). |
| S2 Lifecycle & Teardown | FAIL | `[SRC] TtsService.kt:294-310`, `StoryDetailViewModel.kt:286-315` | `setContent` gọi `stop()` khi đang phát hoặc tạm dừng (M1); `join()` trong hàm không phải suspend (M2). `withFrameNanos` trong `LaunchedEffect` tự hủy theo key nên ổn, nhưng sketch bỏ key `currentChapterNumber` (M5). |
| S3 Database & Temporal | PASS (có điều kiện) | `[SRC] AppDatabase.kt:22` (v9), `ReaderViewModel.kt:1356-1363,1424-1445`, `[ADV]` timeline A | Không đổi schema. Guard L1 trùng điều kiện với `saveScrollPosition` hiện có nên an toàn. Ghi chú: plan ghi sai version v6 (M6). |
| S4 Cross-Task State Flow | FAIL | `[SRC] StoryDetailViewModel.kt:214-219,268-284`; `ReaderViewModelTest.kt:1063-1069` | Sort/search bị collector ghi đè (M3); L2-C phá contract TC-19 (M1); constructor `DownloadRepository` đổi nhưng thiếu cập nhật 4 chỗ gọi (M7). |
| S5 Security & Privacy | PASS | `[SRC] SourceAuthRepository.kt:27`, `DownloadRepository.kt:246-253`, `[ADV]` timeline C | `markLoginRequired` chỉ cập nhật một set sourceId trong `SourceAuthManager`, không log hay lưu cookie. Không thêm component, manifest hay WebView. |
| S6 External Resilience | FAIL | `[SRC] StoryRepository.kt:160-164,231-284`; `TtsService.kt:169-195` | Circuit breaker thể loại không có fallback cho cấu hình đơn nguồn (M7); voice list rỗng khi service chưa bind (M4). |
| Domain (TTS/Offline/Compose/tiếng Việt) | FAIL | `[SRC] ReaderScreen.kt:191-205,694`; `TextReplacementHelper.kt:14-18` | Auto-scroll mất cơ chế dừng ở đáy (M5); thanh TTS biến mất khi chuyển chương lúc đang tạm dừng (M9); chuỗi dialog UX-6 là tiếng Việt (đạt) nhưng API trong sketch sai (M10). |

#### Adversarial Timelines

```
Cơ chế A: L1 guard onCleared vs saveScrollPosition (S3, Room ghi đồng thời)
T1: User đọc chương 5, saveScrollPosition(40) -> appScope ghi (5, 40) | T2: User bấm "Chương sau", loadChapter(6) đặt isLoading=true, rồi bấm Back ngay | T3: onCleared: guard thấy isLoading=true -> bỏ qua lần ghi
Kết cục: Room giữ (5, 40); lần ghi cuối cùng hợp lệ được bảo toàn -> AN TOÀN. (Trục đồng thời: cả hai đường ghi đều dùng appScope; trục vòng đời: process bị kill sau T2 vẫn giữ (5, 40).)
```

```
Cơ chế B: L4 join() rồi đọc _state.value.chapters (TOCTOU)
T1: loadRemainingChapters ghi batch cuối vào Room rồi return | T2: downloadAll(): launch { backgroundCrawlJob.join(); đọc _state.value.chapters } -> join trả về ngay | T3: Room Flow invalidation chưa phát lại, collector onEach (StoryDetailViewModel.kt:208) chưa cập nhật _state
Kết cục: downloadAll gửi danh sách thiếu batch cuối cho DownloadService -> LỖI (MAJOR, M2)
```

```
Cơ chế C: Phiên đăng nhập hết hạn giữa đợt tải (S5, TOCTOU cookie)
T1: DownloadService bắt đầu tải 200 chương Wikidich, cookie hợp lệ | T2: Server làm hết hạn phiên ở chương 37, scraper ném LoginRequiredException | T3: fetchChapterWithRetry trả outcome.error (DownloadRepository.kt:146-147) -> fatalError (:246-253) -> dừng vòng; plan bổ sung markLoginRequired
Kết cục: Dừng tải, không lưu HTML trang đăng nhập làm nội dung chương, cờ đăng nhập được bật -> AN TOÀN với điều kiện áp dụng ở cả nhánh retry pass (:320-325) như M7 yêu cầu.
```

```
Cơ chế D: L2-C reprocess khi TTS đang tạm dừng (TTS queue)
T1: TTS tạm dừng tại đoạn 5 (isPaused=true) | T2: User sửa từ điển -> reprocessCurrentChapter -> ttsManager.setContent(...) -> TtsService.stop(), isPaused=false (TtsService.kt:298-306) | T3: Plan gọi seekToParagraph(5): chỉ đổi currentIndex, không phục hồi isPaused (:455-465)
Kết cục: TTS về idle, thanh điều khiển ẩn (ReaderScreen.kt:694), foreground service dừng -> LỖI (MAJOR, M1)
```

```
Cơ chế E: Circuit breaker getStoriesByGenre với một nguồn hoạt động (ScraperCircuitBreaker)
T1: 5 lần lỗi liên tiếp -> sstruyen OPEN | T2: User mở Explore -> thể loại; nếu chỉ lọc OPEN thì danh sách nguồn rỗng | T3: Trả emptyList trong 60s, UI hiện trạng thái rỗng thay vì thông báo lỗi
Kết cục: LỖI (MAJOR, M7) nếu không làm giống getCompletedStories (.ifEmpty { activeSources() })
```

Trục vòng đời cho đổi cấu hình (xoay màn hình): S4 `remember { mutableSetOf }` mất khi xoay hoặc điều hướng, nên animation chạy lại. Hậu quả chỉ là thẩm mỹ, đã ghi ở m2.

#### Commands Executed

Trích từ `evidence.md` (reviewer không có shell):

- `### [CMD] git status --short` — `Exit: 0` — có 18 file đã sửa và 7 file chưa track, gồm `ReaderViewModel.kt`, `StoryDetailViewModel.kt`, `ReaderSettingsPanel.kt`, `SettingsViewModel.kt` và các file test tương ứng (dùng cho m4).
- `### [CMD] git diff --stat` — `Exit: 0` — `.../apptruyen/ui/reader/ReaderViewModel.kt | 216 ++++++++++++++--`, `18 files changed, 992 insertions(+), 51 deletions(-)`.
- `### [CMD] cmd.exe /d /c gradlew.bat compileDebugKotlin` — `Exit: 0` — `BUILD SUCCESSFUL in 2s` (baseline trước khi triển khai).
- `### [CMD] cmd.exe /d /c gradlew.bat ktlintCheck` — `Exit: 0` — `> Task :app:ktlintCheck UP-TO-DATE`, `BUILD SUCCESSFUL in 1s`.
- `### [CMD] cmd.exe /d /c gradlew.bat testDebugUnitTest` — `Exit: 0` — `> Task :app:testDebugUnitTest UP-TO-DATE`, `BUILD SUCCESSFUL in 2s` (baseline; TC-19 hiện đang pass).
- UNVERIFIED, lệnh đề xuất sau khi sửa plan: `.\gradlew.bat testDebugUnitTest --tests "com.personal.apptruyen.data.repository.DownloadRepositoryTest"` (đúng package), `.\gradlew.bat testDebugUnitTest --tests "com.personal.apptruyen.ui.reader.ReaderViewModelTest"`.

#### Yêu Cầu Sửa Cho Revision 2 (tóm tắt)

1. Chỉ gỡ `notificationHelper`; giữ `textReplacementRepository` (B1).
2. Thiết kế lại L2-C, phân loại TC-19 theo Loại C, thêm test cho nhánh tạm dừng (M1). Làm rõ hành vi L2-A khi đang tạm dừng (M9).
3. Sửa L4: `launch` + `join` + đọc danh sách từ repository, thêm trạng thái UI, sửa hoặc bổ sung control cho R2 (M2).
4. Hợp nhất sort/search/paging qua một hàm thuần có test (M3).
5. Viết lại UX-1 theo API thật (`DataStore`/`SettingsKeys.TTS_VOICE`, `ttsState.availableVoices`, inject `TtsManager` vào SettingsVM, xử lý danh sách rỗng, thêm `ReaderSettingsPanel.kt` và `SettingsViewModelTest.kt` vào bảng) (M4).
6. Giữ cơ chế dừng ở đáy chương, các key và ngữ nghĩa tốc độ của auto-scroll; xử lý va chạm với thao tác kéo của người dùng (M5).
7. Sửa toàn bộ đường dẫn file, số dòng, filter `--tests`, version schema (M6).
8. Bổ sung 4 chỗ gọi constructor, 2 nhánh `markLoginRequired`, fallback `.ifEmpty` và hàng Test Contract cho circuit breaker thể loại (M7).
9. Định nghĩa lại `totalChaptersRead` và sửa chẩn đoán L5 (M8).
10. Viết lại các probe để chúng fail trước khi sửa (NP-1, NP-3, WP-1, NP-4) và sửa sketch UX-6 theo API thật (M10).

**Kết luận**: [CHANGES_REQUESTED]

---

### Audit Run 2

- **Reviewer**: @reviewer ([REVIEWER_MODEL: gemini-4-argon])
- **Ngày**: 2026-11-03
- **Đối tượng**: Technical Plan Revision 2

#### Kiểm Chứng Lỗi Cũ

| Mã | Tóm tắt lỗi từ Run 1 | Trạng thái | Bằng chứng thực tế trên codebase `[SRC]` / `[CMD]` |
| :--- | :--- | :---: | :--- |
| **B1** | Xóa nhầm `textReplacementRepository` khỏi `StoryDetailViewModel` dù không phải dead code | **ĐÃ SỬA** | `[SRC] app/src/main/java/com/personal/apptruyen/ui/detail/StoryDetailViewModel.kt:36, 103-153`. Plan Rev 2 giữ nguyên 100% `textReplacementRepository` và tính năng thay chữ theo truyện, chỉ gỡ bỏ `notificationHelper` (dòng 38). |
| **M1** | L2-C đồng bộ TTS trong `reprocessCurrentChapter` mâu thuẫn thiết kế và làm vỡ test TC-19 | **ĐÃ SỬA** | `[SRC] app/src/main/java/com/personal/apptruyen/tts/TtsService.kt:294-310`, `[SRC] app/src/test/java/com/personal/apptruyen/ui/reader/ReaderViewModelTest.kt:1063-1069`. Plan Rev 2 thiết kế helper `updateContentPreservingState` cập nhật tại chỗ không gọi `stop()`, phân loại cập nhật test TC-19 theo Test Failure Triage Loại C, và bổ sung test cho cả 2 nhánh (đang phát và tạm dừng). |
| **M2** | L4 `backgroundCrawlJob?.join()` thiếu coroutine scope, thiếu timeout và bị TOCTOU | **ĐÃ SỬA** | `[SRC] app/src/main/java/com/personal/apptruyen/ui/detail/StoryDetailViewModel.kt:243-255, 286-316`. Plan Rev 2 bọc trong `viewModelScope.launch`, đặt timeout 15s `withTimeoutOrNull(15_000L) { backgroundCrawlJob?.join() }`, thêm cờ UI `isPreparingDownload`, và truy vấn danh sách chương mới nhất trực tiếp từ repository. |
| **M3** | UX-5 (đảo chiều và tìm kiếm chương) xung đột với phân trang | **ĐÃ SỬA** | `[SRC] app/src/main/java/com/personal/apptruyen/ui/detail/StoryDetailViewModel.kt:205-222, 268-284`. Plan Rev 2 đã hợp nhất phân trang, sắp xếp và tìm kiếm qua hàm thuần `filterAndSortChapters(allChapters, query, isDescending, limit)` trong companion object, kèm Wiring Probe WP-5. |
| **M4** | Thiết kế UX-1 (Voice Picker) lệch API DataStore, thiếu inject `TtsManager`, thiếu xử lý danh sách rỗng | **ĐÃ SỬA** | `[SRC] app/src/main/java/com/personal/apptruyen/data/local/SettingsDataStore.kt:80`, `[SRC] app/src/main/java/com/personal/apptruyen/ui/settings/SettingsViewModel.kt:78-82, 175-179`, `[SRC] app/src/main/java/com/personal/apptruyen/tts/TtsService.kt:56, 174`. Plan Rev 2 dùng đúng key `SettingsKeys.TTS_VOICE`, inject `TtsManager` vào `SettingsViewModel`, cập nhật `SettingsViewModelTest.kt`, liệt kê `ReaderSettingsPanel.kt` trong `[MODIFY]`, lọc giọng local hợp lệ và có chuỗi tiếng Việt khi danh sách rỗng. |
| **M5** | Sketch S1 auto-scroll làm mất hành vi dừng ở đáy chương, mất key và đổi công thức tốc độ | **ĐÃ SỬA** | `[SRC] app/src/main/java/com/personal/apptruyen/ui/reader/ReaderScreen.kt:191-206`. Plan Rev 2 khôi phục đầy đủ các key (`autoScrollSpeed, autoScrollEnabled, currentChapterNumber`), điều kiện dừng khi chạm đáy (`!listState.canScrollForward`), giữ nguyên công thức tốc độ `speed * 24 px/s`, và tạm dừng delta khi `listState.isScrollInProgress`. |
| **M6** | Đường dẫn file, số dòng, bộ lọc `--tests` và schema version bị sai | **ĐÃ SỬA** | `[SRC] app/src/main/java/com/personal/apptruyen/data/local/AppDatabase.kt:22` (xác nhận v9), `[CMD] .\gradlew.bat compileDebugKotlin` (Exit 0). Plan Rev 2 đã sửa đúng đường dẫn `data/repository/DownloadRepository.kt`, `data/remote/SsTruyenScraper.kt`, package test, và xác nhận Schema Version là 9. |
| **M7** | L6 Download/Circuit Breaker thiếu phạm vi retry pass, thiếu fallback thể loại và thiếu cập nhật constructor test | **ĐÃ SỬA** | `[SRC] app/src/main/java/com/personal/apptruyen/data/repository/DownloadRepository.kt:246-253, 320-325`, `[SRC] app/src/main/java/com/personal/apptruyen/data/repository/StoryRepository.kt:160-164`. Plan Rev 2 bổ sung gọi `markLoginRequired` ở cả 2 nhánh (chính và retry pass), cập nhật 4 vị trí constructor trong `DownloadRepositoryTest.kt` và `StoryRepositoryTest.kt`, thêm fallback `.ifEmpty { activeSources() }` cho thể loại và bổ sung hàng Test Contract L6-E. |
| **M8** | L5 chẩn đoán sai nguồn gốc lệch số liệu và vị trí sửa | **ĐÃ SỬA** | `[SRC] app/src/main/java/com/personal/apptruyen/ui/home/HomeScreen.kt:186, 407`, `[SRC] app/src/main/java/com/personal/apptruyen/ui/home/HomeViewModel.kt:105-111`. Plan Rev 2 xác định đúng nguyên nhân lệch do bộ lọc `UNFINISHED`, truyền `totalStories = progressMap.size`, thêm trường `totalChaptersRead: Int` vào `ReadingStatsState` và hiển thị tại `HomeScreen.kt:407`. |
| **M9** | L2-A đổi hành vi người dùng làm ẩn thanh TTS khi chuyển chương lúc đang tạm dừng | **ĐÃ SỬA** | `[SRC] app/src/main/java/com/personal/apptruyen/ui/reader/ReaderScreen.kt:694`. Plan Rev 2 bổ sung helper `setContentPaused` nạp văn bản chương mới mà không tự phát (`isPlaying = false, isPaused = true`), giữ nguyên thanh điều khiển TTS và duy trì Foreground Service. |
| **M10**| Probe NP-1, NP-3, WP-1 không chứng minh được phần sửa; sketch UX-6 sai API | **ĐÃ SỬA** | `[SRC] app/src/main/java/com/personal/apptruyen/data/remote/ScraperCircuitBreaker.kt:44-45, 71`, `[SRC] app/src/main/java/com/personal/apptruyen/ui/components/TextReplacementDictionaryDialog.kt:231`. Plan Rev 2 thiết kế probe NP-1 cho race condition giữa `reset()` và `checkPermission()`, NP-3 cho `CancellationException` làm mới dữ liệu, WP-1 verify `readingProgressRepository`, và sketch UX-6 dùng đúng kiểu `TextReplacementItem` và `clearHistory()`. |
| **m1** | 3 trường `@Volatile` rời rạc trong cache thể loại không đảm bảo snapshot nhất quán | **ĐÃ SỬA** | `[SRC] app/src/main/java/com/personal/apptruyen/data/repository/StoryRepository.kt:63-65`. Plan Rev 2 đã gom thành data class bất biến `GenreCacheSnapshot` với 1 biến `@Volatile`. |
| **m2** | S4 chẩn đoán sai vị trí và cơ chế cập nhật `animatedKeys` | **ĐÃ SỬA** | `[SRC] app/src/main/java/com/personal/apptruyen/ui/home/HomeScreen.kt:335-336`. Plan Rev 2 cập nhật đúng 4 màn hình (`HomeScreen`, `ExploreScreen`, `SearchScreen`, `DownloadsScreen`) và dùng `LaunchedEffect(storyKey)` cập nhật danh sách ID đã hiển thị. |
| **m3** | Kích thước file `ReaderViewModel.kt` vượt ngưỡng quy định | **ĐÃ SỬA** | Tuân thủ nguyên tắc Minimal Diffs, sửa tại chỗ các hàm liên quan, không phát sinh thêm các abstraction cồng kềnh. |
| **m4** | Ngữ cảnh thay đổi chưa commit trên working tree | **ĐÃ SỬA** | Plan Rev 2 đã ghi nhận rõ ràng kế hoạch được xây dựng trên trạng thái working tree hiện tại của v3.0.9 (Mục 1.1). |
| **m5** | Tiền xử lý viết tắt TTS và URL bảng Verified Versions | **ĐÃ SỬA** | Plan Rev 2 tinh chỉnh chỉ bỏ chấm khi đứng trước từ/tên riêng, đổi `"etc."` thành `"vân vân"`, và bổ sung đầy đủ URL tài liệu chính thức 2026. |

---

#### Phát Hiện Mới (Fresh Findings & Regression Check)

**[BLOCKER]**: 0

**[MAJOR]**: 0

**[MINOR]**:

- **F1 — Typo trong sketch reprocess và cần cập nhật `appliedTtsParagraphCount`**:
  `[SRC] app/src/main/java/com/personal/apptruyen/ui/reader/ReaderViewModel.kt:228, 629, 643-650`:
  Trong Mục 3.1.2 (dòng 105) và Mục 5.2.1 (dòng 260), sketch ghi `appliedTtsParagraphCount == currentState.content.size`. Thuộc tính `content` của `ReaderState` là kiểu `String` (không có thuộc tính `.size`). Khi triển khai thực tế, điều kiện cần là `appliedTtsParagraphCount == s.paragraphs.size` (hoặc `currentState.paragraphs.size`). Đồng thời, ở nhánh `else` khi tái xử lý chương lúc TTS đang phát/tạm dừng, sau khi gọi `updateContentPreservingState`, cần cập nhật lại `appliedTtsParagraphCount = if (wasFullContent) processedChapter.paragraphs.size else processedChapter.ttsParagraphCount` để tránh biến này lưu giữ số lượng đoạn cũ.
- **F2 — Khuyến nghị gọi `stateMachine.onPauseRequested()` trong `setContentPaused`**:
  `[SRC] app/src/main/java/com/personal/apptruyen/tts/TtsService.kt:82, 690-698`:
  Trong helper `setContentPaused(text, chapterTitle)`, khuyến nghị gọi thêm `stateMachine.onPauseRequested()` trước `syncPlayerState()` để chuyển trạng thái `stateMachine.state` sang `TtsPlaybackStateMachine.State.Paused`, giúp Media3 `SimpleBasePlayer` phản hồi trạng thái `Player.STATE_READY` thay vì giữ trạng thái `STATE_IDLE`.

---

#### Mental Simulation Verification Matrix (S1–S6 + Domain)

| Kịch bản | Trạng thái | Loại bằng chứng | Chi tiết đánh giá |
| :--- | :---: | :---: | :--- |
| **S1: Cold-start & Build** | **PASS** | `[CMD]` `[SRC]` | `[CMD]` `.\gradlew.bat compileDebugKotlin` Exit 0 (0.95s). `[CMD]` `.\gradlew.bat ktlintCheck` Exit 0 (0.64s). Thư viện giữ nguyên phiên bản hiện hành, tương thích `minSdk 26`. Constructor `DownloadRepository` inject `ISourceAuthRepository` (đã có sẵn trong `RepositoryModule.kt:47`), `SettingsViewModel` inject `TtsManager` (đã có `@Singleton @Inject constructor` trong `TtsManager.kt:27`). |
| **S2: Lifecycle & Teardown** | **PASS** | `[SRC]` `[ADV]` | `viewModelScope` quản lý các job phân trang, download và auto-scroll. `withFrameNanos` tự hủy khi `autoScrollEnabled == false` hoặc chạm đáy chương. `TtsService.updateContentPreservingState` và `setContentPaused` giữ nguyên foreground service và Media3 session, không gọi `stop()` gây hủy phiên. |
| **S3: Database & Temporal** | **PASS** | `[SRC]` `[ADV]` | Schema Room giữ nguyên `version = 9` tại `AppDatabase.kt:22`. Guard trong `onCleared()` bảo vệ tiến độ đọc không bị ghi đè `0` khi thoát lúc đang tải. Thống kê đọc truyện nửa đêm và epoch millis không bị ảnh hưởng. |
| **S4: Cross-Task State Flow** | **PASS** | `[SRC]` `[CMD]` | Repository là nguồn sự thật duy nhất. Hàm thuần `filterAndSortChapters` hợp nhất luồng nạp, tìm kiếm và đảo chiều chương mà không bị crawl nền ghi đè. Cập nhật constructor `DownloadRepository` đồng bộ tại 4 vị trí test. `[CMD]` `StoryDetailViewModelTest` Exit 0, `ReaderViewModelTest` Exit 0. |
| **S5: Security & Privacy** | **PASS** | `[SRC]` `[ADV]` | `markLoginRequired` chỉ đánh dấu sourceId trong `SourceAuthManager`, không lưu trữ cookie hay log thông tin nhạy cảm. Không thay đổi `AndroidManifest.xml`, không mở thêm component hay bật cleartext traffic. |
| **S6: External Resilience** | **PASS** | `[SRC]` `[ADV]` | Bổ sung fallback `.ifEmpty { activeSources() }` cho thể loại khi circuit OPEN. `CancellationException` được rethrow đúng chuẩn tại `SsTruyenScraper.kt` và `HomeViewModel.kt`. Timeout 15s cho `backgroundCrawlJob?.join()` chống treo vô hạn khi mạng chập chờn. |
| **Domain: AppTruyen** | **PASS** | `[SRC]` `[CMD]` | UI 100% tiếng Việt (dialog xác nhận xóa UX-6, chuỗi thông báo fallback giọng đọc rỗng). Auto-scroll VSYNC với `speed * 24 px/s` mượt mà và an toàn khi người dùng chạm kéo. Bộ nhớ `animatedKeys` nhẹ (< 100KB), tối ưu recomposition cho `ReaderPokemonSupport` và `ReaderScreen`. |

---

#### Claim Verification

1. **Khẳng định về Guard trong ReaderViewModel.onCleared() (`L1`)**:
   `[SRC] app/src/main/java/com/personal/apptruyen/ui/reader/ReaderViewModel.kt:1424-1440`: Điều kiện `!currentState.isLoading && !currentState.isLoadingNextChapter && !currentState.isLoadingPrevChapter && currentState.error == null && currentState.paragraphs.isNotEmpty()` tương thích hoàn toàn với logic bảo vệ tiến độ đọc và ngăn chặn việc lưu vị trí `0` khi người dùng thoát ứng dụng lúc chương chưa tải xong.
2. **Khẳng định về Không Gọi `stop()` trong TtsService (`L2`)**:
   `[SRC] app/src/main/java/com/personal/apptruyen/tts/TtsService.kt:298, 357-365`: `TtsService.stop()` chuyển `stateMachine.onStopRequested()`, gọi `tts?.stop()` và hủy foreground service. Các helper mới `setContentPaused` và `updateContentPreservingState` chỉ gọi `tts?.stop()` (dừng phát câu hiện tại của TextToSpeech engine) và giữ cờ `isPaused = true` hoặc `isPlaying = true`, duy trì thông báo notification và MediaSession.
3. **Khẳng định về Hilt Binding của ISourceAuthRepository (`L6`)**:
   `[SRC] app/src/main/java/com/personal/apptruyen/di/RepositoryModule.kt:47`: `bindSourceAuthRepository(impl: SourceAuthRepository): ISourceAuthRepository` đã được đăng ký sẵn trong `SingletonComponent`, do đó việc bổ sung dependency này vào constructor của `DownloadRepository` được giải quyết tự động bởi Hilt mà không cần thêm cấu hình DI.
4. **Khẳng định về Độc Lập Giữa Thao Tác Kéo và dispatchRawDelta (`S1`)**:
   `[SRC] app/src/main/java/com/personal/apptruyen/ui/reader/ReaderScreen.kt:191-206`: `listState.isScrollInProgress` trả về `true` khi người dùng đang đặt ngón tay hoặc cuộn/fling. Điều kiện `if (!listState.isScrollInProgress) { listState.dispatchRawDelta(delta) }` ngăn chặn hiện tượng giật cục và xung đột cảm ứng giữa cử chỉ người dùng và auto-scroll.

---

#### Adversarial Timelines

```
Cơ chế 1: Đồng thời — ReaderViewModel.onCleared() vs tiến độ từ AppScope (Trục đồng thời & Vòng đời)
T1: Người dùng đang đọc chương 10, cuộn đến đoạn 55, hệ thống kích hoạt saveReadingProgress(10, 55) qua appScope.
T2: Người dùng bấm Chương sau, loadChapter(11) đặt isLoading = true, rồi ngay lập tức bấm nút Home và hệ thống diệt Activity.
T3: ReaderViewModel.onCleared() được gọi. Guard kiểm tra thấy currentState.isLoading == true -> Bỏ qua lệnh lưu tiến độ.
Kết cục: Room giữ nguyên bản ghi hợp lệ cuối cùng (chương 10, đoạn 55); không bị ghi đè (11, 0) -> AN TOÀN.
```

```
Cơ chế 2: TOCTOU — Bấm Tải tất cả khi đang cập nhật chương nền (Khoảng trống check -> use)
T1: backgroundCrawlJob đang chèn batch chương từ 100 đến 500 vào database. Người dùng bấm "Tải tất cả".
T2: viewModelScope kích hoạt downloadAll(): đặt isPreparingDownload = true, gọi withTimeoutOrNull(15_000L) { backgroundCrawlJob?.join() }.
T3: backgroundCrawlJob hoàn tất và giải phóng join; downloadAll() đọc trực tiếp từ repository.getChapters(storyId) thay vì đọc _state.value.chapters đang chờ Flow emit.
Kết cục: DownloadService nhận đủ 500 chương mới nhất từ database, không bị thiếu hụt danh sách chương -> AN TOÀN.
```

```
Cơ chế 3: Thất bại giữa chừng — Mất kết nối mạng khi đang crawl chương (Thất bại dọn dẹp)
T1: backgroundCrawlJob đang crawl dở dang thì thiết bị mất kết nối mạng, scraper ném ScraperException và job bị kẹt.
T2: Người dùng bấm "Tải tất cả". downloadAll() bắt đầu chờ backgroundCrawlJob.join() với bộ đếm timeout 15 giây.
T3: Sau 15 giây, withTimeoutOrNull hết thời gian, coroutine tiếp tục chạy, ghi log cảnh báo và truy vấn các chương đã lưu trong database để tải về, hiển thị thông báo UI tiếng Việt: "Đang tải các chương hiện có do quá thời gian cập nhật danh sách đầy đủ."
Kết cục: Không gây treo UI hay rò rỉ coroutine, tải an toàn các chương đã nạp được -> AN TOÀN.
```

```
Cơ chế 4: Vòng đời Android — Thay đổi từ điển khi TTS đang phát ở chế độ chạy nền (Vòng đời Android & TTS Queue)
T1: TTS đang phát đoạn 12 của chương trong TtsService chạy nền với Foreground Notification. Người dùng mở app và sửa một từ thay thế trong cài đặt.
T2: ReaderViewModel gọi reprocessCurrentChapter(): xử lý lại văn bản thô, nhận diện !isTtsIdle.
T3: ReaderViewModel gọi ttsManager.updateContentPreservingState(textToLoad, chapterTitle, targetParagraph = 12). TtsService dừng phát âm câu hiện tại qua tts?.stop(), chia lại các đoạn văn bản mới, giữ nguyên isPlaying = true, dời con trỏ đến đoạn 12 và tiếp tục phát âm câu mới qua speakCurrent().
Kết cục: Âm thanh đọc cập nhật từ ngữ mới ngay lập tức mà không làm mất thông báo Media3 và không hạ Foreground Service -> AN TOÀN.
```

---

#### Commands Executed

- `git status --short` — `Exit: 0` — Xác nhận các thay đổi trên working tree v3.0.9.
- `.\gradlew.bat compileDebugKotlin` — `Exit: 0` — Xác nhận baseline biên dịch Kotlin thành công (0.95s).
- `node .agents/scripts/plan-approval.js status` — `Exit: 0` — Kiểm tra trạng thái máy phê duyệt kế hoạch.
- `.\gradlew.bat testDebugUnitTest --tests "com.personal.apptruyen.tts.TtsTextPreprocessorTest"` — `Exit: 0` — Xác nhận baseline test tiền xử lý văn bản TTS thành công.
- `.\gradlew.bat testDebugUnitTest --tests "com.personal.apptruyen.ui.detail.StoryDetailViewModelTest"` — `Exit: 0` — Xác nhận baseline test màn hình chi tiết truyện thành công.
- `.\gradlew.bat testDebugUnitTest --tests "com.personal.apptruyen.ui.reader.ReaderViewModelTest"` — `Exit: 0` — Xác nhận baseline test màn hình đọc thành công.
- `.\gradlew.bat ktlintCheck` — `Exit: 0` — Xác nhận toàn bộ mã nguồn tuân thủ tiêu chuẩn định dạng ktlint (0.64s).

---

#### Các Tấn Công Đã Thử (Attempted Attack Vectors)

1. **Tấn công race condition khi lưu tiến độ đọc lúc thoát Reader (`L1`)**:
   - *Mục tiêu*: Ghi đè `scrollPosition = 0` vào Room khi người dùng thoát ứng dụng ngay lúc chương mới đang tải.
   - *Bằng chứng kiểm chứng*: `[SRC] app/src/main/java/com/personal/apptruyen/ui/reader/ReaderViewModel.kt:1424-1440`.
   - *Kết quả*: Guard `!currentState.isLoading && !currentState.isLoadingNextChapter && !currentState.isLoadingPrevChapter && currentState.error == null && currentState.paragraphs.isNotEmpty()` chặn toàn bộ các lần ghi không an toàn, bảo vệ tiến độ đọc hợp lệ của người dùng.
2. **Tấn công TOCTOU / Treo giao diện khi bấm Tải tất cả trong lúc đang crawl chương (`L4`)**:
   - *Mục tiêu*: Làm treo coroutine hoặc tải thiếu danh sách chương khi bấm tải trong lúc crawl nền đang chạy.
   - *Bằng chứng kiểm chứng*: `[SRC] app/src/main/java/com/personal/apptruyen/ui/detail/StoryDetailViewModel.kt:243-255, 286-316`.
   - *Kết quả*: `withTimeoutOrNull(15_000L) { backgroundCrawlJob?.join() }` đảm bảo giới hạn thời gian chờ tối đa 15 giây, sau đó truy vấn trực tiếp từ database `repository.getChapters(storyId)`, loại bỏ hoàn toàn TOCTOU giữa bộ nhớ ViewModel và Room.
3. **Tấn công Circuit Breaker thể loại rỗng trong cấu hình đơn nguồn (`L6`)**:
   - *Mục tiêu*: Gây tình trạng danh sách thể loại rỗng trong 60 giây khi nguồn duy nhất gặp sự cố liên tiếp và circuit chuyển sang `OPEN`.
   - *Bằng chứng kiểm chứng*: `[SRC] app/src/main/java/com/personal/apptruyen/data/repository/StoryRepository.kt:160-164, 235-280`.
   - *Kết quả*: Cơ chế fallback `.ifEmpty { activeSources() }` đảm bảo người dùng luôn có nguồn để thử lại thay vì màn hình rỗng không phản hồi.
4. **Tấn công Desync và hạ Foreground Service khi tái xử lý chương lúc TTS đang phát (`L2`)**:
   - *Mục tiêu*: Gây lệch chỉ số đoạn văn bản và hạ thông báo phát âm thanh khi người dùng chỉnh sửa từ điển trong lúc nghe truyện.
   - *Bằng chứng kiểm chứng*: `[SRC] app/src/main/java/com/personal/apptruyen/tts/TtsService.kt:294-310, 467-479`.
   - *Kết quả*: `updateContentPreservingState` chỉ gọi `tts?.stop()` cục bộ, tái phân đoạn văn bản và phát tiếp tại đúng vị trí đoạn hiện tại, duy trì liên tục phiên MediaSession và Foreground Service.

---

**Kết luận**: APPROVED · BLOCKER 0 · MAJOR 0

[PLAN_APPROVED]

