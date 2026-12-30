package com.personal.apptruyen.tts

/**
 * Chính sách nghiệp vụ thuần Kotlin quyết định trạng thái kích hoạt Pocket Mode (điều khiển bằng phím
 * âm lượng khi tắt màn hình bỏ túi) và hành động tương ứng khi nhấn đúp phím Giảm âm lượng.
 */
object TtsPocketModePolicy {
    enum class DoublePressDownAction {
        PAUSE,
        PLAY,
        NONE,
    }

    fun isSessionActive(state: TtsPlaybackStateMachine.State): Boolean =
        state != TtsPlaybackStateMachine.State.Idle &&
            state != TtsPlaybackStateMachine.State.Ended

    fun shouldEnablePocketMode(
        isScreenOff: Boolean,
        isFeatureEnabled: Boolean,
        state: TtsPlaybackStateMachine.State,
    ): Boolean = isScreenOff && isFeatureEnabled && isSessionActive(state)

    fun resolveDoublePressDownAction(state: TtsPlaybackStateMachine.State): DoublePressDownAction =
        when (state) {
            TtsPlaybackStateMachine.State.Playing,
            TtsPlaybackStateMachine.State.BufferingAutoAdvance,
            -> DoublePressDownAction.PAUSE
            TtsPlaybackStateMachine.State.Paused,
            TtsPlaybackStateMachine.State.PausedDuringAutoAdvance,
            -> DoublePressDownAction.PLAY
            TtsPlaybackStateMachine.State.Idle,
            TtsPlaybackStateMachine.State.Ended,
            -> DoublePressDownAction.NONE
        }

    fun shouldRunSilentPlayer(
        activeEngineMode: TtsEngineMode,
        state: TtsPlaybackStateMachine.State,
    ): Boolean =
        when (activeEngineMode) {
            TtsEngineMode.SYSTEM -> isSessionActive(state)
            TtsEngineMode.VIENEU_TURBO -> state == TtsPlaybackStateMachine.State.BufferingAutoAdvance
        }
}
