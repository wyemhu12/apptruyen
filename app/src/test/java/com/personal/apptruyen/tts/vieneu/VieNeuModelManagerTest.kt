package com.personal.apptruyen.tts.vieneu

import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okio.Buffer
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

class VieNeuModelManagerTest {
    @TempDir
    lateinit var tempDir: File

    private lateinit var server: MockWebServer
    private lateinit var appScope: CoroutineScope
    private lateinit var synthesizer: IVieNeuSynthesizer
    private lateinit var phonemizer: ISeaG2pPhonemizer

    @BeforeEach
    fun setUp() {
        server = MockWebServer()
        server.start()
        appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        synthesizer = mockk(relaxed = true)
        phonemizer = mockk(relaxed = true)
        every { phonemizer.isNativeLibraryAvailable() } returns true
    }

    @AfterEach
    fun tearDown() {
        appScope.cancel()
        server.close()
    }

    @Test
    fun `artifact catalog enforces exact 8 binaries totaling 272851808 bytes`() {
        assertEquals(8, VieNeuArtifactCatalog.VERIFIED_BINARY_ARTIFACTS.size)
        assertEquals(
            VieNeuArtifactCatalog.TOTAL_BINARY_BYTES,
            VieNeuArtifactCatalog.VERIFIED_BINARY_ARTIFACTS.sumOf { it.expectedSizeBytes },
        )
        assertTrue(VieNeuArtifactCatalog.VERIFIED_BINARY_ARTIFACTS.all { !it.expectedSha256.isNullOrBlank() })
    }

    @Test
    fun `downloads all artifacts with SHA-256 verification, zero cookies, resumable skip, and pad-455 strip`() =
        runBlocking {
            val recordedCookies = CopyOnWriteArrayList<String?>()
            val requestCount = AtomicInteger(0)

            val payloads = buildValidPayloads()
            server.dispatcher =
                object : Dispatcher() {
                    override fun dispatch(request: RecordedRequest): MockResponse {
                        recordedCookies += request.headers["Cookie"]
                        requestCount.incrementAndGet()
                        val path = request.url.encodedPath
                        val body = payloads[path] ?: return MockResponse.Builder().code(404).build()
                        return MockResponse
                            .Builder()
                            .code(200)
                            .body(Buffer().write(body))
                            .build()
                    }
                }

            val baseClientWithCookies =
                OkHttpClient
                    .Builder()
                    .cookieJar(
                        object : CookieJar {
                            override fun saveFromResponse(
                                url: HttpUrl,
                                cookies: List<Cookie>,
                            ) = Unit

                            override fun loadForRequest(url: HttpUrl): List<Cookie> =
                                listOf(
                                    Cookie
                                        .Builder()
                                        .name("session")
                                        .value("secret_cookie_must_not_leak")
                                        .domain(url.host)
                                        .build(),
                                )
                        },
                    ).build()

            val manager =
                VieNeuModelManager(
                    rootDir = File(tempDir, "vieneu_models"),
                    baseOkHttpClient = baseClientWithCookies,
                    synthesizer = synthesizer,
                    phonemizer = phonemizer,
                    appScope = appScope,
                    coreArtifacts = buildArtifactSpecs(payloads),
                    voiceSpeakerUrlProvider = { id -> server.url("/voices/$id/speaker.emb.txt").toString() },
                    voiceRefCodesUrlProvider = { id -> server.url("/voices/$id/ref_codes.txt").toString() },
                    availableBytesProvider = { 2L * 1024L * 1024L * 1024L },
                    diskHeadroomBytes = 1024L,
                )

            manager.startDownload()
            awaitTerminalState(manager)

            val ready = manager.state.value as VieNeuModelDownloadState.Ready
            assertEquals(1, ready.voiceCount)
            assertTrue(ready.isNativeG2pAvailable)
            // Zero cookies sent despite populated base CookieJar (Wiring Probe 2)
            assertTrue(recordedCookies.isNotEmpty())
            assertTrue(recordedCookies.all { it == null }, "Leaked Cookie header: $recordedCookies")
            // No lingering .part files
            assertFalse(
                File(tempDir, "vieneu_models")
                    .walkTopDown()
                    .any { it.isFile && it.name.endsWith(".part") },
            )

            // Trailing ENCODER_PAD_CODE (455) stripped on loadVoice
            val loadedVoice = manager.loadVoice("minh_quan_pro")
            assertEquals("minh_quan_pro", loadedVoice.id)
            assertEquals(1, loadedVoice.refCodes.size)
            assertEquals(12, loadedVoice.refCodes[0][0])

            // Second download run skips already SHA-256-verified files (0 HTTP requests)
            val countAfterFirst = requestCount.get()
            manager.startDownload()
            awaitTerminalState(manager)
            assertEquals(countAfterFirst, requestCount.get())
        }

    @Test
    fun `rejects SHA-256 mismatch, low disk space, and path-traversal voice ID with Vietnamese errors`() =
        runBlocking {
            val payloads = buildValidPayloads().toMutableMap()
            val specs = buildArtifactSpecs(payloads)

            // 1. Low disk space rejected before any network call
            val lowDiskManager =
                VieNeuModelManager(
                    rootDir = File(tempDir, "low_disk"),
                    baseOkHttpClient = OkHttpClient(),
                    synthesizer = synthesizer,
                    phonemizer = phonemizer,
                    appScope = appScope,
                    coreArtifacts = specs,
                    voiceSpeakerUrlProvider = { id -> server.url("/voices/$id/speaker.emb.txt").toString() },
                    voiceRefCodesUrlProvider = { id -> server.url("/voices/$id/ref_codes.txt").toString() },
                    availableBytesProvider = { 100L },
                    diskHeadroomBytes = 10_000L,
                )
            lowDiskManager.startDownload()
            awaitTerminalState(lowDiskManager)
            val lowDiskErr = lowDiskManager.state.value as VieNeuModelDownloadState.Error
            assertTrue(lowDiskErr.message.contains("Không đủ dung lượng"), lowDiskErr.message)

            // Wait briefly and confirm delayed init scan never overwrites Error back to NotDownloaded
            delay(100L)
            assertTrue(lowDiskManager.state.value is VieNeuModelDownloadState.Error)

            // 2. Tampered binary (exact same byte length, modified content) fails SHA-256 and leaves no corrupt final or .part file
            payloads["/bin_0"] = "TAMPERED_DATA_00".toByteArray()
            server.dispatcher =
                object : Dispatcher() {
                    override fun dispatch(request: RecordedRequest): MockResponse {
                        val body = payloads[request.url.encodedPath] ?: return MockResponse.Builder().code(404).build()
                        return MockResponse
                            .Builder()
                            .code(200)
                            .body(Buffer().write(body))
                            .build()
                    }
                }
            val tamperedDir = File(tempDir, "tampered")
            val shaManager =
                VieNeuModelManager(
                    rootDir = tamperedDir,
                    baseOkHttpClient = OkHttpClient(),
                    synthesizer = synthesizer,
                    phonemizer = phonemizer,
                    appScope = appScope,
                    coreArtifacts = specs,
                    voiceSpeakerUrlProvider = { id -> server.url("/voices/$id/speaker.emb.txt").toString() },
                    voiceRefCodesUrlProvider = { id -> server.url("/voices/$id/ref_codes.txt").toString() },
                    availableBytesProvider = { 10_000_000L },
                    diskHeadroomBytes = 0L,
                )
            shaManager.startDownload()
            awaitTerminalState(shaManager)
            val shaErr = shaManager.state.value as VieNeuModelDownloadState.Error
            assertTrue(shaErr.message.contains("SHA-256"), shaErr.message)
            assertFalse(File(tamperedDir, "onnx_int8/vieneu_prefill.onnx").exists())
            assertFalse(File(tamperedDir, "onnx_int8/vieneu_prefill.onnx.part").exists())

            // 3. Path traversal in voice manifest rejected
            val badManifestPayloads = buildValidPayloads().toMutableMap()
            badManifestPayloads["/voices/manifest.json"] =
                """{"default":"minh_quan_pro","voices":[{"id":"../evil","label":"Evil"}]}""".toByteArray()
            server.dispatcher =
                object : Dispatcher() {
                    override fun dispatch(request: RecordedRequest): MockResponse {
                        val body = badManifestPayloads[request.url.encodedPath] ?: return MockResponse.Builder().code(404).build()
                        return MockResponse
                            .Builder()
                            .code(200)
                            .body(Buffer().write(body))
                            .build()
                    }
                }
            val badManifestManager =
                VieNeuModelManager(
                    rootDir = File(tempDir, "bad_manifest"),
                    baseOkHttpClient = OkHttpClient(),
                    synthesizer = synthesizer,
                    phonemizer = phonemizer,
                    appScope = appScope,
                    coreArtifacts = buildArtifactSpecs(badManifestPayloads),
                    voiceSpeakerUrlProvider = { id -> server.url("/voices/$id/speaker.emb.txt").toString() },
                    voiceRefCodesUrlProvider = { id -> server.url("/voices/$id/ref_codes.txt").toString() },
                    availableBytesProvider = { 10_000_000L },
                    diskHeadroomBytes = 0L,
                )
            badManifestManager.startDownload()
            awaitTerminalState(badManifestManager)
            val manifestErr = badManifestManager.state.value as VieNeuModelDownloadState.Error
            assertTrue(manifestErr.message.contains("Danh sách giọng đọc không hợp lệ"), manifestErr.message)
        }

    @Test
    fun `deleteModels enters Deleting state and unloads synthesizer and phonemizer before unlinking files`() =
        runBlocking {
            val root = File(tempDir, "delete_test").apply { mkdirs() }
            val dummyFile =
                File(root, "g2p/sea_g2p.bin").apply {
                    parentFile?.mkdirs()
                    writeText("mapped_bytes")
                }
            val observedDeletingDuringUnload = CompletableDeferred<Boolean>()
            val fileExistedDuringUnload = CompletableDeferred<Boolean>()

            lateinit var manager: VieNeuModelManager
            coEvery { synthesizer.unload() } coAnswers {
                observedDeletingDuringUnload.complete(manager.isDeleting())
                fileExistedDuringUnload.complete(dummyFile.exists())
            }
            coEvery { phonemizer.close() } coAnswers {
                assertTrue(dummyFile.exists(), "sea_g2p.bin must still exist until phonemizer.close() completes")
            }

            manager =
                VieNeuModelManager(
                    rootDir = root,
                    baseOkHttpClient = OkHttpClient(),
                    synthesizer = synthesizer,
                    phonemizer = phonemizer,
                    appScope = appScope,
                    coreArtifacts = emptyList(),
                    availableBytesProvider = { 10_000_000L },
                    diskHeadroomBytes = 0L,
                )

            manager.deleteModels()

            assertTrue(observedDeletingDuringUnload.await())
            assertTrue(fileExistedDuringUnload.await())
            coVerify(exactly = 1) { synthesizer.unload() }
            coVerify(exactly = 1) { phonemizer.close() }
            assertFalse(dummyFile.exists())
            assertEquals(VieNeuModelDownloadState.NotDownloaded, manager.state.value)
            assertNull(manager.availableVoices.value.firstOrNull())
        }

    private fun buildValidPayloads(): Map<String, ByteArray> {
        val map = LinkedHashMap<String, ByteArray>()
        for (i in 0 until 8) {
            map["/bin_$i"] = "BINARY_PAYLOAD_$i".toByteArray()
        }
        map["/config.json"] = """{"n_vq":16,"hidden_size":768}""".toByteArray()
        map["/tokenizer.json"] = """{"version":"1.0"}""".toByteArray()
        map["/codec_meta.json"] = """{"format_version":2}""".toByteArray()
        map["/voices/manifest.json"] =
            """{"default":"minh_quan_pro","voices":[{"id":"minh_quan_pro","label":"Minh Quân (Nam miền Nam)"}]}""".toByteArray()
        map["/voices/minh_quan_pro/speaker.emb.txt"] =
            (0 until 192).joinToString(",") { "0.1" }.toByteArray()
        // 2 frames, second ending with ENCODER_PAD_CODE (455) to verify strip
        map["/voices/minh_quan_pro/ref_codes.txt"] =
            (
                "12 1 2 3 4 5 6 7 8 9 10 11 12 13 14 15\n" +
                    "455 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0\n"
            ).toByteArray()
        return map
    }

    private fun buildArtifactSpecs(payloads: Map<String, ByteArray>): List<VieNeuArtifactSpec> {
        val binaryPaths = VieNeuArtifactCatalog.VERIFIED_BINARY_ARTIFACTS.map { it.relativePath }
        val binaries =
            binaryPaths.mapIndexed { idx, relPath ->
                val bytes = payloads.getValue("/bin_$idx")
                VieNeuArtifactSpec(
                    relativePath = relPath,
                    url = server.url("/bin_$idx").toString(),
                    expectedSizeBytes = bytes.size.toLong(),
                    expectedSha256 = sha256(bytes),
                    displayLabel = "bin $idx",
                )
            }
        val configs =
            listOf(
                VieNeuArtifactSpec(
                    VieNeuArtifactCatalog.CONFIG_RELATIVE_PATH,
                    server.url("/config.json").toString(),
                    payloads.getValue("/config.json").size.toLong(),
                    null,
                    "config",
                ),
                VieNeuArtifactSpec(
                    VieNeuArtifactCatalog.TOKENIZER_RELATIVE_PATH,
                    server.url("/tokenizer.json").toString(),
                    payloads.getValue("/tokenizer.json").size.toLong(),
                    null,
                    "tokenizer",
                ),
                VieNeuArtifactSpec(
                    VieNeuArtifactCatalog.CODEC_META_RELATIVE_PATH,
                    server.url("/codec_meta.json").toString(),
                    payloads.getValue("/codec_meta.json").size.toLong(),
                    null,
                    "codec_meta",
                ),
                VieNeuArtifactSpec(
                    VieNeuArtifactCatalog.VOICES_MANIFEST_RELATIVE_PATH,
                    server.url("/voices/manifest.json").toString(),
                    payloads.getValue("/voices/manifest.json").size.toLong(),
                    null,
                    "manifest",
                ),
            )
        return binaries + configs
    }

    private suspend fun awaitTerminalState(manager: VieNeuModelManager) {
        val deadline = System.currentTimeMillis() + 10_000L
        while (System.currentTimeMillis() < deadline) {
            val s = manager.state.value
            if (s is VieNeuModelDownloadState.Ready || s is VieNeuModelDownloadState.Error) {
                return
            }
            delay(20L)
        }
        throw AssertionError("Timed out waiting for terminal download state; current=${manager.state.value}")
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest
            .getInstance("SHA-256")
            .digest(bytes)
            .joinToString("") { "%02x".format(it) }
}
