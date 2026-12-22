package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.TrendingDown
import androidx.compose.material.icons.filled.TrendingFlat
import androidx.compose.material.icons.filled.TrendingUp
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.remote.upstox.UpstoxConnectionState
import com.example.domain.model.DataStatus
import com.example.domain.model.HistoricalBreadthPoint
import com.example.domain.model.IndexQuote
import com.example.domain.model.MarketCondition
import com.example.domain.model.MarketStrengthAssessment
import com.example.domain.model.NewsSentiment
import com.example.ui.theme.BearishCrimson
import com.example.ui.theme.BearishCrimsonBg
import com.example.ui.theme.BullishEmerald
import com.example.ui.theme.BullishEmeraldBg
import com.example.ui.theme.CarbonSurface
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.NeutralSlate
import com.example.ui.theme.SaffronAmber
import com.example.ui.theme.SaffronAmberBg
import com.example.ui.theme.SlateCard
import com.example.ui.theme.TelemetryCyan
import com.example.ui.theme.TelemetryCyanBg
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

fun formatInrPrice(value: Double?): String {
    if (value == null || value.isNaN()) return "—"
    return String.format(Locale.US, "%,.2f", value)
}

fun formatSignedPct(value: Double?): String {
    if (value == null || value.isNaN()) return "—"
    return String.format(Locale.US, "%+.2f%%", value)
}

fun formatSignedNum(value: Double?): String {
    if (value == null || value.isNaN()) return "—"
    return String.format(Locale.US, "%+.2f", value)
}

fun formatCompactVolume(volume: Long): String {
    return when {
        volume >= 10_000_000L -> String.format(Locale.US, "%.2fCr", volume / 10_000_000.0)
        volume >= 100_000L -> String.format(Locale.US, "%.2fL", volume / 100_000.0)
        volume >= 1_000L -> String.format(Locale.US, "%.1fK", volume / 1_000.0)
        else -> volume.toString()
    }
}

fun formatEpochTimestamp(epochMs: Long): String {
    if (epochMs <= 0L) return "Not synced"
    return SimpleDateFormat("dd MMM, hh:mm a", Locale.US).format(Date(epochMs))
}

fun formatIstTimestamp(epochMs: Long = System.currentTimeMillis()): String {
    if (epochMs <= 0L) return "Not synced"
    val fmt = SimpleDateFormat("dd MMM yyyy, hh:mm a 'IST'", Locale.US)
    fmt.timeZone = TimeZone.getTimeZone("Asia/Kolkata")
    return fmt.format(Date(epochMs))
}

@Composable
fun DataStatusBadge(
    status: DataStatus,
    isHindi: Boolean,
    modifier: Modifier = Modifier
) {
    val (bg, fg) = when (status) {
        DataStatus.LIVE -> BullishEmeraldBg to BullishEmerald
        DataStatus.REST_SNAPSHOT -> Color(0xFF102A43) to Color(0xFF60A5FA)
        DataStatus.STALE -> Color(0xFF3B1F0B) to Color(0xFFFB923C)
        DataStatus.DELAYED -> SaffronAmberBg to SaffronAmber
        DataStatus.EOD -> TelemetryCyanBg to TelemetryCyan
        DataStatus.HISTORICAL -> TelemetryCyanBg to TelemetryCyan
        DataStatus.DEMO -> Color(0xFF2A1E3D) to Color(0xFFC084FC)
        DataStatus.UNAVAILABLE -> BearishCrimsonBg to BearishCrimson
    }
    Surface(
        color = bg,
        shape = RoundedCornerShape(6.dp),
        border = BorderStroke(1.dp, fg.copy(alpha = 0.45f)),
        modifier = modifier
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(5.dp)
                    .clip(CircleShape)
                    .background(fg)
            )
            Spacer(Modifier.width(4.dp))
            Text(
                text = if (isHindi) status.labelHi else status.labelEn,
                style = MaterialTheme.typography.labelSmall,
                color = fg,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
fun SentimentPill(sentiment: NewsSentiment, isHindi: Boolean) {
    val (bg, fg) = when (sentiment) {
        NewsSentiment.POSITIVE -> BullishEmeraldBg to BullishEmerald
        NewsSentiment.NEGATIVE -> BearishCrimsonBg to BearishCrimson
        NewsSentiment.UNCERTAIN -> SaffronAmberBg to SaffronAmber
        NewsSentiment.NEUTRAL -> SlateCard to NeutralSlate
    }
    Surface(
        color = bg,
        shape = RoundedCornerShape(6.dp),
        border = BorderStroke(1.dp, fg.copy(alpha = 0.4f))
    ) {
        Text(
            text = if (isHindi) sentiment.labelHi else sentiment.labelEn,
            style = MaterialTheme.typography.labelSmall,
            color = fg,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
        )
    }
}

@Composable
fun UpstoxConnectionStatusCard(
    tokenConfigured: Boolean,
    upstoxConnectionState: UpstoxConnectionState,
    lastTickMs: Long,
    tickAgeSeconds: Long?,
    decodedTickCount: Long,
    niftyQuote: IndexQuote?,
    bankNiftyQuote: IndexQuote?,
    upstoxNiftyLtp: Double?,
    upstoxBankNiftyLtp: Double?,
    isRefreshing: Boolean,
    isHindi: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier
) {
    val effectiveStatusLabel = if (!tokenConfigured) {
        "NOT CONFIGURED"
    } else {
        upstoxConnectionState.name
    }

    val (accent, icon) = when {
        !tokenConfigured -> NeutralSlate to Icons.Default.ErrorOutline
        upstoxConnectionState == UpstoxConnectionState.LIVE -> BullishEmerald to Icons.Default.CheckCircle
        upstoxConnectionState == UpstoxConnectionState.CONNECTED -> TelemetryCyan to Icons.Default.CheckCircle
        upstoxConnectionState == UpstoxConnectionState.CONNECTING ||
            upstoxConnectionState == UpstoxConnectionState.AUTHENTICATING -> TelemetryCyan to Icons.Default.Sync
        upstoxConnectionState == UpstoxConnectionState.STALE -> SaffronAmber to Icons.Default.Warning
        upstoxConnectionState == UpstoxConnectionState.UNAUTHORIZED ||
            upstoxConnectionState == UpstoxConnectionState.ERROR -> BearishCrimson to Icons.Default.ErrorOutline
        upstoxConnectionState == UpstoxConnectionState.MARKET_CLOSED -> TelemetryCyan to Icons.Default.ErrorOutline
        else -> BearishCrimson to Icons.Default.ErrorOutline
    }

    val freshnessStatus = when {
        !tokenConfigured -> DataStatus.UNAVAILABLE
        upstoxConnectionState == UpstoxConnectionState.LIVE -> DataStatus.LIVE
        upstoxConnectionState == UpstoxConnectionState.STALE -> DataStatus.DELAYED
        upstoxConnectionState == UpstoxConnectionState.MARKET_CLOSED -> DataStatus.EOD
        else -> DataStatus.UNAVAILABLE
    }

    val lastTickFormatted = if (lastTickMs > 0L) {
        SimpleDateFormat("HH:mm:ss 'IST'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("Asia/Kolkata")
        }.format(Date(lastTickMs))
    } else {
        "None"
    }
    val ageDisplay = tickAgeSeconds?.let { "${it}s" } ?: "N/A"

    val niftyStatus = niftyQuote?.dataStatus ?: DataStatus.UNAVAILABLE
    val bankStatus = bankNiftyQuote?.dataStatus ?: DataStatus.UNAVAILABLE
    val niftyLtp = upstoxNiftyLtp ?: niftyQuote?.price
    val bankLtp = upstoxBankNiftyLtp ?: bankNiftyQuote?.price

    Card(
        colors = CardDefaults.cardColors(containerColor = CarbonSurface),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.45f)),
        shape = RoundedCornerShape(12.dp),
        modifier = modifier
            .fillMaxWidth()
            .testTag("upstox_dashboard_connection_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Column {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "UPSTOX $effectiveStatusLabel",
                                style = MaterialTheme.typography.labelMedium,
                                color = accent,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.testTag("upstox_dashboard_status_badge")
                            )
                            DataStatusBadge(status = freshnessStatus, isHindi = isHindi)
                        }
                        Text(
                            text = if (tokenConfigured) {
                                "Source: UPSTOX V3 • Freshness: ${if (isHindi) freshnessStatus.labelHi else freshnessStatus.labelEn}"
                            } else {
                                "Source: UPSTOX V3 • Configure Analytics Token in Settings"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                IconButton(
                    onClick = onRefresh,
                    enabled = !isRefreshing,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("refresh_market_button")
                ) {
                    if (isRefreshing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = TelemetryCyan
                        )
                    } else {
                        Icon(
                            Icons.Default.Refresh,
                            contentDescription = "Refresh live market data",
                            tint = TelemetryCyan
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Last Tick: $lastTickFormatted",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "Age: $ageDisplay • Ticks: $decodedTickCount",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    color = SlateCard,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, HairlineBorder),
                    modifier = Modifier.weight(1f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "NIFTY: ${formatInrPrice(niftyLtp)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = niftyStatus.name,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (niftyStatus == DataStatus.LIVE) BullishEmerald else SaffronAmber,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                Surface(
                    color = SlateCard,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, HairlineBorder),
                    modifier = Modifier.weight(1f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "BANK: ${formatInrPrice(bankLtp)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = bankStatus.name,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (bankStatus == DataStatus.LIVE) BullishEmerald else SaffronAmber,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun SectionHeader(
    title: String,
    subtitle: String? = null,
    trailing: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        if (trailing != null) {
            Spacer(Modifier.width(8.dp))
            trailing()
        }
    }
}

@Composable
fun BreadthProgressBar(
    advancing: Int,
    declining: Int,
    unchanged: Int,
    modifier: Modifier = Modifier
) {
    val total = (advancing + declining + unchanged).coerceAtLeast(1)
    val upFrac = advancing.toFloat() / total.toFloat()
    val unchFrac = unchanged.toFloat() / total.toFloat()
    val downFrac = declining.toFloat() / total.toFloat()

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(10.dp)
            .clip(RoundedCornerShape(5.dp))
            .background(SlateCard)
    ) {
        if (upFrac > 0f) {
            Box(
                modifier = Modifier
                    .weight(upFrac)
                    .fillMaxHeight()
                    .background(BullishEmerald)
            )
        }
        if (unchFrac > 0f) {
            Box(
                modifier = Modifier
                    .weight(unchFrac)
                    .fillMaxHeight()
                    .background(NeutralSlate.copy(alpha = 0.5f))
            )
        }
        if (downFrac > 0f) {
            Box(
                modifier = Modifier
                    .weight(downFrac)
                    .fillMaxHeight()
                    .background(BearishCrimson)
            )
        }
    }
}

@Composable
fun DivergenceAlertBanner(
    assessment: MarketStrengthAssessment,
    isHindi: Boolean,
    modifier: Modifier = Modifier
) {
    val (bg, border, fg, icon) = when (assessment.condition) {
        MarketCondition.BULLISH -> QuadStyle(BullishEmeraldBg, BullishEmerald, BullishEmerald, Icons.Default.TrendingUp)
        MarketCondition.BEARISH -> QuadStyle(BearishCrimsonBg, BearishCrimson, BearishCrimson, Icons.Default.TrendingDown)
        MarketCondition.DIVERGENCE -> QuadStyle(SaffronAmberBg, SaffronAmber, SaffronAmber, Icons.Default.Warning)
        MarketCondition.NEUTRAL -> QuadStyle(SlateCard, HairlineBorder, TelemetryCyan, Icons.Default.TrendingFlat)
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = bg),
        border = BorderStroke(1.2.dp, border.copy(alpha = 0.7f)),
        shape = RoundedCornerShape(14.dp),
        modifier = modifier
            .fillMaxWidth()
            .testTag("divergence_alert_banner")
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                color = fg.copy(alpha = 0.16f),
                shape = CircleShape,
                modifier = Modifier.size(36.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(20.dp))
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = if (isHindi) assessment.condition.labelHi else assessment.condition.labelEn,
                        style = MaterialTheme.typography.labelLarge,
                        color = fg,
                        fontWeight = FontWeight.Bold
                    )
                    if (assessment.trackedStocksCount > 0) {
                        Text(
                            text = "UP ${String.format(Locale.US, "%.0f%%", assessment.advancingPct)} / DN ${String.format(Locale.US, "%.0f%%", assessment.decliningPct)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Spacer(Modifier.height(3.dp))
                Text(
                    text = if (isHindi) assessment.headlineHi else assessment.headlineEn,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = if (isHindi) assessment.explanationHi else assessment.explanationEn,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

private data class QuadStyle(
    val bg: Color,
    val border: Color,
    val fg: Color,
    val icon: androidx.compose.ui.graphics.vector.ImageVector
)

@Composable
fun MarketBreadthHistoryChart(
    points: List<HistoricalBreadthPoint>,
    isHindi: Boolean,
    modifier: Modifier = Modifier
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = CarbonSurface),
        border = BorderStroke(1.dp, HairlineBorder),
        shape = RoundedCornerShape(14.dp),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (isHindi) "5-मिनट एडवांस बनाम डिक्लाइन चार्ट" else "5-Min Advance vs Decline Trajectory",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    LegendDot(BullishEmerald, if (isHindi) "UP" else "UP")
                    LegendDot(BearishCrimson, if (isHindi) "DOWN" else "DOWN")
                }
            }
            Spacer(Modifier.height(10.dp))

            if (points.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(120.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (isHindi) {
                            "स्नैपशॉट रिकॉर्ड किए जा रहे हैं। हर 5 मिनट पर ऐतिहासिक डेटा अपडेट होता है।"
                        } else {
                            "Recording real breadth snapshots every 5 minutes. Refresh to capture new points."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(145.dp)
                ) {
                    val maxCount = points.maxOf { maxOf(it.advancing, it.declining, 1) }.toFloat()
                    val padH = 12.dp.toPx()
                    val padV = 12.dp.toPx()
                    val chartW = (size.width - padH * 2).coerceAtLeast(1f)
                    val chartH = (size.height - padV * 2).coerceAtLeast(1f)

                    // Horizontal grid lines
                    for (step in 0..3) {
                        val y = padV + (chartH * step / 3f)
                        drawLine(
                            color = HairlineBorder.copy(alpha = 0.55f),
                            start = Offset(padH, y),
                            end = Offset(size.width - padH, y),
                            strokeWidth = 1.dp.toPx()
                        )
                    }

                    if (points.size == 1) {
                        val p = points.first()
                        val cx = size.width / 2f
                        val upY = padV + chartH * (1f - p.advancing / maxCount)
                        val dnY = padV + chartH * (1f - p.declining / maxCount)
                        drawCircle(BullishEmerald, radius = 6.dp.toPx(), center = Offset(cx - 14.dp.toPx(), upY))
                        drawCircle(BearishCrimson, radius = 6.dp.toPx(), center = Offset(cx + 14.dp.toPx(), dnY))
                    } else {
                        val upPath = Path()
                        val dnPath = Path()
                        points.forEachIndexed { idx, pt ->
                            val x = padH + (idx.toFloat() / (points.size - 1).toFloat()) * chartW
                            val upY = padV + chartH * (1f - pt.advancing / maxCount)
                            val dnY = padV + chartH * (1f - pt.declining / maxCount)
                            if (idx == 0) {
                                upPath.moveTo(x, upY)
                                dnPath.moveTo(x, dnY)
                            } else {
                                upPath.lineTo(x, upY)
                                dnPath.lineTo(x, dnY)
                            }
                            drawCircle(BullishEmerald, radius = 3.5.dp.toPx(), center = Offset(x, upY))
                            drawCircle(BearishCrimson, radius = 3.5.dp.toPx(), center = Offset(x, dnY))
                        }
                        drawPath(upPath, BullishEmerald, style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round))
                        drawPath(dnPath, BearishCrimson, style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round))
                    }
                }
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = points.first().label,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "${points.size} snapshots • Latest A/D: ${String.format(Locale.US, "%.2f", points.last().adRatio)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = TelemetryCyan
                    )
                    Text(
                        text = points.last().label,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun LegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(color)
        )
        Spacer(Modifier.width(4.dp))
        Text(text = label, style = MaterialTheme.typography.labelSmall, color = color)
    }
}
