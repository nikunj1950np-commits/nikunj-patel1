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
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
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
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.domain.model.DataStatus
import com.example.domain.model.OptionChainStrikeRow
import com.example.domain.model.StockOptionsChainData
import com.example.ui.components.DataStatusBadge
import com.example.ui.components.formatCompactVolume
import com.example.ui.components.formatInrPrice
import com.example.ui.components.formatIstTimestamp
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
import java.util.Locale

/**
 * Dedicated Options Chain tab inside Stock Detail (NSE F&O stocks & indices).
 * Displays Expiry Date selector, Lot Size, PCR, Max Pain, Highest Call/Put OI, ATM IV,
 * Call/Put Writing & Unwinding, ITM/ATM/OTM strike ladder, and a full Strike Detail Modal.
 * Never fabricates option premiums, OI, or Bid/Ask if NSE blocks mobile requests.
 */
@Composable
fun StockOptionsChainSection(
    chainState: AsyncPanelState<StockOptionsChainData>,
    isHindi: Boolean,
    onSelectExpiry: (String) -> Unit,
    onRefresh: () -> Unit,
    onOpenUrl: (String) -> Unit
) {
    var inspectedRow by remember { mutableStateOf<OptionChainStrikeRow?>(null) }

    when (chainState) {
        is AsyncPanelState.Loading, is AsyncPanelState.Idle -> {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(32.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    CircularProgressIndicator(color = TelemetryCyan)
                    Text(
                        text = if (isHindi) "NSE ऑप्शन चेन डेटा लोड हो रहा है..." else "Fetching official NSE Options Chain & Expiry dates...",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }

        is AsyncPanelState.Error -> {
            OptionsChainUnavailableCard(
                title = "DATA UNAVAILABLE",
                message = chainState.message,
                source = "NSE India Official Option Chain API",
                nseSymbol = null,
                lotSize = null,
                isHindi = isHindi,
                onRefresh = onRefresh,
                onOpenUrl = onOpenUrl
            )
        }

        is AsyncPanelState.Success -> {
            val chain = chainState.data
            if (!chain.isFnOSupported || chain.strikeRows.isEmpty()) {
                OptionsChainUnavailableCard(
                    title = if (!chain.isFnOSupported) "F&O OPTIONS NOT LISTED ON NSE" else "OPTIONS DATA UNAVAILABLE",
                    message = chain.statusNote,
                    source = chain.source,
                    nseSymbol = chain.nseSymbol,
                    lotSize = chain.lotSize,
                    isHindi = isHindi,
                    onRefresh = onRefresh,
                    onOpenUrl = onOpenUrl
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("stock_options_chain_list"),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Header & Key Derivatives Telemetry Card
                    item {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = SlateCard),
                            border = BorderStroke(1.dp, TelemetryCyan.copy(alpha = 0.45f)),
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
                                            text = "${chain.nseSymbol} NSE Options Chain",
                                            style = MaterialTheme.typography.titleSmall,
                                            color = TelemetryCyan,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            text = "Lot Size: ${chain.lotSize ?: "N/A"} • Spot: ${chain.underlyingPrice?.let { "₹${formatInrPrice(it)}" } ?: "—"}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Column(horizontalAlignment = Alignment.End) {
                                        DataStatusBadge(chain.dataStatus, isHindi)
                                        Spacer(Modifier.height(2.dp))
                                        Text(
                                            text = formatIstTimestamp(chain.lastUpdatedEpochMs),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = NeutralSlate
                                        )
                                    }
                                }

                                // Expiry Date Selector Chips
                                if (chain.expiryDates.isNotEmpty()) {
                                    Text(
                                        text = if (isHindi) "एक्सपायरी चुनें:" else "Select Expiry:",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        items(chain.expiryDates.take(6)) { exp ->
                                            FilterChip(
                                                selected = exp == chain.selectedExpiry,
                                                onClick = { onSelectExpiry(exp) },
                                                label = { Text(exp, style = MaterialTheme.typography.labelSmall) },
                                                colors = FilterChipDefaults.filterChipColors(
                                                    selectedContainerColor = TelemetryCyanBg,
                                                    selectedLabelColor = TelemetryCyan,
                                                    containerColor = CarbonSurface
                                                ),
                                                modifier = Modifier.testTag("expiry_chip_$exp")
                                            )
                                        }
                                    }
                                }

                                // PCR, Max Pain, Highest Call/Put OI, ATM IV
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    ChainMiniStat(
                                        "PCR",
                                        chain.pcr?.let { String.format(Locale.US, "%.2f", it) } ?: "—",
                                        when {
                                            (chain.pcr ?: 1.0) >= 1.1 -> BullishEmerald
                                            (chain.pcr ?: 1.0) <= 0.8 -> BearishCrimson
                                            else -> SaffronAmber
                                        }
                                    )
                                    ChainMiniStat(
                                        "Max Pain",
                                        chain.maxPainStrike?.let { String.format(Locale.US, "%.0f", it) } ?: "—",
                                        TelemetryCyan
                                    )
                                    ChainMiniStat(
                                        "Max CE OI",
                                        chain.highestCallOiStrike?.let { String.format(Locale.US, "%.0f", it) } ?: "—",
                                        BearishCrimson
                                    )
                                    ChainMiniStat(
                                        "Max PE OI",
                                        chain.highestPutOiStrike?.let { String.format(Locale.US, "%.0f", it) } ?: "—",
                                        BullishEmerald
                                    )
                                    ChainMiniStat(
                                        "ATM IV",
                                        chain.atmIv?.let { String.format(Locale.US, "%.1f%%", it) } ?: "—",
                                        SaffronAmber
                                    )
                                }

                                HorizontalDivider(color = HairlineBorder)
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    val ceChg = chain.callWritingChange
                                    val peChg = chain.putWritingChange
                                    Text(
                                        text = "CE ΔOI: ${ceChg?.let { formatSignedOi(it) } ?: "—"}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if ((ceChg ?: 0L) > 0) BearishCrimson else BullishEmerald,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = "PE ΔOI: ${peChg?.let { formatSignedOi(it) } ?: "—"}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if ((peChg ?: 0L) > 0) BullishEmerald else BearishCrimson,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                Text(
                                    text = chain.buildupSummary,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }

                    // Unusual OI & Volume Spike alerts if present (computed strictly from real chain data)
                    if (chain.unusualOiAlerts.isNotEmpty()) {
                        item {
                            Card(
                                colors = CardDefaults.cardColors(containerColor = SaffronAmberBg),
                                border = BorderStroke(1.dp, SaffronAmber.copy(alpha = 0.55f)),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("unusual_oi_alerts_card")
                            ) {
                                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        text = "Unusual OI & Volume Spikes (${chain.unusualOiAlerts.size})",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = SaffronAmber,
                                        fontWeight = FontWeight.Bold
                                    )
                                    chain.unusualOiAlerts.take(5).forEach { alert ->
                                        val tag = when (alert.alertType) {
                                            "OI_AND_VOLUME_SPIKE" -> "[OI+VOL]"
                                            "VOLUME_SPIKE" -> "[VOL]"
                                            else -> "[OI]"
                                        }
                                        Text(
                                            text = "• $tag ${alert.strikePrice.toInt()} ${alert.side}: ${alert.explanation}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Option Chain Table Header
                    item {
                        Surface(
                            color = SlateCard,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, HairlineBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 8.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1.15f)) {
                                    Text("CALLS (CE)", style = MaterialTheme.typography.labelSmall, color = BearishCrimson, fontWeight = FontWeight.Bold)
                                    Text("OI • VOL", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Column(modifier = Modifier.weight(1.05f), horizontalAlignment = Alignment.End) {
                                    Text("CE LTP", style = MaterialTheme.typography.labelSmall, color = BearishCrimson, fontWeight = FontWeight.Bold)
                                    Text("CHG • IV", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Column(modifier = Modifier.weight(0.95f), horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text("STRIKE", style = MaterialTheme.typography.labelSmall, color = TelemetryCyan, fontWeight = FontWeight.ExtraBold)
                                    Text("ATM/OTM", style = MaterialTheme.typography.labelSmall, color = SaffronAmber)
                                }
                                Column(modifier = Modifier.weight(1.05f), horizontalAlignment = Alignment.Start) {
                                    Text("PE LTP", style = MaterialTheme.typography.labelSmall, color = BullishEmerald, fontWeight = FontWeight.Bold)
                                    Text("CHG • IV", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Column(modifier = Modifier.weight(1.15f), horizontalAlignment = Alignment.End) {
                                    Text("PUTS (PE)", style = MaterialTheme.typography.labelSmall, color = BullishEmerald, fontWeight = FontWeight.Bold)
                                    Text("VOL • OI", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }

                    // Option Chain Strike Rows (clickable -> Strike Detail Modal)
                    items(chain.strikeRows, key = { it.strikePrice }) { row ->
                        val rowBg = if (row.isAtm) TelemetryCyanBg else CarbonSurface
                        val borderColor = if (row.isAtm) TelemetryCyan else HairlineBorder
                        Surface(
                            color = rowBg,
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(if (row.isAtm) 1.2.dp else 0.7.dp, borderColor),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { inspectedRow = row }
                                .testTag("option_strike_row_${row.strikePrice.toInt()}")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 8.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                // CE OI, ΔOI & Vol
                                Column(modifier = Modifier.weight(1.15f)) {
                                    Text(
                                        text = "OI: ${row.ceOi?.let { formatCompactVolume(it) } ?: "—"}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = row.ceChangeInOi?.let { formatSignedOi(it) } ?: "—",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if ((row.ceChangeInOi ?: 0L) >= 0) BearishCrimson else BullishEmerald
                                    )
                                    Text(
                                        text = "V: ${row.ceVolume?.let { formatCompactVolume(it) } ?: "—"}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                // CE LTP, Chg & IV
                                Column(modifier = Modifier.weight(1.05f), horizontalAlignment = Alignment.End) {
                                    Text(
                                        text = row.ceLtp?.let { String.format(Locale.US, "₹%.1f", it) } ?: "—",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onBackground,
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                    val ceChg = row.ceChange
                                    Text(
                                        text = ceChg?.let { String.format(Locale.US, "%+.1f", it) } ?: (row.ceIv?.let { String.format(Locale.US, "%.1f%%", it) } ?: "—"),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if ((ceChg ?: 0.0) >= 0) BullishEmerald else BearishCrimson
                                    )
                                    if (row.ceIv != null && ceChg != null) {
                                        Text(
                                            text = String.format(Locale.US, "IV %.1f%%", row.ceIv),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = NeutralSlate
                                        )
                                    }
                                }
                                // Strike + ATM/ITM badge
                                Column(
                                    modifier = Modifier
                                        .weight(0.95f)
                                        .padding(horizontal = 3.dp)
                                        .background(SlateCard, RoundedCornerShape(6.dp))
                                        .padding(vertical = 4.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Text(
                                        text = String.format(Locale.US, "%.0f", row.strikePrice),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (row.isAtm) TelemetryCyan else MaterialTheme.colorScheme.onBackground,
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                    val moneynessTag = when {
                                        row.isAtm -> "ATM"
                                        row.ceMoneyness == "ITM" -> "CE ITM"
                                        row.peMoneyness == "ITM" -> "PE ITM"
                                        else -> "OTM"
                                    }
                                    Text(
                                        text = moneynessTag,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (row.isAtm) SaffronAmber else NeutralSlate,
                                        fontWeight = if (row.isAtm) FontWeight.Bold else FontWeight.Normal
                                    )
                                }
                                // PE LTP, Chg & IV
                                Column(modifier = Modifier.weight(1.05f), horizontalAlignment = Alignment.Start) {
                                    Text(
                                        text = row.peLtp?.let { String.format(Locale.US, "₹%.1f", it) } ?: "—",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onBackground,
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                    val peChg = row.peChange
                                    Text(
                                        text = peChg?.let { String.format(Locale.US, "%+.1f", it) } ?: (row.peIv?.let { String.format(Locale.US, "%.1f%%", it) } ?: "—"),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if ((peChg ?: 0.0) >= 0) BullishEmerald else BearishCrimson
                                    )
                                    if (row.peIv != null && peChg != null) {
                                        Text(
                                            text = String.format(Locale.US, "IV %.1f%%", row.peIv),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = NeutralSlate
                                        )
                                    }
                                }
                                // PE OI, ΔOI & Vol
                                Column(modifier = Modifier.weight(1.15f), horizontalAlignment = Alignment.End) {
                                    Text(
                                        text = "OI: ${row.peOi?.let { formatCompactVolume(it) } ?: "—"}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = row.peChangeInOi?.let { formatSignedOi(it) } ?: "—",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if ((row.peChangeInOi ?: 0L) >= 0) BullishEmerald else BearishCrimson
                                    )
                                    Text(
                                        text = "V: ${row.peVolume?.let { formatCompactVolume(it) } ?: "—"}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    item {
                        Text(
                            text = "Tap any strike row for full Bid / Ask / Qty, Volume, Buildup & Lot Value details. Source: ${chain.source}.",
                            style = MaterialTheme.typography.labelSmall,
                            color = NeutralSlate,
                            modifier = Modifier.padding(vertical = 4.dp)
                        )
                    }
                }

                // Strike Detail Modal
                val selectedStrike = inspectedRow
                if (selectedStrike != null) {
                    StrikeDetailModalDialog(
                        nseSymbol = chain.nseSymbol,
                        expiry = chain.selectedExpiry ?: "Current Expiry",
                        lotSize = chain.lotSize,
                        row = selectedStrike,
                        onDismiss = { inspectedRow = null }
                    )
                }
            }
        }
    }
}

@Composable
private fun StrikeDetailModalDialog(
    nseSymbol: String,
    expiry: String,
    lotSize: Int?,
    row: OptionChainStrikeRow,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CarbonSurface,
        title = {
            Column {
                Text(
                    text = "$nseSymbol ${row.strikePrice.toInt()} Strike Details",
                    style = MaterialTheme.typography.titleMedium,
                    color = TelemetryCyan,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Expiry: $expiry • Lot Size: ${lotSize ?: "N/A"} ${if (row.isAtm) "• ATM" else ""}",
                    style = MaterialTheme.typography.labelSmall,
                    color = SaffronAmber
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                // CALL (CE) Panel
                Surface(
                    color = BearishCrimsonBg.copy(alpha = 0.45f),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, BearishCrimson.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "CALL (CE) — ${row.ceMoneyness.ifBlank { if (row.isAtm) "ATM" else "—" }} • ${row.ceBuildup.labelEn}",
                            style = MaterialTheme.typography.labelMedium,
                            color = BearishCrimson,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "LTP: ${row.ceLtp?.let { "₹${formatInrPrice(it)}" } ?: "—"}  |  IV: ${row.ceIv?.let { String.format(Locale.US, "%.2f%%", it) } ?: "—"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Bid: ${row.ceBid?.let { "₹${formatInrPrice(it)}" } ?: "—"} (${row.ceBidQty ?: 0})  |  Ask: ${row.ceAsk?.let { "₹${formatInrPrice(it)}" } ?: "—"} (${row.ceAskQty ?: 0})",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "OI: ${row.ceOi?.let { formatCompactVolume(it) } ?: "—"}  |  ΔOI: ${row.ceChangeInOi?.let { formatSignedOi(it) } ?: "—"}  |  Vol: ${row.ceVolume?.let { formatCompactVolume(it) } ?: "—"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (lotSize != null && row.ceLtp != null) {
                            Text(
                                text = "1 Lot Buying Capital: ₹${formatInrPrice(row.ceLtp * lotSize)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = TelemetryCyan,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        if (row.ceGreeks != null) {
                            val g = row.ceGreeks
                            Text(
                                text = "Δ ${String.format(Locale.US, "%+.3f", g.delta)}  |  Γ ${String.format(Locale.US, "%.4f", g.gamma)}  |  Θ ${String.format(Locale.US, "%+.2f", g.thetaPerDay)}/d  |  ν ${String.format(Locale.US, "%.2f", g.vegaPer1PctIv)}  |  ρ ${String.format(Locale.US, "%+.3f", g.rhoPer1PctRate)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = SaffronAmber,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.testTag("ce_greeks_text")
                            )
                            Text(
                                text = "${g.sourceLabel} (not exchange-provided)",
                                style = MaterialTheme.typography.labelSmall,
                                color = NeutralSlate
                            )
                        } else {
                            Text(
                                text = "Greeks: Unavailable (requires valid Spot, Expiry & IV)",
                                style = MaterialTheme.typography.labelSmall,
                                color = NeutralSlate
                            )
                        }
                    }
                }

                // PUT (PE) Panel
                Surface(
                    color = BullishEmeraldBg.copy(alpha = 0.45f),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, BullishEmerald.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "PUT (PE) — ${row.peMoneyness.ifBlank { if (row.isAtm) "ATM" else "—" }} • ${row.peBuildup.labelEn}",
                            style = MaterialTheme.typography.labelMedium,
                            color = BullishEmerald,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "LTP: ${row.peLtp?.let { "₹${formatInrPrice(it)}" } ?: "—"}  |  IV: ${row.peIv?.let { String.format(Locale.US, "%.2f%%", it) } ?: "—"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Bid: ${row.peBid?.let { "₹${formatInrPrice(it)}" } ?: "—"} (${row.peBidQty ?: 0})  |  Ask: ${row.peAsk?.let { "₹${formatInrPrice(it)}" } ?: "—"} (${row.peAskQty ?: 0})",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "OI: ${row.peOi?.let { formatCompactVolume(it) } ?: "—"}  |  ΔOI: ${row.peChangeInOi?.let { formatSignedOi(it) } ?: "—"}  |  Vol: ${row.peVolume?.let { formatCompactVolume(it) } ?: "—"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (lotSize != null && row.peLtp != null) {
                            Text(
                                text = "1 Lot Buying Capital: ₹${formatInrPrice(row.peLtp * lotSize)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = TelemetryCyan,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        if (row.peGreeks != null) {
                            val g = row.peGreeks
                            Text(
                                text = "Δ ${String.format(Locale.US, "%+.3f", g.delta)}  |  Γ ${String.format(Locale.US, "%.4f", g.gamma)}  |  Θ ${String.format(Locale.US, "%+.2f", g.thetaPerDay)}/d  |  ν ${String.format(Locale.US, "%.2f", g.vegaPer1PctIv)}  |  ρ ${String.format(Locale.US, "%+.3f", g.rhoPer1PctRate)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = SaffronAmber,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.testTag("pe_greeks_text")
                            )
                            Text(
                                text = "${g.sourceLabel} (not exchange-provided)",
                                style = MaterialTheme.typography.labelSmall,
                                color = NeutralSlate
                            )
                        } else {
                            Text(
                                text = "Greeks: Unavailable (requires valid Spot, Expiry & IV)",
                                style = MaterialTheme.typography.labelSmall,
                                color = NeutralSlate
                            )
                        }
                    }
                }

                Text(
                    text = "Note: Greeks shown above are mathematically computed via Black-Scholes from real Spot, Strike, Expiry & IV (not exchange-provided). Per-strike historical candlestick charts require a licensed broker tick feed.",
                    style = MaterialTheme.typography.labelSmall,
                    color = NeutralSlate
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close", color = TelemetryCyan)
            }
        }
    )
}

@Composable
private fun OptionsChainUnavailableCard(
    title: String,
    message: String,
    source: String,
    nseSymbol: String?,
    lotSize: Int?,
    isHindi: Boolean,
    onRefresh: () -> Unit,
    onOpenUrl: (String) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Card(
            colors = CardDefaults.cardColors(containerColor = CarbonSurface),
            border = BorderStroke(1.dp, SaffronAmber.copy(alpha = 0.55f)),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("options_chain_unavailable_card")
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        color = SaffronAmber,
                        fontWeight = FontWeight.Bold
                    )
                    DataStatusBadge(DataStatus.UNAVAILABLE, isHindi)
                }
                if (nseSymbol != null && lotSize != null) {
                    Text(
                        text = "NSE F&O Symbol: $nseSymbol • Official Lot Size: $lotSize",
                        style = MaterialTheme.typography.labelMedium,
                        color = TelemetryCyan
                    )
                }
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Source: $source • Zero fabricated premiums or OI values are displayed.",
                    style = MaterialTheme.typography.labelSmall,
                    color = NeutralSlate
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = onRefresh,
                        colors = ButtonDefaults.buttonColors(containerColor = TelemetryCyan, contentColor = ObsidianCanvas),
                        modifier = Modifier.testTag("options_chain_retry_btn")
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Retry NSE Feed", fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(
                        onClick = { onOpenUrl("https://www.nseindia.com/option-chain") }
                    ) {
                        Icon(Icons.Default.OpenInNew, contentDescription = null, modifier = Modifier.size(15.dp), tint = SaffronAmber)
                        Spacer(Modifier.width(5.dp))
                        Text("Verify on NSE", color = SaffronAmber)
                    }
                }
            }
        }
    }
}

@Composable
private fun ChainMiniStat(label: String, value: String, color: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.labelMedium, color = color, fontWeight = FontWeight.Bold)
    }
}

private fun formatSignedOi(value: Long): String {
    val sign = if (value >= 0) "+" else "-"
    return "$sign${formatCompactVolume(kotlin.math.abs(value))}"
}
