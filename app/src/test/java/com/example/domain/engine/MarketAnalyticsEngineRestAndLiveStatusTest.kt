package com.example.domain.engine

import com.example.data.remote.upstox.UpstoxMarketQuoteClient
import com.example.domain.model.DataStatus
import com.example.domain.model.MarketCondition
import com.example.domain.model.MarketStrengthAssessment
import com.example.domain.model.MarketUniverse
import com.example.domain.model.NseSector
import com.example.domain.model.SignalAction
import com.example.domain.model.StockQuote
import com.example.domain.model.StockTechnicals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

class MarketAnalyticsEngineRestAndLiveStatusTest {

    // Friday 2026-12-04 11:30:00 IST (NSE open session)
    private val openMarketMs: Long = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("Asia/Kolkata")
    }.parse("2026-12-04 11:30:00")!!.time

    // Saturday 2026-12-05 11:30:00 IST (NSE closed weekend)
    private val closedMarketMs: Long = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("Asia/Kolkata")
    }.parse("2026-12-05 11:30:00")!!.time

    // Friday 2026-12-04 15:35:00 IST (EOD timestamp within 96h of Saturday)
    private val fridayEodMs: Long = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("Asia/Kolkata")
    }.parse("2026-12-04 15:35:00")!!.time

    private fun buildQuote(
        symbol: String,
        status: DataStatus,
        updatedMs: Long,
        price: Double = 1000.0,
        changePct: Double = 1.25,
        source: String = if (status == DataStatus.LIVE) "UPSTOX V3" else "UPSTOX REST"
    ): StockQuote {
        val prev = if (price > 0.0 && price.isFinite()) price / (1.0 + changePct / 100.0) else 0.0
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
            volume = 150_000L,
            dayHigh = price * 1.01,
            dayLow = price * 0.99,
            technicals = StockTechnicals(
                vwap = price * 0.99,
                ema9 = price * 0.995,
                ema21 = price * 0.99,
                rsi14 = 62.0,
                macdLine = 2.0,
                macdSignal = 1.0,
                macdHistogram = 1.0,
                relativeVolume = 1.6,
                isEma921BullishCross = true
            ),
            dataStatus = status,
            lastUpdatedEpochMs = updatedMs,
            source = source
        )
    }

    @Test
    fun `fresh REST_SNAPSHOT never promotes to LIVE even at full coverage or mixed with LIVE`() {
        val nifty50 = NseUniverseRegistry.symbolsForUniverse(MarketUniverse.NIFTY_50)
        val fullRestQuotes = nifty50.associateWith { sym ->
            buildQuote(sym, DataStatus.REST_SNAPSHOT, openMarketMs)
        }
        val restBreadth = MarketAnalyticsEngine.computeUniverseBreadth(
            universe = MarketUniverse.NIFTY_50,
            deduplicatedQuotes = fullRestQuotes,
            indexQuotes = emptyMap(),
            nowEpochMs = openMarketMs
        )
        assertEquals(50, restBreadth.trackedCount)
        assertEquals(100.0, restBreadth.coveragePct, 0.01)
        assertTrue(restBreadth.isCompleteCoverage)
        assertEquals(DataStatus.REST_SNAPSHOT, restBreadth.dataStatus)
        assertNotEquals(DataStatus.LIVE, restBreadth.dataStatus)

        // Mixed 45 LIVE + 5 REST_SNAPSHOT must still NEVER be labeled LIVE
        val mixedQuotes = nifty50.mapIndexed { index, sym ->
            val status = if (index < 45) DataStatus.LIVE else DataStatus.REST_SNAPSHOT
            sym to buildQuote(sym, status, openMarketMs)
        }.toMap()
        val mixedBreadth = MarketAnalyticsEngine.computeUniverseBreadth(
            universe = MarketUniverse.NIFTY_50,
            deduplicatedQuotes = mixedQuotes,
            indexQuotes = emptyMap(),
            nowEpochMs = openMarketMs
        )
        assertEquals(50, mixedBreadth.trackedCount)
        assertTrue(mixedBreadth.isCompleteCoverage)
        assertEquals(DataStatus.REST_SNAPSHOT, mixedBreadth.dataStatus)
        assertNotEquals(DataStatus.LIVE, mixedBreadth.dataStatus)
    }

    @Test
    fun `REST_SNAPSHOT at exact 180_000 ms boundary is accepted as REST_SNAPSHOT`() {
        assertEquals(180_000L, UpstoxMarketQuoteClient.DEFAULT_REST_STALE_THRESHOLD_MS)
        val nifty50 = NseUniverseRegistry.symbolsForUniverse(MarketUniverse.NIFTY_50)
        val boundaryTs = openMarketMs - 180_000L
        val quotes = nifty50.associateWith { sym ->
            buildQuote(sym, DataStatus.REST_SNAPSHOT, boundaryTs)
        }

        val breadth = MarketAnalyticsEngine.computeUniverseBreadth(
            universe = MarketUniverse.NIFTY_50,
            deduplicatedQuotes = quotes,
            indexQuotes = emptyMap(),
            nowEpochMs = openMarketMs
        )
        assertEquals(50, breadth.trackedCount)
        assertTrue(breadth.isCompleteCoverage)
        assertEquals(DataStatus.REST_SNAPSHOT, breadth.dataStatus)
        assertEquals(
            DataStatus.REST_SNAPSHOT,
            UpstoxMarketQuoteClient.classifyRestSnapshotStatus(boundaryTs, openMarketMs, isExchangeOpen = true)
        )
    }

    @Test
    fun `REST_SNAPSHOT older than 180_000 ms at 180_001 ms is rejected as stale`() {
        val nifty50 = NseUniverseRegistry.symbolsForUniverse(MarketUniverse.NIFTY_50)
        val expiredTs = openMarketMs - 180_001L
        val allExpiredQuotes = nifty50.associateWith { sym ->
            buildQuote(sym, DataStatus.REST_SNAPSHOT, expiredTs)
        }

        val allExpiredBreadth = MarketAnalyticsEngine.computeUniverseBreadth(
            universe = MarketUniverse.NIFTY_50,
            deduplicatedQuotes = allExpiredQuotes,
            indexQuotes = emptyMap(),
            nowEpochMs = openMarketMs
        )
        assertEquals(0, allExpiredBreadth.trackedCount)
        assertFalse(allExpiredBreadth.isCompleteCoverage)
        assertEquals(DataStatus.STALE, allExpiredBreadth.dataStatus)
        assertEquals(
            DataStatus.STALE,
            UpstoxMarketQuoteClient.classifyRestSnapshotStatus(expiredTs, openMarketMs, isExchangeOpen = true)
        )

        // 44 fresh (88%) + 6 expired (180_001 ms) -> expired dropped, coverage drops below 90%
        val partialFreshQuotes = nifty50.mapIndexed { index, sym ->
            val ts = if (index < 44) openMarketMs - 180_000L else expiredTs
            sym to buildQuote(sym, DataStatus.REST_SNAPSHOT, ts)
        }.toMap()
        val partialBreadth = MarketAnalyticsEngine.computeUniverseBreadth(
            universe = MarketUniverse.NIFTY_50,
            deduplicatedQuotes = partialFreshQuotes,
            indexQuotes = emptyMap(),
            nowEpochMs = openMarketMs
        )
        assertEquals(44, partialBreadth.trackedCount)
        assertFalse(partialBreadth.isCompleteCoverage)
        assertEquals(DataStatus.UNAVAILABLE, partialBreadth.dataStatus)
    }

    @Test
    fun `genuine LIVE WebSocket quotes allow 900_000 ms only with sufficient coverage and reject 900_001 ms`() {
        assertEquals(900_000L, MarketSessionEngine.SIGNAL_MAX_STALENESS_MS)
        val nifty50 = NseUniverseRegistry.symbolsForUniverse(MarketUniverse.NIFTY_50)

        // Exact 90% coverage (45/50) at exact 900_000 ms boundary -> LIVE
        val boundaryQuotes = nifty50.take(45).associateWith { sym ->
            buildQuote(sym, DataStatus.LIVE, openMarketMs - 900_000L)
        }
        val boundaryBreadth = MarketAnalyticsEngine.computeUniverseBreadth(
            universe = MarketUniverse.NIFTY_50,
            deduplicatedQuotes = boundaryQuotes,
            indexQuotes = emptyMap(),
            nowEpochMs = openMarketMs
        )
        assertEquals(45, boundaryBreadth.trackedCount)
        assertTrue(boundaryBreadth.isCompleteCoverage)
        assertEquals(DataStatus.LIVE, boundaryBreadth.dataStatus)

        // Below threshold (44/50 = 88%) -> NEVER LIVE
        val insufficientLiveQuotes = nifty50.take(44).associateWith { sym ->
            buildQuote(sym, DataStatus.LIVE, openMarketMs)
        }
        val insufficientBreadth = MarketAnalyticsEngine.computeUniverseBreadth(
            universe = MarketUniverse.NIFTY_50,
            deduplicatedQuotes = insufficientLiveQuotes,
            indexQuotes = emptyMap(),
            nowEpochMs = openMarketMs
        )
        assertEquals(44, insufficientBreadth.trackedCount)
        assertFalse(insufficientBreadth.isCompleteCoverage)
        assertEquals(DataStatus.UNAVAILABLE, insufficientBreadth.dataStatus)
        assertNotEquals(DataStatus.LIVE, insufficientBreadth.dataStatus)

        // Expired LIVE at 900_001 ms -> rejected -> STALE
        val expiredLiveQuotes = nifty50.associateWith { sym ->
            buildQuote(sym, DataStatus.LIVE, openMarketMs - 900_001L)
        }
        val expiredLiveBreadth = MarketAnalyticsEngine.computeUniverseBreadth(
            universe = MarketUniverse.NIFTY_50,
            deduplicatedQuotes = expiredLiveQuotes,
            indexQuotes = emptyMap(),
            nowEpochMs = openMarketMs
        )
        assertEquals(0, expiredLiveBreadth.trackedCount)
        assertFalse(expiredLiveBreadth.isCompleteCoverage)
        assertEquals(DataStatus.STALE, expiredLiveBreadth.dataStatus)

        // Intraday signal limit remains 900_000 ms for LIVE and blocks REST_SNAPSHOT even at 0 ms
        val liveAt900s = buildQuote("RELIANCE.NS", DataStatus.LIVE, openMarketMs - 900_000L)
        val liveAt900sPlus1 = buildQuote("TCS.NS", DataStatus.LIVE, openMarketMs - 900_001L)
        val freshRest = buildQuote("INFY.NS", DataStatus.REST_SNAPSHOT, openMarketMs)
        val assessment = MarketStrengthAssessment(
            condition = MarketCondition.BULLISH,
            headlineEn = "Bullish",
            headlineHi = "तेजी",
            explanationEn = "Test",
            explanationHi = "टेस्ट",
            niftyChangePct = 0.8,
            advancingPct = 80.0,
            decliningPct = 10.0,
            trackedStocksCount = 50
        )
        val signals = MarketAnalyticsEngine.generateIntradaySignals(
            stocks = listOf(liveAt900s, liveAt900sPlus1, freshRest),
            assessment = assessment,
            sectorMap = emptyMap(),
            nowEpochMs = openMarketMs
        ).associateBy { it.symbol }

        assertEquals(SignalAction.BUY, signals["RELIANCE.NS"]?.action)
        assertEquals(SignalAction.WAIT, signals["TCS.NS"]?.action)
        assertEquals(SignalAction.WAIT, signals["INFY.NS"]?.action)
    }

    @Test
    fun `EOD and cached quotes cannot become LIVE during market hours or weekend close`() {
        val nifty50 = NseUniverseRegistry.symbolsForUniverse(MarketUniverse.NIFTY_50)
        val eodQuotesOpen = nifty50.associateWith { sym ->
            buildQuote(sym, DataStatus.EOD, openMarketMs, source = "NSE EOD")
        }
        val openBreadth = MarketAnalyticsEngine.computeUniverseBreadth(
            universe = MarketUniverse.NIFTY_50,
            deduplicatedQuotes = eodQuotesOpen,
            indexQuotes = emptyMap(),
            nowEpochMs = openMarketMs
        )
        assertEquals(0, openBreadth.trackedCount)
        assertEquals(DataStatus.UNAVAILABLE, openBreadth.dataStatus)
        assertNotEquals(DataStatus.LIVE, openBreadth.dataStatus)

        // Outside market hours: genuine EOD within 96h stays EOD, never LIVE
        val eodQuotesClosed = nifty50.associateWith { sym ->
            buildQuote(sym, DataStatus.EOD, fridayEodMs, source = "NSE EOD")
        }
        val closedEodBreadth = MarketAnalyticsEngine.computeUniverseBreadth(
            universe = MarketUniverse.NIFTY_50,
            deduplicatedQuotes = eodQuotesClosed,
            indexQuotes = emptyMap(),
            nowEpochMs = closedMarketMs
        )
        assertEquals(50, closedEodBreadth.trackedCount)
        assertEquals(DataStatus.EOD, closedEodBreadth.dataStatus)
        assertNotEquals(DataStatus.LIVE, closedEodBreadth.dataStatus)

        // Outside market hours: cached LIVE cannot stay LIVE
        val liveQuotesClosed = nifty50.associateWith { sym ->
            buildQuote(sym, DataStatus.LIVE, fridayEodMs)
        }
        val closedLiveBreadth = MarketAnalyticsEngine.computeUniverseBreadth(
            universe = MarketUniverse.NIFTY_50,
            deduplicatedQuotes = liveQuotesClosed,
            indexQuotes = emptyMap(),
            nowEpochMs = closedMarketMs
        )
        assertNotEquals(DataStatus.LIVE, closedLiveBreadth.dataStatus)
        assertEquals(DataStatus.UNAVAILABLE, closedLiveBreadth.dataStatus)
    }

    @Test
    fun `missing negative future timestamps and invalid prices are rejected`() {
        val nifty50 = NseUniverseRegistry.symbolsForUniverse(MarketUniverse.NIFTY_50)
        val invalidQuotes = nifty50.mapIndexed { index, sym ->
            val q = when (index % 5) {
                0 -> buildQuote(sym, DataStatus.LIVE, 0L)
                1 -> buildQuote(sym, DataStatus.REST_SNAPSHOT, -1L)
                2 -> buildQuote(sym, DataStatus.LIVE, openMarketMs + 1_000L)
                3 -> buildQuote(sym, DataStatus.REST_SNAPSHOT, openMarketMs, price = 0.0)
                else -> buildQuote(sym, DataStatus.LIVE, openMarketMs, price = Double.NaN)
            }
            sym to q
        }.toMap()

        val breadth = MarketAnalyticsEngine.computeUniverseBreadth(
            universe = MarketUniverse.NIFTY_50,
            deduplicatedQuotes = invalidQuotes,
            indexQuotes = emptyMap(),
            nowEpochMs = openMarketMs
        )
        assertEquals(0, breadth.trackedCount)
        assertFalse(breadth.isCompleteCoverage)
        assertEquals(DataStatus.UNAVAILABLE, breadth.dataStatus)
    }

    @Test
    fun `sector scanner enforces 180_000 ms REST limit and rejects EOD during open market`() {
        val itSymbols = NseUniverseRegistry.symbolsForSector(NseSector.NIFTY_IT)
        val freshRestIt = itSymbols.associateWith { sym ->
            buildQuote(sym, DataStatus.REST_SNAPSHOT, openMarketMs - 180_000L)
        }
        val freshSectors = MarketAnalyticsEngine.computeSectorScanner(
            deduplicatedQuotes = freshRestIt,
            nowEpochMs = openMarketMs
        ).associateBy { it.sector }
        assertEquals(itSymbols.size, freshSectors[NseSector.NIFTY_IT]?.totalConstituents)

        val staleRestIt = itSymbols.associateWith { sym ->
            buildQuote(sym, DataStatus.REST_SNAPSHOT, openMarketMs - 180_001L)
        }
        val staleSectors = MarketAnalyticsEngine.computeSectorScanner(
            deduplicatedQuotes = staleRestIt,
            nowEpochMs = openMarketMs
        ).associateBy { it.sector }
        assertEquals(0, staleSectors[NseSector.NIFTY_IT]?.totalConstituents)

        val eodIt = itSymbols.associateWith { sym ->
            buildQuote(sym, DataStatus.EOD, openMarketMs)
        }
        val eodSectors = MarketAnalyticsEngine.computeSectorScanner(
            deduplicatedQuotes = eodIt,
            nowEpochMs = openMarketMs
        ).associateBy { it.sector }
        assertEquals(0, eodSectors[NseSector.NIFTY_IT]?.totalConstituents)
    }
}
