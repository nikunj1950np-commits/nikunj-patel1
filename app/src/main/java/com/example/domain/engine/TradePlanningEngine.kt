package com.example.domain.engine

import java.util.Calendar
import java.util.TimeZone
import kotlin.math.floor

/**
 * Advisory-only planning for NIFTY / SENSEX option BUYING. Never places orders and never sells options.
 *
 * Fail-closed rules:
 * - Every plan needs a LIVE option premium. Otherwise it is withheld (isAvailable = false).
 * - Invalid inputs (capital, risk %, stop-loss %, lot size) are withheld with a reason, never guessed.
 */
object TradePlanningEngine {

    const val DEFAULT_RISK_PCT = 1.0
    const val DEFAULT_STOP_LOSS_PCT = 30.0
    const val DEFAULT_TARGET_PCT = 50.0

    /** Exit warning is shown this many minutes before the market close. */
    const val SQUARE_OFF_WARNING_MINUTES = 15L

    private const val MARKET_CLOSE_HOUR = 15
    private const val MARKET_CLOSE_MINUTE = 30

    /**
     * Budget and risk sizing for buying [lotSize] lots at [premium].
     * Lots are capped by both the risk budget (risk % of capital, with a stop-loss at [stopLossPct] below premium)
     * and the capital available for the premium.
     */
    data class PositionPlan(
        val isAvailable: Boolean,
        val reason: String,
        val premium: Double,
        val lotSize: Int,
        val costPerLot: Double,
        val riskPerLot: Double,
        val maxRiskAmount: Double,
        val lotsByRisk: Int,
        val lotsByBudget: Int,
        val recommendedLots: Int,
        val capitalUsed: Double,
        val capitalLeft: Double
    )

    fun buildPositionPlan(
        premium: Double?,
        premiumIsLive: Boolean,
        lotSize: Int?,
        capital: Double,
        riskPct: Double,
        stopLossPct: Double
    ): PositionPlan {
        val safeCapital = if (capital.isFinite() && capital > 0.0) capital else 0.0
        fun withheld(reason: String, premiumValue: Double = premium ?: 0.0, lot: Int = lotSize ?: 0) = PositionPlan(
            isAvailable = false,
            reason = reason,
            premium = premiumValue,
            lotSize = lot,
            costPerLot = 0.0,
            riskPerLot = 0.0,
            maxRiskAmount = 0.0,
            lotsByRisk = 0,
            lotsByBudget = 0,
            recommendedLots = 0,
            capitalUsed = 0.0,
            capitalLeft = safeCapital
        )

        if (!premiumIsLive || premium == null || !premium.isFinite() || premium <= 0.0) {
            return withheld("LIVE option premium required. Planner withheld.")
        }
        if (lotSize == null || lotSize <= 0) return withheld("Lot size unavailable.")
        if (!capital.isFinite() || capital <= 0.0) return withheld("Enter capital greater than 0.")
        if (!riskPct.isFinite() || riskPct <= 0.0 || riskPct > 100.0) {
            return withheld("Risk % must be above 0 and at most 100.")
        }
        if (!stopLossPct.isFinite() || stopLossPct <= 0.0 || stopLossPct >= 100.0) {
            return withheld("Stop-loss % must be above 0 and below 100.")
        }

        val costPerLot = premium * lotSize
        val riskPerLot = premium * (stopLossPct / 100.0) * lotSize
        val maxRisk = capital * (riskPct / 100.0)
        val lotsByRisk = floor(maxRisk / riskPerLot).toInt().coerceAtLeast(0)
        val lotsByBudget = floor(capital / costPerLot).toInt().coerceAtLeast(0)
        val recommended = minOf(lotsByRisk, lotsByBudget)
        val used = recommended * costPerLot

        if (recommended == 0) {
            return PositionPlan(
                isAvailable = false,
                reason = "Risk budget or capital is too small for 1 lot at this stop-loss. Do not take this trade at this size.",
                premium = premium,
                lotSize = lotSize,
                costPerLot = costPerLot,
                riskPerLot = riskPerLot,
                maxRiskAmount = maxRisk,
                lotsByRisk = lotsByRisk,
                lotsByBudget = lotsByBudget,
                recommendedLots = 0,
                capitalUsed = 0.0,
                capitalLeft = capital
            )
        }
        return PositionPlan(
            isAvailable = true,
            reason = "Advisory only. You place any order yourself.",
            premium = premium,
            lotSize = lotSize,
            costPerLot = costPerLot,
            riskPerLot = riskPerLot,
            maxRiskAmount = maxRisk,
            lotsByRisk = lotsByRisk,
            lotsByBudget = lotsByBudget,
            recommendedLots = recommended,
            capitalUsed = used,
            capitalLeft = capital - used
        )
    }

    enum class ExitSignal { HOLD, STOP_LOSS_HIT, TARGET_HIT }

    /**
     * Exit reference levels for a bought option, from the premium you paid ([entryPremium]).
     * The signal compares the LIVE [currentPremium] with the stop-loss and target levels.
     */
    data class ExitPlan(
        val isAvailable: Boolean,
        val reason: String,
        val entryPremium: Double,
        val currentPremium: Double?,
        val stopLossPremium: Double,
        val targetPremium: Double,
        val pnlPct: Double?,
        val signal: ExitSignal,
        val minutesToClose: Long?,
        val squareOffWarning: Boolean
    )

    fun buildExitPlan(
        entryPremium: Double?,
        currentPremium: Double?,
        premiumIsLive: Boolean,
        stopLossPct: Double,
        targetPct: Double,
        nowEpochMs: Long
    ): ExitPlan {
        val minutesToClose = minutesToMarketClose(nowEpochMs)
        val squareOff = minutesToClose != null && minutesToClose <= SQUARE_OFF_WARNING_MINUTES
        val entry = entryPremium ?: 0.0

        fun withheld(reason: String) = ExitPlan(
            isAvailable = false,
            reason = reason,
            entryPremium = entry,
            currentPremium = currentPremium,
            stopLossPremium = 0.0,
            targetPremium = 0.0,
            pnlPct = null,
            signal = ExitSignal.HOLD,
            minutesToClose = minutesToClose,
            squareOffWarning = squareOff
        )

        if (entryPremium == null || !entryPremium.isFinite() || entryPremium <= 0.0) {
            return withheld("Enter the premium you paid.")
        }
        if (!stopLossPct.isFinite() || stopLossPct <= 0.0 || stopLossPct >= 100.0) {
            return withheld("Stop-loss % must be above 0 and below 100.")
        }
        if (!targetPct.isFinite() || targetPct <= 0.0) return withheld("Target % must be above 0.")
        if (!premiumIsLive || currentPremium == null || !currentPremium.isFinite() || currentPremium <= 0.0) {
            return withheld("LIVE option premium required for the exit signal.")
        }

        val stopLoss = entryPremium * (1.0 - stopLossPct / 100.0)
        val target = entryPremium * (1.0 + targetPct / 100.0)
        val signal = when {
            currentPremium <= stopLoss -> ExitSignal.STOP_LOSS_HIT
            currentPremium >= target -> ExitSignal.TARGET_HIT
            else -> ExitSignal.HOLD
        }
        return ExitPlan(
            isAvailable = true,
            reason = "Advisory only. Exit is your decision.",
            entryPremium = entryPremium,
            currentPremium = currentPremium,
            stopLossPremium = stopLoss,
            targetPremium = target,
            pnlPct = (currentPremium - entryPremium) / entryPremium * 100.0,
            signal = signal,
            minutesToClose = minutesToClose,
            squareOffWarning = squareOff
        )
    }

    /** Minutes until 15:30 IST on an open trading day, or null when the market is closed. */
    internal fun minutesToMarketClose(nowEpochMs: Long): Long? {
        if (!MarketSessionEngine.evaluateSession(nowEpochMs).isIndianExchangeOpen) return null
        val close = Calendar.getInstance(TimeZone.getTimeZone("Asia/Kolkata")).apply {
            timeInMillis = nowEpochMs
            set(Calendar.HOUR_OF_DAY, MARKET_CLOSE_HOUR)
            set(Calendar.MINUTE, MARKET_CLOSE_MINUTE)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val diffMs = close.timeInMillis - nowEpochMs
        return if (diffMs <= 0L) null else diffMs / 60_000L
    }
}
