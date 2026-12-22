package com.pixelpods.app.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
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
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.pixelpods.app.model.BUILTIN_FLAT_ID
import com.pixelpods.app.model.EQ_BAND_COUNT
import com.pixelpods.app.model.EQ_BAND_LABELS
import com.pixelpods.app.model.EqAction
import com.pixelpods.app.model.EqAttachmentStatus
import com.pixelpods.app.model.EqConfig
import com.pixelpods.app.model.EqPreset
import com.pixelpods.app.model.EqUiState
import com.pixelpods.app.model.PodsUiState
import com.pixelpods.app.protocol.EqEngine
import com.pixelpods.app.ui.icons.PixelPodsIcons
import com.pixelpods.app.ui.theme.MonospaceTelemetryStyle
import java.util.Locale
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

private enum class EqDialogState {
    NONE,
    SAVE_NEW,
    RENAME,
    DELETE_CONFIRM,
    IMPORT_AUTOEQ,
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun EqualizerScreen(
    uiState: PodsUiState,
    onEqAction: (EqAction) -> Unit,
    bottomPadding: Dp = 0.dp,
) {
    val context = LocalContext.current
    val eq = uiState.eq
    val config = eq.config
    val telemetry = uiState.telemetry
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var activeDialog by remember { mutableStateOf(EqDialogState.NONE) }

    val allPresets = remember(config.customPresets) { EqEngine.allPresets(config) }
    val activePreset = remember(config.activePresetId, config.customPresets) {
        EqEngine.findPreset(config, config.activePresetId)
    }
    val isModified = remember(config.activePresetId, config.bandGainsDb, config.customPresets) {
        EqEngine.isModifiedFromActivePreset(config)
    }
    val isFlat = remember(config.activePresetId, config.bandGainsDb) {
        config.activePresetId == BUILTIN_FLAT_ID &&
            config.bandGainsDb.all { abs(it) <= 0.05f }
    }
    val isEffectVisuallyActive = config.enabled &&
        eq.attachmentStatus != EqAttachmentStatus.INACTIVE &&
        eq.attachmentStatus != EqAttachmentStatus.UNAVAILABLE

    LaunchedEffect(eq.lastNotice) {
        val notice = eq.lastNotice ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(notice)
        onEqAction(EqAction.DismissNotice)
    }

    val navInsets = WindowInsets.navigationBars.asPaddingValues()
    val resolvedBottomPadding = if (bottomPadding > 0.dp) {
        bottomPadding
    } else {
        navInsets.calculateBottomPadding()
    }

    val statusSubtitle = buildString {
        append(eq.attachmentStatus.label)
        if (eq.activeSessionCount > 0 &&
            (eq.attachmentStatus == EqAttachmentStatus.ACTIVE_SESSION ||
                eq.attachmentStatus == EqAttachmentStatus.ACTIVE_HYBRID)
        ) {
            append(" · ")
            append(eq.activeSessionCount)
            append(if (eq.activeSessionCount == 1) " app" else " apps")
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "Equalizer",
                            style = MaterialTheme.typography.titleLarge,
                        )
                        Text(
                            text = statusSubtitle,
                            style = MaterialTheme.typography.labelMedium,
                            color = eqStatusColor(eq.attachmentStatus),
                        )
                    }
                },
                actions = {
                    if (!isFlat) {
                        IconButton(onClick = { onEqAction(EqAction.ResetBands) }) {
                            Icon(
                                imageVector = PixelPodsIcons.Reset,
                                contentDescription = "Reset equalizer to flat",
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
            )
        },
        snackbarHost = {
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier.padding(bottom = resolvedBottomPadding),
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
            item(key = "master_eq") {
                MasterEqCard(
                    eq = eq,
                    onSetEnabled = { onEqAction(EqAction.SetEnabled(it)) },
                    onSetOnlyWhenAirPodsConnected = {
                        onEqAction(EqAction.SetOnlyWhenAirPodsConnected(it))
                    },
                    onReattach = { onEqAction(EqAction.Reattach) },
                )
            }

            item(key = "presets") {
                PresetsSection(
                    presets = allPresets,
                    activePreset = activePreset,
                    isModified = isModified,
                    canAddCustom = config.customPresets.size < EqEngine.MAX_CUSTOM_PRESETS,
                    onSelectPreset = { onEqAction(EqAction.SelectPreset(it)) },
                    onSaveNew = { activeDialog = EqDialogState.SAVE_NEW },
                    onUpdateActive = {
                        activePreset?.let { onEqAction(EqAction.UpdateCustomPreset(it.id)) }
                    },
                    onRenameActive = { activeDialog = EqDialogState.RENAME },
                    onDuplicateActive = {
                        activePreset?.let { onEqAction(EqAction.DuplicatePreset(it.id)) }
                    },
                    onDeleteActive = { activeDialog = EqDialogState.DELETE_CONFIRM },
                    onImportAutoEq = { activeDialog = EqDialogState.IMPORT_AUTOEQ },
                    onCopyEq = {
                        val clipboard = context.getSystemService(ClipboardManager::class.java)
                        clipboard?.setPrimaryClip(
                            ClipData.newPlainText(
                                "PixelPods GraphicEQ",
                                EqEngine.exportGraphicEq(config.bandGainsDb),
                            ),
                        )
                        scope.launch {
                            snackbarHostState.showSnackbar("GraphicEQ copied")
                        }
                    },
                )
            }

            item(key = "curve_and_faders") {
                FrequencyCurveAndFadersCard(
                    bandGainsDb = config.bandGainsDb,
                    isActive = isEffectVisuallyActive,
                    onBandGainChange = { bandIndex, gainDb ->
                        onEqAction(EqAction.SetBandGain(bandIndex, gainDb))
                    },
                )
            }

            item(key = "preamp_and_limiter") {
                PreampAndLimiterCard(
                    config = config,
                    onSetAutoPreamp = { onEqAction(EqAction.SetAutoPreamp(it)) },
                    onSetManualPreamp = { onEqAction(EqAction.SetManualPreamp(it)) },
                    onSetLimiterEnabled = { onEqAction(EqAction.SetLimiterEnabled(it)) },
                )
            }

            item(key = "hardware_eq") {
                HardwareEqCard(
                    isAapConnected = telemetry.isAapConnected,
                    enabled = telemetry.hardwareEqEnabled,
                    low = telemetry.hardwareEqLow,
                    mid = telemetry.hardwareEqMid,
                    high = telemetry.hardwareEqHigh,
                    onHardwareEqChange = { enabled, low, mid, high ->
                        onEqAction(EqAction.SetHardwareEq(enabled, low, mid, high))
                    },
                )
            }
        }
    }

    when (activeDialog) {
        EqDialogState.NONE -> Unit

        EqDialogState.SAVE_NEW -> SavePresetDialog(
            onConfirm = { name ->
                onEqAction(EqAction.SaveCustomPreset(name))
                activeDialog = EqDialogState.NONE
            },
            onDismiss = { activeDialog = EqDialogState.NONE },
        )

        EqDialogState.RENAME -> {
            val target = activePreset
            if (target != null && !target.isBuiltIn) {
                RenamePresetDialog(
                    currentName = target.name,
                    onConfirm = { nextName ->
                        onEqAction(EqAction.RenameCustomPreset(target.id, nextName))
                        activeDialog = EqDialogState.NONE
                    },
                    onDismiss = { activeDialog = EqDialogState.NONE },
                )
            } else {
                activeDialog = EqDialogState.NONE
            }
        }

        EqDialogState.DELETE_CONFIRM -> {
            val target = activePreset
            if (target != null && !target.isBuiltIn) {
                DeletePresetDialog(
                    presetName = target.name,
                    onConfirm = {
                        onEqAction(EqAction.DeleteCustomPreset(target.id))
                        activeDialog = EqDialogState.NONE
                    },
                    onDismiss = { activeDialog = EqDialogState.NONE },
                )
            } else {
                activeDialog = EqDialogState.NONE
            }
        }

        EqDialogState.IMPORT_AUTOEQ -> ImportAutoEqDialog(
            onReadClipboard = {
                val clipboard = context.getSystemService(ClipboardManager::class.java)
                val clip = clipboard?.primaryClip
                if (clip != null && clip.itemCount > 0) {
                    clip.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                } else {
                    ""
                }
            },
            onConfirm = { rawText, name ->
                onEqAction(
                    EqAction.ImportGraphicEq(
                        rawText = rawText,
                        suggestedName = name.trim().takeIf { it.isNotEmpty() },
                    ),
                )
                activeDialog = EqDialogState.NONE
            },
            onDismiss = { activeDialog = EqDialogState.NONE },
        )
    }
}

@Composable
private fun MasterEqCard(
    eq: EqUiState,
    onSetEnabled: (Boolean) -> Unit,
    onSetOnlyWhenAirPodsConnected: (Boolean) -> Unit,
    onReattach: () -> Unit,
) {
    val config = eq.config
    val status = eq.attachmentStatus
    val masterSupporting = when {
        !config.enabled -> "10-band Android DynamicsProcessing EQ"
        status == EqAttachmentStatus.WAITING_FOR_AIRPODS -> "Armed · waiting for AirPods connection"
        status == EqAttachmentStatus.UNAVAILABLE -> "Audio effect unavailable on current output"
        else -> "${status.label} · ${if (config.onlyWhenAirPodsConnected) "AirPods only" else "All outputs"}"
    }

    val outputText = eq.routedOutputLabel.ifBlank { "System audio" }
    val liveStatusLine = when {
        !config.enabled -> "Output: $outputText · Off"
        status == EqAttachmentStatus.WAITING_FOR_AIRPODS -> "Output: $outputText · Waiting for AirPods"
        status == EqAttachmentStatus.UNAVAILABLE -> "Output: $outputText · Unavailable"
        !eq.hasControl -> "Output: $outputText · Waiting for control"
        eq.activeSessionPackages.isNotEmpty() -> {
            val pkgSummary = if (eq.activeSessionPackages.size == 1) {
                eq.activeSessionPackages.first()
            } else {
                "${eq.activeSessionPackages.first()} +${eq.activeSessionPackages.size - 1}"
            }
            "Output: $outputText · Active in $pkgSummary"
        }
        eq.preEqVerified -> "Output: $outputText · Pre-EQ active"
        else -> "Output: $outputText · Attached"
    }
    val liveStatusColor = when {
        !config.enabled -> MaterialTheme.colorScheme.onSurfaceVariant
        status == EqAttachmentStatus.UNAVAILABLE -> MaterialTheme.colorScheme.error
        status == EqAttachmentStatus.WAITING_FOR_AIRPODS || !eq.hasControl ->
            MaterialTheme.colorScheme.primary
        eq.preEqVerified || eq.activeSessionPackages.isNotEmpty() ->
            MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val showBluetoothGlobalHint = config.enabled &&
        (status == EqAttachmentStatus.ACTIVE_GLOBAL || status == EqAttachmentStatus.UNAVAILABLE) &&
        eq.routedOutputLabel.contains("Bluetooth", ignoreCase = true) &&
        eq.activeSessionCount == 0

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column {
            ListItem(
                modifier = Modifier
                    .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                    .toggleable(
                        value = config.enabled,
                        role = Role.Switch,
                        onValueChange = onSetEnabled,
                    ),
                headlineContent = { Text("10-Band Equalizer") },
                supportingContent = { Text(masterSupporting) },
                trailingContent = {
                    Switch(
                        checked = config.enabled,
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
                modifier = Modifier.toggleable(
                    value = config.onlyWhenAirPodsConnected,
                    role = Role.Switch,
                    onValueChange = onSetOnlyWhenAirPodsConnected,
                ),
                headlineContent = { Text("Only when AirPods connected") },
                supportingContent = {
                    Text("Automatically bypasses on Pixel speakers and other devices")
                },
                trailingContent = {
                    Switch(
                        checked = config.onlyWhenAirPodsConnected,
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
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = liveStatusLine,
                        style = MaterialTheme.typography.labelMedium,
                        color = liveStatusColor,
                        modifier = Modifier.weight(1f),
                    )
                    FilledTonalButton(
                        onClick = onReattach,
                        enabled = config.enabled,
                        modifier = Modifier.heightIn(min = 48.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                    ) {
                        Icon(
                            imageVector = PixelPodsIcons.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Reattach",
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
                AnimatedVisibility(
                    visible = showBluetoothGlobalHint,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut(),
                ) {
                    Text(
                        text = "If a Bluetooth app ignores global EQ on Pixel, pause/play once or enable 'Disable Bluetooth A2DP hardware offload' in Developer Options.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PresetsSection(
    presets: List<EqPreset>,
    activePreset: EqPreset?,
    isModified: Boolean,
    canAddCustom: Boolean,
    onSelectPreset: (String) -> Unit,
    onSaveNew: () -> Unit,
    onUpdateActive: () -> Unit,
    onRenameActive: () -> Unit,
    onDuplicateActive: () -> Unit,
    onDeleteActive: () -> Unit,
    onImportAutoEq: () -> Unit,
    onCopyEq: () -> Unit,
) {
    val isCustomActive = activePreset != null && !activePreset.isBuiltIn

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = "Presets",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 4.dp),
        )

        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(
                items = presets,
                key = { it.id },
            ) { preset ->
                val isSelected = preset.id == activePreset?.id
                FilterChip(
                    selected = isSelected,
                    onClick = { onSelectPreset(preset.id) },
                    label = {
                        Text(
                            text = if (isSelected && isModified) "${preset.name} · Edited" else preset.name,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                )
            }
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            AssistChip(
                onClick = onSaveNew,
                enabled = canAddCustom,
                leadingIcon = {
                    Icon(
                        imageVector = PixelPodsIcons.Add,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                },
                label = { Text("Save New") },
            )
            if (isCustomActive && isModified) {
                AssistChip(
                    onClick = onUpdateActive,
                    label = { Text("Update") },
                )
            }
            if (isCustomActive) {
                AssistChip(
                    onClick = onRenameActive,
                    leadingIcon = {
                        Icon(
                            imageVector = PixelPodsIcons.Edit,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    },
                    label = { Text("Rename") },
                )
            }
            if (activePreset != null) {
                AssistChip(
                    onClick = onDuplicateActive,
                    enabled = canAddCustom,
                    label = { Text("Duplicate") },
                )
            }
            if (isCustomActive) {
                AssistChip(
                    onClick = onDeleteActive,
                    leadingIcon = {
                        Icon(
                            imageVector = PixelPodsIcons.Delete,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    },
                    label = { Text("Delete") },
                )
            }
            AssistChip(
                onClick = onImportAutoEq,
                leadingIcon = {
                    Icon(
                        imageVector = PixelPodsIcons.Paste,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                },
                label = { Text("Import AutoEQ") },
            )
            AssistChip(
                onClick = onCopyEq,
                leadingIcon = {
                    Icon(
                        imageVector = PixelPodsIcons.Copy,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                },
                label = { Text("Copy EQ") },
            )
        }
    }
}

@Composable
private fun FrequencyCurveAndFadersCard(
    bandGainsDb: List<Float>,
    isActive: Boolean,
    onBandGainChange: (bandIndex: Int, gainDb: Float) -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = "Frequency Response",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "Drag or tap bands · double-tap to reset to 0.0 dB",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            FrequencyResponseCurveCanvas(
                bandGainsDb = bandGainsDb,
                isActive = isActive,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(140.dp),
            )

            HorizontalDivider(
                modifier = Modifier.padding(horizontal = 4.dp),
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
            )

            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                contentPadding = PaddingValues(horizontal = 2.dp),
            ) {
                items(
                    count = EQ_BAND_COUNT,
                    key = { index -> index },
                ) { bandIndex ->
                    val gain = bandGainsDb.getOrElse(bandIndex) { 0f }
                    VerticalBandFader(
                        bandIndex = bandIndex,
                        frequencyLabel = EQ_BAND_LABELS[bandIndex],
                        gainDb = gain,
                        isActive = isActive,
                        onGainChange = { nextGain -> onBandGainChange(bandIndex, nextGain) },
                    )
                }
            }
        }
    }
}

@Composable
private fun FrequencyResponseCurveCanvas(
    bandGainsDb: List<Float>,
    isActive: Boolean,
    modifier: Modifier = Modifier,
) {
    val curveColor = if (isActive) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    val surfaceColor = MaterialTheme.colorScheme.surfaceContainerLow
    val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
    val zeroLineColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.75f)
    val axisLabelStyle = MaterialTheme.typography.labelSmall.copy(
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    val textMeasurer = rememberTextMeasurer()

    val gridDbValues = remember { listOf(12f, 6f, 0f, -6f, -12f) }
    val gridLabels = remember { listOf("+12", "+6", "0", "-6", "-12") }

    Canvas(
        modifier = modifier.clearAndSetSemantics {
            contentDescription = "10-band frequency response curve"
        },
    ) {
        val measuredLabels = gridLabels.map { label ->
            textMeasurer.measure(text = label, style = axisLabelStyle)
        }
        val maxLabelWidth = measuredLabels.maxOfOrNull { it.size.width }?.toFloat() ?: 0f
        val leftPad = maxLabelWidth + 8.dp.toPx()
        val rightPad = 8.dp.toPx()
        val topPad = 10.dp.toPx()
        val bottomPad = 10.dp.toPx()

        val plotWidth = (size.width - leftPad - rightPad).coerceAtLeast(1f)
        val plotHeight = (size.height - topPad - bottomPad).coerceAtLeast(1f)

        fun gainToY(db: Float): Float {
            val clamped = db.coerceIn(EqEngine.MIN_GAIN_DB, EqEngine.MAX_GAIN_DB)
            val fraction = (EqEngine.MAX_GAIN_DB - clamped) /
                (EqEngine.MAX_GAIN_DB - EqEngine.MIN_GAIN_DB)
            return topPad + fraction * plotHeight
        }

        val zeroY = gainToY(0f)

        // Horizontal grid lines & tabular dB labels
        gridDbValues.forEachIndexed { idx, db ->
            val y = gainToY(db)
            val isZero = db == 0f
            drawLine(
                color = if (isZero) zeroLineColor else gridColor,
                start = Offset(leftPad, y),
                end = Offset(size.width - rightPad, y),
                strokeWidth = if (isZero) 1.5.dp.toPx() else 1.dp.toPx(),
            )
            val layout = measuredLabels[idx]
            val labelX = (maxLabelWidth - layout.size.width).coerceAtLeast(0f)
            val labelY = (y - layout.size.height / 2f)
                .coerceIn(0f, (size.height - layout.size.height).coerceAtLeast(0f))
            drawText(
                textLayoutResult = layout,
                topLeft = Offset(labelX, labelY),
            )
        }

        val count = EQ_BAND_COUNT
        val xs = FloatArray(count) { i ->
            leftPad + (i.toFloat() / (count - 1).toFloat()) * plotWidth
        }
        val ys = FloatArray(count) { i ->
            gainToY(bandGainsDb.getOrElse(i) { 0f })
        }

        // Fritsch-Carlson monotone cubic spline tangents (smooth with zero overshoot past ±12 dB)
        val secants = FloatArray(count - 1) { i ->
            val dx = (xs[i + 1] - xs[i]).coerceAtLeast(1f)
            (ys[i + 1] - ys[i]) / dx
        }
        val tangents = FloatArray(count)
        tangents[0] = secants[0]
        tangents[count - 1] = secants[count - 2]
        for (i in 1 until count - 1) {
            tangents[i] = if (secants[i - 1] * secants[i] <= 0f) {
                0f
            } else {
                (secants[i - 1] + secants[i]) * 0.5f
            }
        }
        for (i in 0 until count - 1) {
            val d = secants[i]
            if (abs(d) < 1e-5f) {
                tangents[i] = 0f
                tangents[i + 1] = 0f
            } else {
                val a = tangents[i] / d
                val b = tangents[i + 1] / d
                val norm = hypot(a, b)
                if (norm > 3f) {
                    val scale = 3f / norm
                    tangents[i] = scale * a * d
                    tangents[i + 1] = scale * b * d
                }
            }
        }

        val strokePath = Path().apply {
            moveTo(xs[0], ys[0])
            for (i in 0 until count - 1) {
                val dx = xs[i + 1] - xs[i]
                cubicTo(
                    x1 = xs[i] + dx / 3f,
                    y1 = ys[i] + tangents[i] * dx / 3f,
                    x2 = xs[i + 1] - dx / 3f,
                    y2 = ys[i + 1] - tangents[i + 1] * dx / 3f,
                    x3 = xs[i + 1],
                    y3 = ys[i + 1],
                )
            }
        }

        val fillPath = Path().apply {
            addPath(strokePath)
            lineTo(xs[count - 1], zeroY)
            lineTo(xs[0], zeroY)
            close()
        }

        drawPath(
            path = fillPath,
            brush = Brush.verticalGradient(
                colorStops = arrayOf(
                    0.0f to curveColor.copy(alpha = 0.16f),
                    0.5f to curveColor.copy(alpha = 0.04f),
                    1.0f to curveColor.copy(alpha = 0.16f),
                ),
                startY = topPad,
                endY = topPad + plotHeight,
            ),
        )

        drawPath(
            path = strokePath,
            color = curveColor,
            style = Stroke(
                width = 2.4.dp.toPx(),
                cap = StrokeCap.Round,
                join = StrokeJoin.Round,
            ),
        )

        val outerDotRadius = 4.5.dp.toPx()
        val innerDotRadius = 3.dp.toPx()
        for (i in 0 until count) {
            val center = Offset(xs[i], ys[i])
            drawCircle(color = surfaceColor, radius = outerDotRadius, center = center)
            drawCircle(color = curveColor, radius = innerDotRadius, center = center)
        }
    }
}

@Composable
private fun VerticalBandFader(
    bandIndex: Int,
    frequencyLabel: String,
    gainDb: Float,
    isActive: Boolean,
    onGainChange: (Float) -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    var dragGain by remember(bandIndex) { mutableStateOf<Float?>(null) }
    val displayGain = dragGain ?: gainDb
    val latestOnGainChange by rememberUpdatedState(onGainChange)

    val activeColor = if (isActive) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    val trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
    val zeroTickColor = MaterialTheme.colorScheme.outlineVariant
    val haloColor = MaterialTheme.colorScheme.surfaceContainerLow
    val thumbCoreColor = if (isActive) {
        MaterialTheme.colorScheme.onPrimary
    } else {
        MaterialTheme.colorScheme.surfaceContainerLow
    }

    val isModifiedBand = abs(displayGain) > 0.05f

    Column(
        modifier = Modifier.width(52.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = formatSignedDb(displayGain),
            style = MaterialTheme.typography.labelSmall,
            color = if (isModifiedBand && isActive) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Clip,
        )

        Box(
            modifier = Modifier
                .width(52.dp)
                .height(156.dp)
                .semantics {
                    contentDescription = "$frequencyLabel Hz band"
                    stateDescription = "${formatSignedDb(displayGain)} dB"
                    progressBarRangeInfo = ProgressBarRangeInfo(
                        current = displayGain,
                        range = EqEngine.MIN_GAIN_DB..EqEngine.MAX_GAIN_DB,
                        steps = 47,
                    )
                    setProgress { targetValue ->
                        val snapped = snapHalfDb(targetValue)
                        latestOnGainChange(snapped)
                        true
                    }
                }
                .pointerInput(bandIndex) {
                    val padPx = 12.dp.toPx()
                    fun yToSnappedGain(y: Float): Float {
                        val usable = (size.height - 2f * padPx).coerceAtLeast(1f)
                        val fraction = ((y - padPx) / usable).coerceIn(0f, 1f)
                        val raw = EqEngine.MAX_GAIN_DB -
                            fraction * (EqEngine.MAX_GAIN_DB - EqEngine.MIN_GAIN_DB)
                        return snapHalfDb(raw)
                    }

                    detectTapGestures(
                        onDoubleTap = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            dragGain = null
                            latestOnGainChange(0f)
                        },
                        onTap = { offset ->
                            val snapped = yToSnappedGain(offset.y)
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            latestOnGainChange(snapped)
                        },
                    )
                }
                .pointerInput(bandIndex) {
                    val padPx = 12.dp.toPx()
                    var lastSent = Float.NaN
                    fun yToSnappedGain(y: Float): Float {
                        val usable = (size.height - 2f * padPx).coerceAtLeast(1f)
                        val fraction = ((y - padPx) / usable).coerceIn(0f, 1f)
                        val raw = EqEngine.MAX_GAIN_DB -
                            fraction * (EqEngine.MAX_GAIN_DB - EqEngine.MIN_GAIN_DB)
                        return snapHalfDb(raw)
                    }

                    detectVerticalDragGestures(
                        onDragStart = { offset ->
                            val snapped = yToSnappedGain(offset.y)
                            dragGain = snapped
                            lastSent = snapped
                            latestOnGainChange(snapped)
                        },
                        onVerticalDrag = { change, _ ->
                            change.consume()
                            val snapped = yToSnappedGain(change.position.y)
                            dragGain = snapped
                            if (snapped != lastSent) {
                                if (snapped == 0f) {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                                lastSent = snapped
                                latestOnGainChange(snapped)
                            }
                        },
                        onDragEnd = { dragGain = null },
                        onDragCancel = { dragGain = null },
                    )
                },
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val padPx = 12.dp.toPx()
                val usableHeight = (size.height - 2f * padPx).coerceAtLeast(1f)
                val centerX = size.width / 2f
                val trackWidth = 6.dp.toPx()
                val trackRadius = CornerRadius(trackWidth / 2f, trackWidth / 2f)
                val zeroY = padPx + usableHeight * 0.5f

                val fraction = ((EqEngine.MAX_GAIN_DB - displayGain) /
                    (EqEngine.MAX_GAIN_DB - EqEngine.MIN_GAIN_DB)).coerceIn(0f, 1f)
                val thumbY = padPx + fraction * usableHeight

                // Center 0 dB reference tick
                val tickHalf = 9.dp.toPx()
                drawLine(
                    color = zeroTickColor,
                    start = Offset(centerX - tickHalf, zeroY),
                    end = Offset(centerX + tickHalf, zeroY),
                    strokeWidth = 1.5.dp.toPx(),
                    cap = StrokeCap.Round,
                )

                // Full vertical tonal track
                drawRoundRect(
                    color = trackColor,
                    topLeft = Offset(centerX - trackWidth / 2f, padPx),
                    size = Size(trackWidth, usableHeight),
                    cornerRadius = trackRadius,
                )

                // Active fill from 0 dB baseline to thumb
                val fillTop = minOf(zeroY, thumbY)
                val fillHeight = abs(thumbY - zeroY)
                if (fillHeight > 0.5f) {
                    drawRoundRect(
                        color = activeColor,
                        topLeft = Offset(centerX - trackWidth / 2f, fillTop),
                        size = Size(trackWidth, fillHeight),
                        cornerRadius = trackRadius,
                    )
                }

                // Thumb circle (18dp diameter)
                val thumbRadius = 9.dp.toPx()
                val thumbCenter = Offset(centerX, thumbY)
                if (dragGain != null) {
                    drawCircle(
                        color = haloColor,
                        radius = 11.5.dp.toPx(),
                        center = thumbCenter,
                    )
                }
                drawCircle(
                    color = activeColor,
                    radius = thumbRadius,
                    center = thumbCenter,
                )
                drawCircle(
                    color = thumbCoreColor,
                    radius = 2.5.dp.toPx(),
                    center = thumbCenter,
                )
            }
        }

        Text(
            text = frequencyLabel,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Clip,
        )
    }
}

@Composable
private fun PreampAndLimiterCard(
    config: EqConfig,
    onSetAutoPreamp: (Boolean) -> Unit,
    onSetManualPreamp: (Float) -> Unit,
    onSetLimiterEnabled: (Boolean) -> Unit,
) {
    val effectivePreamp = remember(config.autoPreampEnabled, config.manualPreampDb, config.bandGainsDb) {
        EqEngine.effectivePreampDb(config)
    }
    var manualSliderPos by remember(config.manualPreampDb) {
        mutableFloatStateOf(config.manualPreampDb)
    }

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = "Preamp & Headroom",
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
                        .toggleable(
                            value = config.autoPreampEnabled,
                            role = Role.Switch,
                            onValueChange = onSetAutoPreamp,
                        ),
                    headlineContent = { Text("Auto-preamp headroom") },
                    supportingContent = {
                        Text(
                            when {
                                !config.autoPreampEnabled ->
                                    "Manual ${formatSignedDb(effectivePreamp)} dB preamp active"
                                effectivePreamp < 0f ->
                                    "Auto ${formatSignedDb(effectivePreamp)} dB headroom to prevent clipping"
                                else ->
                                    "Auto 0.0 dB · no boost clipping detected"
                            },
                        )
                    },
                    trailingContent = {
                        Switch(
                            checked = config.autoPreampEnabled,
                            onCheckedChange = null,
                        )
                    },
                    colors = ListItemDefaults.colors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    ),
                )

                AnimatedVisibility(
                    visible = !config.autoPreampEnabled,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 16.dp, bottom = 10.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Manual Preamp",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = "${formatSignedDb(snapHalfPreampDb(manualSliderPos))} dB",
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontFeatureSettings = "tnum",
                                ),
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        Slider(
                            value = manualSliderPos,
                            onValueChange = { manualSliderPos = it },
                            onValueChangeFinished = {
                                val snapped = snapHalfPreampDb(manualSliderPos)
                                manualSliderPos = snapped
                                onSetManualPreamp(snapped)
                            },
                            valueRange = EqEngine.MIN_PREAMP_DB..EqEngine.MAX_PREAMP_DB,
                        )
                    }
                }

                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                )

                ListItem(
                    modifier = Modifier
                        .clip(RoundedCornerShape(bottomStart = 24.dp, bottomEnd = 24.dp))
                        .toggleable(
                            value = config.limiterEnabled,
                            role = Role.Switch,
                            onValueChange = onSetLimiterEnabled,
                        ),
                    headlineContent = { Text("Anti-clipping limiter") },
                    supportingContent = {
                        Text("Soft-limits peaks at 0 dBFS to prevent distortion")
                    },
                    trailingContent = {
                        Switch(
                            checked = config.limiterEnabled,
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

@Composable
private fun HardwareEqCard(
    isAapConnected: Boolean,
    enabled: Boolean,
    low: Int,
    mid: Int,
    high: Int,
    onHardwareEqChange: (enabled: Boolean, low: Int, mid: Int, high: Int) -> Unit,
) {
    var lowPos by remember(low) { mutableFloatStateOf(low.toFloat()) }
    var midPos by remember(mid) { mutableFloatStateOf(mid.toFloat()) }
    var highPos by remember(high) { mutableFloatStateOf(high.toFloat()) }

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = "AirPods Hardware EQ",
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
                        .clip(
                            if (enabled) {
                                RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
                            } else {
                                RoundedCornerShape(24.dp)
                            },
                        )
                        .toggleable(
                            value = enabled,
                            enabled = isAapConnected,
                            role = Role.Switch,
                            onValueChange = { nextEnabled ->
                                onHardwareEqChange(
                                    nextEnabled,
                                    lowPos.roundToInt(),
                                    midPos.roundToInt(),
                                    highPos.roundToInt(),
                                )
                            },
                        ),
                    headlineContent = { Text("AirPods Hardware EQ (3-Band)") },
                    supportingContent = {
                        Text("Built-in AirPods DSP · requires firmware 9A+")
                    },
                    trailingContent = {
                        Switch(
                            checked = enabled,
                            enabled = isAapConnected,
                            onCheckedChange = null,
                        )
                    },
                    colors = ListItemDefaults.colors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    ),
                )

                AnimatedVisibility(
                    visible = enabled,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        HorizontalDivider(
                            modifier = Modifier.padding(bottom = 8.dp),
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                        )
                        HardwareBandSlider(
                            label = "Low",
                            value = lowPos,
                            enabled = isAapConnected,
                            onValueChange = { lowPos = it },
                            onValueChangeFinished = {
                                onHardwareEqChange(
                                    true,
                                    lowPos.roundToInt(),
                                    midPos.roundToInt(),
                                    highPos.roundToInt(),
                                )
                            },
                        )
                        HardwareBandSlider(
                            label = "Mid",
                            value = midPos,
                            enabled = isAapConnected,
                            onValueChange = { midPos = it },
                            onValueChangeFinished = {
                                onHardwareEqChange(
                                    true,
                                    lowPos.roundToInt(),
                                    midPos.roundToInt(),
                                    highPos.roundToInt(),
                                )
                            },
                        )
                        HardwareBandSlider(
                            label = "High",
                            value = highPos,
                            enabled = isAapConnected,
                            onValueChange = { highPos = it },
                            onValueChangeFinished = {
                                onHardwareEqChange(
                                    true,
                                    lowPos.roundToInt(),
                                    midPos.roundToInt(),
                                    highPos.roundToInt(),
                                )
                            },
                        )
                        if (lowPos.roundToInt() != 50 ||
                            midPos.roundToInt() != 50 ||
                            highPos.roundToInt() != 50
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End,
                            ) {
                                TextButton(
                                    onClick = {
                                        lowPos = 50f
                                        midPos = 50f
                                        highPos = 50f
                                        onHardwareEqChange(true, 50, 50, 50)
                                    },
                                    enabled = isAapConnected,
                                    modifier = Modifier.heightIn(min = 48.dp),
                                ) {
                                    Text("Reset to Neutral (50)")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HardwareBandSlider(
    label: String,
    value: Float,
    enabled: Boolean,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
) {
    val intVal = value.roundToInt()
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = if (intVal == 50) "50 · Neutral" else "$intVal",
                style = MaterialTheme.typography.labelMedium,
                color = if (intVal == 50) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.primary
                },
            )
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            onValueChangeFinished = onValueChangeFinished,
            valueRange = 0f..100f,
            enabled = enabled,
        )
    }
}

@Composable
private fun SavePresetDialog(
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var draft by remember { mutableStateOf("") }
    val valid = draft.trim().isNotEmpty() && draft.trim().length <= EqEngine.MAX_PRESET_NAME_LEN

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Save Equalizer Preset") },
        text = {
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it.take(EqEngine.MAX_PRESET_NAME_LEN) },
                label = { Text("Preset name") },
                singleLine = true,
                isError = draft.isNotEmpty() && !valid,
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

@Composable
private fun RenamePresetDialog(
    currentName: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var draft by remember(currentName) { mutableStateOf(currentName) }
    val valid = draft.trim().isNotEmpty() && draft.trim().length <= EqEngine.MAX_PRESET_NAME_LEN

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Rename Preset") },
        text = {
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it.take(EqEngine.MAX_PRESET_NAME_LEN) },
                label = { Text("Preset name") },
                singleLine = true,
                isError = !valid,
            )
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(draft) },
                enabled = valid,
            ) {
                Text("Rename")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}

@Composable
private fun DeletePresetDialog(
    presetName: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Delete \"$presetName\"?") },
        text = {
            Text("This custom equalizer preset will be permanently removed.")
        },
        confirmButton = {
            Button(onClick = onConfirm) {
                Text("Delete")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}

@Composable
private fun ImportAutoEqDialog(
    onReadClipboard: () -> String,
    onConfirm: (rawText: String, suggestedName: String) -> Unit,
    onDismiss: () -> Unit,
) {
    var nameDraft by remember { mutableStateOf("") }
    var rawText by remember { mutableStateOf("") }
    val parsed = remember(rawText) { EqEngine.parseGraphicEq(rawText) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Import AutoEQ / Wavelet") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = nameDraft,
                    onValueChange = { nameDraft = it.take(EqEngine.MAX_PRESET_NAME_LEN) },
                    label = { Text("Preset name (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = rawText,
                    onValueChange = { rawText = it },
                    label = { Text("GraphicEQ text") },
                    placeholder = { Text("GraphicEQ: 25 0.0; 40 1.2; ...") },
                    textStyle = MonospaceTelemetryStyle,
                    minLines = 3,
                    maxLines = 5,
                    isError = rawText.isNotBlank() && parsed == null,
                    supportingText = if (rawText.isNotBlank() && parsed == null) {
                        { Text("Expected frequency/gain pairs (e.g. GraphicEQ: 31 2.0; 62 1.5)") }
                    } else {
                        null
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                TextButton(
                    onClick = {
                        val pasted = onReadClipboard()
                        if (pasted.isNotBlank()) {
                            rawText = pasted
                        }
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Icon(
                        imageVector = PixelPodsIcons.Paste,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Paste from clipboard")
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(rawText, nameDraft) },
                enabled = parsed != null,
            ) {
                Text("Import")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}

@Composable
private fun eqStatusColor(status: EqAttachmentStatus) = when (status) {
    EqAttachmentStatus.ACTIVE_GLOBAL,
    EqAttachmentStatus.ACTIVE_SESSION,
    EqAttachmentStatus.ACTIVE_HYBRID,
    -> MaterialTheme.colorScheme.tertiary
    EqAttachmentStatus.WAITING_FOR_AIRPODS -> MaterialTheme.colorScheme.primary
    EqAttachmentStatus.UNAVAILABLE -> MaterialTheme.colorScheme.error
    EqAttachmentStatus.INACTIVE -> MaterialTheme.colorScheme.onSurfaceVariant
}

private fun snapHalfDb(db: Float): Float {
    val snapped = (db * 2f).roundToInt() / 2f
    return EqEngine.sanitizeGain(snapped)
}

private fun snapHalfPreampDb(db: Float): Float {
    val snapped = (db * 2f).roundToInt() / 2f
    return EqEngine.sanitizePreamp(snapped)
}

private fun formatSignedDb(db: Float): String {
    val clean = if (abs(db) < 0.05f) 0f else db
    return when {
        clean > 0f -> String.format(Locale.US, "+%.1f", clean)
        clean < 0f -> String.format(Locale.US, "−%.1f", abs(clean))
        else -> "0.0"
    }
}
