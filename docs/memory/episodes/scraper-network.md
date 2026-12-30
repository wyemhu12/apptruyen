# Episodic Memory — Scraper & Network

> Back to [Memory Index](../INDEX.md) | [Verbatim Archive](../archive/lessons-learned-v1-v2.md)

## Scraper / Nguồn truyện

### 2026-10-13: Next.js App Router (RSC) không cung cấp đầy đủ dữ liệu trong HTML tĩnh

- **Triệu chứng**:
  1. Thẻ truyện trong trang tìm kiếm không hiển thị số chương vì text nằm trong `<span itemprop="dateModified">Chương 483</span>` với format chữ trước số sau, không khớp regex `(\d+)\s*chương`.
  2. Trang bộ lọc `/danh-sach/bo-loc` không trả về thẻ `<a href="/the-loai/...">` khi cào bằng Jsoup do client render qua JavaScript.
  3. Danh sách chương trên trang chi tiết truyện Next.js chỉ in 54 chương tĩnh (4 chương mới nhất và 50 chương đầu), không có link phân trang HTML, đồng thời không nhúng `novelId` vào DOM khiến việc phân trang qua API bị tê liệt (nhảy từ chương 50 sang 996..999).
- **Nguyên nhân gốc**: Các trang web hiện đại sử dụng React Server Components kết hợp Client Components thường chỉ render một phần khung HTML tĩnh tối thiểu (SSR) cho SEO, còn toàn bộ dữ liệu phong phú (danh sách thể loại, toàn bộ chương, ID thực thể) được tải ngầm qua các endpoint REST API nội bộ phía sau.
- **Cách sửa**:
  1. Bổ sung regex linh hoạt cả 2 chiều: `(?:Chương|Hồi|C)\s*(\d+)` và `(\d+)\s*chương`.
  2. Ưu tiên khai thác trực tiếp REST API của website (`/genres`, `/novels/{slug}`, `/novels/{novelId}/chapters`), luôn kết hợp cơ chế fallback an toàn sang HTML nếu API lỗi.
  3. Lấy trực tiếp `novelId` từ API `/novels/{slug}` và cache vào bộ nhớ thay vì dựa vào regex parse DOM HTML.
- **Quy tắc phòng ngừa**: Khi khảo sát website mới dùng Next.js/Nuxt, luôn ưu tiên kiểm tra Network Tab để tìm các REST/JSON API endpoint trước khi viết selector Jsoup HTML; không giả định rằng HTML tĩnh chứa trọn vẹn 100% dữ liệu.

### 2026-10-14: Container nội dung chương dùng `<br><br>` kết hợp footer thông báo lỗi bọc trong `<p>` làm mất toàn bộ nội dung chương

- **Triệu chứng**: Nhiều truyện trên `sstruyen.pics` (ví dụ `an-giau-o-hogwarts-lam-giao-su-chuong-1-9744041`) khi mở trên ứng dụng không hiện nội dung chương mà chỉ hiện đúng một câu: *"Nếu truyện không hiện chữ thiệu nội dung hoặc bắt nhập mật khẩu hay đăng nhập hãy báo lỗi để bên mình sửa lỗi"*.
- **Nguyên nhân gốc**:
  1. Trong `<div class="wrapper prose ...">`, nội dung chương của nhiều truyện được trình bày bằng các text node trực tiếp ngăn cách bởi `<br><br>` thay vì thẻ `<p>`.
  2. Tuy nhiên, ở cuối container `div.prose`, giao diện `sstruyen.pics` luôn chèn thêm khối `<div class="text-center mt-8"><p>===...<br><p>Nếu truyện không hiện chữ...</p></div>`.
  3. Logic cũ ưu tiên `proseEl.select("p")` và chỉ fallback sang `cleanHtml(proseEl.html())` khi `paragraphs.isEmpty()`. Vì khối footer chứa thẻ `<p>`, danh sách `paragraphs` không bao giờ rỗng, khiến scraper chỉ trích xuất dòng thông báo lỗi ở footer (dài 113 ký tự, vượt qua ngưỡng `>= 50`) và vứt bỏ 100% nội dung chương nằm ngoài thẻ `<p>`.
- **Cách sửa**:
  1. Trong `SsTruyenScraper.getChapterContent`: Loại bỏ trước `div.text-center` và `adsSelectors` khỏi `proseEl`, chuyển đổi đồng nhất cả `<br>` và `<p>` thành ký tự xuống dòng `\n`, đồng thời lọc bỏ các dòng phân cách `===...` và câu boilerplate `"Nếu truyện không hiện chữ"` trong `cleanContentText`.
  2. Trong `StoryRepository.getChapterContent`: Bổ sung kiểm tra `isCorruptedBoilerplate` để tự động tải lại và ghi đè các chương đã lỡ lưu nhầm dòng thông báo lỗi vào Room DB.
- **Quy tắc phòng ngừa**: Không bao giờ giả định container nội dung chương chỉ dùng độc nhất `<p>` hoặc `<br>`; khi trích xuất văn bản từ container bài viết, phải loại bỏ các khối footer/boilerplate trước và luôn xử lý đồng thời cả text node trực tiếp (`<br>`) lẫn thẻ `<p>`.

### 2026-10-14: Thiếu `withContext(Dispatchers.IO)` trong `WikidichScraper` gây `NetworkOnMainThreadException` và chọn nhầm thẻ `.book-publisher` đầu tiên

- **Triệu chứng**: Khi chỉ bật nguồn Wikidich, cả màn hình Khám Phá và Tìm Kiếm đều không trả về bất kỳ truyện nào, đồng thời banner `"Wikidich yêu cầu đăng nhập"` cũng không hiển thị khi chưa đăng nhập.
- **Nguyên nhân gốc**:
  1. Trong `WikidichScraper.kt`, toàn bộ các hàm `suspend` gọi thẳng `BaseScraper.fetchDocument(url)` (vốn gọi đồng bộ `OkHttpClient.execute()`) mà không bọc trong `withContext(Dispatchers.IO)`. Khi gọi từ `viewModelScope` (`Dispatchers.Main`) trên Android, OkHttp lập tức ném `android.os.NetworkOnMainThreadException` trước khi gửi HTTP request. `StoryRepository` bắt `Exception` chung, trả về `emptyList()` và xóa cờ `loginRequired`.
  2. Trong mỗi thẻ `.book-item` của Wikidich có 2 thẻ `<p class="book-publisher">`: thẻ đầu tiên (`a[href^='/user/']`) là tên người đăng, thẻ thứ hai (`a[href*='status=']`) mới là trạng thái (`Hoàn thành` / `Còn tiếp`). Lệnh `item.selectFirst(".book-publisher a")` luôn lấy tên người đăng, khiến 100% truyện bị gán `status = "Đang ra"` và bị bộ lọc `completedOnly` loại bỏ sạch.
  3. `BaseScraper.cache` lưu trang HTML `"Đăng nhập để xem nội dung"` trước khi `checkLoginRequired` ném ngoại lệ, và `StoryRepository.cachedGenres` không làm mới khi người dùng đổi nguồn truyện trong Cài đặt.
- **Cách sửa**:
  1. Bọc toàn bộ các phương thức mạng của `WikidichScraper` trong `withContext(Dispatchers.IO)`, gọi `cache.clear()` trong `checkLoginRequired`, và sửa selector trạng thái thành `.book-publisher a[href*='status=']`.
  2. Trong `StoryRepository`: gắn `cachedGenreSourceIds` để tự động làm mới danh sách thể loại khi đổi nguồn và chỉ gọi `clearLoginRequired` khi kết quả trả về không rỗng.
- **Quy tắc phòng ngừa**: Mọi phương thức `suspend` trong subclass của `BaseScraper` gọi `fetchDocument` bắt buộc phải bọc trong `withContext(Dispatchers.IO)` (vì `runTest` trong unit test JVM không kích hoạt `NetworkOnMainThreadException` của Android).

### 2026-10-14: Hai chế độ tìm kiếm tách biệt trên `wikicv.org`, giới hạn tốc độ 12 giây của `/tim-kiem` và ảnh lazy-load `data:image/png;base64` trên SsTruyện

- **Triệu chứng**:
  1. Trên nguồn Wikidich (`wikicv.org`), tìm kiếm từ khóa hoạt động nhưng lọc theo thể loại (Giới Giải Trí, Khoa Huyễn, Tiên Hiệp...) luôn báo *"Không tìm thấy truyện nào trong thể loại..."* (logcat ghi nhận request mất ~12 giây và bị cắt tại mốc timeout 10 giây).
  2. Trên nguồn SsTruyện (`sstruyen.pics`), 6 truyện đầu tiên của mỗi trang danh sách có ảnh bìa, nhưng toàn bộ 24+ truyện còn lại mất ảnh bìa hoàn toàn và khi bấm vào trang chi tiết cũng không hiện ảnh bìa/ảnh review.
- **Nguyên nhân gốc**:
  1. Trên `wikicv.org/tim-kiem` có 2 chế độ form tìm kiếm tách biệt:
     - **Chế độ 1 (Tìm theo từ khóa — `#formQuickSearch`)**: chỉ nhận `?q=<keyword>&qs=1` (`https://wikicv.org/tim-kiem?q=hogwarts&qs=1`). Nếu truyền `q=<keyword>` vào form lọc nâng cao phía trên, server không tìm theo từ khóa.
     - **Chế độ 2 (Tìm theo bộ lọc tag/thể loại/tình trạng/độ dài)**: form gửi đầy đủ `?qs=1&status=5794f03dd7ced228f4419191&<tag/genre/age/gender>&tc=&tf=0&m=<tháng>&y=<năm>&q=`.
     - Ngoài ra, endpoint `/tim-kiem` trên `wikicv.org` có cơ chế điều tiết (rate-limit throttle) giữ kết nối đúng **~12.03 giây** khi có các request liên tiếp (ví dụ vừa mở tab Khám Phá gọi `completedStories` xong chuyển sang lọc thể loại, hoặc gọi `enrichWithChapterCounts` 5 trang chi tiết). Vì `StoryRepository` đặt `perSourceTimeoutMs = 10_000L` (10.0 giây), mọi request bị giữ 12.03 giây đều bị hủy ở giây thứ 10.0 trước khi nhận phản hồi `200 OK`.
  2. Trên `sstruyen.pics`, các thẻ `<img class="lazy">` từ vị trí thứ 7 trở đi gán `src="data:image/png;base64,..."` (không rỗng!) và đặt URL thật trong `data-src="https://file.sstruyen.pics/files/covers/..."`. Biểu thức `img.attr("abs:src").ifEmpty { img.attr("src") }.ifEmpty { img.attr("data-src") }` dừng lại ở `src`, sau đó `normalizeCoverUrl` ghép tiền tố CDN thành `https://file.sstruyen.pics/files/data:image/png;base64,...`, làm vô hiệu hóa điều kiện `!url.startsWith("data:")` trong `validateCoverUrl` và lưu URL hỏng vào Room DB.
- **Cách sửa**:
  1. Trong `WikidichScraper.kt` và `StoryRepository.kt`:
     - Tách bạch 2 chế độ: `search()` gọi `$baseUrl/tim-kiem?q=$encoded&qs=1`; `getStoriesByGenre()` gọi đúng cấu trúc form lọc `$baseUrl/tim-kiem?qs=1$statusParam&$filterParam&tc=&tf=0&m=$month&y=$year&q=$startParam`; `getCompletedStories()` chuyển sang `$baseUrl/bang-xep-hang?so=5$startParam` ("Mới hoàn thành", phản hồi ~1.3s và không chạm hạn mức của `/tim-kiem`).
     - Trong `StoryRepository`: nâng `timeoutFor(wikidich)` lên `25_000L` (25s) và chỉ tải 1 trang/lượt (`sourcePagesFor`) để không bao giờ bị cắt ngang ở giây thứ 10 khi server `wikicv.org` điều tiết 12.03s.
  2. Trong `SsTruyenScraper.kt`, `StoryRepository.kt` và `StoryDetailViewModel.kt`: Tạo `extractImageSrc` ưu tiên `data-src` và loại bỏ mọi chuỗi bắt đầu bằng `data:` / chứa `base64` trước khi ghép CDN; chuẩn hóa `/covers/...` về CDN; làm sạch `coverImageUrl` hỏng trong cache Room và lắng nghe `observeStory(story.id)` trên màn hình chi tiết.
- **Quy tắc phòng ngừa**:
  1. Khi lấy URL ảnh từ thẻ `<img>` bằng Jsoup, luôn kiểm tra `data-src` / `data-lazy-src` trước `src`, và phải kiểm tra loại trừ `data:` / `base64` TRƯỚC khi nối base URL/CDN.
  2. Khi tích hợp nguồn có cơ chế throttle phía server (như `wikicv.org` giữ request 12s trên `/tim-kiem`), phải đo `time_total` của các request liên tiếp bằng `curl.exe -w`, tách các luồng duyệt trang chủ (`getCompletedStories`) ra khỏi endpoint tìm kiếm, và đặt timeout của Repository cao hơn thời gian throttle của server.

### 2026-10-28: Coil 3 thiếu `SingletonImageLoader.Factory` dùng chung `ResilientDohDns` và tham số `?o=1` trên ảnh chi tiết `/photo/<id>` của `wikicv.org` gây lệch cache key & tải lại ảnh gốc 690 KB

- **Triệu chứng**:
  1. Trên màn hình tìm kiếm / khám phá (`SearchScreen`, `ExploreScreen`), khi cuộn xuống danh sách kết quả lọc của Wikidich (`wikicv.org`), các ảnh bìa `/photo/<id>` bị xoay shimmer ~10 giây rồi rơi vào icon fallback lỗi hàng loạt.
  2. Khi bấm vào trang chi tiết truyện (`StoryDetailScreen`, ví dụ *Hoang đảo cầu sinh: Ta mang nữ thần tay xoa văn minh* — `https://wikicv.org/truyen/hoang-dao-cau-sinh-ta-mang-nu-than-tay-x-at88jlS4CDWB7GGl`), ảnh bìa hoàn toàn không hiển thị (hiện chữ cái đầu nền vàng), mặc dù ngay trước đó ở ngoài danh sách tìm kiếm truyện này đã hiện ảnh bìa bình thường.
- **Nguyên nhân gốc**:
  1. `AppTruyenApplication` chưa cài đặt `coil3.SingletonImageLoader.Factory` và `CoilModule.provideImageLoader` chưa gắn `OkHttpNetworkFetcherFactory`. Do đó, Coil 3 tự khởi tạo một `OkHttpClient()` mặc định hoàn toàn tách biệt với `OkHttpClient` của `AppModule`: không có `ResilientDohDns()` (dùng `Dns.SYSTEM`), không có `Referer` / `User-Agent` trình duyệt (`Chrome/122.0.0.0` đồng bộ với `cf_clearance` của WebView), và `readTimeout` mặc định chỉ 10s. Qua đo đạc bằng `curl.exe -q -sI --max-time 20` trên 18 URL `/photo/<id>` của `wikicv.org`, 100% ảnh trả về `cf-cache-status: DYNAMIC` (Cloudflare không cache edge cho `/photo/*`, mọi request đều dội về origin server với thời gian phản hồi tuần tự ~0.6s–0.8s/ảnh), khiến loạt request ảnh khi cuộn nhanh bị lỗi/timeout trên client mặc định của Coil.
  2. Trên trang chi tiết truyện của `wikicv.org`, thẻ `<div class="book-info"><div class="cover-wrapper"><img src="/photo/<id>?o=1"/></div></div>` gắn thêm tham số `?o=1` (ảnh gốc chưa nén). Đo thực nghiệm bằng `curl.exe -q -sI`: ảnh danh sách `/photo/6adf3c8e54b8083581ec61a4` chỉ nặng **44.2 KB** (`Content-Length: 44244`), trong khi ảnh chi tiết `/photo/6adf3c8e54b8083581ec61a4?o=1` nặng tới **690.9 KB** (`Content-Length: 690910` — gấp 15.6 lần, `cf-cache-status: DYNAMIC`); trên fixture `/photo/6a950ea654b8087c7d7c833d` là **20.3 KB** so với **69.0 KB** khi có `?o=1`. Việc giữ `?o=1` làm lệch cache key của Coil 3 (miss toàn bộ RAM/Disk cache đã nạp từ danh sách) và bắt Coil tải lại file 690.9 KB qua origin `DYNAMIC` đúng lúc màn chi tiết đang gọi lấy thông tin truyện và danh sách chương.
  3. Tại `StoryRepository.kt:445, 468` (nhánh không cache của `getStoryDetail`), hàm lưu `entity` đã gộp `resolveSafeCoverUrl` xuống Room DB nhưng lại `return resolvedStory` chứa `coverImageUrl` chưa gộp.
- **Cách sửa**:
  1. Tạo `CoilImageInterceptor.kt` (`ReadOnlyWikidichCookieJar`, `CoilImageInterceptor` gắn `WikidichScraper.DESKTOP_UA` + `Referer` theo domain, retry tối đa 1 lần cho HTTP 502/503/504 có `response.close()` hoặc `SocketTimeoutException` khi `!call.isCanceled()`, kèm log probe `CoilNet` đếm `inFlight` theo từng host ở bản debug, và `buildImageOkHttpClient` với `Dispatcher.maxRequestsPerHost = 4`).
  2. Cấu hình `OkHttpNetworkFetcherFactory(callFactory = { imageOkHttpClient })` trong `CoilModule.kt` và cài đặt `SingletonImageLoader.Factory` trên `AppTruyenApplication.kt` qua `dagger.Lazy<ImageLoader>`.
  3. Thêm `WikidichScraper.extractCoverUrl` (chọn ứng viên hợp lệ đầu tiên trong `[src, data-src]`, lọc bỏ `default-cover`/`default-avatar`/`data:`, và loại bỏ tham số `o` trên `/photo/` bằng `HttpUrl.removeAllQueryParameters("o")`); đồng thời chuẩn hóa bỏ tham số `o` trên host `wikicv.org` trong `StoryRepository.upgradeToHttps` (tự động làm sạch cả dữ liệu cũ trong Room DB khi đọc qua `toDomain()`) và trả về `resolvedStory` đã gộp `safeCoverUrl` tại `StoryRepository.kt:445-468`.
- **Quy tắc phòng ngừa**:
  1. Khi sử dụng Coil 3 (`coil-network-okhttp`) trong ứng dụng đã có `OkHttpClient` tùy chỉnh (DoH, CookieJar, custom timeout), bắt buộc cài đặt `SingletonImageLoader.Factory` trên `Application` và đăng ký `OkHttpNetworkFetcherFactory` tường minh để Coil không rơi về `OkHttpClient()` mặc định.
  2. Khi dùng chung cookie Cloudflare (`cf_clearance`) giữa WebView/Scraper và ImageLoader, phải dùng chung một hằng `User-Agent` duy nhất và bọc `CookieJar` ở chế độ chỉ đọc theo đúng domain để không lưu rác `Set-Cookie` từ CDN ảnh bên thứ ba.
  3. Đảm bảo URL ảnh bìa ở trang danh sách và trang chi tiết của cùng một nguồn được chuẩn hóa về cùng một URL (bỏ tham số kích thước gốc như `?o=1` bằng `HttpUrl`) để tận dụng tối đa RAM/Disk cache của Coil khi chuyển màn hình.

