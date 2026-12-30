# Bài Học Kinh Nghiệm (Lessons Learned)

> Ghi lại sau MỖI lần sửa bug theo quy trình `/post-fix` trong [`.agents/skills/apptruyen-debug/SKILL.md`](../.agents/skills/apptruyen-debug/SKILL.md).
> Cùng một loại lỗi lặp lại từ 3 lần trở lên thì nâng cấp thành rule trong `.agents/rules/`.
> `@planner` đọc file này ở Bước 1 trước khi lập kế hoạch.

## Mẫu Entry

```markdown
### YYYY-MM-DD: [Mô tả ngắn]

- **Triệu chứng**: Lỗi biểu hiện thế nào
- **Nguyên nhân gốc**: Vì sao xảy ra
- **Cách sửa**: Đã thay đổi gì (file chính)
- **Quy tắc phòng ngừa**: Làm sao tránh lặp lại
```

## Governance / Agent

### 2026-10-12: Allowlist bằng regex không mô hình hóa được PowerShell argument mode và bypass đường dẫn

- **Triệu chứng**: Lệnh nguy hiểm (như `Remove-Item` kẹp trong subexpression `iex`, nháy thông minh Unicode `“ ”`, toán hạng `C:/Windows/win.ini NUL` của `git diff`, và cmdlet `Get-Content` đọc secret) lọt qua allowlist regex của hook.
- **Nguyên nhân gốc**:
  1. PowerShell 5.1 tự động diễn giải các ký tự nháy kép Unicode (`“ ” „`), nháy đơn (`‘ ’`), gạch ngang (`– —`) và khoảng trắng đặc biệt (NBSP) tương đương với ký tự ASCII, cho phép nhúng subexpression `( ... )` thực thi lệnh mà regex ASCII không nhận ra.
  2. `git diff` tự động chuyển sang chế độ `--no-index` khi có ít nhất một toán hạng nằm ngoài working tree, biến lệnh "read-only" thành công cụ đọc file bất kỳ trên hệ thống khi kết hợp với thiết bị Windows `NUL`.
  3. Parser URL WHATWG `new URL()` xử lý ký tự `\@` khác với `curl`, dẫn đến nguy cơ lệch parser (parser mismatch).
- **Cách sửa**:
  1. Token hóa chuỗi lệnh sau khi cấm toàn bộ ký tự ngoài ASCII in được (`[NON_ASCII_COMMAND]`) trên toàn bộ chuỗi thô.
  2. Whitelist cờ và kiểm tra mọi toán hạng đường dẫn phải nằm trọn trong working tree của repo, cấm thiết bị Windows (`NUL`, `CON`, `AUX`, `PRN`, `COM1-9`, `LPT1-9`) và đường dẫn vượt cấp `..`.
  3. Lọc `curl.exe -q` bằng regex bare URL neo chặt 2 đầu tới 8 host nguồn truyện chính thức, không dùng parser URL lỏng lẻo.
- **Quy tắc phòng ngừa**: Mọi bộ lọc an toàn cho shell phải dựa trên whitelist tokenized arguments và kiểm soát toán hạng đường dẫn thực tế, không dùng regex pattern matching trên chuỗi thô.

### 2026-10-12: Phê duyệt chỉ bằng thẻ văn bản trong file ghi được dẫn đến nguy cơ tự mở khóa

- **Triệu chứng**: Agent có thể tự ghi dòng `[PLAN_APPROVED]` vào thân file plan, hoặc chia nhỏ các chunk ghi đè để tự đưa plan vào trạng thái mở khóa mà không qua review.
- **Nguyên nhân gốc**: Phê duyệt chỉ kiểm tra sự tồn tại của chuỗi `[PLAN_APPROVED]` mà không có máy trạng thái ràng buộc header và không khóa nội dung sau khi duyệt.
- **Cách sửa**:
  1. Kết hợp đồng thời 2 điều kiện: Header ∈ {`Approved`, `In Progress`} VÀ dòng không trống cuối cùng là `[PLAN_APPROVED]`.
  2. Khóa toàn bộ nội dung plan khi đã ở trạng thái duyệt (`[APPROVED_PLAN_LOCKED]`); muốn đổi scope phải chuyển sang `Superseded` rồi lập plan mới.
  3. Kiểm soát các thao tác ghi qua `detectApprovalTransition`, mô phỏng mọi diễn giải ghi file (`simulateWrite`) và fail closed nếu có bất thường.
  4. Cơ chế pending writes lock chống TOCTOU khi có nhiều thao tác ghi đồng thời.
- **Quy tắc phòng ngừa**: Trạng thái bảo mật không bao giờ chỉ phụ thuộc vào một token văn bản đơn lẻ; phải có máy trạng thái chuyển tiếp chặt chẽ và khóa bất biến sau khi phê duyệt.

### 2026-10-12: Reviewer CLI tiềm ẩn nguy cơ phá vỡ sandbox qua Git Bash

- **Triệu chứng**: Khi dùng Claude Code CLI với `--allowedTools`, cờ `--dangerously-skip-permissions` có thể bỏ qua toàn bộ rào cản phân quyền; Git Bash trên Windows tự động chuyển đổi path `/c/...` thành `C:/...`, vô hiệu hóa các deny-list dạng chuỗi.
- **Nguyên nhân gốc**: Bash trên Windows qua MSYS có bề mặt thực thi phức tạp và không thể kiểm soát an toàn qua deny-list chuỗi.
- **Cách sửa**:
  1. Gỡ bỏ hoàn toàn tool `Bash` và `PowerShell` khỏi Claude Reviewer CLI (`--disallowedTools Bash PowerShell mcp__*`).
  2. Chuyển sang `--permission-mode dontAsk` kết hợp `--settings` kiểm soát chặt chẽ.
  3. Toàn bộ bằng chứng thực thi lệnh được script thu thập độc lập vào `evidence.md` trước lượt review bằng danh sách lệnh cố định `EVIDENCE_COMMANDS`. Reviewer chỉ việc đọc file bằng chứng này.
- **Quy tắc phòng ngừa**: Agent reviewer không cần quyền thực thi shell trực tiếp; kiến trúc "thu thập bằng chứng trước" (pre-collected evidence) an toàn và đáng tin cậy hơn nhiều so với việc cấp quyền shell cho AI.

### 2026-10-12: Nhận diện lỗi quota Claude CLI không khớp chuỗi thực tế

- **Triệu chứng**: Khi Claude Code CLI hết quota phiên với thông báo `You've hit your session limit · resets 4:40am (Europe/Berlin)` và exit 1, script `run-claude.ps1` không nhận diện được lỗi quota, trả exit 1 (trùng với lỗi thiếu template) thay vì exit 42 để kích hoạt fallback `@reviewer`.
- **Nguyên nhân gốc**: Regex cũ tìm chuỗi `usage limit reached` hoặc `exceeded.*limit`, trong khi thông điệp thực tế của Anthropic dùng cụm `hit your session limit` và ký tự bullet `·`. Ngoài ra, việc quét regex trên cả output khi exit 0 dẫn đến dương tính giả nếu bài review bàn về rate limit của nguồn truyện.
- **Cách sửa**:
  1. Tách logic phân loại lỗi CLI vào module JS `review-run.js` (`classifyCliOutput`), dùng chung và test được bằng `node:test`.
  2. Bổ sung các pattern thực tế: `hit your (session|usage|weekly|daily) limit`, `limit · resets`, `API Error: 429|529`.
  3. Chỉ phân loại lỗi quota/auth khi `exitCode !== 0`. Khi exit 0, luôn trả kết quả `OK`. Mọi lỗi lạ khi exit ≠ 0 được phân loại là `UNKNOWN` (exit 45) để kích hoạt fallback an toàn.
- **Quy tắc phòng ngừa**: Phân tích lỗi CLI từ bên thứ ba phải dựa trên fixture chuỗi thực tế, kiểm tra mã thoát (exit code) trước khi quét nội dung văn bản, và luôn có phương án fallback an toàn cho các lỗi chưa biết.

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

## Room / Dữ liệu

### 2026-10-14: Chữ ký API thực tế của Room 3.0.3 (`androidx.room3`) cho Migration, Constructor và `withWriteTransaction`

- **Triệu chứng**: Khi nâng cấp từ `androidx.room:2.8.4` lên `androidx.room3:3.0.3`:
  1. Override `onMigrate(connection: SQLiteConnection)` báo lỗi compiler `'onMigrate' overrides nothing`; class `androidx.room3.migration.Migration` yêu cầu implement `override suspend fun migrate(connection: SQLiteConnection)`.
  2. Hằng số `RoomWarnings.NO_DATABASE_CONSTRUCTOR` được đánh dấu `@ExperimentalRoomApi` (gây lỗi `OPT_IN_USAGE_ERROR`), trong khi `@Suppress("NO_DATABASE_CONSTRUCTOR")` bằng chuỗi literal hoạt động sạch sẽ mà không cần opt-in.
  3. Hàm mở rộng `RoomDatabase.withWriteTransaction` nhận tham số `suspend TransactionScope<R>.() -> R` thay vì `suspend () -> R`, nên khi bọc qua `DatabaseTransactionRunner` cần gọi `db.withWriteTransaction { block() }`.
- **Nguyên nhân gốc**: Tài liệu tổng quan KMP và bytecode thực tế của `androidx.room3:room3-runtime:3.0.3` có khác biệt nhỏ về tên phương thức (`migrate` thay vì `onMigrate`) và receiver scope của hàm giao dịch.
- **Cách sửa**:
  1. Trong `AppDatabase.kt`: Dùng `@Suppress("NO_DATABASE_CONSTRUCTOR")` kết hợp truyền factory `{ AppDatabase_Impl() }` vào `Room.databaseBuilder` và implement `override suspend fun migrate(connection: SQLiteConnection)`.
  2. Trong `AppModule.kt`: Bọc `db.withWriteTransaction { block() }` bên trong `DatabaseTransactionRunner`.
- **Quy tắc phòng ngừa**: Khi nâng cấp thư viện major version (như Room 3 KMP), luôn chạy cổng biên dịch `compileDebugKotlin` độc lập ngay sau phase DB để xác minh chữ ký bytecode thực tế trước khi viết tiếp các tầng khác.

### 2026-10-15: Lệch chuẩn `Story.id` giữa các Scraper và `StoryRepository` làm hỏng cache Offline của Wikidich và gây ghi đè dữ liệu khi trùng `slug`

- **Triệu chứng**:
  1. Truyện tải từ nguồn Wikidich không thể mở trang chi tiết (`StoryDetailScreen`) khi mất kết nối mạng dù đã tải đầy đủ chương vào Room DB.
  2. Khi mở cùng một bộ truyện có chung `slug` (ví dụ `pham-nhan-tu-tien`) ở cả Tàng Thư Viện và SsTruyện, bản ghi ở nguồn mở sau sẽ `@Upsert` ghi đè `sourceId`, `url` của truyện trong bảng `stories` và ghi đè toàn bộ URL chương của nguồn trước trong bảng `chapters`.
- **Nguyên nhân gốc**:
  1. `WikidichScraper` đặt `Story.id = "${sourceId}_$slug"` (`"wikidich_..."`), trong khi `TangThuVienScraper` và `SsTruyenScraper` đặt `Story.id = slug` trần (không có tiền tố nguồn), còn `StoryRepository.getStoryDetail(storyUrl)` chỉ dùng `extractStoryId(storyUrl)` cắt chuỗi sau dấu `/` cuối cùng để gọi `storyDao.getStoryById(storyId)`. Do đó với mọi truyện Wikidich, `storyDao.getStoryById(rawSlug)` luôn trả về `null`.
  2. Vì `stories.id` là khóa chính duy nhất của bảng `stories` và khóa ngoại `storyId` của bảng `chapters`/`reading_progress`, việc dùng `slug` trần không kèm `sourceId` khiến hai nguồn khác nhau có chung `slug` va chạm khóa chính trực tiếp.
- **Cách sửa**:
  1. Chuẩn hóa `Story.id` và `Chapter.storyId` thành `"${sourceId}_$slug"` đồng nhất trên cả `TangThuVienScraper`, `SsTruyenScraper` và `WikidichScraper`.
  2. Thêm `storyDao.getStoryByUrl(url)` và hàm `StoryRepository.findCachedStory(storyUrl)` tra cứu theo thứ tự: (a) khớp chính xác theo `url`, (b) khớp theo ID chuẩn `"${matchedSource.sourceId}_$rawSlug"`, và (c) fallback sang ID legacy `rawSlug` **chỉ khi** `legacyCached.sourceId == matchedSource.sourceId` (hoặc khi nguồn cũ đã gỡ như `truyencom`/`truyenfull`).
  3. Bảo toàn khóa chính `id = cached.id` / `existing.id` khi cập nhật metadata trong `StoryRepository.getStoryDetail`, `StoryRepository.refreshLibraryStories`, `StoryRepository.mergeAndInsertChapters` và `DownloadRepository.snapshotStoryMetadata` để không làm mất liên kết chương đã tải của dữ liệu cũ.
- **Quy tắc phòng ngừa**: Trong kiến trúc gộp nhiều nguồn truyện (multi-source aggregator), khóa chính của thực thể (`Story.id`, `Chapter.storyId`) bắt buộc phải mang tiền tố định danh nguồn (`"${sourceId}_$slug"`), và mọi truy vấn đọc cache từ URL phải đối chiếu `sourceId` hoặc `url` thay vì chỉ cắt `slug` từ đường dẫn.

## TTS / MediaSession

### 2026-10-14: Phân biệt trạng thái Pause lúc đang tải chương kế tiếp (`PausedDuringAutoAdvance`) với Pause khi chuyển chương thủ công

- **Triệu chứng**:
  1. Nếu chặn lệnh `play()` kế tiếp dựa trên điều kiện rộng `state != BufferingAutoAdvance` khi `setContentForAutoAdvance()` được gọi, mọi thao tác chuyển chương thủ công (`nextChapter()`, `prevChapter()` gọi `pause()` trước; `navigateToChapter()` gọi `stop()` trước) đều bị nuốt mất lệnh `play()`.
  2. Ngược lại, nếu chỉ kiểm tra ở `setContentForAutoAdvance()` mà không chặn ở đầu hàm `TtsService.play()`, lời gọi `ttsManager.play()` liền kề tại `ReaderViewModel.kt:455` sẽ kích hoạt phát lại ngay sau khi user vừa bấm Pause.
  3. Trong lúc `BufferingAutoAdvance`, `TtsState.isPlaying == false`, nên nút 1 chạm tai nghe và listener mất AudioFocus nếu kiểm tra `_state.value.isPlaying` sẽ không gọi `pause()`.
- **Nguyên nhân gốc**: Luồng auto-advance và luồng chuyển chương thủ công dùng chung `loadChapter(autoPlay = true)` (`setContentForAutoAdvance` + `play()`), đồng thời tầng UI (`TtsState.isPlaying = false`) và tầng MediaSession (`STATE_BUFFERING`) có trạng thái khác nhau trong cửa sổ 1–3s tải chương.
- **Cách sửa**:
  1. Bổ sung trạng thái `PausedDuringAutoAdvance` và cờ một lần `suppressNextPlay` trong `TtsPlaybackStateMachine`: chỉ vào `PausedDuringAutoAdvance` khi `pause()` xảy ra lúc đang `BufferingAutoAdvance`; khi `onAutoAdvanceContentLoaded()` chạy từ `PausedDuringAutoAdvance` thì bật `suppressNextPlay = true` để `onPlayRequested()` ở đầu `TtsService.play()` nuốt đúng một lệnh `play()` từ `ReaderViewModel.kt:455`.
  2. Đổi điều kiện kiểm tra ở 1 chạm tai nghe và AudioFocus loss sang `stateMachine.isActiveOrBuffering`.
- **Quy tắc phòng ngừa**: Mọi cơ chế chặn race condition bất đồng bộ phải gắn chặt với trạng thái nguồn cụ thể (`PausedDuringAutoAdvance`) và được kiểm chứng trên đúng chuỗi lời gọi thực tế từ ViewModel tới Service.

### 2026-12-08: Lọt lời tác giả TTS do ký tự ẩn/fullwidth, `TextFormatHelper` `p. s:`, ghép dòng đơn và thiếu lọc chữ ký nhúng/dịch

- **Triệu chứng**:
  1. Dù đã bật `"Bỏ qua lời tác giả cuối chương"` trên v3.1.0, một số ít chương vẫn bị TTS đọc thành tiếng các đoạn `PS.` / `(PS: ...)` (ví dụ đoạn than phiền cho điểm Cà chua hoặc lịch cập nhật hai canh / sách mới kỳ) khi chúng chứa ký tự ẩn (`\u200B`, `\uFEFF`), ký tự fullwidth (`ＰＳ．。`), viết thường `p.s:` bị `TextFormatHelper` tách thành `p. s:`, bị ghép bằng `\n` đơn hoặc nối trực tiếp sau câu truyện do `<br>` bị làm phẳng trên Wikidich.
  2. Các dòng chữ ký nguồn như `"Truyện được nhúng bởi..."`, `"Truyện được dịch bởi..."` ở đầu, giữa hoặc cuối chương vẫn bị TTS đọc thành tiếng; nếu xóa thẳng các đoạn đầu/giữa chương khỏi `ttsParagraphs` sẽ làm lệch chỉ mục highlight `currentParagraph` trên `ReaderScreen`.
- **Nguyên nhân gốc**:
  1. `normalizeForMatching` chỉ chạy `Normalizer.Form.NFC` nên không bỏ được ký tự ẩn/fullwidth; `EXPLICIT_SHORT_PREFIX_REGEX` không khớp khoảng trắng chèn giữa `p.` và `s` từ `TextFormatHelper`; vòng quét đuôi chương chỉ kiểm tra toàn đoạn mà chưa tách nhánh cắt từng dòng `\n` hoặc cắt hậu tố inline có ánh xạ cụm Unicode về vị trí UTF-16 gốc, đồng thời `matchesGroupCOrD` chạy trước nhánh cắt một phần sẽ nuốt luôn dòng truyện đi trước nếu không ưu tiên cắt một phần.
  2. Chưa có cơ chế bỏ qua theo chỉ mục (`skippedInlineIndices`) ở `TtsService`/`TtsManager` để giữ nguyên kích thước `ttsParagraphs` cho chữ ký đầu/giữa chương, và `updateContentPreservingState` 3 tham số trước đó gọi `speakCurrent()` trước khi áp dụng tập chỉ mục bỏ qua.
- **Cách sửa**:
  1. Tạo `TtsAuthorNotePatterns.kt` chuẩn hóa theo cụm (`buildIndexedNormalizedText` ánh xạ 1:1 về UTF-16 gốc, bảo vệ dấu nháy đơn trong tên riêng như `Kha'Zix`), bổ sung Nhóm D VietPhrase an toàn (không thêm `"tăng thêm"` trần vào `CANH_CTX`) và Nhóm A3 hai tầng (giới hạn `<= 200` ký tự, chặn đa câu & văn xuôi kể chuyện).
  2. Refactor `TtsAuthorNoteSkipHelper.kt` (`MAX_TAIL_PARAGRAPHS = 15`) dùng `resolveParagraphTailAction` ưu tiên cắt một phần `\n`/inline trước Group C/D (chặn cuộn ngược đường kẻ `---` khi cắt một phần), giữ placeholder không rỗng + `skippedInlineIndices` cho chữ ký thân chương và gập đuôi liền kề để đoạn cuối luôn đọc được.
  3. Bổ sung `findNextSpeakableIndex`/`findPrevSpeakableIndex` trong `TtsPlaybackStateMachine`, overload 4 tham số nguyên tử `updateContentPreservingState(..., skippedIndices)` + `finishChapterForAutoAdvance()` trong `TtsService`/`TtsManager` (dọn sạch `pending*` khi chuyển chương chưa bind/`shutdown()`), và đồng bộ `effectiveSkippedCount` trong `ReaderViewModel`.
- **Quy tắc phòng ngừa**:
  1. Khi cắt hậu tố inline trên văn bản tiếng Việt đã chuẩn hóa (NFC/bỏ ký tự ẩn), bắt buộc phải dùng bảng ánh xạ cụm ký tự (`normToRawStart: IntArray`) thay vì dùng chỉ số chuỗi đã chuẩn hóa để cắt trực tiếp chuỗi gốc; và luôn kiểm tra cắt một phần (`\n` / inline) trước khi quy chụp cả đoạn là lời tác giả Group C/D.
  2. Mọi cơ chế bỏ qua đoạn văn ở đầu/giữa chương cho TTS phải giữ nguyên số lượng đoạn không rỗng trong `ttsParagraphs` và bỏ qua bằng `skippedParagraphIndices` trong `TtsService` để không bao giờ phá vỡ ánh xạ 1:1 với `ReaderScreen`.
  3. Mọi cập nhật nội dung khi TTS đang phát phải truyền tập chỉ mục bỏ qua nguyên tử trong cùng hàm `updateContentPreservingState(..., skippedIndices)` trước khi gọi `speakCurrent()`.

### 2026-12-09: Khựng và bể tiếng VieNeu-TTS v3 Turbo ở tốc độ `1.4x` do `AudioTrack.setPlaybackParams` trên `PCM_FLOAT`, `targetFlushFrames` mù tốc độ, đệm `0.50s` và `STATE_FLUSHED` pre-roll

- **Triệu chứng**: Khi nghe VieNeu-TTS v3 Turbo trên Samsung Galaxy Z Fold 8 Ultra (Android 16 / API 36) ở tốc độ `1.4x`, giọng đọc thường xuyên bị khựng giữa câu và bị rè/bể tiếng.
- **Nguyên nhân gốc**:
  1. `AudioTrackStreamPlayer` mở `AudioTrack` ở `ENCODING_PCM_FLOAT` và gọi `track.playbackParams = PlaybackParams().setSpeed(1.4f)` — ủy thác kéo giãn thời gian cho `AudioFlinger` (`TimestretchBufferProvider`), vốn hay gây clipping cứng/rè kim loại trên HAL Samsung khi đỉnh sóng gần `±1.0f` hoặc khi có underrun.
  2. `VieNeuOnnxSynthesizer.targetFlushFrames()` tính `leadSec = emittedSamples / 48000.0 - elapsedSec` mà không chia cho `speed` (`1.4x`), nên đánh giá quá cao thời lượng đệm và nhảy vọt lên gom `25` frame (`~1.0–1.5s` đứng hình) làm cạn sạch vòng đệm `AudioTrack` `0.50s` (`0.357s` thực tế ở `1.4x`).
  3. `startUtterance()` gọi `track.play()` ngay ở 0 frame với ngưỡng `100 ms` (`71 ms` ở `1.4x`); đồng thời mỗi frame cấp phát ~90 `ByteBuffer.allocateDirect()` (~1.500 lần/giây ở `1.4x`), phiên `sessAc` 1 layer bị chạy 4–6 luồng với `allow_spinning = 0` gây tranh chấp `futex`, và `matVecTranspose` chỉ dùng 1 biến cộng dồn `acc`.
  4. Ngoài ra, theo hợp đồng AOSP `AudioTrack.cpp`, ghi dữ liệu pre-roll trực tiếp vào `AudioTrack` đang ở trạng thái `STATE_FLUSHED` (sau `pause(); flush()`) khiến lần `flush()` kế tiếp khi bỏ qua đoạn bị bỏ qua im lặng (rò rỉ âm thanh cũ) và `obtainBuffer()` ép `kNonBlocking` dễ rơi chunk đầu tiên (`written == 0`).
- **Cách sửa**:
  1. Tạo `SonicPcmTimeStretcher.kt` chuyển float32 sang `PCM_16BIT` qua bộ nén mềm `C^1` soft-knee (`-1 dBFS` / `0.891f`, ngưỡng `0.85f`, trần `0.96f`, lọc `NaN`/`Inf`) và chạy `androidx.media3.common.audio.SonicAudioProcessor` nội bộ trong coroutine writer (`flush(StreamMetadata.DEFAULT)`, early-return idempotent chống flush giữa các chunk, bypass zero-copy ở `1.0x/1.0x`, gọi `queueEndOfStream()` đúng 1 lần + vòng lặp hữu hạn tránh lỗi Media3 `#3623` khi `pitch < 1.0f`).
  2. Chuyển `AudioTrackStreamPlayer` sang `ENCODING_PCM_16BIT` gốc `1.0x` (bỏ `setPlaybackParams`), mở rộng đệm lên `2.0s` (`96,000` frame / 192 KB), đệm pre-roll (`320 ms` / `450 ms`) trong `preRollQueue: ArrayDeque<ShortArray>` nội bộ Kotlin rồi mới gọi `play()` trước khi xả ra `AudioTrack`, cô lập từng câu đọc trong `UtteranceSession` (chứa `writerJob`, `eosDeferred`, `lastRawHeadUnsigned`, `monotonicPlayedFrames`, `speechOutputFramesPending` dưới 2 khóa lá không lồng nhau `trackStateLock` và `accountingLock`), và nâng `MAX_BUFFERED_LEAD_SECONDS` lên `3.5f`.
  3. Bổ sung `computeTargetFlushFrames(...)` nhận `playbackSpeed` và `bufferedLeadSecondsProvider` thực tế (lead-in `4/6`, trần streaming `10` frame), tách `acousticOptions` cho `sessAc` (`<= 2` luồng), dùng `ReusableKvSlot` ping-pong & `codesBuf`/`lengthsBuf` tái sử dụng, và tối ưu `VieNeuSampler` (`matVecTranspose` 4 biến cộng dồn, `SamplerScratch` + `sampleWithCounts`, `embedRowInto`).
- **Quy tắc phòng ngừa**:
  1. Không dùng `AudioTrack.setPlaybackParams` trên `ENCODING_PCM_FLOAT` cho TTS biến tốc; luôn dùng `SonicAudioProcessor` (Media3) xử lý nội bộ có headroom mềm và đẩy `PCM_16BIT` `1.0x` thuần ra `AudioTrack`.
  2. Không bao giờ ghi trước (`writeBlocking`) vào một `AudioTrack` tái sử dụng đang ở trạng thái `STATE_FLUSHED`; phải đệm pre-roll trên bộ nhớ Kotlin và gọi `play()` trước lần `writeBlocking()` đầu tiên.
  3. Mọi cơ chế tính toán đệm streaming (`targetFlushFrames`, pacing) phải lấy số liệu theo thời gian thực ở tốc độ phát hiện tại và giới hạn kích thước lô tối đa để không bao giờ gây đứng hình giữa câu.

### 2026-12-13: Nổ lộp bộp, vỡ giọng và khựng VieNeu-TTS 30–60 giây sau khi tắt màn hình do hạ xung CPU One UI, `allow_spinning = "0"`, thiếu phục hồi underrun + micro-fade và trộn `silentPlayer` `44.1 kHz`

- **Triệu chứng**: Sau bản v3.2.1, phát VieNeu-TTS v3 Turbo ở `1.4x` khi bật màn hình nghe mượt, nhưng sau khi khóa màn hình khoảng `30s–1m` (trên Samsung Galaxy Z Fold 8 Ultra Android 16 / One UI, kể cả khi đã đặt Pin `Không hạn chế`) thì xuất hiện tiếng nổ lộp bộp, vỡ giọng và khựng liên tục.
- **Nguyên nhân gốc**:
  1. Khi tắt màn hình khoảng `30–60s` (Light Doze / hạ xung One UI), `PARTIAL_WAKE_LOCK` chỉ ngăn ngủ sâu chứ không ngăn hệ thống hạ xung hoặc đẩy luồng `nice = 0` (`Dispatchers.IO` của `AudioTrackStreamPlayer`, `Dispatchers.Default` và C++ worker của `VieNeuOnnxSynthesizer`) sang lõi tiết kiệm điện (`LITTLE`), đồng thời `"session.intra_op.allow_spinning" = "0"` gây hơn 300 lần ngủ/đánh thức `futex` mỗi giây qua 18 lượt chạy ONNX/frame và app chưa gửi ADPF `PerformanceHintManager` deadline hints cho Power HAL.
  2. Khi bị hụt đệm (underrun) lần đầu, `AudioTrackStreamPlayer` giữ `PLAYSTATE_PLAYING` ở mức `0 ms` đệm, không tạm gom đệm lại và không có fade-in/out `4 ms` nên các gói PCM ~228 ms kế tiếp đập thẳng ở biên độ khác `0` tạo vòng xoáy nổ DC 3–4 lần/giây; đồng thời `TtsService` chạy song song `silentPlayer` `44.1 kHz` cùng `AudioTrack` `48 kHz` và `MAX_BUFFERED_LEAD_SECONDS = 3.5f` quá mỏng cho pha tụt xung tắt màn hình.
- **Cách sửa**:
  1. Tạo `VieNeuPerformanceHint.kt` (`ISynthesisPerformanceHint` bind qua `TtsModule.kt`, `PerformanceHintManager` API 31+, `setThreads` API 34+, `OrtWorkerTidDiscovery` dò worker TID sau `sessPre` kèm fallback `[synthTid]` khi ném lỗi/null, và `createDedicatedAudioDispatcher`).
  2. Tách `VieNeuAudioWriter` (`THREAD_PRIORITY_URGENT_AUDIO`, đóng an toàn qua `activeWriterJobs`, không đóng trong `tryReleaseTrack()`) và `VieNeuSynthWorker` (`THREAD_PRIORITY_AUDIO`, đóng an toàn qua `activeSynthTasks` + `dispatcherLock` khi `!loaded`), bật ORT spin giới hạn `"session.intra_op.allow_spinning" = "1"` + `"session.intra_op.spin_duration_us" = "500"` + `inter_op = "0"`, và đo ADPF CPU thuần trong `measureCpuAndReportHint` (loại trừ `delay()` điều tiết).
  3. Nâng `AudioTrack` lên `3.0s` (`144,000` frame / `288 KB`), `CHANNEL_CAPACITY = 64`, thêm `applyFadeInInPlace` / `applyFadeOutInPlace` / `buildDecayRampToZero` (`4 ms`), phục hồi underrun (`pauseTrackForRebuffer` gọi `pause()` không `flush()` để giữ `playbackHeadPosition` đơn điệu + nhánh `EndOfStream` luôn `play()`), nâng đệm tắt màn hình `preRoll` (`650/850 ms`) + lead (`4.5f` bật / `7.0f` tắt màn hình), tắt `silentPlayer` `44.1 kHz` khi VieNeu đang đọc (`TtsPocketModePolicy.shouldRunSilentPlayer`), và thêm thẻ hướng dẫn Pin `VieNeuBatteryOptimizationCard.kt`.
- **Quy tắc phòng ngừa**:
  1. Mọi engine tổng hợp AI + ghi `AudioTrack` chạy nền khi tắt màn hình phải chạy trên luồng chuyên biệt ưu tiên âm thanh (`THREAD_PRIORITY_URGENT_AUDIO` cho writer, `THREAD_PRIORITY_AUDIO` cho synth) với cơ chế đóng executor đếm tham chiếu (`activeWriterJobs` / `activeSynthTasks`), kèm ADPF `PerformanceHintManager` chỉ đo thời gian CPU thuần (tuyệt đối không tính thời gian `delay()` hay `writeBlocking()`).
  2. Phục hồi underrun `AudioTrack` bắt buộc chỉ gọi `pause()` mà KHÔNG gọi `flush()` (tránh reset `playbackHeadPosition` về `0`), và nhánh `EndOfStream` phải luôn gọi `play()` khi đang rebuffer để không treo câu ngắn ở cuối đoạn.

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

## Build / Gradle / CI

### 2026-10-19: Khắc phục Mirror Tests, Cổng Android Lint `abortOnError`, ProGuard `@Serializable`, Cleartext HTTP, Cache TTL `BaseScraper` và Xóa Cookie Đa Miền

- **Triệu chứng**:
  1. Một số Unit Test (`TtsManagerTest`, `NavigationUtilsTest`) định nghĩa lại hàm `private fun` bên trong file test thay vì gọi hàm thực tế của production code; `TangThuVienScraper` chưa có unit test `MockWebServer`; `TestJsoup.java` và `LacaTruyenApiTest.kt` gọi mạng thật hoặc chỉ in `println` mà không có assertion.
  2. `app/build.gradle.kts` đặt `lint { abortOnError = false }`, khiến các lỗi Android Lint (`ContextCastToActivity` trên `ReaderScreen.kt`, `NonObservableLocale` trên `SettingsScreen.kt`) không chặn build; trên Windows, `local.properties` chứa đường dẫn SDK có dấu `\` bị Lint bắt lỗi `PropertyEscape`.
  3. `AndroidManifest.xml` bật `android:usesCleartextTraffic="true"` trên toàn ứng dụng; một số dữ liệu truyện cũ trong Room DB hoặc HTML trả về URL ảnh bìa/chương `http://` sẽ bị chặn ngầm khi khóa cleartext nếu không tự động nâng cấp lên `https://`.
  4. `BaseScraper.responseCache` lưu kết quả HTML trong RAM suốt phiên chạy mà không có thời hạn (TTL), khiến danh sách chương mới hoặc trạng thái truyện sau khi đăng nhập bị cũ.
  5. `AndroidCookieStore.removeCookies` với `cookieNames.isEmpty()` chỉ ghi đè `name=` mà không kèm `Domain=.$domain`, nên các cookie phiên làm việc đặt ở cấp miền cha (như `.wikicv.org`) không bị xóa sạch khỏi `CookieManager`.
- **Nguyên nhân gốc**:
  1. Khi viết test ban đầu cho các hàm `internal`/`private`, người viết copy logic sang file test (Mirror Test) thay vì mở phạm vi `internal` trên hàm production; `TangThuVienScraper` hardcode hằng số `BASE_URL` nên khó trỏ vào `MockWebServer`.
  2. `abortOnError = false` được tắt tạm thời khi khởi tạo project nhưng chưa được bật lại kèm cấu hình `app/lint.xml` cho `PropertyEscape` trên Windows.
  3. Chưa có cơ chế tự động chuẩn hóa `http://` → `https://` ở tầng Scraper (`validateCoverUrl`, `fixUrl`) và Repository (`upgradeToHttps`).
  4. `CacheEntry` trong `BaseScraper` chưa lưu `timestamp: Long` để kiểm tra hạn sử dụng.
  5. `CookieManager.setCookie` của Android WebView phân biệt cookie host-only và domain cookie có thuộc tính `Domain=.<host>`.
- **Cách sửa**:
  1. Thêm `customBaseUrl: String? = null` vào `TangThuVienScraper` và tạo `TangThuVienScraperTest` (5 `@Test` `MockWebServer`); xóa sạch các hàm mirror trong `TtsManagerTest` và `NavigationUtilsTest` để gọi trực tiếp hàm `internal` của production code; chuyển `TestJsoup` và `LacaTruyenApiTest` (`BaseScraperCacheTest`) sang offline fixture / `MockWebServer` với assertions đầy đủ; xóa file mã chết `CryptoJS.kt`.
  2. Tạo `app/lint.xml` bỏ qua `PropertyEscape` cho `local.properties`, bật `abortOnError = true` trong `app/build.gradle.kts`, dùng `LocalActivity.current` trong `ReaderScreen.kt` và `Locale.ROOT` trong `SettingsScreen.kt`; thu hẹp rule ProGuard Jsoup và giữ `@Serializable class com.personal.apptruyen.data.model.**`.
  3. Đặt `android:usesCleartextTraffic="false"` trong `AndroidManifest.xml` và tự động nâng cấp `http://` → `https://` tại `BaseScraper.validateCoverUrl`, `WikidichScraper.fixUrl` và `StoryRepository.upgradeToHttps`.
  4. Thêm `CACHE_TTL_MS = 10 * 60 * 1000L` và `nowMs()` vào `BaseScraper.kt` để tự động loại bỏ bản ghi cache quá 10 phút.
  5. Trong `AndroidCookieStore.removeCookies`, chuẩn hóa `normalizedUrl`, xóa cả bản ghi host-only lẫn `Domain=.$domain` khi `cookieNames.isEmpty()`, và luôn gọi `cookieManager.flush()`.
- **Quy tắc phòng ngừa**:
  1. Tuyệt đối cấm viết "Mirror Test" (sao chép hàm từ `src/main` sang `src/test`); mọi unit test phải gọi trực tiếp hàm/lớp thực tế của production code và không được gọi mạng thật.
  2. Luôn duy trì `lint { abortOnError = true }` trong `app/build.gradle.kts` và kiểm chứng bằng `.\gradlew.bat lintDebug` trước khi hoàn tất.
  3. Khi giữ `android:usesCleartextTraffic="false"`, mọi điểm tiếp nhận URL từ HTML/DB (ảnh bìa, URL truyện, URL chương) phải có bước nâng cấp `http://` → `https://` cho các nguồn hỗ trợ HTTPS.

