package com.example

import com.example.domain.engine.BacktestValidationEngine
import com.example.domain.engine.IntradaySuiteEngine
import com.example.domain.engine.MarketAnalyticsEngine
import com.example.domain.engine.MarketDecisionEngine
import com.example.domain.engine.NseUniverseRegistry
import com.example.domain.engine.OhlcvBar
import com.example.domain.engine.StockDeepAnalysisEngine
import com.example.domain.model.BreakoutFilterType
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.CommandCenterStatus
import com.example.domain.model.DataStatus
import com.example.domain.model.DerivativesChainSnapshot
import com.example.domain.model.FactorImpact
import com.example.domain.model.FiiDiiFlowData
import com.example.domain.model.IndexListCategory
import com.example.domain.model.IndexQuote
import com.example.domain.model.MacroQuote
import com.example.domain.model.MarketUniverse
import com.example.domain.model.NewsCountry
import com.example.domain.model.NewsSentiment
import com.example.domain.model.OfficialNewsItem
import com.example.domain.model.OptionBuildupType
import com.example.domain.model.OptionDecisionAction
import com.example.domain.model.SmartAlertItem
import com.example.domain.model.SmartAlertRuleType
import com.example.domain.model.StockQuote
import com.example.domain.model.StockRecommendation
import com.example.domain.model.StockTechnicals
import com.example.domain.model.TrackingDimension
import com.example.domain.model.TradeConfirmationStage
import com.example.domain.model.TradingJournalItem
import com.example.domain.model.UnusualOiAlert
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sin

class MasterUpgradeEnginesTest {

    private fun buildBars(count: Int, startPrice: Double, driftPerBar: Double, volBase: Long = 1_000_000L): List<OhlcvBar> {
        var price = startPrice
        return (0 until count).map { i ->
            val wave = sin(i * 0.45) * (startPrice * 0.004)
            val close = (price + driftPerBar + wave).coerceAtLeast(10.0)
            val open = price
            val high = maxOf(open, close) * 1.006
            val low = minOf(open, close) * 0.994
            price = close
            val vol = if (i == count - 1) volBase * 2 else volBase
            OhlcvBar(
                timestampSec = 1_700_000_000L + i * 86_400L,
                open = open,
                high = high,
                low = low,
                close = close,
                volume = vol
            )
        }
    }

    /**
     * Generates a realistic 60-bar consolidation followed by an accelerating breakout (direction = +1)
     * or breakdown (direction = -1) with minor pullbacks so RSI stays in healthy momentum range
     * (60-74 for bull, 26-40 for bear) and MACD histogram is strongly confirming on the final bar.
     */
    private fun buildBreakoutBars(
        startPrice: Double,
        direction: Int = 1,
        volBase: Long = 1_000_000L
    ): List<OhlcvBar> {
        var price = startPrice
        val count = 60
        return (0 until count).map { i ->
            val pctMove = when {
                i < 44 -> if (i % 2 == 0) 0.005 else -0.0049 // realistic base consolidation (RSI ~50)
                i == 46 || i == 49 || i == 52 || i == 55 || i == 57 -> -0.0055 * direction // balanced pullbacks (keeps RSI ~66-72)
                i == count - 1 -> 0.012 * direction // decisive breakout/breakdown bar
                else -> 0.0075 * direction // steady trend thrust
            }
            val open = price
            val close = (price * (1.0 + pctMove)).coerceAtLeast(10.0)
            val high = maxOf(open, close) * 1.003
            val low = minOf(open, close) * 0.997
            price = close
            val vol = if (i == count - 1) volBase * 2 else volBase
            OhlcvBar(
                timestampSec = 1_700_000_000L + i * 86_400L,
                open = open,
                high = high,
                low = low,
                close = close,
                volume = vol
            )
        }
    }

    private fun buildQuotesWithTrend(bullish: Boolean): Map<String, StockQuote> {
        val price = if (bullish) 1020.0 else 980.0
        val change = if (bullish) 20.0 else -20.0
        val pct = if (bullish) 2.0 else -2.0
        return NseUniverseRegistry.allStocks.associate { meta ->
            meta.symbol to StockQuote(
                symbol = meta.symbol,
                shortSymbol = meta.shortSymbol,
                name = meta.name,
                primarySector = meta.primarySector,
                sectors = meta.sectors,
                price = price,
                previousClose = 1000.0,
                change = change,
                changePercent = pct,
                volume = 2_000_000L,
                dayHigh = if (bullish) 1025.0 else 1002.0,
                dayLow = if (bullish) 998.0 else 975.0,
                technicals = StockTechnicals(1000.0, if (bullish) 1012.0 else 988.0, 1002.0, if (bullish) 62.0 else 38.0, if (bullish) 3.0 else -3.0, if (bullish) 1.5 else -1.5, if (bullish) 1.5 else -1.5, 1.8),
                dataStatus = DataStatus.LIVE,
                source = "Test",
                lastUpdatedEpochMs = System.currentTimeMillis()
            )
        }
    }

    @Test
    fun `module 1 produces 15 factors, sums probabilities to 100 and triggers INSUFFICIENT DATA when data missing`() {
        val now = System.currentTimeMillis()

        // Case A: Insufficient data (<4 independent groups)
        val emptySnapshot = MarketDecisionEngine.computeDecisionSnapshot(
            indices = emptyMap(),
            indexDailyBars = emptyMap(),
            macroQuotes = emptyList(),
            fiiDiiFlow = null,
            niftyDerivatives = null,
            bankNiftyDerivatives = null,
            breadthByUniverse = emptyMap(),
            sectorMetrics = emptyList(),
            officialNews = emptyList(),
            nowEpochMs = now
        )
        assertEquals(15, emptySnapshot.factors.size)
        assertTrue(emptySnapshot.isInsufficientData)
        assertEquals(0, emptySnapshot.bullishProbability)
        assertEquals(0, emptySnapshot.bearishProbability)
        assertEquals(0, emptySnapshot.sidewaysProbability)
        assertTrue(emptySnapshot.tradingDecisions.all { it.action == OptionDecisionAction.WAIT })

        // Case B: Full bullish telemetry -> Bullish + Bearish + Sideways == 100%
        val quotes = buildQuotesWithTrend(bullish = true)
        val niftyBars = buildBreakoutBars(22000.0, direction = 1)
        val bankBars = buildBreakoutBars(48000.0, direction = 1)
        val sensexBars = buildBreakoutBars(75000.0, direction = 1)
        val indices = mapOf(
            "^NSEI" to IndexQuote("^NSEI", "Nifty 50", "निफ्टी 50", niftyBars.last().close, 210.0, 0.9, niftyBars.last().close - 210.0, niftyBars.last().high, niftyBars.last().low, DataStatus.LIVE, "Test", now),
            "^NSEBANK" to IndexQuote("^NSEBANK", "Bank Nifty", "बैंक निफ्टी", bankBars.last().close, 420.0, 0.85, bankBars.last().close - 420.0, bankBars.last().high, bankBars.last().low, DataStatus.LIVE, "Test", now),
            "^BSESN" to IndexQuote("^BSESN", "Sensex 30", "सेंसेक्स 30", sensexBars.last().close, 650.0, 0.82, sensexBars.last().close - 650.0, sensexBars.last().high, sensexBars.last().low, DataStatus.LIVE, "Test", now)
        )
        val macros = listOf(
            MacroQuote("NASDAQ", "^IXIC", "Nasdaq", "नैस्डैक", "", 18500.0, 1.4, DataStatus.DELAYED, "Test", now),
            MacroQuote("SP500", "^GSPC", "S&P 500", "S&P 500", "", 5900.0, 1.1, DataStatus.DELAYED, "Test", now),
            MacroQuote("DOW", "^DJI", "Dow", "डाओ", "", 43000.0, 0.9, DataStatus.DELAYED, "Test", now),
            MacroQuote("INDIAVIX", "^INDIAVIX", "India VIX", "VIX", "", 12.8, -5.0, DataStatus.LIVE, "Test", now),
            MacroQuote("USDINR", "USDINR=X", "USD/INR", "USD/INR", "₹", 83.8, -0.35, DataStatus.LIVE, "Test", now),
            MacroQuote("BRENT", "BZ=F", "Brent", "ब्रेंट", "$", 72.0, -1.8, DataStatus.LIVE, "Test", now)
        )
        val fiiDii = FiiDiiFlowData("28-Nov-2026", 12000.0, 9500.0, 2500.0, 11000.0, 9000.0, 2000.0, DataStatus.EOD, "NSE", "OK")
        val deriv = DerivativesChainSnapshot("NIFTY", 1500000L, 4.2, 1.25, 24000.0, 24500.0, 23800.0, 100000L, 450000L, DataStatus.LIVE, "NSE", now, "Live")
        val breadth = MarketUniverse.entries.associateWith { MarketAnalyticsEngine.computeUniverseBreadth(it, quotes, indices) }
        val sectors = MarketAnalyticsEngine.computeSectorScanner(quotes)
        val news = listOf(
            OfficialNewsItem("n1", "India GDP growth beats estimates", "Strong expansion", "PIB", "https://pib.gov.in", true, NewsCountry.INDIA, TrackingDimension.INFLATION_GDP, "10:00", now, "2026-11-28", DataStatus.LIVE, NewsSentiment.POSITIVE)
        )

        val snap = MarketDecisionEngine.computeDecisionSnapshot(
            indices = indices,
            indexDailyBars = mapOf("^NSEI" to niftyBars, "^NSEBANK" to bankBars, "^BSESN" to sensexBars),
            macroQuotes = macros,
            fiiDiiFlow = fiiDii,
            niftyDerivatives = deriv,
            bankNiftyDerivatives = deriv.copy(indexName = "BANKNIFTY"),
            breadthByUniverse = breadth,
            sectorMetrics = sectors,
            officialNews = news,
            nowEpochMs = now
        )

        assertFalse(snap.isInsufficientData)
        assertEquals(15, snap.factors.size)
        assertEquals(100, snap.bullishProbability + snap.bearishProbability + snap.sidewaysProbability)
        assertTrue("Bullish probability should exceed Bearish on bullish telemetry", snap.bullishProbability > snap.bearishProbability)

        // Module 2 check: LIVE strong bullish confluence -> BUY_CE on NIFTY 50
        val niftySig = snap.tradingDecisions.first { it.instrument == "NIFTY 50" }
        assertEquals(OptionDecisionAction.BUY_CE, niftySig.action)
        val spotPrice = requireNotNull(niftySig.spotPrice)
        val stopLoss = requireNotNull(niftySig.stopLoss)
        val target1 = requireNotNull(niftySig.target1)
        assertTrue(stopLoss < spotPrice)
        assertTrue(target1 > spotPrice)

        // Case C: Full bearish LIVE confluence -> BUY_PE on NIFTY 50
        val bearQuotes = buildQuotesWithTrend(bullish = false)
        val bearNiftyBars = buildBreakoutBars(24000.0, direction = -1)
        val bearIndices = mapOf(
            "^NSEI" to IndexQuote("^NSEI", "Nifty 50", "निफ्टी 50", bearNiftyBars.last().close, -240.0, -1.1, bearNiftyBars.last().close + 240.0, bearNiftyBars.last().high, bearNiftyBars.last().low, DataStatus.LIVE, "Test", now)
        )
        val bearMacros = listOf(
            MacroQuote("NASDAQ", "^IXIC", "Nasdaq", "नैस्डैक", "", 17500.0, -1.8, DataStatus.DELAYED, "Test", now),
            MacroQuote("SP500", "^GSPC", "S&P 500", "S&P 500", "", 5700.0, -1.4, DataStatus.DELAYED, "Test", now),
            MacroQuote("DOW", "^DJI", "Dow", "डाओ", "", 41800.0, -1.1, DataStatus.DELAYED, "Test", now),
            MacroQuote("INDIAVIX", "^INDIAVIX", "India VIX", "VIX", "", 19.5, 9.0, DataStatus.LIVE, "Test", now),
            MacroQuote("USDINR", "USDINR=X", "USD/INR", "USD/INR", "₹", 84.9, 0.5, DataStatus.LIVE, "Test", now),
            MacroQuote("BRENT", "BZ=F", "Brent", "ब्रेंट", "$", 84.0, 2.6, DataStatus.LIVE, "Test", now)
        )
        val bearFiiDii = FiiDiiFlowData("28-Nov-2026", 8000.0, 12500.0, -4500.0, 9000.0, 9500.0, -500.0, DataStatus.EOD, "NSE", "OK")
        val bearDeriv = DerivativesChainSnapshot("NIFTY", 1500000L, -3.5, 0.68, 22500.0, 23000.0, 22000.0, 500000L, 90000L, DataStatus.LIVE, "NSE", now, "Live")
        val bearBreadth = MarketUniverse.entries.associateWith { MarketAnalyticsEngine.computeUniverseBreadth(it, bearQuotes, bearIndices) }
        val bearSectors = MarketAnalyticsEngine.computeSectorScanner(bearQuotes)
        val bearSnap = MarketDecisionEngine.computeDecisionSnapshot(
            indices = bearIndices,
            indexDailyBars = mapOf("^NSEI" to bearNiftyBars),
            macroQuotes = bearMacros,
            fiiDiiFlow = bearFiiDii,
            niftyDerivatives = bearDeriv,
            bankNiftyDerivatives = null,
            breadthByUniverse = bearBreadth,
            sectorMetrics = bearSectors,
            officialNews = emptyList(),
            nowEpochMs = now
        )
        assertEquals(100, bearSnap.bullishProbability + bearSnap.bearishProbability + bearSnap.sidewaysProbability)
        assertTrue(bearSnap.bearishProbability > bearSnap.bullishProbability)
        assertEquals(OptionDecisionAction.BUY_PE, bearSnap.tradingDecisions.first { it.instrument == "NIFTY 50" }.action)

        // Delayed data guard: same setup marked DELAYED must force WAIT!
        val delayedIndices = indices.mapValues { (_, q) -> q.copy(dataStatus = DataStatus.DELAYED) }
        val delayedSnap = MarketDecisionEngine.computeDecisionSnapshot(
            indices = delayedIndices,
            indexDailyBars = mapOf("^NSEI" to niftyBars),
            macroQuotes = macros,
            fiiDiiFlow = fiiDii,
            niftyDerivatives = deriv,
            bankNiftyDerivatives = null,
            breadthByUniverse = breadth,
            sectorMetrics = sectors,
            officialNews = news,
            nowEpochMs = now
        )
        assertTrue("Delayed feed must enforce WAIT decision", delayedSnap.tradingDecisions.all { it.action == OptionDecisionAction.WAIT })
    }

    @Test
    fun `module 3 index categories return deduplicated official constituent lists`() {
        assertEquals(50, NseUniverseRegistry.symbolsForIndexCategory(IndexListCategory.NIFTY_50).distinct().size)
        assertEquals(30, NseUniverseRegistry.symbolsForIndexCategory(IndexListCategory.SENSEX_30).distinct().size)
        assertEquals(12, NseUniverseRegistry.symbolsForIndexCategory(IndexListCategory.BANK_NIFTY).distinct().size)
        assertTrue(NseUniverseRegistry.symbolsForIndexCategory(IndexListCategory.NIFTY_NEXT_50).isNotEmpty())
        assertTrue(NseUniverseRegistry.symbolsForIndexCategory(IndexListCategory.NIFTY_MIDCAP_100).isNotEmpty())
        assertTrue(NseUniverseRegistry.symbolsForIndexCategory(IndexListCategory.NIFTY_IT).size >= 6)
    }

    @Test
    fun `module 4 stock deep analysis computes 15-point analysis and explains BUY, SELL and WAIT`() {
        val bullBars = buildBreakoutBars(1000.0, direction = 1, volBase = 500_000L)
        val last = bullBars.last()
        val prev = bullBars[bullBars.size - 2]

        val bullAnalysis = StockDeepAnalysisEngine.analyzeStock(
            symbol = "RELIANCE.NS",
            fallbackQuote = null,
            timeframe = ChartTimeframe.D1,
            bars = bullBars,
            currentPrice = last.close * 1.005,
            previousClose = prev.close,
            dayHigh = last.high * 1.005,
            dayLow = last.low,
            volume = 1_500_000L, // 3x volume breakout
            dataStatus = DataStatus.EOD,
            source = "Yahoo Finance (NSE)",
            dataTimestampEpochMs = System.currentTimeMillis(),
            allNews = emptyList()
        )

        assertNotNull(bullAnalysis.ema9)
        assertNotNull(bullAnalysis.ema21)
        assertNotNull(bullAnalysis.rsi14)
        assertNotNull(bullAnalysis.macdLine)
        assertNotNull(bullAnalysis.vwap)
        assertTrue(bullAnalysis.isVolumeBreakout)
        assertEquals(StockRecommendation.BUY_BULLISH, bullAnalysis.recommendation)
        assertTrue(bullAnalysis.suggestedHoldingPeriod.startsWith("EOD/SWING"))
        assertTrue(bullAnalysis.reasons.size >= 3)
        assertTrue(bullAnalysis.deliveryDataNote.contains("DATA NOT AVAILABLE"))

        // Overbought guard: extreme monotonic rally (RSI > 78) must prefer WAIT
        val overboughtBars = buildBars(60, 1000.0, 12.0, volBase = 500_000L)
        val overboughtAnalysis = StockDeepAnalysisEngine.analyzeStock(
            symbol = "RELIANCE.NS",
            fallbackQuote = null,
            timeframe = ChartTimeframe.D1,
            bars = overboughtBars,
            currentPrice = overboughtBars.last().close,
            previousClose = overboughtBars[overboughtBars.size - 2].close,
            dayHigh = overboughtBars.last().high,
            dayLow = overboughtBars.last().low,
            volume = 1_500_000L,
            dataStatus = DataStatus.EOD,
            source = "Yahoo Finance (NSE)",
            dataTimestampEpochMs = System.currentTimeMillis(),
            allNews = emptyList()
        )
        assertEquals(StockRecommendation.WAIT, overboughtAnalysis.recommendation)

        // Bearish breakdown -> SELL_BEARISH
        val bearBars = buildBreakoutBars(1000.0, direction = -1, volBase = 500_000L)
        val bearLast = bearBars.last()
        val bearPrev = bearBars[bearBars.size - 2]
        val bearAnalysis = StockDeepAnalysisEngine.analyzeStock(
            symbol = "INFY.NS",
            fallbackQuote = null,
            timeframe = ChartTimeframe.H1,
            bars = bearBars,
            currentPrice = bearLast.close * 0.995,
            previousClose = bearPrev.close,
            dayHigh = bearLast.high,
            dayLow = bearLast.low * 0.995,
            volume = 1_600_000L,
            dataStatus = DataStatus.LIVE,
            source = "Yahoo Finance (NSE)",
            dataTimestampEpochMs = System.currentTimeMillis(),
            allNews = emptyList()
        )
        assertEquals(StockRecommendation.SELL_BEARISH, bearAnalysis.recommendation)

        // Flat bars with low volume -> WAIT
        val flatBars = buildBars(50, 500.0, 0.0, volBase = 500_000L)
        val waitAnalysis = StockDeepAnalysisEngine.analyzeStock(
            symbol = "TCS.NS",
            fallbackQuote = null,
            timeframe = ChartTimeframe.M15,
            bars = flatBars,
            currentPrice = 500.0,
            previousClose = 500.0,
            dayHigh = 502.0,
            dayLow = 498.0,
            volume = 200_000L,
            dataStatus = DataStatus.DELAYED,
            source = "Yahoo Finance (NSE)",
            dataTimestampEpochMs = System.currentTimeMillis(),
            allNews = emptyList()
        )
        assertEquals(StockRecommendation.WAIT, waitAnalysis.recommendation)
    }

    @Test
    fun `module 8 backtest engine enforces minimum sample guard and runs walk-forward validation with cost deduction`() {
        // Short history (<65 bars) must withhold accuracy metrics
        val shortResult = BacktestValidationEngine.runOutOfSampleBacktest("NIFTY 50", buildBars(40, 22000.0, 10.0))
        assertFalse(shortResult.hasSufficientValidationData)
        assertNull(shortResult.overallPredictionAccuracyPct)

        // 120 daily candles -> >=80 out-of-sample observations
        val longResult = BacktestValidationEngine.runOutOfSampleBacktest("NIFTY 50", buildBars(120, 21000.0, 25.0))
        assertTrue(longResult.hasSufficientValidationData)
        assertTrue(longResult.totalObservations >= 80)
        assertNotNull(longResult.overallPredictionAccuracyPct)
        assertTrue(longResult.overallPredictionAccuracyPct!! in 0.0..100.0)
        assertNotNull(longResult.maxDrawdownPct)
        assertNotNull(longResult.netReturnAfterCostsPct)
        assertEquals(0.12, longResult.estimatedCostPerTradePct, 0.001)
    }

    @Test
    fun `module 11 trade confirmation blocks single-indicator and delayed setups and confirms aligned LIVE confluence`() {
        val now = System.currentTimeMillis()
        val quotes = buildQuotesWithTrend(bullish = true)
        val niftyBars = buildBreakoutBars(22000.0, direction = 1)
        val liveIndices = mapOf(
            "^NSEI" to IndexQuote("^NSEI", "Nifty 50", "निफ्टी 50", niftyBars.last().close, 210.0, 0.9, niftyBars.last().close - 210.0, niftyBars.last().high, niftyBars.last().low, DataStatus.LIVE, "Test", now)
        )
        val macros = listOf(
            MacroQuote("INDIAVIX", "^INDIAVIX", "India VIX", "VIX", "", 13.2, -3.5, DataStatus.LIVE, "Test", now)
        )
        val deriv = DerivativesChainSnapshot("NIFTY", 1_500_000L, 4.0, 1.28, 24000.0, 24500.0, 23800.0, 100_000L, 450_000L, DataStatus.LIVE, "NSE", now, "Live")
        val breadth = MarketUniverse.entries.associateWith { MarketAnalyticsEngine.computeUniverseBreadth(it, quotes, liveIndices) }

        val liveConfirms = IntradaySuiteEngine.computeTradeConfirmations(
            indices = liveIndices,
            indexDailyBars = mapOf("^NSEI" to niftyBars),
            macroQuotes = macros,
            niftyDerivatives = deriv,
            bankNiftyDerivatives = null,
            breadthByUniverse = breadth,
            nowEpochMs = now
        )
        val niftyLive = liveConfirms.first { it.instrument == "NIFTY 50" }
        assertEquals(TradeConfirmationStage.CONFIRMED, niftyLive.stage)
        assertEquals(OptionDecisionAction.BUY_CE, niftyLive.action)
        assertTrue(niftyLive.passedCount >= 5)

        // Same setup with DELAYED feed must never become CONFIRMED
        val delayedIndices = liveIndices.mapValues { (_, q) -> q.copy(dataStatus = DataStatus.DELAYED) }
        val delayedConfirms = IntradaySuiteEngine.computeTradeConfirmations(
            indices = delayedIndices,
            indexDailyBars = mapOf("^NSEI" to niftyBars),
            macroQuotes = macros,
            niftyDerivatives = deriv,
            bankNiftyDerivatives = null,
            breadthByUniverse = breadth,
            nowEpochMs = now
        )
        val niftyDelayed = delayedConfirms.first { it.instrument == "NIFTY 50" }
        assertFalse(niftyDelayed.stage == TradeConfirmationStage.CONFIRMED)
        assertEquals(OptionDecisionAction.WAIT, niftyDelayed.action)
    }

    @Test
    fun `module 12 classifies all four option buildup states accurately`() {
        assertEquals(OptionBuildupType.LONG_BUILDUP, IntradaySuiteEngine.classifyOptionBuildup(12.5, 50_000L))
        assertEquals(OptionBuildupType.SHORT_BUILDUP, IntradaySuiteEngine.classifyOptionBuildup(-8.2, 42_000L))
        assertEquals(OptionBuildupType.LONG_UNWINDING, IntradaySuiteEngine.classifyOptionBuildup(-5.0, -30_000L))
        assertEquals(OptionBuildupType.SHORT_COVERING, IntradaySuiteEngine.classifyOptionBuildup(9.0, -25_000L))
        assertEquals(OptionBuildupType.NEUTRAL, IntradaySuiteEngine.classifyOptionBuildup(null, 10_000L))
    }

    @Test
    fun `module 13 breakout scanner filters bullish breakouts, bearish breakdowns, high volume and search`() {
        val bullQuote = buildQuotesWithTrend(bullish = true).values.first().copy(
            price = 1024.0,
            dayHigh = 1025.0,
            changePercent = 2.6,
            technicals = StockTechnicals(1005.0, 1018.0, 1004.0, 66.0, 3.5, 1.5, 2.0, 2.4, isEma921BullishCross = true)
        )
        val bearQuote = buildQuotesWithTrend(bullish = false).values.last().copy(
            price = 976.0,
            dayLow = 975.0,
            changePercent = -2.5,
            technicals = StockTechnicals(995.0, 982.0, 996.0, 34.0, -3.5, -1.5, -2.0, 1.9, isEma921BearishCross = true)
        )
        val list = listOf(bullQuote, bearQuote)

        val all = IntradaySuiteEngine.scanBreakoutsAndBreakdowns(list, BreakoutFilterType.ALL)
        assertEquals(2, all.size)
        val bullish = IntradaySuiteEngine.scanBreakoutsAndBreakdowns(list, BreakoutFilterType.BULLISH)
        assertEquals(1, bullish.size)
        assertEquals(FactorImpact.POSITIVE, bullish.first().direction)
        val breakdowns = IntradaySuiteEngine.scanBreakoutsAndBreakdowns(list, BreakoutFilterType.BREAKDOWN)
        assertEquals(1, breakdowns.size)
        assertTrue(breakdowns.first().isBreakdown)
        val highVol = IntradaySuiteEngine.scanBreakoutsAndBreakdowns(list, BreakoutFilterType.HIGH_VOLUME)
        assertEquals(2, highVol.size)
    }

    @Test
    fun `module 14 sector rotation intelligence ranks sectors by relative strength vs Nifty 50`() {
        val quotes = buildQuotesWithTrend(bullish = true)
        val sectors = MarketAnalyticsEngine.computeSectorScanner(quotes)
        val nifty = IndexQuote("^NSEI", "Nifty 50", "निफ्टी 50", 24200.0, 120.0, 0.5, 24080.0, 24250.0, 24050.0, DataStatus.LIVE, "Test", System.currentTimeMillis())

        val intel = IntradaySuiteEngine.computeSectorRotationIntelligence(sectors, nifty)
        assertTrue(intel.rankedSectors.isNotEmpty())
        assertEquals(3, intel.strongestThree.size)
        assertEquals(3, intel.weakestThree.size)
        assertEquals(0.5, intel.niftyChangePct!!, 0.001)
        // Since all mock stocks are +2.0% and Nifty is +0.5%, RS should be ~ +1.5%
        assertEquals(1.5, intel.rankedSectors.first().relativeStrengthVsNifty, 0.05)
    }

    @Test
    fun `module 15 stop loss and position sizing calculator computes exact risk, qty and 1_5x 2_5x targets`() {
        val res = IntradaySuiteEngine.calculateSmartStopLossAndTarget(
            symbolLabel = "RELIANCE",
            isLong = true,
            capitalInr = 100_000.0,
            riskPercent = 2.0, // ₹2,000 max risk
            entryPrice = 1000.0,
            customStopLoss = 980.0, // ₹20 risk per share -> 100 shares (capped by 100k/1000 = 100)
            stockQuote = null
        )
        assertNotNull(res)
        assertEquals(100, res!!.positionQuantity)
        assertEquals(20.0, res.perUnitRiskInr, 0.01)
        assertEquals(2000.0, res.riskAmountInr, 0.01)
        assertEquals(1030.0, res.target1, 0.01) // 1000 + 20 * 1.5
        assertEquals(1050.0, res.target2, 0.01) // 1000 + 20 * 2.5

        // Invalid input returns null
        assertNull(IntradaySuiteEngine.calculateSmartStopLossAndTarget("TCS", true, 0.0, 1.0, 1000.0))
    }

    @Test
    fun `module 16 economic calendar builds India and US events in IST and links official RSS headlines`() {
        val now = System.currentTimeMillis()
        val news = listOf(
            OfficialNewsItem("r1", "RBI Monetary Policy Committee keeps repo rate unchanged", "Liquidity update", "RBI", "https://rbi.org.in", true, NewsCountry.INDIA, TrackingDimension.RBI_POLICY, "10:15 AM IST", now, "2026-11-28", DataStatus.LIVE, NewsSentiment.NEUTRAL),
            OfficialNewsItem("f1", "Federal Reserve FOMC statement signals data-dependent stance", "Rates", "Federal Reserve", "https://federalreserve.gov", true, NewsCountry.USA, TrackingDimension.US_FED_FOMC, "11:30 PM IST", now, "2026-11-28", DataStatus.LIVE, NewsSentiment.NEUTRAL)
        )
        val events = IntradaySuiteEngine.buildEconomicCalendar(news, emptyList())
        assertTrue(events.size >= 7)
        val rbi = events.first { it.id == "rbi_mpc" }
        assertEquals(DataStatus.LIVE, rbi.dataStatus)
        assertNotNull(rbi.linkedHeadline)
        assertTrue(rbi.linkedHeadline!!.contains("RBI"))
    }

    @Test
    fun `module 17 trading journal computes win rate, drawdown, strategy stats and detects SL discipline mistakes`() {
        val trades = listOf(
            TradingJournalItem(1L, "NIFTY 50", "BUY CE", 100.0, 130.0, 85.0, 130.0, 50, 1500.0, 2.0, "2026-11-26", "VWAP Breakout", "Strong VWAP & PCR confluence", 1000L),
            TradingJournalItem(2L, "BANK NIFTY", "BUY PE", 200.0, 140.0, 180.0, 240.0, 30, -1800.0, -3.0, "2026-11-27", "Reversal", "Bad", 2000L),
            TradingJournalItem(3L, "RELIANCE", "BUY", 1000.0, 960.0, 985.0, 1030.0, 20, -800.0, -2.67, "2026-11-28", "Reversal", "No", 3000L)
        )
        val stats = IntradaySuiteEngine.analyzeTradingJournal(trades)
        assertEquals(3, stats.totalTrades)
        assertEquals(1, stats.winningTrades)
        assertEquals(2, stats.losingTrades)
        assertEquals(33.33, stats.winRatePct, 0.2)
        assertEquals(-1100.0, stats.totalPnlInr, 0.01)
        assertEquals(2600.0, stats.maxDrawdownInr, 0.01) // Peak 1500 -> trough -1100 = 2600 drawdown
        assertTrue("Should detect SL discipline breach", stats.detectedMistakes.any { it.contains("Stop-Loss Discipline") })
        assertTrue("Should detect undocumented impulse entries", stats.detectedMistakes.any { it.contains("Undocumented") })
    }

    @Test
    fun `module 18 smart alert evaluator triggers on price and OI spikes and suppresses duplicates within 30 mins`() {
        val now = 1_700_000_000_000L
        val indices = mapOf(
            "^NSEI" to IndexQuote("^NSEI", "Nifty 50", "निफ्टी 50", 24550.0, 150.0, 0.6, 24400.0, 24560.0, 24390.0, DataStatus.LIVE, "Test", now)
        )
        val deriv = DerivativesChainSnapshot(
            indexName = "NIFTY",
            futuresOi = 1_500_000L,
            futuresOiChangePct = 3.0,
            pcr = 1.2,
            maxPainStrike = 24500.0,
            highestCallOiStrike = 24700.0,
            highestPutOiStrike = 24300.0,
            callWritingChange = 100_000L,
            putWritingChange = 300_000L,
            dataStatus = DataStatus.LIVE,
            source = "NSE",
            lastUpdatedEpochMs = now,
            statusNote = "Live",
            unusualOiAlerts = listOf(
                UnusualOiAlert("NIFTY", 24500.0, "PE", 250_000L, 1_200_000L, OptionBuildupType.SHORT_BUILDUP, "Put writing surge")
            )
        )

        val activeAlert = SmartAlertItem(1L, "NIFTY 50", "NIFTY 50", SmartAlertRuleType.PRICE_ABOVE, 24500.0, true, 0L, "", now - 60_000L)
        val cooldownAlert = SmartAlertItem(2L, "NIFTY 50", "NIFTY 50", SmartAlertRuleType.PRICE_ABOVE, 24500.0, true, now - 5 * 60_000L, "Recently fired", now - 60_000L)
        val oiAlert = SmartAlertItem(3L, "NIFTY 50", "NIFTY 50", SmartAlertRuleType.UNUSUAL_OI, null, true, 0L, "", now - 60_000L)

        val hits = IntradaySuiteEngine.evaluateSmartAlerts(
            alerts = listOf(activeAlert, cooldownAlert, oiAlert),
            indices = indices,
            stocks = emptyMap(),
            niftyDerivatives = deriv,
            bankNiftyDerivatives = null,
            nowEpochMs = now
        )
        assertEquals(2, hits.size)
        assertTrue(hits.any { it.alert.id == 1L })
        assertTrue(hits.any { it.alert.id == 3L })
        assertFalse("Cooldown alert must be suppressed", hits.any { it.alert.id == 2L })
    }

    @Test
    fun `module 19 command center flags high volatility when VIX spikes`() {
        val now = System.currentTimeMillis()
        val highVixMacros = listOf(
            MacroQuote("INDIAVIX", "^INDIAVIX", "India VIX", "VIX", "", 21.4, 8.5, DataStatus.LIVE, "Test", now)
        )
        val cc = IntradaySuiteEngine.buildCommandCenterSnapshot(
            indices = emptyMap(),
            macroQuotes = highVixMacros,
            fiiDiiFlow = null,
            niftyDerivatives = null,
            breadth = null,
            decision = null,
            sectorRotationIntel = IntradaySuiteEngine.computeSectorRotationIntelligence(emptyList(), null),
            breakoutItems = emptyList(),
            tradeConfirmations = emptyList(),
            economicEvents = emptyList(),
            nowEpochMs = now
        )
        assertEquals(CommandCenterStatus.HIGH_VOLATILITY, cc.status)
        assertTrue(cc.vixValueText.contains("21.40"))
    }
}
