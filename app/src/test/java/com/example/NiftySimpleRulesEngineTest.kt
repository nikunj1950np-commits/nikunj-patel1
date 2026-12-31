package com.example

import com.example.domain.engine.NiftySimpleRulesEngine as E
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NiftySimpleRulesEngineTest {

    private fun base(
        spot: Double = 25_200.0,
        vwap: Double = 25_100.0,
        ema9: Double = 25_300.0,
        ema21: Double = 25_250.0,
        rsi: Double = 60.0,
        macd: Double = 10.0,
        orh: Double = 25_150.0,
        orl: Double = 25_050.0,
        open: Double = 25_180.0,
        close: Double = 25_200.0,
        volume: Double = 200.0,
        avgVolume: Double = 100.0,
        minute: Int = 11 * 60,
        expiry: Boolean = false,
        premium: Double = 120.0,
        tradesToday: Int = 0,
        dayPnl: Double = 0.0
    ) = E.Inputs(
        minuteOfDayIst = minute, isExpiryDay = expiry, spot = spot, vwap = vwap,
        ema9 = ema9, ema21 = ema21, rsi14 = rsi, macdHist = macd,
        openingRangeHigh = orh, openingRangeLow = orl, candleOpen = open, candleClose = close,
        candleVolume = volume, avgVolume = avgVolume, premium = premium, lotSize = 75,
        capital = 300_000.0, tradesToday = tradesToday, dayPnlPct = dayPnl
    )

    @Test
    fun allBullishFactorsGiveCe() {
        val d = E.evaluate(base())
        assertEquals(E.Action.CE, d.action)
        assertEquals(4, d.score)
        assertEquals(1, d.lots)
    }

    @Test
    fun allBearishFactorsGivePeNeverShort() {
        val d = E.evaluate(base(spot = 25_000.0, close = 25_000.0, open = 25_080.0, ema9 = 25_200.0, ema21 = 25_250.0,
            rsi = 40.0, macd = -10.0, vwap = 25_100.0, orh = 25_150.0, orl = 25_050.0))
        assertEquals(E.Action.PE, d.action)
        assertTrue(d.score <= -3)
    }

    @Test
    fun mixedFactorsStayWait() {
        val d = E.evaluate(base(rsi = 50.0, macd = 10.0, volume = 50.0))
        assertEquals(E.Action.WAIT, d.action)
    }

    @Test
    fun outsideWindowExpiryAndTradeLimitBlock() {
        assertEquals(E.Action.WAIT, E.evaluate(base(minute = 9 * 60 + 10)).action)
        assertEquals(E.Action.WAIT, E.evaluate(base(minute = 14 * 60 + 45)).action)
        assertEquals(E.Action.WAIT, E.evaluate(base(expiry = true)).action)
        assertEquals(E.Action.WAIT, E.evaluate(base(tradesToday = 2)).action)
    }

    @Test
    fun dailyLossLimitStopsTrading() {
        val d = E.evaluate(base(dayPnl = -2.0))
        assertEquals(E.Action.WAIT, d.action)
        assertTrue(d.reasons.any { it.contains("Daily loss limit") })
    }

    @Test
    fun stopAndTargetUseTwentyFiveAndFiftyPercentWithTwoToOneRatio() {
        val d = E.evaluate(base(premium = 120.0))
        assertEquals(90.0, d.stopLossPremium!!, 0.0001)
        assertEquals(180.0, d.target1Premium!!, 0.0001)
        val risk = 120.0 - d.stopLossPremium!!
        val reward = d.target1Premium!! - 120.0
        assertEquals(2.0, reward / risk, 0.0001)
    }

    @Test
    fun riskTooSmallForOneLotReturnsWaitWithReason() {
        // 3,00,000 * 1% = 3000; premium 120 -> risk per unit 30 -> 100 units -> 1 lot of 75: allowed
        assertEquals(E.Action.CE, E.evaluate(base(premium = 120.0)).action)
        // 2,00,000 * 1% = 2000 -> 66 units < 75: cannot buy one lot
        val small = E.evaluate(base(premium = 120.0).copy(capital = 200_000.0))
        assertEquals(E.Action.WAIT, small.action)
        assertNull(small.stopLossPremium)
        assertTrue(small.reasons.first().contains("cannot buy one lot"))
    }
}
