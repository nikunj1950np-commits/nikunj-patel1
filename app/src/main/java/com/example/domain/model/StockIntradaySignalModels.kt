package com.example.domain.model

import com.example.domain.engine.TradeQualityScoreBreakdown

enum class StockIntradayAction(val labelEn: String, val labelHi: String) {
    BUY("BUY", "खरीदें (BUY)"),
    SELL("SELL", "बेचें (SELL)"),
    WAIT("WAIT", "प्रतीक्षा (WAIT)"),
    INSUFFICIENT_DATA("INSUFFICIENT DATA", "अपर्याप्त डेटा")
}

enum class StockIntradayScannerFilter(val labelEn: String, val labelHi: String) {
    STRONG_BULLISH("Strong Bullish", "मजबूत तेजी"),
    STRONG_BEARISH("Strong Bearish", "मजबूत मंदी"),
    MODERATE_SETUPS("Moderate Setups", "मध्यम सेटअप"),
    TOP_BUY_CANDIDATES("Top BUY Candidates", "शीर्ष BUY विकल्प"),
    TOP_SELL_CANDIDATES("Top SELL Candidates", "शीर्ष SELL विकल्प"),
    WAIT_INSUFFICIENT("WAIT / Insufficient Data", "WAIT / अपर्याप्त डेटा")
}

data class StockIntradayIndicatorsSnapshot(
    val ema9: Double?,
    val ema21: Double?,
    val ema50: Double?,
    val ema200: Double?,
    val rsi14: Double?,
    val macdLine: Double?,
    val macdSignal: Double?,
    val macdHistogram: Double?,
    val vwap: Double?,
    val relativeVolume: Double?, // Strictly null when volume is absent (shown as N/A, never fabricated)
    val supertrendIsBullish: Boolean?,
    val supertrendValue: Double?,
    val prevDayHigh: Double?,
    val prevDayLow: Double?,
    val intradayHigh: Double?,
    val intradayLow: Double?,
    val nearestSupport: Double?,
    val nearestResistance: Double?,
    val candlePattern: String
)

data class StockIntradaySignalResult(
    val symbol: String,
    val shortSymbol: String,
    val stockName: String,
    val instrumentKey: String?,
    val timeframe: ChartTimeframe,
    val action: StockIntradayAction,
    val trendDirection: TimeframeTrend,
    val trend15mDirection: TimeframeTrend,
    val currentPrice: Double,
    val changePercent: Double,
    val tradeQualityScore: TradeQualityScoreBreakdown,
    val availableMaxScore: Int = 80,
    val oiPcrAvailabilityNote: String = "Equity OI/PCR: 0/20 (NOT AVAILABLE — never redistributed)",
    val indicators: StockIntradayIndicatorsSnapshot,
    val entryZoneLow: Double?,
    val entryZoneHigh: Double?,
    val stopLoss: Double?,
    val target1: Double?,
    val target2: Double?,
    val riskRewardRatio: String,
    val invalidationLevel: String,
    val reasons: List<String>,
    val blockingReasons: List<String>,
    val dataStatus: DataStatus,
    val source: String,
    val signalTimestampEpochMs: Long,
    val dataTimestampEpochMs: Long,
    val isCandidateSetup: Boolean = false
)
