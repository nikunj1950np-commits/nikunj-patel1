package com.example

import com.example.domain.engine.AdvancedMacroBiasEngine
import com.example.domain.engine.AdvancedMarketScannerEngine
import com.example.domain.engine.AdvancedOptionsIntelligenceEngine
import com.example.domain.engine.MarketBiasDirection
import com.example.domain.engine.OptionActionRecommendation
import com.example.domain.engine.ScannerMode
import com.example.domain.engine.SetupBias
import com.example.domain.model.DataStatus
import com.example.domain.model.FiiDiiFlowData
import com.example.domain.model.MacroQuote
import com.example.domain.model.MarketBreadthSummary
import com.example.domain.model.MarketUniverse
import com.example.domain.model.NseSector
import com.example.domain.model.OptionBuildupType
import com.example.domain.model.OptionChainStrikeRow
import com.example.domain.model.StockQuote
import com.example.domain.model.StockTechnicals
import com.example.ui.viewmodel.TerminalUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase3IntegrationTest {

    private fun createSampleStockQuote(
        symbol: String = "RELIANCE.NS",
        price: Double = 1250.0,
        changePct: Double = 1.6,
        isBullish: Boolean = true,
        dataStatus: DataStatus = DataStatus.LIVE,
        lastUpdatedEpochMs: Long = System.currentTimeMillis()
    ): StockQuote {
        val tech = StockTechnicals(
            vwap = if (isBullish) 1240.0 else 1260.0,
            ema9 = if (isBullish) 1248.0 else 1252.0,
            ema21 = if (isBullish) 1242.0 else 1258.0,
            rsi14 = if (isBullish) 64.0 else 38.0,
            macdLine = if (isBullish) 6.0 else -6.0,
            macdSignal = if (isBullish) 2.0 else -2.0,
            macdHistogram = if (isBullish) 4.0 else -4.0,
            relativeVolume = 1.45,
            ema20 = if (isBullish) 1244.0 else 1256.0,
            ema50 = if (isBullish) 1230.0 else 1270.0,
            ema200 = 1200.0
        )
        return StockQuote(
            symbol = symbol,
            shortSymbol = symbol.removeSuffix(".NS"),
            name = "Reliance Industries",
            primarySector = NseSector.NIFTY_ENERGY,
            sectors = setOf(NseSector.NIFTY_ENERGY),
            price = price,
            previousClose = 1230.0,
            change = price - 1230.0,
            changePercent = changePct,
            volume = 1200000L,
            dayHigh = price + 10.0,
            dayLow = price - 15.0,
            technicals = tech,
            dataStatus = dataStatus,
            source = "NSE Live",
            lastUpdatedEpochMs = lastUpdatedEpochMs
        )
    }

    private fun createSampleOptionStrikes(): List<OptionChainStrikeRow> {
        return listOf(
            OptionChainStrikeRow(
                strikePrice = 24000.0,
                ceLtp = 180.0, ceChange = 12.0, ceOi = 12000L, ceChangeInOi = 2500L, ceVolume = 65000L, ceIv = 14.5, ceBuildup = OptionBuildupType.LONG_BUILDUP,
                peLtp = 60.0, peChange = -8.0, peOi = 45000L, peChangeInOi = 5500L, peVolume = 75000L, peIv = 15.2, peBuildup = OptionBuildupType.SHORT_BUILDUP
            ),
            OptionChainStrikeRow(
                strikePrice = 24100.0,
                ceLtp = 120.0, ceChange = 8.0, ceOi = 18000L, ceChangeInOi = 1200L, ceVolume = 55000L, ceIv = 14.8, ceBuildup = OptionBuildupType.LONG_BUILDUP,
                peLtp = 95.0, peChange = -5.0, peOi = 38000L, peChangeInOi = 2200L, peVolume = 50000L, peIv = 15.5, peBuildup = OptionBuildupType.SHORT_BUILDUP
            ),
            OptionChainStrikeRow(
                strikePrice = 24200.0,
                ceLtp = 80.0, ceChange = 4.0, ceOi = 32000L, ceChangeInOi = 4500L, ceVolume = 48000L, ceIv = 15.1, ceBuildup = OptionBuildupType.SHORT_BUILDUP,
                peLtp = 140.0, peChange = -2.0, peOi = 20000L, peChangeInOi = -1500L, peVolume = 35000L, peIv = 15.8, peBuildup = OptionBuildupType.LONG_UNWINDING
            )
        )
    }

    @Test
    fun testPhase3AEngineOutputReachesUiState() {
        val nowMs = System.currentTimeMillis()
        val stock = createSampleStockQuote(symbol = "RELIANCE.NS", isBullish = true, dataStatus = DataStatus.LIVE, lastUpdatedEpochMs = nowMs)
        val intradaySetups = AdvancedMarketScannerEngine.scanIntraday(listOf(stock), "5m", nowEpochMs = nowMs)
        val swingSetups = AdvancedMarketScannerEngine.scanSwing(listOf(stock.copy(dataStatus = DataStatus.EOD)), nowEpochMs = nowMs)

        val state = TerminalUiState(
            advancedIntradaySetups = intradaySetups,
            advancedSwingSetups = swingSetups
        )

        assertTrue("Phase 3A Intraday setups must not be empty", state.advancedIntradaySetups.isNotEmpty())
        val setup = state.advancedIntradaySetups.first()
        assertEquals("RELIANCE.NS", setup.symbol)
        assertEquals(SetupBias.BULLISH, setup.bias)
        assertEquals(ScannerMode.INTRADAY, setup.mode)
        assertTrue("Setup entry zone must be populated", setup.entryZone.isNotBlank())
        assertTrue("Setup stop loss must be populated", setup.stopLoss.isNotBlank())
        assertTrue("Setup target 1 must be populated", setup.target1.isNotBlank())
        assertTrue("Risk-reward must be positive", setup.riskRewardRatio > 0.0)
        assertTrue("Confirmation score must be >= 55", setup.confirmationScore >= 55)
        assertTrue("Invalidation condition must be populated", setup.invalidationCondition.isNotBlank())
        assertEquals(DataStatus.LIVE, setup.dataFreshness)
    }

    @Test
    fun testPhase3BEngineOutputReachesUiState() {
        val nowMs = System.currentTimeMillis()
        val strikes = createSampleOptionStrikes()
        val stock = createSampleStockQuote(symbol = "^NSEI", price = 24050.0, isBullish = true, dataStatus = DataStatus.LIVE, lastUpdatedEpochMs = nowMs)
        val summary = AdvancedOptionsIntelligenceEngine.analyzeOptionsIntelligence(
            symbol = "NIFTY 50",
            spotPrice = 24050.0,
            rows = strikes,
            technicals = stock.technicals,
            expiryDateStr = "2026-12-31",
            dataStatus = DataStatus.LIVE,
            dataTimestampEpochMs = nowMs,
            nowEpochMs = nowMs
        )

        val state = TerminalUiState(
            optionsIntelligenceSummary = summary
        )

        assertNotNull("Phase 3B Options Intelligence Summary must be populated in state", state.optionsIntelligenceSummary)
        val res = state.optionsIntelligenceSummary!!
        assertEquals("NIFTY 50", res.symbol)
        assertEquals(OptionActionRecommendation.BUY_CE, res.recommendation)
        assertTrue("PCR must be > 1.0 for bullish chain", res.pcr != null && res.pcr > 1.0)
        assertTrue("Confidence score must be >= 50", res.confidenceScore >= 50)
        assertTrue("Support zone must be populated", res.supportZone.isNotBlank())
        assertTrue("Resistance zone must be populated", res.resistanceZone.isNotBlank())
        assertTrue("Supporting reasons must be present", res.supportingReasons.isNotEmpty())
        assertTrue("Expiry risk note must be present", res.expiryRiskNote.isNotBlank())
    }

    @Test
    fun testPhase3CEngineOutputReachesUiState() {
        val fiiFlow = FiiDiiFlowData(
            dateStr = "28-Nov-2026",
            fiiBuyCrore = 14000.0,
            fiiSellCrore = 10000.0,
            fiiNetCrore = 4000.0,
            diiBuyCrore = 6000.0,
            diiSellCrore = 5000.0,
            diiNetCrore = 1000.0,
            dataStatus = DataStatus.DELAYED,
            source = "NSE Official",
            statusNote = "FII Net Buyers"
        )
        val macros = listOf(
            MacroQuote(
                id = "SPX",
                symbol = "^GSPC",
                labelEn = "S&P 500",
                labelHi = "एसएंडपी 500",
                unit = "",
                price = 6020.0,
                changePercent = 0.95,
                dataStatus = DataStatus.DELAYED,
                source = "Global Macro Feed",
                lastUpdatedEpochMs = System.currentTimeMillis()
            ),
            MacroQuote(
                id = "VIX",
                symbol = "INDIAVIX",
                labelEn = "India VIX",
                labelHi = "इंडिया विक्स",
                unit = "",
                price = 12.8,
                changePercent = -1.5,
                dataStatus = DataStatus.DELAYED,
                source = "NSE",
                lastUpdatedEpochMs = System.currentTimeMillis()
            )
        )
        val breadth = MarketBreadthSummary(
            universe = MarketUniverse.NIFTY_50,
            trackedCount = 50,
            officialCount = 50,
            advancing = 37,
            declining = 13,
            unchanged = 0,
            adRatio = 2.85,
            advancingPct = 74.0,
            decliningPct = 26.0,
            indexChangePercent = 0.85,
            overallStrengthEn = "Bullish",
            overallStrengthHi = "तेजी",
            dataStatus = DataStatus.DELAYED,
            source = "NSE",
            lastUpdatedEpochMs = System.currentTimeMillis(),
            coverageNote = "Full"
        )

        val bias = AdvancedMacroBiasEngine.computeMarketBias(fiiFlow, macros, breadth)
        val state = TerminalUiState(
            marketBiasAssessment = bias
        )

        assertNotNull("Phase 3C Market Bias Assessment must be populated in state", state.marketBiasAssessment)
        val assess = state.marketBiasAssessment!!
        assertEquals(MarketBiasDirection.BULLISH, assess.overallBias)
        assertEquals(MarketBiasDirection.BULLISH, assess.intradayBias)
        assertEquals(MarketBiasDirection.BULLISH, assess.swingBias)
        assertTrue("Confidence score must be >= 50", assess.confidenceScore >= 50)
        assertTrue("Bullish evidence must be populated", assess.bullishEvidence.isNotEmpty())
        assertTrue("Explanation must be present", assess.explanation.isNotBlank())
    }

    @Test
    fun testMissingAndStaleDataHandlingProducesWaitAndUnavailable() {
        val nowMs = System.currentTimeMillis()
        val emptyIntraday = AdvancedMarketScannerEngine.scanIntraday(emptyList(), "5m", nowEpochMs = nowMs)
        assertTrue("Empty stocks must return empty setups", emptyIntraday.isEmpty())

        val delayedStock = createSampleStockQuote(symbol = "RELIANCE.NS", isBullish = true, dataStatus = DataStatus.DELAYED, lastUpdatedEpochMs = nowMs)
        val delayedSetups = AdvancedMarketScannerEngine.scanIntraday(listOf(delayedStock), "5m", nowEpochMs = nowMs)
        assertEquals(SetupBias.WAIT, delayedSetups.first().bias)

        val emptyOptions = AdvancedOptionsIntelligenceEngine.analyzeOptionsIntelligence(
            symbol = "NIFTY",
            spotPrice = 24000.0,
            rows = emptyList(),
            technicals = null,
            expiryDateStr = null
        )
        assertEquals(OptionActionRecommendation.WAIT, emptyOptions.recommendation)
        assertEquals(0, emptyOptions.confidenceScore)

        val staleOptions = AdvancedOptionsIntelligenceEngine.analyzeOptionsIntelligence(
            symbol = "NIFTY",
            spotPrice = 24050.0,
            rows = createSampleOptionStrikes(),
            technicals = delayedStock.technicals,
            expiryDateStr = "2026-12-31",
            dataStatus = DataStatus.LIVE,
            dataTimestampEpochMs = nowMs - 20 * 60 * 1000L,
            nowEpochMs = nowMs
        )
        assertEquals(OptionActionRecommendation.WAIT, staleOptions.recommendation)
        assertEquals(0, staleOptions.confidenceScore)

        val emptyMacro = AdvancedMacroBiasEngine.computeMarketBias(null, emptyList(), null)
        assertEquals(MarketBiasDirection.NEUTRAL, emptyMacro.overallBias)
    }

    @Test
    fun testLegacyFunctionalityPreservedInTerminalUiState() {
        val state = TerminalUiState()
        assertTrue("allStockQuotes defaults to map", state.allStockQuotes.isEmpty())
        assertTrue("tradeConfirmations defaults to emptyList", state.tradeConfirmations.isEmpty())
        assertTrue("breakoutItems defaults to emptyList", state.breakoutItems.isEmpty())
        assertTrue("intradayTips defaults to emptyList", state.intradayTips.isEmpty())
        assertTrue("officialNews defaults to emptyList", state.officialNews.isEmpty())
        assertNotNull("marketSession must be initialized", state.marketSession)
    }
}
