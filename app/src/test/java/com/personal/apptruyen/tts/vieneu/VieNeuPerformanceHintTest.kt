package com.personal.apptruyen.tts.vieneu

import android.content.Context
import android.os.PowerManager
import android.provider.Settings
import com.personal.apptruyen.ui.settings.buildAppBatterySettingsTarget
import com.personal.apptruyen.ui.settings.isIgnoringBatteryOptimizationsSafe
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assertions.fail
import org.junit.jupiter.api.Test
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
class VieNeuPerformanceHintTest {
    private class FakePlatformSession(
        private val setThreadsResult: Boolean = true,
    ) : PlatformHintSessionDelegate {
        val targetUpdates = mutableListOf<Long>()
        val reportedWorks = mutableListOf<Long>()
        val threadUpdates = mutableListOf<IntArray>()
        val closeCount = AtomicInteger(0)

        override fun updateTargetWorkDuration(targetNanos: Long) {
            targetUpdates += targetNanos
        }

        override fun reportActualWorkDuration(actualNanos: Long) {
            reportedWorks += actualNanos
        }

        override fun setThreads(tids: IntArray): Boolean {
            threadUpdates += tids
            return setThreadsResult
        }

        override fun close() {
            closeCount.incrementAndGet()
        }
    }

    // TC-07: ORT worker TID diff filtering & liveness check
    @Test
    fun `TC-07 OrtWorkerTidDiscovery filters newly spawned ORT worker threads and excludes non-ORT threads`() {
        val before =
            mapOf(
                100 to "main",
                101 to "VieNeuSynthWork",
                102 to "Binder:123_1",
            )
        val after =
            before +
                mapOf(
                    201 to "VieNeuSynthWork", // inherited comm child from ORT pool creation
                    202 to "ort-intra-0",
                    203 to "Binder:123_2",
                    204 to "OkHttp Dispatcher",
                    205 to "AudioTrack",
                    206 to "VieNeuAudioWrit",
                    207 to "DefaultDispatch",
                    208 to "RenderThread",
                    209 to "ort-intra-1",
                )

        val discovered =
            OrtWorkerTidDiscovery.filterCandidateOrtTids(
                before = before,
                after = after,
                excludeTids = setOf(101),
                creatorComm = "VieNeuSynthWork",
            )
        assertArrayEquals(intArrayOf(201, 202, 209), discovered)

        // Cap at 11 discovered ORT TIDs
        val manyAfter = LinkedHashMap(before)
        for (i in 1..20) {
            manyAfter[300 + i] = "ort-worker-$i"
        }
        val capped =
            OrtWorkerTidDiscovery.filterCandidateOrtTids(
                before = before,
                after = manyAfter,
                excludeTids = setOf(101),
                creatorComm = "VieNeuSynthWork",
            )
        assertEquals(11, capped.size)

        // buildHintTids places synthTid first, strips dead/duplicate TIDs, and caps total <= 12
        val deadTid = 202
        val hintTids =
            OrtWorkerTidDiscovery.buildHintTids(
                synthTid = 101,
                ortTids = intArrayOf(101, 201, deadTid, 201, 209) + (301..320).toList().toIntArray(),
                isTidAlive = { it != deadTid },
            )
        assertEquals(101, hintTids[0])
        assertFalse(deadTid in hintTids)
        assertEquals(12, hintTids.size)
        assertEquals(hintTids.toSet().size, hintTids.size)
    }

    // TC-08: ADPF target work formula, multi-TID fallback & safe session lifecycle
    @Test
    fun `TC-08 ADPF target duration scales cleanly, falls back to synthTid on rejection, and deduplicates updates`() {
        assertEquals(60_000_000L, computeAdpfTargetWorkNanos(1.0f))
        val target14 = computeAdpfTargetWorkNanos(1.4f)
        assertTrue(target14 in 42_857_140L..42_857_145L, "Expected ~42_857_143 ns at 1.4x, got $target14")
        assertEquals(30_000_000L, computeAdpfTargetWorkNanos(2.0f))

        // Multi-TID rejection via null falls back to single [synthTid]
        val seenTidsNullFallback = mutableListOf<List<Int>>()
        val fallbackSessionA = FakePlatformSession()
        val openedA =
            AndroidSynthesisPerformanceHint.createSessionWithFallback(
                tids = intArrayOf(101, 201, 202),
                initialTargetNanos = target14,
                createNativeSession = { tids, _ ->
                    seenTidsNullFallback += tids.toList()
                    if (tids.size > 1) null else fallbackSessionA
                },
            )
        assertNotNull(openedA)
        assertEquals(listOf(listOf(101, 201, 202), listOf(101)), seenTidsNullFallback)

        // Multi-TID exception caught + fallback to single [synthTid]
        val safeOpened =
            AndroidSynthesisPerformanceHint.createSessionWithFallback(
                tids = intArrayOf(101, 201, 202),
                initialTargetNanos = target14,
                createNativeSession = { tids, _ ->
                    if (tids.size > 1) throw IllegalArgumentException("Foreign TID")
                    fallbackSessionA
                },
            )
        assertNotNull(safeOpened)

        // Empty TIDs -> null cleanly
        assertNull(
            AndroidSynthesisPerformanceHint.createSessionWithFallback(
                tids = intArrayOf(),
                initialTargetNanos = target14,
                createNativeSession = { _, _ -> FakePlatformSession() },
            ),
        )

        // Target dedup (< 1 ms ignored, >= 1 ms applied), non-positive work ignored, close() idempotent
        val platform = FakePlatformSession()
        val session = ManagedSynthesisHintSession(platform, 42_857_143L)
        session.updateTargetWorkDuration(43_200_000L) // delta < 1ms -> ignored
        assertEquals(0, platform.targetUpdates.size)
        session.updateTargetWorkDuration(30_000_000L) // delta >= 1ms -> forwarded
        assertEquals(listOf(30_000_000L), platform.targetUpdates)

        session.reportActualWorkDuration(0L)
        session.reportActualWorkDuration(-5_000L)
        session.reportActualWorkDuration(18_500_000L)
        assertEquals(listOf(18_500_000L), platform.reportedWorks)

        assertTrue(session.isActive)
        session.close()
        session.close()
        assertFalse(session.isActive)
        assertEquals(1, platform.closeCount.get())
        session.reportActualWorkDuration(15_000_000L)
        assertEquals(1, platform.reportedWorks.size)
    }

    // TC-09: Bounded ORT spin-wait config, race-free synth executor shutdown & CPU-only ADPF duration isolation
    @Test
    fun `TC-09 spin config is bounded, ADPF excludes pacing delays, and concurrent unload avoids executor rejection`() =
        runTest {
            assertEquals("1", resolveIntraOpSpinControl())
            assertEquals("500", resolveIntraOpSpinDurationUs())
            assertEquals("0", resolveInterOpSpinControl())

            val fakeSession = FakePlatformSession()
            val managed = ManagedSynthesisHintSession(fakeSession, computeAdpfTargetWorkNanos(1.4f))
            val synth = VieNeuOnnxSynthesizer(performanceHint = NoOpSynthesisPerformanceHint)

            // Verify measureCpuAndReportHint excludes 120 ms pacing delay inside emitBlock
            synth.measureCpuAndReportHint(
                hintSession = managed,
                cpuBlock = {
                    val sum = (1..200).sum()
                    sum > 0
                },
                emitBlock = {
                    delay(120L)
                },
            )
            assertEquals(1, fakeSession.reportedWorks.size)
            assertTrue(
                fakeSession.reportedWorks.single() in 1L until 50_000_000L,
                "Expected CPU-only work duration < 50ms (excluding 120ms delay), got ${fakeSession.reportedWorks.single()}",
            )

            // Verify concurrent unload() while synth task is suspended on pacing causes ZERO RejectedExecutionException
            var workerThreadName = ""
            var completedAfterUnload = false
            val insideTask = AtomicBoolean(false)
            val taskJob =
                launch {
                    completedAfterUnload =
                        synth.withSynthDispatcher {
                            workerThreadName = Thread.currentThread().name
                            insideTask.set(true)
                            delay(80L)
                            // Resuming after concurrent unload() must still succeed on the same worker
                            true
                        }
                }
            while (!insideTask.get()) {
                delay(5L)
            }
            synth.unload()
            taskJob.join()
            assertTrue(completedAfterUnload)
            assertTrue(workerThreadName.startsWith("VieNeuSynthWorker"), "Expected VieNeuSynthWorker, got $workerThreadName")

            // Verify cancellation still bubbles cleanly
            try {
                synth.measureCpuAndReportHint(
                    hintSession = managed,
                    cpuBlock = { throw CancellationException("cancelled mid-frame") },
                    emitBlock = {},
                )
                fail("Expected CancellationException to rethrow")
            } catch (_: CancellationException) {
                // expected
            } finally {
                managed.close()
            }
            assertEquals(1, fakeSession.closeCount.get())
        }

    // TC-12: Battery-optimization helper resilience & app settings intent URI
    @Test
    fun `TC-12 battery helper handles null or throwing PowerManager and targets app details URI`() {
        val nullPmContext = mockk<Context>(relaxed = true)
        every { nullPmContext.packageName } returns "com.personal.apptruyen"
        every { nullPmContext.getSystemService(PowerManager::class.java) } returns null
        assertFalse(isIgnoringBatteryOptimizationsSafe(nullPmContext))

        val throwingContext = mockk<Context>(relaxed = true)
        every { throwingContext.packageName } returns "com.personal.apptruyen"
        every { throwingContext.getSystemService(PowerManager::class.java) } throws RuntimeException("binder failure")
        assertFalse(isIgnoringBatteryOptimizationsSafe(throwingContext))

        val unrestrictedPm = mockk<PowerManager>()
        every { unrestrictedPm.isIgnoringBatteryOptimizations("com.personal.apptruyen") } returns true
        val okContext = mockk<Context>(relaxed = true)
        every { okContext.packageName } returns "com.personal.apptruyen"
        every { okContext.getSystemService(PowerManager::class.java) } returns unrestrictedPm
        assertTrue(isIgnoringBatteryOptimizationsSafe(okContext))

        val target = buildAppBatterySettingsTarget("com.personal.apptruyen")
        assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, target.action)
        assertEquals("package:com.personal.apptruyen", target.uriString)
        val sourceText =
            File("app/src/main/java/com/personal/apptruyen/ui/settings/VieNeuBatteryOptimizationCard.kt").takeIf {
                it.exists()
            } ?: File("../app/src/main/java/com/personal/apptruyen/ui/settings/VieNeuBatteryOptimizationCard.kt")
        val cardText = sourceText.readText(Charsets.UTF_8)
        assertTrue(cardText.contains("Chạy nền khi tắt màn hình: Đã tối ưu"))
        assertTrue(cardText.contains("Chạy nền khi tắt màn hình: Có thể bị bóp CPU"))
        assertTrue(cardText.contains("Mở cài đặt pin"))
        assertTrue(cardText.contains("Mở cài đặt ứng dụng"))
    }
}
