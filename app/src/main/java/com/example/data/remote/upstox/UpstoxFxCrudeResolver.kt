package com.example.data.remote.upstox

import com.example.domain.model.DataStatus
import com.example.domain.model.MacroQuote

/**
 * One listed futures contract from an Upstox instrument master (currency or MCX commodity).
 * Only the fields needed to pick the front-month contract are kept.
 */
data class UpstoxFuturesRow(
    val instrumentKey: String,
    val tradingSymbol: String,
    val expiryEpochMs: Long
)

/** Live quote fields for one contract. Null means the feed did not provide it. */
data class UpstoxContractQuote(
    val ltp: Double?,
    val previousClose: Double?,
    val tickTimestampMs: Long?,
    val isRestSnapshot: Boolean = false
)

/**
 * Pure logic for Factors #11 (USD/INR) and #12 (Brent crude) sourced from Upstox.
 * Fails closed: anything missing, stale, or outside market hours becomes UNAVAILABLE
 * and is withheld from scoring.
 */
object UpstoxFxCrudeResolver {

    const val USDINR_TRADING_PREFIX = "USDINR"
    const val BRENT_TRADING_PREFIX = "CRUDEOIL"
    const val QUOTE_MAX_AGE_MS = 120_000L

    /**
     * Front-month future for a symbol prefix: the nearest expiry that is still on or after [nowMs].
     * Expiries are compared as instants, so a same-day expiry stays valid until the contract expires.
     */
    fun pickFrontMonth(
        rows: List<UpstoxFuturesRow>,
        tradingPrefix: String,
        nowMs: Long
    ): UpstoxFuturesRow? {
        val prefix = tradingPrefix.uppercase()
        return rows
            .asSequence()
            .filter { it.tradingSymbol.uppercase().startsWith(prefix) }
            .filter { it.tradingSymbol.uppercase().endsWith("FUT") }
            .filter { it.expiryEpochMs >= nowMs }
            .minByOrNull { it.expiryEpochMs }
    }

    fun toMacroQuote(
        id: String,
        symbol: String,
        labelEn: String,
        labelHi: String,
        unit: String,
        quote: UpstoxContractQuote?,
        nowMs: Long,
        isMarketOpen: Boolean,
        sourceLabel: String
    ): MacroQuote {
        fun unavailable(note: String) = MacroQuote(
            id = id, symbol = symbol, labelEn = labelEn, labelHi = labelHi, unit = unit,
            price = null, changePercent = null, dataStatus = DataStatus.UNAVAILABLE,
            source = note, lastUpdatedEpochMs = nowMs
        )

        if (quote == null) return unavailable("$sourceLabel: contract not resolved")
        val ltp = quote.ltp
        val prev = quote.previousClose
        val tickTs = quote.tickTimestampMs
        if (ltp == null || !ltp.isFinite() || ltp <= 0.0) return unavailable("$sourceLabel: no price")
        if (tickTs == null || tickTs <= 0L || tickTs > nowMs + 3_000L) return unavailable("$sourceLabel: no valid timestamp")
        if (!isMarketOpen) return unavailable("$sourceLabel: market closed")
        if (nowMs - tickTs > QUOTE_MAX_AGE_MS) return unavailable("$sourceLabel: stale tick")

        val change = if (prev != null && prev > 0.0) (ltp - prev) / prev * 100.0 else null
        // A REST snapshot is never reported as LIVE; it is labelled REST SNAPSHOT.
        val status = if (quote.isRestSnapshot) DataStatus.REST_SNAPSHOT else DataStatus.LIVE
        return MacroQuote(
            id = id, symbol = symbol, labelEn = labelEn, labelHi = labelHi, unit = unit,
            price = ltp, changePercent = change, dataStatus = status,
            source = if (quote.isRestSnapshot) "$sourceLabel (REST)" else sourceLabel,
            lastUpdatedEpochMs = tickTs
        )
    }
}
