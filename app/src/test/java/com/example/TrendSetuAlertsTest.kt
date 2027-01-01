package com.example

import com.example.domain.engine.OhlcvBar
import com.example.domain.engine.TrendSetuAlerts
import com.example.domain.engine.TrendSetuPaper
import com.example.domain.engine.TrendSetuSignalEngine.Signal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TrendSetuAlertsTest {
    private val day = "2027-01-04"
    private val open = TrendSetuPaper.Position(day, "CE", 25300, "2027-01-05", 100.0, 65, null)

    private fun due(
        minute: Int, signal: Signal?, position: TrendSetuPaper.Position? = null,
        ltp: Double? = null, sent: Map<String, Int> = emptyMap()
    ) = TrendSetuAlerts.due(day, minute, signal, 25300, position, ltp, sent)

    @Test fun buyAlertRepeatsOnlyAfterGap() {
        val first = due(600, Signal.BUY_PE).single()
        assertEquals("BUY PE 25300", first.title)
        val sent = mapOf(first.key to 600)
        assertTrue(due(614, Signal.BUY_PE, sent = sent).isEmpty())
        assertEquals(1, due(615, Signal.BUY_PE, sent = sent).size)
    }

    @Test fun watchAndWaitAreSilent() {
        assertTrue(due(600, Signal.WATCH).isEmpty())
        assertTrue(due(600, Signal.WAIT).isEmpty())
        assertTrue(due(600, null).isEmpty())
    }

    @Test fun openingRangeBreakoutUsesClosedCandle() {
        val nineFifteen = 1_799_034_300L // 4 Jan 2027 09:15 IST
        fun bar(i: Int, close: Double) =
            OhlcvBar(nineFifteen + i * 300L, 100.0, maxOf(close, 110.0), minOf(close, 90.0), close, 0)
        val range = listOf(bar(0, 100.0), bar(1, 100.0), bar(2, 100.0))
        val bars = range + bar(3, 120.0)
        assertEquals(null, TrendSetuAlerts.breakout(bars, nineFifteen + 1199))
        val up = TrendSetuAlerts.breakout(bars, nineFifteen + 1200)!!
        assertEquals("CE", up.side)
        assertEquals(90.0, up.stop, 0.0)
        assertEquals(165.0, up.target, 0.0)
        assertEquals("PE", TrendSetuAlerts.breakout(range + bar(3, 80.0), nineFifteen + 1200)!!.side)
    }

    @Test fun openTradeGivesExitAlertsOnce() {
        val stop = due(600, Signal.BUY_PE, open, 80.0).single()
        assertTrue(stop.key.endsWith("SL"))
        assertTrue(due(601, null, open, 79.0, mapOf(stop.key to 600)).isEmpty())
        assertTrue(due(600, null, open, 140.0).single().key.endsWith("TARGET"))
        assertTrue(due(910, null, open, null).single().key.endsWith("TIME"))
        assertTrue(due(600, Signal.BUY_CE, open, 110.0).isEmpty())
    }
}
