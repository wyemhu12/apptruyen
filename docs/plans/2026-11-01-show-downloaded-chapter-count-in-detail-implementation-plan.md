# Kế hoạch triển khai: Hiển thị số chương đã tải trong màn hình Chi tiết truyện & Phần tải truyện

> **Trạng thái**: Completed
> **Revision**: 2
> **Ngày tạo**: 2026-11-01
> **Planner**: @planner ([PLANNER_MODEL: gemini-4-argon])

## Technical Plan

### 1. Mục Tiêu (Goal) & Out of Scope (What We're NOT Doing)

#### Mục tiêu (Goal)
1. **Bổ sung trạng thái số chương đã tải (`downloadedChapterCount: Int`) vào `StoryDetailViewModel.DetailState`**:
   - Khởi tạo ở **Phase 1** khi mở màn hình chi tiết truyện (`maxOf(firstPageChapters.count { it.isDownloaded }, displayPage.count { it.isDownloaded })` — ước lượng tức thì trên trang đầu trước khi Room Flow phát) và cập nhật **reactive** theo thời gian thực qua `repository.observeChapters(story.id)` (`updatedChapters.count { it.isDownloaded }`) làm **Single Source of Truth** duy nhất từ Room DB mỗi khi `DownloadService` lưu lô chương mới vào DB hoặc khi người dùng xóa dữ liệu tải.
   - Bảo toàn trạng thái `isDownloaded`, `title` (theo đúng quy tắc giữ `existing.title` khi `existing.isDownloaded && existing.title.isNotBlank()`) và `url` đã gộp trong danh sách `List<Chapter>` trả về từ `StoryRepository.mergeAndInsertChapters(chapters, storyId)` để kết quả trả về từ `getFirstPageChapterList` / `getChapterList` luôn đồng nhất với dữ liệu vừa ghi vào Room DB ngay từ Phase 1.
   - Giữ nguyên logic `observeDownloadService()` (`Completed` / `Cancelled` chỉ đặt `isDownloading = false, downloadProgress = null`, tuyệt đối không ghi đè `downloadedChapterCount` bằng số chương tải của phiên `downloadState.downloaded`) để `downloadedChapterCount` luôn phản ánh đúng thực tế trong Room DB và không bao giờ bị lệch bởi trạng thái tĩnh của `DownloadService`.
   - Cung cấp thuộc tính dẫn xuất `effectiveTotalChapters: Int` và `downloadedSummaryText: String?` ngay trên `DetailState` (100% tiếng Việt: `"Đã tải $downloadedChapterCount / $effectiveTotalChapters chương"` khi `effectiveTotalChapters > 0`, hoặc `"$downloadedChapterCount chương đã tải"` khi `effectiveTotalChapters <= 0`).
2. **Hiển thị trực quan thông tin số chương đã tải trên `StoryDetailScreen.kt` (tách composable mới sang `DownloadedChaptersStatusBanner.kt`)**:
   - **Tại khu vực nút tải truyện (`ActionButtonsSection`)**: Ngay bên dưới hàng nút `"Tải khoảng"` và `"Tải tất cả"`, khi `downloadedSummaryText != null`, hiển thị thẻ trạng thái đã tải `DownloadedChaptersStatusBanner(summaryText = downloadedSummaryText)` (đặt tại file riêng `ui/detail/DownloadedChaptersStatusBanner.kt` để không làm phình kích thước `StoryDetailScreen.kt`). Nhờ đó, sau khi tải xong và `DownloadProgressCard` ẩn đi (hoặc khi mở lại truyện đã tải), người dùng nhìn vào phần tải truyện thấy ngay đã tải bao nhiêu chương.
   - **Tại hộp thoại `"Tải chương"` (`DownloadRangeDialog` khi bấm `"Tải khoảng"`)**: Khi `downloadedChapterCount > 0`, hiển thị dòng `"Đã tải: $downloadedChapterCount chương"` (không kèm mẫu số để tránh lệch giữa `state.chapters.size` và `effectiveTotalChapters` khi Phase 2 đang crawl).
   - **Tại `HeroSection` và tiêu đề `"Danh sách chương"`**:
     - Trên `HeroSection`: Khi `downloadedChapterCount > 0`, hiển thị thêm badge `"$downloadedChapterCount chương đã tải"` cạnh badge tổng số chương (đồng bộ cách diễn đạt với `"${info.downloadedCount} chương đã tải"` tại `DownloadsScreen.kt:279`).
     - Trên tiêu đề danh sách chương: Khi `state.downloadedChapterCount > 0`, hiển thị `"Danh sách chương (${state.totalChapterCount} • ${state.downloadedChapterCount} đã tải)"`.

#### Out of Scope (Những gì KHÔNG làm)
- **Không** thay đổi schema Room Database (`AppDatabase` giữ nguyên `version = 9`), **không** thêm trường mới vào domain model `Chapter` (`data/model/Chapter.kt`), và **không** thêm phương thức mới vào `ChapterDao` hay `IStoryRepository` (tái sử dụng dòng chảy `observeChapters(story.id)` vốn đã truy vấn chiếu nhẹ `NULL AS content, isDownloaded` trên bảng `chapters`).
- **Không** thay đổi công thức `canLoadMoreChapters` hiện có trong `StoryDetailViewModel.observeChapters` hay cơ chế tải chương ngầm trong `DownloadService` / `DownloadRepository`.
- **Không** thay đổi giao diện màn hình `"Đã Tải"` (`DownloadsScreen.kt`).
- **Không** thêm hoặc nâng cấp bất kỳ thư viện nào trong `app/build.gradle.kts`.

---

### 2. Pre-Work Reading & Skills Loaded & Applied

#### Danh sách tài liệu và mã nguồn đã đọc (`[SRC]`)
- `AGENTS.md` (dòng 1–46), `.agents/rules/00-core.md` (dòng 1–85), `.agents/rules/01-coding.md` (dòng 1–118), `.agents/rules/02-quality.md` (dòng 1–75), `.agents/rules/03-ui.md` (dòng 1–47), `.agents/rules/05-plan-review.md` (dòng 1–90), `.agents/rules/06-docs.md` (dòng 1–50): Quy chuẩn Clean Architecture + MVVM, 100% UI tiếng Việt, ngưỡng kích thước file và quy tắc Minimal Diffs.
- `docs/architecture.md` (dòng 1–294), `docs/progress.md` (dòng 1–244), `docs/lessons-learned.md` (dòng 1–348), `docs/plans/README.md` (dòng 1–118), `docs/plans/2026-10-30-text-replacement-case-sensitivity-and-dictionary-ui-implementation-plan.md` (dòng 1–120).
- `.agents/agents/reviewer/evidence-bar.md` (dòng 1–62) & `.agents/agents/reviewer/mental-simulation.md` (dòng 1–63): Tiêu chuẩn bằng chứng `[SRC]`/`[CMD]`/`[ADV]`/`[URL]` và 6 kịch bản mô phỏng S1–S6.
- `app/src/main/java/com/personal/apptruyen/data/model/Chapter.kt` (dòng 1–13):
  - `[SRC]` `Chapter.kt:6-13`: Domain model `Chapter` gồm 6 trường (`storyId`, `chapterNumber`, `title`, `url`, `content = null`, `isDownloaded = false`), không có `downloadedTimestamp`.
- `app/src/main/java/com/personal/apptruyen/ui/detail/StoryDetailViewModel.kt` (dòng 1–395):
  - `[SRC]` `StoryDetailViewModel.kt:45-63`: `DetailState` hiện có `totalChapterCount: Int = 0`, `isDownloading: Boolean = false`, `downloadProgress: DownloadProgress? = null`, nhưng chưa có trường `downloadedChapterCount`.
  - `[SRC]` `StoryDetailViewModel.kt:162-203`: Phase 1 nạp `firstPageChapters` và `displayPage`, sau đó đăng ký `observeChapters(story.id)` cập nhật `chapters`, `totalChapterCount`, `displayedChapters`, `canLoadMoreChapters`.
  - `[SRC]` `StoryDetailViewModel.kt:335-368`: `observeDownloadService()` lắng nghe `DownloadService.downloadState`; khi nhận `Completed` hoặc `Cancelled`, hàm đặt `isDownloading = false, downloadProgress = null`.
- `app/src/main/java/com/personal/apptruyen/ui/detail/StoryDetailScreen.kt` (dòng 1–968):
  - `[SRC]` `StoryDetailScreen.kt:135`: Tính `val effectiveTotalChapters = maxOf(story.totalChapters, state.totalChapterCount)`.
  - `[SRC]` `StoryDetailScreen.kt:167-190`: Render `ActionButtonsSection` và `DownloadProgressCard` (chỉ hiện khi `state.isDownloading && state.downloadProgress != null`).
  - `[SRC]` `StoryDetailScreen.kt:254-261`: Tiêu đề `"Danh sách chương (${state.totalChapterCount})"`.
  - `[SRC]` `StoryDetailScreen.kt:314-323, 892-968`: `DownloadRangeDialog` hiển thị hộp thoại chọn khoảng chương tải.
  - `[SRC]` `StoryDetailScreen.kt:492-508`: `HeroSection` hiển thị badge `"$totalChapters chương"`.
  - `[SRC]` `StoryDetailScreen.kt:751-758`: `ChapterListItem` dùng `Icons.Default.DownloadDone` với màu `StatusDownloaded` cho từng chương đã tải.
- `app/src/main/java/com/personal/apptruyen/ui/downloads/DownloadsScreen.kt` (dòng 1–408) & `DownloadsViewModel.kt` (dòng 1–96):
  - `[SRC]` `DownloadsScreen.kt:279`: Hiển thị `"${info.downloadedCount} chương đã tải"` trên mỗi thẻ truyện đã tải.
- `app/src/main/java/com/personal/apptruyen/data/local/ChapterDao.kt` (dòng 1–193) & `data/repository/StoryRepository.kt` (dòng 470–760):
  - `[SRC]` `ChapterDao.kt:10-13`: `getChaptersByStory(storyId)` truy vấn `SELECT storyId, chapterNumber, title, url, NULL AS content, isDownloaded, downloadedTimestamp FROM chapters WHERE storyId = :storyId ORDER BY chapterNumber ASC` trả về `Flow<List<ChapterEntity>>` nhẹ (không nạp cột `content`).
  - `[SRC]` `StoryRepository.kt:601-655`: `mergeAndInsertChapters` đọc `existingMap = chapterDao.getChaptersByStoryOnce(storyId).associateBy { it.chapterNumber }`, bảo toàn nội dung và tiêu đề chương đã tải trong Room DB nhưng ở dòng 654 lại trả về `chapters.map { if (it.storyId == storyId) it else it.copy(storyId = storyId) }` (giữ nguyên `isDownloaded = false` từ scraper trên đối tượng trả về).
- `app/src/main/java/com/personal/apptruyen/download/DownloadService.kt` (dòng 1–380):
  - `[SRC]` `DownloadService.kt:69-70, 301, 346`: `_downloadState` là `MutableStateFlow<DownloadState>(DownloadState.Idle)` dạng `static` trong `companion object`; sau khi phát `Completed` hoặc `Cancelled` và dừng service, giá trị cuối vẫn giữ nguyên trên `downloadState.value` cho đến phiên tải tiếp theo.
- `app/src/test/java/com/personal/apptruyen/ui/detail/StoryDetailViewModelTest.kt` (dòng 1–471) & `app/src/test/java/com/personal/apptruyen/data/repository/StoryRepositoryTest.kt` (dòng 516–588): Các bài unit test hiện có cho `StoryDetailViewModel` và `StoryRepository.mergeAndInsertChapters`.

#### Bảng Skills Loaded & Applied

| Skill đã đọc (`view_file`) | Mục áp dụng | Quyết định kỹ thuật chịu ảnh hưởng trực tiếp |
| :--- | :--- | :--- |
| `.agents/skills/apptruyen-investigate/SKILL.md` | Mode 1 (`/how`) & Mode 4 (`/blast-radius`) | Truy vết toàn bộ chuỗi `DownloadService` → `DownloadRepository` → `ChapterDao.saveChapterContent` → `StoryRepository.observeChapters` → `StoryDetailViewModel` → `StoryDetailScreen`. Phát hiện: (1) `StoryRepository.mergeAndInsertChapters` (`StoryRepository.kt:654`) chưa gộp `isDownloaded`, `title`, `url` từ `existingMap` vào danh sách `List<Chapter>` trả về; (2) `DownloadService.downloadState` là static `StateFlow` giữ số chương tải của *phiên* (`downloaded`), không phải tổng số chương đã tải trong DB, nên `downloadedChapterCount` chỉ lấy duy nhất từ Room DB (`observeChapters` + Phase 1) làm Single Source of Truth. |
| `.agents/skills/apptruyen-simplify/SKILL.md` | Nguyên tắc 1 (Subtract Before You Add) & Ngưỡng kích thước file (`01-coding.md`) | Không thêm phương thức dư thừa vào `ChapterDao` hay `IStoryRepository` vì `observeChapters(story.id)` đã phát `List<Chapter>` chiếu nhẹ (`NULL AS content`) chứa sẵn cờ `isDownloaded` cho toàn bộ chương của truyện. Tách composable mới `DownloadedChaptersStatusBanner` ra file riêng `ui/detail/DownloadedChaptersStatusBanner.kt` để không làm tăng kích thước `StoryDetailScreen.kt` (hiện 968 dòng). |

---

### 3. Assumptions & Cross-Task Dependencies

#### Các giả định kỹ thuật đã kiểm chứng
1. **`observeChapters(storyId)` là Single Source of Truth chứa đầy đủ cờ `isDownloaded` của toàn bộ chương trong Room DB mà không tốn bộ nhớ cho `content` (`[SRC]` `ChapterDao.kt:10-13`, `StoryRepository.kt:719-722`)**:
   - Truy vấn `SELECT storyId, chapterNumber, title, url, NULL AS content, isDownloaded, downloadedTimestamp FROM chapters WHERE storyId = :storyId ORDER BY chapterNumber ASC` trả về mọi chương của `storyId` trong bảng `chapters` với `content = null`.
   - Do đó `updatedChapters.count { it.isDownloaded }` trong `StoryDetailViewModel` phản ánh chính xác 100% tổng số chương đã tải của truyện đó trong Room DB và tự động phát lại mỗi khi `DownloadRepository.persistDownloadedChapter` gọi `chapterDao.saveChapterContent(...)` (`ChapterDao.kt:93-120`) hoặc khi `DownloadsViewModel` gọi `deleteAllDownloads(storyId)` (`ChapterDao.kt:169`).
   - Tại `StoryDetailViewModel.observeDownloadService()` (`StoryDetailViewModel.kt:335-368`), nhánh `Completed` và `Cancelled` giữ nguyên chỉ đặt `isDownloading = false, downloadProgress = null` (không đụng vào `downloadedChapterCount`), tránh mọi sai lệch do `DownloadService.downloadState` lưu số chương của riêng phiên tải (`downloaded`) trên biến static.
2. **Đồng bộ `isDownloaded`, `title` và `url` trong kết quả trả về của `StoryRepository.mergeAndInsertChapters` & hành vi hội tụ Phase 1 → `observeChapters` (`[SRC]` `Chapter.kt:6-13`, `StoryRepository.kt:606-655`, `StoryDetailViewModel.kt:171-203`)**:
   - Trong `mergeAndInsertChapters`, `existingMap` đã được nạp sẵn từ `chapterDao.getChaptersByStoryOnce(storyId).associateBy { it.chapterNumber }`. Việc gộp `isDownloaded = ch.isDownloaded || existing.isDownloaded`, `title` (giữ `existing.title` khi `existing.isDownloaded && existing.title.isNotBlank()`, khớp hoàn toàn với `titleToUpdate` ở dòng 634–639) và `url = ch.url.ifBlank { existing.url }` vào danh sách `List<Chapter>` trả về ở dòng 654 giúp `firstPageChapters` có ngay cờ `isDownloaded` đúng với DB (ngăn `downloadAll()` / `downloadRange()` tải lại chương trang 1 nếu người dùng bấm tải ngay ở Phase 1).
   - Ở Phase 1 (`StoryDetailViewModel.kt:171-183`), `initialDownloadedCount = maxOf(firstPageChapters.count { it.isDownloaded }, displayPage.count { it.isDownloaded })` cung cấp số đếm tạm thời của trang đầu (tối đa 100 chương đầu); ngay sau đó ở dòng 188, `observeChapters(story.id)` phát truy vấn Room ban đầu và hội tụ `downloadedChapterCount` về tổng số chương đã tải thực tế trên toàn bộ các trang của truyện.

#### Phân tích phạm vi ảnh hưởng (`/blast-radius`)

| Nơi gọi (Caller) | `file:line` | Cách sử dụng hiện tại | Tương thích? (`Yes` / `No` + Lý do) |
| :--- | :--- | :--- | :--- |
| `StoryDetailViewModel` | `app/src/main/java/com/personal/apptruyen/ui/detail/StoryDetailViewModel.kt:45-63, 174-203` | Khởi tạo và cập nhật `DetailState` trong `loadStoryDetail()` | `Yes` — Thêm `downloadedChapterCount: Int = 0` (có giá trị mặc định `0`) cùng 2 computed properties `effectiveTotalChapters` và `downloadedSummaryText`. Giữ nguyên `canLoadMoreChapters` và `observeDownloadService()`. |
| `DownloadedChaptersStatusBanner` | `app/src/main/java/com/personal/apptruyen/ui/detail/DownloadedChaptersStatusBanner.kt` (`[NEW]`) | Composable hiển thị thẻ trạng thái số chương đã tải trong `ActionButtonsSection` | `Yes` — File mới độc lập (~45 dòng) trong cùng package `com.personal.apptruyen.ui.detail`. |
| `StoryDetailScreen` | `app/src/main/java/com/personal/apptruyen/ui/detail/StoryDetailScreen.kt:135-190, 254-261, 314-323` | Đọc `state` từ `StoryDetailViewModel` và truyền xuống `HeroSection`, `ActionButtonsSection`, `DownloadRangeDialog` | `Yes` — Các hàm `HeroSection`, `ActionButtonsSection`, `DownloadRangeDialog` đều là `private fun` nội bộ trong `StoryDetailScreen.kt` và các tham số mới đều có default value. |
| `StoryDetailViewModelTest` | `app/src/test/java/com/personal/apptruyen/ui/detail/StoryDetailViewModelTest.kt:42-80` | Khởi tạo `StoryDetailViewModel.DetailState()` trong các bài test hiện hữu | `Yes` — Nhờ default `downloadedChapterCount: Int = 0`, toàn bộ 7 bài test hiện có giữ nguyên tương thích 100%; bổ sung thêm các bài test mới cho `downloadedChapterCount` và `downloadedSummaryText`. |
| `StoryRepository.mergeAndInsertChapters` | `app/src/main/java/com/personal/apptruyen/data/repository/StoryRepository.kt:601-655, 669, 695, 705` | Hàm `private suspend fun` được gọi bởi `getFirstPageChapterList`, `loadRemainingChapters`, `getChapterList` | `Yes` — Chữ ký không đổi (`List<Chapter>`); phần tử trả về chỉ dùng các trường có thật của `Chapter` (`storyId`, `title`, `url`, `isDownloaded`). |
| `StoryRepositoryTest` | `app/src/test/java/com/personal/apptruyen/data/repository/StoryRepositoryTest.kt:517-587` | Kiểm thử `getFirstPageChapterList` / `mergeAndInsertChapters` | `Yes` — Tương thích 100% và bổ sung thêm assert kiểm chứng `isDownloaded` và `title` được bảo toàn trên danh sách trả về. |

#### Adversarial Timelines (Mục 4.5.2 `evidence-bar.md` — S3, S4, S5)

```text
Cơ chế 1 (Đồng thời — S3): DownloadService lưu các lô chương vào Room DB cùng lúc với Phase 2 crawl (loadRemainingChapters) và observeChapters
T1: Người dùng bấm "Tải tất cả" trên StoryDetailScreen -> DownloadService chạy nền trên serviceScope (Dispatchers.IO), lưu từng lô chương qua chapterDao.saveChapterContent (isDownloaded = 1) và phát DownloadState.Downloading(progress).
T2: Song song, loadRemainingChapters gọi mergeAndInsertChapters trong withWriteTransaction; updateChapterMetadata chỉ cập nhật title/url mà không chạm tới cột content hay isDownloaded.
T3: Room InvalidationTracker phát hiện bảng chapters thay đổi và phát danh sách ChapterEntity mới (NULL AS content, isDownloaded) qua observeChapters(story.id) vào viewModelScope của StoryDetailViewModel.
T4: StoryDetailViewModel._state.update tính lại downloadedChapterCount = updatedChapters.count { it.isDownloaded } nguyên tử trên MutableStateFlow; khi DownloadState.Completed phát ra, DownloadProgressCard ẩn đi và DownloadedChaptersStatusBanner trong ActionButtonsSection hiển thị ngay "Đã tải X / Y chương".
Kết cục: Số chương đã tải hội tụ chính xác về giá trị trong Room DB và hiển thị ngay sau khi tải xong -> AN TOÀN.
```

```text
Cơ chế 2 (Khoảng trống check->use / TOCTOU — S4 & S5): Trạng thái tĩnh DownloadService.downloadState.value giữ giá trị Completed/Cancelled khi người dùng xóa bản tải ở màn hình Đã Tải
T1: Phiên tải Truyện A kết thúc (hoặc đang chạy rồi bị hủy) -> static DownloadService.downloadState.value giữ trạng thái Completed/Cancelled(storyId = "A", downloaded = 10).
T2: Người dùng sang màn hình "Đã Tải" (DownloadsScreen) và chọn "Chỉ xóa tải" -> chapterDao.deleteAllChapterContent("A") đặt isDownloaded = 0 cho toàn bộ chương của Truyện A.
T3: Dù StoryDetailViewModel đang mở sẵn trong backstack hay được khởi tạo mới, observeDownloadService() chỉ đặt isDownloading = false, downloadProgress = null và KHÔNG đọc downloadState.downloaded để gán vào downloadedChapterCount; chỉ có observeChapters("A") từ Room DB cập nhật downloadedChapterCount = 0.
Kết cục: Màn hình Chi tiết hiển thị đúng 0 chương đã tải (ẩn nhãn đã tải), không bao giờ bị ghi đè bởi trạng thái của DownloadService -> AN TOÀN.
```

```text
Cơ chế 3 (Thất bại giữa chừng / Hủy tải — S2 & S6): Mất mạng hoặc người dùng bấm nút Hủy tải (Close) trên DownloadProgressCard khi mới tải được 12/50 chương
T1: DownloadService đang tải chương 13 thì người dùng bấm "Hủy tải" (hoặc gặp lỗi HTTP 403/429 dừng sớm sau 12 chương).
T2: 12 chương đầu đã được lưu vào Room DB với isDownloaded = 1; Room InvalidationTracker phát danh sách chương cập nhật qua observeChapters(story.id) đặt downloadedChapterCount = 12.
T3: DownloadService phát DownloadState.Cancelled(storyId, storyTitle, downloaded = 12); observeDownloadService() đặt isDownloading = false, downloadProgress = null (giữ nguyên downloadedChapterCount = 12 từ Room DB).
Kết cục: DownloadProgressCard đóng lại và khu vực tải truyện hiển thị chính xác "Đã tải 12 / 50 chương" đã lưu offline thành công -> AN TOÀN.
```

```text
Cơ chế 4 (Vòng đời Android — S2): Xoay màn hình hoặc điều hướng sang ReaderScreen rồi quay lại StoryDetailScreen
T1: Người dùng xoay màn hình (Configuration Change) hoặc bấm đọc 1 chương rồi bấm Back quay lại StoryDetailScreen.
T2: StoryDetailViewModel được giữ sống qua ViewModelStoreOwner của NavBackStackEntry; observerJob (observeChapters) vẫn đang lắng nghe Room DB.
T3: StoryDetailScreen thu thập lại viewModel.state qua collectAsStateWithLifecycle() và nhận ngay DetailState hiện hành với downloadedChapterCount chính xác mà không cần truy vấn lại mạng.
Kết cục: Không rò rỉ coroutine, thông tin số chương đã tải hiển thị tức thì -> AN TOÀN.
```

#### Danh sách `[NEEDS_PRODUCT_DECISION]`
- Không có `[NEEDS_PRODUCT_DECISION]`. Yêu cầu của User đã rõ ràng và nhất quán với màn hình `"Đã Tải"` (`DownloadsScreen.kt`).

---

### 4. Verified Versions Table

Task này không thêm mới và không thay đổi bất kỳ dependency nào trong `app/build.gradle.kts`. Các thư viện liên quan đã được xác minh trực tuyến (tháng 11/2026):

| Thư viện | Version hiện tại (`app/build.gradle.kts`) | Version đề xuất | Latest đã xác minh (2026) | Nguồn URL | Tương thích? |
| :--- | :--- | :--- | :--- | :--- | :--- |
| Kotlin (`org.jetbrains.kotlin`) | `2.4.21` | `2.4.21` (Giữ nguyên) | `2.4.21` | `https://kotlinlang.org/docs/releases.html` | Có (`minSdk 26`, JVM 17) |
| Jetpack Compose BOM (`androidx.compose:compose-bom`) | `2026.05.01` | `2026.05.01` (Giữ nguyên) | `2026.08.00` | `https://developer.android.com/jetpack/compose/bom/bom-mapping` | Có (Giữ nguyên theo Minimal Diffs) |
| Room 3 (`androidx.room3:room3-runtime`) | `3.0.3` | `3.0.3` (Giữ nguyên) | `3.0.3` | `https://developer.android.com/jetpack/androidx/releases/room` | Có (`Flow` invalidation tracker hoạt động tự động) |
| AndroidX Lifecycle (`lifecycle-runtime-compose`, `lifecycle-viewmodel-compose`) | `2.10.0` | `2.10.0` (Giữ nguyên) | `2.11.0` | `https://developer.android.com/jetpack/androidx/releases/lifecycle` | Có (`collectAsStateWithLifecycle`) |
| Kotlinx Coroutines (`kotlinx-coroutines-android` / `test`) | `1.11.0` | `1.11.0` (Giữ nguyên) | `1.11.0` | `https://kotlinlang.org/docs/releases.html` | Có |

---

### 5. Files Cần Chỉnh Sửa / Tạo Mới & Caller-First Design Sketch

#### Bảng phân loại file

| Nhãn | File | Tầng | Ghi chú (file nhạy cảm → lý do) |
| :--- | :--- | :--- | :--- |
| `[MODIFY]` | `app/src/main/java/com/personal/apptruyen/data/repository/StoryRepository.kt` | `data/repository` | Bảo toàn `isDownloaded`, `title` và `url` đã gộp từ `existingMap` trong danh sách `List<Chapter>` trả về của `mergeAndInsertChapters`. |
| `[MODIFY]` | `app/src/main/java/com/personal/apptruyen/ui/detail/StoryDetailViewModel.kt` | `ui` (ViewModel) | Thêm `downloadedChapterCount: Int = 0`, `effectiveTotalChapters: Int`, `downloadedSummaryText: String?` vào `DetailState`; cập nhật ở Phase 1 và `observeChapters(story.id)`. |
| `[NEW]` | `app/src/main/java/com/personal/apptruyen/ui/detail/DownloadedChaptersStatusBanner.kt` | `ui` (Composable) | Composable hiển thị thẻ trạng thái số chương đã tải (`Surface` bo góc `12.dp` + icon `Icons.Default.DownloadDone` màu `StatusDownloaded` + text tiếng Việt), tách file riêng để tránh tăng kích thước `StoryDetailScreen.kt`. |
| `[MODIFY]` | `app/src/main/java/com/personal/apptruyen/ui/detail/StoryDetailScreen.kt` | `ui` (Composable) | Gọi `DownloadedChaptersStatusBanner` trong `ActionButtonsSection`, hiển thị `"Đã tải: $downloadedChapters chương"` trong `DownloadRangeDialog`, badge `"$downloadedChapters chương đã tải"` trong `HeroSection` và tiêu đề `"Danh sách chương"`. |
| `[MODIFY]` | `app/src/test/java/com/personal/apptruyen/ui/detail/StoryDetailViewModelTest.kt` | `test` | **[File nhạy cảm — Test Integrity Guard `app/src/test/**`]**: Chỉ bổ sung `@Test` mới kiểm chứng `downloadedChapterCount`, `downloadedSummaryText`, cập nhật reactive qua `MutableSharedFlow` của `observeChapters` và tính độc lập với `DownloadService.downloadState`; giữ nguyên 100% các test và assert hiện có. |
| `[MODIFY]` | `app/src/test/java/com/personal/apptruyen/data/repository/StoryRepositoryTest.kt` | `test` | **[File nhạy cảm — Test Integrity Guard `app/src/test/**`]**: Bổ sung assert kiểm chứng `getFirstPageChapterList` / `mergeAndInsertChapters` bảo toàn `isDownloaded = true` và `title` đã tải trên danh sách `Chapter` trả về; giữ nguyên 100% các test hiện có. |
| `[MODIFY]` | `docs/architecture.md`, `docs/progress.md`, `docs/changelog.md`, `docs/plans/README.md` | `docs` | Cập nhật cấu trúc thư mục (`DownloadedChaptersStatusBanner.kt`), tiến độ, lịch sử thay đổi và bảng trạng thái kế hoạch theo `.agents/rules/06-docs.md`. |

#### Caller-First Design Sketch

```kotlin
// 1. Phía Repository (StoryRepository.kt:631-655)
val existingChapters = chapters.filter { ch -> existingMap[ch.chapterNumber] != null }
for (ch in existingChapters) {
    val existing = existingMap[ch.chapterNumber] ?: continue
    val titleToUpdate =
        if (existing.isDownloaded && existing.title.isNotBlank()) {
            existing.title
        } else {
            ch.title.ifBlank { existing.title }
        }
    val urlToUpdate = ch.url.ifBlank { existing.url }
    if (titleToUpdate != existing.title || urlToUpdate != existing.url) {
        chapterDao.updateChapterMetadata(storyId, ch.chapterNumber, titleToUpdate, urlToUpdate)
    }
}
...
chapters.map { ch ->
    val existing = existingMap[ch.chapterNumber]
    if (existing != null) {
        val mergedTitle =
            if (existing.isDownloaded && existing.title.isNotBlank()) {
                existing.title
            } else {
                ch.title.ifBlank { existing.title }
            }
        ch.copy(
            storyId = storyId,
            title = mergedTitle,
            url = ch.url.ifBlank { existing.url },
            isDownloaded = ch.isDownloaded || existing.isDownloaded,
        )
    } else if (ch.storyId == storyId) {
        ch
    } else {
        ch.copy(storyId = storyId)
    }
}

// 2. Phía ViewModel State (StoryDetailViewModel.kt)
data class DetailState(
    val story: Story? = null,
    val chapters: ImmutableList<Chapter> = persistentListOf(),
    val displayedChapters: ImmutableList<Chapter> = persistentListOf(),
    val totalChapterCount: Int = 0,
    val downloadedChapterCount: Int = 0,
    val canLoadMoreChapters: Boolean = false,
    val readingProgress: ReadingProgress? = null,
    val isLoading: Boolean = true,
    val error: String? = null,
    val isDownloading: Boolean = false,
    val downloadProgress: DownloadProgress? = null,
    val storyReplacementsEnabled: Boolean = false,
    val storyReplacements: ImmutableList<Pair<String, String>> = persistentListOf(),
    val showStorySettings: Boolean = false,
) {
    val lastReadChapter: Int?
        get() = readingProgress?.lastChapterNumber?.takeIf { it > 0 }

    val effectiveTotalChapters: Int
        get() = maxOf(story?.totalChapters ?: 0, totalChapterCount)

    val downloadedSummaryText: String?
        get() =
            when {
                downloadedChapterCount <= 0 -> null
                effectiveTotalChapters > 0 -> "Đã tải $downloadedChapterCount / $effectiveTotalChapters chương"
                else -> "$downloadedChapterCount chương đã tải"
            }
}

// 3. Phía Composable mới (DownloadedChaptersStatusBanner.kt) và Screen Caller (StoryDetailScreen.kt)
@Composable
internal fun DownloadedChaptersStatusBanner(
    summaryText: String,
    modifier: Modifier = Modifier,
) { ... }

// Trong StoryDetailScreen.kt:
val effectiveTotalChapters = state.effectiveTotalChapters

HeroSection(
    story = story,
    totalChapters = effectiveTotalChapters,
    downloadedChapters = state.downloadedChapterCount,
)

ActionButtonsSection(
    story = story,
    firstChapter = state.chapters.firstOrNull(),
    lastReadChapterNumber = lastChapterNum,
    hasChapters = state.chapters.isNotEmpty(),
    downloadedSummaryText = state.downloadedSummaryText,
    onReadChapter = onReadChapter,
    onContinueReading = { chNum ->
        onReadChapter(story.id, chNum, viewModel.resolveChapterUrlForReading(chNum))
    },
    onDownloadRange = { showDownloadDialog = true },
    onDownloadAll = { viewModel.downloadAll() },
)

// Trong DownloadRangeDialog (khi downloadedChapters > 0):
Text(
    "Đã tải: $downloadedChapters chương",
    style = MaterialTheme.typography.labelMedium,
    color = MaterialTheme.colorScheme.primary,
)

// 4. Phía Unit Test Caller (StoryDetailViewModelTest.kt)
@Test
fun `loadStoryDetail sets initial downloadedChapterCount in Phase 1 and updates reactively via observeChapters`() = runTest {
    val chaptersFlow = MutableSharedFlow<List<Chapter>>()
    every { repo.observeChapters("s1") } returns chaptersFlow
    // Sau Phase 1 (trước khi chaptersFlow phát): state.downloadedChapterCount == 1, state.downloadedSummaryText == "Đã tải 1 / 3 chương"
    // Khi chaptersFlow.emit(list3ChaptersDownloaded): state.downloadedChapterCount == 3, state.downloadedSummaryText == "Đã tải 3 / 3 chương"
}
```

---

### 6. Các Bước Thực Hiện

- [ ] **Bước 1 — Đồng bộ trạng thái `isDownloaded`, `title`, `url` trong `StoryRepository.mergeAndInsertChapters` (`StoryRepository.kt`)**:
  - Tại `StoryRepository.kt:654`, thay vì trả về `chapters.map { if (it.storyId == storyId) it else it.copy(storyId = storyId) }`, ánh xạ từng phần tử `ch` với `existing = existingMap[ch.chapterNumber]` để bảo toàn `isDownloaded = ch.isDownloaded || existing.isDownloaded`, `title` (giữ `existing.title` khi `existing.isDownloaded && existing.title.isNotBlank()`) và `url = ch.url.ifBlank { existing.url }` (chỉ dùng các trường có thật của domain model `Chapter`).
- [ ] **Bước 2 — Cập nhật `DetailState` và luồng dữ liệu trong `StoryDetailViewModel.kt`**:
  - Thêm `val downloadedChapterCount: Int = 0` và 2 thuộc tính tính toán `effectiveTotalChapters: Int`, `downloadedSummaryText: String?` vào `DetailState`.
  - Trong `loadStoryDetail()` Phase 1 (`StoryDetailViewModel.kt:170-184`): tính `initialDownloadedCount = maxOf(firstPageChapters.count { it.isDownloaded }, displayPage.count { it.isDownloaded })` và gán vào `downloadedChapterCount`.
  - Trong `observeChapters(story.id)` (`StoryDetailViewModel.kt:188-203`): bổ sung `downloadedChapterCount = updatedChapters.count { it.isDownloaded }` vào `s.copy(...)` (giữ nguyên toàn bộ các trường hiện có bao gồm `canLoadMoreChapters = s.displayedChapters.size < updatedChapters.size`).
  - Giữ nguyên `observeDownloadService()` (`StoryDetailViewModel.kt:335-368`) không thay đổi để Room DB là Single Source of Truth duy nhất cho `downloadedChapterCount`.
  - Chạy `.\gradlew.bat compileDebugKotlin` (Tier 1 gate).
- [ ] **Bước 3 — Tạo `DownloadedChaptersStatusBanner.kt` và cập nhật `StoryDetailScreen.kt`**:
  - Tạo file mới `app/src/main/java/com/personal/apptruyen/ui/detail/DownloadedChaptersStatusBanner.kt` chứa `@Composable internal fun DownloadedChaptersStatusBanner(summaryText: String, modifier: Modifier = Modifier)` (dùng `Surface` bo góc `12.dp`, màu `MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f)`, icon `Icons.Default.DownloadDone` màu `StatusDownloaded` với `contentDescription = "Đã tải"`, và text `summaryText`).
  - Trong `StoryDetailScreen.kt`:
    - Dùng `val effectiveTotalChapters = state.effectiveTotalChapters` tại dòng 135.
    - Cập nhật `HeroSection`: thêm tham số `downloadedChapters: Int = 0`; bọc badge số chương trong `Row(horizontalArrangement = Arrangement.spacedBy(8.dp))` và khi `downloadedChapters > 0` hiển thị thêm badge `"$downloadedChapters chương đã tải"`.
    - Cập nhật `ActionButtonsSection`: thêm tham số `downloadedSummaryText: String? = null`; ngay bên dưới `Row` chứa 2 nút `"Tải khoảng"` và `"Tải tất cả"`, khi `downloadedSummaryText != null`, gọi `DownloadedChaptersStatusBanner(summaryText = downloadedSummaryText)`.
    - Cập nhật tiêu đề danh sách chương (`StoryDetailScreen.kt:256-261`): hiển thị `"Danh sách chương (${state.totalChapterCount} • ${state.downloadedChapterCount} đã tải)"` khi `state.downloadedChapterCount > 0`.
    - Cập nhật `DownloadRangeDialog` (`StoryDetailScreen.kt:314-323, 892-968`): thêm tham số `downloadedChapters: Int = 0`; khi `downloadedChapters > 0`, hiển thị dòng `"Đã tải: $downloadedChapters chương"` trong phần nội dung hộp thoại.
  - Chạy `.\gradlew.bat compileDebugKotlin` (Tier 1 gate).
- [ ] **Bước 4 — Bổ sung Unit Tests trong `StoryDetailViewModelTest.kt` và `StoryRepositoryTest.kt`**:
  - Trong `StoryRepositoryTest.kt`: bổ sung kiểm chứng `assertTrue(result.first[0].isDownloaded)`, `assertFalse(result.first[1].isDownloaded)` và `assertEquals("Chương 1: Ly hương", result.first[0].title)` vào test `mergeAndInsertChapters preserves title for downloaded chapters`.
  - Trong `StoryDetailViewModelTest.kt`: bổ sung các bài test kiểm chứng:
    1. `DetailState` mặc định có `downloadedChapterCount == 0` và `downloadedSummaryText == null`; khi `downloadedChapterCount > 0` thì `downloadedSummaryText` trả về `"Đã tải X / Y chương"` (khi `effectiveTotalChapters > 0`) hoặc `"X chương đã tải"` (khi `effectiveTotalChapters == 0`).
    2. Dùng `MutableSharedFlow<List<Chapter>>` cho `repo.observeChapters("s1")` để xác minh trạng thái trung gian ngay sau Phase 1 (`downloadedChapterCount == 1`) và trạng thái sau khi `observeChapters` phát danh sách chương mới (`downloadedChapterCount == 3`, `displayedChapters.all { it.isDownloaded } == true`).
    3. Dùng `mockkObject(DownloadService.Companion)` + `MutableStateFlow<DownloadService.DownloadState>` stub cho `DownloadService.downloadState` trước khi khởi tạo VM (và `unmockkObject` trong `finally`) để xác minh khi `DownloadService.downloadState` chuyển qua `Downloading` → `Completed(downloaded = 5)` hoặc `Cancelled(downloaded = 5)` (kể cả khi DB có `0` chương đã tải sau khi xóa), `isDownloading` và `downloadProgress` cập nhật đúng nhưng `downloadedChapterCount` chỉ tuân theo dữ liệu từ Room DB (`observeChapters`), không bị ghi đè bởi `downloadState.downloaded`.
- [ ] **Bước 5 — Chạy Quality Gate Tier 2 & Cập nhật tài liệu**:
  - Chạy `.\gradlew.bat ktlintCheck; .\gradlew.bat testDebugUnitTest; .\gradlew.bat assembleDebug`.
  - Cập nhật `docs/architecture.md`, `docs/progress.md`, `docs/changelog.md`, `docs/plans/README.md` và chuyển trạng thái plan sang `Completed`.

---

### 7. Test Contract

| # | Hành vi (ngôn ngữ nghiệp vụ) | Input | Kết quả mong đợi / thông báo tiếng Việt |
| :---: | :--- | :--- | :--- |
| **TC-1** | Trạng thái mặc định khi truyện chưa tải chương nào | `DetailState(downloadedChapterCount = 0, totalChapterCount = 100)` | `downloadedChapterCount == 0`, `downloadedSummaryText == null` (không hiển thị nhãn đã tải trên UI). |
| **TC-2** | Hiển thị tóm tắt số chương đã tải khi biết tổng số chương | `DetailState(story = Story(..., totalChapters = 200), totalChapterCount = 100, downloadedChapterCount = 45)` | `effectiveTotalChapters == 200`, `downloadedSummaryText == "Đã tải 45 / 200 chương"`. |
| **TC-3** | Hiển thị tóm tắt số chương đã tải khi tổng số chương bằng 0 (boundary) | `DetailState(story = Story(..., totalChapters = 0), totalChapterCount = 0, downloadedChapterCount = 12)` | `effectiveTotalChapters == 0`, `downloadedSummaryText == "12 chương đã tải"`. |
| **TC-4** | Cập nhật `downloadedChapterCount` ở Phase 1 và reactive qua `observeChapters` (`MutableSharedFlow`) | Ban đầu `firstPageChapters` có 1/3 chương `isDownloaded = true` (`observeChapters` chưa phát); sau đó `observeChapters` phát danh sách 3/3 chương `isDownloaded = true` | Ngay sau Phase 1: `state.downloadedChapterCount == 1`, `state.downloadedSummaryText == "Đã tải 1 / 3 chương"`. Sau khi `observeChapters` phát: `state.downloadedChapterCount == 3`, `state.downloadedSummaryText == "Đã tải 3 / 3 chương"`, `state.displayedChapters.all { it.isDownloaded } == true`. |
| **TC-5** | `observeDownloadService` cập nhật `isDownloading` / `downloadProgress` và không làm lệch `downloadedChapterCount` của Room DB | Stub `DownloadService.downloadState` bằng `MutableStateFlow`; phát `Downloading("s1", "Truyện 1", DownloadProgress(2, 5, "Chương 2", 0))` rồi phát `Completed("s1", "Truyện 1", downloaded = 5, errors = 0)` và `Cancelled("s1", "Truyện 1", downloaded = 5)` khi Room DB (`observeChapters`) có `0` chương đã tải | Lúc `Downloading`: `state.isDownloading == true`, `state.downloadProgress?.current == 2`. Lúc `Completed` / `Cancelled`: `state.isDownloading == false`, `state.downloadProgress == null`, và `state.downloadedChapterCount == 0` (không bị ghi đè bởi `downloadState.downloaded = 5`). |
| **TC-6** | `StoryRepository.mergeAndInsertChapters` bảo toàn `isDownloaded = true` và `title` đã tải trong danh sách trả về | Chương 1 trong Room DB có `isDownloaded = true, title = "Chương 1: Ly hương"`; Chương 2 có `isDownloaded = false`; dữ liệu cào mới có `isDownloaded = false, title = "Chương 1: Đi xa"` | Kết quả trả về từ `getFirstPageChapterList` có `result.first[0].isDownloaded == true`, `result.first[0].title == "Chương 1: Ly hương"`, và `result.first[1].isDownloaded == false`. |

---

### 8. Verification Plan

#### Unit Tests
- `app/src/test/java/com/personal/apptruyen/ui/detail/StoryDetailViewModelTest.kt`:
  - Kiểm thử đầy đủ **TC-1** → **TC-5**.
  - Lưu ý kỹ thuật test (theo F4):
    - Với **TC-4**: Khởi tạo `val chaptersFlow = MutableSharedFlow<List<Chapter>>()` và stub `every { repo.observeChapters("s1") } returns chaptersFlow` để kiểm tra tách biệt giá trị Phase 1 trước khi gọi `chaptersFlow.emit(...)`.
    - Với **TC-5**: Gọi `mockkObject(DownloadService.Companion)` và stub `every { DownloadService.downloadState } returns fakeDownloadState` (`MutableStateFlow<DownloadService.DownloadState>(DownloadService.DownloadState.Idle)`) **trước** khi khởi tạo `StoryDetailViewModel`, và dọn dẹp bằng `unmockkObject(DownloadService.Companion)` trong khối `finally`.
- `app/src/test/java/com/personal/apptruyen/data/repository/StoryRepositoryTest.kt`:
  - Kiểm thử **TC-6**.

#### Lệnh kiểm chứng (PowerShell 5.1)
```powershell
.\gradlew.bat testDebugUnitTest --tests "com.personal.apptruyen.ui.detail.StoryDetailViewModelTest" --tests "com.personal.apptruyen.data.repository.StoryRepositoryTest"; .\gradlew.bat ktlintCheck; .\gradlew.bat testDebugUnitTest; .\gradlew.bat assembleDebug
```

#### Wiring Probe & Negative Probe (Mục 4.5.3 `evidence-bar.md`)
- **Wiring Probe**: Chạy `.\gradlew.bat testDebugUnitTest --tests "com.personal.apptruyen.ui.detail.StoryDetailViewModelTest"` xác nhận `observeChapters` được nối dây (wired) trực tiếp tới `DetailState.downloadedChapterCount` và `DetailState.downloadedSummaryText`.
- **Negative Probe**: Trong bài test **TC-5**, phát `DownloadService.DownloadState.Completed("s1", "Truyện 1", downloaded = 5, errors = 0)` và `Cancelled("s1", "Truyện 1", downloaded = 5)` khi Room DB có `0` chương đã tải — xác nhận `state.downloadedChapterCount` giữ nguyên `0` (chứng minh trạng thái phiên tải tĩnh của `DownloadService` không thể làm lệch số chương đã tải thực tế từ Room DB).

#### Kiểm thử thủ công trên thiết bị
1. Mở một bộ truyện chưa tải chương nào → kiểm tra phần nút `"Tải khoảng"` / `"Tải tất cả"` không hiện nhãn đã tải.
2. Bấm `"Tải khoảng"` chọn từ chương 1 đến 5 → trong lúc tải thấy thanh tiến độ `DownloadProgressCard`; ngay khi tải xong thanh tiến độ ẩn đi và hiện rõ `"Đã tải 5 / <Tổng> chương"` ngay dưới 2 nút tải truyện, `"5 chương đã tải"` trên `HeroSection`, và `"Danh sách chương (<Tổng> • 5 đã tải)"`.
3. Bấm lại nút `"Tải khoảng"` → trong hộp thoại `"Tải chương"` hiện rõ `"Đã tải: 5 chương"`.
4. Vào tab `"Đã Tải"` xóa dữ liệu tải của truyện rồi mở lại chi tiết truyện → nhãn đã tải biến mất (`0` chương đã tải).

---

### 9. Rủi Ro & Phòng Ngừa

| Rủi ro | Mức (Cao/TB/Thấp) | Technical control (`[SRC]` / Negative Probe) |
| :--- | :---: | :--- |
| **R1**: `DownloadService.downloadState` là `StateFlow` dạng `static` lưu số chương tải của *phiên* (`downloaded`), không phải tổng số chương đã tải trong DB và giữ nguyên giá trị `Completed` sau khi kết thúc; nếu dùng giá trị này để cập nhật `downloadedChapterCount` sẽ làm sai số khi người dùng xóa bản tải ở `DownloadsScreen`. | **Trung bình** | Giữ nguyên `StoryDetailViewModel.observeDownloadService()` (`[SRC]` `StoryDetailViewModel.kt:335-368`) chỉ cập nhật `isDownloading` và `downloadProgress`; `downloadedChapterCount` chỉ lấy duy nhất từ Room DB (`observeChapters` + Phase 1). Kiểm chứng bằng Negative Probe **TC-5** trong `StoryDetailViewModelTest.kt`. |
| **R2**: Ngay khi mới mở `StoryDetailScreen` (Phase 1), `getFirstPageChapterList` trả về danh sách chương vừa cào từ mạng với `isDownloaded = false` trước khi `observeChapters` phát dữ liệu từ Room DB, làm `downloadAll()`/`downloadRange()` lọc nhầm chương trang 1 đã tải hoặc hiển thị `0` ở frame đầu. | **Trung bình** | (1) Trong `StoryRepository.mergeAndInsertChapters` (`[SRC]` `StoryRepository.kt:654`), gộp `isDownloaded = ch.isDownloaded || existing.isDownloaded`, `title`, `url` từ `existingMap` vào danh sách `List<Chapter>` trả về (kiểm chứng bằng **TC-6**). (2) Trong `StoryDetailViewModel.loadStoryDetail()` Phase 1 (`[SRC]` `StoryDetailViewModel.kt:171-183`), tính `initialDownloadedCount = maxOf(firstPageChapters.count { it.isDownloaded }, displayPage.count { it.isDownloaded })` trước khi `observeChapters(story.id)` hội tụ về tổng số chương đã tải toàn truyện. |
| **R3**: Truyện có hàng nghìn chương khiến việc đếm lại `chapters.count { it.isDownloaded }` trên mỗi lần recomposition gây tốn CPU trên main thread, hoặc thêm UI mới làm phình `StoryDetailScreen.kt` (hiện 968 dòng). | **Thấp** | Lưu `downloadedChapterCount: Int` thành trường nguyên thủy trong `DetailState` (chỉ tính 1 lần mỗi khi `observeChapters` phát danh sách mới) và tách composable mới sang file riêng `ui/detail/DownloadedChaptersStatusBanner.kt`. |

---

### 10. Cập Nhật Docs

Theo ma trận tại `.agents/rules/06-docs.md`:
- `docs/architecture.md`: Cập nhật cây thư mục `ui/detail/` thêm `DownloadedChaptersStatusBanner.kt` và cập nhật timestamp.
- `docs/progress.md`: Đánh dấu hoàn thành mục hiển thị số chương đã tải trên màn hình Chi tiết truyện / Phần tải truyện và cập nhật bảng "Lịch sử thay đổi" + timestamp.
- `docs/changelog.md`: Thêm mục dưới `## [Unreleased]` mô tả việc bổ sung hiển thị số chương đã tải (`"Đã tải X / Y chương"`, `"X chương đã tải"`) tại khu vực nút tải truyện (`DownloadedChaptersStatusBanner`), hộp thoại tải khoảng, `HeroSection` và tiêu đề danh sách chương trên `StoryDetailScreen`, cùng đồng bộ `isDownloaded` trong `StoryRepository.mergeAndInsertChapters`.
- `docs/plans/README.md`: Thêm dòng kế hoạch `2026-11-01-show-downloaded-chapter-count-in-detail-implementation-plan.md` vào Bảng Trạng Thái và cập nhật sang `Completed` sau khi hoàn tất triển khai.

## Audit History

<!-- Reviewer chỉ append "### Audit Run N" ở dưới. Không sửa phần Technical Plan. -->

### Audit Run 1

- **Reviewer**: Claude Code CLI (claude-opus-5-5)
- **Ngày**: 2026-11-01
- **Đối tượng**: Technical Plan Revision 1

#### Kiểm Chứng Lỗi Cũ

Không có Audit Run trước. Đây là lượt thẩm định đầu tiên.

#### Đối chiếu các file `[MODIFY]` với code thật

| File | Giả định của plan | Kết quả đối chiếu |
| :--- | :--- | :--- |
| `StoryRepository.kt` | `mergeAndInsertChapters` dòng 601–655, trả về `chapters.map { … copy(storyId) }` ở dòng 654 | KHỚP — `[SRC]` `StoryRepository.kt:601-655`, dòng 654 đúng như mô tả; `existingMap` nạp ở dòng 606-609. |
| `StoryRepository.kt` / `Chapter.kt` | Có thể gộp `downloadedTimestamp = ch.downloadedTimestamp ?: existing.downloadedTimestamp` vào `Chapter` trả về | LỆCH — `[SRC]` `data/model/Chapter.kt:6-13`: `Chapter` chỉ có `storyId, chapterNumber, title, url, content, isDownloaded`, **không có** `downloadedTimestamp`. Mapper `[SRC]` `StoryRepository.kt:848-856` cũng bỏ trường này. Trường chỉ tồn tại trên `ChapterEntity` (`entity/ChapterEntity.kt:27`). |
| `StoryDetailViewModel.kt` | `DetailState` dòng 45–63; Phase 1 dòng 170–184; `observeChapters` dòng 188–203; `observeDownloadService` dòng 335–368 | KHỚP — `[SRC]` `StoryDetailViewModel.kt:45-63, 171-183, 186-203, 335-368`. Biểu thức `canLoadMoreChapters = s.displayedChapters.size < updatedChapters.size` ở dòng 200 đúng như plan mô tả. |
| `StoryDetailScreen.kt` | `effectiveTotalChapters` dòng 135; `ActionButtonsSection` 167–180; tiêu đề 254–261; `DownloadRangeDialog` 314–323 & 892+ | KHỚP — `[SRC]` `StoryDetailScreen.kt:135, 142, 168-179, 257, 315-322, 892-919`. `safeMaxChapters = totalChapters.coerceAtLeast(1)` ở dòng 897, với `totalChapters = state.chapters.size` (dòng 316). |
| `StoryDetailViewModelTest.kt` | Các test hiện hữu khởi tạo `DetailState()` / VM với mock relaxed | KHỚP — `[SRC]` `StoryDetailViewModelTest.kt:41-471`. Lưu ý: không test nào hiện inject giá trị vào `DownloadService.downloadState` (Grep `downloadState` trong `app/src/test` → không có kết quả). |
| `StoryRepositoryTest.kt` | Test `mergeAndInsertChapters preserves title for downloaded chapters` | KHỚP — `[SRC]` `StoryRepositoryTest.kt:516-587`; hiện chỉ assert `result.first.size == 2` (dòng 569) và `coVerify updateChapterMetadata`. Không test nào assert `result.first` bằng danh sách scraper đầu vào (Grep chỉ ra dòng 569, 888 assert size) nên đổi giá trị trả về không phá test cũ. |

#### Phát Hiện Mới (Fresh Findings & Regression Check)

1. **`[MAJOR]` F1 — Bước 1 tham chiếu trường không tồn tại `Chapter.downloadedTimestamp` (lỗi biên dịch).**
   Mục tiêu 1 (dòng 15), Assumption 2 (dòng 75) và Bước 1 (dòng 251) yêu cầu gộp `downloadedTimestamp = ch.downloadedTimestamp ?: existing.downloadedTimestamp` vào `List<Chapter>` trả về. `[SRC]` `data/model/Chapter.kt:6-13` cho thấy domain model `Chapter` không có trường này, nên code theo đúng plan sẽ fail ở Tier 1 gate `compileDebugKotlin`. Plan cũng không khai báo `[MODIFY] Chapter.kt` (và không nên — thêm trường vào domain model không phục vụ mục tiêu hiển thị số chương).
   **Yêu cầu**: bỏ `downloadedTimestamp` khỏi Goal/Assumption/Bước 1; chỉ gộp `isDownloaded = ch.isDownloaded || existing.isDownloaded`, `title` (theo đúng logic `titleToUpdate` dòng 634-639) và `url` (`urlToUpdate` dòng 640). Nên tái sử dụng chính `titleToUpdate`/`urlToUpdate` đã tính trong vòng lặp để tránh lệch logic giữa giá trị ghi DB và giá trị trả về.

2. **`[MAJOR]` F2 — Thay đổi logic `canLoadMoreChapters` trong `observeChapters` không có Test Contract.**
   Assumption 3 (dòng 76-77) và Bước 2 (dòng 255) đổi `canLoadMoreChapters` từ `s.displayedChapters.size < updatedChapters.size` sang `newDisplayed.size < updatedChapters.size` (`[SRC]` `StoryDetailViewModel.kt:195-200`). Đây là thay đổi hành vi có thật: ví dụ `s.displayedChapters.size = 50`, `updatedChapters.size = 80` → cũ trả `true` (hiện spinner và gọi `loadMoreChapters` thừa, `[SRC]` `StoryDetailScreen.kt:273-296`), mới trả `false`. Nhưng §7 Test Contract (TC-1…TC-6) không có ca nào kiểm chứng hành vi này, vi phạm yêu cầu test cho logic mới tại `.agents/rules/01-coding.md`. Thay đổi này cũng nằm ngoài mục tiêu "hiển thị số chương đã tải" mà không được nêu trong Goal.
   **Yêu cầu**: hoặc bổ sung TC (ví dụ Phase 1 `displayPage` 50 chương, `observeChapters` phát 80 chương → `displayedChapters.size == 80`, `canLoadMoreChapters == false`), hoặc tách thay đổi này khỏi plan.

3. **`[MINOR]` F3 — Lý do cho nhánh `maxOf(s.downloadedChapterCount, downloadState.downloaded)` không đúng với code, và ngữ nghĩa `downloaded` khác `downloadedChapterCount`.**
   Plan nói nhánh này chống "nháy về `0`" (dòng 16). Tuy nhiên theo thiết kế của chính plan, `downloadedChapterCount` chỉ được ghi bởi Phase 1 và `observeChapters`; nhánh `Completed`/`Cancelled` cũ (`[SRC]` `StoryDetailViewModel.kt:356-365`) chỉ đặt `isDownloading`/`downloadProgress`, không có gì reset số đếm về 0. Ngoài ra `downloaded` là số chương tải **trong phiên** (`[SRC]` `DownloadService.kt:211-213, 301`), không phải tổng số chương đã tải của truyện; `maxOf` với số phiên chỉ có thể làm số hiển thị *cao hơn* DB (ví dụ người dùng xóa bản tải ở tab "Đã Tải" trong lúc phiên đang chạy). Khuyến nghị bỏ nhánh này, giữ Room (`observeChapters`) là nguồn sự thật duy nhất; khi đó TC-5 rút gọn thành: `Completed`/`Cancelled` (cũ hoặc mới) không làm thay đổi `downloadedChapterCount`.

4. **`[MINOR]` F4 — TC-5 không mô tả cách inject trạng thái vào `DownloadService.downloadState`.**
   `_downloadState` là `private` trong `companion object` (`[SRC]` `DownloadService.kt:69-70`) và `observeDownloadService()` được gọi trong `init` (`[SRC]` `StoryDetailViewModel.kt:71-75`). Test cần `mockkObject(DownloadService.Companion)` + `every { DownloadService.downloadState } returns fakeFlow` (một `MutableStateFlow` do test giữ) **trước** khi khởi tạo VM, và `unmockkObject` trong `finally` (theo mẫu `StoryDetailViewModelTest.kt:176, 237`). Tương tự TC-4 cần `MutableSharedFlow`/`MutableStateFlow` cho `observeChapters` để quan sát được trạng thái trung gian sau Phase 1 (với `UnconfinedTestDispatcher` + `flowOf` như dòng 377, trạng thái Phase 1 bị ghi đè ngay). Nên ghi rõ trong §8.

5. **`[MINOR]` F5 — Ba mẫu số khác nhau cho cùng một khái niệm trên cùng màn hình.**
   Thẻ trạng thái dùng `effectiveTotalChapters = maxOf(story.totalChapters, totalChapterCount)`; tiêu đề danh sách dùng `state.totalChapterCount`; `DownloadRangeDialog` dùng `safeMaxChapters` = `state.chapters.size.coerceAtLeast(1)` (`[SRC]` `StoryDetailScreen.kt:135, 257, 316, 897`). Khi Phase 2 crawl chưa xong hoặc `story.totalChapters` lớn hơn số chương trong DB, người dùng thấy "Đã tải 5 / 200 chương" ở thẻ và "Đã tải: 5 / 100 chương" trong hộp thoại. Ở Phase 1, `chapters = firstPageChapters` (`[SRC]` `StoryDetailViewModel.kt:177`) có thể nhỏ hơn `displayPage` (100 chương từ DB) mà `initialDownloadedCount` lấy `maxOf` của cả hai, nên có thể xuất hiện tạm thời "Đã tải: 100 / 50". Khuyến nghị thống nhất một mẫu số, hoặc trong hộp thoại chỉ hiển thị "Đã tải $downloadedChapters chương" (không mẫu số).

6. **`[MINOR]` F6 — Số đếm Phase 1 chỉ phản ánh trang đầu.**
   `initialDownloadedCount` chỉ đếm trên `firstPageChapters`/`displayPage` (tối đa 100 chương), trong khi `ChapterDao.getDownloadedChapterCount(storyId)` đã tồn tại (`[SRC]` `ChapterDao.kt:45-46`). Với truyện có 300 chương đã tải, Phase 1 hiển thị 100 cho tới khi `observeChapters` phát (thường rất nhanh vì Room phát truy vấn ban đầu ngay). Chấp nhận được vì tạm thời; ghi nhận để plan không mô tả giá trị Phase 1 là "chuẩn xác" (dòng 75).

7. **`[MINOR]` F7 — `StoryDetailScreen.kt` đã vượt ngưỡng 600 dòng (hiện ~968 dòng).**
   `.agents/rules/01-coding.md:107,113` miễn trừ tách file cũ khi không có plan, nhưng plan thêm composable mới `DownloadedChaptersStatusBanner`. Khuyến nghị đặt composable mới trong file riêng cùng package `ui/detail/` để không tăng thêm kích thước file đang vượt ngưỡng.

#### Mental Simulation Matrix (S1–S6 + Domain)

| Kịch bản | Kết quả | Bằng chứng | Chi tiết |
| :--- | :---: | :--- | :--- |
| **S1** Cold-start & Build | **FAIL** | `[SRC]` `Chapter.kt:6-13`; `[CMD]` `cmd.exe /d /c gradlew.bat compileDebugKotlin` (Exit: 0, baseline) | Baseline build thành công, nhưng Bước 1 tham chiếu `Chapter.downloadedTimestamp` không tồn tại → sẽ fail compile (F1). Không thêm dependency; `Icons.Default.DownloadDone` đã được dùng sẵn (plan `[SRC]` dòng 751-758, Grep xác nhận màn hình đã import). |
| **S2** Lifecycle & Teardown | PASS | `[SRC]` `StoryDetailViewModel.kt:186-203, 335-367` | Không thêm coroutine/Job mới; `downloadedChapterCount` được tính trong các collector đã có (`launchIn(viewModelScope)`). Không thêm tài nguyên cần giải phóng. |
| **S3** Database & Temporal | PASS | `[SRC]` `AppDatabase.kt:22` (`version = 9`); `ChapterDao.kt:10-13, 168-169` | Không đổi schema/entity. `getChaptersByStory` là Flow Room, phát lại khi `updateChapterContent` (dòng 125-143) hoặc `deleteAllChapterContent` (dòng 168-169) chạy. Timeline bên dưới. |
| **S4** Cross-Task State Flow | PASS (có điều kiện F1, F3) | `[SRC]` `StoryRepository.kt:601-655, 662-717`; Grep `getChapterList\(|getFirstPageChapterList\(` trong `app/src/main` | Chữ ký `IStoryRepository` không đổi. Caller thật của `mergeAndInsertChapters` chỉ là `getFirstPageChapterList` (VM dòng 164), `loadRemainingChapters` (bỏ giá trị trả về, dòng 694-696) và `getChapterList` (không có caller trong `app/src/main` ngoài repository). Việc gộp `isDownloaded` vào giá trị trả về làm `downloadAll`/`downloadRange` (`[SRC]` VM dòng 277-296) lọc đúng ngay từ Phase 1 — tác động tích cực. Nguồn sự thật vẫn là Room nếu bỏ nhánh `maxOf` (F3). |
| **S5** Security & Privacy | PASS | `[SRC]` `StoryDetailViewModel.kt:335-368`; `StoryDetailScreen.kt:131-323` | Không chạm cookie/auth, Manifest, WebView, backup, log. Chuỗi hiển thị chỉ chứa số nguyên. |
| **S6** External Resilience | PASS | `[SRC]` `StoryRepository.kt:666-681`; `DownloadService.kt:301-325` | Khi mạng lỗi, `getFirstPageChapterList` trả cache từ `getChaptersByStoryOnce` (đã có `isDownloaded`) → số đếm Phase 1 vẫn đúng offline. Khi tải dừng giữa chừng (403/429/lỗi), các chương đã lưu vẫn được `observeChapters` phản ánh. |
| **Domain** | PASS (MINOR F5, F6, F7) | `[SRC]` `StoryDetailScreen.kt:135, 257, 316, 897` | UI text tiếng Việt. Hiệu năng: `count { it.isDownloaded }` chạy trong collector, không trong composable. Lệch mẫu số giữa thẻ/hộp thoại/tiêu đề (F5). |

#### Adversarial Timelines

```text
S3 — Ghi đồng thời: DownloadService lưu chương + Phase 2 crawl merge cùng lúc
T1: DownloadService gọi chapterDao.saveChapterContent(A, 5) → @Transaction: insertChapterIfNotExists + updateChapterContent (isDownloaded = 1) [ChapterDao.kt:92-143].
T2: Song song, loadRemainingChapters gọi mergeAndInsertChapters(batch chứa chương 5) trong withWriteTransaction; existingMap đọc trước hoặc sau T1 tùy thứ tự khóa ghi của Room [StoryRepository.kt:605-609].
T3a (merge đọc trước T1): existingMap[5].isDownloaded = false → giá trị trả về có isDownloaded = false, nhưng loadRemainingChapters bỏ giá trị trả về [StoryRepository.kt:694-696]; updateChapterMetadata chỉ đổi title/url, không đụng isDownloaded/content [ChapterDao.kt:75-86].
T3b (merge đọc sau T1): giữ title đã tải [StoryRepository.kt:634-639].
T4: Room InvalidationTracker phát lại getChaptersByStory → observeChapters đếm lại từ DB.
Kết cục: downloadedChapterCount hội tụ về giá trị DB; không mất dữ liệu → AN TOÀN.
```

```text
S5 — TOCTOU trạng thái tĩnh DownloadService giữa hai ViewModel
T1: Phiên tải truyện A kết thúc → DownloadService._downloadState = Completed(A, downloaded = 10) và giữ nguyên [DownloadService.kt:69-70, 301].
T2: Người dùng xóa bản tải A ở tab "Đã Tải" → deleteAllChapterContent(A) đặt isDownloaded = 0 [ChapterDao.kt:168-169].
T3: Mở lại chi tiết A → VM mới, isDownloading = false; collector của StateFlow nhận ngay Completed(A, 10) [StoryDetailViewModel.kt:335-367].
T4 (theo plan Rev 1): nhánh isDownloading == false giữ nguyên count; observeChapters đặt 0 → AN TOÀN.
T4' (biến thể còn hở): VM đang mở với phiên tải A chạy (isDownloading = true, count từ DB = 10); người dùng chuyển sang tab "Đã Tải" xóa A (count DB → 0, observeChapters đặt 0), sau đó service phát Cancelled(A, downloaded = 10) → maxOf(0, 10) = 10 → hiển thị "Đã tải 10 / N" trong khi DB có 0 (sai cho tới lần phát kế tiếp của Room).
Kết cục: Không lộ dữ liệu nhạy cảm (S5 PASS), nhưng T4' cho thấy nhánh maxOf có thể làm sai số → khuyến nghị F3.
```

```text
Bất đồng bộ — Phase 1 vs observeChapters
T1: Phase 1 đặt chapters = firstPageChapters (≤ 1 trang), displayedChapters = displayPage (100 chương DB), downloadedChapterCount = maxOf(...) [StoryDetailViewModel.kt:174-183].
T2: observerJob đăng ký observeChapters; Room phát truy vấn ban đầu → downloadedChapterCount = tổng thật.
Cửa sổ giữa T1 và T2: số đếm có thể thấp hơn thật (F6) và mẫu số hộp thoại có thể nhỏ hơn tử số (F5) nếu hộp thoại được mở trong cửa sổ này.
Kết cục: Tạm thời, tự hội tụ → MINOR.
```

#### Commands Executed

- `### [CMD] git status --short` — `Exit: 0` — chỉ có file plan untracked; chưa có thay đổi code.
- `### [CMD] git diff --stat` — `Exit: 0` — rỗng.
- `### [CMD] cmd.exe /d /c gradlew.bat compileDebugKotlin` — `Exit: 0` — `BUILD SUCCESSFUL in 35s` (baseline trước thay đổi; 3 cảnh báo deprecation ở `SettingsScreen.kt`, không liên quan).
- `### [CMD] cmd.exe /d /c gradlew.bat ktlintCheck` — `Exit: 0` — `BUILD SUCCESSFUL in 889ms`.
- `### [CMD] cmd.exe /d /c gradlew.bat testDebugUnitTest` — `Exit: 0` — `BUILD SUCCESSFUL in 1m 39s` (baseline).
- `### [CMD] node --test .agents/scripts/code-freeze-guard.test.js` — `Exit: 0` — `pass 36, fail 0`.
- `UNVERIFIED`: biên dịch code sau khi áp dụng Bước 1 — lệnh đề xuất `.\gradlew.bat compileDebugKotlin` sau khi sửa F1.

#### Kết luận

Còn 2 lỗi `[MAJOR]` (F1: tham chiếu trường `Chapter.downloadedTimestamp` không tồn tại → fail compile; F2: thay đổi logic `canLoadMoreChapters` không có Test Contract) và S1 FAIL. Planner cần sửa F1, F2 trong Revision 2; khuyến nghị xử lý thêm F3 (bỏ nhánh `maxOf` theo số phiên) và F4–F7.

[CHANGES_REQUESTED]

### Audit Run 2

- **Reviewer**: Claude Code CLI (claude-opus-5-5)
- **Ngày**: 2026-11-01
- **Đối tượng**: Technical Plan Revision 2

#### Kiểm Chứng Lỗi Cũ

Audit Run 1 kết luận CHANGES_REQUESTED. Từng lỗi được kiểm lại trên code thật, không kế thừa kết luận cũ.

| Mã | Mức (Run 1) | Trạng thái | Bằng chứng trên code thật |
| :--- | :---: | :---: | :--- |
| F1 — tham chiếu `Chapter.downloadedTimestamp` | MAJOR | **ĐÃ SỬA** | `[SRC]` `data/model/Chapter.kt:6-13`: `Chapter` chỉ có `storyId, chapterNumber, title, url, content, isDownloaded`. Rev 2 Bước 1 và Caller-First Sketch chỉ dùng `storyId`, `title`, `url`, `isDownloaded` qua `ch.copy(...)` — đều là trường có thật. `downloadedTimestamp` trong Rev 2 chỉ còn xuất hiện trong mô tả câu SQL của `ChapterDao.kt:11, 16` (đúng với code). `existing` là `ChapterEntity` có `isDownloaded`, `title`, `url` (`StoryRepository.kt:606-609, 633-640`). |
| F2 — đổi `canLoadMoreChapters` không có Test Contract | MAJOR | **ĐÃ SỬA** | Rev 2 đưa thay đổi này ra Out of Scope và Bước 2 ghi giữ nguyên `canLoadMoreChapters = s.displayedChapters.size < updatedChapters.size`, khớp `[SRC]` `StoryDetailViewModel.kt:200`. Không còn thay đổi hành vi nào cần TC. |
| F3 — nhánh `maxOf(..., downloadState.downloaded)` | MINOR | **ĐÃ SỬA** | Rev 2 giữ nguyên `observeDownloadService()`; `[SRC]` `StoryDetailViewModel.kt:356-365` nhánh `Completed`/`Cancelled` chỉ đặt `isDownloading = false, downloadProgress = null`. Room (`observeChapters`) là nguồn duy nhất cho `downloadedChapterCount`. |
| F4 — cách inject `DownloadService.downloadState` | MINOR | **ĐÃ SỬA** | §8 mô tả `mockkObject(DownloadService.Companion)` + `every { DownloadService.downloadState } returns fake` trước khi khởi tạo VM. Khả thi: `[SRC]` `DownloadService.kt:69-70` (`downloadState` là `val` public trên companion), `StoryDetailViewModel.kt:71-75` (gọi trong `init`), test đã import `mockkObject`/`unmockkObject`/`DownloadService` (`StoryDetailViewModelTest.kt:13, 19-20`). TC-4 dùng `MutableSharedFlow` để quan sát trạng thái sau Phase 1. |
| F5 — ba mẫu số khác nhau | MINOR | **SỬA MỘT PHẦN** | Hộp thoại đã bỏ mẫu số (khắc phục trường hợp "100 / 50"). Còn lại: thẻ trạng thái dùng `effectiveTotalChapters` (`maxOf(story.totalChapters, totalChapterCount)`, khớp `[SRC]` `StoryDetailScreen.kt:135`) trong khi tiêu đề danh sách dùng `state.totalChapterCount` (`StoryDetailScreen.kt:257`). Xem N2. |
| F6 — số đếm Phase 1 chỉ là trang đầu | MINOR | **ĐÃ SỬA** (mô tả) | Rev 2 Assumption 2 gọi đúng là "số đếm tạm thời của trang đầu"; `[SRC]` `StoryDetailViewModel.kt:171-172, 186-203` xác nhận `observeChapters` đăng ký ngay sau Phase 1. |
| F7 — `StoryDetailScreen.kt` vượt ngưỡng | MINOR | **ĐÃ SỬA** (một phần chấp nhận được) | Composable mới tách ra `DownloadedChaptersStatusBanner.kt`. `StoryDetailScreen.kt` hiện 968 dòng (`[SRC]` `StoryDetailScreen.kt:968`) vẫn tăng thêm vài dòng (badge HeroSection, tiêu đề, dòng hộp thoại) — được miễn trừ theo `[SRC]` `.agents/rules/01-coding.md:113`. |

#### Đối chiếu các file `[MODIFY]` với code thật (Rev 2)

| File | Giả định của plan | Kết quả |
| :--- | :--- | :--- |
| `StoryRepository.kt` | `mergeAndInsertChapters` 601–655, `existingMap` 606–609, `titleToUpdate` 634–639, `urlToUpdate` 640, return ở 654; caller 669, 695, 706 | KHỚP — `[SRC]` `StoryRepository.kt:601-655, 669, 695, 706` (plan ghi 705 cho `getChapterList`, thực tế gọi ở dòng 706 — lệch 1 dòng, không ảnh hưởng). Nhánh offline `cached.map { it.toDomain() }` (dòng 674-676) đã có `isDownloaded`. |
| `StoryDetailViewModel.kt` | `DetailState` 45–63, Phase 1 171–183, observer 186–203, `observeDownloadService` 335–368 | KHỚP — `[SRC]` các dòng tương ứng. `Story.totalChapters: Int = 0` (`[SRC]` `data/model/Story.kt:14`) nên `story?.totalChapters ?: 0` trong `effectiveTotalChapters` hợp lệ. |
| `StoryDetailScreen.kt` | dòng 135, 142, 168-179, 257, 315-322, 329-331 (HeroSection), 493-508 (badge), 515-598 (ActionButtonsSection), 892-968 (dialog) | KHỚP — `[SRC]` đã đọc. `HeroSection`, `ActionButtonsSection`, `DownloadRangeDialog` đều `private` (`StoryDetailScreen.kt:329, 515, 892`) nên thêm tham số có default không ảnh hưởng caller khác. |
| `DownloadedChaptersStatusBanner.kt` (`[NEW]`) | dùng `Icons.Default.DownloadDone`, `StatusDownloaded` | KHỚP — `StatusDownloaded` tồn tại `[SRC]` `ui/theme/Color.kt:77`; `Icons.Default.DownloadDone` đã dùng sẵn `[SRC]` `StoryDetailScreen.kt:753` nên thư viện icon đã có trong classpath. File mới cần import tường minh `androidx.compose.material.icons.filled.DownloadDone` và `com.personal.apptruyen.ui.theme.StatusDownloaded`. |
| `StoryDetailViewModelTest.kt` | thêm test, giữ test cũ | KHỚP — test cũ chỉ dùng `DetailState(...)` với named args (`StoryDetailViewModelTest.kt:43, 72-76`) nên thêm trường có default không phá test. Mẫu stub `observeChapters`/`observeStory`/`getChapterCount` có sẵn (dòng 145-149, 203-207). |
| `StoryRepositoryTest.kt` | thêm assert vào test `mergeAndInsertChapters preserves title for downloaded chapters` | KHỚP — `[SRC]` `StoryRepositoryTest.kt:516-587`: fixture chương 1 `isDownloaded = true, title = "Chương 1: Ly hương"`, chương 2 `isDownloaded = false`; với Bước 1, `result.first[0].title == "Chương 1: Ly hương"`, `result.first[0].isDownloaded == true`, `result.first[1].isDownloaded == false` — các assert TC-6 sẽ đúng. |

#### Phát Hiện Mới (Fresh Findings & Regression Check)

1. **`[MINOR]` N1 — Bước 1 sao chép logic `titleToUpdate`/`urlToUpdate` thay vì tái sử dụng.**
   Sketch tính lại `mergedTitle` và `url = ch.url.ifBlank { existing.url }` trong `chapters.map { ... }`, trùng với `[SRC]` `StoryRepository.kt:634-640`. Hiện hai đoạn giống nhau nên không có lỗi, nhưng nếu sau này chỉ sửa một chỗ thì giá trị trả về sẽ lệch giá trị ghi DB. Khuyến nghị tách hàm `private fun mergedTitle(existing: ChapterEntity, ch: Chapter)` (hoặc tính map kết quả trong vòng lặp hiện có) và dùng cho cả hai chỗ.

2. **`[MINOR]` N2 — Cùng một thông tin hiển thị 4 lần với 2 mẫu số khác nhau (phần còn lại của F5).**
   Badge HeroSection `"X chương đã tải"`, thẻ `"Đã tải X / Y chương"` (Y = `effectiveTotalChapters`), tiêu đề `"Danh sách chương (Z • X đã tải)"` (Z = `totalChapterCount`), và dòng trong hộp thoại. Khi `story.totalChapters` lớn hơn số chương trong DB (Phase 2 chưa crawl xong), Y ≠ Z trên cùng một màn hình (`[SRC]` `StoryDetailScreen.kt:135, 257`). Không sai dữ liệu, nhưng có thể rút gọn (ví dụ bỏ phần "• X đã tải" ở tiêu đề hoặc bỏ badge Hero) để giảm trùng lặp. Không chặn plan.

3. **`[MINOR]` N3 — Fixture TC-4 cần ràng buộc mẫu số.**
   Kỳ vọng `"Đã tải 1 / 3 chương"` chỉ đúng khi `story.totalChapters <= 3` **và** `repo.getChapterCount("s1")` trả `3` (vì `effectiveTotalChapters = maxOf(story.totalChapters, totalChapterCount)`, `totalChapterCount` Phase 1 lấy từ `getChapterCount` — `[SRC]` `StoryDetailViewModel.kt:171, 179`). Nếu dùng lại fixture `totalChapters = 200` như test hiện có (`StoryDetailViewModelTest.kt:135`) test sẽ fail. Ngoài ra `getChaptersPaged` cần được stub (displayPage) cho nhất quán với `maxOf(firstPage, displayPage)`. Nên ghi rõ khi triển khai.

4. **`[MINOR]` N4 — Negative Probe TC-5 không phân biệt được code cũ/mới.**
   Vì code hiện tại đã không ghi `downloadedChapterCount` từ `downloadState` (`[SRC]` `StoryDetailViewModel.kt:356-365`), TC-5 là regression guard (sẽ fail nếu sau này ai đó thêm nhánh `maxOf`), không phải Negative Probe chứng minh wiring. Wiring đã được TC-4 chứng minh. Chỉ là cách gọi tên; không chặn.

Không phát hiện regression do Rev 2 gây ra, không có mâu thuẫn nội tại giữa Goal / Out of Scope / Bước / Test Contract.

#### Mental Simulation Matrix (S1–S6 + Domain)

| Kịch bản | Kết quả | Bằng chứng | Chi tiết |
| :--- | :---: | :--- | :--- |
| **S1** Cold-start & Build | PASS | `[SRC]` `Chapter.kt:6-13`, `Story.kt:14`, `ui/theme/Color.kt:77`, `StoryDetailScreen.kt:13, 753`; `[CMD]` `cmd.exe /d /c gradlew.bat compileDebugKotlin` (Exit: 0, baseline) | Mọi symbol plan dùng (`Chapter.copy(storyId,title,url,isDownloaded)`, `Story.totalChapters`, `StatusDownloaded`, `Icons.Default.DownloadDone`) đều tồn tại. Không thêm dependency, không đổi schema. Build sau thay đổi do Tier 1 gate trong Bước 2/3 kiểm chứng. |
| **S2** Lifecycle & Teardown | PASS | `[SRC]` `StoryDetailViewModel.kt:186-203, 335-368` | Không thêm Job/collector mới; `downloadedChapterCount` tính trong collector `observeChapters` đã `launchIn(viewModelScope)` và bị `observerJob?.cancel()` khi `retry()`. |
| **S3** Database & Temporal | PASS | `[SRC]` `ChapterDao.kt:10-18`; `StoryRepository.kt:605-655, 719-722` | Không đổi schema. `getChaptersByStory` là Flow Room, phát lại sau mỗi ghi vào `chapters`. Giá trị trả về của `mergeAndInsertChapters` lấy `isDownloaded` từ snapshot trong cùng write transaction. Timeline bên dưới. |
| **S4** Cross-Task State Flow | PASS | `[SRC]` `StoryRepository.kt:669, 695, 706`; `StoryDetailViewModel.kt:164, 267-296` | Chữ ký `IStoryRepository` không đổi. `loadRemainingChapters` bỏ giá trị trả về; `getFirstPageChapterList` nhận `isDownloaded` đúng → `downloadAll`/`downloadRange`/`downloadChapters` lọc đúng ngay ở Phase 1 (tác động tích cực, giảm tải lại). |
| **S5** Security & Privacy | PASS | `[SRC]` `StoryDetailViewModel.kt:335-368`; `StoryDetailScreen.kt:131-323` | Không chạm cookie/auth/Manifest/WebView/log. Chuỗi hiển thị chỉ chứa số nguyên. Trạng thái tĩnh `DownloadService` không được dùng cho số đếm (TOCTOU bên dưới). |
| **S6** External Resilience | PASS | `[SRC]` `StoryRepository.kt:671-681`; `DownloadService.kt:301-325` | Offline: `getFirstPageChapterList` trả cache có `isDownloaded`. Tải dừng giữa chừng (403/429/lỗi): các chương đã lưu được Room phản ánh qua `observeChapters`. |
| **Domain** | PASS (MINOR N2) | `[SRC]` `StoryDetailScreen.kt:135, 257, 493-508` | UI text tiếng Việt. `count { it.isDownloaded }` chạy trong collector, không trong composable. Bất biến X ≤ Y được giữ (xem Tấn công #1). |

#### Adversarial Timelines

```text
S3 — Ghi đồng thời DownloadService + Phase 2 merge
T1: DownloadService gọi chapterDao.saveChapterContent(A, 5) → isDownloaded = 1 [ChapterDao.kt:93-143].
T2: loadRemainingChapters → mergeAndInsertChapters(batch chứa chương 5) trong withWriteTransaction [StoryRepository.kt:605].
T3a (merge đọc snapshot trước T1): giá trị trả về có isDownloaded = false cho chương 5 — nhưng loadRemainingChapters bỏ giá trị trả về [StoryRepository.kt:694-696]; updateChapterMetadata không đụng isDownloaded.
T3b (Phase 1 getFirstPageChapterList cùng cửa sổ): state.chapters tạm có isDownloaded = false cho chương vừa tải; Room phát lại ngay sau commit T1 → observeChapters ghi đè chapters và downloadedChapterCount.
Kết cục: hội tụ về DB, không mất dữ liệu; tệ nhất người dùng bấm tải trong cửa sổ vài ms sẽ tải lại 1 chương (hành vi giống code hiện tại) → AN TOÀN.
```

```text
S5 — TOCTOU trạng thái tĩnh DownloadService
T1: Phiên tải A đang chạy (isDownloading = true), DB có 10 chương đã tải.
T2: Người dùng xóa bản tải A ở tab "Đã Tải" → deleteAllChapterContent(A) → Room phát → downloadedChapterCount = 0.
T3: Service phát Cancelled(A, downloaded = 10) → observeDownloadService chỉ đặt isDownloading = false [StoryDetailViewModel.kt:361-365].
T4: Nếu service còn lưu thêm chương sau T2 → Room phát → count = số chương thật trong DB.
Kết cục: số hiển thị luôn bằng DB; biến thể T4' của Run 1 không còn tồn tại vì nhánh maxOf đã bị loại → AN TOÀN.
```

```text
Bất đồng bộ — Phase 1 vs observeChapters
T1: Phase 1 đặt downloadedChapterCount = maxOf(firstPage, displayPage) (≤ 100) [StoryDetailViewModel.kt:171-183].
T2: observerJob đăng ký; Room phát truy vấn ban đầu → count = tổng thật.
Cửa sổ T1–T2: số đếm có thể thấp hơn thật, không bao giờ cao hơn tổng (displayPage ⊆ DB, totalCount = getChapterCount ≥ displayPage) → tạm thời, tự hội tụ.
```

#### Commands Executed

- `### [CMD] git status --short` — `Exit: 0` — chỉ có file plan untracked; chưa có thay đổi code.
- `### [CMD] git diff --stat` — `Exit: 0` — rỗng.
- `### [CMD] cmd.exe /d /c gradlew.bat compileDebugKotlin` — `Exit: 0` — `BUILD SUCCESSFUL in 4s` (baseline).
- `### [CMD] cmd.exe /d /c gradlew.bat ktlintCheck` — `Exit: 0` — `BUILD SUCCESSFUL in 784ms`.
- `### [CMD] cmd.exe /d /c gradlew.bat testDebugUnitTest` — `Exit: 0` — `BUILD SUCCESSFUL in 1s` (baseline, up-to-date).
- `### [CMD] node --test .agents/scripts/code-freeze-guard.test.js` — `Exit: 0` — `pass 36, fail 0`.
- `### [CMD] node --test .agents/scripts/plan-approval.test.js` — `Exit: 0` — `pass 13, fail 0`.
- `### [CMD] node --test .agents/scripts/review-run.test.js` — `Exit: 0` — `pass 10, fail 0`.
- `UNVERIFIED` (sau triển khai): `.\gradlew.bat compileDebugKotlin`, `.\gradlew.bat testDebugUnitTest --tests "com.personal.apptruyen.ui.detail.StoryDetailViewModelTest" --tests "com.personal.apptruyen.data.repository.StoryRepositoryTest"` — thuộc Quality Gate của Bước 2–5.

#### Các Tấn Công Đã Thử (Attempted Attack Vectors)

1. **Tử số vượt mẫu số ("Đã tải 120 / 100 chương")** — Thất bại. Sau khi Room phát: `downloadedChapterCount = updatedChapters.count { it.isDownloaded } ≤ updatedChapters.size = totalChapterCount ≤ effectiveTotalChapters` (`[SRC]` `StoryDetailViewModel.kt:193-194`). Phase 1: `displayPage` lấy từ DB và `totalCount = getChapterCount` từ cùng DB (`[SRC]` `StoryDetailViewModel.kt:171-172`); `firstPageChapters` đã được insert vào DB trong `mergeAndInsertChapters` trước khi `getChapterCount` chạy (Phase 1 tuần tự sau `await`, dòng 162-171).
2. **Phá test cũ do đổi giá trị trả về `mergeAndInsertChapters`** — Thất bại. Không test nào so sánh `result.first` bằng danh sách scraper đầu vào; test hiện có chỉ assert `size` và `coVerify updateChapterMetadata` (`[SRC]` `StoryRepositoryTest.kt:568-586`). Các chương mới (không có trong `existingMap`) vẫn đi nhánh cũ `copy(storyId)`.
3. **Stale state sau xóa bản tải khi VM còn trong backstack** — Thất bại. `observeChapters` là Flow Room còn sống trong `viewModelScope` (`[SRC]` `StoryDetailViewModel.kt:187-203`), `deleteAllChapterContent` ghi vào bảng `chapters` nên InvalidationTracker phát lại; `downloadState` tĩnh không đụng số đếm (`[SRC]` `StoryDetailViewModel.kt:356-365`).
4. **Offline mở truyện đã tải** — Thất bại. Nhánh catch trả `cached.map { it.toDomain() }` có `isDownloaded` (`[SRC]` `StoryRepository.kt:674-676`), nên Phase 1 hiển thị đúng ngay.

#### Kết luận

F1, F2 (MAJOR) đã sửa và được kiểm chứng trên code thật; F3, F4, F6, F7 đã sửa; F5 sửa một phần (còn lại thành N2, MINOR). Phát Hiện Mới chỉ gồm `[MINOR]` (N1–N4), không chặn triển khai — khuyến nghị xử lý N1 và N3 khi viết code/test. S1–S6 đều PASS. Kết luận: APPROVED.

[PLAN_APPROVED]
