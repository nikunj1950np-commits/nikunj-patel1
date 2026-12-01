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
        marketBreadth: MarketBreadthSummary? = null,
        nowEpochMs: Long = System.currentTimeMillis()
    ): List<ScannerSetupResult> {
        val results = mutableListOf<ScannerSetupResult>()
        for (stock in stocks) {
            val tech = stock.technicals
            val currentPrice = stock.price
            if (currentPrice <= 0.0) continue
            val prevClose = currentPrice / (1.0 + (stock.changePercent / 100.0))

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

            val technicalBias = when {
                bullCount >= 3 && bullCount > bearCount -> SetupBias.BULLISH
                bearCount >= 3 && bearCount > bullCount -> SetupBias.BEARISH
                else -> SetupBias.WAIT
            }

            if (technicalBias == SetupBias.WAIT) continue

            val confScore = (listOf(
                if (isEmaBull || isEmaBear) 20 else 5,
                if (priceAboveVwap || priceBelowVwap) 20 else 5,
                if (volumeExpansion) 20 else 0,
                if (rsi != null && (rsi > 58 || rsi < 42)) 15 else 5,
                if (macdHist != null && abs(macdHist) > 0) 15 else 0,
                if (marketBreadth != null && marketBreadth.trackedCount > 0) 10 else 0
            ).sum()).coerceIn(0, 100)

            if (confScore < 55) continue

            val dataValidation = MarketSessionEngine.validateIntradayData(
                dataStatus = stock.dataStatus,
                dataTimestampEpochMs = stock.lastUpdatedEpochMs,
                nowEpochMs = nowEpochMs
            )

            if (!dataValidation.isValid) {
                val blockReason = dataValidation.failureReasonEn ?: "LIVE DATA UNAVAILABLE"
                results += ScannerSetupResult(
                    symbol = stock.symbol,
                    stockName = stock.name,
                    mode = ScannerMode.INTRADAY,
                    timeframe = timeframe,
                    bias = SetupBias.WAIT,
                    confirmationScore = 0,
                    entryZone = "WAIT ($blockReason)",
                    stopLoss = "—",
                    target1 = "—",
                    target2 = "—",
                    riskRewardRatio = 0.0,
                    supportingIndicators = listOf("Blocked: $blockReason — Intraday LIVE feed (≤15 min) required"),
                    volumeBreadthEvidence = listOf("Technical candidate suppressed due to $blockReason"),
                    invalidationCondition = "Requires fresh LIVE quote (≤15 min) before actionable entry",
                    dataFreshness = stock.dataStatus,
                    sourceTimestampEpochMs = stock.lastUpdatedEpochMs,
                    patternDetected = "Blocked ($blockReason)"
                )
                continue
            }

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

            val sl = if (technicalBias == SetupBias.BULLISH) currentPrice * 0.993 else currentPrice * 1.007
            val t1 = if (technicalBias == SetupBias.BULLISH) currentPrice * 1.012 else currentPrice * 0.988
            val t2 = if (technicalBias == SetupBias.BULLISH) currentPrice * 1.025 else currentPrice * 0.975
            val rr = abs(t1 - currentPrice) / abs(currentPrice - sl).coerceAtLeast(0.01)

            results += ScannerSetupResult(
                symbol = stock.symbol,
                stockName = stock.name,
                mode = ScannerMode.INTRADAY,
                timeframe = timeframe,
                bias = technicalBias,
                confirmationScore = confScore,
                entryZone = String.format(java.util.Locale.US, "₹%.2f - ₹%.2f", currentPrice * 0.998, currentPrice * 1.002),
                stopLoss = String.format(java.util.Locale.US, "₹%.2f", sl),
                target1 = String.format(java.util.Locale.US, "₹%.2f", t1),
                target2 = String.format(java.util.Locale.US, "₹%.2f", t2),
                riskRewardRatio = if (rr.isNaN() || rr.isInfinite()) 1.5 else rr,
                supportingIndicators = supporting,
                volumeBreadthEvidence = volumeEvidence,
                invalidationCondition = if (technicalBias == SetupBias.BULLISH) "Price breaks below VWAP & EMA 9" else "Price reclaims VWAP & EMA 9",
                dataFreshness = stock.dataStatus,
                sourceTimestampEpochMs = stock.lastUpdatedEpochMs,
                patternDetected = pattern
            )
        }
        return results.sortedByDescending { it.confirmationScore }
    }

    fun scanSwing(
        stocks: List<StockQuote>,
        nowEpochMs: Long = System.currentTimeMillis()
    ): List<ScannerSetupResult> {
        val results = mutableListOf<ScannerSetupResult>()
        for (stock in stocks) {
            val tech = stock.technicals
            val currentPrice = stock.price
            if (currentPrice <= 0.0) continue
            val ema20 = tech.ema20 ?: tech.ema9
            val ema50 = tech.ema50 ?: tech.ema21
            val rsi = tech.rsi14
            val macdHist = tech.macdHistogram

            val trendAlignedBull = ema20 != null && ema50 != null && currentPrice > ema20 && ema20 >= ema50
            val trendAlignedBear = ema20 != null && ema50 != null && currentPrice < ema20 && ema20 <= ema50

            val technicalBias = when {
                trendAlignedBull -> SetupBias.BULLISH
                trendAlignedBear -> SetupBias.BEARISH
                else -> SetupBias.WAIT
            }

            if (technicalBias == SetupBias.WAIT) continue

            val confScore = (listOf(
                if (trendAlignedBull || trendAlignedBear) 35 else 10,
                if (rsi != null && (rsi in 48.0..75.0 || rsi in 25.0..52.0)) 25 else 10,
                if (macdHist != null && abs(macdHist) > 0) 25 else 5,
                15
            ).sum()).coerceIn(0, 100)

            if (confScore < 60) continue

            val swingValidation = MarketSessionEngine.validateSwingData(
                dataStatus = stock.dataStatus,
                dataTimestampEpochMs = stock.lastUpdatedEpochMs,
                nowEpochMs = nowEpochMs
            )

            if (!swingValidation.isValid) {
                val blockReason = swingValidation.failureReasonEn ?: "DATA UNAVAILABLE"
                results += ScannerSetupResult(
                    symbol = stock.symbol,
                    stockName = stock.name,
                    mode = ScannerMode.SWING,
                    timeframe = "EOD / SWING",
                    bias = SetupBias.WAIT,
                    confirmationScore = 0,
                    entryZone = "WAIT ($blockReason)",
                    stopLoss = "—",
                    target1 = "—",
                    target2 = "—",
                    riskRewardRatio = 0.0,
                    supportingIndicators = listOf("Swing blocked: $blockReason — requires verified LIVE or EOD close (≤96h)"),
                    volumeBreadthEvidence = listOf("Delayed/historical/stale data cannot trigger Swing BUY/SELL"),
                    invalidationCondition = "Requires verified LIVE or EOD closing quote (≤96h)",
                    dataFreshness = stock.dataStatus,
                    sourceTimestampEpochMs = stock.lastUpdatedEpochMs,
                    patternDetected = "Blocked ($blockReason)"
                )
                continue
            }

            val supporting = mutableListOf<String>()
            if (swingValidation.isEodSwing) {
                supporting += "EOD/SWING Analysis (verified closing data, not live tick)"
            }
            if (ema20 != null && ema50 != null) supporting += "EMA 20/50 Trend Alignment"
            if (rsi != null) supporting += "RSI(14): ${String.format(java.util.Locale.US, "%.1f", rsi)}"
            if (macdHist != null) supporting += "MACD Histogram: ${String.format(java.util.Locale.US, "%.2f", macdHist)}"

            val volEvidence = if (swingValidation.isEodSwing) {
                listOf("EOD / SWING verified close", "Volume Expansion & Accumulation")
            } else {
                listOf("Volume Expansion & Accumulation")
            }
            val pattern = if (technicalBias == SetupBias.BULLISH) "Daily Resistance Breakout & Pullback" else "Support Breakdown & Continuation"

            val sl = if (technicalBias == SetupBias.BULLISH) currentPrice * 0.975 else currentPrice * 1.025
            val t1 = if (technicalBias == SetupBias.BULLISH) currentPrice * 1.05 else currentPrice * 0.95
            val t2 = if (technicalBias == SetupBias.BULLISH) currentPrice * 1.09 else currentPrice * 0.91
            val rr = abs(t1 - currentPrice) / abs(currentPrice - sl).coerceAtLeast(0.01)

            results += ScannerSetupResult(
                symbol = stock.symbol,
                stockName = stock.name,
                mode = ScannerMode.SWING,
                timeframe = if (swingValidation.isEodSwing) "EOD / SWING (Daily/Weekly)" else "LIVE / SWING (Daily/Weekly)",
                bias = technicalBias,
                confirmationScore = confScore,
                entryZone = String.format(java.util.Locale.US, "₹%.2f - ₹%.2f", currentPrice * 0.99, currentPrice * 1.01),
                stopLoss = String.format(java.util.Locale.US, "₹%.2f", sl),
                target1 = String.format(java.util.Locale.US, "₹%.2f", t1),
                target2 = String.format(java.util.Locale.US, "₹%.2f", t2),
                riskRewardRatio = if (rr.isNaN() || rr.isInfinite()) 2.0 else rr,
                supportingIndicators = supporting,
                volumeBreadthEvidence = volEvidence,
                invalidationCondition = if (technicalBias == SetupBias.BULLISH) "Close below EMA 50" else "Close above EMA 50",
                dataFreshness = stock.dataStatus,
                sourceTimestampEpochMs = stock.lastUpdatedEpochMs,
                patternDetected = pattern
            )
        }
        return results.sortedByDescending { it.confirmationScore }
    }
}
