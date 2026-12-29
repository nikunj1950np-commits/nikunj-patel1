package com.example

import com.example.domain.engine.TradePlanningEngine
import com.example.domain.engine.TradePlanningEngine.ExitSignal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class TradePlanningEngineTest {

    private fun ist(hour: Int, minute: Int) = ZonedDateTime.of(2026, 12, 29, hour, minute, 0, 0, ZoneId.of("Asia/Kolkata"))
        .toInstant().toEpochMilli()

    // ---------- Position plan (Risk Manager + Budget Manager) ----------

    @Test
    fun `position plan is withheld when premium is not LIVE`() {
        val plan = TradePlanningEngine.buildPositionPlan(
            premium = 100.0, premiumIsLive = false, lotSize = 75,
            capital = 500_000.0, riskPct = 1.0, stopLossPct = 30.0
        )
        assertFalse(plan.isAvailable)
        assertEquals(0, plan.recommendedLots)
        assertEquals(0.0, plan.capitalUsed, 0.0)
    }

    @Test
    fun `position plan sizes lots by the smaller of risk and budget`() {
        // cost/lot = 100*75 = 7,500 ; risk/lot at 30% SL = 2,250 ; max risk = 1% of 5,00,000 = 5,000
        // lots by risk = 2 ; lots by budget = 66 -> recommended 2
        val plan = TradePlanningEngine.buildPositionPlan(
            premium = 100.0, premiumIsLive = true, lotSize = 75,
            capital = 500_000.0, riskPct = 1.0, stopLossPct = 30.0
        )
        assertTrue(plan.isAvailable)
        assertEquals(2, plan.recommendedLots)
        assertEquals(15_000.0, plan.capitalUsed, 0.001)
        assertEquals(485_000.0, plan.capitalLeft, 0.001)
    }

    @Test
    fun `position plan refuses a trade when the risk budget cannot cover one lot`() {
        // max risk = 1% of 2,00,000 = 2,000 < risk/lot 2,250 -> 0 lots, do not take the trade
        val plan = TradePlanningEngine.buildPositionPlan(
            premium = 100.0, premiumIsLive = true, lotSize = 75,
            capital = 200_000.0, riskPct = 1.0, stopLossPct = 30.0
        )
        assertFalse(plan.isAvailable)
        assertEquals(0, plan.recommendedLots)
        assertEquals(0.0, plan.capitalUsed, 0.0)
    }

    @Test
    fun `position plan rejects invalid inputs instead of guessing`() {
        val noLot = TradePlanningEngine.buildPositionPlan(100.0, true, null, 500_000.0, 1.0, 30.0)
        assertFalse(noLot.isAvailable)
        val zeroCapital = TradePlanningEngine.buildPositionPlan(100.0, true, 75, 0.0, 1.0, 30.0)
        assertFalse(zeroCapital.isAvailable)
        val badRisk = TradePlanningEngine.buildPositionPlan(100.0, true, 75, 500_000.0, 0.0, 30.0)
        assertFalse(badRisk.isAvailable)
        val badSl = TradePlanningEngine.buildPositionPlan(100.0, true, 75, 500_000.0, 1.0, 100.0)
        assertFalse(badSl.isAvailable)
    }

    // ---------- Entry / Exit timer ----------

    @Test
    fun `exit signal is STOP_LOSS_HIT at or below the stop-loss premium`() {
        // entry 100, SL 30% -> stop 70
        val plan = TradePlanningEngine.buildExitPlan(
            entryPremium = 100.0, currentPremium = 70.0, premiumIsLive = true,
            stopLossPct = 30.0, targetPct = 50.0, nowEpochMs = ist(11, 0)
        )
        assertTrue(plan.isAvailable)
        assertEquals(70.0, plan.stopLossPremium, 0.001)
        assertEquals(ExitSignal.STOP_LOSS_HIT, plan.signal)
    }

    @Test
    fun `exit signal is TARGET_HIT at or above the target premium`() {
        // entry 100, target 50% -> 150
        val plan = TradePlanningEngine.buildExitPlan(
            entryPremium = 100.0, currentPremium = 150.0, premiumIsLive = true,
            stopLossPct = 30.0, targetPct = 50.0, nowEpochMs = ist(11, 0)
        )
        assertEquals(ExitSignal.TARGET_HIT, plan.signal)
    }

    @Test
    fun `exit signal is HOLD between stop-loss and target, with P and L`() {
        val plan = TradePlanningEngine.buildExitPlan(
            entryPremium = 100.0, currentPremium = 110.0, premiumIsLive = true,
            stopLossPct = 30.0, targetPct = 50.0, nowEpochMs = ist(11, 0)
        )
        assertEquals(ExitSignal.HOLD, plan.signal)
        assertEquals(10.0, plan.pnlPct!!, 0.001)
    }

    @Test
    fun `exit plan is withheld without a LIVE premium`() {
        val plan = TradePlanningEngine.buildExitPlan(
            entryPremium = 100.0, currentPremium = 40.0, premiumIsLive = false,
            stopLossPct = 30.0, targetPct = 50.0, nowEpochMs = ist(11, 0)
        )
        assertFalse(plan.isAvailable)
        assertEquals(ExitSignal.HOLD, plan.signal)
        assertNull(plan.pnlPct)
    }

    @Test
    fun `square-off warning shows in the last 15 minutes before close`() {
        val plan = TradePlanningEngine.buildExitPlan(
            entryPremium = 100.0, currentPremium = 110.0, premiumIsLive = true,
            stopLossPct = 30.0, targetPct = 50.0, nowEpochMs = ist(15, 20)
        )
        assertEquals(10L, plan.minutesToClose)
        assertTrue(plan.squareOffWarning)
    }

    @Test
    fun `no minutes to close after market close`() {
        assertNull(TradePlanningEngine.minutesToMarketClose(ist(16, 0)))
    }
}
