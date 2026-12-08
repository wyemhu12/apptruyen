# Kế hoạch triển khai: Tự động bỏ qua lời tác giả / phần cảm ơn ở cuối chương khi nghe TTS (Hướng 1 + Hướng 2)

> **Trạng thái**: Completed
> **Revision**: 4
> **Ngày tạo**: 2026-11-02
> **Planner**: @planner ([PLANNER_MODEL: gemini-4-argon])

## Technical Plan

### 1. Mục Tiêu (Goal) & Out of Scope (What We're NOT Doing)

#### Mục tiêu (Goal)
1. **Hướng 1 — Tự động cắt đuôi chương theo dấu hiệu mở đầu khi nghe TTS (Truncate-from-Marker ở vùng đáy chương)**:
   - Chỉ lọc văn bản gửi sang bộ phát TTS (`ttsManager.setContent` và `ttsManager.setContentForAutoAdvance`), **tuyệt đối KHÔNG xóa hoặc ẩn bất kỳ đoạn văn nào trên giao diện đọc `ReaderScreen`** (`state.content` và `state.paragraphs` giữ nguyên 100%). Khi không có đoạn nào bị cắt (`skippedCount == 0`), truyền nguyên văn chuỗi `processed` sang `ttsManager` (không nối chuỗi lại).
   - Giới hạn vùng quét ở **vùng đáy chương**: quét trong `25%` số đoạn cuối chương (`((total + 3) / 4).coerceIn(3, 12)` — tối thiểu `3` đoạn cuối, tối đa `12` đoạn cuối), nhưng **luôn bảo vệ giữ lại ít nhất đoạn đầu tiên (`index == 0`, `scanStartIndex >= 1`)** để chương ngắn 1–2 đoạn không bao giờ bị cắt rỗng.
   - Chuẩn hóa Unicode `Normalizer.Form.NFC` + không phân biệt hoa thường (`Locale.ROOT`), bao phủ 4 nhóm nhận diện đặc trưng của truyện dịch và truyện convert (`Wikidich`, `SsTruyện`) kèm cơ chế chống cắt nhầm cảnh kết chương / chú thích nội dòng / lời thoại / câu kể:
     - **Nhóm A1 (Tiền tố lời tác giả kết chương tường minh — bắt buộc có dấu phân cách hoặc bọc trong ngoặc mở đầu, cắt ngay từ đoạn khớp `i` đến hết chương)**: `PS:`, `P/S:`, `P.S`, `Ps1`, `Ps2`, `Lời tác giả`, `Tác giả nói`, `Tác giả có lời`, `Tác giả nhắn`, `Lời của tác giả`, `Ngoài lề:`, `Tâm sự tác giả`, `Tâm sự của tác giả` (kể cả khi mở đầu bằng dấu ngoặc `(`, `[`, `【`, `「`, `『`, `-`, `–`, `—`, `*`, `"`, `“`). Với các tiền tố dạng cụm từ chữ (`Lời tác giả`, `Tác giả nói`, `Tác giả có lời`, `Tác giả nhắn`, `Lời của tác giả`, `Tâm sự tác giả`, `Tâm sự của tác giả`, `P.S`), **bắt buộc phải theo sau bởi dấu phân cách** (`:`, `：`, `-`, `–`, `—`, `.`, `!`, `~`, `)`, `]`, `】`, `」`, `』`) hoặc cụm tiền tố nằm trong cặp ngoặc mở đầu đoạn (`(Lời tác giả) ...`, `[Tác giả nói] ...`), và phần văn bản ngay sau dấu phân cách **không được mở đầu bằng dấu ngoặc thoại** (`"`, `“`, `‘`, `「`, `『`, `«`) để không bao giờ cắt nhầm câu tự sự như *"Tác giả nói gì thì độc giả cũng chẳng quan tâm."* hay *"Tác giả nói: “Ta sẽ không viết nữa.”"*
     - **Nhóm A2 (Tiền tố chú thích dịch giả / converter & tiểu kịch trường — chỉ cắt khi đứng ở hậu tố cuối chương)**: `T/N:`, `TN:`, `Lời dịch giả`, `Lời người dịch`, `Lời converter`, `Chú thích của tác giả`, `Chú thích của dịch giả`, `Chú thích:`, `Tiểu kịch trường`, `Kịch trường nhỏ`, `Phiên ngoại nhỏ` (theo sau bởi dấu phân cách `:`, `：`, `-`, `–`, `)`). Vì chú thích dịch giả kiểu `(T/N: Linh thạch là...)` hoặc tiểu kịch trường có thể xuất hiện giữa vùng đáy rồi tiếp tục cốt truyện, đoạn khớp Nhóm A2 ở chỉ số `i` **chỉ được tính là điểm cắt** khi thỏa **Ràng buộc hậu tố cuối chương** (`isValidTailSuffixFrom(i)`: mọi đoạn `(i + 1) until total` đều khớp A1 / A2 / B / C / D / `customMarkers`, hoặc chỉ còn tối đa 1 đoạn ngắn `<= 200` ký tự và `!isDialogueParagraph` chưa khớp).
     - **Nhóm B (Đường kẻ phân cách cuối chương — có điều kiện xác nhận hậu tố lời tác giả, không cắt nhầm dấu chuyển cảnh)**:
       - Nếu đoạn văn mở đầu bằng chuỗi `>= 3` ký tự phân cách kèm chữ trên cùng đoạn (ví dụ `"--- Lời tác giả: ..."` hoặc `"*** PS: ..."`), phần văn bản sau chuỗi phân cách được xét theo Nhóm A1/A2/C/D/`customMarkers`.
       - Nếu đoạn văn ở chỉ số `i` chỉ gồm các ký tự phân cách độc lập (`---`, `***`, `===`, `~~~`, `———`, `───`, `___`, `+++` hoặc chuỗi cùng một ký tự lặp `>= 3` khớp `^([*~^=+_%$#@&|/<>{\[\]\\])\1{2,}$` / `^[-–—―─]{3,}$`), nó **TUYỆT ĐỐI KHÔNG tự cắt độc lập** (vì `***` / `---` thường là dấu chuyển cảnh / scene break), mà chỉ được tính là điểm cắt khi thỏa một trong hai điều kiện thống nhất sau:
         1. Có ít nhất một đoạn `j in (i + 1) until total` với khoảng cách `j - i <= 2` là đoạn lời tác giả hợp lệ (khớp Nhóm A1, hoặc khớp A2 / C / D / `customMarkers` và thỏa `isValidTailSuffixFrom(j)`), đồng thời đoạn trung gian (nếu `j == i + 2`) không phải lời thoại (`!isDialogueParagraph`) và có độ dài `<= 200` ký tự; HOẶC
         2. Đường kẻ nằm ở cuối cùng của chương (`i == total - 1`) hoặc đứng ngay trước điểm cắt đã xác định (`i == cutIndex - 1`).
       - Khi bật `autoFormatEnabled = true` (`TextFormatHelper.SPECIAL_CHARS_NOISE_REGEX` xóa mất chuỗi ký tự lặp khớp `([*~^=+_%$#@&|/<>{\[\]\\])\1{2,}`), hàm `findRawSeparatorCutIndex` dùng đúng regex `^([*~^=+_%$#@&|/<>{\[\]\\])\1{2,}$` và neo theo **nội dung đã chuẩn hóa** (`normalizeForAnchor`) của đoạn văn ngay sau đường kẻ ở đáy `rawContent` để tìm đúng chỉ số đoạn tương ứng trong `splitParagraphs` (không đếm chỉ số đoạn thô).
     - **Nhóm C (Tổ hợp Cảm ơn + thuật ngữ xuất bản mạng đặc thù — áp dụng Ràng buộc hậu tố cuối chương)**: Có từ khóa cảm ơn (`cảm ơn`, `cám ơn`, `đa tạ`, `tạ ơn`, `thanks`, `thank`) kết hợp trong cùng đoạn (với ranh giới từ Unicode `(?<![\p{L}\p{N}])...(?![\p{L}\p{N}])`) với ít nhất một thuật ngữ xuất bản mạng / độc giả đặc thù (`đánh thưởng`, `khen thưởng`, `tặng thưởng`, `donate`, `nguyệt phiếu`, `phiếu đề cử`, `phiếu đánh giá`, `thúc canh`, `minh chủ`, `bầu phiếu`, `vạn thưởng`, `điểm tệ`, `thư hữu`, `sách hữu`, `độc giả`, `bạn đọc`, `theo dõi truyện`, `ủng hộ truyện`, `đặt mua chương`, `tự động đặt mua`, `full đặt mua`). Đã loại bỏ các từ cổ trang / đời thường đa nghĩa (`đạo hữu`, `lão bản`, `đại gia`, `ủng hộ` trần, `tặng quà` trần, `đặt mua` trần) và bắt buộc đoạn khớp Nhóm C ở chỉ số `i` phải thỏa **Ràng buộc hậu tố cuối chương (`isValidTailSuffixFrom(i)`)**.
     - **Nhóm D (Cụm từ xin phiếu / xin tương tác / báo canh có ngữ cảnh đăng chương — có lookbehind loại trừ từ ghép `yêu cầu`/`nhu cầu` và áp dụng Ràng buộc hậu tố cuối chương)**:
       - Khớp theo ranh giới từ Unicode `(?<![\p{L}\p{N}])...(?![\p{L}\p{N}])` các cụm đặc thù của tiểu thuyết mạng: `cầu nguyệt phiếu`, `cầu phiếu đề cử`, `cầu đề cử`, `cầu đặt mua`, `cầu tự động đặt mua`, `cầu full đặt mua`, `cầu đặt đọc`, `cầu sưu tầm`, `cầu phiếu`, `cầu khen thưởng`, `cầu đánh thưởng`, `cầu phiếu đánh giá`, `xin nguyệt phiếu`, `xin phiếu đề cử`, `xin đề cử`, `xin một vé`, `nhớ bấm theo dõi`, `nhớ đề cử`, `nhớ bình chọn`, `gia canh`, `nợ canh`, `bù canh`, `trả nợ chương`, `(?:hôm nay|ngày mai|mai)\s+cập nhật\s+(?:\d+\s+)?(?:chương|canh)`, `chúc mọi người đọc truyện vui vẻ`, `chúc các bạn đọc truyện vui vẻ`, `cảm ơn mọi người đã đọc`, `cám ơn mọi người đã đọc`, `cảm ơn các bạn đã theo dõi`, `cám ơn các bạn đã theo dõi`.
       - **Chặn triệt để từ ghép tiếng Việt đứng trước `cầu ...` (Fix R3-01)**: Loại bỏ các cụm quá chung chung (`cầu chia sẻ`, `cầu bình luận`, `cầu chương`, `cầu hoa tươi`) khỏi Nhóm D, đồng thời mọi mẫu bắt đầu bằng `cầu ` trong Nhóm D **bắt buộc có negative lookbehind loại trừ âm tiết đứng trước tạo từ ghép hoặc động từ sai khiến trong lời kể**: `(?<!(?:yêu|thỉnh|khẩn|nhu|mưu|truy|khấu|cưỡng|kêu|khất|mong|cần|địa|toàn|cơ|hoàn|kiến)\s)(?<![\p{L}\p{N}])cầu\s+(?:nguyệt phiếu|phiếu đề cử|đề cử|đặt mua|tự động đặt mua|full đặt mua|đặt đọc|sưu tầm|phiếu đánh giá|phiếu|khen thưởng|đánh thưởng)(?![\p{L}\p{N}])` (và kiểm tra tương đương trên token đứng liền trước từ `cầu`). Nhờ đó, kể cả ở **đoạn cuối cùng của chương (`i == total - 1`, nơi hậu tố rỗng)**, các câu kết chương như *"Lão giả yêu cầu chia sẻ một nửa số linh thạch."*, *"Khách hàng yêu cầu đặt mua thêm mười thanh kiếm."*, *"Triều đình có nhu cầu đặt mua toàn bộ số lương thảo này."* hay *"Hắn nhận được yêu cầu chương trình huấn luyện mới."* đều **tuyệt đối không khớp**.
       - Mẫu báo canh (`\bcanh\s*[1-5]\b` hoặc `đệ\s+(?:nhất|nhị|tam|tứ|ngũ)\s+canh`) **chỉ khớp khi đi kèm trong cùng đoạn và cách không quá 30 ký tự (`{0,30}?`)** với từ khóa ngữ cảnh đặc thù của việc đăng chương: `chương`, `cập nhật`, `lên sóng`, `nguyệt phiếu`, `phiếu đề cử`, `đề cử`, `đặt mua`, `sưu tầm`, `khen thưởng`, `đánh thưởng`, `thúc canh`, `bù canh`, `nợ canh`, `gia canh`, `độc giả`. Đã loại bỏ hoàn toàn 5 từ thông dụng (`tối nay`, `hôm nay`, `ngày mai`, `mọi người`, `các bạn`) khỏi tập ngữ cảnh của `canh N`.
       - Mọi đoạn khớp Nhóm D ở chỉ số `i` cũng bắt buộc phải thỏa **Ràng buộc hậu tố cuối chương (`isValidTailSuffixFrom(i)`)**.
     - **Chống dương tính giả toàn diện cho lời thoại (Comprehensive Dialogue Guard)**: Không cắt theo Nhóm C / Nhóm D nếu đoạn văn là lời thoại nhân vật mở đầu bằng gạch đầu dòng thoại (`-`, `–`, `—`, `―` theo `TextFormatHelper.kt:109-117`) hoặc mở đầu và kết thúc bằng dấu ngoặc thoại (`"..."`, `“...”`, `‘...’`, `「...」`, `『...』`, `«...»`), trừ khi nội dung bên trong mở đầu bằng tiền tố tường minh Nhóm A1 (như `"PS: ..."` / `"Lời tác giả: ..."`). Đồng thời xóa tạm mọi cụm nằm trong ngoặc thoại nội dòng (`"..."`, `“...”`, `「...」`, `『...』`, `«...»`) trước khi xét Nhóm C và Nhóm D.
2. **Hướng 2 — Cấu hình cắt đuôi chương TTS riêng cho từng truyện (`StoryTtsEndSkipConfig`)**:
   - Hỗ trợ cấu hình độc lập theo `storyId`:
     - `enabled: Boolean` (bật/tắt quy tắc cắt đuôi riêng cho truyện, mặc định `false`).
     - `skipLastParagraphs: Int` (bỏ qua cố định `0..5` đoạn cuối chương, mặc định `0`).
     - `customMarkers: ImmutableList<String>` (danh sách từ khóa cắt đuôi riêng của truyện đã được làm sạch qua `sanitizeCustomMarkers`: `.map { it.trim() }.filter { it.length >= 2 }.distinct()`; không bao giờ nhận chuỗi rỗng/khoảng trắng hoặc chuỗi 1 ký tự).
   - Đặt `StoryTtsEndSkipConfig` (không gắn `@Immutable` của Compose runtime vì tầng `util/` thuần Kotlin) và `TtsAuthorNoteSkipHelper` trong `app/src/main/java/com/personal/apptruyen/util/TtsAuthorNoteSkipHelper.kt` (`package com.personal.apptruyen.util`, theo đúng tiền lệ gom model + helper + `org.json` serialize/parse trong cùng 1 file `util/` của `TextReplacementHelper.kt:14-132`) để `data/local/SettingsDataStore.kt` gọi trực tiếp mà không tạo phụ thuộc ngược `data` → `tts`.
   - Lưu trữ `TTS_SKIP_AUTHOR_NOTE_ENABLED` (`Boolean`, mặc định `true`) và `STORY_TTS_END_SKIP_CONFIGS` (`String` JSON map theo `storyId`) trong `SettingsDataStore`:
     - Tự động dọn dẹp (prune) khi lưu/gộp JSON (`serializeAllStoryConfigs`, `updateStoryConfigInJson`, `mergeStoryConfigsJson`): chỉ lưu vào JSON những `storyId` có cấu hình khác mặc định (`config.enabled || config.skipLastParagraphs > 0 || config.customMarkers.isNotEmpty()`), và xóa ngay khỏi map JSON khi người dùng đưa cấu hình của truyện về mặc định (`R3-04`).
     - Tích hợp `SettingsKeys.restoreSettingFromBackup` bằng `TtsAuthorNoteSkipHelper.mergeStoryConfigsJson(existingJson, backupJson)` (gộp map JSON đã làm sạch, bản sao lưu ưu tiên khi trùng `storyId`) để tương thích 100% với Sao lưu / Khôi phục ZIP (`BackupRepository`) mà không cần thay đổi Room schema (`AppDatabase` giữ nguyên `version = 9`).
3. **Giao diện Nút Bật/Tắt, Cấu hình & Đồng bộ trạng thái TTS thực tế (100% tiếng Việt)**:
   - Bổ sung công tắc tổng **"Bỏ qua lời tác giả cuối chương"** trong mục **Giọng đọc (TTS)** tại `SettingsScreen.kt` + `SettingsViewModel.kt`.
   - Tách UI cấu hình trong màn hình đọc thành component riêng `ui/reader/TtsAuthorNoteSkipSection.kt` để giữ `ReaderSettingsPanel.kt` gọn nhẹ (~560 dòng, dưới ngưỡng tối đa 600 dòng).
   - Khi người dùng thay đổi cấu hình trong `ReaderScreen`, gọi `reprocessCurrentChapter()` để cập nhật ngay văn bản TTS **khi TTS đang ở trạng thái nghỉ (`!isPlaying && !isPaused`)** mà không cần tải lại mạng. Đồng bộ chặt chẽ số đoạn thực tế đã nạp vào `TtsService` qua `appliedTtsParagraphCount` và chống kích hoạt nhầm `autoNextChapter()` khi nạp lại qua cờ `isReloadingTtsForSeek` để thao tác nhấn giữ (`ttsSeekAndPlay`) vào đoạn bị cắt luôn phát chính xác đoạn được chọn.

#### Out of Scope (Những gì KHÔNG làm)
- **Không** triển khai Hướng 3 (so khớp chuỗi trùng lặp giữa nhiều chương liên tiếp / cross-chapter statistical boilerplate detection) theo đúng yêu cầu của User (*"Làm 1 + 2 thôi, thêm 3 thì hơi extreme quá"*).
- **Không** xóa hay ẩn đoạn văn trên giao diện đọc bằng mắt (`ReaderScreen`); mọi đoạn văn cuối chương vẫn hiển thị đầy đủ trên màn hình.
- **Không** thay đổi schema Room Database (`AppDatabase.kt` giữ nguyên `version = 9`) và không chỉnh sửa `app/build.gradle.kts` hay `app/proguard-rules.pro`.

---

### 2. Pre-Work Reading & Skills Loaded & Applied

#### Danh sách tài liệu và mã nguồn đã đọc (`[SRC]`)
- `AGENTS.md` (dòng 1–46), `.agents/rules/00-core.md` (dòng 1–85), `.agents/rules/01-coding.md` (dòng 1–118), `.agents/rules/02-quality.md` (dòng 1–75), `.agents/rules/03-ui.md` (dòng 1–47), `.agents/rules/05-plan-review.md` (dòng 1–90), `.agents/rules/06-docs.md` (dòng 1–50): Quy chuẩn Clean Architecture + MVVM/MVI, 100% UI tiếng Việt, ngưỡng kích thước file (`Screen`/`Composable` tối đa 600 dòng, `util`/`Repository` tối đa 450 dòng, hàm `< 50` dòng, quy tắc miễn trừ cho file legacy đã vượt ngưỡng ở `01-coding.md:113`).
- `docs/architecture.md` (dòng 1–297), `docs/progress.md` (dòng 1–246), `docs/lessons-learned.md` (dòng 1–300), `docs/plans/README.md` (dòng 1–119):
  - `[SRC]` `docs/lessons-learned.md:171-182`: Luồng auto-advance và chuyển chương thủ công dùng chung `loadChapter(autoPlay = true)` (`setContentForAutoAdvance` + `play()`).
  - `[SRC]` `docs/lessons-learned.md:192-212`: `ReaderViewModel` dùng `CompletableDeferred<Unit>` (`settingsLoadedDeferred`) để đồng bộ cài đặt từ DataStore trước khi `loadChapter` đầu tiên xử lý văn bản, và giữ `contentCache` thô để `reprocessCurrentChapter()` chạy trên `Dispatchers.Default`.
- `app/src/main/java/com/personal/apptruyen/tts/TtsTextPreprocessor.kt` (dòng 1–84), `TtsManager.kt` (dòng 1–336), `TtsService.kt` (dòng 1–735):
  - `[SRC]` `TtsManager.kt:79-84, 108-131`: `TtsManager` thu `svc.state` trên `serviceScope` (`Dispatchers.IO`); khi service kết nối, `pendingContent` / `pendingAutoAdvanceContent` được áp dụng trước `pendingSeekAndPlayIndex` và `pendingPlay`.
  - `[SRC]` `TtsManager.kt:303-334`: `splitIntoParagraphs(text, maxLength = 500)` tách theo `Regex("\n\\s*\n")` và chia câu `> 500` ký tự; hàm này có tính chất lũy đẳng (idempotent): `splitIntoParagraphs(splitIntoParagraphs(x).joinToString("\n\n")) == splitIntoParagraphs(x)`.
  - `[SRC]` `TtsService.kt:235-248, 294-334, 357-366, 467-496`: `setContent` gọi `stop()` trước (phát trạng thái `isPlaying = false, isPaused = false, currentParagraph = 0` với `totalParagraphs` cũ) rồi tách `text` qua `TtsManager.splitIntoParagraphs(text)`.
- `app/src/main/java/com/personal/apptruyen/util/TextFormatHelper.kt` (dòng 1–136) & `TextReplacementHelper.kt` (dòng 1–227):
  - `[SRC]` `TextFormatHelper.kt:16, 61, 109-127`: `SPECIAL_CHARS_NOISE_REGEX = Regex("([*~^=+_%$#@&|/<>{\\[\\]\\\\])\\1{2,}")` xóa chuỗi cùng 1 ký tự lặp `>= 3` lần khi `autoFormatEnabled = true` (giữ nguyên `---`, `–––`, `———`, `───`), đồng thời `formatParagraphs` nhận diện thoại gạch đầu dòng `-`, `–`, `—` và tách đoạn `> 5` câu thành nhiều đoạn.
  - `[SRC]` `TextReplacementHelper.kt:96-132`: Sử dụng `org.json.JSONArray` / `org.json.JSONObject` trong package `com.personal.apptruyen.util` (không phụ thuộc `androidx.compose.*`), an toàn với R8/ProGuard và được `SettingsDataStore` / `ReaderViewModel` dùng trực tiếp.
- `app/src/main/java/com/personal/apptruyen/data/local/SettingsDataStore.kt` (dòng 1–197) & `data/repository/BackupRepository.kt` (dòng 211–261, 557–566):
  - `[SRC]` `BackupRepository.kt:223-226`: `exportBackup` xuất toàn bộ `prefs.asMap()` ra `metadata.json`.
  - `[SRC]` `BackupRepository.kt:558-565` & `SettingsDataStore.kt:102-130`: `importBackup` khôi phục cài đặt qua `SettingsKeys.restoreSettingFromBackup(prefs, key, value)`.
- `app/src/main/java/com/personal/apptruyen/ui/reader/ReaderViewModel.kt` (dòng 1–1270), `ReaderScreen.kt` (dòng 1–794), `ReaderSettingsPanel.kt` (dòng 1–535):
  - `[SRC]` `ReaderViewModel.kt:195, 417-436, 495-566, 640-685`: `ttsSeekAndPlay`, `observeTtsForAutoAdvance`, `processRawChapterContent`, `reprocessCurrentChapter`, và `loadChapter` điều phối văn bản hiển thị và văn bản gửi sang `ttsManager`.
  - `[SRC]` `ReaderScreen.kt:183-188, 319, 674-723`: Highlight đoạn đang đọc dựa trên `index == ttsState.currentParagraph`, nhấn giữ gọi `onSeekAndPlay = { viewModel.ttsSeekAndPlay(it) }`.
- `app/src/main/java/com/personal/apptruyen/ui/settings/SettingsScreen.kt` (dòng 460–488) & `SettingsViewModel.kt` (dòng 84–178).
- `app/src/test/java/com/personal/apptruyen/tts/TtsTextPreprocessorTest.kt` (dòng 1–166), `ui/reader/ReaderViewModelTest.kt` (dòng 1–250), `ui/settings/SettingsViewModelTest.kt` (dòng 1–250).

#### Bảng Skills Loaded & Applied

| Skill đã đọc (`view_file`) | Mục áp dụng | Quyết định kỹ thuật chịu ảnh hưởng trực tiếp |
| :--- | :--- | :--- |
| `.agents/skills/apptruyen-investigate/SKILL.md` | Mode 1 (`/how`) & Mode 4 (`/blast-radius`) | Truy vết toàn bộ pipeline văn bản từ `rawContent` → `TextFormatHelper.formatChapter` → `TextReplacementHelper.applyAllReplacementItems` → `TtsManager.splitIntoParagraphs` → `TtsService.setContent`/`setContentForAutoAdvance` và `observeTtsForAutoAdvance`. Quyết định: (1) Đặt `TtsAuthorNoteSkipHelper` ở tầng `util/` (thuần Kotlin, không import `androidx.compose.*`) để không phát sinh phụ thuộc ngược `data/local` → `tts`; (2) Áp dụng ràng buộc hậu tố cuối chương (`isValidTailSuffixFrom`) cho cả Nhóm A2, Nhóm C và Nhóm D; (3) Theo dõi `appliedTtsParagraphCount` và cờ `isReloadingTtsForSeek` để tránh lệch trạng thái và tránh kích hoạt nhầm `autoNextChapter()` khi nạp lại ở chương 1 đoạn. |
| `.agents/skills/apptruyen-simplify/SKILL.md` | Nguyên tắc 1 & 2 (Giao thức tối giản, giới hạn dòng file `01-coding.md`) | Lưu cấu hình cắt đuôi riêng từng truyện (`STORY_TTS_END_SKIP_CONFIGS`) trong `SettingsDataStore` thay vì mở rộng bảng `stories` của Room DB; tách UI cấu hình thành `ui/reader/TtsAuthorNoteSkipSection.kt` để giữ `ReaderSettingsPanel.kt` dưới 600 dòng; gom logic lọc chương và JSON vào `TtsAuthorNoteSkipHelper` (~310–350 dòng, dưới trần 450 dòng của `util/`). |

---

### 3. Assumptions & Cross-Task Dependencies

#### Các giả định kỹ thuật đã kiểm chứng
1. **Bảo toàn 100% văn bản hiển thị trên `ReaderScreen`, đồng bộ chỉ số đoạn highlight TTS, đồng bộ `appliedTtsParagraphCount` và chống `autoNextChapter()` nhầm khi nạp lại (`[SRC]` `ReaderScreen.kt:183-188, 319, 678-680`, `ReaderViewModel.kt:195, 417-436, 559-561`, `TtsService.kt:298, 357-366, 467-468`)**:
   - Trên `ReaderScreen`, danh sách đoạn văn hiển thị là `state.paragraphs` (`0 .. N-1`). Vì `TtsAuthorNoteSkipHelper` chỉ cắt phần đuôi của danh sách đoạn văn (`ttsParagraphs = splitParagraphs.take(finalCutIndex)` với `1 <= finalCutIndex <= splitParagraphs.size`), mọi đoạn văn `0 .. finalCutIndex - 1` trong `TtsService` có **cùng chỉ số `index`** với `state.paragraphs` trên `ReaderScreen`.
   - Khi `finalCutIndex == splitParagraphs.size` (không có đoạn nào bị cắt), `ttsContent` sử dụng nguyên văn chuỗi `processed` (`if (skippedCount == 0) processed else ttsParagraphs.joinToString("\n\n")`), bảo toàn 100% hành vi và kết quả của mọi unit test hiện có (`ReaderViewModelTest.kt:213-215`).
   - Để tránh lệch trạng thái giữa UI và `TtsService` khi người dùng đổi cấu hình lúc TTS đang phát hoặc đang tạm dừng (`isPlaying || isPaused`, khi đó `reprocessCurrentChapter` không gọi `ttsManager.setContent`), `ReaderViewModel` duy trì biến `private var appliedTtsParagraphCount: Int = 0` và cờ `private var isReloadingTtsForSeek: Boolean = false`:
     - Khi `loadChapter` chạy: đặt `isReloadingTtsForSeek = false`, truyền `processedChapter.ttsContent` vào `ttsManager.setContent` / `setContentForAutoAdvance`, cập nhật `appliedTtsParagraphCount = processedChapter.ttsParagraphCount` và `state.ttsSkippedParagraphCount = processedChapter.ttsSkippedParagraphCount`.
     - Khi `reprocessCurrentChapter` chạy lúc `!isPlaying && !isPaused`: gọi `ttsManager.setContent(processedChapter.ttsContent, ...)`, cập nhật `appliedTtsParagraphCount = processedChapter.ttsParagraphCount` và `state.ttsSkippedParagraphCount = processedChapter.ttsSkippedParagraphCount`.
     - Khi `reprocessCurrentChapter` chạy lúc `isPlaying || isPaused`: không gọi `setContent` (tránh ngắt câu đang đọc), giữ nguyên `appliedTtsParagraphCount` hiện tại của `TtsService`, và tính `state.ttsSkippedParagraphCount = (processedChapter.paragraphs.size - appliedTtsParagraphCount).coerceAtLeast(0)` để badge trên UI phản ánh đúng số đoạn thực tế đang bị cắt trong `TtsService`.
     - Trong `ttsSeekAndPlay(index)`: tính `val serviceTotal = ttsManager.state.value.totalParagraphs`, `val effectiveLoadedCount = if (serviceTotal > 0) minOf(serviceTotal, appliedTtsParagraphCount) else appliedTtsParagraphCount`. Nếu `index >= effectiveLoadedCount` (người dùng nhấn giữ vào đoạn văn nằm ngoài danh sách đoạn đang nạp trong `TtsService`), đặt `isReloadingTtsForSeek = ttsManager.state.value.isPlaying`, cập nhật `appliedTtsParagraphCount = currentState.paragraphs.size` và `ttsSkippedParagraphCount = 0`, gọi `ttsManager.setContent(currentState.content, currentState.chapterTitle)` rồi gọi `ttsManager.seekAndPlay(index)`.
     - Trong `observeTtsForAutoAdvance()`: chỉ gọi `autoNextChapter()` khi `justStopped && atLastParagraph && !isReloadingTtsForSeek`; ngay sau đó nếu `justStopped || (ttsState.isPlaying && ttsState.totalParagraphs >= appliedTtsParagraphCount)` thì đặt lại `isReloadingTtsForSeek = false`. Nhờ vậy, kể cả với chương ngắn 2 đoạn bị cắt còn 1 đoạn (`appliedTtsParagraphCount == 1`), trạng thái `stop()` trung gian phát ra từ `TtsService.setContent` (`currentParagraph = 0, totalParagraphs = 1, isPlaying = false`) không bao giờ kích hoạt nhầm `autoNextChapter()`.
2. **Ràng buộc hậu tố cuối chương (`isValidTailSuffixFrom`), Điều kiện cắt thống nhất của Nhóm B (Đường kẻ phân cách) và Thuật toán Neo nội dung khi bật `autoFormatEnabled = true` (`[SRC]` `TextFormatHelper.kt:16, 61, 122-127`, `TtsManager.kt:316-331`)**:
   - **Ràng buộc hậu tố cuối chương (`isValidTailSuffixFrom(i)`) áp dụng thống nhất cho Nhóm A2, Nhóm C và Nhóm D**:
     - Một đoạn ở chỉ số `i` (`i in scanStartIndex until total`) khớp Nhóm A2, Nhóm C hoặc Nhóm D **chỉ được tính là điểm cắt hợp lệ** khi xét toàn bộ các đoạn phía sau nó `k in (i + 1) until total`:
       - Mọi đoạn `k` đều khớp dấu hiệu lời tác giả / chú thích / đường kẻ phân cách / cảm ơn / xin phiếu / `customMarkers` (tức `unmatchedCount == 0`), **HOẶC**
       - Chỉ có **tối đa 1 đoạn `k` chưa khớp (`unmatchedCount <= 1`)** và đoạn chưa khớp đó phải ngắn (`paragraphs[k].length <= 200` ký tự) đồng thời không phải lời thoại (`!isDialogueParagraph(paragraphs[k])`).
     - Nhờ ràng buộc hậu tố này, một đoạn lời kể ở giữa vùng đáy tình cờ chứa từ khóa cảm ơn/xin phiếu/chú thích (như đoạn 15/20 trong truyện hệ thống, đô thị hoặc văn ngu theo sau bởi 4 đoạn truyện thường `16..19`) sẽ có `unmatchedCount == 4 > 1` nên **không bao giờ bị cắt**. Ngược lại, chuỗi lời tác giả nhiều đoạn liên tiếp ở cuối chương (ví dụ đoạn 17 khớp C + đoạn 18 khớp D + đoạn 19 khớp A1, hoặc xen 1 câu ngắn báo lý do nghỉ) vẫn được cắt trọn vẹn từ đoạn 17.
   - **Định nghĩa thống nhất cho Nhóm B (Đường kẻ phân cách độc lập `---`, `***`, `===`...)**:
     - Đoạn chỉ gồm các ký tự phân cách độc lập ở chỉ số `i` (`i in scanStartIndex until total`) chỉ được coi là điểm cắt khi thỏa một trong hai điều kiện:
       1. Có ít nhất một đoạn `j in (i + 1) until total` với khoảng cách `j - i <= 2` là đoạn lời tác giả hợp lệ (khớp Nhóm A1, hoặc khớp Nhóm A2 / C / D / `customMarkers` và thỏa `isValidTailSuffixFrom(j)`), đồng thời nếu có đoạn trung gian `i + 1` (`j == i + 2`) thì đoạn `i + 1` phải không phải lời thoại (`!isDialogueParagraph`) và ngắn (`length <= 200` ký tự); HOẶC
       2. Đoạn `i` là đường kẻ nằm ở cuối cùng của chương (`i == total - 1`) hoặc đứng ngay trước điểm cắt đã xác định (`i == cutIndex - 1`).
   - **Thuật toán Neo nội dung (`findRawSeparatorCutIndex`) khi `autoFormatEnabled = true`**:
     1. Tách `rawContent` theo `Regex("\\r?\\n\\s*\\r?\\n")` (lọc `isNotBlank()`) thành `rawParagraphs`; tính `rawScanStart = computeTailScanStartIndex(rawParagraphs.size)`.
     2. Tìm đoạn `rawParagraphs[r]` (`r in rawScanStart until rawParagraphs.size - 1`) khớp chính xác regex `^([*~^=+_%$#@&|/<>{\[\]\\])\1{2,}$` (tập ký tự lặp bị `TextFormatHelper.SPECIAL_CHARS_NOISE_REGEX` xóa ở `TextFormatHelper.kt:16`).
     3. Kiểm tra đoạn ngay sau đường kẻ `rawPost = rawParagraphs[r + 1]` (sau khi áp dụng `textReplacementTransform` nếu có): đoạn này phải ngắn (`<= 200` ký tự, `!isDialogueParagraph`) và trong `rawParagraphs` ở phạm vi `(r + 1)..minOf(r + 2, rawParagraphs.lastIndex)` phải có ít nhất 1 đoạn lời tác giả hợp lệ thỏa ràng buộc hậu tố đến cuối `rawParagraphs`.
     4. Tạo khóa neo chuẩn hóa `anchorKey = normalizeForAnchor(transformedPost)` (chuẩn hóa NFC, `lowercase(Locale.ROOT)`, trích xuất các token chữ/số `[\p{L}\p{N}]+` nối bằng 1 khoảng trắng, lấy tối đa 40 ký tự đầu; yêu cầu `anchorKey.length >= 6`).
     5. Tìm chỉ số `idx` đầu tiên trong vùng đáy `scanStartIndex until paragraphs.size` của `splitParagraphs` sao cho `normalizeForAnchor(paragraphs[idx]).startsWith(anchorKey.take(30))` và xác nhận trong `idx..minOf(idx + 1, paragraphs.lastIndex)` có đoạn lời tác giả hợp lệ thỏa `isValidTailSuffixFrom`. Nếu tìm thấy, trả về `idx`; nếu không tìm thấy, trả về `null` (bỏ qua nhánh này, không cắt).
3. **Quy tắc kết hợp Hướng 1 và Hướng 2 không gây cắt kép (No Double-Cut) & Làm sạch `customMarkers`**:
   - Mọi `customMarkers` đều được làm sạch qua `sanitizeCustomMarkers`: `.map { it.trim() }.filter { it.length >= 2 }.distinct()`. Chuỗi rỗng `""`, chuỗi toàn khoảng trắng `"   "`, hoặc chuỗi 1 ký tự bị loại bỏ hoàn toàn ở cả tầng parse JSON, tầng khớp marker và tầng UI.
   - Vị trí cắt cuối cùng: `finalCutIndex = minOf(cutByMarkers, cutByFixedCount).coerceAtLeast(1)`.

#### Phân tích phạm vi ảnh hưởng (`/blast-radius`)

| Nơi gọi (Caller) | `file:line` | Cách sử dụng hiện tại | Tương thích? (`Yes` / `No` + Lý do) |
| :--- | :--- | :--- | :--- |
| `SettingsDataStore` & `BackupRepository` | `SettingsDataStore.kt:52-131`, `BackupRepository.kt:223-226, 558-565` | Lưu trữ Preferences và sao lưu / khôi phục từ ZIP | `Yes` — `TtsAuthorNoteSkipHelper` đặt trong `com.personal.apptruyen.util` (cùng package với `SourceIds`, `TextReplacementHelper`). `restoreSettingFromBackup` gọi `TtsAuthorNoteSkipHelper.mergeStoryConfigsJson(prefs[STORY_TTS_END_SKIP_CONFIGS], rawValue)` (gộp map JSON đã làm sạch, bản sao lưu ưu tiên). |
| `SettingsViewModel` & `SettingsScreen` | `SettingsViewModel.kt:84-178`, `SettingsScreen.kt:460-487` | Quản lý và hiển thị cài đặt `Giọng đọc (TTS)` | `Yes` — Bổ sung `ttsSkipAuthorNoteEnabled: Boolean = true` (có giá trị mặc định) vào `SettingsState` và `setTtsSkipAuthorNoteEnabled(Boolean)`. |
| `ReaderViewModel` | `ReaderViewModel.kt:46-148, 195-233, 339-436, 495-566, 640-685` | Xử lý nội dung chương (`processRawChapterContent`, `reprocessCurrentChapter`, `loadChapter`), `ttsSeekAndPlay` và `observeTtsForAutoAdvance` | `Yes` — Khi không có đoạn nào bị cắt (`skippedCount == 0`), truyền nguyên văn `processed` vào `ttsManager.setContent` / `setContentForAutoAdvance`. Ủy quyền logic sang `TtsAuthorNoteSkipHelper`, chỉ thêm ~70–80 dòng vào `ReaderViewModel.kt` (file legacy hiện hữu được miễn trừ tách theo `01-coding.md:113`). |
| `ReaderScreen` & `ReaderSettingsPanel` | `ReaderScreen.kt:403-452`, `ReaderSettingsPanel.kt:24-57, 415-533` | Hiển thị bảng cài đặt đọc trong `ReaderScreen` | `Yes` — Các tham số mới trên `ReaderSettingsPanel` có giá trị mặc định; phần UI tách sang `TtsAuthorNoteSkipSection.kt`, giữ `ReaderSettingsPanel.kt` ~560 dòng (< 600 dòng). |
| `TtsManager` & `TtsService` | `TtsManager.kt:152-175`, `TtsService.kt:294-334` | Nhận chuỗi văn bản chương và tách đoạn phát TTS | `Yes` — Không cần thay đổi chữ ký hay logic nội bộ của `TtsManager` / `TtsService`. |

#### Kịch bản đối kháng 4 trục (Adversarial Timelines — `evidence-bar.md` §4.5.2)

```text
Cơ chế 1 (Đồng thời / Concurrency): Người dùng bật/tắt công tắc hoặc bấm chọn skipLastParagraphs liên tiếp khi đang reprocessCurrentChapter
T1: Coroutine A chạy reprocessCurrentChapter() trên workDispatcher và ghi DataStore | T2: Người dùng bấm tiếp chip skipLastParagraphs = 3 và thêm customMarker | T3: ReaderViewModel gọi reprocessJob?.cancel() hủy Coroutine A trước khi chạy Coroutine B; mọi thao tác ghi STORY_TTS_END_SKIP_CONFIGS chạy tuần tự trong dataStore.edit { prefs -> ... } đọc trực tiếp prefs hiện hành
Kết cục: Không có race condition hay ghi đè mất marker; state và TTS nhận đúng kết quả của thao tác cuối cùng → AN TOÀN
```

```text
Cơ chế 2 (Khoảng trống Check→Use / TOCTOU & Chương 2 đoạn): Đổi cấu hình khi TTS đang phát rồi người dùng nhấn giữ (long-press) đoạn lời tác giả đã bị cắt (kể cả khi appliedTtsParagraphCount == 1)
T1: Chương có 2 đoạn (0, 1), đoạn 1 bị cắt khỏi TTS (TtsService giữ 1 đoạn 0, appliedTtsParagraphCount = 1, đang phát isPlaying = true) | T2: Người dùng tắt công tắc tổng khi đang phát -> reprocessCurrentChapter() thấy isPlaying == true nên không gọi setContent, giữ nguyên appliedTtsParagraphCount = 1 và ttsSkippedParagraphCount = 1 | T3: Người dùng nhấn giữ đoạn 1 trên ReaderScreen -> ttsSeekAndPlay(1) thấy 1 >= effectiveLoadedCount (1), đặt isReloadingTtsForSeek = true, cập nhật appliedTtsParagraphCount = 2 & ttsSkippedParagraphCount = 0, gọi ttsManager.setContent(state.content, state.chapterTitle) rồi gọi ttsManager.seekAndPlay(1); observeTtsForAutoAdvance() thấy isReloadingTtsForSeek == true nên bỏ qua trạng thái stop() trung gian và xóa cờ
Kết cục: Không nhảy nhầm sang chương sau; TtsService nhận đủ 2 đoạn (0..1) và phát ngay đoạn 1 → AN TOÀN
```

```text
Cơ chế 3 (Dữ liệu biên & Chống dương tính giả lời kể / Boundary, Scene Break & Narrative Guard): Dấu chuyển cảnh "***", câu kể chứa "canh 3 tối nay" / "yêu cầu đặt mua" / "cầu nguyệt phiếu" ở đoạn cuối hoặc giữa vùng đáy
T1: Chương 20 đoạn có đoạn 19 (cuối chương) là "Lão giả yêu cầu chia sẻ một nửa số linh thạch." hoặc "Khách hàng yêu cầu đặt mua thêm mười thanh kiếm.", hoặc đoạn 15 chứa "cầu nguyệt phiếu" rồi 4 đoạn truyện thường (16..19) | T2: TtsAuthorNoteSkipHelper kiểm tra negative lookbehind trước "cầu" (loại trừ "yêu cầu"/"thỉnh cầu"/"khẩn cầu"/"nhu cầu"...), kiểm tra ngữ cảnh đăng chương của "canh 3" và kiểm tra ràng buộc hậu tố isValidTailSuffixFrom(15) | T3: Không khớp Nhóm D ở đoạn 19 và không thỏa hậu tố ở đoạn 15
Kết cục: Giữ trọn vẹn 20/20 đoạn của chương, không bị cắt nhầm câu kết chương hay cảnh kết → AN TOÀN
```

```text
Cơ chế 4 (Vòng đời Android / Background Auto-Advance): TTS tự động chuyển chương khi màn hình tắt (Background Service)
T1: TtsService đọc xong đoạn cuối cùng trước lời tác giả (finalCutIndex - 1) khi màn hình đang tắt | T2: TtsService phát trạng thái kết thúc chương (stateMachine.startAutoAdvanceBuffering giữ WakeLock + AudioFocus 10s), ReaderViewModel.observeTtsForAutoAdvance() gọi autoNextChapter() -> loadChapter(autoPlay = true) | T3: loadChapter xử lý chương kế tiếp trên workDispatcher, cắt lời tác giả cuối chương mới thành ttsContent, gọi ttsManager.setContentForAutoAdvance(ttsContent, title), cập nhật appliedTtsParagraphCount và gọi ttsManager.play()
Kết cục: TTS bỏ qua lời tác giả ở cả chương cũ lẫn chương mới, chuyển chương liền mạch trong nền → AN TOÀN
```

#### Danh sách `[NEEDS_PRODUCT_DECISION]`
Không có điểm mờ sản phẩm nào cần chặn hỏi thêm.

---

### 4. Verified Versions Table

Task này không thêm mới và không nâng cấp bất kỳ dependency nào trong `app/build.gradle.kts`. Các thư viện/API liên quan đã được tra cứu và xác minh trực tuyến:

| Thư viện / API | Version hiện tại (`app/build.gradle.kts`) | Version đề xuất | Latest đã xác minh (2026) | Nguồn URL | Tương thích? |
| :--- | :--- | :--- | :--- | :--- | :--- |
| Kotlin Standard Library (`Regex`, `CharSequence`) | `2.4.21` | `2.4.21` (Giữ nguyên) | `2.4.21` | `https://kotlinlang.org/api/core/kotlin-stdlib/kotlin.text/-regex/` | Có (`minSdk 26`) |
| Java ICU / Text (`java.text.Normalizer.Form.NFC`) | Android SDK 36 (`minSdk 26`) | Giữ nguyên | API 1+ (`minSdk 26`) | `https://developer.android.com/reference/java/text/Normalizer` | Có (Chuẩn hóa Unicode NFC có sẵn từ API 9) |
| Jetpack Compose BOM (`material3`, `FilterChip`, `Switch`, `AlertDialog`) | `2026.05.01` | `2026.05.01` (Giữ nguyên) | `2026.09.00` | `https://developer.android.com/jetpack/compose/bom/bom-mapping` | Có (Giữ nguyên theo Minimal Diffs) |
| AndroidX DataStore Preferences | `1.2.1` | `1.2.1` (Giữ nguyên) | `1.3.0` | `https://developer.android.com/jetpack/androidx/releases/datastore` | Có (Giữ nguyên theo Minimal Diffs) |
| `kotlinx-collections-immutable` (`ImmutableList`) | `0.3.8` | `0.3.8` (Giữ nguyên) | `0.3.8` | `https://github.com/Kotlin/kotlinx.collections.immutable` | Có |
| AndroidX Media3 Session (`MediaSessionService`) | `1.11.1` | `1.11.1` (Giữ nguyên) | `1.11.1` | `https://developer.android.com/jetpack/androidx/releases/media3` | Có |

---

### 5. Files Cần Chỉnh Sửa / Tạo Mới & Caller-First Design Sketch

#### Bảng phân loại files & Kiểm soát kích thước file (`01-coding.md`)

| Nhãn | File | Tầng | Ghi chú (file nhạy cảm & kiểm soát số dòng) |
| :--- | :--- | :--- | :--- |
| `[NEW]` | `app/src/main/java/com/personal/apptruyen/util/TtsAuthorNoteSkipHelper.kt` | `util` | ~310–350 dòng (dưới trần tối đa `450` dòng của `util/` theo `01-coding.md:107`; thuần Kotlin, không phụ thuộc `androidx.compose.*`; gom model + helper + `org.json` serialize/parse theo đúng tiền lệ `TextReplacementHelper.kt:14-132`). Đặt ở `util/` để `data/local` và `ui/` dùng chung không vi phạm kiến trúc. |
| `[MODIFY]` | `app/src/main/java/com/personal/apptruyen/data/local/SettingsDataStore.kt` | `data/local` | ~210 dòng (trong ngưỡng `< 450` dòng). Thêm `TTS_SKIP_AUTHOR_NOTE_ENABLED` và `STORY_TTS_END_SKIP_CONFIGS`, khôi phục qua `TtsAuthorNoteSkipHelper.mergeStoryConfigsJson`. |
| `[MODIFY]` | `app/src/main/java/com/personal/apptruyen/ui/settings/SettingsViewModel.kt` | `ui/settings` | ~190 dòng (trong ngưỡng `150–300` dòng). Thêm `ttsSkipAuthorNoteEnabled: Boolean = true` vào `SettingsState` và `setTtsSkipAuthorNoteEnabled(enabled: Boolean)`. |
| `[MODIFY]` | `app/src/main/java/com/personal/apptruyen/ui/settings/SettingsScreen.kt` | `ui/settings` | Thêm `HorizontalDivider` + `Row` + `Column(Modifier.weight(1f))` + `Switch` inline (~22 dòng, theo đúng mẫu hiện có tại `SettingsScreen.kt:224-244, 252-272`) cho `"Bỏ qua lời tác giả cuối chương"` trong mục `"Giọng đọc (TTS)"`. |
| `[NEW]` | `app/src/main/java/com/personal/apptruyen/ui/reader/TtsAuthorNoteSkipSection.kt` | `ui/reader` | ~240 dòng (trong ngưỡng `200–400` dòng). Component UI độc lập cho công tắc tổng, badge số đoạn đã cắt và khối cấu hình cắt đuôi riêng từng truyện. |
| `[MODIFY]` | `app/src/main/java/com/personal/apptruyen/ui/reader/ReaderSettingsPanel.kt` | `ui/reader` | Hiện 535 dòng → sau khi nhúng `TtsAuthorNoteSkipSection` ~560 dòng (dưới ngưỡng tối đa `600` dòng). |
| `[MODIFY]` | `app/src/main/java/com/personal/apptruyen/ui/reader/ReaderViewModel.kt` | `ui/reader` | File legacy hiện hữu (1270 dòng, thuộc diện miễn trừ không tự ý tách ngoài phạm vi plan theo `.agents/rules/01-coding.md:113`): thêm ~70–85 dòng (5 `ReaderIntent`, 3 trường state, `ProcessedChapterData`, `appliedTtsParagraphCount`, `isReloadingTtsForSeek`, nhánh nạp lại trong `ttsSeekAndPlay`, và hàm helper `updateStoryTtsSkipConfig`), ủy quyền toàn bộ thuật toán lọc và JSON sang `TtsAuthorNoteSkipHelper`. |
| `[MODIFY]` | `app/src/main/java/com/personal/apptruyen/ui/reader/ReaderScreen.kt` | `ui/reader` | File legacy hiện hữu (794 dòng, miễn trừ theo `01-coding.md:113`): chỉ truyền thêm các tham số nối dây vào `ReaderSettingsPanel` (+10 dòng), không thêm logic hay Composable mới vào `ReaderScreen.kt`. |
| `[NEW]` | `app/src/test/java/com/personal/apptruyen/util/TtsAuthorNoteSkipHelperTest.kt` | `test` | **File nhạy cảm (`app/src/test/**`)**: Code Freeze Guard luôn hỏi User theo chính sách Test Integrity. Unit test toàn diện cho Hướng 1 & Hướng 2 (TC-01..TC-15). |
| `[MODIFY]` | `app/src/test/java/com/personal/apptruyen/ui/reader/ReaderViewModelTest.kt` | `test` | **File nhạy cảm (`app/src/test/**`)**: Code Freeze Guard luôn hỏi User. Bổ sung unit test cho `ReaderViewModel` (TC-16..TC-19). |
| `[MODIFY]` | `app/src/test/java/com/personal/apptruyen/ui/settings/SettingsViewModelTest.kt` | `test` | **File nhạy cảm (`app/src/test/**`)**: Code Freeze Guard luôn hỏi User. Bổ sung unit test cho `SettingsViewModel` & `SettingsDataStore` (TC-20). |
| `[MODIFY]` | `docs/architecture.md`, `docs/progress.md`, `docs/changelog.md`, `docs/plans/README.md` | `docs` | Cập nhật tài liệu dự án theo ma trận `.agents/rules/06-docs.md`. |

#### Caller-First Design Sketch

```kotlin
// ── 1. Model & Helper (com.personal.apptruyen.util.TtsAuthorNoteSkipHelper) ──
data class StoryTtsEndSkipConfig(
    val enabled: Boolean = false,
    val skipLastParagraphs: Int = 0,
    val customMarkers: ImmutableList<String> = persistentListOf(),
) {
    val hasActiveRule: Boolean
        get() = enabled && (skipLastParagraphs > 0 || customMarkers.isNotEmpty())
}

data class TtsFilteredChapterResult(
    val ttsContent: String,
    val ttsParagraphs: List<String>,
    val skippedParagraphCount: Int,
)

object TtsAuthorNoteSkipHelper {
    const val MIN_TAIL_PARAGRAPHS = 3
    const val MAX_TAIL_PARAGRAPHS = 12
    const val MAX_SKIP_LAST_PARAGRAPHS = 5
    const val MIN_CUSTOM_MARKER_LENGTH = 2

    fun computeTailScanStartIndex(totalParagraphs: Int): Int
    fun sanitizeCustomMarkers(markers: Iterable<String>): ImmutableList<String>
    fun normalizeForAnchor(text: String): String
    fun isDialogueParagraph(paragraph: String): Boolean
    fun isExplicitAuthorPrefixParagraph(paragraph: String): Boolean
    fun isAuthorNoteParagraph(paragraph: String): Boolean
    fun isTranslatorOrFootnoteParagraph(paragraph: String): Boolean
    fun isStandaloneSeparatorLine(paragraph: String): Boolean
    fun matchesCustomMarkers(paragraph: String, customMarkers: List<String>): Boolean

    /**
     * Lọc danh sách đoạn văn đã tách để gửi sang TTS.
     * - Nhóm A1 (tiền tố lời tác giả có dấu phân cách/ngoặc mở đầu và không mở đầu bằng ngoặc thoại sau dấu ':') cắt ngay từ đoạn khớp.
     * - Nhóm A2 (chú thích dịch giả/converter + tiểu kịch trường/phiên ngoại nhỏ), Nhóm C và Nhóm D
     *   chỉ cắt khi thỏa ràng buộc hậu tố cuối chương (isValidTailSuffixFrom).
     * - Nhóm D dùng negative lookbehind loại trừ từ ghép ("yêu cầu", "thỉnh cầu", "khẩn cầu", "nhu cầu"...) đứng trước "cầu ...".
     * - Đường kẻ phân cách (Nhóm B) chỉ cắt khi có đoạn lời tác giả hợp lệ theo sau trong khoảng cách <= 2 đoạn,
     *   hoặc đường kẻ nằm ở cuối chương (i == total - 1) hay ngay trước điểm cắt đã xác định (i == cutIndex - 1).
     * - Khi autoFormatEnabled = true, neo theo nội dung chuẩn hóa (normalizeForAnchor) của đoạn sau đường kẻ
     *   khớp ^([*~^=+_%$#@&|/<>{\[\]\\])\1{2,}$ trong rawContent.
     * - Luôn giữ lại ít nhất đoạn đầu tiên (index == 0) nếu đầu vào không rỗng.
     */
    fun filterTtsParagraphs(
        paragraphs: List<String>,
        globalSkipEnabled: Boolean = true,
        storyConfig: StoryTtsEndSkipConfig? = null,
        rawContent: String = "",
        autoFormatEnabled: Boolean = false,
        textReplacementTransform: ((String) -> String)? = null,
    ): List<String>

    /**
     * Trả về TtsFilteredChapterResult. Nếu skippedParagraphCount == 0, giữ nguyên processedContent gốc.
     */
    fun filterChapterForTts(
        processedContent: String,
        splitParagraphs: List<String>,
        globalSkipEnabled: Boolean,
        storyConfig: StoryTtsEndSkipConfig?,
        rawContent: String = "",
        autoFormatEnabled: Boolean = false,
        textReplacementTransform: ((String) -> String)? = null,
    ): TtsFilteredChapterResult

    // JSON Persistence Helpers (org.json.JSONObject / JSONArray — tự loại bỏ entry về mặc định khỏi map JSON)
    fun parseAllStoryConfigs(json: String?): Map<String, StoryTtsEndSkipConfig>
    fun serializeAllStoryConfigs(configs: Map<String, StoryTtsEndSkipConfig>): String
    fun getStoryConfig(json: String?, storyId: String): StoryTtsEndSkipConfig
    fun updateStoryConfigInJson(
        existingJson: String?,
        storyId: String,
        transform: (StoryTtsEndSkipConfig) -> StoryTtsEndSkipConfig,
    ): Pair<String, StoryTtsEndSkipConfig>
    fun mergeStoryConfigsJson(existingJson: String?, backupJson: String?): String
}

// ── 2. DataStore Keys (com.personal.apptruyen.data.local.SettingsKeys) ──
val TTS_SKIP_AUTHOR_NOTE_ENABLED = booleanPreferencesKey("tts_skip_author_note_enabled")
val STORY_TTS_END_SKIP_CONFIGS = stringPreferencesKey("story_tts_end_skip_configs")

// ── 3. Reader MVI Intents, Internal Data & State (com.personal.apptruyen.ui.reader.ReaderViewModel) ──
sealed interface ReaderIntent {
    // ... existing intents ...
    object ToggleTtsSkipAuthorNote : ReaderIntent
    object ToggleStoryTtsEndSkip : ReaderIntent
    data class SetStoryTtsSkipLastParagraphs(val count: Int) : ReaderIntent
    data class AddStoryTtsCustomMarker(val marker: String) : ReaderIntent
    data class RemoveStoryTtsCustomMarker(val marker: String) : ReaderIntent
}

// Trong ReaderViewModel:
private data class ProcessedChapterData(
    val content: String,
    val paragraphs: ImmutableList<String>,
    val ttsContent: String,
    val ttsParagraphCount: Int,
    val ttsSkippedParagraphCount: Int,
)
private var appliedTtsParagraphCount: Int = 0
private var isReloadingTtsForSeek: Boolean = false
// Trong ReaderViewModel.ReaderState:
val ttsSkipAuthorNoteEnabled: Boolean = true,
val storyTtsEndSkipConfig: StoryTtsEndSkipConfig = StoryTtsEndSkipConfig(),
val ttsSkippedParagraphCount: Int = 0,
```

---

### 6. Các Bước Thực Hiện

- [ ] **Bước 1 — Xây dựng `TtsAuthorNoteSkipHelper` và `StoryTtsEndSkipConfig` (`util/TtsAuthorNoteSkipHelper.kt`)**:
  - Định nghĩa `StoryTtsEndSkipConfig` (thuần Kotlin, không dùng `@Immutable` của Compose) và `TtsFilteredChapterResult` trong `com.personal.apptruyen.util`.
  - Cài đặt `sanitizeCustomMarkers` (`.map { it.trim() }.filter { it.length >= 2 }.distinct()`), chuẩn hóa Unicode `Normalizer.Form.NFC` + `lowercase(Locale.ROOT)`, và ranh giới từ Unicode `(?<![\p{L}\p{N}])...(?![\p{L}\p{N}])`.
  - Cài đặt bộ nhận diện 4 nhóm và ràng buộc hậu tố cuối chương (`isValidTailSuffixFrom`):
    - **Nhóm A1**: tiền tố lời tác giả kết chương tường minh (`PS:`, `P/S:`, `P.S`, `Ps1`, `Ps2`, `Lời tác giả`, `Tác giả nói`, `Tác giả có lời`, `Tác giả nhắn`, `Lời của tác giả`, `Ngoài lề:`, `Tâm sự tác giả`, `Tâm sự của tác giả`), bắt buộc theo sau bởi dấu phân cách (`:`, `：`, `-`, `–`, `—`, `.`, `!`, `~`, `)`, `]`, `】`, `」`, `』`) hoặc nằm trong ngoặc mở đầu đoạn, đồng thời phần văn bản ngay sau dấu phân cách không mở đầu bằng dấu ngoặc thoại (`"`, `“`, `‘`, `「`, `『`, `«`).
    - **Nhóm A2**: tiền tố chú thích dịch giả / converter và tiểu kịch trường (`T/N:`, `TN:`, `Lời dịch giả`, `Lời người dịch`, `Lời converter`, `Chú thích của tác giả`, `Chú thích của dịch giả`, `Chú thích:`, `Tiểu kịch trường`, `Kịch trường nhỏ`, `Phiên ngoại nhỏ`) — chỉ kích hoạt cắt khi thỏa `isValidTailSuffixFrom(i)`.
    - **Nhóm B**: đường kẻ phân cách độc lập ở chỉ số `i` chỉ kích hoạt cắt khi: (1) có đoạn lời tác giả hợp lệ (khớp A1 hoặc khớp A2/C/D/`customMarkers` thỏa `isValidTailSuffixFrom`) theo sau trong khoảng cách `j - i <= 2` (đoạn trung gian nếu có phải `<= 200` ký tự và `!isDialogueParagraph`), hoặc (2) đường kẻ nằm ở cuối chương (`i == total - 1`) hay đứng ngay trước điểm cắt đã xác định (`i == cutIndex - 1`). Khi `autoFormatEnabled = true`, dùng thuật toán neo nội dung `findRawSeparatorCutIndex` với regex `^([*~^=+_%$#@&|/<>{\[\]\\])\1{2,}$` khớp chính xác `TextFormatHelper.SPECIAL_CHARS_NOISE_REGEX`.
    - **Nhóm C & Nhóm D**: loại bỏ các từ đa nghĩa (`đạo hữu`, `lão bản`, `đại gia`, `ủng hộ` trần, `tặng quà` trần, `đặt mua` trần khỏi Nhóm C; loại bỏ `thêm canh` trần, `hôm nay cập nhật` trần, `mai cập nhật` trần, `cầu chia sẻ`, `cầu bình luận`, `cầu chương`, `cầu hoa tươi` khỏi Nhóm D); gắn negative lookbehind `(?<!(?:yêu|thỉnh|khẩn|nhu|mưu|truy|khấu|cưỡng|kêu|khất|mong|cần|địa|toàn|cơ|hoàn|kiến)\s)` trước mọi mẫu `cầu ...` trong Nhóm D; chỉ khớp `canh 1..5` / `đệ nhất..ngũ canh` khi đi kèm trong cùng đoạn và cách không quá 30 ký tự (`{0,30}?`) với từ khóa ngữ cảnh đặc thù của việc đăng chương (`chương`, `cập nhật`, `lên sóng`, `nguyệt phiếu`, `phiếu đề cử`, `đề cử`, `đặt mua`, `sưu tầm`, `khen thưởng`, `đánh thưởng`, `thúc canh`, `bù canh`, `nợ canh`, `gia canh`, `độc giả`); mở rộng `isDialogueParagraph` và `stripInlineQuotedSpeech`; đồng thời áp dụng `isValidTailSuffixFrom(i)` cho cả Nhóm C và Nhóm D.
  - Cài đặt `filterChapterForTts` (khi `skippedParagraphCount == 0` trả về đúng tham chiếu `processedContent` gốc) và các hàm JSON (`parseAllStoryConfigs`, `serializeAllStoryConfigs`, `getStoryConfig`, `updateStoryConfigInJson`, `mergeStoryConfigsJson` — tự loại bỏ entry về mặc định `enabled == false && skipLastParagraphs == 0 && customMarkers.isEmpty()` khỏi map JSON).
- [ ] **Bước 2 — Mở rộng `SettingsDataStore` (`data/local/SettingsDataStore.kt`)**:
  - Thêm `TTS_SKIP_AUTHOR_NOTE_ENABLED` và `STORY_TTS_END_SKIP_CONFIGS` vào `SettingsKeys`.
  - Trong `SettingsKeys.restoreSettingFromBackup`: khôi phục `TTS_SKIP_AUTHOR_NOTE_ENABLED` theo kiểu boolean và khôi phục `STORY_TTS_END_SKIP_CONFIGS` bằng `TtsAuthorNoteSkipHelper.mergeStoryConfigsJson(prefs[STORY_TTS_END_SKIP_CONFIGS], rawValue)`.
- [ ] **Bước 3 — Cập nhật `SettingsViewModel` và `SettingsScreen` (`ui/settings/`)**:
  - Thêm `ttsSkipAuthorNoteEnabled: Boolean = true` vào `SettingsViewModel.SettingsState`, đọc từ `SettingsKeys.TTS_SKIP_AUTHOR_NOTE_ENABLED` (mặc định `true`), và thêm `setTtsSkipAuthorNoteEnabled(enabled: Boolean)`.
  - Trong `SettingsScreen.kt` (mục `"Giọng đọc (TTS)"`, ngay dưới `SettingsSliderItem` cao độ giọng ở dòng 485), thêm `HorizontalDivider` và khối `Row` + `Column(modifier = Modifier.weight(1f))` + `Switch` inline (theo đúng mẫu `SettingsScreen.kt:224-244`) cho `"Bỏ qua lời tác giả cuối chương"`.
- [ ] **Bước 4 — Tích hợp pipeline lọc TTS, `ProcessedChapterData`, `appliedTtsParagraphCount` và `isReloadingTtsForSeek` vào `ReaderViewModel` (`ui/reader/ReaderViewModel.kt`)**:
  - Thêm 5 `ReaderIntent` (`ToggleTtsSkipAuthorNote`, `ToggleStoryTtsEndSkip`, `SetStoryTtsSkipLastParagraphs`, `AddStoryTtsCustomMarker`, `RemoveStoryTtsCustomMarker`), `private data class ProcessedChapterData`, biến `private var appliedTtsParagraphCount: Int = 0`, biến `private var isReloadingTtsForSeek: Boolean = false`, và 3 trường state (`ttsSkipAuthorNoteEnabled`, `storyTtsEndSkipConfig`, `ttsSkippedParagraphCount`).
  - Nạp `ttsSkipAuthorNoteEnabled` và `storyTtsEndSkipConfig` trong `loadDefaultSettings()` trước khi hoàn tất `settingsLoadedDeferred`.
  - Nâng cấp `processRawChapterContent` nhận thêm `globalSkipEnabled: Boolean = _state.value.ttsSkipAuthorNoteEnabled` và `storyConfig: StoryTtsEndSkipConfig = _state.value.storyTtsEndSkipConfig`, truyền `textReplacementTransform = { raw -> TextReplacementHelper.applyAllReplacementItems(raw, textReplace, globalCustom, storyReplace, storyCustom) }` vào `TtsAuthorNoteSkipHelper.filterChapterForTts(...)` trên `workDispatcher`, và trả về `ProcessedChapterData`.
  - Trong `loadChapter`: đặt `isReloadingTtsForSeek = false`, truyền `processedChapter.ttsContent` vào `ttsManager.setContent` / `setContentForAutoAdvance`, gán `appliedTtsParagraphCount = processedChapter.ttsParagraphCount` và `ttsSkippedParagraphCount = processedChapter.ttsSkippedParagraphCount`.
  - Trong `reprocessCurrentChapter`: nếu `!ttsState.isPlaying && !ttsState.isPaused`, gọi `ttsManager.setContent(processedChapter.ttsContent, ...)` và cập nhật `appliedTtsParagraphCount = processedChapter.ttsParagraphCount`, `ttsSkippedParagraphCount = processedChapter.ttsSkippedParagraphCount`; nếu đang phát/tạm dừng thì giữ nguyên `appliedTtsParagraphCount` và tính `ttsSkippedParagraphCount = (processedChapter.paragraphs.size - appliedTtsParagraphCount).coerceAtLeast(0)`.
  - Trong `ttsSeekAndPlay(index)`: kiểm tra `index >= effectiveLoadedCount` (dựa trên `appliedTtsParagraphCount` và `ttsManager.state.value.totalParagraphs`); nếu vượt quá số đoạn đã nạp cho TTS thì đặt `isReloadingTtsForSeek = ttsManager.state.value.isPlaying`, cập nhật `appliedTtsParagraphCount = currentState.paragraphs.size` và `ttsSkippedParagraphCount = 0`, gọi `ttsManager.setContent(currentState.content, currentState.chapterTitle)` trước khi `ttsManager.seekAndPlay(index)`.
  - Trong `observeTtsForAutoAdvance()`: kiểm tra `if (justStopped && atLastParagraph && !isReloadingTtsForSeek)` mới gọi `autoNextChapter()`, và đặt lại `isReloadingTtsForSeek = false` khi `justStopped || (ttsState.isPlaying && ttsState.totalParagraphs >= appliedTtsParagraphCount)`.
- [ ] **Bước 5 — Tạo `TtsAuthorNoteSkipSection.kt` và nối dây `ReaderSettingsPanel.kt` + `ReaderScreen.kt` (`ui/reader/`)**:
  - Tạo `ui/reader/TtsAuthorNoteSkipSection.kt` (chặn nút `"Thêm"` trong dialog khi `marker.trim().length < 2`).
  - Nhúng vào `ReaderSettingsPanel.kt` và truyền tham số từ `ReaderScreen.kt`.
  - Chạy Tier 1 check: `.\gradlew.bat compileDebugKotlin`.
- [ ] **Bước 6 — Viết Unit Tests (`TtsAuthorNoteSkipHelperTest`, `ReaderViewModelTest`, `SettingsViewModelTest`)**:
  - Tạo `app/src/test/java/com/personal/apptruyen/util/TtsAuthorNoteSkipHelperTest.kt` phủ toàn bộ Test Contract TC-01..TC-15.
  - Bổ sung test vào `ReaderViewModelTest.kt` và `SettingsViewModelTest.kt` phủ TC-16..TC-20.
  - Chạy Tier 2 quality gate: `.\gradlew.bat ktlintCheck; .\gradlew.bat testDebugUnitTest; .\gradlew.bat assembleDebug`.
- [ ] **Bước 7 — Cập nhật tài liệu dự án theo `.agents/rules/06-docs.md`**:
  - Cập nhật `docs/architecture.md`, `docs/progress.md`, `docs/changelog.md`, và `docs/plans/README.md`.

---

### 7. Test Contract

| # | Hành vi (ngôn ngữ nghiệp vụ) | Input | Kết quả mong đợi / thông báo lỗi tiếng Việt |
| :- | :--- | :--- | :--- |
| **TC-01** | **Nhóm A1 & A2 — Nhận diện đầy đủ các tiền tố lời tác giả / tiểu kịch trường có dấu phân cách/ngoặc ở vùng đáy chương** | Chương 8 đoạn (`0..7`); đoạn thứ 7 (`index = 6`) bắt đầu bằng một trong các mẫu Nhóm A1 (`"PS: Hôm nay..."`, `"P/S: ..."`, `"P.S: ..."`, `"Ps1: ..."`, `"Ps2: ..."`, `"Lời tác giả: ..."`, `"Tác giả nói - ..."`, `"Tác giả có lời: ..."`, `"Tác giả nhắn: ..."`, `"Lời của tác giả: ..."`, `"Ngoài lề: ..."`, `"Tâm sự tác giả: ..."`, kể cả bọc trong `(Lời tác giả) ...`, `[...]`, `【...】`, `「...」`, `- ...`, `* ...`, và Unicode NFD) hoặc Nhóm A2 ở cuối chương (`"Tiểu kịch trường: ..."`, `"Kịch trường nhỏ: ..."`, `"Phiên ngoại nhỏ: ..."`) và đoạn thứ 8 (`index = 7`) là lời nhắn kết chương (`"Cầu nguyệt phiếu!"`) | `filterTtsParagraphs` cắt bỏ từ đoạn thứ 7 (`index = 6`) đến hết chương; giữ nguyên 6 đoạn truyện chính đầu tiên (`0..5`, `size == 6`). |
| **TC-02** | **Nhóm A1 & Nhóm A2 — Không cắt nhầm `"Ngoài lề đường"`, `"Tác giả nói gì..."`, `"Tác giả nói: “Ta sẽ không viết nữa.”"`, và chú thích dịch giả nội dòng `(T/N: ...)` khi phía sau còn đoạn truyện thật (Negative Case — F-01, N-06, R3-05)** | (a) Đoạn cuối là `"Ngoài lề đường có một tiệm rèn cũ kỹ đang đỏ lửa."`, `"Tác giả nói gì thì độc giả cũng chẳng quan tâm."`, hoặc `"Tác giả nói: “Ta sẽ không viết nữa.”"`; (b) Chương 20 đoạn có `"(T/N: Linh thạch là đá chứa linh khí trong giới tu tiên)"` (hoặc `"Tiểu kịch trường: ..."` giữa vùng đáy) ở `index = 16` rồi 3 đoạn truyện thường ở `index = 17..19`; (c) Chương 8 đoạn có `"Lời dịch giả: Cảm ơn các bạn đã đọc!"` ở đoạn cuối cùng (`index = 7`) | (a) và (b) **không bị cắt** (giữ nguyên toàn bộ 20 đoạn ở câu b); (c) đứng ở cuối chương nên cắt đoạn cuối, giữ 7 đoạn đầu (`0..6`). |
| **TC-03** | **Nhóm B — Đường kẻ phân cách cuối chương chỉ cắt khi có lời tác giả hợp lệ theo sau hoặc ngay trước điểm cắt, và KHÔNG cắt dấu chuyển cảnh (Positive & Negative Case — F-01, N-03)** | (a) Chương 8 đoạn (`0..7`): đoạn 6 (`index = 5`) là `"---"` (hoặc `"***"`, `"==="`, `"~~~"`, `"———"`, `"───"`, `"___"`, `"+++"`, `"###"`), đoạn 7 (`index = 6`) là `"Hôm nay nhà có việc đột xuất nên chỉ có một chương."`, đoạn 8 (`index = 7`) là `"Cầu nguyệt phiếu của mọi người!"`; (b) **Negative Scene Break**: Chương 20 đoạn có `"***"` (hoặc `"---"`) chuyển cảnh ở `index = 16` rồi 3 đoạn truyện thường ở `index = 17, 18, 19` | (a) Có đoạn xin phiếu hợp lệ theo sau đường kẻ trong khoảng cách `<= 2` đoạn → cắt từ đường kẻ (`index = 5`), giữ 5 đoạn đầu (`0..4`). (b) Không có lời tác giả phía sau → **giữ đủ 20 đoạn**, không cắt mất cảnh cuối chương. |
| **TC-04** | **Nhóm B + `TextFormatHelper` — Neo theo nội dung (`normalizeForAnchor`) với regex `^([*~^=+_%$#@&|/<>{\[\]\\])\1{2,}$` khi bật `autoFormatEnabled = true` và có đoạn dài `> 5` câu / `> 500` ký tự phía trước (F-03, N-03)** | `rawContent` gồm 5 đoạn truyện, trong đó có 1 đoạn dài `> 6` câu và `> 600` ký tự (bị `TextFormatHelper.formatChapter` tách thành 2 đoạn và `TtsManager.splitIntoParagraphs` tách tiếp thành 3 đoạn làm lệch chỉ số đoạn thô), theo sau bởi `"\n\n***\n\nHôm nay tác giả bận việc gia đình nên chỉ có một chương.\n\nCầu nguyệt phiếu của các độc giả!"` (hoặc `"\n\n###\n\n..."`) | Khi truyền `rawContent` và `autoFormatEnabled = true` vào `filterTtsParagraphs`, thuật toán neo nội dung tìm đúng đoạn `"Hôm nay tác giả bận việc..."` trong `splitParagraphs` và cắt chính xác 2 đoạn cuối sau `***`/`###`, giữ nguyên toàn bộ các đoạn truyện (kể cả các đoạn được tách ra từ đoạn `> 600` ký tự). |
| **TC-05** | **Nhóm C — Nhận diện tổ hợp từ cảm ơn + thuật ngữ xuất bản mạng đặc thù và kiểm tra ràng buộc hậu tố cuối chương (Positive & Multi-paragraph Suffix — N-02)** | (a) Đoạn cuối chương chứa `"Cảm ơn đại gia Vũ Phong đã đánh thưởng 1000 điểm tệ"`, `"Đa tạ các đạo hữu đã ủng hộ nguyệt phiếu"`, `"Thanks các thư hữu đã donate và bầu phiếu"`, hoặc `"Cảm ơn độc giả đã tự động đặt mua chương mới"`; (b) Chương 20 đoạn có chuỗi lời tác giả liên tiếp ở cuối chương: đoạn `17` khớp Nhóm C (`"Cảm ơn các thư hữu đã đánh thưởng 500 điểm tệ."`), đoạn `18` khớp Nhóm D (`"Cuối tháng rồi, cầu nguyệt phiếu!"`), đoạn `19` khớp Nhóm A1 (`"PS: Mai tác giả bù canh."`) | (a) Cắt đoạn cuối chương; (b) Thỏa ràng buộc hậu tố `isValidTailSuffixFrom(17)` nên cắt trọn cả 3 đoạn cuối (`17..19`), giữ đúng 17 đoạn đầu (`0..16`). |
| **TC-06** | **Nhóm D — Nhận diện cụm từ xin phiếu / báo canh có ngữ cảnh đăng chương trong phạm vi `<= 30` ký tự / chúc đọc truyện cuối chương** | Đoạn cuối chương chứa: `"Cuối tháng rồi, cầu nguyệt phiếu, cầu phiếu đề cử, cầu đặt mua!"`, `"Canh 2 sẽ cập nhật lúc 10h tối nay, hôm nay gia canh trả nợ chương"`, `"Đệ tam canh lên sóng, cầu nguyệt phiếu của độc giả!"`, `"Hôm nay cập nhật 2 chương, chúc mọi người đọc truyện vui vẻ!"`, `"Cảm ơn các bạn đã theo dõi."` | `isAuthorNoteParagraph` trả về `true` và thỏa ràng buộc hậu tố cuối chương; đoạn văn bị cắt khỏi TTS. |
| **TC-07** | **Chống dương tính giả toàn diện (Dialogue Guard, Từ đa nghĩa cổ trang, Lookbehind `yêu cầu`/`nhu cầu` ở đoạn cuối chương & Ràng buộc hậu tố Nhóm C/D — F-02, N-01, N-02, N-06, R3-01)** | (1) Thoại ngoặc kép / gạch đầu dòng / ngoặc vuông: `"\"Đa tạ đạo hữu đã đánh thưởng!\""`, `"Hàn Lập nói: “Cảm ơn minh chủ đã tặng thưởng!”"`, `"- Đa tạ đạo hữu đã ủng hộ!"`, `"— Cảm ơn lão bản đã tặng quà!"`, `"「Đa tạ đạo hữu đã ủng hộ!」"`, `"『Cảm ơn đại gia!』"`; (2) Câu văn cổ trang có `canh N` đi kèm `tối nay` / `ngày mai` / `mọi người`: `"Đến canh 3, hắn lặng lẽ rời phủ."`, `"Hắn quyết định canh 3 tối nay sẽ lẻn vào phủ Thành chủ."`, `"Canh 2 ngày mai, mọi người tập trung ở cổng thành."`, `"Lúc canh 10 cả thành đã ngủ say."`, `"Tiểu nhị, thêm canh!"`; (3) Câu kể thể loại hệ thống / đô thị / nhà văn: `"Hệ thống thông báo: hôm nay cập nhật nhiệm vụ mới, phần thưởng gấp đôi."`, `"Nhân viên cúi đầu cảm ơn quý khách đã đặt mua."`, `"Tác giả nói gì thì độc giả cũng chẳng quan tâm."`; (4) **Negative Compound Word `yêu cầu` / `nhu cầu` ở đúng đoạn cuối cùng của chương (`index = total - 1`, Fix R3-01)**: `"Lão giả yêu cầu chia sẻ một nửa số linh thạch."`, `"Hệ thống yêu cầu bình luận về nhiệm vụ vừa hoàn thành."`, `"Khách hàng yêu cầu đặt mua thêm mười thanh kiếm."`, `"Triều đình có nhu cầu đặt mua toàn bộ số lương thảo này."`, `"Hắn nhận được yêu cầu chương trình huấn luyện mới."`; (5) **Negative Suffix Constraint (N-02)**: Chương 20 đoạn có đoạn `index = 15` là `"Hắn đăng chương mới, khu bình luận đầy độc giả cầu nguyệt phiếu, cảm ơn độc giả đã đánh thưởng."` rồi theo sau là 4 đoạn truyện thường (`index = 16..19`) | Tất cả (1), (2), (3), (4) đều trả về `false` kể cả khi đặt ở đoạn cuối cùng của chương (`index = total - 1`); ở (5) phía sau còn 4 đoạn truyện thường (`unmatchedCount == 4 > 1`) nên `isValidTailSuffixFrom(15)` trả về `false`. `filterTtsParagraphs` **giữ nguyên đủ 100% số đoạn**, không cắt nhầm bất kỳ trường hợp nào. |
| **TC-08** | **Ngoại lệ của ngoặc thoại / gạch đầu dòng — Lời tác giả tường minh Nhóm A1** | Đoạn cuối chương là `"\"PS: Hôm nay tác giả xin phép nghỉ một canh.\""` hoặc `"“Lời tác giả: Cảm ơn mọi người.”"` hoặc `"- PS: Cầu nguyệt phiếu!"` | `isAuthorNoteParagraph` trả về `true`; vẫn cắt chính xác vì mở đầu bằng tiền tố tường minh Nhóm A1 có dấu `:`. |
| **TC-09** | **Giới hạn vùng quét đáy chương (25%, min 3, max 12) — Bảo vệ nội dung ở đầu và giữa chương** | Chương 20 đoạn (`scanStartIndex = 15`); đoạn thứ 3 (`index = 2`) có câu `"PS: Đây là bức thư nhân vật chính để lại trên bàn."` nhưng 5 đoạn cuối (`15..19`) là nội dung truyện bình thường | Không cắt đoạn `index = 2`; giữ nguyên toàn bộ 20 đoạn. |
| **TC-10** | **Bảo vệ biên chương ngắn (1–2 đoạn) — Không bao giờ cắt rỗng chương** | Chương chỉ có 1 đoạn duy nhất `"PS: Hôm nay tác giả bị ốm xin nghỉ."` (hoặc chương 2 đoạn với `skipLastParagraphs = 5`) | `filterTtsParagraphs` luôn giữ lại ít nhất đoạn đầu tiên (`index == 0`), trả về danh sách có `size == 1`. |
| **TC-11** | **Hướng 2 — Bỏ qua cố định `skipLastParagraphs` (`0..5`) và không cắt kép khi trùng marker** | Chương 10 đoạn; cấu hình truyện `enabled = true, skipLastParagraphs = 2`. Trường hợp A: không có marker → giữ 8 đoạn đầu. Trường hợp B: đoạn thứ 9 (`index = 8`) có `"PS: Xin nguyệt phiếu"` → `minOf(8, 10 - 2) = 8`, vẫn giữ đúng 8 đoạn đầu (`0..7`), không bị trừ kép thành 6 đoạn. | Trả về đúng 8 đoạn đầu (`0..7`) trong cả 2 trường hợp. |
| **TC-12** | **Hướng 2 — Từ khóa cắt đuôi riêng của truyện (`customMarkers`)** | Chương 8 đoạn; đoạn 7 (`index = 6`) là `"Nhóm dịch: Bạch Ngọc Sách - Chúc các bạn buổi tối vui vẻ"`. Cấu hình truyện `enabled = true, customMarkers = ["Bạch Ngọc Sách"]` | Khi `storyConfig.enabled = true`, cắt từ đoạn 7 (giữ 6 đoạn `0..5`). Khi `storyConfig.enabled = false`, giữ nguyên 8 đoạn. |
| **TC-13** | **Hướng 2 — Làm sạch `customMarkers` rỗng / khoảng trắng / 1 ký tự (Negative Case — F-06)** | Cấu hình truyện hoặc JSON đầu vào chứa `customMarkers = listOf("", "   ", "a", "  Bạch Ngọc Sách  ", "bạch ngọc sách")` | `sanitizeCustomMarkers` và `parseAllStoryConfigs` loại bỏ `""`, `"   "`, `"a"`, chỉ giữ lại `["Bạch Ngọc Sách"]`; nếu danh sách chỉ toàn marker rỗng/1 ký tự thì `matchesCustomMarkers` luôn trả về `false` (không bao giờ cắt toàn bộ vùng đáy). |
| **TC-14** | **Hướng 2 — Parse, serialize, tự dọn cấu hình mặc định (prune) và merge JSON `StoryTtsEndSkipConfig` an toàn (F-05, R3-04)** | JSON hợp lệ, JSON rỗng/hỏng, `skipLastParagraphs = -3` hoặc `99`, cập nhật một `storyId` về mặc định (`enabled = false, skipLastParagraphs = 0, customMarkers = emptyList()`), và `mergeStoryConfigsJson(existingJson, backupJson)` khi khôi phục backup | JSON hỏng trả về `emptyMap()`; `skipLastParagraphs` được ép vào `0..5`; `storyId` về mặc định tự động bị loại khỏi JSON; `mergeStoryConfigsJson` giữ lại truyện chỉ có ở `existingJson` và ưu tiên ghi đè cấu hình của bản `backupJson` khi trùng `storyId`. |
| **TC-15** | **Bảo toàn chuỗi `processedContent` gốc khi không có đoạn nào bị cắt (F-07)** | Chương 5 đoạn bình thường không có lời tác giả (`skippedParagraphCount == 0`) | `filterChapterForTts` trả về `ttsContent === processedContent` (giữ nguyên chuỗi gốc, không nối lại). |
| **TC-16** | **`ReaderViewModel` — Giữ nguyên 100% văn bản hiển thị trên `ReaderScreen` nhưng lọc văn bản gửi sang `ttsManager`** | Chương có 5 đoạn nội dung + đoạn 6 `"PS: Cầu nguyệt phiếu!"`. Gọi `loadChapter` (cả `autoPlay = false` và `autoPlay = true`) | `state.paragraphs.size == 6` và `state.content` vẫn chứa `"PS: Cầu nguyệt phiếu!"`; `state.ttsSkippedParagraphCount == 1`; `ttsManager.setContent` / `setContentForAutoAdvance` nhận chuỗi chỉ gồm 5 đoạn đầu (không chứa `"PS: Cầu nguyệt phiếu!"`). |
| **TC-17** | **`ReaderViewModel` — Bật/tắt công tắc hoặc sửa cấu hình cắt đuôi riêng gọi `reprocessCurrentChapter()` tức thì khi TTS đang nghỉ** | Đang mở chương 1 (TTS đang dừng); gửi `ToggleTtsSkipAuthorNote`, `ToggleStoryTtsEndSkip`, `SetStoryTtsSkipLastParagraphs(2)`, `AddStoryTtsCustomMarker("Kịch trường")`, `RemoveStoryTtsCustomMarker("Kịch trường")` | State cập nhật ngay lập tức, lưu vào `DataStore`, và `ttsManager.setContent` được gọi lại với nội dung TTS mới mà không gọi lại `repository.getChapterContent`. |
| **TC-18** | **`ReaderViewModel` — Nhấn giữ (`ttsSeekAndPlay`) vào đoạn lời tác giả đã bị cắt ở cuối màn hình** | Chương có 6 đoạn, đoạn cuối (`index = 5`) bị cắt khỏi TTS (`ttsSkippedParagraphCount = 1`). Người dùng nhấn giữ vào đoạn `index = 5` trên `ReaderScreen` | `viewModel.ttsSeekAndPlay(5)` tự động gọi `ttsManager.setContent(state.content, state.chapterTitle)` nạp đủ 6 đoạn, đặt `ttsSkippedParagraphCount = 0` rồi gọi `ttsManager.seekAndPlay(5)`. |
| **TC-19** | **`ReaderViewModel` — Đổi cấu hình khi TTS đang phát rồi nhấn giữ đoạn bị cắt & Chống `autoNextChapter()` nhầm ở chương 2 đoạn (Regression Guard cho F-04, N-04, N-05)** | (a) Chương 6 đoạn, đoạn `5` bị cắt (`appliedTtsParagraphCount = 5, isPlaying = true, totalParagraphs = 5`), tắt `ToggleTtsSkipAuthorNote` khi đang phát rồi gọi `viewModel.ttsSeekAndPlay(5)`; (b) Chương 2 đoạn (`0..1`), đoạn `1` bị cắt (`appliedTtsParagraphCount = 1, isPlaying = true, currentParagraph = 0, totalParagraphs = 1`), gọi `viewModel.ttsSeekAndPlay(1)` làm `setContent` phát trạng thái `stop()` trung gian (`isPlaying = false, currentParagraph = 0, totalParagraphs = 1`) | Ở (a), lúc tắt công tắc khi đang phát, `appliedTtsParagraphCount` vẫn bằng `5` và `ttsSkippedParagraphCount` vẫn giữ `1`; khi gọi `viewModel.ttsSeekAndPlay(5)`, nạp đủ 6 đoạn rồi gọi `ttsManager.seekAndPlay(5)`. Ở (b), nhờ cờ `isReloadingTtsForSeek`, trạng thái `stop()` trung gian **không kích hoạt `autoNextChapter()`** (vẫn ở chương 1) và phát đúng đoạn `1`. |
| **TC-20** | **`SettingsViewModel` & `SettingsDataStore` — Đọc/ghi công tắc tổng và khôi phục từ bản sao lưu ZIP** | Mặc định `ttsSkipAuthorNoteEnabled == true`; gọi `setTtsSkipAuthorNoteEnabled(false)`; gọi `SettingsKeys.restoreSettingFromBackup` với `tts_skip_author_note_enabled` và `story_tts_end_skip_configs` | `SettingsViewModel.state.value.ttsSkipAuthorNoteEnabled` phản ánh đúng giá trị trong `DataStore`; `restoreSettingFromBackup` khôi phục chính xác cả 2 khóa. |

---

### 8. Verification Plan

#### Unit Tests tự động
1. **Tạo mới `app/src/test/java/com/personal/apptruyen/util/TtsAuthorNoteSkipHelperTest.kt`**:
   - Kiểm thử đầy đủ TC-01 đến TC-15 (Nhóm A1 bắt buộc dấu phân cách/ngoặc và không mở đầu bằng ngoặc thoại sau `:`, Nhóm A2 + chú thích dịch giả / tiểu kịch trường nội dòng, Nhóm B + không cắt dấu chuyển cảnh, Nhóm B + `TextFormatHelper` với regex `^([*~^=+_%$#@&|/<>{\[\]\\])\1{2,}$` và đoạn dài `> 5` câu / `> 500` ký tự, Nhóm C + chuỗi lời tác giả liên tiếp ở cuối chương, Nhóm D với negative lookbehind loại trừ `"yêu cầu"`/`"thỉnh cầu"`/`"khẩn cầu"`/`"nhu cầu"` ở đoạn cuối chương và ngữ cảnh đăng chương trong 30 ký tự, guard thoại + câu cổ trang `"canh 3 tối nay"` / `"canh 2 ngày mai"` + câu hệ thống / đô thị / nhà văn + ràng buộc hậu tố khi có 4 đoạn truyện phía sau, ngoại lệ `"PS: ..."` trong ngoặc, vùng quét đáy chương 25%, biên chương ngắn 1–2 đoạn, `skipLastParagraphs`, `customMarkers`, lọc marker rỗng/1 ký tự, parse/serialize/prune/merge JSON, và bảo toàn tham chiếu `processedContent` khi không cắt).
2. **Cập nhật `app/src/test/java/com/personal/apptruyen/ui/reader/ReaderViewModelTest.kt`**:
   - Kiểm thử TC-16 đến TC-19 (giữ nguyên `state.paragraphs` trên UI khi cắt `ttsContent`, cập nhật tức thì qua `reprocessCurrentChapter` khi TTS đang nghỉ, `viewModel.ttsSeekAndPlay` khi nhấn giữ đoạn đã bị cắt, nhấn giữ đoạn đã bị cắt sau khi tắt công tắc lúc TTS đang phát, và không kích hoạt nhầm `autoNextChapter()` khi nạp lại ở chương 2 đoạn có `appliedTtsParagraphCount = 1`).
3. **Cập nhật `app/src/test/java/com/personal/apptruyen/ui/settings/SettingsViewModelTest.kt`**:
   - Kiểm thử TC-20 (mặc định `ttsSkipAuthorNoteEnabled = true`, `setTtsSkipAuthorNoteEnabled`, và `SettingsKeys.restoreSettingFromBackup`).

#### Lệnh kiểm chứng (PowerShell 5.1)
```powershell
.\gradlew.bat testDebugUnitTest --tests "com.personal.apptruyen.util.TtsAuthorNoteSkipHelperTest" --tests "com.personal.apptruyen.ui.reader.ReaderViewModelTest" --tests "com.personal.apptruyen.ui.settings.SettingsViewModelTest"
.\gradlew.bat ktlintCheck; .\gradlew.bat testDebugUnitTest; .\gradlew.bat assembleDebug
```

#### Wiring Probe & Negative Probe (`evidence-bar.md` §4.5.3)
- **Wiring Probe (Chứng minh nối dây đầu-cuối)**:
  - Trong `ReaderViewModelTest`, xác minh bằng `verify { ttsManager.setContent(match { !it.contains("PS:") && it.contains("Nội dung chính") }, any()) }` đồng thời `assertTrue(viewModel.state.value.paragraphs.last().contains("PS:"))` để chứng minh đường ống `ReaderViewModel` → `TtsAuthorNoteSkipHelper` → `TtsManager` hoạt động thực tế mà không làm mất đoạn văn trên `ReaderScreen`.
- **Negative Probe (Chứng minh bắt lỗi khi phá vỡ quy tắc bảo vệ)**:
  - Trong `TtsAuthorNoteSkipHelperTest`:
    1. Truyền dấu chuyển cảnh `"***"` ở đoạn 17/20 theo sau bởi 3 đoạn truyện thường (`TC-03b`) → khẳng định `assertEquals(20, filtered.size)`.
    2. Truyền các câu kết chương có từ ghép `"Lão giả yêu cầu chia sẻ một nửa số linh thạch."`, `"Khách hàng yêu cầu đặt mua thêm mười thanh kiếm."`, `"Triều đình có nhu cầu đặt mua toàn bộ số lương thảo này."` ở đúng đoạn cuối chương (`index = total - 1`), cùng câu cổ trang `"Hắn quyết định canh 3 tối nay sẽ lẻn vào phủ Thành chủ."`, `"Canh 2 ngày mai, mọi người tập trung ở cổng thành."` và chương 20 đoạn có đoạn 15 khớp C/D theo sau bởi 4 đoạn truyện thường (`TC-07`) → khẳng định `assertEquals(20, filtered.size)`.
    3. Truyền `customMarkers = listOf("", "   ", "a")` (`TC-13`) → khẳng định `assertEquals(paragraphs.size, filtered.size)`.

#### Kiểm thử thủ công trên thiết bị (Manual Verification)
1. Mở một chương truyện trên `Wikidich` hoặc `SsTruyện` có phần `"PS:"` / `"Cảm ơn ... đã đánh thưởng"` / `"Cầu nguyệt phiếu"` ở cuối chương.
2. Kiểm tra bằng mắt trên `ReaderScreen`: đoạn `"PS:"` ở cuối chương vẫn hiển thị đầy đủ trên màn hình.
3. Mở bảng `Cài đặt đọc` (`ReaderSettingsPanel`): kiểm tra dòng thông báo `"Đã tự động cắt X đoạn cuối chương này cho TTS"` xuất hiện dưới công tắc `"Bỏ qua lời tác giả cuối chương (TTS)"`.
4. Bấm nút Play TTS ở đoạn gần cuối chương: xác nhận TTS đọc hết đoạn nội dung truyện cuối cùng rồi tự động chuyển sang chương tiếp theo mà không đọc đoạn `"PS:"`.
5. Thử bật `"Bật quy tắc cắt đuôi riêng"` cho truyện, chọn bỏ qua cố định `1` đoạn hoặc thêm từ khóa riêng, kiểm tra TTS cập nhật ngay.

---

### 9. Rủi Ro & Phòng Ngừa

| Rủi ro | Mức (Cao/TB/Thấp) | Technical control (`[SRC]` / Negative Probe) |
| :--- | :---: | :--- |
| **Cắt nhầm dấu chuyển cảnh (`***`, `---`), chú thích dịch giả nội dòng `(T/N: ...)`, lời thoại nhân vật (`"..."`, `- ...`, `「...」`), từ ghép `yêu cầu`/`nhu cầu` ở câu kết chương, câu cổ trang (`canh 3 tối nay`) hoặc câu kể hệ thống/đô thị/nhà văn** | **Cao** | **1.** Gắn negative lookbehind `(?<!(?:yêu|thỉnh|khẩn|nhu|mưu|truy|khấu|cưỡng|kêu|khất|mong|cần|địa|toàn|cơ|hoàn|kiến)\s)` trước mọi mẫu `cầu ...` trong Nhóm D và loại bỏ `cầu chia sẻ`/`cầu bình luận`/`cầu chương`/`cầu hoa tươi` trần để bảo vệ tuyệt đối đoạn cuối chương (`TC-07(4)`). **2.** Áp dụng ràng buộc hậu tố cuối chương (`isValidTailSuffixFrom`) cho cả Nhóm A2 (gồm cả `Tiểu kịch trường`/`Phiên ngoại nhỏ`), Nhóm C và Nhóm D; đường kẻ phân cách (Nhóm B) chỉ cắt khi có đoạn lời tác giả hợp lệ trong khoảng `<= 2` đoạn phía sau hoặc ở sát điểm cắt (`TC-02`, `TC-03`, `TC-07`). **3.** Tiền tố cụm từ Nhóm A1 bắt buộc có dấu phân cách/ngoặc và không mở đầu bằng ngoặc thoại sau `:`; `canh 1..5` chỉ khớp khi đi kèm từ khóa đăng chương đặc thù trong phạm vi `<= 30` ký tự (`TC-02`, `TC-07`). |
| **Lệch chỉ số đoạn văn (`currentParagraph`), lệch trạng thái giữa `ReaderViewModel` và `TtsService` khi đổi cấu hình lúc đang phát, hoặc kích hoạt nhầm `autoNextChapter()` khi nạp lại ở chương 1 đoạn** | **Cao** | **1.** Chỉ cắt phần đuôi của `splitParagraphs` (`splitParagraphs.take(finalCutIndex)`), bảo toàn 100% thứ tự và chỉ số `0 until finalCutIndex` khớp với `ReaderScreen.kt:186, 679`. **2.** Theo dõi `appliedTtsParagraphCount` thực tế tại đúng điểm gọi `ttsManager.setContent` / `setContentForAutoAdvance`; trong `ttsSeekAndPlay(index)`, nếu `index >= effectiveLoadedCount` thì bật `isReloadingTtsForSeek = true` và nạp lại toàn bộ `state.content` trước khi `seekAndPlay(index)` để `observeTtsForAutoAdvance()` không nhảy chương nhầm (`TC-18`, `TC-19`). |
| **Lệch chỉ số cắt khi bật `autoFormatEnabled = true` (`TextFormatHelper` xóa ký tự nhiễu lặp và tách đoạn `> 5` câu, `splitIntoParagraphs` tách đoạn `> 500` ký tự)** | **Trung bình** | Không đếm chỉ số đoạn thô; `findRawSeparatorCutIndex` dùng đúng regex `^([*~^=+_%$#@&|/<>{\[\]\\])\1{2,}$` (`TextFormatHelper.kt:16`) và neo theo nội dung chuẩn hóa (`normalizeForAnchor`) của đoạn văn ngay sau đường kẻ ở đáy `rawContent` để tìm đúng chỉ số đoạn tương ứng trong `splitParagraphs` (`TC-04`). |
| **Chương cực ngắn (1–2 đoạn) hoặc `customMarkers` chứa chuỗi rỗng `""` làm cắt nhầm toàn bộ vùng đáy** | **Trung bình** | Luôn ép `scanStartIndex = (total - tailWindow).coerceAtLeast(1)`, `finalCutIndex.coerceAtLeast(1)`, và lọc sạch `customMarkers` qua `sanitizeCustomMarkers` (`length >= 2`) ở mọi đầu vào (`TC-10`, `TC-13`). |
| **Phụ thuộc ngược tầng, rác cấu hình mặc định trong JSON hoặc vượt ngưỡng dòng file (`01-coding.md`)** | **Thấp** | Đặt `TtsAuthorNoteSkipHelper.kt` thuần Kotlin (~310–350 dòng, dưới trần 450 dòng, theo tiền lệ `TextReplacementHelper.kt:14-132`) trong `util/` và tự động loại bỏ entry về mặc định khỏi JSON (`TC-14`); tách UI sang `ui/reader/TtsAuthorNoteSkipSection.kt` để giữ `ReaderSettingsPanel.kt` ~560 dòng (< 600 dòng); áp dụng miễn trừ tách file hiện hữu cho `ReaderViewModel.kt` và `ReaderScreen.kt` theo `01-coding.md:113`. |

---

### 10. Cập Nhật Docs

Theo ma trận trong `.agents/rules/06-docs.md`, sau khi triển khai code và vượt qua Tier 2 Quality Gate, cập nhật các tài liệu sau:
- `docs/architecture.md`:
  - Cập nhật cây thư mục (`util/TtsAuthorNoteSkipHelper.kt`, `ui/reader/TtsAuthorNoteSkipSection.kt`).
  - Bổ sung mô tả luồng dữ liệu **Bỏ qua lời tác giả cuối chương khi nghe TTS (Hướng 1 + Hướng 2)** và cập nhật timestamp `"Cập nhật lần cuối"`.
- `docs/progress.md`:
  - Đánh dấu hoàn thành tính năng **"Tự động bỏ qua lời tác giả / phần cảm ơn ở cuối chương khi nghe TTS (Hướng 1 + Hướng 2)"**, thêm dòng vào bảng `"Lịch sử thay đổi"`, và cập nhật timestamp.
- `docs/changelog.md`:
  - Thêm mục dưới `## [Unreleased]` → `### Thêm mới` mô tả chi tiết Hướng 1 (bộ 4 nhóm từ khóa/mẫu ở vùng đáy chương, ràng buộc hậu tố cuối chương, chống false-positive dấu chuyển cảnh / chú thích nội dòng / lời thoại / từ đa nghĩa), Hướng 2 (cấu hình riêng từng truyện trong `SettingsDataStore` + tương thích Backup/Restore ZIP), và UI bật/tắt trong `SettingsScreen` & `ReaderSettingsPanel`.
- `docs/plans/README.md`:
  - Thêm kế hoạch `2026-11-02-tts-skip-author-note-implementation-plan.md` vào bảng trạng thái (và chuyển trạng thái sang `Completed` sau khi hoàn tất triển khai).

## Audit History

<!-- Reviewer chỉ append "### Audit Run N" ở dưới. Không sửa phần Technical Plan. -->

### Audit Run 1

- **Reviewer**: Claude Code CLI (Claude Opus 5.5 — `claude-opus-5-5`)
- **Ngày**: 2026-11-02
- **Đối tượng**: Technical Plan Revision 1

#### Kiểm Chứng Lỗi Cũ

Không có Audit Run trước đó trong `## Audit History` → không có lỗi cũ cần kiểm lại.

#### Phát Hiện Mới (Fresh Findings & Regression Check)

**F-01 `[MAJOR]` — Nhóm B (đường kẻ phân cách) và tiền tố `T/N`/`TN` cắt vô điều kiện theo kiểu "khớp đầu tiên → cắt tới hết chương" sẽ xóa cảnh cuối của truyện khỏi TTS.**
- Plan §1 Nhóm B và §3.3 định nghĩa `cutByMarkers` = chỉ số `i` **nhỏ nhất** trong vùng đáy chương khớp A/B/C/D, rồi `paragraphs.take(cutIndex)`. Nhóm B khớp đoạn chỉ gồm `---`, `***`, `===`… mà **không cần** đoạn phía sau có dấu hiệu lời tác giả (TC-03/TC-04 dùng đoạn sau là `"Hôm nay nhà có việc đột xuất…"` — không khớp A/C/D — nên ý định của plan là cắt vô điều kiện).
- Trong truyện dịch/convert, `***` / `---` là **dấu chuyển cảnh** rất phổ biến. Với chương 40 đoạn, vùng quét là 10 đoạn cuối (`((40+3)/4).coerceIn(3,12) = 10`); một dấu chuyển cảnh ở đoạn 31 sẽ làm TTS bỏ 9 đoạn truyện thật (cả cảnh kết chương). Cùng lỗi với chú thích nội dòng của dịch giả `(T/N: Linh thạch là…)` nằm giữa vùng đáy rồi tiếp tục nội dung truyện.
- Khi `autoFormatEnabled = false` thì đoạn `***` còn nguyên trong `splitParagraphs` (`[SRC]` `TtsManager.kt:303-333` chỉ tách theo `\n\s*\n`, không lọc ký tự), nên lỗi xảy ra trực tiếp; khi `autoFormatEnabled = true` thì lỗi đến qua nhánh `rawSepCutIndex`.
- Rủi ro "Cắt nhầm" được plan xếp **Cao** (§9) nhưng control chỉ phủ lời thoại trong ngoặc kép, không phủ dấu chuyển cảnh/chú thích nội dòng.
- **Yêu cầu**: (a) Nhóm B chỉ được tính là điểm cắt khi ít nhất một đoạn **sau** đường kẻ (trong vùng đáy) khớp A/C/D hoặc `customMarkers`; hoặc (b) đổi ngữ nghĩa sang quét **ngược** từ cuối chương: điểm cắt là đầu của dãy hậu tố liên tục gồm các đoạn "giống lời tác giả" (cho phép đường kẻ đứng đầu dãy). Áp dụng tương tự cho `T/N`/`TN`/`Chú thích` ở dạng nằm trọn trong ngoặc `(...)`. Bổ sung TC âm: chương 20 đoạn có `***` chuyển cảnh ở index 16 rồi 3 đoạn truyện thường → giữ đủ 20 đoạn; `(T/N: …)` ở index 17 rồi 2 đoạn truyện → giữ đủ.

**F-02 `[MAJOR]` — Guard chống dương tính giả cho Nhóm C/D chỉ phủ ngoặc kép, bỏ sót lời thoại gạch đầu dòng và các từ khóa Nhóm D đa nghĩa.**
- Code hiện tại coi đoạn mở đầu bằng `-`, `–`, `—` là câu thoại (`[SRC]` `TextFormatHelper.kt:109-117`), tức là nguồn truyện có dùng kiểu thoại gạch đầu dòng. Plan §1 guard chỉ xét `"..."`/`“...”` → `- Đa tạ đạo hữu đã ủng hộ!` (Nhóm C: `đa tạ` + `đạo hữu`/`ủng hộ`) ở vùng đáy sẽ bị cắt. Tương tự `「…」`/`『…』` (plan liệt kê chúng ở Nhóm A làm ký tự bọc nhưng không đưa vào guard).
- Nhóm D dùng so khớp chuỗi con với các từ đa nghĩa trong văn cổ đại/tiên hiệp: `canh 3` (canh ba — giờ đêm: *"Đến canh 3, hắn lặng lẽ rời phủ."*), `thêm canh` (*"Tiểu nhị, thêm canh!"* — món canh), `canh 1` cũng khớp chuỗi con của `canh 10`, `canh 12`. Nhóm C ghép `cảm ơn`/`đa tạ` với `lão bản`, `đại gia`, `đạo hữu`, `ủng hộ` — đều là từ thường gặp trong lời kể (không ngoặc) của truyện tu tiên/đô thị.
- **Yêu cầu**: mở rộng guard thoại sang đoạn mở đầu bằng `-`, `–`, `—`, `「`, `『` (vẫn cho phép ngoại lệ tiền tố Nhóm A như TC-08); bỏ hoặc siết các mẫu đa nghĩa (`canh N` chỉ khớp theo mẫu có ranh giới từ và ngữ cảnh báo chương như `\bcanh\s*\d+\b` đi kèm `chương`/`cập nhật`/`tối nay`, bỏ `thêm canh`); bổ sung TC âm cho cả 3 ví dụ trên.

**F-03 `[MAJOR]` — Thuật toán `rawSepCutIndex` (Nhóm B khi bật `autoFormat`) chưa được đặc tả và không thể đúng với chữ ký hàm đã thiết kế.**
- Plan §3.2 nói "tính số đoạn văn đã format phía trước đường phân cách" nhưng không nêu cách tính. Số đoạn sau xử lý **không** bằng số đoạn thô: `formatChapter` tách đoạn >5 câu thành nhiều đoạn (`[SRC]` `TextFormatHelper.kt:122-127`), `splitIntoParagraphs` tách đoạn >500 ký tự (`[SRC]` `TtsManager.kt:316-331`), và `TextReplacementHelper.applyAllReplacementItems` chạy sau format (`[SRC]` `ReaderViewModel.kt:510-517`) có thể chèn/xóa ngắt đoạn. Chữ ký `filterTtsParagraphs(paragraphs, globalSkipEnabled, storyConfig, rawContent, autoFormatEnabled)` (§5) không nhận tham số thay chữ nên không thể tái lập pipeline.
- Hệ quả: nếu đếm theo đoạn thô, chỉ số cắt bị lệch về phía trước → TTS bỏ mất đoạn truyện thật; nếu lệch về sau → đọc lời tác giả. TC-04 chỉ dùng 6 đoạn ngắn nên không lộ lỗi.
- **Yêu cầu**: đặc tả thuật toán cụ thể và kiểm được, ví dụ neo theo **nội dung**: lấy đoạn thô ngay sau đường kẻ ở đáy `rawContent`, chuẩn hóa (NFC, lowercase, bỏ khoảng trắng/dấu câu) rồi tìm đoạn khớp đầu tiên trong vùng đáy `splitParagraphs`; không tìm được thì bỏ qua nhánh này (không cắt). Bổ sung TC: đoạn truyện >5 câu và >500 ký tự đứng trước `***` khi `autoFormat = true`.

**F-04 `[MAJOR]` — `ttsSkippedParagraphCount` trong state lệch với nội dung thực tế trong `TtsService` khi đổi cấu hình lúc đang phát/tạm dừng → nhấn giữ đoạn bị cắt thành no-op im lặng.**
- `reprocessCurrentChapter` chỉ gọi `ttsManager.setContent` khi `!isPlaying && !isPaused` (`[SRC]` `ReaderViewModel.kt:559-561`), nhưng plan (Bước 4) cập nhật `ttsSkippedParagraphCount` vào state mỗi lần xử lý lại. Quyết định ở `ttsSeekAndPlay` lại dựa vào `state.paragraphs.size - state.ttsSkippedParagraphCount`.
- Timeline: chương 10 đoạn, TTS đang giữ 8 đoạn → user tắt công tắc khi đang phát → state count = 0, service vẫn 8 đoạn → nhấn giữ đoạn 9: điều kiện `9 >= 10 - 0` sai → gọi thẳng `seekAndPlay(9)` → `TtsService.seekAndPlay` bỏ qua vì `9 !in paragraphs.indices` (`[SRC]` `TtsService.kt:467-468`) → không có phản hồi nào cho người dùng.
- Plan §1 mục 3 còn ghi cập nhật ngay "nếu TTS đang không phát/tạm dừng giữa chừng", mâu thuẫn với code hiện tại (đang tạm dừng thì **không** cập nhật). Badge "Đã tự động cắt X đoạn" cũng sẽ hiển thị số không khớp với cái TTS đang dùng.
- **Yêu cầu**: quyết định nạp lại nội dung đầy đủ dựa trên nội dung thực tế của service (`index >= ttsManager.state.value.totalParagraphs`) thay vì state count, hoặc chỉ cập nhật một trường "số đoạn đã áp dụng cho TTS" tại đúng chỗ gọi `setContent`/`setContentForAutoAdvance`; sửa lại câu ở §1 mục 3 cho khớp code; bổ sung TC cho kịch bản đổi cấu hình khi đang phát rồi nhấn giữ.

**F-05 `[MINOR]` — Ngữ nghĩa khôi phục `STORY_TTS_END_SKIP_CONFIGS` chưa rõ và tạo phụ thuộc `data/local` → `tts`.** TC-13 có `mergeStoryConfigsJson` "khi khôi phục backup" còn TC-17 ghi "khôi phục chính xác". `SettingsKeys.restoreSettingFromBackup` (`[SRC]` `SettingsDataStore.kt:102-130`, gọi từ `BackupRepository.kt:560-564`) nằm ở `data/local`; nếu gọi `TtsAuthorNoteSkipHelper` sẽ tạo phụ thuộc `data` → `tts` (hiện `data/` chỉ import `util/`). Đề nghị: chọn rõ ghi đè hay gộp (bản backup ưu tiên), và đặt model + JSON helper ở `util/` (cùng chỗ với `TextReplacementHelper`).

**F-06 `[MINOR]` — `customMarkers` rỗng/trắng sẽ khớp mọi đoạn.** `"abc".contains("")` là `true` → một marker rỗng (từ backup hỏng hoặc dialog) cắt toàn bộ vùng đáy. Cần lọc `isBlank()` ở `AddStoryTtsCustomMarker` và `parseAllStoryConfigs`, kèm TC.

**F-07 `[MINOR]` — Cần chốt chuỗi gửi TTS khi không cắt.** Test hiện có verify chuỗi chính xác `ttsManager.setContent(state.content, "Chương 1")` (`[SRC]` `ReaderViewModelTest.kt:213-215`). Plan cần ghi rõ: khi `finalCutIndex == size` thì truyền `processed` nguyên văn; khi cắt thì `take(n).joinToString("\n\n")`.

**F-08 `[MINOR]` — TC-01 không nhất quán.** Chương 8 đoạn, nếu lời tác giả ở "đoạn thứ 8" (index 7) thì kết quả giữ `0..6`, không phải `0..5` như cột kết quả mong đợi.

**F-09 `[MINOR]` — Kích thước file.** `ReaderViewModel.kt` đã 1270 dòng (ngưỡng 450), `ReaderScreen.kt` 794 dòng (ngưỡng 600) (`[SRC]` đếm dòng bằng Grep trên chính các file này; `ReaderSettingsPanel.kt` = 535 dòng, khớp plan). Plan thêm 5 handler + đọc/ghi JSON vào ViewModel mà không nhắc tới; đề nghị gom logic cấu hình vào một helper/holder riêng hoặc ghi rõ miễn trừ.

#### Mental Simulation Matrix (S1–S6 + Domain)

| Kịch bản | Kết quả | Bằng chứng | Chi tiết |
| :--- | :---: | :--- | :--- |
| S1 Cold-start & Build | PASS | `[CMD]` `cmd.exe /d /c gradlew.bat compileDebugKotlin` Exit 0; `[SRC]` `app/build.gradle.kts:106,147,156,165,176`, `build.gradle.kts:4` | Không thêm dependency; version trong bảng §4 khớp build file (Compose BOM `2026.05.01`, DataStore `1.2.1`, immutable `0.3.8`, Media3 `1.11.1`, Kotlin `2.4.21`). `org.json` có sẵn cho JVM test (`app/build.gradle.kts:176`). `java.text.Normalizer` có từ API 1. Không cần Hilt binding mới (helper là `object`). |
| S2 Lifecycle & Teardown | PASS | `[SRC]` `ReaderViewModel.kt:536-538, 588-590` | Xử lý lại dùng `reprocessJob?.cancel()` + `viewModelScope`; không tạo service/scope mới. |
| S3 Database & Temporal | PASS | `[SRC]` `SettingsDataStore.kt:52-130`, `BackupRepository.kt:223-226, 558-565`; `[ADV]` bên dưới | Không đổi Room (`version = 9` giữ nguyên). 2 key mới có default; không đổi tên key cũ; export đi qua `prefs.asMap()` nên key mới tự vào backup. Ngữ nghĩa restore xem F-05. |
| S4 Cross-Task State Flow | FAIL | `[SRC]` `ReaderViewModel.kt:195, 559-561`; `TtsService.kt:467-468` | Lệch state ↔ service (F-04). Chữ ký `ReaderSettingsPanel` thêm tham số có default (`[SRC]` `ReaderSettingsPanel.kt:24-57`) — tương thích. Constructor `ReaderViewModel` không đổi nên test hiện có không phải sửa mock. |
| S5 Security & Privacy | PASS | `[SRC]` `BackupRepository.kt:223-226`; `SettingsDataStore.kt:102-130` | Dữ liệu mới (cờ bật/tắt + từ khóa) không nhạy cảm, không đụng cookie/Manifest/WebView. `customMarkers` so khớp bằng `contains` (không biên dịch regex từ input người dùng) → không có ReDoS. JSON hỏng được parse phòng thủ (TC-13). |
| S6 External Resilience (TTS) | PASS | `[SRC]` `TtsService.kt:336-337`, `TtsManager.kt:333` | `finalCutIndex.coerceAtLeast(1)` + `play()` tự return khi rỗng → không làm câm/crash TTS. |
| Domain (làm sạch nội dung / TTS) | FAIL | `[SRC]` `TextFormatHelper.kt:109-127`, `TtsManager.kt:316-331` | Dương tính giả F-01, F-02; ánh xạ chỉ số F-03. |

#### Adversarial Timelines

```text
Cơ chế S3-1 (Đồng thời): hai thao tác cấu hình liên tiếp trên cùng key STORY_TTS_END_SKIP_CONFIGS
T1: User bấm AddStoryTtsCustomMarker("A") → coroutine 1 vào dataStore.edit | T2: User bấm ngay AddStoryTtsCustomMarker("B") → coroutine 2 chờ edit | T3: DataStore tuần tự hóa edit; coroutine 2 đọc prefs đã có "A" rồi updateStoryConfigInJson thêm "B"
Kết cục: JSON chứa cả A và B, miễn là handler dùng transform trên prefs hiện hành (như plan §3 Cơ chế 1) → AN TOÀN
```

```text
Cơ chế S3-2 (TOCTOU – khôi phục backup khi Reader đang mở)
T1: ReaderViewModel đã nạp storyTtsEndSkipConfig một lần trong loadDefaultSettings (ReaderViewModel.kt:339-410) | T2: User import backup ở Settings ghi đè STORY_TTS_END_SKIP_CONFIGS | T3: Reader vẫn dùng bản trong bộ nhớ; lần ghi tiếp theo từ Reader dùng transform trên prefs hiện hành nên không xóa dữ liệu vừa khôi phục
Kết cục: Cấu hình hiển thị cũ cho tới khi mở lại Reader (giống hành vi autoFormat hiện tại), không mất dữ liệu → AN TOÀN
```

```text
Cơ chế S4/S5-1 (TOCTOU – đổi cấu hình khi đang phát rồi nhấn giữ đoạn bị cắt)
T1: Chương 10 đoạn, TtsService giữ 8 đoạn (0..7), đang phát | T2: User tắt công tắc tổng → reprocessCurrentChapter bỏ qua setContent vì isPlaying (ReaderViewModel.kt:559) nhưng state.ttsSkippedParagraphCount = 0 | T3: User nhấn giữ đoạn 9 → điều kiện 9 >= 10 - 0 sai → seekAndPlay(9) → TtsService bỏ qua vì 9 ∉ indices (TtsService.kt:468)
Kết cục: Thao tác người dùng không có tác dụng, không thông báo → LỖI (MAJOR, F-04)
```

```text
Cơ chế Domain-1 (Dương tính giả dấu chuyển cảnh)
T1: Chương 40 đoạn, autoFormat = false, đoạn 31 là "***" chuyển cảnh, 32..39 là cảnh kết | T2: filterTtsParagraphs: scanStart = 30, Nhóm B khớp index 31 | T3: ttsContent = take(31)
Kết cục: TTS bỏ 9 đoạn truyện thật và tự chuyển chương → LỖI (MAJOR, F-01)
```

```text
Cơ chế Vòng đời (auto-advance nền với danh sách đã cắt)
T1: TtsService đọc xong đoạn finalCutIndex-1 khi tắt màn hình | T2: onDone thấy currentIndex == paragraphs.size-1 → isPlaying=false + startAutoAdvanceBuffering (TtsService.kt:235-247) | T3: observeTtsForAutoAdvance dùng totalParagraphs của service (ReaderViewModel.kt:423-431) → autoNextChapter → setContentForAutoAdvance + play
Kết cục: Chuyển chương dựa trên kích thước danh sách thực tế của service, không phụ thuộc state.paragraphs → AN TOÀN
```

#### Commands Executed (trích từ `evidence.md`)

- `### [CMD] cmd.exe /d /c gradlew.bat compileDebugKotlin` — `Exit: 0` — `BUILD SUCCESSFUL in 8s` (baseline trước khi triển khai).
- `### [CMD] cmd.exe /d /c gradlew.bat ktlintCheck` — `Exit: 0` — `BUILD SUCCESSFUL in 970ms`.
- `### [CMD] cmd.exe /d /c gradlew.bat testDebugUnitTest` — `Exit: 0` — `BUILD SUCCESSFUL in 1s` (`34 actionable tasks: 34 up-to-date`).
- `### [CMD] git status --short` — `Exit: 0` — plan là file untracked `?? docs/plans/2026-11-02-tts-skip-author-note-implementation-plan.md`; các file `[MODIFY]` của plan này chưa bị sửa.
- UNVERIFIED (đề xuất chạy sau khi triển khai): `.\gradlew.bat testDebugUnitTest --tests "com.personal.apptruyen.tts.TtsAuthorNoteSkipHelperTest"`.

#### Các Tấn Công Đã Thử (Attempted Attack Vectors)

1. **Lệch chỉ số highlight UI ↔ TTS khi cắt đuôi**: thất bại — highlight dùng `index == ttsState.currentParagraph` (`[SRC]` `ReaderScreen.kt:183-186, 679`) và `take(n)` chỉ bỏ phần đuôi; `splitIntoParagraphs` áp lại lên `joinToString("\n\n")` của các phần tử đã tách cho cùng danh sách (đoạn ≤500 giữ nguyên; đoạn đã chunk không còn ranh giới `\n\s*\n`) (`[SRC]` `TtsManager.kt:303-333`).
2. **Auto-advance kích hoạt sai khi nạp lại nội dung đầy đủ lúc nhấn giữ**: thất bại — `setContent` gọi `stop()` đặt `currentParagraph = 0`, với tổng >1 thì `atLastParagraph` sai (`[SRC]` `TtsService.kt:294-310, 357-366`; `ReaderViewModel.kt:423-428`).
3. **Thứ tự nạp nội dung rồi seek khi service chưa bind**: thất bại — `pendingContent` được áp dụng trước `pendingSeekAndPlayIndex` (`[SRC]` `TtsManager.kt:109-127`).

#### Kết luận

Còn 4 lỗi `[MAJOR]` (F-01, F-02, F-03, F-04) và S4 ở trạng thái FAIL. Planner cần ra Revision 2 xử lý các lỗi trên kèm TC âm tương ứng.

[CHANGES_REQUESTED]

### Audit Run 2

- **Reviewer**: Claude Code CLI (Claude Opus 5.5 — `claude-opus-5-5`)
- **Ngày**: 2026-11-02
- **Đối tượng**: Technical Plan Revision 2

#### Kiểm Chứng Lỗi Cũ

Audit Run 1 kết luận CHANGES_REQUESTED. Từng lỗi được kiểm lại trên mã nguồn thật (không kế thừa kết luận cũ). Code tính năng chưa được viết, nên "ĐÃ SỬA" nghĩa là giả định trong bản sửa của plan khớp với code hiện tại.

| Mã | Trạng thái | Bằng chứng trên code thật | Ghi chú |
| :--- | :---: | :--- | :--- |
| F-01 | ĐÃ SỬA | `[SRC]` `TtsManager.kt:308-312` (tách theo `\n\s*\n`, không lọc ký tự → `***`/`---` vẫn là một đoạn khi `autoFormat = false`) | Nhóm B giờ chỉ cắt khi có lời tác giả trong khoảng `<= 2` đoạn phía sau hoặc ở đoạn cuối; A2 chỉ cắt khi là hậu tố. TC-02b, TC-03b là TC âm đúng yêu cầu. Còn mâu thuẫn nhỏ giữa §1 và §3.2 (xem N-03). |
| F-02 | SỬA MỘT PHẦN | `[SRC]` `TextFormatHelper.kt:110-114` (thoại gạch đầu dòng `-`, `–`, `—`) | Guard thoại đã phủ gạch đầu dòng và `「」`/`『』`/`«»`; đã bỏ `thêm canh`, `đạo hữu`, `lão bản`, `đại gia`. Nhưng tập "từ khóa ngữ cảnh" cho `canh N` lại gồm các từ thông dụng (`tối nay`, `hôm nay`, `ngày mai`, `mọi người`, `các bạn`) → câu cổ trang vẫn bị khớp (xem N-01). |
| F-03 | ĐÃ SỬA | `[SRC]` `TextFormatHelper.kt:16, 61` (xóa chuỗi cùng một ký tự lặp `>= 3`), `TextFormatHelper.kt:122-127` (tách đoạn > 5 câu), `TtsManager.kt:316-331` (tách > 500 ký tự), `ReaderViewModel.kt:504-523` (thứ tự format → thay chữ → tách) | Thuật toán neo nội dung (`normalizeForAnchor`, không tìm thấy thì trả `null` = không cắt) đi theo hướng an toàn và kiểm được bằng TC-04. Regex nhận diện đường kẻ thô chưa khớp chính xác regex nhiễu (xem N-03, MINOR). |
| F-04 | ĐÃ SỬA | `[SRC]` `ReaderViewModel.kt:195` (`ttsSeekAndPlay` hiện chỉ ủy quyền), `ReaderViewModel.kt:559-561` (chỉ `setContent` khi không phát/tạm dừng), `TtsService.kt:467-468` (bỏ qua index ngoài phạm vi), `TtsManager.kt:152-162, 109-127` (`pendingContent` áp dụng trước `pendingSeekAndPlayIndex`) | `appliedTtsParagraphCount` chỉ cập nhật tại 3 điểm gọi `setContent`/`setContentForAutoAdvance`; Grep xác nhận đây là toàn bộ nơi gọi trong `app/src/main` (`ReaderViewModel.kt:560, 676, 678`). `minOf(serviceTotal, applied)` an toàn khi `TtsManager.state` cập nhật trễ. §1 mục 3 đã sửa câu "đang nghỉ (`!isPlaying && !isPaused`)" khớp code. Còn 1 edge nhỏ khi nạp lại (xem N-04). |
| F-05 | ĐÃ SỬA | `[SRC]` `TextReplacementRepository.kt:9-10`, `PokemonRepository.kt:5-6` (`data/` đã import `util/`); `SettingsDataStore.kt:102-130`; `BackupRepository.kt:560-564` (khôi phục trong `dataStore.edit`, nên đọc `prefs[STORY_TTS_END_SKIP_CONFIGS]` từ `MutablePreferences` để gộp là hợp lệ) | Đã chọn rõ ngữ nghĩa gộp (bản sao lưu ưu tiên) và đặt helper ở `util/`. |
| F-06 | ĐÃ SỬA | `[SRC]` không có code; TC-13 + `sanitizeCustomMarkers` ở cả 3 tầng (JSON, khớp, UI) | — |
| F-07 | ĐÃ SỬA | `[SRC]` `ReaderViewModelTest.kt:213-215` (verify chuỗi chính xác `state.content`) | TC-15 khóa `ttsContent === processedContent` khi không cắt. |
| F-08 | ĐÃ SỬA | — (chỉ là nội dung TC) | TC-01 nay dùng index 6 + 7 → giữ `0..5`, nhất quán. |
| F-09 | SỬA MỘT PHẦN | `[SRC]` `.agents/rules/01-coding.md:105-113` (ViewModel tối đa 450, `util/` tối đa 450, "> 1 domain" thì tách; file đã vượt ngưỡng thì không tự tách nếu không có plan) | Plan đã gom logic vào helper. Ước lượng "~42 dòng" cho `ReaderViewModel.kt` (5 intent + 5 handler + 3 trường state + nạp setting + 3 điểm cập nhật `appliedTtsParagraphCount` + nhánh nạp lại trong `ttsSeekAndPlay`) khó đạt; vẫn là MINOR. |

#### Phát Hiện Mới (Fresh Findings & Regression Check)

**N-01 `[MAJOR]` — Nhóm D: điều kiện "ngữ cảnh" cho `canh 1..5` / `đệ nhất..ngũ canh` dùng các từ thông dụng nên vẫn cắt nhầm lời kể cổ trang (bản sửa F-02 chưa đủ).**
- Plan §1 Nhóm D liệt kê từ khóa ngữ cảnh: `chương`, `cập nhật`, `tối nay`, `hôm nay`, `ngày mai`, `lên sóng`, `nguyệt phiếu`, `đề cử`, `đặt mua`, `độc giả`, `mọi người`, `các bạn`. Năm từ `tối nay`, `hôm nay`, `ngày mai`, `mọi người`, `các bạn` xuất hiện tự nhiên cùng giờ canh trong lời kể: *"Hắn quyết định canh 3 tối nay sẽ lẻn vào phủ Thành chủ."*, *"Canh 2 ngày mai, mọi người tập trung ở cổng thành."* Lời kể không nằm trong ngoặc nên guard thoại / `stripInlineQuotedSpeech` không bảo vệ. Đoạn nằm trong vùng đáy → bị coi là điểm cắt và TTS bỏ toàn bộ phần còn lại của chương rồi tự chuyển chương.
- Plan cũng chưa nói rõ phạm vi "đi kèm" (cùng đoạn? cách bao nhiêu ký tự?).
- TC-07 chỉ có `"Đến canh 3, hắn lặng lẽ rời phủ."` (không chứa từ ngữ cảnh) nên không lộ lỗi.
- **Yêu cầu**: chỉ giữ từ ngữ cảnh đặc thù của việc đăng chương (`chương`, `cập nhật`, `lên sóng`, `nguyệt phiếu`, `đề cử`, `đặt mua`, `độc giả`), bỏ `tối nay`, `hôm nay`, `ngày mai`, `mọi người`, `các bạn`; nêu rõ phạm vi (cùng đoạn, ví dụ cách `canh N` không quá ~30 ký tự). Thêm TC âm với 2 câu ví dụ trên. TC-06 (`"Canh 2 sẽ cập nhật lúc 10h tối nay..."`) vẫn đạt nhờ `cập nhật`.

**N-02 `[MAJOR]` — Nhóm C / Nhóm D vẫn theo kiểu "khớp đầu tiên trong vùng đáy → cắt tới hết chương" mà không có ràng buộc hậu tố như Nhóm A2, nên cắt nhầm cảnh cuối ở các thể loại phổ biến.**
- Revision 2 thêm ràng buộc hậu tố cho A2 và B, nhưng một đoạn khớp C/D ở bất kỳ vị trí nào trong vùng đáy (tối đa 12 đoạn) vẫn là điểm cắt dù phía sau còn nhiều đoạn truyện thường. Phản ví dụ cụ thể, đều là lời kể (không ngoặc):
  - Thể loại *hệ thống*: *"Hệ thống thông báo: hôm nay cập nhật nhiệm vụ mới, phần thưởng gấp đôi."* → khớp D `hôm nay cập nhật`.
  - Thể loại *đô thị*: *"Nhân viên cúi đầu cảm ơn quý khách đã đặt mua."* → khớp C (`cảm ơn` + `đặt mua`).
  - Thể loại *tác giả mạng / văn ngu* (nhân vật chính viết truyện): *"Hắn đăng chương mới, khu bình luận đầy độc giả cầu nguyệt phiếu, cảm ơn độc giả..."* → khớp C và D.
- Trên `ReaderScreen` vẫn hiển thị đầy đủ (không mất dữ liệu), nhưng khi nghe nền thì TTS lặng lẽ bỏ tối đa 11 đoạn cảnh kết rồi tự chuyển chương. Đây đúng là rủi ro plan xếp **Cao** ở §9 dòng 1, và control hiện tại không phủ.
- **Yêu cầu**: áp dụng cho C/D ràng buộc hậu tố cùng kiểu với A2: đoạn khớp C/D ở `i` chỉ là điểm cắt nếu mọi đoạn `(i + 1) until total` đều khớp A1/A2/B/C/D/`customMarkers`, **hoặc** chỉ còn tối đa 1 đoạn ngắn (`<= 200` ký tự, `!isDialogueParagraph`) chưa khớp. Bỏ sót (TTS đọc lời tác giả) là hành vi hiện tại và an toàn hơn cắt nhầm. Thêm TC âm: C/D ở index 15 của chương 20 đoạn rồi 4 đoạn truyện thường → giữ đủ 20 đoạn; giữ TC dương cho chuỗi lời tác giả nhiều đoạn liên tiếp (C + D + A1).

**N-03 `[MINOR]` — Mâu thuẫn nội tại của Nhóm B và regex đường kẻ thô chưa khớp `SPECIAL_CHARS_NOISE_REGEX`.**
- §1 Nhóm B điều kiện (2): "`i == total - 1` **hoặc ngay trước đoạn đã xác định bị cắt**"; §3.2 và §6 Bước 1 chỉ có `i == total - 1`. Cần chốt một định nghĩa (gợi ý: giữ cả hai, vì đường kẻ đứng ngay trước điểm cắt nên được đưa vào phần cắt).
- `findRawSeparatorCutIndex` dùng `^[*=~_+]{3,}$`, còn regex nhiễu thật là `([*~^=+_%$#@&|/<>{\[\]\\])\1{2,}` (`[SRC]` `TextFormatHelper.kt:16`), chỉ xóa chuỗi **cùng một ký tự** lặp lại và gồm cả `#`, `^`, `/`, `|`... Ví dụ `*=*=*` không bị xóa (vẫn còn trong `splitParagraphs`) nhưng vẫn khớp nhánh neo; còn `###` bị xóa nhưng nhánh neo không nhận ra. Cả hai trường hợp đều chỉ dẫn đến bỏ sót hoặc cùng vị trí cắt, không phải cắt nhầm. Đề nghị dùng `^([*~^=+_%$#@&|/<>{\[\]\\])\1{2,}$` để khớp đúng regex nhiễu. `* * *` (có khoảng trắng) không được nhận diện là đường kẻ, nghiêng về an toàn.

**N-04 `[MINOR]` — Nạp lại nội dung khi nhấn giữ lúc đang phát có thể kích hoạt `autoNextChapter()` nhầm nếu `appliedTtsParagraphCount == 1`.**
- `TtsService.setContent` gọi `stop()` trước (`[SRC]` `TtsService.kt:298`, `357-366`), phát ra trạng thái trung gian `isPlaying = false, isPaused = false, currentParagraph = 0` với `totalParagraphs` **cũ**. `TtsManager` thu state trên `Dispatchers.IO` (`[SRC]` `AppModule.kt:42`, `TtsManager.kt:79-84`), nên có thể nhận đúng giá trị trung gian này. `observeTtsForAutoAdvance` (`[SRC]` `ReaderViewModel.kt:423-430`) với `totalParagraphs == 1` thấy `atLastParagraph = 0 >= 0` và `justStopped` → chuyển sang chương sau thay vì phát đoạn được nhấn giữ.
- Chỉ xảy ra với chương bị cắt còn đúng 1 đoạn (chương ngắn 2–4 đoạn có lời tác giả), nên là MINOR. Đề nghị dùng cờ `private var isReloadingTtsForSeek` để bỏ qua auto-advance trong khoảng nạp lại, hoặc ghi rõ là rủi ro chấp nhận; thêm TC với chương 2 đoạn (`applied = 1`).

**N-05 `[MINOR]` — Sai tên/giả định nhỏ trong plan.**
- TC-19 dùng `JumpToParagraph(5)`, nhưng `ReaderIntent` không có intent này (`[SRC]` `ReaderViewModel.kt:46-147`). Nhấn giữ đi qua `onSeekAndPlay = { viewModel.ttsSeekAndPlay(it) }` (`[SRC]` `ReaderScreen.kt:319`), nên test phải gọi `viewModel.ttsSeekAndPlay(5)`.
- Phác thảo §5 gắn `@Immutable` (Compose) cho `StoryTtsEndSkipConfig` trong `util/`, trong khi `util/` hiện không import `androidx.compose` (Grep `^import androidx.compose` trong `util/` không có kết quả). Nên bỏ annotation (các trường đã ổn định nhờ `ImmutableList`) hoặc ghi rõ lý do.
- `TtsAuthorNoteSkipHelper.kt` gồm 2 domain (nhận diện văn bản + lưu JSON); ước lượng ~280 dòng khó đủ cho 4 nhóm mẫu + neo + guard thoại + 5 hàm JSON. Đề nghị tách `StoryTtsEndSkipConfigJson.kt` theo `01-coding.md:110` nếu vượt ~300 dòng.

**N-06 `[MINOR]` — Tiền tố A1 không có dấu phân cách vẫn cắt vô điều kiện.** `Tác giả nói`, `Lời tác giả`, `Tác giả nhắn`, `P.S` được khớp như tiền tố mà không bắt buộc `:`/`-`/ngoặc phía sau. Với truyện có nhân vật là nhà văn, câu kể *"Tác giả nói gì thì độc giả cũng chẳng quan tâm."* ở vùng đáy sẽ cắt tới hết chương. Đề nghị: các tiền tố A1 dạng cụm từ yêu cầu theo sau là `:`, `：`, `-`, `–`, `)` hoặc nằm trong ngoặc mở đầu; thêm TC âm.

#### Mental Simulation Matrix (S1–S6 + Domain)

| Kịch bản | Kết quả | Bằng chứng | Chi tiết |
| :--- | :---: | :--- | :--- |
| S1 Cold-start & Build | PASS | `[CMD]` `cmd.exe /d /c gradlew.bat compileDebugKotlin` Exit 0 | Không thêm dependency, không đụng `build.gradle.kts`/ProGuard. `org.json` + `java.text.Normalizer` có sẵn; `data/` → `util/` đã có tiền lệ (`TextReplacementRepository.kt:9`). Helper là `object` nên không cần Hilt binding. |
| S2 Lifecycle & Teardown | PASS | `[SRC]` `ReaderViewModel.kt:536-538, 588-590` | Dùng lại `reprocessJob`/`loadChapterJob` trong `viewModelScope`; không có tài nguyên mới. |
| S3 Database & Temporal | PASS | `[SRC]` `SettingsDataStore.kt:102-130`, `BackupRepository.kt:223-226, 560-564`; `[ADV]` bên dưới | Không đổi Room. 2 key mới có default; export qua `prefs.asMap()`; restore gộp trong cùng transaction `edit`. |
| S4 Cross-Task State Flow | PASS | `[SRC]` `ReaderViewModel.kt:195, 559-561, 676-678`, `TtsService.kt:294-310, 467-468`, `ReaderViewModelTest.kt:100-109` | `appliedTtsParagraphCount` + `minOf(serviceTotal, applied)` xử lý được kịch bản F-04. Mock `ttsManager.state` mặc định `TtsState()` (`totalParagraphs = 0`) → nhánh `applied` dùng được trong test. Edge N-04 và tên intent N-05 là MINOR. |
| S5 Security & Privacy | PASS | `[SRC]` `BackupRepository.kt:223-226`, `SettingsDataStore.kt:123-125` | Dữ liệu mới không nhạy cảm; `customMarkers` so khớp bằng `contains` (không biên dịch regex từ input người dùng) → không có ReDoS; JSON hỏng → `emptyMap()`. |
| S6 External Resilience (TTS) | PASS | `[SRC]` `TtsService.kt:336-337`, `TtsManager.kt:307, 333` | `coerceAtLeast(1)` + `play()` tự return khi rỗng. |
| Domain (làm sạch nội dung / TTS) | FAIL | `[SRC]` `TextFormatHelper.kt:16, 110-114`; plan §1 Nhóm C/D | N-01, N-02: còn dương tính giả trong lời kể không ngoặc. |

#### Adversarial Timelines

```text
Cơ chế S3-1 (Đồng thời): khôi phục backup trong lúc Reader thêm customMarker
T1: Reader gửi AddStoryTtsCustomMarker("A") → coroutine vào dataStore.edit, updateStoryConfigInJson trên prefs hiện hành | T2: BackupRepository.importBackup gọi dataStore.edit (BackupRepository.kt:560) → bị DataStore tuần tự hóa sau T1 | T3: restoreSettingFromBackup gộp prefs[STORY_TTS_END_SKIP_CONFIGS] (đã có "A") với bản backup, backup ưu tiên khi trùng storyId
Kết cục: Không hỏng JSON; nếu backup có cùng storyId thì "A" bị thay bằng cấu hình backup (đúng ngữ nghĩa "bản sao lưu ưu tiên") → AN TOÀN
```

```text
Cơ chế S4/S5-1 (TOCTOU – nhấn giữ đoạn bị cắt sau khi đổi cấu hình lúc đang phát) — kiểm lại F-04
T1: Chương 10 đoạn, setContent(8 đoạn), applied = 8, đang phát | T2: Tắt công tắc → reprocess bỏ qua setContent (ReaderViewModel.kt:559), applied giữ 8, badge = 10 - 8 = 2 | T3: Nhấn giữ đoạn 9 → effective = minOf(8, 8) = 8 → 9 >= 8 → setContent(state.content) (10 đoạn), applied = 10 → seekAndPlay(9) hợp lệ (TtsService.kt:468)
Kết cục: Phát đúng đoạn 9 → AN TOÀN
```

```text
Cơ chế S4-2 (Đồng thời – trạng thái trung gian của stop() khi nạp lại) — N-04
T1: Chương 2 đoạn, đoạn 1 bị cắt, applied = 1, đang phát đoạn 0 | T2: Nhấn giữ đoạn 1 → setContent → stop() phát {isPlaying=false, isPaused=false, currentParagraph=0, totalParagraphs=1} (TtsService.kt:357-366) trước khi cập nhật totalParagraphs=2 | T3: Collector trên Dispatchers.IO (AppModule.kt:42) nhận giá trị trung gian → observeTtsForAutoAdvance: prevPlaying && justStopped && 0 >= 0 → autoNextChapter()
Kết cục: Có thể nhảy sang chương sau thay vì phát đoạn 1 → LỖI (MINOR, N-04; phụ thuộc thời điểm thu state)
```

```text
Cơ chế Domain-1 (Dương tính giả Nhóm D trong lời kể thể loại hệ thống) — N-02
T1: Chương 20 đoạn, autoFormat = true, đoạn 15 là "Hệ thống thông báo: hôm nay cập nhật nhiệm vụ mới." (lời kể, không ngoặc), 16..19 là cảnh làm nhiệm vụ | T2: filterTtsParagraphs: scanStart = 15, đoạn 15 khớp D `hôm nay cập nhật`, không có ràng buộc hậu tố | T3: ttsContent = take(15), TTS đọc xong đoạn 14 → onDone ở đoạn cuối (TtsService.kt:240-247) → autoNextChapter
Kết cục: TTS bỏ 5 đoạn truyện thật và tự chuyển chương → LỖI (MAJOR, N-02)
```

```text
Cơ chế Vòng đời (auto-advance nền với danh sách đã cắt)
T1: TtsService đọc xong đoạn finalCutIndex-1 khi tắt màn hình | T2: onDone thấy currentIndex == paragraphs.size-1 → isPlaying=false + startAutoAdvanceBuffering (TtsService.kt:240-247) | T3: observeTtsForAutoAdvance dùng totalParagraphs của service (ReaderViewModel.kt:423-430) → loadChapter(autoPlay=true) → setContentForAutoAdvance(ttsContent) + applied cập nhật + play()
Kết cục: Chuyển chương liền mạch → AN TOÀN
```

#### Commands Executed (trích từ `evidence.md`)

- `### [CMD] cmd.exe /d /c gradlew.bat compileDebugKotlin` — `Exit: 0` — `BUILD SUCCESSFUL in 4s` (`8 actionable tasks: 8 up-to-date`, baseline trước khi triển khai).
- `### [CMD] cmd.exe /d /c gradlew.bat ktlintCheck` — `Exit: 0` — `BUILD SUCCESSFUL in 804ms`.
- `### [CMD] cmd.exe /d /c gradlew.bat testDebugUnitTest` — `Exit: 0` — `BUILD SUCCESSFUL in 1s` (`34 actionable tasks: 34 up-to-date`).
- `### [CMD] git status --short` — `Exit: 0` — plan là file untracked `?? docs/plans/2026-11-02-tts-skip-author-note-implementation-plan.md`; không file `[MODIFY]` nào của plan này bị sửa (các file đã sửa thuộc plan `show-downloaded-chapter-count`).
- UNVERIFIED (đề xuất chạy sau khi triển khai): `.\gradlew.bat testDebugUnitTest --tests "com.personal.apptruyen.util.TtsAuthorNoteSkipHelperTest" --tests "com.personal.apptruyen.ui.reader.ReaderViewModelTest" --tests "com.personal.apptruyen.ui.settings.SettingsViewModelTest"`.

#### Các Tấn Công Đã Thử (Attempted Attack Vectors)

1. **Lệch chỉ số khi nạp lại đầy đủ bằng `state.content`**: thất bại — `state.paragraphs` = `splitIntoParagraphs(content)` (`[SRC]` `ReaderViewModel.kt:518-523`), và `TtsService.setContent` tách lại cùng chuỗi bằng cùng hàm (`[SRC]` `TtsService.kt:299`) → chỉ số khớp 1–1.
2. **`TtsManager.state` cập nhật trễ làm `effectiveLoadedCount` quá lớn**: thất bại — `appliedTtsParagraphCount` gán đồng bộ tại chỗ gọi `setContent`, còn `minOf` chọn giá trị nhỏ hơn. Trễ chỉ có thể gây nạp lại thừa (vô hại), không gây seek ra ngoài phạm vi (`[SRC]` `TtsManager.kt:79-84, 152-162`).
3. **Service chưa bind khi nhấn giữ**: thất bại — `setContent` lưu `pendingContent`, `seekAndPlay` gọi `ensureServiceStartedAndBound()`, và khi kết nối thì nội dung được áp dụng trước seek (`[SRC]` `TtsManager.kt:109-127, 239-246`).

#### Kết luận

Đã kiểm lại lỗi cũ: F-01, F-03, F-04, F-05, F-06, F-07, F-08 ĐÃ SỬA; F-02 và F-09 SỬA MỘT PHẦN. Còn 2 lỗi `[MAJOR]` mới (N-01: từ ngữ cảnh của `canh N` quá rộng; N-02: Nhóm C/D thiếu ràng buộc hậu tố) khiến Domain FAIL. Các kịch bản S1–S5 đều PASS. Planner cần ra Revision 3 xử lý N-01, N-02 kèm TC âm tương ứng; nên xử lý luôn N-03..N-06 (MINOR).

[CHANGES_REQUESTED]

### Audit Run 3

- **Reviewer**: Claude Code CLI (Claude Opus 5.5 — `claude-opus-5-5`)
- **Ngày**: 2026-11-02
- **Đối tượng**: Technical Plan Revision 3

#### Kiểm Chứng Lỗi Cũ

Audit Run 1 và Audit Run 2 đều kết luận CHANGES_REQUESTED. Code tính năng chưa được viết (`git status --short` không có file `[MODIFY]`/`[NEW]` nào của plan này), nên `ĐÃ SỬA` nghĩa là giả định trong bản sửa của plan khớp với code hiện tại, kiểm lại trên source ở lượt này.

| Mã | Trạng thái | Bằng chứng trên code thật | Ghi chú |
| :--- | :---: | :--- | :--- |
| F-01 | ĐÃ SỬA | `[SRC]` `TtsManager.kt:308-312` (tách theo `\n\s*\n`, không lọc ký tự → `***` còn nguyên khi `autoFormat = false`) | Nhóm B chỉ cắt khi có lời tác giả hợp lệ trong `j - i <= 2` hoặc `i == total - 1` / `i == cutIndex - 1`; A2 chịu ràng buộc hậu tố. TC-02b, TC-03b giữ nguyên. |
| F-02 | ĐÃ SỬA | `[SRC]` `TextFormatHelper.kt:110-114` | Guard thoại phủ gạch đầu dòng + `「」『』«»`; tập ngữ cảnh của `canh N` đã bỏ 5 từ thông dụng (xem N-01). Còn một vector dương tính giả khác của Nhóm D, ghi riêng ở R3-01. |
| F-03 | ĐÃ SỬA | `[SRC]` `TextFormatHelper.kt:16, 61, 122-127`; `ReaderViewModel.kt:504-523` | Neo nội dung; regex đường kẻ thô nay trùng regex nhiễu thật. `normalizeForAnchor` chỉ giữ token chữ/số nên các thay đổi khoảng trắng/dấu câu của `formatChapter` (bước 4–7) không làm lệch khóa neo. |
| F-04 | ĐÃ SỬA | `[SRC]` `ReaderViewModel.kt:195, 559-561, 676-678`; `TtsService.kt:467-468`; Grep `\.setContent(ForAutoAdvance)?\(` trong `app/src/main/java` | Chỉ có 3 điểm gọi trong `ReaderViewModel` (560, 676, 678) → `appliedTtsParagraphCount` cập nhật đủ. |
| F-05 | ĐÃ SỬA | `[SRC]` `SettingsDataStore.kt:102-130`; `BackupRepository.kt:560-563` (`restoreSettingFromBackup` chạy trong `dataStore.edit`, đọc được `prefs[...]` để gộp) | — |
| F-06 | ĐÃ SỬA | — (không có code cũ); TC-13 | `sanitizeCustomMarkers` ở 3 tầng. |
| F-07 | ĐÃ SỬA | `[SRC]` `ReaderViewModelTest.kt:213-215` | TC-15 khóa `ttsContent === processedContent`. |
| F-08 | ĐÃ SỬA | — (nội dung TC) | TC-01 index 6, 7 → giữ `0..5`. |
| F-09 | SỬA MỘT PHẦN | `[SRC]` `.agents/rules/01-coding.md:108, 110, 113`; Grep đếm dòng: `ReaderViewModel.kt` 1270, `ReaderScreen.kt` 794, `ReaderSettingsPanel.kt` 535 | Plan nay ghi rõ miễn trừ theo `01-coding.md:113` và ước lượng ~70–80 dòng (hợp lý hơn). `TtsAuthorNoteSkipHelper.kt` vẫn gộp 2 domain (nhận diện văn bản + JSON) trái với gợi ý tách ở `01-coding.md:110`; MINOR. |
| N-01 | ĐÃ SỬA | — (chưa có code); plan §1 Nhóm D, TC-07(2) | Tập ngữ cảnh chỉ còn từ đặc thù đăng chương, phạm vi `{0,30}?` trong cùng đoạn; TC âm có đủ 2 câu ví dụ. |
| N-02 | ĐÃ SỬA | — (chưa có code); plan §3.2, TC-05b, TC-07(4) | `isValidTailSuffixFrom` áp dụng cho A2/C/D. Lưu ý: ràng buộc này không bảo vệ được đoạn cuối cùng của chương (hậu tố rỗng luôn hợp lệ) — xem R3-01. |
| N-03 | ĐÃ SỬA | `[SRC]` `TextFormatHelper.kt:16` | Regex `^([*~^=+_%$#@&|/<>{\[\]\\])\1{2,}$` khớp đúng tập ký tự của `SPECIAL_CHARS_NOISE_REGEX`; §1, §3.2, §6 đã thống nhất 2 điều kiện của Nhóm B. |
| N-04 | ĐÃ SỬA | `[SRC]` `ReaderViewModel.kt:417-436`; `TtsService.kt:294-310, 357-366, 467-479`; `TtsManager.kt:79-84` | Xem Adversarial Timeline S4-2 bên dưới: cờ `isReloadingTtsForSeek` chặn được trạng thái trung gian của `stop()`, và luôn được xóa vì trạng thái cuối sau `seekAndPlay` là `isPlaying = true, totalParagraphs = N >= applied = N`. |
| N-05 | ĐÃ SỬA | `[SRC]` `ReaderViewModel.kt:195` (`ttsSeekAndPlay` là hàm public), `ReaderScreen.kt:319` | TC-19 dùng `viewModel.ttsSeekAndPlay`; đã bỏ `@Immutable` khỏi model ở `util/`. |
| N-06 | ĐÃ SỬA | — (chưa có code); plan §1 Nhóm A1, TC-02a | Cụm từ A1 bắt buộc dấu phân cách / ngoặc. |

#### Phát Hiện Mới (Fresh Findings & Regression Check)

**R3-01 `[MAJOR]` — Các mẫu Nhóm D bắt đầu bằng `cầu …` khớp vào cụm `yêu cầu` / `thỉnh cầu` / `khẩn cầu` / `nhu cầu` trong lời kể, và ràng buộc hậu tố không bảo vệ đoạn cuối chương.**
- Plan §1 Nhóm D dùng ranh giới từ `(?<![\p{L}\p{N}])…(?![\p{L}\p{N}])` cho `cầu đặt mua`, `cầu bình luận`, `cầu chia sẻ`, `cầu chương`, `cầu sưu tầm`, `cầu phiếu`, `cầu đề cử`… Trong tiếng Việt, `cầu` là âm tiết thứ hai của `yêu cầu` / `thỉnh cầu` / `khẩn cầu` / `nhu cầu`; ký tự trước `c` là khoảng trắng nên lookbehind luôn đạt. Ví dụ lời kể (không ngoặc, nên guard thoại và `stripInlineQuotedSpeech` không có tác dụng):
  - *"Lão giả yêu cầu chia sẻ một nửa số linh thạch."* → khớp `cầu chia sẻ`.
  - *"Hệ thống yêu cầu bình luận về nhiệm vụ vừa hoàn thành."* → khớp `cầu bình luận`.
  - *"Khách hàng yêu cầu đặt mua thêm mười thanh kiếm."* → khớp `cầu đặt mua` (trong khi plan đã cố ý loại `đặt mua` trần khỏi Nhóm C vì đa nghĩa).
  - *"Hắn nhận được yêu cầu chương trình huấn luyện mới."* → khớp `cầu chương` (lookahead sau `chương` là khoảng trắng).
- `isValidTailSuffixFrom(i)` chỉ xét các đoạn `(i + 1) until total`. Với `i == total - 1` hậu tố rỗng → luôn hợp lệ; với `i == total - 2` chỉ cần đoạn cuối ngắn `<= 200` ký tự và không phải thoại. Câu kết chương / cliffhanger thường chính là 1–2 đoạn cuối, nên TTS lặng lẽ bỏ cảnh kết rồi tự chuyển chương (`[SRC]` `ReaderViewModel.kt:423-431`, `TtsService.kt:240-247`). Cùng loại rủi ro mà §9 xếp mức **Cao** và Audit Run 2 đã coi là MAJOR (N-01).
- TC-07 hiện không có câu nào chứa `yêu cầu …`, nên lỗi không lộ.
- **Yêu cầu**: (a) với mọi mẫu bắt đầu bằng `cầu`, thêm lookbehind loại trừ âm tiết đứng trước, ví dụ `(?<!(?:yêu|thỉnh|khẩn|nhu|khất|mong|cần)\s)` (Java regex hỗ trợ lookbehind độ dài hữu hạn), hoặc chỉ khớp `cầu …` khi đứng đầu đoạn / sau dấu câu `[,.!?:;~]`; (b) bổ sung TC âm vào TC-07 với 3–4 câu trên **đặt ở đoạn cuối cùng của chương** (`index = total - 1`) và khẳng định `filterTtsParagraphs` giữ đủ số đoạn; giữ TC-06 dương (`"Cuối tháng rồi, cầu nguyệt phiếu, cầu phiếu đề cử, cầu đặt mua!"` vẫn khớp vì `cầu` đứng sau dấu phẩy/khoảng trắng mà không có `yêu`/`thỉnh`… phía trước).

**R3-02 `[MINOR]` — Kiểu trả về của `processRawChapterContent` chưa được đặc tả.** Code hiện trả `Pair<String, ImmutableList<String>>` (`[SRC]` `ReaderViewModel.kt:495-525`), được destructure ở 2 nơi (`ReaderViewModel.kt:542, 640`). Plan Bước 4 dùng `processedChapter.ttsContent`, `.ttsParagraphCount`, `.ttsSkippedParagraphCount`, `.paragraphs`, trong khi sketch §5 chỉ định nghĩa `TtsFilteredChapterResult(ttsContent, ttsParagraphs, skippedParagraphCount)`. Cần ghi rõ kiểu wrapper mới (ví dụ `private data class ProcessedChapter(content, paragraphs, ttsContent, ttsParagraphCount, ttsSkippedParagraphCount)`), các tham số mới (`globalSkipEnabled`, `storyConfig`) và cách dựng `textReplacementTransform = { TextReplacementHelper.applyAllReplacementItems(it, textReplace, globalCustom, storyReplace, storyCustom) }` cho nhánh neo.

**R3-03 `[MINOR]` — `SwitchRow` không tồn tại.** Grep `Switch\(|SwitchRow` trong `SettingsScreen.kt` chỉ thấy `Row` + `Switch(` viết inline (`[SRC]` `SettingsScreen.kt:185, 240, 268`); không có composable `SwitchRow`. Mục TTS hiện chỉ có 2 `SettingsSliderItem` (`SettingsScreen.kt:462-486`). Cần theo mẫu inline hiện có (ước lượng +20–25 dòng thay vì +9), không tạo helper mới ngoài phạm vi.

**R3-04 `[MINOR]` — Cấu hình riêng từng truyện trong `STORY_TTS_END_SKIP_CONFIGS` không bao giờ được dọn khi xóa truyện.** Per-story replacements hiện nằm ở Room (`[SRC]` `ReaderViewModel.kt:371-377`), còn plan lưu map JSON trong DataStore nên mục của truyện đã xóa sẽ còn mãi (và đi theo backup). Dữ liệu nhỏ, không hỏng chức năng; đề nghị ghi rõ là rủi ro chấp nhận hoặc chỉ lưu khi `enabled || skipLastParagraphs > 0 || customMarkers.isNotEmpty()` (xóa key khi cấu hình về mặc định).

**R3-05 `[MINOR]` — Nhóm A1 cắt ngay không qua ràng buộc hậu tố.** `Tiểu kịch trường:` / `Phiên ngoại nhỏ:` là nội dung truyện phụ mà người nghe có thể muốn nghe, và câu kể kiểu *"Tác giả nói: “Ta sẽ không viết nữa.”"* (nhân vật là nhà văn) vẫn khớp A1 vì có `:`. Không chặn plan vì UI vẫn hiển thị và có công tắc tổng; đề nghị cân nhắc chuyển 3 tiền tố `Tiểu kịch trường`, `Kịch trường nhỏ`, `Phiên ngoại nhỏ` sang nhóm có ràng buộc hậu tố.

#### Mental Simulation Matrix (S1–S6 + Domain)

| Kịch bản | Kết quả | Bằng chứng | Chi tiết |
| :--- | :---: | :--- | :--- |
| S1 Cold-start & Build | PASS | `[CMD]` `cmd.exe /d /c gradlew.bat compileDebugKotlin` Exit 0 | Không thêm dependency, không sửa `build.gradle.kts`/ProGuard. Helper là `object` ở `util/` → không cần Hilt binding. `java.text.Normalizer`, `org.json` có sẵn. |
| S2 Lifecycle & Teardown | PASS | `[SRC]` `ReaderViewModel.kt:536-538, 588-590` | Dùng lại `reprocessJob`/`loadChapterJob` trong `viewModelScope`; không có tài nguyên mới. |
| S3 Database & Temporal | PASS | `[SRC]` `SettingsDataStore.kt:102-130`, `BackupRepository.kt:224-226, 560-563` | Không đổi Room. 2 key mới có default; export qua `prefs.asMap()`; restore gộp trong cùng `edit`. Rác cấu hình khi xóa truyện: R3-04 (MINOR). |
| S4 Cross-Task State Flow | PASS | `[SRC]` `ReaderViewModel.kt:195, 417-436, 502, 559-561, 676-678`; `TtsService.kt:294-310, 357-366, 467-479`; `TtsManager.kt:79-84, 152-162, 239-246` | `appliedTtsParagraphCount` + `isReloadingTtsForSeek` xử lý được F-04/N-04 (timeline bên dưới). Đổi kiểu trả về của `processRawChapterContent` chỉ ảnh hưởng 2 call site nội bộ (R3-02). Constructor `ReaderViewModel` không đổi. |
| S5 Security & Privacy | PASS | `[SRC]` `BackupRepository.kt:224-226`, `SettingsDataStore.kt:123-125` | Dữ liệu mới không nhạy cảm; `customMarkers` so khớp bằng `contains` (không biên dịch regex từ input người dùng) → không có ReDoS; JSON hỏng → `emptyMap()`. |
| S6 External Resilience (TTS) | PASS | `[SRC]` `TtsService.kt:336-337`, `TtsManager.kt:307, 333` | `finalCutIndex.coerceAtLeast(1)`; `play()` tự return khi rỗng. `splitIntoParagraphs` lũy đẳng trên `joinToString("\n\n")` của chính kết quả (đoạn đã trim, chunk ≤ 500 hoặc 1 câu đơn) → chỉ số khớp. |
| Domain (làm sạch nội dung / TTS) | FAIL | `[SRC]` `ReaderViewModel.kt:423-431`, `TtsService.kt:240-247`; plan §1 Nhóm D | R3-01: `yêu cầu …` khớp Nhóm D, đoạn cuối chương không được ràng buộc hậu tố bảo vệ. |

#### Adversarial Timelines

```text
Cơ chế S3-1 (Đồng thời): khôi phục backup trong lúc Reader thêm customMarker
T1: Reader gửi AddStoryTtsCustomMarker("A") → dataStore.edit, updateStoryConfigInJson trên prefs hiện hành | T2: BackupRepository.importBackup gọi dataStore.edit (BackupRepository.kt:560) → DataStore tuần tự hóa sau T1 | T3: restoreSettingFromBackup gộp prefs[STORY_TTS_END_SKIP_CONFIGS] (đã có "A") với bản backup, backup ưu tiên khi trùng storyId
Kết cục: JSON không hỏng; ReaderState vẫn giữ bản trong bộ nhớ tới lần mở Reader sau (giống autoFormat hiện tại) → AN TOÀN
```

```text
Cơ chế S4-2 (Đồng thời – trạng thái trung gian của stop() khi nạp lại để seek) — kiểm lại N-04
T1: Chương 2 đoạn, applied = 1, service đang phát đoạn 0 (VM prevPlaying = true) | T2: ttsSeekAndPlay(1) trên Main: 1 >= minOf(1, 1) → isReloadingTtsForSeek = true, applied = 2, svc.setContent → stop() phát {isPlaying=false, current=0, total=1} rồi {total=2}; svc.seekAndPlay(1) phát {isPlaying=true, current=1, total=2} (TtsService.kt:298-308, 361-366, 473) | T3a: Collector IO (TtsManager.kt:81-82) chuyển giá trị trung gian → VM thấy justStopped && atLast nhưng cờ = true → bỏ qua, rồi xóa cờ. T3b: Giá trị trung gian bị conflate → VM chỉ thấy {isPlaying=true, total=2 >= applied=2} → xóa cờ
Kết cục: Không gọi autoNextChapter nhầm; cờ luôn được xóa vì trạng thái cuối của StateFlow luôn được giao → AN TOÀN
```

```text
Cơ chế S4/S5-1 (TOCTOU – đổi cấu hình khi đang tạm dừng rồi nhấn giữ)
T1: Chương 10 đoạn, applied = 8, isPaused = true | T2: Tắt công tắc → reprocess bỏ qua setContent (ReaderViewModel.kt:559), badge = 10 - 8 = 2 | T3: Nhấn giữ đoạn 9 → 9 >= 8 → isReloadingTtsForSeek = isPlaying = false, setContent(state.content) → stop(): prevPlaying = false nên justStopped = false → seekAndPlay(9) hợp lệ
Kết cục: Phát đúng đoạn 9, không nhảy chương → AN TOÀN
```

```text
Cơ chế Domain-1 (Dương tính giả Nhóm D ở đoạn cuối chương) — R3-01
T1: Chương 30 đoạn, đoạn 29 (cuối) là lời kể "Lão giả yêu cầu chia sẻ một nửa số linh thạch." | T2: filterTtsParagraphs: scanStart = 22, đoạn 29 khớp D `cầu chia sẻ`; isValidTailSuffixFrom(29) xét hậu tố rỗng → true; không phải thoại | T3: ttsContent = take(29); TTS đọc xong đoạn 28 → onDone ở đoạn cuối của danh sách (TtsService.kt:240-247) → autoNextChapter (ReaderViewModel.kt:428-430)
Kết cục: TTS bỏ câu kết chương rồi tự chuyển chương → LỖI (MAJOR, R3-01)
```

```text
Cơ chế Vòng đời (auto-advance nền với danh sách đã cắt)
T1: TtsService đọc xong đoạn finalCutIndex-1 khi tắt màn hình | T2: onDone → isPlaying=false + startAutoAdvanceBuffering (TtsService.kt:240-247) | T3: observeTtsForAutoAdvance (cờ = false sau loadChapter) → autoNextChapter → loadChapter(autoPlay=true) → setContentForAutoAdvance(ttsContent) + applied cập nhật + play()
Kết cục: Chuyển chương liền mạch → AN TOÀN
```

#### Commands Executed (trích từ `evidence.md`)

- `### [CMD] cmd.exe /d /c gradlew.bat compileDebugKotlin` — `Exit: 0` — `BUILD SUCCESSFUL in 5s` (`8 actionable tasks: 8 up-to-date`, baseline trước khi triển khai).
- `### [CMD] cmd.exe /d /c gradlew.bat ktlintCheck` — `Exit: 0` — `BUILD SUCCESSFUL in 938ms`.
- `### [CMD] cmd.exe /d /c gradlew.bat testDebugUnitTest` — `Exit: 0` — `BUILD SUCCESSFUL in 2s` (`34 actionable tasks: 34 up-to-date`).
- `### [CMD] git status --short` — `Exit: 0` — plan là file untracked `?? docs/plans/2026-11-02-tts-skip-author-note-implementation-plan.md`; các file đã sửa thuộc plan `show-downloaded-chapter-count`, không có file nào của plan này.
- UNVERIFIED (đề xuất chạy sau khi triển khai): `.\gradlew.bat testDebugUnitTest --tests "com.personal.apptruyen.util.TtsAuthorNoteSkipHelperTest" --tests "com.personal.apptruyen.ui.reader.ReaderViewModelTest" --tests "com.personal.apptruyen.ui.settings.SettingsViewModelTest"`.

#### Các Tấn Công Đã Thử (Attempted Attack Vectors)

1. **Cờ `isReloadingTtsForSeek` kẹt ở `true` làm mất auto-advance thật**: thất bại — sau khi nạp lại, `seekAndPlay(index)` luôn chạy vì `index < state.paragraphs.size == splitIntoParagraphs(state.content).size` (`[SRC]` `ReaderViewModel.kt:518-523`, `TtsService.kt:299, 468`), trạng thái cuối `{isPlaying=true, total=N}` thỏa `total >= applied` nên cờ được xóa.
2. **Lệch chỉ số TTS ↔ UI khi nối lại `ttsParagraphs`**: thất bại — `splitIntoParagraphs` trim từng đoạn và mỗi chunk hoặc ≤ 500 ký tự hoặc là một câu đơn không chứa ranh giới câu, nên tách lại `joinToString("\n\n")` cho cùng danh sách (`[SRC]` `TtsManager.kt:308-333`).
3. **Nhánh neo `autoFormat` lệch do bước chèn xuống dòng của `formatChapter`**: thất bại — bước 6–7 chỉ chèn `\n` đơn (không phải ranh giới đoạn `\n\s*\n`) và `normalizeForAnchor` bỏ mọi ký tự ngoài chữ/số (`[SRC]` `TextFormatHelper.kt:86, 97, 27`).

#### Kết luận

Đã kiểm lại lỗi cũ: F-01..F-08 và N-01..N-06 ĐÃ SỬA; F-09 SỬA MỘT PHẦN (MINOR). S1–S5 đều PASS. Còn 1 lỗi `[MAJOR]` mới (R3-01: mẫu `cầu …` của Nhóm D khớp `yêu cầu …` trong lời kể và đoạn cuối chương không được ràng buộc hậu tố bảo vệ) khiến Domain FAIL. Planner cần ra Revision 4 thêm lookbehind loại trừ cho các mẫu `cầu …` kèm TC âm đặt ở đoạn cuối chương; nên xử lý luôn R3-02..R3-05 (MINOR).

[CHANGES_REQUESTED]

### Audit Run 4

- **Reviewer**: Claude Code CLI (Claude Opus 5.5 — `claude-opus-5-5`)
- **Ngày**: 2026-11-02
- **Đối tượng**: Technical Plan Revision 4

#### Kiểm Chứng Lỗi Cũ

Audit Run 1, 2, 3 đều kết luận CHANGES_REQUESTED. Code tính năng chưa được viết (`### [CMD] git status --short` chỉ có file của plan `show-downloaded-chapter-count` và 2 file plan untracked), nên `ĐÃ SỬA` nghĩa là giả định trong bản sửa của plan khớp với code hiện tại, đã kiểm lại trên source ở lượt này.

| Mã | Trạng thái | Bằng chứng trên code thật | Ghi chú |
| :--- | :---: | :--- | :--- |
| F-01 | ĐÃ SỬA | `[SRC]` `TtsManager.kt:308-312` (tách theo `\n\s*\n`, không lọc ký tự → `***` còn là một đoạn khi `autoFormat = false`) | Nhóm B chỉ cắt khi có lời tác giả hợp lệ trong `j - i <= 2` hoặc `i == total - 1` / `i == cutIndex - 1`; TC-03b giữ. |
| F-02 | ĐÃ SỬA | `[SRC]` `TextFormatHelper.kt:110-114` | Guard thoại phủ gạch đầu dòng + `「」『』«»`; tập ngữ cảnh `canh N` chỉ còn từ đặc thù đăng chương. |
| F-03 | ĐÃ SỬA | `[SRC]` `TextFormatHelper.kt:16, 61, 86, 97, 122-127`; `ReaderViewModel.kt:504-523` | Neo nội dung theo token chữ/số; bước 6–7 của `formatChapter` chỉ chèn `\n` đơn nên không tạo ranh giới đoạn mới. |
| F-04 | ĐÃ SỬA | `[SRC]` `ReaderViewModel.kt:195, 559-561, 676-678`; `TtsService.kt:467-468`; `TtsManager.kt:152-162, 239-246` | 3 điểm gọi `setContent`/`setContentForAutoAdvance` là toàn bộ nơi gọi; `minOf(serviceTotal, applied)` an toàn khi state trễ. |
| F-05 | ĐÃ SỬA | `[SRC]` `SettingsDataStore.kt:102-130`; `BackupRepository.kt:224-226, 560-564` | Restore chạy trong `dataStore.edit`, đọc được `prefs[STORY_TTS_END_SKIP_CONFIGS]` để gộp. |
| F-06 | ĐÃ SỬA | — (không có code cũ); TC-13 | Xem R4-02 về `distinct()` phân biệt hoa thường. |
| F-07 | ĐÃ SỬA | `[SRC]` `ReaderViewModelTest.kt:213-215` | TC-15 khóa `ttsContent === processedContent`. |
| F-08 | ĐÃ SỬA | — (nội dung TC) | TC-01 index 6, 7 → giữ `0..5`. |
| F-09 | SỬA MỘT PHẦN | `[SRC]` `.agents/rules/01-coding.md:110, 113` | Miễn trừ cho `ReaderViewModel.kt`/`ReaderScreen.kt` đã ghi rõ. `TtsAuthorNoteSkipHelper.kt` vẫn gộp 2 domain (nhận diện văn bản + JSON) trái gợi ý tách ở `01-coding.md:110`; ước lượng 310–350 dòng vẫn dưới trần 450. MINOR. |
| N-01 | ĐÃ SỬA | — (chưa có code); plan §1 Nhóm D, TC-07(2) | — |
| N-02 | ĐÃ SỬA | — (chưa có code); plan §3.2, TC-05b, TC-07(5) | Ràng buộc hậu tố cho A2/C/D. Đoạn cuối chương vẫn không có hậu tố bảo vệ — xem R4-01. |
| N-03 | ĐÃ SỬA | `[SRC]` `TextFormatHelper.kt:16` | Regex đường kẻ thô khớp tập ký tự của `SPECIAL_CHARS_NOISE_REGEX`. |
| N-04 | ĐÃ SỬA | `[SRC]` `TtsService.kt:298-308, 357-366, 467-479`; `ReaderViewModel.kt:417-436` | Cờ `isReloadingTtsForSeek` chặn trạng thái trung gian của `stop()` ở nhánh seek. Cùng loại race ở nhánh chuyển chương thủ công chưa được phủ — xem R4-03. |
| N-05 | ĐÃ SỬA | `[SRC]` `ReaderViewModel.kt:195`; `ReaderScreen.kt:319` | — |
| N-06 | ĐÃ SỬA | — (chưa có code); TC-02a | — |
| R3-01 | ĐÃ SỬA | `[SRC]` `ReaderViewModel.kt:423-431`, `TtsService.kt:240-248` (đường ảnh hưởng: cắt đoạn cuối → onDone → auto-advance) | Đã bỏ `cầu chia sẻ`/`cầu bình luận`/`cầu chương`/`cầu hoa tươi`; mọi mẫu `cầu …` có lookbehind loại trừ `yêu|thỉnh|khẩn|nhu|…` (lookbehind độ dài hữu hạn được cả JDK regex lẫn ICU regex trên Android hỗ trợ). Kiểm tay 5 câu TC-07(4) sau `lowercase(Locale.ROOT)`: không câu nào khớp; TC-06 `"Cuối tháng rồi, cầu nguyệt phiếu, …"` vẫn khớp vì trước `cầu` là `", "`. Còn kẽ hở khoảng trắng kép / NBSP — xem R4-04. |
| R3-02 | ĐÃ SỬA | `[SRC]` `ReaderViewModel.kt:495-525, 542, 640` | `ProcessedChapterData(content, paragraphs, ttsContent, ttsParagraphCount, ttsSkippedParagraphCount)` + tham số `globalSkipEnabled`, `storyConfig`, `textReplacementTransform` đã đặc tả ở §5 và Bước 4; thay 2 chỗ destructure `Pair` hiện có. |
| R3-03 | ĐÃ SỬA | `[SRC]` `SettingsScreen.kt:224-244` (mẫu `Row` + `Column(weight)` + `Switch` inline), `SettingsScreen.kt:462-486` (mục TTS kết thúc ở slider cao độ dòng 478-485) | Vị trí chèn và mẫu UI khớp code. |
| R3-04 | ĐÃ SỬA | `[SRC]` `BackupRepository.kt:224-226` (export toàn bộ `prefs.asMap()`) | Chọn phương án prune entry về mặc định. Entry của truyện đã xóa mà còn cấu hình khác mặc định vẫn tồn tại; dữ liệu nhỏ, chấp nhận được. |
| R3-05 | ĐÃ SỬA | — (chưa có code); plan §1 A1/A2, TC-01, TC-02a | `Tiểu kịch trường`/`Kịch trường nhỏ`/`Phiên ngoại nhỏ` chuyển sang A2 (có ràng buộc hậu tố); A1 từ chối khi sau dấu phân cách là ngoặc thoại. |

#### Phát Hiện Mới (Fresh Findings & Regression Check)

**R4-01 `[MINOR]` — Đoạn cuối chương (hậu tố rỗng) vẫn chỉ được bảo vệ bởi độ đặc thù của từng mẫu; vài mẫu Nhóm D không bắt đầu bằng `cầu` còn đa nghĩa trong lời kể.**
- `isValidTailSuffixFrom(total - 1)` luôn đúng, nên với đoạn cuối chương, mọi mẫu C/D đều là điểm cắt. Bản sửa R3-01 chỉ chặn các mẫu `cầu …`. Các mẫu còn lại vẫn có thể khớp lời kể: `xin một vé` (*"Cô ra ga xin một vé tàu về quê."* — truyện đô thị), `nhớ bình chọn` (*"Người dẫn chương trình nhắc khán giả nhớ bình chọn cho đội đỏ."* — văn ngu/giải trí), Nhóm C với nhân vật là nhà văn (*"Hắn thầm cảm ơn những độc giả đã theo dõi mình suốt năm năm."*).
- Ảnh hưởng: TTS bỏ 1 câu kết rồi auto-advance (`[SRC]` `TtsService.kt:240-248`, `ReaderViewModel.kt:423-431`); UI vẫn hiển thị, có công tắc tổng và badge số đoạn đã cắt, và tần suất thấp hơn nhiều so với `yêu cầu …` của R3-01 → MINOR.
- **Đề nghị**: `xin một vé` → yêu cầu đi kèm `phiếu`/`nguyệt phiếu`/`đề cử` trong cùng đoạn (giống điều kiện ngữ cảnh của `canh N`), hoặc bỏ khỏi Nhóm D; thêm 2 câu trên vào TC-07 ở `index = total - 1`.

**R4-02 `[MINOR]` — `sanitizeCustomMarkers` mâu thuẫn với TC-13.** Công thức ở §1 dòng 36, §3.3 và Bước 1 là `.map { it.trim() }.filter { it.length >= 2 }.distinct()`; `distinct()` phân biệt hoa thường nên với đầu vào TC-13 kết quả là `["Bạch Ngọc Sách", "bạch ngọc sách"]`, trong khi TC-13 kỳ vọng `["Bạch Ngọc Sách"]`. Cần chốt `distinctBy { Normalizer.normalize(it, NFC).lowercase(Locale.ROOT) }` (giữ bản xuất hiện đầu tiên) để Bước 1 và TC-13 nhất quán; tương tự cho kiểm tra trùng ở dialog `"Thêm"` và `RemoveStoryTtsCustomMarker`.

**R4-03 `[MINOR]` — Race trạng thái trung gian ở nhánh chuyển chương thủ công khi đang phát, xảy ra thường hơn khi chương bị cắt còn 1 đoạn.**
- `nextChapter`/`prevChapter`/chọn chương khi đang phát gọi `loadChapter(autoPlay = wasActive)` (`[SRC]` `ReaderViewModel.kt:778-788, 850-860, 1164-1168`) → `setContentForAutoAdvance` phát `{isPlaying = false, isPaused = false, currentParagraph = 0, totalParagraphs = ttsParagraphCount}` (`[SRC]` `TtsService.kt:317-334`) rồi mới `play()` (`[SRC]` `ReaderViewModel.kt:676-684`). Collector chạy trên luồng IO (`[SRC]` `TtsManager.kt:79-84`) có thể giao giá trị trung gian; với `prevPlaying = true` và `totalParagraphs == 1`, `observeTtsForAutoAdvance` thấy `justStopped && atLastParagraph` (`[SRC]` `ReaderViewModel.kt:423-430`) → `autoNextChapter()` bỏ qua cả chương vừa chọn.
- Lỗi này đã tồn tại với chương thật sự chỉ có 1 đoạn, nhưng plan làm `ttsParagraphCount == 1` phổ biến hơn (chương 2–4 đoạn có lời tác giả; `skipLastParagraphs` tới 5 với chương ≤ 6 đoạn), và Bước 4 còn đặt `isReloadingTtsForSeek = false` trong `loadChapter`. Phụ thuộc thời điểm → MINOR.
- **Đề nghị**: đổi tên cờ thành `isReloadingTtsContent`, đặt `true` trong `loadChapter` khi `autoPlay && (isPlaying || isPaused)` trước `setContentForAutoAdvance`, dùng cùng quy tắc xóa (`isPlaying && totalParagraphs >= appliedTtsParagraphCount`); thêm TC: đang phát chương 1, gọi `nextChapter()` sang chương 2 có `ttsParagraphCount = 1` → không gọi `getChapterContent` cho chương 3.

**R4-04 `[MINOR]` — Lookbehind một ký tự `\s` và `\bcanh` phụ thuộc engine regex.**
- `(?<!(?:yêu|…)\s)` chỉ loại trừ đúng 1 ký tự khoảng trắng: `"yêu  cầu đặt mua"` (2 khoảng trắng) vẫn khớp. NBSP chỉ được thay ở `[SRC]` `SsTruyenScraper.kt:698`; `TextFormatHelper` không gộp khoảng trắng kép (`[SRC]` `TextFormatHelper.kt:63-65` chỉ xóa khoảng trắng trước dấu câu).
- Unit test chạy trên JDK (`\s`, `\b` mặc định ASCII), còn thiết bị dùng ICU (`\s` gồm `\p{Z}`), nên kết quả có thể khác giữa test và thiết bị với NBSP.
- **Đề nghị**: chuẩn hóa `[\s ]+` → `" "` trong bước chuẩn hóa của helper (cùng chỗ NFC + lowercase) trước khi khớp mẫu, và dùng `(?<![\p{L}\p{N}])canh` thay cho `\bcanh` cho thống nhất với các mẫu khác; thêm 1 TC với `"yêu cầu đặt mua"`.

**R4-05 `[MINOR]` — Quy tắc cắt của `customMarkers` chưa chốt.** §1 coi `customMarkers` là thành phần của hậu tố hợp lệ và của điều kiện Nhóm B (“khớp A2 / C / D / `customMarkers` và thỏa `isValidTailSuffixFrom(j)`”), nhưng không nói một đoạn khớp `customMarkers` ở `i` có cần `isValidTailSuffixFrom(i)` hay cắt ngay như A1. TC-12 không mô tả đoạn `index = 7`, nên kết quả “giữ 6 đoạn” phụ thuộc lựa chọn này. Đề nghị ghi rõ (gợi ý: cắt ngay như A1 vì người dùng tự nhập marker cho đúng truyện đó) và mô tả đoạn `index = 7` trong TC-12.

#### Mental Simulation Matrix (S1–S6 + Domain)

| Kịch bản | Kết quả | Bằng chứng | Chi tiết |
| :--- | :---: | :--- | :--- |
| S1 Cold-start & Build | PASS | `[CMD]` `cmd.exe /d /c gradlew.bat compileDebugKotlin` Exit 0 | Không thêm dependency, không sửa `build.gradle.kts`/ProGuard/Room. Helper là `object` ở `util/` → không cần Hilt binding. `java.text.Normalizer`, `org.json`, lookbehind độ dài hữu hạn có trên `minSdk 26`. |
| S2 Lifecycle & Teardown | PASS | `[SRC]` `ReaderViewModel.kt:536-538, 588-590` | Dùng lại `reprocessJob`/`loadChapterJob` trong `viewModelScope`; không có tài nguyên mới. |
| S3 Database & Temporal | PASS | `[SRC]` `SettingsDataStore.kt:102-130`; `BackupRepository.kt:224-226, 560-564`; `[ADV]` bên dưới | Không đổi Room. 2 key mới có default; export qua `prefs.asMap()` (`value.toString()` của chuỗi JSON giữ nguyên nội dung); restore gộp trong cùng `edit`. |
| S4 Cross-Task State Flow | PASS | `[SRC]` `ReaderViewModel.kt:195, 417-436, 495-566, 640-684`; `TtsService.kt:294-334, 357-366, 467-479`; `TtsManager.kt:79-131, 152-174, 239-246` | `appliedTtsParagraphCount` + `isReloadingTtsForSeek` xử lý F-04/N-04. Race ở nhánh chuyển chương thủ công (R4-03) là MINOR, có sẵn trước plan. Constructor `ReaderViewModel` không đổi. |
| S5 Security & Privacy | PASS | `[SRC]` `BackupRepository.kt:224-226`; `SettingsDataStore.kt:123-125` | Dữ liệu mới không nhạy cảm; `customMarkers` so khớp bằng `contains` (không biên dịch regex từ input) → không có ReDoS; JSON hỏng → `emptyMap()`. |
| S6 External Resilience (TTS) | PASS | `[SRC]` `TtsService.kt:336-337`; `TtsManager.kt:303-334` | `finalCutIndex.coerceAtLeast(1)`; `play()` return khi rỗng. `splitIntoParagraphs` tách lại `joinToString("\n\n")` của chính kết quả cho cùng danh sách (chunk đã trim, ≤ 500 hoặc 1 câu). |
| Domain (làm sạch nội dung / TTS) | PASS | `[SRC]` `TextFormatHelper.kt:16, 61-65, 86-97, 110-114`; plan §1 | Dương tính giả `yêu cầu …` đã chặn. Còn R4-01, R4-04 (MINOR) ở đoạn cuối chương; UI không mất dữ liệu, có công tắc tổng. |

#### Adversarial Timelines

```text
Cơ chế S3-1 (Đồng thời): hai AddStoryTtsCustomMarker liên tiếp + khôi phục backup
T1: Reader gửi AddStoryTtsCustomMarker("A") → dataStore.edit, updateStoryConfigInJson trên prefs hiện hành | T2: Reader gửi AddStoryTtsCustomMarker("B") và BackupRepository.importBackup gọi dataStore.edit (BackupRepository.kt:560) → DataStore tuần tự hóa | T3: mỗi edit đọc prefs đã gồm kết quả edit trước; restore gộp, backup ưu tiên khi trùng storyId
Kết cục: JSON không hỏng, không mất marker ngoài ngữ nghĩa "backup ưu tiên" → AN TOÀN
```

```text
Cơ chế S4-1 (TOCTOU – nhấn giữ đoạn bị cắt sau khi đổi cấu hình lúc tạm dừng)
T1: Chương 10 đoạn, applied = 8, isPaused = true | T2: Tắt công tắc → reprocess bỏ qua setContent (ReaderViewModel.kt:559), badge = 10 - 8 = 2 | T3: ttsSeekAndPlay(9): 9 >= minOf(8, 8) → cờ = isPlaying = false, applied = 10, setContent(state.content) → stop() với prevPlaying = false nên justStopped = false → seekAndPlay(9) hợp lệ (TtsService.kt:468)
Kết cục: Phát đúng đoạn 9 → AN TOÀN
```

```text
Cơ chế S4-2 (Đồng thời – trạng thái trung gian khi nạp lại để seek, chương 2 đoạn)
T1: applied = 1, đang phát đoạn 0 | T2: ttsSeekAndPlay(1): cờ = true, applied = 2, setContent → {isPlaying=false, current=0, total=1} rồi {total=2}; seekAndPlay(1) → {isPlaying=true, current=1, total=2} (TtsService.kt:298-308, 361-366, 473) | T3: Collector IO giao hoặc conflate giá trị trung gian; nếu giao thì cờ = true chặn autoNextChapter; trạng thái cuối {isPlaying=true, total=2 >= 2} xóa cờ
Kết cục: Không nhảy chương nhầm → AN TOÀN
```

```text
Cơ chế S4-3 (Đồng thời – chuyển chương thủ công khi đang phát) — R4-03
T1: Đang phát chương 1 (prevPlaying = true); chương 2 có 3 đoạn, 2 đoạn cuối là lời tác giả → ttsParagraphCount = 1 | T2: nextChapter() → loadChapter(autoPlay = true) → setContentForAutoAdvance phát {isPlaying=false, current=0, total=1} (TtsService.kt:324-331), ngay sau đó play() (ReaderViewModel.kt:676-684) | T3: Nếu collector IO (TtsManager.kt:81-82) giao giá trị trung gian → justStopped && 0 >= 0 → autoNextChapter() → loadChapter(3)
Kết cục: Có thể bỏ qua chương 2 → LỖI (MINOR, R4-03; phụ thuộc thời điểm, có sẵn với chương 1 đoạn)
```

```text
Cơ chế Domain-1 (Dương tính giả ở đoạn cuối chương) — kiểm lại R3-01, R4-01
T1: Chương 30 đoạn, đoạn 29 là "Khách hàng yêu cầu đặt mua thêm mười thanh kiếm." | T2: Sau NFC + lowercase, "cầu đặt mua" có "yêu " đứng trước → lookbehind loại trừ; Nhóm C không còn "đặt mua" trần → không khớp | T3: Giữ 30/30 đoạn. Biến thể "Cô ra ga xin một vé tàu về quê." → khớp D "xin một vé", hậu tố rỗng → cắt đoạn 29
Kết cục: Câu "yêu cầu …" AN TOÀN; câu "xin một vé …" bị bỏ khỏi TTS → LỖI (MINOR, R4-01)
```

```text
Cơ chế Vòng đời (auto-advance nền với danh sách đã cắt)
T1: TtsService đọc xong đoạn finalCutIndex-1 khi tắt màn hình | T2: onDone → isPlaying=false + startAutoAdvanceBuffering (TtsService.kt:240-247); prevPlaying chuyển false | T3: autoNextChapter → loadChapter(autoPlay=true) → setContentForAutoAdvance(ttsContent) (prevPlaying = false nên không có justStopped giả) + applied cập nhật + play()
Kết cục: Chuyển chương liền mạch → AN TOÀN
```

#### Commands Executed (trích từ `evidence.md`)

- `### [CMD] cmd.exe /d /c gradlew.bat compileDebugKotlin` — `Exit: 0` — `BUILD SUCCESSFUL in 4s` (`8 actionable tasks: 8 up-to-date`, baseline trước khi triển khai).
- `### [CMD] cmd.exe /d /c gradlew.bat ktlintCheck` — `Exit: 0` — `BUILD SUCCESSFUL in 875ms`.
- `### [CMD] cmd.exe /d /c gradlew.bat testDebugUnitTest` — `Exit: 0` — `BUILD SUCCESSFUL in 1s` (`34 actionable tasks: 34 up-to-date`).
- `### [CMD] git status --short` — `Exit: 0` — plan là file untracked `?? docs/plans/2026-11-02-tts-skip-author-note-implementation-plan.md`; các file đã sửa thuộc plan `show-downloaded-chapter-count`, không có file `[MODIFY]`/`[NEW]` nào của plan này.
- UNVERIFIED (đề xuất chạy sau khi triển khai): `.\gradlew.bat testDebugUnitTest --tests "com.personal.apptruyen.util.TtsAuthorNoteSkipHelperTest" --tests "com.personal.apptruyen.ui.reader.ReaderViewModelTest" --tests "com.personal.apptruyen.ui.settings.SettingsViewModelTest"`.

#### Các Tấn Công Đã Thử (Attempted Attack Vectors)

1. **Lookbehind R3-01 chặn nhầm lời tác giả thật**: thất bại — TC-06 `"Cuối tháng rồi, cầu nguyệt phiếu, cầu phiếu đề cử, cầu đặt mua!"` có `", "` trước mỗi `cầu`, không nằm trong danh sách loại trừ; chỉ `"mong cầu …"` bị bỏ sót, nghiêng về an toàn (TTS đọc thừa, không cắt nhầm).
2. **Export/restore làm hỏng chuỗi JSON lồng trong `metadata.json`**: thất bại — export dùng `value.toString()` của chuỗi (`[SRC]` `BackupRepository.kt:224-226`), restore nhận `rawValue` nguyên văn trong `dataStore.edit` (`[SRC]` `BackupRepository.kt:560-564`, `SettingsDataStore.kt:102-130`), và `mergeStoryConfigsJson` parse phòng thủ (JSON hỏng → map rỗng, giữ `existingJson`).
3. **Lệch chỉ số TTS ↔ UI sau khi nối lại `ttsParagraphs`**: thất bại — `splitIntoParagraphs` trim từng đoạn, mỗi chunk ≤ 500 ký tự hoặc là 1 câu không chứa ranh giới `[.!?]\s+` (`[SRC]` `TtsManager.kt:303-334`), nên tách lại cho cùng danh sách; highlight dùng cùng chỉ số (`[SRC]` `ReaderScreen.kt:183-186`).

#### Kết luận

Đã kiểm lại lỗi cũ: F-01..F-08, N-01..N-06, R3-01..R3-05 ĐÃ SỬA; F-09 SỬA MỘT PHẦN (MINOR). S1–S6 và Domain đều PASS. Lượt này chỉ còn lỗi `[MINOR]` (R4-01..R4-05), không chặn plan. Khi triển khai, nên: dùng `distinctBy` chuẩn hóa cho `sanitizeCustomMarkers` (R4-02), mở rộng cờ chống auto-advance nhầm sang `loadChapter` khi đang phát (R4-03), chuẩn hóa khoảng trắng/NBSP trước khi khớp mẫu (R4-04), chốt quy tắc cắt của `customMarkers` (R4-05) và siết `xin một vé` (R4-01), kèm TC tương ứng.

Kết luận: APPROVED

[PLAN_APPROVED]
