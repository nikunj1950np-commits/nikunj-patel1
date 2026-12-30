package com.example.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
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
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import com.example.data.remote.upstox.UpstoxConnectionState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.credentials.CredentialManager
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.firebase.SavedAiReportDoc
import com.example.data.firebase.WatchlistStockDoc
import com.example.data.firebase.toSafeSentiment
import com.example.data.remote.iifl.IiflBackendSettings
import com.example.data.remote.iifl.IiflConnectionState
import androidx.compose.foundation.lazy.LazyRow
import com.example.domain.engine.AdvancedTradingEngine
import com.example.domain.engine.NseUniverseRegistry
import com.example.domain.model.AppLanguage
import com.example.domain.model.CategorizedWatchlistItem
import com.example.domain.model.FactorImpact
import com.example.domain.model.WatchlistCategory
import com.example.ui.auth.onGoogleSignInClicked
import com.example.ui.components.SectionHeader
import com.example.ui.components.SentimentPill
import com.example.ui.components.formatEpochTimestamp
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
import com.example.ui.viewmodel.AsyncPanelState
import com.example.ui.viewmodel.TerminalUiState
import com.example.util.BreakingNewsNotifier

@Composable
fun WatchlistAndSettingsScreen(
    state: TerminalUiState,
    watchlistState: AsyncPanelState<List<WatchlistStockDoc>>,
    savedReportsState: AsyncPanelState<List<SavedAiReportDoc>>,
    isSignedIn: Boolean,
    userEmail: String?,
    onAddWatchlistSymbol: (symbol: String, name: String, sector: String, notes: String, target: Double?, sl: Double?) -> Unit,
    onUpdateWatchlistItem: (stockId: String, notes: String, target: Double?, sl: Double?, alerts: Boolean) -> Unit,
    onRemoveWatchlistItem: (String) -> Unit,
    onDeleteSavedReport: (String) -> Unit,
    onToggleLanguage: (AppLanguage) -> Unit,
    onUpdateAlertSettings: (breaking: Boolean, divergence: Boolean) -> Unit,
    onSendTestAlert: () -> Unit,
    onSignInSuccess: () -> Unit,
    onSignOut: () -> Unit,
    onOpenStockAnalysis: (String) -> Unit = {},
    onOpenSmartAlerts: () -> Unit = {},
    categorizedWatchlist: List<CategorizedWatchlistItem> = emptyList(),
    onAddCategorizedWatchlist: (String, String, WatchlistCategory, String, String, String) -> Unit = { _, _, _, _, _, _ -> },
    onRemoveCategorizedWatchlist: (Long) -> Unit = {},
    iiflSettings: IiflBackendSettings = IiflBackendSettings(),
    onSaveIiflBackendConfig: (String, Boolean) -> Unit = { _, _ -> },
    onTestIiflBackendConnection: (String?) -> Unit = {},
    onSyncIiflContractMaster: () -> Unit = {},
    onSaveUpstoxToken: (String) -> Unit = {},
    onClearUpstoxToken: () -> Unit = {},
    onReconnectUpstox: () -> Unit = {},
    onOpenLiveDiagnostics: () -> Unit = {},
    onSyncUpstoxInstrumentMaster: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }
    val isHindi = state.language == AppLanguage.HI
    var showAddDialog by remember { mutableStateOf(false) }
    var showAddCategoryDialog by remember { mutableStateOf(false) }
    var selectedCategory by remember { mutableStateOf(WatchlistCategory.INTRADAY) }
    var editingDoc by remember { mutableStateOf<WatchlistStockDoc?>(null) }
    var isSigningIn by remember { mutableStateOf(false) }
    var signInError by remember { mutableStateOf<String?>(null) }

    val filteredCatItems = remember(categorizedWatchlist, selectedCategory) {
        categorizedWatchlist.filter { it.category == selectedCategory }
    }
    val breakoutsBySymbol = remember(state.breakoutItems) {
        state.breakoutItems.associateBy { it.quote.symbol }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            onSendTestAlert()
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianCanvas)
            .testTag("settings_list"),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Multi-Category Smart Watchlists (Intraday, Swing Trading, Long-Term, US Stocks) — Works offline & signed-in
        item {
            SectionHeader(
                title = if (isHindi) "4-कैटेगरी स्मार्ट वॉचलिस्ट" else "Multi-Category Watchlists",
                subtitle = if (isHindi) "इंट्राडे • स्विंग • लॉन्ग-टर्म • यूएस शेयर (चार्ट के लिए टैप करें)" else "Intraday • Swing • Long-Term • US Stocks — Live price, technicals & breakout status",
                trailing = {
                    Button(
                        onClick = { showAddCategoryDialog = true },
                        colors = ButtonDefaults.buttonColors(containerColor = TelemetryCyan, contentColor = ObsidianCanvas),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        modifier = Modifier.testTag("add_category_watchlist_btn")
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (isHindi) "जोड़ें" else "Add", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    }
                }
            )
            Spacer(Modifier.height(8.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(WatchlistCategory.entries, key = { it.id }) { cat ->
                    val count = categorizedWatchlist.count { it.category == cat }
                    FilterChip(
                        selected = selectedCategory == cat,
                        onClick = { selectedCategory = cat },
                        label = {
                            Text(
                                text = "${if (isHindi) cat.labelHi else cat.labelEn} ($count)",
                                style = MaterialTheme.typography.labelSmall
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = TelemetryCyanBg,
                            selectedLabelColor = TelemetryCyan,
                            containerColor = CarbonSurface
                        ),
                        modifier = Modifier.testTag("watchlist_cat_chip_${cat.id}")
                    )
                }
            }
        }

        if (filteredCatItems.isEmpty()) {
            item {
                EmptyTerminalHint(
                    if (selectedCategory == WatchlistCategory.US_STOCKS) {
                        "No US stocks in this list yet. Tap '+ Add' to track NVDA, AAPL, MSFT, TSLA, or open any US stock via Global Search."
                    } else {
                        "No stocks in ${selectedCategory.labelEn} watchlist yet. Tap '+ Add' or save from any Stock Detail page."
                    }
                )
            }
        } else {
            items(filteredCatItems, key = { "cat_${it.id}" }) { item ->
                val quote = state.allStockQuotes[item.symbol]
                val breakout = breakoutsBySymbol[item.symbol]
                val nseSym = AdvancedTradingEngine.toNseFnOSymbol(item.symbol)?.first
                val lotSize = nseSym?.let { AdvancedTradingEngine.NSE_FNO_LOT_SIZES[it] }

                Card(
                    colors = CardDefaults.cardColors(containerColor = CarbonSurface),
                    border = BorderStroke(1.dp, HairlineBorder),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenStockAnalysis(item.symbol) }
                        .testTag("cat_watchlist_card_${item.shortSymbol}")
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        text = item.shortSymbol,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onBackground,
                                        fontWeight = FontWeight.Bold
                                    )
                                    if (lotSize != null) {
                                        Surface(color = TelemetryCyanBg, shape = RoundedCornerShape(5.dp)) {
                                            Text(
                                                text = "F&O Lot $lotSize",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = TelemetryCyan,
                                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                    if (breakout != null) {
                                        val isBull = breakout.direction == FactorImpact.POSITIVE
                                        Surface(
                                            color = if (isBull) BullishEmeraldBg else BearishCrimsonBg,
                                            shape = RoundedCornerShape(5.dp)
                                        ) {
                                            Text(
                                                text = if (breakout.isBreakout) "BREAKOUT" else if (breakout.isBreakdown) "BREAKDOWN" else "MOMENTUM",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (isBull) BullishEmerald else BearishCrimson,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                }
                                Text(
                                    text = "${item.displayName} • ${item.sector}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                if (quote != null) {
                                    Column(horizontalAlignment = Alignment.End) {
                                        Text(
                                            text = "${item.currencySymbol}${formatInrPrice(quote.price)}",
                                            style = MaterialTheme.typography.titleSmall,
                                            color = MaterialTheme.colorScheme.onBackground,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            text = formatSignedPct(quote.changePercent),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (quote.changePercent >= 0) BullishEmerald else BearishCrimson,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                } else {
                                    Surface(color = SlateCard, shape = RoundedCornerShape(6.dp)) {
                                        Text(
                                            text = "Tap for Live Chart →",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = TelemetryCyan,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp)
                                        )
                                    }
                                }
                                IconButton(
                                    onClick = { onRemoveCategorizedWatchlist(item.id) },
                                    modifier = Modifier.size(40.dp)
                                ) {
                                    Icon(Icons.Default.Delete, contentDescription = "Remove", tint = BearishCrimson, modifier = Modifier.size(18.dp))
                                }
                            }
                        }

                        // Technical status chips (EMA / VWAP / RSI) if quote available
                        if (quote != null) {
                            val t = quote.technicals
                            val emaBull = (t.ema9 != null && t.ema21 != null && t.ema9 > t.ema21)
                            val aboveVwap = (t.vwap != null && quote.price >= t.vwap)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = "Trend: ${if (emaBull) "EMA9>21" else "EMA9<21"}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (emaBull) BullishEmerald else BearishCrimson
                                )
                                Text(
                                    text = "VWAP: ${if (aboveVwap) "Above" else "Below"}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (aboveVwap) BullishEmerald else SaffronAmber
                                )
                                t.rsi14?.let { rsi ->
                                    Text(
                                        text = "RSI: ${String.format(java.util.Locale.US, "%.0f", rsi)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TelemetryCyan
                                    )
                                }
                            }
                        }

                        if (item.notes.isNotBlank()) {
                            Text(
                                text = "Note: ${item.notes}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        // Cloud Watchlist Section
        if (!isSignedIn) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = CarbonSurface),
                    border = BorderStroke(1.dp, TelemetryCyan.copy(alpha = 0.45f)),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = if (isHindi) "क्लाउड वॉचलिस्ट और रिपोर्ट्स अनलॉक करें" else "Unlock Cloud Watchlist & Saved AI Reports",
                            style = MaterialTheme.typography.titleMedium,
                            color = TelemetryCyan,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = if (isHindi) {
                                "आप अभी प्रीव्यू मोड में लाइव मार्केट देख रहे हैं। अपनी वॉचलिस्ट, टारगेट, स्टॉप-लॉस और AI रिपोर्ट्स को क्लाउड में सहेजने के लिए Google से साइन इन करें।"
                            } else {
                                "You are currently in Live Market Preview Mode. Sign in with Google to sync your private Cloud Watchlist, targets, stop-losses, and saved Gemini AI reports."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (signInError != null) {
                            Surface(
                                color = MaterialTheme.colorScheme.errorContainer,
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text(
                                    text = signInError!!,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                        }
                        Button(
                            onClick = {
                                signInError = null
                                isSigningIn = true
                                onGoogleSignInClicked(
                                    context = context,
                                    credentialManager = credentialManager,
                                    onAuthSuccess = {
                                        isSigningIn = false
                                        onSignInSuccess()
                                    },
                                    onAuthError = { msg ->
                                        isSigningIn = false
                                        signInError = msg
                                    },
                                    scope = scope,
                                    onAuthCancelled = {
                                        isSigningIn = false
                                    }
                                )
                            },
                            enabled = !isSigningIn,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = TelemetryCyan,
                                contentColor = ObsidianCanvas
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("watchlist_google_sign_in_btn")
                        ) {
                            if (isSigningIn) {
                                CircularProgressIndicator(modifier = Modifier.size(20.dp), color = ObsidianCanvas, strokeWidth = 2.dp)
                                Spacer(Modifier.width(8.dp))
                                Text("Signing in...", fontWeight = FontWeight.Bold)
                            } else {
                                Icon(Icons.Default.Shield, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(if (isHindi) "Google से साइन इन करें" else "Sign in with Google", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        } else {
        item {
            SectionHeader(
                title = if (isHindi) "क्लाउड स्टॉक वॉचलिस्ट" else "Cloud Stock Watchlist",
                subtitle = if (isHindi) "Google खाते के साथ Firestore में सुरक्षित सिंक" else "Real-time synced to Cloud Firestore with live/delayed quotes",
                trailing = {
                    Button(
                        onClick = { showAddDialog = true },
                        colors = ButtonDefaults.buttonColors(containerColor = TelemetryCyan, contentColor = ObsidianCanvas),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        modifier = Modifier.testTag("add_watchlist_dialog_btn")
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (isHindi) "शेयर जोड़ें" else "Add Stock", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    }
                }
            )
        }

        when (watchlistState) {
            is AsyncPanelState.Loading -> {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = TelemetryCyan)
                        Text("Syncing cloud watchlist...", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            is AsyncPanelState.Error -> {
                item { EmptyTerminalHint("Watchlist sync error: ${watchlistState.message}") }
            }
            is AsyncPanelState.Success -> {
                if (watchlistState.data.isEmpty()) {
                    item {
                        EmptyTerminalHint(
                            if (isHindi) "आपकी वॉचलिस्ट खाली है। स्कैनर या ऊपर 'शेयर जोड़ें' से NSE शेयर जोड़ें।"
                            else "Your cloud watchlist is empty. Tap 'Add Stock' or star stocks from the Scanner tab."
                        )
                    }
                } else {
                    items(watchlistState.data, key = { it.id }) { doc ->
                        val quote = state.allStockQuotes[doc.symbol]
                        Card(
                            colors = CardDefaults.cardColors(containerColor = CarbonSurface),
                            border = BorderStroke(1.dp, HairlineBorder),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpenStockAnalysis(doc.symbol) }
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "${doc.symbol.removeSuffix(".NS")} • ${doc.sector}",
                                            style = MaterialTheme.typography.titleSmall,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = doc.displayName,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    if (quote != null) {
                                        Column(horizontalAlignment = Alignment.End) {
                                            Text(
                                                text = "₹${formatInrPrice(quote.price)}",
                                                style = MaterialTheme.typography.titleSmall,
                                                color = MaterialTheme.colorScheme.onBackground,
                                                fontWeight = FontWeight.Bold
                                            )
                                            Text(
                                                text = formatSignedPct(quote.changePercent),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (quote.changePercent >= 0) BullishEmerald else BearishCrimson
                                            )
                                        }
                                    }
                                }
                                if (doc.targetPrice != null || doc.stopLoss != null || doc.notes.isNotBlank()) {
                                    Surface(color = SlateCard, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
                                        Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            if (doc.targetPrice != null || doc.stopLoss != null) {
                                                Text(
                                                    text = "Target: ${doc.targetPrice?.let { "₹${formatInrPrice(it)}" } ?: "—"}  |  Stop Loss: ${doc.stopLoss?.let { "₹${formatInrPrice(it)}" } ?: "—"}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = TelemetryCyan
                                                )
                                            }
                                            if (doc.notes.isNotBlank()) {
                                                Text(
                                                    text = doc.notes,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                    }
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.End
                                ) {
                                    IconButton(onClick = { editingDoc = doc }, modifier = Modifier.size(44.dp)) {
                                        Icon(Icons.Default.Edit, contentDescription = "Edit watchlist stock", tint = TelemetryCyan, modifier = Modifier.size(18.dp))
                                    }
                                    IconButton(onClick = { onRemoveWatchlistItem(doc.id) }, modifier = Modifier.size(44.dp)) {
                                        Icon(Icons.Default.Delete, contentDescription = "Remove from watchlist", tint = BearishCrimson, modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
            AsyncPanelState.Idle -> Unit
        }

        // Saved AI Reports Cloud Archive
        item {
            SectionHeader(
                title = if (isHindi) "सहेजी गई AI रिपोर्ट्स (Cloud Archive)" else "Saved AI Reports (Cloud Archive)",
                subtitle = "Gemini news impact & daily market intelligence reports"
            )
        }
        when (savedReportsState) {
            is AsyncPanelState.Loading -> {
                item { Text("Loading saved reports...", style = MaterialTheme.typography.bodySmall) }
            }
            is AsyncPanelState.Error -> {
                item { EmptyTerminalHint("Saved reports error: ${savedReportsState.message}") }
            }
            is AsyncPanelState.Success -> {
                if (savedReportsState.data.isEmpty()) {
                    item {
                        EmptyTerminalHint("No saved AI reports yet. Analyze news or generate a Daily Report on the Intel tab and tap 'Save to Cloud'.")
                    }
                } else {
                    items(savedReportsState.data, key = { it.id }) { rep ->
                        Card(
                            colors = CardDefaults.cardColors(containerColor = CarbonSurface),
                            border = BorderStroke(1.dp, HairlineBorder),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    SentimentPill(rep.sentiment.toSafeSentiment(), isHindi)
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text("${rep.eventDate} • ${rep.reportType}", style = MaterialTheme.typography.labelSmall, color = TelemetryCyan)
                                        IconButton(onClick = { onDeleteSavedReport(rep.id) }, modifier = Modifier.size(36.dp)) {
                                            Icon(Icons.Default.Delete, contentDescription = "Delete report", tint = BearishCrimson, modifier = Modifier.size(16.dp))
                                        }
                                    }
                                }
                                Text(rep.title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                                Text(rep.summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text("Intraday: ${rep.intradayGuidance}", style = MaterialTheme.typography.bodySmall, color = BullishEmerald)
                            }
                        }
                    }
                }
            }
            AsyncPanelState.Idle -> Unit
        }
        } // end if (isSignedIn)

        // Language & Breaking Alerts Settings
        item {
            SectionHeader(
                title = if (isHindi) "भाषा और अलर्ट सेटिंग्स" else "Language & Breaking Alert Controls",
                subtitle = "English / हिन्दी • Breaking Policy & Breadth Divergence Push Alerts"
            )
            Spacer(Modifier.height(8.dp))
            Card(
                colors = CardDefaults.cardColors(containerColor = CarbonSurface),
                border = BorderStroke(1.dp, HairlineBorder),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(if (isHindi) "ऐप और AI भाषा" else "App & AI Report Language", style = MaterialTheme.typography.titleSmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            AppLanguage.entries.forEach { lang ->
                                FilterChip(
                                    selected = state.language == lang,
                                    onClick = { onToggleLanguage(lang) },
                                    label = { Text(lang.label) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = TelemetryCyanBg,
                                        selectedLabelColor = TelemetryCyan
                                    ),
                                    modifier = Modifier.testTag("lang_chip_${lang.code}")
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(if (isHindi) "ब्रेकिंग न्यूज़ पुश अलर्ट" else "Breaking India-US News Alerts", style = MaterialTheme.typography.titleSmall)
                            Text("Official PIB, RBI, SEBI, Federal Reserve & White House", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(
                            checked = state.breakingAlertsEnabled,
                            onCheckedChange = { onUpdateAlertSettings(it, state.divergenceAlertsEnabled) }
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(if (isHindi) "ब्रेड्थ विचलन अलर्ट" else "Market Breadth Divergence Alerts", style = MaterialTheme.typography.titleSmall)
                            Text("Triggers when Nifty conflicts with >60% stock breadth", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(
                            checked = state.divergenceAlertsEnabled,
                            onCheckedChange = { onUpdateAlertSettings(state.breakingAlertsEnabled, it) }
                        )
                    }

                    OutlinedButton(
                        onClick = {
                            if (BreakingNewsNotifier.hasPermission(context)) {
                                onSendTestAlert()
                            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                onSendTestAlert()
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("test_notification_btn")
                    ) {
                        Icon(Icons.Default.NotificationsActive, contentDescription = null, modifier = Modifier.size(18.dp), tint = SaffronAmber)
                        Spacer(Modifier.width(8.dp))
                        Text(if (isHindi) "ब्रेकिंग अलर्ट नोटिफिकेशन टेस्ट करें" else "Enable & Test Breaking Alert Notification")
                    }
                    OutlinedButton(
                        onClick = onOpenSmartAlerts,
                        border = BorderStroke(1.dp, TelemetryCyan.copy(alpha = 0.5f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_open_smart_alerts_btn")
                    ) {
                        Icon(Icons.Default.NotificationsActive, contentDescription = null, modifier = Modifier.size(18.dp), tint = TelemetryCyan)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = if (isHindi) "स्मार्ट प्राइस, तकनीकी और OI अलर्ट प्रबंधित करें" else "Manage Smart Price, Technical & OI Alerts",
                            color = TelemetryCyan
                        )
                    }
                }
            }
        }

        // About GLOBALMARKET IQ
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = SlateCard),
                border = BorderStroke(1.dp, TelemetryCyan.copy(alpha = 0.45f)),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("about_globalmarket_iq_card")
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.img_globalmarket_iq_logo_1795860898359),
                            contentDescription = "GLOBALMARKET IQ Logo",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(50.dp)
                                .clip(RoundedCornerShape(12.dp))
                        )
                        Column {
                            Text(
                                text = "GLOBALMARKET IQ",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onBackground,
                                fontWeight = FontWeight.ExtraBold
                            )
                            Text(
                                text = "Think • Analyse • Trade Smart",
                                style = MaterialTheme.typography.labelMedium,
                                color = SaffronAmber,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                    Text(
                        text = if (isHindi) {
                            "19-मॉड्यूल भारतीय और वैश्विक मार्केट इंटेलिजेंस टर्मिनल: AI मार्केट डिसीजन मेकर, 3-स्टेज ट्रेड कन्फर्मेशन, लाइव ऑप्शन चेन, ब्रेकआउट स्कैनर, सेक्टर रोटेशन RS, स्टॉप लॉस कैलकुलेटर, इकोनॉमिक कैलेंडर, ट्रेडिंग जर्नल और स्मार्ट अलर्ट।"
                        } else {
                            "19-Module Indian & Global Market Intelligence Terminal: AI Market Decision Maker, 3-Stage Trade Confirmation, Options Chain Intelligence, Breakout Scanner, Sector Rotation RS, Stop Loss & Position Sizing Calculator, Economic Calendar, AI Trading Journal & Smart Alerts."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "Data Integrity Policy: Zero fabricated prices, zero mock OI or option premiums. Every metric shows LIVE, DELAYED, EOD, or UNAVAILABLE with verified timestamps.",
                        style = MaterialTheme.typography.labelSmall,
                        color = BullishEmerald
                    )
                }
            }
        }

        // Data Provider & API Transparency Diagnostics
        item {
            var iiflUrlInput by remember(iiflSettings.backendBaseUrl) {
                mutableStateOf(iiflSettings.backendBaseUrl)
            }
            var iiflFeedEnabled by remember(iiflSettings.useIiflFeedWhenConfigured) {
                mutableStateOf(iiflSettings.useIiflFeedWhenConfigured)
            }
            val tele = state.iiflTelemetry
            val iiflAccent = when (tele.connectionState) {
                IiflConnectionState.CONNECTED -> BullishEmerald
                IiflConnectionState.CHECKING, IiflConnectionState.DEGRADED -> SaffronAmber
                IiflConnectionState.AUTH_EXPIRED, IiflConnectionState.ERROR -> BearishCrimson
                IiflConnectionState.UNCONFIGURED -> MaterialTheme.colorScheme.onSurfaceVariant
            }

            Card(
                colors = CardDefaults.cardColors(containerColor = CarbonSurface),
                border = BorderStroke(1.dp, HairlineBorder),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("API & Data Provider Status", style = MaterialTheme.typography.titleSmall, color = TelemetryCyan)
                    Text("• NSE/BSE Indices & Equities: Upstox V3 Live WebSocket Feed & Historical API", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                    Text("• NSE Options Chain & FII/DII Cash: NSE India Public Endpoints (Subject to NSE anti-bot session rules; labels UNAVAILABLE if blocked)", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                    Text("• India & US Govt News: Official PIB, RBI, SEBI, Federal Reserve & White House RSS (Free / Live)", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                    Text("• Gemini AI Impact & Daily Report: Firebase AI Logic (Zero API Key)", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                    Text("• Cloud Watchlist & Reports: Cloud Firestore Enterprise (Google Sign-In)", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)

                    if (com.example.domain.config.FeatureFlags.iiflBackendEnabled) {
                    Spacer(Modifier.height(4.dp))
                    Surface(
                        color = SlateCard,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, iiflAccent.copy(alpha = 0.45f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("iifl_backend_config_card")
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "IIFL Read-Only Backend (Personal)",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = TelemetryCyan,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = tele.connectionState.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = iiflAccent,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.testTag("iifl_connection_status_label")
                                )
                            }
                            Text(
                                text = "Read-only market data proxy only (Market Quotes, Historical, Depth, OI, Contracts). Zero IIFL secrets, access tokens, checksums, or order placement live in this APK.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "Last IIFL Update: ${formatEpochTimestamp(tele.lastUpdatedEpochMs)} • Contracts Cached: ${tele.loadedContractCount}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.testTag("iifl_last_update_label")
                            )
                            if (!tele.lastErrorMessage.isNullOrBlank()) {
                                Surface(
                                    color = BearishCrimsonBg,
                                    shape = RoundedCornerShape(8.dp),
                                    border = BorderStroke(1.dp, BearishCrimson.copy(alpha = 0.5f)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "API Error: ${tele.lastErrorMessage}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = BearishCrimson,
                                        modifier = Modifier
                                            .padding(8.dp)
                                            .testTag("iifl_error_message_label")
                                    )
                                }
                            }
                            OutlinedTextField(
                                value = iiflUrlInput,
                                onValueChange = { iiflUrlInput = it },
                                label = { Text("Private Backend HTTPS Base URL") },
                                placeholder = { Text("https://iifl-proxy.yourdomain.com") },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("iifl_backend_url_input")
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Prefer IIFL Read-Only Feed",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Switch(
                                    checked = iiflFeedEnabled,
                                    onCheckedChange = { enabled ->
                                        iiflFeedEnabled = enabled
                                        onSaveIiflBackendConfig(iiflUrlInput, enabled)
                                    },
                                    modifier = Modifier.testTag("iifl_feed_enable_switch")
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = { onSaveIiflBackendConfig(iiflUrlInput, iiflFeedEnabled) },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = TelemetryCyan,
                                        contentColor = ObsidianCanvas
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("iifl_save_url_btn")
                                ) {
                                    Text("Save URL", fontWeight = FontWeight.Bold)
                                }
                                OutlinedButton(
                                    onClick = { onTestIiflBackendConnection(iiflUrlInput) },
                                    border = BorderStroke(1.dp, TelemetryCyan.copy(alpha = 0.6f)),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("iifl_test_connection_btn")
                                ) {
                                    Text("Test Health", color = TelemetryCyan)
                                }
                            }
                            OutlinedButton(
                                onClick = onSyncIiflContractMaster,
                                border = BorderStroke(1.dp, HairlineBorder),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("iifl_sync_contracts_btn")
                            ) {
                                Text("Sync NSEEQ Contract Master (Read-Only)", color = MaterialTheme.colorScheme.onSurface)
                            }
                        }
                    }
                    }

                    Spacer(Modifier.height(8.dp))
                    Surface(
                        color = SlateCard,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, if (state.upstoxTokenConfigured) BullishEmerald.copy(alpha = 0.45f) else HairlineBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("upstox_v3_config_card")
                    ) {
                        var upstoxTokenInput by remember { mutableStateOf("") }
                        var showTokenText by remember { mutableStateOf(false) }

                        DisposableEffect(Unit) {
                            onDispose {
                                upstoxTokenInput = ""
                                showTokenText = false
                            }
                        }

                        val upstoxAccent = when {
                            state.upstoxTokenClearFailed -> BearishCrimson
                            !state.upstoxTokenConfigured -> MaterialTheme.colorScheme.onSurfaceVariant
                            state.upstoxConnectionState == UpstoxConnectionState.LIVE -> BullishEmerald
                            state.upstoxConnectionState == UpstoxConnectionState.CONNECTED -> TelemetryCyan
                            state.upstoxConnectionState == UpstoxConnectionState.STALE ||
                                state.upstoxConnectionState == UpstoxConnectionState.CONNECTING ||
                                state.upstoxConnectionState == UpstoxConnectionState.AUTHENTICATING -> SaffronAmber
                            state.upstoxConnectionState == UpstoxConnectionState.UNAUTHORIZED ||
                                state.upstoxConnectionState == UpstoxConnectionState.ERROR -> BearishCrimson
                            state.upstoxConnectionState == UpstoxConnectionState.MARKET_CLOSED -> MaterialTheme.colorScheme.onSurfaceVariant
                            else -> SaffronAmber
                        }

                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Upstox V3 Market Feed",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = TelemetryCyan,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = when {
                                        state.upstoxTokenClearFailed -> "CLEAR FAILED — RETRY"
                                        state.upstoxTokenConfigured -> state.upstoxConnectionState.name
                                        else -> "NOT CONFIGURED"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = upstoxAccent,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.testTag("upstox_status_badge")
                                )
                            }
                            Text(
                                text = "Data Source: UPSTOX V3 • Hardware-backed Android KeyStore AES-256-GCM storage. Zero tokens compiled into APK or logs. Read-only V3 WebSocket ticks (NIFTY 50 & SENSEX).",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            val ageLabel = state.upstoxTickAgeSeconds?.let { "${it}s" } ?: "—"
                            val storageLabel = when {
                                state.upstoxTokenClearFailed -> "Clear Failed — Retry"
                                state.upstoxTokenConfigured -> "Encrypted KeyStore"
                                else -> "No Token"
                            }
                            Text(
                                text = "Storage: $storageLabel • Last Tick: ${formatEpochTimestamp(state.upstoxLastTickMs)} • Tick Age: $ageLabel • Decoded Ticks: ${state.upstoxDecodedTickCount}",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (state.upstoxTokenClearFailed) BearishCrimson else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.testTag("upstox_last_tick_label")
                            )
                            Text(
                                text = "NIFTY 3m: ${state.upstoxNifty3mStatus.labelEn} (${state.upstoxNifty3mClosedCount} closed) • 15m: ${state.upstoxNifty15mStatus.labelEn} (${state.upstoxNifty15mClosedCount} closed)",
                                style = MaterialTheme.typography.labelSmall,
                                color = TelemetryCyan,
                                modifier = Modifier.testTag("upstox_settings_candle_status")
                            )
                            Text(
                                text = "SENSEX 3m: ${state.upstoxSensex3mStatus.labelEn} (${state.upstoxSensex3mClosedCount} closed) • 15m: ${state.upstoxSensex15mStatus.labelEn} (${state.upstoxSensex15mClosedCount} closed)",
                                style = MaterialTheme.typography.labelSmall,
                                color = TelemetryCyan,
                                modifier = Modifier.testTag("upstox_settings_sensex_candle_status")
                            )

                            OutlinedTextField(
                                value = upstoxTokenInput,
                                onValueChange = { upstoxTokenInput = it },
                                label = { Text("Upstox Analytics Token") },
                                placeholder = {
                                    Text(
                                        if (state.upstoxTokenConfigured) "•••••••••••••••• (Enter new token to replace)"
                                        else "Paste Analytics Token here"
                                    )
                                },
                                singleLine = true,
                                visualTransformation = if (showTokenText) VisualTransformation.None else PasswordVisualTransformation(),
                                trailingIcon = {
                                    IconButton(
                                        onClick = { showTokenText = !showTokenText },
                                        modifier = Modifier.testTag("upstox_toggle_visibility_btn")
                                    ) {
                                        Icon(
                                            imageVector = if (showTokenText) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                            contentDescription = if (showTokenText) "Hide Token" else "Show Token",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("upstox_token_input")
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = {
                                        if (upstoxTokenInput.isNotBlank()) {
                                            onSaveUpstoxToken(upstoxTokenInput)
                                            upstoxTokenInput = ""
                                            showTokenText = false
                                        }
                                    },
                                    enabled = upstoxTokenInput.isNotBlank(),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = TelemetryCyan,
                                        contentColor = ObsidianCanvas
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("upstox_save_token_btn")
                                ) {
                                    Text(
                                        text = if (state.upstoxTokenConfigured) "Replace Token" else "Save Token",
                                        fontWeight = FontWeight.Bold
                                    )
                                }

                                OutlinedButton(
                                    onClick = {
                                        onClearUpstoxToken()
                                        upstoxTokenInput = ""
                                        showTokenText = false
                                    },
                                    enabled = state.upstoxTokenConfigured || state.upstoxTokenClearFailed,
                                    border = BorderStroke(1.dp, BearishCrimson.copy(alpha = 0.6f)),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = BearishCrimson),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("upstox_clear_token_btn")
                                ) {
                                    Text(if (state.upstoxTokenClearFailed) "Retry Clear" else "Clear Token")
                                }
                            }

                            if (!state.upstoxTokenClearFailed &&
                                state.upstoxTokenConfigured &&
                                state.upstoxConnectionState != UpstoxConnectionState.CONNECTED &&
                                state.upstoxConnectionState != UpstoxConnectionState.LIVE
                            ) {
                                OutlinedButton(
                                    onClick = onReconnectUpstox,
                                    border = BorderStroke(1.dp, TelemetryCyan.copy(alpha = 0.6f)),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = TelemetryCyan),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .testTag("upstox_reconnect_btn")
                                ) {
                                    Text("Reconnect Upstox Live Feed")
                                }
                            }

                            Spacer(Modifier.height(4.dp))
                            Button(
                                onClick = onOpenLiveDiagnostics,
                                colors = ButtonDefaults.buttonColors(containerColor = TelemetryCyanBg, contentColor = TelemetryCyan),
                                border = BorderStroke(1.dp, TelemetryCyan),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("open_live_diagnostics_btn")
                            ) {
                                Text("Open Live Market Diagnostics Dashboard", fontWeight = FontWeight.Bold)
                            }

                            Spacer(Modifier.height(6.dp))
                            val reg = state.upstoxRegistrySync
                            Surface(
                                color = ObsidianCanvas,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, HairlineBorder),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("upstox_instrument_registry_card")
                            ) {
                                Column(
                                    modifier = Modifier.padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "Upstox NSE/BSE Instrument Master",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = TelemetryCyan,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            text = if (reg.totalCount > 0) "${reg.totalCount} Instruments" else "Not Synced",
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace),
                                            color = if (reg.totalCount > 0) BullishEmerald else SaffronAmber,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            softWrap = false,
                                            modifier = Modifier.testTag("upstox_registry_total_badge")
                                        )
                                    }
                                    Text(
                                        text = "NSE EQ: ${reg.nseEqCount} • NSE IDX: ${reg.nseIndexCount} • BSE IDX: ${reg.bseIndexCount} • BSE EQ: ${reg.bseEqCount}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = "Last Master Sync: ${formatEpochTimestamp(reg.lastSyncedEpochMs)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    if (!reg.lastError.isNullOrBlank()) {
                                        Text(
                                            text = "Master Sync Error: ${reg.lastError}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = BearishCrimson
                                        )
                                    }
                                    OutlinedButton(
                                        onClick = onSyncUpstoxInstrumentMaster,
                                        enabled = !reg.isSyncing,
                                        border = BorderStroke(1.dp, TelemetryCyan.copy(alpha = 0.6f)),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp)
                                            .testTag("sync_upstox_instrument_master_btn")
                                    ) {
                                        if (reg.isSyncing) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(16.dp),
                                                strokeWidth = 2.dp,
                                                color = TelemetryCyan
                                            )
                                            Spacer(Modifier.width(8.dp))
                                            Text("Syncing Upstox Master...", color = TelemetryCyan)
                                        } else {
                                            Text("Sync Upstox NSE/BSE Instrument Master", color = TelemetryCyan)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Account & Sign Out (when signed in)
        if (isSignedIn) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = CarbonSurface),
                    border = BorderStroke(1.dp, HairlineBorder),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Signed in with Google", style = MaterialTheme.typography.labelSmall, color = BullishEmerald)
                            Text(userEmail ?: "Authenticated Trader", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                        }
                        OutlinedButton(
                            onClick = onSignOut,
                            modifier = Modifier.testTag("sign_out_button")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = null, modifier = Modifier.size(16.dp), tint = BearishCrimson)
                            Spacer(Modifier.width(6.dp))
                            Text("Sign Out", color = BearishCrimson)
                        }
                    }
                }
            }
        }
    }

    if (showAddCategoryDialog) {
        AddCategoryWatchlistDialog(
            initialCategory = selectedCategory,
            onDismiss = { showAddCategoryDialog = false },
            onSave = { sym, name, cat, sector, cur, notes ->
                onAddCategorizedWatchlist(sym, name, cat, sector, cur, notes)
                selectedCategory = cat
                showAddCategoryDialog = false
            }
        )
    }

    if (showAddDialog) {
        AddWatchlistDialog(
            onDismiss = { showAddDialog = false },
            onSave = { sym, name, sector, notes, target, sl ->
                onAddWatchlistSymbol(sym, name, sector, notes, target, sl)
                showAddDialog = false
            }
        )
    }

    val toEdit = editingDoc
    if (toEdit != null) {
        EditWatchlistDialog(
            doc = toEdit,
            onDismiss = { editingDoc = null },
            onSave = { notes, target, sl, alerts ->
                onUpdateWatchlistItem(toEdit.id, notes, target, sl, alerts)
                editingDoc = null
            }
        )
    }
}

@Composable
private fun AddCategoryWatchlistDialog(
    initialCategory: WatchlistCategory,
    onDismiss: () -> Unit,
    onSave: (String, String, WatchlistCategory, String, String, String) -> Unit
) {
    var symbolInput by remember { mutableStateOf("") }
    var notesInput by remember { mutableStateOf("") }
    var category by remember { mutableStateOf(initialCategory) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CarbonSurface,
        title = { Text("Add to Category Watchlist") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(WatchlistCategory.entries) { cat ->
                        FilterChip(
                            selected = category == cat,
                            onClick = { category = cat },
                            label = { Text(cat.labelEn, style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }
                OutlinedTextField(
                    value = symbolInput,
                    onValueChange = { symbolInput = it.uppercase() },
                    label = {
                        Text(
                            if (category == WatchlistCategory.US_STOCKS) {
                                "US Ticker (e.g. NVDA, AAPL, TSLA, MSFT)"
                            } else {
                                "NSE Symbol (e.g. RELIANCE, HDFCBANK, TCS)"
                            }
                        )
                    },
                    singleLine = true
                )
                OutlinedTextField(
                    value = notesInput,
                    onValueChange = { notesInput = it },
                    label = { Text("Setup / Thesis Notes (Optional)") },
                    maxLines = 2
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val raw = symbolInput.trim()
                    if (raw.isNotEmpty()) {
                        val isUs = category == WatchlistCategory.US_STOCKS
                        val fullSym = if (isUs || raw.contains(".") || raw.startsWith("^")) raw else "$raw.NS"
                        val meta = NseUniverseRegistry.bySymbol[fullSym]
                        onSave(
                            fullSym,
                            meta?.name ?: raw.removeSuffix(".NS"),
                            category,
                            meta?.primarySector?.titleEn ?: if (isUs) "US Equity" else "NSE Equity",
                            if (isUs) "$" else "₹",
                            notesInput
                        )
                    }
                }
            ) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun AddWatchlistDialog(
    onDismiss: () -> Unit,
    onSave: (String, String, String, String, Double?, Double?) -> Unit
) {
    var symbolInput by remember { mutableStateOf("") }
    var notesInput by remember { mutableStateOf("") }
    var targetInput by remember { mutableStateOf("") }
    var slInput by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CarbonSurface,
        title = { Text("Add NSE Stock to Watchlist") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = symbolInput,
                    onValueChange = { symbolInput = it.uppercase() },
                    label = { Text("NSE Symbol (e.g. RELIANCE, HAL, TCS)") },
                    singleLine = true
                )
                OutlinedTextField(
                    value = targetInput,
                    onValueChange = { targetInput = it },
                    label = { Text("Target Price ₹ (Optional)") },
                    singleLine = true
                )
                OutlinedTextField(
                    value = slInput,
                    onValueChange = { slInput = it },
                    label = { Text("Stop Loss ₹ (Optional)") },
                    singleLine = true
                )
                OutlinedTextField(
                    value = notesInput,
                    onValueChange = { notesInput = it },
                    label = { Text("Trade Thesis / Notes") },
                    maxLines = 3
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val cleaned = symbolInput.trim().removeSuffix(".NS")
                    if (cleaned.isNotEmpty()) {
                        val fullSym = "$cleaned.NS"
                        val meta = NseUniverseRegistry.bySymbol[fullSym]
                        onSave(
                            fullSym,
                            meta?.name ?: cleaned,
                            meta?.primarySector?.titleEn ?: "NSE Equity",
                            notesInput,
                            targetInput.toDoubleOrNull(),
                            slInput.toDoubleOrNull()
                        )
                    }
                }
            ) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun EditWatchlistDialog(
    doc: WatchlistStockDoc,
    onDismiss: () -> Unit,
    onSave: (String, Double?, Double?, Boolean) -> Unit
) {
    var notes by remember { mutableStateOf(doc.notes) }
    var target by remember { mutableStateOf(doc.targetPrice?.toString().orEmpty()) }
    var sl by remember { mutableStateOf(doc.stopLoss?.toString().orEmpty()) }
    var alerts by remember { mutableStateOf(doc.alertsEnabled) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CarbonSurface,
        title = { Text("Edit ${doc.symbol.removeSuffix(".NS")}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = target, onValueChange = { target = it }, label = { Text("Target Price ₹") }, singleLine = true)
                OutlinedTextField(value = sl, onValueChange = { sl = it }, label = { Text("Stop Loss ₹") }, singleLine = true)
                OutlinedTextField(value = notes, onValueChange = { notes = it }, label = { Text("Notes") }, maxLines = 3)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Text("Price / News Alert")
                    Switch(checked = alerts, onCheckedChange = { alerts = it })
                }
            }
        },
        confirmButton = {
            Button(onClick = { onSave(notes, target.toDoubleOrNull(), sl.toDoubleOrNull(), alerts) }) {
                Text("Update")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
