package com.personal.apptruyen.tts.vieneu

import com.sun.jna.Pointer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.io.File
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Thread-safe Vietnamese G2P phonemizer backed by `libsea_g2p_rs.so` + `sea_g2p.bin`.
 */
interface ISeaG2pPhonemizer {
    fun isNativeLibraryAvailable(): Boolean

    fun currentSessionGeneration(): Long

    fun bumpSessionGeneration(): Long

    suspend fun ensureOpened(dictPath: String): Boolean

    suspend fun phonemize(
        text: String,
        puncNorm: Boolean = true,
    ): String

    suspend fun close()

    suspend fun closeIfGenerationMatches(expectedGeneration: Long)
}

@Singleton
class SeaG2pPhonemizer internal constructor(
    private val libraryLoader: () -> SeaG2pLibrary?,
    private val pointerToUtf8: (Pointer) -> String,
) : ISeaG2pPhonemizer {
    @Inject
    constructor() : this(
        libraryLoader = { SeaG2pLibrary.tryLoad() },
        pointerToUtf8 = { ptr -> ptr.getString(0L, "UTF-8") },
    )

    private val mutex = Mutex()
    private val sessionGeneration = AtomicLong(0L)

    @Volatile
    private var cachedLibraryLoaded = false

    @Volatile
    private var cachedLibrary: SeaG2pLibrary? = null

    private var nativeHandle: Pointer? = null
    private var openedDictPath: String? = null

    private fun resolveLibrary(): SeaG2pLibrary? {
        if (!cachedLibraryLoaded) {
            synchronized(this) {
                if (!cachedLibraryLoaded) {
                    val loaded =
                        try {
                            libraryLoader()
                        } catch (e: UnsatisfiedLinkError) {
                            Timber.i(e, "sea-g2p native library unavailable")
                            null
                        } catch (e: Throwable) {
                            Timber.w(e, "sea-g2p library loader failed")
                            null
                        }
                    if (loaded != null) {
                        val abi =
                            try {
                                loaded.sea_g2p_abi_version()
                            } catch (e: Throwable) {
                                Timber.w(e, "Failed querying sea_g2p_abi_version")
                                -1
                            }
                        if (abi == SeaG2pLibrary.EXPECTED_ABI_VERSION) {
                            cachedLibrary = loaded
                        } else {
                            Timber.w(
                                "sea-g2p ABI mismatch: expected=%d actual=%d",
                                SeaG2pLibrary.EXPECTED_ABI_VERSION,
                                abi,
                            )
                            cachedLibrary = null
                        }
                    }
                    cachedLibraryLoaded = true
                }
            }
        }
        return cachedLibrary
    }

    override fun isNativeLibraryAvailable(): Boolean = resolveLibrary() != null

    override fun currentSessionGeneration(): Long = sessionGeneration.get()

    override fun bumpSessionGeneration(): Long = sessionGeneration.incrementAndGet()

    override suspend fun ensureOpened(dictPath: String): Boolean =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val lib = resolveLibrary() ?: return@withLock false
                if (nativeHandle != null && openedDictPath == dictPath) {
                    return@withLock true
                }
                closeLocked(lib)
                if (!File(dictPath).isFile) {
                    Timber.w("sea-g2p dictionary file missing at %s", dictPath)
                    return@withLock false
                }
                val handle = lib.sea_g2p_open(dictPath)
                if (handle == null) {
                    val err = lib.sea_g2p_last_error().orEmpty()
                    Timber.w("sea_g2p_open failed for %s: %s", dictPath, err)
                    return@withLock false
                }
                nativeHandle = handle
                openedDictPath = dictPath
                sessionGeneration.incrementAndGet()
                true
            }
        }

    override suspend fun phonemize(
        text: String,
        puncNorm: Boolean,
    ): String =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val lib =
                    resolveLibrary()
                        ?: throw IllegalStateException("Thư viện phát âm sea-g2p chưa có trong ứng dụng.")
                val handle =
                    nativeHandle
                        ?: throw IllegalStateException("Từ điển phát âm sea-g2p chưa được khởi tạo.")

                val ptr = lib.sea_g2p_phonemize(handle, text, if (puncNorm) 1 else 0)
                if (ptr == null) {
                    val err = lib.sea_g2p_last_error().orEmpty()
                    throw IllegalStateException("Không thể chuyển phiên âm tiếng Việt: $err")
                }
                try {
                    pointerToUtf8(ptr)
                } finally {
                    lib.sea_g2p_string_free(ptr)
                }
            }
        }

    override suspend fun close() {
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val lib = cachedLibrary
                if (lib != null) {
                    closeLocked(lib)
                } else {
                    nativeHandle = null
                    openedDictPath = null
                }
            }
        }
    }

    override suspend fun closeIfGenerationMatches(expectedGeneration: Long) {
        withContext(Dispatchers.IO) {
            mutex.withLock {
                if (sessionGeneration.get() != expectedGeneration) return@withLock
                val lib = cachedLibrary
                if (lib != null) {
                    closeLocked(lib)
                } else {
                    nativeHandle = null
                    openedDictPath = null
                }
            }
        }
    }

    private fun closeLocked(lib: SeaG2pLibrary) {
        val current = nativeHandle
        nativeHandle = null
        openedDictPath = null
        if (current != null) {
            try {
                lib.sea_g2p_close(current)
            } catch (e: Throwable) {
                Timber.w(e, "Failed closing sea-g2p native handle")
            }
        }
    }
}
