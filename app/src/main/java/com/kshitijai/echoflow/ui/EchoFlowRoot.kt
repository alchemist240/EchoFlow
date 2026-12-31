package com.kshitijai.echoflow.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.kshitijai.echoflow.ui.screens.DashboardScreen
import com.kshitijai.echoflow.ui.screens.EnrollmentScreen
import com.kshitijai.echoflow.ui.screens.PairingScreen
import com.kshitijai.echoflow.ui.screens.SettingsScreen
import com.kshitijai.echoflow.ui.theme.ObsidianColors
import kotlin.math.pow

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
    val inAppPreviewTrigger by viewModel.inAppPreviewTrigger.collectAsStateWithLifecycle()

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
                            onMinimizeForCapture()
                            viewModel.triggerDelayedScreenCapture(2)
                        },
                        onPreviewSciFiGlow = viewModel::previewSciFiCaptureGlow,
                        onRetrySync = viewModel::retryAndSyncQueue,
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
                        onTestVoice = viewModel::testMyVoice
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

        if (inAppPreviewTrigger > 0L) {
            InAppSciFiPreviewOverlay(triggerKey = inAppPreviewTrigger)
        }
    }
}

@Composable
private fun InAppSciFiPreviewOverlay(triggerKey: Long) {
    val progress = remember { Animatable(0f) }
    var visible by remember { mutableStateOf(false) }

    LaunchedEffect(triggerKey) {
        visible = true
        progress.snapTo(0f)
        progress.animateTo(1f, animationSpec = tween(durationMillis = 1480, easing = LinearEasing))
        visible = false
    }

    if (!visible) return

    val t = progress.value
    val implodeRaw = ((t - 0.32f) / 0.40f).coerceIn(0f, 1f)
    val implode = if (implodeRaw < 0.5f) {
        4f * implodeRaw * implodeRaw * implodeRaw
    } else {
        1f - (-2f * implodeRaw + 2f).pow(3) / 2f
    }
    val gradientColors = listOf(
        ObsidianColors.Amber,
        ObsidianColors.Indigo,
        Color(0xFF38BDF8),
        Color(0xFFA855F7),
        ObsidianColors.Amber
    )

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val cx = w * 0.5f
            val cy = h * 0.5f
            val brush = Brush.sweepGradient(colors = gradientColors, center = Offset(cx, cy))

            if (t <= 0.76f) {
                val alpha = (t / 0.12f).coerceIn(0f, 1f) *
                    (if (t > 0.64f) (1f - (t - 0.64f) / 0.12f).coerceIn(0f, 1f) else 1f)
                val targetHalf = 18.dp.toPx()
                val insetX = 4.dp.toPx() + (cx - targetHalf - 4.dp.toPx()) * implode
                val insetY = 4.dp.toPx() + (cy - targetHalf - 4.dp.toPx()) * implode
                val corner = (36.dp.toPx() + (targetHalf - 36.dp.toPx()) * implode)

                drawRoundRect(
                    brush = brush,
                    topLeft = Offset(insetX, insetY),
                    size = Size(w - insetX * 2f, h - insetY * 2f),
                    cornerRadius = CornerRadius(corner, corner),
                    style = Stroke(width = 18.dp.toPx()),
                    alpha = alpha * 0.45f
                )
                drawRoundRect(
                    brush = brush,
                    topLeft = Offset(insetX, insetY),
                    size = Size(w - insetX * 2f, h - insetY * 2f),
                    cornerRadius = CornerRadius(corner, corner),
                    style = Stroke(width = 4.dp.toPx()),
                    alpha = alpha
                )
            }

            if (t >= 0.56f) {
                val coreT = ((t - 0.56f) / 0.44f).coerceIn(0f, 1f)
                if (coreT < 0.55f) {
                    val waveT = 1f - (1f - (coreT / 0.55f)).pow(4)
                    drawCircle(
                        brush = brush,
                        radius = 16.dp.toPx() + 104.dp.toPx() * waveT,
                        center = Offset(cx, cy),
                        style = Stroke(width = 4.dp.toPx()),
                        alpha = (1f - waveT) * 0.85f
                    )
                }
            }
        }

        if (t >= 0.58f) {
            val coreT = ((t - 0.58f) / 0.42f).coerceIn(0f, 1f)
            val pillAlpha = (coreT / 0.16f).coerceIn(0f, 1f) *
                (if (coreT > 0.72f) (1f - (coreT - 0.72f) / 0.28f).coerceIn(0f, 1f) else 1f)
            Column(
                modifier = Modifier
                    .clip(RoundedCornerShape(18.dp))
                    .background(ObsidianColors.Background.copy(alpha = 0.92f * pillAlpha))
                    .border(
                        width = 1.5.dp,
                        brush = Brush.horizontalGradient(listOf(ObsidianColors.Amber, ObsidianColors.Indigo)),
                        shape = RoundedCornerShape(18.dp)
                    )
                    .padding(horizontal = 24.dp, vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = "CAPTURED · KSHITIJ AI",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = ObsidianColors.TextPrimary.copy(alpha = pillAlpha)
                )
                Text(
                    text = "SYNCING TO ECHOLOG",
                    style = MaterialTheme.typography.bodySmall,
                    color = ObsidianColors.Amber.copy(alpha = pillAlpha)
                )
            }
        }
    }
}

