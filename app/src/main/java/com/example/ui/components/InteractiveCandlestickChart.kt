package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
import com.example.domain.engine.ChartViewportState
import com.example.domain.model.ChartIndicatorConfig
import com.example.domain.model.ChartPriceLevel
import com.example.domain.model.IntradayTipAction
import com.example.domain.model.IntradayTipSignal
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
    modifier: Modifier = Modifier,
    savedPriceLevels: List<ChartPriceLevel> = emptyList(),
    activeTipSignal: IntradayTipSignal? = null,
    onAddPriceLevel: (Double) -> Unit = {},
    onDeletePriceLevel: (Long) -> Unit = {},
    onClearPriceLevels: () -> Unit = {}
) {
    val matchingTip = activeTipSignal?.takeIf {
        it.symbol == analysis.symbol &&
            (it.action == IntradayTipAction.BUY_CE ||
                it.action == IntradayTipAction.BUY_PE ||
                it.action == IntradayTipAction.BUY_STOCK ||
                it.action == IntradayTipAction.SELL_STOCK) &&
            it.entryZoneLow != null &&
            it.stopLoss != null
    }
    val totalBars = analysis.bars.size
    var viewport by remember(analysis.symbol, analysis.timeframe) {
        mutableStateOf(ChartViewportState(visibleCount = 55, panOffsetFromRight = 0))
    }
    var crosshairScrubMode by remember(analysis.symbol) { mutableStateOf(false) }
    var inspectedIndex by remember(analysis.symbol, analysis.timeframe, viewport) { mutableStateOf<Int?>(null) }
    var panRemainderPx by remember(analysis.symbol, analysis.timeframe) { mutableFloatStateOf(0f) }

    val clampedViewport = viewport.clamp(totalBars)
    val visibleRange = clampedViewport.visibleRange(totalBars)
    val bars = if (totalBars > 0 && !visibleRange.isEmpty()) {
        analysis.bars.subList(visibleRange.first, visibleRange.last + 1)
    } else {
        emptyList()
    }

    fun <T> sliceRange(full: List<T>): List<T> {
        if (full.isEmpty() || visibleRange.isEmpty()) return emptyList()
        val start = visibleRange.first.coerceIn(0, full.lastIndex)
        val endExclusive = (visibleRange.last + 1).coerceIn(start, full.size)
        return full.subList(start, endExclusive)
    }

    val ema9 = sliceRange(analysis.ema9Series)
    val ema21 = sliceRange(analysis.ema21Series)
    val ema50 = sliceRange(analysis.ema50Series)
    val ema200 = sliceRange(analysis.ema200Series)
    val vwap = sliceRange(analysis.vwapSeries)
    val bbUpper = sliceRange(analysis.bbUpperSeries)
    val bbMid = sliceRange(analysis.bbMidSeries)
    val bbLower = sliceRange(analysis.bbLowerSeries)
    val stValues = sliceRange(analysis.supertrendSeries)
    val stBull = sliceRange(analysis.supertrendBullishSeries)
    val rsiSeries = sliceRange(analysis.rsiSeries)
    val macdLine = sliceRange(analysis.macdLineSeries)
    val macdSignal = sliceRange(analysis.macdSignalSeries)
    val macdHist = sliceRange(analysis.macdHistSeries)

    Card(
        colors = CardDefaults.cardColors(containerColor = CarbonSurface),
        border = BorderStroke(1.dp, HairlineBorder),
        shape = RoundedCornerShape(14.dp),
        modifier = modifier
            .fillMaxWidth()
            .testTag("interactive_candlestick_chart")
    ) {
        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // Top bar: Zoom presets + Pan/Crosshair mode + Return-to-Latest historical indicator
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                items(listOf(25 to "25B", 55 to "55B", 95 to "95B", 150 to "150B")) { (cnt, lbl) ->
                    FilterChip(
                        selected = clampedViewport.visibleCount == cnt,
                        onClick = {
                            viewport = viewport.copy(visibleCount = cnt).clamp(totalBars)
                        },
                        label = { Text(lbl, style = MaterialTheme.typography.labelSmall) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = TelemetryCyanBg,
                            selectedLabelColor = TelemetryCyan
                        ),
                        modifier = Modifier
                            .height(28.dp)
                            .testTag("chart_zoom_$cnt")
                    )
                }
                item {
                    FilterChip(
                        selected = crosshairScrubMode,
                        onClick = { crosshairScrubMode = !crosshairScrubMode },
                        label = {
                            Text(
                                if (crosshairScrubMode) "Crosshair" else "Pan/Zoom",
                                style = MaterialTheme.typography.labelSmall
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = TelemetryCyanBg,
                            selectedLabelColor = TelemetryCyan,
                            containerColor = SlateCard
                        ),
                        modifier = Modifier
                            .height(28.dp)
                            .testTag("chart_gesture_mode_chip")
                    )
                }
                if (!clampedViewport.isViewingLatest()) {
                    item {
                        Surface(
                            color = TelemetryCyanBg,
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, TelemetryCyan.copy(alpha = 0.7f)),
                            modifier = Modifier
                                .clickable {
                                    viewport = clampedViewport.copy(panOffsetFromRight = 0)
                                    inspectedIndex = null
                                }
                                .testTag("chart_jump_latest_btn")
                        ) {
                            Text(
                                text = "History -${clampedViewport.panOffsetFromRight}B • Latest →",
                                style = MaterialTheme.typography.labelSmall,
                                color = TelemetryCyan,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                            )
                        }
                    }
                }
            }

            // Saved multi-level horizontal price lines chips (persisted per symbol in Room)
            if (savedPriceLevels.isNotEmpty()) {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("chart_saved_levels_row")
                ) {
                    items(savedPriceLevels, key = { it.id }) { level ->
                        Surface(
                            color = SlateCard,
                            shape = RoundedCornerShape(7.dp),
                            border = BorderStroke(1.dp, SaffronAmber.copy(alpha = 0.65f)),
                            modifier = Modifier
                                .clickable { onDeletePriceLevel(level.id) }
                                .testTag("chart_level_chip_${level.id}")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = "${analysis.currencySymbol}${fmtPrice(level.price)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = SaffronAmber,
                                    fontWeight = FontWeight.Bold
                                )
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Remove price level ${fmtPrice(level.price)}",
                                    tint = SaffronAmber,
                                    modifier = Modifier.size(12.dp)
                                )
                            }
                        }
                    }
                    item {
                        Surface(
                            color = CarbonSurface,
                            shape = RoundedCornerShape(7.dp),
                            border = BorderStroke(1.dp, BearishCrimson.copy(alpha = 0.55f)),
                            modifier = Modifier
                                .clickable(onClick = onClearPriceLevels)
                                .testTag("chart_clear_levels_btn")
                        ) {
                            Text(
                                text = "Clear (${savedPriceLevels.size})",
                                style = MaterialTheme.typography.labelSmall,
                                color = BearishCrimson,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }

            if (matchingTip != null) {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("chart_signal_markers_strip")
                ) {
                    item {
                        Surface(
                            color = TelemetryCyanBg,
                            shape = RoundedCornerShape(6.dp),
                            border = BorderStroke(1.dp, TelemetryCyan.copy(alpha = 0.7f))
                        ) {
                            Text(
                                text = "${matchingTip.action.labelEn} (${matchingTip.timeframe}) • Entry ${analysis.currencySymbol}${matchingTip.entryZoneLow?.let { fmtPrice(it) } ?: "—"}",
                                style = MaterialTheme.typography.labelSmall,
                                color = TelemetryCyan,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                            )
                        }
                    }
                    item {
                        Surface(
                            color = ObsidianCanvas,
                            shape = RoundedCornerShape(6.dp),
                            border = BorderStroke(1.dp, BearishCrimson.copy(alpha = 0.7f))
                        ) {
                            Text(
                                text = "SL ${analysis.currencySymbol}${matchingTip.stopLoss?.let { fmtPrice(it) } ?: "—"}",
                                style = MaterialTheme.typography.labelSmall,
                                color = BearishCrimson,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                            )
                        }
                    }
                    listOfNotNull(
                        matchingTip.target1?.let { "T1" to it },
                        matchingTip.target2?.let { "T2" to it },
                        matchingTip.target3?.let { "T3" to it }
                    ).forEach { (label, target) ->
                        item(key = label) {
                            Surface(
                                color = ObsidianCanvas,
                                shape = RoundedCornerShape(6.dp),
                                border = BorderStroke(1.dp, BullishEmerald.copy(alpha = 0.7f))
                            ) {
                                Text(
                                    text = "$label ${analysis.currencySymbol}${fmtPrice(target)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = BullishEmerald,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                )
                            }
                        }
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
            if (matchingTip != null) {
                listOfNotNull(
                    matchingTip.entryZoneLow,
                    matchingTip.entryZoneHigh,
                    matchingTip.stopLoss,
                    matchingTip.target1,
                    matchingTip.target2,
                    matchingTip.target3
                ).filter { it > 0.0 }.forEach { overlaySamples += it }
            }

            val rawMax = maxOf(bars.maxOf { it.high }, overlaySamples.maxOrNull() ?: Double.MIN_VALUE)
            val rawMin = minOf(bars.minOf { it.low }, overlaySamples.minOrNull() ?: Double.MAX_VALUE)
            val pricePad = ((rawMax - rawMin) * 0.06).coerceAtLeast(rawMax * 0.002)
            val maxPrice = rawMax + pricePad
            val minPrice = (rawMin - pricePad).coerceAtLeast(0.0)
            val priceRange = (maxPrice - minPrice).coerceAtLeast(0.01)

            // Main Candlestick Canvas with Pinch-to-Zoom, Horizontal Historical Pan & Tap/Crosshair Inspection
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(225.dp)
                    .background(ObsidianCanvas, RoundedCornerShape(10.dp))
                    .pointerInput(bars.size, config.drawHorizontalLevelMode, minPrice, maxPrice, savedPriceLevels.size) {
                        detectTapGestures { offset ->
                            val idx = ChartViewportState.barIndexForX(
                                xPx = offset.x,
                                canvasWidthPx = size.width.toFloat(),
                                visibleBarCount = bars.size
                            )
                            inspectedIndex = idx
                            if (config.drawHorizontalLevelMode) {
                                val ratio = 1f - (offset.y / size.height.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
                                val levelPrice = minPrice + ratio * priceRange
                                onAddPriceLevel(levelPrice)
                            }
                        }
                    }
                    .pointerInput(totalBars, crosshairScrubMode, clampedViewport.visibleCount, bars.size) {
                        if (crosshairScrubMode) {
                            detectHorizontalDragGestures { change, _ ->
                                val idx = ChartViewportState.barIndexForX(
                                    xPx = change.position.x,
                                    canvasWidthPx = size.width.toFloat(),
                                    visibleBarCount = bars.size
                                )
                                inspectedIndex = idx
                            }
                        } else {
                            detectTransformGestures { _, pan, zoom, _ ->
                                if (zoom != 1f && abs(zoom - 1f) > 0.01f) {
                                    viewport = ChartViewportState.applyPinchZoom(
                                        current = viewport,
                                        zoomFactor = zoom,
                                        totalBars = totalBars
                                    )
                                }
                                if (pan.x != 0f) {
                                    val wPx = size.width.coerceAtLeast(1).toFloat()
                                    val combined = panRemainderPx + pan.x
                                    val barWidthPx = wPx / clampedViewport.visibleCount.coerceAtLeast(1).toFloat()
                                    if (abs(combined) >= barWidthPx * 0.5f) {
                                        viewport = ChartViewportState.applyHorizontalPan(
                                            current = viewport,
                                            panDeltaPx = combined,
                                            canvasWidthPx = wPx,
                                            totalBars = totalBars
                                        )
                                        panRemainderPx = 0f
                                    } else {
                                        panRemainderPx = combined
                                    }
                                }
                            }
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

                    // Persisted user-drawn horizontal price levels (multiple levels per symbol)
                    if (savedPriceLevels.isNotEmpty()) {
                        val levelDash = PathEffect.dashPathEffect(floatArrayOf(10f, 5f), 0f)
                        savedPriceLevels.forEach { lvl ->
                            if (lvl.price in minPrice..maxPrice) {
                                val ly = yForPrice(lvl.price)
                                drawLine(
                                    color = SaffronAmber,
                                    start = Offset(0f, ly),
                                    end = Offset(w, ly),
                                    strokeWidth = 2f,
                                    pathEffect = levelDash
                                )
                            }
                        }
                    }

                    // Signal Entry Zone, Stop Loss & Target 1/2/3 markers when opened from an Intraday Tip
                    matchingTip?.let { tip ->
                        tip.entryZoneLow?.let { eLow ->
                            val eHigh = tip.entryZoneHigh ?: eLow
                            val yTop = yForPrice(maxOf(eLow, eHigh))
                            val yBot = yForPrice(minOf(eLow, eHigh))
                            drawRect(
                                color = TelemetryCyan.copy(alpha = 0.14f),
                                topLeft = Offset(0f, yTop),
                                size = Size(w, (yBot - yTop).coerceAtLeast(3f))
                            )
                            drawLine(
                                color = TelemetryCyan,
                                start = Offset(0f, (yTop + yBot) / 2f),
                                end = Offset(w, (yTop + yBot) / 2f),
                                strokeWidth = 2f
                            )
                        }
                        val slDash = PathEffect.dashPathEffect(floatArrayOf(10f, 5f), 0f)
                        tip.stopLoss?.let { sl ->
                            if (sl in minPrice..maxPrice) {
                                val sy = yForPrice(sl)
                                drawLine(BearishCrimson, Offset(0f, sy), Offset(w, sy), strokeWidth = 2.2f, pathEffect = slDash)
                            }
                        }
                        val tgtDash = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f)
                        listOfNotNull(tip.target1, tip.target2, tip.target3).forEachIndexed { i, t ->
                            if (t in minPrice..maxPrice) {
                                val ty = yForPrice(t)
                                drawLine(
                                    color = BullishEmerald.copy(alpha = if (i == 0) 0.95f else 0.75f),
                                    start = Offset(0f, ty),
                                    end = Offset(w, ty),
                                    strokeWidth = if (i == 0) 2.1f else 1.7f,
                                    pathEffect = tgtDash
                                )
                            }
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

                    // Price Series: Line Chart OR Candlesticks (wicks + bodies)
                    if (config.showLineChart && bars.size >= 2) {
                        val lineBull = bars.last().close >= bars.first().close
                        val lineCol = if (lineBull) BullishEmerald else BearishCrimson
                        val linePath = Path()
                        val areaPath = Path()
                        bars.forEachIndexed { idx, b ->
                            val cx = idx * stepX + stepX / 2f
                            val cy = yForPrice(b.close)
                            if (idx == 0) {
                                linePath.moveTo(cx, cy)
                                areaPath.moveTo(cx, candleAreaH)
                                areaPath.lineTo(cx, cy)
                            } else {
                                linePath.lineTo(cx, cy)
                                areaPath.lineTo(cx, cy)
                            }
                            if (idx == bars.lastIndex) {
                                areaPath.lineTo(cx, candleAreaH)
                                areaPath.close()
                            }
                        }
                        drawPath(path = areaPath, color = lineCol.copy(alpha = 0.14f))
                        drawPath(path = linePath, color = lineCol, style = Stroke(width = 3f))
                        val lastX = (bars.lastIndex) * stepX + stepX / 2f
                        val lastY = yForPrice(bars.last().close)
                        drawCircle(color = lineCol, radius = 5f, center = Offset(lastX, lastY))
                    } else {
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
                text = when {
                    config.drawHorizontalLevelMode ->
                        "Draw Mode ON: Tap chart to save persistent horizontal level (${savedPriceLevels.size} saved) • Pinch to zoom, drag to pan history."
                    crosshairScrubMode ->
                        "Crosshair Mode: Drag across visible candles to inspect OHLCV • Switch to Pan/Zoom to scroll history."
                    else ->
                        "Pinch to zoom • Drag left/right to pan historical candles (${visibleRange.first + 1}–${visibleRange.last + 1} of $totalBars) • Tap any candle for OHLCV."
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
