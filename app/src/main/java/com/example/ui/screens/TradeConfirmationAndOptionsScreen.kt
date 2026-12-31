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
import com.example.domain.engine.SetupSide
import com.example.domain.model.DataStatus
import com.example.domain.model.DerivativesChainSnapshot
import com.example.domain.engine.OptionActionRecommendation
import com.example.domain.engine.OptionsAnalysisSummary
import com.example.domain.model.FactorImpact
import com.example.domain.model.NiftyBankNiftyOptionsAnalysis
import com.example.domain.model.OptionBuildupType
import com.example.domain.model.OptionChainStrikeRow
import com.example.domain.model.OptionContractCandidate
import com.example.domain.model.OptionDecisionAction
import com.example.domain.model.OptionMarketDirection
import com.example.domain.model.OptionSetupAction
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
import com.example.ui.theme.NeutralSlate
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
 * - MODULE 12 & PHASE 6.0: Live NIFTY 50 & SENSEX Options Intelligence (BANK NIFTY gated off) (Upstox V2 Option Chain)
 */
@Composable
fun TradeConfirmationAndOptionsScreen(
    state: TerminalUiState,
    initialTab: Int = 0, // 0 = Module 11 Trade Confirmation, 1 = Module 12 / Phase 6.0 Options Chain
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onSelectExpiry: (Boolean, String) -> Unit = { _, _ -> },
    onSelectSensexExpiry: (String) -> Unit = {},
    trendSetuContent: (@Composable () -> Unit)? = null
) {
    val isHindi = state.language == AppLanguage.HI
    var activeTab by remember(initialTab) { mutableIntStateOf(initialTab) }
    var selectedChainIdx by remember { mutableIntStateOf(0) } // 0 = NIFTY, 1 = BANK NIFTY, 2 = FINNIFTY, 3 = SENSEX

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
                            text = if (activeTab == 0) "3-Stage Multi-Indicator Guard • Never 1-Indicator" else "NIFTY 50 & SENSEX OI, PCR, Max Pain & Buildup",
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
                item { EmptyTerminalHint("Computing 10-factor trade confirmation matrix for NIFTY 50 & SENSEX...") }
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
                    listOf("NIFTY 50", "SENSEX").forEachIndexed { idx, label ->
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

            if (selectedChainIdx == 0 && trendSetuContent != null) {
                item(key = "trendsetu") { trendSetuContent() }
            }

            val chain: DerivativesChainSnapshot? = when (selectedChainIdx) {
                0 -> state.niftyDerivatives
                else -> state.sensexDerivatives ?: DerivativesChainSnapshot(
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
                    source = "BSE Derivatives (Upstox V2 Option Chain)",
                    lastUpdatedEpochMs = state.lastSyncEpochMs,
                    statusNote = "Connect Upstox Analytics Token with BSE_FO entitlement to load live BSE SENSEX option chain. Zero strikes or premiums are invented."
                )
            }

            val phase60Analysis: NiftyBankNiftyOptionsAnalysis? = when (selectedChainIdx) {
                0 -> state.niftyOptionsIntelligence
                else -> state.sensexOptionsIntelligence
            }

            if (phase60Analysis != null) {
                if (phase60Analysis.availableExpiries.isNotEmpty()) {
                    item {
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Expiry:",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            phase60Analysis.availableExpiries.take(6).forEach { exp ->
                                FilterChip(
                                    selected = exp == phase60Analysis.expiryDate,
                                    onClick = {
                                        if (selectedChainIdx == 1) {
                                            onSelectSensexExpiry(exp)
                                        } else {
                                            onSelectExpiry(false, exp)
                                        }
                                    },
                                    label = { Text(exp) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = TelemetryCyanBg,
                                        selectedLabelColor = TelemetryCyan
                                    ),
                                    modifier = Modifier.testTag("expiry_chip_$exp")
                                )
                            }
                        }
                    }
                }

                // Sections (3) PCR & Max Pain, (4) OI Buildup, (7) Market Direction, (8) Trade Setup Details
                item {
                    Phase60OptionsIntelligenceCard(phase60Analysis, isHindi)
                }

                // Risk Manager, Budget Manager, Entry/Exit Timer (advisory only)
                item {
                    TradePlannerCard(
                        candidateLabel = phase60Analysis.recommendedCandidate?.tradingLabel,
                        premium = phase60Analysis.recommendedCandidate?.ltp,
                        premiumIsLive = chain?.dataStatus == DataStatus.LIVE,
                        lotSize = phase60Analysis.lotSize,
                        nowEpochMs = System.currentTimeMillis()
                    )
                }

                // Intraday setup checklist (NIFTY only: its candles and daily history are NIFTY-specific)
                if (selectedChainIdx == 0) {
                    item {
                        IntradaySetupCard(
                            side = when (phase60Analysis.recommendedCandidate?.side) {
                                "CE" -> SetupSide.CE
                                "PE" -> SetupSide.PE
                                else -> null
                            },
                            inputs = state.niftyIntradaySetupInputs
                        )
                    }
                }

                // Section (5) CE Opportunities
                item {
                    OptionCandidatesCard(
                        title = "5. CE Opportunities (${phase60Analysis.indexName})",
                        subtitle = "ATM / 1-Step ITM Calls with Actual Upstox LTP, Spread & Greeks",
                        candidates = phase60Analysis.ceCandidates,
                        accent = BullishEmerald
                    )
                }

                // Section (6) PE Opportunities
                item {
                    OptionCandidatesCard(
                        title = "6. PE Opportunities (${phase60Analysis.indexName})",
                        subtitle = "ATM / 1-Step ITM Puts with Actual Upstox LTP, Spread & Greeks",
                        candidates = phase60Analysis.peCandidates,
                        accent = BearishCrimson
                    )
                }

                // Section (9) Data Freshness & Diagnostics
                item {
                    OptionsFreshnessDiagnosticsCard(phase60Analysis)
                }
            } else {
                item {
                    AdvancedOptionsIntelligenceCard(state.optionsIntelligenceSummary, isHindi)
                }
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

            // Per-Strike CE / PE Option Chain Table (Section 1: NIFTY Option Chain / Section 2: BANK NIFTY Option Chain)
            val rows = phase60Analysis?.strikeRows?.takeIf { it.isNotEmpty() } ?: chain?.strikeRows.orEmpty()
            if (rows.isEmpty()) {
                item {
                    EmptyTerminalHint(
                        phase60Analysis?.blockingReasons?.firstOrNull()
                            ?: chain?.statusNote
                            ?: "Live option chain strike table currently unavailable. Configure Upstox Analytics Token or refresh."
                    )
                }
            } else {
                item {
                    Surface(
                        color = SlateCard,
                        shape = RoundedCornerShape(8.dp),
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
                items(rows, key = { it.strikePrice }) { r ->
                    OptionStrikeRowCard(r)
                }
                item {
                    val usesExchangeGreeks = phase60Analysis?.diagnostics?.exchangeGreeksAvailable == true
                    Text(
                        text = if (usesExchangeGreeks) {
                            "Note: Option Δ / Θ values shown above are Exchange-provided Upstox V2 Option Greeks."
                        } else {
                            "Note: Calc Δ / Θ / ρ values are Black-Scholes calculated from real Spot, Strike, Expiry & IV (not exchange-provided)."
                        },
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
    val rowBg = if (row.isAtm) TelemetryCyanBg else CarbonSurface
    val rowBorder = if (row.isAtm) TelemetryCyan else HairlineBorder
    Surface(
        color = rowBg,
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(if (row.isAtm) 1.2.dp else 0.8.dp, rowBorder),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("option_strike_row_${row.strikePrice.toInt()}")
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                // CE OI, ΔOI & Volume
                Column(modifier = Modifier.weight(1.15f)) {
                    Text(
                        text = "OI: ${formatCompactVolume(row.ceOi ?: 0L)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.SemiBold
                    )
                    val ceOiChg = row.ceChangeInOi
                    Text(
                        text = ceOiChg?.let { String.format(Locale.US, "%+,d", it) } ?: "—",
                        style = MaterialTheme.typography.labelSmall,
                        color = if ((ceOiChg ?: 0L) >= 0) BearishCrimson else BullishEmerald
                    )
                    Text(
                        text = "V: ${formatCompactVolume(row.ceVolume ?: 0L)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                // CE LTP, Price Change & IV
                Column(modifier = Modifier.weight(1.05f), horizontalAlignment = Alignment.End) {
                    Text(
                        text = row.ceLtp?.let { "₹${formatInrPrice(it)}" } ?: "—",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.ExtraBold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    val ceChg = row.ceChange
                    Text(
                        text = ceChg?.let { String.format(Locale.US, "%+.1f", it) } ?: (row.ceIv?.let { String.format(Locale.US, "IV %.1f", it) } ?: "—"),
                        style = MaterialTheme.typography.labelSmall,
                        color = if ((ceChg ?: 0.0) >= 0) BullishEmerald else BearishCrimson
                    )
                    if (row.ceIv != null && ceChg != null) {
                        Text(
                            text = String.format(Locale.US, "IV %.1f%%", row.ceIv),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // Strike Price + ATM Badge in Center
                Column(
                    modifier = Modifier
                        .weight(0.95f)
                        .padding(horizontal = 3.dp)
                        .background(SlateCard, RoundedCornerShape(6.dp))
                        .padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = fmt0(row.strikePrice),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (row.isAtm) TelemetryCyan else MaterialTheme.colorScheme.onBackground,
                        fontWeight = FontWeight.ExtraBold
                    )
                    val tag = when {
                        row.isAtm -> "ATM"
                        row.ceMoneyness == "ITM" -> "CE ITM"
                        row.peMoneyness == "ITM" -> "PE ITM"
                        else -> "OTM"
                    }
                    Text(
                        text = tag,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (row.isAtm) SaffronAmber else NeutralSlate,
                        fontWeight = if (row.isAtm) FontWeight.Bold else FontWeight.Normal
                    )
                }

                // PE LTP, Price Change & IV
                Column(modifier = Modifier.weight(1.05f), horizontalAlignment = Alignment.Start) {
                    Text(
                        text = row.peLtp?.let { "₹${formatInrPrice(it)}" } ?: "—",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.ExtraBold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    val peChg = row.peChange
                    Text(
                        text = peChg?.let { String.format(Locale.US, "%+.1f", it) } ?: (row.peIv?.let { String.format(Locale.US, "IV %.1f", it) } ?: "—"),
                        style = MaterialTheme.typography.labelSmall,
                        color = if ((peChg ?: 0.0) >= 0) BullishEmerald else BearishCrimson
                    )
                    if (row.peIv != null && peChg != null) {
                        Text(
                            text = String.format(Locale.US, "IV %.1f%%", row.peIv),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // PE OI, ΔOI & Volume
                Column(modifier = Modifier.weight(1.15f), horizontalAlignment = Alignment.End) {
                    Text(
                        text = "OI: ${formatCompactVolume(row.peOi ?: 0L)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.SemiBold
                    )
                    val peOiChg = row.peChangeInOi
                    Text(
                        text = peOiChg?.let { String.format(Locale.US, "%+,d", it) } ?: "—",
                        style = MaterialTheme.typography.labelSmall,
                        color = if ((peOiChg ?: 0L) >= 0) BullishEmerald else BearishCrimson
                    )
                    Text(
                        text = "V: ${formatCompactVolume(row.peVolume ?: 0L)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Buildups
            if (row.ceBuildup != OptionBuildupType.NEUTRAL || row.peBuildup != OptionBuildupType.NEUTRAL) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("CE: ${row.ceBuildup.labelEn}", style = MaterialTheme.typography.labelSmall, color = BearishCrimson)
                    Text("PE: ${row.peBuildup.labelEn}", style = MaterialTheme.typography.labelSmall, color = BullishEmerald)
                }
            }

            // Greeks if present
            if (row.ceGreeks != null || row.peGreeks != null) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(
                        text = row.ceGreeks?.let { g ->
                            val prefix = if (g.isCalculated) "Calc " else ""
                            "CE ${prefix}Δ ${String.format(Locale.US, "%+.2f", g.delta)} Θ ${String.format(Locale.US, "%+.1f", g.thetaPerDay)} ρ ${String.format(Locale.US, "%+.2f", g.rhoPer1PctRate)}"
                        } ?: "CE: —",
                        style = MaterialTheme.typography.labelSmall,
                        color = SaffronAmber
                    )
                    Text(
                        text = row.peGreeks?.let { g ->
                            val prefix = if (g.isCalculated) "Calc " else ""
                            "PE ${prefix}Δ ${String.format(Locale.US, "%+.2f", g.delta)} Θ ${String.format(Locale.US, "%+.1f", g.thetaPerDay)} ρ ${String.format(Locale.US, "%+.2f", g.rhoPer1PctRate)}"
                        } ?: "PE: —",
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
                    MiniLevel("PCR", summary.pcr?.let { String.format(Locale.US, "%.2f", it) } ?: "N/A", TelemetryCyan)
                    MiniLevel("Max Pain", summary.maxPainStrike?.let { fmt0(it) } ?: "N/A", SaffronAmber)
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

@Composable
private fun Phase60OptionsIntelligenceCard(
    analysis: NiftyBankNiftyOptionsAnalysis,
    isHindi: Boolean
) {
    val (dirBg, dirColor) = when (analysis.marketDirection) {
        OptionMarketDirection.BULLISH_BIAS -> BullishEmeraldBg to BullishEmerald
        OptionMarketDirection.BEARISH_BIAS -> BearishCrimsonBg to BearishCrimson
        OptionMarketDirection.SIDEWAYS_RANGE_BOUND -> SaffronAmberBg to SaffronAmber
        OptionMarketDirection.NO_CLEAR_DIRECTION -> SlateCard to MaterialTheme.colorScheme.onSurfaceVariant
    }
    val (actBg, actColor) = when (analysis.setupAction) {
        OptionSetupAction.BUY_CE_CANDIDATE -> BullishEmeraldBg to BullishEmerald
        OptionSetupAction.BUY_PE_CANDIDATE -> BearishCrimsonBg to BearishCrimson
        OptionSetupAction.WAIT_NO_TRADE -> SaffronAmberBg to SaffronAmber
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = CarbonSurface),
        border = BorderStroke(1.2.dp, TelemetryCyan.copy(alpha = 0.65f)),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("phase60_options_intelligence_card")
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${analysis.indexName} Options Intelligence",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = TelemetryCyan
                    )
                    Text(
                        text = "Exp ${analysis.expiryDate.ifBlank { "—" }} • Spot ${analysis.spotPrice?.let { formatInrPrice(it) } ?: "—"} • Lot ${analysis.lotSize ?: "—"}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                DataStatusBadge(analysis.dataStatus, isHindi)
            }

            // (3) PCR & Max Pain + OI Walls
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                MiniLevel("PCR", analysis.pcr?.let { String.format(Locale.US, "%.2f", it) } ?: "N/A", TelemetryCyan)
                MiniLevel("Max Pain", analysis.maxPainStrike?.let { fmt0(it) } ?: "N/A", SaffronAmber)
                MiniLevel("Call Wall (Res)", analysis.highestCallOiStrike?.let { fmt0(it) } ?: "N/A", BearishCrimson)
                MiniLevel("Put Wall (Sup)", analysis.highestPutOiStrike?.let { fmt0(it) } ?: "N/A", BullishEmerald)
            }

            // (4) OI Buildup Analysis
            Surface(color = SlateCard, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("4. OI Buildup Analysis", style = MaterialTheme.typography.labelSmall, color = TelemetryCyan, fontWeight = FontWeight.Bold)
                    Text(analysis.buildupSummary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(
                            text = "CE OI Δ: ${analysis.totalCallOiChange?.let { String.format(Locale.US, "%+,d", it) } ?: "N/A"}",
                            style = MaterialTheme.typography.labelSmall,
                            color = BearishCrimson
                        )
                        Text(
                            text = "PE OI Δ: ${analysis.totalPutOiChange?.let { String.format(Locale.US, "%+,d", it) } ?: "N/A"}",
                            style = MaterialTheme.typography.labelSmall,
                            color = BullishEmerald
                        )
                    }
                }
            }

            // (7) Market Direction & Score
            Surface(
                color = dirBg,
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(1.dp, dirColor.copy(alpha = 0.6f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(
                            text = "7. Market Direction: ${analysis.marketDirection.labelEn}",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = dirColor
                        )
                        Text(
                            text = "Score: ${analysis.tradeQualityScore.totalScore}/100",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = TelemetryCyan
                        )
                    }
                    analysis.reasons.take(3).forEach { r ->
                        Text("• $r", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurface)
                    }
                }
            }

            // (8) Trade Setup Details (Advisory Only)
            Surface(
                color = SlateCard,
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(1.dp, actColor.copy(alpha = 0.65f)),
                modifier = Modifier.fillMaxWidth().testTag("phase60_trade_setup_box")
            ) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("8. Trade Setup Details", style = MaterialTheme.typography.labelSmall, color = TelemetryCyan, fontWeight = FontWeight.Bold)
                        Surface(color = actBg, shape = RoundedCornerShape(6.dp), border = BorderStroke(1.dp, actColor)) {
                            Text(
                                text = analysis.setupAction.labelEn,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = actColor,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                    val cand = analysis.recommendedCandidate
                    if (cand != null) {
                        Text(
                            text = "${cand.tradingLabel} (${cand.moneyness}) • Key: ${cand.instrumentKey}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            MiniLevel("Option LTP", "₹${formatInrPrice(cand.ltp)}", TelemetryCyan)
                            MiniLevel("Stop Loss", cand.stopLoss?.let { "₹${formatInrPrice(it)}" } ?: "—", BearishCrimson)
                            MiniLevel("Target 1", cand.target1?.let { "₹${formatInrPrice(it)}" } ?: "—", BullishEmerald)
                            MiniLevel("Target 2", cand.target2?.let { "₹${formatInrPrice(it)}" } ?: "—", BullishEmerald)
                            MiniLevel("R:R", cand.riskRewardRatio, SaffronAmber)
                        }
                        Text(cand.invalidationLevel, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (analysis.blockingReasons.isNotEmpty()) {
                        analysis.blockingReasons.take(3).forEach { block ->
                            Text("• Blocked: $block", style = MaterialTheme.typography.labelSmall, color = SaffronAmber)
                        }
                    }
                }
            }

            Text(analysis.ivContextNote, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            analysis.expiryThetaWarning?.let { w ->
                Surface(color = SaffronAmberBg, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = w,
                        style = MaterialTheme.typography.labelSmall,
                        color = SaffronAmber,
                        modifier = Modifier.padding(8.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun OptionCandidatesCard(
    title: String,
    subtitle: String,
    candidates: List<OptionContractCandidate>,
    accent: androidx.compose.ui.graphics.Color
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = CarbonSurface),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.45f)),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = accent)
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (candidates.isEmpty()) {
                Text("No verified candidates currently loaded.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                candidates.take(4).forEach { c ->
                    Surface(color = SlateCard, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("${fmt0(c.strikePrice)} ${c.side} (${c.moneyness})", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = accent)
                                Text("LTP ₹${formatInrPrice(c.ltp)} • ${c.liquidityNote}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurface)
                            }
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("OI ${c.oi?.let { formatCompactVolume(it) } ?: "—"} | ΔOI ${c.changeInOi?.let { String.format(Locale.US, "%+,d", it) } ?: "—"}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text("IV ${c.iv?.let { String.format(Locale.US, "%.1f%%", it) } ?: "—"} | Δ ${c.delta?.let { String.format(Locale.US, "%+.2f", it) } ?: "—"}", style = MaterialTheme.typography.labelSmall, color = TelemetryCyan)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OptionsFreshnessDiagnosticsCard(analysis: NiftyBankNiftyOptionsAnalysis) {
    val d = analysis.diagnostics
    Card(
        colors = CardDefaults.cardColors(containerColor = CarbonSurface),
        border = BorderStroke(1.dp, HairlineBorder),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth().testTag("phase60_diagnostics_card")
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("9. Data Freshness & Diagnostics", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = TelemetryCyan)
            Text("Instrument: ${d.instrumentKey} | Expiry: ${d.expiryDate.ifBlank { "Unavailable" }}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("Chain API: ${d.apiStatus} (${d.strikeCount} strikes) | Contract API: ${d.contractApiStatus}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("Spot Feed: ${d.spotDataStatus.labelEn} | Option Chain Feed: ${d.dataStatus.labelEn} | Greeks: ${if (d.exchangeGreeksAvailable) "Exchange-Provided" else "Unavailable"}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("Prev OI Available Legs: ${d.prevOiAvailableCount} | Synced: ${formatIstTimestamp(d.lastFetchTimestampMs)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            d.suppressionReason?.let {
                Text("Gate Note: $it", style = MaterialTheme.typography.labelSmall, color = SaffronAmber)
            }
        }
    }
}
