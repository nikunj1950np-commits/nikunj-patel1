package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.test.core.app.ApplicationProvider
import com.example.domain.engine.MarketAnalyticsEngine
import com.example.domain.engine.NseUniverseRegistry
import com.example.domain.model.ApiConnectionStatus
import com.example.domain.model.AppLanguage
import com.example.domain.model.DataStatus
import com.example.domain.model.IndexQuote
import com.example.domain.model.MarketUniverse
import com.example.domain.model.NewsCountry
import com.example.domain.model.OfficialNewsItem
import com.example.domain.model.StockQuote
import com.example.domain.model.StockTechnicals
import com.example.domain.model.TrackingDimension
import com.example.domain.engine.OhlcvBar
import com.example.domain.engine.StockDeepAnalysisEngine
import com.example.domain.model.ChartIndicatorConfig
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.IntradayTipAction
import com.example.domain.model.IntradayTipSignal
import com.example.domain.model.LiveTradeHistoryAnalytics
import com.example.domain.model.SignalStrengthTier
import com.example.ui.components.InteractiveCandlestickChart
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.IntradayTipsAndLiveMonitorScreen
import com.example.ui.theme.IndiaUsWatchTheme
import com.example.ui.viewmodel.TerminalUiState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MarketTerminalRobolectricTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `app name matches GlobalMarket IQ`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals("GlobalMarket IQ", context.getString(R.string.app_name))
    }

    @Test
    fun `dashboard renders indices, breadth, divergence alert, and handles offline state without fake prices`() {
        val offlineState = TerminalUiState(
            language = AppLanguage.EN,
            isRefreshingMarket = false,
            connectionStatus = ApiConnectionStatus.OFFLINE,
            statusDetail = "Unable to reach market data API. No fabricated prices shown.",
            indices = mapOf(
                "^NSEI" to IndexQuote("^NSEI", "Nifty 50", "निफ्टी 50", null, null, null, null, null, null, DataStatus.UNAVAILABLE, "Upstox V3 Feed Required", 0L)
            )
        )

        composeTestRule.setContent {
            IndiaUsWatchTheme {
                DashboardScreen(
                    state = offlineState,
                    historyPoints = emptyList(),
                    availableDates = emptyList(),
                    onRefresh = {},
                    onSelectUniverse = {},
                    onSelectHistoryDate = {},
                    onNavigateToTab = {},
                    onAnalyzeNews = {},
                    onOpenUrl = {},
                    onAddToWatchlist = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("UPSTOX NOT CONFIGURED").assertIsDisplayed()
        composeTestRule.onNodeWithText("1. Core Indices • NIFTY 50 & SENSEX 30").assertIsDisplayed()
        composeTestRule.onNodeWithTag("refresh_market_button").assertIsDisplayed()
    }

    @Test
    fun `dashboard displays Hindi UI and verified breadth divergence banner`() {
        val niftyQuotes = NseUniverseRegistry.symbolsForUniverse(MarketUniverse.NIFTY_50).mapIndexed { i, sym ->
            val meta = NseUniverseRegistry.bySymbol[sym]!!
            sym to StockQuote(
                symbol = meta.symbol,
                shortSymbol = meta.shortSymbol,
                name = meta.name,
                primarySector = meta.primarySector,
                sectors = meta.sectors,
                price = 1200.0,
                previousClose = 1220.0,
                change = if (i < 35) -20.0 else 25.0,
                changePercent = if (i < 35) -1.6 else 2.1,
                volume = 1_200_000L,
                dayHigh = 1230.0,
                dayLow = 1190.0,
                technicals = StockTechnicals(1205.0, 1201.0, 1210.0, 44.0, -1.2, -0.5, -0.7, 1.4),
                dataStatus = DataStatus.LIVE,
                source = "NSE Exchange Feed",
                lastUpdatedEpochMs = System.currentTimeMillis()
            )
        }.toMap()

        val idxMap = mapOf(
            "^NSEI" to IndexQuote("^NSEI", "Nifty 50", "निफ्टी 50", 24800.0, 90.0, 0.36, 24710.0, 24850.0, 24700.0, DataStatus.LIVE, "Upstox V3 / NSE Feed", System.currentTimeMillis())
        )
        val breadth = MarketAnalyticsEngine.computeUniverseBreadth(MarketUniverse.NIFTY_50, niftyQuotes, idxMap)
        val divergence = MarketAnalyticsEngine.assessMarketStrengthAndDivergence(0.36, breadth)

        val hindiState = TerminalUiState(
            language = AppLanguage.HI,
            isRefreshingMarket = false,
            connectionStatus = ApiConnectionStatus.CONNECTED,
            indices = idxMap,
            allStockQuotes = niftyQuotes,
            breadthByUniverse = mapOf(MarketUniverse.NIFTY_50 to breadth),
            marketAssessment = divergence,
            officialNews = listOf(
                OfficialNewsItem(
                    id = "n1",
                    title = "RBI MPC announces policy stance",
                    summary = "Official press release",
                    sourceName = "Reserve Bank of India (Official)",
                    sourceUrl = "https://www.rbi.org.in",
                    isOfficialVerified = true,
                    country = NewsCountry.INDIA,
                    dimension = TrackingDimension.RBI_POLICY,
                    publishedTimeDisplay = "27 Nov, 10:00 AM",
                    publishedEpochMs = System.currentTimeMillis(),
                    eventDate = "2026-11-27"
                )
            )
        )

        composeTestRule.setContent {
            IndiaUsWatchTheme {
                DashboardScreen(
                    state = hindiState,
                    historyPoints = emptyList(),
                    availableDates = listOf("2026-11-27"),
                    onRefresh = {},
                    onSelectUniverse = {},
                    onSelectHistoryDate = {},
                    onNavigateToTab = {},
                    onAnalyzeNews = {},
                    onOpenUrl = {},
                    onAddToWatchlist = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("1. कोर भारतीय सूचकांक • निफ्टी 50 • सेंसेक्स 30").assertIsDisplayed()
        composeTestRule.onNodeWithTag("dashboard_lazy_column")
            .performScrollToNode(hasTestTag("divergence_alert_banner"))
        composeTestRule.onNodeWithTag("divergence_alert_banner").assertIsDisplayed()
        composeTestRule.onNodeWithTag("dashboard_lazy_column")
            .performScrollToNode(hasTestTag("universe_chip_NIFTY_50"))
        composeTestRule.onNodeWithTag("universe_chip_NIFTY_50").performClick()
    }

    @Test
    fun `intraday tips screen displays 1m-15m timeframe chips alerts toggle and opens chart on tip click`() {
        var selectedTf: ChartTimeframe? = null
        var toggledAlerts: Boolean? = null
        var openedTip: IntradayTipSignal? = null
        val sampleTip = IntradayTipSignal(
            id = "TIP_RELIANCE",
            symbol = "RELIANCE.NS",
            displayName = "RELIANCE (Energy)",
            isIndex = false,
            action = IntradayTipAction.BUY_STOCK,
            currentPrice = 2950.0,
            entryZoneLow = 2945.0,
            entryZoneHigh = 2955.0,
            stopLoss = 2920.0,
            target1 = 2980.0,
            target2 = 3005.0,
            target3 = 3035.0,
            riskRewardRatio = "1 : 2.0 (T3 1:3)",
            strengthScore = 84,
            strengthTier = SignalStrengthTier.HIGH,
            confirmationIndicators = listOf("Above VWAP", "EMA 9 > EMA 21", "RSI 65", "MACD Bullish"),
            conflictingIndicators = emptyList(),
            supertrendSummary = "Strong Bullish",
            orbSummary = "Day H 2955",
            pdhPdlSummary = "Prev Close 2900",
            oiPcrSummary = "NSE F&O Lot: 500",
            signalTimestampEpochMs = 1764240000000L,
            dataTimestampEpochMs = 1764240000000L,
            validityNote = "Valid intraday",
            cancellationConditions = listOf("Below VWAP or SL"),
            dataStatus = DataStatus.LIVE,
            source = "IIFL",
            timeframe = "5m",
            setupType = "VWAP & EMA Trend Continuation",
            trendSummary = "Strong Bullish (Above EMA 9/21/50)",
            entryConfirmationCondition = "5m close above VWAP",
            indicatorSnapshotSummary = "EMA9 2940 • EMA21 2920 • VWAP 2925 • RSI 65",
            supportResistanceSummary = "S: ₹2,915 | R: ₹2,975",
            candlePatternSummary = "Bullish Engulfing",
            isDataDelayedOrStale = false
        )
        val uiState = TerminalUiState(
            isRefreshingMarket = false,
            selectedTipsTimeframe = ChartTimeframe.M5,
            intradaySignalAlertsEnabled = true,
            intradayTips = listOf(sampleTip)
        )

        composeTestRule.setContent {
            IndiaUsWatchTheme {
                IntradayTipsAndLiveMonitorScreen(
                    state = uiState,
                    liveTrades = emptyList(),
                    analytics = LiveTradeHistoryAnalytics(0, 0, 0, 0, 0.0, null, 0.0, 0.0),
                    onBack = {},
                    onRefresh = {},
                    onOpenStockAnalysis = {},
                    onTrackTipLive = {},
                    onCloseLiveTrade = {},
                    onDeleteLiveTrade = {},
                    onSelectTimeframe = { selectedTf = it },
                    onToggleAlerts = { toggledAlerts = it },
                    onOpenTipChart = { openedTip = it }
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("tips_tf_1m").assertIsDisplayed()
        composeTestRule.onNodeWithTag("tips_tf_3m").assertIsDisplayed().performClick()
        assertEquals(ChartTimeframe.M3, selectedTf)
        composeTestRule.onNodeWithTag("tips_tf_5m").assertIsDisplayed()
        composeTestRule.onNodeWithTag("tips_tf_15m").assertIsDisplayed()

        composeTestRule.onNodeWithTag("tips_alerts_toggle").assertIsDisplayed().performClick()
        assertEquals(false, toggledAlerts)

        composeTestRule.onNodeWithTag("tips_lazy_column")
            .performScrollToNode(hasTestTag("intraday_tip_card_RELIANCE.NS"))
        composeTestRule.onNodeWithTag("tips_lazy_column")
            .performTouchInput { swipeUp() }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("tip_open_chart_btn_RELIANCE.NS").performClick()
        assertEquals("RELIANCE.NS", openedTip?.symbol)
    }

    @Test
    fun `candlestick chart renders entry sl and target markers when opened from intraday tip`() {
        val now = 1764240000000L
        val bars = (0 until 30).map { i ->
            val p = 2900.0 + i * 2.0
            OhlcvBar((now / 1000L) - (30 - i) * 300L, p - 1.0, p + 3.0, p - 2.0, p + 1.5, 250_000L)
        }
        val analysis = StockDeepAnalysisEngine.analyzeStock(
            symbol = "RELIANCE.NS",
            fallbackQuote = null,
            timeframe = ChartTimeframe.M5,
            bars = bars,
            currentPrice = 2958.0,
            previousClose = 2900.0,
            dayHigh = 2962.0,
            dayLow = 2898.0,
            volume = 5_000_000L,
            dataStatus = DataStatus.LIVE,
            source = "IIFL",
            dataTimestampEpochMs = now,
            allNews = emptyList()
        )
        val tip = IntradayTipSignal(
            id = "TIP_RELIANCE",
            symbol = "RELIANCE.NS",
            displayName = "RELIANCE",
            isIndex = false,
            action = IntradayTipAction.BUY_STOCK,
            currentPrice = 2958.0,
            entryZoneLow = 2950.0,
            entryZoneHigh = 2960.0,
            stopLoss = 2925.0,
            target1 = 2985.0,
            target2 = 3010.0,
            target3 = 3040.0,
            riskRewardRatio = "1 : 2.0",
            strengthScore = 82,
            strengthTier = SignalStrengthTier.HIGH,
            confirmationIndicators = listOf("EMA 9 > 21", "Above VWAP"),
            conflictingIndicators = emptyList(),
            supertrendSummary = "Bullish",
            orbSummary = "ORB High",
            pdhPdlSummary = "Prev Close 2900",
            oiPcrSummary = "Lot 500",
            signalTimestampEpochMs = now,
            dataTimestampEpochMs = now,
            validityNote = "Valid",
            cancellationConditions = listOf("Below SL"),
            dataStatus = DataStatus.LIVE,
            source = "IIFL",
            timeframe = "5m"
        )

        composeTestRule.setContent {
            IndiaUsWatchTheme {
                InteractiveCandlestickChart(
                    analysis = analysis,
                    config = ChartIndicatorConfig(showEma9 = true, showEma21 = true, showEma50 = true, showVwap = true, showVolume = true),
                    activeTipSignal = tip
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("chart_signal_markers_strip").assertIsDisplayed()
        composeTestRule.onNodeWithText("SL ₹2,925.00").assertIsDisplayed()
        composeTestRule.onNodeWithText("T1 ₹2,985.00").assertIsDisplayed()
    }
}
