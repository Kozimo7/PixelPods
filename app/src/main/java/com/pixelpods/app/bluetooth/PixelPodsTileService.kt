package com.pixelpods.app.bluetooth

import android.content.ComponentName
import android.content.Context
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.pixelpods.app.PixelPodsApp
import com.pixelpods.app.model.ConnectionStatus
import com.pixelpods.app.model.ListeningMode
import com.pixelpods.app.model.PodsAction
import com.pixelpods.app.model.PodsTelemetry

class PixelPodsTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        syncTile()
    }

    override fun onClick() {
        super.onClick()
        val repo = (application as PixelPodsApp).repository
        val state = repo.uiState.value
        val telemetry = state.telemetry

        if (telemetry.isAapConnected) {
            repo.dispatch(PodsAction.CycleListeningMode)
        } else if (state.preferences.associatedAddress != null) {
            PixelPodsService.startIfPermitted(applicationContext)
            repo.dispatch(PodsAction.ConnectAssociated)
        }
        syncTile()
    }

    private fun syncTile() {
        val tile = qsTile ?: return
        val repo = (application as PixelPodsApp).repository
        val state = repo.uiState.value
        val telemetry = state.telemetry

        when {
            telemetry.isAapConnected -> {
                tile.state = if (telemetry.listeningMode == ListeningMode.OFF) {
                    Tile.STATE_INACTIVE
                } else {
                    Tile.STATE_ACTIVE
                }
                tile.label = telemetry.listeningMode.label
                tile.subtitle = formatBatterySubtitle(telemetry) ?: state.displayDeviceName
            }

            state.preferences.associatedAddress != null -> {
                tile.state = Tile.STATE_INACTIVE
                tile.label = state.displayDeviceName
                tile.subtitle = if (telemetry.status == ConnectionStatus.CONNECTING_L2CAP) {
                    telemetry.status.label
                } else {
                    formatBatterySubtitle(telemetry) ?: telemetry.status.label
                }
            }

            else -> {
                tile.state = Tile.STATE_UNAVAILABLE
                tile.label = "PixelPods"
                tile.subtitle = "Select AirPods"
            }
        }
        tile.updateTile()
    }

    private fun formatBatterySubtitle(telemetry: PodsTelemetry): String? {
        val left = telemetry.leftBattery.clampedLevel?.let { "L $it%" }
        val right = telemetry.rightBattery.clampedLevel?.let { "R $it%" }
        val casePct = telemetry.caseBattery.clampedLevel?.let { "C $it%" }
        val parts = listOfNotNull(
            left,
            right,
            casePct.takeIf { left == null || right == null },
        )
        return parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
    }

    companion object {
        fun requestUpdate(context: Context) {
            runCatching {
                requestListeningState(
                    context,
                    ComponentName(context, PixelPodsTileService::class.java),
                )
            }
        }
    }
}
