package com.pixelpods.app.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.pixelpods.app.model.ListeningMode
import com.pixelpods.app.model.LogDirection
import com.pixelpods.app.model.PodsState
import com.pixelpods.app.model.ProtocolLogEntry
import com.pixelpods.app.ui.icons.PixelPodsIcons
import com.pixelpods.app.ui.theme.MonospaceTelemetryStyle
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ProtocolLabScreen(
    state: PodsState,
    onBack: () -> Unit,
    onRefreshDevices: () -> Unit,
    onSelectAndConnect: (address: String, name: String) -> Unit,
    onAssociateCdm: (address: String) -> Unit,
    onResendHandshake: () -> Unit,
    onSelectMode: (ListeningMode) -> Unit,
    onToggleOneBudAnc: () -> Unit,
    onDisconnect: () -> Unit,
    onClearLogs: () -> Unit,
    copyableLogs: () -> String,
) {
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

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
                title = { Text("Protocol Lab") },
                actions = {
                    IconButton(onClick = onRefreshDevices) {
                        Icon(
                            imageVector = PixelPodsIcons.Refresh,
                            contentDescription = "Refresh bonded devices",
                        )
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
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
            item(key = "telemetry") {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = "Transport Telemetry",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        TelemetryRow("Status", state.status.label)
                        TelemetryRow("L2CAP Strategy", state.l2capStrategy ?: "Not connected")
                        TelemetryRow("BLE Model ID", state.detectedBleModelHex ?: "--")
                        TelemetryRow("Android 17 CDM", if (state.isCdmAssociated) "Associated" else "Not associated")
                        state.lastError?.let { error ->
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = error,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
            }

            item(key = "bonded_devices") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Paired Bluetooth Audio",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                    ) {
                        if (state.bondedDevices.isEmpty()) {
                            Text(
                                text = if (state.hasBluetoothPermissions) {
                                    "No paired Bluetooth devices found. Pair your AirPods Pro 3 in Pixel Bluetooth settings first."
                                } else {
                                    "Grant Bluetooth permissions on the Home screen first."
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(16.dp),
                            )
                        } else {
                            Column {
                                state.bondedDevices.forEachIndexed { index, device ->
                                    val isSelected = device.address.equals(state.associatedAddress, ignoreCase = true)
                                    ListItem(
                                        leadingContent = {
                                            Icon(
                                                imageVector = PixelPodsIcons.Bluetooth,
                                                contentDescription = null,
                                                tint = if (device.isLikelyAppleAudio || isSelected) {
                                                    MaterialTheme.colorScheme.primary
                                                } else {
                                                    MaterialTheme.colorScheme.onSurfaceVariant
                                                },
                                            )
                                        },
                                        headlineContent = { Text(device.name) },
                                        supportingContent = {
                                            Text(
                                                text = if (isSelected) "Selected · ${device.address}" else device.address,
                                                style = MonospaceTelemetryStyle,
                                            )
                                        },
                                        trailingContent = {
                                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                if (!isSelected || !state.isCdmAssociated) {
                                                    OutlinedButton(onClick = { onAssociateCdm(device.address) }) {
                                                        Text("CDM")
                                                    }
                                                }
                                                FilledTonalButton(
                                                    onClick = { onSelectAndConnect(device.address, device.name) },
                                                ) {
                                                    Text("Connect")
                                                }
                                            }
                                        },
                                        colors = ListItemDefaults.colors(
                                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                        ),
                                    )
                                    if (index < state.bondedDevices.lastIndex) {
                                        HorizontalDivider(
                                            modifier = Modifier.padding(horizontal = 16.dp),
                                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item(key = "probes") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "AAP Probes (PSM 0x1001)",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        AssistChip(
                            onClick = onResendHandshake,
                            enabled = state.isAapConnected,
                            label = { Text("Handshake") },
                        )
                        AssistChip(
                            onClick = { onSelectMode(ListeningMode.OFF) },
                            enabled = state.isAapConnected,
                            label = { Text("Off") },
                        )
                        AssistChip(
                            onClick = { onSelectMode(ListeningMode.TRANSPARENCY) },
                            enabled = state.isAapConnected,
                            label = { Text("Transparency") },
                        )
                        AssistChip(
                            onClick = { onSelectMode(ListeningMode.ADAPTIVE) },
                            enabled = state.isAapConnected,
                            label = { Text("Adaptive") },
                        )
                        AssistChip(
                            onClick = { onSelectMode(ListeningMode.ANC) },
                            enabled = state.isAapConnected,
                            label = { Text("ANC") },
                        )
                        AssistChip(
                            onClick = onToggleOneBudAnc,
                            enabled = state.isAapConnected,
                            label = { Text("Toggle 1-Bud ANC") },
                        )
                        AssistChip(
                            onClick = onDisconnect,
                            enabled = state.isAapConnected,
                            label = { Text("Disconnect") },
                        )
                    }
                }
            }

            item(key = "log_header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Packet Log (${state.protocolLog.size})",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(
                            onClick = {
                                val clipboard = context.getSystemService(ClipboardManager::class.java)
                                clipboard?.setPrimaryClip(
                                    ClipData.newPlainText("PixelPods Protocol Log", copyableLogs()),
                                )
                                scope.launch {
                                    snackbarHostState.showSnackbar("Protocol log copied")
                                }
                            },
                            enabled = state.protocolLog.isNotEmpty(),
                        ) {
                            Icon(
                                imageVector = PixelPodsIcons.Copy,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Copy")
                        }
                        TextButton(
                            onClick = onClearLogs,
                            enabled = state.protocolLog.isNotEmpty(),
                        ) {
                            Text("Clear")
                        }
                    }
                }
            }

            if (state.protocolLog.isEmpty()) {
                item(key = "empty_log") {
                    Text(
                        text = "Open your AirPods case or tap Connect above to inspect live BLE 0x2720 and AAP L2CAP frames.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                items(
                    items = state.protocolLog,
                    key = { "${it.timestampMs}-${it.direction}-${it.summary}-${it.hex}" },
                ) { entry ->
                    LogRow(entry)
                }
            }
        }
    }
}

@Composable
private fun TelemetryRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun LogRow(entry: ProtocolLogEntry) {
    val badgeColor = when (entry.direction) {
        LogDirection.TX -> MaterialTheme.colorScheme.primary
        LogDirection.RX -> MaterialTheme.colorScheme.tertiary
        LogDirection.BLE -> MaterialTheme.colorScheme.secondary
        LogDirection.SYS -> MaterialTheme.colorScheme.onSurfaceVariant
        LogDirection.ERR -> MaterialTheme.colorScheme.error
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = entry.direction.name,
                    style = MonospaceTelemetryStyle,
                    fontWeight = FontWeight.Bold,
                    color = badgeColor,
                )
                Text(
                    text = entry.summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            if (entry.hex.isNotEmpty()) {
                Text(
                    text = entry.hex,
                    style = MonospaceTelemetryStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
