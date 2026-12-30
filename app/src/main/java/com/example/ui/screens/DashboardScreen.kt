package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Calculate
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.MonitorHeart
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.ShowChart
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.ui.graphics.vector.ImageVector
import com.example.domain.model.NiftySignalAction
import com.example.domain.model.NiftySignalResult
import com.example.domain.model.NiftySignalTier
import com.example.domain.model.TimeframeTrend
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.engine.MarketDecisionEngine
import com.example.domain.model.AppLanguage
import com.example.domain.model.DataStatus
import com.example.domain.model.DerivativesChainSnapshot
import com.example.domain.model.HistoricalBreadthPoint
import com.example.domain.model.IndexListCategory
import com.example.domain.model.IndexQuote
import com.example.domain.model.IntradaySignal
import com.example.domain.model.IntradayTipAction
import com.example.domain.model.MacroQuote
import com.example.domain.model.MarketCondition
import com.example.domain.model.MarketDecisionSnapshot
import com.example.domain.model.MarketSessionPhase
import com.example.domain.model.MarketSessionStatus
import com.example.domain.model.MarketUniverse
import com.example.domain.model.OfficialNewsItem
import com.example.domain.model.OptionDecisionAction
import com.example.domain.model.SectorMetrics
import com.example.domain.model.SignalAction
import com.example.domain.model.StockQuote
import com.example.ui.components.BreadthProgressBar
import com.example.ui.components.DataStatusBadge
import com.example.ui.components.DivergenceAlertBanner
import com.example.ui.components.UpstoxConnectionStatusCard
import com.example.ui.components.MarketBreadthHistoryChart
import com.example.ui.components.SectionHeader
import com.example.ui.components.SentimentPill
import com.example.ui.components.formatCompactVolume
import com.example.ui.components.formatInrPrice
import com.example.ui.components.formatIstTimestamp
import com.example.ui.components.formatSignedPct
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.draw.clip
import com.example.data.remote.upstox.CandleSeriesStatus
import com.example.data.remote.upstox.UpstoxConnectionState
import com.example.ui.theme.BearishCrimson
import com.example.ui.theme.BearishCrimsonBg
import com.example.ui.theme.BullishEmerald
import com.example.ui.theme.BullishEmeraldBg
import com.example.ui.theme.CarbonSurface
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.ObsidianCanvas
import com.example.ui.theme.SaffronAmber
import com.example.ui.theme.SaffronAmberBg
import com.example.ui.theme.NeutralSlate
import com.example.ui.theme.SlateCard
import com.example.ui.theme.TelemetryCyan
import com.example.ui.theme.TelemetryCyanBg
import com.example.ui.viewmodel.TerminalUiState
import java.util.Locale
import kotlin.math.abs

/**
 * Live Trading Terminal Dashboard implementing the exact 7-section layout:
 * 1. Top: Nifty 50, Sensex, Bank Nifty & Nifty 500 (+ Macro Strip DXY / USDINR / Crude)
 * 2. Total UP vs DOWN stocks + Market Strength & Divergence Alert
 * 3. 15-Sector Heatmap
 * 4. Top Gainers & Losers
 * 5. Market Breadth Chart (5-min history + Opening vs Current comparison)
 * 6. Intraday Opportunities (BUY / SELL / WAIT)
 * 7. Market Alerts & Global India-US News Impact
 */
@Composable
fun DashboardScreen(
    state: TerminalUiState,
    historyPoints: List<HistoricalBreadthPoint>,
    availableDates: List<String>,
    onRefresh: () -> Unit,
    onSelectUniverse: (MarketUniverse) -> Unit,
    onSelectHistoryDate: (String) -> Unit,
    onNavigateToTab: (Int) -> Unit,
    onAnalyzeNews: (OfficialNewsItem) -> Unit,
    onOpenUrl: (String) -> Unit,
    onAddToWatchlist: (StockQuote) -> Unit,
    onOpenIndexConstituents: (IndexListCategory) -> Unit = {},
    onOpenMarketDecision: (Int) -> Unit = {},
    onOpenFiiDii: () -> Unit = {},
    onOpenStockAnalysis: (String) -> Unit = {},
    onOpenCommandCenter: () -> Unit = {},
    onOpenTradeConfirmation: () -> Unit = {},
    onOpenOptionsChain: () -> Unit = {},
    onOpenBreakoutScanner: () -> Unit = {},
    onOpenStopLossCalc: () -> Unit = {},
    onOpenEconomicCalendar: () -> Unit = {},
    onOpenTradingJournal: () -> Unit = {},
    onOpenSmartAlerts: () -> Unit = {},
    onOpenIntradayTips: () -> Unit = {},
    onOpenLiveMonitor: () -> Unit = {},
    onOpenGlobalSearch: () -> Unit = {},
    onRefreshNiftySignal: () -> Unit = {}
) {
    val isHindi = state.language == AppLanguage.HI
    var showGainers by remember { mutableStateOf(true) }

    val primaryIndices = listOf(
        state.indices["^NSEI"],
        state.indices["^BSESN"],
        state.indices["^NSEBANK"],
        state.indices["^CRSLDX"]
    )
    val selectedBreadth = state.breadthByUniverse[state.selectedUniverse]
    val sortedStocks = remember(state.allStockQuotes) {
        state.allStockQuotes.values.filter { it.price > 0.0 && it.dataStatus != DataStatus.UNAVAILABLE }
    }
    val topGainers = remember(sortedStocks) { sortedStocks.sortedByDescending { it.changePercent }.take(6) }
    val topLosers = remember(sortedStocks) { sortedStocks.sortedBy { it.changePercent }.take(6) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianCanvas)
            .testTag("dashboard_lazy_column"),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // COMPACT TELEMETRY STRIP & SEARCH (Expandable Diagnostics)
        item {
            CompactTelemetryHeader(
                tokenConfigured = state.upstoxTokenConfigured,
                upstoxConnectionState = state.upstoxConnectionState,
                lastTickMs = state.upstoxLastTickMs,
                tickAgeSeconds = state.upstoxTickAgeSeconds,
                decodedTickCount = state.upstoxDecodedTickCount,
                niftyQuote = state.indices["^NSEI"],
                bankNiftyQuote = state.indices["^NSEBANK"],
                upstoxNiftyLtp = state.upstoxNiftyLtp,
                upstoxBankNiftyLtp = state.upstoxBankNiftyLtp,
                marketSession = state.marketSession,
                providerName = state.providerName,
                isRefreshing = state.isRefreshingMarket,
                isHindi = isHindi,
                onRefresh = onRefresh,
                onOpenGlobalSearch = onOpenGlobalSearch
            )
        }

        // A. MARKET OVERVIEW (NIFTY 50, SENSEX 30)
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionHeader(
                    title = if (isHindi) "A. मार्केट ओवरव्यू" else "A. MARKET OVERVIEW",
                    subtitle = if (isHindi) "1. कोर भारतीय सूचकांक • निफ्टी 50 • सेंसेक्स 30" else "1. Core Indices • NIFTY 50 & SENSEX 30"
                )
                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    IndexTerminalTile(
                        quote = primaryIndices.getOrNull(0),
                        fallbackName = "Nifty 50",
                        isHindi = isHindi,
                        onClick = { onOpenIndexConstituents(IndexListCategory.NIFTY_50) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("index_card_nifty50")
                    )
                    IndexTerminalTile(
                        quote = primaryIndices.getOrNull(1),
                        fallbackName = "Sensex 30",
                        isHindi = isHindi,
                        onClick = { onOpenIndexConstituents(IndexListCategory.SENSEX_30) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("index_card_sensex30")
                    )
                }
                Spacer(Modifier.height(4.dp))
                // Quick-access index constituent lists: Nifty Next 50, Midcap 100, Nifty IT
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(
                        listOf(
                            IndexListCategory.NIFTY_NEXT_50,
                            IndexListCategory.NIFTY_MIDCAP_100,
                            IndexListCategory.NIFTY_IT
                        )
                    ) { extraCat ->
                        FilterChip(
                            selected = false,
                            onClick = { onOpenIndexConstituents(extraCat) },
                            label = {
                                Text(
                                    text = "${if (isHindi) extraCat.titleHi else extraCat.titleEn} Stocks →",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TelemetryCyan
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(containerColor = CarbonSurface),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = false,
                                borderColor = TelemetryCyan.copy(alpha = 0.4f)
                            ),
                            modifier = Modifier.testTag("quick_index_${extraCat.id}")
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(state.macroQuotes, key = { it.id }) { macro ->
                        MacroStripChip(macro, isHindi)
                    }
                }
            }
        }

        // B. AI MARKET INTELLIGENCE TERMINAL
        item {
            SectionHeader(
                title = if (isHindi) "B. AI मार्केट इंटेलिजेंस" else "B. AI MARKET INTELLIGENCE",
                subtitle = if (isHindi) "15-फैक्टर वेटेड डायरेक्शन • कॉन्फिडेंस • स्ट्रेंथ" else "15-Factor Grouped Bias • Calibrated Confidence • Strength"
            )
            Spacer(Modifier.height(8.dp))
            AiMarketDecisionSummaryCard(
                decision = state.marketDecision,
                isHindi = isHindi,
                onOpenDecision = { onOpenMarketDecision(0) },
                onOpenFactors = { onOpenMarketDecision(1) },
                onOpenBacktest = { onOpenMarketDecision(2) },
                onOpenFiiDii = onOpenFiiDii
            )
        }

        // C. QUICK MARKET INFORMATION
        item {
            SectionHeader(
                title = if (isHindi) "C. त्वरित मार्केट जानकारी" else "C. QUICK MARKET INFORMATION",
                subtitle = if (isHindi) "ब्रेड्थ • इंडिया VIX • FII/DII • ऑप्शन चेन • सेक्टर्स" else "Breadth • India VIX • FII/DII • Options • Sectors"
            )
            Spacer(Modifier.height(8.dp))
            QuickMarketInfoGrid(
                state = state,
                isHindi = isHindi,
                onOpenBreadth = { onNavigateToTab(1) },
                onOpenFiiDii = onOpenFiiDii,
                onOpenOptionsChain = onOpenOptionsChain,
                onOpenSectorScanner = { onNavigateToTab(1) }
            )
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(MarketUniverse.NIFTY_50, MarketUniverse.SENSEX_30, MarketUniverse.NIFTY_500).forEach { universe ->
                    val selected = state.selectedUniverse == universe
                    Surface(
                        color = if (selected) TelemetryCyanBg else CarbonSurface,
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, if (selected) TelemetryCyan else HairlineBorder),
                        modifier = Modifier
                            .clickable { onSelectUniverse(universe) }
                            .testTag("universe_chip_${universe.name}")
                    ) {
                        Text(
                            text = universe.titleEn,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (selected) TelemetryCyan else MaterialTheme.colorScheme.onSurfaceVariant,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }
            }
            if (state.marketAssessment.condition == MarketCondition.DIVERGENCE) {
                Spacer(Modifier.height(8.dp))
                DivergenceAlertBanner(state.marketAssessment, isHindi)
            }
        }

        // D. QUICK ACCESS COMMAND PANEL
        item {
            SectionHeader(
                title = if (isHindi) "D. त्वरित एक्सेस" else "D. QUICK ACCESS",
                subtitle = if (isHindi) "ऑप्शंस चेन • चार्ट्स • स्कैनर • AI एनालिसिस • अलर्ट्स • जर्नल" else "Options Chain • Charts • Scanner • AI Analysis • Alerts • Journal"
            )
            Spacer(Modifier.height(8.dp))
            QuickAccessGrid(
                isHindi = isHindi,
                onOpenOptionsChain = onOpenOptionsChain,
                onOpenCharts = onOpenCommandCenter,
                onOpenScanner = onOpenBreakoutScanner,
                onOpenAiAnalysis = { onOpenMarketDecision(0) },
                onOpenSmartAlerts = onOpenSmartAlerts,
                onOpenJournal = onOpenTradingJournal,
                onOpenTradeConfirmation = onOpenTradeConfirmation,
                onOpenEconomicCalendar = onOpenEconomicCalendar,
                onOpenStopLossCalc = onOpenStopLossCalc,
                onOpenIntradayTips = onOpenIntradayTips,
                onOpenLiveMonitor = onOpenLiveMonitor
            )
        }

        // E. NIFTY 50 CE/PE INTRADAY OPTION ENGINE (Preserved — no separate screen hosts this card)
        item {
            NiftyOptionSignalCard(
                signal = state.niftySignalResult,
                state = state,
                isHindi = isHindi,
                onRefreshSignal = onRefreshNiftySignal
            )
        }

        // F. TOP MARKET MOVERS (Compact preview keeping stock quick-adds reachable)
        item {
            SectionHeader(
                title = if (isHindi) "F. टॉप मूवर्स (गेनर्स / लूज़र्स)" else "F. TOP MARKET MOVERS",
                subtitle = if (isHindi) "रीयल-टाइम ट्रैक किए गए NSE स्टॉक्स" else "Tracked NSE movers • Tap for deep chart",
                trailing = {
                    TextButton(
                        onClick = onOpenBreakoutScanner,
                        modifier = Modifier.testTag("open_full_scanner_btn")
                    ) {
                        Text(if (isHindi) "ब्रेकआउट स्कैनर" else "Scanner →", color = TelemetryCyan)
                    }
                }
            )
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = showGainers,
                    onClick = { showGainers = true },
                    shape = RoundedCornerShape(6.dp),
                    label = { Text(if (isHindi) "टॉप गेनर्स" else "Top Gainers") },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = BullishEmeraldBg,
                        selectedLabelColor = BullishEmerald,
                        containerColor = CarbonSurface
                    ),
                    modifier = Modifier.testTag("dashboard_gainers_tab")
                )
                FilterChip(
                    selected = !showGainers,
                    onClick = { showGainers = false },
                    shape = RoundedCornerShape(6.dp),
                    label = { Text(if (isHindi) "टॉप लूज़र्स" else "Top Losers") },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = BearishCrimsonBg,
                        selectedLabelColor = BearishCrimson,
                        containerColor = CarbonSurface
                    ),
                    modifier = Modifier.testTag("dashboard_losers_tab")
                )
            }
            Spacer(Modifier.height(6.dp))
            val listToShow = (if (showGainers) topGainers else topLosers).take(4)
            if (listToShow.isEmpty()) {
                EmptyTerminalHint(
                    if (state.isRefreshingMarket) "Fetching NSE constituent quotes..."
                    else "No stock quotes loaded yet. Tap Refresh above."
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    listToShow.forEach { stock ->
                        CompactMoverRow(
                            stock = stock,
                            onClick = { onOpenStockAnalysis(stock.symbol) },
                            onAdd = { onAddToWatchlist(stock) }
                        )
                    }
                }
            }
        }

        // G. INTRADAY OPPORTUNITIES (Preserved — state.intradaySignals via IntradaySignalCompactCard)
        item {
            SectionHeader(
                title = if (isHindi) "G. इंट्राडे ट्रेडिंग अवसर" else "G. INTRADAY OPPORTUNITIES",
                subtitle = if (isHindi) "EMA 9/21 + VWAP + RSI + MACD + वॉल्यूम संगम" else "Confluence signals • Risk-managed, never guaranteed",
                trailing = {
                    TextButton(
                        onClick = onOpenIntradayTips,
                        modifier = Modifier.testTag("view_all_signals_btn")
                    ) {
                        Text(if (isHindi) "लाइव टिप्स →" else "Live Tips →", color = TelemetryCyan)
                    }
                }
            )
            Spacer(Modifier.height(6.dp))
            val previewSignals = state.intradaySignals.take(4)
            if (previewSignals.isEmpty()) {
                EmptyTerminalHint(
                    if (isHindi) "सत्यापित और पूर्ण तकनीकी डेटा मिलने पर इंट्राडे सिग्नल दिखाई देंगे।"
                    else "Awaiting complete technical indicators (VWAP, EMA 9/21, RSI, MACD). Incomplete/stale data is suppressed."
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    previewSignals.forEach { sig ->
                        IntradaySignalCompactCard(
                            signal = sig,
                            isHindi = isHindi,
                            onClick = { onOpenStockAnalysis(sig.symbol) }
                        )
                    }
                }
            }
        }

        // H. INDIA-US POLICY ALERTS & GLOBAL INTEL (Preserved — entry point to GlobalIntelScreen)
        item {
            SectionHeader(
                title = if (isHindi) "H. नीतिगत अलर्ट्स और ग्लोबल इंटेल" else "H. POLICY ALERTS & GLOBAL INTEL",
                subtitle = "${state.newsActiveSources}/${state.newsTotalSources} verified feeds active"
            )
            Spacer(Modifier.height(6.dp))
            val topNews = state.officialNews.take(3)
            if (topNews.isEmpty()) {
                EmptyTerminalHint(state.newsError ?: "Syncing official PIB, RBI, SEBI, Federal Reserve & White House feeds...")
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    topNews.forEach { item ->
                        DashboardNewsCard(
                            news = item,
                            isHindi = isHindi,
                            onAnalyze = { onAnalyzeNews(item) },
                            onOpenSource = { onOpenUrl(item.sourceUrl) }
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CompactTelemetryHeader(
    tokenConfigured: Boolean,
    upstoxConnectionState: UpstoxConnectionState,
    lastTickMs: Long,
    tickAgeSeconds: Long?,
    decodedTickCount: Long,
    niftyQuote: IndexQuote?,
    bankNiftyQuote: IndexQuote?,
    upstoxNiftyLtp: Double?,
    upstoxBankNiftyLtp: Double?,
    marketSession: MarketSessionStatus,
    providerName: String,
    isRefreshing: Boolean,
    isHindi: Boolean,
    onRefresh: () -> Unit,
    onOpenGlobalSearch: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showDiagnostics by remember { mutableStateOf(false) }

    val effectiveStatusLabel = if (!tokenConfigured) {
        "NOT CONFIGURED"
    } else {
        upstoxConnectionState.name
    }

    val (accent, _) = when {
        !tokenConfigured -> NeutralSlate to Icons.Default.ErrorOutline
        upstoxConnectionState == UpstoxConnectionState.LIVE -> BullishEmerald to Icons.Default.CheckCircle
        upstoxConnectionState == UpstoxConnectionState.CONNECTED -> TelemetryCyan to Icons.Default.CheckCircle
        upstoxConnectionState == UpstoxConnectionState.CONNECTING ||
            upstoxConnectionState == UpstoxConnectionState.AUTHENTICATING -> TelemetryCyan to Icons.Default.Sync
        upstoxConnectionState == UpstoxConnectionState.STALE -> SaffronAmber to Icons.Default.Warning
        upstoxConnectionState == UpstoxConnectionState.UNAUTHORIZED ||
            upstoxConnectionState == UpstoxConnectionState.ERROR -> BearishCrimson to Icons.Default.ErrorOutline
        upstoxConnectionState == UpstoxConnectionState.MARKET_CLOSED -> TelemetryCyan to Icons.Default.CheckCircle
        else -> BearishCrimson to Icons.Default.ErrorOutline
    }

    val freshnessStatus = when {
        !tokenConfigured -> DataStatus.UNAVAILABLE
        upstoxConnectionState == UpstoxConnectionState.LIVE -> DataStatus.LIVE
        upstoxConnectionState == UpstoxConnectionState.STALE -> DataStatus.DELAYED
        upstoxConnectionState == UpstoxConnectionState.MARKET_CLOSED -> DataStatus.EOD
        else -> DataStatus.UNAVAILABLE
    }

    val (_, sessionAccent) = when (marketSession.phase) {
        MarketSessionPhase.LIVE_MARKET -> BullishEmeraldBg to BullishEmerald
        MarketSessionPhase.PRE_MARKET -> TelemetryCyanBg to TelemetryCyan
        MarketSessionPhase.POST_MARKET -> SaffronAmberBg to SaffronAmber
        MarketSessionPhase.WEEKEND, MarketSessionPhase.EXCHANGE_HOLIDAY -> BearishCrimsonBg to BearishCrimson
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // High-Density Responsive Telemetry Bar
        Surface(
            color = CarbonSurface,
            shape = RoundedCornerShape(8.dp),
            border = BorderStroke(1.dp, HairlineBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 10.dp, end = 2.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                // Left: Wrapping FlowRow prevents clipping on 320dp–360dp screens
                FlowRow(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    // Upstox Status Badge Pill
                    Surface(
                        color = ObsidianCanvas,
                        shape = RoundedCornerShape(6.dp),
                        border = BorderStroke(1.dp, accent.copy(alpha = 0.5f))
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(accent)
                            )
                            Text(
                                text = "UPSTOX $effectiveStatusLabel",
                                style = MaterialTheme.typography.labelSmall,
                                color = accent,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.testTag("upstox_dashboard_status_badge")
                            )
                        }
                    }

                    // Existing Freshness Status Badge
                    DataStatusBadge(status = freshnessStatus, isHindi = isHindi)

                    // Market Session Badge Pill
                    Surface(
                        color = ObsidianCanvas,
                        shape = RoundedCornerShape(6.dp),
                        border = BorderStroke(1.dp, sessionAccent.copy(alpha = 0.5f))
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                        ) {
                            Icon(
                                Icons.Default.Schedule,
                                contentDescription = null,
                                tint = sessionAccent,
                                modifier = Modifier.size(11.dp)
                            )
                            Text(
                                text = if (isHindi) marketSession.badgeLabelHi else marketSession.badgeLabelEn,
                                style = MaterialTheme.typography.labelSmall,
                                color = sessionAccent,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                // Right: Diagnostics Toggle & Refresh Controls (48dp touch targets)
                Row(
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = { showDiagnostics = !showDiagnostics },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            if (showDiagnostics) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = "Connection Diagnostics",
                            tint = if (showDiagnostics) TelemetryCyan else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    IconButton(
                        onClick = onRefresh,
                        enabled = !isRefreshing,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("refresh_market_button")
                    ) {
                        if (isRefreshing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = TelemetryCyan
                            )
                        } else {
                            Icon(
                                Icons.Default.Refresh,
                                contentDescription = "Refresh live market data",
                                tint = TelemetryCyan,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }

        // Expandable Detailed Diagnostics
        AnimatedVisibility(visible = showDiagnostics) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                UpstoxConnectionStatusCard(
                    tokenConfigured = tokenConfigured,
                    upstoxConnectionState = upstoxConnectionState,
                    lastTickMs = lastTickMs,
                    tickAgeSeconds = tickAgeSeconds,
                    decodedTickCount = decodedTickCount,
                    niftyQuote = niftyQuote,
                    bankNiftyQuote = bankNiftyQuote,
                    upstoxNiftyLtp = upstoxNiftyLtp,
                    upstoxBankNiftyLtp = upstoxBankNiftyLtp,
                    isRefreshing = isRefreshing,
                    isHindi = isHindi,
                    onRefresh = onRefresh
                )
                MarketSessionStatusCard(
                    session = marketSession,
                    isHindi = isHindi,
                    providerName = providerName
                )
            }
        }

        // Streamlined Global Search Bar
        Surface(
            color = CarbonSurface,
            shape = RoundedCornerShape(8.dp),
            border = BorderStroke(1.dp, TelemetryCyan.copy(alpha = 0.35f)),
            modifier = Modifier
                .fillMaxWidth()
                .height(38.dp)
                .clickable(onClick = onOpenGlobalSearch)
                .testTag("dashboard_global_search_bar")
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    Icons.Default.Search,
                    contentDescription = "Global Stock Search",
                    tint = TelemetryCyan,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = if (isHindi) {
                        "NSE, BSE, F&O, US शेयर (NVDA, AAPL), ETF खोजें..."
                    } else {
                        "Search NSE, BSE, F&O, US Stocks (NVDA, AAPL), ETFs..."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun IndexTerminalTile(
    quote: IndexQuote?,
    fallbackName: String,
    isHindi: Boolean,
    onClick: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val pct = quote?.changePercent
    val color = when {
        pct == null -> MaterialTheme.colorScheme.onSurfaceVariant
        pct >= 0 -> BullishEmerald
        else -> BearishCrimson
    }
    Card(
        colors = CardDefaults.cardColors(containerColor = CarbonSurface),
        border = BorderStroke(1.dp, if (pct != null && pct >= 0) BullishEmerald.copy(alpha = 0.35f) else if (pct != null && pct < 0) BearishCrimson.copy(alpha = 0.35f) else HairlineBorder),
        shape = RoundedCornerShape(8.dp),
        modifier = modifier.clickable(onClick = onClick)
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (quote != null) (if (isHindi) quote.nameHi else quote.nameEn) else fallbackName,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (quote != null) {
                    DataStatusBadge(quote.dataStatus, isHindi)
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = formatInrPrice(quote?.price),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onBackground,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = if (quote?.change != null && quote.changePercent != null) {
                    "${String.format(Locale.US, "%+.1f", quote.change)} (${formatSignedPct(quote.changePercent)})"
                } else {
                    "Feed unavailable"
                },
                style = MaterialTheme.typography.labelMedium,
                color = color,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
private fun MacroStripChip(macro: MacroQuote, isHindi: Boolean) {
    val pct = macro.changePercent
    val color = when {
        pct == null -> MaterialTheme.colorScheme.onSurfaceVariant
        pct >= 0 -> BullishEmerald
        else -> BearishCrimson
    }
    Surface(
        color = CarbonSurface,
        shape = RoundedCornerShape(6.dp),
        border = BorderStroke(1.dp, HairlineBorder)
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
            Text(
                text = if (isHindi) macro.labelHi else macro.labelEn,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "${macro.unit}${formatInrPrice(macro.price)}",
                    style = MaterialTheme.typography.labelLarge,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = formatSignedPct(pct),
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = color
                )
            }
        }
    }
}

@Composable
private fun BreadthStatColumn(label: String, value: String, sub: String, color: Color) {
    Column(horizontalAlignment = Alignment.Start) {
        Text(text = label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(text = value, style = MaterialTheme.typography.titleLarge, color = color, fontWeight = FontWeight.Bold)
        Text(text = sub, style = MaterialTheme.typography.labelSmall, color = color.copy(alpha = 0.85f))
    }
}

@Composable
private fun SectorHeatmapGrid(
    sectors: List<SectorMetrics>,
    isHindi: Boolean,
    onSectorClick: () -> Unit
) {
    if (sectors.isEmpty()) {
        EmptyTerminalHint("Loading 15 NSE sector constituents...")
        return
    }
    val rows = sectors.chunked(3)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        rows.forEach { rowItems ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                rowItems.forEach { sec ->
                    val intensity = (abs(sec.pctChange) / 3.0).coerceIn(0.18, 0.85).toFloat()
                    val tileColor = when {
                        sec.totalConstituents == 0 -> SlateCard
                        sec.pctChange > 0.05 -> BullishEmerald.copy(alpha = intensity * 0.42f)
                        sec.pctChange < -0.05 -> BearishCrimson.copy(alpha = intensity * 0.42f)
                        else -> SlateCard
                    }
                    val borderColor = when {
                        sec.pctChange > 0.05 -> BullishEmerald.copy(alpha = 0.55f)
                        sec.pctChange < -0.05 -> BearishCrimson.copy(alpha = 0.55f)
                        else -> HairlineBorder
                    }
                    val textColor = when {
                        sec.pctChange > 0.05 -> BullishEmerald
                        sec.pctChange < -0.05 -> BearishCrimson
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    Surface(
                        color = tileColor,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, borderColor),
                        modifier = Modifier
                            .weight(1f)
                            .clickable(onClick = onSectorClick)
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 9.dp)
                        ) {
                            Text(
                                text = sec.sector.shortName,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = formatSignedPct(sec.pctChange),
                                style = MaterialTheme.typography.labelLarge,
                                color = textColor,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "${sec.upCount}↑ ${sec.downCount}↓",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                repeat(3 - rowItems.size) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun CompactMoverRow(
    stock: StockQuote,
    onClick: () -> Unit = {},
    onAdd: () -> Unit
) {
    val isUp = stock.changePercent >= 0
    val color = if (isUp) BullishEmerald else BearishCrimson
    Surface(
        color = CarbonSurface,
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, HairlineBorder),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${stock.shortSymbol} • ${stock.primarySector.shortName}",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Vol ${formatCompactVolume(stock.volume)} • RSI ${stock.technicals.rsi14?.let { String.format(Locale.US, "%.0f", it) } ?: "—"} • VWAP ₹${formatInrPrice(stock.technicals.vwap)}",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = "₹${formatInrPrice(stock.price)}",
                    style = MaterialTheme.typography.labelLarge,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = formatSignedPct(stock.changePercent),
                    style = MaterialTheme.typography.labelMedium,
                    fontFamily = FontFamily.Monospace,
                    color = color,
                    fontWeight = FontWeight.Bold
                )
            }
            IconButton(
                onClick = onAdd,
                modifier = Modifier.size(48.dp)
            ) {
                Icon(
                    Icons.Default.Add,
                    contentDescription = "Add ${stock.shortSymbol} to watchlist",
                    tint = TelemetryCyan,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
fun IntradaySignalCompactCard(
    signal: IntradaySignal,
    isHindi: Boolean,
    onClick: (() -> Unit)? = null
) {
    val (bg, accent) = when (signal.action) {
        SignalAction.BUY -> BullishEmeraldBg to BullishEmerald
        SignalAction.SELL -> BearishCrimsonBg to BearishCrimson
        SignalAction.WAIT -> SlateCard to SaffronAmber
    }
    Card(
        colors = CardDefaults.cardColors(containerColor = CarbonSurface),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.5f)),
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${signal.shortSymbol} • ${signal.sectorName}",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "LTP ₹${formatInrPrice(signal.currentPrice)} • R:R ${signal.riskRewardRatio} • Conf ${signal.confidenceScore}%",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Surface(
                    color = bg,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, accent)
                ) {
                    Text(
                        text = if (isHindi) signal.action.labelHi else signal.action.labelEn,
                        style = MaterialTheme.typography.labelSmall,
                        color = accent,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            if (signal.action != SignalAction.WAIT && signal.entryZoneLow != null && signal.stopLoss != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    SignalLevelMini("Entry", "₹${formatInrPrice(signal.entryZoneLow)}", TelemetryCyan)
                    SignalLevelMini("Stop Loss", "₹${formatInrPrice(signal.stopLoss)}", BearishCrimson)
                    SignalLevelMini("Target 1", "₹${formatInrPrice(signal.target1)}", BullishEmerald)
                    SignalLevelMini("Target 2", "₹${formatInrPrice(signal.target2)}", BullishEmerald)
                }
            }

            Text(
                text = signal.supportingIndicators.joinToString(" • "),
                style = MaterialTheme.typography.labelSmall,
                color = TelemetryCyan
            )
            Text(
                text = if (isHindi) signal.explanationHi else signal.explanationEn,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun SignalLevelMini(label: String, value: String, color: Color) {
    Column {
        Text(text = label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(text = value, style = MaterialTheme.typography.labelMedium, fontFamily = FontFamily.Monospace, color = color, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun DashboardNewsCard(
    news: OfficialNewsItem,
    isHindi: Boolean,
    onAnalyze: () -> Unit,
    onOpenSource: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = CarbonSurface),
        border = BorderStroke(1.dp, HairlineBorder),
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    if (news.isOfficialVerified) {
                        Icon(
                            Icons.Default.Verified,
                            contentDescription = "Verified official source",
                            tint = BullishEmerald,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                    }
                    Text(
                        text = "${news.sourceName} • ${news.publishedTimeDisplay}",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (news.isOfficialVerified) BullishEmerald else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                SentimentPill(news.quickSentiment, isHindi)
            }
            Text(
                text = news.title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    color = SaffronAmberBg,
                    shape = RoundedCornerShape(6.dp)
                ) {
                    Text(
                        text = "#${news.dimension.number} ${if (isHindi) news.dimension.titleHi else news.dimension.titleEn}",
                        style = MaterialTheme.typography.labelSmall,
                        color = SaffronAmber,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(
                        onClick = onOpenSource,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Icon(Icons.Default.OpenInNew, contentDescription = null, modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.width(4.dp))
                        Text("Source", style = MaterialTheme.typography.labelSmall)
                    }
                    TextButton(
                        onClick = onAnalyze,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(14.dp), tint = TelemetryCyan)
                        Spacer(Modifier.width(4.dp))
                        Text(if (isHindi) "AI विश्लेषण" else "AI Impact", style = MaterialTheme.typography.labelSmall, color = TelemetryCyan)
                    }
                }
            }
        }
    }
}

@Composable
private fun AiMarketDecisionSummaryCard(
    decision: MarketDecisionSnapshot?,
    isHindi: Boolean,
    onOpenDecision: () -> Unit,
    onOpenFactors: () -> Unit,
    onOpenBacktest: () -> Unit,
    onOpenFiiDii: () -> Unit
) {
    val activeFactorsCount = decision?.factors?.count { it.isAvailable } ?: 0
    val missingFactorsCount = decision?.factors?.count { !it.isAvailable } ?: 15
    val hasValidData = decision != null && !decision.isInsufficientData

    val (directionLabel, directionColor) = when {
        decision == null -> (if (isHindi) "डेटा लोड हो रहा है..." else "INITIALIZING INTELLIGENCE") to TelemetryCyan
        decision.isInsufficientData -> (if (isHindi) "अपर्याप्त डेटा (WAIT)" else "INSUFFICIENT DATA (WAIT)") to SaffronAmber
        decision.bullishProbability >= 55 -> (if (isHindi) "तेजी का रुझान (BULLISH)" else "BULLISH BIAS") to BullishEmerald
        decision.bearishProbability >= 55 -> (if (isHindi) "मंदी का रुझान (BEARISH)" else "BEARISH BIAS") to BearishCrimson
        else -> (if (isHindi) "साइडवेज़ / दायरे में (SIDEWAYS)" else "SIDEWAYS / RANGEBOUND") to SaffronAmber
    }

    val confidenceText = if (hasValidData) {
        val maxProb = maxOf(decision.bullishProbability, decision.bearishProbability, decision.sidewaysProbability)
        "$maxProb% Confidence"
    } else {
        if (isHindi) "कॉन्फिडेंस: लाइव डेटा आवश्यक" else "Confidence: Awaiting LIVE Data"
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = CarbonSurface),
        border = BorderStroke(1.2.dp, TelemetryCyan.copy(alpha = 0.55f)),
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenDecision)
            .testTag("dashboard_ai_decision_card")
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // Header Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = TelemetryCyan, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Column {
                        Text(
                            text = if (isHindi) "AI मार्केट डिसीजन मेकर" else "AI MARKET INTELLIGENCE TERMINAL",
                            style = MaterialTheme.typography.titleSmall,
                            color = TelemetryCyan,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = decision?.generatedAtIst ?: "15-Factor Grouped Model • Zero Hallucination",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                TextButton(
                    onClick = onOpenDecision,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    modifier = Modifier.testTag("open_full_decision_maker_btn")
                ) {
                    Text(if (isHindi) "पूर्ण विश्लेषण →" else "Full View →", color = SaffronAmber, style = MaterialTheme.typography.labelMedium)
                }
            }

            // Direction & Confidence Institutional Banner
            Surface(
                color = ObsidianCanvas,
                shape = RoundedCornerShape(6.dp),
                border = BorderStroke(1.dp, directionColor.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 9.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(directionColor)
                            )
                            Text(
                                text = directionLabel,
                                style = MaterialTheme.typography.titleSmall,
                                color = directionColor,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Text(
                            text = decision?.intradayMarketDirection ?: if (decision?.isInsufficientData == true) "Standby — Awaiting Independent Factor Confluence" else "Evaluating Market Structure...",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Surface(
                        color = if (hasValidData) BullishEmeraldBg else SaffronAmberBg,
                        shape = RoundedCornerShape(6.dp),
                        border = BorderStroke(1.dp, if (hasValidData) BullishEmerald.copy(alpha = 0.6f) else SaffronAmber.copy(alpha = 0.6f))
                    ) {
                        Text(
                            text = confidenceText,
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = if (hasValidData) BullishEmerald else SaffronAmber,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                        )
                    }
                }
            }

            // Factor Count & Availability Telemetry Strip
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(modifier = Modifier.size(6.dp).clip(RoundedCornerShape(2.dp)).background(if (activeFactorsCount > 0) BullishEmerald else NeutralSlate))
                    Text(
                        text = "$activeFactorsCount / 15 Factors Available",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(modifier = Modifier.size(6.dp).clip(RoundedCornerShape(2.dp)).background(if (missingFactorsCount > 0) SaffronAmber else NeutralSlate))
                    Text(
                        text = "$missingFactorsCount Missing / EOD",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = if (missingFactorsCount > 0) SaffronAmber else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Probability Segmented Bar OR Visually Complete STANDBY / INSUFFICIENT DATA Panel (Zero Invented Probabilities)
            if (decision != null && !decision.isInsufficientData) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(ObsidianCanvas)
                ) {
                    if (decision.bullishProbability > 0) {
                        Box(Modifier.weight(decision.bullishProbability.toFloat()).fillMaxHeight().background(BullishEmerald))
                    }
                    if (decision.sidewaysProbability > 0) {
                        Box(Modifier.weight(decision.sidewaysProbability.toFloat()).fillMaxHeight().background(SaffronAmber))
                    }
                    if (decision.bearishProbability > 0) {
                        Box(Modifier.weight(decision.bearishProbability.toFloat()).fillMaxHeight().background(BearishCrimson))
                    }
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Bullish ${decision.bullishProbability}%", style = MaterialTheme.typography.labelMedium, fontFamily = FontFamily.Monospace, color = BullishEmerald, fontWeight = FontWeight.Bold)
                    Text("Sideways ${decision.sidewaysProbability}%", style = MaterialTheme.typography.labelMedium, fontFamily = FontFamily.Monospace, color = SaffronAmber, fontWeight = FontWeight.Bold)
                    Text("Bearish ${decision.bearishProbability}%", style = MaterialTheme.typography.labelMedium, fontFamily = FontFamily.Monospace, color = BearishCrimson, fontWeight = FontWeight.Bold)
                }

                // Compact BUY CE / BUY PE / WAIT strip (Strictly Engine-Driven)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    decision.tradingDecisions.forEach { sig ->
                        val (bg, fg) = when (sig.action) {
                            OptionDecisionAction.BUY_CE -> BullishEmeraldBg to BullishEmerald
                            OptionDecisionAction.BUY_PE -> BearishCrimsonBg to BearishCrimson
                            OptionDecisionAction.WAIT -> SaffronAmberBg to SaffronAmber
                        }
                        Surface(
                            color = bg,
                            shape = RoundedCornerShape(6.dp),
                            border = BorderStroke(1.dp, fg.copy(alpha = 0.5f)),
                            modifier = Modifier.weight(1f)
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 5.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(sig.instrument, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurface, maxLines = 1)
                                Text(sig.action.labelEn, style = MaterialTheme.typography.labelMedium, fontFamily = FontFamily.Monospace, color = fg, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            } else {
                // Visually Complete STANDBY / INSUFFICIENT DATA Panel (No fabricated/baseline probabilities or actionable signals)
                Surface(
                    color = ObsidianCanvas,
                    shape = RoundedCornerShape(6.dp),
                    border = BorderStroke(1.dp, SaffronAmber.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (isHindi) "प्रोबेबिलिटी इंजन: स्टैंडबाय" else "PROBABILITY ENGINE: STANDBY",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                color = SaffronAmber
                            )
                            Surface(
                                color = SaffronAmberBg,
                                shape = RoundedCornerShape(4.dp),
                                border = BorderStroke(1.dp, SaffronAmber.copy(alpha = 0.5f))
                            ) {
                                Text(
                                    text = if (isHindi) "WAIT (सक्रिय गेट)" else "WAIT (SAFETY GATE)",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    color = SaffronAmber,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }

                        // Neutral unpopulated telemetry bar (zero invented percentages)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            repeat(3) {
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(6.dp)
                                        .clip(RoundedCornerShape(3.dp))
                                        .background(SlateCard)
                                )
                            }
                        }

                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Bullish: —", style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace, color = NeutralSlate)
                            Text("Sideways: —", style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace, color = NeutralSlate)
                            Text("Bearish: —", style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace, color = NeutralSlate)
                        }

                        Text(
                            text = if (isHindi) {
                                "एक्जीक्यूशन गेट: BUY CE / BUY PE लॉक्ड • सत्यापित लाइव फैक्टर संगम प्रतीक्षित"
                            } else {
                                "Execution Gate: BUY CE / BUY PE locked until verified live factor confluence"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Quick-action bar to modules
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(
                    selected = false,
                    onClick = onOpenFactors,
                    shape = RoundedCornerShape(6.dp),
                    label = { Text("15 Factors", style = MaterialTheme.typography.labelSmall) },
                    modifier = Modifier.testTag("quick_15_factors_btn")
                )
                FilterChip(
                    selected = false,
                    onClick = onOpenFiiDii,
                    shape = RoundedCornerShape(6.dp),
                    label = { Text("FII / DII", style = MaterialTheme.typography.labelSmall) },
                    modifier = Modifier.testTag("quick_fiidii_btn")
                )
                FilterChip(
                    selected = false,
                    onClick = onOpenBacktest,
                    shape = RoundedCornerShape(6.dp),
                    label = { Text("Backtest", style = MaterialTheme.typography.labelSmall) },
                    modifier = Modifier.testTag("quick_backtest_btn")
                )
            }
        }
    }
}

@Composable
private fun QuickMarketInfoGrid(
    state: TerminalUiState,
    isHindi: Boolean,
    onOpenBreadth: () -> Unit,
    onOpenFiiDii: () -> Unit,
    onOpenOptionsChain: () -> Unit,
    onOpenSectorScanner: () -> Unit
) {
    val selectedBreadth = state.breadthByUniverse[state.selectedUniverse]
    val vixDisplay = resolveDashboardIndiaVixDisplay(
        indices = state.indices,
        macroQuotes = state.macroQuotes
    )
    val fiiDii = state.fiiDiiFlow
    val sectors = state.sectorMetrics.filter { it.totalConstituents > 0 }
    val leadingSector = sectors.firstOrNull()
    val laggingSector = sectors.lastOrNull()

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Row 1: Breadth + VIX
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // Tile 1: Market Breadth (navigates to Breadth & Sectors screen)
            Surface(
                color = CarbonSurface,
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(1.dp, HairlineBorder),
                modifier = Modifier
                    .weight(1f)
                    .clickable(onClick = onOpenBreadth)
            ) {
                Column(modifier = Modifier.padding(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (isHindi) "मार्केट ब्रेड्थ" else "Market Breadth",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (selectedBreadth != null) {
                            Spacer(Modifier.width(4.dp))
                            DataStatusBadge(selectedBreadth.dataStatus, isHindi)
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = when {
                            selectedBreadth == null -> "—"
                            selectedBreadth.dataStatus == DataStatus.UNAVAILABLE || selectedBreadth.dataStatus == DataStatus.STALE ->
                                "Coverage ${selectedBreadth.trackedCount}/${selectedBreadth.officialCount}"
                            else -> "${selectedBreadth.advancing}↑ / ${selectedBreadth.declining}↓"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        color = if ((selectedBreadth?.advancing ?: 0) >= (selectedBreadth?.declining ?: 0)) BullishEmerald else BearishCrimson
                    )
                    Text(
                        text = selectedBreadth?.let { "A/D ${String.format(Locale.US, "%.2f", it.adRatio)} • ${it.universe.titleEn} • ${it.trackedCount}/${it.officialCount} tracked" } ?: "Calculating...",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Tile 2: India VIX
            Surface(
                color = CarbonSurface,
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(1.dp, HairlineBorder),
                modifier = Modifier.weight(1f)
            ) {
                Column(modifier = Modifier.padding(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (isHindi) "इंडिया VIX" else "India VIX",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        DataStatusBadge(vixDisplay.status, isHindi)
                    }
                    Spacer(Modifier.height(4.dp))
                    val vixPrice = vixDisplay.price
                    val vixColor = when {
                        vixPrice == null -> MaterialTheme.colorScheme.onSurface
                        vixPrice > 18.0 -> BearishCrimson
                        vixPrice < 13.0 -> BullishEmerald
                        else -> SaffronAmber
                    }
                    Text(
                        text = vixPrice?.let { String.format(Locale.US, "%.2f", it) } ?: "DATA NOT AVAILABLE",
                        style = MaterialTheme.typography.titleMedium,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        color = vixColor
                    )
                    Text(
                        text = if (vixDisplay.isAvailable && vixDisplay.changePercent != null) {
                            "${formatSignedPct(vixDisplay.changePercent)} • ${if ((vixPrice ?: 14.0) > 18.0) "Elevated" else "Normal"}"
                        } else {
                            "Volatility Risk"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Row 2: FII/DII + Options PCR
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // Tile 3: FII / DII Flow
            Surface(
                color = CarbonSurface,
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(1.dp, HairlineBorder),
                modifier = Modifier
                    .weight(1f)
                    .clickable(onClick = onOpenFiiDii)
            ) {
                Column(modifier = Modifier.padding(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (isHindi) "FII / DII कैश" else "FII / DII Cash",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Spacer(Modifier.width(4.dp))
                        DataStatusBadge(fiiDii?.dataStatus ?: DataStatus.EOD, isHindi)
                    }
                    Spacer(Modifier.height(4.dp))
                    val fiiNet = fiiDii?.fiiNetCrore
                    val diiNet = fiiDii?.diiNetCrore
                    Text(
                        text = if (fiiNet != null) "FII: ₹${String.format(Locale.US, "%+,.0f", fiiNet)} Cr" else "FII: Not connected",
                        style = MaterialTheme.typography.titleSmall,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        color = if ((fiiNet ?: 0.0) >= 0) BullishEmerald else BearishCrimson
                    )
                    Text(
                        text = if (diiNet != null) "DII: ₹${String.format(Locale.US, "%+,.0f", diiNet)} Cr" else "DII: Not connected",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Tile 4: Option Chain Status
            val optionsTile = resolveDashboardOptionsTileDisplay(state.niftyDerivatives)
            Surface(
                color = CarbonSurface,
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(1.dp, HairlineBorder),
                modifier = Modifier
                    .weight(1f)
                    .clickable(onClick = onOpenOptionsChain)
            ) {
                Column(modifier = Modifier.padding(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (isHindi) "ऑप्शन चेन (PCR)" else "Options (PCR)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Spacer(Modifier.width(4.dp))
                        DataStatusBadge(optionsTile.status, isHindi)
                    }
                    Spacer(Modifier.height(4.dp))
                    val pcr = optionsTile.pcr
                    val maxPain = optionsTile.maxPainStrike
                    Text(
                        text = if (pcr != null) "PCR ${String.format(Locale.US, "%.2f", pcr)}" else "PCR: —",
                        style = MaterialTheme.typography.titleSmall,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        color = when {
                            pcr == null -> MaterialTheme.colorScheme.onSurfaceVariant
                            pcr >= 1.0 -> BullishEmerald
                            else -> BearishCrimson
                        }
                    )
                    Text(
                        text = if (maxPain != null) "Max Pain: ${String.format(Locale.US, "%,.0f", maxPain)}" else "Live Upstox F&O",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Row 3: Sector Performance Bar
        Surface(
            color = CarbonSurface,
            shape = RoundedCornerShape(8.dp),
            border = BorderStroke(1.dp, HairlineBorder),
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onOpenSectorScanner)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (isHindi) "सेक्टर प्रदर्शन (टॉप बनाम कमजोर)" else "Sector Performance (Lead vs Lag)",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        leadingSector?.let {
                            Text(
                                text = "Top: ${it.sector.shortName} ${formatSignedPct(it.pctChange)}",
                                style = MaterialTheme.typography.labelMedium,
                                fontFamily = FontFamily.Monospace,
                                color = BullishEmerald,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                        }
                        laggingSector?.let {
                            Text(
                                text = "Lag: ${it.sector.shortName} ${formatSignedPct(it.pctChange)}",
                                style = MaterialTheme.typography.labelMedium,
                                fontFamily = FontFamily.Monospace,
                                color = BearishCrimson,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                        }
                    }
                }
                Text(
                    text = if (isHindi) "15 सेक्टर्स →" else "15 Sectors →",
                    style = MaterialTheme.typography.labelSmall,
                    color = TelemetryCyan
                )
            }
        }
    }
}

@Composable
private fun QuickAccessGrid(
    isHindi: Boolean,
    onOpenOptionsChain: () -> Unit,
    onOpenCharts: () -> Unit,
    onOpenScanner: () -> Unit,
    onOpenAiAnalysis: () -> Unit,
    onOpenSmartAlerts: () -> Unit,
    onOpenJournal: () -> Unit,
    onOpenTradeConfirmation: () -> Unit,
    onOpenEconomicCalendar: () -> Unit,
    onOpenStopLossCalc: () -> Unit,
    onOpenIntradayTips: () -> Unit,
    onOpenLiveMonitor: () -> Unit
) {
    val primaryCommands = listOf(
        Triple(if (isHindi) "ऑप्शंस चेन" else "Options Chain", Icons.Default.TableChart, onOpenOptionsChain to "quick_access_options_chain"),
        Triple(if (isHindi) "एडवांस्ड चार्ट्स" else "Advanced Charts", Icons.Default.ShowChart, onOpenCharts to "quick_access_charts"),
        Triple(if (isHindi) "स्टॉक स्कैनर" else "Stock Scanner", Icons.Default.Search, onOpenScanner to "quick_access_scanner"),
        Triple(if (isHindi) "AI मार्केट एनालिसिस" else "AI Market Analysis", Icons.Default.AutoAwesome, onOpenAiAnalysis to "quick_access_ai_analysis"),
        Triple(if (isHindi) "स्मार्ट अलर्ट्स" else "Smart Alerts", Icons.Default.NotificationsActive, onOpenSmartAlerts to "quick_access_smart_alerts"),
        Triple(if (isHindi) "ट्रेड जर्नल" else "Trade Journal", Icons.Default.MenuBook, onOpenJournal to "quick_access_journal")
    )

    val secondaryCommands = listOf(
        Triple(if (isHindi) "ट्रेड कन्फर्म" else "Trade Confirm", Icons.Default.VerifiedUser, onOpenTradeConfirmation to "quick_access_trade_confirm"),
        Triple(if (isHindi) "SL कैलकुलेटर" else "SL Calc", Icons.Default.Calculate, onOpenStopLossCalc to "quick_access_sl_calc"),
        Triple(if (isHindi) "कैलेंडर" else "Calendar", Icons.Default.CalendarMonth, onOpenEconomicCalendar to "quick_access_calendar"),
        Triple(if (isHindi) "लाइव टिप्स" else "Intraday Tips", Icons.Default.Bolt, onOpenIntradayTips to "quick_access_tips"),
        Triple(if (isHindi) "लाइव मॉनिटर" else "Live Monitor", Icons.Default.MonitorHeart, onOpenLiveMonitor to "quick_access_live_monitor")
    )

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        primaryCommands.chunked(3).forEach { row ->
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { (label, icon, actionAndTag) ->
                    val (action, tag) = actionAndTag
                    Surface(
                        color = CarbonSurface,
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, HairlineBorder),
                        modifier = Modifier
                            .weight(1f)
                            .clickable(onClick = action)
                            .testTag(tag)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 10.dp, horizontal = 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Icon(icon, contentDescription = label, tint = TelemetryCyan, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.height(5.dp))
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(secondaryCommands) { (label, icon, actionAndTag) ->
                val (action, tag) = actionAndTag
                Surface(
                    color = SlateCard,
                    shape = RoundedCornerShape(6.dp),
                    border = BorderStroke(1.dp, HairlineBorder),
                    modifier = Modifier
                        .clickable(onClick = action)
                        .testTag(tag)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(icon, contentDescription = label, tint = TelemetryCyan, modifier = Modifier.size(14.dp))
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MarketSessionStatusCard(
    session: MarketSessionStatus,
    isHindi: Boolean,
    providerName: String
) {
    val (bg, accent) = when (session.phase) {
        MarketSessionPhase.LIVE_MARKET -> BullishEmeraldBg to BullishEmerald
        MarketSessionPhase.PRE_MARKET -> TelemetryCyanBg to TelemetryCyan
        MarketSessionPhase.POST_MARKET -> SaffronAmberBg to SaffronAmber
        MarketSessionPhase.WEEKEND, MarketSessionPhase.EXCHANGE_HOLIDAY -> BearishCrimsonBg to BearishCrimson
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = SlateCard),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.5f)),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("market_session_status_card")
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Default.Schedule, contentDescription = null, tint = accent, modifier = Modifier.size(16.dp))
                    Text(
                        text = if (isHindi) session.titleHi else session.titleEn,
                        style = MaterialTheme.typography.labelLarge,
                        color = accent,
                        fontWeight = FontWeight.Bold
                    )
                }
                Surface(
                    color = bg,
                    shape = RoundedCornerShape(6.dp),
                    border = BorderStroke(1.dp, accent.copy(alpha = 0.6f))
                ) {
                    Text(
                        text = if (isHindi) session.badgeLabelHi else session.badgeLabelEn,
                        style = MaterialTheme.typography.labelSmall,
                        color = accent,
                        fontWeight = FontWeight.ExtraBold,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                    )
                }
            }
            Text(
                text = if (isHindi) session.subtitleHi else session.subtitleEn,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "IST: ${session.currentIstFormatted}",
                    style = MaterialTheme.typography.labelSmall,
                    color = TelemetryCyan
                )
                Text(
                    text = "Next Session: ${session.nextTradingSessionLabel}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                text = "Last Trading Day: ${session.lastTradingDayLabel} • Source: $providerName",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun IntradaySuiteLauncherCard(
    state: TerminalUiState,
    isHindi: Boolean,
    onOpenCommandCenter: () -> Unit,
    onOpenTradeConfirmation: () -> Unit,
    onOpenOptionsChain: () -> Unit,
    onOpenBreakoutScanner: () -> Unit,
    onOpenStopLossCalc: () -> Unit,
    onOpenEconomicCalendar: () -> Unit,
    onOpenTradingJournal: () -> Unit,
    onOpenSmartAlerts: () -> Unit,
    onOpenIntradayTips: () -> Unit = {},
    onOpenLiveMonitor: () -> Unit = {}
) {
    val cc = state.commandCenter
    val breakoutsCount = state.breakoutItems.size
    val confirmedCount = state.tradeConfirmations.count { it.stage == com.example.domain.model.TradeConfirmationStage.CONFIRMED }
    val actionableTipsCount = state.intradayTips.count { it.action != IntradayTipAction.WAIT }

    Card(
        colors = CardDefaults.cardColors(containerColor = CarbonSurface),
        border = BorderStroke(1.dp, SaffronAmber.copy(alpha = 0.45f)),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("intraday_suite_launcher_card")
    ) {
        Column(modifier = Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (isHindi) "GLOBALMARKET IQ इंट्राडे सूट" else "GLOBALMARKET IQ INTRADAY SUITE",
                        style = MaterialTheme.typography.titleSmall,
                        color = SaffronAmber,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = cc?.let {
                            "${if (isHindi) it.status.labelHi else it.status.labelEn} • $actionableTipsCount tips • $breakoutsCount breakouts • $confirmedCount confirmed"
                        } ?: "Intraday Tips • Live Monitor • Options Chain • Breakouts",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                TextButton(
                    onClick = onOpenCommandCenter,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    modifier = Modifier.testTag("suite_open_cockpit_btn")
                ) {
                    Text(if (isHindi) "कॉकपिट →" else "Cockpit →", color = TelemetryCyan, style = MaterialTheme.typography.labelMedium)
                }
            }

            // Highlighted New Pro Row: Intraday Tips Monitor & Live Trade Monitor
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(
                    color = BullishEmeraldBg.copy(alpha = 0.55f),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, BullishEmerald.copy(alpha = 0.6f)),
                    modifier = Modifier
                        .weight(1f)
                        .clickable(onClick = onOpenIntradayTips)
                        .testTag("tile_intraday_tips_monitor")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Default.ShowChart, contentDescription = "Intraday Tips", tint = BullishEmerald, modifier = Modifier.size(18.dp))
                        Column {
                            Text(
                                text = if (isHindi) "इंट्राडे टिप्स" else "Intraday Tips",
                                style = MaterialTheme.typography.labelMedium,
                                color = BullishEmerald,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "$actionableTipsCount active / ${state.intradayTips.size} tracked",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                Surface(
                    color = TelemetryCyanBg.copy(alpha = 0.6f),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, TelemetryCyan.copy(alpha = 0.6f)),
                    modifier = Modifier
                        .weight(1f)
                        .clickable(onClick = onOpenLiveMonitor)
                        .testTag("tile_live_trade_monitor")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Default.MonitorHeart, contentDescription = "Live Trade Monitor", tint = TelemetryCyan, modifier = Modifier.size(18.dp))
                        Column {
                            Text(
                                text = if (isHindi) "लाइव ट्रेड मॉनिटर" else "Live Monitor",
                                style = MaterialTheme.typography.labelMedium,
                                color = TelemetryCyan,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Trailing SL • P/L • Alerts",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SuiteActionTile(
                    icon = Icons.Default.GridView,
                    label = if (isHindi) "कमांड सेंटर" else "Command",
                    accent = SaffronAmber,
                    tag = "tile_command_center",
                    onClick = onOpenCommandCenter,
                    modifier = Modifier.weight(1f)
                )
                SuiteActionTile(
                    icon = Icons.Default.VerifiedUser,
                    label = if (isHindi) "कन्फर्मेशन" else "Confirm",
                    accent = BullishEmerald,
                    tag = "tile_trade_confirm",
                    onClick = onOpenTradeConfirmation,
                    modifier = Modifier.weight(1f)
                )
                SuiteActionTile(
                    icon = Icons.Default.TableChart,
                    label = if (isHindi) "ऑप्शन चेन" else "Options",
                    accent = TelemetryCyan,
                    tag = "tile_options_chain",
                    onClick = onOpenOptionsChain,
                    modifier = Modifier.weight(1f)
                )
                SuiteActionTile(
                    icon = Icons.Default.Bolt,
                    label = if (isHindi) "ब्रेकआउट" else "Breakouts",
                    accent = BullishEmerald,
                    tag = "tile_breakout_scanner",
                    onClick = onOpenBreakoutScanner,
                    modifier = Modifier.weight(1f)
                )
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SuiteActionTile(
                    icon = Icons.Default.Calculate,
                    label = if (isHindi) "SL कैल्क" else "SL Calc",
                    accent = TelemetryCyan,
                    tag = "tile_sl_calc",
                    onClick = onOpenStopLossCalc,
                    modifier = Modifier.weight(1f)
                )
                SuiteActionTile(
                    icon = Icons.Default.CalendarMonth,
                    label = if (isHindi) "कैलेंडर" else "Calendar",
                    accent = SaffronAmber,
                    tag = "tile_econ_calendar",
                    onClick = onOpenEconomicCalendar,
                    modifier = Modifier.weight(1f)
                )
                SuiteActionTile(
                    icon = Icons.Default.MenuBook,
                    label = if (isHindi) "जर्नल" else "Journal",
                    accent = BullishEmerald,
                    tag = "tile_trading_journal",
                    onClick = onOpenTradingJournal,
                    modifier = Modifier.weight(1f)
                )
                SuiteActionTile(
                    icon = Icons.Default.NotificationsActive,
                    label = if (isHindi) "स्मार्ट अलर्ट" else "Alerts",
                    accent = BearishCrimson,
                    tag = "tile_smart_alerts",
                    onClick = onOpenSmartAlerts,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun SuiteActionTile(
    icon: ImageVector,
    label: String,
    accent: Color,
    tag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = SlateCard,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.35f)),
        modifier = modifier
            .height(58.dp)
            .clickable(onClick = onClick)
            .testTag(tag)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 4.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(icon, contentDescription = label, tint = accent, modifier = Modifier.size(18.dp))
            Spacer(Modifier.height(4.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun EmptyTerminalHint(message: String) {
    Surface(
        color = CarbonSurface,
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, HairlineBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(14.dp)
        )
    }
}

@Composable
fun NiftyOptionSignalCard(
    signal: NiftySignalResult?,
    state: TerminalUiState = TerminalUiState(),
    isHindi: Boolean,
    onRefreshSignal: () -> Unit = {}
) {
    val connBadgeLabel = when {
        state.upstoxTokenClearFailed -> "CLEAR FAILED — RETRY"
        !state.upstoxTokenConfigured -> "NOT CONFIGURED"
        else -> state.upstoxConnectionState.name
    }
    val connAccent = when {
        state.upstoxTokenClearFailed -> BearishCrimson
        !state.upstoxTokenConfigured -> MaterialTheme.colorScheme.onSurfaceVariant
        state.upstoxConnectionState == UpstoxConnectionState.LIVE -> BullishEmerald
        state.upstoxConnectionState == UpstoxConnectionState.CONNECTED -> TelemetryCyan
        state.upstoxConnectionState == UpstoxConnectionState.STALE ||
            state.upstoxConnectionState == UpstoxConnectionState.CONNECTING ||
            state.upstoxConnectionState == UpstoxConnectionState.AUTHENTICATING -> SaffronAmber
        state.upstoxConnectionState == UpstoxConnectionState.UNAUTHORIZED ||
            state.upstoxConnectionState == UpstoxConnectionState.ERROR -> BearishCrimson
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = CarbonSurface),
        border = BorderStroke(
            1.2.dp,
            when (signal?.action) {
                NiftySignalAction.BUY_CE -> BullishEmerald.copy(alpha = 0.65f)
                NiftySignalAction.BUY_PE -> BearishCrimson.copy(alpha = 0.65f)
                else -> TelemetryCyan.copy(alpha = 0.5f)
            }
        ),
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("nifty_option_signal_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Icon(
                        imageVector = Icons.Default.Bolt,
                        contentDescription = null,
                        tint = when (signal?.action) {
                            NiftySignalAction.BUY_CE -> BullishEmerald
                            NiftySignalAction.BUY_PE -> BearishCrimson
                            else -> TelemetryCyan
                        },
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Column {
                        Text(
                            text = if (isHindi) "NIFTY 50 लाइव डेटा एवं सिग्नल इंजन" else "NIFTY 50 LIVE DATA & SIGNAL ENGINE",
                            style = MaterialTheme.typography.titleSmall,
                            color = TelemetryCyan,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = if (isHindi) "15m ट्रेंड पुष्टि • 3m एंट्री/एग्जिट • CE/PE" else "15m Trend • 3m Confirmed Close • UPSTOX V3 Ticks",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (signal != null) {
                        DataStatusBadge(
                            status = signal.dataStatus,
                            isHindi = isHindi
                        )
                    }
                    IconButton(
                        onClick = onRefreshSignal,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("nifty_signal_refresh_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "Refresh Nifty Signal",
                            tint = TelemetryCyan,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            // Upstox V3 Live Data & Candle Aggregation Telemetry Strip
            Surface(
                color = CarbonSurface,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, connAccent.copy(alpha = 0.45f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("upstox_live_status_strip")
            ) {
                Column(
                    modifier = Modifier.padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Data Source: UPSTOX V3",
                            style = MaterialTheme.typography.labelSmall,
                            color = TelemetryCyan,
                            fontWeight = FontWeight.Bold
                        )
                        Surface(
                            color = connAccent.copy(alpha = 0.14f),
                            shape = RoundedCornerShape(6.dp),
                            border = BorderStroke(1.dp, connAccent.copy(alpha = 0.5f)),
                            modifier = Modifier.testTag("upstox_connection_badge")
                        ) {
                            Text(
                                text = connBadgeLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = connAccent,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                    }

                    val niftyDisplayLtp = state.upstoxNiftyLtp ?: state.indices["^NSEI"]?.price
                    val sensexDisplayLtp = state.upstoxSensexLtp ?: state.indices["^BSESN"]?.price
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("NIFTY 50 LTP", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                text = formatInrPrice(niftyDisplayLtp),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text("SENSEX LTP", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                text = formatInrPrice(sensexDisplayLtp),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("Signal Status", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                text = signal?.action?.labelEn ?: NiftySignalAction.WAIT.labelEn,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = when (signal?.action) {
                                    NiftySignalAction.BUY_CE -> BullishEmerald
                                    NiftySignalAction.BUY_PE -> BearishCrimson
                                    else -> SaffronAmber
                                }
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        val color3m = when (state.upstoxNifty3mStatus) {
                            CandleSeriesStatus.LIVE_COMPLETE -> BullishEmerald
                            CandleSeriesStatus.FORMING -> TelemetryCyan
                            CandleSeriesStatus.INCOMPLETE, CandleSeriesStatus.STALE -> SaffronAmber
                            CandleSeriesStatus.DISCONNECTED -> BearishCrimson
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                        val color15m = when (state.upstoxNifty15mStatus) {
                            CandleSeriesStatus.LIVE_COMPLETE -> BullishEmerald
                            CandleSeriesStatus.FORMING -> TelemetryCyan
                            CandleSeriesStatus.INCOMPLETE, CandleSeriesStatus.STALE -> SaffronAmber
                            CandleSeriesStatus.DISCONNECTED -> BearishCrimson
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                        Text(
                            text = "3m Candles: ${state.upstoxNifty3mStatus.labelEn} (${state.upstoxNifty3mClosedCount})",
                            style = MaterialTheme.typography.labelSmall,
                            color = color3m,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.testTag("upstox_3m_candle_status")
                        )
                        Text(
                            text = "15m Candles: ${state.upstoxNifty15mStatus.labelEn} (${state.upstoxNifty15mClosedCount})",
                            style = MaterialTheme.typography.labelSmall,
                            color = color15m,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.testTag("upstox_15m_candle_status")
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        val ageStr = state.upstoxTickAgeSeconds?.let { "${it}s" } ?: "—"
                        Text(
                            text = "Decoded Ticks: ${state.upstoxDecodedTickCount} • Age: $ageStr",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.testTag("upstox_tick_age")
                        )
                        val updatedMs = if (state.upstoxLastTickMs > 0L) state.upstoxLastTickMs else (signal?.lastUpdatedEpochMs ?: 0L)
                        Text(
                            text = "Last: ${formatIstTimestamp(updatedMs)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Text(
                        text = "Candles: ${state.upstoxCandleOriginLabel}",
                        style = MaterialTheme.typography.labelSmall,
                        color = TelemetryCyan.copy(alpha = 0.85f)
                    )
                }
            }

            if (signal == null) {
                Surface(
                    color = CarbonSurface,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, HairlineBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = if (isHindi) "NIFTY 50 Upstox टिक कैंडल्स तैयार हो रही हैं..." else "Awaiting Upstox V3 live 15m & 3m tick candles...",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = if (isHindi) "ताज़ा लाइव डेटा के लिए Upstox V3 कनेक्ट करें या रिफ्रेश दबाएं" else "Connect Upstox V3 live stream or tap refresh to evaluate",
                            style = MaterialTheme.typography.labelSmall,
                            color = TelemetryCyan
                        )
                    }
                }
            } else {
                // Hero Price & Action Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text(
                                text = "NIFTY 50",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = formatInrPrice(signal.cmp),
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.ExtraBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        val isPositive = signal.change >= 0
                        val color = if (isPositive) BullishEmerald else BearishCrimson
                        Text(
                            text = "${if (isPositive) "+" else ""}${String.format(Locale.US, "%.2f", signal.change)} (${formatSignedPct(signal.changePercent)})",
                            style = MaterialTheme.typography.labelSmall,
                            color = color,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    // Action Badge
                    val actionBg = when (signal.action) {
                        NiftySignalAction.BUY_CE -> BullishEmeraldBg
                        NiftySignalAction.BUY_PE -> BearishCrimsonBg
                        NiftySignalAction.HOLD -> TelemetryCyanBg
                        NiftySignalAction.EXIT -> BearishCrimsonBg
                        NiftySignalAction.WAIT -> SaffronAmberBg
                        NiftySignalAction.NO_TRADE -> CarbonSurface
                    }
                    val actionBorder = when (signal.action) {
                        NiftySignalAction.BUY_CE -> BullishEmerald
                        NiftySignalAction.BUY_PE -> BearishCrimson
                        NiftySignalAction.HOLD -> TelemetryCyan
                        NiftySignalAction.EXIT -> BearishCrimson
                        NiftySignalAction.WAIT -> SaffronAmber
                        NiftySignalAction.NO_TRADE -> HairlineBorder
                    }
                    val actionTextColor = when (signal.action) {
                        NiftySignalAction.BUY_CE -> BullishEmerald
                        NiftySignalAction.BUY_PE -> BearishCrimson
                        NiftySignalAction.HOLD -> TelemetryCyan
                        NiftySignalAction.EXIT -> BearishCrimson
                        NiftySignalAction.WAIT -> SaffronAmber
                        NiftySignalAction.NO_TRADE -> MaterialTheme.colorScheme.onSurfaceVariant
                    }

                    Surface(
                        color = actionBg,
                        border = BorderStroke(1.5.dp, actionBorder),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.testTag("nifty_signal_action_badge")
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = if (isHindi) signal.action.labelHi else signal.action.labelEn,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = actionTextColor
                            )
                            Text(
                                text = "${if (isHindi) signal.tier.labelHi else signal.tier.labelEn} (${signal.signalStrengthScore}/100)",
                                style = MaterialTheme.typography.labelSmall,
                                color = actionTextColor.copy(alpha = 0.85f),
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }

                // Timeframe Breakdown Section
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // 15m Trend Card
                    Surface(
                        color = CarbonSurface,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, HairlineBorder),
                        modifier = Modifier.weight(1f)
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = if (isHindi) "15m प्राथमिक ट्रेंड" else "15m Primary Trend",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                val trendColor = when (signal.primaryTrend15m) {
                                    TimeframeTrend.BULLISH -> BullishEmerald
                                    TimeframeTrend.BEARISH -> BearishCrimson
                                    TimeframeTrend.SIDEWAYS -> SaffronAmber
                                }
                                Text(
                                    text = if (isHindi) signal.primaryTrend15m.labelHi else signal.primaryTrend15m.labelEn,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = trendColor
                                )
                            }
                            Text(
                                text = if (signal.primaryTrend15m == TimeframeTrend.BULLISH) "EMA 9>21 • Above VWAP • EMA 50/200 • MACD+"
                                else if (signal.primaryTrend15m == TimeframeTrend.BEARISH) "EMA 9<21 • Below VWAP • EMA 50/200 • MACD-"
                                else "Mixed Trend / Sideways Range (No Trade)",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    // 3m Entry Status Card
                    Surface(
                        color = CarbonSurface,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, HairlineBorder),
                        modifier = Modifier.weight(1f)
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = if (isHindi) "3m एंट्री स्थिति" else "3m Entry Status",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = signal.entryStatus3m,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = when (signal.action) {
                                    NiftySignalAction.BUY_CE -> BullishEmerald
                                    NiftySignalAction.BUY_PE -> BearishCrimson
                                    NiftySignalAction.HOLD -> TelemetryCyan
                                    NiftySignalAction.EXIT -> BearishCrimson
                                    NiftySignalAction.WAIT -> SaffronAmber
                                    NiftySignalAction.NO_TRADE -> MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                // Signal Strength Meter
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (isHindi) "सिग्नल स्ट्रेंथ स्कोर (8 पिलर्स)" else "Signal Strength Score (8 Pillars)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "${signal.signalStrengthScore} / 100",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = if (signal.signalStrengthScore >= 70) BullishEmerald else if (signal.signalStrengthScore >= 50) SaffronAmber else BearishCrimson
                        )
                    }
                    // Progress Bar
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(CarbonSurface)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .fillMaxWidth(fraction = (signal.signalStrengthScore / 100f).coerceIn(0f, 1f))
                                .background(
                                    if (signal.signalStrengthScore >= 80) BullishEmerald
                                    else if (signal.signalStrengthScore >= 70) TelemetryCyan
                                    else if (signal.signalStrengthScore >= 50) SaffronAmber
                                    else BearishCrimson
                                )
                        )
                    }
                    // Mini Score Pillars (all 8 weighted pillars in 2 balanced rows)
                    val b = signal.indicatorBreakdown
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("15m: ${b.trend15mScore}/25", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("EMA: ${b.emaAlignmentScore}/15", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("VWAP: ${b.vwapScore}/15", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("RSI: ${b.rsiScore}/10", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("MACD: ${b.macdScore}/10", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("ST: ${b.supertrendScore}/10", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("Vol: ${b.volumeScore}/10", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("Struct: ${b.marketStructureScore}/5", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }

                // Exit / Setup Invalidation Alert Banner
                if (!signal.exitAlertReason.isNullOrBlank()) {
                    Surface(
                        color = BearishCrimsonBg,
                        border = BorderStroke(1.2.dp, BearishCrimson),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.Warning, contentDescription = null, tint = BearishCrimson, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = signal.exitAlertReason,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = BearishCrimson
                            )
                        }
                    }
                }

                // Trade Execution Levels (if active setup)
                if (signal.entryPrice != null && signal.stopLoss != null && signal.target1 != null) {
                    Surface(
                        color = CarbonSurface,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, HairlineBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = if (isHindi) "ट्रेड एक्जीक्यूशन लेवल्स" else "Trade Execution Levels",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = TelemetryCyan
                                )
                                Text(
                                    text = signal.riskRewardRatio ?: "1:1.5 / 1:2.0",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = SaffronAmber,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column {
                                    Text("Entry", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(formatInrPrice(signal.entryPrice), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                                }
                                Column {
                                    Text("Stop Loss", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(formatInrPrice(signal.stopLoss), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = BearishCrimson)
                                }
                                Column {
                                    Text("Target 1 (1:1.5)", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(formatInrPrice(signal.target1), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = BullishEmerald)
                                }
                                if (signal.target2 != null) {
                                    Column {
                                        Text("Target 2 (1:2)", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        Text(formatInrPrice(signal.target2), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = BullishEmerald)
                                    }
                                }
                            }
                            if (signal.trailingStop != null) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = if (isHindi) "ट्रेलिंग स्टॉप (Supertrend / EMA 9):" else "Trailing Stop (Supertrend / EMA 9):",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = formatInrPrice(signal.trailingStop),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = SaffronAmber
                                    )
                                }
                            }
                        }
                    }
                }

                // Confirmations Checklist
                if (signal.confirmations.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = if (isHindi) "सत्यापित तकनीकी पुष्टियां (${signal.confirmations.size}):" else "Verified Technical Confirmations (${signal.confirmations.size}):",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        signal.confirmations.take(6).forEach { conf ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.CheckCircle, contentDescription = null, tint = BullishEmerald, modifier = Modifier.size(12.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(conf, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }

                // Invalidation Reasons & Safety Guard Banner
                if (signal.invalidationReasons.isNotEmpty()) {
                    Surface(
                        color = SaffronAmberBg,
                        border = BorderStroke(1.dp, SaffronAmber.copy(alpha = 0.5f)),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Warning, contentDescription = null, tint = SaffronAmber, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = if (isHindi) "सुरक्षा गार्ड एवं इनवैलिडेशन नियम" else "Safety Guards & Setup Invalidation",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = SaffronAmber
                                )
                            }
                            signal.invalidationReasons.forEach { reason ->
                                Text("• $reason", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurface)
                            }
                        }
                    }
                }

                // Data Source, LIVE Timestamp & Regulatory Safety Disclaimer
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Source: ${signal.dataSource}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = formatIstTimestamp(signal.lastUpdatedEpochMs),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (signal.isLiveFreshData) BullishEmerald else SaffronAmber,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    Text(
                        text = if (isHindi) "केवल सूचनात्मक सिग्नल • कोई ऑटोमैटिक ब्रोकर ऑर्डर नहीं" else "Informational Signals Only • Never Places Broker Orders",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

internal data class DashboardOptionsTileDisplay(
    val status: DataStatus,
    val pcr: Double?,
    val maxPainStrike: Double?
)

internal fun resolveDashboardOptionsTileDisplay(
    niftyDerivatives: DerivativesChainSnapshot?
): DashboardOptionsTileDisplay {
    if (niftyDerivatives == null) {
        return DashboardOptionsTileDisplay(
            status = DataStatus.UNAVAILABLE,
            pcr = null,
            maxPainStrike = null
        )
    }
    val hasValidTimestamp = niftyDerivatives.lastUpdatedEpochMs > 0L
    val effectiveStatus = when {
        niftyDerivatives.dataStatus == DataStatus.LIVE && !hasValidTimestamp -> DataStatus.UNAVAILABLE
        else -> niftyDerivatives.dataStatus
    }
    val isLiveValid = effectiveStatus == DataStatus.LIVE
    val pcr = if (isLiveValid) {
        niftyDerivatives.pcr?.takeIf { it.isFinite() && it > 0.0 }
    } else {
        null
    }
    val maxPainStrike = if (isLiveValid) {
        niftyDerivatives.maxPainStrike?.takeIf { it.isFinite() && it > 0.0 }
    } else {
        null
    }
    return DashboardOptionsTileDisplay(
        status = effectiveStatus,
        pcr = pcr,
        maxPainStrike = maxPainStrike
    )
}

internal data class DashboardIndiaVixDisplay(
    val status: DataStatus,
    val price: Double?,
    val changePercent: Double?,
    val source: String,
    val lastUpdatedEpochMs: Long,
    val isAvailable: Boolean
)

internal fun resolveDashboardIndiaVixDisplay(
    indices: Map<String, IndexQuote>,
    macroQuotes: List<MacroQuote>,
    nowEpochMs: Long = System.currentTimeMillis()
): DashboardIndiaVixDisplay {
    val resolved = MarketDecisionEngine.resolveAuthoritativeIndiaVix(
        indices = indices,
        macroById = macroQuotes.associateBy { it.id },
        nowEpochMs = nowEpochMs
    )
    return DashboardIndiaVixDisplay(
        status = resolved.dataStatus,
        price = resolved.price,
        changePercent = resolved.changePercent,
        source = resolved.source,
        lastUpdatedEpochMs = resolved.lastUpdatedEpochMs,
        isAvailable = resolved.isAvailable
    )
}

