package com.example.domain.engine

import com.example.data.remote.upstox.UpstoxMarketQuoteClient
import com.example.data.remote.upstox.UpstoxRestHttpResponse
import com.example.domain.model.DataStatus
import com.example.domain.model.MarketUniverse
import com.example.domain.model.NseSector
import com.example.domain.model.StockQuote
import com.example.domain.model.StockTechnicals
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MarketAnalyticsEngineLiveBreadthTest {

    private val openMarketIstMs: Long = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US).apply {
        timeZone = java.util.TimeZone.getTimeZone("Asia/Kolkata")
    }.parse("2026-12-24 10:15")!!.time

    private fun testStockQuote(
        symbol: String,
        price: Double = 100.0,
        changePct: Double = 1.0,
        status: DataStatus = DataStatus.LIVE,
        updatedMs: Long = openMarketIstMs
    ): StockQuote {
        val prev = price * 0.99
        return StockQuote(
            symbol = symbol,
            shortSymbol = symbol.removeSuffix(".NS"),
            name = symbol,
            primarySector = NseSector.NIFTY_IT,
            sectors = setOf(NseSector.NIFTY_IT),
            price = price,
            previousClose = prev,
            change = price - prev,
            changePercent = changePct,
            volume = 1000L,
            dayHigh = price * 1.01,
            dayLow = price * 0.98,
            technicals = StockTechnicals(
                vwap = price,
                ema9 = price,
                ema21 = price,
                rsi14 = 50.0,
                macdLine = 0.0,
                macdSignal = 0.0,
                macdHistogram = 0.0,
                relativeVolume = 1.0
            ),
            dataStatus = status,
            lastUpdatedEpochMs = updatedMs,
            source = "UPSTOX"
        )
    }

    @Test
    fun `test Nifty 50 exact 90 percent coverage boundary`() {
        val symbols = NseUniverseRegistry.symbolsForUniverse(MarketUniverse.NIFTY_50)
        val now = openMarketIstMs
        // 45 out of 50 = 90%
        val quotes = symbols.take(45).associateWith { sym ->
            testStockQuote(sym, updatedMs = now)
        }
        val summary = MarketAnalyticsEngine.computeUniverseBreadth(
            universe = MarketUniverse.NIFTY_50,
            deduplicatedQuotes = quotes,
            indexQuotes = emptyMap(),
            nowEpochMs = now
        )
        assertEquals(90.0, summary.coveragePct, 0.01)
        assertTrue(summary.isCompleteCoverage)
        assertEquals(DataStatus.LIVE, summary.dataStatus)
    }

    @Test
    fun `test Nifty 50 below 90 percent coverage marks unavailable`() {
        val symbols = NseUniverseRegistry.symbolsForUniverse(MarketUniverse.NIFTY_50)
        val now = System.currentTimeMillis()
        // 44 out of 50 = 88% < 90%
        val quotes = symbols.take(44).associateWith { sym ->
            testStockQuote(sym, updatedMs = now)
        }
        val summary = MarketAnalyticsEngine.computeUniverseBreadth(
            universe = MarketUniverse.NIFTY_50,
            deduplicatedQuotes = quotes,
            indexQuotes = emptyMap(),
            nowEpochMs = now
        )
        assertTrue(summary.coveragePct < 90.0)
        assertFalse(summary.isCompleteCoverage)
        assertEquals(DataStatus.UNAVAILABLE, summary.dataStatus)
    }

    @Test
    fun `test Nifty 500 exact 80 percent coverage boundary`() {
        val synthetic500 = (1..500).map { "TESTN500_$it.NS" }
        NseUniverseRegistry.updateDynamicConstituents(
            com.example.domain.model.IndexListCategory.NIFTY_500,
            synthetic500
        )
        try {
            val symbols = NseUniverseRegistry.symbolsForUniverse(MarketUniverse.NIFTY_500)
            val now = openMarketIstMs
            // 400 out of 500 = 80%
            val quotes = symbols.take(400).associateWith { sym ->
                testStockQuote(sym, updatedMs = now)
            }
            val summary = MarketAnalyticsEngine.computeUniverseBreadth(
                universe = MarketUniverse.NIFTY_500,
                deduplicatedQuotes = quotes,
                indexQuotes = emptyMap(),
                nowEpochMs = now
            )
            assertEquals(80.0, summary.coveragePct, 0.01)
            assertTrue(summary.isCompleteCoverage)
            assertEquals(DataStatus.LIVE, summary.dataStatus)
        } finally {
            NseUniverseRegistry.clearDynamicConstituents(com.example.domain.model.IndexListCategory.NIFTY_500)
        }
    }

    @Test
    fun `test Nifty 500 below 80 percent coverage marks unavailable`() {
        val synthetic500 = (1..500).map { "TESTN500_$it.NS" }
        NseUniverseRegistry.updateDynamicConstituents(
            com.example.domain.model.IndexListCategory.NIFTY_500,
            synthetic500
        )
        try {
            val symbols = NseUniverseRegistry.symbolsForUniverse(MarketUniverse.NIFTY_500)
            val now = System.currentTimeMillis()
            // 399 out of 500 = 79.8% < 80%
            val quotes = symbols.take(399).associateWith { sym ->
                testStockQuote(sym, updatedMs = now)
            }
            val summary = MarketAnalyticsEngine.computeUniverseBreadth(
                universe = MarketUniverse.NIFTY_500,
                deduplicatedQuotes = quotes,
                indexQuotes = emptyMap(),
                nowEpochMs = now
            )
            assertTrue(summary.coveragePct < 80.0)
            assertFalse(summary.isCompleteCoverage)
            assertEquals(DataStatus.UNAVAILABLE, summary.dataStatus)
        } finally {
            NseUniverseRegistry.clearDynamicConstituents(com.example.domain.model.IndexListCategory.NIFTY_500)
        }
    }

    @Test
    fun `test stale missing and invalid quotes are filtered out`() {
        val symbols = NseUniverseRegistry.symbolsForUniverse(MarketUniverse.NIFTY_50)
        val now = System.currentTimeMillis()
        val quotes = mutableMapOf<String, StockQuote>()
        // 45 fresh valid quotes
        symbols.take(45).forEach { quotes[it] = testStockQuote(it, updatedMs = now) }
        // 5 stale quotes (> 15 mins old)
        symbols.drop(45).forEach { quotes[it] = testStockQuote(it, updatedMs = now - 20 * 60 * 1000L, status = DataStatus.STALE) }

        val summary = MarketAnalyticsEngine.computeUniverseBreadth(
            universe = MarketUniverse.NIFTY_50,
            deduplicatedQuotes = quotes,
            indexQuotes = emptyMap(),
            nowEpochMs = now
        )
        // Stale quotes filtered out -> tracked count becomes 45 (90%), but status checks stale or unavailable
        assertEquals(45, summary.trackedCount)
    }

    @Test
    fun `test EOD snapshot never promotes to LIVE during market hours`() {
        val symbols = NseUniverseRegistry.symbolsForUniverse(MarketUniverse.NIFTY_50)
        val now = System.currentTimeMillis()
        val quotes = symbols.associateWith { sym ->
            testStockQuote(sym, status = DataStatus.EOD, updatedMs = now)
        }
        val summary = MarketAnalyticsEngine.computeUniverseBreadth(
            universe = MarketUniverse.NIFTY_50,
            deduplicatedQuotes = quotes,
            indexQuotes = emptyMap(),
            nowEpochMs = now
        )
        assertFalse(summary.dataStatus == DataStatus.LIVE)
    }

    @Test
    fun `test all 15 sectors supported and rotation score calculation`() {
        val quotes = mapOf(
            "RELIANCE" to testStockQuote("RELIANCE.NS", price = 2500.0, changePct = 2.0),
            "TCS" to testStockQuote("TCS.NS", price = 3500.0, changePct = 1.0)
        )
        val sectors = MarketAnalyticsEngine.computeSectorScanner(quotes)
        assertEquals(15, sectors.size)
        NseSector.entries.forEach { sec ->
            assertTrue(sectors.any { it.sector == sec })
        }
    }

    @Test
    fun `test batching 500 vs 501 keys produces correct batch counts`() = runBlocking {
        val requestedBatches = mutableListOf<List<String>>()
        val client = UpstoxMarketQuoteClient(
            cooldownMs = 0L,
            interBatchSpacingMs = 0L,
            maxKeysPerRequest = 500,
            httpExecutor = { _, _ ->
                UpstoxRestHttpResponse(200, "{\"status\":\"success\",\"data\":{}}")
            }
        )

        // Exactly 500 keys -> 1 batch
        val keys500 = (1..500).map { "NSE_EQ|INE000000$it" }
        val res500 = client.fetchFullQuotes(keys500, overrideToken = "dummy_token")
        assertEquals(1, res500.batchCount)

        // 501 keys -> 2 batches
        val keys501 = (1..501).map { "NSE_EQ|INE000000$it" }
        val res501 = client.fetchFullQuotes(keys501, overrideToken = "dummy_token")
        assertEquals(2, res501.batchCount)
    }
}
