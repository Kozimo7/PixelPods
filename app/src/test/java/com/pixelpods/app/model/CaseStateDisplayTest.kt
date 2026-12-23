package com.pixelpods.app.model

import org.junit.Assert.assertEquals
import org.junit.Test

class CaseStateDisplayTest {

    @Test
    fun openCaseShowsAllOccupancyCombinations() {
        val openBoth = PodsTelemetry(
            lidState = CaseLidState.OPEN,
            leftPlacement = EarPlacement.IN_CASE,
            rightPlacement = EarPlacement.IN_CASE,
        )
        assertEquals(CaseOccupancy.BOTH, openBoth.caseOccupancy)
        assertEquals("Open · L & R", openBoth.caseStatusLabel)
        assertEquals("Lid open, left and right in case", openBoth.caseStatusSpokenLabel)

        val openLeft = PodsTelemetry(
            lidState = CaseLidState.OPEN,
            leftPlacement = EarPlacement.IN_CASE,
            rightPlacement = EarPlacement.IN_EAR,
        )
        assertEquals(CaseOccupancy.LEFT_ONLY, openLeft.caseOccupancy)
        assertEquals("Open · L in", openLeft.caseStatusLabel)
        assertEquals("Lid open, left in case", openLeft.caseStatusSpokenLabel)

        val openRight = PodsTelemetry(
            lidState = CaseLidState.OPEN,
            leftPlacement = EarPlacement.OUT_OF_EAR,
            rightPlacement = EarPlacement.IN_CASE,
        )
        assertEquals(CaseOccupancy.RIGHT_ONLY, openRight.caseOccupancy)
        assertEquals("Open · R in", openRight.caseStatusLabel)
        assertEquals("Lid open, right in case", openRight.caseStatusSpokenLabel)

        val openEmpty = PodsTelemetry(
            lidState = CaseLidState.OPEN,
            leftPlacement = EarPlacement.IN_EAR,
            rightPlacement = EarPlacement.IN_EAR,
        )
        assertEquals(CaseOccupancy.EMPTY, openEmpty.caseOccupancy)
        assertEquals("Open · Empty", openEmpty.caseStatusLabel)
        assertEquals("Lid open, empty", openEmpty.caseStatusSpokenLabel)

        val openUnknown = PodsTelemetry(
            lidState = CaseLidState.OPEN,
            leftPlacement = EarPlacement.UNKNOWN,
            rightPlacement = EarPlacement.UNKNOWN,
        )
        assertEquals(CaseOccupancy.UNKNOWN, openUnknown.caseOccupancy)
        assertEquals("Open", openUnknown.caseStatusLabel)
    }

    @Test
    fun closedCaseShowsAllOccupancyCombinations() {
        val closedBoth = PodsTelemetry(
            lidState = CaseLidState.CLOSED,
            leftPlacement = EarPlacement.IN_CASE,
            rightPlacement = EarPlacement.IN_CASE,
        )
        assertEquals(CaseOccupancy.BOTH, closedBoth.caseOccupancy)
        assertEquals("Closed · L & R", closedBoth.caseStatusLabel)
        assertEquals("Lid closed, left and right in case", closedBoth.caseStatusSpokenLabel)

        val closedLeft = PodsTelemetry(
            lidState = CaseLidState.CLOSED,
            leftPlacement = EarPlacement.IN_CASE,
            rightPlacement = EarPlacement.IN_EAR,
        )
        assertEquals(CaseOccupancy.LEFT_ONLY, closedLeft.caseOccupancy)
        assertEquals("Closed · L in", closedLeft.caseStatusLabel)

        val closedRight = PodsTelemetry(
            lidState = CaseLidState.CLOSED,
            leftPlacement = EarPlacement.IN_EAR,
            rightPlacement = EarPlacement.IN_CASE,
        )
        assertEquals(CaseOccupancy.RIGHT_ONLY, closedRight.caseOccupancy)
        assertEquals("Closed · R in", closedRight.caseStatusLabel)

        val closedEmpty = PodsTelemetry(
            lidState = CaseLidState.CLOSED,
            leftPlacement = EarPlacement.IN_EAR,
            rightPlacement = EarPlacement.OUT_OF_EAR,
        )
        assertEquals(CaseOccupancy.EMPTY, closedEmpty.caseOccupancy)
        assertEquals("Closed · Empty", closedEmpty.caseStatusLabel)

        val closedUnknown = PodsTelemetry(
            lidState = CaseLidState.CLOSED,
            leftPlacement = EarPlacement.UNKNOWN,
            rightPlacement = EarPlacement.UNKNOWN,
        )
        assertEquals(CaseOccupancy.UNKNOWN, closedUnknown.caseOccupancy)
        assertEquals("Closed", closedUnknown.caseStatusLabel)
    }

    @Test
    fun emptyAndUnknownLidStatesFallBackAccurately() {
        val notInCase = PodsTelemetry(
            lidState = CaseLidState.NOT_IN_CASE,
            leftPlacement = EarPlacement.IN_EAR,
            rightPlacement = EarPlacement.IN_EAR,
        )
        assertEquals(CaseOccupancy.EMPTY, notInCase.caseOccupancy)
        assertEquals("Empty", notInCase.caseStatusLabel)

        val unknownLidLeftInCase = PodsTelemetry(
            lidState = CaseLidState.UNKNOWN,
            leftPlacement = EarPlacement.IN_CASE,
            rightPlacement = EarPlacement.IN_EAR,
        )
        assertEquals(CaseOccupancy.LEFT_ONLY, unknownLidLeftInCase.caseOccupancy)
        assertEquals("L in case", unknownLidLeftInCase.caseStatusLabel)

        val unknownLidRightInCase = PodsTelemetry(
            lidState = CaseLidState.UNKNOWN,
            leftPlacement = EarPlacement.IN_EAR,
            rightPlacement = EarPlacement.IN_CASE,
        )
        assertEquals(CaseOccupancy.RIGHT_ONLY, unknownLidRightInCase.caseOccupancy)
        assertEquals("R in case", unknownLidRightInCase.caseStatusLabel)

        val oneOutOneDisconnectedUnknownLid = PodsTelemetry(
            lidState = CaseLidState.UNKNOWN,
            leftPlacement = EarPlacement.IN_EAR,
            rightPlacement = EarPlacement.DISCONNECTED,
        )
        assertEquals(CaseOccupancy.UNKNOWN, oneOutOneDisconnectedUnknownLid.caseOccupancy)
        assertEquals("--", oneOutOneDisconnectedUnknownLid.caseStatusLabel)
    }

    @Test
    fun cachedTelemetryFlagTrueOnlyWhenAllPresentReadingsAreCached() {
        val allCached = PodsTelemetry(
            leftBattery = BatteryReading(80, false, TelemetrySource.AAP_EXACT, isCached = true),
            rightBattery = BatteryReading(90, false, TelemetrySource.AAP_EXACT, isCached = true),
            caseBattery = BatteryReading(null, false, TelemetrySource.NONE, isCached = false),
        )
        assertEquals(true, allCached.isTelemetryCached)

        val partiallyLive = allCached.copy(
            caseBattery = BatteryReading(70, false, TelemetrySource.BLE_COARSE, isCached = false),
        )
        assertEquals(false, partiallyLive.isTelemetryCached)

        assertEquals(false, PodsTelemetry().isTelemetryCached)
    }
}
