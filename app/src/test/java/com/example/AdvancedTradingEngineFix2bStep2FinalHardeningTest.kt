package com.example

import com.example.domain.engine.AdvancedTradingEngine
import com.example.domain.engine.MarketDecisionEngine
import com.example.domain.engine.OhlcvBar
import com.example.domain.engine.TechnicalIndicatorEngine
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.DataStatus
import com.example.domain.model.DerivativesChainSnapshot
import com.example.domain.model.IndexQuote
import com.example.domain.model.IntradayTipAction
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
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone
import kotlin.math.round

class AdvancedTradingEngineFix2bStep2FinalHardeningTest {

    private val forbiddenActionableTerms = listOf(
        "Breakout",
        "Breakdown",
        "Confirmed close",
        "Engulfing",
        "Retest",
        "Bullish",
        "Bearish",
        "Bull trap",
        "Bear trap",
        "Reversal"
    )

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
        previousClose: Double? = price?.takeIf { it.isFinite() && it > 0.0 }?.times(0.992),
        dayLow: Double? = price?.takeIf { it.isFinite() && it > 0.0 }?.times(0.985),
        dayHigh: Double? = price?.takeIf { it.isFinite() && it > 0.0 }?.times(1.002),
        changePct: Double? = if (price != null && price.isFinite() && price > 0.0) 0.85 else null
    ) = IndexQuote(
        symbol = "^NSEI",
        nameEn = "NIFTY 50",
        nameHi = "निफ्टी 50",
        price = price,
        change = if (price != null && price.isFinite() && previousClose != null) price - previousClose else null,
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
        changePct: Double = 1.45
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
        dayHigh = maxOf(price, previousClose) * 1.004,
        dayLow = minOf(price, previousClose) * 0.994,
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
        val safeSpot = if (spot.isFinite() && spot > 0.0) spot else 24250.0
        val strike = round(safeSpot / 50.0) * 50.0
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
            underlyingPrice = safeSpot,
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

    private fun assertCandleSummaryNeutralAndSafe(summary: String) {
        assertEquals("Pattern unavailable — signal blocked", summary)
        for (term in forbiddenActionableTerms) {
            assertFalse(
                "Blocked candlePatternSummary must not contain '$term': $summary",
                summary.contains(term, ignoreCase = true)
            )
        }
    }

    // 1. Live NO_TRADE caused by unsupported structure timeframe suppresses raw bullish/bearish candle summary
    @Test
    fun unsupportedStructureTimeframeNoTrade_suppressesRawCandlePatternSummary() {
        val nowMs = istEpoch(2026, 6, 10, 15, 0)
        for ((tf, tfMin) in listOf(ChartTimeframe.M30 to 30, ChartTimeframe.H1 to 60, ChartTimeframe.H4 to 240, ChartTimeframe.D1 to 1440)) {
            val intervalSec = tfMin.toLong() * 60L
            val endSec = (nowMs / 1000L) - intervalSec
            // Strong rising bars whose final bar clears 20-bar high (raw priceAction.summary would say "Confirmed close above 20-bar high...")
            val bars = (0 until 40).map { i ->
                val open = 24000.0 + i * 12.0
                val close = open + 10.0
                OhlcvBar(endSec - (39 - i) * intervalSec, open, close + 2.0, open - 2.0, close, 500_000L)
            }
            val spot = bars.last().close * 1.003

            // Verify raw analyzer would have produced an actionable pattern string if unblocked
            val (sup, res) = MarketDecisionEngine.computeSupportResistanceLevels(bars, spot)
            val rawSummary = TechnicalIndicatorEngine.analyzePriceActionPatterns(bars, spot, sup, res).summary
            assertTrue(
                "Expected actionable raw summary, got: $rawSummary",
                rawSummary.contains("Confirmed close", ignoreCase = true) ||
                    rawSummary.contains("bullish", ignoreCase = true)
            )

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

            assertEquals(1, tips.size)
            for (tip in tips) {
                assertEquals(IntradayTipAction.NO_TRADE, tip.action)
                assertTrue(tip.validityNote.contains("UNSUPPORTED_STRUCTURE_TIMEFRAME"))
                assertCandleSummaryNeutralAndSafe(tip.candlePatternSummary)
            }
        }
    }

    // 2. Live blocked signal caused by mixed/unconfirmed structure suppresses raw candle summary
    @Test
    fun mixedOrUnconfirmedStructure_suppressesRawCandlePatternSummary() {
        // 34 prior bars + 6 current-session rising bars -> passes Fix 2A (40 total) & has breakout last bar,
        // but fails Step 1 5m session structure minimum (6/20 -> MIXED_OR_UNCONFIRMED)
        val nowMs = istEpoch(2026, 6, 10, 9, 45)
        val priorEndSec = istEpoch(2026, 6, 9, 15, 30) / 1000L - 300L
        val sessionStartSec = istEpoch(2026, 6, 10, 9, 15) / 1000L
        var price = 24000.0
        val bars = mutableListOf<OhlcvBar>()
        for (i in 0 until 34) {
            val open = price
            val close = open * 1.001
            price = close
            bars += OhlcvBar(priorEndSec - (33 - i) * 300L, open, close + 2.0, open - 2.0, close, 350_000L)
        }
        for (i in 0 until 6) {
            val open = price
            val close = open * 1.003
            price = close
            bars += OhlcvBar(sessionStartSec + i * 300L, open, close + 2.0, open - 2.0, close, 450_000L)
        }
        val spot = bars.last().close * 1.003
        val (sup, res) = MarketDecisionEngine.computeSupportResistanceLevels(bars, spot)
        val rawSummary = TechnicalIndicatorEngine.analyzePriceActionPatterns(bars, spot, sup, res).summary
        assertTrue(
            "Expected actionable raw summary, got: $rawSummary",
            rawSummary.contains("Confirmed close", ignoreCase = true) ||
                rawSummary.contains("bullish", ignoreCase = true)
        )

        val tips = AdvancedTradingEngine.generateIntradayTips(
            indices = mapOf("^NSEI" to liveNiftyQuote(spot, nowMs)),
            indexDailyBars = emptyMap(),
            stockQuotes = mapOf("RELIANCE.NS" to liveStockQuote("RELIANCE.NS", spot, nowMs)),
            breadthByUniverse = mapOf(MarketUniverse.NIFTY_50 to bullBreadth(nowMs)),
            niftyDerivatives = liveBullDerivatives(spot, nowMs),
            bankNiftyDerivatives = null,
            nowEpochMs = nowMs,
            timeframe = ChartTimeframe.M5,
            intradayBarsBySymbol = mapOf("^NSEI" to bars, "RELIANCE.NS" to bars)
        )

        assertEquals(1, tips.size)
        for (tip in tips) {
            assertEquals(IntradayTipAction.WAIT, tip.action)
            assertTrue(tip.validityNote.contains("MIXED_OR_UNCONFIRMED") || tip.validityNote.contains("6/20"))
            assertCandleSummaryNeutralAndSafe(tip.candlePatternSummary)
        }
    }

    // 3. Live false-breakout / false-breakdown NO_TRADE signals suppress raw summary
    @Test
    fun falseBreakoutAndFalseBreakdownNoTrade_suppressRawCandlePatternSummary() {
        val (bullBars, bullNowMs) = buildTwoSessionTrendBars(tfMinutes = 5, bullish = true, startPrice = 24200.0)
        val rangeHigh = bullBars.dropLast(1).takeLast(20).maxOf { it.high }
        val falseBreakoutBars = bullBars.dropLast(1) + bullBars.last().copy(
            open = rangeHigh * 1.001,
            high = rangeHigh * 1.005,
            low = rangeHigh * 0.994,
            close = rangeHigh * 0.995
        )
        val bullTrapSpot = rangeHigh * 0.996

        val trapBullTips = AdvancedTradingEngine.generateIntradayTips(
            indices = mapOf("^NSEI" to liveNiftyQuote(bullTrapSpot, bullNowMs)),
            indexDailyBars = emptyMap(),
            stockQuotes = mapOf("RELIANCE.NS" to liveStockQuote("RELIANCE.NS", bullTrapSpot, bullNowMs)),
            breadthByUniverse = mapOf(MarketUniverse.NIFTY_50 to bullBreadth(bullNowMs)),
            niftyDerivatives = liveBullDerivatives(bullTrapSpot, bullNowMs),
            bankNiftyDerivatives = null,
            nowEpochMs = bullNowMs,
            timeframe = ChartTimeframe.M5,
            intradayBarsBySymbol = mapOf("^NSEI" to falseBreakoutBars, "RELIANCE.NS" to falseBreakoutBars)
        )
        assertEquals(1, trapBullTips.size)
        for (tip in trapBullTips) {
            assertEquals(IntradayTipAction.NO_TRADE, tip.action)
            assertCandleSummaryNeutralAndSafe(tip.candlePatternSummary)
        }

        val (bearBars, bearNowMs) = buildTwoSessionTrendBars(tfMinutes = 5, bullish = false, startPrice = 24800.0)
        val rangeLow = bearBars.dropLast(1).takeLast(20).minOf { it.low }
        val falseBreakdownBars = bearBars.dropLast(1) + bearBars.last().copy(
            open = rangeLow * 0.999,
            high = rangeLow * 1.006,
            low = rangeLow * 0.995,
            close = rangeLow * 1.005
        )
        val bearTrapSpot = rangeLow * 1.004

        val trapBearTips = AdvancedTradingEngine.generateIntradayTips(
            indices = mapOf("^NSEI" to liveNiftyQuote(bearTrapSpot, bearNowMs, changePct = -0.95)),
            indexDailyBars = emptyMap(),
            stockQuotes = mapOf("RELIANCE.NS" to liveStockQuote("RELIANCE.NS", bearTrapSpot, bearNowMs, changePct = -1.45)),
            breadthByUniverse = mapOf(MarketUniverse.NIFTY_50 to bearBreadth(bearNowMs)),
            niftyDerivatives = liveBearDerivatives(bearTrapSpot, bearNowMs),
            bankNiftyDerivatives = null,
            nowEpochMs = bearNowMs,
            timeframe = ChartTimeframe.M5,
            intradayBarsBySymbol = mapOf("^NSEI" to falseBreakdownBars, "RELIANCE.NS" to falseBreakdownBars)
        )
        assertEquals(1, trapBearTips.size)
        for (tip in trapBearTips) {
            assertEquals(IntradayTipAction.NO_TRADE, tip.action)
            assertCandleSummaryNeutralAndSafe(tip.candlePatternSummary)
        }
    }

    // 4. MACD-conflict blocked signals suppress raw candle summary
    @Test
    fun macdConflictBlockedSignals_suppressRawCandlePatternSummary() {
        // Bearish trend + confirmed bearish MACD, while spot spikes above bar highs trying to force BUY_CE / BUY_STOCK
        val (bearBars, nowMs) = buildTwoSessionTrendBars(tfMinutes = 5, bullish = false, startPrice = 2500.0)
        val spikeSpot = bearBars.first().high * 1.005

        val tips = AdvancedTradingEngine.generateIntradayTips(
            indices = mapOf("^NSEI" to liveNiftyQuote(spikeSpot, nowMs)),
            indexDailyBars = emptyMap(),
            stockQuotes = mapOf("RELIANCE.NS" to liveStockQuote("RELIANCE.NS", spikeSpot, nowMs)),
            breadthByUniverse = mapOf(MarketUniverse.NIFTY_50 to bullBreadth(nowMs)),
            niftyDerivatives = liveBullDerivatives(spikeSpot, nowMs),
            bankNiftyDerivatives = null,
            nowEpochMs = nowMs,
            timeframe = ChartTimeframe.M5,
            intradayBarsBySymbol = mapOf("^NSEI" to bearBars, "RELIANCE.NS" to bearBars)
        )

        assertEquals(1, tips.size)
        for (tip in tips) {
            assertTrue(tip.action == IntradayTipAction.WAIT || tip.action == IntradayTipAction.NO_TRADE)
            assertTrue(
                "Expected MACD conflict in conflicts, got: ${tip.conflictingIndicators}",
                tip.conflictingIndicators.any { it.contains("MACD", ignoreCase = true) }
            )
            assertCandleSummaryNeutralAndSafe(tip.candlePatternSummary)
        }
    }

    // 5. Valid actionable BUY_CE / BUY_PE retains legitimate candle summary
    @Test
    fun validActionableBuyCeAndBuyPe_retainLegitimateCandleSummary() {
        val (bullBars, bullNowMs) = buildTwoSessionTrendBars(tfMinutes = 5, bullish = true, startPrice = 24200.0)
        val bullSpot = bullBars.last().close * 1.003
        val (bullSup, bullRes) = MarketDecisionEngine.computeSupportResistanceLevels(bullBars, bullSpot)
        val expectedBullSummary = TechnicalIndicatorEngine.analyzePriceActionPatterns(
            bullBars, bullSpot, bullSup, bullRes
        ).summary

        val ceTips = AdvancedTradingEngine.generateIntradayTips(
            indices = mapOf("^NSEI" to liveNiftyQuote(bullSpot, bullNowMs)),
            indexDailyBars = emptyMap(),
            stockQuotes = emptyMap(),
            breadthByUniverse = mapOf(MarketUniverse.NIFTY_50 to bullBreadth(bullNowMs)),
            niftyDerivatives = liveBullDerivatives(bullSpot, bullNowMs),
            bankNiftyDerivatives = null,
            nowEpochMs = bullNowMs,
            timeframe = ChartTimeframe.M5,
            intradayBarsBySymbol = mapOf("^NSEI" to bullBars)
        )
        val ceTip = ceTips.first()
        assertEquals(IntradayTipAction.BULLISH_INDEX_BIAS, ceTip.action)
        assertEquals(expectedBullSummary, ceTip.candlePatternSummary)
        assertTrue(ceTip.candlePatternSummary.contains("Confirmed close", ignoreCase = true))

        val (bearBars, bearNowMs) = buildTwoSessionTrendBars(tfMinutes = 5, bullish = false, startPrice = 24800.0)
        val bearSpot = bearBars.last().close * 0.996
        val (bearSup, bearRes) = MarketDecisionEngine.computeSupportResistanceLevels(bearBars, bearSpot)
        val expectedBearSummary = TechnicalIndicatorEngine.analyzePriceActionPatterns(
            bearBars, bearSpot, bearSup, bearRes
        ).summary

        val peTips = AdvancedTradingEngine.generateIntradayTips(
            indices = mapOf(
                "^NSEI" to liveNiftyQuote(
                    price = bearSpot,
                    nowMs = bearNowMs,
                    previousClose = bearBars.first().open * 1.008,
                    dayLow = bearSpot * 0.999,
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
        val peTip = peTips.first()
        assertEquals(IntradayTipAction.BEARISH_INDEX_BIAS, peTip.action)
        assertEquals(expectedBearSummary, peTip.candlePatternSummary)
        assertTrue(peTip.candlePatternSummary.contains("Confirmed close", ignoreCase = true))
    }

    // 6. Valid actionable stock signal (BUY_STOCK / SELL_STOCK) retains legitimate candle summary
    @Test
    fun validActionableStockSignal_retainsLegitimateCandleSummary() {
        val (bullBars, bullNowMs) = buildTwoSessionTrendBars(tfMinutes = 5, bullish = true, startPrice = 2400.0)
        val bullSpot = bullBars.last().close * 1.003
        val (bullSup, bullRes) = MarketDecisionEngine.computeSupportResistanceLevels(bullBars, bullSpot)
        val expectedBullSummary = TechnicalIndicatorEngine.analyzePriceActionPatterns(
            bullBars, bullSpot, bullSup, bullRes
        ).summary

        val buyStockTips = AdvancedTradingEngine.generateIntradayTips(
            indices = emptyMap(),
            indexDailyBars = emptyMap(),
            stockQuotes = mapOf("RELIANCE.NS" to liveStockQuote("RELIANCE.NS", bullSpot, bullNowMs)),
            breadthByUniverse = mapOf(MarketUniverse.NIFTY_50 to bullBreadth(bullNowMs)),
            niftyDerivatives = null,
            bankNiftyDerivatives = null,
            nowEpochMs = bullNowMs,
            timeframe = ChartTimeframe.M5,
            intradayBarsBySymbol = mapOf("RELIANCE.NS" to bullBars)
        )
        assertTrue("Out-of-scope stock tips must be omitted when FeatureFlags.intradayTipsStockActionsEnabled is false", buyStockTips.isEmpty())

        val (bearBars, bearNowMs) = buildTwoSessionTrendBars(tfMinutes = 5, bullish = false, startPrice = 2480.0)
        val bearSpot = bearBars.last().close * 0.996

        val sellStockTips = AdvancedTradingEngine.generateIntradayTips(
            indices = emptyMap(),
            indexDailyBars = emptyMap(),
            stockQuotes = mapOf(
                "RELIANCE.NS" to liveStockQuote(
                    symbol = "RELIANCE.NS",
                    price = bearSpot,
                    nowMs = bearNowMs,
                    previousClose = bearSpot * 1.015,
                    changePct = -1.45
                )
            ),
            breadthByUniverse = mapOf(MarketUniverse.NIFTY_50 to bearBreadth(bearNowMs)),
            niftyDerivatives = null,
            bankNiftyDerivatives = null,
            nowEpochMs = bearNowMs,
            timeframe = ChartTimeframe.M5,
            intradayBarsBySymbol = mapOf("RELIANCE.NS" to bearBars)
        )
        assertTrue("Out-of-scope stock tips must be omitted when FeatureFlags.intradayTipsStockActionsEnabled is false", sellStockTips.isEmpty())

        // Option (a): directly verify BUY_STOCK and SELL_STOCK retain legitimate candle summary with FeatureFlags OFF
        val m5Min = AdvancedTradingEngine.resolveTimeframeMinutes(ChartTimeframe.M5)
        val bullVal = AdvancedTradingEngine.validateBarsForTimeframe(bullBars, m5Min, ChartTimeframe.M5.label, bullNowMs)
        val buyStockTip = AdvancedTradingEngine.evaluateStockTip(
            stock = liveStockQuote("RELIANCE.NS", bullSpot, bullNowMs),
            marketBreadth = bullBreadth(bullNowMs),
            nowEpochMs = bullNowMs,
            confirmedBars = bullVal.confirmedBars,
            timeframeLabel = ChartTimeframe.M5.label,
            timeframeMinutes = m5Min,
            barValidation = bullVal
        )
        assertEquals(IntradayTipAction.BUY_STOCK, buyStockTip.action)
        assertEquals(expectedBullSummary, buyStockTip.candlePatternSummary)

        val (bearSup, bearRes) = MarketDecisionEngine.computeSupportResistanceLevels(bearBars, bearSpot)
        val expectedBearSummary = TechnicalIndicatorEngine.analyzePriceActionPatterns(
            bearBars, bearSpot, bearSup, bearRes
        ).summary
        val bearVal = AdvancedTradingEngine.validateBarsForTimeframe(bearBars, m5Min, ChartTimeframe.M5.label, bearNowMs)
        val sellStockTip = AdvancedTradingEngine.evaluateStockTip(
            stock = liveStockQuote(
                symbol = "RELIANCE.NS",
                price = bearSpot,
                nowMs = bearNowMs,
                previousClose = bearSpot * 1.015,
                changePct = -1.45
            ),
            marketBreadth = bearBreadth(bearNowMs),
            nowEpochMs = bearNowMs,
            confirmedBars = bearVal.confirmedBars,
            timeframeLabel = ChartTimeframe.M5.label,
            timeframeMinutes = m5Min,
            barValidation = bearVal
        )
        assertEquals(IntradayTipAction.SELL_STOCK, sellStockTip.action)
        assertEquals(expectedBearSummary, sellStockTip.candlePatternSummary)
    }

    // 7. Null index spot produces NO_TRADE + UNAVAILABLE
    @Test
    fun nullIndexSpot_producesNoTradeAndUnavailableStatus() {
        val (bullBars, nowMs) = buildTwoSessionTrendBars(tfMinutes = 5, bullish = true, startPrice = 24200.0)
        val tips = AdvancedTradingEngine.generateIntradayTips(
            indices = mapOf("^NSEI" to liveNiftyQuote(price = null, nowMs = nowMs, dataStatus = DataStatus.LIVE)),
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
        assertEquals(IntradayTipAction.NO_TRADE, tip.action)
        assertEquals(DataStatus.UNAVAILABLE, tip.dataStatus)
        assertEquals(SignalStrengthTier.WEAK, tip.strengthTier)
        assertTrue(tip.validityNote.contains("missing", ignoreCase = true) || tip.validityNote.contains("null", ignoreCase = true))
        assertTrue(tip.candlePatternSummary.contains("Unavailable", ignoreCase = true))
    }

    // 8. Zero and negative spot produce NO_TRADE + UNAVAILABLE
    @Test
    fun zeroAndNegativeIndexSpot_produceNoTradeAndUnavailableStatus() {
        val (bullBars, nowMs) = buildTwoSessionTrendBars(tfMinutes = 5, bullish = true, startPrice = 24200.0)
        for (invalidSpot in listOf(0.0, -0.0, -24200.0)) {
            val tips = AdvancedTradingEngine.generateIntradayTips(
                indices = mapOf("^NSEI" to liveNiftyQuote(price = invalidSpot, nowMs = nowMs, dataStatus = DataStatus.LIVE)),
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
            assertEquals(IntradayTipAction.NO_TRADE, tip.action)
            assertEquals(DataStatus.UNAVAILABLE, tip.dataStatus)
            assertEquals(SignalStrengthTier.WEAK, tip.strengthTier)
            assertTrue(tip.validityNote.contains("Invalid or non-positive spot", ignoreCase = true))
            assertTrue(tip.conflictingIndicators.any { it.contains("Invalid or non-positive spot", ignoreCase = true) })
            assertTrue(tip.candlePatternSummary.contains("Unavailable", ignoreCase = true))
        }
    }

    // 9. NaN and positive/negative infinity produce NO_TRADE + UNAVAILABLE
    @Test
    fun nanAndInfiniteIndexSpot_produceNoTradeAndUnavailableStatus() {
        val (bullBars, nowMs) = buildTwoSessionTrendBars(tfMinutes = 5, bullish = true, startPrice = 24200.0)
        for (invalidSpot in listOf(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)) {
            val tips = AdvancedTradingEngine.generateIntradayTips(
                indices = mapOf("^NSEI" to liveNiftyQuote(price = invalidSpot, nowMs = nowMs, dataStatus = DataStatus.LIVE)),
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
            assertEquals(IntradayTipAction.NO_TRADE, tip.action)
            assertEquals(DataStatus.UNAVAILABLE, tip.dataStatus)
            assertEquals(SignalStrengthTier.WEAK, tip.strengthTier)
            assertTrue(tip.validityNote.contains("Invalid or non-positive spot", ignoreCase = true))
            assertTrue(tip.candlePatternSummary.contains("Unavailable", ignoreCase = true))
        }
    }

    // 10. Valid positive finite spot retains the appropriate incoming status
    @Test
    fun validPositiveFiniteIndexSpot_retainsAppropriateIncomingStatus() {
        val (bullBars, nowMs) = buildTwoSessionTrendBars(tfMinutes = 5, bullish = true, startPrice = 24200.0)
        val spot = bullBars.last().close * 1.003

        val liveTips = AdvancedTradingEngine.generateIntradayTips(
            indices = mapOf("^NSEI" to liveNiftyQuote(price = spot, nowMs = nowMs, dataStatus = DataStatus.LIVE)),
            indexDailyBars = emptyMap(),
            stockQuotes = emptyMap(),
            breadthByUniverse = mapOf(MarketUniverse.NIFTY_50 to bullBreadth(nowMs)),
            niftyDerivatives = liveBullDerivatives(spot, nowMs),
            bankNiftyDerivatives = null,
            nowEpochMs = nowMs,
            timeframe = ChartTimeframe.M5,
            intradayBarsBySymbol = mapOf("^NSEI" to bullBars)
        )
        assertEquals(DataStatus.LIVE, liveTips.first().dataStatus)
        assertEquals(IntradayTipAction.BULLISH_INDEX_BIAS, liveTips.first().action)

        val delayedTips = AdvancedTradingEngine.generateIntradayTips(
            indices = mapOf("^NSEI" to liveNiftyQuote(price = spot, nowMs = nowMs, dataStatus = DataStatus.DELAYED)),
            indexDailyBars = emptyMap(),
            stockQuotes = emptyMap(),
            breadthByUniverse = mapOf(MarketUniverse.NIFTY_50 to bullBreadth(nowMs)),
            niftyDerivatives = liveBullDerivatives(spot, nowMs),
            bankNiftyDerivatives = null,
            nowEpochMs = nowMs,
            timeframe = ChartTimeframe.M5,
            intradayBarsBySymbol = mapOf("^NSEI" to bullBars)
        )
        assertEquals(DataStatus.DELAYED, delayedTips.first().dataStatus)
        assertEquals(IntradayTipAction.WAIT, delayedTips.first().action)
    }
}
