package com.example.domain.model

import com.example.domain.engine.TradeQualityScoreBreakdown

enum class OptionMarketDirection(val labelEn: String, val labelHi: String) {
    BULLISH_BIAS("Bullish Bias", "तेजी का रुझान (Bullish)"),
    BEARISH_BIAS("Bearish Bias", "मंदी का रुझान (Bearish)"),
    SIDEWAYS_RANGE_BOUND("Sideways / Range-Bound", "सीमित दायरा / साइडवेज़"),
    NO_CLEAR_DIRECTION("No Clear Direction", "स्पष्ट दिशा नहीं")
}

enum class OptionSetupAction(val labelEn: String, val labelHi: String) {
    BUY_CE_CANDIDATE("BUY CE CANDIDATE", "BUY CE सेटअप"),
    BUY_PE_CANDIDATE("BUY PE CANDIDATE", "BUY PE सेटअप"),
    WAIT_NO_TRADE("WAIT / NO TRADE", "प्रतीक्षा / कोई ट्रेड नहीं")
}

data class OptionContractCandidate(
    val side: String, // "CE" or "PE"
    val instrumentKey: String, // Actual Upstox option key (e.g. NSE_FO|...)
    val tradingLabel: String, // e.g. "NIFTY 24500 CE (17-Apr)"
    val strikePrice: Double,
    val expiryDate: String,
    val moneyness: String, // "ITM", "ATM", "OTM"
    val ltp: Double,
    val prevClose: Double?,
    val changePct: Double?,
    val oi: Long?,
    val prevOi: Long?,
    val changeInOi: Long?,
    val volume: Long?,
    val iv: Double?,
    val bid: Double?,
    val ask: Double?,
    val bidQty: Long?,
    val askQty: Long?,
    val spreadPct: Double?,
    val buildup: OptionBuildupType,
    val delta: Double?,
    val gamma: Double?,
    val theta: Double?,
    val vega: Double?,
    val isLiquid: Boolean,
    val liquidityNote: String,
    val entryZoneLow: Double?,
    val entryZoneHigh: Double?,
    val stopLoss: Double?,
    val target1: Double?,
    val target2: Double?,
    val riskRewardRatio: String,
    val invalidationLevel: String,
    val underlyingKey: String? = null,
    val lotSize: Int? = null,
    val tickSize: Double = 0.05,
    val exchangeTimestampMs: Long = 0L,
    val dataStatus: DataStatus = DataStatus.UNAVAILABLE,
    val isMasterVerified: Boolean = false
)

data class IndexOptionsDiagnostics(
    val instrumentKey: String,
    val expiryDate: String,
    val apiStatus: String,
    val contractApiStatus: String,
    val strikeCount: Int,
    val pcrAvailable: Boolean,
    val prevOiAvailableCount: Int,
    val exchangeGreeksAvailable: Boolean,
    val lastFetchTimestampMs: Long,
    val spotDataStatus: DataStatus,
    val dataStatus: DataStatus,
    val suppressionReason: String? = null
)

data class NiftyBankNiftyOptionsAnalysis(
    val indexName: String, // "NIFTY 50" or "BANK NIFTY"
    val instrumentKey: String, // "NSE_INDEX|Nifty 50" or "NSE_INDEX|Nifty Bank"
    val expiryDate: String,
    val availableExpiries: List<String>,
    val lotSize: Int?,
    val spotPrice: Double?,
    val atmStrike: Double?,
    val pcr: Double?,
    val maxPainStrike: Double?,
    val totalCallOi: Long?,
    val totalPutOi: Long?,
    val totalCallOiChange: Long?,
    val totalPutOiChange: Long?,
    val highestCallOiStrike: Double?,
    val highestPutOiStrike: Double?,
    val dominantCeBuildup: OptionBuildupType,
    val dominantPeBuildup: OptionBuildupType,
    val buildupSummary: String,
    val marketDirection: OptionMarketDirection,
    val setupAction: OptionSetupAction,
    val recommendedCandidate: OptionContractCandidate?,
    val ceCandidates: List<OptionContractCandidate>,
    val peCandidates: List<OptionContractCandidate>,
    val strikeRows: List<OptionChainStrikeRow>,
    val tradeQualityScore: TradeQualityScoreBreakdown,
    val reasons: List<String>,
    val warnings: List<String>,
    val blockingReasons: List<String>,
    val isExpiryDay: Boolean,
    val daysToExpiry: Double?,
    val expiryThetaWarning: String?,
    val ivContextNote: String,
    val diagnostics: IndexOptionsDiagnostics,
    val dataStatus: DataStatus,
    val source: String,
    val lastUpdatedEpochMs: Long
)
