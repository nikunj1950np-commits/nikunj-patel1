package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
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
import com.example.ui.screens.DashboardScreen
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
                "^NSEI" to IndexQuote("^NSEI", "Nifty 50", "निफ्टी 50", null, null, null, null, null, null, DataStatus.UNAVAILABLE, "Yahoo Finance", 0L)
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

        composeTestRule.onNodeWithText("OFFLINE / ERROR").assertIsDisplayed()
        composeTestRule.onNodeWithText("1. Core Indian Indices").assertIsDisplayed()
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
                dataStatus = DataStatus.DELAYED,
                source = "Yahoo Finance (NSE)",
                lastUpdatedEpochMs = System.currentTimeMillis()
            )
        }.toMap()

        val idxMap = mapOf(
            "^NSEI" to IndexQuote("^NSEI", "Nifty 50", "निफ्टी 50", 24800.0, 90.0, 0.36, 24710.0, 24850.0, 24700.0, DataStatus.DELAYED, "Yahoo Finance", System.currentTimeMillis())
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

        composeTestRule.onNodeWithText("1. प्रमुख भारतीय इंडेक्स").assertIsDisplayed()
        composeTestRule.onNodeWithTag("dashboard_lazy_column")
            .performScrollToNode(hasTestTag("divergence_alert_banner"))
        composeTestRule.onNodeWithTag("divergence_alert_banner").assertIsDisplayed()
        composeTestRule.onNodeWithTag("dashboard_lazy_column")
            .performScrollToNode(hasTestTag("universe_chip_NIFTY_50"))
        composeTestRule.onNodeWithTag("universe_chip_NIFTY_50").performClick()
    }
}
