# Episodic Memory — Compose UI & Coroutines

> Back to [Memory Index](../INDEX.md) | [Verbatim Archive](../archive/lessons-learned-v1-v2.md)

## Compose / UI

### 2026-10-15: Regex ngắt dòng trước dấu gạch nối trong `TextFormatHelper` làm đứt từ ghép và tên riêng (`Spider-Man` → `Spider\n-Man`)

- **Triệu chứng**: Khi bật tính năng Tự động format chương truyện (`autoFormatEnabled = true`), các từ ghép hoặc tên riêng có dấu gạch nối như `Spider-Man`, `X-Men`, `Ho-Oh`, `Porygon-Z`, `Hán-Việt` bị tự động ngắt dòng ngay trước dấu gạch nối (`Spider\n-Man`).
- **Nguyên nhân gốc**: Bước 7 trong `TextFormatHelper.formatChapter` dùng biểu thức `Regex("(?<!\n)\\s*([\\-–—]\\s*[\\p{L}])")` thay bằng `"\n$1"`. Vì `\s*` khớp cả trường hợp 0 khoảng trắng trước và sau dấu `-`, mọi dấu gạch nối nằm giữa hai chữ cái đều bị chèn ký tự xuống dòng `\n` phía trước. Ở lần sửa trước (2026-07-21), Bước 8 và Bước 9 được đổi từ `split("\n")` sang `split(Regex("\n\\s*\n"))` để tránh tách đoạn TTS, nhưng biểu thức thay thế ở Bước 7 vẫn còn nguyên nên ký tự `\n` đơn lẻ vẫn tồn tại trong đoạn văn hiển thị trên UI.
- **Cách sửa**: Gỡ bỏ quy tắc chèn `\n` trước dấu gạch nối `[\-–—]` trong `TextFormatHelper.kt` (các đoạn thoại bắt đầu bằng gạch đầu dòng từ HTML vốn đã nằm ở đoạn riêng và vẫn được bảo toàn ở bước kiểm tra đầu đoạn), đồng thời bổ sung `TextFormatHelperTest.kt`.
- **Quy tắc phòng ngừa**: Khi xử lý định dạng văn bản tự động bằng regex, không bao giờ dùng lượng từ `\s*` (0 hoặc nhiều khoảng trắng) để nhận diện dấu gạch đầu dòng; mọi thay đổi trên `TextFormatHelper` phải có unit test kiểm tra tên riêng có dấu gạch nối (`Spider-Man`, `Ho-Oh`) và từ viết tắt (`S.H.I.E.L.D`).

### 2026-10-19: Đặt `DisposableEffect` độ sáng bên trong `AnimatedVisibility`, mất `scrollPosition` do thứ tự `snapshotFlow`, và bẫy `(?<!\p{N})` bên trong lookahead `(?=...)` của `TextFormatHelper`

- **Triệu chứng**:
  1. Kéo thanh chỉnh độ sáng trong `ReaderSettingsPanel` rồi đóng bảng cài đặt làm màn hình lập tức quay về độ sáng hệ thống (`-1f`).
  2. Mở lại chương đang đọc dở luôn bị cuộn về đầu chương (`scrollPosition = 0`), và khi thoát màn hình đọc, `onCleared()` ghi đè `scrollPosition = 0` làm mất tiến độ cuộn vừa lưu.
  3. Khi mở chương đầu tiên, đôi khi quy tắc thay chữ tùy chỉnh hoặc `prefetchCount` chưa kịp áp dụng; chuyển chương liên tiếp nhanh gây nhảy ngược về chương cũ.
  4. Trong `TextFormatHelper`, biểu thức `\\.(?=\\p{L}|(?<!\\p{N})\\p{N})` vẫn chèn khoảng trắng vào giữa `3.14` (`3. 14`) và `12:30` (`12: 30`).
- **Nguyên nhân gốc**:
  1. State `brightness` và `DisposableEffect(Unit) { onDispose { lp.screenBrightness = -1f } }` được khai báo bên trong khối `AnimatedVisibility(visible = state.showSettings)`. Ngay khi đóng bảng cài đặt (`showSettings = false`), Composable con rời khỏi Composition tree và kích hoạt `onDispose`, xóa sạch độ sáng tùy chỉnh.
  2. `ReaderViewModel.loadChapter` và `onCleared()` luôn ghi cứng `scrollPosition = 0`, còn trên `ReaderScreen`, `snapshotFlow { listState.firstVisibleItemIndex }` chạy độc lập với việc khôi phục vị trí cuộn.
  3. Trong `ReaderViewModel.init`, `loadDefaultSettings()` và `loadChapter()` chạy trên 2 coroutine song song không đồng bộ hóa, và `loadChapter()` không hủy `Job` của lượt tải chương trước đó.
  4. Khi dùng negative lookbehind `(?<!\p{N})\p{N}` **bên trong** positive lookahead `(?=...)` đứng sau dấu `.` (hoặc `,`, `:`), con trỏ regex tại thời điểm kiểm tra lookbehind đang đứng ngay sau dấu `.`, nên ký tự liền trước nó chính là dấu `.` (không phải chữ số `\p{N}`), khiến `(?<!\p{N})` luôn đúng!
- **Cách sửa**:
  1. Đưa `brightness` (`rememberSaveable`), `LaunchedEffect` và `DisposableEffect` khôi phục `screenBrightness = -1f` ra cấp gốc của `ReaderScreen`.
  2. Duy trì `currentScrollPosition` và `initialScrollIndex` trong `ReaderViewModel`, khôi phục từ `ReadingProgress` khi cùng chương, và gộp `listState.scrollToItem(initialScrollIndex)` chạy đồng bộ trước `snapshotFlow` trong cùng một `LaunchedEffect(state.currentChapterNumber, state.isLoading)`.
  3. Dùng `CompletableDeferred<Unit>` (`settingsLoadedDeferred`) trong `try/finally` của `loadDefaultSettings()` để `loadChapter()` đợi cài đặt nạp xong, hủy `loadChapterJob?.cancel()` khi chuyển chương, và giữ `contentCache` thô để `reprocessCurrentChapter()` chạy trên `Dispatchers.Default`.
  4. Trong `TextFormatHelper`, sửa lookbehind bên trong lookahead thành `(?<!\\p{N}[,:])\\p{N}` và `(?<!\\p{N}\\.)\\p{N}` (kiểm tra lùi 2 ký tự bao gồm cả dấu câu), kết hợp mask `URL_OR_DOMAIN_REGEX`.
- **Quy tắc phòng ngừa**:
  1. Không bao giờ đặt `DisposableEffect` quản lý tài nguyên cấp Activity/Window (như độ sáng màn hình, giữ sáng màn hình, hướng màn hình) bên trong một panel/dialog con có vòng đời ẩn/hiện (`AnimatedVisibility`); phải đặt ở Composable gốc của Screen.
  2. Khi viết lookbehind `(?<!...)` nằm bên trong lookahead `(?=...)` sau một ký tự K, biểu thức lookbehind phải tính cả ký tự K (`(?<!\p{N}K)`), vì vị trí neo của lookahead nằm ở phía sau K.

### 2026-10-19: Vòng lặp `loadMore()` vô tận khi trùng kết quả, lỗi `KotlinNothingValueException` khi collect `StateFlow` mock, và bẫy kiểm tra tên miền `endsWith` không có dấu chấm

- **Triệu chứng**:
  1. Trên `ExploreScreen` và `SearchScreen`, khi cuộn đến trang cuối cùng mà nguồn trả về danh sách trùng với trang trước hoặc bị lỗi mạng, `LaunchedEffect(shouldLoadMore)` kích hoạt `loadMore()` liên tục trong vòng lặp vô hạn.
  2. Trên `HomeScreen`, biểu đồ 7 ngày gán nhãn tĩnh `T2..CN` khiến cột hôm nay luôn bị gắn nhãn `CN` (sai thứ ở 6/7 ngày); chọn bộ lọc `"Chưa xong"` khi đã đọc hết các truyện làm biến mất cả hàng `FilterChip`.
  3. Trên `SettingsScreen`, biểu thức `enabled = isEnabled || state.enabledSources.size < ALL_SOURCES.size` luôn bằng `true` khi công tắc đang bật (`isEnabled == true`), cho phép tắt nốt nguồn cuối cùng.
  4. Kiểm tra tên miền WebView bằng `host.endsWith(domain)` hoặc `host.contains(domain)` cho phép tên miền giả mạo kiểu `evilwikicv.org` vượt qua bộ lọc.
  5. Trong Unit Test, khi ViewModel gọi `authRepository.getAuthState(id).collect { ... }` trên một mock `mockk(relaxed = true)` chưa stub `getAuthState`, MockK ném `kotlin.KotlinNothingValueException`.
- **Nguyên nhân gốc**:
  1. `canLoadMore` chỉ kiểm tra `results.isNotEmpty()` của trang vừa tải mà không kiểm tra `merged.size > currentStories.size` sau khi loại trùng (`deduplicateStories`), và không đặt `canLoadMore = false` trong khối `catch`.
  2. `HomeScreen` dùng danh sách nhãn thứ cố định thay vì tính động từ `Calendar.DAY_OF_WEEK` của từng ngày trong cửa sổ 7 ngày trượt, và gộp điều kiện hiển thị `FilterChip` chung với `recentlyRead.isNotEmpty()`.
  3. Biểu thức De Morgan cho công tắc nguồn bị viết ngược (`isEnabled || ...` thay vì `!isEnabled || state.enabledSources.size > 1`).
  4. `String.endsWith("wikicv.org")` khớp với mọi chuỗi kết thúc bằng `"wikicv.org"` bất kể ký tự đứng trước có phải là dấu chấm phân tách subdomain hay không.
  5. Phương thức `StateFlow.collect(...)` trong `kotlinx.coroutines.flow` có kiểu trả về là `Nothing`. Khi gọi `.collect` trên một đối tượng `StateFlow` do MockK tạo tự động (`relaxed = true`), MockK cố gắng tạo giá trị trả về cho kiểu `Nothing` và ném `KotlinNothingValueException`.
- **Cách sửa**:
  1. Chỉ giữ `canLoadMore = results.isNotEmpty() && merged.size > currentStories.size` và đặt `canLoadMore = false` khi `loadMore` gặp lỗi.
  2. Tính `DayChapterStat(label, chapters, isToday)` động trong `HomeViewModel` và tách `hasReadingHistory: StateFlow<Boolean>` khỏi `recentlyRead`.
  3. Sửa điều kiện `Switch` thành `enabled = !isEnabled || state.enabledSources.size > 1` và chuẩn hóa `.intersect(ALL_SOURCES).ifEmpty { ALL_SOURCES }`.
  4. Dùng `WebViewContentLoader.isAllowedDomain(host, allowedDomains)` kiểm tra `normalizedHost == domain || normalizedHost.endsWith(".$domain")`, đồng thời dọn dẹp `WebView` trong khối `finally` của `withTimeoutOrNull`.
  5. Trong `@BeforeEach` của unit test có mock interface trả về `StateFlow`/`SharedFlow`, luôn stub rõ `every { mock.getStateFlow(...) } returns MutableStateFlow(...)`.
- **Quy tắc phòng ngừa**:
  1. Mọi logic phân trang vô tận (`canLoadMore`) bắt buộc phải kiểm tra số lượng phần tử thực sự tăng lên sau khi gộp/loại trùng (`merged.size > previous.size`), không chỉ kiểm tra trang mạng trả về khác rỗng.
  2. Kiểm tra tên miền (host allowlist) bắt buộc phải so khớp `host == domain || host.endsWith(".$domain")`, tuyệt đối không dùng `contains()` hay `endsWith(domain)` thiếu dấu chấm.
  3. Không bao giờ để MockK tự sinh `relaxed` mock cho kiểu trả về `StateFlow`/`SharedFlow` nếu code sản phẩm gọi `.collect` trực tiếp trên đó; luôn stub trả về `MutableStateFlow` thật.

### 2026-10-23: `DisposableEffect(lifecycleOwner, listState)` kích hoạt `onDispose` với `listState` cũ khi đổi chương và `WikidichScraper` thiếu số chương trên truyện đã hoàn thành

- **Triệu chứng**:
  1. Khi vuốt từ cuối chương N sang chương N+1 (`LoadNextOnScroll`), nếu chương N+1 tải nhanh (từ `contentCache` prefetch hoặc Room DB), màn hình đọc tự động nhảy thẳng xuống **cuối chương N+1** thay vì ở đầu chương, đồng thời thời gian đọc sau khi chuyển chương không được tính.
  2. Khi tìm kiếm truyện từ nguồn Wikidich (`wikicv.org`) hoặc mở trang thông tin truyện / danh sách đang đọc của truyện Wikidich đã hoàn thành, tổng số chương hiển thị là `0` (ví dụ `148/0 chương` hoặc `Chương 148/0` dù truyện có 2.000 chương và danh sách chương tải đầy đủ).
- **Nguyên nhân gốc**:
  1. Trên `ReaderScreen.kt`, `listState` được khởi tạo lại theo từng chương (`remember(state.currentChapterNumber) { LazyListState() }`). Khi đưa `listState` vào key của `DisposableEffect(lifecycleOwner, listState)`, mỗi lần chuyển chương sẽ kích hoạt `onDispose` của `listState` cũ (đang ở cuối chương N, ví dụ `firstVisibleItemIndex = 50`). Lúc đó `currentState` (`rememberUpdatedState(state)`) đã là state của chương N+1; nếu chương N+1 nạp nhanh từ cache (`!currentState.isLoading == true`), `onDispose` gửi `SaveScrollPosition(50)` không kèm `chapterNumber`, ghi đè `initialScrollIndex = 50` vào chương N+1 trước khi `LaunchedEffect` cuộn trang chạy! Ngoài ra `onDispose` còn gửi `OnReaderPaused` làm `sessionStartTime = 0L`, và `ReaderViewModel.loadChapter` luôn đọc lại `savedProgress.scrollPosition` cho cả thao tác chuyển chương nội bộ.
  2. Trên `WikidichScraper.kt`: (a) hàm `search()` có điều kiện `if (customBaseUrl != null && enrichInTests)` khiến `enrichWithChapterCounts` luôn bị tắt trên mạng thật (`customBaseUrl == null`); (b) trang chi tiết của nhiều truyện đã hoàn thành trên `wikicv.org` không render dòng `"Mới nhất"` hoặc đặt link chương cuối là `"Phiên ngoại"` / `"Hoàn bổn cảm ngôn"`, khiến `extractTotalChaptersFromDetail` trả về `0`; (c) `getFirstPageChapters` tính `totalPages` bằng `text().toIntOrNull()` trên thanh phân trang rút gọn (`1..5`, nút `>>` rỗng chứa `data-start="1980"`), làm `totalPages` bị cắt ở 5 thay vì 21; (d) `StoryRepository` không cập nhật `stories.totalChapters` sau khi `mergeAndInsertChapters` lưu 2.000 chương vào bảng `chapters`, còn `StoryDetailScreen` chỉ đọc `story.totalChapters` mà bỏ qua `state.totalChapterCount`.
- **Cách sửa**:
  1. Trong `ReaderScreen.kt` & `ReaderViewModel.kt`: Đổi `DisposableEffect(lifecycleOwner, listState)` sang `DisposableEffect(lifecycleOwner)` kết hợp `val currentListState by rememberUpdatedState(listState)`; gắn `chapterNumber` vào `ReaderIntent.SaveScrollPosition(position, chapterNumber)` và kiểm tra khớp `currentChapterNumber` cùng trạng thái `!isLoading && !isLoadingNextChapter && !isLoadingPrevChapter && error == null && paragraphs.isNotEmpty()`; thêm `restoreSavedScroll: Boolean = false` vào `loadChapter` (chỉ bật `true` ở `init` và `retryLoadChapter` khi `currentScrollPosition == 0`).
  2. Trong `WikidichScraper.kt`, `StoryDao.kt`, `StoryRepository.kt`, `StoryDetailScreen.kt` & `HomeScreen.kt`: Mở rộng regex chương mới nhất trong `.cover-info`, bổ sung `fetchTotalChaptersFromBookIndex` nhảy theo `data-start` của `/book/index` kèm `ajaxFragmentCache` (TTL 10 phút, tối đa 30 mục), sửa `totalPages` theo `maxStart`, bật `enrichWithChapterCounts` (`maxItems = 5`, `batchSize = 2`, tôn trọng `crawlDelayMs` và dừng sớm khi gặp HTTP 403/429/503) trong `search()`; thêm `StoryDao.updateTotalChaptersIfGreater` và đồng bộ `resolveSafeTotalChapters(fresh, existing, dbChapterCount)` ở cả 4 luồng ghi của `StoryRepository`; dùng `maxOf(story.totalChapters, state.totalChapterCount)` trên `StoryDetailScreen` và ẩn mẫu số `/0` trên `HomeScreen`.
- **Quy tắc phòng ngừa**:
  1. Không bao giờ đưa state thay đổi theo từng mục nội dung (như `LazyListState` gắn với `currentChapterNumber`) làm key của `DisposableEffect` quản lý vòng đời cấp màn hình (`lifecycleOwner`); phải dùng `rememberUpdatedState` để đọc giá trị mới nhất khi màn hình thực sự `onPause`/`onDispose`, và mọi sự kiện lưu vị trí cuộn bất đồng bộ phải đính kèm định danh chương (`chapterNumber`) để ViewModel đối chiếu.
  2. Với các nguồn truyện mà trang danh sách/chi tiết có thể thiếu `totalChapters`, luôn kết hợp fallback từ phân trang danh sách chương, đồng bộ đơn điệu (`updateTotalChaptersIfGreater`) từ bảng `chapters` sang bảng `stories`, và không bao giờ hiển thị mẫu số `/0 chương` trên UI.


### 2026-10-30: Tìm kiếm từ khóa trên Wikidich phớt lờ thể loại và tải chương theo lô bỏ sót chương giữa khi mạng chập chờn

- **Triệu chứng**:
  1. Khi người dùng nhập từ khóa trên `SearchScreen` kèm chọn thể loại (ví dụ `"Tiên hiệp"` hoặc `"Làm sự nghiệp"`) trên nguồn `Wikidich`, kết quả trả về không lọc theo thể loại trên server và không thể cuộn tải thêm trang 2+. Ngoài ra, danh sách thể loại cũ của Wikidich trộn lẫn 35 nhãn gồm cả `tag=`, `age=`, `official=`, `ending=` và mục ngừng dùng `Võng du`, đồng thời lọc hậu kiểm `maleOnly` thiếu 3 nhãn (`"nữ tôn"`, `"không cp"`, `"đa nguyên"`).
  2. Khi bật đồng thời 3 nguồn truyện, danh sách thể loại giữa các nguồn không đồng nhất và một nguồn chậm/mở cổng đăng nhập làm ảnh hưởng trải nghiệm chung.
  3. Khi tải nhiều chương offline lúc mạng Wi-Fi/4G chập chờn ngắn hạn hoặc khi danh sách `chapters` trong `StoryDetailViewModel` chưa được sắp xếp trước khi `.take(count)`, một vài chương ở giữa bị bỏ qua ("nhảy cóc chương").
- **Nguyên nhân gốc**:
  1. `WikidichScraper.search(keyword, completedOnly)` chỉ xây dựng URL `/tim-kiem?q=$encoded&qs=1` mà không truyền `genre=`, `gender=`, `status=`, `start=`; `SearchViewModel.search()` luôn gọi `repository.searchStories(query, completedOnly = false)` cho mọi nguồn và đặt `canLoadMore = false`.
  2. `SettingsKeys.ENABLED_SOURCES` trước đây lưu tập hợp nhiều nguồn dạng CSV (`"tangthuvien,sstruyen,wikidich"`).
  3. `DownloadRepository.fetchChapterWithRetry` chỉ thử 2 lần với delay cố định và không có lượt tải bù (`retryPass`) cuối phiên sau khi đường truyền ổn định lại; `StoryDetailViewModel.downloadChapters(count)` và `downloadAll()` lọc `!it.isDownloaded` nhưng thiếu `.sortedBy { it.chapterNumber }` (khác với `downloadRange` đã có `.sortedBy`).
- **Cách sửa**:
  1. Chuẩn hóa `WikidichScraper.getGenreList()` và `GENRE_QUERY_MAP` về đúng 19 thể loại `Loại hình` (`genre=<24-hex ObjectId>`), bổ sung đủ 7 nhãn `NON_MALE_WIKIDICH_GENDERS`, và mở rộng `search(keyword, completedOnly, page, maleOnly, genreSlug)` gửi đầy đủ tham số lên `/tim-kiem?q=$encoded&qs=1...`.
  2. Chuẩn hóa Đơn Nguồn Hoạt Động qua `SourceIds.resolveSingleSource`, `IStoryRepository.observeActiveSource()` / `setActiveSource(sourceId)` đồng bộ 2 chiều giữa `SettingsScreen`, `SearchScreen`, và `ExploreScreen`.
  3. Nâng `MAX_RETRY_ATTEMPTS = 3` kèm exponential backoff, tách `persistDownloadedChapter`, bổ sung `retryPass` cuối phiên trong `DownloadRepository.downloadChapters`, và thêm `.sortedBy { it.chapterNumber }` trong `StoryDetailViewModel.downloadChapters(count)` / `downloadAll()`.
- **Quy tắc phòng ngừa**:
  1. Mọi thao tác chọn danh sách chương chưa tải để đưa vào `DownloadService` (`downloadChapters`, `downloadAll`, `downloadRange`) bắt buộc phải `.sortedBy { it.chapterNumber }` trước khi `.take(count)`.
  2. Khi mở rộng hàm interface (`StorySource.search`) được test bằng MockK không relaxed, luôn giữ nguyên lời gọi hàm ít tham số cho các nhánh mặc định hoặc định tuyến rõ ràng để tránh lỗi `MockKException: no answer found` trên các unit test hiện hữu.

### 2026-12-08: Per-item `AnimatedVisibility(visible = false)` + `animatedKeys` không lưu trạng thái gây nhảy cuộn ngược khi Back trên `LazyVerticalGrid` / `LazyColumn`

- **Triệu chứng**: Khi lướt sâu xuống danh sách trên `SearchScreen` hoặc `ExploreScreen`, bấm vào một truyện (`StoryDetailScreen`) rồi bấm Back quay lại, danh sách lập tức nhảy ngược lên trên một đoạn dài (đồng thời có thể kích hoạt nhầm `loadMore()` hoặc chạy lại `search()` nếu có `initialQuery`).
- **Nguyên nhân gốc**:
  1. Các màn hình danh sách (`ExploreScreen`, `SearchScreen`, `HomeScreen`, `DownloadsScreen`) bọc từng item bằng `AnimatedVisibility(visible = visible)` với `val animatedKeys = remember { mutableSetOf<String>() }` (không dùng `rememberSaveable`). Khi quay lại từ `StoryDetailScreen`, `animatedKeys` bị đặt lại rỗng nên ở Frame 1 toàn bộ item có `visible = false` và chiều cao đo bằng `0 px`.
  2. `LazyGridMeasure` / `LazyListMeasure` thấy viewport trống ở Frame 1 nên thực hiện backward-fill lấp ngược các item phía trên vào khung nhìn, ghi đè vĩnh viễn `firstVisibleItemIndex` của `LazyGridState`/`LazyListState` đã lưu bởi `rememberSaveable` về một chỉ số nhỏ hơn rất nhiều.
  3. Ngoài ra, công thức `lastVisibleItem >= totalItems - 4` không kiểm tra `totalItemsCount <= 0` nên kích hoạt nhầm `loadMore()` ở Frame 0 (`0 >= 0 - 4`), còn `LaunchedEffect(initialQuery)` trên `SearchScreen` chạy lại `search()` mỗi khi Composable vào lại cây Composition.
- **Cách sửa**:
  1. Tạo `ui/components/LazyScrollHelpers.kt` gồm `shouldTriggerLoadMore(...)` (chặn `totalItemsCount <= 0 || lastVisibleItemIndex == null`), `BoundedAnimatedKeyStore` (LRU tối đa 120 key kèm `Saver` cho `rememberSaveable`), và `FadeInListItem` chỉ dùng `Modifier.graphicsLayer { alpha }` (luôn giữ 100% chiều cao đo ngay từ Frame 1).
  2. Thay thế toàn bộ per-item `AnimatedVisibility` trên `ExploreScreen`, `SearchScreen`, `HomeScreen`, `DownloadsScreen` bằng `FadeInListItem` + `rememberBoundedAnimatedKeys()`, gắn `contentType` + `key`, nâng `LazyListState` trên `HomeScreen`/`DownloadsScreen`, và thêm `SearchViewModel.initializeQueryIfNeeded(initialQuery)` bất biến + `TextFieldValue(state.query.ifEmpty { initialQuery })`.
- **Quy tắc phòng ngừa**:
  1. Tuyệt đối KHÔNG bọc item bên trong `LazyColumn` / `LazyVerticalGrid` bằng `AnimatedVisibility(visible = false)` khởi tạo từ state `remember` không lưu qua Back navigation; nếu cần hiệu ứng fade-in, phải dùng `FadeInListItem` (`graphicsLayer { alpha }` bảo toàn chiều cao đo) kèm `rememberBoundedAnimatedKeys()`.
  2. Mọi điều kiện phân trang vô tận trong `derivedStateOf` bắt buộc phải gọi `shouldTriggerLoadMore(...)` để chặn Frame-0 unmeasured (`totalItemsCount <= 0 || lastVisibleItemIndex == null`).


## Coroutines / Lifecycle

### 2026-10-16: Khắc phục 6 nhóm lỗi Critical/High về Sao lưu Streaming, Room `ON DELETE CASCADE`, Chiếu nhẹ `CursorWindow`, `DownloadService` Token/Timeout, TTS `onDone` Race và `CancellationException`

- **Triệu chứng**:
  1. Xuất/nhập bản sao lưu thư viện lớn có nguy cơ `OutOfMemoryError`; khôi phục bản sao lưu làm sập `ReaderViewModel` / `SettingsViewModel` với `ClassCastException: java.lang.Float cannot be cast to java.lang.Integer` tại khóa `auto_scroll_speed`, đồng thời làm mất các chương đã tải trên máy nếu bản sao lưu cũ hơn.
  2. Chuỗi ngày đọc liên tiếp (`getReadingStreak`) trả về `0` vào buổi sáng khi hôm nay chưa đọc dù hôm qua vẫn đọc liên tục.
  3. Mở truyện có hàng nghìn chương đã tải gây giật lag hoặc lỗi `CursorWindow` 2 MB; tải lại danh sách chương thực hiện hàng nghìn lệnh `UPDATE` đơn lẻ.
  4. Hủy tải rồi bấm tải truyện mới ngay lập tức trên `DownloadService` làm lượt tải mới tự tắt; chạy nền quá hạn `dataSync` trên Android 15/16 có nguy cơ crash `ForegroundServiceDidNotStopInTimeException`.
  5. Bấm Pause hoặc chuyển đoạn trên `TtsService` đôi khi vẫn tự nhảy sang đoạn kế tiếp do callback `onDone` của câu vừa bị `tts.stop()` gửi trễ.
  6. Hủy coroutine khi chuyển màn hình bị `Exception.toScraperException()` và `ScraperCircuitBreaker.execute()` bắt nhầm, làm tăng bộ đếm lỗi của Circuit Breaker và hiện thông báo lỗi giả.
- **Nguyên nhân gốc**:
  1. `BackupRepository` tích trữ toàn bộ nội dung chương vào `contentMap` trong RAM; `importBackup` đoán kiểu cài đặt bằng `key.contains("speed")` (gán `Float` cho `AUTO_SCROLL_SPEED` vốn là `Int`) và dùng `storyDao.insertStories` (`OnConflictStrategy.REPLACE` / `@Upsert`) kích hoạt `FOREIGN KEY ... ON DELETE CASCADE` xóa sạch các dòng `chapters` và `reading_progress` hiện có trên máy trước khi chèn lại.
  2. `ReadingStatsRepository.getReadingStreak()` dùng chỉ số vòng lặp `i` của danh sách `recent` làm số ngày lùi của `Calendar` sau khi `continue` bỏ qua ngày hôm nay.
  3. `ChapterDao.getChaptersByStory` / `getChaptersByStoryOnce` dùng `SELECT * FROM chapters`, kéo toàn bộ cột `content` dài hàng chục MB vào bộ nhớ mỗi khi Room phát Flow.
  4. Khối `finally` của `downloadJob` cũ trong `DownloadService` gọi `stopSelfCleanly()` vô điều kiện mà không đối chiếu token của lượt tải đang hoạt động.
  5. `UtteranceProgressListener.onDone(utteranceId)` không đối chiếu `utteranceId == "paragraph_$currentIndex"` và `_state.value.isPlaying`.
  6. `Exception.toScraperException()` và các khối `catch (e: Exception)` bắt cả `CancellationException` (subclass của `IllegalStateException`).
- **Cách sửa**:
  1. Chuyển `BackupRepository` sang streaming ZIP (`CountingNonClosingOutputStream`, `BoundedNonClosingInputStream`, spool `tempZipFile`, Pha 1 kiểm chứng ngoài DB transaction, Pha 2a dùng `insertStoryIgnore` + `updateStory` trong `withWriteTransaction`, Pha 2b ghi chương theo lô `<= 50` chương & `<= 8 MB` qua `restoreChapterContentIfEmpty`); khôi phục cài đặt theo bảng khóa tường minh `SettingsKeys.restoreSettingFromBackup` kèm `healCorruptedIntPreferences()` và `getIntSafe()`.
  2. Tính `getReadingStreak()` bằng `recent.associateBy { it.date }` và `isActiveDay()` (`totalReadingTimeMs > 0L || chaptersRead > 0`), đồng thời giữ overload không tham số `getReadingStreak()` để tương thích với MockK.
  3. Dùng chiếu nhẹ `NULL AS content` cho cả 5 truy vấn danh sách chương trong `ChapterDao`; bọc `mergeAndInsertChapters` trong `withWriteTransaction` và chỉ gọi `updateChapterMetadata` khi có thay đổi.
  4. Quản lý `activeDownloadToken` và `lastStartId` trong `DownloadService`, dùng `stopSelfResult(stopId)` khi kết thúc bình thường và `stopSelf()` trong `onTimeout` / lỗi `startForeground`.
  5. Thêm `TtsPlaybackStateMachine.shouldProcessUtteranceDone`, giải phóng tài nguyên trong `onError`, và ủy quyền `nextParagraph`/`prevParagraph` sang `seekAndPlay`.
  6. Rethrow `if (e is CancellationException) throw e` ở đầu `toScraperException()`, `ScraperCircuitBreaker.execute()`, các Scraper, Repository và ViewModel.
- **Quy tắc phòng ngừa**:
  1. Không bao giờ dùng `SELECT *` cho các truy vấn danh sách trên bảng chứa cột văn bản lớn (`TEXT` chương truyện); luôn dùng chiếu nhẹ `NULL AS content`.
  2. Trên bảng cha có `FOREIGN KEY ... ON DELETE CASCADE`, tuyệt đối không dùng `INSERT OR REPLACE` khi mục đích là hợp nhất (merge) dữ liệu sao lưu; phải dùng `INSERT OR IGNORE` kết hợp `UPDATE`.
  3. Mọi khối `catch (e: Exception)` hoặc hàm chuyển đổi ngoại lệ trong `suspend fun` bắt buộc phải kiểm tra `if (e is CancellationException) throw e` ở dòng đầu tiên.
  4. Khi thêm tham số mặc định (như `nowMillis: Long = System.currentTimeMillis()`) vào hàm `suspend` đang được MockK stub trong unit test, luôn giữ một hàm overload không tham số gọi sang hàm có tham số để tránh lệch giá trị mặc định tại thời điểm stubbing so với thời điểm gọi.

### 2026-10-30: `async` không bọc `coroutineScope` trong `viewModelScope.launch` làm sập toàn ứng dụng, `WikidichScraper` lệch `pageSize = 501`, và `SsTruyenScraper` parse nhầm thẻ thể loại `hasPart` thành truyện

- **Triệu chứng**:
  1. Khi bấm vào một bộ truyện trên ứng dụng (ví dụ truyện từ nguồn Wikidich khi danh sách chương AJAX lỗi, hoặc bấm vào một trong 6 mục đầu tiên trên màn hình Khám Phá của SsTruyện), ứng dụng bị văng ngay lập tức (`FATAL EXCEPTION: main` — `java.lang.Exception: Không có kết nối mạng và chưa có dữ liệu cache` tại `StoryRepository.getFirstPageChapterList(StoryRepository.kt:677)`).
  2. Trên `https://wikicv.org`, script tải danh sách chương đã đổi từ `loadBookIndex(0, 99, false)` sang `loadBookIndex(0, 501, false)` (mỗi trang AJAX trả về 501 chương và thanh phân trang dùng `data-start="501"`, `data-size="501"`), khiến `WikidichScraper` hardcode `DEFAULT_PAGE_SIZE = 99` tính sai `totalPages` và bỏ sót chương khi tải trang 2+.
  3. Trên trang chủ `https://sstruyen.pics/`, mục `"SSTruyen đề xuất thể loại"` gắn thuộc tính `itemProp="hasPart"` lên 6 thẻ `<a href="/the-loai/huyen-huyen">`, `<a href="/the-loai/ngon-tinh">`..., khiến `SsTruyenScraper.parseStoryList` parse nhầm 6 thẻ thể loại thành 6 bộ truyện có URL `/the-loai/...`.
- **Nguyên nhân gốc**:
  1. Trong `StoryDetailViewModel.loadStoryDetail()`, cặp `val chaptersDeferred = async { repository.getFirstPageChapterList(...) }` và `val progressDeferred = async { ... }` được gọi trực tiếp trên receiver `CoroutineScope` của `viewModelScope.launch` (`StandaloneCoroutine`) mà không bọc trong `coroutineScope { ... }`. Theo cơ chế Structured Concurrency của Kotlin Coroutines, khi coroutine con `async` ném ngoại lệ chưa bắt, nó lập tức hủy coroutine cha (`StandaloneCoroutine`) và chuyển thẳng ngoại lệ lên `CoroutineExceptionHandler` / `UncaughtExceptionHandler` của `Dispatchers.Main.immediate`, khiến khối `try / catch (e: Exception)` bao quanh `.await()` hoàn toàn không bắt được lỗi!
  2. `WikidichScraper` dùng hằng số tĩnh `DEFAULT_PAGE_SIZE = 99` cho mọi lời gọi `/book/index`, trong khi `wikicv.org` hiện truyền `size = 501` trong `loadBookIndex(0, 501, false)`.
  3. Nhánh `hasPartItems` trong `SsTruyenScraper.parseStoryList` không kiểm tra `!href.contains("/truyen/")`, còn `extractStorySlug` fallback về `.substringAfterLast("/")`, dẫn đến các liên kết `/the-loai/...` có gắn `itemProp="hasPart"` bị biến thành `Story` giả.
- **Cách sửa**:
  1. Trong `StoryDetailViewModel.loadStoryDetail()`, bọc hai lời gọi `async` vào trong `coroutineScope { ... }` để mọi ngoại lệ ném từ `getFirstPageChapterList` hoặc `getReadingProgress` được ném lại tại điểm chờ và đi vào khối `try / catch (e: Exception)` của `loadStoryDetail()`, cập nhật `DetailState.error` hiển thị tiếng Việt thay vì làm sập ứng dụng.
  2. Trong `WikidichScraper.kt`, bổ sung `extractPageSize(html)` trích xuất động tham số `size` từ `loadBookIndex(0, <size>, ...)` (fallback `DEFAULT_PAGE_SIZE = 99` cho HTML cũ/unit test) và dùng `pageSize` đồng nhất trong `getFirstPageChapters`, `getRemainingChapters`, và `fetchTotalChaptersFromBookIndex`; đồng thời bổ sung header `Accept: */*`, `Accept-Language: vi-VN,vi;q=0.9,en;q=0.8` trong `fetchAjaxFragment`.
  3. Trong `SsTruyenScraper.parseStoryList`, thêm điều kiện `!href.contains("/truyen/")` để loại bỏ các thẻ `<a itemProp="hasPart">` trỏ tới `/the-loai/...`.
  4. Trong `StoryRepository.kt`, giữ nguyên `ScraperException` hoặc đính kèm `cause` khi ném ngoại lệ ở `getFirstPageChapterList` / `getChapterList`, và cắt bỏ query/fragment trong `extractStoryId`.
- **Quy tắc phòng ngừa**:
  1. Tuyệt đối không bao giờ gọi `async { ... }` trực tiếp trên receiver của `viewModelScope.launch { ... }` rồi bọc `try / catch` quanh `.await()`; bắt buộc phải bọc cụm `async` bên trong `coroutineScope { ... }` (hoặc `supervisorScope { ... }`) để ngoại lệ không truyền ngược lên hủy `StandaloneCoroutine` trên Main thread.
  2. Khi parse danh sách truyện bằng selector thuộc tính chung như `[itemProp=hasPart]`, bắt buộc phải kiểm tra đường dẫn `href.contains("/truyen/")` để không thu thập nhầm liên kết thể loại hoặc banner.

### 2026-11-03: Khắc phục 6 lỗi Logic/Race Condition kiểm toán (`onCleared` ghi đè tiến độ, TTS tự phát khi đang Pause, tải thiếu chương khi Phase 2 đang crawl, kẹt phân trang chương, lệch số liệu Thống kê và kẹt `isRefreshing`)

- **Triệu chứng**:
  1. Mở một chương mới khi mạng chậm rồi bấm Back thoát ngay trong lúc màn hình còn đang xoay vòng tải (`isLoading = true`) làm mất vị trí cuộn đã lưu trước đó (bị ghi đè về chương mới với `scrollPosition = 0`).
  2. Khi TTS đang ở trạng thái Tạm dừng (`isPaused = true`), bấm chuyển chương làm TTS tự động phát thành tiếng; hoặc khi thêm/sửa từ thay thế lúc TTS đang đọc, giọng đọc vẫn đọc văn bản cũ chưa thay chữ.
  3. Trên truyện dài hàng nghìn chương, bấm `"Tải tất cả"` ngay khi vừa mở màn hình chi tiết chỉ tải 50–100 chương của trang đầu tiên; sau khi Phase 2 tải xong toàn bộ danh sách chương trong nền, cuộn xuống đáy danh sách chương không tải thêm được các chương từ 101 trở đi.
  4. Tab `"Thống kê"` trên `HomeScreen` hiển thị thẻ tổng số `"Chương"` bằng đúng số chương đọc `"Hôm nay"`; kéo làm mới (`Pull-to-Refresh`) nếu bị hủy giữa chừng làm vòng xoay `isRefreshing` kẹt vĩnh viễn.
- **Nguyên nhân gốc**:
  1. `ReaderViewModel.onCleared()` gọi `readingProgressRepository.saveReadingProgress(...)` vô điều kiện mà không kiểm tra `isLoading`, `error` hay `paragraphs.isEmpty()`.
  2. `ReaderViewModel` gộp chung `val wasPlaying = ttsState.isPlaying || ttsState.isPaused` rồi gọi `ttsManager.play()`, và `reprocessCurrentChapter()` chỉ cập nhật `TtsManager` khi `!isPlaying && !isPaused`.
  3. `StoryDetailViewModel.downloadAll()` / `downloadChapters()` lấy ngay `repository.getCachedChapters()` trong khi `crawlJob` (Phase 2) vẫn đang chạy; `loadMoreChapters()` dùng `val currentCount = _state.value.chapters.size` làm mốc cắt `.take(currentCount + 100)` nhưng `crawlJob` chỉ cập nhật `allChapters` mà không tăng kích thước danh sách hiển thị.
  4. `HomeScreen` truyền `totalChapters = stats.todayChapters` vào `ReadingStatsTab`; `HomeViewModel.refresh()` đặt `_isRefreshing.value = false` ngoài khối `finally`.
- **Cách sửa**:
  1. Thêm guard `!currentState.isLoading && currentState.error == null && currentState.paragraphs.isNotEmpty()` trong `ReaderViewModel.onCleared()`.
  2. Bổ sung `setContentPaused(text, chapterTitle)` (kèm `stateMachine.onPauseRequested()`) và `updateContentPreservingState(text, chapterTitle, targetIndex)` trong `TtsService` / `TtsManager`; tách bạch `wasPlaying` và `wasPaused` trong `ReaderViewModel`.
  3. Bổ sung `awaitCrawlAndGetLatestChapters()` chờ `withTimeoutOrNull(15_000L) { crawlJob.join() }` trước khi tải chương; quản lý phân trang bằng biến `displayedChapterLimit` và hàm pure `filterAndSortChapters`.
  4. Thêm `totalChaptersRead = progressList.sumOf { it.lastChapterNumber }` vào `ReadingStatsState` và đặt `_isRefreshing.value = false` trong `finally`.
- **Quy tắc phòng ngừa**:
  1. Mọi thao tác lưu trạng thái trong `onCleared()` hoặc `onStop()` bắt buộc phải kiểm tra dữ liệu đã nạp thành công (`!isLoading && error == null && data.isNotEmpty()`).
  2. Không bao giờ gộp hai trạng thái `isPlaying` và `isPaused` của Media/TTS thành một cờ boolean duy nhất khi chuyển chương hoặc cập nhật nội dung.
  3. Mọi cờ trạng thái loading/refreshing trên UI (`isRefreshing`, `isPreparingDownload`, `isLoadingMore`) bắt buộc phải được đặt lại về `false` bên trong khối `finally`.

### 2026-11-08: Lọt lời tác giả cuối chương trên truyện convert Wikidich (VietPhrase / Cà chua) và mất bộ lọc khi nhấn giữ đoạn văn (`ttsSeekAndPlay`) do `serviceTotal` cũ

- **Triệu chứng**:
  1. Khi nghe TTS một số chương truyện convert trên nguồn Wikidich (dịch tự động VietPhrase từ Qidian và Fanqie / "Cà chua"), các đoạn cảm ơn ở cuối chương như `"Bái tạ đại lão ... đánh thưởng khởi điểm tệ 500! Cảm tạ ... vé tháng cổ vũ, cảm tạ chư vị đặt mua, cảm tạ bỏ phiếu đề cử bằng hữu, cảm ơn!"` kèm dòng `"( tấu chương xong )"` ở đáy chương không bị bỏ qua.
  2. Một số chương có lời tác giả mở đầu bằng `"PS. Quyển sách này cho điểm vấn đề...... Cà chua sửa lại cho điểm hệ thống ... người đọc trực tiếp đánh kém bình......"` (hoặc không có tiền tố `PS.`) hoặc khi người dùng nhấn giữ (`ttsSeekAndPlay`) một đoạn văn thường ở nửa cuối chương dài ngay sau khi chuyển từ một chương ngắn hơn, bộ lọc cắt lời tác giả bị xóa trắng (`ttsSkippedParagraphCount = 0`) và TTS đọc luôn cả đoạn `PS.` ở cuối chương.
- **Nguyên nhân gốc**:
  1. Trong `TtsAuthorNoteSkipHelper.kt`:
     - Nhóm C (`THANKS_KEYWORD_REGEX` + `WEB_NOVEL_DONATION_TERM_REGEX`) trước đó mới phủ từ thuần Việt (`cảm ơn`, `cám ơn`, `đa tạ`, `thank`) và thuật ngữ Hán-Việt truyền thống (`nguyệt phiếu`, `phiếu đề cử`), nhưng văn bản convert VietPhrase của Wikidich dịch `感谢` → `"cảm tạ"`, `拜谢` → `"bái tạ"`, `月票` → `"vé tháng"`, `推荐票/投票` → `"vé đề cử"` / `"bỏ phiếu đề cử"`, `订阅` → `"chư vị đặt mua"` / `"đại gia đặt mua"`, `起点币` → `"khởi điểm tệ"`.
     - Dấu mốc kết thúc chương của Qidian `（本章完）` được VietPhrase dịch thành `"( tấu chương xong )"` (hoặc `"( bản chương xong )"`). Vì chưa có bộ nhận diện dòng kết chương dạng ngoặc, dòng này vừa không tự bị cắt khi đứng lẻ, vừa bị tính là `unmatchedCount++` trong `isValidTailSuffixFrom` khi đi sau chuỗi nhiều đoạn lời tác giả.
     - Lời tác giả từ nguồn Fanqie ("Cà chua") bàn về điểm số / đánh giá (`cho điểm hệ thống`, `cho điểm vấn đề`, `cà chua sửa lại`, `đánh kém bình`, `ngũ tinh hảo bình`, `dùng yêu phát điện`) chưa có trong Nhóm D, và ngưỡng `MAX_INTERMEDIATE_PARAGRAPH_LENGTH = 200` hơi thấp so với các đoạn danh sách cảm ơn / tâm sự dài 260–300 ký tự.
  2. Trong `ReaderViewModel.ttsSeekAndPlay(index)`:
     - Hàm tính `val effectiveLoadedCount = if (serviceTotal > 0) minOf(serviceTotal, appliedTtsParagraphCount) else appliedTtsParagraphCount`. Khi `TtsService` đang giữ `totalParagraphs` (`serviceTotal`) cũ từ một chương trước ngắn hơn (hoặc khi IPC của `MediaController` chưa kịp đồng bộ xong sau `loadChapter`), nhấn giữ vào bất kỳ đoạn truyện bình thường nào có `index >= serviceTotal` (nhưng vẫn `< appliedTtsParagraphCount`) sẽ kích hoạt nhầm nhánh `if (index >= effectiveLoadedCount)`, nạp lại toàn bộ `currentState.content` chưa lọc vào `TtsService` và đặt `ttsSkippedParagraphCount = 0`.
- **Cách sửa**:
  1. Trong `TtsAuthorNoteSkipHelper.kt`:
     - Bổ sung `CHAPTER_END_MARKER_REGEX` và `isChapterEndMarkerParagraph` nhận diện các dòng kết chương trong ngoặc (`( tấu chương xong )`, `( tấu chương hoàn )`, `( bản chương xong/hoàn/kết thúc )`, `( hết/xong/kết thúc chương [này] )`, `（本章完）`...) để tự cắt ở đáy chương và miễn trừ khỏi `unmatchedCount` trong `isValidTailSuffixFrom`.
     - Mở rộng `THANKS_KEYWORD_REGEX` (`cảm tạ`, `bái tạ`, `vạn tạ`, `khấp tạ`, `cung tạ`), `WEB_NOVEL_DONATION_TERM_REGEX` (`vé tháng`, `vé đề cử`, `đề cử phiếu`, `bỏ phiếu đề cử`, `bỏ phiếu`, `phiếu cổ vũ`, `khởi điểm tệ`, `điểm xuất phát tệ`, `truy đọc`, `chư vị/đại gia/bằng hữu/độc giả đặt mua`, `dùng yêu phát điện`, `miễn phí lễ vật`), và Nhóm D (`cho điểm hệ thống`, `cho điểm vấn đề`, `quyển sách này cho điểm`, `cà chua sửa lại`, `đánh kém bình`, `ngũ tinh/năm sao/5 sao hảo bình`, `canh một..năm`); nâng `MAX_INTERMEDIATE_PARAGRAPH_LENGTH` lên `350`.
  2. Trong `ReaderViewModel.kt`:
     - Kiểm tra trực tiếp `if (index >= appliedTtsParagraphCount)` trong `ttsSeekAndPlay(index)` và quản lý tường minh cờ `isUserSeekOverrideActive` thay vì suy diễn gián tiếp qua `minOf(serviceTotal, appliedTtsParagraphCount)`.
- **Quy tắc phòng ngừa**:
  1. Khi thiết kế bộ lọc văn bản cho truyện chữ tiếng Việt (TTS, thay chữ, lọc rác), luôn phải kiểm tra song song 2 hệ từ vựng: **thuần Việt / dịch biên tập** (`cảm ơn`, `nguyệt phiếu`) VÀ **VietPhrase convert sát nghĩa từng chữ** (`cảm tạ`, `bái tạ`, `vé tháng`, `bỏ phiếu đề cử`, `tấu chương xong`, `cà chua cho điểm`).
  2. Không bao giờ lấy `minOf` giữa biến trạng thái đồng bộ tại chỗ của `ViewModel` (`appliedTtsParagraphCount`) và biến trạng thái IPC bất đồng bộ của `Service` (`ttsManager.state.value.totalParagraphs`) để quyết định nhánh logic phá hủy bộ lọc; trạng thái của `Service` có thể còn lưu giá trị của chương trước khi dịch vụ đang dừng hoặc đang chuyển giao.

