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
import com.example.data.local.UpstoxInstrumentDao
import com.example.data.local.UpstoxInstrumentEntity
import com.example.data.local.UpstoxSyncMetadataEntity
import com.example.data.remote.CoreMarketStageBundle
import com.example.data.remote.MarketDataProvider
import com.example.data.remote.MarketFeedBundle
import com.example.data.remote.OfficialNewsRssService
import com.example.data.remote.QuickLiveQuote
import com.example.data.remote.upstox.InMemoryUpstoxTokenStorage
import com.example.data.remote.upstox.UpstoxConnectionState
import com.example.data.remote.upstox.UpstoxFeedMode
import com.example.data.remote.upstox.UpstoxHistoricalClient
import com.example.data.remote.upstox.UpstoxInstrumentMapping
import com.example.data.remote.upstox.UpstoxInstrumentMasterManager
import com.example.data.remote.upstox.UpstoxMarketQuoteClient
import com.example.data.remote.upstox.UpstoxOptionChainClient
import com.example.data.remote.upstox.UpstoxProtobufTestHelper
import com.example.data.remote.upstox.UpstoxSubscriptionPriority
import com.example.data.remote.upstox.UpstoxTick
import com.example.data.remote.upstox.UpstoxV3MarketDataClient
import com.example.domain.engine.NseUniverseRegistry
import com.example.domain.model.ApiConnectionStatus
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.DataStatus
import com.example.domain.model.FiiDiiFlowData
import com.example.domain.model.NseSector
import com.example.domain.model.StockOptionsChainData
import com.example.domain.model.StockQuote
import com.example.domain.model.StockTechnicals
import com.example.ui.viewmodel.AsyncPanelState
import com.example.ui.viewmodel.MarketTerminalViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import okio.Timeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.Calendar
import java.util.TimeZone
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

@OptIn(ExperimentalCoroutinesApi::class)
class Bug06LifecycleAndConcurrencyTest {

    // Thursday 2026-12-03 11:30:00 IST (Inside NSE session)
    private val nseOpenEpochMs: Long = Calendar.getInstance(TimeZone.getTimeZone("Asia/Kolkata")).apply {
        set(2026, Calendar.DECEMBER, 3, 11, 30, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    private class FakeWebSocket(
        val id: Int,
        val listener: WebSocketListener
    ) : WebSocket {
        val sentTextFrames = mutableListOf<String>()
        val sentBinaryFrames = mutableListOf<String>()
        val closed = AtomicBoolean(false)
        val closeCodes = mutableListOf<Pair<Int, String?>>()

        override fun request(): Request = Request.Builder().url("https://example.com/ws/$id").build()
        override fun queueSize(): Long = 0L

        override fun send(text: String): Boolean {
            if (closed.get()) return false
            sentTextFrames.add(text)
            return true
        }

        override fun send(bytes: ByteString): Boolean {
            if (closed.get()) return false
            sentBinaryFrames.add(bytes.utf8())
            return true
        }

        override fun close(code: Int, reason: String?): Boolean {
            closed.set(true)
            closeCodes.add(code to reason)
            return true
        }

        override fun cancel() {
            closed.set(true)
        }
    }

    private class FakeWebSocketFactory(
        private val invokeOnOpenSynchronously: Boolean = false,
        private val responseStatus: Int = 101
    ) : WebSocket.Factory {
        val createdSockets = mutableListOf<FakeWebSocket>()
        val creationCount = AtomicInteger(0)

        override fun newWebSocket(request: Request, listener: WebSocketListener): WebSocket {
            val id = creationCount.incrementAndGet()
            val ws = FakeWebSocket(id, listener)
            createdSockets.add(ws)
            if (invokeOnOpenSynchronously) {
                val resp = Response.Builder()
                    .request(request)
                    .protocol(Protocol.HTTP_1_1)
                    .code(responseStatus)
                    .message("Switching Protocols")
                    .build()
                listener.onOpen(ws, resp)
            }
            return ws
        }
    }

    private class FakeCall(
        private val request: Request,
        private val onExecute: (FakeCall) -> Response
    ) : Call {
        private val executed = AtomicBoolean(false)
        val canceled = AtomicBoolean(false)

        override fun request(): Request = request

        override fun execute(): Response {
            executed.set(true)
            return onExecute(this)
        }

        override fun enqueue(responseCallback: Callback) {
            throw UnsupportedOperationException("Async enqueue not used in test")
        }

        override fun cancel() {
            canceled.set(true)
        }

        override fun isExecuted(): Boolean = executed.get()
        override fun isCanceled(): Boolean = canceled.get()
        override fun timeout(): Timeout = Timeout.NONE
        override fun clone(): Call = FakeCall(request, onExecute)
    }

    private fun jsonResponse(request: Request, code: Int, body: String): Response {
        return Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(if (code in 200..299) "OK" else "Error")
            .body(body.toResponseBody("application/json".toMediaType()))
            .build()
    }

    private class FakeMarketHistoryDao : MarketHistoryDao {
        val liveTradesFlow = MutableStateFlow<List<LiveMonitoredTradeEntity>>(emptyList())
        val watchlistFlow = MutableStateFlow<List<CategorizedWatchlistEntity>>(emptyList())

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
        override fun observeLiveMonitoredTrades(): Flow<List<LiveMonitoredTradeEntity>> = liveTradesFlow
        override suspend fun insertCategorizedWatchlistItem(item: CategorizedWatchlistEntity): Long = 1L
        override suspend fun deleteCategorizedWatchlistItem(id: Long) {}
        override suspend fun deleteCategorizedWatchlistBySymbol(symbol: String, category: String) {}
        override fun observeCategorizedWatchlist(): Flow<List<CategorizedWatchlistEntity>> = watchlistFlow
        override suspend fun insertChartPriceLevel(level: ChartPriceLevelEntity): Long = 1L
        override suspend fun deleteChartPriceLevel(id: Long) {}
        override suspend fun clearChartPriceLevelsForSymbol(symbol: String) {}
        override fun observeChartPriceLevels(symbol: String): Flow<List<ChartPriceLevelEntity>> = flowOf(emptyList())
    }

    private class FakeUpstoxInstrumentDao(
        private val entities: List<UpstoxInstrumentEntity>,
        private val syncedEpochMs: Long
    ) : UpstoxInstrumentDao {
        override suspend fun getByInstrumentKey(instrumentKey: String): UpstoxInstrumentEntity? =
            entities.firstOrNull { it.instrumentKey == instrumentKey }
        override suspend fun findByIsin(isin: String): List<UpstoxInstrumentEntity> =
            entities.filter { it.isin == isin }
        override suspend fun findByTradingSymbol(symbol: String): List<UpstoxInstrumentEntity> =
            entities.filter { it.tradingSymbol.equals(symbol, ignoreCase = true) }
        override suspend fun getAllIndices(): List<UpstoxInstrumentEntity> =
            entities.filter { it.segment == "NSE_INDEX" || it.segment == "BSE_INDEX" }
        override suspend fun findNseEquitiesBySymbols(symbols: List<String>): List<UpstoxInstrumentEntity> {
            val upper = symbols.map { it.uppercase() }.toSet()
            return entities.filter { it.segment == "NSE_EQ" && it.tradingSymbol.uppercase() in upper }
        }
        override suspend fun findNiftyIndexFutures(minExpiryEpochMs: Long): List<UpstoxInstrumentEntity> =
            entities.filter {
                it.segment == "NSE_FO" &&
                    (it.instrumentType.equals("FUTIDX", true) || it.instrumentType.equals("FUT", true)) &&
                    (it.expiry ?: 0L) >= minExpiryEpochMs &&
                    it.tradingSymbol.uppercase().startsWith("NIFTY") &&
                    !it.tradingSymbol.uppercase().startsWith("NIFTYNXT") &&
                    !it.tradingSymbol.uppercase().startsWith("NIFTYMID") &&
                    !it.tradingSymbol.uppercase().startsWith("NIFTYFIN") &&
                    !it.tradingSymbol.uppercase().startsWith("NIFTYBANK")
            }.sortedBy { it.expiry ?: Long.MAX_VALUE }.take(5)
        override suspend fun getNseEquities(limit: Int): List<UpstoxInstrumentEntity> =
            entities.filter { it.segment == "NSE_EQ" }.take(limit)
        override suspend fun searchInstruments(rawQuery: String, prefixPattern: String, containsPattern: String, limit: Int): List<UpstoxInstrumentEntity> =
            entities.take(limit)
        override suspend fun getFeaturedInstruments(limit: Int): List<UpstoxInstrumentEntity> = entities.take(limit)
        override suspend fun getTotalCount(): Int = entities.size
        override suspend fun getCountBySegment(segment: String): Int = entities.count { it.segment == segment }
        override suspend fun getLastSyncedEpochMs(): Long? = syncedEpochMs
        override fun observeSyncMetadata(): Flow<UpstoxSyncMetadataEntity?> = flowOf(null)
        override suspend fun getSyncMetadata(): UpstoxSyncMetadataEntity? = null
        override suspend fun insertBatch(items: List<UpstoxInstrumentEntity>) {}
        override suspend fun upsertSyncMetadata(metadata: UpstoxSyncMetadataEntity) {}
        override suspend fun deleteAllInstruments() {}
        override suspend fun replaceRegistryAtomically(instruments: List<UpstoxInstrumentEntity>, metadata: UpstoxSyncMetadataEntity) {}
    }

    private fun emptyMarketFeedBundle(
        stockQuotes: Map<String, StockQuote> = emptyMap()
    ): MarketFeedBundle = MarketFeedBundle(
        indices = emptyMap(),
        macroQuotes = emptyList(),
        stockQuotes = stockQuotes,
        fiiDiiFlow = FiiDiiFlowData(
            dateStr = "2026-12-03",
            fiiBuyCrore = null,
            fiiSellCrore = null,
            fiiNetCrore = null,
            diiBuyCrore = null,
            diiSellCrore = null,
            diiNetCrore = null,
            dataStatus = DataStatus.UNAVAILABLE,
            source = "TEST",
            statusNote = "Test bundle"
        ),
        connectionStatus = ApiConnectionStatus.CONNECTED,
        activeProviderName = "TestProvider",
        lastSyncEpochMs = nseOpenEpochMs,
        statusDetail = "Test"
    )

    private fun emptyRssNewsService(): OfficialNewsRssService {
        val offlineClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                jsonResponse(chain.request(), 404, "{}")
            }
            .build()
        return OfficialNewsRssService(httpClient = offlineClient)
    }

    @Test
    fun `1 shutdown cancels coroutine scope and marks client shut down`() {
        val storage = InMemoryUpstoxTokenStorage("test-token-123")
        val wsFactory = FakeWebSocketFactory()
        val authCalls = AtomicInteger(0)
        val callFactory = Call.Factory { req ->
            authCalls.incrementAndGet()
            FakeCall(req) { jsonResponse(req, 200, """{"status":"success","data":{"authorized_redirect_uri":"wss://example.com/ws"}}""") }
        }
        val client = UpstoxV3MarketDataClient(
            tokenStorage = storage,
            clock = { nseOpenEpochMs },
            callFactory = callFactory,
            webSocketFactory = wsFactory
        )

        assertTrue(client.isScopeActive)
        assertFalse(client.isShutdownRequested())

        client.shutdown()
        assertFalse(client.isScopeActive)
        assertTrue(client.isShutdownRequested())
        assertEquals(UpstoxConnectionState.DISCONNECTED, client.connectionState.value)

        // Idempotent second shutdown and post-shutdown operations rejected
        client.shutdown()
        val genAfterShutdown = client.currentConnectionGeneration()
        client.connect()
        client.reconnect()
        client.openWebSocketForTest("wss://example.com/ws", "test-token-123")
        val subDiff = client.subscribeInstruments(
            listOf(UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_50),
            UpstoxFeedMode.FULL,
            UpstoxSubscriptionPriority.TIER_1_ACTIVE_CHART
        )
        assertFalse(subDiff.dispatchSucceeded)
        client.ingestDecodedTicks(
            listOf(UpstoxTick(UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_50, 24500.0, 100L, nseOpenEpochMs)),
            nowMs = nseOpenEpochMs
        )
        assertTrue(client.latestTicks.value.isEmpty())
        assertEquals(genAfterShutdown, client.currentConnectionGeneration())
        assertEquals(0, authCalls.get())
        assertEquals(0, wsFactory.creationCount.get())
    }

    @Test
    fun `2 connect after shutdown does not transition to AUTHENTICATING or hit HTTP`() = runTest {
        val testDispatcher = StandardTestDispatcher(testScheduler)
        val storage = InMemoryUpstoxTokenStorage("test-token-123")
        val authCalls = AtomicInteger(0)
        val wsFactory = FakeWebSocketFactory()
        val callFactory = Call.Factory { req ->
            authCalls.incrementAndGet()
            FakeCall(req) { jsonResponse(req, 200, """{"status":"success","data":{"authorized_redirect_uri":"wss://example.com/ws"}}""") }
        }
        val client = UpstoxV3MarketDataClient(
            tokenStorage = storage,
            clock = { nseOpenEpochMs },
            ioDispatcher = testDispatcher,
            callFactory = callFactory,
            webSocketFactory = wsFactory
        )

        client.shutdown()
        client.connect()
        client.reconnect()
        runCurrent()

        assertEquals(UpstoxConnectionState.DISCONNECTED, client.connectionState.value)
        assertEquals(0, authCalls.get())
        assertEquals(0, wsFactory.creationCount.get())
        assertFalse(client.isScopeActive)
    }

    @Test
    fun `3 shutdown during in-flight authorization cancels HTTP call and prevents post-shutdown socket`() {
        val storage = InMemoryUpstoxTokenStorage("test-token-123")
        val authStarted = CountDownLatch(1)
        val allowAuthFinish = CountDownLatch(1)
        val callRef = AtomicReference<FakeCall?>()
        val wsFactory = FakeWebSocketFactory()

        val callFactory = Call.Factory { req ->
            val call = FakeCall(req) { fakeCall ->
                authStarted.countDown()
                allowAuthFinish.await(2, TimeUnit.SECONDS)
                if (fakeCall.canceled.get()) {
                    throw IOException("Canceled")
                }
                jsonResponse(req, 200, """{"status":"success","data":{"authorized_redirect_uri":"wss://example.com/ws"}}""")
            }
            callRef.set(call)
            call
        }

        val client = UpstoxV3MarketDataClient(
            tokenStorage = storage,
            clock = { nseOpenEpochMs },
            ioDispatcher = Dispatchers.IO,
            callFactory = callFactory,
            webSocketFactory = wsFactory
        )

        client.connect()
        assertTrue("Auth request did not start in time", authStarted.await(2, TimeUnit.SECONDS))

        // Shutdown while HTTP auth call is blocked in-flight
        client.shutdown()
        allowAuthFinish.countDown()
        Thread.sleep(150)

        assertTrue("Active OkHttp auth call must be canceled on shutdown", callRef.get()?.canceled?.get() == true)
        assertEquals(UpstoxConnectionState.DISCONNECTED, client.connectionState.value)
        assertEquals(0, wsFactory.creationCount.get())
        assertEquals(0, client.reconnectAttempts.value)
    }

    @Test
    fun `4 CancellationException during auth does not trigger ERROR or schedule reconnect`() = runTest {
        val testDispatcher = StandardTestDispatcher(testScheduler)
        val storage = InMemoryUpstoxTokenStorage("test-token-123")
        val wsFactory = FakeWebSocketFactory()
        val callRef = AtomicReference<FakeCall?>()
        val callFactory = Call.Factory { req ->
            val call = FakeCall(req) {
                jsonResponse(req, 200, """{"status":"success","data":{"authorized_redirect_uri":"wss://example.com/ws"}}""")
            }
            callRef.set(call)
            call
        }
        val client = UpstoxV3MarketDataClient(
            tokenStorage = storage,
            clock = { nseOpenEpochMs },
            ioDispatcher = testDispatcher,
            callFactory = callFactory,
            webSocketFactory = wsFactory
        )

        client.connect()
        assertEquals(UpstoxConnectionState.AUTHENTICATING, client.connectionState.value)

        // Cancel coroutine before execution completes -> triggers CancellationException
        client.disconnect()
        runCurrent()

        assertEquals(UpstoxConnectionState.DISCONNECTED, client.connectionState.value)
        assertEquals(0, client.reconnectAttempts.value)
        assertNull(client.lastConnectionError.value)
        assertEquals(0, wsFactory.creationCount.get())
        client.shutdown()
    }

    @Test
    fun `5 concurrent connect calls deduplicate overlapping authorization requests`() {
        val storage = InMemoryUpstoxTokenStorage("test-token-123")
        val authCallCount = AtomicInteger(0)
        val authStarted = CountDownLatch(1)
        val releaseAuth = CountDownLatch(1)
        val wsFactory = FakeWebSocketFactory(invokeOnOpenSynchronously = true)

        val callFactory = Call.Factory { req ->
            authCallCount.incrementAndGet()
            FakeCall(req) {
                authStarted.countDown()
                releaseAuth.await(2, TimeUnit.SECONDS)
                jsonResponse(req, 200, """{"status":"success","data":{"authorized_redirect_uri":"wss://example.com/ws"}}""")
            }
        }

        val client = UpstoxV3MarketDataClient(
            tokenStorage = storage,
            clock = { nseOpenEpochMs },
            ioDispatcher = Dispatchers.IO,
            callFactory = callFactory,
            webSocketFactory = wsFactory
        )

        // Fire 5 overlapping connect() calls
        repeat(5) { client.connect() }
        assertTrue(authStarted.await(2, TimeUnit.SECONDS))
        Thread.sleep(60)
        // Fire 3 more while auth is still in flight
        repeat(3) { client.connect() }

        assertEquals("Overlapping connect calls must share a single auth request", 1, authCallCount.get())

        releaseAuth.countDown()
        Thread.sleep(150)

        assertEquals(UpstoxConnectionState.CONNECTED, client.connectionState.value)
        assertEquals(1, wsFactory.creationCount.get())
        client.shutdown()
    }

    @Test
    fun `6 disconnect cancels reconnect and prevents delayed reconnect from connecting`() = runTest {
        val testDispatcher = StandardTestDispatcher(testScheduler)
        val storage = InMemoryUpstoxTokenStorage("test-token-123")
        val authCallCount = AtomicInteger(0)
        val wsFactory = FakeWebSocketFactory(invokeOnOpenSynchronously = true)
        val callFactory = Call.Factory { req ->
            authCallCount.incrementAndGet()
            FakeCall(req) {
                jsonResponse(req, 200, """{"status":"success","data":{"authorized_redirect_uri":"wss://example.com/ws"}}""")
            }
        }
        val client = UpstoxV3MarketDataClient(
            tokenStorage = storage,
            clock = { nseOpenEpochMs },
            ioDispatcher = testDispatcher,
            callFactory = callFactory,
            webSocketFactory = wsFactory
        )

        client.openWebSocketForTest("wss://example.com/ws", "test-token-123")
        assertEquals(UpstoxConnectionState.CONNECTED, client.connectionState.value)

        // Simulate failure -> schedules delayed reconnect
        val ws1 = wsFactory.createdSockets.first()
        ws1.listener.onFailure(ws1, IOException("Transient drop"), null)
        assertEquals(1, client.reconnectAttempts.value)

        // Disconnect before reconnect timer fires -> cancels reconnectJob
        client.disconnect()
        assertEquals(0, client.reconnectAttempts.value)
        assertEquals(UpstoxConnectionState.DISCONNECTED, client.connectionState.value)

        advanceTimeBy(35_000L)
        runCurrent()

        assertEquals("Delayed reconnect must not run after disconnect", 0, authCallCount.get())
        assertEquals(UpstoxConnectionState.DISCONNECTED, client.connectionState.value)
        client.shutdown()
    }

    @Test
    fun `7 synchronous onOpen during WebSocket creation is accepted and subscribes`() {
        val storage = InMemoryUpstoxTokenStorage("test-token-123")
        val wsFactory = FakeWebSocketFactory(invokeOnOpenSynchronously = true)
        val client = UpstoxV3MarketDataClient(
            tokenStorage = storage,
            clock = { nseOpenEpochMs },
            webSocketFactory = wsFactory
        )

        client.openWebSocketForTest("wss://example.com/ws", "test-token-123")

        assertEquals(UpstoxConnectionState.CONNECTED, client.connectionState.value)
        assertEquals(1, wsFactory.createdSockets.size)
        val ws = wsFactory.createdSockets.single()
        assertTrue(
            "Expected subscription binary frame dispatched when onOpen fires synchronously",
            ws.sentBinaryFrames.any { it.contains(""""method":"sub"""") }
        )
        client.shutdown()
    }

    @Test
    fun `8 superseded socket callbacks cannot close or feed live socket`() {
        val storage = InMemoryUpstoxTokenStorage("test-token-123")
        val wsFactory = FakeWebSocketFactory(invokeOnOpenSynchronously = true)
        val client = UpstoxV3MarketDataClient(
            tokenStorage = storage,
            clock = { nseOpenEpochMs },
            webSocketFactory = wsFactory
        )

        client.openWebSocketForTest("wss://example.com/ws1", "test-token-123")
        val ws1 = wsFactory.createdSockets[0]
        assertEquals(UpstoxConnectionState.CONNECTED, client.connectionState.value)

        // Supersede ws1 with ws2
        client.openWebSocketForTest("wss://example.com/ws2", "test-token-123")
        val ws2 = wsFactory.createdSockets[1]
        assertTrue("Previous socket ws1 should be closed when superseded", ws1.closed.get())
        assertFalse(ws2.closed.get())
        assertEquals(UpstoxConnectionState.CONNECTED, client.connectionState.value)

        // Late callbacks from stale ws1 must be ignored completely (binary protobuf tick, onClosed, onFailure)
        val staleProtoBytes = UpstoxProtobufTestHelper.encodeLtpcResponse(
            instrumentKey = UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_50,
            ltp = 11111.0,
            ltt = nseOpenEpochMs,
            cp = 11000.0
        ).toByteString()
        ws1.listener.onMessage(ws1, staleProtoBytes)
        assertNull(
            "Stale ws1 message must never populate latestTicks",
            client.latestTicks.value[UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_50]
        )

        ws1.listener.onClosed(ws1, 1006, "stale drop")
        assertEquals(UpstoxConnectionState.CONNECTED, client.connectionState.value)
        assertEquals(0, client.reconnectAttempts.value)

        ws1.listener.onFailure(ws1, IOException("stale failure"), null)
        assertEquals(UpstoxConnectionState.CONNECTED, client.connectionState.value)
        assertNull(client.lastConnectionError.value)
        assertEquals(0, client.reconnectAttempts.value)

        // Current ws2 still works cleanly
        val liveProtoBytes = UpstoxProtobufTestHelper.encodeLtpcResponse(
            instrumentKey = UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_50,
            ltp = 24850.5,
            ltt = nseOpenEpochMs,
            cp = 24700.0
        ).toByteString()
        ws2.listener.onMessage(ws2, liveProtoBytes)
        val acceptedTick = client.latestTicks.value[UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_50]
        assertNotNull(acceptedTick)
        assertEquals(24850.5, acceptedTick!!.ltp, 0.001)
        assertEquals(UpstoxConnectionState.LIVE, client.connectionState.value)

        client.shutdown()
    }

    @Test
    fun `9 options-chain symbol switching cancels prior request and blocks stale overwrite`() {
        val testDispatcher = StandardTestDispatcher()
        Dispatchers.setMain(testDispatcher)
        try {
            runTest(testDispatcher) {
                val relianceGate = CompletableDeferred<Unit>()
                val relianceReturnedEvenIfUncancelled = AtomicBoolean(false)

                fun chainFor(sym: String, price: Double): StockOptionsChainData = StockOptionsChainData(
                    symbol = sym,
                    nseSymbol = sym.removeSuffix(".NS"),
                    isIndex = false,
                    isFnOSupported = true,
                    lotSize = 250,
                    expiryDates = listOf("2026-12-31"),
                    selectedExpiry = "2026-12-31",
                    underlyingPrice = price,
                    pcr = 1.15,
                    maxPainStrike = price,
                    highestCallOiStrike = price + 50,
                    highestPutOiStrike = price - 50,
                    atmIv = 16.0,
                    callWritingChange = 1000L,
                    putWritingChange = 1200L,
                    buildupSummary = "Test chain for $sym",
                    strikeRows = emptyList(),
                    unusualOiAlerts = emptyList(),
                    dataStatus = DataStatus.REST_SNAPSHOT,
                    source = "TEST",
                    lastUpdatedEpochMs = nseOpenEpochMs,
                    statusNote = "Test options chain"
                )

                val fakeProvider = object : MarketDataProvider {
                    override val providerName: String = "TestOptionsProvider"
                    override val requiresCredentials: Boolean = false
                    override fun isConfigured(): Boolean = true
                    override suspend fun fetchCoreIndicesAndMacros(): CoreMarketStageBundle? = null
                    override suspend fun fetchFullMarketSnapshot(): MarketFeedBundle = emptyMarketFeedBundle()
                    override suspend fun fetchOptionsChainForSymbol(symbol: String, selectedExpiry: String?): StockOptionsChainData? {
                        if (symbol == "RELIANCE.NS") {
                            relianceGate.await()
                            relianceReturnedEvenIfUncancelled.set(true)
                            return chainFor("RELIANCE.NS", 2950.0)
                        }
                        return chainFor(symbol, 4120.0)
                    }
                }

                val dao = FakeMarketHistoryDao()
                val storage = InMemoryUpstoxTokenStorage()
                val store = ViewModelStore()
                val vm = MarketTerminalViewModel(
                    currentUserId = null,
                    cloudRepository = null,
                    historyDao = dao,
                    marketProvider = fakeProvider,
                    newsService = emptyRssNewsService(),
                    upstoxTokenStorage = storage,
                    upstoxClient = UpstoxV3MarketDataClient(tokenStorage = storage, ioDispatcher = testDispatcher)
                )
                store.put("vm", vm)
                runCurrent()

                // Start slow RELIANCE options chain request
                vm.loadStockOptionsChain("RELIANCE.NS")
                runCurrent()
                assertTrue(vm.uiState.value.activeStockOptionsChain is AsyncPanelState.Loading)

                // Rapidly switch to TCS before RELIANCE resolves
                vm.loadStockOptionsChain("TCS.NS")
                runCurrent()

                val tcsState = vm.uiState.value.activeStockOptionsChain
                assertTrue("Expected TCS options chain success, got $tcsState", tcsState is AsyncPanelState.Success)
                assertEquals("TCS.NS", (tcsState as AsyncPanelState.Success).data.symbol)

                // Even if RELIANCE completes afterward, it must never overwrite TCS
                relianceGate.complete(Unit)
                runCurrent()

                val finalState = vm.uiState.value.activeStockOptionsChain
                assertTrue(finalState is AsyncPanelState.Success)
                assertEquals("TCS.NS", (finalState as AsyncPanelState.Success).data.symbol)

                store.clear()
                runCurrent()
            }
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `10 and 11 background pauses loops and noncritical tiers while foreground restores and reconnects`() {
        val testDispatcher = StandardTestDispatcher()
        Dispatchers.setMain(testDispatcher)
        try {
            runTest(testDispatcher) {
                val storage = InMemoryUpstoxTokenStorage("test-token-123")
                val wsFactory = FakeWebSocketFactory(invokeOnOpenSynchronously = true)
                val authCalls = AtomicInteger(0)
                val callFactory = Call.Factory { req ->
                    authCalls.incrementAndGet()
                    FakeCall(req) {
                        jsonResponse(req, 200, """{"status":"success","data":{"authorized_redirect_uri":"wss://example.com/ws"}}""")
                    }
                }
                val client = UpstoxV3MarketDataClient(
                    tokenStorage = storage,
                    clock = { nseOpenEpochMs },
                    ioDispatcher = testDispatcher,
                    callFactory = callFactory,
                    webSocketFactory = wsFactory
                )

                val quickQuotePollCount = AtomicInteger(0)
                val fakeProvider = object : MarketDataProvider {
                    override val providerName: String = "TestProvider"
                    override val requiresCredentials: Boolean = false
                    override fun isConfigured(): Boolean = true
                    override suspend fun fetchCoreIndicesAndMacros(): CoreMarketStageBundle? = null
                    override suspend fun fetchFullMarketSnapshot(): MarketFeedBundle = emptyMarketFeedBundle()
                    override suspend fun fetchQuickQuotes(symbols: List<String>): Map<String, QuickLiveQuote> {
                        quickQuotePollCount.incrementAndGet()
                        return emptyMap()
                    }
                }

                val dao = FakeMarketHistoryDao()
                dao.liveTradesFlow.value = listOf(
                    LiveMonitoredTradeEntity(
                        id = 1L,
                        symbol = "AAPL",
                        displayName = "Apple",
                        action = "BUY",
                        entryPrice = 220.0,
                        currentPrice = 220.0,
                        initialStopLoss = 215.0,
                        trailingStopLoss = 215.0,
                        target1 = 230.0,
                        target2 = 240.0,
                        target3 = 250.0,
                        unrealizedPnlPoints = 0.0,
                        unrealizedPnlPct = 0.0,
                        entryStrengthScore = 75,
                        currentStrengthScore = 75,
                        status = "ACTIVE",
                        statusReason = "Test trade",
                        exitPrice = null,
                        lastAlertMessage = "",
                        createdAtEpochMs = nseOpenEpochMs,
                        updatedAtEpochMs = nseOpenEpochMs,
                        closedAtEpochMs = null
                    )
                )
                dao.watchlistFlow.value = listOf(
                    CategorizedWatchlistEntity(
                        id = 2L,
                        symbol = "^NSEBANK",
                        shortSymbol = "BANKNIFTY",
                        displayName = "Bank Nifty",
                        category = "INTRADAY",
                        sector = "Banking",
                        currencySymbol = "₹",
                        notes = "",
                        addedAtEpochMs = nseOpenEpochMs
                    )
                )

                val store = ViewModelStore()
                val vm = MarketTerminalViewModel(
                    currentUserId = null,
                    cloudRepository = null,
                    historyDao = dao,
                    marketProvider = fakeProvider,
                    newsService = emptyRssNewsService(),
                    upstoxTokenStorage = storage,
                    upstoxClient = client
                )
                store.put("vm", vm)
                runCurrent()

                // Seed active chart tier, active trade tier, and search tier
                vm.loadStockDeepAnalysis("^CNXFIN", ChartTimeframe.M5)
                vm.trackSearchOpenedInstrument("^NSEMDCP50")
                runCurrent()

                client.subscriptionManager.replacePriorityTierKeys(
                    UpstoxSubscriptionPriority.TIER_1_ACTIVE_TRADE,
                    listOf("NSE_EQ|INE040A01034"),
                    UpstoxFeedMode.FULL
                )

                val diagBeforeBg = client.subscriptionManager.getSubscriptionDiagnostics()
                assertTrue((diagBeforeBg.tierCounts[UpstoxSubscriptionPriority.TIER_1_ACTIVE_CHART] ?: 0) > 0)
                assertTrue((diagBeforeBg.tierCounts[UpstoxSubscriptionPriority.TIER_1_ACTIVE_TRADE] ?: 0) > 0)
                assertTrue((diagBeforeBg.tierCounts[UpstoxSubscriptionPriority.TIER_2_WATCHLIST] ?: 0) > 0)
                assertTrue((diagBeforeBg.tierCounts[UpstoxSubscriptionPriority.TIER_2_SEARCH_SELECTED] ?: 0) > 0)

                // Transition to background
                vm.setAppForeground(false)
                assertFalse(vm.isForegroundActiveForTest())

                val diagInBg = client.subscriptionManager.getSubscriptionDiagnostics()
                assertEquals(0, diagInBg.tierCounts[UpstoxSubscriptionPriority.TIER_1_ACTIVE_CHART])
                assertEquals(0, diagInBg.tierCounts[UpstoxSubscriptionPriority.TIER_2_WATCHLIST])
                assertEquals(0, diagInBg.tierCounts[UpstoxSubscriptionPriority.TIER_2_SCANNER])
                assertEquals(0, diagInBg.tierCounts[UpstoxSubscriptionPriority.TIER_2_BREADTH])
                assertEquals(0, diagInBg.tierCounts[UpstoxSubscriptionPriority.TIER_2_SEARCH_SELECTED])
                // Critical subscriptions remain intact
                assertTrue((diagInBg.tierCounts[UpstoxSubscriptionPriority.TIER_1_CORE_INDEX] ?: 0) > 0)
                assertTrue((diagInBg.tierCounts[UpstoxSubscriptionPriority.TIER_1_ACTIVE_TRADE] ?: 0) > 0)

                // Advance virtual time while backgrounded: 1-second freshness loop & active trade loop must pause
                val pollsBeforeBgWait = quickQuotePollCount.get()
                client.ingestDecodedTicks(
                    listOf(
                        UpstoxTick(
                            instrumentKey = UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_50,
                            ltp = 24600.0,
                            volume = 100L,
                            timestampEpochMs = nseOpenEpochMs
                        )
                    ),
                    nowMs = nseOpenEpochMs
                )
                runCurrent()
                val tickAgeBeforeBgWait = vm.uiState.value.upstoxTickAgeSeconds

                advanceTimeBy(25_000L)
                runCurrent()
                assertEquals(
                    "1-second freshness loop must pause UI sync while backgrounded",
                    tickAgeBeforeBgWait,
                    vm.uiState.value.upstoxTickAgeSeconds
                )
                assertEquals(
                    "Active-trade polling loop must pause while backgrounded",
                    pollsBeforeBgWait,
                    quickQuotePollCount.get()
                )

                // Simulate dropped connection while in background
                client.disconnect()
                assertEquals(UpstoxConnectionState.DISCONNECTED, client.connectionState.value)
                val authCountBeforeResume = authCalls.get()

                // Return to foreground -> restores subscriptions and safely reconnects
                vm.setAppForeground(true)
                runCurrent()

                assertTrue(vm.isForegroundActiveForTest())
                val diagAfterResume = client.subscriptionManager.getSubscriptionDiagnostics()
                assertTrue((diagAfterResume.tierCounts[UpstoxSubscriptionPriority.TIER_1_ACTIVE_CHART] ?: 0) > 0)
                assertTrue((diagAfterResume.tierCounts[UpstoxSubscriptionPriority.TIER_2_WATCHLIST] ?: 0) > 0)
                assertTrue((diagAfterResume.tierCounts[UpstoxSubscriptionPriority.TIER_2_SEARCH_SELECTED] ?: 0) > 0)
                assertTrue(
                    "Foreground resume must trigger safe reconnect when connection was lost",
                    authCalls.get() > authCountBeforeResume || client.connectionState.value != UpstoxConnectionState.DISCONNECTED
                )

                store.clear()
                runCurrent()
            }
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `12 concurrent scan short-circuits on secondary M15 timeframe auth and rate-limit failures`() {
        val testDispatcher = StandardTestDispatcher()
        Dispatchers.setMain(testDispatcher)
        try {
            runTest(testDispatcher) {
                val storage = InMemoryUpstoxTokenStorage("test-token-123")
                val primaryM5Calls = AtomicInteger(0)
                val secondaryM15Calls = AtomicInteger(0)
                val failMode = AtomicReference("AUTH")

                val validCandlesJson = """{"status":"success","data":{"candles":[["2026-12-03T09:15:00+05:30",100,102,99,101,1000,0],["2026-12-03T09:20:00+05:30",101,103,100,102,1200,0]]}}"""
                val histHttpClient = OkHttpClient.Builder()
                    .addInterceptor(Interceptor { chain ->
                        val url = chain.request().url.toString()
                        val isCoreIndex = url.contains("NSE_INDEX") || url.contains("BSE_INDEX")
                        val isM15 = url.contains("/minutes/15/")
                        val isIntraday = url.contains("/intraday/")
                        if (isCoreIndex) {
                            return@Interceptor jsonResponse(chain.request(), 200, validCandlesJson)
                        }
                        if (isM15 && !isIntraday) {
                            secondaryM15Calls.incrementAndGet()
                            val code = if (failMode.get() == "AUTH") 401 else 429
                            return@Interceptor jsonResponse(chain.request(), code, """{"status":"error"}""")
                        } else if (!isIntraday) {
                            primaryM5Calls.incrementAndGet()
                        }
                        jsonResponse(chain.request(), 200, validCandlesJson)
                    })
                    .build()

                val offlineQuoteAndOptClient = OkHttpClient.Builder()
                    .addInterceptor { chain -> jsonResponse(chain.request(), 404, """{"status":"error"}""") }
                    .build()

                val wsFactory12 = FakeWebSocketFactory(invokeOnOpenSynchronously = true)
                val authFactory12 = Call.Factory { req ->
                    FakeCall(req) {
                        jsonResponse(req, 200, """{"status":"success","data":{"authorized_redirect_uri":"wss://example.com/ws"}}""")
                    }
                }

                val histClient = UpstoxHistoricalClient(
                    tokenStorage = storage,
                    okHttpClient = histHttpClient,
                    nowProviderMs = { nseOpenEpochMs },
                    backoffDelayFn = { _ -> }
                )

                val scanMeta = NseUniverseRegistry.allStocks.take(20)
                val stockQuotes = scanMeta.associate { meta ->
                    meta.symbol to StockQuote(
                        symbol = meta.symbol,
                        shortSymbol = meta.shortSymbol,
                        name = meta.name,
                        primarySector = NseSector.NIFTY_BANK,
                        sectors = setOf(NseSector.NIFTY_BANK),
                        price = 1000.0,
                        previousClose = 990.0,
                        change = 10.0,
                        changePercent = 1.0,
                        volume = 100_000L,
                        dayHigh = 1010.0,
                        dayLow = 985.0,
                        technicals = StockTechnicals(null, null, null, null, null, null, null, null),
                        dataStatus = DataStatus.REST_SNAPSHOT,
                        source = "UPSTOX REST",
                        lastUpdatedEpochMs = nseOpenEpochMs
                    )
                }
                val fakeEntities = scanMeta.mapIndexed { idx, meta ->
                    UpstoxInstrumentEntity(
                        instrumentKey = "NSE_EQ|INE00000${1000 + idx}",
                        tradingSymbol = meta.shortSymbol,
                        exchange = "NSE",
                        segment = "NSE_EQ",
                        instrumentType = "EQ",
                        isin = "INE00000${1000 + idx}",
                        name = meta.name,
                        expiry = null,
                        strikePrice = null,
                        lastSyncedEpochMs = nseOpenEpochMs
                    )
                }
                val instrumentManager = UpstoxInstrumentMasterManager(
                    dao = FakeUpstoxInstrumentDao(fakeEntities, nseOpenEpochMs),
                    syncStalenessMs = Long.MAX_VALUE
                )

                val dao = FakeMarketHistoryDao()
                val populatedProvider = object : MarketDataProvider {
                    override val providerName: String = "TestScanProvider"
                    override val requiresCredentials: Boolean = false
                    override fun isConfigured(): Boolean = true
                    override suspend fun fetchCoreIndicesAndMacros(): CoreMarketStageBundle? = null
                    override suspend fun fetchFullMarketSnapshot(): MarketFeedBundle =
                        emptyMarketFeedBundle(stockQuotes = stockQuotes)
                }

                val store = ViewModelStore()
                val vm = MarketTerminalViewModel(
                    currentUserId = null,
                    cloudRepository = null,
                    historyDao = dao,
                    marketProvider = populatedProvider,
                    newsService = emptyRssNewsService(),
                    upstoxTokenStorage = storage,
                    upstoxClient = UpstoxV3MarketDataClient(
                        tokenStorage = storage,
                        clock = { nseOpenEpochMs },
                        ioDispatcher = testDispatcher,
                        callFactory = authFactory12,
                        webSocketFactory = wsFactory12
                    ),
                    upstoxInstrumentManager = instrumentManager,
                    upstoxQuoteClient = UpstoxMarketQuoteClient(tokenStorage = storage, httpClient = offlineQuoteAndOptClient),
                    upstoxHistoricalClient = histClient,
                    upstoxOptionChainClient = UpstoxOptionChainClient(tokenStorage = storage, okHttpClient = offlineQuoteAndOptClient, backoffDelayFn = { _ -> })
                )
                store.put("vm", vm)
                try {
                    runCurrent()

                    // Case A: Secondary M15 hits HTTP 401 auth failure -> remaining stocks must short-circuit
                    failMode.set("AUTH")
                    vm.scanIntradayStockOpportunities(timeframe = ChartTimeframe.M5, forceRefresh = true)
                    runCurrent()
                    var ticks = 0
                    while (vm.uiState.value.isScanningIntradayOpportunities && ticks < 200) {
                        advanceTimeBy(25L)
                        runCurrent()
                        Thread.sleep(5L)
                        ticks++
                    }

                    val authPrimaryCalls = primaryM5Calls.get()
                    val authSecondaryCalls = secondaryM15Calls.get()
                    assertFalse("Scan should complete", vm.uiState.value.isScanningIntradayOpportunities)
                    assertTrue("Expected secondary M15 call to occur and fail with 401", authSecondaryCalls >= 1)
                    assertTrue(
                        "Expected scan to short-circuit far below 20 stocks on 401 in secondary M15, was $authPrimaryCalls primary / $authSecondaryCalls secondary",
                        authPrimaryCalls <= 4 && authSecondaryCalls <= 4
                    )

                    // Case B: Secondary M15 hits HTTP 429 rate-limit failure -> remaining stocks must short-circuit
                    primaryM5Calls.set(0)
                    secondaryM15Calls.set(0)
                    failMode.set("RATE_LIMIT")
                    histClient.clearCache()

                    vm.scanIntradayStockOpportunities(timeframe = ChartTimeframe.M5, forceRefresh = true)
                    runCurrent()
                    ticks = 0
                    while (vm.uiState.value.isScanningIntradayOpportunities && ticks < 200) {
                        advanceTimeBy(25L)
                        runCurrent()
                        Thread.sleep(5L)
                        ticks++
                    }

                    val rlPrimaryCalls = primaryM5Calls.get()
                    val rlSecondaryCalls = secondaryM15Calls.get()
                    assertFalse("Scan should complete", vm.uiState.value.isScanningIntradayOpportunities)
                    assertTrue("Expected secondary M15 call to occur and hit 429", rlSecondaryCalls >= 1)
                    assertTrue(
                        "Expected scan to short-circuit far below 20 stocks on 429 in secondary M15, was $rlPrimaryCalls primary / $rlSecondaryCalls secondary",
                        rlPrimaryCalls <= 4 && rlSecondaryCalls <= 12
                    )
                } finally {
                    store.clear()
                    runCurrent()
                }
            }
        } finally {
            Dispatchers.resetMain()
        }
    }
}
