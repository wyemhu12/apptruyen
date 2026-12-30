package com.personal.apptruyen.ui.settings

import android.content.Context
import android.net.Uri
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.personal.apptruyen.data.local.SettingsKeys
import com.personal.apptruyen.data.local.SourceIds
import com.personal.apptruyen.data.local.healCorruptedIntPreferences
import com.personal.apptruyen.data.repository.BackupRepository
import com.personal.apptruyen.data.repository.ISourceAuthRepository
import com.personal.apptruyen.tts.ISystemTtsInspector
import com.personal.apptruyen.tts.SystemTtsEngineInfo
import com.personal.apptruyen.tts.TtsEngineMode
import com.personal.apptruyen.tts.TtsManager
import com.personal.apptruyen.tts.TtsService
import com.personal.apptruyen.tts.TtsVoiceOption
import com.personal.apptruyen.tts.vieneu.IVieNeuModelManager
import com.personal.apptruyen.ui.reader.ReaderViewModel
import com.personal.apptruyen.util.CrashHandler
import com.personal.apptruyen.util.TextReplacementHelper
import com.personal.apptruyen.util.TextReplacementItem
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel
    @Inject
    constructor(
        private val dataStore: DataStore<Preferences>,
        private val backupRepository: BackupRepository,
        private val authRepository: ISourceAuthRepository,
        private val ttsManager: TtsManager,
        private val systemTtsInspector: ISystemTtsInspector,
        private val vieNeuModelManager: IVieNeuModelManager,
    ) : ViewModel() {
        val ttsState: StateFlow<TtsService.TtsState> = ttsManager.state

        companion object {
            /** Tất cả nguồn đang hoạt động. Key phải khớp với StorySource.sourceId */
            val ALL_SOURCES = SourceIds.ALL_ACTIVE_SOURCES
            val SOURCE_LABELS = SourceIds.SOURCE_LABELS
        }

        private val isWikidichLoggedInFlow = MutableStateFlow(false)
        private val installedEnginesFlow = MutableStateFlow<ImmutableList<SystemTtsEngineInfo>>(persistentListOf())
        private val systemVoicesFlow = MutableStateFlow<ImmutableList<TtsVoiceOption>>(persistentListOf())
        private val isLoadingSystemVoicesFlow = MutableStateFlow(false)
        private var voiceProbeJob: Job? = null

        private data class TtsUiCatalogSnapshot(
            val engines: ImmutableList<SystemTtsEngineInfo>,
            val systemVoices: ImmutableList<TtsVoiceOption>,
            val isLoadingVoices: Boolean,
        )

        private val ttsCatalogFlow =
            combine(installedEnginesFlow, systemVoicesFlow, isLoadingSystemVoicesFlow) { engines, voices, loading ->
                TtsUiCatalogSnapshot(engines, voices, loading)
            }

        val state: StateFlow<SettingsState> =
            combine(
                dataStore.data,
                isWikidichLoggedInFlow,
                ttsCatalogFlow,
                vieNeuModelManager.state,
                vieNeuModelManager.availableVoices,
            ) { prefs, isWikidichLoggedIn, ttsCatalog, modelState, vieNeuVoices ->
                buildSettingsState(
                    prefs = prefs,
                    isWikidichLoggedIn = isWikidichLoggedIn,
                    installedEngines = ttsCatalog.engines,
                    systemVoices = ttsCatalog.systemVoices,
                    isLoadingSystemVoices = ttsCatalog.isLoadingVoices,
                    vieNeuModelState = modelState,
                    vieNeuVoices = vieNeuVoices,
                    isNativeSeaG2pAvailable = vieNeuModelManager.isNativeG2pAvailable(),
                )
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), SettingsState())

        init {
            viewModelScope.launch {
                try {
                    dataStore.healCorruptedIntPreferences()
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    Timber.w(e, "Failed to heal corrupted Int preferences")
                }
            }
            checkAuthStatus()
            viewModelScope.launch {
                authRepository.getAuthState(SourceIds.WIKIDICH).collect { loggedIn ->
                    isWikidichLoggedInFlow.value = loggedIn
                }
            }
            loadInstalledSystemEngines()
            viewModelScope.launch {
                vieNeuModelManager.refreshStatusAsync()
            }
            viewModelScope.launch {
                dataStore.data
                    .map { SettingsKeys.sanitizeSystemTtsEngine(it[SettingsKeys.TTS_SYSTEM_ENGINE]) }
                    .distinctUntilChanged()
                    .collect { pkg -> probeSystemVoicesForEngine(pkg) }
            }
        }

        fun checkAuthStatus() {
            viewModelScope.launch {
                isWikidichLoggedInFlow.value = authRepository.isLoggedIn(SourceIds.WIKIDICH)
            }
        }

        fun refreshSystemTtsCatalog() {
            loadInstalledSystemEngines()
            probeSystemVoicesForEngine(state.value.ttsSystemEnginePackage)
        }

        private fun loadInstalledSystemEngines() {
            viewModelScope.launch(Dispatchers.IO) {
                val engines =
                    try {
                        systemTtsInspector.getInstalledEngines().toImmutableList()
                    } catch (e: Exception) {
                        if (e is CancellationException) throw e
                        Timber.w(e, "Failed loading installed System TTS engines")
                        persistentListOf()
                    }
                installedEnginesFlow.value = engines
            }
        }

        private fun probeSystemVoicesForEngine(enginePackage: String) {
            voiceProbeJob?.cancel()
            voiceProbeJob =
                viewModelScope.launch {
                    isLoadingSystemVoicesFlow.value = true
                    try {
                        systemVoicesFlow.value =
                            systemTtsInspector.getOfflineVietnameseVoices(enginePackage).toImmutableList()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Timber.w(e, "Failed probing system TTS voices for package=%s", enginePackage)
                        systemVoicesFlow.value = persistentListOf()
                    } finally {
                        isLoadingSystemVoicesFlow.value = false
                    }
                }
        }

        private fun editPrefs(block: (MutablePreferences) -> Unit) {
            viewModelScope.launch { dataStore.edit(block) }
        }

        fun setTtsSpeed(speed: Float) = editPrefs { it[SettingsKeys.TTS_SPEED] = speed }

        fun setTtsPitch(pitch: Float) = editPrefs { it[SettingsKeys.TTS_PITCH] = pitch }

        fun setTtsVoice(voice: String) {
            ttsManager.setVoice(voice)
            editPrefs { it[SettingsKeys.TTS_VOICE] = voice }
        }

        fun setTtsEngineMode(mode: TtsEngineMode) = editPrefs { it[SettingsKeys.TTS_ENGINE_MODE] = mode.storageValue }

        fun setSystemTtsEngine(packageName: String) {
            val safePackage = SettingsKeys.sanitizeSystemTtsEngine(packageName)
            editPrefs { prefs ->
                prefs[SettingsKeys.TTS_SYSTEM_ENGINE] = safePackage
                prefs[SettingsKeys.TTS_VOICE] = ""
            }
            probeSystemVoicesForEngine(safePackage)
        }

        fun setVieNeuVoice(voiceId: String) {
            val safe = SettingsKeys.sanitizeVieNeuVoiceId(voiceId)
            ttsManager.setVoice(safe, TtsEngineMode.VIENEU_TURBO)
            editPrefs { it[SettingsKeys.TTS_VIENEU_VOICE] = safe }
        }

        fun setTtsCpuThreads(threads: Int) {
            val safe = SettingsKeys.sanitizeCpuThreads(threads)
            editPrefs { it[SettingsKeys.TTS_CPU_THREADS] = safe }
        }

        fun startVieNeuModelDownload() = vieNeuModelManager.startDownload()

        fun cancelVieNeuModelDownload() = vieNeuModelManager.cancelDownload()

        fun deleteVieNeuModels() {
            viewModelScope.launch {
                if (ttsManager.state.value.activeEngineMode == TtsEngineMode.VIENEU_TURBO) {
                    ttsManager.stop()
                }
                vieNeuModelManager.deleteModels()
                dataStore.edit { it[SettingsKeys.TTS_ENGINE_MODE] = TtsEngineMode.SYSTEM.storageValue }
            }
        }

        fun setTtsSkipAuthorNoteEnabled(enabled: Boolean) = editPrefs { it[SettingsKeys.TTS_SKIP_AUTHOR_NOTE_ENABLED] = enabled }

        fun setTtsVolumeDoublePressEnabled(enabled: Boolean) = editPrefs { it[SettingsKeys.TTS_VOLUME_DOUBLE_PRESS_ENABLED] = enabled }

        fun setFontSize(size: Float) = editPrefs { it[SettingsKeys.FONT_SIZE] = size }

        fun setFontFamily(family: ReaderViewModel.ReaderFontFamily) = editPrefs { it[SettingsKeys.FONT_FAMILY] = family.ordinal }

        fun setLineSpacing(spacing: Float) = editPrefs { it[SettingsKeys.LINE_SPACING] = spacing.coerceIn(1.2f, 2.2f) }

        fun setAutoScrollSpeed(speed: Int) = editPrefs { it[SettingsKeys.AUTO_SCROLL_SPEED] = speed.coerceIn(1, 10) }

        fun setTheme(theme: ReaderThemeOption) = editPrefs { it[SettingsKeys.THEME] = theme.value }

        fun setAppThemeMode(mode: AppThemeMode) = editPrefs { it[SettingsKeys.APP_THEME_MODE] = mode.value }

        fun setDynamicColor(enabled: Boolean) = editPrefs { it[SettingsKeys.DYNAMIC_COLOR] = enabled }

        fun setTextReplacement(enabled: Boolean) = editPrefs { it[SettingsKeys.TEXT_REPLACEMENT_ENABLED] = enabled }

        fun setAutoFormat(enabled: Boolean) = editPrefs { it[SettingsKeys.AUTO_FORMAT_ENABLED] = enabled }

        fun setPokemonLookupEnabled(enabled: Boolean) = editPrefs { it[SettingsKeys.POKEMON_LOOKUP_ENABLED] = enabled }

        fun addCustomReplacement(
            from: String,
            to: String,
            caseSensitive: Boolean = false,
        ) {
            if (from.isBlank()) return
            editPrefs { prefs ->
                val current = TextReplacementHelper.parseReplacementItems(prefs[SettingsKeys.CUSTOM_REPLACEMENTS]).toMutableList()
                current.add(TextReplacementItem(from = from, to = to, caseSensitive = caseSensitive))
                prefs[SettingsKeys.CUSTOM_REPLACEMENTS] = TextReplacementHelper.serializeReplacementItems(current)
            }
        }

        fun updateCustomReplacement(
            index: Int,
            from: String,
            to: String,
            caseSensitive: Boolean,
            expected: TextReplacementItem? = null,
        ) {
            if (from.isBlank()) return
            editPrefs { prefs ->
                val current = TextReplacementHelper.parseReplacementItems(prefs[SettingsKeys.CUSTOM_REPLACEMENTS]).toMutableList()
                if (index in current.indices && (expected == null || current[index] == expected)) {
                    current[index] = TextReplacementItem(from = from, to = to, caseSensitive = caseSensitive)
                    prefs[SettingsKeys.CUSTOM_REPLACEMENTS] = TextReplacementHelper.serializeReplacementItems(current)
                }
            }
        }

        fun removeCustomReplacement(
            index: Int,
            expected: TextReplacementItem? = null,
        ) {
            editPrefs { prefs ->
                val current = TextReplacementHelper.parseReplacementItems(prefs[SettingsKeys.CUSTOM_REPLACEMENTS]).toMutableList()
                if (index in current.indices && (expected == null || current[index] == expected)) {
                    current.removeAt(index)
                    prefs[SettingsKeys.CUSTOM_REPLACEMENTS] = TextReplacementHelper.serializeReplacementItems(current)
                }
            }
        }

        fun selectSource(sourceId: String) {
            if (sourceId !in ALL_SOURCES) return
            editPrefs { prefs ->
                prefs[SettingsKeys.ENABLED_SOURCES] = sourceId
                prefs[SettingsKeys.IS_WIKIDICH_MIGRATED] = true
            }
        }

        fun toggleSource(sourceId: String) = selectSource(sourceId)

        fun setPrefetchChapters(count: Int) = editPrefs { it[SettingsKeys.PREFETCH_CHAPTERS] = count }

        // ── Backup / Restore ──

        private val _backupState = MutableStateFlow<BackupState>(BackupState.Idle)
        val backupState: StateFlow<BackupState> = _backupState.asStateFlow()

        private val _backupProgressText = MutableStateFlow("")
        val backupProgressText: StateFlow<String> = _backupProgressText.asStateFlow()

        internal fun mapBackupErrorMessage(
            isExport: Boolean,
            error: Throwable,
        ): String = resolveBackupErrorMessage(isExport = isExport, error = error)

        fun exportBackup(
            uri: Uri,
            context: Context,
        ) {
            viewModelScope.launch(Dispatchers.IO) {
                _backupState.value = BackupState.Exporting
                try {
                    val outputStream =
                        context.contentResolver.openOutputStream(uri)
                            ?: throw IllegalStateException("Không thể mở file để ghi")
                    outputStream.use { stream ->
                        backupRepository.exportBackup(stream) { progress -> _backupProgressText.value = progress }
                    }
                    _backupState.value = BackupState.Success("Sao lưu thành công!")
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    Timber.e(e, "Export backup failed")
                    _backupState.value = BackupState.Error(mapBackupErrorMessage(isExport = true, error = e))
                }
            }
        }

        fun importBackup(
            uri: Uri,
            context: Context,
        ) {
            viewModelScope.launch(Dispatchers.IO) {
                _backupState.value = BackupState.Importing
                try {
                    val inputStream =
                        context.contentResolver.openInputStream(uri)
                            ?: throw IllegalStateException("Không thể mở file backup")
                    inputStream.use { stream ->
                        backupRepository.importBackup(stream) { progress -> _backupProgressText.value = progress }
                    }
                    _backupState.value = BackupState.Success("Khôi phục thành công!")
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    Timber.e(e, "Import backup failed")
                    _backupState.value = BackupState.Error(mapBackupErrorMessage(isExport = false, error = e))
                }
            }
        }

        fun resetBackupState() {
            _backupState.value = BackupState.Idle
            _backupProgressText.value = ""
        }

        // ── Crash Logs ──

        private val _crashLogs = MutableStateFlow<List<CrashHandler.CrashLog>>(emptyList())
        val crashLogs: StateFlow<List<CrashHandler.CrashLog>> = _crashLogs.asStateFlow()

        fun loadCrashLogs(context: Context) {
            val appContext = context.applicationContext
            viewModelScope.launch {
                try {
                    _crashLogs.value = withContext(Dispatchers.IO) { CrashHandler.getCrashLogs(appContext) }
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    Timber.e(e, "Failed to load crash logs")
                }
            }
        }

        fun clearCrashLogs(context: Context) {
            val appContext = context.applicationContext
            viewModelScope.launch {
                try {
                    withContext(Dispatchers.IO) { CrashHandler.clearCrashLogs(appContext) }
                    _crashLogs.value = emptyList()
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    Timber.e(e, "Failed to clear crash logs")
                }
            }
        }
    }
