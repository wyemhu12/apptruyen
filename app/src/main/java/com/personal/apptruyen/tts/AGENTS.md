# TTS & Media3 Contract (`tts/`)

- **Stack**: Media3 `1.11.1` (`MediaSessionService` + `SimpleBasePlayer`), Android `TextToSpeech`, and VieNeu ONNX streaming (`tts/vieneu/`).
- **Lifecycle & Concurrency**: `TtsService` changes trigger Tier 2 Critic. Always rethrow `CancellationException`, release AudioTrack/ONNX resources cleanly on teardown, and guard against screen-off throttling and race conditions.
- **Hard Bans**: NO `!!`, NO `GlobalScope`, NO `runBlocking` in `src/main/`, NO silent `catch`.
- **Testing**: Keep unit tests deterministic (mock AudioTrack/ONNX/Clock). Check `docs/memory/episodes/room-data-tts.md` before fixing recurring TTS bugs.
