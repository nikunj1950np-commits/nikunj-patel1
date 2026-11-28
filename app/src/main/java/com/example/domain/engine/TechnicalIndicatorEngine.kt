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
        val ema20 = calculateEma(closesForTrend, 20)
        val ema50 = calculateEma(closesForTrend, 50)
        val ema200 = calculateEma(closesForTrend, 200)

        val prevEma9 = if (ema9Series.size >= 2) ema9Series[ema9Series.size - 2].takeIf { !it.isNaN() } else null
        val prevEma21 = if (ema21Series.size >= 2) ema21Series[ema21Series.size - 2].takeIf { !it.isNaN() } else null

        val isBullishCross = ema9 != null && ema21 != null && prevEma9 != null && prevEma21 != null &&
            prevEma9 <= prevEma21 && ema9 > ema21
        val isBearishCross = ema9 != null && ema21 != null && prevEma9 != null && prevEma21 != null &&
            prevEma9 >= prevEma21 && ema9 < ema21

        val rsi = calculateRsi(closesForTrend, 14)
        val macd = calculateMacd(closesForTrend)
        val macdSeries = calculateMacdSeries(closesForTrend)
        val histSeries = macdSeries.histogram
        val currHist = histSeries.lastOrNull()?.takeIf { !it.isNaN() }
        val prevHist = if (histSeries.size >= 2) histSeries[histSeries.size - 2].takeIf { !it.isNaN() } else null
        val isMacdBullCross = prevHist != null && currHist != null && prevHist <= 0.0 && currHist > 0.0
        val isMacdBearCross = prevHist != null && currHist != null && prevHist >= 0.0 && currHist < 0.0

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
            isEma921BearishCross = isBearishCross,
            ema20 = ema20,
            ema50 = ema50,
            ema200 = ema200,
            isMacdBullishCross = isMacdBullCross,
            isMacdBearishCross = isMacdBearCross
        )
    }

    /**
     * Aggregates consecutive OHLCV bars into higher timeframes (e.g. 1m -> 3m, 5m -> 10m, 1h -> 4h)
     * cleanly preserving real Open, High, Low, Close, and summed Volume.
     */
    fun resampleBars(bars: List<OhlcvBar>, groupSize: Int): List<OhlcvBar> {
        if (groupSize <= 1 || bars.size < groupSize) return bars
        val result = ArrayList<OhlcvBar>(bars.size / groupSize + 1)
        var i = 0
        while (i < bars.size) {
            val end = (i + groupSize).coerceAtMost(bars.size)
            val chunk = bars.subList(i, end)
            result.add(
                OhlcvBar(
                    timestampSec = chunk.first().timestampSec,
                    open = chunk.first().open,
                    high = chunk.maxOf { it.high },
                    low = chunk.minOf { it.low },
                    close = chunk.last().close,
                    volume = chunk.sumOf { it.volume }
                )
            )
            i += groupSize
        }
        return result
    }

    data class BollingerSeries(
        val upper: List<Double>,
        val middle: List<Double>,
        val lower: List<Double>
    )

    fun calculateBollingerBands(
        closes: List<Double>,
        period: Int = 20,
        stdDevMult: Double = 2.0
    ): BollingerSeries {
        if (closes.size < period || period <= 1) {
            return BollingerSeries(emptyList(), emptyList(), emptyList())
        }
        val upper = ArrayList<Double>(closes.size)
        val mid = ArrayList<Double>(closes.size)
        val lower = ArrayList<Double>(closes.size)
        for (i in closes.indices) {
            if (i < period - 1) {
                upper.add(Double.NaN); mid.add(Double.NaN); lower.add(Double.NaN)
            } else {
                var sum = 0.0
                for (j in (i - period + 1)..i) sum += closes[j]
                val sma = sum / period
                var variance = 0.0
                for (j in (i - period + 1)..i) {
                    val diff = closes[j] - sma
                    variance += diff * diff
                }
                val stdDev = kotlin.math.sqrt(variance / period)
                mid.add(sma)
                upper.add(sma + stdDevMult * stdDev)
                lower.add(sma - stdDevMult * stdDev)
            }
        }
        return BollingerSeries(upper, mid, lower)
    }

    data class SupertrendSeries(
        val values: List<Double>,
        val isBullish: List<Boolean>
    )

    /**
     * Standard Wilder ATR-based Supertrend (period = 10, multiplier = 3.0).
     */
    fun calculateSupertrend(
        bars: List<OhlcvBar>,
        period: Int = 10,
        multiplier: Double = 3.0
    ): SupertrendSeries {
        if (bars.size < period + 2) return SupertrendSeries(emptyList(), emptyList())
        val tr = DoubleArray(bars.size)
        for (i in bars.indices) {
            val h = bars[i].high
            val l = bars[i].low
            tr[i] = if (i == 0) {
                h - l
            } else {
                val prevClose = bars[i - 1].close
                maxOf(h - l, abs(h - prevClose), abs(l - prevClose))
            }
        }

        val atr = DoubleArray(bars.size) { Double.NaN }
        var sumTr = 0.0
        for (i in 0 until period) sumTr += tr[i]
        atr[period - 1] = sumTr / period
        for (i in period until bars.size) {
            atr[i] = (atr[i - 1] * (period - 1) + tr[i]) / period
        }

        val finalUpper = DoubleArray(bars.size) { Double.NaN }
        val finalLower = DoubleArray(bars.size) { Double.NaN }
        val stValues = ArrayList<Double>(bars.size)
        val stBullish = ArrayList<Boolean>(bars.size)

        for (i in bars.indices) {
            if (atr[i].isNaN()) {
                stValues.add(Double.NaN)
                stBullish.add(true)
                continue
            }
            val hl2 = (bars[i].high + bars[i].low) / 2.0
            val basicUpper = hl2 + multiplier * atr[i]
            val basicLower = hl2 - multiplier * atr[i]

            if (i == period - 1 || finalUpper[i - 1].isNaN()) {
                finalUpper[i] = basicUpper
                finalLower[i] = basicLower
                val bull = bars[i].close >= hl2
                stBullish.add(bull)
                stValues.add(if (bull) finalLower[i] else finalUpper[i])
            } else {
                val prevClose = bars[i - 1].close
                finalUpper[i] = if (basicUpper < finalUpper[i - 1] || prevClose > finalUpper[i - 1]) {
                    basicUpper
                } else {
                    finalUpper[i - 1]
                }
                finalLower[i] = if (basicLower > finalLower[i - 1] || prevClose < finalLower[i - 1]) {
                    basicLower
                } else {
                    finalLower[i - 1]
                }

                val prevBull = stBullish[i - 1]
                val bull = if (prevBull) {
                    bars[i].close >= finalLower[i]
                } else {
                    bars[i].close > finalUpper[i]
                }
                stBullish.add(bull)
                stValues.add(if (bull) finalLower[i] else finalUpper[i])
            }
        }
        return SupertrendSeries(stValues, stBullish)
    }

    fun calculateRsiSeries(closes: List<Double>, period: Int = 14): List<Double> {
        if (closes.size <= period) return emptyList()
        val result = ArrayList<Double>(closes.size)
        repeat(period) { result.add(Double.NaN) }
        var gainSum = 0.0
        var lossSum = 0.0
        for (i in 1..period) {
            val delta = closes[i] - closes[i - 1]
            if (delta >= 0) gainSum += delta else lossSum += abs(delta)
        }
        var avgGain = gainSum / period
        var avgLoss = lossSum / period
        result.add(if (avgLoss == 0.0) 100.0 else 100.0 - (100.0 / (1.0 + avgGain / avgLoss)))
        for (i in (period + 1) until closes.size) {
            val delta = closes[i] - closes[i - 1]
            val gain = if (delta > 0) delta else 0.0
            val loss = if (delta < 0) abs(delta) else 0.0
            avgGain = (avgGain * (period - 1) + gain) / period
            avgLoss = (avgLoss * (period - 1) + loss) / period
            result.add(if (avgLoss == 0.0) 100.0 else 100.0 - (100.0 / (1.0 + avgGain / avgLoss)))
        }
        return result
    }

    data class MacdSeries(
        val macdLine: List<Double>,
        val signalLine: List<Double>,
        val histogram: List<Double>
    )

    fun calculateMacdSeries(
        closes: List<Double>,
        fastPeriod: Int = 12,
        slowPeriod: Int = 26,
        signalPeriod: Int = 9
    ): MacdSeries {
        if (closes.size < slowPeriod + signalPeriod) {
            return MacdSeries(emptyList(), emptyList(), emptyList())
        }
        val emaFast = calculateEmaSeries(closes, fastPeriod)
        val emaSlow = calculateEmaSeries(closes, slowPeriod)
        val rawMacd = ArrayList<Double>(closes.size)
        val validMacd = mutableListOf<Double>()
        var firstValidIdx = -1
        for (i in closes.indices) {
            val f = emaFast.getOrNull(i) ?: Double.NaN
            val s = emaSlow.getOrNull(i) ?: Double.NaN
            if (!f.isNaN() && !s.isNaN()) {
                if (firstValidIdx == -1) firstValidIdx = i
                val v = f - s
                rawMacd.add(v)
                validMacd.add(v)
            } else {
                rawMacd.add(Double.NaN)
            }
        }
        val compactSignal = calculateEmaSeries(validMacd, signalPeriod)
        val signalAligned = ArrayList<Double>(closes.size)
        val histAligned = ArrayList<Double>(closes.size)
        for (i in closes.indices) {
            if (firstValidIdx == -1 || i < firstValidIdx) {
                signalAligned.add(Double.NaN)
                histAligned.add(Double.NaN)
            } else {
                val sig = compactSignal.getOrNull(i - firstValidIdx) ?: Double.NaN
                signalAligned.add(sig)
                val m = rawMacd[i]
                histAligned.add(if (!m.isNaN() && !sig.isNaN()) m - sig else Double.NaN)
            }
        }
        return MacdSeries(rawMacd, signalAligned, histAligned)
    }

    fun calculateVwapSeries(bars: List<OhlcvBar>): List<Double> {
        if (bars.isEmpty()) return emptyList()
        val result = ArrayList<Double>(bars.size)
        var cumPv = 0.0
        var cumVol = 0.0
        for (bar in bars) {
            val typical = (bar.high + bar.low + bar.close) / 3.0
            if (bar.volume > 0L) {
                cumPv += typical * bar.volume
                cumVol += bar.volume
            }
            result.add(if (cumVol > 0.0) cumPv / cumVol else typical)
        }
        return result
    }
}

