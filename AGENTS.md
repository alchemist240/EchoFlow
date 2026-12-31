# EchoFlow — Agent & Engineering Guidelines

## Mission
Build and maintain **EchoFlow** (`com.kshitijai.echoflow`), a lean, Android-agnostic, voiceprint-gated native Kotlin + Jetpack Compose companion APK for the live **EchoLog** PWA (`https://echo-log-livid.vercel.app`).

## Non-Negotiable Architecture & Security Rules
1. **Zero Secrets in APK:** Never commit or hardcode `DVYRA_API_KEY`, Supabase keys, EchoLog Bearer tokens (`ef_live_...`), or signing keystores. EchoFlow **never** calls Dvyra or Supabase directly (except via short-lived signed upload URLs returned by EchoLog).
2. **Modern Encrypted Storage Only:** Store the paired EchoLog Bearer token (`ef_live_...`), base URL, and enrolled voiceprint embedding using **Jetpack Proto DataStore + Google Tink (`StreamingAead`) + Android Keystore (StrongBox/TEE)**. Never use deprecated `EncryptedSharedPreferences`.
3. **UI Lock & Visual Guard:** Enforce `BiometricPrompt` (biometric or device credential) on app entry/settings and apply `WindowManager.LayoutParams.FLAG_SECURE` to all EchoFlow UI Activities.
4. **3-Layer Sensitive Screen Guardrail:**
   - Refuse screen capture when the device is locked (`KeyguardManager.isKeyguardLocked`).
   - Use `AccessibilityService.takeScreenshot()` (API 30+), which natively respects OS `FLAG_SECURE`.
   - Enforce a hard-coded + user-editable foreground package blocklist (Indian UPI/banking apps, password managers, authenticators, incognito/corporate work apps) with a distinct double-buzz haptic refusal.
5. **Local-First Media & Zero Audio Residue:**
   - Save full-resolution screenshots ONLY locally to `Pictures/EchoFlow/` via Scoped Storage `MediaStore`.
   - Record `localCaptureUuid -> mediaStoreId` in EchoFlow's private Room DB (`local_media_map`).
   - In the `echoflow://open-media?cid=<uuid>` trampoline Activity, strictly validate `cid` against `local_media_map` before opening `ACTION_VIEW` — silently drop unknown/invalid `cid` values.
   - Persist audio recordings in app-private storage + Room/WorkManager retry queue and securely delete the local `.m4a` ONLY after confirmed `200 OK` ACK from EchoLog.
6. **Android 14/15/16 FGS & Privacy Switch Compliance:**
   - Never start `FOREGROUND_SERVICE_TYPE_MICROPHONE` from `BOOT_COMPLETED`. Start only from explicit UI action or the Quick Settings Tile (`EchoFlow Listen`).
   - Register `AudioManager.AudioRecordingCallback` and immediately park ONNX inference when `isClientSilenced() == true`.
7. **Single Shared `AudioRecord` Fan-Out:**
   - Maintain one 16 kHz 16-bit mono `AudioRecord` feeding a lock-free ring buffer to both the `MediaCodec`/`MediaMuxer` AAC-LC `.m4a` encoder (auto-split <= 24 MB) and the `sherpa-onnx` mid-recording `"EchoFlow, stop"` detector.
8. **Always Use Local Calendar Date:**
   - `entryDate` (`YYYY-MM-DD`) must always be computed in `ZoneId.systemDefault()`, never UTC.
9. **Lean Packaging & Git Hygiene:**
   - `arm64-v8a` ABI only (`minSdk 30`, `compileSdk 35`, `targetSdk 35`).
   - Never commit `.onnx` weights, `.aar` binaries, or `local.properties` to Git. Use `scripts/fetch-models.ps1`.

## Local Windows Build & Verification Commands
```powershell
# Fetch ONNX models and sherpa-onnx Android AAR (run once)
.\scripts\fetch-models.ps1

# Run all JVM unit tests
.\gradlew.bat testDebugUnitTest

# Build debug APK
.\gradlew.bat assembleDebug

# Install on connected Android device via USB
adb install -r app\build\outputs\apk\debug\app-debug.apk
```
