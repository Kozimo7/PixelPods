package com.pixelpods.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import com.pixelpods.app.MainActivity
import com.pixelpods.app.PixelPodsApp
import com.pixelpods.app.R
import com.pixelpods.app.model.BatteryReading
import com.pixelpods.app.model.ConnectionStatus
import com.pixelpods.app.model.ListeningMode
import com.pixelpods.app.model.PodsUiState

object PixelPodsWidget {
    const val ACTION_SET_MODE = "com.pixelpods.app.widget.ACTION_SET_MODE"
    const val EXTRA_MODE_BYTE = "com.pixelpods.app.widget.EXTRA_MODE_BYTE"

    private const val REQUEST_OPEN_APP = 1000
    private const val REQUEST_MODE_BASE = 1010

    fun requestUpdate(context: Context) {
        val appContext = context.applicationContext
        val manager = AppWidgetManager.getInstance(appContext) ?: return
        val ids = manager.getAppWidgetIds(
            ComponentName(appContext, PixelPodsWidgetReceiver::class.java),
        )
        if (ids.isEmpty()) return
        updateWidgets(appContext, manager, ids)
    }

    internal fun updateWidgets(
        context: Context,
        manager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        if (appWidgetIds.isEmpty()) return
        val appContext = context.applicationContext
        val app = appContext as? PixelPodsApp ?: return
        val views = buildRemoteViews(appContext, app.repository.uiState.value)
        runCatching {
            manager.updateAppWidget(appWidgetIds, views)
        }
    }

    private fun buildRemoteViews(context: Context, state: PodsUiState): RemoteViews {
        val telemetry = state.telemetry
        val caps = telemetry.model.capabilities
        val views = RemoteViews(context.packageName, R.layout.widget_pixelpods)

        val openAppIntent = PendingIntent.getActivity(
            context,
            REQUEST_OPEN_APP,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        views.setOnClickPendingIntent(R.id.widget_header, openAppIntent)
        views.setOnClickPendingIntent(R.id.widget_battery_row, openAppIntent)

        views.setTextViewText(R.id.widget_device_name, state.displayDeviceName)
        views.setTextViewText(R.id.widget_status, telemetry.status.label)
        val statusColorRes = when (telemetry.status) {
            ConnectionStatus.CONNECTED_AAP -> R.color.widget_status_connected
            ConnectionStatus.CONNECTING_L2CAP,
            ConnectionStatus.BLE_NEARBY,
            -> R.color.widget_status_active
            ConnectionStatus.ERROR -> R.color.widget_status_error
            ConnectionStatus.DISCONNECTED -> R.color.widget_on_surface_variant
        }
        views.setColor(R.id.widget_status, "setTextColor", statusColorRes)

        bindBattery(
            context = context,
            views = views,
            pillId = R.id.widget_left_pill,
            valueId = R.id.widget_left_value,
            label = context.getString(R.string.widget_label_left),
            battery = telemetry.leftBattery,
        )
        bindBattery(
            context = context,
            views = views,
            pillId = R.id.widget_right_pill,
            valueId = R.id.widget_right_value,
            label = context.getString(R.string.widget_label_right),
            battery = telemetry.rightBattery,
        )
        bindBattery(
            context = context,
            views = views,
            pillId = R.id.widget_case_pill,
            valueId = R.id.widget_case_value,
            label = context.getString(R.string.widget_label_case),
            battery = telemetry.caseBattery,
            extraSpoken = telemetry.caseStatusSpokenLabel.takeIf { it != "Unknown" },
        )

        bindModeButton(
            context = context,
            views = views,
            viewId = R.id.widget_mode_off,
            mode = ListeningMode.OFF,
            visible = true,
            selected = telemetry.isAapConnected && telemetry.listeningMode == ListeningMode.OFF,
        )
        bindModeButton(
            context = context,
            views = views,
            viewId = R.id.widget_mode_transparency,
            mode = ListeningMode.TRANSPARENCY,
            visible = caps.supportsTransparency,
            selected = telemetry.isAapConnected && telemetry.listeningMode == ListeningMode.TRANSPARENCY,
        )
        bindModeButton(
            context = context,
            views = views,
            viewId = R.id.widget_mode_adaptive,
            mode = ListeningMode.ADAPTIVE,
            visible = caps.supportsAdaptiveAudio,
            selected = telemetry.isAapConnected && telemetry.listeningMode == ListeningMode.ADAPTIVE,
        )
        bindModeButton(
            context = context,
            views = views,
            viewId = R.id.widget_mode_anc,
            mode = ListeningMode.ANC,
            visible = caps.supportsAnc,
            selected = telemetry.isAapConnected && telemetry.listeningMode == ListeningMode.ANC,
        )

        return views
    }

    private fun bindBattery(
        context: Context,
        views: RemoteViews,
        pillId: Int,
        valueId: Int,
        label: String,
        battery: BatteryReading,
        extraSpoken: String? = null,
    ) {
        val level = battery.clampedLevel
        val pct = level?.let { "$it%" } ?: context.getString(R.string.widget_battery_unknown)
        val display = if (battery.isCharging) "$pct ⚡" else pct
        views.setTextViewText(valueId, display)

        val valueColorRes = when {
            battery.isLow -> R.color.widget_status_error
            battery.isCharging -> R.color.widget_status_connected
            else -> R.color.widget_pill_value
        }
        views.setColor(valueId, "setTextColor", valueColorRes)

        val baseSpoken = when {
            level == null && battery.isCharging -> "$label charging"
            level == null -> "$label unavailable"
            battery.isCharging -> "$label $level percent, charging"
            else -> "$label $level percent"
        }
        val spoken = if (extraSpoken != null) "$baseSpoken, $extraSpoken" else baseSpoken
        views.setContentDescription(pillId, spoken)
    }

    private fun bindModeButton(
        context: Context,
        views: RemoteViews,
        viewId: Int,
        mode: ListeningMode,
        visible: Boolean,
        selected: Boolean,
    ) {
        if (!visible) {
            views.setViewVisibility(viewId, View.GONE)
            return
        }
        views.setViewVisibility(viewId, View.VISIBLE)
        views.setInt(
            viewId,
            "setBackgroundResource",
            if (selected) R.drawable.bg_widget_mode_selected else R.drawable.bg_widget_mode_unselected,
        )
        views.setColor(
            viewId,
            "setTextColor",
            if (selected) R.color.widget_mode_selected_text else R.color.widget_mode_unselected_text,
        )
        views.setContentDescription(
            viewId,
            if (selected) "${mode.label}, selected" else mode.label,
        )

        val modeIntent = Intent(context, PixelPodsWidgetReceiver::class.java).apply {
            action = ACTION_SET_MODE
            putExtra(EXTRA_MODE_BYTE, mode.aapByte.toInt())
        }
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            REQUEST_MODE_BASE + mode.ordinal,
            modeIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        views.setOnClickPendingIntent(viewId, pendingIntent)
    }
}
