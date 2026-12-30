package com.personal.apptruyen.tts.vieneu

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

@OptIn(ExperimentalCoroutinesApi::class)
class AudioTrackStreamPlayerTest {
    private class FakeAudioTrackAdapter(
        override val bufferSizeInFrames: Int = 96_000,
        private val blockWriteLatch: CountDownLatch? = null,
        private val writeEnteredLatch: CountDownLatch? = null,
        private val autoAdvanceHeadOnWrite: Boolean = true,
        private val onHeadReadHook: (() -> Unit)? = null,
    ) : AudioTrackAdapter {
        val events = Collections.synchronizedList(mutableListOf<String>())
        val writtenSamples = Collections.synchronizedList(mutableListOf<ShortArray>())
        val headPosition = AtomicInteger(0)
        var startThresholdConfigured: Int = -1
        var releaseCount = AtomicInteger(0)
        var pauseCount = AtomicInteger(0)
        var flushCount = AtomicInteger(0)
        var playCount = AtomicInteger(0)
        var underrunCount = AtomicInteger(0)

        override fun setStartThresholdInFrames(frames: Int) {
            startThresholdConfigured = frames
        }

        override fun play() {
            playCount.incrementAndGet()
            events += "play"
        }

        override fun writeBlocking(
            pcm: ShortArray,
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

        override fun getPlaybackHeadPosition(): Int {
            val value = headPosition.get()
            onHeadReadHook?.invoke()
            return value
        }

        override fun getUnderrunCount(): Int = underrunCount.get()

        override fun release() {
            releaseCount.incrementAndGet()
            events += "release"
        }
    }

    private fun generateSinePcm16(
        frames: Int,
        freqHz: Double = 440.0,
        sampleRate: Int = 48_000,
        amplitude: Float = 0.7f,
    ): ShortArray {
        val floats =
            FloatArray(frames) { i ->
                (amplitude * sin(2.0 * PI * freqHz * i.toDouble() / sampleRate.toDouble())).toFloat()
            }
        val shorts = ShortArray(frames)
        floatToPcm16SoftLimit(floats, shorts)
        return shorts
    }

    private fun generateSineFloats(
        frames: Int,
        freqHz: Double = 440.0,
        sampleRate: Int = 48_000,
        amplitude: Float = 0.7f,
    ): FloatArray =
        FloatArray(frames) { i ->
            (amplitude * sin(2.0 * PI * freqHz * i.toDouble() / sampleRate.toDouble())).toFloat()
        }

    // TC-01: In-process Sonic time-stretching across 0.5x-2.0x, multi-chunk idempotency, and 1.0x bypass
    @Test
    fun `TC-01 SonicPcmTimeStretcher stretches accurately across 0_5x to 2_0x, is idempotent across chunks, and bypasses at 1_0x`() {
        val input = generateSinePcm16(48_000)

        fun runSingleShot(speed: Float): ShortArray {
            val stretcher = SonicPcmTimeStretcher(48_000)
            assertEquals(0, stretcher.configureAndDrain(speed, 1.0f))
            val (buf, len) = stretcher.process(input, input.size)
            val mainOut = buf.copyOf(len)
            val tailLen = stretcher.drainEndOfStream()
            val tailOut = stretcher.outputShorts.copyOf(tailLen)
            return mainOut + tailOut
        }

        // 1.4x single-shot: 48,000 / 1.4 = ~34,286 ± 10%
        val out14Single = runSingleShot(1.4f)
        assertTrue(out14Single.size in 30_857..37_715, "Expected ~34,286 frames at 1.4x, got ${out14Single.size}")

        // 1.4x across 4 consecutive 12,000-sample chunks: configureAndDrain stays idempotent (returns 0, no intermediate flush)
        val stretcherChunked = SonicPcmTimeStretcher(48_000)
        var chunkedTotal = 0
        for (c in 0 until 4) {
            val drainedBeforeChunk = stretcherChunked.configureAndDrain(1.4f, 1.0f)
            assertEquals(0, drainedBeforeChunk, "Repeated configureAndDrain(1.4f, 1.0f) must be idempotent")
            val slice = input.copyOfRange(c * 12_000, (c + 1) * 12_000)
            val (_, outLen) = stretcherChunked.process(slice, slice.size)
            chunkedTotal += outLen
        }
        chunkedTotal += stretcherChunked.drainEndOfStream()
        assertTrue(chunkedTotal in 30_857..37_715, "Expected ~34,286 chunked frames at 1.4x, got $chunkedTotal")

        // 0.5x: ~96,000 ± 10%
        val out05 = runSingleShot(0.5f)
        assertTrue(out05.size in 86_400..105_600, "Expected ~96,000 frames at 0.5x, got ${out05.size}")

        // 2.0x: ~24,000 ± 10%
        val out20 = runSingleShot(2.0f)
        assertTrue(out20.size in 21_600..26_400, "Expected ~24,000 frames at 2.0x, got ${out20.size}")

        // 1.0x / 1.0x bypass: exact 48,000 frames bit-identical
        val outBypass = runSingleShot(1.0f)
        assertEquals(48_000, outBypass.size)
        assertArrayEquals(input, outBypass)
    }

    // TC-02: Media3 #3623 pitch < 1.0f repeated-EOS hang guard
    @Test
    fun `TC-02 SonicPcmTimeStretcher drainEndOfStream terminates deterministically at pitch below 1_0f`() {
        val input = generateSinePcm16(24_000)
        for (pitch in listOf(0.5f, 0.75f)) {
            val stretcher = SonicPcmTimeStretcher(48_000)
            assertEquals(0, stretcher.configureAndDrain(1.4f, pitch))
            val (_, mainLen) = stretcher.process(input, input.size)
            val eosLen = stretcher.drainEndOfStream()
            val total = mainLen + eosLen
            assertTrue(total in 10_000 until 48_000, "Unexpected total=$total at pitch=$pitch")
            assertFalse(stretcher.configured, "Processor should reset configured=false after drainEndOfStream")

            // Subsequent utterance on same stretcher works cleanly
            assertEquals(0, stretcher.configureAndDrain(1.4f, 1.0f))
            val (_, nextMain) = stretcher.process(input, input.size)
            val nextEos = stretcher.drainEndOfStream()
            assertTrue(nextMain + nextEos in 14_000..20_000, "Subsequent utterance failed at pitch=$pitch")
        }
    }

    // TC-03: Soft-knee limiter headroom & non-finite guard
    @Test
    fun `TC-03 floatToPcm16SoftLimit applies -1dBFS headroom, monotonic soft-knee compression, and non-finite sanitization`() {
        val input =
            floatArrayOf(
                0f,
                0.5f,
                -0.5f,
                1.0f,
                -1.0f,
                3.0f,
                -3.0f,
                Float.NaN,
                Float.POSITIVE_INFINITY,
                Float.NEGATIVE_INFINITY,
            )
        val out = ShortArray(input.size)
        floatToPcm16SoftLimit(input, out)

        assertEquals(0, out[0].toInt())
        assertTrue(abs(out[1].toInt() - 14_598) <= 2, "Expected +0.5f -> ~14598, got ${out[1]}")
        assertTrue(abs(out[2].toInt() + 14_598) <= 2, "Expected -0.5f -> ~-14598, got ${out[2]}")
        assertTrue(out[3].toInt() in 28_000..31_457, "Expected +1.0f soft-limited < 31458, got ${out[3]}")
        assertTrue(out[4].toInt() in -31_457..-28_000, "Expected -1.0f soft-limited > -31458, got ${out[4]}")
        assertTrue(out[5].toInt() > out[3].toInt() && out[5].toInt() <= 31_458, "Expected +3.0f monotonic <= 31458, got ${out[5]}")
        assertTrue(out[6].toInt() < out[4].toInt() && out[6].toInt() >= -31_458, "Expected -3.0f monotonic >= -31458, got ${out[6]}")
        assertEquals(0, out[7].toInt(), "NaN must map to 0")
        assertEquals(0, out[8].toInt(), "+Inf must map to 0")
        assertEquals(0, out[9].toInt(), "-Inf must map to 0")
    }

    // TC-04: Writer-local Kotlin pre-roll deferral, short-utterance start/chunked-pad/drain, empty guard, and pre-roll abort
    @Test
    fun `TC-04 Kotlin preRollQueue defers play and writes until threshold, pads short utterances, guards empty, and isolates pre-roll abort`() =
        runTest {
            // (a) Deferral across chunk 1 (< 21,600 @ 1.4x) -> threshold crossed on chunk 2 -> play strictly before first write
            val adapterA = FakeAudioTrackAdapter(bufferSizeInFrames = 96_000, autoAdvanceHeadOnWrite = true)
            val playerA = AudioTrackStreamPlayer(track = adapterA, writerDispatcher = Dispatchers.IO, pollDelayMs = 1L)
            playerA.startUtterance(this, speed = 1.4f, pitch = 1.0f)
            playerA.enqueuePcm(generateSineFloats(15_360)) // ~10,971 output frames < 21,600 pre-roll
            Thread.sleep(60)
            assertEquals(0, adapterA.playCount.get(), "play() must not be called before 21,600 pre-roll frames at 1.4x")
            assertEquals(0, adapterA.writtenSamples.size, "writeBlocking() must not be called while track is stopped/STATE_FLUSHED")

            playerA.enqueuePcm(generateSineFloats(24_000)) // crosses 21,600
            playerA.finishUtteranceAndAwaitDrain(speed = 1.4f)
            val playIdx = adapterA.events.indexOf("play")
            val firstWriteIdx = adapterA.events.indexOf("write_enter")
            assertTrue(playIdx >= 0 && firstWriteIdx > playIdx, "play() must precede first writeBlocking(): ${adapterA.events}")
            playerA.release()

            // (b) Short utterance (< preRoll and < 96,000 buffer) calls play() before writing + chunked 4,096 zero-pad to 96,000
            val adapterB = FakeAudioTrackAdapter(bufferSizeInFrames = 96_000, autoAdvanceHeadOnWrite = true)
            val playerB = AudioTrackStreamPlayer(track = adapterB, writerDispatcher = Dispatchers.IO, pollDelayMs = 1L)
            playerB.startUtterance(this, speed = 1.4f, pitch = 1.0f)
            playerB.enqueuePcm(generateSineFloats(15_360))
            playerB.finishUtteranceAndAwaitDrain(speed = 1.4f)

            val totalWrittenB = adapterB.writtenSamples.sumOf { it.size }
            assertEquals(96_000, totalWrittenB, "Short utterance must pad up to 96,000 bufferSizeInFrames")
            val playIdxB = adapterB.events.indexOf("play")
            val writeIdxB = adapterB.events.indexOf("write_enter")
            assertTrue(playIdxB >= 0 && writeIdxB > playIdxB, "EndOfStream must call play() before first writeBlocking()")
            // Speech frames compressed at 1.4x (main chunk + Sonic EOS tail ~= 10,971), followed strictly by <= 4,096 zero-pad chunks
            val firstZeroPadIdx = adapterB.writtenSamples.indexOfFirst { slice -> slice.all { it == 0.toShort() } }
            assertTrue(firstZeroPadIdx in 1..2, "Expected 1-2 speech slices before zero-pad, got index=$firstZeroPadIdx")
            val speechFramesB = adapterB.writtenSamples.take(firstZeroPadIdx).sumOf { it.size }
            assertTrue(speechFramesB in 9_500..12_500, "Expected ~10,971 compressed speech frames at 1.4x, got $speechFramesB")
            val trailingSlices = adapterB.writtenSamples.drop(firstZeroPadIdx)
            assertTrue(trailingSlices.isNotEmpty())
            assertTrue(trailingSlices.all { it.size <= 4_096 }, "Padding must use reusable <= 4,096-short slices")
            assertTrue(trailingSlices.all { slice -> slice.all { it == 0.toShort() } }, "All trailing pad samples must be 0")
            assertEquals(96_000 - speechFramesB, trailingSlices.sumOf { it.size })
            playerB.release()

            // (c) Empty utterance calls neither play() nor writeBlocking()
            val adapterC = FakeAudioTrackAdapter(bufferSizeInFrames = 96_000, autoAdvanceHeadOnWrite = true)
            val playerC = AudioTrackStreamPlayer(track = adapterC, writerDispatcher = Dispatchers.IO, pollDelayMs = 1L)
            playerC.startUtterance(this, speed = 1.4f, pitch = 1.0f)
            playerC.finishUtteranceAndAwaitDrain(speed = 1.4f)
            assertEquals(0, adapterC.playCount.get(), "Empty utterance must never call play()")
            assertEquals(0, adapterC.writtenSamples.size, "Empty utterance must never write samples")
            playerC.release()

            // (d) Pre-roll abort isolation: stopImmediate() during pre-roll writes 0 frames and leaves zero ghost frames on Utterance 2
            val adapterD = FakeAudioTrackAdapter(bufferSizeInFrames = 96_000, autoAdvanceHeadOnWrite = true)
            val playerD = AudioTrackStreamPlayer(track = adapterD, writerDispatcher = Dispatchers.IO, pollDelayMs = 1L)
            playerD.startUtterance(this, speed = 1.4f, pitch = 1.0f)
            playerD.enqueuePcm(generateSineFloats(15_360))
            Thread.sleep(60)
            playerD.stopImmediate()
            assertEquals(0, adapterD.writtenSamples.size, "Pre-roll abort must result in 0 writeBlocking calls")
            assertEquals(0f, playerD.bufferedLeadSeconds(1.4f), 0.001f)

            // Utterance 2 at 1.0x bypass receives strictly Utterance 2's frames (4 ms anti-pop fade-in + constant 0.5f plateau)
            playerD.startUtterance(this, speed = 1.0f, pitch = 1.0f)
            val utt2Input = FloatArray(24_000) { 0.5f }
            playerD.enqueuePcm(utt2Input)
            playerD.finishUtteranceAndAwaitDrain(speed = 1.0f)
            val firstUtt2Chunk = adapterD.writtenSamples.first()
            assertEquals(24_000, firstUtt2Chunk.size)
            assertEquals(0, firstUtt2Chunk[0].toInt(), "Utterance start must begin at 0 (4 ms fade-in)")
            val fadeLen = antiPopFadeSamples(48_000)
            for (i in 1 until fadeLen) {
                assertTrue(
                    firstUtt2Chunk[i].toInt() >= firstUtt2Chunk[i - 1].toInt(),
                    "Fade-in must rise monotonically at $i",
                )
            }
            assertTrue(
                (fadeLen until 24_000).all { abs(firstUtt2Chunk[it].toInt() - 14_598) <= 2 },
                "Utterance 2 plateau after fade-in must contain no Utterance 1 ghost frames",
            )
            val decayRamp = adapterD.writtenSamples[1]
            assertEquals(fadeLen, decayRamp.size)
            assertEquals(0, decayRamp.last().toInt(), "Bypass EOS decay ramp must end strictly at 0")
            playerD.release()
        }

    // TC-05: Mid-utterance dynamic speed & pitch changes including active -> bypass tail preservation
    @Test
    fun `TC-05 dynamic mid-utterance speed and pitch changes including active to bypass preserve Sonic tail without double-counting`() =
        runTest {
            // Direct stretcher check for active (1.75x/0.9f) -> bypass (1.0x/1.0x) non-zero tail return
            val stretcher = SonicPcmTimeStretcher(48_000)
            val sampleShorts = generateSinePcm16(24_000)
            assertEquals(0, stretcher.configureAndDrain(1.75f, 0.9f))
            val (_, activeOut) = stretcher.process(sampleShorts, sampleShorts.size)
            assertTrue(activeOut > 0)
            val drainedOnBypass = stretcher.configureAndDrain(1.0f, 1.0f)
            assertTrue(drainedOnBypass > 0, "Active -> bypass transition must return non-zero drained Sonic tail, got $drainedOnBypass")

            // Full player sequence: 1.0x -> 1.4x -> 1.75x/0.9f -> 1.0x/1.0x
            val adapter = FakeAudioTrackAdapter(bufferSizeInFrames = 96_000, autoAdvanceHeadOnWrite = true)
            val player = AudioTrackStreamPlayer(track = adapter, writerDispatcher = Dispatchers.IO, pollDelayMs = 1L)

            player.startUtterance(this, speed = 1.0f, pitch = 1.0f)
            player.enqueuePcm(generateSineFloats(24_000))
            val lead1 = player.bufferedLeadSeconds(1.0f)
            assertTrue(lead1 >= 0f && lead1.isFinite())

            player.setPlaybackParams(1.4f, 1.0f)
            player.enqueuePcm(generateSineFloats(24_000))

            player.setPlaybackParams(1.75f, 0.9f)
            player.enqueuePcm(generateSineFloats(24_000))

            player.setPlaybackParams(1.0f, 1.0f)
            player.enqueuePcm(generateSineFloats(24_000))

            player.finishUtteranceAndAwaitDrain(speed = 1.0f)

            val totalWritten = adapter.writtenSamples.sumOf { it.size }
            // Bypass chunks (48,000) + compressed 1.4x (~17,142) + compressed 1.75x (~13,714) = ~78,856 + zero pad to 96,000
            assertTrue(totalWritten >= 96_000, "Expected full speech + pad, got $totalWritten")
            assertTrue(adapter.playCount.get() >= 1)
            player.release()
            assertEquals(1, adapter.releaseCount.get())
        }

    // TC-06(a): Pinned release during active WRITE_BLOCKING
    @Test
    fun `TC-06a pinned release during active WRITE_BLOCKING calls pause and flush strictly before deferred release and is idempotent`() =
        runTest {
            val writeEntered = CountDownLatch(1)
            val blockWrite = CountDownLatch(1)
            // 24,000-frame adapter -> effectivePreRoll = 12,000; enqueue 16,000 frames @ 1.0x to enter WRITE_BLOCKING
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
            player.enqueuePcm(FloatArray(16_000) { 0.1f })
            assertTrue(writeEntered.await(3, TimeUnit.SECONDS), "Writer should cross pre-roll and enter WRITE_BLOCKING")

            // Synchronous non-blocking release() while IO thread is inside WRITE_BLOCKING
            player.release()
            // Duplicate release() must be a safe no-op without touching track again
            player.release()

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

    // TC-06(b): Exact bufferedLeadSeconds without double-counting + stopImmediate restart
    @Test
    fun `TC-06b bufferedLeadSeconds avoids double-counting and stopImmediate halts without releasing track`() =
        runTest {
            val adapter = FakeAudioTrackAdapter(bufferSizeInFrames = 96_000, autoAdvanceHeadOnWrite = false)
            val player =
                AudioTrackStreamPlayer(
                    track = adapter,
                    writerDispatcher = Dispatchers.IO,
                    pollDelayMs = 1L,
                )

            player.startUtterance(this, speed = 1.0f, pitch = 1.0f)
            player.enqueuePcm(FloatArray(48_000) { 0.2f })
            // Immediate check (before/during writer pop) AND post-write check must both stay 1.0f ± 0.01f
            assertEquals(1.0f, player.bufferedLeadSeconds(1.0f), 0.01f)
            Thread.sleep(50)
            assertEquals(1.0f, player.bufferedLeadSeconds(1.0f), 0.01f)

            player.stopImmediate()
            assertEquals(0.0f, player.bufferedLeadSeconds(1.0f), 0.001f)
            assertEquals(1, adapter.pauseCount.get())
            assertEquals(1, adapter.flushCount.get())
            assertEquals(0, adapter.releaseCount.get())

            // Can still start a subsequent utterance after stopImmediate()
            adapter.headPosition.set(0)
            player.startUtterance(this, speed = 1.4f, pitch = 1.0f)
            val drainJob =
                async {
                    player.enqueuePcm(generateSineFloats(24_000))
                    // Advance head past compressed speech frames (~17,142) once written
                    val deadline = System.currentTimeMillis() + 2_000L
                    while (adapter.writtenSamples.isEmpty() && System.currentTimeMillis() < deadline) {
                        Thread.sleep(5)
                    }
                    adapter.headPosition.set(96_000)
                    player.finishUtteranceAndAwaitDrain(speed = 1.4f)
                }
            drainJob.await()
            assertFalse(adapter.releaseCount.get() > 0)
            player.release()
            assertEquals(1, adapter.releaseCount.get())
        }

    // TC-06(c): Concurrent stopImmediate() and overlapping startUtterance() interrupt finishUtteranceAndAwaitDrain without hanging
    @Test
    fun `TC-06c finishUtteranceAndAwaitDrain returns promptly without hanging when interrupted by stopImmediate or overlapping startUtterance`() =
        runTest {
            val adapter = FakeAudioTrackAdapter(bufferSizeInFrames = 96_000, autoAdvanceHeadOnWrite = false)
            val player = AudioTrackStreamPlayer(track = adapter, writerDispatcher = Dispatchers.IO, pollDelayMs = 5L)

            // Case 1: stopImmediate() interrupts active finishUtteranceAndAwaitDrain
            player.startUtterance(this, speed = 1.0f, pitch = 1.0f)
            player.enqueuePcm(FloatArray(24_000) { 0.2f })
            val drain1 = async(Dispatchers.Default) { player.finishUtteranceAndAwaitDrain(1.0f) }
            Thread.sleep(40)
            player.stopImmediate()
            drain1.await() // Must return promptly without hanging

            // Case 2: Overlapping startUtterance() interrupts active finishUtteranceAndAwaitDrain without leaking frames
            player.startUtterance(this, speed = 1.0f, pitch = 1.0f)
            player.enqueuePcm(FloatArray(24_000) { 0.2f })
            val drain2 = async(Dispatchers.Default) { player.finishUtteranceAndAwaitDrain(1.0f) }
            Thread.sleep(40)
            player.startUtterance(this, speed = 1.0f, pitch = 1.0f)
            drain2.await() // Must return promptly without hanging
            assertEquals(0.0f, player.bufferedLeadSeconds(1.0f), 0.001f)

            player.release()
            assertEquals(1, adapter.releaseCount.get())
        }

    // TC-06(d): Deterministic latch proving stale Utterance 1 head (120,000) cannot poison Utterance 2
    @Test
    fun `TC-06d stale pre-flush playbackHeadPosition sample from Utterance 1 cannot poison Utterance 2`() =
        runTest {
            val enteredStaleRead = CountDownLatch(1)
            val resumeStaleRead = CountDownLatch(1)
            val trapArmed = AtomicBoolean(false)

            val adapter =
                FakeAudioTrackAdapter(
                    bufferSizeInFrames = 96_000,
                    autoAdvanceHeadOnWrite = false,
                    onHeadReadHook = {
                        if (trapArmed.compareAndSet(true, false)) {
                            enteredStaleRead.countDown()
                            resumeStaleRead.await(3, TimeUnit.SECONDS)
                        }
                    },
                )
            val player = AudioTrackStreamPlayer(track = adapter, writerDispatcher = Dispatchers.IO, pollDelayMs = 5L)

            // Utterance 1 reaches headPosition = 120,000
            player.startUtterance(this, speed = 1.0f, pitch = 1.0f)
            player.enqueuePcm(FloatArray(24_000) { 0.2f })
            adapter.headPosition.set(120_000)

            // Pause Thread 1 right after getPlaybackHeadPosition() returns 120,000 (before accountingLock)
            trapArmed.set(true)
            val staleReader = async(Dispatchers.Default) { player.bufferedLeadSeconds(1.0f) }
            assertTrue(enteredStaleRead.await(3, TimeUnit.SECONDS), "Stale reader should pause after head read")

            // Main thread stops Utterance 1 (pause + flush resets head to 0) and starts Utterance 2 (24,000 frames)
            player.stopImmediate()
            player.startUtterance(this, speed = 1.0f, pitch = 1.0f)
            player.enqueuePcm(FloatArray(24_000) { 0.3f })

            // Resume Thread 1 carrying stale rawUnsigned = 120,000
            resumeStaleRead.countDown()
            staleReader.await()

            // Utterance 2's lead must stay ~0.50s (24,000 / 48,000), NOT 0.0f poisoned by 120,000
            assertEquals(0.5f, player.bufferedLeadSeconds(1.0f), 0.02f)

            // Utterance 2's finishUtteranceAndAwaitDrain must NOT exit prematurely while head == 0
            val drainUtt2 = async(Dispatchers.Default) { player.finishUtteranceAndAwaitDrain(1.0f) }
            Thread.sleep(60)
            assertFalse(drainUtt2.isCompleted, "Utterance 2 drain must wait until head genuinely reaches 24,000")

            adapter.headPosition.set(24_000)
            drainUtt2.await()
            player.release()
        }

    // TC-01 (Screen-Off Fix): Raised-cosine anti-pop fade-in, fade-out, and decay-ramp DSP
    @Test
    fun `screen-off TC-01 anti-pop raised-cosine fade helpers produce smooth zero-boundary ramps and tolerate short inputs`() {
        val fadeSamples = antiPopFadeSamples(48_000)
        assertEquals(192, fadeSamples)

        val plateauIn = ShortArray(48_000) { 14_598 }
        applyFadeInInPlace(plateauIn, plateauIn.size, fadeSamples)
        assertEquals(0, plateauIn[0].toInt())
        for (i in 1 until fadeSamples) {
            assertTrue(plateauIn[i] >= plateauIn[i - 1], "Fade-in must increase monotonically at $i")
        }
        assertEquals(14_598, plateauIn[fadeSamples].toInt())
        assertEquals(14_598, plateauIn.last().toInt())

        val plateauOut = ShortArray(48_000) { 14_598 }
        applyFadeOutInPlace(plateauOut, plateauOut.size, fadeSamples)
        assertEquals(14_598, plateauOut[plateauOut.size - fadeSamples - 1].toInt())
        assertEquals(0, plateauOut.last().toInt())
        for (i in (plateauOut.size - fadeSamples + 1) until plateauOut.size) {
            assertTrue(plateauOut[i] <= plateauOut[i - 1], "Fade-out must decrease monotonically at $i")
        }

        val ramp = buildDecayRampToZero(14_598, fadeSamples)
        assertEquals(fadeSamples, ramp.size)
        assertEquals(0, ramp.last().toInt())
        for (i in 1 until ramp.size) {
            assertTrue(ramp[i] <= ramp[i - 1], "Decay ramp must decrease monotonically at $i")
        }

        // Edge lengths 0, 1, 50 never throw
        applyFadeInInPlace(ShortArray(0), 0, fadeSamples)
        val one = shortArrayOf(12_000)
        applyFadeInInPlace(one, 1, fadeSamples)
        assertEquals(0, one[0].toInt())
        val fifty = ShortArray(50) { 10_000 }
        applyFadeOutInPlace(fifty, 50, fadeSamples)
        assertEquals(0, fifty.last().toInt())
    }

    // TC-03 & TC-04 (Screen-Off Fix): Underrun-recovery re-buffer hysteresis without flush() + short-tail EOS + drop guard
    @Test
    fun `screen-off TC-03 and TC-04 underrun triggers pause without flush, fades resumed audio, handles short EOS, and guards counter drops`() =
        runTest {
            val adapter = FakeAudioTrackAdapter(bufferSizeInFrames = 144_000, autoAdvanceHeadOnWrite = true)
            val player =
                AudioTrackStreamPlayer(
                    track = adapter,
                    writerDispatcher = Dispatchers.IO,
                    pollDelayMs = 1L,
                    isScreenOffProvider = { false },
                )

            player.startUtterance(this, speed = 1.4f, pitch = 1.0f)
            // Chunk 1 & 2 exceed 21,600 pre-roll so track starts playing
            player.enqueuePcm(generateSineFloats(48_000))
            Thread.sleep(60)
            assertEquals(1, adapter.playCount.get())
            assertEquals(0, adapter.flushCount.get())

            // Simulate underrun 0 -> 1 mid-utterance
            adapter.underrunCount.set(1)
            player.enqueuePcm(FloatArray(20_000) { 0.5f }) // ~14,285 compressed < 31,200 recovery threshold
            Thread.sleep(60)
            assertEquals(1, adapter.pauseCount.get(), "Underrun must pause track for rebuffering")
            assertEquals(0, adapter.flushCount.get(), "Underrun rebuffer must NEVER call flush()")
            assertEquals(1, player.getRebufferCount())

            // Spurious drop (or small chunk while rebuffering) must queue without resetting head; second chunk crosses 31,200
            player.enqueuePcm(FloatArray(36_000) { 0.5f })
            player.finishUtteranceAndAwaitDrain(speed = 1.4f)
            assertEquals(2, adapter.playCount.get(), "Rebuffer completion must resume via play()")
            assertEquals(0, adapter.flushCount.get())
            // Resumed chunk was faded in starting near 0
            val resumedSlice = adapter.writtenSamples[adapter.writtenSamples.indexOfFirst { it[0] == 0.toShort() && it.size > 4_096 }]
            assertEquals(0, resumedSlice[0].toInt())
            assertTrue(adapter.writtenSamples.size >= 3)

            // Short-tail EOS immediately after underrun (with small chunk + with 0 new samples) must never hang
            val adapterShort = FakeAudioTrackAdapter(bufferSizeInFrames = 144_000, autoAdvanceHeadOnWrite = true)
            val playerShort = AudioTrackStreamPlayer(track = adapterShort, writerDispatcher = Dispatchers.IO, pollDelayMs = 1L)
            playerShort.startUtterance(this, speed = 1.4f, pitch = 1.0f)
            playerShort.enqueuePcm(generateSineFloats(48_000))
            Thread.sleep(60)
            adapterShort.underrunCount.set(1)
            playerShort.enqueuePcm(FloatArray(4_000) { 0.4f }) // enters rebuffering (< 31,200)
            Thread.sleep(40)
            playerShort.finishUtteranceAndAwaitDrain(speed = 1.4f)
            assertEquals(2, adapterShort.playCount.get())
            playerShort.release()

            // Zero-sample EOS immediately after entering rebuffering + spurious drop 3 -> 1 guard
            val adapterZero = FakeAudioTrackAdapter(bufferSizeInFrames = 144_000, autoAdvanceHeadOnWrite = true)
            val playerZero = AudioTrackStreamPlayer(track = adapterZero, writerDispatcher = Dispatchers.IO, pollDelayMs = 1L)
            playerZero.startUtterance(this, speed = 1.0f, pitch = 1.0f)
            adapterZero.underrunCount.set(3) // established baseline = 3
            playerZero.enqueuePcm(FloatArray(24_000) { 0.4f }) // starts playing
            Thread.sleep(60)
            adapterZero.underrunCount.set(1) // regression 3 -> 1 must NOT trigger rebuffer
            playerZero.enqueuePcm(FloatArray(4_000) { 0.4f })
            playerZero.finishUtteranceAndAwaitDrain(speed = 1.0f)
            assertEquals(0, playerZero.getRebufferCount())
            assertEquals(0, adapterZero.pauseCount.get())
            player.release()
            playerZero.release()
        }

    // TC-05 (Screen-Off Fix): Screen-state-aware pre-roll & recovery thresholds
    @Test
    fun `screen-off TC-05 preRollFramesForSpeed and recoveryPreRollFramesForSpeed scale for screen off and clamp to half buffer`() {
        assertEquals(15_360, preRollFramesForSpeed(1.0f, 48_000, 144_000, isScreenOff = false))
        assertEquals(15_360, preRollFramesForSpeed(1.15f, 48_000, 144_000, isScreenOff = false))
        assertEquals(21_600, preRollFramesForSpeed(1.4f, 48_000, 144_000, isScreenOff = false))
        assertEquals(21_600, preRollFramesForSpeed(2.0f, 48_000, 144_000, isScreenOff = false))

        assertEquals(31_200, preRollFramesForSpeed(1.0f, 48_000, 144_000, isScreenOff = true))
        assertEquals(40_800, preRollFramesForSpeed(1.4f, 48_000, 144_000, isScreenOff = true))
        assertEquals(12_000, preRollFramesForSpeed(1.4f, 48_000, 24_000, isScreenOff = true))

        assertEquals(24_000, recoveryPreRollFramesForSpeed(1.0f, 48_000, 144_000, isScreenOff = false))
        assertEquals(31_200, recoveryPreRollFramesForSpeed(1.4f, 48_000, 144_000, isScreenOff = false))
        assertEquals(43_200, recoveryPreRollFramesForSpeed(1.0f, 48_000, 144_000, isScreenOff = true))
        assertEquals(52_800, recoveryPreRollFramesForSpeed(1.4f, 48_000, 144_000, isScreenOff = true))
        assertEquals(12_000, recoveryPreRollFramesForSpeed(1.4f, 48_000, 24_000, isScreenOff = true))
    }

    // TC-06 (Screen-Off Fix): Dedicated VieNeuAudioWriter daemon lifecycle & race-free release()
    @Test
    fun `screen-off TC-06 default writer uses dedicated VieNeuAudioWriter daemon and closes race-free on release`() =
        runTest {
            val writeEntered = CountDownLatch(1)
            val blockWrite = CountDownLatch(1)
            val threadNames = Collections.synchronizedSet(mutableSetOf<String>())
            val baseAdapter =
                FakeAudioTrackAdapter(
                    bufferSizeInFrames = 144_000,
                    blockWriteLatch = blockWrite,
                    writeEnteredLatch = writeEntered,
                )
            val inspectingAdapter =
                object : AudioTrackAdapter by baseAdapter {
                    override fun writeBlocking(
                        pcm: ShortArray,
                        offset: Int,
                        size: Int,
                    ): Int {
                        threadNames += Thread.currentThread().name
                        return baseAdapter.writeBlocking(pcm, offset, size)
                    }
                }
            val player = AudioTrackStreamPlayer(track = inspectingAdapter, writerDispatcher = null, pollDelayMs = 1L)
            player.startUtterance(this, speed = 1.0f, pitch = 1.0f)
            player.enqueuePcm(FloatArray(20_000) { 0.4f })
            assertTrue(writeEntered.await(3, TimeUnit.SECONDS))
            assertTrue(
                threadNames.any { it.startsWith("VieNeuAudioWriter") },
                "Expected VieNeuAudioWriter thread, saw $threadNames",
            )

            // Release concurrently while blocked in writeBlocking, and call release() a second time
            player.release()
            player.release()
            Thread.sleep(60)
            assertEquals(1, baseAdapter.releaseCount.get())
        }
}
