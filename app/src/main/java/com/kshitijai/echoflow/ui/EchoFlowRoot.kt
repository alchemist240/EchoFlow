package com.kshitijai.echoflow.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.kshitijai.echoflow.screen.ArcaneSciFiOverlayView
import com.kshitijai.echoflow.screen.OverlayAnimationStyle
import com.kshitijai.echoflow.screen.SciFiCaptureOverlay
import com.kshitijai.echoflow.ui.screens.DashboardScreen
import com.kshitijai.echoflow.ui.screens.EnrollmentScreen
import com.kshitijai.echoflow.ui.screens.PairingScreen
import com.kshitijai.echoflow.ui.screens.SettingsScreen
import com.kshitijai.echoflow.ui.theme.ObsidianColors

private enum class EchoFlowTab(
    val route: String,
    val label: String,
    val icon: ImageVector
) {
    DASHBOARD("dashboard", "Home", Icons.Default.Home),
    ENROLLMENT("enrollment", "Voiceprint", Icons.Default.GraphicEq),
    PAIRING("pairing", "Pairing", Icons.Default.QrCodeScanner),
    SETTINGS("settings", "Security", Icons.Default.Shield)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EchoFlowRoot(
    onRelock: () -> Unit,
    onMinimizeForCapture: () -> Unit = {},
    viewModel: EchoFlowViewModel = viewModel()
) {
    val navController = rememberNavController()
    val backStack by navController.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route ?: EchoFlowTab.DASHBOARD.route

    val vault by viewModel.vaultState.collectAsStateWithLifecycle()
    val liveStatus by viewModel.liveStatus.collectAsStateWithLifecycle()
    val recentCaptures by viewModel.recentCaptures.collectAsStateWithLifecycle()
    val pendingCount by viewModel.pendingCount.collectAsStateWithLifecycle()
    val enrollmentUi by viewModel.enrollmentUi.collectAsStateWithLifecycle()
    val isCapturingVoice by viewModel.isCapturingVoice.collectAsStateWithLifecycle()
    val liveVoiceRms by viewModel.liveVoiceRms.collectAsStateWithLifecycle()
    val pairingUi by viewModel.pairingUi.collectAsStateWithLifecycle()
    val delayedCountdown by viewModel.delayedCaptureCountdown.collectAsStateWithLifecycle()
    val inAppPreviewEvent by viewModel.inAppPreviewEvent.collectAsStateWithLifecycle()

    androidx.compose.runtime.LaunchedEffect(currentRoute) {
        viewModel.refreshAssistantStatus()
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            containerColor = ObsidianColors.Background,
            topBar = {
                TopAppBar(
                    title = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(
                                        Brush.linearGradient(
                                            listOf(ObsidianColors.Amber, ObsidianColors.Indigo)
                                        )
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "KA",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = ObsidianColors.Background
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                            Column {
                                Text(
                                    text = "EchoFlow",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = ObsidianColors.TextPrimary
                                )
                                Text(
                                    text = "Kshitij AI · Personal Companion",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = ObsidianColors.Amber
                                )
                            }
                        }
                    },
                    actions = {
                        IconButton(onClick = onRelock) {
                            Icon(
                                imageVector = Icons.Default.Lock,
                                contentDescription = "Lock Vault",
                                tint = ObsidianColors.TextSecondary
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = ObsidianColors.Background
                    )
                )
            },
            bottomBar = {
                NavigationBar(
                    containerColor = ObsidianColors.SurfaceCard
                ) {
                    EchoFlowTab.entries.forEach { tab ->
                        val selected = currentRoute == tab.route
                        NavigationBarItem(
                            selected = selected,
                            onClick = {
                                if (!selected) {
                                    navController.navigate(tab.route) {
                                        popUpTo(EchoFlowTab.DASHBOARD.route) { saveState = true }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                }
                            },
                            icon = {
                                Icon(imageVector = tab.icon, contentDescription = tab.label)
                            },
                            label = { Text(tab.label) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = ObsidianColors.Amber,
                                selectedTextColor = ObsidianColors.Amber,
                                indicatorColor = ObsidianColors.AmberDim,
                                unselectedIconColor = ObsidianColors.TextSecondary,
                                unselectedTextColor = ObsidianColors.TextSecondary
                            )
                        )
                    }
                }
            }
        ) { innerPadding ->
            NavHost(
                navController = navController,
                startDestination = EchoFlowTab.DASHBOARD.route,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                composable(EchoFlowTab.DASHBOARD.route) {
                    DashboardScreen(
                        vault = vault,
                        liveStatus = liveStatus,
                        recentCaptures = recentCaptures,
                        pendingCount = pendingCount,
                        delayedCountdown = delayedCountdown,
                        onToggleListening = viewModel::toggleListening,
                        onToggleManualRecording = viewModel::toggleManualRecording,
                        onTestScreenCapture = {
                            if (liveStatus.assistantConnected) {
                                onMinimizeForCapture()
                            }
                            viewModel.triggerDelayedScreenCapture(2)
                        },
                        onPreviewSciFiGlow = viewModel::previewSciFiCaptureGlow,
                        onPreviewRecordingGlow = viewModel::previewRecordingGlow,
                        onRetrySync = viewModel::retryAndSyncQueue,
                        onDeleteCapture = viewModel::deleteCaptureRecord,
                        onClearAllCaptures = viewModel::clearAllCaptureHistory,
                        onNavigateToEnrollment = { navController.navigate(EchoFlowTab.ENROLLMENT.route) },
                        onNavigateToPairing = { navController.navigate(EchoFlowTab.PAIRING.route) }
                    )
                }
                composable(EchoFlowTab.ENROLLMENT.route) {
                    EnrollmentScreen(
                        vault = vault,
                        uiState = enrollmentUi,
                        isCapturing = isCapturingVoice,
                        liveRms = liveVoiceRms,
                        onRecordSample = viewModel::recordEnrollmentSample,
                        onSaveVoiceprint = viewModel::saveEnrolledVoiceprint,
                        onClearPending = viewModel::clearPendingSamples,
                        onClearSaved = viewModel::clearSavedVoiceprint,
                        onThresholdChange = viewModel::updateVoiceThreshold,
                        onTestVoice = viewModel::testMyVoice,
                        onAddCustomPhrase = viewModel::addCustomVoicePhrase,
                        onRemoveCustomPhrase = viewModel::removeCustomVoicePhrase
                    )
                }
                composable(EchoFlowTab.PAIRING.route) {
                    PairingScreen(
                        vault = vault,
                        uiState = pairingUi,
                        parseQr = viewModel::parsePairingQr,
                        onSavePairing = viewModel::savePairing,
                        onTestConnection = viewModel::testEchoLogConnection,
                        onClearPairing = viewModel::clearPairing
                    )
                }
                composable(EchoFlowTab.SETTINGS.route) {
                    SettingsScreen(
                        vault = vault,
                        liveStatus = liveStatus,
                        onToggleDeleteAudio = viewModel::setDeleteAudioImmediately,
                        onAddBlockedPackage = viewModel::addBlockedPackage,
                        onRemoveBlockedPackage = viewModel::removeBlockedPackage,
                        onResetBlocklist = viewModel::resetBlocklistToDefaults
                    )
                }
            }
        }

        inAppPreviewEvent?.let { (triggerKey, style) ->
            InAppSciFiPreviewOverlay(triggerKey = triggerKey, style = style)
        }
    }
}

@Composable
private fun InAppSciFiPreviewOverlay(triggerKey: Long, style: OverlayAnimationStyle) {
    var visible by remember(triggerKey) { mutableStateOf(true) }
    if (!visible) return

    val durationMs = if (style == OverlayAnimationStyle.SCREEN_CAPTURED) {
        SciFiCaptureOverlay.SCREEN_CAPTURE_DURATION_MS
    } else {
        SciFiCaptureOverlay.RECORDING_DURATION_MS
    }

    val (eyebrow, title, subtitle) = when (style) {
        OverlayAnimationStyle.SCREEN_CAPTURED -> Triple(
            "✦  KSHITIJ AI  ✦",
            "SCREEN CAPTURED",
            "Saved in Gallery · Syncing to EchoLog"
        )
        OverlayAnimationStyle.RECORDING_STARTED -> Triple(
            "●  KSHITIJ AI · MIC LIVE",
            "RECORDING STARTED",
            "Say \"EchoFlow, stop\" when done"
        )
        OverlayAnimationStyle.RECORDING_STOPPED -> Triple(
            "✦  KSHITIJ AI  ✦",
            "RECORDING SAVED",
            "Audio Clip · Syncing to EchoLog"
        )
        OverlayAnimationStyle.BLOCKED_GUARDRAIL -> Triple(
            "KSHITIJ AI · GUARDRAIL",
            "CAPTURE BLOCKED",
            "Protected App · Zero Image Saved"
        )
    }

    // Native View ValueAnimator runs at locked 120 FPS with ZERO Compose recomposition overhead
    key(triggerKey) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                ArcaneSciFiOverlayView(
                    context = ctx,
                    style = style,
                    eyebrowText = eyebrow,
                    titleText = title,
                    subtitleText = subtitle
                ).apply {
                    startSelfAnimation(durationMs) {
                        visible = false
                    }
                }
            }
        )
    }
}

