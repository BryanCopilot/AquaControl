package com.example.aquacontrol

import org.junit.Assert.*
import org.junit.Test

class TelemetryPolicyTest {
    private val now = 20_000L
    @Test fun freshnessAndReconnect() {
        assertEquals(LinkState.FIREBASE_OFFLINE, telemetryState(false, true, now, 19_000, true))
        assertEquals(LinkState.SYNCING, telemetryState(true, false, now, 19_000, true))
        assertEquals(LinkState.WAITING_B, telemetryState(true, true, now, null, false))
        assertEquals(LinkState.STALE_B, telemetryState(true, true, now, 13_999, true))
        assertEquals(LinkState.STALE_B, telemetryState(true, true, now, 20_001, true))
        assertEquals(LinkState.STALE_SOIL, telemetryState(true, true, now, 19_000, false))
        assertEquals(LinkState.VALID, telemetryState(true, true, now, 14_000, true))
        assertEquals(LinkState.VALID, telemetryState(true, true, now, 20_000, true))
    }
    @Test fun historicMeasurementIsNotInterpretedAsLive() {
        assertEquals(61, displayedIndex(LinkState.STALE_SOIL, 99, 61))
        assertEquals(61, displayedIndex(LinkState.FIREBASE_OFFLINE, 99, 61))
        assertNull(displayedIndex(LinkState.STALE_B, 100, null))
        assertNull(displayedIndex(LinkState.VALID, 104, 61))
        assertEquals(42, displayedIndex(LinkState.VALID, 42, 61))
    }
    @Test fun manualRequiresAllInterlocksAndFreshSignedReadiness() {
        assertTrue(canRequestManual(LinkState.VALID, now, 19_999, true, true, false, false))
        assertFalse(canRequestManual(LinkState.VALID, now, 13_999, true, true, false, false))
        assertFalse(canRequestManual(LinkState.VALID, now, 20_001, true, true, false, false))
        assertFalse(canRequestManual(LinkState.VALID, now, 19_999, true, true, true, false))
        assertFalse(canRequestManual(LinkState.VALID, now, 19_999, true, false, false, false))
        assertFalse(canRequestManual(LinkState.VALID, now, 19_999, true, true, false, true))
        assertFalse(canRequestManual(LinkState.VALID, now, 19_999, false, true, false, false))
        assertFalse(canRequestManual(LinkState.STALE_SOIL, now, 19_999, true, true, false, false))
    }
    @Test fun explainsIndependentManualInterlocks() {
        fun status(state: LinkState = LinkState.VALID, at: Long? = 19_999, ready: Boolean = true,
                   water: Boolean = true, pumping: Boolean = false, protection: Boolean = false) =
            manualAvailability(state, now, at, ready, water, pumping, protection)
        assertEquals(ManualAvailability.READY, status())
        assertEquals(ManualAvailability.LINK_NOT_PAIRED, status(at = null))
        assertEquals(ManualAvailability.LINK_STALE, status(at = 13_999))
        assertEquals(ManualAvailability.NODE_NOT_READY, status(ready = false))
        assertEquals(ManualAvailability.TANK_EMPTY, status(at = null, water = false))
        assertEquals(ManualAvailability.PUMPING, status(pumping = true))
        assertEquals(ManualAvailability.PROTECTED, status(protection = true))
        assertEquals(ManualAvailability.NODE_REPORT_STALE, status(state = LinkState.STALE_B))
        assertEquals(ManualAvailability.SOIL_STALE, status(state = LinkState.STALE_SOIL))
    }
}
