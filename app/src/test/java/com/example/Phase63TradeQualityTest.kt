package com.example

import com.example.domain.engine.TradeQualityClassification
import com.example.domain.engine.TradeQualityScoreEngine
import com.example.domain.model.DataStatus
import com.example.domain.model.TimeframeTrend
import org.junit.Assert.*
import org.junit.Test

class Phase63TradeQualityTest {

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
}
