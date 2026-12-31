package com.kshitijai.echoflow

import android.app.Application
import com.kshitijai.echoflow.data.api.EchoLogApiClient
import com.kshitijai.echoflow.data.db.EchoFlowDatabase
import com.kshitijai.echoflow.data.sync.CaptureRepository
import com.kshitijai.echoflow.security.VaultRepository
import com.kshitijai.echoflow.voice.SherpaVoiceEngine
import com.kshitijai.echoflow.voice.VoiceEnrollmentController

class EchoFlowApp : Application() {

    lateinit var vaultRepository: VaultRepository
        private set
    lateinit var database: EchoFlowDatabase
        private set
    lateinit var apiClient: EchoLogApiClient
        private set
    lateinit var captureRepository: CaptureRepository
        private set
    lateinit var voiceEngine: SherpaVoiceEngine
        private set
    lateinit var enrollmentController: VoiceEnrollmentController
        private set

    override fun onCreate() {
        super.onCreate()
        vaultRepository = VaultRepository(this)
        database = EchoFlowDatabase.getInstance(this)
        apiClient = EchoLogApiClient()
        captureRepository = CaptureRepository(
            context = this,
            database = database,
            vaultRepository = vaultRepository
        )
        voiceEngine = SherpaVoiceEngine(this)
        enrollmentController = VoiceEnrollmentController(voiceEngine)
    }
}
