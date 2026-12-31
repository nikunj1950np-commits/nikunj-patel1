package com.example.backtest

import com.example.domain.engine.NiftySimpleRulesEngine
import com.example.domain.engine.OhlcvBar
import com.example.domain.engine.TechnicalIndicatorEngine
import com.example.domain.engine.TrendSetuSignalEngine
import kotlin.random.Random

/**
 * Index-point backtest. It has no option premiums, so stop and target are NIFTY points that
 * stand in for 20% / 40% of an assumed ATM premium (120 rupees, delta 0.5). Theta, IV and
 * gaps through the stop are not modelled, so real option results are likely to be worse.
 */
object TrendSetuBacktest {
    const val STOP_POINTS = 48.0
    const val TARGET_POINTS = 96.0
    const val COST_POINTS = 4.0
    private const val SQUARE_OFF_MIN = 15 * 60 + 10
    private const val IST = 19_800L
    private const val DAY = 86_400L

    data class Data(
        val spot3: List<OhlcvBar>,
        val spot5: List<OhlcvBar>,
        val spot15: List<OhlcvBar>,
        val fut5: List<OhlcvBar>,
        val daily: List<OhlcvBar>
    )

    data class Trade(val entryIndex: Int, val call: Boolean, val points: Double, val riskUnits: Double)

    /** [points] is net of costs; [riskUnits] is -1 for a loss equal to the planned stop. */
    data class Exit(val points: Double, val exitIndex: Int, val riskUnits: Double)

    fun interface ExitModel {
        /** Null when the trade cannot be priced. */
        fun exit(data: Data, entryIndex: Int, call: Boolean): Exit?
    }

    val indexExit = ExitModel { data, from, call ->
        val (points, at) = exitPoints(data.spot3, from, call)
        Exit(points, at, points / (STOP_POINTS + COST_POINTS))
    }

    data class Quote(val time: Long, val open: Double, val high: Double, val low: Double, val close: Double)
    data class Contract(val expiryDay: Long, val strike: Int, val call: Boolean)

    /** Assumed round-trip brokerage, taxes and slippage, in premium rupees per unit. */
    const val PREMIUM_COST = 2.0

    /**
     * Buys the ATM option of the nearest expiry at the entry bar's open. A bar that opens below the
     * stop fills at the open; a bar touching both levels counts as the stop.
     */
    fun premiumExit(
        chain: Map<Contract, List<Quote>>,
        stopFraction: Double = TrendSetuSignalEngine.SL_FRACTION,
        targetFraction: Double = TrendSetuSignalEngine.TARGET_FRACTION
    ): ExitModel {
        val expiries = chain.keys.map { it.expiryDay }.distinct().sorted()
        return ExitModel model@{ data, from, call ->
            val start = data.spot3[from].timestampSec
            val expiry = expiries.firstOrNull { it >= day(start) } ?: return@model null
            val strike = Math.round(data.spot3[from - 1].close / 50).toInt() * 50
            val quotes = chain[Contract(expiry, strike, call)] ?: return@model null
            var i = quotes.indexOfFirst { it.time == start }
            if (i < 0) return@model null
            val entry = quotes[i].open
            if (entry <= 0) return@model null
            val stop = entry * stopFraction
            val target = entry * targetFraction
            var price: Double
            while (true) {
                val b = quotes[i]
                if (b.low <= stop) {
                    price = minOf(b.open, stop)
                    break
                }
                if (b.high >= target) {
                    price = maxOf(b.open, target)
                    break
                }
                val next = quotes.getOrNull(i + 1)
                if (next == null || day(next.time) != day(start) || minute(b.time) + 3 >= SQUARE_OFF_MIN) {
                    price = b.close
                    break
                }
                i++
            }
            val net = price - entry - PREMIUM_COST
            var at = from
            while (at + 1 < data.spot3.size && data.spot3[at].timestampSec < quotes[i].time) at++
            Exit(net, at, net / (entry - stop + PREMIUM_COST))
        }
    }

    /** Returns true for CE, false for PE, null for no trade. */
    fun interface Strategy {
        fun signal(data: Data, now: Long, trades: Int, pnlPct: Double, expiry: Boolean): Boolean?
    }

    private fun day(t: Long) = (t + IST) / DAY
    private fun minute(t: Long) = (((t + IST) % DAY) / 60).toInt()

    /** NIFTY weekly expiry is Tuesday, or the trading day before it when Tuesday is a holiday. */
    fun expiryDays(tradingDays: List<Long>): Set<Long> = tradingDays.mapNotNull { d ->
        // Epoch day 0 was a Thursday, so Tuesday is remainder 5.
        val tuesday = d + Math.floorMod(5L - d, 7L)
        tradingDays.filter { it <= tuesday && it > tuesday - 7 }.maxOrNull()
    }.toSet()

    /** Closed bars at [now], at most [keep] of them. Bars are sorted by time. */
    private fun upTo(bars: List<OhlcvBar>, minutes: Int, now: Long, keep: Int = 200): List<OhlcvBar> {
        var lo = 0
        var hi = bars.size
        while (lo < hi) {
            val mid = (lo + hi) / 2
            if (bars[mid].timestampSec + minutes * 60 <= now) lo = mid + 1 else hi = mid
        }
        return bars.subList(maxOf(0, lo - keep), lo)
    }

    fun trendSetuWith(adxMin: Double = TrendSetuSignalEngine.ADX_MIN, lastEntryMin: Int = 24 * 60) = Strategy { d, now, trades, pnl, expiry ->
        if (minute(now) >= lastEntryMin) return@Strategy null
        val prev = d.daily.lastOrNull { day(it.timestampSec) < day(now) } ?: return@Strategy null
        val r = TrendSetuSignalEngine.evaluate(
            spot3m = upTo(d.spot3, 3, now),
            spot5m = upTo(d.spot5, 5, now),
            spot15m = upTo(d.spot15, 15, now),
            futures5m = upTo(d.fut5, 5, now),
            previousDay = TrendSetuSignalEngine.PreviousDay(prev.high, prev.low, prev.close),
            nowSec = now,
            tradesToday = trades,
            dayPnlPct = pnl,
            isExpiryDay = expiry,
            adxMin = adxMin
        )
        when (r.signal) {
            TrendSetuSignalEngine.Signal.BUY_CE -> true
            TrendSetuSignalEngine.Signal.BUY_PE -> false
            else -> null
        }
    }

    val trendSetu = trendSetuWith()

    /** The older -4..+4 rules already in the app, for comparison. */
    val simpleRules = Strategy { d, now, trades, pnl, expiry ->
        val spot = upTo(d.spot5, 5, now)
        val fut = upTo(d.fut5, 5, now)
        val today = fut.filter { day(it.timestampSec) == day(now) }
        val opening = TrendSetuSignalEngine.openingRange(spot, now)
        val last = spot.lastOrNull() ?: return@Strategy null
        val closes = spot.map { it.close }
        val vwap = TechnicalIndicatorEngine.calculateVwap(today)
        val ema9 = TechnicalIndicatorEngine.calculateEma(closes, 9)
        val ema21 = TechnicalIndicatorEngine.calculateEma(closes, 21)
        val rsi = TechnicalIndicatorEngine.calculateRsi(closes)
        val macd = TechnicalIndicatorEngine.calculateMacd(closes)
        if (opening == null || today.size < 2 || vwap == null || ema9 == null || ema21 == null ||
            rsi == null || macd == null || day(last.timestampSec) != day(now)
        ) return@Strategy null
        val f = today.last()
        val decision = NiftySimpleRulesEngine.evaluate(
            NiftySimpleRulesEngine.Inputs(
                minuteOfDayIst = minute(now), isExpiryDay = expiry,
                // Price against VWAP must use the same instrument, so shift by the futures basis.
                spot = f.close, vwap = vwap, ema9 = ema9 + (f.close - last.close),
                ema21 = ema21 + (f.close - last.close), rsi14 = rsi, macdHist = macd.histogram,
                openingRangeHigh = opening.high, openingRangeLow = opening.low,
                candleOpen = last.open, candleClose = last.close,
                candleVolume = f.volume.toDouble(),
                avgVolume = fut.dropLast(1).takeLast(20).map { it.volume }.average(),
                premium = 120.0, lotSize = 1, capital = 1_000_000.0,
                tradesToday = trades, dayPnlPct = pnl
            )
        )
        when (decision.action) {
            NiftySimpleRulesEngine.Action.CE -> true
            NiftySimpleRulesEngine.Action.PE -> false
            else -> null
        }
    }

    /** Exit on 3 min bars from [from]. If one bar touches both levels, the stop counts first. */
    fun exitPoints(bars: List<OhlcvBar>, from: Int, call: Boolean): Pair<Double, Int> {
        val entry = bars[from].open
        val sign = if (call) 1.0 else -1.0
        var i = from
        while (true) {
            val b = bars[i]
            val worst = sign * ((if (call) b.low else b.high) - entry)
            val best = sign * ((if (call) b.high else b.low) - entry)
            if (worst <= -STOP_POINTS) return -STOP_POINTS - COST_POINTS to i
            if (best >= TARGET_POINTS) return TARGET_POINTS - COST_POINTS to i
            val next = bars.getOrNull(i + 1)
            if (next == null || day(next.timestampSec) != day(b.timestampSec) ||
                minute(b.timestampSec) + 3 >= SQUARE_OFF_MIN
            ) return sign * (b.close - entry) - COST_POINTS to i
            i++
        }
    }

    fun run(data: Data, strategy: Strategy, model: ExitModel = indexExit): List<Trade> {
        val bars = data.spot3
        val expiry = expiryDays(bars.map { day(it.timestampSec) }.distinct())
        val futureDays = data.fut5.map { day(it.timestampSec) }.toSet()
        val trades = mutableListOf<Trade>()
        var today = -1L
        var count = 0
        var pnlPct = 0.0
        var i = 0
        while (i < bars.size - 1) {
            val d = day(bars[i].timestampSec)
            if (d != today) {
                today = d
                count = 0
                pnlPct = 0.0
            }
            val now = bars[i].timestampSec + 180
            val next = bars[i + 1]
            val call = if (d in futureDays && day(next.timestampSec) == d) {
                strategy.signal(data, now, count, pnlPct, d in expiry)
            } else null
            if (call == null) {
                i++
                continue
            }
            val result = model.exit(data, i + 1, call)
            if (result == null) {
                i++
                continue
            }
            trades += Trade(i + 1, call, result.points, result.riskUnits)
            count++
            // 1% of capital is risked per trade, so a full stop is -1%.
            pnlPct += result.riskUnits
            i = maxOf(result.exitIndex, i + 1) + 1
        }
        return trades
    }

    /** Same entry times with a coin-toss direction, averaged over [runs]. */
    fun randomBaseline(data: Data, trades: List<Trade>, model: ExitModel = indexExit, runs: Int = 500): Double {
        if (trades.isEmpty()) return 0.0
        val random = Random(7)
        val both = trades.mapNotNull {
            val up = model.exit(data, it.entryIndex, true)
            val down = model.exit(data, it.entryIndex, false)
            if (up == null || down == null) null else up.points to down.points
        }
        if (both.isEmpty()) return 0.0
        return (1..runs).map { both.sumOf { p -> if (random.nextBoolean()) p.first else p.second } / both.size }.average()
    }

    /** Trades before and from [cut], so a change can be judged on months it was not picked on. */
    fun split(data: Data, trades: List<Trade>, cut: Long): String {
        val (early, late) = trades.partition { data.spot3[it.entryIndex].timestampSec < cut }
        fun part(t: List<Trade>) = if (t.isEmpty()) "no trades" else
            "${t.size} trades, ${"%.1f".format(t.sumOf { it.riskUnits })}%"
        return "Jul-Oct ${part(early)} | Nov-Dec ${part(late)}"
    }

    fun report(name: String, data: Data, trades: List<Trade>, model: ExitModel = indexExit): String {
        if (trades.isEmpty()) return "$name: no trades"
        val wins = trades.filter { it.points > 0 }
        val losses = trades.filter { it.points <= 0 }
        val expectancy = trades.sumOf { it.points } / trades.size
        return "$name: ${trades.size} trades, win ${"%.0f".format(100.0 * wins.size / trades.size)}%, " +
            "avg win ${"%.1f".format(wins.map { it.points }.average().takeUnless { it.isNaN() } ?: 0.0)}, " +
            "avg loss ${"%.1f".format(losses.map { it.points }.average().takeUnless { it.isNaN() } ?: 0.0)}, " +
            "expectancy ${"%.1f".format(expectancy)} points per trade after costs, " +
            "random direction ${"%.1f".format(randomBaseline(data, trades, model))}, no trading 0.0, " +
            "total ${"%.1f".format(trades.sumOf { it.riskUnits })}% of capital at 1% risk per trade, " +
            "first half ${"%.1f".format(trades.take(trades.size / 2).sumOf { it.riskUnits })}%, " +
            "second half ${"%.1f".format(trades.drop(trades.size / 2).sumOf { it.riskUnits })}%"
    }
}
