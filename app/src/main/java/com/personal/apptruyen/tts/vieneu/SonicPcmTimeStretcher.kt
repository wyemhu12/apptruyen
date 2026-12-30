package com.personal.apptruyen.tts.vieneu

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.SonicAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.tanh

private const val HEADROOM_GAIN = 0.891f // ~-1 dBFS pre-gain headroom for WSOLA overlap-add
private const val SOFT_KNEE_START = 0.85f
private const val SOFT_KNEE_RANGE = 0.11f // C^1-continuous tanh asymptote at 0.96f (~31,457)
private const val PCM16_SCALE = 32_767.0f
internal const val ANTI_POP_FADE_MS = 4

internal fun antiPopFadeSamples(sampleRate: Int = VieNeuArtifactCatalog.SAMPLE_RATE): Int =
    ((sampleRate.coerceAtLeast(1) * ANTI_POP_FADE_MS) / 1_000).coerceAtLeast(1)

/**
 * Applies a zero-allocation `C^1` raised-cosine fade-in across the first `min(length, fadeSamples)`
 * samples of [samples] so track starts and underrun recoveries never inject DC steps.
 */
internal fun applyFadeInInPlace(
    samples: ShortArray,
    length: Int = samples.size,
    fadeSamples: Int = antiPopFadeSamples(),
) {
    val n = minOf(length, samples.size)
    if (n <= 0 || fadeSamples <= 0) return
    val count = minOf(n, fadeSamples)
    for (i in 0 until count) {
        val gain = 0.5 * (1.0 - cos(PI * i / count.toDouble()))
        samples[i] =
            (samples[i].toDouble() * gain)
                .roundToInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                .toShort()
    }
}

/**
 * Applies a zero-allocation `C^1` raised-cosine fade-out ending strictly at `0` on sample `n - 1`.
 */
internal fun applyFadeOutInPlace(
    samples: ShortArray,
    length: Int = samples.size,
    fadeSamples: Int = antiPopFadeSamples(),
) {
    val n = minOf(length, samples.size)
    if (n <= 0 || fadeSamples <= 0) return
    val count = minOf(n, fadeSamples)
    val start = n - count
    for (i in 0 until count) {
        val gain = 0.5 * (1.0 + cos(PI * (i + 1) / count.toDouble()))
        val idx = start + i
        samples[idx] =
            (samples[idx].toDouble() * gain)
                .roundToInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                .toShort()
    }
}

/**
 * Builds a bounded `fadeSamples`-long raised-cosine decay ramp from [startSample] down to `0`
 * (used when `1.0x` bypass mode reaches EOS after a non-zero tail sample).
 */
internal fun buildDecayRampToZero(
    startSample: Short,
    fadeSamples: Int = antiPopFadeSamples(),
): ShortArray {
    val count = fadeSamples.coerceAtLeast(1)
    val out = ShortArray(count)
    val base = startSample.toDouble()
    for (i in 0 until count) {
        val gain = 0.5 * (1.0 + cos(PI * (i + 1) / count.toDouble()))
        out[i] =
            (base * gain)
                .roundToInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                .toShort()
    }
    return out
}

/**
 * Converts mono float32 audio into signed 16-bit PCM with `-1 dBFS` headroom,
 * a `C^1`-continuous tanh soft-knee limiter above `0.85f` (asymptotic ceiling `0.96f`),
 * and non-finite (`NaN`/`Infinity`) sanitization so WSOLA time-stretching never clips.
 */
internal fun floatToPcm16SoftLimit(
    pcm: FloatArray,
    out: ShortArray,
) {
    val count = minOf(pcm.size, out.size)
    for (i in 0 until count) {
        val raw = pcm[i]
        if (!raw.isFinite()) {
            out[i] = 0
            continue
        }
        val scaled = raw * HEADROOM_GAIN
        val absScaled = abs(scaled)
        val limited =
            if (absScaled <= SOFT_KNEE_START) {
                scaled
            } else {
                val excess = (absScaled - SOFT_KNEE_START) / SOFT_KNEE_RANGE
                val shaped = SOFT_KNEE_START + SOFT_KNEE_RANGE * tanh(excess.toDouble()).toFloat()
                if (scaled < 0f) -shaped else shaped
            }
        out[i] =
            (limited * PCM16_SCALE)
                .roundToInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                .toShort()
    }
}

/**
 * Writer-coroutine-local in-process PCM16 mono time-stretcher wrapping Media3 [SonicAudioProcessor].
 *
 * Eliminates Android/Samsung AudioFlinger `TimestretchBufferProvider` distortion by running Sonic
 * in-process and feeding native `1.0x` `ENCODING_PCM_16BIT` into `AudioTrack`, with:
 * - Zero-copy bypass when `|speed - 1.0f| < 0.005f && |pitch - 1.0f| < 0.005f`
 * - Idempotent [configureAndDrain] preserving WSOLA state across streaming chunks
 * - Single-call `queueEndOfStream()` + bounded drain immune to Media3 `pitch < 1.0f` EOS hangs
 */
@OptIn(UnstableApi::class)
internal class SonicPcmTimeStretcher(
    private val sampleRate: Int = VieNeuArtifactCatalog.SAMPLE_RATE,
) {
    private val sonic = SonicAudioProcessor()

    var configured: Boolean = false
        private set

    private var activeSpeed: Float = 1.0f
    private var activePitch: Float = 1.0f
    private var bypassMode: Boolean = true

    private var inByteBuf: ByteBuffer =
        ByteBuffer
            .allocateDirect(INITIAL_INPUT_SHORTS * Short.SIZE_BYTES)
            .order(ByteOrder.nativeOrder())

    private var outputBuffer: ShortArray = ShortArray(INITIAL_OUTPUT_SHORTS)

    val outputShorts: ShortArray
        get() = outputBuffer

    fun isBypass(
        speed: Float,
        pitch: Float,
    ): Boolean = abs(speed - 1.0f) < PARAM_EPSILON && abs(pitch - 1.0f) < PARAM_EPSILON

    /**
     * Ensures Sonic matches `(speed, pitch)`.
     *
     * Returns `0` immediately without flushing if already configured for the same `(speed, pitch)`.
     * On genuine transitions from an active Sonic configuration (including active -> bypass),
     * drains remaining Sonic tail samples into [outputShorts] and returns the drained short count.
     */
    fun configureAndDrain(
        speed: Float,
        pitch: Float,
    ): Int {
        val clampedSpeed = speed.coerceIn(MIN_PARAM, MAX_PARAM)
        val clampedPitch = pitch.coerceIn(MIN_PARAM, MAX_PARAM)
        if (configured &&
            abs(clampedSpeed - activeSpeed) < PARAM_EPSILON &&
            abs(clampedPitch - activePitch) < PARAM_EPSILON
        ) {
            return 0
        }

        val drainedCount =
            if (configured && !bypassMode) {
                drainEndOfStreamInternal()
            } else {
                0
            }

        activeSpeed = clampedSpeed
        activePitch = clampedPitch
        configured = true

        if (isBypass(clampedSpeed, clampedPitch)) {
            sonic.reset()
            bypassMode = true
        } else {
            sonic.setSpeed(clampedSpeed)
            sonic.setPitch(clampedPitch)
            sonic.configure(AudioProcessor.AudioFormat(sampleRate, 1, C.ENCODING_PCM_16BIT))
            sonic.flush(AudioProcessor.StreamMetadata.DEFAULT)
            bypassMode = !sonic.isActive()
        }
        return drainedCount
    }

    /**
     * Processes `[0, length)` PCM16 mono shorts.
     * In bypass mode, returns `shorts to length` zero-copy; otherwise returns `outputShorts to outLen`.
     */
    fun process(
        shorts: ShortArray,
        length: Int = shorts.size,
    ): Pair<ShortArray, Int> {
        if (length <= 0) return shorts to 0
        if (!configured || bypassMode) return shorts to length

        val byteCount = length * Short.SIZE_BYTES
        ensureInputCapacityBytes(byteCount)
        inByteBuf.clear()
        inByteBuf.asShortBuffer().put(shorts, 0, length)
        // Explicit position(0)/limit(byteCount): ShortBuffer view writes do not advance inByteBuf.position()
        inByteBuf.position(0)
        inByteBuf.limit(byteCount)

        var outLen = 0
        var iter = 0
        while (inByteBuf.hasRemaining() && iter < MAX_PROCESS_ITERS) {
            iter += 1
            val beforeRem = inByteBuf.remaining()
            sonic.queueInput(inByteBuf)
            outLen = drainAvailableOutput(outLen)
            if (inByteBuf.remaining() == beforeRem && beforeRem > 0) {
                break
            }
        }
        outLen = drainAvailableOutput(outLen)
        return outputBuffer to outLen
    }

    /**
     * Signals EOS strictly once, drains remaining Sonic frames into [outputShorts] in a bounded loop,
     * resets Sonic, and returns the drained short count.
     */
    fun drainEndOfStream(): Int {
        if (!configured || bypassMode) {
            configured = false
            bypassMode = true
            return 0
        }
        val drained = drainEndOfStreamInternal()
        configured = false
        bypassMode = true
        return drained
    }

    fun reset() {
        sonic.reset()
        configured = false
        bypassMode = true
    }

    private fun drainEndOfStreamInternal(): Int {
        sonic.queueEndOfStream()
        var outLen = 0
        var consecutiveEmpty = 0
        for (iter in 0 until MAX_EOS_DRAIN_ITERS) {
            val nextLen = drainAvailableOutput(outLen)
            val produced = nextLen - outLen
            outLen = nextLen
            if (sonic.isEnded()) {
                break
            }
            if (produced == 0) {
                consecutiveEmpty += 1
                if (consecutiveEmpty >= MAX_CONSECUTIVE_EMPTY_EOS) {
                    break
                }
            } else {
                consecutiveEmpty = 0
            }
        }
        sonic.reset()
        return outLen
    }

    private fun drainAvailableOutput(currentOutLen: Int): Int {
        var outLen = currentOutLen
        var iter = 0
        while (iter < MAX_OUTPUT_PULL_ITERS) {
            iter += 1
            val out = sonic.getOutput()
            val bytes = out.remaining()
            if (bytes < Short.SIZE_BYTES) {
                break
            }
            val shortsCount = bytes / Short.SIZE_BYTES
            ensureOutputCapacity(outLen + shortsCount)
            out.order(ByteOrder.nativeOrder()).asShortBuffer().get(outputBuffer, outLen, shortsCount)
            out.position(out.position() + shortsCount * Short.SIZE_BYTES)
            outLen += shortsCount
        }
        return outLen
    }

    private fun ensureInputCapacityBytes(requiredBytes: Int) {
        if (inByteBuf.capacity() >= requiredBytes) return
        val newCap = maxOf(requiredBytes.toLong(), inByteBuf.capacity().toLong() * 2L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        inByteBuf = ByteBuffer.allocateDirect(newCap).order(ByteOrder.nativeOrder())
    }

    private fun ensureOutputCapacity(requiredShorts: Int) {
        if (outputBuffer.size >= requiredShorts) return
        val newCap = maxOf(requiredShorts.toLong(), outputBuffer.size.toLong() * 2L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        outputBuffer = outputBuffer.copyOf(newCap)
    }

    companion object {
        private const val MIN_PARAM = 0.5f
        private const val MAX_PARAM = 2.0f
        private const val PARAM_EPSILON = 0.005f
        private const val INITIAL_INPUT_SHORTS = 16_384
        private const val INITIAL_OUTPUT_SHORTS = 16_384
        private const val MAX_PROCESS_ITERS = 128
        private const val MAX_EOS_DRAIN_ITERS = 256
        private const val MAX_OUTPUT_PULL_ITERS = 64
        private const val MAX_CONSECUTIVE_EMPTY_EOS = 2
    }
}
