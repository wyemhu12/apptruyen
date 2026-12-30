package com.personal.apptruyen.tts.vieneu

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.os.Process
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ClosedSendChannelException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import timber.log.Timber
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.roundToInt

/**
 * Abstraction for streaming 48 kHz mono audio output with backpressure,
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

    fun getUnderrunCount(): Int = 0

    fun getRebufferCount(): Int = 0

    fun stopImmediate()

    fun release()
}

/**
 * Thin hardware adapter wrapping Android [AudioTrack] (`ENCODING_PCM_16BIT`, native `1.0x`)
 * for pure-JVM concurrency, pre-roll, and drain tests.
 */
internal interface AudioTrackAdapter {
    val bufferSizeInFrames: Int

    fun setStartThresholdInFrames(frames: Int)

    fun play()

    fun writeBlocking(
        pcm: ShortArray,
        offset: Int,
        size: Int,
    ): Int

    fun pause()

    fun flush()

    fun getPlaybackHeadPosition(): Int

    fun getUnderrunCount(): Int = 0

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
                AudioFormat.ENCODING_PCM_16BIT,
            ).coerceAtLeast(sampleRate * Short.SIZE_BYTES / 10)

    // 3.0s native 1.0x PCM16 buffer (288 KB @ 48 kHz mono) so screen-off DVFS hiccups have deep hardware cushion
    private val bufferBytes: Int = maxOf(minBufBytes * 4, sampleRate * Short.SIZE_BYTES * 3)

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
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build(),
            ).setBufferSizeInBytes(bufferBytes)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()

    // Declared strictly after `track` so Kotlin property initialization compiles cleanly before `init`
    override val bufferSizeInFrames: Int =
        track.bufferSizeInFrames.takeIf { it > 0 } ?: (bufferBytes / Short.SIZE_BYTES)

    init {
        val minBufFrames = (minBufBytes / Short.SIZE_BYTES).coerceAtLeast(1)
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
        pcm: ShortArray,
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

    override fun getUnderrunCount(): Int =
        try {
            track.underrunCount
        } catch (_: IllegalStateException) {
            0
        }

    override fun release() {
        try {
            track.release()
        } catch (e: Exception) {
            Timber.w(e, "AudioTrack.release() failed")
        }
    }

    companion object {
        const val DEFAULT_START_THRESHOLD_FRAMES = 4_800 // ~100 ms @ 48 kHz
    }
}

/**
 * Computes screen-state- and speed-aware Kotlin pre-roll frame threshold:
 * - Screen ON: `320 ms` at `<= 1.15x`, `450 ms` at `> 1.15x`
 * - Screen OFF: `650 ms` at `<= 1.15x`, `850 ms` at `> 1.15x`
 * Clamped to at most half of [bufferSizeInFrames] so bursting pre-roll into `AudioTrack` never blocks.
 */
internal fun preRollFramesForSpeed(
    speed: Float,
    sampleRate: Int = VieNeuArtifactCatalog.SAMPLE_RATE,
    bufferSizeInFrames: Int,
    isScreenOff: Boolean = false,
): Int {
    val safeSpeed = speed.coerceIn(0.5f, 2.0f)
    val highSpeed = safeSpeed > 1.15f
    val seconds =
        when {
            isScreenOff && highSpeed -> 0.85
            isScreenOff -> 0.65
            highSpeed -> 0.45
            else -> 0.32
        }
    val requested = (sampleRate.toDouble() * seconds).roundToInt()
    return minOf(requested, (bufferSizeInFrames / 2).coerceAtLeast(1))
}

/**
 * Computes screen-state- and speed-aware underrun-recovery re-buffer threshold:
 * - Screen ON: `500 ms` at `<= 1.15x`, `650 ms` at `> 1.15x`
 * - Screen OFF: `900 ms` at `<= 1.15x`, `1,100 ms` at `> 1.15x`
 * Clamped to at most half of [bufferSizeInFrames].
 */
internal fun recoveryPreRollFramesForSpeed(
    speed: Float,
    sampleRate: Int = VieNeuArtifactCatalog.SAMPLE_RATE,
    bufferSizeInFrames: Int,
    isScreenOff: Boolean = false,
): Int {
    val safeSpeed = speed.coerceIn(0.5f, 2.0f)
    val highSpeed = safeSpeed > 1.15f
    val seconds =
        when {
            isScreenOff && highSpeed -> 1.10
            isScreenOff -> 0.90
            highSpeed -> 0.65
            else -> 0.50
        }
    val requested = (sampleRate.toDouble() * seconds).roundToInt()
    return minOf(requested, (bufferSizeInFrames / 2).coerceAtLeast(1))
}

/**
 * Decoupled 48 kHz mono streaming audio player with:
 * - Soft-knee `-1 dBFS` float32 -> `PCM_16BIT` conversion + writer-local Media3 [SonicPcmTimeStretcher]
 *   feeding native `1.0x` `ENCODING_PCM_16BIT` into a 3.0s `AudioTrack` on dedicated `VieNeuAudioWriter`
 *   (`Process.THREAD_PRIORITY_URGENT_AUDIO`)
 * - Screen-state-aware `preRollQueue`, `4 ms` raised-cosine anti-pop fades, and underrun-recovery hysteresis
 *   (pausing without `flush()` to preserve monotonic head tracking)
 * - Per-utterance [UtteranceSession] with strictly non-nested leaf locks (`trackStateLock` and
 *   `session.accountingLock`) plus race-free pinned refcounts (`activeTrackOps`/`activeWriterJobs`)
 */
class AudioTrackStreamPlayer internal constructor(
    private val track: AudioTrackAdapter,
    private val sampleRate: Int = VieNeuArtifactCatalog.SAMPLE_RATE,
    private val writerDispatcher: CoroutineDispatcher? = null,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val pollDelayMs: Long = DRAIN_POLL_INTERVAL_MS,
    private val isScreenOffProvider: () -> Boolean = { false },
) : IAudioStreamPlayer {
    constructor(isScreenOffProvider: () -> Boolean = { false }) : this(
        track = AndroidAudioTrackAdapter(),
        isScreenOffProvider = isScreenOffProvider,
    )

    private sealed interface AudioCommand {
        val generation: Long

        class Pcm(
            override val generation: Long,
            val samples: ShortArray,
        ) : AudioCommand

        class EndOfStream(
            override val generation: Long,
            val completed: CompletableDeferred<Long>,
        ) : AudioCommand
    }

    private class UtteranceSession(
        val generation: Long,
        val channel: Channel<AudioCommand>,
    ) {
        val accountingLock = Any()

        @Volatile
        var isClosed: Boolean = false
            private set

        private var writerJob: Job? = null
        private var eosDeferred: CompletableDeferred<Long>? = null
        private var lastRawHeadUnsigned: Long = 0L
        private var monotonicPlayedFrames: Long = 0L
        private var inputFramesEnqueued: Long = 0L
        private var inputFramesProcessed: Long = 0L
        private var speechOutputFramesPending: Long = 0L
        private var speechOutputFramesWritten: Long = 0L

        fun attachWriterJob(job: Job) {
            val cancelImmediately =
                synchronized(accountingLock) {
                    if (isClosed) {
                        true
                    } else {
                        writerJob = job
                        false
                    }
                }
            if (cancelImmediately) {
                job.cancel()
            }
        }

        fun close() {
            var jobToCancel: Job? = null
            var eosToCancel: CompletableDeferred<Long>? = null
            synchronized(accountingLock) {
                if (isClosed) return
                isClosed = true
                jobToCancel = writerJob
                writerJob = null
                eosToCancel = eosDeferred
                eosDeferred = null
            }
            channel.close()
            jobToCancel?.cancel()
            eosToCancel?.cancel()
        }

        fun tryReserveInput(frames: Long): Boolean =
            synchronized(accountingLock) {
                if (isClosed) {
                    false
                } else {
                    inputFramesEnqueued += frames
                    true
                }
            }

        fun rollbackInputReservation(frames: Long) {
            synchronized(accountingLock) {
                inputFramesEnqueued = (inputFramesEnqueued - frames).coerceAtLeast(0L)
            }
        }

        fun hasEnqueuedInput(): Boolean = synchronized(accountingLock) { inputFramesEnqueued > 0L }

        fun tryRegisterEos(deferred: CompletableDeferred<Long>): Boolean =
            synchronized(accountingLock) {
                if (isClosed) {
                    false
                } else {
                    eosDeferred = deferred
                    true
                }
            }

        fun clearAndCancelEos(deferred: CompletableDeferred<Long>) {
            synchronized(accountingLock) {
                if (eosDeferred === deferred) {
                    eosDeferred = null
                }
            }
            deferred.cancel()
        }

        fun completeEos(targetSpeechFrames: Long) {
            val deferred =
                synchronized(accountingLock) {
                    val current = eosDeferred
                    eosDeferred = null
                    current
                }
            deferred?.complete(targetSpeechFrames)
        }

        fun addPendingOutput(frames: Long) {
            synchronized(accountingLock) {
                speechOutputFramesPending += frames
            }
        }

        fun onInputProcessedAndOutputQueued(
            inFrames: Long,
            outFrames: Long,
        ) {
            synchronized(accountingLock) {
                inputFramesProcessed += inFrames
                speechOutputFramesPending += outFrames
            }
        }

        fun onOutputWritten(written: Long) {
            synchronized(accountingLock) {
                speechOutputFramesPending = (speechOutputFramesPending - written).coerceAtLeast(0L)
                speechOutputFramesWritten += written
            }
        }

        fun releaseUnwrittenOutput(unwritten: Long) {
            synchronized(accountingLock) {
                speechOutputFramesPending = (speechOutputFramesPending - unwritten).coerceAtLeast(0L)
            }
        }

        fun snapshotSpeechWritten(): Long = synchronized(accountingLock) { speechOutputFramesWritten }

        fun snapshotMonotonicPlayedFrames(): Long = synchronized(accountingLock) { monotonicPlayedFrames }

        fun updateHeadAndGetPlayed(
            rawUnsigned: Long,
            isStillActive: () -> Boolean,
        ): Long =
            synchronized(accountingLock) {
                if (isClosed || !isStillActive()) return monotonicPlayedFrames
                advanceHeadLocked(rawUnsigned)
                monotonicPlayedFrames
            }

        fun updateHeadAndComputeLeadSeconds(
            rawUnsigned: Long?,
            sampleRate: Int,
            safeSpeed: Float,
            isStillActive: () -> Boolean,
        ): Float =
            synchronized(accountingLock) {
                if (isClosed || !isStillActive()) return 0f
                if (rawUnsigned != null) {
                    advanceHeadLocked(rawUnsigned)
                }
                val outputRemaining =
                    (speechOutputFramesWritten + speechOutputFramesPending - monotonicPlayedFrames)
                        .coerceAtLeast(0L)
                val inputRemaining = (inputFramesEnqueued - inputFramesProcessed).coerceAtLeast(0L)
                (outputRemaining.toFloat() / sampleRate.toFloat()) +
                    (inputRemaining.toFloat() / (sampleRate.toFloat() * safeSpeed))
            }

        private fun advanceHeadLocked(rawUnsigned: Long) {
            val delta =
                if (rawUnsigned >= lastRawHeadUnsigned) {
                    rawUnsigned - lastRawHeadUnsigned
                } else if (lastRawHeadUnsigned - rawUnsigned > WRAP_THRESHOLD) {
                    (0x1_0000_0000L - lastRawHeadUnsigned) + rawUnsigned
                } else {
                    0L
                }
            lastRawHeadUnsigned = rawUnsigned
            monotonicPlayedFrames += delta
        }
    }

    private val activeTrackOps = AtomicInteger(0)
    private val releaseRequested = AtomicBoolean(false)
    private val trackReleased = AtomicBoolean(false)
    private val playbackGeneration = AtomicLong(0L)
    private val activeWriterJobs = AtomicInteger(0)
    private val ownedWriterDispatcherRef = AtomicReference<ExecutorCoroutineDispatcher?>(null)
    private val totalRebufferEvents = AtomicInteger(0)

    // Strictly non-nested leaf lock serializing generation bump, currentSession swap, owned dispatcher lifecycle, and play/pause/flush
    private val trackStateLock = Any()

    @Volatile
    private var currentSession: UtteranceSession? = null

    @Volatile
    private var requestedSpeed: Float = 1.0f

    @Volatile
    private var requestedPitch: Float = 1.0f

    private fun newBoundedChannel(): Channel<AudioCommand> = Channel(capacity = CHANNEL_CAPACITY)

    private fun resolveWriterDispatcherLocked(): CoroutineDispatcher {
        writerDispatcher?.let { return it }
        return ownedWriterDispatcherRef.get()
            ?: createDedicatedAudioDispatcher(
                threadName = WRITER_THREAD_NAME,
                androidPriority = Process.THREAD_PRIORITY_URGENT_AUDIO,
            ).also { ownedWriterDispatcherRef.set(it) }
    }

    private fun closeOwnedWriterDispatcher() {
        val toClose =
            synchronized(trackStateLock) {
                if (releaseRequested.get() && activeWriterJobs.get() == 0) {
                    ownedWriterDispatcherRef.getAndSet(null)
                } else {
                    null
                }
            }
        toClose?.close()
    }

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
        requestedSpeed = speed.coerceIn(0.5f, 2.0f)
        requestedPitch = pitch.coerceIn(0.5f, 2.0f)

        val active = enterTrackUse() ?: return
        var prevSession: UtteranceSession? = null
        var newSession: UtteranceSession? = null
        var launchDispatcher: CoroutineDispatcher? = null
        try {
            synchronized(trackStateLock) {
                if (releaseRequested.get()) return
                val gen = playbackGeneration.incrementAndGet()
                prevSession = currentSession
                if (prevSession != null) {
                    // Pause + flush overlapping utterance strictly before publishing newSession
                    active.pause()
                    active.flush()
                }
                launchDispatcher = resolveWriterDispatcherLocked()
                activeWriterJobs.incrementAndGet()
                val created = UtteranceSession(gen, newBoundedChannel())
                currentSession = created
                newSession = created
            }
        } finally {
            exitTrackUse()
        }

        prevSession?.close()
        val session = newSession ?: return
        val dispatcher = launchDispatcher ?: return
        val job =
            try {
                scope.launch(dispatcher) {
                    runWriterLoop(session)
                }
            } catch (t: Throwable) {
                session.close()
                if (activeWriterJobs.decrementAndGet() == 0 && releaseRequested.get()) {
                    closeOwnedWriterDispatcher()
                }
                throw t
            }
        job.invokeOnCompletion {
            if (activeWriterJobs.decrementAndGet() == 0 && releaseRequested.get()) {
                closeOwnedWriterDispatcher()
            }
        }
        session.attachWriterJob(job)
    }

    private class WriterLoopState(
        val stretcher: SonicPcmTimeStretcher,
        val fadeSamples: Int,
        var lastObservedUnderruns: Int,
    ) {
        val preRollQueue = ArrayDeque<ShortArray>()
        var preRollFrames: Long = 0L
        var trackStarted: Boolean = false
        var isRebuffering: Boolean = false
        var needsFadeIn: Boolean = true
        var lastWrittenSample: Short = 0

        fun enqueuePreRoll(ownedChunk: ShortArray) {
            if (ownedChunk.isEmpty()) return
            preRollQueue.addLast(ownedChunk)
            preRollFrames += ownedChunk.size.toLong()
        }
    }

    private suspend fun runWriterLoop(session: UtteranceSession) {
        val loopState =
            WriterLoopState(
                stretcher = SonicPcmTimeStretcher(sampleRate),
                fadeSamples = antiPopFadeSamples(sampleRate),
                lastObservedUnderruns = readUnderrunCountSafe(),
            )
        try {
            for (cmd in session.channel) {
                if (cmd.generation != playbackGeneration.get() || session.isClosed || releaseRequested.get()) {
                    if (cmd is AudioCommand.EndOfStream) cmd.completed.cancel()
                    continue
                }
                when (cmd) {
                    is AudioCommand.Pcm -> handlePcmCommand(session, loopState, cmd)
                    is AudioCommand.EndOfStream -> handleEndOfStream(session, loopState)
                }
            }
        } finally {
            if (loopState.preRollFrames > 0L) {
                session.releaseUnwrittenOutput(loopState.preRollFrames)
                loopState.preRollFrames = 0L
            }
            loopState.preRollQueue.clear()
            try {
                loopState.stretcher.reset()
            } finally {
                session.close()
            }
        }
    }

    private fun handlePcmCommand(
        session: UtteranceSession,
        loopState: WriterLoopState,
        cmd: AudioCommand.Pcm,
    ) {
        maybeDetectUnderrun(session, loopState)
        val drained = loopState.stretcher.configureAndDrain(requestedSpeed, requestedPitch)
        if (drained > 0) {
            session.addPendingOutput(drained.toLong())
            emitOrQueueChunk(
                session = session,
                loopState = loopState,
                chunk = loopState.stretcher.outputShorts,
                length = drained,
                mustCopyForQueue = true,
            )
        }
        val (outBuf, outLen) = loopState.stretcher.process(cmd.samples, cmd.samples.size)
        session.onInputProcessedAndOutputQueued(cmd.samples.size.toLong(), outLen.toLong())
        if (outLen > 0) {
            val mustCopy = outBuf === loopState.stretcher.outputShorts || outLen != outBuf.size
            emitOrQueueChunk(session, loopState, outBuf, outLen, mustCopy)
        }
        if (!loopState.trackStarted || loopState.isRebuffering) {
            val isScreenOff = isScreenOffProvider()
            val threshold =
                if (loopState.isRebuffering) {
                    recoveryPreRollFramesForSpeed(requestedSpeed, sampleRate, track.bufferSizeInFrames, isScreenOff)
                } else {
                    preRollFramesForSpeed(requestedSpeed, sampleRate, track.bufferSizeInFrames, isScreenOff)
                }
            if (loopState.preRollFrames >= threshold.toLong()) {
                flushPreRollAndResume(session, loopState, isEos = false)
            }
        }
    }

    private fun emitOrQueueChunk(
        session: UtteranceSession,
        loopState: WriterLoopState,
        chunk: ShortArray,
        length: Int,
        mustCopyForQueue: Boolean,
    ) {
        if (!loopState.trackStarted || loopState.isRebuffering) {
            val owned = if (mustCopyForQueue) chunk.copyOf(length) else chunk
            loopState.enqueuePreRoll(owned)
            return
        }
        if (loopState.needsFadeIn) {
            applyFadeInInPlace(chunk, length, loopState.fadeSamples)
            loopState.needsFadeIn = false
        }
        if (writeSpeechShortsToTrack(session, chunk, length)) {
            loopState.lastWrittenSample = chunk[length - 1]
        }
    }

    private fun maybeDetectUnderrun(
        session: UtteranceSession,
        loopState: WriterLoopState,
    ) {
        if (!loopState.trackStarted || loopState.isRebuffering) return
        val currentUnderruns = readUnderrunCountSafe()
        if (currentUnderruns < loopState.lastObservedUnderruns) {
            loopState.lastObservedUnderruns = currentUnderruns
            return
        }
        if (currentUnderruns > loopState.lastObservedUnderruns && isSessionActive(session)) {
            loopState.lastObservedUnderruns = currentUnderruns
            if (pauseTrackForRebuffer(session.generation)) {
                loopState.isRebuffering = true
                loopState.needsFadeIn = true
                totalRebufferEvents.incrementAndGet()
            }
        }
    }

    private fun flushPreRollAndResume(
        session: UtteranceSession,
        loopState: WriterLoopState,
        isEos: Boolean,
    ): Boolean {
        if (loopState.preRollQueue.isNotEmpty()) {
            if (loopState.needsFadeIn) {
                val first = loopState.preRollQueue.first()
                applyFadeInInPlace(first, first.size, loopState.fadeSamples)
                loopState.needsFadeIn = false
            }
            if (isEos) {
                val last = loopState.preRollQueue.last()
                applyFadeOutInPlace(last, last.size, loopState.fadeSamples)
            }
        }
        if (!loopState.trackStarted || loopState.isRebuffering) {
            val resumed = startTrackIfNeeded(session.generation)
            if (!resumed) return false
            loopState.trackStarted = true
            loopState.isRebuffering = false
        }
        while (loopState.preRollQueue.isNotEmpty()) {
            if (!isSessionActive(session)) return false
            val chunk = loopState.preRollQueue.removeFirst()
            loopState.preRollFrames -= chunk.size.toLong()
            if (!writeSpeechShortsToTrack(session, chunk, chunk.size)) return false
            loopState.lastWrittenSample = chunk[chunk.size - 1]
        }
        loopState.lastObservedUnderruns = maxOf(loopState.lastObservedUnderruns, readUnderrunCountSafe())
        return true
    }

    private fun handleEndOfStream(
        session: UtteranceSession,
        loopState: WriterLoopState,
    ) {
        val drained = loopState.stretcher.drainEndOfStream()
        if (drained > 0) {
            session.addPendingOutput(drained.toLong())
            if (!loopState.trackStarted || loopState.isRebuffering) {
                loopState.enqueuePreRoll(loopState.stretcher.outputShorts.copyOf(drained))
            } else {
                applyFadeOutInPlace(loopState.stretcher.outputShorts, drained, loopState.fadeSamples)
                if (writeSpeechShortsToTrack(session, loopState.stretcher.outputShorts, drained)) {
                    loopState.lastWrittenSample = loopState.stretcher.outputShorts[drained - 1]
                }
            }
        }
        if (loopState.preRollQueue.isEmpty() && session.snapshotSpeechWritten() <= 0L) {
            session.completeEos(0L)
            return
        }
        if (!loopState.trackStarted || loopState.isRebuffering) {
            flushPreRollAndResume(session, loopState, isEos = true)
        }
        val targetSpeechFrames = session.snapshotSpeechWritten()
        if (targetSpeechFrames <= 0L) {
            session.completeEos(0L)
            return
        }
        var extraWrittenFrames = 0
        if (loopState.trackStarted && drained == 0 && loopState.lastWrittenSample.toInt() != 0) {
            val ramp = buildDecayRampToZero(loopState.lastWrittenSample, loopState.fadeSamples)
            extraWrittenFrames = writeNonSpeechShortsToTrack(session, ramp, ramp.size)
            loopState.lastWrittenSample = 0
        }
        if (loopState.trackStarted) {
            writeTrailingZeroPadIfShort(session, targetSpeechFrames, extraWrittenFrames)
        }
        session.completeEos(targetSpeechFrames)
    }

    private fun isSessionActive(session: UtteranceSession): Boolean =
        !session.isClosed && session.generation == playbackGeneration.get() && !releaseRequested.get()

    private fun readUnderrunCountSafe(): Int {
        val active = enterTrackUse() ?: return 0
        return try {
            active.getUnderrunCount().coerceAtLeast(0)
        } catch (_: Throwable) {
            0
        } finally {
            exitTrackUse()
        }
    }

    private fun pauseTrackForRebuffer(expectedGen: Long): Boolean {
        val active = enterTrackUse() ?: return false
        return try {
            synchronized(trackStateLock) {
                if (expectedGen != playbackGeneration.get() || releaseRequested.get()) {
                    false
                } else {
                    // Strictly pause WITHOUT flush() to preserve AudioTrack head monotonicity
                    active.pause()
                    true
                }
            }
        } finally {
            exitTrackUse()
        }
    }

    private fun startTrackIfNeeded(expectedGen: Long): Boolean {
        val active = enterTrackUse() ?: return false
        return try {
            synchronized(trackStateLock) {
                if (expectedGen != playbackGeneration.get() || releaseRequested.get()) {
                    false
                } else {
                    active.play()
                    true
                }
            }
        } finally {
            exitTrackUse()
        }
    }

    private fun writeSpeechShortsToTrack(
        session: UtteranceSession,
        samples: ShortArray,
        length: Int,
    ): Boolean {
        var offset = 0
        try {
            while (offset < length) {
                if (!isSessionActive(session)) return false
                val active = enterTrackUse() ?: return false
                val written =
                    try {
                        active.writeBlocking(samples, offset, length - offset)
                    } finally {
                        exitTrackUse()
                    }
                if (written <= 0) return false
                session.onOutputWritten(written.toLong())
                offset += written
            }
            return true
        } finally {
            val unwritten = (length - offset).coerceAtLeast(0)
            if (unwritten > 0) {
                session.releaseUnwrittenOutput(unwritten.toLong())
            }
        }
    }

    private fun writeNonSpeechShortsToTrack(
        session: UtteranceSession,
        samples: ShortArray,
        length: Int,
    ): Int {
        var offset = 0
        while (offset < length) {
            if (!isSessionActive(session)) break
            val active = enterTrackUse() ?: break
            val written =
                try {
                    active.writeBlocking(samples, offset, length - offset)
                } finally {
                    exitTrackUse()
                }
            if (written <= 0) break
            offset += written
        }
        return offset
    }

    private fun writeTrailingZeroPadIfShort(
        session: UtteranceSession,
        targetSpeechFrames: Long,
        extraWrittenFrames: Int = 0,
    ) {
        val bufferFrames = track.bufferSizeInFrames.toLong()
        if (targetSpeechFrames !in 1L until bufferFrames) return
        var remainingPad = (bufferFrames - targetSpeechFrames - extraWrittenFrames.toLong()).toInt().coerceAtLeast(0)
        while (remainingPad > 0) {
            if (!isSessionActive(session)) return
            val sliceLen = minOf(remainingPad, ZERO_PAD_CHUNK.size)
            val active = enterTrackUse() ?: return
            val written =
                try {
                    active.writeBlocking(ZERO_PAD_CHUNK, 0, sliceLen)
                } finally {
                    exitTrackUse()
                }
            if (written <= 0) return
            remainingPad -= written
        }
    }

    override suspend fun enqueuePcm(pcm: FloatArray) {
        if (pcm.isEmpty() || releaseRequested.get()) return
        currentCoroutineContext().ensureActive()
        val session = currentSession ?: return
        if (session.isClosed || session.generation != playbackGeneration.get()) return

        val shorts = ShortArray(pcm.size)
        floatToPcm16SoftLimit(pcm, shorts)
        val count = shorts.size.toLong()
        if (!session.tryReserveInput(count)) return
        try {
            session.channel.send(AudioCommand.Pcm(session.generation, shorts))
        } catch (_: ClosedSendChannelException) {
            session.rollbackInputReservation(count)
        } catch (e: CancellationException) {
            session.rollbackInputReservation(count)
            throw e
        }
    }

    override fun bufferedLeadSeconds(speed: Float): Float {
        val session = currentSession ?: return 0f
        if (session.isClosed || session.generation != playbackGeneration.get()) return 0f
        val safeSpeed = speed.coerceIn(0.5f, 2.0f)
        val rawUnsigned = readRawHeadUnsigned()
        return session.updateHeadAndComputeLeadSeconds(
            rawUnsigned = rawUnsigned,
            sampleRate = sampleRate,
            safeSpeed = safeSpeed,
            isStillActive = { session.generation == playbackGeneration.get() && !releaseRequested.get() },
        )
    }

    override suspend fun finishUtteranceAndAwaitDrain(speed: Float) {
        if (releaseRequested.get()) return
        currentCoroutineContext().ensureActive()

        val session = currentSession ?: return
        if (session.isClosed || session.generation != playbackGeneration.get()) return
        if (!session.hasEnqueuedInput()) return

        val eosDeferred = CompletableDeferred<Long>()
        if (!session.tryRegisterEos(eosDeferred)) return
        try {
            session.channel.send(AudioCommand.EndOfStream(session.generation, eosDeferred))
        } catch (_: ClosedSendChannelException) {
            session.clearAndCancelEos(eosDeferred)
            return
        } catch (e: CancellationException) {
            session.clearAndCancelEos(eosDeferred)
            throw e
        }

        val targetSpeechFrames =
            try {
                eosDeferred.await()
            } catch (e: CancellationException) {
                // Rethrow caller cancellation (blocking spurious onDone); return cleanly if interrupted by session.close()
                currentCoroutineContext().ensureActive()
                return
            }
        if (targetSpeechFrames <= 0L) return

        // Native 1.0x drain polling (speed compression already applied in-process by SonicPcmTimeStretcher)
        val startMs = clockMs()
        var lastPlayed = readMonotonicPlayedFrames(session)
        var lastProgressMs = startMs
        val initialRemainingFrames = (targetSpeechFrames - lastPlayed).coerceAtLeast(0L)
        val expectedRemainingMs = (initialRemainingFrames * 1_000L) / sampleRate.toLong()
        val hardDeadlineMs = startMs + maxOf(expectedRemainingMs + DRAIN_DEADLINE_SLACK_MS, MIN_DRAIN_DEADLINE_MS)

        while (lastPlayed < targetSpeechFrames) {
            currentCoroutineContext().ensureActive()
            if (session.isClosed || session.generation != playbackGeneration.get() || releaseRequested.get()) {
                return
            }

            val now = clockMs()
            if (now >= hardDeadlineMs) {
                Timber.w(
                    "AudioTrack drain hit deadline (played=%d, target=%d, underruns=%d)",
                    lastPlayed,
                    targetSpeechFrames,
                    getUnderrunCount(),
                )
                return
            }
            if (now - lastProgressMs >= NO_PROGRESS_WATCHDOG_MS) {
                Timber.w(
                    "AudioTrack drain stalled for %d ms (played=%d, target=%d, underruns=%d)",
                    now - lastProgressMs,
                    lastPlayed,
                    targetSpeechFrames,
                    getUnderrunCount(),
                )
                return
            }

            delay(pollDelayMs)
            val currentPlayed = readMonotonicPlayedFrames(session)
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
        requestedSpeed = speed.coerceIn(0.5f, 2.0f)
        requestedPitch = pitch.coerceIn(0.5f, 2.0f)
    }

    override fun getUnderrunCount(): Int {
        val active = enterTrackUse() ?: return 0
        return try {
            active.getUnderrunCount()
        } finally {
            exitTrackUse()
        }
    }

    override fun getRebufferCount(): Int = totalRebufferEvents.get()

    override fun stopImmediate() {
        val active = enterTrackUse()
        var prevSession: UtteranceSession?
        try {
            synchronized(trackStateLock) {
                playbackGeneration.incrementAndGet()
                prevSession = currentSession
                currentSession = null
                if (active != null) {
                    active.pause()
                    active.flush()
                }
            }
        } finally {
            if (active != null) {
                exitTrackUse()
            }
        }
        prevSession?.close()
    }

    /**
     * Provably race-free, non-blocking, and idempotent under concurrent or duplicate calls:
     * 1. Pins `activeTrackOps` BEFORE claiming `releaseRequested` so `track` cannot be released under us.
     * 2. Only the first caller touches `track`, running `pause()` + `flush()` under `trackStateLock` to
     *    immediately halt playback and wake any blocked `Dispatchers.IO` `WRITE_BLOCKING` call.
     * 3. Closes `prevSession` outside `trackStateLock` and releases in `finally { exitTrackUse() }` immediately
     *    if idle, or deterministically inside the waking writer's `finally { exitTrackUse() }`.
     */
    override fun release() {
        activeTrackOps.incrementAndGet()
        val wasFirstRelease = releaseRequested.compareAndSet(false, true)
        var prevSession: UtteranceSession? = null
        try {
            if (!wasFirstRelease) return
            synchronized(trackStateLock) {
                playbackGeneration.incrementAndGet()
                prevSession = currentSession
                currentSession = null
                try {
                    track.pause()
                    track.flush()
                } catch (e: Exception) {
                    Timber.w(e, "AudioTrack pause/flush during release failed")
                }
            }
            prevSession?.close()
            if (activeWriterJobs.get() == 0) {
                closeOwnedWriterDispatcher()
            }
        } finally {
            exitTrackUse()
        }
    }

    private fun readRawHeadUnsigned(): Long? {
        val active = enterTrackUse() ?: return null
        return try {
            active.getPlaybackHeadPosition().toLong() and 0xFFFF_FFFFL
        } finally {
            exitTrackUse()
        }
    }

    private fun readMonotonicPlayedFrames(session: UtteranceSession): Long {
        if (session.isClosed || session.generation != playbackGeneration.get()) return 0L
        val rawUnsigned = readRawHeadUnsigned() ?: return session.snapshotMonotonicPlayedFrames()
        return session.updateHeadAndGetPlayed(
            rawUnsigned = rawUnsigned,
            isStillActive = { session.generation == playbackGeneration.get() && !releaseRequested.get() },
        )
    }

    companion object {
        private const val WRITER_THREAD_NAME = "VieNeuAudioWriter"
        private const val CHANNEL_CAPACITY = 64
        private const val DRAIN_POLL_INTERVAL_MS = 30L
        private const val DRAIN_DEADLINE_SLACK_MS = 2_500L
        private const val MIN_DRAIN_DEADLINE_MS = 3_000L
        private const val NO_PROGRESS_WATCHDOG_MS = 1_500L
        private const val WRAP_THRESHOLD = 0x8000_0000L
        private const val ZERO_PAD_CHUNK_SIZE = 4_096
        private val ZERO_PAD_CHUNK = ShortArray(ZERO_PAD_CHUNK_SIZE)
    }
}
