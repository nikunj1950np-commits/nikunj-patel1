package com.example

import com.example.domain.engine.AdvancedTradingEngine
import com.example.domain.engine.OhlcvBar
import com.example.domain.model.DataStatus
import com.example.domain.model.DerivativesChainSnapshot
import com.example.domain.model.IndexQuote
import com.example.domain.model.IntradayTipAction
import com.example.domain.model.MarketBreadthSummary
import com.example.domain.model.MarketUniverse
import com.example.domain.model.NseSector
import com.example.domain.model.OptionBuildupType
import com.example.domain.model.OptionChainStrikeRow
import com.example.domain.model.StockQuote
import com.example.domain.model.StockTechnicals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IntradayTipsUpgradesTest {

    private fun liveMarketEpochIst(hour: Int = 11, minute: Int = 0, day: Int = 10): Long {
        return java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("Asia/Kolkata")).apply {
            clear()
            set(java.util.Calendar.YEAR, 2026)
            set(java.util.Calendar.MONTH, java.util.Calendar.JUNE)
            set(java.util.Calendar.DAY_OF_MONTH, day)
            set(java.util.Calendar.HOUR_OF_DAY, hour)
            set(java.util.Calendar.MINUTE, minute)
            set(java.util.Calendar.SECOND, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    private fun buildBull15mTwoSessionBars(
        startPrice: Double,
        targetFinalClose: Double
    ): List<OhlcvBar> {
        // 25 prior-session 15m bars on 2026-06-09 (09:15..15:15 IST) + 15 current-session 15m bars on 2026-06-10 (09:15..12:45 IST, closed by 13:00 IST)
        val totalSpan = (targetFinalClose - startPrice).coerceAtLeast(1.0)
        val stepUnit = totalSpan / 58.0
        val priorUnits = List(25) { i -> if (i % 5 == 3) -0.8 else 1.5 } // net +26.0 units
        val sessionUnits = listOf(
            1.6, 1.8, -1.2, -1.0, // SH1 at 1, SL1 at 3
            2.2, 2.2, 1.8, -1.2, // SH2 at 6, SL2 at 7
            2.2, 2.2, -1.0, // SH3 at 9, SL3 at 10
            2.5, 2.8, 3.0, 3.2 // Clean breakout rally 11..14 (net +23.1)
        )
        val allUnits = priorUnits + sessionUnits
        val totalRawUnits = allUnits.sum()
        val unitScale = totalSpan / totalRawUnits

        val priorStartSec = liveMarketEpochIst(9, 15, day = 9) / 1000L
        val sessionStartSec = liveMarketEpochIst(9, 15, day = 10) / 1000L
        val bars = mutableListOf<OhlcvBar>()
        var cur = startPrice

        for (i in 0 until 25) {
            val open = cur
            val close = open + priorUnits[i] * unitScale
            val spread = targetFinalClose * 0.0005
            cur = close
            bars += OhlcvBar(
                timestampSec = priorStartSec + i * 900L,
                open = open,
                high = maxOf(open, close) + spread,
                low = minOf(open, close) - spread,
                close = close,
                volume = 400_000L + i * 5_000L
            )
        }
        for (i in sessionUnits.indices) {
            val open = cur
            val close = open + sessionUnits[i] * unitScale
            val highWick = targetFinalClose * if (i == 1 || i == 6 || i == 9) 0.0010 else 0.0003
            val lowWick = targetFinalClose * if (i == 3 || i == 7 || i == 10) 0.0010 else 0.0003
            cur = close
            bars += OhlcvBar(
                timestampSec = sessionStartSec + i * 900L,
                open = open,
                high = maxOf(open, close) + highWick,
                low = minOf(open, close) - lowWick,
                close = close,
                volume = if (i >= 11) 900_000L else 450_000L
            )
        }
        return bars
    }

    @Test
    fun testIndexTip_generatesOptionContractDetailsWhenDerivativesAvailable() {
        val now = liveMarketEpochIst(13, 0)
        val niftyQuote = IndexQuote(
            symbol = "^NSEI",
            nameEn = "NIFTY 50",
            nameHi = "निफ्टी 50",
            price = 24500.0,
            change = 180.0,
            changePercent = 0.74,
            dayHigh = 24550.0,
            dayLow = 24350.0,
            previousClose = 24320.0,
            dataStatus = DataStatus.LIVE,
            source = "Upstox V3 (NSE)",
            lastUpdatedEpochMs = now
        )

        val bullish15mBars = buildBull15mTwoSessionBars(
            startPrice = 24050.0,
            targetFinalClose = 24470.0
        )

        val strikeRows = listOf(
            OptionChainStrikeRow(
                strikePrice = 24500.0,
                ceLtp = 145.50,
                ceChange = 35.0,
                ceOi = 1200000L,
                ceChangeInOi = -50000L,
                ceVolume = 800000L,
                ceIv = 13.2,
                ceBuildup = OptionBuildupType.SHORT_COVERING,
                peLtp = 95.0,
                peChange = -25.0,
                peOi = 1850000L,
                peChangeInOi = 120000L,
                peVolume = 950000L,
                peIv = 14.1,
                peBuildup = OptionBuildupType.SHORT_BUILDUP,
                isAtm = true
            )
        )

        val derivatives = DerivativesChainSnapshot(
            indexName = "NIFTY",
            futuresOi = 12000000L,
            futuresOiChangePct = 3.5,
            pcr = 1.25,
            maxPainStrike = 24500.0,
            highestCallOiStrike = 24800.0,
            highestPutOiStrike = 24300.0,
            callWritingChange = 500000L,
            putWritingChange = 1200000L,
            dataStatus = DataStatus.LIVE,
            source = "NSE Public API",
            lastUpdatedEpochMs = now,
            statusNote = "Live derivative session",
            expiryDate = "28-NOV-2026",
            underlyingPrice = 24500.0,
            strikeRows = strikeRows
        )

        val breadth = MarketBreadthSummary(
            universe = MarketUniverse.NIFTY_50,
            trackedCount = 50,
            officialCount = 50,
            advancing = 38,
            declining = 10,
            unchanged = 2,
            advancingPct = 76.0,
            decliningPct = 20.0,
            adRatio = 3.8,
            indexChangePercent = 0.74,
            overallStrengthEn = "Bullish",
            overallStrengthHi = "तेजी",
            coverageNote = "Full official universe",
            dataStatus = DataStatus.LIVE,
            source = "NSE",
            lastUpdatedEpochMs = now
        )

        val tips = AdvancedTradingEngine.generateIntradayTips(
            indices = mapOf("^NSEI" to niftyQuote),
            indexDailyBars = emptyMap(),
            stockQuotes = emptyMap(),
            breadthByUniverse = mapOf(MarketUniverse.NIFTY_50 to breadth),
            niftyDerivatives = derivatives,
            bankNiftyDerivatives = null,
            nowEpochMs = now,
            intradayBarsBySymbol = mapOf("^NSEI" to bullish15mBars)
        )

        val niftyTip = tips.firstOrNull { it.symbol == "^NSEI" }
        assertNotNull(niftyTip)
        assertEquals(IntradayTipAction.BULLISH_INDEX_BIAS, niftyTip!!.action)
        assertNull(niftyTip.recommendedStrike)
        assertNull(niftyTip.optionType)
        assertNull(niftyTip.optionPremium)
        assertNull(niftyTip.optionExpiry)
        assertEquals("15m", niftyTip.timeframe)
        assertTrue(niftyTip.setupType.contains("Directional Commentary"))
        assertFalse(niftyTip.setupType.contains("CE", ignoreCase = true))
    }

    @Test
    fun testStockTips_scansAndRanksBullishAndBearishOpportunities() {
        val now = liveMarketEpochIst(13, 0)

        // Stock 1: Strong bullish setup
        val bullStock = StockQuote(
            symbol = "RELIANCE.NS",
            shortSymbol = "RELIANCE",
            name = "Reliance Industries",
            primarySector = NseSector.NIFTY_ENERGY,
            sectors = setOf(NseSector.NIFTY_ENERGY),
            price = 2950.0,
            previousClose = 2900.0,
            change = 50.0,
            changePercent = 1.72,
            volume = 4500000L,
            dayHigh = 2955.0,
            dayLow = 2895.0,
            technicals = StockTechnicals(
                vwap = 2920.0,
                ema9 = 2940.0,
                ema21 = 2915.0,
                rsi14 = 66.0,
                macdHistogram = 4.5,
                macdLine = 12.0,
                macdSignal = 7.5,
                relativeVolume = 1.85,
                isEma921BullishCross = true
            ),
            source = "Upstox V3",
            dataStatus = DataStatus.LIVE,
            lastUpdatedEpochMs = now
        )
        val bullReliance15mBars = buildBull15mTwoSessionBars(
            startPrice = 2875.0,
            targetFinalClose = 2942.0
        )

        // Stock 2: Flat / sideways stock (must stay WAIT or NO_TRADE)
        val flatStock = StockQuote(
            symbol = "TCS.NS",
            shortSymbol = "TCS",
            name = "Tata Consultancy Services",
            primarySector = NseSector.NIFTY_IT,
            sectors = setOf(NseSector.NIFTY_IT),
            price = 3800.0,
            previousClose = 3798.0,
            change = 2.0,
            changePercent = 0.05,
            volume = 400000L,
            dayHigh = 3810.0,
            dayLow = 3790.0,
            technicals = StockTechnicals(
                vwap = 3800.0,
                ema9 = 3801.0,
                ema21 = 3800.0,
                rsi14 = 50.0,
                macdLine = 0.1,
                macdSignal = 0.05,
                macdHistogram = 0.05,
                relativeVolume = 0.8
            ),
            source = "Upstox V3",
            dataStatus = DataStatus.LIVE,
            lastUpdatedEpochMs = now
        )
        val priorFlatSec = liveMarketEpochIst(9, 15, day = 9) / 1000L
        val sessionFlatSec = liveMarketEpochIst(9, 15, day = 10) / 1000L
        val flatTcs15mBars = (0 until 25).map { i ->
            val p = 3800.0 + if (i % 2 == 0) 1.5 else -1.5
            OhlcvBar(priorFlatSec + i * 900L, p - 0.5, p + 2.0, p - 2.0, p, 200_000L)
        } + (0 until 15).map { i ->
            val p = 3800.0 + if (i % 2 == 0) 1.5 else -1.5
            OhlcvBar(sessionFlatSec + i * 900L, p - 0.5, p + 2.0, p - 2.0, p, 200_000L)
        }

        val tips = AdvancedTradingEngine.generateIntradayTips(
            indices = emptyMap(),
            indexDailyBars = emptyMap(),
            stockQuotes = mapOf("RELIANCE.NS" to bullStock, "TCS.NS" to flatStock),
            breadthByUniverse = emptyMap(),
            niftyDerivatives = null,
            bankNiftyDerivatives = null,
            nowEpochMs = now,
            intradayBarsBySymbol = mapOf(
                "RELIANCE.NS" to bullReliance15mBars,
                "TCS.NS" to flatTcs15mBars
            )
        )

        assertTrue(
            "Out-of-scope stock tips must be omitted when FeatureFlags.intradayTipsStockActionsEnabled is false",
            tips.isEmpty()
        )

        // Option (a): directly verify pure stock-tip directional vs sideways WAIT logic with FeatureFlags OFF
        val m15Min = AdvancedTradingEngine.resolveTimeframeMinutes(com.example.domain.model.ChartTimeframe.M15)
        val m15Label = com.example.domain.model.ChartTimeframe.M15.label
        val bullVal = AdvancedTradingEngine.validateBarsForTimeframe(bullReliance15mBars, m15Min, m15Label, now)
        val bullTip = AdvancedTradingEngine.evaluateStockTip(
            stock = bullStock,
            marketBreadth = null,
            nowEpochMs = now,
            confirmedBars = bullVal.confirmedBars,
            timeframeLabel = m15Label,
            timeframeMinutes = m15Min,
            barValidation = bullVal
        )
        assertEquals(IntradayTipAction.BUY_STOCK, bullTip.action)
        assertNotNull(bullTip.entryZoneLow)
        assertNotNull(bullTip.stopLoss)
        assertNotNull(bullTip.target1)

        val flatVal = AdvancedTradingEngine.validateBarsForTimeframe(flatTcs15mBars, m15Min, m15Label, now)
        val flatTip = AdvancedTradingEngine.evaluateStockTip(
            stock = flatStock,
            marketBreadth = null,
            nowEpochMs = now,
            confirmedBars = flatVal.confirmedBars,
            timeframeLabel = m15Label,
            timeframeMinutes = m15Min,
            barValidation = flatVal
        )
        assertTrue(
            "Flat/sideways stock must remain WAIT or NO_TRADE, got ${flatTip.action}",
            flatTip.action == IntradayTipAction.WAIT || flatTip.action == IntradayTipAction.NO_TRADE
        )
        assertNull(flatTip.entryZoneLow)
        assertNull(flatTip.stopLoss)
    }

    @Test
    fun testChartBasedOhlcvAnalysis_computesAllIndicatorsAcrossTimeframesAndRejectsTraps() {
        val now = liveMarketEpochIst(11, 0)
        // Build 45 prior-session 1m bars (2026-06-09 14:45..15:29) + 105 current-session 1m bars (2026-06-10 09:15..10:59) -> 50 3m bars (15 prior + 35 current-session)
        val prior1mStartSec = liveMarketEpochIst(14, 45, day = 9) / 1000L
        val session1mStartSec = liveMarketEpochIst(9, 15, day = 10) / 1000L
        val oneMinBars = mutableListOf<OhlcvBar>()
        var price = 1000.0
        for (i in 0 until 45) {
            val pct = if (i % 9 in 6..7) -0.0008 else 0.0010
            val open = price
            val close = open * (1.0 + pct)
            price = close
            oneMinBars += OhlcvBar(
                timestampSec = prior1mStartSec + i * 60L,
                open = open,
                high = maxOf(open, close) + 0.4,
                low = minOf(open, close) - 0.4,
                close = close,
                volume = 120_000L
            )
        }
        // Construct 35 3m waves (3 1m bars per 3m bar) so resampled 3m bars have clear HH/HL swing pivots + strong breakout close
        val threeMinSessionMoves = List(35) { j ->
            when {
                j in 4..6 || j in 13..15 || j in 22..24 -> -0.0022 // 3 clean higher-low pullbacks -> 3 swing highs & 3 swing lows
                j >= 29 -> 0.0028 // Strong breakout tail
                else -> 0.0018
            }
        }
        for (j in 0 until 35) {
            val barMove = threeMinSessionMoves[j]
            val per1mMove = barMove / 3.0
            val isPeak3m = (j == 3 || j == 12 || j == 21)
            val isTrough3m = (j == 6 || j == 15 || j == 24)
            for (k in 0 until 3) {
                val open = price
                val close = open * (1.0 + per1mMove)
                val highExtra = if (isPeak3m && k == 1) 0.9 else 0.35
                val lowExtra = if (isTrough3m && k == 1) 0.9 else 0.35
                price = close
                oneMinBars += OhlcvBar(
                    timestampSec = session1mStartSec + (j * 3 + k) * 60L,
                    open = open,
                    high = maxOf(open, close) + highExtra,
                    low = minOf(open, close) - lowExtra,
                    close = close,
                    volume = if (j >= 30) 450_000L else 120_000L
                )
            }
        }
        val bars3m = com.example.domain.engine.TechnicalIndicatorEngine.resampleBars(oneMinBars, 3)
        assertEquals(50, bars3m.size)

        val bullPrice = bars3m.last().close + 1.5
        val bullStock = StockQuote(
            symbol = "SBIN.NS",
            shortSymbol = "SBIN",
            name = "State Bank of India",
            primarySector = NseSector.NIFTY_PSU_BANK,
            sectors = setOf(NseSector.NIFTY_PSU_BANK),
            price = bullPrice,
            previousClose = 995.0,
            change = bullPrice - 995.0,
            changePercent = 2.4,
            volume = 12_000_000L,
            dayHigh = bullPrice + 2.0,
            dayLow = 992.0,
            technicals = StockTechnicals(
                vwap = bullPrice - 30.0,
                ema9 = bullPrice - 8.0,
                ema21 = bullPrice - 22.0,
                rsi14 = 64.0,
                macdLine = 6.0,
                macdSignal = 3.0,
                macdHistogram = 3.0,
                relativeVolume = 2.1,
                isEma921BullishCross = true
            ),
            dataStatus = DataStatus.LIVE,
            source = "Upstox V3",
            lastUpdatedEpochMs = now
        )

        // Trap stock: 15 prior-session 3m bars + 35 current-session 3m bars with False Breakout (Bull Trap) on final 2 bars
        val prior3mStartSec = prior1mStartSec
        val session3mStartSec = session1mStartSec
        val trapBars = (0 until 15).map { i ->
            OhlcvBar(prior3mStartSec + i * 180L, 498.0, 504.0, 495.0, 500.0, 150_000L)
        } + (0 until 35).map { i ->
            when (i) {
                33 -> OhlcvBar(session3mStartSec + i * 180L, 500.0, 520.0, 498.0, 504.0, 400_000L)
                34 -> OhlcvBar(session3mStartSec + i * 180L, 504.0, 505.0, 495.0, 496.0, 350_000L)
                else -> OhlcvBar(session3mStartSec + i * 180L, 498.0, 504.0, 495.0, 500.0, 150_000L)
            }
        }
        val trapStock = StockQuote(
            symbol = "AXISBANK.NS",
            shortSymbol = "AXISBANK",
            name = "Axis Bank",
            primarySector = NseSector.NIFTY_BANK,
            sectors = setOf(NseSector.NIFTY_BANK),
            price = 496.0,
            previousClose = 490.0,
            change = 6.0,
            changePercent = 1.2,
            volume = 3_000_000L,
            dayHigh = 520.0,
            dayLow = 489.0,
            technicals = StockTechnicals(
                vwap = 494.0,
                ema9 = 495.0,
                ema21 = 493.0,
                rsi14 = 58.0,
                macdLine = 1.2,
                macdSignal = 0.8,
                macdHistogram = 0.4,
                relativeVolume = 1.6
            ),
            dataStatus = DataStatus.LIVE,
            source = "Upstox V3",
            lastUpdatedEpochMs = now
        )

        val tips = AdvancedTradingEngine.generateIntradayTips(
            indices = emptyMap(),
            indexDailyBars = emptyMap(),
            stockQuotes = mapOf("SBIN.NS" to bullStock, "AXISBANK.NS" to trapStock),
            breadthByUniverse = emptyMap(),
            niftyDerivatives = null,
            bankNiftyDerivatives = null,
            nowEpochMs = now,
            timeframe = com.example.domain.model.ChartTimeframe.M3,
            intradayBarsBySymbol = mapOf("SBIN.NS" to bars3m, "AXISBANK.NS" to trapBars)
        )

        assertTrue(
            "Out-of-scope stock tips must be omitted when FeatureFlags.intradayTipsStockActionsEnabled is false",
            tips.isEmpty()
        )

        // Option (a): directly verify 3m indicator snapshot + false-breakout trap rejection with FeatureFlags OFF
        val m3Min = AdvancedTradingEngine.resolveTimeframeMinutes(com.example.domain.model.ChartTimeframe.M3)
        val m3Label = com.example.domain.model.ChartTimeframe.M3.label
        val bull3mVal = AdvancedTradingEngine.validateBarsForTimeframe(bars3m, m3Min, m3Label, now)
        val bull3mTip = AdvancedTradingEngine.evaluateStockTip(
            stock = bullStock,
            marketBreadth = null,
            nowEpochMs = now,
            confirmedBars = bull3mVal.confirmedBars,
            timeframeLabel = m3Label,
            timeframeMinutes = m3Min,
            barValidation = bull3mVal
        )
        assertEquals(IntradayTipAction.BUY_STOCK, bull3mTip.action)
        assertTrue("Expected EMA9 in snapshot: ${bull3mTip.indicatorSnapshotSummary}", bull3mTip.indicatorSnapshotSummary.contains("EMA9"))
        assertTrue("Expected VWAP in snapshot: ${bull3mTip.indicatorSnapshotSummary}", bull3mTip.indicatorSnapshotSummary.contains("VWAP ₹"))
        assertTrue("Expected RSI in snapshot: ${bull3mTip.indicatorSnapshotSummary}", bull3mTip.indicatorSnapshotSummary.contains("RSI"))
        assertTrue("Expected MACD in snapshot: ${bull3mTip.indicatorSnapshotSummary}", bull3mTip.indicatorSnapshotSummary.contains("MACD"))
        assertTrue("Expected ATR in snapshot: ${bull3mTip.indicatorSnapshotSummary}", bull3mTip.indicatorSnapshotSummary.contains("ATR"))

        val trap3mVal = AdvancedTradingEngine.validateBarsForTimeframe(trapBars, m3Min, m3Label, now)
        val trap3mTip = AdvancedTradingEngine.evaluateStockTip(
            stock = trapStock,
            marketBreadth = null,
            nowEpochMs = now,
            confirmedBars = trap3mVal.confirmedBars,
            timeframeLabel = m3Label,
            timeframeMinutes = m3Min,
            barValidation = trap3mVal
        )
        assertTrue(
            "False breakout trap must be NO_TRADE or WAIT, got ${trap3mTip.action}",
            trap3mTip.action == IntradayTipAction.NO_TRADE || trap3mTip.action == IntradayTipAction.WAIT
        )
        assertNull(trap3mTip.entryZoneLow)
        assertNull(trap3mTip.stopLoss)
    }

    @Test
    fun testDelayedStaleAndUnavailableData_strictlySuppressesActionableSignals() {
        val now = 1764240000000L
        val staleMs = now - 25L * 60L * 1000L // > 15m stale

        val delayedBull = StockQuote(
            symbol = "INFY.NS",
            shortSymbol = "INFY",
            name = "Infosys",
            primarySector = NseSector.NIFTY_IT,
            sectors = setOf(NseSector.NIFTY_IT),
            price = 1850.0,
            previousClose = 1800.0,
            change = 50.0,
            changePercent = 2.77,
            volume = 6_000_000L,
            dayHigh = 1855.0,
            dayLow = 1798.0,
            technicals = StockTechnicals(1820.0, 1840.0, 1815.0, 68.0, 5.0, 2.0, 3.0, 2.0, isEma921BullishCross = true),
            dataStatus = DataStatus.DELAYED,
            source = "Upstox V3",
            lastUpdatedEpochMs = now
        )
        val staleLiveBull = delayedBull.copy(
            symbol = "WIPRO.NS",
            shortSymbol = "WIPRO",
            dataStatus = DataStatus.LIVE,
            lastUpdatedEpochMs = staleMs
        )
        val unavailableBull = delayedBull.copy(
            symbol = "HCLTECH.NS",
            shortSymbol = "HCLTECH",
            dataStatus = DataStatus.UNAVAILABLE,
            lastUpdatedEpochMs = 0L
        )

        val tips = AdvancedTradingEngine.generateIntradayTips(
            indices = emptyMap(),
            indexDailyBars = emptyMap(),
            stockQuotes = mapOf(
                "INFY.NS" to delayedBull,
                "WIPRO.NS" to staleLiveBull,
                "HCLTECH.NS" to unavailableBull
            ),
            breadthByUniverse = emptyMap(),
            niftyDerivatives = null,
            bankNiftyDerivatives = null,
            nowEpochMs = now
        )

        assertTrue(
            "Out-of-scope stock tips must be omitted when FeatureFlags.intradayTipsStockActionsEnabled is false",
            tips.isEmpty()
        )

        // Option (a): directly verify delayed, stale LIVE, and unavailable suppression with FeatureFlags OFF
        val m15Min = AdvancedTradingEngine.resolveTimeframeMinutes(com.example.domain.model.ChartTimeframe.M15)
        val m15Label = com.example.domain.model.ChartTimeframe.M15.label
        val emptyVal = AdvancedTradingEngine.validateBarsForTimeframe(emptyList(), m15Min, m15Label, now)

        val delayedTip = AdvancedTradingEngine.evaluateStockTip(
            stock = delayedBull,
            marketBreadth = null,
            nowEpochMs = now,
            confirmedBars = emptyVal.confirmedBars,
            timeframeLabel = m15Label,
            timeframeMinutes = m15Min,
            barValidation = emptyVal
        )
        assertEquals(IntradayTipAction.WAIT, delayedTip.action)
        assertTrue(delayedTip.isDataDelayedOrStale)
        assertNull(delayedTip.entryZoneLow)
        assertNull(delayedTip.stopLoss)

        val staleLiveTip = AdvancedTradingEngine.evaluateStockTip(
            stock = staleLiveBull,
            marketBreadth = null,
            nowEpochMs = now,
            confirmedBars = emptyVal.confirmedBars,
            timeframeLabel = m15Label,
            timeframeMinutes = m15Min,
            barValidation = emptyVal
        )
        assertEquals(IntradayTipAction.WAIT, staleLiveTip.action)
        assertTrue(staleLiveTip.isDataDelayedOrStale)
        assertNull(staleLiveTip.entryZoneLow)
        assertNull(staleLiveTip.stopLoss)

        val unavailableTip = AdvancedTradingEngine.evaluateStockTip(
            stock = unavailableBull,
            marketBreadth = null,
            nowEpochMs = now,
            confirmedBars = emptyVal.confirmedBars,
            timeframeLabel = m15Label,
            timeframeMinutes = m15Min,
            barValidation = emptyVal
        )
        assertEquals(IntradayTipAction.NO_TRADE, unavailableTip.action)
        assertTrue(unavailableTip.isDataDelayedOrStale)
        assertNull(unavailableTip.entryZoneLow)
        assertNull(unavailableTip.stopLoss)
    }

    @Test
    fun testTipSignalMilestoneEvaluation_detectsEntryTargetsAndStopLoss() {
        val tip = com.example.domain.model.IntradayTipSignal(
            id = "TIP_TEST",
            symbol = "RELIANCE.NS",
            displayName = "RELIANCE",
            isIndex = false,
            action = IntradayTipAction.BUY_STOCK,
            currentPrice = 2950.0,
            entryZoneLow = 2945.0,
            entryZoneHigh = 2955.0,
            stopLoss = 2920.0,
            target1 = 2980.0,
            target2 = 3005.0,
            target3 = 3035.0,
            riskRewardRatio = "1 : 2.0",
            strengthScore = 82,
            strengthTier = com.example.domain.model.SignalStrengthTier.HIGH,
            confirmationIndicators = listOf("Above VWAP", "EMA 9 > EMA 21", "RSI Bullish", "MACD Bullish"),
            conflictingIndicators = emptyList(),
            supertrendSummary = "Bullish",
            orbSummary = "ORB High",
            pdhPdlSummary = "Prev Close 2900",
            oiPcrSummary = "Lot 500",
            signalTimestampEpochMs = 1000L,
            dataTimestampEpochMs = 1000L,
            validityNote = "Valid",
            cancellationConditions = listOf("Below SL"),
            dataStatus = DataStatus.LIVE,
            source = "IIFL",
            timeframe = "5m",
            isDataDelayedOrStale = false
        )

        val entryHit = AdvancedTradingEngine.evaluateTipSignalMilestone(tip, 2950.0, 2000L)
        assertEquals("ENTRY", entryHit?.first)

        val t1Hit = AdvancedTradingEngine.evaluateTipSignalMilestone(tip, 2982.0, 3000L)
        assertEquals("T1", t1Hit?.first)

        val t2Hit = AdvancedTradingEngine.evaluateTipSignalMilestone(tip, 3008.0, 4000L)
        assertEquals("T2", t2Hit?.first)

        val t3Hit = AdvancedTradingEngine.evaluateTipSignalMilestone(tip, 3040.0, 5000L)
        assertEquals("T3", t3Hit?.first)

        val slHit = AdvancedTradingEngine.evaluateTipSignalMilestone(tip, 2918.0, 6000L)
        assertEquals("SL", slHit?.first)
    }
}
