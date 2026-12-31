# EchoFlow Implementation Plan

## Phase 1 — Project Scaffold & Tooling
- Create Gradle 8.11.1 + AGP 8.7.3 + Kotlin 2.0.21 + KSP 2.0.21-1.0.28 + Protobuf-lite project (`com.kshitijai.echoflow`).
- Configure `minSdk = 30`, `compileSdk = 35`, `targetSdk = 35`, `abiFilters += "arm64-v8a"`.
- Bootstrap Gradle Wrapper (`gradlew`, `gradlew.bat`, `gradle-wrapper.properties`, `gradle-wrapper.jar`) and `local.properties` (`sdk.dir=C:\\Android-SDK`).
- Author `scripts/fetch-models.ps1` to download:
  - `sherpa-onnx-2.0.4.aar` → `app/libs/`
  - `silero_vad.onnx` → `app/src/main/assets/models/vad/`
  - `sherpa-onnx-kws-zipformer-gigaspeech-3.3M-2024-01-01` → `app/src/main/assets/models/kws/`
  - `wespeaker_en_voxceleb_resnet34.onnx` → `app/src/main/assets/models/speaker/`
- Inspect `sherpa-onnx-2.0.4.aar` class signatures directly via `javap` to ensure exact Kotlin binding compatibility.

## Phase 2 — Security Vault, Storage, & EchoLog API Client
- Proto schema `vault.proto` + Tink `StreamingAead` + Android Keystore `DataStore<EchoFlowVault>`.
- Room database (`EchoFlowDatabase`) with:
  - `PendingCaptureEntity` (`pending_captures`) for offline queue + recent sync history.
  - `LocalMediaMapEntity` (`local_media_map`) for `localCaptureUuid -> mediaStoreId` validation.
- OkHttp + kotlinx.serialization `EchoLogApiClient`:
  - `requestAudioUploadUrl`, `uploadAudioBytes` (raw `PUT` `audio/mp4`), `completeAudioCapture`, `uploadScreenCapture`, `testConnection`.
  - Strict local calendar date formatter (`LocalDateProvider`), UUID format validator (`^[a-zA-Z0-9_-]{8,80}$`), and `401/403` non-retryable vs `5xx/IOException` retryable classification.
- WorkManager `SyncCapturesWorker` with exponential backoff and secure file deletion post-`200 OK`.

## Phase 3 — Audio Ring Buffer, AAC-LC Encoder, & `sherpa-onnx` Voice Engine
- Lock-free single-producer / multi-consumer `PcmRingBuffer` (16 kHz mono `ShortArray`/`FloatArray`) supporting simultaneous consumers + 0.8s pre-roll extraction.
- `AacM4aRecorder` using Android `MediaCodec` (`audio/mp4a-latm`, 16 kHz mono, 64 kbps) + `MediaMuxer` (`MUXER_OUTPUT_MPEG_4`) with automatic <= 24 MB segment rolling.
- `VoiceprintMatcher` (L2 normalization, mean embedding aggregation, cosine similarity gate, threshold comparison).
- `VoiceCommandClassifier` mapping spoken keywords (`START_AUDIO`, `STOP_AUDIO`, `ANALYZE_SCREEN`).
- `SherpaVoiceEngine` wrapping Silero VAD + Zipformer KWS + WeSpeaker `SpeakerEmbeddingExtractor` (with asset extraction to `filesDir` and graceful status reporting if models aren't fetched yet).
- `EchoFlowListeningService` (`FOREGROUND_SERVICE_TYPE_MICROPHONE`) with `AudioManager.AudioRecordingCallback` silence parking, haptic feedback, and `EchoFlowTileService` Quick Settings Tile.

## Phase 4 — Screen Capture Guardrails, OCR, MediaStore, & Deep-Link Bridge
- `SensitivePackageBlocklist` with curated Indian UPI/banking, password manager, authenticator, and corporate/incognito defaults + user overrides.
- `EchoFlowAccessibilityService` tracking foreground package (`TYPE_WINDOW_STATE_CHANGED` + `rootInActiveWindow?.packageName`) and executing `takeScreenshot()` (API 30+) with 3-layer guardrail enforcement.
- `ScreenCaptureProcessor`:
  - Saves full-resolution image to `Pictures/EchoFlow/` via Scoped Storage `MediaStore`.
  - Encodes transient `<= 1024px` WebP (`<= 1.5 MB`) and genuine `~12 KB` WebP thumbnail (`<= 100 KB`).
  - Runs on-device ML Kit Text Recognition (`<= 4000 chars`) for `extractedTextHint`.
  - Enqueues upload to Room + WorkManager.
- `OpenMediaTrampolineActivity` (`Theme.EchoFlow.Trampoline` extending `Theme.Translucent.NoTitleBar`, isolated `taskAffinity=""`) handling `echoflow://open-media?cid=<uuid>` with strict `local_media_map` validation and `Intent.createChooser` fallback.

## Phase 5 — Obsidian Dark Compose UI & Biometric App Lock
- Material 3 Obsidian Dark theme (`#0B0C10`, `#14161D`, `#F59E0B`, `#6366F1`).
- `MainActivity` (`FLAG_SECURE` + `BiometricPrompt` lock gate).
- 4-tab navigation:
  1. Dashboard (Listen control, Mic Privacy status, Recording status, Test Record / Test Capture, Queue & Recent Syncs).
  2. Voiceprint Enrollment (5–8 samples, live RMS meter, threshold slider, live "Test My Voice" score gauge).
  3. EchoLog Pairing (CameraX + ML Kit QR scanner, manual entry, Test Connection).
  4. Privacy & Security Settings (Package Blocklist editor, `deleteAudioImmediately` toggle, OxygenOS 16 checklist).

## Phase 6 — Testing, Build Verification, Release Guide & CI
- Comprehensive JVM unit tests:
  - `PcmRingBufferTest` (concurrent fan-out, wrap-around, pre-roll).
  - `VoiceprintMatcherTest` (normalization, cosine similarity, enrollment averaging, threshold gating).
  - `VoiceCommandClassifierTest` (all command phrases & rejection of noise).
  - `SensitivePackageBlocklistTest` (defaults, additions, removals, empty/null safety).
  - `OpenMediaValidatorTest` (UUID regex + DB allowlist enforcement).
  - `EchoLogApiClientTest` (MockWebServer tests for 2-step audio raw PUT, screen upload, 401/500 retry classification, local date formatting).
- Run `.\scripts\fetch-models.ps1` (at least fetching `sherpa-onnx-2.0.4.aar` + models), `.\gradlew.bat testDebugUnitTest`, and `.\gradlew.bat assembleDebug` until exit code 0.
- Add `docs/RELEASE_SIGNING.md` and `.github/workflows/build-apk.yml`.
