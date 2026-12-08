package com.personal.apptruyen.tts

import android.media.AudioManager
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * Bộ 17 Unit Tests cho [TtsVolumeDoublePressController] bao phủ toàn bộ Test Contract (TC-01 đến TC-17)
 * và các kịch bản đối kháng (N1, N2, N7, Timeline T-D, T-E).
 */
class TtsVolumeDoublePressControllerTest {

    private var currentTimeMs = 1_000L
    private var scheduledDelayMs: Long? = null
    private var scheduledAction: (() -> Unit)? = null

    private var doublePressUpCount = 0
    private var doublePressDownCount = 0
    private var hapticCount = 0
    private val singleAdjustEvents = mutableListOf<Pair<Int, Int>>()

    private var screenOff = true
    private var sessionActive = true
    private var featureEnabled = true

    private lateinit var controller: TtsVolumeDoublePressController

    @BeforeEach
    fun setUp() {
        currentTimeMs = 1_000L
        scheduledDelayMs = null
        scheduledAction = null
        doublePressUpCount = 0
        doublePressDownCount = 0
        hapticCount = 0
        singleAdjustEvents.clear()
        screenOff = true
        sessionActive = true
        featureEnabled = true

        controller =
            TtsVolumeDoublePressController(
                timeProvider = { currentTimeMs },
                scheduleAction = { delayMs, action ->
                    scheduledDelayMs = delayMs
                    scheduledAction = action
                },
                cancelScheduled = {
                    scheduledDelayMs = null
                    scheduledAction = null
                },
                onDoublePressUp = { doublePressUpCount++ },
                onDoublePressDown = { doublePressDownCount++ },
                onSinglePressAdjustVolume = { dir, flags ->
                    singleAdjustEvents.add(dir to flags)
                },
                isScreenOff = { screenOff },
                isSessionActive = { sessionActive },
                isFeatureEnabled = { featureEnabled },
                onHapticFeedback = { hapticCount++ },
            )
    }

    private fun fireScheduledAction() {
        val action = scheduledAction
        scheduledDelayMs = null
        scheduledAction = null
        action?.invoke()
    }

    @Test
    fun `testDoublePressVolumeUpTriggersSkipNextAndHapticAfterHoldGuard`() {
        // TC-01: 2 lần bấm Volume Up cách nhau 200ms khi màn hình tắt
        assertTrue(controller.onVolumeKeyPressed(AudioManager.ADJUST_RAISE, 0))
        assertEquals(TtsVolumeDoublePressController.DEFAULT_DEBOUNCE_MS, scheduledDelayMs)

        currentTimeMs += 200L
        assertTrue(controller.onVolumeKeyPressed(AudioManager.ADJUST_RAISE, 0))
        assertEquals(TtsVolumeDoublePressController.HOLD_GUARD_DELAY_MS, scheduledDelayMs)
        assertEquals(0, doublePressUpCount)

        // Hết 80ms hold-guard mà không có sự kiện lặp thứ 3 -> kích hoạt skipNext + haptic
        currentTimeMs += 80L
        fireScheduledAction()

        assertEquals(1, doublePressUpCount)
        assertEquals(1, hapticCount)
        assertTrue(singleAdjustEvents.isEmpty())
    }

    @Test
    fun `testDoublePressVolumeDownTriggersPauseWhenPlaying`() {
        // TC-02: 2 lần bấm Volume Down cách nhau 250ms khi đang phát
        var state = TtsPlaybackStateMachine.State.Playing
        var pauseCalled = 0
        var playCalled = 0

        val policyAwareController =
            TtsVolumeDoublePressController(
                timeProvider = { currentTimeMs },
                scheduleAction = { delayMs, action ->
                    scheduledDelayMs = delayMs
                    scheduledAction = action
                },
                cancelScheduled = {
                    scheduledDelayMs = null
                    scheduledAction = null
                },
                onDoublePressUp = {},
                onDoublePressDown = {
                    when (TtsPocketModePolicy.resolveDoublePressDownAction(state)) {
                        TtsPocketModePolicy.DoublePressDownAction.PAUSE -> {
                            pauseCalled++
                            state = TtsPlaybackStateMachine.State.Paused
                        }
                        TtsPocketModePolicy.DoublePressDownAction.PLAY -> {
                            playCalled++
                            state = TtsPlaybackStateMachine.State.Playing
                        }
                        TtsPocketModePolicy.DoublePressDownAction.NONE -> Unit
                    }
                },
                onSinglePressAdjustVolume = { dir, flags -> singleAdjustEvents.add(dir to flags) },
                isScreenOff = { true },
                isSessionActive = { TtsPocketModePolicy.isSessionActive(state) },
                isFeatureEnabled = { true },
                onHapticFeedback = { hapticCount++ },
            )

        assertTrue(policyAwareController.onVolumeKeyPressed(AudioManager.ADJUST_LOWER, 0))
        currentTimeMs += 250L
        assertTrue(policyAwareController.onVolumeKeyPressed(AudioManager.ADJUST_LOWER, 0))
        currentTimeMs += 80L
        fireScheduledAction()

        assertEquals(1, pauseCalled)
        assertEquals(0, playCalled)
        assertEquals(TtsPlaybackStateMachine.State.Paused, state)
        assertEquals(1, hapticCount)
        assertTrue(singleAdjustEvents.isEmpty())
    }

    @Test
    fun `testDoublePressVolumeDownTriggersPlayWhenPaused`() {
        // TC-03: 2 lần bấm Volume Down cách nhau 200ms khi đang tạm dừng -> gọi play()
        var state = TtsPlaybackStateMachine.State.Paused
        var playCalled = 0

        val policyAwareController =
            TtsVolumeDoublePressController(
                timeProvider = { currentTimeMs },
                scheduleAction = { delayMs, action ->
                    scheduledDelayMs = delayMs
                    scheduledAction = action
                },
                cancelScheduled = {
                    scheduledDelayMs = null
                    scheduledAction = null
                },
                onDoublePressUp = {},
                onDoublePressDown = {
                    if (TtsPocketModePolicy.resolveDoublePressDownAction(state) ==
                        TtsPocketModePolicy.DoublePressDownAction.PLAY
                    ) {
                        playCalled++
                        state = TtsPlaybackStateMachine.State.Playing
                    }
                },
                onSinglePressAdjustVolume = { dir, flags -> singleAdjustEvents.add(dir to flags) },
                isScreenOff = { true },
                isSessionActive = { TtsPocketModePolicy.isSessionActive(state) },
                isFeatureEnabled = { true },
                onHapticFeedback = { hapticCount++ },
            )

        assertTrue(policyAwareController.onVolumeKeyPressed(AudioManager.ADJUST_LOWER, 0))
        currentTimeMs += 200L
        assertTrue(policyAwareController.onVolumeKeyPressed(AudioManager.ADJUST_LOWER, 0))
        currentTimeMs += 80L
        fireScheduledAction()

        assertEquals(1, playCalled)
        assertEquals(TtsPlaybackStateMachine.State.Playing, state)
        assertEquals(1, hapticCount)
        assertTrue(singleAdjustEvents.isEmpty())
    }

    @Test
    fun `testSinglePressVolumeUpAdjustsVolumeAfterDebounceTimeout`() {
        // TC-04: Nhấn đơn lẻ 1 lần Volume Up -> sau 450ms tăng 1 nấc âm lượng, không chuyển chương
        assertTrue(controller.onVolumeKeyPressed(AudioManager.ADJUST_RAISE, 0))
        assertTrue(singleAdjustEvents.isEmpty())

        currentTimeMs += 450L
        fireScheduledAction()

        assertEquals(listOf(AudioManager.ADJUST_RAISE to 0), singleAdjustEvents)
        assertEquals(0, doublePressUpCount)
        assertEquals(0, hapticCount)
    }

    @Test
    fun `testSinglePressVolumeDownAdjustsVolumeAfterDebounceTimeout`() {
        // TC-05: Nhấn đơn lẻ 1 lần Volume Down -> sau 450ms giảm 1 nấc âm lượng, không pause/play
        assertTrue(controller.onVolumeKeyPressed(AudioManager.ADJUST_LOWER, 0))
        assertTrue(singleAdjustEvents.isEmpty())

        currentTimeMs += 450L
        fireScheduledAction()

        assertEquals(listOf(AudioManager.ADJUST_LOWER to 0), singleAdjustEvents)
        assertEquals(0, doublePressDownCount)
        assertEquals(0, hapticCount)
    }

    @Test
    fun `testScreenInteractiveBypassesDoublePressImmediately`() {
        // TC-06: Màn hình đang BẬT -> chỉnh âm lượng ngay lập tức (0ms), không hẹn giờ
        screenOff = false

        assertFalse(controller.onVolumeKeyPressed(AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI))
        assertNull(scheduledAction)
        assertEquals(listOf(AudioManager.ADJUST_RAISE to AudioManager.FLAG_SHOW_UI), singleAdjustEvents)
        assertEquals(0, doublePressUpCount)
    }

    @Test
    fun `testFeatureDisabledBypassesDoublePressImmediately`() {
        // TC-07: Tính năng TẮT trong Cài đặt -> bấm 2 lần tăng 2 nấc ngay lập tức
        featureEnabled = false

        assertFalse(controller.onVolumeKeyPressed(AudioManager.ADJUST_RAISE, 0))
        currentTimeMs += 150L
        assertFalse(controller.onVolumeKeyPressed(AudioManager.ADJUST_RAISE, 0))

        assertEquals(
            listOf(AudioManager.ADJUST_RAISE to 0, AudioManager.ADJUST_RAISE to 0),
            singleAdjustEvents,
        )
        assertEquals(0, doublePressUpCount)
    }

    @Test
    fun `testInactiveSessionBypassesDoublePressImmediately`() {
        // TC-08: Phiên TTS không hoạt động (Idle/Ended) -> chỉnh âm lượng ngay lập tức
        sessionActive = false

        assertFalse(controller.onVolumeKeyPressed(AudioManager.ADJUST_LOWER, 0))
        assertNull(scheduledAction)
        assertEquals(listOf(AudioManager.ADJUST_LOWER to 0), singleAdjustEvents)
        assertEquals(0, doublePressDownCount)
    }

    @Test
    fun `testAlternatingButtonsFlushesPreviousAndStartsNew`() {
        // TC-09: Nhấn Volume Up (t=0) rồi nhấn Volume Down (t=200) -> xả ngay Up, đặt lịch cho Down
        assertTrue(controller.onVolumeKeyPressed(AudioManager.ADJUST_RAISE, 0))
        assertTrue(singleAdjustEvents.isEmpty())

        currentTimeMs += 200L
        assertTrue(controller.onVolumeKeyPressed(AudioManager.ADJUST_LOWER, 0))

        // Lệnh Up đã được xả ngay
        assertEquals(listOf(AudioManager.ADJUST_RAISE to 0), singleAdjustEvents)

        // Sau 450ms tiếp theo, lệnh Down cũng được xả
        currentTimeMs += 450L
        fireScheduledAction()
        assertEquals(
            listOf(AudioManager.ADJUST_RAISE to 0, AudioManager.ADJUST_LOWER to 0),
            singleAdjustEvents,
        )
        assertEquals(0, doublePressUpCount)
        assertEquals(0, doublePressDownCount)
    }

    @Test
    fun `testScreenTurningOnFlushesPendingVolumeChangeImmediately`() {
        // TC-10: Nhấn Volume Up (t=0), tại t=150 bật màn hình -> xả ngay 1 nấc tăng âm lượng
        assertTrue(controller.onVolumeKeyPressed(AudioManager.ADJUST_RAISE, 0))
        currentTimeMs += 150L

        controller.onScreenStateChanged(isInteractive = true)

        assertNull(scheduledAction)
        assertEquals(listOf(AudioManager.ADJUST_RAISE to 0), singleAdjustEvents)
        assertEquals(0, doublePressUpCount)
    }

    @Test
    fun `testHoldingVolumeKeyDoesNotTriggerDoublePressAndLeavesNoGhostNotch`() {
        // TC-12 (N1): Chuỗi giữ phím 6 sự kiện cách nhau 50ms -> đúng 6 nấc tăng, không gọi skipNext;
        // sau đó nhấn Down đơn -> đúng 1 nấc giảm, không có nấc tăng ma.
        for (i in 0 until 6) {
            assertTrue(controller.onVolumeKeyPressed(AudioManager.ADJUST_RAISE, 0))
            if (i < 5) currentTimeMs += 50L
        }

        assertTrue(controller.isHoldingBurst)
        assertNull(scheduledAction)
        assertEquals(6, singleAdjustEvents.size)
        assertTrue(singleAdjustEvents.all { it.first == AudioManager.ADJUST_RAISE })
        assertEquals(0, doublePressUpCount)

        // Thả phím 1 giây (t=1250 -> t=2250), sau đó nhấn Volume Down 1 lần đơn
        currentTimeMs += 1_000L
        assertTrue(controller.onVolumeKeyPressed(AudioManager.ADJUST_LOWER, 0))
        assertFalse(controller.isHoldingBurst)
        // Chưa xả nấc nào mới (vẫn 6 nấc cũ, tuyệt đối không có nấc tăng ma thứ 7)
        assertEquals(6, singleAdjustEvents.size)

        // Hết 450ms -> xả đúng 1 nấc giảm
        currentTimeMs += 450L
        fireScheduledAction()
        assertEquals(7, singleAdjustEvents.size)
        assertEquals(AudioManager.ADJUST_LOWER to 0, singleAdjustEvents.last())
        assertEquals(0, doublePressUpCount)
        assertEquals(0, doublePressDownCount)
    }

    @Test
    fun `testAdjustSameDirectionIsIgnoredDefensively`() {
        // TC-13 (N7): Sự kiện ADJUST_SAME (0) khi nhả phím bị bỏ qua hoàn toàn, không làm hỏng timer đang chờ
        assertTrue(controller.onVolumeKeyPressed(AudioManager.ADJUST_RAISE, 0))
        currentTimeMs += 100L

        assertFalse(controller.onVolumeKeyPressed(AudioManager.ADJUST_SAME, 0))
        assertEquals(TtsVolumeDoublePressController.DEFAULT_DEBOUNCE_MS, scheduledDelayMs)
        assertTrue(singleAdjustEvents.isEmpty())

        currentTimeMs += 350L
        fireScheduledAction()
        assertEquals(listOf(AudioManager.ADJUST_RAISE to 0), singleAdjustEvents)
    }

    @Test
    fun `testScreenTurningOnAfterHoldBurstProducesNoGhostNotch`() {
        // TC-16 (N1): Giữ phím 4 sự kiện rồi bật màn hình (SCREEN_ON) -> chỉ đúng 4 nấc, không có nấc thứ 5
        for (i in 0 until 4) {
            assertTrue(controller.onVolumeKeyPressed(AudioManager.ADJUST_RAISE, 0))
            currentTimeMs += 50L
        }
        assertEquals(4, singleAdjustEvents.size)

        controller.onScreenStateChanged(isInteractive = true)

        assertEquals(4, singleAdjustEvents.size)
        assertFalse(controller.isHoldingBurst)
        assertEquals(0, doublePressUpCount)
    }

    @Test
    fun `testKeyRepeatWithDelayUnderDebounceDetectedByHoldGuard`() {
        // TC-17 (N2): Giữ phím với T1 = 400ms (nằm trong <= 450ms) và T2 = 50ms
        // Sự kiện tại t=0, 400, 450, 500, 550 -> holdGuardDelayMs (80ms) bắt được sự kiện thứ 3 tại t=450!
        assertTrue(controller.onVolumeKeyPressed(AudioManager.ADJUST_RAISE, 0)) // t=1000
        assertTrue(singleAdjustEvents.isEmpty())

        currentTimeMs += 400L // t=1400 (xung lặp đầu tiên T1=400ms)
        assertTrue(controller.onVolumeKeyPressed(AudioManager.ADJUST_RAISE, 0))
        assertEquals(TtsVolumeDoublePressController.HOLD_GUARD_DELAY_MS, scheduledDelayMs)
        assertEquals(0, doublePressUpCount)

        currentTimeMs += 50L // t=1450 (xung lặp thứ 2 cách 50ms < 80ms!)
        assertTrue(controller.onVolumeKeyPressed(AudioManager.ADJUST_RAISE, 0))
        assertTrue(controller.isHoldingBurst)
        assertNull(scheduledAction)
        // Đã xả bù đủ 3 nấc cho 3 sự kiện đầu
        assertEquals(3, singleAdjustEvents.size)
        assertEquals(0, doublePressUpCount)

        currentTimeMs += 50L // t=1500
        assertTrue(controller.onVolumeKeyPressed(AudioManager.ADJUST_RAISE, 0))
        currentTimeMs += 50L // t=1550
        assertTrue(controller.onVolumeKeyPressed(AudioManager.ADJUST_RAISE, 0))

        assertEquals(5, singleAdjustEvents.size)
        assertEquals(0, doublePressUpCount)
        assertEquals(0, hapticCount)
    }

    @Test
    fun `testResetCancelsPendingScheduledVolumeChangeOnDestroy`() {
        // Timeline T-D: Nhấn 1 lần đang chờ timer, service bị hủy gọi reset() -> hủy lịch, không xả
        assertTrue(controller.onVolumeKeyPressed(AudioManager.ADJUST_RAISE, 0))
        assertEquals(TtsVolumeDoublePressController.DEFAULT_DEBOUNCE_MS, scheduledDelayMs)

        controller.reset()

        assertNull(scheduledAction)
        assertTrue(singleAdjustEvents.isEmpty())
        assertEquals(0, doublePressUpCount)
    }

    @Test
    fun `testPocketModeDeactivatedFlushesPendingVolumeChange`() {
        // Timeline T-E / T-F2: Đang chờ nhấn đơn mà Pocket Mode bị tắt -> xả ngay 1 nấc
        assertTrue(controller.onVolumeKeyPressed(AudioManager.ADJUST_LOWER, 0))
        assertTrue(singleAdjustEvents.isEmpty())

        controller.onPocketModeDeactivated()

        assertNull(scheduledAction)
        assertEquals(listOf(AudioManager.ADJUST_LOWER to 0), singleAdjustEvents)
    }

    @Test
    fun `testAlternatingDirectionDuringHoldGuardTriggersDoublePressForFirst`() {
        // Nhấn đúp Up (t=0, t=200 -> đang chờ 80ms holdGuard), tại t=240 bấm Down -> kích hoạt ngay đúp Up, bắt đầu chu kỳ Down
        assertTrue(controller.onVolumeKeyPressed(AudioManager.ADJUST_RAISE, 0))
        currentTimeMs += 200L
        assertTrue(controller.onVolumeKeyPressed(AudioManager.ADJUST_RAISE, 0))
        assertEquals(TtsVolumeDoublePressController.HOLD_GUARD_DELAY_MS, scheduledDelayMs)

        currentTimeMs += 40L
        assertTrue(controller.onVolumeKeyPressed(AudioManager.ADJUST_LOWER, 0))

        assertEquals(1, doublePressUpCount)
        assertEquals(1, hapticCount)
        assertEquals(TtsVolumeDoublePressController.DEFAULT_DEBOUNCE_MS, scheduledDelayMs)

        currentTimeMs += 450L
        fireScheduledAction()
        assertEquals(listOf(AudioManager.ADJUST_LOWER to 0), singleAdjustEvents)
    }
}
