package com.personal.apptruyen.ui.reader

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import com.personal.apptruyen.data.local.SettingsKeys
import com.personal.apptruyen.tts.ISystemTtsInspector
import com.personal.apptruyen.tts.TtsEngineMode
import com.personal.apptruyen.tts.TtsManager
import com.personal.apptruyen.tts.TtsService
import com.personal.apptruyen.tts.TtsVoiceOption
import com.personal.apptruyen.tts.vieneu.IVieNeuModelManager
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber

/**
 * Coordinates TTS playback controls, voice catalog preloading, offline voice prompts,
 * auto-advance observation, and filtered TTS content synchronization for ReaderViewModel.
 */
internal class ReaderTtsController(
    private val ttsManager: TtsManager,
    private val dataStore: DataStore<Preferences>,
    private val systemTtsInspector: ISystemTtsInspector,
    private val vieNeuModelManager: IVieNeuModelManager,
    private val scope: CoroutineScope,
    private val state: MutableStateFlow<ReaderViewModel.ReaderState>,
    private val workDispatcherProvider: () -> CoroutineDispatcher,
    private val onAutoNextChapter: () -> Unit,
    private val onNextChapter: () -> Unit,
    private val onPrevChapter: () -> Unit,
) {
    private var appliedTtsParagraphCount: Int = 0
    private var appliedTtsSkippedInlineIndices: Set<Int> = emptySet()
    private var isReloadingTtsForSeek: Boolean = false
    private var isUserSeekOverrideActive: Boolean = false
    private var hasShownOfflineVoiceDialog: Boolean = false
    private var voiceCatalogJob: Job? = null

    fun ttsPlay() {
        val currentState = state.value
        if (currentState.copyMode || currentState.autoScrollEnabled) {
            state.update {
                it.copy(
                    copyMode = false,
                    autoScrollEnabled = false,
                    snackbarMessage =
                        if (it.copyMode) {
                            "Đã tắt Chế độ Copy để phát giọng đọc"
                        } else {
                            it.snackbarMessage
                        },
                )
            }
        }
        ttsManager.play()
    }

    fun ttsPause() = ttsManager.pause()

    fun ttsStop() = ttsManager.stop()

    fun ttsCycleSpeed() = ttsManager.cycleSpeed()

    fun ttsSetSpeed(speed: Float) {
        ttsManager.setSpeed(speed)
        scope.launch {
            dataStore.edit { it[SettingsKeys.TTS_SPEED] = speed }
        }
    }

    fun ttsSetPitch(pitch: Float) {
        ttsManager.setPitch(pitch)
        scope.launch {
            dataStore.edit { it[SettingsKeys.TTS_PITCH] = pitch }
        }
    }

    fun ttsSeekAndPlay(index: Int) {
        val currentState = state.value
        if (currentState.copyMode || currentState.autoScrollEnabled) {
            state.update {
                it.copy(
                    copyMode = false,
                    autoScrollEnabled = false,
                    snackbarMessage =
                        if (it.copyMode) {
                            "Đã tắt Chế độ Copy để phát giọng đọc"
                        } else {
                            it.snackbarMessage
                        },
                )
            }
        }
        if (index in currentState.paragraphs.indices &&
            appliedTtsParagraphCount > 0 &&
            index >= appliedTtsParagraphCount
        ) {
            isReloadingTtsForSeek = ttsManager.state.value.isPlaying
            isUserSeekOverrideActive = true
            appliedTtsParagraphCount = currentState.paragraphs.size
            appliedTtsSkippedInlineIndices = emptySet()
            state.update { it.copy(ttsSkippedParagraphCount = 0) }
            ttsManager.setContent(currentState.content, currentState.chapterTitle)
        } else if (index in appliedTtsSkippedInlineIndices) {
            appliedTtsSkippedInlineIndices = appliedTtsSkippedInlineIndices - index
            state.update {
                it.copy(ttsSkippedParagraphCount = (it.ttsSkippedParagraphCount - 1).coerceAtLeast(0))
            }
        }
        ttsManager.seekAndPlay(index)
    }

    fun setTtsVoice(voiceName: String) {
        val ttsState = ttsManager.state.value
        val effectiveMode =
            if (ttsState.isInitialized) {
                ttsState.activeEngineMode
            } else {
                state.value.ttsEngineMode
            }
        if (effectiveMode == TtsEngineMode.VIENEU_TURBO) {
            val safeVoice = SettingsKeys.sanitizeVieNeuVoiceId(voiceName)
            state.update { it.copy(selectedVieNeuVoiceId = safeVoice) }
            ttsManager.setVoice(safeVoice, TtsEngineMode.VIENEU_TURBO)
            scope.launch {
                dataStore.edit { it[SettingsKeys.TTS_VIENEU_VOICE] = safeVoice }
            }
        } else {
            state.update { it.copy(selectedVoiceName = voiceName) }
            ttsManager.setVoice(voiceName)
            scope.launch {
                dataStore.edit { it[SettingsKeys.TTS_VOICE] = voiceName }
            }
        }
    }

    fun observeTtsVoiceSettings() {
        scope.launch {
            dataStore.data
                .map { prefs ->
                    Triple(
                        TtsEngineMode.fromStorage(prefs[SettingsKeys.TTS_ENGINE_MODE]),
                        prefs[SettingsKeys.TTS_VOICE] ?: "",
                        SettingsKeys.sanitizeVieNeuVoiceId(prefs[SettingsKeys.TTS_VIENEU_VOICE]),
                    )
                }.distinctUntilChanged()
                .collect { (mode, systemVoice, vieNeuVoice) ->
                    state.update {
                        it.copy(
                            ttsEngineMode = mode,
                            selectedVoiceName = systemVoice,
                            selectedVieNeuVoiceId = vieNeuVoice,
                        )
                    }
                    loadTtsVoiceCatalog()
                }
        }
    }

    fun loadTtsVoiceCatalog() {
        voiceCatalogJob?.cancel()
        voiceCatalogJob =
            scope.launch {
                try {
                    val prefs = dataStore.data.first()
                    val effectiveMode =
                        if (ttsManager.state.value.isInitialized) {
                            ttsManager.state.value.activeEngineMode
                        } else {
                            TtsEngineMode.fromStorage(prefs[SettingsKeys.TTS_ENGINE_MODE])
                        }
                    val systemEnginePkg =
                        SettingsKeys.sanitizeSystemTtsEngine(prefs[SettingsKeys.TTS_SYSTEM_ENGINE])
                    val dispatcher = workDispatcherProvider()
                    val canVieNeu =
                        withContext(dispatcher) {
                            vieNeuModelManager.refreshStatus()
                            vieNeuModelManager.isModelReady() && vieNeuModelManager.isNativeG2pAvailable()
                        }
                    val options =
                        if (effectiveMode == TtsEngineMode.VIENEU_TURBO) {
                            vieNeuModelManager.availableVoices.value
                                .map { entry -> TtsVoiceOption(id = entry.id, label = entry.displayLabel()) }
                                .toImmutableList()
                        } else {
                            withContext(dispatcher) {
                                systemTtsInspector.getOfflineVietnameseVoices(systemEnginePkg)
                            }.toImmutableList()
                        }
                    state.update {
                        it.copy(
                            catalogVoiceOptions = options,
                            canSwitchToVieNeu = canVieNeu,
                        )
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Timber.tag("ReaderVM").w(e, "Failed to preload TTS voice catalog")
                }
            }
    }

    fun dismissOfflineVoiceDialog() {
        state.update { it.copy(isOfflineVoiceDialogVisible = false) }
    }

    fun switchToVieNeuFromDialog() {
        scope.launch {
            val ready =
                try {
                    withContext(workDispatcherProvider()) {
                        vieNeuModelManager.isModelReady() && vieNeuModelManager.isNativeG2pAvailable()
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Timber.tag("ReaderVM").w(e, "Failed checking VieNeu readiness")
                    false
                }
            if (ready) {
                dataStore.edit { it[SettingsKeys.TTS_ENGINE_MODE] = TtsEngineMode.VIENEU_TURBO.storageValue }
                state.update {
                    it.copy(
                        isOfflineVoiceDialogVisible = false,
                        ttsEngineMode = TtsEngineMode.VIENEU_TURBO,
                        snackbarMessage = "Đã chuyển sang giọng đọc VieNeu AI (Offline)",
                    )
                }
                loadTtsVoiceCatalog()
            } else {
                state.update { it.copy(isOfflineVoiceDialogVisible = false) }
            }
        }
    }

    fun observeTtsForAutoAdvance() {
        scope.launch {
            var prevPlaying = false

            ttsManager.state.collect { ttsState ->
                // Detect: was playing -> stopped -> at last paragraph = chapter finished
                val atLastParagraph =
                    ttsState.totalParagraphs > 0 &&
                        ttsState.currentParagraph >= ttsState.totalParagraphs - 1
                val justStopped = prevPlaying && !ttsState.isPlaying && !ttsState.isPaused

                if (ttsState.isInitialized &&
                    ttsState.activeEngineMode == TtsEngineMode.SYSTEM &&
                    !ttsState.hasVietnameseVoice &&
                    !hasShownOfflineVoiceDialog
                ) {
                    hasShownOfflineVoiceDialog = true
                    state.update { it.copy(isOfflineVoiceDialogVisible = true) }
                    loadTtsVoiceCatalog()
                }
                if (justStopped && atLastParagraph && !isReloadingTtsForSeek) {
                    onAutoNextChapter()
                }
                if (justStopped || (ttsState.isPlaying && ttsState.totalParagraphs >= appliedTtsParagraphCount)) {
                    isReloadingTtsForSeek = false
                }

                prevPlaying = ttsState.isPlaying
            }
        }
    }

    fun observeSkipEvents() {
        scope.launch {
            ttsManager.skipEvent.collect { event ->
                when (event) {
                    TtsService.ChapterSkipEvent.NEXT -> {
                        ttsManager.consumeSkipEvent()
                        onNextChapter()
                    }
                    TtsService.ChapterSkipEvent.PREV -> {
                        ttsManager.consumeSkipEvent()
                        onPrevChapter()
                    }
                    TtsService.ChapterSkipEvent.NONE -> { /* no-op */ }
                }
            }
        }
    }

    fun resetUserSeekOverride() {
        isUserSeekOverrideActive = false
    }

    fun prepareForChapterNavigation(): Pair<Boolean, Boolean> {
        val wasPlaying = ttsManager.state.value.isPlaying
        val wasPaused = ttsManager.state.value.isPaused
        // Use pause() when active to keep foreground service alive (Android 12+)
        if (wasPlaying || wasPaused) ttsManager.pause() else ttsManager.stop()
        return wasPlaying to wasPaused
    }

    fun applyLoadedChapterMetadata(processedChapter: ProcessedChapterData) {
        isUserSeekOverrideActive = false
        appliedTtsParagraphCount = processedChapter.ttsParagraphCount
        appliedTtsSkippedInlineIndices = processedChapter.ttsSkippedInlineIndices
    }

    fun syncLoadedChapterContent(
        processedChapter: ProcessedChapterData,
        title: String,
        autoPlay: Boolean,
        pausedTts: Boolean,
    ) {
        isReloadingTtsForSeek = false
        if (autoPlay) {
            // Auto-advance: don't stop foreground service to avoid
            // Android 12+ startForeground restriction from background
            ttsManager.setContentForAutoAdvance(processedChapter.ttsContent, title)
        } else if (pausedTts) {
            ttsManager.setContentPaused(processedChapter.ttsContent, title)
        } else {
            ttsManager.setContent(processedChapter.ttsContent, title)
        }
        if (appliedTtsSkippedInlineIndices.isNotEmpty()) {
            ttsManager.setSkippedParagraphIndices(appliedTtsSkippedInlineIndices)
        }
        if (autoPlay) {
            ttsManager.play()
        }
    }

    fun applyReprocessedChapterState(
        processedChapter: ProcessedChapterData,
        currentScrollPosition: Int,
        hasPreviousParagraphs: Boolean,
    ): ReprocessTtsSyncState {
        val isTtsIdle = !ttsManager.state.value.isPlaying && !ttsManager.state.value.isPaused
        if (isTtsIdle) {
            isUserSeekOverrideActive = false
        }
        val wasFullContent = !isTtsIdle && isUserSeekOverrideActive && hasPreviousParagraphs
        appliedTtsParagraphCount =
            if (isTtsIdle || !wasFullContent) {
                processedChapter.ttsParagraphCount
            } else {
                processedChapter.paragraphs.size
            }
        val effectiveSkippedCount =
            if (wasFullContent) 0 else processedChapter.ttsSkippedParagraphCount
        val effectiveSkippedInlineIndices =
            if (wasFullContent) emptySet() else processedChapter.ttsSkippedInlineIndices
        appliedTtsSkippedInlineIndices = effectiveSkippedInlineIndices
        state.update {
            it.copy(
                content = processedChapter.content,
                paragraphs = processedChapter.paragraphs,
                initialScrollIndex = currentScrollPosition,
                ttsSkippedParagraphCount = effectiveSkippedCount,
            )
        }
        return ReprocessTtsSyncState(
            isTtsIdle = isTtsIdle,
            wasFullContent = wasFullContent,
            effectiveSkippedInlineIndices = effectiveSkippedInlineIndices,
        )
    }

    fun pushReprocessedContent(
        processedChapter: ProcessedChapterData,
        chapterTitle: String,
        syncState: ReprocessTtsSyncState,
    ) {
        if (syncState.isTtsIdle) {
            ttsManager.setContent(processedChapter.ttsContent, chapterTitle)
            if (syncState.effectiveSkippedInlineIndices.isNotEmpty()) {
                ttsManager.setSkippedParagraphIndices(syncState.effectiveSkippedInlineIndices)
            }
        } else {
            val textToLoad =
                if (syncState.wasFullContent) processedChapter.content else processedChapter.ttsContent
            val currentParagraph = ttsManager.state.value.currentParagraph
            val maxIdx = (appliedTtsParagraphCount - 1).coerceAtLeast(0)
            val targetParagraph = currentParagraph.coerceIn(0, maxIdx)
            if (syncState.effectiveSkippedInlineIndices.isEmpty()) {
                ttsManager.updateContentPreservingState(
                    textToLoad,
                    chapterTitle,
                    targetParagraph,
                )
            } else {
                ttsManager.updateContentPreservingState(
                    textToLoad,
                    chapterTitle,
                    targetParagraph,
                    syncState.effectiveSkippedInlineIndices,
                )
            }
        }
    }

    internal data class ReprocessTtsSyncState(
        val isTtsIdle: Boolean,
        val wasFullContent: Boolean,
        val effectiveSkippedInlineIndices: Set<Int>,
    )
}
