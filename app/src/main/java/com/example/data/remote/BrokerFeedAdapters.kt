package com.example.data.remote

import com.example.BuildConfig
import com.example.domain.model.DerivativesChainSnapshot
import com.example.domain.model.GlobalSearchSuggestion

/**
 * Phase 4 Readiness: Clean read-only provider contracts for future dedicated broker
 * and US exchange adapters (Upstox, Zerodha Kite, Polygon/Alpaca/Finnhub).
 *
 * Strict Policy Guard:
 * - Strictly READ-ONLY market data & analytics contracts.
 * - Automatic order placement / broker execution is permanently disabled (`ordersSupported = false`).
 * - Never fabricates prices or option chains when credentials are unconfigured.
 */
data class BrokerOptionChainCapabilities(
    val supportsNseIndexChains: Boolean,
    val supportsBseSensexChain: Boolean,
    val supportsStockFnOChains: Boolean,
    val supportsWebSocketTicks: Boolean,
    val ordersSupported: Boolean = false
)

interface BrokerFeedReadinessAdapter {
    val brokerId: String
    val displayName: String
    val capabilities: BrokerOptionChainCapabilities
    fun isConfigured(): Boolean
    suspend fun fetchLiveIndexDerivatives(nseIndexSymbol: String): DerivativesChainSnapshot?
    suspend fun fetchTickQuotes(symbols: List<String>): Map<String, QuickLiveQuote>
}

interface DedicatedUsFeedProvider {
    val providerId: String
    val displayName: String
    val ordersSupported: Boolean
        get() = false
    fun isConfigured(): Boolean
    suspend fun searchUsEquities(query: String): List<GlobalSearchSuggestion>
}

/**
 * Upstox v2/v3 read-only market-data readiness adapter (requires BROKER_API_KEY in AI Studio Secrets).
 */
class UpstoxFeedReadinessAdapter : BrokerFeedReadinessAdapter {
    override val brokerId: String = "UPSTOX_READONLY"
    override val displayName: String = "Upstox v2 Read-Only Market Data"
    override val capabilities = BrokerOptionChainCapabilities(
        supportsNseIndexChains = true,
        supportsBseSensexChain = true,
        supportsStockFnOChains = true,
        supportsWebSocketTicks = true,
        ordersSupported = false
    )

    override fun isConfigured(): Boolean =
        BuildConfig.BROKER_API_KEY.isNotBlank() &&
            BuildConfig.BROKER_API_KEY != "UNSET" &&
            BuildConfig.BROKER_API_SECRET.isNotBlank() &&
            BuildConfig.BROKER_API_SECRET != "UNSET"

    override suspend fun fetchLiveIndexDerivatives(nseIndexSymbol: String): DerivativesChainSnapshot? = null

    override suspend fun fetchTickQuotes(symbols: List<String>): Map<String, QuickLiveQuote> = emptyMap()
}

/**
 * Zerodha Kite Connect read-only quote readiness adapter (requires BROKER_API_KEY in AI Studio Secrets).
 */
class KiteFeedReadinessAdapter : BrokerFeedReadinessAdapter {
    override val brokerId: String = "ZERODHA_KITE_READONLY"
    override val displayName: String = "Zerodha Kite Connect Read-Only Feed"
    override val capabilities = BrokerOptionChainCapabilities(
        supportsNseIndexChains = true,
        supportsBseSensexChain = true,
        supportsStockFnOChains = true,
        supportsWebSocketTicks = true,
        ordersSupported = false
    )

    override fun isConfigured(): Boolean =
        BuildConfig.BROKER_API_KEY.isNotBlank() && BuildConfig.BROKER_API_KEY != "UNSET"

    override suspend fun fetchLiveIndexDerivatives(nseIndexSymbol: String): DerivativesChainSnapshot? = null

    override suspend fun fetchTickQuotes(symbols: List<String>): Map<String, QuickLiveQuote> = emptyMap()
}

/**
 * IIFL Read-Only Backend Proxy Adapter (personal use; zero API secrets or tokens in Android APK).
 * Communicates strictly with the user's private HTTPS backend server, which handles IIFL
 * authentication, checksums, and read-only upstream market data proxying.
 */
class IiflReadOnlyBackendAdapter(
    private val isBackendConfigured: () -> Boolean = { false }
) : BrokerFeedReadinessAdapter {
    override val brokerId: String = "IIFL_READONLY_BACKEND"
    override val displayName: String = "IIFL Read-Only Backend Proxy (No Secrets in APK)"
    override val capabilities = BrokerOptionChainCapabilities(
        supportsNseIndexChains = true,
        supportsBseSensexChain = true,
        supportsStockFnOChains = true,
        supportsWebSocketTicks = false,
        ordersSupported = false
    )

    override fun isConfigured(): Boolean = isBackendConfigured()

    override suspend fun fetchLiveIndexDerivatives(nseIndexSymbol: String): DerivativesChainSnapshot? = null

    override suspend fun fetchTickQuotes(symbols: List<String>): Map<String, QuickLiveQuote> = emptyMap()
}

/**
 * Dedicated US feed readiness contract (e.g., Alpaca / Polygon / Finnhub read-only equity telemetry).
 */
class UsMarketFeedReadinessAdapter : DedicatedUsFeedProvider {
    override val providerId: String = "US_EQUITY_READONLY"
    override val displayName: String = "US Equity Dedicated Feed (Read-Only Readiness)"

    override fun isConfigured(): Boolean = false

    override suspend fun searchUsEquities(query: String): List<GlobalSearchSuggestion> = emptyList()
}

object MarketProviderRegistry {
    val brokerAdapters: List<BrokerFeedReadinessAdapter> = listOf(
        IiflReadOnlyBackendAdapter(),
        UpstoxFeedReadinessAdapter(),
        KiteFeedReadinessAdapter()
    )
    val usFeedAdapter: DedicatedUsFeedProvider = UsMarketFeedReadinessAdapter()

    fun activeBrokerReadinessSummary(): String {
        val configured = brokerAdapters.filter { it.isConfigured() }
        return if (configured.isEmpty()) {
            "Upstox V3 & official NSE feeds active (read-only). Configure IIFL Read-Only Backend URL in Settings for private IIFL market feeds."
        } else {
            "Read-only adapter configured: ${configured.joinToString { it.displayName }} (auto-orders disabled)."
        }
    }
}
