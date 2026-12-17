package com.example.aquacontrol

internal const val FRESH_MS = 6_000L
internal enum class LinkState { FIREBASE_OFFLINE, SYNCING, WAITING_B, STALE_B, STALE_SOIL, VALID }

internal fun withinFreshWindow(now: Long, timestamp: Long?): Boolean =
    timestamp != null && timestamp > 0 && now >= timestamp && now - timestamp <= FRESH_MS

internal fun telemetryState(
    firebaseConnected: Boolean, clockReady: Boolean, now: Long,
    reportedAt: Long?, sensorValid: Boolean
): LinkState = when {
    !firebaseConnected -> LinkState.FIREBASE_OFFLINE
    !clockReady -> LinkState.SYNCING
    reportedAt == null -> LinkState.WAITING_B
    !withinFreshWindow(now, reportedAt) -> LinkState.STALE_B
    !sensorValid -> LinkState.STALE_SOIL
    else -> LinkState.VALID
}

internal fun displayedIndex(state: LinkState, current: Int?, lastValid: Int?): Int? =
    (if (state == LinkState.VALID) current else lastValid)?.takeIf { it in 0..100 }

internal enum class ManualAvailability {
    READY, FIREBASE_OFFLINE, SYNCING, WAITING_B, NODE_REPORT_STALE, SOIL_STALE,
    PROTECTED, PUMPING, TANK_EMPTY, LINK_NOT_PAIRED, LINK_STALE, NODE_NOT_READY
}

internal fun manualAvailability(
    state: LinkState, now: Long, readyAt: Long?, ready: Boolean,
    waterAvailable: Boolean, pumping: Boolean, protection: Boolean
): ManualAvailability {
    when (state) {
        LinkState.FIREBASE_OFFLINE -> return ManualAvailability.FIREBASE_OFFLINE
        LinkState.SYNCING -> return ManualAvailability.SYNCING
        LinkState.WAITING_B -> return ManualAvailability.WAITING_B
        LinkState.STALE_B -> return ManualAvailability.NODE_REPORT_STALE
        LinkState.STALE_SOIL -> return ManualAvailability.SOIL_STALE
        LinkState.VALID -> Unit
    }
    return when {
        protection -> ManualAvailability.PROTECTED
        pumping -> ManualAvailability.PUMPING
        !waterAvailable -> ManualAvailability.TANK_EMPTY
        readyAt == null -> ManualAvailability.LINK_NOT_PAIRED
        !withinFreshWindow(now, readyAt) -> ManualAvailability.LINK_STALE
        !ready -> ManualAvailability.NODE_NOT_READY
        else -> ManualAvailability.READY
    }
}

internal fun canRequestManual(
    state: LinkState, now: Long, readyAt: Long?, ready: Boolean,
    waterAvailable: Boolean, pumping: Boolean, protection: Boolean
): Boolean = manualAvailability(state, now, readyAt, ready, waterAvailable, pumping, protection) ==
    ManualAvailability.READY
