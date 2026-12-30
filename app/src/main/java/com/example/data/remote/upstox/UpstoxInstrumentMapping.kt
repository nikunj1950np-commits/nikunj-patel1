package com.example.data.remote.upstox

import com.example.data.local.UpstoxInstrumentEntity
import java.util.Locale

/**
 * Official Upstox V3 Instrument Mapping & Master Key Resolver.
 *
 * Invariant: Never send internal app symbol keys (such as ^NSEI or ^NSEBANK) over the wire to Upstox.
 * Upstox V3 expects official instrument keys formatted as [segment]|[identifier].
 */
object UpstoxInstrumentMapping {

    // Official Confirmed Upstox V3 Instrument Keys
    const val UPSTOX_KEY_NIFTY_50 = "NSE_INDEX|Nifty 50"
    const val UPSTOX_KEY_NIFTY_BANK = "NSE_INDEX|Nifty Bank"
    const val UPSTOX_KEY_SENSEX = "BSE_INDEX|SENSEX"
    const val UPSTOX_KEY_FINNIFTY = "NSE_INDEX|Nifty Fin Service"
    const val UPSTOX_KEY_MIDCPNIFTY = "NSE_INDEX|NIFTY MID SELECT"
    const val UPSTOX_KEY_INDIA_VIX = "NSE_INDEX|India VIX"

    // App Internal Symbol Keys
    const val APP_SYMBOL_NIFTY_50 = "^NSEI"
    const val APP_SYMBOL_NIFTY_BANK = "^NSEBANK"
    const val APP_SYMBOL_SENSEX = "^BSESN"
    const val APP_SYMBOL_FINNIFTY = "^CNXFIN"
    const val APP_SYMBOL_MIDCPNIFTY = "^NSEMDCP50"
    const val APP_SYMBOL_INDIA_VIX = "^INDIAVIX"

    /**
     * Legacy default WebSocket set preserved for Phase 5.5 / 5.6 compatibility tests.
     */
    val OFFICIAL_DEFAULT_SUBSCRIPTIONS: Set<String> = setOf(
        UPSTOX_KEY_NIFTY_50,
        UPSTOX_KEY_NIFTY_BANK
    )

    /**
     * Core Tier-1 Indian benchmark indices subscribed on WebSocket startup (NIFTY 50, BANK NIFTY, SENSEX).
     */
    val OFFICIAL_CORE_INDEX_SUBSCRIPTIONS: Set<String> = setOf(
        UPSTOX_KEY_NIFTY_50,
        UPSTOX_KEY_NIFTY_BANK,
        UPSTOX_KEY_SENSEX
    )

    /**
     * Primary option-buying underlyings tracked for 3m/15m live candles (NIFTY 50 & SENSEX).
     */
    val CORE_NIFTY_SENSEX_KEYS: Set<String> = setOf(
        UPSTOX_KEY_NIFTY_50,
        UPSTOX_KEY_SENSEX
    )

    fun isCoreIndexInstrumentKey(upstoxInstrumentKey: String): Boolean {
        return upstoxInstrumentKey.trim() in OFFICIAL_CORE_INDEX_SUBSCRIPTIONS
    }

    /**
     * Maps an incoming Upstox V3 instrument key to the app's internal symbol.
     */
    fun toAppSymbol(upstoxInstrumentKey: String): String? {
        return when (upstoxInstrumentKey.trim()) {
            UPSTOX_KEY_NIFTY_50 -> APP_SYMBOL_NIFTY_50
            UPSTOX_KEY_NIFTY_BANK -> APP_SYMBOL_NIFTY_BANK
            UPSTOX_KEY_SENSEX -> APP_SYMBOL_SENSEX
            UPSTOX_KEY_FINNIFTY -> APP_SYMBOL_FINNIFTY
            UPSTOX_KEY_MIDCPNIFTY -> APP_SYMBOL_MIDCPNIFTY
            UPSTOX_KEY_INDIA_VIX -> APP_SYMBOL_INDIA_VIX
            else -> null
        }
    }

    /**
     * Converts a known index internal symbol/alias to the official Upstox V3 instrument key.
     * Rejects unmapped symbols from being sent to Upstox.
     */
    fun toUpstoxKey(appSymbol: String): String? {
        return when (appSymbol.trim().uppercase(Locale.US)) {
            APP_SYMBOL_NIFTY_50, "NIFTY", "NIFTY 50", "NIFTY50" -> UPSTOX_KEY_NIFTY_50
            APP_SYMBOL_NIFTY_BANK, "BANKNIFTY", "NIFTY BANK", "BANK NIFTY" -> UPSTOX_KEY_NIFTY_BANK
            APP_SYMBOL_SENSEX, "^BSESN.BO", "BSESN", "SENSEX", "SENSEX 30", "BSE SENSEX", "BSE:SENSEX", "BSE:SENSEX 30", "S&P BSE SENSEX" -> UPSTOX_KEY_SENSEX
            APP_SYMBOL_FINNIFTY, "FINNIFTY", "NIFTY FIN SERVICE", "NIFTY FINANCIAL SERVICES" -> UPSTOX_KEY_FINNIFTY
            APP_SYMBOL_MIDCPNIFTY, "MIDCPNIFTY", "MIDCAP NIFTY", "NIFTY MID SELECT" -> UPSTOX_KEY_MIDCPNIFTY
            APP_SYMBOL_INDIA_VIX, "INDIAVIX", "INDIA VIX" -> UPSTOX_KEY_INDIA_VIX
            else -> null
        }
    }

    /**
     * Resolves an official Upstox index instrument key strictly from parsed master records.
     * Returns null if that index is NOT confirmed present in [registryIndices] (never guesses keys).
     */
    fun resolveConfirmedIndexKey(
        appSymbolOrAlias: String,
        registryIndices: List<UpstoxInstrumentEntity>
    ): String? {
        if (registryIndices.isEmpty()) return null
        val indexRows = registryIndices.filter {
            it.segment == UpstoxInstrumentMasterParser.SEGMENT_NSE_INDEX ||
                it.segment == UpstoxInstrumentMasterParser.SEGMENT_BSE_INDEX
        }
        if (indexRows.isEmpty()) return null

        val expectedKey = toUpstoxKey(appSymbolOrAlias)
        if (expectedKey != null) {
            indexRows.firstOrNull { it.instrumentKey.equals(expectedKey, ignoreCase = true) }
                ?.let { return it.instrumentKey }
        }

        val normalizedQuery = normalizeIndexToken(appSymbolOrAlias)
        if (normalizedQuery.isEmpty()) return null

        return indexRows.firstOrNull { row ->
            normalizeIndexToken(row.tradingSymbol) == normalizedQuery ||
                normalizeIndexToken(row.name) == normalizedQuery ||
                normalizeIndexToken(row.instrumentKey.substringAfter('|', "")) == normalizedQuery
        }?.instrumentKey
    }

    /**
     * Returns a map of canonical App Symbol -> Confirmed Upstox Instrument Key present in the synced master.
     */
    fun resolveConfirmedIndexKeys(
        registryIndices: List<UpstoxInstrumentEntity>
    ): Map<String, String> {
        val candidates = listOf(
            APP_SYMBOL_NIFTY_50,
            APP_SYMBOL_NIFTY_BANK,
            APP_SYMBOL_SENSEX,
            APP_SYMBOL_FINNIFTY,
            APP_SYMBOL_MIDCPNIFTY,
            APP_SYMBOL_INDIA_VIX
        )
        val resolved = LinkedHashMap<String, String>()
        candidates.forEach { appSym ->
            resolveConfirmedIndexKey(appSym, registryIndices)?.let { officialKey ->
                resolved[appSym] = officialKey
            }
        }
        return resolved
    }

    private fun normalizeIndexToken(raw: String): String {
        return raw.trim()
            .uppercase(Locale.US)
            .replace("^", "")
            .replace("_", " ")
            .replace("-", " ")
            .replace(Regex("\\s+"), " ")
    }
}
