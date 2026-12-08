package com.personal.apptruyen.tts

import android.media.AudioManager
import android.os.SystemClock

/**
 * Máy trạng thái nhận diện thao tác nhấn đúp phím âm lượng vật lý (Volume Up / Volume Down)
 * khi tắt màn hình trong phiên nghe TTS, kèm bảo vệ chống nhận nhầm thao tác nhấn giữ (key auto-repeat)
 * và bảo toàn chỉnh âm lượng đơn lẻ.
 */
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
    var isHoldingBurst: Boolean = false
        private set
    private var holdBurstDirection: Int? = null

    private var lastEventTimeMs: Long = 0L

    companion object {
        const val DEFAULT_DEBOUNCE_MS = 450L
        const val HOLD_GUARD_DELAY_MS = 80L
        const val MIN_PRESS_INTERVAL_MS = 100L
    }

    fun onVolumeKeyPressed(
        direction: Int,
        flags: Int,
    ): Boolean {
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
        val guardDir = awaitingHoldGuardDirection
        if (guardDir != null) {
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
        val prevDir = pendingDirection
        if (prevDir != null) {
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
        val guardDir = awaitingHoldGuardDirection
        if (guardDir != null) {
            awaitingHoldGuardDirection = null
            triggerDoublePress(guardDir)
        }
        val pendingDir = pendingDirection
        if (pendingDir != null) {
            val fl = pendingFlags
            pendingDirection = null
            onSinglePressAdjustVolume(pendingDir, if (flags != 0) flags else fl)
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
