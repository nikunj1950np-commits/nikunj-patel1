package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import com.example.domain.model.AppLanguage
import com.example.domain.model.HistoricalBreadthPoint
import com.example.domain.model.IndexListCategory
import com.example.domain.model.MarketBreadthSummary
import com.example.domain.model.MarketUniverse
import com.example.domain.model.SectorMetrics
import com.example.domain.model.SectorTrend
import com.example.domain.model.UniverseDetailedBreadth
import com.example.domain.model.toIndexListCategory
import com.example.ui.components.BreadthProgressBar
import com.example.ui.components.DataStatusBadge
import com.example.ui.components.DivergenceAlertBanner
import com.example.ui.components.MarketBreadthHistoryChart
import com.example.ui.components.SectionHeader
import com.example.ui.components.formatCompactVolume
import com.example.ui.components.formatInrPrice
import com.example.ui.components.formatIstTimestamp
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
import com.example.ui.viewmodel.TerminalUiState
import java.util.Locale

@Composable
fun BreadthAndSectorsScreen(
    state: TerminalUiState,
    historyPoints: List<HistoricalBreadthPoint>,
    availableDates: List<String>,
    onSelectUniverse: (MarketUniverse) -> Unit,
    onSelectHistoryDate: (String) -> Unit,
    onOpenStockAnalysis: (String) -> Unit = {},
    onOpenIndexConstituents: (IndexListCategory) -> Unit = {},
    onRefresh: () -> Unit = {},
    onEnsureBreadthLoaded: () -> Unit = {}
) {
    val isHindi = state.language == AppLanguage.HI
    val universeCount = MarketUniverse.entries.size
    var subTab by remember { mutableIntStateOf(0) } // 0 = Breadth Explorer & Universes, 1 = 15 Sectors, 2 = Rotation & History
    var selectedDetailUniverse by remember { mutableStateOf(state.selectedUniverse) }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    // Keep constituent explorer synced whenever selectedUniverse changes from Dashboard or card click
    LaunchedEffect(state.selectedUniverse) {
        selectedDetailUniverse = state.selectedUniverse
    }

    // Phase 1: Automatically retry core Breadth data when opening the Breadth tab if unavailable/empty
    LaunchedEffect(Unit) {
        if (state.breadthByUniverse.isEmpty() ||
            state.breadthByUniverse.values.all { it.trackedCount == 0 } ||
            state.isBreadthUsingCachedData
        ) {
            onEnsureBreadthLoaded()
        }
    }

    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianCanvas)
            .testTag("breadth_and_sectors_screen"),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .testTag("breadth_subtabs_row"),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val tabs = listOf(
                    if (isHindi) "ब्रेड्थ ($universeCount इंडेक्स)" else "Breadth & $universeCount Indices",
                    if (isHindi) "15 सेक्टर स्कैनर" else "15 Sectors",
                    if (isHindi) "रोटेशन और इतिहास" else "Rotation & History"
                )
                tabs.forEachIndexed { idx, label ->
                    FilterChip(
                        selected = subTab == idx,
                        onClick = { subTab = idx },
                        label = {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = TelemetryCyanBg,
                            selectedLabelColor = TelemetryCyan
                        ),
                        modifier = Modifier.testTag("breadth_subtab_$idx")
                    )
                }
            }
        }

        if (state.isBreadthUsingCachedData) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = SaffronAmberBg),
                    border = BorderStroke(1.dp, SaffronAmber.copy(alpha = 0.55f)),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("breadth_cached_banner")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (isHindi) {
                                "स्थानीय कैश्ड स्नैपशॉट दिखाया जा रहा है • ताज़ा NSE डेटा सिंक हो रहा है..."
                            } else {
                                "Showing Cached Local Snapshot (Historical) • Syncing fresh NSE feed..."
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = SaffronAmber,
                            modifier = Modifier.weight(1f)
                        )
                        if (state.isRefreshingMarket) {
                            CircularProgressIndicator(
                                color = SaffronAmber,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                }
            }
        }

        item {
            DivergenceAlertBanner(state.marketAssessment, isHindi)
        }

        when (subTab) {
            0 -> {
                // Detailed Live Breadth Constituent Explorer across ALL Universes
                item {
                    DetailedIndexBreadthExplorerCard(
                        selectedUniverse = selectedDetailUniverse,
                        detailedMap = state.detailedBreadthByUniverse,
                        isRefreshing = state.isRefreshingMarket,
                        isHindi = isHindi,
                        onSelectDetailUniverse = { univ ->
                            selectedDetailUniverse = univ
                            onSelectUniverse(univ)
                        },
                        onOpenStockAnalysis = onOpenStockAnalysis,
                        onOpenFullConstituents = onOpenIndexConstituents,
                        onRefresh = onRefresh
                    )
                }

                item {
                    SectionHeader(
                        title = if (isHindi) "संपूर्ण भारतीय मार्केट ब्रेड्थ डैशबोर्ड ($universeCount इंडेक्स)" else "Complete Indian Market Breadth ($universeCount Universes)",
                        subtitle = if (isHindi) "किसी भी इंडेक्स कार्ड पर टैप करके उसके सभी शेयर देखें" else "Independent breadth per universe • Tap any universe card to inspect its constituents"
                    )
                }

                if (state.breadthByUniverse.isEmpty()) {
                    item {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = CarbonSurface),
                            border = BorderStroke(1.dp, HairlineBorder),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("breadth_loading_or_empty_card")
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                if (state.isRefreshingMarket) {
                                    CircularProgressIndicator(color = TelemetryCyan, modifier = Modifier.size(28.dp))
                                    Text(
                                        text = if (isHindi) "लाइव NSE ब्रेड्थ डेटा सिंक हो रहा है..." else "Syncing verified NSE market breadth across all $universeCount indices...",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                } else {
                                    Text(
                                        text = if (isHindi) "ब्रेड्थ डेटा अभी लोड नहीं हुआ है। पुनः प्रयास करें।" else "Market breadth data is currently unavailable. Tap Refresh to sync NSE feeds.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = SaffronAmber
                                    )
                                    Button(
                                        onClick = onRefresh,
                                        colors = ButtonDefaults.buttonColors(containerColor = TelemetryCyan, contentColor = ObsidianCanvas),
                                        modifier = Modifier.testTag("breadth_retry_btn")
                                    ) {
                                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Refresh Market Breadth", fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }
                } else {
                    items(MarketUniverse.entries, key = { it.id }) { universe ->
                        val summary = state.breadthByUniverse[universe]
                        if (summary != null) {
                            UniverseBreadthCard(
                                summary = summary,
                                isSelected = universe == selectedDetailUniverse,
                                isHindi = isHindi,
                                onSelect = {
                                    selectedDetailUniverse = universe
                                    onSelectUniverse(universe)
                                    onOpenIndexConstituents(universe.toIndexListCategory())
                                }
                            )
                        }
                    }
                }
            }

            1 -> {
                item {
                    SectionHeader(
                        title = if (isHindi) "15 NSE सेक्टर लाइव स्कैनर + RS बनाम निफ्टी" else "15 NSE Sector Live Scanner + RS vs Nifty 50",
                        subtitle = if (isHindi) "निफ्टी 50 के मुकाबले सापेक्ष शक्ति • किसी भी शेयर पर टैप करें" else "Relative Strength vs Nifty 50 • Tap any leader/laggard stock for AI Analysis"
                    )
                }
                val rsMap = state.sectorRotationIntel.rankedSectors.associateBy { it.metrics.sector }
                items(state.sectorMetrics, key = { it.sector.id }) { sec ->
                    SectorDetailCard(
                        sec = sec,
                        rsItem = rsMap[sec.sector],
                        isHindi = isHindi,
                        onOpenStockAnalysis = onOpenStockAnalysis
                    )
                }
            }

            else -> {
                item {
                    val rotIntel = state.sectorRotationIntel
                    Card(
                        colors = CardDefaults.cardColors(containerColor = SlateCard),
                        border = BorderStroke(1.dp, TelemetryCyan.copy(alpha = 0.5f)),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = if (isHindi) "मॉड्यूल 14: सेक्टर रोटेशन इंटेलिजेंस (RS बनाम निफ्टी 50)" else "MODULE 14: Sector Rotation Intelligence (RS vs Nifty 50)",
                                style = MaterialTheme.typography.titleSmall,
                                color = TelemetryCyan,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = if (isHindi) rotIntel.aiSummaryHi else rotIntel.aiSummaryEn,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            if (rotIntel.strongestThree.isNotEmpty()) {
                                Text(
                                    text = if (isHindi) "सबसे मजबूत 3 सेक्टर (उच्च सापेक्ष शक्ति)" else "Strongest 3 Sectors (Outperforming Nifty 50)",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = BullishEmerald,
                                    fontWeight = FontWeight.Bold
                                )
                                rotIntel.strongestThree.forEach { item ->
                                    Text(
                                        text = "• ${item.metrics.sector.shortName} (RS ${formatSignedPct(item.relativeStrengthVsNifty)}): ${if (isHindi) item.reasonHi else item.reasonEn}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            if (rotIntel.weakestThree.isNotEmpty()) {
                                Text(
                                    text = if (isHindi) "सबसे कमजोर 3 सेक्टर (सापेक्ष कमजोरी)" else "Weakest 3 Sectors (Lagging Nifty 50)",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = BearishCrimson,
                                    fontWeight = FontWeight.Bold
                                )
                                rotIntel.weakestThree.forEach { item ->
                                    Text(
                                        text = "• ${item.metrics.sector.shortName} (RS ${formatSignedPct(item.relativeStrengthVsNifty)}): ${if (isHindi) item.reasonHi else item.reasonEn}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    val rotation = state.sectorRotation
                    SectionHeader(
                        title = if (isHindi) "सेक्टर रोटेशन स्कैनर" else "Sector Rotation Scanner",
                        subtitle = if (isHindi) rotation?.proxyDisclaimerHi else rotation?.proxyDisclaimerEn
                    )
                    Spacer(Modifier.height(8.dp))
                    if (rotation != null) {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = SaffronAmberBg),
                            border = BorderStroke(1.dp, SaffronAmber.copy(alpha = 0.5f)),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(
                                    text = if (isHindi) "सत्र नेतृत्व परिवर्तन" else "Session Leadership Tracker",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = SaffronAmber
                                )
                                Spacer(Modifier.height(3.dp))
                                Text(
                                    text = if (isHindi) rotation.leadershipChangeNoteHi else rotation.leadershipChangeNoteEn,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            RotationListCard(
                                title = if (isHindi) "सबसे मजबूत 5 सेक्टर" else "Strongest 5 Sectors",
                                items = rotation.strongestFive,
                                isPositive = true,
                                modifier = Modifier.weight(1f)
                            )
                            RotationListCard(
                                title = if (isHindi) "सबसे कमजोर 5 सेक्टर" else "Weakest 5 Sectors",
                                items = rotation.weakestFive,
                                isPositive = false,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            RotationListCard(
                                title = if (isHindi) "मजबूती बढ़ते सेक्टर" else "Gaining Strength",
                                items = rotation.gainingStrength,
                                isPositive = true,
                                modifier = Modifier.weight(1f)
                            )
                            RotationListCard(
                                title = if (isHindi) "कमजोर होते सेक्टर" else "Losing Strength",
                                items = rotation.losingStrength,
                                isPositive = false,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                item {
                    Spacer(Modifier.height(4.dp))
                    SectionHeader(
                        title = if (isHindi) "ऐतिहासिक मार्केट ब्रेड्थ तुलना" else "Historical Market Breadth & Comparison",
                        subtitle = if (isHindi) "ओपनिंग बनाम वर्तमान और पिछला दिन" else "Opening vs Current Breadth & Previous Day comparison"
                    )
                    Spacer(Modifier.height(8.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(availableDates) { dateStr ->
                            FilterChip(
                                selected = dateStr == state.selectedHistoryDate,
                                onClick = { onSelectHistoryDate(dateStr) },
                                label = { Text(dateStr, style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    MarketBreadthHistoryChart(points = historyPoints, isHindi = isHindi)
                    Spacer(Modifier.height(8.dp))

                    val openSnap = state.openingBreadthToday
                    val prevSnap = state.previousDayBreadth
                    val current = state.breadthByUniverse[state.selectedUniverse]
                    Card(
                        colors = CardDefaults.cardColors(containerColor = CarbonSurface),
                        border = BorderStroke(1.dp, HairlineBorder),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "Opening vs Current (${state.selectedUniverse.titleEn})",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Opening Snapshot: ${openSnap?.let { "${it.advancing} UP / ${it.declining} DN (A/D ${String.format(Locale.US, "%.2f", it.adRatio)}) at ${it.timeLabel}" } ?: "Captured on first sync of session"}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "Current Breadth: ${current?.let { "${it.advancing} UP / ${it.declining} DN (A/D ${String.format(Locale.US, "%.2f", it.adRatio)})" } ?: "—"}",
                                style = MaterialTheme.typography.bodySmall,
                                color = TelemetryCyan
                            )
                            Text(
                                text = "Previous Day Close: ${prevSnap?.let { "${it.dateStr} — ${it.advancing} UP / ${it.declining} DN (A/D ${String.format(Locale.US, "%.2f", it.adRatio)})" } ?: "Will populate automatically after next trading date"}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun UniverseBreadthCard(
    summary: MarketBreadthSummary,
    isSelected: Boolean,
    isHindi: Boolean,
    onSelect: () -> Unit
) {
    Card(
        onClick = onSelect,
        colors = CardDefaults.cardColors(containerColor = if (isSelected) SlateCard else CarbonSurface),
        border = BorderStroke(1.dp, if (isSelected) TelemetryCyan else HairlineBorder),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("universe_breadth_card_${summary.universe.id}")
    ) {
        Column(modifier = Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = if (isHindi) summary.universe.titleHi else summary.universe.titleEn,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (summary.indexChangePercent != null) {
                            Text(
                                text = formatSignedPct(summary.indexChangePercent),
                                style = MaterialTheme.typography.labelMedium,
                                color = if (summary.indexChangePercent >= 0) BullishEmerald else BearishCrimson,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                    Text(
                        text = summary.coverageNote,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                DataStatusBadge(summary.dataStatus, isHindi)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                MetricMini("Available", "${summary.trackedCount}/${summary.officialCount}", MaterialTheme.colorScheme.onSurface)
                MetricMini("Missing", "${summary.missingCount}", if (summary.missingCount > 0) SaffronAmber else NeutralSlate)
                MetricMini("UP", "${summary.advancing} (${String.format(Locale.US, "%.0f%%", summary.advancingPct)})", BullishEmerald)
                MetricMini("DOWN", "${summary.declining} (${String.format(Locale.US, "%.0f%%", summary.decliningPct)})", BearishCrimson)
                MetricMini("A/D", String.format(Locale.US, "%.2f", summary.adRatio), TelemetryCyan)
            }

            BreadthProgressBar(summary.advancing, summary.declining, summary.unchanged)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${if (isHindi) "बाजार शक्ति" else "Coverage ${String.format(Locale.US, "%.0f%%", summary.coveragePct)}"}: ${if (isHindi) summary.overallStrengthHi else summary.overallStrengthEn}",
                    style = MaterialTheme.typography.labelSmall,
                    color = TelemetryCyan,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = if (isHindi) "शेयर देखें →" else "Constituents →",
                    style = MaterialTheme.typography.labelSmall,
                    color = TelemetryCyan,
                    fontWeight = FontWeight.Bold
                )
            }
            if (summary.lastUpdatedEpochMs > 0L) {
                Text(
                    text = "Snapshot: ${formatIstTimestamp(summary.lastUpdatedEpochMs)} • Source: ${summary.source}",
                    style = MaterialTheme.typography.labelSmall,
                    color = NeutralSlate
                )
            }
        }
    }
}

@Composable
private fun SectorDetailCard(
    sec: SectorMetrics,
    rsItem: com.example.domain.model.SectorRelativeStrengthItem?,
    isHindi: Boolean,
    onOpenStockAnalysis: (String) -> Unit
) {
    val (trendBg, trendFg) = when (sec.trend) {
        SectorTrend.BULLISH -> BullishEmeraldBg to BullishEmerald
        SectorTrend.BEARISH -> BearishCrimsonBg to BearishCrimson
        SectorTrend.NEUTRAL -> SlateCard to SaffronAmber
    }
    Card(
        colors = CardDefaults.cardColors(containerColor = CarbonSurface),
        border = BorderStroke(1.dp, HairlineBorder),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (isHindi) sec.sector.titleHi else sec.sector.titleEn,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Constituents: ${sec.totalConstituents} • Vol: ${formatCompactVolume(sec.totalVolume)} • Flow: ${String.format(Locale.US, "%+.2f", sec.proxyMoneyFlowScore)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (rsItem != null) {
                        val rsPos = rsItem.relativeStrengthVsNifty >= 0.0
                        Surface(
                            color = if (rsPos) TelemetryCyanBg else BearishCrimsonBg,
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                text = "RS ${formatSignedPct(rsItem.relativeStrengthVsNifty)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (rsPos) TelemetryCyan else BearishCrimson,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 3.dp)
                            )
                        }
                    }
                    Text(
                        text = if (sec.hasSufficientData) formatSignedPct(sec.pctChange) else "N/A",
                        style = MaterialTheme.typography.labelLarge,
                        color = when {
                            !sec.hasSufficientData -> MaterialTheme.colorScheme.onSurfaceVariant
                            sec.pctChange >= 0 -> BullishEmerald
                            else -> BearishCrimson
                        },
                        fontWeight = FontWeight.Bold
                    )
                    Surface(
                        color = trendBg,
                        shape = RoundedCornerShape(6.dp),
                        border = BorderStroke(1.dp, trendFg.copy(alpha = 0.5f))
                    ) {
                        Text(
                            text = if (isHindi) sec.trend.labelHi else sec.trend.labelEn,
                            style = MaterialTheme.typography.labelSmall,
                            color = trendFg,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                        )
                    }
                }
            }

            BreadthProgressBar(sec.upCount, sec.downCount, sec.unchangedCount)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "UP ${sec.upCount} / DN ${sec.downCount} / UNCH ${sec.unchangedCount}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                val topStock = sec.strongestStock
                Text(
                    text = "Top: ${topStock?.let { "${it.shortSymbol} (${formatSignedPct(it.changePercent)}) →" } ?: "—"}",
                    style = MaterialTheme.typography.labelSmall,
                    color = BullishEmerald,
                    modifier = if (topStock != null) {
                        Modifier
                            .clickable { onOpenStockAnalysis(topStock.symbol) }
                            .padding(vertical = 4.dp)
                    } else Modifier
                )
            }
            if (sec.weakestStock != null) {
                val weakStock = sec.weakestStock
                Text(
                    text = "Weakest: ${weakStock.shortSymbol} (${formatSignedPct(weakStock.changePercent)}) →",
                    style = MaterialTheme.typography.labelSmall,
                    color = BearishCrimson,
                    modifier = Modifier
                        .clickable { onOpenStockAnalysis(weakStock.symbol) }
                        .padding(vertical = 4.dp)
                )
            }
            if (rsItem != null) {
                Text(
                    text = if (isHindi) rsItem.reasonHi else rsItem.reasonEn,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun RotationListCard(
    title: String,
    items: List<SectorMetrics>,
    isPositive: Boolean,
    modifier: Modifier = Modifier
) {
    val accent = if (isPositive) BullishEmerald else BearishCrimson
    Card(
        colors = CardDefaults.cardColors(containerColor = CarbonSurface),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.35f)),
        shape = RoundedCornerShape(12.dp),
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(text = title, style = MaterialTheme.typography.labelMedium, color = accent, fontWeight = FontWeight.Bold)
            items.forEach { sec ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = sec.sector.shortName,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = formatSignedPct(sec.pctChange),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (sec.pctChange >= 0) BullishEmerald else BearishCrimson
                    )
                }
            }
        }
    }
}

@Composable
private fun DetailedIndexBreadthExplorerCard(
    selectedUniverse: MarketUniverse,
    detailedMap: Map<MarketUniverse, UniverseDetailedBreadth>,
    isRefreshing: Boolean,
    isHindi: Boolean,
    onSelectDetailUniverse: (MarketUniverse) -> Unit,
    onOpenStockAnalysis: (String) -> Unit,
    onOpenFullConstituents: (IndexListCategory) -> Unit,
    onRefresh: () -> Unit
) {
    val allUniverses = MarketUniverse.entries
    val detail = detailedMap[selectedUniverse]
    var showAllConstituents by remember(selectedUniverse) { mutableStateOf(false) }

    Card(
        colors = CardDefaults.cardColors(containerColor = SlateCard),
        border = BorderStroke(1.2.dp, TelemetryCyan.copy(alpha = 0.5f)),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("detailed_breadth_explorer_card")
    ) {
        Column(modifier = Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (isHindi) {
                            "इंडेक्स ब्रेड्थ: ${selectedUniverse.titleHi}"
                        } else {
                            "Constituent Explorer: ${selectedUniverse.titleEn}"
                        },
                        style = MaterialTheme.typography.titleSmall,
                        color = TelemetryCyan,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.testTag("detailed_explorer_title")
                    )
                    Text(
                        text = "VWAP / EMA 9/20/21/50/200 • 52W High/Low • Tap any stock for Chart",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(
                        onClick = { onOpenFullConstituents(selectedUniverse.toIndexListCategory()) },
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                        modifier = Modifier.testTag("open_full_constituents_explorer_btn")
                    ) {
                        Text(
                            text = if (isHindi) "पूरा एक्सप्लोरर →" else "Full List →",
                            style = MaterialTheme.typography.labelSmall,
                            color = TelemetryCyan,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    TextButton(onClick = onRefresh, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)) {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh breadth", tint = TelemetryCyan, modifier = Modifier.size(15.dp))
                    }
                }
            }

            // Horizontally scrollable selector chips for ALL Universes
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.testTag("detail_breadth_universes_row")
            ) {
                items(allUniverses, key = { it.id }) { univ ->
                    FilterChip(
                        selected = selectedUniverse == univ,
                        onClick = { onSelectDetailUniverse(univ) },
                        label = { Text(if (isHindi) univ.titleHi else univ.titleEn, style = MaterialTheme.typography.labelSmall) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = TelemetryCyanBg,
                            selectedLabelColor = TelemetryCyan,
                            containerColor = CarbonSurface
                        ),
                        modifier = Modifier.testTag("detail_breadth_chip_${univ.id}")
                    )
                }
            }

            if (detail == null) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (isRefreshing) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = TelemetryCyan)
                    }
                    Text(
                        text = if (isRefreshing) "Computing constituent breadth & technical percentages..." else "Sync market data to view detailed breadth internals.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                // Bullish / Bearish Breadth Badge + A/D counts
                // Direction is shown only when coverage meets the universe minimum; otherwise it is withheld.
                val sufficientCoverage = detail.isSufficientCoverage
                val badgeBg = when {
                    !sufficientCoverage -> MaterialTheme.colorScheme.surfaceVariant
                    detail.isBullishBreadth -> BullishEmeraldBg
                    else -> BearishCrimsonBg
                }
                val badgeFg = when {
                    !sufficientCoverage -> MaterialTheme.colorScheme.onSurfaceVariant
                    detail.isBullishBreadth -> BullishEmerald
                    else -> BearishCrimson
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Surface(
                            color = badgeBg,
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, badgeFg.copy(alpha = 0.6f))
                        ) {
                            Text(
                                text = when {
                                    !sufficientCoverage -> "INSUFFICIENT COVERAGE"
                                    detail.isBullishBreadth -> "BULLISH BREADTH"
                                    else -> "BEARISH BREADTH"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = badgeFg,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                        DataStatusBadge(detail.dataStatus, isHindi)
                    }
                    Text(
                        text = "Adv ${detail.advancing} / Dec ${detail.declining} / Unch ${detail.unchanged} • A/D ${String.format(Locale.US, "%.2f", detail.adRatio)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                Text(
                    text = "Coverage: ${detail.totalTracked}/${detail.officialCount} (${String.format(Locale.US, "%.0f%%", detail.coveragePct)}) • Missing: ${detail.missingCount} • ${detail.source}",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (detail.missingCount > 0) SaffronAmber else BullishEmerald
                )

                BreadthProgressBar(detail.advancing, detail.declining, detail.unchanged)

                // Technical Internals Grid: % Above VWAP, EMA 9/20/21/50/200, 52W High/Low
                Surface(color = CarbonSurface, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            MetricMini(
                                "% > VWAP",
                                detail.pctAboveVwap?.let { String.format(Locale.US, "%.0f%%", it) } ?: "—",
                                if ((detail.pctAboveVwap ?: 0.0) >= 50.0) BullishEmerald else BearishCrimson
                            )
                            MetricMini(
                                "% > EMA9",
                                detail.pctAboveEma9?.let { String.format(Locale.US, "%.0f%%", it) } ?: "—",
                                if ((detail.pctAboveEma9 ?: 0.0) >= 50.0) BullishEmerald else BearishCrimson
                            )
                            MetricMini(
                                "% > EMA21",
                                detail.pctAboveEma21?.let { String.format(Locale.US, "%.0f%%", it) } ?: "—",
                                if ((detail.pctAboveEma21 ?: 0.0) >= 50.0) BullishEmerald else BearishCrimson
                            )
                            MetricMini("52W H / L", "${detail.new52WeekHighs} / ${detail.new52WeekLows}", SaffronAmber)
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("breadth_ema_20_50_200_row"),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            MetricMini(
                                "% > EMA20",
                                detail.pctAboveEma20?.let { String.format(Locale.US, "%.0f%%", it) } ?: "—",
                                if ((detail.pctAboveEma20 ?: 0.0) >= 50.0) BullishEmerald else BearishCrimson
                            )
                            MetricMini(
                                "% > EMA50",
                                detail.pctAboveEma50?.let { String.format(Locale.US, "%.0f%%", it) } ?: "—",
                                if ((detail.pctAboveEma50 ?: 0.0) >= 50.0) BullishEmerald else BearishCrimson
                            )
                            MetricMini(
                                "% > EMA200",
                                detail.pctAboveEma200?.let { String.format(Locale.US, "%.0f%%", it) } ?: "—",
                                if ((detail.pctAboveEma200 ?: 0.0) >= 50.0) BullishEmerald else BearishCrimson
                            )
                            MetricMini(
                                "Updated",
                                if (detail.lastUpdatedEpochMs > 0L) formatIstTimestamp(detail.lastUpdatedEpochMs).substringAfterLast(", ") else "—",
                                NeutralSlate
                            )
                        }
                    }
                }

                // Strongest 5 Stocks (Clickable -> Stock Detail)
                if (detail.strongestStocks.isNotEmpty()) {
                    Text(
                        text = if (isHindi) "सबसे मजबूत शेयर (चार्ट के लिए टैप करें)" else "Strongest Constituents (Tap for Chart)",
                        style = MaterialTheme.typography.labelSmall,
                        color = BullishEmerald,
                        fontWeight = FontWeight.Bold
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(detail.strongestStocks, key = { "strong_${it.symbol}" }) { q ->
                            Surface(
                                color = BullishEmeraldBg.copy(alpha = 0.55f),
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, BullishEmerald.copy(alpha = 0.45f)),
                                modifier = Modifier
                                    .clickable { onOpenStockAnalysis(q.symbol) }
                                    .testTag("breadth_strong_${q.shortSymbol}")
                            ) {
                                Text(
                                    text = "${q.shortSymbol} ${formatSignedPct(q.changePercent)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = BullishEmerald,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                }

                // Weakest 5 Stocks (Clickable -> Stock Detail)
                if (detail.weakestStocks.isNotEmpty()) {
                    Text(
                        text = if (isHindi) "सबसे कमजोर शेयर (चार्ट के लिए टैप करें)" else "Weakest Constituents (Tap for Chart)",
                        style = MaterialTheme.typography.labelSmall,
                        color = BearishCrimson,
                        fontWeight = FontWeight.Bold
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(detail.weakestStocks, key = { "weak_${it.symbol}" }) { q ->
                            Surface(
                                color = BearishCrimsonBg.copy(alpha = 0.55f),
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, BearishCrimson.copy(alpha = 0.45f)),
                                modifier = Modifier
                                    .clickable { onOpenStockAnalysis(q.symbol) }
                                    .testTag("breadth_weak_${q.shortSymbol}")
                            ) {
                                Text(
                                    text = "${q.shortSymbol} ${formatSignedPct(q.changePercent)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = BearishCrimson,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                }

                // Expandable Full Constituent List
                if (detail.constituents.isNotEmpty()) {
                    HorizontalDivider(color = HairlineBorder)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showAllConstituents = !showAllConstituents }
                            .padding(vertical = 4.dp)
                            .testTag("toggle_breadth_constituents_btn"),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (showAllConstituents) "Hide All ${detail.constituents.size} Constituents" else "View All ${detail.constituents.size} Clickable Constituents",
                            style = MaterialTheme.typography.labelMedium,
                            color = TelemetryCyan,
                            fontWeight = FontWeight.Bold
                        )
                        Icon(
                            imageVector = if (showAllConstituents) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = "Toggle constituents",
                            tint = TelemetryCyan,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    if (showAllConstituents) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            detail.constituents.forEach { q ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(CarbonSurface, RoundedCornerShape(8.dp))
                                        .clickable { onOpenStockAnalysis(q.symbol) }
                                        .padding(horizontal = 10.dp, vertical = 7.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = q.shortSymbol,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            text = q.name,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1
                                        )
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            text = "₹${formatInrPrice(q.price)}",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onBackground,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = formatSignedPct(q.changePercent),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = if (q.changePercent >= 0) BullishEmerald else BearishCrimson,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MetricMini(label: String, value: String, color: androidx.compose.ui.graphics.Color) {
    Column {
        Text(text = label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(text = value, style = MaterialTheme.typography.labelMedium, color = color, fontWeight = FontWeight.Bold)
    }
}
