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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.pixelpods.app.model.BatteryReading
import com.pixelpods.app.model.EarPlacement
import com.pixelpods.app.model.TelemetrySource
import com.pixelpods.app.ui.icons.PixelPodsIcons

@Composable
fun PodsHeroSection(
    leftBattery: BatteryReading,
    rightBattery: BatteryReading,
    caseBattery: BatteryReading,
    leftPlacement: EarPlacement,
    rightPlacement: EarPlacement,
    isLidOpen: Boolean,
    modifier: Modifier = Modifier,
) {
    val telemetrySource = listOf(leftBattery.source, rightBattery.source, caseBattery.source)
        .firstOrNull { it != TelemetrySource.NONE }
        ?: TelemetrySource.NONE

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 20.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                HardwareUnitColumn(
                    label = "Left",
                    icon = PixelPodsIcons.EarbudLeft,
                    battery = leftBattery,
                    statusLabel = leftPlacement.label,
                    isHighlighted = leftPlacement == EarPlacement.IN_EAR,
                    modifier = Modifier.weight(1f),
                )
                HardwareUnitColumn(
                    label = "Right",
                    icon = PixelPodsIcons.EarbudRight,
                    battery = rightBattery,
                    statusLabel = rightPlacement.label,
                    isHighlighted = rightPlacement == EarPlacement.IN_EAR,
                    modifier = Modifier.weight(1f),
                )
                HardwareUnitColumn(
                    label = "Case",
                    icon = PixelPodsIcons.ChargingCase,
                    battery = caseBattery,
                    statusLabel = if (isLidOpen) "Lid open" else "Closed",
                    isHighlighted = isLidOpen,
                    modifier = Modifier.weight(1f),
                )
            }

            if (telemetrySource != TelemetrySource.NONE) {
                Spacer(modifier = Modifier.height(14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Telemetry",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = telemetrySource.label,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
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
    }

    val containerColor = if (isHighlighted) {
        MaterialTheme.colorScheme.surfaceContainerHigh
    } else {
        MaterialTheme.colorScheme.surfaceContainer
    }

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .background(containerColor)
            .padding(horizontal = 10.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (level != null) {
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
                color = if (battery.isLow) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurface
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
        )
        Text(
            text = statusLabel,
            style = MaterialTheme.typography.labelSmall,
            color = if (isHighlighted) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
    }
}
