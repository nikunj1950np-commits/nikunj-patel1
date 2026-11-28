package com.example.domain.engine

import com.example.domain.model.BacktestValidationResult
import com.example.domain.model.OptionDecisionAction
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs

/**
 * Module 8 Engine: Strictly Out-of-Sample Walk-Forward Historical Backtesting & Model Validation.
 *
 * ZERO LOOK-AHEAD BIAS:
 * At each historical trading day t (starting from warmup index 35), only candles [0..t]
 * are used to compute EMA 9, EMA 21, RSI 14, MACD, and Volume to produce a directional prediction
 * and BUY CE / BUY PE / WAIT decision. The outcome is then evaluated strictly on unseen bar t+1.
 *
 * Includes estimated brokerage + STT + slippage cost deduction (0.12% per round-trip trade).
 * Never displays a confidence % unless at least MIN_VALIDATION_OBSERVATIONS (30) exist.
 */
object BacktestValidationEngine {

    private const val WARMUP_BARS = 35
    private const val MIN_VALIDATION_OBSERVATIONS = 30
    private const val SIDEWAYS_THRESHOLD_PCT = 0.35
    private const val ESTIMATED_ROUND_TRIP_COST_PCT = 0.12

    fun runOutOfSampleBacktest(
        instrument: String,
        dailyBars: List<OhlcvBar>
    ): BacktestValidationResult {
        if (dailyBars.size <= WARMUP_BARS + 2) {
            return BacktestValidationResult(
                instrument = instrument,
                testedStartDate = "N/A",
                testedEndDate = "N/A",
                totalObservations = 0,
                hasSufficientValidationData = false,
                overallPredictionAccuracyPct = null,
                bullishAccuracyPct = null,
                bearishAccuracyPct = null,
                sidewaysAccuracyPct = null,
                buyCeSignalsCount = 0,
                buyCeWinRatePct = null,
                buyPeSignalsCount = 0,
                buyPeWinRatePct = null,
                waitFrequencyPct = 100.0,
                historicalWinRatePct = null,
                averageRiskReward = null,
                maxDrawdownPct = null,
                netReturnAfterCostsPct = null,
                estimatedCostPerTradePct = ESTIMATED_ROUND_TRIP_COST_PCT,
                methodologyNote = "Need at least ${WARMUP_BARS + MIN_VALIDATION_OBSERVATIONS} historical daily candles to run out-of-sample validation.",
                disclaimer = "Backtested historical results do NOT guarantee future live trading performance."
            )
        }

        val totalObs = dailyBars.size - WARMUP_BARS - 1
        var correctPreds = 0
        var bullPreds = 0
        var bullCorrect = 0
        var bearPreds = 0
        var bearCorrect = 0
        var sidePreds = 0
        var sideCorrect = 0

        var buyCeCount = 0
        var buyCeWins = 0
        var buyPeCount = 0
        var buyPeWins = 0
        var waitCount = 0

        val winningReturns = mutableListOf<Double>()
        val losingReturns = mutableListOf<Double>()
        var equity = 100.0
        var peakEquity = 100.0
        var maxDrawdownPct = 0.0

        // Walk-forward loop: strictly observe bars[0..t], evaluate on unseen bar[t+1]
        for (t in WARMUP_BARS until (dailyBars.size - 1)) {
            val window = dailyBars.subList(0, t + 1)
            val closes = window.map { it.close }
            val ema9 = TechnicalIndicatorEngine.calculateEma(closes, 9) ?: continue
            val ema21 = TechnicalIndicatorEngine.calculateEma(closes, 21) ?: continue
            val rsi = TechnicalIndicatorEngine.calculateRsi(closes, 14) ?: continue
            val macd = TechnicalIndicatorEngine.calculateMacd(closes) ?: continue
            val currBar = window.last()
            val nextBar = dailyBars[t + 1]

            val nextRetPct = if (currBar.close > 0.0) {
                ((nextBar.close - currBar.close) / currBar.close) * 100.0
            } else 0.0

            val actualDir = when {
                nextRetPct > SIDEWAYS_THRESHOLD_PCT -> 1
                nextRetPct < -SIDEWAYS_THRESHOLD_PCT -> -1
                else -> 0
            }

            // Purely causal prediction using only bar[0..t]
            val predictedDir = when {
                ema9 > ema21 && rsi > 54.0 && macd.histogram > 0.0 -> 1
                ema9 < ema21 && rsi < 46.0 && macd.histogram < 0.0 -> -1
                else -> 0
            }

            if (predictedDir == actualDir) correctPreds++
            when (predictedDir) {
                1 -> {
                    bullPreds++
                    if (actualDir == 1 || nextRetPct > 0.0) bullCorrect++
                }
                -1 -> {
                    bearPreds++
                    if (actualDir == -1 || nextRetPct < 0.0) bearCorrect++
                }
                else -> {
                    sidePreds++
                    if (abs(nextRetPct) <= SIDEWAYS_THRESHOLD_PCT * 1.5) sideCorrect++
                }
            }

            // Strict BUY CE / BUY PE / WAIT decision check (using bar[0..t] only)
            val action = when {
                ema9 > ema21 && rsi > 56.0 && macd.histogram > 0.0 && currBar.close > ema9 -> OptionDecisionAction.BUY_CE
                ema9 < ema21 && rsi < 44.0 && macd.histogram < 0.0 && currBar.close < ema9 -> OptionDecisionAction.BUY_PE
                else -> OptionDecisionAction.WAIT
            }

            when (action) {
                OptionDecisionAction.BUY_CE -> {
                    buyCeCount++
                    val netTradePct = nextRetPct - ESTIMATED_ROUND_TRIP_COST_PCT
                    if (netTradePct > 0.0) {
                        buyCeWins++
                        winningReturns += netTradePct
                    } else {
                        losingReturns += abs(netTradePct)
                    }
                    equity *= (1.0 + netTradePct / 100.0)
                }
                OptionDecisionAction.BUY_PE -> {
                    buyPeCount++
                    val netTradePct = (-nextRetPct) - ESTIMATED_ROUND_TRIP_COST_PCT
                    if (netTradePct > 0.0) {
                        buyPeWins++
                        winningReturns += netTradePct
                    } else {
                        losingReturns += abs(netTradePct)
                    }
                    equity *= (1.0 + netTradePct / 100.0)
                }
                OptionDecisionAction.WAIT -> {
                    waitCount++
                }
            }

            if (equity > peakEquity) peakEquity = equity
            val dd = if (peakEquity > 0.0) ((peakEquity - equity) / peakEquity) * 100.0 else 0.0
            if (dd > maxDrawdownPct) maxDrawdownPct = dd
        }

        val sufficient = totalObs >= MIN_VALIDATION_OBSERVATIONS
        val totalTrades = buyCeCount + buyPeCount
        val totalWins = buyCeWins + buyPeWins
        val avgWin = winningReturns.takeIf { it.isNotEmpty() }?.average()
        val avgLoss = losingReturns.takeIf { it.isNotEmpty() }?.average()
        val avgRR = if (avgWin != null && avgLoss != null && avgLoss > 0.0) avgWin / avgLoss else null

        val startDate = formatDate(dailyBars[WARMUP_BARS].timestampSec * 1000L)
        val endDate = formatDate(dailyBars.last().timestampSec * 1000L)

        return BacktestValidationResult(
            instrument = instrument,
            testedStartDate = startDate,
            testedEndDate = endDate,
            totalObservations = totalObs,
            hasSufficientValidationData = sufficient,
            overallPredictionAccuracyPct = if (sufficient && totalObs > 0) (correctPreds * 100.0) / totalObs else null,
            bullishAccuracyPct = if (sufficient && bullPreds > 0) (bullCorrect * 100.0) / bullPreds else null,
            bearishAccuracyPct = if (sufficient && bearPreds > 0) (bearCorrect * 100.0) / bearPreds else null,
            sidewaysAccuracyPct = if (sufficient && sidePreds > 0) (sideCorrect * 100.0) / sidePreds else null,
            buyCeSignalsCount = buyCeCount,
            buyCeWinRatePct = if (sufficient && buyCeCount > 0) (buyCeWins * 100.0) / buyCeCount else null,
            buyPeSignalsCount = buyPeCount,
            buyPeWinRatePct = if (sufficient && buyPeCount > 0) (buyPeWins * 100.0) / buyPeCount else null,
            waitFrequencyPct = if (totalObs > 0) (waitCount * 100.0) / totalObs else 100.0,
            historicalWinRatePct = if (sufficient && totalTrades > 0) (totalWins * 100.0) / totalTrades else null,
            averageRiskReward = if (sufficient) avgRR else null,
            maxDrawdownPct = if (sufficient) maxDrawdownPct else null,
            netReturnAfterCostsPct = if (sufficient) (equity - 100.0) else null,
            estimatedCostPerTradePct = ESTIMATED_ROUND_TRIP_COST_PCT,
            methodologyNote = "Out-of-sample walk-forward validation on $totalObs real daily sessions ($startDate to $endDate). Zero look-ahead bias; $ESTIMATED_ROUND_TRIP_COST_PCT% round-trip cost deducted per simulated index signal.",
            disclaimer = "IMPORTANT: Historical backtested index simulation ≠ live options trading performance. Option Greeks, theta decay, IV crush, and slippage are not included."
        )
    }

    private fun formatDate(epochMs: Long): String {
        val fmt = SimpleDateFormat("dd MMM yyyy", Locale.US)
        fmt.timeZone = TimeZone.getTimeZone("Asia/Kolkata")
        return fmt.format(Date(epochMs))
    }
}
