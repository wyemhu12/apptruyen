package com.personal.apptruyen.tts

import io.kotest.property.Arb
import io.kotest.property.PropTestConfig
import io.kotest.property.arbitrary.element
import io.kotest.property.arbitrary.int
import io.kotest.property.arbitrary.list
import io.kotest.property.arbitrary.set
import io.kotest.property.checkAll
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TtsPlaybackStateMachinePropertyTest {

    private sealed interface Action {
        data object Play : Action

        data object Pause : Action

        data object Stop : Action

        data object StartAutoAdvance : Action

        data object ContentLoaded : Action

        data object AdvanceShort : Action

        data object AdvancePastTimeout : Action
    }

    private val actionArb: Arb<Action> =
        Arb.element(
            Action.Play,
            Action.Pause,
            Action.Stop,
            Action.StartAutoAdvance,
            Action.ContentLoaded,
            Action.AdvanceShort,
            Action.AdvancePastTimeout,
        )

    @Test
    fun `state machine preserves playWhenReady, one-shot suppressNextPlay, and timeout invariants`() =
        runTest {
            val testScope = this
            checkAll(PropTestConfig(seed = 20261229L, iterations = 75), Arb.list(actionArb, range = 1..25)) { actions ->
                var timeoutCount = 0
                val sm =
                    TtsPlaybackStateMachine(
                        scope = testScope,
                        autoAdvanceTimeoutMs = 10_000L,
                        onTimeout = { timeoutCount += 1 },
                    )

                for (action in actions) {
                    val stateBefore = sm.state
                    val suppressBefore = sm.suppressNextPlay
                    val timeoutsBefore = timeoutCount

                    when (action) {
                        Action.Play -> {
                            val allowed = sm.onPlayRequested()
                            if (suppressBefore) {
                                assertFalse(allowed)
                                assertEquals(TtsPlaybackStateMachine.State.Paused, sm.state)
                                assertFalse(sm.suppressNextPlay)
                            } else {
                                assertTrue(allowed)
                                assertEquals(TtsPlaybackStateMachine.State.Playing, sm.state)
                            }
                        }
                        Action.Pause -> {
                            sm.onPauseRequested()
                            assertFalse(sm.suppressNextPlay)
                        }
                        Action.Stop -> {
                            sm.onStopRequested()
                            assertEquals(TtsPlaybackStateMachine.State.Idle, sm.state)
                            assertFalse(sm.suppressNextPlay)
                        }
                        Action.StartAutoAdvance -> {
                            sm.startAutoAdvanceBuffering()
                            assertEquals(TtsPlaybackStateMachine.State.BufferingAutoAdvance, sm.state)
                            assertFalse(sm.suppressNextPlay)
                        }
                        Action.ContentLoaded -> {
                            sm.onAutoAdvanceContentLoaded()
                            if (stateBefore == TtsPlaybackStateMachine.State.PausedDuringAutoAdvance) {
                                assertEquals(TtsPlaybackStateMachine.State.Paused, sm.state)
                                assertTrue(sm.suppressNextPlay)
                            } else {
                                assertFalse(sm.suppressNextPlay)
                            }
                        }
                        Action.AdvanceShort -> {
                            advanceTimeBy(1_000L)
                            runCurrent()
                        }
                        Action.AdvancePastTimeout -> {
                            advanceTimeBy(10_001L)
                            runCurrent()
                            if (stateBefore != TtsPlaybackStateMachine.State.BufferingAutoAdvance) {
                                assertEquals(timeoutsBefore, timeoutCount)
                            }
                        }
                    }

                    val expectedActive =
                        sm.state == TtsPlaybackStateMachine.State.Playing ||
                            sm.state == TtsPlaybackStateMachine.State.BufferingAutoAdvance
                    assertEquals(expectedActive, sm.isActiveOrBuffering)
                    assertEquals(sm.isActiveOrBuffering, sm.playWhenReady)
                    if (sm.suppressNextPlay) {
                        assertEquals(TtsPlaybackStateMachine.State.Paused, sm.state)
                    }
                }

                // Always cancel pending 10s auto-advance timeout job before the next checkAll iteration.
                sm.onStopRequested()
                runCurrent()
            }
        }

    @Test
    fun `speakable index helpers and shouldProcessUtteranceDone satisfy boundary invariants`() =
        runTest {
            checkAll(
                PropTestConfig(seed = 20261229L, iterations = 75),
                Arb.int(-2..12),
                Arb.int(0..12),
                Arb.set(Arb.int(0..11), range = 0..8),
            ) { fromIdx, total, skipped ->
                val next = TtsPlaybackStateMachine.findNextSpeakableIndex(fromIdx, total, skipped)
                val expectedNext =
                    if (total <= 0) {
                        null
                    } else {
                        (fromIdx.coerceAtLeast(0) until total).firstOrNull { it !in skipped }
                    }
                assertEquals(expectedNext, next)

                val prev = TtsPlaybackStateMachine.findPrevSpeakableIndex(fromIdx, skipped)
                val expectedPrev = (fromIdx downTo 0).firstOrNull { it !in skipped }
                assertEquals(expectedPrev, prev)

                if (fromIdx >= 0) {
                    assertTrue(TtsPlaybackStateMachine.shouldProcessUtteranceDone("paragraph_$fromIdx", fromIdx, true))
                    assertFalse(TtsPlaybackStateMachine.shouldProcessUtteranceDone("paragraph_$fromIdx", fromIdx, false))
                    assertFalse(TtsPlaybackStateMachine.shouldProcessUtteranceDone("paragraph_${fromIdx + 1}", fromIdx, true))
                    assertNull(TtsPlaybackStateMachine.findNextSpeakableIndex(fromIdx, 0, skipped))
                }
            }
        }
}
