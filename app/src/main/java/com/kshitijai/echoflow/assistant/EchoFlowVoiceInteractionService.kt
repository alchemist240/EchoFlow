package com.kshitijai.echoflow.assistant

import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.service.voice.VoiceInteractionService
import android.service.voice.VoiceInteractionSession
import android.util.Log
import com.kshitijai.echoflow.service.EchoFlowRuntimeState

/**
 * Option 1: Android's official Digital Assistant API (VoiceInteractionService).
 * Replaces AccessibilityService completely so Settings -> Accessibility -> Downloaded apps
 * stays 100% empty and Google Pay India never blocks UPI payments.
 */
class EchoFlowVoiceInteractionService : VoiceInteractionService() {

    override fun onReady() {
        super.onReady()
        instance = this
        EchoFlowRuntimeState.update { it.copy(assistantConnected = true) }
        Log.i(TAG, "EchoFlowVoiceInteractionService ready as active Default Digital Assistant")
    }

    override fun onShutdown() {
        if (instance === this) {
            instance = null
        }
        EchoFlowRuntimeState.update { it.copy(assistantConnected = false) }
        Log.i(TAG, "EchoFlowVoiceInteractionService shut down")
        super.onShutdown()
    }

    fun triggerScreenCapture(): Boolean {
        return try {
            val args = Bundle().apply {
                putString(EXTRA_SESSION_MODE, MODE_CAPTURE_SCREEN)
            }
            showSession(
                args,
                VoiceInteractionSession.SHOW_WITH_ASSIST or VoiceInteractionSession.SHOW_WITH_SCREENSHOT
            )
            true
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to start screen capture assistant session", t)
            false
        }
    }

    fun showRecordingStartedOverlay(): Boolean = showOverlayOnly(MODE_OVERLAY_RECORDING_STARTED)

    fun showRecordingStoppedOverlay(durationSeconds: Int): Boolean =
        showOverlayOnly(MODE_OVERLAY_RECORDING_STOPPED, durationSeconds)

    fun previewCaptureOverlay(): Boolean = showOverlayOnly(MODE_PREVIEW_SCREEN)

    fun previewRecordingOverlay(): Boolean = showOverlayOnly(MODE_PREVIEW_RECORDING)

    private fun showOverlayOnly(mode: String, durationSeconds: Int = 0): Boolean {
        return try {
            val args = Bundle().apply {
                putString(EXTRA_SESSION_MODE, mode)
                putInt(EXTRA_DURATION_SECONDS, durationSeconds)
            }
            // flags = 0 -> zero screenshot or assist capture, purely renders our 120 FPS Doctor Strange glow
            showSession(args, 0)
            true
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to start overlay-only assistant session ($mode)", t)
            false
        }
    }

    companion object {
        private const val TAG = "EchoFlowAssistant"

        const val EXTRA_SESSION_MODE = "echoflow_session_mode"
        const val EXTRA_DURATION_SECONDS = "echoflow_duration_seconds"

        const val MODE_CAPTURE_SCREEN = "capture_screen"
        const val MODE_OVERLAY_RECORDING_STARTED = "overlay_recording_started"
        const val MODE_OVERLAY_RECORDING_STOPPED = "overlay_recording_stopped"
        const val MODE_PREVIEW_SCREEN = "preview_screen"
        const val MODE_PREVIEW_RECORDING = "preview_recording"

        @Volatile
        var instance: EchoFlowVoiceInteractionService? = null
            private set

        fun isDefaultAssistantActive(context: Context): Boolean {
            if (instance != null) return true
            return runCatching {
                isActiveService(
                    context.applicationContext,
                    ComponentName(context.applicationContext, EchoFlowVoiceInteractionService::class.java)
                )
            }.getOrDefault(false)
        }
    }
}
