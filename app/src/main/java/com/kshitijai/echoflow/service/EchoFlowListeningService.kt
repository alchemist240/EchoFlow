package com.kshitijai.echoflow.service

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioRecordingConfiguration
import android.media.MediaRecorder
import android.os.Build
import android.os.IBinder
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.service.quicksettings.TileService
import android.util.Log
import androidx.core.app.NotificationCompat
import com.kshitijai.echoflow.EchoFlowApp
import com.kshitijai.echoflow.MainActivity
import com.kshitijai.echoflow.R
import com.kshitijai.echoflow.assistant.EchoFlowVoiceInteractionService
import com.kshitijai.echoflow.audio.AacM4aRecorder
import com.kshitijai.echoflow.audio.PcmRingBuffer
import com.kshitijai.echoflow.screen.RecentScreenshotGrabber
import com.kshitijai.echoflow.voice.SherpaVoiceEngine
import com.kshitijai.echoflow.voice.VoiceCommand
import com.kshitijai.echoflow.voice.VoiceprintMatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Battery-safe FOREGROUND_SERVICE_TYPE_MICROPHONE service.
 * Started ONLY from explicit user action (UI toggle or Quick Settings Tile "EchoFlow Listen").
 *
 * Key invariants:
 * - Single shared 16 kHz mono AudioRecord feeding a lock-free PcmRingBuffer.
 * - Consumer 1: Silero VAD -> Zipformer KWS -> WeSpeaker full-utterance verification.
 * - Consumer 2: MediaCodec/MediaMuxer AAC-LC .m4a encoder during active recording.
 * - Parks all ONNX inference at ~0% CPU whenever AudioRecordingCallback reports isClientSilenced().
 */
class EchoFlowListeningService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val isRunning = AtomicBoolean(false)
    private val isClientSilenced = AtomicBoolean(false)

    private lateinit var audioManager: AudioManager
    private lateinit var notificationManager: NotificationManager

    private val ringBuffer = PcmRingBuffer()
    private var audioRecord: AudioRecord? = null
    private var captureThread: Thread? = null
    private var voiceThread: Thread? = null
    private var activeRecorder: AacM4aRecorder? = null
    private var lastTriggerTimestampMs: Long = 0L
    private lateinit var recentScreenshotGrabber: RecentScreenshotGrabber

    private val recordingCallback = object : AudioManager.AudioRecordingCallback() {
        override fun onRecordingConfigChanged(configs: MutableList<AudioRecordingConfiguration>?) {
            val mySessionId = audioRecord?.audioSessionId ?: return
            val mine = configs?.firstOrNull { it.clientAudioSessionId == mySessionId }
            val silenced = mine?.isClientSilenced == true
            val changed = isClientSilenced.getAndSet(silenced) != silenced
            if (changed) {
                EchoFlowRuntimeState.update {
                    it.copy(
                        isMicSilenced = silenced,
                        isSpeechDetected = if (silenced) false else it.isSpeechDetected,
                        lastEventMessage = if (silenced) {
                            "Mic privacy switch OFF or call active — inference parked (~0% CPU)"
                        } else {
                            "Microphone active — listening for voiceprint"
                        }
                    )
                }
                if (silenced) {
                    (application as EchoFlowApp).voiceEngine.resetVadAndKws()
                }
                refreshNotification()
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        recentScreenshotGrabber = RecentScreenshotGrabber(
            applicationContext,
            (application as EchoFlowApp).captureRepository
        )
        ensureNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP_SERVICE -> {
                stopListeningAndSelf()
                return START_NOT_STICKY
            }
            ACTION_START_RECORDING -> {
                ensureStartedForeground()
                startManualOrVoiceRecording(triggeredByVoice = false)
                return START_STICKY
            }
            ACTION_STOP_RECORDING -> {
                stopActiveRecording()
                return START_STICKY
            }
            ACTION_TRIGGER_SCREEN_CAPTURE -> {
                triggerScreenCapture(triggeredByVoice = false)
                return START_STICKY
            }
            else -> {
                ensureStartedForeground()
                return START_STICKY
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        shutdownAudioPipeline()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun ensureStartedForeground() {
        if (isRunning.get()) return
        val notification = buildNotification("Initializing offline voiceprint engine...")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        if (isRunning.compareAndSet(false, true)) {
            startAudioPipeline()
            requestTileRefresh()
        }
    }

    @SuppressLint("MissingPermission")
    private fun startAudioPipeline() {
        val app = application as EchoFlowApp

        val minBuf = AudioRecord.getMinBufferSize(
            PcmRingBuffer.SAMPLE_RATE_HZ,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(4096)

        val record = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            PcmRingBuffer.SAMPLE_RATE_HZ,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            minBuf * 2
        )

        if (record.state != AudioRecord.STATE_INITIALIZED) {
            record.release()
            EchoFlowRuntimeState.update {
                it.copy(
                    isListening = false,
                    lastEventMessage = "Microphone unavailable — check RECORD_AUDIO permission"
                )
            }
            stopListeningAndSelf()
            return
        }

        audioRecord = record
        audioManager.registerAudioRecordingCallback(recordingCallback, null)
        record.startRecording()

        EchoFlowRuntimeState.update {
            it.copy(
                isListening = true,
                isMicSilenced = false,
                lastEventMessage = "Listening (voiceprint-locked)"
            )
        }

        // Thread 1: Single shared AudioRecord producer -> lock-free PcmRingBuffer
        captureThread = Thread({
            val readBuf = ShortArray(512)
            while (isRunning.get()) {
                if (isClientSilenced.get()) {
                    // Hardware privacy switch is OFF or call is active: sleep cleanly at ~0% CPU
                    try {
                        Thread.sleep(250L)
                    } catch (_: InterruptedException) {
                        break
                    }
                    continue
                }
                val read = record.read(readBuf, 0, readBuf.size)
                if (read > 0) {
                    ringBuffer.write(readBuf, 0, read)
                } else if (read < 0) {
                    try {
                        Thread.sleep(50L)
                    } catch (_: InterruptedException) {
                        break
                    }
                }
            }
        }, "EchoFlow-AudioProducer").apply {
            priority = Thread.MAX_PRIORITY
            start()
        }

        // Thread 2: Consumer 1 -> 3-stage offline sherpa-onnx cascade
        voiceThread = Thread({
            val engine = app.voiceEngine
            val initialVault = runBlocking { app.vaultRepository.getSnapshot() }
            val initialized = engine.initialize(
                customStartPhrases = initialVault.customStartPhrases,
                customStopPhrases = initialVault.customStopPhrases,
                customScreenPhrases = initialVault.customScreenPhrases
            )
            EchoFlowRuntimeState.update {
                it.copy(engineReady = initialized, engineStatus = engine.statusMessage)
            }
            refreshNotification()

            val consumer = ringBuffer.createConsumer(preRollSamples = 0)
            val floatChunk = FloatArray(512)

            while (isRunning.get()) {
                if (!initialized || isClientSilenced.get()) {
                    try {
                        Thread.sleep(200L)
                    } catch (_: InterruptedException) {
                        break
                    }
                    continue
                }

                val read = consumer.readAsFloat(floatChunk, floatChunk.size)
                if (read <= 0) {
                    try {
                        Thread.sleep(15L)
                    } catch (_: InterruptedException) {
                        break
                    }
                    continue
                }

                val (speechDetected, candidateCommand) = engine.feedAudioAndSpotCommand(floatChunk, read)
                if (EchoFlowRuntimeState.status.value.isSpeechDetected != speechDetected) {
                    EchoFlowRuntimeState.update { it.copy(isSpeechDetected = speechDetected) }
                }

                if (candidateCommand != null) {
                    val now = System.currentTimeMillis()
                    if (now - lastTriggerTimestampMs < COMMAND_COOLDOWN_MS) {
                        continue
                    }
                    lastTriggerTimestampMs = now
                    handleSpottedCommand(candidateCommand, engine)
                }
            }
        }, "EchoFlow-VoiceCascade").apply { start() }
    }

    private fun handleSpottedCommand(command: VoiceCommand, engine: SherpaVoiceEngine) {
        val app = application as EchoFlowApp
        // Capture the FULL ~2.4s utterance (0.8s pre-roll + command body) for low-EER WeSpeaker verification
        val utterance = ringBuffer.snapshotLastFloatSamples(SherpaVoiceEngine.FULL_UTTERANCE_SAMPLES)

        serviceScope.launch {
            val vault = app.vaultRepository.getSnapshot()
            if (!vault.isVoiceEnrolled) {
                vibrateRejected()
                EchoFlowRuntimeState.update {
                    it.copy(
                        lastEventMessage = "Voice command ignored — enroll your voiceprint first",
                        lastVoicePassed = false
                    )
                }
                return@launch
            }

            val candidateEmbedding = engine.extractSpeakerEmbedding(utterance)
            if (candidateEmbedding == null) {
                vibrateRejected()
                EchoFlowRuntimeState.update {
                    it.copy(
                        lastEventMessage = "Voiceprint check inconclusive — try speaking slightly louder",
                        lastVoicePassed = false
                    )
                }
                return@launch
            }

            val verification = VoiceprintMatcher.verify(
                candidateEmbedding = candidateEmbedding,
                enrolledEmbedding = vault.enrolledEmbedding,
                threshold = vault.voiceThreshold
            )
            Log.i(
                "EchoFlowVoice",
                "Command=$command score=${"%.3f".format(verification.score)} threshold=${"%.2f".format(verification.threshold)} passed=${verification.passed}"
            )

            EchoFlowRuntimeState.update {
                it.copy(
                    lastSimilarityScore = verification.score,
                    lastVoicePassed = verification.passed
                )
            }

            if (!verification.passed) {
                vibrateRejected()
                EchoFlowRuntimeState.update {
                    it.copy(
                        lastEventMessage = "Voiceprint rejected (${"%.2f".format(verification.score)} < ${"%.2f".format(verification.threshold)})"
                    )
                }
                return@launch
            }

            // Speaker verified! Execute requested command.
            when (command) {
                VoiceCommand.START_AUDIO -> {
                    if (activeRecorder?.isRecording == true) {
                        EchoFlowRuntimeState.update { it.copy(lastEventMessage = "Already recording audio") }
                    } else {
                        vibrateAccepted()
                        startManualOrVoiceRecording(triggeredByVoice = true)
                    }
                }
                VoiceCommand.STOP_AUDIO -> {
                    if (activeRecorder?.isRecording == true) {
                        vibrateAccepted()
                        stopActiveRecording()
                    }
                }
                VoiceCommand.ANALYZE_SCREEN -> {
                    vibrateAccepted()
                    triggerScreenCapture(triggeredByVoice = true)
                }
            }
        }
    }

    private fun startManualOrVoiceRecording(triggeredByVoice: Boolean) {
        if (activeRecorder?.isRecording == true) return
        val app = application as EchoFlowApp
        val recordingsDir = File(filesDir, "recordings")

        val recorder = AacM4aRecorder(
            outputDir = recordingsDir,
            ringBuffer = ringBuffer,
            onSegmentReady = { file, durationSec ->
                serviceScope.launch {
                    app.captureRepository.enqueueAudioCapture(
                        audioFile = file,
                        durationSeconds = durationSec,
                        sourceAppLabel = "EchoFlow"
                    )
                    EchoFlowRuntimeState.update {
                        it.copy(lastEventMessage = "Audio saved (${durationSec}s) & queued for EchoLog sync")
                    }
                    refreshNotification()
                }
            },
            onDurationTick = { elapsed ->
                EchoFlowRuntimeState.update { it.copy(recordingDurationSeconds = elapsed) }
                if (elapsed % 5 == 0) refreshNotification()
            },
            onError = { err ->
                EchoFlowRuntimeState.update {
                    it.copy(
                        isRecordingAudio = false,
                        recordingDurationSeconds = 0,
                        lastEventMessage = "Recorder error: ${err.message}"
                    )
                }
                refreshNotification()
            }
        )
        activeRecorder = recorder
        recorder.start()
        EchoFlowVoiceInteractionService.instance?.showRecordingStartedOverlay()

        EchoFlowRuntimeState.update {
            it.copy(
                isRecordingAudio = true,
                recordingDurationSeconds = 0,
                lastEventMessage = if (triggeredByVoice) {
                    "Recording started by voiceprint — say \"EchoFlow, stop\" to finish"
                } else {
                    "Recording started — tap Stop or say \"EchoFlow, stop\""
                }
            )
        }
        refreshNotification()
    }

    private fun stopActiveRecording() {
        val recorder = activeRecorder ?: return
        val elapsedSec = EchoFlowRuntimeState.status.value.recordingDurationSeconds
        activeRecorder = null
        EchoFlowVoiceInteractionService.instance?.showRecordingStoppedOverlay(elapsedSec)
        serviceScope.launch(Dispatchers.IO) {
            recorder.stopAndAwait()
            EchoFlowRuntimeState.update {
                it.copy(
                    isRecordingAudio = false,
                    recordingDurationSeconds = 0,
                    lastEventMessage = "Recording stopped — syncing to EchoLog..."
                )
            }
            refreshNotification()
        }
    }

    private fun triggerScreenCapture(triggeredByVoice: Boolean) {
        // Option 1: Pure hands-free Android Digital Assistant API (VoiceInteractionService)
        val assistant = EchoFlowVoiceInteractionService.instance
        if (assistant != null) {
            EchoFlowRuntimeState.update {
                it.copy(
                    assistantConnected = true,
                    lastEventMessage = if (triggeredByVoice) {
                        "Voiceprint verified — capturing via Digital Assistant..."
                    } else {
                        "Capturing screen via Digital Assistant..."
                    }
                )
            }
            if (assistant.triggerScreenCapture()) {
                return
            }
        }

        // Option 2B Fallback: Grab fresh 3-finger screenshot from MediaStore (zero Assistant or Accessibility required!)
        EchoFlowRuntimeState.update {
            it.copy(lastEventMessage = "Assistant inactive — checking for fresh 3-finger screenshot...")
        }
        serviceScope.launch {
            val result = recentScreenshotGrabber.grabLatestAndEnqueue()
            result.onSuccess { uuid ->
                vibrateAccepted()
                EchoFlowRuntimeState.update {
                    it.copy(lastEventMessage = "Analyzed latest 3-finger screenshot & queued ($uuid)")
                }
            }.onFailure { err ->
                vibrateRejected()
                EchoFlowRuntimeState.update {
                    it.copy(
                        lastEventMessage = err.message
                            ?: "Set EchoFlow as Default Assistant or swipe 3 fingers + Share -> EchoFlow"
                    )
                }
            }
            refreshNotification()
        }
    }

    private fun stopListeningAndSelf() {
        shutdownAudioPipeline()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun shutdownAudioPipeline() {
        isRunning.set(false)
        activeRecorder?.stopAndAwait()
        activeRecorder = null

        runCatching { audioManager.unregisterAudioRecordingCallback(recordingCallback) }
        runCatching { audioRecord?.stop() }
        runCatching { audioRecord?.release() }
        audioRecord = null

        captureThread?.interrupt()
        voiceThread?.interrupt()
        captureThread = null
        voiceThread = null

        EchoFlowRuntimeState.update {
            it.copy(
                isListening = false,
                isMicSilenced = false,
                isSpeechDetected = false,
                isRecordingAudio = false,
                recordingDurationSeconds = 0,
                lastEventMessage = "Stopped listening"
            )
        }
        requestTileRefresh()
    }

    private fun requestTileRefresh() {
        runCatching {
            TileService.requestListeningState(
                this,
                ComponentName(this, EchoFlowTileService::class.java)
            )
        }
    }

    private fun ensureNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "EchoFlow Voice & Capture Companion",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Persistent status for EchoFlow offline voiceprint listening and recording"
            setShowBadge(false)
        }
        notificationManager.createNotificationChannel(channel)
    }

    private fun refreshNotification() {
        if (!isRunning.get()) return
        val status = EchoFlowRuntimeState.status.value
        val text = when {
            status.isRecordingAudio -> "Recording audio (${status.recordingDurationSeconds}s) • Say \"EchoFlow, stop\""
            status.isMicSilenced -> "Mic privacy switch OFF • Parked (~0% CPU)"
            !status.engineReady -> status.engineStatus
            else -> "Listening offline (voiceprint-gated)"
        }
        notificationManager.notify(NOTIFICATION_ID, buildNotification(text))
    }

    private fun buildNotification(contentText: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, EchoFlowListeningService::class.java).apply {
                action = ACTION_STOP_SERVICE
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_echoflow_notification)
            .setContentTitle("EchoFlow")
            .setContentText(contentText)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setSilent(true)
            .addAction(0, "Stop Listening", stopIntent)
            .build()
    }

    private fun vibrateAccepted() {
        vibrateEffect(VibrationEffect.createOneShot(55L, VibrationEffect.DEFAULT_AMPLITUDE))
    }

    private fun vibrateRejected() {
        vibrateEffect(VibrationEffect.createWaveform(longArrayOf(0L, 65L, 70L, 65L), -1))
    }

    private fun vibrateEffect(effect: VibrationEffect) {
        runCatching {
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
        private const val CHANNEL_ID = "echoflow_listening"
        private const val NOTIFICATION_ID = 4101
        private const val COMMAND_COOLDOWN_MS = 1800L

        const val ACTION_START_LISTENING = "com.kshitijai.echoflow.ACTION_START_LISTENING"
        const val ACTION_STOP_SERVICE = "com.kshitijai.echoflow.ACTION_STOP_SERVICE"
        const val ACTION_START_RECORDING = "com.kshitijai.echoflow.ACTION_START_RECORDING"
        const val ACTION_STOP_RECORDING = "com.kshitijai.echoflow.ACTION_STOP_RECORDING"
        const val ACTION_TRIGGER_SCREEN_CAPTURE = "com.kshitijai.echoflow.ACTION_TRIGGER_SCREEN_CAPTURE"

        fun startListening(context: Context) {
            val intent = Intent(context, EchoFlowListeningService::class.java).apply {
                action = ACTION_START_LISTENING
            }
            context.startForegroundService(intent)
        }

        fun stopListening(context: Context) {
            val intent = Intent(context, EchoFlowListeningService::class.java).apply {
                action = ACTION_STOP_SERVICE
            }
            context.startService(intent)
        }

        fun startRecording(context: Context) {
            val intent = Intent(context, EchoFlowListeningService::class.java).apply {
                action = ACTION_START_RECORDING
            }
            context.startForegroundService(intent)
        }

        fun stopRecording(context: Context) {
            val intent = Intent(context, EchoFlowListeningService::class.java).apply {
                action = ACTION_STOP_RECORDING
            }
            context.startService(intent)
        }
    }
}
