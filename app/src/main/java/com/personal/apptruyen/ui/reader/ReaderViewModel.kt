package com.personal.apptruyen.ui.reader

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.personal.apptruyen.data.local.SettingsKeys
import com.personal.apptruyen.data.local.getIntSafe
import com.personal.apptruyen.data.local.healCorruptedIntPreferences
import com.personal.apptruyen.data.model.Chapter
import com.personal.apptruyen.data.model.ChapterContentResult
import com.personal.apptruyen.data.model.PokemonMatchRange
import com.personal.apptruyen.data.model.PokemonSelection
import com.personal.apptruyen.data.model.ReadingProgress
import com.personal.apptruyen.data.remote.ScraperException
import com.personal.apptruyen.data.repository.IPokemonRepository
import com.personal.apptruyen.data.repository.IReadingProgressRepository
import com.personal.apptruyen.data.repository.IStoryRepository
import com.personal.apptruyen.data.repository.ITextReplacementRepository
import com.personal.apptruyen.data.repository.ReadingStatsRepository
import com.personal.apptruyen.di.ApplicationScope
import com.personal.apptruyen.tts.TtsEngineMode
import com.personal.apptruyen.tts.TtsManager
import com.personal.apptruyen.tts.TtsService
import com.personal.apptruyen.ui.navigation.NavigationUtils
import com.personal.apptruyen.util.StoryTtsEndSkipConfig
import com.personal.apptruyen.util.TextReplacementHelper
import com.personal.apptruyen.util.TextReplacementItem
import com.personal.apptruyen.util.TtsAuthorNoteSkipHelper
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.ImmutableMap
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.collections.immutable.toImmutableMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import timber.log.Timber
import javax.inject.Inject

/**
 * MVI Intent — tất cả user actions đi qua đây.
 */
sealed interface ReaderIntent {
    // Navigation
    object RetryLoad : ReaderIntent

    object NextChapter : ReaderIntent

    object PrevChapter : ReaderIntent

    object LoadNextOnScroll : ReaderIntent

    object LoadPrevOnScroll : ReaderIntent

    data class NavigateToChapter(
        val chapter: com.personal.apptruyen.data.model.Chapter,
    ) : ReaderIntent

    // Settings
    data class SetFontSize(
        val size: Float,
    ) : ReaderIntent

    data class SetLineSpacing(
        val spacing: Float,
    ) : ReaderIntent

    data class SetReaderTheme(
        val theme: com.personal.apptruyen.ui.reader.ReaderViewModel.ReaderTheme,
    ) : ReaderIntent

    data class SetFontFamily(
        val family: com.personal.apptruyen.ui.reader.ReaderViewModel.ReaderFontFamily,
    ) : ReaderIntent

    data class SetTtsVoice(
        val voiceName: String,
    ) : ReaderIntent

    // UI toggles
    object ToggleSettings : ReaderIntent

    object ToggleBars : ReaderIntent

    object ToggleChapterList : ReaderIntent

    object ToggleCopyMode : ReaderIntent

    // Text replacement & format
    object ToggleTextReplacement : ReaderIntent

    object ToggleAutoFormat : ReaderIntent

    object ToggleStoryReplacements : ReaderIntent

    data class AddStoryReplacement(
        val from: String,
        val to: String,
        val caseSensitive: Boolean = false,
    ) : ReaderIntent

    data class UpdateStoryReplacement(
        val index: Int,
        val from: String,
        val to: String,
        val caseSensitive: Boolean,
        val expected: TextReplacementItem? = null,
    ) : ReaderIntent

    data class RemoveStoryReplacement(
        val index: Int,
        val expected: TextReplacementItem? = null,
    ) : ReaderIntent

    data class SendReplacementToGlobal(
        val from: String,
        val to: String,
        val caseSensitive: Boolean = false,
    ) : ReaderIntent

    // Scroll
    data class SaveScrollPosition(
        val position: Int,
        val chapterNumber: Int = -1,
    ) : ReaderIntent

    // Auto-scroll
    object ToggleAutoScroll : ReaderIntent

    data class SetAutoScrollSpeed(
        val speed: Int,
    ) : ReaderIntent

    // Pokemon lookup
    object TogglePokemonLookup : ReaderIntent

    data class SelectPokemon(
        val match: PokemonMatchRange,
    ) : ReaderIntent

    object DismissPokemonDialog : ReaderIntent

    // TTS Author Note Skip (Hướng 1 + Hướng 2)
    object ToggleTtsSkipAuthorNote : ReaderIntent

    object ToggleStoryTtsEndSkip : ReaderIntent

    data class SetStoryTtsSkipLastParagraphs(
        val count: Int,
    ) : ReaderIntent

    data class AddStoryTtsCustomMarker(
        val marker: String,
    ) : ReaderIntent

    data class RemoveStoryTtsCustomMarker(
        val marker: String,
    ) : ReaderIntent

    // Lifecycle & UI feedback
    object OnReaderResumed : ReaderIntent

    object OnReaderPaused : ReaderIntent

    object ClearSnackbar : ReaderIntent
}

@HiltViewModel
class ReaderViewModel
    @Inject
    constructor(
        savedStateHandle: SavedStateHandle,
        private val repository: IStoryRepository,
        private val textReplacementRepository: ITextReplacementRepository,
        private val readingProgressRepository: IReadingProgressRepository,
        private val readingStatsRepository: ReadingStatsRepository,
        private val pokemonRepository: IPokemonRepository,
        private val ttsManager: TtsManager,
        private val dataStore: DataStore<Preferences>,
        @ApplicationScope private val appScope: kotlinx.coroutines.CoroutineScope,
    ) : ViewModel() {

        private val storyId: String = NavigationUtils.decodeRouteParam(savedStateHandle["storyId"] ?: "")
        private val chapterNumber: Int = savedStateHandle["chapterNumber"] ?: 1
        private val chapterUrl: String = NavigationUtils.decodeUrl(savedStateHandle["chapterUrl"] ?: "")

        // ── TTS public API (decoupled from TtsManager) ──
        val ttsState: StateFlow<TtsService.TtsState> = ttsManager.state
        val ttsSkipEvent: StateFlow<TtsService.ChapterSkipEvent> = ttsManager.skipEvent

        fun ttsPlay() = ttsManager.play()

        fun ttsPause() = ttsManager.pause()

        fun ttsStop() = ttsManager.stop()

        fun ttsCycleSpeed() = ttsManager.cycleSpeed()

        fun ttsSetSpeed(speed: Float) {
            ttsManager.setSpeed(speed)
            viewModelScope.launch {
                dataStore.edit { it[SettingsKeys.TTS_SPEED] = speed }
            }
        }

        fun ttsSetPitch(pitch: Float) {
            ttsManager.setPitch(pitch)
            viewModelScope.launch {
                dataStore.edit { it[SettingsKeys.TTS_PITCH] = pitch }
            }
        }

        fun ttsSeekAndPlay(index: Int) {
            val currentState = _state.value
            if (index in currentState.paragraphs.indices &&
                appliedTtsParagraphCount > 0 &&
                index >= appliedTtsParagraphCount
            ) {
                isReloadingTtsForSeek = ttsManager.state.value.isPlaying
                isUserSeekOverrideActive = true
                appliedTtsParagraphCount = currentState.paragraphs.size
                appliedTtsSkippedInlineIndices = emptySet()
                _state.update { it.copy(ttsSkippedParagraphCount = 0) }
                ttsManager.setContent(currentState.content, currentState.chapterTitle)
            } else if (index in appliedTtsSkippedInlineIndices) {
                appliedTtsSkippedInlineIndices = appliedTtsSkippedInlineIndices - index
                _state.update {
                    it.copy(ttsSkippedParagraphCount = (it.ttsSkippedParagraphCount - 1).coerceAtLeast(0))
                }
            }
            ttsManager.seekAndPlay(index)
        }

        private data class ProcessedChapterData(
            val content: String,
            val paragraphs: ImmutableList<String>,
            val ttsContent: String,
            val ttsParagraphCount: Int,
            val ttsSkippedParagraphCount: Int,
            val ttsSkippedInlineIndices: Set<Int> = emptySet(),
        )

        data class ReaderState(
            val chapterTitle: String = "",
            val content: String = "",
            val paragraphs: ImmutableList<String> = persistentListOf(),
            val isLoading: Boolean = true,
            val error: String? = null,
            val currentChapterNumber: Int = 1,
            val initialScrollIndex: Int = 0,
            val fontSize: Float = 18f,
            val readerTheme: ReaderTheme = ReaderTheme.LIGHT,
            val showSettings: Boolean = false,
            val isLoadingNextChapter: Boolean = false,
            val isLoadingPrevChapter: Boolean = false,
            val hasNextChapter: Boolean = true,
            val hasPrevChapter: Boolean = false,
            val totalChapters: Int = 0,
            val scrollToEnd: Boolean = false,
            val areBarsVisible: Boolean = true,
            val showChapterList: Boolean = false,
            val chapterList: ImmutableList<Chapter> = persistentListOf(),
            val copyMode: Boolean = false,
            val textReplacementEnabled: Boolean = true,
            val autoFormatEnabled: Boolean = true,
            val lineSpacing: Float = 1.6f,
            val fontFamily: ReaderFontFamily = ReaderFontFamily.NOTO_SERIF,
            // Per-story text replacement
            val storyReplacementsEnabled: Boolean = false,
            val storyReplacements: ImmutableList<TextReplacementItem> = persistentListOf(),
            // Auto-scroll
            val autoScrollEnabled: Boolean = false,
            val autoScrollSpeed: Int = 3, // 1-10
            // Pokemon lookup
            val pokemonLookupEnabled: Boolean = true,
            val paragraphPokemonMatches: ImmutableMap<Int, ImmutableList<PokemonMatchRange>> = persistentMapOf(),
            val selectedPokemon: PokemonSelection? = null,
            // TTS Author Note Skip (Hướng 1 + Hướng 2)
            val ttsSkipAuthorNoteEnabled: Boolean = true,
            val storyTtsEndSkipConfig: StoryTtsEndSkipConfig = StoryTtsEndSkipConfig(),
            val ttsSkippedParagraphCount: Int = 0,
            val ttsEngineMode: TtsEngineMode = TtsEngineMode.SYSTEM,
            val selectedVoiceName: String = "",
            val selectedVieNeuVoiceId: String = SettingsKeys.DEFAULT_VIENEU_VOICE,
            val snackbarMessage: String? = null,
        )

        enum class ReaderTheme { LIGHT, DARK, SEPIA }

        enum class ReaderFontFamily(
            val label: String,
        ) {
            NOTO_SERIF("Noto Serif"),
            ROBOTO("Roboto"),
            BE_VIETNAM_PRO("Be Vietnam Pro"),
            SYSTEM("Mặc định"),
        }

        private val _state = MutableStateFlow(ReaderState(currentChapterNumber = chapterNumber))
        val state: StateFlow<ReaderState> = _state.asStateFlow()

        private var chapters: List<Chapter> = emptyList()
        private var currentChapterUrl: String = chapterUrl // Track for retry
        private var customReplacements: List<TextReplacementItem> = emptyList()
        private var storyReplacementsEnabled: Boolean = false
        private var storyCustomReplacements: List<TextReplacementItem> = emptyList()

        /** In-memory cache cho prefetch. Key = chapterNumber, Value = raw content. Đóng app mất. */
        private val contentCache = java.util.concurrent.ConcurrentHashMap<Int, ChapterContentResult>()
        private var prefetchCount = 0
        private val settingsLoadedDeferred = kotlinx.coroutines.CompletableDeferred<Unit>()
        private var loadChapterJob: Job? = null
        private var reprocessJob: Job? = null

        @Volatile
        private var currentScrollPosition: Int = 0
        private var appliedTtsParagraphCount: Int = 0
        private var appliedTtsSkippedInlineIndices: Set<Int> = emptySet()
        private var isReloadingTtsForSeek: Boolean = false
        private var isUserSeekOverrideActive: Boolean = false

        internal var workDispatcher: kotlinx.coroutines.CoroutineDispatcher = defaultWorkDispatcher
        internal var timeProvider: () -> Long = { System.currentTimeMillis() }
        private var sessionStartTime: Long = timeProvider()

        /** MVI entry point — route all user intents. */
        fun onIntent(intent: ReaderIntent) {
            when (intent) {
                is ReaderIntent.RetryLoad -> retryLoadChapter()
                is ReaderIntent.NextChapter -> nextChapter()
                is ReaderIntent.PrevChapter -> prevChapter()
                is ReaderIntent.LoadNextOnScroll -> loadNextChapterOnScroll()
                is ReaderIntent.LoadPrevOnScroll -> loadPrevChapterOnScroll()
                is ReaderIntent.NavigateToChapter -> navigateToChapter(intent.chapter)
                is ReaderIntent.SetFontSize -> setFontSize(intent.size)
                is ReaderIntent.SetLineSpacing -> setLineSpacing(intent.spacing)
                is ReaderIntent.SetReaderTheme -> setReaderTheme(intent.theme)
                is ReaderIntent.SetFontFamily -> setFontFamily(intent.family)
                is ReaderIntent.SetTtsVoice -> setTtsVoice(intent.voiceName)
                is ReaderIntent.ToggleSettings -> toggleSettings()
                is ReaderIntent.ToggleBars -> toggleBarsVisibility()
                is ReaderIntent.ToggleChapterList -> toggleChapterList()
                is ReaderIntent.ToggleCopyMode -> toggleCopyMode()
                is ReaderIntent.ToggleTextReplacement -> toggleTextReplacement()
                is ReaderIntent.ToggleAutoFormat -> toggleAutoFormat()
                is ReaderIntent.ToggleStoryReplacements -> toggleStoryReplacements()
                is ReaderIntent.AddStoryReplacement ->
                    addStoryReplacement(
                        intent.from,
                        intent.to,
                        intent.caseSensitive,
                    )
                is ReaderIntent.UpdateStoryReplacement ->
                    updateStoryReplacement(
                        intent.index,
                        intent.from,
                        intent.to,
                        intent.caseSensitive,
                        intent.expected,
                    )
                is ReaderIntent.RemoveStoryReplacement ->
                    removeStoryReplacement(
                        intent.index,
                        intent.expected,
                    )
                is ReaderIntent.SendReplacementToGlobal ->
                    viewModelScope.launch {
                        sendReplacementToGlobal(
                            intent.from,
                            intent.to,
                            intent.caseSensitive,
                        )
                    }
                is ReaderIntent.SaveScrollPosition -> saveScrollPosition(intent.position, intent.chapterNumber)
                is ReaderIntent.ToggleAutoScroll -> toggleAutoScroll()
                is ReaderIntent.SetAutoScrollSpeed -> setAutoScrollSpeed(intent.speed)
                is ReaderIntent.TogglePokemonLookup -> togglePokemonLookup()
                is ReaderIntent.SelectPokemon -> selectPokemon(intent.match)
                is ReaderIntent.DismissPokemonDialog -> dismissPokemonDialog()
                is ReaderIntent.ToggleTtsSkipAuthorNote -> toggleTtsSkipAuthorNote()
                is ReaderIntent.ToggleStoryTtsEndSkip -> toggleStoryTtsEndSkip()
                is ReaderIntent.SetStoryTtsSkipLastParagraphs -> setStoryTtsSkipLastParagraphs(intent.count)
                is ReaderIntent.AddStoryTtsCustomMarker -> addStoryTtsCustomMarker(intent.marker)
                is ReaderIntent.RemoveStoryTtsCustomMarker -> removeStoryTtsCustomMarker(intent.marker)
                is ReaderIntent.OnReaderResumed -> onReaderResumed()
                is ReaderIntent.OnReaderPaused -> onReaderPaused()
                is ReaderIntent.ClearSnackbar -> clearSnackbar()
            }
        }

        init {
            loadDefaultSettings()
            observeTtsVoiceSettings()
            loadChapter(chapterNumber, chapterUrl, restoreSavedScroll = true)
            loadChapterList()
            observeTtsForAutoAdvance()
            observeSkipEvents()
        }

        /**
         * Read default settings from DataStore and apply.
         */
        private fun loadDefaultSettings() {
            viewModelScope.launch {
                try {
                    try {
                        dataStore.healCorruptedIntPreferences()
                    } catch (e: Exception) {
                        if (e is CancellationException) throw e
                        Timber.tag("ReaderVM").w(e, "Failed to heal corrupted Int preferences")
                    }
                    dataStore.data.first().let { prefs ->
                        val defaultSpeed = prefs[SettingsKeys.TTS_SPEED] ?: 1.0f
                        val defaultPitch = prefs[SettingsKeys.TTS_PITCH] ?: 1.0f
                        val ttsEngineMode = TtsEngineMode.fromStorage(prefs[SettingsKeys.TTS_ENGINE_MODE])
                        val defaultVoice = prefs[SettingsKeys.TTS_VOICE] ?: ""
                        val defaultVieNeuVoice = SettingsKeys.sanitizeVieNeuVoiceId(prefs[SettingsKeys.TTS_VIENEU_VOICE])
                        val defaultFontSize = prefs[SettingsKeys.FONT_SIZE] ?: 18f
                        val defaultTheme = prefs.getIntSafe(SettingsKeys.THEME, 0)
                        val replacementEnabled = prefs[SettingsKeys.TEXT_REPLACEMENT_ENABLED] ?: true
                        val autoFormatEnabled = prefs[SettingsKeys.AUTO_FORMAT_ENABLED] ?: true
                        val customJson = prefs[SettingsKeys.CUSTOM_REPLACEMENTS]
                        val defaultLineSpacing = prefs[SettingsKeys.LINE_SPACING] ?: 1.6f
                        val fontFamilyOrdinal = prefs.getIntSafe(SettingsKeys.FONT_FAMILY, 0)
                        prefetchCount = prefs.getIntSafe(SettingsKeys.PREFETCH_CHAPTERS, 0)
                        val savedAutoScrollSpeed = prefs.getIntSafe(SettingsKeys.AUTO_SCROLL_SPEED, 3)
                        val pokemonLookupEnabled = prefs[SettingsKeys.POKEMON_LOOKUP_ENABLED] ?: true
                        val ttsSkipAuthorNoteEnabled = prefs[SettingsKeys.TTS_SKIP_AUTHOR_NOTE_ENABLED] ?: true
                        val storyTtsEndSkipConfig =
                            TtsAuthorNoteSkipHelper.getStoryConfig(
                                prefs[SettingsKeys.STORY_TTS_END_SKIP_CONFIGS],
                                storyId,
                            )

                        ttsManager.setSpeed(defaultSpeed)
                        ttsManager.setPitch(defaultPitch)
                        when (ttsEngineMode) {
                            TtsEngineMode.SYSTEM -> {
                                if (defaultVoice.isNotBlank()) {
                                    ttsManager.setVoice(defaultVoice)
                                }
                            }
                            TtsEngineMode.VIENEU_TURBO -> {
                                ttsManager.setVoice(defaultVieNeuVoice, TtsEngineMode.VIENEU_TURBO)
                            }
                        }
                        customReplacements = TextReplacementHelper.parseReplacementItems(customJson)

                        // Load per-story replacements from Room
                        val storyData = textReplacementRepository.getStoryReplacements(storyId)
                        if (storyData != null) {
                            storyReplacementsEnabled = storyData.storyReplacementsEnabled
                            storyCustomReplacements =
                                TextReplacementHelper.parseReplacementItems(
                                    storyData.storyCustomReplacements,
                                )
                        }

                        val theme =
                            when (defaultTheme) {
                                1 -> ReaderTheme.DARK
                                2 -> ReaderTheme.SEPIA
                                else -> ReaderTheme.LIGHT
                            }
                        _state.update {
                            it.copy(
                                fontSize = defaultFontSize,
                                readerTheme = theme,
                                textReplacementEnabled = replacementEnabled,
                                autoFormatEnabled = autoFormatEnabled,
                                lineSpacing = defaultLineSpacing,
                                fontFamily =
                                    ReaderFontFamily.entries.getOrElse(
                                        fontFamilyOrdinal,
                                    ) { ReaderFontFamily.NOTO_SERIF },
                                storyReplacementsEnabled = storyReplacementsEnabled,
                                storyReplacements = storyCustomReplacements.toImmutableList(),
                                autoScrollSpeed = savedAutoScrollSpeed,
                                pokemonLookupEnabled = pokemonLookupEnabled,
                                ttsSkipAuthorNoteEnabled = ttsSkipAuthorNoteEnabled,
                                storyTtsEndSkipConfig = storyTtsEndSkipConfig,
                                ttsEngineMode = ttsEngineMode,
                                selectedVoiceName = defaultVoice,
                                selectedVieNeuVoiceId = defaultVieNeuVoice,
                            )
                        }
                    }
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    Timber.tag("ReaderVM").w(e, "Failed to load default settings")
                } finally {
                    settingsLoadedDeferred.complete(Unit)
                }
            }
        }

        private fun observeTtsVoiceSettings() {
            viewModelScope.launch {
                dataStore.data
                    .map { prefs ->
                        Triple(
                            TtsEngineMode.fromStorage(prefs[SettingsKeys.TTS_ENGINE_MODE]),
                            prefs[SettingsKeys.TTS_VOICE] ?: "",
                            SettingsKeys.sanitizeVieNeuVoiceId(prefs[SettingsKeys.TTS_VIENEU_VOICE]),
                        )
                    }.distinctUntilChanged()
                    .collect { (mode, systemVoice, vieNeuVoice) ->
                        _state.update {
                            it.copy(
                                ttsEngineMode = mode,
                                selectedVoiceName = systemVoice,
                                selectedVieNeuVoiceId = vieNeuVoice,
                            )
                        }
                    }
            }
        }

        /**
         * Watch TTS state — when finished reading all paragraphs,
         * auto-advance to next chapter and continue playing.
         */
        private fun observeTtsForAutoAdvance() {
            viewModelScope.launch {
                var prevPlaying = false

                ttsManager.state.collect { ttsState ->
                    // Detect: was playing -> stopped -> at last paragraph = chapter finished
                    val atLastParagraph =
                        ttsState.totalParagraphs > 0 &&
                            ttsState.currentParagraph >= ttsState.totalParagraphs - 1
                    val justStopped = prevPlaying && !ttsState.isPlaying && !ttsState.isPaused

                    if (justStopped && atLastParagraph && !isReloadingTtsForSeek) {
                        // Auto-advance to next chapter
                        autoNextChapter()
                    }
                    if (justStopped || (ttsState.isPlaying && ttsState.totalParagraphs >= appliedTtsParagraphCount)) {
                        isReloadingTtsForSeek = false
                    }

                    prevPlaying = ttsState.isPlaying
                }
            }
        }

        private fun autoNextChapter() {
            val currentNum = _state.value.currentChapterNumber
            val nextNum = currentNum + 1
            val nextChapter = chapters.find { it.chapterNumber == nextNum }
            if (nextChapter != null) {
                recordChapterReadOnTransition(nextNum)
                loadChapterAndPlay(nextNum, nextChapter.url)
            } else {
                val constructedUrl = tryConstructChapterUrl(chapterUrl, nextNum)
                if (constructedUrl != null) {
                    recordChapterReadOnTransition(nextNum)
                    loadChapterAndPlay(nextNum, constructedUrl)
                }
            }
        }

        private fun loadChapterList() {
            viewModelScope.launch {
                repository.observeChapters(storyId).collect { list ->
                    if (list.isNotEmpty()) {
                        chapters = list
                        val maxChapter = list.maxOf { it.chapterNumber }
                        _state.value =
                            _state.value.copy(
                                totalChapters = maxChapter,
                                hasNextChapter = _state.value.currentChapterNumber < maxChapter,
                                hasPrevChapter = _state.value.currentChapterNumber > 1,
                                chapterList = list.toImmutableList(),
                            )
                    }
                }
            }
        }

        /**
         * Listen for chapter skip events from notification/MediaSession controls.
         * When user taps next at last paragraph or prev at first paragraph,
         * navigate to next/prev chapter.
         */
        private fun observeSkipEvents() {
            viewModelScope.launch {
                ttsManager.skipEvent.collect { event ->
                    when (event) {
                        TtsService.ChapterSkipEvent.NEXT -> {
                            ttsManager.consumeSkipEvent()
                            nextChapter()
                        }
                        TtsService.ChapterSkipEvent.PREV -> {
                            ttsManager.consumeSkipEvent()
                            prevChapter()
                        }
                        TtsService.ChapterSkipEvent.NONE -> { /* no-op */ }
                    }
                }
            }
        }

        private suspend fun processRawChapterContent(
            rawContent: String,
            autoFormat: Boolean,
            textReplace: Boolean,
            globalCustom: List<TextReplacementItem>,
            storyReplace: Boolean,
            storyCustom: List<TextReplacementItem>,
            globalSkipEnabled: Boolean = _state.value.ttsSkipAuthorNoteEnabled,
            storyConfig: StoryTtsEndSkipConfig = _state.value.storyTtsEndSkipConfig,
        ): ProcessedChapterData =
            kotlinx.coroutines.withContext(workDispatcher) {
                var processed = rawContent
                if (autoFormat) {
                    processed =
                        com.personal.apptruyen.util.TextFormatHelper
                            .formatChapter(processed)
                }
                val replaceTransform: (String) -> String = { input ->
                    TextReplacementHelper.applyAllReplacementItems(
                        input,
                        textReplace,
                        globalCustom,
                        storyReplace,
                        storyCustom,
                    )
                }
                processed = replaceTransform(processed)
                val splitParagraphs =
                    if (processed.isBlank()) {
                        persistentListOf()
                    } else {
                        TtsManager.splitIntoParagraphs(processed).toImmutableList()
                    }
                val ttsFiltered =
                    TtsAuthorNoteSkipHelper.filterChapterForTts(
                        processedContent = processed,
                        splitParagraphs = splitParagraphs,
                        globalSkipEnabled = globalSkipEnabled,
                        storyConfig = storyConfig,
                        rawContent = rawContent,
                        autoFormatEnabled = autoFormat,
                        textReplacementTransform = replaceTransform,
                    )
                ProcessedChapterData(
                    content = processed,
                    paragraphs = splitParagraphs,
                    ttsContent = ttsFiltered.ttsContent,
                    ttsParagraphCount = ttsFiltered.ttsParagraphs.size,
                    ttsSkippedParagraphCount = ttsFiltered.skippedParagraphCount,
                    ttsSkippedInlineIndices = ttsFiltered.skippedInlineIndices,
                )
            }

        private fun reprocessCurrentChapter() {
            val currentNum = _state.value.currentChapterNumber
            val cachedRaw = contentCache[currentNum]
            if (cachedRaw == null) {
                if (!_state.value.isLoading) {
                    loadChapter(currentNum, currentChapterUrl)
                }
                return
            }
            reprocessJob?.cancel()
            reprocessJob =
                viewModelScope.launch {
                    try {
                        settingsLoadedDeferred.await()
                        val s = _state.value
                        val processedChapter =
                            processRawChapterContent(
                                rawContent = cachedRaw.content,
                                autoFormat = s.autoFormatEnabled,
                                textReplace = s.textReplacementEnabled,
                                globalCustom = customReplacements,
                                storyReplace = storyReplacementsEnabled,
                                storyCustom = storyCustomReplacements,
                                globalSkipEnabled = s.ttsSkipAuthorNoteEnabled,
                                storyConfig = s.storyTtsEndSkipConfig,
                            )
                        val isTtsIdle = !ttsManager.state.value.isPlaying && !ttsManager.state.value.isPaused
                        if (isTtsIdle) {
                            isUserSeekOverrideActive = false
                        }
                        val wasFullContent = !isTtsIdle && isUserSeekOverrideActive && s.paragraphs.isNotEmpty()
                        appliedTtsParagraphCount =
                            if (isTtsIdle || !wasFullContent) {
                                processedChapter.ttsParagraphCount
                            } else {
                                processedChapter.paragraphs.size
                            }
                        val effectiveSkippedCount =
                            if (wasFullContent) {
                                0
                            } else {
                                processedChapter.ttsSkippedParagraphCount
                            }
                        val effectiveSkippedInlineIndices =
                            if (wasFullContent) {
                                emptySet()
                            } else {
                                processedChapter.ttsSkippedInlineIndices
                            }
                        appliedTtsSkippedInlineIndices = effectiveSkippedInlineIndices
                        _state.update {
                            it.copy(
                                content = processedChapter.content,
                                paragraphs = processedChapter.paragraphs,
                                initialScrollIndex = currentScrollPosition,
                                ttsSkippedParagraphCount = effectiveSkippedCount,
                            )
                        }
                        refreshPokemonMatches(processedChapter.paragraphs, _state.value.pokemonLookupEnabled)
                        if (isTtsIdle) {
                            ttsManager.setContent(processedChapter.ttsContent, _state.value.chapterTitle)
                            if (effectiveSkippedInlineIndices.isNotEmpty()) {
                                ttsManager.setSkippedParagraphIndices(effectiveSkippedInlineIndices)
                            }
                        } else {
                            val textToLoad = if (wasFullContent) processedChapter.content else processedChapter.ttsContent
                            val currentParagraph = ttsManager.state.value.currentParagraph
                            val maxIdx = (appliedTtsParagraphCount - 1).coerceAtLeast(0)
                            val targetParagraph = currentParagraph.coerceIn(0, maxIdx)
                            if (effectiveSkippedInlineIndices.isEmpty()) {
                                ttsManager.updateContentPreservingState(
                                    textToLoad,
                                    _state.value.chapterTitle,
                                    targetParagraph,
                                )
                            } else {
                                ttsManager.updateContentPreservingState(
                                    textToLoad,
                                    _state.value.chapterTitle,
                                    targetParagraph,
                                    effectiveSkippedInlineIndices,
                                )
                            }
                        }
                    } catch (e: Exception) {
                        if (e is CancellationException) throw e
                    }
                }
        }

        private fun trimContentCache(protectedChapterNumber: Int) {
            val maxCacheEntries = maxOf(prefetchCount + 3, 5)
            while (contentCache.size > maxCacheEntries) {
                val oldest =
                    contentCache
                        .keys()
                        .toList()
                        .filter { it != protectedChapterNumber }
                        .minOrNull() ?: break
                contentCache.remove(oldest)
            }
        }

        private fun loadChapter(
            number: Int,
            url: String,
            autoPlay: Boolean = false,
            scrollToEnd: Boolean = false,
            restoreSavedScroll: Boolean = false,
            pausedTts: Boolean = false,
        ) {
            loadChapterJob?.cancel()
            reprocessJob?.cancel()
            pokemonMatchJob?.cancel()

            val isSameChapter = number == _state.value.currentChapterNumber
            if (!isSameChapter || scrollToEnd) {
                currentScrollPosition = 0
            }
            val resolvedUrl = chapters.find { it.chapterNumber == number }?.url?.takeIf { it.isNotBlank() } ?: url
            currentChapterUrl = resolvedUrl

            _state.update {
                it.copy(
                    currentChapterNumber = number,
                    isLoading = true,
                    error = null,
                    isLoadingNextChapter = false,
                    scrollToEnd = false,
                    initialScrollIndex = 0,
                    selectedPokemon = null,
                    paragraphPokemonMatches = persistentMapOf(),
                )
            }

            loadChapterJob =
                viewModelScope.launch {
                    try {
                        // Check in-memory raw cache first (keep entry so reprocessCurrentChapter works offline)
                        val cachedResult = contentCache[number]
                        val result =
                            cachedResult ?: repository.getChapterContent(storyId, number, resolvedUrl).also { fetched ->
                                contentCache[number] = fetched
                                trimContentCache(number)
                            }

                        settingsLoadedDeferred.await()

                        if (restoreSavedScroll && !scrollToEnd) {
                            val savedProgress =
                                runCatching {
                                    readingProgressRepository.getReadingProgress(storyId)
                                }.getOrNull()
                            if (savedProgress != null &&
                                savedProgress.lastChapterNumber == number &&
                                savedProgress.scrollPosition > 0
                            ) {
                                currentScrollPosition = savedProgress.scrollPosition
                            }
                        } else if (!isSameChapter || scrollToEnd) {
                            currentScrollPosition = 0
                        }

                        val processedChapter =
                            processRawChapterContent(
                                rawContent = result.content,
                                autoFormat = _state.value.autoFormatEnabled,
                                textReplace = _state.value.textReplacementEnabled,
                                globalCustom = customReplacements,
                                storyReplace = storyReplacementsEnabled,
                                storyCustom = storyCustomReplacements,
                                globalSkipEnabled = _state.value.ttsSkipAuthorNoteEnabled,
                                storyConfig = _state.value.storyTtsEndSkipConfig,
                            )

                        val chapter = chapters.find { it.chapterNumber == number }
                        // Use extracted title if available, otherwise fall back to chapter.title
                        val title =
                            result.title?.takeIf { it.isNotBlank() }
                                ?: chapter?.title ?: "Chương $number"
                        val maxChapter = if (chapters.isNotEmpty()) chapters.maxOf { it.chapterNumber } else 0
                        isUserSeekOverrideActive = false
                        appliedTtsParagraphCount = processedChapter.ttsParagraphCount
                        appliedTtsSkippedInlineIndices = processedChapter.ttsSkippedInlineIndices
                        _state.update {
                            it.copy(
                                chapterTitle = title,
                                content = processedChapter.content,
                                paragraphs = processedChapter.paragraphs,
                                ttsSkippedParagraphCount = processedChapter.ttsSkippedParagraphCount,
                                isLoading = false,
                                isLoadingPrevChapter = false,
                                scrollToEnd = scrollToEnd,
                                initialScrollIndex = currentScrollPosition,
                                currentChapterNumber = number,
                                hasNextChapter = maxChapter == 0 || number < maxChapter,
                                hasPrevChapter = number > 1,
                            )
                        }
                        refreshPokemonMatches(processedChapter.paragraphs, _state.value.pokemonLookupEnabled)

                        // Set content for TTS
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

                        // Auto-play if requested
                        if (autoPlay) {
                            ttsManager.play()
                        }

                        // Save reading progress (preserve restored/current scroll position)
                        readingProgressRepository.saveReadingProgress(
                            ReadingProgress(
                                storyId = storyId,
                                lastChapterNumber = number,
                                scrollPosition = currentScrollPosition,
                            ),
                        )

                        // Prefetch next N chapters in background
                        prefetchAhead(number)
                    } catch (e: Exception) {
                        if (e is CancellationException) throw e
                        _state.update {
                            it.copy(
                                isLoading = false,
                                isLoadingNextChapter = false,
                                isLoadingPrevChapter = false,
                                error = (e as? ScraperException)?.message ?: "Không thể tải nội dung chương. Vui lòng kiểm tra kết nối mạng.",
                            )
                        }
                    }
                }
        }

        /**
         * Prefetch tiếp N chương vào bộ nhớ tạm (in-memory).
         * Không lưu vào Room — đóng app mất cache.
         * Không xung đột với download offline vì lưu ở ConcurrentHashMap riêng.
         * Cancel prefetch cũ khi user chuyển chương mới.
         */
        private var prefetchJob: kotlinx.coroutines.Job? = null

        private fun prefetchAhead(currentNumber: Int) {
            if (prefetchCount <= 0) return
            // Cancel prefetch trước đó nếu user chuyển chương nhanh
            prefetchJob?.cancel()
            prefetchJob =
                viewModelScope.launch {
                    for (offset in 1..prefetchCount) {
                        val nextNum = currentNumber + offset
                        if (contentCache.containsKey(nextNum)) continue // đã cache rồi
                        val nextChapter = chapters.find { it.chapterNumber == nextNum } ?: continue
                        try {
                            val result = repository.getChapterContent(storyId, nextNum, nextChapter.url)
                            contentCache[nextNum] = result
                            trimContentCache(_state.value.currentChapterNumber)
                            Timber.tag("ReaderVM").d("Prefetched chapter %d into memory cache", nextNum)
                        } catch (e: Exception) {
                            if (e is CancellationException) throw e
                            Timber.tag("ReaderVM").d("Prefetch chapter %d failed: %s", nextNum, e.message)
                            break // Dừng prefetch nếu lỗi mạng
                        }
                    }
                }
        }

        /** Retry loading the current chapter (called from error state UI) */
        fun retryLoadChapter() {
            loadChapter(
                _state.value.currentChapterNumber,
                currentChapterUrl,
                restoreSavedScroll = currentScrollPosition == 0,
            )
        }

        /**
         * Load chapter and always start TTS playback.
         */
        private fun loadChapterAndPlay(
            number: Int,
            url: String,
        ) {
            loadChapter(number, url, autoPlay = true)
        }

        private fun recordChapterReadOnTransition(targetChapterNumber: Int) {
            if (targetChapterNumber == _state.value.currentChapterNumber) return
            viewModelScope.launch {
                try {
                    readingStatsRepository.recordChapterRead()
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                }
            }
        }

        fun nextChapter() {
            val currentNum = _state.value.currentChapterNumber
            val nextNum = currentNum + 1
            val nextChapter = chapters.find { it.chapterNumber == nextNum }
            val wasPlaying = ttsManager.state.value.isPlaying
            val wasPaused = ttsManager.state.value.isPaused
            // Use pause() when active to keep foreground service alive (Android 12+)
            if (wasPlaying || wasPaused) ttsManager.pause() else ttsManager.stop()
            if (nextChapter != null) {
                recordChapterReadOnTransition(nextNum)
                loadChapter(nextNum, nextChapter.url, autoPlay = wasPlaying, pausedTts = wasPaused)
            } else {
                val constructedUrl = tryConstructChapterUrl(chapterUrl, nextNum)
                if (constructedUrl != null) {
                    recordChapterReadOnTransition(nextNum)
                    loadChapter(nextNum, constructedUrl, autoPlay = wasPlaying, pausedTts = wasPaused)
                }
            }
        }

        /**
         * Load next chapter triggered by scrolling to the end.
         * Does NOT auto-play TTS. Sets isLoadingNextChapter for UI indicator.
         */
        fun loadNextChapterOnScroll() {
            if (_state.value.isLoadingNextChapter || _state.value.isLoading) return
            val currentNum = _state.value.currentChapterNumber
            val nextNum = currentNum + 1
            val nextChapter = chapters.find { it.chapterNumber == nextNum }
            _state.value = _state.value.copy(isLoadingNextChapter = true, scrollToEnd = false)
            ttsManager.stop()
            if (nextChapter != null) {
                recordChapterReadOnTransition(nextNum)
                loadChapter(nextNum, nextChapter.url, autoPlay = false)
            } else {
                val constructedUrl = tryConstructChapterUrl(chapterUrl, nextNum)
                if (constructedUrl != null) {
                    recordChapterReadOnTransition(nextNum)
                    loadChapter(nextNum, constructedUrl, autoPlay = false)
                } else {
                    _state.value = _state.value.copy(isLoadingNextChapter = false, hasNextChapter = false)
                }
            }
        }

        /**
         * Load previous chapter triggered by scrolling to the top.
         * Does NOT auto-play TTS.
         */
        fun loadPrevChapterOnScroll() {
            if (_state.value.isLoadingPrevChapter || _state.value.isLoading || _state.value.isLoadingNextChapter) return
            val currentNum = _state.value.currentChapterNumber
            if (currentNum <= 1) return
            val prevNum = currentNum - 1
            val prevChapter = chapters.find { it.chapterNumber == prevNum }
            _state.value = _state.value.copy(isLoadingPrevChapter = true, scrollToEnd = true)
            ttsManager.stop()
            if (prevChapter != null) {
                recordChapterReadOnTransition(prevNum)
                loadChapter(prevNum, prevChapter.url, autoPlay = false, scrollToEnd = true)
            } else {
                val constructedUrl = tryConstructChapterUrl(chapterUrl, prevNum)
                if (constructedUrl != null) {
                    recordChapterReadOnTransition(prevNum)
                    loadChapter(prevNum, constructedUrl, autoPlay = false, scrollToEnd = true)
                } else {
                    _state.value = _state.value.copy(isLoadingPrevChapter = false)
                }
            }
        }

        fun prevChapter() {
            val currentNum = _state.value.currentChapterNumber
            val prevNum = currentNum - 1
            if (prevNum < 1) return
            val prevChapter = chapters.find { it.chapterNumber == prevNum }
            val wasPlaying = ttsManager.state.value.isPlaying
            val wasPaused = ttsManager.state.value.isPaused
            // Use pause() when active to keep foreground service alive (Android 12+)
            if (wasPlaying || wasPaused) ttsManager.pause() else ttsManager.stop()
            if (prevChapter != null) {
                recordChapterReadOnTransition(prevNum)
                loadChapter(prevNum, prevChapter.url, autoPlay = wasPlaying, pausedTts = wasPaused)
            } else {
                val constructedUrl = tryConstructChapterUrl(chapterUrl, prevNum)
                if (constructedUrl != null) {
                    recordChapterReadOnTransition(prevNum)
                    loadChapter(prevNum, constructedUrl, autoPlay = wasPlaying, pausedTts = wasPaused)
                }
            }
        }

        /**
         * Try to construct a chapter URL by replacing the chapter number in the URL pattern.
         * URL pattern: https://truyencom.com/truyen/slug/chuong-N
         */
        private fun tryConstructChapterUrl(
            currentUrl: String,
            targetNumber: Int,
        ): String? =
            try {
                val regex = CHAPTER_URL_REGEX
                if (regex.containsMatchIn(currentUrl)) {
                    currentUrl.replace(regex, "/chuong-$targetNumber")
                } else {
                    null
                }
            } catch (_: Exception) {
                null
            }

        fun setFontSize(size: Float) {
            val clamped = size.coerceIn(12f, 32f)
            _state.value = _state.value.copy(fontSize = clamped)
            viewModelScope.launch {
                dataStore.edit { it[SettingsKeys.FONT_SIZE] = clamped }
            }
        }

        fun setLineSpacing(spacing: Float) {
            val clamped = spacing.coerceIn(1.2f, 2.2f)
            _state.value = _state.value.copy(lineSpacing = clamped)
            viewModelScope.launch {
                dataStore.edit { it[SettingsKeys.LINE_SPACING] = clamped }
            }
        }

        fun setReaderTheme(theme: ReaderTheme) {
            _state.value = _state.value.copy(readerTheme = theme)
            viewModelScope.launch {
                dataStore.edit { it[SettingsKeys.THEME] = theme.ordinal }
            }
        }

        fun toggleSettings() {
            _state.value = _state.value.copy(showSettings = !_state.value.showSettings)
        }

        fun setFontFamily(fontFamily: ReaderFontFamily) {
            _state.value = _state.value.copy(fontFamily = fontFamily)
            viewModelScope.launch {
                dataStore.edit { it[SettingsKeys.FONT_FAMILY] = fontFamily.ordinal }
            }
        }

        fun setTtsVoice(voiceName: String) {
            val ttsState = ttsManager.state.value
            val effectiveMode =
                if (ttsState.isInitialized) {
                    ttsState.activeEngineMode
                } else {
                    _state.value.ttsEngineMode
                }
            if (effectiveMode == TtsEngineMode.VIENEU_TURBO) {
                val safeVoice = SettingsKeys.sanitizeVieNeuVoiceId(voiceName)
                _state.update { it.copy(selectedVieNeuVoiceId = safeVoice) }
                ttsManager.setVoice(safeVoice, TtsEngineMode.VIENEU_TURBO)
                viewModelScope.launch {
                    dataStore.edit { it[SettingsKeys.TTS_VIENEU_VOICE] = safeVoice }
                }
            } else {
                _state.update { it.copy(selectedVoiceName = voiceName) }
                ttsManager.setVoice(voiceName)
                viewModelScope.launch {
                    dataStore.edit { it[SettingsKeys.TTS_VOICE] = voiceName }
                }
            }
        }

        fun toggleBarsVisibility() {
            _state.value = _state.value.copy(areBarsVisible = !_state.value.areBarsVisible)
        }

        fun toggleChapterList() {
            _state.value = _state.value.copy(showChapterList = !_state.value.showChapterList)
        }

        fun toggleCopyMode() {
            val enabling = !_state.value.copyMode
            // Auto-pause TTS khi bật copy mode — SelectionContainer bị conflict với
            // animateColorAsState recomposition liên tục từ TTS highlight
            if (enabling && ttsManager.state.value.isPlaying) {
                ttsManager.pause()
            }
            _state.value = _state.value.copy(copyMode = enabling)
        }

        private fun toggleAutoScroll() {
            _state.update { it.copy(autoScrollEnabled = !it.autoScrollEnabled) }
        }

        private fun setAutoScrollSpeed(speed: Int) {
            val clamped = speed.coerceIn(1, 10)
            _state.update { it.copy(autoScrollSpeed = clamped) }
            viewModelScope.launch {
                dataStore.edit { prefs ->
                    prefs[SettingsKeys.AUTO_SCROLL_SPEED] = clamped
                }
            }
        }

        // ── Pokemon lookup ──

        private var pokemonMatchJob: Job? = null

        fun togglePokemonLookup() {
            val newValue = !_state.value.pokemonLookupEnabled
            _state.update {
                it.copy(
                    pokemonLookupEnabled = newValue,
                    selectedPokemon = if (newValue) it.selectedPokemon else null,
                )
            }
            viewModelScope.launch {
                dataStore.edit { prefs ->
                    prefs[SettingsKeys.POKEMON_LOOKUP_ENABLED] = newValue
                }
            }
            val currentParagraphs =
                _state.value.paragraphs.ifEmpty {
                    if (_state.value.content.isBlank()) {
                        emptyList()
                    } else {
                        TtsManager.splitIntoParagraphs(_state.value.content)
                    }
                }
            refreshPokemonMatches(currentParagraphs, newValue)
        }

        private fun selectPokemon(match: PokemonMatchRange) {
            _state.update {
                it.copy(
                    selectedPokemon =
                        PokemonSelection(
                            entry = match.entry,
                            matchedText = match.matchedText,
                            initialFormIndex = match.initialFormIndex,
                        ),
                )
            }
        }

        private fun dismissPokemonDialog() {
            _state.update { it.copy(selectedPokemon = null) }
        }

        private fun refreshPokemonMatches(
            paragraphs: List<String>,
            enabled: Boolean,
        ) {
            pokemonMatchJob?.cancel()
            if (!enabled || paragraphs.isEmpty()) {
                _state.update { it.copy(paragraphPokemonMatches = persistentMapOf()) }
                return
            }
            pokemonMatchJob =
                viewModelScope.launch {
                    runCatching {
                        val matchesMap =
                            kotlinx.coroutines.withContext(workDispatcher) {
                                pokemonRepository
                                    .findMatchesInParagraphs(paragraphs)
                                    .mapValues { (_, list) -> list.toImmutableList() }
                                    .toImmutableMap()
                            }
                        _state.update { it.copy(paragraphPokemonMatches = matchesMap) }
                    }.onFailure { e ->
                        if (e is CancellationException) throw e
                    }
                }
        }

        fun toggleTextReplacement() {
            val newValue = !_state.value.textReplacementEnabled
            _state.value = _state.value.copy(textReplacementEnabled = newValue)
            viewModelScope.launch {
                dataStore.edit { it[SettingsKeys.TEXT_REPLACEMENT_ENABLED] = newValue }
            }
            reprocessCurrentChapter()
        }

        fun toggleAutoFormat() {
            val newValue = !_state.value.autoFormatEnabled
            _state.value = _state.value.copy(autoFormatEnabled = newValue)
            viewModelScope.launch {
                dataStore.edit { it[SettingsKeys.AUTO_FORMAT_ENABLED] = newValue }
            }
            reprocessCurrentChapter()
        }

        // ── Per-story text replacement ──

        fun toggleStoryReplacements() {
            val newValue = !_state.value.storyReplacementsEnabled
            storyReplacementsEnabled = newValue
            _state.value = _state.value.copy(storyReplacementsEnabled = newValue)
            viewModelScope.launch {
                textReplacementRepository.setStoryReplacementsEnabled(storyId, newValue)
            }
            reprocessCurrentChapter()
        }

        fun addStoryReplacement(
            from: String,
            to: String,
            caseSensitive: Boolean = false,
        ) {
            if (from.isBlank()) return
            viewModelScope.launch {
                textReplacementRepository.addStoryReplacement(storyId, from, to, caseSensitive)
                reloadStoryReplacements()
                reprocessCurrentChapter()
            }
        }

        fun updateStoryReplacement(
            index: Int,
            from: String,
            to: String,
            caseSensitive: Boolean,
            expected: TextReplacementItem? = null,
        ) {
            if (from.isBlank()) return
            viewModelScope.launch {
                textReplacementRepository.updateStoryReplacement(
                    storyId = storyId,
                    index = index,
                    from = from,
                    to = to,
                    caseSensitive = caseSensitive,
                    expected = expected,
                )
                reloadStoryReplacements()
                reprocessCurrentChapter()
            }
        }

        fun removeStoryReplacement(
            index: Int,
            expected: TextReplacementItem? = null,
        ) {
            viewModelScope.launch {
                textReplacementRepository.removeStoryReplacement(storyId, index, expected)
                reloadStoryReplacements()
                reprocessCurrentChapter()
            }
        }

        suspend fun sendReplacementToGlobal(
            from: String,
            to: String,
            caseSensitive: Boolean = false,
        ): Boolean {
            val added =
                if (caseSensitive) {
                    textReplacementRepository.sendReplacementToGlobal(from, to, true)
                } else {
                    textReplacementRepository.sendReplacementToGlobal(from, to)
                }
            if (added) {
                val existingIdx = customReplacements.indexOfFirst { it.from == from && it.to == to }
                if (existingIdx >= 0) {
                    val updatedList = customReplacements.toMutableList()
                    updatedList[existingIdx] = TextReplacementItem(from = from, to = to, caseSensitive = caseSensitive)
                    customReplacements = updatedList
                    _state.update {
                        it.copy(
                            snackbarMessage =
                                "Đã cập nhật chế độ hoa thường cho \"$from\" → \"$to\" trong cài đặt chung",
                        )
                    }
                } else {
                    customReplacements =
                        customReplacements + TextReplacementItem(from = from, to = to, caseSensitive = caseSensitive)
                    _state.update {
                        it.copy(snackbarMessage = "Đã thêm \"$from\" → \"$to\" vào cài đặt thay chữ chung")
                    }
                }
                reprocessCurrentChapter()
            } else {
                _state.update {
                    it.copy(snackbarMessage = "Từ \"$from\" → \"$to\" đã tồn tại trong cài đặt chung")
                }
            }
            return added
        }

        private fun clearSnackbar() {
            _state.update { it.copy(snackbarMessage = null) }
        }

        // ── TTS Author Note Skip (Hướng 1 + Hướng 2) ──

        fun toggleTtsSkipAuthorNote() {
            isUserSeekOverrideActive = false
            val newValue = !_state.value.ttsSkipAuthorNoteEnabled
            _state.update { it.copy(ttsSkipAuthorNoteEnabled = newValue) }
            viewModelScope.launch {
                dataStore.edit { it[SettingsKeys.TTS_SKIP_AUTHOR_NOTE_ENABLED] = newValue }
            }
            reprocessCurrentChapter()
        }

        fun toggleStoryTtsEndSkip() {
            updateStoryTtsSkipConfig { it.copy(enabled = !it.enabled) }
        }

        fun setStoryTtsSkipLastParagraphs(count: Int) {
            val clamped = count.coerceIn(0, TtsAuthorNoteSkipHelper.MAX_SKIP_LAST_PARAGRAPHS)
            updateStoryTtsSkipConfig { it.copy(skipLastParagraphs = clamped) }
        }

        fun addStoryTtsCustomMarker(marker: String) {
            val trimmed = marker.trim()
            if (trimmed.length < TtsAuthorNoteSkipHelper.MIN_CUSTOM_MARKER_LENGTH) return
            updateStoryTtsSkipConfig { current ->
                current.copy(
                    customMarkers = TtsAuthorNoteSkipHelper.sanitizeCustomMarkers(current.customMarkers + trimmed),
                )
            }
        }

        fun removeStoryTtsCustomMarker(marker: String) {
            val targetNorm = marker.trim().lowercase(java.util.Locale.ROOT)
            updateStoryTtsSkipConfig { current ->
                current.copy(
                    customMarkers =
                        TtsAuthorNoteSkipHelper.sanitizeCustomMarkers(
                            current.customMarkers.filterNot { it.trim().lowercase(java.util.Locale.ROOT) == targetNorm },
                        ),
                )
            }
        }

        private fun updateStoryTtsSkipConfig(transform: (StoryTtsEndSkipConfig) -> StoryTtsEndSkipConfig) {
            isUserSeekOverrideActive = false
            val updatedLocal = transform(_state.value.storyTtsEndSkipConfig)
            val normalizedLocal =
                StoryTtsEndSkipConfig(
                    enabled = updatedLocal.enabled,
                    skipLastParagraphs =
                        updatedLocal.skipLastParagraphs.coerceIn(
                            0,
                            TtsAuthorNoteSkipHelper.MAX_SKIP_LAST_PARAGRAPHS,
                        ),
                    customMarkers = TtsAuthorNoteSkipHelper.sanitizeCustomMarkers(updatedLocal.customMarkers),
                )
            _state.update { it.copy(storyTtsEndSkipConfig = normalizedLocal) }
            viewModelScope.launch {
                dataStore.edit { prefs ->
                    val (newJson, syncedConfig) =
                        TtsAuthorNoteSkipHelper.updateStoryConfigInJson(
                            existingJson = prefs[SettingsKeys.STORY_TTS_END_SKIP_CONFIGS],
                            storyId = storyId,
                            transform = transform,
                        )
                    if (newJson.isEmpty()) {
                        prefs.remove(SettingsKeys.STORY_TTS_END_SKIP_CONFIGS)
                    } else {
                        prefs[SettingsKeys.STORY_TTS_END_SKIP_CONFIGS] = newJson
                    }
                    _state.update { it.copy(storyTtsEndSkipConfig = syncedConfig) }
                }
            }
            reprocessCurrentChapter()
        }

        private suspend fun reloadStoryReplacements() {
            val data = textReplacementRepository.getStoryReplacements(storyId)
            if (data != null) {
                storyReplacementsEnabled = data.storyReplacementsEnabled
                storyCustomReplacements =
                    TextReplacementHelper.parseReplacementItems(
                        data.storyCustomReplacements,
                    )
                _state.value =
                    _state.value.copy(
                        storyReplacementsEnabled = data.storyReplacementsEnabled,
                        storyReplacements = storyCustomReplacements.toImmutableList(),
                    )
            }
        }

        fun navigateToChapter(chapter: Chapter) {
            if (chapter.chapterNumber == _state.value.currentChapterNumber &&
                !_state.value.isLoading &&
                _state.value.error == null
            ) {
                _state.update { it.copy(showChapterList = false) }
                return
            }
            val wasPlaying = ttsManager.state.value.isPlaying
            val wasPaused = ttsManager.state.value.isPaused
            if (wasPlaying || wasPaused) ttsManager.pause() else ttsManager.stop()
            _state.value = _state.value.copy(showChapterList = false)
            recordChapterReadOnTransition(chapter.chapterNumber)
            loadChapter(chapter.chapterNumber, chapter.url, autoPlay = wasPlaying, pausedTts = wasPaused)
        }

        fun saveScrollPosition(
            position: Int,
            chapterNumber: Int = -1,
        ) {
            val currentState = _state.value
            if (currentState.isLoading ||
                currentState.isLoadingNextChapter ||
                currentState.isLoadingPrevChapter ||
                currentState.error != null ||
                currentState.paragraphs.isEmpty()
            ) {
                return
            }
            if (chapterNumber != -1 && chapterNumber != currentState.currentChapterNumber) {
                return
            }
            val safePos = position.coerceAtLeast(0)
            currentScrollPosition = safePos
            _state.update { it.copy(initialScrollIndex = safePos) }
            val chapterNum = currentState.currentChapterNumber
            // Dùng appScope thay vì viewModelScope vì khi user bấm Back,
            // viewModelScope bị cancel trong onCleared() TRƯỚC KHI DisposableEffect
            // onDispose() kịp gọi saveScrollPosition() → progress mất.
            appScope.launch {
                try {
                    readingProgressRepository.saveReadingProgress(
                        ReadingProgress(
                            storyId = storyId,
                            lastChapterNumber = chapterNum,
                            scrollPosition = safePos,
                        ),
                    )
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                }
            }
        }

        private fun flushReadingSession() {
            val start = sessionStartTime
            if (start <= 0L) return
            val now = timeProvider()
            sessionStartTime = 0L
            val durationMs = now - start
            if (durationMs >= MIN_READING_SESSION_MS) {
                appScope.launch {
                    try {
                        readingStatsRepository.recordReadingSession(durationMs, storyId)
                    } catch (e: Exception) {
                        if (e is CancellationException) throw e
                    }
                }
            }
        }

        private fun onReaderResumed() {
            if (sessionStartTime <= 0L) {
                sessionStartTime = timeProvider()
            }
        }

        private fun onReaderPaused() {
            flushReadingSession()
        }

        companion object {
            // M2: Cached regex — used by tryConstructChapterUrl() on every chapter navigation
            // Matches both simple pattern /chuong-N and hash pattern /chuong-N-hashId
            private val CHAPTER_URL_REGEX = Regex("/chuong-\\d+(-[A-Za-z0-9_!-]+)?")
            const val MIN_READING_SESSION_MS = 5_000L
            internal var defaultWorkDispatcher: kotlinx.coroutines.CoroutineDispatcher = kotlinx.coroutines.Dispatchers.Default
        }

        override fun onCleared() {
            super.onCleared()
            ttsManager.stop() // stop() not shutdown() — TtsManager is @Singleton

            val currentState = _state.value
            if (!currentState.isLoading &&
                !currentState.isLoadingNextChapter &&
                !currentState.isLoadingPrevChapter &&
                currentState.error == null &&
                currentState.paragraphs.isNotEmpty()
            ) {
                val chapterNum = currentState.currentChapterNumber
                val scrollPos = currentScrollPosition
                // Final save reading progress — backup vì DisposableEffect onDispose()
                // có thể không kịp chạy trước onCleared()
                appScope.launch {
                    try {
                        readingProgressRepository.saveReadingProgress(
                            ReadingProgress(
                                storyId = storyId,
                                lastChapterNumber = chapterNum,
                                scrollPosition = scrollPos,
                            ),
                        )
                    } catch (e: Exception) {
                        if (e is CancellationException) throw e
                        // non-fatal
                    }
                }
            }

            // Record reading session duration — use appScope because viewModelScope is already cancelled
            flushReadingSession()
        }
    }
