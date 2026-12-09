package com.personal.apptruyen.tts.vieneu

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class NpyNpzLoaderTest {
    @TempDir
    lateinit var tempDir: File

    @Test
    fun `halfToFloat accurately converts float16 zero, negative, normal, and subnormal values`() {
        assertEquals(0.0f, NpyNpzLoader.halfToFloat(0x0000))
        assertEquals(-0.0f, NpyNpzLoader.halfToFloat(0x8000))
        assertEquals(1.0f, NpyNpzLoader.halfToFloat(0x3C00), 1e-6f)
        assertEquals(-2.5f, NpyNpzLoader.halfToFloat(0xC100), 1e-6f)
        // Smallest positive subnormal in binary16: 2^-24 ≈ 5.9604645e-8
        assertEquals(5.9604645e-8f, NpyNpzLoader.halfToFloat(0x0001), 1e-12f)
    }

    @Test
    fun `loadHeadsFromNpz streams v1 and v2 f2, f4, and f8 entries without readBytes`() {
        val npzFile = File(tempDir, "heads.npz")
        val textData = floatArrayOf(1.0f, -2.5f, 0.5f, 4.0f) // shape (2, 2) stored as <f2 v1.0
        val audioData =
            floatArrayOf(
                0.25f,
                -0.5f,
                1.5f,
                2.0f, // q=0, (2, 2)
                3.0f,
                -1.0f,
                0.0f,
                0.75f, // q=1, (2, 2)
            ) // shape (2, 2, 2) stored as <f4 v2.0
        val xvecW = floatArrayOf(1f, 0f, 0f, 1f) // (2, 2)
        val xvecB = floatArrayOf(0.1f, 0.2f)
        val xvecLnW = floatArrayOf(1f, 1f)
        val xvecLnB = floatArrayOf(0f, 0f)

        ZipOutputStream(npzFile.outputStream()).use { zos ->
            putEntry(zos, "text_emb.npy", buildNpyF16(intArrayOf(2, 2), textData, version = 1))
            putEntry(zos, "audio_emb.npy", buildNpyF32(intArrayOf(2, 2, 2), audioData, version = 2))
            putEntry(zos, "xvec_w.npy", buildNpyF32(intArrayOf(2, 2), xvecW, version = 1))
            putEntry(zos, "xvec_b.npy", buildNpyF32(intArrayOf(2), xvecB, version = 1))
            putEntry(zos, "xvec_ln_w.npy", buildNpyF32(intArrayOf(2), xvecLnW, version = 1))
            putEntry(zos, "xvec_ln_b.npy", buildNpyF32(intArrayOf(2), xvecLnB, version = 1))
            putEntry(zos, "xvec_ln_eps.npy", buildNpyF64Scalar(1e-5))
        }

        val heads = NpyNpzLoader.loadHeadsFromNpz(npzFile)
        assertEquals(2, heads.textVocab)
        assertEquals(2, heads.hiddenSize)
        assertEquals(2, heads.numQuantizers)
        assertEquals(2, heads.audioVocab)
        assertEquals(2, heads.speakerDim)
        assertArrayEquals(textData, heads.textEmb, 1e-4f)
        assertArrayEquals(floatArrayOf(0.25f, -0.5f, 1.5f, 2.0f), heads.audioEmb[0], 1e-6f)
        assertArrayEquals(floatArrayOf(3.0f, -1.0f, 0.0f, 0.75f), heads.audioEmb[1], 1e-6f)
        assertEquals(1e-5f, heads.xvecLnEps, 1e-9f)
    }

    @Test
    fun `readNpyFloat32 rejects bad magic, Fortran order, truncated bytes, and oversized shape`() {
        assertThrows(IllegalStateException::class.java) {
            NpyNpzLoader.readNpyFloat32(ByteArrayInputStream("NOTNUMPY12345678".toByteArray()))
        }

        val fortranNpy = buildRawNpyHeader("{'descr': '<f4', 'fortran_order': True, 'shape': (2,), }", ByteArray(8))
        assertThrows(IllegalStateException::class.java) {
            NpyNpzLoader.readNpyFloat32(ByteArrayInputStream(fortranNpy))
        }

        val truncated = buildRawNpyHeader("{'descr': '<f4', 'fortran_order': False, 'shape': (4,), }", ByteArray(4))
        assertThrows(IllegalStateException::class.java) {
            NpyNpzLoader.readNpyFloat32(ByteArrayInputStream(truncated))
        }

        val oversized =
            buildRawNpyHeader("{'descr': '<f4', 'fortran_order': False, 'shape': (100000, 10000), }", ByteArray(0))
        assertThrows(IllegalStateException::class.java) {
            NpyNpzLoader.readNpyFloat32(ByteArrayInputStream(oversized))
        }
    }

    private fun putEntry(
        zos: ZipOutputStream,
        name: String,
        bytes: ByteArray,
    ) {
        zos.putNextEntry(ZipEntry(name))
        zos.write(bytes)
        zos.closeEntry()
    }

    private fun buildRawNpyHeader(
        dict: String,
        payload: ByteArray,
        version: Int = 1,
    ): ByteArray {
        val baos = ByteArrayOutputStream()
        baos.write(byteArrayOf(0x93.toByte(), 'N'.code.toByte(), 'U'.code.toByte(), 'M'.code.toByte(), 'P'.code.toByte(), 'Y'.code.toByte()))
        baos.write(version)
        baos.write(0)
        val headerBytes = (dict + "\n").toByteArray(Charsets.ISO_8859_1)
        if (version == 1) {
            baos.write(headerBytes.size and 0xFF)
            baos.write((headerBytes.size ushr 8) and 0xFF)
        } else {
            val bb = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(headerBytes.size)
            baos.write(bb.array())
        }
        baos.write(headerBytes)
        baos.write(payload)
        return baos.toByteArray()
    }

    private fun shapeTuple(shape: IntArray): String =
        when (shape.size) {
            0 -> "()"
            1 -> "(${shape[0]},)"
            else -> "(${shape.joinToString(", ")})"
        }

    private fun buildNpyF32(
        shape: IntArray,
        values: FloatArray,
        version: Int,
    ): ByteArray {
        val bb = ByteBuffer.allocate(values.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        for (v in values) bb.putFloat(v)
        return buildRawNpyHeader(
            "{'descr': '<f4', 'fortran_order': False, 'shape': ${shapeTuple(shape)}, }",
            bb.array(),
            version,
        )
    }

    private fun buildNpyF16(
        shape: IntArray,
        values: FloatArray,
        version: Int,
    ): ByteArray {
        val bb = ByteBuffer.allocate(values.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (v in values) bb.putShort(floatToHalfBits(v).toShort())
        return buildRawNpyHeader(
            "{'descr': '<f2', 'fortran_order': False, 'shape': ${shapeTuple(shape)}, }",
            bb.array(),
            version,
        )
    }

    private fun buildNpyF64Scalar(value: Double): ByteArray {
        val bb = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putDouble(value)
        return buildRawNpyHeader("{'descr': '<f8', 'fortran_order': False, 'shape': (), }", bb.array(), version = 1)
    }

    private fun floatToHalfBits(value: Float): Int {
        val bits = value.toBits()
        val sign = (bits ushr 16) and 0x8000
        val exp = ((bits ushr 23) and 0xFF) - 127 + 15
        val mant = (bits ushr 13) and 0x3FF
        return when {
            value == 0.0f -> sign
            exp <= 0 -> sign
            exp >= 31 -> sign or 0x7C00
            else -> sign or (exp shl 10) or mant
        }
    }
}
