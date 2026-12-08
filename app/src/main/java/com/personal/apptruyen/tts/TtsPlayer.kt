package com.personal.apptruyen.tts

import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.DeviceInfo
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

/**
 * Triển khai Media3 [SimpleBasePlayer] đại diện cho TextToSpeech engine.
 * Cung cấp đầy đủ 8 commands và 1 MediaItem trong timeline để DefaultMediaNotificationProvider
 * hiển thị notification media chuẩn và điều phối sự kiện nút bấm.
 */
@UnstableApi
class TtsPlayer(
    private val onPlayCommand: () -> Unit,
    private val onPauseCommand: () -> Unit,
    private val onStopCommand: () -> Unit,
    private val onSkipNextCommand: () -> Unit,
    private val onSkipPrevCommand: () -> Unit,
    private val onSpeedPitchCommand: (Float, Float) -> Unit,
    private val onAdjustVolumeCommand: (direction: Int, flags: Int) -> Unit = { _, _ -> },
) : SimpleBasePlayer(Looper.getMainLooper()) {

    private val mainHandler = Handler(Looper.getMainLooper())

    private var currentPlaybackState: Int = Player.STATE_IDLE
    private var currentPlayWhenReady: Boolean = false
    private var currentSpeed: Float = 1.0f
    private var currentPitch: Float = 1.0f
    private var currentTitle: String = "Đọc Truyện"
    private var currentSubtitle: String = "TTS"

    var isPocketModeActive: Boolean = false
        private set

    private var deviceVolume: Int = 0
    private var maxVolume: Int = 15

    override fun getState(): State {
        val mediaMetadata =
            MediaMetadata
                .Builder()
                .setTitle(currentTitle.ifBlank { "Đọc Truyện" })
                .setArtist(currentSubtitle.ifBlank { "TTS" })
                .setAlbumTitle("App Truyện")
                .setIsPlayable(true)
                .setMediaType(MediaMetadata.MEDIA_TYPE_AUDIO_BOOK_CHAPTER)
                .build()

        val mediaItem =
            MediaItem
                .Builder()
                .setMediaId(MEDIA_ITEM_ID)
                .setMediaMetadata(mediaMetadata)
                .build()

        val itemData =
            MediaItemData
                .Builder(MEDIA_ITEM_ID)
                .setMediaItem(mediaItem)
                .setMediaMetadata(mediaMetadata)
                .build()

        val safeMaxVolume = maxVolume.coerceAtLeast(1)
        val deviceInfo =
            if (isPocketModeActive) {
                DeviceInfo
                    .Builder(DeviceInfo.PLAYBACK_TYPE_REMOTE)
                    .setMinVolume(0)
                    .setMaxVolume(safeMaxVolume)
                    .build()
            } else {
                DeviceInfo.Builder(DeviceInfo.PLAYBACK_TYPE_LOCAL).build()
            }

        val stateBuilder =
            State
                .Builder()
                .setAvailableCommands(AVAILABLE_COMMANDS)
                .setPlayWhenReady(currentPlayWhenReady, PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
                .setPlaybackState(currentPlaybackState)
                .setPlaybackParameters(PlaybackParameters(currentSpeed, currentPitch))
                .setAudioAttributes(
                    AudioAttributes
                        .Builder()
                        .setUsage(C.USAGE_MEDIA)
                        .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH)
                        .build(),
                ).setDeviceInfo(deviceInfo)
                .setPlaylist(listOf(itemData))
                .setCurrentMediaItemIndex(0)

        if (isPocketModeActive) {
            stateBuilder.setDeviceVolume(deviceVolume.coerceIn(0, safeMaxVolume))
        }

        return stateBuilder.build()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        if (playWhenReady) {
            onPlayCommand()
        } else {
            onPauseCommand()
        }
        return Futures.immediateVoidFuture()
    }

    override fun handleStop(): ListenableFuture<*> {
        onStopCommand()
        return Futures.immediateVoidFuture()
    }

    override fun handleSeek(
        mediaItemIndex: Int,
        positionMs: Long,
        seekCommand: Int,
    ): ListenableFuture<*> {
        when (seekCommand) {
            Player.COMMAND_SEEK_TO_NEXT,
            Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
            -> onSkipNextCommand()
            Player.COMMAND_SEEK_TO_PREVIOUS,
            Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
            -> onSkipPrevCommand()
        }
        return Futures.immediateVoidFuture()
    }

    override fun handleSetPlaybackParameters(playbackParameters: PlaybackParameters): ListenableFuture<*> {
        onSpeedPitchCommand(playbackParameters.speed, playbackParameters.pitch)
        return Futures.immediateVoidFuture()
    }

    override fun handleIncreaseDeviceVolume(flags: Int): ListenableFuture<*> {
        onAdjustVolumeCommand(AudioManager.ADJUST_RAISE, flags)
        return Futures.immediateVoidFuture()
    }

    override fun handleDecreaseDeviceVolume(flags: Int): ListenableFuture<*> {
        onAdjustVolumeCommand(AudioManager.ADJUST_LOWER, flags)
        return Futures.immediateVoidFuture()
    }

    fun setPocketModeActive(
        active: Boolean,
        currentVolume: Int,
        maxVolume: Int,
    ) {
        val block = {
            val safeMax = maxVolume.coerceAtLeast(1)
            this.isPocketModeActive = active
            this.deviceVolume = currentVolume.coerceIn(0, safeMax)
            this.maxVolume = safeMax
            invalidateState()
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }

    fun updateDeviceVolume(
        deviceVolume: Int,
        maxVolume: Int,
    ) {
        val block = {
            val safeMax = maxVolume.coerceAtLeast(1)
            this.deviceVolume = deviceVolume.coerceIn(0, safeMax)
            this.maxVolume = safeMax
            invalidateState()
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }

    fun updatePlaybackState(
        playbackState: Int,
        playWhenReady: Boolean,
        speed: Float = currentSpeed,
        pitch: Float = currentPitch,
        title: String = currentTitle,
        subtitle: String = currentSubtitle,
    ) {
        val block = {
            currentPlaybackState = playbackState
            currentPlayWhenReady = playWhenReady
            currentSpeed = speed.coerceIn(0.5f, 2.0f)
            currentPitch = pitch.coerceIn(0.5f, 2.0f)
            currentTitle = title
            currentSubtitle = subtitle
            invalidateState()
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }

    companion object {
        private const val MEDIA_ITEM_ID = "tts_active_chapter"

        val AVAILABLE_COMMANDS: Player.Commands =
            Player.Commands
                .Builder()
                .addAll(
                    Player.COMMAND_PLAY_PAUSE,
                    Player.COMMAND_STOP,
                    Player.COMMAND_SEEK_TO_NEXT,
                    Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
                    Player.COMMAND_SEEK_TO_PREVIOUS,
                    Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
                    Player.COMMAND_SET_SPEED_AND_PITCH,
                    Player.COMMAND_GET_CURRENT_MEDIA_ITEM,
                    Player.COMMAND_GET_TIMELINE,
                    Player.COMMAND_GET_METADATA,
                    Player.COMMAND_GET_DEVICE_VOLUME,
                    Player.COMMAND_ADJUST_DEVICE_VOLUME_WITH_FLAGS,
                ).build()
    }
}
