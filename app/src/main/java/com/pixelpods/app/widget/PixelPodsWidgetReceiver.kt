package com.pixelpods.app.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import com.pixelpods.app.PixelPodsApp
import com.pixelpods.app.bluetooth.PixelPodsService
import com.pixelpods.app.model.ListeningMode
import com.pixelpods.app.model.PodsAction

class PixelPodsWidgetReceiver : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        PixelPodsWidget.updateWidgets(context, appWidgetManager, appWidgetIds)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action != PixelPodsWidget.ACTION_SET_MODE) return

        val app = context.applicationContext as? PixelPodsApp ?: return
        val repo = app.repository
        val state = repo.uiState.value
        val rawMode = intent.getIntExtra(PixelPodsWidget.EXTRA_MODE_BYTE, -1)
        val mode = if (rawMode in 0..0xFF) ListeningMode.fromAapByte(rawMode.toByte()) else null

        if (state.telemetry.isAapConnected && mode != null) {
            repo.dispatch(PodsAction.SetListeningMode(mode))
        } else if (state.preferences.associatedAddress != null) {
            PixelPodsService.startIfPermitted(context)
            repo.dispatch(PodsAction.ConnectAssociated)
        }
        PixelPodsWidget.requestUpdate(context)
    }
}
