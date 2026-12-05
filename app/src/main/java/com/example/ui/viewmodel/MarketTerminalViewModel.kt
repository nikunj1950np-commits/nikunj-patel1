package com.example.ui.viewmodel

import android.content.Context
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.awaitAll
import com.example.data.ai.MarketAiRepository
import com.example.data.ai.PlaceholderMarketAiRepository
import com.example.data.firebase.SavedAiReportDoc
import com.example.data.firebase.UserCloudRepository
import com.example.data.firebase.WatchlistStockDoc
import com.example.data.firebase.toSafeLanguage
import com.example.data.local.BreadthSnapshotEntity
import com.example.data.local.CategorizedWatchlistEntity
import com.example.data.local.ChartPriceLevelEntity
import com.example.data.local.DailyReportHistoryEntity
import com.example.data.local.FiiDiiHistoryEntity
import com.example.data.local.LiveMonitoredTradeEntity
import com.example.data.local.MarketHistoryDao
import com.example.data.local.NewsImpactHistoryEntity
import com.example.data.local.SectorSnapshotEntity
import com.example.data.local.SmartAlertEntity
import com.example.data.local.TradingJournalEntity
import com.example.data.remote.ConfigurableBrokerAdapter
import com.example.data.remote.FreePublicMarketDataProvider
import com.example.data.remote.MarketDataProvider
import com.example.data.remote.MarketFeedBundle
import com.example.data.remote.OfficialNewsRssService
import com.example.data.remote.iifl.IiflBackendSettings
import com.example.data.remote.iifl.IiflBackendUrlValidation
import com.example.data.remote.iifl.IiflConnectionState
import com.example.data.remote.iifl.IiflExchangeSegment
import com.example.data.remote.iifl.IiflIntegrationTelemetry
import com.example.data.remote.iifl.IiflReadOnlyRepository
import com.example.data.remote.iifl.IiflResult
import com.example.domain.engine.AdvancedMacroBiasEngine
import com.example.domain.engine.AdvancedMarketScannerEngine
import com.example.domain.engine.AdvancedOptionsIntelligenceEngine
import com.example.domain.engine.AdvancedTradingEngine
import com.example.domain.engine.BacktestValidationEngine
import com.example.domain.engine.IntradaySuiteEngine
import com.example.domain.engine.MarketAnalyticsEngine
import com.example.domain.engine.MarketBiasAssessment
import com.example.domain.engine.MarketDecisionEngine
import com.example.domain.engine.MarketSessionEngine
import com.example.domain.engine.NiftyOptionSignalEngine
import com.example.domain.engine.OhlcvBar
import com.example.domain.engine.OptionsAnalysisSummary
import com.example.domain.engine.ScannerSetupResult
import com.example.domain.engine.StockDeepAnalysisEngine
import com.example.domain.model.ApiConnectionStatus
import com.example.domain.model.AppLanguage
import com.example.domain.model.BacktestValidationResult
import com.example.domain.model.BreakoutScannerItem
import com.example.domain.model.CategorizedWatchlistItem
import com.example.domain.model.ChartPriceLevel
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.CommandCenterSnapshot
import com.example.domain.model.DailyMarketReport
import com.example.domain.model.DailyReportType
import com.example.domain.model.DataStatus
import com.example.domain.model.DerivativesChainSnapshot
import com.example.domain.model.EconomicCalendarEvent
import com.example.domain.model.FiiDiiAiInterpretation
import com.example.domain.model.FiiDiiDerivativesData
import com.example.domain.model.FiiDiiFlowData
import com.example.domain.model.FiiDiiHistoryPoint
import com.example.domain.model.GlobalSearchSuggestion
import com.example.domain.model.HistoricalBreadthPoint
import com.example.domain.model.IndexQuote
import com.example.domain.model.IntradaySignal
import com.example.domain.model.IntradayTipAction
import com.example.domain.model.IntradayTipSignal
import com.example.domain.model.LiveMonitoredTrade
import com.example.domain.model.LiveTradeAlertEvent
import com.example.domain.model.LiveTradeHistoryAnalytics
import com.example.domain.model.LiveTradeStatus
import com.example.domain.model.MacroQuote
import com.example.domain.model.MarketBreadthSummary
import com.example.domain.model.MarketCondition
import com.example.domain.model.MarketDecisionSnapshot
import com.example.domain.model.MarketSessionStatus
import com.example.domain.model.MarketStrengthAssessment
import com.example.domain.model.MarketUniverse
import com.example.domain.model.NewsCountry
import com.example.domain.model.NewsImpactAnalysis
import com.example.domain.model.NewsSentiment
import com.example.domain.model.NiftySignalResult
import com.example.domain.model.NseSector
import com.example.domain.model.OfficialNewsItem
import com.example.domain.model.SectorMetrics
import com.example.domain.model.SectorRotationIntelligence
import com.example.domain.model.SectorRotationSummary
import com.example.domain.model.SmartAlertItem
import com.example.domain.model.SmartAlertRuleType
import com.example.domain.model.StockDeepAnalysis
import com.example.domain.model.StockFilterType
import com.example.domain.model.StockOptionsChainData
import com.example.domain.model.StockQuote
import com.example.domain.model.StockTechnicals
import com.example.domain.model.TrackingDimension
import com.example.domain.model.TradeConfirmationResult
import com.example.domain.model.TradingJournalAnalytics
import com.example.domain.model.TradingJournalItem
import com.example.domain.model.UniverseDetailedBreadth
import com.example.domain.model.WatchlistCategory
import com.example.data.remote.upstox.AggregatedTimeframeSnapshot
import com.example.data.remote.upstox.CandleOrigin
import com.example.data.remote.upstox.CandleSeriesStatus
import com.example.data.remote.upstox.InMemoryUpstoxTokenStorage
import com.example.data.remote.upstox.UpstoxConnectionState
import com.example.data.remote.upstox.UpstoxFeedMode
import com.example.data.remote.upstox.UpstoxInstrumentMapping
import com.example.data.remote.upstox.UpstoxInstrumentMasterManager
import com.example.data.remote.upstox.UpstoxInstrumentMasterParser
import com.example.data.remote.upstox.UpstoxMasterSyncResult
import com.example.data.remote.upstox.UpstoxRegistrySyncState
import com.example.data.remote.upstox.UpstoxSubscriptionDiagnostics
import com.example.data.remote.upstox.UpstoxSubscriptionManager
import com.example.data.remote.upstox.UpstoxSubscriptionPriority
import com.example.data.remote.upstox.UpstoxTick
import com.example.data.remote.upstox.UpstoxTokenStorage
import com.example.data.remote.upstox.UpstoxV3MarketDataClient
import com.example.domain.engine.NseUniverseRegistry
import com.example.util.BreakingNewsNotifier
import com.google.firebase.firestore.FirebaseFirestoreException
import java.util.Calendar
import java.util.TimeZone
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

sealed interface AsyncPanelState<out T> {
    data object Idle : AsyncPanelState<Nothing>
    data object Loading : AsyncPanelState<Nothing>
    data class Success<T>(val data: T) : AsyncPanelState<T>
    data class Error(val message: String) : AsyncPanelState<Nothing>
}

data class TerminalUiState(
    val language: AppLanguage = AppLanguage.EN,
    val isRefreshingMarket: Boolean = true,
    val isRefreshingNews: Boolean = true,
    val connectionStatus: ApiConnectionStatus = ApiConnectionStatus.SYNCING,
    val providerName: String = "Upstox V3 Market Data Feed",
    val brokerAdapterConfigured: Boolean = false,
    val upstoxTokenConfigured: Boolean = false,
    val upstoxConnectionState: UpstoxConnectionState = UpstoxConnectionState.DISCONNECTED,
    val upstoxLastTickMs: Long = 0L,
    val upstoxTickAgeSeconds: Long? = null,
    val upstoxDecodedTickCount: Long = 0L,
    val upstoxNiftyLtp: Double? = null,
    val upstoxBankNiftyLtp: Double? = null,
    val upstoxNifty3mStatus: CandleSeriesStatus = CandleSeriesStatus.UNAVAILABLE,
    val upstoxNifty15mStatus: CandleSeriesStatus = CandleSeriesStatus.UNAVAILABLE,
    val upstoxNifty3mClosedCount: Int = 0,
    val upstoxNifty15mClosedCount: Int = 0,
    val upstoxNifty3mIncompleteCount: Int = 0,
    val upstoxNifty15mIncompleteCount: Int = 0,
    val upstoxCandleOriginLabel: String = CandleOrigin.LOCALLY_AGGREGATED_UPSTOX_TICKS.labelEn,
    val upstoxReconnectAttempts: Int = 0,
    val upstoxLastError: String? = null,
    val upstoxRegistrySync: UpstoxRegistrySyncState = UpstoxRegistrySyncState(),
    val upstoxConfirmedIndexKeys: Map<String, String> = emptyMap(),
    val upstoxSubscriptionDiagnostics: UpstoxSubscriptionDiagnostics = UpstoxSubscriptionDiagnostics(),
    val statusDetail: String = "Awaiting Upstox V3 feed & official NSE / RSS checks...",
    val lastSyncEpochMs: Long = 0L,

    // Module 2: Market Breadth & Sector Scanner
    val indices: Map<String, IndexQuote> = emptyMap(),
    val macroQuotes: List<MacroQuote> = emptyList(),
    val allStockQuotes: Map<String, StockQuote> = emptyMap(),
    val selectedUniverse: MarketUniverse = MarketUniverse.NIFTY_50,
    val breadthByUniverse: Map<MarketUniverse, MarketBreadthSummary> = emptyMap(),
    val marketAssessment: MarketStrengthAssessment = MarketStrengthAssessment(
        condition = MarketCondition.NEUTRAL,
        headlineEn = "Syncing Verified Market Breadth...",
        headlineHi = "सत्यापित मार्केट ब्रेड्थ सिंक हो रहा है...",
        explanationEn = "Loading real NSE index & constituent quotes.",
        explanationHi = "वास्तविक NSE इंडेक्स और शेयर डेटा लोड हो रहा है।",
        niftyChangePct = null,
        advancingPct = 0.0,
        decliningPct = 0.0,
        trackedStocksCount = 0
    ),
    val sectorMetrics: List<SectorMetrics> = emptyList(),
    val sectorRotation: SectorRotationSummary? = null,
    val intradaySignals: List<IntradaySignal> = emptyList(),
    val selectedStockFilter: StockFilterType = StockFilterType.TOP_20_GAINERS,
    val stockSearchQuery: String = "",
    val fiiDiiFlow: FiiDiiFlowData? = null,

    // Historical breadth comparison
    val selectedHistoryDate: String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()),
    val openingBreadthToday: BreadthSnapshotEntity? = null,
    val previousDayBreadth: BreadthSnapshotEntity? = null,

    // Module 1: India-US Global Intelligence & Official News
    val officialNews: List<OfficialNewsItem> = emptyList(),
    val newsActiveSources: Int = 0,
    val newsTotalSources: Int = 8,
    val newsError: String? = null,
    val selectedCountryFilter: NewsCountry = NewsCountry.ALL,
    val selectedDimensionFilter: TrackingDimension? = null,
    val selectedSectorNewsFilter: NseSector? = null,
    val newsDateFilter: String = "",
    val newsSearchQuery: String = "",

    // AI States
    val newsAnalysisState: AsyncPanelState<NewsImpactAnalysis> = AsyncPanelState.Idle,
    val dailyReportState: AsyncPanelState<DailyMarketReport> = AsyncPanelState.Idle,
    val selectedReportType: DailyReportType = MarketTerminalViewModel.defaultReportTypeForIstClock(),

    // Master Upgrade Modules 1, 2, 4, 5, 8
    val marketDecision: MarketDecisionSnapshot? = null,
    val indexDailyBars: Map<String, List<OhlcvBar>> = emptyMap(),
    val niftyDerivatives: DerivativesChainSnapshot? = null,
    val bankNiftyDerivatives: DerivativesChainSnapshot? = null,
    val fiiDiiDerivatives: FiiDiiDerivativesData? = null,
    val finniftyDerivatives: DerivativesChainSnapshot? = null,
    val fiiDiiInterpretationState: AsyncPanelState<FiiDiiAiInterpretation> = AsyncPanelState.Idle,
    val backtestResults: Map<String, BacktestValidationResult> = emptyMap(),
    val activeStockSymbol: String? = null,
    val selectedStockTimeframe: ChartTimeframe = ChartTimeframe.M15,
    val stockAnalysisState: AsyncPanelState<StockDeepAnalysis> = AsyncPanelState.Idle,

    // GLOBALMARKET IQ Intraday Trading Suite (Modules 11–19)
    val tradeConfirmations: List<TradeConfirmationResult> = emptyList(),
    val breakoutItems: List<BreakoutScannerItem> = emptyList(),
    val sectorRotationIntel: SectorRotationIntelligence = SectorRotationIntelligence(
        niftyChangePct = null,
        rankedSectors = emptyList(),
        strongestThree = emptyList(),
        weakestThree = emptyList(),
        aiSummaryEn = "Syncing NSE sector relative strength vs Nifty 50...",
        aiSummaryHi = "निफ्टी 50 के मुकाबले सेक्टर स्ट्रेंथ लोड हो रही है..."
    ),
    val economicCalendar: List<EconomicCalendarEvent> = emptyList(),
    val commandCenter: CommandCenterSnapshot? = null,

    // Advanced Trading Terminal Upgrade State
    val marketSession: MarketSessionStatus = MarketSessionEngine.evaluateSession(),
    val intradayTips: List<IntradayTipSignal> = emptyList(),
    val selectedTipsTimeframe: ChartTimeframe = ChartTimeframe.M15,
    val isLoadingTipsCharts: Boolean = false,
    val intradaySignalAlertsEnabled: Boolean = true,
    val activeChartTipSignal: IntradayTipSignal? = null,
    val detailedBreadthByUniverse: Map<MarketUniverse, UniverseDetailedBreadth> = emptyMap(),
    val globalSearchQuery: String = "",
    val globalSearchResults: List<GlobalSearchSuggestion> = emptyList(),
    val isSearchingGlobal: Boolean = false,
    val activeStockOptionsChain: AsyncPanelState<StockOptionsChainData> = AsyncPanelState.Idle,
    val liveTradeAlerts: List<LiveTradeAlertEvent> = emptyList(),

    // Phase 1 & 2 Reliability & Active Trade Fast-Monitoring Telemetry
    val isBreadthUsingCachedData: Boolean = false,
    val retryAttempt: Int = 0,
    val isRefreshingActiveTrades: Boolean = false,
    val lastActiveTradeSyncEpochMs: Long = 0L,
    val activeTradeFeedStatus: DataStatus = DataStatus.UNAVAILABLE,
    val activeTradeFeedSource: String = "",

    // Alert Preferences
    val breakingAlertsEnabled: Boolean = true,
    val divergenceAlertsEnabled: Boolean = true,

    // IIFL Read-Only Backend Integration Telemetry (Zero secrets in APK, Read-Only)
    val iiflTelemetry: IiflIntegrationTelemetry = IiflIntegrationTelemetry(),

    // AI Feature Status
    val aiPlaceholderNotice: Boolean = false,

    // Phase 3A: Advanced Intraday & Swing Scanner Setups
    val advancedIntradaySetups: List<ScannerSetupResult> = emptyList(),
    val advancedSwingSetups: List<ScannerSetupResult> = emptyList(),

    // Phase 3B: Advanced Options Intelligence Summaries
    val optionsIntelligenceSummary: OptionsAnalysisSummary? = null,

    // Phase 3C: Advanced Macro Bias Assessment
    val marketBiasAssessment: MarketBiasAssessment? = null,

    // NIFTY 50 Intraday CE/PE Signal Engine
    val niftySignalResult: NiftySignalResult? = null,

    // Transient UI Banner / Snackbar feedback
    val userMessage: String? = null
)

@OptIn(ExperimentalCoroutinesApi::class)
class MarketTerminalViewModel(
    private val currentUserId: String?,
    private val cloudRepository: UserCloudRepository?,
    private val historyDao: MarketHistoryDao,
    private val marketProvider: MarketDataProvider = FreePublicMarketDataProvider(),
    private val newsService: OfficialNewsRssService = OfficialNewsRssService(),
    private val aiService: MarketAiRepository = PlaceholderMarketAiRepository(),
    private val brokerAdapter: ConfigurableBrokerAdapter = ConfigurableBrokerAdapter(),
    private val iiflRepository: IiflReadOnlyRepository? = null,
    private val upstoxTokenStorage: UpstoxTokenStorage = InMemoryUpstoxTokenStorage(),
    private val upstoxClient: UpstoxV3MarketDataClient = UpstoxV3MarketDataClient(tokenStorage = upstoxTokenStorage),
    private val upstoxInstrumentManager: UpstoxInstrumentMasterManager? = null
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        TerminalUiState(
            brokerAdapterConfigured = brokerAdapter.isConfigured() || (iiflRepository?.isBackendUrlValid() == true) || upstoxClient.isConfigured(),
            upstoxTokenConfigured = upstoxTokenStorage.isTokenConfigured(),
            aiPlaceholderNotice = aiService.isPlaceholderMode,
            iiflTelemetry = iiflRepository?.telemetry?.value ?: IiflIntegrationTelemetry()
        )
    )
    val uiState: StateFlow<TerminalUiState> = _uiState.asStateFlow()

    val iiflSettings: StateFlow<IiflBackendSettings> =
        iiflRepository?.settings ?: MutableStateFlow(IiflBackendSettings()).asStateFlow()

    private val _historyQueryTrigger = MutableStateFlow(
        MarketUniverse.NIFTY_50.id to todayDateStr()
    )

    // Two-tier Flow error unwrapping for Firestore streams — strictly gated behind Google Sign-In
    val watchlistState: StateFlow<AsyncPanelState<List<WatchlistStockDoc>>> =
        if (currentUserId != null && cloudRepository != null) {
            cloudRepository.observeWatchlist(currentUserId)
                .map<List<WatchlistStockDoc>, AsyncPanelState<List<WatchlistStockDoc>>> {
                    AsyncPanelState.Success(it)
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val root = firestoreError ?: error
                    Log.w(TAG, "Watchlist stream error", root)
                    emit(AsyncPanelState.Error(root.message ?: "Failed to sync watchlist"))
                }
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), AsyncPanelState.Loading)
        } else {
            flowOf<AsyncPanelState<List<WatchlistStockDoc>>>(AsyncPanelState.Idle)
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), AsyncPanelState.Idle)
        }

    val savedReportsState: StateFlow<AsyncPanelState<List<SavedAiReportDoc>>> =
        if (currentUserId != null && cloudRepository != null) {
            cloudRepository.observeSavedReports(currentUserId)
                .map<List<SavedAiReportDoc>, AsyncPanelState<List<SavedAiReportDoc>>> {
                    AsyncPanelState.Success(it)
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val root = firestoreError ?: error
                    Log.w(TAG, "Saved reports stream error", root)
                    emit(AsyncPanelState.Error(root.message ?: "Failed to load saved reports"))
                }
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), AsyncPanelState.Loading)
        } else {
            flowOf<AsyncPanelState<List<SavedAiReportDoc>>>(AsyncPanelState.Idle)
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), AsyncPanelState.Idle)
        }

    val historicalBreadthPoints: StateFlow<List<HistoricalBreadthPoint>> =
        _historyQueryTrigger
            .flatMapLatest { (universeId, dateStr) ->
                historyDao.observeBreadthForDate(universeId, dateStr).map { entities ->
                    entities.map {
                        HistoricalBreadthPoint(
                            label = it.timeLabel,
                            timestampEpochMs = it.timestampEpochMs,
                            advancing = it.advancing,
                            declining = it.declining,
                            unchanged = it.unchanged,
                            adRatio = it.adRatio,
                            indexChangePct = it.indexChangePct
                        )
                    }
                }
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val availableBreadthDates: StateFlow<List<String>> =
        historyDao.observeAvailableBreadthDates()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), listOf(todayDateStr()))

    val historicalNewsImpact: StateFlow<List<NewsImpactHistoryEntity>> =
        historyDao.observeNewsImpactHistory()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val fiiDiiHistory: StateFlow<List<FiiDiiHistoryPoint>> =
        historyDao.observeFiiDiiHistory()
            .map { rows ->
                rows.map { r ->
                    FiiDiiHistoryPoint(
                        dateStr = r.dateStr,
                        fiiBuyCrore = r.fiiBuyCrore,
                        fiiSellCrore = r.fiiSellCrore,
                        fiiNetCrore = r.fiiNetCrore,
                        diiBuyCrore = r.diiBuyCrore,
                        diiSellCrore = r.diiSellCrore,
                        diiNetCrore = r.diiNetCrore,
                        dataStatus = DataStatus.entries.firstOrNull { it.name == r.dataStatus } ?: DataStatus.EOD
                    )
                }
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val dailyReportHistory: StateFlow<List<DailyMarketReport>> =
        historyDao.observeDailyReportHistory()
            .map { rows -> rows.map { it.toDomainReport() } }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val tradingJournalEntries: StateFlow<List<TradingJournalItem>> =
        historyDao.observeTradingJournal()
            .map { rows ->
                rows.map { r ->
                    val riskPerUnit = kotlin.math.abs(r.entryPrice - r.stopLoss)
                    val rr = if (riskPerUnit > 0.0 && r.quantity > 0) {
                        (r.profitLossInr / (riskPerUnit * r.quantity))
                    } else null
                    TradingJournalItem(
                        id = r.id,
                        instrument = r.instrument,
                        side = r.side,
                        entryPrice = r.entryPrice,
                        exitPrice = r.exitPrice,
                        stopLoss = r.stopLoss,
                        targetPrice = r.targetPrice,
                        quantity = r.quantity,
                        profitLossInr = r.profitLossInr,
                        achievedRR = rr,
                        tradeDate = r.tradeDate,
                        strategy = r.strategy,
                        tradeReason = r.tradeReason,
                        createdAtEpochMs = r.createdAtEpochMs
                    )
                }
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val tradingJournalAnalytics: StateFlow<TradingJournalAnalytics> =
        tradingJournalEntries
            .map { IntradaySuiteEngine.analyzeTradingJournal(it) }
            .stateIn(
                viewModelScope,
                SharingStarted.WhileSubscribed(5000L),
                IntradaySuiteEngine.analyzeTradingJournal(emptyList())
            )

    val smartAlerts: StateFlow<List<SmartAlertItem>> =
        historyDao.observeSmartAlerts()
            .map { rows ->
                rows.map { r ->
                    SmartAlertItem(
                        id = r.id,
                        instrument = r.instrument,
                        displayLabel = r.displayLabel,
                        ruleType = SmartAlertRuleType.entries.firstOrNull { it.name == r.ruleType }
                            ?: SmartAlertRuleType.PRICE_ABOVE,
                        thresholdValue = r.thresholdValue,
                        isEnabled = r.isEnabled,
                        lastTriggeredEpochMs = r.lastTriggeredEpochMs,
                        lastTriggeredSummary = r.lastTriggeredSummary,
                        createdAtEpochMs = r.createdAtEpochMs
                    )
                }
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val liveMonitoredTrades: StateFlow<List<LiveMonitoredTrade>> =
        historyDao.observeLiveMonitoredTrades()
            .map { rows -> rows.map { it.toDomainTrade() } }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val liveTradeHistoryAnalytics: StateFlow<LiveTradeHistoryAnalytics> =
        liveMonitoredTrades
            .map { AdvancedTradingEngine.computeLiveTradeHistoryAnalytics(it) }
            .stateIn(
                viewModelScope,
                SharingStarted.WhileSubscribed(5000L),
                AdvancedTradingEngine.computeLiveTradeHistoryAnalytics(emptyList())
            )

    val categorizedWatchlist: StateFlow<List<CategorizedWatchlistItem>> =
        historyDao.observeCategorizedWatchlist()
            .map { rows ->
                rows.map { r ->
                    CategorizedWatchlistItem(
                        id = r.id,
                        symbol = r.symbol,
                        shortSymbol = r.shortSymbol,
                        displayName = r.displayName,
                        category = WatchlistCategory.entries.firstOrNull { it.id == r.category }
                            ?: WatchlistCategory.INTRADAY,
                        sector = r.sector,
                        currencySymbol = r.currencySymbol,
                        notes = r.notes,
                        addedAtEpochMs = r.addedAtEpochMs
                    )
                }
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    private val _activeChartSymbol = MutableStateFlow("")
    val activeChartPriceLevels: StateFlow<List<ChartPriceLevel>> =
        _activeChartSymbol
            .flatMapLatest { sym ->
                if (sym.isBlank()) {
                    flowOf(emptyList())
                } else {
                    historyDao.observeChartPriceLevels(sym).map { rows ->
                        rows.map { r ->
                            ChartPriceLevel(
                                id = r.id,
                                symbol = r.symbol,
                                price = r.price,
                                label = r.label,
                                createdAtEpochMs = r.createdAtEpochMs
                            )
                        }
                    }
                }
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    private var openingLeaderSector: NseSector? = null
    private var previousSectorPctMap: Map<NseSector, Double> = emptyMap()
    private var lastBreadthSnapshotSavedMs: Long = 0L
    private var lastSectorSnapshotSavedMs: Long = 0L
    private var lastAlertedDivergenceState: MarketCondition? = null
    private var lastAutoIntradayReportMs: Long = 0L
    private var lastCoreBreadthRetryMs: Long = 0L
    private var lastActiveTradePollMs: Long = 0L
    private var globalSearchJob: kotlinx.coroutines.Job? = null
    private var marketRetryAttempt: Int = 0
    private var marketBackoffRetryJob: kotlinx.coroutines.Job? = null
    private var isForeground = true
    private var lastMarketRefreshMs: Long = 0L
    private val refreshMutex = Mutex()

    private val upstoxKeyToAppSymbol = ConcurrentHashMap<String, String>()
    private val appSymbolToUpstoxKey = ConcurrentHashMap<String, String>()
    private val upstoxKeyDisplayName = ConcurrentHashMap<String, String>()
    private val searchSelectedUpstoxKeys = LinkedHashSet<String>()
    private var activeChartUpstoxKey: String? = null
    private var lastNiftyEvalTickTs: Long = -1L
    private var lastNiftyEvalLtp: Double = -1.0
    private var lastNiftyEvalConnState: UpstoxConnectionState? = null
    private var lastNiftyEval3mSig: String = ""
    private var lastNiftyEval15mSig: String = ""

    private data class CachedIntradayBars(
        val bars: List<OhlcvBar>,
        val fetchedAtMs: Long,
        val dataStatus: DataStatus = DataStatus.DELAYED
    )
    private val intradayBarsCache = mutableMapOf<Pair<String, ChartTimeframe>, CachedIntradayBars>()
    private val tipsChartsMutex = Mutex()
    private val triggeredTipMilestones = mutableMapOf<String, Long>()

    fun setAppForeground(foreground: Boolean) {
        val wasForeground = isForeground
        isForeground = foreground
        if (!foreground && wasForeground) {
            // Pause non-essential Tier 2 scanner, breadth, and search subscriptions in background
            upstoxClient.subscriptionManager.replacePriorityTierKeys(
                UpstoxSubscriptionPriority.TIER_2_SCANNER, emptyList(), UpstoxFeedMode.LTPC
            )
            upstoxClient.subscriptionManager.replacePriorityTierKeys(
                UpstoxSubscriptionPriority.TIER_2_BREADTH, emptyList(), UpstoxFeedMode.LTPC
            )
            upstoxClient.subscriptionManager.replacePriorityTierKeys(
                UpstoxSubscriptionPriority.TIER_2_SEARCH_SELECTED, emptyList(), UpstoxFeedMode.LTPC
            )
        } else if (foreground && !wasForeground) {
            synchronized(searchSelectedUpstoxKeys) {
                upstoxClient.subscriptionManager.replacePriorityTierKeys(
                    UpstoxSubscriptionPriority.TIER_2_SEARCH_SELECTED,
                    searchSelectedUpstoxKeys.toList(),
                    UpstoxFeedMode.LTPC
                )
            }
            syncScannerAndBreadthSubscriptions()
            val now = System.currentTimeMillis()
            if (now - lastMarketRefreshMs > 30_000L) {
                refreshMarketData()
            }
        }
    }

    init {
        seedKnownIndexMappings()
        observeUserPreferences()
        observeIiflTelemetry()
        observeUpstoxTicks()
        observeAndSyncUpstoxInstrumentMaster()
        observeDynamicSubscriptionSources()
        hydrateCachedRoomBreadth()
        searchGlobalStocks("")
        refreshAllData()
        startAutoRefreshLoop()
        startActiveTradeMonitorLoop()
        startIntradayReportScheduler()
    }

    private fun seedKnownIndexMappings() {
        listOf(
            UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_50 to UpstoxInstrumentMapping.APP_SYMBOL_NIFTY_50,
            UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_BANK to UpstoxInstrumentMapping.APP_SYMBOL_NIFTY_BANK,
            UpstoxInstrumentMapping.UPSTOX_KEY_SENSEX to UpstoxInstrumentMapping.APP_SYMBOL_SENSEX,
            UpstoxInstrumentMapping.UPSTOX_KEY_FINNIFTY to UpstoxInstrumentMapping.APP_SYMBOL_FINNIFTY,
            UpstoxInstrumentMapping.UPSTOX_KEY_MIDCPNIFTY to UpstoxInstrumentMapping.APP_SYMBOL_MIDCPNIFTY,
            UpstoxInstrumentMapping.UPSTOX_KEY_INDIA_VIX to UpstoxInstrumentMapping.APP_SYMBOL_INDIA_VIX
        ).forEach { (key, sym) ->
            upstoxKeyToAppSymbol[key] = sym
            appSymbolToUpstoxKey[sym] = key
        }
    }

    private fun observeUpstoxTicks() {
        viewModelScope.launch {
            upstoxTokenStorage.isConfiguredFlow.collect { configured ->
                _uiState.update { st ->
                    st.copy(
                        upstoxTokenConfigured = configured,
                        brokerAdapterConfigured = brokerAdapter.isConfigured() || (iiflRepository?.isBackendUrlValid() == true) || configured
                    )
                }
                if (configured) {
                    upstoxClient.connect()
                } else {
                    upstoxClient.disconnect()
                }
            }
        }
        viewModelScope.launch {
            upstoxClient.connectionState.collect { state ->
                val nowMs = System.currentTimeMillis()
                _uiState.update { st ->
                    val downgradedIndices = syncUpstoxIndicesStatus(st.indices, state, nowMs)
                    st.copy(
                        upstoxConnectionState = state,
                        indices = downgradedIndices
                    )
                }
                evaluateUpstoxNiftySignal(nowMs)
            }
        }
        viewModelScope.launch {
            upstoxClient.lastTickTimestampMs.collect { ts ->
                val nowMs = System.currentTimeMillis()
                val ageSec = if (ts > 0L) ((nowMs - ts) / 1000L).coerceAtLeast(0L) else null
                _uiState.update { it.copy(upstoxLastTickMs = ts, upstoxTickAgeSeconds = ageSec) }
            }
        }
        viewModelScope.launch {
            upstoxClient.decodedTickCount.collect { count ->
                _uiState.update { it.copy(upstoxDecodedTickCount = count) }
            }
        }
        viewModelScope.launch {
            upstoxClient.reconnectAttempts.collect { attempts ->
                _uiState.update { it.copy(upstoxReconnectAttempts = attempts) }
            }
        }
        viewModelScope.launch {
            upstoxClient.lastConnectionError.collect { err ->
                _uiState.update { it.copy(upstoxLastError = err) }
            }
        }
        viewModelScope.launch {
            upstoxClient.subscriptionManager.diagnostics.collect { diag ->
                _uiState.update { it.copy(upstoxSubscriptionDiagnostics = diag) }
            }
        }
        viewModelScope.launch {
            upstoxClient.candleAggregator.snapshots.collect {
                evaluateUpstoxNiftySignalIfNeeded(System.currentTimeMillis())
            }
        }
        viewModelScope.launch {
            upstoxClient.latestTicks.collect { ticks ->
                if (ticks.isEmpty()) return@collect
                val nowMs = System.currentTimeMillis()
                val upstoxConn = upstoxClient.connectionState.value
                _uiState.update { st ->
                    val updatedIndices = st.indices.toMutableMap()
                    var niftyLtp = st.upstoxNiftyLtp
                    var bankNiftyLtp = st.upstoxBankNiftyLtp
                    var updatedStocks: MutableMap<String, StockQuote>? = null
                    var updatedStockAnalysis = st.stockAnalysisState

                    ticks.forEach { (key, tick) ->
                        if (!tick.ltp.isFinite() || tick.ltp <= 0.0) return@forEach
                        val appSym = upstoxKeyToAppSymbol[key]
                            ?: UpstoxInstrumentMapping.toAppSymbol(key)
                            ?: return@forEach

                        when (appSym) {
                            UpstoxInstrumentMapping.APP_SYMBOL_NIFTY_50 -> {
                                niftyLtp = tick.ltp
                                upsertUpstoxIndexQuote(
                                    target = updatedIndices,
                                    appSymbol = appSym,
                                    nameEn = "Nifty 50",
                                    nameHi = "निफ्टी 50",
                                    tick = tick,
                                    connState = upstoxConn,
                                    nowMs = nowMs
                                )
                            }
                            UpstoxInstrumentMapping.APP_SYMBOL_NIFTY_BANK -> {
                                bankNiftyLtp = tick.ltp
                                upsertUpstoxIndexQuote(
                                    target = updatedIndices,
                                    appSymbol = appSym,
                                    nameEn = "Bank Nifty",
                                    nameHi = "बैंक निफ्टी",
                                    tick = tick,
                                    connState = upstoxConn,
                                    nowMs = nowMs
                                )
                            }
                            UpstoxInstrumentMapping.APP_SYMBOL_SENSEX -> {
                                upsertUpstoxIndexQuote(
                                    target = updatedIndices,
                                    appSymbol = appSym,
                                    nameEn = "Sensex",
                                    nameHi = "सेंसेक्स",
                                    tick = tick,
                                    connState = upstoxConn,
                                    nowMs = nowMs
                                )
                            }
                            UpstoxInstrumentMapping.APP_SYMBOL_FINNIFTY -> {
                                upsertUpstoxIndexQuote(
                                    target = updatedIndices,
                                    appSymbol = appSym,
                                    nameEn = "FinNifty",
                                    nameHi = "फिननिफ्टी",
                                    tick = tick,
                                    connState = upstoxConn,
                                    nowMs = nowMs
                                )
                            }
                            UpstoxInstrumentMapping.APP_SYMBOL_MIDCPNIFTY -> {
                                upsertUpstoxIndexQuote(
                                    target = updatedIndices,
                                    appSymbol = appSym,
                                    nameEn = "Midcap Nifty",
                                    nameHi = "मिडकैप निफ्टी",
                                    tick = tick,
                                    connState = upstoxConn,
                                    nowMs = nowMs
                                )
                            }
                            UpstoxInstrumentMapping.APP_SYMBOL_INDIA_VIX -> {
                                upsertUpstoxIndexQuote(
                                    target = updatedIndices,
                                    appSymbol = appSym,
                                    nameEn = "India VIX",
                                    nameHi = "इंडिया VIX",
                                    tick = tick,
                                    connState = upstoxConn,
                                    nowMs = nowMs
                                )
                            }
                            else -> {
                                val existingQuote = (updatedStocks ?: st.allStockQuotes)[appSym]
                                val shouldOverlayStock = existingQuote == null ||
                                    !existingQuote.source.startsWith("UPSTOX", ignoreCase = true) ||
                                    tick.timestampEpochMs > existingQuote.lastUpdatedEpochMs ||
                                    (tick.timestampEpochMs == existingQuote.lastUpdatedEpochMs && tick.ltp != existingQuote.price)
                                if (shouldOverlayStock) {
                                    if (updatedStocks == null) {
                                        updatedStocks = st.allStockQuotes.toMutableMap()
                                    }
                                    val perStatus = computePerInstrumentDataStatus(
                                        appSymbol = appSym,
                                        tickTimestampMs = tick.timestampEpochMs,
                                        connState = upstoxConn,
                                        nowMs = nowMs
                                    )
                                    val prevClose = existingQuote?.previousClose?.takeIf { it > 0.0 }
                                        ?: tick.closePrice?.takeIf { it > 0.0 }
                                        ?: tick.ltp
                                    val chg = tick.ltp - prevClose
                                    val chgPct = if (prevClose > 0.0) (chg / prevClose) * 100.0 else 0.0
                                    val newQuote = if (existingQuote != null) {
                                        existingQuote.copy(
                                            price = tick.ltp,
                                            previousClose = prevClose,
                                            change = chg,
                                            changePercent = chgPct,
                                            volume = tick.volume.coerceAtLeast(existingQuote.volume),
                                            dayHigh = if (existingQuote.dayHigh > 0.0) maxOf(existingQuote.dayHigh, tick.ltp) else tick.ltp,
                                            dayLow = if (existingQuote.dayLow > 0.0) minOf(existingQuote.dayLow, tick.ltp) else tick.ltp,
                                            dataStatus = perStatus,
                                            source = "UPSTOX V3",
                                            lastUpdatedEpochMs = tick.timestampEpochMs
                                        )
                                    } else {
                                        val meta = NseUniverseRegistry.bySymbol[appSym]
                                        val shortSym = meta?.shortSymbol ?: appSym.removeSuffix(".NS").removeSuffix(".BO")
                                        StockQuote(
                                            symbol = appSym,
                                            shortSymbol = shortSym,
                                            name = meta?.name ?: upstoxKeyDisplayName[key] ?: shortSym,
                                            primarySector = meta?.primarySector ?: NseSector.NIFTY_FIN_SERVICE,
                                            sectors = meta?.sectors ?: setOf(NseSector.NIFTY_FIN_SERVICE),
                                            price = tick.ltp,
                                            previousClose = prevClose,
                                            change = chg,
                                            changePercent = chgPct,
                                            volume = tick.volume,
                                            dayHigh = tick.ltp,
                                            dayLow = tick.ltp,
                                            technicals = StockTechnicals(null, null, null, null, null, null, null, null),
                                            dataStatus = perStatus,
                                            source = "UPSTOX V3",
                                            lastUpdatedEpochMs = tick.timestampEpochMs
                                        )
                                    }
                                    updatedStocks[appSym] = newQuote
                                }
                            }
                        }

                        // Update open Stock Deep Analysis screen strictly for matching symbol using per-instrument freshness
                        val currAnalysis = (updatedStockAnalysis as? AsyncPanelState.Success)?.data
                        if (currAnalysis != null && currAnalysis.symbol.equals(appSym, ignoreCase = true) &&
                            (!currAnalysis.source.startsWith("UPSTOX", ignoreCase = true) || tick.timestampEpochMs >= currAnalysis.dataTimestampEpochMs)
                        ) {
                            val perStatus = computePerInstrumentDataStatus(
                                appSymbol = appSym,
                                tickTimestampMs = tick.timestampEpochMs,
                                connState = upstoxConn,
                                nowMs = nowMs
                            )
                            val prevClose = currAnalysis.previousClose.takeIf { it > 0.0 }
                                ?: tick.closePrice?.takeIf { it > 0.0 }
                                ?: currAnalysis.currentPrice
                            val chg = tick.ltp - prevClose
                            val chgPct = if (prevClose > 0.0) (chg / prevClose) * 100.0 else currAnalysis.changePercent
                            updatedStockAnalysis = AsyncPanelState.Success(
                                currAnalysis.copy(
                                    currentPrice = tick.ltp,
                                    change = chg,
                                    changePercent = chgPct,
                                    dayHigh = if (currAnalysis.dayHigh > 0.0) maxOf(currAnalysis.dayHigh, tick.ltp) else tick.ltp,
                                    dayLow = if (currAnalysis.dayLow > 0.0) minOf(currAnalysis.dayLow, tick.ltp) else tick.ltp,
                                    volume = tick.volume.coerceAtLeast(currAnalysis.volume),
                                    dataStatus = perStatus,
                                    source = "UPSTOX V3",
                                    dataTimestampEpochMs = tick.timestampEpochMs
                                )
                            )
                        }
                    }

                    st.copy(
                        indices = updatedIndices,
                        upstoxNiftyLtp = niftyLtp,
                        upstoxBankNiftyLtp = bankNiftyLtp,
                        allStockQuotes = updatedStocks ?: st.allStockQuotes,
                        stockAnalysisState = updatedStockAnalysis
                    )
                }
                // Only re-evaluate NIFTY 50 option signal when NIFTY data or NIFTY candles actually changed
                evaluateUpstoxNiftySignalIfNeeded(nowMs)
            }
        }
        // 1-second Upstox freshness monitor: detects STALE / MARKET_CLOSED and updates per-instrument freshness
        viewModelScope.launch {
            while (isActive) {
                delay(1_000L)
                val nowMs = System.currentTimeMillis()
                upstoxClient.refreshFreshnessState(nowMs)
                val conn = upstoxClient.connectionState.value
                val ageSec = upstoxClient.getTickAgeSeconds(nowMs)
                _uiState.update { st ->
                    val syncedIndices = syncUpstoxIndicesStatus(st.indices, conn, nowMs)
                    val syncedStocks = syncUpstoxStocksStatus(st.allStockQuotes, conn, nowMs)
                    val syncedAnalysis = syncActiveStockAnalysisStatus(st.stockAnalysisState, conn, nowMs)
                    if (ageSec == st.upstoxTickAgeSeconds &&
                        syncedIndices === st.indices &&
                        syncedStocks === st.allStockQuotes &&
                        syncedAnalysis === st.stockAnalysisState
                    ) {
                        st
                    } else {
                        st.copy(
                            upstoxTickAgeSeconds = ageSec,
                            indices = syncedIndices,
                            allStockQuotes = syncedStocks,
                            stockAnalysisState = syncedAnalysis
                        )
                    }
                }
            }
        }
    }

    fun saveUpstoxAnalyticsToken(token: String) {
        val wasConfigured = upstoxTokenStorage.isTokenConfigured()
        if (token.isBlank()) {
            _uiState.update { it.copy(userMessage = "Enter a valid Upstox Analytics Token.") }
            return
        }
        val ok = upstoxTokenStorage.saveAnalyticsToken(token)
        if (ok) {
            upstoxClient.reconnect()
            _uiState.update {
                it.copy(
                    userMessage = if (wasConfigured) {
                        "Upstox Analytics Token replaced securely in KeyStore. Reconnecting feed..."
                    } else {
                        "Upstox Analytics Token saved securely in KeyStore. Connecting feed..."
                    }
                )
            }
        } else {
            upstoxClient.disconnect()
            _uiState.update {
                it.copy(userMessage = "Could not store token securely. Check format and KeyStore availability.")
            }
        }
    }

    fun clearUpstoxAnalyticsToken() {
        upstoxTokenStorage.clearAnalyticsToken()
        upstoxClient.disconnect()
        _uiState.update {
            it.copy(
                upstoxLastTickMs = 0L,
                upstoxTickAgeSeconds = null,
                upstoxDecodedTickCount = 0L,
                upstoxNiftyLtp = null,
                upstoxBankNiftyLtp = null,
                upstoxNifty3mStatus = CandleSeriesStatus.UNAVAILABLE,
                upstoxNifty15mStatus = CandleSeriesStatus.UNAVAILABLE,
                upstoxNifty3mClosedCount = 0,
                upstoxNifty15mClosedCount = 0,
                upstoxNifty3mIncompleteCount = 0,
                upstoxNifty15mIncompleteCount = 0,
                userMessage = "Upstox Analytics Token cleared from secure storage."
            )
        }
        evaluateUpstoxNiftySignal(System.currentTimeMillis())
    }

    fun reconnectUpstoxFeed() {
        upstoxClient.reconnect()
    }

    private fun observeAndSyncUpstoxInstrumentMaster() {
        val manager = upstoxInstrumentManager ?: return
        viewModelScope.launch {
            manager.syncState.collect { sync ->
                val confirmed = sync.confirmedIndexKeys
                if (confirmed.isNotEmpty()) {
                    confirmed.forEach { (appSym, officialKey) ->
                        upstoxKeyToAppSymbol[officialKey] = appSym
                        appSymbolToUpstoxKey[appSym] = officialKey
                    }
                    // Enable SENSEX candles only when confirmed present in official Upstox master
                    confirmed[UpstoxInstrumentMapping.APP_SYMBOL_SENSEX]?.let { sensexKey ->
                        upstoxClient.candleAggregator.enableCandleInstrument(sensexKey)
                    }
                    val coreKeys = buildList {
                        add(UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_50)
                        add(UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_BANK)
                        confirmed[UpstoxInstrumentMapping.APP_SYMBOL_SENSEX]?.let { add(it) }
                        confirmed[UpstoxInstrumentMapping.APP_SYMBOL_INDIA_VIX]?.let { add(it) }
                    }
                    upstoxClient.subscriptionManager.replacePriorityTierKeys(
                        priority = UpstoxSubscriptionPriority.TIER_1_CORE_INDEX,
                        keys = coreKeys,
                        mode = UpstoxFeedMode.FULL
                    )
                }
                _uiState.update {
                    it.copy(
                        upstoxRegistrySync = sync,
                        upstoxConfirmedIndexKeys = confirmed
                    )
                }
            }
        }
        viewModelScope.launch {
            runCatching {
                manager.refreshSyncStateFromDb()
                if (manager.shouldAutoSync()) {
                    val result = manager.syncIfNeeded(force = false)
                    if (result is UpstoxMasterSyncResult.Synced) {
                        searchGlobalStocks(_uiState.value.globalSearchQuery)
                    }
                }
            }.onFailure { e ->
                Log.w(TAG, "Controlled Upstox master startup sync skipped: ${e.message}")
            }
        }
    }

    private fun observeDynamicSubscriptionSources() {
        // Active Monitored Trades -> Tier 1 FULL mode
        viewModelScope.launch {
            liveMonitoredTrades.collect { trades ->
                val activeIndian = trades.filter { it.isActive && MarketSessionEngine.isIndianSymbol(it.symbol) }
                    .map { it.symbol }
                    .distinct()
                val keys = activeIndian.mapNotNull { resolveUpstoxKeyForAppSymbol(it) }
                upstoxClient.subscriptionManager.replacePriorityTierKeys(
                    priority = UpstoxSubscriptionPriority.TIER_1_ACTIVE_TRADE,
                    keys = keys,
                    mode = UpstoxFeedMode.FULL
                )
            }
        }
        // User Watchlists (categorized + cloud) -> Tier 2 LTPC mode
        viewModelScope.launch {
            combine(categorizedWatchlist, watchlistState) { catList, cloudState ->
                val cloudSymbols = (cloudState as? AsyncPanelState.Success)?.data?.map { it.symbol }.orEmpty()
                (catList.map { it.symbol } + cloudSymbols)
                    .filter { MarketSessionEngine.isIndianSymbol(it) }
                    .distinct()
                    .take(MAX_WATCHLIST_SUBSCRIPTIONS)
            }.collect { watchlistSymbols ->
                val keys = watchlistSymbols.mapNotNull { resolveUpstoxKeyForAppSymbol(it) }
                upstoxClient.subscriptionManager.replacePriorityTierKeys(
                    priority = UpstoxSubscriptionPriority.TIER_2_WATCHLIST,
                    keys = keys,
                    mode = UpstoxFeedMode.LTPC
                )
            }
        }
    }

    private suspend fun resolveUpstoxKeyForAppSymbol(symbol: String): String? {
        val cleaned = symbol.trim()
        if (cleaned.isEmpty()) return null
        val indexMapped = UpstoxInstrumentMapping.toUpstoxKey(cleaned)
        if (indexMapped != null) {
            upstoxKeyToAppSymbol[indexMapped] = UpstoxInstrumentMapping.toAppSymbol(indexMapped) ?: cleaned
            appSymbolToUpstoxKey[cleaned] = indexMapped
            return indexMapped
        }
        if (UpstoxSubscriptionManager.isValidUpstoxInstrumentKey(cleaned)) {
            val appSym = UpstoxInstrumentMapping.toAppSymbol(cleaned) ?: cleaned
            upstoxKeyToAppSymbol[cleaned] = appSym
            appSymbolToUpstoxKey[appSym] = cleaned
            return cleaned
        }
        appSymbolToUpstoxKey[cleaned]?.let { return it }
        if (!MarketSessionEngine.isIndianSymbol(cleaned)) return null

        val entity = upstoxInstrumentManager?.resolveByAppOrTradingSymbol(cleaned) ?: return null
        val officialKey = entity.instrumentKey
        if (!UpstoxSubscriptionManager.isValidUpstoxInstrumentKey(officialKey)) return null
        val canonicalAppSym = UpstoxInstrumentMapping.toAppSymbol(officialKey) ?: when (entity.segment) {
            UpstoxInstrumentMasterParser.SEGMENT_NSE_EQ -> "${entity.tradingSymbol}.NS"
            UpstoxInstrumentMasterParser.SEGMENT_BSE_EQ -> "${entity.tradingSymbol}.BO"
            else -> cleaned
        }
        upstoxKeyToAppSymbol[officialKey] = canonicalAppSym
        appSymbolToUpstoxKey[canonicalAppSym] = officialKey
        appSymbolToUpstoxKey[cleaned] = officialKey
        upstoxKeyDisplayName[officialKey] = entity.name
        return officialKey
    }

    private fun syncScannerAndBreadthSubscriptions() {
        if (!isForeground) return
        val st = _uiState.value
        val scannerSymbols = (
            st.advancedIntradaySetups.map { it.symbol } +
                st.breakoutItems.map { it.quote.symbol } +
                st.intradayTips.map { it.symbol }
            )
            .filter { MarketSessionEngine.isIndianSymbol(it) && !it.startsWith("^") }
            .distinct()
            .take(MAX_SCANNER_SUBSCRIPTIONS)

        val breadthUniverseSymbols = NseUniverseRegistry.symbolsForUniverse(st.selectedUniverse)
            .filter { MarketSessionEngine.isIndianSymbol(it) }
            .distinct()
            .take(MAX_BREADTH_SUBSCRIPTIONS)

        viewModelScope.launch {
            val scannerKeys = scannerSymbols.mapNotNull { resolveUpstoxKeyForAppSymbol(it) }
            val breadthKeys = breadthUniverseSymbols.mapNotNull { resolveUpstoxKeyForAppSymbol(it) }
            upstoxClient.subscriptionManager.replacePriorityTierKeys(
                priority = UpstoxSubscriptionPriority.TIER_2_SCANNER,
                keys = scannerKeys,
                mode = UpstoxFeedMode.LTPC
            )
            upstoxClient.subscriptionManager.replacePriorityTierKeys(
                priority = UpstoxSubscriptionPriority.TIER_2_BREADTH,
                keys = breadthKeys,
                mode = UpstoxFeedMode.LTPC
            )
        }
    }

    fun trackSearchOpenedInstrument(symbol: String) {
        if (!MarketSessionEngine.isIndianSymbol(symbol)) return
        viewModelScope.launch {
            val key = resolveUpstoxKeyForAppSymbol(symbol) ?: return@launch
            val keysSnapshot = synchronized(searchSelectedUpstoxKeys) {
                searchSelectedUpstoxKeys.remove(key)
                searchSelectedUpstoxKeys.add(key)
                while (searchSelectedUpstoxKeys.size > MAX_SEARCH_SELECTED_SUBSCRIPTIONS) {
                    val oldest = searchSelectedUpstoxKeys.firstOrNull() ?: break
                    searchSelectedUpstoxKeys.remove(oldest)
                }
                searchSelectedUpstoxKeys.toList()
            }
            if (isForeground) {
                upstoxClient.subscriptionManager.replacePriorityTierKeys(
                    priority = UpstoxSubscriptionPriority.TIER_2_SEARCH_SELECTED,
                    keys = keysSnapshot,
                    mode = UpstoxFeedMode.LTPC
                )
            }
        }
    }

    fun clearActiveStockChart() {
        _activeChartSymbol.value = ""
        val prevKey = activeChartUpstoxKey
        activeChartUpstoxKey = null
        if (prevKey != null) {
            upstoxClient.candleAggregator.disableCandleInstrument(prevKey)
        }
        upstoxClient.subscriptionManager.replacePriorityTierKeys(
            priority = UpstoxSubscriptionPriority.TIER_1_ACTIVE_CHART,
            keys = emptyList(),
            mode = UpstoxFeedMode.FULL
        )
        _uiState.update { it.copy(activeStockSymbol = null) }
    }

    fun syncUpstoxInstrumentMaster(force: Boolean = true) {
        val manager = upstoxInstrumentManager ?: return
        viewModelScope.launch {
            when (val res = manager.syncIfNeeded(force = force)) {
                is UpstoxMasterSyncResult.Synced -> {
                    searchGlobalStocks(_uiState.value.globalSearchQuery)
                    _uiState.update {
                        it.copy(
                            userMessage = "Synced ${res.totalCount} Upstox instruments (NSE EQ: ${res.nseEqCount}, NSE IDX: ${res.nseIndexCount}, BSE IDX: ${res.bseIndexCount})."
                        )
                    }
                }
                is UpstoxMasterSyncResult.SkippedFresh -> {
                    _uiState.update {
                        it.copy(userMessage = "Instrument master is fresh (${res.existingCount} instruments).")
                    }
                }
                is UpstoxMasterSyncResult.FailedPreserved -> {
                    _uiState.update {
                        it.copy(
                            userMessage = if (res.preservedCount > 0) {
                                "Master sync failed; preserved ${res.preservedCount} cached instruments."
                            } else {
                                "Master sync failed: ${res.errorMessage}"
                            }
                        )
                    }
                }
            }
        }
    }

    fun refreshNiftyOptionSignal(context: Context? = null) {
        viewModelScope.launch {
            try {
                evaluateNiftyOptionSignal(context)
            } catch (e: Exception) {
                Log.w(TAG, "Manual Nifty option signal refresh failed: ${e.message}")
            }
        }
    }

    private suspend fun evaluateNiftyOptionSignal(context: Context? = null) {
        val nowMs = System.currentTimeMillis()
        upstoxClient.refreshFreshnessState(nowMs)
        evaluateUpstoxNiftySignal(nowMs)
    }

    private fun evaluateUpstoxNiftySignalIfNeeded(nowMs: Long = System.currentTimeMillis()) {
        val connState = upstoxClient.connectionState.value
        val aggregator = upstoxClient.candleAggregator
        val snap15m = aggregator.getSnapshot(UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_50, 15, nowMs)
        val snap3m = aggregator.getSnapshot(UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_50, 3, nowMs)
        val niftyTick = upstoxClient.latestTicks.value[UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_50]

        val currTickTs = niftyTick?.timestampEpochMs ?: 0L
        val currLtp = niftyTick?.ltp ?: 0.0
        val curr3mSig = "${snap3m.status}:${snap3m.completedCandles.size}:${snap3m.incompleteCount}:${snap3m.formingCandle?.lastTickTimestampEpochMs ?: 0L}"
        val curr15mSig = "${snap15m.status}:${snap15m.completedCandles.size}:${snap15m.incompleteCount}:${snap15m.formingCandle?.lastTickTimestampEpochMs ?: 0L}"

        if (!shouldEvaluateNiftySignal(
                prevTickTs = lastNiftyEvalTickTs,
                currTickTs = currTickTs,
                prevLtp = lastNiftyEvalLtp,
                currLtp = currLtp,
                prevConnState = lastNiftyEvalConnState,
                currConnState = connState,
                prev3mSig = lastNiftyEval3mSig,
                curr3mSig = curr3mSig,
                prev15mSig = lastNiftyEval15mSig,
                curr15mSig = curr15mSig
            )
        ) {
            return
        }
        lastNiftyEvalTickTs = currTickTs
        lastNiftyEvalLtp = currLtp
        lastNiftyEvalConnState = connState
        lastNiftyEval3mSig = curr3mSig
        lastNiftyEval15mSig = curr15mSig

        evaluateUpstoxNiftySignal(nowMs)
    }

    /**
     * Evaluates LIVE NIFTY 50 CE/PE intraday signal strictly from locally aggregated
     * Upstox V3 WebSocket tick candles. Never uses delayed public or third-party fallback candles.
     */
    private fun evaluateUpstoxNiftySignal(nowMs: Long = System.currentTimeMillis()) {
        val st = _uiState.value
        val connState = upstoxClient.connectionState.value
        val aggregator = upstoxClient.candleAggregator
        val snap15m = aggregator.getSnapshot(UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_50, 15, nowMs)
        val snap3m = aggregator.getSnapshot(UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_50, 3, nowMs)

        val upstoxTicks = upstoxClient.latestTicks.value
        val upstoxNiftyTick = upstoxTicks[UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_50]
        val upstoxBankNiftyTick = upstoxTicks[UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_BANK]
        val indexQuoteNifty = st.indices[UpstoxInstrumentMapping.APP_SYMBOL_NIFTY_50]
            ?: st.indices["^NSEI"]

        val cmp = upstoxNiftyTick?.ltp?.takeIf { it > 0.0 }
            ?: indexQuoteNifty?.price?.takeIf { it > 0.0 }
            ?: 0.0
        val prevClose = upstoxNiftyTick?.closePrice?.takeIf { it > 0.0 } ?: indexQuoteNifty?.previousClose
        val change = if (cmp > 0.0 && prevClose != null) cmp - prevClose else (indexQuoteNifty?.change ?: 0.0)
        val pct = if (cmp > 0.0 && prevClose != null && prevClose > 0.0) (change / prevClose) * 100.0 else (indexQuoteNifty?.changePercent ?: 0.0)
        val lastTickTs = upstoxNiftyTick?.timestampEpochMs ?: upstoxClient.lastTickTimestampMs.value

        val signalResult = if (cmp > 0.0) {
            NiftyOptionSignalEngine.evaluateFromUpstoxCandles(
                cmp = cmp,
                change = change,
                changePercent = pct,
                connectionState = connState,
                snapshot15m = snap15m,
                snapshot3m = snap3m,
                lastTickTimestampMs = lastTickTs,
                nowEpochMs = nowMs,
                previousSignal = st.niftySignalResult
            )
        } else {
            null
        }

        _uiState.update { current ->
            current.copy(
                upstoxConnectionState = connState,
                upstoxLastTickMs = upstoxClient.lastTickTimestampMs.value,
                upstoxTickAgeSeconds = upstoxClient.getTickAgeSeconds(nowMs),
                upstoxDecodedTickCount = upstoxClient.decodedTickCount.value,
                upstoxNiftyLtp = upstoxNiftyTick?.ltp?.takeIf { it > 0.0 } ?: current.upstoxNiftyLtp,
                upstoxBankNiftyLtp = upstoxBankNiftyTick?.ltp?.takeIf { it > 0.0 } ?: current.upstoxBankNiftyLtp,
                upstoxNifty3mStatus = snap3m.status,
                upstoxNifty15mStatus = snap15m.status,
                upstoxNifty3mClosedCount = snap3m.completedCandles.size,
                upstoxNifty15mClosedCount = snap15m.completedCandles.size,
                upstoxNifty3mIncompleteCount = snap3m.incompleteCount,
                upstoxNifty15mIncompleteCount = snap15m.incompleteCount,
                niftySignalResult = signalResult ?: current.niftySignalResult
            )
        }
    }

    override fun onCleared() {
        super.onCleared()
        upstoxClient.disconnect()
    }

    private fun observeIiflTelemetry() {
        val repo = iiflRepository ?: return
        viewModelScope.launch {
            repo.telemetry.collect { tele ->
                _uiState.update { st ->
                    val err = tele.lastErrorMessage
                    st.copy(
                        iiflTelemetry = tele,
                        brokerAdapterConfigured = brokerAdapter.isConfigured() || repo.isBackendUrlValid(),
                        statusDetail = if (repo.isConfiguredAndEnabled() && !err.isNullOrBlank()) {
                            "IIFL Backend Error: $err"
                        } else {
                            st.statusDetail
                        }
                    )
                }
            }
        }
    }

    /**
     * Phase 1: Immediately hydrates cached Breadth snapshots from Room on launch so the
     * Dashboard and Breadth screens never appear empty while fresh API feeds are syncing.
     * Strictly labeled HISTORICAL (never LIVE).
     */
    private fun hydrateCachedRoomBreadth() {
        viewModelScope.launch {
            try {
                val cachedSnaps = historyDao.getRecentBreadthSnapshots()
                if (cachedSnaps.isEmpty()) return@launch
                val latestByUniverse = cachedSnaps
                    .groupBy { it.universeId }
                    .mapNotNull { (univId, list) ->
                        val univ = MarketUniverse.entries.firstOrNull { it.id == univId } ?: return@mapNotNull null
                        val snap = list.maxByOrNull { it.timestampEpochMs } ?: return@mapNotNull null
                        val total = snap.trackedCount.coerceAtLeast(1)
                        val advPct = (snap.advancing.toDouble() / total) * 100.0
                        val decPct = (snap.declining.toDouble() / total) * 100.0
                        val (strEn, strHi) = when {
                            advPct >= 65.0 -> "Broad Bullish (Cached)" to "व्यापक तेजी (कैश्ड)"
                            decPct >= 65.0 -> "Broad Bearish (Cached)" to "व्यापक मंदी (कैश्ड)"
                            else -> "Mixed / Balanced (Cached)" to "मिश्रित / संतुलित (कैश्ड)"
                        }
                        univ to MarketBreadthSummary(
                            universe = univ,
                            trackedCount = snap.trackedCount,
                            officialCount = univ.officialConstituentCount,
                            advancing = snap.advancing,
                            declining = snap.declining,
                            unchanged = snap.unchanged,
                            advancingPct = advPct,
                            decliningPct = decPct,
                            adRatio = snap.adRatio,
                            indexChangePercent = snap.indexChangePct,
                            overallStrengthEn = strEn,
                            overallStrengthHi = strHi,
                            coverageNote = "Cached snapshot from ${snap.dateStr} ${snap.timeLabel} — updating with fresh market data",
                            dataStatus = DataStatus.HISTORICAL,
                            source = "Local Room Cache (${snap.source})",
                            lastUpdatedEpochMs = snap.timestampEpochMs
                        )
                    }.toMap()

                if (latestByUniverse.isNotEmpty()) {
                    _uiState.update { current ->
                        if (current.breadthByUniverse.isEmpty()) {
                            current.copy(
                                breadthByUniverse = latestByUniverse,
                                isBreadthUsingCachedData = true
                            )
                        } else current
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Cached breadth hydration skipped: ${e.message}")
            }
        }
    }

    private fun observeUserPreferences() {
        val uid = currentUserId ?: return
        val repo = cloudRepository ?: return
        viewModelScope.launch {
            repo.observePreferences(uid)
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    Log.w(TAG, "Preferences observation warning", firestoreError ?: error)
                }
                .collect { prefs ->
                    if (prefs != null) {
                        _uiState.update {
                            it.copy(
                                language = prefs.language.toSafeLanguage(),
                                breakingAlertsEnabled = prefs.breakingAlertsEnabled,
                                divergenceAlertsEnabled = prefs.divergenceAlertsEnabled
                            )
                        }
                    }
                }
        }
    }

    private fun startAutoRefreshLoop() {
        viewModelScope.launch {
            while (isActive) {
                val session = MarketSessionEngine.evaluateSession()
                val usSession = MarketSessionEngine.evaluateUsSession()
                val isAnyOpen = session.isIndianExchangeOpen || usSession.isUsExchangeOpen
                val interval = if (isAnyOpen) 60_000L else 300_000L
                delay(interval)

                if (!isForeground) continue

                val currentSession = MarketSessionEngine.evaluateSession()
                val currentUsSession = MarketSessionEngine.evaluateUsSession()
                val isAnyOpenNow = currentSession.isIndianExchangeOpen || currentUsSession.isUsExchangeOpen

                _uiState.update {
                    it.copy(
                        marketSession = currentSession,
                        selectedReportType = if (!currentSession.isIndianExchangeOpen && it.dailyReportState is AsyncPanelState.Idle) {
                            currentSession.recommendedReportType
                        } else it.selectedReportType
                    )
                }
                if (isAnyOpenNow && isForeground) {
                    refreshMarketData()
                }
            }
        }
    }

    private fun startIntradayReportScheduler() {
        viewModelScope.launch {
            while (isActive) {
                delay(30L * 60L * 1000L) // Every 30 minutes during active Indian market hours (9:15–15:30 IST, non-holiday)
                val session = MarketSessionEngine.evaluateSession()
                if (session.isIndianExchangeOpen && _uiState.value.indices.isNotEmpty()) {
                    val now = System.currentTimeMillis()
                    if (now - lastAutoIntradayReportMs >= 29L * 60L * 1000L) {
                        lastAutoIntradayReportMs = now
                        generateDailyAiReport(DailyReportType.INTRADAY)
                    }
                }
            }
        }
    }

    /**
     * Phase 2: Separate 20-second active trade monitoring loop (15–30s range with rate-limit guard).
     * Runs independently from the 5-minute full-market refresh loop and ONLY polls symbols with
     * active monitored trades while their respective exchange (India or US) is open.
     */
    private fun startActiveTradeMonitorLoop() {
        viewModelScope.launch {
            while (isActive) {
                delay(ACTIVE_TRADE_POLL_INTERVAL_MS)
                val activeTrades = liveMonitoredTrades.value.filter { it.isActive }
                if (activeTrades.isEmpty()) continue
                val now = System.currentTimeMillis()
                val session = MarketSessionEngine.evaluateSession(now)
                val anyRelevantExchangeOpen = activeTrades.any { t ->
                    if (MarketSessionEngine.isIndianSymbol(t.symbol)) session.isIndianExchangeOpen
                    else session.isUsExchangeOpen
                }
                if (anyRelevantExchangeOpen) {
                    refreshActiveMonitoredTrades(context = null, force = false)
                }
            }
        }
    }

    /**
     * Lightweight rate-limit-safe active trade refresh that fetches ONLY active trade symbols
     * and updates price, unrealized P/L, Stop Loss, Target progress, and invalidation status.
     * Never marks delayed, closed, or unavailable data as LIVE.
     */
    fun refreshActiveMonitoredTrades(context: Context? = null, force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && (now - lastActiveTradePollMs) < MIN_ACTIVE_TRADE_POLL_GAP_MS) return
        val activeTrades = liveMonitoredTrades.value.filter { it.isActive }
        if (activeTrades.isEmpty()) {
            _uiState.update { it.copy(isRefreshingActiveTrades = false) }
            return
        }
        lastActiveTradePollMs = now

        viewModelScope.launch {
            _uiState.update { it.copy(isRefreshingActiveTrades = true) }
            try {
                val symbols = activeTrades.map { it.symbol }.distinct()
                val quickQuotes = marketProvider.fetchQuickQuotes(symbols)
                val state = _uiState.value
                val newTradeAlerts = mutableListOf<LiveTradeAlertEvent>()
                var bestFeedStatus = DataStatus.UNAVAILABLE
                var bestFeedSource = ""

                activeTrades.forEachIndexed { idx, activeTrade ->
                    val q = quickQuotes[activeTrade.symbol]
                    val freshPrice = q?.price
                    val safeStatus = q?.let {
                        MarketSessionEngine.sanitizeStatusForSymbol(activeTrade.symbol, it.dataStatus, now)
                    } ?: DataStatus.UNAVAILABLE
                    if (q != null && bestFeedStatus == DataStatus.UNAVAILABLE) {
                        bestFeedStatus = safeStatus
                        bestFeedSource = q.source
                    }
                    val deriv = when (activeTrade.symbol) {
                        "^NSEI" -> state.niftyDerivatives
                        "^NSEBANK" -> state.bankNiftyDerivatives
                        else -> null
                    }
                    val eval = AdvancedTradingEngine.evaluateActiveTrade(
                        trade = activeTrade,
                        livePrice = freshPrice,
                        stockQuote = state.allStockQuotes[activeTrade.symbol],
                        derivatives = deriv,
                        nowEpochMs = q?.marketTimeMs ?: now
                    )
                    if (eval.updatedTrade != activeTrade) {
                        historyDao.updateLiveMonitoredTrade(eval.updatedTrade.toEntity())
                    }
                    eval.alertEvent?.let { ev ->
                        newTradeAlerts += ev
                        if (context != null && state.intradaySignalAlertsEnabled) {
                            BreakingNewsNotifier.sendAlert(
                                context = context,
                                title = ev.title,
                                body = ev.message,
                                notificationId = 5500 + (activeTrade.id.toInt() % 300) + idx
                            )
                        }
                    }
                }

                _uiState.update { st ->
                    val updatedIndices = st.indices.toMutableMap()
                    val updatedStocks = st.allStockQuotes.toMutableMap()
                    quickQuotes.forEach { (sym, q) ->
                        val safeStatus = MarketSessionEngine.sanitizeStatusForSymbol(sym, q.dataStatus, now)
                        updatedIndices[sym]?.let { existing ->
                            if (!existing.source.startsWith("UPSTOX", ignoreCase = true) || q.marketTimeMs >= existing.lastUpdatedEpochMs) {
                                val chg = q.price - q.previousClose
                                val chgPct = if (q.previousClose > 0.0) (chg / q.previousClose) * 100.0 else existing.changePercent
                                updatedIndices[sym] = existing.copy(
                                    price = q.price,
                                    change = chg,
                                    changePercent = chgPct,
                                    dayHigh = q.dayHigh,
                                    dayLow = q.dayLow,
                                    dataStatus = safeStatus,
                                    lastUpdatedEpochMs = q.marketTimeMs
                                )
                            }
                        }
                        updatedStocks[sym]?.let { existing ->
                            val chg = q.price - q.previousClose
                            val chgPct = if (q.previousClose > 0.0) (chg / q.previousClose) * 100.0 else existing.changePercent
                            updatedStocks[sym] = existing.copy(
                                price = q.price,
                                change = chg,
                                changePercent = chgPct,
                                dayHigh = q.dayHigh,
                                dayLow = q.dayLow,
                                volume = q.volume.coerceAtLeast(existing.volume),
                                dataStatus = safeStatus,
                                lastUpdatedEpochMs = q.marketTimeMs
                            )
                        }
                    }
                    st.copy(
                        isRefreshingActiveTrades = false,
                        lastActiveTradeSyncEpochMs = now,
                        activeTradeFeedStatus = bestFeedStatus,
                        activeTradeFeedSource = bestFeedSource,
                        indices = updatedIndices,
                        allStockQuotes = updatedStocks,
                        liveTradeAlerts = (newTradeAlerts + st.liveTradeAlerts).take(25)
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Active trade fast poll failed: ${e.message}")
                _uiState.update {
                    it.copy(
                        isRefreshingActiveTrades = false,
                        activeTradeFeedStatus = DataStatus.UNAVAILABLE
                    )
                }
            }
        }
    }

    /**
     * Phase 1: Auto-retries core Breadth data when the user opens the Breadth tab and
     * breadth data is missing, empty, or still showing a cached snapshot after a failed sync.
     */
    fun refreshCoreBreadthIfNeeded(context: Context? = null) {
        val st = _uiState.value
        val needsRetry = st.breadthByUniverse.isEmpty() ||
            st.breadthByUniverse.values.all { it.trackedCount == 0 } ||
            (st.isBreadthUsingCachedData && !st.isRefreshingMarket)
        if (!needsRetry || st.isRefreshingMarket) return
        val now = System.currentTimeMillis()
        if ((now - lastCoreBreadthRetryMs) < 15_000L) return
        lastCoreBreadthRetryMs = now

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isRefreshingMarket = true,
                    connectionStatus = ApiConnectionStatus.SYNCING,
                    statusDetail = "Retrying core NSE Breadth & constituent feeds..."
                )
            }
            try {
                val coreStage = marketProvider.fetchCoreIndicesAndMacros()
                if (coreStage == null) {
                    val bundle = marketProvider.fetchFullMarketSnapshot()
                    processCompletedMarketBundle(bundle, context)
                    return@launch
                }
                val coreStocks = marketProvider.fetchCoreBreadthStocks()
                if (coreStocks.isEmpty()) {
                    _uiState.update {
                        it.copy(
                            isRefreshingMarket = false,
                            connectionStatus = if (coreStage.indices.values.any { idx -> idx.price != null }) {
                                ApiConnectionStatus.PARTIAL
                            } else ApiConnectionStatus.OFFLINE,
                            statusDetail = "Core NSE Breadth retry could not reach quote feed. Cached data preserved if available."
                        )
                    }
                    return@launch
                }
                emitIntermediateBreadthStage(
                    indices = coreStage.indices,
                    indexDailyBars = coreStage.indexDailyBars,
                    macroQuotes = coreStage.macroQuotes,
                    stocks = coreStocks,
                    nowMs = System.currentTimeMillis()
                )
                // Continue Stage 3 in background to enrich remaining stocks & NSE derivatives
                val (remainingStocks, nseDirect) = coroutineScope {
                    val remDef = async { marketProvider.fetchRemainingStocks(coreStocks.keys) }
                    val nseDef = async { marketProvider.fetchNseDirectBundlePublic() }
                    remDef.await() to nseDef.await()
                }
                val mergedStocks = coreStocks + remainingStocks
                val bundle = buildMergedFeedBundle(coreStage, mergedStocks, nseDirect)
                processCompletedMarketBundle(bundle, context)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Core breadth auto-retry failed: ${e.message}")
                _uiState.update {
                    it.copy(
                        isRefreshingMarket = false,
                        connectionStatus = ApiConnectionStatus.OFFLINE,
                        statusDetail = "Breadth retry failed: ${e.localizedMessage ?: "Network unavailable"}"
                    )
                }
            }
        }
    }

    fun refreshAllData(context: Context? = null) {
        refreshMarketData(context)
        refreshOfficialNews(context)
    }

    private fun resetMarketRetryBackoff() {
        marketRetryAttempt = 0
        marketBackoffRetryJob?.cancel()
        marketBackoffRetryJob = null
    }

    private fun scheduleControlledRetryIfOffline(context: Context?) {
        if (marketRetryAttempt >= MAX_BACKOFF_RETRIES) return
        marketBackoffRetryJob?.cancel()
        val attemptNum = marketRetryAttempt + 1
        marketRetryAttempt = attemptNum
        val delayMs = when (attemptNum) {
            1 -> 5_000L
            2 -> 15_000L
            else -> 45_000L
        }
        _uiState.update {
            it.copy(
                retryAttempt = attemptNum,
                statusDetail = "${it.statusDetail} (Auto-retry $attemptNum/$MAX_BACKOFF_RETRIES in ${delayMs / 1000}s)"
            )
        }
        marketBackoffRetryJob = viewModelScope.launch {
            delay(delayMs)
            refreshMarketDataInternal(context, isRetry = true)
        }
    }

    fun refreshMarketData(context: Context? = null) {
        refreshMarketDataInternal(context, isRetry = false)
    }

    private fun refreshMarketDataInternal(context: Context? = null, isRetry: Boolean = false) {
        if (!isRetry) {
            resetMarketRetryBackoff()
        }
        viewModelScope.launch {
            if (!refreshMutex.tryLock()) {
                Log.d(TAG, "Refresh already in progress, skipping overlapping request.")
                return@launch
            }
            try {
                _uiState.update {
                    it.copy(
                        isRefreshingMarket = true,
                        connectionStatus = ApiConnectionStatus.SYNCING,
                        retryAttempt = if (isRetry) marketRetryAttempt else 0
                    )
                }
                // Seed previous sector snapshot from Room if needed
                if (previousSectorPctMap.isEmpty()) {
                    val prevSnaps = historyDao.getRecentSectorSnapshots()
                    previousSectorPctMap = prevSnaps
                        .groupBy { it.sectorId }
                        .mapNotNull { (secId, list) ->
                            val sec = NseSector.entries.firstOrNull { it.id == secId } ?: return@mapNotNull null
                            sec to list.first().pctChange
                        }.toMap()
                }

                // Phase 1 Progressive Loading: Stage 1 (Indices & Macros) -> Stage 2 (Core Breadth Stocks) -> Stage 3 (Remaining + NSE Direct)
                val coreStage = marketProvider.fetchCoreIndicesAndMacros()
                if (coreStage == null) {
                    val bundle = marketProvider.fetchFullMarketSnapshot()
                    processCompletedMarketBundle(bundle, context)
                    lastMarketRefreshMs = System.currentTimeMillis()
                    return@launch
                }

                // STAGE 1 EMISSION: Dashboard Indices, Macros & Session render immediately!
                val stage1Session = MarketSessionEngine.evaluateSession(coreStage.lastSyncEpochMs)
                _uiState.update { st ->
                    st.copy(
                        indices = applyUpstoxOverlayToIndices(coreStage.indices),
                        indexDailyBars = coreStage.indexDailyBars,
                        macroQuotes = coreStage.macroQuotes,
                        marketSession = stage1Session,
                        providerName = marketProvider.providerName,
                        statusDetail = "Indices & Macros loaded — syncing NSE Breadth & Sectors..."
                    )
                }

                // STAGE 2 EMISSION: Core Breadth & Sector stocks render immediately!
                val coreStocks = marketProvider.fetchCoreBreadthStocks()
                if (coreStocks.isNotEmpty()) {
                    emitIntermediateBreadthStage(
                        indices = coreStage.indices,
                        indexDailyBars = coreStage.indexDailyBars,
                        macroQuotes = coreStage.macroQuotes,
                        stocks = coreStocks,
                        nowMs = System.currentTimeMillis()
                    )
                }

                // STAGE 3: Remaining universe stocks + NSE FII/DII & Options Chain in parallel
                val (remainingStocks, nseDirect) = coroutineScope {
                    val remDef = async { marketProvider.fetchRemainingStocks(coreStocks.keys) }
                    val nseDef = async { marketProvider.fetchNseDirectBundlePublic() }
                    remDef.await() to nseDef.await()
                }
                val mergedStocks = coreStocks + remainingStocks
                val bundle = buildMergedFeedBundle(coreStage, mergedStocks, nseDirect)
                processCompletedMarketBundle(bundle, context)
                lastMarketRefreshMs = System.currentTimeMillis()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Market refresh failed", e)
                val msg = e.localizedMessage ?: ""
                val isRateLimit = msg.contains("429") || msg.contains("403") || msg.contains("Rate limit")
                _uiState.update {
                    it.copy(
                        isRefreshingMarket = false,
                        connectionStatus = if (isRateLimit) ApiConnectionStatus.PARTIAL else ApiConnectionStatus.OFFLINE,
                        statusDetail = if (isRateLimit) "Market rate-limited (429/403). Using cached data & backing off." else "Market sync error: ${e.localizedMessage ?: "Network unavailable"}. No fake values shown."
                    )
                }
                scheduleControlledRetryIfOffline(context)
            } finally {
                refreshMutex.unlock()
            }
        }
    }

    private fun emitIntermediateBreadthStage(
        indices: Map<String, IndexQuote>,
        indexDailyBars: Map<String, List<OhlcvBar>>,
        macroQuotes: List<MacroQuote>,
        stocks: Map<String, StockQuote>,
        nowMs: Long
    ) {
        val breadthMap = MarketUniverse.entries.associateWith { universe ->
            MarketAnalyticsEngine.computeUniverseBreadth(
                universe = universe,
                deduplicatedQuotes = stocks,
                indexQuotes = indices
            )
        }
        val detailedBreadth = MarketUniverse.entries.associateWith { univ ->
            AdvancedTradingEngine.computeDetailedUniverseBreadth(univ, stocks)
        }
        val niftyQuote = indices["^NSEI"]
        val niftyBreadth = breadthMap[MarketUniverse.NIFTY_50]!!
        val assessment = MarketAnalyticsEngine.assessMarketStrengthAndDivergence(
            niftyChangePct = niftyQuote?.changePercent,
            breadth = niftyBreadth
        )
        val sectors = MarketAnalyticsEngine.computeSectorScanner(
            deduplicatedQuotes = stocks,
            previousSectorPctMap = previousSectorPctMap
        )
        val rotation = MarketAnalyticsEngine.computeSectorRotation(
            sortedSectors = sectors,
            openingLeaderSector = openingLeaderSector ?: sectors.firstOrNull()?.sector
        )
        val sectorRotationIntel = IntradaySuiteEngine.computeSectorRotationIntelligence(
            sectorMetrics = sectors,
            niftyQuote = niftyQuote
        )
        val stage1Now = System.currentTimeMillis()
        val advancedIntradayStage1 = AdvancedMarketScannerEngine.scanIntraday(
            stocks = stocks.values.toList(),
            timeframe = "5m",
            marketBreadth = niftyBreadth,
            nowEpochMs = stage1Now
        )
        val advancedSwingStage1 = AdvancedMarketScannerEngine.scanSwing(
            stocks = stocks.values.toList(),
            nowEpochMs = stage1Now
        )
        val macroBiasStage1 = AdvancedMacroBiasEngine.computeMarketBias(
            fiiFlow = _uiState.value.fiiDiiFlow,
            macros = macroQuotes,
            breadth = niftyBreadth
        )

        val overlaidIndices = applyUpstoxOverlayToIndices(indices)
        _uiState.update { st ->
            st.copy(
                indices = overlaidIndices,
                indexDailyBars = indexDailyBars,
                macroQuotes = macroQuotes,
                allStockQuotes = stocks,
                breadthByUniverse = breadthMap,
                detailedBreadthByUniverse = detailedBreadth,
                isBreadthUsingCachedData = false,
                marketAssessment = assessment,
                sectorMetrics = sectors,
                sectorRotation = rotation,
                sectorRotationIntel = sectorRotationIntel,
                advancedIntradaySetups = advancedIntradayStage1,
                advancedSwingSetups = advancedSwingStage1,
                marketBiasAssessment = macroBiasStage1,
                statusDetail = "Core Breadth (${stocks.size} stocks) synced — loading remaining universe & F&O..."
            )
        }
    }

    private fun buildMergedFeedBundle(
        coreStage: com.example.data.remote.CoreMarketStageBundle,
        mergedStocks: Map<String, StockQuote>,
        nseDirect: com.example.data.remote.NseDirectPublicBundle?
    ): MarketFeedBundle {
        val now = System.currentTimeMillis()
        val loadedIndices = coreStage.indices.values.count { it.price != null }
        val status = when {
            loadedIndices >= 2 && mergedStocks.size >= 30 -> ApiConnectionStatus.CONNECTED
            loadedIndices > 0 || mergedStocks.isNotEmpty() -> ApiConnectionStatus.PARTIAL
            else -> ApiConnectionStatus.OFFLINE
        }
        val fallbackFii = FiiDiiFlowData(
            dateStr = SimpleDateFormat("dd-MMM-yyyy", Locale.US).format(Date(now)),
            fiiBuyCrore = null,
            fiiSellCrore = null,
            fiiNetCrore = null,
            diiBuyCrore = null,
            diiSellCrore = null,
            diiNetCrore = null,
            dataStatus = DataStatus.UNAVAILABLE,
            source = "NSE India Official (Unavailable on mobile network)",
            statusNote = "NSE FII/DII public endpoint unavailable. Tap Verify on NSE."
        )
        fun fallbackDeriv(name: String) = DerivativesChainSnapshot(
            indexName = name,
            futuresOi = null,
            futuresOiChangePct = null,
            pcr = null,
            maxPainStrike = null,
            highestCallOiStrike = null,
            highestPutOiStrike = null,
            callWritingChange = null,
            putWritingChange = null,
            dataStatus = DataStatus.UNAVAILABLE,
            source = "NSE India Official Option Chain",
            lastUpdatedEpochMs = now,
            statusNote = "NSE Option Chain unavailable on current network."
        )
        val fallbackFiiDeriv = FiiDiiDerivativesData(
            indexFuturesLong = null,
            indexFuturesShort = null,
            fiiOptionsSummary = "Unavailable",
            dataStatus = DataStatus.UNAVAILABLE,
            source = "NSE India Official F&O Participant Flow",
            statusNote = "NSE F&O participant flow unavailable on mobile network."
        )
        val iiflTele = iiflRepository?.telemetry?.value
        val iiflActive = iiflRepository?.isConfiguredAndEnabled() == true
        val effectiveStatus = if (iiflActive && iiflTele != null &&
            (iiflTele.connectionState == IiflConnectionState.ERROR || iiflTele.connectionState == IiflConnectionState.AUTH_EXPIRED)
        ) {
            if (loadedIndices > 0 || mergedStocks.isNotEmpty()) ApiConnectionStatus.PARTIAL else ApiConnectionStatus.OFFLINE
        } else {
            status
        }
        val detailMsg = when {
            iiflActive && !iiflTele?.lastErrorMessage.isNullOrBlank() ->
                "IIFL Backend notice: ${iiflTele?.lastErrorMessage}"
            effectiveStatus == ApiConnectionStatus.CONNECTED ->
                "Synced $loadedIndices indices & ${mergedStocks.size} verified NSE constituents."
            effectiveStatus == ApiConnectionStatus.PARTIAL ->
                "Partial feed: $loadedIndices indices & ${mergedStocks.size} stocks loaded. Unavailable fields stay blank."
            else ->
                "Network unreachable or rate-limited. Zero fabricated prices shown."
        }
        return MarketFeedBundle(
            indices = applyUpstoxOverlayToIndices(coreStage.indices),
            indexDailyBars = coreStage.indexDailyBars,
            macroQuotes = coreStage.macroQuotes,
            stockQuotes = mergedStocks,
            fiiDiiFlow = nseDirect?.fiiDiiFlow ?: fallbackFii,
            niftyDerivatives = nseDirect?.niftyDerivatives ?: fallbackDeriv("NIFTY 50"),
            bankNiftyDerivatives = nseDirect?.bankNiftyDerivatives ?: fallbackDeriv("BANK NIFTY"),
            fiiDiiDerivatives = nseDirect?.fiiDiiDerivatives ?: fallbackFiiDeriv,
            finniftyDerivatives = nseDirect?.finniftyDerivatives ?: fallbackDeriv("FINNIFTY"),
            connectionStatus = effectiveStatus,
            activeProviderName = marketProvider.providerName,
            statusDetail = detailMsg,
            lastSyncEpochMs = now
        )
    }

    private suspend fun processCompletedMarketBundle(rawBundle: MarketFeedBundle, context: Context?) {
        val overlaidIndices = applyUpstoxOverlayToIndices(rawBundle.indices)
        val upstoxConn = upstoxClient.connectionState.value
        val effectiveConnectionStatus = if (
            rawBundle.connectionStatus == ApiConnectionStatus.OFFLINE &&
            (upstoxConn == UpstoxConnectionState.LIVE || upstoxConn == UpstoxConnectionState.CONNECTED)
        ) {
            ApiConnectionStatus.PARTIAL
        } else {
            rawBundle.connectionStatus
        }
        val bundle = rawBundle.copy(
            indices = overlaidIndices,
            connectionStatus = effectiveConnectionStatus
        )
        val breadthMap = MarketUniverse.entries.associateWith { universe ->
            MarketAnalyticsEngine.computeUniverseBreadth(
                universe = universe,
                deduplicatedQuotes = bundle.stockQuotes,
                indexQuotes = bundle.indices
            )
        }

                val niftyQuote = bundle.indices["^NSEI"]
                val niftyBreadth = breadthMap[MarketUniverse.NIFTY_50]!!
                val assessment = MarketAnalyticsEngine.assessMarketStrengthAndDivergence(
                    niftyChangePct = niftyQuote?.changePercent,
                    breadth = niftyBreadth
                )

                val sectors = MarketAnalyticsEngine.computeSectorScanner(
                    deduplicatedQuotes = bundle.stockQuotes,
                    previousSectorPctMap = previousSectorPctMap
                )
                if (openingLeaderSector == null && sectors.firstOrNull()?.totalConstituents ?: 0 > 0) {
                    openingLeaderSector = sectors.first().sector
                }
                val rotation = MarketAnalyticsEngine.computeSectorRotation(
                    sortedSectors = sectors,
                    openingLeaderSector = openingLeaderSector
                )
                val sectorLookup = sectors.associateBy { it.sector }

                val signals = MarketAnalyticsEngine.generateIntradaySignals(
                    stocks = bundle.stockQuotes.values.toList(),
                    assessment = assessment,
                    sectorMap = sectorLookup,
                    nowEpochMs = bundle.lastSyncEpochMs
                )

                // Record 5-min market breadth snapshot and 15-min sector snapshot into Room
                persistHistoricalSnapshots(
                    breadthMap = breadthMap,
                    assessment = assessment,
                    sectors = sectors,
                    nowMs = bundle.lastSyncEpochMs
                )

                val todayStr = todayDateStr()
                val currentUniv = _uiState.value.selectedUniverse
                val openingSnap = historyDao.getOpeningBreadth(currentUniv.id, todayStr)
                val prevDaySnap = historyDao.getPreviousDayLastBreadth(currentUniv.id, todayStr)

                // Update previous sector comparison baseline
                previousSectorPctMap = sectors.associate { it.sector to it.pctChange }

                // Fire local alert notification if Divergence triggers
                if (context != null &&
                    _uiState.value.divergenceAlertsEnabled &&
                    assessment.condition == MarketCondition.DIVERGENCE &&
                    lastAlertedDivergenceState != MarketCondition.DIVERGENCE
                ) {
                    lastAlertedDivergenceState = MarketCondition.DIVERGENCE
                    val isHi = _uiState.value.language == AppLanguage.HI
                    BreakingNewsNotifier.sendAlert(
                        context = context,
                        title = if (isHi) assessment.headlineHi else assessment.headlineEn,
                        body = if (isHi) assessment.explanationHi else assessment.explanationEn,
                        notificationId = 2001
                    )
                } else if (assessment.condition != MarketCondition.DIVERGENCE) {
                    lastAlertedDivergenceState = assessment.condition
                }

                // Persist real EOD FII/DII data into local Room history whenever available
                if (bundle.fiiDiiFlow.fiiNetCrore != null || bundle.fiiDiiFlow.diiNetCrore != null) {
                    historyDao.insertFiiDiiHistory(
                        FiiDiiHistoryEntity(
                            dateStr = bundle.fiiDiiFlow.dateStr,
                            fiiBuyCrore = bundle.fiiDiiFlow.fiiBuyCrore,
                            fiiSellCrore = bundle.fiiDiiFlow.fiiSellCrore,
                            fiiNetCrore = bundle.fiiDiiFlow.fiiNetCrore,
                            diiBuyCrore = bundle.fiiDiiFlow.diiBuyCrore,
                            diiSellCrore = bundle.fiiDiiFlow.diiSellCrore,
                            diiNetCrore = bundle.fiiDiiFlow.diiNetCrore,
                            dataStatus = bundle.fiiDiiFlow.dataStatus.name,
                            source = bundle.fiiDiiFlow.source,
                            recordedAtEpochMs = bundle.lastSyncEpochMs
                        )
                    )
                }

                // Module 1 & 2: Compute 15-Factor AI Market Decision Maker & BUY CE / BUY PE / WAIT signals
                val decisionSnapshot = MarketDecisionEngine.computeDecisionSnapshot(
                    indices = bundle.indices,
                    indexDailyBars = bundle.indexDailyBars,
                    macroQuotes = bundle.macroQuotes,
                    fiiDiiFlow = bundle.fiiDiiFlow,
                    niftyDerivatives = bundle.niftyDerivatives,
                    bankNiftyDerivatives = bundle.bankNiftyDerivatives,
                    breadthByUniverse = breadthMap,
                    sectorMetrics = sectors,
                    officialNews = _uiState.value.officialNews,
                    nowEpochMs = bundle.lastSyncEpochMs
                )

                // Module 8: Out-of-Sample Walk-Forward Historical Backtest on real 1y daily bars
                val backtests = buildMap {
                    bundle.indexDailyBars["^NSEI"]?.let {
                        put("NIFTY 50", BacktestValidationEngine.runOutOfSampleBacktest("NIFTY 50", it))
                    }
                    bundle.indexDailyBars["^NSEBANK"]?.let {
                        put("BANK NIFTY", BacktestValidationEngine.runOutOfSampleBacktest("BANK NIFTY", it))
                    }
                    bundle.indexDailyBars["^BSESN"]?.let {
                        put("SENSEX", BacktestValidationEngine.runOutOfSampleBacktest("SENSEX", it))
                    }
                }

                // Modules 11, 13, 14, 16, 18, 19: GLOBALMARKET IQ Intraday Trading Suite
                val tradeConfirmations = IntradaySuiteEngine.computeTradeConfirmations(
                    indices = bundle.indices,
                    indexDailyBars = bundle.indexDailyBars,
                    macroQuotes = bundle.macroQuotes,
                    niftyDerivatives = bundle.niftyDerivatives,
                    bankNiftyDerivatives = bundle.bankNiftyDerivatives,
                    breadthByUniverse = breadthMap,
                    nowEpochMs = bundle.lastSyncEpochMs
                )
                val breakoutItems = IntradaySuiteEngine.scanBreakoutsAndBreakdowns(
                    stocks = bundle.stockQuotes.values,
                    nowEpochMs = bundle.lastSyncEpochMs
                )
                val sectorRotationIntel = IntradaySuiteEngine.computeSectorRotationIntelligence(
                    sectorMetrics = sectors,
                    niftyQuote = niftyQuote
                )
                val economicEvents = IntradaySuiteEngine.buildEconomicCalendar(
                    officialNews = _uiState.value.officialNews,
                    macroQuotes = bundle.macroQuotes
                )
                val commandCenter = IntradaySuiteEngine.buildCommandCenterSnapshot(
                    indices = bundle.indices,
                    macroQuotes = bundle.macroQuotes,
                    fiiDiiFlow = bundle.fiiDiiFlow,
                    niftyDerivatives = bundle.niftyDerivatives,
                    breadth = niftyBreadth,
                    decision = decisionSnapshot,
                    sectorRotationIntel = sectorRotationIntel,
                    breakoutItems = breakoutItems,
                    tradeConfirmations = tradeConfirmations,
                    economicEvents = economicEvents,
                    nowEpochMs = bundle.lastSyncEpochMs
                )

                // Module 18: Evaluate active Smart Alerts with 30-min duplicate suppression
                val triggeredAlerts = IntradaySuiteEngine.evaluateSmartAlerts(
                    alerts = smartAlerts.value,
                    indices = bundle.indices,
                    stocks = bundle.stockQuotes,
                    niftyDerivatives = bundle.niftyDerivatives,
                    bankNiftyDerivatives = bundle.bankNiftyDerivatives,
                    nowEpochMs = bundle.lastSyncEpochMs,
                    indexDailyBars = bundle.indexDailyBars,
                    breadthByUniverse = breadthMap
                )
                triggeredAlerts.forEachIndexed { idx, hit ->
                    historyDao.markSmartAlertTriggered(hit.alert.id, bundle.lastSyncEpochMs, hit.message)
                    if (context != null) {
                        BreakingNewsNotifier.sendAlert(
                            context = context,
                            title = hit.title,
                            body = hit.message,
                            notificationId = 4100 + (hit.alert.id.toInt() % 500) + idx
                        )
                    }
                }

                // Phase 3A: Advanced Intraday & Swing Scanner Setups (Full Universe)
                val advancedIntradayFull = AdvancedMarketScannerEngine.scanIntraday(
                    stocks = bundle.stockQuotes.values.toList(),
                    timeframe = _uiState.value.selectedTipsTimeframe.label,
                    marketBreadth = niftyBreadth,
                    nowEpochMs = bundle.lastSyncEpochMs
                )
                val advancedSwingFull = AdvancedMarketScannerEngine.scanSwing(
                    stocks = bundle.stockQuotes.values.toList(),
                    nowEpochMs = bundle.lastSyncEpochMs
                )

                // Advanced Terminal Upgrade: IST Session Detection, Intraday Tips, Detailed Breadth (ALL 10 Universes) & Live Trade Monitor
                val sessionStatus = MarketSessionEngine.evaluateSession(bundle.lastSyncEpochMs)
                val detailedBreadth = MarketUniverse.entries.associateWith { univ ->
                    AdvancedTradingEngine.computeDetailedUniverseBreadth(univ, bundle.stockQuotes)
                }
                val activeTipsTf = _uiState.value.selectedTipsTimeframe
                val cachedIntradayBars = currentCachedBarsForTimeframe(activeTipsTf, bundle.lastSyncEpochMs)
                val intradayTips = AdvancedTradingEngine.generateIntradayTips(
                    indices = bundle.indices,
                    indexDailyBars = bundle.indexDailyBars,
                    stockQuotes = bundle.stockQuotes,
                    breadthByUniverse = breadthMap,
                    niftyDerivatives = bundle.niftyDerivatives,
                    bankNiftyDerivatives = bundle.bankNiftyDerivatives,
                    nowEpochMs = bundle.lastSyncEpochMs,
                    timeframe = activeTipsTf,
                    intradayBarsBySymbol = cachedIntradayBars,
                    scannerSetups = advancedIntradayFull
                )

                // Auto-monitor active live trades & active signal milestones against fresh market quotes
                val newTradeAlerts = mutableListOf<LiveTradeAlertEvent>()
                val alertsEnabled = _uiState.value.intradaySignalAlertsEnabled
                newTradeAlerts += evaluateAndDispatchTipMilestones(
                    tips = intradayTips,
                    indices = bundle.indices,
                    stockQuotes = bundle.stockQuotes,
                    nowMs = bundle.lastSyncEpochMs,
                    context = if (alertsEnabled) context else null
                )
                liveMonitoredTrades.value.filter { it.isActive }.forEachIndexed { idx, activeTrade ->
                    val livePrice = bundle.indices[activeTrade.symbol]?.price
                        ?: bundle.stockQuotes[activeTrade.symbol]?.price
                    val deriv = when (activeTrade.symbol) {
                        "^NSEI" -> bundle.niftyDerivatives
                        "^NSEBANK" -> bundle.bankNiftyDerivatives
                        else -> null
                    }
                    val eval = AdvancedTradingEngine.evaluateActiveTrade(
                        trade = activeTrade,
                        livePrice = livePrice,
                        stockQuote = bundle.stockQuotes[activeTrade.symbol],
                        derivatives = deriv,
                        nowEpochMs = bundle.lastSyncEpochMs
                    )
                    if (eval.updatedTrade != activeTrade) {
                        historyDao.updateLiveMonitoredTrade(eval.updatedTrade.toEntity())
                    }
                    eval.alertEvent?.let { ev ->
                        newTradeAlerts += ev
                        if (context != null && alertsEnabled) {
                            BreakingNewsNotifier.sendAlert(
                                context = context,
                                title = ev.title,
                                body = ev.message,
                                notificationId = 5100 + (activeTrade.id.toInt() % 400) + idx
                            )
                        }
                    }
                }

                // Phase 3B: Advanced Options Intelligence Summary
                val activeDeriv = bundle.niftyDerivatives ?: bundle.bankNiftyDerivatives ?: bundle.finniftyDerivatives
                val optionsSummaryFull = activeDeriv?.let { deriv ->
                    val spot = bundle.indices["^NSEI"]?.price ?: bundle.indices["^NSEBANK"]?.price ?: 24000.0
                    val quote = bundle.stockQuotes["^NSEI"] ?: bundle.stockQuotes["^NSEBANK"]
                    if (deriv.strikeRows.isNotEmpty()) {
                        AdvancedOptionsIntelligenceEngine.analyzeOptionsIntelligence(
                            symbol = deriv.indexName,
                            spotPrice = spot,
                            rows = deriv.strikeRows,
                            technicals = quote?.technicals,
                            expiryDateStr = deriv.expiryDate,
                            dataStatus = deriv.dataStatus,
                            dataTimestampEpochMs = deriv.lastUpdatedEpochMs,
                            nowEpochMs = bundle.lastSyncEpochMs
                        )
                    } else null
                }

                // Phase 3C: Advanced Macro Bias Assessment
                val macroBiasFull = AdvancedMacroBiasEngine.computeMarketBias(
                    fiiFlow = bundle.fiiDiiFlow,
                    macros = bundle.macroQuotes,
                    breadth = niftyBreadth
                )

                _uiState.update {
                    it.copy(
                        isRefreshingMarket = false,
                        connectionStatus = bundle.connectionStatus,
                        providerName = bundle.activeProviderName,
                        statusDetail = bundle.statusDetail,
                        lastSyncEpochMs = bundle.lastSyncEpochMs,
                        indices = bundle.indices,
                        macroQuotes = bundle.macroQuotes,
                        allStockQuotes = bundle.stockQuotes,
                        breadthByUniverse = if (bundle.stockQuotes.isNotEmpty() || it.breadthByUniverse.isEmpty()) breadthMap else it.breadthByUniverse,
                        isBreadthUsingCachedData = bundle.stockQuotes.isEmpty() && it.isBreadthUsingCachedData,
                        marketAssessment = assessment,
                        sectorMetrics = sectors,
                        sectorRotation = rotation,
                        intradaySignals = signals,
                        fiiDiiFlow = bundle.fiiDiiFlow,
                        openingBreadthToday = openingSnap,
                        previousDayBreadth = prevDaySnap,
                        indexDailyBars = bundle.indexDailyBars,
                        niftyDerivatives = bundle.niftyDerivatives,
                        bankNiftyDerivatives = bundle.bankNiftyDerivatives,
                        fiiDiiDerivatives = bundle.fiiDiiDerivatives,
                        finniftyDerivatives = bundle.finniftyDerivatives,
                        marketDecision = decisionSnapshot,
                        backtestResults = backtests,
                        tradeConfirmations = tradeConfirmations,
                        breakoutItems = breakoutItems,
                        sectorRotationIntel = sectorRotationIntel,
                        economicCalendar = economicEvents,
                        commandCenter = commandCenter,
                        marketSession = sessionStatus,
                        selectedReportType = if (it.dailyReportState is AsyncPanelState.Idle) {
                            sessionStatus.recommendedReportType
                        } else it.selectedReportType,
                        intradayTips = intradayTips,
                        detailedBreadthByUniverse = detailedBreadth,
                        liveTradeAlerts = (newTradeAlerts + it.liveTradeAlerts).take(25),
                        advancedIntradaySetups = advancedIntradayFull,
                        advancedSwingSetups = advancedSwingFull,
                        optionsIntelligenceSummary = optionsSummaryFull ?: it.optionsIntelligenceSummary,
                        marketBiasAssessment = macroBiasFull,
                        retryAttempt = if (bundle.connectionStatus == ApiConnectionStatus.OFFLINE) it.retryAttempt else 0
                    )
                }
                if (bundle.connectionStatus == ApiConnectionStatus.OFFLINE) {
                    scheduleControlledRetryIfOffline(context)
                } else {
                    resetMarketRetryBackoff()
                }
                syncScannerAndBreadthSubscriptions()
                try {
                    evaluateNiftyOptionSignal(context)
                } catch (e: Exception) {
                    Log.w(TAG, "Nifty option signal evaluation skipped: ${e.message}")
                }
    }

    private suspend fun persistHistoricalSnapshots(
        breadthMap: Map<MarketUniverse, MarketBreadthSummary>,
        assessment: MarketStrengthAssessment,
        sectors: List<SectorMetrics>,
        nowMs: Long
    ) {
        val dateStr = todayDateStr()
        val timeLabel = SimpleDateFormat("HH:mm", Locale.US).format(Date(nowMs))

        // Persist 5-minute market breadth snapshot whenever at least 4.5 min elapsed or first run
        if (lastBreadthSnapshotSavedMs == 0L || (nowMs - lastBreadthSnapshotSavedMs) >= 270_000L) {
            breadthMap.values.filter { it.trackedCount > 0 }.forEach { b ->
                historyDao.insertBreadthSnapshot(
                    BreadthSnapshotEntity(
                        universeId = b.universe.id,
                        dateStr = dateStr,
                        timeLabel = timeLabel,
                        timestampEpochMs = nowMs,
                        trackedCount = b.trackedCount,
                        advancing = b.advancing,
                        declining = b.declining,
                        unchanged = b.unchanged,
                        adRatio = b.adRatio,
                        indexChangePct = b.indexChangePercent,
                        condition = assessment.condition.name,
                        dataStatus = b.dataStatus.name,
                        source = b.source
                    )
                )
            }
            lastBreadthSnapshotSavedMs = nowMs
        }

        // Persist 15-minute sector snapshot
        if (lastSectorSnapshotSavedMs == 0L || (nowMs - lastSectorSnapshotSavedMs) >= 870_000L) {
            val entities = sectors.filter { it.totalConstituents > 0 }.map { s ->
                SectorSnapshotEntity(
                    sectorId = s.sector.id,
                    dateStr = dateStr,
                    timeLabel = timeLabel,
                    timestampEpochMs = nowMs,
                    pctChange = s.pctChange,
                    upCount = s.upCount,
                    downCount = s.downCount,
                    unchangedCount = s.unchangedCount,
                    totalVolume = s.totalVolume,
                    proxyFlowScore = s.proxyMoneyFlowScore,
                    trend = s.trend.name,
                    strongestSymbol = s.strongestStock?.shortSymbol.orEmpty(),
                    weakestSymbol = s.weakestStock?.shortSymbol.orEmpty()
                )
            }
            if (entities.isNotEmpty()) {
                historyDao.insertSectorSnapshots(entities)
                lastSectorSnapshotSavedMs = nowMs
            }
        }
    }

    fun refreshOfficialNews(context: Context? = null) {
        viewModelScope.launch {
            _uiState.update { it.copy(isRefreshingNews = true, newsError = null) }
            try {
                val prevTopId = _uiState.value.officialNews.firstOrNull()?.id
                val result = newsService.fetchAllOfficialNews()
                val newTop = result.items.firstOrNull()

                if (context != null &&
                    _uiState.value.breakingAlertsEnabled &&
                    prevTopId != null &&
                    newTop != null &&
                    newTop.id != prevTopId &&
                    newTop.isOfficialVerified
                ) {
                    BreakingNewsNotifier.sendAlert(
                        context = context,
                        title = "Breaking: ${newTop.sourceName}",
                        body = newTop.title,
                        notificationId = 1002
                    )
                }

                _uiState.update { st ->
                    val updatedDecision = if (st.indices.isNotEmpty()) {
                        MarketDecisionEngine.computeDecisionSnapshot(
                            indices = st.indices,
                            indexDailyBars = st.indexDailyBars,
                            macroQuotes = st.macroQuotes,
                            fiiDiiFlow = st.fiiDiiFlow,
                            niftyDerivatives = st.niftyDerivatives,
                            bankNiftyDerivatives = st.bankNiftyDerivatives,
                            breadthByUniverse = st.breadthByUniverse,
                            sectorMetrics = st.sectorMetrics,
                            officialNews = result.items
                        )
                    } else st.marketDecision
                    val updatedCalendar = IntradaySuiteEngine.buildEconomicCalendar(
                        officialNews = result.items,
                        macroQuotes = st.macroQuotes
                    )
                    val updatedCommandCenter = if (st.indices.isNotEmpty()) {
                        IntradaySuiteEngine.buildCommandCenterSnapshot(
                            indices = st.indices,
                            macroQuotes = st.macroQuotes,
                            fiiDiiFlow = st.fiiDiiFlow,
                            niftyDerivatives = st.niftyDerivatives,
                            breadth = st.breadthByUniverse[MarketUniverse.NIFTY_50],
                            decision = updatedDecision,
                            sectorRotationIntel = st.sectorRotationIntel,
                            breakoutItems = st.breakoutItems,
                            tradeConfirmations = st.tradeConfirmations,
                            economicEvents = updatedCalendar
                        )
                    } else st.commandCenter
                    st.copy(
                        isRefreshingNews = false,
                        officialNews = result.items,
                        newsActiveSources = result.activeSourceCount,
                        newsTotalSources = result.totalSourceCount,
                        newsError = result.errorSummary,
                        marketDecision = updatedDecision,
                        economicCalendar = updatedCalendar,
                        commandCenter = updatedCommandCenter
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "News refresh failed", e)
                _uiState.update {
                    it.copy(
                        isRefreshingNews = false,
                        newsError = e.localizedMessage ?: "Failed to load official news feeds."
                    )
                }
            }
        }
    }

    fun selectUniverse(universe: MarketUniverse) {
        _uiState.update { it.copy(selectedUniverse = universe) }
        val dateStr = _uiState.value.selectedHistoryDate
        _historyQueryTrigger.value = universe.id to dateStr
        syncScannerAndBreadthSubscriptions()
        viewModelScope.launch {
            val today = todayDateStr()
            val open = historyDao.getOpeningBreadth(universe.id, today)
            val prev = historyDao.getPreviousDayLastBreadth(universe.id, today)
            _uiState.update { it.copy(openingBreadthToday = open, previousDayBreadth = prev) }
        }
    }

    fun selectHistoryDate(dateStr: String) {
        _uiState.update { it.copy(selectedHistoryDate = dateStr) }
        _historyQueryTrigger.value = _uiState.value.selectedUniverse.id to dateStr
    }

    fun selectStockFilter(filter: StockFilterType) {
        _uiState.update { it.copy(selectedStockFilter = filter) }
    }

    fun updateStockSearch(query: String) {
        _uiState.update { it.copy(stockSearchQuery = query) }
    }

    fun selectNewsCountry(country: NewsCountry) {
        _uiState.update { it.copy(selectedCountryFilter = country) }
    }

    fun selectDimensionFilter(dimension: TrackingDimension?) {
        _uiState.update { it.copy(selectedDimensionFilter = dimension) }
    }

    fun selectSectorNewsFilter(sector: NseSector?) {
        _uiState.update { it.copy(selectedSectorNewsFilter = sector) }
    }

    fun updateNewsDateFilter(date: String) {
        _uiState.update { it.copy(newsDateFilter = date) }
    }

    fun updateNewsSearchQuery(query: String) {
        _uiState.update { it.copy(newsSearchQuery = query) }
    }

    fun toggleLanguage(newLang: AppLanguage) {
        _uiState.update { it.copy(language = newLang) }
        saveCurrentPreferences()
    }

    fun updateAlertSettings(breakingEnabled: Boolean, divergenceEnabled: Boolean) {
        _uiState.update {
            it.copy(
                breakingAlertsEnabled = breakingEnabled,
                divergenceAlertsEnabled = divergenceEnabled
            )
        }
        saveCurrentPreferences()
    }

    private fun saveCurrentPreferences() {
        val repo = cloudRepository ?: return
        if (currentUserId == null) return
        val state = _uiState.value
        viewModelScope.launch {
            repo.savePreferences(
                language = state.language,
                breakingAlertsEnabled = state.breakingAlertsEnabled,
                divergenceAlertsEnabled = state.divergenceAlertsEnabled,
                trackedDimensions = TrackingDimension.entries.take(10).map { it.id }
            )
        }
    }

    fun analyzeNewsWithGemini(news: OfficialNewsItem) {
        viewModelScope.launch {
            _uiState.update { it.copy(newsAnalysisState = AsyncPanelState.Loading) }
            val state = _uiState.value
            val result = aiService.analyzeNewsImpact(
                news = news,
                macroQuotes = state.macroQuotes,
                niftyQuote = state.indices["^NSEI"],
                language = state.language
            )
            result.onSuccess { analysis ->
                // Save to local historical news impact timeline in Room
                historyDao.insertNewsImpact(
                    NewsImpactHistoryEntity(
                        id = "${news.id}_${System.currentTimeMillis()}",
                        headline = analysis.headline,
                        sourceName = analysis.sourceName,
                        sourceUrl = analysis.sourceUrl,
                        country = news.country.name,
                        dimensionId = news.dimension.id,
                        publishedTimeDisplay = news.publishedTimeDisplay,
                        eventDate = analysis.eventDate,
                        sentiment = analysis.sentiment.name,
                        affectedSectorsCsv = analysis.affectedSectors.joinToString(", "),
                        affectedStocksCsv = analysis.affectedStocks.joinToString(", "),
                        summary = analysis.impactSummary,
                        savedAtEpochMs = System.currentTimeMillis()
                    )
                )
                _uiState.update { it.copy(newsAnalysisState = AsyncPanelState.Success(analysis)) }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        newsAnalysisState = AsyncPanelState.Error(
                            err.localizedMessage ?: "Gemini impact analysis failed."
                        )
                    )
                }
            }
        }
    }

    fun clearNewsAnalysis() {
        _uiState.update { it.copy(newsAnalysisState = AsyncPanelState.Idle) }
    }

    fun saveCurrentNewsAnalysisToCloud(analysis: NewsImpactAnalysis) {
        val repo = cloudRepository
        if (currentUserId == null || repo == null) {
            _uiState.update {
                it.copy(
                    userMessage = if (it.language == AppLanguage.HI) {
                        "क्लाउड में सहेजने के लिए Watch टैब से Google साइन इन करें।"
                    } else {
                        "Sign in with Google on the Watch tab to save reports to cloud."
                    }
                )
            }
            return
        }
        viewModelScope.launch {
            val res = repo.saveNewsImpactReport(analysis)
            _uiState.update {
                it.copy(
                    userMessage = if (res.isSuccess) {
                        if (it.language == AppLanguage.HI) "AI विश्लेषण क्लाउड में सहेजा गया।" else "AI impact analysis saved to your cloud archive."
                    } else {
                        "Save failed: ${res.exceptionOrNull()?.localizedMessage ?: "Unknown error"}"
                    }
                )
            }
        }
    }

    fun selectReportType(reportType: DailyReportType) {
        _uiState.update { it.copy(selectedReportType = reportType) }
    }

    fun openSavedLocalReport(report: DailyMarketReport) {
        _uiState.update {
            it.copy(
                selectedReportType = report.reportType,
                dailyReportState = AsyncPanelState.Success(report)
            )
        }
    }

    fun generateDailyAiReport(reportType: DailyReportType = _uiState.value.selectedReportType) {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    selectedReportType = reportType,
                    dailyReportState = AsyncPanelState.Loading
                )
            }
            val state = _uiState.value
            val primaryIndices = listOfNotNull(
                state.indices["^NSEI"],
                state.indices["^BSESN"],
                state.indices["^NSEBANK"],
                state.indices["^CRSLDX"]
            )
            val result = aiService.generateDailyMarketReport(
                indices = primaryIndices,
                macroQuotes = state.macroQuotes,
                niftyBreadth = state.breadthByUniverse[MarketUniverse.NIFTY_50],
                divergence = state.marketAssessment,
                topSectors = state.sectorMetrics.take(5),
                weakSectors = state.sectorMetrics.takeLast(5),
                topNews = state.officialNews.take(10),
                language = state.language,
                reportType = reportType,
                decisionSnapshot = state.marketDecision,
                fiiDiiFlow = state.fiiDiiFlow,
                niftyDerivatives = state.niftyDerivatives,
                bankNiftyDerivatives = state.bankNiftyDerivatives
            )
            result.onSuccess { report ->
                // Always persist generated report locally in Room so users can view previous reports
                try {
                    historyDao.insertDailyReportHistory(report.toHistoryEntity())
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to persist local report history", e)
                }
                _uiState.update { it.copy(dailyReportState = AsyncPanelState.Success(report)) }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        dailyReportState = AsyncPanelState.Error(
                            err.localizedMessage ?: "Failed to generate Daily AI Market Report."
                        )
                    )
                }
            }
        }
    }

    /**
     * Loads real multi-timeframe candles (all 11 timeframes: 1m..1M) and computes
     * full technicals (EMA 9/21/50/200, VWAP, RSI, MACD, Bollinger Bands, Supertrend),
     * 52W High/Low, Market Cap, Relative Strength vs Sector/Benchmark, Global Impact, and Options Chain.
     */
    fun loadStockDeepAnalysis(
        symbol: String,
        timeframe: ChartTimeframe = _uiState.value.selectedStockTimeframe
    ) {
        _activeChartSymbol.value = symbol
        val prevSymbol = _uiState.value.activeStockSymbol
        if (prevSymbol != symbol) {
            loadStockOptionsChain(symbol, selectedExpiry = null)
        }
        viewModelScope.launch {
            val resolvedChartKey = if (MarketSessionEngine.isIndianSymbol(symbol)) {
                resolveUpstoxKeyForAppSymbol(symbol)
            } else {
                null
            }
            val prevChartKey = activeChartUpstoxKey
            if (prevChartKey != null && prevChartKey != resolvedChartKey) {
                upstoxClient.candleAggregator.disableCandleInstrument(prevChartKey)
            }
            activeChartUpstoxKey = resolvedChartKey
            if (resolvedChartKey != null) {
                upstoxClient.candleAggregator.enableCandleInstrument(resolvedChartKey)
                upstoxClient.subscriptionManager.replacePriorityTierKeys(
                    priority = UpstoxSubscriptionPriority.TIER_1_ACTIVE_CHART,
                    keys = listOf(resolvedChartKey),
                    mode = UpstoxFeedMode.FULL
                )
            } else {
                upstoxClient.subscriptionManager.replacePriorityTierKeys(
                    priority = UpstoxSubscriptionPriority.TIER_1_ACTIVE_CHART,
                    keys = emptyList(),
                    mode = UpstoxFeedMode.FULL
                )
            }
        }
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    activeStockSymbol = symbol,
                    selectedStockTimeframe = timeframe,
                    stockAnalysisState = AsyncPanelState.Loading
                )
            }
            try {
                val state = _uiState.value
                val cachedQuote = state.allStockQuotes[symbol]
                val parsed = marketProvider.fetchStockTimeframeBars(symbol, timeframe)

                val isIndian = MarketSessionEngine.isIndianSymbol(symbol)
                val sectorPerf = cachedQuote?.let { q ->
                    state.sectorMetrics.firstOrNull { it.sector == q.primarySector }?.pctChange
                }
                val benchmarkPerf = if (isIndian) {
                    state.indices["^NSEI"]?.changePercent
                } else {
                    state.macroQuotes.firstOrNull { it.id == "SP500" }?.changePercent
                }
                val globalImpact = buildGlobalImpactSummary(symbol, state.macroQuotes, state.indices["^NSEI"])

                val analysisNowMs = System.currentTimeMillis()
                if (parsed == null) {
                    if (cachedQuote != null) {
                        val sanitizedFallbackStatus = MarketSessionEngine.sanitizeStatusForSymbol(
                            symbol = symbol,
                            rawStatus = cachedQuote.dataStatus,
                            nowEpochMs = analysisNowMs
                        )
                        val fallbackAnalysis = StockDeepAnalysisEngine.analyzeStock(
                            symbol = symbol,
                            fallbackQuote = cachedQuote,
                            timeframe = timeframe,
                            bars = emptyList(),
                            currentPrice = cachedQuote.price,
                            previousClose = cachedQuote.previousClose,
                            dayHigh = cachedQuote.dayHigh,
                            dayLow = cachedQuote.dayLow,
                            volume = cachedQuote.volume,
                            dataStatus = sanitizedFallbackStatus,
                            source = cachedQuote.source,
                            dataTimestampEpochMs = cachedQuote.lastUpdatedEpochMs,
                            allNews = state.officialNews,
                            nowEpochMs = analysisNowMs,
                            sectorPerfPct = sectorPerf,
                            benchmarkPerfPct = benchmarkPerf,
                            globalImpactSummary = globalImpact
                        )
                        _uiState.update { it.copy(stockAnalysisState = AsyncPanelState.Success(fallbackAnalysis)) }
                    } else {
                        _uiState.update {
                            it.copy(stockAnalysisState = AsyncPanelState.Error("Unable to load real chart data for $symbol (${timeframe.label}). Check connection and retry."))
                        }
                    }
                    return@launch
                }

                val sanitizedParsedStatus = MarketSessionEngine.sanitizeStatusForSymbol(
                    symbol = symbol,
                    rawStatus = parsed.dataStatus,
                    nowEpochMs = analysisNowMs
                )
                val analysis = StockDeepAnalysisEngine.analyzeStock(
                    symbol = symbol,
                    fallbackQuote = cachedQuote,
                    timeframe = timeframe,
                    bars = parsed.bars,
                    currentPrice = parsed.regularMarketPrice,
                    previousClose = parsed.previousClose,
                    dayHigh = parsed.dayHigh,
                    dayLow = parsed.dayLow,
                    volume = parsed.regularMarketVolume,
                    dataStatus = sanitizedParsedStatus,
                    source = if (parsed.exchangeName.startsWith("IIFL", ignoreCase = true)) {
                        "${parsed.exchangeName} Read-Only Backend"
                    } else {
                        "${parsed.exchangeName} Market Feed"
                    },
                    dataTimestampEpochMs = parsed.marketTimeMs,
                    allNews = state.officialNews,
                    nowEpochMs = analysisNowMs,
                    openPrice = parsed.openPrice,
                    fiftyTwoWeekHigh = parsed.fiftyTwoWeekHigh,
                    fiftyTwoWeekLow = parsed.fiftyTwoWeekLow,
                    marketCap = parsed.marketCap,
                    currencySymbol = parsed.currencySymbol,
                    exchangeName = parsed.exchangeName,
                    displayNameOverride = parsed.displayName,
                    sectorPerfPct = sectorPerf,
                    benchmarkPerfPct = benchmarkPerf,
                    globalImpactSummary = globalImpact
                )
                _uiState.update { it.copy(stockAnalysisState = AsyncPanelState.Success(analysis)) }

                // Enrich with concise AI setup explanation asynchronously without blocking UI
                val aiNote = aiService.explainStockSetup(analysis, state.language)
                _uiState.update { current ->
                    val currSuccess = current.stockAnalysisState as? AsyncPanelState.Success
                    if (currSuccess != null && currSuccess.data.symbol == symbol && currSuccess.data.timeframe == timeframe) {
                        current.copy(stockAnalysisState = AsyncPanelState.Success(currSuccess.data.copy(aiNarrativeExplanation = aiNote)))
                    } else current
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Stock deep analysis failed for $symbol", e)
                _uiState.update {
                    it.copy(stockAnalysisState = AsyncPanelState.Error(e.localizedMessage ?: "Failed to analyze $symbol."))
                }
            }
        }
    }

    fun searchGlobalStocks(query: String) {
        _uiState.update { it.copy(globalSearchQuery = query, isSearchingGlobal = true) }
        globalSearchJob?.cancel()
        globalSearchJob = viewModelScope.launch {
            if (query.trim().length >= 2) delay(260L)
            try {
                val results = marketProvider.searchGlobalSymbols(query)
                _uiState.update { it.copy(globalSearchResults = results, isSearchingGlobal = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _uiState.update { it.copy(isSearchingGlobal = false) }
            }
        }
    }

    fun loadStockOptionsChain(symbol: String, selectedExpiry: String? = null) {
        viewModelScope.launch {
            _uiState.update { it.copy(activeStockOptionsChain = AsyncPanelState.Loading) }
            try {
                val chain = marketProvider.fetchOptionsChainForSymbol(symbol, selectedExpiry)
                if (chain != null) {
                    val optionsNowMs = System.currentTimeMillis()
                    val stockQuote = _uiState.value.allStockQuotes[symbol]
                    val sanitizedChainStatus = MarketSessionEngine.sanitizeStatusForSymbol(
                        symbol = symbol,
                        rawStatus = chain.dataStatus,
                        nowEpochMs = optionsNowMs
                    )
                    val summary = AdvancedOptionsIntelligenceEngine.analyzeOptionsIntelligence(
                        symbol = symbol,
                        spotPrice = chain.underlyingPrice ?: 0.0,
                        rows = chain.strikeRows,
                        technicals = stockQuote?.technicals,
                        expiryDateStr = chain.selectedExpiry,
                        dataStatus = sanitizedChainStatus,
                        dataTimestampEpochMs = chain.lastUpdatedEpochMs,
                        nowEpochMs = optionsNowMs
                    )
                    _uiState.update {
                        it.copy(
                            activeStockOptionsChain = AsyncPanelState.Success(chain),
                            optionsIntelligenceSummary = summary
                        )
                    }
                } else {
                    _uiState.update {
                        it.copy(
                            activeStockOptionsChain = AsyncPanelState.Error("Options chain unavailable for $symbol."),
                            optionsIntelligenceSummary = null
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        activeStockOptionsChain = AsyncPanelState.Error(e.localizedMessage ?: "Options chain fetch failed."),
                        optionsIntelligenceSummary = null
                    )
                }
            }
        }
    }

    // =========================================================================
    // PERSISTED CHART PRICE LEVELS PER SYMBOL (Phase 3)
    // =========================================================================

    fun addChartPriceLevel(symbol: String, price: Double, label: String = "") {
        val sym = symbol.trim()
        if (sym.isEmpty() || !price.isFinite() || price <= 0.0) return
        viewModelScope.launch {
            historyDao.insertChartPriceLevel(
                ChartPriceLevelEntity(
                    symbol = sym,
                    price = price,
                    label = label.trim(),
                    createdAtEpochMs = System.currentTimeMillis()
                )
            )
        }
    }

    fun deleteChartPriceLevel(id: Long) {
        viewModelScope.launch {
            historyDao.deleteChartPriceLevel(id)
        }
    }

    fun clearChartPriceLevels(symbol: String) {
        val sym = symbol.trim()
        if (sym.isEmpty()) return
        viewModelScope.launch {
            historyDao.clearChartPriceLevelsForSymbol(sym)
        }
    }

    // =========================================================================
    // CHART-BASED INTRADAY TIPS MULTI-TIMEFRAME & ALERT ORCHESTRATION
    // =========================================================================

    fun setActiveChartTip(tip: IntradayTipSignal?) {
        _uiState.update { it.copy(activeChartTipSignal = tip) }
    }

    fun toggleIntradaySignalAlerts(enabled: Boolean) {
        _uiState.update {
            it.copy(
                intradaySignalAlertsEnabled = enabled,
                userMessage = if (enabled) {
                    "Intraday signal Entry/SL/Target alerts enabled."
                } else {
                    "Intraday signal Entry/SL/Target notifications paused."
                }
            )
        }
    }

    fun selectTipsTimeframe(timeframe: ChartTimeframe, context: Context? = null) {
        if (timeframe !in TIPS_SUPPORTED_TIMEFRAMES) return
        _uiState.update { it.copy(selectedTipsTimeframe = timeframe) }
        recomputeIntradayTipsFromCache(context)
        refreshIntradayTipsCharts(context = context, force = true)
    }

    fun refreshIntradayTipsCharts(context: Context? = null, force: Boolean = false) {
        viewModelScope.launch {
            if (!tipsChartsMutex.tryLock()) return@launch
            try {
                val st = _uiState.value
                val tf = st.selectedTipsTimeframe
                val now = System.currentTimeMillis()
                val candidates = selectTipsChartCandidates(st)
                val toFetch = candidates.filter { sym ->
                    val cached = intradayBarsCache[sym to tf]
                    force || cached == null || (now - cached.fetchedAtMs) > TIPS_CHART_CACHE_TTL_MS
                }
                if (toFetch.isEmpty()) {
                    recomputeIntradayTipsFromCache(context)
                    return@launch
                }

                _uiState.update { it.copy(isLoadingTipsCharts = true) }
                val sem = Semaphore(4)
                val fetchedPairs = coroutineScope {
                    toFetch.map { sym ->
                        async {
                            sem.withPermit {
                                val parsed = marketProvider.fetchStockTimeframeBars(sym, tf)
                                if (parsed != null && parsed.bars.isNotEmpty()) {
                                    Triple(sym, parsed.bars, parsed.dataStatus)
                                } else null
                            }
                        }
                    }.awaitAll().filterNotNull()
                }
                val doneMs = System.currentTimeMillis()
                fetchedPairs.forEach { (sym, bars, status) ->
                    intradayBarsCache[sym to tf] = CachedIntradayBars(bars, doneMs, status)
                }
                _uiState.update { it.copy(isLoadingTipsCharts = false) }
                recomputeIntradayTipsFromCache(context)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Tips multi-timeframe chart refresh failed: ${e.message}")
                _uiState.update { it.copy(isLoadingTipsCharts = false) }
            } finally {
                tipsChartsMutex.unlock()
            }
        }
    }

    private fun currentCachedBarsForTimeframe(
        timeframe: ChartTimeframe,
        nowMs: Long = System.currentTimeMillis()
    ): Map<String, List<OhlcvBar>> {
        return intradayBarsCache
            .filter { (key, entry) ->
                key.second == timeframe && (nowMs - entry.fetchedAtMs) <= TIPS_CHART_STALE_CACHE_MS
            }
            .mapKeys { (key, _) -> key.first }
            .mapValues { (_, entry) -> entry.bars }
    }

    private fun selectTipsChartCandidates(state: TerminalUiState): List<String> {
        val indexSymbols = listOf("^NSEI", "^NSEBANK", "^BSESN", "^CNXFIN", "^NSEMDCP50")
            .filter { state.indices[it]?.price != null }
        val scannerSymbols = state.advancedIntradaySetups.map { it.symbol }
        val moverSymbols = state.allStockQuotes.values
            .sortedByDescending { kotlin.math.abs(it.changePercent) }
            .map { it.symbol }
        val stockCandidates = (scannerSymbols + AdvancedTradingEngine.TOP_FNO_LIQUID_STOCKS + moverSymbols)
            .distinct()
            .filter { state.allStockQuotes.containsKey(it) }
            .take(10)
        return (indexSymbols + stockCandidates).distinct()
    }

    private fun recomputeIntradayTipsFromCache(context: Context?) {
        val st = _uiState.value
        if (st.indices.isEmpty() && st.allStockQuotes.isEmpty()) return
        val now = System.currentTimeMillis()
        val tf = st.selectedTipsTimeframe
        val cachedBars = currentCachedBarsForTimeframe(tf, now)
        val tips = AdvancedTradingEngine.generateIntradayTips(
            indices = st.indices,
            indexDailyBars = st.indexDailyBars,
            stockQuotes = st.allStockQuotes,
            breadthByUniverse = st.breadthByUniverse,
            niftyDerivatives = st.niftyDerivatives,
            bankNiftyDerivatives = st.bankNiftyDerivatives,
            nowEpochMs = now,
            timeframe = tf,
            intradayBarsBySymbol = cachedBars,
            scannerSetups = st.advancedIntradaySetups
        )
        val milestoneAlerts = evaluateAndDispatchTipMilestones(
            tips = tips,
            indices = st.indices,
            stockQuotes = st.allStockQuotes,
            nowMs = now,
            context = if (st.intradaySignalAlertsEnabled) context else null
        )
        _uiState.update { curr ->
            curr.copy(
                intradayTips = tips,
                liveTradeAlerts = if (milestoneAlerts.isNotEmpty()) {
                    (milestoneAlerts + curr.liveTradeAlerts).distinctBy { "${it.symbol}_${it.title}" }.take(25)
                } else curr.liveTradeAlerts
            )
        }
    }

    private fun evaluateAndDispatchTipMilestones(
        tips: List<IntradayTipSignal>,
        indices: Map<String, IndexQuote>,
        stockQuotes: Map<String, StockQuote>,
        nowMs: Long,
        context: Context?
    ): List<LiveTradeAlertEvent> {
        val events = mutableListOf<LiveTradeAlertEvent>()
        tips.forEachIndexed { idx, tip ->
            val livePrice = indices[tip.symbol]?.price ?: stockQuotes[tip.symbol]?.price ?: tip.currentPrice
            val res = AdvancedTradingEngine.evaluateTipSignalMilestone(tip, livePrice, nowMs) ?: return@forEachIndexed
            val (milestoneKey, ev) = res
            val dedupeKey = "${tip.symbol}_${tip.timeframe}_${tip.action.name}_$milestoneKey"
            val prevMs = triggeredTipMilestones[dedupeKey]
            if (prevMs != null && (nowMs - prevMs) < 30L * 60L * 1000L) return@forEachIndexed
            triggeredTipMilestones[dedupeKey] = nowMs
            events += ev
            if (context != null) {
                BreakingNewsNotifier.sendAlert(
                    context = context,
                    title = ev.title,
                    body = ev.message,
                    notificationId = 6100 + (kotlin.math.abs(tip.symbol.hashCode()) % 500) + idx
                )
            }
        }
        return events
    }

    // =========================================================================
    // LIVE TRADE MONITORING & MULTI-CATEGORY WATCHLIST OPERATIONS
    // =========================================================================

    fun trackTipInLiveMonitor(tip: IntradayTipSignal) {
        if (tip.action == IntradayTipAction.WAIT || tip.action == IntradayTipAction.NO_TRADE || tip.stopLoss == null || tip.target1 == null) {
            _uiState.update { it.copy(userMessage = "Only confirmed BUY/SELL signals with SL & Targets can be tracked.") }
            return
        }
        val now = System.currentTimeMillis()
        viewModelScope.launch {
            historyDao.insertLiveMonitoredTrade(
                LiveMonitoredTradeEntity(
                    symbol = tip.symbol,
                    displayName = tip.displayName,
                    action = tip.action.name,
                    entryPrice = tip.currentPrice,
                    currentPrice = tip.currentPrice,
                    initialStopLoss = tip.stopLoss,
                    trailingStopLoss = tip.stopLoss,
                    target1 = tip.target1,
                    target2 = tip.target2 ?: (tip.target1 * 1.01),
                    target3 = tip.target3 ?: (tip.target1 * 1.02),
                    unrealizedPnlPoints = 0.0,
                    unrealizedPnlPct = 0.0,
                    entryStrengthScore = tip.strengthScore,
                    currentStrengthScore = tip.strengthScore,
                    status = LiveTradeStatus.ACTIVE.name,
                    statusReason = "Entry confirmed & live monitoring started at ${String.format(Locale.US, "%,.2f", tip.currentPrice)}.",
                    exitPrice = null,
                    lastAlertMessage = "Entry confirmed (${tip.action.labelEn})",
                    createdAtEpochMs = now,
                    updatedAtEpochMs = now,
                    closedAtEpochMs = null
                )
            )
            _uiState.update {
                it.copy(userMessage = "Tracking ${tip.displayName} (${tip.action.labelEn}) in Live Trade Monitor (Informational only).")
            }
        }
    }

    fun closeLiveMonitoredTrade(trade: LiveMonitoredTrade, reason: String = "Manually closed by trader") {
        val now = System.currentTimeMillis()
        viewModelScope.launch {
            historyDao.updateLiveMonitoredTrade(
                trade.copy(
                    status = LiveTradeStatus.CLOSED_MANUAL,
                    statusReason = reason,
                    exitPrice = trade.currentPrice,
                    updatedAtEpochMs = now,
                    closedAtEpochMs = now
                ).toEntity()
            )
            _uiState.update { it.copy(userMessage = "${trade.displayName} moved to Trade History.") }
        }
    }

    fun deleteLiveMonitoredTrade(id: Long) {
        viewModelScope.launch {
            historyDao.deleteLiveMonitoredTrade(id)
            _uiState.update { it.copy(userMessage = "Removed monitored trade record.") }
        }
    }

    fun addToCategorizedWatchlist(
        symbol: String,
        displayName: String,
        category: WatchlistCategory,
        sector: String = "",
        currencySymbol: String = if (MarketSessionEngine.isIndianSymbol(symbol)) "₹" else "$",
        notes: String = ""
    ) {
        val cleaned = symbol.trim().uppercase(Locale.US)
        if (cleaned.isEmpty()) return
        val finalSym = if (category == WatchlistCategory.US_STOCKS || cleaned.startsWith("^") || cleaned.contains(".")) {
            cleaned
        } else {
            "$cleaned.NS"
        }
        val shortSym = finalSym.removeSuffix(".NS").removeSuffix(".BO")
        viewModelScope.launch {
            val resolvedName = if (displayName.isBlank() || displayName.equals(shortSym, ignoreCase = true)) {
                upstoxInstrumentManager?.resolveByAppOrTradingSymbol(finalSym)?.name ?: displayName.ifBlank { shortSym }
            } else {
                displayName
            }
            historyDao.deleteCategorizedWatchlistBySymbol(finalSym, category.id)
            historyDao.insertCategorizedWatchlistItem(
                CategorizedWatchlistEntity(
                    symbol = finalSym,
                    shortSymbol = shortSym,
                    displayName = resolvedName.ifBlank { shortSym },
                    category = category.id,
                    sector = sector.ifBlank { if (category == WatchlistCategory.US_STOCKS) "US Equity" else "NSE Equity" },
                    currencySymbol = if (category == WatchlistCategory.US_STOCKS) "$" else currencySymbol,
                    notes = notes.trim(),
                    addedAtEpochMs = System.currentTimeMillis()
                )
            )
            _uiState.update {
                it.copy(userMessage = "$shortSym saved to ${category.labelEn} Watchlist.")
            }
        }
    }

    fun removeFromCategorizedWatchlist(id: Long) {
        viewModelScope.launch {
            historyDao.deleteCategorizedWatchlistItem(id)
            _uiState.update { it.copy(userMessage = "Removed from category watchlist.") }
        }
    }

    private fun buildGlobalImpactSummary(
        symbol: String,
        macros: List<MacroQuote>,
        niftyQuote: IndexQuote?
    ): String {
        val nasdaq = macros.firstOrNull { it.id == "NASDAQ" }
        val sp500 = macros.firstOrNull { it.id == "SP500" }
        val ust10y = macros.firstOrNull { it.id == "UST10Y" }
        val brent = macros.firstOrNull { it.id == "BRENT" }
        val usdinr = macros.firstOrNull { it.id == "USDINR" }
        val vix = macros.firstOrNull { it.id == "INDIAVIX" }
        val parts = mutableListOf<String>()
        if (MarketSessionEngine.isIndianSymbol(symbol)) {
            niftyQuote?.changePercent?.let { parts += "NIFTY 50 ${String.format(Locale.US, "%+.2f%%", it)}" }
            vix?.price?.let { parts += "India VIX ${String.format(Locale.US, "%.2f", it)}" }
            usdinr?.price?.let { parts += "USD/INR ₹${String.format(Locale.US, "%.2f", it)}" }
            brent?.price?.let { parts += "Brent $${String.format(Locale.US, "%.1f", it)}" }
            ust10y?.price?.let { parts += "US 10Y ${String.format(Locale.US, "%.2f%%", it)}" }
            nasdaq?.changePercent?.let { parts += "Nasdaq ${String.format(Locale.US, "%+.2f%%", it)}" }
        } else {
            sp500?.changePercent?.let { parts += "S&P 500 ${String.format(Locale.US, "%+.2f%%", it)}" }
            nasdaq?.changePercent?.let { parts += "Nasdaq ${String.format(Locale.US, "%+.2f%%", it)}" }
            ust10y?.price?.let { parts += "US 10Y ${String.format(Locale.US, "%.2f%%", it)}" }
            brent?.price?.let { parts += "Brent Crude $${String.format(Locale.US, "%.1f", it)}" }
        }
        return if (parts.isEmpty()) "Global macro telemetry syncing..." else parts.joinToString(" • ")
    }

    /**
     * Module 5: Generates AI institutional interpretation of FII/DII cash activity.
     */
    fun generateFiiDiiInterpretation() {
        viewModelScope.launch {
            _uiState.update { it.copy(fiiDiiInterpretationState = AsyncPanelState.Loading) }
            val state = _uiState.value
            val recent = fiiDiiHistory.value.take(5)
            val weeklyFii = recent.mapNotNull { it.fiiNetCrore }.takeIf { it.isNotEmpty() }?.sum()
            val weeklyDii = recent.mapNotNull { it.diiNetCrore }.takeIf { it.isNotEmpty() }?.sum()
            val interp = aiService.interpretFiiDii(
                flow = state.fiiDiiFlow,
                weeklyFiiNet = weeklyFii,
                weeklyDiiNet = weeklyDii,
                niftyQuote = state.indices["^NSEI"],
                language = state.language
            )
            _uiState.update { it.copy(fiiDiiInterpretationState = AsyncPanelState.Success(interp)) }
        }
    }

    fun saveDailyReportToCloud(report: DailyMarketReport) {
        val repo = cloudRepository
        if (currentUserId == null || repo == null) {
            _uiState.update {
                it.copy(
                    userMessage = if (it.language == AppLanguage.HI) {
                        "क्लाउड में सहेजने के लिए Watch टैब से Google साइन इन करें।"
                    } else {
                        "Sign in with Google on the Watch tab to save reports to cloud."
                    }
                )
            }
            return
        }
        viewModelScope.launch {
            val res = repo.saveDailyBriefReport(report)
            _uiState.update {
                it.copy(
                    userMessage = if (res.isSuccess) {
                        if (it.language == AppLanguage.HI) "दैनिक AI रिपोर्ट क्लाउड में सहेजी गई।" else "Daily AI Market Report saved to cloud."
                    } else {
                        "Save failed: ${res.exceptionOrNull()?.localizedMessage ?: "Error"}"
                    }
                )
            }
        }
    }

    fun deleteSavedReport(reportId: String) {
        val repo = cloudRepository ?: return
        if (currentUserId == null) return
        viewModelScope.launch {
            repo.deleteSavedReport(reportId)
        }
    }

    fun addStockToWatchlist(
        symbol: String,
        displayName: String,
        sector: String,
        notes: String = "",
        targetPrice: Double? = null,
        stopLoss: Double? = null
    ) {
        val repo = cloudRepository
        if (currentUserId == null || repo == null) {
            _uiState.update {
                it.copy(
                    userMessage = if (it.language == AppLanguage.HI) {
                        "वॉचलिस्ट सिंक के लिए Watch टैब से Google साइन इन करें।"
                    } else {
                        "Sign in with Google on the Watch tab to sync your Cloud Watchlist."
                    }
                )
            }
            return
        }
        viewModelScope.launch {
            val res = repo.addToWatchlist(
                symbol = symbol,
                displayName = displayName,
                sector = sector,
                notes = notes,
                targetPrice = targetPrice,
                stopLoss = stopLoss
            )
            _uiState.update {
                it.copy(
                    userMessage = if (res.isSuccess) {
                        if (it.language == AppLanguage.HI) "$displayName वॉचलिस्ट में जोड़ा गया" else "$displayName added to cloud watchlist"
                    } else {
                        "Watchlist error: ${res.exceptionOrNull()?.localizedMessage ?: "Failed"}"
                    }
                )
            }
        }
    }

    fun updateWatchlistNotes(
        stockId: String,
        notes: String,
        targetPrice: Double?,
        stopLoss: Double?,
        alertsEnabled: Boolean
    ) {
        val repo = cloudRepository ?: return
        if (currentUserId == null) return
        viewModelScope.launch {
            val res = repo.updateWatchlistItem(
                stockId = stockId,
                notes = notes,
                targetPrice = targetPrice,
                stopLoss = stopLoss,
                alertsEnabled = alertsEnabled
            )
            _uiState.update {
                it.copy(
                    userMessage = if (res.isSuccess) "Watchlist updated" else "Update failed"
                )
            }
        }
    }

    fun removeFromWatchlist(stockId: String) {
        val repo = cloudRepository ?: return
        if (currentUserId == null) return
        viewModelScope.launch {
            val res = repo.removeFromWatchlist(stockId)
            _uiState.update {
                it.copy(
                    userMessage = if (res.isSuccess) "Removed from watchlist" else "Remove failed"
                )
            }
        }
    }

    // =========================================================================
    // MODULE 17 & 18: Trading Journal & Smart Alerts CRUD Operations
    // =========================================================================

    fun addTradingJournalEntry(
        instrument: String,
        side: String,
        entryPrice: Double,
        exitPrice: Double,
        stopLoss: Double,
        targetPrice: Double,
        quantity: Int,
        tradeDate: String,
        strategy: String,
        tradeReason: String
    ) {
        val cleaned = instrument.trim().uppercase(Locale.US)
        if (cleaned.isEmpty() || entryPrice <= 0.0 || exitPrice <= 0.0 || quantity <= 0) {
            _uiState.update { it.copy(userMessage = "Enter valid Instrument, Entry, Exit, and Quantity.") }
            return
        }
        val isShort = side.equals("SELL", ignoreCase = true)
        val pnl = if (isShort) (entryPrice - exitPrice) * quantity else (exitPrice - entryPrice) * quantity
        viewModelScope.launch {
            historyDao.insertTradingJournalEntry(
                TradingJournalEntity(
                    instrument = cleaned,
                    side = side,
                    entryPrice = entryPrice,
                    exitPrice = exitPrice,
                    stopLoss = stopLoss,
                    targetPrice = targetPrice,
                    quantity = quantity,
                    profitLossInr = pnl,
                    tradeDate = tradeDate.ifBlank { todayDateStr() },
                    strategy = strategy.ifBlank { "Price Action" },
                    tradeReason = tradeReason.trim(),
                    createdAtEpochMs = System.currentTimeMillis()
                )
            )
            _uiState.update { it.copy(userMessage = "Trade logged in GLOBALMARKET IQ Journal.") }
        }
    }

    fun deleteTradingJournalEntry(id: Long) {
        viewModelScope.launch {
            historyDao.deleteTradingJournalEntry(id)
            _uiState.update { it.copy(userMessage = "Journal entry removed.") }
        }
    }

    fun addSmartAlert(
        instrument: String,
        ruleType: SmartAlertRuleType,
        thresholdValue: Double?,
        context: Context? = null
    ) {
        val raw = instrument.trim().uppercase(Locale.US)
        if (raw.isEmpty()) {
            _uiState.update { it.copy(userMessage = "Enter an instrument (e.g. NIFTY 50, BANK NIFTY, RELIANCE).") }
            return
        }
        if (ruleType.needsThreshold && (thresholdValue == null || thresholdValue <= 0.0)) {
            _uiState.update { it.copy(userMessage = "Enter a valid numeric threshold for ${ruleType.labelEn}.") }
            return
        }
        val normalized = when (raw) {
            "NIFTY", "NIFTY50", "NIFTY 50" -> "NIFTY 50"
            "BANKNIFTY", "BANK NIFTY" -> "BANK NIFTY"
            "SENSEX", "SENSEX30", "SENSEX 30" -> "SENSEX"
            else -> if (raw.endsWith(".NS")) raw else "$raw.NS"
        }
        val label = normalized.removeSuffix(".NS")
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val newId = historyDao.insertSmartAlert(
                SmartAlertEntity(
                    instrument = normalized,
                    displayLabel = label,
                    ruleType = ruleType.name,
                    thresholdValue = thresholdValue,
                    isEnabled = true,
                    lastTriggeredEpochMs = 0L,
                    lastTriggeredSummary = "",
                    createdAtEpochMs = now
                )
            )
            // Immediate check against current loaded quotes so user sees instant trigger if already met
            val state = _uiState.value
            val createdItem = SmartAlertItem(newId, normalized, label, ruleType, thresholdValue, true, 0L, "", now)
            val hits = IntradaySuiteEngine.evaluateSmartAlerts(
                alerts = listOf(createdItem),
                indices = state.indices,
                stocks = state.allStockQuotes,
                niftyDerivatives = state.niftyDerivatives,
                bankNiftyDerivatives = state.bankNiftyDerivatives,
                nowEpochMs = now,
                indexDailyBars = state.indexDailyBars,
                breadthByUniverse = state.breadthByUniverse
            )
            val hit = hits.firstOrNull()
            if (hit != null) {
                historyDao.markSmartAlertTriggered(newId, now, hit.message)
                if (context != null) {
                    BreakingNewsNotifier.sendAlert(context, hit.title, hit.message, notificationId = 4100 + (newId.toInt() % 500))
                }
                _uiState.update { it.copy(userMessage = "Alert triggered: ${hit.message}") }
            } else {
                _uiState.update { it.copy(userMessage = "Smart Alert active for $label (${ruleType.labelEn}).") }
            }
        }
    }

    fun toggleSmartAlert(id: Long, enabled: Boolean) {
        viewModelScope.launch {
            historyDao.updateSmartAlertEnabled(id, enabled)
        }
    }

    fun deleteSmartAlert(id: Long) {
        viewModelScope.launch {
            historyDao.deleteSmartAlert(id)
            _uiState.update { it.copy(userMessage = "Smart Alert deleted.") }
        }
    }

    fun sendTestBreakingNotification(context: Context) {
        val state = _uiState.value
        val topNews = state.officialNews.firstOrNull()
        val title = topNews?.let { "GLOBALMARKET IQ Alert: ${it.sourceName}" }
            ?: "GLOBALMARKET IQ: ${state.marketAssessment.headlineEn}"
        val body = topNews?.title ?: state.marketAssessment.explanationEn
        val sent = BreakingNewsNotifier.sendAlert(context, title, body, notificationId = 3001)
        _uiState.update {
            it.copy(
                userMessage = if (sent) {
                    if (it.language == AppLanguage.HI) "ब्रेकिंग न्यूज़ अलर्ट भेजा गया!" else "Breaking alert notification dispatched!"
                } else {
                    "Notification permission required. Please grant notification access."
                }
            )
        }
    }

    fun saveIiflBackendConfig(rawBaseUrl: String, enableIiflFeed: Boolean) {
        val repo = iiflRepository ?: return
        viewModelScope.launch {
            when (val res = repo.saveConfiguration(rawBaseUrl, enableIiflFeed)) {
                IiflBackendUrlValidation.Unconfigured -> {
                    _uiState.update {
                        it.copy(userMessage = "IIFL backend URL cleared. Using existing public market feeds.")
                    }
                }
                is IiflBackendUrlValidation.Invalid -> {
                    _uiState.update { it.copy(userMessage = res.reason) }
                }
                is IiflBackendUrlValidation.Valid -> {
                    _uiState.update {
                        it.copy(
                            userMessage = if (enableIiflFeed) {
                                "IIFL Read-Only Backend saved (${res.normalizedBaseUrl}). Tap Test Connection to verify."
                            } else {
                                "IIFL Backend URL saved in standby mode."
                            }
                        )
                    }
                }
            }
        }
    }

    fun testIiflBackendConnection(rawOverrideUrl: String? = null) {
        val repo = iiflRepository ?: return
        viewModelScope.launch {
            when (val res = repo.testBackendConnection(rawOverrideUrl)) {
                is IiflResult.Success -> {
                    val sessionLabel = if (res.data.iiflSessionActive == true) {
                        "Connected (server IIFL session active, read-only)"
                    } else {
                        "Backend reachable, but server IIFL session is not logged in yet"
                    }
                    _uiState.update { it.copy(userMessage = sessionLabel) }
                }
                is IiflResult.Unconfigured -> {
                    _uiState.update { it.copy(userMessage = res.reason) }
                }
                is IiflResult.Error -> {
                    _uiState.update { it.copy(userMessage = "IIFL Backend: ${res.message}") }
                }
            }
        }
    }

    fun syncIiflInstrumentMaster(segment: IiflExchangeSegment = IiflExchangeSegment.NSE_EQUITY) {
        val repo = iiflRepository ?: return
        viewModelScope.launch {
            when (val res = repo.fetchInstrumentMaster(segment)) {
                is IiflResult.Success -> {
                    _uiState.update {
                        it.copy(userMessage = "Synced ${res.data.size} ${segment.wireCode} contracts from IIFL backend.")
                    }
                }
                is IiflResult.Unconfigured -> {
                    _uiState.update { it.copy(userMessage = res.reason) }
                }
                is IiflResult.Error -> {
                    _uiState.update { it.copy(userMessage = "Contract Master sync error: ${res.message}") }
                }
            }
        }
    }

    fun clearUserMessage() {
        _uiState.update { it.copy(userMessage = null) }
    }

    companion object {
        private const val TAG = "MarketTerminalVM"
        private const val LIST_SEP = "|||"
        const val FULL_MARKET_REFRESH_INTERVAL_MS = 5L * 60L * 1000L
        const val ACTIVE_TRADE_POLL_INTERVAL_MS = 20_000L
        const val MIN_ACTIVE_TRADE_POLL_GAP_MS = 15_000L
        const val TIPS_CHART_CACHE_TTL_MS = 45_000L
        const val TIPS_CHART_STALE_CACHE_MS = 5L * 60L * 1000L
        val TIPS_SUPPORTED_TIMEFRAMES = listOf(
            ChartTimeframe.M1,
            ChartTimeframe.M3,
            ChartTimeframe.M5,
            ChartTimeframe.M15
        )
        const val MAX_BACKOFF_RETRIES = 3
        const val MAX_WATCHLIST_SUBSCRIPTIONS = 100
        const val MAX_SCANNER_SUBSCRIPTIONS = 25
        const val MAX_BREADTH_SUBSCRIPTIONS = 25
        const val MAX_SEARCH_SELECTED_SUBSCRIPTIONS = 15
        private fun todayDateStr(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

        fun defaultReportTypeForIstClock(): DailyReportType {
            val cal = Calendar.getInstance(TimeZone.getTimeZone("Asia/Kolkata"))
            val mins = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
            return when {
                mins < 9 * 60 -> DailyReportType.PRE_MARKET
                mins <= 15 * 60 + 30 -> DailyReportType.INTRADAY
                else -> DailyReportType.CLOSING
            }
        }

        private fun isIndianMarketHoursIst(): Boolean {
            val cal = Calendar.getInstance(TimeZone.getTimeZone("Asia/Kolkata"))
            val dow = cal.get(Calendar.DAY_OF_WEEK)
            if (dow == Calendar.SATURDAY || dow == Calendar.SUNDAY) return false
            val mins = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
            return mins in (9 * 60 + 15)..(15 * 60 + 30)
        }

        private fun DailyMarketReport.toHistoryEntity(): DailyReportHistoryEntity =
            DailyReportHistoryEntity(
                id = "${reportDate}_${reportType.id}_${System.currentTimeMillis()}",
                reportDate = reportDate,
                reportType = reportType.id,
                title = title,
                overallSentiment = overallSentiment.name,
                confidenceScore = confidenceScore,
                executiveSummary = executiveSummary,
                policyHighlightsJoined = indiaUsPolicyHighlights.joinToString(LIST_SEP),
                affectedSectorsJoined = keyAffectedSectors.joinToString(LIST_SEP),
                watchStocksJoined = keyWatchStocks.joinToString(LIST_SEP),
                intradayPlaybook = intradayPlaybook,
                swingPlaybook = swingPlaybook,
                riskWarningsJoined = riskWarnings.joinToString(LIST_SEP),
                generatedAtIst = generatedAtIst,
                dataSourcesJoined = dataSources.joinToString(LIST_SEP),
                missingDataWarningsJoined = missingDataWarnings.joinToString(LIST_SEP),
                bullishProb = bullishProb,
                bearishProb = bearishProb,
                sidewaysProb = sidewaysProb,
                supportResistanceSummary = supportResistanceSummary,
                generatedByLabel = generatedByLabel,
                languageCode = language.code,
                savedAtEpochMs = System.currentTimeMillis()
            )

        private fun DailyReportHistoryEntity.toDomainReport(): DailyMarketReport {
            fun splitSafe(s: String) = if (s.isBlank()) emptyList() else s.split(LIST_SEP).filter { it.isNotBlank() }
            return DailyMarketReport(
                reportDate = reportDate,
                title = title,
                overallSentiment = NewsSentiment.entries.firstOrNull { it.name == overallSentiment } ?: NewsSentiment.NEUTRAL,
                confidenceScore = confidenceScore,
                executiveSummary = executiveSummary,
                indiaUsPolicyHighlights = splitSafe(policyHighlightsJoined),
                keyAffectedSectors = splitSafe(affectedSectorsJoined),
                keyWatchStocks = splitSafe(watchStocksJoined),
                intradayPlaybook = intradayPlaybook,
                swingPlaybook = swingPlaybook,
                riskWarnings = splitSafe(riskWarningsJoined),
                language = if (languageCode == AppLanguage.HI.code) AppLanguage.HI else AppLanguage.EN,
                reportType = DailyReportType.entries.firstOrNull { it.id == reportType } ?: DailyReportType.INTRADAY,
                generatedAtIst = generatedAtIst,
                dataSources = splitSafe(dataSourcesJoined),
                missingDataWarnings = splitSafe(missingDataWarningsJoined),
                bullishProb = bullishProb,
                bearishProb = bearishProb,
                sidewaysProb = sidewaysProb,
                supportResistanceSummary = supportResistanceSummary,
                generatedByLabel = generatedByLabel
            )
        }

        private fun LiveMonitoredTradeEntity.toDomainTrade(): LiveMonitoredTrade =
            LiveMonitoredTrade(
                id = id,
                symbol = symbol,
                displayName = displayName,
                action = IntradayTipAction.entries.firstOrNull { it.name == action } ?: IntradayTipAction.WAIT,
                entryPrice = entryPrice,
                currentPrice = currentPrice,
                initialStopLoss = initialStopLoss,
                trailingStopLoss = trailingStopLoss,
                target1 = target1,
                target2 = target2,
                target3 = target3,
                unrealizedPnlPoints = unrealizedPnlPoints,
                unrealizedPnlPct = unrealizedPnlPct,
                entryStrengthScore = entryStrengthScore,
                currentStrengthScore = currentStrengthScore,
                status = LiveTradeStatus.entries.firstOrNull { it.name == status } ?: LiveTradeStatus.ACTIVE,
                statusReason = statusReason,
                exitPrice = exitPrice,
                lastAlertMessage = lastAlertMessage,
                createdAtEpochMs = createdAtEpochMs,
                updatedAtEpochMs = updatedAtEpochMs,
                closedAtEpochMs = closedAtEpochMs
            )

        private fun LiveMonitoredTrade.toEntity(): LiveMonitoredTradeEntity =
            LiveMonitoredTradeEntity(
                id = id,
                symbol = symbol,
                displayName = displayName,
                action = action.name,
                entryPrice = entryPrice,
                currentPrice = currentPrice,
                initialStopLoss = initialStopLoss,
                trailingStopLoss = trailingStopLoss,
                target1 = target1,
                target2 = target2,
                target3 = target3,
                unrealizedPnlPoints = unrealizedPnlPoints,
                unrealizedPnlPct = unrealizedPnlPct,
                entryStrengthScore = entryStrengthScore,
                currentStrengthScore = currentStrengthScore,
                status = status.name,
                statusReason = statusReason,
                exitPrice = exitPrice,
                lastAlertMessage = lastAlertMessage,
                createdAtEpochMs = createdAtEpochMs,
                updatedAtEpochMs = updatedAtEpochMs,
                closedAtEpochMs = closedAtEpochMs
            )
        internal fun upstoxConnectionToDataStatus(
            appSymbol: String,
            connState: UpstoxConnectionState,
            nowMs: Long
        ): DataStatus {
            val rawStatus = when (connState) {
                UpstoxConnectionState.LIVE -> DataStatus.LIVE
                UpstoxConnectionState.STALE -> DataStatus.DELAYED
                UpstoxConnectionState.MARKET_CLOSED -> DataStatus.EOD
                UpstoxConnectionState.DISCONNECTED,
                UpstoxConnectionState.CONNECTING,
                UpstoxConnectionState.AUTHENTICATING,
                UpstoxConnectionState.CONNECTED,
                UpstoxConnectionState.UNAUTHORIZED,
                UpstoxConnectionState.ERROR -> DataStatus.UNAVAILABLE
            }
            return MarketSessionEngine.sanitizeStatusForSymbol(appSymbol, rawStatus, nowMs)
        }

        internal fun computePerInstrumentDataStatus(
            appSymbol: String,
            tickTimestampMs: Long?,
            connState: UpstoxConnectionState,
            nowMs: Long,
            staleThresholdMs: Long = com.example.data.remote.upstox.UpstoxCandleAggregator.STALE_TICK_THRESHOLD_MS
        ): DataStatus {
            val baseConnStatus = upstoxConnectionToDataStatus(appSymbol, connState, nowMs)
            if (baseConnStatus != DataStatus.LIVE) {
                return baseConnStatus
            }
            if (tickTimestampMs == null || tickTimestampMs <= 0L) {
                return DataStatus.UNAVAILABLE
            }
            val ageMs = (nowMs - tickTimestampMs).coerceAtLeast(0L)
            return if (ageMs <= staleThresholdMs) {
                DataStatus.LIVE
            } else {
                MarketSessionEngine.sanitizeStatusForSymbol(appSymbol, DataStatus.DELAYED, nowMs)
            }
        }

        internal fun shouldEvaluateNiftySignal(
            prevTickTs: Long,
            currTickTs: Long,
            prevLtp: Double,
            currLtp: Double,
            prevConnState: UpstoxConnectionState?,
            currConnState: UpstoxConnectionState,
            prev3mSig: String,
            curr3mSig: String,
            prev15mSig: String,
            curr15mSig: String
        ): Boolean {
            return prevTickTs != currTickTs ||
                prevLtp != currLtp ||
                prevConnState != currConnState ||
                prev3mSig != curr3mSig ||
                prev15mSig != curr15mSig
        }

        internal fun upsertUpstoxIndexQuote(
            target: MutableMap<String, IndexQuote>,
            appSymbol: String,
            nameEn: String,
            nameHi: String,
            tick: UpstoxTick,
            connState: UpstoxConnectionState,
            nowMs: Long
        ) {
            if (tick.ltp <= 0.0) return
            val existing = target[appSymbol]
            if (existing != null && existing.price != null) {
                if (existing.source.startsWith("UPSTOX", ignoreCase = true) && tick.timestampEpochMs < existing.lastUpdatedEpochMs) {
                    return
                }
                if (!existing.source.startsWith("UPSTOX", ignoreCase = true) &&
                    existing.dataStatus == DataStatus.LIVE &&
                    existing.lastUpdatedEpochMs > tick.timestampEpochMs
                ) {
                    return
                }
            }
            val prevClose = existing?.previousClose ?: tick.closePrice?.takeIf { it > 0.0 }
            val change = if (prevClose != null && prevClose > 0.0) tick.ltp - prevClose else existing?.change
            val pct = if (prevClose != null && prevClose > 0.0 && change != null) {
                (change / prevClose) * 100.0
            } else {
                existing?.changePercent
            }
            val safeStatus = computePerInstrumentDataStatus(appSymbol, tick.timestampEpochMs, connState, nowMs)
            target[appSymbol] = (existing ?: IndexQuote(
                symbol = appSymbol,
                nameEn = nameEn,
                nameHi = nameHi,
                price = null,
                change = null,
                changePercent = null,
                previousClose = prevClose,
                dayHigh = null,
                dayLow = null,
                dataStatus = safeStatus,
                source = "UPSTOX V3",
                lastUpdatedEpochMs = tick.timestampEpochMs
            )).copy(
                price = tick.ltp,
                change = change,
                changePercent = pct,
                previousClose = prevClose,
                dataStatus = safeStatus,
                source = "UPSTOX V3",
                lastUpdatedEpochMs = tick.timestampEpochMs
            )
        }

        internal fun syncUpstoxIndicesStatus(
            indices: Map<String, IndexQuote>,
            connState: UpstoxConnectionState,
            nowMs: Long
        ): Map<String, IndexQuote> {
            if (indices.isEmpty()) return indices
            var changed = false
            var mutable: MutableMap<String, IndexQuote>? = null
            listOf(
                UpstoxInstrumentMapping.APP_SYMBOL_NIFTY_50,
                UpstoxInstrumentMapping.APP_SYMBOL_NIFTY_BANK,
                UpstoxInstrumentMapping.APP_SYMBOL_SENSEX,
                UpstoxInstrumentMapping.APP_SYMBOL_FINNIFTY,
                UpstoxInstrumentMapping.APP_SYMBOL_MIDCPNIFTY,
                UpstoxInstrumentMapping.APP_SYMBOL_INDIA_VIX
            ).forEach { sym ->
                val existing = indices[sym]
                if (existing != null && existing.source.startsWith("UPSTOX", ignoreCase = true)) {
                    val safeStatus = computePerInstrumentDataStatus(sym, existing.lastUpdatedEpochMs, connState, nowMs)
                    if (existing.dataStatus != safeStatus) {
                        if (mutable == null) mutable = indices.toMutableMap()
                        mutable!![sym] = existing.copy(dataStatus = safeStatus)
                        changed = true
                    }
                }
            }
            return if (changed) mutable!! else indices
        }

        internal fun syncUpstoxStocksStatus(
            stocks: Map<String, StockQuote>,
            connState: UpstoxConnectionState,
            nowMs: Long
        ): Map<String, StockQuote> {
            if (stocks.isEmpty()) return stocks
            var mutable: MutableMap<String, StockQuote>? = null
            stocks.forEach { (sym, existing) ->
                if (existing.source.startsWith("UPSTOX", ignoreCase = true)) {
                    val safeStatus = computePerInstrumentDataStatus(sym, existing.lastUpdatedEpochMs, connState, nowMs)
                    if (existing.dataStatus != safeStatus) {
                        if (mutable == null) mutable = stocks.toMutableMap()
                        mutable!![sym] = existing.copy(dataStatus = safeStatus)
                    }
                }
            }
            return mutable ?: stocks
        }

        internal fun syncActiveStockAnalysisStatus(
            analysisState: AsyncPanelState<StockDeepAnalysis>,
            connState: UpstoxConnectionState,
            nowMs: Long
        ): AsyncPanelState<StockDeepAnalysis> {
            val loaded = (analysisState as? AsyncPanelState.Success)?.data ?: return analysisState
            if (!loaded.source.startsWith("UPSTOX", ignoreCase = true)) return analysisState
            val safeStatus = computePerInstrumentDataStatus(loaded.symbol, loaded.dataTimestampEpochMs, connState, nowMs)
            return if (loaded.dataStatus != safeStatus) {
                AsyncPanelState.Success(loaded.copy(dataStatus = safeStatus))
            } else {
                analysisState
            }
        }

        internal fun overlayUpstoxTicksIntoIndices(
            indices: Map<String, IndexQuote>,
            ticks: Map<String, UpstoxTick>,
            connState: UpstoxConnectionState,
            nowMs: Long
        ): Map<String, IndexQuote> {
            if (ticks.isEmpty()) {
                return syncUpstoxIndicesStatus(indices, connState, nowMs)
            }
            val mutable = indices.toMutableMap()
            ticks[UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_50]?.let { tick ->
                upsertUpstoxIndexQuote(
                    target = mutable,
                    appSymbol = UpstoxInstrumentMapping.APP_SYMBOL_NIFTY_50,
                    nameEn = "Nifty 50",
                    nameHi = "निफ्टी 50",
                    tick = tick,
                    connState = connState,
                    nowMs = nowMs
                )
            }
            ticks[UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_BANK]?.let { tick ->
                upsertUpstoxIndexQuote(
                    target = mutable,
                    appSymbol = UpstoxInstrumentMapping.APP_SYMBOL_NIFTY_BANK,
                    nameEn = "Bank Nifty",
                    nameHi = "बैंक निफ्टी",
                    tick = tick,
                    connState = connState,
                    nowMs = nowMs
                )
            }
            ticks[UpstoxInstrumentMapping.UPSTOX_KEY_SENSEX]?.let { tick ->
                upsertUpstoxIndexQuote(
                    target = mutable,
                    appSymbol = UpstoxInstrumentMapping.APP_SYMBOL_SENSEX,
                    nameEn = "Sensex",
                    nameHi = "सेंसेक्स",
                    tick = tick,
                    connState = connState,
                    nowMs = nowMs
                )
            }
            ticks[UpstoxInstrumentMapping.UPSTOX_KEY_FINNIFTY]?.let { tick ->
                upsertUpstoxIndexQuote(
                    target = mutable,
                    appSymbol = UpstoxInstrumentMapping.APP_SYMBOL_FINNIFTY,
                    nameEn = "FinNifty",
                    nameHi = "फिननिफ्टी",
                    tick = tick,
                    connState = connState,
                    nowMs = nowMs
                )
            }
            ticks[UpstoxInstrumentMapping.UPSTOX_KEY_MIDCPNIFTY]?.let { tick ->
                upsertUpstoxIndexQuote(
                    target = mutable,
                    appSymbol = UpstoxInstrumentMapping.APP_SYMBOL_MIDCPNIFTY,
                    nameEn = "Midcap Nifty",
                    nameHi = "मिडकैप निफ्टी",
                    tick = tick,
                    connState = connState,
                    nowMs = nowMs
                )
            }
            ticks[UpstoxInstrumentMapping.UPSTOX_KEY_INDIA_VIX]?.let { tick ->
                upsertUpstoxIndexQuote(
                    target = mutable,
                    appSymbol = UpstoxInstrumentMapping.APP_SYMBOL_INDIA_VIX,
                    nameEn = "India VIX",
                    nameHi = "इंडिया VIX",
                    tick = tick,
                    connState = connState,
                    nowMs = nowMs
                )
            }
            return syncUpstoxIndicesStatus(mutable, connState, nowMs)
        }
    }

    fun generateDiagnosticReport(): String {
        val st = _uiState.value
        val subDiag = st.upstoxSubscriptionDiagnostics
        val now = System.currentTimeMillis()
        return buildString {
            appendLine("=== GLOBALMARKET IQ UPSTOX V3 DIAGNOSTIC REPORT ===")
            appendLine("Generated At: ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(now))} IST")
            appendLine("Connection State: ${st.upstoxConnectionState}")
            appendLine("Token Configured: ${st.upstoxTokenConfigured}")
            appendLine("Last Tick Timestamp: ${if (st.upstoxLastTickMs > 0L) SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(Date(st.upstoxLastTickMs)) else "None"}")
            appendLine("Tick Age: ${st.upstoxTickAgeSeconds?.let { "${it}s" } ?: "N/A"}")
            appendLine("Decoded Tick Count: ${st.upstoxDecodedTickCount}")
            appendLine("Reconnect Attempts: ${st.upstoxReconnectAttempts}")
            appendLine("Last Error: ${st.upstoxLastError ?: "None"}")
            appendLine("NIFTY 50 LTP: ${st.upstoxNiftyLtp ?: st.indices["^NSEI"]?.price ?: "Unavailable"}")
            appendLine("BANK NIFTY LTP: ${st.upstoxBankNiftyLtp ?: st.indices["^NSEBANK"]?.price ?: "Unavailable"}")
            if (st.upstoxConfirmedIndexKeys.containsKey("^BSESN") || st.indices["^BSESN"]?.price != null) {
                val sx = st.indices["^BSESN"]
                appendLine("SENSEX LTP: ${sx?.price ?: "Unavailable"} (${sx?.dataStatus ?: "UNAVAILABLE"})")
            }
            appendLine("Active Subscriptions: ${subDiag.activeTotalCount}/${subDiag.maxTotalLimit} (FULL: ${subDiag.activeFullCount}/${subDiag.maxFullLimit}, LTPC: ${subDiag.activeLtpcCount}/${subDiag.maxLtpcLimit})")
            appendLine("WebSocket Connections Used: 1 / ${subDiag.maxConnectionsStandard} (Standard Max)")
            appendLine("Last Subscription Diff: ${subDiag.lastDiffSummary}")
            appendLine("3m Candles: ${st.upstoxNifty3mStatus} (${st.upstoxNifty3mClosedCount} completed, ${st.upstoxNifty3mIncompleteCount} incomplete)")
            appendLine("15m Candles: ${st.upstoxNifty15mStatus} (${st.upstoxNifty15mClosedCount} completed, ${st.upstoxNifty15mIncompleteCount} incomplete)")
            appendLine("Candle Origin: ${st.upstoxCandleOriginLabel}")
            appendLine("Signal Action: ${st.niftySignalResult?.action?.labelEn ?: "WAIT"}")
            appendLine("Trade Quality Score: ${st.niftySignalResult?.tradeQualityScore?.totalScore ?: "N/A"}/100")
            appendLine("=== END OF DIAGNOSTIC REPORT ===")
        }
    }

    private fun applyUpstoxOverlayToIndices(indices: Map<String, IndexQuote>): Map<String, IndexQuote> {
        return overlayUpstoxTicksIntoIndices(
            indices = indices,
            ticks = upstoxClient.latestTicks.value,
            connState = upstoxClient.connectionState.value,
            nowMs = System.currentTimeMillis()
        )
    }
}
