package com.personal.apptruyen.ui.reader

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import com.personal.apptruyen.data.local.SettingsKeys
import com.personal.apptruyen.data.local.getIntSafe
import com.personal.apptruyen.data.local.healCorruptedIntPreferences
import com.personal.apptruyen.data.model.PokemonMatchRange
import com.personal.apptruyen.data.model.PokemonSelection
import com.personal.apptruyen.data.repository.IPokemonRepository
import com.personal.apptruyen.data.repository.ITextReplacementRepository
import com.personal.apptruyen.tts.TtsEngineMode
import com.personal.apptruyen.tts.TtsManager
import com.personal.apptruyen.util.StoryTtsEndSkipConfig
import com.personal.apptruyen.util.TextReplacementHelper
import com.personal.apptruyen.util.TextReplacementItem
import com.personal.apptruyen.util.TtsAuthorNoteSkipHelper
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.collections.immutable.toImmutableMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.util.Locale

/**
 * Manages reader display preferences, text replacement rules, Pokémon lookup,
 * auto-scroll, and per-story TTS author-note skip settings.
 */
internal class ReaderSettingsDelegate(
    private val storyId: String,
    private val textReplacementRepository: ITextReplacementRepository,
    private val pokemonRepository: IPokemonRepository,
    private val ttsManager: TtsManager,
    private val dataStore: DataStore<Preferences>,
    private val scope: CoroutineScope,
    private val state: MutableStateFlow<ReaderViewModel.ReaderState>,
    private val workDispatcherProvider: () -> CoroutineDispatcher,
    private val onReprocessCurrentChapter: () -> Unit,
    private val onLoadTtsVoiceCatalog: () -> Unit,
    private val onResetUserSeekOverride: () -> Unit,
) {
    var customReplacements: List<TextReplacementItem> = emptyList()
        private set
    var storyReplacementsEnabled: Boolean = false
        private set
    var storyCustomReplacements: List<TextReplacementItem> = emptyList()
        private set
    var prefetchCount: Int = 0
        private set
    val settingsLoadedDeferred = CompletableDeferred<Unit>()
    private var pokemonMatchJob: Job? = null

    fun loadDefaultSettings() {
        scope.launch {
            try {
                try {
                    dataStore.healCorruptedIntPreferences()
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    Timber.tag("ReaderVM").w(e, "Failed to heal corrupted Int preferences")
                }
                val prefs = dataStore.data.first()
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
                    TtsEngineMode.SYSTEM -> if (defaultVoice.isNotBlank()) ttsManager.setVoice(defaultVoice)
                    TtsEngineMode.VIENEU_TURBO -> ttsManager.setVoice(defaultVieNeuVoice, TtsEngineMode.VIENEU_TURBO)
                }
                customReplacements = TextReplacementHelper.parseReplacementItems(customJson)

                textReplacementRepository.getStoryReplacements(storyId)?.let { storyData ->
                    storyReplacementsEnabled = storyData.storyReplacementsEnabled
                    storyCustomReplacements = TextReplacementHelper.parseReplacementItems(storyData.storyCustomReplacements)
                }

                val theme =
                    when (defaultTheme) {
                        1 -> ReaderViewModel.ReaderTheme.DARK
                        2 -> ReaderViewModel.ReaderTheme.SEPIA
                        else -> ReaderViewModel.ReaderTheme.LIGHT
                    }
                state.update {
                    it.copy(
                        fontSize = defaultFontSize,
                        readerTheme = theme,
                        textReplacementEnabled = replacementEnabled,
                        autoFormatEnabled = autoFormatEnabled,
                        lineSpacing = defaultLineSpacing,
                        fontFamily =
                            ReaderViewModel.ReaderFontFamily.entries.getOrElse(fontFamilyOrdinal) {
                                ReaderViewModel.ReaderFontFamily.NOTO_SERIF
                            },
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
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Timber.tag("ReaderVM").w(e, "Failed to load default settings")
            } finally {
                settingsLoadedDeferred.complete(Unit)
            }
        }
    }

    fun setFontSize(size: Float) {
        val clamped = size.coerceIn(12f, 32f)
        state.update { it.copy(fontSize = clamped) }
        scope.launch { dataStore.edit { it[SettingsKeys.FONT_SIZE] = clamped } }
    }

    fun setLineSpacing(spacing: Float) {
        val clamped = spacing.coerceIn(1.2f, 2.2f)
        state.update { it.copy(lineSpacing = clamped) }
        scope.launch { dataStore.edit { it[SettingsKeys.LINE_SPACING] = clamped } }
    }

    fun setReaderTheme(theme: ReaderViewModel.ReaderTheme) {
        state.update { it.copy(readerTheme = theme) }
        scope.launch { dataStore.edit { it[SettingsKeys.THEME] = theme.ordinal } }
    }

    fun toggleSettings() {
        val opening = !state.value.showSettings
        state.update { it.copy(showSettings = opening) }
        if (opening) onLoadTtsVoiceCatalog()
    }

    fun setFontFamily(fontFamily: ReaderViewModel.ReaderFontFamily) {
        state.update { it.copy(fontFamily = fontFamily) }
        scope.launch { dataStore.edit { it[SettingsKeys.FONT_FAMILY] = fontFamily.ordinal } }
    }

    fun toggleBarsVisibility() = state.update { it.copy(areBarsVisible = !it.areBarsVisible) }

    fun toggleChapterList() = state.update { it.copy(showChapterList = !it.showChapterList) }

    fun toggleCopyMode() {
        val enabling = !state.value.copyMode
        // Auto-pause TTS khi bật copy mode — SelectionContainer bị conflict với
        // animateColorAsState recomposition liên tục từ TTS highlight
        if (enabling && ttsManager.state.value.isPlaying) ttsManager.pause()
        state.update { it.copy(copyMode = enabling) }
    }

    fun toggleAutoScroll() {
        val enabling = !state.value.autoScrollEnabled
        if (enabling && ttsManager.state.value.isPlaying) ttsManager.pause()
        state.update { it.copy(autoScrollEnabled = enabling) }
    }

    fun setAutoScrollSpeed(speed: Int) {
        val clamped = speed.coerceIn(1, 10)
        state.update { it.copy(autoScrollSpeed = clamped) }
        scope.launch { dataStore.edit { it[SettingsKeys.AUTO_SCROLL_SPEED] = clamped } }
    }

    fun togglePokemonLookup() {
        val newValue = !state.value.pokemonLookupEnabled
        state.update {
            it.copy(
                pokemonLookupEnabled = newValue,
                selectedPokemon = if (newValue) it.selectedPokemon else null,
            )
        }
        scope.launch { dataStore.edit { it[SettingsKeys.POKEMON_LOOKUP_ENABLED] = newValue } }
        val currentParagraphs =
            state.value.paragraphs.ifEmpty {
                if (state.value.content.isBlank()) emptyList() else TtsManager.splitIntoParagraphs(state.value.content)
            }
        refreshPokemonMatches(currentParagraphs, newValue)
    }

    fun selectPokemon(match: PokemonMatchRange) {
        state.update {
            it.copy(selectedPokemon = PokemonSelection(match.entry, match.matchedText, match.initialFormIndex))
        }
    }

    fun dismissPokemonDialog() = state.update { it.copy(selectedPokemon = null) }

    fun cancelPokemonMatchJob() {
        pokemonMatchJob?.cancel()
    }

    fun refreshPokemonMatches(
        paragraphs: List<String>,
        enabled: Boolean,
    ) {
        pokemonMatchJob?.cancel()
        if (!enabled || paragraphs.isEmpty()) {
            state.update { it.copy(paragraphPokemonMatches = persistentMapOf()) }
            return
        }
        pokemonMatchJob =
            scope.launch {
                runCatching {
                    val matchesMap =
                        withContext(workDispatcherProvider()) {
                            pokemonRepository
                                .findMatchesInParagraphs(paragraphs)
                                .mapValues { (_, list) -> list.toImmutableList() }
                                .toImmutableMap()
                        }
                    state.update { it.copy(paragraphPokemonMatches = matchesMap) }
                }.onFailure { e ->
                    if (e is CancellationException) throw e
                    Timber.tag("ReaderVM").w(e, "Failed to match Pokemon names")
                }
            }
    }

    fun toggleTextReplacement() {
        val newValue = !state.value.textReplacementEnabled
        state.update { it.copy(textReplacementEnabled = newValue) }
        scope.launch { dataStore.edit { it[SettingsKeys.TEXT_REPLACEMENT_ENABLED] = newValue } }
        onReprocessCurrentChapter()
    }

    fun toggleAutoFormat() {
        val newValue = !state.value.autoFormatEnabled
        state.update { it.copy(autoFormatEnabled = newValue) }
        scope.launch { dataStore.edit { it[SettingsKeys.AUTO_FORMAT_ENABLED] = newValue } }
        onReprocessCurrentChapter()
    }

    fun toggleStoryReplacements() {
        val newValue = !state.value.storyReplacementsEnabled
        storyReplacementsEnabled = newValue
        state.update { it.copy(storyReplacementsEnabled = newValue) }
        scope.launch { textReplacementRepository.setStoryReplacementsEnabled(storyId, newValue) }
        onReprocessCurrentChapter()
    }

    fun addStoryReplacement(
        from: String,
        to: String,
        caseSensitive: Boolean = false,
    ) {
        if (from.isBlank()) return
        scope.launch {
            textReplacementRepository.addStoryReplacement(storyId, from, to, caseSensitive)
            reloadStoryReplacements()
            onReprocessCurrentChapter()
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
        scope.launch {
            textReplacementRepository.updateStoryReplacement(storyId, index, from, to, caseSensitive, expected)
            reloadStoryReplacements()
            onReprocessCurrentChapter()
        }
    }

    fun removeStoryReplacement(
        index: Int,
        expected: TextReplacementItem? = null,
    ) {
        scope.launch {
            textReplacementRepository.removeStoryReplacement(storyId, index, expected)
            reloadStoryReplacements()
            onReprocessCurrentChapter()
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
            val newItem = TextReplacementItem(from = from, to = to, caseSensitive = caseSensitive)
            if (existingIdx >= 0) {
                customReplacements = customReplacements.toMutableList().apply { set(existingIdx, newItem) }
                state.update {
                    it.copy(
                        snackbarMessage =
                            "Đã cập nhật chế độ hoa thường cho \"$from\" → \"$to\" trong cài đặt chung",
                    )
                }
            } else {
                customReplacements = customReplacements + newItem
                state.update {
                    it.copy(snackbarMessage = "Đã thêm \"$from\" → \"$to\" vào cài đặt thay chữ chung")
                }
            }
            onReprocessCurrentChapter()
        } else {
            state.update {
                it.copy(snackbarMessage = "Từ \"$from\" → \"$to\" đã tồn tại trong cài đặt chung")
            }
        }
        return added
    }

    fun clearSnackbar() = state.update { it.copy(snackbarMessage = null) }

    fun toggleTtsSkipAuthorNote() {
        onResetUserSeekOverride()
        val newValue = !state.value.ttsSkipAuthorNoteEnabled
        state.update { it.copy(ttsSkipAuthorNoteEnabled = newValue) }
        scope.launch { dataStore.edit { it[SettingsKeys.TTS_SKIP_AUTHOR_NOTE_ENABLED] = newValue } }
        onReprocessCurrentChapter()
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
            current.copy(customMarkers = TtsAuthorNoteSkipHelper.sanitizeCustomMarkers(current.customMarkers + trimmed))
        }
    }

    fun removeStoryTtsCustomMarker(marker: String) {
        val targetNorm = marker.trim().lowercase(Locale.ROOT)
        updateStoryTtsSkipConfig { current ->
            current.copy(
                customMarkers =
                    TtsAuthorNoteSkipHelper.sanitizeCustomMarkers(
                        current.customMarkers.filterNot { it.trim().lowercase(Locale.ROOT) == targetNorm },
                    ),
            )
        }
    }

    private fun updateStoryTtsSkipConfig(transform: (StoryTtsEndSkipConfig) -> StoryTtsEndSkipConfig) {
        onResetUserSeekOverride()
        val updatedLocal = transform(state.value.storyTtsEndSkipConfig)
        val normalizedLocal =
            StoryTtsEndSkipConfig(
                enabled = updatedLocal.enabled,
                skipLastParagraphs = updatedLocal.skipLastParagraphs.coerceIn(0, TtsAuthorNoteSkipHelper.MAX_SKIP_LAST_PARAGRAPHS),
                customMarkers = TtsAuthorNoteSkipHelper.sanitizeCustomMarkers(updatedLocal.customMarkers),
            )
        state.update { it.copy(storyTtsEndSkipConfig = normalizedLocal) }
        scope.launch {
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
                state.update { it.copy(storyTtsEndSkipConfig = syncedConfig) }
            }
        }
        onReprocessCurrentChapter()
    }

    private suspend fun reloadStoryReplacements() {
        textReplacementRepository.getStoryReplacements(storyId)?.let { data ->
            storyReplacementsEnabled = data.storyReplacementsEnabled
            storyCustomReplacements = TextReplacementHelper.parseReplacementItems(data.storyCustomReplacements)
            state.update {
                it.copy(
                    storyReplacementsEnabled = data.storyReplacementsEnabled,
                    storyReplacements = storyCustomReplacements.toImmutableList(),
                )
            }
        }
    }
}
