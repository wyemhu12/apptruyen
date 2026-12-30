package com.personal.apptruyen.tts.vieneu

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.os.Process
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import timber.log.Timber
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.LongBuffer
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject
import javax.inject.Singleton

private const val HIGH_SPEED_FLUSH_THRESHOLD = 1.15f
private const val NORMAL_LEADIN_FRAMES = 4
private const val HIGH_SPEED_LEADIN_FRAMES = 6
private const val MAX_STREAM_FLUSH_FRAMES = 10
private const val MAX_ACOUSTIC_INTRA_OP_THREADS = 2
private const val SYNTH_THREAD_NAME = "VieNeuSynthWorker"

internal fun resolveIntraOpSpinControl(): String = "1"

internal fun resolveIntraOpSpinDurationUs(): String = "500"

internal fun resolveInterOpSpinControl(): String = "0"

/**
 * Computes how many acoustic frames to accumulate before calling MOSS streaming decode.
 *
 * Uses live real-time buffered lead seconds (at the active [playbackSpeed]) and caps live
 * streaming flushes to [MAX_STREAM_FLUSH_FRAMES] (`10` frames = `800 ms`) so playback at `1.4x–2.0x`
 * never stalls waiting for a 25-frame batch.
 */
internal fun computeTargetFlushFrames(
    hasEmitted: Boolean,
    bufferedLeadSec: Float,
    playbackSpeed: Float,
    chunkCap: Int,
): Int {
    val cap = chunkCap.coerceAtLeast(1)
    val safeSpeed = playbackSpeed.coerceIn(0.5f, 2.0f)
    if (!hasEmitted) {
        val leadIn = if (safeSpeed > HIGH_SPEED_FLUSH_THRESHOLD) HIGH_SPEED_LEADIN_FRAMES else NORMAL_LEADIN_FRAMES
        return minOf(cap, leadIn)
    }
    val streamCap = minOf(cap, MAX_STREAM_FLUSH_FRAMES)
    return when {
        bufferedLeadSec < 0.40f -> minOf(streamCap, 4)
        bufferedLeadSec < 0.85f -> minOf(streamCap, 6)
        bufferedLeadSec < 1.50f -> minOf(streamCap, 8)
        else -> streamCap
    }
}

/**
 * Caps intra-op threads for the tiny 1-layer acoustic session (`vieneu_acoustic_cached.onnx`,
 * called 16x per frame) to avoid 4–6 thread futex wakeup contention with `allow_spinning = 0`.
 */
internal fun computeAcousticIntraOpThreads(effectiveThreads: Int): Int = minOf(effectiveThreads.coerceAtLeast(1), MAX_ACOUSTIC_INTRA_OP_THREADS)

/**
 * Reusable direct native-order [FloatBuffer] KV-cache slot enforcing exact `OnnxTensor` NIO
 * invariants (`isDirect == true`, `nativeOrder`, `position == 0`, `limit == elemCount`, `remaining == elemCount`).
 */
internal class ReusableKvSlot {
    var shape: LongArray = LongArray(0)
        private set

    var buffer: FloatBuffer = allocateDirectFloatCapacity(0)
        private set

    fun copyFrom(
        src: FloatBuffer,
        newShape: LongArray,
        minCapacityElements: Int = 0,
    ) {
        val dup = src.duplicate()
        dup.rewind()
        val elemCount = dup.remaining()
        ensureCapacity(maxOf(elemCount, minCapacityElements))
        buffer.clear()
        buffer.put(dup)
        buffer.flip()
        shape = newShape.copyOf()
    }

    private fun ensureCapacity(requiredElements: Int) {
        if (requiredElements <= buffer.capacity()) return
        val maxElements = (Int.MAX_VALUE / Float.SIZE_BYTES).toLong()
        require(requiredElements.toLong() <= maxElements) {
            "Requested KV capacity $requiredElements exceeds direct ByteBuffer limit"
        }
        val doubled = buffer.capacity().toLong() * 2L
        val targetElements = maxOf(requiredElements.toLong(), doubled).coerceAtMost(maxElements).toInt()
        buffer = allocateDirectFloatCapacity(targetElements)
    }

    companion object {
        private fun allocateDirectFloatCapacity(elements: Int): FloatBuffer =
            ByteBuffer
                .allocateDirect(elements * Float.SIZE_BYTES)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer()
    }
}

/**
 * ONNX Runtime inference engine for VieNeu-TTS v3 Turbo INT8 + MOSS Streaming Codec.
 */
interface IVieNeuSynthesizer {
    fun currentLoadGeneration(): Long

    fun bumpLoadGeneration(): Long

    fun isLoaded(): Boolean

    fun isPerformanceHintActive(): Boolean = false

    suspend fun ensureLoaded(
        modelRootDir: File,
        intraOpThreads: Int,
    )

    suspend fun synthesizeStream(
        phonemes: String,
        voice: VieNeuLoadedVoice,
        maxNewFrames: Int = 300,
        chunkFrames: Int = 25,
        onAudioChunk: suspend (FloatArray) -> Unit,
    )

    suspend fun synthesizeStream(
        phonemes: String,
        voice: VieNeuLoadedVoice,
        maxNewFrames: Int = 300,
        chunkFrames: Int = 25,
        playbackSpeed: Float,
        bufferedLeadSecondsProvider: (() -> Float)?,
        onAudioChunk: suspend (FloatArray) -> Unit,
    )

    suspend fun unload()

    suspend fun unloadIfGenerationMatches(expectedGeneration: Long)
}

@Singleton
class VieNeuOnnxSynthesizer internal constructor(
    private val performanceHint: ISynthesisPerformanceHint,
    private val synthDispatcher: CoroutineDispatcher?,
    private val currentTidProvider: () -> Int = { safeCurrentLinuxTid() },
    private val taskMapProvider: () -> Map<Int, String> = { OrtWorkerTidDiscovery.readTaskMap() },
    private val isTidAliveProvider: (Int) -> Boolean = { tid -> OrtWorkerTidDiscovery.isTidAlive(tid) },
) : IVieNeuSynthesizer {
    @Inject
    constructor(
        performanceHint: ISynthesisPerformanceHint,
    ) : this(
        performanceHint = performanceHint,
        synthDispatcher = null,
    )

    private class StreamBuffers(
        cfg: VieNeuModelConfig,
    ) {
        val backboneK = Array(2) { Array(cfg.numHiddenLayers) { ReusableKvSlot() } }
        val backboneV = Array(2) { Array(cfg.numHiddenLayers) { ReusableKvSlot() } }
        val localK = Array(2) { Array(cfg.localNumHiddenLayers) { ReusableKvSlot() } }
        val localV = Array(2) { Array(cfg.localNumHiddenLayers) { ReusableKvSlot() } }

        val stepEmbedBuf: FloatBuffer = allocateDirectFloats(cfg.hiddenSize)
        val initTokBuf: FloatBuffer = allocateDirectFloats(2 * cfg.hiddenSize)
        val stepTokBuf: FloatBuffer = allocateDirectFloats(cfg.hiddenSize)
        val pos1Buf: LongBuffer = allocateDirectLongs(1)
        val pos2Buf: LongBuffer =
            allocateDirectLongs(2).apply {
                put(0, 0L)
                put(1, 1L)
            }
        val emptyFloatBuf: FloatBuffer = allocateDirectFloats(0)

        val stepRow = IntArray(cfg.numQuantizers + 1) { cfg.audioPadTokenId }
        val stepEmbedArr = FloatArray(cfg.hiddenSize)
        val initTokArr = FloatArray(2 * cfg.hiddenSize)
        val stepTokArr = FloatArray(cfg.hiddenSize)
        val slot0 = FloatArray(cfg.hiddenSize)
        val hidden1 = FloatArray(cfg.hiddenSize)
        val stepVec = FloatArray(cfg.hiddenSize)
        val decodeHidden = FloatArray(cfg.hiddenSize)
        val samplerScratch = SamplerScratch(cfg.audioVocabSize, DEFAULT_TOP_K)
    }

    private val sessionMutex = Mutex()

    // loadGeneration tracks service-lifecycle ownership (bumped strictly by bumpLoadGeneration()).
    // streamEpoch invalidates active synthesizeStream loops whenever models reload or unload.
    private val loadGeneration = AtomicLong(0L)
    private val streamEpoch = AtomicLong(0L)
    private val activeSynthTasks = AtomicInteger(0)
    private val dispatcherLock = Any()
    private val ownedSynthDispatcherRef = AtomicReference<ExecutorCoroutineDispatcher?>(null)

    @Volatile
    private var loaded = false

    @Volatile
    private var lastStreamAdpfActive = false

    @Volatile
    private var discoveredOrtTids: IntArray = IntArray(0)

    private var loadedDirPath: String? = null
    private var loadedThreads: Int = 0

    private var env: OrtEnvironment? = null
    private var config: VieNeuModelConfig? = null
    private var heads: VieNeuHeads? = null
    private var tokenizer: VieNeuBpeTokenizer? = null
    private var sessPre: OrtSession? = null
    private var sessDec: OrtSession? = null
    private var sessAc: OrtSession? = null
    private var sessCodecStep: OrtSession? = null
    private var mossCodec: MossStreamingCodec? = null

    override fun currentLoadGeneration(): Long = loadGeneration.get()

    override fun bumpLoadGeneration(): Long = loadGeneration.incrementAndGet()

    internal fun currentStreamEpoch(): Long = streamEpoch.get()

    internal fun markLoadedForTest(isLoaded: Boolean) {
        loaded = isLoaded
    }

    override fun isLoaded(): Boolean = loaded

    override fun isPerformanceHintActive(): Boolean = lastStreamAdpfActive

    internal suspend fun <T> withSynthDispatcher(block: suspend () -> T): T {
        val injected = synthDispatcher
        if (injected != null) {
            return withContext(injected) { block() }
        }
        val dispatcher =
            synchronized(dispatcherLock) {
                activeSynthTasks.incrementAndGet()
                ownedSynthDispatcherRef.get()
                    ?: createDedicatedAudioDispatcher(
                        threadName = SYNTH_THREAD_NAME,
                        androidPriority = Process.THREAD_PRIORITY_AUDIO,
                    ).also { ownedSynthDispatcherRef.set(it) }
            }
        return try {
            withContext(dispatcher) { block() }
        } finally {
            val toClose =
                synchronized(dispatcherLock) {
                    val remaining = activeSynthTasks.decrementAndGet()
                    if (remaining == 0 && !loaded) {
                        ownedSynthDispatcherRef.getAndSet(null)
                    } else {
                        null
                    }
                }
            toClose?.close()
        }
    }

    internal suspend fun measureCpuAndReportHint(
        hintSession: ISynthesisHintSession?,
        cpuBlock: suspend () -> Boolean,
        emitBlock: suspend () -> Unit,
    ): Boolean {
        val cpuStartNanos = System.nanoTime()
        val shouldProceed = cpuBlock()
        val cpuDurationNanos = (System.nanoTime() - cpuStartNanos).coerceAtLeast(1L)
        if (!shouldProceed) return false
        hintSession?.reportActualWorkDuration(cpuDurationNanos)
        emitBlock()
        return true
    }

    override suspend fun ensureLoaded(
        modelRootDir: File,
        intraOpThreads: Int,
    ) {
        val effectiveThreads =
            intraOpThreads.coerceIn(1, Runtime.getRuntime().availableProcessors().coerceAtLeast(1))
        val acousticThreads = computeAcousticIntraOpThreads(effectiveThreads)
        val dirPath = modelRootDir.absolutePath

        withSynthDispatcher {
            sessionMutex.withLock {
                if (loaded && loadedDirPath == dirPath && loadedThreads == effectiveThreads) {
                    return@withLock
                }
                unloadLocked()

                val configFile = File(modelRootDir, VieNeuArtifactCatalog.CONFIG_RELATIVE_PATH)
                val tokenizerFile = File(modelRootDir, VieNeuArtifactCatalog.TOKENIZER_RELATIVE_PATH)
                val headsFile = File(modelRootDir, VieNeuArtifactCatalog.HEADS_RELATIVE_PATH)
                val prefillFile = File(modelRootDir, VieNeuArtifactCatalog.PREFILL_ONNX_RELATIVE_PATH)
                val decodeFile = File(modelRootDir, VieNeuArtifactCatalog.DECODE_STEP_ONNX_RELATIVE_PATH)
                val acousticFile = File(modelRootDir, VieNeuArtifactCatalog.ACOUSTIC_ONNX_RELATIVE_PATH)
                val codecFile = File(modelRootDir, VieNeuArtifactCatalog.CODEC_ONNX_RELATIVE_PATH)
                val codecMetaFile = File(modelRootDir, VieNeuArtifactCatalog.CODEC_META_RELATIVE_PATH)

                val parsedConfig =
                    json.decodeFromString<VieNeuModelConfig>(configFile.readText(Charsets.UTF_8))
                val loadedTokenizer = VieNeuBpeTokenizer.fromFile(tokenizerFile)
                val loadedHeads = NpyNpzLoader.loadHeadsFromNpz(headsFile)

                val ortEnv = OrtEnvironment.getEnvironment()
                val intraSpin = resolveIntraOpSpinControl()
                val intraSpinUs = resolveIntraOpSpinDurationUs()
                val interSpin = resolveInterOpSpinControl()
                val options =
                    OrtSession.SessionOptions().apply {
                        setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
                        setInterOpNumThreads(1)
                        setIntraOpNumThreads(effectiveThreads)
                        addConfigEntry("session.intra_op.allow_spinning", intraSpin)
                        addConfigEntry("session.intra_op.spin_duration_us", intraSpinUs)
                        addConfigEntry("session.inter_op.allow_spinning", interSpin)
                    }
                val acousticOptions =
                    OrtSession.SessionOptions().apply {
                        setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
                        setInterOpNumThreads(1)
                        setIntraOpNumThreads(acousticThreads)
                        addConfigEntry("session.intra_op.allow_spinning", intraSpin)
                        addConfigEntry("session.intra_op.spin_duration_us", intraSpinUs)
                        addConfigEntry("session.inter_op.allow_spinning", interSpin)
                    }

                try {
                    currentCoroutineContext().ensureActive()
                    // Load all 4 ONNX models strictly by absolute file path so ORT resolves external .data files
                    // Assign each session immediately so catch { unloadLocked() } closes partially created sessions.
                    val synthTid = currentTidProvider()
                    val pre = ortEnv.createSession(prefillFile.absolutePath, options)
                    sessPre = pre
                    currentCoroutineContext().ensureActive()
                    // Capture task snapshot AFTER sessPre so decode/acoustic/moss workers keep 11-TID budget priority
                    val beforeHotTasks = taskMapProvider()
                    val dec = ortEnv.createSession(decodeFile.absolutePath, options)
                    sessDec = dec
                    currentCoroutineContext().ensureActive()
                    val ac = ortEnv.createSession(acousticFile.absolutePath, acousticOptions)
                    sessAc = ac
                    currentCoroutineContext().ensureActive()
                    val codec = ortEnv.createSession(codecFile.absolutePath, options)
                    sessCodecStep = codec
                    val afterHotTasks = taskMapProvider()
                    val streamingCodec = MossStreamingCodec(ortEnv, codec, codecMetaFile)
                    mossCodec = streamingCodec
                    currentCoroutineContext().ensureActive()
                    val creatorComm = afterHotTasks[synthTid].orEmpty()
                    discoveredOrtTids =
                        OrtWorkerTidDiscovery.filterCandidateOrtTids(
                            before = beforeHotTasks,
                            after = afterHotTasks,
                            excludeTids = if (synthTid > 0) setOf(synthTid) else emptySet(),
                            creatorComm = creatorComm,
                        )

                    env = ortEnv
                    config = parsedConfig
                    heads = loadedHeads
                    tokenizer = loadedTokenizer
                    loadedDirPath = dirPath
                    loadedThreads = effectiveThreads
                    loaded = true
                    streamEpoch.incrementAndGet()

                    Timber.i(
                        "Loaded VieNeu-TTS v3 Turbo ONNX (threads=%d, acThreads=%d, ortTids=%d, L=%d, n_vq=%d)",
                        effectiveThreads,
                        acousticThreads,
                        discoveredOrtTids.size,
                        parsedConfig.numHiddenLayers,
                        parsedConfig.numQuantizers,
                    )
                } catch (e: Throwable) {
                    unloadLocked()
                    throw e
                } finally {
                    try {
                        options.close()
                    } catch (_: Exception) {
                    }
                    try {
                        acousticOptions.close()
                    } catch (_: Exception) {
                    }
                }
            }
        }
    }

    override suspend fun synthesizeStream(
        phonemes: String,
        voice: VieNeuLoadedVoice,
        maxNewFrames: Int,
        chunkFrames: Int,
        onAudioChunk: suspend (FloatArray) -> Unit,
    ) {
        synthesizeStream(
            phonemes = phonemes,
            voice = voice,
            maxNewFrames = maxNewFrames,
            chunkFrames = chunkFrames,
            playbackSpeed = 1.0f,
            bufferedLeadSecondsProvider = null,
            onAudioChunk = onAudioChunk,
        )
    }

    override suspend fun synthesizeStream(
        phonemes: String,
        voice: VieNeuLoadedVoice,
        maxNewFrames: Int,
        chunkFrames: Int,
        playbackSpeed: Float,
        bufferedLeadSecondsProvider: (() -> Float)?,
        onAudioChunk: suspend (FloatArray) -> Unit,
    ) {
        if (phonemes.isBlank()) return
        val safeSpeed = playbackSpeed.coerceIn(0.5f, 2.0f)
        val effectiveMaxFrames =
            minOf(maxNewFrames, VieNeuTextChunker.maxExpectedFrames(phonemes)).coerceAtLeast(1)

        withSynthDispatcher {
            currentCoroutineContext().ensureActive()

            val streamStartNanos = System.nanoTime()
            val cfg: VieNeuModelConfig
            val hds: VieNeuHeads
            val ortEnv: OrtEnvironment
            val dec: OrtSession
            val ac: OrtSession
            val codec: MossStreamingCodec
            val myGen: Long

            val buffers: StreamBuffers
            var hiddenVec: FloatArray
            var backboneBank = 0
            val speakerAnchor: FloatArray?
            val promptLen: Int
            val prefillStartNanos = System.nanoTime()
            val beforePrefillTasks = if (discoveredOrtTids.isEmpty()) taskMapProvider() else emptyMap()
            val synthTid = currentTidProvider()

            sessionMutex.withLock {
                if (!loaded) {
                    throw IllegalStateException("Mô hình VieNeu-TTS chưa được nạp.")
                }
                myGen = streamEpoch.get()
                cfg = config ?: throw IllegalStateException("Thiếu cấu hình VieNeu-TTS.")
                hds = heads ?: throw IllegalStateException("Thiếu trọng số embedding VieNeu-TTS.")
                val tok = tokenizer ?: throw IllegalStateException("Thiếu bộ tách token VieNeu-TTS.")
                ortEnv = env ?: throw IllegalStateException("Thiếu môi trường ONNX Runtime.")
                val pre = sessPre ?: throw IllegalStateException("Thiếu phiên ONNX Prefill.")
                dec = sessDec ?: throw IllegalStateException("Thiếu phiên ONNX Decode.")
                ac = sessAc ?: throw IllegalStateException("Thiếu phiên ONNX Acoustic.")
                codec = mossCodec ?: throw IllegalStateException("Thiếu bộ giải mã MOSS.")

                buffers = StreamBuffers(cfg)
                speakerAnchor =
                    if (cfg.useSpeakerEmbedding &&
                        hds.xvecW != null &&
                        hds.xvecB != null &&
                        hds.xvecLnW != null &&
                        hds.xvecLnB != null
                    ) {
                        VieNeuSampler.computeSpeakerAnchor(
                            speakerEmb = voice.speakerEmbedding,
                            xvecW = hds.xvecW,
                            xvecB = hds.xvecB,
                            xvecLnW = hds.xvecLnW,
                            xvecLnB = hds.xvecLnB,
                            xvecLnEps = hds.xvecLnEps,
                            hiddenSize = cfg.hiddenSize,
                            speakerDim = cfg.speakerEmbeddingDim,
                        )
                    } else {
                        null
                    }

                val rows = buildPromptRows(tok, cfg, phonemes, voice.refCodes)
                promptLen = rows.size
                val promptEmbeds =
                    VieNeuSampler.embedRows(
                        rows = rows,
                        textEmb = hds.textEmb,
                        audioEmb = hds.audioEmb,
                        hiddenSize = cfg.hiddenSize,
                        numQuantizers = cfg.numQuantizers,
                        audioPadTokenId = cfg.audioPadTokenId,
                        speakerAnchor = speakerAnchor,
                    )

                hiddenVec =
                    runPrefill(
                        env = ortEnv,
                        sessPre = pre,
                        cfg = cfg,
                        promptEmbeds = promptEmbeds,
                        promptLen = promptLen,
                        dstK = buffers.backboneK[0],
                        dstV = buffers.backboneV[0],
                    )
                codec.resetState()
            }
            if (discoveredOrtTids.isEmpty() && beforePrefillTasks.isNotEmpty()) {
                val afterPrefillTasks = taskMapProvider()
                discoveredOrtTids =
                    OrtWorkerTidDiscovery.filterCandidateOrtTids(
                        before = beforePrefillTasks,
                        after = afterPrefillTasks,
                        excludeTids = if (synthTid > 0) setOf(synthTid) else emptySet(),
                        creatorComm = afterPrefillTasks[synthTid].orEmpty(),
                    )
            }
            val prefillMs = (System.nanoTime() - prefillStartNanos) / 1_000_000L

            val history = RepetitionHistory(cfg.numQuantizers, RepetitionHistory.DEFAULT_WINDOW, cfg.audioVocabSize)
            val audioLogits = FloatArray(cfg.audioVocabSize)
            val textLogits = FloatArray(hds.textVocab)
            val frameBuffer = ArrayList<IntArray>(minOf(chunkFrames.coerceAtLeast(1), MAX_STREAM_FLUSH_FRAMES))

            var emittedSamples = 0L
            var firstEmitNanos = 0L
            var generatedFrames = 0
            var acousticNanos = 0L
            var decodeNanos = 0L
            var mossNanos = 0L

            fun currentBufferedLeadSec(): Float {
                if (bufferedLeadSecondsProvider != null) {
                    return bufferedLeadSecondsProvider().coerceAtLeast(0f)
                }
                if (firstEmitNanos == 0L) return 0f
                val elapsedSec = (System.nanoTime() - firstEmitNanos) / 1_000_000_000.0
                val audioPlaySec = emittedSamples.toDouble() / (cfg.audioSampleRate.toDouble() * safeSpeed)
                return (audioPlaySec - elapsedSec).toFloat().coerceAtLeast(0f)
            }

            val hintTids = OrtWorkerTidDiscovery.buildHintTids(synthTid, discoveredOrtTids, isTidAliveProvider)
            val targetWorkNanos = computeAdpfTargetWorkNanos(safeSpeed, sampleRate = cfg.audioSampleRate)
            val hintSession = performanceHint.openSession(hintTids, targetWorkNanos)
            lastStreamAdpfActive = hintSession?.isActive == true

            try {
                for (t in 0 until effectiveMaxFrames) {
                    currentCoroutineContext().ensureActive()

                    var wavChunk: FloatArray? = null
                    var eosReached = false

                    val continued =
                        measureCpuAndReportHint(
                            hintSession = hintSession,
                            cpuBlock = {
                                sessionMutex.withLock {
                                    if (!loaded || streamEpoch.get() != myGen) {
                                        false
                                    } else {
                                        val acStart = System.nanoTime()
                                        val (codes, eos) =
                                            runAcousticFrame(
                                                env = ortEnv,
                                                sessAc = ac,
                                                cfg = cfg,
                                                hds = hds,
                                                condHidden = hiddenVec,
                                                history = history,
                                                audioLogits = audioLogits,
                                                textLogits = textLogits,
                                                buffers = buffers,
                                            )
                                        acousticNanos += (System.nanoTime() - acStart)
                                        eosReached = eos
                                        frameBuffer += codes
                                        generatedFrames += 1

                                        if (!eos) {
                                            val decStart = System.nanoTime()
                                            buffers.stepRow[0] = cfg.speechGenerationStartTokenId
                                            for (q in 0 until cfg.numQuantizers) {
                                                buffers.stepRow[q + 1] = codes[q]
                                            }
                                            VieNeuSampler.embedRowInto(
                                                row = buffers.stepRow,
                                                textEmb = hds.textEmb,
                                                audioEmb = hds.audioEmb,
                                                hiddenSize = cfg.hiddenSize,
                                                numQuantizers = cfg.numQuantizers,
                                                audioPadTokenId = cfg.audioPadTokenId,
                                                speakerAnchor = speakerAnchor,
                                                out = buffers.stepEmbedArr,
                                            )
                                            val nextBank = 1 - backboneBank
                                            hiddenVec =
                                                runDecodeStep(
                                                    env = ortEnv,
                                                    sessDec = dec,
                                                    cfg = cfg,
                                                    position = (promptLen + t).toLong(),
                                                    srcK = buffers.backboneK[backboneBank],
                                                    srcV = buffers.backboneV[backboneBank],
                                                    dstK = buffers.backboneK[nextBank],
                                                    dstV = buffers.backboneV[nextBank],
                                                    buffers = buffers,
                                                )
                                            backboneBank = nextBank
                                            decodeNanos += (System.nanoTime() - decStart)
                                        }

                                        val targetFrames =
                                            computeTargetFlushFrames(
                                                hasEmitted = firstEmitNanos != 0L,
                                                bufferedLeadSec = currentBufferedLeadSec(),
                                                playbackSpeed = safeSpeed,
                                                chunkCap = chunkFrames,
                                            )
                                        if (frameBuffer.size >= targetFrames || eos) {
                                            val mossStart = System.nanoTime()
                                            wavChunk = codec.decodeFrames(frameBuffer, cfg.numQuantizers)
                                            mossNanos += (System.nanoTime() - mossStart)
                                            frameBuffer.clear()
                                        }
                                        true
                                    }
                                }
                            },
                            emitBlock = {
                                // Emit outside sessionMutex so playback pacing / cancellation never blocks unload()
                                val readyChunk = wavChunk
                                if (readyChunk != null && readyChunk.isNotEmpty()) {
                                    if (firstEmitNanos == 0L) {
                                        firstEmitNanos = System.nanoTime()
                                    }
                                    emittedSamples += readyChunk.size
                                    onAudioChunk(readyChunk)
                                }
                            },
                        )
                    if (!continued) return@withSynthDispatcher
                    if (eosReached) break
                }

                if (frameBuffer.isNotEmpty()) {
                    currentCoroutineContext().ensureActive()
                    val tailChunk =
                        sessionMutex.withLock {
                            if (!loaded || streamEpoch.get() != myGen) {
                                FloatArray(0)
                            } else {
                                val mossStart = System.nanoTime()
                                codec.decodeFrames(frameBuffer, cfg.numQuantizers).also {
                                    mossNanos += (System.nanoTime() - mossStart)
                                    frameBuffer.clear()
                                }
                            }
                        }
                    if (tailChunk.isNotEmpty()) {
                        emittedSamples += tailChunk.size
                        onAudioChunk(tailChunk)
                    }
                }

                val wallMs = (System.nanoTime() - streamStartNanos) / 1_000_000L
                val audioSec = emittedSamples.toDouble() / cfg.audioSampleRate.toDouble()
                val rtf = if (audioSec > 0.0) (wallMs / 1000.0) / audioSec else 0.0
                Timber.d(
                    "VieNeu synth: frames=%d audio=%.2fs wall=%dms rtf=%.2f adpf=%b (prefill=%d ac=%d dec=%d moss=%d ms) speed=%.2fx",
                    generatedFrames,
                    audioSec,
                    wallMs,
                    rtf,
                    lastStreamAdpfActive,
                    prefillMs,
                    acousticNanos / 1_000_000L,
                    decodeNanos / 1_000_000L,
                    mossNanos / 1_000_000L,
                    safeSpeed,
                )
            } finally {
                hintSession?.close()
            }
        }
    }

    override suspend fun unload() {
        withContext(Dispatchers.IO) {
            sessionMutex.withLock {
                unloadLocked()
            }
        }
    }

    override suspend fun unloadIfGenerationMatches(expectedGeneration: Long) {
        withContext(Dispatchers.IO) {
            sessionMutex.withLock {
                if (loadGeneration.get() != expectedGeneration) return@withLock
                unloadLocked()
            }
        }
    }

    private fun unloadLocked() {
        loaded = false
        streamEpoch.incrementAndGet()
        loadedDirPath = null
        loadedThreads = 0
        discoveredOrtTids = IntArray(0)
        lastStreamAdpfActive = false
        mossCodec = null
        heads = null
        tokenizer = null
        config = null
        closeSessionQuietly(sessPre).also { sessPre = null }
        closeSessionQuietly(sessDec).also { sessDec = null }
        closeSessionQuietly(sessAc).also { sessAc = null }
        closeSessionQuietly(sessCodecStep).also { sessCodecStep = null }
        val toClose =
            synchronized(dispatcherLock) {
                if (activeSynthTasks.get() == 0) {
                    ownedSynthDispatcherRef.getAndSet(null)
                } else {
                    null
                }
            }
        toClose?.close()
    }

    private fun closeSessionQuietly(session: OrtSession?) {
        if (session == null) return
        try {
            session.close()
        } catch (e: Exception) {
            Timber.w(e, "Failed closing ONNX session")
        }
    }

    private fun buildPromptRows(
        tokenizer: VieNeuBpeTokenizer,
        cfg: VieNeuModelConfig,
        phonemes: String,
        refCodes: Array<IntArray>,
    ): Array<IntArray> {
        val phoneIds = tokenizer.encode(phonemes)
        val textCount = phoneIds.size + 3
        val totalRows = textCount + refCodes.size
        val rows = Array(totalRows) { IntArray(cfg.numQuantizers + 1) { cfg.audioPadTokenId } }
        rows[0][0] = cfg.defaultStyleTokenId
        rows[1][0] = cfg.textPromptStartTokenId
        for (i in phoneIds.indices) {
            rows[i + 2][0] = phoneIds[i]
        }
        rows[textCount - 1][0] = cfg.textPromptEndTokenId

        for (r in refCodes.indices) {
            val dest = rows[textCount + r]
            dest[0] = cfg.audioRefSlotTokenId
            val src = refCodes[r]
            val copyLen = minOf(cfg.numQuantizers, src.size)
            for (q in 0 until copyLen) {
                dest[q + 1] = src[q]
            }
        }
        return rows
    }

    private fun runPrefill(
        env: OrtEnvironment,
        sessPre: OrtSession,
        cfg: VieNeuModelConfig,
        promptEmbeds: FloatArray,
        promptLen: Int,
        dstK: Array<ReusableKvSlot>,
        dstV: Array<ReusableKvSlot>,
    ): FloatArray {
        val embedBuf =
            allocateDirectFloats(promptEmbeds.size).apply {
                put(promptEmbeds)
                flip()
            }
        val inputTensor =
            OnnxTensor.createTensor(
                env,
                embedBuf,
                longArrayOf(1L, promptLen.toLong(), cfg.hiddenSize.toLong()),
            )
        try {
            sessPre.run(mapOf("inputs_embeds" to inputTensor)).use { result ->
                val hiddenTensor = result[0] as OnnxTensor
                val hiddenBuf = hiddenTensor.floatBuffer
                val lastRowOffset = (promptLen - 1) * cfg.hiddenSize
                val lastHidden = FloatArray(cfg.hiddenSize)
                for (h in 0 until cfg.hiddenSize) {
                    lastHidden[h] = hiddenBuf.get(lastRowOffset + h)
                }

                val layers = cfg.numHiddenLayers
                for (i in 0 until layers) {
                    val kTensor = result[1 + i] as OnnxTensor
                    dstK[i].copyFrom(kTensor.floatBuffer, kTensor.info.shape)
                    val vTensor = result[1 + layers + i] as OnnxTensor
                    dstV[i].copyFrom(vTensor.floatBuffer, vTensor.info.shape)
                }
                return lastHidden
            }
        } finally {
            inputTensor.close()
        }
    }

    private fun runDecodeStep(
        env: OrtEnvironment,
        sessDec: OrtSession,
        cfg: VieNeuModelConfig,
        position: Long,
        srcK: Array<ReusableKvSlot>,
        srcV: Array<ReusableKvSlot>,
        dstK: Array<ReusableKvSlot>,
        dstV: Array<ReusableKvSlot>,
        buffers: StreamBuffers,
    ): FloatArray {
        val layers = cfg.numHiddenLayers
        val feed = LinkedHashMap<String, OnnxTensor>(2 + layers * 2)
        val created = ArrayList<OnnxTensor>(2 + layers * 2)

        try {
            buffers.stepEmbedBuf.clear()
            buffers.stepEmbedBuf.put(buffers.stepEmbedArr)
            buffers.stepEmbedBuf.flip()
            val embedTensor =
                OnnxTensor.createTensor(
                    env,
                    buffers.stepEmbedBuf,
                    longArrayOf(1L, 1L, cfg.hiddenSize.toLong()),
                )
            created += embedTensor
            feed["inputs_embeds"] = embedTensor

            buffers.pos1Buf.clear()
            buffers.pos1Buf.put(position)
            buffers.pos1Buf.flip()
            val posTensor = OnnxTensor.createTensor(env, buffers.pos1Buf, longArrayOf(1L, 1L))
            created += posTensor
            feed["position_ids"] = posTensor

            for (i in 0 until layers) {
                srcK[i].buffer.rewind()
                val kTensor = OnnxTensor.createTensor(env, srcK[i].buffer, srcK[i].shape)
                created += kTensor
                feed["past_k_$i"] = kTensor

                srcV[i].buffer.rewind()
                val vTensor = OnnxTensor.createTensor(env, srcV[i].buffer, srcV[i].shape)
                created += vTensor
                feed["past_v_$i"] = vTensor
            }

            sessDec.run(feed).use { result ->
                val hiddenTensor = result[0] as OnnxTensor
                val hiddenBuf = hiddenTensor.floatBuffer
                for (h in 0 until cfg.hiddenSize) {
                    buffers.decodeHidden[h] = hiddenBuf.get(h)
                }
                for (i in 0 until layers) {
                    val kOut = result[1 + i] as OnnxTensor
                    dstK[i].copyFrom(kOut.floatBuffer, kOut.info.shape)
                    val vOut = result[1 + layers + i] as OnnxTensor
                    dstV[i].copyFrom(vOut.floatBuffer, vOut.info.shape)
                }
                return buffers.decodeHidden
            }
        } finally {
            for (tensor in created) {
                try {
                    tensor.close()
                } catch (_: Exception) {
                }
            }
        }
    }

    private fun runAcousticFrame(
        env: OrtEnvironment,
        sessAc: OrtSession,
        cfg: VieNeuModelConfig,
        hds: VieNeuHeads,
        condHidden: FloatArray,
        history: RepetitionHistory,
        audioLogits: FloatArray,
        textLogits: FloatArray,
        buffers: StreamBuffers,
    ): Pair<IntArray, Boolean> {
        val hSize = cfg.hiddenSize
        val localLayers = cfg.localNumHiddenLayers
        val codes = IntArray(cfg.numQuantizers)

        // First call: token_emb [1, 2, H] = [condHidden, text_emb[sgs]], position_ids = [[0, 1]], empty past_k/v
        System.arraycopy(condHidden, 0, buffers.initTokArr, 0, hSize)
        System.arraycopy(hds.textEmb, cfg.speechGenerationStartTokenId * hSize, buffers.initTokArr, hSize, hSize)

        var localBank = 0
        val initCreated = ArrayList<OnnxTensor>(2 + localLayers * 2)
        try {
            val feed = LinkedHashMap<String, OnnxTensor>(2 + localLayers * 2)
            buffers.initTokBuf.clear()
            buffers.initTokBuf.put(buffers.initTokArr)
            buffers.initTokBuf.flip()
            val tokTensor =
                OnnxTensor.createTensor(env, buffers.initTokBuf, longArrayOf(1L, 2L, hSize.toLong()))
            initCreated += tokTensor
            feed["token_emb"] = tokTensor

            buffers.pos2Buf.rewind()
            val posTensor = OnnxTensor.createTensor(env, buffers.pos2Buf, longArrayOf(1L, 2L))
            initCreated += posTensor
            feed["position_ids"] = posTensor

            val emptyShape = longArrayOf(1L, cfg.localNumAttentionHeads.toLong(), 0L, cfg.localHeadDim.toLong())
            for (i in 0 until localLayers) {
                buffers.emptyFloatBuf.rewind()
                val ek = OnnxTensor.createTensor(env, buffers.emptyFloatBuf, emptyShape)
                initCreated += ek
                feed["past_k_$i"] = ek
                buffers.emptyFloatBuf.rewind()
                val ev = OnnxTensor.createTensor(env, buffers.emptyFloatBuf, emptyShape)
                initCreated += ev
                feed["past_v_$i"] = ev
            }

            sessAc.run(feed).use { result ->
                val hTensor = result[0] as OnnxTensor
                val hBuf = hTensor.floatBuffer
                for (h in 0 until hSize) {
                    buffers.slot0[h] = hBuf.get(h)
                    buffers.hidden1[h] = hBuf.get(hSize + h)
                }
                val dstK = buffers.localK[0]
                val dstV = buffers.localV[0]
                for (i in 0 until localLayers) {
                    val kOut = result[1 + i] as OnnxTensor
                    dstK[i].copyFrom(kOut.floatBuffer, kOut.info.shape)
                    val vOut = result[1 + localLayers + i] as OnnxTensor
                    dstV[i].copyFrom(vOut.floatBuffer, vOut.info.shape)
                }
            }
        } finally {
            for (t in initCreated) {
                try {
                    t.close()
                } catch (_: Exception) {
                }
            }
        }

        fun sampleCodebook(
            ch: Int,
            vec: FloatArray,
        ): Int {
            VieNeuSampler.matVecTranspose(vec, hds.audioEmb[ch], cfg.audioVocabSize, hSize, audioLogits)
            val code =
                VieNeuSampler.sampleWithCounts(
                    logits = audioLogits,
                    scratch = buffers.samplerScratch,
                    temperature = DEFAULT_TEMPERATURE,
                    topK = DEFAULT_TOP_K,
                    topP = DEFAULT_TOP_P,
                    repetitionPenalty = DEFAULT_REP_PENALTY,
                    penalizedCounts = history.countsFor(ch),
                )
            history.add(ch, code)
            return code
        }

        codes[0] = sampleCodebook(0, buffers.hidden1)

        for (ch in 1 until cfg.numQuantizers) {
            val prevEmbTable = hds.audioEmb[ch - 1]
            System.arraycopy(prevEmbTable, codes[ch - 1] * hSize, buffers.stepTokArr, 0, hSize)

            val srcK = buffers.localK[localBank]
            val srcV = buffers.localV[localBank]
            val nextLocalBank = 1 - localBank
            val dstK = buffers.localK[nextLocalBank]
            val dstV = buffers.localV[nextLocalBank]

            val stepCreated = ArrayList<OnnxTensor>(2 + localLayers * 2)
            try {
                val feed = LinkedHashMap<String, OnnxTensor>(2 + localLayers * 2)
                buffers.stepTokBuf.clear()
                buffers.stepTokBuf.put(buffers.stepTokArr)
                buffers.stepTokBuf.flip()
                val tokTensor =
                    OnnxTensor.createTensor(
                        env,
                        buffers.stepTokBuf,
                        longArrayOf(1L, 1L, hSize.toLong()),
                    )
                stepCreated += tokTensor
                feed["token_emb"] = tokTensor

                buffers.pos1Buf.clear()
                buffers.pos1Buf.put((ch + 1).toLong())
                buffers.pos1Buf.flip()
                val posTensor = OnnxTensor.createTensor(env, buffers.pos1Buf, longArrayOf(1L, 1L))
                stepCreated += posTensor
                feed["position_ids"] = posTensor

                for (i in 0 until localLayers) {
                    srcK[i].buffer.rewind()
                    val kTensor = OnnxTensor.createTensor(env, srcK[i].buffer, srcK[i].shape)
                    stepCreated += kTensor
                    feed["past_k_$i"] = kTensor

                    srcV[i].buffer.rewind()
                    val vTensor = OnnxTensor.createTensor(env, srcV[i].buffer, srcV[i].shape)
                    stepCreated += vTensor
                    feed["past_v_$i"] = vTensor
                }

                sessAc.run(feed).use { result ->
                    val hTensor = result[0] as OnnxTensor
                    val hBuf = hTensor.floatBuffer
                    for (h in 0 until hSize) {
                        buffers.stepVec[h] = hBuf.get(h)
                    }
                    for (i in 0 until localLayers) {
                        val kOut = result[1 + i] as OnnxTensor
                        dstK[i].copyFrom(kOut.floatBuffer, kOut.info.shape)
                        val vOut = result[1 + localLayers + i] as OnnxTensor
                        dstV[i].copyFrom(vOut.floatBuffer, vOut.info.shape)
                    }
                }
                localBank = nextLocalBank
            } finally {
                for (t in stepCreated) {
                    try {
                        t.close()
                    } catch (_: Exception) {
                    }
                }
            }

            codes[ch] = sampleCodebook(ch, buffers.stepVec)
        }

        VieNeuSampler.matVecTranspose(buffers.slot0, hds.textEmb, hds.textVocab, hSize, textLogits)
        val eos = VieNeuSampler.argmax(textLogits) == cfg.speechGenerationEndTokenId
        return codes to eos
    }

    companion object {
        private const val DEFAULT_TEMPERATURE = 0.8f
        private const val DEFAULT_TOP_K = 25
        private const val DEFAULT_TOP_P = 0.95f
        private const val DEFAULT_REP_PENALTY = 1.2f

        private val json = Json { ignoreUnknownKeys = true }

        private fun allocateDirectFloats(count: Int): FloatBuffer =
            ByteBuffer
                .allocateDirect(count * Float.SIZE_BYTES)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer()

        private fun allocateDirectLongs(count: Int): LongBuffer =
            ByteBuffer
                .allocateDirect(count * Long.SIZE_BYTES)
                .order(ByteOrder.nativeOrder())
                .asLongBuffer()
    }
}
