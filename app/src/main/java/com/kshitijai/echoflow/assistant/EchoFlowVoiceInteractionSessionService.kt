package com.kshitijai.echoflow.assistant

import android.app.KeyguardManager
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import com.kshitijai.echoflow.EchoFlowApp
import com.kshitijai.echoflow.R
import com.kshitijai.echoflow.screen.ArcaneSciFiOverlayView
import com.kshitijai.echoflow.screen.OverlayAnimationStyle
import com.kshitijai.echoflow.screen.SciFiCaptureOverlay
import com.kshitijai.echoflow.screen.ScreenCaptureProcessor
import com.kshitijai.echoflow.service.EchoFlowRuntimeState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

class EchoFlowVoiceInteractionSessionService : VoiceInteractionSessionService() {
    override fun onNewSession(args: Bundle?): VoiceInteractionSession {
        return EchoFlowVoiceInteractionSession(this)
    }
}

/**
 * Full-screen translucent assistant session handling:
 *  1) On-demand screen capture via Android's official Assist + Screenshot callbacks
 *     (respects OS FLAG_SECURE, extracts packageName & browser URL, enforces 45+ app blocklist).
 *  2) Locked 120 FPS Doctor Strange Mandala overlays over any app with ZERO Accessibility
 *     and ZERO SYSTEM_ALERT_WINDOW permissions.
 */
class EchoFlowVoiceInteractionSession(context: Context) : VoiceInteractionSession(context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val mainHandler = Handler(Looper.getMainLooper())

    private var rootContainer: FrameLayout? = null
    private var coordinator: AssistantCaptureCoordinator? = null
    private var capturedBitmap: Bitmap? = null
    private var activeMode: String = EchoFlowVoiceInteractionService.MODE_CAPTURE_SCREEN
    private var timeoutRunnable: Runnable? = null

    override fun onCreate() {
        super.onCreate()
        setTheme(R.style.Theme_EchoFlow_AssistantSession)
    }

    override fun onCreateContentView(): View {
        configureEdgeToEdgeWindow()
        val container = FrameLayout(context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setBackgroundColor(android.graphics.Color.TRANSPARENT)
        }
        rootContainer = container
        return container
    }

    override fun onComputeInsets(outInsets: Insets) {
        super.onComputeInsets(outInsets)
        // Pass all touch events cleanly through to the underlying app while glow animates
        outInsets.touchableInsets = Insets.TOUCHABLE_INSETS_REGION
        outInsets.touchableRegion.setEmpty()
    }

    override fun onShow(args: Bundle?, showFlags: Int) {
        super.onShow(args, showFlags)
        configureEdgeToEdgeWindow()
        cancelPendingTimeout()
        recycleCapturedBitmap()
        rootContainer?.removeAllViews()

        val explicitMode = args?.getString(EchoFlowVoiceInteractionService.EXTRA_SESSION_MODE)
        val isImplicitGesture = explicitMode.isNullOrBlank()
        if (isImplicitGesture) {
            val keyguard = context.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
            if (keyguard.isKeyguardLocked) {
                // Ignore accidental Power-button holds on the lock screen quietly
                Log.i(TAG, "Ignoring implicit assistant gesture while device is locked")
                finish()
                return
            }
        }
        activeMode = explicitMode ?: EchoFlowVoiceInteractionService.MODE_CAPTURE_SCREEN

        when (activeMode) {
            EchoFlowVoiceInteractionService.MODE_OVERLAY_RECORDING_STARTED -> {
                playOverlayAndFinish(
                    style = OverlayAnimationStyle.RECORDING_STARTED,
                    eyebrow = "●  KSHITIJ AI · MIC LIVE",
                    title = "RECORDING STARTED",
                    subtitle = "Say \"EchoFlow, stop\" when done",
                    durationMs = SciFiCaptureOverlay.RECORDING_DURATION_MS
                )
            }
            EchoFlowVoiceInteractionService.MODE_OVERLAY_RECORDING_STOPPED -> {
                val secs = args?.getInt(EchoFlowVoiceInteractionService.EXTRA_DURATION_SECONDS, 0) ?: 0
                val durLabel = if (secs > 0) "${secs}s Audio" else "Audio Clip"
                playOverlayAndFinish(
                    style = OverlayAnimationStyle.RECORDING_STOPPED,
                    eyebrow = "✦  KSHITIJ AI  ✦",
                    title = "RECORDING SAVED",
                    subtitle = "$durLabel · Syncing to EchoLog",
                    durationMs = SciFiCaptureOverlay.RECORDING_DURATION_MS
                )
            }
            EchoFlowVoiceInteractionService.MODE_PREVIEW_SCREEN -> {
                playOverlayAndFinish(
                    style = OverlayAnimationStyle.SCREEN_CAPTURED,
                    eyebrow = "✦  KSHITIJ AI  ✦",
                    title = "SCREEN CAPTURED",
                    subtitle = "Chrome · Saved & Syncing to EchoLog",
                    durationMs = SciFiCaptureOverlay.SCREEN_CAPTURE_DURATION_MS
                )
            }
            EchoFlowVoiceInteractionService.MODE_PREVIEW_RECORDING -> {
                playOverlayAndFinish(
                    style = OverlayAnimationStyle.RECORDING_STARTED,
                    eyebrow = "●  KSHITIJ AI · MIC LIVE",
                    title = "RECORDING STARTED",
                    subtitle = "Say \"EchoFlow, stop\" when done",
                    durationMs = SciFiCaptureOverlay.RECORDING_DURATION_MS
                )
            }
            else -> {
                // MODE_CAPTURE_SCREEN (triggered by voice command, Test Capture, or Assistant gesture)
                val app = context.applicationContext as? EchoFlowApp
                val keyguard = context.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
                val vault = runBlocking { app?.vaultRepository?.getSnapshot() }

                coordinator = AssistantCaptureCoordinator(
                    isDeviceLocked = keyguard.isKeyguardLocked,
                    customBlockedPackages = vault?.customBlockedPackages.orEmpty(),
                    removedDefaultBlockedPackages = vault?.removedDefaultBlockedPackages.orEmpty()
                )

                // Guard against OS omitting onHandleAssist (if user disabled "Use text from screen")
                val timeout = Runnable {
                    val decision = coordinator?.resolveOnTimeout()
                    if (decision != null) {
                        executeCaptureDecision(decision)
                    }
                }
                timeoutRunnable = timeout
                mainHandler.postDelayed(timeout, COORDINATION_TIMEOUT_MS)
            }
        }
    }

    override fun onHandleAssist(state: AssistState) {
        super.onHandleAssist(state)
        if (activeMode != EchoFlowVoiceInteractionService.MODE_CAPTURE_SCREEN) return

        val pkg = state.assistStructure?.activityComponent?.packageName
        val webUrl = state.assistContent?.webUri?.toString()
        Log.d(TAG, "onHandleAssist pkg=$pkg urlPresent=${!webUrl.isNullOrBlank()}")

        val decision = coordinator?.onAssistReceived(pkg, webUrl)
        if (decision != null) {
            cancelPendingTimeout()
            executeCaptureDecision(decision)
        }
    }

    override fun onHandleScreenshot(screenshot: Bitmap?) {
        super.onHandleScreenshot(screenshot)
        if (activeMode != EchoFlowVoiceInteractionService.MODE_CAPTURE_SCREEN) {
            screenshot?.recycle()
            return
        }

        // Copy to software ARGB_8888 immediately so hardware-backed Bitmaps work safely off main thread
        val safeCopy = try {
            if (screenshot != null && !screenshot.isRecycled) {
                screenshot.copy(Bitmap.Config.ARGB_8888, false)
            } else {
                null
            }
        } catch (t: Throwable) {
            Log.e(TAG, "Failed copying assistant screenshot bitmap", t)
            null
        }
        capturedBitmap = safeCopy

        val decision = coordinator?.onScreenshotReceived(hasBitmap = safeCopy != null)
        if (decision != null) {
            cancelPendingTimeout()
            executeCaptureDecision(decision)
        }
    }

    private fun executeCaptureDecision(decision: AssistantGuardDecision) {
        when (decision) {
            is AssistantGuardDecision.Block -> {
                recycleCapturedBitmap()
                vibrateBlocked()
                EchoFlowRuntimeState.update {
                    it.copy(lastEventMessage = decision.statusMessage)
                }
                playOverlayAndFinish(
                    style = OverlayAnimationStyle.BLOCKED_GUARDRAIL,
                    eyebrow = "KSHITIJ AI · GUARDRAIL",
                    title = "CAPTURE BLOCKED",
                    subtitle = decision.overlayReason,
                    durationMs = SciFiCaptureOverlay.BLOCKED_DURATION_MS
                )
            }
            is AssistantGuardDecision.Allow -> {
                val bitmapToProcess = capturedBitmap
                capturedBitmap = null
                if (bitmapToProcess == null) {
                    finish()
                    return
                }
                val app = context.applicationContext as? EchoFlowApp
                if (app == null) {
                    bitmapToProcess.recycle()
                    finish()
                    return
                }

                val appLabel = resolveAppLabel(decision.packageName)

                // Launch 120 FPS Doctor Strange Mandala immediately while processing in background
                playOverlayAndFinish(
                    style = OverlayAnimationStyle.SCREEN_CAPTURED,
                    eyebrow = "✦  KSHITIJ AI  ✦",
                    title = "SCREEN CAPTURED",
                    subtitle = "$appLabel · Saved & Syncing to EchoLog",
                    durationMs = SciFiCaptureOverlay.SCREEN_CAPTURE_DURATION_MS
                )

                scope.launch {
                    val processor = ScreenCaptureProcessor(context.applicationContext, app.captureRepository)
                    val result = processor.processAndEnqueue(
                        fullBitmap = bitmapToProcess,
                        sourceAppLabel = appLabel,
                        sourceUrl = decision.webUrl
                    )
                    bitmapToProcess.recycle()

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
        }
    }

    private fun playOverlayAndFinish(
        style: OverlayAnimationStyle,
        eyebrow: String,
        title: String,
        subtitle: String,
        durationMs: Long
    ) {
        mainHandler.post {
            val container = rootContainer
            if (container == null) {
                finish()
                return@post
            }
            container.removeAllViews()
            val overlayView = ArcaneSciFiOverlayView(
                context = context,
                style = style,
                eyebrowText = eyebrow,
                titleText = title,
                subtitleText = subtitle
            )
            container.addView(
                overlayView,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
            overlayView.startSelfAnimation(durationMs) {
                container.removeAllViews()
                finish()
            }
        }
    }

    private fun configureEdgeToEdgeWindow() {
        val win = window?.window ?: return
        win.setLayout(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT
        )
        win.addFlags(
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
        )
        win.attributes = win.attributes.apply {
            layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
    }

    private fun resolveAppLabel(packageName: String?): String {
        if (packageName.isNullOrBlank()) return "Android"
        return runCatching {
            val info = context.packageManager.getApplicationInfo(packageName, 0)
            context.packageManager.getApplicationLabel(info).toString()
        }.getOrElse { packageName }
    }

    private fun vibrateBlocked() {
        runCatching {
            val effect = VibrationEffect.createWaveform(longArrayOf(0L, 75L, 70L, 75L), -1)
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            }
            vibrator.vibrate(effect)
        }
    }

    private fun cancelPendingTimeout() {
        timeoutRunnable?.let { mainHandler.removeCallbacks(it) }
        timeoutRunnable = null
    }

    private fun recycleCapturedBitmap() {
        capturedBitmap?.let { bmp ->
            if (!bmp.isRecycled) bmp.recycle()
        }
        capturedBitmap = null
    }

    override fun onHide() {
        cancelPendingTimeout()
        recycleCapturedBitmap()
        rootContainer?.removeAllViews()
        super.onHide()
    }

    override fun onDestroy() {
        cancelPendingTimeout()
        recycleCapturedBitmap()
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "EchoFlowAssistant"
        private const val COORDINATION_TIMEOUT_MS = 600L
    }
}
