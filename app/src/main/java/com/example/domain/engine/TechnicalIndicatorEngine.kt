package com.example.domain.engine

import com.example.domain.model.MarketSessionPhase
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
        if (closes.size < period || period <= 0 || closes.any { !it.isFinite() }) return emptyList()
        val multiplier = 2.0 / (period + 1.0)
        val result = ArrayList<Double>(closes.size)
        var ema = closes.take(period).average()
        if (!ema.isFinite()) return emptyList()
        repeat(period - 1) { result.add(Double.NaN) }
        result.add(ema)
        for (i in period until closes.size) {
            val v = closes[i]
            if (!v.isFinite()) return emptyList()
            ema = (v - ema) * multiplier + ema
            if (!ema.isFinite()) return emptyList()
            result.add(ema)
        }
        return result
    }

    fun calculateEma(closes: List<Double>, period: Int): Double? {
        val series = calculateEmaSeries(closes, period)
        return series.lastOrNull()?.takeIf { it.isFinite() && !it.isNaN() }
    }

    fun calculateRsi(closes: List<Double>, period: Int = 14): Double? {
        if (closes.size <= period || closes.any { !it.isFinite() }) return null
        var gainSum = 0.0
        var lossSum = 0.0
        for (i in 1..period) {
            val delta = closes[i] - closes[i - 1]
            if (!delta.isFinite()) return null
            if (delta >= 0) gainSum += delta else lossSum += abs(delta)
        }
        var avgGain = gainSum / period
        var avgLoss = lossSum / period
        for (i in (period + 1) until closes.size) {
            val delta = closes[i] - closes[i - 1]
            if (!delta.isFinite()) return null
            val gain = if (delta > 0) delta else 0.0
            val loss = if (delta < 0) abs(delta) else 0.0
            avgGain = (avgGain * (period - 1) + gain) / period
            avgLoss = (avgLoss * (period - 1) + loss) / period
        }
        if (!avgGain.isFinite() || !avgLoss.isFinite()) return null
        if (avgLoss == 0.0) return if (avgGain == 0.0) 50.0 else 100.0
        val rs = avgGain / avgLoss
        if (!rs.isFinite()) return null
        val rsiVal = 100.0 - (100.0 / (1.0 + rs))
        return if (rsiVal.isFinite()) rsiVal else null
    }

    data class MacdResult(val macd: Double, val signal: Double, val histogram: Double)

    fun calculateMacd(
        closes: List<Double>,
        fastPeriod: Int = 12,
        slowPeriod: Int = 26,
        signalPeriod: Int = 9
    ): MacdResult? {
        if (fastPeriod <= 0 ||
            slowPeriod <= fastPeriod ||
            signalPeriod <= 0 ||
            closes.size.toLong() < slowPeriod.toLong() + signalPeriod.toLong() ||
            closes.any { !it.isFinite() }
        ) {
            return null
        }
        val emaFast = calculateEmaSeries(closes, fastPeriod)
        val emaSlow = calculateEmaSeries(closes, slowPeriod)
        if (emaFast.isEmpty() || emaSlow.isEmpty()) return null
        val macdSeries = mutableListOf<Double>()
        for (i in closes.indices) {
            val f = emaFast.getOrNull(i) ?: Double.NaN
            val s = emaSlow.getOrNull(i) ?: Double.NaN
            if (f.isFinite() && s.isFinite() && !f.isNaN() && !s.isNaN()) {
                macdSeries.add(f - s)
            }
        }
        if (macdSeries.size < signalPeriod || macdSeries.any { !it.isFinite() }) return null
        val signalSeries = calculateEmaSeries(macdSeries, signalPeriod)
        val lastMacd = macdSeries.lastOrNull()?.takeIf { it.isFinite() } ?: return null
        val lastSignal = signalSeries.lastOrNull()?.takeIf { it.isFinite() && !it.isNaN() } ?: return null
        val hist = lastMacd - lastSignal
        if (!lastMacd.isFinite() || !lastSignal.isFinite() || !hist.isFinite()) return null
        return MacdResult(
            macd = lastMacd,
            signal = lastSignal,
            histogram = hist
        )
    }

    enum class BarValidationFailure(val code: String, val messageEn: String) {
        INTRADAY_BARS_MISSING("INTRADAY_BARS_MISSING", "Intraday bars are missing or empty."),
        INVALID_OHLC_DATA("INVALID_OHLC_DATA", "Invalid OHLCV values (non-finite, negative, or HL price violation)."),
        WRONG_TIMEFRAME("WRONG_TIMEFRAME", "Candle timestamp spacing does not match expected timeframe interval."),
        FORMING_CANDLE_EXCLUDED("FORMING_CANDLE_EXCLUDED", "Forming candle excluded from confirmed series."),
        INSUFFICIENT_CONFIRMED_BARS("INSUFFICIENT_CONFIRMED_BARS", "Insufficient confirmed closed bars (< 35 required)."),
        STALE_LAST_CLOSED_CANDLE("STALE_LAST_CLOSED_CANDLE", "Last closed candle is stale (> 15 min during live session).")
    }

    data class BarValidationResult(
        val isValid: Boolean,
        val confirmedBars: List<OhlcvBar>,
        val failureCode: String? = null,
        val failureReason: String? = null
    )

    fun validateIntradayBarSeries(
        bars: List<OhlcvBar>,
        timeframeMinutes: Int,
        nowEpochMs: Long = System.currentTimeMillis()
    ): BarValidationResult = validateIntradayBarSeriesInternal(
        bars = bars,
        timeframeMinutes = timeframeMinutes,
        nowEpochMs = nowEpochMs,
        minConfirmedBars = 35
    )

    private fun validateIntradayBarSeriesInternal(
        bars: List<OhlcvBar>,
        timeframeMinutes: Int,
        nowEpochMs: Long,
        minConfirmedBars: Int
    ): BarValidationResult {
        if (bars.isEmpty()) {
            return BarValidationResult(false, emptyList(), BarValidationFailure.INTRADAY_BARS_MISSING.code, BarValidationFailure.INTRADAY_BARS_MISSING.messageEn)
        }
        if (timeframeMinutes <= 0 || timeframeMinutes.toLong() > Long.MAX_VALUE / 60_000L) {
            return BarValidationResult(false, emptyList(), BarValidationFailure.WRONG_TIMEFRAME.code, "Invalid timeframeMinutes ($timeframeMinutes)")
        }

        val timeframeMs = timeframeMinutes.toLong() * 60_000L
        val maxSafeTimestampSec = (Long.MAX_VALUE - timeframeMs) / 1000L

        for ((idx, bar) in bars.withIndex()) {
            if (bar.timestampSec <= 0L ||
                bar.timestampSec > maxSafeTimestampSec ||
                !bar.open.isFinite() || !bar.high.isFinite() || !bar.low.isFinite() || !bar.close.isFinite() ||
                bar.open <= 0.0 || bar.high <= 0.0 || bar.low <= 0.0 || bar.close <= 0.0 ||
                bar.volume < 0L ||
                bar.high < maxOf(bar.open, bar.close) ||
                bar.low > minOf(bar.open, bar.close) ||
                bar.high < bar.low
            ) {
                return BarValidationResult(false, emptyList(), BarValidationFailure.INVALID_OHLC_DATA.code, "${BarValidationFailure.INVALID_OHLC_DATA.messageEn} at index $idx")
            }
        }

        val expectedIntervalSec = timeframeMinutes * 60L
        for (i in 0 until bars.size - 1) {
            val curr = bars[i]
            val next = bars[i + 1]
            if (curr.timestampSec >= next.timestampSec) {
                return BarValidationResult(false, emptyList(), BarValidationFailure.WRONG_TIMEFRAME.code, "Candles are not in strict chronological order at index $i")
            }
            val diffSec = next.timestampSec - curr.timestampSec
            if (diffSec <= 0L || diffSec < expectedIntervalSec) {
                return BarValidationResult(false, emptyList(), BarValidationFailure.WRONG_TIMEFRAME.code, "Timeframe spacing mismatch between bar $i and ${i + 1} (diff $diffSec sec, expected >= $expectedIntervalSec sec)")
            }
        }

        val confirmedClosedBars = if (nowEpochMs <= 0L) {
            emptyList()
        } else {
            bars.filter { bar ->
                val barEndMs = (bar.timestampSec * 1000L) + timeframeMs
                barEndMs <= nowEpochMs
            }
        }

        if (confirmedClosedBars.isEmpty()) {
            return BarValidationResult(false, emptyList(), BarValidationFailure.FORMING_CANDLE_EXCLUDED.code, BarValidationFailure.FORMING_CANDLE_EXCLUDED.messageEn)
        }

        val lastClosed = confirmedClosedBars.last()
        val lastClosedAgeMs = nowEpochMs - ((lastClosed.timestampSec * 1000L) + timeframeMs)
        if (lastClosedAgeMs > 15L * 60L * 1000L && MarketSessionEngine.evaluateSession(nowEpochMs).isIndianExchangeOpen) {
            return BarValidationResult(false, emptyList(), BarValidationFailure.STALE_LAST_CLOSED_CANDLE.code, BarValidationFailure.STALE_LAST_CLOSED_CANDLE.messageEn)
        }

        if (confirmedClosedBars.size < minConfirmedBars) {
            return BarValidationResult(
                false,
                emptyList(),
                BarValidationFailure.INSUFFICIENT_CONFIRMED_BARS.code,
                "Insufficient confirmed closed bars (found ${confirmedClosedBars.size}, need $minConfirmedBars)"
            )
        }

        return BarValidationResult(true, confirmedClosedBars)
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
        if (fastPeriod <= 0 ||
            slowPeriod <= fastPeriod ||
            signalPeriod <= 0 ||
            closes.size.toLong() < slowPeriod.toLong() + signalPeriod.toLong() ||
            closes.any { !it.isFinite() }
        ) {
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
            result.add(if (cumVol > 0.0) cumPv / cumVol else Double.NaN)
        }
        return result
    }

    /**
     * Wilder Average True Range (ATR) over [period] candles from real OHLCV bars.
     */
    fun calculateAtr(bars: List<OhlcvBar>, period: Int = 14): Double? {
        if (bars.size < 2 || period <= 0) return null
        val trValues = ArrayList<Double>(bars.size)
        for (i in bars.indices) {
            val h = bars[i].high
            val l = bars[i].low
            val tr = if (i == 0) {
                (h - l).coerceAtLeast(0.0)
            } else {
                val prevC = bars[i - 1].close
                maxOf(h - l, abs(h - prevC), abs(l - prevC)).coerceAtLeast(0.0)
            }
            trValues.add(tr)
        }
        if (trValues.size <= period) {
            return trValues.average().takeIf { it > 0.0 }
        }
        var atr = trValues.take(period).average()
        for (i in period until trValues.size) {
            atr = (atr * (period - 1) + trValues[i]) / period
        }
        return atr.takeIf { it > 0.0 && !it.isNaN() }
    }

    data class PriceActionAnalysis(
        val patternName: String,
        val isBreakout: Boolean,
        val isBreakdown: Boolean,
        val isBullishRetest: Boolean,
        val isBearishRetest: Boolean,
        val isFalseBreakout: Boolean,
        val isFalseBreakdown: Boolean,
        val summary: String
    )

    /**
     * Analyzes real OHLCV candles for candlestick patterns, breakouts, breakdowns,
     * retests, and bull/bear trap false breakouts.
     */
    fun analyzePriceActionPatterns(
        bars: List<OhlcvBar>,
        currentPrice: Double,
        supports: List<Double> = emptyList(),
        resistances: List<Double> = emptyList()
    ): PriceActionAnalysis {
        if (bars.size < 5) {
            return PriceActionAnalysis(
                patternName = "Insufficient Candles",
                isBreakout = false,
                isBreakdown = false,
                isBullishRetest = false,
                isBearishRetest = false,
                isFalseBreakout = false,
                isFalseBreakdown = false,
                summary = "Insufficient OHLCV bars (<5) for pattern classification"
            )
        }

        val last = bars.last()
        val prev = bars[bars.size - 2]
        val prev2 = bars[bars.size - 3]
        val lookback = bars.dropLast(1).takeLast(20)
        val rangeHigh = lookback.maxOfOrNull { it.high } ?: resistances.firstOrNull() ?: last.high
        val rangeLow = lookback.minOfOrNull { it.low } ?: supports.firstOrNull() ?: last.low

        val body = abs(last.close - last.open)
        val candleRange = (last.high - last.low).coerceAtLeast(1e-6)
        val bodyRatio = body / candleRange
        val upperWick = last.high - maxOf(last.open, last.close)
        val lowerWick = minOf(last.open, last.close) - last.low
        val upperWickRatio = upperWick / candleRange
        val lowerWickRatio = lowerWick / candleRange

        val isBullEngulf = last.close > last.open && prev.close < prev.open &&
            last.close >= prev.open && last.open <= prev.close
        val isBearEngulf = last.close < last.open && prev.close > prev.open &&
            last.close <= prev.open && last.open >= prev.close
        val isHammer = lowerWickRatio >= 0.55 && upperWickRatio <= 0.20 && bodyRatio <= 0.35
        val isShootingStar = upperWickRatio >= 0.55 && lowerWickRatio <= 0.20 && bodyRatio <= 0.35
        val isBullMarubozu = last.close > last.open && bodyRatio >= 0.72
        val isBearMarubozu = last.close < last.open && bodyRatio >= 0.72
        val isDoji = bodyRatio < 0.22

        // False breakout / bull trap: pierced above rangeHigh recently or via long upper wick, but closed back below
        val recentPiercedHigh = bars.takeLast(3).any { it.high > rangeHigh * 1.0005 }
        val isFalseBreakout = (recentPiercedHigh && last.close < rangeHigh * 0.999 && (last.close < last.open || upperWickRatio >= 0.45))

        // False breakdown / bear trap: pierced below rangeLow recently or via long lower wick, but closed back above
        val recentPiercedLow = bars.takeLast(3).any { it.low < rangeLow * 0.9995 }
        val isFalseBreakdown = (recentPiercedLow && last.close > rangeLow * 1.001 && (last.close > last.open || lowerWickRatio >= 0.45))

        // Genuine breakout / breakdown (must hold close outside level and not be trapped)
        val isBreakout = !isFalseBreakout && (last.close > rangeHigh * 1.0005 || currentPrice > rangeHigh * 1.0005) && last.close >= last.open
        val isBreakdown = !isFalseBreakdown && (last.close < rangeLow * 0.9995 || currentPrice < rangeLow * 0.9995) && last.close <= last.open

        // Retest detection: prior breakout/breakdown within last 6 bars followed by pullback near broken level & bounce/rejection
        val priorRes = resistances.firstOrNull() ?: rangeHigh
        val priorSup = supports.firstOrNull() ?: rangeLow
        val priorBars = bars.dropLast(1).takeLast(6)
        val isBullishRetest = !isFalseBreakout &&
            priorBars.any { it.close > priorRes * 0.999 } &&
            abs(last.low - priorRes) / priorRes.coerceAtLeast(1.0) <= 0.004 &&
            last.close > last.open &&
            last.close >= priorRes * 0.998

        val isBearishRetest = !isFalseBreakdown &&
            priorBars.any { it.close < priorSup * 1.001 } &&
            abs(last.high - priorSup) / priorSup.coerceAtLeast(1.0) <= 0.004 &&
            last.close < last.open &&
            last.close <= priorSup * 1.002

        val candleTag = when {
            isBullEngulf -> "Bullish Engulfing"
            isBearEngulf -> "Bearish Engulfing"
            isHammer -> "Hammer / Demand Rejection"
            isShootingStar -> "Shooting Star / Supply Rejection"
            isBullMarubozu -> "Strong Bullish Candle"
            isBearMarubozu -> "Strong Bearish Candle"
            isDoji -> "Doji Indecision"
            last.high > prev.high && prev.high > prev2.high && last.low > prev.low -> "Higher High / Higher Low"
            last.high < prev.high && prev.high < prev2.high && last.low < prev.low -> "Lower High / Lower Low"
            else -> "Range Consolidation"
        }

        val patternName = when {
            isFalseBreakout -> "False Breakout (Bull Trap)"
            isFalseBreakdown -> "False Breakdown (Bear Trap)"
            isBullishRetest -> "Breakout & Bullish Retest"
            isBearishRetest -> "Breakdown & Bearish Retest"
            isBreakout -> "Resistance Breakout + $candleTag"
            isBreakdown -> "Support Breakdown + $candleTag"
            else -> candleTag
        }

        val summary = when {
            isFalseBreakout -> "False breakout above ${String.format(java.util.Locale.US, "%.2f", rangeHigh)} rejected — avoid bull trap."
            isFalseBreakdown -> "False breakdown below ${String.format(java.util.Locale.US, "%.2f", rangeLow)} reclaimed — avoid bear trap."
            isBullishRetest -> "Clean bullish retest & bounce off ${String.format(java.util.Locale.US, "%.2f", priorRes)}."
            isBearishRetest -> "Clean bearish retest & rejection at ${String.format(java.util.Locale.US, "%.2f", priorSup)}."
            isBreakout -> "Confirmed close above 20-bar high (${String.format(java.util.Locale.US, "%.2f", rangeHigh)}) with $candleTag."
            isBreakdown -> "Confirmed close below 20-bar low (${String.format(java.util.Locale.US, "%.2f", rangeLow)}) with $candleTag."
            else -> "$candleTag inside ${String.format(java.util.Locale.US, "%.2f", rangeLow)}–${String.format(java.util.Locale.US, "%.2f", rangeHigh)}."
        }

        return PriceActionAnalysis(
            patternName = patternName,
            isBreakout = isBreakout,
            isBreakdown = isBreakdown,
            isBullishRetest = isBullishRetest,
            isBearishRetest = isBearishRetest,
            isFalseBreakout = isFalseBreakout,
            isFalseBreakdown = isFalseBreakdown,
            summary = summary
        )
    }

    enum class MarketStructureState {
        HIGHER_HIGH_HIGHER_LOW,
        LOWER_HIGH_LOWER_LOW,
        MIXED_OR_UNCONFIRMED
    }

    data class MarketStructureResult(
        val state: MarketStructureState,
        val reason: String,
        val sessionBarCount: Int,
        val swingHighCount: Int,
        val swingLowCount: Int
    )

    fun minStructureBarsForTimeframe(timeframeMinutes: Int): Int? = when (timeframeMinutes) {
        1 -> 35
        3 -> 35
        5 -> 20
        10 -> 15
        15 -> 12
        else -> null
    }

    fun classifyMarketStructure(
        bars: List<OhlcvBar>,
        timeframeMinutes: Int,
        nowEpochMs: Long
    ): MarketStructureState = classifyMarketStructureWithResult(bars, timeframeMinutes, nowEpochMs).state

    fun classifyMarketStructureWithResult(
        bars: List<OhlcvBar>,
        timeframeMinutes: Int,
        nowEpochMs: Long
    ): MarketStructureResult {
        val minSessionBars = minStructureBarsForTimeframe(timeframeMinutes)
            ?: return MarketStructureResult(
                state = MarketStructureState.MIXED_OR_UNCONFIRMED,
                reason = "UNSUPPORTED_STRUCTURE_TIMEFRAME: ${timeframeMinutes}m (supported: 1m, 3m, 5m, 10m, 15m)",
                sessionBarCount = 0,
                swingHighCount = 0,
                swingLowCount = 0
            )

        if (nowEpochMs <= 0L) {
            return MarketStructureResult(
                state = MarketStructureState.MIXED_OR_UNCONFIRMED,
                reason = "INVALID_SESSION_TIMESTAMP: nowEpochMs must be > 0",
                sessionBarCount = 0,
                swingHighCount = 0,
                swingLowCount = 0
            )
        }

        val sessionStatus = MarketSessionEngine.evaluateSession(nowEpochMs)
        if (sessionStatus.phase == MarketSessionPhase.WEEKEND) {
            return MarketStructureResult(
                state = MarketStructureState.MIXED_OR_UNCONFIRMED,
                reason = "NON_TRADING_SESSION_WEEKEND",
                sessionBarCount = 0,
                swingHighCount = 0,
                swingLowCount = 0
            )
        }
        if (sessionStatus.phase == MarketSessionPhase.EXCHANGE_HOLIDAY) {
            return MarketStructureResult(
                state = MarketStructureState.MIXED_OR_UNCONFIRMED,
                reason = "NON_TRADING_SESSION_HOLIDAY: ${sessionStatus.holidayName ?: "NSE Holiday"}",
                sessionBarCount = 0,
                swingHighCount = 0,
                swingLowCount = 0
            )
        }

        val istTz = java.util.TimeZone.getTimeZone("Asia/Kolkata")
        val targetCal = java.util.Calendar.getInstance(istTz).apply { timeInMillis = nowEpochMs }
        val sessionOpenMs = (targetCal.clone() as java.util.Calendar).apply {
            set(java.util.Calendar.HOUR_OF_DAY, 9)
            set(java.util.Calendar.MINUTE, 15)
            set(java.util.Calendar.SECOND, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }.timeInMillis
        val sessionCloseMs = (targetCal.clone() as java.util.Calendar).apply {
            set(java.util.Calendar.HOUR_OF_DAY, 15)
            set(java.util.Calendar.MINUTE, 30)
            set(java.util.Calendar.SECOND, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }.timeInMillis

        val timeframeMs = timeframeMinutes.toLong() * 60_000L
        val maxSafeTimestampSec = (Long.MAX_VALUE - timeframeMs) / 1000L
        val sessionBars = bars.filter { bar ->
            if (bar.timestampSec <= 0L || bar.timestampSec > maxSafeTimestampSec) return@filter false
            val barStartMs = bar.timestampSec * 1000L
            val barEndMs = barStartMs + timeframeMs
            barStartMs >= sessionOpenMs && barEndMs <= sessionCloseMs
        }

        if (sessionBars.isEmpty()) {
            return MarketStructureResult(
                state = MarketStructureState.MIXED_OR_UNCONFIRMED,
                reason = "CURRENT_SESSION_BARS_MISSING",
                sessionBarCount = 0,
                swingHighCount = 0,
                swingLowCount = 0
            )
        }

        val validation = validateIntradayBarSeriesInternal(
            bars = sessionBars,
            timeframeMinutes = timeframeMinutes,
            nowEpochMs = nowEpochMs,
            minConfirmedBars = minSessionBars
        )
        if (!validation.isValid) {
            return MarketStructureResult(
                state = MarketStructureState.MIXED_OR_UNCONFIRMED,
                reason = validation.failureCode ?: "INVALID_SESSION_BARS",
                sessionBarCount = validation.confirmedBars.size,
                swingHighCount = 0,
                swingLowCount = 0
            )
        }

        val confirmed = validation.confirmedBars
        val swingHighs = mutableListOf<Pair<Int, Double>>()
        var i = 0
        while (i < confirmed.size) {
            val startIndex = i
            val plateauHigh = confirmed[startIndex].high
            var endIndex = startIndex
            while (endIndex + 1 < confirmed.size && confirmed[endIndex + 1].high == plateauHigh) {
                endIndex++
            }
            if (startIndex > 0 && endIndex < confirmed.size - 1) {
                val leftOutside = confirmed[startIndex - 1].high
                val rightOutside = confirmed[endIndex + 1].high
                if (plateauHigh > leftOutside && plateauHigh > rightOutside) {
                    swingHighs.add(endIndex to plateauHigh)
                }
            }
            i = endIndex + 1
        }

        val swingLows = mutableListOf<Pair<Int, Double>>()
        var j = 0
        while (j < confirmed.size) {
            val startIndex = j
            val plateauLow = confirmed[startIndex].low
            var endIndex = startIndex
            while (endIndex + 1 < confirmed.size && confirmed[endIndex + 1].low == plateauLow) {
                endIndex++
            }
            if (startIndex > 0 && endIndex < confirmed.size - 1) {
                val leftOutside = confirmed[startIndex - 1].low
                val rightOutside = confirmed[endIndex + 1].low
                if (plateauLow < leftOutside && plateauLow < rightOutside) {
                    swingLows.add(endIndex to plateauLow)
                }
            }
            j = endIndex + 1
        }

        if (swingHighs.size < 2 || swingLows.size < 2) {
            return MarketStructureResult(
                state = MarketStructureState.MIXED_OR_UNCONFIRMED,
                reason = "INSUFFICIENT_CONFIRMED_PIVOTS",
                sessionBarCount = confirmed.size,
                swingHighCount = swingHighs.size,
                swingLowCount = swingLows.size
            )
        }

        val sh1 = swingHighs[swingHighs.size - 2].second
        val sh2 = swingHighs[swingHighs.size - 1].second
        val sl1 = swingLows[swingLows.size - 2].second
        val sl2 = swingLows[swingLows.size - 1].second

        return when {
            sh2 > sh1 && sl2 > sl1 -> MarketStructureResult(
                state = MarketStructureState.HIGHER_HIGH_HIGHER_LOW,
                reason = "CONFIRMED_HH_HL",
                sessionBarCount = confirmed.size,
                swingHighCount = swingHighs.size,
                swingLowCount = swingLows.size
            )
            sh2 < sh1 && sl2 < sl1 -> MarketStructureResult(
                state = MarketStructureState.LOWER_HIGH_LOWER_LOW,
                reason = "CONFIRMED_LH_LL",
                sessionBarCount = confirmed.size,
                swingHighCount = swingHighs.size,
                swingLowCount = swingLows.size
            )
            else -> MarketStructureResult(
                state = MarketStructureState.MIXED_OR_UNCONFIRMED,
                reason = "MIXED_OR_EQUAL_SWING_PIVOTS",
                sessionBarCount = confirmed.size,
                swingHighCount = swingHighs.size,
                swingLowCount = swingLows.size
            )
        }
    }

    fun validateMacdSeriesIntegrity(
        closes: List<Double>,
        macdSeries: MacdSeries?,
        fastPeriod: Int = 12,
        slowPeriod: Int = 26,
        signalPeriod: Int = 9
    ): Boolean {
        if (fastPeriod <= 0 || slowPeriod <= fastPeriod || signalPeriod <= 0) return false
        if (macdSeries == null) return false

        val minRequired = slowPeriod.toLong() + signalPeriod.toLong()
        val cSize = closes.size
        if (cSize.toLong() < minRequired) return false
        if (closes.any { !it.isFinite() }) return false

        if (macdSeries.macdLine.size != cSize ||
            macdSeries.signalLine.size != cSize ||
            macdSeries.histogram.size != cSize
        ) {
            return false
        }

        val firstMacdIdx = slowPeriod - 1
        val firstConvergedIdx = slowPeriod + signalPeriod - 2

        for (i in 0 until firstMacdIdx) {
            if (!macdSeries.macdLine[i].isNaN() ||
                !macdSeries.signalLine[i].isNaN() ||
                !macdSeries.histogram[i].isNaN()
            ) {
                return false
            }
        }

        for (i in firstMacdIdx until firstConvergedIdx) {
            val m = macdSeries.macdLine[i]
            if (!m.isFinite() || !macdSeries.signalLine[i].isNaN() || !macdSeries.histogram[i].isNaN()) {
                return false
            }
        }

        for (i in firstConvergedIdx until cSize) {
            val m = macdSeries.macdLine[i]
            val s = macdSeries.signalLine[i]
            val h = macdSeries.histogram[i]
            if (!m.isFinite() || !s.isFinite() || !h.isFinite()) {
                return false
            }
            if (abs((m - s) - h) > 1e-4) {
                return false
            }
        }
        return true
    }
}


