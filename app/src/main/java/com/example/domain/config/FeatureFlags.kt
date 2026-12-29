package com.example.domain.config

/**
 * Central scope-freeze feature flags for GlobalMarket IQ.
 *
 * Product scope is strictly NIFTY 50 and SENSEX CE/PE option buying (read-only advisory).
 * Legacy code for out-of-scope modules is preserved on disk and gated OFF by default here.
 */
object FeatureFlags {
    /** Out-of-scope: Bank Nifty options intelligence and option-chain tabs. */
    const val bankNiftyOptionsEnabled: Boolean = false

    /** Out-of-scope: Individual equity stock scanner screen and routes. */
    const val stockScannerEnabled: Boolean = false

    /** Out-of-scope: Individual equity stock deep analysis screen and routes. */
    const val stockDeepAnalysisEnabled: Boolean = false

    /** Out-of-scope: Individual equity intraday signal generation. */
    const val stockIntradaySignalsEnabled: Boolean = false

    /** Out-of-scope: Stock BUY/SELL actions in the intraday tips path. */
    const val intradayTipsStockActionsEnabled: Boolean = false

    /** Out-of-scope: Private IIFL proxy backend URL configuration and sync path. */
    const val iiflBackendEnabled: Boolean = false
}
