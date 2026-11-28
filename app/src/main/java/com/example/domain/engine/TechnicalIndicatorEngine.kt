package com.example.domain.engine

import com.example.domain.model.StockTechnicals
import kotlin.math.abs

data class OhlcvBar(
    val timestampSec: Long,
    val open: Double,
    val high: Double,
    val low: Double,
    val close: Double,
    val volume: Long
)

/**
 * Pure Kotlin quantitative indicator engine computing EMA 9, EMA 21, RSI (14),
 * MACD (12, 26, 9), intraday VWAP, and Relative Volume from real market OHLCV candles.
 */
object TechnicalIndicatorEngine {

    fun calculateEmaSeries(closes: List<Double>, period: Int): List<Double> {
        if (closes.size < period || period <= 0) return emptyList()
        val multiplier = 2.0 / (period + 1.0)
        val result = ArrayList<Double>(closes.size)
        var ema = closes.take(period).average()
        repeat(period - 1) { result.add(Double.NaN) }
        result.add(ema)
        for (i in period until closes.size) {
            ema = (closes[i] - ema) * multiplier + ema
            result.add(ema)
        }
        return result
    }

    fun calculateEma(closes: List<Double>, period: Int): Double? {
        val series = calculateEmaSeries(closes, period)
        return series.lastOrNull()?.takeIf { !it.isNaN() }
    }

    fun calculateRsi(closes: List<Double>, period: Int = 14): Double? {
        if (closes.size <= period) return null
        var gainSum = 0.0
        var lossSum = 0.0
        for (i in 1..period) {
            val delta = closes[i] - closes[i - 1]
            if (delta >= 0) gainSum += delta else lossSum += abs(delta)
        }
        var avgGain = gainSum / period
        var avgLoss = lossSum / period
        for (i in (period + 1) until closes.size) {
            val delta = closes[i] - closes[i - 1]
            val gain = if (delta > 0) delta else 0.0
            val loss = if (delta < 0) abs(delta) else 0.0
            avgGain = (avgGain * (period - 1) + gain) / period
            avgLoss = (avgLoss * (period - 1) + loss) / period
        }
        if (avgLoss == 0.0) return 100.0
        val rs = avgGain / avgLoss
        return 100.0 - (100.0 / (1.0 + rs))
    }

    data class MacdResult(val macd: Double, val signal: Double, val histogram: Double)

    fun calculateMacd(
        closes: List<Double>,
        fastPeriod: Int = 12,
        slowPeriod: Int = 26,
        signalPeriod: Int = 9
    ): MacdResult? {
        if (closes.size < slowPeriod + signalPeriod) return null
        val emaFast = calculateEmaSeries(closes, fastPeriod)
        val emaSlow = calculateEmaSeries(closes, slowPeriod)
        val macdSeries = mutableListOf<Double>()
        for (i in closes.indices) {
            val f = emaFast.getOrNull(i) ?: Double.NaN
            val s = emaSlow.getOrNull(i) ?: Double.NaN
            if (!f.isNaN() && !s.isNaN()) {
                macdSeries.add(f - s)
            }
        }
        if (macdSeries.size < signalPeriod) return null
        val signalSeries = calculateEmaSeries(macdSeries, signalPeriod)
        val lastMacd = macdSeries.lastOrNull() ?: return null
        val lastSignal = signalSeries.lastOrNull()?.takeIf { !it.isNaN() } ?: return null
        return MacdResult(
            macd = lastMacd,
            signal = lastSignal,
            histogram = lastMacd - lastSignal
        )
    }

    fun calculateVwap(intradayBars: List<OhlcvBar>): Double? {
        if (intradayBars.isEmpty()) return null
        var cumulativePv = 0.0
        var cumulativeVol = 0.0
        for (bar in intradayBars) {
            if (bar.volume > 0 && bar.high > 0 && bar.low > 0 && bar.close > 0) {
                val typicalPrice = (bar.high + bar.low + bar.close) / 3.0
                cumulativePv += typicalPrice * bar.volume
                cumulativeVol += bar.volume
            }
        }
        return if (cumulativeVol > 0.0) cumulativePv / cumulativeVol else null
    }

    fun calculateRelativeVolume(currentVolume: Long, historicalVolumes: List<Long>): Double? {
        val validHistory = historicalVolumes.filter { it > 0L }
        if (currentVolume <= 0L || validHistory.isEmpty()) return null
        val avgVol = validHistory.takeLast(20).average()
        if (avgVol <= 0.0) return null
        return currentVolume.toDouble() / avgVol
    }

    fun computeTechnicals(
        intradayBars: List<OhlcvBar>,
        dailyBars: List<OhlcvBar>,
        currentPrice: Double,
        currentVolume: Long
    ): StockTechnicals {
        val closesForTrend = when {
            dailyBars.size >= 35 -> dailyBars.map { it.close }
            intradayBars.size >= 35 -> intradayBars.map { it.close }
            dailyBars.isNotEmpty() -> dailyBars.map { it.close }
            else -> intradayBars.map { it.close }
        }
        val ema9Series = calculateEmaSeries(closesForTrend, 9)
        val ema21Series = calculateEmaSeries(closesForTrend, 21)
        val ema9 = ema9Series.lastOrNull()?.takeIf { !it.isNaN() }
        val ema21 = ema21Series.lastOrNull()?.takeIf { !it.isNaN() }

        val prevEma9 = if (ema9Series.size >= 2) ema9Series[ema9Series.size - 2].takeIf { !it.isNaN() } else null
        val prevEma21 = if (ema21Series.size >= 2) ema21Series[ema21Series.size - 2].takeIf { !it.isNaN() } else null

        val isBullishCross = ema9 != null && ema21 != null && prevEma9 != null && prevEma21 != null &&
            prevEma9 <= prevEma21 && ema9 > ema21
        val isBearishCross = ema9 != null && ema21 != null && prevEma9 != null && prevEma21 != null &&
            prevEma9 >= prevEma21 && ema9 < ema21

        val rsi = calculateRsi(closesForTrend, 14)
        val macd = calculateMacd(closesForTrend)
        val vwap = calculateVwap(intradayBars) ?: run {
            val latest = dailyBars.lastOrNull()
            if (latest != null && latest.high > 0 && latest.low > 0) {
                (latest.high + latest.low + latest.close) / 3.0
            } else null
        }

        val rvol = calculateRelativeVolume(
            currentVolume = currentVolume,
            historicalVolumes = dailyBars.dropLast(1).map { it.volume }.ifEmpty { intradayBars.dropLast(1).map { it.volume } }
        )

        val isCrossingVwap = if (vwap != null && intradayBars.size >= 2) {
            val prevClose = intradayBars[intradayBars.size - 2].close
            val crossedUp = prevClose < vwap && currentPrice >= vwap
            val crossedDown = prevClose > vwap && currentPrice <= vwap
            val nearVwap = abs(currentPrice - vwap) / vwap <= 0.004
            crossedUp || crossedDown || nearVwap
        } else if (vwap != null && vwap > 0.0) {
            abs(currentPrice - vwap) / vwap <= 0.005
        } else {
            false
        }

        return StockTechnicals(
            vwap = vwap,
            ema9 = ema9,
            ema21 = ema21,
            rsi14 = rsi,
            macdLine = macd?.macd,
            macdSignal = macd?.signal,
            macdHistogram = macd?.histogram,
            relativeVolume = rvol,
            isCrossingVwap = isCrossingVwap,
            isEma921BullishCross = isBullishCross,
            isEma921BearishCross = isBearishCross
        )
    }
}
