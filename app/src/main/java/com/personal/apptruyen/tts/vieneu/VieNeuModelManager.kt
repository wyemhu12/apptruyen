package com.personal.apptruyen.tts.vieneu

import android.content.Context
import com.personal.apptruyen.data.local.SettingsKeys
import com.personal.apptruyen.di.ApplicationScope
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.CookieJar
import okhttp3.OkHttpClient
import okhttp3.Request
import timber.log.Timber
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Manages on-demand downloading, SHA-256 verification, voice manifest loading,
 * and safe serialized deletion of the VieNeu-TTS v3 Turbo model bundle.
 */
interface IVieNeuModelManager {
    val state: StateFlow<VieNeuModelDownloadState>
    val availableVoices: StateFlow<List<VieNeuVoiceEntry>>

    fun modelRootDir(): File

    fun seaG2pDictPath(): String

    fun isNativeG2pAvailable(): Boolean

    fun isModelReady(): Boolean

    fun isDeleting(): Boolean

    fun refreshStatus()

    suspend fun refreshStatusAsync() {
        refreshStatus()
    }

    fun startDownload()

    fun cancelDownload()

    suspend fun deleteModels()

    fun loadVoice(voiceId: String): VieNeuLoadedVoice
}

@Singleton
class VieNeuModelManager internal constructor(
    private val rootDir: File,
    baseOkHttpClient: OkHttpClient,
    private val synthesizer: IVieNeuSynthesizer,
    private val phonemizer: ISeaG2pPhonemizer,
    private val appScope: CoroutineScope,
    private val coreArtifacts: List<VieNeuArtifactSpec> = VieNeuArtifactCatalog.CORE_ARTIFACTS,
    private val voiceSpeakerUrlProvider: (String) -> String = VieNeuArtifactCatalog::voiceSpeakerEmbUrl,
    private val voiceRefCodesUrlProvider: (String) -> String = VieNeuArtifactCatalog::voiceRefCodesUrl,
    private val availableBytesProvider: (File) -> Long = { dir -> dir.usableSpace },
    private val diskHeadroomBytes: Long = DEFAULT_DISK_HEADROOM_BYTES,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : IVieNeuModelManager {
    @Inject
    constructor(
        @ApplicationContext context: Context,
        baseOkHttpClient: OkHttpClient,
        synthesizer: IVieNeuSynthesizer,
        phonemizer: ISeaG2pPhonemizer,
        @ApplicationScope appScope: CoroutineScope,
    ) : this(
        rootDir = File(context.filesDir, VieNeuArtifactCatalog.MODEL_DIR_NAME),
        baseOkHttpClient = baseOkHttpClient,
        synthesizer = synthesizer,
        phonemizer = phonemizer,
        appScope = appScope,
    )

    // Dedicated derived client: inherits ResilientDohDns & redirects, sends ZERO WebView cookies
    private val downloadClient: OkHttpClient =
        baseOkHttpClient
            .newBuilder()
            .cookieJar(CookieJar.NO_COOKIES)
            .readTimeout(60, TimeUnit.SECONDS)
            .build()

    private val modelOperationMutex = Mutex()
    private val explicitOperationStarted = AtomicBoolean(false)

    private val _state = MutableStateFlow<VieNeuModelDownloadState>(VieNeuModelDownloadState.NotDownloaded)
    override val state: StateFlow<VieNeuModelDownloadState> = _state.asStateFlow()

    private val _availableVoices = MutableStateFlow<List<VieNeuVoiceEntry>>(emptyList())
    override val availableVoices: StateFlow<List<VieNeuVoiceEntry>> = _availableVoices.asStateFlow()

    @Volatile
    private var initScanJob: Job? = null

    @Volatile
    private var activeDownloadJob: Job? = null

    init {
        initScanJob =
            appScope.launch(ioDispatcher) {
                if (explicitOperationStarted.get()) return@launch
                modelOperationMutex.withLock {
                    if (explicitOperationStarted.get()) return@withLock
                    refreshStatus()
                }
            }
    }

    override fun modelRootDir(): File = rootDir

    override fun seaG2pDictPath(): String = File(rootDir, VieNeuArtifactCatalog.SEA_G2P_DICT_RELATIVE_PATH).absolutePath

    override fun isNativeG2pAvailable(): Boolean = phonemizer.isNativeLibraryAvailable()

    override fun isModelReady(): Boolean = _state.value is VieNeuModelDownloadState.Ready

    override fun isDeleting(): Boolean = _state.value is VieNeuModelDownloadState.Deleting

    /**
     * Fast cold-start check using file existence and exact byte sizes (zero cold-start SHA-256 hashing).
     */
    override fun refreshStatus() {
        val current = _state.value
        if (current is VieNeuModelDownloadState.Downloading ||
            current is VieNeuModelDownloadState.Verifying ||
            current is VieNeuModelDownloadState.Deleting
        ) {
            return
        }

        val allCorePresent =
            coreArtifacts.all { spec ->
                val f = File(rootDir, spec.relativePath)
                if (!f.isFile) {
                    false
                } else if (spec.expectedSha256 != null) {
                    f.length() == spec.expectedSizeBytes
                } else {
                    f.length() > 0L
                }
            }

        if (!allCorePresent) {
            _availableVoices.value = emptyList()
            _state.value = VieNeuModelDownloadState.NotDownloaded
            return
        }

        val manifest = parseValidatedManifestOrNull()
        if (manifest == null || manifest.voices.isEmpty()) {
            _availableVoices.value = emptyList()
            _state.value = VieNeuModelDownloadState.NotDownloaded
            return
        }

        val allVoicesPresent =
            manifest.voices.all { v ->
                File(rootDir, VieNeuArtifactCatalog.voiceSpeakerEmbRelativePath(v.id)).let { it.isFile && it.length() > 0L } &&
                    File(rootDir, VieNeuArtifactCatalog.voiceRefCodesRelativePath(v.id)).let { it.isFile && it.length() > 0L }
            }
        if (!allVoicesPresent) {
            _availableVoices.value = emptyList()
            _state.value = VieNeuModelDownloadState.NotDownloaded
            return
        }

        _availableVoices.value = manifest.voices
        val totalSize = computeDirectorySize(rootDir)
        _state.value =
            VieNeuModelDownloadState.Ready(
                totalSizeBytes = totalSize,
                voiceCount = manifest.voices.size,
                isNativeG2pAvailable = isNativeG2pAvailable(),
            )
    }

    override suspend fun refreshStatusAsync() {
        explicitOperationStarted.set(true)
        initScanJob?.cancel()
        withContext(ioDispatcher) {
            modelOperationMutex.withLock {
                refreshStatus()
            }
        }
    }

    override fun startDownload() {
        explicitOperationStarted.set(true)
        initScanJob?.cancel()
        val existing = activeDownloadJob
        if (existing != null && existing.isActive) return

        activeDownloadJob =
            appScope.launch(ioDispatcher) {
                modelOperationMutex.withLock {
                    runDownloadLocked()
                }
            }
    }

    override fun cancelDownload() {
        activeDownloadJob?.cancel()
    }

    override suspend fun deleteModels() {
        explicitOperationStarted.set(true)
        initScanJob?.cancel()
        withContext(ioDispatcher) {
            activeDownloadJob?.let { job ->
                job.cancel()
                job.join()
            }
            activeDownloadJob = null

            modelOperationMutex.withLock {
                _state.value = VieNeuModelDownloadState.Deleting
                try {
                    // Unload native ORT sessions and unmap sea_g2p.bin strictly BEFORE deleting files
                    synthesizer.unload()
                    phonemizer.close()

                    if (rootDir.exists()) {
                        rootDir.deleteRecursively()
                    }
                    _availableVoices.value = emptyList()
                    _state.value = VieNeuModelDownloadState.NotDownloaded
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Timber.e(e, "Failed deleting VieNeu models")
                    _state.value = VieNeuModelDownloadState.Error("Không thể xóa dữ liệu mô hình VieNeu-TTS.")
                }
            }
        }
    }

    override fun loadVoice(voiceId: String): VieNeuLoadedVoice {
        val manifest =
            parseValidatedManifestOrNull()
                ?: throw IllegalStateException("Không tìm thấy danh sách giọng đọc VieNeu-TTS.")
        val safeRequested =
            if (VieNeuArtifactCatalog.SAFE_VOICE_ID_REGEX.matches(voiceId)) voiceId else SettingsKeys.DEFAULT_VIENEU_VOICE
        val entry =
            manifest.voices.firstOrNull { it.id == safeRequested }
                ?: manifest.voices.firstOrNull { it.id == manifest.default }
                ?: manifest.voices.firstOrNull()
                ?: throw IllegalStateException("Danh sách giọng đọc VieNeu-TTS bị trống.")

        val speakerFile = File(rootDir, VieNeuArtifactCatalog.voiceSpeakerEmbRelativePath(entry.id))
        val refCodesFile = File(rootDir, VieNeuArtifactCatalog.voiceRefCodesRelativePath(entry.id))
        if (!speakerFile.isFile || !refCodesFile.isFile) {
            throw IllegalStateException("Thiếu tệp giọng đọc ${entry.displayLabel()}.")
        }

        val speakerEmb = parseSpeakerEmbedding(speakerFile)
        val rawRefCodes = parseRefCodes(refCodesFile)
        val cleanedRefCodes = VieNeuArtifactCatalog.stripEncoderPadFrame(rawRefCodes)

        return VieNeuLoadedVoice(
            id = entry.id,
            label = entry.displayLabel(),
            speakerEmbedding = speakerEmb,
            refCodes = cleanedRefCodes,
        )
    }

    private suspend fun runDownloadLocked() {
        try {
            // Ensure directory exists BEFORE querying usableSpace (File.usableSpace returns 0L if missing)
            if (!rootDir.exists() && !rootDir.mkdirs()) {
                _state.value = VieNeuModelDownloadState.Error("Không thể tạo thư mục lưu mô hình VieNeu-TTS.")
                return
            }

            val totalPlannedBytes = coreArtifacts.sumOf { it.expectedSizeBytes.coerceAtLeast(0L) }
            val alreadyVerifiedBytes =
                coreArtifacts.sumOf { spec ->
                    val f = File(rootDir, spec.relativePath)
                    if (isArtifactAlreadyValid(f, spec)) spec.expectedSizeBytes.coerceAtLeast(0L) else 0L
                }
            val remainingBytes = (totalPlannedBytes - alreadyVerifiedBytes).coerceAtLeast(0L)
            val requiredBytes = remainingBytes + diskHeadroomBytes
            val availableBytes = availableBytesProvider(rootDir)
            if (availableBytes < requiredBytes) {
                val neededMb = ((requiredBytes + 1_048_575L) / 1_048_576L).coerceAtLeast(1L)
                _state.value =
                    VieNeuModelDownloadState.Error(
                        "Không đủ dung lượng bộ nhớ trống. Cần tối thiểu khoảng $neededMb MB để tải VieNeu-TTS.",
                    )
                return
            }

            var cumulativeBytes = 0L
            _state.value =
                VieNeuModelDownloadState.Downloading(
                    downloadedBytes = 0L,
                    totalBytes = totalPlannedBytes,
                    currentFileLabel = "Đang chuẩn bị tải gói mô hình...",
                )

            // 1. Download & verify all core artifacts (8 binaries + 3 JSON configs + voices/manifest.json)
            for (spec in coreArtifacts) {
                currentCoroutineContext().ensureActive()
                val targetFile = File(rootDir, spec.relativePath)
                if (isArtifactAlreadyValid(targetFile, spec)) {
                    cumulativeBytes += spec.expectedSizeBytes.coerceAtLeast(0L)
                    _state.value =
                        VieNeuModelDownloadState.Downloading(
                            downloadedBytes = cumulativeBytes,
                            totalBytes = totalPlannedBytes,
                            currentFileLabel = spec.displayLabel,
                        )
                    continue
                }

                val baseProgress = cumulativeBytes
                downloadFileAtomically(
                    spec = spec,
                    targetFile = targetFile,
                    onBytesProgress = { fileBytes ->
                        _state.value =
                            VieNeuModelDownloadState.Downloading(
                                downloadedBytes = (baseProgress + fileBytes).coerceAtMost(totalPlannedBytes),
                                totalBytes = totalPlannedBytes,
                                currentFileLabel = spec.displayLabel,
                            )
                    },
                )
                cumulativeBytes += spec.expectedSizeBytes.coerceAtLeast(targetFile.length())
            }

            // 2. Parse & strictly validate voices/manifest.json before fetching preset voice files
            _state.value = VieNeuModelDownloadState.Verifying
            val manifest =
                parseValidatedManifestOrNull()
                    ?: throw VieNeuDownloadException("Danh sách giọng đọc không hợp lệ.")
            if (manifest.voices.isEmpty()) {
                throw VieNeuDownloadException("Danh sách giọng đọc không hợp lệ.")
            }

            for ((index, voice) in manifest.voices.withIndex()) {
                currentCoroutineContext().ensureActive()
                val label = "Đang tải giọng đọc (${index + 1}/${manifest.voices.size}): ${voice.displayLabel()}"
                val embTarget = File(rootDir, VieNeuArtifactCatalog.voiceSpeakerEmbRelativePath(voice.id))
                if (!embTarget.isFile || embTarget.length() == 0L) {
                    downloadFileAtomically(
                        spec =
                            VieNeuArtifactSpec(
                                relativePath = VieNeuArtifactCatalog.voiceSpeakerEmbRelativePath(voice.id),
                                url = voiceSpeakerUrlProvider(voice.id),
                                expectedSizeBytes = 0L,
                                expectedSha256 = null,
                                displayLabel = label,
                            ),
                        targetFile = embTarget,
                        onBytesProgress = {},
                    )
                }

                val refTarget = File(rootDir, VieNeuArtifactCatalog.voiceRefCodesRelativePath(voice.id))
                if (!refTarget.isFile || refTarget.length() == 0L) {
                    downloadFileAtomically(
                        spec =
                            VieNeuArtifactSpec(
                                relativePath = VieNeuArtifactCatalog.voiceRefCodesRelativePath(voice.id),
                                url = voiceRefCodesUrlProvider(voice.id),
                                expectedSizeBytes = 0L,
                                expectedSha256 = null,
                                displayLabel = label,
                            ),
                        targetFile = refTarget,
                        onBytesProgress = {},
                    )
                }
            }

            _availableVoices.value = manifest.voices
            val totalSize = computeDirectorySize(rootDir)
            _state.value =
                VieNeuModelDownloadState.Ready(
                    totalSizeBytes = totalSize,
                    voiceCount = manifest.voices.size,
                    isNativeG2pAvailable = isNativeG2pAvailable(),
                )
        } catch (e: CancellationException) {
            cleanupPartFiles(rootDir)
            refreshStatus()
            throw e
        } catch (e: VieNeuDownloadException) {
            Timber.w(e, "VieNeu model download validation failed")
            cleanupPartFiles(rootDir)
            _state.value = VieNeuModelDownloadState.Error(e.userMessage)
        } catch (e: IOException) {
            Timber.w(e, "VieNeu model download IO failure")
            cleanupPartFiles(rootDir)
            _state.value =
                VieNeuModelDownloadState.Error(
                    "Lỗi mạng khi tải mô hình VieNeu-TTS. Vui lòng kiểm tra kết nối và thử lại.",
                )
        } catch (e: Exception) {
            Timber.e(e, "Unexpected VieNeu model download failure")
            cleanupPartFiles(rootDir)
            _state.value = VieNeuModelDownloadState.Error("Không thể tải gói mô hình VieNeu-TTS.")
        }
    }

    private suspend fun downloadFileAtomically(
        spec: VieNeuArtifactSpec,
        targetFile: File,
        onBytesProgress: (Long) -> Unit,
    ) {
        val parent = targetFile.parentFile
        if (parent != null && !parent.exists()) {
            parent.mkdirs()
        }
        val partFile = File(targetFile.parentFile, "${targetFile.name}.part")
        if (partFile.exists()) {
            partFile.delete()
        }

        val request =
            Request
                .Builder()
                .url(spec.url)
                .get()
                .build()
        val call = downloadClient.newCall(request)
        try {
            call.execute().use { response ->
                if (!response.isSuccessful) {
                    throw VieNeuDownloadException(
                        "Máy chủ trả về lỗi HTTP ${response.code} khi tải ${targetFile.name}.",
                    )
                }
                val body = response.body
                val digest = if (spec.expectedSha256 != null) MessageDigest.getInstance("SHA-256") else null
                var downloaded = 0L
                var lastEmit = 0L
                val buf = ByteArray(DOWNLOAD_BUFFER_BYTES)

                BufferedInputStream(body.byteStream(), DOWNLOAD_BUFFER_BYTES).use { input ->
                    BufferedOutputStream(partFile.outputStream(), DOWNLOAD_BUFFER_BYTES).use { output ->
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val n = input.read(buf)
                            if (n < 0) break
                            output.write(buf, 0, n)
                            digest?.update(buf, 0, n)
                            downloaded += n
                            if (downloaded - lastEmit >= PROGRESS_EMIT_STEP_BYTES) {
                                lastEmit = downloaded
                                onBytesProgress(downloaded)
                            }
                        }
                        output.flush()
                    }
                }
                onBytesProgress(downloaded)

                if (spec.expectedSha256 != null) {
                    if (spec.expectedSizeBytes > 0L && downloaded != spec.expectedSizeBytes) {
                        partFile.delete()
                        throw VieNeuDownloadException(
                            "Kích thước tệp ${targetFile.name} không khớp (nhận $downloaded byte).",
                        )
                    }
                    val actualSha = digest?.digest()?.toHexString().orEmpty()
                    if (!actualSha.equals(spec.expectedSha256, ignoreCase = true)) {
                        partFile.delete()
                        throw VieNeuDownloadException(
                            "Xác thực SHA-256 thất bại cho tệp ${targetFile.name}. Vui lòng tải lại.",
                        )
                    }
                }

                if (targetFile.exists()) {
                    targetFile.delete()
                }
                if (!partFile.renameTo(targetFile)) {
                    partFile.copyTo(targetFile, overwrite = true)
                    partFile.delete()
                }
            }
        } catch (e: CancellationException) {
            call.cancel()
            partFile.delete()
            throw e
        } catch (e: Throwable) {
            partFile.delete()
            throw e
        }
    }

    private fun isArtifactAlreadyValid(
        file: File,
        spec: VieNeuArtifactSpec,
    ): Boolean {
        if (!file.isFile) return false
        if (spec.expectedSha256 == null) {
            return file.length() > 0L
        }
        if (spec.expectedSizeBytes > 0L && file.length() != spec.expectedSizeBytes) {
            return false
        }
        return sha256OfFile(file).equals(spec.expectedSha256, ignoreCase = true)
    }

    private fun sha256OfFile(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(DOWNLOAD_BUFFER_BYTES)
        BufferedInputStream(file.inputStream(), DOWNLOAD_BUFFER_BYTES).use { input ->
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                digest.update(buf, 0, n)
            }
        }
        return digest.digest().toHexString()
    }

    private fun parseValidatedManifestOrNull(): VieNeuVoiceManifest? {
        val manifestFile = File(rootDir, VieNeuArtifactCatalog.VOICES_MANIFEST_RELATIVE_PATH)
        if (!manifestFile.isFile || manifestFile.length() == 0L) return null
        return try {
            val parsed = json.decodeFromString<VieNeuVoiceManifest>(manifestFile.readText(Charsets.UTF_8))
            if (!VieNeuArtifactCatalog.SAFE_VOICE_ID_REGEX.matches(parsed.default)) {
                return null
            }
            if (parsed.voices.any { !VieNeuArtifactCatalog.SAFE_VOICE_ID_REGEX.matches(it.id) }) {
                return null
            }
            parsed
        } catch (e: Exception) {
            Timber.w(e, "Failed parsing VieNeu voice manifest")
            null
        }
    }

    private fun parseSpeakerEmbedding(file: File): FloatArray {
        val tokens =
            file
                .readText(Charsets.UTF_8)
                .trim()
                .split(',', ' ', '\n', '\r', '\t')
                .filter { it.isNotBlank() }
        val result = FloatArray(tokens.size)
        for (i in tokens.indices) {
            result[i] = tokens[i].toFloatOrNull()
                ?: throw IllegalStateException("Tệp speaker.emb.txt không hợp lệ tại vị trí $i.")
        }
        return result
    }

    private fun parseRefCodes(file: File): Array<IntArray> {
        val rows = ArrayList<IntArray>()
        file.forEachLine(Charsets.UTF_8) { rawLine ->
            val trimmed = rawLine.trim()
            if (trimmed.isNotEmpty()) {
                val parts = trimmed.split(Regex("\\s+"))
                val row = IntArray(parts.size)
                for (i in parts.indices) {
                    row[i] = parts[i].toIntOrNull()
                        ?: throw IllegalStateException("Tệp ref_codes.txt không hợp lệ.")
                }
                rows += row
            }
        }
        return rows.toTypedArray()
    }

    private fun computeDirectorySize(dir: File): Long {
        if (!dir.exists()) return 0L
        var total = 0L
        val stack = ArrayDeque<File>()
        stack.addLast(dir)
        while (stack.isNotEmpty()) {
            val current = stack.removeLast()
            if (current.isFile) {
                total += current.length()
            } else if (current.isDirectory) {
                current.listFiles()?.forEach { stack.addLast(it) }
            }
        }
        return total
    }

    private fun cleanupPartFiles(dir: File) {
        if (!dir.exists()) return
        val stack = ArrayDeque<File>()
        stack.addLast(dir)
        while (stack.isNotEmpty()) {
            val current = stack.removeLast()
            if (current.isFile && current.name.endsWith(".part")) {
                current.delete()
            } else if (current.isDirectory) {
                current.listFiles()?.forEach { stack.addLast(it) }
            }
        }
    }

    private fun ByteArray.toHexString(): String {
        val hexChars = "0123456789abcdef"
        val sb = StringBuilder(size * 2)
        for (b in this) {
            val v = b.toInt() and 0xFF
            sb.append(hexChars[v ushr 4])
            sb.append(hexChars[v and 0x0F])
        }
        return sb.toString()
    }

    private class VieNeuDownloadException(
        val userMessage: String,
    ) : Exception(userMessage)

    companion object {
        private const val DOWNLOAD_BUFFER_BYTES = 32_768
        private const val PROGRESS_EMIT_STEP_BYTES = 131_072L
        const val DEFAULT_DISK_HEADROOM_BYTES = 150L * 1024L * 1024L

        private val json = Json { ignoreUnknownKeys = true }
    }
}
