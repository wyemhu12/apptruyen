package com.personal.apptruyen.tts

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Binder
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.view.KeyEvent
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.personal.apptruyen.MainActivity
import com.personal.apptruyen.R
import com.personal.apptruyen.data.local.SettingsKeys
import com.personal.apptruyen.data.local.getIntSafe
import com.personal.apptruyen.di.ApplicationScope
import com.personal.apptruyen.tts.vieneu.AudioTrackStreamPlayer
import com.personal.apptruyen.tts.vieneu.ISeaG2pPhonemizer
import com.personal.apptruyen.tts.vieneu.IVieNeuModelManager
import com.personal.apptruyen.tts.vieneu.IVieNeuSynthesizer
import com.personal.apptruyen.tts.vieneu.VieNeuTtsBackend
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import timber.log.Timber
import java.util.Locale
import javax.inject.Inject

/**
 * Media3 [MediaSessionService] cho phát âm thanh TTS chạy nền.
 * Tích hợp [DefaultMediaNotificationProvider], [TtsPlayer] (SimpleBasePlayer) và [TtsPlaybackStateMachine].
 */
@AndroidEntryPoint
@OptIn(UnstableApi::class)
class TtsService : MediaSessionService() {

    data class TtsState(
        val isPlaying: Boolean = false,
        val isPaused: Boolean = false,
        val speed: Float = 1.0f,
        val pitch: Float = 1.0f,
        val currentParagraph: Int = 0,
        val totalParagraphs: Int = 0,
        val isInitialized: Boolean = false,
        val hasVietnameseVoice: Boolean = false,
        val errorMessage: String? = null,
        val chapterTitle: String = "",
        val availableVoices: List<String> = emptyList(),
        val availableVoiceOptions: ImmutableList<TtsVoiceOption> = persistentListOf(),
        val currentVoiceName: String = "",
        val configuredEngineMode: TtsEngineMode = TtsEngineMode.SYSTEM,
        val activeEngineMode: TtsEngineMode = TtsEngineMode.SYSTEM,
        val activeSystemEnginePackage: String = "",
        val isEngineLoading: Boolean = false,
    )

    /**
     * Sự kiện phát ra khi người dùng nhấn chuyển chương từ notification hoặc tai nghe.
     */
    enum class ChapterSkipEvent { NONE, NEXT, PREV }

    private val _skipEvent = MutableStateFlow(ChapterSkipEvent.NONE)
    val skipEvent: StateFlow<ChapterSkipEvent> = _skipEvent.asStateFlow()

    fun consumeSkipEvent() {
        _skipEvent.value = ChapterSkipEvent.NONE
    }

    companion object {
        val SPEED_OPTIONS = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.3f, 1.35f, 1.4f, 1.5f, 1.75f, 2.0f)
        private const val MEDIA_BUTTON_DEBOUNCE_MS = 400L
        private const val WAKE_LOCK_TIMEOUT_MS = 60 * 60 * 1000L
    }

    @Inject
    lateinit var dataStore: DataStore<Preferences>

    @Inject
    lateinit var vieNeuModelManager: IVieNeuModelManager

    @Inject
    lateinit var vieNeuSynthesizer: IVieNeuSynthesizer

    @Inject
    lateinit var seaG2pPhonemizer: ISeaG2pPhonemizer

    @Inject
    @ApplicationScope
    lateinit var appScope: CoroutineScope

    private val binder = TtsBinder()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    internal val stateMachine =
        TtsPlaybackStateMachine(
            scope = serviceScope,
            onTimeout = { handleAutoAdvanceTimeout() },
        )

    private var activeBackend: TtsEngineBackend? = null
    private var systemBackend: SystemTtsBackend? = null
    private var vieNeuBackend: VieNeuTtsBackend? = null
    private var audioTrackStreamPlayer: AudioTrackStreamPlayer? = null
    private var activeFallbackNotice: String? = null

    private var configuredMode: TtsEngineMode = TtsEngineMode.SYSTEM
    private var configuredSystemEnginePackage: String = ""
    private var configuredSystemVoice: String = ""
    private var configuredVieNeuVoice: String = SettingsKeys.DEFAULT_VIENEU_VOICE
    private var configuredCpuThreads: Int = SettingsKeys.DEFAULT_TTS_CPU_THREADS
    private var isEngineHydrated: Boolean = false

    private var paragraphs: List<String> = emptyList()
    private var skippedParagraphIndices: Set<Int> = emptySet()
    private var currentIndex = 0
    private var wakeLock: PowerManager.WakeLock? = null
    private var mediaSession: MediaSession? = null
    private lateinit var ttsPlayer: TtsPlayer
    private var audioManager: AudioManager? = null
    private var audioFocusRequest: AudioFocusRequest? = null

    private var isVolumeDoublePressEnabled: Boolean = true
    private var isScreenReceiverRegistered: Boolean = false
    private var volumeDebounceRunnable: Runnable? = null
    private lateinit var hapticFeedbackHelper: TtsHapticFeedbackHelper
    private lateinit var volumeController: TtsVolumeDoublePressController

    private val screenStateReceiver =
        object : BroadcastReceiver() {
            override fun onReceive(
                context: Context?,
                intent: Intent?,
            ) {
                when (intent?.action) {
                    Intent.ACTION_SCREEN_OFF -> {
                        refreshPocketMode()
                    }
                    Intent.ACTION_SCREEN_ON -> {
                        if (::volumeController.isInitialized) {
                            volumeController.onScreenStateChanged(true)
                        }
                        refreshPocketMode()
                    }
                }
            }
        }

    // Silent MediaPlayer giữ định tuyến nút bấm tai nghe Bluetooth về process của ứng dụng
    private var silentPlayer: MediaPlayer? = null

    private val _state = MutableStateFlow(TtsState())
    val state: StateFlow<TtsState> = _state.asStateFlow()
    private var pendingPlayOnInit = false
    private var pendingSpeed: Float? = null
    private var pendingPitch: Float? = null
    private var pendingVoice: Pair<TtsEngineMode, String>? = null

    inner class TtsBinder : Binder() {
        fun getService(): TtsService = this@TtsService
    }

    override fun onBind(intent: Intent?): IBinder? = super.onBind(intent) ?: binder

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    override fun onCreate() {
        super.onCreate()
        audioManager = getSystemService(AudioManager::class.java)
        hapticFeedbackHelper = TtsHapticFeedbackHelper(this)
        volumeController =
            TtsVolumeDoublePressController(
                timeProvider = SystemClock::uptimeMillis,
                scheduleAction = { delayMs, action ->
                    volumeDebounceRunnable?.let { mainHandler.removeCallbacks(it) }
                    val runnable = Runnable { action() }
                    volumeDebounceRunnable = runnable
                    mainHandler.postDelayed(runnable, delayMs)
                },
                cancelScheduled = {
                    volumeDebounceRunnable?.let { mainHandler.removeCallbacks(it) }
                    volumeDebounceRunnable = null
                },
                onDoublePressUp = { skipNext() },
                onDoublePressDown = {
                    when (TtsPocketModePolicy.resolveDoublePressDownAction(stateMachine.state)) {
                        TtsPocketModePolicy.DoublePressDownAction.PAUSE -> pause()
                        TtsPocketModePolicy.DoublePressDownAction.PLAY -> play()
                        TtsPocketModePolicy.DoublePressDownAction.NONE -> Unit
                    }
                },
                onSinglePressAdjustVolume = { direction, flags ->
                    audioManager?.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, flags)
                    if (::ttsPlayer.isInitialized) {
                        val maxVol = (audioManager?.getStreamMaxVolume(AudioManager.STREAM_MUSIC) ?: 15).coerceAtLeast(1)
                        val curVol = (audioManager?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: 0).coerceIn(0, maxVol)
                        ttsPlayer.updateDeviceVolume(curVol, maxVol)
                    }
                },
                isScreenOff = { isScreenCurrentlyOff() },
                isSessionActive = { TtsPocketModePolicy.isSessionActive(stateMachine.state) },
                isFeatureEnabled = { isVolumeDoublePressEnabled },
                onHapticFeedback = { hapticFeedbackHelper.vibrateDoublePressFeedback() },
            )
        setMediaNotificationProvider(
            DefaultMediaNotificationProvider(this).apply {
                setSmallIcon(R.drawable.ic_notification)
            },
        )
        setupMediaSession()
        registerScreenStateReceiver()
        observeVolumeDoublePressSetting()
        observeTtsEngineConfig()
    }

    private fun registerScreenStateReceiver() {
        if (isScreenReceiverRegistered) return
        try {
            val filter =
                IntentFilter().apply {
                    addAction(Intent.ACTION_SCREEN_OFF)
                    addAction(Intent.ACTION_SCREEN_ON)
                }
            ContextCompat.registerReceiver(
                this,
                screenStateReceiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            isScreenReceiverRegistered = true
        } catch (e: Exception) {
            Timber.w(e, "Failed to register screenStateReceiver")
        }
    }

    private fun observeVolumeDoublePressSetting() {
        if (!::dataStore.isInitialized) return
        serviceScope.launch {
            dataStore.data
                .map { it[SettingsKeys.TTS_VOLUME_DOUBLE_PRESS_ENABLED] ?: true }
                .distinctUntilChanged()
                .collect { enabled ->
                    isVolumeDoublePressEnabled = enabled
                    refreshPocketMode()
                }
        }
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        super.onStartCommand(intent, flags, startId)
        if (intent == null && paragraphs.isEmpty() && !stateMachine.isActiveOrBuffering) {
            stopSelf(startId)
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        mediaButtonHandler.removeCallbacksAndMessages(null)
        stateMachine.onStopRequested()
        serviceScope.cancel()
        if (::volumeController.isInitialized) {
            volumeController.reset()
        }
        if (isScreenReceiverRegistered) {
            try {
                unregisterReceiver(screenStateReceiver)
            } catch (_: IllegalArgumentException) {
            }
            isScreenReceiverRegistered = false
        }
        stopSilentPlayer()
        abandonAudioFocus()
        releaseWakeLock()
        mediaSession?.run {
            player.release()
            release()
        }
        mediaSession = null
        vieNeuBackend?.shutdown()
        vieNeuBackend = null
        audioTrackStreamPlayer?.release()
        audioTrackStreamPlayer = null
        systemBackend?.shutdown()
        systemBackend = null
        activeBackend = null
        // Clear handlers a second time in case a backend binder thread posted during shutdown
        mainHandler.removeCallbacksAndMessages(null)
        mediaButtonHandler.removeCallbacksAndMessages(null)
        if (::vieNeuSynthesizer.isInitialized && ::seaG2pPhonemizer.isInitialized && ::appScope.isInitialized) {
            val synthGen = vieNeuSynthesizer.currentLoadGeneration()
            val g2pGen = seaG2pPhonemizer.currentSessionGeneration()
            appScope.launch(Dispatchers.IO) {
                vieNeuSynthesizer.unloadIfGenerationMatches(synthGen)
                seaG2pPhonemizer.closeIfGenerationMatches(g2pGen)
            }
        }
        super.onDestroy()
    }

    // ============ TTS Engine Strategy & Hydration ============

    private data class TtsEngineConfigSnapshot(
        val mode: TtsEngineMode,
        val systemEnginePackage: String,
        val systemVoice: String,
        val vieNeuVoice: String,
        val cpuThreads: Int,
        val speed: Float,
        val pitch: Float,
    )

    private fun observeTtsEngineConfig() {
        if (!::dataStore.isInitialized) {
            activateBackend(TtsEngineMode.SYSTEM, isRuntimeSwitch = false)
            return
        }
        serviceScope.launch {
            dataStore.data
                .map { prefs ->
                    TtsEngineConfigSnapshot(
                        mode = TtsEngineMode.fromStorage(prefs[SettingsKeys.TTS_ENGINE_MODE]),
                        systemEnginePackage = SettingsKeys.sanitizeSystemTtsEngine(prefs[SettingsKeys.TTS_SYSTEM_ENGINE]),
                        systemVoice = prefs[SettingsKeys.TTS_VOICE].orEmpty(),
                        vieNeuVoice = SettingsKeys.sanitizeVieNeuVoiceId(prefs[SettingsKeys.TTS_VIENEU_VOICE]),
                        cpuThreads =
                            SettingsKeys.sanitizeCpuThreads(
                                prefs.getIntSafe(
                                    SettingsKeys.TTS_CPU_THREADS,
                                    SettingsKeys.DEFAULT_TTS_CPU_THREADS,
                                ),
                            ),
                        speed = (prefs[SettingsKeys.TTS_SPEED] ?: 1.0f).coerceIn(0.5f, 2.0f),
                        pitch = (prefs[SettingsKeys.TTS_PITCH] ?: 1.0f).coerceIn(0.5f, 2.0f),
                    )
                }.distinctUntilChanged()
                .collect { cfg ->
                    if (!isEngineHydrated) {
                        // Initial hydration: never call stop() and preserve pendingPlayOnInit / pendingSpeed / pendingPitch / pendingVoice
                        isEngineHydrated = true
                        configuredMode = cfg.mode
                        configuredSystemEnginePackage = cfg.systemEnginePackage
                        configuredSystemVoice = cfg.systemVoice
                        configuredVieNeuVoice = cfg.vieNeuVoice
                        configuredCpuThreads = cfg.cpuThreads
                        if (pendingSpeed == null) {
                            _state.value = _state.value.copy(speed = cfg.speed)
                        }
                        if (pendingPitch == null) {
                            _state.value = _state.value.copy(pitch = cfg.pitch)
                        }
                        activateBackend(cfg.mode, isRuntimeSwitch = false)
                        return@collect
                    }

                    val modeChanged = cfg.mode != configuredMode
                    val sysEngineChanged = cfg.systemEnginePackage != configuredSystemEnginePackage
                    val threadsChanged = cfg.cpuThreads != configuredCpuThreads
                    val sysVoiceChanged = cfg.systemVoice != configuredSystemVoice
                    val vieNeuVoiceChanged = cfg.vieNeuVoice != configuredVieNeuVoice

                    configuredMode = cfg.mode
                    configuredSystemEnginePackage = cfg.systemEnginePackage
                    configuredSystemVoice = cfg.systemVoice
                    configuredVieNeuVoice = cfg.vieNeuVoice
                    configuredCpuThreads = cfg.cpuThreads

                    if (modeChanged || (cfg.mode == TtsEngineMode.SYSTEM && sysEngineChanged)) {
                        activeFallbackNotice = null
                        stop()
                        activateBackend(cfg.mode, isRuntimeSwitch = true)
                        return@collect
                    }

                    if (threadsChanged) {
                        vieNeuBackend?.setCpuThreads(cfg.cpuThreads)
                    }
                    if (vieNeuVoiceChanged && _state.value.activeEngineMode == TtsEngineMode.VIENEU_TURBO) {
                        setVoice(cfg.vieNeuVoice, TtsEngineMode.VIENEU_TURBO)
                    }
                    if (sysVoiceChanged && _state.value.activeEngineMode == TtsEngineMode.SYSTEM) {
                        setVoice(cfg.systemVoice, TtsEngineMode.SYSTEM)
                    }
                }
        }
    }

    private fun activateBackend(
        targetMode: TtsEngineMode,
        isRuntimeSwitch: Boolean,
    ) {
        if (isRuntimeSwitch) {
            pendingPlayOnInit = false
        }
        teardownActiveBackend()

        _state.value =
            _state.value.copy(
                isInitialized = false,
                isEngineLoading = true,
                configuredEngineMode = configuredMode,
                activeEngineMode = targetMode,
                activeSystemEnginePackage = if (targetMode == TtsEngineMode.SYSTEM) configuredSystemEnginePackage else "",
                errorMessage = activeFallbackNotice,
            )

        val callbacks = createBackendCallbacks(targetMode)
        val initialSpeed = (pendingSpeed ?: _state.value.speed).coerceIn(0.5f, 2.0f)
        val initialPitch = (pendingPitch ?: _state.value.pitch).coerceIn(0.5f, 2.0f)

        when (targetMode) {
            TtsEngineMode.VIENEU_TURBO -> {
                if (!::vieNeuModelManager.isInitialized ||
                    !::vieNeuSynthesizer.isInitialized ||
                    !::seaG2pPhonemizer.isInitialized
                ) {
                    handleBackendFallbackToSystem(
                        "Bộ đọc VieNeu-TTS chưa sẵn sàng. Đã tự động chuyển sang bộ đọc hệ thống.",
                    )
                    return
                }
                val player = AudioTrackStreamPlayer(isScreenOffProvider = { isScreenCurrentlyOff() })
                audioTrackStreamPlayer = player
                val backend =
                    VieNeuTtsBackend(
                        modelManager = vieNeuModelManager,
                        synthesizer = vieNeuSynthesizer,
                        phonemizer = seaG2pPhonemizer,
                        audioPlayer = player,
                        serviceScope = serviceScope,
                        isScreenOffProvider = { isScreenCurrentlyOff() },
                    ).apply {
                        setCpuThreads(configuredCpuThreads)
                        setSpeed(initialSpeed)
                        setPitch(initialPitch)
                        setVoice(configuredVieNeuVoice)
                    }
                vieNeuBackend = backend
                activeBackend = backend
                syncSilentPlayerState()
                backend.initialize(callbacks)
            }
            TtsEngineMode.SYSTEM -> {
                val backend =
                    SystemTtsBackend(applicationContext).apply {
                        setEnginePackage(configuredSystemEnginePackage)
                        setSpeed(initialSpeed)
                        setPitch(initialPitch)
                        if (configuredSystemVoice.isNotBlank()) {
                            setVoice(configuredSystemVoice)
                        }
                    }
                systemBackend = backend
                activeBackend = backend
                backend.initialize(callbacks)
            }
        }
    }

    private fun teardownActiveBackend() {
        vieNeuBackend?.shutdown()
        vieNeuBackend = null
        audioTrackStreamPlayer?.release()
        audioTrackStreamPlayer = null
        systemBackend?.shutdown()
        systemBackend = null
        activeBackend = null
    }

    private fun handleBackendFallbackToSystem(fallbackMessage: String) {
        activeFallbackNotice = fallbackMessage
        val shouldResumePlay = pendingPlayOnInit || _state.value.isPlaying
        pendingPlayOnInit = shouldResumePlay
        activateBackend(TtsEngineMode.SYSTEM, isRuntimeSwitch = false)
    }

    private fun createBackendCallbacks(backendMode: TtsEngineMode): TtsEngineCallbacks =
        object : TtsEngineCallbacks {
            override fun onReady(
                hasVietnameseVoice: Boolean,
                availableVoices: List<TtsVoiceOption>,
                currentVoiceId: String,
                errorMessage: String?,
            ) {
                mainHandler.post {
                    if (activeBackend?.mode != backendMode) return@post

                    val initialSpeed = (pendingSpeed ?: _state.value.speed).coerceIn(0.5f, 2.0f)
                    pendingSpeed = null
                    activeBackend?.setSpeed(initialSpeed)

                    val initialPitch = (pendingPitch ?: _state.value.pitch).coerceIn(0.5f, 2.0f)
                    pendingPitch = null
                    activeBackend?.setPitch(initialPitch)

                    val voiceOptions = availableVoices.toImmutableList()
                    val resolvedError = errorMessage ?: activeFallbackNotice

                    _state.value =
                        _state.value.copy(
                            isInitialized = true,
                            isEngineLoading = false,
                            hasVietnameseVoice = hasVietnameseVoice,
                            errorMessage = resolvedError,
                            availableVoices = availableVoices.map { it.id },
                            availableVoiceOptions = voiceOptions,
                            currentVoiceName = currentVoiceId,
                            speed = initialSpeed,
                            pitch = initialPitch,
                            configuredEngineMode = configuredMode,
                            activeEngineMode = backendMode,
                            activeSystemEnginePackage =
                                if (backendMode == TtsEngineMode.SYSTEM) {
                                    systemBackend?.activeEnginePackage().orEmpty()
                                } else {
                                    ""
                                },
                        )

                    pendingVoice?.let { (queuedMode, queuedVoice) ->
                        pendingVoice = null
                        if (queuedMode == backendMode) {
                            setVoice(queuedVoice, queuedMode)
                        }
                    }

                    if (pendingPlayOnInit && paragraphs.isNotEmpty()) {
                        pendingPlayOnInit = false
                        speakCurrent()
                    }
                }
            }

            override fun onStart(utteranceId: String) {
                mainHandler.post {
                    if (activeBackend?.mode != backendMode) return@post
                    _state.value = _state.value.copy(isPlaying = true, isPaused = false)
                    syncPlayerState()
                }
            }

            override fun onDone(utteranceId: String) {
                mainHandler.post {
                    if (activeBackend?.mode != backendMode) return@post
                    if (!TtsPlaybackStateMachine.shouldProcessUtteranceDone(
                            utteranceId = utteranceId,
                            currentParagraphIndex = currentIndex,
                            isPlaying = _state.value.isPlaying,
                        )
                    ) {
                        Timber.d(
                            "Ignoring stale TTS onDone(utteranceId=%s, currentIndex=%d, isPlaying=%b)",
                            utteranceId,
                            currentIndex,
                            _state.value.isPlaying,
                        )
                        return@post
                    }
                    val nextIndex =
                        TtsPlaybackStateMachine.findNextSpeakableIndex(
                            fromIndex = currentIndex + 1,
                            totalParagraphs = paragraphs.size,
                            skippedIndices = skippedParagraphIndices,
                        )
                    if (nextIndex != null) {
                        currentIndex = nextIndex
                        _state.value = _state.value.copy(currentParagraph = currentIndex)
                        syncPlayerState()
                        speakCurrent()
                    } else {
                        finishChapterForAutoAdvance()
                    }
                }
            }

            override fun onError(
                utteranceId: String?,
                message: String,
                shouldFallbackToSystem: Boolean,
            ) {
                mainHandler.post {
                    if (activeBackend?.mode != backendMode) return@post
                    if (shouldFallbackToSystem && backendMode == TtsEngineMode.VIENEU_TURBO) {
                        Timber.w("VieNeu-TTS fallback to System TTS: %s", message)
                        handleBackendFallbackToSystem(message)
                        return@post
                    }
                    if (utteranceId != null && !stateMachine.isActiveOrBuffering && !_state.value.isPlaying) {
                        Timber.d("Ignoring TTS onError(%s) while not active/playing", utteranceId)
                        return@post
                    }
                    Timber.e("TTS error at paragraph %d (utterance=%s): %s", currentIndex, utteranceId, message)
                    stateMachine.onStopRequested()
                    stopSilentPlayer()
                    abandonAudioFocus()
                    releaseWakeLock()
                    _state.value =
                        _state.value.copy(
                            isInitialized = utteranceId != null && _state.value.isInitialized,
                            isEngineLoading = false,
                            isPlaying = false,
                            isPaused = false,
                            errorMessage = message,
                        )
                    syncPlayerState()
                }
            }
        }

    private fun handleAutoAdvanceTimeout() {
        stopSilentPlayer()
        abandonAudioFocus()
        releaseWakeLock()
        syncPlayerState()
    }

    private fun finishChapterForAutoAdvance(chapterTitleOverride: String? = null) {
        currentIndex = (paragraphs.size - 1).coerceAtLeast(0)
        _state.value =
            _state.value.copy(
                currentParagraph = currentIndex,
                totalParagraphs = paragraphs.size,
                isPlaying = false,
                isPaused = false,
                chapterTitle = chapterTitleOverride ?: _state.value.chapterTitle,
            )
        stateMachine.startAutoAdvanceBuffering()
        syncPlayerState()
    }

    // ============ Public API ============

    fun setSkippedParagraphIndices(indices: Set<Int>) {
        skippedParagraphIndices = indices.filter { it in paragraphs.indices }.toSet()
    }

    fun setContent(
        text: String,
        chapterTitle: String = "",
    ) {
        stop()
        paragraphs = TtsManager.splitIntoParagraphs(text)
        skippedParagraphIndices = emptySet()
        currentIndex = 0
        _state.value =
            _state.value.copy(
                currentParagraph = 0,
                totalParagraphs = paragraphs.size,
                isPlaying = false,
                isPaused = false,
                chapterTitle = chapterTitle,
            )
        syncPlayerState()
    }

    /**
     * Nạp nội dung chương mới cho luồng chuyển chương tự động (auto-advance).
     * Không gọi stop() để duy trì phiên Media3 Foreground Service liền mạch.
     * Tuyệt đối không tự gọi play() tại đây; lệnh play() đến từ ReaderViewModel ngay sau đó.
     */
    fun setContentForAutoAdvance(
        text: String,
        chapterTitle: String = "",
    ) {
        activeBackend?.stop()
        paragraphs = TtsManager.splitIntoParagraphs(text)
        skippedParagraphIndices = emptySet()
        currentIndex = 0
        _state.value =
            _state.value.copy(
                currentParagraph = 0,
                totalParagraphs = paragraphs.size,
                isPlaying = false,
                isPaused = false,
                chapterTitle = chapterTitle,
            )
        stateMachine.onAutoAdvanceContentLoaded()
        syncPlayerState()
    }

    /**
     * Nạp nội dung chương mới ở trạng thái tạm dừng (isPaused = true) khi người dùng chuyển chương lúc đang pause.
     * Không gọi stop() để giữ nguyên thanh điều khiển TTS và phiên Media3.
     */
    fun setContentPaused(
        text: String,
        chapterTitle: String = "",
    ) {
        activeBackend?.stop()
        paragraphs = TtsManager.splitIntoParagraphs(text)
        skippedParagraphIndices = emptySet()
        currentIndex = 0
        _state.value =
            _state.value.copy(
                currentParagraph = 0,
                totalParagraphs = paragraphs.size,
                isPlaying = false,
                isPaused = true,
                chapterTitle = chapterTitle,
            )
        stateMachine.onPauseRequested()
        syncPlayerState()
    }

    /**
     * Cập nhật nội dung chương tại chỗ khi người dùng thay đổi cài đặt xử lý văn bản (AutoFormat, TextReplacement, SkipAuthorNote)
     * mà không gọi stop(), bảo toàn vị trí đoạn hiện tại và trạng thái isPlaying / isPaused.
     */
    fun updateContentPreservingState(
        text: String,
        chapterTitle: String = "",
        targetIndex: Int,
    ) {
        updateContentPreservingState(
            text = text,
            chapterTitle = chapterTitle,
            targetIndex = targetIndex,
            skippedIndices = emptySet(),
        )
    }

    /**
     * Atomically replaces chapter content and inline-skipped paragraph indices before resuming speech.
     */
    fun updateContentPreservingState(
        text: String,
        chapterTitle: String = "",
        targetIndex: Int,
        skippedIndices: Set<Int>,
    ) {
        val wasPlaying = _state.value.isPlaying
        val wasPaused = _state.value.isPaused
        activeBackend?.stop()
        paragraphs = TtsManager.splitIntoParagraphs(text)
        skippedParagraphIndices = skippedIndices.filter { it in paragraphs.indices }.toSet()
        val clampedTarget = targetIndex.coerceIn(0, (paragraphs.size - 1).coerceAtLeast(0))
        val resolvedIndex =
            TtsPlaybackStateMachine.findNextSpeakableIndex(
                fromIndex = clampedTarget,
                totalParagraphs = paragraphs.size,
                skippedIndices = skippedParagraphIndices,
            )
        if (resolvedIndex == null) {
            if (wasPlaying) {
                finishChapterForAutoAdvance(chapterTitleOverride = chapterTitle)
            } else {
                currentIndex = clampedTarget
                _state.value =
                    _state.value.copy(
                        currentParagraph = currentIndex,
                        totalParagraphs = paragraphs.size,
                        isPlaying = false,
                        isPaused = wasPaused,
                        chapterTitle = chapterTitle,
                    )
                syncPlayerState()
            }
            return
        }
        currentIndex = resolvedIndex
        _state.value =
            _state.value.copy(
                currentParagraph = currentIndex,
                totalParagraphs = paragraphs.size,
                isPlaying = wasPlaying,
                isPaused = wasPaused,
                chapterTitle = chapterTitle,
            )
        syncPlayerState()
        if (wasPlaying) {
            speakCurrent()
        }
    }

    fun play() {
        if (paragraphs.isEmpty()) return
        if (!stateMachine.onPlayRequested()) {
            syncPlayerState()
            return
        }
        val nextIndex =
            TtsPlaybackStateMachine.findNextSpeakableIndex(
                fromIndex = currentIndex,
                totalParagraphs = paragraphs.size,
                skippedIndices = skippedParagraphIndices,
            )
        if (nextIndex == null) {
            val wasAlreadyPlaying = _state.value.isPlaying
            if (wasAlreadyPlaying) {
                finishChapterForAutoAdvance()
            } else {
                _state.value =
                    _state.value.copy(
                        currentParagraph = (paragraphs.size - 1).coerceAtLeast(0),
                        isPlaying = true,
                        isPaused = false,
                    )
                acquireWakeLock()
                requestAudioFocus()
                syncSilentPlayerState()
                syncPlayerState()
                mainHandler.post {
                    if (_state.value.isPlaying && stateMachine.state == TtsPlaybackStateMachine.State.Playing) {
                        finishChapterForAutoAdvance()
                    }
                }
            }
            return
        }
        currentIndex = nextIndex
        _state.value = _state.value.copy(currentParagraph = currentIndex, isPlaying = true, isPaused = false)
        acquireWakeLock()
        requestAudioFocus()
        syncSilentPlayerState()
        syncPlayerState()
        speakCurrent()
    }

    fun pause() {
        stateMachine.onPauseRequested()
        activeBackend?.pause()
        _state.value = _state.value.copy(isPlaying = false, isPaused = true)
        syncPlayerState()
    }

    fun stop() {
        stateMachine.onStopRequested()
        activeBackend?.stop()
        currentIndex = 0
        _state.value =
            _state.value.copy(
                isPlaying = false,
                isPaused = false,
                currentParagraph = 0,
            )
        stopSilentPlayer()
        abandonAudioFocus()
        releaseWakeLock()
        syncPlayerState()
    }

    fun nextParagraph() {
        val targetIndex =
            TtsPlaybackStateMachine.findNextSpeakableIndex(
                fromIndex = currentIndex + 1,
                totalParagraphs = paragraphs.size,
                skippedIndices = skippedParagraphIndices,
            ) ?: return
        if (_state.value.isPlaying || _state.value.isPaused) {
            seekAndPlay(targetIndex)
        } else {
            activeBackend?.stop()
            currentIndex = targetIndex
            _state.value = _state.value.copy(currentParagraph = currentIndex)
            syncPlayerState()
        }
    }

    fun prevParagraph() {
        val targetIndex =
            TtsPlaybackStateMachine.findPrevSpeakableIndex(
                fromIndex = currentIndex - 1,
                skippedIndices = skippedParagraphIndices,
            ) ?: return
        if (_state.value.isPlaying || _state.value.isPaused) {
            seekAndPlay(targetIndex)
        } else {
            activeBackend?.stop()
            currentIndex = targetIndex
            _state.value = _state.value.copy(currentParagraph = currentIndex)
            syncPlayerState()
        }
    }

    fun skipNext() {
        _skipEvent.value = ChapterSkipEvent.NEXT
    }

    fun skipPrev() {
        _skipEvent.value = ChapterSkipEvent.PREV
    }

    fun setSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.5f, 2.0f)
        _state.value = _state.value.copy(speed = clamped)
        if (!_state.value.isInitialized) {
            pendingSpeed = clamped
            return
        }
        activeBackend?.setSpeed(clamped)
        syncPlayerState()
    }

    fun cycleSpeed() {
        val current = _state.value.speed
        val nextIndex = SPEED_OPTIONS.indexOfFirst { it > current + 0.001f }
        val next = if (nextIndex >= 0) SPEED_OPTIONS[nextIndex] else SPEED_OPTIONS[0]
        setSpeed(next)
    }

    fun setPitch(pitch: Float) {
        val clamped = pitch.coerceIn(0.5f, 2.0f)
        _state.value = _state.value.copy(pitch = clamped)
        if (!_state.value.isInitialized) {
            pendingPitch = clamped
            return
        }
        activeBackend?.setPitch(clamped)
        syncPlayerState()
    }

    fun setVoice(voiceName: String) {
        setVoice(voiceName, _state.value.activeEngineMode)
    }

    fun setVoice(
        voiceName: String,
        engineMode: TtsEngineMode,
    ) {
        if (!_state.value.isInitialized) {
            pendingVoice = engineMode to voiceName
            return
        }
        if (engineMode != _state.value.activeEngineMode) {
            Timber.d(
                "Ignoring voice '%s' for mode=%s while activeEngineMode=%s",
                voiceName,
                engineMode,
                _state.value.activeEngineMode,
            )
            return
        }
        val applied = activeBackend?.setVoice(voiceName) ?: voiceName
        _state.value = _state.value.copy(currentVoiceName = applied)
    }

    fun seekToParagraph(index: Int) {
        if (index in paragraphs.indices) {
            activeBackend?.stop()
            currentIndex = index
            _state.value = _state.value.copy(currentParagraph = currentIndex)
            syncPlayerState()
            if (_state.value.isPlaying) {
                speakCurrent()
            }
        }
    }

    fun seekAndPlay(index: Int) {
        if (index in paragraphs.indices) {
            if (index in skippedParagraphIndices) {
                skippedParagraphIndices = skippedParagraphIndices - index
            }
            stateMachine.onStopRequested()
            stateMachine.onPlayRequested()
            activeBackend?.stop()
            currentIndex = index
            _state.value = _state.value.copy(currentParagraph = currentIndex, isPlaying = true, isPaused = false)
            acquireWakeLock()
            requestAudioFocus()
            syncSilentPlayerState()
            syncPlayerState()
            speakCurrent()
        }
    }

    private fun speakCurrent() {
        if (!_state.value.isInitialized) {
            pendingPlayOnInit = true
            return
        }
        while (currentIndex in paragraphs.indices) {
            if (currentIndex in skippedParagraphIndices) {
                currentIndex++
                continue
            }
            val rawParagraph = paragraphs[currentIndex]
            if (rawParagraph.isBlank()) {
                currentIndex++
                continue
            }
            if (_state.value.currentParagraph != currentIndex) {
                _state.value = _state.value.copy(currentParagraph = currentIndex)
                syncPlayerState()
            }
            activeBackend?.speak(rawParagraph, "paragraph_$currentIndex")
            return
        }
        if (_state.value.isPlaying) {
            mainHandler.post {
                if (_state.value.isPlaying && stateMachine.state == TtsPlaybackStateMachine.State.Playing) {
                    finishChapterForAutoAdvance()
                }
            }
        }
    }

    // ============ Silent Player ============

    private fun syncSilentPlayerState() {
        val mode = activeBackend?.mode ?: _state.value.activeEngineMode
        if (TtsPocketModePolicy.shouldRunSilentPlayer(mode, stateMachine.state)) {
            startSilentPlayer()
        } else {
            stopSilentPlayer()
        }
    }

    private fun startSilentPlayer() {
        if (silentPlayer != null) return
        try {
            silentPlayer =
                MediaPlayer.create(this, R.raw.silence)?.apply {
                    isLooping = true
                    setVolume(0f, 0f)
                    start()
                }
        } catch (e: Exception) {
            Timber.w(e, "Silent player failed")
        }
    }

    private fun stopSilentPlayer() {
        try {
            silentPlayer?.apply {
                if (isPlaying) stop()
                release()
            }
        } catch (_: Exception) {
            try {
                silentPlayer?.release()
            } catch (_: Exception) {
            }
        }
        silentPlayer = null
    }

    // ============ Audio Focus ============

    private fun requestAudioFocus() {
        if (audioFocusRequest != null) return
        audioFocusRequest =
            AudioFocusRequest
                .Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(
                    AudioAttributes
                        .Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build(),
                ).setWillPauseWhenDucked(true)
                .setOnAudioFocusChangeListener { focusChange ->
                    when (focusChange) {
                        AudioManager.AUDIOFOCUS_LOSS,
                        AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
                        -> {
                            if (stateMachine.isActiveOrBuffering) pause()
                        }
                    }
                }.build()
        audioFocusRequest?.let { audioManager?.requestAudioFocus(it) }
    }

    private fun abandonAudioFocus() {
        audioFocusRequest?.let { audioManager?.abandonAudioFocusRequest(it) }
        audioFocusRequest = null
    }

    // ============ Media3 MediaSession ============

    private var mediaButtonClickCount = 0
    private val mediaButtonHandler = Handler(Looper.getMainLooper())
    private val mediaButtonRunnable =
        Runnable {
            when (mediaButtonClickCount) {
                1 -> {
                    if (stateMachine.isActiveOrBuffering) pause() else play()
                }
                2 -> skipNext()
                else -> skipPrev()
            }
            mediaButtonClickCount = 0
        }

    @Suppress("DEPRECATION")
    private fun getKeyEvent(intent: Intent?): KeyEvent? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent?.getParcelableExtra(Intent.EXTRA_KEY_EVENT, KeyEvent::class.java)
        } else {
            intent?.getParcelableExtra(Intent.EXTRA_KEY_EVENT)
        }

    private fun setupMediaSession() {
        ttsPlayer =
            TtsPlayer(
                onPlayCommand = { play() },
                onPauseCommand = { pause() },
                onStopCommand = {
                    stop()
                    stopSelf()
                },
                onSkipNextCommand = { skipNext() },
                onSkipPrevCommand = { skipPrev() },
                onSpeedPitchCommand = { speed, pitch ->
                    setSpeed(speed)
                    setPitch(pitch)
                },
                onAdjustVolumeCommand = { direction, flags ->
                    handlePocketVolumeAdjust(direction, flags)
                },
            )

        val openIntent =
            PendingIntent.getActivity(
                this,
                0,
                Intent(this, MainActivity::class.java).apply {
                    action = Intent.ACTION_MAIN
                    addCategory(Intent.CATEGORY_LAUNCHER)
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

        mediaSession =
            MediaSession
                .Builder(this, ttsPlayer)
                .setSessionActivity(openIntent)
                .setCallback(
                    object : MediaSession.Callback {
                        override fun onConnect(
                            session: MediaSession,
                            controller: MediaSession.ControllerInfo,
                        ): MediaSession.ConnectionResult =
                            if (session.isMediaNotificationController(controller) ||
                                controller.isTrusted ||
                                controller.packageName == packageName
                            ) {
                                MediaSession.ConnectionResult
                                    .AcceptedResultBuilder(session)
                                    .setAvailablePlayerCommands(TtsPlayer.AVAILABLE_COMMANDS)
                                    .build()
                            } else {
                                MediaSession.ConnectionResult.reject()
                            }

                        override fun onMediaButtonEvent(
                            session: MediaSession,
                            controllerInfo: MediaSession.ControllerInfo,
                            intent: Intent,
                        ): Boolean = handleMediaButtonKeyEvent(intent)
                    },
                ).build()
    }

    private fun handleMediaButtonKeyEvent(mediaButtonEvent: Intent): Boolean {
        val event = getKeyEvent(mediaButtonEvent) ?: return false
        if (event.action != KeyEvent.ACTION_DOWN) return true

        return when (event.keyCode) {
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
            KeyEvent.KEYCODE_HEADSETHOOK,
            -> {
                mediaButtonClickCount++
                mediaButtonHandler.removeCallbacks(mediaButtonRunnable)
                mediaButtonHandler.postDelayed(mediaButtonRunnable, MEDIA_BUTTON_DEBOUNCE_MS)
                true
            }
            KeyEvent.KEYCODE_MEDIA_NEXT -> {
                skipNext()
                true
            }
            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                skipPrev()
                true
            }
            KeyEvent.KEYCODE_MEDIA_PLAY -> {
                play()
                true
            }
            KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                pause()
                true
            }
            else -> false
        }
    }

    private fun syncPlayerState() {
        if (!::ttsPlayer.isInitialized) return
        val currentState = _state.value
        val paragraph = (currentState.currentParagraph + 1).coerceAtMost(currentState.totalParagraphs.coerceAtLeast(1))
        val total = currentState.totalParagraphs
        val subtitle =
            if (total > 0) {
                "Đoạn $paragraph/$total • ${String.format(Locale.US, "%.2f", currentState.speed)}x"
            } else {
                "TTS"
            }

        val playerState =
            when (stateMachine.state) {
                TtsPlaybackStateMachine.State.Playing -> Player.STATE_READY
                TtsPlaybackStateMachine.State.Paused,
                TtsPlaybackStateMachine.State.PausedDuringAutoAdvance,
                -> Player.STATE_READY
                TtsPlaybackStateMachine.State.BufferingAutoAdvance -> Player.STATE_BUFFERING
                TtsPlaybackStateMachine.State.Ended -> Player.STATE_ENDED
                TtsPlaybackStateMachine.State.Idle -> Player.STATE_IDLE
            }

        try {
            ttsPlayer.updatePlaybackState(
                playbackState = playerState,
                playWhenReady = stateMachine.playWhenReady,
                speed = currentState.speed,
                pitch = currentState.pitch,
                title = currentState.chapterTitle.ifBlank { "Đọc Truyện" },
                subtitle = subtitle,
            )
            refreshPocketMode()
            syncSilentPlayerState()
        } catch (e: Exception) {
            Timber.w(e, "Failed to update Media3 player state")
        }
    }

    private fun handlePocketVolumeAdjust(
        direction: Int,
        flags: Int,
    ) {
        if (!::volumeController.isInitialized) return
        val screenOff = isScreenCurrentlyOff()
        val sessionActive = TtsPocketModePolicy.isSessionActive(stateMachine.state)
        val handled = volumeController.onVolumeKeyPressed(direction, flags)
        Timber.d(
            "TtsPocketVolume: dir=%d, screenOff=%b, sessionActive=%b, holdingBurst=%b, handled=%b",
            direction,
            screenOff,
            sessionActive,
            volumeController.isHoldingBurst,
            handled,
        )
    }

    private fun isScreenCurrentlyOff(): Boolean {
        val pm = getSystemService(POWER_SERVICE) as? PowerManager
        return pm != null && !pm.isInteractive
    }

    private fun refreshPocketMode() {
        if (!::ttsPlayer.isInitialized) return
        val isScreenOff = isScreenCurrentlyOff()
        val shouldEnablePocket =
            TtsPocketModePolicy.shouldEnablePocketMode(
                isScreenOff = isScreenOff,
                isFeatureEnabled = isVolumeDoublePressEnabled,
                state = stateMachine.state,
            )
        val maxVol = (audioManager?.getStreamMaxVolume(AudioManager.STREAM_MUSIC) ?: 15).coerceAtLeast(1)
        val curVol = (audioManager?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: 0).coerceIn(0, maxVol)

        if (shouldEnablePocket != ttsPlayer.isPocketModeActive) {
            ttsPlayer.setPocketModeActive(shouldEnablePocket, curVol, maxVol)
            if (!shouldEnablePocket && ::volumeController.isInitialized) {
                volumeController.onPocketModeDeactivated()
            }
        }
    }

    // ============ WakeLock ============

    private fun acquireWakeLock() {
        releaseWakeLock()
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        wakeLock =
            pm
                .newWakeLock(
                    PowerManager.PARTIAL_WAKE_LOCK,
                    "AppTruyen::TtsWakeLock",
                ).apply {
                    acquire(WAKE_LOCK_TIMEOUT_MS)
                }
    }

    private fun releaseWakeLock() {
        wakeLock?.let {
            if (it.isHeld) it.release()
        }
        wakeLock = null
    }
}
