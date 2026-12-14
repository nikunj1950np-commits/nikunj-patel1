package com.example

import com.example.domain.engine.OhlcvBar
import com.example.domain.engine.TechnicalIndicatorEngine
import com.example.domain.engine.TechnicalIndicatorEngine.MarketStructureState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

class TechnicalIndicatorFix2bStep1Test {

    private fun istMs(dateTime: String): Long =
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("Asia/Kolkata")
        }.parse(dateTime)!!.time

    private fun makeBarsFromHighLow(
        sessionStartMs: Long,
        timeframeMinutes: Int,
        highs: List<Double>,
        lows: List<Double>,
        volume: Long = 10_000L
    ): List<OhlcvBar> {
        require(highs.size == lows.size)
        val intervalSec = timeframeMinutes * 60L
        val startSec = sessionStartMs / 1000L
        return highs.indices.map { i ->
            val h = highs[i]
            val l = lows[i]
            val mid = (h + l) / 2.0
            val halfBody = (h - l) * 0.15
            OhlcvBar(
                timestampSec = startSec + i * intervalSec,
                open = mid - halfBody,
                high = h,
                low = l,
                close = mid + halfBody,
                volume = volume
            )
        }
    }

    /**
     * Generates a clean HH/HL sequence of [count] bars (>= 12):
     * SH1 at index 2 (24150), SL1 at index 4 (24020), SH2 at index 6 (24280), SL2 at index 8 (24090).
     * Additional trailing bars oscillate modestly without forming conflicting lower pivots.
     */
    private fun makeHhHlBars(
        sessionStartMs: Long,
        timeframeMinutes: Int,
        count: Int
    ): List<OhlcvBar> {
        if (count < 9) {
            val highs = (0 until count).map { 24100.0 + it * 5.0 }
            val lows = (0 until count).map { 24050.0 + it * 5.0 }
            return makeBarsFromHighLow(sessionStartMs, timeframeMinutes, highs, lows)
        }
        val highs = MutableList(count) { 24200.0 }
        val lows = MutableList(count) { 24100.0 }
        // Pivot 1 High (index 2) and Pivot 1 Low (index 4)
        highs[0] = 24080.0; lows[0] = 24040.0
        highs[1] = 24110.0; lows[1] = 24050.0
        highs[2] = 24150.0; lows[2] = 24070.0
        highs[3] = 24100.0; lows[3] = 24045.0
        highs[4] = 24090.0; lows[4] = 24020.0
        // Pivot 2 High (index 6) and Pivot 2 Low (index 8)
        highs[5] = 24200.0; lows[5] = 24080.0
        highs[6] = 24280.0; lows[6] = 24120.0
        highs[7] = 24210.0; lows[7] = 24105.0
        highs[8] = 24190.0; lows[8] = 24090.0
        for (k in 9 until count) {
            highs[k] = 24192.0 + (k - 9) * 1.0
            lows[k] = 24095.0 + (k - 9) * 1.0
        }
        return makeBarsFromHighLow(sessionStartMs, timeframeMinutes, highs, lows)
    }

    /**
     * Generates a clean LH/LL sequence of [count] bars (>= 12):
     * SH1 at index 2 (24300), SL1 at index 4 (24100), SH2 at index 6 (24210), SL2 at index 8 (24010).
     */
    private fun makeLhLlBars(
        sessionStartMs: Long,
        timeframeMinutes: Int,
        count: Int
    ): List<OhlcvBar> {
        if (count < 9) {
            val highs = (0 until count).map { 24200.0 - it * 5.0 }
            val lows = (0 until count).map { 24150.0 - it * 5.0 }
            return makeBarsFromHighLow(sessionStartMs, timeframeMinutes, highs, lows)
        }
        val highs = MutableList(count) { 24140.0 }
        val lows = MutableList(count) { 24070.0 }
        highs[0] = 24220.0; lows[0] = 24140.0
        highs[1] = 24260.0; lows[1] = 24160.0
        highs[2] = 24300.0; lows[2] = 24180.0
        highs[3] = 24220.0; lows[3] = 24130.0
        highs[4] = 24190.0; lows[4] = 24100.0
        highs[5] = 24200.0; lows[5] = 24120.0
        highs[6] = 24210.0; lows[6] = 24110.0
        highs[7] = 24140.0; lows[7] = 24050.0
        highs[8] = 24120.0; lows[8] = 24010.0
        for (k in 9 until count) {
            highs[k] = 24118.0 - (k - 9) * 1.0
            lows[k] = 24015.0 + (k - 9) * 1.0
        }
        return makeBarsFromHighLow(sessionStartMs, timeframeMinutes, highs, lows)
    }

    // =========================================================================
    // A & B. SUPPORTED TIMEFRAMES, MINIMUM THRESHOLDS & UNSUPPORTED TIMEFRAMES
    // =========================================================================

    @Test
    fun `supported timeframes meet exact minimum thresholds and reject one below minimum`() {
        val sessionStart = istMs("2026-12-04 09:15:00")
        val thresholds = listOf(
            1 to 35,
            3 to 35,
            5 to 20,
            10 to 15,
            15 to 12
        )

        for ((tf, minBars) in thresholds) {
            val validBars = makeHhHlBars(sessionStart, tf, minBars)
            val validNow = (validBars.last().timestampSec * 1000L) + tf * 60_000L + 60_000L
            val ok = TechnicalIndicatorEngine.classifyMarketStructureWithResult(validBars, tf, validNow)
            assertEquals("Expected HH/HL at exact min=$minBars for ${tf}m", MarketStructureState.HIGHER_HIGH_HIGHER_LOW, ok.state)
            assertEquals(minBars, ok.sessionBarCount)
            assertTrue(ok.swingHighCount >= 2)
            assertTrue(ok.swingLowCount >= 2)

            val shortBars = makeHhHlBars(sessionStart, tf, minBars - 1)
            val shortNow = (shortBars.last().timestampSec * 1000L) + tf * 60_000L + 60_000L
            val fail = TechnicalIndicatorEngine.classifyMarketStructureWithResult(shortBars, tf, shortNow)
            assertEquals("Expected MIXED_OR_UNCONFIRMED below min=$minBars for ${tf}m", MarketStructureState.MIXED_OR_UNCONFIRMED, fail.state)
            assertEquals("INSUFFICIENT_CONFIRMED_BARS", fail.reason)
        }
    }

    @Test
    fun `valid 15m session up to 25 candles classifies HH_HL and LH_LL`() {
        val sessionStart = istMs("2026-12-04 09:15:00")
        val bars25HhHl = makeHhHlBars(sessionStart, 15, 25)
        val nowAfterClose = istMs("2026-12-04 15:31:00")
        val hhRes = TechnicalIndicatorEngine.classifyMarketStructureWithResult(bars25HhHl, 15, nowAfterClose)
        assertEquals(MarketStructureState.HIGHER_HIGH_HIGHER_LOW, hhRes.state)
        assertEquals(25, hhRes.sessionBarCount)

        val bars25LhLl = makeLhLlBars(sessionStart, 15, 25)
        val lhRes = TechnicalIndicatorEngine.classifyMarketStructureWithResult(bars25LhLl, 15, nowAfterClose)
        assertEquals(MarketStructureState.LOWER_HIGH_LOWER_LOW, lhRes.state)
        assertEquals(25, lhRes.sessionBarCount)
    }

    @Test
    fun `unsupported timeframes fail closed with explicit reason`() {
        val sessionStart = istMs("2026-12-04 09:15:00")
        val now = istMs("2026-12-04 15:20:00")
        for (tf in listOf(0, 2, 30, 60, 240, 1440)) {
            val bars = makeHhHlBars(sessionStart, 15, 12)
            val res = TechnicalIndicatorEngine.classifyMarketStructureWithResult(bars, tf, now)
            assertEquals(MarketStructureState.MIXED_OR_UNCONFIRMED, res.state)
            assertTrue("Expected UNSUPPORTED_STRUCTURE_TIMEFRAME for ${tf}m, got ${res.reason}", res.reason.startsWith("UNSUPPORTED_STRUCTURE_TIMEFRAME"))
        }
    }

    // =========================================================================
    // A. CURRENT-SESSION DATE ISOLATION & HISTORICAL SESSION ANCHOR
    // =========================================================================

    @Test
    fun `previous session candles and pre-0915 candles never contaminate current session pivots`() {
        val prevSessionStart = istMs("2026-12-03 09:15:00")
        val currSessionStart = istMs("2026-12-04 09:15:00")
        val preMarketBar = makeBarsFromHighLow(istMs("2026-12-04 09:00:00"), 15, listOf(25000.0), listOf(24900.0))

        // Previous day is strongly bearish LH/LL; current day is cleanly bullish HH/HL with 14 bars
        val prevDayLhLl = makeLhLlBars(prevSessionStart, 15, 25)
        val currDayHhHl = makeHhHlBars(currSessionStart, 15, 14)
        val combined = prevDayLhLl + preMarketBar + currDayHhHl
        val nowMs = (currDayHhHl.last().timestampSec * 1000L) + 15 * 60_000L + 60_000L

        val res = TechnicalIndicatorEngine.classifyMarketStructureWithResult(combined, 15, nowMs)
        assertEquals(MarketStructureState.HIGHER_HIGH_HIGHER_LOW, res.state)
        assertEquals(14, res.sessionBarCount)
    }

    @Test
    fun `previous session candles alone or with insufficient today bars fail closed`() {
        val prevSessionStart = istMs("2026-12-03 09:15:00")
        val currSessionStart = istMs("2026-12-04 09:15:00")

        val prevDayOnly = makeHhHlBars(prevSessionStart, 15, 25)
        val nowToday = istMs("2026-12-04 12:30:00")
        val missingRes = TechnicalIndicatorEngine.classifyMarketStructureWithResult(prevDayOnly, 15, nowToday)
        assertEquals(MarketStructureState.MIXED_OR_UNCONFIRMED, missingRes.state)
        assertEquals("CURRENT_SESSION_BARS_MISSING", missingRes.reason)

        // 25 prev-day bars + only 8 today bars (< 12 min for 15m) must fail closed
        val todayShort = makeHhHlBars(currSessionStart, 15, 8)
        val nowShort = (todayShort.last().timestampSec * 1000L) + 15 * 60_000L + 60_000L
        val shortRes = TechnicalIndicatorEngine.classifyMarketStructureWithResult(prevDayOnly + todayShort, 15, nowShort)
        assertEquals(MarketStructureState.MIXED_OR_UNCONFIRMED, shortRes.state)
        assertEquals("INSUFFICIENT_CONFIRMED_BARS", shortRes.reason)
    }

    @Test
    fun `historical session anchor works deterministically and invalid nowEpochMs fails closed`() {
        val histStart = istMs("2025-11-14 09:15:00")
        val histBars = makeLhLlBars(histStart, 15, 16)
        val histNow = (histBars.last().timestampSec * 1000L) + 15 * 60_000L + 60_000L

        val ok = TechnicalIndicatorEngine.classifyMarketStructureWithResult(histBars, 15, histNow)
        assertEquals(MarketStructureState.LOWER_HIGH_LOWER_LOW, ok.state)
        assertEquals(16, ok.sessionBarCount)

        val invalidZero = TechnicalIndicatorEngine.classifyMarketStructureWithResult(histBars, 15, 0L)
        assertEquals(MarketStructureState.MIXED_OR_UNCONFIRMED, invalidZero.state)
        assertTrue(invalidZero.reason.startsWith("INVALID_SESSION_TIMESTAMP"))
    }

    // =========================================================================
    // D. MIXED STRUCTURE & TWO-PASS CONSECUTIVE PLATEAU PIVOT RULES
    // =========================================================================

    @Test
    fun `mixed pivots HH_LL or equal pivots classify as MIXED_OR_UNCONFIRMED`() {
        val sessionStart = istMs("2026-12-04 09:15:00")
        // SH2 > SH1 (24280 > 24150) BUT SL2 < SL1 (24000 < 24020) => broadening/mixed
        val highs = MutableList(14) { 24120.0 }
        val lows = MutableList(14) { 24070.0 }
        highs[1] = 24110.0; lows[1] = 24050.0
        highs[2] = 24150.0; lows[2] = 24070.0 // SH1
        highs[3] = 24100.0; lows[3] = 24045.0
        highs[4] = 24090.0; lows[4] = 24020.0 // SL1
        highs[5] = 24200.0; lows[5] = 24060.0
        highs[6] = 24280.0; lows[6] = 24110.0 // SH2 > SH1
        highs[7] = 24180.0; lows[7] = 24040.0
        highs[8] = 24160.0; lows[8] = 24000.0 // SL2 < SL1
        val bars = makeBarsFromHighLow(sessionStart, 15, highs, lows)
        val nowMs = (bars.last().timestampSec * 1000L) + 15 * 60_000L + 60_000L

        val res = TechnicalIndicatorEngine.classifyMarketStructureWithResult(bars, 15, nowMs)
        assertEquals(MarketStructureState.MIXED_OR_UNCONFIRMED, res.state)
        assertEquals("MIXED_OR_EQUAL_SWING_PIVOTS", res.reason)
    }

    @Test
    fun `three-bar equal-high and equal-low plateaus count as exactly one pivot each`() {
        val sessionStart = istMs("2026-12-04 09:15:00")
        val highs = MutableList(16) { 24130.0 }
        val lows = MutableList(16) { 24080.0 }

        // Flat-top 3-bar equal-high plateau at [2..4] = 24160.0 (left=24120 < 24160, right=24140 < 24160)
        highs[0] = 24100.0; lows[0] = 24040.0
        highs[1] = 24120.0; lows[1] = 24050.0
        highs[2] = 24160.0; lows[2] = 24070.0
        highs[3] = 24160.0; lows[3] = 24075.0
        highs[4] = 24160.0; lows[4] = 24070.0
        highs[5] = 24140.0; lows[5] = 24050.0

        // Flat-bottom 3-bar equal-low plateau at [6..8] = 24010.0 (left=24050 > 24010, right=24055 > 24010)
        highs[6] = 24120.0; lows[6] = 24010.0
        highs[7] = 24100.0; lows[7] = 24010.0
        highs[8] = 24130.0; lows[8] = 24010.0
        highs[9] = 24180.0; lows[9] = 24055.0

        // Second higher swing high at [10] = 24250.0 and second higher swing low at [12] = 24065.0
        highs[10] = 24250.0; lows[10] = 24110.0
        highs[11] = 24200.0; lows[11] = 24090.0
        highs[12] = 24160.0; lows[12] = 24065.0
        highs[13] = 24180.0; lows[13] = 24075.0
        highs[14] = 24190.0; lows[14] = 24085.0
        highs[15] = 24200.0; lows[15] = 24095.0

        val bars = makeBarsFromHighLow(sessionStart, 15, highs, lows)
        val nowMs = (bars.last().timestampSec * 1000L) + 15 * 60_000L + 60_000L

        val res = TechnicalIndicatorEngine.classifyMarketStructureWithResult(bars, 15, nowMs)
        assertEquals(MarketStructureState.HIGHER_HIGH_HIGHER_LOW, res.state)
        assertEquals("3-bar equal-high plateau + 1 SH must yield exactly 2 SHs", 2, res.swingHighCount)
        assertEquals("3-bar equal-low plateau + 1 SL must yield exactly 2 SLs", 2, res.swingLowCount)
    }

    @Test
    fun `single three-bar plateau alone does not double-count into two pivots`() {
        val sessionStart = istMs("2026-12-04 09:15:00")
        // Monotonic rise into 1 flat-top 3-bar plateau and gentle step down, only 1 SH and 0 interior SLs
        val highs = MutableList(14) { 24100.0 }
        val lows = MutableList(14) { 24050.0 }
        highs[4] = 24110.0; highs[5] = 24150.0; highs[6] = 24150.0; highs[7] = 24150.0; highs[8] = 24110.0
        // No lower valleys except flat 24050 -> 0 swing lows
        val bars = makeBarsFromHighLow(sessionStart, 15, highs, lows)
        val nowMs = (bars.last().timestampSec * 1000L) + 15 * 60_000L + 60_000L

        val res = TechnicalIndicatorEngine.classifyMarketStructureWithResult(bars, 15, nowMs)
        assertEquals(MarketStructureState.MIXED_OR_UNCONFIRMED, res.state)
        assertEquals(1, res.swingHighCount)
        assertEquals(0, res.swingLowCount)
        assertEquals("INSUFFICIENT_CONFIRMED_PIVOTS", res.reason)
    }

    @Test
    fun `boundary plateaus at start or end and stronger outside neighbours are rejected`() {
        val sessionStart = istMs("2026-12-04 09:15:00")
        val highs = MutableList(14) { 24120.0 }
        val lows = MutableList(14) { 24060.0 }

        // Beginning boundary equal-high plateau [0..2] = 24300 -> no left outside neighbour -> discarded
        highs[0] = 24300.0; highs[1] = 24300.0; highs[2] = 24300.0
        // Staircase equal-high plateau [4..6] = 24180 followed by stronger right neighbour [7] = 24220 -> [4..6] rejected
        highs[3] = 24140.0
        highs[4] = 24180.0; highs[5] = 24180.0; highs[6] = 24180.0
        highs[7] = 24220.0 // Only 1 valid interior peak (at 7)
        highs[8] = 24150.0
        // Ending boundary equal-high plateau [11..13] = 24350 -> no right outside neighbour -> discarded
        highs[11] = 24350.0; highs[12] = 24350.0; highs[13] = 24350.0

        // Valid lows at index 3 and 9 just so lows >= 2
        lows[3] = 24020.0
        lows[9] = 24030.0

        val bars = makeBarsFromHighLow(sessionStart, 15, highs, lows)
        val nowMs = (bars.last().timestampSec * 1000L) + 15 * 60_000L + 60_000L

        val res = TechnicalIndicatorEngine.classifyMarketStructureWithResult(bars, 15, nowMs)
        assertEquals(MarketStructureState.MIXED_OR_UNCONFIRMED, res.state)
        assertEquals("Only index 7 is a valid swing high", 1, res.swingHighCount)
        assertEquals("INSUFFICIENT_CONFIRMED_PIVOTS", res.reason)
    }

    @Test
    fun `forming candle exclusion prevents unconfirmed 12th bar from passing 15m structure`() {
        val sessionStart = istMs("2026-12-04 09:15:00")
        val bars12 = makeHhHlBars(sessionStart, 15, 12)
        // 12th bar starts at 12:00:00 and closes at 12:15:00. At 12:10:00, 12th bar is still forming -> only 11 closed (< 12)
        val midFormingNow = istMs("2026-12-04 12:10:00")
        val resForming = TechnicalIndicatorEngine.classifyMarketStructureWithResult(bars12, 15, midFormingNow)
        assertEquals(MarketStructureState.MIXED_OR_UNCONFIRMED, resForming.state)
        assertEquals("INSUFFICIENT_CONFIRMED_BARS", resForming.reason)

        // With 13 bars at 12:20:00, first 12 bars are closed and 13th is excluded -> passes with 12 session bars!
        val bars13 = makeHhHlBars(sessionStart, 15, 13)
        val after12CloseNow = istMs("2026-12-04 12:20:00")
        val res12Confirmed = TechnicalIndicatorEngine.classifyMarketStructureWithResult(bars13, 15, after12CloseNow)
        assertEquals(MarketStructureState.HIGHER_HIGH_HIGHER_LOW, res12Confirmed.state)
        assertEquals(12, res12Confirmed.sessionBarCount)
    }

    // =========================================================================
    // E. MACD WARMUP REPRESENTATION & SERIES INTEGRITY
    // =========================================================================

    @Test
    fun `valid calculateMacdSeries passes validateMacdSeriesIntegrity with expected NaN warmup`() {
        val closes = (0 until 40).map { 24000.0 + it * 5.0 + (it % 3) * 2.0 }
        val series = TechnicalIndicatorEngine.calculateMacdSeries(closes)

        assertEquals(40, series.macdLine.size)
        assertEquals(40, series.signalLine.size)
        assertEquals(40, series.histogram.size)
        // Verify expected warmup layout: 0..24 NaN all, 25..32 finite macd + NaN sig/hist, 33..39 all finite
        assertTrue(series.macdLine[24].isNaN())
        assertTrue(series.macdLine[25].isFinite())
        assertTrue(series.signalLine[32].isNaN())
        assertTrue(series.signalLine[33].isFinite())
        assertTrue(series.histogram[33].isFinite())

        assertTrue(TechnicalIndicatorEngine.validateMacdSeriesIntegrity(closes, series))
    }

    @Test
    fun `macd integrity rejects NaN or Infinity in closes or converged arrays or warmup corruption`() {
        val closes = (0 until 40).map { 24000.0 + it * 4.0 }
        val validSeries = TechnicalIndicatorEngine.calculateMacdSeries(closes)

        // 1. NaN / Infinity in closes
        val nanCloses = closes.toMutableList().also { it[5] = Double.NaN }
        assertFalse(TechnicalIndicatorEngine.validateMacdSeriesIntegrity(nanCloses, validSeries))
        val infCloses = closes.toMutableList().also { it[36] = Double.POSITIVE_INFINITY }
        assertFalse(TechnicalIndicatorEngine.validateMacdSeriesIntegrity(infCloses, validSeries))

        // 2. NaN / Infinity in converged MACD / Signal / Histogram (e.g. index 35)
        val nanConvMacd = validSeries.copy(
            macdLine = validSeries.macdLine.toMutableList().also { it[35] = Double.NaN }
        )
        assertFalse(TechnicalIndicatorEngine.validateMacdSeriesIntegrity(closes, nanConvMacd))

        val infConvHist = validSeries.copy(
            histogram = validSeries.histogram.toMutableList().also { it[36] = Double.NEGATIVE_INFINITY }
        )
        assertFalse(TechnicalIndicatorEngine.validateMacdSeriesIntegrity(closes, infConvHist))

        // 3. Unexpected values in warmup window (0..24 should be NaN; 25..32 sig/hist should be NaN)
        val corruptWarmupMacd = validSeries.copy(
            macdLine = validSeries.macdLine.toMutableList().also { it[10] = 0.0 }
        )
        assertFalse(TechnicalIndicatorEngine.validateMacdSeriesIntegrity(closes, corruptWarmupMacd))

        val corruptWarmupSig = validSeries.copy(
            signalLine = validSeries.signalLine.toMutableList().also { it[28] = 1.25 }
        )
        assertFalse(TechnicalIndicatorEngine.validateMacdSeriesIntegrity(closes, corruptWarmupSig))

        val missingWarmupMacd = validSeries.copy(
            macdLine = validSeries.macdLine.toMutableList().also { it[28] = Double.NaN }
        )
        assertFalse(TechnicalIndicatorEngine.validateMacdSeriesIntegrity(closes, missingWarmupMacd))

        // 4. Array-length mismatch
        val shortHist = validSeries.copy(histogram = validSeries.histogram.drop(1))
        assertFalse(TechnicalIndicatorEngine.validateMacdSeriesIntegrity(closes, shortHist))

        // 5. Mathematical inconsistency |(macd - signal) - hist| > 1e-4
        val badMath = validSeries.copy(
            histogram = validSeries.histogram.toMutableList().also { it[38] = it[38] + 0.05 }
        )
        assertFalse(TechnicalIndicatorEngine.validateMacdSeriesIntegrity(closes, badMath))

        // 6. Insufficient closes (< 35)
        val shortCloses = closes.take(34)
        assertFalse(TechnicalIndicatorEngine.validateMacdSeriesIntegrity(shortCloses, TechnicalIndicatorEngine.calculateMacdSeries(shortCloses)))
    }

    // =========================================================================
    // C. FIX 2A PUBLIC VALIDATOR STILL REQUIRES 35 BARS (MULTI-SESSION 15M OK)
    // =========================================================================

    @Test
    fun `fix 2A public validateIntradayBarSeries still enforces 35-bar minimum while accepting multi-session 15m`() {
        val day1Start = istMs("2026-12-03 09:15:00")
        val day2Start = istMs("2026-12-04 09:15:00")
        val day1Bars = makeHhHlBars(day1Start, 15, 25)
        val day2Bars = makeHhHlBars(day2Start, 15, 12)
        val nowDay2 = (day2Bars.last().timestampSec * 1000L) + 15 * 60_000L + 60_000L

        // Single-session 25 bars (valid for 15m structure) MUST still fail Fix 2A's 35-bar warmup gate
        val fix2aSingleSession = TechnicalIndicatorEngine.validateIntradayBarSeries(day2Bars, 15, nowDay2)
        assertFalse(fix2aSingleSession.isValid)
        assertEquals("INSUFFICIENT_CONFIRMED_BARS", fix2aSingleSession.failureCode)

        // Genuine multi-session 15m bars (25 + 12 = 37 >= 35) pass Fix 2A warmup, AND MACD(37) succeeds
        val multiSession = day1Bars + day2Bars
        val fix2aMulti = TechnicalIndicatorEngine.validateIntradayBarSeries(multiSession, 15, nowDay2)
        assertTrue(fix2aMulti.isValid)
        assertEquals(37, fix2aMulti.confirmedBars.size)
        assertNotNull(TechnicalIndicatorEngine.calculateMacd(fix2aMulti.confirmedBars.map { it.close }))
        assertNull(TechnicalIndicatorEngine.calculateMacd(day2Bars.map { it.close }))
    }

    @Test
    fun `structure validator rejects invalid OHLC, duplicate timestamps, wrong spacing, and live staleness`() {
        val sessionStart = istMs("2026-12-04 09:15:00")
        val valid12 = makeHhHlBars(sessionStart, 15, 12)
        val validNow = (valid12.last().timestampSec * 1000L) + 15 * 60_000L + 60_000L

        // 1. Invalid OHLC (high < low)
        val badOhlc = valid12.toMutableList().also {
            val b = it[5]
            it[5] = b.copy(high = b.low - 10.0)
        }
        val badOhlcRes = TechnicalIndicatorEngine.classifyMarketStructureWithResult(badOhlc, 15, validNow)
        assertEquals(MarketStructureState.MIXED_OR_UNCONFIRMED, badOhlcRes.state)
        assertEquals("INVALID_OHLC_DATA", badOhlcRes.reason)

        // 2. Duplicate timestamp
        val dupTs = valid12.toMutableList().also {
            it[6] = it[5].copy(close = it[5].close + 1.0)
        }
        val dupRes = TechnicalIndicatorEngine.classifyMarketStructureWithResult(dupTs, 15, validNow)
        assertEquals(MarketStructureState.MIXED_OR_UNCONFIRMED, dupRes.state)
        assertEquals("WRONG_TIMEFRAME", dupRes.reason)

        // 3. Wrong spacing (5m spacing passed with timeframeMinutes = 15)
        val wrongSpacing = makeHhHlBars(sessionStart, 5, 14)
        val wrongSpacingNow = (wrongSpacing.last().timestampSec * 1000L) + 15 * 60_000L + 60_000L
        val spacingRes = TechnicalIndicatorEngine.classifyMarketStructureWithResult(wrongSpacing, 15, wrongSpacingNow)
        assertEquals(MarketStructureState.MIXED_OR_UNCONFIRMED, spacingRes.state)
        assertEquals("WRONG_TIMEFRAME", spacingRes.reason)

        // 4. Stale last closed candle during live session (> 15 min after close of last bar)
        val staleLiveNow = (valid12.last().timestampSec * 1000L) + 15 * 60_000L + 20 * 60_000L
        val staleRes = TechnicalIndicatorEngine.classifyMarketStructureWithResult(valid12, 15, staleLiveNow)
        assertEquals(MarketStructureState.MIXED_OR_UNCONFIRMED, staleRes.state)
        assertEquals("STALE_LAST_CLOSED_CANDLE", staleRes.reason)
    }

    // =========================================================================
    // STEP 1A: MULTI-FUTURE / UNCLOSED CANDLE EXCLUSION & MACD PERIOD GUARDS
    // =========================================================================

    @Test
    fun `multiple future candles are all excluded while valid closed candles and Fix 2A gate are preserved`() {
        val day1Start = istMs("2026-12-03 09:15:00")
        val day2Start = istMs("2026-12-04 09:15:00")
        // 25 closed bars on Dec 03 + 25 bars on Dec 04 (09:15..15:15) = 50 bars total
        val day1Bars = makeHhHlBars(day1Start, 15, 25)
        val day2Bars = makeHhHlBars(day2Start, 15, 25)
        val combined = day1Bars + day2Bars

        // Evaluate at 12:31:00 IST on Dec 04:
        // Day 2 bar[12] is 12:15..12:30 (closed at 12:30 <= 12:31) -> 13 closed bars on Day 2 (bars 0..12),
        // and bars 13..24 (12 future/forming candles) MUST ALL be excluded!
        val midSessionNow = istMs("2026-12-04 12:31:00")

        // 1. Structure must classify using ONLY the 13 closed bars of Day 2 (not 25)
        val structRes = TechnicalIndicatorEngine.classifyMarketStructureWithResult(combined, 15, midSessionNow)
        assertEquals(MarketStructureState.HIGHER_HIGH_HIGHER_LOW, structRes.state)
        assertEquals(13, structRes.sessionBarCount)
        assertEquals(MarketStructureState.HIGHER_HIGH_HIGHER_LOW, TechnicalIndicatorEngine.classifyMarketStructure(combined, 15, midSessionNow))

        // 2. Fix 2A validator must retain 25 + 13 = 38 closed bars and exclude all 12 future bars
        val fix2aRes = TechnicalIndicatorEngine.validateIntradayBarSeries(combined, 15, midSessionNow)
        assertTrue(fix2aRes.isValid)
        assertEquals(38, fix2aRes.confirmedBars.size)
        assertTrue(fix2aRes.confirmedBars.all { (it.timestampSec * 1000L) + 15 * 60_000L <= midSessionNow })

        // 3. MACD derived from validated closes has length 38 (matching closed bars only) and passes integrity check
        val validatedCloses = fix2aRes.confirmedBars.map { it.close }
        val macdSeries = TechnicalIndicatorEngine.calculateMacdSeries(validatedCloses)
        assertEquals(38, macdSeries.macdLine.size)
        assertTrue(TechnicalIndicatorEngine.validateMacdSeriesIntegrity(validatedCloses, macdSeries))
    }

    @Test
    fun `one future candle excludes only that candle and preserves valid closed candles`() {
        val day1Start = istMs("2026-12-03 09:15:00")
        val day2Start = istMs("2026-12-04 09:15:00")
        val bars36 = makeHhHlBars(day1Start, 15, 25) + makeHhHlBars(day2Start, 15, 11)
        val bars37 = makeHhHlBars(day1Start, 15, 25) + makeHhHlBars(day2Start, 15, 12)
        // At 12:10:00 IST, Day 2 bar 11 (12:00..12:15) is the 1 forming candle -> 25 + 11 = 36 closed (>= 35)
        val nowMs = istMs("2026-12-04 12:10:00")

        val fix2aRes = TechnicalIndicatorEngine.validateIntradayBarSeries(bars37, 15, nowMs)
        assertTrue(fix2aRes.isValid)
        assertEquals(36, fix2aRes.confirmedBars.size)
        assertEquals(bars36.last().timestampSec, fix2aRes.confirmedBars.last().timestampSec)
    }

    @Test
    fun `all candles future or unclosed fail closed with FORMING_CANDLE_EXCLUDED`() {
        val sessionStart = istMs("2026-12-04 09:15:00")
        val bars = makeHhHlBars(sessionStart, 15, 15)
        // Evaluate at 09:20:00 IST: first bar closes at 09:30:00, so all 15 bars are unclosed/future
        val earlyNow = istMs("2026-12-04 09:20:00")

        val fix2aRes = TechnicalIndicatorEngine.validateIntradayBarSeries(bars, 15, earlyNow)
        assertFalse(fix2aRes.isValid)
        assertTrue(fix2aRes.confirmedBars.isEmpty())
        assertEquals("FORMING_CANDLE_EXCLUDED", fix2aRes.failureCode)

        val structRes = TechnicalIndicatorEngine.classifyMarketStructureWithResult(bars, 15, earlyNow)
        assertEquals(MarketStructureState.MIXED_OR_UNCONFIRMED, structRes.state)
        assertEquals("FORMING_CANDLE_EXCLUDED", structRes.reason)
        assertEquals(0, structRes.sessionBarCount)
    }

    @Test
    fun `exact candle-close boundary treats barEndMs equal to nowEpochMs as closed and 1ms earlier as unclosed`() {
        val sessionStart = istMs("2026-12-04 09:15:00")
        val bars12 = makeHhHlBars(sessionStart, 15, 12)
        // 12th bar starts at 12:00:00 and closes at exactly 12:15:00
        val exactCloseMs = istMs("2026-12-04 12:15:00")

        val atExactClose = TechnicalIndicatorEngine.classifyMarketStructureWithResult(bars12, 15, exactCloseMs)
        assertEquals(MarketStructureState.HIGHER_HIGH_HIGHER_LOW, atExactClose.state)
        assertEquals(12, atExactClose.sessionBarCount)

        val oneMsBeforeClose = exactCloseMs - 1L
        val beforeClose = TechnicalIndicatorEngine.classifyMarketStructureWithResult(bars12, 15, oneMsBeforeClose)
        assertEquals(MarketStructureState.MIXED_OR_UNCONFIRMED, beforeClose.state)
        assertEquals("INSUFFICIENT_CONFIRMED_BARS", beforeClose.reason)
    }

    @Test
    fun `insufficient valid candles after multiple future-candle exclusion fails closed`() {
        val day1Start = istMs("2026-12-03 09:15:00")
        val day2Start = istMs("2026-12-04 09:15:00")

        // Structure: 15 bars supplied on Day 2, but at 12:05:00 only 11 bars (09:15..11:45->12:00) have closed (< 12)
        val day2Bars15 = makeHhHlBars(day2Start, 15, 15)
        val nowStructFail = istMs("2026-12-04 12:05:00")
        val structFail = TechnicalIndicatorEngine.classifyMarketStructureWithResult(day2Bars15, 15, nowStructFail)
        assertEquals(MarketStructureState.MIXED_OR_UNCONFIRMED, structFail.state)
        assertEquals("INSUFFICIENT_CONFIRMED_BARS", structFail.reason)

        // Fix 2A: 25 Day1 + 13 Day2 = 38 total bars, but at 11:44:00 only 9 Day2 bars closed -> 25 + 9 = 34 (< 35)
        val multiBars38 = makeHhHlBars(day1Start, 15, 25) + makeHhHlBars(day2Start, 15, 13)
        val nowFix2aFail = istMs("2026-12-04 11:44:00")
        // At 11:44:00: Day2 bar[8] (11:15..11:30) closed 14 min ago (fresh <= 15m); bar[9] (11:30..11:45) + bars 10..12 are future -> 25 + 9 = 34 closed (< 35)
        val fix2aFail = TechnicalIndicatorEngine.validateIntradayBarSeries(multiBars38, 15, nowFix2aFail)
        assertFalse(fix2aFail.isValid)
        assertTrue(fix2aFail.confirmedBars.isEmpty())
        assertEquals("INSUFFICIENT_CONFIRMED_BARS", fix2aFail.failureCode)
    }

    @Test
    fun `calculateMacdSeries rejects invalid period parameters safely without exceptions`() {
        val closes = (0 until 45).map { 24000.0 + it * 3.0 }

        val invalidCombos = listOf(
            Triple(0, 26, 9),
            Triple(-3, 26, 9),
            Triple(26, 12, 9),
            Triple(12, 12, 9),
            Triple(12, 26, 0),
            Triple(12, 26, -2),
            Triple(12, Int.MAX_VALUE, 9)
        )
        for ((fast, slow, sig) in invalidCombos) {
            val s = TechnicalIndicatorEngine.calculateMacdSeries(closes, fast, slow, sig)
            assertTrue("Expected empty macdLine for ($fast,$slow,$sig)", s.macdLine.isEmpty())
            assertTrue("Expected empty signalLine for ($fast,$slow,$sig)", s.signalLine.isEmpty())
            assertTrue("Expected empty histogram for ($fast,$slow,$sig)", s.histogram.isEmpty())
            assertFalse(TechnicalIndicatorEngine.validateMacdSeriesIntegrity(closes, s, fast, slow, sig))
        }

        // Valid custom parameters work identically with validateMacdSeriesIntegrity
        val custom = TechnicalIndicatorEngine.calculateMacdSeries(closes, fastPeriod = 5, slowPeriod = 10, signalPeriod = 4)
        assertEquals(closes.size, custom.macdLine.size)
        assertTrue(TechnicalIndicatorEngine.validateMacdSeriesIntegrity(closes, custom, fastPeriod = 5, slowPeriod = 10, signalPeriod = 4))
    }

    // =========================================================================
    // STEP 1B: calculateMacd() HARDENING & SESSION END / WEEKEND / HOLIDAY GATES
    // =========================================================================

    @Test
    fun `calculateMacd rejects invalid periods, Int MAX_VALUE overflow, and non-finite closes safely while preserving 12_26_9`() {
        val closes = (0 until 45).map { 24000.0 + it * 3.0 + (it % 4) * 1.5 }

        // Default 12/26/9 matches last valid converged entry of calculateMacdSeries
        val macd = TechnicalIndicatorEngine.calculateMacd(closes)
        val series = TechnicalIndicatorEngine.calculateMacdSeries(closes)
        assertNotNull(macd)
        assertEquals(series.macdLine.last(), macd!!.macd, 1e-9)
        assertEquals(series.signalLine.last(), macd.signal, 1e-9)
        assertEquals(series.histogram.last(), macd.histogram, 1e-9)

        // Inverted, zero, negative, and Int.MAX_VALUE overflow periods must safely return null
        val invalidCombos = listOf(
            Triple(0, 26, 9),
            Triple(-3, 26, 9),
            Triple(26, 12, 9),
            Triple(12, 12, 9),
            Triple(12, 26, 0),
            Triple(12, 26, -2),
            Triple(12, Int.MAX_VALUE, 9)
        )
        for ((fast, slow, sig) in invalidCombos) {
            assertNull("Expected null MACD for ($fast,$slow,$sig)", TechnicalIndicatorEngine.calculateMacd(closes, fast, slow, sig))
        }

        // Non-finite closes (NaN, +Infinity, -Infinity) must return null
        assertNull(TechnicalIndicatorEngine.calculateMacd(closes.toMutableList().also { it[10] = Double.NaN }))
        assertNull(TechnicalIndicatorEngine.calculateMacd(closes.toMutableList().also { it[20] = Double.POSITIVE_INFINITY }))
        assertNull(TechnicalIndicatorEngine.calculateMacd(closes.toMutableList().also { it[40] = Double.NEGATIVE_INFINITY }))
    }

    @Test
    fun `misaligned 15_25 15m candle exceeding 15_30 is rejected while valid final regular-session candles are preserved`() {
        val sessionStart = istMs("2026-12-04 09:15:00")
        val nowAfterClose = istMs("2026-12-04 16:00:00")

        // 1. 11 valid 15m bars (09:15..11:45) + 1 misaligned 15m bar starting at 15:25 (ends 15:40 > 15:30)
        val valid11 = makeHhHlBars(sessionStart, 15, 11)
        val misaligned1525 = makeBarsFromHighLow(istMs("2026-12-04 15:25:00"), 15, listOf(24350.0), listOf(24200.0))
        val resWith1525 = TechnicalIndicatorEngine.classifyMarketStructureWithResult(valid11 + misaligned1525, 15, nowAfterClose)
        assertEquals(MarketStructureState.MIXED_OR_UNCONFIRMED, resWith1525.state)
        assertEquals("INSUFFICIENT_CONFIRMED_BARS", resWith1525.reason)

        // 2. 24 valid 15m bars (09:15..15:00) + misaligned 15:25 bar: 15:25 excluded, leaving 24 confirmed bars
        val valid24 = makeHhHlBars(sessionStart, 15, 24)
        val res24 = TechnicalIndicatorEngine.classifyMarketStructureWithResult(valid24 + misaligned1525, 15, nowAfterClose)
        assertEquals(MarketStructureState.HIGHER_HIGH_HIGHER_LOW, res24.state)
        assertEquals(24, res24.sessionBarCount)

        // 3. Valid final 15m candle at 15:15 (25th bar, ends 15:30) and 5m candle at 15:25 (75th bar, ends 15:30) are preserved
        val valid25_15m = makeHhHlBars(sessionStart, 15, 25)
        val res15mFinal = TechnicalIndicatorEngine.classifyMarketStructureWithResult(valid25_15m, 15, nowAfterClose)
        assertEquals(MarketStructureState.HIGHER_HIGH_HIGHER_LOW, res15mFinal.state)
        assertEquals(25, res15mFinal.sessionBarCount)

        val valid75_5m = makeHhHlBars(sessionStart, 5, 75) // 75th 5m bar starts 15:25, ends 15:30
        val res5mFinal = TechnicalIndicatorEngine.classifyMarketStructureWithResult(valid75_5m, 5, nowAfterClose)
        assertEquals(MarketStructureState.HIGHER_HIGH_HIGHER_LOW, res5mFinal.state)
        assertEquals(75, res5mFinal.sessionBarCount)
    }

    @Test
    fun `weekend and NSE holiday fail closed without substituting prior session or accepting synthetic holiday bars`() {
        // Friday 2026-12-04 valid bars
        val friBars = makeHhHlBars(istMs("2026-12-04 09:15:00"), 15, 25)

        // Saturday 2026-12-05 (WEEKEND): fails closed on Friday bars AND on synthetic Saturday bars
        val satNow = istMs("2026-12-05 11:30:00")
        val satBars = makeHhHlBars(istMs("2026-12-05 09:15:00"), 15, 14)
        val satWithFriRes = TechnicalIndicatorEngine.classifyMarketStructureWithResult(friBars, 15, satNow)
        assertEquals(MarketStructureState.MIXED_OR_UNCONFIRMED, satWithFriRes.state)
        assertEquals("NON_TRADING_SESSION_WEEKEND", satWithFriRes.reason)

        val satSynthRes = TechnicalIndicatorEngine.classifyMarketStructureWithResult(satBars, 15, satNow)
        assertEquals(MarketStructureState.MIXED_OR_UNCONFIRMED, satSynthRes.state)
        assertEquals("NON_TRADING_SESSION_WEEKEND", satSynthRes.reason)

        // Friday 2026-12-25 Christmas (NSE_HOLIDAY in MarketSessionEngine): fails closed on prior-day bars AND synthetic holiday bars
        val thuBars = makeHhHlBars(istMs("2026-12-24 09:15:00"), 15, 25)
        val holidayNow = istMs("2026-12-25 11:30:00")
        val holidaySynthBars = makeHhHlBars(istMs("2026-12-25 09:15:00"), 15, 14)

        val holWithThuRes = TechnicalIndicatorEngine.classifyMarketStructureWithResult(thuBars, 15, holidayNow)
        assertEquals(MarketStructureState.MIXED_OR_UNCONFIRMED, holWithThuRes.state)
        assertTrue(holWithThuRes.reason.startsWith("NON_TRADING_SESSION_HOLIDAY"))

        val holSynthRes = TechnicalIndicatorEngine.classifyMarketStructureWithResult(holidaySynthBars, 15, holidayNow)
        assertEquals(MarketStructureState.MIXED_OR_UNCONFIRMED, holSynthRes.state)
        assertTrue(holSynthRes.reason.startsWith("NON_TRADING_SESSION_HOLIDAY"))
    }
}
