package com.example.domain.model

// =========================================================================
// 1. AUTOMATIC INDIAN MARKET SESSION DETECTION (IST + Official NSE Holidays)
// =========================================================================

enum class MarketSessionPhase(val labelEn: String, val labelHi: String) {
    PRE_MARKET("PRE-MARKET ANALYSIS", "प्री-मार्केट विश्लेषण"),
    LIVE_MARKET("LIVE MARKET & INTRADAY", "लाइव मार्केट और इंट्राडे"),
    POST_MARKET("CLOSING REPORT & OUTLOOK", "क्लोजिंग रिपोर्ट और अगला सत्र"),
    WEEKEND("WEEKEND — MARKET CLOSED", "सप्ताहांत — बाजार बंद"),
    EXCHANGE_HOLIDAY("NSE HOLIDAY — MARKET CLOSED", "NSE अवकाश — बाजार बंद")
}

data class UsMarketSessionStatus(
    val phase: MarketSessionPhase,
    val badgeLabel: String,
    val currentEtFormatted: String,
    val lastTradingDayLabel: String,
    val nextTradingSessionLabel: String,
    val holidayName: String? = null,
    val isEarlyCloseDay: Boolean = false,
    val isUsExchangeOpen: Boolean
)

data class MarketSessionStatus(
    val phase: MarketSessionPhase,
    val badgeLabelEn: String,       // LIVE / PRE-OPEN / CLOSED / HOLIDAY
    val badgeLabelHi: String,
    val titleEn: String,
    val titleHi: String,
    val subtitleEn: String,
    val subtitleHi: String,
    val currentIstFormatted: String,
    val lastTradingDayLabel: String,
    val nextTradingSessionLabel: String,
    val holidayName: String? = null,
    val isIndianExchangeOpen: Boolean,
    val isUsExchangeOpen: Boolean,
    val shouldAutoRefreshLive: Boolean,
    val recommendedReportType: DailyReportType,
    val usSession: UsMarketSessionStatus? = null
)

// =========================================================================
// 2. ADVANCED INTRADAY TIPS MONITORING (Multi-Confirmation Engine)
// =========================================================================

enum class IntradayTipAction(val labelEn: String, val labelHi: String) {
    BUY_CE("BUY CE", "BUY CE (कॉल)"),
    BUY_PE("BUY PE", "BUY PE (पुट)"),
    BULLISH_INDEX_BIAS("BULLISH BIAS (INDEX)", "तेजी का रुझान (इंडेक्स)"),
    BEARISH_INDEX_BIAS("BEARISH BIAS (INDEX)", "मंदी का रुझान (इंडेक्स)"),
    BUY_STOCK("BUY STOCK", "BUY STOCK (खरीदें)"),
    SELL_STOCK("SELL STOCK", "SELL STOCK (बेचें)"),
    WAIT("WAIT", "WAIT (प्रतीक्षा)"),
    NO_TRADE("NO TRADE", "NO TRADE (ट्रेड न करें)")
}

enum class SignalStrengthTier(val labelEn: String, val labelHi: String) {
    HIGH("STRONG", "मजबूत"),
    MODERATE("MODERATE", "मध्यम"),
    WEAK("WEAK / CONFLICTED", "कमजोर / विरोधाभासी")
}

data class IntradayTipSignal(
    val id: String,
    val symbol: String,             // e.g., "^NSEI", "^NSEBANK", "RELIANCE.NS"
    val displayName: String,        // e.g., "NIFTY 50", "BANK NIFTY", "RELIANCE"
    val isIndex: Boolean,
    val action: IntradayTipAction,
    val currentPrice: Double,
    val entryZoneLow: Double?,
    val entryZoneHigh: Double?,
    val stopLoss: Double?,
    val target1: Double?,
    val target2: Double?,
    val target3: Double?,
    val riskRewardRatio: String,
    val strengthScore: Int,         // 0..100
    val strengthTier: SignalStrengthTier,
    val confirmationIndicators: List<String>,
    val conflictingIndicators: List<String>,
    val supertrendSummary: String,
    val orbSummary: String,
    val pdhPdlSummary: String,
    val oiPcrSummary: String,
    val signalTimestampEpochMs: Long,
    val dataTimestampEpochMs: Long,
    val validityNote: String,
    val cancellationConditions: List<String>,
    val dataStatus: DataStatus,
    val source: String,
    val timeframe: String = "15m",
    val setupType: String = "Chart-Based Confluence",
    val recommendedStrike: Double? = null,
    val optionType: String? = null,
    val optionExpiry: String? = null,
    val optionPremium: Double? = null,
    val trendSummary: String = "",
    val entryConfirmationCondition: String = "",
    val indicatorSnapshotSummary: String = "",
    val supportResistanceSummary: String = "",
    val candlePatternSummary: String = "",
    val isDataDelayedOrStale: Boolean = false
)

// =========================================================================
// 3. LIVE TRADE MONITORING & HISTORY (Informational Only — No Auto-Order)
// =========================================================================

enum class LiveTradeStatus(val labelEn: String, val labelHi: String) {
    ACTIVE("ACTIVE", "सक्रिय"),
    TARGET_1_HIT("TARGET 1 HIT", "टारगेट 1 पूरा"),
    TARGET_2_HIT("TARGET 2 HIT", "टारगेट 2 पूरा"),
    TARGET_3_HIT("TARGET 3 HIT", "टारगेट 3 पूरा"),
    STOP_LOSS_HIT("STOP LOSS HIT", "स्टॉप लॉस हिट"),
    TRAILING_SL_HIT("TRAILING SL HIT", "ट्रेलिंग SL हिट"),
    INVALIDATED("INVALIDATED", "सिग्नल अमान्य"),
    CLOSED_MANUAL("CLOSED", "बंद किया गया")
}

data class LiveMonitoredTrade(
    val id: Long,
    val symbol: String,
    val displayName: String,
    val action: IntradayTipAction,
    val entryPrice: Double,
    val currentPrice: Double,
    val initialStopLoss: Double,
    val trailingStopLoss: Double,
    val target1: Double,
    val target2: Double,
    val target3: Double,
    val unrealizedPnlPoints: Double,
    val unrealizedPnlPct: Double,
    val entryStrengthScore: Int,
    val currentStrengthScore: Int,
    val status: LiveTradeStatus,
    val statusReason: String,
    val exitPrice: Double?,
    val lastAlertMessage: String,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
    val closedAtEpochMs: Long?
) {
    val isActive: Boolean
        get() = status == LiveTradeStatus.ACTIVE ||
            status == LiveTradeStatus.TARGET_1_HIT ||
            status == LiveTradeStatus.TARGET_2_HIT

    val isBullishDirection: Boolean
        get() = action == IntradayTipAction.BUY_CE || action == IntradayTipAction.BUY_STOCK
}

data class LiveTradeAlertEvent(
    val tradeId: Long,
    val symbol: String,
    val displayName: String,
    val title: String,
    val message: String,
    val severity: FactorImpact, // POSITIVE = Target, NEGATIVE = SL/Exit, NEUTRAL = Shift/Info
    val timestampEpochMs: Long
)

data class LiveTradeHistoryAnalytics(
    val activeCount: Int,
    val completedCount: Int,
    val winningCount: Int,
    val losingCount: Int,
    val winRatePct: Double,
    val averageRiskReward: Double?,
    val maxDrawdownPct: Double,
    val totalRealizedPct: Double
)

// =========================================================================
// 4. DETAILED MARKET BREADTH (NIFTY 50, BANK NIFTY, SENSEX Constituents)
// =========================================================================

data class UniverseDetailedBreadth(
    val universe: MarketUniverse,
    val totalTracked: Int,
    val advancing: Int,
    val declining: Int,
    val unchanged: Int,
    val adRatio: Double,
    val pctAboveVwap: Double?,
    val pctAboveEma9: Double?,
    val pctAboveEma21: Double?,
    val new52WeekHighs: Int,
    val new52WeekLows: Int,
    val isBullishBreadth: Boolean,
    val strongestStocks: List<StockQuote>,
    val weakestStocks: List<StockQuote>,
    val constituents: List<StockQuote>,
    val pctAboveEma20: Double? = null,
    val pctAboveEma50: Double? = null,
    val pctAboveEma200: Double? = null,
    val lastUpdatedEpochMs: Long = 0L,
    val officialCount: Int = universe.officialConstituentCount,
    val missingCount: Int = (universe.officialConstituentCount - totalTracked).coerceAtLeast(0),
    val coveragePct: Double = if (universe.officialConstituentCount > 0) {
        ((totalTracked * 100.0) / universe.officialConstituentCount).coerceIn(0.0, 100.0)
    } else 0.0,
    val dataStatus: DataStatus = DataStatus.UNAVAILABLE,
    val source: String = "Market Feed Adapter",
    /** False when coverage is below the universe minimum. Bullish/bearish direction is then withheld. */
    val isSufficientCoverage: Boolean = false
)

// =========================================================================
// 5. GLOBAL STOCK SEARCH (India NSE/BSE + US NASDAQ/NYSE + Indices/ETFs)
// =========================================================================

enum class GlobalMarketRegion(val labelEn: String, val badge: String) {
    ALL("All Markets", "ALL"),
    INDIA("India (NSE/BSE)", "IN"),
    US("US (NASDAQ/NYSE)", "US"),
    INDEX_ETF("Indices & ETFs", "IDX")
}

data class GlobalSearchSuggestion(
    val symbol: String,             // e.g. "RELIANCE.NS", "NVDA", "^NSEI"
    val shortSymbol: String,        // e.g. "RELIANCE", "NVDA", "NIFTY"
    val companyName: String,
    val exchange: String,           // e.g. "NSE", "BSE", "NASDAQ", "NYSE"
    val quoteType: String,          // EQUITY, INDEX, ETF
    val region: GlobalMarketRegion,
    val currencySymbol: String,     // "₹" or "$"
    val isin: String? = null,
    val upstoxInstrumentKey: String? = null
)

// =========================================================================
// 6. INTERACTIVE CHART INDICATOR TOGGLES
// =========================================================================

data class ChartIndicatorConfig(
    val showEma9: Boolean = true,
    val showEma21: Boolean = true,
    val showEma50: Boolean = false,
    val showEma200: Boolean = false,
    val showVwap: Boolean = true,
    val showBollingerBands: Boolean = false,
    val showSupertrend: Boolean = false,
    val showSupportResistance: Boolean = true,
    val showVolume: Boolean = true,
    val showRsiPanel: Boolean = true,
    val showMacdPanel: Boolean = false,
    val drawHorizontalLevelMode: Boolean = false,
    val showLineChart: Boolean = false
)

data class ChartPriceLevel(
    val id: Long,
    val symbol: String,
    val price: Double,
    val label: String,
    val createdAtEpochMs: Long
)

// =========================================================================
// 7. DEDICATED STOCK & INDEX OPTIONS CHAIN (Full Bid/Ask/Expiry/ITM/OTM)
// =========================================================================

data class StockOptionsChainData(
    val symbol: String,             // e.g. "RELIANCE.NS", "^NSEI"
    val nseSymbol: String,          // e.g. "RELIANCE", "NIFTY", "BANKNIFTY"
    val isIndex: Boolean,
    val isFnOSupported: Boolean,
    val lotSize: Int?,
    val expiryDates: List<String>,
    val selectedExpiry: String?,
    val underlyingPrice: Double?,
    val pcr: Double?,
    val maxPainStrike: Double?,
    val highestCallOiStrike: Double?,
    val highestPutOiStrike: Double?,
    val atmIv: Double?,
    val callWritingChange: Long?,
    val putWritingChange: Long?,
    val buildupSummary: String,
    val strikeRows: List<OptionChainStrikeRow>,
    val unusualOiAlerts: List<UnusualOiAlert>,
    val dataStatus: DataStatus,
    val source: String,
    val lastUpdatedEpochMs: Long,
    val statusNote: String
)

// =========================================================================
// 8. MULTI-CATEGORY WATCHLIST (Intraday, Swing, Long-Term, US Stocks)
// =========================================================================

enum class WatchlistCategory(val id: String, val labelEn: String, val labelHi: String) {
    INTRADAY("INTRADAY", "Intraday", "इंट्राडे"),
    SWING("SWING", "Swing Trading", "स्विंग ट्रेडिंग"),
    LONG_TERM("LONG_TERM", "Long-Term", "दीर्घकालिक"),
    US_STOCKS("US_STOCKS", "US Stocks", "यूएस शेयर")
}

data class CategorizedWatchlistItem(
    val id: Long,
    val symbol: String,
    val shortSymbol: String,
    val displayName: String,
    val category: WatchlistCategory,
    val sector: String,
    val currencySymbol: String,
    val notes: String,
    val addedAtEpochMs: Long
)
