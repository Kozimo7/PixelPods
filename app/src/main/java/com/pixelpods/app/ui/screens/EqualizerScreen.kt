package com.pixelpods.app.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.graphics.Color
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
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.pixelpods.app.model.BUILTIN_FLAT_ID
import com.pixelpods.app.model.EQ_BAND_COUNT
import com.pixelpods.app.model.EQ_BAND_DESCRIPTIONS
import com.pixelpods.app.model.EQ_BAND_LABELS
import com.pixelpods.app.model.EQ_CENTER_FREQUENCIES_HZ
import com.pixelpods.app.model.EqAction
import com.pixelpods.app.model.EqAttachmentStatus
import com.pixelpods.app.model.EqConfig
import com.pixelpods.app.model.EqPreset
import com.pixelpods.app.model.EqPresetCategory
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
    var editingBandIndex by remember { mutableStateOf<Int?>(null) }

    val allPresets = remember(config.customPresets) { EqEngine.allPresets(config) }
    val activePreset = remember(config.activePresetId, config.customPresets) {
        EqEngine.findPreset(config, config.activePresetId)
    }
    val isModified = remember(config.activePresetId, config.bandGainsDb, config.customPresets) {
        EqEngine.isModifiedFromActivePreset(config)
    }
    val isFlat = remember(config.activePresetId, config.bandGainsDb) {
        config.activePresetId == BUILTIN_FLAT_ID &&
            config.bandGainsDb.all { abs(it) <= 0.04f }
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
                    onBandClick = { bandIndex -> editingBandIndex = bandIndex },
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

    val openBandIndex = editingBandIndex
    if (openBandIndex != null) {
        BandEditorDialog(
            bandIndex = openBandIndex,
            bandGainsDb = config.bandGainsDb,
            isActive = isEffectVisuallyActive,
            onSelectBand = { editingBandIndex = it },
            onBandGainChange = { bandIndex, gainDb ->
                onEqAction(EqAction.SetBandGain(bandIndex, gainDb))
            },
            onDismiss = { editingBandIndex = null },
        )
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
    // null represents "All" presets in the 2-column grid
    var selectedCategory by remember {
        mutableStateOf<EqPresetCategory?>(activePreset?.category ?: EqPresetCategory.SIGNATURE)
    }

    val counts = remember(presets) {
        EqPresetCategory.entries.associateWith { cat -> presets.count { it.category == cat } }
    }
    val visiblePresets = remember(presets, selectedCategory) {
        if (selectedCategory == null) {
            presets
        } else {
            presets.filter { it.category == selectedCategory }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Presets",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (activePreset != null) {
                Text(
                    text = if (isModified) "${activePreset.name} · Edited" else activePreset.name,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        // Wrapped category selector — zero horizontal scrolling
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            EqPresetCategory.entries.forEach { category ->
                val count = counts[category] ?: 0
                FilterChip(
                    selected = selectedCategory == category,
                    onClick = { selectedCategory = category },
                    label = {
                        Text(
                            text = "${category.label} ($count)",
                            maxLines = 1,
                        )
                    },
                )
            }
            FilterChip(
                selected = selectedCategory == null,
                onClick = { selectedCategory = null },
                label = {
                    Text(
                        text = "All (${presets.size})",
                        maxLines = 1,
                    )
                },
            )
        }

        // 2-column flat tonal preset grid with mini frequency-response previews
        if (visiblePresets.isEmpty()) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "No custom presets yet. Tap Save New or Import AutoEQ below.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                )
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                visiblePresets.chunked(2).forEach { rowPresets ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        rowPresets.forEach { preset ->
                            val isSelected = preset.id == activePreset?.id
                            PresetGridTile(
                                preset = preset,
                                isSelected = isSelected,
                                isModified = isSelected && isModified,
                                showCategory = selectedCategory == null,
                                onClick = { onSelectPreset(preset.id) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        if (rowPresets.size == 1) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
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
private fun PresetGridTile(
    preset: EqPreset,
    isSelected: Boolean,
    isModified: Boolean,
    showCategory: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val containerColor = if (isSelected) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerLow
    }
    val titleColor = if (isSelected) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val metaColor = if (isSelected) {
        MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    val curveColor = if (isSelected) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = containerColor,
        modifier = modifier
            .heightIn(min = 66.dp)
            .clip(RoundedCornerShape(18.dp))
            .clickable(role = Role.RadioButton, onClick = onClick)
            .semantics {
                selected = isSelected
            },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = preset.name,
                    style = MaterialTheme.typography.titleSmall,
                    color = titleColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (isModified) {
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "Edited",
                        style = MaterialTheme.typography.labelSmall,
                        color = metaColor,
                        maxLines = 1,
                    )
                } else if (showCategory) {
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = when (preset.category) {
                            EqPresetCategory.SIGNATURE -> "Sig"
                            EqPresetCategory.GENRES -> "Genre"
                            EqPresetCategory.SPOKEN -> "Voice"
                            EqPresetCategory.CUSTOM -> "Custom"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = metaColor,
                        maxLines = 1,
                    )
                }
            }
            MiniPresetCurve(
                gainsDb = preset.bandGainsDb,
                curveColor = curveColor,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(22.dp),
            )
        }
    }
}

@Composable
private fun MiniPresetCurve(
    gainsDb: List<Float>,
    curveColor: Color,
    modifier: Modifier = Modifier,
) {
    val zeroLineColor = curveColor.copy(alpha = 0.25f)
    Canvas(modifier = modifier) {
        val count = EQ_BAND_COUNT
        val padY = 2.dp.toPx()
        val usableH = (size.height - 2f * padY).coerceAtLeast(1f)
        val zeroY = padY + usableH * 0.5f

        drawLine(
            color = zeroLineColor,
            start = Offset(0f, zeroY),
            end = Offset(size.width, zeroY),
            strokeWidth = 1.dp.toPx(),
        )

        val xs = FloatArray(count) { i -> (i.toFloat() / (count - 1).toFloat()) * size.width }
        val ys = FloatArray(count) { i ->
            val gain = gainsDb.getOrElse(i) { 0f }.coerceIn(EqEngine.MIN_GAIN_DB, EqEngine.MAX_GAIN_DB)
            // Scale slightly tighter (±6 dB) so subtle genre curves read clearly at thumbnail size
            val visualRange = 7f
            val normalized = (gain / visualRange).coerceIn(-1f, 1f)
            zeroY - normalized * (usableH * 0.48f)
        }

        val path = Path().apply {
            moveTo(xs[0], ys[0])
            for (i in 0 until count - 1) {
                val midX = (xs[i] + xs[i + 1]) * 0.5f
                cubicTo(midX, ys[i], midX, ys[i + 1], xs[i + 1], ys[i + 1])
            }
        }
        drawPath(
            path = path,
            color = curveColor,
            style = Stroke(
                width = 1.75.dp.toPx(),
                cap = StrokeCap.Round,
                join = StrokeJoin.Round,
            ),
        )
    }
}

@Composable
private fun FrequencyCurveAndFadersCard(
    bandGainsDb: List<Float>,
    isActive: Boolean,
    onBandGainChange: (bandIndex: Int, gainDb: Float) -> Unit,
    onBandClick: (bandIndex: Int) -> Unit,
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
                    text = "Tap any band for 0.1 dB fine-tuning · drag faders vertically",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            FrequencyResponseCurveCanvas(
                bandGainsDb = bandGainsDb,
                isActive = isActive,
                onBandClick = onBandClick,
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
                        onClickBand = { onBandClick(bandIndex) },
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
    onBandClick: (Int) -> Unit,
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
    val latestOnBandClick by rememberUpdatedState(onBandClick)

    val gridDbValues = remember { listOf(12f, 6f, 0f, -6f, -12f) }
    val gridLabels = remember { listOf("+12", "+6", "0", "-6", "-12") }
    val maxLabelWidthPx = remember(textMeasurer, axisLabelStyle) {
        gridLabels.maxOfOrNull { label ->
            textMeasurer.measure(text = label, style = axisLabelStyle).size.width
        }?.toFloat() ?: 0f
    }

    Canvas(
        modifier = modifier
            .pointerInput(maxLabelWidthPx) {
                detectTapGestures { offset ->
                    val leftPad = maxLabelWidthPx + 8.dp.toPx()
                    val rightPad = 8.dp.toPx()
                    val plotWidth = (size.width - leftPad - rightPad).coerceAtLeast(1f)
                    val normalized = ((offset.x - leftPad) / plotWidth).coerceIn(0f, 1f)
                    val nearestBand = (normalized * (EQ_BAND_COUNT - 1))
                        .roundToInt()
                        .coerceIn(0, EQ_BAND_COUNT - 1)
                    latestOnBandClick(nearestBand)
                }
            }
            .clearAndSetSemantics {
                contentDescription = "10-band frequency response curve. Tap to edit a band."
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
    onClickBand: () -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    var dragGain by remember(bandIndex) { mutableStateOf<Float?>(null) }
    val displayGain = dragGain ?: gainDb
    val latestOnGainChange by rememberUpdatedState(onGainChange)
    val latestOnClickBand by rememberUpdatedState(onClickBand)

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

    val isModifiedBand = abs(displayGain) > 0.04f

    Column(
        modifier = Modifier
            .width(52.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(
                role = Role.Button,
                onClickLabel = "Edit $frequencyLabel Hz band",
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    latestOnClickBand()
                },
            )
            .padding(vertical = 4.dp),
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
                        steps = 239,
                    )
                    setProgress { targetValue ->
                        val snapped = snapTenthDb(targetValue)
                        latestOnGainChange(snapped)
                        true
                    }
                }
                .pointerInput(bandIndex) {
                    val padPx = 12.dp.toPx()
                    var lastSent = Float.NaN
                    fun yToSnappedGain(y: Float): Float {
                        val usable = (size.height - 2f * padPx).coerceAtLeast(1f)
                        val fraction = ((y - padPx) / usable).coerceIn(0f, 1f)
                        val raw = EqEngine.MAX_GAIN_DB -
                            fraction * (EqEngine.MAX_GAIN_DB - EqEngine.MIN_GAIN_DB)
                        return snapTenthDb(raw)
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
                                text = "${formatSignedDb(snapTenthPreampDb(manualSliderPos))} dB",
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontFeatureSettings = "tnum",
                                ),
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        Slider(
                            value = manualSliderPos,
                            onValueChange = { manualSliderPos = snapTenthPreampDb(it) },
                            onValueChangeFinished = {
                                val snapped = snapTenthPreampDb(manualSliderPos)
                                manualSliderPos = snapped
                                onSetManualPreamp(snapped)
                            },
                            valueRange = EqEngine.MIN_PREAMP_DB..EqEngine.MAX_PREAMP_DB,
                            steps = 179,
                        )
                        DbNudgeRow(
                            currentDb = snapTenthPreampDb(manualSliderPos),
                            minDb = EqEngine.MIN_PREAMP_DB,
                            maxDb = EqEngine.MAX_PREAMP_DB,
                            onSetDb = { next ->
                                val snapped = snapTenthPreampDb(next)
                                manualSliderPos = snapped
                                onSetManualPreamp(snapped)
                            },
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BandEditorDialog(
    bandIndex: Int,
    bandGainsDb: List<Float>,
    isActive: Boolean,
    onSelectBand: (Int) -> Unit,
    onBandGainChange: (bandIndex: Int, gainDb: Float) -> Unit,
    onDismiss: () -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    val safeIndex = bandIndex.coerceIn(0, EQ_BAND_COUNT - 1)
    val freqHz = EQ_CENTER_FREQUENCIES_HZ[safeIndex]
    val freqLabel = if (freqHz >= 1000) "${freqHz / 1000} kHz" else "$freqHz Hz"
    val roleLabel = EQ_BAND_DESCRIPTIONS.getOrElse(safeIndex) { "" }
    val currentGain = snapTenthDb(bandGainsDb.getOrElse(safeIndex) { 0f })
    var sliderPos by remember(safeIndex) { mutableFloatStateOf(currentGain) }
    LaunchedEffect(safeIndex, currentGain) {
        if (abs(sliderPos - currentGain) > 0.04f) {
            sliderPos = currentGain
        }
    }

    val gainColor = when {
        abs(sliderPos) <= 0.04f -> MaterialTheme.colorScheme.onSurfaceVariant
        isActive -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurface
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                IconButton(
                    onClick = { onSelectBand(safeIndex - 1) },
                    enabled = safeIndex > 0,
                ) {
                    Icon(
                        imageVector = PixelPodsIcons.ArrowBack,
                        contentDescription = "Previous band",
                    )
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = freqLabel,
                        style = MaterialTheme.typography.titleLarge,
                    )
                    if (roleLabel.isNotEmpty()) {
                        Text(
                            text = roleLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                IconButton(
                    onClick = { onSelectBand(safeIndex + 1) },
                    enabled = safeIndex < EQ_BAND_COUNT - 1,
                ) {
                    Icon(
                        imageVector = PixelPodsIcons.ChevronRight,
                        contentDescription = "Next band",
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "${formatSignedDb(sliderPos)} dB",
                    style = MaterialTheme.typography.headlineSmall,
                    color = gainColor,
                )

                Slider(
                    value = sliderPos,
                    onValueChange = { raw ->
                        val snapped = snapTenthDb(raw)
                        if (snapped != sliderPos) {
                            if (snapped == 0f) {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                            sliderPos = snapped
                            onBandGainChange(safeIndex, snapped)
                        }
                    },
                    valueRange = EqEngine.MIN_GAIN_DB..EqEngine.MAX_GAIN_DB,
                    steps = 239,
                    modifier = Modifier.fillMaxWidth(),
                )

                DbNudgeRow(
                    currentDb = sliderPos,
                    minDb = EqEngine.MIN_GAIN_DB,
                    maxDb = EqEngine.MAX_GAIN_DB,
                    onSetDb = { next ->
                        val snapped = snapTenthDb(next)
                        sliderPos = snapped
                        onBandGainChange(safeIndex, snapped)
                    },
                )

                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                )

                // Quick-jump band strip so users can step across all 10 bands inside the modal
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    for (idx in 0 until EQ_BAND_COUNT) {
                        val selected = idx == safeIndex
                        val pillBg = if (selected) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHighest
                        }
                        val pillFg = if (selected) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                        Box(
                            modifier = Modifier
                                .heightIn(min = 38.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(pillBg)
                                .clickable(role = Role.Tab) { onSelectBand(idx) }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = EQ_BAND_LABELS[idx],
                                style = MaterialTheme.typography.labelSmall,
                                color = pillFg,
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) {
                Text("Done")
            }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DbNudgeRow(
    currentDb: Float,
    minDb: Float,
    maxDb: Float,
    onSetDb: (Float) -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        val deltas = listOf(-1.0f to "−1.0", -0.1f to "−0.1")
        deltas.forEach { (delta, label) ->
            val enabled = currentDb > minDb + 0.04f
            FilledTonalButton(
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onSetDb((currentDb + delta).coerceIn(minDb, maxDb))
                },
                enabled = enabled,
                modifier = Modifier.heightIn(min = 48.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
        FilledTonalButton(
            onClick = {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onSetDb(0f)
            },
            enabled = abs(currentDb) > 0.04f,
            modifier = Modifier.heightIn(min = 48.dp),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
        ) {
            Text(
                text = "0.0",
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                softWrap = false,
            )
        }
        val posDeltas = listOf(0.1f to "+0.1", 1.0f to "+1.0")
        posDeltas.forEach { (delta, label) ->
            val enabled = currentDb < maxDb - 0.04f
            FilledTonalButton(
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onSetDb((currentDb + delta).coerceIn(minDb, maxDb))
                },
                enabled = enabled,
                modifier = Modifier.heightIn(min = 48.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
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

private fun snapTenthDb(db: Float): Float = EqEngine.sanitizeGain(db)

private fun snapTenthPreampDb(db: Float): Float = EqEngine.sanitizePreamp(db)

private fun formatSignedDb(db: Float): String {
    val clean = if (abs(db) < 0.04f) 0f else db
    return when {
        clean > 0f -> String.format(Locale.US, "+%.1f", clean)
        clean < 0f -> String.format(Locale.US, "−%.1f", abs(clean))
        else -> "0.0"
    }
}
