package com.example

import com.example.domain.engine.OhlcvBar
import com.example.domain.engine.TechnicalIndicatorEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase65Fix2AIntradayValidationTest {

    private val nowMs: Long = 1734000000000L

    private fun makeValidBars(count: Int = 40, intervalSec: Long = 900L): List<OhlcvBar> {
        val baseTimeSec = (nowMs / 1000L) - (count * intervalSec) - 3600L
        return (0 until count).map { i ->
            val t = baseTimeSec + (i * intervalSec)
            OhlcvBar(
                timestampSec = t,
                open = 100.0 + i * 0.1,
                high = 101.5 + i * 0.1,
                low = 99.0 + i * 0.1,
                close = 100.8 + i * 0.1,
                volume = 10000L + i
            )
        }
    }

    @Test
    fun emptyBarsReturnIntradayBarsMissing() {
        val result = TechnicalIndicatorEngine.validateIntradayBarSeries(emptyList(), 15, nowMs)
        assertFalse(result.isValid)
        assertEquals("INTRADAY_BARS_MISSING", result.failureCode)
    }

    @Test
    fun invalidOhlcvDataFailsValidation() {
        val bars = makeValidBars(40, 900L).toMutableList()
        bars[10] = bars[10].copy(high = 50.0)
        val result = TechnicalIndicatorEngine.validateIntradayBarSeries(bars, 15, nowMs)
        assertFalse(result.isValid)
        assertEquals("INVALID_OHLC_DATA", result.failureCode)
    }

    @Test
    fun nonFiniteOhlcvDataFailsValidation() {
        val bars = makeValidBars(40, 900L).toMutableList()
        bars[5] = bars[5].copy(close = Double.NaN)
        val result = TechnicalIndicatorEngine.validateIntradayBarSeries(bars, 15, nowMs)
        assertFalse(result.isValid)
        assertEquals("INVALID_OHLC_DATA", result.failureCode)
    }

    @Test
    fun insufficientConfirmedBarsFailsValidation() {
        val bars = makeValidBars(20, 900L)
        val result = TechnicalIndicatorEngine.validateIntradayBarSeries(bars, 15, nowMs)
        assertFalse(result.isValid)
        assertEquals("INSUFFICIENT_CONFIRMED_BARS", result.failureCode)
    }

    @Test
    fun validBarsPassValidation() {
        val bars = makeValidBars(45, 900L)
        val result = TechnicalIndicatorEngine.validateIntradayBarSeries(bars, 15, nowMs)
        assertTrue(result.isValid)
        assertTrue(result.confirmedBars.size >= 35)
    }

    @Test
    fun indicatorCalculationsHandleNanAndInfinitySafely() {
        val nanCloses = listOf(100.0, Double.NaN, 102.0, 103.0, Double.POSITIVE_INFINITY)
        val ema = TechnicalIndicatorEngine.calculateEma(nanCloses, 3)
        assertTrue(ema == null || ema.isNaN())

        val rsi = TechnicalIndicatorEngine.calculateRsi(nanCloses, 2)
        assertTrue(rsi == null || rsi.isNaN())

        val macd = TechnicalIndicatorEngine.calculateMacd(nanCloses)
        assertTrue(macd == null)
    }
}
