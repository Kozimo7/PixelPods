package com.pixelpods.app.ui.screens

import android.content.Context
import android.content.Intent
import android.provider.Settings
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
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.pixelpods.app.model.AutoResumeGrace
import com.pixelpods.app.model.ConnectionStatus
import com.pixelpods.app.model.ListeningMode
import com.pixelpods.app.model.PodsAction
import com.pixelpods.app.model.PodsUiState
import com.pixelpods.app.ui.components.ListeningModeBar
import com.pixelpods.app.ui.components.PodsHeroSection
import com.pixelpods.app.ui.icons.PixelPodsIcons
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    uiState: PodsUiState,
    onRequestPermissions: () -> Unit,
    onAction: (PodsAction) -> Unit,
    onOpenControls: () -> Unit,
    onOpenAudioDevice: () -> Unit,
    onOpenProtocolLab: () -> Unit,
    bottomPadding: Dp = 0.dp,
) {
    val context = LocalContext.current
    val telemetry = uiState.telemetry
    val prefs = uiState.preferences
    val capabilities = telemetry.model.capabilities
    var showAutomationSheet by remember { mutableStateOf(false) }
    var hasOverlayPermission by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    var overlayPromptDismissed by rememberSaveable { mutableStateOf(false) }

    LifecycleResumeEffect(context) {
        hasOverlayPermission = Settings.canDrawOverlays(context)
        onPauseOrDispose {}
    }

    val navInsets = WindowInsets.navigationBars.asPaddingValues()
    val resolvedBottomPadding = if (bottomPadding > 0.dp) {
        bottomPadding
    } else {
        navInsets.calculateBottomPadding()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = uiState.displayDeviceName,
                            style = MaterialTheme.typography.titleLarge,
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = telemetry.status.label,
                                style = MaterialTheme.typography.labelMedium,
                                color = statusColor(telemetry.status),
                            )
                            telemetry.detectedBleModelHex?.let { hex ->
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
                .padding(innerPadding),
            contentPadding = PaddingValues(
                start = 16.dp,
                top = 12.dp,
                end = 16.dp,
                bottom = 16.dp + resolvedBottomPadding,
            ),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (!uiState.hasBluetoothPermissions || prefs.associatedAddress == null) {
                item(key = "setup_banner") {
                    SetupBanner(
                        hasBluetoothPermissions = uiState.hasBluetoothPermissions,
                        onRequestPermissions = onRequestPermissions,
                        onOpenProtocolLab = onOpenProtocolLab,
                    )
                }
            } else if (!telemetry.isAapConnected) {
                item(key = "connect_strip") {
                    ConnectPromptRow(
                        status = telemetry.status,
                        deviceName = uiState.displayDeviceName,
                        onConnectNow = { onAction(PodsAction.ConnectAssociated) },
                    )
                }
            }

            if (uiState.hasBluetoothPermissions &&
                prefs.associatedAddress != null &&
                prefs.caseOpenPopupEnabled &&
                !hasOverlayPermission &&
                !overlayPromptDismissed
            ) {
                item(key = "overlay_permission_strip") {
                    OverlayPermissionStrip(
                        onOpenAppInfo = { openAppInfoSettings(context) },
                        onAllowOverlay = { openOverlayPermissionSettings(context) },
                        onDismiss = { overlayPromptDismissed = true },
                    )
                }
            }

            item(key = "hero") {
                PodsHeroSection(telemetry = telemetry)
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
                        selectedMode = telemetry.listeningMode,
                        capabilities = capabilities,
                        enabled = telemetry.isAapConnected,
                        onSelectMode = { onAction(PodsAction.SetListeningMode(it)) },
                    )

                    AnimatedVisibility(
                        visible = capabilities.supportsAdaptiveAudio &&
                            telemetry.listeningMode == ListeningMode.ADAPTIVE,
                        enter = expandVertically() + fadeIn(),
                        exit = shrinkVertically() + fadeOut(),
                    ) {
                        AdaptiveLevelPanel(
                            level = telemetry.adaptiveNoiseLevel,
                            enabled = telemetry.isAapConnected,
                            onLevelCommitted = { onAction(PodsAction.SetAdaptiveNoiseLevel(it)) },
                        )
                    }
                }
            }

            if (capabilities.supportsOneBudAnc || capabilities.supportsConversationAwareness) {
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
                                if (capabilities.supportsOneBudAnc) {
                                    ListItem(
                                        modifier = Modifier
                                            .clip(
                                                if (capabilities.supportsConversationAwareness) {
                                                    RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
                                                } else {
                                                    RoundedCornerShape(24.dp)
                                                },
                                            )
                                            .toggleable(
                                                value = prefs.oneBudAncEnabled,
                                                role = Role.Switch,
                                                onValueChange = { onAction(PodsAction.SetOneBudAnc(it)) },
                                            ),
                                        headlineContent = {
                                            Text("Noise Cancellation with one AirPod")
                                        },
                                        supportingContent = {
                                            Text(
                                                if (telemetry.isAapConnected) {
                                                    "Allow ANC, Transparency, and Adaptive with a single bud"
                                                } else {
                                                    "Saved preference · applies automatically when connected"
                                                },
                                            )
                                        },
                                        trailingContent = {
                                            Switch(
                                                checked = prefs.oneBudAncEnabled,
                                                onCheckedChange = null,
                                            )
                                        },
                                        colors = ListItemDefaults.colors(
                                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                        ),
                                    )
                                }

                                if (capabilities.supportsOneBudAnc && capabilities.supportsConversationAwareness) {
                                    HorizontalDivider(
                                        modifier = Modifier.padding(horizontal = 16.dp),
                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                                    )
                                }

                                if (capabilities.supportsConversationAwareness) {
                                    ListItem(
                                        modifier = Modifier
                                            .clip(
                                                if (!capabilities.supportsAdaptiveAudio) {
                                                    RoundedCornerShape(bottomStart = 24.dp, bottomEnd = 24.dp)
                                                } else {
                                                    RoundedCornerShape(0.dp)
                                                },
                                            )
                                            .toggleable(
                                                value = telemetry.conversationAwarenessEnabled,
                                                enabled = telemetry.isAapConnected,
                                                role = Role.Switch,
                                                onValueChange = {
                                                    onAction(PodsAction.SetConversationAwareness(it))
                                                },
                                            ),
                                        headlineContent = {
                                            Text("Conversation Awareness")
                                        },
                                        supportingContent = {
                                            Text("Lower media volume and boost voices when speaking")
                                        },
                                        trailingContent = {
                                            Switch(
                                                checked = telemetry.conversationAwarenessEnabled,
                                                enabled = telemetry.isAapConnected,
                                                onCheckedChange = null,
                                            )
                                        },
                                        colors = ListItemDefaults.colors(
                                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                        ),
                                    )
                                }

                                if (capabilities.supportsAdaptiveAudio) {
                                    HorizontalDivider(
                                        modifier = Modifier.padding(horizontal = 16.dp),
                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                                    )
                                    ListItem(
                                        modifier = Modifier.toggleable(
                                            value = telemetry.personalizedVolumeEnabled,
                                            enabled = telemetry.isAapConnected,
                                            role = Role.Switch,
                                            onValueChange = {
                                                onAction(PodsAction.SetPersonalizedVolume(it))
                                            },
                                        ),
                                        headlineContent = {
                                            Text("Personalized Volume")
                                        },
                                        supportingContent = {
                                            Text("Adjust media volume automatically to match your surroundings")
                                        },
                                        trailingContent = {
                                            Switch(
                                                checked = telemetry.personalizedVolumeEnabled,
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
                                    ListItem(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(bottomStart = 24.dp, bottomEnd = 24.dp))
                                            .toggleable(
                                                value = telemetry.loudSoundReductionEnabled,
                                                enabled = telemetry.isAapConnected,
                                                role = Role.Switch,
                                                onValueChange = {
                                                    onAction(PodsAction.SetLoudSoundReduction(it))
                                                },
                                            ),
                                        headlineContent = {
                                            Text("Loud Sound Reduction")
                                        },
                                        supportingContent = {
                                            Text("Reduce intense environmental sounds in Transparency and Adaptive")
                                        },
                                        trailingContent = {
                                            Switch(
                                                checked = telemetry.loudSoundReductionEnabled,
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
                    }
                }
            }

            item(key = "automation_and_lab") {
                val lidPart = if (prefs.autoConnectOnLidOpen) " · Lid auto-connect" else ""
                val autoSummary = if (prefs.autoPauseEnabled) {
                    "1-bud out · ${prefs.autoResumeGrace.shortLabel} resume$lidPart"
                } else {
                    "Auto-pause off$lidPart"
                }
                val transportSummary = when {
                    telemetry.isAapConnected -> "AAP L2CAP 0x1001 (${telemetry.l2capStrategy ?: "active"})"
                    telemetry.detectedBleModelHex != null -> "BLE ${telemetry.detectedBleModelHex} · Ready to connect"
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
                                modifier = Modifier.clickable(onClick = onOpenControls),
                                leadingContent = {
                                    Icon(
                                        imageVector = PixelPodsIcons.TouchApp,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                },
                                headlineContent = { Text("Controls & gestures") },
                                supportingContent = {
                                    Text(
                                        buildString {
                                            append("Press & hold")
                                            if (capabilities.supportsStemSwipeVolume) {
                                                append(" · Swipe volume ")
                                                append(if (telemetry.swipeVolumeEnabled) "on" else "off")
                                            }
                                        },
                                    )
                                },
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
                                modifier = Modifier.clickable(onClick = onOpenAudioDevice),
                                leadingContent = {
                                    Icon(
                                        imageVector = PixelPodsIcons.VolumeUp,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                },
                                headlineContent = { Text("Audio & device") },
                                supportingContent = {
                                    Text("Mic ${telemetry.micMode.label} · Find buds · Rename")
                                },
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
            autoPauseEnabled = prefs.autoPauseEnabled,
            autoResumeGrace = prefs.autoResumeGrace,
            autoConnectOnLidOpen = prefs.autoConnectOnLidOpen,
            caseOpenPopupEnabled = prefs.caseOpenPopupEnabled,
            hasOverlayPermission = hasOverlayPermission,
            onAutoPauseChange = { onAction(PodsAction.SetAutoPause(it)) },
            onAutoResumeGraceChange = { onAction(PodsAction.SetAutoResumeGrace(it)) },
            onAutoConnectLidChange = { onAction(PodsAction.SetAutoConnectOnLidOpen(it)) },
            onCaseOpenPopupChange = { onAction(PodsAction.SetCaseOpenPopup(it)) },
            onOpenAppInfo = { openAppInfoSettings(context) },
            onOpenOverlaySettings = { openOverlayPermissionSettings(context) },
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
                modifier = Modifier.heightIn(min = 48.dp),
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
            Text(
                text = if (status == ConnectionStatus.CONNECTING_L2CAP) {
                    "Connecting to $deviceName…"
                } else {
                    "Open L2CAP channel for 1% battery & ANC"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.weight(1f),
            )
            Spacer(modifier = Modifier.width(12.dp))
            TextButton(
                onClick = onConnectNow,
                enabled = status != ConnectionStatus.CONNECTING_L2CAP,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text("Connect")
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OverlayPermissionStrip(
    onOpenAppInfo: () -> Unit,
    onAllowOverlay: () -> Unit,
    onDismiss: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = PixelPodsIcons.Info,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    text = "Enable homescreen case-open popup",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
            }
            Text(
                text = "Sideloaded on Android 15+? Step 1: Open App Info → tap ⋮ (top right) → Allow restricted settings. Step 2: Allow display over other apps.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                OutlinedButton(
                    onClick = onOpenAppInfo,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("Open App Info")
                }
                FilledTonalButton(
                    onClick = onAllowOverlay,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("Allow overlay")
                }
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("Dismiss")
                }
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
    autoResumeGrace: AutoResumeGrace,
    autoConnectOnLidOpen: Boolean,
    caseOpenPopupEnabled: Boolean,
    hasOverlayPermission: Boolean,
    onAutoPauseChange: (Boolean) -> Unit,
    onAutoResumeGraceChange: (AutoResumeGrace) -> Unit,
    onAutoConnectLidChange: (Boolean) -> Unit,
    onCaseOpenPopupChange: (Boolean) -> Unit,
    onOpenAppInfo: () -> Unit,
    onOpenOverlaySettings: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "Auto play & pause",
                style = MaterialTheme.typography.titleLarge,
            )
            ListItem(
                modifier = Modifier
                    .clip(RoundedCornerShape(16.dp))
                    .toggleable(
                        value = autoPauseEnabled,
                        role = Role.Switch,
                        onValueChange = onAutoPauseChange,
                    ),
                headlineContent = { Text("Pause when 1 AirPod removed") },
                supportingContent = { Text("Pauses media when either bud leaves your ear") },
                trailingContent = {
                    Switch(
                        checked = autoPauseEnabled,
                        onCheckedChange = null,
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
                listOf(
                    AutoResumeGrace.SEC_30,
                    AutoResumeGrace.SEC_60,
                    AutoResumeGrace.MIN_2,
                    AutoResumeGrace.ALWAYS,
                    AutoResumeGrace.OFF,
                ).forEach { option ->
                    FilterChip(
                        selected = autoResumeGrace == option,
                        onClick = { onAutoResumeGraceChange(option) },
                        label = { Text(option.label) },
                        enabled = autoPauseEnabled,
                    )
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            ListItem(
                modifier = Modifier
                    .clip(RoundedCornerShape(16.dp))
                    .toggleable(
                        value = autoConnectOnLidOpen,
                        role = Role.Switch,
                        onValueChange = onAutoConnectLidChange,
                    ),
                headlineContent = { Text("Auto-connect on lid open") },
                supportingContent = { Text("Connect audio & AAP as soon as the case lid opens") },
                trailingContent = {
                    Switch(
                        checked = autoConnectOnLidOpen,
                        onCheckedChange = null,
                    )
                },
            )
            ListItem(
                modifier = Modifier
                    .clip(RoundedCornerShape(16.dp))
                    .toggleable(
                        value = caseOpenPopupEnabled,
                        role = Role.Switch,
                        onValueChange = onCaseOpenPopupChange,
                    ),
                headlineContent = { Text("Case-open popup sheet") },
                supportingContent = {
                    Text(
                        if (hasOverlayPermission) {
                            "Floating overlay active on homescreen"
                        } else {
                            "Sideloaded on Android 15+? Step 1: Open App Info → tap ⋮ (top right) → Allow restricted settings. Step 2: Allow display over other apps."
                        },
                    )
                },
                trailingContent = {
                    Switch(
                        checked = caseOpenPopupEnabled,
                        onCheckedChange = null,
                    )
                },
            )
            if (caseOpenPopupEnabled && !hasOverlayPermission) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    OutlinedButton(
                        onClick = onOpenAppInfo,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text("Open App Info")
                    }
                    FilledTonalButton(
                        onClick = onOpenOverlaySettings,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text("Allow overlay")
                    }
                }
            }
        }
    }
}

private fun openAppInfoSettings(context: Context) {
    runCatching {
        context.startActivity(
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                "package:${context.packageName}".toUri(),
            ),
        )
    }
}

private fun openOverlayPermissionSettings(context: Context) {
    runCatching {
        context.startActivity(
            Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                "package:${context.packageName}".toUri(),
            ),
        )
    }.onFailure {
        runCatching {
            context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION))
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
