package com.kshitijai.echoflow.service

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class EchoFlowLiveStatus(
    val isListening: Boolean = false,
    val isMicSilenced: Boolean = false,
    val isSpeechDetected: Boolean = false,
    val isRecordingAudio: Boolean = false,
    val recordingDurationSeconds: Int = 0,
    val accessibilityConnected: Boolean = false,
    val activeForegroundPackage: String? = null,
    val engineReady: Boolean = false,
    val engineStatus: String = "Idle",
    val lastEventMessage: String = "Ready",
    val lastSimilarityScore: Float? = null,
    val lastVoicePassed: Boolean? = null
)

object EchoFlowRuntimeState {
    private val _status = MutableStateFlow(EchoFlowLiveStatus())
    val status: StateFlow<EchoFlowLiveStatus> = _status.asStateFlow()

    fun update(transform: (EchoFlowLiveStatus) -> EchoFlowLiveStatus) {
        _status.update(transform)
    }
}
