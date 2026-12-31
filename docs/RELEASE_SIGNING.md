# EchoFlow Release Signing & Distribution Guide

## 1. Generate a Private Release Keystore (One-Time)
Store your keystore **outside** this Git repository (for example in `C:\Users\<you>\.android\echoflow-release.jks`):

```powershell
& "$env:JAVA_HOME\bin\keytool.exe" -genkeypair -v `
  -keystore "$env:USERPROFILE\.android\echoflow-release.jks" `
  -alias echoflow `
  -keyalg RSA -keysize 4096 -validity 10000
```

> Never commit `*.jks`, `*.keystore`, or `keystore.properties` to Git (already excluded in `.gitignore`).

## 2. Configure Local Signing (`keystore.properties`)
Create `keystore.properties` in the repository root (gitignored) or supply environment variables in CI:

```properties
storeFile=C:/Users/<you>/.android/echoflow-release.jks
storePassword=YOUR_STORE_PASSWORD
keyAlias=echoflow
keyPassword=YOUR_KEY_PASSWORD
```

## 3. Build Release APK
1. Ensure ONNX models and `sherpa-onnx` AAR are downloaded:
   ```powershell
   .\scripts\fetch-models.ps1
   ```
2. Compile the minified `arm64-v8a` release APK:
   ```powershell
   .\gradlew.bat assembleRelease
   ```
3. Sign with `apksigner` (included in `C:\Android-SDK\build-tools\35.0.0\`):
   ```powershell
   & "C:\Android-SDK\build-tools\35.0.0\apksigner.bat" sign `
     --ks "$env:USERPROFILE\.android\echoflow-release.jks" `
     --ks-key-alias echoflow `
     --out app\build\outputs\apk\release\echoflow-release-signed.apk `
     app\build\outputs\apk\release\app-release-unsigned.apk
   ```
4. Install over USB (`adb install` automatically bypasses Android 13–16 sideloaded Restricted Settings for Accessibility):
   ```powershell
   adb install -r app\build\outputs\apk\release\echoflow-release-signed.apk
   ```
