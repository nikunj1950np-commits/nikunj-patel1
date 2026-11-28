package com.example

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.os.Looper
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import org.robolectric.Shadows
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.CategorizedWatchlistEntity
import com.example.data.local.ChartPriceLevelEntity
import com.example.data.local.LiveMonitoredTradeEntity
import com.example.data.local.MarketHistoryDatabase
import com.example.data.local.SmartAlertEntity
import com.example.data.local.TradingJournalEntity
import com.example.data.remote.CoreMarketStageBundle
import com.example.data.remote.FreePublicMarketDataProvider
import com.example.data.remote.MarketDataProvider
import com.example.data.remote.MarketFeedBundle
import com.example.data.remote.OfficialNewsRssService
import com.example.domain.engine.AdvancedTradingEngine
import com.example.domain.engine.MarketAnalyticsEngine
import com.example.domain.engine.MarketSessionEngine
import com.example.domain.engine.NseUniverseRegistry
import com.example.domain.engine.OhlcvBar
import com.example.domain.engine.OptionsAnalyticsEngine
import com.example.domain.model.ApiConnectionStatus
import com.example.domain.model.AppLanguage
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.DataStatus
import com.example.domain.model.DerivativesChainSnapshot
import com.example.domain.model.FiiDiiFlowData
import com.example.domain.model.GlobalMarketRegion
import com.example.domain.model.IndexListCategory
import com.example.domain.model.MarketSessionPhase
import com.example.domain.model.MarketUniverse
import com.example.domain.model.OptionBuildupType
import com.example.domain.model.OptionChainStrikeRow
import com.example.domain.model.StockDeepAnalysis
import com.example.domain.model.StockQuote
import com.example.domain.model.StockRecommendation
import com.example.domain.model.StockTechnicals
import com.example.ui.screens.BreadthAndSectorsScreen
import com.example.ui.screens.GlobalIntelScreen
import com.example.ui.screens.StockDeepAnalysisScreen
import com.example.ui.screens.TradeConfirmationAndOptionsScreen
import com.example.ui.theme.IndiaUsWatchTheme
import com.example.ui.viewmodel.AsyncPanelState
import com.example.ui.viewmodel.MarketTerminalViewModel
import com.example.ui.viewmodel.TerminalUiState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import java.util.Calendar
import java.util.TimeZone

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase1To3ComprehensiveRobolectricTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun roomMigration_v1ToV5_preservesExistingDataAndEnablesAllUserTables() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "test_migration_v1_v5_${System.currentTimeMillis()}.db"
        context.deleteDatabase(dbName)

        // Create authentic Room v1 SQLite schema & insert pre-upgrade user/history records
        val v1Helper = object : SQLiteOpenHelper(context, dbName, null, 1) {
            override fun onCreate(db: SQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `breadth_snapshots` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `universeId` TEXT NOT NULL,
                        `dateStr` TEXT NOT NULL,
                        `timeLabel` TEXT NOT NULL,
                        `timestampEpochMs` INTEGER NOT NULL,
                        `trackedCount` INTEGER NOT NULL,
                        `advancing` INTEGER NOT NULL,
                        `declining` INTEGER NOT NULL,
                        `unchanged` INTEGER NOT NULL,
                        `adRatio` REAL NOT NULL,
                        `indexChangePct` REAL,
                        `condition` TEXT NOT NULL,
                        `dataStatus` TEXT NOT NULL,
                        `source` TEXT NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `sector_snapshots` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `sectorId` TEXT NOT NULL,
                        `dateStr` TEXT NOT NULL,
                        `timeLabel` TEXT NOT NULL,
                        `timestampEpochMs` INTEGER NOT NULL,
                        `pctChange` REAL NOT NULL,
                        `upCount` INTEGER NOT NULL,
                        `downCount` INTEGER NOT NULL,
                        `unchangedCount` INTEGER NOT NULL,
                        `totalVolume` INTEGER NOT NULL,
                        `proxyFlowScore` REAL NOT NULL,
                        `trend` TEXT NOT NULL,
                        `strongestSymbol` TEXT NOT NULL,
                        `weakestSymbol` TEXT NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `news_impact_history` (
                        `id` TEXT NOT NULL,
                        `headline` TEXT NOT NULL,
                        `sourceName` TEXT NOT NULL,
                        `sourceUrl` TEXT NOT NULL,
                        `country` TEXT NOT NULL,
                        `dimensionId` TEXT NOT NULL,
                        `publishedTimeDisplay` TEXT NOT NULL,
                        `eventDate` TEXT NOT NULL,
                        `sentiment` TEXT NOT NULL,
                        `affectedSectorsCsv` TEXT NOT NULL,
                        `affectedStocksCsv` TEXT NOT NULL,
                        `summary` TEXT NOT NULL,
                        `savedAtEpochMs` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
            }

            override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
        }

        v1Helper.writableDatabase.use { db ->
            db.execSQL(
                """
                INSERT INTO `breadth_snapshots` (
                    `universeId`, `dateStr`, `timeLabel`, `timestampEpochMs`,
                    `trackedCount`, `advancing`, `declining`, `unchanged`,
                    `adRatio`, `indexChangePct`, `condition`, `dataStatus`, `source`
                ) VALUES (
                    'NIFTY_50', '2026-11-27', '09:30 IST', 1764216000000,
                    50, 34, 14, 2, 2.43, 0.72, 'BULLISH', 'LIVE', 'NSE'
                )
                """.trimIndent()
            )
            db.execSQL(
                """
                INSERT INTO `news_impact_history` (
                    `id`, `headline`, `sourceName`, `sourceUrl`, `country`,
                    `dimensionId`, `publishedTimeDisplay`, `eventDate`, `sentiment`,
                    `affectedSectorsCsv`, `affectedStocksCsv`, `summary`, `savedAtEpochMs`
                ) VALUES (
                    'news_v1_01', 'RBI liquidity stance steady', 'RBI', 'https://www.rbi.org.in', 'INDIA',
                    'RBI_POLICY', '27 Nov, 10:00 AM', '2026-11-27', 'BULLISH',
                    'Banking', 'HDFCBANK,ICICIBANK', 'Supportive for banks', 1764217800000
                )
                """.trimIndent()
            )
        }
        v1Helper.close()

        // Open DB at Room v5 with non-destructive migrations ONLY
        val migratedDb = Room.databaseBuilder(
            context,
            MarketHistoryDatabase::class.java,
            dbName
        )
            .addMigrations(*MarketHistoryDatabase.ALL_MIGRATIONS)
            .allowMainThreadQueries()
            .build()

        try {
            val dao = migratedDb.marketHistoryDao()
            val preservedBreadth = dao.getRecentBreadthSnapshots()
            assertEquals(1, preservedBreadth.size)
            assertEquals("NIFTY_50", preservedBreadth.first().universeId)
            assertEquals(34, preservedBreadth.first().advancing)

            val preservedNews = dao.observeNewsImpactHistory().first()
            assertEquals(1, preservedNews.size)
            assertEquals("news_v1_01", preservedNews.first().id)

            // Verify v3, v4, v5 tables accept & return records cleanly
            dao.insertTradingJournalEntry(
                TradingJournalEntity(
                    instrument = "NIFTY 50",
                    side = "BUY CE",
                    entryPrice = 24800.0,
                    exitPrice = 24920.0,
                    stopLoss = 24750.0,
                    targetPrice = 24950.0,
                    quantity = 50,
                    profitLossInr = 6000.0,
                    tradeDate = "2026-11-27",
                    strategy = "VWAP + EMA9/21",
                    tradeReason = "Confirmed breadth thrust",
                    createdAtEpochMs = 1764219000000L
                )
            )
            dao.insertSmartAlert(
                SmartAlertEntity(
                    instrument = "RELIANCE.NS",
                    displayLabel = "RELIANCE",
                    ruleType = "MACD_BULL_CROSS",
                    thresholdValue = null,
                    isEnabled = true,
                    lastTriggeredEpochMs = 0L,
                    lastTriggeredSummary = "",
                    createdAtEpochMs = 1764219000000L
                )
            )
            dao.insertLiveMonitoredTrade(
                LiveMonitoredTradeEntity(
                    symbol = "^NSEI",
                    displayName = "NIFTY 50",
                    action = "BUY_CE",
                    entryPrice = 24800.0,
                    currentPrice = 24840.0,
                    initialStopLoss = 24740.0,
                    trailingStopLoss = 24780.0,
                    target1 = 24880.0,
                    target2 = 24950.0,
                    target3 = 25020.0,
                    unrealizedPnlPoints = 40.0,
                    unrealizedPnlPct = 0.16,
                    entryStrengthScore = 82,
                    currentStrengthScore = 84,
                    status = "ACTIVE",
                    statusReason = "Above VWAP",
                    exitPrice = null,
                    lastAlertMessage = "",
                    createdAtEpochMs = 1764219000000L,
                    updatedAtEpochMs = 1764219500000L,
                    closedAtEpochMs = null
                )
            )
            dao.insertCategorizedWatchlistItem(
                CategorizedWatchlistEntity(
                    symbol = "NVDA",
                    shortSymbol = "NVDA",
                    displayName = "NVIDIA Corporation",
                    category = "US_STOCKS",
                    sector = "US Tech",
                    currencySymbol = "$",
                    notes = "Earnings watch",
                    addedAtEpochMs = 1764219000000L
                )
            )
            dao.insertChartPriceLevel(
                ChartPriceLevelEntity(
                    symbol = "RELIANCE.NS",
                    price = 2950.0,
                    label = "Breakout Resistance",
                    createdAtEpochMs = 1764219000000L
                )
            )

            assertEquals(1, dao.observeTradingJournal().first().size)
            assertEquals(1, dao.observeSmartAlerts().first().size)
            assertEquals(1, dao.observeLiveMonitoredTrades().first().size)
            assertEquals(1, dao.observeCategorizedWatchlist().first().size)
            assertEquals(1, dao.observeChartPriceLevels("RELIANCE.NS").first().size)
        } finally {
            migratedDb.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun breadthNavigation_clickingUniverseCardOpensMatchingConstituentExplorer() {
        val dummyTech = StockTechnicals(
            vwap = 995.0, ema9 = 998.0, ema21 = 990.0, rsi14 = 61.0,
            macdLine = 2.5, macdSignal = 1.8, macdHistogram = 0.7, relativeVolume = 1.6,
            ema20 = 992.0, ema50 = 975.0, ema200 = 920.0
        )
        val quotes = NseUniverseRegistry.allStocks.associate { spec ->
            spec.symbol to StockQuote(
                symbol = spec.symbol,
                shortSymbol = spec.shortSymbol,
                name = spec.name,
                primarySector = spec.primarySector,
                sectors = spec.sectors,
                price = 1010.0,
                previousClose = 990.0,
                change = 20.0,
                changePercent = 2.02,
                volume = 400_000L,
                dayHigh = 1015.0,
                dayLow = 988.0,
                technicals = dummyTech,
                dataStatus = DataStatus.DELAYED,
                source = "Test",
                lastUpdatedEpochMs = 1_764_220_000_000L
            )
        }
        val breadthMap = MarketUniverse.entries.associateWith { univ ->
            MarketAnalyticsEngine.computeUniverseBreadth(univ, quotes, emptyMap())
        }
        val detailMap = MarketUniverse.entries.associateWith { univ ->
            AdvancedTradingEngine.computeDetailedUniverseBreadth(univ, quotes)
        }
        var openedCategory: IndexListCategory? = null

        composeTestRule.setContent {
            IndiaUsWatchTheme {
                BreadthAndSectorsScreen(
                    state = TerminalUiState(
                        language = AppLanguage.EN,
                        selectedUniverse = MarketUniverse.NIFTY_50,
                        breadthByUniverse = breadthMap,
                        detailedBreadthByUniverse = detailMap
                    ),
                    historyPoints = emptyList(),
                    availableDates = emptyList(),
                    onSelectUniverse = {},
                    onSelectHistoryDate = {},
                    onOpenIndexConstituents = { cat -> openedCategory = cat }
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("breadth_ema_20_50_200_row").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("breadth_and_sectors_screen")
            .performScrollToNode(hasTestTag("universe_breadth_card_FINNIFTY"))
        composeTestRule.onNodeWithTag("universe_breadth_card_FINNIFTY").performClick()
        assertEquals(IndexListCategory.FINNIFTY, openedCategory)

        composeTestRule.onNodeWithTag("breadth_and_sectors_screen")
            .performScrollToNode(hasTestTag("universe_breadth_card_NIFTY_500"))
        composeTestRule.onNodeWithTag("universe_breadth_card_NIFTY_500").performClick()
        assertEquals(IndexListCategory.NIFTY_500, openedCategory)
    }

    @Test
    fun optionsScreen_displaysFinniftyTabAndBlackScholesRho() {
        val gCall = OptionsAnalyticsEngine.calculateBlackScholesGreeks(24000.0, 24000.0, 7.0 / 365.0, 14.0, true)!!
        val gPut = OptionsAnalyticsEngine.calculateBlackScholesGreeks(24000.0, 24000.0, 7.0 / 365.0, 14.0, false)!!
        val strikeRow = OptionChainStrikeRow(
            strikePrice = 24000.0,
            ceLtp = 140.0,
            ceChange = 12.0,
            ceOi = 180_000L,
            ceChangeInOi = 22_000L,
            ceVolume = 400_000L,
            ceIv = 14.0,
            ceBuildup = OptionBuildupType.LONG_BUILDUP,
            peLtp = 125.0,
            peChange = -8.0,
            peOi = 210_000L,
            peChangeInOi = 35_000L,
            peVolume = 450_000L,
            peIv = 14.2,
            peBuildup = OptionBuildupType.SHORT_BUILDUP,
            isAtm = true,
            ceGreeks = gCall,
            peGreeks = gPut
        )
        val finChain = DerivativesChainSnapshot(
            indexName = "FINNIFTY",
            futuresOi = null,
            futuresOiChangePct = null,
            pcr = 1.16,
            maxPainStrike = 24000.0,
            highestCallOiStrike = 24200.0,
            highestPutOiStrike = 23800.0,
            callWritingChange = 10_000L,
            putWritingChange = 25_000L,
            dataStatus = DataStatus.LIVE,
            source = "NSE India Official Option Chain",
            lastUpdatedEpochMs = 1_764_220_000_000L,
            statusNote = "NSE FINNIFTY live chain test",
            strikeRows = listOf(strikeRow)
        )

        composeTestRule.setContent {
            IndiaUsWatchTheme {
                TradeConfirmationAndOptionsScreen(
                    state = TerminalUiState(
                        language = AppLanguage.EN,
                        finniftyDerivatives = finChain
                    ),
                    initialTab = 1,
                    onBack = {},
                    onRefresh = {},
                    onOpenUrl = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        // All 4 index chain tabs must exist including FINNIFTY (scroll right for SENSEX on compact viewport)
        composeTestRule.onNodeWithTag("chain_tab_0").assertIsDisplayed()
        composeTestRule.onNodeWithTag("chain_tab_1").assertIsDisplayed()
        composeTestRule.onNodeWithTag("chain_tab_2").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("chain_tab_3").performScrollTo().assertIsDisplayed()

        // Clicking FINNIFTY renders PCR & Black-Scholes Rho
        composeTestRule.onNodeWithTag("chain_tab_2").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("FINNIFTY Option Chain", substring = true).assertIsDisplayed()
        composeTestRule.onNodeWithTag("trade_confirm_options_lazy_column")
            .performScrollToNode(hasText("CE Calc Δ", substring = true))
        composeTestRule.onNodeWithText("CE Calc Δ", substring = true).assertIsDisplayed()
        assertTrue(composeTestRule.onAllNodesWithText("ρ", substring = true).fetchSemanticsNodes().size >= 2)
    }

    @Test
    fun firebaseDisabledUi_showsClearNoticesAndChartLineToggle() {
        val sampleBars = (1..30).map { i ->
            val p = 1000.0 + i * 3.0
            OhlcvBar(1_764_000_000L + i * 86_400L, p - 2, p + 4, p - 4, p, 500_000L)
        }
        val analysis = StockDeepAnalysis(
            symbol = "NVDA",
            shortSymbol = "NVDA",
            name = "NVIDIA Corporation",
            sectorName = "US Tech",
            timeframe = ChartTimeframe.D1,
            currentPrice = 1090.0,
            previousClose = 1075.0,
            change = 15.0,
            changePercent = 1.40,
            dayHigh = 1095.0,
            dayLow = 1070.0,
            volume = 42_000_000L,
            avgVolume20 = 38_000_000L,
            relativeVolume = 1.1,
            isVolumeBreakout = false,
            bars = sampleBars,
            ema9Series = sampleBars.map { it.close - 2 },
            ema21Series = sampleBars.map { it.close - 6 },
            ema9 = 1088.0,
            ema21 = 1080.0,
            rsi14 = 61.5,
            macdLine = 4.2,
            macdSignal = 3.1,
            macdHistogram = 1.1,
            vwap = 1085.0,
            supports = listOf(1070.0),
            resistances = listOf(1100.0),
            breakoutLevel = 1100.0,
            breakdownLevel = 1070.0,
            priceActionSummary = "Uptrend",
            deliveryDataNote = "US Equity",
            fiiDiiStockNote = "US Institutional",
            relatedNews = emptyList(),
            recommendation = StockRecommendation.BUY_BULLISH,
            reasons = listOf("EMA 9 > EMA 21"),
            conflictingSignals = emptyList(),
            entryZoneLow = 1086.0,
            entryZoneHigh = 1090.0,
            stopLoss = 1070.0,
            target1 = 1110.0,
            target2 = 1130.0,
            riskRewardRatio = "1 : 2.0",
            suggestedHoldingPeriod = "Positional",
            setupExplanation = "Rule-based setup",
            aiNarrativeExplanation = "Sample preview when Firebase disabled",
            signalTimestampEpochMs = 1_764_220_000_000L,
            dataTimestampEpochMs = 1_764_220_000_000L,
            dataStatus = DataStatus.DELAYED,
            source = "Yahoo Finance",
            currencySymbol = "$",
            exchangeName = "NASDAQ"
        )

        composeTestRule.setContent {
            IndiaUsWatchTheme {
                StockDeepAnalysisScreen(
                    state = TerminalUiState(
                        language = AppLanguage.EN,
                        aiPlaceholderNotice = true,
                        stockAnalysisState = AsyncPanelState.Success(analysis)
                    ),
                    symbol = "NVDA",
                    onBack = {},
                    onSelectTimeframe = {},
                    onRefresh = {},
                    onAddToWatchlist = { _, _, _ -> },
                    onOpenUrl = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        // Scroll LazyColumn to indicator toggle row, then verify Line / Candle chart mode toggle works
        composeTestRule.onNodeWithTag("stock_analysis_lazy_column")
            .performScrollToNode(hasTestTag("chart_indicator_toggles_row"))
        composeTestRule.onNodeWithTag("chart_style_toggle_chip").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("chart_style_toggle_chip").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Chart: Line").assertIsDisplayed()

        // Scroll to recommendation card & verify clear unconfigured Firebase notice
        composeTestRule.onNodeWithTag("stock_analysis_lazy_column")
            .performScrollToNode(hasTestTag("stock_recommendation_card"))
        composeTestRule.onNodeWithTag("stock_ai_unconfigured_notice").assertExists()
        composeTestRule.onNodeWithText("Rule-based setup summary (Firebase unconfigured for live Gemini AI)")
            .assertExists()
    }

    @Test
    fun globalIntelScreen_showsFirebaseRequiredNoticeInDisabledMode() {
        composeTestRule.setContent {
            IndiaUsWatchTheme {
                GlobalIntelScreen(
                    state = TerminalUiState(aiPlaceholderNotice = true),
                    historicalNewsImpact = emptyList(),
                    onRefreshNews = {},
                    onSelectCountry = {},
                    onSelectDimension = {},
                    onSelectSectorFilter = {},
                    onSearchChange = {},
                    onDateFilterChange = {},
                    onAnalyzeNews = {},
                    onClearNewsAnalysis = {},
                    onSaveNewsAnalysis = {},
                    onGenerateDailyReport = {},
                    onSaveDailyReport = {},
                    onOpenUrl = {}
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("AI features require Firebase", substring = true).assertExists()
    }

    @Test
    fun globalStockSearch_supportsIndiaAndUsEquitiesOfflineRegistry() = runBlocking {
        val provider = FreePublicMarketDataProvider()
        val indiaResults = provider.searchGlobalSymbols("RELIANCE")
        assertTrue(indiaResults.any { it.symbol == "RELIANCE.NS" && it.region == GlobalMarketRegion.INDIA && it.currencySymbol == "₹" })

        val usResults = provider.searchGlobalSymbols("NVDA")
        assertTrue(usResults.any { it.symbol == "NVDA" && it.region == GlobalMarketRegion.US && it.currencySymbol == "$" })
    }

    @Test
    fun marketCalendar_handlesIndiaAndUsOpenClosedAndPreMarketStatuses() {
        // Tuesday 2026-11-24 is Guru Nanak Jayanti (NSE Official Holiday)
        val nseHolidayCal = Calendar.getInstance(TimeZone.getTimeZone("Asia/Kolkata")).apply {
            set(2026, Calendar.NOVEMBER, 24, 10, 30, 0)
        }
        val indiaHoliday = MarketSessionEngine.evaluateSession(nseHolidayCal.timeInMillis)
        assertEquals(MarketSessionPhase.EXCHANGE_HOLIDAY, indiaHoliday.phase)
        assertFalse(indiaHoliday.isIndianExchangeOpen)

        // Regular trading Tuesday 2026-12-01 10:30 AM IST -> India OPEN, US CLOSED
        val istOpenCal = Calendar.getInstance(TimeZone.getTimeZone("Asia/Kolkata")).apply {
            set(2026, Calendar.DECEMBER, 1, 10, 30, 0)
        }
        val indiaOpen = MarketSessionEngine.evaluateSession(istOpenCal.timeInMillis)
        assertEquals(MarketSessionPhase.LIVE_MARKET, indiaOpen.phase)
        assertTrue(indiaOpen.isIndianExchangeOpen)
        assertFalse(indiaOpen.isUsExchangeOpen)

        // Regular trading Tuesday 2026-12-01 09:05 AM IST -> India PRE_MARKET
        val istPreCal = Calendar.getInstance(TimeZone.getTimeZone("Asia/Kolkata")).apply {
            set(2026, Calendar.DECEMBER, 1, 9, 5, 0)
        }
        val indiaPre = MarketSessionEngine.evaluateSession(istPreCal.timeInMillis)
        assertEquals(MarketSessionPhase.PRE_MARKET, indiaPre.phase)

        // Regular trading Tuesday 2026-12-01 10:30 AM ET -> US OPEN
        val etOpenCal = Calendar.getInstance(TimeZone.getTimeZone("America/New_York")).apply {
            set(2026, Calendar.DECEMBER, 1, 10, 30, 0)
        }
        val usOpen = MarketSessionEngine.evaluateUsSession(etOpenCal.timeInMillis)
        assertTrue(usOpen.isUsExchangeOpen)
        assertEquals("US LIVE", usOpen.badgeLabel)
    }

    @Test
    fun viewModel_networkDisconnectionSetsOfflineWithoutFabricatingPricesAndIncrementsBackoff() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, MarketHistoryDatabase::class.java)
            .allowMainThreadQueries()
            .build()

        val failingProvider = object : MarketDataProvider {
            override val providerName: String = "Failing Network Test Provider"
            override val requiresCredentials: Boolean = false
            override fun isConfigured(): Boolean = true
            override suspend fun fetchCoreIndicesAndMacros(): CoreMarketStageBundle? {
                throw IOException("Simulated network disconnect")
            }
            override suspend fun fetchFullMarketSnapshot(): MarketFeedBundle {
                throw IOException("Simulated network disconnect")
            }
        }

        val vm = MarketTerminalViewModel(
            currentUserId = null,
            cloudRepository = null,
            historyDao = db.marketHistoryDao(),
            marketProvider = failingProvider,
            newsService = OfficialNewsRssService()
        )
        try {
            // Pump Robolectric main looper & IO executor briefly until init refresh handles IOException
            repeat(15) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                if (vm.uiState.value.connectionStatus == ApiConnectionStatus.OFFLINE) return@repeat
                Thread.sleep(100L)
            }
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            val s = vm.uiState.value
            assertEquals(ApiConnectionStatus.OFFLINE, s.connectionStatus)
            assertTrue("Offline stock quotes must remain empty (never fabricated)", s.allStockQuotes.isEmpty())
            assertTrue("Controlled retry backoff should schedule attempt >= 1", s.retryAttempt >= 1)
        } finally {
            db.close()
        }
    }
}
