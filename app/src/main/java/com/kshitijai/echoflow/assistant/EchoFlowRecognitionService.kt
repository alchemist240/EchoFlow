package com.kshitijai.echoflow.assistant

import android.content.Intent
import android.speech.RecognitionService
import android.speech.SpeechRecognizer

/**
 * Minimal RecognitionService companion required by Android OEMs (including OxygenOS 16 / ColorOS)
 * so EchoFlow appears cleanly in Settings -> Default apps -> Digital assistant app.
 * EchoFlow's own offline speech stack runs via sherpa-onnx inside EchoFlowListeningService.
 */
class EchoFlowRecognitionService : RecognitionService() {
    override fun onStartListening(recognizerIntent: Intent?, listener: Callback?) {
        listener?.error(SpeechRecognizer.ERROR_CLIENT)
    }

    override fun onCancel(listener: Callback?) = Unit

    override fun onStopListening(listener: Callback?) = Unit
}
