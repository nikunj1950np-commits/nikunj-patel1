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

    data class Trade(val entryIndex: Int, val call: Boolean, val points: Double)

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

    val trendSetu = Strategy { d, now, trades, pnl, expiry ->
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
            isExpiryDay = expiry
        )
        when (r.signal) {
            TrendSetuSignalEngine.Signal.BUY_CE -> true
            TrendSetuSignalEngine.Signal.BUY_PE -> false
            else -> null
        }
    }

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

    fun run(data: Data, strategy: Strategy): List<Trade> {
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
            val (points, exit) = exitPoints(bars, i + 1, call)
            trades += Trade(i + 1, call, points)
            count++
            // 1% of capital is risked per trade, so a full stop is -1%.
            pnlPct += points / (STOP_POINTS + COST_POINTS)
            i = exit + 1
        }
        return trades
    }

    /** Same entry times with a coin-toss direction, averaged over [runs]. */
    fun randomBaseline(data: Data, trades: List<Trade>, runs: Int = 500): Double {
        if (trades.isEmpty()) return 0.0
        val random = Random(7)
        val both = trades.map {
            exitPoints(data.spot3, it.entryIndex, true).first to exitPoints(data.spot3, it.entryIndex, false).first
        }
        return (1..runs).map { both.sumOf { p -> if (random.nextBoolean()) p.first else p.second } / both.size }.average()
    }

    fun report(name: String, data: Data, trades: List<Trade>): String {
        if (trades.isEmpty()) return "$name: no trades"
        val wins = trades.filter { it.points > 0 }
        val losses = trades.filter { it.points <= 0 }
        val expectancy = trades.sumOf { it.points } / trades.size
        return "$name: ${trades.size} trades, win ${"%.0f".format(100.0 * wins.size / trades.size)}%, " +
            "avg win ${"%.1f".format(wins.map { it.points }.average().takeUnless { it.isNaN() } ?: 0.0)}, " +
            "avg loss ${"%.1f".format(losses.map { it.points }.average().takeUnless { it.isNaN() } ?: 0.0)}, " +
            "expectancy ${"%.1f".format(expectancy)} points per trade after costs, " +
            "random direction ${"%.1f".format(randomBaseline(data, trades))}, no trading 0.0"
    }
}
