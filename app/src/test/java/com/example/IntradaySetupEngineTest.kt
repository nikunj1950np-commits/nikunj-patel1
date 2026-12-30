package com.example

import com.example.domain.engine.CheckStatus
import com.example.domain.engine.IntradaySetupEngine
import com.example.domain.engine.IntradaySetupInputs
import com.example.domain.engine.OhlcvBar
import com.example.domain.engine.SetupSide
import com.example.domain.engine.SetupVerdict
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class IntradaySetupEngineTest {

    private val ist = ZoneId.of("Asia/Kolkata")

    private fun istSec(y: Int, mo: Int, d: Int, h: Int, mi: Int): Long =
        ZonedDateTime.of(y, mo, d, h, mi, 0, 0, ist).toEpochSecond()

    private fun bar(sec: Long, o: Double, h: Double, l: Double, c: Double, v: Long = 1_000L) =
        OhlcvBar(sec, o, h, l, c, v)

    // Previous 25 trading days: close rises 151 -> 175. Last day (2026-12-29): H 180, L 170, C 175.
    private val dailyBars: List<OhlcvBar> = (0..24).map { i ->
        val c = 151.0 + i
        bar(istSec(2026, 12, 29, 15, 30) - (24 - i) * 86_400L, c - 1, c + 5, c - 5, c, 1_000_000L)
    }

    // Earlier intraday history on 2026-12-29: closes rise 150 -> 170 (enough for EMA 21 and Supertrend).
    private val history: List<OhlcvBar> = (0..25).map { i ->
        val c = 150.0 + 0.8 * i
        bar(istSec(2026, 12, 29, 10, 0) + i * 300L, c - 0.3, c + 0.5, c - 0.5, c)
    }

    // Today's opening range (09:15–09:30): ORH 177, ORL 174.
    private val openingBars: List<OhlcvBar> = listOf(
        bar(istSec(2026, 12, 30, 9, 15), 175.5, 177.0, 175.0, 176.0),
        bar(istSec(2026, 12, 30, 9, 20), 176.0, 177.0, 174.0, 176.0),
        bar(istSec(2026, 12, 30, 9, 25), 176.0, 176.0, 175.0, 176.0)
    )

    private val nowAt10Ist = istSec(2026, 12, 30, 10, 0) * 1000L

    private fun inputs(
        spot: Double? = 178.0,
        nowMs: Long = nowAt10Ist,
        marketOpen: Boolean = true,
        expiry: String? = "2027-01-05",
        bars: List<OhlcvBar> = history + openingBars
    ) = IntradaySetupInputs(
        nowEpochMs = nowMs,
        spot = spot,
        marketOpen = marketOpen,
        bars = bars,
        dailyBars = dailyBars,
        expiryDate = expiry
    )

    private fun statusOf(result: com.example.domain.engine.IntradaySetupResult, name: String): CheckStatus =
        result.checks.first { it.name == name }.status

    private fun describe(result: com.example.domain.engine.IntradaySetupResult) =
        result.checks.joinToString(" | ") { "${it.name}=${it.status}: ${it.detail}" }

    @Test
    fun `all checks pass gives READY for CE`() {
        val result = IntradaySetupEngine.evaluate(inputs(), SetupSide.CE)
        assertEquals(describe(result), SetupVerdict.READY, result.verdict)
        assertEquals(describe(result), 8, result.passCount)
    }

    @Test
    fun `spot just below previous day high gives WAIT because resistance is close`() {
        val result = IntradaySetupEngine.evaluate(inputs(spot = 179.9), SetupSide.CE)
        assertEquals(describe(result), SetupVerdict.WAIT, result.verdict)
        assertEquals(describe(result), CheckStatus.FAIL, statusOf(result, "Pivot and PDH / PDL"))
    }

    @Test
    fun `entry before 09_30 is AVOID`() {
        val early = istSec(2026, 12, 30, 9, 20) * 1000L
        val result = IntradaySetupEngine.evaluate(inputs(nowMs = early), SetupSide.CE)
        assertEquals(describe(result), SetupVerdict.AVOID, result.verdict)
        assertEquals(describe(result), CheckStatus.FAIL, statusOf(result, "Entry window"))
    }

    @Test
    fun `entry after 14_30 is AVOID`() {
        val late = istSec(2026, 12, 30, 14, 45) * 1000L
        val result = IntradaySetupEngine.evaluate(inputs(nowMs = late), SetupSide.CE)
        assertEquals(describe(result), SetupVerdict.AVOID, result.verdict)
    }

    @Test
    fun `expiry day is AVOID`() {
        val result = IntradaySetupEngine.evaluate(inputs(expiry = "2026-12-30"), SetupSide.CE)
        assertEquals(describe(result), SetupVerdict.AVOID, result.verdict)
    }

    @Test
    fun `market closed is AVOID`() {
        val result = IntradaySetupEngine.evaluate(inputs(marketOpen = false), SetupSide.CE)
        assertEquals(describe(result), SetupVerdict.AVOID, result.verdict)
    }

    @Test
    fun `missing spot gives WAIT with price checks UNKNOWN, never PASS`() {
        val result = IntradaySetupEngine.evaluate(inputs(spot = null), SetupSide.CE)
        assertEquals(describe(result), SetupVerdict.WAIT, result.verdict)
        assertEquals(describe(result), CheckStatus.UNKNOWN, statusOf(result, "Opening range breakout"))
        assertEquals(describe(result), CheckStatus.UNKNOWN, statusOf(result, "VWAP side"))
    }

    @Test
    fun `too little history gives EMA UNKNOWN and WAIT`() {
        val result = IntradaySetupEngine.evaluate(inputs(bars = openingBars), SetupSide.CE)
        assertEquals(describe(result), CheckStatus.UNKNOWN, statusOf(result, "EMA 9 / EMA 21"))
        assertEquals(describe(result), SetupVerdict.WAIT, result.verdict)
    }

    @Test
    fun `PE against a bullish EMA trend is WAIT, not READY`() {
        val result = IntradaySetupEngine.evaluate(inputs(spot = 172.0), SetupSide.PE)
        assertEquals(describe(result), CheckStatus.FAIL, statusOf(result, "EMA 9 / EMA 21"))
        assertEquals(describe(result), SetupVerdict.WAIT, result.verdict)
    }
}
