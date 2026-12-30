package com.example

import com.example.data.remote.upstox.UpstoxConnectionState
import com.example.data.remote.upstox.UpstoxInstrumentMapping
import com.example.data.remote.upstox.UpstoxTick
import com.example.domain.engine.MarketSessionEngine
import com.example.domain.engine.OhlcvBar
import com.example.domain.engine.StockDeepAnalysisEngine
import com.example.domain.engine.TradeQualityClassification
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.DataStatus
import com.example.domain.model.StockQuote
import com.example.domain.model.StockRecommendation
import com.example.domain.model.StockTechnicals
import com.example.domain.model.TimeframeTrend
import com.example.domain.model.NseSector
import com.example.ui.viewmodel.AsyncPanelState
import com.example.ui.viewmodel.MarketTerminalViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

class Bug04StockDeepAnalysisRegressionTest {

    // Friday 2026-12-04 11:30:00 IST (NSE Open)
    private val nseOpenMs: Long = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("Asia/Kolkata")
    }.parse("2026-12-04 11:30:00")!!.time

    // Friday 2026-12-04 16:00:00 IST (NSE Closed after 15:30 IST)
    private val nseClosedMs: Long = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("Asia/Kolkata")
    }.parse("2026-12-04 16:00:00")!!.time

    // Friday 2026-12-04 11:00:00 ET (NYSE/NASDAQ Open)
    private val usOpenMs: Long = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("America/New_York")
    }.parse("2026-12-04 11:00:00")!!.time

    // Friday 2026-12-04 17:00:00 ET (NYSE/NASDAQ Closed after 16:00 ET)
    private val usClosedMs: Long = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("America/New_York")
    }.parse("2026-12-04 17:00:00")!!.time

    private fun buildBullishBreakoutBars(endMs: Long, stepSec: Long = 300L): List<OhlcvBar> {
        val baseEpochSec = (endMs / 1000L) - 45 * stepSec
        var running = 1000.0
        return (0 until 45).map { idx ->
            val step = when {
                idx < 18 -> if (idx % 2 == 0) 0.4 else -0.4
                idx % 3 == 1 -> -2.5
                else -> 3.0
            }
            val open = running
            running += step
            val close = running
            val high = maxOf(open, close) + 1.5
            val low = minOf(open, close) - 1.5
            OhlcvBar(
                timestampSec = baseEpochSec + idx * stepSec,
                open = open,
                high = high,
                low = low,
                close = close,
                volume = if (idx == 44) 45_000L else 12_000L
            )
        }
    }

    private fun buildLiveBullishAnalysis(
        symbol: String = "RELIANCE.NS",
        timeframe: ChartTimeframe = ChartTimeframe.M5,
        source: String = "UPSTOX V3",
        dataStatus: DataStatus = DataStatus.LIVE,
        nowMs: Long = nseOpenMs
    ) = StockDeepAnalysisEngine.analyzeStock(
        symbol = symbol,
        fallbackQuote = null,
        timeframe = timeframe,
        bars = buildBullishBreakoutBars(nowMs - 300_000L, stepSec = if (timeframe == ChartTimeframe.D1) 86_400L else 300L),
        currentPrice = 1045.0,
        previousClose = 995.0,
        dayHigh = 1047.0,
        dayLow = 995.0,
        volume = 250_000L,
        dataStatus = dataStatus,
        source = source,
        dataTimestampEpochMs = nowMs - 2_000L,
        allNews = emptyList(),
        nowEpochMs = nowMs,
        instrumentKey = if (MarketSessionEngine.isIndianSymbol(symbol)) "NSE_EQ|INE002A01018" else null,
        historicalApiStatus = "SUCCESS",
        historicalCandleCount = 45,
        wsSubscriptionStatus = "SUBSCRIBED (FULL)",
        candleAggregationStatus = "LIVE_COMPLETE",
        trend15mDirection = TimeframeTrend.BULLISH,
        isLastCandleConfirmedClosed = true
    )

    @Test
    fun `applyLiveTickToStockAnalysis recomputes recommendation TQS previousClose and diagnostics cleanly`() {
        val bars = buildBullishBreakoutBars(nseOpenMs - 300_000L)
        val initialRest = StockDeepAnalysisEngine.analyzeStock(
            symbol = "RELIANCE.NS",
            fallbackQuote = null,
            timeframe = ChartTimeframe.M5,
            bars = bars,
            currentPrice = bars.last().close,
            previousClose = bars.last().close, // synthetic prior-to-tick prevClose
            dayHigh = bars.last().close + 1.0,
            dayLow = bars.last().close - 1.0,
            volume = 200_000L,
            dataStatus = DataStatus.REST_SNAPSHOT,
            source = "UPSTOX REST",
            dataTimestampEpochMs = nseOpenMs - 10_000L,
            allNews = emptyList(),
            nowEpochMs = nseOpenMs - 5_000L,
            instrumentKey = "NSE_EQ|INE002A01018",
            historicalApiStatus = "SUCCESS",
            historicalCandleCount = bars.size,
            wsSubscriptionStatus = "PENDING_SUB",
            candleAggregationStatus = "SEEDED",
            trend15mDirection = TimeframeTrend.BULLISH,
            isLastCandleConfirmedClosed = true
        ).copy(aiNarrativeExplanation = "AI summary preserved across ticks")

        assertEquals(StockRecommendation.WAIT, initialRest.recommendation)
        assertEquals(0, initialRest.tradeQualityScore?.totalScore)

        val newPrice = bars.last().close + 3.0
        val tick = UpstoxTick(
            instrumentKey = "NSE_EQ|INE002A01018",
            ltp = newPrice,
            volume = 260_000L,
            timestampEpochMs = nseOpenMs,
            closePrice = 995.0
        )

        val updated = MarketTerminalViewModel.applyLiveTickToStockAnalysis(
            currAnalysis = initialRest,
            instrumentKey = "NSE_EQ|INE002A01018",
            tick = tick,
            updatedBars = bars,
            perStatus = DataStatus.LIVE,
            candleAggregationStatus = "LIVE_COMPLETE",
            trend15mDirection = TimeframeTrend.BULLISH,
            isLastCandleConfirmedClosed = true,
            nowMs = nseOpenMs
        )

        assertEquals(DataStatus.LIVE, updated.dataStatus)
        assertEquals("UPSTOX V3", updated.source)
        assertEquals(995.0, updated.previousClose, 0.001)
        assertEquals(newPrice - 995.0, updated.change, 0.001)
        assertEquals(StockRecommendation.BUY_BULLISH, updated.recommendation)
        assertNotNull(updated.stopLoss)
        assertNotNull(updated.target1)
        assertTrue((updated.tradeQualityScore?.totalScore ?: 0) >= 65)
        assertEquals("AI summary preserved across ticks", updated.aiNarrativeExplanation)
        assertEquals(DataStatus.LIVE, updated.chartDiagnostics?.dataSourceStatus)
        assertEquals("SUBSCRIBED (FULL)", updated.chartDiagnostics?.wsSubscriptionStatus)
        assertNull(updated.chartDiagnostics?.signalSuppressionReason)
    }

    @Test
    fun `syncActiveStockAnalysisStatus suppresses BUY_BULLISH to WAIT when Upstox disconnects or goes stale or NSE closes`() {
        val liveBullish = buildLiveBullishAnalysis(
            symbol = "RELIANCE.NS",
            timeframe = ChartTimeframe.M5,
            source = "UPSTOX V3",
            dataStatus = DataStatus.LIVE,
            nowMs = nseOpenMs
        )
        assertEquals(StockRecommendation.BUY_BULLISH, liveBullish.recommendation)
        assertNotNull(liveBullish.stopLoss)
        assertTrue((liveBullish.tradeQualityScore?.totalScore ?: 0) > 0)

        // Still fresh & LIVE -> returns exact same instance (no spurious recomposition)
        val unchanged = MarketTerminalViewModel.syncActiveStockAnalysisStatus(
            analysisState = AsyncPanelState.Success(liveBullish),
            connState = UpstoxConnectionState.LIVE,
            nowMs = nseOpenMs
        )
        assertTrue(unchanged is AsyncPanelState.Success)
        assertSame(liveBullish, (unchanged as AsyncPanelState.Success).data)

        // 1) WebSocket disconnected -> UNAVAILABLE + WAIT + cleared SL/T1/T2 + TQS 0
        val disconnected = (MarketTerminalViewModel.syncActiveStockAnalysisStatus(
            analysisState = AsyncPanelState.Success(liveBullish),
            connState = UpstoxConnectionState.DISCONNECTED,
            nowMs = nseOpenMs
        ) as AsyncPanelState.Success).data
        assertEquals(DataStatus.UNAVAILABLE, disconnected.dataStatus)
        assertEquals(StockRecommendation.WAIT, disconnected.recommendation)
        assertNull(disconnected.entryZoneLow)
        assertNull(disconnected.stopLoss)
        assertNull(disconnected.target1)
        assertNull(disconnected.target2)
        assertEquals(0, disconnected.tradeQualityScore?.totalScore)
        assertEquals(TradeQualityClassification.AVOID_WAIT, disconnected.tradeQualityScore?.classification)
        assertFalse(disconnected.tradeQualityScore?.isDataFresh ?: true)
        assertEquals(DataStatus.UNAVAILABLE, disconnected.chartDiagnostics?.dataSourceStatus)
        assertNotNull(disconnected.suppressionReason)

        // 2) Tick age > STALE_TICK_THRESHOLD_MS while WS connected -> DELAYED + WAIT
        val delayed = (MarketTerminalViewModel.syncActiveStockAnalysisStatus(
            analysisState = AsyncPanelState.Success(liveBullish),
            connState = UpstoxConnectionState.LIVE,
            nowMs = nseOpenMs + 60_000L
        ) as AsyncPanelState.Success).data
        assertEquals(DataStatus.DELAYED, delayed.dataStatus)
        assertEquals(StockRecommendation.WAIT, delayed.recommendation)
        assertNull(delayed.stopLoss)
        assertEquals(0, delayed.tradeQualityScore?.totalScore)

        // 3) NSE closes on M5 intraday chart -> EOD + suppressed to WAIT
        val closedIntraday = buildLiveBullishAnalysis(
            symbol = "RELIANCE.NS",
            timeframe = ChartTimeframe.M5,
            source = "UPSTOX V3",
            dataStatus = DataStatus.LIVE,
            nowMs = nseClosedMs - 1_000L
        )
        val afterNseClose = (MarketTerminalViewModel.syncActiveStockAnalysisStatus(
            analysisState = AsyncPanelState.Success(closedIntraday),
            connState = UpstoxConnectionState.LIVE,
            nowMs = nseClosedMs
        ) as AsyncPanelState.Success).data
        assertEquals(DataStatus.EOD, afterNseClose.dataStatus)
        assertEquals(StockRecommendation.WAIT, afterNseClose.recommendation)
        assertNull(afterNseClose.stopLoss)
        assertEquals(0, afterNseClose.tradeQualityScore?.totalScore)
    }

    @Test
    fun `syncActiveStockAnalysisStatus monitors non-Indian US feeds for session close and over 15m staleness`() {
        val usLive = buildLiveBullishAnalysis(
            symbol = "AAPL",
            timeframe = ChartTimeframe.M5,
            source = "NASDAQ Market Feed",
            dataStatus = DataStatus.LIVE,
            nowMs = usOpenMs
        )
        assertEquals(StockRecommendation.BUY_BULLISH, usLive.recommendation)

        // While US market is open and <15m old -> remains LIVE and actionable
        val stillLive = (MarketTerminalViewModel.syncActiveStockAnalysisStatus(
            analysisState = AsyncPanelState.Success(usLive),
            connState = UpstoxConnectionState.DISCONNECTED, // NSE WS disconnected must NOT affect US feed
            nowMs = usOpenMs + 60_000L
        ) as AsyncPanelState.Success).data
        assertEquals(DataStatus.LIVE, stillLive.dataStatus)
        assertEquals(StockRecommendation.BUY_BULLISH, stillLive.recommendation)

        // After >15m without refresh during open US session -> DELAYED + WAIT
        val usStale = (MarketTerminalViewModel.syncActiveStockAnalysisStatus(
            analysisState = AsyncPanelState.Success(usLive),
            connState = UpstoxConnectionState.DISCONNECTED,
            nowMs = usOpenMs + 16 * 60_000L
        ) as AsyncPanelState.Success).data
        assertEquals(DataStatus.DELAYED, usStale.dataStatus)
        assertEquals(StockRecommendation.WAIT, usStale.recommendation)
        assertNull(usStale.stopLoss)
        assertEquals(0, usStale.tradeQualityScore?.totalScore)

        // After US session close -> EOD + WAIT on M5 intraday
        val usNearClose = buildLiveBullishAnalysis(
            symbol = "AAPL",
            timeframe = ChartTimeframe.M5,
            source = "NASDAQ Market Feed",
            dataStatus = DataStatus.LIVE,
            nowMs = usClosedMs - 2_000L
        )
        val afterUsClose = (MarketTerminalViewModel.syncActiveStockAnalysisStatus(
            analysisState = AsyncPanelState.Success(usNearClose),
            connState = UpstoxConnectionState.DISCONNECTED,
            nowMs = usClosedMs
        ) as AsyncPanelState.Success).data
        assertEquals(DataStatus.EOD, afterUsClose.dataStatus)
        assertEquals(StockRecommendation.WAIT, afterUsClose.recommendation)
        assertNull(afterUsClose.stopLoss)
        assertEquals(0, afterUsClose.tradeQualityScore?.totalScore)
    }

    @Test
    fun `syncActiveStockAnalysisStatus preserves valid D1 EOD Swing analysis within 96h and blocks stale over 96h`() {
        val d1LiveNearClose = buildLiveBullishAnalysis(
            symbol = "RELIANCE.NS",
            timeframe = ChartTimeframe.D1,
            source = "UPSTOX V3",
            dataStatus = DataStatus.LIVE,
            nowMs = nseClosedMs - 1_000L
        )
        assertEquals(StockRecommendation.BUY_BULLISH, d1LiveNearClose.recommendation)

        // NSE closes -> D1 transitions LIVE -> EOD and preserves BUY_BULLISH with EOD/SWING label
        val afterCloseSwing = (MarketTerminalViewModel.syncActiveStockAnalysisStatus(
            analysisState = AsyncPanelState.Success(d1LiveNearClose),
            connState = UpstoxConnectionState.MARKET_CLOSED,
            nowMs = nseClosedMs
        ) as AsyncPanelState.Success).data
        assertEquals(DataStatus.EOD, afterCloseSwing.dataStatus)
        assertEquals(StockRecommendation.BUY_BULLISH, afterCloseSwing.recommendation)
        assertTrue(afterCloseSwing.suggestedHoldingPeriod.startsWith("EOD/SWING"))

        // >96h old EOD Swing -> suppressed to WAIT
        val staleSwing = (MarketTerminalViewModel.syncActiveStockAnalysisStatus(
            analysisState = AsyncPanelState.Success(afterCloseSwing),
            connState = UpstoxConnectionState.MARKET_CLOSED,
            nowMs = nseClosedMs + 97L * 60L * 60L * 1000L
        ) as AsyncPanelState.Success).data
        assertEquals(StockRecommendation.WAIT, staleSwing.recommendation)
        assertNull(staleSwing.stopLoss)
        assertEquals(0, staleSwing.tradeQualityScore?.totalScore)
    }

    @Test
    fun `resolvePreviousClose prefers prior trading day close on intraday bars and WS closePrice over synthetic quote`() {
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("Asia/Kolkata")
        }
        val day1CloseBar = OhlcvBar(
            timestampSec = fmt.parse("2026-12-03 15:25:00")!!.time / 1000L,
            open = 2910.0, high = 2925.0, low = 2905.0, close = 2920.0, volume = 10_000L
        )
        val day2OpenBar = OhlcvBar(
            timestampSec = fmt.parse("2026-12-04 09:15:00")!!.time / 1000L,
            open = 2930.0, high = 2945.0, low = 2928.0, close = 2940.0, volume = 12_000L
        )
        val day2NextBar = OhlcvBar(
            timestampSec = fmt.parse("2026-12-04 09:20:00")!!.time / 1000L,
            open = 2940.0, high = 2955.0, low = 2938.0, close = 2950.0, volume = 15_000L
        )

        val intradayBars = listOf(day1CloseBar, day2OpenBar, day2NextBar)

        // Synthetic UPSTOX V3 quote where previousClose == price must NOT override authoritative WS closePrice
        val syntheticQuote = StockQuote(
            symbol = "RELIANCE.NS",
            shortSymbol = "RELIANCE",
            name = "Reliance",
            primarySector = NseSector.NIFTY_ENERGY,
            sectors = setOf(NseSector.NIFTY_ENERGY),
            price = 2950.0,
            previousClose = 2950.0,
            change = 0.0,
            changePercent = 0.0,
            volume = 15_000L,
            dayHigh = 2955.0,
            dayLow = 2928.0,
            technicals = StockTechnicals(null, null, null, null, null, null, null, null),
            dataStatus = DataStatus.LIVE,
            source = "UPSTOX V3",
            lastUpdatedEpochMs = nseOpenMs
        )
        assertEquals(
            2920.0,
            MarketTerminalViewModel.resolvePreviousClose(
                wsClosePrice = 2920.0,
                cachedQuote = syntheticQuote,
                cachedIdx = null,
                bars = intradayBars,
                timeframe = ChartTimeframe.M5,
                isIndianSymbol = true,
                fallbackPrice = 2950.0
            ),
            0.001
        )

        // When no cachedQuote or wsClosePrice, intraday M5 bars pick Dec 03 close (2920.0), NOT Dec 04 09:15 close (2940.0)
        assertEquals(
            2920.0,
            MarketTerminalViewModel.resolvePreviousClose(
                wsClosePrice = null,
                cachedQuote = null,
                cachedIdx = null,
                bars = intradayBars,
                timeframe = ChartTimeframe.M5,
                isIndianSymbol = true,
                fallbackPrice = 2950.0
            ),
            0.001
        )
    }
}
