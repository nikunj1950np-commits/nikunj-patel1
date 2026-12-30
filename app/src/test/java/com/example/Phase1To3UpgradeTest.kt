package com.example

import com.example.data.ai.GeminiMarketAiService
import com.example.data.local.MarketHistoryDatabase
import com.example.data.remote.MarketProviderRegistry
import com.example.domain.engine.AdvancedTradingEngine
import com.example.domain.engine.ChartViewportState
import com.example.domain.engine.IntradaySuiteEngine
import com.example.domain.engine.MarketDecisionEngine
import com.example.domain.engine.MarketSessionEngine
import com.example.domain.engine.NseUniverseRegistry
import com.example.domain.engine.OhlcvBar
import com.example.domain.engine.OptionsAnalyticsEngine
import com.example.domain.engine.TechnicalIndicatorEngine
import com.example.domain.model.DataStatus
import com.example.domain.model.DerivativesChainSnapshot
import com.example.domain.model.IndexQuote
import com.example.domain.model.MacroQuote
import com.example.domain.model.MarketBreadthSummary
import com.example.domain.model.MarketUniverse
import com.example.domain.model.OptionBuildupType
import com.example.domain.model.OptionChainStrikeRow
import com.example.domain.model.OptionDecisionAction
import com.example.domain.model.SmartAlertItem
import com.example.domain.model.SmartAlertRuleType
import com.example.domain.model.StockQuote
import com.example.domain.model.StockTechnicals
import com.example.domain.model.TradeConfirmationStage
import com.example.domain.model.toIndexListCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class Phase1To3UpgradeTest {

    @Test
    fun phase1_allElevenUniversesComputeDetailedBreadthAndRegistryAligned() {
        assertEquals(11, MarketUniverse.entries.size)
        assertTrue(MarketUniverse.FINNIFTY in MarketUniverse.entries)
        assertTrue(NseUniverseRegistry.symbolsForUniverse(MarketUniverse.FINNIFTY).size >= 13)

        val dummyTech = StockTechnicals(
            vwap = 995.0,
            ema9 = 998.0,
            ema21 = 990.0,
            rsi14 = 58.0,
            macdLine = 2.0,
            macdSignal = 1.5,
            macdHistogram = 0.5,
            relativeVolume = 1.8,
            ema20 = 992.0,
            ema50 = 970.0,
            ema200 = 910.0
        )

        val quotes = NseUniverseRegistry.allStocks.associate { spec ->
            spec.symbol to StockQuote(
                symbol = spec.symbol,
                shortSymbol = spec.shortSymbol,
                name = spec.name,
                primarySector = spec.primarySector,
                sectors = spec.sectors,
                price = 1000.0,
                previousClose = 980.0,
                change = 20.0,
                changePercent = 2.04,
                volume = 500_000L,
                dayHigh = 1010.0,
                dayLow = 975.0,
                technicals = dummyTech,
                dataStatus = DataStatus.DELAYED,
                source = "Test",
                lastUpdatedEpochMs = 1_700_000_000_000L
            )
        }

        MarketUniverse.entries.forEach { univ ->
            val detail = AdvancedTradingEngine.computeDetailedUniverseBreadth(univ, quotes)
            assertEquals(univ, detail.universe)
            assertTrue("Universe ${univ.id} should have tracked > 0", detail.totalTracked > 0)
            assertEquals(100.0, detail.pctAboveEma20 ?: -1.0, 0.01)
            assertEquals(100.0, detail.pctAboveEma50 ?: -1.0, 0.01)
            assertEquals(100.0, detail.pctAboveEma200 ?: -1.0, 0.01)
            assertEquals(1_700_000_000_000L, detail.lastUpdatedEpochMs)
            // Verify every universe maps to a valid constituent explorer category with symbols
            val cat = univ.toIndexListCategory()
            assertTrue(NseUniverseRegistry.symbolsForIndexCategory(cat).isNotEmpty())
        }
    }

    @Test
    fun phase1_technicalIndicatorEngineComputesEma20_50_200AndMacdCross() {
        val bars = (1..240).map { i ->
            val base = if (i < 220) 1000.0 - i * 0.5 else 890.0 + (i - 220) * 14.0
            OhlcvBar(
                timestampSec = 1_700_000_000L + i * 86_400L,
                open = base - 2.0,
                high = base + 5.0,
                low = base - 5.0,
                close = base,
                volume = 1_000_000L
            )
        }
        val tech = TechnicalIndicatorEngine.computeTechnicals(
            intradayBars = bars,
            dailyBars = bars,
            currentPrice = bars.last().close,
            currentVolume = 1_000_000L
        )
        assertNotNull(tech.ema20)
        assertNotNull(tech.ema50)
        assertNotNull(tech.ema200)
        assertNotNull(tech.macdLine)
        assertNotNull(tech.macdSignal)
    }

    @Test
    fun phase1_geminiModelAndExplicitRoomMigrationsVerified() {
        assertEquals("gemini-3.8-flash", GeminiMarketAiService.PRIMARY_MODEL_NAME)
        assertFalse(GeminiMarketAiService.PRIMARY_MODEL_NAME.contains("1.5"))
        assertFalse(GeminiMarketAiService.PRIMARY_MODEL_NAME.contains("2.0"))
        assertFalse(GeminiMarketAiService.PRIMARY_MODEL_NAME.contains("2.5"))

        val migrations = MarketHistoryDatabase.ALL_MIGRATIONS
        assertEquals(5, migrations.size)
        assertEquals(1 to 2, migrations[0].startVersion to migrations[0].endVersion)
        assertEquals(2 to 3, migrations[1].startVersion to migrations[1].endVersion)
        assertEquals(3 to 4, migrations[2].startVersion to migrations[2].endVersion)
        assertEquals(4 to 5, migrations[3].startVersion to migrations[3].endVersion)
        assertEquals(5 to 6, migrations[4].startVersion to migrations[4].endVersion)
    }

    @Test
    fun phase2_marketSessionEngineSanitizesClosedMarketStatus() {
        // Sunday afternoon IST — both NSE and US markets are closed
        val cal = Calendar.getInstance(TimeZone.getTimeZone("Asia/Kolkata")).apply {
            set(2026, Calendar.NOVEMBER, 29, 14, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val sundayMs = cal.timeInMillis

        val indianStatus = MarketSessionEngine.sanitizeStatusForSymbol("RELIANCE.NS", DataStatus.LIVE, sundayMs)
        assertEquals(DataStatus.EOD, indianStatus)

        val usStatus = MarketSessionEngine.sanitizeStatusForSymbol("NVDA", DataStatus.LIVE, sundayMs)
        assertEquals(DataStatus.EOD, usStatus)

        // Delayed status stays delayed (never upgraded to LIVE)
        val delayedStatus = MarketSessionEngine.sanitizeStatusForSymbol("TCS.NS", DataStatus.DELAYED, sundayMs)
        assertEquals(DataStatus.DELAYED, delayedStatus)
    }

    @Test
    fun phase3_chartViewportMathPinchZoomPanAndCrosshair() {
        val totalBars = 120
        val initial = ChartViewportState(visibleCount = 55, panOffsetFromRight = 0)
        assertTrue(initial.isViewingLatest())
        assertEquals(65..119, initial.visibleRange(totalBars))

        // Pinch zoom IN (zoomFactor = 2f -> fewer visible bars)
        val zoomedIn = ChartViewportState.applyPinchZoom(initial, zoomFactor = 2.0f, totalBars = totalBars)
        assertTrue(zoomedIn.visibleCount < initial.visibleCount)
        assertTrue(zoomedIn.visibleCount >= ChartViewportState.MIN_VISIBLE_BARS)

        // Horizontal pan right (positive delta pulls older historical candles into view)
        val panned = ChartViewportState.applyHorizontalPan(
            current = zoomedIn,
            panDeltaPx = 200f,
            canvasWidthPx = 400f,
            totalBars = totalBars
        )
        assertFalse(panned.isViewingLatest())
        assertTrue(panned.panOffsetFromRight > 0)
        val range = panned.visibleRange(totalBars)
        assertTrue(range.last < totalBars - 1)

        // Crosshair bar index mapping stays strictly within bounds
        assertEquals(0, ChartViewportState.barIndexForX(0f, 400f, 50))
        assertEquals(49, ChartViewportState.barIndexForX(399.9f, 400f, 50))
        assertNull(ChartViewportState.barIndexForX(100f, 0f, 50))
    }

    @Test
    fun phase3_blackScholesGreeksAndUnusualOiVolumeSpikes() {
        val callGreeks = OptionsAnalyticsEngine.calculateBlackScholesGreeks(
            spotPrice = 24000.0,
            strikePrice = 24000.0,
            timeToExpiryYears = 14.0 / 365.0,
            impliedVolatilityPct = 15.0,
            isCall = true
        )
        val putGreeks = OptionsAnalyticsEngine.calculateBlackScholesGreeks(
            spotPrice = 24000.0,
            strikePrice = 24000.0,
            timeToExpiryYears = 14.0 / 365.0,
            impliedVolatilityPct = 15.0,
            isCall = false
        )
        assertNotNull(callGreeks)
        assertNotNull(putGreeks)
        assertTrue(callGreeks!!.isCalculated)
        assertEquals(OptionsAnalyticsEngine.CALCULATED_GREEKS_LABEL, callGreeks.sourceLabel)
        assertTrue("ATM Call delta should be ~0.50..0.56", callGreeks.delta in 0.48..0.58)
        assertTrue("ATM Put delta should be ~-0.52..-0.42", putGreeks!!.delta in -0.52..-0.42)
        assertTrue("Gamma must be positive", callGreeks.gamma > 0.0)
        assertTrue("Vega must be positive", callGreeks.vegaPer1PctIv > 0.0)
        assertTrue("Long option Theta/day must be negative", callGreeks.thetaPerDay < 0.0)
        assertTrue("Call Rho must be positive", callGreeks.rhoPer1PctRate > 0.0)
        assertTrue("Put Rho must be negative", putGreeks.rhoPer1PctRate < 0.0)

        // Expiry-day / non-positive TTE must return null safely
        assertNull(
            OptionsAnalyticsEngine.calculateBlackScholesGreeks(
                spotPrice = 24000.0,
                strikePrice = 24000.0,
                timeToExpiryYears = 0.0,
                impliedVolatilityPct = 15.0,
                isCall = true
            )
        )

        // Missing or invalid IV must return null (never fabricate Greeks)
        assertNull(
            OptionsAnalyticsEngine.calculateBlackScholesGreeks(
                spotPrice = 24000.0,
                strikePrice = 24000.0,
                timeToExpiryYears = 14.0 / 365.0,
                impliedVolatilityPct = 0.0,
                isCall = true
            )
        )
        assertNull(
            OptionsAnalyticsEngine.calculateBlackScholesGreeks(
                spotPrice = null,
                strikePrice = 24000.0,
                timeToExpiryYears = 14.0 / 365.0,
                impliedVolatilityPct = 15.0,
                isCall = true
            )
        )

        // Unusual OI & Volume spike detection
        fun strikeRow(
            strike: Double,
            ceOi: Long,
            ceChg: Long,
            ceVol: Long,
            ceBuildup: OptionBuildupType = OptionBuildupType.NEUTRAL,
            isAtm: Boolean = false
        ) = OptionChainStrikeRow(
            strikePrice = strike,
            ceLtp = 150.0,
            ceChange = -5.0,
            ceOi = ceOi,
            ceChangeInOi = ceChg,
            ceVolume = ceVol,
            ceIv = 15.0,
            ceBuildup = ceBuildup,
            peLtp = 140.0,
            peChange = 4.0,
            peOi = 60_000L,
            peChangeInOi = 1_200L,
            peVolume = 2_500L,
            peIv = 15.2,
            peBuildup = OptionBuildupType.NEUTRAL,
            isAtm = isAtm
        )

        val rows = listOf(
            strikeRow(23800.0, 50_000L, 1_000L, 2_000L),
            strikeRow(23900.0, 55_000L, 1_500L, 2_200L),
            strikeRow(24000.0, 180_000L, 95_000L, 220_000L, OptionBuildupType.SHORT_BUILDUP, isAtm = true),
            strikeRow(24100.0, 52_000L, 1_400L, 2_100L)
        )
        val alerts = OptionsAnalyticsEngine.detectUnusualOiAndVolumeSpikes("NIFTY 50", rows)
        assertTrue("Expected unusual OI+Volume spike alert on 24000 CE", alerts.any {
            it.strikePrice == 24000.0 && it.side == "CE" && it.alertType == "OI_AND_VOLUME_SPIKE"
        })
    }

    @Test
    fun phase2_staleDataBlocksConfirmedSignalsAndDecisionSignals() {
        val nowMs = 1_750_000_000_000L
        val staleTs = nowMs - MarketSessionEngine.SIGNAL_MAX_STALENESS_MS - 60_000L
        assertFalse(MarketSessionEngine.isDataFreshForSignal(DataStatus.LIVE, staleTs, nowMs))
        assertTrue(MarketSessionEngine.isDataFreshForSignal(DataStatus.LIVE, nowMs - 10_000L, nowMs))

        val bars = (1..40).map { i ->
            val p = 24000.0 + i * 25.0
            OhlcvBar(1_700_000_000L + i * 86_400L, p - 10, p + 15, p - 15, p, 2_000_000L)
        }
        val staleNifty = IndexQuote("^NSEI", "Nifty 50", "निफ्टी 50", 25000.0, 220.0, 0.89, 24780.0, 25020.0, 24760.0, DataStatus.LIVE, "NSE", staleTs)
        val freshBreadth = MarketBreadthSummary(MarketUniverse.NIFTY_50, 50, 50, 42, 6, 2, 7.0, 84.0, 12.0, 0.89, "Strong", "मजबूत", DataStatus.LIVE, "NSE", nowMs, "50/50")
        val vix = MacroQuote("INDIAVIX", "^INDIAVIX", "India VIX", "इंडिया VIX", "", 13.5, -2.1, DataStatus.LIVE, "NSE", nowMs)

        val confirmations = IntradaySuiteEngine.computeTradeConfirmations(
            indices = mapOf("^NSEI" to staleNifty),
            indexDailyBars = mapOf("^NSEI" to bars),
            macroQuotes = listOf(vix),
            niftyDerivatives = DerivativesChainSnapshot("NIFTY 50", 1_000_000L, 4.0, 1.35, 24900.0, 25200.0, 24800.0, -50_000L, 120_000L, DataStatus.LIVE, "NSE", nowMs, "NSE Test Chain"),
            bankNiftyDerivatives = null,
            breadthByUniverse = mapOf(MarketUniverse.NIFTY_50 to freshBreadth),
            nowEpochMs = nowMs
        )
        val niftyConfirm = confirmations.first { it.instrument == "NIFTY 50" }
        assertTrue("Stale quote must NEVER confirm a trade", niftyConfirm.stage != TradeConfirmationStage.CONFIRMED)

        val decision = MarketDecisionEngine.computeDecisionSnapshot(
            indices = mapOf("^NSEI" to staleNifty),
            indexDailyBars = mapOf("^NSEI" to bars),
            macroQuotes = listOf(vix),
            fiiDiiFlow = null,
            niftyDerivatives = null,
            bankNiftyDerivatives = null,
            breadthByUniverse = mapOf(MarketUniverse.NIFTY_50 to freshBreadth),
            sectorMetrics = emptyList(),
            officialNews = emptyList(),
            nowEpochMs = nowMs
        )
        assertEquals(OptionDecisionAction.WAIT, decision.tradingDecisions.first { it.instrument == "NIFTY 50" }.action)
    }

    @Test
    fun phase2_smartAlertsEvaluateMacdAndBreadthReversal() {
        val nowMs = 1_750_000_000_000L
        val techBull = StockTechnicals(1000.0, 1010.0, 1002.0, 62.0, 3.0, 2.0, 1.0, 1.6, isMacdBullishCross = true)
        val q = StockQuote("RELIANCE.NS", "RELIANCE", "Reliance", com.example.domain.model.NseSector.NIFTY_ENERGY, setOf(com.example.domain.model.NseSector.NIFTY_ENERGY), 1015.0, 1000.0, 15.0, 1.5, 5_000_000L, 1020.0, 998.0, techBull, DataStatus.LIVE, "NSE", nowMs)
        val breadth = MarketBreadthSummary(MarketUniverse.NIFTY_50, 50, 50, 36, 12, 2, 3.0, 72.0, 24.0, -0.35, "Bullish Div", "विचलन", DataStatus.LIVE, "NSE", nowMs, "50/50")
        val alerts = listOf(
            SmartAlertItem(1L, "RELIANCE.NS", "RELIANCE", SmartAlertRuleType.MACD_BULL_CROSS, null, true, 0L, "", nowMs - 600_000L),
            SmartAlertItem(2L, "^NSEI", "NIFTY 50", SmartAlertRuleType.BREADTH_REVERSAL, null, true, 0L, "", nowMs - 600_000L)
        )
        val triggered = IntradaySuiteEngine.evaluateSmartAlerts(
            alerts = alerts,
            indices = emptyMap(),
            stocks = mapOf("RELIANCE.NS" to q),
            niftyDerivatives = null,
            bankNiftyDerivatives = null,
            nowEpochMs = nowMs,
            indexDailyBars = emptyMap(),
            breadthByUniverse = mapOf(MarketUniverse.NIFTY_50 to breadth)
        )
        assertEquals(2, triggered.size)
        assertTrue(triggered.any { it.alert.ruleType == SmartAlertRuleType.MACD_BULL_CROSS })
        assertTrue(triggered.any { it.alert.ruleType == SmartAlertRuleType.BREADTH_REVERSAL })
    }

    @Test
    fun phase4_brokerReadinessContractsStrictlyEnforceReadOnlyNoOrders() {
        MarketProviderRegistry.brokerAdapters.forEach { adapter ->
            assertFalse("Broker adapter ${adapter.brokerId} must NEVER enable ordersSupported", adapter.capabilities.ordersSupported)
        }
        assertFalse(MarketProviderRegistry.usFeedAdapter.ordersSupported)
    }
}
