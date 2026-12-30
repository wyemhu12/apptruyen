package com.personal.apptruyen.ui.reader

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.personal.apptruyen.data.local.SettingsKeys
import com.personal.apptruyen.data.model.Chapter
import com.personal.apptruyen.data.model.ChapterContentResult
import com.personal.apptruyen.data.model.PokemonMatchRange
import com.personal.apptruyen.data.model.PokemonSelection
import com.personal.apptruyen.data.repository.IPokemonRepository
import com.personal.apptruyen.data.repository.IReadingProgressRepository
import com.personal.apptruyen.data.repository.IStoryRepository
import com.personal.apptruyen.data.repository.ITextReplacementRepository
import com.personal.apptruyen.data.repository.ReadingStatsRepository
import com.personal.apptruyen.di.ApplicationScope
import com.personal.apptruyen.tts.ISystemTtsInspector
import com.personal.apptruyen.tts.TtsEngineMode
import com.personal.apptruyen.tts.TtsManager
import com.personal.apptruyen.tts.TtsService
import com.personal.apptruyen.tts.TtsVoiceOption
import com.personal.apptruyen.tts.vieneu.IVieNeuModelManager
import com.personal.apptruyen.ui.navigation.NavigationUtils
import com.personal.apptruyen.util.StoryTtsEndSkipConfig
import com.personal.apptruyen.util.TextReplacementItem
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.ImmutableMap
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject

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
        @ApplicationScope private val appScope: CoroutineScope,
        private val systemTtsInspector: ISystemTtsInspector,
        private val vieNeuModelManager: IVieNeuModelManager,
    ) : ViewModel() {

        private val storyId: String = NavigationUtils.decodeRouteParam(savedStateHandle["storyId"] ?: "")
        private val chapterNumber: Int = savedStateHandle["chapterNumber"] ?: 1
        private val chapterUrl: String = NavigationUtils.decodeUrl(savedStateHandle["chapterUrl"] ?: "")

        // ── TTS public API (decoupled from TtsManager) ──
        val ttsState: StateFlow<TtsService.TtsState> = ttsManager.state
        val ttsSkipEvent: StateFlow<TtsService.ChapterSkipEvent> = ttsManager.skipEvent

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
            val catalogVoiceOptions: ImmutableList<TtsVoiceOption> = persistentListOf(),
            val isOfflineVoiceDialogVisible: Boolean = false,
            val canSwitchToVieNeu: Boolean = false,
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

        /** In-memory cache cho prefetch. Key = chapterNumber, Value = raw content. Đóng app mất. */
        private val contentCache = ConcurrentHashMap<Int, ChapterContentResult>()
        internal var workDispatcher: CoroutineDispatcher = defaultWorkDispatcher
        internal var timeProvider: () -> Long = { System.currentTimeMillis() }

        private val sessionTracker: ReaderSessionTracker =
            ReaderSessionTracker(
                storyId = storyId,
                readingProgressRepository = readingProgressRepository,
                readingStatsRepository = readingStatsRepository,
                scope = viewModelScope,
                appScope = appScope,
                state = _state,
                timeProvider = { timeProvider() },
            )

        private val ttsController: ReaderTtsController =
            ReaderTtsController(
                ttsManager = ttsManager,
                dataStore = dataStore,
                systemTtsInspector = systemTtsInspector,
                vieNeuModelManager = vieNeuModelManager,
                scope = viewModelScope,
                state = _state,
                workDispatcherProvider = { workDispatcher },
                onAutoNextChapter = { chapterLoader.autoNextChapter() },
                onNextChapter = { chapterLoader.nextChapter() },
                onPrevChapter = { chapterLoader.prevChapter() },
            )

        private val settingsDelegate: ReaderSettingsDelegate =
            ReaderSettingsDelegate(
                storyId = storyId,
                textReplacementRepository = textReplacementRepository,
                pokemonRepository = pokemonRepository,
                ttsManager = ttsManager,
                dataStore = dataStore,
                scope = viewModelScope,
                state = _state,
                workDispatcherProvider = { workDispatcher },
                onReprocessCurrentChapter = { chapterLoader.reprocessCurrentChapter() },
                onLoadTtsVoiceCatalog = { ttsController.loadTtsVoiceCatalog() },
                onResetUserSeekOverride = { ttsController.resetUserSeekOverride() },
            )

        private val chapterLoader: ReaderChapterLoader =
            ReaderChapterLoader(
                storyId = storyId,
                initialChapterUrl = chapterUrl,
                repository = repository,
                readingProgressRepository = readingProgressRepository,
                scope = viewModelScope,
                state = _state,
                contentCache = contentCache,
                ttsController = ttsController,
                settingsDelegate = settingsDelegate,
                sessionTracker = sessionTracker,
                workDispatcherProvider = { workDispatcher },
            )

        init {
            settingsDelegate.loadDefaultSettings()
            ttsController.observeTtsVoiceSettings()
            ttsController.loadTtsVoiceCatalog()
            chapterLoader.loadChapter(chapterNumber, chapterUrl, restoreSavedScroll = true)
            chapterLoader.loadChapterList()
            ttsController.observeTtsForAutoAdvance()
            ttsController.observeSkipEvents()
        }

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
                    addStoryReplacement(intent.from, intent.to, intent.caseSensitive)
                is ReaderIntent.UpdateStoryReplacement ->
                    updateStoryReplacement(
                        intent.index,
                        intent.from,
                        intent.to,
                        intent.caseSensitive,
                        intent.expected,
                    )
                is ReaderIntent.RemoveStoryReplacement ->
                    removeStoryReplacement(intent.index, intent.expected)
                is ReaderIntent.SendReplacementToGlobal ->
                    viewModelScope.launch {
                        sendReplacementToGlobal(intent.from, intent.to, intent.caseSensitive)
                    }
                is ReaderIntent.SaveScrollPosition -> saveScrollPosition(intent.position, intent.chapterNumber)
                is ReaderIntent.ToggleAutoScroll -> settingsDelegate.toggleAutoScroll()
                is ReaderIntent.SetAutoScrollSpeed -> settingsDelegate.setAutoScrollSpeed(intent.speed)
                is ReaderIntent.TogglePokemonLookup -> togglePokemonLookup()
                is ReaderIntent.SelectPokemon -> settingsDelegate.selectPokemon(intent.match)
                is ReaderIntent.DismissPokemonDialog -> settingsDelegate.dismissPokemonDialog()
                is ReaderIntent.ToggleTtsSkipAuthorNote -> toggleTtsSkipAuthorNote()
                is ReaderIntent.ToggleStoryTtsEndSkip -> toggleStoryTtsEndSkip()
                is ReaderIntent.SetStoryTtsSkipLastParagraphs -> setStoryTtsSkipLastParagraphs(intent.count)
                is ReaderIntent.AddStoryTtsCustomMarker -> addStoryTtsCustomMarker(intent.marker)
                is ReaderIntent.RemoveStoryTtsCustomMarker -> removeStoryTtsCustomMarker(intent.marker)
                is ReaderIntent.OnReaderResumed -> sessionTracker.onReaderResumed()
                is ReaderIntent.OnReaderPaused -> sessionTracker.onReaderPaused()
                is ReaderIntent.ClearSnackbar -> settingsDelegate.clearSnackbar()
                is ReaderIntent.TtsPlay -> ttsPlay()
                is ReaderIntent.TtsPause -> ttsPause()
                is ReaderIntent.TtsStop -> ttsStop()
                is ReaderIntent.TtsCycleSpeed -> ttsCycleSpeed()
                is ReaderIntent.TtsSetSpeed -> ttsSetSpeed(intent.speed)
                is ReaderIntent.TtsSetPitch -> ttsSetPitch(intent.pitch)
                is ReaderIntent.TtsSeekAndPlay -> ttsSeekAndPlay(intent.index)
                is ReaderIntent.DismissOfflineVoiceDialog -> ttsController.dismissOfflineVoiceDialog()
                is ReaderIntent.SwitchToVieNeuFromDialog -> ttsController.switchToVieNeuFromDialog()
                is ReaderIntent.RefreshTtsVoices -> ttsController.loadTtsVoiceCatalog()
            }
        }

        fun ttsPlay() = ttsController.ttsPlay()

        fun ttsPause() = ttsController.ttsPause()

        fun ttsStop() = ttsController.ttsStop()

        fun ttsCycleSpeed() = ttsController.ttsCycleSpeed()

        fun ttsSetSpeed(speed: Float) = ttsController.ttsSetSpeed(speed)

        fun ttsSetPitch(pitch: Float) = ttsController.ttsSetPitch(pitch)

        fun ttsSeekAndPlay(index: Int) = ttsController.ttsSeekAndPlay(index)

        fun retryLoadChapter() = chapterLoader.retryLoadChapter()

        fun nextChapter() = chapterLoader.nextChapter()

        fun loadNextChapterOnScroll() = chapterLoader.loadNextChapterOnScroll()

        fun loadPrevChapterOnScroll() = chapterLoader.loadPrevChapterOnScroll()

        fun prevChapter() = chapterLoader.prevChapter()

        fun navigateToChapter(chapter: Chapter) = chapterLoader.navigateToChapter(chapter)

        fun setFontSize(size: Float) = settingsDelegate.setFontSize(size)

        fun setLineSpacing(spacing: Float) = settingsDelegate.setLineSpacing(spacing)

        fun setReaderTheme(theme: ReaderTheme) = settingsDelegate.setReaderTheme(theme)

        fun toggleSettings() = settingsDelegate.toggleSettings()

        fun setFontFamily(fontFamily: ReaderFontFamily) = settingsDelegate.setFontFamily(fontFamily)

        fun setTtsVoice(voiceName: String) = ttsController.setTtsVoice(voiceName)

        fun toggleBarsVisibility() = settingsDelegate.toggleBarsVisibility()

        fun toggleChapterList() = settingsDelegate.toggleChapterList()

        fun toggleCopyMode() = settingsDelegate.toggleCopyMode()

        fun togglePokemonLookup() = settingsDelegate.togglePokemonLookup()

        fun toggleTextReplacement() = settingsDelegate.toggleTextReplacement()

        fun toggleAutoFormat() = settingsDelegate.toggleAutoFormat()

        fun toggleStoryReplacements() = settingsDelegate.toggleStoryReplacements()

        fun addStoryReplacement(
            from: String,
            to: String,
            caseSensitive: Boolean = false,
        ) = settingsDelegate.addStoryReplacement(from, to, caseSensitive)

        fun updateStoryReplacement(
            index: Int,
            from: String,
            to: String,
            caseSensitive: Boolean,
            expected: TextReplacementItem? = null,
        ) = settingsDelegate.updateStoryReplacement(index, from, to, caseSensitive, expected)

        fun removeStoryReplacement(
            index: Int,
            expected: TextReplacementItem? = null,
        ) = settingsDelegate.removeStoryReplacement(index, expected)

        suspend fun sendReplacementToGlobal(
            from: String,
            to: String,
            caseSensitive: Boolean = false,
        ): Boolean = settingsDelegate.sendReplacementToGlobal(from, to, caseSensitive)

        fun toggleTtsSkipAuthorNote() = settingsDelegate.toggleTtsSkipAuthorNote()

        fun toggleStoryTtsEndSkip() = settingsDelegate.toggleStoryTtsEndSkip()

        fun setStoryTtsSkipLastParagraphs(count: Int) = settingsDelegate.setStoryTtsSkipLastParagraphs(count)

        fun addStoryTtsCustomMarker(marker: String) = settingsDelegate.addStoryTtsCustomMarker(marker)

        fun removeStoryTtsCustomMarker(marker: String) = settingsDelegate.removeStoryTtsCustomMarker(marker)

        fun saveScrollPosition(
            position: Int,
            chapterNumber: Int = -1,
        ) = sessionTracker.saveScrollPosition(position, chapterNumber)

        companion object {
            const val MIN_READING_SESSION_MS = 5_000L
            internal var defaultWorkDispatcher: CoroutineDispatcher = Dispatchers.Default
        }

        override fun onCleared() {
            super.onCleared()
            ttsController.ttsStop() // stop() not shutdown() — TtsManager is @Singleton
            sessionTracker.saveFinalProgressOnCleared()
            sessionTracker.flushReadingSession()
        }
    }
