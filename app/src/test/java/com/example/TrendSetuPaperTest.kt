package com.example

import com.example.domain.engine.TrendSetuPaper as P
import org.junit.Assert.assertEquals
import org.junit.Test

class TrendSetuPaperTest {
    private fun trade(exit: Double?, date: String = "2027-01-04") =
        P.Position(date, "CE", 25_000, "2027-01-05", 100.0, 65, exit)

    @Test
    fun stopIsOneRiskUnitAndCostsAreIncluded() {
        assertEquals(-1.0, P.riskUnits(trade(80.0)), 0.001)
        assertEquals(-1_430.0, P.netPnl(trade(80.0)), 0.001)
    }

    @Test
    fun dayStatsCountOpenTradesAndIgnoreOtherDays() {
        val stats = P.dayStats(listOf(trade(80.0), trade(null), trade(80.0, "2027-01-01")), "2027-01-04")
        assertEquals(2, stats.first)
        assertEquals(-1.0, stats.second, 0.001)
    }
}
