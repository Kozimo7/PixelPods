package com.pixelpods.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pixelpods.app.model.FindBudsTarget
import com.pixelpods.app.model.MicMode
import com.pixelpods.app.model.PodsAction
import com.pixelpods.app.model.PodsUiState
import com.pixelpods.app.protocol.AapPackets
import com.pixelpods.app.ui.icons.PixelPodsIcons
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AudioDeviceScreen(
    uiState: PodsUiState,
    onBack: () -> Unit,
    onAction: (PodsAction) -> Unit,
) {
    val telemetry = uiState.telemetry
    val prefs = uiState.preferences
    val capabilities = telemetry.model.capabilities
    val snackbarHostState = remember { SnackbarHostState() }
    var showRenameDialog by remember { mutableStateOf(false) }

    LaunchedEffect(telemetry.findSoundNotice) {
        val notice = telemetry.findSoundNotice ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(notice)
        onAction(PodsAction.DismissFindSoundNotice)
    }

    val navInsets = WindowInsets.navigationBars.asPaddingValues()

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
                title = { Text("Audio & Device") },
            )
        },
        snackbarHost = {
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier.navigationBarsPadding(),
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
            item(key = "microphone") {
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
                            text = "Microphone",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            MicMode.entries.forEach { mic ->
                                FilterChip(
                                    selected = telemetry.micMode == mic,
                                    enabled = telemetry.isAapConnected,
                                    onClick = { onAction(PodsAction.SetMicMode(mic)) },
                                    label = { Text(mic.label) },
                                )
                            }
                        }
                    }
                }
            }

            item(key = "tone_volume") {
                var sliderPos by remember(telemetry.toneVolume) {
                    mutableFloatStateOf(telemetry.toneVolume.toFloat())
                }
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Tone Volume",
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Text(
                                text = "${sliderPos.roundToInt()}%",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        Slider(
                            value = sliderPos,
                            onValueChange = { sliderPos = it },
                            onValueChangeFinished = {
                                onAction(PodsAction.SetToneVolume(sliderPos.roundToInt()))
                            },
                            valueRange = AapPackets.MIN_TONE_VOLUME.toFloat()..100f,
                            enabled = telemetry.isAapConnected,
                        )
                    }
                }
            }

            item(key = "case_and_alerts") {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                ) {
                    Column {
                        if (capabilities.supportsCaseSounds) {
                            ListItem(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                                    .toggleable(
                                        value = telemetry.caseSoundsEnabled,
                                        enabled = telemetry.isAapConnected,
                                        role = Role.Switch,
                                        onValueChange = { onAction(PodsAction.SetCaseSounds(it)) },
                                    ),
                                headlineContent = { Text("Charging Case Sounds") },
                                supportingContent = {
                                    Text("Play chimes for charging, low battery, and pairing")
                                },
                                trailingContent = {
                                    Switch(
                                        checked = telemetry.caseSoundsEnabled,
                                        enabled = telemetry.isAapConnected,
                                        onCheckedChange = null,
                                    )
                                },
                                colors = ListItemDefaults.colors(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                ),
                            )
                            HorizontalDivider(
                                modifier = Modifier.padding(horizontal = 16.dp),
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                            )
                        }
                        ListItem(
                            modifier = Modifier
                                .clip(RoundedCornerShape(bottomStart = 24.dp, bottomEnd = 24.dp))
                                .toggleable(
                                    value = prefs.lowBatteryAlertsEnabled,
                                    role = Role.Switch,
                                    onValueChange = { onAction(PodsAction.SetLowBatteryAlerts(it)) },
                                ),
                            headlineContent = { Text("Low-Battery Alerts") },
                            supportingContent = {
                                Text("Notify once when a bud or case drops to 15%")
                            },
                            trailingContent = {
                                Switch(
                                    checked = prefs.lowBatteryAlertsEnabled,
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

            item(key = "find_buds") {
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
                            text = "Play Sound (Find Buds)",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            text = "In-ear buds are automatically protected from chime playback.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            FindBudsTarget.entries.forEach { target ->
                                val isActive = telemetry.activeFindSoundTarget == target
                                FilledTonalButton(
                                    onClick = {
                                        if (isActive) {
                                            onAction(PodsAction.StopFindSound)
                                        } else {
                                            onAction(PodsAction.PlayFindSound(target))
                                        }
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                ) {
                                    Text(
                                        text = if (isActive) "Stop" else target.label,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item(key = "rename") {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                ) {
                    ListItem(
                        modifier = Modifier
                            .clip(RoundedCornerShape(24.dp))
                            .clickable(enabled = telemetry.isAapConnected) {
                                showRenameDialog = true
                            },
                        leadingContent = {
                            Icon(
                                imageVector = PixelPodsIcons.Edit,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        },
                        headlineContent = { Text("Rename AirPods") },
                        supportingContent = { Text(uiState.displayDeviceName) },
                        trailingContent = {
                            Icon(
                                imageVector = PixelPodsIcons.ChevronRight,
                                contentDescription = null,
                            )
                        },
                        colors = ListItemDefaults.colors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        ),
                    )
                }
            }
        }
    }

    if (showRenameDialog) {
        RenameAirPodsDialog(
            currentName = uiState.displayDeviceName,
            onConfirm = { nextName ->
                onAction(PodsAction.RenameAirPods(nextName))
                showRenameDialog = false
            },
            onDismiss = { showRenameDialog = false },
        )
    }
}

@Composable
private fun RenameAirPodsDialog(
    currentName: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var draft by remember(currentName) { mutableStateOf(currentName) }
    val valid = draft.trim().isNotEmpty() &&
        draft.trim().encodeToByteArray().size <= AapPackets.MAX_RENAME_UTF8_BYTES

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Rename AirPods") },
        text = {
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it },
                label = { Text("Device name (max 32 bytes)") },
                singleLine = true,
                isError = !valid,
            )
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(draft) },
                enabled = valid,
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}
