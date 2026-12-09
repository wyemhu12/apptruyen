package com.personal.apptruyen.tts.vieneu

import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.Pointer
import timber.log.Timber

/**
 * JNA C ABI binding for `libsea_g2p_rs.so` (`pnnbao97/sea-g2p` v0.11.0, `SEA_G2P_ABI_VERSION = 1`).
 *
 * Ownership rules (from `include/sea_g2p.h`):
 * - [sea_g2p_last_error] returns a **borrowed** `const char*` — NEVER pass it to [sea_g2p_string_free].
 * - [sea_g2p_phonemize], [sea_g2p_normalize], and [sea_g2p_punc_norm] return **owned** `char*` pointers
 *   that MUST be freed via [sea_g2p_string_free] in a `finally` block.
 * - [sea_g2p_open] returns an opaque handle that is NOT thread-safe; serialize access under a lock/Mutex.
 */
interface SeaG2pLibrary : Library {
    fun sea_g2p_abi_version(): Int

    fun sea_g2p_last_error(): String?

    fun sea_g2p_open(dictPath: String): Pointer?

    fun sea_g2p_close(handle: Pointer)

    fun sea_g2p_string_free(text: Pointer)

    fun sea_g2p_phonemize(
        handle: Pointer,
        text: String,
        puncNorm: Int,
    ): Pointer?

    fun sea_g2p_normalize(
        handle: Pointer,
        text: String,
        puncNorm: Int,
    ): Pointer?

    fun sea_g2p_punc_norm(text: String): Pointer?

    companion object {
        const val LIBRARY_NAME = "sea_g2p_rs"
        const val EXPECTED_ABI_VERSION = 1

        fun tryLoad(): SeaG2pLibrary? =
            try {
                Native.load(
                    LIBRARY_NAME,
                    SeaG2pLibrary::class.java,
                    mapOf(Library.OPTION_STRING_ENCODING to "UTF-8"),
                )
            } catch (e: UnsatisfiedLinkError) {
                Timber.i(e, "Native library lib%s.so not packaged in APK", LIBRARY_NAME)
                null
            } catch (e: Throwable) {
                Timber.w(e, "Failed loading native library lib%s.so", LIBRARY_NAME)
                null
            }
    }
}
