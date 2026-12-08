package com.personal.apptruyen.tts

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class TtsPlaybackStateMachineTest {
    @Test
    fun `TC-12 findNextSpeakableIndex and findPrevSpeakableIndex skip credit indices and honor inclusive boundaries`() {
        val skipped = setOf(0, 3)

        // Forward: skips 0 -> 1, inclusive on non-skipped 1 -> 1, skips 3 -> 4, out-of-range -> null
        assertEquals(1, TtsPlaybackStateMachine.findNextSpeakableIndex(0, 5, skipped))
        assertEquals(1, TtsPlaybackStateMachine.findNextSpeakableIndex(1, 5, skipped))
        assertEquals(4, TtsPlaybackStateMachine.findNextSpeakableIndex(3, 5, skipped))
        assertNull(TtsPlaybackStateMachine.findNextSpeakableIndex(5, 5, skipped))

        // Trailing skipped paragraph returns null when searching from index 3 onward
        val skippedWithTail = setOf(0, 3, 4)
        assertNull(TtsPlaybackStateMachine.findNextSpeakableIndex(3, 5, skippedWithTail))

        // Backward: inclusive on non-skipped 2 -> 2, skips 3 -> 2, skips 0 -> null, negative -> null
        assertEquals(2, TtsPlaybackStateMachine.findPrevSpeakableIndex(2, skipped))
        assertEquals(2, TtsPlaybackStateMachine.findPrevSpeakableIndex(3, skipped))
        assertNull(TtsPlaybackStateMachine.findPrevSpeakableIndex(0, skipped))
        assertNull(TtsPlaybackStateMachine.findPrevSpeakableIndex(-1, skipped))

        // Degenerate empty chapter and negative start index
        assertNull(TtsPlaybackStateMachine.findNextSpeakableIndex(0, 0, emptySet()))
        assertEquals(1, TtsPlaybackStateMachine.findNextSpeakableIndex(-2, 5, skipped))
    }
}
