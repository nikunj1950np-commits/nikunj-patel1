package com.example.domain.engine

import kotlin.math.floor

/**
 * NIFTY 50 only. A transparent, rule-based test formula for paper trading.
 * It is not a proven edge: every decision carries its reasons so it can be logged and measured.
 * Advisory only: it never places orders and never shorts; a bearish view means buying a PE.
 */
object NiftySimpleRulesEngine {

    const val ENTRY_START_MIN_IST = 9 * 60 + 30   // 09:30
    const val ENTRY_END_MIN_IST = 14 * 60 + 30    // 14:30
    const val MAX_TRADES_PER_DAY = 2
    const val RISK_PER_TRADE_PCT = 1.0
    const val DAILY_LOSS_LIMIT_PCT = 2.0
    const val SL_FRACTION = 0.75                  // 25% stop on premium
    const val T1_FRACTION = 1.5                   // 50% target on premium
    const val ENTRY_SCORE_THRESHOLD = 3

    enum class Action { CE, PE, WAIT }

    data class Inputs(
        val minuteOfDayIst: Int,
        val isExpiryDay: Boolean,
        val spot: Double,
        val vwap: Double,
        val ema9: Double,
        val ema21: Double,
        val rsi14: Double,
        val macdHist: Double,
        val openingRangeHigh: Double,
        val openingRangeLow: Double,
        val candleOpen: Double,
        val candleClose: Double,
        val candleVolume: Double,
        val avgVolume: Double,
        val premium: Double,
        val lotSize: Int,
        val capital: Double,
        val tradesToday: Int,
        val dayPnlPct: Double
    )

    data class Decision(
        val action: Action,
        val score: Int,
        val trendScore: Int,
        val momentumScore: Int,
        val levelScore: Int,
        val participationScore: Int,
        val reasons: List<String>,
        val lots: Int,
        val stopLossPremium: Double?,
        val target1Premium: Double?
    )

    fun trendScore(price: Double, vwap: Double, ema9: Double, ema21: Double): Int = when {
        price > vwap && ema9 > ema21 -> 1
        price < vwap && ema9 < ema21 -> -1
        else -> 0
    }

    fun momentumScore(rsi: Double, macdHist: Double): Int = when {
        rsi > 55.0 && macdHist > 0.0 -> 1
        rsi < 45.0 && macdHist < 0.0 -> -1
        else -> 0
    }

    fun levelScore(close: Double, orHigh: Double, orLow: Double): Int = when {
        orHigh <= 0.0 || orLow <= 0.0 -> 0
        close > orHigh -> 1
        close < orLow -> -1
        else -> 0
    }

    fun participationScore(open: Double, close: Double, volume: Double, avgVolume: Double): Int {
        if (avgVolume <= 0.0 || volume < avgVolume) return 0
        return when {
            close > open -> 1
            close < open -> -1
            else -> 0
        }
    }

    fun evaluate(i: Inputs): Decision {
        val t = trendScore(i.spot, i.vwap, i.ema9, i.ema21)
        val m = momentumScore(i.rsi14, i.macdHist)
        val l = levelScore(i.candleClose, i.openingRangeHigh, i.openingRangeLow)
        val p = participationScore(i.candleOpen, i.candleClose, i.candleVolume, i.avgVolume)
        val score = t + m + l + p

        fun wait(vararg why: String) = Decision(
            Action.WAIT, score, t, m, l, p, why.toList(), 0, null, null
        )

        val blockers = buildList {
            if (i.minuteOfDayIst < ENTRY_START_MIN_IST || i.minuteOfDayIst > ENTRY_END_MIN_IST) add("Outside 09:30–14:30 IST entry window")
            if (i.isExpiryDay) add("Expiry day: no new entries")
            if (i.tradesToday >= MAX_TRADES_PER_DAY) add("Max $MAX_TRADES_PER_DAY trades reached today")
            if (i.dayPnlPct <= -DAILY_LOSS_LIMIT_PCT) add("Daily loss limit (${DAILY_LOSS_LIMIT_PCT}%) hit: trading stopped")
        }
        if (blockers.isNotEmpty()) return wait(*blockers.toTypedArray())

        val action = when {
            score >= ENTRY_SCORE_THRESHOLD -> Action.CE
            score <= -ENTRY_SCORE_THRESHOLD -> Action.PE
            else -> Action.WAIT
        }
        if (action == Action.WAIT) return wait("Score $score: need ≥ +$ENTRY_SCORE_THRESHOLD or ≤ -$ENTRY_SCORE_THRESHOLD")

        val sl = i.premium * SL_FRACTION
        val t1 = i.premium * T1_FRACTION
        val riskPerUnit = i.premium - sl
        val riskAmount = i.capital * RISK_PER_TRADE_PCT / 100.0
        val units = if (riskPerUnit > 0.0) floor(riskAmount / riskPerUnit).toInt() else 0
        val lots = if (i.lotSize > 0) units / i.lotSize else 0
        if (lots < 1) {
            return wait("Score $score allows ${action.name}, but risk ₹${"%.0f".format(riskAmount)} cannot buy one lot of ${i.lotSize}")
        }

        return Decision(
            action = action,
            score = score,
            trendScore = t,
            momentumScore = m,
            levelScore = l,
            participationScore = p,
            reasons = listOf("Score $score (${action.name}) with all filters passed"),
            lots = lots,
            stopLossPremium = sl,
            target1Premium = t1
        )
    }
}
