# Plan: System TTS Engine Picker & VieNeu-TTS v3 Turbo Offline AI Engine

- **Status**: Completed
- **Revision**: 4
- **Date**: 2026-12-09
- **Planner**: @planner ([PLANNER_MODEL: inherit])

## Goal

Deliver two complementary offline TTS upgrades in AppTruyen (`com.personal.apptruyen`, v3.1.1) while keeping Android System TTS as the default fallback, preserving 100% of existing Media3 foreground playback / Pocket Mode / auto-advance / author-note skip contracts, and keeping all UI text 100% Vietnamese:

1. **System TTS Engine Picker in Settings**:
   - Declare `<queries>` for `android.intent.action.TTS_SERVICE` in `AndroidManifest.xml` so Android 11–16 (`targetSdk 36`) can enumerate all installed TTS engines (Google TTS, SherpaTTS, Samsung TTS, etc.).
   - Enumerate installed system TTS engines and offline Vietnamese voices via an injectable `ISystemTtsInspector` (`SystemTtsEngineCatalog`), persist `TTS_SYSTEM_ENGINE`, clear stale voice selections when switching engines, rebind `SystemTtsBackend` safely (with stale-init generation guard and uninstalled-engine fallback to device default), and refresh offline Vietnamese voices immediately for the chosen engine.
2. **VieNeu-TTS v3 Turbo (Official ONNX INT8) 100% Offline AI TTS Engine**:
   - Integrate official ONNX INT8 backbone + heads (`pnnbao-ump/VieNeu-TTS-v3-Turbo/onnx_int8/`), 25 preset voices (`gguf/voices/`), official MOSS streaming 48 kHz codec (`OpenMOSS-Team/MOSS-Audio-Tokenizer-Nano-ONNX`), and `sea-g2p` v0.11.0 C ABI (`libsea_g2p_rs.so` + `sea_g2p.bin`) called via JNA (`net.java.dev.jna:jna:5.19.1@aar`) so local Windows and CI builds require zero Rust/NDK/CMake.
   - Enforce thermal, memory, & battery controls: user-selectable `TTS_CPU_THREADS` (`2 / 4 / 6`, default `4`), `interOpNumThreads = 1`, `session.intra_op.allow_spinning = "0"`, streaming chunked `.npz` loading & direct `ByteBuffer` MOSS caches (zero Java heap OOM), decoupled `AudioTrack` writer + `Channel` buffer pacing with strictly non-blocking atomic lifecycle (`activeTrackOps`/`releaseRequested`, zero `join()`/`runBlocking`), short-utterance `< 0.50s` drain guarantee (`setStartThresholdInFrames` on API 31+ & trailing zero-padding to `bufferSizeInFrames`), instant `pause()` + `flush()` on stop, and idle ONNX/G2P auto-unload after `3` minutes of inactivity (`onDone` / `pause()` / `stop()`).
   - Provide an on-demand Model Manager downloading ~273 MB (**8 binary artifacts** + 3 JSON configs + manifest + 25 voices) on `@ApplicationScope` to `filesDir/tts_models/vieneu_v3_turbo/` via derived `OkHttpClient` (`ResilientDohDns`, `CookieJar.NO_COOKIES`), with atomic `.part` writes, exact SHA-256 + byte-size verification, resumable skip-existing, cancellable `StateFlow` progress, disk-space pre-check, `modelOperationMutex`-serialized safe teardown before delete, delete confirmation dialog, and Android Auto Backup / Device Transfer exclusions.
   - Handle missing `libsea_g2p_rs.so` gracefully by catching `UnsatisfiedLinkError`, surfacing clear 100% Vietnamese guidance in Settings, keeping System TTS working as automatic runtime fallback (without wiping the fallback Snackbar), and keeping unit tests + CI `assembleDebug` 100% green.
3. **Manual GitHub Actions Cross-Compilation Workflow for `sea-g2p`**:
   - Add `.github/workflows/build-sea-g2p-android.yml` (`workflow_dispatch`, `ubuntu-latest`) to cross-compile pinned `pnnbao97/sea-g2p` tag `v0.11.0` (`--no-default-features --features capi`) for `aarch64-linux-android` API 26 with target-scoped 16 KB ELF page alignment, safe `env:`-passed tag validation, verification of all 8 exported `sea_g2p_*` symbols + ELF alignment, and upload of `libsea_g2p_rs.so`, `sea_g2p.h`, and `SHA256SUMS.txt`.

## Out of Scope

- Voice cloning from custom user audio (`speaker_encoder.onnx`, `denoiser.onnx`, `moss_audio_tokenizer_encode.onnx`, `soxr`/`kaldi-native-fbank`) — only the 25 official precomputed preset voices are included.
- Compiling or committing binary `libsea_g2p_rs.so` into `app/src/main/jniLibs/arm64-v8a/` inside this task (the workflow generates it on demand for packaging).
- Room 3 database (`AppDatabase` v9) schema changes or migrations (all new settings live in `SettingsDataStore` Preferences; model binaries live in `filesDir/tts_models/vieneu_v3_turbo/`).
- Scraper, source auth, cookie store, or Coil image pipeline changes (`SsTruyenScraper`, `WikidichScraper`, `BaseScraper`, `CoilModule`).
- Modifying Media3 `TtsPlayer`, `TtsPlaybackStateMachine`, `TtsPocketModePolicy`, `TtsVolumeDoublePressController`, `TtsHapticFeedbackHelper`, or `TtsAuthorNoteSkipHelper` business logic.
- GPU/NNAPI/QNN execution providers for ONNX Runtime (CPU EP with INT8 quantization and explicit thread/spinning limits is targeted for predictable thermal behavior and zero operator-fallback glitches).

## Skills Loaded & Applied

- `apptruyen-investigate`: Audited every TTS, Settings, Reader, Backup, DI, Manifest, Lint, and Gradle caller (`TtsService.kt`, `TtsManager.kt`, `TtsPlaybackStateMachine.kt`, `TtsPlayer.kt`, `TtsTextPreprocessor.kt`, `SettingsDataStore.kt`, `SettingsViewModel.kt`, `SettingsScreen.kt`, `ReaderViewModel.kt`, `ReaderScreen.kt`, `ReaderSettingsPanel.kt`, `TtsControlBar.kt`, `BackupRepository.kt`, `AppModule.kt`, `RepositoryModule.kt`, `AndroidManifest.xml`, `backup_rules.xml`, `data_extraction_rules.xml`, `app/build.gradle.kts`, `app/lint.xml`, `app/proguard-rules.pro`, and existing JUnit 5 suites). Incorporated all Audit Run 1 & Audit Run 2 root-cause findings (unbound/fallback voice routing, strictly non-blocking atomic `AudioTrackStreamPlayer` lifecycle with `enterTrackUse()`/`exitTrackUse()`/`tryReleaseTrack()`, API 31+ `startThresholdInFrames` + short-utterance `< 0.50s` trailing zero-pad drain, `TtsService` initial DataStore hydration vs runtime switch & fallback Snackbar retention, quote preservation for `VieNeuTextChunker`, JNA `InvalidPackage` lint suppression, 8-binary SHA-256 inventory & `modelOperationMutex` SIGBUS guard, streaming `.npz` + direct `ByteBuffer` OOM prevention + dynamic KV shapes & stereo offset `N = audioShape[2]`, backup sanitization, `SettingsViewModel` 450-line budget extraction, and declared `SystemTtsBackendTest`/`TtsManagerTest`/`AudioTrackStreamPlayerTest` coverage).
- `apptruyen-audit`: Enforced Clean Architecture (`SettingsViewModel` injects `ISystemTtsInspector` & `IVieNeuModelManager` instead of `Context`), strict file/function budgets (extracting `SettingsModels.kt` to keep `SettingsViewModel.kt <= 450` lines, `TtsSettingsSection.kt` from 1,138-line `SettingsScreen.kt`, and `SystemTtsBackend.kt` from 1,088-line `TtsService.kt`), `ImmutableList` UI state collections, coroutine cancellation safety (`CancellationException` always rethrown, zero `runBlocking`), deterministic native cleanup in `try/finally`, 100% Vietnamese UI, and zero Mirror Tests.
- `apptruyen-simplify`: Subtracted inline `TextToSpeech` setup from `TtsService.kt` into service-scoped `TtsEngineBackend` implementations and kept `ReaderViewModel`'s constructor untouched by observing engine/voice keys reactively from `DataStore<Preferences>` and `TtsService.TtsState`.

## Assumptions & Dependencies

- `[SRC]` `app/src/main/AndroidManifest.xml:1-46`: Targets `compileSdk = 36` / `targetSdk = 36` (`app/build.gradle.kts:22-27`) and currently lacks `<queries><intent><action android:name="android.intent.action.TTS_SERVICE" /></intent></queries>`. Without this element on Android 11+ (API 30–36), Package Visibility hides third-party TTS engines (SherpaTTS, Samsung TTS) from `TextToSpeech.getEngines()` and `PackageManager.queryIntentServices`.
- `[SRC]` `app/build.gradle.kts:79-85` & `app/lint.xml:1-8`: `lint { abortOnError = true; checkDependencies = true }` is enforced; `app/lint.xml` currently ignores only `PropertyEscape`. Adding `net.java.dev.jna:jna:5.19.1@aar` references desktop `java.awt.*` / `java.beans.*`, requiring a JNA-scoped `<issue id="InvalidPackage"><ignore regexp="jna.*" /></issue>` in `app/lint.xml` and `-dontwarn java.awt.**` / `-dontwarn java.beans.**` / `-dontwarn com.sun.jna.**` in `app/proguard-rules.pro`.
- `[SRC]` `app/src/main/java/com/personal/apptruyen/tts/TtsService.kt:55-70,103-112,205-275,279-412,623-644,716-805,989-1025`: Currently 1,088 lines; directly owns `private var tts: TextToSpeech?`, calls `TtsTextPreprocessor.preprocess()` unconditionally at line `781` (which strips `"` `“` `”` at `TtsTextPreprocessor.kt:42,83`), clears `errorMessage = null` in `onInit(SUCCESS)` at line `318`, and cancels `serviceScope` synchronously in `onDestroy()` at line `252`.
- `[SRC]` `app/src/main/java/com/personal/apptruyen/tts/TtsManager.kt:26-142,273-380` & `app/src/test/java/com/personal/apptruyen/tts/TtsManagerTest.kt:97-229`: `@Singleton` lazy proxy that MUST NOT start/bind `TtsService` during init; `onServiceConnected` immediately replays `pendingSpeed`, `pendingPitch`, `pendingVoice`, `pendingContent`, and `pendingPlay`. Therefore Settings inspects engines/voices via `ISystemTtsInspector`, `TtsService` separates initial `DataStore` hydration from runtime switches, and `TtsManager` tags `pendingVoice` with its target `TtsEngineMode`.
- `[SRC]` `app/src/main/java/com/personal/apptruyen/data/local/SettingsDataStore.kt:53-198` & `app/src/main/java/com/personal/apptruyen/data/repository/BackupRepository.kt:222-226,558-565`: `BackupRepository.exportBackup` exports every key in `dataStore.data`, and `importBackup` restores each key via `SettingsKeys.restoreSettingFromBackup()`. Sanitizing all 4 new keys inside `restoreSettingFromBackup()` and adding `TTS_CPU_THREADS` to `INT_SETTING_KEYS` protects cross-device Backup/Restore ZIP integrity.
- `[SRC]` `app/src/main/java/com/personal/apptruyen/di/AppModule.kt:39-64`: Provides `@ApplicationScope` (`SupervisorJob() + Dispatchers.IO`) for background work outliving UI/Service lifecycles, and singleton `OkHttpClient` with `WebViewCookieHandler` + `ResilientDohDns()`. `VieNeuModelManager` MUST derive `okHttpClient.newBuilder().cookieJar(CookieJar.NO_COOKIES).readTimeout(60, TimeUnit.SECONDS).build()` and run downloads on `@ApplicationScope`.
- `[SRC]` `app/src/main/java/com/personal/apptruyen/ui/settings/SettingsViewModel.kt:1-448` & `app/src/test/java/com/personal/apptruyen/ui/settings/SettingsViewModelTest.kt:29-70,115-140`: Currently **448 lines** (2 lines below the 450-line ViewModel ceiling in `01-coding.md:28`). Extracting value types (`ReaderThemeOption`, `AppThemeMode`, `BackupState`, `SettingsState`, `mapBackupErrorMessage`) into `SettingsModels.kt` keeps `SettingsViewModel.kt <= 450` lines.
- `[SRC]` `app/src/main/java/com/personal/apptruyen/ui/settings/SettingsScreen.kt:461-612,947-1027`: Currently 1,138 lines; extracting `TtsSettingsSection.kt` reduces `SettingsScreen.kt` below 1,000 lines while reusing `internal` `SettingsSection` / `SettingsSliderItem`.
- `[SRC]` `app/src/main/java/com/personal/apptruyen/ui/reader/ReaderViewModel.kt:174-195,414-478,1079-1085`, `ReaderScreen.kt:410-430,480-489`, & `ReaderSettingsPanel.kt:44-46,428-479`: `ReaderScreen.kt:480-489` immediately dismisses `showTtsError` whenever `ttsState.errorMessage` becomes `null`, so `TtsService` MUST preserve `activeFallbackNotice` across `SystemTtsBackend.onReady`. `ReaderViewModel` already injects `ttsManager` and `dataStore` (zero constructor churn across 1,359-line `ReaderViewModelTest.kt`).
- `[SRC]` `app/src/main/res/xml/backup_rules.xml:1-4` & `app/src/main/res/xml/data_extraction_rules.xml:1-9`: Currently exclude only `domain="root" path="app_webview"`; must also exclude `domain="file" path="tts_models"`.
- `[SRC]` `app/proguard-rules.pro:62-79`: `@Serializable` keep rules currently cover only `com.personal.apptruyen.data.model.**`; must extend to `com.personal.apptruyen.tts.vieneu.**` alongside ONNX Runtime and JNA rules.
- `[SRC]` Upstream Technical Spec (`vieneu-v3-turbo-upstream-spec.md`, verified verbatim 2026-12-09 from `pnnbao-ump/VieNeu-TTS-v3-Turbo`, `OpenMOSS-Team/MOSS-Audio-Tokenizer-Nano-ONNX`, and `pnnbao97/sea-g2p` v0.11.0): Exact URLs, sizes, and SHA-256 hashes for all **8 binary artifacts** (`272,851,808` bytes total), `sea_g2p.h` C ABI (`SEA_G2P_ABI_VERSION = 1`), `onnx_runtime_lite.py` inference loop, `codec_browser_onnx_meta.json` 54-tensor streaming codec schema (`attn_cached_positions_i = -1`, 25.4 MB float32 caches), `tokenizer.json` 419-token ByteLevel BPE, and `core_utils.py` (`split_into_sentences` requiring quotes intact, `ENCODER_PAD_CODE = 455` strip, `max_expected_frames`, `pause_pad_samples`).

## Verified Versions

| Library | Current | Proposed | Latest Verified | Source URL | Compatible |
| :--- | :--- | :--- | :--- | :--- | :---: |
| `com.microsoft.onnxruntime:onnxruntime-android` | *(not installed)* | `1.32.0` | `1.32.0` (2026-11-13) | https://repo1.maven.org/maven2/com/microsoft/onnxruntime/onnxruntime-android/maven-metadata.xml | Yes (API 26–36, 16 KB aligned, JVM 17) |
| `net.java.dev.jna:jna` (`@aar`) | *(not installed)* | `5.19.1@aar` | `5.19.1` (2026-06-12) | https://repo1.maven.org/maven2/net/java/dev/jna/jna/maven-metadata.xml | Yes (ships Android `libjnidispatch.so`) |
| `pnnbao97/sea-g2p` (GitHub Actions build) | *(not installed)* | `v0.11.0` | `v0.11.0` (2026-11-26) | https://github.com/pnnbao97/sea-g2p/releases/tag/v0.11.0 | Yes (`capi` pure Rust, ABI v1, Apache-2.0) |
| `pnnbao-ump/VieNeu-TTS-v3-Turbo` (`onnx_int8`) | *(not installed)* | `main` (pinned SHA-256) | Verified 2026-12-09 | https://huggingface.co/pnnbao-ump/VieNeu-TTS-v3-Turbo/tree/main/onnx_int8 | Yes (ORT op-set 17, Apache-2.0) |
| `OpenMOSS-Team/MOSS-Audio-Tokenizer-Nano-ONNX` | *(not installed)* | `main` (pinned SHA-256) | Verified 2026-12-09 | https://huggingface.co/OpenMOSS-Team/MOSS-Audio-Tokenizer-Nano-ONNX | Yes (ORT op-set 17, 48 kHz, Apache-2.0) |
| Existing AppTruyen stack (AGP `9.4.1`, Kotlin `2.4.21`, Hilt `2.60.1`, OkHttp `5.3.2`, Media3 `1.11.1`, `kotlinx-serialization-json` `1.11.0`) | Installed (`app/build.gradle.kts:104-186`) | Unchanged | Unchanged | `app/build.gradle.kts` | Yes |

## Caller-First Design Sketch

### 1. Acyclic Dependency Graph (Zero Circular Dependencies & Service-Scoped Backends)
```text
SettingsScreen -> TtsSettingsSection (pure UI, 100% Vietnamese)
       |
SettingsViewModel (<= 450 lines; models in SettingsModels.kt)
       |-> DataStore<Preferences>
       |-> TtsManager (stop/setVoice on active session; never starts service on init)
       |-> ISystemTtsInspector (@Singleton SystemTtsEngineCatalog)
       |-> IVieNeuModelManager (@Singleton VieNeuModelManager, @ApplicationScope)
              |-> OkHttpClient (derived: ResilientDohDns + CookieJar.NO_COOKIES)
              |-> ISeaG2pPhonemizer (@Singleton SeaG2pPhonemizer, Mutex)
              |-> VieNeuOnnxSynthesizer (@Singleton, Mutex)

ReaderScreen -> ReaderSettingsPanel / TtsControlBar
       |
ReaderViewModel (constructor unchanged; observes TTS_ENGINE_MODE/TTS_VOICE/TTS_VIENEU_VOICE)
       |-> TtsManager -> TtsService (Media3 MediaSessionService, injects @ApplicationScope)
                              |-> DataStore<Preferences> (initial hydration != runtime switch)
                              |-> TtsPlaybackStateMachine + TtsPlayer + PocketMode (unchanged)
                              |-> Service-scoped TtsEngineBackend instances:
                                   ├─ SystemTtsBackend (TtsTextPreprocessor + enginePackage + fallback)
                                   └─ VieNeuTtsBackend (preserves quotes -> chunker -> G2P -> ORT -> AudioTrack)
                                         |-> IVieNeuModelManager (paths, config, 25 voices, state==Ready guard)
                                         |-> ISeaG2pPhonemizer (JNA UTF-8, borrowed last_error, owned ptr free)
                                         |-> VieNeuTextChunker (<= 256 chars + gap silence)
                                         |-> VieNeuOnnxSynthesizer (4 path-based OrtSessions, Mutex)
                                         |     ├─ VieNeuBpeTokenizer (419-token ByteLevel BPE)
                                         |     ├─ NpyNpzLoader (streaming 32 KB chunked read, f16/f32/f64)
                                         |     ├─ VieNeuSampler (RepetitionHistory + top-k/top-p)
                                         |     └─ MossStreamingCodec (54 direct ByteBuffers, pos=-1)
                                         └─ AudioTrackStreamPlayer (atomic refcount + bounded Channel + startThreshold/zero-pad + awaitDrain + pause/flush)
```

### 2. Core Contracts & Key Algorithms

- **`SettingsKeys` & Backup Sanitization (`SettingsDataStore.kt`)**:
  - `TTS_ENGINE_MODE = stringPreferencesKey("tts_engine_mode")` (`"system"` default | `"vieneu_turbo"`).
  - `TTS_SYSTEM_ENGINE = stringPreferencesKey("tts_system_engine")` (`""` device default | engine package name).
  - `TTS_VIENEU_VOICE = stringPreferencesKey("tts_vieneu_voice")` (default `"minh_quan_pro"`).
  - `TTS_CPU_THREADS = intPreferencesKey("tts_cpu_threads")` (default `4`, sanitized to `{2, 4, 6}` via `sanitizeCpuThreads()`; included in `INT_SETTING_KEYS`).
  - `restoreSettingFromBackup()` strictly validates all 4 keys:
    - `TTS_ENGINE_MODE` → `TtsEngineMode.fromId(rawValue).id` (only `"system"` or `"vieneu_turbo"`).
    - `TTS_VIENEU_VOICE` → validated against `^[a-zA-Z0-9_-]{1,64}$`, falling back to `"minh_quan_pro"` on invalid/path-traversal values.
    - `TTS_SYSTEM_ENGINE` → trimmed; accepts `""` or valid package regex `^[a-zA-Z0-9._]{1,256}$` (otherwise `""`).
    - `TTS_CPU_THREADS` → removes legacy Float entry, parses Int, applies `sanitizeCpuThreads()`.

- **System TTS Discovery (`SystemTtsEngineCatalog` / `ISystemTtsInspector`)**:
  - `getInstalledEngines()`: queries `PackageManager.queryIntentServices` on `Dispatchers.IO` using `PackageManager.ResolveInfoFlags.of(0L)` on API 33+ and legacy flags on API 26–32 for `Intent(TextToSpeech.Engine.INTENT_ACTION_TTS_SERVICE)`, mapping deduplicated `(packageName, label)` sorted by label (`ImmutableList<SystemTtsEngineInfo>`).
  - `getOfflineVietnameseVoices(enginePackage)`: stores the probe `TextToSpeech` instance in an `AtomicReference<TextToSpeech?>` BEFORE suspending inside `withTimeoutOrNull(4_000L)`, extracts offline voices matching `(locale.language.equals("vi", true) || locale.language.equals("vie", true)) && !isNetworkConnectionRequired`, caches per package, and ALWAYS calls `ttsRef.getAndSet(null)?.shutdown()` in `finally` (zero leaked probes even on timeout/cancellation).

- **`TtsService` Startup Hydration, Fallback Preservation, Scoping & Teardown (`TtsService.kt`)**:
  - **Service-scoped backends:** `SystemTtsBackend` and `VieNeuTtsBackend` are instantiated per `TtsService` lifecycle (never `@Singleton`), sharing `@Singleton` `IVieNeuModelManager`, `ISeaG2pPhonemizer`, and `VieNeuOnnxSynthesizer`.
  - **Initial hydration vs runtime switch:** `onCreate()` does NOT eagerly initialize `TextToSpeech` before reading `DataStore`. `observeTtsEngineConfig()` collects `TtsEngineConfig(mode, systemEnginePackage, vieneuVoiceId, cpuThreads)` from `dataStore.data`:
    - First emission (`!isInitialConfigHydrated`): initializes the configured backend **WITHOUT calling `stop()`**, preserving `pendingPlayOnInit`, `pendingContent`, `pendingSpeed`, `pendingPitch`, `pendingVoice` (engine-tagged), and `pendingSkippedParagraphIndices` replayed by `TtsManager.onServiceConnected`.
    - Subsequent emissions: if `mode` or `systemEnginePackage` changes, calls `stop()` cleanly, clears `activeFallbackNotice`, and switches/rebinds backend; if only `cpuThreads` changes (VieNeu active), calls `vieNeuBackend.setCpuThreads(threads)`; if only `vieneuVoiceId` changes (VieNeu active), updates selected VieNeu voice.
  - **Fallback Snackbar preservation:** `TtsService` keeps `activeFallbackNotice: String?`. When `VieNeuTtsBackend` reports unavailable (missing models, `UnsatisfiedLinkError`, or ORT error), `TtsService` sets `activeFallbackNotice = vietnameseReason`, sets `activeEngineMode = TtsEngineMode.SYSTEM` + `errorMessage = vietnameseReason`, and initializes `SystemTtsBackend` while preserving `pendingPlayOnInit`. When `SystemTtsBackend.onReady(...)` fires, it sets `errorMessage = if (!hasVi) "Thiết bị chưa cài giọng đọc tiếng Việt." else activeFallbackNotice`, so `ReaderScreen.kt:486-488` NEVER wipes the fallback Snackbar prematurely.
  - **Cross-device uninstalled `TTS_SYSTEM_ENGINE` fallback:** Inside `SystemTtsBackend`, if binding to a non-blank `enginePackage` returns `status != TextToSpeech.SUCCESS`, `SystemTtsBackend` logs with `Timber.w`, retries once with device default (`enginePackage = ""`), and reports a Vietnamese notice if fallback occurred.
  - **Text preprocessing split:** `TtsService.speakCurrent()` skips blank/separator-only paragraphs without stripping quotation marks; `SystemTtsBackend` applies `TtsTextPreprocessor.preprocess(rawText)` (100% existing behavior), while `VieNeuTtsBackend` strips only `[-_+=*~]{3,}` separators and keeps quotation marks (`"`, `“`, `”`) intact for `VieNeuTextChunker.splitIntoSentences`.
  - **Non-blocking `onDestroy()` teardown:** Synchronously cancels `serviceScope`, calls strictly non-blocking, idempotent `audioTrackStreamPlayer.release()` (which pins `activeTrackOps`, claims `releaseRequested.compareAndSet(false, true)`, cancels/resets and executes `track.pause(); track.flush()` safely while pinned to halt audio and wake any blocked `Dispatchers.IO` writer immediately, then releases in `finally { exitTrackUse() }` or deterministically in the waking writer's `finally`), shuts down `SystemTtsBackend`, captures `val gen = synthesizer.currentLoadGeneration()` / `phonemizer.currentSessionGeneration()`, and launches `appScope.launch(Dispatchers.IO)` to run `synthesizer.unloadIfGenerationMatches(gen)` and `phonemizer.closeIfGenerationMatches(gen)` (zero `join()`, zero `runBlocking`, immune to rapid service restart races).

- **Reader Voice Routing (`ReaderViewModel`, `ReaderScreen`, `ReaderSettingsPanel`, `TtsManager`)**:
  - `TtsService.TtsState` adds `configuredEngineMode: TtsEngineMode = SYSTEM`, `activeEngineMode: TtsEngineMode = SYSTEM`, `activeSystemEnginePackage: String = ""`, `availableVoiceOptions: ImmutableList<TtsVoiceOption> = persistentListOf()`, `isEngineLoading: Boolean = false` (retaining `availableVoices: List<String>` in sync).
  - `TtsManager` tags `pendingVoice: Pair<TtsEngineMode, String>?` (keeping 1-arg `setVoice(voiceName)` defaulting to `TtsEngineMode.SYSTEM` for backward compatibility and adding 2-arg `setVoice(voiceName, engineMode)` for VieNeu); `TtsService` applies `pendingVoice` only if its mode matches `activeEngineMode`. Both `SettingsViewModel` and `ReaderViewModel` continue calling 1-arg `ttsManager.setVoice(voice)` for `SYSTEM` mode (and 2-arg `setVoice(voice, TtsEngineMode.VIENEU_TURBO)` for VieNeu) so existing `SettingsViewModelTest.kt:446` and `ReaderViewModelTest.kt:1224` assertions pass unmodified.
  - `ReaderViewModel` (unchanged constructor) observes `TTS_ENGINE_MODE`, `TTS_VOICE`, and `TTS_VIENEU_VOICE` reactively from `dataStore.data`, NEVER queues `TTS_VOICE` to `ttsManager.setVoice()` when `TTS_ENGINE_MODE == VIENEU_TURBO`, and routes `setTtsVoice(voiceId)` using `val effectiveMode = if (ttsManager.state.value.isInitialized) ttsManager.state.value.activeEngineMode else _state.value.ttsEngineMode` (writing `TTS_VIENEU_VOICE` for `VIENEU_TURBO` and `TTS_VOICE` for `SYSTEM`).
  - `ReaderSettingsPanel` displays `TtsVoiceOption.label` (friendly Vietnamese labels) and omits `"Mặc định hệ thống"` (`""`) when `effectiveMode == VIENEU_TURBO`.

- **`AudioTrackStreamPlayer` & `VieNeuTtsBackend` Streaming Audio Contract**:
  - **Track configuration & low-latency start threshold:** 48 kHz mono `ENCODING_PCM_FLOAT`, `MODE_STREAM`, `USAGE_MEDIA` + `CONTENT_TYPE_SPEECH`, native ring buffer = `maxOf(minBuf * 4, 48_000 * 4 / 2)` (`96,000` bytes = `24,000` frames = `0.50s`). On API 31+ (`Build.VERSION.SDK_INT >= Build.VERSION_CODES.S`), immediately configure `audioTrack.setStartThresholdInFrames(minOf(minBufFrames, 4_800))` (~`100 ms`, well below the `320 ms` / `15,360`-frame 4-frame MOSS lead-in so streamed audio begins playing immediately on the first lead-in chunk).
  - **Non-blocking atomic ownership/refcount guard (ZERO `join()`, ZERO `runBlocking`, ZERO blocking lock across `WRITE_BLOCKING`):** Maintain `activeTrackOps: AtomicInteger`, `releaseRequested: AtomicBoolean`, `trackReleased: AtomicBoolean`, and `playbackGeneration: AtomicLong`.
    - `enterTrackUse(): AudioTrack?` returns `null` if `releaseRequested.get()`, increments `activeTrackOps`, re-checks `releaseRequested.get()` (calling `exitTrackUse()` and returning `null` if raced), and returns the track.
    - `exitTrackUse()` decrements `activeTrackOps` and invokes `tryReleaseTrack()` if `activeTrackOps == 0 && releaseRequested.get()`.
    - `tryReleaseTrack()` calls `track.release()` iff `releaseRequested.get() && activeTrackOps.get() == 0 && trackReleased.compareAndSet(false, true)`.
    - Every `AudioTrack.write(..., WRITE_BLOCKING)`, `pause()+flush()`, `getPlaybackHeadPosition()`, and `setPlaybackParams()` runs inside `enterTrackUse() ... finally { exitTrackUse() }` with zero lock contention.
  - **Decoupled writer & bounded `Channel<FloatArray>` (capacity 32 chunks):** Synthesis coroutine checks `ensureActive()`, paces via `while (audioPlayer.bufferedLeadSeconds(speed) > 2.5f) { ensureActive(); delay(80L) }`, enqueues clamped `[-1f, 1f]` mono `FloatArray` chunks into the bounded `Channel`, and synchronously increments `framesEnqueuedSinceLastFlush` (`totalEnqueuedFrames`, reset to `0` on `stopImmediate()`/`flush()`). A dedicated writer coroutine on `Dispatchers.IO` captures `gen = playbackGeneration.get()`, skips chunks if `gen != playbackGeneration.get()`, and writes via `enterTrackUse()/exitTrackUse()`.
  - **Short-utterance `< 0.50s` padding + unsigned-safe `awaitDrain(speed)`:** Tracks monotonic 64-bit played frames from unsigned 32-bit `playbackHeadPosition.toLong() and 0xFFFF_FFFFL`, computing `bufferedLeadSeconds(speed) = ((totalEnqueuedFrames - playedFrames).coerceAtLeast(0L)) / (48_000f * speed.coerceIn(0.5f, 2.0f))`. When finalizing an utterance before `onDone`, `finishUtteranceAndAwaitDrain(speed)`:
    1. Synchronously reads `val framesEnqueuedSinceLastFlush = totalEnqueuedFrames.get()` and sets `targetSpeechFrames = framesEnqueuedSinceLastFlush` (zero race with the asynchronous `Dispatchers.IO` writer coroutine).
    2. Across ALL API levels (`26–36`, covering API 26–30 where `setStartThresholdInFrames` is unavailable), if `framesEnqueuedSinceLastFlush in 1 until bufferSizeInFrames`, enqueues a deterministic trailing zero-silence `FloatArray((bufferSizeInFrames - framesEnqueuedSinceLastFlush).toInt())` (incrementing `totalEnqueuedFrames` without inflating `targetSpeechFrames`) so short 1–2 word Vietnamese dialogue paragraphs (`"Được."`, `"Ừ."`, `< 0.50s` / `< 24,000` frames) ALWAYS cross `AudioTrack`'s start threshold and play completely without hitting the stall watchdog or triggering stop/restart clicks.
    3. Sends an end-of-utterance barrier token through the `Channel` (awaiting writer completion via `CompletableDeferred<Unit>`, NOT `job.join()`), then polls `playedFrames >= targetSpeechFrames` every `30L` ms with `ensureActive()` + stall-watchdog deadline (`max(expectedRemainingMs + 2_500L, 3_000L)` and `1_500L` ms no-progress guard) strictly BEFORE invoking `onDone(utteranceId)`.
  - **Strictly synchronous non-blocking `stopImmediate()` & pinned linearizable `release()`:**
    - `stopImmediate()` increments `playbackGeneration`, cancels `writerJob` non-blockingly (`writerJob?.cancel()`, NO `join()`), closes & replaces the `Channel` (discarding pending chunks and cancelling any awaiting drain barrier), resets `totalEnqueuedFrames` (`framesEnqueuedSinceLastFlush = 0`) and head baseline, and calls `track.pause(); track.flush()` inside `enterTrackUse()/exitTrackUse()` — instantly silencing playback and waking any blocked `Dispatchers.IO` `write()` with zero Main-thread blocking.
    - `release()` is provably race-free and idempotent under concurrent/duplicate calls:
      1. Pin first: `activeTrackOps.incrementAndGet()`.
      2. Atomically claim release ownership: `val wasFirstRelease = releaseRequested.compareAndSet(false, true)`.
      3. Inside `try`: if `!wasFirstRelease`, return immediately (NEVER touching `track`, preventing any use-after-release on duplicate/concurrent calls). Otherwise (`wasFirstRelease == true`, `track` guaranteed alive because `activeTrackOps >= 1`), synchronously increment `playbackGeneration`, cancel `writerJob` non-blockingly, close & replace the `Channel`, reset frame counters, and call `track.pause(); track.flush()` directly (instantly halting audio and waking any blocked `Dispatchers.IO` `WRITE_BLOCKING` call).
      4. Inside `finally`: call `exitTrackUse()` (decrements `activeTrackOps` and invokes `tryReleaseTrack()` immediately if `activeTrackOps == 0`, or delegates `track.release()` deterministically to the waking writer's `finally { exitTrackUse() }` on `Dispatchers.IO`).
  - **Safe `PlaybackParams`:** Wraps `audioTrack.playbackParams = PlaybackParams().setSpeed(clampedSpeed).setPitch(clampedPitch)` inside `enterTrackUse()/exitTrackUse()` with `try/catch (IllegalArgumentException | IllegalStateException)` and `Timber.w`.
  - **Idle auto-unload (`180_000L` ms / 3 min):** Scheduled in `VieNeuTtsBackend` upon `onDone`, `pause()`, and `stop()`, and cancelled immediately upon the next `speak()`, ensuring `TtsPlaybackStateMachine.State.Ended` (auto-advance timeout) also frees ~650 MB RAM.

- **VieNeu ONNX Memory Discipline & `sea-g2p` JNA Contract**:
  - **`NpyNpzLoader`:** Streams `.npy` entries from `ZipInputStream` using a reusable `32 KB` `ByteArray` buffer directly into target `FloatArray` / `Array<FloatArray>(16)` arrays (`<f2` float16 → float32, `<f4`, `<f8` scalar) — NEVER calls `readBytes()`.
  - **`MossStreamingCodec` & `VieNeuOnnxSynthesizer`:** Pre-allocates reusable direct native-order `ByteBuffer`s (`FloatBuffer` / `IntBuffer`) for all 54 `MossStreamingCodec` tensors (`attn_cached_positions_i` initialized to `-1`), reads all ORT outputs via `OnnxTensor.getFloatBuffer()` / `getIntBuffer()` (NEVER `tensor.value`), reads backbone `past_k_0..11`/`past_v_0..11` tensor shapes dynamically from `onnxTensor.info.shape` (handles GQA head counts automatically), indexes MOSS stereo `[1, 2, N]` channel 1 at offset `N = audioShape[2].toInt()` (NOT `audioLen`, since `N >= audioLen` per `onnx_runtime_lite.py:493`), copies output state into owned direct buffers before `result.close()`, and closes every input `OnnxTensor` + `OrtSession.Result` in `try/finally`. Loads all 4 `.onnx` sessions by absolute file path with `OptLevel.ALL_OPT`, `interOpNumThreads = 1`, `intraOpNumThreads = configuredThreads`, and `session.intra_op.allow_spinning = "0"`.
  - **`SeaG2pLibrary` / `SeaG2pPhonemizer`:** Loads via `Native.load("sea_g2p_rs", SeaG2pLibrary::class.java, mapOf(Library.OPTION_STRING_ENCODING to "UTF-8"))` inside `try/catch (UnsatisfiedLinkError | Throwable)`. Maps `sea_g2p_last_error(): String?` as a **borrowed** string (never freed), and maps `sea_g2p_phonemize` / `normalize` / `punc_norm` as owned `Pointer?` read with `getString(0, "UTF-8")` and ALWAYS freed via `sea_g2p_string_free(ptr)` in `finally`. Guards handle lifecycle with `Mutex` and verifies `sea_g2p_abi_version() == 1`.

- **Model Manager Storage, 8-Binary Inventory & Safe Deletion (`VieNeuModelManager`)**:
  - Root: `filesDir/tts_models/vieneu_v3_turbo/` with **8 exact SHA-256 + byte-size verified binaries (`272,851,808` bytes total)**:
    1. `onnx_int8/vieneu_prefill.onnx` (`1,090,823` B, SHA-256 `c6a80dab...`)
    2. `onnx_int8/vieneu_decode_step.onnx` (`1,062,040` B, SHA-256 `2c5b30bd...`)
    3. `onnx_int8/vieneu_acoustic_cached.onnx` (`7,207,223` B, SHA-256 `f631e338...`)
    4. `onnx_int8/vieneu_backbone_shared.data` (`103,891,968` B, SHA-256 `bb683925...`)
    5. `onnx_int8/vieneu_v3_heads.npz` (`52,219,622` B, SHA-256 `fb22484b...`)
    6. `codec/moss_audio_tokenizer_decode_step.onnx` (`351,400` B, SHA-256 `9527c86a...`)
    7. `codec/moss_audio_tokenizer_decode_shared.data` (`44,198,912` B, SHA-256 `e69d52e0...`)
    8. `g2p/sea_g2p.bin` (`62,829,820` B, SHA-256 `4346e690...`)
  - Plus 3 JSON configs (`config.json`, `tokenizer.json`, `codec_browser_onnx_meta.json`) + `voices/manifest.json` + 25 voices (`<id>/speaker.emb.txt`, `<id>/ref_codes.txt`, IDs matching `^[a-zA-Z0-9_-]{1,64}$`, `loadVoice()` stripping trailing `codebook-0 == 455` `ENCODER_PAD_CODE` frame per `core_utils.py:125-134`).
  - Downloads run on `@ApplicationScope` (surviving Settings navigation), check available space (`remainingBytes + 150 MB`) via an injectable `availableBytesProvider: (File) -> Long` seam (for deterministic JVM testing of TC-09), skip already SHA-256-verified files on resume, and atomically rename `.part` → final.
  - Cold-start `refreshStatus()` performs fast `< 5 ms` existence + exact byte-size + manifest-voice presence checks (no 273 MB re-hashing on UI startup).
  - `downloadModels()` and `deleteModels()` serialize under `modelOperationMutex`: `deleteModels()` cancels + `join()`s any active download, enters `VieNeuModelDownloadState.Deleting` (blocking concurrent `VieNeuTtsBackend` `play()` attempts), calls `synthesizer.unload()` and `phonemizer.close()` (unmapping `memmap2` FDs), deletes the directory, and resets state to `NotDownloaded`.

### 3. Product Trade-Offs (`[NEEDS_PRODUCT_DECISION]`)
- **`[NEEDS_PRODUCT_DECISION]` PD-1 — Release APK ABI Packaging (`arm64-v8a`-only vs Universal):**
  - `onnxruntime-android:1.32.0` + `jna:5.19.1@aar` bundle native `.so` libraries for 4 ABIs (`arm64-v8a`, `armeabi-v7a`, `x86`, `x86_64`), adding ~35–45 MB to a universal APK, whereas `libsea_g2p_rs.so` targets `arm64-v8a` only (Galaxy Z Fold 8 Ultra). Filtering `abiFilters += "arm64-v8a"` in `release` reduces APK size by ~70% while keeping `debug` universal for x86_64 AVDs.
  - **Default Assumption:** Keep `debug` and `release` universal (no `abiFilters` restriction) until User opts into `arm64-v8a`-only release builds; set `packaging { jniLibs { useLegacyPackaging = false } }` for Android 15/16 16 KB page alignment.
- **`[NEEDS_PRODUCT_DECISION]` PD-2 — Engine Mode After Deleting VieNeu Models or Cross-Device Backup Restore:**
  - **Default Assumption:** Deleting VieNeu models in Settings automatically stops active VieNeu playback, releases native ORT/`sea-g2p` handles under `modelOperationMutex` first, deletes files, and switches `TTS_ENGINE_MODE` back to `"system"`. Restoring a backup with `tts_engine_mode = "vieneu_turbo"` onto a device without downloaded models preserves automatic runtime fallback to System TTS in `TtsService` (retaining the Vietnamese Snackbar notice across `SystemTtsBackend.onReady`).

## Technical Plan

### Declared File Changes

- `[MODIFY]` `app/build.gradle.kts`
- `[MODIFY]` `app/lint.xml`
- `[MODIFY]` `app/proguard-rules.pro`
- `[MODIFY]` `app/src/main/AndroidManifest.xml`
- `[MODIFY]` `app/src/main/res/xml/backup_rules.xml`
- `[MODIFY]` `app/src/main/res/xml/data_extraction_rules.xml`
- `[NEW]` `.github/workflows/build-sea-g2p-android.yml`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/data/local/SettingsDataStore.kt`
- `[NEW]` `app/src/main/java/com/personal/apptruyen/di/TtsModule.kt`
- `[NEW]` `app/src/main/java/com/personal/apptruyen/tts/TtsEngineModels.kt`
- `[NEW]` `app/src/main/java/com/personal/apptruyen/tts/SystemTtsEngineCatalog.kt`
- `[NEW]` `app/src/main/java/com/personal/apptruyen/tts/SystemTtsBackend.kt`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/tts/TtsService.kt`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/tts/TtsManager.kt`
- `[NEW]` `app/src/main/java/com/personal/apptruyen/tts/vieneu/VieNeuModels.kt`
- `[NEW]` `app/src/main/java/com/personal/apptruyen/tts/vieneu/VieNeuModelManager.kt`
- `[NEW]` `app/src/main/java/com/personal/apptruyen/tts/vieneu/SeaG2pLibrary.kt`
- `[NEW]` `app/src/main/java/com/personal/apptruyen/tts/vieneu/SeaG2pPhonemizer.kt`
- `[NEW]` `app/src/main/java/com/personal/apptruyen/tts/vieneu/VieNeuTextChunker.kt`
- `[NEW]` `app/src/main/java/com/personal/apptruyen/tts/vieneu/VieNeuBpeTokenizer.kt`
- `[NEW]` `app/src/main/java/com/personal/apptruyen/tts/vieneu/NpyNpzLoader.kt`
- `[NEW]` `app/src/main/java/com/personal/apptruyen/tts/vieneu/VieNeuSampler.kt`
- `[NEW]` `app/src/main/java/com/personal/apptruyen/tts/vieneu/MossStreamingCodec.kt`
- `[NEW]` `app/src/main/java/com/personal/apptruyen/tts/vieneu/VieNeuOnnxSynthesizer.kt`
- `[NEW]` `app/src/main/java/com/personal/apptruyen/tts/vieneu/AudioTrackStreamPlayer.kt`
- `[NEW]` `app/src/main/java/com/personal/apptruyen/tts/vieneu/VieNeuTtsBackend.kt`
- `[NEW]` `app/src/main/java/com/personal/apptruyen/ui/settings/SettingsModels.kt`
- `[NEW]` `app/src/main/java/com/personal/apptruyen/ui/settings/TtsSettingsSection.kt`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/ui/settings/SettingsScreen.kt`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/ui/settings/SettingsViewModel.kt`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/ui/reader/ReaderViewModel.kt`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/ui/reader/ReaderSettingsPanel.kt`
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/ui/reader/ReaderScreen.kt`
- `[NEW]` `app/src/test/java/com/personal/apptruyen/tts/SystemTtsBackendTest.kt`
- `[MODIFY]` `app/src/test/java/com/personal/apptruyen/tts/TtsManagerTest.kt`
- `[NEW]` `app/src/test/java/com/personal/apptruyen/tts/vieneu/AudioTrackStreamPlayerTest.kt`
- `[NEW]` `app/src/test/java/com/personal/apptruyen/tts/vieneu/VieNeuTextChunkerTest.kt`
- `[NEW]` `app/src/test/java/com/personal/apptruyen/tts/vieneu/VieNeuBpeTokenizerTest.kt`
- `[NEW]` `app/src/test/java/com/personal/apptruyen/tts/vieneu/NpyNpzLoaderTest.kt`
- `[NEW]` `app/src/test/java/com/personal/apptruyen/tts/vieneu/VieNeuSamplerTest.kt`
- `[NEW]` `app/src/test/java/com/personal/apptruyen/tts/vieneu/VieNeuModelManagerTest.kt`
- `[NEW]` `app/src/test/java/com/personal/apptruyen/tts/vieneu/SeaG2pPhonemizerTest.kt`
- `[NEW]` `app/src/test/java/com/personal/apptruyen/tts/vieneu/VieNeuTtsBackendTest.kt`
- `[MODIFY]` `app/src/test/java/com/personal/apptruyen/data/repository/BackupRepositoryTest.kt`
- `[MODIFY]` `app/src/test/java/com/personal/apptruyen/ui/settings/SettingsViewModelTest.kt`
- `[MODIFY]` `app/src/test/java/com/personal/apptruyen/ui/reader/ReaderViewModelTest.kt`
- `[MODIFY]` `docs/architecture.md`
- `[MODIFY]` `docs/progress.md`
- `[MODIFY]` `docs/changelog.md`
- `[MODIFY]` `docs/plans/README.md`

### Steps

- [ ] **Step 1 — Build, Lint, ProGuard, Manifest, Backup Rules & CI Workflow**:
  - Update `app/build.gradle.kts` (`onnxruntime-android:1.32.0`, `jna:5.19.1@aar`, `jniLibs.useLegacyPackaging = false`).
  - Update `app/lint.xml` with JNA-scoped `<issue id="InvalidPackage"><ignore regexp="jna.*" /></issue>` (preserving `InvalidPackage` globally for all other code).
  - Update `app/proguard-rules.pro` with ONNX Runtime (`ai.onnxruntime.**`), JNA (`-dontwarn java.awt.**`, `-dontwarn java.beans.**`, `-dontwarn com.sun.jna.**`, `-keep class/interface com.sun.jna.**`, `-keep class * implements com.sun.jna.Library { *; }`, `SeaG2pLibrary`), and `com.personal.apptruyen.tts.vieneu.**` `@Serializable` rules.
  - Update `AndroidManifest.xml` (`<queries>` `android.intent.action.TTS_SERVICE`), `backup_rules.xml`, and `data_extraction_rules.xml` (`<exclude domain="file" path="tts_models" />`).
  - Create `.github/workflows/build-sea-g2p-android.yml` (`workflow_dispatch`, `permissions: contents: read`, `env:`-passed `SEA_G2P_TAG` validated against `^v[0-9]+\.[0-9]+\.[0-9]+$` defaulting to `v0.11.0`, target-scoped `CARGO_TARGET_AARCH64_LINUX_ANDROID_RUSTFLAGS="-C link-arg=-Wl,-z,max-page-size=16384"`, `CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER="$ANDROID_NDK_LATEST_HOME/.../aarch64-linux-android26-clang"`, `llvm-nm` check for all 8 `sea_g2p_*` symbols, `llvm-readelf -l` 16 KB alignment check, `SHA256SUMS.txt`, artifact upload).
- [ ] **Step 2 — SettingsKeys Sanitization, Core TTS Models & System TTS Catalog/Backend**:
  - Add `TTS_ENGINE_MODE`, `TTS_SYSTEM_ENGINE`, `TTS_VIENEU_VOICE`, `TTS_CPU_THREADS` (`INT_SETTING_KEYS` + sanitized `restoreSettingFromBackup` + `sanitizeCpuThreads`) in `SettingsDataStore.kt`; add backup export/import + traversal sanitization tests in `BackupRepositoryTest.kt`.
  - Create `TtsEngineModels.kt`, `SystemTtsEngineCatalog.kt` (`ISystemTtsInspector`, API 33+ `ResolveInfoFlags.of(0L)`, `AtomicReference` timeout cleanup in `finally`), and `SystemTtsBackend.kt` (runs `TtsTextPreprocessor.preprocess()`, explicit `enginePackage`, `initGeneration` stale-callback guard, automatic retry with device default engine if restored package is missing, offline `vi`/`vie` voices).
  - Write and pass `SystemTtsBackendTest.kt` (`initGeneration` stale-callback rejection & uninstalled-engine fallback to device default), and run Tier 1 gate `.\gradlew.bat compileDebugKotlin`.
- [ ] **Step 3 — VieNeu Pure-Kotlin Components (`tts/vieneu/`)**:
  - Implement `VieNeuModels.kt` (exact 8-binary inventory + `VieNeuModelDownloadState` including `Deleting`), `VieNeuTextChunker.kt`, `VieNeuBpeTokenizer.kt`, `NpyNpzLoader.kt` (streaming 32 KB chunked read, zero whole-entry `readBytes()`), and `VieNeuSampler.kt`.
  - Write and pass pure JVM unit tests: `VieNeuTextChunkerTest`, `VieNeuBpeTokenizerTest`, `NpyNpzLoaderTest`, `VieNeuSamplerTest`.
- [ ] **Step 4 — VieNeu Native G2P, Direct-Buffer Codec, ONNX Synthesizer, Decoupled AudioTrack & Model Manager**:
  - Implement `SeaG2pLibrary.kt` (`OPTION_STRING_ENCODING = "UTF-8"`, borrowed `sea_g2p_last_error(): String?`, owned `Pointer?` returns), `SeaG2pPhonemizer.kt` (`Mutex`, `sea_g2p_string_free` in `finally`, `UnsatisfiedLinkError` safe handling, generation token for safe teardown).
  - Implement `MossStreamingCodec.kt` (54 reusable direct native-order `ByteBuffer`s, `attn_cached_positions_i = -1`, `getFloatBuffer()`/`getIntBuffer()` only, stereo `[1, 2, N]` channel-1 offset `N = audioShape[2].toInt()`, `try/finally` close) and `VieNeuOnnxSynthesizer.kt` (path-based sessions, dynamic backbone KV shapes from `onnxTensor.info.shape`, `OptLevel.ALL_OPT`, `interOp=1`, `intraOp=2/4/6`, `allow_spinning=0`, generation token).
  - Implement `AudioTrackStreamPlayer.kt` (`96 KB` / `0.50s` native track, API 31+ `setStartThresholdInFrames(minOf(minBufFrames, 4_800))`, non-blocking atomic refcount `enterTrackUse()`/`exitTrackUse()`/`tryReleaseTrack()` with zero `join()`/`runBlocking`/lock across `WRITE_BLOCKING`, pinned idempotent `release()` (`activeTrackOps.incrementAndGet()` → `releaseRequested.compareAndSet(false, true)` → cancel/reset + `pause()+flush()` → `finally { exitTrackUse() }`), bounded `Channel<FloatArray>` + `Dispatchers.IO` writer, synchronous `framesEnqueuedSinceLastFlush` trailing zero-silence pad up to `bufferSizeInFrames` for short `< 0.50s` utterances before `awaitDrain(speed)` with stall-watchdog, synchronous `stopImmediate()` calling `pause()` + `flush()`, safe `try/catch` `PlaybackParams`).
  - Implement `VieNeuModelManager.kt` (`@ApplicationScope`, injectable `availableBytesProvider: (File) -> Long`, derived `OkHttpClient` with `NO_COOKIES` + `ResilientDohDns`, all 8 binaries SHA-256 + byte-size verified, fast cold-start `refreshStatus()`, `modelOperationMutex` + `Deleting` state, `ENCODER_PAD_CODE (455)` strip in `loadVoice()`), `VieNeuTtsBackend.kt` (quote-preserving preprocessing, `> 2.5s` lead pacing, `finishUtteranceAndAwaitDrain` before `onDone`, 3-min idle unload on `onDone`/`pause()`/`stop()`), and `TtsModule.kt`.
  - Write and pass `AudioTrackStreamPlayerTest`, `VieNeuModelManagerTest`, `SeaG2pPhonemizerTest`, `VieNeuTtsBackendTest`.
- [ ] **Step 5 — Wire `TtsService`, `TtsManager`, Settings UI (`SettingsModels.kt` + `TtsSettingsSection.kt`) & Reader Voice Sync**:
  - Refactor `TtsService.kt` with service-scoped backends, separated initial DataStore hydration vs runtime config changes, `activeFallbackNotice` preservation across `SystemTtsBackend.onReady`, quote-preserving raw dispatch to `activeBackend`, and strictly non-blocking `audioTrackStreamPlayer.release()` + `@ApplicationScope` generation-guarded teardown in `onDestroy()`.
  - Update `TtsManager.kt` with mode-tagged `pendingVoice` (1-arg `setVoice(voiceName)` preserved for `SYSTEM` mode + 2-arg `setVoice(voiceName, engineMode)` for VieNeu) while preserving lazy on-demand startup, and update `TtsManagerTest.kt`.
  - Extract `SettingsModels.kt` (`ReaderThemeOption`, `AppThemeMode`, `BackupState`, `SettingsState` with `ImmutableList` collections, `mapBackupErrorMessage`) and `TtsSettingsSection.kt` from `SettingsScreen.kt`; update `SettingsViewModel.kt` (`<= 450` lines; retains 1-line delegating `internal fun mapBackupErrorMessage(...)`; keeps 1-arg `ttsManager.setVoice(voice)` for `SYSTEM` mode; clears stale `TTS_VOICE` when switching `TTS_SYSTEM_ENGINE`; orchestrates model download/cancel/delete).
  - Update `ReaderViewModel.kt` (keeps 1-arg `ttsManager.setVoice(voice)` for `SYSTEM` mode and 2-arg for VieNeu), `ReaderSettingsPanel.kt`, and `ReaderScreen.kt` (reactive engine/voice observation, unbound + runtime-fallback safe routing, friendly Vietnamese voice labels, omit `"Mặc định hệ thống"` in VieNeu mode).
  - Update `SettingsViewModelTest.kt` and `ReaderViewModelTest.kt`.
- [ ] **Step 6 — Full Verification & Documentation Sync**:
  - Run full Tier 2 Android + Governance verification gates.
  - Update `docs/architecture.md`, `docs/progress.md`, `docs/changelog.md`, and `docs/plans/README.md`.

## Risks → Technical Controls

| Risk | Severity | Technical Control |
| :--- | :---: | :--- |
| Android 11–16 Package Visibility hides installed TTS engines (SherpaTTS, Samsung TTS) from `getEngines()` | High | Add `<queries><intent><action android:name="android.intent.action.TTS_SERVICE" /></intent></queries>` to `AndroidManifest.xml`, branch API 33+ `ResolveInfoFlags.of(0L)`, and clean timed-out probes via `AtomicReference` in `finally`. |
| Unbound `TtsManager` or runtime VieNeu→System fallback corrupts `TTS_VOICE` / `TTS_VIENEU_VOICE` | High | Observe `TTS_ENGINE_MODE`, `TTS_VOICE`, `TTS_VIENEU_VOICE` reactively in `ReaderViewModel`, route via `if (ttsState.isInitialized) ttsState.activeEngineMode else state.ttsEngineMode`, tag `TtsManager.pendingVoice` by engine mode, and reset stale `TTS_VOICE` on `TTS_SYSTEM_ENGINE` switch. |
| Premature `onDone`, short `< 0.50s` paragraph silent stall, JNI `write()` blocking Main-thread stop/release, skipped `pause()+flush()` on `release()`, or `AudioTrack.stop()` playing after Pause | High | Decouple synthesis via bounded `Channel<FloatArray>` + `Dispatchers.IO` writer with non-blocking atomic refcount (`enterTrackUse`/`exitTrackUse`/`tryReleaseTrack`, zero `join()`/`runBlocking`/lock across `WRITE_BLOCKING`); pin `activeTrackOps` and CAS `releaseRequested` in `release()` so `pause()+flush()` always runs before deferred `track.release()` and duplicate `release()` is a safe no-op; set API 31+ `startThresholdInFrames <= 4_800` and pad short utterances using synchronous `framesEnqueuedSinceLastFlush` (`< bufferSizeInFrames`) before `awaitDrain(speed)` + stall-watchdog. |
| `TtsService` initial DataStore hydration race, fallback Snackbar wipe, or `onDestroy()` teardown race | High | Separate initial hydration (no `stop()`, preserve `pendingPlayOnInit`) from runtime switches; retain `activeFallbackNotice` across `SystemTtsBackend.onReady`; keep backends service-scoped; run `onDestroy()` unload on `@ApplicationScope` with generation token check (zero `runBlocking`). |
| Missing `libsea_g2p_rs.so` in APK crashes app or breaks CI/unit tests | High | Wrap `Native.load("sea_g2p_rs", ..., UTF-8)` in `try/catch (UnsatisfiedLinkError | Throwable)`; show Vietnamese guidance in Settings; fall back to `SystemTtsBackend`; inject `ISeaG2pPhonemizer` so JVM tests need zero `.so`. |
| Native C heap leak, double-free on `last_error`, or thread-safety crash in `sea-g2p` | High | Map `sea_g2p_last_error()` as borrowed `String?` (never freed); map owned returns as `Pointer?`, read UTF-8, ALWAYS call `sea_g2p_string_free(ptr)` in `finally`; verify `abi_version == 1`; serialize handle calls under `Mutex`. |
| Deleting `sea_g2p.bin` (`memmap2`) or `.onnx`/`.data` files concurrently with `play()`/`download()` causes SIGBUS | High | Serialize `downloadModels()` & `deleteModels()` under `modelOperationMutex`: cancel + `join()` download, enter `Deleting` state (blocking `VieNeuTtsBackend`), call `synthesizer.unload()` + `phonemizer.close()` under their `Mutex`es BEFORE deleting files. |
| Dalvik/ART JVM heap OOM from `vieneu_v3_heads.npz` (52 MB) or MOSS 54-tensor caches (25.4 MB) | High | Stream `.npy` entries in `32 KB` chunks in `NpyNpzLoader` (never `readBytes()`); allocate reusable direct native-order `ByteBuffer`s for `MossStreamingCodec`; read ORT outputs via `getFloatBuffer()`/`getIntBuffer()` (never `tensor.value`) and close every tensor/result in `try/finally`. |
| `TtsTextPreprocessor` stripping quotes breaks `VieNeuTextChunker` dialogue grouping | High | Move `TtsTextPreprocessor.preprocess()` into `SystemTtsBackend` only; pass quote-intact paragraphs (with separator-only filtering) to `VieNeuTtsBackend`. |
| `:app:lint` (`InvalidPackage`) or R8 release build fails on JNA desktop refs / VieNeu `@Serializable` | High | Add JNA-scoped `InvalidPackage` ignore in `app/lint.xml` and explicit ProGuard `-dontwarn java.awt.**`/`java.beans.**`/`com.sun.jna.**` + `-keep` rules for `ai.onnxruntime.**`, `com.sun.jna.**`, `Library`, `SeaG2pLibrary`, and `tts.vieneu.**` `@Serializable`. |
| Thermal throttling, battery drain, or lingering RAM after auto-advance timeout (`State.Ended`) | High | `interOpNumThreads = 1`, `intraOpNumThreads = 2/4/6`, `session.intra_op.allow_spinning = "0"`, `> 2.5s` lead pacing, and 3-min idle auto-unload armed on `onDone`, `pause()`, and `stop()`. |
| Corrupted downloads, missing SHA-256 on 8th binary, cookie leakage, or crafted backup path traversal | High | Verify ALL **8 binary artifacts** by exact SHA-256 + byte size on `@ApplicationScope` via derived `OkHttpClient` (`CookieJar.NO_COOKIES`, `ResilientDohDns`), sanitize voice/engine/mode/thread keys in `restoreSettingFromBackup()`, and validate `^[a-zA-Z0-9_-]{1,64}$`. |
| `SettingsViewModel.kt` exceeds 450-line budget or 273 MB models hit Auto Backup 25 MB limit | Medium | Extract `SettingsModels.kt` (`SettingsViewModel.kt <= 450` lines) with `ImmutableList` UI collections; exclude `domain="file" path="tts_models"` in `backup_rules.xml` & `data_extraction_rules.xml`. |
| 16 KB page-size rejection on Android 15/16 or CI shell injection in `build-sea-g2p-android.yml` | Medium | Use `onnxruntime-android:1.32.0`, `jniLibs.useLegacyPackaging = false`, target-scoped `CARGO_TARGET_AARCH64_LINUX_ANDROID_RUSTFLAGS="-C link-arg=-Wl,-z,max-page-size=16384"`, `env:`-passed tag regex validation, and `llvm-readelf -l` verification. |

## Verification Plan

- **New Unit Test Classes**:
  - `app/src/test/java/com/personal/apptruyen/tts/SystemTtsBackendTest.kt`
  - `app/src/test/java/com/personal/apptruyen/tts/vieneu/AudioTrackStreamPlayerTest.kt`
  - `app/src/test/java/com/personal/apptruyen/tts/vieneu/VieNeuTextChunkerTest.kt`
  - `app/src/test/java/com/personal/apptruyen/tts/vieneu/VieNeuBpeTokenizerTest.kt`
  - `app/src/test/java/com/personal/apptruyen/tts/vieneu/NpyNpzLoaderTest.kt`
  - `app/src/test/java/com/personal/apptruyen/tts/vieneu/VieNeuSamplerTest.kt`
  - `app/src/test/java/com/personal/apptruyen/tts/vieneu/VieNeuModelManagerTest.kt`
  - `app/src/test/java/com/personal/apptruyen/tts/vieneu/SeaG2pPhonemizerTest.kt`
  - `app/src/test/java/com/personal/apptruyen/tts/vieneu/VieNeuTtsBackendTest.kt`
- **Modified Unit Test Classes**:
  - `app/src/test/java/com/personal/apptruyen/tts/TtsManagerTest.kt`
  - `app/src/test/java/com/personal/apptruyen/data/repository/BackupRepositoryTest.kt`
  - `app/src/test/java/com/personal/apptruyen/ui/settings/SettingsViewModelTest.kt`
  - `app/src/test/java/com/personal/apptruyen/ui/reader/ReaderViewModelTest.kt`
- **Mandatory Commands (Windows PowerShell 5.1)**:
  - Tier 1: `.\gradlew.bat compileDebugKotlin`
  - Tier 2 (Android): `.\gradlew.bat ktlintCheck; .\gradlew.bat :app:lint; .\gradlew.bat testDebugUnitTest; .\gradlew.bat assembleDebug`
  - Tier 2 (Governance): `node --test .agents/scripts/*.test.js; node scripts/verify-docs.mjs`
- **Wiring & Negative Probes**:
  - **Wiring Probe 1 (Manifest, Lint & Backup Exclusions)**: Verify merged debug manifest contains `<queries><intent><action android:name="android.intent.action.TTS_SERVICE" /></intent></queries>`, `:app:lint` passes with `abortOnError = true; checkDependencies = true` using JNA-scoped `InvalidPackage` rule in `app/lint.xml`, and both XML backup rules exclude `domain="file" path="tts_models"`.
  - **Wiring Probe 2 (No Cookie Leakage & 8-Binary Completeness)**: In `VieNeuModelManagerTest`, assert `MockWebServer` recorded requests carry ZERO `Cookie` header even when base `OkHttpClient` has a populated `CookieJar`, and assert all **8 binary artifacts** enforce exact SHA-256 + byte-size verification.
  - **Negative Probe 1 (Missing `libsea_g2p_rs.so` & Fallback Snackbar Retention)**: Verify `SeaG2pPhonemizer` returns `isNativeLibraryAvailable() == false` without throwing, and verify `TtsService` retains `activeFallbackNotice` even after `SystemTtsBackend.onReady(hasVi = true)` fires.
  - **Negative Probe 2 (Tampered SHA-256, Path Traversal in Manifest/Backup & Concurrent Delete)**: Verify `VieNeuModelManager` rejects SHA-256 mismatch (deleting `.part`), rejects `"../evil"` in voice manifest, `SettingsKeys.restoreSettingFromBackup()` sanitizes `"../evil"` / invalid engine mode, and `deleteModels()` blocks concurrent `play()` under `Deleting` state until handles close and files delete.
  - **Negative Probe 3 (CI Workflow Dry Inspection & Line Budget Check)**: Verify `.github/workflows/build-sea-g2p-android.yml` passes `inputs.sea_g2p_tag` via `env:` (no inline `${{ inputs.* }}` in `run:`), uses target-scoped `CARGO_TARGET_AARCH64_LINUX_ANDROID_RUSTFLAGS`, checks all 8 `sea_g2p_*` symbols via `llvm-nm`, checks 16 KB ELF alignment via `llvm-readelf`, and verify `SettingsViewModel.kt <= 450` lines.

## Test Contract

| # | Behavior | Input | Expected Outcome / Vietnamese Error |
| :--- | :--- | :--- | :--- |
| TC-01 | System TTS engine switch persists, clears stale voice, reloads offline voices, rejects stale init callbacks, and falls back if restored engine is missing | `SettingsViewModel.setSystemTtsEngine("com.k2fsa.sherpa.onnx.tts.engine")` + `SystemTtsBackendTest` rapid rebind & uninstalled package tests | Persists `TTS_SYSTEM_ENGINE`, clears stale `TTS_VOICE = ""`, re-queries `ISystemTtsInspector.getOfflineVietnameseVoices(pkg)` without starting `TtsService`; `SystemTtsBackend` ignores stale `initGeneration` callbacks and falls back to device default engine if a restored engine package fails init. |
| TC-02 | System vs VieNeu voice routing & mode-tagged `pendingVoice` stay isolated when unbound, bound, and after runtime fallback | Select System voice `"vi-vn-x-gda-local"`, switch mode to `VIENEU_TURBO` (while `TtsManager` is unbound), select `"ngoc_huyen_pro"` (`TtsManagerTest` mode-tagged replay), then simulate runtime fallback (`activeEngineMode = SYSTEM`) and select `"vi-vn-x-gdb-local"` | Unbound VieNeu selection writes `TTS_VIENEU_VOICE` via 2-arg `setVoice(id, VIENEU_TURBO)` (never clobbering `TTS_VOICE` or replaying mismatched System voice onto VieNeu); post-fallback selection writes `TTS_VOICE` via 1-arg `setVoice(id)` (never writing System voice into `TTS_VIENEU_VOICE`). |
| TC-03 | CPU thread setting clamps to `{2, 4, 6}` & all 4 new TTS keys survive backup/restore with strict sanitization | `setTtsCpuThreads(2 / 4 / 6 / 99 / 0)`, `BackupRepository` ZIP round-trip, crafted backup with `tts_engine_mode="hack"`, `tts_vieneu_voice="../evil"`, `tts_cpu_threads="3.5"` | Valid `2/4/6` persist; invalid threads clamp to `4`; Float-corrupted `tts_cpu_threads` heals to `Int`; crafted backup normalizes mode → `"system"`, voice → `"minh_quan_pro"`, and rejects unsafe package names. |
| TC-04 | `VieNeuTextChunker` splits Vietnamese quoted dialogue & long sentences faithfully (quotes preserved for VieNeu) | Paragraphs with `"Rồi sao nữa? Đi thôi!"`, numbers (`hai nghìn không trăm ba mươi mốt`), connectors, separator lines, and > 256 chars | VieNeu path preserves quotes into `VieNeuTextChunker` (unlike `SystemTtsBackend` which uses `TtsTextPreprocessor`); packs `<= 256` chars (+15 tail slack); never splits adjacent number words; computes `maxExpectedFrames` and `pausePadSamples` accurately. |
| TC-05 | `VieNeuBpeTokenizer` encodes IPA phonemes & special tokens identically to `tokenizer.json` | Vietnamese IPA strings + `<|emotion_0|>` + unmapped codepoints | Applies NFC, splits special tokens literally, applies GPT-2 regex + `bytesToUnicode` + rank-ordered BPE merges (pair-array & string formats), maps unknowns to `unk_token_id = 43`. |
| TC-06 | `NpyNpzLoader` streams `.npy` v1.0/v2.0 `<f2` float16, `<f4` float32, `<f8` scalar & rejects corrupt inputs | Synthetic `.npz` ZIP with valid `<f2`/`<f4`/`<f8` entries + negative tests (bad magic, Fortran order, truncated bytes, oversized shape) | Exact float32 conversion for float16 normal/subnormal/negative/zero values using chunked streaming reads (zero `readBytes()`); throws clear `IllegalStateException` on corrupt/oversized entries. |
| TC-07 | `VieNeuSampler` enforces repetition history window (64), sign-aware penalty, top-k/top-p, speaker anchor LayerNorm & `ENCODER_PAD_CODE` strip | Known logits, negative/positive penalized tokens, `temp=0` greedy vs seeded nucleus sampling, 192-d speaker vector, `ref_codes` ending in `455` | Positive penalized logits divide by `1.2f`, negative multiply by `1.2f`; window evicts oldest frame after 64 additions; `computeSpeakerAnchor` matches reference within `1e-5f`; `embedRows` masks `audio_pad = 1024`; trailing `455` pad frame is stripped on voice load. |
| TC-08 | `VieNeuModelManager` downloads all 8 binaries atomically with SHA-256 verification on `@ApplicationScope`, skips verified files on resume, and sends zero cookies | `MockWebServer` serving valid artifacts + second run with pre-existing verified files + fast `refreshStatus()` | All **8 binaries** + configs + voices exist with exact hashes, zero `.part` files remain, second run issues 0 HTTP requests for verified files, zero `Cookie` headers are sent, and cold-start `refreshStatus()` succeeds without re-hashing. |
| TC-09 | `VieNeuModelManager` rejects SHA-256 mismatch, low disk space, cancellation, and unsafe voice IDs | Tampered file bytes / low `availableBytes` / cancelled download coroutine / voice ID `"../evil"` | Deletes `.part`, leaves no corrupt final file, and emits 100% Vietnamese errors (`"Xác thực SHA-256 thất bại..."`, `"Không đủ dung lượng bộ nhớ trống..."`, `"Danh sách giọng đọc không hợp lệ..."`). |
| TC-10 | `VieNeuModelManager.deleteModels()` serializes under `modelOperationMutex`, cancels active download, enters `Deleting`, and closes native handles before deleting | Active download + loaded ORT/`sea-g2p` handles + concurrent `play()` attempt during `deleteModels()` | Cancels & joins download, sets `Deleting` (rejecting concurrent `play()`), calls `synthesizer.unload()` & `phonemizer.close()` strictly before unlinking files, then resets to `NotDownloaded`. |
| TC-11 | `SeaG2pPhonemizer` degrades safely on `UnsatisfiedLinkError`, handles borrowed `last_error`, and always frees owned C strings | Missing native `.so` (`UnsatisfiedLinkError`) + mock `SeaG2pLibrary` with valid/throwing UTF-8 decode + error path calling `sea_g2p_last_error()` | Missing `.so` returns `isNativeLibraryAvailable() == false` with no crash; ABI mismatch is rejected; `sea_g2p_string_free(ptr)` is ALWAYS called for owned pointers in `finally` and NEVER called on `sea_g2p_last_error()`. |
| TC-12 | `AudioTrackStreamPlayer` & `VieNeuTtsBackend` enforce non-blocking pinned `release()` (`pause()+flush()` before deferred `track.release()`, duplicate-call idempotency), synchronous `framesEnqueuedSinceLastFlush` short `< 0.50s` utterance padding + API 31+ `startThresholdInFrames`, buffer pacing (`> 2.5s`), `awaitDrain` before `onDone`, 3-min idle unload on `onDone`/`pause()`/`stop()`, and fallback notice preservation | `AudioTrackStreamPlayerTest` (in-flight `write()` during synchronous `stopImmediate()`/`release()`, duplicate/concurrent `release()` calls, short 4-frame `0.32s` `< 24,000`-frame utterance `"Được."` padded via synchronous `framesEnqueuedSinceLastFlush`, API 31+ threshold) + `VieNeuTtsBackendTest` (lead `3.0s -> 1.0s`, slow drain + stall-watchdog, `TestScope.advanceTimeBy(180_000L)` after `onDone`/`pause()`, missing native G2P) | `stopImmediate()`/`release()` return immediately without `join()`/`runBlocking`; `release()` invokes `pause()` + `flush()` strictly BEFORE deferred `track.release()` runs in the waking writer's `finally`, and duplicate `release()` is a safe no-op without touching `track`; short `< 0.50s` utterances zero-pad to `bufferSizeInFrames` using `framesEnqueuedSinceLastFlush` and finish playback before `onDone` without hitting stall watchdog; generation pauses while lead > `2.5s`; idle unload fires 3 min after `onDone`/`pause()`/`stop()` (cancelled by new `speak()`); missing G2P/model triggers fallback with preserved Vietnamese message. |

## Audit History

<!-- Reviewer appends "### Audit Run N" below. Do not edit sections above. -->

### Audit Run 1

- **Reviewer**: `@reviewer` (`[REVIEWER_MODEL: inherit]`) — Primary Audit Pass
- **Date**: 2026-12-09
- **Plan Revision Audited**: Revision 1
- **verify-plan.mjs**: `CRITIC_REQUIRED yes` · `PLAN_VERIFIED OK` (`[CMD]` pre-run by orchestrator; verified structure against `[SRC] scripts/verify-plan.mjs:9-41`)

#### Prior-Finding Verification Table
| Prior Finding | Status | Evidence |
| :--- | :---: | :--- |
| *(None — Initial Audit Run)* | N/A | Initial audit of Revision 1 |

#### Findings

1. **`[BLOCKER]` B-1 — `ReaderViewModel` / `ReaderScreen` / `ReaderSettingsPanel` Voice Routing Fails When `TtsService` Is Unbound or After Runtime Fallback (Violates TC-02)**
   - **Evidence:**
     - `[SRC] app/src/main/java/com/personal/apptruyen/tts/TtsManager.kt:33-34,105-108,348-356` & `[SRC] app/src/test/java/com/personal/apptruyen/tts/TtsManagerTest.kt:97-110`: `TtsManager` is lazy and MUST NOT bind `TtsService` until `play()`, `seekAndPlay()`, or `setContentForAutoAdvance()`. Until bound, `ttsManager.state.value` stays at default `TtsService.TtsState()` (`engineMode == SYSTEM`, `availableVoices == emptyList()`).
     - `[SRC] app/src/main/java/com/personal/apptruyen/ui/reader/ReaderViewModel.kt:414-440,475,1079-1085`: `loadDefaultSettings()` reads `SettingsKeys.TTS_VOICE` once via `dataStore.data.first()` and calls `ttsManager.setVoice(defaultVoice)`, queuing `pendingVoice` in `TtsManager`. `setTtsVoice()` writes `SettingsKeys.TTS_VOICE`.
     - `[SRC] app/src/main/java/com/personal/apptruyen/ui/reader/ReaderSettingsPanel.kt:44-46,428-479` & `[SRC] app/src/main/java/com/personal/apptruyen/ui/reader/ReaderScreen.kt:427-429`: Always displays `"Mặc định hệ thống"` (`onSelectTtsVoice("")`) and renders raw `String` IDs from `ttsState.availableVoices`.
   - **Problem:** Plan line 47 routes `ReaderViewModel.setTtsVoice()` by checking `ttsManager.state.value.engineMode == TtsEngineMode.VIENEU_TURBO`.
     1. Before `TtsService` binds, `ttsManager.state.value.engineMode` is still `SYSTEM` even when `DataStore` has `TTS_ENGINE_MODE = "vieneu_turbo"`, causing `setTtsVoice()` to overwrite `TTS_VOICE` instead of `TTS_VIENEU_VOICE` (violates TC-02).
     2. `loadDefaultSettings()` sending `TTS_VOICE` to `ttsManager.setVoice()` when `TTS_ENGINE_MODE == "vieneu_turbo"` leaves a System voice in `TtsManager.pendingVoice`, which `onServiceConnected` (`TtsManager.kt:105-108`) replays onto `VieNeuTtsBackend`.
     3. Conversely, when `TtsService` is bound and fell back at runtime (`VIENEU_TURBO` → `SYSTEM`), `ttsState.availableVoices` holds System voices; routing solely by DataStore's configured mode would write a System voice into `TTS_VIENEU_VOICE`.
     4. `ReaderSettingsPanel` still hard-codes `"Mặc định hệ thống"` (`""`) and displays raw snake_case VieNeu IDs (e.g., `"minh_quan_pro"`) instead of Vietnamese labels.
   - **Required Fix:** Add `activeEngineMode: TtsEngineMode` and structured `availableVoiceOptions: ImmutableList<TtsVoiceOption>` (`id`, `label`) to `TtsService.TtsState`; observe `TTS_ENGINE_MODE`, `TTS_VOICE`, and `TTS_VIENEU_VOICE` reactively from `dataStore.data` inside `ReaderViewModel` (zero constructor churn); never queue `TTS_VOICE` to `ttsManager.setVoice()` when `TTS_ENGINE_MODE == VIENEU_TURBO`; route `setTtsVoice()` using `if (ttsState.isInitialized) ttsState.activeEngineMode else state.ttsEngineMode`; and update `ReaderSettingsPanel` to display localized labels and omit `"Mặc định hệ thống"` when `activeEngineMode == VIENEU_TURBO`.

2. **`[BLOCKER]` B-2 — `AudioTrackStreamPlayer` / `VieNeuTtsBackend` Missing Drain Synchronization Before `onDone`, Immediate Cutoff (`pause()` + `flush()`), and Buffer-Pacing Concurrency Contract**
   - **Evidence:**
     - `[SRC] app/src/main/java/com/personal/apptruyen/tts/TtsService.kt:344-379,623-644`: `onDone(utteranceId)` immediately advances `currentIndex` and starts the next paragraph (or calls `finishChapterForAutoAdvance()` → `ReaderViewModel.autoNextChapter()` → `setContentForAutoAdvance()` → `stop()`), while `pause()`/`stop()` must silence playback immediately.
     - `[URL]` Android `AudioTrack` `MODE_STREAM` specification: `AudioTrack.stop()` plays out remaining queued buffers instead of stopping immediately (`pause()` followed by `flush()` is required for instant cutoff); `write(..., WRITE_BLOCKING)` blocks the calling thread inside JNI until buffer space frees or `pause()`/`flush()` unblocks it; `setPlaybackParams(speed, pitch)` can throw `IllegalArgumentException`/`IllegalStateException` on API 26–36 OEM/BT HALs.
   - **Problem:** Plan lines 115–117, 195, and TC-12 leave three critical streaming audio bugs unspecified:
     1. **Premature `onDone` cutoff:** At 48 kHz mono `ENCODING_PCM_FLOAT` (`192 KB/s`), up to `2.5s` of synthesized audio can remain unplayed when the synthesis loop finishes writing the last chunk. Firing `onDone(utteranceId)` without awaiting playback drain causes the next paragraph or chapter transition to truncate the last 1–2.5 seconds of every paragraph/chapter.
     2. **Buffer size vs `> 2.5s` pacing & cancellation block:** `2.5s` of buffered lead at `2.0x` speed requires `960 KB` of PCM float data, far exceeding `AudioTrack.getMinBufferSize()` (~16–32 KB). Writing directly via `WRITE_BLOCKING` into a small native track makes `bufferedLeadSeconds(speed) > 2.5f` unreachable AND blocks the synthesis coroutine inside JNI so `stop()` cannot cancel via `ensureActive()`.
     3. **Non-immediate stop:** Calling `AudioTrack.stop()` on `pause()`/`stop()` lets buffered audio continue playing after the user taps Pause/Stop.
   - **Required Fix:** Specify a concrete `AudioTrackStreamPlayer` architecture: (a) modest native `AudioTrack` buffer (e.g., `maxOf(minBuf * 4, 48_000 * 4 / 2)` with `USAGE_MEDIA` + `CONTENT_TYPE_SPEECH`) fed by a dedicated writer coroutine over a bounded `Channel<FloatArray>` (so synthesis checks `bufferedLeadSeconds(speed) > 2.5f` using total queued + written frames minus unsigned `playbackHeadPosition` without blocking cancellation); (b) `stopImmediate()` calling `pause()` + `flush()` under lock + cancelling/draining the channel (never racing `release()` with `write()`); (c) `awaitDrain(speed)` (checking unsigned `playbackHeadPosition` with an API 26 stall-watchdog deadline) BEFORE emitting `onDone(utteranceId)`; (d) safe `try/catch` around `setPlaybackParams`; and (e) extend `TC-12` to test `awaitDrain` before `onDone` and immediate flush on `stop()`.

3. **`[BLOCKER]` B-3 — `TtsService` Startup Race (Initial DataStore Hydration vs `onServiceConnected`), Fallback Snackbar Wipe, and Non-Blocking `onDestroy()` / Scoping**
   - **Evidence:**
     - `[SRC] app/src/main/java/com/personal/apptruyen/tts/TtsService.kt:205-206,229-240,251-275,314-333`: Currently initializes `TextToSpeech` synchronously in `onCreate()`, clears `errorMessage = if (!hasVi) ... else null` inside `onInit(SUCCESS)` (line 318), and cancels `serviceScope` synchronously in `onDestroy()` (line 252).
     - `[SRC] app/src/main/java/com/personal/apptruyen/tts/TtsManager.kt:96-141`: `onServiceConnected` immediately replays `pendingSpeed`, `pendingPitch`, `pendingVoice`, `pendingContent`, and `pendingPlay` (`svc.play()`).
     - `[SRC] app/src/main/java/com/personal/apptruyen/ui/reader/ReaderScreen.kt:480-489`: `LaunchedEffect(ttsState.errorMessage)` immediately clears `showTtsError = null` the instant `ttsState.errorMessage` becomes `null`.
     - `[SRC] .agents/rules/01-coding.md:18`: `runBlocking` is strictly forbidden in `src/main`.
   - **Problem:**
     1. **Initial hydration race:** `dataStore.data` emits asynchronously on IO while `TtsManager.onServiceConnected` replays `svc.play()` right after `onCreate()`. If `TtsService` eagerly starts `SystemTtsBackend` in `onCreate()` and then switches on the first `DataStore` emission for `VIENEU_TURBO` / SherpaTTS, the "mode switch stops active utterance" rule kills playback immediately. Conversely, if `TtsService` waits for the first emission and runs the same "stop + switch" path on first hydration, it wipes `pendingPlayOnInit`.
     2. **Fallback Snackbar instantly vanishes:** When `VieNeuTtsBackend` falls back to `SystemTtsBackend` with a Vietnamese `errorMessage` (Plan line 108), `SystemTtsBackend`'s `onInit(SUCCESS)` fires ~50–150ms later and sets `errorMessage = null` (`TtsService.kt:318`), causing `ReaderScreen.kt:486-488` to dismiss the fallback Snackbar before the user can see it.
     3. **`onDestroy()` teardown & backend scoping:** `TtsService.onDestroy()` cancels `serviceScope` on Main thread; unloading `VieNeuOnnxSynthesizer` / closing `SeaG2pPhonemizer` (`suspend` under `Mutex`) cannot run on cancelled `serviceScope` or via `runBlocking`. Additionally, binding `SystemTtsBackend`/`VieNeuTtsBackend` as `@Singleton` would leak the first `TtsService` callback/scope across service stop/recreate cycles.
   - **Required Fix:** Explicitly separate **initial config hydration** (initialize target backend WITHOUT calling `stop()`, preserving `pendingPlayOnInit` and `pendingContent`) from **runtime config changes**; preserve active fallback notices across `SystemTtsBackend.onReady`; keep `SystemTtsBackend`/`VieNeuTtsBackend` scoped to `TtsService` instances (injecting `@Singleton` `IVieNeuModelManager`, `ISeaG2pPhonemizer`, `VieNeuOnnxSynthesizer`); and run `onDestroy()` native unload on `@ApplicationScope` (`Dispatchers.IO`) guarded by a session/generation check so a rapid service restart is never unloaded by a stale destroy job.

4. **`[MAJOR]` M-1 — `TtsTextPreprocessor.preprocess()` Strips Quotation Marks Before `VieNeuTextChunker`, Breaking Quote-Aware Dialogue Splitting**
   - **Evidence:**
     - `[SRC] app/src/main/java/com/personal/apptruyen/tts/TtsService.kt:781`: Runs `TtsTextPreprocessor.preprocess(paragraphs[currentIndex])` unconditionally before speaking.
     - `[SRC] app/src/main/java/com/personal/apptruyen/tts/TtsTextPreprocessor.kt:42,82-83`: `QUOTES_REGEX = Regex("[\"“”]")` strips all quotation marks.
     - `[SRC] core_utils.py:361-365` (upstream reference): `split_into_sentences` requires raw text with quotes intact so `?`/`!` inside Vietnamese dialogue (`"Rồi sao nữa? Đi thôi!"`) stay grouped together before `sea-g2p` normalizes punctuation.
   - **Problem:** Leaving `TtsTextPreprocessor.preprocess()` ahead of `VieNeuTtsBackend.speak()` deletes all `"` `“` `”` before `VieNeuTextChunker` runs, defeating TC-04 on real novel chapters.
   - **Required Fix:** Apply full `TtsTextPreprocessor.preprocess()` inside `SystemTtsBackend` only; for `VieNeuTtsBackend`, pass paragraph text preserving quotes (stripping only separator lines `[-_+=*~]{3,}` / blank checks before passing to `VieNeuTextChunker` → `SeaG2pPhonemizer`).

5. **`[MAJOR]` M-2 — `app/lint.xml` Missing from `## Technical Plan` (`InvalidPackage` Failure Under `checkDependencies = true`) & Missing JNA R8 `-dontwarn` Rules**
   - **Evidence:**
     - `[SRC] app/build.gradle.kts:79-85`: `lint { abortOnError = true; checkDependencies = true }`.
     - `[SRC] app/lint.xml:1-8`: Exists and currently only ignores `PropertyEscape` for `local.properties`.
     - `[SRC] app/proguard-rules.pro:1-79` & `[URL]` JNA Android Lint/R8 documentation: `net.java.dev.jna:jna:5.19.1@aar` references desktop `java.awt.*` / `java.beans.*` classes absent on Android, causing `:app:lint` (`InvalidPackage`) and release R8 builds to fail without targeted `app/lint.xml` suppression and `-dontwarn java.awt.**` / `-dontwarn com.sun.jna.**`.
     - `[SRC] .agents/rules/05-plan-review.md:3-4`: `app/lint.xml` is a gated lint config and MUST be declared under `## Technical Plan` before `[PLAN_APPROVED]`.
   - **Required Fix:** Add `- [MODIFY] app/lint.xml` to `## Technical Plan` (`Declared File Changes`) with JNA-scoped `<issue id="InvalidPackage"><ignore regexp="jna.*" /></issue>` (do NOT disable `InvalidPackage` globally), and explicitly specify `-dontwarn java.awt.**`, `-dontwarn com.sun.jna.**`, and `-keep class * implements com.sun.jna.Library { *; }` in Step 1's `proguard-rules.pro` rules.

6. **`[MAJOR]` M-3 — `VieNeuModelManager` Binary Artifact Count Error (8 vs 7), Concurrent `deleteModels()`/`play()`/`download()` SIGBUS Race, and Missing `@ApplicationScope` for 273 MB Downloads**
   - **Evidence:**
     - `[SRC] vieneu-v3-turbo-upstream-spec.md:24-53`: Lists **8** binary artifacts with exact byte sizes and SHA-256 hashes (`sea_g2p.bin`, `vieneu_prefill.onnx`, `vieneu_decode_step.onnx`, `vieneu_acoustic_cached.onnx`, `vieneu_backbone_shared.data`, `vieneu_v3_heads.npz`, `moss_audio_tokenizer_decode_step.onnx`, `moss_audio_tokenizer_decode_shared.data` = 272,851,808 bytes). Plan line 124 incorrectly states *"All 7 binary artifacts"*.
     - `[SRC] app/src/main/java/com/personal/apptruyen/di/AppModule.kt:39-42`: `@ApplicationScope` provides the app-scoped IO `CoroutineScope`.
     - `[SRC] app/src/main/java/com/personal/apptruyen/tts/TtsManager.kt:273-277` & `[SRC] app/src/main/java/com/personal/apptruyen/tts/TtsService.kt:960-985`: `ttsManager.stop()` is fire-and-forget, and Media3 notification / Bluetooth buttons can trigger `play()` asynchronously.
   - **Problem:**
     1. Specifying "All 7 binary artifacts" risks omitting SHA-256 verification on 1 of the 8 binaries (e.g., `sea_g2p.bin`).
     2. `deleteModels()` unloading ONNX and closing `sea-g2p` sequentially without holding an exclusive `modelOperationMutex` / `Deleting` state across teardown + deletion (and without cancelling + awaiting any in-flight download job) allows a concurrent `play()` or active download to re-open `memmap2`-mapped `sea_g2p.bin` or write `.part` files mid-deletion, risking native **SIGBUS** or corrupt files.
     3. Running the ~273 MB download inside `SettingsViewModel.viewModelScope` would abort the download whenever the user navigates away from Settings; cold-start status checks must also avoid re-hashing 273 MB on every Settings launch.
   - **Required Fix:** Fix artifact count to **all 8 binary artifacts** with exact SHA-256 + byte-size checks; launch downloads inside `@Singleton VieNeuModelManager` on `@ApplicationScope`; serialize `downloadModels()` and `deleteModels()` under a `modelOperationMutex` (cancelling + joining active download, transitioning state to `Deleting`, unloading/closing native handles, then deleting directory, while `VieNeuTtsBackend` refuses to open handles unless state is `Ready`); and distinguish fast cold-start `refreshStatus()` (existence + exact byte sizes + manifest voice files) from download/resume SHA-256 verification.

7. **`[MAJOR]` M-4 — Android JVM Heap OOM Risk in `NpyNpzLoader` & `MossStreamingCodec` + Missing Cross-Device `TTS_SYSTEM_ENGINE` Fallback & Backup Sanitization**
   - **Evidence:**
     - `[SRC] vieneu-v3-turbo-upstream-spec.md:35-39` & `[SRC] codec_browser_onnx_meta.json:225-576`: `vieneu_v3_heads.npz` is `52,219,622` bytes (uncompressed float32 `audio_emb` alone = `50.33 MB`), and `MossStreamingCodec`'s 24 attention cache tensors (`ctx = 500/800/1200/1600`) total `25.4 MB` float32 per `decode_step`.
     - `[SRC] app/src/main/java/com/personal/apptruyen/data/local/SettingsDataStore.kt:112-153` & `[SRC] app/src/main/java/com/personal/apptruyen/data/repository/BackupRepository.kt:558-565`: `importBackup` restores serialized settings across devices via `SettingsKeys.restoreSettingFromBackup()`.
   - **Problem:**
     1. Plan line 215 says *"Copy KV-cache and MOSS streaming state buffers into reusable owned Java arrays"*. Reading `vieneu_v3_heads.npz` via `readBytes()` (100+ MB heap spike) or calling `OnnxTensor.value` (boxed nested `Array`s, ~4× overhead) + holding 25.4 MB MOSS caches on the Dalvik/ART Java heap risks `OutOfMemoryError` and heavy GC pauses.
     2. Backup restore sanitization & cross-device engine fallback have 3 gaps: (a) `restoreSettingFromBackup()` does not specify validating `TTS_ENGINE_MODE` (valid enum IDs only) or `TTS_VIENEU_VOICE` (`^[a-zA-Z0-9_-]+$`, preventing path traversal via crafted backup ZIP); (b) `SystemTtsBackend` does not specify falling back to device default (`engine = null`) if a backup-restored `TTS_SYSTEM_ENGINE` package is uninstalled on the target phone; (c) switching `TTS_SYSTEM_ENGINE` in Settings leaves stale `TTS_VOICE` from the previous engine (e.g., Google TTS voice shown after switching to SherpaTTS).
   - **Required Fix:** Mandate streaming chunked `NpyNpzLoader` reads (no whole-entry `readBytes()`), direct native-order `ByteBuffer` (`FloatBuffer`/`IntBuffer`) reuse for `MossStreamingCodec`'s 54 tensors, and `OnnxTensor.getFloatBuffer()`/`getIntBuffer()` (NEVER `tensor.value`); sanitize `TTS_ENGINE_MODE`, `TTS_VIENEU_VOICE`, and `TTS_CPU_THREADS` in `restoreSettingFromBackup()`; fall back to device default engine in `SystemTtsBackend` if a configured `enginePackage` is missing/fails init; and reset/guard stale `TTS_VOICE` when `TTS_SYSTEM_ENGINE` changes.

8. **`[MAJOR]` M-5 — `SettingsViewModel.kt` File-Size Budget Breach (Already 448 / 450 Lines) & `ImmutableList` UI State Contract**
   - **Evidence:**
     - `[SRC] app/src/main/java/com/personal/apptruyen/ui/settings/SettingsViewModel.kt:1-448`: Currently **448 lines**, only 2 lines below the `<= 450` line ViewModel budget in `[SRC] .agents/rules/01-coding.md:28` and `[SRC] .agents/skills/apptruyen-audit/SKILL.md:11`.
     - `[SRC] .agents/rules/03-ui.md:14`: Requires UI state collections to use `ImmutableList`.
   - **Problem:** Adding System TTS engine/voice discovery, VieNeu mode/voice/CPU threads, and model download/cancel/delete orchestration directly into `SettingsViewModel.kt` will push it to ~580–620 lines, violating the 450-line ViewModel ceiling.
   - **Required Fix:** Extract value types (`ReaderThemeOption`, `AppThemeMode`, `BackupState`, `SettingsState`, and `mapBackupErrorMessage`) into a declared helper file (e.g., `[NEW] app/src/main/java/com/personal/apptruyen/ui/settings/SettingsModels.kt`) so `SettingsViewModel.kt` stays `<= 450` lines, and explicitly type all new UI lists (`installedSystemEngines`, `systemVietnameseVoices`, `vieNeuVoices`) as `ImmutableList`.

9. **`[MINOR]` m-1 — GitHub Actions `build-sea-g2p-android.yml` Target-Scoped `RUSTFLAGS` & `inputs.tag` Shell-Injection Prevention**
   - **Evidence:** `[SRC] .github/workflows/ci.yml:9-10` & Plan lines 186, 245.
   - **Recommendation:** Use `CARGO_TARGET_AARCH64_LINUX_ANDROID_RUSTFLAGS="-C link-arg=-Wl,-z,max-page-size=16384"` instead of global `RUSTFLAGS` (avoids breaking host `build.rs`/proc-macros), set `CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER="$ANDROID_NDK_LATEST_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin/aarch64-linux-android26-clang"`, and pass `${{ inputs.tag }}` exclusively via `env:` before regex validation (never inline in `run:`).

10. **`[MINOR]` m-2 — Explicit JNA UTF-8 String Encoding Option & `sea_g2p_last_error()` Borrowed Return Mapping**
    - **Evidence:** `[SRC] vieneu-v3-turbo-upstream-spec.md:14-23`.
    - **Recommendation:** Pass `mapOf(Library.OPTION_STRING_ENCODING to "UTF-8")` to `Native.load(...)` so Vietnamese strings never depend on JVM default charset; map `sea_g2p_last_error()` as borrowed `String?` (NEVER pass to `sea_g2p_string_free()`), while mapping `sea_g2p_phonemize`/`normalize`/`punc_norm` as owned `Pointer?` freed in `finally`.

11. **`[MINOR]` m-3 — `SystemTtsEngineCatalog` API 33+ `ResolveInfoFlags`, Timed-Out Probe Cleanup, Idle Unload on `onDone`, and `ENCODER_PAD_CODE (455)` Strip**
    - **Evidence:** `[SRC] app/build.gradle.kts:22,26`, `[SRC] app/src/main/java/com/personal/apptruyen/tts/TtsService.kt:414-419`, `[SRC] core_utils.py:125-134`.
    - **Recommendation:** Guard `PackageManager.queryIntentServices` for API 33+ (`ResolveInfoFlags.of(0L)`); store the probe `TextToSpeech` instance in an `AtomicReference` BEFORE suspending in `withTimeoutOrNull(4_000L)` so timed-out probes always call `shutdown()` in `finally`; schedule the 3-min idle unload timer on `onDone` as well as `pause()`/`stop()` so `TtsService.handleAutoAdvanceTimeout()` (`State.Ended`) also frees ~650 MB RAM; and strip trailing `codebook-0 == 455` (`ENCODER_PAD_CODE`) when loading `ref_codes.txt` per `core_utils.py:125-134`.

#### Mental Simulation Matrix (S1–S6)
| Scenario | Status | Concrete Evidence (`[SRC]` / `[CMD]` / `[URL]`) |
| :--- | :---: | :--- |
| **S1 — Cold Start, Build & Toolchain** | **FAIL** | `[SRC] app/build.gradle.kts:79-85` (`lint { abortOnError = true; checkDependencies = true }`) + `[SRC] app/lint.xml:1-8` (missing JNA `InvalidPackage` rule, undeclared in Technical Plan, M-2); `[SRC] app/proguard-rules.pro:1-79` (needs `-dontwarn java.awt.**`, M-2); `[SRC] SettingsViewModel.kt:1-448` (448/450 line budget breach, M-5); `[SRC] vieneu-v3-turbo-upstream-spec.md:35` & `codec_browser_onnx_meta.json:225-576` (OOM risk without streaming NPZ & direct `ByteBuffer`s, M-4). Verified Maven deps `onnxruntime-android:1.32.0` & `jna:5.19.1@aar` (16 KB aligned) via `[URL]` web search. |
| **S2 — Lifecycle, Process Death & Foreground Services** | **FAIL** | `[SRC] TtsService.kt:205-206,251-275,314-333,344-379,623-644`, `[SRC] TtsManager.kt:96-141`, `[SRC] ReaderScreen.kt:480-489`: Unspecified `AudioTrack` `awaitDrain()` before `onDone` & `pause()+flush()` immediate stop (B-2); startup DataStore hydration race & fallback Snackbar wipe at `TtsService.kt:318` / `ReaderScreen.kt:486-488` & `onDestroy()` non-blocking cleanup (B-3); missing `@ApplicationScope` for 273 MB download (M-3). |
| **S3 — Room 3 Database, Migrations & ZIP Backup/Restore** | **FAIL** | Room 3 DB v9 untouched (`[SRC] AppModule.kt:66-85` — PASS); however `[SRC] SettingsDataStore.kt:112-153` & `[SRC] BackupRepository.kt:558-565` lack `TTS_ENGINE_MODE`/`TTS_VIENEU_VOICE` backup sanitization and uninstalled `TTS_SYSTEM_ENGINE` fallback on cross-device restore (M-4). |
| **S4 — Concurrency, Single-Source State & Cross-Task Flow** | **FAIL** | Single-source state unaffected (`[SRC] SettingsDataStore.kt:22-51` — PASS); however `[SRC] ReaderViewModel.kt:414-440,1079-1085` + `[SRC] TtsManager.kt:33-34,105-108` break TC-02 voice routing when unbound or in fallback (B-1); `[SRC] TtsTextPreprocessor.kt:42,83` strips quotes before `VieNeuTextChunker` (M-1); concurrent `deleteModels()` vs `play()`/`download()` risks `memmap2` SIGBUS (M-3). |
| **S5 — Security, Cookies, WebView & Cleartext Boundary** | **FAIL** | `[SRC] AndroidManifest.xml:25,35,42` (`usesCleartextTraffic="false"`, services `exported="false"`) and derived `OkHttpClient` with `CookieJar.NO_COOKIES` (`[SRC] AppModule.kt:52-64`) are PASS; however plan line 124 miscounts "7 binary artifacts" instead of 8 (`[SRC] vieneu-v3-turbo-upstream-spec.md:24-53`, M-3) and `restoreSettingFromBackup()` lacks `^[a-zA-Z0-9_-]+$` voice-ID validation against backup-injected path traversal (M-4). |
| **S6 — Offline-First Resilience, DNS/DoH & Source Failures** | **FAIL** | Offline Room reading and `ResilientDohDns` (`[SRC] ResilientDohDns.kt:18-73`) remain intact; however offline TTS fallback UX breaks when `SystemTtsBackend.onReady` wipes VieNeu's fallback Vietnamese Snackbar (`[SRC] TtsService.kt:318`, `[SRC] ReaderScreen.kt:486-488`, B-3) or when restored `TTS_SYSTEM_ENGINE` is absent on the device (M-4). |

#### Commands Executed / Evidence Checked
- `[CMD]` `node scripts/verify-plan.mjs docs/plans/2026-12-09-vieneu-turbo-and-system-tts-engine-implementation-plan.md` (pre-run by orchestrator) → `CRITIC_REQUIRED yes` · `PLAN_VERIFIED OK`
- `[SRC]` Directly inspected: `app/build.gradle.kts`, `app/lint.xml`, `app/proguard-rules.pro`, `app/src/main/AndroidManifest.xml`, `app/src/main/res/xml/backup_rules.xml`, `app/src/main/res/xml/data_extraction_rules.xml`, `app/src/main/java/com/personal/apptruyen/di/AppModule.kt`, `RepositoryModule.kt`, `SettingsDataStore.kt`, `BackupRepository.kt`, `ResilientDohDns.kt`, `TtsService.kt`, `TtsManager.kt`, `TtsPlaybackStateMachine.kt`, `TtsPlayer.kt`, `TtsTextPreprocessor.kt`, `SettingsViewModel.kt`, `SettingsScreen.kt`, `ReaderViewModel.kt`, `ReaderSettingsPanel.kt`, `ReaderScreen.kt`, `TtsControlBar.kt`, `SettingsViewModelTest.kt`, `ReaderViewModelTest.kt`, `TtsManagerTest.kt`, `BackupRepositoryTest.kt`, `TtsTextPreprocessorTest.kt`, `.github/workflows/ci.yml`, `scripts/verify-plan.mjs`, `vieneu-v3-turbo-upstream-spec.md`, `onnx_runtime_lite.py`, `codec_browser_onnx_meta.json`, `tokenizer.json`, `core_utils.py`.
- `[URL]` Verified via web search: `com.microsoft.onnxruntime:onnxruntime-android:1.32.0`, `net.java.dev.jna:jna:5.19.1@aar` (16 KB alignment + Android Lint `InvalidPackage` + R8 `-dontwarn java.awt.**`), Android `AudioTrack` `MODE_STREAM` (`stop()` vs `pause()+flush()`, `PlaybackParams` API 26 caveats), Android Auto Backup `domain="file"` path syntax, ONNX Runtime Java `OnnxTensor.createTensor` zero-dim shape & `session.intra_op.allow_spinning`.

#### Verdict
`3 [BLOCKER]` and `5 [MAJOR]` findings block approval. Update plan header to `- **Status**: Draft` and revise plan before Audit Run 2.

[CHANGES_REQUESTED]

### Audit Run 2

- **Reviewer**: `@reviewer` (`[REVIEWER_MODEL: inherit]`) — Primary Audit Pass (Revision 2 Re-Verification)
- **Date**: 2026-12-09
- **Plan Revision Audited**: Revision 2
- **verify-plan.mjs**: `CRITIC_REQUIRED yes` · `PLAN_VERIFIED OK` (`[CMD]` pre-run by orchestrator; verified structure against `[SRC] scripts/verify-plan.mjs:9-41`)

#### Prior-Finding Verification Table (Audit Run 1 → Revision 2)
| Prior Finding | Status | Concrete Evidence |
| :--- | :---: | :--- |
| **B-1** (`ReaderViewModel`/`ReaderSettingsPanel` unbound & fallback voice routing) | **PASS** | Plan lines 126–130, 242–244, 299 (TC-02): adds `activeEngineMode` + `ImmutableList<TtsVoiceOption>` to `TtsState`, observes `TTS_ENGINE_MODE`/`TTS_VOICE`/`TTS_VIENEU_VOICE` reactively from `dataStore.data` without changing `ReaderViewModel`'s constructor (`[SRC] ReaderViewModel.kt:174-186`), routes via `if (ttsState.isInitialized) activeEngineMode else state.ttsEngineMode`, and hides `"Mặc định hệ thống"` in VieNeu mode (`[SRC] ReaderSettingsPanel.kt:461-467`). |
| **B-2** (`AudioTrackStreamPlayer` drain, `pause()+flush()`, pacing) | **REGRESSION** | Plan lines 132–138 add bounded `Channel`, `awaitDrain(speed)`, and `pause()+flush()`, **but** introduce two fresh `[MAJOR]` regressions in `AudioTrackStreamPlayer` (see `R2-1` and `R2-2` below). |
| **B-3** (`TtsService` hydration race, fallback Snackbar wipe, scoping, `onDestroy()`) | **PASS** | Plan lines 116–125, 241, 257, 290: separates initial `DataStore` hydration (no `stop()`, preserves `pendingPlayOnInit`) from runtime switches (`[SRC] TtsService.kt:205-206,330-333`), retains `activeFallbackNotice` across `SystemTtsBackend.onReady` (`[SRC] TtsService.kt:318`, `[SRC] ReaderScreen.kt:480-489`), scopes backends per `TtsService`, and unloads on `@ApplicationScope` with generation checks (`[SRC] AppModule.kt:39-42`). (`onDestroy()`'s call to `audioTrackStreamPlayer.stopImmediate() + release()` is tracked under `R2-1`.) |
| **M-1** (`TtsTextPreprocessor` stripping quotes before `VieNeuTextChunker`) | **PASS** | Plan lines 123, 229, 238, 262, 301: moves `TtsTextPreprocessor.preprocess()` (`[SRC] TtsTextPreprocessor.kt:42,83`) into `SystemTtsBackend` only and preserves quotes for `VieNeuTextChunker` (`[SRC] core_utils.py:361-365`). |
| **M-2** (Missing `app/lint.xml` + JNA R8 `-dontwarn`) | **PASS** | Plan lines 41, 172 (`- [MODIFY] app/lint.xml`), 223–224, 263, 288: declares `app/lint.xml` (`[SRC] app/lint.xml:1-8`, `[SRC] app/build.gradle.kts:79-85`) with JNA-scoped `InvalidPackage` ignore and adds `-dontwarn java.awt.**`, `-dontwarn java.beans.**`, `-dontwarn com.sun.jna.**`, and `Library` keep rules to `proguard-rules.pro`. |
| **M-3** (8 vs 7 binaries, `deleteModels()` SIGBUS race, `@ApplicationScope` download) | **PASS** | Plan lines 18, 146–158, 238, 260, 265, 305, 307: enumerates all **8 binary artifacts** (`272,851,808` B exact match to `[SRC] vieneu-v3-turbo-upstream-spec.md:24-53`), runs downloads on `@ApplicationScope`, serializes download/delete under `modelOperationMutex` + `Deleting` state, and keeps cold-start `refreshStatus()`. |
| **M-4** (JVM heap OOM in NPZ/MOSS + backup sanitization + uninstalled engine fallback) | **PASS** | Plan lines 14, 106–110, 122, 141–142, 211, 228–229, 261, 298, 300, 303: mandates 32 KB streaming `.npy` parsing, 54 direct native-order `ByteBuffer`s, `getFloatBuffer()`/`getIntBuffer()` only, backup sanitization for all 4 keys + `BackupRepositoryTest.kt`, device-default fallback for uninstalled `TTS_SYSTEM_ENGINE`, and stale `TTS_VOICE` reset. |
| **M-5** (`SettingsViewModel.kt` 450-line budget + `ImmutableList`) | **PASS** | Plan lines 46, 197 (`- [NEW] SettingsModels.kt`), 243, 266, 292: extracts top-level models in same package `com.personal.apptruyen.ui.settings` (verified source-compatible with `[SRC] ThemeViewModel.kt:8` & `[SRC] MainActivity.kt:24`), keeping `SettingsViewModel.kt` (`[SRC] SettingsViewModel.kt:1-448`) `<= 450` lines with `ImmutableList` collections. |
| **m-1** (CI target-scoped `RUSTFLAGS` & `env:` tag) | **PASS** | Plan lines 21, 226, 267, 292: uses `CARGO_TARGET_AARCH64_LINUX_ANDROID_RUSTFLAGS`, `CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER`, and `env:`-passed `SEA_G2P_TAG` validated against `^v[0-9]+\.[0-9]+\.[0-9]+$`. |
| **m-2** (JNA UTF-8 option & borrowed `last_error`) | **PASS** | Plan lines 89, 143, 235, 259, 308: passes `Library.OPTION_STRING_ENCODING = "UTF-8"`, maps `sea_g2p_last_error(): String?` as borrowed (never freed), and frees owned `Pointer?` in `finally`. |
| **m-3** (API 33+ `ResolveInfoFlags`, `AtomicReference` probe, `onDone` idle unload, `455` strip) | **PASS** | Plan lines 113–114, 138, 155, 229, 238, 304, 309: all four controls explicitly specified and covered in Test Contract. |

#### Fresh Findings (Revision 2)

1. **`[MAJOR]` R2-1 — `AudioTrackStreamPlayer` Self-Contradiction: Synchronous Main-Thread `stopImmediate()`/`release()` Cannot `join()` Writer Coroutine or Acquire a Lock Held Across `WRITE_BLOCKING`**
   - **Evidence:**
     - `[SRC] app/src/main/java/com/personal/apptruyen/tts/TtsService.kt:251-275,623-644,753-769`: `onDestroy()`, `pause()`, `stop()`, and `seekAndPlay()` are all synchronous, non-suspend functions invoked on the Android Main thread.
     - `[SRC] .agents/rules/01-coding.md:18` & `AGENTS.md` rule 5: `runBlocking` is strictly forbidden in `src/main`.
     - Plan Revision 2 lines 124, 134, and 136 contradict one another:
       - Line 124: *"Synchronously cancels `serviceScope`, calls `audioTrackStreamPlayer.stopImmediate()` + `release()` ... (zero `runBlocking`)"*.
       - Line 134: *"drains chunks into `AudioTrack.write(..., WRITE_BLOCKING)` under a non-reentrant lifecycle lock (never racing `release()` with `write()`)"*.
       - Line 136: *"Immediate stop (`stopImmediate()`): ... calls `audioTrack.pause()` then `audioTrack.flush()` ..., **cancels & joins writer coroutine**..."*
   - **Problem:**
     1. `Job.join()` is a `suspend fun` — calling it from synchronous `stopImmediate()` (invoked by Main-thread `pause()`, `stop()`, `onDestroy()`) is impossible without banned `runBlocking` or blocking the Main thread (ANR risk).
     2. Holding a non-reentrant lock across JNI-blocking `AudioTrack.write(..., WRITE_BLOCKING)` causes `stopImmediate()` or `release()` on the Main thread to block up to 500 ms (or deadlock if `stopImmediate()` acquires the same lock before calling `pause()`/`flush()` to wake `write()`). Conversely, calling `audioTrack.release()` on the Main thread without coordinating with an in-flight `Dispatchers.IO` `write()` risks native use-after-free / `IllegalStateException`.
   - **Required Fix:** Make `stopImmediate()` and `release()` strictly synchronous and non-blocking (NO `join()`, NO `runBlocking`, NO blocking lock held across `WRITE_BLOCKING`). Replace the lock with a **non-blocking atomic ownership/refcount guard** (`activeTrackOps: AtomicInteger`, `releaseRequested: AtomicBoolean`, `trackReleased: AtomicBoolean`, `playbackGeneration: AtomicLong`):
     - `write()`, `pause()+flush()`, and `setPlaybackParams()` enter via `enterTrackUse()` (fails fast if `releaseRequested`), and exit via `exitTrackUse()` in `finally`, which calls `track.release()` iff `releaseRequested && activeTrackOps == 0 && trackReleased.compareAndSet(false, true)`.
     - `stopImmediate()` increments `playbackGeneration`, cancels `writerJob` (non-blocking), closes/replaces the `Channel`, resets frame counters, and calls `track.pause(); track.flush()` inside `enterTrackUse()/exitTrackUse()` (instantly waking any blocked `write()` with zero lock contention).
     - `release()` sets `releaseRequested = true`, calls `stopImmediate()`, and triggers `tryReleaseTrack()` (releasing immediately if idle, or delegating deterministically to the exiting `write()`'s `finally` block on `Dispatchers.IO`).

2. **`[MAJOR]` R2-2 — `AudioTrackStreamPlayer` 96 KB (`0.50s`) Native Ring Buffer Silently Stalls Short Vietnamese Paragraphs (`< 0.50s`) and Delays First `0.32s` Lead-In Chunk (`startThresholdInFrames`)**
   - **Evidence:**
     - Plan Revision 2 line 133: `native ring buffer = maxOf(minBuf * 4, 48_000 * 4 / 2)` = `96,000` bytes = `24,000` frames (`0.50s` @ 48 kHz `ENCODING_PCM_FLOAT`).
     - `[SRC] onnx_runtime_lite.py:59,544-555`: First MOSS streaming lead-in flush is `_STREAM_LEADIN_FRAMES = 4` frames = `4 × 3,840 = 15,360` frames (`0.32s`). Short Vietnamese dialogue lines (`"Được."`, `"Ừ."`, `"Không!"`, `"Hừ!"`) produce `4–6` frames (`0.32s–0.48s` = `15,360–23,040` frames), which is **smaller than `24,000` frames**.
     - `[URL]` Android `AudioTrack` `MODE_STREAM` specification (`AudioTrack.setStartThresholdInFrames`, API 31+): In `MODE_STREAM`, default `startThresholdInFrames` equals `bufferSizeInFrames` (`24,000` frames). Writing fewer frames than `startThresholdInFrames` leaves the track stalled in underrun (zero audio played, `playbackHeadPosition == 0`) indefinitely until more data arrives or `stop()`/padding flushes it.
   - **Problem:**
     1. The `0.32s` (`15,360`-frame) lead-in chunk cannot start playback until a second chunk arrives, defeating low-latency streaming.
     2. Every short 1–2 word dialogue paragraph (`< 0.50s`, very frequent in Vietnamese web novels) stalls silently at `playbackHeadPosition == 0` until `awaitDrain()`'s `1,500 ms` no-progress watchdog times out — **dropping the entire paragraph in silence**.
   - **Required Fix:**
     - On API 31+ (`Build.VERSION.SDK_INT >= Build.VERSION_CODES.S`), configure `audioTrack.setStartThresholdInFrames(minOf(minBufFrames, 4_800))` (~`100 ms`, well below the `320 ms` 4-frame MOSS lead-in).
     - Across ALL API levels (`26–36`, covering API 26–30 where `setStartThresholdInFrames` is unavailable), when closing the utterance stream before `awaitDrain(speed)`: if total frames written since last flush `< bufferSizeInFrames`, pad trailing zero-silence up to `bufferSizeInFrames` (or call `audioTrack.stop()` after all writes to trigger `MODE_STREAM` end-of-stream drain and re-call `play()` on next utterance) so short paragraphs ALWAYS play completely without hitting the stall watchdog. Add a short-utterance (`< 0.50s`) drain case to `TC-12`.

3. **`[MAJOR]` R2-3 — Missing Declared Test Files (`TtsManagerTest.kt` & `SystemTtsBackendTest.kt`) in `## Technical Plan` for Modified `TtsManager.kt` and TC-01 `SystemTtsBackend` Fallback**
   - **Evidence:**
     - `[SRC] .agents/rules/01-coding.md:29`: Changing or adding logic in `tts/` REQUIRES JUnit 5 + MockK + `kotlinx-coroutines-test` tests in `app/src/test/java/com/personal/apptruyen/tts/`.
     - `[SRC] .agents/rules/05-plan-review.md:3-4`: After `[PLAN_APPROVED]`, only declared files in `## Technical Plan` unlock.
     - Plan Revision 2 line 128 & 242 adds mode-tagged `pendingVoice: Pair<TtsEngineMode, String>?` and 2-arg `setVoice(voiceName, engineMode)` to `TtsManager.kt`, and TC-01 (line 298) explicitly requires verifying `SystemTtsBackend` falls back to device default when a restored engine package fails init — yet `Declared File Changes` (lines 204–213) declares NEITHER `app/src/test/java/com/personal/apptruyen/tts/TtsManagerTest.kt` NOR `app/src/test/java/com/personal/apptruyen/tts/SystemTtsBackendTest.kt`.
   - **Required Fix:** Declare `- [MODIFY] app/src/test/java/com/personal/apptruyen/tts/TtsManagerTest.kt` and `- [NEW] app/src/test/java/com/personal/apptruyen/tts/SystemTtsBackendTest.kt` in `## Technical Plan`, `Verification Plan`, and Step 2/Step 5 to test mode-tagged `pendingVoice` replay, `SystemTtsBackend` `initGeneration` stale-callback rejection, and uninstalled-engine fallback to device default.

4. **`[MINOR]` r2-1 — Implementation Hygiene Notes (Existing MockK Assertions, Dynamic Backbone KV Shapes, Stereo Channel Offset, Disk-Space Test Seam)**
   - **Evidence:** `[SRC] SettingsViewModelTest.kt:132,138,446`, `[SRC] ReaderViewModelTest.kt:1224`, `[SRC] onnx_runtime_lite.py:415-438,493`.
   - **Recommendations:**
     1. In `SettingsViewModel` / `ReaderViewModel`, continue calling 1-arg `ttsManager.setVoice(voice)` for `SYSTEM` mode (calling 2-arg `setVoice(voice, TtsEngineMode.VIENEU_TURBO)` for VieNeu), and keep a 1-line delegating `internal fun mapBackupErrorMessage(...)` in `SettingsViewModel` so existing assertions in `SettingsViewModelTest.kt:132,138,446` and `ReaderViewModelTest.kt:1224` pass unmodified.
     2. In `VieNeuOnnxSynthesizer`, read backbone `past_k_0..11`/`past_v_0..11` tensor shapes dynamically from `onnxTensor.info.shape` (handles GQA head counts automatically); in `MossStreamingCodec`, index stereo `[1, 2, N]` channel 1 at offset `N = audioShape[2].toInt()` (NOT `audioLen`, since `N >= audioLen` per `[SRC] onnx_runtime_lite.py:493`).
     3. Inject `availableBytesProvider: (File) -> Long` into `VieNeuModelManager` for deterministic JVM testing of TC-09 low-disk-space rejection.

#### Mental Simulation Matrix (S1–S6)
| Scenario | Status | Concrete Evidence (`[SRC]` / `[CMD]` / `[URL]`) |
| :--- | :---: | :--- |
| **S1 — Cold Start, Build & Toolchain** | **PASS** | `[SRC] app/build.gradle.kts:22-27,79-85`, `[SRC] app/lint.xml:1-8`, `[SRC] app/proguard-rules.pro:62-79`, `[SRC] SettingsViewModel.kt:1-448`, `[SRC] ThemeViewModel.kt:8`, `[SRC] MainActivity.kt:24`: JNA-scoped `InvalidPackage` rule declared, ProGuard/R8 JNA+ORT+`@Serializable` rules complete, `SettingsModels.kt` keeps `SettingsViewModel.kt <= 450` lines with `ImmutableList`, streaming 32 KB NPZ + 54 direct `ByteBuffer`s prevent Dalvik OOM. |
| **S2 — Lifecycle, Process Death & Foreground Services** | **FAIL** | `[SRC] TtsService.kt:251-275,623-644,753-769`, `[SRC] .agents/rules/01-coding.md:18`, `[URL]` Android `AudioTrack` `MODE_STREAM`: Plan lines 124/134/136 contradict each other on synchronous Main-thread `stopImmediate()`/`release()` vs `join()` & blocking lock around `WRITE_BLOCKING` (`R2-1`), and `96 KB` (`0.50s`) native track buffer stalls `< 0.50s` short dialogue paragraphs silently (`R2-2`). |
| **S3 — Room 3 Database, Migrations & ZIP Backup/Restore** | **PASS** | `[SRC] AppModule.kt:66-85`, `[SRC] SettingsDataStore.kt:112-198`, `[SRC] BackupRepository.kt:222-226,558-565`: Room 3 DB v9 untouched; all 4 new TTS keys sanitized in `restoreSettingFromBackup()` + `TTS_CPU_THREADS` in `INT_SETTING_KEYS` + `BackupRepositoryTest.kt` declared; `backup_rules.xml` & `data_extraction_rules.xml` exclude `domain="file" path="tts_models"`. |
| **S4 — Concurrency, Single-Source State & Cross-Task Flow** | **FAIL** | Single-source state (`[SRC] SettingsDataStore.kt:22-51`), `ReaderViewModel` unbound/fallback voice routing (`[SRC] ReaderViewModel.kt:414-440,1079-1085`), quote preservation (`[SRC] TtsTextPreprocessor.kt:42,83`), and `modelOperationMutex` + `Deleting` SIGBUS guard are PASS; however `R2-1` (`AudioTrackStreamPlayer` lock/join contradiction) and `R2-3` (missing `TtsManagerTest.kt` & `SystemTtsBackendTest.kt` in `## Technical Plan` per `[SRC] .agents/rules/01-coding.md:29`) fail S4/Test Contract rigor. |
| **S5 — Security, Cookies, WebView & Cleartext Boundary** | **PASS** | `[SRC] AndroidManifest.xml:25,35,42`, `[SRC] AppModule.kt:52-64`, `[SRC] vieneu-v3-turbo-upstream-spec.md:24-53`: `usesCleartextTraffic="false"` & `exported="false"` intact, derived `OkHttpClient` uses `CookieJar.NO_COOKIES`, all **8 binary artifacts** verified by exact SHA-256 + byte size, backup/manifest voice IDs sanitized against `^[a-zA-Z0-9_-]{1,64}$`, CI tag passed via `env:` and regex-validated. |
| **S6 — Offline-First Resilience, DNS/DoH & Source Failures** | **PASS** | `[SRC] ResilientDohDns.kt:18-73`, `[SRC] TtsService.kt:318`, `[SRC] ReaderScreen.kt:480-489`: Offline Room reading & DoH untouched; VieNeu→System runtime fallback retains `activeFallbackNotice` across `SystemTtsBackend.onReady`; uninstalled `TTS_SYSTEM_ENGINE` falls back cleanly to device default engine. |

#### Commands Executed / Evidence Checked
- `[CMD]` `node scripts/verify-plan.mjs docs/plans/2026-12-09-vieneu-turbo-and-system-tts-engine-implementation-plan.md` (pre-run by orchestrator) → `CRITIC_REQUIRED yes` · `PLAN_VERIFIED OK`
- `[SRC]` Re-verified Revision 2 (`lines 1–436`) against `TtsService.kt`, `TtsManager.kt`, `TtsManagerTest.kt`, `SettingsViewModel.kt`, `SettingsViewModelTest.kt`, `SettingsScreen.kt`, `ThemeViewModel.kt`, `MainActivity.kt`, `AppNavigation.kt`, `ReaderViewModel.kt`, `ReaderViewModelTest.kt`, `ReaderScreen.kt`, `ReaderSettingsPanel.kt`, `SettingsDataStore.kt`, `BackupRepository.kt`, `app/build.gradle.kts`, `app/lint.xml`, `app/proguard-rules.pro`, `.agents/rules/01-coding.md`, `.agents/rules/05-plan-review.md`, `vieneu-v3-turbo-upstream-spec.md`, `onnx_runtime_lite.py`, `core_utils.py`.
- `[URL]` Verified Android `AudioTrack` `MODE_STREAM` `startThresholdInFrames` (API 31+) and short-buffer silence/underrun behavior (< `bufferSizeInBytes`).

#### Verdict
All Audit Run 1 issues except `AudioTrackStreamPlayer`'s concurrency/buffering details were cleanly resolved, but **3 fresh `[MAJOR]` findings (`R2-1`, `R2-2`, `R2-3`)** remain. Update plan header to `- **Status**: Draft` and address `R2-1..R2-3` before Audit Run 3 (after which `CRITIC_REQUIRED yes` will advance to Independent Critic Pass).

[CHANGES_REQUESTED]

### Audit Run 3

- **Reviewer**: `@reviewer` (`[REVIEWER_MODEL: inherit]`) — Primary Audit Pass (Revision 3 Re-Verification)
- **Date**: 2026-12-09
- **Plan Revision Audited**: Revision 3
- **verify-plan.mjs**: `CRITIC_REQUIRED yes` · `PLAN_VERIFIED OK` (`[CMD]` pre-run by orchestrator; verified structure against `[SRC] scripts/verify-plan.mjs:9-41`)

#### Prior-Finding Verification Table (Audit Run 2 → Revision 3)
| Prior Finding | Status | Concrete Evidence |
| :--- | :---: | :--- |
| **R2-1** (`AudioTrackStreamPlayer` synchronous Main-thread `stopImmediate()`/`release()` vs `join()` & blocking lock) | **PARTIAL / REGRESSION** | Plan lines 124, 134–138, 144–146 remove `join()`, `runBlocking`, and blocking locks in favor of atomic `activeTrackOps`/`releaseRequested`/`trackReleased`, **but** line 146 sets `releaseRequested = true` BEFORE calling `stopImmediate()`, causing `enterTrackUse()` (line 135) to return `null` and silently skip `pause()` + `flush()` on `onDestroy()` (see `R3-1` below). |
| **R2-2** (`AudioTrackStreamPlayer` `96 KB`/`0.50s` native buffer stalling `< 0.50s` short dialogue paragraphs) | **PASS** | Plan lines 133, 140–143, 250, 269, 325 (TC-12): sets API 31+ `setStartThresholdInFrames(minOf(minBufFrames, 4_800))` (`~100 ms < 320 ms` 4-frame MOSS lead-in per `[SRC] onnx_runtime_lite.py:59`) and pads short `< bufferSizeInFrames` utterances with trailing zero-silence across all APIs 26–36 before `awaitDrain` (`r3-1` refines counter read). |
| **R2-3** (Missing declared `TtsManagerTest.kt` & `SystemTtsBackendTest.kt` in `## Technical Plan`) | **PASS** | Plan lines 214–216, 243, 252, 255, 285–286, 295, 314–315, 325: declares `[NEW] SystemTtsBackendTest.kt`, `[MODIFY] TtsManagerTest.kt`, and `[NEW] AudioTrackStreamPlayerTest.kt`, satisfying `[SRC] .agents/rules/01-coding.md:29` and `[SRC] .agents/rules/05-plan-review.md:3-4`. |
| **r2-1** (1-arg `setVoice` / `mapBackupErrorMessage` preservation, dynamic KV shape, stereo offset `N`, disk-space seam) | **PASS** | Plan lines 128, 152, 166, 249, 251, 255–257: retains 1-arg `ttsManager.setVoice(voice)` for `SYSTEM` mode (`[SRC] SettingsViewModelTest.kt:446`, `[SRC] ReaderViewModelTest.kt:1224`) + 1-line delegating `mapBackupErrorMessage` (`[SRC] SettingsViewModelTest.kt:132,138`), dynamic `onnxTensor.info.shape`, stereo channel-1 offset `N = audioShape[2].toInt()` (`[SRC] onnx_runtime_lite.py:493`), and injectable `availableBytesProvider: (File) -> Long`. |

#### Fresh Findings (Revision 3)

1. **`[MAJOR]` R3-1 — `AudioTrackStreamPlayer.release()` Sets `releaseRequested = true` Before `stopImmediate()`, Causing `enterTrackUse()` to Return `null` and Skip `pause()` + `flush()` on `onDestroy()`**
   - **Evidence:**
     - `[SRC] app/src/main/java/com/personal/apptruyen/tts/TtsService.kt:251-275`: `TtsService.onDestroy()` can run directly while playback is active (without `stop()` having been called first), relying on backend teardown (`tts?.stop(); tts?.shutdown()` at lines 272–273) to halt audio immediately.
     - Plan Revision 3 lines 124, 135, 145, and 146 directly conflict:
       - Line 124: `onDestroy()` calls `audioTrackStreamPlayer.release()` directly (without calling `stopImmediate()` first).
       - Line 135: `enterTrackUse(): AudioTrack?` returns `null` if `releaseRequested.get()`.
       - Line 145: `stopImmediate()` calls `track.pause(); track.flush()` **inside `enterTrackUse()/exitTrackUse()`**.
       - Line 146: `release()` **sets `releaseRequested = true`, then calls `stopImmediate()`**, and calls `tryReleaseTrack()`.
   - **Problem:** When `release()` sets `releaseRequested = true` first and then calls `stopImmediate()`, `enterTrackUse()` inside `stopImmediate()` sees `releaseRequested == true` and unconditionally returns `null`. Consequently, `track.pause()` and `track.flush()` are **never executed** during `release()`! An active `AudioTrack` continues playing its remaining `0.50s` buffer after `TtsService.onDestroy()`, and any `Dispatchers.IO` writer blocked inside `WRITE_BLOCKING` is never woken immediately. (Note also that simply skipping `enterTrackUse()` after `releaseRequested = true` would race `pause()/flush()` against an exiting writer calling `track.release()`!)
   - **Required Fix:** Pin `activeTrackOps` inside `release()` before setting `releaseRequested`:
     1. In `release()`: first check `if (releaseRequested.get()) return`; call `stopImmediate()` (cancels `writerJob`, increments `playbackGeneration`, closes `Channel`, calls `pause(); flush()` while `releaseRequested` is still `false`); THEN pin the track via `activeTrackOps.incrementAndGet()`, set `releaseRequested.set(true)` (blocking all future `enterTrackUse()` calls), run a final `track.pause(); track.flush()` safely (guaranteed alive while `release()` holds `+1` in `activeTrackOps`, waking any straggling `write()` that raced step 1), and finally call `exitTrackUse()` in `finally` (which decrements `activeTrackOps` and invokes `tryReleaseTrack()` if `== 0`, or delegates `track.release()` deterministically to the waking writer's `exitTrackUse()`).
     2. Assert this exact `release()`-while-writing behavior (verifying `pause()` and `flush()` ARE invoked before `track.release()` runs in writer's `finally`) in `AudioTrackStreamPlayerTest` (`TC-12`).

2. **`[MINOR]` r3-1 — `finishUtteranceAndAwaitDrain()` Short-Utterance Pad Check Should Read Synchronous `framesEnqueuedSinceLastFlush` Instead of Async Writer's `framesWrittenSinceLastFlush`**
   - **Evidence:** Plan Revision 3 lines 139, 141–142.
   - **Recommendation:** On line 142, `finishUtteranceAndAwaitDrain(speed)` runs on the synthesis coroutine BEFORE awaiting the writer barrier, while `utteranceWrittenFrames` (`framesWrittenSinceLastFlush`) is incremented asynchronously on the `Dispatchers.IO` writer coroutine. Checking `val enqueuedSinceFlush = totalEnqueuedFrames.get()` (`framesEnqueuedSinceLastFlush`, incremented synchronously on enqueue and reset to `0` on `stopImmediate()`/`flush()`) guarantees zero race with the writer coroutine when computing `bufferSizeInFrames - enqueuedSinceFlush`.

#### Mental Simulation Matrix (S1–S6)
| Scenario | Status | Concrete Evidence (`[SRC]` / `[CMD]` / `[URL]`) |
| :--- | :---: | :--- |
| **S1 — Cold Start, Build & Toolchain** | **PASS** | `[SRC] app/build.gradle.kts:22-27,79-85`, `[SRC] app/lint.xml:1-8`, `[SRC] app/proguard-rules.pro:62-79`, `[SRC] SettingsViewModel.kt:1-448`, `[SRC] ThemeViewModel.kt:8`, `[SRC] MainActivity.kt:24`: JNA-scoped `InvalidPackage` rule declared, R8 keep/`-dontwarn` rules complete, `SettingsModels.kt` keeps `SettingsViewModel.kt <= 450` lines with `ImmutableList`, streaming 32 KB NPZ + 54 direct `ByteBuffer`s prevent Dalvik OOM, all test files declared (`SystemTtsBackendTest`, `TtsManagerTest`, `AudioTrackStreamPlayerTest`). |
| **S2 — Lifecycle, Process Death & Foreground Services** | **FAIL** | `[SRC] TtsService.kt:251-275`: `onDestroy()` hydration, fallback Snackbar retention, `@ApplicationScope` download & unload, API 31+ `startThresholdInFrames`, and `< 0.50s` zero-pad drain are PASS; however Plan lines 135/145/146 skip `track.pause(); track.flush()` inside `release()` because `releaseRequested = true` precedes `stopImmediate()` (`R3-1`). |
| **S3 — Room 3 Database, Migrations & ZIP Backup/Restore** | **PASS** | `[SRC] AppModule.kt:66-85`, `[SRC] SettingsDataStore.kt:112-198`, `[SRC] BackupRepository.kt:222-226,558-565`: Room 3 DB v9 untouched; all 4 new TTS keys sanitized in `restoreSettingFromBackup()` + `TTS_CPU_THREADS` in `INT_SETTING_KEYS` + `BackupRepositoryTest.kt` declared; Auto Backup/Device Transfer exclude `domain="file" path="tts_models"`. |
| **S4 — Concurrency, Single-Source State & Cross-Task Flow** | **FAIL** | Single-source state (`[SRC] SettingsDataStore.kt:22-51`), `ReaderViewModel` unbound/fallback voice routing (`[SRC] ReaderViewModel.kt:414-440,1079-1085`), quote preservation (`[SRC] TtsTextPreprocessor.kt:42,83`), `modelOperationMutex` + `Deleting` SIGBUS guard, and Test Contract declarations (`SystemTtsBackendTest`, `TtsManagerTest`, `AudioTrackStreamPlayerTest`) are PASS; only `R3-1` (`release()` atomic pin/ordering) remains open. |
| **S5 — Security, Cookies, WebView & Cleartext Boundary** | **PASS** | `[SRC] AndroidManifest.xml:25,35,42`, `[SRC] AppModule.kt:52-64`, `[SRC] vieneu-v3-turbo-upstream-spec.md:24-53`: `usesCleartextTraffic="false"` & `exported="false"` intact, derived `OkHttpClient` uses `CookieJar.NO_COOKIES`, all **8 binary artifacts** verified by exact SHA-256 + byte size, backup/manifest voice IDs sanitized against `^[a-zA-Z0-9_-]{1,64}$`, CI tag passed via `env:` and regex-validated. |
| **S6 — Offline-First Resilience, DNS/DoH & Source Failures** | **PASS** | `[SRC] ResilientDohDns.kt:18-73`, `[SRC] TtsService.kt:318`, `[SRC] ReaderScreen.kt:480-489`: Offline Room reading & DoH untouched; VieNeu→System runtime fallback retains `activeFallbackNotice` across `SystemTtsBackend.onReady`; uninstalled `TTS_SYSTEM_ENGINE` falls back cleanly to device default engine. |

#### Commands Executed / Evidence Checked
- `[CMD]` `node scripts/verify-plan.mjs docs/plans/2026-12-09-vieneu-turbo-and-system-tts-engine-implementation-plan.md` (pre-run by orchestrator) → `CRITIC_REQUIRED yes` · `PLAN_VERIFIED OK`
- `[SRC]` Re-verified Revision 3 (`lines 1–345`) against `TtsService.kt:251-275`, `TtsManager.kt`, `SettingsViewModelTest.kt:132,138,446`, `ReaderViewModelTest.kt:1224`, `.agents/rules/01-coding.md:18,28,29`, `.agents/rules/05-plan-review.md:3-4`, `onnx_runtime_lite.py:59,415-438,493`, `scripts/verify-plan.mjs:9-41`.

#### Verdict
One surgical `[MAJOR]` concurrency ordering bug (`R3-1`) remains in `AudioTrackStreamPlayer.release()`. Update plan header to `- **Status**: Draft`, apply the pinned `release()` ordering fix (`R3-1`) and synchronous `framesEnqueuedSinceLastFlush` refinement (`r3-1`), and submit Revision 4 for Audit Run 4 → `[AWAITING_CRITIC]`.

[CHANGES_REQUESTED]

### Audit Run 4

- **Reviewer**: `@reviewer` (`[REVIEWER_MODEL: inherit]`) — Primary Audit Pass (Revision 4 Re-Verification)
- **Date**: 2026-12-09
- **Plan Revision Audited**: Revision 4
- **verify-plan.mjs**: `CRITIC_REQUIRED yes` · `PLAN_VERIFIED OK` (`[CMD]` pre-run by orchestrator; verified structure against `[SRC] scripts/verify-plan.mjs:9-41`)

#### Prior-Finding Verification Table (Audit Run 3 → Revision 4)
| Prior Finding | Status | Concrete Evidence |
| :--- | :---: | :--- |
| **R3-1** (`AudioTrackStreamPlayer.release()` setting `releaseRequested = true` before `stopImmediate()`, skipping `pause()` + `flush()`) | **PASS** | Plan lines 124, 146–150, 254, 273, 329 (TC-12): `release()` pins `activeTrackOps.incrementAndGet()` first, claims ownership via `val wasFirstRelease = releaseRequested.compareAndSet(false, true)`, returns immediately without touching `track` if `!wasFirstRelease`, otherwise cancels/resets and invokes `track.pause(); track.flush()` safely while pinned (`activeTrackOps >= 1`), and releases in `finally { exitTrackUse() }` (or deterministically in the waking writer's `finally`). Verified linearizable and race-free across concurrent/duplicate `release()` and in-flight `WRITE_BLOCKING` interleavings (`[SRC] TtsService.kt:251-275`, `[SRC] .agents/rules/01-coding.md:18`). |
| **r3-1** (Use synchronous `framesEnqueuedSinceLastFlush` instead of async writer's `framesWrittenSinceLastFlush` for `< 0.50s` short-utterance padding) | **PASS** | Plan lines 139, 141–142, 145, 254, 273, 329 (TC-12): `finishUtteranceAndAwaitDrain(speed)` synchronously reads `framesEnqueuedSinceLastFlush = totalEnqueuedFrames.get()` (`targetSpeechFrames`), pads `FloatArray((bufferSizeInFrames - framesEnqueuedSinceLastFlush).toInt())` when in `1 until bufferSizeInFrames` without inflating `targetSpeechFrames`, and resets to `0` on `stopImmediate()`/`flush()`. |

#### Fresh Findings (Revision 4)
- Zero `[BLOCKER]`, zero `[MAJOR]`, and zero `[MINOR]` findings.

#### Attempted Attack Vectors (Critic Floor >= 3 — Zero New Findings)
1. **AV-1 — Concurrent / Duplicate `AudioTrackStreamPlayer.release()` vs In-Flight `WRITE_BLOCKING` Interleaving (`[SRC] TtsService.kt:251-275,623-644`, `[SRC] .agents/rules/01-coding.md:18`):** Traced all four thread interleavings (in-flight `write()`, concurrent dual `release()`, sequential duplicate `release()`, and `enterTrackUse()` CAS race). Pinning `activeTrackOps` before `releaseRequested.compareAndSet(false, true)` guarantees `pause()` + `flush()` always execute while `track` is pinned alive, duplicate callers never touch `track`, `track.release()` executes at most once via `trackReleased.compareAndSet(false, true)`, and Main thread never blocks or calls `runBlocking`.
2. **AV-2 — Lazy `TtsManager` Unbound + Post-Fallback `ReaderViewModel` Voice Isolation & Existing MockK Assertions (`[SRC] TtsManager.kt:33-34,105-108`, `[SRC] TtsManagerTest.kt:97-110`, `[SRC] ReaderViewModel.kt:414-440,1079-1085`, `[SRC] SettingsViewModelTest.kt:132,138,446`, `[SRC] ReaderViewModelTest.kt:1224`):** Verified reactive `DataStore` observation in `ReaderViewModel` (unchanged constructor), `effectiveMode` routing when unbound vs runtime-fallback, mode-tagged `pendingVoice`, preserved 1-arg `ttsManager.setVoice(voice)` for `SYSTEM` mode, and 1-line `mapBackupErrorMessage` delegate keep all existing assertions passing without weakening tests.
3. **AV-3 — Fallback Snackbar Retention, Dialogue Quote Preservation & `SettingsViewModel` 450-Line Budget (`[SRC] TtsService.kt:318,781`, `[SRC] TtsTextPreprocessor.kt:42,83`, `[SRC] ReaderScreen.kt:480-489`, `[SRC] SettingsViewModel.kt:1-448`, `[SRC] ThemeViewModel.kt:8`, `[SRC] MainActivity.kt:24`):** Verified `activeFallbackNotice` persists across `SystemTtsBackend.onReady(...)`, `TtsTextPreprocessor.preprocess()` runs only in `SystemTtsBackend` so quotes reach `VieNeuTextChunker` intact (`[SRC] core_utils.py:361-365`), and extracting top-level models to `SettingsModels.kt` in `com.personal.apptruyen.ui.settings` preserves all callers while keeping `SettingsViewModel.kt <= 450` lines.
4. **AV-4 — Lint/R8 Gate, 8-Binary SHA-256 Completeness, Dalvik Memory Budget & Sensitive Scope Completeness (`[SRC] app/build.gradle.kts:79-85`, `[SRC] app/lint.xml:1-8`, `[SRC] app/proguard-rules.pro:62-79`, `[SRC] AppModule.kt:39-64`, `[SRC] vieneu-v3-turbo-upstream-spec.md:24-57`, `[SRC] .agents/rules/05-plan-review.md:3-4`):** Verified all gated config/workflow files (`app/build.gradle.kts`, `app/lint.xml`, `app/proguard-rules.pro`, `AndroidManifest.xml`, `backup_rules.xml`, `data_extraction_rules.xml`, `.github/workflows/build-sea-g2p-android.yml`) and all 13 unit test suites are explicitly declared in `## Technical Plan`, all 8 binaries (`272,851,808` B) enforce SHA-256 + byte-size verification with `CookieJar.NO_COOKIES`, and 32 KB streaming NPZ + 54 direct `ByteBuffer`s eliminate Dalvik OOM risk.

#### Mental Simulation Matrix (S1–S6)
| Scenario | Status | Concrete Evidence (`[SRC]` / `[CMD]` / `[URL]`) |
| :--- | :---: | :--- |
| **S1 — Cold Start, Build & Toolchain** | **PASS** | `[SRC] app/build.gradle.kts:22-27,79-85`, `[SRC] app/lint.xml:1-8`, `[SRC] app/proguard-rules.pro:62-79`, `[SRC] SettingsViewModel.kt:1-448`, `[SRC] ThemeViewModel.kt:8`, `[SRC] MainActivity.kt:24`: JNA-scoped `InvalidPackage` lint rule, complete R8 keep/`-dontwarn` rules, 16 KB alignment (`onnxruntime-android:1.32.0`, `jna:5.19.1@aar`, `useLegacyPackaging = false`), `SettingsModels.kt` (`<= 450` lines, `ImmutableList`), 32 KB streaming NPZ + 54 direct `ByteBuffer`s. |
| **S2 — Lifecycle, Process Death & Foreground Services** | **PASS** | `[SRC] TtsService.kt:205-275,314-379,623-644`, `[SRC] TtsManager.kt:96-141`, `[SRC] ReaderScreen.kt:480-489`, `[SRC] .agents/rules/01-coding.md:18`: Separated initial `DataStore` hydration vs runtime switch, service-scoped backends, pinned linearizable `release()` (`pause()+flush()` before deferred `track.release()`, zero `join()`/`runBlocking`), API 31+ `startThresholdInFrames` + synchronous `framesEnqueuedSinceLastFlush` `< 0.50s` zero-pad before `awaitDrain`, `@ApplicationScope` downloads & generation-guarded `onDestroy()` unload, 3-min idle unload on `onDone`/`pause()`/`stop()`. |
| **S3 — Room 3 Database, Migrations & ZIP Backup/Restore** | **PASS** | `[SRC] AppModule.kt:66-85`, `[SRC] SettingsDataStore.kt:112-198`, `[SRC] BackupRepository.kt:222-226,558-565`: Room 3 DB v9 untouched; all 4 new TTS keys sanitized in `restoreSettingFromBackup()` + `TTS_CPU_THREADS` in `INT_SETTING_KEYS` + `BackupRepositoryTest.kt` declared; `backup_rules.xml` & `data_extraction_rules.xml` exclude `domain="file" path="tts_models"`. |
| **S4 — Concurrency, Single-Source State & Cross-Task Flow** | **PASS** | `[SRC] SettingsDataStore.kt:22-51`, `[SRC] ReaderViewModel.kt:414-440,1079-1085`, `[SRC] TtsTextPreprocessor.kt:42,83`, `[SRC] .agents/rules/01-coding.md:29`: Single-source state untouched; unbound/fallback voice routing isolated; quotes preserved for `VieNeuTextChunker`; `modelOperationMutex` + `Deleting` state prevents `memmap2` SIGBUS; `AudioTrackStreamPlayer` atomic refcount is race-free; all 13 test files declared (`SystemTtsBackendTest`, `TtsManagerTest`, `AudioTrackStreamPlayerTest`, etc.). |
| **S5 — Security, Cookies, WebView & Cleartext Boundary** | **PASS** | `[SRC] AndroidManifest.xml:25,35,42`, `[SRC] AppModule.kt:52-64`, `[SRC] vieneu-v3-turbo-upstream-spec.md:24-53`: `usesCleartextTraffic="false"` & `exported="false"` intact, derived `OkHttpClient` sets `CookieJar.NO_COOKIES` (retaining `ResilientDohDns`), all **8 binary artifacts** verified by exact SHA-256 + byte size, backup/manifest voice IDs validated against `^[a-zA-Z0-9_-]{1,64}$`, CI tag passed via `env:` and regex-validated (`permissions: contents: read`). |
| **S6 — Offline-First Resilience, DNS/DoH & Source Failures** | **PASS** | `[SRC] ResilientDohDns.kt:18-73`, `[SRC] TtsService.kt:318`, `[SRC] ReaderScreen.kt:480-489`: Offline Room reading & DoH untouched; missing `libsea_g2p_rs.so` or models trigger automatic VieNeu→System fallback with preserved Vietnamese Snackbar (`activeFallbackNotice`); uninstalled `TTS_SYSTEM_ENGINE` falls back cleanly to device default engine. |

#### Commands Executed / Evidence Checked
- `[CMD]` `node scripts/verify-plan.mjs docs/plans/2026-12-09-vieneu-turbo-and-system-tts-engine-implementation-plan.md` (pre-run by orchestrator) → `CRITIC_REQUIRED yes` · `PLAN_VERIFIED OK`
- `[SRC]` Re-verified Revision 4 (`lines 1–345`) against `TtsService.kt`, `TtsManager.kt`, `TtsManagerTest.kt`, `TtsTextPreprocessor.kt`, `SettingsDataStore.kt`, `BackupRepository.kt`, `AppModule.kt`, `SettingsViewModel.kt`, `SettingsViewModelTest.kt`, `ThemeViewModel.kt`, `MainActivity.kt`, `ReaderViewModel.kt`, `ReaderViewModelTest.kt`, `ReaderScreen.kt`, `ReaderSettingsPanel.kt`, `app/build.gradle.kts`, `app/lint.xml`, `app/proguard-rules.pro`, `.agents/rules/01-coding.md`, `.agents/rules/05-plan-review.md`, `vieneu-v3-turbo-upstream-spec.md`, `core_utils.py`, `onnx_runtime_lite.py`.

#### Verdict
Zero `[BLOCKER]` and zero `[MAJOR]` findings remain across S1–S6. Because `CRITIC_REQUIRED` is `yes`, update header to `- **Status**: Awaiting Critic` and dispatch a brand-new `@reviewer` subagent (zero shared history) in Independent Critic Mode.

[AWAITING_CRITIC]

### Independent Critic Pass

- **Reviewer**: `@reviewer` (`[REVIEWER_MODEL: inherit]`) — Independent Critic Mode (fresh subagent, zero shared history)
- **Date**: 2026-12-09
- **Plan Revision Audited**: Revision 4 (`- **Status**: Awaiting Critic`, `CRITIC_REQUIRED yes`)

#### Independent Adversarial Attack Vectors (Critic Floor >= 3)

1. **CAV-1 — `AudioTrackStreamPlayer` Atomic Refcount, `AudioTrack.flush()` Head Reset & Inter-Paragraph Underrun (`[SRC] TtsService.kt:251-275,344-379,623-644`, `[SRC] .agents/rules/01-coding.md:18`, `[URL]` AOSP `AudioTrack` / `AudioFlinger::Tracks.cpp`):**
   - Independently traced all 5 thread interleavings of `enterTrackUse()` / `exitTrackUse()` / `tryReleaseTrack()` / pinned `release()` (in-flight `WRITE_BLOCKING`, concurrent dual `release()`, sequential duplicate `release()`, `enterTrackUse()` pre-increment race, and concurrent `stopImmediate()` vs `release()`). Pinning `activeTrackOps` before `releaseRequested.compareAndSet(false, true)` guarantees `pause()` + `flush()` always execute on a live pinned track, duplicate callers never touch `track`, and `track.release()` executes at most once without `join()`/`runBlocking` on Main.
   - Verified via `[URL]` AOSP `AudioTrack` docs that `flush()` resets `getPlaybackHeadPosition()` to `0` (matching Plan line 145 head-baseline reset), `ENCODING_PCM_FLOAT` supports `PlaybackParams` on API 26+ (safely `try/catch`-wrapped), and `AudioFlinger` transitions `FS_FILLING → FS_FILLED → FS_ACTIVE` so API 31+ `setStartThresholdInFrames(minOf(minBufFrames, 4_800))` + synchronous `framesEnqueuedSinceLastFlush` zero-padding eliminates `< 0.50s` silent stalls.

2. **CAV-2 — Upstream 8-Binary Hash Inventory, ONNX Tensor/Zero-Dim Contracts, Tokenizer & JNA Host-JVM Testability (`[SRC] vieneu-v3-turbo-upstream-spec.md:1-78`, `[SRC] steps/155,156,157,160,165,179`, `[URL]` ONNX Runtime Java API & JNA `Pointer.java`):**
   - Independently summed all 8 binary artifacts verbatim from HuggingFace tree JSON (`steps/156`) and GitHub Releases JSON (`steps/157`): `1,090,823 + 1,062,040 + 7,207,223 + 103,891,968 + 52,219,622 + 351,400 + 44,198,912 + 62,829,820 = 272,851,808` bytes (exact match) and verified all 25 voice folders (including default `minh_quan_pro`), `ENCODER_PAD_CODE = 455` strip (`core_utils.py:125-134`), quote-preserving `split_into_sentences` (`core_utils.py:360-375`), `max_expected_frames` / `syllable_count` (`core_utils.py:178-195,844-880`), and 54-tensor MOSS schema (`codec_browser_onnx_meta.json:49-579`, stereo channel-1 offset `N = audioShape[2].toInt()` per `onnx_runtime_lite.py:493`).
   - Verified `tokenizer.json` (`steps/165:408-451,872-1349`) GPT-2 regex compatibility with Android ICU `java.util.regex.Pattern` (`\p{L}`, `\p{N}`, `(?i:...)`, `(?!\S)`), pair-array merges, and `unk_token_id = 43`.
   - Verified Java `OnnxTensor.createTensor(env, emptyDirectFloatBuffer, longArrayOf(1, 8, 0, 96))` supports zero-dimension `past_k_0`/`past_v_0` (`onnx_runtime_lite.py:313`), and verified `com.sun.jna.Pointer` has no native-loading `<clinit>`, confirming `SeaG2pPhonemizerTest` can safely mock `SeaG2pLibrary`/`Pointer` on host JVM despite `net.java.dev.jna:jna:5.19.1@aar`.

3. **CAV-3 — Hilt Dependency Graph Acyclicity, Scope Completeness & Existing Test Compatibility (`[SRC] AppModule.kt:39-64`, `[SRC] RepositoryModule.kt:25-52`, `[SRC] SettingsViewModel.kt:1-448`, `[SRC] SettingsViewModelTest.kt:59,116,132,138,446`, `[SRC] ThemeViewModel.kt:8`, `[SRC] MainActivity.kt:24`, `[SRC] ReaderViewModel.kt:174-186,414-485,1079-1085`, `[SRC] ReaderViewModelTest.kt:1224`, `[SRC] TtsManager.kt:26-142,348-356`, `[SRC] TtsManagerTest.kt:97-229`, `[SRC] .agents/scripts/plan-scope.js:15-22`):**
   - Verified zero circular Hilt dependencies (`VieNeuModelManager → (VieNeuOnnxSynthesizer, ISeaG2pPhonemizer)` with no reverse edge; `TtsService` injects `@Singleton` components into service-scoped backends).
   - Verified all 50 declared `[NEW]`/`[MODIFY]` paths in `## Technical Plan` (lines 185–234) conform to `FILE_ENTRY_RE` in `plan-scope.js:21`, including every sensitive config (`app/build.gradle.kts`, `app/lint.xml`, `app/proguard-rules.pro`, `AndroidManifest.xml`, `backup_rules.xml`, `data_extraction_rules.xml`, `.github/workflows/build-sea-g2p-android.yml`) and all 13 unit test files. Existing untouched TTS tests (`TtsPlaybackStateMachineTest.kt`, `TtsTextPreprocessorTest.kt`) and `ReaderViewModel`'s constructor remain 100% compatible; moving `SettingsState` + top-level models to `SettingsModels.kt` frees ~86 lines in `SettingsViewModel.kt` (currently 448 lines) while keeping `ThemeViewModel.kt:8` / `MainActivity.kt:24` source-compatible and updating `SettingsViewModelTest.kt` (`[MODIFY]` declared).

4. **CAV-4 — Lint/R8 Gates, Backup Sanitization & Cross-Host Redirect Cookie Isolation (`[SRC] app/build.gradle.kts:74-85`, `[SRC] app/lint.xml:1-8`, `[SRC] app/proguard-rules.pro:62-79`, `[SRC] SettingsDataStore.kt:112-198`, `[SRC] BackupRepository.kt:222-226,558-565`, `[SRC] ResilientDohDns.kt:18-73`, `[URL]` Android Lint `LintXmlConfiguration`):**
   - Verified Android Lint `<ignore regexp="jna.*" />` uses partial `Matcher.find()` against both path and message, silencing JNA `java.awt`/`java.beans` `InvalidPackage` hits under `abortOnError = true; checkDependencies = true` without weakening `InvalidPackage` globally.
   - Verified `BackupRepository.exportBackup` / `importBackup` flow all 4 new keys through `SettingsKeys.restoreSettingFromBackup()`, where enum mode, package regex, voice-ID path-traversal regex `^[a-zA-Z0-9_-]{1,64}$`, and `INT_SETTING_KEYS` Float healing are enforced.
   - Verified `AppModule.provideOkHttpClient` (`followRedirects(true)`, `ResilientDohDns()`, no `callTimeout`) derived with `CookieJar.NO_COOKIES` + `readTimeout = 60s` safely follows cross-host HuggingFace/GitHub HTTPS 302 redirects with zero WebView cookie leakage.

5. **CAV-5 — `build-sea-g2p-android.yml` Supply-Chain, Shell-Injection & 16 KB ELF Safety (`[SRC] .github/workflows/ci.yml:9-10`, `[URL]` `pnnbao97/sea-g2p` C-API & GitHub Actions `ubuntu-latest` NDK):**
   - Verified `pnnbao97/sea-g2p` `v0.11.0` exposes `--no-default-features --features capi` producing `libsea_g2p_rs.so`, `ubuntu-latest` pre-installs `ANDROID_NDK_LATEST_HOME` with `aarch64-linux-android26-clang`, `workflow_dispatch` + `permissions: contents: read` + `env:`-passed regex-validated `SEA_G2P_TAG` eliminates shell injection, and target-scoped `CARGO_TARGET_AARCH64_LINUX_ANDROID_RUSTFLAGS` + `llvm-nm`/`llvm-readelf -l` checks verify all 8 C ABI symbols and 16 KB ELF alignment.

#### Optional Non-Blocking Implementation Notes (`[MINOR]`)
- `ic-1`: In `AudioTrackStreamPlayer`, ensure `track.play()` runs inside `enterTrackUse()/exitTrackUse()` when starting an utterance after `stopImmediate()`'s `pause(); flush()`, and if `VieNeuTtsBackend.speak()` flushes per utterance (`QUEUE_FLUSH` semantics), `framesEnqueuedSinceLastFlush` remains exact across Paragraph 2+ as well.
- `ic-2`: In `TtsService`, if VieNeu runtime fallback triggers during `speak()` (after initial `isInitialized = true` already consumed `pendingPlayOnInit = false`, e.g., post-idle-unload failure), set `pendingPlayOnInit = pendingPlayOnInit || _state.value.isPlaying` and `isInitialized = false` before binding `SystemTtsBackend` so playback resumes automatically.
- `ic-3`: In `VieNeuOnnxSynthesizer` / `SeaG2pPhonemizer`, bump `loadGeneration` / `sessionGeneration` on `VieNeuTtsBackend` attach (even when sessions are already loaded) so a rapid `TtsService` destroy → recreate never lets Service #1's `@ApplicationScope` `unloadIfGenerationMatches(gen)` unload sessions reused by Service #2.
- `ic-4`: In `VieNeuModelManager`, call `rootDir.mkdirs()` (or probe an existing parent `filesDir`) before `availableBytesProvider(dir)` because `File.usableSpace` returns `0L` on non-existent directories on Android/JVM; and in `TtsService.speakCurrent()`/`TtsEngineBackend`, guard quote/punctuation-only paragraphs (e.g., `""`) so blank preprocessed output advances via `onDone` instead of stalling.

#### Independent Mental Simulation Matrix (S1–S6)
| Scenario | Status | Concrete Evidence (`[SRC]` / `[URL]`) |
| :--- | :---: | :--- |
| **S1 — Cold Start, Build & Toolchain** | **PASS** | `[SRC] app/build.gradle.kts:22-27,74-85`, `[SRC] app/lint.xml:1-8`, `[SRC] app/proguard-rules.pro:62-79`, `[SRC] SettingsViewModel.kt:1-448`, `[URL]` Android Lint `regexp`, ONNX Runtime Java zero-dim tensor, JNA `Pointer.java`. |
| **S2 — Lifecycle, Process Death & Foreground Services** | **PASS** | `[SRC] TtsService.kt:205-275,314-379,623-644`, `[SRC] TtsManager.kt:96-141`, `[SRC] ReaderScreen.kt:480-489`, `[SRC] .agents/rules/01-coding.md:18`, `[URL]` AOSP `AudioTrack` `flush()` / `AudioFlinger` `FS_ACTIVE`. |
| **S3 — Room 3 Database, Migrations & ZIP Backup/Restore** | **PASS** | `[SRC] AppModule.kt:66-85`, `[SRC] SettingsDataStore.kt:112-198`, `[SRC] BackupRepository.kt:222-226,558-565`, `[SRC] backup_rules.xml:1-4`, `[SRC] data_extraction_rules.xml:1-9`. |
| **S4 — Concurrency, Single-Source State & Cross-Task Flow** | **PASS** | `[SRC] SettingsDataStore.kt:22-51`, `[SRC] ReaderViewModel.kt:174-186,414-485,1079-1085`, `[SRC] TtsTextPreprocessor.kt:42,83`, `[SRC] TtsPlaybackStateMachine.kt:141-180`, `[SRC] .agents/scripts/plan-scope.js:15-22`. |
| **S5 — Security, Cookies, WebView & Cleartext Boundary** | **PASS** | `[SRC] AndroidManifest.xml:25,35,42`, `[SRC] AppModule.kt:52-64`, `[SRC] .github/workflows/ci.yml:9-10`, `[SRC] steps/156,157` (exact 8-binary SHA-256 + `272,851,808` B verified), `CookieJar.NO_COOKIES`. |
| **S6 — Offline-First Resilience, DNS/DoH & Source Failures** | **PASS** | `[SRC] ResilientDohDns.kt:18-73`, `[SRC] TtsService.kt:299,318`, `[SRC] ReaderScreen.kt:480-489`: offline Room reading intact, `vi`/`vie` voice filtering supports SherpaTTS, fallback Snackbar preserved across `SystemTtsBackend.onReady`. |

#### Critic Verdict
Zero `[BLOCKER]` and zero `[MAJOR]` defects found across S1–S6 after 5 independent adversarial attack vectors verified against source code, upstream specs, and platform documentation. Revision 4 is sound and ready for User-confirmed upgrade to `- **Status**: Completed` + `[PLAN_APPROVED]`.

CRITIC_VERDICT: AGREE

[PLAN_APPROVED]
