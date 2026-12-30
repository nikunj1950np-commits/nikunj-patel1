package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.model.AppLanguage
import com.example.domain.model.BacktestValidationResult
import com.example.domain.model.FactorImpact
import com.example.domain.model.MarketDecisionSnapshot
import com.example.domain.model.MarketFactorItem
import com.example.domain.model.MovementDirection
import com.example.domain.model.OptionDecisionAction
import com.example.domain.model.TradingDecisionSignal
import com.example.ui.components.DataStatusBadge
import com.example.ui.components.SectionHeader
import com.example.ui.components.formatInrPrice
import com.example.ui.components.formatIstTimestamp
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
import com.example.ui.viewmodel.TerminalUiState
import java.util.Locale

/**
 * Modules 1, 2 & 8 Dedicated Screen:
 * - Tab 0: AI Market Prediction Dashboard (100%-sum Bullish/Bearish/Sideways probabilities)
 *          & AI Trading Decision Engine (BUY CE / BUY PE / WAIT for NIFTY 50, BANK NIFTY, SENSEX)
 * - Tab 1: Complete 15-Factor Breakdown (Current/Prev, Direction, Source, Timestamp, Status, Impact)
 * - Tab 2: Out-of-Sample Walk-Forward Historical Backtest & Model Validation
 */
@Composable
fun MarketDecisionMakerScreen(
    state: TerminalUiState,
    initialSubTab: Int = 0,
    onBack: () -> Unit,
    onRefresh: () -> Unit
) {
    BackHandler(onBack = onBack)

    val isHindi = state.language == AppLanguage.HI
    var subTab by rememberSaveable(initialSubTab) { mutableIntStateOf(initialSubTab) }
    var selectedBacktestInst by rememberSaveable { mutableStateOf("NIFTY 50") }
    val decision = state.marketDecision

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianCanvas)
    ) {
        // Header bar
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
                            .testTag("decision_back_btn")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to Dashboard", tint = TelemetryCyan)
                    }
                    Column {
                        Text(
                            text = if (isHindi) "AI मार्केट डिसीजन मेकर" else "AI Market Decision Maker",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onBackground,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = decision?.generatedAtIst ?: "Syncing 15 Indian & Global Factors...",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                IconButton(
                    onClick = onRefresh,
                    enabled = !state.isRefreshingMarket,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("decision_refresh_btn")
                ) {
                    if (state.isRefreshingMarket) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = TelemetryCyan)
                    } else {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh market decision", tint = TelemetryCyan)
                    }
                }
            }
        }

        // Sub-tab switcher
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf(
                Triple(0, if (isHindi) "निर्णय व सिग्नल" else "AI Decision", "decision_tab_overview"),
                Triple(1, if (isHindi) "15 कारक" else "15 Factors", "decision_tab_factors"),
                Triple(2, if (isHindi) "बैकटेस्ट" else "Backtest", "decision_tab_backtest")
            ).forEach { (idx, label, tag) ->
                FilterChip(
                    selected = subTab == idx,
                    onClick = { subTab = idx },
                    label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = TelemetryCyanBg,
                        selectedLabelColor = TelemetryCyan,
                        containerColor = CarbonSurface
                    ),
                    modifier = Modifier.testTag(tag)
                )
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (decision == null) {
                item {
                    EmptyTerminalHint(
                        if (state.isRefreshingMarket) "Computing weighted 15-factor Indian & global market model..."
                        else "Market data not yet synced. Tap Refresh above."
                    )
                }
            } else {
                when (subTab) {
                    0 -> {
                        item { ProbabilityDashboardCard(decision, isHindi) }
                        item { OutlookAndLevelsCard(decision, isHindi) }
                        item { ReasonsAndRisksCard(decision, isHindi) }
                        item {
                            SectionHeader(
                                title = if (isHindi) "AI ट्रेडिंग डिसीजन इंजन (BUY CE / BUY PE / WAIT)" else "AI Trading Decision Engine (BUY CE / BUY PE / WAIT)",
                                subtitle = if (isHindi) "सख्त पुष्टि नियम • बिना पुष्टि के WAIT को प्राथमिकता" else "Strict confirmation rules • Never invents option strikes/premiums"
                            )
                        }
                        val scopedDecisions = decision.tradingDecisions.filterNot {
                            it.instrument.equals("BANK NIFTY", ignoreCase = true)
                        }
                        items(scopedDecisions, key = { it.instrument }) { sig ->
                            TradingDecisionSignalCard(sig, isHindi)
                        }
                    }

                    1 -> {
                        item {
                            SectionHeader(
                                title = if (isHindi) "15 भारतीय और ग्लोबल मार्केट कारक" else "15 Tracked Market Factors",
                                subtitle = "${decision.availableGroupCount}/${decision.totalGroupCount} de-correlated groups active • Tap any factor for details"
                            )
                        }
                        items(decision.factors, key = { it.id }) { factor ->
                            MarketFactorRowCard(factor, isHindi)
                        }
                    }

                    else -> {
                        item {
                            SectionHeader(
                                title = if (isHindi) "ऐतिहासिक बैकटेस्टिंग और मॉडल सत्यापन" else "Historical Backtesting & Model Validation",
                                subtitle = "Strictly out-of-sample walk-forward on real 1-year daily candles (zero look-ahead bias)"
                            )
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf("NIFTY 50", "SENSEX").forEach { inst ->
                                    FilterChip(
                                        selected = selectedBacktestInst == inst,
                                        onClick = { selectedBacktestInst = inst },
                                        label = { Text(inst, style = MaterialTheme.typography.labelSmall) },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = SaffronAmberBg,
                                            selectedLabelColor = SaffronAmber,
                                            containerColor = CarbonSurface
                                        )
                                    )
                                }
                            }
                        }
                        item {
                            val bt = state.backtestResults[selectedBacktestInst]
                            if (bt == null) {
                                EmptyTerminalHint("Loading 1-year historical daily candles for $selectedBacktestInst...")
                            } else {
                                BacktestValidationCard(bt, isHindi)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProbabilityDashboardCard(decision: MarketDecisionSnapshot, isHindi: Boolean) {
    val activeCount = decision.factors.count { it.isAvailable }
    val missingCount = decision.factors.count { !it.isAvailable }
    val hasValidData = !decision.isInsufficientData

    val (directionLabel, directionColor) = when {
        decision.isInsufficientData -> (if (isHindi) "अपर्याप्त डेटा (WAIT)" else "INSUFFICIENT DATA (WAIT)") to SaffronAmber
        decision.bullishProbability >= 55 -> (if (isHindi) "तेजी का रुझान (BULLISH)" else "BULLISH BIAS") to BullishEmerald
        decision.bearishProbability >= 55 -> (if (isHindi) "मंदी का रुझान (BEARISH)" else "BEARISH BIAS") to BearishCrimson
        else -> (if (isHindi) "साइडवेज़ / दायरे में (SIDEWAYS)" else "SIDEWAYS / RANGEBOUND") to SaffronAmber
    }

    val confidenceText = if (hasValidData) {
        val maxProb = maxOf(decision.bullishProbability, decision.bearishProbability, decision.sidewaysProbability)
        "$maxProb% Confidence"
    } else {
        if (isHindi) "कॉन्फिडेंस: लाइव डेटा आवश्यक" else "Confidence: Awaiting LIVE Data"
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = SlateCard),
        border = BorderStroke(1.2.dp, TelemetryCyan.copy(alpha = 0.55f)),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("market_probability_card")
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            // Header Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Box(modifier = Modifier.size(8.dp).clip(RoundedCornerShape(4.dp)).background(TelemetryCyan))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (isHindi) decision.overallSentimentHi else decision.overallSentimentEn,
                        style = MaterialTheme.typography.titleMedium,
                        color = directionColor,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = "${decision.availableGroupCount}/${decision.totalGroupCount} De-Correlated Groups",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Direction & Confidence Institutional Banner
            Surface(
                color = CarbonSurface,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, directionColor.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = directionLabel,
                        style = MaterialTheme.typography.titleMedium,
                        color = directionColor,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = decision.intradayMarketDirection,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2
                    )
                    Surface(
                        color = if (hasValidData) BullishEmeraldBg else SaffronAmberBg,
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, if (hasValidData) BullishEmerald.copy(alpha = 0.6f) else SaffronAmber.copy(alpha = 0.6f))
                    ) {
                        Text(
                            text = confidenceText,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (hasValidData) BullishEmerald else SaffronAmber,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            // Factor Availability Counter Strip
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(modifier = Modifier.size(6.dp).clip(RoundedCornerShape(3.dp)).background(BullishEmerald))
                    Text(
                        text = "$activeCount / 15 Factors Active",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(modifier = Modifier.size(6.dp).clip(RoundedCornerShape(3.dp)).background(if (missingCount > 0) SaffronAmber else NeutralSlate))
                    Text(
                        text = "$missingCount Withheld / Unavail",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (missingCount > 0) SaffronAmber else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (decision.isInsufficientData) {
                Surface(
                    color = SaffronAmberBg,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, SaffronAmber.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Warning, contentDescription = null, tint = SaffronAmber, modifier = Modifier.size(18.dp))
                        Text(
                            text = "INSUFFICIENT DATA: Fewer than 4 independent factor groups are currently available. Directional probabilities withheld to prevent hallucination.",
                            style = MaterialTheme.typography.bodySmall,
                            color = SaffronAmber
                        )
                    }
                }
            } else {
                // 100%-sum stacked probability bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(14.dp)
                        .clip(RoundedCornerShape(7.dp))
                        .background(CarbonSurface)
                ) {
                    if (decision.bullishProbability > 0) {
                        Box(
                            modifier = Modifier
                                .weight(decision.bullishProbability.toFloat())
                                .fillMaxHeight()
                                .background(BullishEmerald)
                        )
                    }
                    if (decision.sidewaysProbability > 0) {
                        Box(
                            modifier = Modifier
                                .weight(decision.sidewaysProbability.toFloat())
                                .fillMaxHeight()
                                .background(SaffronAmber)
                        )
                    }
                    if (decision.bearishProbability > 0) {
                        Box(
                            modifier = Modifier
                                .weight(decision.bearishProbability.toFloat())
                                .fillMaxHeight()
                                .background(BearishCrimson)
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    ProbabilityBadge(if (isHindi) "तेजी (Bullish)" else "Bullish", "${decision.bullishProbability}%", BullishEmerald)
                    ProbabilityBadge(if (isHindi) "साइडवेज़" else "Sideways", "${decision.sidewaysProbability}%", SaffronAmber)
                    ProbabilityBadge(if (isHindi) "मंदी (Bearish)" else "Bearish", "${decision.bearishProbability}%", BearishCrimson)
                }
            }

            if (decision.missingDataWarnings.isNotEmpty()) {
                Text(
                    text = "Unavailable (${decision.missingDataWarnings.size}/15): ${decision.missingDataWarnings.take(2).joinToString(" • ")}",
                    style = MaterialTheme.typography.labelSmall,
                    color = SaffronAmber
                )
            }
        }
    }
}

@Composable
private fun ProbabilityBadge(label: String, value: String, color: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text = label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(text = value, style = MaterialTheme.typography.titleLarge, color = color, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun OutlookAndLevelsCard(decision: MarketDecisionSnapshot, isHindi: Boolean) {
    Card(
        colors = CardDefaults.cardColors(containerColor = CarbonSurface),
        border = BorderStroke(1.dp, HairlineBorder),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = if (isHindi) "इंडेक्स आउटलुक, सेक्टर लीडरशिप व प्रमुख स्तर" else "Index Outlooks, Sector Leaders & Support/Resistance",
                style = MaterialTheme.typography.titleSmall,
                color = TelemetryCyan,
                fontWeight = FontWeight.Bold
            )
            OutlookRow("Expected NIFTY Opening Bias", decision.expectedNiftyOpeningBias)
            OutlookRow("Intraday Market Direction", decision.intradayMarketDirection)
            OutlookRow("SENSEX Outlook", decision.sensexOutlook)

            HorizontalDivider(color = HairlineBorder)

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Strongest 3 Sectors", style = MaterialTheme.typography.labelSmall, color = BullishEmerald, fontWeight = FontWeight.Bold)
                    decision.strongestThreeSectors.forEach { s ->
                        Text(
                            text = "• ${s.sector.shortName} (${formatSignedPct(s.pctChange)})",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Weakest 3 Sectors", style = MaterialTheme.typography.labelSmall, color = BearishCrimson, fontWeight = FontWeight.Bold)
                    decision.weakestThreeSectors.forEach { s ->
                        Text(
                            text = "• ${s.sector.shortName} (${formatSignedPct(s.pctChange)})",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            HorizontalDivider(color = HairlineBorder)

            val nSup = decision.niftySupports.joinToString(" / ") { formatInrPrice(it) }.ifBlank { "—" }
            val nRes = decision.niftyResistances.joinToString(" / ") { formatInrPrice(it) }.ifBlank { "—" }
            val sSup = decision.sensexSupports.joinToString(" / ") { formatInrPrice(it) }.ifBlank { "—" }
            val sRes = decision.sensexResistances.joinToString(" / ") { formatInrPrice(it) }.ifBlank { "—" }

            OutlookRow("NIFTY 50 Major Supports", nSup, BullishEmerald)
            OutlookRow("NIFTY 50 Major Resistances", nRes, BearishCrimson)
            OutlookRow("SENSEX Major Supports", sSup, BullishEmerald)
            OutlookRow("SENSEX Major Resistances", sRes, BearishCrimson)
        }
    }
}

@Composable
private fun OutlookRow(label: String, value: String, valueColor: Color = MaterialTheme.colorScheme.onSurface) {
    Column {
        Text(text = label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(text = value, style = MaterialTheme.typography.bodySmall, color = valueColor)
    }
}

@Composable
private fun ReasonsAndRisksCard(decision: MarketDecisionSnapshot, isHindi: Boolean) {
    Card(
        colors = CardDefaults.cardColors(containerColor = CarbonSurface),
        border = BorderStroke(1.dp, HairlineBorder),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (decision.bullishReasons.isNotEmpty()) {
                Text(if (isHindi) "प्रमुख तेजी के कारण" else "Key Bullish Reasons", style = MaterialTheme.typography.labelLarge, color = BullishEmerald)
                decision.bullishReasons.forEach { r ->
                    Text("• $r", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                }
            }
            if (decision.bearishReasons.isNotEmpty()) {
                Text(if (isHindi) "प्रमुख मंदी के कारण" else "Key Bearish Reasons", style = MaterialTheme.typography.labelLarge, color = BearishCrimson)
                decision.bearishReasons.forEach { r ->
                    Text("• $r", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                }
            }
            if (decision.conflictingIndicators.isNotEmpty()) {
                Text(if (isHindi) "विरोधाभासी संकेत" else "Conflicting Indicators", style = MaterialTheme.typography.labelLarge, color = SaffronAmber)
                decision.conflictingIndicators.forEach { c ->
                    Text("• $c", style = MaterialTheme.typography.bodySmall, color = SaffronAmber)
                }
            }
            if (decision.marketRisks.isNotEmpty()) {
                Text(if (isHindi) "बाजार जोखिम (Risks)" else "Market Risks", style = MaterialTheme.typography.labelLarge, color = TelemetryCyan)
                decision.marketRisks.forEach { k ->
                    Text("• $k", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun TradingDecisionSignalCard(signal: TradingDecisionSignal, isHindi: Boolean) {
    val (bg, accent) = when (signal.action) {
        OptionDecisionAction.BUY_CE -> BullishEmeraldBg to BullishEmerald
        OptionDecisionAction.BUY_PE -> BearishCrimsonBg to BearishCrimson
        OptionDecisionAction.WAIT -> SaffronAmberBg to SaffronAmber
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = CarbonSurface),
        border = BorderStroke(1.2.dp, accent.copy(alpha = 0.65f)),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("trading_decision_${signal.instrument.replace(" ", "_")}")
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = signal.instrument,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onBackground,
                            fontWeight = FontWeight.Bold
                        )
                        DataStatusBadge(signal.dataStatus, isHindi)
                    }
                    Text(
                        text = "Spot: ${formatInrPrice(signal.spotPrice)} • R:R ${signal.riskRewardRatio}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Surface(
                    color = bg,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, accent)
                ) {
                    Text(
                        text = if (isHindi) signal.action.labelHi else signal.action.labelEn,
                        style = MaterialTheme.typography.labelMedium,
                        color = accent,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }

            if (signal.entryZoneLow != null && signal.stopLoss != null) {
                Surface(color = SlateCard, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        LevelItem("Entry Zone", "${formatInrPrice(signal.entryZoneLow)}", TelemetryCyan)
                        LevelItem("Stop Loss", "${formatInrPrice(signal.stopLoss)}", BearishCrimson)
                        LevelItem("Target 1", "${formatInrPrice(signal.target1)}", BullishEmerald)
                        LevelItem("Target 2", "${formatInrPrice(signal.target2)}", BullishEmerald)
                    }
                }
            }

            Text(
                text = if (isHindi) signal.reasonHi else signal.reasonEn,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface
            )

            if (signal.entryConditions.isNotEmpty()) {
                Text(
                    text = "Entry Conditions: ${signal.entryConditions.joinToString(" | ")}",
                    style = MaterialTheme.typography.labelSmall,
                    color = TelemetryCyan
                )
            }
            if (signal.supportingIndicators.isNotEmpty()) {
                Text(
                    text = "Supporting: ${signal.supportingIndicators.joinToString(" • ")}",
                    style = MaterialTheme.typography.labelSmall,
                    color = BullishEmerald
                )
            }
            if (signal.conflictingIndicators.isNotEmpty()) {
                Text(
                    text = "Conflicting / Guards: ${signal.conflictingIndicators.joinToString(" • ")}",
                    style = MaterialTheme.typography.labelSmall,
                    color = SaffronAmber
                )
            }

            Text(
                text = signal.optionChainNote,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "Signal: ${formatIstTimestamp(signal.signalTimestampEpochMs)} • Data: ${formatIstTimestamp(signal.dataTimestampEpochMs)}",
                style = MaterialTheme.typography.labelSmall,
                color = NeutralSlate
            )
        }
    }
}

@Composable
private fun LevelItem(label: String, value: String, color: Color) {
    Column {
        Text(text = label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(text = value, style = MaterialTheme.typography.labelMedium, color = color, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun MarketFactorRowCard(factor: MarketFactorItem, isHindi: Boolean) {
    var expanded by remember { mutableStateOf(false) }
    val impactColor = when (factor.impact) {
        FactorImpact.POSITIVE -> BullishEmerald
        FactorImpact.NEGATIVE -> BearishCrimson
        FactorImpact.NEUTRAL -> NeutralSlate
    }
    val dirColor = when (factor.direction) {
        MovementDirection.UP -> BullishEmerald
        MovementDirection.DOWN -> BearishCrimson
        MovementDirection.FLAT -> SaffronAmber
        MovementDirection.UNKNOWN -> NeutralSlate
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = SlateCard),
        border = BorderStroke(1.dp, HairlineBorder),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable { expanded = !expanded }
            .testTag("factor_card_${factor.number}")
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            // Header Row: Factor Number, Title & Status Badge
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Surface(
                        color = TelemetryCyanBg,
                        shape = RoundedCornerShape(6.dp),
                        border = BorderStroke(1.dp, TelemetryCyan.copy(alpha = 0.4f))
                    ) {
                        Text(
                            text = " #${factor.number} ",
                            style = MaterialTheme.typography.labelSmall,
                            color = TelemetryCyan,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (isHindi) factor.titleHi else factor.titleEn,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                DataStatusBadge(factor.dataStatus, isHindi)
            }

            // Metric Value & Contribution Impact Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${factor.direction.symbol} ",
                        style = MaterialTheme.typography.titleMedium,
                        color = dirColor,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = factor.currentValue,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Surface(
                        color = impactColor.copy(alpha = 0.16f),
                        shape = RoundedCornerShape(6.dp),
                        border = BorderStroke(1.dp, impactColor.copy(alpha = 0.4f))
                    ) {
                        Text(
                            text = if (isHindi) factor.impact.labelHi else factor.impact.labelEn,
                            style = MaterialTheme.typography.labelSmall,
                            color = impactColor,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    Icon(
                        imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = "Toggle factor details",
                        tint = NeutralSlate,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            // Freshness & Availability Telemetry Strip (two-line layout prevents clipping on 320-360dp widths)
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(if (factor.isAvailable) BullishEmerald else SaffronAmber)
                    )
                    Text(
                        text = if (factor.isAvailable) {
                            "Active / ${factor.dataStatus.labelEn}"
                        } else {
                            "Withheld / ${factor.dataStatus.labelEn}"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (factor.isAvailable) BullishEmerald else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false
                    )
                }
                Text(
                    text = if (factor.lastUpdatedEpochMs > 0L) {
                        val formatted = formatIstTimestamp(factor.lastUpdatedEpochMs)
                        val timePart = formatted.substringAfterLast(", ")
                        if (timePart.startsWith("12:00 AM")) {
                            "D1 Date: ${formatted.substringBeforeLast(", ")}"
                        } else {
                            if (factor.id == "INDIA_US_NEWS") "Latest headline: $formatted" else "Updated: $formatted"
                        }
                    } else factor.detailNote.ifBlank { "No timestamp: source not connected" },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (expanded) {
                HorizontalDivider(color = HairlineBorder)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Previous / Reference: ${factor.previousValue}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("Data Source: ${factor.dataSource}", style = MaterialTheme.typography.labelSmall, color = TelemetryCyan)
                    Text("Exact IST Timestamp: ${formatIstTimestamp(factor.lastUpdatedEpochMs)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("Group & Methodology: ${factor.groupId} • ${factor.detailNote}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (factor.normalizedScore != 0.0) {
                        Text(
                            text = "Normalized Contribution: ${String.format(Locale.US, "%+.2f", factor.normalizedScore)} (-1.0 to +1.0)",
                            style = MaterialTheme.typography.labelSmall,
                            color = impactColor,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BacktestValidationCard(bt: BacktestValidationResult, isHindi: Boolean) {
    fun fmtPct(v: Double?): String = if (v == null) "Insufficient Data" else String.format(Locale.US, "%.1f%%", v)

    Card(
        colors = CardDefaults.cardColors(containerColor = CarbonSurface),
        border = BorderStroke(1.dp, HairlineBorder),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("backtest_result_card")
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "${bt.instrument} Walk-Forward Backtest",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${bt.testedStartDate} → ${bt.testedEndDate} (${bt.totalObservations} sessions)",
                        style = MaterialTheme.typography.labelSmall,
                        color = TelemetryCyan
                    )
                }
            }

            if (bt.hasSufficientValidationData) {
                BacktestEdgeWarning(bt)
            }

            if (!bt.hasSufficientValidationData) {
                EmptyTerminalHint("Insufficient validation sample (<30 out-of-sample sessions). Accuracy metrics withheld.")
            } else {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    MetricBox("Overall Accuracy", fmtPct(bt.overallPredictionAccuracyPct), TelemetryCyan, Modifier.weight(1f))
                    Spacer(Modifier.width(8.dp))
                    MetricBox("Bullish Acc.", fmtPct(bt.bullishAccuracyPct), BullishEmerald, Modifier.weight(1f))
                    Spacer(Modifier.width(8.dp))
                    MetricBox("Bearish Acc.", fmtPct(bt.bearishAccuracyPct), BearishCrimson, Modifier.weight(1f))
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    MetricBox("Sideways Acc.", fmtPct(bt.sidewaysAccuracyPct), SaffronAmber, Modifier.weight(1f))
                    Spacer(Modifier.width(8.dp))
                    MetricBox("WAIT Freq.", fmtPct(bt.waitFrequencyPct), NeutralSlate, Modifier.weight(1f))
                    Spacer(Modifier.width(8.dp))
                    MetricBox("Trade Win Rate", fmtPct(bt.historicalWinRatePct), BullishEmerald, Modifier.weight(1f))
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    MetricBox("BUY CE (${bt.buyCeSignalsCount})", fmtPct(bt.buyCeWinRatePct), BullishEmerald, Modifier.weight(1f))
                    Spacer(Modifier.width(8.dp))
                    MetricBox("BUY PE (${bt.buyPeSignalsCount})", fmtPct(bt.buyPeWinRatePct), BearishCrimson, Modifier.weight(1f))
                    Spacer(Modifier.width(8.dp))
                    MetricBox("Avg R:R", bt.averageRiskReward?.let { String.format(Locale.US, "1 : %.2f", it) } ?: "—", TelemetryCyan, Modifier.weight(1f))
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    MetricBox("Max Drawdown", fmtPct(bt.maxDrawdownPct), BearishCrimson, Modifier.weight(1f))
                    Spacer(Modifier.width(8.dp))
                    MetricBox(
                        "Net Return (After ${bt.estimatedCostPerTradePct}% Cost)",
                        bt.netReturnAfterCostsPct?.let { formatSignedPct(it) } ?: "—",
                        if ((bt.netReturnAfterCostsPct ?: 0.0) >= 0.0) BullishEmerald else BearishCrimson,
                        Modifier.weight(1f)
                    )
                }
            }

            HorizontalDivider(color = HairlineBorder)
            Text(text = bt.methodologyNote, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Surface(color = SaffronAmberBg, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = bt.disclaimer,
                    style = MaterialTheme.typography.labelSmall,
                    color = SaffronAmber,
                    modifier = Modifier.padding(10.dp)
                )
            }
        }
    }
}

/**
 * Plain-language warning shown above the backtest metrics. Fires when the
 * out-of-sample results do not show an edge: accuracy near chance for three
 * classes (~33%), negative net return after costs, or average R:R below 1.5.
 */
@Composable
private fun BacktestEdgeWarning(bt: BacktestValidationResult) {
    val accuracy = bt.overallPredictionAccuracyPct
    val netReturn = bt.netReturnAfterCostsPct
    val rr = bt.averageRiskReward
    val weak = (accuracy != null && accuracy < 40.0) ||
        (netReturn != null && netReturn < 0.0) ||
        (rr != null && rr < 1.5)
    if (!weak) return
    Surface(
        color = SaffronAmberBg,
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, SaffronAmber),
        modifier = Modifier.fillMaxWidth().testTag("backtest_edge_warning")
    ) {
        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = "NO PROVEN EDGE — DO NOT TRADE REAL MONEY ON THIS",
                style = MaterialTheme.typography.labelLarge,
                color = SaffronAmber,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "Overall accuracy ${accuracy?.let { String.format(Locale.US, "%.1f%%", it) } ?: "—"} (about 33% is chance for 3 outcomes). " +
                    "Net return after costs ${netReturn?.let { formatSignedPct(it) } ?: "—"}. " +
                    "Average R:R ${rr?.let { String.format(Locale.US, "1 : %.2f", it) } ?: "—"}. " +
                    "Past simulated results do not predict live options performance.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onBackground
            )
        }
    }
}

@Composable
private fun MetricBox(label: String, value: String, color: Color, modifier: Modifier = Modifier) {
    Surface(
        color = SlateCard,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, HairlineBorder),
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Text(text = label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(2.dp))
            Text(text = value, style = MaterialTheme.typography.titleSmall, color = color, fontWeight = FontWeight.Bold)
        }
    }
}
