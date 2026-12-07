package com.example

import com.example.domain.engine.OhlcvBar
import com.example.domain.engine.StockIntradaySignalEngine
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.DataStatus
import com.example.domain.model.StockIntradayAction
import com.example.domain.model.StockIntradayScannerFilter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

class Phase59StockIntradaySignalTest {

    // Friday 2026-12-04 11:30:00 IST
    private val openMarketMs: Long = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("Asia/Kolkata")
    }.parse("2026-12-04 11:30:00")!!.time

    private fun makeTrendingBars(
        count: Int,
        startPrice: Double,
        stepPerBar: Double,
        intervalSec: Long,
        includeVolume: Boolean = true
    ): List<OhlcvBar> {
        val baseSec = (openMarketMs / 1000L) - count * intervalSec
        var price = startPrice
        val consolidationCount = (count / 3).coerceAtLeast(10)
        return (0 until count).map { i ->
            val delta = when {
                i < consolidationCount -> if (i % 2 == 0) stepPerBar * 0.2 else -stepPerBar * 0.2
                i % 3 == 1 -> -stepPerBar * 0.85
                else -> stepPerBar
            }
            val open = price
            price += delta
            val close = price
            val high = maxOf(open, close) + 1.5
            val low = minOf(open, close) - 1.5
            val vol = if (!includeVolume) 0L else if (i == count - 1) 45_000L else 15_000L
            OhlcvBar(
                timestampSec = baseSec + i * intervalSec,
                open = open,
                high = high,
                low = low,
                close = close,
                volume = vol
            )
        }
    }

    @Test
    fun `bullish 15m and 5m closed LIVE candles trigger BUY with exact indicators and 80 max score`() {
        val bars5m = makeTrendingBars(60, 2900.0, 2.0, 300L, includeVolume = true)
        val bars15m = makeTrendingBars(45, 2900.0, 4.0, 900L, includeVolume = true)
        val dailyBars = listOf(
            OhlcvBar((openMarketMs / 1000L) - 86400L, 2880.0, 2950.0, 2870.0, 2890.0, 1_500_000L)
        )

        val result = StockIntradaySignalEngine.evaluateStockSignal(
            symbol = "RELIANCE.NS",
            shortSymbol = "RELIANCE",
            stockName = "Reliance Industries",
            instrumentKey = "NSE_EQ|INE002A01018",
            timeframe = ChartTimeframe.M5,
            bars = bars5m,
            bars15m = bars15m,
            dailyBars = dailyBars,
            currentPrice = bars5m.last().close,
            previousClose = 2890.0,
            dayHigh = bars5m.maxOf { it.high },
            dayLow = bars5m.minOf { it.low },
            volume = 1_200_000L,
            dataStatus = DataStatus.LIVE,
            source = "Upstox V3 WS",
            dataTimestampEpochMs = openMarketMs - 2_000L,
            isLastCandleClosed = true,
            nowEpochMs = openMarketMs
        )

        assertEquals(StockIntradayAction.BUY, result.action)
        assertTrue(result.blockingReasons.isEmpty())
        assertEquals(80, result.availableMaxScore)
        assertEquals(0, result.tradeQualityScore.oiPcrScore)
        assertTrue(result.tradeQualityScore.totalScore >= 60)
        assertNotNull(result.indicators.ema9)
        assertNotNull(result.indicators.ema21)
        assertNotNull(result.indicators.ema50)
        assertNotNull(result.indicators.rsi14)
        assertNotNull(result.indicators.macdHistogram)
        assertNotNull(result.indicators.vwap)
        assertNotNull(result.indicators.relativeVolume)
        assertEquals(2950.0, result.indicators.prevDayHigh!!, 0.001)
        assertEquals(2870.0, result.indicators.prevDayLow!!, 0.001)
        assertNotNull(result.entryZoneLow)
        assertNotNull(result.stopLoss)
        assertNotNull(result.target1)
        assertNotNull(result.target2)
        val t1 = result.target1!!
        val t2 = result.target2!!
        assertTrue(t2 > t1 && t1 > result.entryZoneHigh!!)
        assertTrue(result.stopLoss!! < result.entryZoneLow!!)
    }

    @Test
    fun `missing volume preserves relativeVolume as null instead of fabricating 1_0`() {
        val bars5m = makeTrendingBars(50, 1500.0, 1.5, 300L, includeVolume = false)
        val bars15m = makeTrendingBars(35, 1500.0, 3.0, 900L, includeVolume = false)

        val result = StockIntradaySignalEngine.evaluateStockSignal(
            symbol = "INFY.NS",
            shortSymbol = "INFY",
            stockName = "Infosys",
            instrumentKey = "NSE_EQ|INE009A01021",
            timeframe = ChartTimeframe.M5,
            bars = bars5m,
            bars15m = bars15m,
            currentPrice = bars5m.last().close,
            previousClose = 1495.0,
            dayHigh = bars5m.maxOf { it.high },
            dayLow = bars5m.minOf { it.low },
            volume = 0L,
            dataStatus = DataStatus.LIVE,
            source = "Upstox V3 WS",
            dataTimestampEpochMs = openMarketMs - 2_000L,
            isLastCandleClosed = true,
            nowEpochMs = openMarketMs
        )

        assertNull(result.indicators.relativeVolume)
        assertEquals(0, result.tradeQualityScore.volumeScore)
    }

    @Test
    fun `non-LIVE REST_SNAPSHOT HISTORICAL DELAYED or forming bar blocks actionable BUY and SELL`() {
        val bars5m = makeTrendingBars(50, 1000.0, -2.0, 300L)
        val bars15m = makeTrendingBars(35, 1000.0, -4.0, 900L)

        for (blockedStatus in listOf(DataStatus.REST_SNAPSHOT, DataStatus.HISTORICAL, DataStatus.DELAYED)) {
            val res = StockIntradaySignalEngine.evaluateStockSignal(
                symbol = "TCS.NS",
                shortSymbol = "TCS",
                stockName = "TCS",
                instrumentKey = "NSE_EQ|INE467B01029",
                timeframe = ChartTimeframe.M5,
                bars = bars5m,
                bars15m = bars15m,
                currentPrice = bars5m.last().close,
                previousClose = 1020.0,
                dayHigh = 1025.0,
                dayLow = bars5m.last().low,
                volume = 900_000L,
                dataStatus = blockedStatus,
                source = "Upstox REST",
                dataTimestampEpochMs = openMarketMs - 2_000L,
                isLastCandleClosed = true,
                nowEpochMs = openMarketMs
            )
            assertEquals(StockIntradayAction.WAIT, res.action)
            assertTrue(res.blockingReasons.isNotEmpty())
        }

        val formingRes = StockIntradaySignalEngine.evaluateStockSignal(
            symbol = "TCS.NS",
            shortSymbol = "TCS",
            stockName = "TCS",
            instrumentKey = "NSE_EQ|INE467B01029",
            timeframe = ChartTimeframe.M5,
            bars = bars5m,
            bars15m = bars15m,
            currentPrice = bars5m.last().close,
            previousClose = 1020.0,
            dayHigh = 1025.0,
            dayLow = bars5m.last().low,
            volume = 900_000L,
            dataStatus = DataStatus.LIVE,
            source = "Upstox V3 WS",
            dataTimestampEpochMs = openMarketMs - 2_000L,
            isLastCandleClosed = false,
            nowEpochMs = openMarketMs
        )
        assertEquals(StockIntradayAction.WAIT, formingRes.action)
        assertTrue(formingRes.blockingReasons.any { it.contains("forming", ignoreCase = true) || it.contains("close", ignoreCase = true) })
    }

    @Test
    fun `bearish 15m and 5m closed LIVE candles trigger SELL and filterOpportunities matches all 6 filters`() {
        val bear5m = makeTrendingBars(60, 2000.0, -2.0, 300L, includeVolume = true)
        val bear15m = makeTrendingBars(45, 2000.0, -4.0, 900L, includeVolume = true)
        val bearRes = StockIntradaySignalEngine.evaluateStockSignal(
            symbol = "HDFCBANK.NS",
            shortSymbol = "HDFCBANK",
            stockName = "HDFC Bank",
            instrumentKey = "NSE_EQ|INE040A01034",
            timeframe = ChartTimeframe.M5,
            bars = bear5m,
            bars15m = bear15m,
            currentPrice = bear5m.last().close,
            previousClose = 2010.0,
            dayHigh = 2015.0,
            dayLow = bear5m.last().low,
            volume = 1_500_000L,
            dataStatus = DataStatus.LIVE,
            source = "Upstox V3 WS",
            dataTimestampEpochMs = openMarketMs - 2_000L,
            isLastCandleClosed = true,
            nowEpochMs = openMarketMs
        )
        assertEquals(StockIntradayAction.SELL, bearRes.action)

        val bull5m = makeTrendingBars(60, 1000.0, 2.0, 300L, includeVolume = true)
        val bull15m = makeTrendingBars(45, 1000.0, 4.0, 900L, includeVolume = true)
        val bullRes = StockIntradaySignalEngine.evaluateStockSignal(
            symbol = "RELIANCE.NS",
            shortSymbol = "RELIANCE",
            stockName = "Reliance",
            instrumentKey = "NSE_EQ|INE002A01018",
            timeframe = ChartTimeframe.M5,
            bars = bull5m,
            bars15m = bull15m,
            currentPrice = bull5m.last().close,
            previousClose = 995.0,
            dayHigh = bull5m.last().high,
            dayLow = 990.0,
            volume = 1_500_000L,
            dataStatus = DataStatus.LIVE,
            source = "Upstox V3 WS",
            dataTimestampEpochMs = openMarketMs - 2_000L,
            isLastCandleClosed = true,
            nowEpochMs = openMarketMs
        )
        assertEquals(StockIntradayAction.BUY, bullRes.action)

        val waitRes = StockIntradaySignalEngine.evaluateStockSignal(
            symbol = "TCS.NS",
            shortSymbol = "TCS",
            stockName = "TCS",
            instrumentKey = "NSE_EQ|INE467B01029",
            timeframe = ChartTimeframe.M5,
            bars = bull5m,
            bars15m = bull15m,
            currentPrice = bull5m.last().close,
            previousClose = 995.0,
            dayHigh = bull5m.last().high,
            dayLow = 990.0,
            volume = 1_500_000L,
            dataStatus = DataStatus.REST_SNAPSHOT,
            source = "Upstox REST",
            dataTimestampEpochMs = openMarketMs - 2_000L,
            isLastCandleClosed = true,
            nowEpochMs = openMarketMs
        )
        assertEquals(StockIntradayAction.WAIT, waitRes.action)

        val all = listOf(bullRes, bearRes, waitRes)
        assertTrue(StockIntradaySignalEngine.filterOpportunities(all, StockIntradayScannerFilter.STRONG_BULLISH).any { it.symbol == "RELIANCE.NS" })
        assertTrue(StockIntradaySignalEngine.filterOpportunities(all, StockIntradayScannerFilter.STRONG_BEARISH).any { it.symbol == "HDFCBANK.NS" })
        assertTrue(StockIntradaySignalEngine.filterOpportunities(all, StockIntradayScannerFilter.TOP_BUY_CANDIDATES).any { it.symbol == "RELIANCE.NS" })
        assertTrue(StockIntradaySignalEngine.filterOpportunities(all, StockIntradayScannerFilter.TOP_SELL_CANDIDATES).any { it.symbol == "HDFCBANK.NS" })
        assertTrue(StockIntradaySignalEngine.filterOpportunities(all, StockIntradayScannerFilter.WAIT_INSUFFICIENT).any { it.symbol == "TCS.NS" })
        // Check search filtering too
        val searchMatches = StockIntradaySignalEngine.filterOpportunities(all, StockIntradayScannerFilter.STRONG_BULLISH, query = "REL")
        assertEquals(1, searchMatches.size)
    }
}
