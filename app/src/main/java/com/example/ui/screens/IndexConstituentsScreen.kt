package com.example.ui.screens

import androidx.activity.compose.BackHandler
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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.engine.NseUniverseRegistry
import com.example.domain.model.AppLanguage
import com.example.domain.model.IndexListCategory
import com.example.domain.model.StockQuote
import com.example.domain.model.StockSortOption
import com.example.ui.components.DataStatusBadge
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

/**
 * Module 3 Dedicated Screen: Live Index Constituent Stock Lists
 * Supports NIFTY 50 (50), SENSEX 30 (30), NIFTY BANK (12), NIFTY NEXT 50, NIFTY MIDCAP 100, and NIFTY IT.
 * Includes live search, sort by % change (Top Gainers / Top Losers), sort by volume,
 * full OHLC/volume/status display, watchlist quick-add, and tap-to-open Advanced AI Stock Analysis.
 */
@Composable
fun IndexConstituentsScreen(
    state: TerminalUiState,
    initialCategory: IndexListCategory,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onOpenStockAnalysis: (String) -> Unit,
    onAddToWatchlist: (StockQuote) -> Unit
) {
    BackHandler(onBack = onBack)

    val isHindi = state.language == AppLanguage.HI
    var category by rememberSaveable(initialCategory) { mutableStateOf(initialCategory) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var sortOption by rememberSaveable { mutableStateOf(StockSortOption.PCT_DESC) }

    val indexQuote = state.indices[category.indexSymbol]
    val constituentSymbols = remember(category, state.lastSyncEpochMs) {
        NseUniverseRegistry.symbolsForIndexCategory(category)
    }

    val loadedConstituents = remember(constituentSymbols, state.allStockQuotes) {
        constituentSymbols.mapNotNull { state.allStockQuotes[it] }
    }

    val advancingCount = remember(loadedConstituents) { loadedConstituents.count { it.changePercent > 0.05 } }
    val decliningCount = remember(loadedConstituents) { loadedConstituents.count { it.changePercent < -0.05 } }

    val filteredSorted = remember(loadedConstituents, searchQuery, sortOption) {
        val q = searchQuery.trim()
        val matched = if (q.isEmpty()) loadedConstituents else loadedConstituents.filter { st ->
            st.shortSymbol.contains(q, ignoreCase = true) ||
                st.name.contains(q, ignoreCase = true) ||
                st.primarySector.titleEn.contains(q, ignoreCase = true)
        }
        when (sortOption) {
            StockSortOption.PCT_DESC -> matched.sortedByDescending { it.changePercent }
            StockSortOption.PCT_ASC -> matched.sortedBy { it.changePercent }
            StockSortOption.VOLUME_DESC -> matched.sortedByDescending { it.volume }
            StockSortOption.NAME_ASC -> matched.sortedBy { it.shortSymbol }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianCanvas)
    ) {
        // Top header bar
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
                            .testTag("constituents_back_btn")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = TelemetryCyan)
                    }
                    Column {
                        Text(
                            text = if (isHindi) "${category.titleHi} शेयर सूची" else "${category.titleEn} Constituents",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onBackground,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "${loadedConstituents.size}/${constituentSymbols.size} tracked (Official ${category.officialCount}) • Tap stock for AI analysis",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                IconButton(
                    onClick = onRefresh,
                    enabled = !state.isRefreshingMarket,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("constituents_refresh_btn")
                ) {
                    if (state.isRefreshingMarket) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = TelemetryCyan)
                    } else {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh constituents", tint = TelemetryCyan)
                    }
                }
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Switch between all 6 index constituent pages
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(IndexListCategory.entries) { cat ->
                        FilterChip(
                            selected = cat == category,
                            onClick = { category = cat },
                            label = { Text(if (isHindi) cat.titleHi else cat.titleEn, style = MaterialTheme.typography.labelSmall) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = TelemetryCyanBg,
                                selectedLabelColor = TelemetryCyan,
                                containerColor = CarbonSurface
                            ),
                            modifier = Modifier.testTag("index_cat_${cat.id}")
                        )
                    }
                }
            }

            // Index Summary Card
            item {
                val pct = indexQuote?.changePercent
                val color = when {
                    pct == null -> MaterialTheme.colorScheme.onSurfaceVariant
                    pct >= 0 -> BullishEmerald
                    else -> BearishCrimson
                }
                Card(
                    colors = CardDefaults.cardColors(containerColor = SlateCard),
                    border = BorderStroke(1.dp, HairlineBorder),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = if (isHindi) category.titleHi else category.titleEn,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                if (indexQuote != null) {
                                    DataStatusBadge(indexQuote.dataStatus, isHindi)
                                }
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = formatInrPrice(indexQuote?.price),
                                style = MaterialTheme.typography.headlineSmall,
                                color = MaterialTheme.colorScheme.onBackground,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "${formatSignedNum(indexQuote?.change)} (${formatSignedPct(indexQuote?.changePercent)})",
                                style = MaterialTheme.typography.labelMedium,
                                color = color,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = "$advancingCount UP",
                                style = MaterialTheme.typography.titleSmall,
                                color = BullishEmerald,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "$decliningCount DOWN",
                                style = MaterialTheme.typography.titleSmall,
                                color = BearishCrimson,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Showing ${filteredSorted.size}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // Search & Sort Controls
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = {
                            Text(
                                if (isHindi) "शेयर का नाम या NSE सिंबल खोजें..." else "Search stock name or NSE symbol...",
                                style = MaterialTheme.typography.bodySmall
                            )
                        },
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = TelemetryCyan) },
                        trailingIcon = {
                            if (searchQuery.isNotEmpty()) {
                                IconButton(onClick = { searchQuery = "" }) {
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
                            .testTag("constituents_search_input")
                    )

                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(StockSortOption.entries) { opt ->
                            FilterChip(
                                selected = sortOption == opt,
                                onClick = { sortOption = opt },
                                label = { Text(if (isHindi) opt.labelHi else opt.labelEn, style = MaterialTheme.typography.labelSmall) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = TelemetryCyanBg,
                                    selectedLabelColor = TelemetryCyan,
                                    containerColor = CarbonSurface
                                ),
                                modifier = Modifier.testTag("sort_${opt.name}")
                            )
                        }
                    }
                }
            }

            if (filteredSorted.isEmpty()) {
                item {
                    EmptyTerminalHint(
                        if (state.isRefreshingMarket) "Loading live constituent stock quotes for ${category.titleEn}..."
                        else "No constituent quotes matched your search. Tap Refresh to sync quotes."
                    )
                }
            } else {
                items(filteredSorted, key = { it.symbol }) { stock ->
                    ConstituentStockRow(
                        stock = stock,
                        isHindi = isHindi,
                        onClick = { onOpenStockAnalysis(stock.symbol) },
                        onAddWatchlist = { onAddToWatchlist(stock) }
                    )
                }
            }
        }
    }
}

@Composable
private fun ConstituentStockRow(
    stock: StockQuote,
    isHindi: Boolean,
    onClick: () -> Unit,
    onAddWatchlist: () -> Unit
) {
    val isPositive = stock.changePercent >= 0.0
    val moveColor = if (isPositive) BullishEmerald else BearishCrimson

    Card(
        colors = CardDefaults.cardColors(containerColor = CarbonSurface),
        border = BorderStroke(1.dp, HairlineBorder),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag("constituent_row_${stock.shortSymbol}")
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = stock.shortSymbol,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onBackground,
                            fontWeight = FontWeight.Bold
                        )
                        DataStatusBadge(stock.dataStatus, isHindi)
                    }
                    Text(
                        text = stock.name,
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
                            style = MaterialTheme.typography.titleSmall,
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
                        onClick = onAddWatchlist,
                        modifier = Modifier.size(44.dp)
                    ) {
                        Icon(
                            Icons.Default.BookmarkAdd,
                            contentDescription = "Add ${stock.shortSymbol} to watchlist",
                            tint = TelemetryCyan,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            Surface(color = SlateCard, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    MiniStat("Prev Close", "₹${formatInrPrice(stock.previousClose)}")
                    MiniStat("Day High", "₹${formatInrPrice(stock.dayHigh)}")
                    MiniStat("Day Low", "₹${formatInrPrice(stock.dayLow)}")
                    MiniStat("Volume", formatCompactVolume(stock.volume))
                }
            }
        }
    }
}

@Composable
private fun MiniStat(label: String, value: String) {
    Column {
        Text(text = label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(text = value, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Medium)
    }
}
