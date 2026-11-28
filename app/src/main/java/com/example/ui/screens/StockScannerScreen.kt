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
import com.example.domain.model.AppLanguage
import com.example.domain.model.SignalAction
import com.example.domain.model.StockFilterType
import com.example.domain.model.StockQuote
import com.example.ui.components.DataStatusBadge
import com.example.ui.components.SectionHeader
import com.example.ui.components.formatCompactVolume
import com.example.ui.components.formatInrPrice
import com.example.ui.components.formatSignedNum
import com.example.ui.components.formatSignedPct
import com.example.ui.theme.BearishCrimson
import com.example.ui.theme.BullishEmerald
import com.example.ui.theme.CarbonSurface
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.ObsidianCanvas
import com.example.ui.theme.SaffronAmber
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
    onOpenGlobalSearchOverlay: () -> Unit = {}
) {
    val isHindi = state.language == AppLanguage.HI
    var modeTab by remember { mutableIntStateOf(0) } // 0 = Stock Technicals Scanner, 1 = Intraday Signals Desk
    var signalActionFilter by remember { mutableStateOf<SignalAction?>(null) }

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
        ((modeTab == 0 && filteredStocks.isEmpty()) || (modeTab == 1 && filteredSignals.isEmpty()))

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
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = modeTab == 0,
                    onClick = { modeTab = 0 },
                    label = { Text(if (isHindi) "शेयर तकनीकी स्कैनर (${filteredStocks.size})" else "Stock Technicals (${filteredStocks.size})") },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = TelemetryCyanBg,
                        selectedLabelColor = TelemetryCyan
                    ),
                    modifier = Modifier.testTag("scanner_mode_stocks")
                )
                FilterChip(
                    selected = modeTab == 1,
                    onClick = { modeTab = 1 },
                    label = { Text(if (isHindi) "इंट्राडे सिग्नल (${state.intradaySignals.size})" else "Intraday Signals (${state.intradaySignals.size})") },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = TelemetryCyanBg,
                        selectedLabelColor = TelemetryCyan
                    ),
                    modifier = Modifier.testTag("scanner_mode_signals")
                )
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
        } else {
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
