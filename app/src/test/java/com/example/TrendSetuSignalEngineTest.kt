package com.example

import com.example.domain.engine.OhlcvBar
import com.example.domain.engine.TrendSetuSignalEngine as E
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrendSetuSignalEngineTest {

    // 2026-12-31 10:55:00 IST
    private val now = 1_798_694_700L
    private val previous = E.PreviousDay(high = 25_050.0, low = 24_850.0, close = 24_950.0)

    /** Steady trend ending with a candle that closes exactly at [now]. */
    private fun trend(minutes: Int, step: Double, count: Int = 60, lastVolume: Long = 2_000, pullback: Double = 0.5): List<OhlcvBar> {
        var price = 25_100.0
        return (0 until count).map { i ->
            val open = price
            val close = open + if ((count - 1 - i) % 2 == 0) step else -step * pullback
            price = close
            OhlcvBar(
                timestampSec = now - (count - i) * minutes * 60L,
                open = open,
                high = maxOf(open, close) + 2,
                low = minOf(open, close) - 2,
                close = close,
                volume = if (i == count - 1) lastVolume else 1_000
            )
        }
    }

    private fun run(
        step: Double,
        at: Long = now,
        prev: E.PreviousDay = previous,
        trades: Int = 0,
        pnl: Double = 0.0,
        expiry: Boolean = false,
        volume: Long = 2_000,
        pullback: Double = 0.5
    ) = E.evaluate(
        spot3m = trend(3, step, pullback = pullback),
        spot5m = trend(5, step, pullback = pullback),
        spot15m = trend(15, step, pullback = pullback),
        futures5m = trend(5, step, lastVolume = volume, pullback = pullback),
        previousDay = prev,
        nowSec = at,
        tradesToday = trades,
        dayPnlPct = pnl,
        isExpiryDay = expiry
    )

    @Test
    fun strongUptrendGivesCe() {
        val r = run(8.0)
        assertEquals(E.Signal.BUY_CE, r.signal)
        assertEquals(100, r.ceScore)
        assertTrue(r.atmStrike != null && r.atmStrike!! % 50 == 0)
        assertTrue(r.warnings.isEmpty())
    }

    @Test
    fun strongDowntrendGivesPe() {
        val r = run(-8.0, prev = E.PreviousDay(25_550.0, 25_350.0, 25_450.0))
        assertEquals(E.Signal.BUY_PE, r.signal)
        assertEquals(100, r.peScore)
    }

    @Test
    fun priceInsideCprWaits() {
        val r = run(8.0, prev = E.PreviousDay(25_400.0, 25_000.0, 25_350.0))
        assertEquals(E.Signal.WAIT, r.signal)
        assertTrue("Price is inside CPR" in r.reasons)
    }

    @Test
    fun noSignalOutsideTradeTime() {
        val afterThree = now + 5 * 3600
        assertEquals(listOf("No-trade time"), run(8.0, at = afterThree).reasons)
    }

    @Test
    fun dailyLimitsBlockNewSignals() {
        assertEquals(E.Signal.BUY_CE, run(8.0, trades = 1, pnl = -1.9).signal)
        assertEquals(listOf("Max trades reached today"), run(8.0, trades = 2).reasons)
        assertEquals(listOf("Daily loss limit reached"), run(8.0, pnl = -2.0).reasons)
    }

    @Test
    fun lowVolumeOnlyWatches() {
        val r = run(8.0, volume = 900)
        assertEquals(E.Signal.WATCH, r.signal)
        assertTrue("Volume not above average" in r.reasons)
    }

    @Test
    fun stretchedRsiOnlyWatches() {
        val r = run(8.0, pullback = -1.0)
        assertEquals(E.Signal.WATCH, r.signal)
        assertTrue(r.warnings.any { it.startsWith("Reversal risk") })
    }

    @Test
    fun expiryDayWaits() {
        assertEquals(listOf("Expiry day: no new trades"), run(8.0, expiry = true).reasons)
    }

    @Test
    fun lunchTimeWaits() {
        val lunch = now + 90 * 60
        assertEquals(listOf("Lunch time: no new trades"), run(8.0, at = lunch).reasons)
    }

    @Test
    fun openingRangeUsesFirstFifteenMinutes() {
        val bars = trend(5, 8.0)
        val firstThree = bars.subList(bars.size - 20, bars.size - 17)
        val range = E.openingRange(bars, now)!!
        assertEquals(firstThree.maxOf { it.high }, range.high, 0.001)
        assertEquals(firstThree.minOf { it.low }, range.low, 0.001)
    }

    @Test
    fun lotsStayWithinOnePercentRisk() {
        // Stop is 20 points on a 100 premium, so one 65-quantity lot risks 1,300.
        assertEquals(1, E.lots(capital = 200_000.0, entryPremium = 100.0, lotSize = 65))
        assertEquals(0, E.lots(capital = 100_000.0, entryPremium = 100.0, lotSize = 65))
    }

    @Test
    fun oldCandlesWait() {
        val r = run(8.0, at = now + 30 * 60)
        assertEquals(listOf("Stale data"), r.reasons)
        assertNull(r.atmStrike)
    }

    @Test
    fun levelsAndPremiumExits() {
        val lv = E.levels(E.PreviousDay(110.0, 90.0, 106.0))
        assertEquals(100.0, lv.cprBottom, 0.001)
        assertEquals(104.0, lv.cprTop, 0.001)
        assertEquals(114.0, lv.r1, 0.001)
        assertEquals(94.0, lv.s1, 0.001)
        assertEquals(80.0, E.stopLoss(100.0), 0.001)
        assertEquals(140.0, E.target(100.0), 0.001)
    }
}
