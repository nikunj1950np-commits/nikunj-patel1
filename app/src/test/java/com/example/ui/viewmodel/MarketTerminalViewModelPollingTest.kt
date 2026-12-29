package com.example.ui.viewmodel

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
import com.example.data.remote.CoreMarketStageBundle
import com.example.data.remote.MarketDataProvider
import com.example.data.remote.MarketFeedBundle
import com.example.data.remote.OfficialNewsRssService
import com.example.data.remote.upstox.InMemoryUpstoxTokenStorage
import com.example.data.remote.upstox.UpstoxConnectionState
import com.example.data.remote.upstox.UpstoxV3MarketDataClient
import com.example.domain.model.ApiConnectionStatus
import com.example.domain.model.DataStatus
import com.example.domain.model.FiiDiiFlowData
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
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
class MarketTerminalViewModelPollingTest {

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

    private fun offlineNewsService(): OfficialNewsRssService {
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(404)
                    .message("Not Found")
                    .body("{}".toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()
        return OfficialNewsRssService(httpClient = client)
    }

    private fun emptyFeedBundle(): MarketFeedBundle = MarketFeedBundle(
        indices = emptyMap(),
        macroQuotes = emptyList(),
        stockQuotes = emptyMap(),
        fiiDiiFlow = FiiDiiFlowData(
            dateStr = "2026-12-15",
            fiiBuyCrore = null,
            fiiSellCrore = null,
            fiiNetCrore = null,
            diiBuyCrore = null,
            diiSellCrore = null,
            diiNetCrore = null,
            dataStatus = DataStatus.UNAVAILABLE,
            source = "TEST",
            statusNote = "Test"
        ),
        connectionStatus = ApiConnectionStatus.CONNECTED,
        activeProviderName = "TestProvider",
        lastSyncEpochMs = 0L,
        statusDetail = "Test"
    )

    @Test
    fun `overlapping refreshMarketData calls are prevented by refreshMutex`() {
        val testDispatcher = StandardTestDispatcher()
        Dispatchers.setMain(testDispatcher)
        val gate = CompletableDeferred<Unit>()
        try {
            runTest(testDispatcher) {
                val fetchCalls = AtomicInteger(0)
                val fakeProvider = object : MarketDataProvider {
                    override val providerName: String = "TestProvider"
                    override val requiresCredentials: Boolean = false
                    override fun isConfigured(): Boolean = true
                    override suspend fun fetchCoreIndicesAndMacros(): CoreMarketStageBundle? = null
                    override suspend fun fetchFullMarketSnapshot(): MarketFeedBundle {
                        val count = fetchCalls.incrementAndGet()
                        if (count == 2) {
                            gate.await()
                        }
                        return emptyFeedBundle()
                    }
                }
                val storage = InMemoryUpstoxTokenStorage()
                val client = UpstoxV3MarketDataClient(tokenStorage = storage, ioDispatcher = testDispatcher)
                val store = ViewModelStore()
                val vm = MarketTerminalViewModel(
                    currentUserId = null,
                    cloudRepository = null,
                    historyDao = FakeMarketHistoryDao(),
                    marketProvider = fakeProvider,
                    newsService = offlineNewsService(),
                    upstoxTokenStorage = storage,
                    upstoxClient = client
                )
                store.put("vm", vm)
                runCurrent()

                val initialCalls = fetchCalls.get()
                vm.refreshMarketData()
                runCurrent()
                assertEquals(initialCalls + 1, fetchCalls.get())

                // Second overlapping trigger while first is suspended on gate must be skipped
                vm.refreshMarketData()
                runCurrent()
                assertEquals(initialCalls + 1, fetchCalls.get())

                gate.complete(Unit)
                runCurrent()
                store.clear()
                runCurrent()
            }
        } finally {
            gate.complete(Unit)
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `onCleared via ViewModelStore clear shuts down upstox client and stops polling`() {
        val testDispatcher = StandardTestDispatcher()
        Dispatchers.setMain(testDispatcher)
        try {
            runTest(testDispatcher) {
                val fetchCalls = AtomicInteger(0)
                val fakeProvider = object : MarketDataProvider {
                    override val providerName: String = "TestProvider"
                    override val requiresCredentials: Boolean = false
                    override fun isConfigured(): Boolean = true
                    override suspend fun fetchCoreIndicesAndMacros(): CoreMarketStageBundle? = null
                    override suspend fun fetchFullMarketSnapshot(): MarketFeedBundle {
                        fetchCalls.incrementAndGet()
                        return emptyFeedBundle()
                    }
                }
                val storage = InMemoryUpstoxTokenStorage()
                val client = UpstoxV3MarketDataClient(tokenStorage = storage, ioDispatcher = testDispatcher)
                val store = ViewModelStore()
                val vm = MarketTerminalViewModel(
                    currentUserId = null,
                    cloudRepository = null,
                    historyDao = FakeMarketHistoryDao(),
                    marketProvider = fakeProvider,
                    newsService = offlineNewsService(),
                    upstoxTokenStorage = storage,
                    upstoxClient = client
                )
                store.put("vm", vm)
                runCurrent()

                assertTrue(client.isScopeActive)
                assertFalse(client.isShutdownRequested())

                // Clearing ViewModelStore triggers MarketTerminalViewModel.onCleared()
                store.clear()
                runCurrent()

                assertFalse(client.isScopeActive)
                assertTrue(client.isShutdownRequested())
                assertEquals(UpstoxConnectionState.DISCONNECTED, client.connectionState.value)

                val callsAfterClear = fetchCalls.get()
                vm.refreshMarketData()
                advanceTimeBy(400_000L)
                runCurrent()
                assertEquals(callsAfterClear, fetchCalls.get())
            }
        } finally {
            Dispatchers.resetMain()
        }
    }
}
