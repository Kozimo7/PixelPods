package com.pixelpods.app.bluetooth

import android.content.ComponentName
import android.content.Context
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.pixelpods.app.PixelPodsApp
import com.pixelpods.app.model.PodsAction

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
                tile.state = if (telemetry.listeningMode.aapByte == 0x01.toByte()) {
                    Tile.STATE_INACTIVE
                } else {
                    Tile.STATE_ACTIVE
                }
                tile.label = telemetry.listeningMode.label
                val left = telemetry.leftBattery.clampedLevel?.let { "L $it%" }
                val right = telemetry.rightBattery.clampedLevel?.let { "R $it%" }
                tile.subtitle = listOfNotNull(left, right)
                    .takeIf { it.isNotEmpty() }
                    ?.joinToString(" · ")
                    ?: state.displayDeviceName
            }

            state.preferences.associatedAddress != null -> {
                tile.state = Tile.STATE_INACTIVE
                tile.label = state.displayDeviceName
                tile.subtitle = telemetry.status.label
            }

            else -> {
                tile.state = Tile.STATE_UNAVAILABLE
                tile.label = "PixelPods"
                tile.subtitle = "Select AirPods"
            }
        }
        tile.updateTile()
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
