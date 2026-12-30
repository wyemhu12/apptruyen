package com.personal.apptruyen.tts.vieneu

import com.personal.apptruyen.tts.TtsEngineCallbacks
import com.personal.apptruyen.tts.TtsVoiceOption
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class VieNeuTtsBackendTest {
    private class FakeAudioPlayer : IAudioStreamPlayer {
        val events = mutableListOf<String>()
        var simulatedLeadSeconds = 0f
        var leadDecayStep = 0f
        var bufferedLeadCallCount = 0
        var lastLeadSpeed = 0f
        var stopCount = 0
        var releaseCount = 0
        var underrunQueryCount = 0
        var rebufferQueryCount = 0

        override fun startUtterance(
            scope: kotlinx.coroutines.CoroutineScope,
            speed: Float,
            pitch: Float,
        ) {
            events += "startUtterance"
        }

        override suspend fun enqueuePcm(pcm: FloatArray) {
            events += "enqueue(${pcm.size})"
        }

        override fun bufferedLeadSeconds(speed: Float): Float {
            bufferedLeadCallCount += 1
            lastLeadSpeed = speed
            val current = simulatedLeadSeconds
            if (leadDecayStep > 0f && simulatedLeadSeconds > 0f) {
                simulatedLeadSeconds = (simulatedLeadSeconds - leadDecayStep).coerceAtLeast(0f)
            }
            return current
        }

        override suspend fun finishUtteranceAndAwaitDrain(speed: Float) {
            events += "awaitDrain"
        }

        override fun setPlaybackParams(
            speed: Float,
            pitch: Float,
        ) {
            events += "params"
        }

        override fun stopImmediate() {
            stopCount += 1
            events += "stopImmediate"
        }

        override fun release() {
            releaseCount += 1
            events += "release"
        }

        override fun getUnderrunCount(): Int {
            underrunQueryCount += 1
            return 0
        }

        override fun getRebufferCount(): Int {
            rebufferQueryCount += 1
            return 0
        }
    }

    private class RecordingCallbacks : TtsEngineCallbacks {
        val events = mutableListOf<String>()
        var lastErrorFallback = false
        var lastErrorMessage: String? = null

        override fun onReady(
            hasVietnameseVoice: Boolean,
            availableVoices: List<TtsVoiceOption>,
            currentVoiceId: String,
            errorMessage: String?,
        ) {
            events += "onReady($currentVoiceId)"
        }

        override fun onStart(utteranceId: String) {
            events += "onStart($utteranceId)"
        }

        override fun onDone(utteranceId: String) {
            events += "onDone($utteranceId)"
        }

        override fun onError(
            utteranceId: String?,
            message: String,
            shouldFallbackToSystem: Boolean,
        ) {
            lastErrorMessage = message
            lastErrorFallback = shouldFallbackToSystem
            events += "onError($shouldFallbackToSystem)"
        }
    }

    @Test
    fun `missing native G2P triggers automatic system fallback with Vietnamese guidance`() =
        runTest {
            val modelManager = mockk<IVieNeuModelManager>(relaxed = true)
            every { modelManager.isDeleting() } returns false
            every { modelManager.isNativeG2pAvailable() } returns false
            every { modelManager.isModelReady() } returns true

            val callbacks = RecordingCallbacks()
            val testDispatcher = StandardTestDispatcher(testScheduler)
            val backend =
                VieNeuTtsBackend(
                    modelManager = modelManager,
                    synthesizer = mockk(relaxed = true),
                    phonemizer = mockk(relaxed = true),
                    audioPlayer = FakeAudioPlayer(),
                    serviceScope = this,
                    ioDispatcher = testDispatcher,
                )

            backend.initialize(callbacks)
            advanceUntilIdle()
            assertTrue(callbacks.lastErrorFallback)
            assertTrue(callbacks.lastErrorMessage.orEmpty().contains("sea-g2p"))
            coVerify(exactly = 1) { modelManager.refreshStatusAsync() }
        }

    @Test
    fun `TC-10 speak wires speed and lead, paces above 4_5s, awaits drain before onDone, logs telemetry, and unloads on idle`() =
        runTest {
            val modelManager = mockk<IVieNeuModelManager>(relaxed = true)
            val synthesizer = mockk<IVieNeuSynthesizer>(relaxed = true)
            every { synthesizer.isPerformanceHintActive() } returns true
            val phonemizer = mockk<ISeaG2pPhonemizer>(relaxed = true)
            val audioPlayer =
                FakeAudioPlayer().apply {
                    // 7.0 -> 5.0 (provider probe) -> 5.0 > 4.5 (pacing suspends) -> 3.0 <= 4.5 (resumes)
                    simulatedLeadSeconds = 7.0f
                    leadDecayStep = 2.0f
                }

            val voiceEntry = VieNeuVoiceEntry(id = "minh_quan_pro", label = "Minh Quân")
            val loadedVoice =
                VieNeuLoadedVoice(
                    id = "minh_quan_pro",
                    label = "Minh Quân",
                    speakerEmbedding = FloatArray(192) { 0.1f },
                    refCodes = arrayOf(IntArray(16) { 1 }),
                )
            every { modelManager.isDeleting() } returns false
            every { modelManager.isNativeG2pAvailable() } returns true
            every { modelManager.isModelReady() } returns true
            every { modelManager.availableVoices } returns MutableStateFlow(listOf(voiceEntry))
            every { modelManager.modelRootDir() } returns File("/tmp/vieneu")
            every { modelManager.seaG2pDictPath() } returns "/tmp/vieneu/g2p/sea_g2p.bin"
            every { modelManager.loadVoice("minh_quan_pro") } returns loadedVoice

            coEvery { phonemizer.ensureOpened(any()) } returns true
            coEvery { phonemizer.phonemize(any(), true) } returns "sˈɪn tɕˈaːw"
            var capturedSpeed = 0f
            var probedLead = -1f
            coEvery {
                synthesizer.synthesizeStream(
                    phonemes = any(),
                    voice = any(),
                    maxNewFrames = any(),
                    chunkFrames = any(),
                    playbackSpeed = any(),
                    bufferedLeadSecondsProvider = any(),
                    onAudioChunk = any(),
                )
            } coAnswers {
                capturedSpeed = arg<Float>(4)
                val leadProvider = arg<(() -> Float)?>(5)
                probedLead = leadProvider?.invoke() ?: -1f
                val callback = arg<suspend (FloatArray) -> Unit>(6)
                callback(FloatArray(3840) { 0.2f })
            }

            val callbacks = RecordingCallbacks()
            val testDispatcher = StandardTestDispatcher(testScheduler)
            val backend =
                VieNeuTtsBackend(
                    modelManager = modelManager,
                    synthesizer = synthesizer,
                    phonemizer = phonemizer,
                    audioPlayer = audioPlayer,
                    serviceScope = this,
                    idleUnloadDelayMs = 180_000L,
                    pacingDelayMs = 80L,
                    isScreenOffProvider = { false },
                    ioDispatcher = testDispatcher,
                )

            backend.initialize(callbacks)
            backend.setSpeed(1.4f)
            backend.speak("\"Xin chào thế giới!\"", "p_0")

            // Advance past pacing delay & synthesis completion, before 3-min idle timeout
            advanceTimeBy(500L)
            assertEquals(1.4f, capturedSpeed, 0.001f)
            assertEquals(1.4f, audioPlayer.lastLeadSpeed, 0.001f)
            assertEquals(7.0f, probedLead, 0.001f)
            assertTrue(
                audioPlayer.bufferedLeadCallCount >= 3,
                "Expected provider probe + pacing suspend + pacing resume (>= 3 calls), got ${audioPlayer.bufferedLeadCallCount}",
            )
            assertTrue(audioPlayer.underrunQueryCount >= 2, "Expected before/after underrun queries")
            assertTrue(audioPlayer.rebufferQueryCount >= 2, "Expected before/after rebuffer queries")
            val drainIndex = audioPlayer.events.indexOf("awaitDrain")
            assertTrue(drainIndex > audioPlayer.events.indexOf("enqueue(3840)"))
            assertTrue(callbacks.events.contains("onDone(p_0)"))
            // Verify quotes were preserved when sent to phonemizer
            coVerify(exactly = 1) { phonemizer.phonemize("\"Xin chào thế giới!\"", true) }
            coVerify(atLeast = 1) { synthesizer.isPerformanceHintActive() }
            coVerify(exactly = 0) { synthesizer.unload() }

            // Advancing past 180s after onDone triggers idle RAM unload automatically
            advanceTimeBy(180_000L)
            advanceUntilIdle()
            coVerify(exactly = 1) { synthesizer.unload() }
            coVerify(exactly = 1) { phonemizer.close() }
        }

    @Test
    fun `TC-10b screen-off raises max buffered lead dynamically from 4_5s to 7_0s`() =
        runTest {
            assertEquals(4.5f, resolveMaxBufferedLeadSeconds(isScreenOff = false, screenOnMax = 4.5f, screenOffMax = 7.0f))
            assertEquals(7.0f, resolveMaxBufferedLeadSeconds(isScreenOff = true, screenOnMax = 4.5f, screenOffMax = 7.0f))

            val modelManager = mockk<IVieNeuModelManager>(relaxed = true)
            val synthesizer = mockk<IVieNeuSynthesizer>(relaxed = true)
            val phonemizer = mockk<ISeaG2pPhonemizer>(relaxed = true)
            val loadedVoice =
                VieNeuLoadedVoice(
                    id = "minh_quan_pro",
                    label = "Minh Quân",
                    speakerEmbedding = FloatArray(192) { 0.1f },
                    refCodes = arrayOf(IntArray(16) { 1 }),
                )
            every { modelManager.isDeleting() } returns false
            every { modelManager.isNativeG2pAvailable() } returns true
            every { modelManager.isModelReady() } returns true
            every { modelManager.availableVoices } returns MutableStateFlow(listOf(VieNeuVoiceEntry("minh_quan_pro")))
            every { modelManager.modelRootDir() } returns File("/tmp/vieneu")
            every { modelManager.seaG2pDictPath() } returns "/tmp/vieneu/g2p/sea_g2p.bin"
            every { modelManager.loadVoice("minh_quan_pro") } returns loadedVoice
            coEvery { phonemizer.ensureOpened(any()) } returns true
            coEvery { phonemizer.phonemize(any(), true) } returns "a"
            coEvery {
                synthesizer.synthesizeStream(any(), any(), any(), any(), any(), any(), any())
            } coAnswers {
                val cb = arg<suspend (FloatArray) -> Unit>(6)
                cb(FloatArray(3840) { 0.1f })
            }

            // At 5.5s lead with screen OFF (cap = 7.0s), must NOT pause
            val player55 =
                FakeAudioPlayer().apply {
                    simulatedLeadSeconds = 5.5f
                    leadDecayStep = 0f
                }
            val callbacks55 = RecordingCallbacks()
            val testDispatcher = StandardTestDispatcher(testScheduler)
            val backendOff =
                VieNeuTtsBackend(
                    modelManager = modelManager,
                    synthesizer = synthesizer,
                    phonemizer = phonemizer,
                    audioPlayer = player55,
                    serviceScope = this,
                    isScreenOffProvider = { true },
                    ioDispatcher = testDispatcher,
                )
            backendOff.initialize(callbacks55)
            backendOff.speak("Xin chào", "p_55")
            advanceTimeBy(100L)
            assertEquals(1, player55.bufferedLeadCallCount)
            assertTrue(callbacks55.events.contains("onDone(p_55)"))

            // At 7.5s -> 5.5s lead with screen OFF (cap = 7.0s), suspends once then resumes
            val player75 =
                FakeAudioPlayer().apply {
                    simulatedLeadSeconds = 7.5f
                    leadDecayStep = 2.0f
                }
            val callbacks75 = RecordingCallbacks()
            val backendOff2 =
                VieNeuTtsBackend(
                    modelManager = modelManager,
                    synthesizer = synthesizer,
                    phonemizer = phonemizer,
                    audioPlayer = player75,
                    serviceScope = this,
                    isScreenOffProvider = { true },
                    ioDispatcher = testDispatcher,
                )
            backendOff2.initialize(callbacks75)
            backendOff2.speak("Xin chào", "p_75")
            advanceTimeBy(300L)
            assertEquals(2, player75.bufferedLeadCallCount)
            assertTrue(callbacks75.events.contains("onDone(p_75)"))
        }

    @Test
    fun `pause cancels idle timer on next speak and calls stopImmediate`() =
        runTest {
            val modelManager = mockk<IVieNeuModelManager>(relaxed = true)
            val synthesizer = mockk<IVieNeuSynthesizer>(relaxed = true)
            val phonemizer = mockk<ISeaG2pPhonemizer>(relaxed = true)
            val audioPlayer = FakeAudioPlayer()

            every { modelManager.isDeleting() } returns false
            every { modelManager.isNativeG2pAvailable() } returns true
            every { modelManager.isModelReady() } returns true
            every { modelManager.availableVoices } returns MutableStateFlow(listOf(VieNeuVoiceEntry("minh_quan_pro")))

            val testDispatcher = StandardTestDispatcher(testScheduler)
            val backend =
                VieNeuTtsBackend(
                    modelManager = modelManager,
                    synthesizer = synthesizer,
                    phonemizer = phonemizer,
                    audioPlayer = audioPlayer,
                    serviceScope = this,
                    idleUnloadDelayMs = 180_000L,
                    ioDispatcher = testDispatcher,
                )
            backend.initialize(RecordingCallbacks())

            backend.pause()
            assertEquals(1, audioPlayer.stopCount)

            // Wait 120s (< 180s), then speak blank -> cancels first timer and starts a fresh 180s timer
            advanceTimeBy(120_000L)
            coVerify(exactly = 0) { synthesizer.unload() }
            backend.speak("   ", "p_blank")
            advanceTimeBy(100_000L) // 220s total, but only 100s since new speak -> still NOT unloaded
            coVerify(exactly = 0) { synthesizer.unload() }

            advanceTimeBy(90_000L) // Now 190s since last onDone -> unloads
            advanceUntilIdle()
            coVerify(exactly = 1) { synthesizer.unload() }
            coVerify(exactly = 1) { phonemizer.close() }
        }

    @Test
    fun `shutdown suppresses stale initialize callback while in flight`() =
        runTest {
            val gate = CompletableDeferred<Unit>()
            val modelManager = mockk<IVieNeuModelManager>(relaxed = true)
            every { modelManager.isDeleting() } returns false
            every { modelManager.isNativeG2pAvailable() } returns true
            every { modelManager.isModelReady() } returns true
            coEvery { modelManager.refreshStatusAsync() } coAnswers { gate.await() }

            val callbacks = RecordingCallbacks()
            val testDispatcher = StandardTestDispatcher(testScheduler)
            val backend =
                VieNeuTtsBackend(
                    modelManager = modelManager,
                    synthesizer = mockk(relaxed = true),
                    phonemizer = mockk(relaxed = true),
                    audioPlayer = FakeAudioPlayer(),
                    serviceScope = this,
                    ioDispatcher = testDispatcher,
                )

            backend.initialize(callbacks)
            backend.shutdown()
            gate.complete(Unit)
            advanceUntilIdle()

            assertTrue(callbacks.events.isEmpty(), "Expected no stale callback after shutdown, got ${callbacks.events}")
        }
}
