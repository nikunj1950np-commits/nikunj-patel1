package com.example

import com.example.domain.model.FactorImpact
import com.example.domain.engine.IntradaySuiteEngine
import org.junit.Assert.assertEquals
import org.junit.Test

class TrendSideHintTest {

    @Test
    fun allBearishTrendIndicatorsReportBearish() {
        assertEquals(
            "Bearish",
            IntradaySuiteEngine.trendSideHint(FactorImpact.NEGATIVE, FactorImpact.NEGATIVE, FactorImpact.NEGATIVE)
        )
    }

    @Test
    fun allBullishTrendIndicatorsReportBullish() {
        assertEquals(
            "Bullish",
            IntradaySuiteEngine.trendSideHint(FactorImpact.POSITIVE, FactorImpact.POSITIVE, FactorImpact.POSITIVE)
        )
    }

    @Test
    fun conflictingTrendIndicatorsReportMixed() {
        assertEquals(
            "Mixed",
            IntradaySuiteEngine.trendSideHint(FactorImpact.POSITIVE, FactorImpact.NEGATIVE, FactorImpact.NEUTRAL)
        )
    }

    @Test
    fun missingTrendDataReportsMixedNotBullish() {
        assertEquals(
            "Mixed",
            IntradaySuiteEngine.trendSideHint(FactorImpact.NEUTRAL, FactorImpact.NEUTRAL, FactorImpact.NEUTRAL)
        )
    }
}
