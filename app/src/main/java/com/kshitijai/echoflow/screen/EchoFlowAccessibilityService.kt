package com.kshitijai.echoflow.screen

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import com.kshitijai.echoflow.EchoFlowApp
import com.kshitijai.echoflow.security.SensitivePackageBlocklist
import com.kshitijai.echoflow.service.EchoFlowRuntimeState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * 3-Layer Sensitive Screen Guardrail + Silent AccessibilityService.takeScreenshot() (API 30+):
 *  Layer 1: Require unlocked screen (!KeyguardManager.isKeyguardLocked).
 *  Layer 2: Foreground Package Blocklist (Indian UPI/banking, password managers, 2FA, work apps).
 *  Layer 3: AccessibilityService.takeScreenshot() natively respects OS FLAG_SECURE windows.
 */
class EchoFlowAccessibilityService : AccessibilityService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var captureOverlay: SciFiCaptureOverlay? = null

    @Volatile
    private var currentForegroundPackage: String? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        captureOverlay = SciFiCaptureOverlay(this)
        EchoFlowRuntimeState.update { it.copy(accessibilityConnected = true) }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            val pkg = event.packageName?.toString()
            if (!pkg.isNullOrBlank()) {
                currentForegroundPackage = pkg
                EchoFlowRuntimeState.update { it.copy(activeForegroundPackage = pkg) }
            }
        }
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        captureOverlay?.dismiss()
        captureOverlay = null
        if (instance === this) {
            instance = null
        }
        EchoFlowRuntimeState.update { it.copy(accessibilityConnected = false) }
        scope.cancel()
        super.onDestroy()
    }

    fun previewCaptureAnimation() {
        captureOverlay?.showCaptureSuccess("Chrome")
    }

    fun previewRecordingAnimation() {
        captureOverlay?.showRecordingStarted()
    }

    fun showRecordingStartedOverlay() {
        captureOverlay?.showRecordingStarted()
    }

    fun showRecordingStoppedOverlay(durationSeconds: Int) {
        captureOverlay?.showRecordingStopped(durationSeconds)
    }

    fun requestScreenCapture() {
        scope.launch {
            val app = application as EchoFlowApp
            val keyguard = getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager

            // Guardrail Layer 1: Refuse when screen is locked
            if (keyguard.isKeyguardLocked) {
                vibrateBlocked()
                captureOverlay?.showBlockedRefusal("DEVICE LOCKED")
                EchoFlowRuntimeState.update {
                    it.copy(lastEventMessage = "Screen capture refused — device is locked")
                }
                return@launch
            }

            // Guardrail Layer 2: Foreground package blocklist check
            val activePackage = resolveActivePackageName()
            val vault = app.vaultRepository.getSnapshot()
            if (SensitivePackageBlocklist.isBlocked(
                    packageName = activePackage,
                    customAdded = vault.customBlockedPackages,
                    removedDefaults = vault.removedDefaultBlockedPackages
                )
            ) {
                vibrateBlocked()
                captureOverlay?.showBlockedRefusal("SENSITIVE APP PROTECTED")
                EchoFlowRuntimeState.update {
                    it.copy(lastEventMessage = "Screen capture blocked for protected app: $activePackage")
                }
                return@launch
            }

            val appLabel = resolveAppLabel(activePackage)

            // Guardrail Layer 3: OS-level AccessibilityService.takeScreenshot() respecting FLAG_SECURE
            try {
                takeScreenshot(
                    Display.DEFAULT_DISPLAY,
                    mainExecutor,
                    object : TakeScreenshotCallback {
                        override fun onSuccess(screenshot: ScreenshotResult) {
                            val softwareBitmap = try {
                                val hardwareBuffer = screenshot.hardwareBuffer
                                try {
                                    val wrapped = Bitmap.wrapHardwareBuffer(hardwareBuffer, screenshot.colorSpace)
                                    wrapped?.copy(Bitmap.Config.ARGB_8888, false)
                                } finally {
                                    hardwareBuffer.close()
                                }
                            } catch (_: Throwable) {
                                null
                            }

                            if (softwareBitmap == null) {
                                vibrateBlocked()
                                captureOverlay?.showBlockedRefusal("FLAG_SECURE WINDOW")
                                EchoFlowRuntimeState.update {
                                    it.copy(lastEventMessage = "Screen capture blocked or unavailable on protected window")
                                }
                                return
                            }

                            // Screenshot is already safely captured; launch MindSpace/Gemini sci-fi edge-to-center glow
                            captureOverlay?.showCaptureSuccess(appLabel)

                            scope.launch {
                                val processor = ScreenCaptureProcessor(applicationContext, app.captureRepository)
                                val result = processor.processAndEnqueue(
                                    fullBitmap = softwareBitmap,
                                    sourceAppLabel = appLabel
                                )
                                softwareBitmap.recycle()

                                result.onSuccess { uuid ->
                                    EchoFlowRuntimeState.update {
                                        it.copy(lastEventMessage = "Screen saved to Pictures/EchoFlow & queued ($appLabel · $uuid)")
                                    }
                                }.onFailure { err ->
                                    vibrateBlocked()
                                    EchoFlowRuntimeState.update {
                                        it.copy(lastEventMessage = "Screen capture processing failed: ${err.message}")
                                    }
                                }
                            }
                        }

                        override fun onFailure(errorCode: Int) {
                            vibrateBlocked()
                            captureOverlay?.showBlockedRefusal("OS SECURITY POLICY")
                            EchoFlowRuntimeState.update {
                                it.copy(
                                    lastEventMessage = "Screen capture refused by Android security policy (code $errorCode)"
                                )
                            }
                        }
                    }
                )
            } catch (e: SecurityException) {
                vibrateBlocked()
                captureOverlay?.showBlockedRefusal("RE-ENABLE ACCESSIBILITY")
                EchoFlowRuntimeState.update {
                    it.copy(
                        lastEventMessage = "Toggle EchoFlow Accessibility Service OFF & ON once to grant screenshot capability."
                    )
                }
            }
        }
    }

    private fun resolveActivePackageName(): String? {
        val fromRoot = runCatching { rootInActiveWindow?.packageName?.toString() }.getOrNull()
        return fromRoot?.takeIf { it.isNotBlank() } ?: currentForegroundPackage
    }

    private fun resolveAppLabel(packageName: String?): String {
        if (packageName.isNullOrBlank()) return "Android"
        return runCatching {
            val info = packageManager.getApplicationInfo(packageName, 0)
            packageManager.getApplicationLabel(info).toString()
        }.getOrElse { packageName }
    }

    private fun vibrateBlocked() {
        runCatching {
            val effect = VibrationEffect.createWaveform(longArrayOf(0L, 75L, 70L, 75L), -1)
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            }
            vibrator.vibrate(effect)
        }
    }

    companion object {
        @Volatile
        var instance: EchoFlowAccessibilityService? = null
            private set
    }
}
