package com.example

import com.example.domain.engine.AdvancedMarketScannerEngine
import com.example.domain.engine.AdvancedOptionsIntelligenceEngine
import com.example.domain.engine.AdvancedTradingEngine
import com.example.domain.engine.IntradaySuiteEngine
import com.example.domain.engine.MarketAnalyticsEngine
import com.example.domain.engine.MarketDecisionEngine
import com.example.domain.engine.MarketSessionEngine
import com.example.domain.engine.OhlcvBar
import com.example.domain.engine.OptionActionRecommendation
import com.example.domain.engine.ScannerMode
import com.example.domain.engine.SetupBias
import com.example.domain.engine.StockDeepAnalysisEngine
import com.example.domain.model.BreakoutFilterType
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.DataStatus
import com.example.domain.model.DerivativesChainSnapshot
import com.example.domain.model.IndexQuote
import com.example.domain.model.IntradayTipAction
import com.example.domain.model.MacroQuote
import com.example.domain.model.MarketBreadthSummary
import com.example.domain.model.MarketCondition
import com.example.domain.model.MarketStrengthAssessment
import com.example.domain.model.MarketUniverse
import com.example.domain.model.NseSector
import com.example.domain.model.OptionBuildupType
import com.example.domain.model.OptionChainStrikeRow
import com.example.domain.model.OptionDecisionAction
import com.example.domain.model.SignalAction
import com.example.domain.model.StockQuote
import com.example.domain.model.StockRecommendation
import com.example.domain.model.StockTechnicals
import com.example.domain.model.TradeConfirmationStage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

/**
 * Phase 3 Unit Test Suite:
 * Verifies the Unified Live Data Validation Policy across ALL signal generation paths:
 * 1. Fresh LIVE data within 15 minutes
 * 2. LIVE data older than 15 minutes
 * 3. DELAYED data
 * 4. EOD data
 * 5. UNAVAILABLE data
 * 6. Missing timestamp (<= 0L)
 * 7. Future timestamp (> nowEpochMs)
 * 8. All scanner, breakout, deep analysis, intraday tips, market decision, trade confirmation & options paths
 * 9. Valid Swing EOD analysis with explicit EOD/SWING labeling
 */
class SignalDataValidationPolicyTest {

    private fun liveSessionEpochIst(): Long {
        val cal = Calendar.getInstance(TimeZone.getTimeZone("Asia/Kolkata")).apply {
            set(2026, Calendar.NOVEMBER, 25, 11, 15, 0) // Wednesday 11:15 AM IST (NSE open)
            set(Calendar.MILLISECOND, 0)
        }
        return cal.timeInMillis
    }

    private fun buildBreakoutBars(nowMs: Long, startPrice: Double = 1000.0, direction: Int = 1): List<OhlcvBar> {
        var price = startPrice
        val count = 60
        val endSec = nowMs / 1000L
        return (0 until count).map { i ->
            val pctMove = when {
                i < 44 -> if (i % 2 == 0) 0.005 else -0.0049
                i == 46 || i == 49 || i == 52 || i == 55 || i == 57 -> -0.0055 * direction
                i == count - 1 -> 0.012 * direction
                else -> 0.0075 * direction
            }
            val open = price
            val close = (price * (1.0 + pctMove)).coerceAtLeast(10.0)
            val high = maxOf(open, close) * 1.003
            val low = minOf(open, close) * 0.997
            price = close
            val vol = if (i == count - 1) 2_000_000L else 500_000L
            OhlcvBar(
                timestampSec = endSec - (count - 1 - i) * 300L,
                open = open,
                high = high,
                low = low,
                close = close,
                volume = vol
            )
        }
    }

    private fun bullishStock(status: DataStatus, timestampMs: Long): StockQuote {
        val tech = StockTechnicals(
            vwap = 1000.0,
            ema9 = 1018.0,
            ema21 = 1004.0,
            rsi14 = 66.0,
            macdLine = 4.5,
            macdSignal = 2.0,
            macdHistogram = 2.5,
            relativeVolume = 2.1,
            isEma921BullishCross = true,
            isMacdBullishCross = true,
            ema20 = 1010.0,
            ema50 = 985.0,
            ema200 = 930.0
        )
        return StockQuote(
            symbol = "RELIANCE.NS",
            shortSymbol = "RELIANCE",
            name = "Reliance Industries",
            primarySector = NseSector.NIFTY_ENERGY,
            sectors = setOf(NseSector.NIFTY_ENERGY),
            price = 1024.0,
            previousClose = 1000.0,
            change = 24.0,
            changePercent = 2.4,
            volume = 2_400_000L,
            dayHigh = 1025.0,
            dayLow = 998.0,
            technicals = tech,
            dataStatus = status,
            source = "NSE Test Feed",
            lastUpdatedEpochMs = timestampMs
        )
    }

    private fun bullishIndex(status: DataStatus, timestampMs: Long, price: Double): IndexQuote {
        return IndexQuote(
            symbol = "^NSEI",
            nameEn = "NIFTY 50",
            nameHi = "निफ्टी 50",
            price = price,
            change = 220.0,
            changePercent = 0.95,
            previousClose = price - 220.0,
            dayHigh = price + 15.0,
            dayLow = price - 240.0,
            dataStatus = status,
            source = "NSE Live",
            lastUpdatedEpochMs = timestampMs
        )
    }

    private fun bullishBreadth(status: DataStatus, timestampMs: Long): MarketBreadthSummary {
        return MarketBreadthSummary(
            universe = MarketUniverse.NIFTY_50,
            trackedCount = 50,
            officialCount = 50,
            advancing = 42,
            declining = 6,
            unchanged = 2,
            adRatio = 7.0,
            advancingPct = 84.0,
            decliningPct = 12.0,
            indexChangePercent = 0.95,
            overallStrengthEn = "Strong Bullish",
            overallStrengthHi = "मजबूत तेजी",
            dataStatus = status,
            source = "NSE",
            lastUpdatedEpochMs = timestampMs,
            coverageNote = "50/50"
        )
    }

    private fun bullishOptionsRows(): List<OptionChainStrikeRow> {
        return listOf(
            OptionChainStrikeRow(
                strikePrice = 24000.0,
                ceLtp = 180.0, ceChange = 12.0, ceOi = 10_000L, ceChangeInOi = 1_000L, ceVolume = 50_000L, ceIv = 14.5, ceBuildup = OptionBuildupType.LONG_BUILDUP,
                peLtp = 60.0, peChange = -8.0, peOi = 45_000L, peChangeInOi = 5_500L, peVolume = 75_000L, peIv = 15.2, peBuildup = OptionBuildupType.SHORT_BUILDUP
            )
        )
    }

    @Test
    fun `1_core validator handles all 7 intraday conditions cleanly`() {
        val now = liveSessionEpochIst()

        // 1. Fresh LIVE within 15 minutes -> valid
        assertTrue(MarketSessionEngine.validateIntradayData(DataStatus.LIVE, now - 5 * 60_000L, now).isValid)
        assertTrue(MarketSessionEngine.validateIntradayData(DataStatus.LIVE, now - MarketSessionEngine.SIGNAL_MAX_STALENESS_MS, now).isValid)
        assertTrue(MarketSessionEngine.isDataFreshForSignal(DataStatus.LIVE, now - 1_000L, now))

        // 2. LIVE older than 15 minutes -> invalid (STALE)
        val stale = MarketSessionEngine.validateIntradayData(DataStatus.LIVE, now - (15 * 60_000L + 1L), now)
        assertFalse(stale.isValid)
        assertEquals(MarketSessionEngine.DataFreshnessFailure.STALE, stale.failure)

        // 3. DELAYED -> invalid
        val delayed = MarketSessionEngine.validateIntradayData(DataStatus.DELAYED, now - 1_000L, now)
        assertFalse(delayed.isValid)
        assertEquals(MarketSessionEngine.DataFreshnessFailure.DELAYED, delayed.failure)

        // 4. EOD -> invalid for intraday
        val eod = MarketSessionEngine.validateIntradayData(DataStatus.EOD, now - 1_000L, now)
        assertFalse(eod.isValid)
        assertEquals(MarketSessionEngine.DataFreshnessFailure.EOD, eod.failure)

        // 5. UNAVAILABLE -> invalid
        val unavail = MarketSessionEngine.validateIntradayData(DataStatus.UNAVAILABLE, now - 1_000L, now)
        assertFalse(unavail.isValid)
        assertEquals(MarketSessionEngine.DataFreshnessFailure.UNAVAILABLE, unavail.failure)

        // 6. Missing timestamp (0L / negative) -> invalid
        val missing0 = MarketSessionEngine.validateIntradayData(DataStatus.LIVE, 0L, now)
        assertFalse(missing0.isValid)
        assertEquals(MarketSessionEngine.DataFreshnessFailure.MISSING_TIMESTAMP, missing0.failure)
        assertFalse(MarketSessionEngine.validateIntradayData(DataStatus.LIVE, -100L, now).isValid)

        // 7. Future timestamp -> invalid
        val future = MarketSessionEngine.validateIntradayData(DataStatus.LIVE, now + 60_000L, now)
        assertFalse(future.isValid)
        assertEquals(MarketSessionEngine.DataFreshnessFailure.FUTURE_TIMESTAMP, future.failure)
        assertFalse(MarketSessionEngine.isDataFreshForSignal(DataStatus.LIVE, now + 60_000L, now))
    }

    @Test
    fun `2_intraday scanner and breakout scanner allow fresh LIVE and block stale delayed EOD unavailable missing future`() {
        val now = liveSessionEpochIst()
        val freshLive = bullishStock(DataStatus.LIVE, now - 2 * 60_000L)

        // Valid fresh LIVE -> actionable BULLISH intraday setup & breakout trigger
        val validScan = AdvancedMarketScannerEngine.scanIntraday(listOf(freshLive), "5m", nowEpochMs = now)
        assertEquals(SetupBias.BULLISH, validScan.first().bias)
        assertTrue(validScan.first().confirmationScore >= 55)
        assertNotNull(IntradaySuiteEngine.scanBreakoutsAndBreakdowns(listOf(freshLive), nowEpochMs = now).firstOrNull())

        val invalidQuotes = listOf(
            "STALE" to bullishStock(DataStatus.LIVE, now - 20 * 60_000L),
            "DELAYED" to bullishStock(DataStatus.DELAYED, now - 60_000L),
            "EOD" to bullishStock(DataStatus.EOD, now - 60_000L),
            "UNAVAILABLE" to bullishStock(DataStatus.UNAVAILABLE, now - 60_000L),
            "MISSING_TS" to bullishStock(DataStatus.LIVE, 0L),
            "FUTURE_TS" to bullishStock(DataStatus.LIVE, now + 120_000L)
        )

        for ((label, badQuote) in invalidQuotes) {
            val scanRes = AdvancedMarketScannerEngine.scanIntraday(listOf(badQuote), "5m", nowEpochMs = now)
            assertTrue("$label should emit WAIT record rather than dropping silently", scanRes.isNotEmpty())
            assertEquals("$label must block to WAIT", SetupBias.WAIT, scanRes.first().bias)
            assertEquals("$label score must be 0", 0, scanRes.first().confirmationScore)
            assertEquals("$label SL must be cleared", "—", scanRes.first().stopLoss)
            assertEquals("$label T1 must be cleared", "—", scanRes.first().target1)

            val breakouts = IntradaySuiteEngine.scanBreakoutsAndBreakdowns(
                stocks = listOf(badQuote),
                filter = BreakoutFilterType.ALL,
                nowEpochMs = now
            )
            assertTrue("$label must NOT trigger intraday breakout items", breakouts.isEmpty())
        }
    }

    @Test
    fun `3_market analytics intraday signals enforce 15m LIVE rule and block all invalid feeds to WAIT`() {
        val now = liveSessionEpochIst()
        val assessment = MarketStrengthAssessment(
            condition = MarketCondition.BULLISH,
            headlineEn = "Bullish",
            headlineHi = "तेजी",
            explanationEn = "Aligned",
            explanationHi = "समान",
            niftyChangePct = 1.2,
            advancingPct = 82.0,
            decliningPct = 14.0,
            trackedStocksCount = 50
        )

        val fresh = bullishStock(DataStatus.LIVE, now - 5 * 60_000L)
        val freshSignals = MarketAnalyticsEngine.generateIntradaySignals(
            stocks = listOf(fresh),
            assessment = assessment,
            sectorMap = emptyMap(),
            nowEpochMs = now
        )
        assertEquals(SignalAction.BUY, freshSignals.first().action)
        assertNotNull(freshSignals.first().stopLoss)
        assertNotNull(freshSignals.first().target1)

        val invalidFeeds = listOf(
            bullishStock(DataStatus.LIVE, now - 16 * 60_000L),
            bullishStock(DataStatus.DELAYED, now - 60_000L),
            bullishStock(DataStatus.EOD, now - 60_000L),
            bullishStock(DataStatus.UNAVAILABLE, now - 60_000L),
            bullishStock(DataStatus.LIVE, 0L),
            bullishStock(DataStatus.LIVE, now + 60_000L)
        )
        invalidFeeds.forEach { bad ->
            val res = MarketAnalyticsEngine.generateIntradaySignals(
                stocks = listOf(bad),
                assessment = assessment,
                sectorMap = emptyMap(),
                nowEpochMs = now
            )
            assertEquals("Invalid feed ${bad.dataStatus} ts=${bad.lastUpdatedEpochMs} must return WAIT", SignalAction.WAIT, res.first().action)
            assertNull(res.first().entryZoneLow)
            assertNull(res.first().stopLoss)
            assertNull(res.first().target1)
            assertEquals("N/A", res.first().riskRewardRatio)
        }
    }

    @Test
    fun `4_stock deep analysis enforces intraday LIVE policy and swing EOD-or-LIVE policy with explicit EOD SWING label`() {
        val now = liveSessionEpochIst()
        val bars = buildBreakoutBars(now - 300_000L, 1000.0, direction = 1)
        val last = bars.last()
        val prev = bars[bars.size - 2]

        // Valid fresh LIVE intraday (5m) -> BUY_BULLISH
        val liveM5 = StockDeepAnalysisEngine.analyzeStock(
            symbol = "RELIANCE.NS",
            fallbackQuote = null,
            timeframe = ChartTimeframe.M5,
            bars = bars,
            currentPrice = last.close * 1.005,
            previousClose = prev.close,
            dayHigh = last.high * 1.005,
            dayLow = last.low,
            volume = 2_500_000L,
            dataStatus = DataStatus.LIVE,
            source = "NSE Live",
            dataTimestampEpochMs = now - 3 * 60_000L,
            allNews = emptyList(),
            nowEpochMs = now
        )
        assertEquals(StockRecommendation.BUY_BULLISH, liveM5.recommendation)
        assertNotNull(liveM5.stopLoss)
        assertNotNull(liveM5.target1)

        // All invalid intraday states on M5 -> WAIT with null SL/targets
        val badIntradayCases = listOf(
            DataStatus.LIVE to (now - 16 * 60_000L),
            DataStatus.DELAYED to (now - 60_000L),
            DataStatus.EOD to (now - 60_000L),
            DataStatus.UNAVAILABLE to (now - 60_000L),
            DataStatus.LIVE to 0L,
            DataStatus.LIVE to (now + 60_000L)
        )
        badIntradayCases.forEach { (status, ts) ->
            val res = StockDeepAnalysisEngine.analyzeStock(
                symbol = "RELIANCE.NS",
                fallbackQuote = null,
                timeframe = ChartTimeframe.M5,
                bars = bars,
                currentPrice = last.close * 1.005,
                previousClose = prev.close,
                dayHigh = last.high * 1.005,
                dayLow = last.low,
                volume = 2_500_000L,
                dataStatus = status,
                source = "Test",
                dataTimestampEpochMs = ts,
                allNews = emptyList(),
                nowEpochMs = now
            )
            assertEquals("M5 ($status ts=$ts) must return WAIT", StockRecommendation.WAIT, res.recommendation)
            assertNull(res.entryZoneLow)
            assertNull(res.stopLoss)
            assertNull(res.target1)
            assertTrue(res.conflictingSignals.isNotEmpty())
        }

        // Valid Swing EOD analysis on D1 -> BUY_BULLISH explicitly labeled as EOD/SWING
        val swingEod = StockDeepAnalysisEngine.analyzeStock(
            symbol = "RELIANCE.NS",
            fallbackQuote = null,
            timeframe = ChartTimeframe.D1,
            bars = bars,
            currentPrice = last.close * 1.005,
            previousClose = prev.close,
            dayHigh = last.high * 1.005,
            dayLow = last.low,
            volume = 2_500_000L,
            dataStatus = DataStatus.EOD,
            source = "NSE EOD",
            dataTimestampEpochMs = now - 12 * 60 * 60_000L,
            allNews = emptyList(),
            nowEpochMs = now
        )
        assertEquals(StockRecommendation.BUY_BULLISH, swingEod.recommendation)
        assertTrue(swingEod.suggestedHoldingPeriod.startsWith("EOD/SWING"))
        assertTrue(swingEod.setupExplanation.contains("EOD/SWING"))
        assertTrue(swingEod.reasons.any { it.contains("EOD/SWING") })

        // Delayed / stale (>96h) / future / unavailable / missing-ts must be blocked even on D1 Swing
        val badSwingCases = listOf(
            DataStatus.DELAYED to (now - 60_000L),
            DataStatus.UNAVAILABLE to (now - 60_000L),
            DataStatus.EOD to (now - 100L * 60L * 60L * 1000L),
            DataStatus.EOD to 0L,
            DataStatus.EOD to (now + 60_000L)
        )
        badSwingCases.forEach { (status, ts) ->
            val res = StockDeepAnalysisEngine.analyzeStock(
                symbol = "RELIANCE.NS",
                fallbackQuote = null,
                timeframe = ChartTimeframe.D1,
                bars = bars,
                currentPrice = last.close * 1.005,
                previousClose = prev.close,
                dayHigh = last.high * 1.005,
                dayLow = last.low,
                volume = 2_500_000L,
                dataStatus = status,
                source = "Test",
                dataTimestampEpochMs = ts,
                allNews = emptyList(),
                nowEpochMs = now
            )
            assertEquals("D1 Swing ($status ts=$ts) must block to WAIT", StockRecommendation.WAIT, res.recommendation)
            assertNull(res.stopLoss)
        }
    }

    @Test
    fun `5_swing scanner validates EOD and LIVE and rejects DELAYED UNAVAILABLE stale missing future`() {
        val now = liveSessionEpochIst()
        val validEod = bullishStock(DataStatus.EOD, now - 18 * 60 * 60_000L)
        val eodResults = AdvancedMarketScannerEngine.scanSwing(listOf(validEod), nowEpochMs = now)
        assertEquals(SetupBias.BULLISH, eodResults.first().bias)
        assertEquals(ScannerMode.SWING, eodResults.first().mode)
        assertTrue(eodResults.first().timeframe.contains("EOD / SWING"))
        assertTrue(eodResults.first().supportingIndicators.any { it.contains("EOD/SWING") })

        val badSwingQuotes = listOf(
            bullishStock(DataStatus.DELAYED, now - 60_000L),
            bullishStock(DataStatus.UNAVAILABLE, now - 60_000L),
            bullishStock(DataStatus.HISTORICAL, now - 60_000L),
            bullishStock(DataStatus.EOD, now - 110L * 60L * 60L * 1000L),
            bullishStock(DataStatus.EOD, 0L),
            bullishStock(DataStatus.EOD, now + 60_000L)
        )
        badSwingQuotes.forEach { bad ->
            val res = AdvancedMarketScannerEngine.scanSwing(listOf(bad), nowEpochMs = now)
            assertEquals("Swing bad feed ${bad.dataStatus} must block to WAIT", SetupBias.WAIT, res.first().bias)
            assertEquals(0, res.first().confirmationScore)
            assertEquals("—", res.first().stopLoss)
        }
    }

    @Test
    fun `6_decision maker trade confirmation intraday tips and options intelligence block all invalid intraday feeds`() {
        val now = liveSessionEpochIst()
        val bars = buildBreakoutBars(now, 24000.0, direction = 1)
        val spot = bars.last().close * 1.004
        val vix = MacroQuote("INDIAVIX", "^INDIAVIX", "India VIX", "VIX", "", 13.0, -2.5, DataStatus.LIVE, "NSE", now)
        val derivLive = DerivativesChainSnapshot("NIFTY 50", 1_500_000L, 4.0, 1.35, 24000.0, 24400.0, 23900.0, 50_000L, 450_000L, DataStatus.LIVE, "NSE", now, "Live", strikeRows = bullishOptionsRows())

        // Fresh LIVE -> actionable BUY_CE on Decision & Confirmation & Intraday Tips & Options
        val freshDecision = MarketDecisionEngine.computeDecisionSnapshot(
            indices = mapOf("^NSEI" to bullishIndex(DataStatus.LIVE, now - 60_000L, spot)),
            indexDailyBars = mapOf("^NSEI" to bars),
            macroQuotes = listOf(vix),
            fiiDiiFlow = null,
            niftyDerivatives = derivLive,
            bankNiftyDerivatives = null,
            breadthByUniverse = mapOf(MarketUniverse.NIFTY_50 to bullishBreadth(DataStatus.LIVE, now)),
            sectorMetrics = emptyList(),
            officialNews = emptyList(),
            nowEpochMs = now
        )
        assertEquals(OptionDecisionAction.BUY_CE, freshDecision.tradingDecisions.first { it.instrument == "NIFTY 50" }.action)

        val badStates = listOf(
            DataStatus.LIVE to (now - 20 * 60_000L),
            DataStatus.DELAYED to (now - 60_000L),
            DataStatus.EOD to (now - 60_000L),
            DataStatus.UNAVAILABLE to (now - 60_000L),
            DataStatus.LIVE to 0L,
            DataStatus.LIVE to (now + 60_000L)
        )

        badStates.forEach { (status, ts) ->
            val badIdx = bullishIndex(status, ts, spot)
            val badStock = bullishStock(status, ts)

            // Decision Engine
            val dec = MarketDecisionEngine.computeDecisionSnapshot(
                indices = mapOf("^NSEI" to badIdx),
                indexDailyBars = mapOf("^NSEI" to bars),
                macroQuotes = listOf(vix),
                fiiDiiFlow = null,
                niftyDerivatives = derivLive,
                bankNiftyDerivatives = null,
                breadthByUniverse = mapOf(MarketUniverse.NIFTY_50 to bullishBreadth(DataStatus.LIVE, now)),
                sectorMetrics = emptyList(),
                officialNews = emptyList(),
                nowEpochMs = now
            ).tradingDecisions.first { it.instrument == "NIFTY 50" }
            assertEquals("Decision ($status ts=$ts) must be WAIT", OptionDecisionAction.WAIT, dec.action)
            assertNull(dec.stopLoss)
            assertNull(dec.target1)

            // Trade Confirmation Engine
            val conf = IntradaySuiteEngine.computeTradeConfirmations(
                indices = mapOf("^NSEI" to badIdx),
                indexDailyBars = mapOf("^NSEI" to bars),
                macroQuotes = listOf(vix),
                niftyDerivatives = derivLive,
                bankNiftyDerivatives = null,
                breadthByUniverse = mapOf(MarketUniverse.NIFTY_50 to bullishBreadth(DataStatus.LIVE, now)),
                nowEpochMs = now
            ).first { it.instrument == "NIFTY 50" }
            assertEquals("Trade confirmation ($status ts=$ts) must be WAIT", OptionDecisionAction.WAIT, conf.action)
            assertTrue(conf.stage != TradeConfirmationStage.CONFIRMED)
            assertNull(conf.stopLoss)

            // Intraday Tips Engine (both Index & Stock)
            val tips = AdvancedTradingEngine.generateIntradayTips(
                indices = mapOf("^NSEI" to badIdx),
                indexDailyBars = mapOf("^NSEI" to bars),
                stockQuotes = mapOf(badStock.symbol to badStock),
                breadthByUniverse = mapOf(MarketUniverse.NIFTY_50 to bullishBreadth(DataStatus.LIVE, now)),
                niftyDerivatives = derivLive,
                bankNiftyDerivatives = null,
                nowEpochMs = now
            )
            tips.forEach { tip ->
                assertTrue(
                    "Tip ${tip.symbol} ($status ts=$ts) must be WAIT or NO_TRADE, was ${tip.action}",
                    tip.action == IntradayTipAction.WAIT || tip.action == IntradayTipAction.NO_TRADE
                )
                assertNull(tip.entryZoneLow)
                assertNull(tip.stopLoss)
                assertNull(tip.target1)
                assertTrue(tip.isDataDelayedOrStale)
            }

            // Options Intelligence Engine
            val optIntel = AdvancedOptionsIntelligenceEngine.analyzeOptionsIntelligence(
                symbol = "NIFTY 50",
                spotPrice = spot,
                rows = bullishOptionsRows(),
                technicals = badStock.technicals,
                expiryDateStr = "2026-12-31",
                dataStatus = status,
                dataTimestampEpochMs = ts,
                nowEpochMs = now
            )
            assertEquals("Options Intel ($status ts=$ts) must be WAIT", OptionActionRecommendation.WAIT, optIntel.recommendation)
            assertEquals(0, optIntel.confidenceScore)
        }
    }
}
