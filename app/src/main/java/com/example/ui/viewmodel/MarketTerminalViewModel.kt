package com.example.ui.viewmodel

import com.example.domain.config.ClockSkew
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
import com.example.domain.engine.IntradaySetupInputs
import com.example.domain.engine.MarketSessionEngine
import com.example.domain.engine.NiftyOptionSignalEngine
import com.example.domain.engine.OhlcvBar
import com.example.domain.engine.OptionsAnalysisSummary
import com.example.domain.engine.ScannerSetupResult
import com.example.domain.engine.StockDeepAnalysisEngine
import com.example.domain.engine.StockIntradaySignalEngine
import com.example.domain.engine.TechnicalIndicatorEngine
import com.example.domain.engine.TradeQualityScoreEngine
import com.example.domain.model.ApiConnectionStatus
import com.example.domain.model.AppLanguage
import com.example.domain.model.BacktestValidationResult
import com.example.domain.model.BreakoutScannerItem
import com.example.domain.model.CategorizedWatchlistItem
import com.example.domain.model.ChartDiagnosticsTelemetry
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
import com.example.domain.model.NiftyBankNiftyOptionsAnalysis
import com.example.domain.model.NiftySignalResult
import com.example.domain.model.NseSector
import com.example.domain.model.OfficialNewsItem
import com.example.domain.model.OptionContractCandidate
import com.example.domain.model.SectorMetrics
import com.example.domain.model.SectorRotationIntelligence
import com.example.domain.model.SectorRotationSummary
import com.example.domain.model.SmartAlertItem
import com.example.domain.model.SmartAlertRuleType
import com.example.domain.model.StockDeepAnalysis
import com.example.domain.model.StockFilterType
import com.example.domain.model.StockIntradayAction
import com.example.domain.model.StockIntradaySignalResult
import com.example.domain.model.StockOptionsChainData
import com.example.domain.model.StockQuote
import com.example.domain.model.StockRecommendation
import com.example.domain.model.StockTechnicals
import com.example.domain.model.TimeframeTrend
import com.example.domain.model.TrackingDimension
import com.example.domain.model.TradeConfirmationResult
import com.example.domain.model.TradingJournalAnalytics
import com.example.domain.model.TradingJournalItem
import com.example.domain.model.UniverseDetailedBreadth
import com.example.domain.model.WatchlistCategory
import com.example.domain.engine.NiftyBankNiftyOptionsEngine
import com.example.data.remote.upstox.AggregatedTimeframeSnapshot
import com.example.data.remote.upstox.AggregatedUpstoxCandle
import com.example.data.remote.upstox.CandleOrigin
import com.example.data.remote.upstox.CandleSeriesStatus
import com.example.data.remote.upstox.InMemoryUpstoxTokenStorage
import com.example.data.remote.upstox.UpstoxBatchQuoteFetchResult
import com.example.data.remote.upstox.UpstoxCandleAggregator
import com.example.data.remote.upstox.UpstoxConnectionState
import com.example.data.remote.upstox.UpstoxFeedMode
import com.example.data.remote.upstox.UpstoxHistoricalApiStatus
import com.example.data.remote.upstox.UpstoxHistoricalClient
import com.example.data.remote.upstox.UpstoxInstrumentMapping
import com.example.data.remote.upstox.UpstoxInstrumentMasterManager
import com.example.data.remote.upstox.UpstoxInstrumentMasterParser
import com.example.data.remote.upstox.UpstoxMarketQuoteClient
import com.example.data.remote.upstox.UpstoxMasterSyncResult
import com.example.data.remote.upstox.UpstoxOptionApiStatus
import com.example.data.remote.upstox.UpstoxOptionChainClient
import com.example.data.remote.upstox.UpstoxOptionChainResult
import com.example.data.remote.upstox.UpstoxRegistrySyncState
import com.example.data.remote.upstox.UpstoxRestQuote
import com.example.data.remote.upstox.UpstoxSubscriptionDiagnostics
import com.example.data.remote.upstox.UpstoxSubscriptionManager
import com.example.data.remote.upstox.UpstoxSubscriptionPriority
import com.example.data.remote.upstox.UpstoxTick
import com.example.data.remote.upstox.UpstoxTokenStorage
import com.example.data.remote.upstox.UpstoxV3MarketDataClient
import com.example.data.remote.upstox.toDerivativesChainSnapshot
import com.example.data.remote.upstox.toDerivativesChainSnapshotWithLiveTicks
import com.example.data.remote.upstox.UpstoxFuturesOiClient
import com.example.data.remote.upstox.liveFuturesOiFromTick
import com.example.data.remote.upstox.withLiveFuturesOi
import com.example.domain.engine.NseUniverseRegistry
import com.example.util.BreakingNewsNotifier
import com.google.firebase.firestore.FirebaseFirestoreException
import java.util.Calendar
import java.util.TimeZone
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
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
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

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
    val upstoxTokenClearFailed: Boolean = false,
    val upstoxConnectionState: UpstoxConnectionState = UpstoxConnectionState.DISCONNECTED,
    val upstoxLastTickMs: Long = 0L,
    val upstoxTickAgeSeconds: Long? = null,
    val upstoxDecodedTickCount: Long = 0L,
    val upstoxNiftyLtp: Double? = null,
    val upstoxBankNiftyLtp: Double? = null,
    val upstoxSensexLtp: Double? = null,
    val upstoxSensexLastTickMs: Long = 0L,
    val upstoxSensexTickAgeSeconds: Long? = null,
    val upstoxNifty3mStatus: CandleSeriesStatus = CandleSeriesStatus.UNAVAILABLE,
    val upstoxNifty15mStatus: CandleSeriesStatus = CandleSeriesStatus.UNAVAILABLE,
    val upstoxNifty3mClosedCount: Int = 0,
    val upstoxNifty15mClosedCount: Int = 0,
    val upstoxNifty3mIncompleteCount: Int = 0,
    val upstoxNifty15mIncompleteCount: Int = 0,
    val upstoxSensex3mStatus: CandleSeriesStatus = CandleSeriesStatus.UNAVAILABLE,
    val upstoxSensex15mStatus: CandleSeriesStatus = CandleSeriesStatus.UNAVAILABLE,
    val upstoxSensex3mClosedCount: Int = 0,
    val upstoxSensex15mClosedCount: Int = 0,
    val upstoxSensex3mIncompleteCount: Int = 0,
    val upstoxSensex15mIncompleteCount: Int = 0,
    val upstoxCandleOriginLabel: String = CandleOrigin.LOCALLY_AGGREGATED_UPSTOX_TICKS.labelEn,
    val upstoxReconnectAttempts: Int = 0,
    val upstoxLastError: String? = null,
    val upstoxRegistrySync: UpstoxRegistrySyncState = UpstoxRegistrySyncState(),
    val upstoxConfirmedIndexKeys: Map<String, String> = emptyMap(),
    val upstoxSubscriptionDiagnostics: UpstoxSubscriptionDiagnostics = UpstoxSubscriptionDiagnostics(),
    val upstoxRestLastSyncMs: Long = 0L,
    val upstoxRestQuoteCount: Int = 0,
    val upstoxRestBatchSummary: String = "Not fetched yet",
    val upstoxRestLastError: String? = null,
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
    val indexDailyBarsStatus: Map<String, DataStatus> = emptyMap(),
    val indexDailyBarsUpdatedMs: Map<String, Long> = emptyMap(),
    val niftyDerivatives: DerivativesChainSnapshot? = null,
    val bankNiftyDerivatives: DerivativesChainSnapshot? = null,
    val fiiDiiDerivatives: FiiDiiDerivativesData? = null,
    val finniftyDerivatives: DerivativesChainSnapshot? = null,
    val fiiDiiInterpretationState: AsyncPanelState<FiiDiiAiInterpretation> = AsyncPanelState.Idle,
    val backtestResults: Map<String, BacktestValidationResult> = emptyMap(),
    val activeStockSymbol: String? = null,
    val selectedStockTimeframe: ChartTimeframe = ChartTimeframe.M15,
    val stockAnalysisState: AsyncPanelState<StockDeepAnalysis> = AsyncPanelState.Idle,
    val activeChartDiagnostics: ChartDiagnosticsTelemetry? = null,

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

    // Phase 5.9: NSE Stock Intraday Signal Engine Opportunities
    val stockIntradayOpportunities: List<StockIntradaySignalResult> = emptyList(),
    val selectedOpportunityTimeframe: ChartTimeframe = ChartTimeframe.M5,
    val isScanningIntradayOpportunities: Boolean = false,
    val lastOpportunityScanMs: Long = 0L,

    // Phase 3B & 6.0: Advanced Options Intelligence Summaries (Upstox V2 NIFTY 50, BANK NIFTY & SENSEX)
    val optionsIntelligenceSummary: OptionsAnalysisSummary? = null,
    val niftyOptionsIntelligence: NiftyBankNiftyOptionsAnalysis? = null,
    val niftyIntradaySetupInputs: IntradaySetupInputs? = null,
    val bankNiftyOptionsIntelligence: NiftyBankNiftyOptionsAnalysis? = null,
    val sensexOptionsIntelligence: NiftyBankNiftyOptionsAnalysis? = null,
    val sensexDerivatives: DerivativesChainSnapshot? = null,
    val isRefreshingOptionsIntelligence: Boolean = false,
    val selectedNiftyOptionExpiry: String? = null,
    val selectedBankNiftyOptionExpiry: String? = null,
    val selectedSensexOptionExpiry: String? = null,

    // Phase 3C: Advanced Macro Bias Assessment
    val marketBiasAssessment: MarketBiasAssessment? = null,

    // NIFTY 50 & SENSEX Intraday CE/PE Signal Engines
    val niftySignalResult: NiftySignalResult? = null,
    val sensexSignalResult: NiftySignalResult? = null,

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
    private val upstoxInstrumentManager: UpstoxInstrumentMasterManager? = null,
    private val upstoxQuoteClient: UpstoxMarketQuoteClient = UpstoxMarketQuoteClient(tokenStorage = upstoxTokenStorage),
    private val fxCrudeMasterHttp: okhttp3.OkHttpClient = UpstoxInstrumentMasterManager.defaultMasterHttpClient(),
    private val fxCrudeFetcher: com.example.data.remote.upstox.UpstoxFxCrudeFetcher = com.example.data.remote.upstox.UpstoxFxCrudeFetcher(
        openMaster = { url ->
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                val resp = fxCrudeMasterHttp.newCall(okhttp3.Request.Builder().url(url).build()).execute()
                if (!resp.isSuccessful) {
                    resp.close()
                    throw java.io.IOException("HTTP ${resp.code} downloading Upstox master")
                }
                resp.body?.byteStream() ?: throw java.io.IOException("Empty Upstox master response")
            }
        },
        fetchQuotes = { keys ->
            val res = upstoxQuoteClient.fetchFullQuotes(keys)
            res.quotesByKey.mapValues { (_, q) ->
                com.example.data.remote.upstox.UpstoxContractQuote(
                    ltp = q.lastPrice,
                    previousClose = q.previousClose,
                    tickTimestampMs = res.fetchedAtMs,
                    isRestSnapshot = true
                )
            }
        }
    ),
    private val upstoxHistoricalClient: UpstoxHistoricalClient = UpstoxHistoricalClient(tokenStorage = upstoxTokenStorage),
    private val upstoxOptionChainClient: UpstoxOptionChainClient = UpstoxOptionChainClient(tokenStorage = upstoxTokenStorage),
    private val upstoxFuturesOiClient: UpstoxFuturesOiClient = UpstoxFuturesOiClient(
        tokenStorage = upstoxTokenStorage,
        contractResolver = { nowMs -> upstoxInstrumentManager?.resolveNearestNiftyFutures(nowMs) },
        httpExecutor = { url, token -> upstoxQuoteClient.executeRawGet(url, token) }
    )
) : ViewModel() {

    // Hysteresis for the Decision Maker: a switch between "insufficient data" and a real verdict is shown
    // only after it persists for DECISION_FLIP_CONFIRM_REFRESHES consecutive refreshes. Stops SIDEWAYS <-> INSUFFICIENT
    // DATA flicker caused by a factor coverage count hovering at the threshold.
    private var decisionFlipStreak = 0

    private fun stabilizeDecision(next: MarketDecisionSnapshot?): MarketDecisionSnapshot? {
        val prev = _uiState.value.marketDecision
        if (next == null || prev == null) {
            decisionFlipStreak = 0
            return next
        }
        if (next.isInsufficientData == prev.isInsufficientData) {
            decisionFlipStreak = 0
            return next
        }
        decisionFlipStreak += 1
        return if (decisionFlipStreak < DECISION_FLIP_CONFIRM_REFRESHES) {
            prev
        } else {
            decisionFlipStreak = 0
            next
        }
    }

    /** Replaces macro entries with the same id; appends any fresh entry that has no existing id. */
    private fun replaceMacrosById(macros: List<MacroQuote>, fresh: List<MacroQuote>): List<MacroQuote> {
        if (fresh.isEmpty()) return macros
        val byId = fresh.associateBy { it.id }
        val replaced = macros.map { byId[it.id] ?: it }
        val existingIds = macros.map { it.id }.toSet()
        return replaced + fresh.filter { it.id !in existingIds }
    }

    private val _uiState = MutableStateFlow(
        TerminalUiState(
            brokerAdapterConfigured = brokerAdapter.isConfigured() || (iiflRepository?.isBackendUrlValid() == true) || upstoxClient.isConfigured(),
            upstoxTokenConfigured = upstoxTokenStorage.isTokenConfigured(),
            upstoxTokenClearFailed = upstoxTokenStorage.isClearPendingOrFailed(),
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
                    safeLogW("Watchlist stream error", root)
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
                    safeLogW("Saved reports stream error", root)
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
    private val foregroundLock = Any()
    @Volatile
    private var isForeground = true
    @Volatile
    private var isViewModelCleared = false
    private var lastMarketRefreshMs: Long = 0L
    private val refreshMutex = Mutex()
    @Volatile
    private var lastWatchlistUpstoxKeys: List<String> = emptyList()
    private var syncSubscriptionsJob: Job? = null
    private var freshnessMonitorJob: Job? = null
    private var autoRefreshLoopJob: Job? = null
    private var activeTradeMonitorJob: Job? = null
    private var intradayReportSchedulerJob: Job? = null

    private val upstoxKeyToAppSymbol = ConcurrentHashMap<String, String>()
    private val appSymbolToUpstoxKey = ConcurrentHashMap<String, String>()
    private val upstoxKeyDisplayName = ConcurrentHashMap<String, String>()
    private val searchSelectedUpstoxKeys = LinkedHashSet<String>()
    @Volatile private var activeChartUpstoxKey: String? = null
    @Volatile private var activeChartLoadIsIndian: Boolean = false
    @Volatile private var loadStockChartJob: kotlinx.coroutines.Job? = null
    private var lastNiftyEvalTickTs: Long = -1L
    private var lastNiftyEvalLtp: Double = -1.0
    private var lastNiftyEvalConnState: UpstoxConnectionState? = null
    private var lastNiftyEval3mSig: String = ""
    private var lastNiftyEval15mSig: String = ""
    private var lastStockBreadthRecomputeMs: Long = 0L

    private val coreWarmupSessionGeneration = AtomicLong(0L)
    private val coreWarmupLastAttemptMs = ConcurrentHashMap<Pair<String, Int>, Long>()
    private val coreWarmupInFlightJobs = ConcurrentHashMap<Pair<String, Int>, Job>()

    private fun warmUpCoreIndexCandlesIfNeeded(forceHeal: Boolean = false) {
        if (!upstoxTokenStorage.isTokenConfigured()) return
        val nowMs = System.currentTimeMillis()
        val sensexKey = appSymbolToUpstoxKey[UpstoxInstrumentMapping.APP_SYMBOL_SENSEX]
            ?: UpstoxInstrumentMapping.UPSTOX_KEY_SENSEX
        val coreInstruments = listOf(
            UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_50,
            UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_BANK,
            sensexKey
        ).distinct()
        val coreTimeframes = listOf(ChartTimeframe.M3, ChartTimeframe.M15)

        coreInstruments.forEach { instKey ->
            coreTimeframes.forEach { tf ->
                val tfMin = if (tf == ChartTimeframe.M3) 3 else 15
                val snap = upstoxClient.candleAggregator.getSnapshot(instKey, tfMin, nowMs)
                val needsWarmup = snap.completedCandles.size < 35 ||
                    snap.status == CandleSeriesStatus.INCOMPLETE ||
                    snap.status == CandleSeriesStatus.DISCONNECTED ||
                    snap.status == CandleSeriesStatus.UNAVAILABLE ||
                    snap.hasIncompleteCandlesInRecentWindow ||
                    snap.hasMissingIntervalsInRecentWindow ||
                    forceHeal

                if (needsWarmup) {
                    val pairKey = instKey to tfMin
                    val lastAttempt = coreWarmupLastAttemptMs[pairKey] ?: 0L
                    val cooldownMs = if (snap.status == CandleSeriesStatus.INCOMPLETE || forceHeal) 10_000L else 45_000L
                    if (nowMs - lastAttempt >= cooldownMs) {
                        val existingJob = coreWarmupInFlightJobs[pairKey]
                        if (existingJob?.isActive != true) {
                            val warmupGen = coreWarmupSessionGeneration.get()
                            val expectedHistCacheGen = upstoxHistoricalClient.currentCacheGeneration()
                            coreWarmupLastAttemptMs[pairKey] = nowMs
                            val job = viewModelScope.launch(Dispatchers.IO) {
                                try {
                                    if (!shouldSeedWarmupCandlesForSession(
                                            capturedGen = warmupGen,
                                            currentGen = coreWarmupSessionGeneration.get(),
                                            isTokenConfigured = upstoxTokenStorage.isTokenConfigured()
                                        )
                                    ) {
                                        return@launch
                                    }
                                    val res = upstoxHistoricalClient.fetchStockChartCandles(
                                        instrumentKey = instKey,
                                        timeframe = tf,
                                        forceRefresh = forceHeal,
                                        expectedCacheGeneration = expectedHistCacheGen
                                    )
                                    if (!shouldSeedWarmupCandlesForSession(
                                            capturedGen = warmupGen,
                                            currentGen = coreWarmupSessionGeneration.get(),
                                            isTokenConfigured = upstoxTokenStorage.isTokenConfigured()
                                        )
                                    ) {
                                        return@launch
                                    }
                                    val completedNowMs = System.currentTimeMillis()
                                    if (res.apiStatus == com.example.data.remote.upstox.UpstoxHistoricalApiStatus.SUCCESS && res.candles.isNotEmpty()) {
                                        val closedCandles = res.candles.filter { c ->
                                            c.isClosed && !c.isIncomplete &&
                                                c.origin == CandleOrigin.OFFICIAL_EXCHANGE_OHLC &&
                                                c.bucketStartEpochMs >= UpstoxCandleAggregator.MIN_VALID_EPOCH_MS &&
                                                (c.bucketStartEpochMs + tfMin * 60_000L) <= completedNowMs
                                        }
                                        if (closedCandles.isNotEmpty() &&
                                            shouldSeedWarmupCandlesForSession(
                                                capturedGen = warmupGen,
                                                currentGen = coreWarmupSessionGeneration.get(),
                                                isTokenConfigured = upstoxTokenStorage.isTokenConfigured()
                                            )
                                        ) {
                                            upstoxClient.candleAggregator.enableCandleInstrument(
                                                instKey,
                                                nowEpochMs = completedNowMs,
                                                instrumentTimeframes = listOf(3, 15)
                                            )
                                            upstoxClient.candleAggregator.seedHistoricalCandles(
                                                instrumentKey = instKey,
                                                timeframeMinutes = tfMin,
                                                candles = closedCandles,
                                                nowEpochMs = completedNowMs
                                            )
                                        }
                                    } else if (res.apiStatus != com.example.data.remote.upstox.UpstoxHistoricalApiStatus.SUCCESS) {
                                        safeLogW("Core index warm-up status=${res.apiStatus} for $instKey $tf: ${res.errorMessage ?: "no data"}")
                                    }
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    safeLogW("Core index warm-up failed for $instKey $tf: ${e.message}")
                                }
                            }
                            coreWarmupInFlightJobs[pairKey] = job
                            job.invokeOnCompletion {
                                coreWarmupInFlightJobs.remove(pairKey, job)
                            }
                            if (!shouldSeedWarmupCandlesForSession(
                                    capturedGen = warmupGen,
                                    currentGen = coreWarmupSessionGeneration.get(),
                                    isTokenConfigured = upstoxTokenStorage.isTokenConfigured()
                                )
                            ) {
                                coreWarmupInFlightJobs.remove(pairKey, job)
                                job.cancel()
                            }
                        }
                    }
                }
            }
        }
    }

    internal fun registerCoreWarmupJobForTest(pairKey: Pair<String, Int>, job: Job, attemptMs: Long) {
        coreWarmupInFlightJobs.put(pairKey, job)?.let { previous ->
            if (previous !== job) previous.cancel()
        }
        coreWarmupLastAttemptMs[pairKey] = attemptMs
    }

    internal fun coreWarmupInFlightJobCountForTest(): Int = coreWarmupInFlightJobs.size

    internal fun coreWarmupLastAttemptMsCountForTest(): Int = coreWarmupLastAttemptMs.size

    internal fun currentCoreWarmupSessionGenerationForTest(): Long = coreWarmupSessionGeneration.get()

    internal fun triggerCoreWarmupForTest(forceHeal: Boolean = false) = warmUpCoreIndexCandlesIfNeeded(forceHeal)

    internal fun coreWarmupJobForTest(pairKey: Pair<String, Int>): Job? = coreWarmupInFlightJobs[pairKey]

    internal fun loadStockChartJobForTest(): Job? = loadStockChartJob

    private data class CachedIntradayBars(
        val bars: List<OhlcvBar>,
        val fetchedAtMs: Long,
        val dataStatus: DataStatus = DataStatus.DELAYED
    )
    private val intradayBarsCache = mutableMapOf<Pair<String, ChartTimeframe>, CachedIntradayBars>()
    private val tipsChartsMutex = Mutex()
    private val opportunityScanMutex = Mutex()
    private val triggeredTipMilestones = mutableMapOf<String, Long>()

    internal fun isForegroundActiveForTest(): Boolean = isForeground

    fun setAppForeground(foreground: Boolean) {
        val transitionedToBackground: Boolean
        val transitionedToForeground: Boolean
        synchronized(foregroundLock) {
            val wasForeground = isForeground
            isForeground = foreground
            transitionedToBackground = !foreground && wasForeground
            transitionedToForeground = foreground && !wasForeground
        }
        if (transitionedToBackground) {
            syncSubscriptionsJob?.cancel()
            syncSubscriptionsJob = null
            // Pause non-essential Tier 1 chart & Tier 2 subscriptions in background while keeping core index & active trades
            upstoxClient.subscriptionManager.replacePriorityTierKeys(
                UpstoxSubscriptionPriority.TIER_1_ACTIVE_CHART, emptyList(), UpstoxFeedMode.FULL
            )
            upstoxClient.subscriptionManager.replacePriorityTierKeys(
                UpstoxSubscriptionPriority.TIER_2_WATCHLIST, emptyList(), UpstoxFeedMode.LTPC
            )
            upstoxClient.subscriptionManager.replacePriorityTierKeys(
                UpstoxSubscriptionPriority.TIER_2_SCANNER, emptyList(), UpstoxFeedMode.LTPC
            )
            upstoxClient.subscriptionManager.replacePriorityTierKeys(
                UpstoxSubscriptionPriority.TIER_2_BREADTH, emptyList(), UpstoxFeedMode.LTPC
            )
            upstoxClient.subscriptionManager.replacePriorityTierKeys(
                UpstoxSubscriptionPriority.TIER_2_SEARCH_SELECTED, emptyList(), UpstoxFeedMode.LTPC
            )
        } else if (transitionedToForeground) {
            activeChartUpstoxKey?.let { chartKey ->
                upstoxClient.subscriptionManager.replacePriorityTierKeys(
                    UpstoxSubscriptionPriority.TIER_1_ACTIVE_CHART,
                    listOf(chartKey),
                    UpstoxFeedMode.FULL
                )
            }
            val watchlistKeysSnapshot = lastWatchlistUpstoxKeys
            if (watchlistKeysSnapshot.isNotEmpty()) {
                upstoxClient.subscriptionManager.replacePriorityTierKeys(
                    UpstoxSubscriptionPriority.TIER_2_WATCHLIST,
                    watchlistKeysSnapshot,
                    UpstoxFeedMode.LTPC
                )
            }
            synchronized(searchSelectedUpstoxKeys) {
                upstoxClient.subscriptionManager.replacePriorityTierKeys(
                    UpstoxSubscriptionPriority.TIER_2_SEARCH_SELECTED,
                    searchSelectedUpstoxKeys.toList(),
                    UpstoxFeedMode.LTPC
                )
            }
            syncScannerAndBreadthSubscriptions()
            if (upstoxTokenStorage.isTokenConfigured() && !upstoxTokenStorage.isClearPendingOrFailed()) {
                val conn = upstoxClient.connectionState.value
                if (conn == UpstoxConnectionState.DISCONNECTED ||
                    conn == UpstoxConnectionState.ERROR ||
                    conn == UpstoxConnectionState.STALE
                ) {
                    upstoxClient.reconnect()
                }
                warmUpCoreIndexCandlesIfNeeded(forceHeal = true)
            }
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
        upstoxClient.subscriptionManager.ensureCoreIndexSubscriptions(
            keys = UpstoxInstrumentMapping.OFFICIAL_CORE_INDEX_SUBSCRIPTIONS,
            mode = UpstoxFeedMode.FULL
        )
        upstoxClient.candleAggregator.enableCandleInstrument(
            instrumentKey = UpstoxInstrumentMapping.UPSTOX_KEY_SENSEX,
            instrumentTimeframes = listOf(
                UpstoxCandleAggregator.TIMEFRAME_3M,
                UpstoxCandleAggregator.TIMEFRAME_15M
            )
        )
    }

    private fun syncUpstoxSensexCandleTelemetry(nowMs: Long = System.currentTimeMillis()) {
        val sensexKey = appSymbolToUpstoxKey[UpstoxInstrumentMapping.APP_SYMBOL_SENSEX]
            ?: UpstoxInstrumentMapping.UPSTOX_KEY_SENSEX
        val snap3m = upstoxClient.candleAggregator.getSnapshot(sensexKey, 3, nowMs)
        val snap15m = upstoxClient.candleAggregator.getSnapshot(sensexKey, 15, nowMs)
        val sensexTs = upstoxClient.getInstrumentLastTickMs(sensexKey)
        val sensexAgeSec = if (sensexTs in UpstoxCandleAggregator.MIN_VALID_EPOCH_MS..nowMs) {
            ((nowMs - sensexTs) / 1000L).coerceAtLeast(0L)
        } else {
            null
        }
        _uiState.update { current ->
            if (current.upstoxSensexLastTickMs == sensexTs &&
                current.upstoxSensexTickAgeSeconds == sensexAgeSec &&
                current.upstoxSensex3mStatus == snap3m.status &&
                current.upstoxSensex15mStatus == snap15m.status &&
                current.upstoxSensex3mClosedCount == snap3m.completedCandles.size &&
                current.upstoxSensex15mClosedCount == snap15m.completedCandles.size &&
                current.upstoxSensex3mIncompleteCount == snap3m.incompleteCount &&
                current.upstoxSensex15mIncompleteCount == snap15m.incompleteCount
            ) {
                current
            } else {
                current.copy(
                    upstoxSensexLastTickMs = sensexTs,
                    upstoxSensexTickAgeSeconds = sensexAgeSec,
                    upstoxSensex3mStatus = snap3m.status,
                    upstoxSensex15mStatus = snap15m.status,
                    upstoxSensex3mClosedCount = snap3m.completedCandles.size,
                    upstoxSensex15mClosedCount = snap15m.completedCandles.size,
                    upstoxSensex3mIncompleteCount = snap3m.incompleteCount,
                    upstoxSensex15mIncompleteCount = snap15m.incompleteCount
                )
            }
        }
    }

    private fun observeUpstoxTicks() {
        viewModelScope.launch {
            upstoxTokenStorage.isConfiguredFlow.collect { configured ->
                val clearFailed = upstoxTokenStorage.isClearPendingOrFailed()
                _uiState.update { st ->
                    st.copy(
                        upstoxTokenConfigured = configured,
                        upstoxTokenClearFailed = clearFailed,
                        brokerAdapterConfigured = brokerAdapter.isConfigured() || (iiflRepository?.isBackendUrlValid() == true) || configured
                    )
                }
                if (configured && !clearFailed) {
                    upstoxClient.subscriptionManager.ensureCoreIndexSubscriptions(
                        keys = UpstoxInstrumentMapping.OFFICIAL_CORE_INDEX_SUBSCRIPTIONS,
                        mode = UpstoxFeedMode.FULL
                    )
                    upstoxClient.connect()
                    warmUpCoreIndexCandlesIfNeeded(forceHeal = false)
                } else {
                    upstoxClient.disconnect()
                }
            }
        }
        viewModelScope.launch {
            upstoxClient.connectionState.collect { state ->
                val nowMs = System.currentTimeMillis()
                val sensexKey = appSymbolToUpstoxKey[UpstoxInstrumentMapping.APP_SYMBOL_SENSEX]
                    ?: UpstoxInstrumentMapping.UPSTOX_KEY_SENSEX
                val sensexSnap3m = upstoxClient.candleAggregator.getSnapshot(sensexKey, 3, nowMs)
                val sensexSnap15m = upstoxClient.candleAggregator.getSnapshot(sensexKey, 15, nowMs)
                _uiState.update { st ->
                    val downgradedIndices = syncUpstoxIndicesStatus(st.indices, state, nowMs)
                    val downgradedMacros = syncIndiaVixMacroFromIndices(st.macroQuotes, downgradedIndices)
                    val vixChanged = downgradedIndices[UpstoxInstrumentMapping.APP_SYMBOL_INDIA_VIX] !=
                        st.indices[UpstoxInstrumentMapping.APP_SYMBOL_INDIA_VIX]
                    val updatedDecision = if (vixChanged) {
                        MarketDecisionEngine.refreshIndiaVixDecisionFactor(
                            snapshot = st.marketDecision,
                            indices = downgradedIndices,
                            macroQuotes = downgradedMacros,
                            nowEpochMs = nowMs
                        )
                    } else st.marketDecision
                    val syncedStocks = syncUpstoxStocksStatus(st.allStockQuotes, state, nowMs)
                    val syncedAnalysis = syncActiveStockAnalysisStatus(st.stockAnalysisState, state, nowMs)
                    st.copy(
                        upstoxConnectionState = state,
                        upstoxSensex3mStatus = sensexSnap3m.status,
                        upstoxSensex15mStatus = sensexSnap15m.status,
                        upstoxSensex3mClosedCount = sensexSnap3m.completedCandles.size,
                        upstoxSensex15mClosedCount = sensexSnap15m.completedCandles.size,
                        upstoxSensex3mIncompleteCount = sensexSnap3m.incompleteCount,
                        upstoxSensex15mIncompleteCount = sensexSnap15m.incompleteCount,
                        indices = downgradedIndices,
                        macroQuotes = downgradedMacros,
                        marketDecision = stabilizeDecision(updatedDecision),
                        allStockQuotes = syncedStocks,
                        stockAnalysisState = syncedAnalysis,
                        activeChartDiagnostics = (syncedAnalysis as? AsyncPanelState.Success)?.data?.chartDiagnostics
                            ?: st.activeChartDiagnostics
                    )
                }
                if (state == UpstoxConnectionState.CONNECTED || state == UpstoxConnectionState.LIVE) {
                    warmUpCoreIndexCandlesIfNeeded(forceHeal = false)
                }
                evaluateUpstoxNiftySignal(nowMs)
            }
        }
        viewModelScope.launch {
            upstoxClient.perInstrumentLastTickMs.collect { perInstMap ->
                val niftyTs = perInstMap[UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_50] ?: 0L
                val sensexKey = appSymbolToUpstoxKey[UpstoxInstrumentMapping.APP_SYMBOL_SENSEX]
                    ?: UpstoxInstrumentMapping.UPSTOX_KEY_SENSEX
                val sensexTs = perInstMap[sensexKey] ?: 0L
                val nowMs = System.currentTimeMillis()
                val ageSec = if (niftyTs > 0L && niftyTs <= nowMs) {
                    ((nowMs - niftyTs) / 1000L).coerceAtLeast(0L)
                } else {
                    null
                }
                val sensexAgeSec = if (sensexTs in UpstoxCandleAggregator.MIN_VALID_EPOCH_MS..nowMs) {
                    ((nowMs - sensexTs) / 1000L).coerceAtLeast(0L)
                } else {
                    null
                }
                _uiState.update {
                    it.copy(
                        upstoxLastTickMs = niftyTs,
                        upstoxTickAgeSeconds = ageSec,
                        upstoxSensexLastTickMs = sensexTs,
                        upstoxSensexTickAgeSeconds = sensexAgeSec
                    )
                }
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
                val nowMs = System.currentTimeMillis()
                syncUpstoxSensexCandleTelemetry(nowMs)
                evaluateUpstoxNiftySignalIfNeeded(nowMs)
                warmUpCoreIndexCandlesIfNeeded(forceHeal = false)
            }
        }
        viewModelScope.launch {
            upstoxClient.latestTicks.collect { ticks ->
                if (ticks.isEmpty() || isViewModelCleared) return@collect
                val tickGen = coreWarmupSessionGeneration.get()
                val nowMs = System.currentTimeMillis()
                val upstoxConn = upstoxClient.connectionState.value
                _uiState.update { st ->
                    if (isViewModelCleared || coreWarmupSessionGeneration.get() != tickGen || !upstoxTokenStorage.isTokenConfigured()) {
                        return@update st
                    }
                    val updatedIndices = st.indices.toMutableMap()
                    var niftyLtp = st.upstoxNiftyLtp
                    var bankNiftyLtp = st.upstoxBankNiftyLtp
                    var sensexLtp = st.upstoxSensexLtp
                    var updatedStocks: MutableMap<String, StockQuote>? = null
                    var updatedStockAnalysis = st.stockAnalysisState

                    ticks.forEach { (key, tick) ->
                        if (!tick.ltp.isFinite() || tick.ltp <= 0.0) return@forEach
                        if (tick.timestampEpochMs < UpstoxCandleAggregator.MIN_VALID_EPOCH_MS ||
                            tick.timestampEpochMs > nowMs + UpstoxCandleAggregator.DEFAULT_MAX_FUTURE_SKEW_MS
                        ) {
                            return@forEach
                        }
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
                                sensexLtp = tick.ltp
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
                            tick.timestampEpochMs >= (currAnalysis.lastWsTickTimestampMs ?: 0L)
                        ) {
                            val perStatus = computePerInstrumentDataStatus(
                                appSymbol = appSym,
                                tickTimestampMs = tick.timestampEpochMs,
                                connState = upstoxConn,
                                nowMs = nowMs
                            )
                            val tfMin = chartTimeframeToMinutes(currAnalysis.timeframe)
                            val aggSnap = if (tfMin in UpstoxCandleAggregator.ALL_SUPPORTED_TIMEFRAMES) {
                                upstoxClient.candleAggregator.getSnapshot(key, tfMin, nowMs)
                            } else null
                            val updatedBars = if (aggSnap != null) {
                                mergeHistoricalWithAggregatorBars(
                                    baseBars = currAnalysis.bars,
                                    aggregatorSnapshot = aggSnap,
                                    includeForming = true
                                )
                            } else currAnalysis.bars
                            val trend15mDir = if (tfMin < 15) {
                                val snap15 = upstoxClient.candleAggregator.getSnapshot(key, 15, nowMs)
                                if (snap15.completedCandles.size >= 21) {
                                    computeTrendDirectionFromBars(snap15.completedCandles.map { it.toOhlcvBar() })
                                } else null
                            } else null
                            val lastBar = updatedBars.lastOrNull()
                            val isLastClosed = lastBar != null &&
                                ((lastBar.timestampSec * 1000L + tfMin * 60_000L) <= nowMs)
                            val indexDerivSnapshot = when (key) {
                                UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_50 -> st.niftyDerivatives
                                UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_BANK -> st.bankNiftyDerivatives
                                else -> null
                            }
                            val (indexPcr, indexOiAligned) = if (!StockDeepAnalysisEngine.isEquitySymbol(appSym) && indexDerivSnapshot != null) {
                                val expectedIdx = if (key == UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_BANK) {
                                    "BANK NIFTY"
                                } else {
                                    "NIFTY 50"
                                }
                                NiftyOptionSignalEngine.resolveOiPcrInputs(
                                    explicitPcr = null,
                                    explicitOiAligned = null,
                                    derivatives = indexDerivSnapshot,
                                    isCeDirection = (trend15mDir ?: if (tick.ltp >= (currAnalysis.ema21 ?: tick.ltp)) TimeframeTrend.BULLISH else TimeframeTrend.BEARISH) != TimeframeTrend.BEARISH,
                                    nowEpochMs = nowMs,
                                    expectedIndexName = expectedIdx
                                )
                            } else {
                                null to false
                            }
                            val recomputed = applyLiveTickToStockAnalysis(
                                currAnalysis = currAnalysis,
                                instrumentKey = key,
                                tick = tick,
                                updatedBars = updatedBars,
                                perStatus = perStatus,
                                candleAggregationStatus = aggSnap?.status?.name
                                    ?: currAnalysis.chartDiagnostics?.candleAggregationStatus
                                    ?: "UNAVAILABLE",
                                wsSubscriptionStatus = "SUBSCRIBED (FULL)",
                                trend15mDirection = trend15mDir,
                                isLastCandleConfirmedClosed = isLastClosed,
                                pcr = indexPcr,
                                isOiBullishOrBearish = indexOiAligned,
                                allNews = st.officialNews,
                                nowMs = nowMs
                            )
                            updatedStockAnalysis = AsyncPanelState.Success(recomputed)
                        }
                    }

                    val finalStocks = updatedStocks ?: st.allStockQuotes
                    val finalActiveDiag = (updatedStockAnalysis as? AsyncPanelState.Success)?.data?.chartDiagnostics
                        ?: st.activeChartDiagnostics
                    val shouldRecomputeBreadth = updatedStocks != null &&
                        (nowMs - lastStockBreadthRecomputeMs >= 1_500L)
                    val vixChanged = updatedIndices[UpstoxInstrumentMapping.APP_SYMBOL_INDIA_VIX] !=
                        st.indices[UpstoxInstrumentMapping.APP_SYMBOL_INDIA_VIX]
                    val updatedMacros = if (vixChanged) {
                        syncIndiaVixMacroFromIndices(st.macroQuotes, updatedIndices)
                    } else st.macroQuotes
                    val updatedDecision = if (vixChanged) {
                        MarketDecisionEngine.refreshIndiaVixDecisionFactor(
                            snapshot = st.marketDecision,
                            indices = updatedIndices,
                            macroQuotes = updatedMacros,
                            nowEpochMs = nowMs
                        )
                    } else st.marketDecision
                    if (shouldRecomputeBreadth) {
                        lastStockBreadthRecomputeMs = nowMs
                        val breadthMap = MarketUniverse.entries.associateWith { universe ->
                            MarketAnalyticsEngine.computeUniverseBreadth(
                                universe = universe,
                                deduplicatedQuotes = finalStocks,
                                indexQuotes = updatedIndices
                            )
                        }
                        val detailedBreadth = MarketUniverse.entries.associateWith { univ ->
                            AdvancedTradingEngine.computeDetailedUniverseBreadth(univ, finalStocks)
                        }
                        val sectors = MarketAnalyticsEngine.computeSectorScanner(
                            deduplicatedQuotes = finalStocks,
                            previousSectorPctMap = previousSectorPctMap
                        )
                        val niftyBreadth = breadthMap[MarketUniverse.NIFTY_50] ?: st.breadthByUniverse[MarketUniverse.NIFTY_50]
                        val assessment = if (niftyBreadth != null) {
                            MarketAnalyticsEngine.assessMarketStrengthAndDivergence(
                                niftyChangePct = updatedIndices["^NSEI"]?.changePercent,
                                breadth = niftyBreadth
                            )
                        } else st.marketAssessment
                        val rotation = MarketAnalyticsEngine.computeSectorRotation(
                            sortedSectors = sectors,
                            openingLeaderSector = openingLeaderSector ?: sectors.firstOrNull()?.sector
                        )
                        val sectorRotationIntel = IntradaySuiteEngine.computeSectorRotationIntelligence(
                            sectorMetrics = sectors,
                            niftyQuote = updatedIndices["^NSEI"]
                        )
                        st.copy(
                            indices = updatedIndices,
                            macroQuotes = updatedMacros,
                            marketDecision = stabilizeDecision(updatedDecision),
                            upstoxNiftyLtp = niftyLtp,
                            upstoxBankNiftyLtp = bankNiftyLtp,
                            upstoxSensexLtp = sensexLtp,
                            allStockQuotes = finalStocks,
                            breadthByUniverse = breadthMap,
                            detailedBreadthByUniverse = detailedBreadth,
                            isBreadthUsingCachedData = false,
                            marketAssessment = assessment,
                            sectorMetrics = sectors,
                            sectorRotation = rotation,
                            sectorRotationIntel = sectorRotationIntel,
                            stockAnalysisState = updatedStockAnalysis,
                            activeChartDiagnostics = finalActiveDiag
                        )
                    } else {
                        st.copy(
                            indices = updatedIndices,
                            macroQuotes = updatedMacros,
                            marketDecision = stabilizeDecision(updatedDecision),
                            upstoxNiftyLtp = niftyLtp,
                            upstoxBankNiftyLtp = bankNiftyLtp,
                            upstoxSensexLtp = sensexLtp,
                            allStockQuotes = finalStocks,
                            stockAnalysisState = updatedStockAnalysis,
                            activeChartDiagnostics = finalActiveDiag
                        )
                    }
                }
                // Only re-evaluate NIFTY 50 option signal when NIFTY data or NIFTY candles actually changed
                evaluateUpstoxNiftySignalIfNeeded(nowMs)
            }
        }
        // 1-second Upstox freshness monitor: detects STALE / MARKET_CLOSED and updates per-instrument freshness
        if (freshnessMonitorJob?.isActive == true) return
        freshnessMonitorJob = viewModelScope.launch {
            while (isActive) {
                delay(1_000L)
                if (!isForeground) continue
                val nowMs = System.currentTimeMillis()
                upstoxClient.refreshFreshnessState(nowMs)
                val conn = upstoxClient.connectionState.value
                val niftyTickTs = upstoxClient.getInstrumentLastTickMs(UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_50)
                val ageSec = if (niftyTickTs > 0L && niftyTickTs <= nowMs) {
                    ((nowMs - niftyTickTs) / 1000L).coerceAtLeast(0L)
                } else {
                    null
                }
                val sensexKey = appSymbolToUpstoxKey[UpstoxInstrumentMapping.APP_SYMBOL_SENSEX]
                    ?: UpstoxInstrumentMapping.UPSTOX_KEY_SENSEX
                val sensexTickTs = upstoxClient.getInstrumentLastTickMs(sensexKey)
                val sensexAgeSec = if (sensexTickTs in UpstoxCandleAggregator.MIN_VALID_EPOCH_MS..nowMs) {
                    ((nowMs - sensexTickTs) / 1000L).coerceAtLeast(0L)
                } else {
                    null
                }
                val sensexSnap3m = upstoxClient.candleAggregator.getSnapshot(sensexKey, 3, nowMs)
                val sensexSnap15m = upstoxClient.candleAggregator.getSnapshot(sensexKey, 15, nowMs)
                _uiState.update { st ->
                    val syncedIndices = syncUpstoxIndicesStatus(st.indices, conn, nowMs)
                    val syncedMacros = syncIndiaVixMacroFromIndices(st.macroQuotes, syncedIndices)
                    val vixChanged = syncedIndices[UpstoxInstrumentMapping.APP_SYMBOL_INDIA_VIX] !=
                        st.indices[UpstoxInstrumentMapping.APP_SYMBOL_INDIA_VIX]
                    val updatedDecision = if (vixChanged) {
                        MarketDecisionEngine.refreshIndiaVixDecisionFactor(
                            snapshot = st.marketDecision,
                            indices = syncedIndices,
                            macroQuotes = syncedMacros,
                            nowEpochMs = nowMs
                        )
                    } else st.marketDecision
                    val syncedStocks = syncUpstoxStocksStatus(st.allStockQuotes, conn, nowMs)
                    val syncedAnalysis = syncActiveStockAnalysisStatus(st.stockAnalysisState, conn, nowMs)
                    val sensexChanged = sensexTickTs != st.upstoxSensexLastTickMs ||
                        sensexAgeSec != st.upstoxSensexTickAgeSeconds ||
                        sensexSnap3m.status != st.upstoxSensex3mStatus ||
                        sensexSnap15m.status != st.upstoxSensex15mStatus ||
                        sensexSnap3m.completedCandles.size != st.upstoxSensex3mClosedCount ||
                        sensexSnap15m.completedCandles.size != st.upstoxSensex15mClosedCount ||
                        sensexSnap3m.incompleteCount != st.upstoxSensex3mIncompleteCount ||
                        sensexSnap15m.incompleteCount != st.upstoxSensex15mIncompleteCount
                    if (niftyTickTs == st.upstoxLastTickMs &&
                        ageSec == st.upstoxTickAgeSeconds &&
                        !sensexChanged &&
                        syncedIndices === st.indices &&
                        syncedMacros === st.macroQuotes &&
                        updatedDecision === st.marketDecision &&
                        syncedStocks === st.allStockQuotes &&
                        syncedAnalysis === st.stockAnalysisState
                    ) {
                        st
                    } else {
                        st.copy(
                            upstoxLastTickMs = niftyTickTs,
                            upstoxTickAgeSeconds = ageSec,
                            upstoxSensexLastTickMs = sensexTickTs,
                            upstoxSensexTickAgeSeconds = sensexAgeSec,
                            upstoxSensex3mStatus = sensexSnap3m.status,
                            upstoxSensex15mStatus = sensexSnap15m.status,
                            upstoxSensex3mClosedCount = sensexSnap3m.completedCandles.size,
                            upstoxSensex15mClosedCount = sensexSnap15m.completedCandles.size,
                            upstoxSensex3mIncompleteCount = sensexSnap3m.incompleteCount,
                            upstoxSensex15mIncompleteCount = sensexSnap15m.incompleteCount,
                            indices = syncedIndices,
                            macroQuotes = syncedMacros,
                            marketDecision = stabilizeDecision(updatedDecision),
                            allStockQuotes = syncedStocks,
                            stockAnalysisState = syncedAnalysis,
                            activeChartDiagnostics = (syncedAnalysis as? AsyncPanelState.Success)?.data?.chartDiagnostics
                                ?: st.activeChartDiagnostics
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
                    upstoxTokenConfigured = true,
                    upstoxTokenClearFailed = false,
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
        coreWarmupSessionGeneration.incrementAndGet()
        val jobsToCancel = coreWarmupInFlightJobs.values.toList()
        coreWarmupInFlightJobs.clear()
        jobsToCancel.forEach { it.cancel() }
        coreWarmupLastAttemptMs.clear()
        if (activeChartLoadIsIndian || activeChartUpstoxKey != null) {
            val chartJobToCancel = loadStockChartJob
            if (chartJobToCancel != null && loadStockChartJob === chartJobToCancel) {
                loadStockChartJob = null
            }
            activeChartUpstoxKey = null
            activeChartLoadIsIndian = false
            chartJobToCancel?.cancel()
        }
        val tokenCleared = upstoxTokenStorage.clearAnalyticsToken()
        val clearFailed = !tokenCleared || upstoxTokenStorage.isClearPendingOrFailed()
        upstoxHistoricalClient.clearCache()
        upstoxOptionChainClient.clearCache()
        upstoxQuoteClient.clearCache()
        upstoxClient.disconnectAndClearSession()
        _uiState.update { st ->
            val cleanedIndices = removeUpstoxSensexQuote(st.indices)
            st.copy(
                indices = cleanedIndices,
                upstoxTokenConfigured = false,
                upstoxTokenClearFailed = clearFailed,
                upstoxLastTickMs = 0L,
                upstoxTickAgeSeconds = null,
                upstoxDecodedTickCount = 0L,
                upstoxNiftyLtp = null,
                upstoxBankNiftyLtp = null,
                upstoxSensexLtp = null,
                upstoxSensexLastTickMs = 0L,
                upstoxSensexTickAgeSeconds = null,
                upstoxNifty3mStatus = CandleSeriesStatus.UNAVAILABLE,
                upstoxNifty15mStatus = CandleSeriesStatus.UNAVAILABLE,
                upstoxNifty3mClosedCount = 0,
                upstoxNifty15mClosedCount = 0,
                upstoxNifty3mIncompleteCount = 0,
                upstoxNifty15mIncompleteCount = 0,
                upstoxSensex3mStatus = CandleSeriesStatus.UNAVAILABLE,
                upstoxSensex15mStatus = CandleSeriesStatus.UNAVAILABLE,
                upstoxSensex3mClosedCount = 0,
                upstoxSensex15mClosedCount = 0,
                upstoxSensex3mIncompleteCount = 0,
                upstoxSensex15mIncompleteCount = 0,
                niftyOptionsIntelligence = null,
                bankNiftyOptionsIntelligence = null,
                sensexOptionsIntelligence = null,
                niftyDerivatives = null,
                bankNiftyDerivatives = null,
                sensexDerivatives = null,
                selectedNiftyOptionExpiry = null,
                selectedBankNiftyOptionExpiry = null,
                selectedSensexOptionExpiry = null,
                userMessage = if (!clearFailed) {
                    "Upstox Analytics Token cleared from secure storage."
                } else {
                    "Failed to clear Upstox Analytics Token from secure storage. Feed disconnected; please retry."
                }
            )
        }
        evaluateUpstoxNiftySignal(System.currentTimeMillis())
    }

    fun reconnectUpstoxFeed() {
        if (upstoxTokenStorage.isClearPendingOrFailed() || !upstoxTokenStorage.isTokenConfigured()) {
            _uiState.update {
                it.copy(
                    upstoxTokenConfigured = false,
                    upstoxTokenClearFailed = upstoxTokenStorage.isClearPendingOrFailed(),
                    userMessage = if (upstoxTokenStorage.isClearPendingOrFailed()) {
                        "Previous token clear failed — retry Clear Token or save a new token before reconnecting."
                    } else {
                        "No Upstox Analytics Token configured."
                    }
                )
            }
            return
        }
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
                    val sensexKey = confirmed[UpstoxInstrumentMapping.APP_SYMBOL_SENSEX]
                        ?: UpstoxInstrumentMapping.UPSTOX_KEY_SENSEX
                    upstoxClient.candleAggregator.enableCandleInstrument(
                        instrumentKey = sensexKey,
                        instrumentTimeframes = listOf(
                            UpstoxCandleAggregator.TIMEFRAME_3M,
                            UpstoxCandleAggregator.TIMEFRAME_15M
                        )
                    )
                    val coreKeys = buildList {
                        add(UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_50)
                        add(UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_BANK)
                        add(sensexKey)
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
                safeLogW("Controlled Upstox master startup sync skipped: ${e.message}")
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
                lastWatchlistUpstoxKeys = keys
                if (isForeground) {
                    upstoxClient.subscriptionManager.replacePriorityTierKeys(
                        priority = UpstoxSubscriptionPriority.TIER_2_WATCHLIST,
                        keys = keys,
                        mode = UpstoxFeedMode.LTPC
                    )
                }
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

        syncSubscriptionsJob?.cancel()
        if (isViewModelCleared || !viewModelScope.isActive) return
        syncSubscriptionsJob = viewModelScope.launch {
            val scannerKeys = scannerSymbols.mapNotNull { resolveUpstoxKeyForAppSymbol(it) }
            val breadthKeys = breadthUniverseSymbols.mapNotNull { resolveUpstoxKeyForAppSymbol(it) }
            if (!isForeground) return@launch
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
        loadStockChartJob?.cancel()
        loadStockChartJob = null
        loadOptionsChainJob?.cancel()
        loadOptionsChainJob = null
        optionsChainRequestGeneration.incrementAndGet()
        latestRequestedOptionsSymbol = null
        _activeChartSymbol.value = ""
        val prevKey = activeChartUpstoxKey
        activeChartUpstoxKey = null
        activeChartLoadIsIndian = false
        if (prevKey != null) {
            upstoxClient.candleAggregator.disableCandleInstrument(prevKey)
        }
        upstoxClient.subscriptionManager.replacePriorityTierKeys(
            priority = UpstoxSubscriptionPriority.TIER_1_ACTIVE_CHART,
            keys = emptyList(),
            mode = UpstoxFeedMode.FULL
        )
        _uiState.update {
            it.copy(
                activeStockSymbol = null,
                activeChartDiagnostics = null,
                activeStockOptionsChain = AsyncPanelState.Idle,
                optionsIntelligenceSummary = null
            )
        }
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
                refreshUpstoxOptionsIntelligenceInternal(forceRefresh = true)
            } catch (e: Exception) {
                safeLogW("Manual Nifty option signal refresh failed: ${e.message}")
            }
        }
    }

    fun refreshUpstoxOptionsIntelligence(forceRefresh: Boolean = true) {
        viewModelScope.launch {
            refreshUpstoxOptionsIntelligenceInternal(forceRefresh = forceRefresh)
        }
    }

    fun selectOptionsExpiry(isBankNifty: Boolean, expiry: String) {
        _uiState.update { st ->
            if (isBankNifty) {
                st.copy(selectedBankNiftyOptionExpiry = expiry)
            } else {
                st.copy(selectedNiftyOptionExpiry = expiry)
            }
        }
        refreshUpstoxOptionsIntelligence(forceRefresh = true)
    }

    fun selectSensexOptionsExpiry(expiry: String) {
        _uiState.update { st -> st.copy(selectedSensexOptionExpiry = expiry) }
        refreshUpstoxOptionsIntelligence(forceRefresh = true)
    }

    private data class UpstoxOptionsBatchOutput(
        val niftyAnalysis: NiftyBankNiftyOptionsAnalysis,
        val bankAnalysis: NiftyBankNiftyOptionsAnalysis,
        val sensexAnalysis: NiftyBankNiftyOptionsAnalysis,
        val niftyDeriv: DerivativesChainSnapshot?,
        val bankDeriv: DerivativesChainSnapshot?,
        val sensexDeriv: DerivativesChainSnapshot?,
        val optionErrorMsg: String?,
        val niftyOptionKeys: Set<String> = emptySet(),
        val niftyIntradayInputs: IntradaySetupInputs? = null
    )

    /** Nearest NIFTY futures (key, previous OI), cached per IST day: the exchange previous OI does not change intraday. */
    private var niftyFuturesBaselineCache: Triple<String, String, Long>? = null

    private suspend fun resolveNiftyFuturesBaseline(nowMs: Long): Pair<String, Long?>? {
        val contract = upstoxInstrumentManager?.resolveNearestNiftyFutures(nowMs) ?: return null
        val key = contract.instrumentKey.takeIf { it.startsWith("NSE_FO|") } ?: return null
        val day = SimpleDateFormat("yyyy-MM-dd", Locale.US)
            .apply { timeZone = TimeZone.getTimeZone("Asia/Kolkata") }
            .format(Date(nowMs))
        niftyFuturesBaselineCache?.let { (cachedDay, cachedKey, cachedPrevOi) ->
            if (cachedDay == day && cachedKey == key) return key to cachedPrevOi
        }
        val rest = upstoxFuturesOiClient.fetchNearestNiftyFuturesOi()
        val previousOi = rest.previousOi?.takeIf { rest.instrumentKey == key && it > 0L }
        if (previousOi != null) niftyFuturesBaselineCache = Triple(day, key, previousOi)
        return key to previousOi
    }

    private suspend fun fetchAndBuildUpstoxOptionsBatch(
        forceRefresh: Boolean,
        indicesOverride: Map<String, IndexQuote>? = null
    ): UpstoxOptionsBatchOutput {
        val st = _uiState.value
        val sensexKey = appSymbolToUpstoxKey[UpstoxInstrumentMapping.APP_SYMBOL_SENSEX]
            ?: UpstoxInstrumentMapping.UPSTOX_KEY_SENSEX
        val (niftyChainRes, bankChainRes, sensexChainRes) = coroutineScope {
            val nDef = async {
                upstoxOptionChainClient.fetchOptionChain(
                    instrumentKey = UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_50,
                    expiryDate = st.selectedNiftyOptionExpiry,
                    forceRefresh = forceRefresh
                )
            }
            val bDef = async {
                upstoxOptionChainClient.fetchOptionChain(
                    instrumentKey = UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_BANK,
                    expiryDate = st.selectedBankNiftyOptionExpiry,
                    forceRefresh = forceRefresh
                )
            }
            val sDef = async {
                upstoxOptionChainClient.fetchOptionChain(
                    instrumentKey = sensexKey,
                    expiryDate = st.selectedSensexOptionExpiry,
                    forceRefresh = forceRefresh
                )
            }
            Triple(nDef.await(), bDef.await(), sDef.await())
        }
        val nowMs = System.currentTimeMillis()
        val aggregator = upstoxClient.candleAggregator
        val activeIndices = indicesOverride ?: st.indices

        val niftySpot = st.upstoxNiftyLtp ?: activeIndices["^NSEI"]?.price
        val bankSpot = st.upstoxBankNiftyLtp ?: activeIndices["^NSEBANK"]?.price
        val sensexSpot = st.upstoxSensexLtp ?: activeIndices[UpstoxInstrumentMapping.APP_SYMBOL_SENSEX]?.price

        val niftySpotStatus = upstoxClient.getInstrumentDataStatus(
            UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_50,
            UpstoxInstrumentMapping.APP_SYMBOL_NIFTY_50,
            nowMs
        ).let { wsStatus ->
            if (wsStatus == DataStatus.UNAVAILABLE && activeIndices["^NSEI"]?.dataStatus != null) {
                activeIndices["^NSEI"]?.dataStatus ?: wsStatus
            } else wsStatus
        }

        val bankSpotStatus = upstoxClient.getInstrumentDataStatus(
            UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_BANK,
            UpstoxInstrumentMapping.APP_SYMBOL_NIFTY_BANK,
            nowMs
        ).let { wsStatus ->
            if (wsStatus == DataStatus.UNAVAILABLE && activeIndices["^NSEBANK"]?.dataStatus != null) {
                activeIndices["^NSEBANK"]?.dataStatus ?: wsStatus
            } else wsStatus
        }

        val sensexSpotStatus = upstoxClient.getInstrumentDataStatus(
            sensexKey,
            UpstoxInstrumentMapping.APP_SYMBOL_SENSEX,
            nowMs
        ).let { wsStatus ->
            if (wsStatus == DataStatus.UNAVAILABLE && activeIndices[UpstoxInstrumentMapping.APP_SYMBOL_SENSEX]?.dataStatus != null) {
                activeIndices[UpstoxInstrumentMapping.APP_SYMBOL_SENSEX]?.dataStatus ?: wsStatus
            } else wsStatus
        }

        val niftyAnalysis = NiftyBankNiftyOptionsEngine.evaluateOptionsIntelligence(
            indexName = "NIFTY 50",
            instrumentKey = UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_50,
            chainResult = niftyChainRes,
            spotPriceOverride = niftySpot,
            spotDataStatus = niftySpotStatus,
            snapshot15m = aggregator.getSnapshot(UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_50, 15, nowMs),
            snapshot3m = aggregator.getSnapshot(UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_50, 3, nowMs),
            nowEpochMs = nowMs
        )
        val bankAnalysis = NiftyBankNiftyOptionsEngine.evaluateOptionsIntelligence(
            indexName = "BANK NIFTY",
            instrumentKey = UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_BANK,
            chainResult = bankChainRes,
            spotPriceOverride = bankSpot,
            spotDataStatus = bankSpotStatus,
            snapshot15m = aggregator.getSnapshot(UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_BANK, 15, nowMs),
            snapshot3m = aggregator.getSnapshot(UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_BANK, 3, nowMs),
            nowEpochMs = nowMs
        )
        val sensexAnalysis = NiftyBankNiftyOptionsEngine.evaluateOptionsIntelligence(
            indexName = "SENSEX",
            instrumentKey = sensexKey,
            chainResult = sensexChainRes,
            spotPriceOverride = sensexSpot,
            spotDataStatus = sensexSpotStatus,
            snapshot15m = aggregator.getSnapshot(sensexKey, 15, nowMs),
            snapshot3m = aggregator.getSnapshot(sensexKey, 3, nowMs),
            nowEpochMs = nowMs
        )

        // Nearest NIFTY futures: current OI from its WebSocket FULL tick, change % against the exchange previous OI.
        val niftyFuturesBaseline = try {
            resolveNiftyFuturesBaseline(nowMs)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
        val niftyFuturesLive = niftyFuturesBaseline?.let { (futuresKey, previousOi) ->
            liveFuturesOiFromTick(
                tick = upstoxClient.latestTicks.value[futuresKey],
                previousOi = previousOi,
                nowMs = nowMs,
                isMarketOpen = MarketSessionEngine.evaluateSession(nowMs).isIndianExchangeOpen
            )
        }
        val niftyDeriv = if (niftyChainRes.apiStatus == UpstoxOptionApiStatus.SUCCESS && niftyChainRes.strikes.isNotEmpty()) {
            niftyChainRes.toDerivativesChainSnapshotWithLiveTicks("NIFTY 50", upstoxClient.latestTicks.value, nowMs)
                .withLiveFuturesOi(niftyFuturesLive)
        } else null
        val bankDeriv = if (bankChainRes.apiStatus == UpstoxOptionApiStatus.SUCCESS && bankChainRes.strikes.isNotEmpty()) {
            bankChainRes.toDerivativesChainSnapshot("BANK NIFTY", nowMs)
        } else null
        val sensexDeriv = if (sensexChainRes.apiStatus == UpstoxOptionApiStatus.SUCCESS && sensexChainRes.strikes.isNotEmpty()) {
            sensexChainRes.toDerivativesChainSnapshot("SENSEX", nowMs)
        } else null

        val optionErrorMsg = listOfNotNull(
            niftyChainRes.errorMessage,
            bankChainRes.errorMessage,
            sensexChainRes.errorMessage
        ).firstOrNull { it.isNotBlank() }

        // Every NIFTY CE/PE leg key, so the WebSocket feed delivers ticks for the whole chain (needed for LIVE coverage).
        // Plus the NIFTY futures key, so its FULL tick (open interest) is delivered.
        val niftyOptionKeys = (niftyChainRes.strikes
            .flatMap { listOfNotNull(it.callOption?.instrumentKey, it.putOption?.instrumentKey) }
            .filter { it.startsWith("NSE_FO|") } + listOfNotNull(niftyFuturesBaseline?.first))
            .toSet()

        // Intraday setup checklist inputs: NIFTY 3-minute candles, NIFTY daily candles and the chain expiry.
        val niftyIntradayInputs = IntradaySetupInputs(
            nowEpochMs = nowMs,
            spot = niftySpot,
            marketOpen = MarketSessionEngine.evaluateSession(nowMs).isIndianExchangeOpen,
            bars = aggregator.getSnapshot(UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_50, 3, nowMs)
                .completedCandles.map { it.toOhlcvBar() },
            dailyBars = st.indexDailyBars["^NSEI"].orEmpty(),
            expiryDate = niftyChainRes.expiryDate
        )

        return UpstoxOptionsBatchOutput(
            niftyAnalysis = niftyAnalysis,
            bankAnalysis = bankAnalysis,
            sensexAnalysis = sensexAnalysis,
            niftyDeriv = niftyDeriv,
            bankDeriv = bankDeriv,
            sensexDeriv = sensexDeriv,
            optionErrorMsg = optionErrorMsg,
            niftyOptionKeys = niftyOptionKeys,
            niftyIntradayInputs = niftyIntradayInputs
        )
    }

    private suspend fun refreshUpstoxOptionsIntelligenceInternal(forceRefresh: Boolean) {
        _uiState.update { it.copy(isRefreshingOptionsIntelligence = true) }
        try {
            val batch = fetchAndBuildUpstoxOptionsBatch(forceRefresh = forceRefresh)
            applyUpstoxOptionsBatchOutput(batch)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            safeLogW("Phase 6.0 option chain refresh failed: ${e.message}")
            _uiState.update {
                it.copy(
                    isRefreshingOptionsIntelligence = false,
                    userMessage = "Options intelligence refresh failed: ${e.message}"
                )
            }
        }
    }

    private fun applyUpstoxOptionsBatchOutput(batch: UpstoxOptionsBatchOutput) {
        val nowMs = System.currentTimeMillis()
        _uiState.update { current ->
            val resolvedNiftyDeriv = resolveEffectiveDerivativesSnapshot(
                indexName = "NIFTY 50",
                incomingUpstox = batch.niftyDeriv,
                existingSnapshot = current.niftyDerivatives,
                fallbackStub = null,
                nowEpochMs = nowMs
            )
            val resolvedBankDeriv = resolveEffectiveDerivativesSnapshot(
                indexName = "BANK NIFTY",
                incomingUpstox = batch.bankDeriv,
                existingSnapshot = current.bankNiftyDerivatives,
                fallbackStub = null,
                nowEpochMs = nowMs
            )
            val updatedSummary = computeOptionsSummaryForDerivatives(
                niftyDerivatives = resolvedNiftyDeriv,
                bankNiftyDerivatives = resolvedBankDeriv,
                finniftyDerivatives = current.finniftyDerivatives,
                indices = current.indices,
                stockQuotes = current.allStockQuotes,
                nowEpochMs = nowMs
            )
            val hasLoadedMarket = current.indices.isNotEmpty() || current.allStockQuotes.isNotEmpty()
            val updatedDecision = if (hasLoadedMarket) {
                MarketDecisionEngine.computeDecisionSnapshot(
                    indices = current.indices,
                    indexDailyBars = current.indexDailyBars,
                    macroQuotes = current.macroQuotes,
                    fiiDiiFlow = current.fiiDiiFlow,
                    niftyDerivatives = resolvedNiftyDeriv,
                    bankNiftyDerivatives = resolvedBankDeriv,
                    breadthByUniverse = current.breadthByUniverse,
                    sectorMetrics = current.sectorMetrics,
                    officialNews = current.officialNews,
                    nowEpochMs = nowMs,
                    indexDailyBarsStatus = current.indexDailyBarsStatus,
                    indexDailyBarsUpdatedMs = current.indexDailyBarsUpdatedMs
                )
            } else current.marketDecision
            val updatedConfirmations = if (hasLoadedMarket) {
                IntradaySuiteEngine.computeTradeConfirmations(
                    indices = current.indices,
                    indexDailyBars = current.indexDailyBars,
                    macroQuotes = current.macroQuotes,
                    niftyDerivatives = resolvedNiftyDeriv,
                    bankNiftyDerivatives = resolvedBankDeriv,
                    breadthByUniverse = current.breadthByUniverse,
                    nowEpochMs = nowMs
                )
            } else current.tradeConfirmations
            val updatedCommandCenter = if (hasLoadedMarket && updatedDecision != null) {
                IntradaySuiteEngine.buildCommandCenterSnapshot(
                    indices = current.indices,
                    macroQuotes = current.macroQuotes,
                    fiiDiiFlow = current.fiiDiiFlow,
                    niftyDerivatives = resolvedNiftyDeriv,
                    breadth = current.breadthByUniverse[MarketUniverse.NIFTY_50],
                    decision = updatedDecision,
                    sectorRotationIntel = current.sectorRotationIntel,
                    breakoutItems = current.breakoutItems,
                    tradeConfirmations = updatedConfirmations,
                    economicEvents = current.economicCalendar,
                    nowEpochMs = nowMs
                )
            } else current.commandCenter
            val updatedTips = if (hasLoadedMarket) {
                val activeTf = current.selectedTipsTimeframe
                AdvancedTradingEngine.generateIntradayTips(
                    indices = current.indices,
                    indexDailyBars = current.indexDailyBars,
                    stockQuotes = current.allStockQuotes,
                    breadthByUniverse = current.breadthByUniverse,
                    niftyDerivatives = resolvedNiftyDeriv,
                    bankNiftyDerivatives = resolvedBankDeriv,
                    nowEpochMs = nowMs,
                    timeframe = activeTf,
                    intradayBarsBySymbol = currentCachedBarsForTimeframe(activeTf, nowMs),
                    scannerSetups = current.advancedIntradaySetups
                )
            } else current.intradayTips

            current.copy(
                isRefreshingOptionsIntelligence = false,
                niftyOptionsIntelligence = batch.niftyAnalysis,
                niftyIntradaySetupInputs = batch.niftyIntradayInputs,
                bankNiftyOptionsIntelligence = if (com.example.domain.config.FeatureFlags.bankNiftyOptionsEnabled) batch.bankAnalysis else null,
                sensexOptionsIntelligence = batch.sensexAnalysis,
                niftyDerivatives = resolvedNiftyDeriv,
                bankNiftyDerivatives = if (com.example.domain.config.FeatureFlags.bankNiftyOptionsEnabled) resolvedBankDeriv else null,
                sensexDerivatives = batch.sensexDeriv ?: current.sensexDerivatives,
                optionsIntelligenceSummary = updatedSummary,
                marketDecision = stabilizeDecision(updatedDecision),
                tradeConfirmations = updatedConfirmations,
                commandCenter = updatedCommandCenter,
                intradayTips = updatedTips,
                userMessage = batch.optionErrorMsg ?: current.userMessage
            )
        }
        syncActiveOptionSubscriptions(batch.niftyAnalysis, batch.sensexAnalysis, batch.niftyOptionKeys)
        if (upstoxClient.latestTicks.value.containsKey(UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_50) ||
            _uiState.value.indices.containsKey(UpstoxInstrumentMapping.APP_SYMBOL_NIFTY_50)
        ) {
            evaluateUpstoxNiftySignal(nowMs)
        }
        evaluateUpstoxSensexSignal(nowMs)
    }

    /**
     * Subscribes active NIFTY 50 & SENSEX CE/PE candidate keys under TIER_1_ACTIVE_OPTIONS at FULL mode.
     * Unsubscribes automatically via replacePriorityTierKeys when candidates are cleared or no longer needed.
     */
    private fun syncActiveOptionSubscriptions(
        niftyAnalysis: NiftyBankNiftyOptionsAnalysis?,
        sensexAnalysis: NiftyBankNiftyOptionsAnalysis?,
        niftyOptionKeys: Set<String> = emptySet()
    ) {
        val activeKeys = buildSet {
            addAll(niftyOptionKeys)
            niftyAnalysis?.recommendedCandidate?.instrumentKey?.takeIf { it.startsWith("NSE_FO|") }?.let { add(it) }
            niftyAnalysis?.ceCandidates?.firstOrNull { it.isLiquid }?.instrumentKey?.takeIf { it.startsWith("NSE_FO|") }?.let { add(it) }
            niftyAnalysis?.peCandidates?.firstOrNull { it.isLiquid }?.instrumentKey?.takeIf { it.startsWith("NSE_FO|") }?.let { add(it) }
            sensexAnalysis?.recommendedCandidate?.instrumentKey?.takeIf { it.startsWith("BSE_FO|") }?.let { add(it) }
            sensexAnalysis?.ceCandidates?.firstOrNull { it.isLiquid }?.instrumentKey?.takeIf { it.startsWith("BSE_FO|") }?.let { add(it) }
            sensexAnalysis?.peCandidates?.firstOrNull { it.isLiquid }?.instrumentKey?.takeIf { it.startsWith("BSE_FO|") }?.let { add(it) }
        }
        upstoxClient.subscriptionManager.replacePriorityTierKeys(
            priority = UpstoxSubscriptionPriority.TIER_1_ACTIVE_OPTIONS,
            keys = activeKeys,
            mode = UpstoxFeedMode.FULL
        )
    }

    /**
     * Overlays a verified WebSocket FULL tick onto an option candidate while keeping REST_SNAPSHOT
     * completely separate from WS LIVE status. Never promotes REST data to LIVE.
     */
    private fun overlayLiveOptionTick(
        candidate: OptionContractCandidate?,
        upstoxTicks: Map<String, UpstoxTick>,
        connState: UpstoxConnectionState,
        nowMs: Long
    ): OptionContractCandidate? {
        if (candidate == null) return null
        val wsTick = upstoxTicks[candidate.instrumentKey] ?: return candidate
        if (!wsTick.ltp.isFinite() || wsTick.ltp <= 0.0) return candidate
        val isMarketOpen = MarketSessionEngine.evaluateSession(nowMs).isIndianExchangeOpen
        val tickTs = wsTick.timestampEpochMs
        val isFreshWs = connState == UpstoxConnectionState.LIVE &&
            isMarketOpen &&
            tickTs > 0L &&
            tickTs <= nowMs &&
            (nowMs - tickTs) <= com.example.domain.config.OptionTradingCostConfig.OPTION_TICK_MAX_AGE_MS
        val tickStatus = when {
            !isMarketOpen -> DataStatus.EOD
            isFreshWs -> DataStatus.LIVE
            tickTs > 0L && tickTs <= nowMs -> DataStatus.STALE
            else -> DataStatus.UNAVAILABLE
        }
        val mergedBid = wsTick.bid?.takeIf { it.isFinite() && it > 0.0 } ?: candidate.bid
        val mergedAsk = wsTick.ask?.takeIf { it.isFinite() && it > 0.0 } ?: candidate.ask
        val recomputedSpread = com.example.domain.config.OptionTradingCostConfig.computeSpreadPctFromBidAsk(mergedBid, mergedAsk)
        return candidate.copy(
            ltp = wsTick.ltp,
            bid = mergedBid,
            ask = mergedAsk,
            spreadPct = recomputedSpread,
            volume = if (wsTick.volume > 0L) wsTick.volume else candidate.volume,
            oi = wsTick.openInterest ?: candidate.oi,
            exchangeTimestampMs = tickTs,
            dataStatus = tickStatus
        )
    }

    private fun evaluateUpstoxSensexSignal(nowMs: Long = System.currentTimeMillis()) {
        val st = _uiState.value
        val connState = upstoxClient.connectionState.value
        val aggregator = upstoxClient.candleAggregator
        val sensexKey = UpstoxInstrumentMapping.UPSTOX_KEY_SENSEX
        val snap15m = aggregator.getSnapshot(sensexKey, 15, nowMs)
        val snap3m = aggregator.getSnapshot(sensexKey, 3, nowMs)

        val upstoxTicks = upstoxClient.latestTicks.value
        val upstoxSensexTick = upstoxTicks[sensexKey]
        val sensexQuote = st.indices[UpstoxInstrumentMapping.APP_SYMBOL_SENSEX]

        val cmp = upstoxSensexTick?.ltp?.takeIf { it.isFinite() && it > 0.0 && upstoxSensexTick.instrumentKey == sensexKey }
            ?: sensexQuote?.price?.takeIf { it.isFinite() && it > 0.0 }
            ?: 0.0
        val sensexWsTickTs = upstoxSensexTick?.timestampEpochMs?.takeIf { it > 0L }
            ?: upstoxClient.getInstrumentLastTickMs(sensexKey).takeIf { it > 0L }
            ?: 0L
        val sensexSignalTickTs = sensexWsTickTs.takeIf { it > 0L }
            ?: sensexQuote?.lastUpdatedEpochMs?.takeIf { it > 0L }
            ?: 0L
        val sensexDataStatus = if (!cmp.isFinite() || cmp <= 0.0) {
            DataStatus.UNAVAILABLE
        } else if (upstoxSensexTick != null && upstoxSensexTick.ltp.isFinite() && upstoxSensexTick.ltp > 0.0) {
            computePerInstrumentDataStatus(
                appSymbol = UpstoxInstrumentMapping.APP_SYMBOL_SENSEX,
                tickTimestampMs = sensexWsTickTs,
                connState = connState,
                nowMs = nowMs
            )
        } else if (sensexQuote != null) {
            UpstoxMarketQuoteClient.classifyRestSnapshotStatus(
                snapshotTsMs = sensexQuote.lastUpdatedEpochMs,
                nowMs = nowMs,
                isExchangeOpen = MarketSessionEngine.evaluateSession(nowMs).isIndianExchangeOpen
            )
        } else {
            DataStatus.UNAVAILABLE
        }

        val sensexOptAnalysis = st.sensexOptionsIntelligence
        val overlaidRecommended = overlayLiveOptionTick(sensexOptAnalysis?.recommendedCandidate, upstoxTicks, connState, nowMs)
        val overlaidCandidates = buildList {
            overlaidRecommended?.let { add(it) }
            sensexOptAnalysis?.ceCandidates.orEmpty().forEach { c ->
                overlayLiveOptionTick(c, upstoxTicks, connState, nowMs)?.let { add(it) }
            }
            sensexOptAnalysis?.peCandidates.orEmpty().forEach { c ->
                overlayLiveOptionTick(c, upstoxTicks, connState, nowMs)?.let { add(it) }
            }
        }
        val sensexSignal = com.example.domain.engine.SensexOptionSignalEngine.evaluateFromUpstoxCandles(
            cmp = cmp,
            change = sensexQuote?.change ?: 0.0,
            changePercent = sensexQuote?.changePercent ?: 0.0,
            connectionState = connState,
            snapshot15m = snap15m,
            snapshot3m = snap3m,
            lastTickTimestampMs = sensexSignalTickTs,
            nowEpochMs = nowMs,
            previousSignal = st.sensexSignalResult,
            derivatives = st.sensexDerivatives,
            explicitCmpStatus = sensexDataStatus,
            selectedOptionCandidate = overlaidRecommended,
            optionCandidates = overlaidCandidates
        )
        _uiState.update { it.copy(sensexSignalResult = sensexSignal) }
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

        val verifiedNiftyQuote = indexQuoteNifty?.takeIf {
            it.symbol == UpstoxInstrumentMapping.APP_SYMBOL_NIFTY_50 || it.symbol == UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_50
        }

        val cmp = upstoxNiftyTick?.ltp?.takeIf { it.isFinite() && it > 0.0 && upstoxNiftyTick.instrumentKey == UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_50 }
            ?: verifiedNiftyQuote?.price?.takeIf { it.isFinite() && it > 0.0 }
            ?: 0.0

        // Strict per-instrument NIFTY 50 timestamp: NO global upstoxClient.lastTickTimestampMs.value fallback
        val niftyWsTickTs = upstoxNiftyTick?.timestampEpochMs?.takeIf { it > 0L }
            ?: upstoxClient.getInstrumentLastTickMs(UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_50).takeIf { it > 0L }
            ?: 0L
        val niftySignalTickTs = niftyWsTickTs.takeIf { it > 0L }
            ?: verifiedNiftyQuote?.lastUpdatedEpochMs?.takeIf { it > 0L }
            ?: 0L

        val niftyDataStatus = if (!cmp.isFinite() || cmp <= 0.0) {
            DataStatus.UNAVAILABLE
        } else if (upstoxNiftyTick != null && upstoxNiftyTick.ltp.isFinite() && upstoxNiftyTick.ltp > 0.0 && upstoxNiftyTick.instrumentKey == UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_50) {
            computePerInstrumentDataStatus(
                appSymbol = UpstoxInstrumentMapping.APP_SYMBOL_NIFTY_50,
                tickTimestampMs = niftyWsTickTs,
                connState = connState,
                nowMs = nowMs
            )
        } else if (verifiedNiftyQuote != null && verifiedNiftyQuote.source.equals("UPSTOX V3", ignoreCase = true)) {
            computePerInstrumentDataStatus(
                appSymbol = UpstoxInstrumentMapping.APP_SYMBOL_NIFTY_50,
                tickTimestampMs = niftySignalTickTs,
                connState = connState,
                nowMs = nowMs
            )
        } else if (verifiedNiftyQuote != null) {
            UpstoxMarketQuoteClient.classifyRestSnapshotStatus(
                snapshotTsMs = verifiedNiftyQuote.lastUpdatedEpochMs,
                nowMs = nowMs,
                isExchangeOpen = MarketSessionEngine.evaluateSession(nowMs).isIndianExchangeOpen
            )
        } else {
            DataStatus.UNAVAILABLE
        }

        val prevClose = upstoxNiftyTick?.closePrice?.takeIf { it.isFinite() && it > 0.0 } ?: verifiedNiftyQuote?.previousClose
        val change = if (cmp.isFinite() && cmp > 0.0 && prevClose != null) cmp - prevClose else (verifiedNiftyQuote?.change ?: 0.0)
        val pct = if (cmp.isFinite() && cmp > 0.0 && prevClose != null && prevClose > 0.0) (change / prevClose) * 100.0 else (verifiedNiftyQuote?.changePercent ?: 0.0)

        val niftyOptAnalysis = st.niftyOptionsIntelligence
        val overlaidSelectedNifty = overlayLiveOptionTick(niftyOptAnalysis?.recommendedCandidate, upstoxTicks, connState, nowMs)
        val niftyOptCandidates = buildList {
            overlaidSelectedNifty?.let { add(it) }
            niftyOptAnalysis?.ceCandidates.orEmpty().forEach { c ->
                overlayLiveOptionTick(c, upstoxTicks, connState, nowMs)?.let { add(it) }
            }
            niftyOptAnalysis?.peCandidates.orEmpty().forEach { c ->
                overlayLiveOptionTick(c, upstoxTicks, connState, nowMs)?.let { add(it) }
            }
        }
        val signalResult = NiftyOptionSignalEngine.evaluateFromUpstoxCandles(
            cmp = cmp,
            change = change,
            changePercent = pct,
            connectionState = connState,
            snapshot15m = snap15m,
            snapshot3m = snap3m,
            lastTickTimestampMs = niftySignalTickTs,
            nowEpochMs = nowMs,
            previousSignal = st.niftySignalResult,
            derivatives = st.niftyDerivatives,
            explicitCmpStatus = niftyDataStatus,
            selectedOptionCandidate = overlaidSelectedNifty,
            optionCandidates = niftyOptCandidates
        )

        val niftyTickAgeSec = if (niftyWsTickTs > 0L && niftyWsTickTs <= nowMs) {
            ((nowMs - niftyWsTickTs) / 1000L).coerceAtLeast(0L)
        } else {
            null
        }

        _uiState.update { current ->
            current.copy(
                upstoxConnectionState = connState,
                upstoxLastTickMs = niftyWsTickTs,
                upstoxTickAgeSeconds = niftyTickAgeSec,
                upstoxDecodedTickCount = upstoxClient.decodedTickCount.value,
                upstoxNiftyLtp = upstoxNiftyTick?.ltp?.takeIf { it.isFinite() && it > 0.0 } ?: current.upstoxNiftyLtp,
                upstoxBankNiftyLtp = upstoxBankNiftyTick?.ltp?.takeIf { it.isFinite() && it > 0.0 } ?: current.upstoxBankNiftyLtp,
                upstoxNifty3mStatus = snap3m.status,
                upstoxNifty15mStatus = snap15m.status,
                upstoxNifty3mClosedCount = snap3m.completedCandles.size,
                upstoxNifty15mClosedCount = snap15m.completedCandles.size,
                upstoxNifty3mIncompleteCount = snap3m.incompleteCount,
                upstoxNifty15mIncompleteCount = snap15m.incompleteCount,
                niftySignalResult = signalResult
            )
        }
    }

    override fun onCleared() {
        isViewModelCleared = true
        super.onCleared()
        optionsChainRequestGeneration.incrementAndGet()
        latestRequestedOptionsSymbol = null
        loadOptionsChainJob?.cancel()
        loadOptionsChainJob = null
        loadStockChartJob?.cancel()
        loadStockChartJob = null
        freshnessMonitorJob?.cancel()
        freshnessMonitorJob = null
        autoRefreshLoopJob?.cancel()
        autoRefreshLoopJob = null
        activeTradeMonitorJob?.cancel()
        activeTradeMonitorJob = null
        intradayReportSchedulerJob?.cancel()
        intradayReportSchedulerJob = null
        syncSubscriptionsJob?.cancel()
        syncSubscriptionsJob = null
        marketBackoffRetryJob?.cancel()
        marketBackoffRetryJob = null
        globalSearchJob?.cancel()
        globalSearchJob = null
        upstoxClient.shutdown()
    }

    @androidx.annotation.VisibleForTesting
    internal fun awaitScopeCompletionForTest(timeoutMs: Long = 2_000L) {
        val job = viewModelScope.coroutineContext[Job] ?: return
        if (job.isCompleted) return
        val latch = java.util.concurrent.CountDownLatch(1)
        job.invokeOnCompletion { latch.countDown() }
        latch.await(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS)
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
                safeLogW("Cached breadth hydration skipped: ${e.message}")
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
                    safeLogW("Preferences observation warning", firestoreError ?: error)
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
        if (autoRefreshLoopJob?.isActive == true) return
        autoRefreshLoopJob = viewModelScope.launch {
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
        if (intradayReportSchedulerJob?.isActive == true) return
        intradayReportSchedulerJob = viewModelScope.launch {
            while (isActive) {
                delay(30L * 60L * 1000L) // Every 30 minutes during active Indian market hours (9:15–15:30 IST, non-holiday)
                if (!isForeground) continue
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
        if (activeTradeMonitorJob?.isActive == true) return
        activeTradeMonitorJob = viewModelScope.launch {
            while (isActive) {
                delay(ACTIVE_TRADE_POLL_INTERVAL_MS)
                if (!isForeground) continue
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
                val indianSymbols = symbols.filter { MarketSessionEngine.isIndianSymbol(it) }
                val nonIndianSymbols = symbols.filterNot { MarketSessionEngine.isIndianSymbol(it) }

                val quickQuotes = if (nonIndianSymbols.isNotEmpty()) {
                    marketProvider.fetchQuickQuotes(nonIndianSymbols).toMutableMap()
                } else {
                    mutableMapOf()
                }

                // 1) Resolve genuine Upstox WS ticks for active Indian trades first
                val wsTicks = upstoxClient.latestTicks.value
                val upstoxConn = upstoxClient.connectionState.value
                val symbolsNeedingRest = mutableListOf<String>()

                for (sym in indianSymbols) {
                    val key = resolveUpstoxKeyForAppSymbol(sym)
                    val tick = key?.let { wsTicks[it] }
                    if (tick != null && tick.ltp > 0.0 && upstoxConn == UpstoxConnectionState.LIVE &&
                        (now - tick.timestampEpochMs) <= com.example.data.remote.upstox.UpstoxCandleAggregator.STALE_TICK_THRESHOLD_MS
                    ) {
                        // Upstox's official previous close (tick.closePrice) first, the same source the signal engine uses,
                        // so the dashboard and the signal show the same % change.
                        val existingPrev = tick.closePrice?.takeIf { it > 0.0 }
                            ?: _uiState.value.allStockQuotes[sym]?.previousClose
                            ?: _uiState.value.indices[sym]?.previousClose
                            ?: tick.ltp
                        quickQuotes[sym] = com.example.data.remote.QuickLiveQuote(
                            symbol = sym,
                            price = tick.ltp,
                            previousClose = existingPrev,
                            dayHigh = tick.ltp,
                            dayLow = tick.ltp,
                            volume = tick.volume,
                            dataStatus = DataStatus.LIVE,
                            marketTimeMs = tick.timestampEpochMs,
                            source = "UPSTOX V3"
                        )
                    } else {
                        symbolsNeedingRest.add(sym)
                    }
                }

                // 2) Fallback to Upstox REST Quotes for active Indian trades without live WS ticks
                if (symbolsNeedingRest.isNotEmpty() && upstoxTokenStorage.isTokenConfigured()) {
                    val keyBySym = resolveSymbolKeyMap(symbolsNeedingRest)
                    if (keyBySym.isNotEmpty()) {
                        val restRes = upstoxQuoteClient.fetchFullQuotes(keyBySym.values.distinct())
                        val isOpen = MarketSessionEngine.evaluateSession(now).isIndianExchangeOpen
                        keyBySym.forEach { (sym, key) ->
                            restRes.quotesByKey[key]?.let { rq ->
                                val restStatus = UpstoxMarketQuoteClient.classifyRestSnapshotStatus(
                                    snapshotTsMs = rq.feedTimestampMs,
                                    nowMs = now,
                                    isExchangeOpen = isOpen
                                )
                                quickQuotes[sym] = com.example.data.remote.QuickLiveQuote(
                                    symbol = sym,
                                    price = rq.lastPrice,
                                    previousClose = rq.previousClose,
                                    dayHigh = rq.highPrice,
                                    dayLow = rq.lowPrice,
                                    volume = rq.volume,
                                    dataStatus = restStatus,
                                    marketTimeMs = rq.feedTimestampMs,
                                    source = "UPSTOX REST"
                                )
                            }
                        }
                    }
                }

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
                        nowEpochMs = q?.marketTimeMs?.takeIf { it > 0L } ?: now,
                        dataStatus = safeStatus,
                        dataTimestampEpochMs = q?.marketTimeMs ?: 0L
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
                            val isWsLive = existing.source.equals("UPSTOX V3", ignoreCase = true) &&
                                existing.dataStatus == DataStatus.LIVE
                            if (!isWsLive && q.marketTimeMs >= existing.lastUpdatedEpochMs) {
                                val chg = q.price - q.previousClose
                                val chgPct = if (q.previousClose > 0.0) (chg / q.previousClose) * 100.0 else existing.changePercent
                                updatedIndices[sym] = existing.copy(
                                    price = q.price,
                                    change = chg,
                                    changePercent = chgPct,
                                    dayHigh = q.dayHigh,
                                    dayLow = q.dayLow,
                                    dataStatus = safeStatus,
                                    source = q.source,
                                    lastUpdatedEpochMs = q.marketTimeMs
                                )
                            }
                        }
                        updatedStocks[sym]?.let { existing ->
                            val isWsLive = existing.source.equals("UPSTOX V3", ignoreCase = true) &&
                                existing.dataStatus == DataStatus.LIVE
                            if (!isWsLive && q.marketTimeMs >= existing.lastUpdatedEpochMs) {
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
                                    source = q.source,
                                    lastUpdatedEpochMs = q.marketTimeMs
                                )
                            }
                        }
                    }
                    st.copy(
                        isRefreshingActiveTrades = false,
                        lastActiveTradeSyncEpochMs = now,
                        activeTradeFeedStatus = bestFeedStatus,
                        activeTradeFeedSource = bestFeedSource,
                        indices = updatedIndices,
                        macroQuotes = syncIndiaVixMacroFromIndices(st.macroQuotes, updatedIndices),
                        allStockQuotes = updatedStocks,
                        liveTradeAlerts = (newTradeAlerts + st.liveTradeAlerts).take(25)
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                safeLogW("Active trade fast poll failed: ${e.message}")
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
                val preState = _uiState.value
                val coreStage = marketProvider.fetchCoreIndicesAndMacros()
                val stage2 = fetchUpstoxCoreStageSnapshots(
                    baseIndices = coreStage?.indices ?: preState.indices,
                    baseStocks = preState.allStockQuotes
                )
                val shouldFetchD1 = coreStage != null ||
                    stage2.mergedIndices.keys.any { it == "^NSEI" || it == "^NSEBANK" || it == "^BSESN" } ||
                    preState.indices.keys.any { it == "^NSEI" || it == "^NSEBANK" || it == "^BSESN" } ||
                    preState.indexDailyBars.isNotEmpty()
                val d1Stage = if (shouldFetchD1) {
                    fetchUpstoxIndexDailyBarsStage(
                        providerBars = coreStage?.indexDailyBars.orEmpty(),
                        existingBars = preState.indexDailyBars,
                        existingStatus = preState.indexDailyBarsStatus,
                        existingUpdatedMs = preState.indexDailyBarsUpdatedMs
                    )
                } else {
                    UpstoxIndexDailyBarsStage(emptyMap(), preState.indexDailyBarsStatus, preState.indexDailyBarsUpdatedMs)
                }
                if (stage2.mergedStocks.isEmpty()) {
                    _uiState.update {
                        it.copy(
                            isRefreshingMarket = false,
                            indexDailyBars = d1Stage.barsBySymbol,
                            indexDailyBarsStatus = d1Stage.statusBySymbol,
                            indexDailyBarsUpdatedMs = d1Stage.updatedMsBySymbol,
                            connectionStatus = if ((coreStage?.indices ?: _uiState.value.indices).values.any { idx -> idx.price != null }) {
                                ApiConnectionStatus.PARTIAL
                            } else ApiConnectionStatus.OFFLINE,
                            upstoxRestLastError = stage2.restResult?.errorMessage ?: it.upstoxRestLastError,
                            upstoxRestBatchSummary = upstoxQuoteClient.getLastBatchSummary(),
                            statusDetail = stage2.restResult?.errorMessage
                                ?: "Core NSE Breadth retry could not reach Upstox quote feed. Cached data preserved if available."
                        )
                    }
                    return@launch
                }
                emitIntermediateBreadthStage(
                    indices = stage2.mergedIndices,
                    indexDailyBars = d1Stage.barsBySymbol,
                    indexDailyBarsStatus = d1Stage.statusBySymbol,
                    indexDailyBarsUpdatedMs = d1Stage.updatedMsBySymbol,
                    macroQuotes = coreStage?.macroQuotes ?: _uiState.value.macroQuotes,
                    stocks = stage2.mergedStocks,
                    nowMs = System.currentTimeMillis()
                )
                // Continue Stage 3 to enrich remaining Room-registered NSE equities & NSE Direct F&O
                val (extendedStocks, nseDirect) = coroutineScope {
                    val remDef = async {
                        if (stage2.restResult?.authFailed == true || stage2.restResult?.rateLimited == true) {
                            stage2.mergedStocks
                        } else {
                            fetchUpstoxExtendedRegistryStocks(
                                existingStocks = stage2.mergedStocks,
                                alreadyFetchedKeys = stage2.fetchedKeys
                            )
                        }
                    }
                    val nseDef = async { marketProvider.fetchNseDirectBundlePublic() }
                    remDef.await() to nseDef.await()
                }
                val effectiveCore = coreStage?.copy(
                    indices = stage2.mergedIndices,
                    indexDailyBars = d1Stage.barsBySymbol
                ) ?: com.example.data.remote.CoreMarketStageBundle(
                    indices = stage2.mergedIndices,
                    indexDailyBars = d1Stage.barsBySymbol,
                    macroQuotes = _uiState.value.macroQuotes,
                    lastSyncEpochMs = System.currentTimeMillis()
                )
                val bundle = buildMergedFeedBundle(effectiveCore, extendedStocks, nseDirect)
                processCompletedMarketBundle(
                    rawBundle = bundle,
                    context = context,
                    indexDailyBarsStatus = d1Stage.statusBySymbol,
                    indexDailyBarsUpdatedMs = d1Stage.updatedMsBySymbol
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                safeLogW("Core breadth auto-retry failed: ${e.message}")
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
        if (isViewModelCleared || !viewModelScope.isActive) return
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
        if (isViewModelCleared || !viewModelScope.isActive) return
        marketBackoffRetryJob = viewModelScope.launch {
            delay(delayMs)
            refreshMarketDataInternal(context, isRetry = true)
        }
    }

    fun refreshMarketData(context: Context? = null) {
        refreshMarketDataInternal(context, isRetry = false)
    }

    private fun refreshMarketDataInternal(context: Context? = null, isRetry: Boolean = false) {
        if (isViewModelCleared || !viewModelScope.isActive) return
        if (!isRetry) {
            resetMarketRetryBackoff()
        }
        viewModelScope.launch {
            if (!refreshMutex.tryLock()) {
                try { Log.d(TAG, "Refresh already in progress, skipping overlapping request.") } catch (_: Throwable) {}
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

                // Phase 1 + Phase 5.7 Progressive Loading:
                // Stage 1 (Indices & Macros + Upstox WS overlay) -> Stage 2 (Upstox REST Core Universe <=500 keys + Upstox D1 Index Bars) -> Stage 3 (Extended Room Registry + NSE Direct)
                val preState = _uiState.value
                val coreStage = marketProvider.fetchCoreIndicesAndMacros()
                if (coreStage == null) {
                    val baseIndices = preState.indices
                    val stage2 = fetchUpstoxCoreStageSnapshots(
                        baseIndices = baseIndices,
                        baseStocks = preState.allStockQuotes
                    )
                    if (stage2.mergedStocks.isNotEmpty()) {
                        emitIntermediateBreadthStage(
                            indices = stage2.mergedIndices,
                            indexDailyBars = preState.indexDailyBars,
                            indexDailyBarsStatus = preState.indexDailyBarsStatus,
                            indexDailyBarsUpdatedMs = preState.indexDailyBarsUpdatedMs,
                            macroQuotes = preState.macroQuotes,
                            stocks = stage2.mergedStocks,
                            nowMs = System.currentTimeMillis()
                        )
                    }
                    val bundle = marketProvider.fetchFullMarketSnapshot()
                    val shouldFetchD1 = bundle.indexDailyBars.isNotEmpty() ||
                        bundle.indices.keys.any { it == "^NSEI" || it == "^NSEBANK" || it == "^BSESN" } ||
                        stage2.mergedIndices.keys.any { it == "^NSEI" || it == "^NSEBANK" || it == "^BSESN" } ||
                        preState.indexDailyBars.isNotEmpty()
                    val resolvedD1 = if (shouldFetchD1) {
                        fetchUpstoxIndexDailyBarsStage(
                            providerBars = bundle.indexDailyBars,
                            existingBars = preState.indexDailyBars,
                            existingStatus = preState.indexDailyBarsStatus,
                            existingUpdatedMs = preState.indexDailyBarsUpdatedMs
                        )
                    } else {
                        UpstoxIndexDailyBarsStage(emptyMap(), preState.indexDailyBarsStatus, preState.indexDailyBarsUpdatedMs)
                    }
                    val mergedAllStocks = mergeProviderStocksWithUpstox(bundle.stockQuotes, stage2.mergedStocks)
                    val finalStocks = if (stage2.restResult?.authFailed == true || stage2.restResult?.rateLimited == true) {
                        mergedAllStocks
                    } else {
                        fetchUpstoxExtendedRegistryStocks(mergedAllStocks, stage2.fetchedKeys)
                    }
                    val overlaid = bundle.copy(
                        indices = mergeIndexMapsPreferUpstox(bundle.indices, stage2.mergedIndices),
                        indexDailyBars = resolvedD1.barsBySymbol,
                        stockQuotes = finalStocks,
                        connectionStatus = if (finalStocks.isNotEmpty() || stage2.mergedIndices.values.any { it.price != null }) {
                            ApiConnectionStatus.CONNECTED
                        } else bundle.connectionStatus
                    )
                    processCompletedMarketBundle(
                        rawBundle = overlaid,
                        context = context,
                        indexDailyBarsStatus = resolvedD1.statusBySymbol,
                        indexDailyBarsUpdatedMs = resolvedD1.updatedMsBySymbol
                    )
                    lastMarketRefreshMs = System.currentTimeMillis()
                    return@launch
                }

                // STAGE 1 EMISSION: Dashboard Indices, Macros & Session render immediately!
                val stage1Session = MarketSessionEngine.evaluateSession(coreStage.lastSyncEpochMs)
                _uiState.update { st ->
                    val stage1Indices = applyUpstoxOverlayToIndices(mergeIndexMapsPreferUpstox(coreStage.indices, st.indices))
                    st.copy(
                        indices = stage1Indices,
                        indexDailyBars = if (coreStage.indexDailyBars.isNotEmpty()) coreStage.indexDailyBars else st.indexDailyBars,
                        macroQuotes = syncIndiaVixMacroFromIndices(coreStage.macroQuotes, stage1Indices),
                        marketSession = stage1Session,
                        providerName = marketProvider.providerName,
                        statusDetail = "Indices & Macros loaded — syncing Upstox NSE Breadth, Sectors & D1 Candles..."
                    )
                }

                // STAGE 2 EMISSION: Core Universe via Upstox REST Market Quote API (batched <=500 keys) + Upstox D1 Index Bars in parallel
                val providerCoreStocks = marketProvider.fetchCoreBreadthStocks()
                val (stage2, d1Stage) = coroutineScope {
                    val s2Def = async {
                        fetchUpstoxCoreStageSnapshots(
                            baseIndices = mergeIndexMapsPreferUpstox(coreStage.indices, _uiState.value.indices),
                            baseStocks = mergeProviderStocksWithUpstox(providerCoreStocks, _uiState.value.allStockQuotes)
                        )
                    }
                    val d1Def = async {
                        fetchUpstoxIndexDailyBarsStage(
                            providerBars = coreStage.indexDailyBars,
                            existingBars = preState.indexDailyBars,
                            existingStatus = preState.indexDailyBarsStatus,
                            existingUpdatedMs = preState.indexDailyBarsUpdatedMs
                        )
                    }
                    s2Def.await() to d1Def.await()
                }
                if (stage2.mergedStocks.isNotEmpty() || stage2.mergedIndices.isNotEmpty() || d1Stage.barsBySymbol.isNotEmpty()) {
                    emitIntermediateBreadthStage(
                        indices = stage2.mergedIndices,
                        indexDailyBars = d1Stage.barsBySymbol,
                        indexDailyBarsStatus = d1Stage.statusBySymbol,
                        indexDailyBarsUpdatedMs = d1Stage.updatedMsBySymbol,
                        macroQuotes = coreStage.macroQuotes,
                        stocks = stage2.mergedStocks,
                        nowMs = System.currentTimeMillis()
                    )
                }

                // STAGE 3: Extended Room NSE Equities + NSE FII/DII & Options Chain in parallel
                val (extendedStocks, nseDirect) = coroutineScope {
                    val remDef = async {
                        val providerRem = marketProvider.fetchRemainingStocks(stage2.mergedStocks.keys)
                        val combinedBase = mergeProviderStocksWithUpstox(providerRem, stage2.mergedStocks)
                        if (stage2.restResult?.authFailed == true || stage2.restResult?.rateLimited == true) {
                            combinedBase
                        } else {
                            fetchUpstoxExtendedRegistryStocks(combinedBase, stage2.fetchedKeys)
                        }
                    }
                    val nseDef = async { marketProvider.fetchNseDirectBundlePublic() }
                    remDef.await() to nseDef.await()
                }
                val updatedCoreStage = coreStage.copy(
                    indices = stage2.mergedIndices,
                    indexDailyBars = d1Stage.barsBySymbol
                )
                val bundle = buildMergedFeedBundle(updatedCoreStage, extendedStocks, nseDirect)
                processCompletedMarketBundle(
                    rawBundle = bundle,
                    context = context,
                    indexDailyBarsStatus = d1Stage.statusBySymbol,
                    indexDailyBarsUpdatedMs = d1Stage.updatedMsBySymbol
                )
                lastMarketRefreshMs = System.currentTimeMillis()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                safeLogE("Market refresh failed", e)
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

    private data class UpstoxIndexDailyBarsStage(
        val barsBySymbol: Map<String, List<OhlcvBar>>,
        val statusBySymbol: Map<String, DataStatus>,
        val updatedMsBySymbol: Map<String, Long>
    )

    private suspend fun fetchUpstoxIndexDailyBarsStage(
        providerBars: Map<String, List<OhlcvBar>>,
        existingBars: Map<String, List<OhlcvBar>>,
        existingStatus: Map<String, DataStatus>,
        existingUpdatedMs: Map<String, Long>,
        nowMs: Long = System.currentTimeMillis()
    ): UpstoxIndexDailyBarsStage {
        val targetIndexKeys = listOf(
            UpstoxInstrumentMapping.APP_SYMBOL_NIFTY_50 to (appSymbolToUpstoxKey[UpstoxInstrumentMapping.APP_SYMBOL_NIFTY_50]
                ?: UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_50),
            UpstoxInstrumentMapping.APP_SYMBOL_NIFTY_BANK to (appSymbolToUpstoxKey[UpstoxInstrumentMapping.APP_SYMBOL_NIFTY_BANK]
                ?: UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_BANK),
            UpstoxInstrumentMapping.APP_SYMBOL_SENSEX to (appSymbolToUpstoxKey[UpstoxInstrumentMapping.APP_SYMBOL_SENSEX]
                ?: UpstoxInstrumentMapping.UPSTOX_KEY_SENSEX)
        )

        val barsOut = LinkedHashMap<String, List<OhlcvBar>>()
        val statusOut = LinkedHashMap<String, DataStatus>()
        val updatedMsOut = LinkedHashMap<String, Long>()

        val isMarketOpen = MarketSessionEngine.evaluateSession(nowMs).isIndianExchangeOpen

        if (!upstoxTokenStorage.isTokenConfigured()) {
            targetIndexKeys.forEach { (appSym, _) ->
                val prov = providerBars[appSym].orEmpty()
                if (prov.isNotEmpty()) {
                    barsOut[appSym] = prov
                    val provTs = prov.lastOrNull()?.timestampSec?.takeIf { it > 0L }?.times(1000L) ?: 0L
                    statusOut[appSym] = if (provTs in 1L..(nowMs + ClockSkew.MAX_FUTURE_SKEW_MS) && (nowMs - provTs) <= MarketSessionEngine.SWING_MAX_STALENESS_MS) {
                        DataStatus.DELAYED
                    } else DataStatus.STALE
                    updatedMsOut[appSym] = provTs.takeIf { it in 1L..(nowMs + ClockSkew.MAX_FUTURE_SKEW_MS) } ?: 0L
                } else {
                    statusOut[appSym] = DataStatus.UNAVAILABLE
                    updatedMsOut[appSym] = 0L
                }
            }
            return UpstoxIndexDailyBarsStage(barsOut, statusOut, updatedMsOut)
        }

        val fetchedResults = coroutineScope {
            targetIndexKeys.map { (appSym, instrumentKey) ->
                async {
                    appSym to try {
                        upstoxHistoricalClient.fetchStockChartCandles(
                            instrumentKey = instrumentKey,
                            timeframe = ChartTimeframe.D1,
                            forceRefresh = false
                        )
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        safeLogW("Upstox D1 historical fetch failed for $appSym ($instrumentKey): ${e.message}")
                        null
                    }
                }
            }.awaitAll().toMap()
        }

        targetIndexKeys.forEach { (appSym, _) ->
            val res = fetchedResults[appSym]
            if (res != null && res.apiStatus == com.example.data.remote.upstox.UpstoxHistoricalApiStatus.SUCCESS && res.bars.isNotEmpty()) {
                barsOut[appSym] = res.bars
                val barDerivedTs = res.bars.lastOrNull()?.timestampSec?.takeIf { it > 0L }?.times(1000L) ?: 0L
                val latestTs = res.lastHistoricalCandleTimestampMs?.takeIf { it in 1L..(nowMs + ClockSkew.MAX_FUTURE_SKEW_MS) }
                    ?: barDerivedTs.takeIf { it in 1L..(nowMs + ClockSkew.MAX_FUTURE_SKEW_MS) }
                    ?: 0L
                val effectiveStatus = when {
                    latestTs <= 0L -> DataStatus.UNAVAILABLE
                    (nowMs - latestTs) > MarketSessionEngine.SWING_MAX_STALENESS_MS -> DataStatus.STALE
                    isMarketOpen && res.intradayCandleCount > 0 -> DataStatus.REST_SNAPSHOT
                    !isMarketOpen -> DataStatus.EOD
                    else -> DataStatus.HISTORICAL
                }
                statusOut[appSym] = effectiveStatus
                updatedMsOut[appSym] = latestTs.takeIf { it in 1L..(nowMs + ClockSkew.MAX_FUTURE_SKEW_MS) }
                    ?: res.fetchedAtMs.takeIf { it in 1L..(nowMs + ClockSkew.MAX_FUTURE_SKEW_MS) }
                    ?: 0L
            } else {
                val prov = providerBars[appSym].orEmpty()
                if (prov.isNotEmpty()) {
                    barsOut[appSym] = prov
                    val provTs = prov.lastOrNull()?.timestampSec?.takeIf { it > 0L }?.times(1000L) ?: 0L
                    statusOut[appSym] = if (provTs in 1L..(nowMs + ClockSkew.MAX_FUTURE_SKEW_MS) && (nowMs - provTs) <= MarketSessionEngine.SWING_MAX_STALENESS_MS) {
                        DataStatus.DELAYED
                    } else DataStatus.STALE
                    updatedMsOut[appSym] = provTs.takeIf { it in 1L..(nowMs + ClockSkew.MAX_FUTURE_SKEW_MS) } ?: 0L
                } else if (res?.authFailed != true && !existingBars[appSym].isNullOrEmpty()) {
                    val cached = existingBars[appSym]!!
                    barsOut[appSym] = cached
                    val prevTs = existingUpdatedMs[appSym]?.takeIf { it in 1L..(nowMs + ClockSkew.MAX_FUTURE_SKEW_MS) }
                        ?: cached.lastOrNull()?.timestampSec?.takeIf { it > 0L }?.times(1000L)?.takeIf { it in 1L..(nowMs + ClockSkew.MAX_FUTURE_SKEW_MS) }
                        ?: 0L
                    statusOut[appSym] = if (prevTs in 1L..(nowMs + ClockSkew.MAX_FUTURE_SKEW_MS) && (nowMs - prevTs) <= MarketSessionEngine.SWING_MAX_STALENESS_MS) {
                        existingStatus[appSym]?.takeIf { it != DataStatus.LIVE } ?: DataStatus.HISTORICAL
                    } else {
                        DataStatus.STALE
                    }
                    updatedMsOut[appSym] = prevTs
                } else {
                    statusOut[appSym] = DataStatus.UNAVAILABLE
                    updatedMsOut[appSym] = 0L
                }
            }
        }

        return UpstoxIndexDailyBarsStage(barsOut, statusOut, updatedMsOut)
    }

    private fun emitIntermediateBreadthStage(
        indices: Map<String, IndexQuote>,
        indexDailyBars: Map<String, List<OhlcvBar>>,
        macroQuotes: List<MacroQuote>,
        stocks: Map<String, StockQuote>,
        nowMs: Long,
        indexDailyBarsStatus: Map<String, DataStatus> = _uiState.value.indexDailyBarsStatus,
        indexDailyBarsUpdatedMs: Map<String, Long> = _uiState.value.indexDailyBarsUpdatedMs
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
        val overlaidIndices = applyUpstoxOverlayToIndices(indices)
        val syncedMacros = syncIndiaVixMacroFromIndices(macroQuotes, overlaidIndices)
        val macroBiasStage1 = AdvancedMacroBiasEngine.computeMarketBias(
            fiiFlow = _uiState.value.fiiDiiFlow,
            macros = syncedMacros,
            breadth = niftyBreadth
        )

        val overlaidStocks = overlayUpstoxTicksIntoStocks(
            stocks = stocks,
            ticks = upstoxClient.latestTicks.value,
            keyToAppSymbol = upstoxKeyToAppSymbol,
            keyDisplayName = upstoxKeyDisplayName,
            connState = upstoxClient.connectionState.value,
            nowMs = nowMs
        )
        _uiState.update { st ->
            st.copy(
                indices = overlaidIndices,
                indexDailyBars = indexDailyBars,
                indexDailyBarsStatus = indexDailyBarsStatus,
                indexDailyBarsUpdatedMs = indexDailyBarsUpdatedMs,
                macroQuotes = syncedMacros,
                allStockQuotes = overlaidStocks,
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
                statusDetail = "Core Breadth (${overlaidStocks.size} stocks) synced — loading remaining universe & F&O..."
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
        val existingState = _uiState.value
        val preservedNiftyDeriv = resolveEffectiveDerivativesSnapshot(
            indexName = "NIFTY 50",
            incomingUpstox = nseDirect?.niftyDerivatives?.takeIf { it.dataStatus != DataStatus.UNAVAILABLE },
            existingSnapshot = existingState.niftyDerivatives,
            fallbackStub = nseDirect?.niftyDerivatives ?: fallbackDeriv("NIFTY 50"),
            nowEpochMs = now
        )
        val preservedBankDeriv = resolveEffectiveDerivativesSnapshot(
            indexName = "BANK NIFTY",
            incomingUpstox = nseDirect?.bankNiftyDerivatives?.takeIf { it.dataStatus != DataStatus.UNAVAILABLE },
            existingSnapshot = existingState.bankNiftyDerivatives,
            fallbackStub = nseDirect?.bankNiftyDerivatives ?: fallbackDeriv("BANK NIFTY"),
            nowEpochMs = now
        )
        val overlaidIndices = applyUpstoxOverlayToIndices(coreStage.indices)
        return MarketFeedBundle(
            indices = overlaidIndices,
            indexDailyBars = coreStage.indexDailyBars,
            macroQuotes = syncIndiaVixMacroFromIndices(coreStage.macroQuotes, overlaidIndices),
            stockQuotes = mergedStocks,
            fiiDiiFlow = nseDirect?.fiiDiiFlow ?: fallbackFii,
            niftyDerivatives = preservedNiftyDeriv,
            bankNiftyDerivatives = preservedBankDeriv,
            fiiDiiDerivatives = nseDirect?.fiiDiiDerivatives ?: fallbackFiiDeriv,
            finniftyDerivatives = nseDirect?.finniftyDerivatives ?: fallbackDeriv("FINNIFTY"),
            connectionStatus = effectiveStatus,
            activeProviderName = marketProvider.providerName,
            statusDetail = detailMsg,
            lastSyncEpochMs = now
        )
    }

    private suspend fun processCompletedMarketBundle(
        rawBundle: MarketFeedBundle,
        context: Context?,
        indexDailyBarsStatus: Map<String, DataStatus> = _uiState.value.indexDailyBarsStatus,
        indexDailyBarsUpdatedMs: Map<String, Long> = _uiState.value.indexDailyBarsUpdatedMs
    ) {
        val nowOverlayMs = System.currentTimeMillis()
        val overlaidIndices = applyUpstoxOverlayToIndices(rawBundle.indices)
        val overlaidStocks = overlayUpstoxTicksIntoStocks(
            stocks = rawBundle.stockQuotes,
            ticks = upstoxClient.latestTicks.value,
            keyToAppSymbol = upstoxKeyToAppSymbol,
            keyDisplayName = upstoxKeyDisplayName,
            connState = upstoxClient.connectionState.value,
            nowMs = nowOverlayMs
        )
        val upstoxConn = upstoxClient.connectionState.value
        val effectiveConnectionStatus = if (
            rawBundle.connectionStatus == ApiConnectionStatus.OFFLINE &&
            (upstoxConn == UpstoxConnectionState.LIVE || upstoxConn == UpstoxConnectionState.CONNECTED || overlaidStocks.isNotEmpty())
        ) {
            ApiConnectionStatus.PARTIAL
        } else {
            rawBundle.connectionStatus
        }

        // BUG-02 FIX: Fetch/resolve Upstox options intelligence BEFORE running downstream decision,
        // confirmation, alert, tips, and options-summary engines so UNAVAILABLE legacy stubs never leak in.
        val upstoxOptionsBatch = try {
            fetchAndBuildUpstoxOptionsBatch(forceRefresh = false, indicesOverride = overlaidIndices)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            safeLogW("Upstox option chain pre-sync skipped: ${e.message}")
            null
        }
        val stateBeforeBundle = _uiState.value
        val effectiveNiftyDeriv = resolveEffectiveDerivativesSnapshot(
            indexName = "NIFTY 50",
            incomingUpstox = upstoxOptionsBatch?.niftyDeriv
                ?: rawBundle.niftyDerivatives?.takeIf { it.dataStatus != DataStatus.UNAVAILABLE },
            existingSnapshot = stateBeforeBundle.niftyDerivatives,
            fallbackStub = rawBundle.niftyDerivatives,
            nowEpochMs = nowOverlayMs
        )
        val effectiveBankDeriv = resolveEffectiveDerivativesSnapshot(
            indexName = "BANK NIFTY",
            incomingUpstox = upstoxOptionsBatch?.bankDeriv
                ?: rawBundle.bankNiftyDerivatives?.takeIf { it.dataStatus != DataStatus.UNAVAILABLE },
            existingSnapshot = stateBeforeBundle.bankNiftyDerivatives,
            fallbackStub = rawBundle.bankNiftyDerivatives,
            nowEpochMs = nowOverlayMs
        )

        // Quotes need the Upstox Analytics Token; without it there is nothing to price, so skip the master download.
        val fxCrudeEnabled = MarketSessionEngine.evaluateSession(nowOverlayMs).isIndianExchangeOpen &&
            !upstoxTokenStorage.getAnalyticsToken().isNullOrBlank()
        val fxCrudeMacros = runCatching {
            fxCrudeFetcher.fetchMacros(nowMs = nowOverlayMs, isMarketOpen = fxCrudeEnabled)
        }.getOrDefault(emptyList())
        val syncedMacros = syncIndiaVixMacroFromIndices(
            replaceMacrosById(rawBundle.macroQuotes, fxCrudeMacros),
            overlaidIndices
        )
        val bundle = rawBundle.copy(
            indices = overlaidIndices,
            macroQuotes = syncedMacros,
            stockQuotes = overlaidStocks,
            niftyDerivatives = effectiveNiftyDeriv,
            bankNiftyDerivatives = effectiveBankDeriv,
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
                    nowEpochMs = bundle.lastSyncEpochMs,
                    indexDailyBarsStatus = indexDailyBarsStatus,
                    indexDailyBarsUpdatedMs = indexDailyBarsUpdatedMs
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
                // Single breadth source: the same map is shown on Dashboard/Breadth and used by Trade Confirmation.
                val breadthForState = if (bundle.stockQuotes.isNotEmpty() || _uiState.value.breadthByUniverse.isEmpty()) {
                    breadthMap
                } else {
                    _uiState.value.breadthByUniverse
                }
                val tradeConfirmations = IntradaySuiteEngine.computeTradeConfirmations(
                    indices = bundle.indices,
                    indexDailyBars = bundle.indexDailyBars,
                    macroQuotes = bundle.macroQuotes,
                    niftyDerivatives = bundle.niftyDerivatives,
                    bankNiftyDerivatives = bundle.bankNiftyDerivatives,
                    breadthByUniverse = breadthForState,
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
                    macroQuotes = bundle.macroQuotes,
                    nowEpochMs = bundle.lastSyncEpochMs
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
                    val indexQuote = bundle.indices[activeTrade.symbol]
                    val stockQuote = bundle.stockQuotes[activeTrade.symbol]
                    val livePrice = indexQuote?.price ?: stockQuote?.price
                    val rawStatus = indexQuote?.dataStatus ?: stockQuote?.dataStatus ?: DataStatus.UNAVAILABLE
                    val safeStatus = MarketSessionEngine.sanitizeStatusForSymbol(activeTrade.symbol, rawStatus, bundle.lastSyncEpochMs)
                    val dataTs = indexQuote?.lastUpdatedEpochMs ?: stockQuote?.lastUpdatedEpochMs ?: 0L
                    val deriv = when (activeTrade.symbol) {
                        "^NSEI" -> bundle.niftyDerivatives
                        "^NSEBANK" -> bundle.bankNiftyDerivatives
                        else -> null
                    }
                    val eval = AdvancedTradingEngine.evaluateActiveTrade(
                        trade = activeTrade,
                        livePrice = livePrice,
                        stockQuote = stockQuote,
                        derivatives = deriv,
                        nowEpochMs = bundle.lastSyncEpochMs,
                        dataStatus = safeStatus,
                        dataTimestampEpochMs = dataTs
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

                // Phase 3B: Advanced Options Intelligence Summary (matched index spot + fresh derivatives only)
                val optionsSummaryFull = computeOptionsSummaryForDerivatives(
                    niftyDerivatives = bundle.niftyDerivatives,
                    bankNiftyDerivatives = bundle.bankNiftyDerivatives,
                    finniftyDerivatives = bundle.finniftyDerivatives,
                    indices = bundle.indices,
                    stockQuotes = bundle.stockQuotes,
                    nowEpochMs = bundle.lastSyncEpochMs
                )

                // Phase 3C: Advanced Macro Bias Assessment
                val macroBiasFull = AdvancedMacroBiasEngine.computeMarketBias(
                    fiiFlow = bundle.fiiDiiFlow,
                    macros = bundle.macroQuotes,
                    breadth = niftyBreadth
                )

                _uiState.update {
                    it.copy(
                        isRefreshingMarket = false,
                        isRefreshingOptionsIntelligence = false,
                        connectionStatus = bundle.connectionStatus,
                        providerName = bundle.activeProviderName,
                        statusDetail = bundle.statusDetail,
                        lastSyncEpochMs = bundle.lastSyncEpochMs,
                        indices = bundle.indices,
                        macroQuotes = bundle.macroQuotes,
                        allStockQuotes = bundle.stockQuotes,
                        breadthByUniverse = breadthForState,
                        isBreadthUsingCachedData = bundle.stockQuotes.isEmpty() && it.isBreadthUsingCachedData,
                        marketAssessment = assessment,
                        sectorMetrics = sectors,
                        sectorRotation = rotation,
                        intradaySignals = signals,
                        fiiDiiFlow = bundle.fiiDiiFlow,
                        openingBreadthToday = openingSnap,
                        previousDayBreadth = prevDaySnap,
                        indexDailyBars = bundle.indexDailyBars,
                        indexDailyBarsStatus = indexDailyBarsStatus,
                        indexDailyBarsUpdatedMs = indexDailyBarsUpdatedMs,
                        niftyDerivatives = bundle.niftyDerivatives,
                        bankNiftyDerivatives = bundle.bankNiftyDerivatives,
                        fiiDiiDerivatives = bundle.fiiDiiDerivatives,
                        finniftyDerivatives = bundle.finniftyDerivatives,
                        niftyOptionsIntelligence = upstoxOptionsBatch?.niftyAnalysis ?: it.niftyOptionsIntelligence,
                        bankNiftyOptionsIntelligence = if (com.example.domain.config.FeatureFlags.bankNiftyOptionsEnabled) {
                            upstoxOptionsBatch?.bankAnalysis ?: it.bankNiftyOptionsIntelligence
                        } else null,
                        sensexOptionsIntelligence = upstoxOptionsBatch?.sensexAnalysis ?: it.sensexOptionsIntelligence,
                        sensexDerivatives = upstoxOptionsBatch?.sensexDeriv ?: it.sensexDerivatives,
                        marketDecision = stabilizeDecision(decisionSnapshot),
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
                        optionsIntelligenceSummary = optionsSummaryFull,
                        marketBiasAssessment = macroBiasFull,
                        retryAttempt = if (bundle.connectionStatus == ApiConnectionStatus.OFFLINE) it.retryAttempt else 0,
                        userMessage = upstoxOptionsBatch?.optionErrorMsg ?: it.userMessage
                    )
                }
                if (isViewModelCleared) return
                if (bundle.connectionStatus == ApiConnectionStatus.OFFLINE) {
                    scheduleControlledRetryIfOffline(context)
                } else {
                    resetMarketRetryBackoff()
                }
                syncScannerAndBreadthSubscriptions()
                try {
                    evaluateNiftyOptionSignal(context)
                } catch (e: Exception) {
                    safeLogW("Nifty option signal evaluation skipped: ${e.message}")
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
                    val nowNewsMs = System.currentTimeMillis()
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
                            officialNews = result.items,
                            nowEpochMs = nowNewsMs,
                            indexDailyBarsStatus = st.indexDailyBarsStatus,
                            indexDailyBarsUpdatedMs = st.indexDailyBarsUpdatedMs
                        )
                    } else st.marketDecision
                    val updatedCalendar = IntradaySuiteEngine.buildEconomicCalendar(
                        officialNews = result.items,
                        macroQuotes = st.macroQuotes,
                        nowEpochMs = nowNewsMs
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
                            economicEvents = updatedCalendar,
                            nowEpochMs = nowNewsMs
                        )
                    } else st.commandCenter
                    st.copy(
                        isRefreshingNews = false,
                        officialNews = result.items,
                        newsActiveSources = result.activeSourceCount,
                        newsTotalSources = result.totalSourceCount,
                        newsError = result.errorSummary,
                        marketDecision = stabilizeDecision(updatedDecision),
                        economicCalendar = updatedCalendar,
                        commandCenter = updatedCommandCenter
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                safeLogE("News refresh failed", e)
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
                    safeLogW("Failed to persist local report history", e)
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
     * Phase 5.8 Individual NSE Stock & Index Charts:
     * Fetches genuine Upstox V3 Historical + Intraday candles for NSE equities & Indian indices,
     * seeds Tier-1 UpstoxCandleAggregator (3m/5m/15m), subscribes FULL WS live ticks while open,
     * preserves separate WS/REST/Historical timestamps, and validates 15m higher-timeframe alignment.
     */
    fun loadStockDeepAnalysis(
        symbol: String,
        timeframe: ChartTimeframe = _uiState.value.selectedStockTimeframe,
        forceRefresh: Boolean = false
    ) {
        val isIndex = symbol.startsWith("^")
        if (!isIndex && !com.example.domain.config.FeatureFlags.stockDeepAnalysisEnabled) {
            _uiState.update { it.copy(userMessage = "Stock deep analysis is disabled (scope: NIFTY 50 & SENSEX options only).") }
            return
        }
        _activeChartSymbol.value = symbol
        val prevSymbol = _uiState.value.activeStockSymbol
        val prevJob = loadStockChartJob
        prevJob?.cancel()
        val isIndianSymbol = MarketSessionEngine.isIndianSymbol(symbol)
        val chartSessionGen = coreWarmupSessionGeneration.get()
        activeChartLoadIsIndian = isIndianSymbol
        if (!isIndianSymbol) {
            val prevIndianKey = activeChartUpstoxKey
            activeChartUpstoxKey = null
            if (prevIndianKey != null) {
                upstoxClient.candleAggregator.disableCandleInstrument(prevIndianKey)
            }
            upstoxClient.subscriptionManager.replacePriorityTierKeys(
                priority = UpstoxSubscriptionPriority.TIER_1_ACTIVE_CHART,
                keys = emptyList(),
                mode = UpstoxFeedMode.FULL
            )
        }
        _uiState.update {
            it.copy(
                activeStockSymbol = symbol,
                selectedStockTimeframe = timeframe,
                stockAnalysisState = AsyncPanelState.Loading
            )
        }
        if (prevSymbol != symbol) {
            loadStockOptionsChain(symbol, selectedExpiry = null)
        }
        val launchedJob = viewModelScope.launch(start = CoroutineStart.LAZY) {
            val myJob = coroutineContext[Job]
            fun isCurrentChartJob(): Boolean = myJob != null && loadStockChartJob === myJob
            fun isValidUpstoxChartSession(): Boolean =
                isCurrentChartJob() && shouldSeedWarmupCandlesForSession(
                    capturedGen = chartSessionGen,
                    currentGen = coreWarmupSessionGeneration.get(),
                    isTokenConfigured = upstoxTokenStorage.isTokenConfigured()
                )
            try {
                val isIndian = isIndianSymbol
                val resolvedChartKey = if (isIndian) resolveUpstoxKeyForAppSymbol(symbol) else null
                if (!isCurrentChartJob()) return@launch
                if (resolvedChartKey == null) {
                    activeChartLoadIsIndian = false
                }
                val prevChartKey = activeChartUpstoxKey
                if (prevChartKey != null && prevChartKey != resolvedChartKey && (!isIndian || chartSessionGen == coreWarmupSessionGeneration.get())) {
                    upstoxClient.candleAggregator.disableCandleInstrument(prevChartKey)
                }
                if (resolvedChartKey != null) {
                    if (chartSessionGen != coreWarmupSessionGeneration.get()) return@launch
                    activeChartUpstoxKey = resolvedChartKey
                    if (isValidUpstoxChartSession()) {
                        upstoxClient.candleAggregator.enableCandleInstrument(
                            instrumentKey = resolvedChartKey,
                            instrumentTimeframes = UpstoxCandleAggregator.ALL_SUPPORTED_TIMEFRAMES
                        )
                        if (isForeground) {
                            upstoxClient.subscriptionManager.replacePriorityTierKeys(
                                priority = UpstoxSubscriptionPriority.TIER_1_ACTIVE_CHART,
                                keys = listOf(resolvedChartKey),
                                mode = UpstoxFeedMode.FULL
                            )
                        }
                    }
                } else {
                    activeChartUpstoxKey = null
                    upstoxClient.subscriptionManager.replacePriorityTierKeys(
                        priority = UpstoxSubscriptionPriority.TIER_1_ACTIVE_CHART,
                        keys = emptyList(),
                        mode = UpstoxFeedMode.FULL
                    )
                }

                val state = _uiState.value
                val cachedQuote = state.allStockQuotes[symbol]
                val cachedIdx = state.indices[symbol]
                val sectorPerf = cachedQuote?.let { q ->
                    state.sectorMetrics.firstOrNull { it.sector == q.primarySector }?.pctChange
                }
                val benchmarkPerf = if (isIndian) {
                    state.indices["^NSEI"]?.changePercent
                } else {
                    state.macroQuotes.firstOrNull { it.id == "SP500" }?.changePercent
                }
                val globalImpact = buildGlobalImpactSummary(
                    symbol = symbol,
                    macros = state.macroQuotes,
                    niftyQuote = state.indices["^NSEI"],
                    indiaVixQuote = state.indices[UpstoxInstrumentMapping.APP_SYMBOL_INDIA_VIX]
                )

                val analysisNowMs = System.currentTimeMillis()
                if (resolvedChartKey != null) {
                    if (!isValidUpstoxChartSession()) return@launch
                    val tfMinutes = chartTimeframeToMinutes(timeframe)
                    val histResult = upstoxHistoricalClient.fetchStockChartCandles(
                        instrumentKey = resolvedChartKey,
                        timeframe = timeframe,
                        forceRefresh = forceRefresh
                    )
                    if (!isValidUpstoxChartSession()) return@launch
                    val closedHistCandles = histResult.candles.filter { candle ->
                        (candle.bucketStartEpochMs + tfMinutes * 60_000L) <= analysisNowMs
                    }
                    if (tfMinutes in UpstoxCandleAggregator.ALL_SUPPORTED_TIMEFRAMES &&
                        closedHistCandles.isNotEmpty() &&
                        isValidUpstoxChartSession()
                    ) {
                        upstoxClient.candleAggregator.seedHistoricalCandles(
                            instrumentKey = resolvedChartKey,
                            timeframeMinutes = tfMinutes,
                            candles = closedHistCandles
                        )
                    }

                    // Ensure 15m higher-timeframe trend context when analyzing lower intraday timeframes
                    var trend15mDir: TimeframeTrend? = null
                    if (tfMinutes < 15) {
                        var snap15m = upstoxClient.candleAggregator.getSnapshot(resolvedChartKey, 15, analysisNowMs)
                        if (snap15m.completedCandles.size < 21) {
                            if (!isValidUpstoxChartSession()) return@launch
                            val res15 = upstoxHistoricalClient.fetchStockChartCandles(
                                instrumentKey = resolvedChartKey,
                                timeframe = ChartTimeframe.M15,
                                forceRefresh = forceRefresh
                            )
                            if (!isValidUpstoxChartSession()) return@launch
                            val closed15 = res15.candles.filter { c ->
                                (c.bucketStartEpochMs + 15 * 60_000L) <= analysisNowMs
                            }
                            if (closed15.isNotEmpty() && isValidUpstoxChartSession()) {
                                upstoxClient.candleAggregator.seedHistoricalCandles(
                                    instrumentKey = resolvedChartKey,
                                    timeframeMinutes = 15,
                                    candles = closed15
                                )
                            }
                            snap15m = upstoxClient.candleAggregator.getSnapshot(resolvedChartKey, 15, analysisNowMs)
                        }
                        val bars15 = snap15m.completedCandles.map {
                            OhlcvBar(it.bucketStartEpochMs / 1000L, it.open, it.high, it.low, it.close, it.volume ?: 0L)
                        }
                        trend15mDir = computeTrendDirectionFromBars(bars15)
                    }

                    val aggSnap = if (tfMinutes in UpstoxCandleAggregator.ALL_SUPPORTED_TIMEFRAMES) {
                        upstoxClient.candleAggregator.getSnapshot(resolvedChartKey, tfMinutes, analysisNowMs)
                    } else null

                    val mergedBars = mergeHistoricalWithAggregatorBars(
                        baseBars = histResult.bars,
                        aggregatorSnapshot = aggSnap,
                        includeForming = true
                    )

                    val wsTick = upstoxClient.latestTicks.value[resolvedChartKey]
                    val wsConn = upstoxClient.connectionState.value
                    val lastWsMs = wsTick?.timestampEpochMs?.takeIf { it > 0L }
                    val lastRestMs = when {
                        cachedQuote != null && cachedQuote.source.equals("UPSTOX REST", ignoreCase = true) ->
                            cachedQuote.lastUpdatedEpochMs.takeIf { it > 0L }
                        cachedIdx != null && cachedIdx.source.equals("UPSTOX REST", ignoreCase = true) ->
                            cachedIdx.lastUpdatedEpochMs.takeIf { it > 0L }
                        else -> null
                    }
                    val lastHistMs = histResult.lastHistoricalCandleTimestampMs

                    val wsFreshStatus = lastWsMs?.let { ts ->
                        computePerInstrumentDataStatus(symbol, ts, wsConn, analysisNowMs)
                    }
                    val isExchangeOpen = if (MarketSessionEngine.isIndianSymbol(symbol)) {
                        MarketSessionEngine.evaluateSession(analysisNowMs).isIndianExchangeOpen
                    } else {
                        MarketSessionEngine.isUsExchangeOpen(analysisNowMs)
                    }
                    val fallbackBarTsMs = mergedBars.lastOrNull()?.timestampSec?.let { it * 1000L }?.takeIf { it > 0L }
                    val fallbackQuoteTsMs = listOfNotNull(
                        cachedQuote?.lastUpdatedEpochMs?.takeIf { it > 0L },
                        cachedIdx?.lastUpdatedEpochMs?.takeIf { it > 0L }
                    ).maxOrNull()
                    val bestClosedSessionTsMs = maxOf(
                        lastWsMs ?: 0L,
                        lastRestMs ?: 0L,
                        lastHistMs ?: 0L,
                        fallbackQuoteTsMs ?: 0L,
                        fallbackBarTsMs ?: 0L
                    )

                    val (effectiveStatus, effectiveSource, effectiveTs) = when {
                        wsTick != null && wsFreshStatus == DataStatus.LIVE ->
                            Triple(DataStatus.LIVE, "UPSTOX V3", lastWsMs ?: analysisNowMs)
                        !isExchangeOpen && (mergedBars.isNotEmpty() || cachedQuote != null || cachedIdx?.price != null) ->
                            Triple(
                                DataStatus.EOD,
                                if (lastRestMs != null) "UPSTOX REST / HISTORICAL V3" else "UPSTOX HISTORICAL V3",
                                bestClosedSessionTsMs
                            )
                        wsFreshStatus != null && lastWsMs != null ->
                            Triple(wsFreshStatus, "UPSTOX V3", lastWsMs)
                        cachedQuote != null && cachedQuote.source.equals("UPSTOX REST", ignoreCase = true) ->
                            Triple(
                                UpstoxMarketQuoteClient.classifyRestSnapshotStatus(
                                    snapshotTsMs = cachedQuote.lastUpdatedEpochMs,
                                    nowMs = analysisNowMs,
                                    isExchangeOpen = isExchangeOpen
                                ),
                                "UPSTOX REST",
                                cachedQuote.lastUpdatedEpochMs
                            )
                        cachedIdx?.price != null && cachedIdx.source.equals("UPSTOX REST", ignoreCase = true) ->
                            Triple(
                                UpstoxMarketQuoteClient.classifyRestSnapshotStatus(
                                    snapshotTsMs = cachedIdx.lastUpdatedEpochMs,
                                    nowMs = analysisNowMs,
                                    isExchangeOpen = isExchangeOpen
                                ),
                                "UPSTOX REST",
                                cachedIdx.lastUpdatedEpochMs
                            )
                        mergedBars.isNotEmpty() ->
                            Triple(DataStatus.HISTORICAL, "UPSTOX HISTORICAL V3", lastHistMs ?: fallbackBarTsMs ?: 0L)
                        else ->
                            Triple(DataStatus.UNAVAILABLE, "UPSTOX HISTORICAL V3", 0L)
                    }

                    val lastBar = mergedBars.lastOrNull()
                    val currentPrice = wsTick?.ltp?.takeIf { it > 0.0 }
                        ?: cachedQuote?.price?.takeIf { it > 0.0 }
                        ?: cachedIdx?.price?.takeIf { it > 0.0 }
                        ?: lastBar?.close
                        ?: 0.0

                    if (currentPrice <= 0.0 && mergedBars.isEmpty()) {
                        if (!isValidUpstoxChartSession()) return@launch
                        val errMsg = histResult.errorMessage
                            ?: "No Upstox Historical or Quote data available for $symbol (${timeframe.label})."
                        _uiState.update {
                            it.copy(
                                stockAnalysisState = AsyncPanelState.Error(errMsg),
                                activeChartDiagnostics = ChartDiagnosticsTelemetry(
                                    instrumentKey = resolvedChartKey,
                                    historicalApiStatus = histResult.apiStatus.label,
                                    historicalCandleCount = 0,
                                    wsSubscriptionStatus = if (wsConn == UpstoxConnectionState.LIVE || wsConn == UpstoxConnectionState.CONNECTED) "SUBSCRIBED (FULL)" else wsConn.name,
                                    lastWsTickTimestampMs = lastWsMs,
                                    lastRestSnapshotTimestampMs = lastRestMs,
                                    candleAggregationStatus = aggSnap?.status?.name ?: "UNAVAILABLE",
                                    signalSuppressionReason = errMsg,
                                    dataSourceStatus = DataStatus.UNAVAILABLE
                                )
                            )
                        }
                        return@launch
                    }

                    val prevClose = resolvePreviousClose(
                        wsClosePrice = wsTick?.closePrice,
                        cachedQuote = cachedQuote,
                        cachedIdx = cachedIdx,
                        bars = mergedBars,
                        timeframe = timeframe,
                        isIndianSymbol = isIndian,
                        fallbackPrice = currentPrice
                    )
                    val dayHigh = maxOf(
                        cachedQuote?.dayHigh ?: 0.0,
                        cachedIdx?.dayHigh ?: 0.0,
                        currentPrice
                    )
                    val dayLow = listOfNotNull(
                        cachedQuote?.dayLow?.takeIf { it > 0.0 },
                        cachedIdx?.dayLow?.takeIf { it > 0.0 },
                        currentPrice.takeIf { it > 0.0 }
                    ).minOrNull() ?: currentPrice
                    val volume = maxOf(
                        wsTick?.volume ?: 0L,
                        cachedQuote?.volume ?: 0L,
                        lastBar?.volume ?: 0L
                    )
                    val isLastClosed = lastBar != null &&
                        ((lastBar.timestampSec * 1000L + tfMinutes * 60_000L) <= analysisNowMs)
                    val wsSubLabel = when {
                        upstoxClient.subscriptionManager.diagnostics.value.activeByKey.containsKey(resolvedChartKey) ->
                            "SUBSCRIBED (${upstoxClient.subscriptionManager.diagnostics.value.activeByKey[resolvedChartKey]?.name ?: "FULL"})"
                        wsConn == UpstoxConnectionState.LIVE || wsConn == UpstoxConnectionState.CONNECTED -> "PENDING_SUB"
                        else -> wsConn.name
                    }
                    val missingIntervals = histResult.missingIntervalCount +
                        (aggSnap?.let {
                            UpstoxCandleAggregator.countMissingSameDayIntervals(it.completedCandles, tfMinutes)
                        } ?: 0)

                    val indexDerivSnapshot = when (resolvedChartKey) {
                        UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_50 -> state.niftyDerivatives
                        UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_BANK -> state.bankNiftyDerivatives
                        else -> null
                    }
                    val (indexPcr, indexOiAligned) = if (!StockDeepAnalysisEngine.isEquitySymbol(symbol) && indexDerivSnapshot != null) {
                        val expectedIdx = if (resolvedChartKey == UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_BANK) {
                            "BANK NIFTY"
                        } else {
                            "NIFTY 50"
                        }
                        NiftyOptionSignalEngine.resolveOiPcrInputs(
                            explicitPcr = null,
                            explicitOiAligned = null,
                            derivatives = indexDerivSnapshot,
                            isCeDirection = trend15mDir != TimeframeTrend.BEARISH,
                            nowEpochMs = analysisNowMs,
                            expectedIndexName = expectedIdx
                        )
                    } else {
                        null to false
                    }

                    val analysis = StockDeepAnalysisEngine.analyzeStock(
                        symbol = symbol,
                        fallbackQuote = cachedQuote,
                        timeframe = timeframe,
                        bars = mergedBars,
                        currentPrice = currentPrice,
                        previousClose = prevClose,
                        dayHigh = dayHigh,
                        dayLow = dayLow,
                        volume = volume,
                        dataStatus = effectiveStatus,
                        source = effectiveSource,
                        dataTimestampEpochMs = effectiveTs,
                        allNews = state.officialNews,
                        nowEpochMs = analysisNowMs,
                        openPrice = cachedQuote?.openPrice?.takeIf { it > 0.0 } ?: mergedBars.firstOrNull()?.open ?: 0.0,
                        displayNameOverride = upstoxKeyDisplayName[resolvedChartKey],
                        sectorPerfPct = sectorPerf,
                        benchmarkPerfPct = benchmarkPerf,
                        globalImpactSummary = globalImpact,
                        instrumentKey = resolvedChartKey,
                        lastWsTickTimestampMs = lastWsMs,
                        lastRestSnapshotTimestampMs = lastRestMs,
                        lastHistoricalCandleTimestampMs = lastHistMs,
                        historicalApiStatus = buildString {
                            append(histResult.apiStatus.label)
                            if (histResult.usedLowerTimeframeAggregation) append(" (1m→${timeframe.label})")
                            if (histResult.fromCache) append(" [Cache]")
                        },
                        historicalCandleCount = histResult.candles.size,
                        wsSubscriptionStatus = wsSubLabel,
                        candleAggregationStatus = aggSnap?.status?.name ?: if (tfMinutes in UpstoxCandleAggregator.ALL_SUPPORTED_TIMEFRAMES) "SEEDED" else "HIST_ONLY",
                        missingCandleCount = missingIntervals,
                        trend15mDirection = trend15mDir,
                        isLastCandleConfirmedClosed = isLastClosed,
                        pcr = indexPcr,
                        isOiBullishOrBearish = indexOiAligned
                    )
                    if (!isValidUpstoxChartSession()) return@launch
                    _uiState.update {
                        it.copy(
                            stockAnalysisState = AsyncPanelState.Success(analysis),
                            activeChartDiagnostics = analysis.chartDiagnostics
                        )
                    }
                    val aiNote = aiService.explainStockSetup(analysis, state.language)
                    if (!isValidUpstoxChartSession()) return@launch
                    _uiState.update { current ->
                        val currSuccess = current.stockAnalysisState as? AsyncPanelState.Success
                        if (currSuccess != null && currSuccess.data.symbol == symbol && currSuccess.data.timeframe == timeframe) {
                            current.copy(stockAnalysisState = AsyncPanelState.Success(currSuccess.data.copy(aiNarrativeExplanation = aiNote)))
                        } else current
                    }
                    return@launch
                }

                // Non-Indian or unmapped symbol fallback to configured MarketDataProvider
                val parsed = marketProvider.fetchStockTimeframeBars(symbol, timeframe)
                val isNonIndianExchangeOpen = if (isIndian) {
                    MarketSessionEngine.evaluateSession(analysisNowMs).isIndianExchangeOpen
                } else {
                    MarketSessionEngine.isUsExchangeOpen(analysisNowMs)
                }
                if (parsed == null) {
                    if (cachedQuote != null) {
                        val sanitizedFallbackStatus = if (cachedQuote.source.equals("UPSTOX REST", ignoreCase = true)) {
                            UpstoxMarketQuoteClient.classifyRestSnapshotStatus(
                                snapshotTsMs = cachedQuote.lastUpdatedEpochMs,
                                nowMs = analysisNowMs,
                                isExchangeOpen = isNonIndianExchangeOpen
                            )
                        } else {
                            MarketSessionEngine.sanitizeStatusForSymbol(
                                symbol = symbol,
                                rawStatus = cachedQuote.dataStatus,
                                nowEpochMs = analysisNowMs
                            )
                        }
                        val fallbackAnalysis = StockDeepAnalysisEngine.analyzeStock(
                            symbol = symbol,
                            fallbackQuote = cachedQuote,
                            timeframe = timeframe,
                            bars = emptyList(),
                            currentPrice = cachedQuote.price,
                            previousClose = cachedQuote.previousClose.takeIf { it > 0.0 } ?: cachedQuote.price,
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
                            globalImpactSummary = globalImpact,
                            historicalApiStatus = if (isIndian) "UNMAPPED_KEY" else "PROVIDER_UNAVAILABLE",
                            historicalCandleCount = 0
                        )
                        if (!isCurrentChartJob()) return@launch
                        _uiState.update {
                            it.copy(
                                stockAnalysisState = AsyncPanelState.Success(fallbackAnalysis),
                                activeChartDiagnostics = fallbackAnalysis.chartDiagnostics
                            )
                        }
                    } else {
                        if (!isCurrentChartJob()) return@launch
                        _uiState.update {
                            it.copy(stockAnalysisState = AsyncPanelState.Error("Unable to load real chart data for $symbol (${timeframe.label}). Sync Upstox Instrument Master or check connection."))
                        }
                    }
                    return@launch
                }

                val sanitizedParsedStatus = MarketSessionEngine.sanitizeStatusForSymbol(
                    symbol = symbol,
                    rawStatus = parsed.dataStatus,
                    nowEpochMs = analysisNowMs
                )
                val parsedTsMs = parsed.marketTimeMs.takeIf { it > 0L }
                    ?: parsed.bars.lastOrNull()?.timestampSec?.times(1000L)?.takeIf { it > 0L }
                    ?: 0L
                val parsedPrevClose = parsed.previousClose.takeIf { it > 0.0 }
                    ?: resolvePreviousCloseFromBars(parsed.bars, timeframe, isIndian)
                    ?: parsed.regularMarketPrice
                val analysis = StockDeepAnalysisEngine.analyzeStock(
                    symbol = symbol,
                    fallbackQuote = cachedQuote,
                    timeframe = timeframe,
                    bars = parsed.bars,
                    currentPrice = parsed.regularMarketPrice,
                    previousClose = parsedPrevClose,
                    dayHigh = parsed.dayHigh,
                    dayLow = parsed.dayLow,
                    volume = parsed.regularMarketVolume,
                    dataStatus = sanitizedParsedStatus,
                    source = if (parsed.exchangeName.startsWith("IIFL", ignoreCase = true)) {
                        "${parsed.exchangeName} Read-Only Backend"
                    } else {
                        "${parsed.exchangeName} Market Feed"
                    },
                    dataTimestampEpochMs = parsedTsMs,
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
                    globalImpactSummary = globalImpact,
                    historicalApiStatus = "PROVIDER_FEED",
                    historicalCandleCount = parsed.bars.size,
                    lastHistoricalCandleTimestampMs = parsed.bars.lastOrNull()?.timestampSec?.times(1000L)
                )
                if (!isCurrentChartJob()) return@launch
                _uiState.update {
                    it.copy(
                        stockAnalysisState = AsyncPanelState.Success(analysis),
                        activeChartDiagnostics = analysis.chartDiagnostics
                    )
                }

                // Enrich with concise AI setup explanation asynchronously without blocking UI
                if (!isCurrentChartJob()) return@launch
                val aiNote = aiService.explainStockSetup(analysis, state.language)
                if (!isCurrentChartJob()) return@launch
                _uiState.update { current ->
                    val currSuccess = current.stockAnalysisState as? AsyncPanelState.Success
                    if (currSuccess != null && currSuccess.data.symbol == symbol && currSuccess.data.timeframe == timeframe) {
                        current.copy(stockAnalysisState = AsyncPanelState.Success(currSuccess.data.copy(aiNarrativeExplanation = aiNote)))
                    } else current
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (isCurrentChartJob() && (!isIndianSymbol || chartSessionGen == coreWarmupSessionGeneration.get())) {
                    safeLogE("Stock deep analysis failed for $symbol", e)
                    _uiState.update {
                        it.copy(stockAnalysisState = AsyncPanelState.Error(e.localizedMessage ?: "Failed to analyze $symbol."))
                    }
                }
            }
        }
        loadStockChartJob = launchedJob
        launchedJob.invokeOnCompletion {
            if (loadStockChartJob === launchedJob) {
                loadStockChartJob = null
                activeChartLoadIsIndian = false
            }
        }
        launchedJob.start()
    }

    private fun computeTrendDirectionFromBars(bars: List<OhlcvBar>): TimeframeTrend {
        if (bars.size < 21) return TimeframeTrend.SIDEWAYS
        val closes = bars.map { it.close }
        val ema9 = TechnicalIndicatorEngine.calculateEmaSeries(closes, 9).lastOrNull() ?: return TimeframeTrend.SIDEWAYS
        val ema21 = TechnicalIndicatorEngine.calculateEmaSeries(closes, 21).lastOrNull() ?: return TimeframeTrend.SIDEWAYS
        if (ema9.isNaN() || ema21.isNaN()) return TimeframeTrend.SIDEWAYS
        val diffPct = if (ema21 > 0.0) kotlin.math.abs(ema9 - ema21) / ema21 else 0.0
        return when {
            diffPct < 0.0008 -> TimeframeTrend.SIDEWAYS
            ema9 > ema21 -> TimeframeTrend.BULLISH
            else -> TimeframeTrend.BEARISH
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

    private var loadOptionsChainJob: Job? = null
    private val optionsChainRequestGeneration = AtomicLong(0L)
    @Volatile
    private var latestRequestedOptionsSymbol: String? = null

    private fun isCurrentOptionsChainRequest(requestGen: Long, symbol: String): Boolean {
        if (optionsChainRequestGeneration.get() != requestGen) return false
        if (!latestRequestedOptionsSymbol.equals(symbol, ignoreCase = true)) return false
        val activeSym = _uiState.value.activeStockSymbol
        return activeSym == null || activeSym.equals(symbol, ignoreCase = true)
    }

    fun loadStockOptionsChain(symbol: String, selectedExpiry: String? = null) {
        val requestGen = optionsChainRequestGeneration.incrementAndGet()
        latestRequestedOptionsSymbol = symbol
        loadOptionsChainJob?.cancel()
        loadOptionsChainJob = viewModelScope.launch {
            if (!isCurrentOptionsChainRequest(requestGen, symbol)) return@launch
            _uiState.update { st ->
                if (!isCurrentOptionsChainRequest(requestGen, symbol)) st
                else st.copy(activeStockOptionsChain = AsyncPanelState.Loading)
            }
            try {
                val chain = marketProvider.fetchOptionsChainForSymbol(symbol, selectedExpiry)
                coroutineContext.ensureActive()
                if (!isCurrentOptionsChainRequest(requestGen, symbol)) return@launch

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
                    coroutineContext.ensureActive()
                    if (!isCurrentOptionsChainRequest(requestGen, symbol)) return@launch
                    _uiState.update { st ->
                        if (!isCurrentOptionsChainRequest(requestGen, symbol)) st
                        else st.copy(
                            activeStockOptionsChain = AsyncPanelState.Success(chain),
                            optionsIntelligenceSummary = summary
                        )
                    }
                } else {
                    if (!isCurrentOptionsChainRequest(requestGen, symbol)) return@launch
                    _uiState.update { st ->
                        if (!isCurrentOptionsChainRequest(requestGen, symbol)) st
                        else st.copy(
                            activeStockOptionsChain = AsyncPanelState.Error("Options chain unavailable for $symbol."),
                            optionsIntelligenceSummary = null
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!isCurrentOptionsChainRequest(requestGen, symbol)) return@launch
                _uiState.update { st ->
                    if (!isCurrentOptionsChainRequest(requestGen, symbol)) st
                    else st.copy(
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
                safeLogW("Tips multi-timeframe chart refresh failed: ${e.message}")
                _uiState.update { it.copy(isLoadingTipsCharts = false) }
            } finally {
                tipsChartsMutex.unlock()
            }
        }
    }

    /**
     * Phase 5.9: Scans eligible NSE equities using Upstox V3 Historical + Intraday candles (3m/5m/15m)
     * plus any already-subscribed WS live ticks without subscribing the whole NSE universe to WS FULL.
     */
    fun scanIntradayStockOpportunities(
        timeframe: ChartTimeframe = _uiState.value.selectedOpportunityTimeframe,
        forceRefresh: Boolean = false
    ) {
        if (!com.example.domain.config.FeatureFlags.stockIntradaySignalsEnabled) {
            _uiState.update { it.copy(stockIntradayOpportunities = emptyList(), isScanningIntradayOpportunities = false) }
            return
        }
        val scanTf = if (timeframe in StockIntradaySignalEngine.SUPPORTED_TIMEFRAMES) timeframe else ChartTimeframe.M5
        viewModelScope.launch {
            if (!opportunityScanMutex.tryLock()) return@launch
            try {
                _uiState.update {
                    it.copy(
                        selectedOpportunityTimeframe = scanTf,
                        isScanningIntradayOpportunities = true
                    )
                }
                val st = _uiState.value
                val watchlistIndian = categorizedWatchlist.value
                    .map { it.symbol }
                    .filter { MarketSessionEngine.isIndianSymbol(it) && !it.startsWith("^") }
                val activeTradesIndian = liveMonitoredTrades.value
                    .filter { it.isActive && MarketSessionEngine.isIndianSymbol(it.symbol) && !it.symbol.startsWith("^") }
                    .map { it.symbol }
                val highMoverIndian = st.allStockQuotes.values
                    .filter { MarketSessionEngine.isIndianSymbol(it.symbol) && !it.symbol.startsWith("^") }
                    .sortedByDescending { kotlin.math.abs(it.changePercent) }
                    .map { it.symbol }
                val fallbackNse = NseUniverseRegistry.allStocks.map { it.symbol }
                val scanSymbols = (watchlistIndian + activeTradesIndian + highMoverIndian + fallbackNse)
                    .distinct()
                    .take(20)

                val keyMap = resolveSymbolKeyMap(scanSymbols)
                val nowMs = System.currentTimeMillis()
                val wsConn = upstoxClient.connectionState.value
                val sem = Semaphore(3)
                val rateLimitOrAuthHit = AtomicBoolean(false)

                val evaluated = coroutineScope {
                    scanSymbols.mapNotNull { sym ->
                        val key = keyMap[sym] ?: return@mapNotNull null
                        async {
                            sem.withPermit {
                                if (rateLimitOrAuthHit.get()) return@withPermit null
                                val tfRes = upstoxHistoricalClient.fetchStockChartCandles(key, scanTf, forceRefresh)
                                if (tfRes.authFailed || tfRes.rateLimited) {
                                    rateLimitOrAuthHit.set(true)
                                }
                                val res15 = if (scanTf == ChartTimeframe.M15 || rateLimitOrAuthHit.get()) {
                                    tfRes
                                } else {
                                    upstoxHistoricalClient.fetchStockChartCandles(key, ChartTimeframe.M15, forceRefresh).also { secRes ->
                                        if (secRes.authFailed || secRes.rateLimited) {
                                            rateLimitOrAuthHit.set(true)
                                        }
                                    }
                                }
                                val tfMin = chartTimeframeToMinutes(scanTf)
                                val aggTf = upstoxClient.candleAggregator.getSnapshot(key, tfMin, nowMs)
                                val agg15 = upstoxClient.candleAggregator.getSnapshot(key, 15, nowMs)

                                val barsTf = mergeHistoricalWithAggregatorBars(tfRes.bars, aggTf, includeForming = false)
                                val bars15 = mergeHistoricalWithAggregatorBars(res15.bars, agg15, includeForming = false)
                                val quote = st.allStockQuotes[sym]
                                val wsTick = upstoxClient.latestTicks.value[key]

                                val (effStatus, effSource, effTs) = when {
                                    wsTick != null && computePerInstrumentDataStatus(sym, wsTick.timestampEpochMs, wsConn, nowMs) == DataStatus.LIVE ->
                                        Triple(DataStatus.LIVE, "UPSTOX V3", wsTick.timestampEpochMs)
                                    quote != null && quote.source.equals("UPSTOX REST", ignoreCase = true) ->
                                        Triple(
                                            MarketSessionEngine.sanitizeStatusForSymbol(sym, quote.dataStatus, nowMs),
                                            "UPSTOX REST",
                                            quote.lastUpdatedEpochMs
                                        )
                                    barsTf.isNotEmpty() ->
                                        Triple(
                                            MarketSessionEngine.sanitizeStatusForSymbol(sym, DataStatus.HISTORICAL, nowMs),
                                            "UPSTOX HISTORICAL V3",
                                            tfRes.lastHistoricalCandleTimestampMs ?: nowMs
                                        )
                                    else -> Triple(DataStatus.UNAVAILABLE, "UPSTOX V3", nowMs)
                                }

                                val lastBar = barsTf.lastOrNull()
                                val isLastClosed = lastBar != null &&
                                    ((lastBar.timestampSec * 1000L + tfMin * 60_000L) <= nowMs)
                                val currPrice = wsTick?.ltp?.takeIf { it > 0.0 }
                                    ?: quote?.price?.takeIf { it > 0.0 }
                                    ?: lastBar?.close
                                    ?: 0.0
                                val meta = NseUniverseRegistry.bySymbol[sym]
                                val shortSym = quote?.shortSymbol ?: meta?.shortSymbol ?: sym.removeSuffix(".NS").removeSuffix(".BO")
                                val stockName = quote?.name ?: upstoxKeyDisplayName[key] ?: meta?.name ?: shortSym

                                StockIntradaySignalEngine.evaluateStockSignal(
                                    symbol = sym,
                                    shortSymbol = shortSym,
                                    stockName = stockName,
                                    instrumentKey = key,
                                    timeframe = scanTf,
                                    bars = barsTf,
                                    bars15m = bars15,
                                    currentPrice = currPrice,
                                    previousClose = quote?.previousClose ?: 0.0,
                                    dayHigh = quote?.dayHigh ?: 0.0,
                                    dayLow = quote?.dayLow ?: 0.0,
                                    volume = maxOf(wsTick?.volume ?: 0L, quote?.volume ?: 0L, lastBar?.volume ?: 0L),
                                    dataStatus = effStatus,
                                    source = effSource,
                                    dataTimestampEpochMs = effTs,
                                    isLastCandleClosed = isLastClosed,
                                    nowEpochMs = nowMs
                                )
                            }
                        }
                    }.awaitAll().filterNotNull()
                }.sortedWith(
                    compareByDescending<StockIntradaySignalResult> {
                        it.action == StockIntradayAction.BUY || it.action == StockIntradayAction.SELL
                    }.thenByDescending { it.tradeQualityScore.totalScore }
                )

                _uiState.update {
                    it.copy(
                        stockIntradayOpportunities = evaluated,
                        isScanningIntradayOpportunities = false,
                        lastOpportunityScanMs = System.currentTimeMillis()
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                safeLogW("Phase 5.9 intraday opportunity scan failed: ${e.message}")
            } finally {
                _uiState.update { it.copy(isScanningIntradayOpportunities = false) }
                opportunityScanMutex.unlock()
            }
        }
    }

    private fun currentCachedBarsForTimeframe(
        timeframe: ChartTimeframe,
        nowMs: Long = System.currentTimeMillis()
    ): Map<String, List<OhlcvBar>> {
        val tfMinutes = when (timeframe) {
            ChartTimeframe.M1 -> 1
            ChartTimeframe.M3 -> 3
            ChartTimeframe.M5 -> 5
            ChartTimeframe.M15 -> 15
            ChartTimeframe.H1 -> 60
            ChartTimeframe.H4 -> 240
            ChartTimeframe.D1 -> 1440
            else -> 15
        }
        val result = mutableMapOf<String, List<OhlcvBar>>()
        for ((key, entry) in intradayBarsCache) {
            if (key.second == timeframe && (nowMs - entry.fetchedAtMs) <= TIPS_CHART_STALE_CACHE_MS) {
                val validation = TechnicalIndicatorEngine.validateIntradayBarSeries(entry.bars, tfMinutes, nowMs)
                if (validation.isValid) {
                    result[key.first] = validation.confirmedBars
                }
            }
        }
        return result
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
        tips.forEach { tip ->
            val idxQuote = indices[tip.symbol]
            val stkQuote = stockQuotes[tip.symbol]
            val quoteStatus = idxQuote?.dataStatus ?: stkQuote?.dataStatus
            val quoteTs = idxQuote?.lastUpdatedEpochMs ?: stkQuote?.lastUpdatedEpochMs ?: 0L
            // Guard against stale, demo, or unavailable prices triggering false milestone alerts
            if (quoteStatus == DataStatus.UNAVAILABLE || quoteStatus == DataStatus.DEMO || quoteStatus == DataStatus.STALE) {
                return@forEach
            }
            if (quoteTs <= 0L || quoteTs > nowMs + ClockSkew.MAX_FUTURE_SKEW_MS ||
                (nowMs - quoteTs) > MarketSessionEngine.SIGNAL_MAX_STALENESS_MS
            ) {
                return@forEach
            }
            val livePrice = idxQuote?.price ?: stkQuote?.price ?: return@forEach
            if (!livePrice.isFinite() || livePrice <= 0.0) return@forEach
            val res = AdvancedTradingEngine.evaluateTipSignalMilestone(tip, livePrice, nowMs) ?: return@forEach
            val (milestoneKey, ev) = res
            val entryBucket = kotlin.math.round(tip.currentPrice * 20.0).toLong()
            val dedupeKey = "${tip.symbol}_${tip.timeframe}_${tip.action.name}_${entryBucket}_$milestoneKey"
            val prevMs = triggeredTipMilestones[dedupeKey]
            if (prevMs != null && (nowMs - prevMs) < 30L * 60L * 1000L) return@forEach
            triggeredTipMilestones[dedupeKey] = nowMs
            events += ev
            if (context != null) {
                BreakingNewsNotifier.sendAlert(
                    context = context,
                    title = ev.title,
                    body = ev.message,
                    notificationId = 6100 + (kotlin.math.abs(dedupeKey.hashCode()) % 5000)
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
        niftyQuote: IndexQuote?,
        indiaVixQuote: IndexQuote? = null
    ): String {
        return Companion.buildGlobalImpactSummary(
            symbol = symbol,
            macros = macros,
            niftyQuote = niftyQuote,
            indiaVixQuote = indiaVixQuote,
            nowMs = System.currentTimeMillis()
        )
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
        if (!com.example.domain.config.FeatureFlags.iiflBackendEnabled) {
            _uiState.update { it.copy(userMessage = "IIFL backend path is disabled by feature flag.") }
            return
        }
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
        if (!com.example.domain.config.FeatureFlags.iiflBackendEnabled) {
            _uiState.update { it.copy(userMessage = "IIFL backend path is disabled by feature flag.") }
            return
        }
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
        if (!com.example.domain.config.FeatureFlags.iiflBackendEnabled) {
            _uiState.update { it.copy(userMessage = "IIFL backend path is disabled by feature flag.") }
            return
        }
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
        const val DECISION_FLIP_CONFIRM_REFRESHES = 2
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
        // NIFTY 50 has 50 constituents; a lower cap leaves breadth with only about half of them subscribed.
        const val MAX_BREADTH_SUBSCRIPTIONS = 60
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
            if (tickTimestampMs == null || tickTimestampMs <= 0L || tickTimestampMs > nowMs + ClockSkew.MAX_FUTURE_SKEW_MS) {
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
            if (!tick.ltp.isFinite() || tick.ltp <= 0.0) return
            if (tick.timestampEpochMs < UpstoxCandleAggregator.MIN_VALID_EPOCH_MS ||
                tick.timestampEpochMs > nowMs + UpstoxCandleAggregator.DEFAULT_MAX_FUTURE_SKEW_MS
            ) {
                return
            }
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
                    val safeStatus = if (existing.source.equals("UPSTOX REST", ignoreCase = true)) {
                        UpstoxMarketQuoteClient.classifyRestSnapshotStatus(
                            snapshotTsMs = existing.lastUpdatedEpochMs,
                            nowMs = nowMs,
                            isExchangeOpen = MarketSessionEngine.evaluateSession(nowMs).isIndianExchangeOpen
                        )
                    } else {
                        computePerInstrumentDataStatus(sym, existing.lastUpdatedEpochMs, connState, nowMs)
                    }
                    if (existing.dataStatus != safeStatus) {
                        if (mutable == null) mutable = indices.toMutableMap()
                        mutable!![sym] = existing.copy(dataStatus = safeStatus)
                        changed = true
                    }
                }
            }
            return if (changed) mutable!! else indices
        }

        internal fun shouldSeedWarmupCandlesForSession(
            capturedGen: Long,
            currentGen: Long,
            isTokenConfigured: Boolean
        ): Boolean {
            return capturedGen == currentGen && isTokenConfigured
        }

        internal fun removeUpstoxSensexQuote(
            indices: Map<String, IndexQuote>
        ): Map<String, IndexQuote> {
            val sensex = indices[UpstoxInstrumentMapping.APP_SYMBOL_SENSEX] ?: return indices
            return if (sensex.source.startsWith("UPSTOX", ignoreCase = true)) {
                indices - UpstoxInstrumentMapping.APP_SYMBOL_SENSEX
            } else {
                indices
            }
        }

        internal fun syncIndiaVixMacroFromIndices(
            macroQuotes: List<MacroQuote>,
            indices: Map<String, IndexQuote>
        ): List<MacroQuote> {
            val idxVix = indices[UpstoxInstrumentMapping.APP_SYMBOL_INDIA_VIX] ?: return macroQuotes
            val projected = MacroQuote(
                id = "INDIAVIX",
                symbol = UpstoxInstrumentMapping.APP_SYMBOL_INDIA_VIX,
                labelEn = idxVix.nameEn.ifBlank { "India VIX" },
                labelHi = idxVix.nameHi.ifBlank { "इंडिया VIX" },
                unit = "",
                price = idxVix.price,
                changePercent = idxVix.changePercent,
                dataStatus = idxVix.dataStatus,
                source = idxVix.source,
                lastUpdatedEpochMs = idxVix.lastUpdatedEpochMs
            )
            val existingIdx = macroQuotes.indexOfFirst { it.id == "INDIAVIX" }
            if (existingIdx >= 0) {
                if (macroQuotes[existingIdx] == projected) return macroQuotes
                return macroQuotes.toMutableList().apply { set(existingIdx, projected) }
            }
            return macroQuotes + projected
        }

        internal fun buildGlobalImpactSummary(
            symbol: String,
            macros: List<MacroQuote>,
            niftyQuote: IndexQuote?,
            indiaVixQuote: IndexQuote? = null,
            nowMs: Long = System.currentTimeMillis()
        ): String {
            val nasdaq = macros.firstOrNull { it.id == "NASDAQ" }
            val sp500 = macros.firstOrNull { it.id == "SP500" }
            val ust10y = macros.firstOrNull { it.id == "UST10Y" }
            val brent = macros.firstOrNull { it.id == "BRENT" }
            val usdinr = macros.firstOrNull { it.id == "USDINR" }
            val resolvedVix = MarketDecisionEngine.resolveAuthoritativeIndiaVix(
                indices = indiaVixQuote?.let {
                    mapOf(UpstoxInstrumentMapping.APP_SYMBOL_INDIA_VIX to it)
                } ?: emptyMap(),
                macroById = macros.associateBy { it.id },
                nowEpochMs = nowMs
            )
            val parts = mutableListOf<String>()
            if (MarketSessionEngine.isIndianSymbol(symbol)) {
                niftyQuote?.changePercent?.let { parts += "NIFTY 50 ${String.format(Locale.US, "%+.2f%%", it)}" }
                if (resolvedVix.isAvailable && resolvedVix.price != null) {
                    parts += "India VIX ${String.format(Locale.US, "%.2f", resolvedVix.price)}"
                }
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

        internal fun syncUpstoxStocksStatus(
            stocks: Map<String, StockQuote>,
            connState: UpstoxConnectionState,
            nowMs: Long
        ): Map<String, StockQuote> {
            if (stocks.isEmpty()) return stocks
            var mutable: MutableMap<String, StockQuote>? = null
            stocks.forEach { (sym, existing) ->
                if (existing.source.equals("UPSTOX REST", ignoreCase = true)) {
                    val isOpen = if (MarketSessionEngine.isIndianSymbol(sym)) {
                        MarketSessionEngine.evaluateSession(nowMs).isIndianExchangeOpen
                    } else {
                        MarketSessionEngine.isUsExchangeOpen(nowMs)
                    }
                    val safeStatus = UpstoxMarketQuoteClient.classifyRestSnapshotStatus(
                        snapshotTsMs = existing.lastUpdatedEpochMs,
                        nowMs = nowMs,
                        isExchangeOpen = isOpen
                    )
                    if (existing.dataStatus != safeStatus) {
                        if (mutable == null) mutable = stocks.toMutableMap()
                        mutable!![sym] = existing.copy(dataStatus = safeStatus)
                    }
                } else if (existing.source.startsWith("UPSTOX", ignoreCase = true)) {
                    val safeStatus = computePerInstrumentDataStatus(sym, existing.lastUpdatedEpochMs, connState, nowMs)
                    if (existing.dataStatus != safeStatus) {
                        if (mutable == null) mutable = stocks.toMutableMap()
                        mutable!![sym] = existing.copy(dataStatus = safeStatus)
                    }
                }
            }
            return mutable ?: stocks
        }

        internal fun chartTimeframeToMinutes(tf: ChartTimeframe): Int = when (tf) {
            ChartTimeframe.M1 -> 1
            ChartTimeframe.M3 -> 3
            ChartTimeframe.M5 -> 5
            ChartTimeframe.M10 -> 10
            ChartTimeframe.M15 -> 15
            ChartTimeframe.M30 -> 30
            ChartTimeframe.H1 -> 60
            ChartTimeframe.H4 -> 240
            ChartTimeframe.D1 -> 1440
            ChartTimeframe.W1 -> 10080
            ChartTimeframe.MO1 -> 43200
        }

        internal fun mergeHistoricalWithAggregatorBars(
            baseBars: List<OhlcvBar>,
            aggregatorSnapshot: AggregatedTimeframeSnapshot?,
            includeForming: Boolean = true
        ): List<OhlcvBar> {
            if (aggregatorSnapshot == null) return baseBars
            val bySec = LinkedHashMap<Long, OhlcvBar>(baseBars.size + aggregatorSnapshot.completedCandles.size + 1)
            baseBars.forEach { bar -> bySec[bar.timestampSec] = bar }
            aggregatorSnapshot.completedCandles.forEach { c ->
                val sec = c.bucketStartEpochMs / 1000L
                val existing = bySec[sec]
                bySec[sec] = if (existing == null || c.tickCount > 0) {
                    OhlcvBar(sec, c.open, c.high, c.low, c.close, c.volume ?: 0L)
                } else existing
            }
            if (includeForming) {
                aggregatorSnapshot.formingCandle?.let { f ->
                    val sec = f.bucketStartEpochMs / 1000L
                    bySec[sec] = OhlcvBar(sec, f.open, f.high, f.low, f.close, f.volume ?: 0L)
                }
            }
            return bySec.values.sortedBy { it.timestampSec }
        }

        internal fun resolvePreviousClose(
            wsClosePrice: Double?,
            cachedQuote: StockQuote?,
            cachedIdx: IndexQuote?,
            bars: List<OhlcvBar>,
            timeframe: ChartTimeframe,
            isIndianSymbol: Boolean,
            fallbackPrice: Double
        ): Double {
            val nonSyntheticQuotePrev = cachedQuote?.previousClose?.takeIf {
                it > 0.0 && !(cachedQuote.source.equals("UPSTOX V3", ignoreCase = true) && it == cachedQuote.price)
            }
            val idxPrev = cachedIdx?.previousClose?.takeIf { it > 0.0 }
            val authWsCp = wsClosePrice?.takeIf { it > 0.0 }
            val anyQuotePrev = cachedQuote?.previousClose?.takeIf { it > 0.0 }
            return nonSyntheticQuotePrev
                ?: idxPrev
                ?: authWsCp
                ?: anyQuotePrev
                ?: resolvePreviousCloseFromBars(bars, timeframe, isIndianSymbol)
                ?: fallbackPrice
        }

        internal fun resolvePreviousCloseFromBars(
            bars: List<OhlcvBar>,
            timeframe: ChartTimeframe,
            isIndianSymbol: Boolean
        ): Double? {
            if (bars.size < 2) return null
            if (timeframe in listOf(ChartTimeframe.D1, ChartTimeframe.W1, ChartTimeframe.MO1)) {
                return bars[bars.size - 2].close.takeIf { it > 0.0 }
            }
            val tz = TimeZone.getTimeZone(if (isIndianSymbol) "Asia/Kolkata" else "America/New_York")
            val dayFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = tz }
            val lastDay = dayFmt.format(Date(bars.last().timestampSec * 1000L))
            val priorDayBar = bars.dropLast(1).lastOrNull { bar ->
                dayFmt.format(Date(bar.timestampSec * 1000L)) != lastDay
            }
            return priorDayBar?.close?.takeIf { it > 0.0 }
                ?: bars[bars.size - 2].close.takeIf { it > 0.0 }
        }

        internal fun applyLiveTickToStockAnalysis(
            currAnalysis: StockDeepAnalysis,
            instrumentKey: String,
            tick: UpstoxTick,
            updatedBars: List<OhlcvBar>,
            perStatus: DataStatus,
            candleAggregationStatus: String,
            wsSubscriptionStatus: String = "SUBSCRIBED (FULL)",
            trend15mDirection: TimeframeTrend? = null,
            isLastCandleConfirmedClosed: Boolean? = null,
            pcr: Double? = null,
            isOiBullishOrBearish: Boolean = false,
            allNews: List<OfficialNewsItem> = emptyList(),
            nowMs: Long
        ): StockDeepAnalysis {
            val resolvedPrevClose = when {
                currAnalysis.previousClose > 0.0 &&
                    !(currAnalysis.previousClose == currAnalysis.currentPrice && tick.closePrice != null && tick.closePrice > 0.0) ->
                    currAnalysis.previousClose
                tick.closePrice != null && tick.closePrice > 0.0 -> tick.closePrice
                currAnalysis.previousClose > 0.0 -> currAnalysis.previousClose
                else -> currAnalysis.currentPrice.takeIf { it > 0.0 } ?: tick.ltp
            }
            val newDayHigh = if (currAnalysis.dayHigh > 0.0) maxOf(currAnalysis.dayHigh, tick.ltp) else tick.ltp
            val newDayLow = if (currAnalysis.dayLow > 0.0) minOf(currAnalysis.dayLow, tick.ltp) else tick.ltp
            val newVolume = tick.volume.coerceAtLeast(currAnalysis.volume)
            val benchmarkPerfPct = currAnalysis.relativeStrengthVsBenchmark?.let { currAnalysis.changePercent - it }

            return StockDeepAnalysisEngine.analyzeStock(
                symbol = currAnalysis.symbol,
                fallbackQuote = null,
                timeframe = currAnalysis.timeframe,
                bars = updatedBars,
                currentPrice = tick.ltp,
                previousClose = resolvedPrevClose,
                dayHigh = newDayHigh,
                dayLow = newDayLow,
                volume = newVolume,
                dataStatus = perStatus,
                source = "UPSTOX V3",
                dataTimestampEpochMs = tick.timestampEpochMs,
                allNews = allNews,
                nowEpochMs = nowMs,
                openPrice = currAnalysis.openPrice,
                fiftyTwoWeekHigh = currAnalysis.fiftyTwoWeekHigh,
                fiftyTwoWeekLow = currAnalysis.fiftyTwoWeekLow,
                marketCap = currAnalysis.marketCap,
                currencySymbol = currAnalysis.currencySymbol,
                exchangeName = currAnalysis.exchangeName,
                displayNameOverride = currAnalysis.name,
                sectorPerfPct = currAnalysis.sectorPerfPct,
                benchmarkPerfPct = benchmarkPerfPct,
                globalImpactSummary = currAnalysis.globalImpactSummary,
                instrumentKey = currAnalysis.instrumentKey ?: instrumentKey,
                lastWsTickTimestampMs = tick.timestampEpochMs,
                lastRestSnapshotTimestampMs = currAnalysis.lastRestSnapshotTimestampMs,
                lastHistoricalCandleTimestampMs = currAnalysis.lastHistoricalCandleTimestampMs,
                historicalApiStatus = currAnalysis.chartDiagnostics?.historicalApiStatus ?: "NOT_FETCHED",
                historicalCandleCount = currAnalysis.chartDiagnostics?.historicalCandleCount ?: updatedBars.size,
                wsSubscriptionStatus = wsSubscriptionStatus,
                candleAggregationStatus = candleAggregationStatus,
                missingCandleCount = currAnalysis.chartDiagnostics?.missingCandleCount ?: 0,
                trend15mDirection = trend15mDirection,
                isLastCandleConfirmedClosed = isLastCandleConfirmedClosed,
                pcr = pcr,
                isOiBullishOrBearish = isOiBullishOrBearish
            ).copy(aiNarrativeExplanation = currAnalysis.aiNarrativeExplanation)
        }

        internal fun syncActiveStockAnalysisStatus(
            analysisState: AsyncPanelState<StockDeepAnalysis>,
            connState: UpstoxConnectionState,
            nowMs: Long
        ): AsyncPanelState<StockDeepAnalysis> {
            val loaded = (analysisState as? AsyncPanelState.Success)?.data ?: return analysisState
            val isIndian = MarketSessionEngine.isIndianSymbol(loaded.symbol)
            val isExchangeOpen = if (isIndian) {
                MarketSessionEngine.evaluateSession(nowMs).isIndianExchangeOpen
            } else {
                MarketSessionEngine.isUsExchangeOpen(nowMs)
            }
            val isSwingTimeframe = loaded.timeframe in listOf(
                ChartTimeframe.H1, ChartTimeframe.H4, ChartTimeframe.D1, ChartTimeframe.W1, ChartTimeframe.MO1
            )
            var safeStatus = when {
                loaded.source.equals("UPSTOX REST", ignoreCase = true) -> {
                    UpstoxMarketQuoteClient.classifyRestSnapshotStatus(
                        snapshotTsMs = loaded.lastRestSnapshotTimestampMs ?: loaded.dataTimestampEpochMs,
                        nowMs = nowMs,
                        isExchangeOpen = isExchangeOpen
                    )
                }
                loaded.source.startsWith("UPSTOX", ignoreCase = true) -> {
                    if (loaded.dataStatus == DataStatus.HISTORICAL || loaded.dataStatus == DataStatus.EOD) {
                        loaded.dataStatus
                    } else {
                        computePerInstrumentDataStatus(loaded.symbol, loaded.dataTimestampEpochMs, connState, nowMs)
                    }
                }
                else -> {
                    MarketSessionEngine.sanitizeStatusForSymbol(loaded.symbol, loaded.dataStatus, nowMs)
                }
            }
            var validation = if (isSwingTimeframe) {
                MarketSessionEngine.validateSwingData(safeStatus, loaded.dataTimestampEpochMs, nowMs)
            } else {
                MarketSessionEngine.validateIntradayData(safeStatus, loaded.dataTimestampEpochMs, nowMs)
            }
            if (safeStatus == DataStatus.LIVE && !validation.isValid &&
                validation.failure == MarketSessionEngine.DataFreshnessFailure.STALE
            ) {
                safeStatus = DataStatus.DELAYED
                validation = if (isSwingTimeframe) {
                    MarketSessionEngine.validateSwingData(safeStatus, loaded.dataTimestampEpochMs, nowMs)
                } else {
                    MarketSessionEngine.validateIntradayData(safeStatus, loaded.dataTimestampEpochMs, nowMs)
                }
            }

            val needsSuppression = !validation.isValid && (
                loaded.recommendation != StockRecommendation.WAIT ||
                    loaded.entryZoneLow != null ||
                    loaded.entryZoneHigh != null ||
                    loaded.stopLoss != null ||
                    loaded.target1 != null ||
                    loaded.target2 != null ||
                    (loaded.tradeQualityScore?.totalScore ?: 0) != 0 ||
                    loaded.tradeQualityScore?.isDataFresh == true
                )
            val needsEodSwingLabel = validation.isValid &&
                validation.isEodSwing &&
                !loaded.suggestedHoldingPeriod.startsWith("EOD/SWING")

            if (loaded.dataStatus == safeStatus && !needsSuppression && !needsEodSwingLabel) {
                return analysisState
            }

            if (needsSuppression) {
                val blockReason = validation.failureReasonEn ?: safeStatus.labelEn
                val scopeLabel = if (isSwingTimeframe) "Swing/Positional" else "Intraday"
                val requirementNote = if (isSwingTimeframe) {
                    "requires verified LIVE or EOD close (≤96h)"
                } else {
                    "requires fresh WS LIVE feed (≤15 min)"
                }
                val suppressionMsg = "$scopeLabel signal suppressed ($blockReason): $requirementNote."
                val blockedConflict = "$scopeLabel signal blocked ($blockReason): $requirementNote."
                val updatedConflicts = if (loaded.conflictingSignals.contains(blockedConflict)) {
                    loaded.conflictingSignals
                } else {
                    listOf(blockedConflict) + loaded.conflictingSignals
                }
                val isEquity = StockDeepAnalysisEngine.isEquitySymbol(loaded.symbol)
                val suppressedTqs = TradeQualityScoreEngine.calculateTradeQualityScore(
                    isCeDirection = loaded.recommendation != StockRecommendation.SELL_BEARISH,
                    primaryTrend15m = TimeframeTrend.SIDEWAYS,
                    isEmaAligned = false,
                    isVwapAligned = false,
                    pcr = null,
                    isOiBullishOrBearish = false,
                    isVolumeAvailable = loaded.volume > 0L,
                    isVolumeAboveAvg = false,
                    isAtSupportOrResistance = false,
                    isConfirmedClose = false,
                    isDataFresh = false,
                    dataStatus = safeStatus,
                    isEquity = isEquity
                )
                return AsyncPanelState.Success(
                    loaded.copy(
                        dataStatus = safeStatus,
                        recommendation = StockRecommendation.WAIT,
                        entryZoneLow = null,
                        entryZoneHigh = null,
                        stopLoss = null,
                        target1 = null,
                        target2 = null,
                        riskRewardRatio = "—",
                        reasons = listOf(
                            "Signal suppressed ($blockReason) — waiting for verified feed before acting on BUY/SELL levels.",
                            "WAIT until $requirementNote before acting on BUY/SELL levels."
                        ),
                        conflictingSignals = updatedConflicts,
                        setupExplanation = "$scopeLabel BUY/SELL blocked ($blockReason) on ${loaded.timeframe.label} timeframe. $requirementNote.",
                        suppressionReason = suppressionMsg,
                        tradeQualityScore = suppressedTqs,
                        signalTimestampEpochMs = nowMs,
                        chartDiagnostics = loaded.chartDiagnostics?.copy(
                            dataSourceStatus = safeStatus,
                            signalSuppressionReason = suppressionMsg
                        )
                    )
                )
            }

            return AsyncPanelState.Success(
                loaded.copy(
                    dataStatus = safeStatus,
                    suggestedHoldingPeriod = if (needsEodSwingLabel) {
                        "EOD/SWING • ${loaded.timeframe.holdingPeriodEn}"
                    } else {
                        loaded.suggestedHoldingPeriod
                    },
                    chartDiagnostics = loaded.chartDiagnostics?.copy(dataSourceStatus = safeStatus)
                )
            )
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

        internal fun inferStockAppSymbolFromKey(instrumentKey: String, tradingSymbol: String): String {
            val mappedIndex = UpstoxInstrumentMapping.toAppSymbol(instrumentKey)
            if (mappedIndex != null) return mappedIndex
            val bare = tradingSymbol.trim().ifEmpty { instrumentKey.substringAfter('|', instrumentKey).trim() }
                .uppercase(Locale.US)
            return when {
                instrumentKey.startsWith("BSE_EQ|", ignoreCase = true) -> "$bare.BO"
                instrumentKey.startsWith("NSE_EQ|", ignoreCase = true) -> "$bare.NS"
                else -> bare
            }
        }

        internal fun mergeUpstoxRestQuotesIntoStocks(
            existingStocks: Map<String, StockQuote>,
            restQuotes: Map<String, UpstoxRestQuote>,
            keyToAppSymbol: Map<String, String> = emptyMap(),
            keyDisplayName: Map<String, String> = emptyMap(),
            isExchangeOpen: Boolean,
            nowMs: Long,
            staleThresholdMs: Long = UpstoxMarketQuoteClient.DEFAULT_REST_STALE_THRESHOLD_MS
        ): Map<String, StockQuote> {
            if (restQuotes.isEmpty()) return existingStocks
            val mutable = existingStocks.toMutableMap()
            restQuotes.forEach { (key, rq) ->
                if (!rq.lastPrice.isFinite() || rq.lastPrice <= 0.0) return@forEach
                val appSym = keyToAppSymbol[key] ?: inferStockAppSymbolFromKey(key, rq.tradingSymbol)
                if (appSym.startsWith("^")) return@forEach
                val incomingTs = rq.feedTimestampMs.takeIf { it > 0L } ?: rq.fetchedAtMs
                val existing = mutable[appSym]
                if (existing != null) {
                    val isExistingWsLive = existing.source.equals("UPSTOX V3", ignoreCase = true) &&
                        existing.dataStatus == DataStatus.LIVE
                    if (isExistingWsLive) return@forEach
                    if (existing.source.equals("UPSTOX V3", ignoreCase = true) && existing.lastUpdatedEpochMs >= incomingTs) {
                        return@forEach
                    }
                    if (existing.dataStatus != DataStatus.UNAVAILABLE && existing.lastUpdatedEpochMs > incomingTs) {
                        return@forEach
                    }
                }
                val restStatus = UpstoxMarketQuoteClient.classifyRestSnapshotStatus(
                    snapshotTsMs = incomingTs,
                    nowMs = nowMs,
                    isExchangeOpen = isExchangeOpen,
                    staleThresholdMs = staleThresholdMs
                )
                val meta = NseUniverseRegistry.bySymbol[appSym]
                val shortSym = meta?.shortSymbol ?: rq.tradingSymbol.ifBlank { appSym.removeSuffix(".NS").removeSuffix(".BO") }
                mutable[appSym] = if (existing != null) {
                    existing.copy(
                        price = rq.lastPrice,
                        previousClose = rq.previousClose,
                        change = rq.netChange,
                        changePercent = rq.changePercent,
                        volume = rq.volume,
                        dayHigh = rq.highPrice,
                        dayLow = rq.lowPrice,
                        openPrice = rq.openPrice,
                        dataStatus = restStatus,
                        source = "UPSTOX REST",
                        lastUpdatedEpochMs = incomingTs
                    )
                } else {
                    StockQuote(
                        symbol = appSym,
                        shortSymbol = shortSym,
                        name = meta?.name ?: keyDisplayName[key] ?: shortSym,
                        primarySector = meta?.primarySector ?: NseSector.NIFTY_FIN_SERVICE,
                        sectors = meta?.sectors ?: setOf(NseSector.NIFTY_FIN_SERVICE),
                        price = rq.lastPrice,
                        previousClose = rq.previousClose,
                        change = rq.netChange,
                        changePercent = rq.changePercent,
                        volume = rq.volume,
                        dayHigh = rq.highPrice,
                        dayLow = rq.lowPrice,
                        technicals = StockTechnicals(null, null, null, null, null, null, null, null),
                        dataStatus = restStatus,
                        source = "UPSTOX REST",
                        lastUpdatedEpochMs = incomingTs,
                        openPrice = rq.openPrice
                    )
                }
            }
            return mutable
        }

        internal fun mergeUpstoxRestQuotesIntoIndices(
            existingIndices: Map<String, IndexQuote>,
            restQuotes: Map<String, UpstoxRestQuote>,
            keyToAppSymbol: Map<String, String> = emptyMap(),
            isExchangeOpen: Boolean,
            nowMs: Long,
            staleThresholdMs: Long = UpstoxMarketQuoteClient.DEFAULT_REST_STALE_THRESHOLD_MS
        ): Map<String, IndexQuote> {
            if (restQuotes.isEmpty()) return existingIndices
            val mutable = existingIndices.toMutableMap()
            restQuotes.forEach { (key, rq) ->
                if (!rq.lastPrice.isFinite() || rq.lastPrice <= 0.0) return@forEach
                val appSym = keyToAppSymbol[key] ?: UpstoxInstrumentMapping.toAppSymbol(key) ?: return@forEach
                val incomingTs = rq.feedTimestampMs.takeIf { it > 0L } ?: rq.fetchedAtMs
                val existing = mutable[appSym]
                if (existing != null) {
                    val isExistingWsLive = existing.source.equals("UPSTOX V3", ignoreCase = true) &&
                        existing.dataStatus == DataStatus.LIVE
                    if (isExistingWsLive) return@forEach
                    if (existing.source.equals("UPSTOX V3", ignoreCase = true) && existing.lastUpdatedEpochMs >= incomingTs) {
                        return@forEach
                    }
                    if (existing.dataStatus != DataStatus.UNAVAILABLE && existing.lastUpdatedEpochMs > incomingTs) {
                        return@forEach
                    }
                }
                val restStatus = UpstoxMarketQuoteClient.classifyRestSnapshotStatus(
                    snapshotTsMs = incomingTs,
                    nowMs = nowMs,
                    isExchangeOpen = isExchangeOpen,
                    staleThresholdMs = staleThresholdMs
                )
                val (nameEn, nameHi) = when (appSym) {
                    UpstoxInstrumentMapping.APP_SYMBOL_NIFTY_50 -> "Nifty 50" to "निफ्टी 50"
                    UpstoxInstrumentMapping.APP_SYMBOL_NIFTY_BANK -> "Bank Nifty" to "बैंक निफ्टी"
                    UpstoxInstrumentMapping.APP_SYMBOL_SENSEX -> "Sensex" to "सेंसेक्स"
                    UpstoxInstrumentMapping.APP_SYMBOL_FINNIFTY -> "FinNifty" to "फिननिफ्टी"
                    UpstoxInstrumentMapping.APP_SYMBOL_MIDCPNIFTY -> "Midcap Nifty" to "मिडकैप निफ्टी"
                    UpstoxInstrumentMapping.APP_SYMBOL_INDIA_VIX -> "India VIX" to "इंडिया VIX"
                    else -> rq.tradingSymbol to rq.tradingSymbol
                }
                mutable[appSym] = IndexQuote(
                    symbol = appSym,
                    nameEn = existing?.nameEn ?: nameEn,
                    nameHi = existing?.nameHi ?: nameHi,
                    price = rq.lastPrice,
                    change = rq.netChange,
                    changePercent = rq.changePercent,
                    previousClose = rq.previousClose,
                    dayHigh = rq.highPrice,
                    dayLow = rq.lowPrice,
                    dataStatus = restStatus,
                    source = "UPSTOX REST",
                    lastUpdatedEpochMs = incomingTs
                )
            }
            return mutable
        }

        internal fun overlayUpstoxTicksIntoStocks(
            stocks: Map<String, StockQuote>,
            ticks: Map<String, UpstoxTick>,
            keyToAppSymbol: Map<String, String>,
            keyDisplayName: Map<String, String>,
            connState: UpstoxConnectionState,
            nowMs: Long
        ): Map<String, StockQuote> {
            if (ticks.isEmpty()) return stocks
            val mutable = stocks.toMutableMap()
            ticks.forEach { (key, tick) ->
                if (!tick.ltp.isFinite() || tick.ltp <= 0.0) return@forEach
                val appSym = keyToAppSymbol[key] ?: UpstoxInstrumentMapping.toAppSymbol(key) ?: return@forEach
                if (appSym.startsWith("^")) return@forEach
                val existing = mutable[appSym]
                val shouldOverlay = existing == null ||
                    !existing.source.equals("UPSTOX V3", ignoreCase = true) ||
                    tick.timestampEpochMs >= existing.lastUpdatedEpochMs
                if (!shouldOverlay) return@forEach
                val perStatus = computePerInstrumentDataStatus(appSym, tick.timestampEpochMs, connState, nowMs)
                val prevClose = existing?.previousClose?.takeIf { it > 0.0 }
                    ?: tick.closePrice?.takeIf { it > 0.0 }
                    ?: tick.ltp
                val chg = tick.ltp - prevClose
                val chgPct = if (prevClose > 0.0) (chg / prevClose) * 100.0 else 0.0
                mutable[appSym] = if (existing != null) {
                    existing.copy(
                        price = tick.ltp,
                        previousClose = prevClose,
                        change = chg,
                        changePercent = chgPct,
                        volume = tick.volume.coerceAtLeast(existing.volume),
                        dayHigh = if (existing.dayHigh > 0.0) maxOf(existing.dayHigh, tick.ltp) else tick.ltp,
                        dayLow = if (existing.dayLow > 0.0) minOf(existing.dayLow, tick.ltp) else tick.ltp,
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
                        name = meta?.name ?: keyDisplayName[key] ?: shortSym,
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
            }
            return mutable
        }

        internal const val DERIVATIVES_FRESHNESS_MS = 120_000L

        internal fun normalizeDerivIndexName(name: String): String {
            return when (name.trim().uppercase(Locale.US).replace(" ", "")) {
                "NIFTY", "NIFTY50", "^NSEI" -> "NIFTY 50"
                "BANKNIFTY", "NIFTYBANK", "^NSEBANK" -> "BANK NIFTY"
                "FINNIFTY", "NIFTYFINSERVICE", "^CNXFIN" -> "FINNIFTY"
                else -> name.trim().uppercase(Locale.US)
            }
        }

        internal fun sanitizeDerivativesSnapshot(
            snapshot: DerivativesChainSnapshot?,
            expectedIndexName: String,
            nowEpochMs: Long,
            maxFreshnessMs: Long = DERIVATIVES_FRESHNESS_MS
        ): DerivativesChainSnapshot? {
            if (snapshot == null) return null
            if (normalizeDerivIndexName(snapshot.indexName) != normalizeDerivIndexName(expectedIndexName)) {
                return null
            }

            fun clearedCopy(status: DataStatus, note: String): DerivativesChainSnapshot = snapshot.copy(
                futuresOi = null,
                futuresOiChangePct = null,
                pcr = null,
                maxPainStrike = null,
                highestCallOiStrike = null,
                highestPutOiStrike = null,
                callWritingChange = null,
                putWritingChange = null,
                dataStatus = status,
                strikeRows = emptyList(),
                unusualOiAlerts = emptyList(),
                statusNote = note
            )

            if (snapshot.dataStatus == DataStatus.UNAVAILABLE) {
                return clearedCopy(DataStatus.UNAVAILABLE, snapshot.statusNote)
            }

            val ts = snapshot.lastUpdatedEpochMs
            if (ts <= 0L || ts > nowEpochMs + ClockSkew.MAX_FUTURE_SKEW_MS) {
                return clearedCopy(
                    DataStatus.UNAVAILABLE,
                    "Option chain timestamp missing or invalid — marked UNAVAILABLE for safety."
                ).copy(lastUpdatedEpochMs = 0L)
            }

            val effectiveMaxAgeMs = maxFreshnessMs.coerceAtMost(MarketSessionEngine.SIGNAL_MAX_STALENESS_MS)
            val ageMs = (nowEpochMs - ts).coerceAtLeast(0L)
            if (snapshot.dataStatus == DataStatus.STALE || ageMs > effectiveMaxAgeMs) {
                return clearedCopy(
                    DataStatus.STALE,
                    if (snapshot.dataStatus == DataStatus.STALE) {
                        snapshot.statusNote
                    } else {
                        "Upstox Option Chain snapshot exceeded ${effectiveMaxAgeMs / 1000}s (${ageMs / 1000}s old) — marked STALE."
                    }
                )
            }

            val marketOpen = MarketSessionEngine.evaluateSession(nowEpochMs).isIndianExchangeOpen
            val isRestSource = snapshot.source.contains("REST", ignoreCase = true) ||
                snapshot.source.contains("Option Chain", ignoreCase = true)

            val candidateStatus = when {
                !marketOpen -> DataStatus.EOD
                snapshot.dataStatus == DataStatus.LIVE && isRestSource -> DataStatus.REST_SNAPSHOT
                else -> snapshot.dataStatus
            }

            val validation = MarketSessionEngine.validateIntradayData(
                dataStatus = candidateStatus,
                dataTimestampEpochMs = ts,
                nowEpochMs = nowEpochMs,
                maxAgeMs = effectiveMaxAgeMs
            )
            if (!validation.isValid) {
                return clearedCopy(
                    candidateStatus,
                    validation.failureReasonEn?.let { "$it — cleared non-LIVE derivatives for safety." }
                        ?: snapshot.statusNote
                )
            }

            return snapshot.copy(dataStatus = DataStatus.LIVE)
        }

        internal fun resolveEffectiveDerivativesSnapshot(
            indexName: String,
            incomingUpstox: DerivativesChainSnapshot?,
            existingSnapshot: DerivativesChainSnapshot?,
            fallbackStub: DerivativesChainSnapshot?,
            nowEpochMs: Long,
            maxFreshnessMs: Long = DERIVATIVES_FRESHNESS_MS
        ): DerivativesChainSnapshot? {
            val effectiveMaxAgeMs = maxFreshnessMs.coerceAtMost(MarketSessionEngine.SIGNAL_MAX_STALENESS_MS)
            val cleanIncoming = sanitizeDerivativesSnapshot(
                snapshot = incomingUpstox,
                expectedIndexName = indexName,
                nowEpochMs = nowEpochMs,
                maxFreshnessMs = effectiveMaxAgeMs
            )
            if (cleanIncoming != null &&
                MarketSessionEngine.validateIntradayData(
                    dataStatus = cleanIncoming.dataStatus,
                    dataTimestampEpochMs = cleanIncoming.lastUpdatedEpochMs,
                    nowEpochMs = nowEpochMs,
                    maxAgeMs = effectiveMaxAgeMs
                ).isValid
            ) {
                return cleanIncoming
            }

            val cleanExisting = sanitizeDerivativesSnapshot(
                snapshot = existingSnapshot,
                expectedIndexName = indexName,
                nowEpochMs = nowEpochMs,
                maxFreshnessMs = effectiveMaxAgeMs
            )
            if (cleanExisting != null &&
                MarketSessionEngine.validateIntradayData(
                    dataStatus = cleanExisting.dataStatus,
                    dataTimestampEpochMs = cleanExisting.lastUpdatedEpochMs,
                    nowEpochMs = nowEpochMs,
                    maxAgeMs = effectiveMaxAgeMs
                ).isValid
            ) {
                return cleanExisting
            }

            if (cleanIncoming != null) return cleanIncoming
            if (cleanExisting != null && cleanExisting.dataStatus != DataStatus.UNAVAILABLE) return cleanExisting
            return sanitizeDerivativesSnapshot(
                snapshot = fallbackStub,
                expectedIndexName = indexName,
                nowEpochMs = nowEpochMs,
                maxFreshnessMs = effectiveMaxAgeMs
            )
        }

        internal fun computeOptionsSummaryForDerivatives(
            niftyDerivatives: DerivativesChainSnapshot?,
            bankNiftyDerivatives: DerivativesChainSnapshot?,
            finniftyDerivatives: DerivativesChainSnapshot?,
            indices: Map<String, IndexQuote>,
            stockQuotes: Map<String, StockQuote>,
            nowEpochMs: Long
        ): OptionsAnalysisSummary? {
            val activeDeriv = listOfNotNull(niftyDerivatives, bankNiftyDerivatives, finniftyDerivatives)
                .firstOrNull { deriv ->
                    deriv.strikeRows.isNotEmpty() &&
                        MarketSessionEngine.validateIntradayData(
                            dataStatus = deriv.dataStatus,
                            dataTimestampEpochMs = deriv.lastUpdatedEpochMs,
                            nowEpochMs = nowEpochMs
                        ).isValid
                } ?: return null
            val sym = when {
                activeDeriv.indexName.contains("BANK", ignoreCase = true) -> "^NSEBANK"
                activeDeriv.indexName.contains("FIN", ignoreCase = true) -> "^CNXFIN"
                else -> "^NSEI"
            }
            val spot = activeDeriv.underlyingPrice?.takeIf { it > 0.0 }
                ?: indices[sym]?.price?.takeIf { it > 0.0 }
                ?: return null
            val quote = stockQuotes[sym]
            return AdvancedOptionsIntelligenceEngine.analyzeOptionsIntelligence(
                symbol = activeDeriv.indexName,
                spotPrice = spot,
                rows = activeDeriv.strikeRows,
                technicals = quote?.technicals,
                expiryDateStr = activeDeriv.expiryDate,
                dataStatus = activeDeriv.dataStatus,
                dataTimestampEpochMs = activeDeriv.lastUpdatedEpochMs,
                nowEpochMs = nowEpochMs
            )
        }
    }

    private data class UpstoxRestStageOutcome(
        val mergedIndices: Map<String, IndexQuote>,
        val mergedStocks: Map<String, StockQuote>,
        val fetchedKeys: Set<String>,
        val restResult: UpstoxBatchQuoteFetchResult?
    )

    private suspend fun resolveSymbolKeyMap(appSymbols: Collection<String>): Map<String, String> {
        val result = LinkedHashMap<String, String>(appSymbols.size)
        val unresolved = mutableListOf<String>()
        for (sym in appSymbols) {
            val cleaned = sym.trim()
            if (cleaned.isEmpty()) continue
            val directIdx = UpstoxInstrumentMapping.toUpstoxKey(cleaned)
            if (directIdx != null) {
                upstoxKeyToAppSymbol[directIdx] = UpstoxInstrumentMapping.toAppSymbol(directIdx) ?: cleaned
                appSymbolToUpstoxKey[cleaned] = directIdx
                result[cleaned] = directIdx
                continue
            }
            val cached = appSymbolToUpstoxKey[cleaned]
            if (cached != null) {
                result[cleaned] = cached
            } else if (MarketSessionEngine.isIndianSymbol(cleaned)) {
                unresolved.add(cleaned)
            }
        }
        if (unresolved.isNotEmpty() && upstoxInstrumentManager != null) {
            val resolvedMap = upstoxInstrumentManager.resolveBatchForAppSymbols(unresolved)
            resolvedMap.forEach { (appSym, entity) ->
                val officialKey = entity.instrumentKey
                if (UpstoxSubscriptionManager.isValidUpstoxInstrumentKey(officialKey)) {
                    val canonical = UpstoxInstrumentMapping.toAppSymbol(officialKey) ?: when (entity.segment) {
                        UpstoxInstrumentMasterParser.SEGMENT_NSE_EQ -> "${entity.tradingSymbol}.NS"
                        UpstoxInstrumentMasterParser.SEGMENT_BSE_EQ -> "${entity.tradingSymbol}.BO"
                        else -> appSym
                    }
                    upstoxKeyToAppSymbol[officialKey] = canonical
                    appSymbolToUpstoxKey[appSym] = officialKey
                    appSymbolToUpstoxKey[canonical] = officialKey
                    upstoxKeyDisplayName[officialKey] = entity.name
                    result[appSym] = officialKey
                }
            }
        }
        return result
    }

    private suspend fun fetchUpstoxCoreStageSnapshots(
        baseIndices: Map<String, IndexQuote>,
        baseStocks: Map<String, StockQuote>
    ): UpstoxRestStageOutcome {
        if (!upstoxTokenStorage.isTokenConfigured()) {
            _uiState.update {
                it.copy(
                    upstoxRestBatchSummary = "Token not configured",
                    upstoxRestLastError = null
                )
            }
            return UpstoxRestStageOutcome(baseIndices, baseStocks, emptySet(), null)
        }
        val coreSymbols = buildList {
            add(UpstoxInstrumentMapping.APP_SYMBOL_NIFTY_50)
            add(UpstoxInstrumentMapping.APP_SYMBOL_NIFTY_BANK)
            add(UpstoxInstrumentMapping.APP_SYMBOL_SENSEX)
            add(UpstoxInstrumentMapping.APP_SYMBOL_FINNIFTY)
            add(UpstoxInstrumentMapping.APP_SYMBOL_MIDCPNIFTY)
            add(UpstoxInstrumentMapping.APP_SYMBOL_INDIA_VIX)
            addAll(NseUniverseRegistry.allStocks.map { it.symbol })
            categorizedWatchlist.value.map { it.symbol }
                .filter { MarketSessionEngine.isIndianSymbol(it) }
                .forEach { add(it) }
            liveMonitoredTrades.value.filter { it.isActive && MarketSessionEngine.isIndianSymbol(it.symbol) }
                .forEach { add(it.symbol) }
        }.distinct()

        val keyBySym = resolveSymbolKeyMap(coreSymbols)
        val keys = keyBySym.values.distinct()
        if (keys.isEmpty()) {
            return UpstoxRestStageOutcome(baseIndices, baseStocks, emptySet(), null)
        }

        val nowMs = System.currentTimeMillis()
        val isOpen = MarketSessionEngine.evaluateSession(nowMs).isIndianExchangeOpen
        val restRes = upstoxQuoteClient.fetchFullQuotes(keys)

        val mergedIdx = mergeUpstoxRestQuotesIntoIndices(
            existingIndices = baseIndices,
            restQuotes = restRes.quotesByKey,
            keyToAppSymbol = upstoxKeyToAppSymbol,
            isExchangeOpen = isOpen,
            nowMs = nowMs
        )
        val mergedStk = mergeUpstoxRestQuotesIntoStocks(
            existingStocks = baseStocks,
            restQuotes = restRes.quotesByKey,
            keyToAppSymbol = upstoxKeyToAppSymbol,
            keyDisplayName = upstoxKeyDisplayName,
            isExchangeOpen = isOpen,
            nowMs = nowMs
        )

        _uiState.update {
            it.copy(
                upstoxRestLastSyncMs = if (restRes.quotesByKey.isNotEmpty()) restRes.fetchedAtMs else it.upstoxRestLastSyncMs,
                upstoxRestQuoteCount = mergedStk.size,
                upstoxRestBatchSummary = upstoxQuoteClient.getLastBatchSummary(),
                upstoxRestLastError = restRes.errorMessage
            )
        }
        return UpstoxRestStageOutcome(
            mergedIndices = mergedIdx,
            mergedStocks = mergedStk,
            fetchedKeys = keys.toSet(),
            restResult = restRes
        )
    }

    private suspend fun fetchUpstoxExtendedRegistryStocks(
        existingStocks: Map<String, StockQuote>,
        alreadyFetchedKeys: Set<String>
    ): Map<String, StockQuote> {
        if (!upstoxTokenStorage.isTokenConfigured() || upstoxInstrumentManager == null) {
            return existingStocks
        }
        val nseEqMap = upstoxInstrumentManager.getNseEquityKeyMap(limit = 1500)
        if (nseEqMap.isEmpty()) return existingStocks

        val remainingKeys = mutableListOf<String>()
        nseEqMap.forEach { (appSym, entity) ->
            val key = entity.instrumentKey
            upstoxKeyToAppSymbol[key] = appSym
            appSymbolToUpstoxKey[appSym] = key
            upstoxKeyDisplayName[key] = entity.name
            if (!alreadyFetchedKeys.contains(key)) {
                remainingKeys.add(key)
            }
        }
        if (remainingKeys.isEmpty()) return existingStocks

        val restRes = upstoxQuoteClient.fetchFullQuotes(remainingKeys)
        val nowMs = System.currentTimeMillis()
        val isOpen = MarketSessionEngine.evaluateSession(nowMs).isIndianExchangeOpen
        val merged = mergeUpstoxRestQuotesIntoStocks(
            existingStocks = existingStocks,
            restQuotes = restRes.quotesByKey,
            keyToAppSymbol = upstoxKeyToAppSymbol,
            keyDisplayName = upstoxKeyDisplayName,
            isExchangeOpen = isOpen,
            nowMs = nowMs
        )
        _uiState.update {
            it.copy(
                upstoxRestLastSyncMs = if (restRes.quotesByKey.isNotEmpty()) restRes.fetchedAtMs else it.upstoxRestLastSyncMs,
                upstoxRestQuoteCount = merged.size,
                upstoxRestBatchSummary = upstoxQuoteClient.getLastBatchSummary(),
                upstoxRestLastError = restRes.errorMessage ?: it.upstoxRestLastError
            )
        }
        return merged
    }

    private fun mergeProviderStocksWithUpstox(
        providerStocks: Map<String, StockQuote>,
        existingStocks: Map<String, StockQuote>
    ): Map<String, StockQuote> {
        if (providerStocks.isEmpty()) return existingStocks
        if (existingStocks.isEmpty()) return providerStocks
        val mutable = providerStocks.toMutableMap()
        existingStocks.forEach { (sym, existing) ->
            val incoming = mutable[sym]
            if (incoming == null || existing.source.startsWith("UPSTOX", ignoreCase = true) ||
                existing.lastUpdatedEpochMs > incoming.lastUpdatedEpochMs
            ) {
                mutable[sym] = existing
            }
        }
        return mutable
    }

    private fun mergeIndexMapsPreferUpstox(
        base: Map<String, IndexQuote>,
        preferred: Map<String, IndexQuote>
    ): Map<String, IndexQuote> {
        if (preferred.isEmpty()) return base
        val mutable = base.toMutableMap()
        preferred.forEach { (sym, pref) ->
            val cur = mutable[sym]
            if (cur == null || pref.source.startsWith("UPSTOX", ignoreCase = true) ||
                pref.lastUpdatedEpochMs > cur.lastUpdatedEpochMs
            ) {
                mutable[sym] = pref
            }
        }
        return mutable
    }

    fun generateDiagnosticReport(): String {
        val st = _uiState.value
        val subDiag = st.upstoxSubscriptionDiagnostics
        val now = System.currentTimeMillis()
        return buildString {
            appendLine("=== GLOBALMARKET IQ UPSTOX V3 DIAGNOSTIC REPORT ===")
            appendLine("Generated At: ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(now))} IST")
            appendLine("Connection State: ${st.upstoxConnectionState}")
            appendLine("Token Configured: ${st.upstoxTokenConfigured}${if (st.upstoxTokenClearFailed) " (CLEAR FAILED — RETRY)" else ""}")
            appendLine("Last Tick Timestamp: ${if (st.upstoxLastTickMs > 0L) SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(Date(st.upstoxLastTickMs)) else "None"}")
            appendLine("Tick Age: ${st.upstoxTickAgeSeconds?.let { "${it}s" } ?: "N/A"}")
            appendLine("Decoded Tick Count: ${st.upstoxDecodedTickCount}")
            appendLine("Reconnect Attempts: ${st.upstoxReconnectAttempts}")
            appendLine("Last Error: ${st.upstoxLastError ?: "None"}")
            appendLine("NIFTY 50 LTP: ${st.upstoxNiftyLtp ?: st.indices["^NSEI"]?.price ?: "Unavailable"}")
            appendLine("BANK NIFTY LTP: ${st.upstoxBankNiftyLtp ?: st.indices["^NSEBANK"]?.price ?: "Unavailable"}")
            val sx = st.indices["^BSESN"]
            appendLine("SENSEX LTP: ${st.upstoxSensexLtp ?: sx?.price ?: "Unavailable"} (${sx?.dataStatus ?: DataStatus.UNAVAILABLE}, TickAge: ${st.upstoxSensexTickAgeSeconds?.let { "${it}s" } ?: "N/A"})")
            appendLine("Active Subscriptions: ${subDiag.activeTotalCount}/${subDiag.maxTotalLimit} (FULL: ${subDiag.activeFullCount}/${subDiag.maxFullLimit}, LTPC: ${subDiag.activeLtpcCount}/${subDiag.maxLtpcLimit})")
            appendLine("WebSocket Connections Used: 1 / ${subDiag.maxConnectionsStandard} (Standard Max)")
            appendLine("Last Subscription Diff: ${subDiag.lastDiffSummary}")
            appendLine("Upstox REST Quotes Synced: ${st.upstoxRestQuoteCount} (${st.upstoxRestBatchSummary})")
            appendLine("Upstox REST Last Error: ${st.upstoxRestLastError ?: "None"}")
            appendLine("NIFTY 3m Candles: ${st.upstoxNifty3mStatus} (${st.upstoxNifty3mClosedCount} completed, ${st.upstoxNifty3mIncompleteCount} incomplete)")
            appendLine("NIFTY 15m Candles: ${st.upstoxNifty15mStatus} (${st.upstoxNifty15mClosedCount} completed, ${st.upstoxNifty15mIncompleteCount} incomplete)")
            appendLine("SENSEX 3m Candles: ${st.upstoxSensex3mStatus} (${st.upstoxSensex3mClosedCount} completed, ${st.upstoxSensex3mIncompleteCount} incomplete)")
            appendLine("SENSEX 15m Candles: ${st.upstoxSensex15mStatus} (${st.upstoxSensex15mClosedCount} completed, ${st.upstoxSensex15mIncompleteCount} incomplete)")
            appendLine("Candle Origin: ${st.upstoxCandleOriginLabel}")
            appendLine("Signal Action: ${st.niftySignalResult?.action?.labelEn ?: "WAIT"}")
            appendLine("Trade Quality Score: ${st.niftySignalResult?.tradeQualityScore?.totalScore ?: "N/A"}/100")
            st.activeChartDiagnostics?.let { cd ->
                appendLine("--- Active Stock Chart Diagnostics ---")
                appendLine("Chart Instrument Key: ${cd.instrumentKey ?: "Unmapped"}")
                appendLine("Historical API Status: ${cd.historicalApiStatus} (${cd.historicalCandleCount} candles)")
                appendLine("WS Subscription Status: ${cd.wsSubscriptionStatus}")
                appendLine("Candle Aggregation: ${cd.candleAggregationStatus} (Missing intervals: ${cd.missingCandleCount})")
                appendLine("Indicator Readiness: ${cd.indicatorReadiness}")
                appendLine("Signal Suppression: ${cd.signalSuppressionReason ?: "None"}")
            }
            listOfNotNull(st.niftyOptionsIntelligence, st.bankNiftyOptionsIntelligence, st.sensexOptionsIntelligence).forEach { opt ->
                appendLine("--- ${opt.indexName} Options Intelligence (Phase 6.0) ---")
                appendLine("Expiry: ${opt.expiryDate.ifBlank { "Unavailable" }} | API: ${opt.diagnostics.apiStatus} | Strikes: ${opt.diagnostics.strikeCount}")
                appendLine("PCR: ${opt.pcr ?: "N/A"} | Max Pain: ${opt.maxPainStrike ?: "N/A"} | Greeks: ${if (opt.diagnostics.exchangeGreeksAvailable) "Exchange" else "Unavailable"}")
                appendLine("Direction: ${opt.marketDirection.labelEn} | Setup: ${opt.setupAction.labelEn} | Score: ${opt.tradeQualityScore.totalScore}/100")
                appendLine("Suppression: ${opt.blockingReasons.firstOrNull() ?: "None"}")
            }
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

    private fun safeLogW(message: String, tr: Throwable? = null) {
        try {
            if (tr != null) Log.w(TAG, message, tr) else Log.w(TAG, message)
        } catch (_: RuntimeException) {
            // Ignored in JVM unit tests where android.util.Log is not mocked
        }
    }

    private fun safeLogE(message: String, tr: Throwable? = null) {
        try {
            if (tr != null) Log.e(TAG, message, tr) else Log.e(TAG, message)
        } catch (_: RuntimeException) {
            // Ignored in JVM unit tests where android.util.Log is not mocked
        }
    }
}
