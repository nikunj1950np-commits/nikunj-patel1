package com.example.domain.engine

/** Decides which TrendSetu notifications are due. No Android code, so it can be unit tested. */
object TrendSetuAlerts {

    const val REPEAT_GAP_MIN = 15
    const val SQUARE_OFF_MIN = 15 * 60 + 10
    private const val IST_OFFSET_SEC = 19_800L

    /** Opening range breakout: first 5 min close outside the 9:15-9:30 range, up to 11:30 IST. */
    data class Breakout(
        val side: String,
        val close: Double,
        val stop: Double,
        val target: Double,
        val closedAtSec: Long
    )

    fun breakout(bars5m: List<OhlcvBar>, nowSec: Long): Breakout? {
        val range = TrendSetuSignalEngine.openingRange(bars5m, nowSec) ?: return null
        val day = (nowSec + IST_OFFSET_SEC) / 86_400
        for (bar in bars5m) {
            val local = bar.timestampSec + IST_OFFSET_SEC
            val minute = local % 86_400 / 60
            if (local / 86_400 != day || minute < 9 * 60 + 30 || minute >= 11 * 60 + 30) continue
            if (bar.timestampSec + 300 > nowSec) continue
            val side = when {
                bar.close > range.high -> "CE"
                bar.close < range.low -> "PE"
                else -> continue
            }
            val stop = if (side == "CE") range.low else range.high
            return Breakout(side, bar.close, stop, bar.close + 1.5 * (bar.close - stop), bar.timestampSec + 300)
        }
        return null
    }

    data class Alert(val key: String, val title: String, val text: String)

    /**
     * [minute] is the IST minute of the day. [sent] holds the minute at which each key was last
     * sent. BUY alerts repeat only after [REPEAT_GAP_MIN]; exit alerts are sent once per trade.
     */
    fun due(
        date: String,
        minute: Int,
        signal: TrendSetuSignalEngine.Signal?,
        atmStrike: Int?,
        open: TrendSetuPaper.Position?,
        openLtp: Double?,
        sent: Map<String, Int>
    ): List<Alert> {
        if (open != null) {
            val id = "$date|${open.strike}${open.side}|${open.entry}"
            val trade = "${open.strike} ${open.side}"
            val exit = when {
                openLtp != null && openLtp <= TrendSetuSignalEngine.stopLoss(open.entry) ->
                    Alert("$id|SL", "STOP-LOSS: $trade", "Price $openLtp. Exit karo.")
                openLtp != null && openLtp >= TrendSetuSignalEngine.target(open.entry) ->
                    Alert("$id|TARGET", "TARGET: $trade", "Price $openLtp. Exit karo.")
                minute >= SQUARE_OFF_MIN -> Alert("$id|TIME", "3:10 ho gaya: $trade", "Trade band karo.")
                else -> null
            }
            // No new BUY alert while a trade is open.
            return listOfNotNull(exit).filter { it.key !in sent }
        }
        val side = when (signal) {
            TrendSetuSignalEngine.Signal.BUY_CE -> "CE"
            TrendSetuSignalEngine.Signal.BUY_PE -> "PE"
            else -> return emptyList()
        }
        val key = "$date|BUY|$side"
        val last = sent[key]
        if (last != null && minute - last < REPEAT_GAP_MIN) return emptyList()
        return listOf(Alert(key, "BUY $side ${atmStrike ?: ""}".trim(), "Paper signal. App kholkar dekho."))
    }
}
