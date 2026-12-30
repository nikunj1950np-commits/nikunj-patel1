package com.example

import com.example.domain.engine.AdvancedMacroBiasEngine
import com.example.domain.engine.MarketBiasDirection
import com.example.domain.model.DataStatus
import com.example.domain.model.FiiDiiFlowData
import com.example.domain.model.MacroQuote
import com.example.domain.model.MarketBreadthSummary
import com.example.domain.model.MarketUniverse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AdvancedMacroBiasTest {

    @Test
    fun testFiiDiiFlowEvaluation() {
        val flow = FiiDiiFlowData(
            dateStr = "28-Nov-2026",
            fiiBuyCrore = 12000.0,
            fiiSellCrore = 9000.0,
            fiiNetCrore = 3000.0,
            diiBuyCrore = 8000.0,
            diiSellCrore = 6000.0,
            diiNetCrore = 2000.0,
            dataStatus = DataStatus.DELAYED,
            source = "NSE Official",
            statusNote = "FII Net Positive"
        )
        val (score, note) = AdvancedMacroBiasEngine.evaluateFiiDiiFlow(flow)
        assertTrue("FII positive net flow should give positive score", score > 0)
        assertTrue("Note should contain net amounts", note.contains("FII Net"))
    }

    @Test
    fun testMacroDataParsingAndConflictHandling() {
        val macros = listOf(
            MacroQuote(
                id = "SPX",
                symbol = "^GSPC",
                labelEn = "S&P 500",
                labelHi = "एसएंडपी 500",
                unit = "",
                price = 6000.0,
                changePercent = 0.8,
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
                price = 12.5,
                changePercent = -2.0,
                dataStatus = DataStatus.DELAYED,
                source = "NSE",
                lastUpdatedEpochMs = System.currentTimeMillis()
            )
        )
        val (score, factors) = AdvancedMacroBiasEngine.evaluateMacroFactors(macros)
        assertTrue("Positive global macro factors should yield positive score", score > 0)
        assertTrue("Factors list should not be empty", factors.isNotEmpty())
    }

    @Test
    fun testMarketBiasCalculation() {
        val flow = FiiDiiFlowData(
            dateStr = "28-Nov-2026",
            fiiBuyCrore = 15000.0,
            fiiSellCrore = 10000.0,
            fiiNetCrore = 5000.0,
            diiBuyCrore = 5000.0,
            diiSellCrore = 4000.0,
            diiNetCrore = 1000.0,
            dataStatus = DataStatus.DELAYED,
            source = "NSE",
            statusNote = "Strong FII Buy"
        )
        val macros = listOf(
            MacroQuote(
                id = "SPX",
                symbol = "^GSPC",
                labelEn = "S&P 500",
                labelHi = "एसएंडपी 500",
                unit = "",
                price = 6000.0,
                changePercent = 1.2,
                dataStatus = DataStatus.DELAYED,
                source = "Global Macro Feed",
                lastUpdatedEpochMs = System.currentTimeMillis()
            )
        )
        val breadth = MarketBreadthSummary(
            universe = MarketUniverse.NIFTY_50,
            trackedCount = 50,
            officialCount = 50,
            advancing = 38,
            declining = 12,
            unchanged = 0,
            adRatio = 3.16,
            advancingPct = 76.0,
            decliningPct = 24.0,
            indexChangePercent = 1.1,
            overallStrengthEn = "Bullish",
            overallStrengthHi = "तेजी",
            dataStatus = DataStatus.DELAYED,
            source = "NSE",
            lastUpdatedEpochMs = System.currentTimeMillis(),
            coverageNote = "Full"
        )

        val assessment = AdvancedMacroBiasEngine.computeMarketBias(flow, macros, breadth)
        assertEquals(MarketBiasDirection.BULLISH, assessment.overallBias)
        assertTrue("Confidence score >= 50", assessment.confidenceScore >= 50)
    }

    @Test
    fun testMissingAndStaleDataHandling() {
        val assessment = AdvancedMacroBiasEngine.computeMarketBias(null, emptyList(), null)
        assertEquals(MarketBiasDirection.NEUTRAL, assessment.overallBias)
    }
}
