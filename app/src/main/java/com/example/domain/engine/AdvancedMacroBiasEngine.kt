package com.example.domain.engine

import com.example.domain.model.DataStatus
import com.example.domain.model.FiiDiiFlowData
import com.example.domain.model.MacroQuote
import com.example.domain.model.MarketBreadthSummary
import java.util.Locale
import kotlin.math.abs

enum class MarketBiasDirection { BULLISH, BEARISH, NEUTRAL, WAIT }

data class MarketBiasAssessment(
    val overallBias: MarketBiasDirection,
    val intradayBias: MarketBiasDirection,
    val swingBias: MarketBiasDirection,
    val confidenceScore: Int, // 0 to 100
    val bullishEvidence: List<String>,
    val bearishEvidence: List<String>,
    val macroRiskNotes: List<String>,
    val explanation: String
)

object AdvancedMacroBiasEngine {

    /**
     * Evaluates FII and DII cash net flows and trend.
     */
    fun evaluateFiiDiiFlow(flow: FiiDiiFlowData?): Pair<Int, String> {
        if (flow == null || flow.fiiNetCrore == null) {
            return 0 to "FII/DII data unavailable or unverified."
        }
        val netFii = flow.fiiNetCrore
        val netDii = flow.diiNetCrore ?: 0.0
        val totalNet = netFii + netDii

        val score = when {
            netFii > 2000.0 && totalNet > 1000.0 -> 30
            netFii > 500.0 -> 15
            netFii < -2000.0 && totalNet < -1000.0 -> -30
            netFii < -500.0 -> -15
            else -> 0
        }

        val note = String.format(
            Locale.US,
            "FII Net: ₹%.1f Cr, DII Net: ₹%.1f Cr (%s)",
            netFii,
            netDii,
            flow.statusNote
        )
        return score to note
    }

    /**
     * Evaluates global macro quotes (S&P 500, Nasdaq, DXY, Yield, VIX, Crude, Gold, USD/INR).
     */
    fun evaluateMacroFactors(macros: List<MacroQuote>): Pair<Int, List<String>> {
        var score = 0
        val factors = mutableListOf<String>()

        for (m in macros) {
            val pct = m.changePercent ?: 0.0
            when (m.symbol.uppercase(Locale.US)) {
                "^GSPC", "SPX", "S&P 500" -> {
                    if (pct > 0.5) { score += 10; factors += "S&P 500 positive (+${String.format(Locale.US, "%.2f", pct)}%)" }
                    else if (pct < -0.5) { score -= 10; factors += "S&P 500 negative (${String.format(Locale.US, "%.2f", pct)}%)" }
                }
                "^IXIC", "NASDAQ" -> {
                    if (pct > 0.7) { score += 10; factors += "Nasdaq positive (+${String.format(Locale.US, "%.2f", pct)}%)" }
                    else if (pct < -0.7) { score -= 10; factors += "Nasdaq negative (${String.format(Locale.US, "%.2f", pct)}%)" }
                }
                "INDIAVIX", "^INDIAVIX" -> {
                    val vixVal = m.price ?: 14.0
                    if (vixVal < 13.0) { score += 10; factors += "India VIX low & calm (${String.format(Locale.US, "%.2f", vixVal)})" }
                    else if (vixVal > 18.0) { score -= 15; factors += "India VIX elevated & volatile (${String.format(Locale.US, "%.2f", vixVal)})" }
                }
                "US10Y", "^TNX" -> {
                    if (pct > 1.0) { score -= 10; factors += "US 10Y Treasury Yield spiking (${String.format(Locale.US, "%.2f", pct)}%)" }
                    else if (pct < -1.0) { score += 10; factors += "US 10Y Treasury Yield softening (${String.format(Locale.US, "%.2f", pct)}%)" }
                }
                "CRUDE", "BZ=F" -> {
                    if (pct > 2.0) { score -= 10; factors += "Crude Oil surging (+${String.format(Locale.US, "%.2f", pct)}%) - Inflation headwind" }
                }
            }
        }
        return score to factors
    }

    /**
     * Computes comprehensive Market Bias Assessment combining Macro, FII/DII, Breadth, and VIX.
     */
    fun computeMarketBias(
        fiiFlow: FiiDiiFlowData?,
        macros: List<MacroQuote>,
        breadth: MarketBreadthSummary?
    ): MarketBiasAssessment {
        val (fiiScore, fiiNote) = evaluateFiiDiiFlow(fiiFlow)
        val (macroScore, macroFactors) = evaluateMacroFactors(macros)

        var breadthScore = 0
        val bullish = mutableListOf<String>()
        val bearish = mutableListOf<String>()
        val macroRisks = mutableListOf<String>()

        bullish += fiiNote
        bullish += macroFactors

        if (breadth != null) {
            if (breadth.advancingPct >= 60.0) {
                breadthScore += 25
                bullish += "Strong Market Breadth: ${breadth.advancing} Adv / ${breadth.declining} Dec (${String.format(Locale.US, "%.1f", breadth.advancingPct)}%)"
            } else if (breadth.decliningPct >= 60.0) {
                breadthScore -= 25
                bearish += "Weak Market Breadth: ${breadth.declining} Dec / ${breadth.advancing} Adv (${String.format(Locale.US, "%.1f", breadth.decliningPct)}%)"
            } else {
                macroRisks += "Balanced Market Breadth (Neutral zone)"
            }
        }

        val totalScore = fiiScore + macroScore + breadthScore
        val confidence = (abs(totalScore) * 1.5 + 40.0).toInt().coerceIn(30, 95)

        val overall = when {
            totalScore >= 20 -> MarketBiasDirection.BULLISH
            totalScore <= -20 -> MarketBiasDirection.BEARISH
            abs(totalScore) <= 10 -> MarketBiasDirection.NEUTRAL
            else -> MarketBiasDirection.WAIT
        }

        val explanation = when (overall) {
            MarketBiasDirection.BULLISH -> "Macroeconomic factors, institutional flows, and breadth show positive alignment."
            MarketBiasDirection.BEARISH -> "Selling pressure, weak breadth, or macro headwinds dominate sentiment."
            MarketBiasDirection.NEUTRAL -> "Mixed or conflicting macro signals. Market consolidating."
            MarketBiasDirection.WAIT -> "Insufficient directional clarity. WAIT / NO TRADE recommended."
        }

        return MarketBiasAssessment(
            overallBias = overall,
            intradayBias = if (abs(breadthScore) >= 20) overall else MarketBiasDirection.NEUTRAL,
            swingBias = if (abs(fiiScore) >= 15) overall else MarketBiasDirection.NEUTRAL,
            confidenceScore = confidence,
            bullishEvidence = bullish,
            bearishEvidence = bearish,
            macroRiskNotes = macroRisks,
            explanation = explanation
        )
    }
}
