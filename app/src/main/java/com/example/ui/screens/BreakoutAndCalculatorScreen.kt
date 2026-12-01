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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.engine.IntradaySuiteEngine
import com.example.domain.model.AppLanguage
import com.example.domain.model.BreakoutFilterType
import com.example.domain.model.BreakoutScannerItem
import com.example.domain.model.FactorImpact
import com.example.ui.components.DataStatusBadge
import com.example.ui.components.SectionHeader
import com.example.ui.components.formatCompactVolume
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
import com.example.ui.theme.SlateCard
import com.example.ui.theme.TelemetryCyan
import com.example.ui.theme.TelemetryCyanBg
import com.example.ui.viewmodel.TerminalUiState
import java.util.Locale

/**
 * Combined Screen for:
 * - MODULE 13: Live Breakout & Breakdown Scanner across tracked NSE universe (tap stock -> AI Stock Analysis)
 * - MODULE 15: Smart Stop Loss, Target & Position Sizing Calculator (using live ATR/VWAP/EMA21 when stock selected)
 */
@Composable
fun BreakoutAndCalculatorScreen(
    state: TerminalUiState,
    initialTab: Int = 0, // 0 = Breakout Scanner, 1 = Smart SL & Target Calculator
    onBack: () -> Unit,
    onOpenStockAnalysis: (String) -> Unit
) {
    val isHindi = state.language == AppLanguage.HI
    var activeTab by remember(initialTab) { mutableIntStateOf(initialTab) }
    var breakoutFilter by remember { mutableStateOf(BreakoutFilterType.ALL) }
    var searchQuery by remember { mutableStateOf("") }

    // Module 15 Calculator State
    var calcSymbol by remember { mutableStateOf("RELIANCE") }
    var calcIsLong by remember { mutableStateOf(true) }
    var capitalStr by remember { mutableStateOf("100000") }
    var riskPctStr by remember { mutableStateOf("1.5") }
    var entryStr by remember { mutableStateOf("") }
    var customSlStr by remember { mutableStateOf("") }

    val matchedStock = remember(calcSymbol, state.allStockQuotes) {
        val q = calcSymbol.trim().uppercase(Locale.US).removeSuffix(".NS")
        state.allStockQuotes["$q.NS"]
    }

    val effectiveEntry = entryStr.toDoubleOrNull() ?: matchedStock?.price ?: 1000.0
    val calcResult = remember(calcSymbol, calcIsLong, capitalStr, riskPctStr, entryStr, customSlStr, matchedStock) {
        IntradaySuiteEngine.calculateSmartStopLossAndTarget(
            symbolLabel = matchedStock?.shortSymbol ?: calcSymbol.ifBlank { "Custom Trade" },
            isLong = calcIsLong,
            capitalInr = capitalStr.toDoubleOrNull() ?: 0.0,
            riskPercent = riskPctStr.toDoubleOrNull() ?: 0.0,
            entryPrice = effectiveEntry,
            customStopLoss = customSlStr.toDoubleOrNull(),
            stockQuote = matchedStock
        )
    }

    val filteredBreakouts = remember(state.allStockQuotes, breakoutFilter, searchQuery, state.lastSyncEpochMs) {
        IntradaySuiteEngine.scanBreakoutsAndBreakdowns(
            stocks = state.allStockQuotes.values,
            filter = breakoutFilter,
            query = searchQuery,
            nowEpochMs = state.lastSyncEpochMs.takeIf { it > 0L } ?: System.currentTimeMillis()
        )
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianCanvas),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.size(48.dp).testTag("breakout_calc_back_btn")
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = TelemetryCyan)
                }
                Column {
                    Text(
                        text = if (activeTab == 0) "Live Breakout & Breakdown Scanner" else "Smart Stop Loss & Target Calculator",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = if (activeTab == 0) "Resistance/Support, Volume, EMA Cross, VWAP & RSI Momentum" else "Volatility & Technical Position Sizing Engine",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = activeTab == 0,
                    onClick = { activeTab = 0 },
                    label = { Text("Breakout Scanner (${filteredBreakouts.size})") },
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = TelemetryCyanBg, selectedLabelColor = TelemetryCyan),
                    modifier = Modifier.testTag("subtab_breakout_scanner")
                )
                FilterChip(
                    selected = activeTab == 1,
                    onClick = { activeTab = 1 },
                    label = { Text("SL & Target Calc") },
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = TelemetryCyanBg, selectedLabelColor = TelemetryCyan),
                    modifier = Modifier.testTag("subtab_sl_calculator")
                )
            }
        }

        if (activeTab == 0) {
            item {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Search NSE stock or sector...", style = MaterialTheme.typography.bodySmall) },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = TelemetryCyan) },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(Icons.Default.Close, contentDescription = "Clear")
                            }
                        }
                    },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = TelemetryCyan,
                        unfocusedBorderColor = HairlineBorder,
                        focusedContainerColor = CarbonSurface,
                        unfocusedContainerColor = CarbonSurface
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().testTag("breakout_search_input")
                )
                Spacer(Modifier.height(8.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(BreakoutFilterType.entries) { f ->
                        FilterChip(
                            selected = breakoutFilter == f,
                            onClick = { breakoutFilter = f },
                            label = { Text(if (isHindi) f.labelHi else f.labelEn, style = MaterialTheme.typography.labelSmall) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = TelemetryCyanBg,
                                selectedLabelColor = TelemetryCyan,
                                containerColor = CarbonSurface
                            ),
                            modifier = Modifier.testTag("breakout_filter_${f.name}")
                        )
                    }
                }
            }

            if (filteredBreakouts.isEmpty()) {
                item { EmptyTerminalHint("No stocks currently match this breakout/breakdown filter.") }
            } else {
                items(filteredBreakouts, key = { it.quote.symbol }) { item ->
                    BreakoutItemCard(item, isHindi, onClick = { onOpenStockAnalysis(item.quote.symbol) })
                }
            }
        } else {
            item {
                SectionHeader(
                    title = "Position Size, Stop Loss & Targets",
                    subtitle = "Enter trading capital, risk %, and optional NSE symbol to auto-anchor live volatility/VWAP"
                )
                Spacer(Modifier.height(8.dp))
                Card(
                    colors = CardDefaults.cardColors(containerColor = CarbonSurface),
                    border = BorderStroke(1.dp, HairlineBorder),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = calcIsLong,
                                onClick = { calcIsLong = true },
                                label = { Text("LONG (BUY)") },
                                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = BullishEmeraldBg, selectedLabelColor = BullishEmerald)
                            )
                            FilterChip(
                                selected = !calcIsLong,
                                onClick = { calcIsLong = false },
                                label = { Text("SHORT (SELL)") },
                                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = BearishCrimsonBg, selectedLabelColor = BearishCrimson)
                            )
                        }
                        OutlinedTextField(
                            value = calcSymbol,
                            onValueChange = { calcSymbol = it.uppercase() },
                            label = { Text("NSE Symbol (e.g. RELIANCE, HDFCBANK, TCS)") },
                            supportingText = {
                                Text(
                                    matchedStock?.let { "Live LTP ₹${formatInrPrice(it.price)} • VWAP ₹${formatInrPrice(it.technicals.vwap)} • Day L/H ${formatInrPrice(it.dayLow)}/${formatInrPrice(it.dayHigh)}" }
                                        ?: "Optional — enter any price below for custom trade"
                                )
                            },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("sl_calc_symbol_input")
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = capitalStr,
                                onValueChange = { capitalStr = it },
                                label = { Text("Trading Capital (₹)") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.weight(1f).testTag("sl_calc_capital_input")
                            )
                            OutlinedTextField(
                                value = riskPctStr,
                                onValueChange = { riskPctStr = it },
                                label = { Text("Max Risk (%)") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.weight(0.75f).testTag("sl_calc_risk_input")
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = entryStr,
                                onValueChange = { entryStr = it },
                                label = { Text("Entry ₹ (${formatInrPrice(matchedStock?.price ?: 1000.0)})") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.weight(1f).testTag("sl_calc_entry_input")
                            )
                            OutlinedTextField(
                                value = customSlStr,
                                onValueChange = { customSlStr = it },
                                label = { Text("Custom SL ₹ (Auto if blank)") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.weight(1f).testTag("sl_calc_sl_input")
                            )
                        }
                    }
                }
            }

            if (calcResult != null) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = CarbonSurface),
                        border = BorderStroke(1.2.dp, TelemetryCyan.copy(alpha = 0.6f)),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(
                                text = "${calcResult.symbolLabel} • ${if (calcResult.isLong) "LONG" else "SHORT"} Risk Plan",
                                style = MaterialTheme.typography.titleMedium,
                                color = TelemetryCyan,
                                fontWeight = FontWeight.Bold
                            )
                            Surface(color = SlateCard, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    CalcStat("Entry", "₹${formatInrPrice(calcResult.entryPrice)}", TelemetryCyan)
                                    CalcStat("Stop Loss", "₹${formatInrPrice(calcResult.stopLoss)}", BearishCrimson)
                                    CalcStat("Target 1", "₹${formatInrPrice(calcResult.target1)}", BullishEmerald)
                                    CalcStat("Target 2", "₹${formatInrPrice(calcResult.target2)}", BullishEmerald)
                                }
                            }
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                CalcStat("Position Qty", "${calcResult.positionQuantity} shares", SaffronAmber)
                                CalcStat("Max Risk ₹", "₹${formatInrPrice(calcResult.riskAmountInr)}", BearishCrimson)
                                CalcStat("Reward T1 / T2", "₹${formatInrPrice(calcResult.potentialReward1Inr)} / ₹${formatInrPrice(calcResult.potentialReward2Inr)}", BullishEmerald)
                            }
                            Text(
                                text = "Risk/Reward: ${calcResult.riskReward1Text} (T1) & ${calcResult.riskReward2Text} (T2) • Capital Used: ₹${formatInrPrice(calcResult.capitalRequiredInr)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = TelemetryCyan
                            )
                            Text(
                                text = calcResult.technicalBasisNote,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BreakoutItemCard(
    item: BreakoutScannerItem,
    isHindi: Boolean,
    onClick: () -> Unit
) {
    val accent = when (item.direction) {
        FactorImpact.POSITIVE -> BullishEmerald
        FactorImpact.NEGATIVE -> BearishCrimson
        FactorImpact.NEUTRAL -> SaffronAmber
    }
    Card(
        colors = CardDefaults.cardColors(containerColor = CarbonSurface),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.45f)),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(item.quote.shortSymbol, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        DataStatusBadge(item.quote.dataStatus, isHindi)
                    }
                    Text(
                        text = "${item.quote.name} • ${item.quote.primarySector.shortName}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text("₹${formatInrPrice(item.quote.price)}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(formatSignedPct(item.quote.changePercent), style = MaterialTheme.typography.labelMedium, color = accent, fontWeight = FontWeight.Bold)
                }
            }
            Text(
                text = item.triggers.joinToString(" • "),
                style = MaterialTheme.typography.labelSmall,
                color = TelemetryCyan
            )
            Text(
                text = "Vol ${formatCompactVolume(item.quote.volume)} • RVOL ${item.quote.technicals.relativeVolume?.let { String.format(Locale.US, "%.2fx", it) } ?: "—"} • RSI ${item.quote.technicals.rsi14?.let { String.format(Locale.US, "%.1f", it) } ?: "—"} • Tap for AI Analysis →",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun CalcStat(label: String, value: String, color: androidx.compose.ui.graphics.Color) {
    Column {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.labelMedium, color = color, fontWeight = FontWeight.Bold)
    }
}
