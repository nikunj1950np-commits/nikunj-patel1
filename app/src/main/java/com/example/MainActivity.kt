package com.example

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.CandlestickChart
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Translate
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.data.firebase.UserCloudRepository
import com.example.data.firebase.configureAppCheck
import com.example.data.local.MarketHistoryDatabase
import com.example.domain.model.AppLanguage
import com.example.domain.model.IndexListCategory
import com.example.ui.auth.AuthScreen
import com.example.ui.auth.performGoogleSignOut
import com.example.ui.screens.BreadthAndSectorsScreen
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.FiiDiiIntelligenceScreen
import com.example.ui.screens.GlobalIntelScreen
import com.example.ui.screens.IndexConstituentsScreen
import com.example.ui.screens.MarketDecisionMakerScreen
import com.example.ui.screens.StockDeepAnalysisScreen
import com.example.ui.screens.StockScannerScreen
import com.example.ui.screens.WatchlistAndSettingsScreen
import com.example.ui.theme.CarbonSurface
import com.example.ui.theme.IndiaUsWatchTheme
import com.example.ui.theme.ObsidianCanvas
import com.example.ui.theme.SaffronAmber
import com.example.ui.theme.TelemetryCyan
import com.example.ui.theme.TelemetryCyanBg
import com.example.ui.viewmodel.MarketTerminalViewModel
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore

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
                    AppAuthGate()
                }
            }
        }
    }
}

@Composable
private fun AppAuthGate() {
    var currentUser by remember { mutableStateOf(Firebase.auth.currentUser) }
    var continueMarketPreview by rememberSaveable { mutableStateOf(false) }

    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            currentUser = auth.currentUser
        }
        Firebase.auth.addAuthStateListener(listener)
        onDispose { Firebase.auth.removeAuthStateListener(listener) }
    }

    val user = currentUser
    if (user == null && !continueMarketPreview) {
        AuthScreen(
            onAuthSuccess = { currentUser = Firebase.auth.currentUser },
            onContinueMarketOnly = { continueMarketPreview = true }
        )
    } else {
        val sessionKey = user?.uid ?: "preview_market_only"
        key(sessionKey) {
            IndiaUsWatchTerminalHost(
                currentUserId = user?.uid,
                userEmail = user?.email,
                onAuthChanged = { currentUser = Firebase.auth.currentUser },
                onSignedOut = {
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
    TerminalTab(0, "Terminal", "टर्मिनल", Icons.Default.Dashboard, "nav_terminal"),
    TerminalTab(1, "Breadth", "ब्रेड्थ", Icons.Default.Analytics, "nav_breadth"),
    TerminalTab(2, "Scanner", "स्कैनर", Icons.Default.CandlestickChart, "nav_scanner"),
    TerminalTab(3, "Intel", "ग्लोबल", Icons.Default.Public, "nav_intel"),
    TerminalTab(4, "Watch", "वॉचलिस्ट", Icons.Default.Bookmark, "nav_watchlist")
)

private sealed interface TerminalOverlay {
    data class IndexConstituents(val category: IndexListCategory) : TerminalOverlay
    data class StockAnalysis(val symbol: String) : TerminalOverlay
    data class MarketDecision(val initialSubTab: Int = 0) : TerminalOverlay
    data object FiiDiiIntel : TerminalOverlay
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun IndiaUsWatchTerminalHost(
    currentUserId: String?,
    userEmail: String?,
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
                val cloudRepo = if (currentUserId != null) {
                    val dbId = app.getString(R.string.firestore_database_id)
                    val firestore = FirebaseFirestore.getInstance(dbId)
                    UserCloudRepository(firestore)
                } else {
                    null
                }
                val historyDao = MarketHistoryDatabase.getInstance(app).marketHistoryDao()
                MarketTerminalViewModel(
                    currentUserId = currentUserId,
                    cloudRepository = cloudRepo,
                    historyDao = historyDao
                )
            }
        }
    )

    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val watchlistState by viewModel.watchlistState.collectAsStateWithLifecycle()
    val savedReportsState by viewModel.savedReportsState.collectAsStateWithLifecycle()
    val historyPoints by viewModel.historicalBreadthPoints.collectAsStateWithLifecycle()
    val availableDates by viewModel.availableBreadthDates.collectAsStateWithLifecycle()
    val historicalNews by viewModel.historicalNewsImpact.collectAsStateWithLifecycle()
    val fiiDiiHistory by viewModel.fiiDiiHistory.collectAsStateWithLifecycle()
    val dailyReportHistory by viewModel.dailyReportHistory.collectAsStateWithLifecycle()

    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var overlayStack by remember { mutableStateOf<List<TerminalOverlay>>(emptyList()) }
    val activeOverlay = overlayStack.lastOrNull()
    val snackbarHostState = remember { SnackbarHostState() }
    val isHindi = uiState.language == AppLanguage.HI

    fun pushOverlay(overlay: TerminalOverlay) {
        if (overlay is TerminalOverlay.StockAnalysis) {
            viewModel.loadStockDeepAnalysis(overlay.symbol)
        }
        overlayStack = overlayStack + overlay
    }

    fun popOverlay() {
        if (overlayStack.isNotEmpty()) {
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
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "India-US Watch",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "  2.0",
                                style = MaterialTheme.typography.labelLarge,
                                color = SaffronAmber
                            )
                        }
                    },
                    actions = {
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
                    NavigationBar(
                        containerColor = CarbonSurface,
                        windowInsets = WindowInsets.navigationBars
                    ) {
                        terminalTabs.forEach { tab ->
                            NavigationBarItem(
                                selected = activeOverlay == null && selectedTab == tab.index,
                                onClick = {
                                    overlayStack = emptyList()
                                    selectedTab = tab.index
                                },
                                icon = { Icon(tab.icon, contentDescription = tab.labelEn) },
                                label = {
                                    Text(
                                        text = if (isHindi) tab.labelHi else tab.labelEn,
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = TelemetryCyan,
                                    selectedTextColor = TelemetryCyan,
                                    indicatorColor = TelemetryCyanBg
                                ),
                                modifier = Modifier.testTag(tab.tag)
                            )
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
                                    onRefresh = { viewModel.loadStockDeepAnalysis(activeOverlay.symbol, uiState.selectedStockTimeframe) },
                                    onAddToWatchlist = { sym, name, sec ->
                                        viewModel.addStockToWatchlist(sym, name, sec)
                                    },
                                    onOpenUrl = ::openExternalUrl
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
                            }
                        } else when (selectedTab) {
                            0 -> DashboardScreen(
                                state = uiState,
                                historyPoints = historyPoints,
                                availableDates = availableDates,
                                onRefresh = { viewModel.refreshAllData(context) },
                                onSelectUniverse = viewModel::selectUniverse,
                                onSelectHistoryDate = viewModel::selectHistoryDate,
                                onNavigateToTab = { selectedTab = it },
                                onAnalyzeNews = { news ->
                                    selectedTab = 3
                                    viewModel.analyzeNewsWithGemini(news)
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
                                onOpenStockAnalysis = { sym -> pushOverlay(TerminalOverlay.StockAnalysis(sym)) }
                            )

                            1 -> BreadthAndSectorsScreen(
                                state = uiState,
                                historyPoints = historyPoints,
                                availableDates = availableDates,
                                onSelectUniverse = viewModel::selectUniverse,
                                onSelectHistoryDate = viewModel::selectHistoryDate
                            )

                            2 -> StockScannerScreen(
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
                                onOpenStockAnalysis = { sym -> pushOverlay(TerminalOverlay.StockAnalysis(sym)) }
                            )

                            3 -> GlobalIntelScreen(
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
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}
