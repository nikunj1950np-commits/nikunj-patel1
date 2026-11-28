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
import com.example.domain.engine.NseUniverseRegistry
import com.example.domain.model.AppLanguage
import com.example.ui.auth.onGoogleSignInClicked
import com.example.ui.components.SectionHeader
import com.example.ui.components.SentimentPill
import com.example.ui.components.formatInrPrice
import com.example.ui.components.formatSignedPct
import com.example.ui.theme.BearishCrimson
import com.example.ui.theme.BullishEmerald
import com.example.ui.theme.CarbonSurface
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.ObsidianCanvas
import com.example.ui.theme.SaffronAmber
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
    onOpenSmartAlerts: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }
    val isHindi = state.language == AppLanguage.HI
    var showAddDialog by remember { mutableStateOf(false) }
    var editingDoc by remember { mutableStateOf<WatchlistStockDoc?>(null) }
    var isSigningIn by remember { mutableStateOf(false) }
    var signInError by remember { mutableStateOf<String?>(null) }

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
            .background(ObsidianCanvas),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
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
            Card(
                colors = CardDefaults.cardColors(containerColor = CarbonSurface),
                border = BorderStroke(1.dp, HairlineBorder),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("API & Data Provider Status", style = MaterialTheme.typography.titleSmall, color = TelemetryCyan)
                    Text("• NSE/BSE Indices & Equities: Yahoo Finance Public v8 API (Free / Zero-Budget, Delayed or EOD Historical)", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                    Text("• NSE Options Chain & FII/DII Cash: NSE India Public Endpoints (Subject to NSE anti-bot session rules; labels UNAVAILABLE if blocked)", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                    Text("• India & US Govt News: Official PIB, RBI, SEBI, Federal Reserve & White House RSS (Free / Live)", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                    Text("• Gemini AI Impact & Daily Report: Firebase AI Logic (Zero API Key)", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                    Text("• Cloud Watchlist & Reports: Cloud Firestore Enterprise (Google Sign-In)", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                    Text(
                        text = "• Optional Broker Real-Time Tick Adapter (NSE All Listed & Tick-by-Tick Options): ${if (state.brokerAdapterConfigured) "BROKER_API_KEY Detected" else "Not configured — add BROKER_API_KEY in AI Studio Secrets for real-time tick-by-tick feeds"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = SaffronAmber
                    )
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
