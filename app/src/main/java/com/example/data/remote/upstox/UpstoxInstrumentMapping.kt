package com.example.data.remote.upstox

/**
 * Official Upstox V3 Instrument Mapping.
 *
 * Invariant: Never send internal app or Yahoo symbols (such as ^NSEI or ^NSEBANK) over the wire to Upstox.
 * Upstox V3 expects official instrument keys formatted as [segment]|[identifier].
 */
object UpstoxInstrumentMapping {

    // Official Upstox V3 Instrument Keys
    const val UPSTOX_KEY_NIFTY_50 = "NSE_INDEX|Nifty 50"
    const val UPSTOX_KEY_NIFTY_BANK = "NSE_INDEX|Nifty Bank"

    // App Internal / Yahoo Finance Representation
    const val APP_SYMBOL_NIFTY_50 = "^NSEI"
    const val APP_SYMBOL_NIFTY_BANK = "^NSEBANK"

    /**
     * Initial official subscriptions for Phase 4 / 4.1.
     * Strictly limited to Nifty 50 and Nifty Bank.
     */
    val OFFICIAL_DEFAULT_SUBSCRIPTIONS: Set<String> = setOf(
        UPSTOX_KEY_NIFTY_50,
        UPSTOX_KEY_NIFTY_BANK
    )

    /**
     * Maps an incoming Upstox V3 instrument key to the app's internal symbol.
     */
    fun toAppSymbol(upstoxInstrumentKey: String): String? {
        return when (upstoxInstrumentKey.trim()) {
            UPSTOX_KEY_NIFTY_50 -> APP_SYMBOL_NIFTY_50
            UPSTOX_KEY_NIFTY_BANK -> APP_SYMBOL_NIFTY_BANK
            else -> null
        }
    }

    /**
     * Converts an internal symbol to the official Upstox V3 instrument key.
     * Rejects any unmapped symbols from being sent to Upstox.
     */
    fun toUpstoxKey(appSymbol: String): String? {
        return when (appSymbol.trim().uppercase()) {
            APP_SYMBOL_NIFTY_50, "NIFTY", "NIFTY 50", "NIFTY50" -> UPSTOX_KEY_NIFTY_50
            APP_SYMBOL_NIFTY_BANK, "BANKNIFTY", "NIFTY BANK", "BANK NIFTY" -> UPSTOX_KEY_NIFTY_BANK
            else -> null
        }
    }
}
