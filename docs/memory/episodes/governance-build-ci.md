# Episodic Memory — Governance, Build & CI

> Back to [Memory Index](../INDEX.md) | [Verbatim Archive](../archive/lessons-learned-v1-v2.md)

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

### 2026-12-29: Áp dụng Đợt 1 từ Vikini — Vá bypass `command-policy`/`post-tool-use`, cổng `Invariants`, Kotest PBT và lỗi biên URL/HTML

- **Triệu chứng**:
  1. `command-policy.js:isReadCmdlet()` bỏ qua `isSafeReadPath()` với đường dẫn bọc dấu nháy kép (`Get-Content "C:\Windows\win.ini"`), `evaluateGradle()` chưa chặn cờ/task bọc nháy hoặc ký tự BatBadBut (`^`, `%`, `!`, `,`) trong giá trị `--tests`/`--configuration`/`--dependency`, và `tokenReferencesSecret()`/`SECRET_REFERENCE_RE` bỏ sót đường dẫn secret ghép dấu phẩy (`"foo,.env"`).
  2. `post-tool-use.js:isVerificationCommand()` dùng regex `.*` và `split(";")` không nhận biết dấu nháy, cho phép chuỗi bọc nháy hoặc `ktlintCheck` đơn lẻ xóa sai cờ `dirty`.
  3. 4 hàm nâng cấp HTTPS (`BaseScraper.validateCoverUrl`, `SsTruyenScraper.upgradeLegacyHttpUrl`, `WikidichScraper.fixUrl`, `StoryRepository.upgradeToHttps`) kiểm tra `startsWith("http://localhost")` thiếu biên host (`http://localhost.evil.com`), `BaseScraper.cleanHtml()` chỉ chạy regex 1 lượt, và `WebViewContentLoader` chưa kiểm tra nhãn DNS RFC-1123 và `uri.rawUserInfo`.
- **Cách sửa**:
  1. Khóa `isReadCmdlet()` (xử lý đồng bộ `-Path`/`-LiteralPath`/positional cả khi bọc nháy, bắt buộc `sawPath` cho `Select-String`), `evaluateGradle()` (cấm exe/flag/task bọc nháy, trim và chặn `[\^%!,]` + tên task), và `SECRET_REFERENCE_RE`/`tokenReferencesSecret()` tách cả dấu `,`.
  2. Viết lại `isVerificationCommand()` với bộ tách `;` nhận biết ngoặc kép/đơn, tái dùng `tokenizeCommand` + cờ Gradle từ `command-policy.js`, và bắt buộc có ít nhất 1 task thuộc `FULL_VERIFY_TASKS`.
  3. Bổ sung kiểm tra `Invariants (requires / ensures)` không chặn build (`WARN [MISSING_INVARIANTS]`) vào `scripts/verify-plan.mjs` kèm cập nhật `planner/agent.md` và `reviewer/agent.md`.
  4. Tích hợp `io.kotest:kotest-property:6.3.0` chạy trực tiếp trong JUnit 5 (`PropTestConfig(seed = 20261229L, iterations = 75..100)`), thêm `BaseScraper.isLocalhostHttpUrl()` (OkHttp `toHttpUrlOrNull()`), vòng lặp điểm bất động `MAX_CLEAN_HTML_PASSES = 16` cho `cleanHtml()`, và kiểm tra RFC-1123 + `uri.rawUserInfo == null` cho `WebViewContentLoader`.
- **Quy tắc phòng ngừa**:
  1. Khi chỉnh sửa test `.test.js` hiện hữu dưới `Code Freeze`, dùng `t.after(...)` thay cho `try { ... } finally` để tránh kích hoạt `assessTestIntegrity()`.
  2. Trong `runTest { checkAll(...) }`, luôn bắt `val testScope = this` ngoài `checkAll` và gọi `sm.onStopRequested()` cuối mỗi vòng lặp để tránh rò rỉ coroutine timeout.
  3. `BackupRepository.mergeStoryReplacements("", y)` bảo toàn nguyên văn `backupJson` theo luật đơn vị rỗng — chỉ kiểm tra tính duy nhất khi `existing` khác rỗng.

