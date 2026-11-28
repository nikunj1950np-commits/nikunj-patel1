package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.model.AppLanguage
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.StockDeepAnalysis
import com.example.domain.model.StockRecommendation
import com.example.ui.components.DataStatusBadge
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
import java.util.Locale

/**
 * Module 4 Dedicated Screen: Advanced 15-Point AI Stock Analysis
 * Supports 5m, 15m, 1h, and Daily timeframes with real Canvas price + EMA 9/21 + VWAP chart,
 * numbered BUY/SELL/WAIT confirmation reasons, Entry/SL/T1/T2/R:R, Support/Resistance,
 * Breakout/Breakdown, Price Action, Volume Analysis, Delivery & FII/DII honesty notes, and company news.
 */
@Composable
fun StockDeepAnalysisScreen(
    state: TerminalUiState,
    symbol: String,
    onBack: () -> Unit,
    onSelectTimeframe: (ChartTimeframe) -> Unit,
    onRefresh: () -> Unit,
    onAddToWatchlist: (String, String, String) -> Unit,
    onOpenUrl: (String) -> Unit
) {
    BackHandler(onBack = onBack)

    val isHindi = state.language == AppLanguage.HI
    val analysisState = state.stockAnalysisState
    val loaded = (analysisState as? AsyncPanelState.Success)?.data

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianCanvas)
    ) {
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
                            text = loaded?.shortSymbol ?: symbol.removeSuffix(".NS"),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onBackground,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = loaded?.let { "${it.name} • ${it.sectorName}" } ?: "Loading AI Stock Analysis...",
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
                            onClick = { onAddToWatchlist(loaded.symbol, loaded.name, loaded.sectorName) },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(Icons.Default.BookmarkAdd, contentDescription = "Add to watchlist", tint = SaffronAmber)
                        }
                    }
                    IconButton(
                        onClick = onRefresh,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("stock_analysis_refresh_btn")
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh stock analysis", tint = TelemetryCyan)
                    }
                }
            }
        }

        // Timeframe selector: 5m, 15m, 1h, Daily
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ChartTimeframe.entries.forEach { tf ->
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

        when (analysisState) {
            is AsyncPanelState.Loading, is AsyncPanelState.Idle -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(color = TelemetryCyan)
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = "Fetching ${state.selectedStockTimeframe.label} real NSE candles & computing 15-point analysis...",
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
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item { StockPriceHeroCard(a, isHindi) }
                    item { StockPriceChartCard(a) }
                    item { StockRecommendationCard(a, isHindi) }
                    item { StockIndicatorsGridCard(a) }
                    item { StockLevelsAndPriceActionCard(a) }
                    item { StockDeliveryAndInstitutionalCard(a) }
                    item { StockRelatedNewsCard(a, onOpenUrl) }
                }
            }
        }
    }
}

@Composable
private fun StockPriceHeroCard(a: StockDeepAnalysis, isHindi: Boolean) {
    val isUp = a.changePercent >= 0
    val moveColor = if (isUp) BullishEmerald else BearishCrimson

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
                Column {
                    Text(
                        text = "₹${formatInrPrice(a.currentPrice)}",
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
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                StockMiniMetric("Prev Close", "₹${formatInrPrice(a.previousClose)}")
                StockMiniMetric("Day High", "₹${formatInrPrice(a.dayHigh)}")
                StockMiniMetric("Day Low", "₹${formatInrPrice(a.dayLow)}")
                StockMiniMetric("Volume", formatCompactVolume(a.volume))
            }
        }
    }
}

@Composable
private fun StockPriceChartCard(a: StockDeepAnalysis) {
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
                Text(
                    text = "Price Movement (${a.timeframe.label} • ${a.bars.size} bars)",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Price", style = MaterialTheme.typography.labelSmall, color = BullishEmerald)
                    Text("EMA9", style = MaterialTheme.typography.labelSmall, color = TelemetryCyan)
                    Text("EMA21", style = MaterialTheme.typography.labelSmall, color = SaffronAmber)
                }
            }

            if (a.bars.size < 3) {
                EmptyTerminalHint("Insufficient candles for ${a.timeframe.label} chart rendering.")
            } else {
                val visibleBars = a.bars.takeLast(60)
                val offsetIdx = (a.bars.size - visibleBars.size).coerceAtLeast(0)
                val ema9Slice = a.ema9Series.drop(offsetIdx)
                val ema21Slice = a.ema21Series.drop(offsetIdx)

                val minPrice = visibleBars.minOf { it.low }
                val maxPrice = visibleBars.maxOf { it.high }
                val span = (maxPrice - minPrice).coerceAtLeast(0.01)

                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(175.dp)
                ) {
                    val padH = 8.dp.toPx()
                    val padV = 10.dp.toPx()
                    val w = (size.width - padH * 2).coerceAtLeast(1f)
                    val h = (size.height - padV * 2).coerceAtLeast(1f)

                    fun yFor(price: Double): Float = padV + h * (1f - ((price - minPrice) / span).toFloat())

                    // Grid lines
                    for (step in 0..3) {
                        val y = padV + h * step / 3f
                        drawLine(HairlineBorder.copy(alpha = 0.45f), Offset(padH, y), Offset(size.width - padH, y), 1.dp.toPx())
                    }

                    // VWAP dashed line
                    a.vwap?.takeIf { it in minPrice..maxPrice }?.let { vw ->
                        val vy = yFor(vw)
                        drawLine(
                            color = Color(0xFFC084FC),
                            start = Offset(padH, vy),
                            end = Offset(size.width - padH, vy),
                            strokeWidth = 1.5.dp.toPx(),
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)
                        )
                    }

                    val pricePath = Path()
                    val ema9Path = Path()
                    val ema21Path = Path()
                    var e9Started = false
                    var e21Started = false

                    val n = (visibleBars.size - 1).coerceAtLeast(1)
                    visibleBars.forEachIndexed { i, bar ->
                        val x = padH + (i.toFloat() / n.toFloat()) * w
                        val py = yFor(bar.close)
                        if (i == 0) pricePath.moveTo(x, py) else pricePath.lineTo(x, py)

                        val e9 = ema9Slice.getOrNull(i)
                        if (e9 != null && !e9.isNaN()) {
                            val y9 = yFor(e9)
                            if (!e9Started) { ema9Path.moveTo(x, y9); e9Started = true } else ema9Path.lineTo(x, y9)
                        }
                        val e21 = ema21Slice.getOrNull(i)
                        if (e21 != null && !e21.isNaN()) {
                            val y21 = yFor(e21)
                            if (!e21Started) { ema21Path.moveTo(x, y21); e21Started = true } else ema21Path.lineTo(x, y21)
                        }
                    }

                    val lineColor = if (visibleBars.last().close >= visibleBars.first().close) BullishEmerald else BearishCrimson
                    drawPath(pricePath, lineColor, style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round))
                    if (e9Started) drawPath(ema9Path, TelemetryCyan, style = Stroke(width = 1.5.dp.toPx(), cap = StrokeCap.Round))
                    if (e21Started) drawPath(ema21Path, SaffronAmber, style = Stroke(width = 1.5.dp.toPx(), cap = StrokeCap.Round))
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Range Low: ₹${formatInrPrice(minPrice)}", style = MaterialTheme.typography.labelSmall, color = BearishCrimson)
                    a.vwap?.let { Text("VWAP: ₹${formatInrPrice(it)}", style = MaterialTheme.typography.labelSmall, color = Color(0xFFC084FC)) }
                    Text("Range High: ₹${formatInrPrice(maxPrice)}", style = MaterialTheme.typography.labelSmall, color = BullishEmerald)
                }
            }
        }
    }
}

@Composable
private fun StockRecommendationCard(a: StockDeepAnalysis, isHindi: Boolean) {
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
            Surface(color = bg, shape = RoundedCornerShape(8.dp), border = BorderStroke(1.dp, accent)) {
                Text(
                    text = if (isHindi) a.recommendation.labelHi else a.recommendation.labelEn,
                    style = MaterialTheme.typography.labelLarge,
                    color = accent,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                )
            }

            if (a.entryZoneLow != null && a.stopLoss != null) {
                Surface(color = SlateCard, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            StockMiniMetric("Entry Zone", "₹${formatInrPrice(a.entryZoneLow)}", TelemetryCyan)
                            StockMiniMetric("Stop Loss", "₹${formatInrPrice(a.stopLoss)}", BearishCrimson)
                            StockMiniMetric("Target 1", "₹${formatInrPrice(a.target1)}", BullishEmerald)
                            StockMiniMetric("Target 2", "₹${formatInrPrice(a.target2)}", BullishEmerald)
                        }
                        Text(
                            text = "Risk/Reward: ${a.riskRewardRatio} • Holding Period: ${a.suggestedHoldingPeriod}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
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

            if (!a.aiNarrativeExplanation.isNullOrBlank()) {
                Surface(color = SlateCard, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                    Row(modifier = Modifier.padding(10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = TelemetryCyan, modifier = Modifier.size(16.dp))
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
    Card(
        colors = CardDefaults.cardColors(containerColor = CarbonSurface),
        border = BorderStroke(1.dp, HairlineBorder),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Technical Indicators & Volume Breakout", style = MaterialTheme.typography.titleSmall, color = TelemetryCyan, fontWeight = FontWeight.Bold)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                StockMiniMetric("EMA 9", "₹${formatInrPrice(a.ema9)}", TelemetryCyan)
                StockMiniMetric("EMA 21", "₹${formatInrPrice(a.ema21)}", SaffronAmber)
                StockMiniMetric("RSI 14", a.rsi14?.let { String.format(Locale.US, "%.1f", it) } ?: "—")
                StockMiniMetric("VWAP", "₹${formatInrPrice(a.vwap)}")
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
    Card(
        colors = CardDefaults.cardColors(containerColor = CarbonSurface),
        border = BorderStroke(1.dp, HairlineBorder),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Support, Resistance, Breakout & Price Action", style = MaterialTheme.typography.titleSmall, color = TelemetryCyan, fontWeight = FontWeight.Bold)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                StockMiniMetric("Supports", a.supports.joinToString(" / ") { "₹${formatInrPrice(it)}" }.ifBlank { "—" }, BullishEmerald)
                StockMiniMetric("Resistances", a.resistances.joinToString(" / ") { "₹${formatInrPrice(it)}" }.ifBlank { "—" }, BearishCrimson)
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                StockMiniMetric("Breakout Level", "₹${formatInrPrice(a.breakoutLevel)}", BullishEmerald)
                StockMiniMetric("Breakdown Level", "₹${formatInrPrice(a.breakdownLevel)}", BearishCrimson)
            }
            Text("Price Action: ${a.priceActionSummary}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
        }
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
