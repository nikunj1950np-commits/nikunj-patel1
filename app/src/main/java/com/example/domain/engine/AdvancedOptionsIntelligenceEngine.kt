package com.example.domain.engine

import com.example.domain.model.DataStatus
import com.example.domain.model.OptionBuildupType
import com.example.domain.model.OptionChainStrikeRow
import com.example.domain.model.StockTechnicals
import java.util.Locale
import kotlin.math.abs

enum class OptionActionRecommendation { BUY_CE, BUY_PE, WAIT }

data class OptionsAnalysisSummary(
    val symbol: String,
    val spotPrice: Double,
    val pcr: Double?,
    val maxPainStrike: Double?,
    val highestCallOiStrike: Double,
    val highestPutOiStrike: Double,
    val supportZone: String,
    val resistanceZone: String,
    val recommendation: OptionActionRecommendation,
    val confidenceScore: Int, // 0 to 100
    val supportingReasons: List<String>,
    val riskWarnings: List<String>,
    val daysToExpiry: Double?,
    val expiryRiskNote: String
)

object AdvancedOptionsIntelligenceEngine {

    /**
     * Strictly computes option buildup from price change AND change in OI together.
     * Price UP + OI UP = Long Buildup
     * Price DOWN + OI UP = Short Buildup
     * Price UP + OI DOWN = Short Covering
     * Price DOWN + OI DOWN = Long Unwinding
     */
    fun classifyBuildup(priceChange: Double?, changeInOi: Long?): OptionBuildupType {
        val pChg = priceChange ?: 0.0
        val oiChg = changeInOi ?: 0L
        return when {
            pChg > 0.0 && oiChg > 0L -> OptionBuildupType.LONG_BUILDUP
            pChg < 0.0 && oiChg > 0L -> OptionBuildupType.SHORT_BUILDUP
            pChg > 0.0 && oiChg < 0L -> OptionBuildupType.SHORT_COVERING
            pChg < 0.0 && oiChg < 0L -> OptionBuildupType.LONG_UNWINDING
            else -> OptionBuildupType.NEUTRAL
        }
    }

    /**
     * Calculates Put-Call Ratio (PCR) from total Put OI and Call OI across strike rows.
     * Returns null if rows are empty, any individual OI is negative, or total CE/PE OI is zero or missing.
     */
    fun calculatePcr(rows: List<OptionChainStrikeRow>): Double? {
        if (rows.isEmpty()) return null
        var totalPutOi = 0.0
        var totalCallOi = 0.0
        var hasCallOi = false
        var hasPutOi = false
        for (row in rows) {
            val ceOi = row.ceOi
            val peOi = row.peOi
            if (ceOi != null) {
                if (ceOi < 0L) return null
                totalCallOi += ceOi.toDouble()
                hasCallOi = true
            }
            if (peOi != null) {
                if (peOi < 0L) return null
                totalPutOi += peOi.toDouble()
                hasPutOi = true
            }
        }
        if (!hasCallOi || !hasPutOi || totalCallOi <= 0.0 || totalPutOi <= 0.0) return null
        val pcr = totalPutOi / totalCallOi
        return if (pcr.isFinite() && pcr > 0.0) pcr else null
    }

    /**
     * Calculates Max Pain strike: the strike price where option buyers lose the maximum amount (or sellers pay out least).
     * Returns null if rows are empty, any strike/OI is invalid or negative, or total valid CE/PE OI is zero/missing.
     */
    fun calculateMaxPain(rows: List<OptionChainStrikeRow>): Double? {
        if (rows.isEmpty()) return null
        var totalCeOi = 0L
        var totalPeOi = 0L
        for (row in rows) {
            if (!row.strikePrice.isFinite() || row.strikePrice <= 0.0) return null
            val ceOi = row.ceOi
            val peOi = row.peOi
            if (ceOi != null) {
                if (ceOi < 0L) return null
                totalCeOi += ceOi
            }
            if (peOi != null) {
                if (peOi < 0L) return null
                totalPeOi += peOi
            }
        }
        if (totalCeOi <= 0L || totalPeOi <= 0L) return null
        var minPain = Double.MAX_VALUE
        var maxPainStrike: Double? = null

        for (candidate in rows) {
            val expiryPrice = candidate.strikePrice
            var totalPain = 0.0
            for (row in rows) {
                val ceOi = (row.ceOi ?: 0L).toDouble()
                val peOi = (row.peOi ?: 0L).toDouble()
                // Call buyer pain if expiry > strike
                if (expiryPrice > row.strikePrice) {
                    totalPain += ceOi * (expiryPrice - row.strikePrice)
                }
                // Put buyer pain if expiry < strike
                if (expiryPrice < row.strikePrice) {
                    totalPain += peOi * (row.strikePrice - expiryPrice)
                }
            }
            if (totalPain < minPain) {
                minPain = totalPain
                maxPainStrike = expiryPrice
            }
        }
        return maxPainStrike
    }

    /**
     * Analyzes options chain, underlying technicals, and expiry details to generate robust CE/PE recommendations.
     * Strictly fails closed whenever intraday LIVE data validation fails or spot/rows are missing.
     */
    fun analyzeOptionsIntelligence(
        symbol: String,
        spotPrice: Double,
        rows: List<OptionChainStrikeRow>,
        technicals: StockTechnicals?,
        expiryDateStr: String?,
        dataStatus: DataStatus = DataStatus.UNAVAILABLE,
        dataTimestampEpochMs: Long = 0L,
        nowEpochMs: Long = System.currentTimeMillis()
    ): OptionsAnalysisSummary {
        val dataValidation = MarketSessionEngine.validateIntradayData(
            dataStatus = dataStatus,
            dataTimestampEpochMs = dataTimestampEpochMs,
            nowEpochMs = nowEpochMs
        )
        val isDataValid = dataValidation.isValid && spotPrice > 0.0 && rows.isNotEmpty()

        val pcr = if (isDataValid) calculatePcr(rows) else null
        val maxPain = if (isDataValid) calculateMaxPain(rows) else null

        var highestCallOi = 0L
        var highestCallStrike = spotPrice
        var highestPutOi = 0L
        var highestPutStrike = spotPrice

        if (isDataValid) {
            for (row in rows) {
                val ceOi = row.ceOi ?: 0L
                val peOi = row.peOi ?: 0L
                if (ceOi > highestCallOi) {
                    highestCallOi = ceOi
                    highestCallStrike = row.strikePrice
                }
                if (peOi > highestPutOi) {
                    highestPutOi = peOi
                    highestPutStrike = row.strikePrice
                }
            }
        }

        val supportZone = if (isDataValid && highestPutOi > 0L) {
            "₹${highestPutStrike.toInt()} - ₹${(highestPutStrike * 0.99).toInt()}"
        } else {
            "UNAVAILABLE"
        }
        val resistanceZone = if (isDataValid && highestCallOi > 0L) {
            "₹${highestCallStrike.toInt()} - ₹${(highestCallStrike * 1.01).toInt()}"
        } else {
            "UNAVAILABLE"
        }

        val tYears = OptionsAnalyticsEngine.parseNseExpiryToYears(expiryDateStr, nowEpochMs)
        val daysToExpiry = tYears?.let { it * 365.0 }

        val reasons = mutableListOf<String>()
        val risks = mutableListOf<String>()

        var bullScore = 0
        var bearScore = 0

        if (isDataValid) {
            // PCR confirmation
            if (pcr != null) {
                if (pcr > 1.15) {
                    bullScore += 25
                    reasons += "Put-Call Ratio (PCR) is bullish at ${String.format(Locale.US, "%.2f", pcr)}"
                } else if (pcr < 0.85) {
                    bearScore += 25
                    reasons += "Put-Call Ratio (PCR) is bearish at ${String.format(Locale.US, "%.2f", pcr)}"
                } else {
                    reasons += "PCR is neutral at ${String.format(Locale.US, "%.2f", pcr)}"
                }
            } else {
                reasons += "PCR unavailable (insufficient, zero, or invalid CE/PE OI)"
            }

            // Underlying trend confirmation
            if (technicals != null) {
                if (technicals.rsi14 != null) {
                    if (technicals.rsi14 > 55.0) {
                        bullScore += 20
                        reasons += "RSI(14) momentum is positive (${String.format(Locale.US, "%.1f", technicals.rsi14)})"
                    } else if (technicals.rsi14 < 45.0) {
                        bearScore += 20
                        reasons += "RSI(14) momentum is negative (${String.format(Locale.US, "%.1f", technicals.rsi14)})"
                    }
                }
                if (technicals.ema9 != null && technicals.ema21 != null) {
                    if (technicals.ema9 > technicals.ema21) {
                        bullScore += 20
                        reasons += "EMA 9 above EMA 21 trend alignment"
                    } else {
                        bearScore += 20
                        reasons += "EMA 9 below EMA 21 trend alignment"
                    }
                }
                if (technicals.vwap != null) {
                    if (spotPrice > technicals.vwap) {
                        bullScore += 15
                        reasons += "Spot price trading above VWAP"
                    } else {
                        bearScore += 15
                        reasons += "Spot price trading below VWAP"
                    }
                }
            }
        }

        // Expiry risk warnings
        val expiryRiskNote: String
        if (daysToExpiry != null) {
            if (daysToExpiry <= 1.0) {
                risks += "EXPIRY DAY HIGH THETA DECAY RISK: Rapid option premium erosion expected."
                expiryRiskNote = "Expiry Day (< 24h remaining): Extreme theta decay."
            } else if (daysToExpiry <= 3.0) {
                risks += "Near expiry (< 3 days): High gamma and theta sensitivity."
                expiryRiskNote = "Near Expiry (3 days remaining): Moderate theta decay."
            } else {
                expiryRiskNote = "Standard Expiry (${String.format(Locale.US, "%.1f", daysToExpiry)} days remaining)."
            }
        } else {
            expiryRiskNote = "Expiry date unparseable or expired."
        }

        val rawScore = maxOf(bullScore, bearScore)
        val recommendation: OptionActionRecommendation
        val totalScore: Int

        if (!isDataValid) {
            val blockReason = when {
                !dataValidation.isValid -> dataValidation.failureReasonEn ?: dataStatus.labelEn
                spotPrice <= 0.0 -> "INVALID SPOT PRICE"
                else -> "EMPTY OPTION CHAIN"
            }
            recommendation = OptionActionRecommendation.WAIT
            totalScore = 0
            risks += "$blockReason — directional options signal blocked until fresh LIVE feed (≤15 min)."
            reasons += "Blocked ($blockReason) — WAIT / NO TRADE."
        } else {
            recommendation = when {
                bullScore >= 50 && bullScore > bearScore + 10 -> OptionActionRecommendation.BUY_CE
                bearScore >= 50 && bearScore > bullScore + 10 -> OptionActionRecommendation.BUY_PE
                else -> OptionActionRecommendation.WAIT
            }
            totalScore = rawScore
            if (recommendation == OptionActionRecommendation.WAIT) {
                reasons += "Insufficient directional confirmation across options chain and underlying indicators. WAIT / NO TRADE."
            }
        }

        return OptionsAnalysisSummary(
            symbol = symbol,
            spotPrice = spotPrice,
            pcr = pcr,
            maxPainStrike = maxPain,
            highestCallOiStrike = highestCallStrike,
            highestPutOiStrike = highestPutStrike,
            supportZone = supportZone,
            resistanceZone = resistanceZone,
            recommendation = recommendation,
            confidenceScore = totalScore.coerceIn(0, 100),
            supportingReasons = reasons,
            riskWarnings = risks,
            daysToExpiry = daysToExpiry,
            expiryRiskNote = expiryRiskNote
        )
    }
}
