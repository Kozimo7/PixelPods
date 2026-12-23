package com.pixelpods.app.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.pixelpods.app.BuildConfig
import com.pixelpods.app.bluetooth.BluetoothPermissions
import com.pixelpods.app.model.EqAction
import com.pixelpods.app.model.ListeningMode
import com.pixelpods.app.model.LogDirection
import com.pixelpods.app.model.PodsAction
import com.pixelpods.app.model.PodsUiState
import com.pixelpods.app.model.ProtocolLogEntry
import com.pixelpods.app.ui.icons.PixelPodsIcons
import com.pixelpods.app.ui.theme.MonospaceTelemetryStyle
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ProtocolLabScreen(
    uiState: PodsUiState,
    protocolLog: List<ProtocolLogEntry>,
    onBack: () -> Unit,
    onRefreshDevices: () -> Unit,
    onAction: (PodsAction) -> Unit,
    onEqAction: (EqAction) -> Unit,
    onAssociateCdm: (address: String) -> Unit,
    copyableLogs: () -> String,
    onSetLabVisible: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val telemetry = uiState.telemetry
    val prefs = uiState.preferences
    var rawHexInput by remember { mutableStateOf("04 00 04 00 09 00 34 01 00 00 00") }

    DisposableEffect(Unit) {
        onSetLabVisible(true)
        onDispose { onSetLabVisible(false) }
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
            item(key = "telemetry") {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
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
                            TelemetryRow("Status", telemetry.status.label)
                            TelemetryRow("L2CAP Strategy", telemetry.l2capStrategy ?: "Not connected")
                            TelemetryRow("HiddenApiBypass", telemetry.hiddenApiBypassStatus)
                            TelemetryRow("BLE Model ID", telemetry.detectedBleModelHex ?: "--")
                            TelemetryRow("BLE Bytes [5..8]", telemetry.bleRawStatusBytesHex ?: "--")
                            TelemetryRow("Case Lid", telemetry.lidState.label)
                            TelemetryRow(
                                "Case Sounds",
                                when {
                                    !telemetry.caseSoundsKnown -> "Unconfirmed"
                                    telemetry.caseSoundsEnabled -> "On"
                                    else -> "Off"
                                },
                            )
                            TelemetryRow(
                                "Proximity Keys",
                                if (telemetry.hasProximityKeys) {
                                    if (telemetry.isOwnerBleVerified) "Active (Verified)" else "Active"
                                } else {
                                    "Pending"
                                },
                            )
                            TelemetryRow(
                                "Primary Bud",
                                buildString {
                                    append(if (telemetry.isPrimaryLeft) "Left" else "Right")
                                    if (prefs.swapLeftRightTelemetry) append(" (Swapped)")
                                },
                            )
                            TelemetryRow(
                                "Hardware EQ (0x63)",
                                if (telemetry.hardwareEqEnabled) {
                                    "On (${telemetry.hardwareEqLow}/${telemetry.hardwareEqMid}/${telemetry.hardwareEqHigh})"
                                } else {
                                    "Off"
                                },
                            )
                            TelemetryRow("Android 17 CDM", if (uiState.isCdmAssociated) "Associated" else "Not associated")
                            if (telemetry.metadataStrings.isNotEmpty()) {
                                TelemetryRow("Metadata (0x1D)", telemetry.metadataStrings.joinToString(" · "))
                            }
                            telemetry.lastError?.let { error ->
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = error,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                        }

                        if (telemetry.hasLrMismatchHint) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(MaterialTheme.colorScheme.errorContainer)
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    imageVector = PixelPodsIcons.Info,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = "Left/Right charging & in-ear mismatch detected — check Protocol Lab log or toggle Swap L/R below.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        } else {
                            HorizontalDivider(
                                modifier = Modifier.padding(horizontal = 16.dp),
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                            )
                        }

                        ListItem(
                            modifier = Modifier
                                .clip(RoundedCornerShape(bottomStart = 24.dp, bottomEnd = 24.dp))
                                .toggleable(
                                    value = prefs.swapLeftRightTelemetry,
                                    role = Role.Switch,
                                    onValueChange = {
                                        onEqAction(EqAction.SetSwapLeftRightTelemetry(it))
                                    },
                                ),
                            headlineContent = { Text("Swap Left / Right telemetry") },
                            supportingContent = {
                                Text("Calibration override if firmware reverses Left & Right buds")
                            },
                            trailingContent = {
                                Switch(
                                    checked = prefs.swapLeftRightTelemetry,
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
                        if (uiState.bondedDevices.isEmpty()) {
                            Text(
                                text = if (uiState.hasBluetoothPermissions) {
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
                                uiState.bondedDevices.forEachIndexed { index, device ->
                                    val isSelected = device.address.equals(prefs.associatedAddress, ignoreCase = true)
                                    val displayAddr = BluetoothPermissions.redactAddress(device.address, BuildConfig.DEBUG)
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 16.dp, vertical = 12.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        ) {
                                            Icon(
                                                imageVector = PixelPodsIcons.Bluetooth,
                                                contentDescription = null,
                                                tint = if (device.isLikelyAppleAudio || isSelected) {
                                                    MaterialTheme.colorScheme.primary
                                                } else {
                                                    MaterialTheme.colorScheme.onSurfaceVariant
                                                },
                                            )
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = device.name,
                                                    style = MaterialTheme.typography.titleSmall,
                                                )
                                                Text(
                                                    text = if (isSelected) "Selected · $displayAddr" else displayAddr,
                                                    style = MonospaceTelemetryStyle,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                        }
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.End,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            if (!isSelected || !uiState.isCdmAssociated) {
                                                OutlinedButton(onClick = { onAssociateCdm(device.address) }) {
                                                    Text("Associate CDM")
                                                }
                                                Spacer(modifier = Modifier.width(8.dp))
                                            }
                                            FilledTonalButton(
                                                onClick = {
                                                    onAction(PodsAction.SelectAndConnect(device.address, device.name))
                                                },
                                            ) {
                                                Text("Connect L2CAP")
                                            }
                                        }
                                    }
                                    if (index < uiState.bondedDevices.lastIndex) {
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
                            onClick = { onAction(PodsAction.ResendHandshake) },
                            enabled = telemetry.isAapConnected,
                            label = { Text("Handshake") },
                        )
                        ListeningMode.entries.forEach { mode ->
                            AssistChip(
                                onClick = { onAction(PodsAction.SetListeningMode(mode)) },
                                enabled = telemetry.isAapConnected,
                                label = { Text(mode.label) },
                            )
                        }
                        AssistChip(
                            onClick = { onAction(PodsAction.SendAllowOff(true)) },
                            enabled = telemetry.isAapConnected,
                            label = { Text("Allow Off (0x34)") },
                        )
                        AssistChip(
                            onClick = { onAction(PodsAction.SetOneBudAnc(!prefs.oneBudAncEnabled)) },
                            enabled = telemetry.isAapConnected,
                            label = { Text("Toggle 1-Bud ANC") },
                        )
                        AssistChip(
                            onClick = {
                                onAction(
                                    PodsAction.SetConversationAwareness(!telemetry.conversationAwarenessEnabled),
                                )
                            },
                            enabled = telemetry.isAapConnected,
                            label = { Text("Toggle Conv. Awareness") },
                        )
                        AssistChip(
                            onClick = {
                                onAction(
                                    PodsAction.SetPersonalizedVolume(!telemetry.personalizedVolumeEnabled),
                                )
                            },
                            enabled = telemetry.isAapConnected,
                            label = { Text("Personalized Vol (0x26)") },
                        )
                        AssistChip(
                            onClick = {
                                onAction(
                                    PodsAction.SetLoudSoundReduction(!telemetry.loudSoundReductionEnabled),
                                )
                            },
                            enabled = telemetry.isAapConnected,
                            label = { Text("Loud Sound (0x33)") },
                        )
                        AssistChip(
                            onClick = { onAction(PodsAction.SetCaseSounds(true)) },
                            enabled = telemetry.isAapConnected,
                            label = { Text("Case Sounds On") },
                        )
                        AssistChip(
                            onClick = { onAction(PodsAction.SetCaseSounds(false)) },
                            enabled = telemetry.isAapConnected,
                            label = { Text("Case Sounds Off") },
                        )
                        AssistChip(
                            onClick = { onAction(PodsAction.Disconnect) },
                            enabled = telemetry.isAapConnected,
                            label = { Text("Disconnect") },
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedTextField(
                            value = rawHexInput,
                            onValueChange = { rawHexInput = it },
                            label = { Text("Raw Hex TX") },
                            textStyle = MonospaceTelemetryStyle,
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        Button(
                            onClick = { onAction(PodsAction.SendRawHex(rawHexInput)) },
                            enabled = telemetry.isAapConnected,
                            modifier = Modifier.height(52.dp),
                        ) {
                            Text("Send")
                        }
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
                        text = "Packet Log (${protocolLog.size})",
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
                            enabled = protocolLog.isNotEmpty(),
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
                            onClick = { onAction(PodsAction.ClearLogs) },
                            enabled = protocolLog.isNotEmpty(),
                        ) {
                            Text("Clear")
                        }
                    }
                }
            }

            if (protocolLog.isEmpty()) {
                item(key = "empty_log") {
                    Text(
                        text = "Open your AirPods case or tap Connect L2CAP above to inspect live BLE 0x2720 and AAP L2CAP frames.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                items(
                    items = protocolLog,
                    key = { it.id },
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
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f, fill = false),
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
