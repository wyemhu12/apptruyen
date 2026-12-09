package com.personal.apptruyen.tts.vieneu

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.PlaybackParams
import android.os.Build
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import timber.log.Timber
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Abstraction for streaming 48 kHz mono float32 audio output with backpressure,
 * short-utterance drain guarantee, and non-blocking immediate stop/release.
 */
interface IAudioStreamPlayer {
    fun startUtterance(
        scope: CoroutineScope,
        speed: Float,
        pitch: Float,
    )

    suspend fun enqueuePcm(pcm: FloatArray)

    fun bufferedLeadSeconds(speed: Float): Float

    suspend fun finishUtteranceAndAwaitDrain(speed: Float)

    fun setPlaybackParams(
        speed: Float,
        pitch: Float,
    )

    fun stopImmediate()

    fun release()
}

/**
 * Thin hardware adapter wrapping Android [AudioTrack] for pure-JVM concurrency/drain tests.
 */
internal interface AudioTrackAdapter {
    val bufferSizeInFrames: Int

    fun setStartThresholdInFrames(frames: Int)

    fun play()

    fun writeBlocking(
        pcm: FloatArray,
        offset: Int,
        size: Int,
    ): Int

    fun pause()

    fun flush()

    fun getPlaybackHeadPosition(): Int

    fun setPlaybackParams(
        speed: Float,
        pitch: Float,
    )

    fun release()
}

internal class AndroidAudioTrackAdapter(
    sampleRate: Int = VieNeuArtifactCatalog.SAMPLE_RATE,
) : AudioTrackAdapter {
    private val minBufBytes: Int =
        AudioTrack
            .getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_FLOAT,
            ).coerceAtLeast(sampleRate * Float.SIZE_BYTES / 10)

    private val bufferBytes: Int = maxOf(minBufBytes * 4, sampleRate * Float.SIZE_BYTES / 2)

    override val bufferSizeInFrames: Int = bufferBytes / Float.SIZE_BYTES

    private val track: AudioTrack =
        AudioTrack
            .Builder()
            .setAudioAttributes(
                AudioAttributes
                    .Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            ).setAudioFormat(
                AudioFormat
                    .Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build(),
            ).setBufferSizeInBytes(bufferBytes)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()

    init {
        val minBufFrames = (minBufBytes / Float.SIZE_BYTES).coerceAtLeast(1)
        setStartThresholdInFrames(minOf(minBufFrames, DEFAULT_START_THRESHOLD_FRAMES))
    }

    override fun setStartThresholdInFrames(frames: Int) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                track.setStartThresholdInFrames(frames.coerceIn(1, bufferSizeInFrames))
            } catch (e: Exception) {
                Timber.w(e, "Failed configuring AudioTrack startThresholdInFrames=%d", frames)
            }
        }
    }

    override fun play() {
        try {
            if (track.playState != AudioTrack.PLAYSTATE_PLAYING) {
                track.play()
            }
        } catch (e: IllegalStateException) {
            Timber.w(e, "AudioTrack.play() failed")
        }
    }

    override fun writeBlocking(
        pcm: FloatArray,
        offset: Int,
        size: Int,
    ): Int = track.write(pcm, offset, size, AudioTrack.WRITE_BLOCKING)

    override fun pause() {
        try {
            track.pause()
        } catch (e: IllegalStateException) {
            Timber.w(e, "AudioTrack.pause() failed")
        }
    }

    override fun flush() {
        try {
            track.flush()
        } catch (e: IllegalStateException) {
            Timber.w(e, "AudioTrack.flush() failed")
        }
    }

    override fun getPlaybackHeadPosition(): Int =
        try {
            track.playbackHeadPosition
        } catch (_: IllegalStateException) {
            0
        }

    override fun setPlaybackParams(
        speed: Float,
        pitch: Float,
    ) {
        try {
            track.playbackParams =
                PlaybackParams()
                    .setSpeed(speed.coerceIn(0.5f, 2.0f))
                    .setPitch(pitch.coerceIn(0.5f, 2.0f))
        } catch (e: IllegalArgumentException) {
            Timber.w(e, "Unsupported PlaybackParams speed=%s pitch=%s", speed, pitch)
        } catch (e: IllegalStateException) {
            Timber.w(e, "IllegalState applying PlaybackParams speed=%s pitch=%s", speed, pitch)
        }
    }

    override fun release() {
        try {
            track.release()
        } catch (e: Exception) {
            Timber.w(e, "AudioTrack.release() failed")
        }
    }

    companion object {
        const val DEFAULT_START_THRESHOLD_FRAMES = 4_800 // ~100 ms @ 48 kHz (< 320 ms 4-frame MOSS lead-in)
    }
}

/**
 * Decoupled 48 kHz mono float32 streaming audio player with:
 * - Bounded [Channel] + dedicated [Dispatchers.IO] writer coroutine
 * - Provably race-free, strictly non-blocking atomic refcount (`activeTrackOps`/`releaseRequested`/`trackReleased`)
 * - Pinned linearizable [release] guaranteeing `pause()` + `flush()` before deferred `track.release()`
 * - Short-utterance (`< 0.50s` / `< bufferSizeInFrames`) trailing zero-silence padding across API 26–36
 * - Unsigned 32-bit safe monotonic playback head tracking and stall-watchdog [finishUtteranceAndAwaitDrain]
 */
class AudioTrackStreamPlayer internal constructor(
    private val track: AudioTrackAdapter,
    private val sampleRate: Int = VieNeuArtifactCatalog.SAMPLE_RATE,
    private val writerDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val pollDelayMs: Long = DRAIN_POLL_INTERVAL_MS,
) : IAudioStreamPlayer {
    constructor() : this(AndroidAudioTrackAdapter())

    private sealed interface AudioCommand {
        val generation: Long

        class Pcm(
            override val generation: Long,
            val samples: FloatArray,
        ) : AudioCommand

        class Barrier(
            override val generation: Long,
            val completed: CompletableDeferred<Unit>,
        ) : AudioCommand
    }

    private val activeTrackOps = AtomicInteger(0)
    private val releaseRequested = AtomicBoolean(false)
    private val trackReleased = AtomicBoolean(false)
    private val playbackGeneration = AtomicLong(0L)

    // Synchronously incremented on enqueue and reset to 0 on stopImmediate()/flush()
    private val framesEnqueuedSinceLastFlush = AtomicLong(0L)

    // Unsigned 32-bit monotonic head tracking (reset on flush())
    private val headLock = Any()
    private var lastRawHeadUnsigned: Long = 0L
    private var monotonicPlayedFrames: Long = 0L

    @Volatile
    private var channel: Channel<AudioCommand> = newBoundedChannel()

    @Volatile
    private var writerJob: Job? = null

    @Volatile
    private var activeBarrier: CompletableDeferred<Unit>? = null

    private fun newBoundedChannel(): Channel<AudioCommand> = Channel(capacity = CHANNEL_CAPACITY)

    internal fun enterTrackUse(): AudioTrackAdapter? {
        if (releaseRequested.get()) return null
        activeTrackOps.incrementAndGet()
        if (releaseRequested.get()) {
            exitTrackUse()
            return null
        }
        return track
    }

    internal fun exitTrackUse() {
        val remaining = activeTrackOps.decrementAndGet()
        if (remaining == 0 && releaseRequested.get()) {
            tryReleaseTrack()
        }
    }

    private fun tryReleaseTrack() {
        if (releaseRequested.get() &&
            activeTrackOps.get() == 0 &&
            trackReleased.compareAndSet(false, true)
        ) {
            track.release()
        }
    }

    override fun startUtterance(
        scope: CoroutineScope,
        speed: Float,
        pitch: Float,
    ) {
        if (releaseRequested.get()) return
        val gen = playbackGeneration.get()
        val currentChannel = newBoundedChannel()
        val oldJob = writerJob
        val oldChannel = channel
        channel = currentChannel
        oldJob?.cancel()
        oldChannel.close()

        val active = enterTrackUse() ?: return
        try {
            active.setPlaybackParams(speed, pitch)
            active.play()
        } finally {
            exitTrackUse()
        }

        writerJob =
            scope.launch(writerDispatcher) {
                for (cmd in currentChannel) {
                    if (cmd.generation != playbackGeneration.get() || releaseRequested.get()) {
                        if (cmd is AudioCommand.Barrier) {
                            cmd.completed.cancel()
                        }
                        continue
                    }
                    when (cmd) {
                        is AudioCommand.Pcm -> writePcmToTrack(cmd.generation, cmd.samples)
                        is AudioCommand.Barrier -> cmd.completed.complete(Unit)
                    }
                }
            }
    }

    private fun writePcmToTrack(
        expectedGen: Long,
        samples: FloatArray,
    ) {
        var offset = 0
        while (offset < samples.size) {
            if (expectedGen != playbackGeneration.get() || releaseRequested.get()) return
            val active = enterTrackUse() ?: return
            val written =
                try {
                    active.writeBlocking(samples, offset, samples.size - offset)
                } finally {
                    exitTrackUse()
                }
            if (written <= 0) {
                // Track flushed, paused, or errored; stop writing stale chunk
                return
            }
            offset += written
        }
    }

    override suspend fun enqueuePcm(pcm: FloatArray) {
        if (pcm.isEmpty() || releaseRequested.get()) return
        currentCoroutineContext().ensureActive()
        val gen = playbackGeneration.get()
        val clamped =
            FloatArray(pcm.size) { i ->
                val v = pcm[i]
                if (v.isFinite()) v.coerceIn(-1f, 1f) else 0f
            }
        channel.send(AudioCommand.Pcm(gen, clamped))
        framesEnqueuedSinceLastFlush.addAndGet(clamped.size.toLong())
    }

    override fun bufferedLeadSeconds(speed: Float): Float {
        val enqueued = framesEnqueuedSinceLastFlush.get()
        val played = readMonotonicPlayedFrames()
        val remaining = (enqueued - played).coerceAtLeast(0L)
        val safeSpeed = speed.coerceIn(0.5f, 2.0f)
        return remaining.toFloat() / (sampleRate.toFloat() * safeSpeed)
    }

    override suspend fun finishUtteranceAndAwaitDrain(speed: Float) {
        if (releaseRequested.get()) return
        currentCoroutineContext().ensureActive()

        val gen = playbackGeneration.get()
        // 1. Synchronously read framesEnqueuedSinceLastFlush (zero race with async IO writer)
        val targetSpeechFrames = framesEnqueuedSinceLastFlush.get()
        if (targetSpeechFrames <= 0L) return

        // 2. Across API 26–36, pad short utterances (< bufferSizeInFrames) with trailing zero-silence
        //    so AudioTrack MODE_STREAM always crosses startThreshold and drains completely.
        val bufferFrames = track.bufferSizeInFrames.toLong()
        if (targetSpeechFrames in 1L until bufferFrames) {
            val padCount = (bufferFrames - targetSpeechFrames).toInt()
            if (padCount > 0) {
                val silencePad = FloatArray(padCount)
                channel.send(AudioCommand.Pcm(gen, silencePad))
                framesEnqueuedSinceLastFlush.addAndGet(padCount.toLong())
            }
        }

        // 3. Wait for writer coroutine to finish writing all queued chunks via CompletableDeferred barrier
        val barrier = CompletableDeferred<Unit>()
        activeBarrier = barrier
        channel.send(AudioCommand.Barrier(gen, barrier))
        try {
            barrier.await()
        } catch (e: CancellationException) {
            throw e
        } finally {
            if (activeBarrier === barrier) {
                activeBarrier = null
            }
        }

        // 4. Poll monotonic played frames until targetSpeechFrames finishes playing (with stall-watchdog)
        val safeSpeed = speed.coerceIn(0.5f, 2.0f)
        val startMs = clockMs()
        var lastPlayed = readMonotonicPlayedFrames()
        var lastProgressMs = startMs
        val initialRemainingFrames = (targetSpeechFrames - lastPlayed).coerceAtLeast(0L)
        val expectedRemainingMs = ((initialRemainingFrames * 1_000L) / (sampleRate * safeSpeed)).toLong()
        val hardDeadlineMs = startMs + maxOf(expectedRemainingMs + DRAIN_DEADLINE_SLACK_MS, MIN_DRAIN_DEADLINE_MS)

        while (lastPlayed < targetSpeechFrames) {
            currentCoroutineContext().ensureActive()
            if (gen != playbackGeneration.get() || releaseRequested.get()) return

            val now = clockMs()
            if (now >= hardDeadlineMs) {
                Timber.w(
                    "AudioTrack drain hit deadline (played=%d, target=%d)",
                    lastPlayed,
                    targetSpeechFrames,
                )
                return
            }
            if (now - lastProgressMs >= NO_PROGRESS_WATCHDOG_MS) {
                Timber.w(
                    "AudioTrack drain stalled for %d ms (played=%d, target=%d)",
                    now - lastProgressMs,
                    lastPlayed,
                    targetSpeechFrames,
                )
                return
            }

            delay(pollDelayMs)
            val currentPlayed = readMonotonicPlayedFrames()
            if (currentPlayed > lastPlayed) {
                lastPlayed = currentPlayed
                lastProgressMs = clockMs()
            }
        }
    }

    override fun setPlaybackParams(
        speed: Float,
        pitch: Float,
    ) {
        val active = enterTrackUse() ?: return
        try {
            active.setPlaybackParams(speed, pitch)
        } finally {
            exitTrackUse()
        }
    }

    override fun stopImmediate() {
        cancelWriterAndResetCounters()
        val active = enterTrackUse() ?: return
        try {
            active.pause()
            active.flush()
        } finally {
            exitTrackUse()
        }
    }

    /**
     * Provably race-free, non-blocking, and idempotent under concurrent or duplicate calls:
     * 1. Pins `activeTrackOps` BEFORE claiming `releaseRequested` so `track` cannot be released under us.
     * 2. Only the first caller touches `track`, running `pause()` + `flush()` to immediately halt playback
     *    and wake any blocked `Dispatchers.IO` `WRITE_BLOCKING` call.
     * 3. Releases in `finally { exitTrackUse() }` immediately if idle, or deterministically inside the
     *    waking writer's `finally { exitTrackUse() }`.
     */
    override fun release() {
        activeTrackOps.incrementAndGet()
        val wasFirstRelease = releaseRequested.compareAndSet(false, true)
        try {
            if (!wasFirstRelease) return
            cancelWriterAndResetCounters()
            try {
                track.pause()
                track.flush()
            } catch (e: Exception) {
                Timber.w(e, "AudioTrack pause/flush during release failed")
            }
        } finally {
            exitTrackUse()
        }
    }

    private fun cancelWriterAndResetCounters() {
        playbackGeneration.incrementAndGet()
        writerJob?.cancel()
        writerJob = null
        activeBarrier?.cancel()
        activeBarrier = null
        val oldChannel = channel
        channel = newBoundedChannel()
        oldChannel.close()
        framesEnqueuedSinceLastFlush.set(0L)
        synchronized(headLock) {
            lastRawHeadUnsigned = 0L
            monotonicPlayedFrames = 0L
        }
    }

    private fun readMonotonicPlayedFrames(): Long {
        val active = enterTrackUse() ?: return monotonicPlayedFrames
        val rawUnsigned =
            try {
                active.getPlaybackHeadPosition().toLong() and 0xFFFF_FFFFL
            } finally {
                exitTrackUse()
            }
        synchronized(headLock) {
            val delta =
                if (rawUnsigned >= lastRawHeadUnsigned) {
                    rawUnsigned - lastRawHeadUnsigned
                } else {
                    // Unsigned 32-bit wrap-around guard (or flush reset already synced via cancelWriterAndResetCounters)
                    if (lastRawHeadUnsigned - rawUnsigned > WRAP_THRESHOLD) {
                        (0x1_0000_0000L - lastRawHeadUnsigned) + rawUnsigned
                    } else {
                        0L
                    }
                }
            lastRawHeadUnsigned = rawUnsigned
            monotonicPlayedFrames += delta
            return monotonicPlayedFrames
        }
    }

    companion object {
        private const val CHANNEL_CAPACITY = 32
        private const val DRAIN_POLL_INTERVAL_MS = 30L
        private const val DRAIN_DEADLINE_SLACK_MS = 2_500L
        private const val MIN_DRAIN_DEADLINE_MS = 3_000L
        private const val NO_PROGRESS_WATCHDOG_MS = 1_500L
        private const val WRAP_THRESHOLD = 0x8000_0000L
    }
}
