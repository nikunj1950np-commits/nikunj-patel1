package com.example.data.remote.upstox

import com.example.domain.model.MacroQuote
import java.io.InputStream

/**
 * Orchestrates Factors #11 (USD/INR) and #12 (Brent crude) from Upstox:
 * master download -> front-month pick -> quote fetch -> fail-closed mapping.
 * Any failure yields UNAVAILABLE macros; nothing is fabricated.
 */
class UpstoxFxCrudeFetcher(
    private val openMaster: suspend (url: String) -> InputStream,
    private val fetchQuotes: suspend (instrumentKeys: List<String>) -> Map<String, UpstoxContractQuote>,
    private val currencyMasterUrl: String = CURRENCY_MASTER_URL,
    private val currencySegment: String = CURRENCY_SEGMENT,
    private val mcxMasterUrl: String = MCX_MASTER_URL,
    private val mcxSegment: String = MCX_SEGMENT
) {

    suspend fun fetchMacros(nowMs: Long, isMarketOpen: Boolean): List<MacroQuote> {
        val usdinr = runCatching { resolveOne(currencyMasterUrl, currencySegment, UpstoxFxCrudeResolver.USDINR_TRADING_PREFIX, nowMs) }
            .getOrNull()
        val brent = runCatching { resolveOne(mcxMasterUrl, mcxSegment, UpstoxFxCrudeResolver.BRENT_TRADING_PREFIX, nowMs) }
            .getOrNull()

        val keys = listOfNotNull(usdinr?.instrumentKey, brent?.instrumentKey)
        val quotes = if (keys.isEmpty()) emptyMap() else runCatching { fetchQuotes(keys) }.getOrDefault(emptyMap())

        return listOf(
            UpstoxFxCrudeResolver.toMacroQuote(
                id = "USDINR", symbol = "USDINR", labelEn = "USD / INR", labelHi = "डॉलर / रुपया", unit = "₹",
                quote = usdinr?.let { quotes[it.instrumentKey] }, nowMs = nowMs, isMarketOpen = isMarketOpen,
                sourceLabel = "Upstox NSE CDS FUT"
            ),
            UpstoxFxCrudeResolver.toMacroQuote(
                id = "BRENT", symbol = "BRENT", labelEn = "Crude Oil (MCX)", labelHi = "कच्चा तेल (MCX)", unit = "₹",
                quote = brent?.let { quotes[it.instrumentKey] }, nowMs = nowMs, isMarketOpen = isMarketOpen,
                sourceLabel = "Upstox MCX FUT"
            )
        )
    }

    private val rowsCache = HashMap<String, Pair<Long, List<UpstoxFuturesRow>>>()

    private suspend fun resolveOne(url: String, segment: String, prefix: String, nowMs: Long): UpstoxFuturesRow? {
        val cacheKey = "$url|$segment"
        val cached = synchronized(rowsCache) { rowsCache[cacheKey] }
        val rows = if (cached != null && nowMs - cached.first < MASTER_CACHE_TTL_MS) {
            cached.second
        } else {
            val parsed = openMaster(url).use { UpstoxFuturesMasterParser.parseFutures(it, segment) }
            synchronized(rowsCache) { rowsCache[cacheKey] = nowMs to parsed }
            parsed
        }
        return UpstoxFxCrudeResolver.pickFrontMonth(rows, prefix, nowMs)
    }

    companion object {
        // Upstox master URL pattern matches NSE/BSE masters already used in the app.
        // NOT verified from this environment: confirm on device before relying on it.
        const val MCX_MASTER_URL = "https://assets.upstox.com/market-quote/instruments/exchange/MCX.json.gz"
        const val MCX_SEGMENT = "MCX_FO"
        // Currency segment and file are unverified; placeholder until confirmed from the Upstox master.
        const val CURRENCY_MASTER_URL = "https://assets.upstox.com/market-quote/instruments/exchange/NSE.json.gz"
        const val CURRENCY_SEGMENT = "NSE_CURRENCY"
        const val MASTER_CACHE_TTL_MS = 6L * 60L * 60L * 1000L
    }
}
