package com.personal.apptruyen.tts.vieneu

import com.sun.jna.Pointer
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class SeaG2pPhonemizerTest {
    @TempDir
    lateinit var tempDir: File

    @Test
    fun `missing native library degrades safely on UnsatisfiedLinkError without crashing`() =
        runTest {
            val phonemizer =
                SeaG2pPhonemizer(
                    libraryLoader = { throw UnsatisfiedLinkError("libsea_g2p_rs.so not found") },
                    pointerToUtf8 = { "" },
                )

            assertFalse(phonemizer.isNativeLibraryAvailable())
            assertFalse(phonemizer.ensureOpened("/nonexistent/sea_g2p.bin"))
        }

    @Test
    fun `rejects ABI version mismatch safely`() =
        runTest {
            val mockLib = mockk<SeaG2pLibrary>(relaxed = true)
            every { mockLib.sea_g2p_abi_version() } returns 99

            val phonemizer =
                SeaG2pPhonemizer(
                    libraryLoader = { mockLib },
                    pointerToUtf8 = { "" },
                )

            assertFalse(phonemizer.isNativeLibraryAvailable())
        }

    @Test
    fun `phonemize frees owned C pointer even when UTF-8 decoding throws and never frees borrowed last_error`() =
        runTest {
            val dictFile = File(tempDir, "sea_g2p.bin").apply { writeText("dict") }
            val mockLib = mockk<SeaG2pLibrary>(relaxed = true)
            val handlePtr = mockk<Pointer>()
            val okStrPtr = mockk<Pointer>()
            val throwStrPtr = mockk<Pointer>()

            every { mockLib.sea_g2p_abi_version() } returns SeaG2pLibrary.EXPECTED_ABI_VERSION
            every { mockLib.sea_g2p_open(dictFile.absolutePath) } returns handlePtr
            every { mockLib.sea_g2p_phonemize(handlePtr, "Xin chào", 1) } returns okStrPtr
            every { mockLib.sea_g2p_phonemize(handlePtr, "DecodeFail", 1) } returns throwStrPtr
            every { mockLib.sea_g2p_phonemize(handlePtr, "NullReturn", 1) } returns null
            every { mockLib.sea_g2p_last_error() } returns "borrowed error message"

            val phonemizer =
                SeaG2pPhonemizer(
                    libraryLoader = { mockLib },
                    pointerToUtf8 = { ptr ->
                        if (ptr === throwStrPtr) throw IllegalArgumentException("bad utf8")
                        "sˈɪn tɕˈaːw"
                    },
                )

            assertTrue(phonemizer.isNativeLibraryAvailable())
            assertTrue(phonemizer.ensureOpened(dictFile.absolutePath))

            // Normal call reads UTF-8 and frees owned pointer
            assertEquals("sˈɪn tɕˈaːw", phonemizer.phonemize("Xin chào"))
            verify(exactly = 1) { mockLib.sea_g2p_string_free(okStrPtr) }

            // Exception during decode MUST still free owned pointer in finally
            assertThrows(IllegalArgumentException::class.java) {
                kotlinx.coroutines.runBlocking { phonemizer.phonemize("DecodeFail") }
            }
            verify(exactly = 1) { mockLib.sea_g2p_string_free(throwStrPtr) }

            // Error path calls borrowed sea_g2p_last_error() and NEVER frees it
            assertThrows(IllegalStateException::class.java) {
                kotlinx.coroutines.runBlocking { phonemizer.phonemize("NullReturn") }
            }
            verify(exactly = 1) { mockLib.sea_g2p_last_error() }
            verify(exactly = 2) { mockLib.sea_g2p_string_free(any()) }

            phonemizer.close()
            verify(exactly = 1) { mockLib.sea_g2p_close(handlePtr) }
        }
}
