package com.personal.apptruyen.tts.vieneu

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import kotlinx.coroutines.Dispatchers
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
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton

/**
 * ONNX Runtime inference engine for VieNeu-TTS v3 Turbo INT8 + MOSS Streaming Codec.
 */
interface IVieNeuSynthesizer {
    fun currentLoadGeneration(): Long

    fun bumpLoadGeneration(): Long

    fun isLoaded(): Boolean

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

    suspend fun unload()

    suspend fun unloadIfGenerationMatches(expectedGeneration: Long)
}

@Singleton
class VieNeuOnnxSynthesizer
    @Inject
    constructor() : IVieNeuSynthesizer {
        private class KvState(
            var shape: LongArray,
            var buffer: FloatBuffer,
        )

        private val sessionMutex = Mutex()
        private val loadGeneration = AtomicLong(0L)

        @Volatile
        private var loaded = false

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

        override fun isLoaded(): Boolean = loaded

        override suspend fun ensureLoaded(
            modelRootDir: File,
            intraOpThreads: Int,
        ) {
            val effectiveThreads =
                intraOpThreads.coerceIn(1, Runtime.getRuntime().availableProcessors().coerceAtLeast(1))
            val dirPath = modelRootDir.absolutePath

            withContext(Dispatchers.IO) {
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
                    val options =
                        OrtSession.SessionOptions().apply {
                            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
                            setInterOpNumThreads(1)
                            setIntraOpNumThreads(effectiveThreads)
                            addConfigEntry("session.intra_op.allow_spinning", "0")
                        }

                    try {
                        // Load all 4 ONNX models strictly by absolute file path so ORT resolves external .data files
                        val pre = ortEnv.createSession(prefillFile.absolutePath, options)
                        val dec = ortEnv.createSession(decodeFile.absolutePath, options)
                        val ac = ortEnv.createSession(acousticFile.absolutePath, options)
                        val codec = ortEnv.createSession(codecFile.absolutePath, options)
                        val streamingCodec = MossStreamingCodec(ortEnv, codec, codecMetaFile)

                        env = ortEnv
                        config = parsedConfig
                        heads = loadedHeads
                        tokenizer = loadedTokenizer
                        sessPre = pre
                        sessDec = dec
                        sessAc = ac
                        sessCodecStep = codec
                        mossCodec = streamingCodec
                        loadedDirPath = dirPath
                        loadedThreads = effectiveThreads
                        loaded = true
                        loadGeneration.incrementAndGet()

                        Timber.i(
                            "Loaded VieNeu-TTS v3 Turbo ONNX (threads=%d, L=%d, n_vq=%d)",
                            effectiveThreads,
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
            if (phonemes.isBlank()) return
            val effectiveMaxFrames =
                minOf(maxNewFrames, VieNeuTextChunker.maxExpectedFrames(phonemes)).coerceAtLeast(1)

            withContext(Dispatchers.Default) {
                currentCoroutineContext().ensureActive()

                val cfg: VieNeuModelConfig
                val hds: VieNeuHeads
                val tok: VieNeuBpeTokenizer
                val ortEnv: OrtEnvironment
                val pre: OrtSession
                val dec: OrtSession
                val ac: OrtSession
                val codec: MossStreamingCodec
                val myGen: Long

                // Initial prefill under sessionMutex
                var hiddenVec: FloatArray
                var backbonePastK: Array<KvState>
                var backbonePastV: Array<KvState>
                val speakerAnchor: FloatArray?
                val promptLen: Int

                sessionMutex.withLock {
                    if (!loaded) {
                        throw IllegalStateException("Mô hình VieNeu-TTS chưa được nạp.")
                    }
                    myGen = loadGeneration.get()
                    cfg = config ?: throw IllegalStateException("Thiếu cấu hình VieNeu-TTS.")
                    hds = heads ?: throw IllegalStateException("Thiếu trọng số embedding VieNeu-TTS.")
                    tok = tokenizer ?: throw IllegalStateException("Thiếu bộ tách token VieNeu-TTS.")
                    ortEnv = env ?: throw IllegalStateException("Thiếu môi trường ONNX Runtime.")
                    pre = sessPre ?: throw IllegalStateException("Thiếu phiên ONNX Prefill.")
                    dec = sessDec ?: throw IllegalStateException("Thiếu phiên ONNX Decode.")
                    ac = sessAc ?: throw IllegalStateException("Thiếu phiên ONNX Acoustic.")
                    codec = mossCodec ?: throw IllegalStateException("Thiếu bộ giải mã MOSS.")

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

                    val prefillResult = runPrefill(ortEnv, pre, cfg, promptEmbeds, promptLen)
                    hiddenVec = prefillResult.lastHidden
                    backbonePastK = prefillResult.pastK
                    backbonePastV = prefillResult.pastV
                    codec.resetState()
                }

                val history = RepetitionHistory(cfg.numQuantizers, RepetitionHistory.DEFAULT_WINDOW, cfg.audioVocabSize)
                val audioLogits = FloatArray(cfg.audioVocabSize)
                val textLogits = FloatArray(hds.textVocab)
                val stepSlot = arrayOf(IntArray(cfg.numQuantizers + 1) { cfg.audioPadTokenId })
                val frameBuffer = ArrayList<IntArray>(chunkFrames.coerceAtLeast(1))

                var emittedSamples = 0L
                var firstEmitNanos = 0L

                fun targetFlushFrames(): Int {
                    val cap = chunkFrames.coerceAtLeast(1)
                    if (firstEmitNanos == 0L) return minOf(cap, STREAM_LEADIN_FRAMES)
                    val elapsedSec = (System.nanoTime() - firstEmitNanos) / 1_000_000_000.0
                    val leadSec = emittedSamples.toDouble() / cfg.audioSampleRate.toDouble() - elapsedSec
                    return when {
                        leadSec < 0.20 -> minOf(cap, STREAM_LEADIN_FRAMES)
                        leadSec < 0.55 -> minOf(cap, 6)
                        leadSec < 1.10 -> minOf(cap, 8)
                        else -> cap
                    }
                }

                for (t in 0 until effectiveMaxFrames) {
                    currentCoroutineContext().ensureActive()

                    var wavChunk: FloatArray? = null
                    var eosReached = false

                    sessionMutex.withLock {
                        if (!loaded || loadGeneration.get() != myGen) return@withContext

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
                            )
                        eosReached = eos
                        frameBuffer += codes

                        if (!eos) {
                            stepSlot[0][0] = cfg.speechGenerationStartTokenId
                            for (q in 0 until cfg.numQuantizers) {
                                stepSlot[0][q + 1] = codes[q]
                            }
                            val stepEmbed =
                                VieNeuSampler.embedRows(
                                    rows = stepSlot,
                                    textEmb = hds.textEmb,
                                    audioEmb = hds.audioEmb,
                                    hiddenSize = cfg.hiddenSize,
                                    numQuantizers = cfg.numQuantizers,
                                    audioPadTokenId = cfg.audioPadTokenId,
                                    speakerAnchor = speakerAnchor,
                                )
                            val decResult =
                                runDecodeStep(
                                    env = ortEnv,
                                    sessDec = dec,
                                    cfg = cfg,
                                    stepEmbed = stepEmbed,
                                    position = (promptLen + t).toLong(),
                                    pastK = backbonePastK,
                                    pastV = backbonePastV,
                                )
                            hiddenVec = decResult.hidden
                            backbonePastK = decResult.pastK
                            backbonePastV = decResult.pastV
                        }

                        if (frameBuffer.size >= targetFlushFrames() || eos) {
                            wavChunk = codec.decodeFrames(frameBuffer, cfg.numQuantizers)
                            frameBuffer.clear()
                        }
                    }

                    // Emit outside sessionMutex so playback pacing / cancellation never blocks unload()
                    val readyChunk = wavChunk
                    if (readyChunk != null && readyChunk.isNotEmpty()) {
                        if (firstEmitNanos == 0L) {
                            firstEmitNanos = System.nanoTime()
                        }
                        emittedSamples += readyChunk.size
                        onAudioChunk(readyChunk)
                    }
                    if (eosReached) break
                }

                if (frameBuffer.isNotEmpty()) {
                    currentCoroutineContext().ensureActive()
                    val tailChunk =
                        sessionMutex.withLock {
                            if (!loaded || loadGeneration.get() != myGen) {
                                FloatArray(0)
                            } else {
                                codec.decodeFrames(frameBuffer, cfg.numQuantizers).also { frameBuffer.clear() }
                            }
                        }
                    if (tailChunk.isNotEmpty()) {
                        onAudioChunk(tailChunk)
                    }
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
            loadedDirPath = null
            loadedThreads = 0
            mossCodec = null
            heads = null
            tokenizer = null
            config = null
            closeSessionQuietly(sessPre).also { sessPre = null }
            closeSessionQuietly(sessDec).also { sessDec = null }
            closeSessionQuietly(sessAc).also { sessAc = null }
            closeSessionQuietly(sessCodecStep).also { sessCodecStep = null }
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

        private data class PrefillOutput(
            val lastHidden: FloatArray,
            val pastK: Array<KvState>,
            val pastV: Array<KvState>,
        )

        private fun runPrefill(
            env: OrtEnvironment,
            sessPre: OrtSession,
            cfg: VieNeuModelConfig,
            promptEmbeds: FloatArray,
            promptLen: Int,
        ): PrefillOutput {
            val embedBuf = allocateDirectFloatBuffer(promptEmbeds)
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
                    val pastK =
                        Array(layers) { i ->
                            copyTensorToKvState(result[1 + i] as OnnxTensor)
                        }
                    val pastV =
                        Array(layers) { i ->
                            copyTensorToKvState(result[1 + layers + i] as OnnxTensor)
                        }
                    return PrefillOutput(lastHidden, pastK, pastV)
                }
            } finally {
                inputTensor.close()
            }
        }

        private data class DecodeStepOutput(
            val hidden: FloatArray,
            val pastK: Array<KvState>,
            val pastV: Array<KvState>,
        )

        private fun runDecodeStep(
            env: OrtEnvironment,
            sessDec: OrtSession,
            cfg: VieNeuModelConfig,
            stepEmbed: FloatArray,
            position: Long,
            pastK: Array<KvState>,
            pastV: Array<KvState>,
        ): DecodeStepOutput {
            val layers = cfg.numHiddenLayers
            val feed = LinkedHashMap<String, OnnxTensor>(2 + layers * 2)
            val created = ArrayList<OnnxTensor>(2 + layers * 2)

            try {
                val embedTensor =
                    OnnxTensor.createTensor(
                        env,
                        allocateDirectFloatBuffer(stepEmbed),
                        longArrayOf(1L, 1L, cfg.hiddenSize.toLong()),
                    )
                created += embedTensor
                feed["inputs_embeds"] = embedTensor

                val posTensor =
                    OnnxTensor.createTensor(
                        env,
                        allocateDirectLongBuffer(longArrayOf(position)),
                        longArrayOf(1L, 1L),
                    )
                created += posTensor
                feed["position_ids"] = posTensor

                for (i in 0 until layers) {
                    pastK[i].buffer.rewind()
                    val kTensor = OnnxTensor.createTensor(env, pastK[i].buffer, pastK[i].shape)
                    created += kTensor
                    feed["past_k_$i"] = kTensor

                    pastV[i].buffer.rewind()
                    val vTensor = OnnxTensor.createTensor(env, pastV[i].buffer, pastV[i].shape)
                    created += vTensor
                    feed["past_v_$i"] = vTensor
                }

                sessDec.run(feed).use { result ->
                    val hiddenTensor = result[0] as OnnxTensor
                    val hiddenBuf = hiddenTensor.floatBuffer
                    val nextHidden = FloatArray(cfg.hiddenSize)
                    for (h in 0 until cfg.hiddenSize) {
                        nextHidden[h] = hiddenBuf.get(h)
                    }
                    val nextK = Array(layers) { i -> copyTensorToKvState(result[1 + i] as OnnxTensor) }
                    val nextV = Array(layers) { i -> copyTensorToKvState(result[1 + layers + i] as OnnxTensor) }
                    return DecodeStepOutput(nextHidden, nextK, nextV)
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
        ): Pair<IntArray, Boolean> {
            val hSize = cfg.hiddenSize
            val localLayers = cfg.localNumHiddenLayers
            val codes = IntArray(cfg.numQuantizers)

            // First call: token_emb [1, 2, H] = [condHidden, text_emb[sgs]], position_ids = [[0, 1]], empty past_k/v
            val initTok = FloatArray(2 * hSize)
            System.arraycopy(condHidden, 0, initTok, 0, hSize)
            System.arraycopy(hds.textEmb, cfg.speechGenerationStartTokenId * hSize, initTok, hSize, hSize)

            val slot0 = FloatArray(hSize)
            val hidden1 = FloatArray(hSize)
            var localPastK: Array<KvState>
            var localPastV: Array<KvState>

            val initCreated = ArrayList<OnnxTensor>(2 + localLayers * 2)
            try {
                val feed = LinkedHashMap<String, OnnxTensor>(2 + localLayers * 2)
                val tokTensor =
                    OnnxTensor.createTensor(env, allocateDirectFloatBuffer(initTok), longArrayOf(1L, 2L, hSize.toLong()))
                initCreated += tokTensor
                feed["token_emb"] = tokTensor

                val posTensor =
                    OnnxTensor.createTensor(env, allocateDirectLongBuffer(longArrayOf(0L, 1L)), longArrayOf(1L, 2L))
                initCreated += posTensor
                feed["position_ids"] = posTensor

                val emptyShape = longArrayOf(1L, cfg.localNumAttentionHeads.toLong(), 0L, cfg.localHeadDim.toLong())
                val emptyBuf = ByteBuffer.allocateDirect(0).order(ByteOrder.nativeOrder()).asFloatBuffer()
                for (i in 0 until localLayers) {
                    val ek = OnnxTensor.createTensor(env, emptyBuf, emptyShape)
                    initCreated += ek
                    feed["past_k_$i"] = ek
                    val ev = OnnxTensor.createTensor(env, emptyBuf, emptyShape)
                    initCreated += ev
                    feed["past_v_$i"] = ev
                }

                sessAc.run(feed).use { result ->
                    val hTensor = result[0] as OnnxTensor
                    val hBuf = hTensor.floatBuffer
                    for (h in 0 until hSize) {
                        slot0[h] = hBuf.get(h)
                        hidden1[h] = hBuf.get(hSize + h)
                    }
                    localPastK = Array(localLayers) { i -> copyTensorToKvState(result[1 + i] as OnnxTensor) }
                    localPastV = Array(localLayers) { i -> copyTensorToKvState(result[1 + localLayers + i] as OnnxTensor) }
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
                val penalized = history.activeTokens(ch)
                val code =
                    VieNeuSampler.sample(
                        logits = audioLogits,
                        temperature = DEFAULT_TEMPERATURE,
                        topK = DEFAULT_TOP_K,
                        topP = DEFAULT_TOP_P,
                        repetitionPenalty = DEFAULT_REP_PENALTY,
                        penalizedTokens = penalized,
                    )
                history.add(ch, code)
                return code
            }

            codes[0] = sampleCodebook(0, hidden1)

            val stepVec = FloatArray(hSize)
            val stepTokArr = FloatArray(hSize)
            for (ch in 1 until cfg.numQuantizers) {
                val prevEmbTable = hds.audioEmb[ch - 1]
                System.arraycopy(prevEmbTable, codes[ch - 1] * hSize, stepTokArr, 0, hSize)

                val stepCreated = ArrayList<OnnxTensor>(2 + localLayers * 2)
                try {
                    val feed = LinkedHashMap<String, OnnxTensor>(2 + localLayers * 2)
                    val tokTensor =
                        OnnxTensor.createTensor(
                            env,
                            allocateDirectFloatBuffer(stepTokArr),
                            longArrayOf(1L, 1L, hSize.toLong()),
                        )
                    stepCreated += tokTensor
                    feed["token_emb"] = tokTensor

                    val posTensor =
                        OnnxTensor.createTensor(
                            env,
                            allocateDirectLongBuffer(longArrayOf((ch + 1).toLong())),
                            longArrayOf(1L, 1L),
                        )
                    stepCreated += posTensor
                    feed["position_ids"] = posTensor

                    for (i in 0 until localLayers) {
                        localPastK[i].buffer.rewind()
                        val kTensor = OnnxTensor.createTensor(env, localPastK[i].buffer, localPastK[i].shape)
                        stepCreated += kTensor
                        feed["past_k_$i"] = kTensor

                        localPastV[i].buffer.rewind()
                        val vTensor = OnnxTensor.createTensor(env, localPastV[i].buffer, localPastV[i].shape)
                        stepCreated += vTensor
                        feed["past_v_$i"] = vTensor
                    }

                    sessAc.run(feed).use { result ->
                        val hTensor = result[0] as OnnxTensor
                        val hBuf = hTensor.floatBuffer
                        for (h in 0 until hSize) {
                            stepVec[h] = hBuf.get(h)
                        }
                        localPastK = Array(localLayers) { i -> copyTensorToKvState(result[1 + i] as OnnxTensor) }
                        localPastV =
                            Array(localLayers) { i -> copyTensorToKvState(result[1 + localLayers + i] as OnnxTensor) }
                    }
                } finally {
                    for (t in stepCreated) {
                        try {
                            t.close()
                        } catch (_: Exception) {
                        }
                    }
                }

                codes[ch] = sampleCodebook(ch, stepVec)
            }

            VieNeuSampler.matVecTranspose(slot0, hds.textEmb, hds.textVocab, hSize, textLogits)
            val eos = VieNeuSampler.argmax(textLogits) == cfg.speechGenerationEndTokenId
            return codes to eos
        }

        private fun copyTensorToKvState(tensor: OnnxTensor): KvState {
            // Read shape dynamically from tensor.info.shape (handles GQA head counts automatically)
            val shape = tensor.info.shape.copyOf()
            val src = tensor.floatBuffer.duplicate()
            src.rewind()
            val elemCount = src.remaining()
            val dst =
                ByteBuffer
                    .allocateDirect(elemCount * Float.SIZE_BYTES)
                    .order(ByteOrder.nativeOrder())
                    .asFloatBuffer()
            dst.put(src)
            dst.rewind()
            return KvState(shape = shape, buffer = dst)
        }

        private fun allocateDirectFloatBuffer(data: FloatArray): FloatBuffer =
            ByteBuffer
                .allocateDirect(data.size * Float.SIZE_BYTES)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer()
                .apply {
                    put(data)
                    rewind()
                }

        private fun allocateDirectLongBuffer(data: LongArray): LongBuffer =
            ByteBuffer
                .allocateDirect(data.size * Long.SIZE_BYTES)
                .order(ByteOrder.nativeOrder())
                .asLongBuffer()
                .apply {
                    put(data)
                    rewind()
                }

        companion object {
            private const val STREAM_LEADIN_FRAMES = 4
            private const val DEFAULT_TEMPERATURE = 0.8f
            private const val DEFAULT_TOP_K = 25
            private const val DEFAULT_TOP_P = 0.95f
            private const val DEFAULT_REP_PENALTY = 1.2f

            private val json = Json { ignoreUnknownKeys = true }
        }
    }
