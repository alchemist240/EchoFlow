package com.kshitijai.echoflow.screen

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import com.kshitijai.echoflow.EchoFlowApp
import com.kshitijai.echoflow.service.EchoFlowRuntimeState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Option 2A: Zero-Permission "Share -> EchoFlow" Screen/Image Capture Receiver.
 *
 * Works on ANY Android phone with ZERO AccessibilityService and ZERO Default Assistant changes:
 * swipe 3 fingers down on OnePlus Nord 6 -> tap Share -> EchoFlow (or share any image from
 * Chrome, WhatsApp, or Gallery) -> plays the 120 FPS Doctor Strange glow and syncs to EchoLog!
 */
class ShareCaptureActivity : Activity() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.setFlags(
            WindowManager.LayoutParams.FLAG_SECURE,
            WindowManager.LayoutParams.FLAG_SECURE
        )
        window.addFlags(
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED
        )
        window.attributes = window.attributes.apply {
            layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }

        val app = application as? EchoFlowApp
        val sharedUri = extractSharedImageUri(intent)
        if (app == null || sharedUri == null) {
            Log.w(TAG, "ShareCaptureActivity received missing image URI")
            finish()
            return
        }

        val root = FrameLayout(this).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        setContentView(root)

        val overlay = ArcaneSciFiOverlayView(
            context = this,
            style = OverlayAnimationStyle.SCREEN_CAPTURED,
            eyebrowText = "✦  KSHITIJ AI  ✦",
            titleText = "SCREEN CAPTURED",
            subtitleText = "Shared Image · Syncing to EchoLog"
        )
        root.addView(
            overlay,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )

        var animationFinished = false
        var processingFinished = false

        fun finishIfReady() {
            if (animationFinished && processingFinished && !isFinishing) {
                finish()
            }
        }

        overlay.startSelfAnimation(SciFiCaptureOverlay.SCREEN_CAPTURE_DURATION_MS) {
            animationFinished = true
            finishIfReady()
        }

        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val source = ImageDecoder.createSource(contentResolver, sharedUri)
                    val bitmap = ImageDecoder.decodeBitmap(source) { decoder, _, _ ->
                        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    }
                    try {
                        val processor = ScreenCaptureProcessor(applicationContext, app.captureRepository)
                        processor.processAndEnqueue(
                            fullBitmap = bitmap,
                            sourceAppLabel = "Shared Screen",
                            sourceUrl = null
                        ).getOrThrow()
                    } finally {
                        if (!bitmap.isRecycled) bitmap.recycle()
                    }
                }
            }

            result.onSuccess { uuid ->
                EchoFlowRuntimeState.update {
                    it.copy(lastEventMessage = "Shared screenshot saved to Pictures/EchoFlow & queued ($uuid)")
                }
            }.onFailure { err ->
                Log.e(TAG, "Failed processing shared image", err)
                EchoFlowRuntimeState.update {
                    it.copy(lastEventMessage = "Shared capture failed: ${err.message}")
                }
            }

            processingFinished = true
            finishIfReady()
        }
    }

    private fun extractSharedImageUri(intent: Intent?): Uri? {
        if (intent?.action != Intent.ACTION_SEND) return null
        if (intent.type?.startsWith("image/") != true) return null
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_STREAM)
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "EchoFlowShareCapture"
    }
}
