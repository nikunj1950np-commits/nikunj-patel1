package com.example.domain.engine

import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

enum class SetupSide { CE, PE }

enum class CheckStatus { PASS, FAIL, UNKNOWN }

/** READY: every check passes. WAIT: something is missing or not aligned yet. AVOID: a hard rule is broken. */
enum class SetupVerdict { READY, WAIT, AVOID }

data class SetupCheck(
    val name: String,
    val status: CheckStatus,
    val detail: String,
    val isHard: Boolean = false
)

/**
 * Inputs for the intraday setup checklist. [bars] are completed NIFTY candles (ascending), usually 3-minute.
 * [dailyBars] are completed daily candles (ascending). Missing data is reported as UNKNOWN, never as PASS.
 */
data class IntradaySetupInputs(
    val nowEpochMs: Long,
    val spot: Double?,
    val marketOpen: Boolean,
    val bars: List<OhlcvBar>,
    val dailyBars: List<OhlcvBar>,
    val expiryDate: String?
)

data class IntradaySetupResult(
    val side: SetupSide,
    val verdict: SetupVerdict,
    val checks: List<SetupCheck>
) {
    val passCount: Int get() = checks.count { it.status == CheckStatus.PASS }
}

/**
 * Advisory intraday entry checklist for a NIFTY option BUY. It never places an order and does not
 * change the 15-factor score. Rules: no entry before 09:30 or after 14:30 IST, none on expiry day,
 * and every price check needs its data. Filters improve discipline; they do not guarantee profit.
 */
object IntradaySetupEngine {
    const val OPENING_RANGE_START_MIN = 9 * 60 + 15
    const val ENTRY_START_MIN = 9 * 60 + 30
    const val ENTRY_END_MIN = 14 * 60 + 30

    /** A level within 0.2% of spot counts as "close by" (resistance for CE, support for PE). */
    const val LEVEL_NEAR_PCT = 0.002

    private const val EMA_SLOW_PERIOD = 21
    private const val EMA_FAST_PERIOD = 9
    private const val DAILY_EMA_PERIOD = 20
    private const val SUPERTREND_MIN_BARS = 12

    private val IST: TimeZone = TimeZone.getTimeZone("Asia/Kolkata")

    fun evaluate(inputs: IntradaySetupInputs, side: SetupSide): IntradaySetupResult {
        val checks = listOf(
            windowCheck(inputs),
            expiryCheck(inputs),
            openingRangeCheck(inputs, side),
            vwapCheck(inputs, side),
            emaCheck(inputs, side),
            supertrendCheck(inputs, side),
            dailyTrendCheck(inputs, side),
            pivotLevelCheck(inputs, side)
        )
        val verdict = when {
            checks.any { it.isHard && it.status == CheckStatus.FAIL } -> SetupVerdict.AVOID
            checks.any { it.status != CheckStatus.PASS } -> SetupVerdict.WAIT
            else -> SetupVerdict.READY
        }
        return IntradaySetupResult(side = side, verdict = verdict, checks = checks)
    }

    private fun windowCheck(i: IntradaySetupInputs): SetupCheck {
        val m = istMinuteOfDay(i.nowEpochMs)
        return when {
            !i.marketOpen -> SetupCheck("Entry window", CheckStatus.FAIL, "Market band hai, entry nahi.", isHard = true)
            m < ENTRY_START_MIN -> SetupCheck(
                "Entry window", CheckStatus.FAIL, "09:30 se pehle, pehle 15 min volatile hote hain.", isHard = true
            )
            m >= ENTRY_END_MIN -> SetupCheck(
                "Entry window", CheckStatus.FAIL, "14:30 ke baad, theta decay tez hota hai. Naya entry nahi.", isHard = true
            )
            else -> SetupCheck("Entry window", CheckStatus.PASS, "09:30–14:30 IST entry window.", isHard = true)
        }
    }

    private fun expiryCheck(i: IntradaySetupInputs): SetupCheck {
        val expiry = i.expiryDate?.takeIf { it.isNotBlank() }
            ?: return SetupCheck("Expiry din", CheckStatus.UNKNOWN, "Expiry date nahi mili.")
        return if (expiry == istDayKey(i.nowEpochMs)) {
            SetupCheck("Expiry din", CheckStatus.FAIL, "Aaj expiry hai, gamma aur theta bahut tez hote hain.", isHard = true)
        } else {
            SetupCheck("Expiry din", CheckStatus.PASS, "Aaj expiry nahi hai (expiry $expiry).")
        }
    }

    private fun openingRangeCheck(i: IntradaySetupInputs, side: SetupSide): SetupCheck {
        val name = "Opening range breakout"
        val spot = i.spot ?: return SetupCheck(name, CheckStatus.UNKNOWN, "Spot price nahi mili.")
        if (istMinuteOfDay(i.nowEpochMs) < ENTRY_START_MIN) {
            return SetupCheck(name, CheckStatus.UNKNOWN, "Opening range (09:15–09:30) abhi ban raha hai.")
        }
        val today = istDayKey(i.nowEpochMs)
        val openingBars = i.bars.filter {
            val ms = it.timestampSec * 1000L
            istDayKey(ms) == today &&
                istMinuteOfDay(ms) in OPENING_RANGE_START_MIN until ENTRY_START_MIN
        }
        if (openingBars.size < 3) {
            return SetupCheck(name, CheckStatus.UNKNOWN, "09:15–09:30 ki candles kam hain (${openingBars.size}).")
        }
        val orh = openingBars.maxOf { it.high }
        val orl = openingBars.minOf { it.low }
        val range = "ORH ${f(orh)} / ORL ${f(orl)}"
        return when (side) {
            SetupSide.CE -> if (spot > orh) {
                SetupCheck(name, CheckStatus.PASS, "Spot ${f(spot)} ORH ke upar. $range.")
            } else {
                SetupCheck(name, CheckStatus.FAIL, "ORH ${f(orh)} ke upar breakout nahi. $range.")
            }
            SetupSide.PE -> if (spot < orl) {
                SetupCheck(name, CheckStatus.PASS, "Spot ${f(spot)} ORL ke neeche. $range.")
            } else {
                SetupCheck(name, CheckStatus.FAIL, "ORL ${f(orl)} ke neeche breakout nahi. $range.")
            }
        }
    }

    private fun vwapCheck(i: IntradaySetupInputs, side: SetupSide): SetupCheck {
        val name = "VWAP side"
        val spot = i.spot ?: return SetupCheck(name, CheckStatus.UNKNOWN, "Spot price nahi mili.")
        val today = istDayKey(i.nowEpochMs)
        val todayBars = i.bars.filter { istDayKey(it.timestampSec * 1000L) == today }
        val vwap = TechnicalIndicatorEngine.calculateVwap(todayBars)
            ?: return SetupCheck(name, CheckStatus.UNKNOWN, "Index volume nahi aata, VWAP nahi bana.")
        val above = spot > vwap
        return when (side) {
            SetupSide.CE -> if (above) {
                SetupCheck(name, CheckStatus.PASS, "Spot ${f(spot)} VWAP ${f(vwap)} ke upar.")
            } else {
                SetupCheck(name, CheckStatus.FAIL, "Spot ${f(spot)} VWAP ${f(vwap)} ke neeche.")
            }
            SetupSide.PE -> if (!above) {
                SetupCheck(name, CheckStatus.PASS, "Spot ${f(spot)} VWAP ${f(vwap)} ke neeche.")
            } else {
                SetupCheck(name, CheckStatus.FAIL, "Spot ${f(spot)} VWAP ${f(vwap)} ke upar.")
            }
        }
    }

    private fun emaCheck(i: IntradaySetupInputs, side: SetupSide): SetupCheck {
        val name = "EMA 9 / EMA 21"
        val closes = i.bars.map { it.close }
        if (closes.size < EMA_SLOW_PERIOD) {
            return SetupCheck(name, CheckStatus.UNKNOWN, "EMA 21 ke liye ${EMA_SLOW_PERIOD}+ candles chahiye (abhi ${closes.size}).")
        }
        val fast = TechnicalIndicatorEngine.calculateEma(closes, EMA_FAST_PERIOD)
        val slow = TechnicalIndicatorEngine.calculateEma(closes, EMA_SLOW_PERIOD)
            ?: return SetupCheck(name, CheckStatus.UNKNOWN, "EMA calculate nahi hua.")
        if (fast == null) return SetupCheck(name, CheckStatus.UNKNOWN, "EMA calculate nahi hua.")
        val detail = "EMA9 ${f(fast)} / EMA21 ${f(slow)}"
        val ok = if (side == SetupSide.CE) fast > slow else fast < slow
        return SetupCheck(name, if (ok) CheckStatus.PASS else CheckStatus.FAIL, detail)
    }

    private fun supertrendCheck(i: IntradaySetupInputs, side: SetupSide): SetupCheck {
        val name = "Supertrend"
        if (i.bars.size < SUPERTREND_MIN_BARS) {
            return SetupCheck(name, CheckStatus.UNKNOWN, "Supertrend ke liye ${SUPERTREND_MIN_BARS}+ candles chahiye.")
        }
        val series = TechnicalIndicatorEngine.calculateSupertrend(i.bars)
        val bullish = series.isBullish.lastOrNull()
            ?: return SetupCheck(name, CheckStatus.UNKNOWN, "Supertrend calculate nahi hua.")
        val ok = if (side == SetupSide.CE) bullish else !bullish
        val label = if (bullish) "Bullish" else "Bearish"
        return SetupCheck(name, if (ok) CheckStatus.PASS else CheckStatus.FAIL, "Supertrend $label.")
    }

    private fun dailyTrendCheck(i: IntradaySetupInputs, side: SetupSide): SetupCheck {
        val name = "Daily trend (EMA 20)"
        val spot = i.spot ?: return SetupCheck(name, CheckStatus.UNKNOWN, "Spot price nahi mili.")
        val today = istDayKey(i.nowEpochMs)
        val completed = i.dailyBars.sortedBy { it.timestampSec }
            .filter { istDayKey(it.timestampSec * 1000L) != today }
        if (completed.size < DAILY_EMA_PERIOD) {
            return SetupCheck(name, CheckStatus.UNKNOWN, "Daily EMA 20 ke liye ${DAILY_EMA_PERIOD}+ din chahiye (abhi ${completed.size}).")
        }
        val ema = TechnicalIndicatorEngine.calculateEma(completed.map { it.close }, DAILY_EMA_PERIOD)
            ?: return SetupCheck(name, CheckStatus.UNKNOWN, "Daily EMA calculate nahi hua.")
        val ok = if (side == SetupSide.CE) spot > ema else spot < ema
        val detail = "Spot ${f(spot)} vs daily EMA20 ${f(ema)}"
        return SetupCheck(name, if (ok) CheckStatus.PASS else CheckStatus.FAIL, detail)
    }

    private fun pivotLevelCheck(i: IntradaySetupInputs, side: SetupSide): SetupCheck {
        val name = "Pivot and PDH / PDL"
        val spot = i.spot ?: return SetupCheck(name, CheckStatus.UNKNOWN, "Spot price nahi mili.")
        val today = istDayKey(i.nowEpochMs)
        val prev = i.dailyBars.sortedBy { it.timestampSec }
            .lastOrNull { istDayKey(it.timestampSec * 1000L) != today }
            ?: return SetupCheck(name, CheckStatus.UNKNOWN, "Previous day ka data nahi mila.")
        val pivot = (prev.high + prev.low + prev.close) / 3.0
        val levels = "Pivot ${f(pivot)}, PDH ${f(prev.high)}, PDL ${f(prev.low)}"
        val nearPdh = prev.high > spot && (prev.high - spot) / spot <= LEVEL_NEAR_PCT
        val nearPdl = prev.low < spot && (spot - prev.low) / spot <= LEVEL_NEAR_PCT
        return when (side) {
            SetupSide.CE -> when {
                spot <= pivot -> SetupCheck(name, CheckStatus.FAIL, "Spot pivot ke neeche. $levels.")
                nearPdh -> SetupCheck(name, CheckStatus.FAIL, "PDH resistance bilkul paas hai. $levels.")
                else -> SetupCheck(name, CheckStatus.PASS, "Spot pivot ke upar, PDH se door. $levels.")
            }
            SetupSide.PE -> when {
                spot >= pivot -> SetupCheck(name, CheckStatus.FAIL, "Spot pivot ke upar. $levels.")
                nearPdl -> SetupCheck(name, CheckStatus.FAIL, "PDL support bilkul paas hai. $levels.")
                else -> SetupCheck(name, CheckStatus.PASS, "Spot pivot ke neeche, PDL se door. $levels.")
            }
        }
    }

    internal fun istDayKey(epochMs: Long): String {
        val c = istCalendar(epochMs)
        return String.format(Locale.US, "%04d-%02d-%02d", c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH))
    }

    internal fun istMinuteOfDay(epochMs: Long): Int {
        val c = istCalendar(epochMs)
        return c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE)
    }

    private fun istCalendar(epochMs: Long): Calendar =
        Calendar.getInstance(IST).apply { timeInMillis = epochMs }

    private fun f(v: Double): String = String.format(Locale.US, "%.2f", v)
}
