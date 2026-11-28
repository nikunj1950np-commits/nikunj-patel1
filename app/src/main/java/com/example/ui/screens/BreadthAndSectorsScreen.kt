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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.domain.model.AppLanguage
import com.example.domain.model.HistoricalBreadthPoint
import com.example.domain.model.MarketBreadthSummary
import com.example.domain.model.MarketUniverse
import com.example.domain.model.SectorMetrics
import com.example.domain.model.SectorTrend
import com.example.ui.components.BreadthProgressBar
import com.example.ui.components.DataStatusBadge
import com.example.ui.components.DivergenceAlertBanner
import com.example.ui.components.MarketBreadthHistoryChart
import com.example.ui.components.SectionHeader
import com.example.ui.components.formatCompactVolume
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
fun BreadthAndSectorsScreen(
    state: TerminalUiState,
    historyPoints: List<HistoricalBreadthPoint>,
    availableDates: List<String>,
    onSelectUniverse: (MarketUniverse) -> Unit,
    onSelectHistoryDate: (String) -> Unit,
    onOpenStockAnalysis: (String) -> Unit = {}
) {
    val isHindi = state.language == AppLanguage.HI
    var subTab by remember { mutableIntStateOf(0) } // 0 = 9 Universes, 1 = 15 Sectors, 2 = Rotation & History

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianCanvas),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val tabs = listOf(
                    if (isHindi) "9 इंडेक्स ब्रेड्थ" else "9 Universes",
                    if (isHindi) "15 सेक्टर स्कैनर" else "15 Sectors",
                    if (isHindi) "रोटेशन और इतिहास" else "Rotation & History"
                )
                tabs.forEachIndexed { idx, label ->
                    FilterChip(
                        selected = subTab == idx,
                        onClick = { subTab = idx },
                        label = { Text(label, style = MaterialTheme.typography.labelMedium) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = TelemetryCyanBg,
                            selectedLabelColor = TelemetryCyan
                        ),
                        modifier = Modifier.testTag("breadth_subtab_$idx")
                    )
                }
            }
        }

        item {
            DivergenceAlertBanner(state.marketAssessment, isHindi)
        }

        when (subTab) {
            0 -> {
                item {
                    SectionHeader(
                        title = if (isHindi) "संपूर्ण भारतीय मार्केट ब्रेड्थ डैशबोर्ड" else "Complete Indian Market Breadth (9 Universes)",
                        subtitle = if (isHindi) "बिना डबल-काउंटिंग के प्रत्येक इंडेक्स की स्वतंत्र ब्रेड्थ" else "Independent breadth calculated per universe without double-counting"
                    )
                }
                items(MarketUniverse.entries, key = { it.id }) { universe ->
                    val summary = state.breadthByUniverse[universe]
                    if (summary != null) {
                        UniverseBreadthCard(
                            summary = summary,
                            isSelected = universe == state.selectedUniverse,
                            isHindi = isHindi,
                            onSelect = { onSelectUniverse(universe) }
                        )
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
        modifier = Modifier.fillMaxWidth()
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
                MetricMini("Tracked", "${summary.trackedCount}", MaterialTheme.colorScheme.onSurface)
                MetricMini("UP", "${summary.advancing} (${String.format(Locale.US, "%.0f%%", summary.advancingPct)})", BullishEmerald)
                MetricMini("DOWN", "${summary.declining} (${String.format(Locale.US, "%.0f%%", summary.decliningPct)})", BearishCrimson)
                MetricMini("UNCH", "${summary.unchanged}", MaterialTheme.colorScheme.onSurfaceVariant)
                MetricMini("A/D", String.format(Locale.US, "%.2f", summary.adRatio), TelemetryCyan)
            }

            BreadthProgressBar(summary.advancing, summary.declining, summary.unchanged)
            Text(
                text = "${if (isHindi) "बाजार शक्ति" else "Market Strength"}: ${if (isHindi) summary.overallStrengthHi else summary.overallStrengthEn}",
                style = MaterialTheme.typography.labelSmall,
                color = TelemetryCyan
            )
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
                        text = formatSignedPct(sec.pctChange),
                        style = MaterialTheme.typography.labelLarge,
                        color = if (sec.pctChange >= 0) BullishEmerald else BearishCrimson,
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
private fun MetricMini(label: String, value: String, color: androidx.compose.ui.graphics.Color) {
    Column {
        Text(text = label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(text = value, style = MaterialTheme.typography.labelMedium, color = color, fontWeight = FontWeight.Bold)
    }
}
