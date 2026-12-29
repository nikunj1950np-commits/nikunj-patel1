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
import com.example.data.remote.CoreMarketStageBundle
import com.example.data.remote.MarketDataProvider
import com.example.data.remote.MarketFeedBundle
import com.example.data.remote.NseDirectPublicBundle
import com.example.data.remote.OfficialNewsRssService
import com.example.data.remote.upstox.InMemoryUpstoxTokenStorage
import com.example.data.remote.upstox.UpstoxHistoricalClient
import com.example.data.remote.upstox.UpstoxMarketQuoteClient
import com.example.data.remote.upstox.UpstoxOptionChainClient
import com.example.data.remote.upstox.UpstoxV3MarketDataClient
import com.example.domain.engine.IntradaySuiteEngine
import com.example.domain.engine.MarketAnalyticsEngine
import com.example.domain.engine.MarketDecisionEngine
import com.example.domain.engine.NseUniverseRegistry
import com.example.domain.engine.OhlcvBar
import com.example.domain.model.ApiConnectionStatus
import com.example.domain.model.DataStatus
import com.example.domain.model.DerivativesChainSnapshot
import com.example.domain.model.FiiDiiDerivativesData
import com.example.domain.model.FiiDiiFlowData
import com.example.domain.model.IndexQuote
import com.example.domain.model.MacroQuote
import com.example.domain.model.MarketUniverse
import com.example.domain.model.NewsCountry
import com.example.domain.model.NewsSentiment
import com.example.domain.model.OfficialNewsItem
import com.example.domain.model.OptionDecisionAction
import com.example.domain.model.StockQuote
import com.example.domain.model.StockTechnicals
import com.example.domain.model.TrackingDimension
import com.example.ui.viewmodel.MarketTerminalViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URLDecoder
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.CopyOnWriteArrayList

@OptIn(ExperimentalCoroutinesApi::class)
class Bug07DecisionFactorsAndCalendarTest {

    // Friday 2026-12-04 11:30:00 IST (Indian market open)
    private val openMarketMs: Long = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("Asia/Kolkata")
    }.parse("2026-12-04 11:30:00")!!.time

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

    private fun jsonHttpClient(handler: (Request) -> Pair<Int, String>): OkHttpClient {
        return OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val (code, body) = handler(req)
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message(if (code in 200..299) "OK" else "Error")
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()
    }

    private fun noOpCallFactory(): Call.Factory = Call.Factory { req ->
        jsonHttpClient { 404 to """{"status":"error"}""" }.newCall(req)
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

    private fun makeNewsItem(
        id: String,
        title: String,
        dim: TrackingDimension,
        publishedEpochMs: Long,
        status: DataStatus = DataStatus.LIVE,
        sentiment: NewsSentiment = NewsSentiment.POSITIVE,
        display: String = "04 Dec, 11:00 AM"
    ): OfficialNewsItem = OfficialNewsItem(
        id = id,
        title = title,
        summary = title,
        sourceName = "Official Feed",
        sourceUrl = "https://www.rbi.org.in/",
        isOfficialVerified = true,
        country = NewsCountry.INDIA,
        dimension = dim,
        publishedTimeDisplay = display,
        publishedEpochMs = publishedEpochMs,
        eventDate = "2026-12-04",
        dataStatus = status,
        quickSentiment = sentiment
    )

    private fun makeStockQuotes(status: DataStatus, updatedMs: Long): Map<String, StockQuote> {
        return NseUniverseRegistry.allStocks.associate { meta ->
            meta.symbol to StockQuote(
                symbol = meta.symbol,
                shortSymbol = meta.shortSymbol,
                name = meta.name,
                primarySector = meta.primarySector,
                sectors = meta.sectors,
                price = 1020.0,
                previousClose = 1000.0,
                change = 20.0,
                changePercent = 2.0,
                volume = 1_500_000L,
                dayHigh = 1025.0,
                dayLow = 995.0,
                technicals = StockTechnicals(1000.0, 1012.0, 1002.0, 62.0, 3.0, 1.5, 1.5, 1.8),
                dataStatus = status,
                source = if (status == DataStatus.LIVE) "UPSTOX V3" else "UPSTOX REST",
                lastUpdatedEpochMs = updatedMs
            )
        }
    }

    private fun buildDailyJsonCandles(count: Int, basePrice: Double, nowMs: Long): String {
        val cal = Calendar.getInstance(TimeZone.getTimeZone("Asia/Kolkata")).apply {
            timeInMillis = nowMs
            add(Calendar.DAY_OF_YEAR, -(count - 1))
        }
        val isoFmt = SimpleDateFormat("yyyy-MM-dd'T'00:00:00+05:30", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("Asia/Kolkata")
        }
        val rows = (0 until count).map { idx ->
            val ts = isoFmt.format(Date(cal.timeInMillis))
            cal.add(Calendar.DAY_OF_YEAR, 1)
            val close = basePrice + idx * 12.0
            val open = close - 8.0
            val high = close + 15.0
            val low = open - 10.0
            """["$ts",$open,$high,$low,$close,100000,0]"""
        }
        return """{"status":"success","data":{"candles":[${rows.joinToString(",")}]}}"""
    }

    @Test
    fun `1 factors 14 and 15 report UNAVAILABLE and 0L timestamp when indexDailyBars missing even with LIVE spot`() {
        val liveNifty = IndexQuote(
            symbol = "^NSEI",
            nameEn = "Nifty 50",
            nameHi = "निफ्टी 50",
            price = 24650.0,
            change = 140.0,
            changePercent = 0.57,
            previousClose = 24510.0,
            dayHigh = 24680.0,
            dayLow = 24500.0,
            dataStatus = DataStatus.LIVE,
            source = "UPSTOX V3",
            lastUpdatedEpochMs = openMarketMs - 30_000L
        )
        val snap = MarketDecisionEngine.computeDecisionSnapshot(
            indices = mapOf("^NSEI" to liveNifty),
            indexDailyBars = emptyMap(),
            macroQuotes = emptyList(),
            fiiDiiFlow = null,
            niftyDerivatives = null,
            bankNiftyDerivatives = null,
            breadthByUniverse = emptyMap(),
            sectorMetrics = emptyList(),
            officialNews = emptyList(),
            nowEpochMs = openMarketMs
        )

        val f14 = snap.factors.first { it.number == 14 }
        val f15 = snap.factors.first { it.number == 15 }
        assertFalse(f14.isAvailable)
        assertEquals(DataStatus.UNAVAILABLE, f14.dataStatus)
        assertEquals(0L, f14.lastUpdatedEpochMs)
        assertEquals("DATA NOT AVAILABLE", f14.currentValue)

        assertFalse(f15.isAvailable)
        assertEquals(DataStatus.UNAVAILABLE, f15.dataStatus)
        assertEquals(0L, f15.lastUpdatedEpochMs)
        assertEquals("DATA NOT AVAILABLE", f15.currentValue)

        // With 34 bars (<35), Factor 14 must still stay UNAVAILABLE & 0L even if Factor 15 has >=5 bars
        val thirtyFourBars = (0 until 34).map { i ->
            OhlcvBar((openMarketMs / 1000L) - ((34 - i) * 86_400L), 24000.0, 24100.0, 23950.0, 24050.0, 0L)
        }
        val partialSnap = MarketDecisionEngine.computeDecisionSnapshot(
            indices = mapOf("^NSEI" to liveNifty),
            indexDailyBars = mapOf("^NSEI" to thirtyFourBars),
            macroQuotes = emptyList(),
            fiiDiiFlow = null,
            niftyDerivatives = null,
            bankNiftyDerivatives = null,
            breadthByUniverse = emptyMap(),
            sectorMetrics = emptyList(),
            officialNews = emptyList(),
            nowEpochMs = openMarketMs
        )
        val partial14 = partialSnap.factors.first { it.number == 14 }
        assertFalse(partial14.isAvailable)
        assertEquals(DataStatus.UNAVAILABLE, partial14.dataStatus)
        assertEquals(0L, partial14.lastUpdatedEpochMs)
    }

    @Test
    fun `2 factors 1 2 and 10 report UNAVAILABLE and 0L timestamp when flow and sector constituents missing`() {
        val unavailableFlow = FiiDiiFlowData(
            dateStr = "04-Dec-2026",
            fiiBuyCrore = null,
            fiiSellCrore = null,
            fiiNetCrore = null,
            diiBuyCrore = null,
            diiSellCrore = null,
            diiNetCrore = null,
            dataStatus = DataStatus.UNAVAILABLE,
            source = "Authorized Feed Required",
            statusNote = "Unavailable",
            lastUpdatedEpochMs = openMarketMs // should still resolve to 0L because status is UNAVAILABLE
        )
        val zeroConstituentSectors = MarketAnalyticsEngine.computeSectorScanner(emptyMap())
        assertEquals(15, zeroConstituentSectors.size)
        assertTrue(zeroConstituentSectors.all { it.totalConstituents == 0 })

        val snap = MarketDecisionEngine.computeDecisionSnapshot(
            indices = emptyMap(),
            indexDailyBars = emptyMap(),
            macroQuotes = emptyList(),
            fiiDiiFlow = unavailableFlow,
            niftyDerivatives = null,
            bankNiftyDerivatives = null,
            breadthByUniverse = emptyMap(),
            sectorMetrics = zeroConstituentSectors,
            officialNews = emptyList(),
            nowEpochMs = openMarketMs
        )

        val f1 = snap.factors.first { it.number == 1 }
        val f2 = snap.factors.first { it.number == 2 }
        val f10 = snap.factors.first { it.number == 10 }

        listOf(f1, f2, f10).forEach { factor ->
            assertFalse("Factor #${factor.number} should be unavailable", factor.isAvailable)
            assertEquals("Factor #${factor.number} status must be UNAVAILABLE", DataStatus.UNAVAILABLE, factor.dataStatus)
            assertEquals("Factor #${factor.number} must not fabricate nowEpochMs", 0L, factor.lastUpdatedEpochMs)
            assertEquals("DATA NOT AVAILABLE", factor.currentValue)
        }
        assertTrue(snap.strongestThreeSectors.isEmpty())
        assertTrue(snap.weakestThreeSectors.isEmpty())
    }

    @Test
    fun `3 factors 1 2 and 10 preserve genuine EOD or constituent timestamps and status`() {
        val eodFlowTs = openMarketMs - 14L * 60L * 60L * 1000L
        val validFlow = FiiDiiFlowData(
            dateStr = "03-Dec-2026",
            fiiBuyCrore = 12500.0,
            fiiSellCrore = 11000.0,
            fiiNetCrore = 1500.0,
            diiBuyCrore = 10000.0,
            diiSellCrore = 9200.0,
            diiNetCrore = 800.0,
            dataStatus = DataStatus.LIVE, // must be forced to EOD for institutional cash flows
            source = "NSE Official EOD",
            statusNote = "Provisional EOD flow",
            lastUpdatedEpochMs = eodFlowTs
        )

        val stockTs = openMarketMs - 90_000L
        val quotes = makeStockQuotes(DataStatus.REST_SNAPSHOT, stockTs)
        val breadth = mapOf(MarketUniverse.NIFTY_50 to MarketAnalyticsEngine.computeUniverseBreadth(MarketUniverse.NIFTY_50, quotes, emptyMap(), nowEpochMs = openMarketMs))
        val sectors = MarketAnalyticsEngine.computeSectorScanner(quotes, nowEpochMs = openMarketMs)

        val snap = MarketDecisionEngine.computeDecisionSnapshot(
            indices = emptyMap(),
            indexDailyBars = emptyMap(),
            macroQuotes = emptyList(),
            fiiDiiFlow = validFlow,
            niftyDerivatives = null,
            bankNiftyDerivatives = null,
            breadthByUniverse = breadth,
            sectorMetrics = sectors,
            officialNews = emptyList(),
            nowEpochMs = openMarketMs
        )

        val f1 = snap.factors.first { it.number == 1 }
        val f2 = snap.factors.first { it.number == 2 }
        val f10 = snap.factors.first { it.number == 10 }

        assertTrue(f1.isAvailable)
        assertEquals(DataStatus.EOD, f1.dataStatus)
        assertEquals(eodFlowTs, f1.lastUpdatedEpochMs)

        assertTrue(f2.isAvailable)
        assertEquals(DataStatus.EOD, f2.dataStatus)
        assertEquals(eodFlowTs, f2.lastUpdatedEpochMs)

        assertTrue(f10.isAvailable)
        assertEquals(DataStatus.REST_SNAPSHOT, f10.dataStatus)
        assertEquals(stockTs, f10.lastUpdatedEpochMs)

        // Closed-market check: REST_SNAPSHOT sector quotes on closed exchange become EOD, and stale LIVE quotes >15m become STALE
        val staleLiveQuotes = makeStockQuotes(DataStatus.LIVE, openMarketMs - 30L * 60L * 1000L)
        val staleSnap = MarketDecisionEngine.computeDecisionSnapshot(
            indices = emptyMap(),
            indexDailyBars = emptyMap(),
            macroQuotes = emptyList(),
            fiiDiiFlow = null,
            niftyDerivatives = null,
            bankNiftyDerivatives = null,
            breadthByUniverse = emptyMap(),
            sectorMetrics = MarketAnalyticsEngine.computeSectorScanner(staleLiveQuotes, nowEpochMs = openMarketMs),
            officialNews = emptyList(),
            nowEpochMs = openMarketMs
        )
        // Freshness-hardened computeSectorScanner excludes stale (>15m) quotes from aggregation, so Factor #10 is safely UNAVAILABLE.
        assertEquals(DataStatus.UNAVAILABLE, staleSnap.factors.first { it.number == 10 }.dataStatus)

        // When pre-built SectorMetrics carrying >15m-old LIVE quotes reach MarketDecisionEngine directly, Factor #10 downgrades them to STALE.
        val staleSectorsDirect = sectors.map { sm ->
            sm.copy(
                strongestStock = sm.strongestStock?.copy(dataStatus = DataStatus.LIVE, lastUpdatedEpochMs = openMarketMs - 30L * 60L * 1000L),
                weakestStock = sm.weakestStock?.copy(dataStatus = DataStatus.LIVE, lastUpdatedEpochMs = openMarketMs - 30L * 60L * 1000L)
            )
        }
        val directStaleSnap = MarketDecisionEngine.computeDecisionSnapshot(
            indices = emptyMap(),
            indexDailyBars = emptyMap(),
            macroQuotes = emptyList(),
            fiiDiiFlow = null,
            niftyDerivatives = null,
            bankNiftyDerivatives = null,
            breadthByUniverse = emptyMap(),
            sectorMetrics = staleSectorsDirect,
            officialNews = emptyList(),
            nowEpochMs = openMarketMs
        )
        assertEquals(DataStatus.STALE, directStaleSnap.factors.first { it.number == 10 }.dataStatus)
    }

    @Test
    fun `4 factor 13 validates RSS publication age and rejects undated or future items`() {
        fun factor13For(news: List<OfficialNewsItem>) = MarketDecisionEngine.computeDecisionSnapshot(
            indices = emptyMap(),
            indexDailyBars = emptyMap(),
            macroQuotes = emptyList(),
            fiiDiiFlow = null,
            niftyDerivatives = null,
            bankNiftyDerivatives = null,
            breadthByUniverse = emptyMap(),
            sectorMetrics = emptyList(),
            officialNews = news,
            nowEpochMs = openMarketMs
        ).factors.first { it.number == 13 }

        // 20 minutes old + LIVE -> LIVE
        val freshTs = openMarketMs - 20L * 60L * 1000L
        val fresh = factor13For(listOf(makeNewsItem("n1", "RBI policy boost", TrackingDimension.RBI_POLICY, freshTs)))
        assertTrue(fresh.isAvailable)
        assertEquals(DataStatus.LIVE, fresh.dataStatus)
        assertEquals(freshTs, fresh.lastUpdatedEpochMs)

        // 3 hours old even with rawStatus=LIVE -> DELAYED
        val aged3hTs = openMarketMs - 3L * 60L * 60L * 1000L
        val aged3h = factor13For(listOf(makeNewsItem("n2", "GDP growth print", TrackingDimension.INFLATION_GDP, aged3hTs)))
        assertTrue(aged3h.isAvailable)
        assertEquals(DataStatus.DELAYED, aged3h.dataStatus)
        assertEquals(aged3hTs, aged3h.lastUpdatedEpochMs)

        // 36 hours old -> EOD
        val aged36hTs = openMarketMs - 36L * 60L * 60L * 1000L
        val aged36h = factor13For(listOf(makeNewsItem("n3", "SEBI update", TrackingDimension.SEBI_REGULATIONS, aged36hTs)))
        assertTrue(aged36h.isAvailable)
        assertEquals(DataStatus.EOD, aged36h.dataStatus)
        assertEquals(aged36hTs, aged36h.lastUpdatedEpochMs)

        // 120 hours (>96h) old -> STALE and unavailable for active scoring
        val staleTs = openMarketMs - 120L * 60L * 60L * 1000L
        val stale = factor13For(listOf(makeNewsItem("n4", "Old release", TrackingDimension.INFLATION_GDP, staleTs)))
        assertFalse(stale.isAvailable)
        assertEquals(DataStatus.STALE, stale.dataStatus)
        assertEquals(staleTs, stale.lastUpdatedEpochMs)

        // Undated (0L) & future timestamp -> UNAVAILABLE and 0L
        val undated = factor13For(listOf(makeNewsItem("n5", "Undated release", TrackingDimension.INFLATION_GDP, 0L)))
        assertFalse(undated.isAvailable)
        assertEquals(DataStatus.UNAVAILABLE, undated.dataStatus)
        assertEquals(0L, undated.lastUpdatedEpochMs)

        val future = factor13For(listOf(makeNewsItem("n6", "Future release", TrackingDimension.INFLATION_GDP, openMarketMs + 60_000L)))
        assertFalse(future.isAvailable)
        assertEquals(DataStatus.UNAVAILABLE, future.dataStatus)
        assertEquals(0L, future.lastUpdatedEpochMs)
    }

    @Test
    fun `5 OfficialNewsRssService rejects blank or invalid pubDate as 0L instead of synthesizing current time`() {
        val rss = OfficialNewsRssService()
        assertEquals(0L, rss.parseDateEpoch(""))
        assertEquals(0L, rss.parseDateEpoch("   "))
        assertEquals(0L, rss.parseDateEpoch("not-a-valid-date"))
        assertEquals("", rss.formatDateOnly(0L))
        assertEquals("Date unavailable", rss.formatDisplayTime(0L))

        val validParsed = rss.parseDateEpoch("Fri, 04 Dec 2026 06:00:00 +0000")
        assertTrue(validParsed > 0L)
        assertEquals(DataStatus.UNAVAILABLE, IntradaySuiteEngine.classifyNewsStatus(DataStatus.LIVE, 0L, openMarketMs))
    }

    @Test
    fun `6 Economic Calendar enforces publication age for LIVE labels and UNAVAILABLE when unmatched`() {
        val freshTs = openMarketMs - 15L * 60L * 1000L      // <=1h -> LIVE UPDATE
        val delayedTs = openMarketMs - 4L * 60L * 60L * 1000L // >1h -> RECENT RELEASE (not LIVE RELEASE)
        val eodTs = openMarketMs - 30L * 60L * 60L * 1000L    // >24h -> PRIOR FILING (not LIVE FILING)
        val staleTs = openMarketMs - 110L * 60L * 60L * 1000L // >96h -> STALE UPDATE

        val news = listOf(
            makeNewsItem("r1", "RBI MPC holds repo rate steady", TrackingDimension.RBI_POLICY, freshTs, DataStatus.LIVE),
            makeNewsItem("f1", "Federal Reserve FOMC minutes published", TrackingDimension.US_FED_FOMC, staleTs, DataStatus.LIVE),
            makeNewsItem("g1", "Cabinet approves PLI scheme outlay", TrackingDimension.INDIAN_GOVT_POLICY, delayedTs, DataStatus.LIVE),
            makeNewsItem("c1", "SEBI updates corporate earnings disclosure norms", TrackingDimension.CORPORATE_PSU, eodTs, DataStatus.LIVE),
            makeNewsItem("j1", "US Non-Farm Payrolls undated item", TrackingDimension.INFLATION_GDP, 0L, DataStatus.LIVE)
        )

        val events = IntradaySuiteEngine.buildEconomicCalendar(news, emptyList(), nowEpochMs = openMarketMs)

        val rbi = events.first { it.id == "rbi_mpc" }
        assertEquals(DataStatus.LIVE, rbi.dataStatus)
        assertEquals("LIVE UPDATE", rbi.actualValue)

        val fed = events.first { it.id == "us_fomc" }
        assertEquals(DataStatus.STALE, fed.dataStatus)
        assertEquals("STALE UPDATE", fed.actualValue)

        val govt = events.first { it.id == "govt_policy" }
        assertEquals(DataStatus.DELAYED, govt.dataStatus)
        assertEquals("RECENT RELEASE", govt.actualValue)

        val corp = events.first { it.id == "corp_earnings" }
        assertEquals(DataStatus.EOD, corp.dataStatus)
        assertEquals("PRIOR FILING", corp.actualValue)

        // India GDP had no matching GDP item in non-matching dimensions -> must be UNAVAILABLE (not EOD)
        val cpiUnmatched = IntradaySuiteEngine.buildEconomicCalendar(emptyList(), emptyList(), nowEpochMs = openMarketMs)
            .first { it.id == "india_us_cpi" }
        assertEquals(DataStatus.UNAVAILABLE, cpiUnmatched.dataStatus)
        assertEquals("Awaiting Official Release", cpiUnmatched.actualValue)

        // Undated payroll item -> UNAVAILABLE and Timestamp unavailable
        val jobsUndated = IntradaySuiteEngine.buildEconomicCalendar(
            listOf(makeNewsItem("j1", "US Payroll release", TrackingDimension.INFLATION_GDP, 0L, DataStatus.LIVE)),
            emptyList(),
            nowEpochMs = openMarketMs
        ).first { it.id == "us_jobs" }
        assertEquals(DataStatus.UNAVAILABLE, jobsUndated.dataStatus)
        assertEquals("UNVERIFIED TIMESTAMP", jobsUndated.actualValue)
        assertEquals("Timestamp unavailable", jobsUndated.dateTimeIst)
    }

    private fun clearAndAwait(store: ViewModelStore) {
        val vms = store.keys().mapNotNull { store[it] as? MarketTerminalViewModel }
        store.clear()
        vms.forEach { it.awaitScopeCompletionForTest() }
    }

    @Test
    fun `7 ViewModel fetches genuine Upstox D1 bars for NIFTY BANKNIFTY SENSEX and keeps WAIT without LIVE spot`() = runBlocking {
        val mainDispatcher = UnconfinedTestDispatcher()
        Dispatchers.setMain(mainDispatcher)
        val store = ViewModelStore()
        try {
            val nowMs = System.currentTimeMillis()
            val requestedKeys = CopyOnWriteArrayList<String>()

            val histClient = UpstoxHistoricalClient(
                tokenStorage = InMemoryUpstoxTokenStorage("valid-upstox-token"),
                okHttpClient = jsonHttpClient { req ->
                    val decoded = URLDecoder.decode(req.url.toString(), "UTF-8")
                    requestedKeys.add(decoded)
                    if (decoded.contains("/intraday/")) {
                        200 to """{"status":"success","data":{"candles":[]}}"""
                    } else {
                        when {
                            decoded.contains("Nifty 50") -> 200 to buildDailyJsonCandles(45, 24000.0, nowMs)
                            decoded.contains("Nifty Bank") -> 200 to buildDailyJsonCandles(45, 51500.0, nowMs)
                            decoded.contains("SENSEX") -> 200 to buildDailyJsonCandles(45, 79500.0, nowMs)
                            else -> 404 to """{"status":"error"}"""
                        }
                    }
                },
                nowProviderMs = { nowMs },
                backoffDelayFn = {}
            )

            // Spot NIFTY quote is EOD/non-LIVE to verify Factors #14/#15 populate D1 technicals while BUY CE/PE remains WAIT
            val eodSpotTs = nowMs - 2L * 60L * 60L * 1000L
            val provider = object : MarketDataProvider {
                override val providerName: String = "TestUpstox"
                override val requiresCredentials: Boolean = false
                override fun isConfigured(): Boolean = true
                override suspend fun fetchCoreIndicesAndMacros(): CoreMarketStageBundle = CoreMarketStageBundle(
                    indices = mapOf(
                        "^NSEI" to IndexQuote("^NSEI", "Nifty 50", "निफ्टी 50", 24600.0, 120.0, 0.49, 24480.0, 24620.0, 24450.0, DataStatus.EOD, "Test Spot", eodSpotTs),
                        "^NSEBANK" to IndexQuote("^NSEBANK", "Bank Nifty", "बैंक निफ्टी", 52050.0, 210.0, 0.40, 51840.0, 52100.0, 51800.0, DataStatus.EOD, "Test Spot", eodSpotTs),
                        "^BSESN" to IndexQuote("^BSESN", "Sensex", "सेंसेक्स", 80100.0, 320.0, 0.40, 79780.0, 80150.0, 79720.0, DataStatus.EOD, "Test Spot", eodSpotTs)
                    ),
                    indexDailyBars = emptyMap(),
                    macroQuotes = emptyList(),
                    lastSyncEpochMs = nowMs
                )
                override suspend fun fetchFullMarketSnapshot(): MarketFeedBundle = MarketFeedBundle(
                    indices = emptyMap(),
                    macroQuotes = emptyList(),
                    stockQuotes = emptyMap(),
                    fiiDiiFlow = FiiDiiFlowData("04-Dec-2026", null, null, null, null, null, null, DataStatus.UNAVAILABLE, "Test", "Unavailable"),
                    connectionStatus = ApiConnectionStatus.CONNECTED,
                    activeProviderName = providerName,
                    lastSyncEpochMs = nowMs,
                    statusDetail = "OK"
                )
                override suspend fun fetchNseDirectBundlePublic(): NseDirectPublicBundle = NseDirectPublicBundle(
                    fiiDiiFlow = FiiDiiFlowData("04-Dec-2026", null, null, null, null, null, null, DataStatus.UNAVAILABLE, "Test", "Unavailable"),
                    niftyDerivatives = DerivativesChainSnapshot("NIFTY 50", null, null, null, null, null, null, null, null, DataStatus.UNAVAILABLE, "Test", nowMs, "Unavailable"),
                    bankNiftyDerivatives = DerivativesChainSnapshot("BANK NIFTY", null, null, null, null, null, null, null, null, DataStatus.UNAVAILABLE, "Test", nowMs, "Unavailable"),
                    fiiDiiDerivatives = FiiDiiDerivativesData(null, null, "Unavailable", DataStatus.UNAVAILABLE, "Test", "Unavailable")
                )
            }

            val tokenStorage = InMemoryUpstoxTokenStorage("valid-upstox-token")
            val offlineHttp = jsonHttpClient { 404 to "{}" }
            val vm = MarketTerminalViewModel(
                currentUserId = null,
                cloudRepository = null,
                historyDao = FakeMarketHistoryDao(),
                marketProvider = provider,
                newsService = OfficialNewsRssService(httpClient = offlineHttp),
                upstoxTokenStorage = tokenStorage,
                upstoxClient = UpstoxV3MarketDataClient(
                    tokenStorage = tokenStorage,
                    callFactory = noOpCallFactory(),
                    webSocketFactory = noOpWsFactory()
                ),
                upstoxQuoteClient = UpstoxMarketQuoteClient(tokenStorage = tokenStorage, httpClient = offlineHttp, sleeper = {}),
                upstoxHistoricalClient = histClient,
                upstoxOptionChainClient = UpstoxOptionChainClient(tokenStorage = tokenStorage, okHttpClient = offlineHttp, backoffDelayFn = {})
            )
            store.put("vm", vm)

            vm.refreshMarketData()
            var guard = 0
            while ((vm.uiState.value.isRefreshingMarket || vm.uiState.value.marketDecision == null) && guard < 150) {
                delay(25)
                guard++
            }

            val st = vm.uiState.value
            assertTrue("Expected NIFTY D1 bars >= 35, got ${st.indexDailyBars["^NSEI"]?.size}", (st.indexDailyBars["^NSEI"]?.size ?: 0) >= 35)
            assertTrue("Expected BANK NIFTY D1 bars >= 35", (st.indexDailyBars["^NSEBANK"]?.size ?: 0) >= 35)
            assertTrue("Expected SENSEX D1 bars >= 35", (st.indexDailyBars["^BSESN"]?.size ?: 0) >= 35)

            assertTrue(requestedKeys.any { it.contains("NSE_INDEX|Nifty 50") && it.contains("/days/1/") })
            assertTrue(requestedKeys.any { it.contains("NSE_INDEX|Nifty Bank") && it.contains("/days/1/") })
            assertTrue(requestedKeys.any { it.contains("BSE_INDEX|SENSEX") && it.contains("/days/1/") })

            // D1 bar status must NEVER be LIVE
            assertTrue(st.indexDailyBarsStatus["^NSEI"] != DataStatus.LIVE)
            assertTrue(st.indexDailyBarsStatus["^NSEBANK"] != DataStatus.LIVE)
            assertTrue(st.indexDailyBarsStatus["^BSESN"] != DataStatus.LIVE)
            assertTrue((st.indexDailyBarsUpdatedMs["^NSEI"] ?: 0L) > 0L)

            val decision = requireNotNull(st.marketDecision)
            val f14 = decision.factors.first { it.number == 14 }
            val f15 = decision.factors.first { it.number == 15 }
            assertTrue(f14.isAvailable)
            assertTrue(f15.isAvailable)
            assertTrue(f14.dataStatus == DataStatus.EOD || f14.dataStatus == DataStatus.HISTORICAL)
            assertEquals(eodSpotTs, f14.lastUpdatedEpochMs)
            assertEquals(eodSpotTs, f15.lastUpdatedEpochMs)

            // Backtest populated for all 3 indices
            assertNotNull(st.backtestResults["NIFTY 50"])
            assertNotNull(st.backtestResults["BANK NIFTY"])
            assertNotNull(st.backtestResults["SENSEX"])

            // Trading safety gate preserved: non-LIVE spot must STILL yield WAIT
            assertTrue(decision.tradingDecisions.all { it.action == OptionDecisionAction.WAIT })

        } finally {
            clearAndAwait(store)
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `8 ViewModel leaves indexDailyBars absent and factors 14-15 UNAVAILABLE when Upstox D1 fails or token missing`() = runBlocking {
        val mainDispatcher = UnconfinedTestDispatcher()
        Dispatchers.setMain(mainDispatcher)
        val store = ViewModelStore()
        try {
            val nowMs = System.currentTimeMillis()
            val tokenStorage = InMemoryUpstoxTokenStorage(null) // unconfigured token
            val offlineHttp = jsonHttpClient { 500 to """{"status":"error"}""" }

            val provider = object : MarketDataProvider {
                override val providerName: String = "TestUpstox"
                override val requiresCredentials: Boolean = false
                override fun isConfigured(): Boolean = true
                override suspend fun fetchCoreIndicesAndMacros(): CoreMarketStageBundle = CoreMarketStageBundle(
                    indices = mapOf(
                        "^NSEI" to IndexQuote("^NSEI", "Nifty 50", "निफ्टी 50", 24600.0, 120.0, 0.49, 24480.0, 24620.0, 24450.0, DataStatus.REST_SNAPSHOT, "Test Spot", nowMs - 10_000L)
                    ),
                    indexDailyBars = emptyMap(),
                    macroQuotes = emptyList(),
                    lastSyncEpochMs = nowMs
                )
                override suspend fun fetchFullMarketSnapshot(): MarketFeedBundle = MarketFeedBundle(
                    indices = emptyMap(),
                    macroQuotes = emptyList(),
                    stockQuotes = emptyMap(),
                    fiiDiiFlow = FiiDiiFlowData("04-Dec-2026", null, null, null, null, null, null, DataStatus.UNAVAILABLE, "Test", "Unavailable"),
                    connectionStatus = ApiConnectionStatus.PARTIAL,
                    activeProviderName = providerName,
                    lastSyncEpochMs = nowMs,
                    statusDetail = "Partial"
                )
            }

            val vm = MarketTerminalViewModel(
                currentUserId = null,
                cloudRepository = null,
                historyDao = FakeMarketHistoryDao(),
                marketProvider = provider,
                newsService = OfficialNewsRssService(httpClient = offlineHttp),
                upstoxTokenStorage = tokenStorage,
                upstoxClient = UpstoxV3MarketDataClient(
                    tokenStorage = tokenStorage,
                    callFactory = noOpCallFactory(),
                    webSocketFactory = noOpWsFactory()
                ),
                upstoxQuoteClient = UpstoxMarketQuoteClient(tokenStorage = tokenStorage, httpClient = offlineHttp, sleeper = {}),
                upstoxHistoricalClient = UpstoxHistoricalClient(tokenStorage = tokenStorage, okHttpClient = offlineHttp, backoffDelayFn = {}),
                upstoxOptionChainClient = UpstoxOptionChainClient(tokenStorage = tokenStorage, okHttpClient = offlineHttp, backoffDelayFn = {})
            )
            store.put("vm", vm)

            vm.refreshMarketData()
            var guard = 0
            while ((vm.uiState.value.isRefreshingMarket || vm.uiState.value.marketDecision == null) && guard < 150) {
                delay(25)
                guard++
            }

            val st = vm.uiState.value
            assertTrue(st.indexDailyBars.isEmpty())
            assertEquals(DataStatus.UNAVAILABLE, st.indexDailyBarsStatus["^NSEI"])
            assertEquals(0L, st.indexDailyBarsUpdatedMs["^NSEI"])
            assertNull(st.backtestResults["NIFTY 50"])

            val decision = requireNotNull(st.marketDecision)
            val f14 = decision.factors.first { it.number == 14 }
            val f15 = decision.factors.first { it.number == 15 }
            assertFalse(f14.isAvailable)
            assertEquals(DataStatus.UNAVAILABLE, f14.dataStatus)
            assertEquals(0L, f14.lastUpdatedEpochMs)

            assertFalse(f15.isAvailable)
            assertEquals(DataStatus.UNAVAILABLE, f15.dataStatus)
            assertEquals(0L, f15.lastUpdatedEpochMs)

        } finally {
            clearAndAwait(store)
            Dispatchers.resetMain()
        }
    }
}
