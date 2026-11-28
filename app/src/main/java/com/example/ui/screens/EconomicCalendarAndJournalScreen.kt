package com.example.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.domain.model.AppLanguage
import com.example.domain.model.EconomicCalendarEvent
import com.example.domain.model.EconomicImpactLevel
import com.example.domain.model.JournalTradeSide
import com.example.domain.model.SmartAlertItem
import com.example.domain.model.SmartAlertRuleType
import com.example.domain.model.TradingJournalAnalytics
import com.example.domain.model.TradingJournalItem
import com.example.ui.components.DataStatusBadge
import com.example.ui.components.SectionHeader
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
import com.example.util.BreakingNewsNotifier
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Combined Screen for:
 * - MODULE 16: Economic Calendar & News Impact AI (RBI, Fed, CPI, GDP, Jobs, Govt, Earnings in IST)
 * - MODULE 17: AI Trading Journal (Manual trade logging, Win Rate, Avg P/L, R:R, Max Drawdown, Strategy stats & Mistake Detector)
 * - MODULE 18: Smart Price & Market Alerts (Indices & Stocks, Technical & OI rules, Android Push Notifications + Duplicate guard)
 */
@Composable
fun EconomicCalendarAndJournalScreen(
    state: TerminalUiState,
    journalEntries: List<TradingJournalItem>,
    journalAnalytics: TradingJournalAnalytics,
    smartAlerts: List<SmartAlertItem>,
    initialTab: Int = 0, // 0 = Economic Calendar, 1 = Trading Journal, 2 = Smart Alerts
    onBack: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onAddJournalTrade: (instrument: String, side: String, entry: Double, exit: Double, sl: Double, target: Double, qty: Int, date: String, strategy: String, reason: String) -> Unit,
    onDeleteJournalTrade: (Long) -> Unit,
    onAddSmartAlert: (instrument: String, ruleType: SmartAlertRuleType, threshold: Double?) -> Unit,
    onToggleSmartAlert: (Long, Boolean) -> Unit,
    onDeleteSmartAlert: (Long) -> Unit
) {
    val context = LocalContext.current
    val isHindi = state.language == AppLanguage.HI
    var activeTab by remember(initialTab) { mutableIntStateOf(initialTab) }

    // Journal form state
    var jInstrument by remember { mutableStateOf("NIFTY 50") }
    var jSide by remember { mutableStateOf(JournalTradeSide.BUY_CE) }
    var jEntry by remember { mutableStateOf("") }
    var jExit by remember { mutableStateOf("") }
    var jSl by remember { mutableStateOf("") }
    var jTarget by remember { mutableStateOf("") }
    var jQty by remember { mutableStateOf("50") }
    var jStrategy by remember { mutableStateOf("EMA + VWAP Breakout") }
    var jReason by remember { mutableStateOf("") }
    var jDate by remember { mutableStateOf(SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())) }

    // Smart Alert form state
    var aInstrument by remember { mutableStateOf("NIFTY 50") }
    var aRuleType by remember { mutableStateOf(SmartAlertRuleType.PRICE_ABOVE) }
    var aThreshold by remember { mutableStateOf("") }

    val notifLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { /* Permission result handled cleanly */ }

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
                    modifier = Modifier.size(48.dp).testTag("cal_journal_back_btn")
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = TelemetryCyan)
                }
                Column {
                    Text(
                        text = when (activeTab) {
                            0 -> "Economic Calendar & Impact AI"
                            1 -> "AI Trading Journal"
                            else -> "Smart Price & Market Alerts"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "GLOBALMARKET IQ • Think • Analyse • Trade Smart",
                        style = MaterialTheme.typography.labelSmall,
                        color = SaffronAmber
                    )
                }
            }
        }

        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    FilterChip(
                        selected = activeTab == 0,
                        onClick = { activeTab = 0 },
                        label = { Text("Calendar (${state.economicCalendar.size})") },
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = TelemetryCyanBg, selectedLabelColor = TelemetryCyan),
                        modifier = Modifier.testTag("subtab_econ_calendar")
                    )
                }
                item {
                    FilterChip(
                        selected = activeTab == 1,
                        onClick = { activeTab = 1 },
                        label = { Text("Journal (${journalEntries.size})") },
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = TelemetryCyanBg, selectedLabelColor = TelemetryCyan),
                        modifier = Modifier.testTag("subtab_trading_journal")
                    )
                }
                item {
                    FilterChip(
                        selected = activeTab == 2,
                        onClick = { activeTab = 2 },
                        label = { Text("Smart Alerts (${smartAlerts.size})") },
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = TelemetryCyanBg, selectedLabelColor = TelemetryCyan),
                        modifier = Modifier.testTag("subtab_smart_alerts")
                    )
                }
            }
        }

        when (activeTab) {
            0 -> {
                item {
                    SectionHeader(
                        title = "India & US Macro Catalysts (IST)",
                        subtitle = "RBI, Federal Reserve, CPI, GDP, Employment, Govt Policy & Earnings linked to official feeds"
                    )
                }
                items(state.economicCalendar, key = { it.id }) { ev ->
                    EconomicEventCard(ev, isHindi, onOpenUrl)
                }
            }

            1 -> {
                // Analytics summary
                item {
                    JournalAnalyticsSummaryCard(journalAnalytics)
                }

                // Log new trade form
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = CarbonSurface),
                        border = BorderStroke(1.dp, HairlineBorder),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Log Executed Trade", style = MaterialTheme.typography.titleSmall, color = TelemetryCyan, fontWeight = FontWeight.Bold)
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(JournalTradeSide.entries) { s ->
                                    FilterChip(
                                        selected = jSide == s,
                                        onClick = { jSide = s },
                                        label = { Text(s.label, style = MaterialTheme.typography.labelSmall) }
                                    )
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = jInstrument,
                                    onValueChange = { jInstrument = it.uppercase() },
                                    label = { Text("Instrument") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f).testTag("journal_instrument_input")
                                )
                                OutlinedTextField(
                                    value = jQty,
                                    onValueChange = { jQty = it },
                                    label = { Text("Qty") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    singleLine = true,
                                    modifier = Modifier.weight(0.6f).testTag("journal_qty_input")
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = jEntry,
                                    onValueChange = { jEntry = it },
                                    label = { Text("Entry ₹") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    singleLine = true,
                                    modifier = Modifier.weight(1f).testTag("journal_entry_input")
                                )
                                OutlinedTextField(
                                    value = jExit,
                                    onValueChange = { jExit = it },
                                    label = { Text("Exit ₹") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    singleLine = true,
                                    modifier = Modifier.weight(1f).testTag("journal_exit_input")
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = jSl,
                                    onValueChange = { jSl = it },
                                    label = { Text("Stop Loss ₹") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = jTarget,
                                    onValueChange = { jTarget = it },
                                    label = { Text("Target ₹") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = jStrategy,
                                    onValueChange = { jStrategy = it },
                                    label = { Text("Strategy") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = jDate,
                                    onValueChange = { jDate = it },
                                    label = { Text("Date") },
                                    singleLine = true,
                                    modifier = Modifier.weight(0.75f)
                                )
                            }
                            OutlinedTextField(
                                value = jReason,
                                onValueChange = { jReason = it },
                                label = { Text("Trade Reason / Setup Notes") },
                                maxLines = 2,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Button(
                                onClick = {
                                    onAddJournalTrade(
                                        jInstrument,
                                        jSide.label,
                                        jEntry.toDoubleOrNull() ?: 0.0,
                                        jExit.toDoubleOrNull() ?: 0.0,
                                        jSl.toDoubleOrNull() ?: 0.0,
                                        jTarget.toDoubleOrNull() ?: 0.0,
                                        jQty.toIntOrNull() ?: 0,
                                        jDate,
                                        jStrategy,
                                        jReason
                                    )
                                    jEntry = ""
                                    jExit = ""
                                    jReason = ""
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = TelemetryCyan, contentColor = ObsidianCanvas),
                                modifier = Modifier.fillMaxWidth().height(48.dp).testTag("save_journal_trade_btn")
                            ) {
                                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Save Trade to Journal", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }

                // Logged trades list
                if (journalEntries.isEmpty()) {
                    item { EmptyTerminalHint("No trades logged yet. Record your executed trades above to track Win Rate, Max Drawdown & AI mistake insights.") }
                } else {
                    items(journalEntries, key = { it.id }) { trade ->
                        val pnlColor = if (trade.profitLossInr >= 0) BullishEmerald else BearishCrimson
                        Card(
                            colors = CardDefaults.cardColors(containerColor = CarbonSurface),
                            border = BorderStroke(1.dp, HairlineBorder),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("${trade.instrument} • ${trade.side} (${trade.quantity})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            text = String.format(Locale.US, "%+,.2f ₹", trade.profitLossInr),
                                            style = MaterialTheme.typography.titleSmall,
                                            color = pnlColor,
                                            fontWeight = FontWeight.Bold
                                        )
                                        IconButton(onClick = { onDeleteJournalTrade(trade.id) }, modifier = Modifier.size(36.dp)) {
                                            Icon(Icons.Default.Delete, contentDescription = "Delete trade", tint = BearishCrimson, modifier = Modifier.size(16.dp))
                                        }
                                    }
                                }
                                Text(
                                    text = "${trade.tradeDate} • Entry ₹${formatInrPrice(trade.entryPrice)} → Exit ₹${formatInrPrice(trade.exitPrice)} • SL ₹${formatInrPrice(trade.stopLoss)} • ${trade.strategy}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TelemetryCyan
                                )
                                if (trade.tradeReason.isNotBlank()) {
                                    Text(trade.tradeReason, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }

            else -> {
                // Module 18: Smart Price & Market Alerts
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = CarbonSurface),
                        border = BorderStroke(1.dp, HairlineBorder),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Create Smart Price / Technical / OI Alert", style = MaterialTheme.typography.titleSmall, color = SaffronAmber, fontWeight = FontWeight.Bold)
                            Text("Duplicate notifications are automatically suppressed for 30 minutes per rule.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            OutlinedTextField(
                                value = aInstrument,
                                onValueChange = { aInstrument = it.uppercase() },
                                label = { Text("Instrument (NIFTY 50, BANK NIFTY, SENSEX, RELIANCE)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth().testTag("alert_instrument_input")
                            )
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(SmartAlertRuleType.entries) { rule ->
                                    FilterChip(
                                        selected = aRuleType == rule,
                                        onClick = { aRuleType = rule },
                                        label = { Text(if (isHindi) rule.labelHi else rule.labelEn, style = MaterialTheme.typography.labelSmall) },
                                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = TelemetryCyanBg, selectedLabelColor = TelemetryCyan)
                                    )
                                }
                            }
                            if (aRuleType.needsThreshold) {
                                OutlinedTextField(
                                    value = aThreshold,
                                    onValueChange = { aThreshold = it },
                                    label = { Text("Threshold Value (${aRuleType.labelEn})") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth().testTag("alert_threshold_input")
                                )
                            }
                            Button(
                                onClick = {
                                    if (!BreakingNewsNotifier.hasPermission(context) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                        notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    }
                                    onAddSmartAlert(aInstrument, aRuleType, aThreshold.toDoubleOrNull())
                                    aThreshold = ""
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = SaffronAmber, contentColor = ObsidianCanvas),
                                modifier = Modifier.fillMaxWidth().height(48.dp).testTag("create_smart_alert_btn")
                            ) {
                                Icon(Icons.Default.NotificationsActive, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Activate Smart Alert", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }

                if (smartAlerts.isEmpty()) {
                    item { EmptyTerminalHint("No smart alerts configured yet. Add alerts for NIFTY, BANK NIFTY, SENSEX, or individual NSE stocks above.") }
                } else {
                    items(smartAlerts, key = { it.id }) { alert ->
                        Card(
                            colors = CardDefaults.cardColors(containerColor = CarbonSurface),
                            border = BorderStroke(1.dp, if (alert.isEnabled) TelemetryCyan.copy(alpha = 0.45f) else HairlineBorder),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "${alert.displayLabel} • ${alert.ruleType.labelEn}" + (alert.thresholdValue?.let { " ${formatInrPrice(it)}" } ?: ""),
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold
                                        )
                                        if (alert.lastTriggeredEpochMs > 0L) {
                                            Text(
                                                text = "Last triggered ${formatIstTimestamp(alert.lastTriggeredEpochMs)}: ${alert.lastTriggeredSummary}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = BullishEmerald
                                            )
                                        } else {
                                            Text("Armed • Monitoring live refreshes", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Switch(checked = alert.isEnabled, onCheckedChange = { onToggleSmartAlert(alert.id, it) })
                                        IconButton(onClick = { onDeleteSmartAlert(alert.id) }, modifier = Modifier.size(36.dp)) {
                                            Icon(Icons.Default.Delete, contentDescription = "Delete alert", tint = BearishCrimson, modifier = Modifier.size(16.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EconomicEventCard(ev: EconomicCalendarEvent, isHindi: Boolean, onOpenUrl: (String) -> Unit) {
    val (bg, accent) = when (ev.impactLevel) {
        EconomicImpactLevel.HIGH -> BearishCrimsonBg to BearishCrimson
        EconomicImpactLevel.MEDIUM -> SaffronAmberBg to SaffronAmber
        EconomicImpactLevel.LOW -> SlateCard to TelemetryCyan
    }
    Card(
        colors = CardDefaults.cardColors(containerColor = CarbonSurface),
        border = BorderStroke(1.dp, HairlineBorder),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(color = bg, shape = RoundedCornerShape(6.dp), border = BorderStroke(1.dp, accent.copy(alpha = 0.5f))) {
                    Text(
                        text = "${ev.category} • ${if (isHindi) ev.impactLevel.labelHi else ev.impactLevel.labelEn}",
                        style = MaterialTheme.typography.labelSmall,
                        color = accent,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                    )
                }
                DataStatusBadge(ev.dataStatus, isHindi)
            }
            Text(ev.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Text("IST Schedule / Update: ${ev.dateTimeIst}", style = MaterialTheme.typography.labelSmall, color = TelemetryCyan)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Prev: ${ev.previousValue}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("Actual: ${ev.actualValue}", style = MaterialTheme.typography.labelSmall, color = BullishEmerald)
            }
            if (ev.linkedHeadline != null) {
                Surface(color = SlateCard, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "Latest Official Release: ${ev.linkedHeadline}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(8.dp)
                    )
                }
            }
            Text("AI Impact: ${ev.aiInterpretation}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedButton(onClick = { onOpenUrl(ev.sourceUrl) }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) {
                Icon(Icons.Default.OpenInNew, contentDescription = null, modifier = Modifier.size(14.dp), tint = TelemetryCyan)
                Spacer(Modifier.width(6.dp))
                Text(ev.sourceName, style = MaterialTheme.typography.labelSmall, color = TelemetryCyan)
            }
        }
    }
}

@Composable
private fun JournalAnalyticsSummaryCard(stats: TradingJournalAnalytics) {
    Card(
        colors = CardDefaults.cardColors(containerColor = CarbonSurface),
        border = BorderStroke(1.dp, TelemetryCyan.copy(alpha = 0.5f)),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Trading Journal Performance & AI Mistake Audit", style = MaterialTheme.typography.titleSmall, color = TelemetryCyan, fontWeight = FontWeight.Bold)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                JournalStat("Trades", "${stats.totalTrades} (${stats.winningTrades}W/${stats.losingTrades}L)", MaterialTheme.colorScheme.onSurface)
                JournalStat("Win Rate", String.format(Locale.US, "%.1f%%", stats.winRatePct), if (stats.winRatePct >= 50.0) BullishEmerald else BearishCrimson)
                JournalStat("Net P/L", String.format(Locale.US, "%+,.0f ₹", stats.totalPnlInr), if (stats.totalPnlInr >= 0) BullishEmerald else BearishCrimson)
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                JournalStat("Avg Win", "₹${formatInrPrice(stats.averageProfitInr)}", BullishEmerald)
                JournalStat("Avg Loss", "₹${formatInrPrice(stats.averageLossInr)}", BearishCrimson)
                JournalStat("Max DD", "₹${formatInrPrice(stats.maxDrawdownInr)}", SaffronAmber)
                JournalStat("Avg R:R", stats.averageRiskReward?.let { String.format(Locale.US, "%.2f", it) } ?: "—", TelemetryCyan)
            }
            if (stats.strategyPerformance.isNotEmpty()) {
                Surface(color = SlateCard, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("Strategy-Wise Performance", style = MaterialTheme.typography.labelMedium, color = SaffronAmber, fontWeight = FontWeight.Bold)
                        stats.strategyPerformance.forEach { sp ->
                            Text(
                                text = "• ${sp.strategy}: ${sp.totalTrades} trades | Win ${String.format(Locale.US, "%.0f%%", sp.winRatePct)} | Net ₹${String.format(Locale.US, "%+,.0f", sp.netPnlInr)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (sp.netPnlInr >= 0) BullishEmerald else BearishCrimson
                            )
                        }
                    }
                }
            }
            if (stats.detectedMistakes.isNotEmpty()) {
                Surface(color = BearishCrimsonBg, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("AI Detected Patterns & Mistakes", style = MaterialTheme.typography.labelMedium, color = BearishCrimson, fontWeight = FontWeight.Bold)
                        stats.detectedMistakes.forEach { m ->
                            Text("• $m", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurface)
                        }
                    }
                }
            }
            stats.coachingRecommendations.forEach { c ->
                Text("AI Coach: $c", style = MaterialTheme.typography.labelSmall, color = TelemetryCyan)
            }
        }
    }
}

@Composable
private fun JournalStat(label: String, value: String, color: androidx.compose.ui.graphics.Color) {
    Column {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.labelMedium, color = color, fontWeight = FontWeight.Bold)
    }
}
