package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.remote.upstox.UpstoxConnectionState
import com.example.data.remote.upstox.CandleSeriesStatus
import com.example.data.remote.upstox.UpstoxSubscriptionPriority
import com.example.domain.model.DataStatus
import com.example.ui.components.formatIstTimestamp
import com.example.ui.viewmodel.TerminalUiState
import com.example.ui.theme.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LiveDiagnosticsScreen(
    state: TerminalUiState,
    onBack: () -> Unit,
    onReconnectUpstox: () -> Unit,
    onExportReport: () -> String
) {
    val context = LocalContext.current
    val connState = state.upstoxConnectionState
    val connAccent = when (connState) {
        UpstoxConnectionState.LIVE -> BullishEmerald
        UpstoxConnectionState.CONNECTED -> TelemetryCyan
        UpstoxConnectionState.STALE, UpstoxConnectionState.CONNECTING, UpstoxConnectionState.AUTHENTICATING -> SaffronAmber
        UpstoxConnectionState.UNAUTHORIZED, UpstoxConnectionState.ERROR -> BearishCrimson
        UpstoxConnectionState.MARKET_CLOSED -> MaterialTheme.colorScheme.onSurfaceVariant
        UpstoxConnectionState.DISCONNECTED -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "Upstox V3 Live Diagnostics",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Real-Time WebSocket & Pipeline Telemetry",
                            style = MaterialTheme.typography.labelSmall,
                            color = TelemetryCyan
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("diag_back_btn")) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = {
                            val report = onExportReport()
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            val clip = ClipData.newPlainText("Upstox Diagnostics", report)
                            clipboard?.setPrimaryClip(clip)
                            Toast.makeText(context, "Diagnostic report copied to clipboard", Toast.LENGTH_SHORT).show()
                        },
                        modifier = Modifier.testTag("diag_copy_report_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Default.ContentCopy,
                            contentDescription = "Copy Diagnostic Report",
                            tint = TelemetryCyan
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = CarbonSurface)
            )
        },
        containerColor = ObsidianCanvas
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // 1. WebSocket Status Card
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = CarbonSurface),
                    border = BorderStroke(1.dp, connAccent.copy(alpha = 0.5f)),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("diag_websocket_card")
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "1. WebSocket & Feed Status",
                                style = MaterialTheme.typography.titleSmall,
                                color = TelemetryCyan,
                                fontWeight = FontWeight.Bold
                            )
                            Surface(
                                color = connAccent.copy(alpha = 0.15f),
                                shape = RoundedCornerShape(6.dp),
                                border = BorderStroke(1.dp, connAccent)
                            ) {
                                Text(
                                    text = connState.name,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = connAccent,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                        }

                        Divider(color = HairlineBorder)

                        DiagRow(
                            "Token Configured",
                            when {
                                state.upstoxTokenClearFailed -> "CLEAR FAILED — RETRY"
                                state.upstoxTokenConfigured -> "Yes (Secure Keystore)"
                                else -> "Missing"
                            }
                        )
                        DiagRow("Last Tick Timestamp", if (state.upstoxLastTickMs > 0L) SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(Date(state.upstoxLastTickMs)) else "None")
                        val computedTickAgeSec = state.upstoxTickAgeSeconds
                            ?: if (state.upstoxLastTickMs > 0L) ((System.currentTimeMillis() - state.upstoxLastTickMs) / 1000L).coerceAtLeast(0L) else null
                        DiagRow("Tick Age", computedTickAgeSec?.let { "${it}s" } ?: "N/A")
                        DiagRow("Decoded Ticks", state.upstoxDecodedTickCount.toString())
                        DiagRow("Reconnect Attempts", state.upstoxReconnectAttempts.toString())
                        DiagRow("Last Connection Error", state.upstoxLastError ?: "None (Clean)")

                        Spacer(Modifier.height(4.dp))
                        Button(
                            onClick = onReconnectUpstox,
                            enabled = state.upstoxTokenConfigured && !state.upstoxTokenClearFailed,
                            colors = ButtonDefaults.buttonColors(containerColor = TelemetryCyanBg),
                            border = BorderStroke(1.dp, TelemetryCyan),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("diag_reconnect_btn")
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = null, tint = TelemetryCyan, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                if (state.upstoxTokenClearFailed) "Clear Failed — Retry in Settings" else "Reconnect Upstox V3 Feed",
                                color = TelemetryCyan,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            // 2. Index Live Data Card
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = CarbonSurface),
                    border = BorderStroke(1.dp, HairlineBorder),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("diag_index_card")
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val showSensex = state.upstoxConfirmedIndexKeys.containsKey("^BSESN") ||
                            state.indices["^BSESN"]?.price != null
                        Text(
                            text = if (showSensex) {
                                "2. Index Live Data (NIFTY 50 & SENSEX)"
                            } else {
                                "2. Index Live Data (NIFTY 50)"
                            },
                            style = MaterialTheme.typography.titleSmall,
                            color = TelemetryCyan,
                            fontWeight = FontWeight.Bold
                        )
                        HorizontalDivider(color = HairlineBorder)

                        val wsLiveFresh = (state.upstoxConnectionState == UpstoxConnectionState.LIVE ||
                            state.upstoxConnectionState == UpstoxConnectionState.CONNECTED) &&
                            state.upstoxLastTickMs > 0L &&
                            (System.currentTimeMillis() - state.upstoxLastTickMs) <= 60_000L

                        val niftyQ = state.indices["^NSEI"]
                        val niftyLtp = state.upstoxNiftyLtp ?: niftyQ?.price
                        val niftyStatusLabel = when {
                            niftyQ?.dataStatus == DataStatus.LIVE && wsLiveFresh -> "WS LIVE"
                            niftyQ?.dataStatus == DataStatus.LIVE && !wsLiveFresh -> "STALE"
                            niftyQ?.dataStatus != null && niftyQ.dataStatus != DataStatus.UNAVAILABLE -> niftyQ.dataStatus.labelEn
                            niftyLtp != null && wsLiveFresh -> "WS LIVE"
                            niftyLtp != null -> "REST / STALE"
                            else -> "UNAVAILABLE"
                        }

                        IndexLiveRow(
                            name = "NIFTY 50",
                            ltp = niftyLtp,
                            pctChange = niftyQ?.changePercent,
                            source = "${niftyQ?.source ?: "UPSTOX V3"} ($niftyStatusLabel)"
                        )
                        if (showSensex) {
                            val sensexQ = state.indices["^BSESN"]
                            val sensexStatusLabel = when {
                                sensexQ?.dataStatus == DataStatus.LIVE && wsLiveFresh -> "WS LIVE"
                                sensexQ?.dataStatus == DataStatus.LIVE && !wsLiveFresh -> "STALE"
                                sensexQ?.dataStatus != null && sensexQ.dataStatus != DataStatus.UNAVAILABLE -> sensexQ.dataStatus.labelEn
                                sensexQ?.price != null && wsLiveFresh -> "WS LIVE"
                                sensexQ?.price != null -> "REST / STALE"
                                else -> "UNAVAILABLE"
                            }
                            IndexLiveRow(
                                name = "SENSEX",
                                ltp = sensexQ?.price,
                                pctChange = sensexQ?.changePercent,
                                source = "${sensexQ?.source ?: "UPSTOX V3"} ($sensexStatusLabel)"
                            )
                        }
                    }
                }
            }

            // 3. Candle Diagnostics Card
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = CarbonSurface),
                    border = BorderStroke(1.dp, HairlineBorder),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("diag_candle_card")
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "3. Candle Aggregation Diagnostics",
                            style = MaterialTheme.typography.titleSmall,
                            color = TelemetryCyan,
                            fontWeight = FontWeight.Bold
                        )
                        Divider(color = HairlineBorder)

                        DiagRow("3-Minute Status", "${state.upstoxNifty3mStatus.labelEn} (${state.upstoxNifty3mClosedCount} completed, ${state.upstoxNifty3mIncompleteCount} incomplete)")
                        DiagRow("15-Minute Status", "${state.upstoxNifty15mStatus.labelEn} (${state.upstoxNifty15mClosedCount} completed, ${state.upstoxNifty15mIncompleteCount} incomplete)")
                        DiagRow("Candle Origin", state.upstoxCandleOriginLabel)
                        DiagRow("Data Quality", "Zero fabricated ticks, strict timestamp & sequence validation")
                    }
                }
            }

            // 4. Options Chain Diagnostics Card
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = CarbonSurface),
                    border = BorderStroke(1.dp, HairlineBorder),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("diag_options_card")
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "4. Options Chain & Derivatives Diagnostics",
                            style = MaterialTheme.typography.titleSmall,
                            color = TelemetryCyan,
                            fontWeight = FontWeight.Bold
                        )
                        Divider(color = HairlineBorder)

                        val deriv = state.niftyDerivatives
                        val niftyOpt = state.niftyOptionsIntelligence
                        val effectiveOptStatus = niftyOpt?.dataStatus ?: deriv?.dataStatus ?: DataStatus.UNAVAILABLE
                        val pcrValue = niftyOpt?.pcr ?: deriv?.pcr
                        val maxPainValue = niftyOpt?.maxPainStrike ?: deriv?.maxPainStrike
                        val pcrText = pcrValue?.takeIf { it.isFinite() }?.let { String.format(Locale.US, "%.2f", it) } ?: "N/A"
                        val maxPainText = maxPainValue?.takeIf { it.isFinite() }?.let { String.format(Locale.US, "%.0f", it) } ?: "N/A"
                        val rawNote = niftyOpt?.blockingReasons?.firstOrNull() ?: deriv?.statusNote
                        val reconciledNote = when {
                            effectiveOptStatus == DataStatus.REST_SNAPSHOT &&
                                (rawNote.isNullOrBlank() || rawNote.contains("UNAVAILABLE", ignoreCase = true) || rawNote.contains("missing", ignoreCase = true)) ->
                                "REST snapshot via Upstox V2 Option Chain (not WS LIVE)"
                            effectiveOptStatus == DataStatus.LIVE ->
                                "Live feed via Upstox V2 Option Chain"
                            else -> rawNote ?: "Official Upstox V2 Option Chain"
                        }
                        DiagRow("Underlying", deriv?.indexName ?: "NIFTY 50")
                        DiagRow("Data Status", effectiveOptStatus.labelEn)
                        DiagRow("NIFTY Expiry / API", "${niftyOpt?.expiryDate?.ifBlank { "—" } ?: deriv?.expiryDate ?: "—"} (${niftyOpt?.diagnostics?.apiStatus ?: "NOT_FETCHED"})")
                        DiagRow("NIFTY PCR / Max Pain", "$pcrText / $maxPainText")
                        DiagRow("NIFTY Setup", "${niftyOpt?.marketDirection?.labelEn ?: "—"} → ${niftyOpt?.setupAction?.labelEn ?: "WAIT"}")
                        DiagRow("Source Note", reconciledNote)
                    }
                }
            }

            // 5. Signal Diagnostics Card
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = CarbonSurface),
                    border = BorderStroke(1.dp, HairlineBorder),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("diag_signal_card")
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "5. Signal & Trade Quality Score Diagnostics",
                            style = MaterialTheme.typography.titleSmall,
                            color = TelemetryCyan,
                            fontWeight = FontWeight.Bold
                        )
                        Divider(color = HairlineBorder)

                        val sig = state.niftySignalResult
                        DiagRow("Current Action", sig?.action?.labelEn ?: "WAIT")
                        DiagRow("Trade Quality Score", sig?.tradeQualityScore?.let { "${it.totalScore}/100 (${it.classification})" } ?: "N/A (Awaiting fresh candles)")
                        DiagRow("EMA Trend (20)", sig?.tradeQualityScore?.emaTrendScore?.toString() ?: "—")
                        DiagRow("VWAP Score (15)", sig?.tradeQualityScore?.vwapScore?.toString() ?: "—")
                        DiagRow("OI / PCR Score (20)", sig?.tradeQualityScore?.oiPcrScore?.toString() ?: "—")
                        DiagRow("Volume Score (15)", sig?.tradeQualityScore?.volumeScore?.toString() ?: "—")
                        DiagRow("Support / Res Score (15)", sig?.tradeQualityScore?.supportResistanceScore?.toString() ?: "—")
                        DiagRow("Candle Conf Score (15)", sig?.tradeQualityScore?.candleConfirmationScore?.toString() ?: "—")
                        DiagRow("Reason / Gate", sig?.confirmations?.joinToString(", ") ?: sig?.entryStatus3m ?: "Awaiting verified 3m/15m completed candles.")
                    }
                }
            }

            // 6. Dynamic WebSocket Subscription Diagnostics Card
            item {
                val subDiag = state.upstoxSubscriptionDiagnostics
                Card(
                    colors = CardDefaults.cardColors(containerColor = CarbonSurface),
                    border = BorderStroke(1.dp, HairlineBorder),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("diag_subscription_card")
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "6. Dynamic Subscription Manager (Single Shared WS)",
                            style = MaterialTheme.typography.titleSmall,
                            color = TelemetryCyan,
                            fontWeight = FontWeight.Bold
                        )
                        Divider(color = HairlineBorder)

                        DiagRow("Shared WS Connections", "1 / ${subDiag.maxConnectionsStandard} (Standard Max)")
                        DiagRow("Active Total Keys", "${subDiag.activeTotalCount} / ${subDiag.maxTotalLimit} (Desired: ${subDiag.desiredTotalCount})")
                        DiagRow("FULL Mode Keys (Tier 1)", "${subDiag.activeFullCount} / ${subDiag.maxFullLimit}")
                        DiagRow("LTPC Mode Keys (Tier 2)", "${subDiag.activeLtpcCount} / ${subDiag.maxLtpcLimit}")
                        DiagRow("Tier 1 (Core/Chart/Trades)", "${(subDiag.tierCounts[UpstoxSubscriptionPriority.TIER_1_CORE_INDEX] ?: 0) + (subDiag.tierCounts[UpstoxSubscriptionPriority.TIER_1_ACTIVE_CHART] ?: 0) + (subDiag.tierCounts[UpstoxSubscriptionPriority.TIER_1_ACTIVE_TRADE] ?: 0)}")
                        DiagRow("Tier 2 (Watch/Scan/Breadth)", "${(subDiag.tierCounts[UpstoxSubscriptionPriority.TIER_2_WATCHLIST] ?: 0) + (subDiag.tierCounts[UpstoxSubscriptionPriority.TIER_2_SEARCH_SELECTED] ?: 0) + (subDiag.tierCounts[UpstoxSubscriptionPriority.TIER_2_SCANNER] ?: 0) + (subDiag.tierCounts[UpstoxSubscriptionPriority.TIER_2_BREADTH] ?: 0)}")
                        DiagRow("Rejected / Dropped", "${subDiag.rejectedInvalidCount} invalid, ${subDiag.droppedOverLimitCount} over limit")
                        DiagRow("Last Diff Dispatch", subDiag.lastDiffSummary)
                        subDiag.lastError?.let { err ->
                            DiagRow("Subscription Notice", err)
                        }
                        if (subDiag.activeByKey.isNotEmpty()) {
                            Divider(color = HairlineBorder)
                            Text(
                                text = "Active Wire Keys (sample up to 12):",
                                style = MaterialTheme.typography.labelSmall,
                                color = TelemetryCyan,
                                fontWeight = FontWeight.SemiBold
                            )
                            subDiag.activeByKey.entries.take(12).forEach { (key, mode) ->
                                DiagRow(key, mode.name)
                            }
                            if (subDiag.activeByKey.size > 12) {
                                Text(
                                    text = "+ ${subDiag.activeByKey.size - 12} more subscribed keys",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            // Section 7: Upstox REST Market Quote Snapshot Telemetry
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = CarbonSurface),
                    border = BorderStroke(1.dp, HairlineBorder),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "Upstox REST Market Quote Snapshots (Phase 5.7)",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        DiagRow("Stock Quotes Loaded", "${state.upstoxRestQuoteCount}")
                        DiagRow("Last Batch Summary", state.upstoxRestBatchSummary)
                        DiagRow(
                            "Last REST Sync",
                            if (state.upstoxRestLastSyncMs > 0L) formatIstTimestamp(state.upstoxRestLastSyncMs) else "Not synced yet"
                        )
                        state.upstoxRestLastError?.let { err ->
                            DiagRow("REST Notice", err)
                        }
                    }
                }
            }

            // Section 8: Active Stock Chart Diagnostics (Phase 5.8)
            item {
                val cd = state.activeChartDiagnostics
                Card(
                    colors = CardDefaults.cardColors(containerColor = CarbonSurface),
                    border = BorderStroke(1.dp, TelemetryCyan.copy(alpha = 0.45f)),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("diag_active_chart_card")
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "8. Active Stock Chart Diagnostics (Phase 5.8)",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = TelemetryCyan
                        )
                        Divider(color = HairlineBorder)
                        if (cd == null) {
                            DiagRow("Active Chart", "None currently open (open any stock chart to inspect)")
                        } else {
                            DiagRow("Symbol / Key", "${state.activeStockSymbol ?: "—"} (${cd.instrumentKey ?: "Unmapped"})")
                            DiagRow("Historical API", "${cd.historicalApiStatus} (${cd.historicalCandleCount} candles)")
                            DiagRow("WS Subscription", cd.wsSubscriptionStatus)
                            DiagRow("Candle Aggregation", "${cd.candleAggregationStatus} (Missing: ${cd.missingCandleCount})")
                            DiagRow("Indicator Readiness", cd.indicatorReadiness)
                            DiagRow("Data Status", cd.dataSourceStatus.labelEn)
                            DiagRow("Last WS Tick", cd.lastWsTickTimestampMs?.let { formatIstTimestamp(it) } ?: "None")
                            DiagRow("Last REST Snapshot", cd.lastRestSnapshotTimestampMs?.let { formatIstTimestamp(it) } ?: "None")
                            DiagRow("Last Historical Bar", cd.lastHistoricalCandleTimestampMs?.let { formatIstTimestamp(it) } ?: "None")
                            cd.signalSuppressionReason?.let { sup ->
                                DiagRow("Signal Suppression", sup)
                            }
                        }
                    }
                }
            }

            // Section 9: Per-Instrument Freshness & Market Coverage Transparency (Phase 6.4)
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = CarbonSurface),
                    border = BorderStroke(1.dp, SaffronAmber.copy(alpha = 0.45f)),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("diag_per_instrument_card")
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "9. Per-Instrument Freshness & Coverage (Phase 6.4)",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = SaffronAmber
                        )
                        Divider(color = HairlineBorder)

                        val wsConnected = state.upstoxConnectionState == UpstoxConnectionState.LIVE ||
                            state.upstoxConnectionState == UpstoxConnectionState.CONNECTED
                        val tickAgeMs = if (state.upstoxLastTickMs > 0L) (System.currentTimeMillis() - state.upstoxLastTickMs).coerceAtLeast(0L) else Long.MAX_VALUE
                        val activeKeys = state.upstoxSubscriptionDiagnostics.activeByKey

                        val niftyKey = "NSE_INDEX|Nifty 50"
                        val niftySub = activeKeys[niftyKey]?.name ?: "NOT_SUBSCRIBED"
                        val niftyFresh = when {
                            wsConnected && tickAgeMs <= 60_000L -> "WS LIVE (${tickAgeMs / 1000L}s ago)"
                            wsConnected && state.upstoxLastTickMs > 0L -> "STALE (${tickAgeMs / 1000L}s ago)"
                            else -> state.indices["^NSEI"]?.dataStatus?.labelEn ?: "UNAVAILABLE"
                        }
                        DiagRow("NIFTY 50 (Index)", "Sub: $niftySub | $niftyFresh")

                        val sensexKey = "BSE_INDEX|SENSEX"
                        val sensexSub = activeKeys[sensexKey]?.name ?: "NOT_SUBSCRIBED"
                        val sensexFresh = when {
                            wsConnected && sensexSub != "NOT_SUBSCRIBED" && tickAgeMs <= 60_000L -> "SUBSCRIBED"
                            else -> state.indices["^BSESN"]?.dataStatus?.labelEn ?: "UNAVAILABLE"
                        }
                        DiagRow("SENSEX (BSE)", "Sub: $sensexSub | $sensexFresh")

                        val vixKey = "NSE_INDEX|India VIX"
                        val vixSub = activeKeys[vixKey]?.name ?: "NOT_SUBSCRIBED"
                        val vixFresh = if (wsConnected && vixSub != "NOT_SUBSCRIBED") "SUBSCRIBED" else "UNAVAILABLE"
                        DiagRow("INDIA VIX", "Sub: $vixSub | $vixFresh")

                        val eqCount = state.upstoxRegistrySync.nseEqCount
                        DiagRow("NSE Equities Registry", "$eqCount symbols • REST: ${state.upstoxRestQuoteCount} quotes")

                        val histStatus = if (state.upstoxTokenConfigured && state.upstoxNifty15mClosedCount > 0) "READY" else if (state.upstoxTokenConfigured) "IDLE / SYNCING" else "TOKEN REQUIRED"
                        DiagRow("Historical Candle API", "Upstox V3 REST • $histStatus")

                        val optStatus = state.niftyOptionsIntelligence?.dataStatus?.labelEn
                            ?: state.niftyDerivatives?.dataStatus?.labelEn
                            ?: "UNAVAILABLE"
                        DiagRow("Option-Chain REST API", "Upstox V2 REST • $optStatus")
                    }
                }
            }
        }
    }
}

@Composable
private fun DiagRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(0.42f)
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(0.58f)
        )
    }
}

@Composable
private fun IndexLiveRow(name: String, ltp: Double?, pctChange: Double?, source: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(SlateCard, RoundedCornerShape(8.dp))
            .padding(10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = name,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "Source: $source",
                style = MaterialTheme.typography.labelSmall,
                color = TelemetryCyan,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = ltp?.let { String.format(Locale.US, "₹%,.2f", it) } ?: "—",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                softWrap = false
            )
            val pct = pctChange ?: 0.0
            Text(
                text = String.format(Locale.US, "%+.2f%%", pct),
                style = MaterialTheme.typography.labelSmall,
                color = if (pct >= 0) BullishEmerald else BearishCrimson,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}
