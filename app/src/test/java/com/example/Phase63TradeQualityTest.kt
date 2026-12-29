package com.example

import com.example.domain.engine.NiftyOptionSignalEngine
import com.example.domain.engine.OhlcvBar
import com.example.domain.engine.StockDeepAnalysisEngine
import com.example.domain.engine.StockIntradaySignalEngine
import com.example.domain.engine.TradeQualityClassification
import com.example.domain.engine.TradeQualityScoreEngine
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.DataStatus
import com.example.domain.model.DerivativesChainSnapshot
import com.example.domain.model.OptionBuildupType
import com.example.domain.model.OptionContractCandidate
import com.example.domain.model.TimeframeTrend
import org.junit.Assert.*
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

class Phase63TradeQualityTest {

    // Friday 2026-12-04 11:30:00 IST (NSE Open)
    private val openMarketMs: Long = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("Asia/Kolkata")
    }.parse("2026-12-04 11:30:00")!!.time

    private fun makeBreakoutBars(
        nowMs: Long,
        count: Int = 60,
        intervalSec: Long = 300L,
        startPrice: Double = 1000.0
    ): List<OhlcvBar> {
        var price = startPrice
        val endSec = (nowMs / 1000L) - intervalSec
        return (0 until count).map { i ->
            val pctMove = when {
                i < count - 16 -> if (i % 2 == 0) 0.005 else -0.0049
                i == count - 14 || i == count - 11 || i == count - 8 || i == count - 5 || i == count - 3 -> -0.0055
                i == count - 1 -> 0.012
                else -> 0.0075
            }
            val open = price
            val close = price * (1.0 + pctMove)
            val high = maxOf(open, close) * 1.003
            val low = minOf(open, close) * 0.997
            price = close
            val vol = if (i == count - 1) 2_000_000L else 500_000L
            OhlcvBar(
                timestampSec = endSec - (count - 1 - i) * intervalSec,
                open = open,
                high = high,
                low = low,
                close = close,
                volume = vol
            )
        }
    }

    @Test
    fun testEquityMaximumScoreIsEighty() {
        // Perfect equity inputs: EMA(20) + VWAP(15) + Vol(15) + S/R(15) + Candle(15) = 80 max
        val breakdown = TradeQualityScoreEngine.calculateTradeQualityScore(
            isCeDirection = true,
            primaryTrend15m = TimeframeTrend.BULLISH,
            isEmaAligned = true,
            isVwapAligned = true,
            pcr = null,
            isOiBullishOrBearish = false,
            isVolumeAvailable = true,
            isVolumeAboveAvg = true,
            isAtSupportOrResistance = true,
            isConfirmedClose = true,
            isDataFresh = true,
            dataStatus = DataStatus.LIVE,
            isEquity = true
        )
        assertEquals(80, breakdown.totalScore)
        assertEquals(0, breakdown.oiPcrScore)
        assertTrue(breakdown.isEquity)
    }

    @Test
    fun testMissingOiPcrNeverReceivesPointsForEquity() {
        val breakdown = TradeQualityScoreEngine.calculateTradeQualityScore(
            isCeDirection = true,
            primaryTrend15m = TimeframeTrend.BULLISH,
            isEmaAligned = true,
            isVwapAligned = true,
            pcr = 1.3, // even if PCR provided, equity ignores it
            isOiBullishOrBearish = true,
            isVolumeAvailable = true,
            isVolumeAboveAvg = true,
            isAtSupportOrResistance = true,
            isConfirmedClose = true,
            isDataFresh = true,
            dataStatus = DataStatus.LIVE,
            isEquity = true
        )
        assertEquals(0, breakdown.oiPcrScore)
    }

    @Test
    fun testMissingVolumeNeverReceivesPositivePoints() {
        val breakdown = TradeQualityScoreEngine.calculateTradeQualityScore(
            isCeDirection = true,
            primaryTrend15m = TimeframeTrend.BULLISH,
            isEmaAligned = true,
            isVwapAligned = true,
            pcr = null,
            isOiBullishOrBearish = false,
            isVolumeAvailable = false, // missing volume
            isVolumeAboveAvg = false,
            isAtSupportOrResistance = true,
            isConfirmedClose = true,
            isDataFresh = true,
            dataStatus = DataStatus.LIVE,
            isEquity = true
        )
        assertEquals(0, breakdown.volumeScore)
    }

    @Test
    fun testEquityClassificationThresholds() {
        // Score 64 (Wait)
        val b64 = TradeQualityScoreEngine.classifyScore(64, isEquity = true)
        assertEquals(TradeQualityClassification.AVOID_WAIT, b64)

        // Score 65 (Moderate)
        val b65 = TradeQualityScoreEngine.classifyScore(65, isEquity = true)
        assertEquals(TradeQualityClassification.MODERATE_SETUP, b65)

        // Score 80 (Moderate, never Strong for equities)
        val b80 = TradeQualityScoreEngine.classifyScore(80, isEquity = true)
        assertEquals(TradeQualityClassification.MODERATE_SETUP, b80)
        assertNotEquals(TradeQualityClassification.STRONG_SETUP, b80)
    }

    @Test
    fun testOptionsClassificationThresholds() {
        // Score 64 (Wait)
        val o64 = TradeQualityScoreEngine.classifyScore(64, isEquity = false)
        assertEquals(TradeQualityClassification.AVOID_WAIT, o64)

        // Score 65 (Moderate)
        val o65 = TradeQualityScoreEngine.classifyScore(65, isEquity = false)
        assertEquals(TradeQualityClassification.MODERATE_SETUP, o65)

        // Score 79 (Moderate)
        val o79 = TradeQualityScoreEngine.classifyScore(79, isEquity = false)
        assertEquals(TradeQualityClassification.MODERATE_SETUP, o79)

        // Score 80 (Strong)
        val o80 = TradeQualityScoreEngine.classifyScore(80, isEquity = false)
        assertEquals(TradeQualityClassification.STRONG_SETUP, o80)
    }

    @Test
    fun testStaleOrMissingDataCannotCreateActionableSignals() {
        val breakdown = TradeQualityScoreEngine.calculateTradeQualityScore(
            isCeDirection = true,
            primaryTrend15m = TimeframeTrend.BULLISH,
            isEmaAligned = true,
            isVwapAligned = true,
            pcr = 1.2,
            isOiBullishOrBearish = true,
            isVolumeAvailable = true,
            isVolumeAboveAvg = true,
            isAtSupportOrResistance = true,
            isConfirmedClose = true,
            isDataFresh = false, // Stale / not fresh
            dataStatus = DataStatus.DELAYED,
            isEquity = true
        )
        assertEquals(0, breakdown.totalScore)
        assertEquals(TradeQualityClassification.AVOID_WAIT, breakdown.classification)
    }

    @Test
    fun `BUG03 StockIntradaySignalEngine passes isEquity true and classifies 80 as MODERATE_SETUP never STRONG_SETUP`() {
        val bars5m = makeBreakoutBars(openMarketMs, count = 60, intervalSec = 300L, startPrice = 2000.0)
        val bars15m = makeBreakoutBars(openMarketMs, count = 45, intervalSec = 900L, startPrice = 2000.0)
        val last = bars5m.last()

        val result = StockIntradaySignalEngine.evaluateStockSignal(
            symbol = "RELIANCE.NS",
            shortSymbol = "RELIANCE",
            stockName = "Reliance Industries",
            instrumentKey = "NSE_EQ|INE002A01018",
            timeframe = ChartTimeframe.M5,
            bars = bars5m,
            bars15m = bars15m,
            currentPrice = last.close,
            previousClose = bars5m[bars5m.size - 2].close,
            dayHigh = last.high,
            dayLow = bars5m.minOf { it.low },
            volume = 2_000_000L,
            dataStatus = DataStatus.LIVE,
            source = "Upstox V3 WS",
            dataTimestampEpochMs = openMarketMs - 2_000L,
            isLastCandleClosed = true,
            nowEpochMs = openMarketMs
        )

        assertTrue(result.tradeQualityScore.isEquity)
        assertEquals(0, result.tradeQualityScore.oiPcrScore)
        assertEquals(80, result.tradeQualityScore.totalScore)
        assertEquals(TradeQualityClassification.MODERATE_SETUP, result.tradeQualityScore.classification)
        assertNotEquals(TradeQualityClassification.STRONG_SETUP, result.tradeQualityScore.classification)
        assertTrue(result.tradeQualityScore.riskWarnings.any { it.contains("Equity max score: 80") })
    }

    @Test
    fun `BUG03 StockDeepAnalysisEngine distinguishes equities from indices for TradeQualityScore`() {
        val bars = makeBreakoutBars(openMarketMs, count = 60, intervalSec = 300L, startPrice = 1000.0)
        val last = bars.last()
        val prev = bars[bars.size - 2]

        assertTrue(StockDeepAnalysisEngine.isEquitySymbol("RELIANCE.NS"))
        assertTrue(StockDeepAnalysisEngine.isEquitySymbol("AAPL"))
        assertFalse(StockDeepAnalysisEngine.isEquitySymbol("^NSEI"))
        assertFalse(StockDeepAnalysisEngine.isEquitySymbol("NSE_INDEX|Nifty 50"))
        assertFalse(StockDeepAnalysisEngine.isEquitySymbol("NIFTY 50"))

        val equityAnalysis = StockDeepAnalysisEngine.analyzeStock(
            symbol = "RELIANCE.NS",
            fallbackQuote = null,
            timeframe = ChartTimeframe.M5,
            bars = bars,
            currentPrice = last.close * 1.005,
            previousClose = prev.close,
            dayHigh = last.high * 1.005,
            dayLow = last.low,
            volume = 2_000_000L,
            dataStatus = DataStatus.LIVE,
            source = "UPSTOX V3",
            dataTimestampEpochMs = openMarketMs - 3_000L,
            allNews = emptyList(),
            nowEpochMs = openMarketMs,
            isLastCandleConfirmedClosed = true,
            pcr = 1.35, // Even if passed accidentally, equity must ignore OI/PCR
            isOiBullishOrBearish = true
        )
        val eqScore = equityAnalysis.tradeQualityScore!!
        assertTrue(eqScore.isEquity)
        assertEquals(0, eqScore.oiPcrScore)
        assertTrue(eqScore.totalScore <= 80)
        assertNotEquals(TradeQualityClassification.STRONG_SETUP, eqScore.classification)

        val indexAnalysis = StockDeepAnalysisEngine.analyzeStock(
            symbol = "^NSEI",
            fallbackQuote = null,
            timeframe = ChartTimeframe.M5,
            bars = bars,
            currentPrice = last.close * 1.005,
            previousClose = prev.close,
            dayHigh = last.high * 1.005,
            dayLow = last.low,
            volume = 2_000_000L,
            dataStatus = DataStatus.LIVE,
            source = "UPSTOX V3",
            dataTimestampEpochMs = openMarketMs - 3_000L,
            allNews = emptyList(),
            nowEpochMs = openMarketMs,
            isLastCandleConfirmedClosed = true,
            pcr = 1.35,
            isOiBullishOrBearish = true
        )
        val idxScore = indexAnalysis.tradeQualityScore!!
        assertFalse(idxScore.isEquity)
        assertEquals(20, idxScore.oiPcrScore)
        assertEquals(100, idxScore.totalScore)
        assertEquals(TradeQualityClassification.STRONG_SETUP, idxScore.classification)
    }

    @Test
    fun `BUG03 NiftyOptionSignalEngine uses actual fresh derivatives OI PCR and never hardcodes true`() {
        val bars15m = makeBreakoutBars(openMarketMs, count = 45, intervalSec = 900L, startPrice = 24000.0)
        val bars3m = makeBreakoutBars(openMarketMs, count = 45, intervalSec = 180L, startPrice = 24200.0)
        val cmp = bars3m.last().close

        // 1. No derivatives passed -> oiPcrScore must be 0 (not hardcoded true)
        val noDerivSignal = NiftyOptionSignalEngine.evaluateNiftySignal(
            cmp = cmp,
            bars15m = bars15m,
            bars3m = bars3m,
            dataStatus = DataStatus.LIVE,
            lastUpdatedEpochMs = openMarketMs - 1_000L,
            dataSource = "UPSTOX V3",
            nowEpochMs = openMarketMs,
            isVolumeAvailable = false
        )
        val noDerivScore = noDerivSignal.tradeQualityScore!!
        assertFalse(noDerivScore.isEquity)
        assertEquals(0, noDerivScore.oiPcrScore)

        // 2. Fresh LIVE derivatives (<= 15m) -> scores 20 OI/PCR
        val freshDeriv = DerivativesChainSnapshot(
            indexName = "NIFTY 50",
            futuresOi = 12_000_000L,
            futuresOiChangePct = 4.2,
            pcr = 1.28,
            maxPainStrike = 24500.0,
            highestCallOiStrike = 24700.0,
            highestPutOiStrike = 24400.0,
            callWritingChange = 120_000L,
            putWritingChange = 450_000L,
            dataStatus = DataStatus.LIVE,
            source = "Upstox V3 Live Derivatives",
            lastUpdatedEpochMs = openMarketMs - 30_000L,
            statusNote = "Fresh"
        )
        val liveCeOption = OptionContractCandidate(
            side = "CE", instrumentKey = "NSE_FO|BUG03_CE", tradingLabel = "NIFTY 24500 CE",
            strikePrice = 24500.0, expiryDate = "2026-12-10", moneyness = "ATM",
            ltp = 120.0, prevClose = 100.0, changePct = 20.0,
            oi = 500_000L, prevOi = 450_000L, changeInOi = 50_000L, volume = 1_000_000L,
            iv = 14.0, bid = 119.5, ask = 120.5, bidQty = 750L, askQty = 750L,
            spreadPct = 0.83, buildup = OptionBuildupType.LONG_BUILDUP,
            delta = 0.52, gamma = 0.002, theta = -10.0, vega = 8.0,
            isLiquid = true, liquidityNote = "Liquid",
            entryZoneLow = 119.5, entryZoneHigh = 120.5, stopLoss = 101.2,
            target1 = 155.2, target2 = 168.75, riskRewardRatio = "1:1.8 / 2.5",
            invalidationLevel = "Spot SL",
            underlyingKey = "NSE_INDEX|Nifty 50",
            lotSize = 25,
            tickSize = 0.05,
            exchangeTimestampMs = openMarketMs - 1_000L,
            dataStatus = DataStatus.LIVE,
            isMasterVerified = true
        )
        val freshDerivSignal = NiftyOptionSignalEngine.evaluateNiftySignal(
            cmp = cmp,
            bars15m = bars15m,
            bars3m = bars3m,
            dataStatus = DataStatus.LIVE,
            lastUpdatedEpochMs = openMarketMs - 1_000L,
            dataSource = "UPSTOX V3",
            nowEpochMs = openMarketMs,
            isVolumeAvailable = false,
            derivatives = freshDeriv,
            selectedOptionCandidate = liveCeOption
        )
        assertEquals(DataStatus.LIVE, freshDerivSignal.dataStatus)
        assertEquals(20, freshDerivSignal.tradeQualityScore!!.oiPcrScore)

        // 3. Stale derivatives (> 15 minutes) -> oiPcrScore must fall back to 0
        val staleDeriv = freshDeriv.copy(lastUpdatedEpochMs = openMarketMs - (16 * 60_000L))
        val staleDerivSignal = NiftyOptionSignalEngine.evaluateNiftySignal(
            cmp = cmp,
            bars15m = bars15m,
            bars3m = bars3m,
            dataStatus = DataStatus.LIVE,
            lastUpdatedEpochMs = openMarketMs - 1_000L,
            dataSource = "UPSTOX V3",
            nowEpochMs = openMarketMs,
            isVolumeAvailable = false,
            derivatives = staleDeriv
        )
        assertEquals(0, staleDerivSignal.tradeQualityScore!!.oiPcrScore)

        // 4. Neutral PCR / balanced OI writing -> oiPcrScore must be 0
        val neutralDeriv = freshDeriv.copy(pcr = 1.00, callWritingChange = 200_000L, putWritingChange = 200_000L)
        val neutralDerivSignal = NiftyOptionSignalEngine.evaluateNiftySignal(
            cmp = cmp,
            bars15m = bars15m,
            bars3m = bars3m,
            dataStatus = DataStatus.LIVE,
            lastUpdatedEpochMs = openMarketMs - 1_000L,
            dataSource = "UPSTOX V3",
            nowEpochMs = openMarketMs,
            isVolumeAvailable = false,
            derivatives = neutralDeriv
        )
        assertEquals(0, neutralDerivSignal.tradeQualityScore!!.oiPcrScore)

        // 5. Mismatched symbol (BANK NIFTY) -> oiPcrScore must be 0
        val mismatchedDeriv = freshDeriv.copy(indexName = "BANK NIFTY")
        val mismatchedSignal = NiftyOptionSignalEngine.evaluateNiftySignal(
            cmp = cmp,
            bars15m = bars15m,
            bars3m = bars3m,
            dataStatus = DataStatus.LIVE,
            lastUpdatedEpochMs = openMarketMs - 1_000L,
            dataSource = "UPSTOX V3",
            nowEpochMs = openMarketMs,
            isVolumeAvailable = false,
            derivatives = mismatchedDeriv
        )
        assertEquals(0, mismatchedSignal.tradeQualityScore!!.oiPcrScore)

        // 6. Non-LIVE derivatives (REST_SNAPSHOT, DELAYED, EOD, UNAVAILABLE, STALE) -> oiPcrScore must be 0
        for (badStatus in listOf(
            DataStatus.REST_SNAPSHOT,
            DataStatus.DELAYED,
            DataStatus.EOD,
            DataStatus.UNAVAILABLE,
            DataStatus.STALE
        )) {
            val badDeriv = freshDeriv.copy(dataStatus = badStatus)
            val badSignal = NiftyOptionSignalEngine.evaluateNiftySignal(
                cmp = cmp,
                bars15m = bars15m,
                bars3m = bars3m,
                dataStatus = DataStatus.LIVE,
                lastUpdatedEpochMs = openMarketMs - 1_000L,
                dataSource = "UPSTOX V3",
                nowEpochMs = openMarketMs,
                isVolumeAvailable = false,
                derivatives = badDeriv
            )
            assertEquals("Status $badStatus must yield 0 OI/PCR score", 0, badSignal.tradeQualityScore!!.oiPcrScore)
        }

        // 7. Missing PCR even with writing skew or isOiBullishOrBearish=true -> no artificial signal (0 OI/PCR)
        val missingPcrDeriv = freshDeriv.copy(pcr = null)
        val missingPcrSignal = NiftyOptionSignalEngine.evaluateNiftySignal(
            cmp = cmp,
            bars15m = bars15m,
            bars3m = bars3m,
            dataStatus = DataStatus.LIVE,
            lastUpdatedEpochMs = openMarketMs - 1_000L,
            dataSource = "UPSTOX V3",
            nowEpochMs = openMarketMs,
            isVolumeAvailable = false,
            isOiBullishOrBearish = true,
            derivatives = missingPcrDeriv
        )
        assertEquals(0, missingPcrSignal.tradeQualityScore!!.oiPcrScore)

        // 8. Spot status and derivatives status remain independent and honest
        assertEquals(DataStatus.LIVE, freshDeriv.dataStatus)
        assertEquals(DataStatus.LIVE, freshDerivSignal.dataStatus)
    }

    @Test
    fun `BUG03 NiftyOptionSignalEngine bearish PE setup uses actual bearish PCR and rejects bullish PCR`() {
        fun makeBearBars(count: Int, intervalSec: Long, startPrice: Double): List<OhlcvBar> {
            var price = startPrice
            val endSec = (openMarketMs / 1000L) - intervalSec
            return (0 until count).map { i ->
                val pctMove = when {
                    i < count - 16 -> if (i % 2 == 0) -0.005 else 0.0049
                    i == count - 14 || i == count - 11 || i == count - 8 || i == count - 5 || i == count - 3 -> 0.0055
                    i == count - 1 -> -0.012
                    else -> -0.0075
                }
                val open = price
                val close = price * (1.0 + pctMove)
                val high = maxOf(open, close) * 1.003
                val low = minOf(open, close) * 0.997
                price = close
                OhlcvBar(
                    timestampSec = endSec - (count - 1 - i) * intervalSec,
                    open = open,
                    high = high,
                    low = low,
                    close = close,
                    volume = 0L
                )
            }
        }

        val bars15m = makeBearBars(45, 900L, 25000.0)
        val bars3m = makeBearBars(45, 180L, 24800.0)
        val cmp = bars3m.last().close

        val bearishDeriv = DerivativesChainSnapshot(
            indexName = "NIFTY 50",
            futuresOi = 11_000_000L,
            futuresOiChangePct = 3.5,
            pcr = 0.78,
            maxPainStrike = 24400.0,
            highestCallOiStrike = 24500.0,
            highestPutOiStrike = 24200.0,
            callWritingChange = 520_000L,
            putWritingChange = 90_000L,
            dataStatus = DataStatus.LIVE,
            source = "Upstox V3 Live Derivatives",
            lastUpdatedEpochMs = openMarketMs - 20_000L,
            statusNote = "Fresh"
        )
        val livePeOption = OptionContractCandidate(
            side = "PE", instrumentKey = "NSE_FO|BUG03_PE", tradingLabel = "NIFTY 24400 PE",
            strikePrice = 24400.0, expiryDate = "2026-12-10", moneyness = "ATM",
            ltp = 135.0, prevClose = 115.0, changePct = 17.4,
            oi = 500_000L, prevOi = 450_000L, changeInOi = 50_000L, volume = 1_000_000L,
            iv = 14.5, bid = 134.5, ask = 135.5, bidQty = 750L, askQty = 750L,
            spreadPct = 0.74, buildup = OptionBuildupType.LONG_BUILDUP,
            delta = -0.52, gamma = 0.002, theta = -10.0, vega = 8.0,
            isLiquid = true, liquidityNote = "Liquid",
            entryZoneLow = 134.5, entryZoneHigh = 135.5, stopLoss = 113.8,
            target1 = 174.55, target2 = 189.75, riskRewardRatio = "1:1.8 / 2.5",
            invalidationLevel = "Spot SL",
            underlyingKey = "NSE_INDEX|Nifty 50",
            lotSize = 25,
            tickSize = 0.05,
            exchangeTimestampMs = openMarketMs - 1_000L,
            dataStatus = DataStatus.LIVE,
            isMasterVerified = true
        )
        val bearishSignal = NiftyOptionSignalEngine.evaluateNiftySignal(
            cmp = cmp,
            bars15m = bars15m,
            bars3m = bars3m,
            dataStatus = DataStatus.LIVE,
            lastUpdatedEpochMs = openMarketMs - 1_000L,
            dataSource = "UPSTOX V3",
            nowEpochMs = openMarketMs,
            isVolumeAvailable = false,
            derivatives = bearishDeriv,
            selectedOptionCandidate = livePeOption
        )
        assertEquals(20, bearishSignal.tradeQualityScore!!.oiPcrScore)

        val contradictingBullishDeriv = bearishDeriv.copy(
            pcr = 1.28,
            callWritingChange = 90_000L,
            putWritingChange = 520_000L
        )
        val mismatchedDirSignal = NiftyOptionSignalEngine.evaluateNiftySignal(
            cmp = cmp,
            bars15m = bars15m,
            bars3m = bars3m,
            dataStatus = DataStatus.LIVE,
            lastUpdatedEpochMs = openMarketMs - 1_000L,
            dataSource = "UPSTOX V3",
            nowEpochMs = openMarketMs,
            isVolumeAvailable = false,
            derivatives = contradictingBullishDeriv
        )
        assertEquals(0, mismatchedDirSignal.tradeQualityScore!!.oiPcrScore)
    }
}
