package com.kshitijai.echoflow.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.kshitijai.echoflow.security.SensitivePackageBlocklist
import com.kshitijai.echoflow.security.VaultState
import com.kshitijai.echoflow.service.EchoFlowLiveStatus
import com.kshitijai.echoflow.ui.theme.ObsidianColors

@Composable
fun SettingsScreen(
    vault: VaultState,
    liveStatus: EchoFlowLiveStatus,
    onToggleDeleteAudio: (Boolean) -> Unit,
    onAddBlockedPackage: (String) -> Unit,
    onRemoveBlockedPackage: (String) -> Unit,
    onResetBlocklist: () -> Unit
) {
    val context = LocalContext.current
    var newPackageInput by remember { mutableStateOf("") }
    val mediaPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Manifest.permission.READ_MEDIA_IMAGES
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }
    var hasMediaPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, mediaPermission) == PackageManager.PERMISSION_GRANTED
        )
    }
    val mediaPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasMediaPermission = granted
    }
    val effectivePackages = remember(vault.customBlockedPackages, vault.removedDefaultBlockedPackages) {
        SensitivePackageBlocklist.effectiveBlocklist(
            customAdded = vault.customBlockedPackages,
            removedDefaults = vault.removedDefaultBlockedPackages
        ).sorted()
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { Spacer(Modifier.height(4.dp)) }

        // Audio Retention Policy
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
                            text = "Delete Audio Immediately on EchoLog",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Off (default): EchoLog retains server audio for 30 days before auto-prune. On: EchoLog wipes server audio immediately after transcription. Local device audio is ALWAYS wiped after 200 OK ACK.",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Switch(
                        checked = vault.deleteAudioImmediately,
                        onCheckedChange = onToggleDeleteAudio,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = ObsidianColors.Background,
                            checkedTrackColor = ObsidianColors.Amber
                        )
                    )
                }
            }
        }

        // Zero-Accessibility Capture Modes & OxygenOS 16 Readiness
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = ObsidianColors.SurfaceCard),
                border = BorderStroke(1.dp, ObsidianColors.BorderSubtle),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Zero-Accessibility Capture Setup (GPay-Safe)",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = "EchoFlow no longer uses Android Accessibility Service, so Google Pay & Indian UPI apps never flag it. Pick Option 1 for pure hands-free capture, or keep Gemini and use Option 2 anytime.",
                        style = MaterialTheme.typography.bodySmall
                    )

                    ChecklistRow(
                        title = "Option 1 · Default Digital Assistant",
                        subtitle = if (liveStatus.assistantConnected) {
                            "Active — hands-free voice capture + 120 FPS global glow ready!"
                        } else {
                            "Pick EchoFlow + enable \"Use screenshot\" & \"Use text from screen\""
                        },
                        actionLabel = "Open",
                        onAction = {
                            val voiceIntent = Intent(Settings.ACTION_VOICE_INPUT_SETTINGS)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            val fallback = Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            runCatching { context.startActivity(voiceIntent) }
                                .onFailure { runCatching { context.startActivity(fallback) } }
                        }
                    )

                    ChecklistRow(
                        title = "Option 2 · 3-Finger Screenshot + Voice",
                        subtitle = if (hasMediaPermission) {
                            "Granted — swipe 3 fingers & say \"EchoFlow, capture\" (or tap Share → EchoFlow)"
                        } else {
                            "Optional: allows voice grab of fresh 3-finger screenshots while Gemini stays default"
                        },
                        actionLabel = if (hasMediaPermission) null else "Grant",
                        onAction = if (hasMediaPermission) {
                            null
                        } else {
                            { mediaPermissionLauncher.launch(mediaPermission) }
                        }
                    )

                    ChecklistRow(
                        title = "Battery & Background Activity",
                        subtitle = "Set to Allow all background activity · Manage app if unused OFF",
                        actionLabel = "App Info",
                        onAction = {
                            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                data = Uri.fromParts("package", context.packageName, null)
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            context.startActivity(intent)
                        }
                    )

                    ChecklistRow(
                        title = "Quick Settings Tile",
                        subtitle = "Swipe down QS shade → Edit → drag \"EchoFlow Listen\" into active tiles",
                        actionLabel = null,
                        onAction = null
                    )
                }
            }
        }

        // Foreground Package Blocklist Editor
        item {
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
                            text = "Sensitive App Blocklist (${effectivePackages.size})",
                            style = MaterialTheme.typography.titleMedium
                        )
                        TextButton(onClick = onResetBlocklist) {
                            Text("Reset Defaults", color = ObsidianColors.Indigo)
                        }
                    }
                    Text(
                        text = "EchoFlow refuses screen capture with a double-buzz haptic whenever any listed package is in the foreground (in addition to OS FLAG_SECURE).",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = newPackageInput,
                            onValueChange = { newPackageInput = it },
                            placeholder = { Text("com.example.banking") },
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = ObsidianColors.Amber,
                                unfocusedBorderColor = ObsidianColors.BorderSubtle,
                                focusedTextColor = ObsidianColors.TextPrimary,
                                unfocusedTextColor = ObsidianColors.TextPrimary
                            ),
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(8.dp))
                        Button(
                            onClick = {
                                if (newPackageInput.isNotBlank()) {
                                    onAddBlockedPackage(newPackageInput)
                                    newPackageInput = ""
                                }
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = ObsidianColors.Amber,
                                contentColor = ObsidianColors.Background
                            ),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.Default.Add, contentDescription = "Add package")
                        }
                    }
                }
            }
        }

        items(effectivePackages, key = { it }) { pkg ->
            val isSelf = pkg == "com.kshitijai.echoflow"
            Card(
                colors = CardDefaults.cardColors(containerColor = ObsidianColors.SurfaceCard),
                border = BorderStroke(1.dp, ObsidianColors.BorderSubtle),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (isSelf) "$pkg (protected)" else pkg,
                        style = MaterialTheme.typography.bodySmall,
                        color = ObsidianColors.TextPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    if (!isSelf) {
                        IconButton(onClick = { onRemoveBlockedPackage(pkg) }) {
                            Icon(
                                imageVector = Icons.Default.DeleteOutline,
                                contentDescription = "Remove $pkg",
                                tint = ObsidianColors.TextSecondary
                            )
                        }
                    }
                }
            }
        }

        // Kshitij AI Personal Ecosystem Branding Card
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = ObsidianColors.SurfaceCard),
                border = BorderStroke(1.dp, ObsidianColors.AmberDim),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "Kshitij AI · EchoFlow v2.0 (Zero-Accessibility)",
                        style = MaterialTheme.typography.titleMedium,
                        color = ObsidianColors.Amber
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Personal voiceprint-locked sensory companion engineered for Kshitij. Uses Android's official Digital Assistant API (Option 1) + Share/3-Finger fallback (Option 2) with zero Accessibility Service, Tink StrongBox/TEE encryption, and local-first privacy.",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun ChecklistRow(
    title: String,
    subtitle: String,
    actionLabel: String?,
    onAction: (() -> Unit)?
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.bodyMedium)
            Text(text = subtitle, style = MaterialTheme.typography.bodySmall)
        }
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.width(8.dp))
            OutlinedButton(
                onClick = onAction,
                border = BorderStroke(1.dp, ObsidianColors.Amber),
                shape = RoundedCornerShape(10.dp)
            ) {
                Text(actionLabel, color = ObsidianColors.Amber)
            }
        }
    }
}
