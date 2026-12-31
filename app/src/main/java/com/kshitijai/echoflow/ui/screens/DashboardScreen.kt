package com.kshitijai.echoflow.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Sync
import java.time.LocalTime
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.kshitijai.echoflow.data.db.CaptureStatus
import com.kshitijai.echoflow.data.db.CaptureType
import com.kshitijai.echoflow.data.db.PendingCaptureEntity
import com.kshitijai.echoflow.security.VaultState
import com.kshitijai.echoflow.service.EchoFlowLiveStatus
import com.kshitijai.echoflow.ui.theme.ObsidianColors

@Composable
fun DashboardScreen(
    vault: VaultState,
    liveStatus: EchoFlowLiveStatus,
    recentCaptures: List<PendingCaptureEntity>,
    pendingCount: Int,
    delayedCountdown: Int?,
    onToggleListening: () -> Unit,
    onToggleManualRecording: () -> Unit,
    onTestScreenCapture: () -> Unit,
    onPreviewSciFiGlow: () -> Unit,
    onPreviewRecordingGlow: () -> Unit,
    onRetrySync: () -> Unit,
    onDeleteCapture: (String) -> Unit,
    onClearAllCaptures: () -> Unit,
    onNavigateToEnrollment: () -> Unit,
    onNavigateToPairing: () -> Unit
) {
    val context = LocalContext.current
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        if (grants[Manifest.permission.RECORD_AUDIO] == true) {
            onToggleListening()
        }
    }

    fun requestMicAndRun(action: () -> Unit) {
        val hasMic = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (hasMic) {
            action()
        } else {
            val perms = mutableListOf(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                perms.add(Manifest.permission.POST_NOTIFICATIONS)
            }
            permissionLauncher.launch(perms.toTypedArray())
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            val hour = LocalTime.now().hour
            val greeting = when (hour) {
                in 5..11 -> "Good morning, Kshitij"
                in 12..16 -> "Good afternoon, Kshitij"
                in 17..21 -> "Good evening, Kshitij"
                else -> "Late night mode, Kshitij"
            }
            Column(modifier = Modifier.padding(top = 4.dp, bottom = 2.dp)) {
                Text(
                    text = greeting,
                    style = MaterialTheme.typography.headlineSmall
                )
                Text(
                    text = "Kshitij AI Ecosystem · EchoFlow → EchoLog → Dvyra v2",
                    style = MaterialTheme.typography.bodySmall,
                    color = ObsidianColors.TextSecondary
                )
            }
        }

        // Hero Listening Card
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = ObsidianColors.SurfaceCard),
                border = BorderStroke(
                    1.dp,
                    when {
                        liveStatus.isRecordingAudio -> ObsidianColors.Rose
                        liveStatus.isMicSilenced -> ObsidianColors.TextMuted
                        liveStatus.isListening -> ObsidianColors.Amber
                        else -> ObsidianColors.BorderSubtle
                    }
                ),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = when {
                                    liveStatus.isRecordingAudio -> "Recording Audio (${formatDuration(liveStatus.recordingDurationSeconds)})"
                                    liveStatus.isMicSilenced -> "Mic Privacy Switch OFF"
                                    liveStatus.isListening -> "Voiceprint Companion Active"
                                    else -> "Companion Paused"
                                },
                                style = MaterialTheme.typography.titleMedium
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = liveStatus.lastEventMessage,
                                style = MaterialTheme.typography.bodySmall
                            )
                            if (liveStatus.isListening) {
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = buildString {
                                        append(
                                            when {
                                                liveStatus.isRecordingAudio -> "Red dot = Recording active"
                                                liveStatus.isMicSilenced -> "Gray dot = Mic switch OFF (~0% CPU)"
                                                liveStatus.isSpeechDetected -> "Green dot = Speech heard (checking command)"
                                                else -> "Amber dot = Listening offline (safe to minimize app)"
                                            }
                                        )
                                        liveStatus.lastSimilarityScore?.let { score ->
                                            val tag = if (liveStatus.lastVoicePassed == true) "MATCH" else "LOW"
                                            append(" · Last voice: ${"%.2f".format(score)} ($tag)")
                                        }
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = ObsidianColors.TextMuted
                                )
                            }
                        }
                        StatusDot(
                            color = when {
                                liveStatus.isRecordingAudio -> ObsidianColors.Rose
                                liveStatus.isMicSilenced -> ObsidianColors.TextMuted
                                liveStatus.isSpeechDetected -> ObsidianColors.Emerald
                                liveStatus.isListening -> ObsidianColors.Amber
                                else -> ObsidianColors.BorderSubtle
                            }
                        )
                    }

                    Spacer(Modifier.height(14.dp))

                    // Readiness Badges Row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        StatusChip(
                            label = if (vault.isPaired) "EchoLog Paired" else "Unpaired",
                            ok = vault.isPaired,
                            modifier = Modifier.weight(1f)
                        )
                        StatusChip(
                            label = if (vault.isVoiceEnrolled) "Voice Locked" else "No Voiceprint",
                            ok = vault.isVoiceEnrolled,
                            modifier = Modifier.weight(1f)
                        )
                        StatusChip(
                            label = if (liveStatus.assistantConnected) "Assistant Ready" else "Share / 3-Finger",
                            ok = true,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Spacer(Modifier.height(16.dp))

                    Button(
                        onClick = { requestMicAndRun(onToggleListening) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (liveStatus.isListening) ObsidianColors.SurfaceElevated else ObsidianColors.Amber,
                            contentColor = if (liveStatus.isListening) ObsidianColors.TextPrimary else ObsidianColors.Background
                        ),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(
                            imageVector = if (liveStatus.isListening) Icons.Default.MicOff else Icons.Default.Mic,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = if (liveStatus.isListening) "Stop EchoFlow Listen" else "Start EchoFlow Listen",
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    if (!vault.isPaired || !vault.isVoiceEnrolled) {
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (!vault.isPaired) {
                                TextButton(onClick = onNavigateToPairing) {
                                    Text("Pair EchoLog →", color = ObsidianColors.Indigo)
                                }
                            }
                            if (!vault.isVoiceEnrolled) {
                                TextButton(onClick = onNavigateToEnrollment) {
                                    Text("Enroll Voiceprint →", color = ObsidianColors.Amber)
                                }
                            }
                        }
                    }
                }
            }
        }

        // Quick Manual Test Controls
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = ObsidianColors.SurfaceCard),
                border = BorderStroke(1.dp, ObsidianColors.BorderSubtle),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "Manual Test Controls",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = if (liveStatus.assistantConnected) {
                            "Test Record captures 16 kHz .m4a. Test Capture minimizes EchoFlow and triggers Digital Assistant capture (zero Accessibility!)."
                        } else {
                            "Test Record captures 16 kHz .m4a. Test Capture grabs your latest 3-finger screenshot (or set EchoFlow as Default Assistant in Security tab for pure hands-free)."
                        },
                        style = MaterialTheme.typography.bodySmall
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = { requestMicAndRun(onToggleManualRecording) },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (liveStatus.isRecordingAudio) ObsidianColors.Rose else ObsidianColors.Indigo,
                                contentColor = Color.White
                            ),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(
                                imageVector = if (liveStatus.isRecordingAudio) Icons.Default.Stop else Icons.Default.FiberManualRecord,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(if (liveStatus.isRecordingAudio) "Stop Rec" else "Test Record")
                        }

                        OutlinedButton(
                            onClick = onTestScreenCapture,
                            enabled = delayedCountdown == null,
                            modifier = Modifier.weight(1f),
                            border = BorderStroke(1.dp, ObsidianColors.Amber),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.CameraAlt,
                                contentDescription = null,
                                tint = ObsidianColors.Amber,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = delayedCountdown?.let { "Capturing in ${it}s" } ?: "Test Capture",
                                color = ObsidianColors.Amber
                            )
                        }
                    }

                    Spacer(Modifier.height(8.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onPreviewSciFiGlow,
                            modifier = Modifier.weight(1f),
                            border = BorderStroke(1.dp, ObsidianColors.BorderSubtle),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.AutoAwesome,
                                contentDescription = null,
                                tint = ObsidianColors.Amber,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "Screen Glow",
                                color = ObsidianColors.TextPrimary,
                                maxLines = 1
                            )
                        }

                        OutlinedButton(
                            onClick = onPreviewRecordingGlow,
                            modifier = Modifier.weight(1f),
                            border = BorderStroke(1.dp, ObsidianColors.BorderSubtle),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.FiberManualRecord,
                                contentDescription = null,
                                tint = ObsidianColors.Rose,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "Rec Glow",
                                color = ObsidianColors.TextPrimary,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }

        // Offline Sync Queue Banner
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = ObsidianColors.SurfaceCard),
                border = BorderStroke(1.dp, ObsidianColors.BorderSubtle),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Offline Retry Queue",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = if (pendingCount == 0) {
                                "All captures synced. Zero audio residue on disk."
                            } else {
                                "$pendingCount capture(s) queued — auto-retrying via WorkManager."
                            },
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    OutlinedButton(
                        onClick = onRetrySync,
                        border = BorderStroke(1.dp, ObsidianColors.Indigo),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Sync,
                            contentDescription = "Sync Now",
                            tint = ObsidianColors.Indigo,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Sync", color = ObsidianColors.Indigo)
                    }
                }
            }
        }

        // Recent Syncs Header + One-Tap Clear All
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Recent Captures & Syncs",
                    style = MaterialTheme.typography.titleMedium
                )
                if (recentCaptures.isNotEmpty()) {
                    TextButton(onClick = onClearAllCaptures) {
                        Icon(
                            imageVector = Icons.Default.DeleteOutline,
                            contentDescription = "Clear all history",
                            tint = ObsidianColors.Rose,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("Clear All", color = ObsidianColors.Rose)
                    }
                }
            }
        }

        if (recentCaptures.isEmpty()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = ObsidianColors.SurfaceCard),
                    border = BorderStroke(1.dp, ObsidianColors.BorderSubtle),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Clean slate — no local history stored. Say \"EchoFlow, capture\" or \"EchoFlow, start recording\" anytime.",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        } else {
            items(recentCaptures, key = { it.id }) { item ->
                CaptureRowCard(
                    item = item,
                    onDelete = { onDeleteCapture(item.id) }
                )
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun StatusDot(color: Color) {
    Box(
        modifier = Modifier
            .size(12.dp)
            .clip(CircleShape)
            .background(color)
    )
}

@Composable
private fun StatusChip(
    label: String,
    ok: Boolean,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (ok) ObsidianColors.EmeraldDim else ObsidianColors.SurfaceElevated)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = if (ok) ObsidianColors.Emerald else ObsidianColors.TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun CaptureRowCard(
    item: PendingCaptureEntity,
    onDelete: () -> Unit
) {
    val badgeColor = when (item.status) {
        CaptureStatus.SYNCED -> ObsidianColors.Emerald
        CaptureStatus.UPLOADING, CaptureStatus.PENDING -> ObsidianColors.Amber
        else -> ObsidianColors.Rose
    }
    Card(
        colors = CardDefaults.cardColors(containerColor = ObsidianColors.SurfaceCard),
        border = BorderStroke(1.dp, ObsidianColors.BorderSubtle),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, top = 12.dp, bottom = 12.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = item.remoteTitle ?: when (item.captureType) {
                            CaptureType.AUDIO -> "Audio Capture (${item.durationSeconds}s)"
                            else -> "Screen · ${item.sourceAppLabel}"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = item.status,
                        style = MaterialTheme.typography.labelMedium,
                        color = badgeColor
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = item.remoteSummary
                        ?: item.errorMessage
                        ?: "Date: ${item.entryDate} · Attempts: ${item.attemptCount}",
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(onClick = onDelete) {
                Icon(
                    imageVector = Icons.Default.DeleteOutline,
                    contentDescription = "Delete capture from EchoFlow",
                    tint = ObsidianColors.TextMuted,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

private fun formatDuration(seconds: Int): String {
    val mins = seconds / 60
    val secs = seconds % 60
    return "%02d:%02d".format(mins, secs)
}
