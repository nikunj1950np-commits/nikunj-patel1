package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.engine.MarketAnalyticsEngine
import com.example.domain.engine.ScannerMode
import com.example.domain.engine.ScannerSetupResult
import com.example.domain.engine.SetupBias
import com.example.domain.engine.StockIntradaySignalEngine
import com.example.domain.model.AppLanguage
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.SignalAction
import com.example.domain.model.StockFilterType
import com.example.domain.model.StockIntradayAction
import com.example.domain.model.StockIntradayScannerFilter
import com.example.domain.model.StockIntradaySignalResult
import com.example.domain.model.StockQuote
import com.example.domain.model.TimeframeTrend
import com.example.ui.components.DataStatusBadge
import com.example.ui.components.SectionHeader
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
import com.example.ui.theme.ObsidianCanvas
import com.example.ui.theme.SaffronAmber
import com.example.ui.theme.SaffronAmberBg
import com.example.ui.theme.SlateCard
import com.example.ui.theme.TelemetryCyan
import com.example.ui.theme.TelemetryCyanBg
import com.example.ui.viewmodel.TerminalUiState
import java.util.Locale

@Composable
fun StockScannerScreen(
    state: TerminalUiState,
    onSelectFilter: (StockFilterType) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onAddToWatchlist: (StockQuote) -> Unit,
    onOpenStockAnalysis: (String) -> Unit = {},
    onTriggerGlobalSearch: (String) -> Unit = {},
    onOpenGlobalSearchOverlay: () -> Unit = {},
    onScanIntradayOpportunities: (ChartTimeframe) -> Unit = {}
) {
    val isHindi = state.language == AppLanguage.HI
    var modeTab by remember { mutableIntStateOf(0) } // 0 = Technicals, 1 = Signals, 2 = Setups, 3 = Intraday Opportunities (Phase 5.9)
    var signalActionFilter by remember { mutableStateOf<SignalAction?>(null) }
    var setupModeFilter by remember { mutableStateOf<ScannerMode?>(null) } // null = All, INTRADAY, SWING
    var setupBiasFilter by remember { mutableStateOf<SetupBias?>(null) } // null = All, BULLISH, BEARISH
    var opportunityFilter by remember { mutableStateOf(StockIntradayScannerFilter.STRONG_BULLISH) }

    val filteredOpportunities = remember(state.stockIntradayOpportunities, opportunityFilter, state.stockSearchQuery) {
        StockIntradaySignalEngine.filterOpportunities(
            items = state.stockIntradayOpportunities,
            filter = opportunityFilter,
            query = state.stockSearchQuery
        )
    }

    val allAdvancedSetups = remember(state.advancedIntradaySetups, state.advancedSwingSetups) {
        state.advancedIntradaySetups + state.advancedSwingSetups
    }

    val filteredAdvancedSetups = remember(allAdvancedSetups, setupModeFilter, setupBiasFilter, state.stockSearchQuery) {
        allAdvancedSetups.filter { setup ->
            val matchMode = setupModeFilter == null || setup.mode == setupModeFilter
            val matchBias = setupBiasFilter == null || setup.bias == setupBiasFilter
            val matchSearch = state.stockSearchQuery.isBlank() ||
                setup.symbol.contains(state.stockSearchQuery, ignoreCase = true) ||
                setup.stockName.contains(state.stockSearchQuery, ignoreCase = true)
            matchMode && matchBias && matchSearch
        }
    }

    val filteredStocks = remember(state.allStockQuotes, state.selectedStockFilter, state.stockSearchQuery) {
        MarketAnalyticsEngine.filterStocks(
            stocks = state.allStockQuotes.values.toList(),
            filter = state.selectedStockFilter,
            query = state.stockSearchQuery
        )
    }

    val filteredSignals = remember(state.intradaySignals, signalActionFilter, state.stockSearchQuery) {
        state.intradaySignals.filter { sig ->
            val matchesAction = signalActionFilter == null || sig.action == signalActionFilter
            val matchesSearch = state.stockSearchQuery.isBlank() ||
                sig.shortSymbol.contains(state.stockSearchQuery, ignoreCase = true) ||
                sig.stockName.contains(state.stockSearchQuery, ignoreCase = true)
            matchesAction && matchesSearch
        }
    }

    // Phase 2: Automatically trigger Global Search (India NSE/BSE + US NASDAQ/NYSE) when local search has 0 matches
    val queryTrimmed = state.stockSearchQuery.trim()
    val shouldShowGlobalFallback = queryTrimmed.length >= 2 &&
        ((modeTab == 0 && filteredStocks.isEmpty()) || (modeTab == 1 && filteredSignals.isEmpty()) || (modeTab == 2 && filteredAdvancedSetups.isEmpty()))

    LaunchedEffect(queryTrimmed, shouldShowGlobalFallback) {
        if (shouldShowGlobalFallback) {
            onTriggerGlobalSearch(queryTrimmed)
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianCanvas),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    FilterChip(
                        selected = modeTab == 0,
                        onClick = { modeTab = 0 },
                        label = { Text(if (isHindi) "तकनीकी (${filteredStocks.size})" else "Technicals (${filteredStocks.size})") },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = TelemetryCyanBg,
                            selectedLabelColor = TelemetryCyan
                        ),
                        modifier = Modifier.testTag("scanner_mode_stocks")
                    )
                }
                item {
                    FilterChip(
                        selected = modeTab == 1,
                        onClick = { modeTab = 1 },
                        label = { Text(if (isHindi) "सिग्नल (${state.intradaySignals.size})" else "Signals (${state.intradaySignals.size})") },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = TelemetryCyanBg,
                            selectedLabelColor = TelemetryCyan
                        ),
                        modifier = Modifier.testTag("scanner_mode_signals")
                    )
                }
                item {
                    FilterChip(
                        selected = modeTab == 2,
                        onClick = { modeTab = 2 },
                        label = { Text(if (isHindi) "सेटअप (${allAdvancedSetups.size})" else "Setups (${allAdvancedSetups.size})") },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = TelemetryCyanBg,
                            selectedLabelColor = TelemetryCyan
                        ),
                        modifier = Modifier.testTag("scanner_mode_setups")
                    )
                }
                item {
                    FilterChip(
                        selected = modeTab == 3,
                        onClick = {
                            modeTab = 3
                            if (state.stockIntradayOpportunities.isEmpty() && !state.isScanningIntradayOpportunities) {
                                onScanIntradayOpportunities(state.selectedOpportunityTimeframe)
                            }
                        },
                        label = { Text(if (isHindi) "इंट्राडे अवसर (${state.stockIntradayOpportunities.size})" else "Opportunities (${state.stockIntradayOpportunities.size})") },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = TelemetryCyanBg,
                            selectedLabelColor = TelemetryCyan
                        ),
                        modifier = Modifier.testTag("scanner_mode_opportunities")
                    )
                }
            }
        }

        item {
            OutlinedTextField(
                value = state.stockSearchQuery,
                onValueChange = onSearchQueryChange,
                placeholder = {
                    Text(
                        text = if (isHindi) "भारत (NSE/BSE) या US शेयर खोजें (RELIANCE, AAPL, NVDA)..." else "Search India (NSE/BSE) or US stocks (RELIANCE, AAPL, NVDA)...",
                        style = MaterialTheme.typography.bodySmall
                    )
                },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = TelemetryCyan) },
                trailingIcon = {
                    if (state.stockSearchQuery.isNotEmpty()) {
                        IconButton(onClick = { onSearchQueryChange("") }) {
                            Icon(Icons.Default.Close, contentDescription = "Clear search")
                        }
                    }
                },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = TelemetryCyan,
                    unfocusedBorderColor = HairlineBorder,
                    focusedContainerColor = CarbonSurface,
                    unfocusedContainerColor = CarbonSurface
                ),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("stock_search_input")
            )
        }

        if (modeTab == 0) {
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(StockFilterType.entries) { filter ->
                        val selected = filter == state.selectedStockFilter
                        FilterChip(
                            selected = selected,
                            onClick = { onSelectFilter(filter) },
                            label = {
                                Text(
                                    text = if (isHindi) filter.labelHi else filter.labelEn,
                                    style = MaterialTheme.typography.labelSmall
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = TelemetryCyanBg,
                                selectedLabelColor = TelemetryCyan,
                                containerColor = CarbonSurface
                            ),
                            modifier = Modifier.testTag("stock_filter_${filter.name}")
                        )
                    }
                }
            }

            if (filteredStocks.isEmpty()) {
                item {
                    if (shouldShowGlobalFallback) {
                        ScannerGlobalFallbackSection(
                            query = queryTrimmed,
                            state = state,
                            isHindi = isHindi,
                            onOpenStockAnalysis = onOpenStockAnalysis,
                            onOpenGlobalSearchOverlay = onOpenGlobalSearchOverlay
                        )
                    } else {
                        EmptyTerminalHint(
                            if (state.isRefreshingMarket) "Computing EMA 9/21, VWAP, RSI & MACD across tracked NSE stocks..."
                            else "No tracked stocks matched this filter or search query."
                        )
                    }
                }
            } else {
                items(filteredStocks, key = { it.symbol }) { stock ->
                    FullStockTechnicalCard(
                        stock = stock,
                        isHindi = isHindi,
                        onClick = { onOpenStockAnalysis(stock.symbol) },
                        onAdd = { onAddToWatchlist(stock) }
                    )
                }
            }
        } else if (modeTab == 1) {
            item {
                SectionHeader(
                    title = if (isHindi) "इंट्राडे ट्रेडिंग इंटेलिजेंस डेस्क" else "Intraday Trading Intelligence Desk",
                    subtitle = if (isHindi) "केवल शैक्षिक विश्लेषण • अधूरे डेटा पर सिग्नल ब्लॉक" else "Breadth + Sector + VWAP + EMA 9/21 + RSI + MACD + RVOL • No profit guarantee"
                )
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(
                        selected = signalActionFilter == null,
                        onClick = { signalActionFilter = null },
                        label = { Text("All") }
                    )
                    SignalAction.entries.forEach { act ->
                        FilterChip(
                            selected = signalActionFilter == act,
                            onClick = { signalActionFilter = act },
                            label = { Text(if (isHindi) act.labelHi else act.labelEn, style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }
            }

            if (filteredSignals.isEmpty()) {
                item {
                    if (shouldShowGlobalFallback) {
                        ScannerGlobalFallbackSection(
                            query = queryTrimmed,
                            state = state,
                            isHindi = isHindi,
                            onOpenStockAnalysis = onOpenStockAnalysis,
                            onOpenGlobalSearchOverlay = onOpenGlobalSearchOverlay
                        )
                    } else {
                        EmptyTerminalHint("No qualifying intraday signals for current filter. Incomplete or stale quotes are strictly filtered out.")
                    }
                }
            } else {
                items(filteredSignals, key = { it.symbol }) { sig ->
                    IntradaySignalCompactCard(
                        signal = sig,
                        isHindi = isHindi,
                        onClick = { onOpenStockAnalysis(sig.symbol) }
                    )
                }
            }
        } else if (modeTab == 2) {
            item {
                SectionHeader(
                    title = if (isHindi) "फेज 3A एडवांस्ड इंट्राडे व स्विंग स्कैनर" else "Phase 3A Advanced Intraday & Swing Scanner",
                    subtitle = if (isHindi) "मल्टी-कन्फर्मेशन स्कोर (0-100) • एंट्री, स्टॉप लॉस व टारगेट 1/2" else "Multi-Confirmation Score (0–100) • Entry, SL, T1, T2 & R:R"
                )
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(
                        selected = setupModeFilter == null,
                        onClick = { setupModeFilter = null },
                        label = { Text("All Timeframes") }
                    )
                    FilterChip(
                        selected = setupModeFilter == ScannerMode.INTRADAY,
                        onClick = { setupModeFilter = ScannerMode.INTRADAY },
                        label = { Text("Intraday (5m)") }
                    )
                    FilterChip(
                        selected = setupModeFilter == ScannerMode.SWING,
                        onClick = { setupModeFilter = ScannerMode.SWING },
                        label = { Text("Swing (Daily)") }
                    )
                }
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(
                        selected = setupBiasFilter == null,
                        onClick = { setupBiasFilter = null },
                        label = { Text("All Biases") }
                    )
                    FilterChip(
                        selected = setupBiasFilter == SetupBias.BULLISH,
                        onClick = { setupBiasFilter = SetupBias.BULLISH },
                        label = { Text("Bullish") },
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = BullishEmeraldBg, selectedLabelColor = BullishEmerald)
                    )
                    FilterChip(
                        selected = setupBiasFilter == SetupBias.BEARISH,
                        onClick = { setupBiasFilter = SetupBias.BEARISH },
                        label = { Text("Bearish") },
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = BearishCrimsonBg, selectedLabelColor = BearishCrimson)
                    )
                }
            }

            if (filteredAdvancedSetups.isEmpty()) {
                item {
                    EmptyTerminalHint(
                        if (allAdvancedSetups.isEmpty())
                            "No qualifying advanced setups. Sideways stocks or insufficient technical confirmations strictly default to WAIT."
                        else "No setups match the selected filter."
                    )
                }
            } else {
                items(filteredAdvancedSetups, key = { "${it.symbol}_${it.mode}_${it.timeframe}" }) { setup ->
                    AdvancedScannerSetupCard(
                        setup = setup,
                        isHindi = isHindi,
                        onClick = { onOpenStockAnalysis(setup.symbol) }
                    )
                }
            }
        } else {
            item {
                SectionHeader(
                    title = if (isHindi) "NSE स्टॉक इंट्राडे सिग्नल इंजन (फेज 5.9)" else "Intraday Opportunities (NSE Stocks)",
                    subtitle = "3m / 5m / 15m Candles • Equity maximum: 80/100 (OI/PCR 0/20 NOT AVAILABLE)"
                )
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(ChartTimeframe.M3, ChartTimeframe.M5, ChartTimeframe.M15).forEach { tf ->
                            FilterChip(
                                selected = state.selectedOpportunityTimeframe == tf,
                                onClick = { onScanIntradayOpportunities(tf) },
                                label = { Text(tf.label, style = MaterialTheme.typography.labelSmall) },
                                modifier = Modifier.testTag("opp_tf_${tf.id}")
                            )
                        }
                    }
                    OutlinedButton(
                        onClick = { onScanIntradayOpportunities(state.selectedOpportunityTimeframe) },
                        enabled = !state.isScanningIntradayOpportunities,
                        modifier = Modifier.testTag("opp_scan_refresh_btn")
                    ) {
                        if (state.isScanningIntradayOpportunities) {
                            CircularProgressIndicator(color = TelemetryCyan, strokeWidth = 2.dp, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(6.dp))
                        }
                        Text("Scan NSE", style = MaterialTheme.typography.labelSmall, color = TelemetryCyan)
                    }
                }
                Spacer(Modifier.height(6.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(StockIntradayScannerFilter.entries) { f ->
                        FilterChip(
                            selected = opportunityFilter == f,
                            onClick = { opportunityFilter = f },
                            label = {
                                Text(
                                    text = if (isHindi) f.labelHi else f.labelEn,
                                    style = MaterialTheme.typography.labelSmall
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = TelemetryCyanBg,
                                selectedLabelColor = TelemetryCyan,
                                containerColor = CarbonSurface
                            ),
                            modifier = Modifier.testTag("opp_filter_${f.name}")
                        )
                    }
                }
            }

            if (filteredOpportunities.isEmpty()) {
                item {
                    EmptyTerminalHint(
                        if (state.isScanningIntradayOpportunities)
                            "Scanning eligible NSE equities on ${state.selectedOpportunityTimeframe.label} & 15m candles..."
                        else if (state.stockIntradayOpportunities.isEmpty())
                            "Tap Scan NSE to evaluate eligible NSE equities across ${state.selectedOpportunityTimeframe.label} and 15m candles."
                        else
                            "No NSE stocks match the selected Intraday Opportunity filter."
                    )
                }
            } else {
                items(filteredOpportunities, key = { "${it.symbol}_${it.timeframe.id}" }) { sig ->
                    IntradayOpportunityCard(
                        sig = sig,
                        isHindi = isHindi,
                        onClick = { onOpenStockAnalysis(sig.symbol) }
                    )
                }
            }
        }
    }
}

@Composable
private fun IntradayOpportunityCard(
    sig: StockIntradaySignalResult,
    isHindi: Boolean,
    onClick: () -> Unit
) {
    val (actionBg, actionColor) = when (sig.action) {
        StockIntradayAction.BUY -> BullishEmeraldBg to BullishEmerald
        StockIntradayAction.SELL -> BearishCrimsonBg to BearishCrimson
        StockIntradayAction.WAIT -> SaffronAmberBg to SaffronAmber
        StockIntradayAction.INSUFFICIENT_DATA -> CarbonSurface to MaterialTheme.colorScheme.onSurfaceVariant
    }
    Card(
        colors = CardDefaults.cardColors(containerColor = CarbonSurface),
        border = BorderStroke(1.dp, actionColor.copy(alpha = 0.55f)),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag("intraday_opp_card_${sig.shortSymbol}")
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${sig.shortSymbol} • ₹${formatInrPrice(sig.currentPrice)} (${formatSignedPct(sig.changePercent)})",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "${sig.timeframe.label} • 15m: ${sig.trend15mDirection.name} • ${sig.source}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Surface(color = actionBg, shape = RoundedCornerShape(8.dp), border = BorderStroke(1.dp, actionColor)) {
                        Text(
                            text = sig.action.labelEn,
                            style = MaterialTheme.typography.labelSmall,
                            color = actionColor,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                    DataStatusBadge(sig.dataStatus, isHindi)
                }
            }

            Surface(color = SlateCard, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(
                            text = if (sig.tradeQualityScore.isEquity) {
                                "Quality Score: ${sig.tradeQualityScore.totalScore}/100 (Equity maximum: ${sig.availableMaxScore}) • ${sig.tradeQualityScore.classification.labelEn}"
                            } else {
                                "Quality Score: ${sig.tradeQualityScore.totalScore}/100 (${sig.tradeQualityScore.classification.labelEn})"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = TelemetryCyan,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = sig.indicators.candlePattern,
                            style = MaterialTheme.typography.labelSmall,
                            color = SaffronAmber
                        )
                    }
                    Text(
                        text = sig.oiPcrAvailabilityNote,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    val ind = sig.indicators
                    Text(
                        text = "EMA9 ${ind.ema9?.let { formatInrPrice(it) } ?: "—"} | VWAP ${ind.vwap?.let { formatInrPrice(it) } ?: "—"} | RSI ${ind.rsi14?.let { String.format(Locale.US, "%.1f", it) } ?: "—"} | RVOL ${ind.relativeVolume?.let { String.format(Locale.US, "%.2fx", it) } ?: "N/A"}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            if (sig.stopLoss != null && sig.target1 != null) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Entry: ₹${formatInrPrice(sig.entryZoneLow)}", style = MaterialTheme.typography.labelSmall, color = TelemetryCyan)
                    Text("SL: ₹${formatInrPrice(sig.stopLoss)}", style = MaterialTheme.typography.labelSmall, color = BearishCrimson)
                    Text("T1: ₹${formatInrPrice(sig.target1)}", style = MaterialTheme.typography.labelSmall, color = BullishEmerald)
                    Text("T2: ₹${formatInrPrice(sig.target2)}", style = MaterialTheme.typography.labelSmall, color = BullishEmerald)
                }
                Text(
                    text = "R:R ${sig.riskRewardRatio} • Invalidation: ${sig.invalidationLevel}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (sig.blockingReasons.isNotEmpty()) {
                Text(
                    text = "Gate: ${sig.blockingReasons.joinToString(" | ")}",
                    style = MaterialTheme.typography.labelSmall,
                    color = SaffronAmber
                )
            } else if (sig.reasons.isNotEmpty()) {
                Text(
                    text = sig.reasons.joinToString(" • "),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = "Evaluated: ${formatIstTimestamp(sig.signalTimestampEpochMs)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ScannerGlobalFallbackSection(
    query: String,
    state: TerminalUiState,
    isHindi: Boolean,
    onOpenStockAnalysis: (String) -> Unit,
    onOpenGlobalSearchOverlay: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = SlateCard),
        border = BorderStroke(1.dp, TelemetryCyan.copy(alpha = 0.55f)),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("scanner_global_fallback_card")
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Default.Public, contentDescription = null, tint = TelemetryCyan, modifier = Modifier.size(18.dp))
                    Text(
                        text = if (isHindi) "ग्लोबल खोज परिणाम (भारत + US)" else "Global Search Results (India NSE/BSE + US)",
                        style = MaterialTheme.typography.titleSmall,
                        color = TelemetryCyan,
                        fontWeight = FontWeight.Bold
                    )
                }
                if (state.isSearchingGlobal) {
                    CircularProgressIndicator(color = TelemetryCyan, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                }
            }

            Text(
                text = "Not in local scanner universe for \"$query\" — showing verified Global India & US symbols:",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (state.globalSearchResults.isEmpty() && !state.isSearchingGlobal) {
                Text(
                    text = "No matching India/US symbols found yet. Try full ticker (e.g., AAPL, NVDA, TSLA, ZOMATO, TCS).",
                    style = MaterialTheme.typography.bodySmall,
                    color = SaffronAmber
                )
            } else {
                state.globalSearchResults.take(8).forEach { item ->
                    Surface(
                        color = CarbonSurface,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, HairlineBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenStockAnalysis(item.symbol) }
                            .testTag("scanner_global_result_${item.symbol}")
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
                                    text = "${item.shortSymbol} • ${item.exchange}",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onBackground,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = item.companyName,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Text(
                                text = "Open Chart →",
                                style = MaterialTheme.typography.labelSmall,
                                color = TelemetryCyan,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            OutlinedButton(
                onClick = onOpenGlobalSearchOverlay,
                border = BorderStroke(1.dp, TelemetryCyan.copy(alpha = 0.5f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("scanner_open_global_search_btn")
            ) {
                Text("Open Full Global Search (India + US + ETFs)", color = TelemetryCyan, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@Composable
private fun FullStockTechnicalCard(
    stock: StockQuote,
    isHindi: Boolean,
    onClick: () -> Unit = {},
    onAdd: () -> Unit
) {
    val isUp = stock.changePercent >= 0
    val moveColor = if (isUp) BullishEmerald else BearishCrimson
    val tech = stock.technicals

    Card(
        colors = CardDefaults.cardColors(containerColor = CarbonSurface),
        border = BorderStroke(1.dp, HairlineBorder),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = stock.shortSymbol,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onBackground,
                            fontWeight = FontWeight.Bold
                        )
                        DataStatusBadge(stock.dataStatus, isHindi)
                    }
                    Text(
                        text = "${stock.name} • ${stock.primarySector.titleEn}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = "₹${formatInrPrice(stock.price)}",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onBackground,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "${formatSignedNum(stock.change)} (${formatSignedPct(stock.changePercent)})",
                            style = MaterialTheme.typography.labelSmall,
                            color = moveColor,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    IconButton(
                        onClick = onAdd,
                        modifier = Modifier
                            .size(44.dp)
                            .testTag("watchlist_add_${stock.shortSymbol}")
                    ) {
                        Icon(
                            Icons.Default.BookmarkAdd,
                            contentDescription = "Add ${stock.shortSymbol} to watchlist",
                            tint = TelemetryCyan,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            // Session OHLC + Volume strip
            Surface(
                color = SlateCard,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    TechCell("Prev Close", "₹${formatInrPrice(stock.previousClose)}")
                    TechCell("High / Low", "${formatInrPrice(stock.dayHigh)} / ${formatInrPrice(stock.dayLow)}")
                    TechCell("Volume", formatCompactVolume(stock.volume))
                    TechCell("RVOL", tech.relativeVolume?.let { String.format(Locale.US, "%.2fx", it) } ?: "—")
                }
            }

            // Technical Indicators Grid: VWAP, EMA 9, EMA 21, RSI, MACD
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                TechCell("VWAP", "₹${formatInrPrice(tech.vwap)}")
                TechCell("EMA 9", formatInrPrice(tech.ema9))
                TechCell("EMA 21", formatInrPrice(tech.ema21))
                TechCell("RSI 14", tech.rsi14?.let { String.format(Locale.US, "%.1f", it) } ?: "—")
                TechCell("MACD", tech.macdLine?.let { String.format(Locale.US, "%+.2f", it) } ?: "—")
            }

            // Crossover badges
            val tags = buildList {
                if (tech.isCrossingVwap) add("VWAP Cross")
                if (tech.isEma921BullishCross) add("EMA 9/21 Bullish Cross")
                if (tech.isEma921BearishCross) add("EMA 9/21 Bearish Cross")
            }
            if (tags.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    tags.forEach { t ->
                        Surface(
                            color = TelemetryCyanBg,
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                text = t,
                                style = MaterialTheme.typography.labelSmall,
                                color = SaffronAmber,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TechCell(label: String, value: String) {
    Column {
        Text(text = label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(text = value, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
private fun AdvancedScannerSetupCard(
    setup: ScannerSetupResult,
    isHindi: Boolean,
    onClick: () -> Unit
) {
    val (biasBg, biasColor) = when (setup.bias) {
        SetupBias.BULLISH -> BullishEmeraldBg to BullishEmerald
        SetupBias.BEARISH -> BearishCrimsonBg to BearishCrimson
        else -> SaffronAmberBg to SaffronAmber
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = CarbonSurface),
        border = BorderStroke(1.2.dp, biasColor.copy(alpha = 0.55f)),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag("advanced_setup_card_${setup.symbol}")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Header Row: Symbol + Name + Timeframe + Freshness Badge
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = setup.symbol.removeSuffix(".NS").removeSuffix(".BO"),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Surface(
                            color = TelemetryCyanBg,
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                text = "${setup.mode.name} • ${setup.timeframe}",
                                style = MaterialTheme.typography.labelSmall,
                                color = TelemetryCyan,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    Text(
                        text = setup.stockName,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                DataStatusBadge(setup.dataFreshness, isHindi)
            }

            // Bias + Confirmation Score + Pattern
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    color = biasBg,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, biasColor.copy(alpha = 0.7f))
                ) {
                    Text(
                        text = if (setup.bias == SetupBias.WAIT) "WAIT • BLOCKED" else "POTENTIAL ${setup.bias.name}",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = biasColor,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
                Surface(
                    color = TelemetryCyanBg,
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        text = "Score: ${setup.confirmationScore}/100",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = TelemetryCyan,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            Text(
                text = setup.patternDetected,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = SaffronAmber
            )

            // Trade Levels Grid: Entry, SL, T1, R:R (shown only for active BULLISH/BEARISH setups)
            if (setup.bias == SetupBias.BULLISH || setup.bias == SetupBias.BEARISH) {
                Surface(
                    color = SlateCard,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            Text("ENTRY ZONE", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(setup.entryZone, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                        }
                        Column {
                            Text("STOP LOSS", style = MaterialTheme.typography.labelSmall, color = BearishCrimson)
                            Text(setup.stopLoss, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = BearishCrimson)
                        }
                        Column {
                            Text("TARGET 1", style = MaterialTheme.typography.labelSmall, color = BullishEmerald)
                            Text(setup.target1, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = BullishEmerald)
                        }
                        Column {
                            Text("R : R", style = MaterialTheme.typography.labelSmall, color = TelemetryCyan)
                            Text(String.format(Locale.US, "1 : %.2f", setup.riskRewardRatio), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = TelemetryCyan)
                        }
                    }
                }
            } else {
                Surface(
                    color = SlateCard,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = setup.entryZone,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = SaffronAmber,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                    )
                }
            }

            // Supporting Indicators & Volume Evidence
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                setup.supportingIndicators.take(3).forEach { ind ->
                    Text(
                        text = "• $ind",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                setup.volumeBreadthEvidence.take(2).forEach { ev ->
                    Text(
                        text = "• $ev",
                        style = MaterialTheme.typography.labelSmall,
                        color = TelemetryCyan
                    )
                }
            }

            // Invalidation Condition
            Surface(
                color = CarbonSurface,
                shape = RoundedCornerShape(6.dp),
                border = BorderStroke(1.dp, HairlineBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Invalidation: ${setup.invalidationCondition}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }
    }
}
