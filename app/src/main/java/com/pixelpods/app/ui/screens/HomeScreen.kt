package com.pixelpods.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.pixelpods.app.model.ConnectionStatus
import com.pixelpods.app.model.ListeningMode
import com.pixelpods.app.model.PodsState
import com.pixelpods.app.ui.components.ListeningModeBar
import com.pixelpods.app.ui.components.PodsHeroSection
import com.pixelpods.app.ui.icons.PixelPodsIcons
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    state: PodsState,
    onRequestPermissions: () -> Unit,
    onConnectNow: () -> Unit,
    onSelectListeningMode: (ListeningMode) -> Unit,
    onAdaptiveNoiseLevelChange: (Int) -> Unit,
    onOneBudAncChange: (Boolean) -> Unit,
    onConversationAwarenessChange: (Boolean) -> Unit,
    onAutoPauseChange: (Boolean) -> Unit,
    onAutoResumeGraceChange: (Int) -> Unit,
    onAutoConnectLidChange: (Boolean) -> Unit,
    onOpenProtocolLab: () -> Unit,
) {
    var showAutomationSheet by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = state.displayDeviceName,
                            style = MaterialTheme.typography.titleLarge,
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = state.status.label,
                                style = MaterialTheme.typography.labelMedium,
                                color = statusColor(state.status),
                            )
                            state.detectedBleModelHex?.let { hex ->
                                Text(
                                    text = "· $hex",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                },
                actions = {
                    IconButton(onClick = onOpenProtocolLab) {
                        Icon(
                            imageVector = PixelPodsIcons.Terminal,
                            contentDescription = "Open Protocol Lab",
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
            )
        },
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .windowInsetsPadding(WindowInsets.navigationBars),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (!state.hasBluetoothPermissions || state.associatedAddress == null) {
                item(key = "setup_banner") {
                    SetupBanner(
                        hasBluetoothPermissions = state.hasBluetoothPermissions,
                        onRequestPermissions = onRequestPermissions,
                        onOpenProtocolLab = onOpenProtocolLab,
                    )
                }
            } else if (!state.isAapConnected) {
                item(key = "connect_strip") {
                    ConnectPromptRow(
                        status = state.status,
                        deviceName = state.displayDeviceName,
                        onConnectNow = onConnectNow,
                    )
                }
            }

            item(key = "hero") {
                PodsHeroSection(
                    leftBattery = state.leftBattery,
                    rightBattery = state.rightBattery,
                    caseBattery = state.caseBattery,
                    leftPlacement = state.leftPlacement,
                    rightPlacement = state.rightPlacement,
                    isLidOpen = state.isLidOpen,
                )
            }

            item(key = "noise_control") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Noise Control",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                    ListeningModeBar(
                        selectedMode = state.listeningMode,
                        enabled = state.isAapConnected,
                        onSelectMode = onSelectListeningMode,
                    )

                    AnimatedVisibility(
                        visible = state.listeningMode == ListeningMode.ADAPTIVE,
                        enter = expandVertically() + fadeIn(),
                        exit = shrinkVertically() + fadeOut(),
                    ) {
                        AdaptiveLevelPanel(
                            level = state.adaptiveNoiseLevel,
                            enabled = state.isAapConnected,
                            onLevelCommitted = onAdaptiveNoiseLevelChange,
                        )
                    }
                }
            }

            item(key = "acoustic_toggles") {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Acoustic Intelligence",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
                    )
                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                    ) {
                        Column {
                            ListItem(
                                headlineContent = {
                                    Text("Noise Cancellation with one AirPod")
                                },
                                supportingContent = {
                                    Text("Allow ANC, Transparency, and Adaptive with a single bud")
                                },
                                trailingContent = {
                                    Switch(
                                        checked = state.oneBudAncEnabled,
                                        onCheckedChange = onOneBudAncChange,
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
                            ListItem(
                                headlineContent = {
                                    Text("Conversation Awareness")
                                },
                                supportingContent = {
                                    Text("Lower media volume and switch to voice clarity when speaking")
                                },
                                trailingContent = {
                                    Switch(
                                        checked = state.conversationAwarenessEnabled,
                                        enabled = state.isAapConnected,
                                        onCheckedChange = onConversationAwarenessChange,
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

            item(key = "automation_and_lab") {
                val graceLabel = formatGraceLabel(state.autoResumeGraceSeconds)
                val autoSummary = if (state.autoPauseEnabled) {
                    "1-bud out · $graceLabel resume"
                } else {
                    "Auto-pause off"
                }
                val transportSummary = when {
                    state.isAapConnected -> "AAP L2CAP 0x1001 (${state.l2capStrategy ?: "active"})"
                    state.detectedBleModelHex != null -> "BLE ${state.detectedBleModelHex} · Ready to connect"
                    else -> "Diagnostics, CDM association & packet log"
                }

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Automation & Diagnostics",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
                    )
                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                    ) {
                        Column {
                            ListItem(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                                    .clickable { showAutomationSheet = true },
                                leadingContent = {
                                    Icon(
                                        imageVector = PixelPodsIcons.Tune,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                },
                                headlineContent = { Text("Auto play & pause") },
                                supportingContent = { Text(autoSummary) },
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
                            HorizontalDivider(
                                modifier = Modifier.padding(horizontal = 16.dp),
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                            )
                            ListItem(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(bottomStart = 24.dp, bottomEnd = 24.dp))
                                    .clickable(onClick = onOpenProtocolLab),
                                leadingContent = {
                                    Icon(
                                        imageVector = PixelPodsIcons.Terminal,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                },
                                headlineContent = { Text("Device & Protocol Lab") },
                                supportingContent = { Text(transportSummary) },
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
        }
    }

    if (showAutomationSheet) {
        AutomationBottomSheet(
            autoPauseEnabled = state.autoPauseEnabled,
            autoResumeGraceSeconds = state.autoResumeGraceSeconds,
            autoConnectOnLidOpen = state.autoConnectOnLidOpen,
            onAutoPauseChange = onAutoPauseChange,
            onAutoResumeGraceChange = onAutoResumeGraceChange,
            onAutoConnectLidChange = onAutoConnectLidChange,
            onDismiss = { showAutomationSheet = false },
        )
    }
}

@Composable
private fun SetupBanner(
    hasBluetoothPermissions: Boolean,
    onRequestPermissions: () -> Unit,
    onOpenProtocolLab: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = PixelPodsIcons.ShieldCheck,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    text = if (hasBluetoothPermissions) "Select your AirPods Pro 3" else "Allow Bluetooth access",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
            Text(
                text = "Offline · No location or internet access. PixelPods only requests Bluetooth to read battery and control AirPods modes.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
            Button(
                onClick = if (hasBluetoothPermissions) onOpenProtocolLab else onRequestPermissions,
                modifier = Modifier.height(48.dp),
            ) {
                Text(if (hasBluetoothPermissions) "Choose in Protocol Lab" else "Grant Bluetooth Access")
            }
        }
    }
}

@Composable
private fun ConnectPromptRow(
    status: ConnectionStatus,
    deviceName: String,
    onConnectNow: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (status == ConnectionStatus.CONNECTING_L2CAP) {
                        "Connecting to $deviceName…"
                    } else {
                        "Open L2CAP channel for 1% battery & ANC"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            TextButton(
                onClick = onConnectNow,
                enabled = status != ConnectionStatus.CONNECTING_L2CAP,
            ) {
                Text("Connect")
            }
        }
    }
}

@Composable
private fun AdaptiveLevelPanel(
    level: Int,
    enabled: Boolean,
    onLevelCommitted: (Int) -> Unit,
) {
    var sliderPosition by remember(level) { mutableFloatStateOf(level.toFloat()) }

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Adaptive Noise Control",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "${sliderPosition.roundToInt()}%",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Slider(
                value = sliderPosition,
                onValueChange = { sliderPosition = it },
                onValueChangeFinished = { onLevelCommitted(sliderPosition.roundToInt()) },
                valueRange = 0f..100f,
                enabled = enabled,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun AutomationBottomSheet(
    autoPauseEnabled: Boolean,
    autoResumeGraceSeconds: Int,
    autoConnectOnLidOpen: Boolean,
    onAutoPauseChange: (Boolean) -> Unit,
    onAutoResumeGraceChange: (Int) -> Unit,
    onAutoConnectLidChange: (Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val graceOptions = listOf(
        30 to "30s",
        60 to "60s",
        120 to "2 min",
        -1 to "Always",
        0 to "Off",
    )

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "Auto play & pause",
                style = MaterialTheme.typography.titleLarge,
            )
            ListItem(
                headlineContent = { Text("Pause when 1 AirPod removed") },
                supportingContent = { Text("Pauses media when either bud leaves your ear") },
                trailingContent = {
                    Switch(
                        checked = autoPauseEnabled,
                        onCheckedChange = onAutoPauseChange,
                    )
                },
            )
            Text(
                text = "Auto-resume grace window",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                graceOptions.forEach { (seconds, label) ->
                    FilterChip(
                        selected = autoResumeGraceSeconds == seconds,
                        onClick = { onAutoResumeGraceChange(seconds) },
                        label = { Text(label) },
                        enabled = autoPauseEnabled,
                    )
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            ListItem(
                headlineContent = { Text("Auto-connect on lid open") },
                supportingContent = { Text("Connect audio & AAP as soon as the case lid opens") },
                trailingContent = {
                    Switch(
                        checked = autoConnectOnLidOpen,
                        onCheckedChange = onAutoConnectLidChange,
                    )
                },
            )
        }
    }
}

@Composable
private fun statusColor(status: ConnectionStatus) = when (status) {
    ConnectionStatus.CONNECTED_AAP -> MaterialTheme.colorScheme.tertiary
    ConnectionStatus.ERROR -> MaterialTheme.colorScheme.error
    ConnectionStatus.BLE_NEARBY,
    ConnectionStatus.CONNECTING_L2CAP,
    -> MaterialTheme.colorScheme.primary
    ConnectionStatus.DISCONNECTED -> MaterialTheme.colorScheme.onSurfaceVariant
}

private fun formatGraceLabel(seconds: Int): String = when (seconds) {
    0 -> "no"
    -1 -> "always"
    120 -> "2m"
    else -> "${seconds}s"
}
