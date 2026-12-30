package com.example.data.remote.upstox

import com.example.domain.config.ClockSkew
import com.example.domain.engine.MarketSessionEngine
import com.example.domain.model.DataStatus
import com.example.domain.model.DerivativesChainSnapshot

/** A WebSocket tick older than this does not count as LIVE for an option leg. */
const val LIVE_OPTION_TICK_MAX_AGE_MS: Long = 120_000L

/**
 * Share of option legs that must have a fresh WebSocket tick before the chain is reported as LIVE.
 * Below this, the REST snapshot is kept and the derivatives factors stay withheld.
 */
const val LIVE_OPTION_CHAIN_MIN_COVERAGE: Double = 0.90

/**
 * Source label for a chain built from live ticks. It must not contain "REST" or "Option Chain",
 * because sanitizeDerivativesSnapshot downgrades anything whose source looks like a REST snapshot.
 */
const val LIVE_OPTION_CHAIN_SOURCE: String = "Upstox V3 Live Derivatives (WS FULL)"

/**
 * REST option chain with each leg replaced by its fresh WebSocket values.
 * Legs without a fresh tick have oi, changeInOi and ltp cleared, so a LIVE snapshot never mixes in REST OI.
 */
internal data class LiveOptionChainOverlay(
    val result: UpstoxOptionChainResult,
    val liveLegCount: Int,
    val totalLegCount: Int,
    val oldestLiveTickMs: Long?
) {
    val coverage: Double
        get() = if (totalLegCount == 0) 0.0 else liveLegCount.toDouble() / totalLegCount
}

internal fun UpstoxOptionChainResult.overlayLiveTicks(
    ticks: Map<String, UpstoxTick>,
    nowMs: Long
): LiveOptionChainOverlay {
    var live = 0
    var total = 0
    var oldest: Long? = null

    fun freshTickFor(instrumentKey: String): UpstoxTick? {
        val tick = ticks[instrumentKey] ?: return null
        val ts = tick.timestampEpochMs
        if (ts <= 0L) return null
        if (ts > nowMs + ClockSkew.MAX_FUTURE_SKEW_MS) return null
        if (nowMs - ts > LIVE_OPTION_TICK_MAX_AGE_MS) return null
        if (tick.openInterest == null) return null
        return tick
    }

    fun overlayLeg(leg: UpstoxOptionLegData?): UpstoxOptionLegData? {
        if (leg == null) return null
        total++
        val tick = freshTickFor(leg.instrumentKey)
        val oi = tick?.openInterest
        if (tick == null || oi == null) {
            return leg.copy(oi = null, changeInOi = null, ltp = null)
        }
        live++
        oldest = oldest?.let { minOf(it, tick.timestampEpochMs) } ?: tick.timestampEpochMs
        return leg.copy(
            ltp = tick.ltp.takeIf { it > 0.0 } ?: leg.ltp,
            oi = oi,
            changeInOi = leg.prevOi?.let { oi - it }
        )
    }

    val overlaidStrikes = strikes.map { s ->
        s.copy(callOption = overlayLeg(s.callOption), putOption = overlayLeg(s.putOption))
    }
    return LiveOptionChainOverlay(
        result = copy(strikes = overlaidStrikes),
        liveLegCount = live,
        totalLegCount = total,
        oldestLiveTickMs = oldest
    )
}

/**
 * Builds the NIFTY-style derivatives snapshot from the REST chain plus live WebSocket ticks.
 * Returns LIVE only when the market is open, the chain loaded, and at least
 * [LIVE_OPTION_CHAIN_MIN_COVERAGE] of legs have a fresh tick. The timestamp is the oldest tick used,
 * so the snapshot is never newer than its least recent input. Otherwise it returns the normal REST snapshot.
 */
internal fun UpstoxOptionChainResult.toDerivativesChainSnapshotWithLiveTicks(
    indexName: String,
    ticks: Map<String, UpstoxTick>,
    nowMs: Long
): DerivativesChainSnapshot {
    if (apiStatus != UpstoxOptionApiStatus.SUCCESS || strikes.isEmpty()) {
        return toDerivativesChainSnapshot(indexName, nowMs)
    }
    if (!MarketSessionEngine.evaluateSession(nowMs).isIndianExchangeOpen) {
        return toDerivativesChainSnapshot(indexName, nowMs)
    }
    val overlay = overlayLiveTicks(ticks, nowMs)
    val oldest = overlay.oldestLiveTickMs
    if (oldest == null || overlay.coverage < LIVE_OPTION_CHAIN_MIN_COVERAGE) {
        return toDerivativesChainSnapshot(indexName, nowMs)
    }
    val pct = (overlay.coverage * 100.0).toInt()
    return overlay.result.toDerivativesChainSnapshot(indexName, nowMs).copy(
        dataStatus = DataStatus.LIVE,
        source = LIVE_OPTION_CHAIN_SOURCE,
        lastUpdatedEpochMs = oldest,
        statusNote = "Live WebSocket option feed: ${overlay.liveLegCount}/${overlay.totalLegCount} legs ($pct%)."
    )
}
