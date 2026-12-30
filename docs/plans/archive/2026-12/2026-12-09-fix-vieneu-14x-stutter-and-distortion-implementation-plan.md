# Plan: Eliminate VieNeu-TTS v3 Turbo Stuttering and Audio Distortion at 1.4x Playback Speed

- **Status**: Completed
- **Revision**: 4
- **Date**: 2026-12-09
- **Planner**: @planner ([PLANNER_MODEL: inherit])

## Goal

Completely eliminate audible stuttering ("khựng") and audio distortion/crackling ("bể tiếng") when playing **VieNeu-TTS v3 Turbo** at `1.4x` (and across the full `0.5x–2.0x` speed / `0.5x–2.0x` pitch range) on Samsung Galaxy Z Fold 8 Ultra (Android 16 / API 36) and all supported Android API 26–36 devices, while preserving 100% of existing TTS lifecycle, refcount, short-utterance drain, idle RAM unload, and Vietnamese error contracts:

1. **Eliminate Distortion/Crackling via In-Process Media3 `SonicAudioProcessor` + Soft-Knee Limiter + Native `1.0x` `PCM_16BIT` Output**:
   - Stop delegating speed/pitch time-stretching to `AudioTrack.setPlaybackParams(PlaybackParams)` (which triggers Samsung One UI / Android AudioFlinger `TimestretchBufferProvider` float clipping and HAL crackling).
   - Convert float32 MOSS output to signed 16-bit PCM (`ShortArray`) through a `C^1`-continuous soft-knee limiter with `-1 dBFS` headroom (`0.891f` pre-gain, tanh knee above `0.85f`, ceiling `0.96f`, `isFinite()` guard) to prevent WSOLA overlap-add clipping.
   - Run a **per-utterance** `SonicPcmTimeStretcher` (wrapping `androidx.media3.common.audio.SonicAudioProcessor`) locally inside each `writerJob` coroutine (with zero-overhead bypass when `|speed - 1.0f| < 0.005f && |pitch - 1.0f| < 0.005f`), always feeding `1.0x` native `AudioFormat.ENCODING_PCM_16BIT` (`48 kHz` mono) into `AudioTrack`.
2. **Eliminate Startup & Mid-Stream Buffer Underruns ("khựng")**:
   - Quadruple `AudioTrack` native buffer capacity from `0.50s` (`24,000` float frames) to **`2.0s`** (`96,000` `PCM_16BIT` frames = `192 KB`, querying HAL-aligned `track.bufferSizeInFrames`) of real-time playback at every speed.
   - Buffer speed-aware pre-roll (`320 ms` / `15,360` output frames at `<= 1.15x`; `450 ms` / `21,600` output frames at `> 1.15x`, clamped to `<= 50%` of `bufferSizeInFrames`) in a writer-local Kotlin `preRollQueue: ArrayDeque<ShortArray>` (`~30–43 KB`) so `AudioTrack.writeBlocking()` is **never** called while `AudioTrack` is stopped/`STATE_FLUSHED`; invoke `active.play()` strictly before bursting `preRollQueue` into `AudioTrack` once threshold is reached (or upon non-empty `EndOfStream` for short utterances).
   - Raise `VieNeuTtsBackend.MAX_BUFFERED_LEAD_SECONDS` from `2.5f` to **`3.5f`** so synthesis stays well ahead of playback under thermal spikes.
3. **Replace Speed-Blind 25-Frame Flushes with Speed-Aware Streaming Cadence**:
   - Wire live `audioPlayer.bufferedLeadSeconds(speed)` and `playbackSpeed` into `VieNeuOnnxSynthesizer.synthesizeStream(...)` via an unambiguous 7-arg overload (preserving the existing 5-arg overload with speed-scaled fallback lead).
   - Cap streaming flushes at `MAX_STREAM_FLUSH_FRAMES = 10` (lead-in `4` frames at `<= 1.15x`, `6` frames at `> 1.15x`; steady-state `4 / 6 / 8 / 10` based on real buffer lead) so mid-stream synthesis never stalls for 25 frames (~1.0–1.5s).
4. **Eliminate Per-Frame Native Direct-Buffer Churn, `sessAc` Thread Contention, and Sampler Allocations**:
   - Replace ~90/frame `ByteBuffer.allocateDirect()` calls in `VieNeuOnnxSynthesizer` (~10–15 MB/frame of native KV churn) and per-call allocations in `MossStreamingCodec` with reusable ping-pong direct buffers respecting `position(0)` / `limit(elemCount)`.
   - Use a dedicated `OrtSession.SessionOptions` for 1-layer `sessAc` capped at `intraOpThreads = minOf(effectiveThreads, 2)` to eliminate futex wakeup contention with `allow_spinning = "0"`.
   - Optimize `VieNeuSampler.matVecTranspose` with 4 independent accumulators (`acc0..acc3`) for ARM64 FMA throughput and add zero-allocation `RepetitionHistory.countsFor` + `SamplerScratch` + `VieNeuSampler.sampleWithCounts` + `embedRowInto` (keeping `sample`, `activeTokens`, and `embedRows` intact).
   - Add concise debug-level synthesis & playback telemetry (`Timber.d`) including `AudioTrack.getUnderrunCount()`.

## Out of Scope

- Changing `TtsService.kt`, `TtsManager.kt`, `TtsPlayer.kt`, `TtsPlaybackStateMachine.kt`, `SystemTtsBackend.kt`, or Pocket Mode / Auto-Advance / Author-Note Skip logic (`TtsService` already instantiates `AudioTrackStreamPlayer()` and passes speed/pitch through `VieNeuTtsBackend`).
- Adding new Gradle dependencies or modifying `app/build.gradle.kts`, `AndroidManifest.xml`, `app/lint.xml`, or `app/proguard-rules.pro` (`androidx.media3:media3-common:1.11.1` is already transitively provided by `media3-session:1.11.1`, and `SonicAudioProcessor` requires no reflection/ProGuard keep rules).
- Modifying ONNX model artifacts, SHA-256 inventory (`VieNeuModels.kt`), `VieNeuModelManager.kt`, `VieNeuTextChunker.kt`, `SeaG2pPhonemizer.kt`, Room 3 database (`AppDatabase` v9), DataStore keys, or UI screens/strings.
- Enabling GPU/NNAPI/QNN execution providers for ONNX Runtime.

## Skills Loaded & Applied

- `apptruyen-debug`: Traced all four interacting root causes from device symptoms (`1.4x` crackling + periodic stuttering) down to exact production lines (`AudioTrack.setPlaybackParams` OEM AudioFlinger float timestretch, `0.50s` ring buffer + zero pre-roll, speed-blind `targetFlushFrames()` jumping to 25-frame stalls, and ~90/frame direct-buffer allocations + 1-layer `sessAc` futex contention + single-accumulator FMA stalls); incorporated all Audit Run 1 concurrency/accounting/EOS root-cause hardening (per-utterance `UtteranceSession`, writer-local `SonicPcmTimeStretcher`, leaf `trackStateLock` + `accountingLock`, `speechOutputFramesPending`, empty-utterance EOS guard, idempotent `configure()`).
- `apptruyen-investigate`: Audited every caller across `app/src/main` and `app/src/test` (`AudioTrackStreamPlayer.kt`, `VieNeuTtsBackend.kt`, `VieNeuOnnxSynthesizer.kt`, `VieNeuSampler.kt`, `MossStreamingCodec.kt`, `VieNeuModels.kt`, `VieNeuModelManager.kt`, `TtsService.kt`, `TtsModule.kt`, `AudioTrackStreamPlayerTest.kt`, `VieNeuTtsBackendTest.kt`, `VieNeuSamplerTest.kt`, `VieNeuModelManagerTest.kt`) to preserve `TtsService` zero-churn compatibility, MockK stub safety, and `AudioTrackStreamPlayer` atomic refcount invariants.
- `apptruyen-audit`: Enforced Clean Architecture boundaries, strict coroutine cancellation safety (always rethrowing caller `CancellationException`, zero `runBlocking`, zero `!!`, zero `Thread.sleep`), file/function size budgets (extracting `SonicPcmTimeStretcher.kt` so `AudioTrackStreamPlayer.kt` stays focused and functions stay `< 50` lines), zero Mirror Tests, and full Tier 2 verification.

## Assumptions & Dependencies

- `[SRC]` `app/build.gradle.kts:175-180` & `app/src/main/java/com/personal/apptruyen/tts/TtsService.kt:24-25`: Project depends on `androidx.media3:media3-session:1.11.1` (transitively exposing `androidx.media3:media3-common:1.11.1` at compile & test scope, already imported by `TtsService.kt`), `com.microsoft.onnxruntime:onnxruntime-android:1.32.0`, and `minSdk = 26` / `compileSdk = 36` / `targetSdk = 36`.
- `[SRC]` `app/src/main/java/com/personal/apptruyen/tts/vieneu/AudioTrackStreamPlayer.kt:81-197`: `AndroidAudioTrackAdapter` currently configures `AudioFormat.ENCODING_PCM_FLOAT` (`:89,:108`), `bufferBytes = maxOf(minBufBytes * 4, sampleRate * Float.SIZE_BYTES / 2)` = `0.50s` (`24,000` frames at `:92`), and applies `track.playbackParams = PlaybackParams().setSpeed(...).setPitch(...)` (`:170-184`), delegating timestretch to AudioFlinger / Samsung HAL.
- `[SRC]` `app/src/main/java/com/personal/apptruyen/tts/vieneu/AudioTrackStreamPlayer.kt:280-500`: `startUtterance()` calls `active.play()` eagerly (`:297`), reuses `playbackGeneration.get()` without incrementing (`:286`), and cancels `oldJob` without cancelling `activeBarrier` (`:288-292`); `enqueuePcm()` hard-clamps `[-1f, 1f]` without headroom (`:345-351`); `bufferedLeadSeconds(speed)` and `finishUtteranceAndAwaitDrain(speed)` assume `AudioTrack` head advances at `48_000 * speed` (`:354-436`); pinned atomic refcount `activeTrackOps`/`releaseRequested`/`trackReleased` (`:254-278,:469-484`) guarantees race-free non-blocking `release()`.
- `[SRC]` `app/src/main/java/com/personal/apptruyen/tts/vieneu/VieNeuTtsBackend.kt:25-34,119,164,170-171,181-213,293`: Calls `audioPlayer.stopImmediate()` then `startUtterance()`, may reach `finishUtteranceAndAwaitDrain(speed)` with 0 chunks if `phonemizer.phonemize(...)` returns blank for all chunks (`:170-171,:210`), paces chunks while `bufferedLeadSeconds(speed) > maxBufferedLeadSeconds` (`MAX_BUFFERED_LEAD_SECONDS = 2.5f` at `:293`), and calls the 5-arg `synthesizer.synthesizeStream(...)` (`:181-206`). `TtsService.kt:449-466` constructs `AudioTrackStreamPlayer()` and `VieNeuTtsBackend(...)` using defaults — zero changes needed in `TtsService.kt`.
- `[SRC]` `app/src/main/java/com/personal/apptruyen/tts/vieneu/VieNeuOnnxSynthesizer.kt:115-128,259-270,442-735`: Shares one `OrtSession.SessionOptions` (`intraOpNumThreads = effectiveThreads`, `allow_spinning = "0"`) across all 4 sessions including 1-layer `sessAc` (`VieNeuModels.kt:89` `localNumHiddenLayers = 1`, `hiddenSize = 768`); `targetFlushFrames()` (`:259-270`) ignores `playbackSpeed` and jumps to `chunkFrames = 25`; `runDecodeStep` (`:481-544`) and `runAcousticFrame` (`:546-698`) allocate ~90 direct `ByteBuffer`s per frame via `copyTensorToKvState` and `allocateDirect*` (`:700-734`).
- `[SRC]` `app/src/main/java/com/personal/apptruyen/tts/vieneu/MossStreamingCodec.kt:191-210`: `decodeFrames()` allocates fresh direct `codesBuf` and `lengthsBuf` on every decode invocation.
- `[SRC]` `app/src/main/java/com/personal/apptruyen/tts/vieneu/VieNeuSampler.kt:42-56,167-193,195-206,213-320`: `matVecTranspose` accumulates all 4 unrolled products into one scalar `acc`; `RepetitionHistory.activeTokens()` and `VieNeuSampler.sample()` allocate 5 arrays per codebook (`80` arrays/frame across 16 codebooks); `sample()` clamps `k = if (topK in 1 until vSize) topK else vSize` (`:244`).
- `[SRC]` `app/src/test/java/com/personal/apptruyen/tts/vieneu/VieNeuTtsBackendTest.kt:40-46,135,157-168`: Existing test decrements `simulatedLeadSeconds` on every `bufferedLeadSeconds` call (`leadDecayStep = 2.0f`) starting at `3.0f`, and stubs the 5-arg `IVieNeuSynthesizer.synthesizeStream` reading `arg<suspend (FloatArray) -> Unit>(4)`. Raising `MAX_BUFFERED_LEAD_SECONDS` to `3.5f` and wiring the new 7-arg `synthesizeStream` overload requires updating this test per Type C Test Contract (strengthening assertions, never weakening).

## Verified Versions

| Library | Current | Proposed | Latest Verified | Source URL | Compatible |
| :--- | :--- | :--- | :--- | :--- | :---: |
| `androidx.media3:media3-session` (transitively `media3-common`, containing `SonicAudioProcessor`) | `1.11.1` (`app/build.gradle.kts:176`) | Unchanged (`1.11.1`) | `1.11.1` (verified online 2026-12-09: `SonicAudioProcessor` in `androidx.media3.common.audio`, `flush(AudioProcessor.StreamMetadata.DEFAULT)`, pure Java + `java.nio` + `C.ENCODING_PCM_16BIT`, `@UnstableApi`) | https://developer.android.com/jetpack/androidx/releases/media3 | Yes (API 26–36, JVM 17, JUnit 5 safe) |
| `com.microsoft.onnxruntime:onnxruntime-android` | `1.32.0` (`app/build.gradle.kts:179`) | Unchanged (`1.32.0`) | `1.32.0` (verified online 2026-12-09: `OnnxTensor.createTensor(env, buffer, shape)` validates `buffer.remaining() == shapeCount` and reads `[position(), limit())` zero-copy when `isDirect && nativeOrder`) | https://onnxruntime.ai/docs/api/java/ai/onnxruntime/OnnxTensor.html | Yes (API 26–36, 16 KB aligned) |
| Android `AudioTrack.getUnderrunCount()` & `getBufferSizeInFrames()` | `minSdk 26` / `compileSdk 36` (`app/build.gradle.kts:22-27`) | Unchanged | API 24+ (`getUnderrunCount`) / API 23+ (`getBufferSizeInFrames`) | https://developer.android.com/reference/android/media/AudioTrack#getUnderrunCount() | Yes (`minSdk 26 >= 24`) |

## Caller-First Design Sketch

### 1. End-to-End Streaming Audio & DSP Data Flow
```text
VieNeuTtsBackend.speak()
  │  (speed, pitch, maxBufferedLeadSeconds = 3.5f)
  ├─▶ audioPlayer.stopImmediate()              // trackStateLock: bump gen + clear currentSession + pause + flush; outside lock: prevSession.close() (cancels writerJob & eosDeferred; NEVER touches Sonic)
  ├─▶ audioPlayer.startUtterance(scope, speed, pitch)
  │     (trackStateLock: bump gen; if prevSession != null: pause + flush FIRST; then publish currentSession = newSession; outside lock: prevSession.close(); launch writerJob & attach via newSession.attachWriterJob(job); does NOT call track.play())
  ├─▶ synthesizer.synthesizeStream(
  │       phonemes, voice,
  │       playbackSpeed = speed,
  │       bufferedLeadSecondsProvider = { audioPlayer.bufferedLeadSeconds(speed) },
  │       onAudioChunk = { pcmChunk ->
  │           while (audioPlayer.bufferedLeadSeconds(speed) > maxBufferedLeadSeconds) delay(80L)
  │           audioPlayer.enqueuePcm(pcmChunk) // soft-knee PCM16 ShortArray -> reserve input -> send to captured UtteranceSession.channel
  │       }
  │   )
  │     ├─ sessAc (dedicated SessionOptions: intraOp = minOf(effectiveThreads, 2), allow_spinning=0)
  │     ├─ sessPre / sessDec / sessCodecStep (intraOp = effectiveThreads, allow_spinning=0)
  │     ├─ Ping-pong ReusableKvSlot (backbone 12L + local 1L) + reusable input direct buffers
  │     ├─ VieNeuSampler.matVecTranspose (4-acc FMA) + sampleWithCounts + SamplerScratch + embedRowInto
  │     ├─ computeTargetFlushFrames(hasEmitted, realLeadSec, speed, cap) -> leadIn 4/6, steady minOf(streamCap, 4/6/8/10)
  │     └─ MossStreamingCodec (reusable codesBuf + lengthsBuf)
  │
  │   [AudioTrackStreamPlayer Per-Utterance writerJob on Dispatchers.IO]
  │     ├─ Owns local val stretcher = SonicPcmTimeStretcher(sampleRate) + val preRollQueue = ArrayDeque<ShortArray>()
  │     │    (finally: release unwritten preRollFrames from session.speechOutputFramesPending & clear preRollQueue -> stretcher.reset() -> session.close())
  │     ├─ Before each Pcm chunk: stretcher.configureAndDrain(requestedSpeed, requestedPitch) (if drained > 0: addPendingOutput; append copy to preRollQueue if !trackStarted else write)
  │     │    ├─ Idempotent early-return if configured && |Δspeed| < 0.005f && |Δpitch| < 0.005f (ZERO flush between chunks!)
  │     │    └─ On initial non-bypass config or genuine mid-utterance change: drains prior active Sonic ONCE (including active -> bypass) -> reset/configure + flush(StreamMetadata.DEFAULT)
  │     ├─ stretcher.process(cmd.samples) (bypass: zero-copy cmd.samples; active Sonic: PCM16 1.0x shorts)
  │     ├─ Atomically under session.accountingLock: inputFramesProcessed += inLen; speechOutputFramesPending += outLen
  │     ├─ While !trackStarted: appends owned ShortArray (copyOf(outLen) if aliased to stretcher.outputShorts, or cmd.samples in bypass) to preRollQueue (ZERO AudioTrack writes in STATE_FLUSHED);
  │     │    once preRollFrames >= effectivePreRollFrames (15,360 @ <=1.15x; 21,600 @ >1.15x; <= bufferSizeInFrames/2), calls startTrackIfNeeded(session.generation) STRICTLY BEFORE bursting preRollQueue to AudioTrack
  │     ├─ Once trackStarted: writes PCM_16BIT shorts directly to 2.0s (96,000-frame) AudioTrack (NEVER sets PlaybackParams), updating pending -> written per writeBlocking
  │     └─ On AudioCommand.EndOfStream(gen, deferred):
  │          1. Drains local stretcher ONCE (bounded loop, immune to Media3 pitch < 1.0f repeated-EOS bug); if drained > 0: addPendingOutput & append copy to preRollQueue if !trackStarted else write directly
  │          2. If preRollQueue.isEmpty() && session.snapshotSpeechWritten() <= 0L -> session.completeEos(0L); continue (NEVER calls play() or writes empty utterance!)
  │          3. If !trackStarted -> calls startTrackIfNeeded(session.generation) (under trackStateLock) STRICTLY BEFORE draining preRollQueue to AudioTrack
  │          4. Captures exact targetSpeechFrames = session.snapshotSpeechWritten(); if targetSpeechFrames <= 0L -> session.completeEos(0L); continue
  │          5. If trackStarted && targetSpeechFrames < bufferSizeInFrames: zero-pads via reusable 4,096-short zero buffer without inflating targetSpeechFrames
  │          6. Calls session.completeEos(targetSpeechFrames)
  │
  └─▶ audioPlayer.finishUtteranceAndAwaitDrain(speed)
        └─ Registers eosDeferred on captured UtteranceSession -> sends EndOfStream -> awaits targetSpeechFrames (returns cleanly if closed, rethrows caller CancellationException)
        └─ If targetSpeechFrames > 0L -> polls 1.0x session-scoped readMonotonicPlayedFrames(session) with stall watchdog
        └─ Logs Timber.d telemetry (wallMs, rtf, stage ms, speed, underruns)
```

### 2. Core Contracts & Key Invariants

- **`SonicPcmTimeStretcher.kt` (`internal`)**:
  - `floatToPcm16SoftLimit(pcm: FloatArray, out: ShortArray)`:
    - Non-finite (`!raw.isFinite()`) → `0`.
    - Pre-gain `HEADROOM_GAIN = 0.891f` (`-1 dBFS`).
    - For `|scaled| <= 0.85f` (`SOFT_KNEE_START`): strictly linear (`scaled`).
    - For `|scaled| > 0.85f`: `sign(scaled) * (0.85f + 0.11f * tanh((|scaled| - 0.85f) / 0.11f))` (`C^1`-continuous at knee, asymptotic ceiling `0.96f` = `±31,457`, leaving `~0.35 dB` extra headroom for WSOLA overlap-add).
  - `SonicPcmTimeStretcher(sampleRate: Int)` (**instantiated locally per utterance inside each `writerJob` — zero shared mutable state across writers or threads**):
    - Annotated `@OptIn(UnstableApi::class)`, wraps `androidx.media3.common.audio.SonicAudioProcessor`.
    - Tracks `configured: Boolean`, `activeSpeed: Float`, `activePitch: Float`, `bypassMode: Boolean`, plus reusable direct native-order `inByteBuf: ByteBuffer` and reusable chunk accumulator `outputBuffer: ShortArray` (exposed via `val outputShorts: ShortArray`; no intermediate `drainScratch` needed).
    - `isBypass(speed, pitch)`: `abs(speed - 1.0f) < 0.005f && abs(pitch - 1.0f) < 0.005f`.
    - `configureAndDrain(speed, pitch): Int`:
      - Clamps `clampedSpeed` / `clampedPitch` to `[0.5f, 2.0f]`.
      - **Idempotent early-return**: if `configured && abs(clampedSpeed - activeSpeed) < 0.005f && abs(clampedPitch - activePitch) < 0.005f`, returns `0` immediately (**NEVER flushes Sonic between chunks**, preserving WSOLA overlap state across all 4–10 frame flushes).
      - Otherwise, if `configured && !bypassMode`, first calls `drainEndOfStreamInternal()` (single `queueEndOfStream()` + bounded drain into `outputBuffer`) capturing `val drainedCount` so buffered syllables finish cleanly.
      - Updates `activeSpeed = clampedSpeed`, `activePitch = clampedPitch`, `configured = true`.
      - If `isBypass(clampedSpeed, clampedPitch)`: calls `sonic.reset()`, sets `bypassMode = true`.
      - Else: calls `sonic.setSpeed(clampedSpeed)`, `sonic.setPitch(clampedPitch)`, `sonic.configure(AudioProcessor.AudioFormat(sampleRate, 1, C.ENCODING_PCM_16BIT))`, `sonic.flush(AudioProcessor.StreamMetadata.DEFAULT)`, and sets `bypassMode = !sonic.isActive()`.
      - Returns `drainedCount` — i.e., the non-zero drained tail count whenever transitioning **from an active Sonic configuration** (including active `1.4x` → bypass `1.0x/1.0x`), and `0` only when *previously* unconfigured or *previously* in bypass.
    - `process(shorts: ShortArray, length: Int = shorts.size): Pair<ShortArray, Int>`:
      - When `bypassMode`: returns `shorts to length` directly with zero copy.
      - When active: ensures `inByteBuf` capacity `>= length * Short.SIZE_BYTES`, writes via `inByteBuf.clear(); inByteBuf.asShortBuffer().put(shorts, 0, length)` and **explicitly sets `inByteBuf.position(0); inByteBuf.limit(length * Short.SIZE_BYTES)`** (never `flip()`, since `asShortBuffer().put()` does not advance `inByteBuf.position()`), then loops `while (inByteBuf.hasRemaining())` feeding `sonic.queueInput(inByteBuf)` and reading `sonic.getOutput()` directly into `outputBuffer` via `out.order(ByteOrder.nativeOrder()).asShortBuffer().get(outputBuffer, outLen, outShorts)` + `out.position(out.limit())`, returning `outputBuffer to outLen`.
    - `drainEndOfStream(): Int`:
      - If `!configured || bypassMode`: sets `configured = false; bypassMode = true`, returns `0`.
      - Invokes `sonic.queueEndOfStream()` **strictly once**, polls `sonic.getOutput()` in a bounded loop (`MAX_EOS_DRAIN_ITERS = 256`, breaking on `sonic.isEnded()` or 2 consecutive empty outputs), reads directly into `outputBuffer`, calls `sonic.reset()`, sets `configured = false; bypassMode = true`, and returns total drained shorts in `outputBuffer`.
    - `reset()`: calls `sonic.reset()`, sets `configured = false; bypassMode = true`.
- **`AudioTrackStreamPlayer.kt` & `AndroidAudioTrackAdapter`**:
  - `AudioTrackAdapter`: uses `writeBlocking(pcm: ShortArray, offset: Int, size: Int): Int`, removes `setPlaybackParams`, adds `fun getUnderrunCount(): Int = 0`.
  - `AndroidAudioTrackAdapter`: `AudioFormat.ENCODING_PCM_16BIT`, `bufferBytes = maxOf(minBufBytes * 4, sampleRate * Short.SIZE_BYTES * 2)` (`192 KB` = `96,000` frames = `2.0s`); declares `private val track: AudioTrack` **strictly BEFORE** `override val bufferSizeInFrames: Int = track.bufferSizeInFrames.takeIf { it > 0 } ?: (bufferBytes / Short.SIZE_BYTES)` so Kotlin property initialization order compiles cleanly before `init { setStartThresholdInFrames(minOf(minBufFrames, 4_800)) }`; `getUnderrunCount()` wraps `track.underrunCount` (API 24+, safe on `minSdk 26`). NEVER calls `track.playbackParams`.
  - `IAudioStreamPlayer`: adds default method `fun getUnderrunCount(): Int = 0` (zero breakage to test fakes).
  - **Per-Utterance `UtteranceSession` & Strictly Non-Nested Leaf Locks (Zero Player-Wide `headLock` or `writerJob`)**:
    - All locks are **strictly non-nested leaf locks** (NEVER acquired together, NEVER held across `writeBlocking`, `getPlaybackHeadPosition()`, or any suspending call):
      1. Lock-free atomic pin `enterTrackUse()` / `exitTrackUse()` (`activeTrackOps`/`releaseRequested`/`trackReleased`).
      2. Leaf lock `trackStateLock`: serializes ONLY `playbackGeneration` bump, `currentSession` swap, and non-blocking `AudioTrack` transport calls (`play()` vs `pause(); flush()`).
      3. Leaf lock `session.accountingLock`: protects ONLY per-session `isClosed`, `writerJob: Job?`, `eosDeferred: CompletableDeferred<Long>?`, `lastRawHeadUnsigned: Long`, `monotonicPlayedFrames: Long`, `inputFramesEnqueued: Long`, `inputFramesProcessed: Long`, `speechOutputFramesPending: Long`, and `speechOutputFramesWritten: Long`.
    - `UtteranceSession(generation, channel)` lifecycle & methods:
      - `attachWriterJob(job: Job)`: under `accountingLock`, if `isClosed` marks cancel-immediately and calls `job.cancel()` outside lock; otherwise stores `writerJob = job`. Eliminates concurrent `startUtterance()` overwrite races on a shared `writerJob` field.
      - `close()`: under `accountingLock` sets `isClosed = true`, extracts and nulls `eosDeferred` and `writerJob`; outside lock calls `channel.close()`, `pendingJob?.cancel()`, and `pendingEos?.cancel()`.
      - `startUtterance(scope, speed, pitch)`: updates `@Volatile requestedSpeed/requestedPitch`; pins `enterTrackUse()`; under `trackStateLock`: if `releaseRequested.get()` returns; increments `val gen = playbackGeneration.incrementAndGet()`; captures `prevSession = currentSession`; if `prevSession != null` executes `active.pause(); active.flush()` **strictly BEFORE** publishing `currentSession = newSession` and releasing `trackStateLock`; exits `trackStateLock` and `exitTrackUse()`; calls `prevSession?.close()`; launches `val job = scope.launch(writerDispatcher) { ... }` (owning fresh local `SonicPcmTimeStretcher(sampleRate)` with `finally { try { stretcher.reset() } finally { newSession.close() } }`) and registers it via `newSession.attachWriterJob(job)`.
      - `stopImmediate()`: pins `enterTrackUse()` (nullable if already releasing); under `trackStateLock`: increments `playbackGeneration`, captures `prevSession = currentSession`, sets `currentSession = null`, and executes `active.pause(); active.flush()` **strictly BEFORE releasing `trackStateLock`** (when `active != null`); exits `trackStateLock` and `exitTrackUse()`; calls `prevSession?.close()` (cancelling `prevSession`'s `writerJob` & `eosDeferred`; NEVER touches Sonic).
      - `release()`: pins `activeTrackOps.incrementAndGet()`, claims `releaseRequested.compareAndSet(false, true)`, under `trackStateLock` increments `playbackGeneration`, captures `prevSession = currentSession`, sets `currentSession = null`, executes `track.pause(); track.flush()` **strictly BEFORE releasing `trackStateLock`**; outside lock calls `prevSession?.close()`; executes `finally { exitTrackUse() }`.
      - `startTrackIfNeeded(expectedGen: Long): Boolean`: pins `enterTrackUse()`; under `trackStateLock` checks `if (expectedGen != playbackGeneration.get() || releaseRequested.get()) return false`, calls `active.play()`, returns `true`; exits in `finally { exitTrackUse() }`.
  - **Session-Scoped Head Tracking & Zero-Double-Count Lead Accounting**:
    - `readMonotonicPlayedFrames(session: UtteranceSession): Long`:
      1. Fast bail: if `session.isClosed || session.generation != playbackGeneration.get()` returns `0L`.
      2. Outside any lock, pins `enterTrackUse()`, reads `rawUnsigned = active.getPlaybackHeadPosition().toLong() and 0xFFFF_FFFFL`, releases `exitTrackUse()` (returning `session.snapshotMonotonicPlayedFrames()` if `enterTrackUse() == null`).
      3. Inside `synchronized(session.accountingLock)`: re-checks `if (session.isClosed || session.generation != playbackGeneration.get()) return session.monotonicPlayedFrames`, applies unsigned 32-bit wrap-safe delta (`WRAP_THRESHOLD`) to `session.lastRawHeadUnsigned` and `session.monotonicPlayedFrames`, and returns `session.monotonicPlayedFrames`. Because `session2` is only published after `active.flush()` completes inside `trackStateLock` and `session1` is an isolated instance, a stale pre-flush `getPlaybackHeadPosition()` read from Utterance 1 can **never** poison Utterance 2.
    - `enqueuePcm(pcm)`: captures `session = currentSession ?: return`, soft-limits into `ShortArray`, calls `if (!session.tryReserveInput(shorts.size.toLong())) return` (incrementing `inputFramesEnqueued` BEFORE `channel.send`), sends `AudioCommand.Pcm(session.generation, shorts)`, and rolls back `inputFramesEnqueued` in `catch (_: ClosedSendChannelException)` and `catch (e: CancellationException) { rollback; throw e }`.
    - Writer on `AudioCommand.Pcm`: runs `stretcher.configureAndDrain(requestedSpeed, requestedPitch)` (if `drained > 0`, calls `session.addPendingOutput(drained.toLong())` and enqueues `stretcher.outputShorts.copyOf(drained)` into `preRollQueue` if `!trackStarted`, or writes directly if `trackStarted`); runs `stretcher.process(cmd.samples)` yielding `(buf, outLen)`; atomically under `session.accountingLock`: `inputFramesProcessed += cmd.samples.size; speechOutputFramesPending += outLen`; if `outLen > 0`: while `!trackStarted`, appends an owned `ShortArray` (`buf.copyOf(outLen)` when `buf === stretcher.outputShorts` or `outLen != buf.size`, else `cmd.samples` directly in bypass) to writer-local `preRollQueue`, increments `preRollFrames += outLen`, and once `preRollFrames >= effectivePreRollFrames`, calls `flushPreRollAndStart(session)`; when `trackStarted == true`, writes `(buf, outLen)` directly via `writeSpeechShortsToTrack(session, buf, outLen)` updating `speechOutputFramesPending -= written; speechOutputFramesWritten += written` on each `writeBlocking` return `> 0` (releasing any unwritten remainder in `finally` on abort/error).
    - `bufferedLeadSeconds(speed)`: captures `session = currentSession ?: return 0f`; checks `if (session.isClosed || session.generation != playbackGeneration.get()) return 0f`; reads `rawUnsigned` outside any lock via `enterTrackUse()`/`exitTrackUse()`; then in **one single `synchronized(session.accountingLock)` block**, re-checks `if (session.isClosed || session.generation != playbackGeneration.get()) return 0f`, updates `session.lastRawHeadUnsigned`/`session.monotonicPlayedFrames`, and computes:
      `((speechOutputFramesWritten + speechOutputFramesPending - monotonicPlayedFrames).coerceAtLeast(0L) / sampleRate.toFloat()) + ((inputFramesEnqueued - inputFramesProcessed).coerceAtLeast(0L) / (sampleRate.toFloat() * safeSpeed))`.
  - **Writer-Local Kotlin Pre-Roll (`preRollQueue`) & Empty-Safe `EndOfStream` Drain**:
    - `internal fun preRollFramesForSpeed(speed: Float, sampleRate: Int, bufferSizeInFrames: Int): Int`:
      - `requested = if (speed > 1.15f) (sampleRate * 0.45f).toInt() else (sampleRate * 0.32f).toInt()` (`21,600` vs `15,360` frames @ 48 kHz), clamped to `minOf(requested, (bufferSizeInFrames / 2).coerceAtLeast(1))`.
      - `flushPreRollAndStart(session)`: invokes `trackStarted = startTrackIfNeeded(session.generation)` (`active.play()` under `trackStateLock`, transitioning native `AudioTrack` to `STATE_ACTIVE` with blocking `kForever` writes enabled) **strictly BEFORE** calling `writeBlocking()`. If `!trackStarted`, aborts immediately (writer `finally` releases remaining `preRollFrames` cleanly). Otherwise pops each `chunk` from `preRollQueue`, decrements `preRollFrames -= chunk.size`, and writes via `writeSpeechShortsToTrack(session, chunk, chunk.size)` in a single `< 1 ms` burst (immediately crossing `startThresholdInFrames = 4,800`), breaking early if `session.isClosed || session.generation != playbackGeneration.get() || releaseRequested.get()`.
      - Writer `finally` (before `stretcher.reset()` and `session.close()`): if `preRollFrames > 0L`, calls `session.releaseUnwrittenOutput(preRollFrames)` and resets `preRollFrames = 0L`, then calls `preRollQueue.clear()` — guaranteeing pre-roll abort/skip leaves **zero** writes in `AudioTrack` and zero stuck pending frames.
    - `finishUtteranceAndAwaitDrain(speed)`: captures `session = currentSession ?: return`; if `!session.hasEnqueuedInput()` returns immediately; creates `eosDeferred = CompletableDeferred<Long>()`, calls `if (!session.tryRegisterEos(eosDeferred)) return` **before** `session.channel.send(AudioCommand.EndOfStream(session.generation, eosDeferred))` (cancelling `eosDeferred` on `ClosedSendChannelException` / `CancellationException`); awaits `eosDeferred.await()`, catching `CancellationException` and calling `currentCoroutineContext().ensureActive()` (rethrows caller cancellation, returns cleanly on `session.close()`); if `targetSpeechFrames <= 0L` returns immediately; else polls `readMonotonicPlayedFrames(session) >= targetSpeechFrames` at native `1.0x` (`expectedRemainingMs = (initialRemainingFrames * 1_000L) / sampleRate`) breaking cleanly if `session.isClosed || session.generation != playbackGeneration.get() || releaseRequested.get()`, with `hardDeadlineMs` and `1_500L` ms no-progress watchdog.
    - Inside writer `AudioCommand.EndOfStream`: drains `stretcher.drainEndOfStream()` once (if `drained > 0`, calls `session.addPendingOutput(drained.toLong())` and appends `stretcher.outputShorts.copyOf(drained)` to `preRollQueue` with `preRollFrames += drained` when `!trackStarted`, or writes directly when `trackStarted`); **guards `if (preRollQueue.isEmpty() && session.snapshotSpeechWritten() <= 0L) { session.completeEos(0L); continue }`** (never calling `play()` or writing on an empty utterance); if `!trackStarted`, calls `flushPreRollAndStart(session)` (`active.play()` strictly before draining `preRollQueue`); captures `targetSpeechFrames = session.snapshotSpeechWritten()`, guards `if (targetSpeechFrames <= 0L) { session.completeEos(0L); continue }`; if `trackStarted && targetSpeechFrames in 1L until track.bufferSizeInFrames.toLong()` writes `(track.bufferSizeInFrames - targetSpeechFrames)` zeros in `4,096`-short slices using reusable `ZERO_PAD_CHUNK = ShortArray(4_096)` (never inflating `speechOutputFramesWritten`); completes `session.completeEos(targetSpeechFrames)`.
- **`IVieNeuSynthesizer` & `VieNeuOnnxSynthesizer.kt`**:
  - Keeps existing 5-arg `synthesizeStream(...)` overload; adds unambiguous 7-arg overload (no defaults on `playbackSpeed` & `bufferedLeadSecondsProvider`):
    ```kotlin
    suspend fun synthesizeStream(
        phonemes: String,
        voice: VieNeuLoadedVoice,
        maxNewFrames: Int = 300,
        chunkFrames: Int = 25,
        playbackSpeed: Float,
        bufferedLeadSecondsProvider: (() -> Float)?,
        onAudioChunk: suspend (FloatArray) -> Unit,
    )
    ```
  - `internal fun computeTargetFlushFrames(hasEmitted: Boolean, bufferedLeadSec: Float, playbackSpeed: Float, chunkCap: Int): Int`:
    - Lead-in (`!hasEmitted`): `minOf(cap, if (safeSpeed > 1.15f) 6 else 4)`.
    - Steady-state (`hasEmitted`): `streamCap = minOf(cap, 10)`; `< 0.40f -> minOf(streamCap, 4)`, `< 0.85f -> minOf(streamCap, 6)`, `< 1.50f -> minOf(streamCap, 8)`, else `streamCap`.
    - When `bufferedLeadSecondsProvider == null`, computes speed-scaled fallback lead `(emittedSamples.toDouble() / (cfg.audioSampleRate.toDouble() * safeSpeed) - elapsedSec).toFloat().coerceAtLeast(0f)`.
  - `internal fun computeAcousticIntraOpThreads(effectiveThreads: Int): Int = minOf(effectiveThreads.coerceAtLeast(1), 2)`.
  - `internal class ReusableKvSlot`: direct native-order `FloatBuffer` with overflow-safe `Long` geometric growth capped at **`Int.MAX_VALUE / Float.SIZE_BYTES`** (`536,870,911` floats), `copyFrom(src, shape, minCapacityElements)` calling `clear()` → `put(dup)` → `flip()` (`position(0)`, `limit(elemCount)`, `remaining() == elemCount`). Allocated per `synthesizeStream` call (ping-pong banks A/B for 12-layer backbone KV and 1-layer local KV, plus reusable fixed direct buffers for `initTok`, `stepTok`, `stepEmbed`, `pos1`, `pos2`, `emptyBuf`).
- **`MossStreamingCodec.kt`**:
  - Reuse direct native-order `codesBuf: IntBuffer` (growing via `Long`-safe math capped at **`Int.MAX_VALUE / Int.SIZE_BYTES`**, `clear()` → populate → `flip()` so `position = 0, limit = k * numQuantizers`) and fixed 1-int `lengthsBuf: IntBuffer`.
- **`VieNeuSampler.kt`**:
  - Unroll `matVecTranspose` with 4 independent float accumulators (`acc0..acc3`) + scalar tail.
  - Add `internal fun countsFor(codebook: Int): IntArray` on `RepetitionHistory`, `class SamplerScratch(initialVocabSize: Int, initialTopK: Int)` with `ensureCapacity(vocabSize, k)` lazy growth (handling `topK <= 0 || topK >= vSize` where `k = vSize`), `VieNeuSampler.sampleWithCounts(...)` resetting `topVal[0 until k]` to `Float.NEGATIVE_INFINITY` and bounding greedy `argmax(work, vSize)` strictly to `0 until vSize`, and zero-alloc `embedRowInto(row: IntArray, ..., out: FloatArray)` for single-row `stepEmbed`.

## Technical Plan

### Declared File Changes

- `[NEW]` `app/src/main/java/com/personal/apptruyen/tts/vieneu/SonicPcmTimeStretcher.kt`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/tts/vieneu/AudioTrackStreamPlayer.kt`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/tts/vieneu/VieNeuTtsBackend.kt`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/tts/vieneu/VieNeuOnnxSynthesizer.kt`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/tts/vieneu/VieNeuSampler.kt`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/tts/vieneu/MossStreamingCodec.kt`
- `[MODIFY]` `app/src/test/java/com/personal/apptruyen/tts/vieneu/AudioTrackStreamPlayerTest.kt`
- `[MODIFY]` `app/src/test/java/com/personal/apptruyen/tts/vieneu/VieNeuTtsBackendTest.kt`
- `[MODIFY]` `app/src/test/java/com/personal/apptruyen/tts/vieneu/VieNeuSamplerTest.kt`
- `[NEW]` `app/src/test/java/com/personal/apptruyen/tts/vieneu/VieNeuOnnxSynthesizerFlushTest.kt`
- `[MODIFY]` `docs/architecture.md`
- `[MODIFY]` `docs/lessons-learned.md`
- `[MODIFY]` `docs/changelog.md`
- `[MODIFY]` `docs/plans/README.md`

### Steps

- [ ] **Step 1 — In-Process Sonic Time-Stretcher & Soft-Knee Limiter (`SonicPcmTimeStretcher.kt`)**:
  - Implement `floatToPcm16SoftLimit(pcm: FloatArray, out: ShortArray)` (`-1 dBFS` pre-gain `0.891f`, `C^1` tanh soft-knee above `0.85f` ceiling `0.96f`, `isFinite()` guard).
  - Implement `SonicPcmTimeStretcher(sampleRate)` wrapping `androidx.media3.common.audio.SonicAudioProcessor` (`@OptIn(UnstableApi::class)`): `1.0x/1.0x` bypass (`< 0.005f`), idempotent `configureAndDrain(speed, pitch)` early-returning `0` when `configured && |Δspeed| < 0.005f && |Δpitch| < 0.005f` and returning the non-zero drained tail whenever transitioning from active Sonic (including active → bypass), explicit `inByteBuf.position(0); inByteBuf.limit(length * Short.SIZE_BYTES)` after `asShortBuffer().put(...)` (never `flip()`), direct `out.asShortBuffer().get(outputBuffer, outLen, outShorts)` into `outputBuffer`, and single-call `queueEndOfStream()` + bounded drain loop (`MAX_EOS_DRAIN_ITERS = 256`).
  - Run Tier 1 check `.\gradlew.bat compileDebugKotlin` to verify exact `SonicAudioProcessor` / `AudioProcessor.StreamMetadata.DEFAULT` bytecode signatures in `media3-common:1.11.1`.
- [ ] **Step 2 — 2.0s `PCM_16BIT` `AudioTrackStreamPlayer`, Per-Utterance `UtteranceSession`, Pre-Roll & Accurate Drain (`AudioTrackStreamPlayer.kt`)**:
  - Migrate `AudioTrackAdapter` & `AndroidAudioTrackAdapter` to `ENCODING_PCM_16BIT` (`ShortArray`), `2.0s` buffer (`maxOf(minBufBytes * 4, sampleRate * Short.SIZE_BYTES * 2)` = `96,000` frames / `192 KB`), declaring `private val track: AudioTrack` before `override val bufferSizeInFrames: Int = track.bufferSizeInFrames.takeIf { it > 0 } ?: (bufferBytes / Short.SIZE_BYTES)`, removing `setPlaybackParams`, and adding `getUnderrunCount()`.
  - Add default `fun getUnderrunCount(): Int = 0` to `IAudioStreamPlayer`.
  - Implement per-utterance `UtteranceSession` (owning `isClosed`, `writerJob` via `attachWriterJob`, `eosDeferred`, `lastRawHeadUnsigned`, `monotonicPlayedFrames`, `inputFramesEnqueued`, `inputFramesProcessed`, `speechOutputFramesPending`, `speechOutputFramesWritten` under leaf `accountingLock` — eliminating player-wide `headLock` and `writerJob`), writer-local `SonicPcmTimeStretcher(sampleRate)` + writer-local `preRollQueue: ArrayDeque<ShortArray>` (`finally`: release remaining `preRollFrames` from `speechOutputFramesPending` & clear `preRollQueue` before `stretcher.reset()` and `session.close()`), strictly non-nested leaf `trackStateLock` executing `active.pause(); active.flush()` before releasing lock or publishing a new session, session-scoped `readMonotonicPlayedFrames(session)` & atomic `bufferedLeadSeconds(speed)`, speed-aware Kotlin pre-roll (`preRollFramesForSpeed`, capped `<= bufferSizeInFrames / 2`, calling `startTrackIfNeeded` strictly before the first `writeBlocking()`), empty-safe `EndOfStream` (`preRollQueue.isEmpty() && snapshotSpeechWritten() <= 0L` guard before `flushPreRollAndStart` and `targetSpeechFrames <= 0L` guard before reusable `4,096`-short zero-padding), native `1.0x` drain polling, and debug underrun telemetry.
  - Preserve pinned atomic refcount `activeTrackOps`/`releaseRequested`/`trackReleased`, non-blocking idempotent `release()`, `stopImmediate()` (never touching Sonic), and unsigned 32-bit wrap-around guard.
- [ ] **Step 3 — Sampler & Codec Zero-Allocation Optimizations (`VieNeuSampler.kt`, `MossStreamingCodec.kt`)**:
  - Unroll `VieNeuSampler.matVecTranspose` with 4 independent accumulators (`acc0..acc3`) + scalar tail.
  - Add `RepetitionHistory.countsFor(codebook)`, `SamplerScratch` (with lazy `ensureCapacity(vocabSize, k)`), `VieNeuSampler.sampleWithCounts(...)` (resetting `topVal[0 until k]` and bounding greedy `argmax(work, vSize)` to `0 until vSize`), and `VieNeuSampler.embedRowInto(...)` while keeping existing `sample(...)`, `activeTokens(...)`, and `embedRows(...)` untouched.
  - Reuse direct `codesBuf` (`Long`-safe growth capped at `Int.MAX_VALUE / Int.SIZE_BYTES`, `clear()` → write → `flip()`) and `lengthsBuf` in `MossStreamingCodec.decodeFrames`.
- [ ] **Step 4 — Speed-Aware Flush Cadence, Ping-Pong KV Buffers, Dedicated `sessAc` Options & Backend Wiring (`VieNeuOnnxSynthesizer.kt`, `VieNeuTtsBackend.kt`)**:
  - Add unambiguous 7-arg `synthesizeStream` overload on `IVieNeuSynthesizer` (retaining 5-arg overload with speed-scaled fallback lead).
  - Add `computeTargetFlushFrames(...)` (lead-in `4`/`6`, steady-state `minOf(streamCap, 4/6/8/10)`, never 25) and `computeAcousticIntraOpThreads(...)` (`minOf(effectiveThreads, 2)`), creating dedicated `acousticOptions` for `sessAc` closed independently in `finally`.
  - Replace ~90/frame direct-buffer allocations with per-stream `ReusableKvSlot` ping-pong pools (backbone 12L + local 1L, `Long`-safe growth capped at `Int.MAX_VALUE / Float.SIZE_BYTES`) and reusable input direct buffers, plus `SamplerScratch` + `sampleWithCounts` + `embedRowInto`, and emit concise `Timber.d` stage/RTF telemetry.
  - In `VieNeuTtsBackend.kt`, bump `MAX_BUFFERED_LEAD_SECONDS` to `3.5f`, call the 7-arg `synthesizeStream(..., playbackSpeed = speed, bufferedLeadSecondsProvider = { audioPlayer.bufferedLeadSeconds(speed) }, ...)`, and log utterance telemetry (`wallMs`, `speed`, `pitch`, `underruns`).
- [ ] **Step 5 — Unit Tests, Docs Sync & Full Tier 2 Verification**:
  - Update `AudioTrackStreamPlayerTest.kt`, `VieNeuTtsBackendTest.kt`, `VieNeuSamplerTest.kt`, and add `VieNeuOnnxSynthesizerFlushTest.kt` covering all 10 Test Contract cases (`TC-01`–`TC-10`).
  - Update `docs/architecture.md`, `docs/lessons-learned.md` (`/post-fix` entry), `docs/changelog.md`, and `docs/plans/README.md`.
  - Run full Tier 2 verification (`ktlintCheck`, `:app:lint`, `testDebugUnitTest`, `assembleDebug`, and `node --test .agents/scripts/*.test.js; node scripts/verify-docs.mjs`).

## Risks → Technical Controls

| Risk | Severity | Technical Control |
| :--- | :---: | :--- |
| Cross-utterance `playbackHeadPosition` poisoning, overlapping `writerJob` / `stopImmediate()` Sonic mutation, ghost-frame pollution, stale `play()`, or `EndOfStream` hang | High | Move `lastRawHeadUnsigned`, `monotonicPlayedFrames`, and `writerJob` (`attachWriterJob`) into per-utterance `UtteranceSession` (eliminating player-wide `headLock`/`writerJob`); instantiate `SonicPcmTimeStretcher` locally per `writerJob`; execute `active.pause(); active.flush()` inside leaf `trackStateLock` strictly **before** releasing lock or publishing a new session; re-check `!session.isClosed && session.generation == playbackGeneration.get()` inside leaf `session.accountingLock` in `readMonotonicPlayedFrames(session)` and `bufferedLeadSeconds(speed)` (`TC-06`). |
| Double-counting in-flight chunks in `bufferedLeadSeconds(speed)` during sliced writes or `WRITE_BLOCKING` stalls | High | Track `speechOutputFramesPending` alongside `inputFramesEnqueued`, `inputFramesProcessed`, and `speechOutputFramesWritten` under `UtteranceSession.accountingLock`; reserve `inputFramesEnqueued` before `channel.send` (rollback on error); atomically shift `input -> pending` after Sonic and `pending -> written` per `writeBlocking` (`TC-05`, `TC-06`). |
| `SonicAudioProcessor.flush()` called per chunk destroys WSOLA overlap, active→bypass drops tail, `inByteBuf.flip()` zeroes limit, or repeated `queueEndOfStream()` at `pitch < 1.0f` hangs (Media3 #3623) | High | `SonicPcmTimeStretcher.configureAndDrain` idempotently early-returns `0` on unchanged params and returns the drained tail count on every active→active and active→bypass transition; `process` sets explicit `inByteBuf.position(0); limit(length * Short.SIZE_BYTES)` (never `flip()`); `drainEndOfStream` calls `queueEndOfStream()` **strictly once** with bounded drain (`MAX_EOS_DRAIN_ITERS = 256`) (`TC-01`, `TC-02`, `TC-05`). |
| Writing to a reused `AudioTrack` in native `STATE_FLUSHED` leaks ghost audio on pre-roll skip, triggers `kNonBlocking` `WOULD_BLOCK` chunk-1 drops, or empty utterance fires `active.play()` | High | Buffer pre-roll in writer-local Kotlin `preRollQueue: ArrayDeque<ShortArray>` (`~30–43 KB`, owned copies) with **zero `AudioTrack.writeBlocking()` calls while stopped/`STATE_FLUSHED`**; call `startTrackIfNeeded` (`active.play()`) strictly **before** bursting `preRollQueue` (or on non-empty `EndOfStream`); release remaining `preRollFrames` in writer `finally`; guard empty `EndOfStream` (`preRollQueue.isEmpty() && snapshotSpeechWritten() <= 0L`) before `play()` and `targetSpeechFrames <= 0L` before `4,096`-short zero-padding (`TC-04`). |
| `OnnxTensor.createTensor` throws `OrtException` when reusing a direct buffer whose `capacity() > elemCount`, or byte-size multiplication overflows `Int` | High | `ReusableKvSlot.copyFrom` and `MossStreamingCodec.codesBuf` grow via `Long` math capped at `Int.MAX_VALUE / Float.SIZE_BYTES` and `Int.MAX_VALUE / Int.SIZE_BYTES` respectively, and always call `clear()` → write `elemCount` items → `flip()`, guaranteeing `position() == 0 && limit() == elemCount && remaining() == elemCount && isDirect && nativeOrder` (`TC-08`). |
| `SamplerScratch` overflows when `topK <= 0 || topK >= vSize`, or greedy `argmax` scans stale tail slots | Medium | `SamplerScratch.ensureCapacity(vSize, k)` lazily grows buffers, resets `topVal[0 until k]` to `Float.NEGATIVE_INFINITY`, and bounds `argmax(work, vSize)` strictly to `0 until vSize` (`TC-09`). |
| `AudioTrackStreamPlayer` refcount regression (`release()` during `WRITE_BLOCKING` causing native crash / Main-thread block) | High | Retain pinned linearizable atomic refcount (`activeTrackOps`/`releaseRequested`/`trackReleased`) with strictly non-nested leaf locks (`trackStateLock` and `session.accountingLock` never acquired together; `session.close()` outside `trackStateLock`) (`TC-06`). |
| `IVieNeuSynthesizer.synthesizeStream` overload ambiguity or broken MockK stubs in `VieNeuTtsBackendTest` | Medium | Keep 5-arg overload untouched (with speed-scaled fallback lead) and omit defaults on `playbackSpeed` & `bufferedLeadSecondsProvider` in 7-arg overload; update `VieNeuTtsBackendTest` to stub 7-arg and assert live wiring (`TC-10`). |

## Verification Plan

- **Unit Tests**:
  - `app/src/test/java/com/personal/apptruyen/tts/vieneu/AudioTrackStreamPlayerTest.kt` (`TC-01`–`TC-06`)
  - `app/src/test/java/com/personal/apptruyen/tts/vieneu/VieNeuOnnxSynthesizerFlushTest.kt` (`TC-07`–`TC-08`)
  - `app/src/test/java/com/personal/apptruyen/tts/vieneu/VieNeuSamplerTest.kt` (`TC-09`)
  - `app/src/test/java/com/personal/apptruyen/tts/vieneu/VieNeuTtsBackendTest.kt` (`TC-10`)
- **Tier 1 Command (after each edit cluster)**:
  - `.\gradlew.bat compileDebugKotlin`
- **Tier 2 Commands (mandatory before completion — PowerShell 5.1 `;` chaining)**:
  - `.\gradlew.bat ktlintCheck; .\gradlew.bat :app:lint; .\gradlew.bat testDebugUnitTest; .\gradlew.bat assembleDebug`
  - `node --test .agents/scripts/*.test.js; node scripts/verify-docs.mjs`
- **Wiring Probes & Negative Probes**:
  - **Wiring Probe 1 (Real Sonic + Zero Hardware `PlaybackParams`)**: `AudioTrackStreamPlayerTest` exercises real `SonicPcmTimeStretcher` (`SonicAudioProcessor`) at `1.4x` inside `AudioTrackStreamPlayer`, asserting compressed `ShortArray` frame count (`~input / 1.4`) reaches `AudioTrackAdapter.writeBlocking` and confirming `AudioTrackAdapter` has zero `setPlaybackParams` calls.
  - **Wiring Probe 2 (Live Buffer Lead Feedback + Pacing)**: `VieNeuTtsBackendTest` starts `simulatedLeadSeconds = 6.0f, leadDecayStep = 2.0f`, invokes the captured `bufferedLeadSecondsProvider` lambda passed to `synthesizer.synthesizeStream(...)` (`6.0 -> 4.0`, verifying `speed = 1.4f`), then enters `onAudioChunk` (`4.0 > 3.5 -> suspends -> 2.0 <= 3.5`), proving both live wiring and pacing suspension (`bufferedLeadCallCount >= 3`).
  - **Negative Probe 1 (Pitch `< 1.0f` EOS Hang Guard)**: `AudioTrackStreamPlayerTest` runs `SonicPcmTimeStretcher` at `speed = 1.4f, pitch = 0.5f` and `0.75f` through `drainEndOfStream` and asserts finite completion within bounded iterations without runaway padding.
  - **Negative Probe 2 (Clipping / Non-Finite Guard)**: `floatToPcm16SoftLimit` fed `Float.NaN`, `Float.POSITIVE_INFINITY`, `Float.NEGATIVE_INFINITY`, `+3.0f`, `-3.0f` returns `0` for non-finite values and strictly bounded `[-31_458, +31_458]` shorts with zero sign flip/wrap.
  - **Negative Probe 3 (No 25-Frame Flush Stalls & Empty-Utterance Guard)**: `computeTargetFlushFrames(hasEmitted = true, bufferedLeadSec = 10.0f, playbackSpeed = 1.4f, chunkCap = 25)` returns `10` (never `25`); `finishUtteranceAndAwaitDrain` after `startUtterance` with 0 enqueued PCM never calls `track.play()` or writes zero-pad shorts.

## Test Contract

| # | Behavior | Input | Expected Outcome / Vietnamese Error |
| :--- | :--- | :--- | :--- |
| TC-01 | In-process Sonic time-stretching compresses/expands speech accurately across `0.5x–2.0x`, maintains multi-chunk WSOLA continuity without per-chunk flushes, and bypasses cleanly at `1.0x` | 48 kHz mono 440 Hz sine wave (`48,000` samples = `1.0s`, amp `0.7f`) fed both single-shot and across 4 consecutive `12,000`-sample chunks through `SonicPcmTimeStretcher` (calling `configureAndDrain` before each chunk) at `1.4x`, `0.5x`, `2.0x`, and `1.0x` | At `1.4x`, total output length is within `34,286 ± 10%` frames and repeated `configureAndDrain(1.4f, 1.0f)` returns `0` (idempotent, no intermediate flush/zero drop); at `0.5x`, `~96,000 ± 10%`; at `2.0x`, `~24,000 ± 10%`; at `1.0x / 1.0x`, exact `48,000` frames bypassed bit-identically. |
| TC-02 | Sonic EOS drain terminates deterministically when `pitch < 1.0f` (Media3 #3623 repeated-EOS regression guard) | `24,000` samples processed at `(speed = 1.4f, pitch = 0.5f)` and `(speed = 1.4f, pitch = 0.75f)` followed by `drainEndOfStream` | Completes promptly in finite bounded output (`< 48,000` total output frames), resets cleanly (`configured == false`), and subsequent utterance processes normally. |
| TC-03 | Soft-knee limiter protects against WSOLA clipping and non-finite samples | `floatArrayOf(0f, 0.5f, -0.5f, 1.0f, -1.0f, 3.0f, -3.0f, Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY)` | `0f` & non-finite map to `0`; `±0.5f` scales linearly by `0.891f` (`±14,598 ± 2`); `±1.0f` and `±3.0f` compress monotonically below `±31,458` (`< 0.96 * 32767`) with preserved sign and zero wrap. |
| TC-04 | Writer-local Kotlin pre-roll deferral (`play()` strictly before first `writeBlocking()`), short-utterance start/chunked-pad/drain guarantee, empty-utterance guard, and pre-roll abort isolation | (a) `96,000`-frame adapter at `1.4x`: chunk 1 yields `< 21,600` output frames, chunk 2 crosses `21,600`; (b) short `15,360`-frame input at `1.4x` (`~10,971` output frames `< preRoll`) followed by `finishUtteranceAndAwaitDrain(1.4f)`; (c) `startUtterance` followed immediately by `finishUtteranceAndAwaitDrain(1.4f)` with 0 chunks enqueued; (d) `96,000`-frame adapter at `1.4x`: enqueue chunk 1 (`< 21,600`), then call `stopImmediate()` and start Utterance 2 | (a) After chunk 1, NEITHER `play()` NOR `writeBlocking()` has been called; once chunk 2 crosses `21,600`, `play()` is recorded strictly before the first `writeBlocking()` event; (b) `EndOfStream` calls `play()` strictly before draining `preRollQueue` + writing `4,096`-short chunked zero-pad totaling `96,000` frames (all trailing pad samples `== 0`), and drain finishes at exact speech frames (`~10,971`); (c) empty utterance calls neither `play()` nor `writeBlocking()`; (d) `stopImmediate()` during pre-roll results in `0` `writeBlocking()` calls for Utterance 1, `bufferedLeadSeconds == 0f`, and zero ghost frames on Utterance 2. |
| TC-05 | Dynamic mid-utterance speed & pitch changes (including active→bypass) reconfigure Sonic thread-safely without dropping speech or double-counting lead | Active utterance at `1.0x/1.0x` → `setPlaybackParams(1.4f, 1.0f)` → enqueue chunk → `setPlaybackParams(1.75f, 0.9f)` → enqueue chunk → `setPlaybackParams(1.0f, 1.0f)` → enqueue chunk → `finishUtteranceAndAwaitDrain(1.0f)` | All chunks produce contiguous non-empty PCM16 output (no premature flush on unchanged params; active `1.75x/0.9f` → bypass `1.0x/1.0x` returns and writes drained Sonic tail cleanly), `bufferedLeadSeconds` remains exact/non-negative without double-counting, and `finishUtteranceAndAwaitDrain` drains to exact written speech frame count. |
| TC-06 | Pinned atomic refcount `release()`, exact `bufferedLeadSeconds` under pre-roll/sliced/blocked writes, `stopImmediate()`, concurrent `finishUtteranceAndAwaitDrain` interruption, and stale pre-flush `playbackHeadPosition` isolation | (a) Blocked `writeBlocking` (`24,000`-frame adapter where `effectivePreRoll = 12,000`, enqueuing `16,000` frames at `1.0x` so writer transitions via `play()` into `WRITE_BLOCKING`) + concurrent/duplicate `release()`; (b) `enqueuePcm(48_000)` at `1.0x` checked before/during/after write + `stopImmediate()` + restart utterance; (c) active `finishUtteranceAndAwaitDrain` interrupted concurrently by `stopImmediate()` and separately by overlapping `startUtterance()`; (d) deterministic latch pausing Utterance 1's `bufferedLeadSeconds()` right after `getPlaybackHeadPosition()` returns `120_000` while Main runs `stopImmediate()` + `startUtterance()` for Utterance 2 (`24,000` frames) before resuming Thread 1 | (a) `pause` → `flush` → deferred `release` strictly ordered (`count == 1` each); (b) `bufferedLeadSeconds(1.0f)` stays `1.0f ± 0.01f` (zero double-count), `stopImmediate()` resets lead to `0f` without releasing track and allows subsequent utterances; (c) interrupted `finishUtteranceAndAwaitDrain()` returns promptly (zero hang, zero leaked frames into Utterance 2); (d) Utterance 1's stale `120,000` head sample never inflates Utterance 2's `monotonicPlayedFrames`, Utterance 2's `bufferedLeadSeconds()` stays accurate, and `finishUtteranceAndAwaitDrain()` waits until Utterance 2's head genuinely reaches `24,000`. |
| TC-07 | Speed-aware flush cadence (`computeTargetFlushFrames`) and 1-layer `sessAc` thread cap (`computeAcousticIntraOpThreads`) | Matrix over `hasEmitted ∈ {false, true}`, `speed ∈ {1.0f, 1.15f, 1.4f, 2.0f}`, `lead ∈ {0.0f, 0.39f, 0.40f, 0.84f, 0.85f, 1.49f, 1.50f, 5.0f}`, `chunkCap = 25`; `effectiveThreads ∈ {1, 2, 4, 6}` | Lead-in is `4` at `<= 1.15x` and `6` at `> 1.15x`; steady-state progression is `4 / 6 / 8 / 10` and NEVER returns `25`; `computeAcousticIntraOpThreads` returns `1, 2, 2, 2` respectively. |
| TC-08 | `ReusableKvSlot` buffer pooling maintains exact `OnnxTensor` NIO buffer invariants | Sequence of `copyFrom` with growing sizes (`100 -> 200 -> 400`) then smaller size (`150`) | Reuses same underlying direct `FloatBuffer` when capacity suffices, grows geometrically when needed, and after every call `isDirect == true`, `position() == 0`, `limit() == elemCount`, `remaining() == elemCount`, contents match source exactly. |
| TC-09 | Optimized `VieNeuSampler.matVecTranspose` (4-acc), `embedRowInto`, and zero-alloc `sampleWithCounts` (`SamplerScratch` lazy grow & bounded `argmax`) match reference semantics | Non-multiple-of-4 dimensions (`cols = 1, 3, 7, 768`) for `matVecTranspose`; `embedRowInto` vs `embedRows`; greedy (`temp = 0f`, reused larger `SamplerScratch` with poisoned tail values `>= vSize`) and seeded nucleus (`temp = 0.8f`, `topK = 0` & `topK = 25`, `Random(42)`) across positive/negative penalized logits | `matVecTranspose` matches scalar dot product within `1e-4f`; `embedRowInto` matches `embedRows` within `1e-6f`; `sampleWithCounts` handles `topK = 0` (`k = vSize`), ignores poisoned `>= vSize` tail slots, and returns identical token indices to `VieNeuSampler.sample` + `activeTokens`. |
| TC-10 | `VieNeuTtsBackend` wires live speed + lead provider into synthesizer, paces above `3.5s`, awaits drain before `onDone`, and preserves Vietnamese fallback messages | (a) `setSpeed(1.4f)` + `speak(...)` with `simulatedLeadSeconds = 6.0f` (`leadDecayStep = 2.0f`); (b) missing native G2P | (a) Calls 7-arg `synthesizeStream` with `playbackSpeed = 1.4f`, invokes live `bufferedLeadSecondsProvider` (`6.0 -> 4.0`, confirming `speed = 1.4f`), then suspends in `onAudioChunk` pacing loop (`4.0 > 3.5 -> 2.0 <= 3.5`, `bufferedLeadCallCount >= 3`), drains strictly before `onDone`, and auto-unloads after 180s idle; (b) triggers system fallback with Vietnamese message containing `"sea-g2p"`. |

## Audit History

<!-- Reviewer appends "### Audit Run N" below. Do not edit sections above. -->

### Audit Run 1

- **Reviewer**: @reviewer ([REVIEWER_MODEL: inherit]) — Primary Pass
- **Date**: 2026-12-09
- **Verify Plan**: `CRITIC_REQUIRED yes` (`.agents/scripts/plan-scope.js:15-16` matches `TtsService` referenced at Plan `:31,:44,:47`); `PLAN_VERIFIED OK` (caller-reported output; structure independently verified against `scripts/verify-plan.mjs:9-41`)
- **Verdict**: `[CHANGES_REQUESTED]`

#### Prior Findings Verification
None (initial Audit Run 1).

#### Fresh Findings

1. **`[BLOCKER]` Cross-Utterance Concurrency, Ownership Contradiction & `EndOfStream` Hang Hazard in `AudioTrackStreamPlayer`**
   - **Evidence**:
     - `[SRC]` Plan `:67` states `audioPlayer.stopImmediate() // pause + flush + reset counters & Sonic` (invoked on caller/Main thread at `VieNeuTtsBackend.kt:119,231,238`), directly contradicting Plan `:89,:211` (`SonicAudioProcessor` owned exclusively by the IO writer coroutine).
     - `[SRC]` `AudioTrackStreamPlayer.kt:288-338,450-500`: `stopImmediate()` cancels `writerJob` cooperatively (`writerJob?.cancel()` is non-blocking) and returns immediately; `VieNeuTtsBackend.speak()` (`:119,:164`) immediately calls `startUtterance()`, spawning a **new** `Dispatchers.IO` writer coroutine while the **previous** `writerJob` may still be inside `sonic.process(...)` or unblocking from `active.writeBlocking(...)` on another IO thread.
     - `[URL]` Android AOSP `AudioTrack.cpp` / Android `AudioTrack.write` docs confirm that `pause()`/`flush()` interrupting an active `WRITE_BLOCKING` call can return a **partial positive transfer count (`written > 0`)** rather than `0`.
     - Four concrete defects result if state remains shared across generations on `AudioTrackStreamPlayer`:
       1. **Concurrent `SonicAudioProcessor` mutation**: Old `writerJob` (or Main-thread `stopImmediate()`) and new `writerJob` access the same unsynchronized `SonicAudioProcessor` / `ByteBuffer` / `ShortArray` concurrently → `NullPointerException` (`sonic = null` in `reset()`), buffer corruption, or garbled audio.
       2. **Cross-utterance counter & drain corruption**: A waking old `writerJob` returning `written > 0` after `stopImmediate()` reset counters and started Utterance 2 increments shared `speechOutputFramesWritten` / `inputFramesProcessed`, inflating Utterance 2's `targetSpeechFrames` by flushed ghost frames and causing a **1.5s watchdog stall** on paragraph transitions. Similarly, a stale `enqueuePcm()` (`AudioTrackStreamPlayer.kt:350-351`) resuming after `stopImmediate()` can increment `inputFramesEnqueued` into the next utterance.
       3. **Stale `active.play()` race**: A cancelled writer invoking `startTrackIfNeeded()` (`active.play()`) after `stopImmediate()` ran `active.pause(); active.flush()` can prematurely resume playback during the next utterance's pre-roll.
       4. **`EndOfStream` permanent hang**: `AudioTrackStreamPlayer.kt:288-292` cancels `oldJob` and closes `oldChannel` in `startUtterance()` without cancelling `activeBarrier`/`activeEndOfStream`. Worse, if `stopImmediate()` races between reading `gen = playbackGeneration.get()` and `channel.send(AudioCommand.EndOfStream(gen, deferred))` in `finishUtteranceAndAwaitDrain()`, `send()` succeeds into the **newly created** `channel` (capacity 32, no writer coroutine running after `pause()`/`stop()`) and `deferred.await()` hangs indefinitely.
   - **Required Plan Update**:
     - Remove Sonic reset from `stopImmediate()` (`Plan :67`); instantiate `SonicPcmTimeStretcher(sampleRate)` **per utterance as a local variable inside each `writerJob`** (calling `stretcher.reset()` in the writer's `finally` block) so overlapping writers share zero `SonicAudioProcessor` state.
     - Encapsulate per-utterance `generation`, `channel`, counters (`inputFramesEnqueued`, `inputFramesProcessed`, `speechOutputFramesPending`, `speechOutputFramesWritten`), and pending `eosDeferred` in a per-utterance `UtteranceSession` object replaced atomically on `startUtterance()` / `stopImmediate()` / `release()`. `session.close()` cancels its `channel` and any registered `eosDeferred` atomically; `enqueuePcm` / `finishUtteranceAndAwaitDrain` bind strictly to the captured `session` (catching `ClosedSendChannelException` and checking `!session.isClosed && session.generation == playbackGeneration.get()`); writer's `finally` closes `session` to guarantee `eosDeferred` can never hang.
     - Serialize non-blocking transport transitions (`active.play()` guarded by `expectedGen == playbackGeneration.get() && !releaseRequested.get()` vs `playbackGeneration.incrementAndGet(); active.pause(); active.flush()`) under a tiny `trackStateLock` (NEVER held across `writeBlocking`) so a cancelled writer can never call `play()` after `pause()`/`flush()`.
     - Extend `TC-06` to cover `stopImmediate()` / overlapping `startUtterance()` racing with `finishUtteranceAndAwaitDrain()` without hanging.

2. **`[MAJOR]` Double-Counting in `bufferedLeadSeconds(speed)` Inflates Lead Time and Flakes `AudioTrackStreamPlayerTest`**
   - **Evidence**:
     - `[SRC]` Plan `:130-133`: Writer increments `speechOutputFramesWritten` on each `writeBlocking` return `> 0`, and increments `inputFramesProcessed` by `cmd.samples.size` **after processing the chunk**; `bufferedLeadSeconds(speed)` sums `(speechOutputFramesWritten - played) / sampleRate + (inputFramesEnqueued - inputFramesProcessed) / (sampleRate * safeSpeed)`.
     - `[SRC]` `AudioTrackStreamPlayerTest.kt:172-174`: `enqueuePcm(FloatArray(48_000) { 0.2f })` followed immediately by `assertEquals(1.0f, player.bufferedLeadSeconds(1.0f), 0.01f)`.
     - **Failure Trace**: During sliced pre-roll writes (e.g., first `15,360` frames written before remaining `32,640` frames) or while `writeBlocking` blocks on a full 2.0s `AudioTrack` ring buffer, `speechOutputFramesWritten` already includes the written portion while `inputFramesProcessed` has not yet advanced — counting the in-flight chunk **twice** (e.g., `15,360/48,000 + 48,000/48,000 = 1.32f` instead of `1.00f` in `AudioTrackStreamPlayerTest.kt:174`, and up to `+0.8s–1.6s` over-reporting during real streaming, distorting `VieNeuTtsBackend.kt:186` pacing and `computeTargetFlushFrames` tiers).
   - **Required Plan Update**:
     - Track `speechOutputFramesPending` alongside `speechOutputFramesWritten` and `inputFramesProcessed` inside `UtteranceSession` under a tiny `accountingLock` (nanoseconds, never held across `writeBlocking`):
       1. Writer runs `stretcher.process(cmd.samples)` (bypass: zero-copy `cmd.samples`; active Sonic: produces `M` shorts).
       2. Atomically under `accountingLock`: `inputFramesProcessed += cmd.samples.size; speechOutputFramesPending += M`.
       3. As each `writeBlocking` returns `written > 0`, atomically under `accountingLock`: `speechOutputFramesPending -= written; speechOutputFramesWritten += written` (releasing any unwritten remainder in `finally` on abort/error).
       4. `bufferedLeadSeconds(speed)` computes `((speechOutputFramesWritten + speechOutputFramesPending - played).coerceAtLeast(0L) / sampleRate.toFloat()) + ((inputFramesEnqueued - inputFramesProcessed).coerceAtLeast(0L) / (sampleRate.toFloat() * safeSpeed))` under `accountingLock`.
     - `EndOfStream` still captures `targetSpeechFrames = session.speechOutputFramesWritten` (strictly frames accepted by `AudioTrack`).

3. **`[MAJOR]` Missing Empty-Utterance Guard in `EndOfStream` and Idempotent Early-Return in `SonicPcmTimeStretcher.configure()`**
   - **Evidence**:
     - `[SRC]` Plan `:95-100`: `AudioCommand.EndOfStream` unconditionally executes Step 3 (`active.play()`) and Step 4 (zero-pad) without checking `if (targetSpeechFrames <= 0L)`.
     - `[SRC]` `VieNeuTtsBackend.kt:164,170-171,210` & `AudioTrackStreamPlayer.kt:368-369`: `startUtterance()` runs before the chunk loop; if `phonemizer.phonemize(...)` returns blank for all chunks (or synthesis yields 0 samples), `finishUtteranceAndAwaitDrain(speed)` is still called with 0 speech frames. Previously guarded by `if (targetSpeechFrames <= 0L) return` (`:369`), removing that guard causes `active.play()` to fire on an empty track.
     - `[SRC]` Plan `:118`: `SonicPcmTimeStretcher.configure(speed, pitch, onDrainedOutput)` omits an explicit **idempotent early-return** when `(speed, pitch)` has not changed (`configured && abs(clampedSpeed - activeSpeed) < 0.005f && abs(clampedPitch - activePitch) < 0.005f`). If called before each chunk (`Plan :87-88`), omitting this guard calls `sonic.flush(StreamMetadata.DEFAULT)` on every chunk, destroying WSOLA overlap state and injecting audible clicks between every 4–10 frame flush.
   - **Required Plan Update**:
     - Inside `EndOfStream`, after draining Sonic once, guard `if (targetSpeechFrames <= 0L) { deferred.complete(0L); return }` BEFORE calling `active.play()` or zero-padding, and return immediately in `finishUtteranceAndAwaitDrain` when `targetSpeechFrames <= 0L`.
     - Specify explicit idempotent early-return in `SonicPcmTimeStretcher.configure(...)` when already configured for the same `(speed, pitch)` within `0.005f` (covering both bypass-to-bypass and active-to-same-active), invoking `sonic.flush(StreamMetadata.DEFAULT)` ONLY on initial configuration or genuine mid-utterance parameter change.

4. **`[MINOR]` Edge-Case Hardening Advisories**
   - **Native `AudioTrack.bufferSizeInFrames` & chunked zero-pad (`[SRC]` `AudioTrackStreamPlayer.kt:94,114`)**: Expose `override val bufferSizeInFrames: Int = track.bufferSizeInFrames.takeIf { it > 0 } ?: (bufferBytes / Short.SIZE_BYTES)` (API 23+, safe on `minSdk 26`) so pre-roll capping and API 26–30 short-utterance padding match AudioFlinger's true HAL-aligned capacity; write zero-pad using a reusable `4,096`-short zero buffer instead of allocating a `~190 KB` `ShortArray` per short utterance.
   - **`SamplerScratch` sizing, `argmax` slice bound & `embedRowInto` test (`[SRC]` `VieNeuSampler.kt:195-206,244-248`)**: In `sampleWithCounts`, `topK <= 0 || topK >= vSize` sets `k = vSize` (`:244`), which would overflow `SamplerScratch(vocabSize, maxTopK)` if `topIdx`/`topVal`/`probs` are fixed at `maxTopK < vSize` — grow lazily if `k > topIdx.size`, reset `topVal[0 until k]` to `Float.NEGATIVE_INFINITY`, and bound greedy `argmax` strictly to `0 until vSize` (never `scratch.work.indices`). Add `embedRowInto` parity check into `TC-09`.
   - **`TC-10` pacing decay sequencing (`[SRC]` Plan `:250`, `VieNeuTtsBackendTest.kt:40-46,134-137`)**: `FakeAudioPlayer.bufferedLeadSeconds` decrements `simulatedLeadSeconds` by `leadDecayStep = 2.0f` on every invocation. If Wiring Probe 2 calls `bufferedLeadSecondsProvider()` once before `onAudioChunk`, `4.0f` decays to `2.0f` (`<= 3.5f`) and the pacing `while` loop never suspends. Start `simulatedLeadSeconds = 6.0f` (decays `6.0 -> 4.0 -> 2.0`) or set `4.0f` right before `onAudioChunk` so both Wiring Probe 2 and pacing suspension are provably tested.
   - **5-arg fallback lead speed scaling & `ReusableKvSlot` growth overflow guard (`[SRC]` `VieNeuOnnxSynthesizer.kt:263`)**: Divide fallback `emittedSamples` by `(cfg.audioSampleRate.toDouble() * safeSpeed)` when `bufferedLeadSecondsProvider == null`, and compute `ReusableKvSlot` geometric growth via `Long` math capped at `Int.MAX_VALUE`.

#### Verified Clean Checks (Critic Floor & Independent Verification)
- **Media3 `1.11.1` `SonicAudioProcessor` API & JVM Test Safety** (`[SRC]` `app/build.gradle.kts:176`, `TtsService.kt:24-25`, `[URL]` `developer.android.com/reference/androidx/media3/common/audio/package-summary`, `androidx/media` Issue #3623): Verified `media3-session:1.11.1` transitively exposes `media3-common:1.11.1` (`androidx.media3.common.audio.SonicAudioProcessor`, `flush(AudioProcessor.StreamMetadata.DEFAULT)`, pure Java NIO usable in pure JVM JUnit 5 without Robolectric). Verified single-call `queueEndOfStream()` + bounded drain avoids Issue #3623 (`pitch < 1.0f` repeated-EOS infinite silence loop).
- **Soft-Knee Limiter Math** (`[SRC]` Plan `:110-114,243`): Verified `0.891f` (`-1.002 dBFS`), `0.85f + 0.11f * tanh((|x| - 0.85f) / 0.11f)` is `C^1`-continuous (`f'(0.85-) == f'(0.85+) == 1.0`), bounded `< 0.96 * 32767 = 31,457`, and handles `NaN`/`±Inf` safely.
- **ONNX Runtime `1.32.0` Ping-Pong KV & `MossStreamingCodec` Zero-Copy Invariants** (`[SRC]` `VieNeuOnnxSynthesizer.kt:114-159,435-735`, `MossStreamingCodec.kt:184-288`, `VieNeuModels.kt:85-107`, `[URL]` `onnxruntime.ai/docs/api/java/ai/onnxruntime/OnnxTensor.html`): Verified ping-pong bank swap prevents aliasing between input `OnnxTensor`s and output copy targets during `sessDec.run` / `sessAc.run`; `emptyBuf` (`[1, 8, 0, 96]`, 0-byte direct `FloatBuffer`) is safely reusable; `MossStreamingCodec.decodeFrames` executes strictly under `sessionMutex`; `sessAc` is 1-layer (`localNumHiddenLayers = 1`), making `minOf(effectiveThreads, 2)` safe and beneficial.
- **Overload Resolution & Test Integrity** (`[SRC]` `VieNeuOnnxSynthesizer.kt:38-44`, `VieNeuTtsBackend.kt:181-206`, `AudioTrackStreamPlayerTest.kt:1-196`, `VieNeuTtsBackendTest.kt:1-240`, `VieNeuSamplerTest.kt:1-140`): Verified 7-arg `IVieNeuSynthesizer.synthesizeStream` (no defaults on `playbackSpeed` and `bufferedLeadSecondsProvider`) has zero Kotlin overload ambiguity with existing 5-arg overload; all Type C test updates strengthen assertions with zero Mirror Tests; `VieNeuSampler.matVecTranspose` 4-acc loop bounds are exact for `cols = 0..768`.

#### Mental Simulation Matrix (S1–S6)

| Scenario | Status | Evidence & Notes |
| :--- | :---: | :--- |
| **S1 — Cold Start, Build & Toolchain** | `PASS` | `[SRC]` `app/build.gradle.kts:22-27,176,179`, `app/proguard-rules.pro:51-58,81-102`: `minSdk 26` (`AudioTrack.getUnderrunCount()` API 24+, `setStartThresholdInFrames` guarded `SDK_INT >= S`), `media3-common:1.11.1` transitive via `media3-session:1.11.1`, zero XML/banned APIs, zero Gradle/ProGuard changes required. |
| **S2 — Lifecycle, Process Death & Foreground Services** | `FAIL` | `[SRC]` `TtsService.kt:310-313,449-466`, `AudioTrackStreamPlayer.kt:280-339,450-500`: Atomic refcount (`activeTrackOps`/`releaseRequested`/`trackReleased`) is preserved, but **Finding 1 (`[BLOCKER]`)** exposes overlapping `writerJob` / `stopImmediate()` races on `SonicPcmTimeStretcher`, counters, `play()`, and `EndOfStream` hang on fast paragraph skip/pause/stop. |
| **S3 — Room 3 Database, Migrations & ZIP Backup/Restore** | `PASS` | `[SRC]` Plan `:33,165-178`: Zero Room entities, DAOs, migrations, DataStore keys, or Backup/Restore files touched. |
| **S4 — Concurrency, Single-Source State & Cross-Task Flow** | `FAIL` | `[SRC]` `AudioTrackStreamPlayer.kt:280-395,450-500`, `AudioTrackStreamPlayerTest.kt:174`, `VieNeuOnnxSynthesizer.kt:195-356`: `sessionMutex` serialization for ONNX/MOSS is clean, but **Finding 1 (`[BLOCKER]`)**, **Finding 2 (`[MAJOR]`)**, and **Finding 3 (`[MAJOR]`)** break writer-vs-caller concurrency, lead accounting accuracy, empty-utterance EOS, and mid-utterance Sonic reconfiguration. |
| **S5 — Security, Cookies, WebView & Cleartext Boundary** | `PASS` | `[SRC]` `VieNeuModelManager.kt:92-97`, Plan `:32-34`: Zero changes to network/HTTP/cookies/WebView/Manifest/cleartext boundaries; offline-only DSP & inference path. |
| **S6 — Offline-First Resilience, DNS/DoH & Source Failures** | `PASS` | `[SRC]` `VieNeuTtsBackend.kt:66-89,135-153,216-224`: 100% offline VieNeu pipeline and all Vietnamese fallback error messages preserved untouched; debug telemetry uses `Timber.d` only. |

#### Commands & Verification Performed
- `[ENV]` Read-only `@reviewer` subagent (no shell/write tools); verified plan structure against `scripts/verify-plan.mjs:9-41` and `.agents/scripts/plan-scope.js:4-16`, audited all 11 source/test/config files via `read_file`, and verified Media3 `1.11.1`, ONNX Runtime `1.32.0`, and Android AOSP `AudioTrack` contracts via `search_web`.

[CHANGES_REQUESTED]

### Audit Run 2

- **Reviewer**: @reviewer ([REVIEWER_MODEL: inherit]) — Primary Pass (Re-Audit of Revision 2)
- **Date**: 2026-12-09
- **Verify Plan**: `CRITIC_REQUIRED yes`, `PLAN_VERIFIED OK` (verified against `scripts/verify-plan.mjs:9-41` and `.agents/scripts/plan-scope.js:15-16`)
- **Verdict**: `[AWAITING_CRITIC]`

#### Prior Findings Verification (Audit Run 1)

| # | Audit Run 1 Finding | Severity | Verification Status | Revision 2 Evidence |
| :-: | :--- | :---: | :---: | :--- |
| 1 | Cross-utterance concurrency, Sonic ownership contradiction, ghost-frame counter pollution, stale `play()`, and `EndOfStream` hang in `AudioTrackStreamPlayer` | `[BLOCKER]` | `PASS` | `[SRC]` Plan `:15,:67-69,:86-105,:118,:141-150,:162,:217,:237,:274`: `stopImmediate()` never touches Sonic; `SonicPcmTimeStretcher(sampleRate)` is coroutine-local per `writerJob` with `finally { try { stretcher.reset() } finally { session.close() } }`; per-utterance `UtteranceSession` isolates channel/counters/`eosDeferred`; strict acyclic lock order (`enterTrackUse()` → `trackStateLock` → `headLock`, leaf `accountingLock` never nested with `trackStateLock`/`headLock` or held across `writeBlocking`); `startTrackIfNeeded` serialized under `trackStateLock`; `finishUtteranceAndAwaitDrain` registers `eosDeferred` before `send` and disambiguates caller cancellation via `ensureActive()` vs `session.close()`; covered by `TC-06(c)`. |
| 2 | Double-counting in `bufferedLeadSeconds(speed)` flaking `AudioTrackStreamPlayerTest` | `[MAJOR]` | `PASS` | `[SRC]` Plan `:76,:92-93,:151-156,:217,:238,:273-274`: Reserves `inputFramesEnqueued` before `channel.send` with rollback on `ClosedSendChannelException`/`CancellationException`; adds `speechOutputFramesPending` under `UtteranceSession.accountingLock`, atomically shifting `input -> pending` after Sonic and `pending -> written` per `writeBlocking` (releasing unwritten remainder in `finally`); verified by `TC-05` & `TC-06(b)`. |
| 3 | Missing empty-utterance guard in `EndOfStream` and missing idempotent early-return in `SonicPcmTimeStretcher.configure()` | `[MAJOR]` | `PASS` | `[SRC]` Plan `:89,:99,:122-129,:162-163,:212,:239-240,:263,:269,:272`: `configureAndDrain` idempotently early-returns `0` when `configured && |Δspeed| < 0.005f && |Δpitch| < 0.005f` (zero per-chunk flushes); empty utterances guarded at both `finishUtteranceAndAwaitDrain` (`!session.hasEnqueuedInput()`) and writer `EndOfStream` (`if (targetSpeechFrames <= 0L) { session.completeEos(0L); continue }`); verified by `TC-01` & `TC-04(c)`. |
| 4a | True native `AudioTrack.bufferSizeInFrames` & reusable `4,096`-short zero-pad | `[MINOR]` | `PASS` | `[SRC]` Plan `:17,:59,:101,:139,:163,:215,:240,:272` (`TC-04(b)`): Uses `track.bufferSizeInFrames.takeIf { it > 0 } ?: (bufferBytes / Short.SIZE_BYTES)` and reusable `ZERO_PAD_CHUNK = ShortArray(4_096)`. |
| 4b | `SamplerScratch` lazy grow, `topVal` reset, bounded `argmax(work, vSize)`, and `embedRowInto` test | `[MINOR]` | `PASS` | `[SRC]` Plan `:26,:187,:221,:242,:277` (`TC-09`): `SamplerScratch.ensureCapacity(vocabSize, k)` handles `topK <= 0 || topK >= vSize`, resets `topVal[0 until k]`, bounds greedy `argmax(work, vSize)` to `0 until vSize`, and tests `embedRowInto` parity. |
| 4c | `TC-10` pacing decay sequencing (`6.0f -> 4.0f -> 2.0f`) | `[MINOR]` | `PASS` | `[SRC]` Plan `:51,:260,:278` (`TC-10`, Wiring Probe 2): Starts `simulatedLeadSeconds = 6.0f` (`leadDecayStep = 2.0f`) so provider probe (`6.0 -> 4.0`) AND `onAudioChunk` pacing suspension (`4.0 > 3.5 -> 2.0 <= 3.5`, `bufferedLeadCallCount >= 3`) both execute deterministically. |
| 4d | 5-arg fallback lead speed scaling & `ReusableKvSlot` `Long`-safe growth | `[MINOR]` | `PASS` | `[SRC]` Plan `:21,:180,:182,:184,:224,:226,:241`: Divides fallback `emittedSamples` by `audioSampleRate * safeSpeed` and guards `ReusableKvSlot` / `codesBuf` growth via `Long` math capped at `Int.MAX_VALUE`. |

#### Fresh Findings
None (`0 [BLOCKER]`, `0 [MAJOR]`, `0 [MINOR]`).

#### Attempted Attack Vectors (Critic Floor >= 3 — All Verified Clean)

1. **Lock Inversion & `release()` Blocking Attack (`trackStateLock` / `headLock` / `accountingLock` vs `WRITE_BLOCKING`)**:
   - `[SRC]` Plan `:141-150`, `AudioTrackStreamPlayer.kt:254-278,469-484`, `AudioTrackStreamPlayerTest.kt:118-159`:
   - Verified strict acyclic lock order across all 7 entry points (`startUtterance`, `stopImmediate`, `release`, `startTrackIfNeeded`, `readMonotonicPlayedFrames`, `bufferedLeadSeconds`, writer accounting): `trackStateLock -> headLock` is unidirectional; `accountingLock` is strictly a leaf lock never nested with `trackStateLock`/`headLock` (`bufferedLeadSeconds` releases `headLock` before acquiring `accountingLock`; `session.close()` always runs outside `trackStateLock`); NO lock is ever held across `writeBlocking` or any suspending call. During `release()` while IO writer is blocked in `WRITE_BLOCKING`, `trackStateLock` is uncontended, `pause()` + `flush()` unblock the writer immediately on Main thread, and `track.release()` runs strictly once when `activeTrackOps` drops to `0`.
2. **Buffer Aliasing Attack Between `SonicPcmTimeStretcher.configureAndDrain()` and `process()`**:
   - `[SRC]` Plan `:120,:122-136,:153`:
   - Verified writer synchronously drains and writes `stretcher.outputShorts[0 until drained]` to `AudioTrack` BEFORE invoking `stretcher.process(cmd.samples)`. Thus `outputBuffer` is fully consumed before being overwritten by `process()`, and bypass mode returns `cmd.samples` zero-copy without touching `outputBuffer`. In `configureAndDrain`, `drainEndOfStreamInternal()` calls `sonic.reset()` before `setSpeed`/`setPitch`/`configure`/`flush(StreamMetadata.DEFAULT)`, guaranteeing a clean `Sonic` recreation on mid-utterance parameter changes while idempotent early-return prevents per-chunk flushes.
3. **`enqueuePcm()` Reservation Rollback & `startUtterance()` / `stopImmediate()` Race Attack**:
   - `[SRC]` Plan `:147-148,:152`, `AudioTrackStreamPlayer.kt:341-352,450-459`:
   - Verified `tryReserveInput` executes before `session.channel.send` (so a fast writer cannot drive `inputFramesEnqueued - inputFramesProcessed` negative before `send` returns) and rolls back cleanly on both `ClosedSendChannelException` (channel closed by `stopImmediate()`) and `CancellationException` (re-thrown). If `stopImmediate()` runs after `startUtterance()` installs `newSession` but before `scope.launch`, `newSession.channel` is already closed so the newly launched `writerJob` exits in 0 iterations via `finally { stretcher.reset(); newSession.close() }`. If `startUtterance()` is invoked twice without `stopImmediate()`, `prevSession != null` triggers `pause(); flush(); resetHeadTracking()` under `trackStateLock`, preserving pre-roll deferral for Utterance 2.
4. **`finishUtteranceAndAwaitDrain()` Cancellation Disambiguation vs `VieNeuTtsBackend.onDone` Safety Attack**:
   - `[SRC]` Plan `:162-163`, `VieNeuTtsBackend.kt:118-119,210-215,228-240`:
   - Verified that when `VieNeuTtsBackend.pause()`/`stop()`/`speak()` cancels `synthesisJob` before calling `audioPlayer.stopImmediate()`, the caller coroutine is cancelled so `currentCoroutineContext().ensureActive()` inside `catch (CancellationException)` rethrows and prevents spurious `onDone(utteranceId)`. Conversely, when an uncancelled caller's `finishUtteranceAndAwaitDrain` is interrupted by concurrent `stopImmediate()` or overlapping `startUtterance()` (`TC-06(c)`), `ensureActive()` succeeds and the method returns promptly without hanging or failing.
5. **ONNX Runtime Ping-Pong KV & `MossStreamingCodec` Direct-Buffer Invariant Attack**:
   - `[SRC]` Plan `:182-184`, `VieNeuOnnxSynthesizer.kt:195-356,435-735`, `MossStreamingCodec.kt:184-288`, `[URL]` `onnxruntime.ai/docs/api/java/ai/onnxruntime/OnnxTensor.html`:
   - Verified ping-pong banks A/B prevent mutating any input `OnnxTensor` direct buffer while `sessDec.run` / `sessAc.run` executes; `clear()` → `put` → `flip()` guarantees `isDirect && nativeOrder && position == 0 && limit == elemCount && remaining == elemCount`; `MossStreamingCodec.decodeFrames` remains strictly serialized under `sessionMutex`.

#### Mental Simulation Matrix (S1–S6)

| Scenario | Status | Evidence & Notes |
| :--- | :---: | :--- |
| **S1 — Cold Start, Build & Toolchain** | `PASS` | `[SRC]` `app/build.gradle.kts:22-27,176,179`, `app/proguard-rules.pro:51-58,81-102`: `minSdk 26` (`AudioTrack.getUnderrunCount()` API 24+, `getBufferSizeInFrames()` API 23+, `setStartThresholdInFrames` guarded `SDK_INT >= S`), `media3-common:1.11.1` transitive via `media3-session:1.11.1`, zero XML/banned APIs, zero Gradle/ProGuard changes required. |
| **S2 — Lifecycle, Process Death & Foreground Services** | `PASS` | `[SRC]` `TtsService.kt:310-313,449-466`, Plan `:141-150,:162-163`: `TtsService` zero-churn compatibility preserved; atomic refcount (`activeTrackOps`/`releaseRequested`/`trackReleased`) + `UtteranceSession` + writer-local `SonicPcmTimeStretcher` keep fast paragraph skips, `pause()`, `stop()`, and `onDestroy()` race-free and non-blocking on Main thread. |
| **S3 — Room 3 Database, Migrations & ZIP Backup/Restore** | `PASS` | `[SRC]` Plan `:33,:193-206`: Zero Room entities, DAOs, migrations, DataStore keys, or Backup/Restore files modified. |
| **S4 — Concurrency, Single-Source State & Cross-Task Flow** | `PASS` | `[SRC]` Plan `:141-163`, `VieNeuOnnxSynthesizer.kt:195-356`, `VieNeuTtsBackend.kt:118-240`: Strictly acyclic lock hierarchy (`trackStateLock -> headLock`, leaf `accountingLock`), zero-double-count lead accounting, writer-local Sonic, empty-safe EOS, caller cancellation disambiguation, and `sessionMutex`-serialized ONNX/MOSS execution. |
| **S5 — Security, Cookies, WebView & Cleartext Boundary** | `PASS` | `[SRC]` `VieNeuModelManager.kt:92-97`, Plan `:32-34`: Zero changes to network/HTTP/cookies/WebView/Manifest/cleartext boundaries; offline-only audio DSP and inference path. |
| **S6 — Offline-First Resilience, DNS/DoH & Source Failures** | `PASS` | `[SRC]` `VieNeuTtsBackend.kt:66-89,135-153,216-224`: 100% offline VieNeu pipeline and all Vietnamese fallback error messages preserved intact; debug telemetry uses `Timber.d` only. |

#### Commands & Verification Performed
- `[ENV]` Read-only `@reviewer` subagent (no shell/write tools); re-read full Revision 2 plan (`:1-360`), cross-checked all 7 prior Audit Run 1 items against source code (`AudioTrackStreamPlayer.kt`, `VieNeuTtsBackend.kt`, `VieNeuOnnxSynthesizer.kt`, `VieNeuSampler.kt`, `MossStreamingCodec.kt`, `TtsService.kt`, test files, and `plan-scope.js`), and ran S1–S6 concurrency/lifecycle mental simulations.
- `CRITIC_REQUIRED yes` → escalating to brand-new Independent Critic `@reviewer` subagent before final approval.

[AWAITING_CRITIC]

### Independent Critic Pass

- **Reviewer**: @reviewer ([REVIEWER_MODEL: inherit]) — Independent Critic Mode (zero shared history)
- **Date**: 2026-12-09
- **Verify Plan**: `CRITIC_REQUIRED yes` (`.agents/scripts/plan-scope.js:15-16` matches `TtsService`), `PLAN_VERIFIED OK` (independently checked against `scripts/verify-plan.mjs:9-41`)
- **Verdict**: `CRITIC_VERDICT: DISAGREE_EVIDENCE`

#### Findings

1. **`[MAJOR]` Cross-Utterance `playbackHeadPosition` Poisoning Race & Reset-Before-Flush Ordering Bug in `AudioTrackStreamPlayer`**
   - **Evidence**:
     - `[SRC]` `app/src/main/java/com/personal/apptruyen/tts/vieneu/AudioTrackStreamPlayer.kt:238-241,502-526`: `lastRawHeadUnsigned` and `monotonicPlayedFrames` are **player-wide** mutable fields guarded only by `headLock`; `readMonotonicPlayedFrames()` invokes `active.getPlaybackHeadPosition()` at `:506` **outside** `headLock` (`:510`) and mutates `lastRawHeadUnsigned`/`monotonicPlayedFrames` (`:522-523`) with **zero generation or session validation**.
     - `[SRC]` Plan `:144,:147-149,:154,:162`:
       - Plan `:148` (`stopImmediate()`) and `:149` (`release()`) explicitly specify `swaps currentSession = null, resets headLock, and calls active.pause(); active.flush()` — resetting `headLock` **BEFORE** calling `active.pause(); active.flush()` (directly contradicting Plan `:67` `pause + flush + reset head`).
       - Plan `:147` (`startUtterance()`) only executes `resetHeadTracking()` when `prevSession != null`. Because `VieNeuTtsBackend.speak()` (`VieNeuTtsBackend.kt:119,164`) calls `stopImmediate()` (which sets `currentSession = null`) immediately before `startUtterance()`, `startUtterance()` sees `prevSession == null` and does **not** reset `headLock`.
     - `[SRC]` `app/src/main/java/com/personal/apptruyen/tts/vieneu/VieNeuTtsBackend.kt:118-119,164,181-206,210-213` & `app/src/main/java/com/personal/apptruyen/tts/vieneu/VieNeuOnnxSynthesizer.kt:175,325` & Plan `:73`: Step 4 actively amplifies this race by wiring `bufferedLeadSecondsProvider = { audioPlayer.bufferedLeadSeconds(speed) }` into `VieNeuOnnxSynthesizer.synthesizeStream` on `Dispatchers.Default`, invoking `readMonotonicPlayedFrames()` on every acoustic frame (~15–25 Hz) concurrently with Main-thread `VieNeuTtsBackend.speak()` / `stop()` / `pause()`.
   - **Concrete Failure Trace**:
     1. Utterance 1 has played `120,000` frames (`2.5s`). Thread A (`Dispatchers.Default`, old `synthesisJob` mid-frame) calls `bufferedLeadSeconds()` → `readMonotonicPlayedFrames()`, reads `rawUnsigned = active.getPlaybackHeadPosition()` = `120,000` (`AudioTrackStreamPlayer.kt:506`), and is preempted before `synchronized(headLock)` (`:510`).
     2. Thread B (Main thread, user skips paragraph or `speak()` runs) cooperatively cancels `synthesisJob` (`VieNeuTtsBackend.kt:118`) and calls `audioPlayer.stopImmediate()` (`:119`): sets `currentSession = null`, resets player-wide `headLock` to `0` (**even before** `active.flush()` per Plan `:148`, widening the race window further), and runs `active.pause(); active.flush()`.
     3. Thread A resumes and enters `synchronized(headLock)` with stale `rawUnsigned = 120,000`. Because `lastRawHeadUnsigned == 0`, `delta = 120,000` and player-wide `monotonicPlayedFrames` becomes **`120,000`**.
     4. Thread B calls `startUtterance()` (`VieNeuTtsBackend.kt:164`) for Utterance 2. Since `prevSession == null`, `headLock` is **not** reset.
     5. On Utterance 2's first `readMonotonicPlayedFrames()`, `getPlaybackHeadPosition()` returns `0`; `120,000 - 0 <= WRAP_THRESHOLD`, so `delta = 0` and `readMonotonicPlayedFrames()` returns **`120,000`**.
     6. **Impact**: `bufferedLeadSeconds(speed)` returns `0.0f` for the first 2.5s of Utterance 2 (disabling pacing and pinning flush cadence at 4 frames), and for **any utterance `< 120,000` output frames (`<= 2.5s` real-time / `<= 3.5s` speech at `1.4x` — most novel paragraphs/dialogue)**, `finishUtteranceAndAwaitDrain()` sees `lastPlayed (120,000) >= targetSpeechFrames` on iteration 0 and **returns immediately before Utterance 2 finishes playing**, firing `callbacks.onDone()` (`VieNeuTtsBackend.kt:212`) and triggering `TtsService` to cut off Utterance 2 mid-speech via the next paragraph's `stopImmediate()`.
   - **Required Plan Update**:
     - Move `lastRawHeadUnsigned` and `monotonicPlayedFrames` **into `UtteranceSession`** (eliminating player-wide `headLock` completely), guarded by `session.accountingLock`.
     - In `stopImmediate()`, `release()`, and `startUtterance()` (when `prevSession != null`), strictly execute `active.pause(); active.flush()` **BEFORE** releasing `trackStateLock` and **BEFORE** publishing `currentSession = newSession` (reconciling Plan `:67` with `:147-149`).
     - Change `readMonotonicPlayedFrames(session: UtteranceSession): Long` to: (1) bail early with `0L` if `session.isClosed || session.generation != playbackGeneration.get()`; (2) read `rawUnsigned` via `enterTrackUse()`/`exitTrackUse()` outside any lock; (3) inside `synchronized(session.accountingLock)` re-check `if (session.isClosed || session.generation != playbackGeneration.get()) return session.monotonicPlayedFrames`, update `session.lastRawHeadUnsigned` / `session.monotonicPlayedFrames`, and return it (in `bufferedLeadSeconds`, compute the lead formula inside that same `synchronized(session.accountingLock)` block). Because `session2` is only published after `active.flush()` completes under `trackStateLock` and `session1` is an isolated object, stale reads from Utterance 1 can **never** poison Utterance 2, and all locks (`trackStateLock`, `session.accountingLock`) become strictly non-nested leaf locks.
     - Extend `TC-06` (`Plan :274`) with a deterministic test proving that a stale pre-flush `getPlaybackHeadPosition()` sample from Utterance 1 cannot inflate Utterance 2's `monotonicPlayedFrames`, depress `bufferedLeadSeconds()`, or cause premature `finishUtteranceAndAwaitDrain()` exit.

2. **`[MINOR]` `writerJob` Reference Overwrite Race Under Concurrent `startUtterance()` Calls**
   - **Evidence**: `[SRC]` Plan `:147-148`, `AudioTrackStreamPlayer.kt:247,288,302,488-489`. `writerJob` remains a single player-wide `@Volatile` field assigned outside `trackStateLock` after releasing it. Under overlapping multi-threaded `startUtterance()` calls (explicitly exercised by `TC-06(c)`), Thread 1 preempted before `writerJob = scope.launch(...)` can overwrite Thread 2's live `writerJob` with a dead Job, bypassing immediate `writerJob.cancel()` in a subsequent `stopImmediate()`.
   - **Recommendation**: Store `writerJob: Job?` inside `UtteranceSession` with `attachWriterJob(job)` under `accountingLock` (immediately calling `job.cancel()` if `isClosed`) and cancel it inside `session.close()`.

3. **`[MINOR]` `SonicPcmTimeStretcher.configureAndDrain()` Active→Bypass Return Value Ambiguity & Missing `TC-05` Transition**
   - **Evidence**: `[SRC]` Plan `:125-129,:273`. Plan `:129` states `Returns count of drained shorts in outputBuffer (0 on initial config or bypass)`, which is ambiguous when transitioning **from** active Sonic (`1.4x`) **to** bypass (`1.0x/1.0x`): `:125` drains the remaining Sonic tail into `outputBuffer`, so `configureAndDrain` MUST return that non-zero drained count (returning `0` only when *previously* unconfigured or *previously* in bypass). `TC-05` (`:273`) currently tests `1.0x -> 1.4x -> 1.75x/0.9f` without testing `1.4x -> 1.0x` active→bypass tail preservation. Also note for Step 1 (`Plan :132`): writing into `inByteBuf.asShortBuffer().put(...)` does not advance `inByteBuf.position()`, so the implementation must set `inByteBuf.position(0); inByteBuf.limit(length * Short.SIZE_BYTES)` (never `flip()`, which would set `limit = 0`), and `drainScratch` (`:120`) can be dropped since `out.asShortBuffer().get(outputBuffer, outLen, outShorts)` reads directly into `outputBuffer`.

4. **`[MINOR]` `ReusableKvSlot` & `MossStreamingCodec.codesBuf` Growth Cap & `computeTargetFlushFrames` Small-Cap Guard**
   - **Evidence**: `[SRC]` Plan `:179,:182,:184`, `MossStreamingCodec.kt:191-210`, `VieNeuOnnxSynthesizer.kt:265-268`.
     - `ByteBuffer.allocateDirect(capacityElements * Float.SIZE_BYTES)` takes a byte count `Int`, so element capacity in `ReusableKvSlot` (`:182`) and `codesBuf` (`:184`) should be capped at `Int.MAX_VALUE / Float.SIZE_BYTES` and `Int.MAX_VALUE / Int.SIZE_BYTES` respectively (not `Int.MAX_VALUE`).
     - In `computeTargetFlushFrames` (`:179`), ensure steady-state branches clamp against `streamCap` (`minOf(streamCap, 4)` / `6` / `8`) so `chunkCap < 4` is never exceeded.
     - In `AndroidAudioTrackAdapter` (`AudioTrackStreamPlayer.kt:94-119`, Plan `:139`), declare `private val track: AudioTrack` before `override val bufferSizeInFrames` so Kotlin property initialization order compiles cleanly before `init { setStartThresholdInFrames(...) }`.

5. **`[MINOR]` Corrupted Duplicate `### Audit Run 2` Spliced Inside `### Audit Run 1` in Plan Markdown**
   - **Evidence**: `[SRC]` Plan `:284-347` vs `:419-474`. An earlier edit spliced an entire copy of `### Audit Run 2` inside `### Audit Run 1`'s `- **Verdict**:` line (`:289-346`), leaving malformed markdown before the real `### Audit Run 2` at `:419-474`. Clean up lines `289-346` when preparing Revision 3.

#### Independently Verified Clean Attack Vectors (Critic Floor >= 3)

1. **Media3 `1.11.1` `SonicAudioProcessor` Runtime & Pitch `< 1.0f` EOS Contract**:
   - `[SRC]` `app/build.gradle.kts:176`, `TtsService.kt:24-25`, Plan `:57,:118-136,:269-270`, `[URL]` `androidx/media` (`SonicAudioProcessor.java`, `Sonic.java`, Issue #3623): Verified `media3-session:1.11.1` transitively provides `media3-common:1.11.1` (`SonicAudioProcessor`, `flush(AudioProcessor.StreamMetadata.DEFAULT)`, pure Java + NIO safe in pure JVM JUnit 5). Single-call `queueEndOfStream()` + bounded drain loop prevents Media3 Issue #3623 (`pitch < 1.0f` repeated-EOS infinite silence), `Sonic.queueEndOfStream()` clamps `expectedOutputFrames == 0` on empty input, and `bypassMode = !sonic.isActive()` guards against any `CLOSE_THRESHOLD` (`0.0001f` / `0.01f`) discrepancy.
2. **Pre-Roll Deferral & `MODE_STREAM` Priming Before `AudioTrack.play()`**:
   - `[SRC]` `AudioTrackStreamPlayer.kt:116-129`, Plan `:139,:158-163`, `[URL]` Android `AudioTrack.play()` & AOSP `AudioTrack.cpp`: Verified `MODE_STREAM` supports priming up to `bufferSizeInBytes` before `play()`; clamping `effectivePreRollFrames <= (bufferSizeInFrames / 2).coerceAtLeast(1)` (`<= 21,600` of `96,000` frames) prevents pre-roll `WRITE_BLOCKING` deadlock, `setStartThresholdInFrames(minOf(minBufFrames, 4_800))` triggers immediate playback on API 31–36 upon `play()`, and invoking `startTrackIfNeeded` before `4,096`-short zero-padding prevents short-utterance padding deadlock.
3. **`bufferedLeadSeconds(speed)` Zero-Double-Count Math & Native `1.0x` Drain Polling**:
   - `[SRC]` Plan `:151-156,:162`, `AudioTrackStreamPlayerTest.kt:172-175`: Verified atomic `inputFramesProcessed += inLen; speechOutputFramesPending += outLen` and per-write `pending -= written; written += written` (with unwritten remainder rollback in `finally`) preserves exact `1.00f` lead at `1.0x` before pop, during sliced pre-roll writes, while blocked in `WRITE_BLOCKING`, and after writes complete; native `1.0x` drain deadline `(initialRemainingFrames * 1_000L) / sampleRate` remains exact across mid-utterance speed changes.
4. **ONNX Runtime `1.32.0` Ping-Pong KV Aliasing, `sessAc` Thread Cap & `VieNeuSampler` Parity**:
   - `[SRC]` `VieNeuOnnxSynthesizer.kt:115-159,278-356,435-735`, `MossStreamingCodec.kt:184-210`, `VieNeuModels.kt:86-91`, `VieNeuSampler.kt:42-56,167-320`, `VieNeuTtsBackend.kt:181-206`, `VieNeuTtsBackendTest.kt:40-46,127-199`, `[URL]` `onnxruntime.ai/docs/api/java/ai/onnxruntime/OnnxTensor.html`: Verified ping-pong A/B banks prevent input/output buffer aliasing during `sessDec.run` and `sessAc.run`; `MossStreamingCodec` stays strictly serialized under `sessionMutex`; `localNumHiddenLayers = 1` justifies `minOf(effectiveThreads, 2)` for `sessAc`; 7-arg `synthesizeStream` (no defaults on `playbackSpeed`/`bufferedLeadSecondsProvider`) has zero Kotlin overload ambiguity; `matVecTranspose` 4-acc bounds and `SamplerScratch` `0 until vSize` / `topVal[0 until k]` reset preserve exact `VieNeuSampler.sample` semantics; `TC-10` (`6.0f -> 4.0f -> 2.0f`) cleanly exercises both live provider wiring and `> 3.5s` pacing suspension with zero test weakening.

#### Mental Simulation Matrix (S1–S6)

| Scenario | Status | Evidence & Notes |
| :--- | :---: | :--- |
| **S1 — Cold Start, Build & Toolchain** | `PASS` | `[SRC]` `app/build.gradle.kts:22-27,176,179`, `app/proguard-rules.pro:51-58,81-102`: `minSdk 26` (`getUnderrunCount` API 24+, `getBufferSizeInFrames` API 23+, `setStartThresholdInFrames` guarded `SDK_INT >= S`), `media3-common:1.11.1` transitive via `media3-session:1.11.1`, zero Gradle/ProGuard/XML changes. |
| **S2 — Lifecycle, Process Death & Foreground Services** | `FAIL` | `[SRC]` `TtsService.kt:310-313,449-466`, `VieNeuTtsBackend.kt:118-119,164,210-213`, `AudioTrackStreamPlayer.kt:238-241,502-526`, Plan `:147-149`: Atomic refcount `release()` is sound, but **Finding 1 (`[MAJOR]`)** allows stale `readMonotonicPlayedFrames()` from an interrupted utterance to poison `monotonicPlayedFrames` on the next utterance, prematurely firing `onDone()` and truncating paragraphs on skip/restart. |
| **S3 — Room 3 Database, Migrations & ZIP Backup/Restore** | `PASS` | `[SRC]` Plan `:33,:193-206`: Zero Room entities, DAOs, migrations, DataStore keys, or Backup/Restore files modified. |
| **S4 — Concurrency, Single-Source State & Cross-Task Flow** | `FAIL` | `[SRC]` `AudioTrackStreamPlayer.kt:502-526`, `VieNeuOnnxSynthesizer.kt:175,325`, Plan `:73,:144,:147-149`: ONNX/MOSS `sessionMutex` and `UtteranceSession` lead accounting are sound, but **Finding 1 (`[MAJOR]`)** leaves player-wide `headLock`/`monotonicPlayedFrames` vulnerable to `Dispatchers.Default` `bufferedLeadSecondsProvider` vs Main-thread `stopImmediate()` TOCTOU and reset-before-flush ordering. |
| **S5 — Security, Cookies, WebView & Cleartext Boundary** | `PASS` | `[SRC]` `VieNeuModelManager.kt:92-97`, Plan `:32-34`: Offline-only audio DSP & ONNX inference; zero network/cookie/WebView/Manifest changes. |
| **S6 — Offline-First Resilience, DNS/DoH & Source Failures** | `PASS` | `[SRC]` `VieNeuTtsBackend.kt:66-89,135-153,216-224`: 100% offline VieNeu pipeline and all Vietnamese fallback messages preserved intact. |

#### Commands & Verification Performed
- `[ENV]` Read-only Independent Critic `@reviewer` subagent (zero shared history, no shell/write tools); independently read full Revision 2 plan (`:1-474`), `scripts/verify-plan.mjs`, `.agents/scripts/plan-scope.js`, all 12 production/test/config files (`AudioTrackStreamPlayer.kt`, `VieNeuTtsBackend.kt`, `VieNeuOnnxSynthesizer.kt`, `VieNeuSampler.kt`, `MossStreamingCodec.kt`, `VieNeuModels.kt`, `VieNeuModelManager.kt`, `VieNeuTextChunker.kt`, `TtsService.kt`, `TtsModule.kt`, `app/build.gradle.kts`, `app/proguard-rules.pro`, `AudioTrackStreamPlayerTest.kt`, `VieNeuTtsBackendTest.kt`, `VieNeuSamplerTest.kt`, `VieNeuModelManagerTest.kt`), and verified Media3 `1.11.1` `SonicAudioProcessor`/`Sonic`/`StreamMetadata`, ONNX Runtime `1.32.0` `OnnxTensor.createTensor`, and Android AOSP `AudioTrack` priming/flush/head contracts via `search_web`.

CRITIC_VERDICT: DISAGREE_EVIDENCE

### Audit Run 3

- **Reviewer**: @reviewer ([REVIEWER_MODEL: inherit]) — Primary Pass (Re-Audit of Revision 3 after Independent Critic Pass)
- **Date**: 2026-12-09
- **Verify Plan**: `CRITIC_REQUIRED yes`, `PLAN_VERIFIED OK` (verified against `scripts/verify-plan.mjs:9-41` and `.agents/scripts/plan-scope.js:15-16`)
- **Verdict**: `[AWAITING_CRITIC]`

#### Prior Findings Verification (Independent Critic Pass)

| # | Independent Critic Finding | Severity | Verification Status | Revision 3 Evidence |
| :-: | :--- | :---: | :---: | :--- |
| 1 | Cross-utterance `playbackHeadPosition` poisoning race & reset-before-flush ordering in `AudioTrackStreamPlayer` | `[MAJOR]` | `PASS` | `[SRC]` Plan `:67-69,:106,:141-161,:166,:221,:241,:278`: Moved `lastRawHeadUnsigned` and `monotonicPlayedFrames` into per-utterance `UtteranceSession` under leaf `session.accountingLock` (eliminating player-wide `headLock`); `stopImmediate()`, `release()`, and overlapping `startUtterance()` strictly execute `active.pause(); active.flush()` inside leaf `trackStateLock` **before** releasing lock or publishing `currentSession = newSession`; `readMonotonicPlayedFrames(session)` (`:154-157`) and single-lock `bufferedLeadSeconds(speed)` (`:160-161`) re-verify `!session.isClosed && session.generation == playbackGeneration.get()` inside `session.accountingLock`; `TC-06(d)` (`:278`) adds a deterministic latch test isolating stale `120,000` Utterance 1 head reads from Utterance 2. |
| 2 | `writerJob` overwrite race under concurrent `startUtterance()` calls | `[MINOR]` | `PASS` | `[SRC]` Plan `:67-69,:141,:145,:147-151,:221,:241`: Eliminated player-wide `writerJob`; `writerJob: Job?` is now owned inside `UtteranceSession` via `attachWriterJob(job)` under `accountingLock` (immediately calling `job.cancel()` outside lock if `isClosed`) and cancelled in `session.close()` outside lock. |
| 3 | `configureAndDrain()` active→bypass return value ambiguity, missing `TC-05` active→bypass test, `inByteBuf` `position(0)/limit`, and `drainScratch` cleanup | `[MINOR]` | `PASS` | `[SRC]` Plan `:90,:120,:125-132,:135,:216,:243,:277`: Explicitly returns non-zero `drainedCount` on every transition from active Sonic (including active→bypass), `TC-05` adds `1.75x/0.9f -> 1.0x/1.0x` active→bypass tail verification, `process` sets explicit `inByteBuf.position(0); inByteBuf.limit(length * Short.SIZE_BYTES)` (never `flip()`), and drops unused `drainScratch` by reading directly into `outputBuffer` with `ByteOrder.nativeOrder()`. |
| 4 | `ReusableKvSlot`/`codesBuf` byte-overflow cap, `computeTargetFlushFrames` small-cap clamp, and `AndroidAudioTrackAdapter` property init order | `[MINOR]` | `PASS` | `[SRC]` Plan `:83,:139,:183,:186,:188,:219,:226,:229-230,:245`: Caps `ReusableKvSlot` at `Int.MAX_VALUE / Float.SIZE_BYTES` (`536,870,911` floats) and `codesBuf` at `Int.MAX_VALUE / Int.SIZE_BYTES`; clamps steady-state `computeTargetFlushFrames` branches via `minOf(streamCap, 4/6/8)`; declares `private val track: AudioTrack` strictly before `override val bufferSizeInFrames` in `AndroidAudioTrackAdapter`. |
| 5 | Corrupted duplicate `### Audit Run 2` spliced inside `### Audit Run 1` | `[MINOR]` | `PASS` | `[SRC]` Plan `:284-493`: Audit History is clean and strictly linear (`Audit Run 1` `:288-364`, `Audit Run 2` `:366-421`, `Independent Critic Pass` `:423-493`; zero spliced duplicates). |

#### Fresh Findings
None (`0 [BLOCKER]`, `0 [MAJOR]`, `0 [MINOR]`).

#### Attempted Attack Vectors (Critic Floor >= 3 — All Verified Clean)

1. **Strictly Non-Nested Leaf Lock Graph & Stale Head Sample Isolation (`trackStateLock` vs `session.accountingLock`)**:
   - `[SRC]` Plan `:141-161`, `AudioTrackStreamPlayer.kt:254-278,450-526`, `VieNeuTtsBackend.kt:118-119,164,186,210`:
   - Verified `trackStateLock` and `session.accountingLock` are never acquired together on any call path (`session.close()` always runs outside `trackStateLock`, and `getPlaybackHeadPosition()` / `writeBlocking()` always run outside both locks), making lock inversion structurally impossible. Because `active.pause(); active.flush()` completes inside `trackStateLock` strictly **before** `currentSession = newSession` (`@Volatile` publication), every thread observing `session2` happens-after native head reset to `0`, and any thread preempted after reading `session1`'s pre-flush head (`120,000`) either sees `session1.isClosed || session1.generation != playbackGeneration.get()` inside `session1.accountingLock` or touches only the discarded `session1` object — never `session2`.
2. **`writerJob` Lifecycle vs `finishUtteranceAndAwaitDrain()` Polling Loop**:
   - `[SRC]` Plan `:96-106,:147-149,:166-167`, `AudioTrackStreamPlayer.kt:304-315`:
   - Verified `AudioCommand.EndOfStream` completes `session.completeEos(targetSpeechFrames)` and stays inside `for (cmd in newSession.channel)` (using `continue` on empty utterance, never `break`), so `writerJob`'s `finally { try { stretcher.reset() } finally { newSession.close() } }` does **not** prematurely set `newSession.isClosed = true` while `finishUtteranceAndAwaitDrain` is polling `readMonotonicPlayedFrames(newSession) >= targetSpeechFrames`. Meanwhile, if `stopImmediate()`, `release()`, or an overlapping `startUtterance()` closes `newSession`, `newSession.close()` cancels `channel`, `writerJob`, and any pending `eosDeferred` outside `accountingLock`, and `attachWriterJob(job)` immediately cancels any late-launched `job` when `isClosed == true`.
3. **Active→Bypass Tail Drain & Direct `ByteBuffer` Boundary Safety in `SonicPcmTimeStretcher`**:
   - `[SRC]` Plan `:120-136,:153,:277`:
   - Verified `configureAndDrain` captures `val drainedCount` from `drainEndOfStreamInternal()` before entering the `isBypass` branch (`sonic.reset(); bypassMode = true`), returning `drainedCount` so the writer flushes those trailing syllables to `AudioTrack` before switching to zero-copy bypass for subsequent chunks. Explicit `inByteBuf.position(0); inByteBuf.limit(length * Short.SIZE_BYTES)` guarantees `SonicAudioProcessor.queueInput` receives exact PCM16 bytes without `flip()` zeroing `limit`.
4. **`AndroidAudioTrackAdapter` Init Order & Direct-Buffer Byte-Overflow Bounds**:
   - `[SRC]` Plan `:139,:183,:186,:188`, `AudioTrackStreamPlayer.kt:84-119`, `MossStreamingCodec.kt:191-210`:
   - Verified `track` initializes before `bufferSizeInFrames` and before `init { setStartThresholdInFrames(...) }`; `Int.MAX_VALUE / Float.SIZE_BYTES` and `Int.MAX_VALUE / Int.SIZE_BYTES` guarantee `capacityElements * SIZE_BYTES` cannot overflow `Int` in `ByteBuffer.allocateDirect(...)`; `computeTargetFlushFrames` clamps all steady-state tiers with `minOf(streamCap, 4/6/8)`.

#### Mental Simulation Matrix (S1–S6)

| Scenario | Status | Evidence & Notes |
| :--- | :---: | :--- |
| **S1 — Cold Start, Build & Toolchain** | `PASS` | `[SRC]` `app/build.gradle.kts:22-27,176,179`, `app/proguard-rules.pro:51-58,81-102`, Plan `:139`: `AndroidAudioTrackAdapter` property init order fixed (`track` before `bufferSizeInFrames`), `minSdk 26`, `media3-common:1.11.1` transitive via `media3-session:1.11.1`, zero Gradle/ProGuard/XML changes. |
| **S2 — Lifecycle, Process Death & Foreground Services** | `PASS` | `[SRC]` `TtsService.kt:310-313,449-466`, `VieNeuTtsBackend.kt:118-119,164,210-213`, Plan `:141-167`: Atomic refcount `release()`, per-utterance `UtteranceSession` (owning head tracking + `writerJob` + `eosDeferred`), and pause+flush-before-publish eliminate stale head poisoning and premature `onDone()` truncation on skip/pause/restart. |
| **S3 — Room 3 Database, Migrations & ZIP Backup/Restore** | `PASS` | `[SRC]` Plan `:33,:197-210`: Zero Room entities, DAOs, migrations, DataStore keys, or Backup/Restore files touched. |
| **S4 — Concurrency, Single-Source State & Cross-Task Flow** | `PASS` | `[SRC]` Plan `:141-167`, `VieNeuOnnxSynthesizer.kt:195-356`: Strictly non-nested leaf locks (`trackStateLock` and `session.accountingLock`), session-scoped `readMonotonicPlayedFrames(session)` and single-lock `bufferedLeadSeconds(speed)`, `attachWriterJob`, writer-local `SonicPcmTimeStretcher`, and `sessionMutex`-serialized ONNX/MOSS execution. |
| **S5 — Security, Cookies, WebView & Cleartext Boundary** | `PASS` | `[SRC]` `VieNeuModelManager.kt:92-97`, Plan `:32-34`: Offline-only audio DSP & ONNX inference; zero network/cookie/WebView/Manifest changes. |
| **S6 — Offline-First Resilience, DNS/DoH & Source Failures** | `PASS` | `[SRC]` `VieNeuTtsBackend.kt:66-89,135-153,216-224`: 100% offline VieNeu pipeline and all Vietnamese fallback messages preserved intact. |

#### Commands & Verification Performed
- `[ENV]` Read-only `@reviewer` subagent (no shell/write tools); re-read full Revision 3 plan (`:1-493`) including `### Independent Critic Pass`, verified all 5 Critic findings resolved against real source (`AudioTrackStreamPlayer.kt`, `VieNeuTtsBackend.kt`, `VieNeuOnnxSynthesizer.kt`, `VieNeuSampler.kt`, `MossStreamingCodec.kt`, `TtsService.kt`, `app/build.gradle.kts`), and ran fresh S1–S6 concurrency/lifecycle simulations.
- `CRITIC_REQUIRED yes` → escalating to a fresh Independent Critic `@reviewer` subagent for final `CRITIC_VERDICT: AGREE`.

[AWAITING_CRITIC]

### Independent Critic Pass (Run 2)

- **Reviewer**: @reviewer ([REVIEWER_MODEL: inherit]) — Independent Critic Mode (zero shared history)
- **Date**: 2026-12-09
- **Verify Plan**: `CRITIC_REQUIRED yes` (`.agents/scripts/plan-scope.js:15-16` matches `TtsService`), `PLAN_VERIFIED OK` (independently checked against `scripts/verify-plan.mjs:9-41`)
- **Verdict**: `CRITIC_VERDICT: DISAGREE_EVIDENCE`

#### Prior Findings Verification (Independent Critic Pass Run 1)

| # | Prior Critic Finding | Severity | Verification Status | Revision 3 Evidence |
| :-: | :--- | :---: | :---: | :--- |
| 1 | Cross-utterance `playbackHeadPosition` poisoning race & reset-before-flush ordering | `[MAJOR]` | `PASS` | `[SRC]` Plan `:67-69,:106,:141-161,:166,:221,:241,:278`: `lastRawHeadUnsigned` & `monotonicPlayedFrames` moved into per-utterance `UtteranceSession` under leaf `session.accountingLock` (player-wide `headLock` removed); `stopImmediate()`, `release()`, and overlapping `startUtterance()` execute `active.pause(); active.flush()` inside leaf `trackStateLock` strictly **before** releasing lock or publishing `currentSession = newSession`; `readMonotonicPlayedFrames(session)` & single-lock `bufferedLeadSeconds(speed)` re-check `!session.isClosed && session.generation == playbackGeneration.get()` inside `session.accountingLock`; `TC-06(d)` adds a deterministic latch test. |
| 2 | `writerJob` overwrite race under concurrent `startUtterance()` calls | `[MINOR]` | `PASS` | `[SRC]` Plan `:67-69,:141,:145,:147-151,:221,:241`: Player-wide `writerJob` eliminated; `UtteranceSession.attachWriterJob(job)` registers under `accountingLock` (cancelling `job` outside lock if already `isClosed`) and `session.close()` cancels outside lock. |
| 3 | `configureAndDrain()` active→bypass return value, `TC-05` active→bypass coverage, `inByteBuf` `position(0)/limit`, unused `drainScratch` | `[MINOR]` | `PASS` | `[SRC]` Plan `:90,:120,:125-132,:135,:216,:243,:277`: Returns non-zero `drainedCount` on every transition from active Sonic (including active `1.75x/0.9f` → bypass `1.0x/1.0x` verified in `TC-05`); `process()` sets explicit `inByteBuf.position(0); inByteBuf.limit(length * Short.SIZE_BYTES)` (never `flip()`); `drainScratch` removed in favor of direct read into `outputBuffer` with `ByteOrder.nativeOrder()`. |
| 4 | `ReusableKvSlot`/`codesBuf` byte-overflow cap, `computeTargetFlushFrames` small-cap clamp, `AndroidAudioTrackAdapter` property init order | `[MINOR]` | `PASS` | `[SRC]` Plan `:83,:139,:183,:186,:188,:219,:226,:229-230,:245`: Caps `ReusableKvSlot` at `Int.MAX_VALUE / Float.SIZE_BYTES` and `codesBuf` at `Int.MAX_VALUE / Int.SIZE_BYTES`; steady-state branches clamp with `minOf(streamCap, 4/6/8)`; `AndroidAudioTrackAdapter` declares `private val track: AudioTrack` before `override val bufferSizeInFrames`. |
| 5 | Corrupted duplicate `### Audit Run 2` spliced in Audit History | `[MINOR]` | `PASS` | `[SRC]` Plan `:284-545`: Audit History is clean and strictly linear (`Audit Run 1` `:288-364`, `Audit Run 2` `:366-421`, `Independent Critic Pass` `:423-493`, `Audit Run 3` `:495-545`). |

#### Fresh Findings

1. **`[MAJOR]` Priming Reused `AudioTrack` Directly via `writeBlocking()` While Native `mState == STATE_FLUSHED` Leaks Unflushed Ghost Audio on Pre-Roll Skip and Risks Non-Blocking `written == 0` Chunk-1 Drops**
   - **Evidence**:
     - `[SRC]` `app/src/main/java/com/personal/apptruyen/tts/TtsService.kt:449-456` & `app/src/main/java/com/personal/apptruyen/tts/vieneu/VieNeuTtsBackend.kt:119,164` & `app/src/main/java/com/personal/apptruyen/tts/vieneu/AudioTrackStreamPlayer.kt:96-114,324-338,450-459`: `TtsService` reuses a **single long-lived `AudioTrack`** across every paragraph, and every `VieNeuTtsBackend.speak()` calls `audioPlayer.stopImmediate()` (`active.pause(); active.flush()`) immediately before `audioPlayer.startUtterance()`.
     - `[SRC]` Plan `:18,:69,:94-95,:163-165,:221,:244,:276`: Revision 3 defers `active.play()` while writing pre-roll chunks directly into `AudioTrack` via `active.writeBlocking(...)` until `utteranceWrittenFrames >= effectivePreRollFrames` (`15,360` frames / `320 ms` at `<= 1.15x`, `21,600` frames / `450 ms` at `> 1.15x`).
     - `[URL]` AOSP `frameworks/av/media/libaudioclient/AudioTrack.cpp` (`AudioTrack::flush()`, `AudioTrack::flush_l()`, `AudioTrack::obtainBuffer()`) & `frameworks/av/services/audioflinger/Tracks.cpp` (`AudioFlinger::PlaybackThread::Track::flush()`):
       1. `AudioTrack::flush_l()` transitions native `mState = STATE_FLUSHED`, and `AudioTrack::flush()` begins with:
          ```cpp
          if (mState == STATE_ACTIVE || mState == STATE_FLUSHED) {
              return; // silent no-op!
          }
          ```
          Writing PCM into a `STATE_FLUSHED` track advances `mCblk` (`mRear`/`mReleased`) without transitioning `mState` out of `STATE_FLUSHED`, and `AudioTrack::pause()` is also a no-op when `mState != STATE_ACTIVE`.
       2. `AudioTrack::obtainBuffer()` overrides blocking mode whenever the track is not active:
          ```cpp
          // Non-blocking if track is stopped or paused.
          if (mState != STATE_ACTIVE) {
              requested = &ClientProxy::kNonBlocking;
          }
          ```
          Meanwhile `AudioFlinger::PlaybackThread::Track::flush()` skips `mServerProxy->flushBufferIfNeeded()` when `playbackThread->isTrackActive(this)` is still `true` (immediately after `pause()` sets `PAUSING`, before MixerThread's next mix cycle runs `prepareTracks_l()`), deferring `mFront` advancement asynchronously.
   - **Concrete Failure Traces**:
     1. **Skip / Pause During 320–450 ms Pre-Roll Window → Unflushed Ghost Audio + Premature Truncation of Next Paragraph**:
        - Utterance 1 plays (`mState = STATE_ACTIVE`). User skips to Utterance 2 → `stopImmediate()` executes `pause(); flush()` → native `mState = STATE_FLUSHED`.
        - Utterance 2 starts (`play()` deferred, so `mState` remains `STATE_FLUSHED`). Chunk 1 (`4–6` MOSS frames → `~10,971–16,457` output frames at `1.4x`, `< 21,600` pre-roll) is written directly into `AudioTrack` via `writeBlocking(...)`. `mState` remains `STATE_FLUSHED`.
        - User skips again (e.g., Pocket Mode double-press / skimming paragraphs) or pauses **before Chunk 2 triggers `play()`**: `stopImmediate()` runs `pause()` (no-op) and `flush()` → hits `if (mState == STATE_ACTIVE || mState == STATE_FLUSHED) return;` → **does NOT flush Utterance 2's `10,971–16,457` primed frames**!
        - When Utterance 3 writes its pre-roll and calls `play()`, AudioFlinger plays `229–343 ms` of aborted Utterance 2 at the start of Utterance 3, AND Utterance 3's `playbackHeadPosition` advances across those ghost frames so `finishUtteranceAndAwaitDrain()` returns `229–343 ms` early, cutting off the final words of Utterance 3.
     2. **Full-Buffer Skip → `kNonBlocking` `WOULD_BLOCK` → Silent Chunk-1 Drop**:
        - Because `MAX_BUFFERED_LEAD_SECONDS = 3.5f > 2.0s` `AudioTrack` capacity, steady-state playback routinely keeps the `96,000`-frame shared buffer full (`filled == mFrameCount`).
        - After `stopImmediate()` (`pause()` + `flush()` while `isTrackActive == true`), `mFront` is not reset until `MixerThread` runs `prepareTracks_l()`. If Utterance 2 calls `writeBlocking()` while `mState == STATE_FLUSHED` before `MixerThread` clears `mFront`, `obtainBuffer()` forces `kNonBlocking`, returns `WOULD_BLOCK` (JNI returns `0`), and `AudioTrackStreamPlayer`'s `if (written <= 0) return` path (`AudioTrackStreamPlayer.kt:333-336`) silently drops Utterance 2's opening chunk.
   - **Required Plan Update**:
     - **Buffer pre-roll in writer-local Kotlin memory (`preRollQueue: ArrayDeque<ShortArray>`, max `~30–43 KB`) instead of writing to an unstarted/`STATE_FLUSHED` `AudioTrack`**:
       1. When `!trackStarted`, after atomically recording `inputFramesProcessed += inLen; speechOutputFramesPending += outLen` under `session.accountingLock`, enqueue an owned `ShortArray` into `preRollQueue` (copying `buf.copyOf(outLen)` whenever `buf === stretcher.outputShorts` to avoid buffer aliasing across `configureAndDrain`/`process` calls; bypass `cmd.samples` can be queued directly) and accumulate `preRollFrames += outLen`.
       2. As soon as `preRollFrames >= effectivePreRollFrames`, call `trackStarted = startTrackIfNeeded(session.generation)` (`active.play()`, transitioning native `mState` cleanly to `STATE_ACTIVE` with `mPosition = 0` and blocking `kForever` writes enabled) **strictly BEFORE** draining `preRollQueue` into `active.writeBlocking(...)` in one `< 1 ms` burst (well above `startThresholdInFrames = 4,800`, eliminating startup underruns without ever touching `AudioTrack` in `STATE_FLUSHED`).
       3. Inside `AudioCommand.EndOfStream`: drain `stretcher.drainEndOfStream()` once (if `drained > 0`, add to `speechOutputFramesPending` and append copy to `preRollQueue` if `!trackStarted`, or write directly if `trackStarted`); if `preRollQueue.isEmpty() && session.snapshotSpeechWritten() <= 0L` → empty-utterance guard (`session.completeEos(0L); continue`, never calling `play()` or writing); otherwise if `!trackStarted`, call `trackStarted = startTrackIfNeeded(session.generation)` **before** flushing `preRollQueue` to `AudioTrack`; then capture `targetSpeechFrames = session.snapshotSpeechWritten()`, guard `if (targetSpeechFrames <= 0L) { session.completeEos(0L); continue }`, pad `< bufferSizeInFrames` with reusable `4,096`-short zero chunks if `trackStarted`, and complete `session.completeEos(targetSpeechFrames)`.
       4. In the writer's `finally` block (before `stretcher.reset()` / `session.close()`), release any remaining un-written `preRollFrames` from `session.speechOutputFramesPending` and clear `preRollQueue` so abort/skip during pre-roll discards queued audio cleanly with **zero writes to `AudioTrack`**.
     - Update `TC-04` (`Plan :276`) to assert: (a) after chunk 1 (`< 21,600`), neither `play()` nor `writeBlocking()` has been called; once chunk 2 crosses `21,600`, `play()` is recorded strictly before the first `writeBlocking()`; and add a pre-roll abort sub-case confirming `stopImmediate()` after chunk 1 (`< 21,600`) results in `0` `writeBlocking()` calls and zero ghost frames on the next utterance.

#### Independently Verified Clean Attack Vectors (Critic Floor >= 3)

1. **Strictly Non-Nested Leaf Lock Graph, `UtteranceSession` Isolation & Cancellation Disambiguation (`AudioTrackStreamPlayer`)**:
   - `[SRC]` Plan `:67-69,:141-161,:166`, `AudioTrackStreamPlayer.kt:254-278,469-484`, `VieNeuTtsBackend.kt:118-119,164,186,210-215`:
   - Verified `trackStateLock` and `session.accountingLock` are strictly non-nested leaf locks (never held together, never held across `writeBlocking()`, `getPlaybackHeadPosition()`, or any suspend call; `session.close()` always executes outside `trackStateLock`), preserving linearizable atomic refcount `release()` without deadlock or lock inversion. Verified `active.pause(); active.flush()` completes inside `trackStateLock` before publishing `currentSession = newSession`, isolating stale pre-flush `getPlaybackHeadPosition()` reads from Utterance 2. Verified `finishUtteranceAndAwaitDrain()`'s `catch (CancellationException) { currentCoroutineContext().ensureActive() }` rethrows caller cancellation (blocking spurious `onDone`) while returning cleanly on `session.close()`.
2. **`SonicPcmTimeStretcher` Media3 `1.11.1` Lifecycle, Active→Bypass Tail Drain & Soft-Knee Limiter Math**:
   - `[SRC]` `app/build.gradle.kts:176`, `TtsService.kt:24-25`, Plan `:112-136,:273-275,:277`, `[URL]` AndroidX Media3 `SonicAudioProcessor` & `androidx/media#3623`:
   - Verified `media3-session:1.11.1` transitively provides `media3-common:1.11.1` (`SonicAudioProcessor`, `flush(AudioProcessor.StreamMetadata.DEFAULT)`, pure Java + NIO usable in pure JVM JUnit 5). Verified `floatToPcm16SoftLimit` is `C^1`-continuous at `0.85f` (`f'(0.85-) == f'(0.85+) == 1.0`), strictly bounded `< 0.96 * 32767 = 31,457`, and maps `NaN`/`±Inf` to `0`. Verified idempotent `configureAndDrain()` prevents per-chunk WSOLA flushes while draining active Sonic tails across both active→active and active→bypass transitions; explicit `inByteBuf.position(0); limit(length * Short.SIZE_BYTES)` avoids `flip()` zero-limit bug; single-call `queueEndOfStream()` + bounded drain prevents Media3 `#3623` (`pitch < 1.0f` infinite EOS loop).
3. **ONNX Runtime `1.32.0` Ping-Pong KV Aliasing, `sessAc` Thread Cap, `MossStreamingCodec` & `VieNeuSampler` Semantics**:
   - `[SRC]` `VieNeuOnnxSynthesizer.kt:38-44,115-159,195-356,435-735`, `MossStreamingCodec.kt:64-127,184-288`, `VieNeuModels.kt:85-107`, `VieNeuSampler.kt:42-56,127-320`, `VieNeuTtsBackend.kt:181-206`, `VieNeuTtsBackendTest.kt:40-46,127-199`, `[URL]` ONNX Runtime Java `OnnxTensor.createTensor`:
   - Verified ping-pong A/B KV banks prevent aliasing between input `OnnxTensor` direct buffers and output copy targets in `sessDec`/`sessAc`; `Int.MAX_VALUE / Float.SIZE_BYTES` and `Int.MAX_VALUE / Int.SIZE_BYTES` prevent `allocateDirect` byte-size `Int` overflow while `clear() -> put -> flip()` satisfies `OnnxTensor` `remaining() == elemCount` (`rewind()` preserves `limit`); `localNumHiddenLayers = 1` confirms `minOf(effectiveThreads, 2)` is safe for `sessAc`; `MossStreamingCodec.decodeFrames` executes strictly under `sessionMutex`; 7-arg `IVieNeuSynthesizer.synthesizeStream` has zero Kotlin overload ambiguity; `VieNeuSampler.matVecTranspose` 4-acc loop bounds and `SamplerScratch` lazy grow / `0 until vSize` `argmax` / `topVal[0 until k]` reset preserve exact reference parity; `TC-01`–`TC-10` strengthen assertions with zero anti-gaming violations.

#### Mental Simulation Matrix (S1–S6)

| Scenario | Status | Evidence & Notes |
| :--- | :---: | :--- |
| **S1 — Cold Start, Build & Toolchain** | `PASS` | `[SRC]` `app/build.gradle.kts:22-27,176,179`, `app/proguard-rules.pro:51-58,81-102`, Plan `:139`: `AndroidAudioTrackAdapter` init order fixed (`track` before `bufferSizeInFrames`), `minSdk 26`, `media3-common:1.11.1` transitive via `media3-session:1.11.1`, zero Gradle/ProGuard/XML changes. |
| **S2 — Lifecycle, Process Death & Foreground Services** | `FAIL` | `[SRC]` `TtsService.kt:449-456`, `VieNeuTtsBackend.kt:119,164`, Plan `:18,:94-95,:163-165`, `[URL]` AOSP `AudioTrack.cpp` / `Tracks.cpp`: Atomic refcount `release()` and `UtteranceSession` head isolation are sound, but **Finding 1 (`[MAJOR]`)** writes pre-roll directly to a reused `AudioTrack` in `STATE_FLUSHED`, causing ghost audio and premature truncation when skipping/pausing during the 320–450 ms pre-roll window. |
| **S3 — Room 3 Database, Migrations & ZIP Backup/Restore** | `PASS` | `[SRC]` Plan `:33,:197-210`: Zero Room entities, DAOs, migrations, DataStore keys, or Backup/Restore files touched. |
| **S4 — Concurrency, Single-Source State & Cross-Task Flow** | `FAIL` | `[SRC]` `AudioTrackStreamPlayer.kt:333-336`, Plan `:18-19,:163-165`, `[URL]` AOSP `AudioTrack.cpp` / `Tracks.cpp`: Non-nested leaf locks, `UtteranceSession`, and ONNX/MOSS `sessionMutex` are sound, but **Finding 1 (`[MAJOR]`)** exposes non-blocking `WOULD_BLOCK` (`written == 0`) chunk-1 drops after full-buffer `pause(); flush()` when writing before `play()`. |
| **S5 — Security, Cookies, WebView & Cleartext Boundary** | `PASS` | `[SRC]` `VieNeuModelManager.kt:92-97`, Plan `:32-34`: Offline-only audio DSP & ONNX inference; zero network/cookie/WebView/Manifest changes. |
| **S6 — Offline-First Resilience, DNS/DoH & Source Failures** | `PASS` | `[SRC]` `VieNeuTtsBackend.kt:66-89,135-153,216-224`: 100% offline VieNeu pipeline and all Vietnamese fallback messages preserved intact. |

#### Commands & Verification Performed
- `[ENV]` Read-only brand-new Independent Critic `@reviewer` subagent (zero shared history, no shell/write tools); independently read the full Revision 3 plan (`:1-545`), `scripts/verify-plan.mjs`, `.agents/scripts/plan-scope.js`, and all 14 real source/test/config files (`AudioTrackStreamPlayer.kt`, `VieNeuTtsBackend.kt`, `VieNeuOnnxSynthesizer.kt`, `VieNeuSampler.kt`, `MossStreamingCodec.kt`, `VieNeuModels.kt`, `VieNeuModelManager.kt`, `VieNeuTextChunker.kt`, `TtsService.kt`, `TtsModule.kt`, `app/build.gradle.kts`, `app/proguard-rules.pro`, `AudioTrackStreamPlayerTest.kt`, `VieNeuTtsBackendTest.kt`, `VieNeuSamplerTest.kt`, `VieNeuModelManagerTest.kt`), and verified Media3 `SonicAudioProcessor`, ONNX Runtime `OnnxTensor`, and AOSP `AudioTrack.cpp` / `AudioTrackShared.cpp` / `Tracks.cpp` state-machine contracts via `search_web`.

CRITIC_VERDICT: DISAGREE_EVIDENCE

### Audit Run 4

- **Reviewer**: @reviewer ([REVIEWER_MODEL: inherit]) — Primary Pass (Re-Audit of Revision 4 after Independent Critic Pass Run 2)
- **Date**: 2026-12-09
- **Verify Plan**: `CRITIC_REQUIRED yes`, `PLAN_VERIFIED OK` (verified against `scripts/verify-plan.mjs:9-41` and `.agents/scripts/plan-scope.js:15-16`)
- **Verdict**: `[AWAITING_CRITIC]`

#### Prior Findings Verification (Independent Critic Pass Run 2)

| # | Independent Critic Run 2 Finding | Severity | Verification Status | Revision 4 Evidence |
| :-: | :--- | :---: | :---: | :--- |
| 1 | Priming reused `AudioTrack` directly via `writeBlocking()` while native `mState == STATE_FLUSHED` leaks ghost audio on pre-roll skip and risks `kNonBlocking` `WOULD_BLOCK` (`written == 0`) chunk-1 drops | `[MAJOR]` | `PASS` | `[SRC]` Plan `:18,:87-103,:160,:163-169,:223,:246,:278,:280`: Pre-roll is now buffered exclusively in writer-local Kotlin `preRollQueue: ArrayDeque<ShortArray>` (`~30–43 KB`, owned copies) with **zero `AudioTrack.writeBlocking()` calls while stopped/`STATE_FLUSHED`**; `flushPreRollAndStart(session)` invokes `startTrackIfNeeded(session.generation)` (`active.play()` under `trackStateLock`) strictly **before** bursting `preRollQueue` into `AudioTrack`; writer `finally` releases remaining `preRollFrames` from `session.speechOutputFramesPending` and clears `preRollQueue`; `EndOfStream` guards `preRollQueue.isEmpty() && session.snapshotSpeechWritten() <= 0L` before `flushPreRollAndStart` and `targetSpeechFrames <= 0L` before `4,096`-short zero-padding; `TC-04` verifies zero `play()`/`writeBlocking()` before threshold, `play()` strictly before first `writeBlocking()`, and `(d)` pre-roll abort isolation; `TC-06(a)` enqueues `16,000` frames (`> effectivePreRoll = 12,000` on `24,000`-frame adapter) so the writer enters `WRITE_BLOCKING` deterministically. |

#### Fresh Findings
None (`0 [BLOCKER]`, `0 [MAJOR]`, `0 [MINOR]`).

#### Attempted Attack Vectors (Critic Floor >= 3 — All Verified Clean)

1. **`preRollQueue` / `speechOutputFramesPending` Zero-Double-Release & Zero-Leak Proof**:
   - `[SRC]` Plan `:88,:160,:166-167,:169`:
   - Verified frame ownership invariant `session.speechOutputFramesPending == sum(preRollQueue) + activeWriteUnwritten` across all 4 abort points:
     1. **`startTrackIfNeeded` returns `false`**: nothing popped; `preRollFrames` equals full queued total; writer `finally` calls `session.releaseUnwrittenOutput(preRollFrames)` once and clears `preRollQueue` → `pending == 0`.
     2. **Mid-burst abort inside `flushPreRollAndStart`**: each `chunk` is popped and `preRollFrames -= chunk.size` runs **before** calling `writeSpeechShortsToTrack(session, chunk, chunk.size)`. Ownership of `chunk` transfers exclusively to `writeSpeechShortsToTrack`, whose `finally` releases only `(chunk.size - written)` for that chunk; unpopped chunks remain in `preRollFrames` and are released once in writer `finally` → `written + writeFinallyReleased + writerFinallyReleased == totalQueued` (zero double-release, zero leak).
     3. **Pre-roll abort before threshold (`TC-04(d)`)**: writer `finally` releases `preRollFrames`, clears `preRollQueue`, with `0` `play()` and `0` `writeBlocking()` calls on `AudioTrack`.
     4. **Implementation hygiene check**: ensure all 3 pre-roll append sites (`configureAndDrain` when `drained > 0`, `process` when `outLen > 0`, and `EndOfStream` when `drained > 0` while `!trackStarted`) update `preRollFrames += chunk.size` uniformly (e.g., via a shared writer-local `enqueuePreRoll(chunk)` helper), and check `if (!trackStarted && preRollFrames >= effectivePreRollFrames)` after `configureAndDrain` + `process` so a mid-pre-roll speed-change drain crossing threshold starts playback immediately even if `process()` returns `0` lookahead frames.
2. **Owned-Copy Aliasing Check Across `configureAndDrain()`, `process()`, and `drainEndOfStream()`**:
   - `[SRC]` Plan `:94,:98,:121,:130-136,:160,:169`:
   - Verified every `ShortArray` appended to `preRollQueue` is owned: `configureAndDrain()` and `drainEndOfStream()` append `stretcher.outputShorts.copyOf(drained)`, active `process()` appends `buf.copyOf(outLen)` whenever `buf === stretcher.outputShorts || outLen != buf.size`, and bypass `process()` queues `cmd.samples` directly (an immutable per-chunk `ShortArray` freshly created in `enqueuePcm()`). No subsequent `SonicPcmTimeStretcher` call can overwrite queued pre-roll frames.
3. **`TC-04` & `TC-06` Consistency Under Kotlin `preRollQueue` + `AudioTrackStreamPlayerTest` Compatibility**:
   - `[SRC]` Plan `:278,:280`, `AudioTrackStreamPlayerTest.kt:118-195`:
   - Verified `TC-06(a)` (`24,000`-frame adapter → `effectivePreRoll = minOf(15_360, 12_000) = 12,000`, enqueuing `16,000` frames at `1.0x`) deterministically crosses pre-roll, calls `play()`, and enters `writeBlocking()` before `release()` exercises `pause` → `flush` → deferred `release`. Verified `TC-06(b)` (`48,000` frames at `1.0x`) maintains exact `bufferedLeadSeconds(1.0f) == 1.0f ± 0.01f` across queued-in-channel, queued-in-`preRollQueue`, and writing-to-adapter states without double-counting. Verified `TC-04(a)–(d)` cover deferral, short-utterance `play()`-before-burst + chunked zero-pad drain, empty-utterance zero-call guard, and pre-roll abort isolation.
4. **End-to-End Empty & Ultra-Short Utterance `EndOfStream` Verification**:
   - `[SRC]` Plan `:97-103,:168-169`, `VieNeuTtsBackend.kt:170-171,210`:
   - Verified 0-chunk utterances short-circuit at `!session.hasEnqueuedInput()` (`:168`) and inside writer `EndOfStream` (`preRollQueue.isEmpty() && session.snapshotSpeechWritten() <= 0L`); verified ultra-short utterances whose only samples arrive from `drainEndOfStream()` append to `preRollQueue`, trigger `flushPreRollAndStart` (`play()` strictly before write), pad `< bufferSizeInFrames` with `4,096`-short zero chunks, and complete `eosDeferred(targetSpeechFrames)` without `break`ing out of the writer channel loop.

#### Mental Simulation Matrix (S1–S6)

| Scenario | Status | Evidence & Notes |
| :--- | :---: | :--- |
| **S1 — Cold Start, Build & Toolchain** | `PASS` | `[SRC]` `app/build.gradle.kts:22-27,176,179`, `app/proguard-rules.pro:51-58,81-102`, Plan `:140`: `AndroidAudioTrackAdapter` property init order clean, `minSdk 26`, `media3-common:1.11.1` transitive via `media3-session:1.11.1`, zero Gradle/ProGuard/XML changes. |
| **S2 — Lifecycle, Process Death & Foreground Services** | `PASS` | `[SRC]` `TtsService.kt:310-313,449-466`, `VieNeuTtsBackend.kt:118-119,164,210-213`, Plan `:142-169`: Zero writes to `AudioTrack` in `STATE_FLUSHED` eliminate ghost audio & premature truncation on pre-roll skip; atomic refcount `release()`, `UtteranceSession` head/`writerJob` isolation, and pause+flush-before-publish preserved intact. |
| **S3 — Room 3 Database, Migrations & ZIP Backup/Restore** | `PASS` | `[SRC]` Plan `:33,:199-212`: Zero Room entities, DAOs, migrations, DataStore keys, or Backup/Restore files touched. |
| **S4 — Concurrency, Single-Source State & Cross-Task Flow** | `PASS` | `[SRC]` Plan `:142-169`, `VieNeuOnnxSynthesizer.kt:195-356`: `active.play()` strictly before first `writeBlocking()` eliminates `kNonBlocking` `WOULD_BLOCK` chunk-1 drops after full-buffer flush; strictly non-nested leaf locks (`trackStateLock` and `session.accountingLock`), zero-double-release `preRollQueue` accounting, writer-local `SonicPcmTimeStretcher`, and `sessionMutex`-serialized ONNX/MOSS execution. |
| **S5 — Security, Cookies, WebView & Cleartext Boundary** | `PASS` | `[SRC]` `VieNeuModelManager.kt:92-97`, Plan `:32-34`: Offline-only audio DSP & ONNX inference; zero network/cookie/WebView/Manifest changes. |
| **S6 — Offline-First Resilience, DNS/DoH & Source Failures** | `PASS` | `[SRC]` `VieNeuTtsBackend.kt:66-89,135-153,216-224`: 100% offline VieNeu pipeline and all Vietnamese fallback messages preserved intact. |

#### Commands & Verification Performed
- `[ENV]` Read-only `@reviewer` subagent (no shell/write tools); re-read full Revision 4 plan (`:1-295, :495-631`) including `### Independent Critic Pass (Run 2)`, verified complete resolution of the `STATE_FLUSHED` pre-roll `[MAJOR]` finding, proved zero-double-release accounting & owned-copy isolation for `preRollQueue`, verified `TC-04` and `TC-06(a)–(d)` consistency against `AudioTrackStreamPlayerTest.kt`, and ran S1–S6 mental simulations.
- `CRITIC_REQUIRED yes` → escalating to a fresh Independent Critic `@reviewer` subagent for final `CRITIC_VERDICT: AGREE`.

[AWAITING_CRITIC]

### Independent Critic Pass (Run 3)

- **Reviewer**: @reviewer ([REVIEWER_MODEL: inherit]) — Independent Critic Mode (zero shared history)
- **Date**: 2026-12-09
- **Verify Plan**: `CRITIC_REQUIRED yes` (`.agents/scripts/plan-scope.js:15-16` matches `TtsService`), `PLAN_VERIFIED OK` (independently checked against `scripts/verify-plan.mjs:9-41` and `.agents/scripts/plan-scope.js:21-22,34-111`)
- **Verdict**: `CRITIC_VERDICT: AGREE`

#### Prior Findings Verification (Independent Critic Pass Run 2 & Revision 4)

| # | Prior Finding | Severity | Verification Status | Revision 4 Evidence |
| :-: | :--- | :---: | :---: | :--- |
| 1 | Priming reused `AudioTrack` via `writeBlocking()` while native `mState == STATE_FLUSHED` leaks unflushed ghost audio on pre-roll skip and risks `kNonBlocking` `WOULD_BLOCK` (`written == 0`) chunk-1 drops | `[MAJOR]` | `PASS` | `[SRC]` `TtsService.kt:449-456`, `VieNeuTtsBackend.kt:119,164`, `AudioTrackStreamPlayer.kt:131-139,319-339`, Plan `:18,:87-103,:160,:163-169,:223,:246,:278,:280`: Pre-roll is buffered exclusively in writer-local Kotlin `preRollQueue: ArrayDeque<ShortArray>` (`~30–43 KB` owned copies) with zero `AudioTrack.writeBlocking()` calls while stopped/`STATE_FLUSHED`. `flushPreRollAndStart(session)` invokes `startTrackIfNeeded(session.generation)` (`active.play()` under `trackStateLock`) strictly before popping and bursting `preRollQueue` via `writeSpeechShortsToTrack`; writer `finally` releases remaining `preRollFrames` from `session.speechOutputFramesPending` and clears `preRollQueue`; `EndOfStream` guards empty utterances (`preRollQueue.isEmpty() && session.snapshotSpeechWritten() <= 0L`) before `play()` and `targetSpeechFrames <= 0L` before reusable `4,096`-short zero-padding. `TC-04(a)–(d)` and `TC-06(a)` deterministically cover deferral, `play()`-before-first-write ordering, pre-roll abort isolation, and `WRITE_BLOCKING` release entry. |
| 2 | Cross-utterance `playbackHeadPosition` poisoning, `writerJob` overwrite, active→bypass Sonic drain, direct-buffer byte-overflow caps, and `AndroidAudioTrackAdapter` property init order (Prior Critic Run 1) | `[MAJOR]` / `[MINOR]` | `PASS` | `[SRC]` `AudioTrackStreamPlayer.kt:81-119,238-251,280-317,450-526`, `MossStreamingCodec.kt:191-210`, `VieNeuOnnxSynthesizer.kt:259-270`, Plan `:121-136,:140-169,:183-190,:279-280`: Verified all Revision 3 fixes remain intact in Revision 4 with zero regression. |

#### Fresh Findings
None (`0 [BLOCKER]`, `0 [MAJOR]`, `0 [MINOR]`).

#### Independently Verified Adversarial Attack Vectors (Critic Floor >= 3)

1. **AOSP `AudioTrack` `STATE_FLUSHED` `getPlaybackHeadPosition()` & API 26–30 `FS_FILLING` Start-Threshold Attack**:
   - `[SRC]` `AudioTrackStreamPlayer.kt:81-139`, `VieNeuTtsBackend.kt:186,210,293`, Plan `:17-19,:140,:155-169`, `[URL]` AOSP `frameworks/av/media/libaudioclient/AudioTrack.cpp` (`AudioTrack::getPosition()`, `AudioTrack::start()`) & `frameworks/av/services/audioflinger/Tracks.cpp` (`Track::isReady()`):
   - Verified whether reading `getPlaybackHeadPosition()` during Kotlin `preRollQueue` accumulation (while native `mState == STATE_FLUSHED` after `pause(); flush()`) could return Utterance 1's stale head before `play()`: AOSP `AudioTrack::getPosition()` explicitly forces `*position = (mState == STATE_STOPPED || mState == STATE_FLUSHED) ? 0 : updateAndGetPosition_l()`, and `AudioTrack::start()` synchronously resets `mProxy->setEpoch(mProxy->getEpoch() - mProxy->getPosition())` under `mLock` before `play()` returns.
   - Verified `AndroidAudioTrackAdapter.play()` (`AudioTrackStreamPlayer.kt:133`): after `pause(); flush()`, Java `track.playState` is `PLAYSTATE_PAUSED != PLAYSTATE_PLAYING`, so `track.play()` always fires.
   - Verified API 26–30 (`< Build.VERSION_CODES.S`, where `setStartThresholdInFrames` is unavailable and AudioFlinger `FS_FILLING` requires `framesReady() >= mFrameCount = 96,000` = `2.0s`): because `VieNeuTtsBackend.MAX_BUFFERED_LEAD_SECONDS = 3.5f > 2.0s`, long utterances reach `96,000` frames well before pacing suspends (zero deadlock), and short/medium utterances (`< bufferSizeInFrames`) are zero-padded up to `bufferSizeInFrames` in `EndOfStream` before `eosDeferred` completes, so `isReady()` is already `true` when drain polling begins. (Implementation reminder: update `minBufFrames` at `AudioTrackStreamPlayer.kt:117` from `Float.SIZE_BYTES` to `Short.SIZE_BYTES` alongside the `PCM_16BIT` migration.)

2. **`preRollQueue` Ownership Transfer, Strictly Non-Nested Leaf Locks & Pinned Atomic Refcount Attack (`AudioTrackStreamPlayer`)**:
   - `[SRC]` `AudioTrackStreamPlayer.kt:254-278,450-500`, `AudioTrackStreamPlayerTest.kt:89-195`, Plan `:67-69,:87-108,:142-169`:
   - Verified exact accounting partition `session.speechOutputFramesPending == preRollFrames + activeWriteUnwritten`: `flushPreRollAndStart(session)` removes each owned chunk and decrements `preRollFrames -= chunk.size` immediately before transferring ownership to `writeSpeechShortsToTrack(session, chunk, chunk.size)` (whose `finally` releases only `chunk.size - written`), while unpopped chunks stay in `preRollFrames` and are released once in the writer coroutine's `finally` before `preRollQueue.clear()`, `stretcher.reset()`, and `session.close()`. Zero double-release and zero leaked pending frames under `startTrackIfNeeded() == false`, mid-burst `stopImmediate()`, `writeBlocking() <= 0`, or pre-roll abort.
   - Verified `trackStateLock` and `session.accountingLock` are strictly non-nested leaf locks never held across `writeBlocking()`, `getPlaybackHeadPosition()`, or any suspend call (`session.close()` and `job.cancel()` always execute outside locks). Verified concurrent `startUtterance()` + `stopImmediate()` is race-free via `UtteranceSession.attachWriterJob(job)` (which cancels `job` outside lock if `isClosed`) and `active.pause(); active.flush()` completing inside `trackStateLock` strictly before publishing `currentSession = newSession`.
   - Verified linearizable atomic refcount (`activeTrackOps`/`releaseRequested`/`trackReleased`) guarantees non-blocking idempotent `release()` on Main thread with strict `pause` → `flush` → deferred `release` ordering.

3. **`SonicPcmTimeStretcher` Media3 `1.11.1` Pure-JVM Safety, Active→Bypass Tail Drain & `C^1` Limiter Math Attack**:
   - `[SRC]` `app/build.gradle.kts:176,186-205`, `TtsService.kt:24-25`, Plan `:113-137,:216-219,:275-277,:279`, `[URL]` AndroidX Media3 `1.11.1` `SonicAudioProcessor`, `AudioProcessor.StreamMetadata.DEFAULT`, `Util.getPcmFrameSize`, & `androidx/media#3623`:
   - Verified `media3-session:1.11.1` transitively provides `media3-common:1.11.1` (`androidx.media3.common.audio.SonicAudioProcessor` + `flush(AudioProcessor.StreamMetadata.DEFAULT)`), and `Util`/`SonicAudioProcessor` rely only on pure Java, `java.nio`, and static `Build` fields (safe in pure JVM JUnit 5 without Robolectric).
   - Verified `configureAndDrain(speed, pitch)` early-returns `0` when unchanged (`< 0.005f`), preserving WSOLA state across 4–10 frame chunks, and drains + returns `drainedCount` on every active→active and active→bypass transition; explicit `inByteBuf.position(0); inByteBuf.limit(length * Short.SIZE_BYTES)` avoids `flip()` zeroing limit after `asShortBuffer().put()`; single-call `queueEndOfStream()` + bounded drain (`MAX_EOS_DRAIN_ITERS = 256`) defeats Media3 `#3623` (`pitch < 1.0f` repeated-EOS infinite silence).
   - Verified `floatToPcm16SoftLimit` math: `0.891f` (`-1.002 dBFS`), linear `|scaled| <= 0.85f` (`0.5f -> 14,598` matching `TC-03`), `C^1` continuous at `0.85f` (`f'(0.85-) == f'(0.85+) == 1.0`), strictly bounded `< 0.96 * 32767 = 31,457` (`< 31,458`) with zero sign flip/wrap, and `!isFinite() -> 0`.

4. **ONNX Runtime `1.32.0` Ping-Pong KV Aliasing, `sessAc` Thread Cap, `MossStreamingCodec` & `VieNeuSampler` Parity Attack**:
   - `[SRC]` `VieNeuOnnxSynthesizer.kt:38-44,85-162,164-358,435-735`, `MossStreamingCodec.kt:64-127,184-288`, `VieNeuModels.kt:85-107`, `VieNeuSampler.kt:12-69,127-320`, `[URL]` ONNX Runtime Java `OnnxTensor.createTensor`:
   - Verified per-stream ping-pong banks A/B prevent input/output buffer aliasing during `sessDec.run` and `sessAc.run` while releasing direct buffers after each utterance (zero idle native RAM retention); `Int.MAX_VALUE / Float.SIZE_BYTES` and `Int.MAX_VALUE / Int.SIZE_BYTES` prevent `ByteBuffer.allocateDirect` byte-size `Int` overflow; `clear() -> put -> flip()` (with `rewind()` preserving `limit`) guarantees `isDirect && nativeOrder && position == 0 && limit == elemCount && remaining == elemCount`.
   - Verified `VieNeuModels.kt:89` (`localNumHiddenLayers = 1`, `hiddenSize = 768`) justifies dedicated `acousticOptions` capped at `minOf(effectiveThreads, 2)` closed independently in `finally`; `MossStreamingCodec.decodeFrames` stays strictly serialized under `sessionMutex`.
   - Verified `VieNeuSampler.matVecTranspose` 4-acc loop bounds (`limit = cols - 3`) are exact for all `cols >= 0` (`1, 3, 7, 768`), `RepetitionHistory.countsFor` + `sampleWithCounts` matches `activeTokens` + `sample` bit-for-bit, `SamplerScratch.ensureCapacity(vSize, k)` handles `topK <= 0 || topK >= vSize`, resets `topVal[0 until k]`, and bounds greedy `argmax(work, vSize)` to `0 until vSize`.

5. **Overload Resolution, `VieNeuTtsBackend` Wiring & Test Contract Anti-Gaming Attack (`TC-01`–`TC-10`)**:
   - `[SRC]` `VieNeuOnnxSynthesizer.kt:38-44`, `VieNeuTtsBackend.kt:40-41,66-89,135-153,181-224,242-252`, `VieNeuTtsBackendTest.kt:40-46,104-239`, `VieNeuSamplerTest.kt:11-140`, `AudioTrackStreamPlayerTest.kt:89-195`, `docs/plans/README.md` / `.agents/rules/06-docs.md`:
   - Verified 7-arg `IVieNeuSynthesizer.synthesizeStream` (no defaults on `playbackSpeed` & `bufferedLeadSecondsProvider`) has zero Kotlin overload ambiguity with the preserved 5-arg overload, and `bufferedLeadSecondsProvider` (`Dispatchers.Default`) never touches `trackStateLock` or blocks `sessionMutex`.
   - Verified all 10 Test Contract items (`TC-01`–`TC-10`) strengthen assertions with zero anti-gaming violations or Mirror Tests (`TC-10` starts `simulatedLeadSeconds = 6.0f, leadDecayStep = 2.0f` so both live provider wiring `6.0 -> 4.0` and `> 3.5s` pacing suspension `4.0 -> 2.0` execute deterministically), all Vietnamese fallback strings remain untouched, and all 14 declared file paths satisfy `verify-plan.mjs` and `06-docs.md`.

#### Mental Simulation Matrix (S1–S6)

| Scenario | Status | Evidence & Notes |
| :--- | :---: | :--- |
| **S1 — Cold Start, Build & Toolchain** | `PASS` | `[SRC]` `app/build.gradle.kts:22-27,176,179`, `app/proguard-rules.pro:51-58,81-102`, Plan `:140`: `minSdk 26`, `compileSdk 36`, `media3-common:1.11.1` transitive via `media3-session:1.11.1`, `AndroidAudioTrackAdapter` property init order fixed (`track` before `bufferSizeInFrames`), zero Gradle/ProGuard/XML changes. |
| **S2 — Lifecycle, Process Death & Foreground Services** | `PASS` | `[SRC]` `TtsService.kt:310-313,449-466,844-865,908-935`, `VieNeuTtsBackend.kt:118-119,164,210-240`, Plan `:142-169`: `TtsService` zero-churn compatibility preserved; writer-local Kotlin `preRollQueue` eliminates `STATE_FLUSHED` ghost audio on skip; atomic refcount `release()`, `UtteranceSession` head/`writerJob` isolation, and pause+flush-before-publish keep fast skips, pause/stop, and `onDestroy()` race-free. |
| **S3 — Room 3 Database, Migrations & ZIP Backup/Restore** | `PASS` | `[SRC]` Plan `:33,:199-212`: Zero Room entities, DAOs, migrations, DataStore keys, or Backup/Restore files modified. |
| **S4 — Concurrency, Single-Source State & Cross-Task Flow** | `PASS` | `[SRC]` Plan `:142-169`, `VieNeuOnnxSynthesizer.kt:195-356`, `[URL]` AOSP `AudioTrack.cpp`: `active.play()` strictly before first `writeBlocking()` eliminates `kNonBlocking` `WOULD_BLOCK` drops; non-nested leaf locks (`trackStateLock` and `session.accountingLock`), zero-double-release `preRollQueue` accounting, writer-local `SonicPcmTimeStretcher`, `ensureActive()` cancellation disambiguation, and `sessionMutex`-serialized ONNX/MOSS are race-free. |
| **S5 — Security, Cookies, WebView & Cleartext Boundary** | `PASS` | `[SRC]` `VieNeuModelManager.kt:92-97`, Plan `:32-34`: Offline-only audio DSP & ONNX inference; zero network/cookie/WebView/Manifest/cleartext changes. |
| **S6 — Offline-First Resilience, DNS/DoH & Source Failures** | `PASS` | `[SRC]` `VieNeuTtsBackend.kt:66-89,135-153,216-224`: 100% offline VieNeu pipeline and all Vietnamese fallback messages preserved intact; telemetry is `Timber.d` only. |

#### Commands & Verification Performed
- `[ENV]` Read-only brand-new Independent Critic `@reviewer` subagent (zero shared history, no shell/write tools); independently read the full Revision 4 plan (`:1-683`), `scripts/verify-plan.mjs`, `.agents/scripts/plan-scope.js`, and all 14 real source/test/config files (`AudioTrackStreamPlayer.kt`, `VieNeuTtsBackend.kt`, `VieNeuOnnxSynthesizer.kt`, `VieNeuSampler.kt`, `MossStreamingCodec.kt`, `VieNeuModels.kt`, `VieNeuModelManager.kt`, `VieNeuTextChunker.kt`, `TtsService.kt`, `TtsModule.kt`, `app/build.gradle.kts`, `app/proguard-rules.pro`, `AudioTrackStreamPlayerTest.kt`, `VieNeuTtsBackendTest.kt`, `VieNeuSamplerTest.kt`, `VieNeuModelManagerTest.kt`), and independently verified AndroidX Media3 `1.11.1` `SonicAudioProcessor`/`StreamMetadata`/`Util`, ONNX Runtime `1.32.0` `OnnxTensor`, and AOSP `AudioTrack.cpp` (`getPosition`, `start`, `flush_l`, `obtainBuffer`) & `Tracks.cpp` (`isReady`) via `search_web`.

CRITIC_VERDICT: AGREE

[PLAN_APPROVED]
