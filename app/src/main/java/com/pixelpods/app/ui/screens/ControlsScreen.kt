package com.pixelpods.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.pixelpods.app.model.CallPressAction
import com.pixelpods.app.model.HoldDuration
import com.pixelpods.app.model.ListeningMode
import com.pixelpods.app.model.PodsAction
import com.pixelpods.app.model.PodsUiState
import com.pixelpods.app.model.PressSpeed
import com.pixelpods.app.ui.icons.PixelPodsIcons

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ControlsScreen(
    uiState: PodsUiState,
    onBack: () -> Unit,
    onAction: (PodsAction) -> Unit,
) {
    val telemetry = uiState.telemetry
    val capabilities = telemetry.model.capabilities
    val navInsets = WindowInsets.navigationBars.asPaddingValues()

    val cycleCandidates = buildList {
        add(ListeningMode.OFF)
        if (capabilities.supportsTransparency) add(ListeningMode.TRANSPARENCY)
        if (capabilities.supportsAdaptiveAudio) add(ListeningMode.ADAPTIVE)
        if (capabilities.supportsAnc) add(ListeningMode.ANC)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = PixelPodsIcons.ArrowBack,
                            contentDescription = "Back",
                        )
                    }
                },
                title = { Text("Controls & Gestures") },
            )
        },
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(
                start = 16.dp,
                top = 12.dp,
                end = 16.dp,
                bottom = 16.dp + navInsets.calculateBottomPadding(),
            ),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item(key = "press_hold_cycle") {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = "Press & Hold Noise Control",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            text = "Select at least 2 modes to cycle when squeezing and holding either AirPod stem.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            cycleCandidates.forEach { mode ->
                                val selected = mode in telemetry.pressHoldModes
                                FilterChip(
                                    selected = selected,
                                    enabled = telemetry.isAapConnected,
                                    onClick = {
                                        val next = if (selected) {
                                            telemetry.pressHoldModes - mode
                                        } else {
                                            telemetry.pressHoldModes + mode
                                        }
                                        if (next.size >= 2) {
                                            onAction(PodsAction.SetPressHoldModes(next))
                                        }
                                    },
                                    label = { Text(mode.label) },
                                )
                            }
                        }
                    }
                }
            }

            if (capabilities.supportsStemSwipeVolume) {
                item(key = "swipe_volume") {
                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                    ) {
                        ListItem(
                            modifier = Modifier
                                .clip(RoundedCornerShape(24.dp))
                                .toggleable(
                                    value = telemetry.swipeVolumeEnabled,
                                    enabled = telemetry.isAapConnected,
                                    role = Role.Switch,
                                    onValueChange = { onAction(PodsAction.SetSwipeVolume(it)) },
                                ),
                            headlineContent = { Text("Volume Swipe") },
                            supportingContent = {
                                Text("Swipe up or down on either stem to adjust media volume")
                            },
                            trailingContent = {
                                Switch(
                                    checked = telemetry.swipeVolumeEnabled,
                                    enabled = telemetry.isAapConnected,
                                    onCheckedChange = null,
                                )
                            },
                            colors = ListItemDefaults.colors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            ),
                        )
                    }
                }
            }

            item(key = "timing") {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            text = "Press Speed",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            PressSpeed.entries.forEach { speed ->
                                FilterChip(
                                    selected = telemetry.pressSpeed == speed,
                                    enabled = telemetry.isAapConnected,
                                    onClick = { onAction(PodsAction.SetPressSpeed(speed)) },
                                    label = { Text(speed.label) },
                                )
                            }
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                        Text(
                            text = "Press & Hold Duration",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            HoldDuration.entries.forEach { duration ->
                                FilterChip(
                                    selected = telemetry.holdDuration == duration,
                                    enabled = telemetry.isAapConnected,
                                    onClick = { onAction(PodsAction.SetHoldDuration(duration)) },
                                    label = { Text(duration.label) },
                                )
                            }
                        }
                    }
                }
            }

            item(key = "call_controls") {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            text = "Call Controls",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            text = "Mute & unmute",
                            style = MaterialTheme.typography.titleSmall,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            CallPressAction.entries.forEach { press ->
                                FilterChip(
                                    selected = telemetry.muteCallAction == press,
                                    enabled = telemetry.isAapConnected,
                                    onClick = {
                                        onAction(
                                            PodsAction.SetCallControls(
                                                muteAction = press,
                                                endAction = press.opposite(),
                                            ),
                                        )
                                    },
                                    label = { Text(press.label) },
                                )
                            }
                        }
                        Text(
                            text = "End call: ${telemetry.endCallAction.label}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}
