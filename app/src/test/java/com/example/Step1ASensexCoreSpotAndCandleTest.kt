package com.example

import androidx.lifecycle.ViewModelStore
import com.example.data.local.BreadthSnapshotEntity
import com.example.data.local.CategorizedWatchlistEntity
import com.example.data.local.ChartPriceLevelEntity
import com.example.data.local.DailyReportHistoryEntity
import com.example.data.local.FiiDiiHistoryEntity
import com.example.data.local.LiveMonitoredTradeEntity
import com.example.data.local.MarketHistoryDao
import com.example.data.local.NewsImpactHistoryEntity
import com.example.data.local.SectorSnapshotEntity
import com.example.data.local.SmartAlertEntity
import com.example.data.local.TradingJournalEntity
import com.example.data.local.UpstoxInstrumentEntity
import com.example.data.remote.CoreMarketStageBundle
import com.example.data.remote.MarketDataProvider
import com.example.data.remote.MarketFeedBundle
import com.example.data.remote.NseDirectPublicBundle
import com.example.data.remote.OfficialNewsRssService
import com.example.data.remote.ParsedStockTimeframe
import com.example.data.remote.upstox.AggregatedUpstoxCandle
import com.example.data.remote.upstox.CandleOrigin
import com.example.data.remote.upstox.CandleSeriesStatus
import com.example.data.remote.upstox.InMemoryUpstoxTokenStorage
import com.example.data.remote.upstox.TickRejectionReason
import com.example.data.remote.upstox.UpstoxTokenStorage
import com.example.data.remote.upstox.UpstoxCandleAggregator
import com.example.data.remote.upstox.UpstoxConnectionState
import com.example.data.remote.upstox.UpstoxControlFrameSender
import com.example.data.remote.upstox.UpstoxFeedMode
import com.example.data.remote.upstox.UpstoxHistoricalApiStatus
import com.example.data.remote.upstox.UpstoxHistoricalClient
import com.example.data.remote.upstox.UpstoxInstrumentMapping
import com.example.data.remote.upstox.UpstoxMarketQuoteClient
import com.example.data.remote.upstox.UpstoxOptionChainClient
import com.example.data.remote.upstox.UpstoxProtobufTestHelper
import com.example.data.remote.upstox.UpstoxRestQuote
import com.example.data.remote.upstox.UpstoxSubscriptionManager
import com.example.data.remote.upstox.UpstoxSubscriptionPriority
import com.example.data.remote.upstox.UpstoxTick
import com.example.data.remote.upstox.UpstoxV3MarketDataClient
import com.example.domain.engine.MarketSessionEngine
import com.example.domain.engine.OhlcvBar
import com.example.domain.model.ApiConnectionStatus
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.DataStatus
import com.example.domain.model.DerivativesChainSnapshot
import com.example.domain.model.FiiDiiDerivativesData
import com.example.domain.model.FiiDiiFlowData
import com.example.domain.model.IndexQuote
import com.example.ui.viewmodel.AsyncPanelState
import com.example.ui.viewmodel.MarketTerminalViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import okhttp3.Call
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okhttp3.WebSocket
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URLDecoder
import java.util.Calendar
import java.util.TimeZone
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class Step1ASensexCoreSpotAndCandleTest {

    private val istTz: TimeZone = TimeZone.getTimeZone("Asia/Kolkata")

    private fun istTimeMs(
        year: Int = 2026,
        month: Int = Calendar.DECEMBER,
        day: Int = 3, // Thursday (valid BSE/NSE trading day)
        hour: Int,
        minute: Int,
        second: Int = 0
    ): Long {
        return Calendar.getInstance(istTz).apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, month)
            set(Calendar.DAY_OF_MONTH, day)
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, second)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    private fun mockHistoricalHttpClient(handler: (url: String) -> Pair<Int, String>): OkHttpClient {
        val interceptor = Interceptor { chain ->
            val request = chain.request()
            val url = request.url.toString()
            val (code, body) = handler(url)
            Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(code)
                .message(if (code == 200) "OK" else "Error")
                .body(body.toResponseBody("application/json".toMediaType()))
                .build()
        }
        return OkHttpClient.Builder().addInterceptor(interceptor).build()
    }

    @Test
    fun `1 SENSEX official mapping resolves BSE_INDEX_SENSEX and internal BSESN bidirectionally`() {
        assertEquals("BSE_INDEX|SENSEX", UpstoxInstrumentMapping.UPSTOX_KEY_SENSEX)
        assertEquals("^BSESN", UpstoxInstrumentMapping.APP_SYMBOL_SENSEX)
        assertEquals("^BSESN", UpstoxInstrumentMapping.toAppSymbol("BSE_INDEX|SENSEX"))
        assertEquals("^BSESN", UpstoxInstrumentMapping.toAppSymbol(" BSE_INDEX|SENSEX "))

        listOf(
            "^BSESN",
            "^BSESN.BO",
            "BSESN",
            "SENSEX",
            "SENSEX 30",
            "BSE SENSEX",
            "BSE:SENSEX",
            "BSE:SENSEX 30",
            "S&P BSE SENSEX"
        ).forEach { alias ->
            assertEquals(
                "Alias '$alias' should map to BSE_INDEX|SENSEX",
                "BSE_INDEX|SENSEX",
                UpstoxInstrumentMapping.toUpstoxKey(alias)
            )
        }

        assertTrue(UpstoxInstrumentMapping.isCoreIndexInstrumentKey(UpstoxInstrumentMapping.UPSTOX_KEY_SENSEX))
        assertTrue(UpstoxInstrumentMapping.isCoreIndexInstrumentKey(UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_50))
        assertTrue(
            UpstoxInstrumentMapping.OFFICIAL_CORE_INDEX_SUBSCRIPTIONS.containsAll(
                setOf(
                    UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_50,
                    UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_BANK,
                    UpstoxInstrumentMapping.UPSTOX_KEY_SENSEX
                )
            )
        )
        // Legacy default set preserved for compatibility
        assertEquals(
            setOf("NSE_INDEX|Nifty 50", "NSE_INDEX|Nifty Bank"),
            UpstoxInstrumentMapping.OFFICIAL_DEFAULT_SUBSCRIPTIONS
        )

        val master = listOf(
            UpstoxInstrumentEntity("BSE_INDEX|SENSEX", "SENSEX", "BSE", "BSE_INDEX", "INDEX", null, "SENSEX", null, null, 1L)
        )
        assertEquals("BSE_INDEX|SENSEX", UpstoxInstrumentMapping.resolveConfirmedIndexKey("^BSESN", master))
        assertEquals("BSE_INDEX|SENSEX", UpstoxInstrumentMapping.resolveConfirmedIndexKey("SENSEX", master))
        assertNull(UpstoxInstrumentMapping.resolveConfirmedIndexKey("^BSESN", emptyList()))
    }

    @Test
    fun `2 SENSEX is included in core WebSocket subscription and survives reconnect without dropping NIFTY 50`() {
        val frames = mutableListOf<String>()
        val manager = UpstoxSubscriptionManager(
            clock = { 1_796_290_000_000L },
            initialCoreKeys = UpstoxInstrumentMapping.OFFICIAL_CORE_INDEX_SUBSCRIPTIONS
        )
        manager.onWebSocketOpened(UpstoxControlFrameSender {
            frames.add(it)
            true
        })

        val active = manager.getActiveSubscriptions()
        assertEquals(3, active.size)
        assertEquals(UpstoxFeedMode.FULL, active[UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_50])
        assertEquals(UpstoxFeedMode.FULL, active[UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_BANK])
        assertEquals(UpstoxFeedMode.FULL, active[UpstoxInstrumentMapping.UPSTOX_KEY_SENSEX])
        assertTrue(frames.any { it.contains("\"method\":\"sub\"") && it.contains("BSE_INDEX|SENSEX") })

        // Dynamic helper on default manager also adds SENSEX cleanly without removing NIFTY
        val dynamicMgr = UpstoxSubscriptionManager(clock = { 1_796_290_000_000L })
        dynamicMgr.ensureCoreIndexSubscriptions()
        assertTrue(dynamicMgr.hasDesiredSubscription(UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_50))
        assertTrue(dynamicMgr.hasDesiredSubscription(UpstoxInstrumentMapping.UPSTOX_KEY_SENSEX))

        // Survives disconnect + non-core reset + reconnect restore
        dynamicMgr.subscribeInstruments(
            keys = listOf("NSE_EQ|INE002A01018"),
            mode = UpstoxFeedMode.LTPC,
            priority = UpstoxSubscriptionPriority.TIER_2_WATCHLIST
        )
        dynamicMgr.resetNonCoreSubscriptions()
        dynamicMgr.onWebSocketOpened(UpstoxControlFrameSender { true })
        val restored = dynamicMgr.getActiveSubscriptions()
        assertEquals(3, restored.size)
        assertEquals(UpstoxFeedMode.FULL, restored[UpstoxInstrumentMapping.UPSTOX_KEY_SENSEX])
        assertEquals(UpstoxFeedMode.FULL, restored[UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_50])
    }

    @Test
    fun `3 NIFTY 50 subscription and signal gating remain unaffected by SENSEX ticks`() {
        val baseMs = istTimeMs(hour = 10, minute = 30, second = 0)
        val aggregator = UpstoxCandleAggregator()
        assertTrue(aggregator.isCandleEnabled(UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_50))
        assertTrue(aggregator.isCandleEnabled(UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_BANK))
        assertTrue(aggregator.isCandleEnabled(UpstoxInstrumentMapping.UPSTOX_KEY_SENSEX))

        // Disable attempt on core instruments must be ignored
        aggregator.disableCandleInstrument(UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_50, baseMs)
        aggregator.disableCandleInstrument(UpstoxInstrumentMapping.UPSTOX_KEY_SENSEX, baseMs)
        assertTrue(aggregator.isCandleEnabled(UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_50))
        assertTrue(aggregator.isCandleEnabled(UpstoxInstrumentMapping.UPSTOX_KEY_SENSEX))

        // SENSEX ticks arriving while NIFTY tick timestamp/LTP/candles remain identical do NOT trigger NIFTY evaluation
        assertFalse(
            MarketTerminalViewModel.shouldEvaluateNiftySignal(
                prevTickTs = baseMs,
                currTickTs = baseMs,
                prevLtp = 24500.0,
                currLtp = 24500.0,
                prevConnState = UpstoxConnectionState.LIVE,
                currConnState = UpstoxConnectionState.LIVE,
                prev3mSig = "LIVE_COMPLETE:36:0:$baseMs",
                curr3mSig = "LIVE_COMPLETE:36:0:$baseMs",
                prev15mSig = "LIVE_COMPLETE:36:0:$baseMs",
                curr15mSig = "LIVE_COMPLETE:36:0:$baseMs"
            )
        )
    }

    @Test
    fun `4 SENSEX 3m and 15m candle aggregation aligns strictly to IST boundaries without fabricating volume`() {
        val agg = UpstoxCandleAggregator()
        val t0915 = istTimeMs(hour = 9, minute = 15, second = 0)
        agg.onConnected(t0915)

        // Aggregate 5 continuous 3-minute intervals (09:15..09:30 IST -> closes one full 15m candle + five 3m candles on 09:30 open)
        val pricesByStep = listOf(81000.0, 81120.0, 81040.0, 81250.0, 81190.0)
        pricesByStep.forEachIndexed { idx, basePrice ->
            val bucketStart = t0915 + idx * 3 * 60_000L
            assertTrue(agg.onTick(UpstoxTick(UpstoxInstrumentMapping.UPSTOX_KEY_SENSEX, basePrice, 0L, bucketStart), bucketStart).accepted)
            assertTrue(agg.onTick(UpstoxTick(UpstoxInstrumentMapping.UPSTOX_KEY_SENSEX, basePrice + 40.0, 0L, bucketStart + 45_000L), bucketStart + 45_000L).accepted)
            assertTrue(agg.onTick(UpstoxTick(UpstoxInstrumentMapping.UPSTOX_KEY_SENSEX, basePrice - 25.0, 0L, bucketStart + 90_000L), bucketStart + 90_000L).accepted)
            assertTrue(agg.onTick(UpstoxTick(UpstoxInstrumentMapping.UPSTOX_KEY_SENSEX, basePrice + 10.0, 0L, bucketStart + 135_000L), bucketStart + 135_000L).accepted)
        }
        // 09:30:00 IST tick closes both the 5th 3m candle (09:27..09:30) and the 1st 15m candle (09:15..09:30)
        val t0930 = istTimeMs(hour = 9, minute = 30, second = 0)
        assertTrue(agg.onTick(UpstoxTick(UpstoxInstrumentMapping.UPSTOX_KEY_SENSEX, 81220.0, 0L, t0930), t0930).accepted)

        val snap3m = agg.getSnapshot(UpstoxInstrumentMapping.UPSTOX_KEY_SENSEX, 3, t0930)
        assertEquals(CandleSeriesStatus.LIVE_COMPLETE, snap3m.status)
        assertEquals(5, snap3m.completedCandles.size)
        assertEquals(0, snap3m.incompleteCount)
        assertEquals(t0915, snap3m.completedCandles.first().bucketStartEpochMs)
        assertEquals(81000.0, snap3m.completedCandles.first().open, 0.001)
        assertEquals(81040.0, snap3m.completedCandles.first().high, 0.001)
        assertEquals(80975.0, snap3m.completedCandles.first().low, 0.001)
        assertEquals(81010.0, snap3m.completedCandles.first().close, 0.001)
        assertFalse(snap3m.isVolumeAvailable)
        assertNull(snap3m.completedCandles.first().volume)
        assertEquals(CandleOrigin.LOCALLY_AGGREGATED_UPSTOX_TICKS, snap3m.origin)

        val snap15m = agg.getSnapshot(UpstoxInstrumentMapping.UPSTOX_KEY_SENSEX, 15, t0930)
        assertEquals(CandleSeriesStatus.LIVE_COMPLETE, snap15m.status)
        assertEquals(1, snap15m.completedCandles.size)
        val first15m = snap15m.completedCandles.first()
        assertEquals(t0915, first15m.bucketStartEpochMs)
        assertEquals(t0930, first15m.bucketEndEpochMs)
        assertEquals(81000.0, first15m.open, 0.001)
        assertEquals(81290.0, first15m.high, 0.001) // 81250 + 40
        assertEquals(80975.0, first15m.low, 0.001)
        assertEquals(81200.0, first15m.close, 0.001) // 81190 + 10
        assertFalse(first15m.isIncomplete)
    }

    @Test
    fun `5 SENSEX rejects invalid, stale, future, out-of-order, duplicate, and outside-IST-hours ticks`() {
        val agg = UpstoxCandleAggregator()
        val nowMs = istTimeMs(hour = 11, minute = 0, second = 0)
        agg.onConnected(nowMs)

        // Outside BSE/NSE hours (09:14:59 and 15:30:00 and Sunday)
        val preOpen = istTimeMs(hour = 9, minute = 14, second = 59)
        assertEquals(
            TickRejectionReason.OUTSIDE_MARKET_HOURS,
            agg.onTick(UpstoxTick(UpstoxInstrumentMapping.UPSTOX_KEY_SENSEX, 81000.0, 0L, preOpen), preOpen).rejectionReason
        )
        val postClose = istTimeMs(hour = 15, minute = 30, second = 0)
        assertEquals(
            TickRejectionReason.OUTSIDE_MARKET_HOURS,
            agg.onTick(UpstoxTick(UpstoxInstrumentMapping.UPSTOX_KEY_SENSEX, 81000.0, 0L, postClose), postClose).rejectionReason
        )
        val sunday = istTimeMs(year = 2026, month = Calendar.DECEMBER, day = 6, hour = 11, minute = 0)
        assertEquals(
            TickRejectionReason.OUTSIDE_MARKET_HOURS,
            agg.onTick(UpstoxTick(UpstoxInstrumentMapping.UPSTOX_KEY_SENSEX, 81000.0, 0L, sunday), sunday).rejectionReason
        )

        // Zero/missing & future timestamps + invalid LTP
        assertEquals(
            TickRejectionReason.INVALID_OR_MISSING_TIMESTAMP,
            agg.onTick(UpstoxTick(UpstoxInstrumentMapping.UPSTOX_KEY_SENSEX, 81000.0, 0L, 0L), nowMs).rejectionReason
        )
        assertEquals(
            TickRejectionReason.FUTURE_TIMESTAMP,
            agg.onTick(UpstoxTick(UpstoxInstrumentMapping.UPSTOX_KEY_SENSEX, 81000.0, 0L, nowMs + 60_000L), nowMs).rejectionReason
        )
        assertEquals(
            TickRejectionReason.INVALID_LTP,
            agg.onTick(UpstoxTick(UpstoxInstrumentMapping.UPSTOX_KEY_SENSEX, 0.0, 0L, nowMs), nowMs).rejectionReason
        )

        // Valid tick followed by duplicate & out-of-order
        assertTrue(agg.onTick(UpstoxTick(UpstoxInstrumentMapping.UPSTOX_KEY_SENSEX, 81050.0, 0L, nowMs), nowMs).accepted)
        assertEquals(
            TickRejectionReason.DUPLICATE_TICK,
            agg.onTick(UpstoxTick(UpstoxInstrumentMapping.UPSTOX_KEY_SENSEX, 81050.0, 0L, nowMs), nowMs).rejectionReason
        )
        assertEquals(
            TickRejectionReason.OUT_OF_ORDER_TICK,
            agg.onTick(UpstoxTick(UpstoxInstrumentMapping.UPSTOX_KEY_SENSEX, 81055.0, 0L, nowMs - 1_000L), nowMs).rejectionReason
        )

        // Disconnect marks forming candle incomplete; stale clock transitions status to STALE without fabricating bars
        agg.onDisconnected(nowMs + 5_000L)
        val disconnSnap = agg.getSnapshot(UpstoxInstrumentMapping.UPSTOX_KEY_SENSEX, 3, nowMs + 5_000L)
        assertEquals(CandleSeriesStatus.DISCONNECTED, disconnSnap.status)
        assertTrue(disconnSnap.formingCandle?.isIncomplete == true)

        agg.onConnected(nowMs + 20_000L)
        val staleSnap = agg.getSnapshot(UpstoxInstrumentMapping.UPSTOX_KEY_SENSEX, 3, nowMs + 20_000L)
        assertEquals(CandleSeriesStatus.STALE, staleSnap.status)

        // Outside IST hours reports MARKET_CLOSED
        val closedSnap = agg.getSnapshot(UpstoxInstrumentMapping.UPSTOX_KEY_SENSEX, 3, postClose)
        assertEquals(CandleSeriesStatus.MARKET_CLOSED, closedSnap.status)
    }

    @Test
    fun `6 SENSEX per-instrument freshness never false-LIVE from NIFTY ticks, rejects future quotes, and never promotes REST to LIVE`() {
        var clockMs = istTimeMs(hour = 11, minute = 15, second = 0)
        val client = UpstoxV3MarketDataClient(
            tokenStorage = InMemoryUpstoxTokenStorage("runtime_token"),
            tickStaleThresholdMs = 15_000L,
            clock = { clockMs }
        )

        // Protobuf binary feed for BSE_INDEX|SENSEX
        val sensexPacket = UpstoxProtobufTestHelper.encodeIndexFullFeedResponse(
            instrumentKey = UpstoxInstrumentMapping.UPSTOX_KEY_SENSEX,
            ltp = 81345.5,
            ltt = clockMs,
            cp = 81000.0
        )
        client.processBinaryBytes(sensexPacket, clockMs)
        assertEquals(UpstoxConnectionState.LIVE, client.connectionState.value)
        assertEquals(DataStatus.LIVE, client.getInstrumentDataStatus(UpstoxInstrumentMapping.UPSTOX_KEY_SENSEX, "^BSESN", clockMs))
        assertEquals(81345.5, client.latestTicks.value[UpstoxInstrumentMapping.UPSTOX_KEY_SENSEX]?.ltp ?: 0.0, 0.001)
        // Strictly per-instrument: NIFTY has received zero ticks -> remains UNAVAILABLE
        assertEquals(DataStatus.UNAVAILABLE, client.getInstrumentDataStatus(UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_50, "^NSEI", clockMs))

        // Advance clock by 20s and push only NIFTY tick -> NIFTY is LIVE, SENSEX degrades to DELAYED
        clockMs += 20_000L
        val niftyPacket = UpstoxProtobufTestHelper.encodeIndexFullFeedResponse(
            instrumentKey = UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_50,
            ltp = 24610.0,
            ltt = clockMs,
            cp = 24500.0
        )
        client.processBinaryBytes(niftyPacket, clockMs)
        assertEquals(DataStatus.LIVE, client.getInstrumentDataStatus(UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_50, "^NSEI", clockMs))
        assertEquals(DataStatus.DELAYED, client.getInstrumentDataStatus(UpstoxInstrumentMapping.UPSTOX_KEY_SENSEX, "^BSESN", clockMs))

        // ViewModel upsertUpstoxIndexQuote rejects future timestamps and preserves valid SENSEX quote
        val idxMap = mutableMapOf<String, IndexQuote>()
        MarketTerminalViewModel.upsertUpstoxIndexQuote(
            target = idxMap,
            appSymbol = "^BSESN",
            nameEn = "Sensex",
            nameHi = "सेंसेक्स",
            tick = UpstoxTick(UpstoxInstrumentMapping.UPSTOX_KEY_SENSEX, 81345.5, 0L, clockMs - 20_000L, closePrice = 81000.0),
            connState = UpstoxConnectionState.LIVE,
            nowMs = clockMs - 20_000L
        )
        assertEquals(DataStatus.LIVE, idxMap["^BSESN"]?.dataStatus)

        MarketTerminalViewModel.upsertUpstoxIndexQuote(
            target = idxMap,
            appSymbol = "^BSESN",
            nameEn = "Sensex",
            nameHi = "सेंसेक्स",
            tick = UpstoxTick(UpstoxInstrumentMapping.UPSTOX_KEY_SENSEX, 99999.0, 0L, clockMs + 60_000L),
            connState = UpstoxConnectionState.LIVE,
            nowMs = clockMs
        )
        assertEquals(81345.5, idxMap["^BSESN"]?.price ?: 0.0, 0.001)

        // REST snapshot for SENSEX must remain REST_SNAPSHOT even when Upstox WS state is LIVE
        val restIndices = MarketTerminalViewModel.mergeUpstoxRestQuotesIntoIndices(
            existingIndices = emptyMap(),
            restQuotes = mapOf(
                UpstoxInstrumentMapping.UPSTOX_KEY_SENSEX to UpstoxRestQuote(
                    instrumentKey = UpstoxInstrumentMapping.UPSTOX_KEY_SENSEX,
                    tradingSymbol = "SENSEX",
                    lastPrice = 81300.0,
                    openPrice = 81050.0,
                    highPrice = 81400.0,
                    lowPrice = 80950.0,
                    previousClose = 81000.0,
                    volume = 0L,
                    netChange = 300.0,
                    changePercent = 0.37,
                    feedTimestampMs = clockMs,
                    fetchedAtMs = clockMs
                )
            ),
            isExchangeOpen = true,
            nowMs = clockMs
        )
        assertEquals(DataStatus.REST_SNAPSHOT, restIndices["^BSESN"]?.dataStatus)
        val synced = MarketTerminalViewModel.syncUpstoxIndicesStatus(restIndices, UpstoxConnectionState.LIVE, clockMs)
        assertEquals(DataStatus.REST_SNAPSHOT, synced["^BSESN"]?.dataStatus)
    }

    @Test
    fun `7 SENSEX historical warm-up via UpstoxHistoricalClient seeds closed 3m and 15m candles and handles failures cleanly`() = runBlocking {
        val nowMs = istTimeMs(hour = 11, minute = 30, second = 0)
        val requestedUrls = mutableListOf<String>()
        var failMode: Int? = null

        val http = mockHistoricalHttpClient { url ->
            val decoded = URLDecoder.decode(url, "UTF-8")
            requestedUrls.add(decoded)
            when (failMode) {
                401 -> 401 to """{"status":"error","errors":[{"message":"Invalid token"}]}"""
                200 -> 200 to """{"status":"success","data":{"candles":[]}}"""
                else -> 200 to """{
                    "status":"success",
                    "data":{
                        "candles":[
                            ["2026-12-03T11:12:00+05:30", 81200.0, 81240.0, 81180.0, 81210.0, 0, 0],
                            ["2026-12-03T11:15:00+05:30", 81210.0, 81260.0, 81200.0, 81250.0, 0, 0]
                        ]
                    }
                }"""
            }
        }

        val client = UpstoxHistoricalClient(
            tokenStorage = InMemoryUpstoxTokenStorage("runtime_token"),
            okHttpClient = http,
            nowProviderMs = { nowMs }
        )

        // 1. Success fetch for BSE_INDEX|SENSEX 3m and seed into aggregator
        val res3m = client.fetchStockChartCandles(
            instrumentKey = UpstoxInstrumentMapping.UPSTOX_KEY_SENSEX,
            timeframe = ChartTimeframe.M3,
            forceRefresh = true
        )
        assertEquals(UpstoxHistoricalApiStatus.SUCCESS, res3m.apiStatus)
        assertEquals(2, res3m.candles.size)
        assertTrue(requestedUrls.any { it.contains("BSE_INDEX|SENSEX") && it.contains("/minutes/3") })

        val agg = UpstoxCandleAggregator()
        agg.onConnected(nowMs)
        agg.seedHistoricalCandles(
            instrumentKey = UpstoxInstrumentMapping.UPSTOX_KEY_SENSEX,
            timeframeMinutes = 3,
            candles = res3m.candles,
            nowEpochMs = nowMs
        )
        // Even after historical warm-up, without a genuine live tick (lastTick == 0L), status stays UNAVAILABLE (never falsely LIVE)
        val preTickSnap = agg.getSnapshot(UpstoxInstrumentMapping.UPSTOX_KEY_SENSEX, 3, nowMs)
        assertEquals(2, preTickSnap.completedCandles.size)
        assertEquals(CandleSeriesStatus.UNAVAILABLE, preTickSnap.status)

        // Rejects bad/incomplete synthetic historical candle during seeding
        agg.seedHistoricalCandles(
            instrumentKey = UpstoxInstrumentMapping.UPSTOX_KEY_SENSEX,
            timeframeMinutes = 3,
            candles = listOf(
                AggregatedUpstoxCandle(
                    instrumentKey = UpstoxInstrumentMapping.UPSTOX_KEY_SENSEX,
                    timeframeMinutes = 3,
                    bucketStartEpochMs = nowMs - 180_000L,
                    bucketEndEpochMs = nowMs,
                    open = Double.NaN,
                    high = 81300.0,
                    low = 81100.0,
                    close = 81200.0,
                    lastTickTimestampEpochMs = nowMs,
                    tickCount = 1,
                    isClosed = true,
                    origin = CandleOrigin.OFFICIAL_EXCHANGE_OHLC
                )
            ),
            nowEpochMs = nowMs
        )
        assertEquals(2, agg.getSnapshot(UpstoxInstrumentMapping.UPSTOX_KEY_SENSEX, 3, nowMs).completedCandles.size)

        // 2. UNAUTHORIZED 401 failure returns UNAUTHORIZED cleanly without fabricating candles
        failMode = 401
        val authFail = client.fetchStockChartCandles(
            instrumentKey = UpstoxInstrumentMapping.UPSTOX_KEY_SENSEX,
            timeframe = ChartTimeframe.M15,
            forceRefresh = true
        )
        assertEquals(UpstoxHistoricalApiStatus.UNAUTHORIZED, authFail.apiStatus)
        assertTrue(authFail.authFailed)
        assertTrue(authFail.candles.isEmpty())

        // 3. EMPTY failure returns EMPTY cleanly without fabricating candles
        failMode = 200
        val emptyRes = client.fetchStockChartCandles(
            instrumentKey = UpstoxInstrumentMapping.UPSTOX_KEY_SENSEX,
            timeframe = ChartTimeframe.M3,
            forceRefresh = true
        )
        assertEquals(UpstoxHistoricalApiStatus.EMPTY, emptyRes.apiStatus)
        assertTrue(emptyRes.candles.isEmpty())
    }

    private class FakeMarketHistoryDao : MarketHistoryDao {
        override suspend fun insertBreadthSnapshot(snapshot: BreadthSnapshotEntity) {}
        override suspend fun insertSectorSnapshots(snapshots: List<SectorSnapshotEntity>) {}
        override suspend fun insertNewsImpact(record: NewsImpactHistoryEntity) {}
        override suspend fun insertFiiDiiHistory(entry: FiiDiiHistoryEntity) {}
        override suspend fun insertDailyReportHistory(entry: DailyReportHistoryEntity) {}
        override suspend fun insertTradingJournalEntry(entry: TradingJournalEntity): Long = 1L
        override suspend fun deleteTradingJournalEntry(id: Long) {}
        override fun observeTradingJournal(): Flow<List<TradingJournalEntity>> = flowOf(emptyList())
        override suspend fun insertSmartAlert(alert: SmartAlertEntity): Long = 1L
        override suspend fun updateSmartAlertEnabled(id: Long, enabled: Boolean) {}
        override suspend fun markSmartAlertTriggered(id: Long, triggeredMs: Long, summary: String) {}
        override suspend fun deleteSmartAlert(id: Long) {}
        override fun observeSmartAlerts(): Flow<List<SmartAlertEntity>> = flowOf(emptyList())
        override fun observeBreadthForDate(universeId: String, dateStr: String): Flow<List<BreadthSnapshotEntity>> = flowOf(emptyList())
        override fun observeRecentBreadth(universeId: String): Flow<List<BreadthSnapshotEntity>> = flowOf(emptyList())
        override suspend fun getRecentBreadthSnapshots(): List<BreadthSnapshotEntity> = emptyList()
        override fun observeAvailableBreadthDates(): Flow<List<String>> = flowOf(emptyList())
        override suspend fun getPreviousDayLastBreadth(universeId: String, todayStr: String): BreadthSnapshotEntity? = null
        override suspend fun getOpeningBreadth(universeId: String, todayStr: String): BreadthSnapshotEntity? = null
        override fun observeSectorSnapshotsForDate(dateStr: String): Flow<List<SectorSnapshotEntity>> = flowOf(emptyList())
        override suspend fun getRecentSectorSnapshots(): List<SectorSnapshotEntity> = emptyList()
        override fun observeNewsImpactHistory(): Flow<List<NewsImpactHistoryEntity>> = flowOf(emptyList())
        override fun observeFiiDiiHistory(): Flow<List<FiiDiiHistoryEntity>> = flowOf(emptyList())
        override fun observeDailyReportHistory(): Flow<List<DailyReportHistoryEntity>> = flowOf(emptyList())
        override suspend fun insertLiveMonitoredTrade(trade: LiveMonitoredTradeEntity): Long = 1L
        override suspend fun updateLiveMonitoredTrade(trade: LiveMonitoredTradeEntity) {}
        override suspend fun deleteLiveMonitoredTrade(id: Long) {}
        override fun observeLiveMonitoredTrades(): Flow<List<LiveMonitoredTradeEntity>> = flowOf(emptyList())
        override suspend fun insertCategorizedWatchlistItem(item: CategorizedWatchlistEntity): Long = 1L
        override suspend fun deleteCategorizedWatchlistItem(id: Long) {}
        override suspend fun deleteCategorizedWatchlistBySymbol(symbol: String, category: String) {}
        override fun observeCategorizedWatchlist(): Flow<List<CategorizedWatchlistEntity>> = flowOf(emptyList())
        override suspend fun insertChartPriceLevel(level: ChartPriceLevelEntity): Long = 1L
        override suspend fun deleteChartPriceLevel(id: Long) {}
        override suspend fun clearChartPriceLevelsForSymbol(symbol: String) {}
        override fun observeChartPriceLevels(symbol: String): Flow<List<ChartPriceLevelEntity>> = flowOf(emptyList())
    }

    private fun noOpCallFactory(): Call.Factory = Call.Factory { req ->
        mockHistoricalHttpClient { 404 to """{"status":"error"}""" }.newCall(req)
    }

    private fun noOpWsFactory(): WebSocket.Factory =
        WebSocket.Factory { request, _ ->
            object : WebSocket {
                override fun request(): Request = request
                override fun queueSize(): Long = 0L
                override fun send(text: String): Boolean = false
                override fun send(bytes: okio.ByteString): Boolean = false
                override fun close(code: Int, reason: String?): Boolean = true
                override fun cancel() {}
            }
        }

    private fun fakeMarketDataProvider(
        indices: Map<String, IndexQuote> = emptyMap(),
        nowMs: Long = istTimeMs(hour = 11, minute = 0)
    ): MarketDataProvider = object : MarketDataProvider {
        override val providerName: String = "TestFallback"
        override val requiresCredentials: Boolean = false
        override fun isConfigured(): Boolean = true
        override suspend fun fetchCoreIndicesAndMacros(): CoreMarketStageBundle = CoreMarketStageBundle(
            indices = indices,
            indexDailyBars = emptyMap(),
            macroQuotes = emptyList(),
            lastSyncEpochMs = nowMs
        )
        override suspend fun fetchFullMarketSnapshot(): MarketFeedBundle = MarketFeedBundle(
            indices = indices,
            macroQuotes = emptyList(),
            stockQuotes = emptyMap(),
            fiiDiiFlow = FiiDiiFlowData("03-Dec-2026", null, null, null, null, null, null, DataStatus.UNAVAILABLE, "Test", "Unavailable"),
            connectionStatus = ApiConnectionStatus.CONNECTED,
            activeProviderName = providerName,
            lastSyncEpochMs = nowMs,
            statusDetail = "OK"
        )
        override suspend fun fetchNseDirectBundlePublic(): NseDirectPublicBundle = NseDirectPublicBundle(
            fiiDiiFlow = FiiDiiFlowData("03-Dec-2026", null, null, null, null, null, null, DataStatus.UNAVAILABLE, "Test", "Unavailable"),
            niftyDerivatives = DerivativesChainSnapshot("NIFTY 50", null, null, null, null, null, null, null, null, DataStatus.UNAVAILABLE, "Test", nowMs, "Unavailable"),
            bankNiftyDerivatives = DerivativesChainSnapshot("BANK NIFTY", null, null, null, null, null, null, null, null, DataStatus.UNAVAILABLE, "Test", nowMs, "Unavailable"),
            fiiDiiDerivatives = FiiDiiDerivativesData(null, null, "Unavailable", DataStatus.UNAVAILABLE, "Test", "Unavailable")
        )
    }

    private fun sensexCandlesJson(): String = """{
        "status":"success",
        "data":{
            "candles":[
                ["2026-12-03T11:12:00+05:30", 81200.0, 81240.0, 81180.0, 81210.0, 0, 0],
                ["2026-12-03T11:15:00+05:30", 81210.0, 81260.0, 81200.0, 81250.0, 0, 0]
            ]
        }
    }"""

    /**
     * Waits for the ViewModel's background core warm-up jobs to finish. Without this, a test's own
     * historical request can be deduplicated onto an in-flight warm-up request (same key and cache
     * generation), so the request this test expects never reaches the HTTP interceptor.
     */
    private fun awaitCoreWarmupSettled(vm: MarketTerminalViewModel, timeoutMs: Long = 5_000L) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (vm.coreWarmupInFlightJobCountForTest() > 0 && System.currentTimeMillis() < deadline) {
            Thread.sleep(10)
        }
    }

    private fun clearAndAwait(store: ViewModelStore) {
        val vms = store.keys().mapNotNull { store[it] as? MarketTerminalViewModel }
        store.clear()
        vms.forEach { it.awaitScopeCompletionForTest() }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `8 BUG-12A clearUpstoxAnalyticsToken cancels warmup jobs, clears registry cooldown cache, and resets SENSEX telemetry`() = runBlocking {
        val mainDispatcher = UnconfinedTestDispatcher()
        Dispatchers.setMain(mainDispatcher)
        val store = ViewModelStore()
        val jobScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val nowMs = System.currentTimeMillis()
            val histNowMs = istTimeMs(hour = 11, minute = 30, second = 0)
            val httpCalls = AtomicInteger(0)
            val tokenStorage = InMemoryUpstoxTokenStorage("token-a")
            // 1. Prime historical client LRU cache and verify cache hit before constructing ViewModel / clearing token
            val sensex3mCalls = AtomicInteger(0)
            val sensex3mHistHttp = mockHistoricalHttpClient { url ->
                val decoded = URLDecoder.decode(url, "UTF-8")
                if (decoded.contains(UpstoxInstrumentMapping.UPSTOX_KEY_SENSEX) && decoded.contains("/minutes/3")) {
                    sensex3mCalls.incrementAndGet()
                }
                httpCalls.incrementAndGet()
                200 to sensexCandlesJson()
            }
            val trackedHistClient = UpstoxHistoricalClient(
                tokenStorage = tokenStorage,
                okHttpClient = sensex3mHistHttp,
                nowProviderMs = { histNowMs }
            )
            val firstFetch = trackedHistClient.fetchStockChartCandles(
                instrumentKey = UpstoxInstrumentMapping.UPSTOX_KEY_SENSEX,
                timeframe = ChartTimeframe.M3,
                forceRefresh = false
            )
            assertEquals("L684", UpstoxHistoricalApiStatus.SUCCESS, firstFetch.apiStatus)
            assertFalse("L685", firstFetch.fromCache)
            val callsAfterFirst = sensex3mCalls.get()
            assertTrue("Expected firstFetch to issue HTTP request(s)", callsAfterFirst > 0)

            val cachedFetch = trackedHistClient.fetchStockChartCandles(
                instrumentKey = UpstoxInstrumentMapping.UPSTOX_KEY_SENSEX,
                timeframe = ChartTimeframe.M3,
                forceRefresh = false
            )
            assertEquals("L694", UpstoxHistoricalApiStatus.SUCCESS, cachedFetch.apiStatus)
            assertTrue("L695", cachedFetch.fromCache)
            assertEquals("L696", callsAfterFirst, sensex3mCalls.get())

            val offlineHttp = mockHistoricalHttpClient { 404 to "{}" }
            val upstoxClient = UpstoxV3MarketDataClient(
                tokenStorage = tokenStorage,
                callFactory = noOpCallFactory(),
                webSocketFactory = noOpWsFactory(),
                tickStaleThresholdMs = 60_000L
            )
            val vm = MarketTerminalViewModel(
                currentUserId = null,
                cloudRepository = null,
                historyDao = FakeMarketHistoryDao(),
                marketProvider = fakeMarketDataProvider(nowMs = nowMs),
                newsService = OfficialNewsRssService(httpClient = offlineHttp),
                upstoxTokenStorage = tokenStorage,
                upstoxClient = upstoxClient,
                upstoxQuoteClient = UpstoxMarketQuoteClient(tokenStorage = tokenStorage, httpClient = offlineHttp, sleeper = {}),
                upstoxHistoricalClient = trackedHistClient,
                upstoxOptionChainClient = UpstoxOptionChainClient(tokenStorage = tokenStorage, okHttpClient = offlineHttp, backoffDelayFn = {})
            )
            store.put("vm", vm)
            awaitCoreWarmupSettled(vm)

            // 2. Register in-flight core warm-up jobs + cooldown entries
            val cancelled3m = AtomicBoolean(false)
            val cancelled15m = AtomicBoolean(false)
            val job3m: Job = jobScope.launch(start = CoroutineStart.UNDISPATCHED) {
                try {
                    awaitCancellation()
                } finally {
                    cancelled3m.set(true)
                }
            }
            val job15m: Job = jobScope.launch(start = CoroutineStart.UNDISPATCHED) {
                try {
                    awaitCancellation()
                } finally {
                    cancelled15m.set(true)
                }
            }
            vm.registerCoreWarmupJobForTest(UpstoxInstrumentMapping.UPSTOX_KEY_SENSEX to 3, job3m, nowMs)
            vm.registerCoreWarmupJobForTest(UpstoxInstrumentMapping.UPSTOX_KEY_SENSEX to 15, job15m, nowMs)
            assertTrue("L738", vm.coreWarmupInFlightJobCountForTest() >= 2)
            assertTrue("L739", vm.coreWarmupLastAttemptMsCountForTest() >= 2)
            val genBefore = vm.currentCoreWarmupSessionGenerationForTest()

            // 3. Seed closed candles & push genuine SENSEX tick so telemetry fields are populated
            val seededAt = istTimeMs(hour = 11, minute = 20, second = 0)
            upstoxClient.candleAggregator.seedHistoricalCandles(
                instrumentKey = UpstoxInstrumentMapping.UPSTOX_KEY_SENSEX,
                timeframeMinutes = 3,
                candles = firstFetch.candles,
                nowEpochMs = seededAt
            )
            upstoxClient.candleAggregator.seedHistoricalCandles(
                instrumentKey = UpstoxInstrumentMapping.UPSTOX_KEY_SENSEX,
                timeframeMinutes = 15,
                candles = listOf(
                    AggregatedUpstoxCandle(
                        instrumentKey = UpstoxInstrumentMapping.UPSTOX_KEY_SENSEX,
                        timeframeMinutes = 15,
                        bucketStartEpochMs = istTimeMs(hour = 11, minute = 0, second = 0),
                        bucketEndEpochMs = istTimeMs(hour = 11, minute = 15, second = 0),
                        open = 81100.0,
                        high = 81200.0,
                        low = 81050.0,
                        close = 81180.0,
                        lastTickTimestampEpochMs = istTimeMs(hour = 11, minute = 14, second = 0),
                        tickCount = 5,
                        isClosed = true,
                        origin = CandleOrigin.OFFICIAL_EXCHANGE_OHLC
                    )
                ),
                nowEpochMs = seededAt
            )
            val tickTs = System.currentTimeMillis()
            val sensexPacket = UpstoxProtobufTestHelper.encodeIndexFullFeedResponse(
                instrumentKey = UpstoxInstrumentMapping.UPSTOX_KEY_SENSEX,
                ltp = 81345.5,
                ltt = tickTs,
                cp = 81000.0
            )
            upstoxClient.processBinaryBytes(sensexPacket, tickTs)
            withTimeout(2_000L) {
                while (vm.uiState.value.upstoxSensexLtp == null ||
                    vm.uiState.value.upstoxSensexLastTickMs == 0L ||
                    vm.uiState.value.upstoxSensexTickAgeSeconds == null ||
                    vm.uiState.value.upstoxSensex3mClosedCount == 0
                ) {
                    yield()
                }
            }
            assertEquals("L788", 81345.5, vm.uiState.value.upstoxSensexLtp ?: 0.0, 0.001)
            assertTrue("L789", vm.uiState.value.upstoxSensexLastTickMs > 0L)
            assertNotNull("L790", vm.uiState.value.upstoxSensexTickAgeSeconds)
            assertTrue("L791", vm.uiState.value.upstoxSensex3mClosedCount > 0)
            assertTrue("L792", vm.uiState.value.upstoxSensex15mClosedCount > 0)

            val sensex3mCallsBeforeClear = sensex3mCalls.get()

            // 4. Execute clearUpstoxAnalyticsToken()
            vm.clearUpstoxAnalyticsToken()

            // Verify job cancellation, registry clear, cooldown clear, generation bump, token clear
            assertTrue("L800", job3m.isCancelled)
            assertTrue("L801", job15m.isCancelled)
            assertTrue("L802", cancelled3m.get())
            assertTrue("L803", cancelled15m.get())
            assertEquals("L804", 0, vm.coreWarmupInFlightJobCountForTest())
            assertEquals("L805", 0, vm.coreWarmupLastAttemptMsCountForTest())
            assertEquals("L806", genBefore + 1L, vm.currentCoreWarmupSessionGenerationForTest())
            assertFalse("L807", tokenStorage.isTokenConfigured())

            // Verify all SENSEX telemetry fields reset
            val cleared = vm.uiState.value
            assertNull("L811", cleared.upstoxSensexLtp)
            assertEquals("L812", 0L, cleared.upstoxSensexLastTickMs)
            assertNull("L813", cleared.upstoxSensexTickAgeSeconds)
            assertEquals("L814", CandleSeriesStatus.UNAVAILABLE, cleared.upstoxSensex3mStatus)
            assertEquals("L815", CandleSeriesStatus.UNAVAILABLE, cleared.upstoxSensex15mStatus)
            assertEquals("L816", 0, cleared.upstoxSensex3mClosedCount)
            assertEquals("L817", 0, cleared.upstoxSensex15mClosedCount)
            assertEquals("L818", 0, cleared.upstoxSensex3mIncompleteCount)
            assertEquals("L819", 0, cleared.upstoxSensex15mIncompleteCount)

            // Verify historical client LRU cache was cleared: new token forces fresh HTTP call
            tokenStorage.saveAnalyticsToken("token-b")
            awaitCoreWarmupSettled(vm)
            val afterClearFetch = trackedHistClient.fetchStockChartCandles(
                instrumentKey = UpstoxInstrumentMapping.UPSTOX_KEY_SENSEX,
                timeframe = ChartTimeframe.M3,
                forceRefresh = false
            )
            assertEquals("L828", UpstoxHistoricalApiStatus.SUCCESS, afterClearFetch.apiStatus)
            // A cache hit is acceptable here: the VM's own warm-up may refill the cache with a post-clear
            // HTTP call for the new token, and the result then belongs to the new session. What matters is
            // that the old session's cache did not answer, which the HTTP call count below verifies.
            assertTrue("Expected cache miss after token clear to issue fresh HTTP request(s)", sensex3mCalls.get() > sensex3mCallsBeforeClear)
        } finally {
            jobScope.cancel()
            clearAndAwait(store)
            Dispatchers.resetMain()
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `9 BUG-12A clearUpstoxAnalyticsToken removes UPSTOX V3 and REST SENSEX quotes but preserves non-Upstox SENSEX`() = runBlocking {
        val nowMs = istTimeMs(hour = 11, minute = 15, second = 0)
        val sensexV3 = IndexQuote("^BSESN", "Sensex", "सेंसेक्स", 81300.0, 300.0, 0.37, 81050.0, 81400.0, 80950.0, DataStatus.LIVE, "UPSTOX V3", nowMs)
        val sensexRest = sensexV3.copy(dataStatus = DataStatus.REST_SNAPSHOT, source = "UPSTOX REST")
        val sensexExternal = sensexV3.copy(dataStatus = DataStatus.DELAYED, source = "Yahoo Finance")
        val niftyQuote = IndexQuote("^NSEI", "Nifty 50", "निफ्टी 50", 24500.0, 100.0, 0.41, 24400.0, 24550.0, 24380.0, DataStatus.LIVE, "UPSTOX V3", nowMs)

        // Direct helper assertions for UPSTOX V3, UPSTOX REST, lowercase, and non-Upstox sources
        assertNull(MarketTerminalViewModel.removeUpstoxSensexQuote(mapOf("^BSESN" to sensexV3, "^NSEI" to niftyQuote))["^BSESN"])
        assertNotNull(MarketTerminalViewModel.removeUpstoxSensexQuote(mapOf("^BSESN" to sensexV3, "^NSEI" to niftyQuote))["^NSEI"])
        assertNull(MarketTerminalViewModel.removeUpstoxSensexQuote(mapOf("^BSESN" to sensexRest))["^BSESN"])
        assertNull(MarketTerminalViewModel.removeUpstoxSensexQuote(mapOf("^BSESN" to sensexV3.copy(source = "upstox v3")))["^BSESN"])
        val kept = MarketTerminalViewModel.removeUpstoxSensexQuote(mapOf("^BSESN" to sensexExternal))
        assertEquals("Yahoo Finance", kept["^BSESN"]?.source)
        assertEquals(81300.0, kept["^BSESN"]?.price ?: 0.0, 0.001)

        // End-to-end ViewModel verification: UPSTOX V3 SENSEX removed; non-Upstox SENSEX preserved
        val mainDispatcher = UnconfinedTestDispatcher()
        Dispatchers.setMain(mainDispatcher)
        val storeV3 = ViewModelStore()
        val storeExt = ViewModelStore()
        try {
            val offlineHttp = mockHistoricalHttpClient { 404 to "{}" }

            // Case A: UPSTOX V3 tick populates uiState.indices["^BSESN"] -> clearUpstoxAnalyticsToken removes it
            val tokenV3 = InMemoryUpstoxTokenStorage("token-v3")
            val wsV3 = UpstoxV3MarketDataClient(
                tokenStorage = tokenV3,
                callFactory = noOpCallFactory(),
                webSocketFactory = noOpWsFactory(),
                tickStaleThresholdMs = 60_000L
            )
            val vmV3 = MarketTerminalViewModel(
                currentUserId = null,
                cloudRepository = null,
                historyDao = FakeMarketHistoryDao(),
                marketProvider = fakeMarketDataProvider(nowMs = nowMs),
                newsService = OfficialNewsRssService(httpClient = offlineHttp),
                upstoxTokenStorage = tokenV3,
                upstoxClient = wsV3,
                upstoxQuoteClient = UpstoxMarketQuoteClient(tokenStorage = tokenV3, httpClient = offlineHttp, sleeper = {}),
                upstoxHistoricalClient = UpstoxHistoricalClient(tokenStorage = tokenV3, okHttpClient = offlineHttp, nowProviderMs = { nowMs }),
                upstoxOptionChainClient = UpstoxOptionChainClient(tokenStorage = tokenV3, okHttpClient = offlineHttp, backoffDelayFn = {})
            )
            storeV3.put("vmV3", vmV3)

            val tickTs = System.currentTimeMillis()
            wsV3.processBinaryBytes(
                UpstoxProtobufTestHelper.encodeIndexFullFeedResponse(
                    instrumentKey = UpstoxInstrumentMapping.UPSTOX_KEY_SENSEX,
                    ltp = 81345.5,
                    ltt = tickTs,
                    cp = 81000.0
                ),
                tickTs
            )
            withTimeout(10_000L) {
                while (vmV3.uiState.value.indices["^BSESN"] == null) {
                    yield()
                }
            }
            assertTrue(vmV3.uiState.value.indices["^BSESN"]?.source?.startsWith("UPSTOX", ignoreCase = true) == true)

            vmV3.clearUpstoxAnalyticsToken()
            assertNull(vmV3.uiState.value.indices["^BSESN"])

            // Case B: Non-Upstox SENSEX quote from MarketDataProvider -> clearUpstoxAnalyticsToken preserves it
            val tokenExt = InMemoryUpstoxTokenStorage("token-ext")
            val vmExt = MarketTerminalViewModel(
                currentUserId = null,
                cloudRepository = null,
                historyDao = FakeMarketHistoryDao(),
                marketProvider = fakeMarketDataProvider(indices = mapOf("^BSESN" to sensexExternal), nowMs = nowMs),
                newsService = OfficialNewsRssService(httpClient = offlineHttp),
                upstoxTokenStorage = tokenExt,
                upstoxClient = UpstoxV3MarketDataClient(
                    tokenStorage = tokenExt,
                    callFactory = noOpCallFactory(),
                    webSocketFactory = noOpWsFactory()
                ),
                upstoxQuoteClient = UpstoxMarketQuoteClient(tokenStorage = tokenExt, httpClient = offlineHttp, sleeper = {}),
                upstoxHistoricalClient = UpstoxHistoricalClient(tokenStorage = tokenExt, okHttpClient = offlineHttp, nowProviderMs = { nowMs }),
                upstoxOptionChainClient = UpstoxOptionChainClient(tokenStorage = tokenExt, okHttpClient = offlineHttp, backoffDelayFn = {})
            )
            storeExt.put("vmExt", vmExt)

            vmExt.refreshMarketData()
            withTimeout(2_000L) {
                while (vmExt.uiState.value.indices["^BSESN"] == null) {
                    yield()
                }
            }
            assertEquals("Yahoo Finance", vmExt.uiState.value.indices["^BSESN"]?.source)

            vmExt.clearUpstoxAnalyticsToken()
            val afterExtClear = vmExt.uiState.value.indices["^BSESN"]
            assertNotNull(afterExtClear)
            assertEquals("Yahoo Finance", afterExtClear?.source)
            assertEquals(81300.0, afterExtClear?.price ?: 0.0, 0.001)
        } finally {
            clearAndAwait(storeV3)
            clearAndAwait(storeExt)
            Dispatchers.resetMain()
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `10 BUG-12A warmup started under old token cannot seed candles after clearUpstoxAnalyticsToken races with HTTP completion`() = runBlocking {
        // Direct guard helper assertions
        assertTrue(MarketTerminalViewModel.shouldSeedWarmupCandlesForSession(capturedGen = 0L, currentGen = 0L, isTokenConfigured = true))
        assertFalse(MarketTerminalViewModel.shouldSeedWarmupCandlesForSession(capturedGen = 0L, currentGen = 1L, isTokenConfigured = true))
        assertFalse(MarketTerminalViewModel.shouldSeedWarmupCandlesForSession(capturedGen = 1L, currentGen = 1L, isTokenConfigured = false))
        assertFalse(MarketTerminalViewModel.shouldSeedWarmupCandlesForSession(capturedGen = 0L, currentGen = 1L, isTokenConfigured = false))

        val mainDispatcher = UnconfinedTestDispatcher()
        Dispatchers.setMain(mainDispatcher)
        val store = ViewModelStore()
        try {
            val sensex3mEntered = CountDownLatch(1)
            val releaseOldHttp = CountDownLatch(1)
            val sensex3mCompleted = CompletableDeferred<Unit>()
            val sensexRequestCount = AtomicInteger(0)

            val histHttp = OkHttpClient.Builder()
                .addInterceptor { chain ->
                    val request = chain.request()
                    val decodedUrl = URLDecoder.decode(request.url.toString(), "UTF-8")
                    if (decodedUrl.contains(UpstoxInstrumentMapping.UPSTOX_KEY_SENSEX) && decodedUrl.contains("/minutes/3")) {
                        sensexRequestCount.incrementAndGet()
                        sensex3mEntered.countDown()
                        try {
                            releaseOldHttp.await(3, TimeUnit.SECONDS)
                        } catch (_: InterruptedException) {
                            // Even if OkHttp thread is interrupted during cancellation, return 200 to simulate race with completed response
                        }
                        sensex3mCompleted.complete(Unit)
                        Response.Builder()
                            .request(request)
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .body(sensexCandlesJson().toResponseBody("application/json".toMediaType()))
                            .build()
                    } else {
                        Response.Builder()
                            .request(request)
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .body("""{"status":"success","data":{"candles":[]}}""".toResponseBody("application/json".toMediaType()))
                            .build()
                    }
                }
                .build()

            val nowMs = istTimeMs(hour = 11, minute = 30, second = 0)
            val tokenStorage = InMemoryUpstoxTokenStorage("old-session-token")
            val histClient = UpstoxHistoricalClient(
                tokenStorage = tokenStorage,
                okHttpClient = histHttp,
                nowProviderMs = { nowMs }
            )
            val offlineHttp = mockHistoricalHttpClient { 404 to "{}" }
            val upstoxClient = UpstoxV3MarketDataClient(
                tokenStorage = tokenStorage,
                callFactory = noOpCallFactory(),
                webSocketFactory = noOpWsFactory()
            )
            val vm = MarketTerminalViewModel(
                currentUserId = null,
                cloudRepository = null,
                historyDao = FakeMarketHistoryDao(),
                marketProvider = fakeMarketDataProvider(nowMs = nowMs),
                newsService = OfficialNewsRssService(httpClient = offlineHttp),
                upstoxTokenStorage = tokenStorage,
                upstoxClient = upstoxClient,
                upstoxQuoteClient = UpstoxMarketQuoteClient(tokenStorage = tokenStorage, httpClient = offlineHttp, sleeper = {}),
                upstoxHistoricalClient = histClient,
                upstoxOptionChainClient = UpstoxOptionChainClient(tokenStorage = tokenStorage, okHttpClient = offlineHttp, backoffDelayFn = {})
            )
            store.put("vm", vm)

            val genBefore = vm.currentCoreWarmupSessionGenerationForTest()
            vm.triggerCoreWarmupForTest(forceHeal = true)
            assertTrue("Expected SENSEX 3m warm-up HTTP call to enter interceptor", sensex3mEntered.await(3, TimeUnit.SECONDS))
            assertTrue("Expected SENSEX 3m request count == 1", sensexRequestCount.get() == 1)

            // Capture actual old warm-up Job BEFORE clearing token so we join the exact coroutine deterministically
            val oldWarmupJob = vm.coreWarmupJobForTest(UpstoxInstrumentMapping.UPSTOX_KEY_SENSEX to 3)
            assertNotNull("Expected in-flight SENSEX 3m warm-up Job to be registered", oldWarmupJob)

            // Clear token mid-flight and immediately release the blocked HTTP 200 candle response
            vm.clearUpstoxAnalyticsToken()
            assertEquals(genBefore + 1L, vm.currentCoreWarmupSessionGenerationForTest())
            releaseOldHttp.countDown()

            withTimeout(3_000L) {
                oldWarmupJob!!.join()
                sensex3mCompleted.await()
            }
            assertTrue("Expected old warm-up Job to be cancelled", oldWarmupJob!!.isCancelled)

            // Old warm-up coroutine must NOT seed candles into the aggregator
            val snap3m = upstoxClient.candleAggregator.getSnapshot(UpstoxInstrumentMapping.UPSTOX_KEY_SENSEX, 3, nowMs)
            val snap15m = upstoxClient.candleAggregator.getSnapshot(UpstoxInstrumentMapping.UPSTOX_KEY_SENSEX, 15, nowMs)
            assertTrue("Old session warm-up must not seed 3m candles after token clear", snap3m.completedCandles.isEmpty())
            assertTrue("Old session warm-up must not seed 15m candles after token clear", snap15m.completedCandles.isEmpty())
            assertEquals(0, vm.coreWarmupInFlightJobCountForTest())
            assertEquals(0, vm.coreWarmupLastAttemptMsCountForTest())
        } finally {
            clearAndAwait(store)
            Dispatchers.resetMain()
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `11 BUG-12B in-flight loadStockDeepAnalysis for SENSEX is cancelled on token clear and cannot seed candles or overwrite state`() = runBlocking {
        val mainDispatcher = UnconfinedTestDispatcher()
        Dispatchers.setMain(mainDispatcher)
        val store = ViewModelStore()
        try {
            val chartHttpEntered = CountDownLatch(1)
            val releaseChartHttp = CountDownLatch(1)
            val chartHttpCompleted = CompletableDeferred<Unit>()
            val allowChartInterceptor = AtomicBoolean(false)

            val histHttp = OkHttpClient.Builder()
                .addInterceptor { chain ->
                    val request = chain.request()
                    val decodedUrl = URLDecoder.decode(request.url.toString(), "UTF-8")
                    if (allowChartInterceptor.get() &&
                        decodedUrl.contains(UpstoxInstrumentMapping.UPSTOX_KEY_SENSEX) &&
                        decodedUrl.contains("/minutes/3") &&
                        chartHttpEntered.count > 0L
                    ) {
                        chartHttpEntered.countDown()
                        try {
                            releaseChartHttp.await(3, TimeUnit.SECONDS)
                        } catch (_: InterruptedException) {
                            // Still return 200 to simulate race where response completes right after cancellation
                        }
                        chartHttpCompleted.complete(Unit)
                        Response.Builder()
                            .request(request)
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .body(sensexCandlesJson().toResponseBody("application/json".toMediaType()))
                            .build()
                    } else {
                        Response.Builder()
                            .request(request)
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .body("""{"status":"success","data":{"candles":[]}}""".toResponseBody("application/json".toMediaType()))
                            .build()
                    }
                }
                .build()

            val nowMs = istTimeMs(hour = 11, minute = 30, second = 0)
            val tokenStorage = InMemoryUpstoxTokenStorage("chart-session-token")
            val histClient = UpstoxHistoricalClient(
                tokenStorage = tokenStorage,
                okHttpClient = histHttp,
                nowProviderMs = { nowMs }
            )
            val offlineHttp = mockHistoricalHttpClient { 404 to "{}" }
            val upstoxClient = UpstoxV3MarketDataClient(
                tokenStorage = tokenStorage,
                callFactory = noOpCallFactory(),
                webSocketFactory = noOpWsFactory()
            )
            val vm = MarketTerminalViewModel(
                currentUserId = null,
                cloudRepository = null,
                historyDao = FakeMarketHistoryDao(),
                marketProvider = fakeMarketDataProvider(nowMs = nowMs),
                newsService = OfficialNewsRssService(httpClient = offlineHttp),
                upstoxTokenStorage = tokenStorage,
                upstoxClient = upstoxClient,
                upstoxQuoteClient = UpstoxMarketQuoteClient(tokenStorage = tokenStorage, httpClient = offlineHttp, sleeper = {}),
                upstoxHistoricalClient = histClient,
                upstoxOptionChainClient = UpstoxOptionChainClient(tokenStorage = tokenStorage, okHttpClient = offlineHttp, backoffDelayFn = {})
            )
            store.put("vm", vm)

            awaitCoreWarmupSettled(vm)
            allowChartInterceptor.set(true)
            vm.loadStockDeepAnalysis(
                symbol = UpstoxInstrumentMapping.APP_SYMBOL_SENSEX,
                timeframe = ChartTimeframe.M3,
                forceRefresh = true
            )
            assertTrue("Expected loadStockDeepAnalysis SENSEX 3m HTTP call to enter interceptor", chartHttpEntered.await(3, TimeUnit.SECONDS))

            val chartJob = vm.loadStockChartJobForTest()
            assertNotNull("Expected active loadStockChartJob before token clear", chartJob)

            vm.clearUpstoxAnalyticsToken()
            releaseChartHttp.countDown()

            withTimeout(3_000L) {
                chartJob!!.join()
                chartHttpCompleted.await()
            }
            assertTrue("Expected active chart job to be cancelled on token clear", chartJob!!.isCancelled)

            val snap3m = upstoxClient.candleAggregator.getSnapshot(UpstoxInstrumentMapping.UPSTOX_KEY_SENSEX, 3, nowMs)
            assertTrue("Old chart response must not seed 3m candles after token clear", snap3m.completedCandles.isEmpty())
            assertFalse(
                "Old chart response must not overwrite stockAnalysisState with Success after token clear",
                vm.uiState.value.stockAnalysisState is AsyncPanelState.Success
            )
        } finally {
            clearAndAwait(store)
            Dispatchers.resetMain()
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `12 BUG-12B failed clearAnalyticsToken does not report successful logout and still disconnects safely`() = runBlocking {
        val mainDispatcher = UnconfinedTestDispatcher()
        Dispatchers.setMain(mainDispatcher)
        val store = ViewModelStore()
        try {
            val secretToken = "sensitive-secret-token-value-123"
            val configuredFlow = MutableStateFlow(true)
            val failingStorage = object : UpstoxTokenStorage {
                override fun getAnalyticsToken(): String? = secretToken
                override fun saveAnalyticsToken(token: String): Boolean = true
                override fun clearAnalyticsToken(): Boolean {
                    configuredFlow.value = false
                    return false
                }
                override fun isTokenConfigured(): Boolean = configuredFlow.value
                override val isConfiguredFlow: Flow<Boolean> = configuredFlow.asStateFlow()
            }
            val nowMs = istTimeMs(hour = 11, minute = 30, second = 0)
            val offlineHttp = mockHistoricalHttpClient { 404 to "{}" }
            val vm = MarketTerminalViewModel(
                currentUserId = null,
                cloudRepository = null,
                historyDao = FakeMarketHistoryDao(),
                marketProvider = fakeMarketDataProvider(nowMs = nowMs),
                newsService = OfficialNewsRssService(httpClient = offlineHttp),
                upstoxTokenStorage = failingStorage,
                upstoxClient = UpstoxV3MarketDataClient(
                    tokenStorage = failingStorage,
                    callFactory = noOpCallFactory(),
                    webSocketFactory = noOpWsFactory()
                ),
                upstoxQuoteClient = UpstoxMarketQuoteClient(tokenStorage = failingStorage, httpClient = offlineHttp, sleeper = {}),
                upstoxHistoricalClient = UpstoxHistoricalClient(tokenStorage = failingStorage, okHttpClient = offlineHttp, nowProviderMs = { nowMs }),
                upstoxOptionChainClient = UpstoxOptionChainClient(tokenStorage = failingStorage, okHttpClient = offlineHttp, backoffDelayFn = {})
            )
            store.put("vm", vm)

            val genBefore = vm.currentCoreWarmupSessionGenerationForTest()
            vm.clearUpstoxAnalyticsToken()

            val msg = vm.uiState.value.userMessage.orEmpty()
            assertTrue("Expected failure message when clearAnalyticsToken returns false, got: $msg", msg.contains("Failed", ignoreCase = true))
            assertFalse("Message must never expose token value", msg.contains(secretToken))
            assertFalse("Message must not report successful clear", msg.contains("cleared from secure storage", ignoreCase = true))
            assertFalse(vm.uiState.value.upstoxTokenConfigured)
            assertEquals(genBefore + 1L, vm.currentCoreWarmupSessionGenerationForTest())
        } finally {
            clearAndAwait(store)
            Dispatchers.resetMain()
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `13 BUG-12B non-Upstox chart loading remains unaffected by clearUpstoxAnalyticsToken`() = runBlocking {
        val mainDispatcher = UnconfinedTestDispatcher()
        Dispatchers.setMain(mainDispatcher)
        val store = ViewModelStore()
        try {
            val nowMs = istTimeMs(hour = 11, minute = 30, second = 0)
            val providerEntered = CompletableDeferred<Unit>()
            val releaseProvider = CompletableDeferred<Unit>()
            val sampleBars = (0 until 25).map { idx ->
                val tsSec = (nowMs / 1000L) - (25 - idx) * 86_400L
                OhlcvBar(tsSec, 180.0 + idx, 182.0 + idx, 179.0 + idx, 181.0 + idx, 1_000_000L)
            }
            val nonUpstoxProvider = object : MarketDataProvider {
                override val providerName: String = "TestUsProvider"
                override val requiresCredentials: Boolean = false
                override fun isConfigured(): Boolean = true
                override suspend fun fetchCoreIndicesAndMacros(): CoreMarketStageBundle = CoreMarketStageBundle(
                    indices = emptyMap(),
                    indexDailyBars = emptyMap(),
                    macroQuotes = emptyList(),
                    lastSyncEpochMs = nowMs
                )
                override suspend fun fetchFullMarketSnapshot(): MarketFeedBundle = MarketFeedBundle(
                    indices = emptyMap(),
                    macroQuotes = emptyList(),
                    stockQuotes = emptyMap(),
                    fiiDiiFlow = FiiDiiFlowData("03-Dec-2026", null, null, null, null, null, null, DataStatus.UNAVAILABLE, "Test", "Unavailable"),
                    connectionStatus = ApiConnectionStatus.CONNECTED,
                    activeProviderName = providerName,
                    lastSyncEpochMs = nowMs,
                    statusDetail = "OK"
                )
                override suspend fun fetchNseDirectBundlePublic(): NseDirectPublicBundle = NseDirectPublicBundle(
                    fiiDiiFlow = FiiDiiFlowData("03-Dec-2026", null, null, null, null, null, null, DataStatus.UNAVAILABLE, "Test", "Unavailable"),
                    niftyDerivatives = DerivativesChainSnapshot("NIFTY 50", null, null, null, null, null, null, null, null, DataStatus.UNAVAILABLE, "Test", nowMs, "Unavailable"),
                    bankNiftyDerivatives = DerivativesChainSnapshot("BANK NIFTY", null, null, null, null, null, null, null, null, DataStatus.UNAVAILABLE, "Test", nowMs, "Unavailable"),
                    fiiDiiDerivatives = FiiDiiDerivativesData(null, null, "Unavailable", DataStatus.UNAVAILABLE, "Test", "Unavailable")
                )
                override suspend fun fetchStockTimeframeBars(symbol: String, timeframe: ChartTimeframe): ParsedStockTimeframe {
                    providerEntered.complete(Unit)
                    releaseProvider.await()
                    return ParsedStockTimeframe(
                        symbol = symbol,
                        timeframe = timeframe,
                        regularMarketPrice = 205.0,
                        previousClose = 203.0,
                        dayHigh = 207.0,
                        dayLow = 202.0,
                        regularMarketVolume = 1_500_000L,
                        marketTimeMs = nowMs,
                        exchangeName = "NASDAQ",
                        dataStatus = DataStatus.DELAYED,
                        bars = sampleBars,
                        currencySymbol = "$",
                        displayName = "Apple Inc."
                    )
                }
            }

            val tokenStorage = InMemoryUpstoxTokenStorage("us-test-token")
            val offlineHttp = mockHistoricalHttpClient { 404 to "{}" }
            val vm = MarketTerminalViewModel(
                currentUserId = null,
                cloudRepository = null,
                historyDao = FakeMarketHistoryDao(),
                marketProvider = nonUpstoxProvider,
                newsService = OfficialNewsRssService(httpClient = offlineHttp),
                upstoxTokenStorage = tokenStorage,
                upstoxClient = UpstoxV3MarketDataClient(
                    tokenStorage = tokenStorage,
                    callFactory = noOpCallFactory(),
                    webSocketFactory = noOpWsFactory()
                ),
                upstoxQuoteClient = UpstoxMarketQuoteClient(tokenStorage = tokenStorage, httpClient = offlineHttp, sleeper = {}),
                upstoxHistoricalClient = UpstoxHistoricalClient(tokenStorage = tokenStorage, okHttpClient = offlineHttp, nowProviderMs = { nowMs }),
                upstoxOptionChainClient = UpstoxOptionChainClient(tokenStorage = tokenStorage, okHttpClient = offlineHttp, backoffDelayFn = {})
            )
            store.put("vm", vm)

            vm.loadStockDeepAnalysis(symbol = "AAPL", timeframe = ChartTimeframe.D1, forceRefresh = true)
            assertNull("Out-of-scope non-index chart job must not start when FeatureFlags.stockDeepAnalysisEnabled is false", vm.loadStockChartJobForTest())
            assertFalse("Non-index provider must not be invoked when scope-frozen", providerEntered.isCompleted)
            vm.clearUpstoxAnalyticsToken()
            releaseProvider.complete(Unit)
            Unit
        } finally {
            clearAndAwait(store)
            Dispatchers.resetMain()
        }
    }
}
