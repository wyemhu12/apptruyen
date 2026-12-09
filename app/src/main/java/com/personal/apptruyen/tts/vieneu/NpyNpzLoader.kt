package com.personal.apptruyen.tts.vieneu

import java.io.BufferedInputStream
import java.io.EOFException
import java.io.File
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipInputStream

/**
 * Loaded tied embeddings and speaker-projection weights from `vieneu_v3_heads.npz`.
 */
class VieNeuHeads(
    val textEmb: FloatArray,
    val textVocab: Int,
    val hiddenSize: Int,
    val audioEmb: Array<FloatArray>,
    val numQuantizers: Int,
    val audioVocab: Int,
    val xvecW: FloatArray?,
    val xvecB: FloatArray?,
    val xvecLnW: FloatArray?,
    val xvecLnB: FloatArray?,
    val xvecLnEps: Float,
    val speakerDim: Int,
)

data class NpyFloatArray(
    val shape: IntArray,
    val data: FloatArray,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is NpyFloatArray) return false
        return shape.contentEquals(other.shape) && data.contentEquals(other.data)
    }

    override fun hashCode(): Int = 31 * shape.contentHashCode() + data.contentHashCode()
}

/**
 * Memory-bounded streaming `.npy` / `.npz` loader supporting NumPy v1.0/v2.0
 * little-endian `<f2` (float16), `<f4` (float32), and `<f8` (float64) arrays.
 * Streams payloads in 32 KB chunks directly into target `FloatArray` buffers (NEVER `readBytes()`).
 */
object NpyNpzLoader {
    private const val STREAM_BUFFER_BYTES = 32_768
    private const val MAX_HEADER_BYTES = 65_536
    private const val MAX_TOTAL_ELEMENTS = 50_000_000L

    private val MAGIC = byteArrayOf(0x93.toByte(), 'N'.code.toByte(), 'U'.code.toByte(), 'M'.code.toByte(), 'P'.code.toByte(), 'Y'.code.toByte())
    private val RE_DESCR = Regex("'descr'\\s*:\\s*'([^']+)'")
    private val RE_FORTRAN = Regex("'fortran_order'\\s*:\\s*(True|False)")
    private val RE_SHAPE = Regex("'shape'\\s*:\\s*\\(([^)]*)\\)")

    private data class NpyHeader(
        val descr: String,
        val shape: IntArray,
        val totalElements: Int,
    )

    fun loadHeadsFromNpz(file: File): VieNeuHeads {
        var textEmb: NpyFloatArray? = null
        var audioEmb: Array<FloatArray>? = null
        var audioShape: IntArray? = null
        var xvecW: NpyFloatArray? = null
        var xvecB: NpyFloatArray? = null
        var xvecLnW: NpyFloatArray? = null
        var xvecLnB: NpyFloatArray? = null
        var xvecLnEps: Float = 1e-5f

        val scratch = ByteArray(STREAM_BUFFER_BYTES)
        ZipInputStream(BufferedInputStream(file.inputStream(), STREAM_BUFFER_BYTES)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                when (entry.name) {
                    "text_emb.npy" -> textEmb = readNpyFloat32(zis, scratch)
                    "audio_emb.npy" -> {
                        val (shape, slices) = readNpy3dSlicesFloat32(zis, scratch)
                        audioShape = shape
                        audioEmb = slices
                    }
                    "xvec_w.npy" -> xvecW = readNpyFloat32(zis, scratch)
                    "xvec_b.npy" -> xvecB = readNpyFloat32(zis, scratch)
                    "xvec_ln_w.npy" -> xvecLnW = readNpyFloat32(zis, scratch)
                    "xvec_ln_b.npy" -> xvecLnB = readNpyFloat32(zis, scratch)
                    "xvec_ln_eps.npy" -> {
                        val arr = readNpyFloat32(zis, scratch)
                        if (arr.data.isNotEmpty()) {
                            xvecLnEps = arr.data[0]
                        }
                    }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }

        val resolvedText = textEmb ?: throw IllegalStateException("Missing text_emb.npy in ${file.name}")
        val resolvedAudio = audioEmb ?: throw IllegalStateException("Missing audio_emb.npy in ${file.name}")
        val resolvedAudioShape = audioShape ?: throw IllegalStateException("Missing audio_emb.npy shape in ${file.name}")
        if (resolvedText.shape.size != 2) {
            throw IllegalStateException("Unexpected text_emb shape: ${resolvedText.shape.contentToString()}")
        }
        if (resolvedAudioShape.size != 3) {
            throw IllegalStateException("Unexpected audio_emb shape: ${resolvedAudioShape.contentToString()}")
        }

        val textVocab = resolvedText.shape[0]
        val hiddenSize = resolvedText.shape[1]
        val numQuantizers = resolvedAudioShape[0]
        val audioVocab = resolvedAudioShape[1]
        if (resolvedAudioShape[2] != hiddenSize) {
            throw IllegalStateException("Mismatched hiddenSize between text_emb ($hiddenSize) and audio_emb (${resolvedAudioShape[2]})")
        }

        val speakerDim =
            if (xvecW != null && xvecW.shape.size == 2) {
                xvecW.shape[1]
            } else {
                0
            }

        return VieNeuHeads(
            textEmb = resolvedText.data,
            textVocab = textVocab,
            hiddenSize = hiddenSize,
            audioEmb = resolvedAudio,
            numQuantizers = numQuantizers,
            audioVocab = audioVocab,
            xvecW = xvecW?.data,
            xvecB = xvecB?.data,
            xvecLnW = xvecLnW?.data,
            xvecLnB = xvecLnB?.data,
            xvecLnEps = xvecLnEps,
            speakerDim = speakerDim,
        )
    }

    fun readNpyFloat32(
        input: InputStream,
        scratch: ByteArray = ByteArray(STREAM_BUFFER_BYTES),
    ): NpyFloatArray {
        val header = readHeader(input)
        val out = FloatArray(header.totalElements)
        streamElementsInto(input, header.descr, out, 0, header.totalElements, scratch)
        return NpyFloatArray(header.shape, out)
    }

    private fun readNpy3dSlicesFloat32(
        input: InputStream,
        scratch: ByteArray,
    ): Pair<IntArray, Array<FloatArray>> {
        val header = readHeader(input)
        if (header.shape.size != 3) {
            throw IllegalStateException("Expected 3D .npy array for audio_emb, got ${header.shape.contentToString()}")
        }
        val d0 = header.shape[0]
        val sliceSizeLong = header.shape[1].toLong() * header.shape[2].toLong()
        if (sliceSizeLong > Int.MAX_VALUE) {
            throw IllegalStateException("Oversized audio_emb slice: $sliceSizeLong")
        }
        val sliceSize = sliceSizeLong.toInt()
        val slices =
            Array(d0) {
                val slice = FloatArray(sliceSize)
                streamElementsInto(input, header.descr, slice, 0, sliceSize, scratch)
                slice
            }
        return header.shape to slices
    }

    private fun readHeader(input: InputStream): NpyHeader {
        val prefix = ByteArray(8)
        readFully(input, prefix, 0, 8)
        for (i in MAGIC.indices) {
            if (prefix[i] != MAGIC[i]) {
                throw IllegalStateException("Invalid .npy magic header")
            }
        }
        val major = prefix[6].toInt() and 0xFF
        val minor = prefix[7].toInt() and 0xFF
        val headerLen =
            when (major) {
                1 -> {
                    val lenBytes = ByteArray(2)
                    readFully(input, lenBytes, 0, 2)
                    (lenBytes[0].toInt() and 0xFF) or ((lenBytes[1].toInt() and 0xFF) shl 8)
                }
                2, 3 -> {
                    val lenBytes = ByteArray(4)
                    readFully(input, lenBytes, 0, 4)
                    ByteBuffer.wrap(lenBytes).order(ByteOrder.LITTLE_ENDIAN).int
                }
                else -> throw IllegalStateException("Unsupported .npy version $major.$minor")
            }
        if (headerLen <= 0 || headerLen > MAX_HEADER_BYTES) {
            throw IllegalStateException("Invalid .npy header length: $headerLen")
        }

        val headerBytes = ByteArray(headerLen)
        readFully(input, headerBytes, 0, headerLen)
        val headerText = String(headerBytes, Charsets.ISO_8859_1)

        val descr =
            RE_DESCR.find(headerText)?.groupValues?.get(1)
                ?: throw IllegalStateException("Missing 'descr' in .npy header")
        if (descr != "<f2" && descr != "<f4" && descr != "<f8") {
            throw IllegalStateException("Unsupported .npy dtype '$descr'")
        }

        val fortran =
            RE_FORTRAN.find(headerText)?.groupValues?.get(1)
                ?: throw IllegalStateException("Missing 'fortran_order' in .npy header")
        if (fortran != "False") {
            throw IllegalStateException("Fortran-order .npy arrays are not supported")
        }

        val shapeRaw =
            RE_SHAPE
                .find(headerText)
                ?.groupValues
                ?.get(1)
                ?.trim()
                ?: throw IllegalStateException("Missing 'shape' in .npy header")

        val shape =
            if (shapeRaw.isEmpty()) {
                IntArray(0)
            } else {
                shapeRaw
                    .split(',')
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .map { dimStr ->
                        val dim =
                            dimStr.toIntOrNull()
                                ?: throw IllegalStateException("Invalid .npy shape dimension '$dimStr'")
                        if (dim < 0) throw IllegalStateException("Negative .npy shape dimension: $dim")
                        dim
                    }.toIntArray()
            }

        var total = 1L
        for (d in shape) {
            total *= d.toLong()
            if (total > MAX_TOTAL_ELEMENTS) {
                throw IllegalStateException("Oversized .npy array exceeds limit ($MAX_TOTAL_ELEMENTS elements)")
            }
        }
        return NpyHeader(descr = descr, shape = shape, totalElements = total.toInt())
    }

    private fun streamElementsInto(
        input: InputStream,
        descr: String,
        target: FloatArray,
        targetOffset: Int,
        elementCount: Int,
        scratch: ByteArray,
    ) {
        if (elementCount == 0) return
        val bytesPerElem =
            when (descr) {
                "<f2" -> 2
                "<f4" -> 4
                "<f8" -> 8
                else -> throw IllegalStateException("Unsupported dtype '$descr'")
            }
        val maxElemsPerChunk = (scratch.size / bytesPerElem).coerceAtLeast(1)
        var written = 0
        while (written < elementCount) {
            val batchElems = minOf(maxElemsPerChunk, elementCount - written)
            val batchBytes = batchElems * bytesPerElem
            readFully(input, scratch, 0, batchBytes)

            val outIdxBase = targetOffset + written
            when (bytesPerElem) {
                2 -> {
                    var b = 0
                    for (i in 0 until batchElems) {
                        val bits = (scratch[b].toInt() and 0xFF) or ((scratch[b + 1].toInt() and 0xFF) shl 8)
                        target[outIdxBase + i] = halfToFloat(bits)
                        b += 2
                    }
                }
                4 -> {
                    var b = 0
                    for (i in 0 until batchElems) {
                        val bits =
                            (scratch[b].toInt() and 0xFF) or
                                ((scratch[b + 1].toInt() and 0xFF) shl 8) or
                                ((scratch[b + 2].toInt() and 0xFF) shl 16) or
                                ((scratch[b + 3].toInt() and 0xFF) shl 24)
                        target[outIdxBase + i] = Float.fromBits(bits)
                        b += 4
                    }
                }
                8 -> {
                    var b = 0
                    for (i in 0 until batchElems) {
                        val bits =
                            (scratch[b].toLong() and 0xFFL) or
                                ((scratch[b + 1].toLong() and 0xFFL) shl 8) or
                                ((scratch[b + 2].toLong() and 0xFFL) shl 16) or
                                ((scratch[b + 3].toLong() and 0xFFL) shl 24) or
                                ((scratch[b + 4].toLong() and 0xFFL) shl 32) or
                                ((scratch[b + 5].toLong() and 0xFFL) shl 40) or
                                ((scratch[b + 6].toLong() and 0xFFL) shl 48) or
                                ((scratch[b + 7].toLong() and 0xFFL) shl 56)
                        target[outIdxBase + i] = Double.fromBits(bits).toFloat()
                        b += 8
                    }
                }
            }
            written += batchElems
        }
    }

    private fun readFully(
        input: InputStream,
        buffer: ByteArray,
        offset: Int,
        length: Int,
    ) {
        var totalRead = 0
        while (totalRead < length) {
            val read = input.read(buffer, offset + totalRead, length - totalRead)
            if (read < 0) {
                throw IllegalStateException(
                    "Truncated .npy stream: expected $length bytes, got $totalRead",
                    EOFException(),
                )
            }
            totalRead += read
        }
    }

    /**
     * Exact IEEE-754 binary16 (float16) to binary32 (float32) conversion,
     * handling zero, -0.0, subnormals, normals, Inf, and NaN on both Android & JVM.
     */
    internal fun halfToFloat(halfBits: Int): Float {
        val sign = (halfBits ushr 15) and 0x1
        val exp = (halfBits ushr 10) and 0x1F
        val mant = halfBits and 0x3FF

        val fBits =
            when (exp) {
                0 -> {
                    if (mant == 0) {
                        sign shl 31
                    } else {
                        var m = mant
                        var e = -14
                        while ((m and 0x400) == 0) {
                            m = m shl 1
                            e -= 1
                        }
                        m = m and 0x3FF
                        (sign shl 31) or ((e + 127) shl 23) or (m shl 13)
                    }
                }
                31 -> {
                    val nanPayload = if (mant != 0) (mant shl 13) or 0x0040_0000 else 0
                    (sign shl 31) or (0xFF shl 23) or nanPayload
                }
                else -> {
                    (sign shl 31) or ((exp - 15 + 127) shl 23) or (mant shl 13)
                }
            }
        return Float.fromBits(fBits)
    }
}
