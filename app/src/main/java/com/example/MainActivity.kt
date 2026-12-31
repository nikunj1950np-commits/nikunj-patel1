package com.example

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.CandlestickChart
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.TrendingUp
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.data.ai.GeminiMarketAiService
import com.example.data.ai.PlaceholderMarketAiRepository
import com.example.data.firebase.UserCloudRepository
import com.example.data.firebase.configureAppCheck
import com.example.data.firebase.isFirebaseConfigured
import com.example.data.local.MarketHistoryDatabase
import com.example.data.remote.iifl.DataStoreIiflBackendSettingsStore
import com.example.data.remote.iifl.IiflReadOnlyMarketDataProvider
import com.example.data.remote.iifl.IiflReadOnlyRepository
import com.example.data.remote.upstox.EncryptedUpstoxTokenStorage
import com.example.data.remote.upstox.UpstoxInstrumentMasterManager
import com.example.data.remote.upstox.UpstoxV3MarketDataClient
import com.example.domain.model.AppLanguage
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.IndexListCategory
import com.example.domain.model.IntradayTipSignal
import com.example.ui.auth.AuthScreen
import com.example.ui.auth.performGoogleSignOut
import com.example.ui.auth.shouldShowAuthScreen
import com.example.ui.screens.BreadthAndSectorsScreen
import com.example.ui.screens.BreakoutAndCalculatorScreen
import com.example.ui.screens.CommandCenterScreen
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.LiveDiagnosticsScreen
import com.example.ui.screens.EconomicCalendarAndJournalScreen
import com.example.ui.screens.FiiDiiIntelligenceScreen
import com.example.ui.screens.GlobalIntelScreen
import com.example.ui.screens.GlobalSearchScreen
import com.example.ui.screens.IndexConstituentsScreen
import com.example.ui.screens.IntradayTipsAndLiveMonitorScreen
import com.example.ui.screens.MarketDecisionMakerScreen
import com.example.ui.screens.StockDeepAnalysisScreen
import com.example.ui.screens.StockScannerScreen
import com.example.ui.screens.TradeConfirmationAndOptionsScreen
import com.example.ui.screens.TrendSetuSection
import com.example.ui.screens.WatchlistAndSettingsScreen
import com.example.ui.theme.BullishEmerald
import com.example.ui.theme.CarbonSurface
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.IndiaUsWatchTheme
import com.example.ui.theme.NeutralSlate
import com.example.ui.theme.ObsidianCanvas
import com.example.ui.theme.SaffronAmber
import com.example.ui.theme.TelemetryCyan
import com.example.ui.theme.TelemetryCyanBg
import com.example.ui.viewmodel.MarketTerminalViewModel
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // STEP 1 (MANDATORY): Configure Firebase App Check with launch intent before any UI or Firebase calls
        configureAppCheck(this, intent)

        enableEdgeToEdge()
        setContent {
            IndiaUsWatchTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = ObsidianCanvas
                ) {
                    var showSplash by rememberSaveable { mutableStateOf(true) }
                    if (showSplash) {
                        GlobalMarketIqSplashScreen(onFinished = { showSplash = false })
                    } else {
                        AppAuthGate()
                    }
                }
            }
        }
    }
}

@Composable
private fun GlobalMarketIqSplashScreen(onFinished: () -> Unit) {
    LaunchedEffect(Unit) {
        delay(1100L)
        onFinished()
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianCanvas)
            .clickable(onClick = onFinished)
            .testTag("globalmarket_iq_splash"),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(24.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                border = BorderStroke(1.5.dp, TelemetryCyan.copy(alpha = 0.65f)),
                color = CarbonSurface
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_globalmarket_iq_logo_1795860898359),
                    contentDescription = "GLOBALMARKET IQ Logo",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(108.dp)
                        .clip(RoundedCornerShape(24.dp))
                )
            }
            Text(
                text = "GLOBALMARKET IQ",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground,
                fontWeight = FontWeight.ExtraBold
            )
            Text(
                text = "Think • Analyse • Trade Smart",
                style = MaterialTheme.typography.titleSmall,
                color = TelemetryCyan,
                fontWeight = FontWeight.SemiBold
            )
            Surface(
                color = CarbonSurface,
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(1.dp, HairlineBorder)
            ) {
                Text(
                    text = "Real-Time India & Global Market Intelligence",
                    style = MaterialTheme.typography.labelSmall,
                    color = BullishEmerald,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                )
            }
        }
    }
}

@Composable
private fun AppAuthGate() {
    val context = LocalContext.current
    val firebaseConfigured = remember(context) { isFirebaseConfigured(context) }
    var currentUser by remember {
        mutableStateOf(if (firebaseConfigured) Firebase.auth.currentUser else null)
    }
    var continueMarketPreview by rememberSaveable { mutableStateOf(false) }

    DisposableEffect(firebaseConfigured) {
        if (!firebaseConfigured) {
            Log.d("AuthGate", "Firebase unconfigured; AuthStateListener not attached")
            onDispose { }
        } else {
            val listener = FirebaseAuth.AuthStateListener { auth ->
                val active = auth.currentUser
                Log.d("AuthGate", "AuthStateListener fired: isAuthenticated=${active != null}, hasUid=${!active?.uid.isNullOrBlank()}")
                currentUser = active
            }
            Firebase.auth.addAuthStateListener(listener)
            onDispose { Firebase.auth.removeAuthStateListener(listener) }
        }
    }

    val user = currentUser
    val showAuthScreen = shouldShowAuthScreen(
        hasActiveFirebaseUser = user != null,
        continueMarketPreview = continueMarketPreview
    )
    LaunchedEffect(showAuthScreen, user != null, continueMarketPreview) {
        Log.d(
            "AuthGate",
            "Navigation state: destination=${if (showAuthScreen) "AuthScreen" else "IndiaUsWatchTerminalHost"}, hasUser=${user != null}, previewMode=$continueMarketPreview"
        )
    }

    if (showAuthScreen) {
        AuthScreen(
            onAuthSuccess = {
                val active = if (firebaseConfigured) Firebase.auth.currentUser else null
                Log.d("AuthGate", "onAuthSuccess triggered: hasUser=${active != null}, hasUid=${!active?.uid.isNullOrBlank()}")
                currentUser = active
            },
            onContinueMarketOnly = { continueMarketPreview = true },
            isFirebaseConfigured = firebaseConfigured
        )
    } else {
        val sessionKey = user?.uid ?: "preview_market_only"
        key(sessionKey) {
            IndiaUsWatchTerminalHost(
                currentUserId = user?.uid,
                userEmail = user?.email,
                firebaseConfigured = firebaseConfigured,
                onAuthChanged = {
                    val active = if (firebaseConfigured) Firebase.auth.currentUser else null
                    Log.d("AuthGate", "onAuthChanged triggered: hasUser=${active != null}, hasUid=${!active?.uid.isNullOrBlank()}")
                    currentUser = active
                },
                onSignedOut = {
                    Log.d("AuthGate", "onSignedOut triggered: resetting to AuthScreen")
                    continueMarketPreview = false
                    currentUser = null
                }
            )
        }
    }
}

private data class TerminalTab(
    val index: Int,
    val labelEn: String,
    val labelHi: String,
    val icon: ImageVector,
    val tag: String
)

private val terminalTabs = listOf(
    TerminalTab(0, "Dash", "डैश", Icons.Default.Dashboard, "nav_terminal"),
    TerminalTab(1, "Markets", "मार्केट्स", Icons.Default.Analytics, "nav_breadth"),
    TerminalTab(2, "Options", "ऑप्शन", Icons.Default.CandlestickChart, "nav_options"),
    TerminalTab(3, "Intel", "इंटेल", Icons.Default.Public, "nav_intel"),
    TerminalTab(4, "Portfolio", "पोर्ट", Icons.Default.Bookmark, "nav_watchlist")
)

private sealed interface TerminalOverlay {
    data class IndexConstituents(val category: IndexListCategory) : TerminalOverlay
    data class StockAnalysis(val symbol: String, val tipSignal: IntradayTipSignal? = null) : TerminalOverlay
    data class MarketDecision(val initialSubTab: Int = 0) : TerminalOverlay
    data object FiiDiiIntel : TerminalOverlay
    data object CommandCenter : TerminalOverlay
    data class TradeConfirmOrOptions(val initialTab: Int = 0) : TerminalOverlay
    data class BreakoutOrCalc(val initialTab: Int = 0) : TerminalOverlay
    data class CalendarJournalAlerts(val initialTab: Int = 0) : TerminalOverlay
    data object GlobalSearch : TerminalOverlay
    data class IntradayTipsMonitor(val initialTab: Int = 0) : TerminalOverlay
    data object LiveDiagnostics : TerminalOverlay
    data object GlobalIntel : TerminalOverlay
    data object StockScanner : TerminalOverlay
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun IndiaUsWatchTerminalHost(
    currentUserId: String?,
    userEmail: String?,
    firebaseConfigured: Boolean,
    onAuthChanged: () -> Unit,
    onSignedOut: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val viewModel: MarketTerminalViewModel = viewModel(
        key = currentUserId ?: "preview_market_only",
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY])
                val cloudRepo = if (firebaseConfigured && currentUserId != null) {
                    val dbId = app.getString(R.string.firestore_database_id)
                    val firestore = FirebaseFirestore.getInstance(dbId)
                    UserCloudRepository(firestore)
                } else {
                    null
                }
                val marketDb = MarketHistoryDatabase.getInstance(app)
                val historyDao = marketDb.marketHistoryDao()
                val upstoxInstrumentManager = UpstoxInstrumentMasterManager(
                    dao = marketDb.upstoxInstrumentDao()
                )
                val aiRepo = if (firebaseConfigured) {
                    GeminiMarketAiService()
                } else {
                    PlaceholderMarketAiRepository()
                }
                val iiflRepo = IiflReadOnlyRepository(
                    settingsStore = DataStoreIiflBackendSettingsStore(app)
                )
                val marketProvider = IiflReadOnlyMarketDataProvider(
                    iiflRepository = iiflRepo,
                    upstoxInstrumentManager = upstoxInstrumentManager
                )
                val upstoxStorage = EncryptedUpstoxTokenStorage(app)
                val upstoxClient = UpstoxV3MarketDataClient(tokenStorage = upstoxStorage)
                MarketTerminalViewModel(
                    currentUserId = currentUserId,
                    cloudRepository = cloudRepo,
                    historyDao = historyDao,
                    marketProvider = marketProvider,
                    aiService = aiRepo,
                    iiflRepository = iiflRepo,
                    upstoxTokenStorage = upstoxStorage,
                    upstoxClient = upstoxClient,
                    upstoxInstrumentManager = upstoxInstrumentManager
                )
            }
        }
    )

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> viewModel.setAppForeground(true)
                Lifecycle.Event.ON_STOP -> viewModel.setAppForeground(false)
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val iiflSettings by viewModel.iiflSettings.collectAsStateWithLifecycle()
    val watchlistState by viewModel.watchlistState.collectAsStateWithLifecycle()
    val savedReportsState by viewModel.savedReportsState.collectAsStateWithLifecycle()
    val historyPoints by viewModel.historicalBreadthPoints.collectAsStateWithLifecycle()
    val availableDates by viewModel.availableBreadthDates.collectAsStateWithLifecycle()
    val historicalNews by viewModel.historicalNewsImpact.collectAsStateWithLifecycle()
    val fiiDiiHistory by viewModel.fiiDiiHistory.collectAsStateWithLifecycle()
    val dailyReportHistory by viewModel.dailyReportHistory.collectAsStateWithLifecycle()
    val tradingJournalEntries by viewModel.tradingJournalEntries.collectAsStateWithLifecycle()
    val tradingJournalAnalytics by viewModel.tradingJournalAnalytics.collectAsStateWithLifecycle()
    val smartAlerts by viewModel.smartAlerts.collectAsStateWithLifecycle()
    val liveMonitoredTrades by viewModel.liveMonitoredTrades.collectAsStateWithLifecycle()
    val liveTradeHistoryAnalytics by viewModel.liveTradeHistoryAnalytics.collectAsStateWithLifecycle()
    val categorizedWatchlist by viewModel.categorizedWatchlist.collectAsStateWithLifecycle()
    val activeChartPriceLevels by viewModel.activeChartPriceLevels.collectAsStateWithLifecycle()

    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var overlayStack by remember { mutableStateOf<List<TerminalOverlay>>(emptyList()) }
    val activeOverlay = overlayStack.lastOrNull()
    val snackbarHostState = remember { SnackbarHostState() }
    val isHindi = uiState.language == AppLanguage.HI

    fun pushOverlay(overlay: TerminalOverlay) {
        if (overlay is TerminalOverlay.StockScanner && !com.example.domain.config.FeatureFlags.stockScannerEnabled) {
            return
        }
        if (overlay is TerminalOverlay.StockAnalysis) {
            val isIndex = overlay.symbol.startsWith("^")
            if (!isIndex && !com.example.domain.config.FeatureFlags.stockDeepAnalysisEnabled) {
                return
            }
            val tip = overlay.tipSignal
            viewModel.setActiveChartTip(tip)
            if (tip != null) {
                val tipTf = when {
                    tip.timeframe.startsWith("1m") -> ChartTimeframe.M1
                    tip.timeframe.startsWith("3m") -> ChartTimeframe.M3
                    tip.timeframe.startsWith("5m") -> ChartTimeframe.M5
                    tip.timeframe.startsWith("15m") -> ChartTimeframe.M15
                    else -> uiState.selectedTipsTimeframe
                }
                viewModel.loadStockDeepAnalysis(overlay.symbol, tipTf)
            } else {
                viewModel.loadStockDeepAnalysis(overlay.symbol)
            }
        }
        overlayStack = overlayStack + overlay
    }

    fun popOverlay() {
        if (overlayStack.isNotEmpty()) {
            val popped = overlayStack.last()
            if (popped is TerminalOverlay.StockAnalysis) {
                viewModel.setActiveChartTip(null)
                viewModel.clearActiveStockChart()
            }
            overlayStack = overlayStack.dropLast(1)
        }
    }

    BackHandler(enabled = overlayStack.isNotEmpty() || selectedTab != 0) {
        if (overlayStack.isNotEmpty()) {
            popOverlay()
        } else {
            selectedTab = 0
        }
    }

    LaunchedEffect(uiState.userMessage) {
        val msg = uiState.userMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearUserMessage()
        }
    }

    fun openExternalUrl(url: String) {
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            context.startActivity(intent)
        } catch (_: Exception) {
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavRail = maxWidth >= 720.dp

        Scaffold(
            containerColor = ObsidianCanvas,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = CarbonSurface,
                        titleContentColor = MaterialTheme.colorScheme.onSurface
                    ),
                    title = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clickable {
                                    if (overlayStack.any { it is TerminalOverlay.StockAnalysis }) {
                                        viewModel.setActiveChartTip(null)
                                        viewModel.clearActiveStockChart()
                                    }
                                    overlayStack = emptyList()
                                    selectedTab = 0
                                }
                                .padding(vertical = 4.dp)
                                .testTag("brand_logo_home_btn")
                        ) {
                            Image(
                                painter = painterResource(id = R.drawable.img_globalmarket_iq_logo_1795860898359),
                                contentDescription = "GLOBALMARKET IQ — Tap to return to main dashboard",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(RoundedCornerShape(9.dp))
                            )
                            Spacer(Modifier.width(9.dp))
                            Column {
                                Text(
                                    text = "GLOBALMARKET IQ",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "Think • Analyse • Trade Smart",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = SaffronAmber,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    },
                    actions = {
                        IconButton(
                            onClick = {
                                viewModel.searchGlobalStocks("")
                                pushOverlay(TerminalOverlay.GlobalSearch)
                            },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("top_global_search_btn")
                        ) {
                            Icon(
                                Icons.Default.Search,
                                contentDescription = "Global Stock Search (India NSE/BSE, US, ETFs)",
                                tint = TelemetryCyan
                            )
                        }
                        IconButton(
                            onClick = { pushOverlay(TerminalOverlay.CommandCenter) },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("top_command_center_btn")
                        ) {
                            Icon(
                                Icons.Default.GridView,
                                contentDescription = "Open Intraday AI Market Command Center",
                                tint = SaffronAmber
                            )
                        }
                        IconButton(
                            onClick = {
                                val next = if (uiState.language == AppLanguage.EN) AppLanguage.HI else AppLanguage.EN
                                viewModel.toggleLanguage(next)
                            },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("top_language_toggle")
                        ) {
                            Icon(
                                Icons.Default.Translate,
                                contentDescription = "Switch English / Hindi language",
                                tint = TelemetryCyan
                            )
                        }
                    }
                )
            },
            bottomBar = {
                if (!useNavRail) {
                    Surface(
                        color = CarbonSurface,
                        border = BorderStroke(1.dp, HairlineBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        NavigationBar(
                            containerColor = CarbonSurface,
                            windowInsets = WindowInsets.navigationBars
                        ) {
                            terminalTabs.forEach { tab ->
                                val isSelected = activeOverlay == null && selectedTab == tab.index
                                NavigationBarItem(
                                    selected = isSelected,
                                    onClick = {
                                        if (overlayStack.any { it is TerminalOverlay.StockAnalysis }) {
                                            viewModel.setActiveChartTip(null)
                                            viewModel.clearActiveStockChart()
                                        }
                                        overlayStack = emptyList()
                                        selectedTab = tab.index
                                    },
                                    icon = { Icon(tab.icon, contentDescription = tab.labelEn) },
                                    label = {
                                        Text(
                                            text = if (isHindi) tab.labelHi else tab.labelEn,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = TelemetryCyan,
                                        selectedTextColor = TelemetryCyan,
                                        indicatorColor = TelemetryCyanBg,
                                        unselectedIconColor = NeutralSlate,
                                        unselectedTextColor = NeutralSlate
                                    ),
                                    modifier = Modifier.testTag(tab.tag)
                                )
                            }
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useNavRail) {
                    NavigationRail(
                        containerColor = CarbonSurface,
                        modifier = Modifier.fillMaxHeight()
                    ) {
                        terminalTabs.forEach { tab ->
                            NavigationRailItem(
                                selected = activeOverlay == null && selectedTab == tab.index,
                                onClick = {
                                    if (overlayStack.any { it is TerminalOverlay.StockAnalysis }) {
                                        viewModel.setActiveChartTip(null)
                                        viewModel.clearActiveStockChart()
                                    }
                                    overlayStack = emptyList()
                                    selectedTab = tab.index
                                },
                                icon = { Icon(tab.icon, contentDescription = tab.labelEn) },
                                label = { Text(if (isHindi) tab.labelHi else tab.labelEn, style = MaterialTheme.typography.labelSmall) },
                                modifier = Modifier.testTag(tab.tag)
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .background(ObsidianCanvas),
                    contentAlignment = Alignment.TopCenter
                ) {
                    Box(modifier = Modifier.widthIn(max = 860.dp).fillMaxSize()) {
                        if (activeOverlay != null) {
                            when (activeOverlay) {
                                is TerminalOverlay.IndexConstituents -> IndexConstituentsScreen(
                                    state = uiState,
                                    initialCategory = activeOverlay.category,
                                    onBack = ::popOverlay,
                                    onRefresh = { viewModel.refreshMarketData(context) },
                                    onOpenStockAnalysis = { sym -> pushOverlay(TerminalOverlay.StockAnalysis(sym)) },
                                    onAddToWatchlist = { stock ->
                                        viewModel.addStockToWatchlist(
                                            symbol = stock.symbol,
                                            displayName = stock.name,
                                            sector = stock.primarySector.titleEn
                                        )
                                    }
                                )

                                is TerminalOverlay.StockAnalysis -> StockDeepAnalysisScreen(
                                    state = uiState,
                                    symbol = activeOverlay.symbol,
                                    onBack = ::popOverlay,
                                    onSelectTimeframe = { tf -> viewModel.loadStockDeepAnalysis(activeOverlay.symbol, tf) },
                                    onRefresh = { viewModel.loadStockDeepAnalysis(activeOverlay.symbol, uiState.selectedStockTimeframe, forceRefresh = true) },
                                    onAddToWatchlist = { sym, name, sec ->
                                        viewModel.addStockToWatchlist(sym, name, sec)
                                    },
                                    onOpenUrl = ::openExternalUrl,
                                    onSelectOptionsExpiry = { exp ->
                                        viewModel.loadStockOptionsChain(activeOverlay.symbol, exp)
                                    },
                                    onRefreshOptionsChain = {
                                        viewModel.loadStockOptionsChain(activeOverlay.symbol, null)
                                    },
                                    onSaveToCategoryWatchlist = { sym, name, cat, sec, cur ->
                                        viewModel.addToCategorizedWatchlist(
                                            symbol = sym,
                                            displayName = name,
                                            category = cat,
                                            sector = sec,
                                            currencySymbol = cur
                                        )
                                    },
                                    savedPriceLevels = activeChartPriceLevels,
                                    activeTipSignal = activeOverlay.tipSignal ?: uiState.activeChartTipSignal,
                                    onAddChartPriceLevel = { price ->
                                        viewModel.addChartPriceLevel(activeOverlay.symbol, price)
                                    },
                                    onDeleteChartPriceLevel = viewModel::deleteChartPriceLevel,
                                    onClearChartPriceLevels = {
                                        viewModel.clearChartPriceLevels(activeOverlay.symbol)
                                    }
                                )

                                is TerminalOverlay.MarketDecision -> MarketDecisionMakerScreen(
                                    state = uiState,
                                    initialSubTab = activeOverlay.initialSubTab,
                                    onBack = ::popOverlay,
                                    onRefresh = { viewModel.refreshAllData(context) }
                                )

                                TerminalOverlay.FiiDiiIntel -> FiiDiiIntelligenceScreen(
                                    state = uiState,
                                    history = fiiDiiHistory,
                                    onBack = ::popOverlay,
                                    onRefresh = { viewModel.refreshMarketData(context) },
                                    onGenerateAiInterpretation = viewModel::generateFiiDiiInterpretation,
                                    onOpenUrl = ::openExternalUrl
                                )

                                TerminalOverlay.CommandCenter -> CommandCenterScreen(
                                    state = uiState,
                                    onBack = ::popOverlay,
                                    onRefresh = { viewModel.refreshAllData(context) },
                                    onOpenIndexConstituents = { cat -> pushOverlay(TerminalOverlay.IndexConstituents(cat)) },
                                    onOpenStockAnalysis = { sym -> pushOverlay(TerminalOverlay.StockAnalysis(sym)) },
                                    onOpenTradeConfirmation = { pushOverlay(TerminalOverlay.TradeConfirmOrOptions(0)) },
                                    onOpenOptionsChain = { pushOverlay(TerminalOverlay.TradeConfirmOrOptions(1)) },
                                    onOpenBreakoutScanner = { pushOverlay(TerminalOverlay.BreakoutOrCalc(0)) },
                                    onOpenStopLossCalc = { pushOverlay(TerminalOverlay.BreakoutOrCalc(1)) },
                                    onOpenEconomicCalendar = { pushOverlay(TerminalOverlay.CalendarJournalAlerts(0)) },
                                    onOpenTradingJournal = { pushOverlay(TerminalOverlay.CalendarJournalAlerts(1)) },
                                    onOpenSmartAlerts = { pushOverlay(TerminalOverlay.CalendarJournalAlerts(2)) },
                                    onOpenDecisionMaker = { pushOverlay(TerminalOverlay.MarketDecision(0)) },
                                    onOpenFiiDii = { pushOverlay(TerminalOverlay.FiiDiiIntel) }
                                )

                                is TerminalOverlay.TradeConfirmOrOptions -> TradeConfirmationAndOptionsScreen(
                                    state = uiState,
                                    initialTab = activeOverlay.initialTab,
                                    onBack = ::popOverlay,
                                    onRefresh = {
                                        viewModel.refreshMarketData(context)
                                        viewModel.refreshUpstoxOptionsIntelligence(forceRefresh = true)
                                    },
                                    onOpenUrl = ::openExternalUrl,
                                    onSelectExpiry = { isBankNifty, exp ->
                                        viewModel.selectOptionsExpiry(isBankNifty, exp)
                                    },
                                    onSelectSensexExpiry = { exp ->
                                        viewModel.selectSensexOptionsExpiry(exp)
                                    }
                                )

                                is TerminalOverlay.BreakoutOrCalc -> BreakoutAndCalculatorScreen(
                                    state = uiState,
                                    initialTab = activeOverlay.initialTab,
                                    onBack = ::popOverlay,
                                    onOpenStockAnalysis = { sym -> pushOverlay(TerminalOverlay.StockAnalysis(sym)) }
                                )

                                is TerminalOverlay.CalendarJournalAlerts -> EconomicCalendarAndJournalScreen(
                                    state = uiState,
                                    journalEntries = tradingJournalEntries,
                                    journalAnalytics = tradingJournalAnalytics,
                                    smartAlerts = smartAlerts,
                                    initialTab = activeOverlay.initialTab,
                                    onBack = ::popOverlay,
                                    onOpenUrl = ::openExternalUrl,
                                    onAddJournalTrade = { inst, side, entry, exit, sl, target, qty, date, strat, reason ->
                                        viewModel.addTradingJournalEntry(
                                            instrument = inst,
                                            side = side,
                                            entryPrice = entry,
                                            exitPrice = exit,
                                            stopLoss = sl,
                                            targetPrice = target,
                                            quantity = qty,
                                            tradeDate = date,
                                            strategy = strat,
                                            tradeReason = reason
                                        )
                                    },
                                    onDeleteJournalTrade = viewModel::deleteTradingJournalEntry,
                                    onAddSmartAlert = { inst, rule, threshold ->
                                        viewModel.addSmartAlert(inst, rule, threshold, context)
                                    },
                                    onToggleSmartAlert = viewModel::toggleSmartAlert,
                                    onDeleteSmartAlert = viewModel::deleteSmartAlert
                                )

                                TerminalOverlay.GlobalSearch -> GlobalSearchScreen(
                                    state = uiState,
                                    onBack = ::popOverlay,
                                    onQueryChange = viewModel::searchGlobalStocks,
                                    onSelectSymbol = { sym ->
                                        viewModel.trackSearchOpenedInstrument(sym)
                                        popOverlay()
                                        pushOverlay(TerminalOverlay.StockAnalysis(sym))
                                    }
                                )

                                is TerminalOverlay.IntradayTipsMonitor -> IntradayTipsAndLiveMonitorScreen(
                                    state = uiState,
                                    liveTrades = liveMonitoredTrades,
                                    analytics = liveTradeHistoryAnalytics,
                                    initialTab = activeOverlay.initialTab,
                                    onBack = ::popOverlay,
                                    onRefresh = {
                                        viewModel.refreshMarketData(context)
                                        viewModel.refreshIntradayTipsCharts(context, force = true)
                                    },
                                    onOpenStockAnalysis = { sym -> pushOverlay(TerminalOverlay.StockAnalysis(sym)) },
                                    onTrackTipLive = viewModel::trackTipInLiveMonitor,
                                    onCloseLiveTrade = { trade -> viewModel.closeLiveMonitoredTrade(trade) },
                                    onDeleteLiveTrade = viewModel::deleteLiveMonitoredTrade,
                                    onRefreshActiveTrades = { viewModel.refreshActiveMonitoredTrades(context, force = true) },
                                    onSelectTimeframe = { tf -> viewModel.selectTipsTimeframe(tf, context) },
                                    onToggleAlerts = viewModel::toggleIntradaySignalAlerts,
                                    onEnsureTipsChartsLoaded = { viewModel.refreshIntradayTipsCharts(context, force = false) },
                                    onOpenTipChart = { tip -> pushOverlay(TerminalOverlay.StockAnalysis(tip.symbol, tip)) }
                                )

                                TerminalOverlay.LiveDiagnostics -> LiveDiagnosticsScreen(
                                    state = uiState,
                                    onBack = ::popOverlay,
                                    onReconnectUpstox = viewModel::reconnectUpstoxFeed,
                                    onExportReport = viewModel::generateDiagnosticReport
                                )

                                TerminalOverlay.GlobalIntel -> GlobalIntelScreen(
                                    state = uiState,
                                    historicalNewsImpact = historicalNews,
                                    onRefreshNews = { viewModel.refreshOfficialNews(context) },
                                    onSelectCountry = viewModel::selectNewsCountry,
                                    onSelectDimension = viewModel::selectDimensionFilter,
                                    onSelectSectorFilter = viewModel::selectSectorNewsFilter,
                                    onSearchChange = viewModel::updateNewsSearchQuery,
                                    onDateFilterChange = viewModel::updateNewsDateFilter,
                                    onAnalyzeNews = viewModel::analyzeNewsWithGemini,
                                    onClearNewsAnalysis = viewModel::clearNewsAnalysis,
                                    onSaveNewsAnalysis = viewModel::saveCurrentNewsAnalysisToCloud,
                                    onGenerateDailyReport = viewModel::generateDailyAiReport,
                                    onSaveDailyReport = viewModel::saveDailyReportToCloud,
                                    onOpenUrl = ::openExternalUrl,
                                    dailyReportHistory = dailyReportHistory,
                                    onSelectReportType = viewModel::selectReportType,
                                    onOpenSavedLocalReport = viewModel::openSavedLocalReport,
                                    onOpenFiiDiiDashboard = { pushOverlay(TerminalOverlay.FiiDiiIntel) }
                                )

                                TerminalOverlay.StockScanner -> if (com.example.domain.config.FeatureFlags.stockScannerEnabled) StockScannerScreen(
                                    state = uiState,
                                    onSelectFilter = viewModel::selectStockFilter,
                                    onSearchQueryChange = viewModel::updateStockSearch,
                                    onAddToWatchlist = { stock ->
                                        viewModel.addStockToWatchlist(
                                            symbol = stock.symbol,
                                            displayName = stock.name,
                                            sector = stock.primarySector.titleEn
                                        )
                                    },
                                    onOpenStockAnalysis = { sym -> pushOverlay(TerminalOverlay.StockAnalysis(sym)) },
                                    onTriggerGlobalSearch = viewModel::searchGlobalStocks,
                                    onOpenGlobalSearchOverlay = {
                                        viewModel.searchGlobalStocks(uiState.stockSearchQuery)
                                        pushOverlay(TerminalOverlay.GlobalSearch)
                                    },
                                    onScanIntradayOpportunities = { tf ->
                                        viewModel.scanIntradayStockOpportunities(tf, forceRefresh = true)
                                    }
                                )
                            }
                        } else when (selectedTab) {
                            0 -> DashboardScreen(
                                state = uiState,
                                historyPoints = historyPoints,
                                availableDates = availableDates,
                                onRefresh = { viewModel.refreshAllData(context) },
                                onSelectUniverse = viewModel::selectUniverse,
                                onSelectHistoryDate = viewModel::selectHistoryDate,
                                onNavigateToTab = { tab ->
                                    overlayStack = emptyList()
                                    selectedTab = tab
                                },
                                onAnalyzeNews = { news ->
                                    viewModel.analyzeNewsWithGemini(news)
                                    pushOverlay(TerminalOverlay.GlobalIntel)
                                },
                                onOpenUrl = ::openExternalUrl,
                                onAddToWatchlist = { stock ->
                                    viewModel.addStockToWatchlist(
                                        symbol = stock.symbol,
                                        displayName = stock.name,
                                        sector = stock.primarySector.titleEn
                                    )
                                },
                                onOpenIndexConstituents = { cat -> pushOverlay(TerminalOverlay.IndexConstituents(cat)) },
                                onOpenMarketDecision = { subTab -> pushOverlay(TerminalOverlay.MarketDecision(subTab)) },
                                onOpenFiiDii = { pushOverlay(TerminalOverlay.FiiDiiIntel) },
                                onOpenStockAnalysis = { sym -> pushOverlay(TerminalOverlay.StockAnalysis(sym)) },
                                onOpenCommandCenter = { pushOverlay(TerminalOverlay.CommandCenter) },
                                onOpenTradeConfirmation = { pushOverlay(TerminalOverlay.TradeConfirmOrOptions(0)) },
                                onOpenOptionsChain = { pushOverlay(TerminalOverlay.TradeConfirmOrOptions(1)) },
                                onOpenBreakoutScanner = { pushOverlay(TerminalOverlay.BreakoutOrCalc(0)) },
                                onOpenStopLossCalc = { pushOverlay(TerminalOverlay.BreakoutOrCalc(1)) },
                                onOpenEconomicCalendar = { pushOverlay(TerminalOverlay.CalendarJournalAlerts(0)) },
                                onOpenTradingJournal = { pushOverlay(TerminalOverlay.CalendarJournalAlerts(1)) },
                                onOpenSmartAlerts = { pushOverlay(TerminalOverlay.CalendarJournalAlerts(2)) },
                                onOpenIntradayTips = { pushOverlay(TerminalOverlay.IntradayTipsMonitor(0)) },
                                onOpenLiveMonitor = { pushOverlay(TerminalOverlay.IntradayTipsMonitor(1)) },
                                onOpenGlobalSearch = {
                                    viewModel.searchGlobalStocks("")
                                    pushOverlay(TerminalOverlay.GlobalSearch)
                                },
                                onRefreshNiftySignal = {
                                    viewModel.refreshNiftyOptionSignal(context)
                                }
                            )

                            1 -> BreadthAndSectorsScreen(
                                state = uiState,
                                historyPoints = historyPoints,
                                availableDates = availableDates,
                                onSelectUniverse = viewModel::selectUniverse,
                                onSelectHistoryDate = viewModel::selectHistoryDate,
                                onOpenStockAnalysis = { sym -> pushOverlay(TerminalOverlay.StockAnalysis(sym)) },
                                onOpenIndexConstituents = { cat -> pushOverlay(TerminalOverlay.IndexConstituents(cat)) },
                                onRefresh = { viewModel.refreshMarketData(context) },
                                onEnsureBreadthLoaded = { viewModel.refreshCoreBreadthIfNeeded(context) }
                            )

                            2 -> TradeConfirmationAndOptionsScreen(
                                state = uiState,
                                initialTab = 1,
                                onBack = { selectedTab = 0 },
                                onRefresh = {
                                    viewModel.refreshMarketData(context)
                                    viewModel.refreshUpstoxOptionsIntelligence(forceRefresh = true)
                                },
                                onOpenUrl = ::openExternalUrl,
                                onSelectExpiry = { isBankNifty, exp ->
                                    viewModel.selectOptionsExpiry(isBankNifty, exp)
                                },
                                onSelectSensexExpiry = { exp ->
                                    viewModel.selectSensexOptionsExpiry(exp)
                                },
                                trendSetuContent = {
                                    TrendSetuSection(
                                        chain = uiState.niftyOptionsIntelligence,
                                        onRefreshChain = { viewModel.refreshUpstoxOptionsIntelligence(forceRefresh = true) }
                                    )
                                }
                            )

                            3 -> MarketDecisionMakerScreen(
                                state = uiState,
                                initialSubTab = 0,
                                onBack = { selectedTab = 0 },
                                onRefresh = { viewModel.refreshAllData(context) }
                            )

                            4 -> WatchlistAndSettingsScreen(
                                state = uiState,
                                watchlistState = watchlistState,
                                savedReportsState = savedReportsState,
                                isSignedIn = currentUserId != null,
                                userEmail = userEmail,
                                onAddWatchlistSymbol = { sym, name, sec, notes, t, sl ->
                                    viewModel.addStockToWatchlist(sym, name, sec, notes, t, sl)
                                },
                                onUpdateWatchlistItem = { id, notes, t, sl, alerts ->
                                    viewModel.updateWatchlistNotes(id, notes, t, sl, alerts)
                                },
                                onRemoveWatchlistItem = viewModel::removeFromWatchlist,
                                onDeleteSavedReport = viewModel::deleteSavedReport,
                                onToggleLanguage = viewModel::toggleLanguage,
                                onUpdateAlertSettings = viewModel::updateAlertSettings,
                                onSendTestAlert = { viewModel.sendTestBreakingNotification(context) },
                                onSignInSuccess = onAuthChanged,
                                onSignOut = {
                                    performGoogleSignOut(
                                        credentialManager = credentialManager,
                                        scope = scope,
                                        onSignOutComplete = onSignedOut
                                    )
                                },
                                onOpenStockAnalysis = { sym -> pushOverlay(TerminalOverlay.StockAnalysis(sym)) },
                                onOpenSmartAlerts = { pushOverlay(TerminalOverlay.CalendarJournalAlerts(2)) },
                                categorizedWatchlist = categorizedWatchlist,
                                onAddCategorizedWatchlist = { sym, name, cat, sec, cur, notes ->
                                    viewModel.addToCategorizedWatchlist(
                                        symbol = sym,
                                        displayName = name,
                                        category = cat,
                                        sector = sec,
                                        currencySymbol = cur,
                                        notes = notes
                                    )
                                },
                                onRemoveCategorizedWatchlist = viewModel::removeFromCategorizedWatchlist,
                                iiflSettings = iiflSettings,
                                onSaveIiflBackendConfig = viewModel::saveIiflBackendConfig,
                                onTestIiflBackendConnection = viewModel::testIiflBackendConnection,
                                onSyncIiflContractMaster = { viewModel.syncIiflInstrumentMaster() },
                                onSaveUpstoxToken = viewModel::saveUpstoxAnalyticsToken,
                                onClearUpstoxToken = viewModel::clearUpstoxAnalyticsToken,
                                onReconnectUpstox = viewModel::reconnectUpstoxFeed,
                                onOpenLiveDiagnostics = { pushOverlay(TerminalOverlay.LiveDiagnostics) },
                                onSyncUpstoxInstrumentMaster = { viewModel.syncUpstoxInstrumentMaster(force = true) }
                            )

                            5 -> IntradayTipsAndLiveMonitorScreen(
                                state = uiState,
                                liveTrades = liveMonitoredTrades,
                                analytics = liveTradeHistoryAnalytics,
                                initialTab = 0,
                                onBack = { selectedTab = 0 },
                                onRefresh = {
                                    viewModel.refreshMarketData(context)
                                    viewModel.refreshIntradayTipsCharts(context, force = true)
                                },
                                onOpenStockAnalysis = { sym -> pushOverlay(TerminalOverlay.StockAnalysis(sym)) },
                                onTrackTipLive = viewModel::trackTipInLiveMonitor,
                                onCloseLiveTrade = { trade -> viewModel.closeLiveMonitoredTrade(trade) },
                                onDeleteLiveTrade = viewModel::deleteLiveMonitoredTrade,
                                onRefreshActiveTrades = { viewModel.refreshActiveMonitoredTrades(context, force = true) },
                                onSelectTimeframe = { tf -> viewModel.selectTipsTimeframe(tf, context) },
                                onToggleAlerts = viewModel::toggleIntradaySignalAlerts,
                                onEnsureTipsChartsLoaded = { viewModel.refreshIntradayTipsCharts(context, force = false) },
                                onOpenTipChart = { tip -> pushOverlay(TerminalOverlay.StockAnalysis(tip.symbol, tip)) }
                            )

                            else -> WatchlistAndSettingsScreen(
                                state = uiState,
                                watchlistState = watchlistState,
                                savedReportsState = savedReportsState,
                                isSignedIn = currentUserId != null,
                                userEmail = userEmail,
                                onAddWatchlistSymbol = { sym, name, sec, notes, t, sl ->
                                    viewModel.addStockToWatchlist(sym, name, sec, notes, t, sl)
                                },
                                onUpdateWatchlistItem = { id, notes, t, sl, alerts ->
                                    viewModel.updateWatchlistNotes(id, notes, t, sl, alerts)
                                },
                                onRemoveWatchlistItem = viewModel::removeFromWatchlist,
                                onDeleteSavedReport = viewModel::deleteSavedReport,
                                onToggleLanguage = viewModel::toggleLanguage,
                                onUpdateAlertSettings = viewModel::updateAlertSettings,
                                onSendTestAlert = { viewModel.sendTestBreakingNotification(context) },
                                onSignInSuccess = onAuthChanged,
                                onSignOut = {
                                    performGoogleSignOut(
                                        credentialManager = credentialManager,
                                        scope = scope,
                                        onSignOutComplete = onSignedOut
                                    )
                                },
                                onOpenStockAnalysis = { sym -> pushOverlay(TerminalOverlay.StockAnalysis(sym)) },
                                onOpenSmartAlerts = { pushOverlay(TerminalOverlay.CalendarJournalAlerts(2)) },
                                categorizedWatchlist = categorizedWatchlist,
                                onAddCategorizedWatchlist = { sym, name, cat, sec, cur, notes ->
                                    viewModel.addToCategorizedWatchlist(
                                        symbol = sym,
                                        displayName = name,
                                        category = cat,
                                        sector = sec,
                                        currencySymbol = cur,
                                        notes = notes
                                    )
                                },
                                onRemoveCategorizedWatchlist = viewModel::removeFromCategorizedWatchlist,
                                iiflSettings = iiflSettings,
                                onSaveIiflBackendConfig = viewModel::saveIiflBackendConfig,
                                onTestIiflBackendConnection = viewModel::testIiflBackendConnection,
                                onSyncIiflContractMaster = { viewModel.syncIiflInstrumentMaster() },
                                onSaveUpstoxToken = viewModel::saveUpstoxAnalyticsToken,
                                onClearUpstoxToken = viewModel::clearUpstoxAnalyticsToken,
                                onReconnectUpstox = viewModel::reconnectUpstoxFeed,
                                onOpenLiveDiagnostics = { pushOverlay(TerminalOverlay.LiveDiagnostics) },
                                onSyncUpstoxInstrumentMaster = { viewModel.syncUpstoxInstrumentMaster(force = true) }
                            )
                        }
                    }
                }
            }
        }
    }
}
