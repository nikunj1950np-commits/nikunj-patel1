package com.example.domain.model

/** One paper or real trade. [date] is yyyy-MM-dd, [side] is CE or PE. */
data class TrendSetuTrade(
    val date: String,
    val side: String,
    val setupMatched: Boolean,
    val entry: Double,
    val stopLoss: Double,
    val exit: Double,
    val quantity: Int,
    val reason: String
) {
    /** Gross profit or loss of a bought option, before charges. */
    val pnl: Double get() = (exit - entry) * quantity

    fun toCsvRow(): String = listOf(
        date, side, if (setupMatched) "Yes" else "No", entry, stopLoss, exit, quantity, reason, pnl
    ).joinToString(",") { csv(it.toString()) }

    companion object {
        const val CSV_HEADER = "Date,Side,Setup matched,Entry,SL,Exit,Quantity,Reason,P&L"

        private fun csv(value: String): String {
            // A leading = + - @ would be run as a formula by spreadsheet apps.
            val safe = if (value.firstOrNull() in listOf('=', '+', '@') ||
                (value.startsWith("-") && value.toDoubleOrNull() == null)
            ) "'$value" else value
            return if (safe.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) {
                "\"" + safe.replace("\"", "\"\"") + "\""
            } else safe
        }
    }
}
