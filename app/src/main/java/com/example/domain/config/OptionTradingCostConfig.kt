package com.example.domain.config

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.round

/**
 * Single source of truth for option-buying freshness thresholds, spread caps,
 * minimum post-cost risk/reward ratio, and statutory/broker cost assumptions.
 *
 * IMPORTANT: All monetary rates below are PROVISIONAL estimates compiled from
 * public Indian exchange/broker schedules and MUST be verified before live use.
 */
object OptionTradingCostConfig {

    /**
     * Maximum permitted age of a WebSocket option premium tick for a NEW BUY_CE / BUY_PE entry.
     * TODO: Confirm final max tick age threshold with product owner (conservative provisional: 5,000 ms).
     */
    const val OPTION_TICK_MAX_AGE_MS: Long = 5_000L

    /**
     * Maximum permitted bid-ask spread percentage computed against mid-price:
     * spreadPct = ((ask - bid) / ((ask + bid) / 2)) * 100.
     * TODO: Confirm spread cap with product owner (provisional: 3.5%).
     */
    const val MAX_OPTION_SPREAD_PCT: Double = 3.5

    /**
     * Minimum required Risk/Reward ratio (Target 1 net reward / net risk) AFTER estimated
     * round-trip charges and half-spread slippage. Below this threshold -> NO_TRADE.
     * TODO: Confirm minimum net R/R threshold with product owner (provisional: 1.2).
     */
    const val MIN_NET_RISK_REWARD_RATIO: Double = 1.2

    // -------------------------------------------------------------------------
    // Statutory & Broker Cost Schedule (Options Buying — NSE_FO & BSE_FO)
    // Source reference: Upstox published brokerage & statutory charges sheet
    // (https://upstox.com/brokerage-charges/) + NSE/BSE/SEBI circulars.
    // TODO: Verify ALL rates below against current published exchange, broker,
    //       and Finance Act schedules before relying on net R/R figures.
    // -------------------------------------------------------------------------

    /** Flat brokerage per executed order leg in INR (buy + sell = 2 orders). TODO: Verify rate. */
    const val BROKERAGE_PER_ORDER_INR: Double = 20.0

    /** NSE equity options exchange transaction charge rate (0.03503% of premium turnover). TODO: Verify rate. */
    const val NSE_OPTION_EXCHANGE_TX_RATE: Double = 0.0003503

    /** BSE equity options exchange transaction charge rate (0.0325% of premium turnover). TODO: Verify rate. */
    const val BSE_OPTION_EXCHANGE_TX_RATE: Double = 0.000325

    /** Sell-side Securities Transaction Tax (STT) on option premium (0.1% on sell leg). TODO: Verify rate. */
    const val OPTION_STT_SELL_RATE: Double = 0.001

    /** GST applied to brokerage + exchange transaction charges + SEBI fee (18%). TODO: Verify rate. */
    const val GST_RATE: Double = 0.18

    /** Buy-side Stamp Duty on option premium (0.003% on buy leg). TODO: Verify rate. */
    const val OPTION_STAMP_DUTY_BUY_RATE: Double = 0.00003

    /** SEBI turnover fee (INR 10 per crore = 0.0001% of premium turnover). TODO: Verify rate. */
    const val SEBI_TURNOVER_FEE_RATE: Double = 0.000001

    data class CostAndRrEstimate(
        val entryAsk: Double,
        val stopLoss: Double,
        val target1: Double,
        val target2: Double,
        val lotSize: Int,
        val grossRiskPerUnit: Double,
        val grossRewardT1PerUnit: Double,
        val grossRewardT2PerUnit: Double,
        val grossRrT1: Double,
        val grossRrT2: Double,
        val estimatedChargesPerUnit: Double,
        val slippagePerUnit: Double,
        val totalCostPerUnit: Double,
        val netRiskPerUnit: Double,
        val netRewardT1PerUnit: Double,
        val netRewardT2PerUnit: Double,
        val netRrT1: Double,
        val netRrT2: Double,
        val meetsMinNetRr: Boolean
    )

    fun roundToTick(value: Double, tickSize: Double): Double {
        val safeTick = if (tickSize.isFinite() && tickSize > 0.0) tickSize else 0.05
        return round(value / safeTick) * safeTick
    }

    fun computeSpreadPctFromBidAsk(bid: Double?, ask: Double?): Double? {
        if (bid == null || ask == null) return null
        if (!bid.isFinite() || !ask.isFinite()) return null
        if (bid <= 0.0 || ask <= 0.0 || ask < bid) return null
        val mid = (ask + bid) / 2.0
        if (!mid.isFinite() || mid <= 0.0) return null
        return ((ask - bid) / mid) * 100.0
    }

    /**
     * Estimates round-trip brokerage, statutory taxes, and slippage (half bid-ask spread)
     * for a 1-lot option buy from entry [ask] to [target1]/[target2] (or [stopLoss]).
     * Entry at ask already accounts for entry half-spread; exit half-spread is included in slippage.
     */
    fun estimateRoundTripCostsAndNetRr(
        entryAsk: Double,
        stopLoss: Double,
        target1: Double,
        target2: Double,
        bid: Double,
        ask: Double,
        lotSize: Int,
        isBse: Boolean = false
    ): CostAndRrEstimate {
        val safeLot = lotSize.coerceAtLeast(1)
        val exchangeRate = if (isBse) BSE_OPTION_EXCHANGE_TX_RATE else NSE_OPTION_EXCHANGE_TX_RATE

        val grossRiskPerUnit = max(entryAsk - stopLoss, 0.0)
        val grossRewardT1PerUnit = max(target1 - entryAsk, 0.0)
        val grossRewardT2PerUnit = max(target2 - entryAsk, 0.0)

        val grossRrT1 = if (grossRiskPerUnit > 0.0) grossRewardT1PerUnit / grossRiskPerUnit else 0.0
        val grossRrT2 = if (grossRiskPerUnit > 0.0) grossRewardT2PerUnit / grossRiskPerUnit else 0.0

        val buyTurnover = entryAsk * safeLot
        val sellTurnoverT1 = target1 * safeLot
        val totalTurnover = buyTurnover + sellTurnoverT1

        val brokerageTotal = BROKERAGE_PER_ORDER_INR * 2.0
        val exchangeTxTotal = totalTurnover * exchangeRate
        val sebiFeeTotal = totalTurnover * SEBI_TURNOVER_FEE_RATE
        val gstTotal = (brokerageTotal + exchangeTxTotal + sebiFeeTotal) * GST_RATE
        val sttSellTotal = sellTurnoverT1 * OPTION_STT_SELL_RATE
        val stampDutyBuyTotal = buyTurnover * OPTION_STAMP_DUTY_BUY_RATE

        val estimatedChargesPerUnit = (brokerageTotal + exchangeTxTotal + sebiFeeTotal + gstTotal + sttSellTotal + stampDutyBuyTotal) / safeLot

        // Slippage assumption: half bid-ask spread per executed leg (minimum 0.0).
        val halfSpread = max((ask - bid) / 2.0, 0.0)
        val slippagePerUnit = abs(halfSpread)
        val totalCostPerUnit = estimatedChargesPerUnit + slippagePerUnit

        val netRiskPerUnit = grossRiskPerUnit + totalCostPerUnit
        val netRewardT1PerUnit = grossRewardT1PerUnit - totalCostPerUnit
        val netRewardT2PerUnit = grossRewardT2PerUnit - totalCostPerUnit

        val netRrT1 = if (netRiskPerUnit > 0.0) netRewardT1PerUnit / netRiskPerUnit else 0.0
        val netRrT2 = if (netRiskPerUnit > 0.0) netRewardT2PerUnit / netRiskPerUnit else 0.0

        return CostAndRrEstimate(
            entryAsk = entryAsk,
            stopLoss = stopLoss,
            target1 = target1,
            target2 = target2,
            lotSize = safeLot,
            grossRiskPerUnit = grossRiskPerUnit,
            grossRewardT1PerUnit = grossRewardT1PerUnit,
            grossRewardT2PerUnit = grossRewardT2PerUnit,
            grossRrT1 = grossRrT1,
            grossRrT2 = grossRrT2,
            estimatedChargesPerUnit = estimatedChargesPerUnit,
            slippagePerUnit = slippagePerUnit,
            totalCostPerUnit = totalCostPerUnit,
            netRiskPerUnit = netRiskPerUnit,
            netRewardT1PerUnit = netRewardT1PerUnit,
            netRewardT2PerUnit = netRewardT2PerUnit,
            netRrT1 = netRrT1,
            netRrT2 = netRrT2,
            meetsMinNetRr = netRrT1 > MIN_NET_RISK_REWARD_RATIO
        )
    }
}
