package com.example.data.remote.upstox

import com.example.domain.config.ClockSkew
import com.example.domain.model.DataStatus
import com.example.domain.model.DerivativesChainSnapshot

/** A futures WebSocket tick older than this does not count as LIVE futures OI. */
const val LIVE_FUTURES_TICK_MAX_AGE_MS: Long = 120_000L

/** Futures OI read from a fresh WebSocket FULL tick, with change % against the exchange-reported previous OI. */
internal data class LiveFuturesOi(
    val futuresOi: Long,
    val futuresOiChangePct: Double,
    val tickTimestampMs: Long
)

/**
 * Current futures OI from the live WebSocket tick, compared with the previous OI baseline.
 * Fails closed (returns null) when the market is closed, the tick is missing, stale or future-dated,
 * the tick has no open interest, or the previous OI baseline is missing or not positive.
 */
internal fun liveFuturesOiFromTick(
    tick: UpstoxTick?,
    previousOi: Long?,
    nowMs: Long,
    isMarketOpen: Boolean
): LiveFuturesOi? {
    if (!isMarketOpen || tick == null) return null
    val ts = tick.timestampEpochMs
    if (ts <= 0L || ts > nowMs + ClockSkew.MAX_FUTURE_SKEW_MS) return null
    if (nowMs - ts > LIVE_FUTURES_TICK_MAX_AGE_MS) return null
    val oi = tick.openInterest?.takeIf { it >= 0L } ?: return null
    val prev = previousOi?.takeIf { it > 0L } ?: return null
    val pct = (oi - prev).toDouble() * 100.0 / prev.toDouble()
    return LiveFuturesOi(futuresOi = oi, futuresOiChangePct = pct, tickTimestampMs = ts)
}

/**
 * Attaches live futures OI to a derivatives snapshot. Only a LIVE snapshot takes it, so REST or EOD
 * data never carries a futures value into scoring. The timestamp becomes the older of the option chain
 * and the futures tick, so the snapshot is never newer than its least recent input.
 */
internal fun DerivativesChainSnapshot.withLiveFuturesOi(live: LiveFuturesOi?): DerivativesChainSnapshot {
    if (live == null || dataStatus != DataStatus.LIVE) return this
    val note = listOf(statusNote, "Futures OI: live WebSocket tick.")
        .filter { it.isNotBlank() }
        .joinToString(" ")
    return copy(
        futuresOi = live.futuresOi,
        futuresOiChangePct = live.futuresOiChangePct,
        lastUpdatedEpochMs = minOf(lastUpdatedEpochMs, live.tickTimestampMs),
        statusNote = note
    )
}
