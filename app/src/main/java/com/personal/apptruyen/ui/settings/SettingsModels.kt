package com.personal.apptruyen.ui.settings

import androidx.compose.runtime.Immutable
import androidx.datastore.preferences.core.Preferences
import com.personal.apptruyen.data.local.SettingsKeys
import com.personal.apptruyen.data.local.SourceIds
import com.personal.apptruyen.data.local.getIntSafe
import com.personal.apptruyen.tts.SystemTtsEngineInfo
import com.personal.apptruyen.tts.TtsEngineMode
import com.personal.apptruyen.tts.TtsVoiceOption
import com.personal.apptruyen.tts.vieneu.VieNeuModelDownloadState
import com.personal.apptruyen.tts.vieneu.VieNeuVoiceEntry
import com.personal.apptruyen.ui.reader.ReaderViewModel
import com.personal.apptruyen.util.TextReplacementHelper
import com.personal.apptruyen.util.TextReplacementItem
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList

enum class ReaderThemeOption(
    val value: Int,
    val label: String,
) {
    LIGHT(0, "Sáng"),
    DARK(1, "Tối"),
    SEPIA(2, "Sepia"),
    ;

    companion object {
        fun fromValue(value: Int) = entries.firstOrNull { it.value == value } ?: LIGHT
    }
}

enum class AppThemeMode(
    val value: Int,
    val label: String,
) {
    SYSTEM(0, "Hệ thống"),
    LIGHT(1, "Sáng"),
    DARK(2, "Tối"),
    ;

    companion object {
        fun fromValue(value: Int) = entries.firstOrNull { it.value == value } ?: SYSTEM
    }
}

sealed class BackupState {
    data object Idle : BackupState()

    data object Exporting : BackupState()

    data object Importing : BackupState()

    data class Success(
        val message: String,
    ) : BackupState()

    data class Error(
        val message: String,
    ) : BackupState()
}

@Immutable
data class SettingsState(
    val ttsSpeed: Float = 1.0f,
    val ttsPitch: Float = 1.0f,
    val ttsVoice: String = "",
    val ttsEngineMode: TtsEngineMode = TtsEngineMode.SYSTEM,
    val ttsSystemEnginePackage: String = "",
    val ttsVieNeuVoice: String = SettingsKeys.DEFAULT_VIENEU_VOICE,
    val ttsCpuThreads: Int = SettingsKeys.DEFAULT_TTS_CPU_THREADS,
    val installedSystemTtsEngines: ImmutableList<SystemTtsEngineInfo> = persistentListOf(),
    val systemTtsVoices: ImmutableList<TtsVoiceOption> = persistentListOf(),
    val isLoadingSystemVoices: Boolean = false,
    val vieNeuModelState: VieNeuModelDownloadState = VieNeuModelDownloadState.NotDownloaded,
    val vieNeuVoices: ImmutableList<VieNeuVoiceEntry> = persistentListOf(),
    val isNativeSeaG2pAvailable: Boolean = false,
    val fontSize: Float = 18f,
    val fontFamily: ReaderViewModel.ReaderFontFamily = ReaderViewModel.ReaderFontFamily.NOTO_SERIF,
    val lineSpacing: Float = 1.6f,
    val autoScrollSpeed: Int = 3,
    val theme: ReaderThemeOption = ReaderThemeOption.LIGHT,
    val appThemeMode: AppThemeMode = AppThemeMode.SYSTEM,
    val dynamicColor: Boolean = true,
    val textReplacementEnabled: Boolean = true,
    val autoFormatEnabled: Boolean = true,
    val pokemonLookupEnabled: Boolean = true,
    val ttsSkipAuthorNoteEnabled: Boolean = true,
    val ttsVolumeDoublePressEnabled: Boolean = true,
    val customReplacements: ImmutableList<TextReplacementItem> = persistentListOf(),
    val enabledSources: Set<String> = setOf(SourceIds.DEFAULT_SINGLE_SOURCE),
    val prefetchChapters: Int = 0,
    val isWikidichLoggedIn: Boolean = false,
)

internal fun buildSettingsState(
    prefs: Preferences,
    isWikidichLoggedIn: Boolean,
    installedEngines: ImmutableList<SystemTtsEngineInfo>,
    systemVoices: ImmutableList<TtsVoiceOption>,
    isLoadingSystemVoices: Boolean,
    vieNeuModelState: VieNeuModelDownloadState,
    vieNeuVoices: List<VieNeuVoiceEntry>,
    isNativeSeaG2pAvailable: Boolean,
): SettingsState =
    SettingsState(
        ttsSpeed = prefs[SettingsKeys.TTS_SPEED] ?: 1.0f,
        ttsPitch = prefs[SettingsKeys.TTS_PITCH] ?: 1.0f,
        ttsVoice = prefs[SettingsKeys.TTS_VOICE] ?: "",
        ttsEngineMode = TtsEngineMode.fromStorage(prefs[SettingsKeys.TTS_ENGINE_MODE]),
        ttsSystemEnginePackage = SettingsKeys.sanitizeSystemTtsEngine(prefs[SettingsKeys.TTS_SYSTEM_ENGINE]),
        ttsVieNeuVoice = SettingsKeys.sanitizeVieNeuVoiceId(prefs[SettingsKeys.TTS_VIENEU_VOICE]),
        ttsCpuThreads =
            SettingsKeys.sanitizeCpuThreads(
                prefs.getIntSafe(SettingsKeys.TTS_CPU_THREADS, SettingsKeys.DEFAULT_TTS_CPU_THREADS),
            ),
        installedSystemTtsEngines = installedEngines,
        systemTtsVoices = systemVoices,
        isLoadingSystemVoices = isLoadingSystemVoices,
        vieNeuModelState = vieNeuModelState,
        vieNeuVoices = vieNeuVoices.toImmutableList(),
        isNativeSeaG2pAvailable = isNativeSeaG2pAvailable,
        fontSize = prefs[SettingsKeys.FONT_SIZE] ?: 18f,
        fontFamily =
            ReaderViewModel.ReaderFontFamily.entries.getOrElse(
                prefs.getIntSafe(SettingsKeys.FONT_FAMILY, 0),
            ) { ReaderViewModel.ReaderFontFamily.NOTO_SERIF },
        lineSpacing = (prefs[SettingsKeys.LINE_SPACING] ?: 1.6f).coerceIn(1.2f, 2.2f),
        autoScrollSpeed = prefs.getIntSafe(SettingsKeys.AUTO_SCROLL_SPEED, 3).coerceIn(1, 10),
        theme = ReaderThemeOption.fromValue(prefs.getIntSafe(SettingsKeys.THEME, 0)),
        appThemeMode = AppThemeMode.fromValue(prefs.getIntSafe(SettingsKeys.APP_THEME_MODE, 0)),
        dynamicColor = prefs[SettingsKeys.DYNAMIC_COLOR] ?: true,
        textReplacementEnabled = prefs[SettingsKeys.TEXT_REPLACEMENT_ENABLED] ?: true,
        autoFormatEnabled = prefs[SettingsKeys.AUTO_FORMAT_ENABLED] ?: true,
        pokemonLookupEnabled = prefs[SettingsKeys.POKEMON_LOOKUP_ENABLED] ?: true,
        ttsSkipAuthorNoteEnabled = prefs[SettingsKeys.TTS_SKIP_AUTHOR_NOTE_ENABLED] ?: true,
        ttsVolumeDoublePressEnabled = prefs[SettingsKeys.TTS_VOLUME_DOUBLE_PRESS_ENABLED] ?: true,
        customReplacements =
            TextReplacementHelper
                .parseReplacementItems(prefs[SettingsKeys.CUSTOM_REPLACEMENTS])
                .toImmutableList(),
        enabledSources = setOf(SourceIds.resolveSingleSource(prefs[SettingsKeys.ENABLED_SOURCES])),
        prefetchChapters = prefs.getIntSafe(SettingsKeys.PREFETCH_CHAPTERS, 0),
        isWikidichLoggedIn = isWikidichLoggedIn,
    )

internal fun resolveBackupErrorMessage(
    isExport: Boolean,
    error: Throwable,
): String {
    val msg = error.message?.trim().orEmpty()
    val isKnownVietnameseMessage =
        (error is IllegalArgumentException || error is IllegalStateException) &&
            msg.isNotEmpty() &&
            (
                msg.startsWith("Tệp sao lưu") ||
                    msg.startsWith("File backup") ||
                    msg.startsWith("Phiên bản") ||
                    msg.startsWith("Đường dẫn") ||
                    msg.startsWith("Dữ liệu") ||
                    msg.startsWith("Chương ") ||
                    msg.startsWith("Tổng dung lượng") ||
                    msg.startsWith("Không thể")
            )
    if (isKnownVietnameseMessage) return msg
    return if (isExport) {
        "Không thể sao lưu dữ liệu. Vui lòng kiểm tra dung lượng bộ nhớ và thử lại."
    } else {
        "Không thể khôi phục dữ liệu. Tệp sao lưu không hợp lệ hoặc bị hỏng."
    }
}
