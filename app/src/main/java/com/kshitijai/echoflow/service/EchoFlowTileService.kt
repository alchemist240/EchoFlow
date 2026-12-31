package com.kshitijai.echoflow.service

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.core.content.ContextCompat
import com.kshitijai.echoflow.MainActivity

/**
 * Native Android Quick Settings Tile ("EchoFlow Listen").
 * Starts/stops EchoFlowListeningService via an explicit user gesture (100% compliant with Android 14/15/16 FGS rules).
 */
class EchoFlowTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        syncTileState()
    }

    override fun onClick() {
        super.onClick()
        val live = EchoFlowRuntimeState.status.value
        if (live.isListening) {
            EchoFlowListeningService.stopListening(this)
            updateTile(active = false, subtitle = "Paused")
            return
        }

        val hasMicPermission = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        if (!hasMicPermission) {
            val intent = Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val pending = android.app.PendingIntent.getActivity(
                    this,
                    0,
                    intent,
                    android.app.PendingIntent.FLAG_IMMUTABLE
                )
                startActivityAndCollapse(pending)
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(intent)
            }
            return
        }

        EchoFlowListeningService.startListening(this)
        updateTile(active = true, subtitle = "Voiceprint-gated")
    }

    private fun syncTileState() {
        val status = EchoFlowRuntimeState.status.value
        val subtitle = when {
            status.isRecordingAudio -> "Recording (${status.recordingDurationSeconds}s)"
            status.isMicSilenced -> "Mic switch OFF"
            status.isListening -> "Voiceprint-gated"
            else -> "Off"
        }
        updateTile(active = status.isListening, subtitle = subtitle)
    }

    private fun updateTile(active: Boolean, subtitle: String) {
        val tile = qsTile ?: return
        tile.label = "EchoFlow Listen"
        tile.state = if (active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = subtitle
        }
        tile.updateTile()
    }
}
