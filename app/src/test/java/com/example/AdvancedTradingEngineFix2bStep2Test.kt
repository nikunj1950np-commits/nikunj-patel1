package com.example

import com.example.domain.engine.AdvancedTradingEngine
import com.example.domain.engine.OhlcvBar
import com.example.domain.engine.TechnicalIndicatorEngine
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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class AdvancedTradingEngineFix2bStep2Test {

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
        price: Double,
        nowMs: Long,
        previousClose: Double = price * 0.992,
        dayLow: Double = price * 0.985,
        dayHigh: Double = price * 1.002,
        changePct: Double = 0.85
    ) = IndexQuote(
        symbol = "^NSEI",
        nameEn = "NIFTY 50",
        nameHi = "निफ्टी 50",
        price = price,
        change = price - previousClose,
        changePercent = changePct,
        previousClose = previousClose,
        dayHigh = dayHigh,
        dayLow = dayLow,
        dataStatus = DataStatus.LIVE,
        source = "Upstox V3",
        lastUpdatedEpochMs = nowMs
    )

    private fun liveStockQuote(
        symbol: String = "RELIANCE.NS",
        price: Double,
        nowMs: Long,
        previousClose: Double = price * 0.985,
        changePct: Double = 1.45,
        technicals: StockTechnicals = StockTechnicals(
            vwap = price * 0.98,
            ema9 = price * 0.99,
            ema21 = price * 0.975,
            rsi14 = 66.0,
            macdLine = 10.0,
            macdSignal = 5.0,
            macdHistogram = 5.0,
            relativeVolume = 1.8,
            isEma921BullishCross = true
        )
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
        technicals = technicals,
        dataStatus = DataStatus.LIVE,
        source = "Upstox V3",
        lastUpdatedEpochMs = nowMs
    )

    private fun liveBullDerivatives(spot: Double, nowMs: Long): DerivativesChainSnapshot {
        val strike = kotlin.math.round(spot / 50.0) * 50.0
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
        val strike = kotlin.math.round(spot / 50.0) * 50.0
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

    /**
     * Builds valid 2-session bars ending cleanly closed at or before nowMs.
     * Supports 1m (sessionCount >= 35), 3m (>= 35), 5m (>= 20), 10m (>= 15), 15m (>= 12), total >= 35+
     */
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

        // Session bars with 3 clear swing waves in chosen direction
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

    private fun assertBlockedTipConsistent(tip: IntradayTipSignal) {
        assertTrue(
            "Blocked tip must be WAIT or NO_TRADE, got ${tip.action}",
            tip.action == IntradayTipAction.WAIT || tip.action == IntradayTipAction.NO_TRADE
        )
        assertEquals(SignalStrengthTier.WEAK, tip.strengthTier)
        assertTrue("Blocked strengthScore should be < 50, was ${tip.strengthScore}", tip.strengthScore < 50)
        assertNull("Blocked tip must clear entryZoneLow", tip.entryZoneLow)
        assertNull("Blocked tip must clear entryZoneHigh", tip.entryZoneHigh)
        assertNull("Blocked tip must clear stopLoss", tip.stopLoss)
        assertNull("Blocked tip must clear target1", tip.target1)
        assertNull("Blocked tip must clear target2", tip.target2)
        assertNull("Blocked tip must clear target3", tip.target3)
        assertNull("Blocked tip must clear recommendedStrike", tip.recommendedStrike)
        assertNull("Blocked tip must clear optionType", tip.optionType)
        assertNull("Blocked tip must clear optionPremium", tip.optionPremium)
        assertTrue("Blocked tip must have empty confirmations", tip.confirmationIndicators.isEmpty())
        assertTrue("Blocked tip must explain conflict reason", tip.conflictingIndicators.isNotEmpty())
        assertFalse(
            "Blocked tip trendSummary must not claim Strong Bullish/Bearish: ${tip.trendSummary}",
            tip.trendSummary.startsWith("Strong Bullish") || tip.trendSummary.startsWith("Strong Bearish")
        )
    }

    // =========================================================================
    // A. TIMEFRAME MAPPING & UNSUPPORTED TIMEFRAMES FAIL CLOSED
    // =========================================================================

    @Test
    fun supportedIntradayTimeframes_succeedWhenAllGatesAlign() {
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
            val niftyTip = tips.first { it.symbol == "^NSEI" }
            assertEquals("Expected BULLISH_INDEX_BIAS on ${tf.label}", IntradayTipAction.BULLISH_INDEX_BIAS, niftyTip.action)
            assertNull(tips.firstOrNull { it.symbol == "RELIANCE.NS" })
            assertEquals(tf.label, niftyTip.timeframe)
        }
    }

    @Test
    fun unsupportedTimeframes_30m_1h_4h_1D_neverDefaultTo15m_andFailClosed() {
        val unsupported = listOf(
            ChartTimeframe.M30 to 30,
            ChartTimeframe.H1 to 60,
            ChartTimeframe.H4 to 240,
            ChartTimeframe.D1 to 1440
        )
        val nowMs = istEpoch(2026, 6, 10, 15, 0)

        for ((tf, tfMin) in unsupported) {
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
            val niftyTip = tips.first { it.symbol == "^NSEI" }
            assertBlockedTipConsistent(niftyTip)
            assertNull(tips.firstOrNull { it.symbol == "RELIANCE.NS" })
            assertEquals(tf.label, niftyTip.timeframe)
            assertTrue(
                "Unsupported timeframe ${tf.label} must report UNSUPPORTED_STRUCTURE_TIMEFRAME, was ${niftyTip.validityNote}",
                niftyTip.validityNote.contains("UNSUPPORTED_STRUCTURE_TIMEFRAME", ignoreCase = true)
            )
        }

        // Passing 15m bars under M30 must fail with WRONG_TIMEFRAME (never silently treated as 15m)
        val (valid15mBars, t15Ms) = buildTwoSessionTrendBars(tfMinutes = 15, bullish = true, startPrice = 24200.0)
        val spot15 = valid15mBars.last().close * 1.003
        val mismatchTips = AdvancedTradingEngine.generateIntradayTips(
            indices = mapOf("^NSEI" to liveNiftyQuote(spot15, t15Ms)),
            indexDailyBars = emptyMap(),
            stockQuotes = emptyMap(),
            breadthByUniverse = mapOf(MarketUniverse.NIFTY_50 to bullBreadth(t15Ms)),
            niftyDerivatives = liveBullDerivatives(spot15, t15Ms),
            bankNiftyDerivatives = null,
            nowEpochMs = t15Ms,
            timeframe = ChartTimeframe.M30,
            intradayBarsBySymbol = mapOf("^NSEI" to valid15mBars)
        )
        assertBlockedTipConsistent(mismatchTips.first())
        assertTrue(mismatchTips.first().validityNote.contains("WRONG_TIMEFRAME", ignoreCase = true))
    }

    // =========================================================================
    // B. STOCK PIPELINE PARITY (NO 15-BAR SHORTCUT, NO DAILY/PRECOMPUTED FALLBACK)
    // =========================================================================

    @Test
    fun stockPipeline_rejects15BarShortcut_andEmptyBarsWithPrecomputedTechnicals() {
        val (fullBars, nowMs) = buildTwoSessionTrendBars(tfMinutes = 15, bullish = true, startPrice = 2900.0)
        val short15Bars = fullBars.takeLast(15)
        val spot = fullBars.last().close * 1.004

        val bullStock = liveStockQuote("RELIANCE.NS", price = spot, nowMs = nowMs)

        // Case 1: Only 15 M15 bars (would pass old >=15 shortcut, must now fail closed on Fix 2A 35-bar warmup)
        val shortTips = AdvancedTradingEngine.generateIntradayTips(
            indices = emptyMap(),
            indexDailyBars = emptyMap(),
            stockQuotes = mapOf("RELIANCE.NS" to bullStock),
            breadthByUniverse = emptyMap(),
            niftyDerivatives = null,
            bankNiftyDerivatives = null,
            nowEpochMs = nowMs,
            timeframe = ChartTimeframe.M15,
            intradayBarsBySymbol = mapOf("RELIANCE.NS" to short15Bars)
        )
        assertTrue("Out-of-scope stock tips must be omitted when FeatureFlags.intradayTipsStockActionsEnabled is false", shortTips.isEmpty())

        // Case 2: Empty intraday bars even though StockTechnicals is populated
        val missingTips = AdvancedTradingEngine.generateIntradayTips(
            indices = emptyMap(),
            indexDailyBars = emptyMap(),
            stockQuotes = mapOf("RELIANCE.NS" to bullStock),
            breadthByUniverse = emptyMap(),
            niftyDerivatives = null,
            bankNiftyDerivatives = null,
            nowEpochMs = nowMs,
            timeframe = ChartTimeframe.M15,
            intradayBarsBySymbol = emptyMap()
        )
        assertTrue("Out-of-scope stock tips must be omitted when FeatureFlags.intradayTipsStockActionsEnabled is false", missingTips.isEmpty())

        // Option (a): directly verify pure validation + stock-tip guardrail logic with FeatureFlags OFF
        val tfMin = AdvancedTradingEngine.resolveTimeframeMinutes(ChartTimeframe.M15)
        val shortValidation = AdvancedTradingEngine.validateBarsForTimeframe(
            short15Bars, tfMin, ChartTimeframe.M15.label, nowMs
        )
        assertFalse(shortValidation.isValid)
        assertEquals("INSUFFICIENT_CONFIRMED_BARS", shortValidation.failureCode)
        val shortDirectTip = AdvancedTradingEngine.evaluateStockTip(
            stock = bullStock,
            marketBreadth = null,
            nowEpochMs = nowMs,
            confirmedBars = shortValidation.confirmedBars,
            timeframeLabel = ChartTimeframe.M15.label,
            timeframeMinutes = tfMin,
            barValidation = shortValidation
        )
        assertBlockedTipConsistent(shortDirectTip)
        assertTrue(shortDirectTip.conflictingIndicators.any { it.contains("INSUFFICIENT_CONFIRMED_BARS") })

        val missingValidation = AdvancedTradingEngine.validateBarsForTimeframe(
            emptyList(), tfMin, ChartTimeframe.M15.label, nowMs
        )
        assertFalse(missingValidation.isValid)
        assertEquals("INTRADAY_BARS_MISSING", missingValidation.failureCode)
        val missingDirectTip = AdvancedTradingEngine.evaluateStockTip(
            stock = bullStock,
            marketBreadth = null,
            nowEpochMs = nowMs,
            confirmedBars = missingValidation.confirmedBars,
            timeframeLabel = ChartTimeframe.M15.label,
            timeframeMinutes = tfMin,
            barValidation = missingValidation
        )
        assertBlockedTipConsistent(missingDirectTip)
        assertEquals(IntradayTipAction.NO_TRADE, missingDirectTip.action)
        assertTrue(missingDirectTip.conflictingIndicators.any { it.contains("INTRADAY_BARS_MISSING") })
    }

    @Test
    fun stockAndIndex_rejectFutureCandles_staleCandles_corruptOhlc_andWrongInterval() {
        val (fullBars, nowMs) = buildTwoSessionTrendBars(tfMinutes = 5, bullish = true, startPrice = 2500.0)
        val spot = fullBars.last().close * 1.003

        // 1. Stale last closed candle (> 15m old while exchange is open)
        val staleNowMs = nowMs + 25L * 60_000L
        val staleTips = AdvancedTradingEngine.generateIntradayTips(
            indices = mapOf("^NSEI" to liveNiftyQuote(spot, staleNowMs)),
            indexDailyBars = emptyMap(),
            stockQuotes = mapOf("RELIANCE.NS" to liveStockQuote("RELIANCE.NS", spot, staleNowMs)),
            breadthByUniverse = emptyMap(),
            niftyDerivatives = liveBullDerivatives(spot, staleNowMs),
            bankNiftyDerivatives = null,
            nowEpochMs = staleNowMs,
            timeframe = ChartTimeframe.M5,
            intradayBarsBySymbol = mapOf("^NSEI" to fullBars, "RELIANCE.NS" to fullBars)
        )
        staleTips.forEach { assertBlockedTipConsistent(it) }

        // 2. Corrupt OHLC bar
        val corruptBars = fullBars.toMutableList().apply {
            val bad = last()
            set(lastIndex, bad.copy(high = bad.low - 10.0))
        }
        val corruptTips = AdvancedTradingEngine.generateIntradayTips(
            indices = emptyMap(),
            indexDailyBars = emptyMap(),
            stockQuotes = mapOf("RELIANCE.NS" to liveStockQuote("RELIANCE.NS", spot, nowMs)),
            breadthByUniverse = emptyMap(),
            niftyDerivatives = null,
            bankNiftyDerivatives = null,
            nowEpochMs = nowMs,
            timeframe = ChartTimeframe.M5,
            intradayBarsBySymbol = mapOf("RELIANCE.NS" to corruptBars)
        )
        assertTrue("Out-of-scope stock tips must be omitted when FeatureFlags.intradayTipsStockActionsEnabled is false", corruptTips.isEmpty())

        // 3. Passing 5m bars under ChartTimeframe.M15 -> omitted when scope-frozen
        val wrongTfTips = AdvancedTradingEngine.generateIntradayTips(
            indices = emptyMap(),
            indexDailyBars = emptyMap(),
            stockQuotes = mapOf("RELIANCE.NS" to liveStockQuote("RELIANCE.NS", spot, nowMs)),
            breadthByUniverse = emptyMap(),
            niftyDerivatives = null,
            bankNiftyDerivatives = null,
            nowEpochMs = nowMs,
            timeframe = ChartTimeframe.M15,
            intradayBarsBySymbol = mapOf("RELIANCE.NS" to fullBars)
        )
        assertTrue(wrongTfTips.isEmpty())

        // 4. All bars are forming/future relative to earlier nowMs -> omitted when scope-frozen
        val earlyNowMs = (fullBars.first().timestampSec * 1000L) + 60_000L
        val formingTips = AdvancedTradingEngine.generateIntradayTips(
            indices = emptyMap(),
            indexDailyBars = emptyMap(),
            stockQuotes = mapOf("RELIANCE.NS" to liveStockQuote("RELIANCE.NS", spot, earlyNowMs)),
            breadthByUniverse = emptyMap(),
            niftyDerivatives = null,
            bankNiftyDerivatives = null,
            nowEpochMs = earlyNowMs,
            timeframe = ChartTimeframe.M5,
            intradayBarsBySymbol = mapOf("RELIANCE.NS" to fullBars)
        )
        assertTrue(formingTips.isEmpty())

        // Option (a): directly verify pure validation + stock-tip guardrail logic with FeatureFlags OFF
        val m5Min = AdvancedTradingEngine.resolveTimeframeMinutes(ChartTimeframe.M5)
        val corruptValidation = AdvancedTradingEngine.validateBarsForTimeframe(
            corruptBars, m5Min, ChartTimeframe.M5.label, nowMs
        )
        assertFalse(corruptValidation.isValid)
        assertEquals("INVALID_OHLC_DATA", corruptValidation.failureCode)
        val corruptDirectTip = AdvancedTradingEngine.evaluateStockTip(
            stock = liveStockQuote("RELIANCE.NS", spot, nowMs),
            marketBreadth = null,
            nowEpochMs = nowMs,
            confirmedBars = corruptValidation.confirmedBars,
            timeframeLabel = ChartTimeframe.M5.label,
            timeframeMinutes = m5Min,
            barValidation = corruptValidation
        )
        assertBlockedTipConsistent(corruptDirectTip)
        assertEquals(IntradayTipAction.NO_TRADE, corruptDirectTip.action)
        assertTrue(corruptDirectTip.conflictingIndicators.any { it.contains("INVALID_OHLC_DATA") })

        val m15Min = AdvancedTradingEngine.resolveTimeframeMinutes(ChartTimeframe.M15)
        val wrongTfValidation = AdvancedTradingEngine.validateBarsForTimeframe(
            fullBars, m15Min, ChartTimeframe.M15.label, nowMs
        )
        assertFalse(wrongTfValidation.isValid)
        assertEquals("WRONG_TIMEFRAME", wrongTfValidation.failureCode)
        val wrongTfDirectTip = AdvancedTradingEngine.evaluateStockTip(
            stock = liveStockQuote("RELIANCE.NS", spot, nowMs),
            marketBreadth = null,
            nowEpochMs = nowMs,
            confirmedBars = wrongTfValidation.confirmedBars,
            timeframeLabel = ChartTimeframe.M15.label,
            timeframeMinutes = m15Min,
            barValidation = wrongTfValidation
        )
        assertBlockedTipConsistent(wrongTfDirectTip)
        assertTrue(wrongTfDirectTip.conflictingIndicators.any { it.contains("WRONG_TIMEFRAME") })

        val formingValidation = AdvancedTradingEngine.validateBarsForTimeframe(
            fullBars, m5Min, ChartTimeframe.M5.label, earlyNowMs
        )
        assertFalse(formingValidation.isValid)
        assertTrue(formingValidation.confirmedBars.isEmpty())
        val formingDirectTip = AdvancedTradingEngine.evaluateStockTip(
            stock = liveStockQuote("RELIANCE.NS", spot, earlyNowMs),
            marketBreadth = null,
            nowEpochMs = earlyNowMs,
            confirmedBars = formingValidation.confirmedBars,
            timeframeLabel = ChartTimeframe.M5.label,
            timeframeMinutes = m5Min,
            barValidation = formingValidation
        )
        assertBlockedTipConsistent(formingDirectTip)
        assertTrue(
            "Expected forming/no-closed-bar failure code, got: ${formingValidation.failureCode}",
            formingValidation.failureCode == "FORMING_CANDLE_EXCLUDED" ||
                formingValidation.failureCode == "INSUFFICIENT_CONFIRMED_BARS" ||
                formingValidation.failureCode == "NO_CLOSED_BARS" ||
                formingValidation.failureCode == "INTRADAY_BARS_MISSING"
        )
    }

    // =========================================================================
    // C. STRICT GENUINE VWAP POLICY
    // =========================================================================

    @Test
    fun zeroVolumeCashIndexAndZeroVolumeEquity_showVwapUnavailable_andBlockDirectionalSignals() {
        val (zeroVolBars, nowMs) = buildTwoSessionTrendBars(
            tfMinutes = 5,
            bullish = true,
            startPrice = 24200.0,
            volume = 0L
        )
        val spot = zeroVolBars.last().close * 1.004

        val tips = AdvancedTradingEngine.generateIntradayTips(
            indices = mapOf("^NSEI" to liveNiftyQuote(spot, nowMs)),
            indexDailyBars = emptyMap(),
            stockQuotes = mapOf("RELIANCE.NS" to liveStockQuote("RELIANCE.NS", spot, nowMs)),
            breadthByUniverse = mapOf(MarketUniverse.NIFTY_50 to bullBreadth(nowMs)),
            niftyDerivatives = liveBullDerivatives(spot, nowMs),
            bankNiftyDerivatives = null,
            nowEpochMs = nowMs,
            timeframe = ChartTimeframe.M5,
            intradayBarsBySymbol = mapOf("^NSEI" to zeroVolBars, "RELIANCE.NS" to zeroVolBars)
        )

        val niftyTip = tips.first { it.symbol == "^NSEI" }
        assertBlockedTipConsistent(niftyTip)
        assertNull(tips.firstOrNull { it.symbol == "RELIANCE.NS" })
        assertTrue("Expected VWAP UNAVAILABLE in index snapshot", niftyTip.indicatorSnapshotSummary.contains("VWAP UNAVAILABLE"))
        assertTrue(niftyTip.conflictingIndicators.any { it.contains("VWAP UNAVAILABLE") })

        // Option (a): directly verify zero-volume equity VWAP UNAVAILABLE guardrail with FeatureFlags OFF
        val m5Min = AdvancedTradingEngine.resolveTimeframeMinutes(ChartTimeframe.M5)
        val zeroVolValidation = AdvancedTradingEngine.validateBarsForTimeframe(
            zeroVolBars, m5Min, ChartTimeframe.M5.label, nowMs
        )
        val stockZeroVolTip = AdvancedTradingEngine.evaluateStockTip(
            stock = liveStockQuote("RELIANCE.NS", spot, nowMs),
            marketBreadth = bullBreadth(nowMs),
            nowEpochMs = nowMs,
            confirmedBars = zeroVolValidation.confirmedBars,
            timeframeLabel = ChartTimeframe.M5.label,
            timeframeMinutes = m5Min,
            barValidation = zeroVolValidation
        )
        assertBlockedTipConsistent(stockZeroVolTip)
        assertTrue("Expected VWAP UNAVAILABLE in equity snapshot", stockZeroVolTip.indicatorSnapshotSummary.contains("VWAP UNAVAILABLE"))
        assertTrue(stockZeroVolTip.conflictingIndicators.any { it.contains("VWAP UNAVAILABLE") })
    }

    @Test
    fun priorSessionPositiveVolumeOnly_doesNotLeakIntoCurrentSessionVwap() {
        val (rawBars, nowMs) = buildTwoSessionTrendBars(tfMinutes = 5, bullish = true, startPrice = 24200.0, volume = 300_000L)
        val sessionOpenSec = istEpoch(2026, 6, 10, 9, 15) / 1000L
        val priorVolOnlyBars = rawBars.map { bar ->
            if (bar.timestampSec >= sessionOpenSec) bar.copy(volume = 0L) else bar
        }
        val spot = priorVolOnlyBars.last().close * 1.004

        val tips = AdvancedTradingEngine.generateIntradayTips(
            indices = mapOf("^NSEI" to liveNiftyQuote(spot, nowMs)),
            indexDailyBars = emptyMap(),
            stockQuotes = emptyMap(),
            breadthByUniverse = mapOf(MarketUniverse.NIFTY_50 to bullBreadth(nowMs)),
            niftyDerivatives = liveBullDerivatives(spot, nowMs),
            bankNiftyDerivatives = null,
            nowEpochMs = nowMs,
            timeframe = ChartTimeframe.M5,
            intradayBarsBySymbol = mapOf("^NSEI" to priorVolOnlyBars)
        )
        val tip = tips.first()
        assertBlockedTipConsistent(tip)
        assertTrue(tip.indicatorSnapshotSummary.contains("VWAP UNAVAILABLE"))
    }

    // =========================================================================
    // D. MARKET STRUCTURE GATES (LH/LL, HH/HL, MIXED, EARLY SESSION, HOLIDAY)
    // =========================================================================

    @Test
    fun lowerHighLowerLow_blocksBullishSetup_andAllowsValidBearishSetup() {
        val (bearBars, nowMs) = buildTwoSessionTrendBars(tfMinutes = 5, bullish = false, startPrice = 24800.0)
        val spot = bearBars.last().close * 0.996

        val tips = AdvancedTradingEngine.generateIntradayTips(
            indices = mapOf(
                "^NSEI" to liveNiftyQuote(
                    price = spot,
                    nowMs = nowMs,
                    previousClose = bearBars.first().open * 1.008,
                    dayLow = spot * 0.999,
                    dayHigh = bearBars.first().open * 1.01,
                    changePct = -0.95
                )
            ),
            indexDailyBars = emptyMap(),
            stockQuotes = mapOf(
                "RELIANCE.NS" to liveStockQuote(
                    symbol = "RELIANCE.NS",
                    price = spot,
                    nowMs = nowMs,
                    previousClose = spot * 1.015,
                    changePct = -1.45
                )
            ),
            breadthByUniverse = mapOf(MarketUniverse.NIFTY_50 to bearBreadth(nowMs)),
            niftyDerivatives = liveBearDerivatives(spot, nowMs),
            bankNiftyDerivatives = null,
            nowEpochMs = nowMs,
            timeframe = ChartTimeframe.M5,
            intradayBarsBySymbol = mapOf("^NSEI" to bearBars, "RELIANCE.NS" to bearBars)
        )

        val niftyTip = tips.first { it.symbol == "^NSEI" }
        assertEquals(IntradayTipAction.BEARISH_INDEX_BIAS, niftyTip.action)
        assertNull(tips.firstOrNull { it.symbol == "RELIANCE.NS" })
    }

    @Test
    fun earlySessionInsufficientStructureBars_blocksWithExactSessionBarCountReason() {
        // Only 6 current-session 5m bars (09:15..09:40, now = 09:45 IST) + 34 prior-session bars = 40 total (>=35 Fix 2A, <20 Step 1 5m structure!)
        val nowMs = istEpoch(2026, 6, 10, 9, 45)
        val priorEndSec = istEpoch(2026, 6, 9, 15, 30) / 1000L - 300L
        val sessionStartSec = istEpoch(2026, 6, 10, 9, 15) / 1000L

        var price = 24100.0
        val bars = mutableListOf<OhlcvBar>()
        for (i in 0 until 34) {
            val open = price
            val close = open * 1.001
            price = close
            bars += OhlcvBar(priorEndSec - (33 - i) * 300L, open, close + 4.0, open - 4.0, close, 300_000L)
        }
        for (i in 0 until 6) {
            val open = price
            val close = open * 1.0018
            price = close
            bars += OhlcvBar(sessionStartSec + i * 300L, open, close + 5.0, open - 4.0, close, 400_000L)
        }
        val spot = bars.last().close * 1.003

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

        for (tip in tips) {
            assertBlockedTipConsistent(tip)
            assertTrue(
                "Expected 6/20 session bar ratio in reason: ${tip.validityNote}",
                tip.validityNote.contains("6/20")
            )
        }
    }

    @Test
    fun weekendAndHolidayTimestamps_failClosedWithoutPriorSessionSubstitution() {
        val (bars, _) = buildTwoSessionTrendBars(tfMinutes = 5, bullish = true, startPrice = 24200.0)
        // Republic Day 2026-01-26 11:00 IST -> Holiday
        val holidayMs = istEpoch(2026, 1, 26, 11, 0)
        val spot = bars.last().close * 1.002

        val tips = AdvancedTradingEngine.generateIntradayTips(
            indices = mapOf("^NSEI" to liveNiftyQuote(spot, holidayMs)),
            indexDailyBars = emptyMap(),
            stockQuotes = mapOf("RELIANCE.NS" to liveStockQuote("RELIANCE.NS", spot, holidayMs)),
            breadthByUniverse = mapOf(MarketUniverse.NIFTY_50 to bullBreadth(holidayMs)),
            niftyDerivatives = liveBullDerivatives(spot, holidayMs),
            bankNiftyDerivatives = null,
            nowEpochMs = holidayMs,
            timeframe = ChartTimeframe.M5,
            intradayBarsBySymbol = mapOf("^NSEI" to bars, "RELIANCE.NS" to bars)
        )
        tips.forEach { assertBlockedTipConsistent(it) }
    }

    // =========================================================================
    // E. MACD ZERO-LINE & INTEGRITY GATES
    // =========================================================================

    @Test
    fun macdBelowZeroRecovery_doesNotClaimConfirmedBullishMacd() {
        // Sharp selloff in prior session drives MACD deeply negative; current session forms HH/HL bounce while MACD line stays < 0 (even with hist > 0)
        val priorStartSec = istEpoch(2026, 6, 9, 13, 40) / 1000L // 22 bars: 13:40..15:25
        val sessionStartSec = istEpoch(2026, 6, 10, 9, 15) / 1000L // 22 bars: 09:15..11:00
        val nowMs = istEpoch(2026, 6, 10, 11, 5)

        var price = 2500.0
        val bars = mutableListOf<OhlcvBar>()
        for (i in 0 until 22) {
            val pct = if (i < 16) -0.0085 else -0.0020 // Sharp prior drop
            val open = price
            val close = open * (1.0 + pct)
            price = close
            bars += OhlcvBar(priorStartSec + i * 300L, open, maxOf(open, close) + 2.0, minOf(open, close) - 2.0, close, 250_000L)
        }
        val recoveryMoves = listOf(
            0.0025, 0.0025, 0.0025, -0.0012, -0.0010, // SH1, SL1
            0.0028, 0.0028, 0.0025, -0.0012, -0.0010, // SH2, SL2
            0.0028, 0.0028, -0.0010,
            0.0025, 0.0025, 0.0025, -0.0008,
            0.0025, 0.0028, 0.0030, 0.0032, 0.0035
        )
        for (i in recoveryMoves.indices) {
            val open = price
            val close = open * (1.0 + recoveryMoves[i])
            price = close
            bars += OhlcvBar(sessionStartSec + i * 300L, open, maxOf(open, close) + 2.0, minOf(open, close) - 2.0, close, 400_000L)
        }

        val closes = bars.map { it.close }
        val macdSeries = TechnicalIndicatorEngine.calculateMacdSeries(closes)
        val lastMacd = macdSeries.macdLine.last()
        val lastHist = macdSeries.histogram.last()
        // Sanity-verify our fixture actually creates below-zero bullish recovery (macd <= 0 && hist > 0)
        assertTrue("Fixture macd ($lastMacd) should be <= 0", lastMacd <= 0.0)
        assertTrue("Fixture hist ($lastHist) should be > 0", lastHist > 0.0)

        val spot = bars.last().close * 1.003
        val tips = AdvancedTradingEngine.generateIntradayTips(
            indices = mapOf("^NSEI" to liveNiftyQuote(spot, nowMs)),
            indexDailyBars = emptyMap(),
            stockQuotes = mapOf("RELIANCE.NS" to liveStockQuote("RELIANCE.NS", spot, nowMs)),
            breadthByUniverse = emptyMap(),
            niftyDerivatives = liveBullDerivatives(spot, nowMs),
            bankNiftyDerivatives = null,
            nowEpochMs = nowMs,
            timeframe = ChartTimeframe.M5,
            intradayBarsBySymbol = mapOf("^NSEI" to bars, "RELIANCE.NS" to bars)
        )

        for (tip in tips) {
            assertFalse(
                "Below-zero MACD recovery must NEVER add MACD Bullish confirmation: ${tip.confirmationIndicators}",
                tip.confirmationIndicators.any { it.contains("MACD", ignoreCase = true) }
            )
            assertTrue(
                "Below-zero MACD recovery must log below-zero caution/conflict: ${tip.conflictingIndicators}",
                tip.conflictingIndicators.any { it.contains("below zero", ignoreCase = true) }
            )
        }
    }

    @Test
    fun confirmedBearishMacd_blocksBuyCeAndBuyStock() {
        // Build an uptrend earlier in session/prior session followed by sharp late drop so MACD < 0 && hist < 0 even if spot spikes
        val (bullBars, nowMs) = buildTwoSessionTrendBars(tfMinutes = 5, bullish = false, startPrice = 2500.0)
        val spot = bullBars.first().high // Spot higher than bars, trying to trick BUY_CE/BUY_STOCK
        val tips = AdvancedTradingEngine.generateIntradayTips(
            indices = mapOf("^NSEI" to liveNiftyQuote(spot, nowMs)),
            indexDailyBars = emptyMap(),
            stockQuotes = mapOf("RELIANCE.NS" to liveStockQuote("RELIANCE.NS", spot, nowMs)),
            breadthByUniverse = mapOf(MarketUniverse.NIFTY_50 to bullBreadth(nowMs)),
            niftyDerivatives = liveBullDerivatives(spot, nowMs),
            bankNiftyDerivatives = null,
            nowEpochMs = nowMs,
            timeframe = ChartTimeframe.M5,
            intradayBarsBySymbol = mapOf("^NSEI" to bullBars, "RELIANCE.NS" to bullBars)
        )
        tips.forEach { tip ->
            assertFalse(tip.action == IntradayTipAction.BUY_CE || tip.action == IntradayTipAction.BUY_STOCK)
            assertBlockedTipConsistent(tip)
        }
    }

    // =========================================================================
    // F. VWAP & EMA21 SYNCHRONIZATION (SPOT VS LAST CLOSED CLOSE)
    // =========================================================================

    @Test
    fun liveSpotAboveVwapButLastClosedCloseBelowVwap_blocksBullishEntry() {
        val (bullBars, nowMs) = buildTwoSessionTrendBars(tfMinutes = 5, bullish = true, startPrice = 2400.0)
        // Compute actual session VWAP of bullBars, then replace final closed bar with a close below session VWAP while keeping HH/HL intact
        val sessionOpenSec = istEpoch(2026, 6, 10, 9, 15) / 1000L
        val sessionBars = bullBars.filter { it.timestampSec >= sessionOpenSec }
        val vwap = TechnicalIndicatorEngine.calculateVwap(sessionBars)!!

        val tweaked = bullBars.toMutableList().apply {
            val last = last()
            val closeBelowVwap = vwap * 0.996
            set(lastIndex, last.copy(open = closeBelowVwap + 1.0, high = closeBelowVwap + 2.0, low = closeBelowVwap - 2.0, close = closeBelowVwap))
        }
        // Live spot tries to spike back above VWAP & EMA21, but confirmed closed bar is below VWAP
        val liveSpot = bullBars.last().close * 1.005

        val tips = AdvancedTradingEngine.generateIntradayTips(
            indices = mapOf("^NSEI" to liveNiftyQuote(liveSpot, nowMs)),
            indexDailyBars = emptyMap(),
            stockQuotes = mapOf("RELIANCE.NS" to liveStockQuote("RELIANCE.NS", liveSpot, nowMs)),
            breadthByUniverse = mapOf(MarketUniverse.NIFTY_50 to bullBreadth(nowMs)),
            niftyDerivatives = liveBullDerivatives(liveSpot, nowMs),
            bankNiftyDerivatives = null,
            nowEpochMs = nowMs,
            timeframe = ChartTimeframe.M5,
            intradayBarsBySymbol = mapOf("^NSEI" to tweaked, "RELIANCE.NS" to tweaked)
        )

        for (tip in tips) {
            assertBlockedTipConsistent(tip)
            assertTrue(
                "Unsynchronized last close vs spot/VWAP/EMA21 must be reported: ${tip.conflictingIndicators}",
                tip.conflictingIndicators.any { it.contains("not synchronized", ignoreCase = true) || it.contains("Structure", ignoreCase = true) }
            )
        }
    }

    // =========================================================================
    // G. TOP-5 SCANNING NEVER PROMOTES BLOCKED TIPS AS CONFIRMATION LEADERS
    // =========================================================================

    @Test
    fun top5StockScanner_excludesBlockedInvalidStocksFromConfirmationRankedList() {
        val (bullBars, nowMs) = buildTwoSessionTrendBars(tfMinutes = 5, bullish = true, startPrice = 2400.0)
        val spot = bullBars.last().close * 1.004

        // Create 12 blocked stocks (missing bars, but fake bullish technicals) -> exercises > 10 Top-5 branch
        val stockMap = (1..12).associate { idx ->
            val sym = "STOCK$idx.NS"
            sym to liveStockQuote(sym, spot, nowMs)
        }
        val tips = AdvancedTradingEngine.generateIntradayTips(
            indices = emptyMap(),
            indexDailyBars = emptyMap(),
            stockQuotes = stockMap,
            breadthByUniverse = emptyMap(),
            niftyDerivatives = null,
            bankNiftyDerivatives = null,
            nowEpochMs = nowMs,
            timeframe = ChartTimeframe.M5,
            intradayBarsBySymbol = emptyMap()
        )
        for (tip in tips) {
            assertBlockedTipConsistent(tip)
        }
    }

    @Test
    fun macdAboveZeroBearishRecovery_doesNotClaimConfirmedBearishMacd_andConfirmedBullMacdBlocksBearishEntry() {
        // Prior strong rally pushes MACD > 0; current session forms LH/LL pullback while MACD line stays > 0 with hist < 0
        val priorStartSec = istEpoch(2026, 6, 9, 13, 40) / 1000L
        val sessionStartSec = istEpoch(2026, 6, 10, 9, 15) / 1000L
        val nowMs = istEpoch(2026, 6, 10, 11, 5)

        var price = 2200.0
        val bars = mutableListOf<OhlcvBar>()
        for (i in 0 until 22) {
            val pct = if (i < 16) 0.0085 else 0.0020
            val open = price
            val close = open * (1.0 + pct)
            price = close
            bars += OhlcvBar(priorStartSec + i * 300L, open, maxOf(open, close) + 2.0, minOf(open, close) - 2.0, close, 250_000L)
        }
        val pullMoves = listOf(
            -0.0025, -0.0025, -0.0025, 0.0012, 0.0010,
            -0.0028, -0.0028, -0.0025, 0.0012, 0.0010,
            -0.0028, -0.0028, 0.0010,
            -0.0025, -0.0025, -0.0025, 0.0008,
            -0.0025, -0.0028, -0.0030, -0.0032, -0.0035
        )
        for (i in pullMoves.indices) {
            val open = price
            val close = open * (1.0 + pullMoves[i])
            price = close
            bars += OhlcvBar(sessionStartSec + i * 300L, open, maxOf(open, close) + 2.0, minOf(open, close) - 2.0, close, 400_000L)
        }

        val closes = bars.map { it.close }
        val macdSeries = TechnicalIndicatorEngine.calculateMacdSeries(closes)
        val lastMacd = macdSeries.macdLine.last()
        val lastHist = macdSeries.histogram.last()
        assertTrue("Fixture macd ($lastMacd) should be >= 0", lastMacd >= 0.0)
        assertTrue("Fixture hist ($lastHist) should be < 0", lastHist < 0.0)

        val spot = bars.last().close * 0.997
        val recoveryTips = AdvancedTradingEngine.generateIntradayTips(
            indices = mapOf("^NSEI" to liveNiftyQuote(spot, nowMs, changePct = -0.95)),
            indexDailyBars = emptyMap(),
            stockQuotes = mapOf("RELIANCE.NS" to liveStockQuote("RELIANCE.NS", spot, nowMs, changePct = -1.4)),
            breadthByUniverse = emptyMap(),
            niftyDerivatives = liveBearDerivatives(spot, nowMs),
            bankNiftyDerivatives = null,
            nowEpochMs = nowMs,
            timeframe = ChartTimeframe.M5,
            intradayBarsBySymbol = mapOf("^NSEI" to bars, "RELIANCE.NS" to bars)
        )

        for (tip in recoveryTips) {
            assertFalse(
                "Above-zero bearish recovery must NEVER add MACD Bearish confirmation: ${tip.confirmationIndicators}",
                tip.confirmationIndicators.any { it.contains("MACD", ignoreCase = true) }
            )
            assertTrue(
                "Above-zero bearish recovery must log above-zero caution/conflict: ${tip.conflictingIndicators}",
                tip.conflictingIndicators.any { it.contains("above zero", ignoreCase = true) }
            )
        }

        // Confirmed bullish MACD + HH/HL must block BUY_PE / SELL_STOCK even if quote spot drops sharply
        val (bullBars, bullNowMs) = buildTwoSessionTrendBars(tfMinutes = 5, bullish = true, startPrice = 2400.0)
        val lowSpot = bullBars.first().low
        val blockedBearTips = AdvancedTradingEngine.generateIntradayTips(
            indices = mapOf("^NSEI" to liveNiftyQuote(lowSpot, bullNowMs, changePct = -1.1)),
            indexDailyBars = emptyMap(),
            stockQuotes = mapOf("RELIANCE.NS" to liveStockQuote("RELIANCE.NS", lowSpot, bullNowMs, changePct = -1.5)),
            breadthByUniverse = mapOf(MarketUniverse.NIFTY_50 to bearBreadth(bullNowMs)),
            niftyDerivatives = liveBearDerivatives(lowSpot, bullNowMs),
            bankNiftyDerivatives = null,
            nowEpochMs = bullNowMs,
            timeframe = ChartTimeframe.M5,
            intradayBarsBySymbol = mapOf("^NSEI" to bullBars, "RELIANCE.NS" to bullBars)
        )
        blockedBearTips.forEach { tip ->
            assertFalse(tip.action == IntradayTipAction.BUY_PE || tip.action == IntradayTipAction.SELL_STOCK)
            assertBlockedTipConsistent(tip)
        }
    }

    @Test
    fun liveSpotBelowVwapButLastClosedCloseAboveVwap_blocksBearishEntry() {
        val (bearBars, nowMs) = buildTwoSessionTrendBars(tfMinutes = 5, bullish = false, startPrice = 24800.0)
        val sessionOpenSec = istEpoch(2026, 6, 10, 9, 15) / 1000L
        val sessionBars = bearBars.filter { it.timestampSec >= sessionOpenSec }
        val vwap = TechnicalIndicatorEngine.calculateVwap(sessionBars)!!

        val tweaked = bearBars.toMutableList().apply {
            val last = last()
            val closeAboveVwap = vwap * 1.004
            set(lastIndex, last.copy(open = closeAboveVwap - 1.0, high = closeAboveVwap + 2.0, low = closeAboveVwap - 2.0, close = closeAboveVwap))
        }
        val liveSpot = bearBars.last().close * 0.995

        val tips = AdvancedTradingEngine.generateIntradayTips(
            indices = mapOf("^NSEI" to liveNiftyQuote(liveSpot, nowMs, changePct = -0.95)),
            indexDailyBars = emptyMap(),
            stockQuotes = mapOf("RELIANCE.NS" to liveStockQuote("RELIANCE.NS", liveSpot, nowMs, changePct = -1.4)),
            breadthByUniverse = mapOf(MarketUniverse.NIFTY_50 to bearBreadth(nowMs)),
            niftyDerivatives = liveBearDerivatives(liveSpot, nowMs),
            bankNiftyDerivatives = null,
            nowEpochMs = nowMs,
            timeframe = ChartTimeframe.M5,
            intradayBarsBySymbol = mapOf("^NSEI" to tweaked, "RELIANCE.NS" to tweaked)
        )

        for (tip in tips) {
            assertBlockedTipConsistent(tip)
            assertTrue(
                "Unsynchronized bearish close vs spot/VWAP must be reported: ${tip.conflictingIndicators}",
                tip.conflictingIndicators.any { it.contains("not synchronized", ignoreCase = true) || it.contains("Structure", ignoreCase = true) }
            )
        }
    }
}
