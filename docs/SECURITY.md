# EchoFlow Security Architecture & Threat Model (`v1.1.0`)

## 1. Zero-Secret & Least-Privilege Boundary
- **Zero Secrets in APK:** EchoFlow never embeds `DVYRA_API_KEY`, Supabase keys, Google OAuth credentials, or EchoLog Bearer tokens (`ef_live_...`). Decompiling the APK with `jadx` yields zero access to EchoLog, Supabase, or Dvyra.
- **Write-Only Scoped Token:** The paired `ef_live_...` token can only call `/api/captures/audio-url`, `/api/captures/audio`, and `/api/captures/screen`. It cannot read diary entries, delete captures, or modify EchoLog settings, and can be revoked instantly from EchoLog Settings if the phone is ever lost or stolen.

## 2. Transport & Network Hardening
- **No Cleartext Traffic (`network_security_config.xml` + `usesCleartextTraffic="false"`):** Android OS blocks all non-HTTPS connections globally.
- **System Trust Anchors Only:** `<certificates src="system" />` prevents user-installed proxy/MITM CAs (e.g., rogue Wi-Fi interception profiles) from silently decrypting TLS traffic.
- **Strict HTTPS Validation & No Silent Redirects:** `EchoLogApiClient` rejects any non-`https://` QR payload, base URL, or signed upload URL and disables `followRedirects` / `followSslRedirects` so audio/screen payloads and `Authorization` headers are never redirected cross-origin.

## 3. On-Device Cryptography & Backup Isolation
- **Encrypted Vault:** Pairing token, base URL, voiceprint embedding, and custom wake words are stored in Jetpack Proto DataStore encrypted via **Google Tink `StreamingAead` (`AES256_GCM_HKDF_4KB`)** backed by an **Android Keystore (StrongBox / TEE)** master key. Deprecated `EncryptedSharedPreferences` is never used.
- **No Cloud or Device-to-Device Backup:** `allowBackup="false"`, `fullBackupContent="false"`, and Android 12+ `data_extraction_rules.xml` exclude all app domains from both cloud backup and cable device transfers.
- **Zero Audio Residue:** Local `.m4a` files are overwritten with zeros (`SecureFileWiper.secureDelete`) and unlinked only after confirmed `200 OK` ACK from EchoLog.
- **Secret Redaction:** `CaptureValidators.redactSecrets()` strips any accidental `ef_live_...`, `Bearer`, or `token=` echoes before storing error strings in Room SQLite.

## 4. Local UI, IPC & Zero-Accessibility Screen Capture Guardrails
- **App Lock & `FLAG_SECURE`:** `MainActivity`, `OpenMediaTrampolineActivity`, and `ShareCaptureActivity` all enforce `WindowManager.LayoutParams.FLAG_SECURE`, and `MainActivity` enforces `BiometricPrompt` (biometric or device credential).
- **Zero Accessibility Service (Google Pay India / UPI Compatible):** EchoFlow `v2.0.0-assistant` completely removes `AccessibilityService` (`Settings → Accessibility → Downloaded apps` stays empty). Screen capture uses Android's official on-demand Digital Assistant API (`VoiceInteractionService`, zero remote-tap/continuous-screen-reading capability) plus zero-permission `Share → EchoFlow` & 3-finger screenshot fallback.
- **Non-Exported Audio Service & Protected Assistant Binding:** `EchoFlowListeningService` is `android:exported="false"`. `EchoFlowVoiceInteractionService` / `SessionService` require `android.permission.BIND_VOICE_INTERACTION` (system-only).
- **Deep-Link Allowlist (`echoflow://open-media?cid=...`):** `OpenMediaTrampolineActivity` validates `cid` format (`^[a-zA-Z0-9_-]{8,80}$`) and checks EchoFlow's private Room `local_media_map` table before opening `ACTION_VIEW`. Malicious sites probing arbitrary MediaStore IDs are silently dropped.
- **3-Layer Sensitive Screen Guardrail:** Refuses capture when locked (`KeyguardManager.isKeyguardLocked` + `supportsLaunchVoiceAssistFromKeyguard="false"`), natively respects OS `FLAG_SECURE` via `VoiceInteractionSession.onHandleScreenshot`, and blocks 45+ Indian UPI/banking, password manager, 2FA authenticator, corporate, and privacy browser packages with double-buzz + crimson alert.

## 5. Voice Verification & Prompt-Injection Posture
- **Offline Speaker Verification:** Full 2.4-second utterances are verified via WeSpeaker ResNet34 (`wespeaker_en_voxceleb_resnet34.onnx`) against the enrolled mean voiceprint (default cosine `0.62`, adjustable up to `0.85`).
- **Honest Replay Limit:** Like all neural speaker-verification systems, a high-fidelity recording of the owner's own voice saying a command could theoretically pass cosine verification; blast radius is strictly bounded because voice commands are write-only, refused when locked, and blocked on sensitive apps.
- **Indirect Prompt Injection:** `CaptureValidators.sanitizeOcrHint()` strips control chars, Unicode bidirectional overrides (`\u202E` etc.), and zero-width steganography chars. Even adversarial webpage text cannot invoke tools, read data, or delete entries because EchoFlow's backend integration is strictly write-only summarization.
