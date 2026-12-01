package com.example

import com.example.domain.engine.MarketAnalyticsEngine
import com.example.domain.engine.NseUniverseRegistry
import com.example.domain.engine.OhlcvBar
import com.example.domain.engine.TechnicalIndicatorEngine
import com.example.domain.model.DataStatus
import com.example.domain.model.IndexQuote
import com.example.domain.model.MarketCondition
import com.example.domain.model.MarketUniverse
import com.example.domain.model.NewsCountry
import com.example.domain.model.NseSector
import com.example.domain.model.SignalAction
import com.example.domain.model.StockFilterType
import com.example.domain.model.StockQuote
import com.example.domain.model.StockTechnicals
import com.example.domain.model.TrackingDimension
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MarketIntelligenceEngineTest {

    private fun buildSampleQuote(
        symbol: String,
        pctChange: Double,
        volume: Long = 1_500_000L,
        price: Double = 1000.0,
        status: DataStatus = DataStatus.DELAYED,
        technicals: StockTechnicals = StockTechnicals(
            vwap = 990.0,
            ema9 = 995.0,
            ema21 = 980.0,
            rsi14 = 64.0,
            macdLine = 4.2,
            macdSignal = 2.1,
            macdHistogram = 2.1,
            relativeVolume = 1.6,
            isCrossingVwap = false,
            isEma921BullishCross = true,
            isEma921BearishCross = false
        ),
        timestampMs: Long = System.currentTimeMillis()
    ): StockQuote {
        val meta = NseUniverseRegistry.bySymbol[symbol]
            ?: error("Unknown symbol $symbol in test")
        val prevClose = price / (1.0 + pctChange / 100.0)
        return StockQuote(
            symbol = meta.symbol,
            shortSymbol = meta.shortSymbol,
            name = meta.name,
            primarySector = meta.primarySector,
            sectors = meta.sectors,
            price = price,
            previousClose = prevClose,
            change = price - prevClose,
            changePercent = pctChange,
            volume = volume,
            dayHigh = price * 1.015,
            dayLow = price * 0.985,
            technicals = technicals,
            dataStatus = status,
            source = "Unit Test Verified Feed",
            lastUpdatedEpochMs = timestampMs
        )
    }

    @Test
    fun `registry has exact deduplicated counts for Nifty 50, Sensex 30, Bank Nifty and all 15 sectors`() {
        val nifty50 = NseUniverseRegistry.symbolsForUniverse(MarketUniverse.NIFTY_50)
        val sensex30 = NseUniverseRegistry.symbolsForUniverse(MarketUniverse.SENSEX_30)
        val bankNifty = NseUniverseRegistry.symbolsForUniverse(MarketUniverse.BANK_NIFTY)

        assertEquals(50, nifty50.size)
        assertEquals(50, nifty50.distinct().size)
        assertEquals(30, sensex30.size)
        assertEquals(30, sensex30.distinct().size)
        assertEquals(12, bankNifty.size)
        assertEquals(12, bankNifty.distinct().size)

        // Every one of the 15 sectors must have tracked constituents
        assertEquals(15, NseSector.entries.size)
        NseSector.entries.forEach { sector ->
            val list = NseUniverseRegistry.symbolsForSector(sector)
            assertTrue("Sector ${sector.titleEn} must have constituents", list.size >= 4)
        }
    }

    @Test
    fun `all 9 index universes calculate breadth independently without double counting`() {
        val allQuotes = NseUniverseRegistry.allStocks.mapIndexed { idx, meta ->
            val pct = if (idx % 3 == 0) -1.2 else 1.4
            meta.symbol to buildSampleQuote(meta.symbol, pct)
        }.toMap()

        val indexQuotes = mapOf(
            "^NSEI" to IndexQuote("^NSEI", "Nifty 50", "निफ्टी 50", 24500.0, 150.0, 0.62, 24350.0, 24550.0, 24380.0, DataStatus.DELAYED, "Test", System.currentTimeMillis())
        )

        MarketUniverse.entries.forEach { universe ->
            val breadth = MarketAnalyticsEngine.computeUniverseBreadth(universe, allQuotes, indexQuotes)
            assertEquals(
                "Total tracked must equal UP + DOWN + UNCH for ${universe.titleEn}",
                breadth.trackedCount,
                breadth.advancing + breadth.declining + breadth.unchanged
            )
            assertTrue(breadth.trackedCount > 0)
            assertTrue(breadth.adRatio > 0.0)
        }
    }

    @Test
    fun `market strength and divergence engine evaluates all 4 conditions accurately`() {
        val niftySymbols = NseUniverseRegistry.symbolsForUniverse(MarketUniverse.NIFTY_50)

        // 1. BULLISH: Nifty positive & > 65% advancing (38/50 = 76% UP)
        val bullQuotes = niftySymbols.mapIndexed { i, s ->
            s to buildSampleQuote(s, if (i < 38) 1.5 else -0.8)
        }.toMap()
        val bullBreadth = MarketAnalyticsEngine.computeUniverseBreadth(MarketUniverse.NIFTY_50, bullQuotes, emptyMap())
        val bullAssess = MarketAnalyticsEngine.assessMarketStrengthAndDivergence(0.85, bullBreadth)
        assertEquals(MarketCondition.BULLISH, bullAssess.condition)

        // 2. BEARISH: Nifty negative & > 65% declining (38/50 = 76% DOWN)
        val bearQuotes = niftySymbols.mapIndexed { i, s ->
            s to buildSampleQuote(s, if (i < 38) -1.6 else 0.7)
        }.toMap()
        val bearBreadth = MarketAnalyticsEngine.computeUniverseBreadth(MarketUniverse.NIFTY_50, bearQuotes, emptyMap())
        val bearAssess = MarketAnalyticsEngine.assessMarketStrengthAndDivergence(-0.92, bearBreadth)
        assertEquals(MarketCondition.BEARISH, bearAssess.condition)

        // 3. BEARISH DIVERGENCE: Nifty positive & > 60% declining (34/50 = 68% DOWN)
        val bearDivQuotes = niftySymbols.mapIndexed { i, s ->
            s to buildSampleQuote(s, if (i < 34) -1.2 else 1.8)
        }.toMap()
        val bearDivBreadth = MarketAnalyticsEngine.computeUniverseBreadth(MarketUniverse.NIFTY_50, bearDivQuotes, emptyMap())
        val bearDivAssess = MarketAnalyticsEngine.assessMarketStrengthAndDivergence(0.45, bearDivBreadth)
        assertEquals(MarketCondition.DIVERGENCE, bearDivAssess.condition)

        // 4. BULLISH DIVERGENCE: Nifty negative & > 60% advancing (34/50 = 68% UP)
        val bullDivQuotes = niftySymbols.mapIndexed { i, s ->
            s to buildSampleQuote(s, if (i < 34) 1.3 else -1.5)
        }.toMap()
        val bullDivBreadth = MarketAnalyticsEngine.computeUniverseBreadth(MarketUniverse.NIFTY_50, bullDivQuotes, emptyMap())
        val bullDivAssess = MarketAnalyticsEngine.assessMarketStrengthAndDivergence(-0.35, bullDivBreadth)
        assertEquals(MarketCondition.DIVERGENCE, bullDivAssess.condition)

        // 5. NEUTRAL: 50/50 split
        val neutralQuotes = niftySymbols.mapIndexed { i, s ->
            s to buildSampleQuote(s, if (i < 25) 0.5 else -0.5)
        }.toMap()
        val neutralBreadth = MarketAnalyticsEngine.computeUniverseBreadth(MarketUniverse.NIFTY_50, neutralQuotes, emptyMap())
        val neutralAssess = MarketAnalyticsEngine.assessMarketStrengthAndDivergence(0.10, neutralBreadth)
        assertEquals(MarketCondition.NEUTRAL, neutralAssess.condition)
    }

    @Test
    fun `sector scanner sorts 15 sectors strongest to weakest and rotation identifies top and bottom 5`() {
        val quotes = NseUniverseRegistry.allStocks.associate { meta ->
            val pct = when (meta.primarySector) {
                NseSector.NIFTY_DEFENCE -> 3.4
                NseSector.NIFTY_IT -> 2.1
                NseSector.NIFTY_REALTY -> -2.7
                NseSector.NIFTY_MEDIA -> -1.9
                else -> 0.4
            }
            meta.symbol to buildSampleQuote(meta.symbol, pct)
        }

        val sectors = MarketAnalyticsEngine.computeSectorScanner(quotes)
        assertEquals(15, sectors.size)
        assertEquals(NseSector.NIFTY_DEFENCE, sectors.first().sector)
        assertEquals(NseSector.NIFTY_REALTY, sectors.last().sector)

        val rotation = MarketAnalyticsEngine.computeSectorRotation(sectors)
        assertEquals(5, rotation.strongestFive.size)
        assertEquals(5, rotation.weakestFive.size)
        assertEquals(NseSector.NIFTY_DEFENCE, rotation.strongestFive.first().sector)
    }

    @Test
    fun `technical indicator engine computes valid EMA 9, EMA 21, RSI 14, MACD, VWAP, and RVOL`() {
        val dailyBars = (1..50).map { day ->
            val close = 100.0 + day * 1.5 + (if (day % 2 == 0) 0.8 else -0.4)
            OhlcvBar(
                timestampSec = 1_700_000_000L + day * 86400L,
                open = close - 1.0,
                high = close + 2.0,
                low = close - 2.0,
                close = close,
                volume = 1_000_000L
            )
        }
        val intradayBars = (1..10).map { bar ->
            OhlcvBar(
                timestampSec = 1_705_000_000L + bar * 300L,
                open = 174.0,
                high = 178.0,
                low = 173.0,
                close = 176.5,
                volume = 180_000L
            )
        }

        val tech = TechnicalIndicatorEngine.computeTechnicals(
            intradayBars = intradayBars,
            dailyBars = dailyBars,
            currentPrice = 177.0,
            currentVolume = 2_000_000L
        )

        assertNotNull(tech.ema9)
        assertNotNull(tech.ema21)
        assertNotNull(tech.rsi14)
        assertNotNull(tech.macdLine)
        assertNotNull(tech.vwap)
        assertNotNull(tech.relativeVolume)
        assertTrue(tech.ema9!! > tech.ema21!!)
        assertTrue(tech.rsi14!! in 50.0..100.0)
        assertEquals(2.0, tech.relativeVolume!!, 0.05)
        assertTrue(tech.isComplete)
    }

    @Test
    fun `intraday signal engine blocks signals on incomplete or unavailable data and generates BUY on strong confluence`() {
        val strongStock = buildSampleQuote("HAL.NS", pctChange = 2.8, price = 4200.0, status = DataStatus.LIVE)
        val incompleteStock = buildSampleQuote(
            "TCS.NS",
            pctChange = 2.5,
            status = DataStatus.LIVE,
            technicals = StockTechnicals(null, null, null, null, null, null, null, null)
        )
        val unavailableStock = buildSampleQuote("INFY.NS", pctChange = 2.5, status = DataStatus.UNAVAILABLE)

        val bullBreadth = MarketAnalyticsEngine.computeUniverseBreadth(
            MarketUniverse.NIFTY_50,
            NseUniverseRegistry.symbolsForUniverse(MarketUniverse.NIFTY_50).associateWith { buildSampleQuote(it, 1.5) },
            emptyMap()
        )
        val bullAssess = MarketAnalyticsEngine.assessMarketStrengthAndDivergence(0.9, bullBreadth)
        val sectors = MarketAnalyticsEngine.computeSectorScanner(mapOf(strongStock.symbol to strongStock))
            .associateBy { it.sector }

        val signals = MarketAnalyticsEngine.generateIntradaySignals(
            stocks = listOf(strongStock, incompleteStock, unavailableStock),
            assessment = bullAssess,
            sectorMap = sectors
        )

        assertEquals(2, signals.size)
        val hal = signals.first { it.shortSymbol == "HAL" }
        assertEquals(SignalAction.BUY, hal.action)
        assertNotNull(hal.stopLoss)
        assertNotNull(hal.target1)
        assertNotNull(hal.target2)

        val infy = signals.first { it.shortSymbol == "INFY" }
        assertEquals(SignalAction.WAIT, infy.action)
        assertNull(infy.stopLoss)
        assertNull(infy.target1)
    }

    @Test
    fun `all 20 India-US tracking dimensions exist and classify headlines accurately`() {
        assertEquals(20, TrackingDimension.entries.size)
        assertEquals(
            TrackingDimension.US_TARIFFS,
            TrackingDimension.classifyHeadline("White House announces reciprocal tariffs and import duty hike", NewsCountry.USA)
        )
        assertEquals(
            TrackingDimension.RBI_POLICY,
            TrackingDimension.classifyHeadline("RBI MPC keeps repo rate unchanged in monetary policy review", NewsCountry.INDIA)
        )
        assertEquals(
            TrackingDimension.INDIAN_DEFENCE,
            TrackingDimension.classifyHeadline("Ministry of Defence clears HAL and BEL Tejas missile defence orders", NewsCountry.INDIA)
        )
        assertEquals(
            TrackingDimension.SEMICONDUCTORS,
            TrackingDimension.classifyHeadline("India and US sign CHIPS Act semiconductor fab agreement", NewsCountry.GLOBAL)
        )
    }

    @Test
    fun `stock filters and search operate across gainers, losers, volume, VWAP, and EMA crossovers`() {
        val q1 = buildSampleQuote("RELIANCE.NS", 3.2, volume = 9_000_000L)
        val q2 = buildSampleQuote("TCS.NS", -2.4, volume = 4_000_000L)
        val list = listOf(q1, q2)

        assertEquals("RELIANCE", MarketAnalyticsEngine.filterStocks(list, StockFilterType.TOP_20_GAINERS).first().shortSymbol)
        assertEquals("TCS", MarketAnalyticsEngine.filterStocks(list, StockFilterType.TOP_20_LOSERS).first().shortSymbol)
        assertEquals("RELIANCE", MarketAnalyticsEngine.filterStocks(list, StockFilterType.HIGHEST_VOLUME).first().shortSymbol)
        assertEquals(1, MarketAnalyticsEngine.filterStocks(list, StockFilterType.ALL, query = "TCS").size)
    }
}
