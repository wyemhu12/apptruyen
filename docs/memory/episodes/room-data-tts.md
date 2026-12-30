# Episodic Memory — Room, Data & TTS

> Back to [Memory Index](../INDEX.md) | [Verbatim Archive](../archive/lessons-learned-v1-v2.md)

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

