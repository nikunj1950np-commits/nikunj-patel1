package com.example.domain.model

import com.example.domain.engine.TradeQualityScoreBreakdown

enum class TimeframeTrend(val labelEn: String, val labelHi: String) {
    BULLISH("BULLISH", "तेजी"),
    BEARISH("BEARISH", "मंदी"),
    SIDEWAYS("SIDEWAYS", "साइडवेज / कोई ट्रेड नहीं")
}

enum class NiftySignalAction(val labelEn: String, val labelHi: String) {
    BUY_CE("BUY CE", "BUY CE (कॉल)"),
    BUY_PE("BUY PE", "BUY PE (पुट)"),
    HOLD("HOLD", "HOLD (बने रहें)"),
    EXIT("EXIT", "EXIT (निकलें)"),
    WAIT("WAIT", "WAIT (प्रतीक्षा करें)"),
    NO_TRADE("NO TRADE", "NO TRADE (ट्रेड नहीं)")
}

enum class NiftySignalTier(val labelEn: String, val labelHi: String) {
    STRONG_BUY("STRONG BUY", "मजबूत खरीद"),
    BUY("BUY", "खरीदें"),
    WAIT("WAIT", "प्रतीक्षा करें"),
    NO_TRADE("NO TRADE", "ट्रेड नहीं")
}

data class NiftyIndicatorBreakdown(
    val trend15mScore: Int,        // max 25
    val emaAlignmentScore: Int,    // max 15
    val vwapScore: Int,            // max 15
    val rsiScore: Int,             // max 10
    val macdScore: Int,            // max 10
    val supertrendScore: Int,      // max 10
    val volumeScore: Int,          // max 10
    val marketStructureScore: Int, // max 5
    val totalScore: Int,           // 0..100

    // 15-Minute Indicator Values
    val ema9_15m: Double? = null,
    val ema21_15m: Double? = null,
    val ema50_15m: Double? = null,
    val ema200_15m: Double? = null,
    val vwap15m: Double? = null,
    val macdLine15m: Double? = null,
    val macdSignal15m: Double? = null,
    val macdHistogram15m: Double? = null,

    // 3-Minute Indicator Values
    val ema9_3m: Double? = null,
    val ema21_3m: Double? = null,
    val rsi14_3m: Double? = null,
    val macdLine3m: Double? = null,
    val macdSignal3m: Double? = null,
    val macdHistogram3m: Double? = null,
    val vwap3m: Double? = null,
    val supertrendLevel3m: Double? = null,
    val isSupertrendBullish3m: Boolean? = null,
    val volume3m: Long? = null,
    val avgVolume20_3m: Double? = null,
    val isConfirmedCandleClose: Boolean = true,
    val isVolumeAvailable: Boolean = true
)

data class NiftySignalResult(
    val cmp: Double,
    val change: Double = 0.0,
    val changePercent: Double = 0.0,
    val primaryTrend15m: TimeframeTrend,
    val entryStatus3m: String,
    val action: NiftySignalAction,
    val tier: NiftySignalTier,
    val signalStrengthScore: Int,
    val entryPrice: Double?,
    val stopLoss: Double?,
    val target1: Double?,
    val target2: Double?,
    val riskRewardRatio: String?,
    val trailingStop: Double?,
    val indicatorBreakdown: NiftyIndicatorBreakdown,
    val confirmations: List<String>,
    val invalidationReasons: List<String>,
    val dataSource: String,
    val lastUpdatedEpochMs: Long,
    val dataStatus: DataStatus,
    val isLiveFreshData: Boolean,
    val setupSignature: String? = null,
    val isDuplicateSetup: Boolean = false,
    val exitAlertReason: String? = null,
    val bars15mTimestampSec: Long? = null,
    val bars3mTimestampSec: Long? = null,
    val candleOriginLabel: String? = null,
    val tradeQualityScore: TradeQualityScoreBreakdown? = null,
    val selectedOptionKey: String? = null,
    val selectedOptionSymbol: String? = null,
    val selectedOptionStrike: Double? = null,
    val selectedOptionExpiry: String? = null,
    val selectedOptionSide: String? = null,
    val selectedOptionLtp: Double? = null,
    val selectedOptionSpreadPct: Double? = null,
    val spotInvalidationLevel: Double? = null,
    val isPremiumBasedLevels: Boolean = false
)
