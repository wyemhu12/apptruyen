package com.personal.apptruyen.ui.reader

import com.personal.apptruyen.data.model.Chapter
import com.personal.apptruyen.data.model.PokemonMatchRange
import com.personal.apptruyen.util.TextReplacementItem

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
        val chapter: Chapter,
    ) : ReaderIntent

    // Settings
    data class SetFontSize(
        val size: Float,
    ) : ReaderIntent

    data class SetLineSpacing(
        val spacing: Float,
    ) : ReaderIntent

    data class SetReaderTheme(
        val theme: ReaderViewModel.ReaderTheme,
    ) : ReaderIntent

    data class SetFontFamily(
        val family: ReaderViewModel.ReaderFontFamily,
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

    // TTS MVI actions
    object TtsPlay : ReaderIntent

    object TtsPause : ReaderIntent

    object TtsStop : ReaderIntent

    object TtsCycleSpeed : ReaderIntent

    data class TtsSetSpeed(
        val speed: Float,
    ) : ReaderIntent

    data class TtsSetPitch(
        val pitch: Float,
    ) : ReaderIntent

    data class TtsSeekAndPlay(
        val index: Int,
    ) : ReaderIntent

    object DismissOfflineVoiceDialog : ReaderIntent

    object SwitchToVieNeuFromDialog : ReaderIntent

    object RefreshTtsVoices : ReaderIntent
}
