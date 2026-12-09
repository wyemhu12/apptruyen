package com.personal.apptruyen.tts

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import timber.log.Timber
import java.util.Locale
import java.util.MissingResourceException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * Thin wrapper around Android [TextToSpeech] so [SystemTtsBackend] can be unit-tested on the JVM.
 */
internal interface SystemTtsHandle {
    fun setLanguage(locale: Locale): Int

    fun getOfflineVietnameseVoices(): List<TtsVoiceOption>

    fun getCurrentVoiceName(): String

    fun setVoiceByName(voiceName: String): Boolean

    fun setSpeechRate(speed: Float)

    fun setPitch(pitch: Float)

    fun setUtteranceListener(listener: SystemUtteranceListener)

    fun speak(
        text: String,
        utteranceId: String,
    ): Int

    fun stop()

    fun shutdown()
}

internal interface SystemUtteranceListener {
    fun onStart(utteranceId: String)

    fun onDone(utteranceId: String)

    fun onError(utteranceId: String?)
}

internal fun interface SystemTtsFactory {
    fun create(
        enginePackage: String,
        onInit: (SystemTtsHandle, Int) -> Unit,
    ): SystemTtsHandle
}

internal class AndroidSystemTtsFactory(
    private val context: Context,
) : SystemTtsFactory {
    override fun create(
        enginePackage: String,
        onInit: (SystemTtsHandle, Int) -> Unit,
    ): SystemTtsHandle {
        val handleRef = AtomicReference<SystemTtsHandle?>(null)
        val listener =
            TextToSpeech.OnInitListener { status ->
                handleRef.get()?.let { handle -> onInit(handle, status) }
            }
        val tts =
            if (enginePackage.isBlank()) {
                TextToSpeech(context, listener)
            } else {
                TextToSpeech(context, listener, enginePackage)
            }
        val handle = AndroidSystemTtsHandle(tts)
        handleRef.set(handle)
        return handle
    }
}

private class AndroidSystemTtsHandle(
    private val tts: TextToSpeech,
) : SystemTtsHandle {
    override fun setLanguage(locale: Locale): Int = tts.setLanguage(locale)

    override fun getOfflineVietnameseVoices(): List<TtsVoiceOption> =
        try {
            tts.voices
                ?.filter { voice -> isOfflineVietnameseVoice(voice) }
                ?.map { voice ->
                    TtsVoiceOption(
                        id = voice.name,
                        label = formatSystemVoiceLabel(voice.name),
                    )
                }?.sortedBy { it.id }
                ?: emptyList()
        } catch (e: Exception) {
            Timber.w(e, "Failed enumerating offline Vietnamese voices")
            emptyList()
        }

    override fun getCurrentVoiceName(): String =
        try {
            tts.voice?.name.orEmpty()
        } catch (_: Exception) {
            ""
        }

    override fun setVoiceByName(voiceName: String): Boolean =
        try {
            val match = tts.voices?.find { it.name == voiceName }
            if (match != null) {
                tts.voice = match
                true
            } else {
                false
            }
        } catch (e: Exception) {
            Timber.w(e, "Failed applying system voice=%s", voiceName)
            false
        }

    override fun setSpeechRate(speed: Float) {
        try {
            tts.setSpeechRate(speed)
        } catch (e: Exception) {
            Timber.w(e, "Failed applying system speech rate=%s", speed)
        }
    }

    override fun setPitch(pitch: Float) {
        try {
            tts.setPitch(pitch)
        } catch (e: Exception) {
            Timber.w(e, "Failed applying system pitch=%s", pitch)
        }
    }

    override fun setUtteranceListener(listener: SystemUtteranceListener) {
        tts.setOnUtteranceProgressListener(
            object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    if (utteranceId != null) listener.onStart(utteranceId)
                }

                override fun onDone(utteranceId: String?) {
                    if (utteranceId != null) listener.onDone(utteranceId)
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    listener.onError(utteranceId)
                }

                override fun onError(
                    utteranceId: String?,
                    errorCode: Int,
                ) {
                    listener.onError(utteranceId)
                }
            },
        )
    }

    override fun speak(
        text: String,
        utteranceId: String,
    ): Int = tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId)

    override fun stop() {
        try {
            tts.stop()
        } catch (_: Exception) {
        }
    }

    override fun shutdown() {
        try {
            tts.stop()
        } catch (_: Exception) {
        }
        try {
            tts.shutdown()
        } catch (_: Exception) {
        }
    }

    private fun isOfflineVietnameseVoice(voice: Voice): Boolean {
        val iso3 =
            try {
                voice.locale.isO3Language
            } catch (_: MissingResourceException) {
                null
            }
        return isVietnameseLanguageTag(voice.locale.language, iso3) &&
            !voice.isNetworkConnectionRequired
    }
}

/**
 * Service-scoped Android [TextToSpeech] backend supporting explicit engine package selection
 * (Google TTS, SherpaTTS, Samsung TTS, etc.), stale-init generation rejection, and automatic
 * fallback to the device default engine when a configured/restored package is unavailable.
 */
class SystemTtsBackend internal constructor(
    private val engineFactory: SystemTtsFactory,
) : TtsEngineBackend {
    constructor(context: Context) : this(AndroidSystemTtsFactory(context.applicationContext))

    override val mode: TtsEngineMode = TtsEngineMode.SYSTEM

    private val initGeneration = AtomicLong(0L)
    private val isShutdown = AtomicBoolean(false)

    @Volatile
    private var activeHandle: SystemTtsHandle? = null

    @Volatile
    private var isInitialized = false

    @Volatile
    private var callbacks: TtsEngineCallbacks? = null

    @Volatile
    private var requestedEnginePackage: String = ""

    @Volatile
    private var activeEnginePackage: String = ""

    @Volatile
    private var speed: Float = 1.0f

    @Volatile
    private var pitch: Float = 1.0f

    @Volatile
    private var selectedVoiceId: String = ""

    fun activeEnginePackage(): String = activeEnginePackage

    fun setEnginePackage(enginePackage: String) {
        requestedEnginePackage = enginePackage.trim()
    }

    override fun initialize(callbacks: TtsEngineCallbacks) {
        this.callbacks = callbacks
        isShutdown.set(false)
        bindEngine(enginePackage = requestedEnginePackage, allowDefaultFallback = true)
    }

    fun rebindEngine(enginePackage: String) {
        requestedEnginePackage = enginePackage.trim()
        if (callbacks == null || isShutdown.get()) return
        bindEngine(enginePackage = requestedEnginePackage, allowDefaultFallback = true)
    }

    private fun bindEngine(
        enginePackage: String,
        allowDefaultFallback: Boolean,
    ) {
        val generation = initGeneration.incrementAndGet()
        isInitialized = false
        releaseActiveHandle()

        val onInitCallback: (SystemTtsHandle, Int) -> Unit = { handle, status ->
            handleInitResult(
                generation = generation,
                boundPackage = enginePackage,
                allowDefaultFallback = allowDefaultFallback,
                status = status,
                handle = handle,
            )
        }

        val createdHandle =
            try {
                engineFactory.create(enginePackage, onInitCallback)
            } catch (e: Exception) {
                Timber.w(e, "Failed constructing System TTS engine package=%s", enginePackage)
                if (allowDefaultFallback && enginePackage.isNotBlank()) {
                    bindEngine(enginePackage = "", allowDefaultFallback = false)
                } else {
                    callbacks?.onError(
                        utteranceId = null,
                        message = "Không thể khởi tạo bộ đọc giọng nói hệ thống.",
                        shouldFallbackToSystem = false,
                    )
                }
                return
            }

        if (generation != initGeneration.get() || isShutdown.get()) {
            createdHandle.shutdown()
            return
        }
        activeHandle = createdHandle
    }

    private fun handleInitResult(
        generation: Long,
        boundPackage: String,
        allowDefaultFallback: Boolean,
        status: Int,
        handle: SystemTtsHandle,
    ) {
        if (generation != initGeneration.get() || isShutdown.get()) {
            Timber.d("Ignoring stale System TTS onInit(gen=%d, current=%d)", generation, initGeneration.get())
            handle.shutdown()
            return
        }

        if (status != TextToSpeech.SUCCESS) {
            if (allowDefaultFallback && boundPackage.isNotBlank()) {
                Timber.w(
                    "System TTS engine '%s' failed init (status=%d); falling back to device default",
                    boundPackage,
                    status,
                )
                bindEngine(enginePackage = "", allowDefaultFallback = false)
            } else {
                callbacks?.onError(
                    utteranceId = null,
                    message = "Không thể khởi tạo bộ đọc giọng nói hệ thống.",
                    shouldFallbackToSystem = false,
                )
            }
            return
        }

        activeHandle = handle

        val viLocale =
            Locale
                .Builder()
                .setLanguage("vi")
                .setRegion("VN")
                .build()
        val langResult = handle.setLanguage(viLocale)
        val voices = handle.getOfflineVietnameseVoices()
        val hasVi =
            (
                langResult != TextToSpeech.LANG_MISSING_DATA &&
                    langResult != TextToSpeech.LANG_NOT_SUPPORTED
            ) ||
                voices.isNotEmpty()

        handle.setSpeechRate(speed.coerceIn(0.5f, 2.0f))
        handle.setPitch(pitch.coerceIn(0.5f, 2.0f))

        if (selectedVoiceId.isNotBlank()) {
            handle.setVoiceByName(selectedVoiceId)
        }

        val currentVoice = handle.getCurrentVoiceName()
        handle.setUtteranceListener(
            object : SystemUtteranceListener {
                override fun onStart(utteranceId: String) {
                    if (generation != initGeneration.get() || isShutdown.get()) return
                    callbacks?.onStart(utteranceId)
                }

                override fun onDone(utteranceId: String) {
                    if (generation != initGeneration.get() || isShutdown.get()) return
                    callbacks?.onDone(utteranceId)
                }

                override fun onError(utteranceId: String?) {
                    if (generation != initGeneration.get() || isShutdown.get()) return
                    callbacks?.onError(
                        utteranceId = utteranceId,
                        message = "Lỗi đọc giọng nói hệ thống.",
                        shouldFallbackToSystem = false,
                    )
                }
            },
        )

        activeEnginePackage = boundPackage
        isInitialized = true

        callbacks?.onReady(
            hasVietnameseVoice = hasVi,
            availableVoices = voices,
            currentVoiceId = currentVoice,
            errorMessage = if (!hasVi) "Thiết bị chưa cài giọng đọc tiếng Việt." else null,
        )
    }

    override fun speak(
        text: String,
        utteranceId: String,
    ) {
        val handle = activeHandle
        if (!isInitialized || handle == null) return
        val preprocessed = TtsTextPreprocessor.preprocess(text)
        if (preprocessed.isBlank()) {
            callbacks?.onDone(utteranceId)
            return
        }
        val result = handle.speak(preprocessed, utteranceId)
        if (result == TextToSpeech.ERROR) {
            callbacks?.onError(
                utteranceId = utteranceId,
                message = "Lỗi phát giọng nói hệ thống.",
                shouldFallbackToSystem = false,
            )
        }
    }

    override fun stop() {
        activeHandle?.stop()
    }

    override fun pause() {
        activeHandle?.stop()
    }

    override fun setSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.5f, 2.0f)
        this.speed = clamped
        if (isInitialized) {
            activeHandle?.setSpeechRate(clamped)
        }
    }

    override fun setPitch(pitch: Float) {
        val clamped = pitch.coerceIn(0.5f, 2.0f)
        this.pitch = clamped
        if (isInitialized) {
            activeHandle?.setPitch(clamped)
        }
    }

    override fun setVoice(voiceId: String): String {
        selectedVoiceId = voiceId
        val handle = activeHandle ?: return ""
        if (!isInitialized) return ""
        if (voiceId.isBlank()) {
            val viLocale =
                Locale
                    .Builder()
                    .setLanguage("vi")
                    .setRegion("VN")
                    .build()
            handle.setLanguage(viLocale)
            return handle.getCurrentVoiceName()
        }
        handle.setVoiceByName(voiceId)
        return handle.getCurrentVoiceName().ifBlank { voiceId }
    }

    override fun shutdown() {
        isShutdown.set(true)
        initGeneration.incrementAndGet()
        isInitialized = false
        releaseActiveHandle()
        callbacks = null
    }

    private fun releaseActiveHandle() {
        val previous = activeHandle
        activeHandle = null
        previous?.shutdown()
    }
}
