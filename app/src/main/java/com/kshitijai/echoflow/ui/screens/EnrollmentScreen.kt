package com.kshitijai.echoflow.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.kshitijai.echoflow.security.VaultState
import com.kshitijai.echoflow.ui.EnrollmentUiState
import com.kshitijai.echoflow.ui.theme.ObsidianColors
import com.kshitijai.echoflow.voice.VoiceEnrollmentController

@Composable
fun EnrollmentScreen(
    vault: VaultState,
    uiState: EnrollmentUiState,
    isCapturing: Boolean,
    liveRms: Float,
    onRecordSample: () -> Unit,
    onSaveVoiceprint: () -> Unit,
    onClearPending: () -> Unit,
    onClearSaved: () -> Unit,
    onThresholdChange: (Float) -> Unit,
    onTestVoice: () -> Unit
) {
    val context = LocalContext.current
    val micPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) onRecordSample()
    }

    fun runWithMic(action: () -> Unit) {
        val ok = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (ok) action() else micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }

    val promptList = VoiceEnrollmentController.ENROLLMENT_PROMPTS
    val nextPrompt = promptList[uiState.collectedSamples.size % promptList.size]

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Enrollment Card
        Card(
            colors = CardDefaults.cardColors(containerColor = ObsidianColors.SurfaceCard),
            border = BorderStroke(1.dp, ObsidianColors.BorderSubtle),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "Offline Speaker Voiceprint",
                    style = MaterialTheme.typography.titleMedium
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = if (vault.isVoiceEnrolled) {
                        "Enrolled (${vault.enrolledSampleCount} samples · ${vault.enrolledEmbedding.size}-dim WeSpeaker vector encrypted in Tink Vault)."
                    } else {
                        "Not enrolled yet. Record 5–8 natural voice commands below."
                    },
                    style = MaterialTheme.typography.bodySmall
                )

                Spacer(Modifier.height(14.dp))

                // Prompt Box
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(ObsidianColors.SurfaceElevated)
                        .padding(14.dp)
                ) {
                    Column {
                        Text(
                            text = "NEXT PHRASE (${uiState.collectedSamples.size}/8)",
                            style = MaterialTheme.typography.labelMedium,
                            color = ObsidianColors.Amber
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "\"$nextPrompt\"",
                            style = MaterialTheme.typography.titleMedium,
                            color = ObsidianColors.TextPrimary
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))

                // Live RMS meter
                LinearProgressIndicator(
                    progress = { liveRms.coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(4.dp)),
                    color = if (isCapturing) ObsidianColors.Amber else ObsidianColors.Indigo,
                    trackColor = ObsidianColors.SurfaceElevated
                )

                Spacer(Modifier.height(10.dp))
                Text(
                    text = uiState.statusMessage,
                    style = MaterialTheme.typography.bodySmall
                )

                Spacer(Modifier.height(14.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = { runWithMic(onRecordSample) },
                        enabled = !isCapturing && uiState.collectedSamples.size < 8,
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ObsidianColors.Amber,
                            contentColor = ObsidianColors.Background
                        ),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(if (isCapturing) "Recording..." else "Record Sample")
                    }

                    Button(
                        onClick = onSaveVoiceprint,
                        enabled = !isCapturing && uiState.collectedSamples.size >= 5,
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ObsidianColors.Indigo,
                            contentColor = Color.White
                        ),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Save (${uiState.collectedSamples.size})")
                    }
                }

                if (uiState.collectedSamples.isNotEmpty() || vault.isVoiceEnrolled) {
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        if (uiState.collectedSamples.isNotEmpty()) {
                            TextButton(onClick = onClearPending) {
                                Text("Discard Pending", color = ObsidianColors.TextSecondary)
                            }
                        }
                        if (vault.isVoiceEnrolled) {
                            TextButton(onClick = onClearSaved) {
                                Text("Wipe Voiceprint", color = ObsidianColors.Rose)
                            }
                        }
                    }
                }
            }
        }

        // Threshold Slider Card
        Card(
            colors = CardDefaults.cardColors(containerColor = ObsidianColors.SurfaceCard),
            border = BorderStroke(1.dp, ObsidianColors.BorderSubtle),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Cosine Similarity Threshold",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = "%.2f".format(vault.voiceThreshold),
                        style = MaterialTheme.typography.titleMedium,
                        color = ObsidianColors.Amber
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Higher = stricter rejection of other voices (recommended 0.58–0.68, default 0.62).",
                    style = MaterialTheme.typography.bodySmall
                )
                Spacer(Modifier.height(8.dp))
                Slider(
                    value = vault.voiceThreshold,
                    onValueChange = onThresholdChange,
                    valueRange = 0.45f..0.85f,
                    colors = SliderDefaults.colors(
                        thumbColor = ObsidianColors.Amber,
                        activeTrackColor = ObsidianColors.Amber,
                        inactiveTrackColor = ObsidianColors.SurfaceElevated
                    )
                )
            }
        }

        // Live "Test My Voice" Card
        Card(
            colors = CardDefaults.cardColors(containerColor = ObsidianColors.SurfaceCard),
            border = BorderStroke(1.dp, ObsidianColors.BorderSubtle),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "Test My Voice",
                    style = MaterialTheme.typography.titleMedium
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Speak a full 2.5s command to inspect your live WeSpeaker cosine similarity score.",
                    style = MaterialTheme.typography.bodySmall
                )

                uiState.lastTestResult?.let { result ->
                    Spacer(Modifier.height(12.dp))
                    val barColor = if (result.passed) ObsidianColors.Emerald else ObsidianColors.Rose
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = if (result.passed) "MATCHED" else "REJECTED",
                            style = MaterialTheme.typography.labelMedium,
                            color = barColor
                        )
                        Text(
                            text = "Score: ${"%.3f".format(result.score)} / ${"%.2f".format(result.threshold)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = ObsidianColors.TextPrimary
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(
                        progress = { result.score.coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(10.dp)
                            .clip(RoundedCornerShape(5.dp)),
                        color = barColor,
                        trackColor = ObsidianColors.SurfaceElevated
                    )
                }

                Spacer(Modifier.height(14.dp))
                OutlinedButton(
                    onClick = { runWithMic(onTestVoice) },
                    enabled = vault.isVoiceEnrolled && !isCapturing,
                    modifier = Modifier.fillMaxWidth(),
                    border = BorderStroke(1.dp, ObsidianColors.Indigo),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(
                        text = if (uiState.isTestingVoice) "Listening for test..." else "Test My Voice",
                        color = ObsidianColors.Indigo,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))
    }
}
