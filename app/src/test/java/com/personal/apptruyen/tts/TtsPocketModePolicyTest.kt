package com.personal.apptruyen.tts

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Unit tests cho [TtsPocketModePolicy] bao phủ toàn bộ 6 trạng thái của [TtsPlaybackStateMachine.State]
 * (TC-02, TC-03, TC-14, TC-15).
 */
class TtsPocketModePolicyTest {

    @Test
    fun `testSessionActiveForPlayingAndBuffering`() {
        assertTrue(TtsPocketModePolicy.isSessionActive(TtsPlaybackStateMachine.State.Playing))
        assertTrue(TtsPocketModePolicy.isSessionActive(TtsPlaybackStateMachine.State.BufferingAutoAdvance))
    }

    @Test
    fun `testSessionActiveForPausedStates`() {
        assertTrue(TtsPocketModePolicy.isSessionActive(TtsPlaybackStateMachine.State.Paused))
        assertTrue(TtsPocketModePolicy.isSessionActive(TtsPlaybackStateMachine.State.PausedDuringAutoAdvance))
    }

    @Test
    fun `testSessionInactiveForIdleAndEnded`() {
        assertFalse(TtsPocketModePolicy.isSessionActive(TtsPlaybackStateMachine.State.Idle))
        assertFalse(TtsPocketModePolicy.isSessionActive(TtsPlaybackStateMachine.State.Ended))
    }

    @Test
    fun `testShouldEnablePocketModeRequiresAllThreeConditions`() {
        // TC-14 & TC-15: Chỉ bật khi cả 3 điều kiện đều thỏa mãn
        for (state in listOf(
            TtsPlaybackStateMachine.State.Playing,
            TtsPlaybackStateMachine.State.BufferingAutoAdvance,
            TtsPlaybackStateMachine.State.Paused,
            TtsPlaybackStateMachine.State.PausedDuringAutoAdvance,
        )) {
            assertTrue(
                TtsPocketModePolicy.shouldEnablePocketMode(
                    isScreenOff = true,
                    isFeatureEnabled = true,
                    state = state,
                ),
            )
            assertFalse(
                TtsPocketModePolicy.shouldEnablePocketMode(
                    isScreenOff = false,
                    isFeatureEnabled = true,
                    state = state,
                ),
            )
            assertFalse(
                TtsPocketModePolicy.shouldEnablePocketMode(
                    isScreenOff = true,
                    isFeatureEnabled = false,
                    state = state,
                ),
            )
        }

        for (inactiveState in listOf(
            TtsPlaybackStateMachine.State.Idle,
            TtsPlaybackStateMachine.State.Ended,
        )) {
            assertFalse(
                TtsPocketModePolicy.shouldEnablePocketMode(
                    isScreenOff = true,
                    isFeatureEnabled = true,
                    state = inactiveState,
                ),
            )
        }
    }

    @Test
    fun `testResolveDoublePressDownActionForPlayingAndBuffering`() {
        // TC-02: Đang phát hoặc đang chờ nạp chương tự động -> nhấn đúp Down sẽ PAUSE
        assertEquals(
            TtsPocketModePolicy.DoublePressDownAction.PAUSE,
            TtsPocketModePolicy.resolveDoublePressDownAction(TtsPlaybackStateMachine.State.Playing),
        )
        assertEquals(
            TtsPocketModePolicy.DoublePressDownAction.PAUSE,
            TtsPocketModePolicy.resolveDoublePressDownAction(TtsPlaybackStateMachine.State.BufferingAutoAdvance),
        )
    }

    @Test
    fun `testResolveDoublePressDownActionForPausedStates`() {
        // TC-03: Đang tạm dừng -> nhấn đúp Down sẽ PLAY; Idle/Ended -> NONE
        assertEquals(
            TtsPocketModePolicy.DoublePressDownAction.PLAY,
            TtsPocketModePolicy.resolveDoublePressDownAction(TtsPlaybackStateMachine.State.Paused),
        )
        assertEquals(
            TtsPocketModePolicy.DoublePressDownAction.PLAY,
            TtsPocketModePolicy.resolveDoublePressDownAction(TtsPlaybackStateMachine.State.PausedDuringAutoAdvance),
        )
        assertEquals(
            TtsPocketModePolicy.DoublePressDownAction.NONE,
            TtsPocketModePolicy.resolveDoublePressDownAction(TtsPlaybackStateMachine.State.Idle),
        )
        assertEquals(
            TtsPocketModePolicy.DoublePressDownAction.NONE,
            TtsPocketModePolicy.resolveDoublePressDownAction(TtsPlaybackStateMachine.State.Ended),
        )
    }

    @Test
    fun `TC-11 shouldRunSilentPlayer disables silent loop during active VieNeu playback and preserves System plus BufferingAutoAdvance`() {
        val systemExpected =
            mapOf(
                TtsPlaybackStateMachine.State.Playing to true,
                TtsPlaybackStateMachine.State.Paused to true,
                TtsPlaybackStateMachine.State.BufferingAutoAdvance to true,
                TtsPlaybackStateMachine.State.PausedDuringAutoAdvance to true,
                TtsPlaybackStateMachine.State.Idle to false,
                TtsPlaybackStateMachine.State.Ended to false,
            )
        val vieNeuExpected =
            mapOf(
                TtsPlaybackStateMachine.State.Playing to false,
                TtsPlaybackStateMachine.State.Paused to false,
                TtsPlaybackStateMachine.State.BufferingAutoAdvance to true,
                TtsPlaybackStateMachine.State.PausedDuringAutoAdvance to false,
                TtsPlaybackStateMachine.State.Idle to false,
                TtsPlaybackStateMachine.State.Ended to false,
            )

        for (state in TtsPlaybackStateMachine.State.entries) {
            assertEquals(
                systemExpected.getValue(state),
                TtsPocketModePolicy.shouldRunSilentPlayer(TtsEngineMode.SYSTEM, state),
                "SYSTEM mismatch for $state",
            )
            assertEquals(
                vieNeuExpected.getValue(state),
                TtsPocketModePolicy.shouldRunSilentPlayer(TtsEngineMode.VIENEU_TURBO, state),
                "VIENEU_TURBO mismatch for $state",
            )
        }
    }
}
