package com.personal.apptruyen.ui.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.preferencesOf
import com.personal.apptruyen.data.local.SettingsKeys
import com.personal.apptruyen.data.repository.BackupRepository
import io.mockk.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.*
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelTest {

    private lateinit var dataStore: DataStore<Preferences>
    private lateinit var backupRepository: BackupRepository
    private lateinit var authRepository: com.personal.apptruyen.data.repository.ISourceAuthRepository
    private lateinit var ttsManager: com.personal.apptruyen.tts.TtsManager
    private lateinit var systemTtsInspector: com.personal.apptruyen.tts.ISystemTtsInspector
    private lateinit var vieNeuModelManager: com.personal.apptruyen.tts.vieneu.IVieNeuModelManager
    private lateinit var viewModel: SettingsViewModel
    private val dispatcher = UnconfinedTestDispatcher()

    private fun createViewModel(): SettingsViewModel =
        SettingsViewModel(
            dataStore = dataStore,
            backupRepository = backupRepository,
            authRepository = authRepository,
            ttsManager = ttsManager,
            systemTtsInspector = systemTtsInspector,
            vieNeuModelManager = vieNeuModelManager,
        )

    @BeforeEach
    fun setup() {
        Dispatchers.setMain(dispatcher)
        dataStore = mockk(relaxed = true)
        backupRepository = mockk(relaxed = true)
        authRepository = mockk(relaxed = true)
        ttsManager = mockk(relaxed = true)
        systemTtsInspector = mockk(relaxed = true)
        vieNeuModelManager = mockk(relaxed = true)
        every { ttsManager.state } returns
            kotlinx.coroutines.flow.MutableStateFlow(
                com.personal.apptruyen.tts.TtsService
                    .TtsState(),
            )
        every { systemTtsInspector.getInstalledEngines() } returns emptyList()
        coEvery { systemTtsInspector.getOfflineVietnameseVoices(any()) } returns emptyList()
        every { vieNeuModelManager.state } returns
            kotlinx.coroutines.flow.MutableStateFlow(
                com.personal.apptruyen.tts.vieneu.VieNeuModelDownloadState.NotDownloaded,
            )
        every { vieNeuModelManager.availableVoices } returns
            kotlinx.coroutines.flow.MutableStateFlow(emptyList())
        every { vieNeuModelManager.isNativeG2pAvailable() } returns false
        coEvery { authRepository.isLoggedIn(any()) } returns false
        every { authRepository.getAuthState(any()) } answers {
            kotlinx.coroutines.flow.MutableStateFlow(authRepository.isLoggedIn(firstArg()))
        }
    }

    @AfterEach
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `default state has correct values`() =
        runTest {
            // Empty prefs → defaults
            val prefs = preferencesOf()
            every { dataStore.data } returns flowOf(prefs)

            viewModel = createViewModel()
            val state = viewModel.state.first()

            assertEquals(1.0f, state.ttsSpeed, 0.01f)
            assertEquals(1.0f, state.ttsPitch, 0.01f)
            assertEquals(18f, state.fontSize, 0.01f)
            assertEquals(ReaderThemeOption.LIGHT, state.theme)
            assertEquals(AppThemeMode.SYSTEM, state.appThemeMode)
            assertTrue(state.dynamicColor)
            assertTrue(state.textReplacementEnabled)
            assertEquals(0, state.prefetchChapters)
        }

    @Test
    fun `state reads custom values from datastore`() =
        runTest {
            val customPrefs =
                preferencesOf(
                    SettingsKeys.TTS_SPEED to 1.5f,
                    SettingsKeys.TTS_PITCH to 0.8f,
                    SettingsKeys.FONT_SIZE to 24f,
                    SettingsKeys.THEME to 2, // SEPIA
                    SettingsKeys.APP_THEME_MODE to 2, // DARK
                    SettingsKeys.DYNAMIC_COLOR to false,
                    SettingsKeys.TEXT_REPLACEMENT_ENABLED to false,
                    SettingsKeys.PREFETCH_CHAPTERS to 5,
                )
            every { dataStore.data } returns flowOf(customPrefs)

            viewModel = createViewModel()
            val state = viewModel.state.first()

            assertEquals(1.5f, state.ttsSpeed, 0.01f)
            assertEquals(0.8f, state.ttsPitch, 0.01f)
            assertEquals(24f, state.fontSize, 0.01f)
            assertEquals(ReaderThemeOption.SEPIA, state.theme)
            assertEquals(AppThemeMode.DARK, state.appThemeMode)
            assertFalse(state.dynamicColor)
            assertFalse(state.textReplacementEnabled)
            assertEquals(5, state.prefetchChapters)
        }

    @Test
    fun `checkAuthStatus updates isWikidichLoggedIn in state`() =
        runTest {
            coEvery { authRepository.isLoggedIn("wikidich") } returns true
            every { dataStore.data } returns flowOf(preferencesOf())

            viewModel = createViewModel()
            advanceUntilIdle()

            val state = viewModel.state.first()
            assertTrue(state.isWikidichLoggedIn)
        }

    @Test
    fun `SettingsState default constructor has correct defaults`() {
        val defaultState = SettingsState()
        assertEquals(1.0f, defaultState.ttsSpeed, 0.01f)
        assertEquals(18f, defaultState.fontSize, 0.01f)
        assertEquals(AppThemeMode.SYSTEM, defaultState.appThemeMode)
        assertTrue(defaultState.dynamicColor)
    }

    @Test
    fun `mapBackupErrorMessage hides raw English exception message and returns Vietnamese error`() =
        runTest {
            every { dataStore.data } returns flowOf(preferencesOf())
            viewModel = createViewModel()

            val rawException = java.io.IOException("Unexpected EOF at offset 128 in stream")
            assertEquals(
                "Không thể khôi phục dữ liệu. Tệp sao lưu không hợp lệ hoặc bị hỏng.",
                viewModel.mapBackupErrorMessage(isExport = false, error = rawException),
            )

            val vietnameseIllegalArg = IllegalArgumentException("Tệp sao lưu không hợp lệ: thiếu metadata.json")
            assertEquals(
                "Tệp sao lưu không hợp lệ: thiếu metadata.json",
                viewModel.mapBackupErrorMessage(isExport = false, error = vietnameseIllegalArg),
            )
        }

    @Test
    fun `enabledSources filters out legacy source IDs and toggleSource protects last active source`() =
        runTest {
            val prefsFlow =
                kotlinx.coroutines.flow.MutableStateFlow<Preferences>(
                    preferencesOf(SettingsKeys.ENABLED_SOURCES to "truyencom,truyenfull,tangthuvien,sstruyen"),
                )
            every { dataStore.data } returns prefsFlow
            coEvery { dataStore.updateData(any()) } coAnswers {
                val transform = firstArg<suspend (Preferences) -> Preferences>()
                val updated = transform(prefsFlow.value)
                prefsFlow.value = updated
                updated
            }

            viewModel = createViewModel()
            val initialState = viewModel.state.first()
            assertEquals(setOf("sstruyen"), initialState.enabledSources)
            assertEquals(1, initialState.enabledSources.size)

            // Trying to disable the last remaining source must keep it enabled
            viewModel.toggleSource("sstruyen")
            advanceUntilIdle()
            assertEquals(setOf("sstruyen"), viewModel.state.first().enabledSources)

            // Switch to wikidich first, then verify fallback to DEFAULT_SINGLE_SOURCE ("sstruyen") when prefs only contain legacy IDs
            prefsFlow.value = preferencesOf(SettingsKeys.ENABLED_SOURCES to "wikidich")
            advanceUntilIdle()
            assertEquals(setOf("wikidich"), viewModel.state.first().enabledSources)

            prefsFlow.value = preferencesOf(SettingsKeys.ENABLED_SOURCES to "truyencom,truyenfull,tangthuvien")
            advanceUntilIdle()
            assertEquals(setOf("sstruyen"), viewModel.state.first().enabledSources)
            assertEquals(
                1,
                viewModel.state
                    .first()
                    .enabledSources.size,
            )
        }

    @Test
    fun `resolveSingleSource normalizes null blank multi-source CSV legacy IDs and whitespace to single active source`() {
        assertEquals(
            "sstruyen",
            com.personal.apptruyen.data.local.SourceIds
                .resolveSingleSource(null),
        )
        assertEquals(
            "sstruyen",
            com.personal.apptruyen.data.local.SourceIds
                .resolveSingleSource(""),
        )
        assertEquals(
            "sstruyen",
            com.personal.apptruyen.data.local.SourceIds
                .resolveSingleSource("  "),
        )
        assertEquals(
            "sstruyen",
            com.personal.apptruyen.data.local.SourceIds
                .resolveSingleSource("truyenfull,truyencom,tangthuvien"),
        )
        assertEquals(
            "sstruyen",
            com.personal.apptruyen.data.local.SourceIds
                .resolveSingleSource(" sstruyen , wikidich "),
        )
        assertEquals(
            "wikidich",
            com.personal.apptruyen.data.local.SourceIds
                .resolveSingleSource("wikidich,tangthuvien"),
        )
    }

    @Test
    fun `selectSource switches exclusively to selected source and ignores invalid sourceId`() =
        runTest {
            val prefsFlow =
                kotlinx.coroutines.flow.MutableStateFlow<Preferences>(
                    preferencesOf(SettingsKeys.ENABLED_SOURCES to "sstruyen"),
                )
            every { dataStore.data } returns prefsFlow
            coEvery { dataStore.updateData(any()) } coAnswers {
                val transform = firstArg<suspend (Preferences) -> Preferences>()
                val updated = transform(prefsFlow.value)
                prefsFlow.value = updated
                updated
            }

            viewModel = createViewModel()
            assertEquals(setOf("sstruyen"), viewModel.state.first().enabledSources)

            viewModel.selectSource("wikidich")
            advanceUntilIdle()
            assertEquals(setOf("wikidich"), viewModel.state.first().enabledSources)
            assertEquals(
                1,
                viewModel.state
                    .first()
                    .enabledSources.size,
            )

            viewModel.selectSource("invalid")
            advanceUntilIdle()
            assertEquals(setOf("wikidich"), viewModel.state.first().enabledSources)
            assertEquals(
                1,
                viewModel.state
                    .first()
                    .enabledSources.size,
            )

            viewModel.selectSource("tangthuvien")
            advanceUntilIdle()
            assertEquals(setOf("wikidich"), viewModel.state.first().enabledSources)
            assertEquals(
                1,
                viewModel.state
                    .first()
                    .enabledSources.size,
            )
        }

    @Test
    fun `observing authRepository getAuthState updates isWikidichLoggedIn reactively`() =
        runTest {
            val authFlow = kotlinx.coroutines.flow.MutableStateFlow(false)
            every { authRepository.getAuthState("wikidich") } returns authFlow
            coEvery { authRepository.isLoggedIn("wikidich") } answers { authFlow.value }
            every { dataStore.data } returns flowOf(preferencesOf())

            viewModel = createViewModel()
            assertFalse(viewModel.state.first().isWikidichLoggedIn)

            authFlow.value = true
            advanceUntilIdle()
            assertTrue(viewModel.state.first().isWikidichLoggedIn)

            authFlow.value = false
            advanceUntilIdle()
            assertFalse(viewModel.state.first().isWikidichLoggedIn)
        }

    @Test
    fun `add update remove custom replacements persist caseSensitive and guard against stale expected item`() =
        runTest {
            val prefsFlow =
                kotlinx.coroutines.flow.MutableStateFlow<Preferences>(
                    preferencesOf(),
                )
            every { dataStore.data } returns prefsFlow
            coEvery { dataStore.updateData(any()) } coAnswers {
                val transform = firstArg<suspend (Preferences) -> Preferences>()
                val updated = transform(prefsFlow.value)
                prefsFlow.value = updated
                updated
            }

            viewModel = createViewModel()
            val itemA =
                com.personal.apptruyen.util
                    .TextReplacementItem("Mây tía", "Tử Vân", false)
            val itemB =
                com.personal.apptruyen.util
                    .TextReplacementItem("Tu Liên", "tu tiên", false)
            val itemC =
                com.personal.apptruyen.util
                    .TextReplacementItem("nàn", "nàng", true)

            viewModel.addCustomReplacement(itemA.from, itemA.to, itemA.caseSensitive)
            viewModel.addCustomReplacement(itemB.from, itemB.to, itemB.caseSensitive)
            viewModel.addCustomReplacement(itemC.from, itemC.to, itemC.caseSensitive)
            viewModel.addCustomReplacement("   ", "bỏ qua", false)
            advanceUntilIdle()

            assertEquals(
                listOf(itemA, itemB, itemC),
                viewModel.state.first().customReplacements,
            )

            // TOCTOU simulation: remove itemA at index 0, then attempt stale update on index 1 expecting itemB
            // (after removing index 0, index 1 is now itemC, so stale update must be safely ignored)
            viewModel.removeCustomReplacement(0, expected = itemA)
            viewModel.updateCustomReplacement(
                index = 1,
                from = "Tu Liên",
                to = "tu tiên",
                caseSensitive = true,
                expected = itemB,
            )
            advanceUntilIdle()

            assertEquals(
                listOf(itemB, itemC),
                viewModel.state.first().customReplacements,
            )

            // Valid update on index 0 expecting itemB
            viewModel.updateCustomReplacement(
                index = 0,
                from = "Tu Liên",
                to = "tu tiên",
                caseSensitive = true,
                expected = itemB,
            )
            advanceUntilIdle()

            assertEquals(
                listOf(
                    com.personal.apptruyen.util
                        .TextReplacementItem("Tu Liên", "tu tiên", true),
                    itemC,
                ),
                viewModel.state.first().customReplacements,
            )
        }

    @Test
    fun `TC-20 ttsSkipAuthorNoteEnabled defaults to true and updates DataStore and restores backup configs`() =
        runTest {
            val prefsFlow =
                kotlinx.coroutines.flow.MutableStateFlow<Preferences>(
                    preferencesOf(),
                )
            every { dataStore.data } returns prefsFlow
            coEvery {
                dataStore.updateData(any())
            } coAnswers {
                val transform = firstArg<suspend (Preferences) -> Preferences>()
                val updated = transform(prefsFlow.value)
                prefsFlow.value = updated
                updated
            }

            viewModel = createViewModel()
            advanceUntilIdle()

            // Default is true
            assertTrue(viewModel.state.first().ttsSkipAuthorNoteEnabled)

            // Toggle to false
            viewModel.setTtsSkipAuthorNoteEnabled(false)
            advanceUntilIdle()

            assertFalse(viewModel.state.first().ttsSkipAuthorNoteEnabled)
            assertEquals(
                false,
                prefsFlow.value[SettingsKeys.TTS_SKIP_AUTHOR_NOTE_ENABLED],
            )

            // Restore from backup via SettingsKeys.restoreSettingFromBackup
            dataStore.updateData { current ->
                val mutable = current.toMutablePreferences()
                SettingsKeys.restoreSettingFromBackup(
                    mutable,
                    "tts_skip_author_note_enabled",
                    "true",
                )
                SettingsKeys.restoreSettingFromBackup(
                    mutable,
                    "story_tts_end_skip_configs",
                    """{"story-99":{"enabled":true,"skipLastParagraphs":2,"customMarkers":["Mèo Lười"]}}""",
                )
                mutable
            }
            advanceUntilIdle()

            assertTrue(viewModel.state.first().ttsSkipAuthorNoteEnabled)
            val restoredJson = prefsFlow.value[SettingsKeys.STORY_TTS_END_SKIP_CONFIGS].orEmpty()
            val restoredMap =
                com.personal.apptruyen.util.TtsAuthorNoteSkipHelper
                    .parseAllStoryConfigs(restoredJson)
            assertEquals(1, restoredMap.size)
            assertEquals(
                com.personal.apptruyen.util.StoryTtsEndSkipConfig(
                    enabled = true,
                    skipLastParagraphs = 2,
                    customMarkers =
                        kotlinx.collections.immutable.persistentListOf("Mèo Lười"),
                ),
                restoredMap["story-99"],
            )
        }

    @Test
    fun `setTtsVoice calls ttsManager setVoice and persists TTS_VOICE in DataStore`() =
        runTest {
            val prefsFlow =
                kotlinx.coroutines.flow.MutableStateFlow<Preferences>(
                    preferencesOf(),
                )
            every { dataStore.data } returns prefsFlow
            coEvery { dataStore.updateData(any()) } coAnswers {
                val transform = firstArg<suspend (Preferences) -> Preferences>()
                val updated = transform(prefsFlow.value)
                prefsFlow.value = updated
                updated
            }

            viewModel = createViewModel()
            viewModel.setTtsVoice("vi-vn-x-gda-local")
            advanceUntilIdle()

            verify(exactly = 1) { ttsManager.setVoice("vi-vn-x-gda-local") }
            assertEquals("vi-vn-x-gda-local", viewModel.state.first().ttsVoice)
        }

    @Test
    fun `testTtsVolumeDoublePressEnabledToggle defaults to true and persists and restores from backup`() =
        runTest {
            val prefsFlow =
                kotlinx.coroutines.flow.MutableStateFlow<Preferences>(
                    preferencesOf(),
                )
            every { dataStore.data } returns prefsFlow
            coEvery { dataStore.updateData(any()) } coAnswers {
                val transform = firstArg<suspend (Preferences) -> Preferences>()
                val updated = transform(prefsFlow.value)
                prefsFlow.value = updated
                updated
            }

            viewModel = createViewModel()
            advanceUntilIdle()

            // Default is true
            assertTrue(viewModel.state.first().ttsVolumeDoublePressEnabled)

            // Toggle to false
            viewModel.setTtsVolumeDoublePressEnabled(false)
            advanceUntilIdle()

            assertFalse(viewModel.state.first().ttsVolumeDoublePressEnabled)
            assertEquals(false, prefsFlow.value[SettingsKeys.TTS_VOLUME_DOUBLE_PRESS_ENABLED])

            // Restore from backup via SettingsKeys.restoreSettingFromBackup
            dataStore.updateData { current ->
                val mutable = current.toMutablePreferences()
                SettingsKeys.restoreSettingFromBackup(
                    mutable,
                    "tts_volume_double_press_enabled",
                    "true",
                )
                mutable
            }
            advanceUntilIdle()

            assertTrue(viewModel.state.first().ttsVolumeDoublePressEnabled)
        }

    @Test
    fun `TC-01 setSystemTtsEngine persists package, clears stale TTS_VOICE, and reloads voices without starting TtsService`() =
        runTest {
            val prefsFlow =
                kotlinx.coroutines.flow.MutableStateFlow<Preferences>(
                    preferencesOf(SettingsKeys.TTS_VOICE to "old-google-voice"),
                )
            every { dataStore.data } returns prefsFlow
            coEvery { dataStore.updateData(any()) } coAnswers {
                val transform = firstArg<suspend (Preferences) -> Preferences>()
                val updated = transform(prefsFlow.value)
                prefsFlow.value = updated
                updated
            }
            val sherpaVoices =
                listOf(
                    com.personal.apptruyen.tts
                        .TtsVoiceOption("sherpa-vi-1", "Sherpa Việt 1"),
                )
            coEvery {
                systemTtsInspector.getOfflineVietnameseVoices("com.k2fsa.sherpa.onnx.tts.engine")
            } returns sherpaVoices

            viewModel = createViewModel()
            viewModel.setSystemTtsEngine("com.k2fsa.sherpa.onnx.tts.engine")
            advanceUntilIdle()

            val currentState = viewModel.state.first()
            assertEquals("com.k2fsa.sherpa.onnx.tts.engine", currentState.ttsSystemEnginePackage)
            assertEquals("", currentState.ttsVoice)
            assertEquals(sherpaVoices, currentState.systemTtsVoices)
            coVerify(atLeast = 1) {
                systemTtsInspector.getOfflineVietnameseVoices("com.k2fsa.sherpa.onnx.tts.engine")
            }
            verify(exactly = 0) { ttsManager.play() }
        }

    @Test
    fun `TC-03 setTtsCpuThreads clamps to allowed 2 4 6 and setVieNeuVoice isolates TTS_VIENEU_VOICE`() =
        runTest {
            val prefsFlow =
                kotlinx.coroutines.flow.MutableStateFlow<Preferences>(
                    preferencesOf(SettingsKeys.TTS_VOICE to "vi-vn-x-gda-local"),
                )
            every { dataStore.data } returns prefsFlow
            coEvery { dataStore.updateData(any()) } coAnswers {
                val transform = firstArg<suspend (Preferences) -> Preferences>()
                val updated = transform(prefsFlow.value)
                prefsFlow.value = updated
                updated
            }

            viewModel = createViewModel()

            viewModel.setTtsCpuThreads(2)
            advanceUntilIdle()
            assertEquals(2, viewModel.state.first().ttsCpuThreads)

            viewModel.setTtsCpuThreads(6)
            advanceUntilIdle()
            assertEquals(6, viewModel.state.first().ttsCpuThreads)

            viewModel.setTtsCpuThreads(99)
            advanceUntilIdle()
            assertEquals(4, viewModel.state.first().ttsCpuThreads)

            viewModel.setVieNeuVoice("ngoc_huyen_pro")
            advanceUntilIdle()
            verify(exactly = 1) {
                ttsManager.setVoice("ngoc_huyen_pro", com.personal.apptruyen.tts.TtsEngineMode.VIENEU_TURBO)
            }
            assertEquals("ngoc_huyen_pro", viewModel.state.first().ttsVieNeuVoice)
            // System TTS voice stays untouched
            assertEquals("vi-vn-x-gda-local", viewModel.state.first().ttsVoice)
        }

    @Test
    fun `deleteVieNeuModels stops active VieNeu playback, deletes files, and switches mode back to SYSTEM`() =
        runTest {
            val prefsFlow =
                kotlinx.coroutines.flow.MutableStateFlow<Preferences>(
                    preferencesOf(SettingsKeys.TTS_ENGINE_MODE to "vieneu_turbo"),
                )
            every { dataStore.data } returns prefsFlow
            coEvery { dataStore.updateData(any()) } coAnswers {
                val transform = firstArg<suspend (Preferences) -> Preferences>()
                val updated = transform(prefsFlow.value)
                prefsFlow.value = updated
                updated
            }
            every { ttsManager.state } returns
                kotlinx.coroutines.flow.MutableStateFlow(
                    com.personal.apptruyen.tts.TtsService.TtsState(
                        activeEngineMode = com.personal.apptruyen.tts.TtsEngineMode.VIENEU_TURBO,
                    ),
                )

            viewModel = createViewModel()
            viewModel.deleteVieNeuModels()
            advanceUntilIdle()

            verify(exactly = 1) { ttsManager.stop() }
            coVerify(exactly = 1) { vieNeuModelManager.deleteModels() }
            assertEquals(
                com.personal.apptruyen.tts.TtsEngineMode.SYSTEM,
                viewModel.state.first().ttsEngineMode,
            )
        }

    @Test
    fun `fontFamily, lineSpacing, and autoScrollSpeed read from and persist to datastore`() =
        runTest {
            val prefsFlow =
                kotlinx.coroutines.flow.MutableStateFlow<Preferences>(
                    preferencesOf(
                        SettingsKeys.FONT_FAMILY to 2, // BE_VIETNAM_PRO
                        SettingsKeys.LINE_SPACING to 1.8f,
                        SettingsKeys.AUTO_SCROLL_SPEED to 6,
                    ),
                )
            every { dataStore.data } returns prefsFlow
            coEvery { dataStore.updateData(any()) } coAnswers {
                val transform = firstArg<suspend (Preferences) -> Preferences>()
                val updated = transform(prefsFlow.value)
                prefsFlow.value = updated
                updated
            }

            viewModel = createViewModel()
            val initial = viewModel.state.first()
            assertEquals(com.personal.apptruyen.ui.reader.ReaderViewModel.ReaderFontFamily.BE_VIETNAM_PRO, initial.fontFamily)
            assertEquals(1.8f, initial.lineSpacing, 0.01f)
            assertEquals(6, initial.autoScrollSpeed)

            viewModel.setFontFamily(com.personal.apptruyen.ui.reader.ReaderViewModel.ReaderFontFamily.ROBOTO)
            viewModel.setLineSpacing(3.0f) // clamped to 2.2f
            viewModel.setAutoScrollSpeed(15) // clamped to 10
            advanceUntilIdle()

            val updated = viewModel.state.first()
            assertEquals(com.personal.apptruyen.ui.reader.ReaderViewModel.ReaderFontFamily.ROBOTO, updated.fontFamily)
            assertEquals(2.2f, updated.lineSpacing, 0.01f)
            assertEquals(10, updated.autoScrollSpeed)
        }

    @Test
    fun `init calls refreshStatusAsync instead of synchronous refreshStatus`() =
        runTest {
            every { dataStore.data } returns flowOf(preferencesOf())

            viewModel = createViewModel()
            advanceUntilIdle()

            coVerify(exactly = 1) { vieNeuModelManager.refreshStatusAsync() }
            verify(exactly = 0) { vieNeuModelManager.refreshStatus() }
        }
}
