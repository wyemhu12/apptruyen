# Plan: Fix VieNeu-TTS Screen-Off Crackling, Popping, and CPU Throttling

- **Status**: Completed
- **Revision**: 1
- **Date**: 2026-12-13
- **Planner**: @planner ([PLANNER_MODEL: inherit])

## Goal

Eliminate screen-off popping/crackling ("tiếng nổ lộp bộp"), voice garbling ("tiếng vỡ giọng"), and stuttering ("bị khựng") that emerge 30–60 seconds after locking the screen on Samsung Galaxy Z Fold 8 Ultra (Android 16 / API 36 / One UI, even with App Battery set to Unrestricted) and all Android API 26–36 devices running **VieNeu-TTS v3 Turbo** at `1.4x` (and across `0.5x–2.0x`), while keeping screen-on startup latency, all 456 existing unit tests, Clean Architecture boundaries, and 100% Vietnamese UI contracts intact:

1. **Real-Time Audio Writer Isolation, Deeper Buffers, Anti-Pop Micro-Fades & Underrun-Recovery Hysteresis (`AudioTrackStreamPlayer.kt`, `SonicPcmTimeStretcher.kt`)**:
   - Move `AudioTrackStreamPlayer`'s default writer off generic `Dispatchers.IO` (`nice = 0`) onto a dedicated single-thread daemon worker `"VieNeuAudioWriter"` elevated to `Process.THREAD_PRIORITY_URGENT_AUDIO` (`-19`), guarded by `activeWriterJobs = AtomicInteger(0)` and `synchronized(trackStateLock)` so executor shutdown happens race-free only once `activeWriterJobs == 0 && releaseRequested.get()` (zero `RejectedExecutionException`, zero `DefaultExecutor` fallback, zero leaked threads).
   - Increase `AndroidAudioTrackAdapter` hardware ring buffer from `2.0s` (`96,000` frames) to **`3.0s`** (`144,000` frames = `288 KB` @ 48 kHz mono `PCM_16BIT`) and `CHANNEL_CAPACITY` from `32` to **`64`**.
   - Make `preRollFramesForSpeed` screen-state-aware: keep screen-on latency unchanged (`320 ms` / `450 ms`), while enlarging screen-off pre-roll (`650 ms` / `850 ms`, clamped `<= bufferSizeInFrames / 2`).
   - Add `4 ms` (`192` samples @ 48 kHz) raised-cosine anti-pop fade-in/fade-out DSP (`applyFadeInInPlace`, `applyFadeOutInPlace`) applied on utterance start, underrun-recovery resume, and EOS tail (plus a `4 ms` cosine decay ramp to zero when bypass mode ends on a non-zero sample).
   - Add **underrun-recovery re-buffer hysteresis**: when `AudioTrack.getUnderrunCount()` increments during active playback, pause the track **without calling `flush()`** (preserving `playbackHeadPosition` monotonicity), accumulate recovery pre-roll (`500/650 ms` screen-on, `900/1,100 ms` screen-off) in writer-local `preRollQueue`, apply `4 ms` fade-in, and resume via `play()` + burst write (or immediately flush on `EndOfStream` so short tails never hang), breaking the 3–4 pops/sec 0-lead underrun death spiral.
2. **ADPF Performance Hint Sessions, Race-Free Audio-Priority Synth Worker, ORT Worker TID Discovery & Bounded Spin Control (`VieNeuPerformanceHint.kt`, `VieNeuOnnxSynthesizer.kt`, `TtsModule.kt`)**:
   - Move ONNX session creation and `synthesizeStream()` onto a dedicated single-thread daemon worker `"VieNeuSynthWorker"` elevated to `Process.THREAD_PRIORITY_AUDIO` (`-16`, strictly below `VieNeuAudioWriter`'s `-19`), managed via `activeSynthTasks = AtomicInteger(0)` + leaf `dispatcherLock` (`withSynthDispatcher`) so `unloadLocked()` closes the executor only when `activeSynthTasks == 0` (otherwise the exiting task closes it in `finally`), eliminating `RejectedExecutionException` during concurrent `unload()` and leaving zero idle threads after 3-minute idle RAM unload.
   - Introduce `ISynthesisPerformanceHint` / `AndroidSynthesisPerformanceHint` (API 31+ `PerformanceHintManager`, bound in `TtsModule.kt`) reporting strictly per-frame CPU inference duration (`ac + dec + moss`, **never** including `onAudioChunk` pacing `delay()` or blocking `AudioTrack.writeBlocking()` threads) against real-time budget `(80 ms / speed) * 0.75` (`60.0 ms` @ `1.0x`, `42.86 ms` @ `1.4x`, `30.0 ms` @ `2.0x`).
   - Safely discover ONNX Runtime's internal C++ intra-op worker TIDs via `/proc/self/task` snapshot diff around session creation (and one-time lazy-spawn fallback around first `runPrefill`), excluding non-ORT threads (`Binder:`, `OkHttp`, `AudioTrack`, `VieNeuAudioWrit`, `RenderThread`, `DefaultDispatch`, etc.), verifying liveness before session creation, and automatically falling back to `[synthTid]` if `createHintSession` rejects multi-TID or returns `null`.
   - Configure bounded ORT intra-op spin-wait on both `options` and `acousticOptions`: `"session.intra_op.allow_spinning" = "1"`, **`"session.intra_op.spin_duration_us" = "500"`** (500 µs CPU-calibrated spin window across 18 back-to-back ONNX ops/frame while sleeping promptly during pacing/idle), and `"session.inter_op.allow_spinning" = "0"`.
3. **Dynamic Screen-Off Lead Buffering & Telemetry (`VieNeuTtsBackend.kt`)**:
   - Raise screen-on `MAX_BUFFERED_LEAD_SECONDS` from `3.5f` to **`4.5f`** and expand dynamically to **`7.0f`** whenever `isScreenOffProvider()` returns `true` (evaluated live per pacing iteration so locking the screen mid-paragraph immediately builds deep cushion).
   - Emit structured `Timber.d` utterance telemetry including `screenOff`, `adpf`, `underruns=+Δ (total)`, and `rebuffers=+Δ`.
4. **Eliminate Simultaneous 44.1 kHz / 48 kHz AudioFlinger Mixing & Wire Screen-Off Provider (`TtsPocketModePolicy.kt`, `TtsService.kt`)**:
   - Extract pure-Kotlin policy `TtsPocketModePolicy.shouldRunSilentPlayer(activeEngineMode, state)` so `R.raw.silence` (`44.1 kHz` looping every `1.0s`) runs **only** for `TtsEngineMode.SYSTEM` active states or `TtsPlaybackStateMachine.State.BufferingAutoAdvance` chapter gaps — never simultaneously with VieNeu's `48 kHz` `AudioTrack` during `Playing`.
   - Wire `isScreenOffProvider = { isScreenCurrentlyOff() }` (`PowerManager.isInteractive`) from `TtsService` into both `AudioTrackStreamPlayer` and `VieNeuTtsBackend`.
5. **100% Vietnamese Samsung/Android Battery-Optimization Guidance Card (`VieNeuBatteryOptimizationCard.kt`, `TtsSettingsSection.kt`)**:
   - Add a live battery-optimization status card in the VieNeu settings block using `PowerManager.isIgnoringBatteryOptimizations(context.packageName)` refreshed on `Lifecycle.Event.ON_RESUME` (via `LifecycleEventEffect`, zero Manifest permissions) with a 1-tap button opening `Settings.ACTION_APPLICATION_DETAILS_SETTINGS` so Samsung users can set Pin = "Không hạn chế" and exempt AppTruyen from "Ứng dụng ngủ".

## Out of Scope

- Modifying `app/build.gradle.kts`, `AndroidManifest.xml`, `app/lint.xml`, or `app/proguard-rules.pro` (no new dependencies or permissions; `PerformanceHintManager` is in Android SDK `compileSdk = 36` gated by `Build.VERSION.SDK_INT >= Build.VERSION_CODES.S`; `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` is intentionally **not** added).
- Changing ONNX model binaries, SHA-256 catalog (`VieNeuModels.kt`), `VieNeuModelManager.kt`, `SeaG2pPhonemizer.kt`, `VieNeuTextChunker.kt`, `VieNeuSampler.kt`, or `MossStreamingCodec.kt`.
- Changing Room 3 database (`AppDatabase` v9), `SettingsDataStore` keys, Backup/Restore ZIP schema, `SettingsScreen.kt`, `SettingsViewModel.kt`, `TtsManager.kt`, `TtsPlayer.kt`, `SystemTtsBackend.kt`, or Pocket Mode volume double-press controller behavior.
- Adding GPU/NNAPI/QNN/Hexagon execution providers for ONNX Runtime.

## Skills Loaded & Applied

- `apptruyen-debug`: Reviewed `docs/lessons-learned.md` (especially the 2026-12-09 VieNeu 1.4x entry) and traced the 5 interacting screen-off failure modes from confirmed real-device evidence (Samsung Galaxy Z Fold 8 Ultra, Android 16 / One UI, 30–60s screen-off delay) to exact production code sites (`Dispatchers.IO` / `Dispatchers.Default` `nice = 0` throttling, zero ADPF hints + `allow_spinning = "0"` futex storm, zero anti-pop micro-fades & zero underrun-recovery hysteresis causing a 3–4 pops/sec death spiral, fixed `3.5s` lead / `2.0s` track buffer, and simultaneous `44.1 kHz` `silentPlayer` AudioFlinger mixing).
- `apptruyen-investigate`: Audited every caller, DI binding, and existing unit test across `app/src/main` and `app/src/test` (`AudioTrackStreamPlayer.kt`, `SonicPcmTimeStretcher.kt`, `VieNeuOnnxSynthesizer.kt`, `VieNeuTtsBackend.kt`, `TtsModule.kt`, `TtsService.kt`, `TtsPocketModePolicy.kt`, `TtsSettingsSection.kt`, `SettingsScreen.kt`, `AudioTrackStreamPlayerTest.kt`, `VieNeuOnnxSynthesizerFlushTest.kt`, `VieNeuTtsBackendTest.kt`, `TtsPocketModePolicyTest.kt`) and identified two exact existing assertions (`AudioTrackStreamPlayerTest` `TC-04(d)` and `VieNeuTtsBackendTest` `TC-10`) requiring explicit Type C Test Contract updates.
- `apptruyen-audit`: Enforced Clean Architecture boundaries (zero `Context` in `VieNeuOnnxSynthesizer` via `ISynthesisPerformanceHint` DI binding), strict concurrency hygiene (non-nested leaf locks `trackStateLock`, `session.accountingLock`, and `dispatcherLock`, refcounted executor shutdown via `activeWriterJobs` and `activeSynthTasks`, zero `runBlocking`, zero `GlobalScope`, zero `!!`, `CancellationException` rethrown everywhere), file/function size budgets (extracting `VieNeuPerformanceHint.kt` and `VieNeuBatteryOptimizationCard.kt` to keep `VieNeuOnnxSynthesizer.kt` and `TtsSettingsSection.kt` lean), 100% Vietnamese UI using Material 3 tokens, and non-mirror unit tests.

## Assumptions & Dependencies

- `[SRC]` `app/build.gradle.kts:22-29,123-125,176,179`: `minSdk = 26`, `compileSdk = 36`, `targetSdk = 36`, `androidx.lifecycle:lifecycle-runtime-compose:2.10.0` (provides `LifecycleEventEffect`), `androidx.media3:media3-session:1.11.1`, `com.microsoft.onnxruntime:onnxruntime-android:1.32.0`.
- `[SRC]` `app/src/main/AndroidManifest.xml:5-18,41-46`: Declares `WAKE_LOCK` and `FOREGROUND_SERVICE_MEDIA_PLAYBACK` on `TtsService` (`foregroundServiceType="mediaPlayback"`). No `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` permission is declared or needed because `PowerManager.isIgnoringBatteryOptimizations()` and `Settings.ACTION_APPLICATION_DETAILS_SETTINGS` require zero manifest permissions.
- `[SRC]` `app/src/main/java/com/personal/apptruyen/tts/vieneu/AudioTrackStreamPlayer.kt:93,197-210,222-229,504-632,844-894`: Hardware buffer is currently `2.0s` (`sampleRate * Short.SIZE_BYTES * 2` at `:93`); `CHANNEL_CAPACITY = 32` (`:886`); `writerDispatcher` defaults to `Dispatchers.IO` (`:225`); `preRollFramesForSpeed` (`:197-210`) ignores screen state; `runWriterLoop` (`:504-616`) never inspects `getUnderrunCount()`, has no re-buffer hysteresis, and applies zero anti-pop fades; `release()` (`:844-865`) is non-blocking via pinned atomic refcount (`activeTrackOps`/`releaseRequested`/`trackReleased`) calling `tryReleaseTrack()`.
- `[SRC]` `app/src/main/java/com/personal/apptruyen/tts/vieneu/SonicPcmTimeStretcher.kt:14-51`: Contains pure PCM16 DSP helper `floatToPcm16SoftLimit` alongside writer-local `SonicPcmTimeStretcher`; ideal home for pure raised-cosine micro-fade helpers `applyFadeInInPlace` / `applyFadeOutInPlace` / `buildDecayRampToZero`.
- `[SRC]` `app/src/main/java/com/personal/apptruyen/tts/vieneu/VieNeuOnnxSynthesizer.kt:147-150,206-296,316-559,578-590`: `@Singleton` with `@Inject constructor()`; `ensureLoaded` runs on `Dispatchers.IO` (`:215`) setting `"session.intra_op.allow_spinning" = "0"` on both `options` (`:242`) and `acousticOptions` (`:249`); `synthesizeStream` runs on `Dispatchers.Default` (`:330`) with no thread priority boost and no ADPF hint session; `onAudioChunk` is already emitted outside `sessionMutex` (`:512-519`); `unloadLocked()` (`:578-590`) closes all 4 ONNX sessions.
- `[SRC]` `app/src/main/java/com/personal/apptruyen/tts/vieneu/VieNeuTtsBackend.kt:25-34,164-228,305-309`: Uses fixed `MAX_BUFFERED_LEAD_SECONDS = 3.5f` (`:308`) inside the `onAudioChunk` pacing `while` loop (`:190-193`); logs `wall`, `speed`, `pitch`, `underruns` at `:218-226`.
- `[SRC]` `app/src/main/java/com/personal/apptruyen/di/TtsModule.kt:20-38`: `@Module @InstallIn(SingletonComponent::class)` binding `ISystemTtsInspector`, `ISeaG2pPhonemizer`, `IVieNeuSynthesizer`, and `IVieNeuModelManager` via `@Binds @Singleton`.
- `[SRC]` `app/src/main/java/com/personal/apptruyen/tts/TtsService.kt:177-178,228-231,449-467,825,839,986,1025-1052,1205-1281`: `play()` (`:825,:839`) and `seekAndPlay()` (`:986`) unconditionally invoke `startSilentPlayer()`, running `R.raw.silence` (`44.1 kHz`) concurrently with VieNeu's `48 kHz` `AudioTrack`; `activateBackend(VIENEU_TURBO)` (`:449-466`) instantiates `AudioTrackStreamPlayer()` and `VieNeuTtsBackend(...)` without wiring `isScreenOffProvider`; `PowerManager.isInteractive` is already checked at `:229-230,:1248-1249,:1264-1265`.
- `[SRC]` `app/src/main/java/com/personal/apptruyen/tts/TtsPocketModePolicy.kt:7-36`: Pure-Kotlin object hosting TTS service runtime policies (`isSessionActive`, `shouldEnablePocketMode`, `resolveDoublePressDownAction`), verified in `TtsPocketModePolicyTest.kt`.
- `[SRC]` `app/src/main/java/com/personal/apptruyen/ui/settings/TtsSettingsSection.kt:418-692`: Renders `VieNeuConfigBlock` inside `TtsSettingsSection` (already wired into `SettingsScreen.kt:463-479`).
- `[SRC]` `app/src/test/java/com/personal/apptruyen/tts/vieneu/AudioTrackStreamPlayerTest.kt:282-290` & `VieNeuTtsBackendTest.kt:138-141,202-205`:
  - `AudioTrackStreamPlayerTest` `TC-04(d)` (`:289`) asserts `firstUtt2Chunk.all { abs(it.toInt() - 14_598) <= 2 }` on constant `0.5f` input; adding the `192`-sample anti-pop fade-in changes samples `0 until 192` to a smooth ramp from `0` to `14_598` (requiring a Type C Test Contract update checking BOTH smooth fade-in on `0 until 192` AND exact `14_598 ± 2` on `192 until 24_000`).
  - `VieNeuTtsBackendTest` `TC-10` (`:138-141`) seeds `simulatedLeadSeconds = 6.0f, leadDecayStep = 2.0f` assuming `3.5f` pacing; raising screen-on `MAX_BUFFERED_LEAD_SECONDS` to `4.5f` requires a Type C update seeding `7.0f` (plus a new screen-off `7.0f` pacing test).

## Verified Versions

| Library / Platform API | Current | Proposed | Latest Verified | Source URL | Compatible |
| :--- | :--- | :--- | :--- | :--- | :---: |
| Android `PerformanceHintManager` & `Session` (ADPF) | `compileSdk = 36`, `minSdk = 26` (`app/build.gradle.kts:22-26`) | Unchanged (gated `Build.VERSION.SDK_INT >= Build.VERSION_CODES.S` for session, `>= Build.VERSION_CODES.UPSIDE_DOWN_CAKE` for `setThreads`) | Verified online 2026-12-13: `createHintSession(int[], long)`, `reportActualWorkDuration(long)`, `updateTargetWorkDuration(long)`, `close()` added in API 31 (`S`); `Session.setThreads(int[])` added in **API 34** (`UPSIDE_DOWN_CAKE`); `createHintSession` throws `IllegalArgumentException` on empty `tids` or `target <= 0` and returns `null` if unsupported or foreign TID | https://developer.android.com/reference/android/os/PerformanceHintManager | Yes (API 31–36 active; API 26–30 safe no-op) |
| Android `Process.setThreadPriority` / `myTid()` | `compileSdk = 36`, `minSdk = 26` | Unchanged (`THREAD_PRIORITY_URGENT_AUDIO = -19`, `THREAD_PRIORITY_AUDIO = -16`) | Verified online 2026-12-13: `THREAD_PRIORITY_URGENT_AUDIO` (`-19`) and `THREAD_PRIORITY_AUDIO` (`-16`) + `Process.myTid()` available since API 1 | https://developer.android.com/reference/android/os/Process | Yes (API 26–36, wrapped for JVM tests) |
| Android `AudioTrack.pause()` (without `flush()`) & `getUnderrunCount()` | `compileSdk = 36`, `minSdk = 26` | Unchanged | Verified online 2026-12-13: `pause()` without `flush()` preserves unplayed buffer and freezes `getPlaybackHeadPosition()` monotonically until `play()`; `getUnderrunCount()` (API 24+) is cumulative across track lifetime and does not increment while paused | https://developer.android.com/reference/android/media/AudioTrack | Yes (`minSdk 26 >= 24`) |
| `com.microsoft.onnxruntime:onnxruntime-android` | `1.32.0` (`app/build.gradle.kts:179`) | Unchanged (`1.32.0`) | Verified online 2026-12-13: `OrtSession.SessionOptions.addConfigEntry("session.intra_op.allow_spinning", "1")` + `addConfigEntry("session.intra_op.spin_duration_us", "500")` enables a CPU-calibrated 500 µs wall-clock spin window before putting idle intra-op threads to sleep; `"session.inter_op.allow_spinning" = "0"` disables inter-op spinning | https://onnxruntime.ai/docs/performance/tune-performance/threading.html | Yes (API 26–36, 16 KB aligned) |
| Android `PowerManager.isIgnoringBatteryOptimizations` & `Settings.ACTION_APPLICATION_DETAILS_SETTINGS` | `compileSdk = 36`, `minSdk = 26` | Unchanged | Verified online 2026-12-13: `PowerManager.isIgnoringBatteryOptimizations(packageName)` (API 23+) and `Settings.ACTION_APPLICATION_DETAILS_SETTINGS` require zero Manifest permissions | https://developer.android.com/reference/android/os/PowerManager | Yes (`minSdk 26 >= 23`, no extra permission) |
| `androidx.lifecycle:lifecycle-runtime-compose` (`LifecycleEventEffect`) | `2.10.0` (`app/build.gradle.kts:125`) | Unchanged (`2.10.0`) | Verified online 2026-12-13: `LifecycleEventEffect(Lifecycle.Event.ON_RESUME)` stable in `lifecycle-runtime-compose` since `2.7.0` | https://developer.android.com/topic/libraries/architecture/lifecycle | Yes (Compose BOM `2026.05.01`) |

## Caller-First Design Sketch

### 1. Screen-Off Audio, Threading, ADPF & Silent-Player Architecture
```text
TtsService (Main Thread)
  │  isScreenCurrentlyOff() = { getSystemService(PowerManager::class.java)?.let { !it.isInteractive } ?: false }
  ├─▶ syncSilentPlayerState() [via TtsPocketModePolicy.shouldRunSilentPlayer(mode, stateMachine.state)]
  │     ├─ SYSTEM + (Playing|Paused|BufferingAutoAdvance|PausedDuringAutoAdvance) -> startSilentPlayer()
  │     ├─ VIENEU_TURBO + BufferingAutoAdvance                                    -> startSilentPlayer()
  │     └─ VIENEU_TURBO + (Playing|Paused|PausedDuringAutoAdvance|Idle|Ended)     -> stopSilentPlayer() (ZERO 44.1kHz mixing!)
  │
  ├─▶ AudioTrackStreamPlayer(isScreenOffProvider = { isScreenCurrentlyOff() })
  │     ├─ Hardware AudioTrack: 3.0s (144,000 frames / 288 KB @ 48 kHz PCM_16BIT, native 1.0x)
  │     ├─ Channel capacity: 64
  │     ├─ Dedicated single-thread daemon "VieNeuAudioWriter" (Process.THREAD_PRIORITY_URGENT_AUDIO = -19)
  │     │    (activeWriterJobs = AtomicInteger(0); acquired + incremented under trackStateLock in startUtterance;
  │     │     closed ONLY when activeWriterJobs == 0 && releaseRequested.get() via job.invokeOnCompletion or release())
  │     └─ runWriterLoop(session) [non-nested leaf locks: trackStateLock, session.accountingLock]:
  │          ├─ Initial pre-roll (preRollQueue): 320/450 ms screen-on, 650/850 ms screen-off (<= buf/2)
  │          ├─ Anti-pop DSP: 4 ms (192-sample) raised-cosine fade-in on start/resume & fade-out on EOS tail
  │          │    (plus 4 ms cosine decay ramp to 0 if bypass mode ends on non-zero sample)
  │          └─ Underrun-Recovery Hysteresis:
  │               on currentUnderruns > lastObservedUnderrunCount (guarded against drops/close/gen mismatch):
  │                 1. pauseTrackForRebuffer(session.generation) -> active.pause() ONLY (NO flush() -> head stays monotonic!)
  │                 2. isRebuffering = true; needsFadeIn = true; totalRebufferEvents++
  │                 3. Queue incoming chunks into preRollQueue until recoveryPreRollFramesForSpeed
  │                    (500/650 ms screen-on; 900/1,100 ms screen-off, <= buf/2)
  │                 4. On threshold OR EndOfStream: fade-in first() (+ fade-out last() if EOS) -> play() -> burst write
  │                    -> refresh lastObservedUnderrunCount -> resume normal streaming (or complete EOS cleanly)
  │
  └─▶ VieNeuTtsBackend(isScreenOffProvider = { isScreenCurrentlyOff() })
        ├─ Dynamic lead cap: 4.5f screen-on / 7.0f screen-off (evaluated live per pacing iteration)
        ├─ Logs Timber.d: wallMs, speed, pitch, screenOff, adpf, underruns=+Δ (total), rebuffers=+Δ
        └─▶ VieNeuOnnxSynthesizer(performanceHint: ISynthesisPerformanceHint)
              ├─ Dedicated single-thread daemon "VieNeuSynthWorker" (Process.THREAD_PRIORITY_AUDIO = -16)
              │    (activeSynthTasks = AtomicInteger(0) + leaf dispatcherLock; withSynthDispatcher increments/lazily creates,
              │     decrements in finally & closes when !loaded && activeSynthTasks == 0; unloadLocked closes ONLY if activeSynthTasks == 0)
              ├─ ORT SessionOptions (both options & acousticOptions):
              │    session.intra_op.allow_spinning="1", session.intra_op.spin_duration_us="500", session.inter_op.allow_spinning="0"
              ├─ OrtWorkerTidDiscovery: /proc/self/task snapshot diff around createSession() on VieNeuSynthWorker
              │    (plus one-time lazy fallback around first runPrefill if empty), denylist non-ORT threads,
              │    cleared on unloadLocked(), liveness-filtered before opening ADPF session
              └─ Per-stream ISynthesisHintSession (opened before frame loop, closed in finally):
                   ├─ tids = [synthTid, ...liveOrtTids] (capped <= 12; auto-fallback to [synthTid] on null/exception)
                   ├─ targetWorkDurationNanos = computeAdpfTargetWorkNanos(speed) = (80 ms / speed) * 0.75
                   └─ Per frame inside sessionMutex ONLY (STRICTLY excluding onAudioChunk delay() & AudioTrack writes):
                        reportActualWorkDuration(ac + dec + moss cpuNanos)
```

### 2. Core Contracts & Key Concurrency Invariants

- **`SonicPcmTimeStretcher.kt` (Anti-Pop Micro-Fade DSP)**:
  - `internal const val ANTI_POP_FADE_MS = 4`
  - `internal fun antiPopFadeSamples(sampleRate: Int = VieNeuArtifactCatalog.SAMPLE_RATE): Int = ((sampleRate * ANTI_POP_FADE_MS) / 1_000).coerceAtLeast(1)` (`192` @ 48 kHz).
  - `internal fun applyFadeInInPlace(samples: ShortArray, length: Int = samples.size, fadeSamples: Int)`:
    - Clamps `n = minOf(length, samples.size)`; returns if `n <= 0 || fadeSamples <= 0`.
    - For `i in 0 until minOf(n, fadeSamples)`: `gain = 0.5 * (1.0 - cos(PI * i / count))` -> `samples[0] == 0`, `C^1`-smooth monotonic rise to `~1.0` at `count - 1`; indices `>= count` untouched.
  - `internal fun applyFadeOutInPlace(samples: ShortArray, length: Int = samples.size, fadeSamples: Int)`:
    - Clamps `n = minOf(length, samples.size)`; returns if `n <= 0 || fadeSamples <= 0`.
    - `count = minOf(n, fadeSamples)`; `start = n - count`; for `i in 0 until count`: `gain = 0.5 * (1.0 + cos(PI * (i + 1) / count))` -> `samples[n - 1] == 0`, `C^1`-smooth monotonic fall; indices `< start` untouched.
  - `internal fun buildDecayRampToZero(startSample: Short, fadeSamples: Int): ShortArray`:
    - Generates a `fadeSamples`-length raised-cosine ramp from `startSample` down to `0` (`out[fadeSamples - 1] == 0`) used only when bypass mode finishes at EOS on a non-zero `lastWrittenSample`.

- **`AudioTrackStreamPlayer.kt` (Race-Free Urgent Audio Worker, Deeper Buffers & Underrun Recovery)**:
  - `IAudioStreamPlayer`: adds default method `fun getRebufferCount(): Int = 0` (zero breakage to fakes).
  - `AndroidAudioTrackAdapter`: `bufferBytes = maxOf(minBufBytes * 4, sampleRate * Short.SIZE_BYTES * 3)` (`3.0s` = `144,000` frames = `288 KB` @ 48 kHz).
  - Constructors:
    - `internal constructor(track, sampleRate = 48_000, writerDispatcher: CoroutineDispatcher? = null, clockMs, pollDelayMs, isScreenOffProvider: () -> Boolean = { false })`
    - `constructor(isScreenOffProvider: () -> Boolean = { false }) : this(track = AndroidAudioTrackAdapter(), isScreenOffProvider = isScreenOffProvider)` (keeps zero-arg `AudioTrackStreamPlayer()` call compatibility!).
  - **Race-Free Dedicated Writer Executor Lifecycle**:
    - Tracks `private val activeWriterJobs = AtomicInteger(0)` and `private val ownedWriterDispatcherRef = AtomicReference<ExecutorCoroutineDispatcher?>(null)`.
    - Helper `closeOwnedWriterDispatcher()`: under leaf `synchronized(trackStateLock)`, checks `if (releaseRequested.get() && activeWriterJobs.get() == 0) ownedWriterDispatcherRef.getAndSet(null) else null`, then calls `?.close()` strictly **outside** `trackStateLock`.
    - In `startUtterance`: inside `synchronized(trackStateLock)` strictly after confirming `!releaseRequested.get()`, resolves `launchDispatcher = writerDispatcher ?: (ownedWriterDispatcherRef.get() ?: createDedicatedAudioDispatcher("VieNeuAudioWriter", Process.THREAD_PRIORITY_URGENT_AUDIO).also { ownedWriterDispatcherRef.set(it) })` and increments `activeWriterJobs.incrementAndGet()`.
    - Outside `trackStateLock` and `exitTrackUse()`: wraps `scope.launch(launchDispatcher) { runWriterLoop(session) }` in `try/catch` (on throw: `session.close()`, decrements `activeWriterJobs`, and calls `closeOwnedWriterDispatcher()` if `== 0 && releaseRequested.get()`, then rethrows), attaches `job.invokeOnCompletion { if (activeWriterJobs.decrementAndGet() == 0 && releaseRequested.get()) closeOwnedWriterDispatcher() }`, and calls `session.attachWriterJob(job)`.
    - In `release()`: does **NOT** close `ownedWriterDispatcherRef` inside `tryReleaseTrack()`. Instead, strictly AFTER `prevSession?.close()`, calls `if (activeWriterJobs.get() == 0) closeOwnedWriterDispatcher()`. If a `writerJob` is still active or unwinding `finally`, `activeWriterJobs > 0` keeps the executor open until `invokeOnCompletion` decrements to `0` and closes it cleanly — guaranteeing zero `RejectedExecutionException`, zero `DefaultExecutor` fallback, and zero `"VieNeuAudioWriter"` thread leaks.
  - **Screen-Off Pre-Roll & Recovery Thresholds**:
    - `preRollFramesForSpeed(speed, sampleRate, bufferSizeInFrames, isScreenOff = false)`: `320/450 ms` screen-on; `650/850 ms` screen-off; clamped `<= (bufferSizeInFrames / 2).coerceAtLeast(1)`.
    - `recoveryPreRollFramesForSpeed(speed, sampleRate, bufferSizeInFrames, isScreenOff = false)`: `500/650 ms` screen-on; `900/1,100 ms` screen-off; clamped `<= (bufferSizeInFrames / 2).coerceAtLeast(1)`.
  - **Strictly Non-Nested Leaf Locks & Underrun Recovery Invariants**:
    - `pauseTrackForRebuffer(expectedGen: Long): Boolean`: pins `enterTrackUse()`, under leaf `trackStateLock` verifies `expectedGen == playbackGeneration.get() && !releaseRequested.get()`, calls `active.pause()` (**NEVER `active.flush()`**), exits in `finally { exitTrackUse() }`.
    - Inside `runWriterLoop(session)`:
      - `lastObservedUnderrunCount` initialized via `readUnderrunCountSafe()` on loop entry and refreshed via `maxOf(lastObservedUnderrunCount, readUnderrunCountSafe())` after every `flushPreRollAndResume(...)` burst.
      - On `AudioCommand.Pcm` when `trackStarted && !isRebuffering`: reads `currentUnderruns = readUnderrunCountSafe()`. If `currentUnderruns < lastObservedUnderrunCount`, resets `lastObservedUnderrunCount = currentUnderruns` (drop guard). If `currentUnderruns > lastObservedUnderrunCount` and session is active (`!session.isClosed && session.generation == playbackGeneration.get() && !releaseRequested.get()`), updates `lastObservedUnderrunCount = currentUnderruns`, calls `pauseTrackForRebuffer(session.generation)`, and on `true` sets `isRebuffering = true`, `needsFadeIn = true`, increments `totalRebufferEvents`.
      - While `!trackStarted || isRebuffering`, appends owned chunks to `preRollQueue`; once `preRollFrames >= activeThreshold`, calls `flushPreRollAndResume(isEos = false)` which applies `applyFadeInInPlace` to `preRollQueue.first()` when `needsFadeIn`, calls `startTrackIfNeeded(session.generation)` (`active.play()`) strictly before bursting `preRollQueue`, clears `isRebuffering = false`, updates `lastWrittenSample`, and refreshes `lastObservedUnderrunCount`.
      - On `AudioCommand.EndOfStream`: drains `stretcher.drainEndOfStream()`; if `preRollQueue.isEmpty() && session.snapshotSpeechWritten() <= 0L`, calls `session.completeEos(0L)` (empty utterance never calls `play()`); else if `!trackStarted || isRebuffering`, calls `flushPreRollAndResume(isEos = true)` (which ALWAYS resumes `active.play()` even if `preRollQueue` was empty while `isRebuffering`, applies fade-in if `needsFadeIn` and fade-out to `preRollQueue.last()` when non-empty); else if `drained > 0`, applies `applyFadeOutInPlace` to drained tail before writing; else if `lastWrittenSample != 0`, writes `buildDecayRampToZero(lastWrittenSample, fadeSamples)` (non-speech ramp, subtracting written frames from `remainingPad` in `writeTrailingZeroPadIfShort` without inflating `targetSpeechFrames`); finishes with `writeTrailingZeroPadIfShort` and `session.completeEos(targetSpeechFrames)`.

- **`VieNeuPerformanceHint.kt` (`[NEW]`)**:
  - `ISynthesisPerformanceHint`, `ISynthesisHintSession : AutoCloseable`, `NoOpSynthesisPerformanceHint`.
  - `computeAdpfTargetWorkNanos(playbackSpeed, samplesPerFrame = 3840, sampleRate = 48_000, headroomFactor = 0.75): Long` (clamped `[10 ms, 200 ms]`).
  - `createDedicatedAudioDispatcher(threadName: String, androidPriority: Int): ExecutorCoroutineDispatcher` (single-thread daemon executor setting `Process.setThreadPriority(androidPriority)` safely on JVM/Android).
  - `OrtWorkerTidDiscovery`:
    - `readTaskMap(procTaskDir: File = File("/proc/self/task")): Map<Int, String>` (per-entry `try/catch`, never throws).
    - `filterCandidateOrtTids(before, after, excludeTids, creatorComm, maxTids = MAX_DISCOVERED_ORT_TIDS): IntArray`: diffs `after.keys - before.keys - excludeTids`; always keeps inherited `creatorComm` children (except `synthTid` itself via `excludeTids`), rejects known non-ORT prefixes (`Binder:`, `RenderThread`, `hwuiTask`, `JDWP`, `HeapTaskDaemon`, `ReferenceQueue`, `Finalizer`, `Signal Catcher`, `Profile Saver`, `Jit thread`, `GC`, `AudioTrack`, `ExoPlayer`, `Media`, `OkHttp`, `Okio`, `DefaultDispatch`, `kotlinx.corouti`, `VieNeuAudioWrit`, `LeakCanary`, `Arch`, `pool-`, `Timer-`, `AsyncTask`, `Connectivity`, `DNS`, `Chrome`, `WebView`, `CrRenderer`), returns sorted `IntArray` capped at `11`.
    - `buildHintTids(synthTid: Int, ortTids: IntArray, isTidAlive: (Int) -> Boolean): IntArray`: deduplicates, verifies `synthTid > 0`, places `synthTid` at index `0`, appends alive `ortTids`, caps total at `12`.
  - `AndroidSynthesisPerformanceHint @Inject constructor(@ApplicationContext context: Context)`:
    - API `< 31` or null `PerformanceHintManager`: returns `null`.
    - Multi-TID `createHintSession(tids, safeTarget)` wrapped in `try/catch (IllegalArgumentException | SecurityException | Throwable)`; on `null` with `tids.size > 1`, retries once with `intArrayOf(tids[0])` (`synthTid`).
    - `AndroidHintSession`: guards `closed: AtomicBoolean`, clamps target `>= 1 ms`, deduplicates `updateTargetWorkDuration` within `1 ms` epsilon, gates `setThreads` strictly by `Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE` (API 34+), closes idempotently in `close()`.

- **`VieNeuOnnxSynthesizer.kt` & `TtsModule.kt`**:
  - `IVieNeuSynthesizer`: adds default `fun isPerformanceHintActive(): Boolean = false`.
  - `VieNeuOnnxSynthesizer`: `@Inject constructor(performanceHint: ISynthesisPerformanceHint)` + `internal constructor(performanceHint = NoOpSynthesisPerformanceHint, synthDispatcher: CoroutineDispatcher? = null, currentTidProvider, taskMapProvider, isTidAlive)` for JVM tests; binds `AndroidSynthesisPerformanceHint` in `TtsModule.kt`.
  - **Bounded ORT Intra-Op Spin Configuration**:
    - Pure testable policy helpers: `internal fun resolveIntraOpSpinControl(): String = "1"`, `internal fun resolveIntraOpSpinDurationUs(): String = "500"`, `internal fun resolveInterOpSpinControl(): String = "0"`.
    - Applied to BOTH `options` (`sessPre`, `sessDec`, `sessCodecStep`) and `acousticOptions` (`sessAc`):
      - `addConfigEntry("session.intra_op.allow_spinning", resolveIntraOpSpinControl())`
      - `addConfigEntry("session.intra_op.spin_duration_us", resolveIntraOpSpinDurationUs())`
      - `addConfigEntry("session.inter_op.allow_spinning", resolveInterOpSpinControl())`
  - **Race-Free Dedicated Synth Executor Lifecycle (`withSynthDispatcher`)**:
    - Tracks `private val activeSynthTasks = AtomicInteger(0)`, leaf `private val dispatcherLock = Any()`, and `private val ownedSynthDispatcherRef = AtomicReference<ExecutorCoroutineDispatcher?>(null)`.
    - `private suspend fun <T> withSynthDispatcher(block: suspend () -> T): T`:
      - If injected `synthDispatcher != null`, executes `withContext(synthDispatcher) { block() }` directly.
      - Otherwise under `synchronized(dispatcherLock)`: increments `activeSynthTasks.incrementAndGet()` and lazily creates `"VieNeuSynthWorker"` (`Process.THREAD_PRIORITY_AUDIO = -16`) in `ownedSynthDispatcherRef`; runs `withContext(dispatcher) { block() }`; in `finally`, under `synchronized(dispatcherLock)` decrements `activeSynthTasks` and extracts `ownedSynthDispatcherRef.getAndSet(null)` ONLY if `remaining == 0 && !loaded`, closing it strictly outside `dispatcherLock`.
    - Inside `unloadLocked()`: sets `loaded = false`, closes all 4 ONNX sessions, clears `discoveredOrtTids = IntArray(0)` and `lastStreamAdpfActive = false`, then under `synchronized(dispatcherLock)` extracts `ownedSynthDispatcherRef.getAndSet(null)` ONLY if `activeSynthTasks.get() == 0` and closes it outside `dispatcherLock` (if a `synthesizeStream` coroutine is currently suspended outside `sessionMutex` on `onAudioChunk` pacing, `activeSynthTasks > 0` keeps the executor open until its `withSynthDispatcher` `finally` block closes it cleanly — zero `RejectedExecutionException`!).
  - Diffs `/proc/self/task` around `ortEnv.createSession(...)` inside `withSynthDispatcher` in `ensureLoaded()` (excluding `synthTid`, passing `creatorComm`), with one-time lazy discovery around `runPrefill` if `discoveredOrtTids.isEmpty()` (updating session threads via `updateThreads` on API 34+ or reopening once on API 31–33).
  - Opens `hintSession = performanceHint.openSession(hintTids, targetNanos)` inside `synthesizeStream` before frame loop, sets `lastStreamAdpfActive = hintSession?.isActive == true`, measures `frameCpuDurationNanos` **strictly inside `sessionMutex.withLock`** (`ac + dec + moss`, excluding `onAudioChunk` pacing `delay()`), reports `hintSession?.reportActualWorkDuration(frameCpuDurationNanos)`, and closes `hintSession` in `finally`.

- **`VieNeuTtsBackend.kt`**:
  - Adds optional constructor parameters `screenOffMaxBufferedLeadSeconds: Float = SCREEN_OFF_MAX_BUFFERED_LEAD_SECONDS` (`7.0f`) and `isScreenOffProvider: () -> Boolean = { false }`, raising `MAX_BUFFERED_LEAD_SECONDS` to `4.5f`.
  - Pure helper `internal fun resolveMaxBufferedLeadSeconds(isScreenOff: Boolean, screenOnMax: Float, screenOffMax: Float): Float` evaluated dynamically inside the `onAudioChunk` pacing loop.
  - Telemetry `Timber.d` logs `wallMs`, `speed`, `pitch`, `screenOff`, `adpf`, `underruns=+Δ (total)`, and `rebuffers=+Δ`.

- **`TtsPocketModePolicy.kt` & `TtsService.kt`**:
  - Adds `TtsPocketModePolicy.shouldRunSilentPlayer(activeEngineMode: TtsEngineMode, state: TtsPlaybackStateMachine.State): Boolean`.
  - In `TtsService.kt`: unifies `isScreenCurrentlyOff()`, wires `{ isScreenCurrentlyOff() }` to `AudioTrackStreamPlayer` and `VieNeuTtsBackend`, replaces unconditional `startSilentPlayer()` calls with `syncSilentPlayerState()` invoked from `syncPlayerState()`, `play()`, `seekAndPlay()`, and `activateBackend()`.

- **`VieNeuBatteryOptimizationCard.kt` (`[NEW]`) & `TtsSettingsSection.kt`**:
  - Self-contained composable rendered at the bottom of `VieNeuConfigBlock` in `TtsSettingsSection.kt`.
  - Reads `isIgnoringBatteryOptimizations(context)` initially and refreshes on `LifecycleEventEffect(Lifecycle.Event.ON_RESUME)`.
  - 100% Vietnamese labels/descriptions + Material 3 color/typography tokens + `>= 48.dp` button opening `Settings.ACTION_APPLICATION_DETAILS_SETTINGS` (`Uri.fromParts("package", context.packageName, null)`) with `ActivityNotFoundException` fallback to `Settings.ACTION_SETTINGS`.

## Technical Plan

### Declared File Changes

- `[NEW]` `app/src/main/java/com/personal/apptruyen/tts/vieneu/VieNeuPerformanceHint.kt`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/tts/vieneu/SonicPcmTimeStretcher.kt`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/tts/vieneu/AudioTrackStreamPlayer.kt`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/tts/vieneu/VieNeuOnnxSynthesizer.kt`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/tts/vieneu/VieNeuTtsBackend.kt`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/di/TtsModule.kt`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/tts/TtsPocketModePolicy.kt`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/tts/TtsService.kt`
- `[NEW]` `app/src/main/java/com/personal/apptruyen/ui/settings/VieNeuBatteryOptimizationCard.kt`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/ui/settings/TtsSettingsSection.kt`
- `[NEW]` `app/src/test/java/com/personal/apptruyen/tts/vieneu/VieNeuPerformanceHintTest.kt`
- `[MODIFY]` `app/src/test/java/com/personal/apptruyen/tts/vieneu/AudioTrackStreamPlayerTest.kt`
- `[MODIFY]` `app/src/test/java/com/personal/apptruyen/tts/vieneu/VieNeuOnnxSynthesizerFlushTest.kt`
- `[MODIFY]` `app/src/test/java/com/personal/apptruyen/tts/vieneu/VieNeuTtsBackendTest.kt`
- `[MODIFY]` `app/src/test/java/com/personal/apptruyen/tts/TtsPocketModePolicyTest.kt`
- `[MODIFY]` `docs/architecture.md`
- `[MODIFY]` `docs/progress.md`
- `[MODIFY]` `docs/lessons-learned.md`
- `[MODIFY]` `docs/changelog.md`
- `[MODIFY]` `docs/plans/README.md`

### Steps

- [ ] **Step 1 — ADPF Hint Abstraction, Dedicated Priority Dispatcher & ORT TID Discovery (`VieNeuPerformanceHint.kt`, `TtsModule.kt`)**:
  - Implement `ISynthesisPerformanceHint`, `ISynthesisHintSession`, `NoOpSynthesisPerformanceHint`, `computeAdpfTargetWorkNanos`, `createDedicatedAudioDispatcher`, `OrtWorkerTidDiscovery`, and `AndroidSynthesisPerformanceHint` (API 31+ `PerformanceHintManager`, API 34+ `setThreads`, multi-TID fallback to `[synthTid]`, idempotent `close()`).
  - Bind `AndroidSynthesisPerformanceHint` to `ISynthesisPerformanceHint` as `@Singleton` in `TtsModule.kt`.
  - Run Tier 1 check `.\gradlew.bat compileDebugKotlin`.
- [ ] **Step 2 — Anti-Pop Micro-Fade DSP, Race-Free Urgent Audio Writer, 3.0s Buffer & Underrun-Recovery Hysteresis (`SonicPcmTimeStretcher.kt`, `AudioTrackStreamPlayer.kt`)**:
  - Add `antiPopFadeSamples`, `applyFadeInInPlace`, `applyFadeOutInPlace`, and `buildDecayRampToZero` in `SonicPcmTimeStretcher.kt`.
  - Upgrade `AndroidAudioTrackAdapter` to `3.0s` (`144,000` frames / `288 KB`), `CHANNEL_CAPACITY = 64`, add default `getRebufferCount()` to `IAudioStreamPlayer`, wire race-free `"VieNeuAudioWriter"` (`THREAD_PRIORITY_URGENT_AUDIO`, refcounted by `activeWriterJobs = AtomicInteger(0)` under `trackStateLock` with `job.invokeOnCompletion` + post-`prevSession.close()` check in `release()`, NOT inside `tryReleaseTrack()`), add screen-off `preRollFramesForSpeed` + `recoveryPreRollFramesForSpeed`, and implement underrun-recovery re-buffer hysteresis (`pauseTrackForRebuffer` without `flush()`, anti-pop fade-in/out, short-tail EOS resume guarantee, drop guard).
  - Run Tier 1 check `.\gradlew.bat compileDebugKotlin`.
- [ ] **Step 3 — Race-Free Synth Worker, ADPF Frame Reporting, Bounded ORT Spin Control & Dynamic Screen-Off Lead (`VieNeuOnnxSynthesizer.kt`, `VieNeuTtsBackend.kt`)**:
  - Wire `ISynthesisPerformanceHint` and race-free `"VieNeuSynthWorker"` (`THREAD_PRIORITY_AUDIO`, guarded by `activeSynthTasks = AtomicInteger(0)` + leaf `dispatcherLock` in `withSynthDispatcher` and conditional close in `unloadLocked()`) into `VieNeuOnnxSynthesizer.kt`.
  - Configure `"session.intra_op.allow_spinning" = "1"`, `"session.intra_op.spin_duration_us" = "500"`, and `"session.inter_op.allow_spinning" = "0"` on both `options` and `acousticOptions` via testable helpers.
  - Capture ORT worker TIDs safely via `OrtWorkerTidDiscovery`, report strictly CPU frame inference durations (excluding `onAudioChunk` `delay()`), expose `isPerformanceHintActive()`, and close `hintSession` in `finally`.
  - Update `VieNeuTtsBackend.kt` with dynamic screen-on (`4.5f`) / screen-off (`7.0f`) lead buffering via `isScreenOffProvider` and enhanced `Timber.d` telemetry (`screenOff`, `adpf`, `underruns`, `rebuffers`).
  - Run Tier 1 check `.\gradlew.bat compileDebugKotlin`.
- [ ] **Step 4 — Conditional `silentPlayer` Policy, `TtsService` Wiring & Vietnamese Battery-Optimization UI (`TtsPocketModePolicy.kt`, `TtsService.kt`, `VieNeuBatteryOptimizationCard.kt`, `TtsSettingsSection.kt`)**:
  - Add `TtsPocketModePolicy.shouldRunSilentPlayer(activeEngineMode, state)` and wire `syncSilentPlayerState()` + unified `isScreenCurrentlyOff()` into `TtsService.kt`.
  - Implement `VieNeuBatteryOptimizationCard.kt` (`PowerManager.isIgnoringBatteryOptimizations` + `LifecycleEventEffect(ON_RESUME)` + `ACTION_APPLICATION_DETAILS_SETTINGS` 1-tap button, 100% Vietnamese, Material 3 tokens) and integrate into `VieNeuConfigBlock` in `TtsSettingsSection.kt`.
  - Run Tier 1 check `.\gradlew.bat compileDebugKotlin`.
- [ ] **Step 5 — Unit Tests, Documentation Sync & Full Tier 2 Verification**:
  - Create `VieNeuPerformanceHintTest.kt` and update `AudioTrackStreamPlayerTest.kt` (including Type C `TC-04(d)` fade-in update), `VieNeuOnnxSynthesizerFlushTest.kt`, `VieNeuTtsBackendTest.kt` (including Type C `TC-10` `4.5f` update + screen-off `7.0f` test), and `TtsPocketModePolicyTest.kt` covering all `TC-01`–`TC-12`.
  - Sync `docs/architecture.md`, `docs/progress.md`, `docs/lessons-learned.md` (`/post-fix` entry), `docs/changelog.md`, and `docs/plans/README.md`.
  - Run full Tier 2 verification (`ktlintCheck`, `:app:lint`, `testDebugUnitTest`, `assembleDebug`, and governance tests).

## Risks → Technical Controls

| Risk | Severity | Technical Control |
| :--- | :---: | :--- |
| Underrun recovery calling `flush()` resets `AudioTrack.playbackHeadPosition` to `0`, corrupting `monotonicPlayedFrames` and stalling `finishUtteranceAndAwaitDrain` | High | `pauseTrackForRebuffer()` calls `active.pause()` **strictly without `flush()`** inside leaf `trackStateLock`; `AudioTrack` retains unplayed frames and freezes head position monotonically until `play()` resumes (`TC-03`). |
| Underrun recovery triggered right before a short EOS tail leaves `AudioTrack` paused forever, hanging `finishUtteranceAndAwaitDrain` | High | `AudioCommand.EndOfStream` checks `if (!trackStarted \|\| isRebuffering)` and invokes `flushPreRollAndResume(isEos = true)`, unconditionally calling `startTrackIfNeeded` (`play()`) even if `preRollQueue` is empty while `isRebuffering` (`TC-04`). |
| ADPF session fed pacing `delay(80L)` or blocking `AudioTrack.writeBlocking()` thread causes PowerHAL to misread sleep as slow CPU (thermal runaway) or ignore ORT worker threads | High | `frameCpuDurationNanos` is measured strictly inside `sessionMutex.withLock` around `ac + dec + moss` before `onAudioChunk` pacing; `VieNeuAudioWriter` is strictly excluded from ADPF TIDs and given its own `THREAD_PRIORITY_URGENT_AUDIO` (`-19`) thread; ORT intra-op worker TIDs are captured via `OrtWorkerTidDiscovery` (`TC-07`, `TC-09`). |
| `PerformanceHintManager.createHintSession()` throws `IllegalArgumentException` / `SecurityException` or returns `null` when an ORT worker TID exits or OEM restricts TID count; or `setThreads` triggers `NewApi` crash on API 31–33 | High | All TIDs are deduplicated, liveness-verified (`/proc/self/task/<tid>`), capped `<= 12`, and `target > 0`; `createHintSession` is wrapped in `try/catch` with automatic single-TID fallback `[synthTid]`; `Session.setThreads` is strictly gated by `Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE` (API 34+); `hintSession` closes idempotently in `finally` (`TC-08`). |
| Premature executor shutdown causes `RejectedExecutionException` / `DefaultExecutor` fallback when `release()` races with active/unwinding `writerJob`, or when `unload()` races with `synthesizeStream()` suspended on `onAudioChunk` pacing; or executor leaks idle threads | High | `AudioTrackStreamPlayer` tracks `activeWriterJobs = AtomicInteger(0)` incremented under `trackStateLock` (with rollback on launch failure) and closes `"VieNeuAudioWriter"` strictly when `activeWriterJobs == 0 && releaseRequested.get()` via `job.invokeOnCompletion` or post-`prevSession.close()` in `release()` (never inside `tryReleaseTrack()`). `VieNeuOnnxSynthesizer` tracks `activeSynthTasks = AtomicInteger(0)` + leaf `dispatcherLock` in `withSynthDispatcher` and closes `"VieNeuSynthWorker"` strictly when `!loaded && activeSynthTasks == 0` in `unloadLocked()` or `withSynthDispatcher` `finally` (`TC-06`, `TC-09`). |
| Enabling `session.intra_op.allow_spinning = "1"` increases battery/thermals during pacing or idle playback | Medium | Pair `"session.intra_op.allow_spinning" = "1"` with **`"session.intra_op.spin_duration_us" = "500"`** (500 µs CPU-calibrated spin budget, sleeping promptly during pacing/idle) and `"session.inter_op.allow_spinning" = "0"` on both `options` and `acousticOptions`; `sessAc` stays capped at `<= 2` threads; `VieNeuTtsBackend` paces above `4.5s`/`7.0s` lead and auto-unloads ONNX + `VieNeuSynthWorker` after 3 minutes idle (`TC-09`, `TC-10`). |
| Stopping `silentPlayer` for VieNeu breaks Bluetooth headphone continuity during chapter auto-advance gaps or System TTS playback | Medium | `TtsPocketModePolicy.shouldRunSilentPlayer` keeps `silentPlayer` active for all `SYSTEM` active states AND for `VIENEU_TURBO` during `BufferingAutoAdvance`, stopping it only when VieNeu owns an active `AudioTrack` or is paused/idle (`TC-11`). |
| Calling `Settings.ACTION_APPLICATION_DETAILS_SETTINGS` fails on stripped OEM builds or triggers Play policy violation | Medium | Never requests `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`; uses standard `ACTION_APPLICATION_DETAILS_SETTINGS` with `try/catch (ActivityNotFoundException)` fallback to `Settings.ACTION_SETTINGS`, and refreshes `PowerManager.isIgnoringBatteryOptimizations` cleanly on `Lifecycle.Event.ON_RESUME` (`TC-12`). |

## Verification Plan

- **Unit Test Classes**:
  - `app/src/test/java/com/personal/apptruyen/tts/vieneu/VieNeuPerformanceHintTest.kt` (`TC-07`, `TC-08`, `TC-09`, `TC-12`)
  - `app/src/test/java/com/personal/apptruyen/tts/vieneu/AudioTrackStreamPlayerTest.kt` (`TC-01`–`TC-06` + existing `TC-01`–`TC-06d` regression coverage)
  - `app/src/test/java/com/personal/apptruyen/tts/vieneu/VieNeuOnnxSynthesizerFlushTest.kt` (`TC-09` spin-control + `spin_duration_us = "500"` + existing flush/KV tests)
  - `app/src/test/java/com/personal/apptruyen/tts/vieneu/VieNeuTtsBackendTest.kt` (`TC-10` screen-on `4.5f` + screen-off `7.0f` + telemetry wiring)
  - `app/src/test/java/com/personal/apptruyen/tts/TtsPocketModePolicyTest.kt` (`TC-11` all 12 `TtsEngineMode × State` combinations)
- **Tier 1 Command (after each edit cluster)**:
  - `.\gradlew.bat compileDebugKotlin`
- **Tier 2 Mandatory Verification Commands (Windows PowerShell 5.1)**:
  - `.\gradlew.bat ktlintCheck; .\gradlew.bat :app:lint; .\gradlew.bat testDebugUnitTest; .\gradlew.bat assembleDebug`
  - `node --test .agents/scripts/*.test.js; node scripts/verify-docs.mjs`
- **Wiring & Negative Probes**:
  - **Wiring Probe**: Confirm `TtsService.activateBackend(VIENEU_TURBO)` passes `isScreenOffProvider` to both `AudioTrackStreamPlayer` and `VieNeuTtsBackend`, `TtsService.syncPlayerState()` calls `syncSilentPlayerState()` via `TtsPocketModePolicy.shouldRunSilentPlayer`, `TtsModule.kt` binds `ISynthesisPerformanceHint`, and `TtsSettingsSection.kt` renders `VieNeuBatteryOptimizationCard`.
  - **Negative Probe**: Confirm `:app:lint` (`abortOnError = true`) reports zero `NewApi` errors for `PerformanceHintManager` (API 31+) and `Session.setThreads` (API 34+), confirm `AndroidManifest.xml` does NOT declare `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`, confirm `AudioTrackStreamPlayer.pauseTrackForRebuffer` NEVER invokes `flush()`, and confirm `AudioTrackStreamPlayer.tryReleaseTrack()` does NOT close `ownedWriterDispatcherRef`.
  - **On-Device Smoke Verification (User QA on Samsung Galaxy Z Fold 8 Ultra)**: Play VieNeu-TTS v3 Turbo at `1.4x`, lock screen for `>= 3` minutes, inspect `adb logcat -s VieNeu*` for `screenOff=true adpf=true underruns=+0 rebuffers=+0` (or clean single pop-free recovery if thermal throttled) with zero crackling/garbling.

## Test Contract

| # | Behavior | Input | Expected Outcome / Vietnamese Error |
| :--- | :--- | :--- | :--- |
| TC-01 | Anti-pop raised-cosine fade-in & fade-out DSP | Constant `+14,598` PCM16 arrays (`48,000` samples, plus edge lengths `0`, `1`, `50`) with `fadeSamples = 192` | `applyFadeInInPlace`: `samples[0] == 0`, monotonic increase over `0 until 192`, indices `192..end` unchanged; `applyFadeOutInPlace`: `samples[n - 1] == 0`, monotonic decrease over `(n - 192) until n`, earlier indices unchanged; `buildDecayRampToZero` ends at `0`; short/empty inputs never throw |
| TC-02 | Utterance start fade-in, EOS fade-out & bypass non-zero tail ramp (includes Type C update for existing `TC-04(d)`) | Utterance 1 aborted during pre-roll, followed by Utterance 2 (`24,000` samples of `0.5f` @ `1.0x`), plus short `1.4x` utterance | Utterance 2 first written slice has `slice[0] == 0`, monotonic fade-in across `0 until 192`, and `14,598 ± 2` across `192 until 24,000` (zero Utterance-1 ghost frames); `1.4x` short utterance ends at `0` before pure-zero padding; bypass non-zero tail writes bounded `<= 192`-sample decay ramp without inflating `targetSpeechFrames` |
| TC-03 | Underrun-recovery re-buffer hysteresis without `flush()` | Active `1.4x` stream where `FakeAudioTrackAdapter.underrunCount` increments `0 -> 1` mid-utterance | Player calls `pause()` **with `flushCount == 0`** (preserving `headPosition` monotonicity), queues subsequent chunks in `preRollQueue` until `recoveryPreRollFramesForSpeed` is met, applies `4 ms` fade-in to resumed chunk, calls `play()` strictly before bursting recovery chunks, increments `getRebufferCount() == 1`, and completes drain cleanly |
| TC-04 | Underrun-recovery short-tail EOS resume & spurious drop guard | (a) Underrun triggers `isRebuffering`, followed by short chunk `< recoveryThreshold` + `EndOfStream`; (b) underrun triggers `isRebuffering`, followed immediately by `EndOfStream` with 0 new samples; (c) `underrunCount` drops `3 -> 1` | (a) & (b) Both invoke `play()`, flush faded tail if present, and complete `finishUtteranceAndAwaitDrain` promptly without hanging; (c) count regression updates baseline without triggering spurious pause/rebuffer |
| TC-05 | Screen-off pre-roll & recovery threshold policy | `preRollFramesForSpeed` and `recoveryPreRollFramesForSpeed` across speeds `1.0x`, `1.15x`, `1.4x`, `2.0x`, `isScreenOff = false/true`, and `bufferSizeInFrames = 144,000` vs `24,000` | Screen-on pre-roll `15,360` / `21,600`; screen-off pre-roll `31,200` / `40,800`; screen-on recovery `24,000` / `31,200`; screen-off recovery `43,200` / `52,800`; all clamped `<= bufferSizeInFrames / 2` (`12,000` on `24,000`-frame track) |
| TC-06 | Race-free `VieNeuAudioWriter` lifecycle (`activeWriterJobs` refcount) & leak-free `release()` | `AudioTrackStreamPlayer` with `writerDispatcher = null` running utterances and calling `release()` twice concurrently during active `WRITE_BLOCKING` and while writer is unwinding `finally` | Writes execute on single daemon thread named `"VieNeuAudioWriter"`; `release()` remains non-blocking and idempotent; owned executor stays alive until `activeWriterJobs` reaches `0` (via `invokeOnCompletion` or post-`prevSession.close()` check), causing zero `RejectedExecutionException`, zero `DefaultExecutor` fallback, and zero leaked threads |
| TC-07 | ORT worker TID diff filtering & liveness check | Mock `/proc/self/task` `before` & `after` snapshots containing inherited `"VieNeuSynthWork"`, `"ort-intra-0"`, plus `"Binder:1_2"`, `"OkHttp"`, `"AudioTrack"`, `"VieNeuAudioWrit"`, `"DefaultDispatch"`, `"RenderThread"` | `filterCandidateOrtTids` keeps only new ORT threads (excluding `synthTid` and all non-ORT threads including `"VieNeuAudioWrit"`), capped `<= 11`; `buildHintTids` places `synthTid` at index `0`, removes dead TIDs, caps total `<= 12` |
| TC-08 | ADPF target work formula, multi-TID fallback & safe session lifecycle | `computeAdpfTargetWorkNanos` at `1.0x / 1.4x / 2.0x`; fake session factory returning `null` or throwing `IllegalArgumentException` on multi-TID `[101, 201, 202]` | Target equals `60_000_000 ns` (`1.0x`), `42_857_142 ns` (`1.4x`), `30_000_000 ns` (`2.0x`); factory fallback retries with `[101]` and succeeds; `updateTargetWorkDuration` deduplicates within `1 ms`; non-positive work durations ignored; `close()` is idempotent |
| TC-09 | Bounded ORT spin-wait config (`"1"` & `"500"` µs), race-free synth executor shutdown & ADPF CPU-only timing | `resolveIntraOpSpinControl()`, `resolveIntraOpSpinDurationUs()`, `resolveInterOpSpinControl()`; concurrent `unload()` while a synth task is suspended on pacing; hint session recording work durations with `120 ms` simulated `onAudioChunk` delay and cancellation | Config helpers return `"1"`, `"500"`, and `"0"`; concurrent `unload()` defers `"VieNeuSynthWorker"` shutdown until `activeSynthTasks == 0` with zero `RejectedExecutionException`; recorded ADPF durations are strictly `> 0` excluding the `120 ms` pacing delay; `hintSession.close()` is guaranteed on normal exit and `CancellationException` |
| TC-10 | Dynamic screen-on (`4.5s`) / screen-off (`7.0s`) lead pacing & telemetry (includes Type C update for existing `TC-10`) | (a) `isScreenOffProvider = { false }` with decaying lead `7.0 -> 5.0 -> 3.0`; (b) `isScreenOffProvider = { true }` with lead `5.5` (must not pause) and `7.5 -> 5.5` (must pause once) | Screen-on suspends above `4.5s` (`bufferedLeadCallCount >= 3`); screen-off does not suspend at `5.5s` and suspends at `7.5s`; backend queries `getUnderrunCount()`, `getRebufferCount()`, and `isPerformanceHintActive()` before `onDone` |
| TC-11 | Conditional `silentPlayer` policy truth table | All 12 combinations of `TtsEngineMode` (`SYSTEM`, `VIENEU_TURBO`) × `TtsPlaybackStateMachine.State` (6 states) | `VIENEU_TURBO` returns `true` **only** for `BufferingAutoAdvance` and `false` for `Playing`/`Paused`/`PausedDuringAutoAdvance`/`Idle`/`Ended`; `SYSTEM` returns `true` for `Playing`/`Paused`/`BufferingAutoAdvance`/`PausedDuringAutoAdvance` and `false` for `Idle`/`Ended` |
| TC-12 | Battery-optimization helper resilience & 100% Vietnamese UI contract | Null/throwing `PowerManager` lookup; package name `"com.personal.apptruyen"` intent URI builder | Helper returns `false` safely without throwing; settings intent targets `Settings.ACTION_APPLICATION_DETAILS_SETTINGS` with `package:com.personal.apptruyen`; all visible strings in `VieNeuBatteryOptimizationCard.kt` are 100% Vietnamese (`"Chạy nền khi tắt màn hình: Đã tối ưu"`, `"Chạy nền khi tắt màn hình: Có thể bị bóp CPU"`, `"Mở cài đặt pin"`, `"Mở cài đặt ứng dụng"`, Samsung guidance) |

## Audit History

<!-- Reviewer appends "### Audit Run N" below. Do not edit sections above. -->

### Audit Run 1
- **Reviewer**: `@reviewer` ([REVIEWER_MODEL: inherit])
- **Date**: 2026-12-13
- **CRITIC_REQUIRED**: `yes` (triggered by `TtsService` and `AndroidManifest.xml` references against `.agents/scripts/plan-scope.js:15-16`)
- **Prior Findings Verification**: N/A (Initial review pass)

#### Verification & Evidence Summary
- **Plan Structure & Scope (`scripts/verify-plan.mjs:9-56`, `.agents/scripts/plan-scope.js:34-111,135-205`)**:
  - `[SRC]` Header lines `1-6` satisfy `parsePlanHeader` (`# Plan: ...`, 1 blank line, `- **Status**: Ready for Review`).
  - `[SRC]` All 7 `REQUIRED_SECTIONS` (`Out of Scope`, `Skills Loaded & Applied`, `Assumptions & Dependencies`, `Verified Versions`, `Technical Plan`, `Verification Plan`, `Test Contract`) are present.
  - `[SRC]` `Technical Plan` lines `207-226` declare 20 valid relative `[NEW|MODIFY]` paths with zero unsafe glob/traversal characters; `CRITIC_TRIGGER_RE` matches `TtsService` and `AndroidManifest.xml` (`CRITIC_REQUIRED yes`).
- **Online API & ORT Config Verification**:
  - `[URL]` `search_web` confirmed `"session.intra_op.spin_duration_us"` is a valid ONNX Runtime session option specifying a CPU-calibrated microsecond spin window before intra-op worker threads sleep (companion to `"session.intra_op.allow_spinning"`).
  - `[URL]` `search_web` confirmed `PerformanceHintManager.Session.setThreads(int[])` was introduced in API 34 (`Build.VERSION_CODES.UPSIDE_DOWN_CAKE`), matching the plan's API 31 (`Session`) vs API 34 (`setThreads`) version split.
- **Core Source & Test Cross-Checks (`[SRC]`)**:
  - `[SRC]` `app/build.gradle.kts:22-29,91,125,176,179`: Confirmed `minSdk = 26`, `compileSdk = 36`, `targetSdk = 36`, `lint { abortOnError = true }`, `lifecycle-runtime-compose:2.10.0`, `media3-session:1.11.1`, `onnxruntime-android:1.32.0`.
  - `[SRC]` `app/src/main/AndroidManifest.xml:5-18,31,41-48`: Confirmed `WAKE_LOCK`, `FOREGROUND_SERVICE_MEDIA_PLAYBACK`, `usesCleartextTraffic="false"`, `TtsService` `exported="false"`, and zero `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`.
  - `[SRC]` `AudioTrackStreamPlayer.kt:93,197-229,424-502,504-632,667-689,844-894` & `SonicPcmTimeStretcher.kt:14-51`: Verified `2.0s` (`:93`) -> `3.0s`, `CHANNEL_CAPACITY = 32` (`:886`) -> `64`, non-nested leaf locks `trackStateLock` and `UtteranceSession.accountingLock`, monotonic `advanceHeadLocked` (`:404-415` requires `pause()` without `flush()`), and `release()` (`:844-865`) refcounting so `ownedWriterDispatcherRef` stays alive until `activeWriterJobs == 0 && releaseRequested.get()`.
  - `[SRC]` `VieNeuOnnxSynthesizer.kt:148-150,215-296,330-590` & `VieNeuModels.kt:135-136`: Verified `CODEC_SAMPLES_PER_FRAME = 3840` at `SAMPLE_RATE = 48_000` (`80 ms`/frame), current `allow_spinning = "0"` on both `options` (`:242`) and `acousticOptions` (`:249`), `onAudioChunk` outside `sessionMutex` (`:511-519`), and `unloadLocked()` (`:578-590`).
  - `[SRC]` `VieNeuTtsBackend.kt:25-34,164-228,305-309` & `TtsModule.kt:20-38`: Verified `MAX_BUFFERED_LEAD_SECONDS = 3.5f` (`:308`), pacing loop (`:190-193`), telemetry logging (`:218-226`), and `@Singleton` `@Binds` pattern in `TtsModule`.
  - `[SRC]` `TtsService.kt:177-178,228-231,449-467,619,636,825,839,986,1025-1052,1205-1281` & `TtsPocketModePolicy.kt:7-36`: Verified all `startSilentPlayer()` / `stopSilentPlayer()` call sites, `activateBackend(VIENEU_TURBO)` (`:449-466`), and 3 duplicated `PowerManager.isInteractive` checks (`:229-230,1248-1249,1264-1265`).
  - `[SRC]` `TtsSettingsSection.kt:418-692` & `SettingsScreen.kt:463-479`: Confirmed `VieNeuConfigBlock` sits cleanly in `TtsSettingsSection` with zero `ViewModel` leakage.
  - `[SRC]` `AudioTrackStreamPlayerTest.kt:282-290`, `VieNeuTtsBackendTest.kt:130-205`, `VieNeuOnnxSynthesizerFlushTest.kt:11-111`, `TtsPocketModePolicyTest.kt:12-111`: Confirmed exact Type C update targets at `AudioTrackStreamPlayerTest.kt:289` (`14_598 ± 2` across all 24,000 samples -> 192-sample fade-in + `192 until 24_000` `14_598 ± 2`) and `VieNeuTtsBackendTest.kt:138-141` (`simulatedLeadSeconds = 6.0f` for old `3.5f` -> `7.0f` for new `4.5f`), with zero weakened assertions.

#### Findings (`[BLOCKER]` / `[MAJOR]` / `[MINOR]`)
Zero `[BLOCKER]` and zero `[MAJOR]` findings. Five advisory `[MINOR]` observations (`Critic Floor >= 3`):

1. **`[MINOR]` IEEE-754 `Float` → `Double` 1 ns rounding drift in `computeAdpfTargetWorkNanos(1.4f)` (`VieNeuPerformanceHint.kt` / `TC-08`)**:
   - **Evidence**: Plan `TC-08` (line `295`) expects `42_857_142 ns` at `1.4x`. Because `1.4f.toDouble()` in IEEE-754 float32 is `1.399999976158142`, `(60_000_000.0 / 1.4f.toDouble()).toLong()` evaluates to `42_857_143L` (off by `1 ns`).
   - **Recommendation**: In `VieNeuPerformanceHintTest.kt` `TC-08`, assert `in 42_857_140L..42_857_145L` (or convert via `speed.toString().toDouble()` if exact decimal division is desired).
2. **`[MINOR]` Constructor overload ambiguity risk & `TC-09` non-mirror JVM test seam (`VieNeuOnnxSynthesizer.kt:148-150`, `VieNeuOnnxSynthesizerFlushTest.kt`)**:
   - **Evidence**: `VieNeuOnnxSynthesizer` currently has `@Inject constructor() : IVieNeuSynthesizer` (`:148-150`). If `@Inject constructor(performanceHint: ISynthesisPerformanceHint)` coexists with an `internal constructor` whose parameters all have defaults, 1-arg `VieNeuOnnxSynthesizer(hint)` fails to compile with overload resolution ambiguity (unlike `AudioTrackStreamPlayer.kt:222-229` where `track` has no default). Additionally, `ensureLoaded`/`synthesizeStream` instantiate native `OrtSession`s, so `TC-09` (concurrent `unload()` while suspended on pacing + CPU-only ADPF duration) cannot run on JVM without either real ORT native libs or Mirror Tests unless an `internal` test seam (e.g., `internal suspend fun <T> withSynthDispatcher` / frame-loop helper) is exposed on `VieNeuOnnxSynthesizer`.
   - **Recommendation**: Keep `synthDispatcher` (or test hooks) non-defaulted on the `internal` constructor and expose a minimal `internal` seam on `VieNeuOnnxSynthesizer` so `TC-09` exercises real production `withSynthDispatcher`, `unloadLocked()`, and ADPF reporting on JVM.
3. **`[MINOR]` `OrtWorkerTidDiscovery` 11-TID budget priority at 6 CPU threads (`VieNeuOnnxSynthesizer.kt:254-257`)**:
   - **Evidence**: `ensureLoaded()` creates 4 sessions (`sessPre`, `sessDec`, `sessAc`, `sessCodecStep` at `:254-257`). At `6` CPU threads, `sessPre` (invoked only once per paragraph, outside the per-frame ADPF loop) spawns 5 worker TIDs. Diffing `/proc/self/task` across all 4 sessions risks filling the `MAX_DISCOVERED_ORT_TIDS = 11` cap with `5 (pre) + 5 (dec) + 1 (ac)` and truncating `sessCodecStep` (MOSS) worker TIDs.
   - **Recommendation**: Capture the `before` `/proc/self/task` snapshot after `sessPre` (covering `sessDec`, `sessAc`, and `sessCodecStep`), or sort/prioritize hot-loop sessions first so MOSS and Decode workers always fit within the 11-TID cap.
4. **`[MINOR]` `:app:lint` `NewApi` annotation & JVM stub safety (`app/build.gradle.kts:91`, `VieNeuPerformanceHint.kt`)**:
   - **Evidence**: `app/build.gradle.kts:91` sets `lint { abortOnError = true }`. `AndroidHintSession` holds `PerformanceHintManager.Session` (API 31) while `minSdk = 26` (`:26`). Without `@RequiresApi(Build.VERSION_CODES.S)` on `AndroidHintSession` and explicit `Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE` gating around `session.setThreads(...)`, `:app:lint` will fail on `NewApi`. Also wrap `Process.setThreadPriority` and `Process.myTid` in `try/catch` (`RuntimeException | SecurityException | UnsatisfiedLinkError`) for JVM unit tests.
5. **`[MINOR]` Function size budget & cumulative rebuffer counter (`AudioTrackStreamPlayer.kt:504-616`, `.agents/rules/01-coding.md:28`)**:
   - **Evidence**: `runWriterLoop` (`:504-616`) is already 112 lines; adding underrun detection, recovery pre-roll, micro-fades, and EOS decay ramp inline would exceed `.agents/rules/01-coding.md:28` (`< 50` lines/function). Also, `VieNeuTtsBackend` computes `rebuffers=+(after - before)` per utterance.
   - **Recommendation**: Extract focused helpers (`maybeHandleUnderrun`, `flushPreRollAndResume`, `handleEndOfStream`, `writeTrailingZeroPadIfShort`) and store `totalRebufferEvents` as a cumulative `AtomicInteger` (never reset in `startUtterance`).

#### Attempted Attack Vectors (Clean Audit Verification)
1. **Writer Executor Shutdown Race (`AudioTrackStreamPlayer.kt:463-502,844-865`)**: Simulated `startUtterance()` between `activeWriterJobs.incrementAndGet()` (under `trackStateLock`) and `scope.launch(launchDispatcher)` racing against `release()` (including `TtsService.onDestroy()` cancelling `serviceScope` at `TtsService.kt:290` prior to `release()` at `:312`). Because `release()` no longer closes `ownedWriterDispatcherRef` inside `tryReleaseTrack()` and only closes when `activeWriterJobs.get() == 0`, `launchDispatcher` stays open until `job.invokeOnCompletion` decrements to `0` and atomically drains `ownedWriterDispatcherRef.getAndSet(null)` outside `trackStateLock`.
2. **Underrun Recovery vs `playbackHeadPosition` & Short-Tail EOS (`AudioTrackStreamPlayer.kt:404-415,575-601`)**: Simulated underrun `0 -> 1` followed immediately by `EndOfStream` with 0 new samples, and `underrunCount` drop `3 -> 1`. `pauseTrackForRebuffer` calls `active.pause()` without `flush()`, preserving `lastRawHeadUnsigned` monotonicity in `advanceHeadLocked`; `EndOfStream` checks `if (!trackStarted || isRebuffering)` and invokes `flushPreRollAndResume(isEos = true)` unconditionally calling `play()` so `finishUtteranceAndAwaitDrain` never hangs; `currentUnderruns < lastObservedUnderrunCount` resets the baseline without triggering rebuffer.
3. **Synth Worker Shutdown vs Pacing Suspension (`VieNeuOnnxSynthesizer.kt:330-590`)**: Simulated `unload()` on `Dispatchers.IO` while `synthesizeStream()` is suspended outside `sessionMutex` in `onAudioChunk` `delay(80L)`. `unloadLocked()` closes ORT sessions and clears `loaded = false`, sees `activeSynthTasks > 0`, and defers closing `"VieNeuSynthWorker"` to `withSynthDispatcher`'s `finally` block so `synthesizeStream` resumes without `RejectedExecutionException` and exits cleanly on `!loaded`.

#### Android Mental Simulation Matrix (S1–S6)
| Scenario | Status | `[SRC]` Evidence |
| :--- | :---: | :--- |
| **S1** Cold Start, Build & Toolchain | `PASS` | `app/build.gradle.kts:22-29,91,125,176,179` (`minSdk 26`, `compileSdk 36`, `abortOnError = true`, `lifecycle-runtime-compose:2.10.0`, `onnxruntime-android:1.32.0`; no XML layouts, no `!!`/`GlobalScope`/`runBlocking` in `src/main`) |
| **S2** Lifecycle, Process Death & Foreground Services | `PASS` | `TtsService.kt:289-326,449-467,642-654,1205-1281`; `TtsPocketModePolicy.kt:7-36` (`onDestroy` cancels `serviceScope`, stops `silentPlayer`, releases `audioTrackStreamPlayer`, launches `unloadIfGenerationMatches`; `silentPlayer` gated by `TtsPocketModePolicy.shouldRunSilentPlayer`) |
| **S3** Room 3 Database, Migrations & ZIP Backup/Restore | `PASS` | `Out of Scope` + `Declared File Changes` touch zero Room DAOs/entities/migrations/DataStore keys/Backup files |
| **S4** Concurrency, Single-Source State & Cross-Task Flow | `PASS` | `AudioTrackStreamPlayer.kt:424,437-502,618-632,844-865`; `VieNeuOnnxSynthesizer.kt:181,330-590`; `VieNeuTtsBackend.kt:183-211` (non-nested leaf locks `trackStateLock`, `accountingLock`, `dispatcherLock`; `CancellationException` rethrown; dynamic `isScreenOffProvider`) |
| **S5** Security, Cookies, WebView & Cleartext Boundary | `PASS` | `AndroidManifest.xml:5-18,31,41-48` (`usesCleartextTraffic="false"`, `TtsService` `exported="false"`, zero `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`; `ACTION_APPLICATION_DETAILS_SETTINGS` fallback to `ACTION_SETTINGS`) |
| **S6** Offline-First Resilience, DNS/DoH & Source Failures | `PASS` | `VieNeuTtsBackend.kt:62-111,135-153` (VieNeu-TTS + `sea-g2p` remains 100% offline with automatic Vietnamese System TTS fallback on error; battery card uses local `PowerManager` only) |

#### Commands / Tools Executed
- Read-only subagent runtime (no `run_command` tool available): re-verified plan structure and trigger rules directly against `[SRC]` `scripts/verify-plan.mjs:9-56` and `[SRC]` `.agents/scripts/plan-scope.js:15-16,34-111,135-205` (matching parent's `node scripts/verify-plan.mjs ...` -> `CRITIC_REQUIRED yes`, `PLAN_VERIFIED OK`).
- Executed `search_web` for `"session.intra_op.spin_duration_us" onnxruntime` and `"PerformanceHintManager.Session" "setThreads" API level site:developer.android.com`.

#### Verdict
`[AWAITING_CRITIC]`

### Independent Critic Pass
- **Critic**: `@reviewer` ([REVIEWER_MODEL: inherit])
- **Date**: 2026-12-13
- **Mode**: Independent Critic Pass (zero shared history, fresh `[SRC]`/`[URL]` verification against codebase)

#### Independent Verification Findings (`Critic Floor >= 3`)
1. **Plan Scope & Governance (`scripts/verify-plan.mjs:9-56`, `.agents/scripts/plan-scope.js:15-16,34-205`) — `PASS`**:
   - `[SRC]` Header lines `1-6` of `docs/plans/2026-12-13-fix-vieneu-screen-off-crackling-and-throttling-implementation-plan.md` conform to `parsePlanHeader` (`- **Status**: Awaiting Critic`), all 7 `REQUIRED_SECTIONS` are present, `Declared File Changes` (`:207-226`) lists 20 valid relative `[NEW|MODIFY]` paths, and `CRITIC_TRIGGER_RE` matches `TtsService` and `AndroidManifest.xml` (`CRITIC_REQUIRED yes`).
2. **Writer Executor Shutdown & Non-Nested Lock Ordering (`AudioTrackStreamPlayer.kt:424,454-461,463-502,618-632,844-865`) — `PASS`**:
   - `[SRC]` `AudioTrackStreamPlayer.kt:454-461` (`tryReleaseTrack()`) only releases `track` under `activeTrackOps == 0 && releaseRequested.get()`; keeping `ownedWriterDispatcherRef` out of `tryReleaseTrack()` and closing it under leaf `trackStateLock` only when `releaseRequested.get() && activeWriterJobs.get() == 0` (via `job.invokeOnCompletion` or post-`prevSession?.close()` in `release()`) prevents `RejectedExecutionException` if `release()` or `TtsService.onDestroy()` (`TtsService.kt:290,312`) races with `startUtterance()` between `activeWriterJobs.incrementAndGet()` and `scope.launch(launchDispatcher)`. Calling `ExecutorCoroutineDispatcher.close()` (`ExecutorService.shutdown()`, non-blocking without `awaitTermination`) is safe even when `invokeOnCompletion` fires on `"VieNeuAudioWriter"` itself.
3. **Underrun-Recovery `pause()` Monotonicity, Owned Buffer Safety & EOS Drain (`AudioTrackStreamPlayer.kt:404-415,548-601,667-689,744-795`) — `PASS`**:
   - `[SRC]` `advanceHeadLocked` (`:404-415`) tracks `lastRawHeadUnsigned` monotonically; calling `active.pause()` strictly without `flush()` in `pauseTrackForRebuffer` preserves `AudioTrack.getPlaybackHeadPosition()` monotonicity (`[URL]` Android `AudioTrack` docs) and avoids corrupting `monotonicPlayedFrames`.
   - `[SRC]` All chunks placed into `preRollQueue` (`:548,557-562,580`) are owned `ShortArray` copies (never aliasing `stretcher.outputShorts`), so in-place raised-cosine fades (`applyFadeInInPlace` / `applyFadeOutInPlace`) cannot corrupt `SonicPcmTimeStretcher`'s internal output buffer.
   - `[SRC]` `finishUtteranceAndAwaitDrain` (`:744-795`) awaits `eosDeferred.await()` *before* starting the `NO_PROGRESS_WATCHDOG_MS` (`1,500 ms`) stall timer (`:755-795`), so rebuffering delays never falsely trip the drain watchdog; and checking `if (!trackStarted || isRebuffering)` on `EndOfStream` guarantees `active.play()` is called before `completeEos()`, preventing short-tail EOS hangs.
4. **Synth Worker Lifecycle, ADPF API 31/34 Gating & ORT `1.32.0` Spin-Wait (`VieNeuOnnxSynthesizer.kt:61,148-150,237-257,442-519,561-590`, `app/build.gradle.kts:26,91,179`) — `PASS`**:
   - `[SRC]` `unload()` and `unloadIfGenerationMatches()` (`VieNeuOnnxSynthesizer.kt:561-576`) run on `Dispatchers.IO`, NOT on `"VieNeuSynthWorker"`, so `unload()` never starves behind `synthesizeStream()` suspended in `onAudioChunk` (`delay(80L)` outside `sessionMutex` at `:511-519`). Leaf `dispatcherLock` never nests `sessionMutex`, and `activeSynthTasks` defers executor closure until `withSynthDispatcher`'s `finally` when `synthesizeStream()` is still active.
   - `[URL]` Verified via `search_web` that ONNX Runtime `session.intra_op.spin_duration_us` configures a CPU-calibrated microsecond spin window (companion to `session.intra_op.allow_spinning`), avoiding futex wakeup storms across the 18 back-to-back ORT runs/frame while sleeping promptly during pacing/idle (`sessAc` remains capped `<= 2` at `VieNeuOnnxSynthesizer.kt:61`).
   - `[URL]` + `[SRC]` Verified via `search_web` and `app/build.gradle.kts:22,26,91` (`minSdk = 26`, `compileSdk = 36`, `lint.abortOnError = true`): `PerformanceHintManager.Session` requires API 31 (`S`, needs `@RequiresApi(Build.VERSION_CODES.S)` on `AndroidHintSession`) and `Session.setThreads(int[])` requires API 34 (`UPSIDE_DOWN_CAKE`).
5. **Simultaneous 44.1 kHz / 48 kHz Mixing & Type C Test Contracts (`TtsService.kt:449-466,825,839,986,1025-1052`, `AudioTrackStreamPlayerTest.kt:282-290`, `VieNeuTtsBackendTest.kt:138-141,202-205`) — `PASS`**:
   - `[SRC]` Confirmed `TtsService.kt:825,839,986` unconditionally call `startSilentPlayer()` (`R.raw.silence`), causing concurrent `44.1 kHz` + `48 kHz` AudioFlinger mixing with VieNeu; gating via `TtsPocketModePolicy.shouldRunSilentPlayer` keeps Bluetooth continuity in `SYSTEM` and `VIENEU_TURBO + BufferingAutoAdvance` without mixing during `Playing`.
   - `[SRC]` Confirmed exact Type C update sites at `AudioTrackStreamPlayerTest.kt:289` (`14_598 ± 2` across all `24,000` samples -> `0 until 192` fade-in + `192 until 24_000` `14_598 ± 2`) and `VieNeuTtsBackendTest.kt:138-141` (`6.0f` -> `7.0f` for new `4.5f` screen-on lead cap), with no weakened assertions.
6. **Vietnamese Battery-Optimization Card & Manifest Boundary (`TtsSettingsSection.kt:418-692`, `SettingsScreen.kt:463-479`, `AndroidManifest.xml:5-18`, `app/build.gradle.kts:125`) — `PASS`**:
   - `[SRC]` `lifecycle-runtime-compose:2.10.0` (`app/build.gradle.kts:125`) provides `LifecycleEventEffect`; `AndroidManifest.xml` does NOT declare `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`; `VieNeuBatteryOptimizationCard` lives cleanly under `VieNeuConfigBlock` (`TtsSettingsSection.kt:418`) without `ViewModel` leakage and uses 100% Vietnamese labels. *(Advisory note: when launching `ACTION_APPLICATION_DETAILS_SETTINGS`, guard `if (context !is android.app.Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)` as defense-in-depth).*

#### Attempted Falsification / Attack Vectors (0 `[BLOCKER]` / 0 `[MAJOR]`)
1. **Stale `writerJob` / `ownedWriterDispatcherRef` Double-Close or Leak**: Traced `startUtterance()` racing `release()` before and after `scope.launch(launchDispatcher)`. Only one thread wins `ownedWriterDispatcherRef.getAndSet(null)` under `trackStateLock`; `activeWriterJobs` prevents premature `shutdown()`, and `invokeOnCompletion` drains the last active job cleanly.
2. **Short Bypass Utterance Decay Ramp Inflating `targetSpeechFrames` (`AudioTrackStreamPlayer.kt:667-689`)**: Verified `buildDecayRampToZero` writes after `targetSpeechFrames` is snapshotted and subtracts written ramp frames from `remainingPad` in `writeTrailingZeroPadIfShort`, keeping `TC-04(b)` (`1.4x` total `96,000` frames on fake track) and `finishUtteranceAndAwaitDrain` drain target exact.
3. **Synchronous `unload()` / `ensureLoaded()` Contention on Single-Thread `"VieNeuSynthWorker"`**: Verified `unload()` stays on `Dispatchers.IO` and `synthesizeStream()` suspends outside `sessionMutex` during `onAudioChunk` `delay(80L)`, freeing `"VieNeuSynthWorker"` without deadlock or starvation.

#### Independent S1–S6 Simulation Summary
| Scenario | Status | `[SRC]` Evidence |
| :--- | :---: | :--- |
| **S1** Cold Start, Build & Toolchain | `PASS` | `app/build.gradle.kts:22-29,91,125,176,179` (`minSdk 26`, `compileSdk 36`, `lint.abortOnError = true`, `onnxruntime-android:1.32.0`, `lifecycle-runtime-compose:2.10.0`; zero XML layouts / `!!` / `GlobalScope` / `runBlocking`) |
| **S2** Lifecycle, Process Death & Foreground Services | `PASS` | `TtsService.kt:289-326,449-467,825,839,986,1025-1052`; `TtsPocketModePolicy.kt:7-36` (`onDestroy` cleanup, conditional `silentPlayer`, `PowerManager.isInteractive` unified) |
| **S3** Room 3 Database, Migrations & ZIP Backup/Restore | `PASS` | `Out of Scope` & `Declared File Changes` (`docs/plans/...:36,207-226`) touch zero Room/DataStore/Backup files |
| **S4** Concurrency, Single-Source State & Cross-Task Flow | `PASS` | `AudioTrackStreamPlayer.kt:424,454-502,844-865`; `VieNeuOnnxSynthesizer.kt:181,330-590`; `VieNeuTtsBackend.kt:183-211` (leaf locks, refcounted executors, `CancellationException` rethrown) |
| **S5** Security, Cookies, WebView & Cleartext Boundary | `PASS` | `AndroidManifest.xml:5-18,31,41-48` (`usesCleartextTraffic="false"`, `TtsService` `exported="false"`, zero `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`) |
| **S6** Offline-First Resilience, DNS/DoH & Source Failures | `PASS` | `VieNeuTtsBackend.kt:62-111,135-153` (100% offline synthesis + automatic Vietnamese System TTS fallback) |

CRITIC_VERDICT: AGREE

[PLAN_APPROVED]
