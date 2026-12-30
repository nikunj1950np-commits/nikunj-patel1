package com.example.domain.model

import com.example.domain.engine.OhlcvBar

enum class FactorImpact(val labelEn: String, val labelHi: String) {
    POSITIVE("Positive", "सकारात्मक"),
    NEGATIVE("Negative", "नकारात्मक"),
    NEUTRAL("Neutral", "तटस्थ")
}

enum class MovementDirection(val symbol: String, val labelEn: String) {
    UP("▲", "Rising"),
    DOWN("▼", "Falling"),
    FLAT("▬", "Flat"),
    UNKNOWN("—", "Unavailable")
}

/**
 * Single factor row inside the 15-factor AI Market Decision Maker.
 * Tracks correlation group so correlated indicators are not double-counted.
 */
data class MarketFactorItem(
    val number: Int,
    val id: String,
    val titleEn: String,
    val titleHi: String,
    val groupId: String,
    val currentValue: String,
    val previousValue: String,
    val direction: MovementDirection,
    val dataSource: String,
    val lastUpdatedEpochMs: Long,
    val dataStatus: DataStatus,
    val impact: FactorImpact,
    val normalizedScore: Double, // -1.0 (strongly bearish) .. +1.0 (strongly bullish)
    val isAvailable: Boolean,
    val detailNote: String
)

enum class OptionDecisionAction(val labelEn: String, val labelHi: String) {
    BUY_CE("BUY CE", "BUY CE (कॉल)"),
    BUY_PE("BUY PE", "BUY PE (पुट)"),
    WAIT("WAIT", "WAIT (प्रतीक्षा)")
}

data class TradingDecisionSignal(
    val instrument: String, // NIFTY 50, BANK NIFTY, SENSEX
    val spotPrice: Double?,
    val action: OptionDecisionAction,
    val entryConditions: List<String>,
    val entryZoneLow: Double?,
    val entryZoneHigh: Double?,
    val stopLoss: Double?,
    val target1: Double?,
    val target2: Double?,
    val riskRewardRatio: String,
    val reasonEn: String,
    val reasonHi: String,
    val supportingIndicators: List<String>,
    val conflictingIndicators: List<String>,
    val signalTimestampEpochMs: Long,
    val dataTimestampEpochMs: Long,
    val dataStatus: DataStatus,
    val optionChainNote: String
)

data class DerivativesChainSnapshot(
    val indexName: String, // NIFTY, BANKNIFTY, or SENSEX
    val futuresOi: Long?,
    val futuresOiChangePct: Double?,
    val pcr: Double?,
    val maxPainStrike: Double?,
    val highestCallOiStrike: Double?,
    val highestPutOiStrike: Double?,
    val callWritingChange: Long?,
    val putWritingChange: Long?,
    val dataStatus: DataStatus,
    val source: String,
    val lastUpdatedEpochMs: Long,
    val statusNote: String,
    val expiryDate: String? = null,
    val underlyingPrice: Double? = null,
    val strikeRows: List<OptionChainStrikeRow> = emptyList(),
    val unusualOiAlerts: List<UnusualOiAlert> = emptyList()
)

data class MarketDecisionSnapshot(
    val isInsufficientData: Boolean,
    val availableGroupCount: Int,
    val totalGroupCount: Int,
    val bullishProbability: Int, // 0..100, always sums to 100 with bearish + sideways when not insufficient
    val bearishProbability: Int,
    val sidewaysProbability: Int,
    val overallSentimentEn: String,
    val overallSentimentHi: String,
    val expectedNiftyOpeningBias: String,
    val intradayMarketDirection: String,
    val bankNiftyOutlook: String,
    val sensexOutlook: String,
    val strongestThreeSectors: List<SectorMetrics>,
    val weakestThreeSectors: List<SectorMetrics>,
    val niftySupports: List<Double>,
    val niftyResistances: List<Double>,
    val sensexSupports: List<Double>,
    val sensexResistances: List<Double>,
    val bullishReasons: List<String>,
    val bearishReasons: List<String>,
    val conflictingIndicators: List<String>,
    val marketRisks: List<String>,
    val factors: List<MarketFactorItem>,
    val tradingDecisions: List<TradingDecisionSignal>,
    val missingDataWarnings: List<String>,
    val generatedAtIst: String,
    val lastUpdatedEpochMs: Long
)

enum class IndexListCategory(
    val id: String,
    val titleEn: String,
    val titleHi: String,
    val indexSymbol: String,
    val officialCount: Int
) {
    NIFTY_50("NIFTY_50", "NIFTY 50", "निफ्टी 50", "^NSEI", 50),
    SENSEX_30("SENSEX_30", "SENSEX 30", "सेंसेक्स 30", "^BSESN", 30),
    BANK_NIFTY("BANK_NIFTY", "NIFTY BANK", "निफ्टी बैंक", "^NSEBANK", 12),
    FINNIFTY("FINNIFTY", "FINNIFTY", "फिननिफ्टी", "^CNXFIN", 20),
    NIFTY_NEXT_50("NIFTY_NEXT_50", "NIFTY NEXT 50", "निफ्टी नेक्स्ट 50", "^NSMIDCP", 50),
    NIFTY_100("NIFTY_100", "NIFTY 100", "निफ्टी 100", "^CNX100", 100),
    NIFTY_200("NIFTY_200", "NIFTY 200", "निफ्टी 200", "^CNX200", 200),
    NIFTY_500("NIFTY_500", "NIFTY 500", "निफ्टी 500", "^CRSLDX", 500),
    NIFTY_MIDCAP_100("NIFTY_MIDCAP_100", "NIFTY MIDCAP 100", "निफ्टी मिडकैप 100", "^CNXMID", 100),
    NIFTY_SMALLCAP_100("NIFTY_SMALLCAP_100", "NIFTY SMALLCAP 100", "निफ्टी स्मॉलकैप 100", "^CNXSMALLCAP", 100),
    NSE_ALL_ELIGIBLE("NSE_ALL_ELIGIBLE", "NSE ALL ELIGIBLE", "एनएसई सभी शेयर", "^CRSLDX", 2000),
    NIFTY_IT("NIFTY_IT", "NIFTY IT", "निफ्टी आईटी", "^CNXIT", 10)
}

fun MarketUniverse.toIndexListCategory(): IndexListCategory = when (this) {
    MarketUniverse.NIFTY_50 -> IndexListCategory.NIFTY_50
    MarketUniverse.SENSEX_30 -> IndexListCategory.SENSEX_30
    MarketUniverse.BANK_NIFTY -> IndexListCategory.BANK_NIFTY
    MarketUniverse.FINNIFTY -> IndexListCategory.FINNIFTY
    MarketUniverse.NIFTY_NEXT_50 -> IndexListCategory.NIFTY_NEXT_50
    MarketUniverse.NIFTY_100 -> IndexListCategory.NIFTY_100
    MarketUniverse.NIFTY_200 -> IndexListCategory.NIFTY_200
    MarketUniverse.NIFTY_500 -> IndexListCategory.NIFTY_500
    MarketUniverse.NIFTY_MIDCAP_100 -> IndexListCategory.NIFTY_MIDCAP_100
    MarketUniverse.NIFTY_SMALLCAP_100 -> IndexListCategory.NIFTY_SMALLCAP_100
    MarketUniverse.NSE_ALL_ELIGIBLE -> IndexListCategory.NSE_ALL_ELIGIBLE
}

enum class StockSortOption(val labelEn: String, val labelHi: String) {
    PCT_DESC("Top Gainers (%)", "टॉप बढ़त (%)"),
    PCT_ASC("Top Losers (%)", "टॉप गिरावट (%)"),
    VOLUME_DESC("Highest Volume", "अधिकतम वॉल्यूम"),
    NAME_ASC("A-Z Symbol", "A-Z नाम")
}

enum class ChartTimeframe(
    val id: String,
    val label: String,
    val lookbackRange: String,
    val candleInterval: String,
    val holdingPeriodEn: String,
    val resampleGroupSize: Int = 1
) {
    M1("1m", "1m", "1d", "1m", "Ultra-Scalp (5–20 min)", 1),
    M3("3m", "3m", "1d", "1m", "Fast Scalp (10–45 min)", 3),
    M5("5m", "5m", "5d", "5m", "Intraday Scalp (15m–90m)", 1),
    M10("10m", "10m", "5d", "5m", "Intraday Momentum (30m–2h)", 2),
    M15("15m", "15m", "1mo", "15m", "Intraday Session (1–4 hrs)", 1),
    M30("30m", "30m", "1mo", "30m", "Intraday / BTST (2–6 hrs)", 1),
    H1("1h", "1h", "3mo", "60m", "Short Swing (1–3 days)", 1),
    H4("4h", "4h", "6mo", "60m", "Swing Structure (3–10 days)", 4),
    D1("1d", "1D", "1y", "1d", "Positional Swing (1–3 weeks)", 1),
    W1("1wk", "1W", "5y", "1wk", "Multi-Week Positional (1–6 mo)", 1),
    MO1("1mo", "1M", "10y", "1mo", "Long-Term Investment (6m+)", 1)
}

enum class StockRecommendation(val labelEn: String, val labelHi: String) {
    BUY_BULLISH("BUY – BULLISH CONFIRMATION", "BUY – तेजी की पुष्टि"),
    SELL_BEARISH("SELL – BEARISH CONFIRMATION", "SELL – मंदी की पुष्टि"),
    WAIT("WAIT – NO CLEAR CONFIRMATION", "WAIT – स्पष्ट पुष्टि नहीं")
}

data class ChartDiagnosticsTelemetry(
    val instrumentKey: String? = null,
    val historicalApiStatus: String = "NOT_FETCHED",
    val historicalCandleCount: Int = 0,
    val lastHistoricalCandleTimestampMs: Long? = null,
    val wsSubscriptionStatus: String = "UNSUBSCRIBED",
    val lastWsTickTimestampMs: Long? = null,
    val lastRestSnapshotTimestampMs: Long? = null,
    val candleAggregationStatus: String = "UNAVAILABLE",
    val missingCandleCount: Int = 0,
    val indicatorReadiness: String = "INSUFFICIENT",
    val signalSuppressionReason: String? = null,
    val dataSourceStatus: DataStatus = DataStatus.UNAVAILABLE
)

data class StockDeepAnalysis(
    val symbol: String,
    val shortSymbol: String,
    val name: String,
    val sectorName: String,
    val timeframe: ChartTimeframe,
    val currentPrice: Double,
    val previousClose: Double,
    val change: Double,
    val changePercent: Double,
    val dayHigh: Double,
    val dayLow: Double,
    val volume: Long,
    val avgVolume20: Long?,
    val relativeVolume: Double?,
    val isVolumeBreakout: Boolean,
    val bars: List<OhlcvBar>,
    val ema9Series: List<Double>,
    val ema21Series: List<Double>,
    val ema9: Double?,
    val ema21: Double?,
    val rsi14: Double?,
    val macdLine: Double?,
    val macdSignal: Double?,
    val macdHistogram: Double?,
    val vwap: Double?,
    val supports: List<Double>,
    val resistances: List<Double>,
    val breakoutLevel: Double?,
    val breakdownLevel: Double?,
    val priceActionSummary: String,
    val deliveryDataNote: String,
    val fiiDiiStockNote: String,
    val relatedNews: List<OfficialNewsItem>,
    val recommendation: StockRecommendation,
    val reasons: List<String>,
    val conflictingSignals: List<String>,
    val entryZoneLow: Double?,
    val entryZoneHigh: Double?,
    val stopLoss: Double?,
    val target1: Double?,
    val target2: Double?,
    val riskRewardRatio: String,
    val suggestedHoldingPeriod: String,
    val setupExplanation: String,
    val aiNarrativeExplanation: String? = null,
    val signalTimestampEpochMs: Long,
    val dataTimestampEpochMs: Long,
    val dataStatus: DataStatus,
    val source: String,
    val openPrice: Double = 0.0,
    val fiftyTwoWeekHigh: Double? = null,
    val fiftyTwoWeekLow: Double? = null,
    val marketCap: Double? = null,
    val currencySymbol: String = "₹",
    val exchangeName: String = "NSE",
    val ema50Series: List<Double> = emptyList(),
    val ema200Series: List<Double> = emptyList(),
    val vwapSeries: List<Double> = emptyList(),
    val rsiSeries: List<Double> = emptyList(),
    val macdLineSeries: List<Double> = emptyList(),
    val macdSignalSeries: List<Double> = emptyList(),
    val macdHistSeries: List<Double> = emptyList(),
    val bbUpperSeries: List<Double> = emptyList(),
    val bbMidSeries: List<Double> = emptyList(),
    val bbLowerSeries: List<Double> = emptyList(),
    val supertrendSeries: List<Double> = emptyList(),
    val supertrendBullishSeries: List<Boolean> = emptyList(),
    val supertrendIsBullish: Boolean? = null,
    val sectorPerfPct: Double? = null,
    val relativeStrengthVsSector: Double? = null,
    val relativeStrengthVsBenchmark: Double? = null,
    val globalImpactSummary: String = "",
    val instrumentKey: String? = null,
    val lastWsTickTimestampMs: Long? = null,
    val lastRestSnapshotTimestampMs: Long? = null,
    val lastHistoricalCandleTimestampMs: Long? = null,
    val tradeQualityScore: com.example.domain.engine.TradeQualityScoreBreakdown? = null,
    val suppressionReason: String? = null,
    val chartDiagnostics: ChartDiagnosticsTelemetry? = null
)

enum class FiiDiiPeriod(val labelEn: String, val labelHi: String, val days: Int) {
    DAILY("Daily", "दैनिक", 1),
    WEEKLY("Weekly (5D)", "साप्ताहिक", 5),
    MONTHLY("Monthly (22D)", "मासिक", 22)
}

data class FiiDiiHistoryPoint(
    val dateStr: String,
    val fiiBuyCrore: Double?,
    val fiiSellCrore: Double?,
    val fiiNetCrore: Double?,
    val diiBuyCrore: Double?,
    val diiSellCrore: Double?,
    val diiNetCrore: Double?,
    val dataStatus: DataStatus
)

data class FiiDiiDerivativesData(
    val indexFuturesLong: Long?,
    val indexFuturesShort: Long?,
    val fiiOptionsSummary: String,
    val dataStatus: DataStatus,
    val source: String,
    val statusNote: String
)

data class FiiDiiAiInterpretation(
    val fiiStance: String,
    val diiStance: String,
    val institutionalSentiment: String,
    val indexImpactSummary: String,
    val generatedByLabel: String,
    val generatedAtIst: String
)

enum class DailyReportType(val id: String, val labelEn: String, val labelHi: String, val scheduleHint: String) {
    PRE_MARKET("PRE_MARKET", "Pre-Market Report", "प्री-मार्केट रिपोर्ट", "Before 9:00 AM IST"),
    INTRADAY("INTRADAY", "Intraday Report", "इंट्राडे रिपोर्ट", "Every 30 min (9:15–15:30 IST)"),
    CLOSING("CLOSING", "Closing Report", "क्लोजिंग रिपोर्ट", "After 3:30 PM IST")
}

data class BacktestValidationResult(
    val instrument: String,
    val testedStartDate: String,
    val testedEndDate: String,
    val totalObservations: Int,
    val hasSufficientValidationData: Boolean,
    val overallPredictionAccuracyPct: Double?,
    val bullishAccuracyPct: Double?,
    val bearishAccuracyPct: Double?,
    val sidewaysAccuracyPct: Double?,
    val buyCeSignalsCount: Int,
    val buyCeWinRatePct: Double?,
    val buyPeSignalsCount: Int,
    val buyPeWinRatePct: Double?,
    val waitFrequencyPct: Double,
    val historicalWinRatePct: Double?,
    val averageRiskReward: Double?,
    val maxDrawdownPct: Double?,
    val netReturnAfterCostsPct: Double?,
    val estimatedCostPerTradePct: Double,
    val methodologyNote: String,
    val disclaimer: String
)
