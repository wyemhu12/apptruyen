package com.personal.apptruyen.tts.vieneu

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.IntBuffer

@Serializable
private data class MossCodecMetaJson(
    @SerialName("streaming_decode") val streamingDecode: MossStreamingDecodeSpec,
)

@Serializable
private data class MossStreamingDecodeSpec(
    @SerialName("transformer_offsets") val transformerOffsets: List<MossTransformerOffsetSpec>,
    @SerialName("attention_caches") val attentionCaches: List<MossAttentionCacheSpec>,
)

@Serializable
private data class MossTransformerOffsetSpec(
    @SerialName("input_name") val inputName: String,
    @SerialName("output_name") val outputName: String,
    val shape: List<Long>,
)

@Serializable
private data class MossAttentionCacheSpec(
    @SerialName("offset_input_name") val offsetInputName: String,
    @SerialName("offset_output_name") val offsetOutputName: String,
    @SerialName("cached_keys_input_name") val cachedKeysInputName: String,
    @SerialName("cached_keys_output_name") val cachedKeysOutputName: String,
    @SerialName("cached_values_input_name") val cachedValuesInputName: String,
    @SerialName("cached_values_output_name") val cachedValuesOutputName: String,
    @SerialName("cached_positions_input_name") val cachedPositionsInputName: String,
    @SerialName("cached_positions_output_name") val cachedPositionsOutputName: String,
    @SerialName("offset_shape") val offsetShape: List<Long>,
    @SerialName("cache_shape") val cacheShape: List<Long>,
    @SerialName("positions_shape") val positionsShape: List<Long>,
)

/**
 * Reusable direct-ByteBuffer streaming decoder for `moss_audio_tokenizer_decode_step.onnx`.
 *
 * Pre-allocates all 54 native-order direct buffers outside the Dalvik/ART Java heap,
 * initializes `attn_cached_positions_i` to `-1`, reads ORT outputs exclusively via
 * `getFloatBuffer()` / `getIntBuffer()` (never `tensor.value`), and closes every
 * input [OnnxTensor] and [OrtSession.Result] in `finally`.
 */
class MossStreamingCodec(
    private val env: OrtEnvironment,
    private val session: OrtSession,
    metaFile: File,
) {
    private val spec: MossStreamingDecodeSpec =
        json.decodeFromString<MossCodecMetaJson>(metaFile.readText(Charsets.UTF_8)).streamingDecode

    private class IntStateSlot(
        val inputName: String,
        val outputName: String,
        val shape: LongArray,
        val initValue: Int,
    ) {
        val count: Int = shape.fold(1L) { acc, d -> acc * d }.toInt()
        val buffer: IntBuffer =
            ByteBuffer
                .allocateDirect(count * Int.SIZE_BYTES)
                .order(ByteOrder.nativeOrder())
                .asIntBuffer()

        fun reset() {
            buffer.clear()
            for (i in 0 until count) {
                buffer.put(i, initValue)
            }
            buffer.position(0)
            buffer.limit(count)
        }

        fun copyFrom(src: IntBuffer) {
            val dup = src.duplicate()
            dup.rewind()
            buffer.clear()
            buffer.put(dup)
            buffer.rewind()
        }
    }

    private class FloatStateSlot(
        val inputName: String,
        val outputName: String,
        val shape: LongArray,
    ) {
        val count: Int = shape.fold(1L) { acc, d -> acc * d }.toInt()
        val buffer: FloatBuffer =
            ByteBuffer
                .allocateDirect(count * Float.SIZE_BYTES)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer()

        fun reset() {
            buffer.clear()
            for (i in 0 until count) {
                buffer.put(i, 0f)
            }
            buffer.position(0)
            buffer.limit(count)
        }

        fun copyFrom(src: FloatBuffer) {
            val dup = src.duplicate()
            dup.rewind()
            buffer.clear()
            buffer.put(dup)
            buffer.rewind()
        }
    }

    private val intSlots: List<IntStateSlot>
    private val floatSlots: List<FloatStateSlot>

    private var codesBuf: IntBuffer =
        ByteBuffer
            .allocateDirect(INITIAL_CODES_CAPACITY * Int.SIZE_BYTES)
            .order(ByteOrder.nativeOrder())
            .asIntBuffer()

    private val lengthsBuf: IntBuffer =
        ByteBuffer
            .allocateDirect(Int.SIZE_BYTES)
            .order(ByteOrder.nativeOrder())
            .asIntBuffer()

    init {
        val ints = ArrayList<IntStateSlot>(spec.transformerOffsets.size + spec.attentionCaches.size * 2)
        val floats = ArrayList<FloatStateSlot>(spec.attentionCaches.size * 2)

        for (t in spec.transformerOffsets) {
            ints +=
                IntStateSlot(
                    inputName = t.inputName,
                    outputName = t.outputName,
                    shape = t.shape.toLongArray(),
                    initValue = 0,
                )
        }
        for (a in spec.attentionCaches) {
            ints +=
                IntStateSlot(
                    inputName = a.offsetInputName,
                    outputName = a.offsetOutputName,
                    shape = a.offsetShape.toLongArray(),
                    initValue = 0,
                )
            floats +=
                FloatStateSlot(
                    inputName = a.cachedKeysInputName,
                    outputName = a.cachedKeysOutputName,
                    shape = a.cacheShape.toLongArray(),
                )
            floats +=
                FloatStateSlot(
                    inputName = a.cachedValuesInputName,
                    outputName = a.cachedValuesOutputName,
                    shape = a.cacheShape.toLongArray(),
                )
            ints +=
                IntStateSlot(
                    inputName = a.cachedPositionsInputName,
                    outputName = a.cachedPositionsOutputName,
                    shape = a.positionsShape.toLongArray(),
                    initValue = -1,
                )
        }

        intSlots = ints
        floatSlots = floats
        resetState()
    }

    fun resetState() {
        for (slot in intSlots) slot.reset()
        for (slot in floatSlots) slot.reset()
    }

    /**
     * Decodes a batch of `[K, n_vq]` frame codes into mono 48 kHz PCM float32 in `[-1f, 1f]`,
     * threading all 52 streaming state tensors in place.
     */
    fun decodeFrames(
        frames: List<IntArray>,
        numQuantizers: Int = 16,
    ): FloatArray {
        val k = frames.size
        if (k == 0) return FloatArray(0)

        val totalCodes = k * numQuantizers
        ensureCodesCapacity(totalCodes)
        codesBuf.clear()
        for (f in frames) {
            for (q in 0 until numQuantizers) {
                codesBuf.put(f[q])
            }
        }
        codesBuf.flip()

        lengthsBuf.clear()
        lengthsBuf.put(k)
        lengthsBuf.flip()

        val inputs = LinkedHashMap<String, OnnxTensor>(intSlots.size + floatSlots.size + 2)
        val created = ArrayList<OnnxTensor>(intSlots.size + floatSlots.size + 2)

        try {
            val codesTensor = OnnxTensor.createTensor(env, codesBuf, longArrayOf(1L, k.toLong(), numQuantizers.toLong()))
            created += codesTensor
            inputs["audio_codes"] = codesTensor

            val lenTensor = OnnxTensor.createTensor(env, lengthsBuf, longArrayOf(1L))
            created += lenTensor
            inputs["audio_code_lengths"] = lenTensor

            for (slot in intSlots) {
                slot.buffer.rewind()
                val tensor = OnnxTensor.createTensor(env, slot.buffer, slot.shape)
                created += tensor
                inputs[slot.inputName] = tensor
            }
            for (slot in floatSlots) {
                slot.buffer.rewind()
                val tensor = OnnxTensor.createTensor(env, slot.buffer, slot.shape)
                created += tensor
                inputs[slot.inputName] = tensor
            }

            session.run(inputs).use { result ->
                for (slot in intSlots) {
                    val outTensor = result.get(slot.outputName).orElse(null) as? OnnxTensor
                    if (outTensor != null) {
                        slot.copyFrom(outTensor.intBuffer)
                    }
                }
                for (slot in floatSlots) {
                    val outTensor = result.get(slot.outputName).orElse(null) as? OnnxTensor
                    if (outTensor != null) {
                        slot.copyFrom(outTensor.floatBuffer)
                    }
                }

                val audioTensor =
                    result.get("audio").orElse(null) as? OnnxTensor
                        ?: return FloatArray(0)
                val audioLenTensor =
                    result.get("audio_lengths").orElse(null) as? OnnxTensor
                        ?: return FloatArray(0)

                val audioShape = audioTensor.info.shape
                val audioBuf = audioTensor.floatBuffer
                val lenBuf = audioLenTensor.intBuffer
                val validLen = lenBuf.get(0).coerceAtLeast(0)
                if (validLen == 0 || audioShape.size < 3) return FloatArray(0)

                val channels = audioShape[1].toInt()
                // Stereo layout is [1, 2, N] where N = audioShape[2] >= validLen (onnx_runtime_lite.py:493)
                val strideN = audioShape[2].toInt()
                val count = minOf(validLen, strideN)
                val mono = FloatArray(count)
                if (channels >= 2) {
                    for (i in 0 until count) {
                        val mixed = 0.5f * (audioBuf.get(i) + audioBuf.get(strideN + i))
                        mono[i] = mixed.coerceIn(-1f, 1f)
                    }
                } else {
                    for (i in 0 until count) {
                        mono[i] = audioBuf.get(i).coerceIn(-1f, 1f)
                    }
                }
                return mono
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

    private fun ensureCodesCapacity(requiredElements: Int) {
        if (codesBuf.capacity() >= requiredElements) return
        val maxElements = (Int.MAX_VALUE / Int.SIZE_BYTES).toLong()
        require(requiredElements.toLong() <= maxElements) {
            "Requested codesBuf capacity $requiredElements exceeds direct ByteBuffer limit"
        }
        val doubled = codesBuf.capacity().toLong() * 2L
        val targetElements = maxOf(requiredElements.toLong(), doubled).coerceAtMost(maxElements).toInt()
        codesBuf =
            ByteBuffer
                .allocateDirect(targetElements * Int.SIZE_BYTES)
                .order(ByteOrder.nativeOrder())
                .asIntBuffer()
    }

    companion object {
        private const val INITIAL_CODES_CAPACITY = 16 * 16
        private val json = Json { ignoreUnknownKeys = true }
    }
}
