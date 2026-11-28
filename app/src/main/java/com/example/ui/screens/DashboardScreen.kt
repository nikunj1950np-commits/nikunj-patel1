package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Verified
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
import com.example.domain.model.AppLanguage
import com.example.domain.model.HistoricalBreadthPoint
import com.example.domain.model.IndexQuote
import com.example.domain.model.IntradaySignal
import com.example.domain.model.MacroQuote
import com.example.domain.model.MarketUniverse
import com.example.domain.model.OfficialNewsItem
import com.example.domain.model.SectorMetrics
import com.example.domain.model.SignalAction
import com.example.domain.model.StockQuote
import com.example.ui.components.BreadthProgressBar
import com.example.ui.components.ConnectionStatusBar
import com.example.ui.components.DataStatusBadge
import com.example.ui.components.DivergenceAlertBanner
import com.example.ui.components.MarketBreadthHistoryChart
import com.example.ui.components.SectionHeader
import com.example.ui.components.SentimentPill
import com.example.ui.components.formatCompactVolume
import com.example.ui.components.formatInrPrice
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
    onAddToWatchlist: (StockQuote) -> Unit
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
    val sortedStocks = remember(state.allStockQuotes) { state.allStockQuotes.values.toList() }
    val topGainers = remember(sortedStocks) { sortedStocks.sortedByDescending { it.changePercent }.take(6) }
    val topLosers = remember(sortedStocks) { sortedStocks.sortedBy { it.changePercent }.take(6) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianCanvas),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // API Connection Status & Source Transparency Bar
        item {
            ConnectionStatusBar(
                connectionStatus = state.connectionStatus,
                providerName = state.providerName,
                lastSyncMs = state.lastSyncEpochMs,
                statusDetail = state.statusDetail,
                isRefreshing = state.isRefreshingMarket,
                isHindi = isHindi,
                onRefresh = onRefresh
            )
        }

        // SECTION 1: TOP INDICES (Nifty 50, Sensex 30, Bank Nifty, Nifty 500) + MACRO STRIP
        item {
            SectionHeader(
                title = if (isHindi) "1. प्रमुख भारतीय इंडेक्स" else "1. Core Indian Indices",
                subtitle = "Nifty 50 • Sensex • Bank Nifty • Nifty 500"
            )
            Spacer(Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    IndexTerminalTile(primaryIndices.getOrNull(0), "Nifty 50", isHindi, Modifier.weight(1f))
                    IndexTerminalTile(primaryIndices.getOrNull(1), "Sensex 30", isHindi, Modifier.weight(1f))
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    IndexTerminalTile(primaryIndices.getOrNull(2), "Bank Nifty", isHindi, Modifier.weight(1f))
                    IndexTerminalTile(primaryIndices.getOrNull(3), "Nifty 500", isHindi, Modifier.weight(1f))
                }
            }
            Spacer(Modifier.height(10.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(state.macroQuotes, key = { it.id }) { macro ->
                    MacroStripChip(macro, isHindi)
                }
            }
        }

        // SECTION 2: TOTAL UP vs DOWN STOCKS + MARKET STRENGTH & DIVERGENCE ALERT
        item {
            SectionHeader(
                title = if (isHindi) "2. मार्केट ब्रेड्थ (UP बनाम DOWN)" else "2. Market Breadth (UP vs DOWN)",
                subtitle = if (isHindi) "प्रत्येक इंडेक्स के लिए अलग-अलग गणना" else "Deduplicated per universe • Zero double-counting",
                trailing = {
                    TextButton(
                        onClick = { onNavigateToTab(1) },
                        modifier = Modifier.testTag("view_all_universes_btn")
                    ) {
                        Text(if (isHindi) "सभी 9 इंडेक्स" else "All 9 Universes", color = TelemetryCyan)
                    }
                }
            )
            Spacer(Modifier.height(6.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(MarketUniverse.entries) { univ ->
                    val selected = univ == state.selectedUniverse
                    FilterChip(
                        selected = selected,
                        onClick = { onSelectUniverse(univ) },
                        label = {
                            Text(
                                text = if (isHindi) univ.titleHi else univ.titleEn,
                                style = MaterialTheme.typography.labelSmall
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = TelemetryCyanBg,
                            selectedLabelColor = TelemetryCyan,
                            containerColor = CarbonSurface
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = selected,
                            borderColor = HairlineBorder,
                            selectedBorderColor = TelemetryCyan
                        ),
                        modifier = Modifier.testTag("universe_chip_${univ.id}")
                    )
                }
            }
            Spacer(Modifier.height(8.dp))

            if (selectedBreadth != null) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = CarbonSurface),
                    border = BorderStroke(1.dp, HairlineBorder),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(
                                    text = if (isHindi) selectedBreadth.universe.titleHi else selectedBreadth.universe.titleEn,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = selectedBreadth.coverageNote,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            DataStatusBadge(selectedBreadth.dataStatus, isHindi)
                        }
                        Spacer(Modifier.height(12.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            BreadthStatColumn(
                                label = if (isHindi) "तेजी (UP)" else "ADVANCING",
                                value = "${selectedBreadth.advancing}",
                                sub = String.format(Locale.US, "%.1f%%", selectedBreadth.advancingPct),
                                color = BullishEmerald
                            )
                            BreadthStatColumn(
                                label = if (isHindi) "मंदी (DOWN)" else "DECLINING",
                                value = "${selectedBreadth.declining}",
                                sub = String.format(Locale.US, "%.1f%%", selectedBreadth.decliningPct),
                                color = BearishCrimson
                            )
                            BreadthStatColumn(
                                label = if (isHindi) "समान" else "UNCH",
                                value = "${selectedBreadth.unchanged}",
                                sub = "of ${selectedBreadth.trackedCount}",
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            BreadthStatColumn(
                                label = "A/D RATIO",
                                value = String.format(Locale.US, "%.2f", selectedBreadth.adRatio),
                                sub = if (isHindi) selectedBreadth.overallStrengthHi else selectedBreadth.overallStrengthEn,
                                color = TelemetryCyan
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        BreadthProgressBar(
                            advancing = selectedBreadth.advancing,
                            declining = selectedBreadth.declining,
                            unchanged = selectedBreadth.unchanged
                        )
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            DivergenceAlertBanner(state.marketAssessment, isHindi)
        }

        // SECTION 3: 15-SECTOR HEATMAP
        item {
            SectionHeader(
                title = if (isHindi) "3. 15-सेक्टर लाइव हीटमैप" else "3. 15-Sector Live Heatmap",
                subtitle = if (isHindi) "सबसे मजबूत से कमजोर प्रदर्शन क्रम" else "Sorted strongest to weakest NSE sectors",
                trailing = {
                    TextButton(
                        onClick = { onNavigateToTab(1) },
                        modifier = Modifier.testTag("open_sector_scanner_btn")
                    ) {
                        Text(if (isHindi) "रोटेशन देखें" else "Rotation", color = TelemetryCyan)
                    }
                }
            )
            Spacer(Modifier.height(8.dp))
            SectorHeatmapGrid(
                sectors = state.sectorMetrics,
                isHindi = isHindi,
                onSectorClick = { onNavigateToTab(1) }
            )
        }

        // SECTION 4: TOP GAINERS & TOP LOSERS
        item {
            SectionHeader(
                title = if (isHindi) "4. टॉप गेनर्स और लूज़र्स" else "4. Top Gainers & Losers",
                subtitle = if (isHindi) "इंट्राडे मूवर्स + तकनीकी स्तर" else "Live tracked movers with VWAP & RSI",
                trailing = {
                    TextButton(
                        onClick = { onNavigateToTab(2) },
                        modifier = Modifier.testTag("open_full_scanner_btn")
                    ) {
                        Text(if (isHindi) "फुल स्कैनर" else "Full Scanner", color = TelemetryCyan)
                    }
                }
            )
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = showGainers,
                    onClick = { showGainers = true },
                    label = { Text(if (isHindi) "टॉप गेनर्स" else "Top Gainers") },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = BullishEmeraldBg,
                        selectedLabelColor = BullishEmerald
                    ),
                    modifier = Modifier.testTag("dashboard_gainers_tab")
                )
                FilterChip(
                    selected = !showGainers,
                    onClick = { showGainers = false },
                    label = { Text(if (isHindi) "टॉप लूज़र्स" else "Top Losers") },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = BearishCrimsonBg,
                        selectedLabelColor = BearishCrimson
                    ),
                    modifier = Modifier.testTag("dashboard_losers_tab")
                )
            }
            Spacer(Modifier.height(8.dp))
            val listToShow = if (showGainers) topGainers else topLosers
            if (listToShow.isEmpty()) {
                EmptyTerminalHint(
                    if (state.isRefreshingMarket) "Fetching NSE constituent quotes..."
                    else "No stock quotes loaded yet. Tap Refresh above."
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    listToShow.forEach { stock ->
                        CompactMoverRow(stock = stock, onAdd = { onAddToWatchlist(stock) })
                    }
                }
            }
        }

        // SECTION 5: MARKET BREADTH CHART + DATE FILTER
        item {
            SectionHeader(
                title = if (isHindi) "5. ऐतिहासिक मार्केट ब्रेड्थ चार्ट" else "5. Market Breadth Chart",
                subtitle = if (isHindi) "ओपनिंग बनाम वर्तमान और 5-मिनट स्नैपशॉट" else "Opening vs current & 5-minute intraday snapshots"
            )
            Spacer(Modifier.height(6.dp))
            if (availableDates.isNotEmpty()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(availableDates) { dateStr ->
                        val selected = dateStr == state.selectedHistoryDate
                        FilterChip(
                            selected = selected,
                            onClick = { onSelectHistoryDate(dateStr) },
                            label = { Text(dateStr, style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
            }
            MarketBreadthHistoryChart(points = historyPoints, isHindi = isHindi)
        }

        // SECTION 6: INTRADAY OPPORTUNITIES
        item {
            SectionHeader(
                title = if (isHindi) "6. इंट्राडे ट्रेडिंग अवसर" else "6. Intraday Opportunities",
                subtitle = if (isHindi) "EMA 9/21 + VWAP + RSI + MACD + वॉल्यूम संगम" else "Confluence signals • Risk-managed, never guaranteed",
                trailing = {
                    TextButton(
                        onClick = { onNavigateToTab(2) },
                        modifier = Modifier.testTag("view_all_signals_btn")
                    ) {
                        Text(if (isHindi) "सभी सिग्नल" else "All Signals", color = TelemetryCyan)
                    }
                }
            )
            Spacer(Modifier.height(8.dp))
            val previewSignals = state.intradaySignals.take(4)
            if (previewSignals.isEmpty()) {
                EmptyTerminalHint(
                    if (isHindi) "सत्यापित और पूर्ण तकनीकी डेटा मिलने पर इंट्राडे सिग्नल दिखाई देंगे।"
                    else "Awaiting complete technical indicators (VWAP, EMA 9/21, RSI, MACD). Incomplete/stale data is suppressed."
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    previewSignals.forEach { sig ->
                        IntradaySignalCompactCard(sig, isHindi)
                    }
                }
            }
        }

        // SECTION 7: MARKET ALERTS & GLOBAL INDIA-US NEWS IMPACT
        item {
            SectionHeader(
                title = if (isHindi) "7. भारत-अमेरिका सरकार और ग्लोबल न्यूज़" else "7. Market Alerts & India-US Policy Impact",
                subtitle = "${state.newsActiveSources}/${state.newsTotalSources} verified feeds active",
                trailing = {
                    TextButton(
                        onClick = { onNavigateToTab(3) },
                        modifier = Modifier.testTag("open_intel_hub_btn")
                    ) {
                        Text(if (isHindi) "20 आयाम देखें" else "20 Dimensions", color = SaffronAmber)
                    }
                }
            )
            Spacer(Modifier.height(8.dp))
            val topNews = state.officialNews.take(4)
            if (topNews.isEmpty()) {
                EmptyTerminalHint(state.newsError ?: "Syncing official PIB, RBI, SEBI, Federal Reserve & White House feeds...")
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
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

@Composable
private fun IndexTerminalTile(
    quote: IndexQuote?,
    fallbackName: String,
    isHindi: Boolean,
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
        border = BorderStroke(1.dp, HairlineBorder),
        shape = RoundedCornerShape(14.dp),
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (quote != null) (if (isHindi) quote.nameHi else quote.nameEn) else fallbackName,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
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
                color = color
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
        color = SlateCard,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, HairlineBorder)
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)) {
            Text(
                text = if (isHindi) macro.labelHi else macro.labelEn,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "${macro.unit}${formatInrPrice(macro.price)}",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = formatSignedPct(pct),
                    style = MaterialTheme.typography.labelSmall,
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
    onAdd: () -> Unit
) {
    val isUp = stock.changePercent >= 0
    val color = if (isUp) BullishEmerald else BearishCrimson
    Surface(
        color = CarbonSurface,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, HairlineBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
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
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = "₹${formatInrPrice(stock.price)}",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = formatSignedPct(stock.changePercent),
                    style = MaterialTheme.typography.labelMedium,
                    color = color,
                    fontWeight = FontWeight.Bold
                )
            }
            IconButton(
                onClick = onAdd,
                modifier = Modifier.size(40.dp)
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
    isHindi: Boolean
) {
    val (bg, accent) = when (signal.action) {
        SignalAction.BUY -> BullishEmeraldBg to BullishEmerald
        SignalAction.SELL -> BearishCrimsonBg to BearishCrimson
        SignalAction.WAIT -> SlateCard to SaffronAmber
    }
    Card(
        colors = CardDefaults.cardColors(containerColor = CarbonSurface),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.5f)),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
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
        Text(text = value, style = MaterialTheme.typography.labelMedium, color = color, fontWeight = FontWeight.Bold)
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
        shape = RoundedCornerShape(14.dp),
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
fun EmptyTerminalHint(message: String) {
    Surface(
        color = CarbonSurface,
        shape = RoundedCornerShape(12.dp),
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
