package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import com.example.domain.engine.MarketSessionEngine
import com.example.domain.engine.TradeQualityClassification
import com.example.domain.model.AppLanguage
import com.example.domain.model.ChartIndicatorConfig
import com.example.domain.model.ChartPriceLevel
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.IntradayTipSignal
import com.example.domain.model.StockDeepAnalysis
import com.example.domain.model.StockRecommendation
import com.example.domain.model.WatchlistCategory
import com.example.ui.components.DataStatusBadge
import com.example.ui.components.InteractiveCandlestickChart
import com.example.ui.components.formatCompactVolume
import com.example.ui.components.formatInrPrice
import com.example.ui.components.formatIstTimestamp
import com.example.ui.components.formatSignedNum
import com.example.ui.components.formatSignedPct
import com.example.ui.theme.BearishCrimson
import com.example.ui.theme.BearishCrimsonBg
import com.example.ui.theme.BullishEmerald
import com.example.ui.theme.BullishEmeraldBg
import com.example.ui.theme.CarbonSurface
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.NeutralSlate
import com.example.ui.theme.ObsidianCanvas
import com.example.ui.theme.SaffronAmber
import com.example.ui.theme.SaffronAmberBg
import com.example.ui.theme.SlateCard
import com.example.ui.theme.TelemetryCyan
import com.example.ui.theme.TelemetryCyanBg
import com.example.ui.viewmodel.AsyncPanelState
import com.example.ui.viewmodel.TerminalUiState
import kotlinx.coroutines.delay
import java.util.Locale

/**
 * Complete Stock Detail & Interactive TradingView-style Candlestick Terminal:
 * - Tab 0: Chart & Technicals (11 timeframes 1m..1M, touch crosshair candlestick chart,
 *          12 toggleable overlays/panels, horizontal drawing line, 52W H/L, Open, Market Cap,
 *          15-point AI setup & multi-confirmation levels)
 * - Tab 1: Dedicated NSE Options Chain (Expiry selector, Lot Size, PCR, Max Pain, Bid/Ask modal)
 * - Tab 2: Market Intelligence & Relative Strength (Sector perf, RS vs Sector & Benchmark,
 *          Global impact, Options positioning, Delivery/FII note, Verified News)
 * Auto-polling strictly pauses when the underlying exchange (NSE/BSE or US) is CLOSED.
 */
@Composable
fun StockDeepAnalysisScreen(
    state: TerminalUiState,
    symbol: String,
    onBack: () -> Unit,
    onSelectTimeframe: (ChartTimeframe) -> Unit,
    onRefresh: () -> Unit,
    onAddToWatchlist: (String, String, String) -> Unit,
    onOpenUrl: (String) -> Unit,
    onSelectOptionsExpiry: (String) -> Unit = {},
    onRefreshOptionsChain: () -> Unit = {},
    onSaveToCategoryWatchlist: (String, String, WatchlistCategory, String, String) -> Unit = { _, _, _, _, _ -> },
    savedPriceLevels: List<ChartPriceLevel> = emptyList(),
    activeTipSignal: IntradayTipSignal? = state.activeChartTipSignal,
    onAddChartPriceLevel: (Double) -> Unit = {},
    onDeleteChartPriceLevel: (Long) -> Unit = {},
    onClearChartPriceLevels: () -> Unit = {}
) {
    BackHandler(onBack = onBack)

    val isHindi = state.language == AppLanguage.HI
    val analysisState = state.stockAnalysisState
    val loaded = (analysisState as? AsyncPanelState.Success)?.data
    var selectedTab by remember(symbol) { mutableIntStateOf(0) } // 0 = Chart, 1 = Options Chain, 2 = Intel & RS
    val openedFromTip = activeTipSignal?.symbol == symbol
    var chartConfig by remember(symbol, openedFromTip) {
        mutableStateOf(
            if (openedFromTip) {
                ChartIndicatorConfig(
                    showEma9 = true,
                    showEma21 = true,
                    showEma50 = true,
                    showVwap = true,
                    showVolume = true
                )
            } else {
                ChartIndicatorConfig()
            }
        )
    }
    var showCategorySaveDialog by remember { mutableStateOf(false) }

    val isIndian = remember(symbol) { MarketSessionEngine.isIndianSymbol(symbol) }
    val isRelevantExchangeOpen = if (isIndian) {
        state.marketSession.isIndianExchangeOpen
    } else {
        state.marketSession.isUsExchangeOpen
    }

    // Session-aware live chart auto-polling: runs ONLY when exchange is open; automatically stops when closed
    LaunchedEffect(symbol, state.selectedStockTimeframe, isRelevantExchangeOpen) {
        if (!isRelevantExchangeOpen) return@LaunchedEffect
        val pollMs = when (state.selectedStockTimeframe) {
            ChartTimeframe.M1, ChartTimeframe.M3, ChartTimeframe.M5 -> 30_000L
            ChartTimeframe.M10, ChartTimeframe.M15, ChartTimeframe.M30 -> 60_000L
            else -> 120_000L
        }
        while (true) {
            delay(pollMs)
            onRefresh()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianCanvas)
    ) {
        // Top Header Bar
        Surface(
            color = CarbonSurface,
            border = BorderStroke(1.dp, HairlineBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("stock_analysis_back_btn")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = TelemetryCyan)
                    }
                    Column {
                        Text(
                            text = loaded?.shortSymbol ?: symbol.removeSuffix(".NS").removeSuffix(".BO"),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onBackground,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = loaded?.let { "${it.name} • ${it.exchangeName} • ${it.sectorName}" }
                                ?: "Loading Stock Intelligence...",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Row {
                    if (loaded != null) {
                        IconButton(
                            onClick = { showCategorySaveDialog = true },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("stock_save_watchlist_btn")
                        ) {
                            Icon(Icons.Default.BookmarkAdd, contentDescription = "Save to Watchlist", tint = SaffronAmber)
                        }
                    }
                    IconButton(
                        onClick = {
                            if (selectedTab == 1) onRefreshOptionsChain() else onRefresh()
                        },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("stock_analysis_refresh_btn")
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh stock data", tint = TelemetryCyan)
                    }
                }
            }
        }

        // 3-Tab Selector: Chart & Technicals | Options Chain | Intel & RS
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val tabs = listOf(
                if (isHindi) "चार्ट और तकनीकी" else "Chart & Tech",
                if (isHindi) "ऑप्शन चेन" else "Options Chain",
                if (isHindi) "इंटेल और RS" else "Intel & RS"
            )
            tabs.forEachIndexed { idx, label ->
                FilterChip(
                    selected = selectedTab == idx,
                    onClick = { selectedTab = idx },
                    label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = TelemetryCyanBg,
                        selectedLabelColor = TelemetryCyan,
                        containerColor = CarbonSurface
                    ),
                    modifier = Modifier.testTag("stock_detail_tab_$idx")
                )
            }
        }

        when (selectedTab) {
            1 -> {
                StockOptionsChainSection(
                    chainState = state.activeStockOptionsChain,
                    isHindi = isHindi,
                    onSelectExpiry = onSelectOptionsExpiry,
                    onRefresh = onRefreshOptionsChain,
                    onOpenUrl = onOpenUrl
                )
            }

            else -> {
                when (analysisState) {
                    is AsyncPanelState.Loading, is AsyncPanelState.Idle -> {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                CircularProgressIndicator(color = TelemetryCyan)
                                Spacer(Modifier.height(10.dp))
                                Text(
                                    text = "Fetching ${state.selectedStockTimeframe.label} real OHLCV candles & computing technicals...",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    is AsyncPanelState.Error -> {
                        Box(modifier = Modifier.padding(16.dp)) {
                            EmptyTerminalHint(analysisState.message)
                        }
                    }

                    is AsyncPanelState.Success -> {
                        val a = analysisState.data
                        if (selectedTab == 0) {
                            LazyColumn(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .testTag("stock_analysis_lazy_column"),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                // Hero Card (Price, Open, Prev Close, High/Low, 52W H/L, Market Cap, Volume, Session status)
                                item {
                                    StockPriceHeroCard(
                                        a = a,
                                        isHindi = isHindi,
                                        isExchangeOpen = isRelevantExchangeOpen
                                    )
                                }

                                // All 11 Timeframe Chips (1m..1M)
                                item {
                                    LazyRow(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        modifier = Modifier.testTag("timeframe_selector_row")
                                    ) {
                                        items(ChartTimeframe.entries, key = { it.id }) { tf ->
                                            FilterChip(
                                                selected = state.selectedStockTimeframe == tf,
                                                onClick = { onSelectTimeframe(tf) },
                                                label = { Text(tf.label, style = MaterialTheme.typography.labelSmall) },
                                                colors = FilterChipDefaults.filterChipColors(
                                                    selectedContainerColor = TelemetryCyanBg,
                                                    selectedLabelColor = TelemetryCyan,
                                                    containerColor = CarbonSurface
                                                ),
                                                modifier = Modifier.testTag("tf_chip_${tf.id}")
                                            )
                                        }
                                    }
                                }

                                // Indicator & Drawing Toggle Strip (ON/OFF)
                                item {
                                    ChartIndicatorToggleBar(
                                        config = chartConfig,
                                        onUpdate = { chartConfig = it }
                                    )
                                }

                                // Interactive OHLCV Candlestick Chart + Pinch/Zoom + Historical Pan + Persisted Multi-Level Drawings
                                item {
                                    InteractiveCandlestickChart(
                                        analysis = a,
                                        config = chartConfig,
                                        savedPriceLevels = savedPriceLevels,
                                        activeTipSignal = activeTipSignal,
                                        onAddPriceLevel = onAddChartPriceLevel,
                                        onDeletePriceLevel = onDeleteChartPriceLevel,
                                        onClearPriceLevels = onClearChartPriceLevels
                                    )
                                }

                                item { StockRecommendationCard(a, isHindi, state.aiPlaceholderNotice) }
                                item { StockIndicatorsGridCard(a) }
                                item { StockLevelsAndPriceActionCard(a) }
                                item { StockChartDiagnosticsCard(a) }
                                item { StockDeliveryAndInstitutionalCard(a) }
                            }
                        } else {
                            // Tab 2: Market Intelligence, Relative Strength & Verified News
                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                item { StockIntelligenceAndRelativeStrengthCard(a, state, isHindi) }
                                item { StockDeliveryAndInstitutionalCard(a) }
                                item { StockRelatedNewsCard(a, onOpenUrl) }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCategorySaveDialog && loaded != null) {
        SaveToWatchlistCategoryDialog(
            analysis = loaded,
            onDismiss = { showCategorySaveDialog = false },
            onSaveCloud = {
                onAddToWatchlist(loaded.symbol, loaded.name, loaded.sectorName)
                showCategorySaveDialog = false
            },
            onSaveCategory = { cat ->
                onSaveToCategoryWatchlist(loaded.symbol, loaded.name, cat, loaded.sectorName, loaded.currencySymbol)
                showCategorySaveDialog = false
            }
        )
    }
}

@Composable
private fun ChartIndicatorToggleBar(
    config: ChartIndicatorConfig,
    onUpdate: (ChartIndicatorConfig) -> Unit
) {
    val itemsList = listOf(
        Triple(if (config.showLineChart) "Chart: Line" else "Chart: Candle", config.showLineChart) { onUpdate(config.copy(showLineChart = !config.showLineChart)) },
        Triple("EMA 9", config.showEma9) { onUpdate(config.copy(showEma9 = !config.showEma9)) },
        Triple("EMA 21", config.showEma21) { onUpdate(config.copy(showEma21 = !config.showEma21)) },
        Triple("EMA 50", config.showEma50) { onUpdate(config.copy(showEma50 = !config.showEma50)) },
        Triple("EMA 200", config.showEma200) { onUpdate(config.copy(showEma200 = !config.showEma200)) },
        Triple("VWAP", config.showVwap) { onUpdate(config.copy(showVwap = !config.showVwap)) },
        Triple("Bollinger", config.showBollingerBands) { onUpdate(config.copy(showBollingerBands = !config.showBollingerBands)) },
        Triple("Supertrend", config.showSupertrend) { onUpdate(config.copy(showSupertrend = !config.showSupertrend)) },
        Triple("S/R", config.showSupportResistance) { onUpdate(config.copy(showSupportResistance = !config.showSupportResistance)) },
        Triple("Volume", config.showVolume) { onUpdate(config.copy(showVolume = !config.showVolume)) },
        Triple("RSI 14", config.showRsiPanel) { onUpdate(config.copy(showRsiPanel = !config.showRsiPanel)) },
        Triple("MACD", config.showMacdPanel) { onUpdate(config.copy(showMacdPanel = !config.showMacdPanel)) },
        Triple("Draw Line", config.drawHorizontalLevelMode) { onUpdate(config.copy(drawHorizontalLevelMode = !config.drawHorizontalLevelMode)) }
    )
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.testTag("chart_indicator_toggles_row")
    ) {
        items(itemsList) { (label, active, onClick) ->
            FilterChip(
                selected = active,
                onClick = onClick,
                label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = if (label == "Draw Line") SaffronAmberBg else TelemetryCyanBg,
                    selectedLabelColor = if (label == "Draw Line") SaffronAmber else TelemetryCyan,
                    containerColor = CarbonSurface
                ),
                modifier = if (label.startsWith("Chart:")) Modifier.testTag("chart_style_toggle_chip") else Modifier
            )
        }
    }
}

@Composable
private fun StockPriceHeroCard(
    a: StockDeepAnalysis,
    isHindi: Boolean,
    isExchangeOpen: Boolean
) {
    val isUp = a.changePercent >= 0
    val moveColor = if (isUp) BullishEmerald else BearishCrimson
    val cur = a.currencySymbol

    Card(
        colors = CardDefaults.cardColors(containerColor = SlateCard),
        border = BorderStroke(1.dp, HairlineBorder),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "$cur${formatInrPrice(a.currentPrice)}",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${formatSignedNum(a.change)} (${formatSignedPct(a.changePercent)})",
                        style = MaterialTheme.typography.titleSmall,
                        color = moveColor,
                        fontWeight = FontWeight.Bold
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    DataStatusBadge(a.dataStatus, isHindi)
                    Spacer(Modifier.height(4.dp))
                    Text(a.source, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(formatIstTimestamp(a.dataTimestampEpochMs), style = MaterialTheme.typography.labelSmall, color = NeutralSlate)
                }
            }

            // Separate WS / REST / Historical Timestamp & Origin Integrity Strip
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                StockMiniMetric(
                    "WS Live Tick",
                    a.lastWsTickTimestampMs?.let { formatIstTimestamp(it) } ?: "None",
                    if (a.lastWsTickTimestampMs != null) BullishEmerald else NeutralSlate
                )
                StockMiniMetric(
                    "REST Snapshot",
                    a.lastRestSnapshotTimestampMs?.let { formatIstTimestamp(it) } ?: "None",
                    TelemetryCyan
                )
                StockMiniMetric(
                    "Historical Bar",
                    a.lastHistoricalCandleTimestampMs?.let { formatIstTimestamp(it) } ?: "None",
                    SaffronAmber
                )
            }

            // Live polling / closed session honesty note
            Surface(
                color = if (isExchangeOpen) BullishEmeraldBg.copy(alpha = 0.45f) else CarbonSurface,
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(1.dp, if (isExchangeOpen) BullishEmerald.copy(alpha = 0.4f) else HairlineBorder)
            ) {
                Text(
                    text = if (isExchangeOpen) {
                        "Exchange Open — Auto-refreshing ${a.timeframe.label} candles"
                    } else {
                        "Exchange Closed — Live auto-polling paused (Showing last verified session)"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isExchangeOpen) BullishEmerald else SaffronAmber,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }

            // Day OHLC + Volume row
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                StockMiniMetric("Open", if (a.openPrice > 0.0) "$cur${formatInrPrice(a.openPrice)}" else "—")
                StockMiniMetric("Prev Close", "$cur${formatInrPrice(a.previousClose)}")
                StockMiniMetric("Day High", "$cur${formatInrPrice(a.dayHigh)}", BullishEmerald)
                StockMiniMetric("Day Low", "$cur${formatInrPrice(a.dayLow)}", BearishCrimson)
            }

            // Day Range Position Bar
            if (a.dayHigh > a.dayLow && a.dayLow > 0.0) {
                val progress = ((a.currentPrice - a.dayLow) / (a.dayHigh - a.dayLow)).toFloat().coerceIn(0f, 1f)
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Day Range", style = MaterialTheme.typography.labelSmall, color = NeutralSlate)
                        Text("${(progress * 100).toInt()}% of range", style = MaterialTheme.typography.labelSmall, color = TelemetryCyan)
                    }
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp),
                        color = moveColor,
                        trackColor = CarbonSurface
                    )
                }
            }

            HorizontalDivider(color = HairlineBorder)

            // 52W High/Low, Market Cap, Volume
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                StockMiniMetric(
                    "52W High",
                    a.fiftyTwoWeekHigh?.let { "$cur${formatInrPrice(it)}" } ?: "—",
                    BullishEmerald
                )
                StockMiniMetric(
                    "52W Low",
                    a.fiftyTwoWeekLow?.let { "$cur${formatInrPrice(it)}" } ?: "—",
                    BearishCrimson
                )
                StockMiniMetric(
                    "Market Cap",
                    a.marketCap?.let { formatMarketCap(it, cur) } ?: "Unavailable"
                )
                StockMiniMetric("Volume", formatCompactVolume(a.volume))
            }
        }
    }
}

@Composable
private fun StockIntelligenceAndRelativeStrengthCard(
    a: StockDeepAnalysis,
    state: TerminalUiState,
    isHindi: Boolean
) {
    val isIndian = MarketSessionEngine.isIndianSymbol(a.symbol)
    val benchmarkLabel = if (isIndian) "NIFTY 50" else "S&P 500"
    val optionsLoaded = (state.activeStockOptionsChain as? AsyncPanelState.Success)?.data

    Card(
        colors = CardDefaults.cardColors(containerColor = SlateCard),
        border = BorderStroke(1.dp, TelemetryCyan.copy(alpha = 0.5f)),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("stock_market_intel_card")
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = if (isHindi) "मार्केट इंटेलिजेंस और सापेक्ष शक्ति (RS)" else "Market Intelligence & Relative Strength",
                style = MaterialTheme.typography.titleSmall,
                color = TelemetryCyan,
                fontWeight = FontWeight.Bold
            )

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                StockMiniMetric(
                    "Sector (${a.sectorName.take(12)})",
                    a.sectorPerfPct?.let { formatSignedPct(it) } ?: "—",
                    if ((a.sectorPerfPct ?: 0.0) >= 0) BullishEmerald else BearishCrimson
                )
                StockMiniMetric(
                    "RS vs Sector",
                    a.relativeStrengthVsSector?.let { formatSignedPct(it) } ?: "—",
                    if ((a.relativeStrengthVsSector ?: 0.0) >= 0) BullishEmerald else BearishCrimson
                )
                StockMiniMetric(
                    "RS vs $benchmarkLabel",
                    a.relativeStrengthVsBenchmark?.let { formatSignedPct(it) } ?: "—",
                    if ((a.relativeStrengthVsBenchmark ?: 0.0) >= 0) BullishEmerald else BearishCrimson
                )
            }

            HorizontalDivider(color = HairlineBorder)

            Text(
                text = "Global Macro Context",
                style = MaterialTheme.typography.labelMedium,
                color = SaffronAmber,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = a.globalImpactSummary.ifBlank { "Macro telemetry syncing..." },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface
            )

            if (optionsLoaded != null && optionsLoaded.isFnOSupported) {
                HorizontalDivider(color = HairlineBorder)
                Text(
                    text = "NSE Derivatives Positioning (${optionsLoaded.nseSymbol})",
                    style = MaterialTheme.typography.labelMedium,
                    color = TelemetryCyan,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = if (optionsLoaded.pcr != null) {
                        "PCR: ${String.format(Locale.US, "%.2f", optionsLoaded.pcr)} • Max Pain: ${optionsLoaded.maxPainStrike?.toInt() ?: "—"} • ${optionsLoaded.buildupSummary}"
                    } else {
                        optionsLoaded.statusNote
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun SaveToWatchlistCategoryDialog(
    analysis: StockDeepAnalysis,
    onDismiss: () -> Unit,
    onSaveCloud: () -> Unit,
    onSaveCategory: (WatchlistCategory) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CarbonSurface,
        title = {
            Text(
                text = "Save ${analysis.shortSymbol} to Watchlist",
                style = MaterialTheme.typography.titleMedium,
                color = TelemetryCyan,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Choose a category watchlist (works offline & signed-in) or sync to your Cloud Watchlist:",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                WatchlistCategory.entries.forEach { cat ->
                    OutlinedButton(
                        onClick = { onSaveCategory(cat) },
                        border = BorderStroke(1.dp, TelemetryCyan.copy(alpha = 0.45f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("save_watchlist_cat_${cat.id}")
                    ) {
                        Text(cat.labelEn, color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.SemiBold)
                    }
                }
                HorizontalDivider(color = HairlineBorder)
                OutlinedButton(
                    onClick = onSaveCloud,
                    border = BorderStroke(1.dp, SaffronAmber.copy(alpha = 0.6f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Cloud Firestore Watchlist (Google Account)", color = SaffronAmber)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun StockRecommendationCard(
    a: StockDeepAnalysis,
    isHindi: Boolean,
    showAiPlaceholderNotice: Boolean = false
) {
    val cur = a.currencySymbol
    val (bg, accent) = when (a.recommendation) {
        StockRecommendation.BUY_BULLISH -> BullishEmeraldBg to BullishEmerald
        StockRecommendation.SELL_BEARISH -> BearishCrimsonBg to BearishCrimson
        StockRecommendation.WAIT -> SaffronAmberBg to SaffronAmber
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = CarbonSurface),
        border = BorderStroke(1.3.dp, accent.copy(alpha = 0.7f)),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("stock_recommendation_card")
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(color = bg, shape = RoundedCornerShape(8.dp), border = BorderStroke(1.dp, accent)) {
                    Text(
                        text = if (isHindi) a.recommendation.labelHi else a.recommendation.labelEn,
                        style = MaterialTheme.typography.labelLarge,
                        color = accent,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
                if (a.suggestedHoldingPeriod.startsWith("EOD/SWING")) {
                    Surface(color = TelemetryCyanBg, shape = RoundedCornerShape(8.dp)) {
                        Text(
                            text = "EOD/SWING",
                            style = MaterialTheme.typography.labelSmall,
                            color = TelemetryCyan,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                        )
                    }
                }
            }

            if (a.entryZoneLow != null && a.stopLoss != null) {
                Surface(color = SlateCard, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            StockMiniMetric("Entry Zone", "$cur${formatInrPrice(a.entryZoneLow)}", TelemetryCyan)
                            StockMiniMetric("Stop Loss", "$cur${formatInrPrice(a.stopLoss)}", BearishCrimson)
                            StockMiniMetric("Target 1", "$cur${formatInrPrice(a.target1)}", BullishEmerald)
                            StockMiniMetric("Target 2", "$cur${formatInrPrice(a.target2)}", BullishEmerald)
                        }
                        Text(
                            text = "Risk/Reward: ${a.riskRewardRatio} • Holding Period: ${a.suggestedHoldingPeriod}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            a.tradeQualityScore?.let { tq ->
                Surface(
                    color = SlateCard,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, TelemetryCyan.copy(alpha = 0.35f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("stock_trade_quality_score")
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(
                                text = if (tq.isEquity) {
                                    "Trade Quality Score: ${tq.totalScore}/100 (Equity maximum: 80)"
                                } else {
                                    "Trade Quality Score: ${tq.totalScore}/100"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = TelemetryCyan,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = tq.classification.labelEn,
                                style = MaterialTheme.typography.labelSmall,
                                color = when (tq.classification) {
                                    TradeQualityClassification.STRONG_SETUP -> BullishEmerald
                                    TradeQualityClassification.MODERATE_SETUP -> SaffronAmber
                                    TradeQualityClassification.AVOID_WAIT -> NeutralSlate
                                },
                                fontWeight = FontWeight.Bold
                            )
                        }
                        val oiLabel = if (tq.isEquity) {
                            "OI/PCR 0/20 (NOT AVAILABLE)"
                        } else {
                            "OI/PCR ${tq.oiPcrScore}/20"
                        }
                        Text(
                            text = "EMA ${tq.emaTrendScore}/20 • VWAP ${tq.vwapScore}/15 • Vol ${tq.volumeScore}/15 • S/R ${tq.supportResistanceScore}/15 • Candle ${tq.candleConfirmationScore}/15 • $oiLabel",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            if (!a.suppressionReason.isNullOrBlank()) {
                Surface(
                    color = SaffronAmberBg,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, SaffronAmber.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Signal Gate: ${a.suppressionReason}",
                        style = MaterialTheme.typography.labelSmall,
                        color = SaffronAmber,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }

            Text("Reasons:", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
            a.reasons.forEachIndexed { idx, reason ->
                Text(
                    text = "${idx + 1}. $reason",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            if (a.conflictingSignals.isNotEmpty()) {
                Text("Missing / Conflicting Confirmation:", style = MaterialTheme.typography.labelLarge, color = SaffronAmber)
                a.conflictingSignals.forEach { c ->
                    Text("• $c", style = MaterialTheme.typography.bodySmall, color = SaffronAmber)
                }
            }

            if (showAiPlaceholderNotice) {
                Surface(
                    color = SaffronAmberBg,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, SaffronAmber.copy(alpha = 0.55f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("stock_ai_unconfigured_notice")
                ) {
                    Text(
                        text = if (isHindi) {
                            "लाइव Gemini AI के लिए Firebase कॉन्फ़िगर नहीं है — नीचे नियम-आधारित सेटअप सारांश दिखाया जा रहा है।"
                        } else {
                            "Rule-based setup summary (Firebase unconfigured for live Gemini AI)"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = SaffronAmber,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }

            if (!a.aiNarrativeExplanation.isNullOrBlank()) {
                Surface(color = SlateCard, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                    Row(modifier = Modifier.padding(10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = if (showAiPlaceholderNotice) SaffronAmber else TelemetryCyan, modifier = Modifier.size(16.dp))
                        Text(a.aiNarrativeExplanation, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                    }
                }
            }

            Text(
                text = "Signal Generated: ${formatIstTimestamp(a.signalTimestampEpochMs)} • Educational analysis only, no guaranteed returns.",
                style = MaterialTheme.typography.labelSmall,
                color = NeutralSlate
            )
        }
    }
}

@Composable
private fun StockIndicatorsGridCard(a: StockDeepAnalysis) {
    val cur = a.currencySymbol
    Card(
        colors = CardDefaults.cardColors(containerColor = CarbonSurface),
        border = BorderStroke(1.dp, HairlineBorder),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Technical Indicators & Volume Breakout", style = MaterialTheme.typography.titleSmall, color = TelemetryCyan, fontWeight = FontWeight.Bold)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                StockMiniMetric("EMA 9", "$cur${formatInrPrice(a.ema9)}", TelemetryCyan)
                StockMiniMetric("EMA 21", "$cur${formatInrPrice(a.ema21)}", SaffronAmber)
                StockMiniMetric("RSI 14", a.rsi14?.let { String.format(Locale.US, "%.1f", it) } ?: "—")
                StockMiniMetric("VWAP", "$cur${formatInrPrice(a.vwap)}")
            }
            HorizontalDivider(color = HairlineBorder)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                StockMiniMetric("MACD Line", a.macdLine?.let { formatSignedNum(it) } ?: "—")
                StockMiniMetric("Signal", a.macdSignal?.let { formatSignedNum(it) } ?: "—")
                StockMiniMetric(
                    "Histogram",
                    a.macdHistogram?.let { formatSignedNum(it) } ?: "—",
                    if ((a.macdHistogram ?: 0.0) >= 0) BullishEmerald else BearishCrimson
                )
                StockMiniMetric(
                    "Supertrend",
                    when (a.supertrendIsBullish) {
                        true -> "BULLISH"
                        false -> "BEARISH"
                        null -> "—"
                    },
                    when (a.supertrendIsBullish) {
                        true -> BullishEmerald
                        false -> BearishCrimson
                        null -> NeutralSlate
                    }
                )
            }
            HorizontalDivider(color = HairlineBorder)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                StockMiniMetric("Volume", formatCompactVolume(a.volume))
                StockMiniMetric("20-Bar Avg", a.avgVolume20?.let { formatCompactVolume(it) } ?: "—")
                StockMiniMetric("RVOL", a.relativeVolume?.let { String.format(Locale.US, "%.2fx", it) } ?: "—")
                StockMiniMetric(
                    "Vol Breakout",
                    if (a.isVolumeBreakout) "ACTIVE" else "NO",
                    if (a.isVolumeBreakout) BullishEmerald else NeutralSlate
                )
            }
        }
    }
}

@Composable
private fun StockLevelsAndPriceActionCard(a: StockDeepAnalysis) {
    val cur = a.currencySymbol
    Card(
        colors = CardDefaults.cardColors(containerColor = CarbonSurface),
        border = BorderStroke(1.dp, HairlineBorder),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Support, Resistance, Breakout & Price Action", style = MaterialTheme.typography.titleSmall, color = TelemetryCyan, fontWeight = FontWeight.Bold)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                StockMiniMetric("Supports", a.supports.joinToString(" / ") { "$cur${formatInrPrice(it)}" }.ifBlank { "—" }, BullishEmerald)
                StockMiniMetric("Resistances", a.resistances.joinToString(" / ") { "$cur${formatInrPrice(it)}" }.ifBlank { "—" }, BearishCrimson)
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                StockMiniMetric("Breakout Level", "$cur${formatInrPrice(a.breakoutLevel)}", BullishEmerald)
                StockMiniMetric("Breakdown Level", "$cur${formatInrPrice(a.breakdownLevel)}", BearishCrimson)
            }
            Text("Price Action: ${a.priceActionSummary}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
        }
    }
}

@Composable
private fun StockChartDiagnosticsCard(a: StockDeepAnalysis) {
    val diag = a.chartDiagnostics
    Card(
        colors = CardDefaults.cardColors(containerColor = CarbonSurface),
        border = BorderStroke(1.dp, TelemetryCyan.copy(alpha = 0.4f)),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("stock_chart_diagnostics_card")
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = "Upstox V3 Chart Pipeline Diagnostics",
                style = MaterialTheme.typography.titleSmall,
                color = TelemetryCyan,
                fontWeight = FontWeight.Bold
            )
            DiagMetricRow("Instrument Key", diag?.instrumentKey ?: a.instrumentKey ?: "Unmapped / Non-Upstox")
            DiagMetricRow("Historical API Status", "${diag?.historicalApiStatus ?: "N/A"} (${diag?.historicalCandleCount ?: a.bars.size} candles)")
            DiagMetricRow("WS Subscription Status", diag?.wsSubscriptionStatus ?: "UNSUBSCRIBED")
            DiagMetricRow("Candle Aggregation", "${diag?.candleAggregationStatus ?: "N/A"} (Missing: ${diag?.missingCandleCount ?: 0})")
            DiagMetricRow("Indicator Readiness", diag?.indicatorReadiness ?: "INSUFFICIENT")
            DiagMetricRow("Data Source Status", "${a.source} • ${a.dataStatus.labelEn}")
            DiagMetricRow("Last WS Tick", diag?.lastWsTickTimestampMs?.let { formatIstTimestamp(it) } ?: "None")
            DiagMetricRow("Last REST Snapshot", diag?.lastRestSnapshotTimestampMs?.let { formatIstTimestamp(it) } ?: "None")
            DiagMetricRow("Last Historical Bar", diag?.lastHistoricalCandleTimestampMs?.let { formatIstTimestamp(it) } ?: "None")
            diag?.signalSuppressionReason?.let { sup ->
                DiagMetricRow("Suppression Reason", sup)
            }
        }
    }
}

@Composable
private fun DiagMetricRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun StockDeliveryAndInstitutionalCard(a: StockDeepAnalysis) {
    Card(
        colors = CardDefaults.cardColors(containerColor = CarbonSurface),
        border = BorderStroke(1.dp, HairlineBorder),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Delivery & Stock-Level Institutional Data", style = MaterialTheme.typography.titleSmall, color = SaffronAmber, fontWeight = FontWeight.Bold)
            Text("Delivery %: ${a.deliveryDataNote}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("FII / DII Activity: ${a.fiiDiiStockNote}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun StockRelatedNewsCard(a: StockDeepAnalysis, onOpenUrl: (String) -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = CarbonSurface),
        border = BorderStroke(1.dp, HairlineBorder),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Latest Company & Sector News (${a.relatedNews.size})", style = MaterialTheme.typography.titleSmall, color = TelemetryCyan, fontWeight = FontWeight.Bold)
            if (a.relatedNews.isEmpty()) {
                Text("No verified company-specific headlines matched in current official RSS feed.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                a.relatedNews.forEach { n ->
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(n.title, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Medium)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("${n.sourceName} • ${n.publishedTimeDisplay}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            TextButton(onClick = { onOpenUrl(n.sourceUrl) }, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)) {
                                Icon(Icons.Default.OpenInNew, contentDescription = null, modifier = Modifier.size(13.dp), tint = TelemetryCyan)
                                Spacer(Modifier.width(3.dp))
                                Text("Source", style = MaterialTheme.typography.labelSmall, color = TelemetryCyan)
                            }
                        }
                    }
                    HorizontalDivider(color = HairlineBorder)
                }
            }
        }
    }
}

@Composable
private fun StockMiniMetric(label: String, value: String, valueColor: Color = MaterialTheme.colorScheme.onSurface) {
    Column {
        Text(text = label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(text = value, style = MaterialTheme.typography.labelMedium, color = valueColor, fontWeight = FontWeight.Bold)
    }
}

private fun formatMarketCap(cap: Double, currencySymbol: String): String {
    return when {
        currencySymbol == "₹" && cap >= 1e12 -> String.format(Locale.US, "₹%.2fL Cr", cap / 1e12)
        currencySymbol == "₹" && cap >= 1e7 -> String.format(Locale.US, "₹%.0f Cr", cap / 1e7)
        cap >= 1e12 -> String.format(Locale.US, "%s%.2fT", currencySymbol, cap / 1e12)
        cap >= 1e9 -> String.format(Locale.US, "%s%.1fB", currencySymbol, cap / 1e9)
        cap >= 1e6 -> String.format(Locale.US, "%s%.0fM", currencySymbol, cap / 1e6)
        else -> "$currencySymbol${formatInrPrice(cap)}"
    }
}
