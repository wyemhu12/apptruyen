package com.personal.apptruyen.tts

import androidx.compose.runtime.Immutable

/**
 * Active TTS synthesis engine mode persisted in [com.personal.apptruyen.data.local.SettingsKeys.TTS_ENGINE_MODE].
 */
enum class TtsEngineMode(
    val storageValue: String,
) {
    SYSTEM("system"),
    VIENEU_TURBO("vieneu_turbo"),
    ;

    companion object {
        fun fromStorage(raw: String?): TtsEngineMode {
            val normalized = raw?.trim().orEmpty()
            return entries.firstOrNull { it.storageValue.equals(normalized, ignoreCase = true) }
                ?: SYSTEM
        }
    }
}

/**
 * Metadata for an installed Android System TTS engine (e.g. Google TTS, SherpaTTS, Samsung TTS).
 */
@Immutable
data class SystemTtsEngineInfo(
    val packageName: String,
    val label: String,
    val isSystemDefault: Boolean = false,
)

/**
 * Voice selection item displayed in Settings and Reader TTS pickers.
 */
@Immutable
data class TtsVoiceOption(
    val id: String,
    val label: String,
)

/**
 * Abstracts Android System TTS engine & offline Vietnamese voice enumeration for DI and JVM tests.
 */
interface ISystemTtsInspector {
    fun getInstalledEngines(): List<SystemTtsEngineInfo>

    suspend fun getOfflineVietnameseVoices(enginePackage: String): List<TtsVoiceOption>
}

/**
 * Unified callback contract implemented by [TtsService] for both System and VieNeu backends.
 */
interface TtsEngineCallbacks {
    fun onReady(
        hasVietnameseVoice: Boolean,
        availableVoices: List<TtsVoiceOption>,
        currentVoiceId: String,
        errorMessage: String? = null,
    )

    fun onStart(utteranceId: String)

    fun onDone(utteranceId: String)

    fun onError(
        utteranceId: String?,
        message: String,
        shouldFallbackToSystem: Boolean = false,
    )
}

/**
 * Strategy interface for a TTS synthesis backend hosted by [TtsService].
 */
interface TtsEngineBackend {
    val mode: TtsEngineMode

    fun initialize(callbacks: TtsEngineCallbacks)

    fun speak(
        text: String,
        utteranceId: String,
    )

    fun stop()

    fun pause()

    fun setSpeed(speed: Float)

    fun setPitch(pitch: Float)

    fun setVoice(voiceId: String): String

    fun shutdown()
}

internal fun isVietnameseLanguageTag(
    language: String?,
    iso3Language: String?,
): Boolean {
    val lang = language?.trim().orEmpty()
    val iso3 = iso3Language?.trim().orEmpty()
    return lang.equals("vi", ignoreCase = true) || iso3.equals("vie", ignoreCase = true)
}

internal fun formatSystemVoiceLabel(voiceId: String): String {
    if (voiceId.isBlank()) return "Mặc định hệ thống"
    return when {
        voiceId.contains("gda", ignoreCase = true) -> "Nữ Việt 1 ($voiceId)"
        voiceId.contains("gdb", ignoreCase = true) -> "Nam Việt 1 ($voiceId)"
        voiceId.contains("gdc", ignoreCase = true) -> "Nữ Việt 2 ($voiceId)"
        voiceId.contains("gdd", ignoreCase = true) -> "Nam Việt 2 ($voiceId)"
        voiceId.contains("gde", ignoreCase = true) -> "Nữ Việt 3 ($voiceId)"
        else -> voiceId
    }
}
