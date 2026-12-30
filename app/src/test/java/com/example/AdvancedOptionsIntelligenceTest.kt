package com.example

import com.example.domain.engine.AdvancedOptionsIntelligenceEngine
import com.example.domain.engine.OptionActionRecommendation
import com.example.domain.model.DataStatus
import com.example.domain.model.OptionBuildupType
import com.example.domain.model.OptionChainStrikeRow
import com.example.domain.model.StockTechnicals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

class AdvancedOptionsIntelligenceTest {

    @Test
    fun testOiBuildupClassification() {
        // Long Buildup: Price UP (+1.5) + OI UP (+5000)
        assertEquals(OptionBuildupType.LONG_BUILDUP, AdvancedOptionsIntelligenceEngine.classifyBuildup(1.5, 5000L))

        // Short Buildup: Price DOWN (-2.0) + OI UP (+3000)
        assertEquals(OptionBuildupType.SHORT_BUILDUP, AdvancedOptionsIntelligenceEngine.classifyBuildup(-2.0, 3000L))

        // Short Covering: Price UP (+1.0) + OI DOWN (-4000)
        assertEquals(OptionBuildupType.SHORT_COVERING, AdvancedOptionsIntelligenceEngine.classifyBuildup(1.0, -4000L))

        // Long Unwinding: Price DOWN (-1.2) + OI DOWN (-2000)
        assertEquals(OptionBuildupType.LONG_UNWINDING, AdvancedOptionsIntelligenceEngine.classifyBuildup(-1.2, -2000L))
    }

    @Test
    fun testPcrAndMaxPainCalculations() {
        val rows = listOf(
            OptionChainStrikeRow(
                strikePrice = 24000.0,
                ceLtp = 150.0, ceChange = 5.0, ceOi = 10000L, ceChangeInOi = 1000L, ceVolume = 50000L, ceIv = 15.0, ceBuildup = OptionBuildupType.LONG_BUILDUP,
                peLtp = 50.0, peChange = -2.0, peOi = 25000L, peChangeInOi = 2000L, peVolume = 60000L, peIv = 16.0, peBuildup = OptionBuildupType.SHORT_BUILDUP
            ),
            OptionChainStrikeRow(
                strikePrice = 24100.0,
                ceLtp = 100.0, ceChange = 2.0, ceOi = 15000L, ceChangeInOi = 500L, ceVolume = 40000L, ceIv = 15.5, ceBuildup = OptionBuildupType.NEUTRAL,
                peLtp = 80.0, peChange = 1.0, peOi = 30000L, peChangeInOi = -1000L, peVolume = 45000L, peIv = 16.2, peBuildup = OptionBuildupType.SHORT_COVERING
            )
        )

        val pcr = AdvancedOptionsIntelligenceEngine.calculatePcr(rows)
        // Total Put OI = 25000 + 30000 = 55000. Total Call OI = 10000 + 15000 = 25000. PCR = 55000 / 25000 = 2.2
        assertEquals(2.2, pcr ?: 0.0, 0.01)

        val maxPain = AdvancedOptionsIntelligenceEngine.calculateMaxPain(rows)
        assertTrue("Max pain strike should be within valid range", maxPain == 24000.0 || maxPain == 24100.0)
    }

    @Test
    fun testZeroOrMissingOiReturnsNullPcrAndMaxPain() {
        val emptyRows = emptyList<OptionChainStrikeRow>()
        assertNull(AdvancedOptionsIntelligenceEngine.calculatePcr(emptyRows))
        assertNull(AdvancedOptionsIntelligenceEngine.calculateMaxPain(emptyRows))

        val zeroCallOiRows = listOf(
            OptionChainStrikeRow(
                strikePrice = 24000.0,
                ceLtp = 100.0, ceChange = 0.0, ceOi = 0L, ceChangeInOi = 0L, ceVolume = 0L, ceIv = 15.0, ceBuildup = OptionBuildupType.NEUTRAL,
                peLtp = 50.0, peChange = 0.0, peOi = 10000L, peChangeInOi = 0L, peVolume = 1000L, peIv = 16.0, peBuildup = OptionBuildupType.NEUTRAL
            )
        )
        assertNull(AdvancedOptionsIntelligenceEngine.calculatePcr(zeroCallOiRows))
        assertNull(AdvancedOptionsIntelligenceEngine.calculateMaxPain(zeroCallOiRows))
    }

    @Test
    fun testCePeWaitDecisionConditions() {
        val openMarketMs = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("Asia/Kolkata")
        }.parse("2026-12-04 11:30:00")!!.time

        val rows = listOf(
            OptionChainStrikeRow(
                strikePrice = 24000.0,
                ceLtp = 100.0, ceChange = 10.0, ceOi = 10000L, ceChangeInOi = 2000L, ceVolume = 50000L, ceIv = 15.0, ceBuildup = OptionBuildupType.LONG_BUILDUP,
                peLtp = 100.0, peChange = -10.0, peOi = 40000L, peChangeInOi = -5000L, peVolume = 20000L, peIv = 16.0, peBuildup = OptionBuildupType.LONG_UNWINDING
            )
        )
        val bullTechnicals = StockTechnicals(
            vwap = 24000.0,
            ema9 = 24050.0,
            ema21 = 24020.0,
            rsi14 = 68.0,
            macdLine = 20.0,
            macdSignal = 10.0,
            macdHistogram = 10.0,
            relativeVolume = 1.6
        )

        val summary = AdvancedOptionsIntelligenceEngine.analyzeOptionsIntelligence(
            symbol = "NIFTY",
            spotPrice = 24050.0,
            rows = rows,
            technicals = bullTechnicals,
            expiryDateStr = "2026-12-31",
            dataStatus = DataStatus.LIVE,
            dataTimestampEpochMs = openMarketMs - 10_000L,
            nowEpochMs = openMarketMs
        )

        assertEquals(OptionActionRecommendation.BUY_CE, summary.recommendation)
        assertTrue("Confidence score should be high for aligned bullish signals", summary.confidenceScore >= 50)
    }

    @Test
    fun testMissingAndStaleDataHandling() {
        val summary = AdvancedOptionsIntelligenceEngine.analyzeOptionsIntelligence(
            symbol = "BANKNIFTY",
            spotPrice = 52000.0,
            rows = emptyList(),
            technicals = null,
            expiryDateStr = null
        )

        assertEquals(OptionActionRecommendation.WAIT, summary.recommendation)
        assertEquals(0, summary.confidenceScore)
    }
}
