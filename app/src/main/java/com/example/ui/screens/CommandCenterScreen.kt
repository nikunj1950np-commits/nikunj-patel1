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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.model.AppLanguage
import com.example.domain.model.CommandCenterStatus
import com.example.domain.model.FactorImpact
import com.example.domain.model.IndexListCategory
import com.example.domain.model.OptionDecisionAction
import com.example.domain.model.TradeConfirmationStage
import com.example.ui.components.SectionHeader
import com.example.ui.components.formatInrPrice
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

/**
 * MODULE 19: Intraday AI Market Command Center
 * Unified 14-point mobile trading cockpit showing live NIFTY/BANK NIFTY/SENSEX trends,
 * AI probabilities, India VIX, FII/DII sentiment, Options PCR/OI, Breadth, Strongest/Weakest sectors,
 * Top Breakout stocks, Support/Resistance, Active 3-Stage Confirmations & Upcoming News.
 */
@Composable
fun CommandCenterScreen(
    state: TerminalUiState,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onOpenIndexConstituents: (IndexListCategory) -> Unit,
    onOpenStockAnalysis: (String) -> Unit,
    onOpenTradeConfirmation: () -> Unit,
    onOpenOptionsChain: () -> Unit,
    onOpenBreakoutScanner: () -> Unit,
    onOpenStopLossCalc: () -> Unit,
    onOpenEconomicCalendar: () -> Unit,
    onOpenTradingJournal: () -> Unit,
    onOpenSmartAlerts: () -> Unit,
    onOpenDecisionMaker: () -> Unit,
    onOpenFiiDii: () -> Unit
) {
    val isHindi = state.language == AppLanguage.HI
    val cc = state.commandCenter
    val dec = state.marketDecision

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianCanvas),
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
                        modifier = Modifier.size(48.dp).testTag("command_center_back_btn")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = TelemetryCyan)
                    }
                    Column {
                        Text(
                            text = if (isHindi) "AI मार्केट कमांड सेंटर" else "Intraday AI Command Center",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            text = cc?.generatedAtIst ?: "Syncing live cockpit...",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                IconButton(
                    onClick = onRefresh,
                    modifier = Modifier.size(48.dp).testTag("command_center_refresh_btn")
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = "Refresh Command Center", tint = TelemetryCyan)
                }
            }
        }

        // 5-State Overall Market Status Banner
        item {
            val status = cc?.status ?: CommandCenterStatus.WAIT_FOR_CONFIRMATION
            val (bg, accent) = when (status) {
                CommandCenterStatus.BULLISH -> BullishEmeraldBg to BullishEmerald
                CommandCenterStatus.BEARISH -> BearishCrimsonBg to BearishCrimson
                CommandCenterStatus.HIGH_VOLATILITY -> BearishCrimsonBg to SaffronAmber
                CommandCenterStatus.SIDEWAYS -> SlateCard to SaffronAmber
                CommandCenterStatus.WAIT_FOR_CONFIRMATION -> TelemetryCyanBg to TelemetryCyan
            }
            Card(
                colors = CardDefaults.cardColors(containerColor = CarbonSurface),
                border = BorderStroke(1.2.dp, accent.copy(alpha = 0.7f)),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "GLOBALMARKET IQ STATUS",
                            style = MaterialTheme.typography.labelSmall,
                            color = TelemetryCyan,
                            fontWeight = FontWeight.Bold
                        )
                        Surface(
                            color = bg,
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, accent)
                        ) {
                            Text(
                                text = if (isHindi) status.labelHi else status.labelEn,
                                style = MaterialTheme.typography.labelMedium,
                                color = accent,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                    Text(
                        text = if (isHindi) cc?.statusExplanationHi ?: "डेटा लोड हो रहा है..." else cc?.statusExplanationEn ?: "Loading live market telemetry...",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    // 4. AI Probabilities strip
                    if (dec != null && !dec.isInsufficientData) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Bullish ${dec.bullishProbability}%", style = MaterialTheme.typography.labelMedium, color = BullishEmerald, fontWeight = FontWeight.Bold)
                            Text("Sideways ${dec.sidewaysProbability}%", style = MaterialTheme.typography.labelMedium, color = SaffronAmber, fontWeight = FontWeight.Bold)
                            Text("Bearish ${dec.bearishProbability}%", style = MaterialTheme.typography.labelMedium, color = BearishCrimson, fontWeight = FontWeight.Bold)
                        }
                    } else {
                        Text("AI Probabilities: INSUFFICIENT DATA", style = MaterialTheme.typography.labelSmall, color = SaffronAmber)
                    }
                }
            }
        }

        // 1–3. Live Index Trends (Clickable to open Constituent Lists)
        item {
            SectionHeader(
                title = "1–3. Index Trends & Key Levels",
                subtitle = "Tap any index row to open full constituent stocks"
            )
            Spacer(Modifier.height(6.dp))
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                CommandRowCard("NIFTY 50", cc?.niftyTrendText ?: "Loading...", TelemetryCyan) {
                    onOpenIndexConstituents(IndexListCategory.NIFTY_50)
                }
                CommandRowCard("BANK NIFTY", cc?.bankNiftyTrendText ?: "Loading...", TelemetryCyan) {
                    onOpenIndexConstituents(IndexListCategory.BANK_NIFTY)
                }
                CommandRowCard("SENSEX 30", cc?.sensexTrendText ?: "Loading...", TelemetryCyan) {
                    onOpenIndexConstituents(IndexListCategory.SENSEX_30)
                }
            }
        }

        // 5–8 & 12. VIX, FII/DII, Options PCR/OI, Breadth, Support & Resistance
        item {
            SectionHeader(
                title = "5–8. Volatility, Flows, Options & Breadth",
                subtitle = "Tap any card to open full dedicated module"
            )
            Spacer(Modifier.height(6.dp))
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                CommandRowCard("5. India VIX", cc?.vixValueText ?: "DATA NOT AVAILABLE", SaffronAmber, onOpenDecisionMaker)
                CommandRowCard("6. FII / DII Sentiment", cc?.fiiDiiSentimentText ?: "DATA NOT AVAILABLE", TelemetryCyan, onOpenFiiDii)
                CommandRowCard("7. Options PCR & Max Pain", cc?.optionsPcrOiText ?: "DATA NOT AVAILABLE", TelemetryCyan, onOpenOptionsChain)
                CommandRowCard("8. Market Breadth", cc?.breadthSummaryText ?: "Loading...", BullishEmerald, onOpenDecisionMaker)
                if (dec != null && dec.niftySupports.isNotEmpty() && dec.niftyResistances.isNotEmpty()) {
                    val srText = "Nifty S: ${dec.niftySupports.take(2).joinToString(" / ") { fmt0(it) }}  |  R: ${dec.niftyResistances.take(2).joinToString(" / ") { fmt0(it) }}"
                    CommandRowCard("12. Key Support & Resistance", srText, SaffronAmber, onOpenDecisionMaker)
                }
            }
        }

        // 9–10. Strongest & Weakest Sectors (Relative Strength vs NIFTY 50)
        item {
            SectionHeader(
                title = "9–10. Sector Rotation (RS vs Nifty 50)",
                subtitle = state.sectorRotationIntel.aiSummaryEn
            )
            Spacer(Modifier.height(6.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = CarbonSurface),
                    border = BorderStroke(1.dp, BullishEmerald.copy(alpha = 0.45f)),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Strongest 3", style = MaterialTheme.typography.labelMedium, color = BullishEmerald, fontWeight = FontWeight.Bold)
                        (cc?.strongestSectors.orEmpty()).forEach { s ->
                            Text(
                                text = "${s.metrics.sector.shortName} ${formatSignedPct(s.metrics.pctChange)} (RS ${formatSignedPct(s.relativeStrengthVsNifty)})",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                Card(
                    colors = CardDefaults.cardColors(containerColor = CarbonSurface),
                    border = BorderStroke(1.dp, BearishCrimson.copy(alpha = 0.45f)),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Weakest 3", style = MaterialTheme.typography.labelMedium, color = BearishCrimson, fontWeight = FontWeight.Bold)
                        (cc?.weakestSectors.orEmpty()).forEach { s ->
                            Text(
                                text = "${s.metrics.sector.shortName} ${formatSignedPct(s.metrics.pctChange)} (RS ${formatSignedPct(s.relativeStrengthVsNifty)})",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        // 13. Active 3-Stage AI Trade Confirmations
        item {
            SectionHeader(
                title = "13. Active AI Trade Confirmation Signals",
                subtitle = "WAIT / SETUP FORMING / CONFIRMED (10-factor confluence)",
                trailing = {
                    OutlinedButton(
                        onClick = onOpenTradeConfirmation,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                    ) { Text("Details →", style = MaterialTheme.typography.labelSmall, color = TelemetryCyan) }
                }
            )
            Spacer(Modifier.height(6.dp))
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                (cc?.activeConfirmations.orEmpty()).forEach { sig ->
                    val stageColor = when (sig.stage) {
                        TradeConfirmationStage.CONFIRMED -> if (sig.action == OptionDecisionAction.BUY_CE) BullishEmerald else BearishCrimson
                        TradeConfirmationStage.SETUP_FORMING -> SaffronAmber
                        TradeConfirmationStage.WAIT -> TelemetryCyan
                    }
                    Surface(
                        color = CarbonSurface,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, stageColor.copy(alpha = 0.55f)),
                        modifier = Modifier.fillMaxWidth().clickable(onClick = onOpenTradeConfirmation)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("${sig.instrument} • ${sig.stage.labelEn}", style = MaterialTheme.typography.titleSmall, color = stageColor, fontWeight = FontWeight.Bold)
                                Text(sig.summaryEn, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                            Spacer(Modifier.width(8.dp))
                            Text(sig.action.labelEn, style = MaterialTheme.typography.labelLarge, color = stageColor, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        // 11. Top Breakout & Breakdown Stocks
        item {
            SectionHeader(
                title = "11. Top Breakout & Breakdown Stocks",
                subtitle = "Tap any stock for 15-point AI Stock Analysis",
                trailing = {
                    OutlinedButton(
                        onClick = onOpenBreakoutScanner,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                    ) { Text("All (${state.breakoutItems.size}) →", style = MaterialTheme.typography.labelSmall, color = TelemetryCyan) }
                }
            )
        }
        val topBreakouts = cc?.topBreakoutStocks.orEmpty()
        if (topBreakouts.isEmpty()) {
            item { EmptyTerminalHint("Scanning NSE universe for resistance breakouts, support breakdowns & volume surges...") }
        } else {
            items(topBreakouts, key = { it.quote.symbol }) { b ->
                val color = if (b.direction == FactorImpact.POSITIVE) BullishEmerald else BearishCrimson
                Surface(
                    color = CarbonSurface,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, HairlineBorder),
                    modifier = Modifier.fillMaxWidth().clickable { onOpenStockAnalysis(b.quote.symbol) }
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("${b.quote.shortSymbol} • ₹${formatInrPrice(b.quote.price)}", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                            Text(b.triggers.take(3).joinToString(" • "), style = MaterialTheme.typography.labelSmall, color = TelemetryCyan, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Text(formatSignedPct(b.quote.changePercent), style = MaterialTheme.typography.labelLarge, color = color, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // 14. Upcoming Important Economic & Policy Events + Quick Tools
        item {
            SectionHeader(
                title = "14. Upcoming Economic & Policy Catalysts",
                subtitle = "RBI, Federal Reserve, CPI, GDP, Earnings (IST)",
                trailing = {
                    OutlinedButton(
                        onClick = onOpenEconomicCalendar,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                    ) { Text("Calendar →", style = MaterialTheme.typography.labelSmall, color = SaffronAmber) }
                }
            )
            Spacer(Modifier.height(6.dp))
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                (cc?.upcomingEvents.orEmpty()).forEach { ev ->
                    CommandRowCard("${ev.category} (${ev.impactLevel.labelEn})", "${ev.dateTimeIst} • ${ev.linkedHeadline ?: ev.title}", SaffronAmber, onOpenEconomicCalendar)
                }
            }
        }

        // Quick Tool Launchers (Modules 15, 17, 18)
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onOpenStopLossCalc, modifier = Modifier.weight(1f).testTag("cc_open_sl_calc")) {
                    Text("SL Calc", style = MaterialTheme.typography.labelSmall, color = TelemetryCyan)
                }
                OutlinedButton(onClick = onOpenTradingJournal, modifier = Modifier.weight(1f).testTag("cc_open_journal")) {
                    Text("Journal", style = MaterialTheme.typography.labelSmall, color = BullishEmerald)
                }
                OutlinedButton(onClick = onOpenSmartAlerts, modifier = Modifier.weight(1f).testTag("cc_open_alerts")) {
                    Text("Alerts", style = MaterialTheme.typography.labelSmall, color = SaffronAmber)
                }
            }
        }
    }
}

@Composable
private fun CommandRowCard(
    title: String,
    value: String,
    accent: androidx.compose.ui.graphics.Color,
    onClick: () -> Unit
) {
    Surface(
        color = CarbonSurface,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, HairlineBorder),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)) {
            Text(title, style = MaterialTheme.typography.labelSmall, color = accent, fontWeight = FontWeight.Bold)
            Text(value, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

private fun fmt0(v: Double) = String.format(Locale.US, "%,.0f", v)
