package com.example

import com.example.domain.engine.AdvancedTradingEngine
import com.example.domain.engine.MarketSessionEngine
import com.example.domain.engine.OhlcvBar
import com.example.domain.engine.StockDeepAnalysisEngine
import com.example.domain.engine.TechnicalIndicatorEngine
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.DataStatus
import com.example.domain.model.DerivativesChainSnapshot
import com.example.domain.model.IndexQuote
import com.example.domain.model.IntradayTipAction
import com.example.domain.model.LiveMonitoredTrade
import com.example.domain.model.LiveTradeStatus
import com.example.domain.model.MarketBreadthSummary
import com.example.domain.model.MarketSessionPhase
import com.example.domain.model.MarketUniverse
import com.example.domain.model.NseSector
import com.example.domain.model.StockQuote
import com.example.domain.model.StockTechnicals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class AdvancedTerminalUpgradeTest {

    private fun istEpoch(year: Int, month1Based: Int, day: Int, hour: Int, minute: Int): Long {
        return Calendar.getInstance(TimeZone.getTimeZone("Asia/Kolkata")).apply {
            clear()
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, month1Based - 1)
            set(Calendar.DAY_OF_MONTH, day)
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    // 1. Automatic Market Session Detection Tests
    @Test
    fun marketSessionEngine_detectsPreMarketLiveClosingWeekendAndHoliday() {
        // Wednesday 2026-06-10 08:45 IST -> PRE_MARKET
        val pre = MarketSessionEngine.evaluateSession(istEpoch(2026, 6, 10, 8, 45))
        assertEquals(MarketSessionPhase.PRE_MARKET, pre.phase)
        assertFalse(pre.isIndianExchangeOpen)

        // Wednesday 2026-06-10 11:30 IST -> LIVE_MARKET
        val live = MarketSessionEngine.evaluateSession(istEpoch(2026, 6, 10, 11, 30))
        assertEquals(MarketSessionPhase.LIVE_MARKET, live.phase)
        assertTrue(live.isIndianExchangeOpen)
        assertTrue(live.shouldAutoRefreshLive)

        // Wednesday 2026-06-10 16:15 IST -> POST_MARKET (Closing Report)
        val post = MarketSessionEngine.evaluateSession(istEpoch(2026, 6, 10, 16, 15))
        assertEquals(MarketSessionPhase.POST_MARKET, post.phase)
        assertFalse(post.isIndianExchangeOpen)
        assertFalse(post.shouldAutoRefreshLive)

        // Saturday 2026-06-13 12:00 IST -> WEEKEND
        val weekend = MarketSessionEngine.evaluateSession(istEpoch(2026, 6, 13, 12, 0))
        assertEquals(MarketSessionPhase.WEEKEND, weekend.phase)
        assertFalse(weekend.isIndianExchangeOpen)

        // Official NSE Holiday: Republic Day 2026-01-26 11:00 IST -> EXCHANGE_HOLIDAY
        val holiday = MarketSessionEngine.evaluateSession(istEpoch(2026, 1, 26, 11, 0))
        assertEquals(MarketSessionPhase.EXCHANGE_HOLIDAY, holiday.phase)
        assertEquals("Republic Day", holiday.holidayName)
        assertFalse(holiday.isIndianExchangeOpen)

        // Never mark closed Indian stock as LIVE on weekend/holiday
        val sanitized = MarketSessionEngine.sanitizeStatusForSymbol("RELIANCE.NS", DataStatus.LIVE, istEpoch(2026, 1, 26, 11, 0))
        assertEquals(DataStatus.EOD, sanitized)
    }

    // 2. Technical Indicator Resampling, Bollinger Bands & Supertrend
    @Test
    fun technicalIndicatorEngine_resamplesAndComputesBollingerAndSupertrend() {
        val bars = (0 until 60).map { i ->
            val base = 100.0 + i * 1.2
            OhlcvBar(
                timestampSec = 1_700_000_000L + i * 60L,
                open = base - 0.3,
                high = base + 0.8,
                low = base - 0.7,
                close = base + 0.4,
                volume = 10_000L + i * 250L
            )
        }
        val resampled3m = TechnicalIndicatorEngine.resampleBars(bars, 3)
        assertEquals(20, resampled3m.size)
        assertEquals(bars[0].open, resampled3m[0].open, 0.001)
        assertEquals(bars[2].close, resampled3m[0].close, 0.001)
        assertEquals(bars[0].volume + bars[1].volume + bars[2].volume, resampled3m[0].volume)

        val bb = TechnicalIndicatorEngine.calculateBollingerBands(bars.map { it.close })
        val lastIdx = bars.lastIndex
        assertTrue(bb.upper[lastIdx] > bb.middle[lastIdx])
        assertTrue(bb.middle[lastIdx] > bb.lower[lastIdx])

        val st = TechnicalIndicatorEngine.calculateSupertrend(bars)
        assertEquals(bars.size, st.values.size)
        assertTrue("Uptrending series must yield bullish Supertrend", st.isBullish.last())
    }

    // 3. Intraday Tips Multi-Confirmation & WAIT Guard
    @Test
    fun advancedTradingEngine_enforcesMultiConfirmationAndBlocksConflictedSignals() {
        val now = istEpoch(2026, 6, 10, 11, 0)
        // Build 20 prior-session 5m bars (2026-06-09 13:50..15:25 IST) + 21 current-session 5m bars (2026-06-10 09:15..10:55 IST)
        val prior5mStartSec = istEpoch(2026, 6, 9, 13, 50) / 1000L
        val session5mStartSec = istEpoch(2026, 6, 10, 9, 15) / 1000L
        val sessionMoves = listOf(
            0.0025, 0.0025, 0.0025, -0.0020, -0.0020, // Wave 1: SH1 at 2, pullback to SL1 at 4
            0.0028, 0.0028, 0.0028, 0.0020, -0.0022, -0.0018, // Wave 2: SH2 at 8, pullback to SL2 at 10
            0.0026, 0.0026, 0.0026, 0.0024, -0.0015, // Wave 3: SH3 at 14, pullback to SL3 at 15
            0.0025, 0.0028, 0.0030, 0.0032, 0.0035 // Breakout rally through bar 20
        )
        var runningPrice = 24000.0
        val bullish5mBars = mutableListOf<OhlcvBar>()
        for (i in 0 until 20) {
            val pct = if (i % 5 == 3) -0.0015 else 0.0016
            val open = runningPrice
            val close = open * (1.0 + pct)
            val high = maxOf(open, close) + 8.0
            val low = minOf(open, close) - 8.0
            runningPrice = close
            bullish5mBars += OhlcvBar(
                timestampSec = prior5mStartSec + i * 300L,
                open = open,
                high = high,
                low = low,
                close = close,
                volume = 1_500_000L + i * 25_000L
            )
        }
        val sessionBarsOnly = mutableListOf<OhlcvBar>()
        for (i in sessionMoves.indices) {
            val pct = sessionMoves[i]
            val open = runningPrice
            val close = open * (1.0 + pct)
            val high = maxOf(open, close) + if (i == 2 || i == 8 || i == 14) 16.0 else 7.0
            val low = minOf(open, close) - if (i == 4 || i == 10 || i == 15) 16.0 else 7.0
            runningPrice = close
            val bar = OhlcvBar(
                timestampSec = session5mStartSec + i * 300L,
                open = open,
                high = high,
                low = low,
                close = close,
                volume = if (i >= 16) 2_800_000L else 1_600_000L
            )
            bullish5mBars += bar
            sessionBarsOnly += bar
        }

        val spot = bullish5mBars.last().close + 30.0
        val niftyQuote = IndexQuote(
            symbol = "^NSEI",
            nameEn = "NIFTY 50",
            nameHi = "निफ्टी 50",
            price = spot,
            change = 240.0,
            changePercent = 0.95,
            previousClose = sessionBarsOnly.first().open - 120.0,
            dayHigh = spot + 10.0,
            dayLow = sessionBarsOnly.minOf { it.low },
            dataStatus = DataStatus.LIVE,
            source = "Upstox V3 Feed",
            lastUpdatedEpochMs = now
        )
        val bullishBreadth = MarketBreadthSummary(
            universe = MarketUniverse.NIFTY_50,
            trackedCount = 50,
            officialCount = 50,
            advancing = 38,
            declining = 10,
            unchanged = 2,
            adRatio = 3.8,
            advancingPct = 76.0,
            decliningPct = 20.0,
            indexChangePercent = 0.95,
            overallStrengthEn = "Strong",
            overallStrengthHi = "मजबूत",
            dataStatus = DataStatus.LIVE,
            source = "NSE Exchange Feed",
            lastUpdatedEpochMs = now,
            coverageNote = "50/50"
        )
        val bullishDeriv = DerivativesChainSnapshot(
            indexName = "NIFTY",
            futuresOi = 15_000_000L,
            futuresOiChangePct = 4.2,
            pcr = 1.28,
            maxPainStrike = 25500.0,
            highestCallOiStrike = 26000.0,
            highestPutOiStrike = 25000.0,
            callWritingChange = -500_000L,
            putWritingChange = 1_800_000L,
            dataStatus = DataStatus.LIVE,
            source = "NSE",
            lastUpdatedEpochMs = now,
            statusNote = "Live",
            expiryDate = "25-Jun-2026",
            underlyingPrice = spot
        )
        val flatStock = StockQuote(
            symbol = "RELIANCE.NS",
            shortSymbol = "RELIANCE",
            name = "Reliance Industries",
            primarySector = NseSector.NIFTY_ENERGY,
            sectors = setOf(NseSector.NIFTY_ENERGY),
            price = 2900.0,
            previousClose = 2898.0,
            change = 2.0,
            changePercent = 0.07,
            volume = 1_000_000L,
            dayHigh = 2910.0,
            dayLow = 2890.0,
            technicals = StockTechnicals(
                vwap = 2901.0,
                ema9 = 2902.0,
                ema21 = 2900.0,
                rsi14 = 51.0,
                macdLine = 0.2,
                macdSignal = 0.2,
                macdHistogram = 0.0,
                relativeVolume = 0.9
            ),
            dataStatus = DataStatus.DELAYED,
            source = "NSE Exchange Feed",
            lastUpdatedEpochMs = now
        )

        val tips = AdvancedTradingEngine.generateIntradayTips(
            indices = mapOf("^NSEI" to niftyQuote),
            indexDailyBars = emptyMap(),
            stockQuotes = mapOf("RELIANCE.NS" to flatStock),
            breadthByUniverse = mapOf(MarketUniverse.NIFTY_50 to bullishBreadth),
            niftyDerivatives = bullishDeriv,
            bankNiftyDerivatives = null,
            nowEpochMs = now,
            timeframe = ChartTimeframe.M5,
            intradayBarsBySymbol = mapOf("^NSEI" to bullish5mBars)
        )

        val niftyTip = tips.first { it.symbol == "^NSEI" }
        assertEquals(IntradayTipAction.BULLISH_INDEX_BIAS, niftyTip.action)
        assertNull(niftyTip.recommendedStrike)
        assertNull(niftyTip.optionType)
        assertNull(niftyTip.optionPremium)
        assertNull(niftyTip.stopLoss)
        assertNull(niftyTip.target1)
        assertNull(niftyTip.target2)
        assertNull(niftyTip.target3)
        assertFalse(niftyTip.setupType.contains("CE", ignoreCase = true))

        assertNull(
            "Out-of-scope stock tips must be omitted when FeatureFlags.intradayTipsStockActionsEnabled is false",
            tips.firstOrNull { it.symbol == "RELIANCE.NS" }
        )
    }

    // 4. Live Trade Monitor: Trailing SL progression, Exit Alerts & Analytics
    @Test
    fun advancedTradingEngine_evaluatesLiveTradeTrailingSlAlertsAndHistoryAnalytics() {
        val baseTrade = LiveMonitoredTrade(
            id = 1L,
            symbol = "RELIANCE.NS",
            displayName = "RELIANCE",
            action = IntradayTipAction.BUY_STOCK,
            entryPrice = 1000.0,
            currentPrice = 1000.0,
            initialStopLoss = 980.0,
            trailingStopLoss = 980.0,
            target1 = 1020.0,
            target2 = 1040.0,
            target3 = 1060.0,
            unrealizedPnlPoints = 0.0,
            unrealizedPnlPct = 0.0,
            entryStrengthScore = 80,
            currentStrengthScore = 80,
            status = LiveTradeStatus.ACTIVE,
            statusReason = "Entry active",
            exitPrice = null,
            lastAlertMessage = "",
            createdAtEpochMs = 1_000L,
            updatedAtEpochMs = 1_000L,
            closedAtEpochMs = null
        )

        // Hit Target 1 -> Trailing SL shifts to breakeven (1000.0)
        val t1Res = AdvancedTradingEngine.evaluateActiveTrade(baseTrade, 1022.0, null, null, 2_000L)
        assertEquals(LiveTradeStatus.TARGET_1_HIT, t1Res.updatedTrade.status)
        assertEquals(1000.0, t1Res.updatedTrade.trailingStopLoss, 0.001)
        assertNotNull(t1Res.alertEvent)

        // Hit Target 2 -> Trailing SL shifts to Target 1 (1020.0)
        val t2Res = AdvancedTradingEngine.evaluateActiveTrade(t1Res.updatedTrade, 1042.0, null, null, 3_000L)
        assertEquals(LiveTradeStatus.TARGET_2_HIT, t2Res.updatedTrade.status)
        assertEquals(1020.0, t2Res.updatedTrade.trailingStopLoss, 0.001)

        // Pull back to Trailing SL -> closes trade cleanly with TRAILING_SL_HIT
        val trailExit = AdvancedTradingEngine.evaluateActiveTrade(t2Res.updatedTrade, 1019.0, null, null, 4_000L)
        assertEquals(LiveTradeStatus.TRAILING_SL_HIT, trailExit.updatedTrade.status)
        assertFalse(trailExit.updatedTrade.isActive)

        // Losing trade hits SL
        val slHit = AdvancedTradingEngine.evaluateActiveTrade(baseTrade.copy(id = 2L), 979.0, null, null, 5_000L)
        assertEquals(LiveTradeStatus.STOP_LOSS_HIT, slHit.updatedTrade.status)

        val analytics = AdvancedTradingEngine.computeLiveTradeHistoryAnalytics(
            listOf(trailExit.updatedTrade, slHit.updatedTrade)
        )
        assertEquals(2, analytics.completedCount)
        assertEquals(1, analytics.winningCount)
        assertEquals(1, analytics.losingCount)
        assertEquals(50.0, analytics.winRatePct, 0.01)
        assertTrue(analytics.maxDrawdownPct > 0.0)
    }

    // 5. Detailed Breadth Calculation (% above VWAP/EMA9/EMA21 & 52W High/Low)
    @Test
    fun advancedTradingEngine_computesDetailedBreadthMetricsAccurately() {
        val quotes = mapOf(
            "HDFCBANK.NS" to StockQuote(
                symbol = "HDFCBANK.NS",
                shortSymbol = "HDFCBANK",
                name = "HDFC Bank",
                primarySector = NseSector.NIFTY_BANK,
                sectors = setOf(NseSector.NIFTY_BANK, NseSector.NIFTY_PRIVATE_BANK),
                price = 1700.0,
                previousClose = 1660.0,
                change = 40.0,
                changePercent = 2.41,
                volume = 5_000_000L,
                dayHigh = 1705.0,
                dayLow = 1665.0,
                technicals = StockTechnicals(
                    vwap = 1685.0,
                    ema9 = 1680.0,
                    ema21 = 1660.0,
                    rsi14 = 64.0,
                    macdLine = 5.0,
                    macdSignal = 3.0,
                    macdHistogram = 2.0,
                    relativeVolume = 1.4
                ),
                dataStatus = DataStatus.DELAYED,
                source = "NSE Exchange Feed",
                lastUpdatedEpochMs = 1_000L,
                fiftyTwoWeekHigh = 1708.0,
                fiftyTwoWeekLow = 1400.0
            ),
            "ICICIBANK.NS" to StockQuote(
                symbol = "ICICIBANK.NS",
                shortSymbol = "ICICIBANK",
                name = "ICICI Bank",
                primarySector = NseSector.NIFTY_BANK,
                sectors = setOf(NseSector.NIFTY_BANK, NseSector.NIFTY_PRIVATE_BANK),
                price = 1100.0,
                previousClose = 1120.0,
                change = -20.0,
                changePercent = -1.79,
                volume = 4_000_000L,
                dayHigh = 1125.0,
                dayLow = 1095.0,
                technicals = StockTechnicals(
                    vwap = 1112.0,
                    ema9 = 1115.0,
                    ema21 = 1120.0,
                    rsi14 = 38.0,
                    macdLine = -3.0,
                    macdSignal = -1.0,
                    macdHistogram = -2.0,
                    relativeVolume = 1.2
                ),
                dataStatus = DataStatus.DELAYED,
                source = "NSE Exchange Feed",
                lastUpdatedEpochMs = 1_000L,
                fiftyTwoWeekHigh = 1350.0,
                fiftyTwoWeekLow = 1094.0
            )
        )
        val breadth = AdvancedTradingEngine.computeDetailedUniverseBreadth(MarketUniverse.BANK_NIFTY, quotes)
        assertEquals(2, breadth.totalTracked)
        assertEquals(1, breadth.advancing)
        assertEquals(1, breadth.declining)
        assertEquals(50.0, breadth.pctAboveVwap!!, 0.01)
        assertEquals(50.0, breadth.pctAboveEma9!!, 0.01)
        assertEquals(50.0, breadth.pctAboveEma21!!, 0.01)
        assertEquals(1, breadth.new52WeekHighs)
        assertEquals(1, breadth.new52WeekLows)
    }

    // 6. StockDeepAnalysisEngine (Global US Stock + 11 Timeframes + RS + Indicators + NSE F&O Mapping)
    @Test
    fun stockDeepAnalysisAndNseFnORegistry_workForIndiaAndUsSymbols() {
        // NSE F&O symbol & lot size mapping
        val niftyMap = AdvancedTradingEngine.toNseFnOSymbol("^NSEI")
        assertEquals("NIFTY" to true, niftyMap)
        assertEquals(75, AdvancedTradingEngine.NSE_FNO_LOT_SIZES["NIFTY"])

        val relianceMap = AdvancedTradingEngine.toNseFnOSymbol("RELIANCE.NS")
        assertEquals("RELIANCE" to false, relianceMap)
        assertEquals(500, AdvancedTradingEngine.NSE_FNO_LOT_SIZES["RELIANCE"])

        assertEquals(null, AdvancedTradingEngine.toNseFnOSymbol("NVDA"))
        assertFalse(MarketSessionEngine.isIndianSymbol("NVDA"))
        assertTrue(MarketSessionEngine.isIndianSymbol("RELIANCE.NS"))

        // US Stock Deep Analysis with full indicator series & relative strength
        val bars = (0 until 60).map { i ->
            val p = 120.0 + i * 0.6
            OhlcvBar(
                timestampSec = 1_700_000_000L + i * 900L,
                open = p - 0.3,
                high = p + 0.9,
                low = p - 0.5,
                close = p + 0.4,
                volume = 1_500_000L + i * 20_000L
            )
        }
        val analysis = StockDeepAnalysisEngine.analyzeStock(
            symbol = "NVDA",
            fallbackQuote = null,
            timeframe = ChartTimeframe.M15,
            bars = bars,
            currentPrice = 156.0,
            previousClose = 150.0,
            dayHigh = 157.5,
            dayLow = 149.0,
            volume = 45_000_000L,
            dataStatus = DataStatus.DELAYED,
            source = "US Exchange Feed (NMS)",
            dataTimestampEpochMs = istEpoch(2026, 6, 10, 20, 0),
            allNews = emptyList(),
            openPrice = 151.0,
            fiftyTwoWeekHigh = 160.0,
            fiftyTwoWeekLow = 90.0,
            marketCap = 3_800_000_000_000.0,
            currencySymbol = "$",
            exchangeName = "NASDAQ",
            displayNameOverride = "NVIDIA Corporation",
            sectorPerfPct = 1.5,
            benchmarkPerfPct = 0.8,
            globalImpactSummary = "S&P 500 +0.80% • Nasdaq +1.25%"
        )

        assertEquals("$", analysis.currencySymbol)
        assertEquals("NASDAQ", analysis.exchangeName)
        assertEquals(160.0, analysis.fiftyTwoWeekHigh!!, 0.01)
        assertEquals(3.2, analysis.relativeStrengthVsBenchmark!!, 0.05) // +4.0% - +0.8%
        assertEquals(bars.size, analysis.ema50Series.size)
        assertEquals(bars.size, analysis.bbUpperSeries.size)
        assertEquals(bars.size, analysis.supertrendSeries.size)
        assertEquals(11, ChartTimeframe.entries.size)
    }
}
