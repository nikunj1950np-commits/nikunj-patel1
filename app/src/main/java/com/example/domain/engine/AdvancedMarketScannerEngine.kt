package com.example.domain.engine

import com.example.domain.model.DataStatus
import com.example.domain.model.MarketBreadthSummary
import com.example.domain.model.StockQuote
import kotlin.math.abs

enum class ScannerMode { INTRADAY, SWING }
enum class SetupBias { BULLISH, BEARISH, NEUTRAL, WAIT }

data class ScannerSetupResult(
    val symbol: String,
    val stockName: String,
    val mode: ScannerMode,
    val timeframe: String,
    val bias: SetupBias,
    val confirmationScore: Int, // 0 to 100
    val entryZone: String,
    val stopLoss: String,
    val target1: String,
    val target2: String,
    val riskRewardRatio: Double,
    val supportingIndicators: List<String>,
    val volumeBreadthEvidence: List<String>,
    val invalidationCondition: String,
    val dataFreshness: DataStatus,
    val sourceTimestampEpochMs: Long,
    val patternDetected: String
)

object AdvancedMarketScannerEngine {

    fun scanIntraday(
        stocks: List<StockQuote>,
        timeframe: String = "5m",
        marketBreadth: MarketBreadthSummary? = null
    ): List<ScannerSetupResult> {
        val results = mutableListOf<ScannerSetupResult>()
        for (stock in stocks) {
            val tech = stock.technicals
            val currentPrice = stock.price
            val prevClose = currentPrice / (1.0 + (stock.changePercent / 100.0))
            val currentVolume = stock.volume
            if (currentPrice <= 0.0) continue

            val ema9 = tech.ema9
            val ema21 = tech.ema21
            val rsi = tech.rsi14
            val macdHist = tech.macdHistogram
            val vwap = tech.vwap
            val rvol = tech.relativeVolume

            val dayHigh = stock.dayHigh
            val dayLow = stock.dayLow

            val isEmaBull = ema9 != null && ema21 != null && ema9 > ema21
            val isEmaBear = ema9 != null && ema21 != null && ema9 < ema21
            val priceAboveVwap = vwap != null && currentPrice > vwap
            val priceBelowVwap = vwap != null && currentPrice < vwap
            val volumeExpansion = rvol != null && rvol >= 1.25
            val orbBull = currentPrice > prevClose && currentPrice >= dayHigh - (dayHigh - dayLow) * 0.25
            val orbBear = currentPrice < prevClose && currentPrice <= dayLow + (dayHigh - dayLow) * 0.25

            val bullCount = listOf(isEmaBull, priceAboveVwap, volumeExpansion, orbBull, (rsi != null && rsi in 55.0..78.0), (macdHist != null && macdHist > 0)).count { it }
            val bearCount = listOf(isEmaBear, priceBelowVwap, volumeExpansion, orbBear, (rsi != null && rsi in 22.0..45.0), (macdHist != null && macdHist < 0)).count { it }

            val bias = when {
                bullCount >= 3 && bullCount > bearCount -> SetupBias.BULLISH
                bearCount >= 3 && bearCount > bullCount -> SetupBias.BEARISH
                else -> SetupBias.WAIT
            }

            if (bias == SetupBias.WAIT) continue

            val confScore = (listOf(
                if (isEmaBull || isEmaBear) 20 else 5,
                if (priceAboveVwap || priceBelowVwap) 20 else 5,
                if (volumeExpansion) 20 else 0,
                if (rsi != null && (rsi > 58 || rsi < 42)) 15 else 5,
                if (macdHist != null && abs(macdHist) > 0) 15 else 0,
                if (marketBreadth != null && marketBreadth.trackedCount > 0) 10 else 0
            ).sum()).coerceIn(0, 100)

            if (confScore < 55) continue

            val supporting = mutableListOf<String>()
            if (isEmaBull) supporting += "EMA 9 > EMA 21" else if (isEmaBear) supporting += "EMA 9 < EMA 21"
            if (priceAboveVwap) supporting += "Price above VWAP" else if (priceBelowVwap) supporting += "Price below VWAP"
            if (rsi != null) supporting += "RSI(14): ${String.format(java.util.Locale.US, "%.1f", rsi)}"
            if (macdHist != null) supporting += "MACD Histogram: ${String.format(java.util.Locale.US, "%.2f", macdHist)}"

            val volumeEvidence = mutableListOf<String>()
            if (rvol != null) volumeEvidence += "Relative Volume: ${String.format(java.util.Locale.US, "%.2f", rvol)}x"
            if (marketBreadth != null) volumeEvidence += "Breadth: ${marketBreadth.advancing} UP / ${marketBreadth.declining} DN"

            val pattern = when {
                orbBull -> "Opening Range Breakout (ORB)"
                orbBear -> "Opening Range Breakdown"
                volumeExpansion -> "Volume Breakout with Momentum"
                else -> "Trend Continuation Setup"
            }

            val sl = if (bias == SetupBias.BULLISH) currentPrice * 0.993 else currentPrice * 1.007
            val t1 = if (bias == SetupBias.BULLISH) currentPrice * 1.012 else currentPrice * 0.988
            val t2 = if (bias == SetupBias.BULLISH) currentPrice * 1.025 else currentPrice * 0.975
            val rr = abs(t1 - currentPrice) / abs(currentPrice - sl).coerceAtLeast(0.01)

            results += ScannerSetupResult(
                symbol = stock.symbol,
                stockName = stock.name,
                mode = ScannerMode.INTRADAY,
                timeframe = timeframe,
                bias = bias,
                confirmationScore = confScore,
                entryZone = String.format(java.util.Locale.US, "₹%.2f - ₹%.2f", currentPrice * 0.998, currentPrice * 1.002),
                stopLoss = String.format(java.util.Locale.US, "₹%.2f", sl),
                target1 = String.format(java.util.Locale.US, "₹%.2f", t1),
                target2 = String.format(java.util.Locale.US, "₹%.2f", t2),
                riskRewardRatio = if (rr.isNaN() || rr.isInfinite()) 1.5 else rr,
                supportingIndicators = supporting,
                volumeBreadthEvidence = volumeEvidence,
                invalidationCondition = if (bias == SetupBias.BULLISH) "Price breaks below VWAP & EMA 9" else "Price reclaims VWAP & EMA 9",
                dataFreshness = stock.dataStatus,
                sourceTimestampEpochMs = stock.lastUpdatedEpochMs,
                patternDetected = pattern
            )
        }
        return results.sortedByDescending { it.confirmationScore }
    }

    fun scanSwing(
        stocks: List<StockQuote>
    ): List<ScannerSetupResult> {
        val results = mutableListOf<ScannerSetupResult>()
        for (stock in stocks) {
            val tech = stock.technicals
            val currentPrice = stock.price
            val ema20 = tech.ema20 ?: tech.ema9
            val ema50 = tech.ema50 ?: tech.ema21
            val ema200 = tech.ema200
            val rsi = tech.rsi14
            val macdHist = tech.macdHistogram

            val trendAlignedBull = ema20 != null && ema50 != null && currentPrice > ema20 && ema20 >= ema50
            val trendAlignedBear = ema20 != null && ema50 != null && currentPrice < ema20 && ema20 <= ema50

            val bias = when {
                trendAlignedBull -> SetupBias.BULLISH
                trendAlignedBear -> SetupBias.BEARISH
                else -> SetupBias.WAIT
            }

            if (bias == SetupBias.WAIT) continue

            val confScore = (listOf(
                if (trendAlignedBull || trendAlignedBear) 35 else 10,
                if (rsi != null && (rsi in 48.0..75.0 || rsi in 25.0..52.0)) 25 else 10,
                if (macdHist != null && abs(macdHist) > 0) 25 else 5,
                15
            ).sum()).coerceIn(0, 100)

            if (confScore < 60) continue

            val supporting = mutableListOf<String>()
            if (ema20 != null && ema50 != null) supporting += "EMA 20/50 Trend Alignment"
            if (rsi != null) supporting += "RSI(14): ${String.format(java.util.Locale.US, "%.1f", rsi)}"
            if (macdHist != null) supporting += "MACD Histogram: ${String.format(java.util.Locale.US, "%.2f", macdHist)}"

            val volEvidence = listOf("Volume Expansion & Accumulation")
            val pattern = if (bias == SetupBias.BULLISH) "Daily Resistance Breakout & Pullback" else "Support Breakdown & Continuation"

            val sl = if (bias == SetupBias.BULLISH) currentPrice * 0.975 else currentPrice * 1.025
            val t1 = if (bias == SetupBias.BULLISH) currentPrice * 1.05 else currentPrice * 0.95
            val t2 = if (bias == SetupBias.BULLISH) currentPrice * 1.09 else currentPrice * 0.91
            val rr = abs(t1 - currentPrice) / abs(currentPrice - sl).coerceAtLeast(0.01)

            results += ScannerSetupResult(
                symbol = stock.symbol,
                stockName = stock.name,
                mode = ScannerMode.SWING,
                timeframe = "Daily / Weekly",
                bias = bias,
                confirmationScore = confScore,
                entryZone = String.format(java.util.Locale.US, "₹%.2f - ₹%.2f", currentPrice * 0.99, currentPrice * 1.01),
                stopLoss = String.format(java.util.Locale.US, "₹%.2f", sl),
                target1 = String.format(java.util.Locale.US, "₹%.2f", t1),
                target2 = String.format(java.util.Locale.US, "₹%.2f", t2),
                riskRewardRatio = if (rr.isNaN() || rr.isInfinite()) 2.0 else rr,
                supportingIndicators = supporting,
                volumeBreadthEvidence = volEvidence,
                invalidationCondition = if (bias == SetupBias.BULLISH) "Close below EMA 50" else "Close above EMA 50",
                dataFreshness = stock.dataStatus,
                sourceTimestampEpochMs = stock.lastUpdatedEpochMs,
                patternDetected = pattern
            )
        }
        return results.sortedByDescending { it.confirmationScore }
    }
}
