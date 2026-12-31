package com.kshitijai.echoflow.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.kshitijai.echoflow.EchoFlowApp
import com.kshitijai.echoflow.assistant.EchoFlowVoiceInteractionService
import com.kshitijai.echoflow.data.api.ConnectionTestResult
import com.kshitijai.echoflow.data.api.PairingQrPayload
import com.kshitijai.echoflow.data.db.PendingCaptureEntity
import com.kshitijai.echoflow.screen.OverlayAnimationStyle
import com.kshitijai.echoflow.screen.RecentScreenshotGrabber
import com.kshitijai.echoflow.security.VaultState
import com.kshitijai.echoflow.service.EchoFlowListeningService
import com.kshitijai.echoflow.service.EchoFlowLiveStatus
import com.kshitijai.echoflow.service.EchoFlowRuntimeState
import com.kshitijai.echoflow.voice.VoiceCommand
import com.kshitijai.echoflow.voice.VoiceVerificationResult
import com.kshitijai.echoflow.voice.VoiceprintMatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class EnrollmentUiState(
    val collectedSamples: List<FloatArray> = emptyList(),
    val statusMessage: String = "Record 5 to 8 voice samples to lock commands to your voice.",
    val isTestingVoice: Boolean = false,
    val lastTestResult: VoiceVerificationResult? = null
)

data class PairingUiState(
    val isTesting: Boolean = false,
    val testMessage: String? = null,
    val testSuccess: Boolean? = null
)

class EchoFlowViewModel(application: Application) : AndroidViewModel(application) {

    private val app: EchoFlowApp = application as EchoFlowApp

    val vaultState: StateFlow<VaultState> = app.vaultRepository.vaultState
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), VaultState())

    val liveStatus: StateFlow<EchoFlowLiveStatus> = EchoFlowRuntimeState.status

    val recentCaptures: StateFlow<List<PendingCaptureEntity>> = app.captureRepository
        .observeRecentCaptures(30)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val pendingCount: StateFlow<Int> = app.captureRepository
        .observePendingCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val isCapturingVoice: StateFlow<Boolean> = app.enrollmentController.isCapturing
    val liveVoiceRms: StateFlow<Float> = app.enrollmentController.liveRmsLevel

    private val _enrollmentUi = MutableStateFlow(EnrollmentUiState())
    val enrollmentUi: StateFlow<EnrollmentUiState> = _enrollmentUi.asStateFlow()

    private val _pairingUi = MutableStateFlow(PairingUiState())
    val pairingUi: StateFlow<PairingUiState> = _pairingUi.asStateFlow()

    private val _delayedCaptureCountdown = MutableStateFlow<Int?>(null)
    val delayedCaptureCountdown: StateFlow<Int?> = _delayedCaptureCountdown.asStateFlow()

    private val _inAppPreviewEvent = MutableStateFlow<Pair<Long, OverlayAnimationStyle>?>(null)
    val inAppPreviewEvent: StateFlow<Pair<Long, OverlayAnimationStyle>?> = _inAppPreviewEvent.asStateFlow()

    // --- Dashboard Actions ---

    fun refreshAssistantStatus() {
        val active = EchoFlowVoiceInteractionService.isDefaultAssistantActive(app)
        EchoFlowRuntimeState.update { it.copy(assistantConnected = active) }
    }

    fun previewSciFiCaptureGlow() {
        val assistant = EchoFlowVoiceInteractionService.instance
        if (assistant != null) {
            assistant.previewCaptureOverlay()
        } else {
            _inAppPreviewEvent.value = System.currentTimeMillis() to OverlayAnimationStyle.SCREEN_CAPTURED
        }
    }

    fun previewRecordingGlow() {
        val assistant = EchoFlowVoiceInteractionService.instance
        if (assistant != null) {
            assistant.previewRecordingOverlay()
        } else {
            _inAppPreviewEvent.value = System.currentTimeMillis() to OverlayAnimationStyle.RECORDING_STARTED
        }
    }

    fun addCustomVoicePhrase(command: VoiceCommand, phrase: String) {
        viewModelScope.launch {
            app.vaultRepository.addCustomVoicePhrase(command, phrase)
            val updated = app.vaultRepository.getSnapshot()
            app.voiceEngine.reloadKeywords(
                customStartPhrases = updated.customStartPhrases,
                customStopPhrases = updated.customStopPhrases,
                customScreenPhrases = updated.customScreenPhrases
            )
        }
    }

    fun removeCustomVoicePhrase(command: VoiceCommand, phrase: String) {
        viewModelScope.launch {
            app.vaultRepository.removeCustomVoicePhrase(command, phrase)
            val updated = app.vaultRepository.getSnapshot()
            app.voiceEngine.reloadKeywords(
                customStartPhrases = updated.customStartPhrases,
                customStopPhrases = updated.customStopPhrases,
                customScreenPhrases = updated.customScreenPhrases
            )
        }
    }

    fun toggleListening() {
        if (liveStatus.value.isListening) {
            EchoFlowListeningService.stopListening(app)
        } else {
            EchoFlowListeningService.startListening(app)
        }
    }

    fun toggleManualRecording() {
        if (liveStatus.value.isRecordingAudio) {
            EchoFlowListeningService.stopRecording(app)
        } else {
            EchoFlowListeningService.startRecording(app)
        }
    }

    fun triggerDelayedScreenCapture(delaySeconds: Int = 2) {
        if (_delayedCaptureCountdown.value != null) return
        val assistant = EchoFlowVoiceInteractionService.instance
        if (assistant == null) {
            // Option 2B fallback: try grabbing a fresh 3-finger screenshot right now
            viewModelScope.launch {
                val grabber = RecentScreenshotGrabber(app, app.captureRepository)
                grabber.grabLatestAndEnqueue()
                    .onSuccess { uuid ->
                        EchoFlowRuntimeState.update {
                            it.copy(lastEventMessage = "Grabbed latest 3-finger screenshot & queued ($uuid)")
                        }
                    }
                    .onFailure {
                        EchoFlowRuntimeState.update {
                            it.copy(
                                lastEventMessage = "Set EchoFlow as Default Digital Assistant in Security tab (or swipe 3 fingers + Share → EchoFlow)"
                            )
                        }
                    }
            }
            return
        }
        viewModelScope.launch {
            for (sec in delaySeconds downTo 1) {
                _delayedCaptureCountdown.value = sec
                delay(1000L)
            }
            _delayedCaptureCountdown.value = null
            EchoFlowVoiceInteractionService.instance?.triggerScreenCapture()
        }
    }

    fun retryAndSyncQueue() {
        viewModelScope.launch {
            app.captureRepository.retryFailedAndTriggerSync()
        }
    }

    fun deleteCaptureRecord(captureId: String) {
        viewModelScope.launch {
            app.captureRepository.deleteCaptureCompletely(captureId)
        }
    }

    fun clearAllCaptureHistory() {
        viewModelScope.launch {
            app.captureRepository.clearAllCaptureHistory()
        }
    }

    // --- Voiceprint Enrollment Actions ---

    fun recordEnrollmentSample() {
        viewModelScope.launch {
            val wasListening = liveStatus.value.isListening
            if (wasListening) {
                EchoFlowListeningService.stopListening(app)
                delay(300L)
            }

            _enrollmentUi.value = _enrollmentUi.value.copy(
                statusMessage = "Listening... speak the highlighted phrase naturally."
            )
            val result = app.enrollmentController.recordUtteranceEmbedding()
            result.onSuccess { embedding ->
                val updated = _enrollmentUi.value.collectedSamples + embedding
                val msg = if (updated.size >= 5) {
                    "Captured ${updated.size} samples — ready to save voiceprint (or add up to 8)."
                } else {
                    "Captured sample ${updated.size}/5. Record ${5 - updated.size} more."
                }
                _enrollmentUi.value = _enrollmentUi.value.copy(
                    collectedSamples = updated,
                    statusMessage = msg
                )
            }.onFailure { err ->
                _enrollmentUi.value = _enrollmentUi.value.copy(
                    statusMessage = "Sample failed: ${err.message}"
                )
            }
        }
    }

    fun saveEnrolledVoiceprint() {
        val samples = _enrollmentUi.value.collectedSamples
        if (samples.size < 5) {
            _enrollmentUi.value = _enrollmentUi.value.copy(
                statusMessage = "Record at least 5 samples before saving."
            )
            return
        }
        viewModelScope.launch {
            val meanEmbedding = VoiceprintMatcher.computeMeanEmbedding(samples)
            app.vaultRepository.saveVoiceprint(meanEmbedding, samples.size)
            _enrollmentUi.value = _enrollmentUi.value.copy(
                collectedSamples = emptyList(),
                statusMessage = "Voiceprint encrypted and saved (${samples.size} samples, ${meanEmbedding.size}-dim)."
            )
        }
    }

    fun clearPendingSamples() {
        _enrollmentUi.value = _enrollmentUi.value.copy(
            collectedSamples = emptyList(),
            statusMessage = "Cleared pending samples."
        )
    }

    fun clearSavedVoiceprint() {
        viewModelScope.launch {
            app.vaultRepository.clearVoiceprint()
            _enrollmentUi.value = _enrollmentUi.value.copy(
                collectedSamples = emptyList(),
                lastTestResult = null,
                statusMessage = "Saved voiceprint wiped from encrypted vault."
            )
        }
    }

    fun updateVoiceThreshold(threshold: Float) {
        viewModelScope.launch {
            app.vaultRepository.setVoiceThreshold(threshold)
        }
    }

    fun testMyVoice() {
        viewModelScope.launch {
            val vault = app.vaultRepository.getSnapshot()
            if (!vault.isVoiceEnrolled) {
                _enrollmentUi.value = _enrollmentUi.value.copy(
                    statusMessage = "Enroll and save your voiceprint first."
                )
                return@launch
            }
            if (liveStatus.value.isListening) {
                EchoFlowListeningService.stopListening(app)
                delay(300L)
            }

            _enrollmentUi.value = _enrollmentUi.value.copy(
                isTestingVoice = true,
                statusMessage = "Say any EchoFlow command to test your voiceprint..."
            )
            val result = app.enrollmentController.recordUtteranceEmbedding()
            result.onSuccess { candidate ->
                val verification = VoiceprintMatcher.verify(
                    candidateEmbedding = candidate,
                    enrolledEmbedding = vault.enrolledEmbedding,
                    threshold = vault.voiceThreshold
                )
                _enrollmentUi.value = _enrollmentUi.value.copy(
                    isTestingVoice = false,
                    lastTestResult = verification,
                    statusMessage = if (verification.passed) {
                        "Voiceprint MATCHED (${"%.2f".format(verification.score)} >= ${"%.2f".format(verification.threshold)})"
                    } else {
                        "Voiceprint REJECTED (${"%.2f".format(verification.score)} < ${"%.2f".format(verification.threshold)})"
                    }
                )
            }.onFailure { err ->
                _enrollmentUi.value = _enrollmentUi.value.copy(
                    isTestingVoice = false,
                    statusMessage = "Test failed: ${err.message}"
                )
            }
        }
    }

    // --- Pairing Actions ---

    fun parsePairingQr(rawText: String): PairingQrPayload? = app.apiClient.parsePairingQr(rawText)

    fun savePairing(
        baseUrl: String,
        token: String,
        deviceName: String,
        scopes: List<String> = listOf("captures:audio", "captures:screen")
    ) {
        viewModelScope.launch {
            app.vaultRepository.savePairing(
                baseUrl = baseUrl,
                bearerToken = token,
                deviceName = deviceName.ifBlank { android.os.Build.MODEL ?: "Android Device" },
                scopes = scopes
            )
            _pairingUi.value = PairingUiState(
                testMessage = "Credentials encrypted in Tink Vault. Tap Test Connection to verify.",
                testSuccess = null
            )
            app.captureRepository.triggerSyncNow()
        }
    }

    fun testEchoLogConnection(baseUrl: String, token: String) {
        viewModelScope.launch {
            _pairingUi.value = PairingUiState(isTesting = true, testMessage = "Probing EchoLog receiver...")
            when (val res = app.apiClient.testConnection(baseUrl, token)) {
                is ConnectionTestResult.Connected -> {
                    _pairingUi.value = PairingUiState(
                        isTesting = false,
                        testMessage = res.detail,
                        testSuccess = true
                    )
                }
                is ConnectionTestResult.AuthFailed -> {
                    _pairingUi.value = PairingUiState(
                        isTesting = false,
                        testMessage = res.detail,
                        testSuccess = false
                    )
                }
                is ConnectionTestResult.NetworkError -> {
                    _pairingUi.value = PairingUiState(
                        isTesting = false,
                        testMessage = res.detail,
                        testSuccess = false
                    )
                }
            }
        }
    }

    fun clearPairing() {
        viewModelScope.launch {
            app.vaultRepository.clearPairing()
            _pairingUi.value = PairingUiState(
                testMessage = "Local pairing token wiped from encrypted vault.",
                testSuccess = null
            )
        }
    }

    // --- Privacy & Security Settings Actions ---

    fun setDeleteAudioImmediately(enabled: Boolean) {
        viewModelScope.launch {
            app.vaultRepository.setDeleteAudioImmediately(enabled)
        }
    }

    fun addBlockedPackage(packageName: String) {
        viewModelScope.launch {
            app.vaultRepository.addBlockedPackage(packageName)
        }
    }

    fun removeBlockedPackage(packageName: String) {
        viewModelScope.launch {
            app.vaultRepository.removeBlockedPackage(packageName)
        }
    }

    fun resetBlocklistToDefaults() {
        viewModelScope.launch {
            app.vaultRepository.resetBlocklistToDefaults()
        }
    }
}
