package com.personal.apptruyen.tts.vieneu

import com.personal.apptruyen.tts.TtsEngineCallbacks
import com.personal.apptruyen.tts.TtsVoiceOption
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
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
        var stopCount = 0
        var releaseCount = 0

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
            val backend =
                VieNeuTtsBackend(
                    modelManager = modelManager,
                    synthesizer = mockk(relaxed = true),
                    phonemizer = mockk(relaxed = true),
                    audioPlayer = FakeAudioPlayer(),
                    serviceScope = this,
                )

            backend.initialize(callbacks)
            assertTrue(callbacks.lastErrorFallback)
            assertTrue(callbacks.lastErrorMessage.orEmpty().contains("sea-g2p"))
        }

    @Test
    fun `speak paces above 2_5s lead, awaits drain strictly before onDone, and auto-unloads after 3 min idle`() =
        runTest {
            val modelManager = mockk<IVieNeuModelManager>(relaxed = true)
            val synthesizer = mockk<IVieNeuSynthesizer>(relaxed = true)
            val phonemizer = mockk<ISeaG2pPhonemizer>(relaxed = true)
            val audioPlayer =
                FakeAudioPlayer().apply {
                    // Start above 2.5s lead to force pacing delay, then drop to 1.0s
                    simulatedLeadSeconds = 3.0f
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
            coEvery {
                synthesizer.synthesizeStream(
                    phonemes = any(),
                    voice = any(),
                    maxNewFrames = any(),
                    chunkFrames = any(),
                    onAudioChunk = any(),
                )
            } coAnswers {
                val callback = arg<suspend (FloatArray) -> Unit>(4)
                callback(FloatArray(3840) { 0.2f })
            }

            val callbacks = RecordingCallbacks()
            val backend =
                VieNeuTtsBackend(
                    modelManager = modelManager,
                    synthesizer = synthesizer,
                    phonemizer = phonemizer,
                    audioPlayer = audioPlayer,
                    serviceScope = this,
                    idleUnloadDelayMs = 180_000L,
                    pacingDelayMs = 80L,
                )

            backend.initialize(callbacks)
            backend.speak("\"Xin chào thế giới!\"", "p_0")

            // Advance past pacing delay & synthesis completion, before 3-min idle timeout
            advanceTimeBy(500L)
            val drainIndex = audioPlayer.events.indexOf("awaitDrain")
            assertTrue(drainIndex > audioPlayer.events.indexOf("enqueue(3840)"))
            assertTrue(callbacks.events.contains("onDone(p_0)"))
            // Verify quotes were preserved when sent to phonemizer
            coVerify(exactly = 1) { phonemizer.phonemize("\"Xin chào thế giới!\"", true) }
            coVerify(exactly = 0) { synthesizer.unload() }

            // Advancing past 180s after onDone triggers idle RAM unload automatically
            advanceTimeBy(180_000L)
            advanceUntilIdle()
            coVerify(exactly = 1) { synthesizer.unload() }
            coVerify(exactly = 1) { phonemizer.close() }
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

            val backend =
                VieNeuTtsBackend(
                    modelManager = modelManager,
                    synthesizer = synthesizer,
                    phonemizer = phonemizer,
                    audioPlayer = audioPlayer,
                    serviceScope = this,
                    idleUnloadDelayMs = 180_000L,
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
}
