package com.personal.apptruyen.tts.vieneu

import android.content.Context
import android.os.Build
import android.os.PerformanceHintManager
import android.os.Process
import androidx.annotation.RequiresApi
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher
import timber.log.Timber
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs

private const val DEFAULT_SAMPLES_PER_FRAME = 3_840
private const val MIN_TARGET_WORK_NANOS = 10_000_000L
private const val MAX_TARGET_WORK_NANOS = 200_000_000L
private const val TARGET_UPDATE_EPSILON_NANOS = 1_000_000L
private const val MIN_ADPF_SESSION_TARGET_NANOS = 1_000_000L
private const val MAX_TOTAL_HINT_TIDS = 12
private const val MAX_DISCOVERED_ORT_TIDS = MAX_TOTAL_HINT_TIDS - 1

/**
 * Computes the ADPF target CPU work budget per synthesized MOSS frame:
 * `(frameDurationNanos / speed) * headroomFactor`, clamped to `[10 ms, 200 ms]`.
 */
internal fun computeAdpfTargetWorkNanos(
    playbackSpeed: Float,
    samplesPerFrame: Int = DEFAULT_SAMPLES_PER_FRAME,
    sampleRate: Int = VieNeuArtifactCatalog.SAMPLE_RATE,
    headroomFactor: Double = 0.75,
): Long {
    val safeSpeed = playbackSpeed.coerceIn(0.5f, 2.0f).toDouble()
    val safeSamples = samplesPerFrame.coerceAtLeast(1).toDouble()
    val safeRate = sampleRate.coerceAtLeast(1).toDouble()
    val safeHeadroom = headroomFactor.coerceIn(0.25, 1.0)
    val frameAudioNanos = (safeSamples / safeRate) * 1_000_000_000.0
    val rawTarget = (frameAudioNanos / safeSpeed) * safeHeadroom
    return rawTarget.toLong().coerceIn(MIN_TARGET_WORK_NANOS, MAX_TARGET_WORK_NANOS)
}

/**
 * Creates a dedicated single-thread daemon [ExecutorCoroutineDispatcher] whose thread
 * elevates its Linux priority to [androidPriority] cleanly (no-op on pure JVM unit tests).
 */
internal fun createDedicatedAudioDispatcher(
    threadName: String,
    androidPriority: Int,
): ExecutorCoroutineDispatcher {
    val executor =
        Executors.newSingleThreadExecutor { runnable ->
            Thread(
                {
                    try {
                        Process.setThreadPriority(androidPriority)
                    } catch (_: Throwable) {
                        // Pure JVM unit tests lack Android bionic Process stubs
                    }
                    runnable.run()
                },
                threadName,
            ).apply {
                isDaemon = true
            }
        }
    return executor.asCoroutineDispatcher()
}

internal fun safeCurrentLinuxTid(): Int =
    try {
        Process.myTid()
    } catch (_: Throwable) {
        0
    }

/**
 * Abstraction over Android Dynamic Performance Framework (ADPF) hint sessions so
 * [VieNeuOnnxSynthesizer] stays decoupled from `Context` and runs cleanly in JVM tests.
 */
interface ISynthesisPerformanceHint {
    fun openSession(
        tids: IntArray,
        initialTargetNanos: Long,
    ): ISynthesisHintSession?
}

interface ISynthesisHintSession : AutoCloseable {
    val isActive: Boolean

    fun updateTargetWorkDuration(targetNanos: Long)

    fun reportActualWorkDuration(actualNanos: Long)

    fun updateThreads(tids: IntArray): Boolean
}

object NoOpSynthesisPerformanceHint : ISynthesisPerformanceHint {
    override fun openSession(
        tids: IntArray,
        initialTargetNanos: Long,
    ): ISynthesisHintSession? = null
}

/**
 * Discovers ONNX Runtime internal C++ intra-op worker TIDs safely via `/proc/self/task` snapshot
 * diffs while rejecting unrelated runtime/audio/network threads.
 */
internal object OrtWorkerTidDiscovery {
    private val EXCLUDED_COMM_PREFIXES =
        listOf(
            "Binder:",
            "RenderThread",
            "hwuiTask",
            "JDWP",
            "HeapTaskDaemon",
            "ReferenceQueue",
            "Finalizer",
            "Signal Catcher",
            "Profile Saver",
            "Jit thread",
            "GC",
            "AudioTrack",
            "ExoPlayer",
            "Media",
            "OkHttp",
            "Okio",
            "DefaultDispatch",
            "kotlinx.corouti",
            "VieNeuAudioWrit",
            "LeakCanary",
            "Arch",
            "pool-",
            "Timer-",
            "AsyncTask",
            "Connectivity",
            "DNS",
            "Chrome",
            "WebView",
            "CrRenderer",
        )

    fun readTaskMap(procTaskDir: File = File("/proc/self/task")): Map<Int, String> {
        val entries =
            try {
                procTaskDir.listFiles()
            } catch (_: Throwable) {
                null
            } ?: return emptyMap()

        val result = LinkedHashMap<Int, String>(entries.size)
        for (entry in entries) {
            val tid = entry.name.toIntOrNull() ?: continue
            if (tid <= 0) continue
            val comm =
                try {
                    File(entry, "comm").readText(Charsets.UTF_8).trim()
                } catch (_: Throwable) {
                    ""
                }
            result[tid] = comm
        }
        return result
    }

    fun isTidAlive(
        tid: Int,
        procTaskDir: File = File("/proc/self/task"),
    ): Boolean =
        tid > 0 &&
            try {
                File(procTaskDir, tid.toString()).exists()
            } catch (_: Throwable) {
                false
            }

    fun filterCandidateOrtTids(
        before: Map<Int, String>,
        after: Map<Int, String>,
        excludeTids: Set<Int> = emptySet(),
        creatorComm: String = "",
        maxTids: Int = MAX_DISCOVERED_ORT_TIDS,
    ): IntArray {
        val safeMax = maxTids.coerceAtLeast(0)
        if (safeMax == 0) return IntArray(0)
        val candidates = ArrayList<Int>()
        for ((tid, comm) in after) {
            if (tid <= 0 || tid in before || tid in excludeTids) continue
            val matchesCreator = creatorComm.isNotEmpty() && comm == creatorComm
            val excludedByPrefix = EXCLUDED_COMM_PREFIXES.any { comm.startsWith(it, ignoreCase = false) }
            if (matchesCreator || !excludedByPrefix) {
                candidates += tid
            }
        }
        candidates.sort()
        return if (candidates.size > safeMax) {
            candidates.subList(0, safeMax).toIntArray()
        } else {
            candidates.toIntArray()
        }
    }

    fun buildHintTids(
        synthTid: Int,
        ortTids: IntArray,
        isTidAlive: (Int) -> Boolean,
    ): IntArray {
        val ordered = LinkedHashSet<Int>(MAX_TOTAL_HINT_TIDS)
        if (synthTid > 0) {
            ordered.add(synthTid)
        }
        for (tid in ortTids) {
            if (ordered.size >= MAX_TOTAL_HINT_TIDS) break
            if (tid > 0 && tid != synthTid && isTidAlive(tid)) {
                ordered.add(tid)
            }
        }
        return ordered.toIntArray()
    }
}

internal interface PlatformHintSessionDelegate : AutoCloseable {
    fun updateTargetWorkDuration(targetNanos: Long)

    fun reportActualWorkDuration(actualNanos: Long)

    fun setThreads(tids: IntArray): Boolean
}

internal class ManagedSynthesisHintSession(
    private val delegate: PlatformHintSessionDelegate,
    initialTargetNanos: Long,
) : ISynthesisHintSession {
    private val closed = AtomicBoolean(false)

    @Volatile
    private var lastTargetNanos: Long = initialTargetNanos.coerceAtLeast(MIN_ADPF_SESSION_TARGET_NANOS)

    override val isActive: Boolean
        get() = !closed.get()

    override fun updateTargetWorkDuration(targetNanos: Long) {
        if (closed.get()) return
        val safeTarget = targetNanos.coerceAtLeast(MIN_ADPF_SESSION_TARGET_NANOS)
        if (abs(safeTarget - lastTargetNanos) < TARGET_UPDATE_EPSILON_NANOS) return
        try {
            delegate.updateTargetWorkDuration(safeTarget)
            lastTargetNanos = safeTarget
        } catch (e: Throwable) {
            Timber.w(e, "ADPF updateTargetWorkDuration failed (target=%d)", safeTarget)
        }
    }

    override fun reportActualWorkDuration(actualNanos: Long) {
        if (closed.get() || actualNanos <= 0L) return
        try {
            delegate.reportActualWorkDuration(actualNanos)
        } catch (e: Throwable) {
            Timber.w(e, "ADPF reportActualWorkDuration failed (actual=%d)", actualNanos)
        }
    }

    override fun updateThreads(tids: IntArray): Boolean {
        if (closed.get() || tids.isEmpty()) return false
        return try {
            delegate.setThreads(tids)
        } catch (e: Throwable) {
            Timber.w(e, "ADPF setThreads failed (count=%d)", tids.size)
            false
        }
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        try {
            delegate.close()
        } catch (e: Throwable) {
            Timber.w(e, "ADPF session.close() failed")
        }
    }
}

@Singleton
class AndroidSynthesisPerformanceHint
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) : ISynthesisPerformanceHint {
        override fun openSession(
            tids: IntArray,
            initialTargetNanos: Long,
        ): ISynthesisHintSession? {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
            return openPlatformSession(tids, initialTargetNanos)
        }

        @RequiresApi(Build.VERSION_CODES.S)
        private fun openPlatformSession(
            tids: IntArray,
            initialTargetNanos: Long,
        ): ISynthesisHintSession? {
            val hintManager =
                try {
                    context.getSystemService(PerformanceHintManager::class.java)
                } catch (e: Throwable) {
                    Timber.w(e, "PerformanceHintManager lookup failed")
                    null
                } ?: return null

            return createSessionWithFallback(
                tids = tids,
                initialTargetNanos = initialTargetNanos,
                createNativeSession = { candidateTids, target ->
                    hintManager.createHintSession(candidateTids, target)?.let { session ->
                        wrapPlatformSession(session)
                    }
                },
            )
        }

        @RequiresApi(Build.VERSION_CODES.S)
        private fun wrapPlatformSession(session: PerformanceHintManager.Session): PlatformHintSessionDelegate =
            object : PlatformHintSessionDelegate {
                override fun updateTargetWorkDuration(targetNanos: Long) {
                    session.updateTargetWorkDuration(targetNanos)
                }

                override fun reportActualWorkDuration(actualNanos: Long) {
                    session.reportActualWorkDuration(actualNanos)
                }

                override fun setThreads(tids: IntArray): Boolean {
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return false
                    session.setThreads(tids)
                    return true
                }

                override fun close() {
                    session.close()
                }
            }

        internal companion object {
            internal fun createSessionWithFallback(
                tids: IntArray,
                initialTargetNanos: Long,
                createNativeSession: (IntArray, Long) -> PlatformHintSessionDelegate?,
            ): ISynthesisHintSession? {
                val filtered =
                    tids
                        .filter { it > 0 }
                        .distinct()
                        .take(MAX_TOTAL_HINT_TIDS)
                        .toIntArray()
                if (filtered.isEmpty()) return null
                val safeTarget = initialTargetNanos.coerceAtLeast(MIN_ADPF_SESSION_TARGET_NANOS)
                val primary =
                    try {
                        createNativeSession(filtered, safeTarget)
                    } catch (e: Throwable) {
                        Timber.w(e, "ADPF createHintSession threw for %d tids", filtered.size)
                        null
                    }
                if (primary != null) {
                    return ManagedSynthesisHintSession(primary, safeTarget)
                }
                if (filtered.size <= 1) return null
                val fallbackTids = intArrayOf(filtered[0])
                val fallback =
                    try {
                        createNativeSession(fallbackTids, safeTarget)
                    } catch (e: Throwable) {
                        Timber.w(e, "ADPF fallback createHintSession threw for synthTid=%d", filtered[0])
                        null
                    } ?: return null
                return ManagedSynthesisHintSession(fallback, safeTarget)
            }
        }
    }
