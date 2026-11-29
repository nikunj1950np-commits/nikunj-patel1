package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.model.AppLanguage
import com.example.domain.model.DataStatus
import com.example.domain.model.DerivativesChainSnapshot
import com.example.domain.engine.OptionActionRecommendation
import com.example.domain.engine.OptionsAnalysisSummary
import com.example.domain.model.FactorImpact
import com.example.domain.model.OptionBuildupType
import com.example.domain.model.OptionChainStrikeRow
import com.example.domain.model.OptionDecisionAction
import com.example.domain.model.TradeConfirmationResult
import com.example.domain.model.TradeConfirmationStage
import com.example.ui.components.DataStatusBadge
import com.example.ui.components.SectionHeader
import com.example.ui.components.formatCompactVolume
import com.example.ui.components.formatInrPrice
import com.example.ui.components.formatIstTimestamp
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

/**
 * Combined Screen for:
 * - MODULE 11: AI Trade Confirmation Engine (WAIT / SETUP FORMING / CONFIRMED with 10-check matrix)
 * - MODULE 12: Live Options Chain Intelligence (NIFTY, BANK NIFTY & SENSEX strike table, PCR, Max Pain, Buildup & Unusual OI)
 */
@Composable
fun TradeConfirmationAndOptionsScreen(
    state: TerminalUiState,
    initialTab: Int = 0, // 0 = Module 11 Trade Confirmation, 1 = Module 12 Options Chain
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onOpenUrl: (String) -> Unit
) {
    val isHindi = state.language == AppLanguage.HI
    var activeTab by remember(initialTab) { mutableIntStateOf(initialTab) }
    var selectedChainIdx by remember { mutableIntStateOf(0) } // 0 = NIFTY, 1 = BANK NIFTY, 2 = SENSEX

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianCanvas)
            .testTag("trade_confirm_options_lazy_column"),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.size(48.dp).testTag("trade_options_back_btn")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = TelemetryCyan)
                    }
                    Column {
                        Text(
                            text = if (activeTab == 0) "AI Trade Confirmation Engine" else "Live Options Chain Intelligence",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            text = if (activeTab == 0) "3-Stage Multi-Indicator Guard • Never 1-Indicator" else "NIFTY • BANK NIFTY • SENSEX OI, PCR, Max Pain & Buildup",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                IconButton(onClick = onRefresh, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Default.Refresh, contentDescription = "Refresh", tint = TelemetryCyan)
                }
            }
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = activeTab == 0,
                    onClick = { activeTab = 0 },
                    label = { Text("Trade Confirmation") },
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = TelemetryCyanBg, selectedLabelColor = TelemetryCyan),
                    modifier = Modifier.testTag("subtab_trade_confirm")
                )
                FilterChip(
                    selected = activeTab == 1,
                    onClick = { activeTab = 1 },
                    label = { Text("Options Chain") },
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = TelemetryCyanBg, selectedLabelColor = TelemetryCyan),
                    modifier = Modifier.testTag("subtab_options_chain")
                )
            }
        }

        if (activeTab == 0) {
            item {
                SectionHeader(
                    title = "3-Stage Intraday Confirmation Matrix",
                    subtitle = "WAIT → SETUP FORMING → CONFIRMED (Requires LIVE multi-factor confluence)"
                )
            }
            if (state.tradeConfirmations.isEmpty()) {
                item { EmptyTerminalHint("Computing 10-factor trade confirmation matrix for NIFTY 50, BANK NIFTY & SENSEX...") }
            } else {
                items(state.tradeConfirmations, key = { it.instrument }) { result ->
                    TradeConfirmationCard(result, isHindi)
                }
            }
        } else {
            item {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf("NIFTY", "BANK NIFTY", "FINNIFTY", "SENSEX").forEachIndexed { idx, label ->
                        FilterChip(
                            selected = selectedChainIdx == idx,
                            onClick = { selectedChainIdx = idx },
                            label = { Text(label) },
                            colors = FilterChipDefaults.filterChipColors(selectedContainerColor = TelemetryCyanBg, selectedLabelColor = TelemetryCyan),
                            modifier = Modifier.testTag("chain_tab_$idx")
                        )
                    }
                }
            }

            val chain: DerivativesChainSnapshot? = when (selectedChainIdx) {
                0 -> state.niftyDerivatives
                1 -> state.bankNiftyDerivatives
                2 -> state.finniftyDerivatives
                else -> DerivativesChainSnapshot(
                    indexName = "SENSEX",
                    futuresOi = null,
                    futuresOiChangePct = null,
                    pcr = null,
                    maxPainStrike = null,
                    highestCallOiStrike = null,
                    highestPutOiStrike = null,
                    callWritingChange = null,
                    putWritingChange = null,
                    dataStatus = DataStatus.UNAVAILABLE,
                    source = "BSE Derivatives (Authorized Broker Feed Required)",
                    lastUpdatedEpochMs = state.lastSyncEpochMs,
                    statusNote = "BSE SENSEX live option chain requires an authorized broker API (Upstox / Zerodha Kite / Dhan). Zero strikes or premiums are invented."
                )
            }

            item {
                AdvancedOptionsIntelligenceCard(state.optionsIntelligenceSummary, isHindi)
            }

            item {
                OptionsChainSummaryCard(chain, isHindi, onOpenUrl)
            }

            // Unusual OI Activity Alerts
            val unusual = chain?.unusualOiAlerts.orEmpty()
            if (unusual.isNotEmpty()) {
                item {
                    SectionHeader(
                        title = "Unusual OI & Volume Spike Alerts",
                        subtitle = "Strikes with >=2.5x average OI change or >=3.0x volume surge"
                    )
                }
                items(unusual) { alert ->
                    val tag = when (alert.alertType) {
                        "OI_AND_VOLUME_SPIKE" -> "[OI+VOL]"
                        "VOLUME_SPIKE" -> "[VOL]"
                        else -> "[OI]"
                    }
                    Card(
                        colors = CardDefaults.cardColors(containerColor = SaffronAmberBg),
                        border = BorderStroke(1.dp, SaffronAmber.copy(alpha = 0.6f)),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(
                                text = "$tag ${alert.indexName} ${fmt0(alert.strikePrice)} ${alert.side} • ${alert.buildup.labelEn}",
                                style = MaterialTheme.typography.titleSmall,
                                color = SaffronAmber,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "OI Δ ${String.format(Locale.US, "%+,d", alert.changeInOi)} (Total ${formatCompactVolume(alert.totalOi)}) — ${alert.explanation}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }

            // Per-Strike CE / PE Option Chain Table
            val rows = chain?.strikeRows.orEmpty()
            if (rows.isEmpty()) {
                item {
                    EmptyTerminalHint(
                        chain?.statusNote
                            ?: "Live option chain strike table currently unavailable on this IP. Verify directly on NSE/BSE or connect an authorized broker feed."
                    )
                }
            } else {
                item {
                    Surface(color = SlateCard, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp)) {
                            Text("CE OI/Δ", style = MaterialTheme.typography.labelSmall, color = BearishCrimson, modifier = Modifier.weight(1.1f))
                            Text("CE LTP/IV", style = MaterialTheme.typography.labelSmall, color = BearishCrimson, modifier = Modifier.weight(1f), textAlign = TextAlign.End)
                            Text("STRIKE", style = MaterialTheme.typography.labelSmall, color = TelemetryCyan, fontWeight = FontWeight.Bold, modifier = Modifier.weight(0.95f), textAlign = TextAlign.Center)
                            Text("PE LTP/IV", style = MaterialTheme.typography.labelSmall, color = BullishEmerald, modifier = Modifier.weight(1f))
                            Text("PE OI/Δ", style = MaterialTheme.typography.labelSmall, color = BullishEmerald, modifier = Modifier.weight(1.1f), textAlign = TextAlign.End)
                        }
                    }
                }
                items(rows, key = { it.strikePrice }) { r ->
                    OptionStrikeRowCard(r)
                }
                item {
                    Text(
                        text = "Note: Calc Δ / Θ / ρ values are Black-Scholes calculated from real Spot, Strike, Expiry & IV (not exchange-provided).",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun TradeConfirmationCard(res: TradeConfirmationResult, isHindi: Boolean) {
    val (bg, accent) = when (res.stage) {
        TradeConfirmationStage.CONFIRMED -> if (res.action == OptionDecisionAction.BUY_CE) BullishEmeraldBg to BullishEmerald else BearishCrimsonBg to BearishCrimson
        TradeConfirmationStage.SETUP_FORMING -> SaffronAmberBg to SaffronAmber
        TradeConfirmationStage.WAIT -> SlateCard to TelemetryCyan
    }
    Card(
        colors = CardDefaults.cardColors(containerColor = CarbonSurface),
        border = BorderStroke(1.2.dp, accent.copy(alpha = 0.65f)),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${res.instrument} • Spot ${formatInrPrice(res.spotPrice)}",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "${res.passedCount}/${res.totalChecks} checks aligned • ${formatIstTimestamp(res.signalTimestampEpochMs)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Surface(color = bg, shape = RoundedCornerShape(8.dp), border = BorderStroke(1.dp, accent)) {
                        Text(
                            text = "${res.stage.labelEn} • ${res.action.labelEn}",
                            style = MaterialTheme.typography.labelSmall,
                            color = accent,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                    DataStatusBadge(res.dataStatus, isHindi)
                }
            }

            Text(
                text = if (isHindi) res.summaryHi else res.summaryEn,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface
            )

            if (res.stage == TradeConfirmationStage.CONFIRMED && res.stopLoss != null && res.target1 != null) {
                Surface(color = SlateCard, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        MiniLevel("Entry", formatInrPrice(res.entryZoneLow), TelemetryCyan)
                        MiniLevel("Stop Loss", formatInrPrice(res.stopLoss), BearishCrimson)
                        MiniLevel("Target 1", formatInrPrice(res.target1), BullishEmerald)
                        MiniLevel("Target 2", formatInrPrice(res.target2), BullishEmerald)
                        MiniLevel("R:R", res.riskRewardRatio, SaffronAmber)
                    }
                }
            }

            // 10-check checklist grid (2 columns)
            res.checks.chunked(2).forEach { pair ->
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    pair.forEach { chk ->
                        val chkColor = when (chk.bias) {
                            FactorImpact.POSITIVE -> BullishEmerald
                            FactorImpact.NEGATIVE -> BearishCrimson
                            FactorImpact.NEUTRAL -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                        Surface(
                            color = SlateCard,
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, chkColor.copy(alpha = 0.35f)),
                            modifier = Modifier.weight(1f)
                        ) {
                            Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
                                Text(chk.label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(
                                    text = chk.valueText,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = chkColor,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun OptionsChainSummaryCard(
    chain: DerivativesChainSnapshot?,
    isHindi: Boolean,
    onOpenUrl: (String) -> Unit
) {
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
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${chain?.indexName ?: "NIFTY"} Option Chain ${chain?.expiryDate?.let { "• Exp $it" } ?: ""}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = chain?.source ?: "NSE India Official Option Chain",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                DataStatusBadge(chain?.dataStatus ?: DataStatus.UNAVAILABLE, isHindi)
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                MiniLevel("PCR", chain?.pcr?.let { String.format(Locale.US, "%.2f", it) } ?: "N/A", TelemetryCyan)
                MiniLevel("Max Pain", chain?.maxPainStrike?.let { fmt0(it) } ?: "N/A", SaffronAmber)
                MiniLevel("Key Res (CE)", chain?.highestCallOiStrike?.let { fmt0(it) } ?: "N/A", BearishCrimson)
                MiniLevel("Key Sup (PE)", chain?.highestPutOiStrike?.let { fmt0(it) } ?: "N/A", BullishEmerald)
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                    text = "Call Writing Δ: ${chain?.callWritingChange?.let { String.format(Locale.US, "%+,d", it) } ?: "DATA NOT AVAILABLE"}",
                    style = MaterialTheme.typography.labelSmall,
                    color = BearishCrimson
                )
                Text(
                    text = "Put Writing Δ: ${chain?.putWritingChange?.let { String.format(Locale.US, "%+,d", it) } ?: "DATA NOT AVAILABLE"}",
                    style = MaterialTheme.typography.labelSmall,
                    color = BullishEmerald
                )
            }
            Text(
                text = chain?.statusNote ?: "No option data fabricated.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedButton(
                onClick = {
                    val url = if (chain?.indexName == "SENSEX") "https://www.bseindia.com/markets/Derivatives/DeriReports/DeriOptionchain.html"
                    else "https://www.nseindia.com/option-chain"
                    onOpenUrl(url)
                },
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Icon(Icons.Default.OpenInNew, contentDescription = null, modifier = Modifier.size(14.dp), tint = TelemetryCyan)
                Spacer(Modifier.width(6.dp))
                Text("Verify Official Exchange Option Chain", style = MaterialTheme.typography.labelSmall, color = TelemetryCyan)
            }
        }
    }
}

@Composable
private fun OptionStrikeRowCard(row: OptionChainStrikeRow) {
    Surface(
        color = if (row.isAtm) TelemetryCyanBg else CarbonSurface,
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, if (row.isAtm) TelemetryCyan else HairlineBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1.1f)) {
                    Text(formatCompactVolume(row.ceOi ?: 0L), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurface)
                    Text(
                        text = row.ceChangeInOi?.let { String.format(Locale.US, "%+,d", it) } ?: "—",
                        style = MaterialTheme.typography.labelSmall,
                        color = if ((row.ceChangeInOi ?: 0L) >= 0) BearishCrimson else BullishEmerald
                    )
                }
                Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                    Text(row.ceLtp?.let { "₹${formatInrPrice(it)}" } ?: "—", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                    Text("IV ${row.ceIv?.let { String.format(Locale.US, "%.1f", it) } ?: "—"}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(
                    text = fmt0(row.strikePrice) + if (row.isAtm) "\nATM" else "",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (row.isAtm) TelemetryCyan else SaffronAmber,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(0.95f)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(row.peLtp?.let { "₹${formatInrPrice(it)}" } ?: "—", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                    Text("IV ${row.peIv?.let { String.format(Locale.US, "%.1f", it) } ?: "—"}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Column(modifier = Modifier.weight(1.1f), horizontalAlignment = Alignment.End) {
                    Text(formatCompactVolume(row.peOi ?: 0L), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurface)
                    Text(
                        text = row.peChangeInOi?.let { String.format(Locale.US, "%+,d", it) } ?: "—",
                        style = MaterialTheme.typography.labelSmall,
                        color = if ((row.peChangeInOi ?: 0L) >= 0) BullishEmerald else BearishCrimson
                    )
                }
            }
            if (row.ceBuildup != OptionBuildupType.NEUTRAL || row.peBuildup != OptionBuildupType.NEUTRAL) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("CE: ${row.ceBuildup.labelEn}", style = MaterialTheme.typography.labelSmall, color = BearishCrimson)
                    Text("PE: ${row.peBuildup.labelEn}", style = MaterialTheme.typography.labelSmall, color = BullishEmerald)
                }
            }
            if (row.ceGreeks != null || row.peGreeks != null) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(
                        text = row.ceGreeks?.let { g ->
                            "CE Calc Δ ${String.format(Locale.US, "%+.2f", g.delta)} Θ ${String.format(Locale.US, "%+.1f", g.thetaPerDay)} ρ ${String.format(Locale.US, "%+.2f", g.rhoPer1PctRate)}"
                        } ?: "CE Greeks: —",
                        style = MaterialTheme.typography.labelSmall,
                        color = SaffronAmber
                    )
                    Text(
                        text = row.peGreeks?.let { g ->
                            "PE Calc Δ ${String.format(Locale.US, "%+.2f", g.delta)} Θ ${String.format(Locale.US, "%+.1f", g.thetaPerDay)} ρ ${String.format(Locale.US, "%+.2f", g.rhoPer1PctRate)}"
                        } ?: "PE Greeks: —",
                        style = MaterialTheme.typography.labelSmall,
                        color = SaffronAmber
                    )
                }
            }
        }
    }
}

@Composable
private fun MiniLevel(label: String, value: String, color: androidx.compose.ui.graphics.Color) {
    Column {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.labelMedium, color = color, fontWeight = FontWeight.Bold)
    }
}

private fun fmt0(v: Double) = String.format(Locale.US, "%,.0f", v)

@Composable
private fun AdvancedOptionsIntelligenceCard(
    summary: OptionsAnalysisSummary?,
    isHindi: Boolean
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = CarbonSurface),
        border = BorderStroke(1.2.dp, TelemetryCyan.copy(alpha = 0.65f)),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("phase3b_options_intelligence_card")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Header Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (isHindi) "फेज 3B ऑप्शन्स इंटेलिजेंस इंजन" else "Phase 3B Options Intelligence Engine",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = TelemetryCyan
                    )
                    Text(
                        text = if (isHindi) "स्ट्राइक-वाइज PCR, मैक्स पेन, सपोर्ट/रेजिस्टेंस व थीटा जोखिम" else "Strike-wise PCR, Max Pain, Support/Resistance & Theta Risk",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (summary != null) {
                    val (recBg, recColor) = when (summary.recommendation) {
                        OptionActionRecommendation.BUY_CE -> BullishEmeraldBg to BullishEmerald
                        OptionActionRecommendation.BUY_PE -> BearishCrimsonBg to BearishCrimson
                        OptionActionRecommendation.WAIT -> SaffronAmberBg to SaffronAmber
                    }
                    Surface(
                        color = recBg,
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, recColor.copy(alpha = 0.7f))
                    ) {
                        Text(
                            text = summary.recommendation.name.replace("_", " "),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = recColor,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            if (summary == null || (summary.recommendation == OptionActionRecommendation.WAIT && summary.confidenceScore == 0)) {
                Surface(
                    color = SlateCard,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Surface(color = SaffronAmberBg, shape = RoundedCornerShape(4.dp)) {
                                Text(
                                    text = "WAIT / FEED UNAVAILABLE",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = SaffronAmber,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                        Text(
                            text = "Full option chain strikes are currently unavailable or protected by exchange WAF on this public IP. Actionable options buying recommendations strictly default to WAIT / NO TRADE (zero fabricated strikes or premiums).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                // Key metrics row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    MiniLevel("PCR", String.format(Locale.US, "%.2f", summary.pcr), TelemetryCyan)
                    MiniLevel("Max Pain", fmt0(summary.maxPainStrike), SaffronAmber)
                    MiniLevel("Support (PE)", summary.supportZone, BullishEmerald)
                    MiniLevel("Resistance (CE)", summary.resistanceZone, BearishCrimson)
                }

                // Confidence score & Expiry row
                Surface(
                    color = SlateCard,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Confidence Score: ${summary.confidenceScore}/100",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = TelemetryCyan
                        )
                        Text(
                            text = summary.expiryRiskNote,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (summary.daysToExpiry != null && summary.daysToExpiry <= 1.0) BearishCrimson else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // Supporting reasons
                if (summary.supportingReasons.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("Evidence & Indicators:", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                        summary.supportingReasons.take(3).forEach { r ->
                            Text("• $r", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }

                // Risk warnings
                if (summary.riskWarnings.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        summary.riskWarnings.forEach { w ->
                            Text("⚠️ $w", style = MaterialTheme.typography.labelSmall, color = SaffronAmber)
                        }
                    }
                }
            }
        }
    }
}
