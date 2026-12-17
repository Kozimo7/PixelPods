package com.pixelpods.app.protocol

import com.pixelpods.app.model.BatteryComponent
import com.pixelpods.app.model.BatteryReading

data class BatteryAlertState(
    val alerted: Set<BatteryComponent> = emptySet(),
)

data class LowBatteryAlert(
    val component: BatteryComponent,
    val level: Int,
)

data class BatteryAlertResult(
    val state: BatteryAlertState,
    val alerts: List<LowBatteryAlert>,
)

/**
 * Pure-Kotlin per-discharge-cycle hysteresis evaluator so low-battery alerts fire once at <=15%
 * and re-arm only after charging or reaching >=20%.
 */
object BatteryAlertEngine {
    const val LOW_THRESHOLD = 15
    const val RESET_THRESHOLD = 20

    fun evaluate(
        state: BatteryAlertState,
        left: BatteryReading,
        right: BatteryReading,
        case: BatteryReading,
        enabled: Boolean,
    ): BatteryAlertResult {
        if (!enabled) {
            return BatteryAlertResult(state = BatteryAlertState(), alerts = emptyList())
        }

        val readings = listOf(
            BatteryComponent.LEFT to left,
            BatteryComponent.RIGHT to right,
            BatteryComponent.CASE to case,
        )

        val nextAlerted = state.alerted.toMutableSet()
        val fired = mutableListOf<LowBatteryAlert>()

        for ((component, reading) in readings) {
            val level = reading.clampedLevel
            if (reading.isCharging || (level != null && level >= RESET_THRESHOLD)) {
                nextAlerted.remove(component)
            } else if (level != null && level in 1..LOW_THRESHOLD && component !in nextAlerted) {
                nextAlerted.add(component)
                fired += LowBatteryAlert(component = component, level = level)
            }
        }

        return BatteryAlertResult(
            state = BatteryAlertState(alerted = nextAlerted),
            alerts = fired,
        )
    }
}
