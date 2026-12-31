package com.example

import com.example.domain.model.TrendSetuTrade
import org.junit.Assert.assertEquals
import org.junit.Test

class TrendSetuJournalTest {
    @Test
    fun rowHasPnlAndQuotedReason() {
        val trade = TrendSetuTrade("2026-12-31", "CE", true, 100.0, 80.0, 140.0, 65, "Breakout, volume")
        assertEquals("2026-12-31,CE,Yes,100.0,80.0,140.0,65,\"Breakout, volume\",2600.0", trade.toCsvRow())
    }
}
