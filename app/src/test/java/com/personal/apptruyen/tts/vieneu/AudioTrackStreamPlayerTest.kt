package com.personal.apptruyen.tts.vieneu

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
class AudioTrackStreamPlayerTest {
    private class FakeAudioTrackAdapter(
        override val bufferSizeInFrames: Int = 24_000,
        private val blockWriteLatch: CountDownLatch? = null,
        private val writeEnteredLatch: CountDownLatch? = null,
        private val autoAdvanceHeadOnWrite: Boolean = true,
    ) : AudioTrackAdapter {
        val events = Collections.synchronizedList(mutableListOf<String>())
        val writtenSamples = Collections.synchronizedList(mutableListOf<FloatArray>())
        val headPosition = AtomicInteger(0)
        var startThresholdConfigured: Int = -1
        var releaseCount = AtomicInteger(0)
        var pauseCount = AtomicInteger(0)
        var flushCount = AtomicInteger(0)

        override fun setStartThresholdInFrames(frames: Int) {
            startThresholdConfigured = frames
        }

        override fun play() {
            events += "play"
        }

        override fun writeBlocking(
            pcm: FloatArray,
            offset: Int,
            size: Int,
        ): Int {
            events += "write_enter"
            writeEnteredLatch?.countDown()
            if (blockWriteLatch != null) {
                blockWriteLatch.await(3, TimeUnit.SECONDS)
                events += "write_exit_after_unblock"
                return 0
            }
            val slice = pcm.copyOfRange(offset, offset + size)
            writtenSamples += slice
            if (autoAdvanceHeadOnWrite) {
                headPosition.addAndGet(size)
            }
            events += "write_exit"
            return size
        }

        override fun pause() {
            pauseCount.incrementAndGet()
            events += "pause"
        }

        override fun flush() {
            flushCount.incrementAndGet()
            headPosition.set(0)
            events += "flush"
            blockWriteLatch?.countDown()
        }

        override fun getPlaybackHeadPosition(): Int = headPosition.get()

        override fun setPlaybackParams(
            speed: Float,
            pitch: Float,
        ) {
            events += "params($speed,$pitch)"
        }

        override fun release() {
            releaseCount.incrementAndGet()
            events += "release"
        }
    }

    @Test
    fun `short utterance below bufferSizeInFrames pads zero-silence up to bufferSizeInFrames and drains completely`() =
        runTest {
            val adapter = FakeAudioTrackAdapter(bufferSizeInFrames = 24_000, autoAdvanceHeadOnWrite = true)
            val player =
                AudioTrackStreamPlayer(
                    track = adapter,
                    writerDispatcher = Dispatchers.IO,
                    pollDelayMs = 1L,
                )

            player.startUtterance(this, speed = 1.0f, pitch = 1.0f)
            // Simulate short 4-frame MOSS lead-in ("Được." = 4 * 3840 = 15,360 frames < 24,000)
            val shortChunk = FloatArray(15_360) { 0.25f }
            player.enqueuePcm(shortChunk)
            player.finishUtteranceAndAwaitDrain(speed = 1.0f)

            val totalWritten = adapter.writtenSamples.sumOf { it.size }
            assertEquals(24_000, totalWritten)
            // First write is real speech, second write is zero-silence pad (8,640 zeros)
            assertEquals(2, adapter.writtenSamples.size)
            assertEquals(15_360, adapter.writtenSamples[0].size)
            assertEquals(8_640, adapter.writtenSamples[1].size)
            assertTrue(adapter.writtenSamples[1].all { it == 0f })

            player.release()
            assertEquals(1, adapter.releaseCount.get())
        }

    @Test
    fun `pinned release during active WRITE_BLOCKING calls pause and flush strictly before deferred release and is idempotent`() =
        runTest {
            val writeEntered = CountDownLatch(1)
            val blockWrite = CountDownLatch(1)
            val adapter =
                FakeAudioTrackAdapter(
                    bufferSizeInFrames = 24_000,
                    blockWriteLatch = blockWrite,
                    writeEnteredLatch = writeEntered,
                    autoAdvanceHeadOnWrite = false,
                )
            val player =
                AudioTrackStreamPlayer(
                    track = adapter,
                    writerDispatcher = Dispatchers.IO,
                    pollDelayMs = 1L,
                )

            player.startUtterance(this, speed = 1.0f, pitch = 1.0f)
            player.enqueuePcm(FloatArray(4_000) { 0.1f })
            assertTrue(writeEntered.await(3, TimeUnit.SECONDS), "Writer should enter WRITE_BLOCKING")

            // Synchronous non-blocking release() while IO thread is inside WRITE_BLOCKING
            player.release()
            // Duplicate release() must be a safe no-op without touching track again
            player.release()

            // Wait briefly for IO writer finally { exitTrackUse() } to run deferred release
            val deadline = System.currentTimeMillis() + 3_000L
            while (adapter.releaseCount.get() == 0 && System.currentTimeMillis() < deadline) {
                Thread.sleep(5)
            }

            assertEquals(1, adapter.pauseCount.get())
            assertEquals(1, adapter.flushCount.get())
            assertEquals(1, adapter.releaseCount.get())

            val pauseIdx = adapter.events.indexOf("pause")
            val flushIdx = adapter.events.indexOf("flush")
            val releaseIdx = adapter.events.indexOf("release")
            assertTrue(pauseIdx >= 0 && flushIdx > pauseIdx && releaseIdx > flushIdx, "Events: ${adapter.events}")
        }

    @Test
    fun `stopImmediate halts audio via pause plus flush and does not prematurely release track`() =
        runTest {
            val adapter = FakeAudioTrackAdapter(bufferSizeInFrames = 24_000, autoAdvanceHeadOnWrite = false)
            val player =
                AudioTrackStreamPlayer(
                    track = adapter,
                    writerDispatcher = Dispatchers.IO,
                    pollDelayMs = 1L,
                )

            player.startUtterance(this, speed = 1.0f, pitch = 1.0f)
            player.enqueuePcm(FloatArray(48_000) { 0.2f })
            assertEquals(1.0f, player.bufferedLeadSeconds(1.0f), 0.01f)

            player.stopImmediate()
            assertEquals(0.0f, player.bufferedLeadSeconds(1.0f), 0.001f)
            assertEquals(1, adapter.pauseCount.get())
            assertEquals(1, adapter.flushCount.get())
            assertEquals(0, adapter.releaseCount.get())

            // Can still start a subsequent utterance after stopImmediate()
            adapter.headPosition.set(0)
            player.startUtterance(this, speed = 1.5f, pitch = 1.0f)
            val drainJob =
                async {
                    player.enqueuePcm(FloatArray(24_000) { 0.3f })
                    adapter.headPosition.set(24_000)
                    player.finishUtteranceAndAwaitDrain(speed = 1.5f)
                }
            drainJob.await()
            assertFalse(adapter.releaseCount.get() > 0)
            player.release()
            assertEquals(1, adapter.releaseCount.get())
        }
}
