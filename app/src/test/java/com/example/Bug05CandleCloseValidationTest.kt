package com.example

import com.example.domain.engine.OhlcvBar
import com.example.domain.engine.StockDeepAnalysisEngine
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.DataStatus
import com.example.domain.model.StockRecommendation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

class Bug05CandleCloseValidationTest {

    private val nowMs: Long = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("Asia/Kolkata")
    }.parse("2026-12-04 11:30:00")!!.time

    private fun makeBars(lastCandleStartMs: Long, count: Int = 5): List<OhlcvBar> {
        return (0 until count).map { i ->
            val startMs = lastCandleStartMs - (count - 1 - i) * 180_000L // 3 min intervals
            OhlcvBar(
                timestampSec = startMs / 1000L,
                open = 1000.0 + i,
                high = 1005.0 + i,
                low = 995.0 + i,
                close = 1002.0 + i,
                volume = 15000L
            )
        }
    }

    @Test
    fun `forming 3-minute candle with multiple bars is rejected and returns WAIT`() {
        // Last bar starts at nowMs - 60 seconds (so close is nowMs + 120 seconds, which is in the future)
        val formingStartMs = nowMs - 60_000L
        val bars = makeBars(formingStartMs, count = 5) // bars.size = 5 >= 2

        val analysis = StockDeepAnalysisEngine.analyzeStock(
            symbol = "RELIANCE.NS",
            fallbackQuote = null,
            timeframe = ChartTimeframe.M3,
            bars = bars,
            currentPrice = 1010.0,
            previousClose = 1000.0,
            dayHigh = 1015.0,
            dayLow = 995.0,
            volume = 50_000L,
            dataStatus = DataStatus.LIVE,
            source = "UPSTOX V3",
            dataTimestampEpochMs = nowMs,
            allNews = emptyList(),
            nowEpochMs = nowMs,
            isLastCandleConfirmedClosed = null // forces automatic close check
        )

        assertEquals("Forming candle with future close must return WAIT", StockRecommendation.WAIT, analysis.recommendation)
        assertTrue(
            "Expected unconfirmed close reason in conflicting signals or setup explanation",
            analysis.conflictingSignals.any { it.contains("candle", ignoreCase = true) || it.contains("forming", ignoreCase = true) } ||
                analysis.setupExplanation.contains("candle", ignoreCase = true)
        )
    }

    @Test
    fun `two or more bars do not bypass close-time check`() {
        // Exactly 2 bars, both forming in the future
        val formingStartMs = nowMs + 10_000L
        val bars = makeBars(formingStartMs, count = 2)

        val analysis = StockDeepAnalysisEngine.analyzeStock(
            symbol = "RELIANCE.NS",
            fallbackQuote = null,
            timeframe = ChartTimeframe.M3,
            bars = bars,
            currentPrice = 1010.0,
            previousClose = 1000.0,
            dayHigh = 1015.0,
            dayLow = 995.0,
            volume = 50_000L,
            dataStatus = DataStatus.LIVE,
            source = "UPSTOX V3",
            dataTimestampEpochMs = nowMs,
            allNews = emptyList(),
            nowEpochMs = nowMs,
            isLastCandleConfirmedClosed = null
        )

        assertEquals("Multiple bars in future must not bypass close check", StockRecommendation.WAIT, analysis.recommendation)
    }

    @Test
    fun `valid completed candle is accepted`() {
        // Last bar finished 5 minutes ago (close time <= nowMs)
        val completedStartMs = nowMs - 300_000L
        val bars = makeBars(completedStartMs, count = 25)

        val analysis = StockDeepAnalysisEngine.analyzeStock(
            symbol = "RELIANCE.NS",
            fallbackQuote = null,
            timeframe = ChartTimeframe.M3,
            bars = bars,
            currentPrice = bars.last().close,
            previousClose = bars.first().close,
            dayHigh = bars.maxOf { it.high },
            dayLow = bars.minOf { it.low },
            volume = 100_000L,
            dataStatus = DataStatus.LIVE,
            source = "UPSTOX V3",
            dataTimestampEpochMs = nowMs,
            allNews = emptyList(),
            nowEpochMs = nowMs,
            isLastCandleConfirmedClosed = null,
            trend15mDirection = com.example.domain.model.TimeframeTrend.BULLISH
        )

        // With valid closed candle and bullish structure, it should not be blocked by candle close check
        assertTrue("Valid completed candle must not fail candle close confirmation", analysis.recommendation != StockRecommendation.WAIT || analysis.conflictingSignals.none { it.contains("confirmed closed", ignoreCase = true) })
    }

    @Test
    fun `zero or missing timestamp bar is rejected`() {
        val bars = listOf(
            OhlcvBar(timestampSec = 0L, open = 100.0, high = 105.0, low = 95.0, close = 102.0, volume = 1000L),
            OhlcvBar(timestampSec = 0L, open = 102.0, high = 108.0, low = 100.0, close = 107.0, volume = 1200L)
        )

        val analysis = StockDeepAnalysisEngine.analyzeStock(
            symbol = "RELIANCE.NS",
            fallbackQuote = null,
            timeframe = ChartTimeframe.M3,
            bars = bars,
            currentPrice = 107.0,
            previousClose = 100.0,
            dayHigh = 108.0,
            dayLow = 95.0,
            volume = 1200L,
            dataStatus = DataStatus.LIVE,
            source = "UPSTOX V3",
            dataTimestampEpochMs = nowMs,
            allNews = emptyList(),
            nowEpochMs = nowMs,
            isLastCandleConfirmedClosed = null
        )

        assertEquals("Zero timestamp bar must be rejected to WAIT", StockRecommendation.WAIT, analysis.recommendation)
    }

    @Test
    fun `future close timestamp is rejected`() {
        val futureStartMs = nowMs + 60_000L
        val bars = listOf(
            OhlcvBar(timestampSec = (nowMs - 120_000L) / 1000L, open = 100.0, high = 105.0, low = 95.0, close = 102.0, volume = 1000L),
            OhlcvBar(timestampSec = futureStartMs / 1000L, open = 102.0, high = 108.0, low = 100.0, close = 107.0, volume = 1200L)
        )

        val analysis = StockDeepAnalysisEngine.analyzeStock(
            symbol = "RELIANCE.NS",
            fallbackQuote = null,
            timeframe = ChartTimeframe.M3,
            bars = bars,
            currentPrice = 107.0,
            previousClose = 100.0,
            dayHigh = 108.0,
            dayLow = 95.0,
            volume = 1200L,
            dataStatus = DataStatus.LIVE,
            source = "UPSTOX V3",
            dataTimestampEpochMs = nowMs,
            allNews = emptyList(),
            nowEpochMs = nowMs,
            isLastCandleConfirmedClosed = null
        )

        assertEquals("Future close timestamp must be rejected to WAIT", StockRecommendation.WAIT, analysis.recommendation)
    }
}
