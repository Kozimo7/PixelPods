package com.pixelpods.app.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import com.pixelpods.app.MainActivity
import com.pixelpods.app.PixelPodsApp
import com.pixelpods.app.model.BatteryReading
import com.pixelpods.app.model.ListeningMode
import com.pixelpods.app.model.PodsAction
import com.pixelpods.app.model.PodsUiState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class PixelPodsWidget : GlanceAppWidget() {

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val repo = (context.applicationContext as PixelPodsApp).repository

        provideContent {
            val state by repo.uiState.collectAsState()
            GlanceTheme {
                WidgetContent(state)
            }
        }
    }

    @Composable
    private fun WidgetContent(state: PodsUiState) {
        val telemetry = state.telemetry
        val caps = telemetry.model.capabilities

        Column(
            modifier = GlanceModifier
                .fillMaxSize()
                .background(GlanceTheme.colors.surface)
                .cornerRadius(24.dp)
                .padding(14.dp),
            verticalAlignment = Alignment.Vertical.CenterVertically,
        ) {
            Row(
                modifier = GlanceModifier
                    .fillMaxWidth()
                    .clickable(actionStartActivity<MainActivity>()),
                verticalAlignment = Alignment.Vertical.CenterVertically,
            ) {
                Text(
                    text = state.displayDeviceName,
                    style = TextStyle(
                        color = GlanceTheme.colors.onSurface,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    modifier = GlanceModifier.defaultWeight(),
                )
                Text(
                    text = telemetry.status.label,
                    style = TextStyle(
                        color = GlanceTheme.colors.primary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                )
            }

            Spacer(modifier = GlanceModifier.height(10.dp))

            Row(
                modifier = GlanceModifier.fillMaxWidth(),
                horizontalAlignment = Alignment.Horizontal.CenterHorizontally,
            ) {
                BatteryPill("Left", telemetry.leftBattery, GlanceModifier.defaultWeight())
                Spacer(modifier = GlanceModifier.width(8.dp))
                BatteryPill("Right", telemetry.rightBattery, GlanceModifier.defaultWeight())
                Spacer(modifier = GlanceModifier.width(8.dp))
                BatteryPill("Case", telemetry.caseBattery, GlanceModifier.defaultWeight())
            }

            Spacer(modifier = GlanceModifier.height(10.dp))

            val modes = buildList {
                add(ListeningMode.OFF to "Off")
                if (caps.supportsTransparency) add(ListeningMode.TRANSPARENCY to "Transp.")
                if (caps.supportsAdaptiveAudio) add(ListeningMode.ADAPTIVE to "Adaptive")
                if (caps.supportsAnc) add(ListeningMode.ANC to "ANC")
            }

            Row(modifier = GlanceModifier.fillMaxWidth()) {
                modes.forEachIndexed { index, (mode, shortLabel) ->
                    val selected = telemetry.listeningMode == mode
                    val bg = if (selected && telemetry.isAapConnected) {
                        GlanceTheme.colors.primaryContainer
                    } else {
                        GlanceTheme.colors.surfaceVariant
                    }
                    val fg = if (selected && telemetry.isAapConnected) {
                        GlanceTheme.colors.onPrimaryContainer
                    } else {
                        GlanceTheme.colors.onSurfaceVariant
                    }
                    Column(
                        modifier = GlanceModifier
                            .defaultWeight()
                            .background(bg)
                            .cornerRadius(14.dp)
                            .padding(vertical = 8.dp)
                            .clickable(
                                actionRunCallback<SetWidgetModeAction>(
                                    actionParametersOf(MODE_BYTE_KEY to mode.aapByte.toInt()),
                                ),
                            ),
                        horizontalAlignment = Alignment.Horizontal.CenterHorizontally,
                    ) {
                        Text(
                            text = shortLabel,
                            style = TextStyle(
                                color = fg,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                            ),
                        )
                    }
                    if (index < modes.lastIndex) {
                        Spacer(modifier = GlanceModifier.width(6.dp))
                    }
                }
            }
        }
    }

    @Composable
    private fun BatteryPill(
        label: String,
        battery: BatteryReading,
        modifier: GlanceModifier,
    ) {
        val pct = battery.clampedLevel?.let { "$it%" } ?: "--"
        val text = if (battery.isCharging) "$pct ⚡" else pct
        Column(
            modifier = modifier
                .background(GlanceTheme.colors.secondaryContainer)
                .cornerRadius(14.dp)
                .padding(vertical = 6.dp, horizontal = 6.dp),
            horizontalAlignment = Alignment.Horizontal.CenterHorizontally,
        ) {
            Text(
                text = text,
                style = TextStyle(
                    color = GlanceTheme.colors.onSecondaryContainer,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                ),
            )
            Text(
                text = label,
                style = TextStyle(
                    color = GlanceTheme.colors.onSurfaceVariant,
                    fontSize = 11.sp,
                ),
            )
        }
    }

    companion object {
        val MODE_BYTE_KEY = ActionParameters.Key<Int>("mode_byte")
        private val updateScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

        fun requestUpdate(context: Context) {
            updateScope.launch {
                runCatching { PixelPodsWidget().updateAll(context.applicationContext) }
            }
        }
    }
}

class SetWidgetModeAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters,
    ) {
        val repo = (context.applicationContext as PixelPodsApp).repository
        val modeByte = parameters[PixelPodsWidget.MODE_BYTE_KEY]?.toByte()
        val mode = modeByte?.let { ListeningMode.fromAapByte(it) }
        if (repo.uiState.value.telemetry.isAapConnected && mode != null) {
            repo.dispatch(PodsAction.SetListeningMode(mode))
        } else if (repo.uiState.value.preferences.associatedAddress != null) {
            repo.dispatch(PodsAction.ConnectAssociated)
        }
        PixelPodsWidget().updateAll(context)
    }
}
