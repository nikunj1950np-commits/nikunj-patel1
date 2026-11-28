package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.domain.model.ChartIndicatorConfig
import com.example.domain.model.StockDeepAnalysis
import com.example.ui.theme.BearishCrimson
import com.example.ui.theme.BullishEmerald
import com.example.ui.theme.CarbonSurface
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.ObsidianCanvas
import com.example.ui.theme.SaffronAmber
import com.example.ui.theme.SlateCard
import com.example.ui.theme.TelemetryCyan
import com.example.ui.theme.TelemetryCyanBg
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs

private val Ema50Violet = Color(0xFFAB7DF6)
private val Ema200Pink = Color(0xFFFF6B9D)
private val VwapGold = Color(0xFFFFD166)
private val BollingerBlue = Color(0xFF4CC9F0)

/**
 * Real interactive OHLCV Candlestick Chart with touch crosshair inspection,
 * candle zoom selector, horizontal price-level drawing mode, toggleable overlays
 * (EMA 9/21/50/200, VWAP, Bollinger Bands, Supertrend, S/R), and Volume / RSI / MACD panels.
 */
@Composable
fun InteractiveCandlestickChart(
    analysis: StockDeepAnalysis,
    config: ChartIndicatorConfig,
    modifier: Modifier = Modifier
) {
    val totalBars = analysis.bars.size
    var visibleCount by remember(analysis.symbol, analysis.timeframe) { mutableIntStateOf(55) }
    var inspectedIndex by remember(analysis.symbol, analysis.timeframe, visibleCount) { mutableStateOf<Int?>(null) }
    var drawnLevelPrice by remember(analysis.symbol) { mutableStateOf<Double?>(null) }

    val startOffset = (totalBars - visibleCount).coerceAtLeast(0)
    val bars = analysis.bars.drop(startOffset)

    fun sliceSeries(full: List<Double>): List<Double> =
        if (full.size > startOffset) full.drop(startOffset) else emptyList()

    val ema9 = sliceSeries(analysis.ema9Series)
    val ema21 = sliceSeries(analysis.ema21Series)
    val ema50 = sliceSeries(analysis.ema50Series)
    val ema200 = sliceSeries(analysis.ema200Series)
    val vwap = sliceSeries(analysis.vwapSeries)
    val bbUpper = sliceSeries(analysis.bbUpperSeries)
    val bbMid = sliceSeries(analysis.bbMidSeries)
    val bbLower = sliceSeries(analysis.bbLowerSeries)
    val stValues = sliceSeries(analysis.supertrendSeries)
    val stBull = if (analysis.supertrendBullishSeries.size > startOffset) analysis.supertrendBullishSeries.drop(startOffset) else emptyList()
    val rsiSeries = sliceSeries(analysis.rsiSeries)
    val macdLine = sliceSeries(analysis.macdLineSeries)
    val macdSignal = sliceSeries(analysis.macdSignalSeries)
    val macdHist = sliceSeries(analysis.macdHistSeries)

    Card(
        colors = CardDefaults.cardColors(containerColor = CarbonSurface),
        border = BorderStroke(1.dp, HairlineBorder),
        shape = RoundedCornerShape(14.dp),
        modifier = modifier
            .fillMaxWidth()
            .testTag("interactive_candlestick_chart")
    ) {
        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // Top bar: Zoom window + Crosshair inspection readout
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(30 to "30B", 55 to "55B", 95 to "95B").forEach { (cnt, lbl) ->
                        FilterChip(
                            selected = visibleCount == cnt,
                            onClick = { visibleCount = cnt },
                            label = { Text(lbl, style = MaterialTheme.typography.labelSmall) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = TelemetryCyanBg,
                                selectedLabelColor = TelemetryCyan
                            ),
                            modifier = Modifier.height(28.dp)
                        )
                    }
                }
                if (drawnLevelPrice != null) {
                    Surface(
                        color = SlateCard,
                        shape = RoundedCornerShape(6.dp),
                        border = BorderStroke(1.dp, SaffronAmber.copy(alpha = 0.6f))
                    ) {
                        Text(
                            text = "Line ${analysis.currencySymbol}${fmtPrice(drawnLevelPrice!!)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = SaffronAmber,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                        )
                    }
                }
            }

            // Inspected OHLCV Bar Strip
            val activeBar = inspectedIndex?.let { bars.getOrNull(it) } ?: bars.lastOrNull()
            if (activeBar != null) {
                val isUp = activeBar.close >= activeBar.open
                val cur = analysis.currencySymbol
                Surface(
                    color = ObsidianCanvas,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, HairlineBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = formatBarTime(activeBar.timestampSec),
                                style = MaterialTheme.typography.labelSmall,
                                color = TelemetryCyan,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Vol ${formatCompactVolume(activeBar.volume)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            text = "O $cur${fmtPrice(activeBar.open)}  H $cur${fmtPrice(activeBar.high)}  L $cur${fmtPrice(activeBar.low)}  C $cur${fmtPrice(activeBar.close)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isUp) BullishEmerald else BearishCrimson,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            if (bars.size < 2) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(180.dp)
                        .background(ObsidianCanvas, RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Insufficient OHLCV candles for ${analysis.timeframe.label}. Try another timeframe or refresh.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                return@Column
            }

            // Compute price min/max across candles & active overlays
            val overlaySamples = mutableListOf<Double>()
            if (config.showEma9) overlaySamples += ema9.filter { !it.isNaN() }
            if (config.showEma21) overlaySamples += ema21.filter { !it.isNaN() }
            if (config.showEma50) overlaySamples += ema50.filter { !it.isNaN() }
            if (config.showEma200) overlaySamples += ema200.filter { !it.isNaN() }
            if (config.showVwap) overlaySamples += vwap.filter { !it.isNaN() }
            if (config.showBollingerBands) {
                overlaySamples += bbUpper.filter { !it.isNaN() }
                overlaySamples += bbLower.filter { !it.isNaN() }
            }
            if (config.showSupertrend) overlaySamples += stValues.filter { !it.isNaN() }

            val rawMax = maxOf(bars.maxOf { it.high }, overlaySamples.maxOrNull() ?: Double.MIN_VALUE)
            val rawMin = minOf(bars.minOf { it.low }, overlaySamples.minOrNull() ?: Double.MAX_VALUE)
            val pricePad = ((rawMax - rawMin) * 0.06).coerceAtLeast(rawMax * 0.002)
            val maxPrice = rawMax + pricePad
            val minPrice = (rawMin - pricePad).coerceAtLeast(0.0)
            val priceRange = (maxPrice - minPrice).coerceAtLeast(0.01)

            // Main Candlestick Canvas
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(220.dp)
                    .background(ObsidianCanvas, RoundedCornerShape(10.dp))
                    .pointerInput(bars.size, config.drawHorizontalLevelMode, minPrice, maxPrice) {
                        detectTapGestures { offset ->
                            val idx = ((offset.x / size.width.coerceAtLeast(1)) * bars.size)
                                .toInt()
                                .coerceIn(0, bars.lastIndex)
                            inspectedIndex = idx
                            if (config.drawHorizontalLevelMode) {
                                val ratio = 1f - (offset.y / size.height.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
                                drawnLevelPrice = minPrice + ratio * priceRange
                            }
                        }
                    }
                    .pointerInput(bars.size) {
                        detectHorizontalDragGestures { change, _ ->
                            val idx = ((change.position.x / size.width.coerceAtLeast(1)) * bars.size)
                                .toInt()
                                .coerceIn(0, bars.lastIndex)
                            inspectedIndex = idx
                        }
                    }
            ) {
                Canvas(modifier = Modifier.fillMaxSize().padding(horizontal = 6.dp, vertical = 8.dp)) {
                    val w = size.width
                    val h = size.height
                    val volHeight = if (config.showVolume) h * 0.18f else 0f
                    val candleAreaH = h - volHeight - 4f
                    val stepX = w / bars.size.toFloat()
                    val candleWidth = (stepX * 0.64f).coerceIn(2f, 14f)

                    fun yForPrice(p: Double): Float {
                        val norm = ((p - minPrice) / priceRange).toFloat().coerceIn(0f, 1f)
                        return candleAreaH - norm * candleAreaH
                    }

                    // Horizontal subtle gridlines
                    for (g in 1..3) {
                        val gy = candleAreaH * (g / 4f)
                        drawLine(
                            color = HairlineBorder.copy(alpha = 0.45f),
                            start = Offset(0f, gy),
                            end = Offset(w, gy),
                            strokeWidth = 1f
                        )
                    }

                    // Support & Resistance dashed lines
                    if (config.showSupportResistance) {
                        val dash = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f)
                        analysis.supports.take(2).forEach { s ->
                            if (s in minPrice..maxPrice) {
                                val sy = yForPrice(s)
                                drawLine(BullishEmerald.copy(alpha = 0.55f), Offset(0f, sy), Offset(w, sy), 1.4f, pathEffect = dash)
                            }
                        }
                        analysis.resistances.take(2).forEach { r ->
                            if (r in minPrice..maxPrice) {
                                val ry = yForPrice(r)
                                drawLine(BearishCrimson.copy(alpha = 0.55f), Offset(0f, ry), Offset(w, ry), 1.4f, pathEffect = dash)
                            }
                        }
                    }

                    // User-drawn horizontal price level
                    drawnLevelPrice?.let { lvl ->
                        if (lvl in minPrice..maxPrice) {
                            val ly = yForPrice(lvl)
                            drawLine(SaffronAmber, Offset(0f, ly), Offset(w, ly), 2f)
                        }
                    }

                    // Bollinger Bands channel
                    if (config.showBollingerBands && bbUpper.size == bars.size && bbLower.size == bars.size) {
                        drawSeriesLine(bbUpper, stepX, ::yForPrice, BollingerBlue.copy(alpha = 0.65f), 1.4f)
                        drawSeriesLine(bbMid, stepX, ::yForPrice, BollingerBlue.copy(alpha = 0.35f), 1f)
                        drawSeriesLine(bbLower, stepX, ::yForPrice, BollingerBlue.copy(alpha = 0.65f), 1.4f)
                    }

                    // Volume histogram
                    if (config.showVolume) {
                        val maxVol = bars.maxOfOrNull { it.volume }?.coerceAtLeast(1L) ?: 1L
                        bars.forEachIndexed { idx, b ->
                            val cx = idx * stepX + stepX / 2f
                            val vh = (b.volume.toFloat() / maxVol.toFloat()) * volHeight
                            val vColor = if (b.close >= b.open) BullishEmerald.copy(alpha = 0.35f) else BearishCrimson.copy(alpha = 0.35f)
                            drawRect(
                                color = vColor,
                                topLeft = Offset(cx - candleWidth / 2f, h - vh),
                                size = Size(candleWidth, vh)
                            )
                        }
                    }

                    // Candlesticks (wicks + bodies)
                    bars.forEachIndexed { idx, b ->
                        val cx = idx * stepX + stepX / 2f
                        val isBull = b.close >= b.open
                        val col = if (isBull) BullishEmerald else BearishCrimson
                        val yHigh = yForPrice(b.high)
                        val yLow = yForPrice(b.low)
                        val yOpen = yForPrice(b.open)
                        val yClose = yForPrice(b.close)
                        val bodyTop = minOf(yOpen, yClose)
                        val bodyHeight = abs(yClose - yOpen).coerceAtLeast(1.8f)

                        drawLine(col, Offset(cx, yHigh), Offset(cx, yLow), strokeWidth = 1.6f)
                        drawRect(
                            color = col,
                            topLeft = Offset(cx - candleWidth / 2f, bodyTop),
                            size = Size(candleWidth, bodyHeight)
                        )
                    }

                    // Overlay indicators
                    if (config.showEma9 && ema9.size == bars.size) drawSeriesLine(ema9, stepX, ::yForPrice, TelemetryCyan, 2f)
                    if (config.showEma21 && ema21.size == bars.size) drawSeriesLine(ema21, stepX, ::yForPrice, SaffronAmber, 2f)
                    if (config.showEma50 && ema50.size == bars.size) drawSeriesLine(ema50, stepX, ::yForPrice, Ema50Violet, 1.8f)
                    if (config.showEma200 && ema200.size == bars.size) drawSeriesLine(ema200, stepX, ::yForPrice, Ema200Pink, 1.8f)
                    if (config.showVwap && vwap.size == bars.size) drawSeriesLine(vwap, stepX, ::yForPrice, VwapGold, 1.8f)

                    // Supertrend colored line segments
                    if (config.showSupertrend && stValues.size == bars.size && stBull.size == bars.size) {
                        for (i in 1 until bars.size) {
                            val prev = stValues[i - 1]
                            val curr = stValues[i]
                            if (prev.isNaN() || curr.isNaN()) continue
                            if (stBull[i] != stBull[i - 1]) continue
                            val x1 = (i - 1) * stepX + stepX / 2f
                            val x2 = i * stepX + stepX / 2f
                            val stCol = if (stBull[i]) BullishEmerald else BearishCrimson
                            drawLine(stCol, Offset(x1, yForPrice(prev)), Offset(x2, yForPrice(curr)), strokeWidth = 2.2f)
                        }
                    }

                    // Interactive Touch Crosshair
                    inspectedIndex?.let { sel ->
                        if (sel in bars.indices) {
                            val cx = sel * stepX + stepX / 2f
                            val cy = yForPrice(bars[sel].close)
                            val crossDash = PathEffect.dashPathEffect(floatArrayOf(6f, 4f), 0f)
                            drawLine(Color.White.copy(alpha = 0.5f), Offset(cx, 0f), Offset(cx, h), 1.2f, pathEffect = crossDash)
                            drawLine(Color.White.copy(alpha = 0.5f), Offset(0f, cy), Offset(w, cy), 1.2f, pathEffect = crossDash)
                            drawCircle(TelemetryCyan, radius = 4.5f, center = Offset(cx, cy))
                        }
                    }
                }
            }

            // Legend row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (config.showEma9) LegendDot("EMA9", TelemetryCyan)
                if (config.showEma21) LegendDot("EMA21", SaffronAmber)
                if (config.showEma50) LegendDot("EMA50", Ema50Violet)
                if (config.showEma200) LegendDot("EMA200", Ema200Pink)
                if (config.showVwap) LegendDot("VWAP", VwapGold)
                if (config.showBollingerBands) LegendDot("BB", BollingerBlue)
                if (config.showSupertrend) LegendDot("ST", BullishEmerald)
            }

            // RSI 14 Sub-Panel
            if (config.showRsiPanel && rsiSeries.any { !it.isNaN() }) {
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("RSI (14)", style = MaterialTheme.typography.labelSmall, color = TelemetryCyan)
                        Text(
                            text = analysis.rsi14?.let { String.format(Locale.US, "%.1f", it) } ?: "—",
                            style = MaterialTheme.typography.labelSmall,
                            color = when {
                                (analysis.rsi14 ?: 50.0) >= 70.0 -> BearishCrimson
                                (analysis.rsi14 ?: 50.0) <= 30.0 -> BullishEmerald
                                else -> MaterialTheme.colorScheme.onSurface
                            },
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(64.dp)
                            .background(ObsidianCanvas, RoundedCornerShape(8.dp))
                            .padding(horizontal = 6.dp, vertical = 4.dp)
                    ) {
                        val w = size.width
                        val h = size.height
                        val stepX = w / rsiSeries.size.coerceAtLeast(1).toFloat()
                        val y70 = h * 0.30f
                        val y30 = h * 0.70f
                        val dash = PathEffect.dashPathEffect(floatArrayOf(5f, 5f), 0f)
                        drawLine(BearishCrimson.copy(alpha = 0.45f), Offset(0f, y70), Offset(w, y70), 1f, pathEffect = dash)
                        drawLine(BullishEmerald.copy(alpha = 0.45f), Offset(0f, y30), Offset(w, y30), 1f, pathEffect = dash)

                        val path = Path()
                        var started = false
                        rsiSeries.forEachIndexed { idx, v ->
                            if (!v.isNaN()) {
                                val x = idx * stepX + stepX / 2f
                                val y = h - ((v.coerceIn(0.0, 100.0) / 100.0).toFloat() * h)
                                if (!started) { path.moveTo(x, y); started = true } else path.lineTo(x, y)
                            }
                        }
                        if (started) drawPath(path, TelemetryCyan, style = Stroke(width = 2f))
                    }
                }
            }

            // MACD (12, 26, 9) Sub-Panel
            if (config.showMacdPanel && macdHist.any { !it.isNaN() }) {
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("MACD (12, 26, 9)", style = MaterialTheme.typography.labelSmall, color = SaffronAmber)
                        Text(
                            text = analysis.macdHistogram?.let { String.format(Locale.US, "Hist %+.2f", it) } ?: "—",
                            style = MaterialTheme.typography.labelSmall,
                            color = if ((analysis.macdHistogram ?: 0.0) >= 0.0) BullishEmerald else BearishCrimson,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(68.dp)
                            .background(ObsidianCanvas, RoundedCornerShape(8.dp))
                            .padding(horizontal = 6.dp, vertical = 4.dp)
                    ) {
                        val w = size.width
                        val h = size.height
                        val stepX = w / macdHist.size.coerceAtLeast(1).toFloat()
                        val validAll = (macdLine + macdSignal + macdHist).filter { !it.isNaN() }
                        val maxAbs = (validAll.maxOfOrNull { abs(it) } ?: 1.0).coerceAtLeast(0.01)
                        val midY = h / 2f
                        drawLine(HairlineBorder, Offset(0f, midY), Offset(w, midY), 1f)

                        fun yForMacd(v: Double): Float = midY - ((v / maxAbs).toFloat().coerceIn(-1f, 1f) * (h * 0.45f))

                        val barW = (stepX * 0.55f).coerceIn(2f, 10f)
                        macdHist.forEachIndexed { idx, v ->
                            if (!v.isNaN()) {
                                val x = idx * stepX + stepX / 2f
                                val y = yForMacd(v)
                                val top = minOf(midY, y)
                                val bh = abs(y - midY).coerceAtLeast(1f)
                                drawRect(
                                    color = if (v >= 0.0) BullishEmerald.copy(alpha = 0.65f) else BearishCrimson.copy(alpha = 0.65f),
                                    topLeft = Offset(x - barW / 2f, top),
                                    size = Size(barW, bh)
                                )
                            }
                        }
                        drawSeriesLine(macdLine, stepX, ::yForMacd, TelemetryCyan, 1.8f)
                        drawSeriesLine(macdSignal, stepX, ::yForMacd, SaffronAmber, 1.6f)
                    }
                }
            }

            Text(
                text = if (config.drawHorizontalLevelMode) {
                    "Draw Mode ON: Tap anywhere on chart to place horizontal price level • Drag to inspect candles."
                } else {
                    "Tap or drag across candlesticks to inspect exact OHLCV values."
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawSeriesLine(
    series: List<Double>,
    stepX: Float,
    yForPrice: (Double) -> Float,
    color: Color,
    strokeWidth: Float
) {
    val path = Path()
    var started = false
    series.forEachIndexed { idx, v ->
        if (!v.isNaN()) {
            val x = idx * stepX + stepX / 2f
            val y = yForPrice(v)
            if (!started) {
                path.moveTo(x, y)
                started = true
            } else {
                path.lineTo(x, y)
            }
        }
    }
    if (started) drawPath(path, color = color, style = Stroke(width = strokeWidth))
}

@Composable
private fun LegendDot(label: String, color: Color) {
    Text(
        text = "● $label",
        style = MaterialTheme.typography.labelSmall,
        color = color,
        fontWeight = FontWeight.Bold
    )
}

private fun fmtPrice(v: Double): String = String.format(Locale.US, "%,.2f", v)

private fun formatBarTime(epochSec: Long): String {
    if (epochSec <= 0L) return "Latest Candle"
    val fmt = SimpleDateFormat("dd MMM, HH:mm", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("Asia/Kolkata")
    }
    return "${fmt.format(Date(epochSec * 1000L))} IST"
}
