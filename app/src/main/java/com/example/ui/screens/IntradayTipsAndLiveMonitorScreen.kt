package com.example.ui.screens

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.domain.engine.MarketSessionEngine
import com.example.domain.model.AppLanguage
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.FactorImpact
import com.example.domain.model.IntradayTipAction
import com.example.domain.model.IntradayTipSignal
import com.example.domain.model.LiveMonitoredTrade
import com.example.domain.model.LiveTradeHistoryAnalytics
import com.example.domain.model.LiveTradeStatus
import com.example.ui.components.DataStatusBadge
import com.example.ui.components.SectionHeader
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
 * Dedicated 2-Tab Module:
 * - Tab 0: Advanced Intraday Tips Monitoring (NIFTY 50, SENSEX; BANK NIFTY, FINNIFTY, MIDCAP NIFTY only when FeatureFlags.bankNiftyOptionsEnabled is on + Liquid F&O Stocks)
 * - Tab 1: Live Trade Monitoring (Active P/L, Dynamic Trailing SL, Target 1/2/3 Progress, Real Alerts & History Analytics)
 * Strictly informational & analytical — NEVER places automated broker orders.
 */
@Composable
fun IntradayTipsAndLiveMonitorScreen(
    state: TerminalUiState,
    liveTrades: List<LiveMonitoredTrade>,
    analytics: LiveTradeHistoryAnalytics,
    initialTab: Int = 0,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onOpenStockAnalysis: (String) -> Unit,
    onTrackTipLive: (IntradayTipSignal) -> Unit,
    onCloseLiveTrade: (LiveMonitoredTrade) -> Unit,
    onDeleteLiveTrade: (Long) -> Unit,
    onRefreshActiveTrades: () -> Unit = {},
    onSelectTimeframe: (ChartTimeframe) -> Unit = {},
    onToggleAlerts: (Boolean) -> Unit = {},
    onEnsureTipsChartsLoaded: () -> Unit = {},
    onOpenTipChart: (IntradayTipSignal) -> Unit = { onOpenStockAnalysis(it.symbol) }
) {
    BackHandler(onBack = onBack)
    val isHindi = state.language == AppLanguage.HI
    var activeTab by remember(initialTab) { mutableIntStateOf(initialTab) }
    var tipFilter by remember { mutableIntStateOf(0) } // 0=All, 1=Actionable, 2=Indices, 3=F&O Stocks

    LaunchedEffect(Unit) {
        onEnsureTipsChartsLoaded()
    }

    val filteredTips = remember(state.intradayTips, tipFilter) {
        when (tipFilter) {
            1 -> state.intradayTips.filter {
                it.action == IntradayTipAction.BULLISH_INDEX_BIAS ||
                    it.action == IntradayTipAction.BEARISH_INDEX_BIAS ||
                    it.action == IntradayTipAction.BUY_CE ||
                    it.action == IntradayTipAction.BUY_PE ||
                    it.action == IntradayTipAction.BUY_STOCK ||
                    it.action == IntradayTipAction.SELL_STOCK
            }
            2 -> state.intradayTips.filter { it.isIndex }
            3 -> state.intradayTips.filter { !it.isIndex }
            else -> state.intradayTips
        }
    }

    val activeTrades = remember(liveTrades) { liveTrades.filter { it.isActive } }
    val historyTrades = remember(liveTrades) { liveTrades.filter { !it.isActive } }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianCanvas)
            .testTag("intraday_tips_monitor_screen")
    ) {
        // Top Header
        Surface(
            color = CarbonSurface,
            border = BorderStroke(1.dp, HairlineBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.size(48.dp).testTag("tips_back_btn")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = TelemetryCyan)
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (isHindi) "इंट्राडे टिप्स और लाइव ट्रेड मॉनिटर" else "Intraday Tips & Live Trade Monitor",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Multi-Indicator Confirmation • Informational Only (No Auto-Orders)",
                            style = MaterialTheme.typography.labelSmall,
                            color = SaffronAmber
                        )
                    }
                    IconButton(
                        onClick = onRefresh,
                        modifier = Modifier.size(48.dp).testTag("tips_refresh_btn")
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh signals", tint = TelemetryCyan)
                    }
                }

                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = activeTab == 0,
                        onClick = { activeTab = 0 },
                        label = {
                            Text(
                                "Intraday Bias (${state.intradayTips.count { it.action == IntradayTipAction.BULLISH_INDEX_BIAS || it.action == IntradayTipAction.BEARISH_INDEX_BIAS || it.action == IntradayTipAction.BUY_CE || it.action == IntradayTipAction.BUY_PE || it.action == IntradayTipAction.BUY_STOCK || it.action == IntradayTipAction.SELL_STOCK }}/${state.intradayTips.size})",
                                style = MaterialTheme.typography.labelMedium
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = TelemetryCyanBg,
                            selectedLabelColor = TelemetryCyan
                        ),
                        modifier = Modifier.testTag("tips_tab_signals")
                    )
                    FilterChip(
                        selected = activeTab == 1,
                        onClick = { activeTab = 1 },
                        label = {
                            Text(
                                "Live Monitor (${activeTrades.size} Active)",
                                style = MaterialTheme.typography.labelMedium
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = BullishEmeraldBg,
                            selectedLabelColor = BullishEmerald
                        ),
                        modifier = Modifier.testTag("tips_tab_live_monitor")
                    )
                }
            }
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .testTag("tips_lazy_column"),
            contentPadding = PaddingValues(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (activeTab == 0) {
                item {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val tfOptions = listOf(
                            ChartTimeframe.M1,
                            ChartTimeframe.M3,
                            ChartTimeframe.M5,
                            ChartTimeframe.M15
                        )
                        items(tfOptions, key = { it.id }) { tf ->
                            FilterChip(
                                selected = state.selectedTipsTimeframe == tf,
                                onClick = { onSelectTimeframe(tf) },
                                label = { Text("TF: ${tf.label}", style = MaterialTheme.typography.labelSmall) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = TelemetryCyanBg,
                                    selectedLabelColor = TelemetryCyan
                                ),
                                modifier = Modifier.testTag("tips_tf_${tf.id}")
                            )
                        }
                        item(key = "alerts_toggle") {
                            FilterChip(
                                selected = state.intradaySignalAlertsEnabled,
                                onClick = { onToggleAlerts(!state.intradaySignalAlertsEnabled) },
                                label = {
                                    Text(
                                        if (state.intradaySignalAlertsEnabled) "Alerts: ON" else "Alerts: OFF",
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = BullishEmeraldBg,
                                    selectedLabelColor = BullishEmerald
                                ),
                                modifier = Modifier.testTag("tips_alerts_toggle")
                            )
                        }
                    }
                    if (state.isLoadingTipsCharts) {
                        Spacer(Modifier.height(4.dp))
                        LinearProgressIndicator(
                            color = TelemetryCyan,
                            trackColor = CarbonSurface,
                            modifier = Modifier.fillMaxWidth().height(3.dp)
                        )
                    }
                }

                item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("All Signals", "Actionable BUY/SELL", "5 Indices", "Liquid F&O Stocks").forEachIndexed { idx, label ->
                            item(key = "tip_filter_$idx") {
                                FilterChip(
                                    selected = tipFilter == idx,
                                    onClick = { tipFilter = idx },
                                    label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = SaffronAmberBg,
                                        selectedLabelColor = SaffronAmber
                                    )
                                )
                            }
                        }
                    }
                }

                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = SlateCard),
                        border = BorderStroke(1.dp, TelemetryCyan.copy(alpha = 0.45f)),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = "Chart-Based Confirmation Guard (${state.selectedTipsTimeframe.label}) • ${state.marketSession.badgeLabelEn}",
                                style = MaterialTheme.typography.labelMedium,
                                color = TelemetryCyan,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Scans NIFTY 50, SENSEX & NSE F&O stocks on 1m/3m/5m/15m OHLCV candles using EMA 9/21/50/200, VWAP, RSI 14, MACD, ATR, RVOL, S/R, Candle Patterns & Breakout/Retest/Trap detection. Delayed/stale feeds never issue live BUY/SELL.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                if (filteredTips.isEmpty()) {
                    item {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = CarbonSurface),
                            border = BorderStroke(1.dp, HairlineBorder),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = if (tipFilter == 1) {
                                    "No confirmed BUY/SELL setups right now — market is either sideways or indicators are conflicted. WAIT discipline protects capital."
                                } else {
                                    "Syncing live market data for Intraday Tips..."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(14.dp)
                            )
                        }
                    }
                }

                items(filteredTips, key = { it.id }) { tip ->
                    IntradayTipCard(
                        tip = tip,
                        isHindi = isHindi,
                        onOpenStock = { onOpenTipChart(tip) },
                        onTrackLive = {
                            onTrackTipLive(tip)
                            activeTab = 1
                        }
                    )
                }
            } else {
                // TAB 1: LIVE TRADE MONITORING & HISTORY
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = SaffronAmberBg),
                        border = BorderStroke(1.dp, SaffronAmber.copy(alpha = 0.6f)),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "INFORMATIONAL & ANALYTICAL MONITOR ONLY: Tracks real-time P/L, dynamic Trailing Stop Loss, Targets 1–3, and technical reversal alerts locally. Never places broker orders automatically.",
                            style = MaterialTheme.typography.labelSmall,
                            color = SaffronAmber,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                // Phase 2: Dedicated 20s Active Trade Fast-Refresh Telemetry Strip (Never labels delayed/closed as LIVE)
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = SlateCard),
                        border = BorderStroke(1.dp, TelemetryCyan.copy(alpha = 0.45f)),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("active_trade_poll_status_card")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = "Active Trade Fast Poll (20s during market hours)",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = TelemetryCyan,
                                        fontWeight = FontWeight.Bold
                                    )
                                    DataStatusBadge(state.activeTradeFeedStatus, isHindi)
                                }
                                val syncText = if (state.lastActiveTradeSyncEpochMs > 0L) {
                                    "Last trade check: ${MarketSessionEngine.formatIstDateTime(state.lastActiveTradeSyncEpochMs)}"
                                } else {
                                    "Awaiting active trades • Full-market sync stays separate (5m)"
                                }
                                Text(
                                    text = "$syncText${if (state.activeTradeFeedSource.isNotBlank()) " • ${state.activeTradeFeedSource}" else ""}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(
                                onClick = onRefreshActiveTrades,
                                modifier = Modifier
                                    .size(44.dp)
                                    .testTag("active_trade_fast_refresh_btn")
                            ) {
                                Icon(
                                    Icons.Default.Refresh,
                                    contentDescription = "Refresh active trades now",
                                    tint = TelemetryCyan
                                )
                            }
                        }
                    }
                }

                // Performance Analytics Header
                item {
                    LiveMonitorAnalyticsCard(analytics = analytics)
                }

                // Recent Real-Time Trade Alerts Feed
                if (state.liveTradeAlerts.isNotEmpty()) {
                    item {
                        SectionHeader(
                            title = "Real-Time Trade Alerts",
                            subtitle = "Triggered automatically on Target, Stop Loss, EMA flip, VWAP break, Volume spike, or OI shift"
                        )
                    }
                    items(state.liveTradeAlerts.take(5)) { ev ->
                        val accent = when (ev.severity) {
                            FactorImpact.POSITIVE -> BullishEmerald
                            FactorImpact.NEGATIVE -> BearishCrimson
                            FactorImpact.NEUTRAL -> SaffronAmber
                        }
                        Card(
                            colors = CardDefaults.cardColors(containerColor = CarbonSurface),
                            border = BorderStroke(1.dp, accent.copy(alpha = 0.55f)),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.NotificationsActive, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Column {
                                    Text(ev.title, style = MaterialTheme.typography.labelMedium, color = accent, fontWeight = FontWeight.Bold)
                                    Text(ev.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                                    Text(
                                        MarketSessionEngine.formatIstDateTime(ev.timestampEpochMs),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }

                // Active Monitored Trades
                item {
                    SectionHeader(
                        title = "Active Monitored Trades (${activeTrades.size})",
                        subtitle = "Auto-updates P/L, Trailing SL, and Exit alerts on every live refresh"
                    )
                }
                if (activeTrades.isEmpty()) {
                    item {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = CarbonSurface),
                            border = BorderStroke(1.dp, HairlineBorder),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "No active monitored trades. Switch to the Intraday Tips tab and tap 'Track Live' on any confirmed BUY/SELL signal.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(14.dp)
                            )
                        }
                    }
                } else {
                    items(activeTrades, key = { it.id }) { trade ->
                        ActiveLiveTradeCard(
                            trade = trade,
                            onOpenStock = { onOpenStockAnalysis(trade.symbol) },
                            onClose = { onCloseLiveTrade(trade) }
                        )
                    }
                }

                // Completed Trade History
                if (historyTrades.isNotEmpty()) {
                    item {
                        Spacer(Modifier.height(6.dp))
                        SectionHeader(
                            title = "Trade History (${historyTrades.size} Completed)",
                            subtitle = "Persisted locally across sessions for disciplined review"
                        )
                    }
                    items(historyTrades, key = { it.id }) { trade ->
                        CompletedLiveTradeRow(
                            trade = trade,
                            onOpenStock = { onOpenStockAnalysis(trade.symbol) },
                            onDelete = { onDeleteLiveTrade(trade.id) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun IntradayTipCard(
    tip: IntradayTipSignal,
    isHindi: Boolean,
    onOpenStock: () -> Unit,
    onTrackLive: () -> Unit
) {
    val isActionable = tip.action == IntradayTipAction.BUY_CE || tip.action == IntradayTipAction.BUY_PE || tip.action == IntradayTipAction.BUY_STOCK || tip.action == IntradayTipAction.SELL_STOCK
    val isDirectionalCommentary = tip.action == IntradayTipAction.BULLISH_INDEX_BIAS || tip.action == IntradayTipAction.BEARISH_INDEX_BIAS
    val (badgeBg, badgeFg) = when (tip.action) {
        IntradayTipAction.BUY_CE, IntradayTipAction.BUY_STOCK, IntradayTipAction.BULLISH_INDEX_BIAS -> BullishEmeraldBg to BullishEmerald
        IntradayTipAction.BUY_PE, IntradayTipAction.SELL_STOCK, IntradayTipAction.BEARISH_INDEX_BIAS -> BearishCrimsonBg to BearishCrimson
        IntradayTipAction.WAIT -> SaffronAmberBg to SaffronAmber
        IntradayTipAction.NO_TRADE -> CarbonSurface to MaterialTheme.colorScheme.onSurfaceVariant
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = SlateCard),
        border = BorderStroke(1.dp, if (isActionable) badgeFg.copy(alpha = 0.65f) else HairlineBorder),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("intraday_tip_card_${tip.symbol}")
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // 1. Name & Action Badge
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clickable(onClick = onOpenStock)
                ) {
                    Text(
                        text = "${tip.displayName} →",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "CMP ₹${fmt2(tip.currentPrice)} • ${tip.source}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    DataStatusBadge(tip.dataStatus, isHindi)
                    Surface(
                        color = badgeBg,
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, badgeFg)
                    ) {
                        Text(
                            text = if (isHindi) tip.action.labelHi else tip.action.labelEn,
                            style = MaterialTheme.typography.labelMedium,
                            color = badgeFg,
                            fontWeight = FontWeight.ExtraBold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            // Setup Type and Timeframe Pill
            Surface(
                color = CarbonSurface,
                shape = RoundedCornerShape(6.dp),
                border = BorderStroke(1.dp, HairlineBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp).fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Setup: ${tip.setupType}",
                        style = MaterialTheme.typography.labelSmall,
                        color = TelemetryCyan,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Timeframe ${tip.timeframe}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Verified Options Contract Info is hidden on index-directional commentary tips (Option b)
            if (!isDirectionalCommentary && tip.recommendedStrike != null && tip.optionPremium != null) {
                Surface(
                    color = ObsidianCanvas,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, TelemetryCyan.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp).fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Options: ${tip.recommendedStrike.toInt()} ${tip.optionType ?: ""} (${tip.optionExpiry ?: "Near Expiry"})",
                            style = MaterialTheme.typography.labelSmall,
                            color = TelemetryCyan,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Premium ₹${fmt2(tip.optionPremium)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = BullishEmerald,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            // Signal Strength Progress Bar (7)
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(
                        text = "Strength: ${tip.strengthScore}/100 (${tip.strengthTier.labelEn})",
                        style = MaterialTheme.typography.labelSmall,
                        color = badgeFg,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "R:R ${tip.riskRewardRatio}",
                        style = MaterialTheme.typography.labelSmall,
                        color = TelemetryCyan,
                        fontWeight = FontWeight.Bold
                    )
                }
                LinearProgressIndicator(
                    progress = { (tip.strengthScore / 100f).coerceIn(0f, 1f) },
                    color = badgeFg,
                    trackColor = ObsidianCanvas,
                    modifier = Modifier.fillMaxWidth().height(5.dp)
                )
            }

            // 3, 4, 5: Entry Zone, Stop Loss, Target 1 / 2 / 3
            if (isActionable && tip.entryZoneLow != null && tip.stopLoss != null) {
                Surface(
                    color = ObsidianCanvas,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, HairlineBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(9.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            LevelCol("Entry Zone", "₹${fmt2(tip.entryZoneLow)}–${fmt2(tip.entryZoneHigh ?: tip.entryZoneLow)}", TelemetryCyan)
                            LevelCol("Stop Loss", "₹${fmt2(tip.stopLoss)}", BearishCrimson)
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            LevelCol("Target 1", tip.target1?.let { "₹${fmt2(it)}" } ?: "—", BullishEmerald)
                            LevelCol("Target 2", tip.target2?.let { "₹${fmt2(it)}" } ?: "—", BullishEmerald)
                            LevelCol("Target 3", tip.target3?.let { "₹${fmt2(it)}" } ?: "—", BullishEmerald)
                        }
                    }
                }
            }

            // Indicator & chart structure details
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                if (tip.trendSummary.isNotBlank()) {
                    Text("Trend: ${tip.trendSummary}", style = MaterialTheme.typography.labelSmall, color = TelemetryCyan, fontWeight = FontWeight.SemiBold)
                }
                if (tip.indicatorSnapshotSummary.isNotBlank()) {
                    Text(tip.indicatorSnapshotSummary, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurface)
                }
                if (tip.supportResistanceSummary.isNotBlank()) {
                    Text(tip.supportResistanceSummary, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (tip.candlePatternSummary.isNotBlank()) {
                    Text("Price Action: ${tip.candlePatternSummary}", style = MaterialTheme.typography.labelSmall, color = SaffronAmber)
                }
                Text("Supertrend: ${tip.supertrendSummary}  •  ORB: ${tip.orbSummary}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("${tip.pdhPdlSummary}  •  ${tip.oiPcrSummary}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            if (tip.isDataDelayedOrStale) {
                Surface(
                    color = SaffronAmberBg,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, SaffronAmber.copy(alpha = 0.6f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Safety Hold (${tip.dataStatus.labelEn}): Delayed, EOD, or stale feed — live BUY/SELL signals suppressed.",
                        style = MaterialTheme.typography.labelSmall,
                        color = SaffronAmber,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                    )
                }
            }

            // 8. Confirmation Indicators
            if (tip.confirmationIndicators.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Supporting Indicators (${tip.confirmationIndicators.size}):", style = MaterialTheme.typography.labelSmall, color = BullishEmerald, fontWeight = FontWeight.Bold)
                    tip.confirmationIndicators.forEach { c ->
                        Text("✓ $c", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                    }
                }
            }

            if (tip.conflictingIndicators.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Conflicts / Guards:", style = MaterialTheme.typography.labelSmall, color = SaffronAmber, fontWeight = FontWeight.Bold)
                    tip.conflictingIndicators.take(3).forEach { c ->
                        Text("• $c", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }

            // 9 & 10. Entry Confirmation, Invalidation, Timestamp & Validity
            if (tip.entryConfirmationCondition.isNotBlank()) {
                Text(
                    text = "Entry Trigger: ${tip.entryConfirmationCondition}",
                    style = MaterialTheme.typography.labelSmall,
                    color = TelemetryCyan
                )
            }
            Text(
                text = "Validity: ${tip.validityNote}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            tip.cancellationConditions.take(2).forEach { cond ->
                Text("✕ Invalidation: $cond", style = MaterialTheme.typography.labelSmall, color = BearishCrimson)
            }
            Text(
                text = "Generated: ${MarketSessionEngine.formatIstDateTime(tip.signalTimestampEpochMs)} • Data: ${MarketSessionEngine.formatIstDateTime(tip.dataTimestampEpochMs)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            // Action Buttons
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onOpenStock,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("tip_open_chart_btn_${tip.symbol}")
                ) {
                    Text("Chart & Options", style = MaterialTheme.typography.labelSmall)
                }
                if (isActionable) {
                    Button(
                        onClick = onTrackLive,
                        colors = ButtonDefaults.buttonColors(containerColor = BullishEmerald, contentColor = ObsidianCanvas),
                        modifier = Modifier.weight(1f).testTag("track_live_btn_${tip.symbol}")
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Track Live", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun LiveMonitorAnalyticsCard(analytics: LiveTradeHistoryAnalytics) {
    Card(
        colors = CardDefaults.cardColors(containerColor = CarbonSurface),
        border = BorderStroke(1.dp, HairlineBorder),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "Trade Monitor Performance Summary",
                style = MaterialTheme.typography.titleSmall,
                color = TelemetryCyan,
                fontWeight = FontWeight.Bold
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                LevelCol("Active", "${analytics.activeCount}", TelemetryCyan)
                LevelCol("Completed", "${analytics.completedCount}", MaterialTheme.colorScheme.onSurface)
                LevelCol("Win Rate", String.format(Locale.US, "%.1f%%", analytics.winRatePct), if (analytics.winRatePct >= 50.0) BullishEmerald else SaffronAmber)
                LevelCol("Avg R:R", analytics.averageRiskReward?.let { String.format(Locale.US, "%+.2fR", it) } ?: "—", TelemetryCyan)
                LevelCol("Max DD", String.format(Locale.US, "%.2f%%", analytics.maxDrawdownPct), BearishCrimson)
            }
        }
    }
}

@Composable
private fun ActiveLiveTradeCard(
    trade: LiveMonitoredTrade,
    onOpenStock: () -> Unit,
    onClose: () -> Unit
) {
    val pnlCol = if (trade.unrealizedPnlPoints >= 0.0) BullishEmerald else BearishCrimson
    val targetSpan = kotlin.math.abs(trade.target3 - trade.entryPrice).coerceAtLeast(0.01)
    val progress = (trade.unrealizedPnlPoints / targetSpan).toFloat().coerceIn(0f, 1f)

    Card(
        colors = CardDefaults.cardColors(containerColor = SlateCard),
        border = BorderStroke(1.dp, pnlCol.copy(alpha = 0.6f)),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth().testTag("active_live_trade_${trade.id}")
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).clickable(onClick = onOpenStock)) {
                    Text(
                        text = "${trade.displayName} • ${trade.action.labelEn}",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${trade.status.labelEn} • Strength ${trade.currentStrengthScore}/100 (Entry ${trade.entryStrengthScore})",
                        style = MaterialTheme.typography.labelSmall,
                        color = TelemetryCyan
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = "${String.format(Locale.US, "%+.2f", trade.unrealizedPnlPoints)} pts",
                        style = MaterialTheme.typography.titleSmall,
                        color = pnlCol,
                        fontWeight = FontWeight.ExtraBold
                    )
                    Text(
                        text = formatSignedPct(trade.unrealizedPnlPct),
                        style = MaterialTheme.typography.labelSmall,
                        color = pnlCol
                    )
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                LevelCol("Entry", "₹${fmt2(trade.entryPrice)}", MaterialTheme.colorScheme.onSurface)
                LevelCol("Live CMP", "₹${fmt2(trade.currentPrice)}", TelemetryCyan)
                LevelCol("Trailing SL", "₹${fmt2(trade.trailingStopLoss)}", BearishCrimson)
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                LevelCol("T1", "₹${fmt2(trade.target1)}", BullishEmerald)
                LevelCol("T2", "₹${fmt2(trade.target2)}", BullishEmerald)
                LevelCol("T3", "₹${fmt2(trade.target3)}", BullishEmerald)
            }

            LinearProgressIndicator(
                progress = { progress },
                color = pnlCol,
                trackColor = ObsidianCanvas,
                modifier = Modifier.fillMaxWidth().height(6.dp)
            )

            Text(
                text = trade.lastAlertMessage.ifBlank { trade.statusReason },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onOpenStock, modifier = Modifier.weight(1f)) {
                    Text("Inspect Chart", style = MaterialTheme.typography.labelSmall)
                }
                OutlinedButton(
                    onClick = onClose,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.Close, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Close Trade", style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

@Composable
private fun CompletedLiveTradeRow(
    trade: LiveMonitoredTrade,
    onOpenStock: () -> Unit,
    onDelete: () -> Unit
) {
    val pnlCol = if (trade.unrealizedPnlPct >= 0.0) BullishEmerald else BearishCrimson
    Card(
        colors = CardDefaults.cardColors(containerColor = CarbonSurface),
        border = BorderStroke(1.dp, HairlineBorder),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f).clickable(onClick = onOpenStock)) {
                Text(
                    text = "${trade.displayName} (${trade.action.labelEn}) • ${trade.status.labelEn}",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Entry ₹${fmt2(trade.entryPrice)} → Exit ₹${fmt2(trade.exitPrice ?: trade.currentPrice)} • ${trade.statusReason}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = formatSignedPct(trade.unrealizedPnlPct),
                    style = MaterialTheme.typography.labelLarge,
                    color = pnlCol,
                    fontWeight = FontWeight.Bold
                )
                IconButton(onClick = onDelete, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Default.Delete, contentDescription = "Delete history record", tint = BearishCrimson, modifier = Modifier.size(16.dp))
                }
            }
        }
    }
}

@Composable
private fun LevelCol(label: String, value: String, color: androidx.compose.ui.graphics.Color) {
    Column {
        Text(text = label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(text = value, style = MaterialTheme.typography.labelMedium, color = color, fontWeight = FontWeight.Bold)
    }
}

private fun fmt2(v: Double): String = String.format(Locale.US, "%,.2f", v)
