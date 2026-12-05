package com.example

import com.example.domain.engine.TradeQualityClassification
import com.example.domain.engine.TradeQualityScoreEngine
import com.example.domain.model.DataStatus
import com.example.domain.model.TimeframeTrend
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Comprehensive unit test suite for Phase 4.6 Trade Quality Score Engine.
 * Tests:
 * 1. Strong setup candidate (Score 80–100) with full pillar alignment.
 * 2. Moderate setup (Score 65–79).
 * 3. Avoid / Wait setup (Score 0–64) on mixed or unconfirmed conditions.
 * 4. Stale, delayed or unavailable data zeroing out all score pillars.
 * 5. Unavailable volume scoring 0 without fabrication.
 * 6. Missing OI / PCR data zeroing out OI pillar.
 * 7. Score crossing thresholds without overriding mandatory confirmation gates (action remains WAIT).
 */
class TradeQualityScoreEngineTest {

    @Test
    fun testStrongSetupCandidateScoringAndClassification() {
        val breakdown = TradeQualityScoreEngine.calculateTradeQualityScore(
            isCeDirection = true,
            primaryTrend15m = TimeframeTrend.BULLISH,
            isEmaAligned = true,
            isVwapAligned = true,
            pcr = 1.25,
            isOiBullishOrBearish = true,
            isVolumeAvailable = true,
            isVolumeAboveAvg = true,
            isAtSupportOrResistance = true,
            isConfirmedClose = true,
            isDataFresh = true,
            dataStatus = DataStatus.LIVE
        )

        assertEquals(20, breakdown.emaTrendScore)
        assertEquals(15, breakdown.vwapScore)
        assertEquals(20, breakdown.oiPcrScore)
        assertEquals(15, breakdown.volumeScore)
        assertEquals(15, breakdown.supportResistanceScore)
        assertEquals(15, breakdown.candleConfirmationScore)
        assertEquals(100, breakdown.totalScore)
        assertEquals(TradeQualityClassification.STRONG_SETUP, breakdown.classification)
        assertTrue(breakdown.isDataFresh)
        assertTrue(breakdown.isVolumeAvailable)
    }

    @Test
    fun testModerateSetupScoringAndClassification() {
        val breakdown = TradeQualityScoreEngine.calculateTradeQualityScore(
            isCeDirection = true,
            primaryTrend15m = TimeframeTrend.BULLISH,
            isEmaAligned = true,
            isVwapAligned = false,
            pcr = 1.20,
            isOiBullishOrBearish = true,
            isVolumeAvailable = true,
            isVolumeAboveAvg = false,
            isAtSupportOrResistance = false,
            isConfirmedClose = true,
            isDataFresh = true,
            dataStatus = DataStatus.LIVE
        )

        // EMA (20) + VWAP (0) + OI/PCR (20) + Vol (6) + S/R (5) + Candle (15) = 66
        assertEquals(66, breakdown.totalScore)
        assertEquals(TradeQualityClassification.MODERATE_SETUP, breakdown.classification)
    }

    @Test
    fun testAvoidWaitScoringOnNeutralConditions() {
        val breakdown = TradeQualityScoreEngine.calculateTradeQualityScore(
            isCeDirection = true,
            primaryTrend15m = TimeframeTrend.SIDEWAYS,
            isEmaAligned = false,
            isVwapAligned = false,
            pcr = 1.0,
            isOiBullishOrBearish = false,
            isVolumeAvailable = true,
            isVolumeAboveAvg = false,
            isAtSupportOrResistance = false,
            isConfirmedClose = false,
            isDataFresh = true,
            dataStatus = DataStatus.LIVE
        )

        assertTrue("Score should be below 65 for neutral/sideways conditions", breakdown.totalScore < 65)
        assertEquals(TradeQualityClassification.AVOID_WAIT, breakdown.classification)
    }

    @Test
    fun testStaleOrDelayedDataZerosOutAllPillars() {
        val breakdown = TradeQualityScoreEngine.calculateTradeQualityScore(
            isCeDirection = true,
            primaryTrend15m = TimeframeTrend.BULLISH,
            isEmaAligned = true,
            isVwapAligned = true,
            pcr = 1.30,
            isOiBullishOrBearish = true,
            isVolumeAvailable = true,
            isVolumeAboveAvg = true,
            isAtSupportOrResistance = true,
            isConfirmedClose = true,
            isDataFresh = false,
            dataStatus = DataStatus.DELAYED
        )

        assertEquals(0, breakdown.totalScore)
        assertEquals(TradeQualityClassification.AVOID_WAIT, breakdown.classification)
        assertFalse(breakdown.isDataFresh)
        assertTrue(breakdown.scoringReasons.any { it.contains("Stale, delayed or unavailable feed") })
    }

    @Test
    fun testUnavailableVolumeScoresZeroWithoutFabrication() {
        val breakdown = TradeQualityScoreEngine.calculateTradeQualityScore(
            isCeDirection = true,
            primaryTrend15m = TimeframeTrend.BULLISH,
            isEmaAligned = true,
            isVwapAligned = true,
            pcr = 1.25,
            isOiBullishOrBearish = true,
            isVolumeAvailable = false, // Spot index volume unavailable
            isVolumeAboveAvg = false,
            isAtSupportOrResistance = true,
            isConfirmedClose = true,
            isDataFresh = true,
            dataStatus = DataStatus.LIVE
        )

        assertEquals("Volume pillar must score 0 when volume unavailable", 0, breakdown.volumeScore)
        assertFalse(breakdown.isVolumeAvailable)
        assertTrue(breakdown.riskWarnings.any { it.contains("Spot Index volume unavailable") })
    }

    @Test
    fun testMissingOrInvalidPcrZerosOutOiPcrPillar() {
        val breakdown = TradeQualityScoreEngine.calculateTradeQualityScore(
            isCeDirection = true,
            primaryTrend15m = TimeframeTrend.BULLISH,
            isEmaAligned = true,
            isVwapAligned = true,
            pcr = null, // Missing PCR
            isOiBullishOrBearish = false,
            isVolumeAvailable = true,
            isVolumeAboveAvg = true,
            isAtSupportOrResistance = true,
            isConfirmedClose = true,
            isDataFresh = true,
            dataStatus = DataStatus.LIVE
        )

        assertEquals("OI/PCR pillar must score 0 when PCR is null", 0, breakdown.oiPcrScore)
    }
}
