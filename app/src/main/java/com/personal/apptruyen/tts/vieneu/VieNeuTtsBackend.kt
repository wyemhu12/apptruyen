package com.personal.apptruyen.tts.vieneu

import com.personal.apptruyen.data.local.SettingsKeys
import com.personal.apptruyen.tts.TtsEngineBackend
import com.personal.apptruyen.tts.TtsEngineCallbacks
import com.personal.apptruyen.tts.TtsEngineMode
import com.personal.apptruyen.tts.TtsVoiceOption
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber

internal fun resolveMaxBufferedLeadSeconds(
    isScreenOff: Boolean,
    screenOnMax: Float,
    screenOffMax: Float,
): Float = if (isScreenOff) screenOffMax else screenOnMax

/**
 * Service-scoped [TtsEngineBackend] driving 100% offline VieNeu-TTS v3 Turbo INT8 streaming synthesis:
 * - Quote-preserving preprocessing via [VieNeuTextChunker]
 * - Screen-state-aware lead-time pacing (`> 4.5s` screen-on, `> 7.0s` screen-off) to absorb DVFS spikes
 * - Short-utterance + full tail drain via [IAudioStreamPlayer.finishUtteranceAndAwaitDrain] BEFORE `onDone`
 * - Instant `pause()` + `flush()` cutoff via [IAudioStreamPlayer.stopImmediate]
 * - Automatic 3-minute idle RAM unload armed on `onDone`, `pause()`, and `stop()`
 */
class VieNeuTtsBackend(
    private val modelManager: IVieNeuModelManager,
    private val synthesizer: IVieNeuSynthesizer,
    private val phonemizer: ISeaG2pPhonemizer,
    private val audioPlayer: IAudioStreamPlayer,
    private val serviceScope: CoroutineScope,
    private val idleUnloadDelayMs: Long = DEFAULT_IDLE_UNLOAD_DELAY_MS,
    private val pacingDelayMs: Long = DEFAULT_PACING_DELAY_MS,
    private val maxBufferedLeadSeconds: Float = MAX_BUFFERED_LEAD_SECONDS,
    private val screenOffMaxBufferedLeadSeconds: Float = SCREEN_OFF_MAX_BUFFERED_LEAD_SECONDS,
    private val isScreenOffProvider: () -> Boolean = { false },
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : TtsEngineBackend {
    override val mode: TtsEngineMode = TtsEngineMode.VIENEU_TURBO

    @Volatile
    private var callbacks: TtsEngineCallbacks? = null

    @Volatile
    private var speed: Float = 1.0f

    @Volatile
    private var pitch: Float = 1.0f

    @Volatile
    private var cpuThreads: Int = SettingsKeys.DEFAULT_TTS_CPU_THREADS

    @Volatile
    private var selectedVoiceId: String = SettingsKeys.DEFAULT_VIENEU_VOICE

    @Volatile
    private var initJob: Job? = null

    @Volatile
    private var synthesisJob: Job? = null

    @Volatile
    private var idleUnloadJob: Job? = null

    fun setCpuThreads(threads: Int) {
        cpuThreads = SettingsKeys.sanitizeCpuThreads(threads)
    }

    override fun initialize(callbacks: TtsEngineCallbacks) {
        this.callbacks = callbacks
        initJob?.cancel()
        initJob =
            serviceScope.launch {
                try {
                    withContext(ioDispatcher) {
                        modelManager.refreshStatusAsync()
                    }
                    currentCoroutineContext().ensureActive()
                    if (this@VieNeuTtsBackend.callbacks !== callbacks) return@launch

                    if (modelManager.isDeleting()) {
                        callbacks.onError(
                            utteranceId = null,
                            message = "Đang xóa mô hình VieNeu-TTS. Đã tự động chuyển sang bộ đọc hệ thống.",
                            shouldFallbackToSystem = true,
                        )
                        return@launch
                    }
                    if (!modelManager.isNativeG2pAvailable()) {
                        callbacks.onError(
                            utteranceId = null,
                            message = "Thiếu thư viện phát âm sea-g2p (arm64-v8a). Đã tự động chuyển sang bộ đọc hệ thống.",
                            shouldFallbackToSystem = true,
                        )
                        return@launch
                    }
                    if (!modelManager.isModelReady()) {
                        callbacks.onError(
                            utteranceId = null,
                            message = "Chưa tải gói mô hình VieNeu-TTS v3 Turbo. Đã tự động chuyển sang bộ đọc hệ thống.",
                            shouldFallbackToSystem = true,
                        )
                        return@launch
                    }

                    // Bump generation tokens so any prior TtsService onDestroy() async unload cannot unload sessions reused here
                    synthesizer.bumpLoadGeneration()
                    phonemizer.bumpSessionGeneration()

                    val voiceOptions =
                        modelManager.availableVoices.value.map { entry ->
                            TtsVoiceOption(id = entry.id, label = entry.displayLabel())
                        }
                    val resolvedVoice =
                        voiceOptions.firstOrNull { it.id == selectedVoiceId }?.id
                            ?: voiceOptions.firstOrNull()?.id
                            ?: SettingsKeys.DEFAULT_VIENEU_VOICE
                    selectedVoiceId = resolvedVoice

                    callbacks.onReady(
                        hasVietnameseVoice = true,
                        availableVoices = voiceOptions,
                        currentVoiceId = resolvedVoice,
                        errorMessage = null,
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    Timber.e(e, "Failed initializing VieNeu-TTS backend")
                    if (this@VieNeuTtsBackend.callbacks === callbacks) {
                        callbacks.onError(
                            utteranceId = null,
                            message = "Không thể khởi tạo VieNeu-TTS. Đã tự động chuyển sang bộ đọc hệ thống.",
                            shouldFallbackToSystem = true,
                        )
                    }
                }
            }
    }

    override fun speak(
        text: String,
        utteranceId: String,
    ) {
        cancelIdleUnload()
        synthesisJob?.cancel()
        audioPlayer.stopImmediate()

        val cleaned = VieNeuTextChunker.preprocessForVieNeu(text)
        if (cleaned.isEmpty()) {
            callbacks?.onDone(utteranceId)
            scheduleIdleUnload()
            return
        }

        val currentCallbacks = callbacks ?: return
        val pendingInit = initJob
        val threadsSnapshot = cpuThreads

        synthesisJob =
            serviceScope.launch {
                try {
                    pendingInit?.join()
                    currentCoroutineContext().ensureActive()
                    if (this@VieNeuTtsBackend.callbacks !== currentCallbacks) return@launch
                    val voiceIdSnapshot = selectedVoiceId

                    if (modelManager.isDeleting() || !modelManager.isModelReady() || !modelManager.isNativeG2pAvailable()) {
                        if (this@VieNeuTtsBackend.callbacks === currentCallbacks) {
                            currentCallbacks.onError(
                                utteranceId = utteranceId,
                                message = "Mô hình VieNeu-TTS chưa sẵn sàng. Đã tự động chuyển sang bộ đọc hệ thống.",
                                shouldFallbackToSystem = true,
                            )
                        }
                        return@launch
                    }

                    synthesizer.ensureLoaded(modelManager.modelRootDir(), threadsSnapshot)
                    val g2pOpened = phonemizer.ensureOpened(modelManager.seaG2pDictPath())
                    if (!g2pOpened) {
                        if (this@VieNeuTtsBackend.callbacks === currentCallbacks) {
                            currentCallbacks.onError(
                                utteranceId = utteranceId,
                                message = "Không thể mở từ điển phát âm sea-g2p. Đã tự động chuyển sang bộ đọc hệ thống.",
                                shouldFallbackToSystem = true,
                            )
                        }
                        return@launch
                    }

                    val voice =
                        withContext(ioDispatcher) {
                            modelManager.loadVoice(voiceIdSnapshot)
                        }
                    val (chunks, gaps) = VieNeuTextChunker.splitTextIntoChunksWithGaps(cleaned)
                    if (chunks.isEmpty()) {
                        currentCallbacks.onDone(utteranceId)
                        scheduleIdleUnload()
                        return@launch
                    }

                    currentCoroutineContext().ensureActive()
                    val utteranceStartNanos = System.nanoTime()
                    val underrunsBefore = audioPlayer.getUnderrunCount()
                    val rebuffersBefore = audioPlayer.getRebufferCount()
                    audioPlayer.startUtterance(serviceScope, speed, pitch)
                    currentCallbacks.onStart(utteranceId)

                    var prevChunkTailAudio: FloatArray? = null
                    for ((index, chunk) in chunks.withIndex()) {
                        currentCoroutineContext().ensureActive()
                        val phonemes = phonemizer.phonemize(chunk, puncNorm = true)
                        if (phonemes.isBlank()) continue

                        var isFirstAudioOfChunk = true
                        val gapSeconds =
                            if (index > 0) {
                                VieNeuTextChunker.gapSilenceSeconds(gaps.getOrElse(index - 1) { "sentence" })
                            } else {
                                0f
                            }

                        synthesizer.synthesizeStream(
                            phonemes = phonemes,
                            voice = voice,
                            playbackSpeed = speed,
                            bufferedLeadSecondsProvider = { audioPlayer.bufferedLeadSeconds(speed) },
                            onAudioChunk = { pcmChunk ->
                                currentCoroutineContext().ensureActive()
                                while (audioPlayer.bufferedLeadSeconds(speed) >
                                    resolveMaxBufferedLeadSeconds(
                                        isScreenOff = isScreenOffProvider(),
                                        screenOnMax = maxBufferedLeadSeconds,
                                        screenOffMax = screenOffMaxBufferedLeadSeconds,
                                    )
                                ) {
                                    currentCoroutineContext().ensureActive()
                                    delay(pacingDelayMs)
                                }
                                if (isFirstAudioOfChunk && index > 0 && prevChunkTailAudio != null && gapSeconds > 0f) {
                                    val padSamples =
                                        VieNeuTextChunker.pausePadSamples(
                                            prevWav = prevChunkTailAudio ?: FloatArray(0),
                                            nextWav = pcmChunk,
                                            sampleRate = VieNeuArtifactCatalog.SAMPLE_RATE,
                                            pauseSeconds = gapSeconds,
                                        )
                                    if (padSamples > 0) {
                                        audioPlayer.enqueuePcm(FloatArray(padSamples))
                                    }
                                }
                                isFirstAudioOfChunk = false
                                prevChunkTailAudio = pcmChunk
                                audioPlayer.enqueuePcm(pcmChunk)
                            },
                        )
                    }

                    // Strictly await full playback drain before notifying TtsService.onDone
                    audioPlayer.finishUtteranceAndAwaitDrain(speed)
                    currentCoroutineContext().ensureActive()
                    val wallMs = (System.nanoTime() - utteranceStartNanos) / 1_000_000L
                    val underrunsAfter = audioPlayer.getUnderrunCount()
                    val rebuffersAfter = audioPlayer.getRebufferCount()
                    val screenOff = isScreenOffProvider()
                    val adpfActive = synthesizer.isPerformanceHintActive()
                    Timber.d(
                        "VieNeu utterance %s done: wall=%dms speed=%.2f pitch=%.2f screenOff=%b adpf=%b underruns=+%d (total=%d) rebuffers=+%d",
                        utteranceId,
                        wallMs,
                        speed,
                        pitch,
                        screenOff,
                        adpfActive,
                        (underrunsAfter - underrunsBefore).coerceAtLeast(0),
                        underrunsAfter,
                        (rebuffersAfter - rebuffersBefore).coerceAtLeast(0),
                    )
                    currentCallbacks.onDone(utteranceId)
                    scheduleIdleUnload()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    Timber.e(e, "VieNeu-TTS synthesis failed for utteranceId=%s", utteranceId)
                    audioPlayer.stopImmediate()
                    if (this@VieNeuTtsBackend.callbacks === currentCallbacks) {
                        currentCallbacks.onError(
                            utteranceId = utteranceId,
                            message = "Lỗi tổng hợp giọng nói VieNeu-TTS. Đã tự động chuyển sang bộ đọc hệ thống.",
                            shouldFallbackToSystem = true,
                        )
                    }
                }
            }
    }

    override fun stop() {
        synthesisJob?.cancel()
        synthesisJob = null
        audioPlayer.stopImmediate()
        scheduleIdleUnload()
    }

    override fun pause() {
        synthesisJob?.cancel()
        synthesisJob = null
        audioPlayer.stopImmediate()
        scheduleIdleUnload()
    }

    override fun setSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.5f, 2.0f)
        this.speed = clamped
        audioPlayer.setPlaybackParams(clamped, pitch)
    }

    override fun setPitch(pitch: Float) {
        val clamped = pitch.coerceIn(0.5f, 2.0f)
        this.pitch = clamped
        audioPlayer.setPlaybackParams(speed, clamped)
    }

    override fun setVoice(voiceId: String): String {
        val safe = SettingsKeys.sanitizeVieNeuVoiceId(voiceId)
        val voices = modelManager.availableVoices.value
        selectedVoiceId =
            if (voices.isEmpty() || voices.any { it.id == safe }) {
                safe
            } else {
                voices.first().id
            }
        return selectedVoiceId
    }

    override fun shutdown() {
        cancelIdleUnload()
        initJob?.cancel()
        initJob = null
        synthesisJob?.cancel()
        synthesisJob = null
        audioPlayer.release()
        callbacks = null
    }

    private fun scheduleIdleUnload() {
        idleUnloadJob?.cancel()
        idleUnloadJob =
            serviceScope.launch {
                delay(idleUnloadDelayMs)
                Timber.i("VieNeu-TTS idle timeout (%d ms) reached — unloading ONNX/G2P to free RAM", idleUnloadDelayMs)
                synthesizer.unload()
                phonemizer.close()
            }
    }

    private fun cancelIdleUnload() {
        idleUnloadJob?.cancel()
        idleUnloadJob = null
    }

    companion object {
        const val DEFAULT_IDLE_UNLOAD_DELAY_MS = 180_000L
        private const val DEFAULT_PACING_DELAY_MS = 80L
        private const val MAX_BUFFERED_LEAD_SECONDS = 4.5f
        private const val SCREEN_OFF_MAX_BUFFERED_LEAD_SECONDS = 7.0f
    }
}
