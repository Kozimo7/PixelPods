package com.pixelpods.app.protocol

import com.pixelpods.app.model.BatteryComponent
import com.pixelpods.app.model.BatteryReading
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BatteryAlertEngineTest {

    @Test
    fun alertsOncePerDischargeCycleAndRearmsAfterChargeOr20Percent() {
        var state = BatteryAlertState()

        // 25% -> no alerts
        val r0 = BatteryAlertEngine.evaluate(
            state = state,
            left = BatteryReading(25, false),
            right = BatteryReading(30, false),
            case = BatteryReading(50, false),
            enabled = true,
        )
        state = r0.state
        assertTrue(r0.alerts.isEmpty())

        // Left drops to 15% -> alert fires once for LEFT
        val r1 = BatteryAlertEngine.evaluate(
            state = state,
            left = BatteryReading(15, false),
            right = BatteryReading(25, false),
            case = BatteryReading(50, false),
            enabled = true,
        )
        state = r1.state
        assertEquals(listOf(LowBatteryAlert(BatteryComponent.LEFT, 15)), r1.alerts)

        // Left continues to 14%, Case drops to 12% -> LEFT suppressed, CASE fires once
        val r2 = BatteryAlertEngine.evaluate(
            state = state,
            left = BatteryReading(14, false),
            right = BatteryReading(22, false),
            case = BatteryReading(12, false),
            enabled = true,
        )
        state = r2.state
        assertEquals(listOf(LowBatteryAlert(BatteryComponent.CASE, 12)), r2.alerts)

        // Left is placed on charger (even at 10%) and Case reaches 20% -> both re-arm
        val r3 = BatteryAlertEngine.evaluate(
            state = state,
            left = BatteryReading(10, isCharging = true),
            right = BatteryReading(22, false),
            case = BatteryReading(20, false),
            enabled = true,
        )
        state = r3.state
        assertTrue(r3.alerts.isEmpty())
        assertTrue(state.alerted.isEmpty())

        // Left drops to 15% again off charger -> fires again
        val r4 = BatteryAlertEngine.evaluate(
            state = state,
            left = BatteryReading(15, false),
            right = BatteryReading(22, false),
            case = BatteryReading(25, false),
            enabled = true,
        )
        assertEquals(listOf(LowBatteryAlert(BatteryComponent.LEFT, 15)), r4.alerts)
    }

    @Test
    fun suppressedWhenDisabled() {
        val res = BatteryAlertEngine.evaluate(
            state = BatteryAlertState(setOf(BatteryComponent.LEFT)),
            left = BatteryReading(5, false),
            right = BatteryReading(5, false),
            case = BatteryReading(5, false),
            enabled = false,
        )
        assertTrue(res.alerts.isEmpty())
        assertTrue(res.state.alerted.isEmpty())
    }
}
