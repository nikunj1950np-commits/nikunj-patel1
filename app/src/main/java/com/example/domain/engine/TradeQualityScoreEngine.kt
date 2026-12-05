package com.example.domain.engine

import com.example.domain.model.DataStatus
import com.example.domain.model.NiftySignalAction
import com.example.domain.model.TimeframeTrend
import java.util.Locale

enum class TradeQualityClassification(val labelEn: String, val labelHi: String) {
    STRONG_SETUP("STRONG SETUP CANDIDATE", "मजबूत सेटअप"),
    MODERATE_SETUP("MODERATE SETUP", "मध्यम सेटअप"),
    AVOID_WAIT("AVOID / WAIT", "बचें / प्रतीक्षा करें")
}

data class TradeQualityScoreBreakdown(
    val emaTrendScore: Int, // max 20
    val vwapScore: Int,      // max 15
    val oiPcrScore: Int,     // max 20
    val volumeScore: Int,    // max 15
    val supportResistanceScore: Int, // max 15
    val candleConfirmationScore: Int, // max 15
    val totalScore: Int,     // max 100
    val classification: TradeQualityClassification,
    val scoringReasons: List<String>,
    val riskWarnings: List<String>,
    val isDataFresh: Boolean,
    val isVolumeAvailable: Boolean
)

/**
 * Approved 0–100 Weighted Trade Quality Score Engine for NIFTY & BANK NIFTY Options Intraday.
 *
 * Pillar Weights:
 * 1. EMA 9/21 Trend: 20
 * 2. VWAP: 15
 * 3. OI / PCR: 20
 * 4. Volume: 15
 * 5. Support / Resistance: 15
 * 6. Candle Confirmation: 15
 * TOTAL: 100
 *
 * Classifications:
 * - 80–100: STRONG SETUP CANDIDATE
 * - 65–79: MODERATE SETUP
 * - 0–64: AVOID / WAIT
 *
 * Rules:
 * - Missing, stale or invalid data never receives positive points.
 * - Spot index volume is never fabricated (unavailable volume scores 0 with explicit notice).
 * - Requires fresh, completed 3-minute candles and confirmed 15-minute trend.
 * - Score does not guarantee profit; does not override mandatory confirmation gates.
 */
object TradeQualityScoreEngine {

    fun calculateTradeQualityScore(
        isCeDirection: Boolean, // true for CE setup, false for PE setup
        primaryTrend15m: TimeframeTrend,
        isEmaAligned: Boolean,
        isVwapAligned: Boolean,
        pcr: Double?,
        isOiBullishOrBearish: Boolean,
        isVolumeAvailable: Boolean,
        isVolumeAboveAvg: Boolean,
        isAtSupportOrResistance: Boolean,
        isConfirmedClose: Boolean,
        isDataFresh: Boolean,
        dataStatus: DataStatus
    ): TradeQualityScoreBreakdown {
        val reasons = mutableListOf<String>()
        val warnings = mutableListOf<String>()

        if (!isDataFresh || dataStatus != DataStatus.LIVE) {
            warnings += "Data is not LIVE or fresh ($dataStatus) — All Trade Quality score pillars defaulted to 0 for capital protection."
            return TradeQualityScoreBreakdown(
                emaTrendScore = 0,
                vwapScore = 0,
                oiPcrScore = 0,
                volumeScore = 0,
                supportResistanceScore = 0,
                candleConfirmationScore = 0,
                totalScore = 0,
                classification = TradeQualityClassification.AVOID_WAIT,
                scoringReasons = listOf("Stale, delayed or unavailable feed — Score 0 (AVOID / WAIT)."),
                riskWarnings = warnings,
                isDataFresh = false,
                isVolumeAvailable = isVolumeAvailable
            )
        }

        // 1. EMA 9/21 Trend (20 pts)
        val trendExpected = if (isCeDirection) TimeframeTrend.BULLISH else TimeframeTrend.BEARISH
        val trendMatch = primaryTrend15m == trendExpected
        val emaTrendScore = when {
            trendMatch && isEmaAligned -> 20
            trendMatch -> 12
            isEmaAligned -> 10
            else -> 0
        }
        if (emaTrendScore > 0) {
            reasons += "EMA 9/21 Trend ($emaTrendScore/20): ${if (trendMatch) "15m trend aligns with direction" else "Partial EMA momentum"}."
        } else {
            warnings += "EMA Trend (0/20): Trend conflict or sideways movement."
        }

        // 2. VWAP (15 pts)
        val vwapScore = if (isVwapAligned) 15 else 0
        if (vwapScore > 0) {
            reasons += "VWAP Alignment (15/15): Price favorably positioned relative to VWAP."
        } else {
            warnings += "VWAP Alignment (0/15): Price unaligned with VWAP."
        }

        // 3. OI / PCR (20 pts)
        val pcrValid = pcr != null && pcr > 0.0
        val oiPcrScore = when {
            !pcrValid -> 0
            isCeDirection && (pcr ?: 1.0) >= 1.15 && isOiBullishOrBearish -> 20
            !isCeDirection && (pcr ?: 1.0) <= 0.85 && isOiBullishOrBearish -> 20
            pcrValid && isOiBullishOrBearish -> 12
            else -> 0
        }
        if (oiPcrScore > 0) {
            reasons += "OI / PCR Intelligence ($oiPcrScore/20): PCR (${String.format(Locale.US, "%.2f", pcr ?: 1.0)}) & OI buildup confirm setup."
        } else {
            warnings += "OI / PCR Intelligence (0/20): ${if (!pcrValid) "Missing or unconfigured Option Chain OI/PCR data" else "Neutral PCR / OI buildup"}."
        }

        // 4. Volume (15 pts)
        val volumeScore = when {
            !isVolumeAvailable -> 0
            isVolumeAboveAvg -> 15
            else -> 6
        }
        if (isVolumeAvailable && volumeScore > 0) {
            reasons += "Volume ($volumeScore/15): ${if (isVolumeAboveAvg) "Volume exceeds 20-period moving average" else "Positive volume participation"}."
        } else {
            warnings += "Volume (0/15): ${if (!isVolumeAvailable) "Spot Index volume unavailable (Not fabricated)" else "Volume below average"}."
        }

        // 5. Support / Resistance (15 pts)
        val supportResistanceScore = if (isAtSupportOrResistance) 15 else 5
        if (supportResistanceScore > 0) {
            reasons += "Support / Resistance ($supportResistanceScore/15): Favorable breakout or S/R boundary location."
        } else {
            warnings += "Support / Resistance (0/15): Neutral price structure location."
        }

        // 6. Candle Confirmation (15 pts)
        val candleConfirmationScore = if (isConfirmedClose) 15 else 0
        if (candleConfirmationScore > 0) {
            reasons += "Candle Confirmation (15/15): Confirmed closed 3-minute candle verified."
        } else {
            warnings += "Candle Confirmation (0/15): Forming or incomplete candle candle close."
        }

        val totalScore = (emaTrendScore + vwapScore + oiPcrScore + volumeScore +
            supportResistanceScore + candleConfirmationScore).coerceIn(0, 100)

        val classification = when {
            totalScore >= 80 -> TradeQualityClassification.STRONG_SETUP
            totalScore >= 65 -> TradeQualityClassification.MODERATE_SETUP
            else -> TradeQualityClassification.AVOID_WAIT
        }

        return TradeQualityScoreBreakdown(
            emaTrendScore = emaTrendScore,
            vwapScore = vwapScore,
            oiPcrScore = oiPcrScore,
            volumeScore = volumeScore,
            supportResistanceScore = supportResistanceScore,
            candleConfirmationScore = candleConfirmationScore,
            totalScore = totalScore,
            classification = classification,
            scoringReasons = reasons,
            riskWarnings = warnings,
            isDataFresh = isDataFresh,
            isVolumeAvailable = isVolumeAvailable
        )
    }
}
