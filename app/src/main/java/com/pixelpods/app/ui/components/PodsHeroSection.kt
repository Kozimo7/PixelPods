package com.pixelpods.app.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pixelpods.app.model.BatteryReading
import com.pixelpods.app.model.CaseLidState
import com.pixelpods.app.model.CaseOccupancy
import com.pixelpods.app.model.EarPlacement
import com.pixelpods.app.model.PodsTelemetry
import com.pixelpods.app.model.TelemetrySource
import com.pixelpods.app.ui.icons.PixelPodsIcons

@Composable
fun PodsHeroSection(
    telemetry: PodsTelemetry,
    modifier: Modifier = Modifier,
) {
    val activeSource = telemetry.activeTelemetrySource

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            HardwareUnitColumn(
                label = "Left",
                icon = PixelPodsIcons.EarbudLeft,
                battery = telemetry.leftBattery,
                statusLabel = telemetry.leftPlacement.label,
                isHighlighted = telemetry.leftPlacement == EarPlacement.IN_EAR,
                isMuted = telemetry.leftPlacement == EarPlacement.DISCONNECTED,
                modifier = Modifier.weight(1f),
            )
            HardwareUnitColumn(
                label = "Right",
                icon = PixelPodsIcons.EarbudRight,
                battery = telemetry.rightBattery,
                statusLabel = telemetry.rightPlacement.label,
                isHighlighted = telemetry.rightPlacement == EarPlacement.IN_EAR,
                isMuted = telemetry.rightPlacement == EarPlacement.DISCONNECTED,
                modifier = Modifier.weight(1f),
            )
            val occupancy = telemetry.caseOccupancy
            HardwareUnitColumn(
                label = "Case",
                icon = PixelPodsIcons.chargingCaseIcon(
                    isOpen = telemetry.lidState == CaseLidState.OPEN,
                    hasLeft = occupancy == CaseOccupancy.LEFT_ONLY || occupancy == CaseOccupancy.BOTH,
                    hasRight = occupancy == CaseOccupancy.RIGHT_ONLY || occupancy == CaseOccupancy.BOTH,
                ),
                battery = telemetry.caseBattery,
                statusLabel = telemetry.caseStatusLabel,
                statusSpokenLabel = telemetry.caseStatusSpokenLabel,
                isHighlighted = telemetry.lidState == CaseLidState.OPEN,
                modifier = Modifier.weight(1f),
            )
        }

        if (activeSource != TelemetrySource.NONE) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Telemetry",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = if (telemetry.isTelemetryCached) {
                        "Last known · ${activeSource.label}"
                    } else {
                        activeSource.label
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = if (telemetry.isTelemetryCached) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                )
            }
        }
    }
}

@Composable
private fun HardwareUnitColumn(
    label: String,
    icon: ImageVector,
    battery: BatteryReading,
    statusLabel: String,
    isHighlighted: Boolean,
    modifier: Modifier = Modifier,
    isMuted: Boolean = false,
    statusSpokenLabel: String = statusLabel,
) {
    val level = battery.clampedLevel
    val targetFraction = (level ?: 0) / 100f
    val animatedFraction by animateFloatAsState(
        targetValue = targetFraction,
        animationSpec = tween(durationMillis = 220),
        label = "batteryMeter",
    )

    val meterColor = when {
        level == null -> MaterialTheme.colorScheme.surfaceContainerHighest
        battery.isLow -> MaterialTheme.colorScheme.error
        battery.isCharging -> MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.primary
    }.let { color -> if (battery.isCached && level != null) color.copy(alpha = 0.55f) else color }

    val containerColor = if (isHighlighted) {
        MaterialTheme.colorScheme.surfaceContainerHigh
    } else {
        MaterialTheme.colorScheme.surfaceContainerLow
    }

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(24.dp))
            .background(containerColor)
            .semantics(mergeDescendants = true) {}
            .padding(horizontal = 10.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (level != null && !isMuted && !battery.isCached) {
                MaterialTheme.colorScheme.onSurface
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            modifier = Modifier.size(34.dp),
        )

        Spacer(modifier = Modifier.height(10.dp))

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Text(
                text = level?.let { "$it%" } ?: "--",
                style = MaterialTheme.typography.headlineSmall,
                color = when {
                    battery.isLow && battery.isCached -> MaterialTheme.colorScheme.error.copy(alpha = 0.72f)
                    battery.isLow -> MaterialTheme.colorScheme.error
                    battery.isCached -> MaterialTheme.colorScheme.onSurfaceVariant
                    else -> MaterialTheme.colorScheme.onSurface
                },
            )
            if (battery.isCharging) {
                Spacer(modifier = Modifier.width(3.dp))
                Icon(
                    imageVector = PixelPodsIcons.Bolt,
                    contentDescription = "Charging",
                    tint = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.size(16.dp),
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHighest),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(animatedFraction)
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(meterColor),
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = statusLabel,
            style = MaterialTheme.typography.labelSmall,
            color = if (isHighlighted) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.semantics {
                contentDescription = statusSpokenLabel
            },
        )
    }
}
