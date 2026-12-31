package com.kshitijai.echoflow.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.common.InputImage
import com.kshitijai.echoflow.data.api.PairingQrPayload
import com.kshitijai.echoflow.security.VaultState
import com.kshitijai.echoflow.ui.PairingUiState
import com.kshitijai.echoflow.ui.theme.ObsidianColors
import java.util.concurrent.Executors

@Composable
fun PairingScreen(
    vault: VaultState,
    uiState: PairingUiState,
    parseQr: (String) -> PairingQrPayload?,
    onSavePairing: (baseUrl: String, token: String, deviceName: String, scopes: List<String>) -> Unit,
    onTestConnection: (baseUrl: String, token: String) -> Unit,
    onClearPairing: () -> Unit
) {
    val context = LocalContext.current
    var baseUrl by remember { mutableStateOf(vault.baseUrl) }
    var bearerToken by remember { mutableStateOf(vault.bearerToken) }
    var deviceName by remember { mutableStateOf(vault.deviceName.ifBlank { android.os.Build.MODEL ?: "OnePlus Nord 6" }) }
    var showToken by remember { mutableStateOf(false) }
    var scannerActive by remember { mutableStateOf(false) }

    LaunchedEffect(vault.baseUrl, vault.bearerToken, vault.deviceName) {
        if (baseUrl.isBlank() || baseUrl == VaultState.DEFAULT_BASE_URL) {
            baseUrl = vault.baseUrl
        }
        if (bearerToken.isBlank() && vault.bearerToken.isNotBlank()) {
            bearerToken = vault.bearerToken
        }
        if (vault.deviceName.isNotBlank()) {
            deviceName = vault.deviceName
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) scannerActive = true
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // QR Scanner Card
        Card(
            colors = CardDefaults.cardColors(containerColor = ObsidianColors.SurfaceCard),
            border = BorderStroke(1.dp, ObsidianColors.BorderSubtle),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "Scan EchoLog Pairing QR",
                    style = MaterialTheme.typography.titleMedium
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "In EchoLog PWA → Settings → EchoFlow Companion Devices, generate a scoped write-only token and scan the QR code.",
                    style = MaterialTheme.typography.bodySmall
                )
                Spacer(Modifier.height(12.dp))

                if (scannerActive) {
                    QrScannerCameraView(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(230.dp)
                            .clip(RoundedCornerShape(12.dp)),
                        onQrDetected = { raw ->
                            val parsed = parseQr(raw)
                            if (parsed != null) {
                                scannerActive = false
                                baseUrl = parsed.baseUrl
                                bearerToken = parsed.token
                                if (parsed.deviceName.isNotBlank()) deviceName = parsed.deviceName
                                onSavePairing(
                                    parsed.baseUrl,
                                    parsed.token,
                                    parsed.deviceName.ifBlank { deviceName },
                                    parsed.scopes.ifEmpty { listOf("captures:audio", "captures:screen") }
                                )
                            }
                        }
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = { scannerActive = false },
                        modifier = Modifier.fillMaxWidth(),
                        border = BorderStroke(1.dp, ObsidianColors.BorderSubtle)
                    ) {
                        Text("Close Camera", color = ObsidianColors.TextPrimary)
                    }
                } else {
                    Button(
                        onClick = {
                            val hasCam = ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.CAMERA
                            ) == PackageManager.PERMISSION_GRANTED
                            if (hasCam) scannerActive = true else cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                        },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ObsidianColors.Amber,
                            contentColor = ObsidianColors.Background
                        ),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Default.QrCodeScanner, contentDescription = null)
                        Spacer(Modifier.padding(horizontal = 4.dp))
                        Text("Open QR Scanner")
                    }
                }
            }
        }

        // Manual Entry Card
        Card(
            colors = CardDefaults.cardColors(containerColor = ObsidianColors.SurfaceCard),
            border = BorderStroke(1.dp, ObsidianColors.BorderSubtle),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "Manual Pairing & Connection Check",
                    style = MaterialTheme.typography.titleMedium
                )
                Spacer(Modifier.height(12.dp))

                val fieldColors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = ObsidianColors.Amber,
                    unfocusedBorderColor = ObsidianColors.BorderSubtle,
                    focusedTextColor = ObsidianColors.TextPrimary,
                    unfocusedTextColor = ObsidianColors.TextPrimary
                )

                OutlinedTextField(
                    value = baseUrl,
                    onValueChange = { baseUrl = it },
                    label = { Text("EchoLog Base URL") },
                    singleLine = true,
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(Modifier.height(10.dp))

                OutlinedTextField(
                    value = bearerToken,
                    onValueChange = { bearerToken = it },
                    label = { Text("Scoped Bearer Token (ef_live_...)") },
                    singleLine = true,
                    visualTransformation = if (showToken) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showToken = !showToken }) {
                            Icon(
                                imageVector = if (showToken) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                contentDescription = "Toggle token visibility"
                            )
                        }
                    },
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(Modifier.height(10.dp))

                OutlinedTextField(
                    value = deviceName,
                    onValueChange = { deviceName = it },
                    label = { Text("Device Label") },
                    singleLine = true,
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth()
                )

                if (vault.scopes.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "Scopes: ${vault.scopes.joinToString(", ")}",
                        style = MaterialTheme.typography.bodySmall,
                        color = ObsidianColors.Emerald
                    )
                }

                uiState.testMessage?.let { msg ->
                    Spacer(Modifier.height(10.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(
                                when (uiState.testSuccess) {
                                    true -> ObsidianColors.EmeraldDim
                                    false -> ObsidianColors.RoseDim
                                    null -> ObsidianColors.SurfaceElevated
                                }
                            )
                            .padding(10.dp)
                    ) {
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.bodySmall,
                            color = when (uiState.testSuccess) {
                                true -> ObsidianColors.Emerald
                                false -> ObsidianColors.Rose
                                null -> ObsidianColors.TextPrimary
                            }
                        )
                    }
                }

                Spacer(Modifier.height(14.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = {
                            onSavePairing(
                                baseUrl,
                                bearerToken,
                                deviceName,
                                listOf("captures:audio", "captures:screen")
                            )
                        },
                        enabled = baseUrl.isNotBlank() && bearerToken.isNotBlank(),
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ObsidianColors.Indigo,
                            contentColor = Color.White
                        ),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Save Encrypted")
                    }

                    OutlinedButton(
                        onClick = { onTestConnection(baseUrl, bearerToken) },
                        enabled = !uiState.isTesting && baseUrl.isNotBlank() && bearerToken.isNotBlank(),
                        modifier = Modifier.weight(1f),
                        border = BorderStroke(1.dp, ObsidianColors.Amber),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(
                            text = if (uiState.isTesting) "Testing..." else "Test Connection",
                            color = ObsidianColors.Amber
                        )
                    }
                }

                if (vault.isPaired) {
                    Spacer(Modifier.height(6.dp))
                    TextButton(
                        onClick = {
                            bearerToken = ""
                            onClearPairing()
                        }
                    ) {
                        Text("Unpair & Wipe Token", color = ObsidianColors.Rose)
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))
    }
}

@OptIn(ExperimentalGetImage::class)
@Composable
private fun QrScannerCameraView(
    modifier: Modifier = Modifier,
    onQrDetected: (String) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val executor = remember { Executors.newSingleThreadExecutor() }
    val scanner = remember { BarcodeScanning.getClient() }
    var handled by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { scanner.close() }
            executor.shutdown()
        }
    }

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                val previewView = PreviewView(ctx)
                val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)
                cameraProviderFuture.addListener({
                    val cameraProvider = cameraProviderFuture.get()
                    val preview = Preview.Builder().build().also {
                        it.surfaceProvider = previewView.surfaceProvider
                    }
                    val analysis = ImageAnalysis.Builder()
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build()

                    analysis.setAnalyzer(executor) { imageProxy ->
                        val mediaImage = imageProxy.image
                        if (mediaImage == null || handled) {
                            imageProxy.close()
                            return@setAnalyzer
                        }
                        val inputImage = InputImage.fromMediaImage(
                            mediaImage,
                            imageProxy.imageInfo.rotationDegrees
                        )
                        scanner.process(inputImage)
                            .addOnSuccessListener { barcodes ->
                                val value = barcodes.firstOrNull { !it.rawValue.isNullOrBlank() }?.rawValue
                                if (value != null && !handled) {
                                    handled = true
                                    onQrDetected(value)
                                }
                            }
                            .addOnCompleteListener {
                                imageProxy.close()
                            }
                    }

                    runCatching {
                        cameraProvider.unbindAll()
                        cameraProvider.bindToLifecycle(
                            lifecycleOwner,
                            CameraSelector.DEFAULT_BACK_CAMERA,
                            preview,
                            analysis
                        )
                    }
                }, ContextCompat.getMainExecutor(ctx))
                previewView
            }
        )
    }
}
