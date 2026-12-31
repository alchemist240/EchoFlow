package com.kshitijai.echoflow

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.kshitijai.echoflow.ui.EchoFlowRoot
import com.kshitijai.echoflow.ui.theme.EchoFlowTheme
import com.kshitijai.echoflow.ui.theme.ObsidianColors

/**
 * Biometric-locked, FLAG_SECURE-protected host Activity for EchoFlow.
 */
class MainActivity : FragmentActivity() {

    private var isUnlocked by mutableStateOf(false)
    private var lockError by mutableStateOf<String?>(null)
    private var promptShowing = false
    private var backgroundedAtMs: Long = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Security invariant: Prevent screenshots/recents preview of EchoFlow's vault & settings
        window.setFlags(
            WindowManager.LayoutParams.FLAG_SECURE,
            WindowManager.LayoutParams.FLAG_SECURE
        )
        enableEdgeToEdge()

        setContent {
            EchoFlowTheme {
                if (isUnlocked) {
                    EchoFlowRoot(
                        onRelock = {
                            isUnlocked = false
                            authenticateUser()
                        },
                        onMinimizeForCapture = {
                            moveTaskToBack(true)
                        }
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(ObsidianColors.Background)
                            .padding(32.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(72.dp)
                                    .clip(CircleShape)
                                    .background(ObsidianColors.AmberDim),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Lock,
                                    contentDescription = "Locked",
                                    tint = ObsidianColors.Amber,
                                    modifier = Modifier.size(34.dp)
                                )
                            }
                            Spacer(modifier = Modifier.height(20.dp))
                            Text(
                                text = "Kshitij's EchoFlow Vault",
                                style = MaterialTheme.typography.headlineSmall
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "KSHITIJ AI · SENSORY COMPANION",
                                style = MaterialTheme.typography.labelMedium,
                                color = ObsidianColors.Amber
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            Text(
                                text = lockError ?: "Authenticate with biometrics or device credential to unlock EchoFlow.",
                                style = MaterialTheme.typography.bodySmall,
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(24.dp))
                            Button(
                                onClick = { authenticateUser() },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = ObsidianColors.Amber,
                                    contentColor = ObsidianColors.Background
                                )
                            ) {
                                Text("Unlock EchoFlow")
                            }
                            Spacer(modifier = Modifier.height(32.dp))
                            Text(
                                text = "EchoFlow · EchoLog · Dvyra v2 — Kshitij AI",
                                style = MaterialTheme.typography.labelMedium,
                                color = ObsidianColors.TextMuted
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        if (isUnlocked && backgroundedAtMs > 0L && (System.currentTimeMillis() - backgroundedAtMs) >= RELOCK_GRACE_MS) {
            isUnlocked = false
        }
        backgroundedAtMs = 0L
        if (!isUnlocked && !promptShowing) {
            authenticateUser()
        }
    }

    override fun onStop() {
        super.onStop()
        // Re-lock after a 2-minute away grace window so quick app switching stays seamless
        // while still protecting the vault when unattended (manual Lock button locks immediately).
        if (!isChangingConfigurations && isUnlocked) {
            backgroundedAtMs = System.currentTimeMillis()
        }
    }

    companion object {
        private const val RELOCK_GRACE_MS = 120_000L
    }

    private fun authenticateUser() {
        val biometricManager = BiometricManager.from(this)
        val authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG or
            BiometricManager.Authenticators.DEVICE_CREDENTIAL

        val canAuth = biometricManager.canAuthenticate(authenticators)
        if (canAuth != BiometricManager.BIOMETRIC_SUCCESS) {
            // Device has no lockscreen/biometrics configured — allow entry with warning
            lockError = null
            isUnlocked = true
            return
        }

        promptShowing = true
        lockError = null
        val executor = ContextCompat.getMainExecutor(this)
        val prompt = BiometricPrompt(
            this,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    promptShowing = false
                    lockError = null
                    isUnlocked = true
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    promptShowing = false
                    lockError = errString.toString()
                    isUnlocked = false
                }

                override fun onAuthenticationFailed() {
                    lockError = "Biometric not recognized. Try again."
                }
            }
        )

        val promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Unlock EchoFlow")
            .setSubtitle("Verify your identity to manage voiceprint, pairing, and captures")
            .setAllowedAuthenticators(authenticators)
            .build()

        prompt.authenticate(promptInfo)
    }
}
