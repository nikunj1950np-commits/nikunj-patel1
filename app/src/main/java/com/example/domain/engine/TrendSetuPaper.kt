package com.example.domain.engine

/** Paper-trade arithmetic for TrendSetu. No orders are ever placed. */
object TrendSetuPaper {
    /** Assumed round-trip charges and slippage per unit, the same as the backtest. */
    const val COST = 2.0

    data class Position(
        val date: String,
        val side: String,
        val strike: Int,
        val expiry: String,
        val entry: Double,
        val quantity: Int,
        val exit: Double? = null,
        val tag: String = "SCORE",
        val index: String = "NIFTY"
    )

    fun netPnl(p: Position): Double = p.exit?.let { (it - p.entry - COST) * p.quantity } ?: 0.0

    /** -1.0 is a loss equal to the planned stop, which counts as 1% of capital. */
    fun riskUnits(p: Position): Double =
        p.exit?.let { (it - p.entry - COST) / (p.entry - TrendSetuSignalEngine.stopLoss(p.entry) + COST) } ?: 0.0

    /** Trades opened on [date] and their combined result, for the daily limits. */
    fun dayStats(all: List<Position>, date: String): Pair<Int, Double> {
        val today = all.filter { it.date == date }
        return today.size to today.sumOf { riskUnits(it) }
    }
}
