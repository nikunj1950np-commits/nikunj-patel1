package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.OpenInNew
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
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.domain.model.AppLanguage
import com.example.domain.model.DataStatus
import com.example.domain.model.FiiDiiHistoryPoint
import com.example.domain.model.FiiDiiPeriod
import com.example.ui.components.DataStatusBadge
import com.example.ui.components.formatInrPrice
import com.example.ui.components.formatSignedNum
import com.example.ui.theme.BearishCrimson
import com.example.ui.theme.BullishEmerald
import com.example.ui.theme.CarbonSurface
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.NeutralSlate
import com.example.ui.theme.ObsidianCanvas
import com.example.ui.theme.SaffronAmber
import com.example.ui.theme.SlateCard
import com.example.ui.theme.TelemetryCyan
import com.example.ui.theme.TelemetryCyanBg
import com.example.ui.viewmodel.AsyncPanelState
import com.example.ui.viewmodel.TerminalUiState
import kotlin.math.abs

/**
 * Module 5 Dedicated Screen: Live FII / DII Institutional Intelligence Dashboard
 * Tracks FII/DII Gross Buying, Selling, Net Buying/Selling, Index Futures Long/Short & Options availability,
 * Daily / Weekly / Monthly trends, Historical Room chart, and AI Institutional Interpretation.
 * Strictly labels EOD / DELAYED / UNAVAILABLE and never fabricates institutional crores.
 */
@Composable
fun FiiDiiIntelligenceScreen(
    state: TerminalUiState,
    history: List<FiiDiiHistoryPoint>,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onGenerateAiInterpretation: () -> Unit,
    onOpenUrl: (String) -> Unit
) {
    BackHandler(onBack = onBack)

    val isHindi = state.language == AppLanguage.HI
    var selectedPeriod by rememberSaveable { mutableStateOf(FiiDiiPeriod.DAILY) }
    val flow = state.fiiDiiFlow
    val deriv = state.fiiDiiDerivatives

    val periodSlice = remember(history, selectedPeriod) {
        history.take(selectedPeriod.days)
    }
    val periodFiiNet = remember(periodSlice, flow, selectedPeriod) {
        if (selectedPeriod == FiiDiiPeriod.DAILY) flow?.fiiNetCrore
        else periodSlice.mapNotNull { it.fiiNetCrore }.takeIf { it.isNotEmpty() }?.sum()
    }
    val periodDiiNet = remember(periodSlice, flow, selectedPeriod) {
        if (selectedPeriod == FiiDiiPeriod.DAILY) flow?.diiNetCrore
        else periodSlice.mapNotNull { it.diiNetCrore }.takeIf { it.isNotEmpty() }?.sum()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianCanvas)
    ) {
        // Header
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
                            .testTag("fiidii_back_btn")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = TelemetryCyan)
                    }
                    Column {
                        Text(
                            text = if (isHindi) "FII / DII संस्थागत इंटेलिजेंस" else "FII / DII Institutional Intelligence",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onBackground,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = flow?.let { "${it.dateStr} • ${it.source}" } ?: "NSE Official Institutional Cash Monitor",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                IconButton(
                    onClick = onRefresh,
                    enabled = !state.isRefreshingMarket,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = "Refresh FII/DII", tint = TelemetryCyan)
                }
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Period Switcher: Daily / Weekly / Monthly
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FiiDiiPeriod.entries.forEach { p ->
                        FilterChip(
                            selected = selectedPeriod == p,
                            onClick = { selectedPeriod = p },
                            label = { Text(if (isHindi) p.labelHi else p.labelEn, style = MaterialTheme.typography.labelSmall) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = TelemetryCyanBg,
                                selectedLabelColor = TelemetryCyan,
                                containerColor = CarbonSurface
                            ),
                            modifier = Modifier.testTag("fiidii_period_${p.name}")
                        )
                    }
                }
            }

            // Cash Segment Gross Buy / Sell / Net Cards
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = SlateCard),
                    border = BorderStroke(1.dp, HairlineBorder),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Cash Market Flow (${selectedPeriod.labelEn}) • ₹ Cr",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                fontWeight = FontWeight.Bold
                            )
                            DataStatusBadge(flow?.dataStatus ?: DataStatus.UNAVAILABLE, isHindi)
                        }

                        if (periodFiiNet == null && periodDiiNet == null) {
                            EmptyTerminalHint(
                                flow?.statusNote ?: "DATA NOT AVAILABLE — Official NSE FII/DII EOD endpoint did not return data on this mobile session. Tap 'Verify on NSE' below."
                            )
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                InstitutionalBucketCard(
                                    title = "FII / FPI",
                                    buyCr = if (selectedPeriod == FiiDiiPeriod.DAILY) flow?.fiiBuyCrore else null,
                                    sellCr = if (selectedPeriod == FiiDiiPeriod.DAILY) flow?.fiiSellCrore else null,
                                    netCr = periodFiiNet,
                                    modifier = Modifier.weight(1f)
                                )
                                InstitutionalBucketCard(
                                    title = "DII",
                                    buyCr = if (selectedPeriod == FiiDiiPeriod.DAILY) flow?.diiBuyCrore else null,
                                    sellCr = if (selectedPeriod == FiiDiiPeriod.DAILY) flow?.diiSellCrore else null,
                                    netCr = periodDiiNet,
                                    modifier = Modifier.weight(1f)
                                )
                            }

                            val combined = (periodFiiNet ?: 0.0) + (periodDiiNet ?: 0.0)
                            val combColor = if (combined >= 0) BullishEmerald else BearishCrimson
                            Surface(color = CarbonSurface, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("Combined Net Institutional Flow", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(
                                        text = "₹${formatSignedNum(combined)} Cr",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = combColor,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }

                        OutlinedButton(
                            onClick = { onOpenUrl("https://www.nseindia.com/reports/fii-dii") },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Verify Official NSE FII/DII Cash Report")
                        }
                    }
                }
            }

            // Index Futures Long/Short & FII Options Activity (Honest Availability)
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = CarbonSurface),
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
                            Text("FII Index Futures & Options Activity", style = MaterialTheme.typography.titleSmall, color = SaffronAmber, fontWeight = FontWeight.Bold)
                            DataStatusBadge(deriv?.dataStatus ?: DataStatus.UNAVAILABLE, isHindi)
                        }
                        Text(
                            text = "Index Futures Long/Short: ${deriv?.indexFuturesLong?.toString() ?: "DATA NOT AVAILABLE"} / ${deriv?.indexFuturesShort?.toString() ?: "DATA NOT AVAILABLE"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = deriv?.fiiOptionsSummary ?: "DATA NOT AVAILABLE — Requires NSE Participant-Wise Derivatives OI CSV / broker feed.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Historical FII/DII Net Flow Bar Chart from persisted Room records
            item {
                FiiDiiHistoricalChartCard(history)
            }

            // AI Institutional Interpretation Card
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = SlateCard),
                    border = BorderStroke(1.dp, TelemetryCyan.copy(alpha = 0.55f)),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = TelemetryCyan, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("AI Institutional Interpretation", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                            }
                            Button(
                                onClick = onGenerateAiInterpretation,
                                enabled = state.fiiDiiInterpretationState !is AsyncPanelState.Loading,
                                colors = ButtonDefaults.buttonColors(containerColor = TelemetryCyan, contentColor = ObsidianCanvas),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                modifier = Modifier.testTag("analyze_fiidii_ai_btn")
                            ) {
                                Text("Analyze", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                            }
                        }

                        if (state.aiPlaceholderNotice) {
                            Text(
                                text = if (isHindi) {
                                    "AI सुविधाओं के लिए Firebase आवश्यक है — सैंपल प्लेसहोल्डर विश्लेषण।"
                                } else {
                                    "AI features require Firebase — showing sample placeholder response."
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = SaffronAmber
                            )
                        }

                        when (val s = state.fiiDiiInterpretationState) {
                            is AsyncPanelState.Idle -> {
                                Text(
                                    text = "Tap Analyze to interpret FII buying/selling stance, DII domestic support, net institutional sentiment, and NIFTY / BANK NIFTY / SENSEX impact.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            is AsyncPanelState.Loading -> {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = TelemetryCyan)
                                    Text("Analyzing institutional cash flows...", style = MaterialTheme.typography.bodySmall, color = TelemetryCyan)
                                }
                            }

                            is AsyncPanelState.Error -> {
                                Text(s.message, style = MaterialTheme.typography.bodySmall, color = BearishCrimson)
                            }

                            is AsyncPanelState.Success -> {
                                val interp = s.data
                                Text(interp.institutionalSentiment, style = MaterialTheme.typography.titleSmall, color = TelemetryCyan, fontWeight = FontWeight.Bold)
                                Text("FII Stance: ${interp.fiiStance}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                                Text("DII Support: ${interp.diiStance}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                                Text("Index Impact: ${interp.indexImpactSummary}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text("${interp.generatedByLabel} • ${interp.generatedAtIst}", style = MaterialTheme.typography.labelSmall, color = NeutralSlate)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun InstitutionalBucketCard(
    title: String,
    buyCr: Double?,
    sellCr: Double?,
    netCr: Double?,
    modifier: Modifier = Modifier
) {
    val netColor = when {
        netCr == null -> NeutralSlate
        netCr >= 0 -> BullishEmerald
        else -> BearishCrimson
    }
    Surface(
        color = CarbonSurface,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, HairlineBorder),
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.labelMedium, color = TelemetryCyan, fontWeight = FontWeight.Bold)
            Text(
                text = if (netCr != null) "₹${formatSignedNum(netCr)} Cr" else "DATA N/A",
                style = MaterialTheme.typography.titleMedium,
                color = netColor,
                fontWeight = FontWeight.Bold
            )
            if (buyCr != null && sellCr != null) {
                Text("Buy: ₹${formatInrPrice(buyCr)} Cr", style = MaterialTheme.typography.labelSmall, color = BullishEmerald)
                Text("Sell: ₹${formatInrPrice(sellCr)} Cr", style = MaterialTheme.typography.labelSmall, color = BearishCrimson)
            }
        }
    }
}

@Composable
private fun FiiDiiHistoricalChartCard(history: List<FiiDiiHistoryPoint>) {
    Card(
        colors = CardDefaults.cardColors(containerColor = CarbonSurface),
        border = BorderStroke(1.dp, HairlineBorder),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Recorded FII vs DII Net History (${history.size} days)", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("FII", style = MaterialTheme.typography.labelSmall, color = TelemetryCyan)
                    Text("DII", style = MaterialTheme.typography.labelSmall, color = SaffronAmber)
                }
            }

            if (history.isEmpty()) {
                Text(
                    text = "No verified EOD FII/DII records persisted yet. Each successful NSE EOD sync automatically logs into local Room history for multi-day charting.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                val ordered = history.take(10).reversed()
                val maxAbs = ordered.maxOf { maxOf(abs(it.fiiNetCrore ?: 0.0), abs(it.diiNetCrore ?: 0.0), 100.0) }.toFloat()

                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(140.dp)
                ) {
                    val midY = size.height / 2f
                    drawLine(HairlineBorder, Offset(0f, midY), Offset(size.width, midY), 1.5.dp.toPx())
                    val groupW = size.width / ordered.size.coerceAtLeast(1)
                    val barW = (groupW * 0.30f).coerceIn(6f, 24f)

                    ordered.forEachIndexed { idx, pt ->
                        val baseX = idx * groupW + groupW * 0.18f
                        val fiiVal = (pt.fiiNetCrore ?: 0.0).toFloat()
                        val diiVal = (pt.diiNetCrore ?: 0.0).toFloat()

                        val fiiH = (abs(fiiVal) / maxAbs) * (midY - 12f)
                        val fiiTop = if (fiiVal >= 0f) midY - fiiH else midY
                        drawRect(
                            color = if (fiiVal >= 0f) BullishEmerald else BearishCrimson,
                            topLeft = Offset(baseX, fiiTop),
                            size = Size(barW, fiiH.coerceAtLeast(2f))
                        )

                        val diiH = (abs(diiVal) / maxAbs) * (midY - 12f)
                        val diiTop = if (diiVal >= 0f) midY - diiH else midY
                        drawRect(
                            color = if (diiVal >= 0f) TelemetryCyan else SaffronAmber,
                            topLeft = Offset(baseX + barW + 4f, diiTop),
                            size = Size(barW, diiH.coerceAtLeast(2f))
                        )
                    }
                }

                HorizontalDivider(color = HairlineBorder)
                history.take(5).forEach { pt ->
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(pt.dateStr, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            "FII ₹${formatSignedNum(pt.fiiNetCrore)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = if ((pt.fiiNetCrore ?: 0.0) >= 0) BullishEmerald else BearishCrimson
                        )
                        Text(
                            "DII ₹${formatSignedNum(pt.diiNetCrore)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = if ((pt.diiNetCrore ?: 0.0) >= 0) BullishEmerald else BearishCrimson
                        )
                    }
                }
            }
        }
    }
}
