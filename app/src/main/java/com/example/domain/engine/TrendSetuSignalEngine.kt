package com.example.domain.engine

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * TrendSetu: NIFTY 50 intraday CE/PE buying signals. Advisory only, never places orders.
 * The rules and weights are untested until backtested; a signal is not a promise of profit.
 *
 * Feed rules: spot bars for EMA/RSI/Supertrend/ADX and levels; NIFTY futures bars for
 * VWAP and volume (the index itself has no volume). Forming candles are ignored.
 */
object TrendSetuSignalEngine {

    const val BUY_SCORE = 75
    const val WATCH_SCORE = 60
    const val ADX_MIN = 20.0
    const val VOLUME_LOOKBACK = 20
    const val MIN_SPOT_BARS = 35
    const val ENTRY_START_MIN = 9 * 60 + 30
    const val ENTRY_END_MIN = 15 * 60
    const val LUNCH_START_MIN = 12 * 60
    const val LUNCH_END_MIN = 13 * 60 + 15
    const val MARKET_OPEN_MIN = 9 * 60 + 15
    const val RISK_PER_TRADE_PCT = 1.0
    const val MAX_CANDLE_AGE_SEC = 10 * 60L
    const val SL_FRACTION = 0.80
    const val TARGET_FRACTION = 1.40
    const val STRIKE_STEP = 50
    const val MAX_TRADES_PER_DAY = 2
    const val DAILY_LOSS_LIMIT_PCT = 2.0
    private const val IST_OFFSET_SEC = 19_800L
    private const val DAY_SEC = 86_400L

    enum class Side { CE, PE }
    enum class Signal { BUY_CE, BUY_PE, WATCH, WAIT }

    data class PreviousDay(val high: Double, val low: Double, val close: Double)

    data class Levels(
        val cprBottom: Double,
        val cprTop: Double,
        val r1: Double,
        val s1: Double,
        val prevHigh: Double,
        val prevLow: Double
    )

    data class Adx(val adx: Double, val plusDi: Double, val minusDi: Double)

    data class Result(
        val signal: Signal,
        val side: Side?,
        val ceScore: Int,
        val peScore: Int,
        val reasons: List<String>,
        val warnings: List<String>,
        val atmStrike: Int?
    )

    fun levels(p: PreviousDay): Levels {
        val pivot = (p.high + p.low + p.close) / 3.0
        val bc = (p.high + p.low) / 2.0
        val tc = 2 * pivot - bc
        return Levels(
            cprBottom = minOf(bc, tc),
            cprTop = maxOf(bc, tc),
            r1 = 2 * pivot - p.low,
            s1 = 2 * pivot - p.high,
            prevHigh = p.high,
            prevLow = p.low
        )
    }

    data class OpeningRange(val high: Double, val low: Double)

    /** High and low of today's first 15 minutes, from 5 min bars. Null unless all three are present. */
    fun openingRange(bars5m: List<OhlcvBar>, nowSec: Long): OpeningRange? {
        val first = bars5m.filter {
            val minute = ((it.timestampSec + IST_OFFSET_SEC) % DAY_SEC) / 60
            istDay(it.timestampSec) == istDay(nowSec) && minute >= MARKET_OPEN_MIN && minute < ENTRY_START_MIN
        }
        if (first.size != 3) return null
        return OpeningRange(first.maxOf { it.high }, first.minOf { it.low })
    }

    /**
     * Lots that keep the loss at the stop-loss within [RISK_PER_TRADE_PCT] of capital and can be
     * paid for. 0 means skip the trade. Charges and slippage are not included.
     */
    fun lots(capital: Double, entryPremium: Double, lotSize: Int): Int {
        if (!(capital > 0) || !(entryPremium > 0) || lotSize <= 0) return 0
        val riskPerLot = (entryPremium - stopLoss(entryPremium)) * lotSize
        val byRisk = (capital * RISK_PER_TRADE_PCT / 100 / riskPerLot + 1e-9).toInt()
        val byCash = (capital / (entryPremium * lotSize)).toInt()
        return minOf(byRisk, byCash)
    }

    /** Wilder ADX. Needs at least 2 * period + 1 bars. */
    fun adx(bars: List<OhlcvBar>, period: Int = 14): Adx? {
        if (bars.size < 2 * period + 1) return null
        var tr = 0.0
        var plus = 0.0
        var minus = 0.0
        var dxSum = 0.0
        var adx = 0.0
        var plusDi = 0.0
        var minusDi = 0.0
        for (i in 1 until bars.size) {
            val cur = bars[i]
            val prev = bars[i - 1]
            val up = cur.high - prev.high
            val down = prev.low - cur.low
            val plusDm = if (up > down && up > 0) up else 0.0
            val minusDm = if (down > up && down > 0) down else 0.0
            val range = maxOf(cur.high - cur.low, abs(cur.high - prev.close), abs(cur.low - prev.close))
            if (i <= period) {
                tr += range
                plus += plusDm
                minus += minusDm
                if (i < period) continue
            } else {
                tr = tr - tr / period + range
                plus = plus - plus / period + plusDm
                minus = minus - minus / period + minusDm
            }
            plusDi = if (tr > 0) 100 * plus / tr else 0.0
            minusDi = if (tr > 0) 100 * minus / tr else 0.0
            val sum = plusDi + minusDi
            val dx = if (sum > 0) 100 * abs(plusDi - minusDi) / sum else 0.0
            val n = i - period + 1
            if (n <= period) {
                dxSum += dx
                if (n == period) adx = dxSum / period
            } else {
                adx = (adx * (period - 1) + dx) / period
            }
        }
        return Adx(adx, plusDi, minusDi)
    }

    private fun closed(bars: List<OhlcvBar>, minutes: Int, nowSec: Long) =
        bars.filter { it.timestampSec + minutes * 60 <= nowSec }

    private fun istDay(epochSec: Long) = (epochSec + IST_OFFSET_SEC) / DAY_SEC

    private fun waiting(reason: String) =
        Result(Signal.WAIT, null, 0, 0, listOf(reason), emptyList(), null)

    /**
     * Bars must be oldest first. Include earlier days in the spot and futures lists so that
     * the indicators can warm up.
     * [tradesToday] counts trades actually taken today; [dayPnlPct] is today's profit or loss
     * as a percentage of capital (a loss is negative).
     */
    fun evaluate(
        spot3m: List<OhlcvBar>,
        spot5m: List<OhlcvBar>,
        spot15m: List<OhlcvBar>,
        futures5m: List<OhlcvBar>,
        previousDay: PreviousDay,
        nowSec: Long,
        tradesToday: Int,
        dayPnlPct: Double,
        isExpiryDay: Boolean,
        adxMin: Double = ADX_MIN,
        strikeStep: Int = STRIKE_STEP
    ): Result {
        val minute = (((nowSec + IST_OFFSET_SEC) % DAY_SEC) / 60).toInt()
        if (minute < ENTRY_START_MIN || minute >= ENTRY_END_MIN) return waiting("No-trade time")
        if (minute >= LUNCH_START_MIN && minute < LUNCH_END_MIN) return waiting("Lunch time: no new trades")
        if (isExpiryDay) return waiting("Expiry day: no new trades")
        if (tradesToday >= MAX_TRADES_PER_DAY) return waiting("Max trades reached today")
        if (!dayPnlPct.isFinite() || dayPnlPct <= -DAILY_LOSS_LIMIT_PCT) return waiting("Daily loss limit reached")

        val s3 = closed(spot3m, 3, nowSec)
        val s5 = closed(spot5m, 5, nowSec)
        val s15 = closed(spot15m, 15, nowSec)
        val f5 = closed(futures5m, 5, nowSec)
        if (s5.size < MIN_SPOT_BARS || s15.size < 21 || s3.size < 2) return waiting("Not enough candles")

        val last = s5.last()
        val fut = f5.lastOrNull() ?: return waiting("Futures candles missing")
        val stale = listOf(last to 5, fut to 5, s3.last() to 3, s15.last() to 15).any { (bar, m) ->
            val limit = if (m == 15) 20 * 60L else MAX_CANDLE_AGE_SEC
            nowSec - (bar.timestampSec + m * 60) > limit || istDay(bar.timestampSec) != istDay(nowSec)
        }
        if (stale) return waiting("Stale data")
        if (fut.timestampSec != last.timestampSec) return waiting("Spot and futures candles do not match")

        val closes = s5.map { it.close }
        val closes15 = s15.map { it.close }
        val today = f5.filter { istDay(it.timestampSec) == istDay(nowSec) }
        val vwap = TechnicalIndicatorEngine.calculateVwap(today)
        val ema9 = TechnicalIndicatorEngine.calculateEma(closes, 9)
        val ema21 = TechnicalIndicatorEngine.calculateEma(closes, 21)
        val trend9 = TechnicalIndicatorEngine.calculateEma(closes15, 9)
        val trend21 = TechnicalIndicatorEngine.calculateEma(closes15, 21)
        val rsi = TechnicalIndicatorEngine.calculateRsi(closes, 14)
        val st = TechnicalIndicatorEngine.calculateSupertrend(s5, 10, 3.0).isBullish.lastOrNull()
        val adx = adx(s5)
        if (vwap == null || ema9 == null || ema21 == null || trend9 == null || trend21 == null ||
            rsi == null || st == null || adx == null
        ) return waiting("Indicator data incomplete")

        val history = f5.dropLast(1).takeLast(VOLUME_LOOKBACK)
        if (history.size < VOLUME_LOOKBACK) return waiting("Not enough volume history")
        val highVolume = fut.volume > history.map { it.volume }.average()

        val lv = levels(previousDay)
        val opening = openingRange(s5, nowSec) ?: return waiting("Opening range candles missing")

        fun score(side: Side): Int {
            val ce = side == Side.CE
            var total = 0
            if (if (ce) fut.close > vwap else fut.close < vwap) total += 25
            if (if (ce) ema9 > ema21 else ema9 < ema21) total += 20
            if (if (ce) rsi > 55 else rsi < 45) total += 15
            if (st == ce) total += 15
            val di = if (ce) adx.plusDi > adx.minusDi else adx.minusDi > adx.plusDi
            if (adx.adx > adxMin && di) total += 10
            // Volume confirms only the side the candle moved towards.
            if (highVolume && (if (ce) last.close > last.open else last.close < last.open)) total += 10
            val broke = if (ce) {
                last.close > lv.r1 || last.close > lv.prevHigh || last.close > opening.high
            } else {
                last.close < lv.s1 || last.close < lv.prevLow || last.close < opening.low
            }
            if (broke) total += 5
            return total
        }

        val ceScore = score(Side.CE)
        val peScore = score(Side.PE)
        val side = if (ceScore >= peScore) Side.CE else Side.PE
        val best = maxOf(ceScore, peScore)
        val reasons = mutableListOf("CE $ceScore / PE $peScore, ADX ${adx.adx.roundToInt()}")
        val warnings = mutableListOf<String>()
        val stretched = if (side == Side.CE) rsi > 70 else rsi < 30
        if (stretched) warnings += "Reversal risk: RSI ${rsi.roundToInt()}"

        fun result(signal: Signal) = Result(
            signal, side, ceScore, peScore, reasons, warnings,
            (last.close / strikeStep).roundToInt() * strikeStep
        )

        val blockers = buildList {
            if (adx.adx <= adxMin) add("ADX is not above ${adxMin.roundToInt()}")
            val diAgrees = if (side == Side.CE) adx.plusDi > adx.minusDi else adx.minusDi > adx.plusDi
            if (!diAgrees) add("+DI/-DI direction does not agree")
            if (last.close >= lv.cprBottom && last.close <= lv.cprTop) add("Price is inside CPR")
            if (if (side == Side.CE) trend9 <= trend21 else trend9 >= trend21) add("15 min trend does not agree")
        }
        if (blockers.isNotEmpty() || best < WATCH_SCORE) {
            reasons += blockers.ifEmpty { listOf("Score below $WATCH_SCORE") }
            return result(Signal.WAIT)
        }

        val entry = s3.last()
        val before = s3[s3.size - 2]
        val triggered = if (side == Side.CE) entry.close > before.high else entry.close < before.low
        val volumeConfirms = highVolume &&
            (if (side == Side.CE) last.close > last.open else last.close < last.open)
        if (!volumeConfirms) reasons += "Volume not above average"
        if (best < BUY_SCORE || !triggered || !volumeConfirms || stretched) {
            if (!triggered) reasons += "Waiting for 3 min entry candle"
            return result(Signal.WATCH)
        }
        return result(if (side == Side.CE) Signal.BUY_CE else Signal.BUY_PE)
    }

    fun stopLoss(entryPremium: Double) = entryPremium * SL_FRACTION

    fun target(entryPremium: Double) = entryPremium * TARGET_FRACTION
}
