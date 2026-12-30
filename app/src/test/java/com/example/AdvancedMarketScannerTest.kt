package com.example

import com.example.domain.engine.AdvancedMarketScannerEngine
import com.example.domain.engine.ScannerMode
import com.example.domain.engine.SetupBias
import com.example.domain.model.DataStatus
import com.example.domain.model.NseSector
import com.example.domain.model.StockQuote
import com.example.domain.model.StockTechnicals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AdvancedMarketScannerTest {

    @Test
    fun testIntradayScannerBullishSetup() {
        val nowMs = System.currentTimeMillis()
        val tech = StockTechnicals(
            vwap = 1000.0,
            ema9 = 1010.0,
            ema21 = 1005.0,
            rsi14 = 65.0,
            macdLine = 5.0,
            macdSignal = 2.0,
            macdHistogram = 3.0,
            relativeVolume = 1.5,
            ema20 = 1008.0,
            ema50 = 995.0,
            ema200 = 950.0
        )
        val liveStock = StockQuote(
            symbol = "RELIANCE.NS",
            shortSymbol = "RELIANCE",
            name = "Reliance Industries",
            primarySector = NseSector.NIFTY_ENERGY,
            sectors = setOf(NseSector.NIFTY_ENERGY),
            price = 1015.0,
            previousClose = 1000.0,
            change = 15.0,
            changePercent = 1.5,
            volume = 1200000L,
            dayHigh = 1020.0,
            dayLow = 995.0,
            technicals = tech,
            dataStatus = DataStatus.LIVE,
            source = "NSE Live",
            lastUpdatedEpochMs = nowMs - 60_000L
        )
        val results = AdvancedMarketScannerEngine.scanIntraday(listOf(liveStock), "5m", nowEpochMs = nowMs)
        assertTrue("Should detect bullish intraday setup on fresh LIVE feed", results.isNotEmpty())
        val setup = results.first()
        assertEquals(SetupBias.BULLISH, setup.bias)
        assertEquals(ScannerMode.INTRADAY, setup.mode)
        assertTrue("Confirmation score must be >= 55", setup.confirmationScore >= 55)

        val delayedResults = AdvancedMarketScannerEngine.scanIntraday(
            listOf(liveStock.copy(dataStatus = DataStatus.DELAYED)),
            "5m",
            nowEpochMs = nowMs
        )
        assertEquals(SetupBias.WAIT, delayedResults.first().bias)
        assertEquals(0, delayedResults.first().confirmationScore)
        assertEquals("—", delayedResults.first().stopLoss)
    }

    @Test
    fun testIntradayScannerSidewaysAndInsufficientData() {
        val tech = StockTechnicals(
            vwap = 1000.0,
            ema9 = 1000.0,
            ema21 = 1000.0,
            rsi14 = 50.0,
            macdLine = 0.0,
            macdSignal = 0.0,
            macdHistogram = 0.0,
            relativeVolume = 0.8
        )
        val stock = StockQuote(
            symbol = "SIDE.NS",
            shortSymbol = "SIDE",
            name = "Sideways Stock",
            primarySector = NseSector.NIFTY_IT,
            sectors = setOf(NseSector.NIFTY_IT),
            price = 1000.0,
            previousClose = 1000.0,
            change = 0.0,
            changePercent = 0.0,
            volume = 10000L,
            dayHigh = 1001.0,
            dayLow = 999.0,
            technicals = tech,
            dataStatus = DataStatus.HISTORICAL,
            source = "NSE Exchange Feed",
            lastUpdatedEpochMs = System.currentTimeMillis()
        )
        val results = AdvancedMarketScannerEngine.scanIntraday(listOf(stock), "5m")
        assertTrue("Sideways or neutral should return no actionable setups", results.isEmpty())
    }

    @Test
    fun testSwingScannerTrendAlignment() {
        val nowMs = System.currentTimeMillis()
        val tech = StockTechnicals(
            vwap = 2000.0,
            ema9 = 2020.0,
            ema21 = 2010.0,
            rsi14 = 62.0,
            macdLine = 12.0,
            macdSignal = 8.0,
            macdHistogram = 4.0,
            relativeVolume = 1.8,
            ema20 = 2015.0,
            ema50 = 1980.0,
            ema200 = 1850.0
        )
        val eodStock = StockQuote(
            symbol = "TCS.NS",
            shortSymbol = "TCS",
            name = "Tata Consultancy Services",
            primarySector = NseSector.NIFTY_IT,
            sectors = setOf(NseSector.NIFTY_IT),
            price = 2030.0,
            previousClose = 2000.0,
            change = 30.0,
            changePercent = 1.5,
            volume = 900000L,
            dayHigh = 2040.0,
            dayLow = 1990.0,
            technicals = tech,
            dataStatus = DataStatus.EOD,
            source = "NSE Exchange Feed",
            lastUpdatedEpochMs = nowMs - 6 * 60 * 60 * 1000L
        )
        val results = AdvancedMarketScannerEngine.scanSwing(listOf(eodStock), nowEpochMs = nowMs)
        assertTrue("Should detect swing bullish alignment on valid EOD feed", results.isNotEmpty())
        val setup = results.first()
        assertEquals(SetupBias.BULLISH, setup.bias)
        assertEquals(ScannerMode.SWING, setup.mode)
        assertTrue("EOD Swing must be explicitly labeled EOD / SWING", setup.timeframe.contains("EOD / SWING"))
        assertTrue("Swing confirmation score >= 60", setup.confirmationScore >= 60)

        val delayedSwing = AdvancedMarketScannerEngine.scanSwing(
            listOf(eodStock.copy(dataStatus = DataStatus.DELAYED)),
            nowEpochMs = nowMs
        )
        assertEquals(SetupBias.WAIT, delayedSwing.first().bias)
        assertEquals(0, delayedSwing.first().confirmationScore)
    }
}
