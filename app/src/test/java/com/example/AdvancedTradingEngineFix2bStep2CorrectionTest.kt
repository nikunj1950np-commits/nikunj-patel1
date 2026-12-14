package com.example

import com.example.domain.engine.AdvancedTradingEngine
import com.example.domain.engine.OhlcvBar
import com.example.domain.engine.ScannerMode
import com.example.domain.engine.ScannerSetupResult
import com.example.domain.engine.SetupBias
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.DataStatus
import com.example.domain.model.DerivativesChainSnapshot
import com.example.domain.model.IndexQuote
import com.example.domain.model.IntradayTipAction
import com.example.domain.model.IntradayTipSignal
import com.example.domain.model.MarketBreadthSummary
import com.example.domain.model.MarketUniverse
import com.example.domain.model.NseSector
import com.example.domain.model.OptionBuildupType
import com.example.domain.model.OptionChainStrikeRow
import com.example.domain.model.SignalStrengthTier
import com.example.domain.model.StockQuote
import com.example.domain.model.StockTechnicals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone
import kotlin.math.round

class AdvancedTradingEngineFix2bStep2CorrectionTest {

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

    private fun liveNiftyQuote(
        price: Double?,
        nowMs: Long,
        dataStatus: DataStatus = DataStatus.LIVE,
        previousClose: Double? = price?.times(0.992),
        dayLow: Double? = price?.times(0.985),
        dayHigh: Double? = price?.times(1.002),
        changePct: Double? = if (price != null) 0.85 else null
    ) = IndexQuote(
        symbol = "^NSEI",
        nameEn = "NIFTY 50",
        nameHi = "निफ्टी 50",
        price = price,
        change = if (price != null && previousClose != null) price - previousClose else null,
        changePercent = changePct,
        previousClose = previousClose,
        dayHigh = dayHigh,
        dayLow = dayLow,
        dataStatus = dataStatus,
        source = "Upstox V3",
        lastUpdatedEpochMs = nowMs
    )

    private fun liveStockQuote(
        symbol: String = "RELIANCE.NS",
        price: Double,
        nowMs: Long,
        dataStatus: DataStatus = DataStatus.LIVE,
        previousClose: Double = price * 0.985,
        changePct: Double = 1.45,
        dayHigh: Double = maxOf(price, previousClose) * 1.004,
        dayLow: Double = minOf(price, previousClose) * 0.994
    ) = StockQuote(
        symbol = symbol,
        shortSymbol = symbol.removeSuffix(".NS"),
        name = "Test Equity",
        primarySector = NseSector.NIFTY_ENERGY,
        sectors = setOf(NseSector.NIFTY_ENERGY),
        price = price,
        previousClose = previousClose,
        change = price - previousClose,
        changePercent = changePct,
        volume = 5_000_000L,
        dayHigh = dayHigh,
        dayLow = dayLow,
        technicals = StockTechnicals(
            vwap = price * 0.98,
            ema9 = price * 0.99,
            ema21 = price * 0.975,
            rsi14 = 66.0,
            macdLine = 10.0,
            macdSignal = 5.0,
            macdHistogram = 5.0,
            relativeVolume = 1.8,
            isEma921BullishCross = true
        ),
        dataStatus = dataStatus,
        source = "Upstox V3",
        lastUpdatedEpochMs = nowMs
    )

    private fun liveBullDerivatives(spot: Double, nowMs: Long): DerivativesChainSnapshot {
        val strike = round(spot / 50.0) * 50.0
        return DerivativesChainSnapshot(
            indexName = "NIFTY",
            futuresOi = 15_000_000L,
            futuresOiChangePct = 4.2,
            pcr = 1.32,
            maxPainStrike = strike,
            highestCallOiStrike = strike + 300.0,
            highestPutOiStrike = strike - 200.0,
            callWritingChange = -400_000L,
            putWritingChange = 1_500_000L,
            dataStatus = DataStatus.LIVE,
            source = "NSE",
            lastUpdatedEpochMs = nowMs,
            statusNote = "Live",
            expiryDate = "25-Jun-2026",
            underlyingPrice = spot,
            strikeRows = listOf(
                OptionChainStrikeRow(
                    strikePrice = strike,
                    ceLtp = 140.0,
                    ceChange = 25.0,
                    ceOi = 1_200_000L,
                    ceChangeInOi = -50_000L,
                    ceVolume = 800_000L,
                    ceIv = 13.5,
                    ceBuildup = OptionBuildupType.SHORT_COVERING,
                    peLtp = 95.0,
                    peChange = -22.0,
                    peOi = 1_800_000L,
                    peChangeInOi = 200_000L,
                    peVolume = 950_000L,
                    peIv = 14.0,
                    peBuildup = OptionBuildupType.SHORT_BUILDUP,
                    isAtm = true
                )
            )
        )
    }

    private fun liveBearDerivatives(spot: Double, nowMs: Long): DerivativesChainSnapshot {
        val strike = round(spot / 50.0) * 50.0
        return DerivativesChainSnapshot(
            indexName = "NIFTY",
            futuresOi = 15_000_000L,
            futuresOiChangePct = -3.8,
            pcr = 0.72,
            maxPainStrike = strike,
            highestCallOiStrike = strike + 100.0,
            highestPutOiStrike = strike - 300.0,
            callWritingChange = 1_600_000L,
            putWritingChange = -350_000L,
            dataStatus = DataStatus.LIVE,
            source = "NSE",
            lastUpdatedEpochMs = nowMs,
            statusNote = "Live",
            expiryDate = "25-Jun-2026",
            underlyingPrice = spot,
            strikeRows = listOf(
                OptionChainStrikeRow(
                    strikePrice = strike,
                    ceLtp = 85.0,
                    ceChange = -28.0,
                    ceOi = 2_200_000L,
                    ceChangeInOi = 400_000L,
                    ceVolume = 900_000L,
                    ceIv = 14.2,
                    ceBuildup = OptionBuildupType.SHORT_BUILDUP,
                    peLtp = 152.0,
                    peChange = 30.0,
                    peOi = 1_100_000L,
                    peChangeInOi = -90_000L,
                    peVolume = 1_000_000L,
                    peIv = 15.1,
                    peBuildup = OptionBuildupType.SHORT_COVERING,
                    isAtm = true
                )
            )
        )
    }

    private fun bullBreadth(nowMs: Long) = MarketBreadthSummary(
        universe = MarketUniverse.NIFTY_50,
        trackedCount = 50,
        officialCount = 50,
        advancing = 39,
        declining = 9,
        unchanged = 2,
        adRatio = 4.3,
        advancingPct = 78.0,
        decliningPct = 18.0,
        indexChangePercent = 0.9,
        overallStrengthEn = "Strong",
        overallStrengthHi = "मजबूत",
        dataStatus = DataStatus.LIVE,
        source = "NSE",
        lastUpdatedEpochMs = nowMs,
        coverageNote = "50/50"
    )

    private fun bearBreadth(nowMs: Long) = MarketBreadthSummary(
        universe = MarketUniverse.NIFTY_50,
        trackedCount = 50,
        officialCount = 50,
        advancing = 9,
        declining = 39,
        unchanged = 2,
        adRatio = 0.23,
        advancingPct = 18.0,
        decliningPct = 78.0,
        indexChangePercent = -0.9,
        overallStrengthEn = "Weak",
        overallStrengthHi = "कमजोर",
        dataStatus = DataStatus.LIVE,
        source = "NSE",
        lastUpdatedEpochMs = nowMs,
        coverageNote = "50/50"
    )

    private fun buildTwoSessionTrendBars(
        tfMinutes: Int,
        bullish: Boolean,
        startPrice: Double,
        volume: Long = 350_000L
    ): Pair<List<OhlcvBar>, Long> {
        val sessionCount = when (tfMinutes) {
            1 -> 38
            3 -> 36
            5 -> 22
            10 -> 16
            15 -> 14
            else -> 16
        }
        val priorCount = (44 - sessionCount).coerceAtLeast(18)
        val intervalSec = tfMinutes.toLong() * 60L

        val priorEndSec = istEpoch(2026, 6, 9, 15, 30) / 1000L - intervalSec
        val priorStartSec = priorEndSec - (priorCount - 1) * intervalSec
        val sessionStartSec = istEpoch(2026, 6, 10, 9, 15) / 1000L
        val nowMs = (sessionStartSec + sessionCount * intervalSec) * 1000L

        val dir = if (bullish) 1.0 else -1.0
        var price = startPrice
        val bars = mutableListOf<OhlcvBar>()

        for (i in 0 until priorCount) {
            val pct = dir * if (i % 5 == 3) -0.0014 else 0.0015
            val open = price
            val close = open * (1.0 + pct)
            val spread = close * 0.0004
            price = close
            bars += OhlcvBar(
                timestampSec = priorStartSec + i * intervalSec,
                open = open,
                high = maxOf(open, close) + spread,
                low = minOf(open, close) - spread,
                close = close,
                volume = volume
            )
        }

        for (i in 0 until sessionCount) {
            val phase = i % 6
            val isPullback = i < sessionCount - 4 && phase in 3..4
            val pct = when {
                i >= sessionCount - 4 -> dir * (0.0022 + (i - (sessionCount - 4)) * 0.0004)
                isPullback -> -dir * 0.0014
                else -> dir * 0.0020
            }
            val open = price
            val close = open * (1.0 + pct)
            val peakExtra = if (phase == 2 && i < sessionCount - 4) close * 0.001 else close * 0.00025
            val troughExtra = if (phase == 4 && i < sessionCount - 4) close * 0.001 else close * 0.00025
            price = close
            bars += OhlcvBar(
                timestampSec = sessionStartSec + i * intervalSec,
                open = open,
                high = maxOf(open, close) + if (bullish) peakExtra else troughExtra,
                low = minOf(open, close) - if (bullish) troughExtra else peakExtra,
                close = close,
                volume = if (volume > 0L && i >= sessionCount - 4) (volume * 2L) else volume
            )
        }
        return bars to nowMs
    }

    private fun assertNoTradeClean(tip: IntradayTipSignal) {
        assertEquals(IntradayTipAction.NO_TRADE, tip.action)
        assertEquals(SignalStrengthTier.WEAK, tip.strengthTier)
        assertTrue(tip.strengthScore < 50)
        assertTrue(tip.confirmationIndicators.isEmpty())
        assertTrue(tip.conflictingIndicators.isNotEmpty())
        assertNull(tip.entryZoneLow)
        assertNull(tip.entryZoneHigh)
        assertNull(tip.stopLoss)
        assertNull(tip.target1)
        assertNull(tip.target2)
        assertNull(tip.target3)
        assertNull(tip.recommendedStrike)
        assertNull(tip.optionType)
        assertNull(tip.optionPremium)
    }

    // 1. MO1 ("1M") fails closed with UNSUPPORTED_TIMEFRAME and never maps to 1m
    @Test
    fun mo1Timeframe_failsClosedWithUnsupportedTimeframe_andNeverMapsTo1m() {
        assertNull(AdvancedTradingEngine.resolveTimeframeMinutes(ChartTimeframe.MO1))

        val (oneMinBars, nowMs) = buildTwoSessionTrendBars(tfMinutes = 1, bullish = true, startPrice = 24200.0)
        val spot = oneMinBars.last().close * 1.003

        val tips = AdvancedTradingEngine.generateIntradayTips(
            indices = mapOf("^NSEI" to liveNiftyQuote(spot, nowMs)),
            indexDailyBars = emptyMap(),
            stockQuotes = mapOf("RELIANCE.NS" to liveStockQuote("RELIANCE.NS", spot, nowMs)),
            breadthByUniverse = mapOf(MarketUniverse.NIFTY_50 to bullBreadth(nowMs)),
            niftyDerivatives = liveBullDerivatives(spot, nowMs),
            bankNiftyDerivatives = null,
            nowEpochMs = nowMs,
            timeframe = ChartTimeframe.MO1,
            intradayBarsBySymbol = mapOf("^NSEI" to oneMinBars, "RELIANCE.NS" to oneMinBars)
        )

        assertEquals(2, tips.size)
        for (tip in tips) {
            assertNoTradeClean(tip)
            assertEquals("1M", tip.timeframe)
            assertTrue(
                "Expected UNSUPPORTED_TIMEFRAME in validityNote, got: ${tip.validityNote}",
                tip.validityNote.contains("UNSUPPORTED_TIMEFRAME", ignoreCase = true)
            )
            assertTrue(
                "Expected UNSUPPORTED_TIMEFRAME in conflicts, got: ${tip.conflictingIndicators}",
                tip.conflictingIndicators.any { it.contains("UNSUPPORTED_TIMEFRAME") }
            )
        }
    }

    // 2. W1 and null timeframes fail closed with UNSUPPORTED_TIMEFRAME
    @Test
    fun w1AndNullTimeframes_failClosedWithUnsupportedTimeframe() {
        assertNull(AdvancedTradingEngine.resolveTimeframeMinutes(ChartTimeframe.W1))
        assertNull(AdvancedTradingEngine.resolveTimeframeMinutes(null))

        val (bars, nowMs) = buildTwoSessionTrendBars(tfMinutes = 5, bullish = true, startPrice = 24200.0)
        val spot = bars.last().close * 1.003

        for ((tf, expectedLabel) in listOf(ChartTimeframe.W1 to "1W", null to "UNSUPPORTED")) {
            val tips = AdvancedTradingEngine.generateIntradayTips(
                indices = mapOf("^NSEI" to liveNiftyQuote(spot, nowMs)),
                indexDailyBars = emptyMap(),
                stockQuotes = mapOf("RELIANCE.NS" to liveStockQuote("RELIANCE.NS", spot, nowMs)),
                breadthByUniverse = mapOf(MarketUniverse.NIFTY_50 to bullBreadth(nowMs)),
                niftyDerivatives = liveBullDerivatives(spot, nowMs),
                bankNiftyDerivatives = null,
                nowEpochMs = nowMs,
                timeframe = tf,
                intradayBarsBySymbol = mapOf("^NSEI" to bars, "RELIANCE.NS" to bars)
            )
            assertEquals(2, tips.size)
            for (tip in tips) {
                assertNoTradeClean(tip)
                assertEquals(expectedLabel, tip.timeframe)
                assertTrue(tip.validityNote.contains("UNSUPPORTED_TIMEFRAME", ignoreCase = true))
            }
        }
    }

    // 3. Valid M1/M3/M5/M10/M15 mappings still succeed
    @Test
    fun validSupportedTimeframes_m1_m3_m5_m10_m15_stillSucceed() {
        assertEquals(1, AdvancedTradingEngine.resolveTimeframeMinutes(ChartTimeframe.M1))
        assertEquals(3, AdvancedTradingEngine.resolveTimeframeMinutes(ChartTimeframe.M3))
        assertEquals(5, AdvancedTradingEngine.resolveTimeframeMinutes(ChartTimeframe.M5))
        assertEquals(10, AdvancedTradingEngine.resolveTimeframeMinutes(ChartTimeframe.M10))
        assertEquals(15, AdvancedTradingEngine.resolveTimeframeMinutes(ChartTimeframe.M15))
        assertEquals(30, AdvancedTradingEngine.resolveTimeframeMinutes(ChartTimeframe.M30))
        assertEquals(60, AdvancedTradingEngine.resolveTimeframeMinutes(ChartTimeframe.H1))
        assertEquals(240, AdvancedTradingEngine.resolveTimeframeMinutes(ChartTimeframe.H4))
        assertEquals(1440, AdvancedTradingEngine.resolveTimeframeMinutes(ChartTimeframe.D1))

        val supported = listOf(
            ChartTimeframe.M1 to 1,
            ChartTimeframe.M3 to 3,
            ChartTimeframe.M5 to 5,
            ChartTimeframe.M10 to 10,
            ChartTimeframe.M15 to 15
        )
        for ((tf, tfMin) in supported) {
            val (bars, nowMs) = buildTwoSessionTrendBars(tfMinutes = tfMin, bullish = true, startPrice = 24200.0)
            val spot = bars.last().close * 1.003
            val tips = AdvancedTradingEngine.generateIntradayTips(
                indices = mapOf("^NSEI" to liveNiftyQuote(spot, nowMs)),
                indexDailyBars = emptyMap(),
                stockQuotes = mapOf("RELIANCE.NS" to liveStockQuote("RELIANCE.NS", spot, nowMs)),
                breadthByUniverse = mapOf(MarketUniverse.NIFTY_50 to bullBreadth(nowMs)),
                niftyDerivatives = liveBullDerivatives(spot, nowMs),
                bankNiftyDerivatives = null,
                nowEpochMs = nowMs,
                timeframe = tf,
                intradayBarsBySymbol = mapOf("^NSEI" to bars, "RELIANCE.NS" to bars)
            )
            assertEquals(IntradayTipAction.BUY_CE, tips.first { it.symbol == "^NSEI" }.action)
            assertEquals(IntradayTipAction.BUY_STOCK, tips.first { it.symbol == "RELIANCE.NS" }.action)
        }
    }

    // 4. M30/H1/H4/D1 return consistent NO_TRADE with UNSUPPORTED_STRUCTURE_TIMEFRAME and clean neutral fields
    @Test
    fun m30_h1_h4_d1_returnConsistentNoTrade_withCleanNeutralFields() {
        val nowMs = istEpoch(2026, 6, 10, 15, 0)
        val structureUnsupported = listOf(
            ChartTimeframe.M30 to 30,
            ChartTimeframe.H1 to 60,
            ChartTimeframe.H4 to 240,
            ChartTimeframe.D1 to 1440
        )

        for ((tf, tfMin) in structureUnsupported) {
            val intervalSec = tfMin.toLong() * 60L
            val endSec = (nowMs / 1000L) - intervalSec
            val matchedBars = (0 until 40).map { i ->
                val p = 24000.0 + i * 10.0
                OhlcvBar(endSec - (39 - i) * intervalSec, p - 4.0, p + 6.0, p - 6.0, p + 4.0, 500_000L)
            }
            val spot = matchedBars.last().close * 1.003

            val tips = AdvancedTradingEngine.generateIntradayTips(
                indices = mapOf("^NSEI" to liveNiftyQuote(spot, nowMs)),
                indexDailyBars = emptyMap(),
                stockQuotes = mapOf("RELIANCE.NS" to liveStockQuote("RELIANCE.NS", spot, nowMs)),
                breadthByUniverse = mapOf(MarketUniverse.NIFTY_50 to bullBreadth(nowMs)),
                niftyDerivatives = liveBullDerivatives(spot, nowMs),
                bankNiftyDerivatives = null,
                nowEpochMs = nowMs,
                timeframe = tf,
                intradayBarsBySymbol = mapOf("^NSEI" to matchedBars, "RELIANCE.NS" to matchedBars)
            )

            assertEquals(2, tips.size)
            for (tip in tips) {
                assertNoTradeClean(tip)
                assertTrue(
                    "Expected UNSUPPORTED_STRUCTURE_TIMEFRAME in validityNote, got: ${tip.validityNote}",
                    tip.validityNote.contains("UNSUPPORTED_STRUCTURE_TIMEFRAME")
                )
                assertTrue(
                    "Expected No Trade trendSummary, got: ${tip.trendSummary}",
                    tip.trendSummary.startsWith("No Trade — Blocked")
                )
                assertFalse(tip.trendSummary.contains("Bullish") || tip.trendSummary.contains("Bearish"))
                assertEquals("Unavailable / Blocked", tip.supertrendSummary)
                assertFalse(tip.orbSummary.contains("Bullish") || tip.orbSummary.contains("Bearish"))
            }
        }
    }

    // 5. >10 stocks with blocked bearish-looking candidates never leak into bearishStockTips
    @Test
    fun bearishTop5_excludesBlockedWaitAndNoTradeStocks_whenMoreThanTenStocksEvaluated() {
        val (bullBars, nowMs) = buildTwoSessionTrendBars(tfMinutes = 5, bullish = true, startPrice = 2400.0)
        val spot = bullBars.last().close * 1.004

        // 12 stocks: 2 genuine BUY_STOCK + 10 blocked stocks (5 missing-bars NO_TRADE + 5 delayed WAIT with negative delta)
        val stockQuotes = mutableMapOf<String, StockQuote>()
        val barsBySym = mutableMapOf<String, List<OhlcvBar>>()

        for (i in 1..2) {
            val sym = "BULL$i.NS"
            stockQuotes[sym] = liveStockQuote(sym, price = spot, nowMs = nowMs)
            barsBySym[sym] = bullBars
        }
        for (i in 1..5) {
            val sym = "MISSING$i.NS"
            stockQuotes[sym] = liveStockQuote(sym, price = spot, nowMs = nowMs, changePct = -2.2)
            // No bars -> NO_TRADE with conflicts populated and empty confirmations
        }
        for (i in 1..5) {
            val sym = "DELAYED$i.NS"
            stockQuotes[sym] = liveStockQuote(
                sym,
                price = spot,
                nowMs = nowMs,
                dataStatus = DataStatus.DELAYED,
                changePct = -1.8
            )
            barsBySym[sym] = bullBars
        }

        val tips = AdvancedTradingEngine.generateIntradayTips(
            indices = emptyMap(),
            indexDailyBars = emptyMap(),
            stockQuotes = stockQuotes,
            breadthByUniverse = mapOf(MarketUniverse.NIFTY_50 to bullBreadth(nowMs)),
            niftyDerivatives = null,
            bankNiftyDerivatives = null,
            nowEpochMs = nowMs,
            timeframe = ChartTimeframe.M5,
            intradayBarsBySymbol = barsBySym
        )

        assertEquals(2, tips.size)
        assertTrue(tips.all { it.action == IntradayTipAction.BUY_STOCK })
        assertFalse(tips.any { it.symbol.startsWith("MISSING") || it.symbol.startsWith("DELAYED") })
    }

    // 6. Genuine SELL_STOCK tips (>5 among >10 stocks) remain eligible, capped at 5, sorted descending by strengthScore
    @Test
    fun bearishTop5_returnsTop5GenuineSellStockTipsSortedDescendingByStrengthScore() {
        val (bearBars, nowMs) = buildTwoSessionTrendBars(tfMinutes = 5, bullish = false, startPrice = 2480.0)
        val spot = bearBars.last().close * 0.996

        val stockQuotes = mutableMapOf<String, StockQuote>()
        val barsBySym = mutableMapOf<String, List<OhlcvBar>>()
        val scannerSetups = mutableListOf<ScannerSetupResult>()

        // 7 genuine SELL_STOCK candidates (with varied confirmation strength via scanner confluence)
        for (i in 1..7) {
            val sym = "BEAR$i.NS"
            stockQuotes[sym] = liveStockQuote(
                symbol = sym,
                price = spot,
                nowMs = nowMs,
                previousClose = spot * 1.015,
                changePct = -1.45,
                dayHigh = spot * 1.02,
                dayLow = spot * 0.999
            )
            barsBySym[sym] = bearBars
            if (i >= 3) {
                scannerSetups += ScannerSetupResult(
                    symbol = sym,
                    stockName = sym,
                    mode = ScannerMode.INTRADAY,
                    timeframe = "5m",
                    bias = SetupBias.BEARISH,
                    confirmationScore = 60 + i * 4,
                    entryZone = "₹$spot",
                    stopLoss = "₹${spot * 1.01}",
                    target1 = "₹${spot * 0.99}",
                    target2 = "₹${spot * 0.98}",
                    riskRewardRatio = 2.0,
                    supportingIndicators = listOf("LH/LL + VWAP breakdown"),
                    volumeBreadthEvidence = listOf("High volume"),
                    invalidationCondition = "Above VWAP",
                    dataFreshness = DataStatus.LIVE,
                    sourceTimestampEpochMs = nowMs,
                    patternDetected = "Bearish Breakdown"
                )
            }
        }
        // Plus 5 blocked bearish-looking stocks that must NOT take any of the 5 slots
        for (i in 1..5) {
            val sym = "BLOCKED$i.NS"
            stockQuotes[sym] = liveStockQuote(
                symbol = sym,
                price = spot,
                nowMs = nowMs,
                dataStatus = DataStatus.DELAYED,
                changePct = -3.0
            )
        }

        val tips = AdvancedTradingEngine.generateIntradayTips(
            indices = emptyMap(),
            indexDailyBars = emptyMap(),
            stockQuotes = stockQuotes,
            breadthByUniverse = mapOf(MarketUniverse.NIFTY_50 to bearBreadth(nowMs)),
            niftyDerivatives = null,
            bankNiftyDerivatives = null,
            nowEpochMs = nowMs,
            timeframe = ChartTimeframe.M5,
            intradayBarsBySymbol = barsBySym,
            scannerSetups = scannerSetups
        )

        assertEquals(5, tips.size)
        assertTrue(tips.all { it.action == IntradayTipAction.SELL_STOCK })
        assertFalse(tips.any { it.symbol.startsWith("BLOCKED") })
        val scores = tips.map { it.strengthScore }
        assertEquals(scores.sortedDescending(), scores)
    }

    // 7. Blocked index tips suppress ORB breakout/breakdown text while actionable BUY_CE/BUY_PE preserves it
    @Test
    fun blockedIndexTips_suppressOrbBreakoutAndBreakdown_whileActionableIndexPreservesIt() {
        val (bullBars, nowMs) = buildTwoSessionTrendBars(tfMinutes = 5, bullish = true, startPrice = 24200.0)
        val bullSpot = bullBars.last().close * 1.003

        // 7a. Actionable BUY_CE near dayHigh -> preserves Bullish Breakout ORB text
        val buyCeTips = AdvancedTradingEngine.generateIntradayTips(
            indices = mapOf(
                "^NSEI" to liveNiftyQuote(
                    price = bullSpot,
                    nowMs = nowMs,
                    previousClose = bullSpot * 0.99,
                    dayLow = bullSpot * 0.985,
                    dayHigh = bullSpot
                )
            ),
            indexDailyBars = emptyMap(),
            stockQuotes = emptyMap(),
            breadthByUniverse = mapOf(MarketUniverse.NIFTY_50 to bullBreadth(nowMs)),
            niftyDerivatives = liveBullDerivatives(bullSpot, nowMs),
            bankNiftyDerivatives = null,
            nowEpochMs = nowMs,
            timeframe = ChartTimeframe.M5,
            intradayBarsBySymbol = mapOf("^NSEI" to bullBars)
        )
        val buyCeTip = buyCeTips.first()
        assertEquals(IntradayTipAction.BUY_CE, buyCeTip.action)
        assertTrue(buyCeTip.orbSummary.startsWith("Bullish Breakout (Day H"))

        // 7b. Blocked WAIT (DELAYED quote) near dayHigh -> must NEVER show Bullish Breakout
        val delayedWaitTips = AdvancedTradingEngine.generateIntradayTips(
            indices = mapOf(
                "^NSEI" to liveNiftyQuote(
                    price = bullSpot,
                    nowMs = nowMs,
                    dataStatus = DataStatus.DELAYED,
                    previousClose = bullSpot * 0.99,
                    dayLow = bullSpot * 0.985,
                    dayHigh = bullSpot
                )
            ),
            indexDailyBars = emptyMap(),
            stockQuotes = emptyMap(),
            breadthByUniverse = mapOf(MarketUniverse.NIFTY_50 to bullBreadth(nowMs)),
            niftyDerivatives = liveBullDerivatives(bullSpot, nowMs),
            bankNiftyDerivatives = null,
            nowEpochMs = nowMs,
            timeframe = ChartTimeframe.M5,
            intradayBarsBySymbol = mapOf("^NSEI" to bullBars)
        )
        val delayedWaitTip = delayedWaitTips.first()
        assertEquals(IntradayTipAction.WAIT, delayedWaitTip.action)
        assertFalse(delayedWaitTip.orbSummary.contains("Bullish Breakout"))
        assertFalse(delayedWaitTip.orbSummary.contains("Bearish Breakdown"))

        // 7c. Blocked WAIT (mixed structure / insufficient current-session bars) near dayLow -> must NEVER show Bearish Breakdown
        val (bearBars, bearNowMs) = buildTwoSessionTrendBars(tfMinutes = 5, bullish = false, startPrice = 24800.0)
        val bearSpot = bearBars.last().close * 0.996
        val earlyBars = bearBars.take(40) // few current-session bars -> MIXED_OR_UNCONFIRMED WAIT
        val earlyNowMs = (earlyBars.last().timestampSec + 300L) * 1000L
        val mixedWaitTips = AdvancedTradingEngine.generateIntradayTips(
            indices = mapOf(
                "^NSEI" to liveNiftyQuote(
                    price = bearSpot,
                    nowMs = earlyNowMs,
                    previousClose = bearSpot * 1.01,
                    dayLow = bearSpot,
                    dayHigh = bearSpot * 1.015,
                    changePct = -0.95
                )
            ),
            indexDailyBars = emptyMap(),
            stockQuotes = emptyMap(),
            breadthByUniverse = mapOf(MarketUniverse.NIFTY_50 to bearBreadth(earlyNowMs)),
            niftyDerivatives = liveBearDerivatives(bearSpot, earlyNowMs),
            bankNiftyDerivatives = null,
            nowEpochMs = earlyNowMs,
            timeframe = ChartTimeframe.M5,
            intradayBarsBySymbol = mapOf("^NSEI" to earlyBars)
        )
        val mixedWaitTip = mixedWaitTips.first()
        assertEquals(IntradayTipAction.WAIT, mixedWaitTip.action)
        assertFalse(mixedWaitTip.orbSummary.contains("Bearish Breakdown"))
        assertFalse(mixedWaitTip.orbSummary.contains("Bullish Breakout"))

        // 7d. Blocked NO_TRADE (missing bars) near dayHigh -> must NEVER show Bullish Breakout
        val noTradeTips = AdvancedTradingEngine.generateIntradayTips(
            indices = mapOf(
                "^NSEI" to liveNiftyQuote(
                    price = bullSpot,
                    nowMs = nowMs,
                    previousClose = bullSpot * 0.99,
                    dayLow = bullSpot * 0.985,
                    dayHigh = bullSpot
                )
            ),
            indexDailyBars = emptyMap(),
            stockQuotes = emptyMap(),
            breadthByUniverse = mapOf(MarketUniverse.NIFTY_50 to bullBreadth(nowMs)),
            niftyDerivatives = liveBullDerivatives(bullSpot, nowMs),
            bankNiftyDerivatives = null,
            nowEpochMs = nowMs,
            timeframe = ChartTimeframe.M5,
            intradayBarsBySymbol = emptyMap()
        )
        val noTradeTip = noTradeTips.first()
        assertEquals(IntradayTipAction.NO_TRADE, noTradeTip.action)
        assertFalse(noTradeTip.orbSummary.contains("Bullish Breakout"))
        assertFalse(noTradeTip.orbSummary.contains("Bearish Breakdown"))

        // 7e. Actionable BUY_PE near dayLow -> preserves Bearish Breakdown ORB text
        val buyPeTips = AdvancedTradingEngine.generateIntradayTips(
            indices = mapOf(
                "^NSEI" to liveNiftyQuote(
                    price = bearSpot,
                    nowMs = bearNowMs,
                    previousClose = bearBars.first().open * 1.008,
                    dayLow = bearSpot,
                    dayHigh = bearBars.first().open * 1.01,
                    changePct = -0.95
                )
            ),
            indexDailyBars = emptyMap(),
            stockQuotes = emptyMap(),
            breadthByUniverse = mapOf(MarketUniverse.NIFTY_50 to bearBreadth(bearNowMs)),
            niftyDerivatives = liveBearDerivatives(bearSpot, bearNowMs),
            bankNiftyDerivatives = null,
            nowEpochMs = bearNowMs,
            timeframe = ChartTimeframe.M5,
            intradayBarsBySymbol = mapOf("^NSEI" to bearBars)
        )
        val buyPeTip = buyPeTips.first()
        assertEquals(IntradayTipAction.BUY_PE, buyPeTip.action)
        assertTrue(buyPeTip.orbSummary.startsWith("Bearish Breakdown (Day L"))
    }

    // 8. IndexQuote with price = null emits explicit NO_TRADE + DataStatus.UNAVAILABLE rather than skipping
    @Test
    fun indexQuoteWithNullPrice_emitsExplicitNoTradeAndUnavailableStatus_insteadOfSkipping() {
        val (bullBars, nowMs) = buildTwoSessionTrendBars(tfMinutes = 5, bullish = true, startPrice = 24200.0)

        val tips = AdvancedTradingEngine.generateIntradayTips(
            indices = mapOf(
                "^NSEI" to liveNiftyQuote(
                    price = null,
                    nowMs = nowMs,
                    dataStatus = DataStatus.LIVE,
                    previousClose = 24200.0,
                    dayLow = 24150.0,
                    dayHigh = 24300.0
                )
            ),
            indexDailyBars = emptyMap(),
            stockQuotes = emptyMap(),
            breadthByUniverse = mapOf(MarketUniverse.NIFTY_50 to bullBreadth(nowMs)),
            niftyDerivatives = liveBullDerivatives(24250.0, nowMs),
            bankNiftyDerivatives = null,
            nowEpochMs = nowMs,
            timeframe = ChartTimeframe.M5,
            intradayBarsBySymbol = mapOf("^NSEI" to bullBars)
        )

        assertEquals(1, tips.size)
        val tip = tips.first()
        assertEquals("^NSEI", tip.symbol)
        assertNoTradeClean(tip)
        assertEquals(DataStatus.UNAVAILABLE, tip.dataStatus)
        assertEquals("Unavailable / Blocked", tip.supertrendSummary)
        assertEquals("Unavailable / Blocked", tip.orbSummary)
        assertTrue(tip.validityNote.contains("null", ignoreCase = true) || tip.validityNote.contains("missing", ignoreCase = true))
        assertTrue(tip.conflictingIndicators.any { it.contains("missing", ignoreCase = true) })
        assertTrue(tip.candlePatternSummary.contains("Unavailable", ignoreCase = true))
    }

    // 9. Delayed and stale quotes suppress raw actionable candlePatternSummary while fresh LIVE preserves it
    @Test
    fun delayedAndStaleQuotes_suppressRawCandlePatternSummary_whileFreshLivePreservesIt() {
        val (bullBars, nowMs) = buildTwoSessionTrendBars(tfMinutes = 5, bullish = true, startPrice = 24200.0)
        // Shape final bar to produce a crisp breakout pattern summary in TechnicalIndicatorEngine.analyzePriceActionPatterns
        val baseLast = bullBars.last()
        val prevHigh = bullBars.dropLast(1).maxOf { it.high }
        val breakoutClose = maxOf(baseLast.close, prevHigh * 1.002)
        val breakoutBars = bullBars.dropLast(1) + baseLast.copy(
            open = breakoutClose * 0.997,
            high = breakoutClose * 1.001,
            low = breakoutClose * 0.9965,
            close = breakoutClose
        )
        val spot = breakoutClose * 1.002

        // Fresh LIVE quote preserves priceAction.summary
        val liveTips = AdvancedTradingEngine.generateIntradayTips(
            indices = mapOf("^NSEI" to liveNiftyQuote(spot, nowMs, DataStatus.LIVE)),
            indexDailyBars = emptyMap(),
            stockQuotes = mapOf("RELIANCE.NS" to liveStockQuote("RELIANCE.NS", spot, nowMs, DataStatus.LIVE)),
            breadthByUniverse = mapOf(MarketUniverse.NIFTY_50 to bullBreadth(nowMs)),
            niftyDerivatives = liveBullDerivatives(spot, nowMs),
            bankNiftyDerivatives = null,
            nowEpochMs = nowMs,
            timeframe = ChartTimeframe.M5,
            intradayBarsBySymbol = mapOf("^NSEI" to breakoutBars, "RELIANCE.NS" to breakoutBars)
        )
        for (liveTip in liveTips) {
            assertTrue(liveTip.candlePatternSummary.isNotBlank())
            assertFalse(liveTip.candlePatternSummary.startsWith("Unavailable / Stale"))
        }

        // DELAYED feed suppresses actionable candlePatternSummary
        val delayedTips = AdvancedTradingEngine.generateIntradayTips(
            indices = mapOf("^NSEI" to liveNiftyQuote(spot, nowMs, DataStatus.DELAYED)),
            indexDailyBars = emptyMap(),
            stockQuotes = mapOf("RELIANCE.NS" to liveStockQuote("RELIANCE.NS", spot, nowMs, DataStatus.DELAYED)),
            breadthByUniverse = mapOf(MarketUniverse.NIFTY_50 to bullBreadth(nowMs)),
            niftyDerivatives = liveBullDerivatives(spot, nowMs),
            bankNiftyDerivatives = null,
            nowEpochMs = nowMs,
            timeframe = ChartTimeframe.M5,
            intradayBarsBySymbol = mapOf("^NSEI" to breakoutBars, "RELIANCE.NS" to breakoutBars)
        )
        val forbiddenTerms = listOf("Breakout", "Breakdown", "Confirmed close", "Engulfing", "Retest")
        for (tip in delayedTips) {
            assertEquals(IntradayTipAction.WAIT, tip.action)
            assertTrue(
                "Expected neutral Unavailable / Stale summary, got: ${tip.candlePatternSummary}",
                tip.candlePatternSummary.startsWith("Unavailable / Stale")
            )
            for (term in forbiddenTerms) {
                assertFalse(
                    "Delayed tip candlePatternSummary must not leak '$term': ${tip.candlePatternSummary}",
                    tip.candlePatternSummary.contains(term, ignoreCase = true)
                )
            }
        }

        // Stale LIVE quote (> 15 min old relative to nowMs) also suppresses actionable candlePatternSummary
        val staleQuoteMs = nowMs - 20L * 60_000L
        val staleTips = AdvancedTradingEngine.generateIntradayTips(
            indices = mapOf("^NSEI" to liveNiftyQuote(spot, staleQuoteMs, DataStatus.LIVE)),
            indexDailyBars = emptyMap(),
            stockQuotes = mapOf("RELIANCE.NS" to liveStockQuote("RELIANCE.NS", spot, staleQuoteMs, DataStatus.LIVE)),
            breadthByUniverse = mapOf(MarketUniverse.NIFTY_50 to bullBreadth(nowMs)),
            niftyDerivatives = liveBullDerivatives(spot, nowMs),
            bankNiftyDerivatives = null,
            nowEpochMs = nowMs,
            timeframe = ChartTimeframe.M5,
            intradayBarsBySymbol = mapOf("^NSEI" to breakoutBars, "RELIANCE.NS" to breakoutBars)
        )
        for (tip in staleTips) {
            assertEquals(IntradayTipAction.WAIT, tip.action)
            assertTrue(
                "Expected neutral Unavailable / Stale summary, got: ${tip.candlePatternSummary}",
                tip.candlePatternSummary.startsWith("Unavailable / Stale")
            )
            for (term in forbiddenTerms) {
                assertFalse(
                    "Stale tip candlePatternSummary must not leak '$term': ${tip.candlePatternSummary}",
                    tip.candlePatternSummary.contains(term, ignoreCase = true)
                )
            }
        }
    }
}
