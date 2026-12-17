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

internal fun canRequestManual(
    state: LinkState, now: Long, readyAt: Long?, ready: Boolean,
    waterAvailable: Boolean, pumping: Boolean, protection: Boolean
): Boolean = state == LinkState.VALID && ready && withinFreshWindow(now, readyAt) &&
    waterAvailable && !pumping && !protection
