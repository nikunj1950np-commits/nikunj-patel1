package com.example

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

    @Test fun openTradeGivesExitAlertsOnce() {
        val stop = due(600, Signal.BUY_PE, open, 80.0).single()
        assertTrue(stop.key.endsWith("SL"))
        assertTrue(due(601, null, open, 79.0, mapOf(stop.key to 600)).isEmpty())
        assertTrue(due(600, null, open, 140.0).single().key.endsWith("TARGET"))
        assertTrue(due(910, null, open, null).single().key.endsWith("TIME"))
        assertTrue(due(600, Signal.BUY_CE, open, 110.0).isEmpty())
    }
}
