package com.personal.apptruyen.tts.vieneu

import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class VieNeuOnnxSynthesizerFlushTest {
    // TC-07: Speed-aware flush cadence & 1-layer sessAc thread cap
    @Test
    fun `TC-07 computeTargetFlushFrames respects speed and real buffered lead without 25-frame stalls and caps sessAc threads`() {
        // Lead-in: 4 at <= 1.15x, 6 at > 1.15x
        assertEquals(4, computeTargetFlushFrames(hasEmitted = false, bufferedLeadSec = 0.0f, playbackSpeed = 1.0f, chunkCap = 25))
        assertEquals(4, computeTargetFlushFrames(hasEmitted = false, bufferedLeadSec = 0.0f, playbackSpeed = 1.15f, chunkCap = 25))
        assertEquals(6, computeTargetFlushFrames(hasEmitted = false, bufferedLeadSec = 0.0f, playbackSpeed = 1.4f, chunkCap = 25))
        assertEquals(6, computeTargetFlushFrames(hasEmitted = false, bufferedLeadSec = 0.0f, playbackSpeed = 2.0f, chunkCap = 25))
        // Respects small chunkCap < 4
        assertEquals(2, computeTargetFlushFrames(hasEmitted = false, bufferedLeadSec = 0.0f, playbackSpeed = 1.4f, chunkCap = 2))

        // Steady-state progression: 4 / 6 / 8 / 10 (NEVER 25!)
        val speeds = listOf(1.0f, 1.15f, 1.4f, 2.0f)
        for (speed in speeds) {
            assertEquals(4, computeTargetFlushFrames(true, 0.0f, speed, 25))
            assertEquals(4, computeTargetFlushFrames(true, 0.39f, speed, 25))
            assertEquals(6, computeTargetFlushFrames(true, 0.40f, speed, 25))
            assertEquals(6, computeTargetFlushFrames(true, 0.84f, speed, 25))
            assertEquals(8, computeTargetFlushFrames(true, 0.85f, speed, 25))
            assertEquals(8, computeTargetFlushFrames(true, 1.49f, speed, 25))
            assertEquals(10, computeTargetFlushFrames(true, 1.50f, speed, 25))
            assertEquals(10, computeTargetFlushFrames(true, 5.0f, speed, 25))
            assertEquals(10, computeTargetFlushFrames(true, 10.0f, speed, 25))
            // Small chunkCap clamp
            assertEquals(2, computeTargetFlushFrames(true, 0.0f, speed, 2))
            assertEquals(2, computeTargetFlushFrames(true, 5.0f, speed, 2))
        }

        // Acoustic 1-layer intra-op thread cap: 1 -> 1; 2, 4, 6 -> 2
        assertEquals(1, computeAcousticIntraOpThreads(1))
        assertEquals(2, computeAcousticIntraOpThreads(2))
        assertEquals(2, computeAcousticIntraOpThreads(4))
        assertEquals(2, computeAcousticIntraOpThreads(6))

        // Bounded ORT spin-wait controls
        assertEquals("1", resolveIntraOpSpinControl())
        assertEquals("500", resolveIntraOpSpinDurationUs())
        assertEquals("0", resolveInterOpSpinControl())
    }

    // TC-08: ReusableKvSlot direct FloatBuffer pooling & exact OnnxTensor NIO invariants
    @Test
    fun `TC-08 ReusableKvSlot reuses direct buffer, grows geometrically, and enforces position 0 and exact limit`() {
        val slot = ReusableKvSlot()

        fun makeSrc(
            count: Int,
            seed: Float,
        ): java.nio.FloatBuffer =
            ByteBuffer
                .allocateDirect(count * Float.SIZE_BYTES)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer()
                .apply {
                    for (i in 0 until count) put(seed + i)
                    flip()
                }

        fun readAll(buf: java.nio.FloatBuffer): FloatArray {
            val dup = buf.duplicate()
            val arr = FloatArray(dup.remaining())
            dup.get(arr)
            return arr
        }

        // 100 elements -> allocates >= 100
        val src100 = makeSrc(100, 1.0f)
        slot.copyFrom(src100, longArrayOf(1L, 4L, 5L, 5L))
        assertTrue(slot.buffer.isDirect)
        assertEquals(ByteOrder.nativeOrder(), slot.buffer.order())
        assertEquals(0, slot.buffer.position())
        assertEquals(100, slot.buffer.limit())
        assertEquals(100, slot.buffer.remaining())
        assertArrayEquals(longArrayOf(1L, 4L, 5L, 5L), slot.shape)
        assertArrayEquals(FloatArray(100) { 1.0f + it }, readAll(slot.buffer), 0f)

        // 200 elements -> grows to >= 200
        val src200 = makeSrc(200, 10.0f)
        slot.copyFrom(src200, longArrayOf(1L, 4L, 10L, 5L))
        assertTrue(slot.buffer.isDirect)
        assertEquals(0, slot.buffer.position())
        assertEquals(200, slot.buffer.limit())
        assertEquals(200, slot.buffer.remaining())
        assertArrayEquals(FloatArray(200) { 10.0f + it }, readAll(slot.buffer), 0f)

        // 400 elements -> grows to >= 400
        val src400 = makeSrc(400, 100.0f)
        slot.copyFrom(src400, longArrayOf(1L, 4L, 20L, 5L))
        val bufAt400 = slot.buffer
        assertTrue(bufAt400.isDirect)
        assertEquals(0, bufAt400.position())
        assertEquals(400, bufAt400.limit())
        assertEquals(400, bufAt400.remaining())
        assertArrayEquals(FloatArray(400) { 100.0f + it }, readAll(bufAt400), 0f)

        // 150 elements -> MUST reuse exact same underlying FloatBuffer with limit=150
        val src150 = makeSrc(150, 500.0f)
        slot.copyFrom(src150, longArrayOf(1L, 4L, 7L, 5L))
        assertSame(bufAt400, slot.buffer, "Smaller copyFrom must reuse existing direct FloatBuffer")
        assertEquals(0, slot.buffer.position())
        assertEquals(150, slot.buffer.limit())
        assertEquals(150, slot.buffer.remaining())
        assertArrayEquals(FloatArray(150) { 500.0f + it }, readAll(slot.buffer), 0f)
    }

    @Test
    fun `loadGeneration is decoupled from streamEpoch and unloadIfGenerationMatches respects expected generation`() =
        runTest {
            val synthesizer = VieNeuOnnxSynthesizer(mockk<ISynthesisPerformanceHint>(relaxed = true))
            val initialGen = synthesizer.currentLoadGeneration()
            val initialEpoch = synthesizer.currentStreamEpoch()

            synthesizer.markLoadedForTest(true)
            assertTrue(synthesizer.isLoaded())
            assertEquals(initialGen, synthesizer.currentLoadGeneration())

            // Mismatched generation must NOT unload
            synthesizer.unloadIfGenerationMatches(initialGen + 1L)
            assertTrue(synthesizer.isLoaded())
            assertEquals(initialEpoch, synthesizer.currentStreamEpoch())

            // Matching generation unloads and bumps streamEpoch (NOT loadGeneration)
            synthesizer.unloadIfGenerationMatches(initialGen)
            assertFalse(synthesizer.isLoaded())
            assertEquals(initialGen, synthesizer.currentLoadGeneration())
            assertEquals(initialEpoch + 1L, synthesizer.currentStreamEpoch())

            // bumpLoadGeneration increments lifecycle generation independently
            assertEquals(initialGen + 1L, synthesizer.bumpLoadGeneration())
            assertEquals(initialEpoch + 1L, synthesizer.currentStreamEpoch())
        }
}
