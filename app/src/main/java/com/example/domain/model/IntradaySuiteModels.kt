package com.example.domain.model

// =====================================================================
// MODULE 11: AI Trade Confirmation Engine (WAIT / SETUP FORMING / CONFIRMED)
// =====================================================================

enum class TradeConfirmationStage(val labelEn: String, val labelHi: String) {
    WAIT("WAIT", "WAIT (प्रतीक्षा)"),
    SETUP_FORMING("SETUP FORMING", "सेटअप बन रहा है"),
    CONFIRMED("CONFIRMED", "कन्फर्म (पुष्टि)")
}

data class ConfirmationCheckItem(
    val id: String,
    val label: String,
    val valueText: String,
    val bias: FactorImpact, // POSITIVE = Bullish, NEGATIVE = Bearish, NEUTRAL = Missing/Neutral
    val passed: Boolean
)

data class TradeConfirmationResult(
    val instrument: String, // NIFTY 50, BANK NIFTY, SENSEX
    val spotPrice: Double?,
    val stage: TradeConfirmationStage,
    val action: OptionDecisionAction, // BUY_CE, BUY_PE, WAIT
    val passedCount: Int,
    val totalChecks: Int,
    val checks: List<ConfirmationCheckItem>,
    val entryZoneLow: Double?,
    val entryZoneHigh: Double?,
    val stopLoss: Double?,
    val target1: Double?,
    val target2: Double?,
    val riskRewardRatio: String,
    val summaryEn: String,
    val summaryHi: String,
    val dataStatus: DataStatus,
    val signalTimestampEpochMs: Long,
    val dataTimestampEpochMs: Long
)

// =====================================================================
// MODULE 12: Live Options Chain Intelligence (NIFTY, BANK NIFTY, SENSEX)
// =====================================================================

enum class OptionBuildupType(val labelEn: String, val labelHi: String) {
    LONG_BUILDUP("Long Buildup", "लॉन्ग बिल्डअप"),
    SHORT_BUILDUP("Short Buildup", "शॉर्ट बिल्डअप"),
    LONG_UNWINDING("Long Unwinding", "लॉन्ग अनवाइंडिंग"),
    SHORT_COVERING("Short Covering", "शॉर्ट कवरिंग"),
    NEUTRAL("Neutral", "तटस्थ")
}

data class OptionGreeks(
    val delta: Double,
    val gamma: Double,
    val thetaPerDay: Double,
    val vegaPer1PctIv: Double,
    val isCalculated: Boolean = true,
    val sourceLabel: String = "Calculated (Black-Scholes, not exchange-provided)",
    val riskFreeRatePct: Double = 6.8,
    val rhoPer1PctRate: Double = 0.0
)

data class OptionChainStrikeRow(
    val strikePrice: Double,
    val ceLtp: Double?,
    val ceChange: Double?,
    val ceOi: Long?,
    val ceChangeInOi: Long?,
    val ceVolume: Long?,
    val ceIv: Double?,
    val ceBuildup: OptionBuildupType,
    val peLtp: Double?,
    val peChange: Double?,
    val peOi: Long?,
    val peChangeInOi: Long?,
    val peVolume: Long?,
    val peIv: Double?,
    val peBuildup: OptionBuildupType,
    val isAtm: Boolean = false,
    val ceBid: Double? = null,
    val ceAsk: Double? = null,
    val ceBidQty: Long? = null,
    val ceAskQty: Long? = null,
    val peBid: Double? = null,
    val peAsk: Double? = null,
    val peBidQty: Long? = null,
    val peAskQty: Long? = null,
    val ceMoneyness: String = "",
    val peMoneyness: String = "",
    val ceGreeks: OptionGreeks? = null,
    val peGreeks: OptionGreeks? = null
)

data class UnusualOiAlert(
    val indexName: String,
    val strikePrice: Double,
    val side: String, // "CE" or "PE"
    val changeInOi: Long,
    val totalOi: Long,
    val buildup: OptionBuildupType,
    val explanation: String,
    val volume: Long? = null,
    val alertType: String = "OI_SPIKE"
)

// =====================================================================
// MODULE 13: Live Breakout & Breakdown Scanner
// =====================================================================

enum class BreakoutFilterType(val labelEn: String, val labelHi: String) {
    ALL("All Setups", "सभी सेटअप"),
    BULLISH("Bullish", "तेजी (Bullish)"),
    BEARISH("Bearish", "मंदी (Bearish)"),
    HIGH_VOLUME("High Volume", "हाई वॉल्यूम"),
    BREAKOUT("Breakout", "ब्रेकआउट"),
    BREAKDOWN("Breakdown", "ब्रेकडाउन")
}

data class BreakoutScannerItem(
    val quote: StockQuote,
    val direction: FactorImpact, // POSITIVE = bullish, NEGATIVE = bearish
    val triggers: List<String>, // Resistance Breakout, Support Breakdown, Volume Breakout, EMA Cross, VWAP Breakout, RSI Momentum, Unusual Volume, Price Momentum
    val isBreakout: Boolean,
    val isBreakdown: Boolean,
    val isHighVolume: Boolean,
    val triggerScore: Int
)

// =====================================================================
// MODULE 14: Sector Rotation Relative Strength Intelligence
// =====================================================================

data class SectorRelativeStrengthItem(
    val metrics: SectorMetrics,
    val relativeStrengthVsNifty: Double, // sectorPct - niftyPct
    val reasonEn: String,
    val reasonHi: String
)

data class SectorRotationIntelligence(
    val niftyChangePct: Double?,
    val rankedSectors: List<SectorRelativeStrengthItem>,
    val strongestThree: List<SectorRelativeStrengthItem>,
    val weakestThree: List<SectorRelativeStrengthItem>,
    val aiSummaryEn: String,
    val aiSummaryHi: String
)

// =====================================================================
// MODULE 15: Smart Stop Loss & Target Calculator
// =====================================================================

data class StopLossCalcResult(
    val symbolLabel: String,
    val isLong: Boolean,
    val capitalInr: Double,
    val riskPercent: Double,
    val entryPrice: Double,
    val stopLoss: Double,
    val target1: Double,
    val target2: Double,
    val riskAmountInr: Double,
    val perUnitRiskInr: Double,
    val positionQuantity: Int,
    val capitalRequiredInr: Double,
    val potentialReward1Inr: Double,
    val potentialReward2Inr: Double,
    val riskReward1Text: String,
    val riskReward2Text: String,
    val technicalBasisNote: String
)

// =====================================================================
// MODULE 16: Economic Calendar & News Impact AI
// =====================================================================

enum class EconomicImpactLevel(val labelEn: String, val labelHi: String) {
    HIGH("HIGH IMPACT", "उच्च प्रभाव"),
    MEDIUM("MEDIUM", "मध्यम"),
    LOW("LOW", "कम")
}

data class EconomicCalendarEvent(
    val id: String,
    val title: String,
    val country: NewsCountry,
    val category: String, // RBI Policy, Federal Reserve, CPI / Inflation, GDP, Employment, Govt Policy, Earnings
    val dateTimeIst: String,
    val previousValue: String,
    val forecastValue: String,
    val actualValue: String,
    val impactLevel: EconomicImpactLevel,
    val aiInterpretation: String,
    val linkedHeadline: String?,
    val sourceName: String,
    val sourceUrl: String,
    val dataStatus: DataStatus
)

// =====================================================================
// MODULE 17: AI Trading Journal
// =====================================================================

enum class JournalTradeSide(val label: String) {
    BUY("BUY"),
    SELL("SELL"),
    BUY_CE("BUY CE"),
    BUY_PE("BUY PE")
}

data class TradingJournalItem(
    val id: Long,
    val instrument: String,
    val side: String,
    val entryPrice: Double,
    val exitPrice: Double,
    val stopLoss: Double,
    val targetPrice: Double,
    val quantity: Int,
    val profitLossInr: Double,
    val achievedRR: Double?,
    val tradeDate: String,
    val strategy: String,
    val tradeReason: String,
    val createdAtEpochMs: Long
)

data class StrategyPerformanceStat(
    val strategy: String,
    val totalTrades: Int,
    val winRatePct: Double,
    val netPnlInr: Double,
    val avgPnlInr: Double
)

data class TradingJournalAnalytics(
    val totalTrades: Int,
    val winningTrades: Int,
    val losingTrades: Int,
    val breakEvenTrades: Int,
    val winRatePct: Double,
    val totalPnlInr: Double,
    val averageProfitInr: Double,
    val averageLossInr: Double,
    val averageRiskReward: Double?,
    val maxDrawdownInr: Double,
    val strategyPerformance: List<StrategyPerformanceStat>,
    val detectedMistakes: List<String>,
    val coachingRecommendations: List<String>
)

// =====================================================================
// MODULE 18: Smart Price & Market Alerts
// =====================================================================

enum class SmartAlertRuleType(val labelEn: String, val labelHi: String, val needsThreshold: Boolean) {
    PRICE_ABOVE("Price Above ₹", "कीमत ऊपर ₹", true),
    PRICE_BELOW("Price Below ₹", "कीमत नीचे ₹", true),
    EMA_BULL_CROSS("EMA 9/21 Bullish Cross", "EMA 9/21 तेजी क्रॉस", false),
    EMA_BEAR_CROSS("EMA 9/21 Bearish Cross", "EMA 9/21 मंदी क्रॉस", false),
    VWAP_CROSS("VWAP Crossover", "VWAP क्रॉसओवर", false),
    RSI_ABOVE("RSI 14 Above", "RSI 14 ऊपर", true),
    RSI_BELOW("RSI 14 Below", "RSI 14 नीचे", true),
    MACD_BULL_CROSS("MACD Bullish Cross", "MACD तेजी क्रॉस", false),
    MACD_BEAR_CROSS("MACD Bearish Cross", "MACD मंदी क्रॉस", false),
    VOLUME_BREAKOUT("Volume Breakout (>=1.5x)", "वॉल्यूम ब्रेकआउट", false),
    RESISTANCE_BREAKOUT("Resistance Breakout", "रेजिस्टेंस ब्रेकआउट", false),
    SUPPORT_BREAKDOWN("Support Breakdown", "सपोर्ट ब्रेकडाउन", false),
    UNUSUAL_OI("Unusual OI Change", "असामान्य OI बदलाव", false),
    BREADTH_REVERSAL("Breadth Shift / Reversal", "ब्रेड्थ रिवर्सल", false)
}

data class SmartAlertItem(
    val id: Long,
    val instrument: String, // e.g., NIFTY 50, BANK NIFTY, SENSEX, RELIANCE.NS
    val displayLabel: String,
    val ruleType: SmartAlertRuleType,
    val thresholdValue: Double?,
    val isEnabled: Boolean,
    val lastTriggeredEpochMs: Long,
    val lastTriggeredSummary: String,
    val createdAtEpochMs: Long
)

// =====================================================================
// MODULE 19: Intraday AI Market Command Center
// =====================================================================

enum class CommandCenterStatus(val labelEn: String, val labelHi: String) {
    BULLISH("BULLISH", "तेजी (BULLISH)"),
    BEARISH("BEARISH", "मंदी (BEARISH)"),
    SIDEWAYS("SIDEWAYS", "साइडवेज़"),
    HIGH_VOLATILITY("HIGH VOLATILITY", "अधिक अस्थिरता"),
    WAIT_FOR_CONFIRMATION("WAIT FOR CONFIRMATION", "पुष्टि की प्रतीक्षा")
}

data class CommandCenterSnapshot(
    val status: CommandCenterStatus,
    val statusExplanationEn: String,
    val statusExplanationHi: String,
    val niftyTrendText: String,
    val bankNiftyTrendText: String,
    val sensexTrendText: String,
    val vixValueText: String,
    val fiiDiiSentimentText: String,
    val optionsPcrOiText: String,
    val breadthSummaryText: String,
    val strongestSectors: List<SectorRelativeStrengthItem>,
    val weakestSectors: List<SectorRelativeStrengthItem>,
    val topBreakoutStocks: List<BreakoutScannerItem>,
    val activeConfirmations: List<TradeConfirmationResult>,
    val upcomingEvents: List<EconomicCalendarEvent>,
    val generatedAtIst: String
)
