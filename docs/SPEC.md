# EchoFlow Technical Specification (`v1.0`)

## 1. Overview
**EchoFlow** (`com.kshitijai.echoflow`) is a native Kotlin + Jetpack Compose Android companion APK for **EchoLog** (`https://echo-log-livid.vercel.app`). It acts as a hands-free, voiceprint-locked sensory capture companion for:
1. **On-Demand Audio Recording (1–15+ min):** Records 16 kHz mono AAC-LC `.m4a` (`audio/mp4`, 48–64 kbps, auto-split <= 24 MB), uploads via EchoLog's 2-step signed URL pipeline, triggers EchoLog transcription + summary under today's local date, and deletes local audio only after a confirmed `200 OK` ACK.
2. **On-Demand Screen Analysis (Zero Accessibility Service — GPay-Safe):**
   - **Option 1 (Primary — Digital Assistant API):** Uses Android's official `VoiceInteractionService` + `VoiceInteractionSession` (`onHandleAssist` + `onHandleScreenshot`), which natively respects OS `FLAG_SECURE`, extracts foreground package & Chrome URL (`AssistContent.webUri`), enforces the 45+ sensitive app blocklist, and renders the 120 FPS Doctor Strange Mandala inside Android's official assistant window (zero `AccessibilityService`, zero `SYSTEM_ALERT_WINDOW`).
   - **Option 2 (Universal Fallback — Works When Gemini Is Default Assistant):** Supports 1-tap `Share → EchoFlow` (`ShareCaptureActivity`, `ACTION_SEND` `image/*`) AND 3-finger screenshot + voice grab (`RecentScreenshotGrabber` matching fresh screenshots ≤ 45s in `MediaStore`).
   - Full-res PNG saved locally to `Pictures/EchoFlow/` via Scoped Storage `MediaStore`, `localCaptureUuid -> mediaStoreId` logged in Room, and transient `<= 1024px` WebP + `~12 KB` WebP thumbnail (+ ML Kit OCR hint) sent to EchoLog.

---

## 2. Live EchoLog Headless Receiver API Contract

### 2.1 Authentication & Pairing
- Header: `Authorization: Bearer ef_live_<64 hex chars>`
- QR Pairing Payload:
```json
{
  "baseUrl": "https://echo-log-livid.vercel.app",
  "token": "ef_live_...",
  "scopes": ["captures:audio", "captures:screen"],
  "deviceName": "OnePlus Nord 6"
}
```
- Pairing supports **both** CameraX + ML Kit Barcode QR scanning and manual Base URL + Token entry, plus a Connection Test probe.

### 2.2 Endpoint A — Audio Capture Upload (2-Step Direct-to-Storage, <= 25 MB)
1. **Request Signed Upload URL:** `POST {baseUrl}/api/captures/audio-url`
   ```json
   {
     "entryDate": "YYYY-MM-DD",
     "mimeType": "audio/mp4",
     "fileSize": 4205120
   }
   ```
   Returns `{ "storagePath", "token", "signedUrl", "contentType" }`.
2. **Direct Binary Upload:** `PUT <signedUrl>`
   - Header: `Content-Type: audio/mp4`
   - Body: Raw `.m4a` binary bytes (never `multipart/form-data`).
3. **Trigger Processing:** `POST {baseUrl}/api/captures/audio`
   ```json
   {
     "entryDate": "YYYY-MM-DD",
     "storagePath": "<storagePath>",
     "mimeType": "audio/mp4",
     "durationSeconds": 310,
     "origin": "echoflow_apk",
     "capturedAt": "2026-12-31T14:30:00+05:30",
     "sourceAppLabel": "EchoFlow",
     "deleteAudioImmediately": false
   }
   ```
   Returns `200 OK`: `{ "captureId", "title", "summary", "capture" }`.

### 2.3 Endpoint B — Screen Capture Analysis
- `POST {baseUrl}/api/captures/screen`
  ```json
  {
    "entryDate": "YYYY-MM-DD",
    "origin": "echoflow_apk",
    "capturedAt": "2026-12-31T14:32:00+05:30",
    "localCaptureUuid": "cap_a1b2c3d4e5f6",
    "sourceAppLabel": "Chrome",
    "sourceUrl": null,
    "imageBase64": "<resized <=1024px WebP base64>",
    "imageMimeType": "image/webp",
    "thumbnailBase64": "<tiny ~12 KB WebP base64 <= 100 KB>",
    "extractedTextHint": "<optional ML Kit OCR hint, max 4000 chars>"
  }
  ```
- `localCaptureUuid` MUST match `^[a-zA-Z0-9_-]{8,80}$`.
- `entryDate` MUST be local device date (`YYYY-MM-DD`).

### 2.4 Endpoint C — Android Gallery Deep-Link Bridge
- URI Scheme: `echoflow://open-media?cid=<localCaptureUuid>`
- Intent URI rendered by EchoLog PWA:
  `intent://open-media?cid=<localCaptureUuid>#Intent;scheme=echoflow;action=android.intent.action.VIEW;category=android.intent.category.BROWSABLE;package=com.kshitijai.echoflow;end`
- Trampoline Activity (`OpenMediaTrampolineActivity`) uses `Theme.EchoFlow.Trampoline` (extending `@android:style/Theme.Translucent.NoTitleBar`, isolated `taskAffinity=""`, `FLAG_SECURE`) rather than `Theme.NoDisplay` so async Room DB resolution never triggers Android's `IllegalStateException` on `onResume()`.
- Validates `cid` regex AND resolves `cid` inside Room table `local_media_map`. Only if present does it launch `Intent.ACTION_VIEW` on `content://media/external/images/media/<mediaStoreId>` with MIME `image/*` (falling back to `Intent.createChooser` with `Log.e` diagnostics if direct launch fails). Unknown/invalid `cid` values are silently dropped.

---

## 3. Offline 3-Stage Voiceprint-Gated Cascade (`sherpa-onnx`)

### 3.1 Supported Voice Commands (Voiceprint-Gated)
| Action | Trigger Phrases |
|---|---|
| `START_AUDIO` | `"Hey EchoFlow, start recording"`, `"EchoFlow, start recording"`, `"EchoFlow, start record"` |
| `STOP_AUDIO` | `"Hey EchoFlow, stop"`, `"EchoFlow, stop"`, `"EchoFlow, stop recording"` |
| `ANALYZE_SCREEN` | `"Hey EchoFlow, capture my screen"`, `"Hey EchoFlow, analyze my screen"`, `"EchoFlow, capture my screen"`, `"EchoFlow, capture"`, `"EchoFlow, analyze"` |

### 3.2 Pipeline Stages
- **Stage 0 (Hardware Privacy Switch & Battery Gate):** User-started `FOREGROUND_SERVICE_TYPE_MICROPHONE` (UI button or Quick Settings Tile `"EchoFlow Listen"`). `AudioManager.AudioRecordingCallback` observes `isClientSilenced()` and immediately parks ONNX inference at ~0% CPU when silenced or during calls.
- **Stage 1 (Silero VAD):** `silero_vad.onnx` filters silence/noise on 16 kHz mono float frames (`[-1.0, 1.0]`).
- **Stage 2 (Open-Vocabulary KWS):** `sherpa-onnx-kws-zipformer-gigaspeech-3.3M-2024-01-01` detects `"EchoFlow"` + command keywords while retaining a 0.8s pre-roll PCM ring buffer and collecting a full 2.2–2.5s utterance window.
- **Stage 3 (Joint Speaker Verification + Command Classification):** `wespeaker_en_voxceleb_resnet34.onnx` computes a normalized embedding over the **full 2.2–2.5s utterance** and evaluates cosine similarity against the enrolled mean voiceprint (5–8 samples, configurable threshold defaulting to `0.62`).
- **Mid-Recording Zero-Contention Fan-Out:** A single `AudioRecord` (16 kHz, 16-bit mono PCM) writes into a lock-free ring buffer consumed simultaneously by:
  1. `MediaCodec` + `MediaMuxer` AAC-LC `.m4a` encoder (`audio/mp4`, 64 kbps, auto-split <= 24 MB).
  2. `sherpa-onnx` KWS + Speaker Verification watching for `STOP_AUDIO`.

---

## 4. Security & Privacy Controls
1. **Proto DataStore + Tink + Android Keystore:** Encrypts `EchoFlowVault` proto (`baseUrl`, `bearerToken`, `deviceName`, `enrolledEmbedding`, `voiceThreshold`, `deleteAudioImmediately`, `customBlockedPackages`, `removedDefaultBlockedPackages`, `customStartPhrases`, `customStopPhrases`, `customScreenPhrases`) with Tink `StreamingAead` (`AES256_GCM_HKDF_4KB`) master key in Android Keystore.
2. **Strict HTTPS, System-CA Trust & No Redirects:** `network_security_config.xml` (`cleartextTrafficPermitted="false"`, system CAs only), `data_extraction_rules.xml` (blocks cloud & D2D transfer), strict `https://` validation on QR/base/signed URLs, disabled OkHttp redirects, and `CaptureValidators.redactSecrets()` on error logs.
3. **Biometric Lock & `FLAG_SECURE`:** `MainActivity` enforces `FLAG_SECURE` and requires `BiometricPrompt` (Strong Biometric or Device Credential) when locked; `OpenMediaTrampolineActivity` also enforces `FLAG_SECURE`.
4. **3-Layer Sensitive Screen Guardrail:**
   - Device unlocked check (`!keyguardManager.isKeyguardLocked`).
   - `AccessibilityService.takeScreenshot()` native `FLAG_SECURE` enforcement.
   - Foreground package blocklist covering Indian UPI/banking apps (GPay, PhonePe, Paytm, BHIM, HDFC, ICICI, SBI YONO, Axis, Kotak, CRED), password managers (Bitwarden, 1Password, KeePassDX, Google Password Manager), authenticators (Google Authenticator, Microsoft Authenticator, Authy, Aegis), privacy browsers (Firefox Focus, Tor), and corporate apps. Refusal triggers a distinct double-buzz haptic + crimson overlay.
   - OCR hint & app label sanitization strips ASCII control chars, Unicode bidi overrides, and zero-width invisible characters.
5. **Offline Resilience:** Room `pending_captures` table + WorkManager `SyncCapturesWorker` with exponential backoff and network constraint. Audio files are securely wiped (overwritten/deleted) only after `200 OK` ACK. See `docs/SECURITY.md` for the full threat model.

---

## 5. UI Design (Obsidian Dark Material 3)
- Palette: Background `#0B0C10`, Card Surface `#14161D`, Accent Amber `#F59E0B`, Accent Indigo `#6366F1`.
- Brand Footer/Header: `"EchoFlow · Powered by KshitijAI"`.
- Four primary screens:
  1. **Dashboard:** Listen toggle, Live Mic / Privacy Switch badge, Recording timer, Recent Syncs, Offline Queue status + Retry Now, Quick manual Test Record & Test Capture actions.
  2. **Voiceprint Enrollment:** 5–8 sample guided recorder, live waveform/level bar, threshold slider (`0.40–0.85`, default `0.62`), and live `"Test My Voice"` cosine similarity gauge.
  3. **EchoLog Pairing:** CameraX + ML Kit QR Scanner, manual Base URL & Token fields, scopes badge, `"Test Connection"` action, and Unpair/Revoke local wipe.
  4. **Privacy & Security Settings:** Foreground Package Blocklist editor (view defaults, add/remove packages), `deleteAudioImmediately` toggle, and OxygenOS 16 / Android 15 Battery + Accessibility setup checklist with direct system Settings intents.
