# Kế hoạch triển khai: Điều khiển TTS bằng thao tác nhấn đúp phím âm lượng khi tắt màn hình bỏ túi

> **Trạng thái**: Completed
> **Revision**: 3
> **Ngày tạo**: 2026-11-08
> **Planner**: @planner ([PLANNER_MODEL: gemini-4-argon])

## Technical Plan

### 1. Mục Tiêu (Goal) & Out of Scope (What We're NOT Doing)

- **Mục tiêu (Goal)**:
  - Cung cấp trải nghiệm nghe truyện tiện lợi khi người dùng đút điện thoại vào túi quần và tắt màn hình:
    1. **Nhấn đúp phím Volume Up** (2 lần trong cửa sổ debounce ~450ms) = Nhảy qua chương sau (`skipNext()`).
    2. **Nhấn đúp phím Volume Down** (2 lần trong cửa sổ debounce ~450ms) = Tạm dừng / Phát tiếp TTS (`pause()` / `play()`).
    3. **Nhấn 1 lần đơn lẻ phím Volume Up / Volume Down** = Giữ nguyên chức năng chỉnh âm lượng hệ thống `STREAM_MUSIC` (gọi `AudioManager.adjustStreamVolume` sau khi hết cửa sổ 450ms mà không có lần nhấn thứ hai) để người dùng vẫn điều chỉnh được âm lượng nghe khi tắt màn hình.
    4. **Chống nhận nhầm khi nhấn giữ phím (Hold / Auto-repeat) toàn diện (N1, N2)**: Thiết kế máy trạng thái controller có `holdGuardDelayMs = 80L`, `minPressIntervalMs = 100L`, `isHoldingBurst`:
       - Áp dụng đầy đủ từng nấc âm lượng thực tế của chuỗi giữ phím (không nuốt nấc đầu tiên).
       - Không bao giờ sinh nấc âm lượng "ma" sau khi nhả phím hay khi bật sáng màn hình (`pendingDirection` được làm sạch triệt để).
       - Phân biệt chính xác lần lặp phím đầu tiên ($T_1 \le 450ms$) của thao tác giữ phím với thao tác nhấn đúp thật, tuyệt đối không kích hoạt nhầm chuyển chương hay tạm dừng.
    5. **Phản hồi rung nhẹ (Haptic feedback)**: Rung nhẹ báo hiệu (`VibrationEffect.createPredefined(EFFECT_CLICK)` hoặc tương đương) khi nhận diện thành công thao tác nhấn đúp (best-effort khi thiết bị và cấu hình hệ thống cho phép).
    6. **Công tắc cấu hình trong Cài đặt**: Thêm toggle bật/tắt tính năng trong `SettingsScreen` (mục "Giọng đọc (TTS)"), mặc định BẬT (`true`), lưu trong `SettingsDataStore`, tự động hỗ trợ Backup/Restore.
- **Out of Scope (Những gì KHÔNG làm)**:
  - KHÔNG can thiệp hoặc thay đổi hành vi phím âm lượng khi màn hình đang BẬT (`powerManager.isInteractive == true`). Khi màn hình bật, phím Volume Up/Down chỉnh âm lượng tức thì theo mặc định của Android (0ms delay).
  - KHÔNG can thiệp khi `TtsService` KHÔNG ở trong phiên nghe (trạng thái `Idle` hoặc `Ended` sau khi gọi `stop()`).
  - KHÔNG thêm cử chỉ nhấn 3 lần (triple press) để tránh quá tải bộ giải mã sự kiện phần cứng.
  - KHÔNG can thiệp luồng phát sự kiện `skipNext()` của `TtsService` (vẫn sử dụng `_skipEvent: StateFlow<ChapterSkipEvent>`, hành vi gộp sự kiện nếu nhấn đúp liên tiếp trước khi `ReaderViewModel` kịp tiêu thụ là đồng nhất với nút tai nghe Bluetooth hiện tại).
  - **(N8)**: Khi `MainActivity` / `ReaderViewModel` đã bị hệ điều hành giải phóng (destroy) trong lúc `TtsService` vẫn hoạt động độc lập ở chế độ nền, thao tác nhấn đúp Volume Up vẫn kích hoạt rung phản hồi nhẹ để xác nhận đã tiếp nhận lệnh phím vật lý nhưng không thể chuyển chương do không có UI consumer (hành vi này hoàn toàn đồng nhất với nút Next trên tai nghe Bluetooth hiện tại).
  - KHÔNG đưa toggle vào `ReaderSettingsPanel` (để giữ panel cài đặt khi đọc gọn gàng, chỉ đặt tại `SettingsScreen` mục "Giọng đọc (TTS)").
  - KHÔNG thay đổi Room Database schema (tính năng chỉ sử dụng `SettingsDataStore`).

---

### 2. Pre-Work Reading & Skills Loaded & Applied

- **Tài liệu & mã nguồn đã đọc trước khi soạn kế hoạch**:
  - `AGENTS.md`, `.agents/rules/00-core.md`, `.agents/rules/01-coding.md`, `.agents/rules/02-quality.md`, `.agents/rules/03-ui.md`, `.agents/rules/05-plan-review.md`, `.agents/rules/06-docs.md`.
  - `docs/architecture.md`, `docs/progress.md` (MVP Status & phiên bản hiện tại v3.0.9), `docs/lessons-learned.md` (mục TTS: [SRC] `docs/lessons-learned.md:322-343` về việc tách biệt `isPlaying` và `isPaused`, không gộp chung cờ).
  - Báo cáo kiểm toán [SRC] `docs/plans/2026-11-08-volume-double-press-tts-controls-implementation-plan.md:522-658` (`### Audit Run 1`) và `:659-807` (`### Audit Run 2` của Lead Reviewer).
  - Mã nguồn thật liên quan:
    - [SRC] `app/src/main/java/com/personal/apptruyen/tts/TtsService.kt:41-150, 245-290, 387-422, 620-771` (`MediaSessionService`, `skipNext()`, `play()`, `pause()`, `setupMediaSession()`, `syncPlayerState()`, `handleMediaButtonKeyEvent()`).
    - [SRC] `app/src/main/java/com/personal/apptruyen/tts/TtsPlayer.kt:22-29, 65-79, 117-139, 144-158` (khai báo `SimpleBasePlayer(Looper.getMainLooper())`, `AVAILABLE_COMMANDS`, `getState()`, `updatePlaybackState()`).
    - [SRC] `app/src/main/java/com/personal/apptruyen/tts/TtsPlaybackStateMachine.kt:19-47` (các trạng thái `Idle`, `Playing`, `Paused`, `BufferingAutoAdvance`, `PausedDuringAutoAdvance`, `Ended`).
    - [SRC] `app/src/main/java/com/personal/apptruyen/tts/TtsManager.kt:33-145` (quản lý liên kết service, `skipEvent`, `state`).
    - [SRC] `app/src/main/java/com/personal/apptruyen/ui/reader/ReaderViewModel.kt:194, 548-565` (lắng nghe `ttsManager.skipEvent` để gọi `ReaderIntent.NextChapter`).
    - [SRC] `app/src/main/java/com/personal/apptruyen/di/AppModule.kt:124-126` (`provideSettingsDataStore` cung cấp `DataStore<Preferences>`).
    - [SRC] `app/src/main/java/com/personal/apptruyen/data/local/SettingsDataStore.kt:53-151` (`SettingsKeys`, `restoreSettingFromBackup`).
    - [SRC] `app/src/main/java/com/personal/apptruyen/data/repository/BackupRepository.kt:224, 562` (xuất backup qua `asMap()` và phục hồi qua `restoreSettingFromBackup`).
    - [SRC] `app/src/main/java/com/personal/apptruyen/ui/settings/SettingsViewModel.kt:89-105, 138-160` (`SettingsState`, `dataStore.edit`).
    - [SRC] `app/src/main/java/com/personal/apptruyen/ui/settings/SettingsScreen.kt:460-580` (`SettingsSection(title = "Giọng đọc (TTS)")`).
    - [SRC] `app/src/main/AndroidManifest.xml:5-12, 34` (danh sách quyền, khai báo `TtsService`).
    - [SRC] `app/src/test/java/com/personal/apptruyen/tts/TtsPlaybackStateTest.kt:1-100` (cấu trúc unit test JUnit 5 + coroutines test).

- **Bảng ánh xạ `SKILL.md` đã nạp và áp dụng**:

| Kỹ năng / Quy tắc | Đường dẫn | Quyết định kỹ thuật chịu ảnh hưởng trực tiếp |
|---|---|---|
| `apptruyen-investigate` | `.agents/skills/apptruyen-investigate/SKILL.md` | Khảo sát luồng vòng đời `syncPlayerState()` trong `TtsService.kt:736-771`, xác định điểm neo duy nhất cho `refreshPocketMode()`. |
| `apptruyen-simplify` | `.agents/skills/apptruyen-simplify/SKILL.md` | Tách logic chính sách thành `TtsPocketModePolicy` thuần Kotlin để kiểm thử trọn vẹn 100% không phụ thuộc Android context; phân rã máy trạng thái `TtsVolumeDoublePressController` rõ ràng, tránh cờ dùng chung gây lệnh âm lượng ma. |
| `01-coding.md` & `03-ui.md` | `.agents/rules/01-coding.md`, `03-ui.md` | UI 100% tiếng Việt; dùng `SystemClock.uptimeMillis` tránh lỗi wall-clock (N6); bổ sung 17 unit tests cho controller + 6 unit tests cho policy; xử lý lỗi bắt buộc. |
| `00-core.md` | `.agents/rules/00-core.md` | Tuân thủ Clean Architecture + MVVM/MVI: Service & Player xử lý phần cứng, ViewModel điều phối DataStore, Screen chỉ hiển thị và bắt sự kiện. |

---

### 3. Assumptions & Cross-Task Dependencies

1. **Khả năng đón phím âm lượng khi tắt màn hình qua MediaSession & Media3 SimpleBasePlayer**:
   - [SRC] `TtsPlayer.kt:22-29`: `TtsPlayer` kế thừa `SimpleBasePlayer(Looper.getMainLooper())`. Trong AndroidX Media3 1.11.1, khi `State` của player cấu hình `DeviceInfo(DeviceInfo.PLAYBACK_TYPE_REMOTE)` và công bố `Player.COMMAND_ADJUST_DEVICE_VOLUME_WITH_FLAGS`, framework Android MediaSession sẽ chuyển tiếp các sự kiện phím âm lượng vật lý (`KEYCODE_VOLUME_UP` / `KEYCODE_VOLUME_DOWN`) về player thông qua hai callback `@ForOverride`:
     - `handleIncreaseDeviceVolume(flags: Int): ListenableFuture<*>`
     - `handleDecreaseDeviceVolume(flags: Int): ListenableFuture<*>`
   - Khi màn hình BẬT (`powerManager.isInteractive == true`) hoặc khi tính năng TẮT trong cài đặt, `TtsPlayer` giữ nguyên cấu hình mặc định `DeviceInfo(DeviceInfo.PLAYBACK_TYPE_LOCAL)` hoặc lập tức chuyển tiếp `audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, flags)`, đảm bảo hành vi chỉnh âm lượng thông thường và volume panel hệ thống hoạt động 100% tự nhiên (0ms delay).
2. **Nguồn sự thật duy nhất cho chính sách Pocket Mode (`TtsPocketModePolicy`) (N3)**:
   - [SRC] `TtsPlaybackStateMachine.kt:19-26`: Để triệt tiêu hoàn toàn lỗi mock vòng tròn và đảm bảo kiểm thử được 100% trên JVM Unit Test, toàn bộ logic quyết định được tách thành `TtsPocketModePolicy`:
     ```kotlin
     object TtsPocketModePolicy {
         enum class DoublePressDownAction { PAUSE, PLAY, NONE }

         fun isSessionActive(state: TtsPlaybackStateMachine.State): Boolean =
             state != TtsPlaybackStateMachine.State.Idle && state != TtsPlaybackStateMachine.State.Ended

         fun shouldEnablePocketMode(
             isScreenOff: Boolean,
             isFeatureEnabled: Boolean,
             state: TtsPlaybackStateMachine.State
         ): Boolean = isScreenOff && isFeatureEnabled && isSessionActive(state)

         fun resolveDoublePressDownAction(state: TtsPlaybackStateMachine.State): DoublePressDownAction = when (state) {
             TtsPlaybackStateMachine.State.Playing,
             TtsPlaybackStateMachine.State.BufferingAutoAdvance -> DoublePressDownAction.PAUSE
             TtsPlaybackStateMachine.State.Paused,
             TtsPlaybackStateMachine.State.PausedDuringAutoAdvance -> DoublePressDownAction.PLAY
             TtsPlaybackStateMachine.State.Idle,
             TtsPlaybackStateMachine.State.Ended -> DoublePressDownAction.NONE
         }
     }
     ```
3. **Đồng bộ hóa Pocket Mode tập trung qua `syncPlayerState()` (N3)**:
   - [SRC] `TtsService.kt:736-771`: Mọi chuyển đổi trạng thái phiên nghe (`play()`, `pause()`, `stop()`, `setContent*`, `onDone` chuyển `BufferingAutoAdvance`, `handleAutoAdvanceTimeout()`, `onError()`, `seekAndPlay()`) đều đi qua hàm `syncPlayerState()`.
   - Do đó, `refreshPocketMode()` được gọi tại điểm duy nhất ở **cuối hàm `syncPlayerState()`** (sau khi đã cập nhật `ttsPlayer.updatePlaybackState(...)`).
   - Bên trong `refreshPocketMode()`, **KHÔNG** gọi lại `syncPlayerState()` (để tránh đệ quy lồng nhau). Hàm này chỉ gọi `ttsPlayer.setPocketModeActive(...)` (hàm này tự gọi `invalidateState()` trong `TtsPlayer`).
   - Ngoài `syncPlayerState()`, `refreshPocketMode()` chỉ cần được kích hoạt từ hai sự kiện ngoại cảnh:
     1. `screenStateReceiver` khi nhận `ACTION_SCREEN_OFF` hoặc `ACTION_SCREEN_ON`.
     2. Lắng nghe `dataStore` collector khi cờ `TTS_VOLUME_DOUBLE_PRESS_ENABLED` thay đổi.
4. **Cổng Re-Review bắt buộc cho Nhánh B / Fallback ở Bước 0 Spike (N4, F01, R3)**:
   - Bước 0 là spike thực nghiệm bắt buộc trên thiết bị thật (API 26–30 và API 34–36) nhằm kiểm chứng hành vi định tuyến callback `handleIncrease/DecreaseDeviceVolume` khi tắt màn hình ở 2 trạng thái `Playing` và `Paused`, đồng thời đo chính xác thời gian lặp phím $T_1$ (key repeat timeout) và $T_2$ (key repeat delay).
   - **Kế hoạch hiện tại CHỈ phê duyệt triển khai code cho Nhánh A** (giữ nguyên `playWhenReady = stateMachine.playWhenReady` trong `TtsPlayer`).
   - **Quy tắc cứng (Mandatory Re-Review Gate)**: Nếu kết quả đo Bước 0 cho thấy framework chỉ chuyển phím âm lượng khi `playWhenReady = true` (Nhánh B) hoặc chặn cứng phím khi Paused (Fallback), người triển khai **TUYỆT ĐỐI KHÔNG được tự ý viết code ngay**. BẮT BUỘC phải ghi lại số liệu đo thực nghiệm, phác thảo thiết kế chi tiết vị trí sửa trong `TtsPlayer`/`syncPlayerState()`, đánh giá tác động lên Bluetooth AVRCP / notification / foreground lifecycle, bổ sung Test Contract vào file plan (tạo Revision mới, đặt `Ready for Review`) để Lead Reviewer thẩm duyệt trước khi code!
5. **Quyền rung thiết bị (Vibration Permission)**:
   - [SRC] `AndroidManifest.xml:5-12`: Cần bổ sung `<uses-permission android:name="android.permission.VIBRATE" />` (Protection Level: Normal, cấp tự động khi cài đặt). Rung phản hồi là phụ trợ (best-effort), bọc `try/catch` log `Timber.w`, không làm gián đoạn luồng phát TTS.

---

### 4. Verified Versions Table

| Thư viện / Thành phần | Version hiện tại | Version đề xuất | Latest đã xác minh (2026) | Nguồn URL | Tương thích? |
|---|---|---|---|---|---|
| `androidx.media3:media3-session` | `1.11.1` | `1.11.1` (giữ nguyên) | `1.11.1` | `https://developer.android.com/jetpack/androidx/releases/media3` | Tương thích 100%. Hỗ trợ `SimpleBasePlayer.handleIncreaseDeviceVolume` & `handleDecreaseDeviceVolume`. |
| `androidx.datastore:datastore-preferences` | `1.2.1` | `1.2.1` (giữ nguyên) | `1.2.1` | `https://developer.android.com/jetpack/androidx/releases/datastore` | Tương thích 100%. Lưu `TTS_VOLUME_DOUBLE_PRESS_ENABLED`. |
| `org.jetbrains.kotlinx:kotlinx-coroutines-*` | `1.11.0` | `1.11.0` (giữ nguyên) | `1.11.0` | `https://github.com/Kotlin/kotlinx.coroutines` | Tương thích 100%. |
| `io.mockk:mockk` | `1.14.11` | `1.14.11` (giữ nguyên) | `1.14.11` | `https://mockk.io/` | Tương thích 100% cho unit test. |
| `org.junit.jupiter:junit-jupiter` | `5.11.4` | `5.11.4` (giữ nguyên) | `5.11.4` | `https://junit.org/junit5/` | Tương thích 100%. |
| Android SDK (`compileSdk` / `minSdk`) | `36` / `26` | `36` / `26` (giữ nguyên) | `36` / `26` | `app/build.gradle.kts` | Tương thích 100%. `VibratorManager` (API 31+) và `Vibrator` fallback (API 26-30). |

*Ghi chú: Nhiệm vụ này không thêm hoặc nâng cấp bất kỳ dependency nào; tận dụng 100% hạ tầng Media3 1.11.1 và Jetpack Compose sẵn có.*

---

### 5. Files Cần Chỉnh Sửa / Tạo Mới & Caller-First Design Sketch

#### Bảng phân loại file

| Nhãn | File | Tầng | Ghi chú & Lý do (đặc biệt với file nhạy cảm) |
|---|---|---|---|
| `[MODIFY]` | `app/src/main/AndroidManifest.xml` | Manifest / Config | **File nhạy cảm (Code Freeze Guard)**: Bổ sung `<uses-permission android:name="android.permission.VIBRATE" />` để hỗ trợ rung nhẹ khi nhấn đúp thành công. Quyền Normal, không cần runtime permission dialog. |
| `[NEW]` | `app/src/main/java/com/personal/apptruyen/tts/TtsPocketModePolicy.kt` | `tts/` | **Pure Business Policy**: Đối tượng thuần Kotlin chứa quy tắc xác định `isSessionActive`, `shouldEnablePocketMode`, và `resolveDoublePressDownAction`, kiểm thử 100% qua JUnit 5 độc lập (N3). |
| `[NEW]` | `app/src/main/java/com/personal/apptruyen/tts/TtsVolumeDoublePressController.kt` | `tts/` | **Core Controller**: Máy trạng thái nhận diện nhấn đúp, bảo vệ giữ phím (`holdGuardDelayMs = 80L`, `minPressIntervalMs = 100L`, `isHoldingBurst`), không nuốt nấc đầu, không sinh nấc ma (N1, N2), dùng `SystemClock.uptimeMillis` (N6). |
| `[NEW]` | `app/src/main/java/com/personal/apptruyen/tts/TtsHapticFeedbackHelper.kt` | `tts/` | **Hardware Helper**: Điều khiển rung phản hồi xúc giác nhẹ (`EFFECT_CLICK`), tương thích từ API 26 đến API 36+ với fallback an toàn. Bọc `try/catch` log `Timber.w` vì là tính năng phụ trợ (best-effort). |
| `[MODIFY]` | `app/src/main/java/com/personal/apptruyen/tts/TtsPlayer.kt` | `tts/` | Bổ sung `var isPocketModeActive: Boolean = false; private set` (N5), hàm `updateDeviceVolume(cur, max)` (N5), lệnh `COMMAND_ADJUST_DEVICE_VOLUME_WITH_FLAGS`, `handleIncrease/DecreaseDeviceVolume`. |
| `[MODIFY]` | `app/src/main/java/com/personal/apptruyen/tts/TtsService.kt` | `tts/` | `@Inject lateinit var dataStore: DataStore<Preferences>` (F04), gọi `refreshPocketMode()` ở cuối `syncPlayerState()` (N3), cập nhật `deviceVolume` sau mỗi lần chỉnh (N5), đăng ký receiver `RECEIVER_NOT_EXPORTED` (F06). |
| `[MODIFY]` | `app/src/main/java/com/personal/apptruyen/data/local/SettingsDataStore.kt` | `data/local/` | Bổ sung khóa `SettingsKeys.TTS_VOLUME_DOUBLE_PRESS_ENABLED` và cập nhật `restoreSettingFromBackup`. |
| `[MODIFY]` | `app/src/main/java/com/personal/apptruyen/ui/settings/SettingsViewModel.kt` | `ui/settings/` | Bổ sung `ttsVolumeDoublePressEnabled: Boolean = true` vào `SettingsState` và hàm `setTtsVolumeDoublePressEnabled(enabled: Boolean)`. |
| `[MODIFY]` | `app/src/main/java/com/personal/apptruyen/ui/settings/SettingsScreen.kt` | `ui/settings/` | Thêm hàng Switch tiếng Việt trong mục "Giọng đọc (TTS)" của màn hình Cài đặt. |
| `[NEW]` | `app/src/test/java/com/personal/apptruyen/tts/TtsPocketModePolicyTest.kt` | `app/src/test/tts/` | **File nhạy cảm (Code Freeze Guard)**: Unit test kiểm thử chính sách trên cả 6 trạng thái `TtsPlaybackStateMachine.State` (TC-02, TC-03, TC-14, TC-15) (N3). |
| `[NEW]` | `app/src/test/java/com/personal/apptruyen/tts/TtsVolumeDoublePressControllerTest.kt` | `app/src/test/tts/` | **File nhạy cảm (Code Freeze Guard)**: Bộ Unit Test toàn diện 17 kịch bản (TC-01 đến TC-17, kiểm tra triệt để chống nấc ma N1, lặp phím đầu N2, reset Timeline T-D, hủy pocket mode T-E). |
| `[MODIFY]` | `app/src/test/java/com/personal/apptruyen/ui/settings/SettingsViewModelTest.kt` | `app/src/test/settings/` | **File nhạy cảm (Code Freeze Guard)**: Unit test cho cờ `ttsVolumeDoublePressEnabled` trong `SettingsViewModel`. |

---

#### Caller-First Design Sketch

Thiết kế chữ ký các hàm và interface từ góc nhìn caller và unit test trước khi triển khai:

```kotlin
// 1. TtsPocketModePolicy: Chính sách thuần Kotlin testable độc lập (N3)
package com.personal.apptruyen.tts

object TtsPocketModePolicy {
    enum class DoublePressDownAction { PAUSE, PLAY, NONE }

    fun isSessionActive(state: TtsPlaybackStateMachine.State): Boolean =
        state != TtsPlaybackStateMachine.State.Idle && state != TtsPlaybackStateMachine.State.Ended

    fun shouldEnablePocketMode(
        isScreenOff: Boolean,
        isFeatureEnabled: Boolean,
        state: TtsPlaybackStateMachine.State
    ): Boolean = isScreenOff && isFeatureEnabled && isSessionActive(state)

    fun resolveDoublePressDownAction(state: TtsPlaybackStateMachine.State): DoublePressDownAction = when (state) {
        TtsPlaybackStateMachine.State.Playing,
        TtsPlaybackStateMachine.State.BufferingAutoAdvance -> DoublePressDownAction.PAUSE
        TtsPlaybackStateMachine.State.Paused,
        TtsPlaybackStateMachine.State.PausedDuringAutoAdvance -> DoublePressDownAction.PLAY
        TtsPlaybackStateMachine.State.Idle,
        TtsPlaybackStateMachine.State.Ended -> DoublePressDownAction.NONE
    }
}

// 2. TtsVolumeDoublePressController: Máy trạng thái xử lý N1, N2, N6, N7
package com.personal.apptruyen.tts

import android.media.AudioManager
import android.os.SystemClock

class TtsVolumeDoublePressController(
    private val debounceDelayMs: Long = DEFAULT_DEBOUNCE_MS,
    private val holdGuardDelayMs: Long = HOLD_GUARD_DELAY_MS,
    private val minPressIntervalMs: Long = MIN_PRESS_INTERVAL_MS,
    private val timeProvider: () -> Long = SystemClock::uptimeMillis,
    private val scheduleAction: (delayMs: Long, action: () -> Unit) -> Unit,
    private val cancelScheduled: () -> Unit,
    private val onDoublePressUp: () -> Unit,
    private val onDoublePressDown: () -> Unit,
    private val onSinglePressAdjustVolume: (direction: Int, flags: Int) -> Unit,
    private val isScreenOff: () -> Boolean,
    private val isSessionActive: () -> Boolean,
    private val isFeatureEnabled: () -> Boolean,
    private val onHapticFeedback: () -> Unit = {},
) {
    // Trạng thái chờ nhấn đơn (chỉ khác null khi timer debounce đang chạy)
    private var pendingDirection: Int? = null
    private var pendingFlags: Int = 0

    // Trạng thái chờ bảo vệ lặp phím khi giữ phím (N2)
    private var awaitingHoldGuardDirection: Int? = null
    private var awaitingHoldGuardFlags: Int = 0

    // Trạng thái chuỗi giữ phím dồn dập (N1)
    private var isHoldingBurst: Boolean = false
    private var holdBurstDirection: Int? = null

    private var lastEventTimeMs: Long = 0L

    companion object {
        const val DEFAULT_DEBOUNCE_MS = 450L
        const val HOLD_GUARD_DELAY_MS = 80L
        const val MIN_PRESS_INTERVAL_MS = 100L
    }

    fun onVolumeKeyPressed(direction: Int, flags: Int): Boolean {
        // Lọc bỏ ngay các sự kiện không phải tăng/giảm (ví dụ ADJUST_SAME == 0 khi nhả phím) (N7)
        if (direction != AudioManager.ADJUST_RAISE && direction != AudioManager.ADJUST_LOWER) {
            return false
        }

        // Màn hình sáng, phiên kết thúc hoặc tính năng tắt: xả ngay lệnh đang chờ và áp dụng phím tức thì (0ms)
        if (!isScreenOff() || !isSessionActive() || !isFeatureEnabled()) {
            flushPendingSinglePressInternal(flags)
            onSinglePressAdjustVolume(direction, flags)
            return false
        }

        val now = timeProvider()

        // 1. Đang trong chuỗi giữ phím (Holding Burst)
        if (isHoldingBurst) {
            val interval = now - lastEventTimeMs
            if (direction == holdBurstDirection && interval <= debounceDelayMs) {
                lastEventTimeMs = now
                onSinglePressAdjustVolume(direction, flags)
                // pendingDirection luôn null, không bao giờ sinh nấc ma (N1)
                return true
            } else {
                // Đã thả phím quá 450ms hoặc đổi hướng -> thoát burst, xử lý tiếp như lần nhấn mới
                isHoldingBurst = false
                holdBurstDirection = null
            }
        }

        // 2. Đang chờ bảo vệ Hold Guard (đã nhận 2 lần nhấn cùng hướng trong debounceDelayMs) (N2)
        if (awaitingHoldGuardDirection != null) {
            val guardDir = awaitingHoldGuardDirection!!
            val guardFlags = awaitingHoldGuardFlags
            val interval = now - lastEventTimeMs

            if (direction == guardDir && interval <= holdGuardDelayMs + 20L) {
                // Sự kiện thứ 3 tới nhanh trong lúc timer holdGuard đang chờ -> Đây là chuỗi giữ phím (auto-repeat)!
                cancelScheduled()
                awaitingHoldGuardDirection = null
                isHoldingBurst = true
                holdBurstDirection = direction
                lastEventTimeMs = now

                // Xả bù 2 nấc của 2 sự kiện trước + 1 nấc của sự kiện hiện tại = đúng 3 nấc, không mất nấc nào (N1)
                repeat(2) { onSinglePressAdjustVolume(guardDir, guardFlags) }
                onSinglePressAdjustVolume(direction, flags)
                return true
            } else {
                // Hướng khác hoặc tới muộn -> Kích hoạt lệnh nhấn đúp của phím cũ, rồi xử lý phím mới
                cancelScheduled()
                awaitingHoldGuardDirection = null
                triggerDoublePress(guardDir)
                // Tiếp tục xuống dưới xử lý phím hiện tại
            }
        }

        // 3. Đang có 1 lần nhấn đơn chờ (pendingDirection != null)
        if (pendingDirection != null) {
            val prevDir = pendingDirection!!
            val prevFlags = pendingFlags
            val interval = now - lastEventTimeMs

            if (direction == prevDir && interval <= debounceDelayMs) {
                if (interval < minPressIntervalMs) {
                    // 3a. Hai lần nhấn cách nhau quá ngắn (< 100ms) -> Giữ phím ngay từ đầu
                    cancelScheduled()
                    pendingDirection = null
                    isHoldingBurst = true
                    holdBurstDirection = direction
                    lastEventTimeMs = now
                    // Áp dụng ngay nấc 1 và nấc 2
                    onSinglePressAdjustVolume(prevDir, prevFlags)
                    onSinglePressAdjustVolume(direction, flags)
                    return true
                } else {
                    // 3b. Nhận diện có thể là nhấn đúp thật HOẶC lần lặp đầu tiên T1 của giữ phím (N2)
                    cancelScheduled()
                    pendingDirection = null
                    awaitingHoldGuardDirection = direction
                    awaitingHoldGuardFlags = flags
                    lastEventTimeMs = now

                    // Đặt lịch bảo vệ 80ms: nếu không có sự kiện lặp thứ 3 thì mới kích hoạt nhấn đúp
                    scheduleAction(holdGuardDelayMs) {
                        val dir = awaitingHoldGuardDirection
                        awaitingHoldGuardDirection = null
                        lastEventTimeMs = 0L
                        if (dir != null) {
                            triggerDoublePress(dir)
                        }
                    }
                    return true
                }
            } else {
                // Đổi hướng hoặc quá hạn debounce: xả nấc của phím cũ
                cancelScheduled()
                pendingDirection = null
                onSinglePressAdjustVolume(prevDir, prevFlags)
                // Tiếp tục xuống dưới để bắt đầu chu kỳ cho phím hiện tại
            }
        }

        // 4. Lần nhấn mới đầu tiên (không có gì đang chờ)
        pendingDirection = direction
        pendingFlags = flags
        lastEventTimeMs = now

        scheduleAction(debounceDelayMs) {
            val dir = pendingDirection
            val fl = pendingFlags
            pendingDirection = null
            lastEventTimeMs = 0L
            if (dir != null) {
                onSinglePressAdjustVolume(dir, fl)
            }
        }
        return true
    }

    private fun triggerDoublePress(direction: Int) {
        when (direction) {
            AudioManager.ADJUST_RAISE -> onDoublePressUp()
            AudioManager.ADJUST_LOWER -> onDoublePressDown()
        }
        onHapticFeedback()
    }

    fun onScreenStateChanged(isInteractive: Boolean) {
        if (isInteractive) {
            onPocketModeDeactivated()
        }
    }

    fun onPocketModeDeactivated() {
        cancelScheduled()
        flushPendingSinglePressInternal(0)
    }

    fun flushPendingSinglePress() {
        cancelScheduled()
        flushPendingSinglePressInternal(0)
    }

    private fun flushPendingSinglePressInternal(flags: Int) {
        cancelScheduled()
        if (awaitingHoldGuardDirection != null) {
            val dir = awaitingHoldGuardDirection!!
            awaitingHoldGuardDirection = null
            triggerDoublePress(dir)
        }
        if (pendingDirection != null) {
            val dir = pendingDirection!!
            val fl = pendingFlags
            pendingDirection = null
            onSinglePressAdjustVolume(dir, if (flags != 0) flags else fl)
        }
        isHoldingBurst = false
        holdBurstDirection = null
        lastEventTimeMs = 0L
    }

    fun reset() {
        cancelScheduled()
        pendingDirection = null
        awaitingHoldGuardDirection = null
        isHoldingBurst = false
        holdBurstDirection = null
        lastEventTimeMs = 0L
    }
}

// 3. TtsPlayer: Thêm isPocketModeActive getter công khai & updateDeviceVolume (N5)
package com.personal.apptruyen.tts

class TtsPlayer(
    private val onPlayCommand: () -> Unit,
    private val onPauseCommand: () -> Unit,
    private val onStopCommand: () -> Unit,
    private val onSkipNextCommand: () -> Unit,
    private val onSkipPrevCommand: () -> Unit,
    private val onSpeedPitchCommand: (Float, Float) -> Unit,
    private val onAdjustVolumeCommand: (direction: Int, flags: Int) -> Unit = { _, _ -> },
) : SimpleBasePlayer(Looper.getMainLooper()) {
    var isPocketModeActive: Boolean = false
        private set

    private var deviceVolume: Int = 0
    private var maxVolume: Int = 15

    fun setPocketModeActive(active: Boolean, currentVolume: Int, maxVolume: Int) {
        this.isPocketModeActive = active
        this.deviceVolume = currentVolume.coerceIn(0, maxVolume)
        this.maxVolume = maxVolume
        invalidateState()
    }

    fun updateDeviceVolume(deviceVolume: Int, maxVolume: Int) {
        this.deviceVolume = deviceVolume.coerceIn(0, maxVolume)
        this.maxVolume = maxVolume
        invalidateState()
    }
}

// 4. TtsService: Điểm gọi tập trung duy nhất ở syncPlayerState() (N3)
private fun refreshPocketMode() {
    val pm = getSystemService(POWER_SERVICE) as PowerManager
    val isScreenOff = !pm.isInteractive
    val shouldEnablePocket = TtsPocketModePolicy.shouldEnablePocketMode(
        isScreenOff = isScreenOff,
        isFeatureEnabled = isVolumeDoublePressEnabled,
        state = stateMachine.state
    )
    val curVol = audioManager?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: 0
    val maxVol = audioManager?.getStreamMaxVolume(AudioManager.STREAM_MUSIC) ?: 15

    if (shouldEnablePocket != ttsPlayer.isPocketModeActive) {
        ttsPlayer.setPocketModeActive(shouldEnablePocket, curVol, maxVol)
        if (!shouldEnablePocket) {
            volumeController.onPocketModeDeactivated()
        }
    }
}

private fun syncPlayerState() {
    // ... logic cập nhật ttsPlayer.updatePlaybackState(...) hiện có ...
    refreshPocketMode() // Neo điểm duy nhất ở cuối hàm, KHÔNG gọi lại syncPlayerState bên trong refreshPocketMode (N3)
}
```

---

### 6. Các Bước Thực Hiện

- [ ] **Bước 0: Runtime Spike & Đo lường độ trễ lặp phím ($T_1, T_2$), kiểm tra mức âm lượng tối đa và Cổng Re-Review bắt buộc (N4, N5)**
  - Thực hiện spike thực nghiệm trên thiết bị thật (API 26–30 và API 34–36):
    - Đặt `DeviceInfo(PLAYBACK_TYPE_REMOTE)` và công bố `COMMAND_ADJUST_DEVICE_VOLUME_WITH_FLAGS` trên `TtsPlayer`.
    - Thêm log `Timber.d` ghi nhận `SystemClock.uptimeMillis()` cho từng callback `handleIncrease/DecreaseDeviceVolume` khi:
      1. Nhấn đơn lẻ 1 lần.
      2. Nhấn đúp 2 lần.
      3. Nhấn giữ phím liên tục trong 2 giây (đo chính xác $T_1$ - key repeat timeout và $T_2$ - key repeat delay).
      4. Nhấn Volume Up khi đang ở mức âm lượng tối đa `deviceVolume == maxVolume` (xác nhận framework không ném exception / crash) (N5).
    - Kiểm tra callback khi màn hình tắt ở 2 trạng thái: `Playing` và `Paused`.
  - **Quy tắc phân nhánh & Cổng Re-Review bắt buộc (Mandatory Re-Review Gate - N4)**:
    - **Nhánh A (Được duyệt triển khai ngay)**: Nếu framework định tuyến phím âm lượng về `VolumeProvider` khi `Paused` (nhờ `TtsService` là Foreground Service + `silentPlayer` giữ audio stream active + WakeLock + AudioFocus), giữ nguyên `playWhenReady = stateMachine.playWhenReady` trong `TtsPlayer`.
    - **Nhánh B hoặc Fallback (Yêu cầu qua Cổng Review lại)**: Nếu kết quả spike cho thấy framework bắt buộc phải công bố `playWhenReady = true` khi Paused hoặc bị OEM chặn cứng, người triển khai **DỪNG LẠI, TUYỆT ĐỐI KHÔNG code tiếp**. Bắt buộc ghi lại dữ liệu đo, thiết kế chi tiết vị trí can thiệp trong `TtsPlayer`/`syncPlayerState()`, đánh giá tác động lên Bluetooth AVRCP / notification, cập nhật Test Contract trong file plan, tạo Revision mới và đặt trạng thái `Ready for Review` để Lead Reviewer duyệt trước khi code!
- [ ] **Bước 1: Cập nhật quyền và DataStore cài đặt**
  - Trong `app/src/main/AndroidManifest.xml`: Thêm `<uses-permission android:name="android.permission.VIBRATE" />`.
  - Trong `app/src/main/java/com/personal/apptruyen/data/local/SettingsDataStore.kt`:
    - Khai báo `val TTS_VOLUME_DOUBLE_PRESS_ENABLED = booleanPreferencesKey("tts_volume_double_press_enabled")`.
    - Trong `SettingsKeys.restoreSettingFromBackup`: Thêm `TTS_VOLUME_DOUBLE_PRESS_ENABLED.name` vào nhóm boolean để tự động tương thích phục hồi từ file ZIP.
- [ ] **Bước 2: Xây dựng `TtsHapticFeedbackHelper`**
  - Tạo `app/src/main/java/com/personal/apptruyen/tts/TtsHapticFeedbackHelper.kt`.
  - Triển khai rung nhẹ:
    - API >= 31: `VibratorManager.defaultVibrator`.
    - API < 31: `context.getSystemService(Vibrator::class.java)`.
    - API >= 29: `VibrationEffect.createPredefined(EFFECT_CLICK)`.
    - Fallback API 26-28: `VibrationEffect.createOneShot(40L, DEFAULT_AMPLITUDE)`.
    - Bọc toàn bộ trong khối `try / catch (e: Exception)` log `Timber.w` (phản hồi xúc giác phụ trợ không làm gián đoạn luồng phát âm).
- [ ] **Bước 3: Xây dựng `TtsPocketModePolicy` & Unit Tests (N3)**
  - Tạo `app/src/main/java/com/personal/apptruyen/tts/TtsPocketModePolicy.kt` theo Caller-First Design Sketch.
  - Tạo `app/src/test/java/com/personal/apptruyen/tts/TtsPocketModePolicyTest.kt`: kiểm thử đầy đủ 6 trạng thái `TtsPlaybackStateMachine.State` cho `isSessionActive`, `shouldEnablePocketMode`, và `resolveDoublePressDownAction`.
- [ ] **Bước 4: Xây dựng `TtsVolumeDoublePressController` & Unit Tests (N1, N2, N6, N7)**
  - Tạo `app/src/main/java/com/personal/apptruyen/tts/TtsVolumeDoublePressController.kt` theo đúng Caller-First Design Sketch:
    - Sử dụng `timeProvider = SystemClock::uptimeMillis` (N6).
    - Lọc bỏ ngay `ADJUST_SAME` (`direction == 0`) (N7).
    - Xử lý dứt điểm chuỗi giữ phím dồn dập, không nuốt nấc 1, không sinh nấc ma (N1).
    - Cơ chế bảo vệ `holdGuardDelayMs = 80L` phân biệt $T_1$ với nhấn đúp thật (N2).
    - Hủy toàn bộ timer và dọn sạch trạng thái trong `reset()` (Timeline T-D).
  - Tạo `app/src/test/java/com/personal/apptruyen/tts/TtsVolumeDoublePressControllerTest.kt` bao phủ đầy đủ 17 ca kiểm thử TC-01 đến TC-17.
- [ ] **Bước 5: Nâng cấp `TtsPlayer` hỗ trợ đón phím âm lượng (N5)**
  - Thêm `onAdjustVolumeCommand: (direction: Int, flags: Int) -> Unit` vào constructor `TtsPlayer`.
  - Bổ sung `Player.COMMAND_ADJUST_DEVICE_VOLUME_WITH_FLAGS` vào `AVAILABLE_COMMANDS`.
  - Khai báo `var isPocketModeActive: Boolean = false; private set` (N5).
  - Thêm hàm `fun setPocketModeActive(active: Boolean, currentVolume: Int, maxVolume: Int)` và `fun updateDeviceVolume(deviceVolume: Int, maxVolume: Int)`.
  - Trong `getState()`:
    - Khi `isPocketModeActive == true`: gán `deviceInfo = DeviceInfo.Builder(DeviceInfo.PLAYBACK_TYPE_REMOTE).setMinVolume(0).setMaxVolume(maxVolume).build()`, `setDeviceVolume(deviceVolume)`.
    - Khi `isPocketModeActive == false`: gán `deviceInfo = DeviceInfo.Builder(DeviceInfo.PLAYBACK_TYPE_LOCAL).build()`.
  - Override `handleIncreaseDeviceVolume(flags: Int)`: gọi `onAdjustVolumeCommand(AudioManager.ADJUST_RAISE, flags)` và trả về `Futures.immediateVoidFuture()`.
  - Override `handleDecreaseDeviceVolume(flags: Int)`: gọi `onAdjustVolumeCommand(AudioManager.ADJUST_LOWER, flags)` và trả về `Futures.immediateVoidFuture()`.
- [ ] **Bước 6: Tích hợp Controller, Policy & Receiver vào `TtsService` (N3, N5, F04, F06)**
  - Khai báo `@Inject lateinit var dataStore: DataStore<Preferences>` trong `TtsService.kt` (F04).
  - Khởi tạo `TtsHapticFeedbackHelper` và `TtsVolumeDoublePressController` trong `TtsService`.
  - Lắng nghe `dataStore.data.map { it[SettingsKeys.TTS_VOLUME_DOUBLE_PRESS_ENABLED] ?: true }.distinctUntilChanged()` trong `serviceScope`, cập nhật biến `isVolumeDoublePressEnabled` và gọi `refreshPocketMode()`.
  - Bổ sung lời gọi `refreshPocketMode()` ở cuối hàm `syncPlayerState()` (N3).
  - Đăng ký `BroadcastReceiver` theo dõi `Intent.ACTION_SCREEN_OFF` và `Intent.ACTION_SCREEN_ON` bằng `ContextCompat.registerReceiver(this, screenStateReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)` và cờ `isScreenReceiverRegistered = true` (F06):
    - `ACTION_SCREEN_OFF`: gọi `refreshPocketMode()`.
    - `ACTION_SCREEN_ON`: gọi `volumeController.onScreenStateChanged(true)`, gọi `refreshPocketMode()`.
  - Nối `onAdjustVolumeCommand = { direction, flags -> volumeController.onVolumeKeyPressed(direction, flags) }` trong `setupMediaSession()`.
  - Nối `onDoublePressUp` -> `skipNext()`, `onDoublePressDown` -> theo `TtsPocketModePolicy.resolveDoublePressDownAction(stateMachine.state)`.
  - Nối `onSinglePressAdjustVolume`:
    - Gọi `audioManager?.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, flags)`.
    - Đọc lại `val curVol = audioManager?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: 0`, `val maxVol = audioManager?.getStreamMaxVolume(AudioManager.STREAM_MUSIC) ?: 15`, và gọi `ttsPlayer.updateDeviceVolume(curVol, maxVol)` (N5).
  - Trong `onDestroy()`: hủy đăng ký receiver nếu `isScreenReceiverRegistered`, gọi `volumeController.reset()`, hủy callbacks `mediaButtonHandler`.
- [ ] **Bước 7: Cập nhật UI & ViewModel trong Cài đặt**
  - Trong `ui/settings/SettingsViewModel.kt`:
    - Bổ sung `ttsVolumeDoublePressEnabled: Boolean = true` vào `SettingsState`.
    - Lấy giá trị từ `prefs[SettingsKeys.TTS_VOLUME_DOUBLE_PRESS_ENABLED] ?: true`.
    - Viết hàm `fun setTtsVolumeDoublePressEnabled(enabled: Boolean)`.
  - Trong `ui/settings/SettingsScreen.kt`:
    - Thêm `Row` công tắc Switch với tiêu đề: *"Điều khiển bằng phím âm lượng khi tắt màn hình"* và phụ đề: *"Nhấn đúp Tăng âm lượng để qua chương, nhấn đúp Giảm âm lượng để tạm dừng/phát khi tắt màn hình bỏ túi"*.
  - Bổ sung unit test trong `SettingsViewModelTest.kt`.

---

### 7. Test Contract

| # | Hành vi nghiệp vụ | Input | Kết quả mong đợi / Thông báo tiếng Việt | Boundary / Failure Mode |
|---|---|---|---|---|
| **TC-01** | Nhấn đúp Volume Up khi màn hình tắt trong phiên nghe TTS | 2 lần bấm Volume Up cách nhau 200ms (< 450ms, > 100ms), màn hình tắt (`isInteractive = false`), TTS đang phát (`isPlaying = true`), setting = `true` | Sau 80ms hold-guard, `skipNext()` được gọi, `TtsHapticFeedbackHelper.vibrateDoublePressFeedback()` được kích hoạt, âm lượng `STREAM_MUSIC` **không** bị thay đổi | Lần bấm thứ 2 đến trong [100ms, 450ms] |
| **TC-02** | Nhấn đúp Volume Down khi màn hình tắt lúc TTS đang phát | 2 lần bấm Volume Down cách nhau 250ms, màn hình tắt, TTS đang phát, setting = `true` | `pause()` được gọi, rung phản hồi kích hoạt, âm lượng `STREAM_MUSIC` **không** bị thay đổi | Trạng thái chuyển từ Playing sang Paused |
| **TC-03** | Nhấn đúp Volume Down khi màn hình tắt lúc TTS đang tạm dừng | 2 lần bấm Volume Down cách nhau 200ms, màn hình tắt, TTS đang tạm dừng, setting = `true` | `play()` được gọi, rung phản hồi kích hoạt, âm lượng `STREAM_MUSIC` **không** bị thay đổi | Trạng thái chuyển từ Paused sang Playing (theo Nhánh A của Bước 0 Spike) |
| **TC-04** | Nhấn đơn lẻ Volume Up khi màn hình tắt | 1 lần bấm Volume Up, sau đó không bấm gì trong 450ms, màn hình tắt, setting = `true` | Sau 450ms, gọi `audioManager.adjustStreamVolume(STREAM_MUSIC, ADJUST_RAISE, 0)`, âm lượng tăng 1 nấc, **không** chuyển chương, **không** rung | Single-press debounce timeout |
| **TC-05** | Nhấn đơn lẻ Volume Down khi màn hình tắt | 1 lần bấm Volume Down, sau đó không bấm gì trong 450ms, màn hình tắt, setting = `true` | Sau 450ms, gọi `audioManager.adjustStreamVolume(STREAM_MUSIC, ADJUST_LOWER, 0)`, âm lượng giảm 1 nấc, **không** pause/play, **không** rung | Single-press debounce timeout |
| **TC-06** | Nhấn phím âm lượng khi màn hình đang BẬT | Bấm Volume Up hoặc Down khi màn hình đang sáng (`isInteractive = true`) | Gọi `audioManager.adjustStreamVolume(STREAM_MUSIC, direction, flags)` ngay lập tức (0ms delay), hiển thị volume panel hệ thống, **không** kích hoạt cử chỉ đúp | Màn hình đang sáng bỏ qua toàn bộ cử chỉ |
| **TC-07** | Nhấn phím âm lượng khi người dùng TẮT tính năng trong Cài đặt | `ttsVolumeDoublePressEnabled = false`, màn hình tắt, bấm đúp Volume Up | Gọi `audioManager.adjustStreamVolume(STREAM_MUSIC, ADJUST_RAISE, flags)` bình thường cho cả 2 lần nhấn, **không** chuyển chương | Setting disabled |
| **TC-08** | Nhấn phím âm lượng khi TTS không trong phiên nghe (`Idle` / `stop()`) | TTS không phát và không tạm dừng (`isSessionActive = false`), màn hình tắt | Điều chỉnh âm lượng hệ thống bình thường, **không** nhận lệnh đúp | Inactive session |
| **TC-09** | Nhấn xen kẽ Volume Up rồi Volume Down trong cửa sổ 450ms | Bấm Volume Up (t=0ms), sau đó bấm Volume Down (t=200ms) | Lệnh Up được xả ngay thành tăng âm lượng (1 nấc), lệnh Down bắt đầu chu kỳ mới (chờ tiếp 450ms) | Alternating buttons handling |
| **TC-10** | Màn hình bật sáng trong lúc lệnh đơn đang chờ 450ms | Bấm Volume Up (t=0ms), tại t=150ms người dùng bật màn hình (`ACTION_SCREEN_ON`) | Lệnh đơn tăng âm lượng được thực thi ngay lập tức (`flushPendingSinglePress`), bộ đếm debounce hủy bỏ | Screen state change flush |
| **TC-11** | Cấu hình bật/tắt trong Cài đặt được lưu trữ và sao lưu | Đổi công tắc trong SettingsScreen, xuất backup ZIP rồi khôi phục | Giá trị được ghi nhận chính xác trong `SettingsDataStore` và giữ nguyên sau khi khôi phục dữ liệu | Backup & Restore roundtrip |
| **TC-12** | **Chống nhận nhầm khi nhấn giữ phím âm lượng & Không sinh nấc ma (N1)** | Chuỗi 6 sự kiện `ADJUST_RAISE` liên tiếp cách nhau 50ms (`t=0, 50, 100, 150, 200, 250`). Sau đó tại `t=1000` nhấn Down 1 lần | Gọi `onSinglePressAdjustVolume` **đúng 6 lần** (không mất nấc nào), **tuyệt đối không** gọi `skipNext()`; lần nhấn Down sau đó xả đúng 1 nấc giảm tại `t=1450`, **không có nấc tăng ma** | `isHoldingBurst = true`, `pendingDirection` sạch |
| **TC-13** | **Lọc bỏ sự kiện `ADJUST_SAME` (N7)** | Sự kiện `direction == AudioManager.ADJUST_SAME` (`0`) khi nhả phím | Bỏ qua hoàn toàn (`return false`), không đếm vào nhấn đơn hay nhấn đúp, không làm hỏng chu kỳ chờ của phím trước | JVM Unit Test defense-in-depth |
| **TC-14** | **Bảo toàn Pocket Mode khi chuyển chương tự động (BufferingAutoAdvance) (N3)** | Đọc hết chương, TTS chuyển sang `BufferingAutoAdvance` đúng lúc màn hình tắt | `TtsPocketModePolicy.isSessionActive == true` -> `refreshPocketMode()` duy trì `PLAYBACK_TYPE_REMOTE`, phím âm lượng vẫn điều khiển được | State machine buffering preservation |
| **TC-15** | **Bật phát lại sau khi màn hình đã tắt trước đó & stop() khi tắt màn hình (N3)** | Màn hình đã tắt từ trước khi mở TTS, sau đó người dùng bấm nút tai nghe kích hoạt `play()` hoặc gọi `stop()` khi màn hình tắt | Lời gọi `refreshPocketMode()` ở cuối `syncPlayerState()` tự động bật `PLAYBACK_TYPE_REMOTE` khi phát và tự động tắt về `LOCAL` khi gọi `stop()` | Delayed session start & stop in screen-off |
| **TC-16** | **Giữ phím rồi bật sáng màn hình (SCREEN_ON) không sinh nấc thừa (N1)** | Chuỗi giữ phím 4 sự kiện (`t=0, 50, 100, 150`), tại `t=300` bật màn hình (`ACTION_SCREEN_ON`) | Đúng 4 nấc âm lượng được áp dụng trong lúc giữ, khi màn hình bật **không phát sinh nấc âm lượng thứ 5** thừa thãi | `onPocketModeDeactivated` sau khi burst |
| **TC-17** | **Bảo vệ lặp phím đầu tiên của thao tác giữ phím ($T_1 \le 450ms$) (N2)** | Người dùng giữ phím với $T_1 = 400ms$ và $T_2 = 50ms$ (sự kiện `RAISE` tại `t=0, 400, 450, 500, 550`) | Nhờ cửa sổ `holdGuardDelayMs = 80ms`, tại `t=450` phát hiện sự kiện lặp thứ 3, kích hoạt ngay `isHoldingBurst`, xả đủ 5 nấc âm lượng và **tuyệt đối không gọi `onDoublePressUp()`** | `holdGuardDelayMs` cancels double press |

---

### 8. Verification Plan

#### Unit Tests Mới & Cập Nhật

- **File test mới 1**: `app/src/test/java/com/personal/apptruyen/tts/TtsPocketModePolicyTest.kt` (N3)
  - Khung kiểm thử: JUnit 5 (`org.junit.jupiter.api.Test`).
  - Bộ 6 ca kiểm thử bao phủ toàn bộ 6 trạng thái của `TtsPlaybackStateMachine.State`:
    1. `testSessionActiveForPlayingAndBuffering()` (Playing, BufferingAutoAdvance -> active = true)
    2. `testSessionActiveForPausedStates()` (Paused, PausedDuringAutoAdvance -> active = true)
    3. `testSessionInactiveForIdleAndEnded()` (Idle, Ended -> active = false)
    4. `testShouldEnablePocketModeRequiresAllThreeConditions()` (screenOff && enabled && sessionActive)
    5. `testResolveDoublePressDownActionForPlayingAndBuffering()` (-> PAUSE)
    6. `testResolveDoublePressDownActionForPausedStates()` (-> PLAY)
- **File test mới 2**: `app/src/test/java/com/personal/apptruyen/tts/TtsVolumeDoublePressControllerTest.kt`
  - Khung kiểm thử: JUnit 5 (`org.junit.jupiter.api.Test`), MockK, `kotlinx-coroutines-test`.
  - Bộ 17 ca kiểm thử bao phủ toàn bộ Test Contract từ TC-01 đến TC-17:
    1. `testDoublePressVolumeUpTriggersSkipNextAndHapticAfterHoldGuard()` (TC-01)
    2. `testDoublePressVolumeDownTriggersPauseWhenPlaying()` (TC-02)
    3. `testDoublePressVolumeDownTriggersPlayWhenPaused()` (TC-03)
    4. `testSinglePressVolumeUpAdjustsVolumeAfterDebounceTimeout()` (TC-04)
    5. `testSinglePressVolumeDownAdjustsVolumeAfterDebounceTimeout()` (TC-05)
    6. `testScreenInteractiveBypassesDoublePressImmediately()` (TC-06)
    7. `testFeatureDisabledBypassesDoublePressImmediately()` (TC-07)
    8. `testInactiveSessionBypassesDoublePressImmediately()` (TC-08)
    9. `testAlternatingButtonsFlushesPreviousAndStartsNew()` (TC-09)
    10. `testScreenTurningOnFlushesPendingVolumeChangeImmediately()` (TC-10)
    11. `testHoldingVolumeKeyDoesNotTriggerDoublePressAndLeavesNoGhostNotch()` (TC-12, N1)
    12. `testAdjustSameDirectionIsIgnoredDefensively()` (TC-13, N7)
    13. `testScreenTurningOnAfterHoldBurstProducesNoGhostNotch()` (TC-16, N1)
    14. `testKeyRepeatWithDelayUnderDebounceDetectedByHoldGuard()` (TC-17, N2)
    15. `testResetCancelsPendingScheduledVolumeChangeOnDestroy()` (Timeline T-D)
    16. `testPocketModeDeactivatedFlushesPendingVolumeChange()` (Timeline T-E)
    17. `testAlternatingDirectionDuringHoldGuardTriggersDoublePressForFirst()`
- **File test cập nhật**: `app/src/test/java/com/personal/apptruyen/ui/settings/SettingsViewModelTest.kt`
  - Thêm ca kiểm thử `testTtsVolumeDoublePressEnabledToggle()` (TC-11).

#### Wiring Probes & Negative Probes

- **Wiring Probe (Kiểm chứng kết nối thực tế)**:
  - Probe log debug: Đặt log Timber cấp độ DEBUG tại `TtsService`:
    `Timber.d("TtsPocketVolume: dir=%d, screenOff=%b, sessionActive=%b, holdingBurst=%b, handled=%b")`.
  - Kiểm tra logcat khi bấm đúp phím Volume Up khi tắt màn hình: log phải hiển thị `dir=1, screenOff=true, sessionActive=true, holdingBurst=false, handled=true` kèm lệnh gọi `skipNext()`.
- **Negative Probe (Kiểm chứng rào chắn bảo vệ)**:
  - Bật màn hình (`isInteractive = true`), bấm đúp Volume Up 2 lần nhanh: probe log phải hiển thị `screenOff=false, handled=false` và gọi `adjustStreamVolume` trực tiếp (TC-06).
  - Nhấn giữ Volume Up (auto-repeat trên thiết bị): probe log phải hiển thị `holdingBurst=true`, không có bất kỳ lệnh chuyển chương nào được phát ra và âm lượng tăng liên tục (TC-12, TC-17).
  - *Ghi chú về `ADJUST_SAME` (N7)*: Vì `TtsPlayer` chỉ chuyển tiếp `ADJUST_RAISE` và `ADJUST_LOWER`, sự kiện `ADJUST_SAME` được kiểm chứng phòng thủ thông qua unit test `testAdjustSameDirectionIsIgnoredDefensively()`.

#### Lệnh Chạy Kiểm Thử Tự Động (Gradle Quality Gates)

```powershell
# Tier 1: Kiểm tra biên dịch Kotlin
.\gradlew.bat compileDebugKotlin

# Tier 2: Quality Gates đầy đủ (ktlint, unit tests, build APK)
.\gradlew.bat ktlintCheck; .\gradlew.bat testDebugUnitTest; .\gradlew.bat assembleDebug
```

#### Các Bước Kiểm Thử Thủ Công Trên Thiết Bị Thật (Physical Device)

1. **Chuẩn bị**: Cài đặt bản debug APK trên điện thoại Android thật.
2. **Kịch bản 1 — Chuyển chương khi bỏ túi**:
    - Mở một bộ truyện, bấm nút nghe TTS.
    - Nhấn nút nguồn tắt màn hình (khóa màn hình), đút điện thoại vào túi.
    - Bấm 2 lần liên tiếp phím Tăng âm lượng (Volume Up) trong khoảng 200–300ms.
    - **Xác nhận**: Cảm nhận một cú rung phản hồi nhẹ (`click`), giọng đọc dừng đoạn cũ và chuyển sang đọc tiêu đề chương tiếp theo.
3. **Kịch bản 2 — Tạm dừng và tiếp tục khi bỏ túi**:
    - Khi đang nghe ở màn hình tắt, bấm 2 lần liên tiếp phím Giảm âm lượng (Volume Down).
    - **Xác nhận**: Giọng đọc tạm dừng (có rung phản hồi nhẹ nếu thiết bị cho phép khi app ở nền).
    - Bấm tiếp 2 lần phím Giảm âm lượng một lần nữa.
    - **Xác nhận**: Giọng đọc tiếp tục phát từ vị trí tạm dừng.
4. **Kịch bản 3 — Chỉnh âm lượng bình thường khi tắt màn hình**:
    - Bấm 1 lần phím Tăng âm lượng. Chờ nửa giây (~450ms).
    - **Xác nhận**: Âm lượng media của điện thoại tăng lên 1 nấc, không bị chuyển chương, không rung.
5. **Kịch bản 4 — Nhấn giữ phím âm lượng để tăng/giảm nhanh (N1, N2)**:
    - Khi tắt màn hình, nhấn giữ phím Tăng âm lượng.
    - **Xác nhận**: Âm lượng tăng liên tục nhiều nấc ngay từ nấc đầu tiên, tuyệt đối không bị nhảy cóc sang chương sau.
    - Sau khi nhả phím 1 giây, nhấn 1 lần phím Giảm âm lượng: âm lượng giảm đúng 1 nấc, không có nấc tăng ma.
6. **Kịch bản 5 — Chỉnh âm lượng bình thường khi mở màn hình**:
    - Bật sáng màn hình điện thoại (dù đang ở màn hình khóa hay trong app).
    - Bấm phím Tăng/Giảm âm lượng nhiều lần hoặc nhấn giữ.
    - **Xác nhận**: Thanh trượt âm lượng của hệ thống hiện lên ngay lập tức (0ms delay), chỉnh âm lượng bình thường.
7. **Kịch bản 6 — Tắt tính năng trong Cài đặt**:
    - Vào Cài đặt -> Giọng đọc (TTS) -> Tắt công tắc *"Điều khiển bằng phím âm lượng khi tắt màn hình"*.
    - Khóa màn hình, bấm 2 lần Volume Up.
    - **Xác nhận**: Âm lượng tăng 2 nấc bình thường, không chuyển chương.

---

### 9. Rủi Ro & Phòng Ngừa

| Rủi ro | Mức độ | Technical Control (Biện pháp phòng ngừa kỹ thuật) |
|---|:---:|---|
| **R1**: Trễ chỉnh âm lượng khi bấm 1 lần lúc màn hình tắt do chờ cửa sổ debounce 450ms | `Trung bình` | **Đã giới hạn phạm vi chặt chẽ**: Độ trễ 450ms CHỈ xảy ra khi màn hình đang TẮT (`!powerManager.isInteractive`) và đang trong phiên nghe TTS. Khi màn hình bật, âm lượng phản hồi 0ms. Độ trễ 450ms khi đút túi là khoảng thời gian chuẩn (tương đương thao tác đúp tai nghe Bluetooth) để xác định người dùng có bấm lần 2 hay không. |
| **R2**: Thiết bị không có motor rung hoặc người dùng tắt rung hệ thống gây crash | `Thấp` | **Bọc an toàn `TtsHapticFeedbackHelper`**: Kiểm tra `hasVibrator()` trước khi rung và bọc toàn bộ lời gọi trong `try / catch (e: Exception)` log `Timber.w`. Rung là phản hồi phụ trợ (best-effort), không chặn luồng nghiệp vụ đọc truyện chính. |
| **R3**: OEM can thiệp giết hoặc không định tuyến phím âm lượng khi MediaSession ở trạng thái Paused (N4, F01) | `Trung bình` | **Bước 0 Runtime Spike + Cổng Re-Review bắt buộc**: Kế hoạch chỉ phê duyệt Nhánh A. Nếu kết quả spike cho thấy framework yêu cầu `playWhenReady = true` (Nhánh B) hoặc chặn phím (Fallback), bắt buộc dừng lại, bổ sung chi tiết thiết kế, đánh giá Bluetooth/notification và quay lại quy trình review để Lead Reviewer duyệt trước khi code. |
| **R4**: Lệch nhịp khi người dùng bấm xen kẽ (Up rồi Down hoặc ngược lại) | `Thấp` | **Cơ chế xả tức thì (`flushPendingSinglePressInternal`)**: Khi phát hiện phím bấm thứ 2 khác hướng với phím đang chờ, controller lập tức áp dụng ngay lệnh đơn của phím trước và bắt đầu chu kỳ nhận diện mới cho phím sau mà không nuốt sự kiện của người dùng. |
| **R5**: Màn hình bật sáng giữa chừng làm kẹt lệnh âm lượng đang chờ | `Thấp` | **Lắng nghe `ACTION_SCREEN_ON`**: Bộ thu broadcast lập tức gọi `controller.onScreenStateChanged(true)`, giải phóng và xả ngay lệnh âm lượng đang chờ, không sinh nấc ma (TC-10, TC-16). |
| **R6**: Nhấn giữ phím âm lượng (key hold auto-repeat) bị hiểu nhầm thành nhấn đúp hoặc sinh nấc ma (N1, N2) | `Trung bình` | **Máy trạng thái bảo vệ `holdGuardDelayMs = 80L`, `minPressIntervalMs = 100L`, `isHoldingBurst`**: Phát hiện sự kiện lặp dồn dập, xả bù đủ 3 nấc ban đầu, tiếp tục áp dụng từng nấc tức thì, làm sạch `pendingDirection = null`, bảo đảm không nuốt nấc đầu và không sinh nấc ma (TC-12, TC-16, TC-17). |

---

### 10. Cập Nhật Docs

Sau khi triển khai hoàn tất và vượt qua Quality Gates, các tài liệu sau bắt buộc cập nhật theo `.agents/rules/06-docs.md`:

1. `docs/architecture.md`:
   - Cập nhật mục "TTS Engine": Bổ sung mô tả về `TtsPocketModePolicy`, `TtsVolumeDoublePressController`, `refreshPocketMode()` trong `syncPlayerState()`, và cơ chế điều khiển TTS bằng phím âm lượng khi tắt màn hình túi quần.
   - Cập nhật timestamp "Cập nhật lần cuối".
2. `docs/progress.md`:
   - Thêm entry tính năng vào mục "Nâng cấp (sau MVP)": *"Điều khiển TTS bằng nhấn đúp phím âm lượng khi tắt màn hình bỏ túi"*.
   - Cập nhật bảng "Lịch sử thay đổi" và timestamp "Cập nhật lần cuối".
3. `docs/changelog.md`:
   - Thêm mục dưới `## [Unreleased]`:
     - `### Thêm mới`: Tính năng điều khiển TTS bằng nhấn đúp phím cứng âm lượng khi tắt màn hình (Double Volume Up = qua chương sau, Double Volume Down = tạm dừng/tiếp tục, Single press = chỉnh âm lượng sau 450ms, chống lặp khi giữ phím, rung phản hồi xúc giác nhẹ).
     - `### Thêm mới`: Công tắc bật/tắt trong màn hình Cài đặt (`Giọng đọc (TTS)`).
4. `docs/plans/README.md`:
   - Cập nhật dòng trạng thái của kế hoạch từ `Ready for Review` -> `Completed` khi hoàn tất.

---

## Audit History

<!-- Reviewer chỉ append "### Audit Run N" ở dưới. Không sửa phần Technical Plan. -->

### Audit Run 1

- **Reviewer**: Claude Code CLI (claude-opus-5-5)
- **Ngày**: 2026-11-08
- **Đối tượng**: Technical Plan Revision 1

#### Kiểm Chứng Lỗi Cũ

Không có Audit Run trước (đây là lượt thẩm định đầu tiên). Không có lỗi cũ cần kiểm lại.

#### Đối Chiếu File `[MODIFY]` Với Code Thật

| File | Khớp / Lệch | Bằng chứng |
|---|---|---|
| `AndroidManifest.xml` | Khớp: chưa có quyền `VIBRATE`; `TtsService` giữ `exported="false"`. | [SRC] `app/src/main/AndroidManifest.xml:5-11`, `:34` |
| `tts/TtsPlayer.kt` | Khớp: constructor 6 lambda, `AVAILABLE_COMMANDS` chưa có lệnh volume, `getState()` chưa set `DeviceInfo`. Plan trích `TtsPlayer.kt:65-80` cho "kế thừa `SimpleBasePlayer(Looper.getMainLooper())`" nhưng thực tế khai báo ở dòng 29 (lệch số dòng, không ảnh hưởng thiết kế). | [SRC] `TtsPlayer.kt:22-29`, `:65-79`, `:144-158` |
| `tts/TtsService.kt` | Khớp phần lớn: `skipNext()` chỉ set `_skipEvent` (`:452-454`); `pause()/play()` (`:387-406`); `onDestroy()` (`:136-150`). **Lệch**: service hiện không có trường `@Inject` nào và không đọc DataStore (`:41-105`), plan không nêu cách đưa DataStore vào (xem F04). | [SRC] `TtsService.kt:41-150`, `:387-458` |
| `data/local/SettingsDataStore.kt` | Khớp: nhóm boolean trong `restoreSettingFromBackup` (`:125-130`). Export backup dùng `prefs.asMap()` nên khóa mới tự được xuất. | [SRC] `SettingsDataStore.kt:104`, `:125-130`; `BackupRepository.kt:224`, `:562` |
| `ui/settings/SettingsViewModel.kt` | Khớp mẫu hiện có `ttsSkipAuthorNoteEnabled` (`:100`, `:151`, `:187-189`). | [SRC] |
| `ui/settings/SettingsScreen.kt` | Khớp: Switch TTS hiện có ở `:576`. | [SRC] |
| `SettingsViewModelTest.kt` | Khớp: có mẫu test `TC-20` cho cờ boolean + backup (`:361-410`). | [SRC] |

#### Phát Hiện Mới (Fresh Findings & Regression Check)

**F01 `[MAJOR]` — Giả định cốt lõi về định tuyến phím âm lượng khi phiên TTS ở trạng thái PAUSED chưa được xác minh; rủi ro R3 (Trung bình) không có technical control đã xác minh.**
- Toàn bộ tính năng dựa vào việc framework chuyển phím âm lượng về `VolumeProvider` của session REMOTE. [URL] `https://developer.android.com/reference/android/media/VolumeProvider` chỉ mô tả `onAdjustVolume(direction)` và `setPlaybackToRemote`, **không** mô tả điều kiện để session nhận phím (session phải đang phát hay chỉ cần tồn tại). [URL] `https://developer.android.com/reference/androidx/media3/common/SimpleBasePlayer` xác nhận `handleIncreaseDeviceVolume(@C.VolumeFlags int)` / `handleDecreaseDeviceVolume` tồn tại và yêu cầu `COMMAND_ADJUST_DEVICE_VOLUME_WITH_FLAGS`, nhưng chỉ xác nhận API surface, không xác nhận hành vi định tuyến runtime (evidence-bar 4.5.1).
- Khi pause, service báo cho Media3 `STATE_READY` + `playWhenReady = false` ([SRC] `TtsService.kt:751-753`, `:762`; `TtsPlaybackStateMachine.kt:46-47`), tức session được công bố ở trạng thái paused. Nếu framework chỉ chọn session đang phát làm "volume session" mặc định thì ở trạng thái paused phím âm lượng sẽ đi thẳng vào `STREAM_MUSIC`, và **TC-03 + Kịch bản thủ công 2 (nhấn đúp Down để phát tiếp) sẽ không hoạt động trên thiết bị** trong khi unit test của controller vẫn pass (test chỉ gọi thẳng `onVolumeKeyPressed`, không đi qua framework).
- Control của R3 là `silentPlayer` ([SRC] `TtsService.kt:559-571`): MediaPlayer âm lượng 0 không thay đổi playback state mà Media3 công bố cho session, nên không phải control cho việc định tuyến volume key. Theo evidence-bar 4.5.4, rủi ro Trung bình không có control đã xác minh → `[MAJOR]`.
- **Yêu cầu**: thêm **Bước 0 (spike bắt buộc trước khi code)** trên thiết bị thật (tối thiểu một máy API 26–30 và một máy API 34–36): bật REMOTE `DeviceInfo` + `COMMAND_ADJUST_DEVICE_VOLUME_WITH_FLAGS`, log `handleIncrease/DecreaseDeviceVolume` khi tắt màn hình ở cả hai trạng thái Playing và Paused. Ghi rõ nhánh quyết định nếu Paused không nhận phím (ví dụ: thu hẹp phạm vi, Down đúp chỉ dùng để pause, cập nhật Goal/Test Contract/Out of Scope tương ứng). Cập nhật R3 trỏ tới bước spike này.

**F02 `[MAJOR]` — Nhấn giữ phím (key auto-repeat) bị nhận nhầm thành nhấn đúp → chuyển chương ngoài ý muốn; Test Contract thiếu ca này.**
- Khi người dùng giữ phím Volume Up để tăng nhanh âm lượng, framework gửi nhiều lệnh adjust liên tiếp (DOWN lặp lại), và lúc nhả phím có thể gửi `ADJUST_SAME` ([URL] VolumeProvider: "Direction will be one of `ADJUST_LOWER`, `ADJUST_RAISE`, `ADJUST_SAME`"). Chữ ký controller trong Caller-First Sketch chỉ nhận `direction` + `flags`, không có `repeatCount`/`eventTime`, nên không phân biệt được lần nhấn thật với lần lặp.
- Out of Scope nói "KHÔNG thêm cử chỉ nhấn giữ" nhưng plan không chặn nhấn giữ bị diễn giải thành nhấn đúp (xem Timeline T-A bên dưới).
- Plan cũng không nói cách ánh xạ `ADJUST_SAME` (bỏ qua hay coi là một lần nhấn).
- **Yêu cầu**: (1) nêu rõ trong `TtsPlayer`/controller: chỉ đếm `ADJUST_RAISE`/`ADJUST_LOWER`, bỏ qua các hướng khác; (2) thêm cơ chế chống lặp, ví dụ khoảng cách tối thiểu giữa 2 lần nhấn (`MIN_PRESS_INTERVAL_MS` ~80–100ms, lặp phím của hệ thống thường ~50ms) và/hoặc chuỗi ≥3 sự kiện dồn dập thì coi là giữ phím, xả hết thành chỉnh âm lượng; (3) thêm TC-12 "giữ phím: chuỗi 6 sự kiện cách nhau 50ms → chỉ chỉnh âm lượng, không gọi `skipNext()`" và TC-13 "`ADJUST_SAME` không được đếm" vào Test Contract + danh sách unit test.

**F03 `[MAJOR]` — Pocket mode chỉ được tính một lần tại `ACTION_SCREEN_OFF` với điều kiện `isPlaying || isPaused`, nên sót trạng thái và tự mâu thuẫn với mục 3.3.**
- Bước 5: `ACTION_SCREEN_OFF` → chỉ bật REMOTE nếu `isVolumeDoublePressEnabled && (isPlaying || isPaused)`; không có chỗ nào bật/tắt lại khi trạng thái phát đổi sau đó. Các trường hợp bị sót:
  - (a) Màn hình tự tắt đúng lúc đang chuyển chương tự động: ở `onDone` đoạn cuối, `_state` có `isPlaying = false, isPaused = false` trong khi state machine là `BufferingAutoAdvance` ([SRC] `TtsService.kt:245-247`). REMOTE không được bật cho cả phiên bỏ túi đó.
  - (b) TTS bắt đầu phát **sau khi** màn hình đã tắt (nút tai nghe → `play()`, [SRC] `TtsService.kt:624-628`, `:724-726`): không có SCREEN_OFF mới nên tính năng không kích hoạt.
  - (c) `stop()` khi màn hình tắt ([SRC] `TtsService.kt:408-422`) hoặc người dùng tắt công tắc trong lúc màn hình tắt: player vẫn công bố REMOTE.
- Mục 3.3 của plan đưa ra hai định nghĩa khác nhau (`isPlaying || isPaused` hoặc `stateMachine.isActiveOrBuffering || isPaused`), Bước 5 chỉ dùng định nghĩa thứ nhất.
- **Yêu cầu**: định nghĩa một nguồn sự thật duy nhất, ví dụ `isSessionActive = stateMachine.state !in setOf(Idle, Ended)` ([SRC] `TtsPlaybackStateMachine.kt:19-26`), và một hàm `refreshPocketMode()` được gọi từ `syncPlayerState()`, từ receiver và từ collector của setting, tính `pocket = screenOff && enabled && isSessionActive`. Thêm unit test/ca trong Test Contract cho (a) và (b).

**F04 `[MINOR]` — Chưa nêu cách đưa DataStore vào `TtsService`.** Service đã có `@AndroidEntryPoint` ([SRC] `TtsService.kt:41`) nhưng chưa có trường inject nào; DataStore được cung cấp ở [SRC] `di/AppModule.kt:124-126`. Nên ghi rõ `@Inject lateinit var dataStore: DataStore<Preferences>`, collect trong `serviceScope` (bị hủy ở `TtsService.kt:137`) và dùng `distinctUntilChanged()`.

**F05 `[MINOR]` — Wiring `onAdjustVolumeCommand` → controller và nguồn `maxVolume` chưa được mô tả.** Bước 5 chỉ nối các callback ra ngoài của controller, không nói `TtsPlayer.onAdjustVolumeCommand` gọi `controller.onVolumeKeyPressed(...)`. Bước 4 dùng `setMaxVolume(maxVolume)` nhưng không định nghĩa `maxVolume`/`deviceVolume` (gợi ý `audioManager.getStreamMaxVolume(STREAM_MUSIC)` và `getStreamVolume`, cập nhật lại sau mỗi lần chỉnh để `deviceVolume` nằm trong `[min, max]`).

**F06 `[MINOR]` — Đăng ký receiver với `targetSdk = 36`** ([SRC] `app/build.gradle.kts:27`): nên ghi rõ `ContextCompat.registerReceiver(..., ContextCompat.RECEIVER_NOT_EXPORTED)` để thống nhất với yêu cầu flag trên API 33+; `unregisterReceiver` trong `onDestroy()` cần chịu được trường hợp chưa đăng ký.

**F07 `[MINOR]` — Haptic khi app ở nền.** Khi TTS ở Paused, service có thể không còn ở foreground nên hệ thống có thể bỏ qua rung; không ảnh hưởng chức năng nhưng Kịch bản thủ công 2 ("có rung phản hồi" khi phát tiếp từ Paused) có thể fail giả. Nên đánh dấu rung là best-effort trong mục Xác nhận. Khối `try/catch` chỉ log `Timber.w` là chấp nhận được vì không phải hành động cần báo lỗi lên UI, nhưng nên ghi lý do này vào plan cho khớp `01-coding.md`.

**F08 `[MINOR]` — `skipNext()` dùng `StateFlow` nên bị gộp** ([SRC] `TtsService.kt:65-66`, `:452-454`): nhấn đúp Up hai lần liên tiếp trước khi `ReaderViewModel` consume ([SRC] `ReaderViewModel.kt:554-561`) chỉ chuyển một chương. Hành vi này giống luồng tai nghe hiện tại; nên ghi nhận trong plan.

#### Mental Simulation Matrix (S1–S6 + Domain)

| Kịch bản | Kết quả | Bằng chứng | Chi tiết |
|---|---|---|---|
| S1 Build | PASS | [CMD] `cmd.exe /d /c gradlew.bat compileDebugKotlin` Exit 0; [SRC] `app/build.gradle.kts:22-27`, `:165`; [URL] SimpleBasePlayer reference | Baseline build đạt. Không thêm dependency; `media3-session:1.11.1` khớp bảng version. API mới có guard (`VibratorManager` API 31, `createPredefined` API 29) với `minSdk 26`. Hai class mới tạo thủ công trong service, không cần binding Hilt. |
| S2 Lifecycle | PASS (kèm F06) | [SRC] `TtsService.kt:136-150`, `:80` | `onDestroy()` đã có mẫu hủy `mediaButtonHandler` callbacks; plan yêu cầu hủy receiver + giải phóng controller. Cần đảm bảo `reset()` hủy runnable đơn đang chờ (Timeline T-D). |
| S3 DataStore | PASS | [SRC] `SettingsDataStore.kt:104`, `:125-130`; `BackupRepository.kt:224`, `:562` | Khóa mới có default `true`, không đổi tên khóa cũ, không đụng Room. Export bằng `asMap()`, restore cần thêm khóa vào nhóm boolean như plan nêu. |
| S4 Cross-task state | FAIL | [SRC] `TtsService.kt:245-247`, `:624-628`; `TtsPlaybackStateMachine.kt:19-47` | Constructor `TtsPlayer` thêm tham số có default, caller duy nhất ở `TtsService.kt:644-658` nên không vỡ chữ ký. Nhưng trạng thái pocket mode không đồng bộ với state machine (F03). |
| S5 Security | PASS | [SRC] `AndroidManifest.xml:5-11`, `:34`; `build.gradle.kts:27` | `VIBRATE` là quyền normal; không thêm component exported; receiver động chỉ nghe broadcast hệ thống (F06 về flag). Không đụng cookie/backup nhạy cảm. |
| S6 External | N/A | — | Không đụng scraper/mạng. Phía TTS engine dùng lại `play()/pause()/skipNext()` hiện có. |
| Domain (TTS, MediaSession) | FAIL | [URL] VolumeProvider; [SRC] `TtsService.kt:751-762` | F01 (định tuyến khi Paused chưa xác minh), F02 (giữ phím bị hiểu thành nhấn đúp). |

#### Adversarial Timelines

```
T-A — Cơ chế: debounce nhấn đúp (F02, trục Đồng thời / giữ phím)
T1: Màn hình tắt, TTS đang phát, người dùng giữ Volume Up để tăng nhanh âm lượng
T2: Framework gửi RAISE tại t=0, sau độ trễ lặp phím gửi RAISE tại ~t=500ms, ~550ms, ~600ms...
T3: Controller: t=0 bắt đầu cửa sổ 450ms → t=450 xả single press (+1 nấc); t=500 mở cửa sổ mới; t=550 là lần thứ 2 trong 450ms → onDoublePressUp → skipNext()
Kết cục: giữ phím để tăng âm lượng lại chuyển chương → LỖI (MAJOR)
```

```
T-B — Cơ chế: kích hoạt pocket mode theo SCREEN_OFF (F03, trục TOCTOU)
T1: TTS đọc xong đoạn cuối, onDone đặt isPlaying=false, isPaused=false, stateMachine=BufferingAutoAdvance (TtsService.kt:245-247)
T2: Android tắt màn hình do hết thời gian chờ → ACTION_SCREEN_OFF
T3: Receiver kiểm tra (isPlaying || isPaused) = false → không bật REMOTE; ~1s sau chương mới được play() nhưng không có SCREEN_OFF mới
Kết cục: cả phiên bỏ túi không có điều khiển bằng nhấn đúp → LỖI (MAJOR)
```

```
T-C — Cơ chế: định tuyến volume key khi Paused (F01, trục Vòng đời Android)
T1: Màn hình tắt, người dùng nhấn đúp Down → pause() → Media3 công bố STATE_READY, playWhenReady=false
T2: Framework chọn session nhận phím âm lượng; hành vi với session REMOTE đang paused không có tài liệu xác nhận
T3a: Nếu vẫn chuyển về VolumeProvider → controller nhận đúp Down → play() → AN TOÀN
T3b: Nếu chuyển về STREAM_MUSIC → app không nhận phím, không thể phát tiếp bằng phím
Kết cục: UNVERIFIED cho tới khi có spike trên thiết bị → chặn plan (MAJOR)
```

```
T-D — Cơ chế: runnable single press đang chờ khi service bị hủy (trục Thất bại giữa chừng / dọn dẹp)
T1: Màn hình tắt, người dùng nhấn Up 1 lần → controller đặt lịch xả sau 450ms
T2: Tại t=200ms người dùng vuốt tắt notification → onStopCommand → stop() + stopSelf() → onDestroy()
T3: onDestroy gọi controller.reset()/cancelScheduled() (plan Bước 5 "giải phóng controller") và unregisterReceiver
Kết cục: lệnh +1 nấc bị hủy, không có runnable chạm vào service đã chết → AN TOÀN (với điều kiện reset() hủy lịch; nên có unit test cho reset)
```

```
T-E — Cơ chế: bật màn hình giữa cửa sổ debounce (S5/TOCTOU, TC-10)
T1: Nhấn Up lúc màn hình tắt → chờ 450ms
T2: t=150ms người dùng bấm nút nguồn → ACTION_SCREEN_ON đến
T3: Receiver gọi controller.onScreenStateChanged(true) → xả ngay +1 nấc, sau đó setPocketModeActive(false) → LOCAL
Kết cục: âm lượng tăng 1 nấc, không mất sự kiện → AN TOÀN. Ghi chú: nếu người dùng nhấn phím trước khi broadcast SCREEN_ON tới, lần nhấn đó vẫn chịu trễ 450ms (chấp nhận được, MINOR).
```

```
T-F — Cơ chế: đổi setting trong lúc màn hình tắt (S3, trục Đồng thời)
T1: Màn hình tắt, pocket mode REMOTE đang bật
T2: DataStore phát giá trị false (ví dụ restore backup chạy nền)
T3: Theo plan hiện tại, controller.isFeatureEnabled() = false → xả thẳng adjustStreamVolume; nhưng player vẫn REMOTE cho tới SCREEN_ON
Kết cục: âm lượng vẫn chỉnh đúng (AN TOÀN về dữ liệu), nhưng trạng thái REMOTE thừa; được khắc phục nếu áp dụng refreshPocketMode() ở F03.
```

#### Commands Executed

- `### [CMD] cmd.exe /d /c gradlew.bat compileDebugKotlin` — `Exit: 0` — `BUILD SUCCESSFUL in 12s`
- `### [CMD] cmd.exe /d /c gradlew.bat ktlintCheck` — `Exit: 0` — `BUILD SUCCESSFUL in 980ms`
- `### [CMD] cmd.exe /d /c gradlew.bat testDebugUnitTest` — `Exit: 0` — `BUILD SUCCESSFUL in 2s` (34 tasks up-to-date; baseline trước khi triển khai)
- `### [CMD] git status --short` — `Exit: 0` — plan là file mới chưa track: `?? docs/plans/2026-11-08-volume-double-press-tts-controls-implementation-plan.md`
- UNVERIFIED (đề xuất cho người triển khai sau khi code): `.\gradlew.bat testDebugUnitTest --tests "com.personal.apptruyen.tts.TtsVolumeDoublePressControllerTest"` và `--tests "com.personal.apptruyen.ui.settings.SettingsViewModelTest"`.

#### Các Tấn Công Đã Thử (Attempted Attack Vectors)

1. **Vỡ chữ ký `TtsPlayer`**: tham số mới có default, caller duy nhất [SRC] `TtsService.kt:644-658` → không vỡ.
2. **Mất cài đặt khi backup/restore**: export bằng `asMap()` [SRC] `BackupRepository.kt:224`, restore bỏ qua khóa lạ, plan thêm khóa vào nhóm boolean [SRC] `SettingsDataStore.kt:125-130` → không mất.
3. **Lộ component mới ra ngoài**: chỉ thêm receiver động và quyền normal; `TtsService` giữ `exported="false"` [SRC] `AndroidManifest.xml:34` → không mở bề mặt tấn công mới.

#### Kết luận

Còn 3 lỗi `[MAJOR]` (F01 giả định định tuyến phím khi Paused chưa xác minh + R3 thiếu control; F02 giữ phím bị hiểu thành nhấn đúp; F03 pocket mode không đồng bộ với state machine) và S4 FAIL. Planner cần ra Revision 2 xử lý F01–F03 (kèm Bước 0 spike trên thiết bị và bổ sung Test Contract), các mục `[MINOR]` F04–F08 nên xử lý cùng lúc.

**Kết luận: [CHANGES_REQUESTED]**

### Audit Run 2

- **Reviewer**: Claude Code CLI (claude-opus-5-5)
- **Ngày**: 2026-11-08
- **Đối tượng**: Technical Plan Revision 2

Audit Run 1 kết luận CHANGES_REQUESTED. Kết luận đó chỉ được dùng làm danh sách việc cần kiểm lại; mọi trạng thái dưới đây được kiểm lại trên code thật và trên chính đoạn plan Revision 2.

#### Đối Chiếu File `[MODIFY]` Với Code Thật (lượt này)

| File | Khớp / Lệch | Bằng chứng |
|---|---|---|
| `tts/TtsPlayer.kt` | Khớp: constructor 6 lambda (`:22-29`), `getState()` chưa set `DeviceInfo`/`deviceVolume` (`:65-79`), `AVAILABLE_COMMANDS` chưa có lệnh volume (`:144-158`), `updatePlaybackState` nhận `playWhenReady` trực tiếp từ service (`:117-139`). Plan Bước 4 khai báo `private var isPocketModeActive` nhưng Bước 5 đọc `ttsPlayer.isPocketModeActive` từ `TtsService` (lệch nội tại, xem N5). | [SRC] `TtsPlayer.kt:22-29`, `:65-79`, `:117-139`, `:144-158` |
| `tts/TtsService.kt` | Khớp: `@AndroidEntryPoint` (`:41`), chưa có trường `@Inject`; `serviceScope` hủy ở `onDestroy` (`:80`, `:137`); `play()/pause()/stop()` (`:387-422`); `onDone` đoạn cuối → `BufferingAutoAdvance` (`:245-247`); `handleAutoAdvanceTimeout` (`:285-290`); `onError` → `onStopRequested` (`:260`); `syncPlayerState` (`:736-771`). Các điểm này là nơi trạng thái phiên thay đổi nhưng Bước 5 không liệt kê lời gọi `refreshPocketMode()` tại đây (xem N3). | [SRC] `TtsService.kt:41-150`, `:245-290`, `:387-422`, `:736-771` |
| `tts/TtsPlaybackStateMachine.kt` (chỉ đọc) | Khớp: 6 trạng thái (`:19-26`), `isActiveOrBuffering` (`:40-41`), `playWhenReady` (`:46-47`). Định nghĩa `isSessionActive` của plan dùng đúng enum hiện có. | [SRC] `TtsPlaybackStateMachine.kt:19-47` |
| `data/local/SettingsDataStore.kt` | Khớp: mẫu boolean `TTS_SKIP_AUTHOR_NOTE_ENABLED` (`:104`) và nhóm restore boolean (`:127-129`). | [SRC] `SettingsDataStore.kt:104`, `:109`, `:127-129` |
| `ui/settings/SettingsViewModel.kt` / `SettingsScreen.kt` | Khớp mẫu `ttsSkipAuthorNoteEnabled` (`SettingsViewModel.kt:100`, `:151`, `:189`; `SettingsScreen.kt:576`). | [SRC] |
| `di/AppModule.kt` (chỉ đọc) | Khớp: `provideSettingsDataStore(): DataStore<Preferences>` (`:124-126`). | [SRC] `AppModule.kt:124-126` |
| `app/build.gradle.kts` (chỉ đọc) | `minSdk = 26`, `targetSdk = 36`, `media3-session:1.11.1`. | [SRC] `app/build.gradle.kts:26-27`, `:165` |

#### Kiểm Chứng Lỗi Cũ

| Mã | Trạng thái | Bằng chứng & chi tiết |
|---|---|---|
| F01 (định tuyến phím khi Paused) | SỬA MỘT PHẦN | Plan thêm Bước 0 spike và 3 nhánh A/B/Fallback, R3 trỏ tới spike. Code hiện tại công bố `playWhenReady = stateMachine.playWhenReady` = false khi `Paused` ([SRC] `TtsService.kt:751-753`, `:762`; `TtsPlaybackStateMachine.kt:46-47`) nên nhánh B là thay đổi hành vi thật của `TtsPlayer`. Phần còn thiếu: nhánh B không có thiết kế chữ ký, không có ca Test Contract/unit test, và plan không yêu cầu ghi kết quả spike vào plan + quay lại review trước khi code nhánh B/Fallback (xem N4). |
| F02 (giữ phím bị hiểu thành nhấn đúp) | SỬA MỘT PHẦN | Đã thêm lọc hướng, `MIN_PRESS_INTERVAL_MS`, `isHoldingBurst`, TC-12/TC-13. Nhưng chính phần sửa tạo regression (N1: lệnh "ma" sau khi giữ phím, mất nấc đầu) và giả định nhịp lặp phím < 100ms ngay từ lần lặp đầu chưa được xác minh (N2). |
| F03 (pocket mode không đồng bộ state machine) | SỬA MỘT PHẦN | Đã có nguồn sự thật `isSessionActive` khớp enum ([SRC] `TtsPlaybackStateMachine.kt:19-26`) và hàm `refreshPocketMode()`. Nhưng Bước 5 chỉ gọi hàm này từ receiver và collector DataStore; không nêu lời gọi từ `play()`/`pause()`/`stop()`/`onDone`/`handleAutoAdvanceTimeout`/`onError` hoặc `syncPlayerState()` ([SRC] `TtsService.kt:245-247`, `:285-290`, `:260`, `:387-422`, `:736`). TC-14/TC-15 vì vậy chưa có đường thực thi; unit test TC-14/TC-15 đặt trong test controller nhưng controller không sở hữu logic `shouldEnablePocket` (xem N3). |
| F04 (đưa DataStore vào service) | ĐÃ SỬA | Plan ghi `@Inject lateinit var dataStore: DataStore<Preferences>`, collect trong `serviceScope` + `distinctUntilChanged()`. Khả thi trên code thật: [SRC] `TtsService.kt:41` (`@AndroidEntryPoint`), `:80`, `:137`; `AppModule.kt:124-126`. |
| F05 (wiring + nguồn maxVolume) | SỬA MỘT PHẦN | Wiring `onAdjustVolumeCommand → onVolumeKeyPressed` và `getStreamMaxVolume/getStreamVolume` đã nêu. Còn thiếu: `deviceVolume` chỉ được cập nhật khi pocket mode đổi trạng thái (khối `if (shouldEnablePocket != ...)`), không cập nhật sau mỗi lần chỉnh; và lệch `private var isPocketModeActive` (xem N5). |
| F06 (flag receiver) | ĐÃ SỬA | Plan dùng `ContextCompat.registerReceiver(..., RECEIVER_NOT_EXPORTED)` + cờ `isScreenReceiverRegistered`; phù hợp `targetSdk = 36` [SRC] `app/build.gradle.kts:27`. |
| F07 (haptic khi ở nền) | ĐÃ SỬA | Kịch bản thủ công 2 ghi "nếu thiết bị cho phép khi app ở nền"; lý do `Timber.w` ghi ở mục 2 và Bước 2. Pattern `try/catch` + `Timber.w` cho tác vụ phụ trợ đã có trong service [SRC] `TtsService.kt:568-570`. |
| F08 (`skipNext()` gộp sự kiện) | ĐÃ SỬA | Đã ghi vào Out of Scope; khớp [SRC] `TtsService.kt:65-66`, `:452-454`; `ReaderViewModel.kt:548-555`. |

#### Phát Hiện Mới (Fresh Findings & Regression Check)

**N1 `[MAJOR]` — Regression của bản sửa F02: sau một chuỗi giữ phím, `lastDirection` vẫn ở trạng thái "đang chờ" nên lần nhấn kế tiếp (hoặc `SCREEN_ON`) xả thêm một nấc âm lượng "ma"; đồng thời nấc của sự kiện đầu tiên trong chuỗi giữ bị nuốt.**
- Theo Caller-First Sketch: nhánh giữ phím gọi `cancelScheduled()` (hủy runnable của sự kiện đầu tiên, nấc đó không bao giờ được áp dụng) nhưng không xóa `lastDirection`. Khi chuỗi giữ kết thúc, không còn timer nào để đặt `lastDirection = null`, nên giá trị này tồn tại vô thời hạn.
- Sự kiện kế tiếp với hướng khác hoặc cách > 450ms đi vào nhánh "lần nhấn đầu" → `flushPendingSinglePressInternal()` thấy `pending = RAISE` → gọi thêm `onSinglePressAdjustVolume(RAISE)`. `onPocketModeDeactivated()` khi bật màn hình cũng xả nấc này.
- Hệ quả người dùng thấy được: sau khi giữ Up để tăng âm lượng, vài phút sau nhấn Down một lần để giảm → +1 (ma) rồi −1 sau 450ms → âm lượng không đổi.
- TC-12 hiện ghi "tăng từng nấc tương ứng cho từng sự kiện" (6 sự kiện → 6 nấc), nhưng sketch cho 5 nấc tức thì + 1 nấc ma về sau; test viết theo sketch sẽ không bắt được lỗi này.
- **Yêu cầu**: tách "có lệnh đơn đang chờ" thành cờ riêng (ví dụ `pendingDirection: Int?` chỉ khác null khi timer đang chạy); khi vào chuỗi giữ thì áp dụng ngay nấc của sự kiện đầu (thay vì hủy) và đặt `pendingDirection = null`; `flushPendingSinglePressInternal` chỉ xả `pendingDirection`. Bổ sung TC: "giữ 6 sự kiện → đúng 6 nấc; sau đó nhấn Down đơn → đúng 1 nấc giảm, không có nấc tăng" và "giữ phím rồi `SCREEN_ON` → không có nấc thừa".

**N2 `[MAJOR]` — Bộ nhận diện giữ phím chỉ dựa vào khoảng cách < 100ms giữa các sự kiện, nhưng khoảng trễ trước lần lặp phím đầu tiên chưa được xác minh; nếu khoảng này ≤ 450ms thì sự kiện lặp đầu tiên được nhận thành nhấn đúp.**
- [URL] `https://developer.android.com/reference/android/view/ViewConfiguration`: hệ thống phân biệt `getKeyRepeatTimeout()` ("the time before the first key repeat") với `getKeyRepeatDelay()` ("the time between successive key repeats"). Tài liệu không nêu giá trị mặc định, và không nêu sự kiện lặp có được chuyển tới `VolumeProvider` khi màn hình tắt hay không.
- Mô phỏng theo sketch: t=0 RAISE (đặt lịch 450ms) → t=T₁ RAISE lặp đầu tiên. Nếu 100ms ≤ T₁ ≤ 450ms thì `direction == lastDirection && interval <= debounceDelayMs` → `onDoublePressUp()` → `skipNext()`. Cơ chế `isHoldingBurst` chỉ kích hoạt từ cặp sự kiện thứ 2–3 trở đi, sau khi chương đã bị chuyển. [ADV] Giá trị long-press/key-repeat timeout trên Android 12+ thường được nhắc là 400ms — UNVERIFIED, cần đo.
- Goal 4 và R6 khẳng định giữ phím không bao giờ kích hoạt nhầm, nhưng khẳng định này phụ thuộc giả định chưa có bằng chứng.
- **Yêu cầu**: mở rộng Bước 0 spike: log `SystemClock.uptimeMillis()` cho từng callback `handleIncrease/DecreaseDeviceVolume` khi (a) nhấn đơn, (b) nhấn đúp, (c) giữ phím 2 giây, trên cả 2 nhóm API; ghi kết quả vào plan. Nêu quy tắc quyết định: nếu sự kiện lặp có tới và T₁ ≤ cửa sổ debounce thì phải giảm cửa sổ xuống dưới T₁ (có biên an toàn) hoặc đổi tiêu chí (ví dụ yêu cầu cửa sổ đúp nằm trong một khoảng không chồng với T₁). Thêm TC: "RAISE t=0, RAISE t=400, RAISE t=450, t=500… → không gọi `onDoublePressUp`" (tham số hóa theo T₁ đo được).

**N3 `[MAJOR]` — `refreshPocketMode()` thiếu điểm gọi trong Bước 5 và logic quyết định pocket mode không có unit test thật (bản sửa F03 chưa đủ).**
- Mục 3.3 viết "được gọi tại mọi điểm chuyển tiếp trạng thái", nhưng Bước 5 (phần hướng dẫn triển khai) chỉ gọi từ receiver và collector DataStore. Các chuyển trạng thái thật nằm ở `play()`/`pause()`/`stop()` ([SRC] `TtsService.kt:387-422`), `onDone` đoạn cuối ([SRC] `:245-247`), `handleAutoAdvanceTimeout` ([SRC] `:285-290`), `onError` ([SRC] `:260`), `seekAndPlay` ([SRC] `:526-539`), `setContent*` ([SRC] `:294-357`). Nếu người triển khai làm theo Bước 5, TC-15 (bật phát sau khi màn hình đã tắt; `stop()` khi màn hình tắt) sẽ không có đường thực thi.
- `refreshPocketMode()` gọi `syncPlayerState()`; nếu đồng thời gọi `refreshPocketMode()` từ trong `syncPlayerState()` (lựa chọn tự nhiên nhất vì mọi điểm trên đều đi qua đó) thì có lời gọi lồng nhau. Điều kiện `shouldEnablePocket != isPocketModeActive` làm lời gọi lồng dừng ở vòng 2, nhưng plan cần chốt một cách gọi cụ thể.
- Test 13 (`testBufferingAutoAdvanceKeepsSessionActive`) và test 15 nằm trong `TtsVolumeDoublePressControllerTest`, nhưng controller chỉ nhận `isSessionActive: () -> Boolean` từ ngoài; phép tính `state != Idle && state != Ended` và `screenOff && enabled && sessionActive` nằm trong `TtsService` (không test JVM được). Tương tự, quyết định `if (stateMachine.isActiveOrBuffering) pause() else play()` của TC-02/TC-03 nằm trong lambda của service. Test như mô tả sẽ là mock vòng tròn (mock trả `true` rồi assert `true`).
- **Yêu cầu**: (1) Bước 5 liệt kê rõ một điểm gọi duy nhất: gọi `refreshPocketMode()` ở cuối `syncPlayerState()` (sau `updatePlaybackState`) và bỏ lời gọi `syncPlayerState()` bên trong `refreshPocketMode()` (thay bằng `ttsPlayer.setPocketModeActive(...)` tự `invalidateState()`), hoặc giải pháp tương đương không lồng nhau; (2) tách logic thuần thành hàm/đối tượng testable, ví dụ `TtsPocketModePolicy.shouldEnable(screenOff, enabled, state)` và `TtsPocketModePolicy.doublePressDownAction(state)`, kèm unit test cho cả 6 giá trị `TtsPlaybackStateMachine.State`; (3) ánh xạ TC-14/TC-15/TC-02/TC-03 vào các test này.

**N4 `[MAJOR]` — Nhánh B của Bước 0 thay đổi trạng thái Media3 công bố ra ngoài nhưng không có thiết kế chi tiết, Test Contract hay cổng review lại.**
- Nhánh B báo `playWhenReady = true` + `STATE_BUFFERING` khi thực tế `Paused`. Hiện tại `TtsPlayer.getState()` lấy nguyên giá trị từ service ([SRC] `TtsPlayer.kt:68-69`, `:126-127`), nên nhánh B cần một nhánh logic mới trong `TtsPlayer` hoặc `syncPlayerState()` ([SRC] `TtsService.kt:748-762`) — plan chưa chỉ ra ở đâu.
- Tác động phụ chưa phân tích: controller bên ngoài (đồng hồ, xe hơi qua Bluetooth AVRCP, `MediaController` của hệ thống) thấy phiên "đang phát"; nút notification lúc đó là Pause, nếu bấm sẽ gọi `handleSetPlayWhenReady(false)` → `onPauseCommand()` trên phiên đã pause ([SRC] `TtsPlayer.kt:82-89`); phiên `Paused` giữ foreground lâu hơn. Không có TC nào cho việc khôi phục `playWhenReady = false` khi `SCREEN_ON`.
- Nhánh Fallback ghi "best-effort hoặc thu hẹp" nhưng không nêu Goal/TC-03/Kịch bản thủ công 2/docs thay đổi ra sao.
- **Yêu cầu**: thêm quy tắc "Nếu spike chọn Nhánh B hoặc Fallback: ghi kết quả spike vào plan (Revision mới) và chuyển trạng thái về Ready for Review trước khi viết code cho nhánh đó". Nếu muốn giữ nhánh B trong plan hiện tại thì phải có: vị trí code, chữ ký, TC cho "Paused + pocket → công bố BUFFERING/playWhenReady=true", "SCREEN_ON → công bố lại READY/playWhenReady=false", và đánh giá tác động lên controller bên ngoài.

**N5 `[MINOR]` — Lệch nội tại & trạng thái âm lượng cũ trong `TtsPlayer`.** Bước 4 khai báo `private var isPocketModeActive` nhưng Bước 5 đọc `ttsPlayer.isPocketModeActive` (cần `var ... private set`). `deviceVolume` chỉ được đặt khi pocket mode đổi trạng thái nên giá trị công bố cho `VolumeProvider` lệch với `STREAM_MUSIC` sau mỗi lần chỉnh. Nên cập nhật `deviceVolume` (coerce trong `[0, maxVolume]`) sau mỗi `adjustStreamVolume` trong pocket mode. UNVERIFIED: hành vi placeholder state của `SimpleBasePlayer.increaseDeviceVolume` khi `deviceVolume == maxVolume` — nên kiểm trong spike (log không có exception khi nhấn Up ở mức tối đa).

**N6 `[MINOR]` — `timeProvider = System::currentTimeMillis`.** Đồng hồ wall-clock có thể nhảy (đồng bộ NTP, đổi múi giờ) làm `interval` âm hoặc lớn bất thường. Nên dùng `SystemClock.uptimeMillis` (truyền vào từ service; test vẫn inject được).

**N7 `[MINOR]` — `ADJUST_SAME` không đi qua đường thật.** `TtsPlayer` ánh xạ cố định `handleIncreaseDeviceVolume → ADJUST_RAISE` và `handleDecreaseDeviceVolume → ADJUST_LOWER` (Bước 4), nên controller không bao giờ nhận `direction == 0` từ framework. Bộ lọc vẫn nên giữ (phòng thủ), nhưng TC-13 và Negative Probe "gửi `ADJUST_SAME`" chỉ kiểm được ở mức JVM; nên ghi rõ để tránh kỳ vọng probe trên thiết bị.

**N8 `[MINOR]` — Rung báo thành công khi không có ai tiêu thụ `skipNext()`.** `skipEvent` chỉ được `ReaderViewModel` xử lý ([SRC] `ReaderViewModel.kt:548-555`; `TtsManager.kt:88-91` chỉ chuyển tiếp). Nếu Activity/ViewModel đã bị hủy trong khi service còn sống, nhấn đúp Up vẫn rung nhưng không chuyển chương. Hành vi giống nút Next tai nghe hiện tại; nên ghi vào Out of Scope/docs.

#### Mental Simulation Matrix (S1–S6 + Domain)

| Kịch bản | Kết quả | Bằng chứng | Chi tiết |
|---|---|---|---|
| S1 Build | PASS | [CMD] `cmd.exe /d /c gradlew.bat compileDebugKotlin` Exit 0; [SRC] `app/build.gradle.kts:26-27`, `:165` | Baseline build đạt. Không thêm dependency. API mới có guard (`VibratorManager` API 31, `createPredefined` API 29). Hằng `AudioManager.ADJUST_*` là compile-time constant nên dùng được trong JVM test. Lỗi biên dịch tiềm ẩn do `private var isPocketModeActive` bị đọc từ ngoài (N5, MINOR). |
| S2 Lifecycle | PASS | [SRC] `TtsService.kt:80`, `:136-150` | `onDestroy` có mẫu hủy callback handler; plan bổ sung hủy receiver theo cờ, `controller.reset()`; collector DataStore trong `serviceScope` bị hủy ở `:137`. |
| S3 DataStore | PASS | [SRC] `SettingsDataStore.kt:104`, `:127-129`; `SettingsViewModel.kt:151`, `:189` | Khóa mới có default `true`, theo đúng mẫu `TTS_SKIP_AUTHOR_NOTE_ENABLED`; không đụng Room. Timeline T-F bên dưới. |
| S4 Cross-task state | FAIL | [SRC] `TtsService.kt:245-247`, `:285-290`, `:387-422`, `:736-771` | Đồng bộ pocket mode với state machine vẫn thiếu điểm gọi (N3). Chữ ký `TtsPlayer` thêm tham số có default, caller duy nhất `TtsService.kt:644-658` → không vỡ. |
| S5 Security | PASS | [SRC] `TtsService.kt:41-43`; `app/build.gradle.kts:27` | `VIBRATE` là quyền normal; receiver động `RECEIVER_NOT_EXPORTED` chỉ nghe broadcast hệ thống; không thêm component exported, không đụng cookie/backup nhạy cảm. Timeline T-E2 bên dưới. |
| S6 External | N/A | — | Không đụng scraper/mạng. |
| Domain (TTS, MediaSession, phím cứng) | FAIL | [SRC] `TtsPlayer.kt:65-69`; [URL] ViewConfiguration | N1 (nấc ma sau giữ phím), N2 (lặp phím đầu tiên trong cửa sổ đúp), N4 (nhánh B chưa có thiết kế/test). |

#### Adversarial Timelines

```
T-G — Cơ chế: trạng thái giữ phím trong controller (N1, trục Đồng thời / trạng thái treo)
T1: Màn hình tắt, TTS phát. Giữ Up: RAISE t=0 → nhánh "lần đầu": lastDirection=RAISE, đặt lịch 450ms
T2: RAISE t=50 → interval 50 < 100 → isHoldingBurst=true, cancelScheduled() (nấc t=0 bị hủy), adjust +1; ... RAISE t=250 → adjust +1. lastDirection vẫn = RAISE, không còn timer
T3: t=120000 người dùng nhấn Down 1 lần → isHoldingBurst → reset cờ → khác hướng → nhánh "lần đầu" → flushPendingSinglePressInternal: pending=RAISE → adjust +1; đặt lịch LOWER → t+450 adjust −1
Kết cục: âm lượng không giảm như người dùng muốn → LỖI (MAJOR)
```

```
T-H — Cơ chế: lặp phím đầu tiên rơi vào cửa sổ nhấn đúp (N2, trục Vòng đời input / thời gian)
T1: Màn hình tắt, giữ Up. RAISE t=0 → đặt lịch 450ms
T2: Sự kiện lặp đầu tiên tới sau keyRepeatTimeout T₁ (giá trị chưa đo; giả sử 400ms)
T3: interval 400 ∈ [100, 450] → nhánh nhấn đúp → onDoublePressUp() → skipNext(); các sự kiện lặp sau (50ms) mới vào isHoldingBurst
Kết cục: giữ phím để tăng âm lượng lại chuyển chương → LỖI nếu T₁ ≤ 450ms và sự kiện lặp được chuyển tới VolumeProvider; UNVERIFIED cho đến khi spike đo (MAJOR)
```

```
T-I — Cơ chế: bắt đầu phát sau khi màn hình đã tắt (N3 / TC-15, trục TOCTOU)
T1: Màn hình tắt, state = Idle → receiver SCREEN_OFF gọi refreshPocketMode(): sessionActive=false → LOCAL
T2: Người dùng bấm nút tai nghe → handleMediaButtonKeyEvent → play() (TtsService.kt:724-726) → state=Playing → syncPlayerState()
T3: Theo Bước 5, không có lời gọi refreshPocketMode() trong play()/syncPlayerState() → player vẫn LOCAL
Kết cục: nhấn đúp không hoạt động cho cả phiên bỏ túi → LỖI (MAJOR) nếu triển khai đúng chữ Bước 5; AN TOÀN nếu bổ sung điểm gọi ở syncPlayerState()
```

```
T-J — Cơ chế: auto-advance timeout khi màn hình tắt (N3, trục Thất bại giữa chừng)
T1: Màn hình tắt, pocket REMOTE, đọc hết chương → BufferingAutoAdvance (vẫn active, đúng)
T2: Không tải được chương mới; 10s sau timeout → state=Ended → handleAutoAdvanceTimeout() → syncPlayerState() (TtsService.kt:285-290)
T3: Nếu refreshPocketMode() không nằm trên đường này → player vẫn REMOTE, phím âm lượng vẫn bị trễ 450ms dù phiên đã kết thúc; controller fallback isSessionActive()=false nên vẫn chỉnh âm lượng tức thì
Kết cục: không mất dữ liệu; trạng thái REMOTE thừa cho tới SCREEN_ON → cần điểm gọi trong syncPlayerState() (gộp vào N3)
```

```
T-F2 — Cơ chế: tắt công tắc trong lúc lệnh đơn đang chờ (S3, trục Đồng thời)
T1: Màn hình tắt, pocket REMOTE, nhấn Up 1 lần → đặt lịch 450ms
T2: t=200 DataStore phát false (restore backup chạy nền) → collector đặt isVolumeDoublePressEnabled=false → refreshPocketMode() → LOCAL + onPocketModeDeactivated() xả +1 ngay
T3: t=450 timer đã bị cancelScheduled() nên không chạy lần 2
Kết cục: đúng 1 nấc, không trùng → AN TOÀN (với điều kiện scheduleAction/cancelScheduled chạy trên cùng main looper như TtsPlayer: SimpleBasePlayer(Looper.getMainLooper()) — TtsPlayer.kt:29; serviceScope Dispatchers.Main.immediate — TtsService.kt:80)
```

```
T-E2 — Cơ chế: bật màn hình giữa cửa sổ debounce (S5/TOCTOU)
T1: Nhấn Up lúc màn hình tắt → đặt lịch 450ms
T2: t=150 ACTION_SCREEN_ON → onScreenStateChanged(true) → xả +1; refreshPocketMode() → LOCAL → onPocketModeDeactivated() lần 2 → lastDirection đã null → không xả thêm
Kết cục: đúng 1 nấc → AN TOÀN (ngoại trừ trường hợp vừa giữ phím xong: xả nấc ma theo N1)
```

#### Commands Executed

- `### [CMD] cmd.exe /d /c gradlew.bat compileDebugKotlin` — `Exit: 0` — `BUILD SUCCESSFUL in 3s` (8 tasks up-to-date, baseline trước khi triển khai)
- `### [CMD] cmd.exe /d /c gradlew.bat ktlintCheck` — `Exit: 0` — `BUILD SUCCESSFUL in 711ms`
- `### [CMD] cmd.exe /d /c gradlew.bat testDebugUnitTest` — `Exit: 0` — `BUILD SUCCESSFUL in 1s` (34 tasks up-to-date)
- `### [CMD] git status --short` — `Exit: 0` — plan vẫn là file chưa track: `?? docs/plans/2026-11-08-volume-double-press-tts-controls-implementation-plan.md`
- UNVERIFIED (đề xuất sau khi triển khai): `.\gradlew.bat testDebugUnitTest --tests "com.personal.apptruyen.tts.TtsVolumeDoublePressControllerTest"`, `--tests "com.personal.apptruyen.ui.settings.SettingsViewModelTest"` và test cho policy pocket mode theo N3.

#### Các Tấn Công Đã Thử (Attempted Attack Vectors)

1. **Race giữa timer debounce và callback volume**: cả `TtsPlayer` (`SimpleBasePlayer(Looper.getMainLooper())`, [SRC] `TtsPlayer.kt:29`) lẫn collector DataStore (`Dispatchers.Main.immediate`, [SRC] `TtsService.kt:80`) chạy trên main looper → không có truy cập đa luồng vào trạng thái controller nếu `scheduleAction` dùng `Handler(Looper.getMainLooper())` như `mediaButtonHandler` ([SRC] `TtsService.kt:622`). Không vỡ.
2. **Vỡ luồng nút tai nghe hiện có**: plan không sửa `handleMediaButtonKeyEvent` ([SRC] `TtsService.kt:703-734`) và phím âm lượng không đi qua `onMediaButtonEvent` (nhánh `else -> false`) → luồng 1/2/3 chạm tai nghe giữ nguyên. Không vỡ.
3. **Mất cài đặt qua backup/restore**: khóa mới thêm vào nhóm boolean theo mẫu [SRC] `SettingsDataStore.kt:127-129`; giá trị lạ được bỏ qua bằng `toBooleanStrictOrNull()`. Không vỡ.

#### Kết luận

Revision 2 đã xử lý F04, F06, F07, F08; F01, F02, F03, F05 mới sửa một phần. Còn 4 lỗi `[MAJOR]`: N1 (bản sửa giữ phím để lại lệnh đơn treo → nấc âm lượng ma, mất nấc đầu), N2 (lặp phím đầu tiên có thể rơi vào cửa sổ nhấn đúp, chưa đo), N3 (`refreshPocketMode()` thiếu điểm gọi, logic policy không có unit test thật), N4 (Nhánh B/Fallback không có thiết kế, test và cổng review lại). S4 và Domain FAIL. Planner cần ra Revision 3 xử lý N1–N4; các mục `[MINOR]` N5–N8 nên xử lý cùng lúc.

**Kết luận: [CHANGES_REQUESTED]**

### Audit Run 3

- **Reviewer**: @reviewer (Fallback) [REVIEWER_MODEL: gemini-4-argon]
- **Ngày**: 2026-11-08
- **Đối tượng**: Technical Plan Revision 3

Audit Run 2 kết luận yêu cầu sửa đổi do còn 4 lỗi `[MAJOR]` (N1, N2, N3, N4) và 4 lỗi `[MINOR]` (N5, N6, N7, N8). Toàn bộ các hạng mục dưới đây được tái kiểm chứng độc lập trên mã nguồn thực tế và nội dung Technical Plan Revision 3.

#### Kiểm Chứng Lỗi Cũ

| Mã lỗi | Trạng thái | Bằng chứng mã nguồn & kiểm chứng | Phân tích chi tiết |
|---|:---:|---|---|
| **F01** (Định tuyến phím âm lượng khi Paused) | `ĐÃ SỬA` | [SRC] `app/src/main/java/com/personal/apptruyen/tts/TtsService.kt:748-767`; [URL] `https://developer.android.com/reference/androidx/media3/common/SimpleBasePlayer` | Plan Revision 3 đã đưa nội dung đo thực nghiệm định tuyến phím ở trạng thái Paused vào Bước 0 Spike, đồng thời bổ sung quy tắc kiểm soát cứng (Mandatory Re-Review Gate): kế hoạch hiện tại chỉ cấp phép thực thi cho Nhánh A (giữ nguyên `playWhenReady`), nếu spike yêu cầu Nhánh B hoặc Fallback thì bắt buộc dừng lại và lập Revision mới để thẩm định lại. |
| **F02** (Nhấn giữ phím bị nhận nhầm thành nhấn đúp) | `ĐÃ SỬA` | [SRC] `app/src/main/java/com/personal/apptruyen/tts/TtsVolumeDoublePressController.kt` (thiết kế phác thảo); [URL] `https://developer.android.com/reference/android/view/ViewConfiguration` | Cơ chế máy trạng thái của controller được thiết kế lại với `holdGuardDelayMs = 80L`, `minPressIntervalMs = 100L`, và cờ `isHoldingBurst`, xử lý phân tách thao tác giữ phím và nhấn đúp độc lập. |
| **F03** (Pocket mode không đồng bộ trạng thái state machine) | `ĐÃ SỬA` | [SRC] `app/src/main/java/com/personal/apptruyen/tts/TtsPlaybackStateMachine.kt:19-26`; [SRC] `app/src/main/java/com/personal/apptruyen/tts/TtsService.kt:736-771` | Đã tách logic chính sách thành `TtsPocketModePolicy` thuần Kotlin độc lập, xác định `isSessionActive` trên toàn bộ 6 trạng thái và tích hợp điểm gọi `refreshPocketMode()` tập trung tại cuối hàm `syncPlayerState()`. |
| **F04** (Đưa DataStore vào TtsService) | `ĐÃ SỬA` | [SRC] `app/src/main/java/com/personal/apptruyen/tts/TtsService.kt:41`; [SRC] `app/src/main/java/com/personal/apptruyen/di/AppModule.kt:124-126` | Service đã có `@AndroidEntryPoint`, plan bổ sung `@Inject lateinit var dataStore: DataStore<Preferences>` thu thập trong `serviceScope` với `distinctUntilChanged()`. |
| **F05** (Wiring và nguồn maxVolume trong TtsPlayer) | `ĐÃ SỬA` | [SRC] `app/src/main/java/com/personal/apptruyen/tts/TtsPlayer.kt:22-29`, `:65-79` | Plan xác định rõ việc nối `onAdjustVolumeCommand` từ `TtsPlayer` sang `volumeController.onVolumeKeyPressed`, lấy `getStreamVolume` và `getStreamMaxVolume` từ `AudioManager`, cập nhật lại qua `updateDeviceVolume(cur, max)` sau mỗi lần chỉnh. |
| **F06** (Cờ đăng ký BroadcastReceiver trên Android 14+) | `ĐÃ SỬA` | [SRC] `app/build.gradle.kts:27` (`targetSdk = 36`) | Sử dụng `ContextCompat.registerReceiver(..., RECEIVER_NOT_EXPORTED)` và cờ `isScreenReceiverRegistered` bảo vệ việc hủy đăng ký trong `onDestroy()`. |
| **F07** (Haptic feedback khi service ở nền) | `ĐÃ SỬA` | [SRC] `app/src/main/java/com/personal/apptruyen/tts/TtsService.kt:568-570` | Đã xác định rõ rung phản hồi là tính năng phụ trợ (best-effort), bọc trong khối `try/catch` ghi log `Timber.w` theo quy tắc xử lý lỗi phụ trợ. |
| **F08** (Gộp sự kiện `skipNext` qua StateFlow) | `ĐÃ SỬA` | [SRC] `app/src/main/java/com/personal/apptruyen/tts/TtsService.kt:65-66`, `:452-454`; `ReaderViewModel.kt:548-555` | Đã ghi nhận rõ ràng vào mục Out of Scope về việc hành vi gộp sự kiện khi nhấn đúp liên tiếp đồng nhất với hành vi của phím tai nghe Bluetooth hiện tại. |
| **N1** (Nấc âm lượng ma sau chuỗi giữ phím & nuốt nấc đầu) | `ĐÃ SỬA` | [SRC] `docs/plans/2026-11-08-volume-double-press-tts-controls-implementation-plan.md:200-267` | Máy trạng thái mới tách biệt `pendingDirection` (chỉ tồn tại khi timer debounce đang chạy) và `isHoldingBurst`. Khi nhận diện chuỗi giữ phím, nấc đầu tiên được xả bù ngay lập tức (không bị nuốt); trong suốt chuỗi giữ phím `pendingDirection` giữ nguyên giá trị `null`, loại bỏ hoàn toàn nguy cơ sinh nấc ma khi nhả phím hoặc bật sáng màn hình. Ca kiểm thử TC-12 và TC-16 bao phủ đầy đủ kịch bản này. |
| **N2** (Lần lặp phím đầu tiên rơi vào cửa sổ nhấn đúp) | `ĐÃ SỬA` | [SRC] `docs/plans/2026-11-08-volume-double-press-tts-controls-implementation-plan.md:250-321` | Thiết kế cửa sổ bảo vệ `holdGuardDelayMs = 80L`: khi nhận lần bấm thứ hai trong khoảng `[100ms, 450ms]`, controller không kích hoạt nhấn đúp ngay mà chuyển sang trạng thái `awaitingHoldGuardDirection`. Nếu sự kiện thứ ba tới trong khoảng `80ms + 20ms` (nhịp lặp của hệ điều hành), controller xác định đây là thao tác giữ phím, hủy lệnh nhấn đúp và kích hoạt `isHoldingBurst`. Ca kiểm thử TC-17 bao phủ kịch bản này. |
| **N3** (Điểm gọi `refreshPocketMode` và kiểm thử độc lập policy) | `ĐÃ SỬA` | [SRC] `app/src/main/java/com/personal/apptruyen/tts/TtsService.kt:736-771`; [SRC] `docs/plans/2026-11-08-volume-double-press-tts-controls-implementation-plan.md:154-177` | Đã tách rời `TtsPocketModePolicy` thành object thuần Kotlin độc lập với Android Context, thiết kế bộ 6 unit tests bao phủ toàn bộ 6 trạng thái của `TtsPlaybackStateMachine.State`. Điểm gọi `refreshPocketMode()` được neo tại một vị trí duy nhất ở cuối hàm `syncPlayerState()` (nơi hội tụ của mọi chuyển đổi trạng thái phiên nghe), loại bỏ nguy cơ gọi đệ quy lồng nhau. |
| **N4** (Thiếu thiết kế và cổng review lại cho Nhánh B / Fallback) | `ĐÃ SỬA` | [SRC] `docs/plans/2026-11-08-volume-double-press-tts-controls-implementation-plan.md:104-107`, `:463-465`, `:643-644` | Đã bổ sung quy tắc kiểm soát cứng (Mandatory Re-Review Gate): kế hoạch hiện tại CHỈ phê duyệt triển khai cho Nhánh A. Nếu Bước 0 Spike ghi nhận framework đòi hỏi Nhánh B hoặc OEM chặn cứng (Fallback), nhà phát triển bắt buộc dừng lại, lập Revision mới bổ sung thiết kế và Test Contract để Lead Reviewer thẩm duyệt trước khi viết code. |
| **N5** (Trạng thái hiển thị `isPocketModeActive` và đồng bộ mức âm lượng) | `ĐÃ SỬA` | [SRC] `docs/plans/2026-11-08-volume-double-press-tts-controls-implementation-plan.md:404-421`, `:512` | Đã điều chỉnh `var isPocketModeActive: Boolean = false; private set`, bổ sung hàm `updateDeviceVolume(cur, max)` trong `TtsPlayer` và cập nhật mức âm lượng sau mỗi lần gọi `adjustStreamVolume`. Bước 0 Spike kiểm chứng thêm việc bấm tăng ở mức âm lượng tối đa. |
| **N6** (Đồng hồ hệ thống sử dụng wall-clock) | `ĐÃ SỬA` | [SRC] `docs/plans/2026-11-08-volume-double-press-tts-controls-implementation-plan.md:189`, `:233` | Thay thế bằng `timeProvider: () -> Long = SystemClock::uptimeMillis`, bảo vệ khỏi hiện tượng bước nhảy thời gian do đồng bộ NTP hoặc thay đổi múi giờ. |
| **N7** (Sự kiện `ADJUST_SAME` không truyền qua framework Media3) | `ĐÃ SỬA` | [SRC] `docs/plans/2026-11-08-volume-double-press-tts-controls-implementation-plan.md:221-223`, `:541`, `:594` | Giữ bộ lọc phòng vệ `direction != ADJUST_RAISE && direction != ADJUST_LOWER` ở đầu hàm `onVolumeKeyPressed`, làm rõ trong kế hoạch rằng TC-13 là kiểm chứng phòng thủ ở tầng JVM Unit Test. |
| **N8** (Rung phản hồi khi `ReaderViewModel` bị giải phóng) | `ĐÃ SỬA` | [SRC] `docs/plans/2026-11-08-volume-double-press-tts-controls-implementation-plan.md:28` | Ghi nhận rõ ràng vào mục Out of Scope: phản hồi rung nhẹ xác nhận đã tiếp nhận lệnh phần cứng, việc không chuyển chương khi Activity bị hủy đồng nhất với hành vi của nút tai nghe Bluetooth hiện tại. |

---

#### Phát Hiện Mới (Fresh Findings & Regression Check)

Không ghi nhận lỗi `[BLOCKER]`, `[MAJOR]` hay `[MINOR]` mới trong Technical Plan Revision 3. 

Các giải pháp đề xuất trong Revision 3 tuân thủ đúng ranh giới Clean Architecture, phân tách rõ ràng trách nhiệm giữa `TtsPocketModePolicy` (chính sách nghiệp vụ thuần), `TtsVolumeDoublePressController` (máy trạng thái phần cứng) và `TtsService` (điều phối vòng đời).

---

#### Mental Simulation Verification Matrix (S1–S6 + Domain)

| Kịch bản | Kết quả | Loại bằng chứng | Chi tiết kiểm chứng |
|---|:---:|:---:|---|
| **S1: Cold-start & Build** | `PASS` | `[CMD]`, `[SRC]` | [CMD] `compileDebugKotlin` Exit: 0 (BUILD SUCCESSFUL in 3s); [CMD] `ktlintCheck` Exit: 0 (BUILD SUCCESSFUL in 3s); [CMD] `testDebugUnitTest` Exit: 0 (34 tasks up-to-date, 1 executed, pass sạch). Không phát sinh dependency mới trong `app/build.gradle.kts`. Các API phần cứng đều có rào chắn phiên bản Android phù hợp với `minSdk 26` (`VibratorManager` trên API 31+, `VibrationEffect.createPredefined` trên API 29+). |
| **S2: Lifecycle & Teardown** | `PASS` | `[SRC]`, `[ADV]` | [SRC] `TtsService.kt:80`, `:136-150`: `serviceScope` bị hủy trong `onDestroy()`. Bộ điều khiển `TtsVolumeDoublePressController` cung cấp hàm `reset()` dọn sạch mọi callback hẹn giờ và trạng thái chờ khi dịch vụ dừng. Bộ thu phát `screenStateReceiver` có cờ kiểm tra trước khi hủy đăng ký. |
| **S3: Database & DataStore** | `PASS` | `[SRC]`, `[CMD]` | [SRC] `SettingsDataStore.kt:104`, `:125-130`: Khóa mới `TTS_VOLUME_DOUBLE_PRESS_ENABLED` kiểu boolean với giá trị mặc định `true`, tích hợp vào cơ chế `restoreSettingFromBackup` qua `toBooleanStrictOrNull()`. Xuất bản sao lưu qua `asMap()` tự động nhận diện khóa mới. Không can thiệp Room Database. |
| **S4: Cross-Task State Flow** | `PASS` | `[SRC]`, `[ADV]` | [SRC] `TtsPlaybackStateMachine.kt:19-26`; `TtsService.kt:736-771`: Neo điểm gọi duy nhất của `refreshPocketMode()` ở cuối `syncPlayerState()` bảo đảm đồng bộ trạng thái giữa máy trạng thái TTS và chế độ remote của `TtsPlayer`. Chữ ký `TtsPlayer` có giá trị mặc định cho tham số mới, không gây xung đột với các caller khác. |
| **S5: Security & Privacy** | `PASS` | `[SRC]` | [SRC] `AndroidManifest.xml:5-12`, `:34`: Quyền `VIBRATE` thuộc nhóm Normal Permission, không yêu cầu runtime prompt. `TtsService` duy trì `android:exported="false"`. Bộ thu broadcast đăng ký với `RECEIVER_NOT_EXPORTED`. Không can thiệp dữ liệu nhạy cảm hay thông tin định danh. |
| **S6: External Resilience** | `PASS` | `[SRC]` | Không tương tác trực tiếp với mạng hay scraper. Haptic feedback bọc an toàn trong khối `try/catch` ghi log cảnh báo, không làm gián đoạn luồng phát âm thanh chính. |
| **Domain: TTS & MediaSession** | `PASS` | `[SRC]`, `[ADV]`, `[URL]` | Máy trạng thái nhận diện cử chỉ phím âm lượng được phân định ranh giới chặt chẽ với bảo vệ giữ phím (`holdGuardDelayMs = 80L`, `minPressIntervalMs = 100L`, `isHoldingBurst`). Bước 0 Spike thiết lập ranh giới kiểm soát thực nghiệm rõ ràng trước khi viết mã nguồn. |

---

#### Claim Verification

1. **Media3 SimpleBasePlayer Device Volume Routing**:
   - Khẳng định: `SimpleBasePlayer` hỗ trợ đón phím âm lượng qua `handleIncreaseDeviceVolume` và `handleDecreaseDeviceVolume` khi công bố `COMMAND_ADJUST_DEVICE_VOLUME_WITH_FLAGS` và `PLAYBACK_TYPE_REMOTE`.
   - Bằng chứng: [URL] `https://developer.android.com/reference/androidx/media3/common/SimpleBasePlayer` và [SRC] `app/src/main/java/com/personal/apptruyen/tts/TtsPlayer.kt:22-29`, `:65-79`.
2. **Khả năng kiểm thử độc lập của TtsPocketModePolicy**:
   - Khẳng định: Tách hoàn toàn logic chính sách ra khỏi Android Context để kiểm thử 100% trên JVM Unit Test.
   - Bằng chứng: [SRC] `docs/plans/2026-11-08-volume-double-press-tts-controls-implementation-plan.md:154-177` (chỉ phụ thuộc `TtsPlaybackStateMachine.State`).
3. **Sao lưu và khôi phục cài đặt qua DataStore**:
   - Khẳng định: Thêm khóa vào `SettingsKeys` và `restoreSettingFromBackup` tự động hỗ trợ sao lưu qua `BackupRepository`.
   - Bằng chứng: [SRC] `app/src/main/java/com/personal/apptruyen/data/local/SettingsDataStore.kt:125-130`; [SRC] `app/src/main/java/com/personal/apptruyen/data/repository/BackupRepository.kt:224`, `:562`.

---

#### Adversarial Timelines

```
Timeline T-K — Cơ chế: Nhấn giữ phím âm lượng liên tục (Auto-repeat) và dọn sạch trạng thái
T1: Màn hình tắt, TTS đang phát. Người dùng nhấn giữ phím Volume Up.
    - Sự kiện 1 (t=0ms): Controller lưu pendingDirection = RAISE, hẹn giờ debounce 450ms.
    - Sự kiện 2 (t=400ms, giả định T1 = 400ms): Khoảng cách 400ms nằm trong [100ms, 450ms]. Hủy timer debounce, chuyển pendingDirection = null, awaitingHoldGuardDirection = RAISE, hẹn giờ hold-guard 80ms (đáo hạn lúc t=480ms).
    - Sự kiện 3 (t=450ms, do nhịp lặp T2 = 50ms): Controller phát hiện sự kiện lặp thứ ba trong cửa sổ 80ms. Hủy timer hold-guard, đặt awaitingHoldGuardDirection = null, bật cờ isHoldingBurst = true.
T2: Controller xả bù ngay 2 nấc âm lượng cho sự kiện 1 và 2, đồng thời áp dụng ngay 1 nấc cho sự kiện 3 (tổng cộng 3 nấc, không bị mất nấc nào). Lệnh nhấn đúp bị hủy hoàn toàn.
T3: Các sự kiện lặp tiếp theo (t=500ms, 550ms...): Đang trong isHoldingBurst, controller áp dụng tăng âm lượng trực tiếp từng nấc một. pendingDirection luôn là null.
T4: Người dùng nhả phím. Sau 1 giây, người dùng nhấn phím Volume Down 1 lần:
    - Interval > 450ms -> Thoát isHoldingBurst, bắt đầu chu kỳ nhấn đơn cho phím Down.
    - Do pendingDirection trước đó đã là null, KHÔNG có bất kỳ nấc âm lượng tăng ma nào được phát sinh.
Kết cục: Áp dụng đủ các nấc âm lượng thực tế, không chuyển chương nhầm, không sinh nấc âm lượng ma -> AN TOÀN.
```

```
Timeline T-L — Cơ chế: Nhấn đúp Volume Down khi màn hình tắt ở trạng thái Paused & Rẽ nhánh Bước 0
T1: Màn hình tắt, TTS đang tạm dừng (Paused).
T2: Người dùng bấm Volume Down 2 lần cách nhau 200ms.
T3a (Nhánh A): Bước 0 Spike xác nhận framework vẫn định tuyến sự kiện tới VolumeProvider khi Paused (nhờ Foreground Service + silentPlayer). Controller nhận diện nhấn đúp Down sau 80ms hold-guard -> gọi TtsPocketModePolicy.resolveDoublePressDownAction(Paused) trả về PLAY -> gọi play() -> Giọng đọc tiếp tục phát -> AN TOÀN.
T3b (Nhánh B hoặc Fallback): Nếu Bước 0 Spike phát hiện framework không định tuyến sự kiện khi Paused -> Áp dụng Mandatory Re-Review Gate: Người triển khai dừng lại, không tự ý can thiệp mã nguồn, cập nhật số liệu đo vào plan và trình Lead Reviewer thẩm định lại -> AN TOÀN.
Kết cục: Không có mã nguồn chưa được kiểm chứng nào được tự ý đưa vào nhánh chính -> AN TOÀN.
```

```
Timeline T-M — Cơ chế: Dịch vụ bị hủy (onDestroy) khi timer hold-guard đang chờ
T1: Màn hình tắt, người dùng bấm Volume Up 2 lần (t=0ms và t=200ms).
T2: Controller đang trong trạng thái awaitingHoldGuardDirection = RAISE, timer 80ms đang đếm ngược.
T3: Đúng lúc t=240ms, hệ thống giải phóng dịch vụ hoặc người dùng dừng tác vụ qua thông báo.
T4: onDestroy() được kích hoạt, gọi volumeController.reset() -> cancelScheduled() hủy timer 80ms, đặt awaitingHoldGuardDirection = null, hủy toàn bộ liên kết.
Kết cục: Callback không kích hoạt trên dịch vụ đã chết, không rò rỉ bộ nhớ -> AN TOÀN.
```

```
Timeline T-N — Cơ chế: Tự động chuyển chương (BufferingAutoAdvance) khi màn hình tắt
T1: Màn hình tắt, người dùng đang nghe gần hết chương.
T2: Đọc xong câu cuối, TTS chuyển trạng thái sang BufferingAutoAdvance trong lúc tải nội dung chương tiếp theo.
T3: syncPlayerState() được kích hoạt, gọi refreshPocketMode() ở cuối hàm.
T4: TtsPocketModePolicy.isSessionActive(BufferingAutoAdvance) đánh giá là true -> Chế độ PLAYBACK_TYPE_REMOTE của TtsPlayer tiếp tục được duy trì, không bị ngắt quãng giữa 2 chương.
Kết cục: Người dùng vẫn điều khiển được phím âm lượng xuyên suốt quá trình chuyển chương tự động -> AN TOÀN.
```

---

#### Commands Executed

- `### [CMD] .\gradlew.bat compileDebugKotlin` — `Exit: 0` — `BUILD SUCCESSFUL in 3s`
- `### [CMD] .\gradlew.bat ktlintCheck` — `Exit: 0` — `BUILD SUCCESSFUL in 3s`
- `### [CMD] .\gradlew.bat testDebugUnitTest` — `Exit: 0` — `BUILD SUCCESSFUL in 1m 31s` (34 tasks up-to-date, 1 executed)
- `### [CMD] node .agents/scripts/plan-approval.js status` — `Exit: 0` — `approved: false`, `blockingPlans: [2026-11-08-volume-double-press-tts-controls-implementation-plan.md]`
- `### [CMD] git status` — `Exit: 0` — Working tree sạch, plan đang ở trạng thái untracked
- `### [CMD] node --test .agents/scripts/code-freeze-guard.test.js` — `Exit: 0` — 36 tests passed
- `### [CMD] node --test .agents/scripts/plan-approval.test.js` — `Exit: 0` — 13 tests passed
- `### [CMD] node --test .agents/scripts/review-run.test.js` — `Exit: 0` — 10 tests passed

---

#### Các Tấn Công Đã Thử (Attempted Attack Vectors)

1. **Tấn công trạng thái treo của chuỗi giữ phím (Holding Burst Ghost Notch)**:
   - *Kịch bản*: Người dùng nhấn giữ Volume Up trong 2 giây rồi thả phím. Nếu controller lưu vết `pendingDirection` mà không dọn sạch khi vào chuỗi burst, thì 1 phút sau khi người dùng nhấn Volume Down 1 lần, lệnh tăng âm lượng cũ sẽ bị xả kèm theo, gây lệch âm lượng.
   - *Kiểm chứng*: [SRC] `docs/plans/2026-11-08-volume-double-press-tts-controls-implementation-plan.md:258-261` và `:287-289`: Khi phát hiện chuỗi burst, `pendingDirection` được gán ngay về `null`, chỉ có `isHoldingBurst = true`. Khi chuỗi giữ kết thúc, `pendingDirection` vẫn là `null`. Lần bấm tiếp theo rơi vào nhánh bấm mới độc lập, không sinh nấc âm lượng ma. Kịch bản tấn công thất bại.
2. **Tấn công nhận nhầm xung lặp phím đầu tiên ($T_1 \le 450ms$) thành nhấn đúp**:
   - *Kịch bản*: Android gửi xung lặp đầu tiên sau $T_1 = 400ms$. Cửa sổ debounce là 450ms. Sự kiện lặp thứ hai tới lúc 400ms rất dễ bị hiểu lầm là lần bấm thứ hai của thao tác nhấn đúp, dẫn đến chuyển chương ngoài ý muốn.
   - *Kiểm chứng*: [SRC] `docs/plans/2026-11-08-volume-double-press-tts-controls-implementation-plan.md:297-313`: Cửa sổ `holdGuardDelayMs = 80L` được chèn vào giữa. Khi sự kiện thứ hai đến ở mốc 400ms, controller không gọi chuyển chương ngay mà tạm hoãn 80ms. Do đây là thao tác giữ phím, xung lặp thứ ba chắc chắn sẽ tới ở mốc $450ms$ (nhịp lặp $T_2 \approx 50ms$). Controller bắt được xung thứ ba tại $t=450ms \le 400ms + 80ms$, hủy ngay timer chuyển chương và chuyển sang chế độ burst âm lượng. Kịch bản tấn công thất bại.
3. **Tấn công vòng lặp đệ quy trong đồng bộ trạng thái (`syncPlayerState` vs `refreshPocketMode`)**:
   - *Kịch bản*: Nếu `refreshPocketMode()` gọi `syncPlayerState()`, và `syncPlayerState()` lại gọi `refreshPocketMode()`, ứng dụng có thể rơi vào đệ quy vô hạn gây `StackOverflowError`.
   - *Kiểm chứng*: [SRC] `docs/plans/2026-11-08-volume-double-press-tts-controls-implementation-plan.md:97-103`, `:425-447`: `refreshPocketMode()` chỉ gọi `ttsPlayer.setPocketModeActive(...)` (hàm này chỉ gọi `invalidateState()` nội bộ của Media3 `SimpleBasePlayer`) và gọi `volumeController.onPocketModeDeactivated()`, không gọi lại `syncPlayerState()`. Cuộc gọi là đơn hướng từ `syncPlayerState()` sang `refreshPocketMode()`. Kịch bản tấn công thất bại.
4. **Tấn công đồng thời: Bật sáng màn hình (`ACTION_SCREEN_ON`) khi đang trong cửa sổ hold-guard**:
   - *Kịch bản*: Người dùng nhấn đúp 2 lần, trong 80ms chờ hold-guard thì bấm nút nguồn bật sáng màn hình.
   - *Kiểm chứng*: [SRC] `docs/plans/2026-11-08-volume-double-press-tts-controls-implementation-plan.md:348-380`: `onScreenStateChanged(true)` gọi `onPocketModeDeactivated()` -> gọi `flushPendingSinglePressInternal(0)`. Hàm này kiểm tra `if (awaitingHoldGuardDirection != null)` thì gọi `triggerDoublePress(dir)` ngay lập tức và dọn sạch trạng thái, bảo đảm thao tác nhấn đúp trước khi bật màn hình được thực thi trọn vẹn và không bị kẹt lại. Kịch bản tấn công thất bại.

---

**Kết luận**: APPROVED · BLOCKER 0 · MAJOR 0

[PLAN_APPROVED]
