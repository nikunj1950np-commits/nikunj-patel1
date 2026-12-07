package com.example.data.remote

import android.util.Log
import com.example.BuildConfig
import com.example.data.remote.upstox.UpstoxInstrumentMasterManager
import com.example.domain.engine.AdvancedTradingEngine
import com.example.domain.engine.IntradaySuiteEngine
import com.example.domain.engine.MarketSessionEngine
import com.example.domain.engine.NseUniverseRegistry
import com.example.domain.engine.OhlcvBar
import com.example.domain.engine.OptionsAnalyticsEngine
import com.example.domain.model.ApiConnectionStatus
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.DataStatus
import com.example.domain.model.DerivativesChainSnapshot
import com.example.domain.model.FiiDiiDerivativesData
import com.example.domain.model.FiiDiiFlowData
import com.example.domain.model.GlobalMarketRegion
import com.example.domain.model.GlobalSearchSuggestion
import com.example.domain.model.IndexListCategory
import com.example.domain.model.IndexQuote
import com.example.domain.model.MacroQuote
import com.example.domain.model.MarketUniverse
import com.example.domain.model.OptionChainStrikeRow
import com.example.domain.model.StockOptionsChainData
import com.example.domain.model.StockQuote
import com.example.domain.model.UnusualOiAlert
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.abs

data class MarketFeedBundle(
    val indices: Map<String, IndexQuote>,
    val macroQuotes: List<MacroQuote>,
    val stockQuotes: Map<String, StockQuote>,
    val fiiDiiFlow: FiiDiiFlowData,
    val connectionStatus: ApiConnectionStatus,
    val activeProviderName: String,
    val lastSyncEpochMs: Long,
    val statusDetail: String,
    val indexDailyBars: Map<String, List<OhlcvBar>> = emptyMap(),
    val niftyDerivatives: DerivativesChainSnapshot? = null,
    val bankNiftyDerivatives: DerivativesChainSnapshot? = null,
    val fiiDiiDerivatives: FiiDiiDerivativesData? = null,
    val finniftyDerivatives: DerivativesChainSnapshot? = null
)

data class ParsedStockTimeframe(
    val symbol: String,
    val timeframe: ChartTimeframe,
    val regularMarketPrice: Double,
    val previousClose: Double,
    val dayHigh: Double,
    val dayLow: Double,
    val regularMarketVolume: Long,
    val marketTimeMs: Long,
    val exchangeName: String,
    val dataStatus: DataStatus,
    val bars: List<OhlcvBar>,
    val openPrice: Double = 0.0,
    val fiftyTwoWeekHigh: Double? = null,
    val fiftyTwoWeekLow: Double? = null,
    val marketCap: Double? = null,
    val currencySymbol: String = "₹",
    val displayName: String? = null
)

data class CoreMarketStageBundle(
    val indices: Map<String, IndexQuote>,
    val indexDailyBars: Map<String, List<OhlcvBar>>,
    val macroQuotes: List<MacroQuote>,
    val lastSyncEpochMs: Long
)

data class NseDirectPublicBundle(
    val fiiDiiFlow: FiiDiiFlowData,
    val niftyDerivatives: DerivativesChainSnapshot,
    val bankNiftyDerivatives: DerivativesChainSnapshot,
    val fiiDiiDerivatives: FiiDiiDerivativesData,
    val finniftyDerivatives: DerivativesChainSnapshot? = null
)

data class QuickLiveQuote(
    val symbol: String,
    val price: Double,
    val previousClose: Double,
    val dayHigh: Double,
    val dayLow: Double,
    val volume: Long,
    val marketTimeMs: Long,
    val dataStatus: DataStatus,
    val source: String
)

/**
 * Configurable Market Data Provider interface so free public adapters or
 * broker APIs (Upstox, Zerodha Kite, Angel One, Dhan) can be swapped seamlessly.
 */
interface MarketDataProvider {
    val providerName: String
    val requiresCredentials: Boolean
    fun isConfigured(): Boolean
    suspend fun fetchFullMarketSnapshot(): MarketFeedBundle
    suspend fun fetchCoreIndicesAndMacros(): CoreMarketStageBundle? = null
    suspend fun fetchCoreBreadthStocks(): Map<String, StockQuote> = emptyMap()
    suspend fun fetchRemainingStocks(excludeSymbols: Set<String>): Map<String, StockQuote> = emptyMap()
    suspend fun fetchNseDirectBundlePublic(): NseDirectPublicBundle? = null
    suspend fun fetchQuickQuotes(symbols: List<String>): Map<String, QuickLiveQuote> = emptyMap()
    suspend fun fetchStockTimeframeBars(symbol: String, timeframe: ChartTimeframe): ParsedStockTimeframe? = null
    suspend fun searchGlobalSymbols(query: String): List<GlobalSearchSuggestion> = emptyList()
    suspend fun fetchOptionsChainForSymbol(symbol: String, selectedExpiry: String? = null): StockOptionsChainData? = null
}

/**
 * Upstox-only Market Data Provider with legacy NSE scraping completely removed (Phase 6.2).
 * NIFTY and BANK NIFTY options intelligence requires Upstox V3 / V2 feed.
 * FII/DII flow and unsupported indices return honest UNAVAILABLE states.
 */
class FreePublicMarketDataProvider(
    private val httpClient: OkHttpClient = defaultMarketHttpClient(),
    private val upstoxInstrumentManager: UpstoxInstrumentMasterManager? = null
) : MarketDataProvider {

    override val providerName: String = "Upstox V3 Market Data Feed"
    override val requiresCredentials: Boolean = false
    override fun isConfigured(): Boolean = true

    override suspend fun fetchCoreIndicesAndMacros(): CoreMarketStageBundle = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val idxMap = INDEX_SPECS.associate { (sym, en, hi) ->
            sym to unavailableIndexQuote(sym, en, hi, now)
        }
        val macroList = MACRO_SPECS.map { spec ->
            unavailableMacroQuote(spec, now)
        } + MacroQuote(
            id = "GIFTNIFTY",
            symbol = "GIFTNIFTY",
            labelEn = "GIFT NIFTY (NSE IX)",
            labelHi = "GIFT निफ्टी (NSE IX)",
            unit = "",
            price = null,
            changePercent = null,
            dataStatus = DataStatus.UNAVAILABLE,
            source = "NSE IX (Authorized Feed Required)",
            lastUpdatedEpochMs = now
        )

        CoreMarketStageBundle(
            indices = idxMap,
            indexDailyBars = emptyMap(),
            macroQuotes = macroList,
            lastSyncEpochMs = now
        )
    }

    override suspend fun fetchCoreBreadthStocks(): Map<String, StockQuote> = emptyMap()

    override suspend fun fetchRemainingStocks(excludeSymbols: Set<String>): Map<String, StockQuote> = emptyMap()

    override suspend fun fetchNseDirectBundlePublic(): NseDirectPublicBundle = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val today = SimpleDateFormat("dd-MMM-yyyy", Locale.US).format(Date(now))
        NseDirectPublicBundle(
            fiiDiiFlow = FiiDiiFlowData(
                dateStr = today,
                fiiBuyCrore = null,
                fiiSellCrore = null,
                fiiNetCrore = null,
                diiBuyCrore = null,
                diiSellCrore = null,
                diiNetCrore = null,
                dataStatus = DataStatus.UNAVAILABLE,
                source = "Upstox / Authorized Feed Required",
                statusNote = "Legacy NSE scraping removed (Phase 6.2). Authorized Upstox broker feed required for FII/DII flow."
            ),
            niftyDerivatives = unavailableDerivatives("NIFTY 50", now, "Legacy NSE scraping removed (Phase 6.2). Use Upstox V3 Option Chain."),
            bankNiftyDerivatives = unavailableDerivatives("BANK NIFTY", now, "Legacy NSE scraping removed (Phase 6.2). Use Upstox V3 Option Chain."),
            fiiDiiDerivatives = FiiDiiDerivativesData(
                indexFuturesLong = null,
                indexFuturesShort = null,
                fiiOptionsSummary = "Unavailable",
                dataStatus = DataStatus.UNAVAILABLE,
                source = "Authorized Feed Required",
                statusNote = "Legacy NSE scraping removed (Phase 6.2)."
            ),
            finniftyDerivatives = unavailableDerivatives("FINNIFTY", now, "FINNIFTY options intelligence not supported / unavailable.")
        )
    }

    override suspend fun fetchQuickQuotes(symbols: List<String>): Map<String, QuickLiveQuote> = emptyMap()

    override suspend fun fetchFullMarketSnapshot(): MarketFeedBundle = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val core = fetchCoreIndicesAndMacros()
        val nseDirect = fetchNseDirectBundlePublic()

        MarketFeedBundle(
            indices = core.indices,
            macroQuotes = core.macroQuotes,
            stockQuotes = emptyMap(),
            fiiDiiFlow = nseDirect.fiiDiiFlow,
            connectionStatus = ApiConnectionStatus.OFFLINE,
            activeProviderName = providerName,
            lastSyncEpochMs = now,
            statusDetail = "Legacy NSE scraping removed (Phase 6.2). Upstox V3 handles live NIFTY/BANKNIFTY ticks.",
            indexDailyBars = core.indexDailyBars,
            niftyDerivatives = nseDirect.niftyDerivatives,
            bankNiftyDerivatives = nseDirect.bankNiftyDerivatives,
            fiiDiiDerivatives = nseDirect.fiiDiiDerivatives,
            finniftyDerivatives = nseDirect.finniftyDerivatives
        )
    }

    override suspend fun fetchStockTimeframeBars(
        symbol: String,
        timeframe: ChartTimeframe
    ): ParsedStockTimeframe? = null

    override suspend fun searchGlobalSymbols(query: String): List<GlobalSearchSuggestion> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        val manager = upstoxInstrumentManager
        if (manager != null) {
            val roomResults = runCatching {
                manager.searchLocalSuggestions(trimmed, limit = 30)
            }.getOrDefault(emptyList())
            val curatedUsAndIndices = curatedUsAndIndexSuggestions(trimmed)
            if (roomResults.isNotEmpty()) {
                val combined = if (trimmed.isBlank()) {
                    (curatedUsAndIndices + roomResults)
                } else {
                    (roomResults + curatedUsAndIndices)
                }
                return@withContext combined.distinctBy { it.symbol }.take(30)
            }
        }
        searchLocalCuratedSymbols(trimmed)
    }

    override suspend fun fetchOptionsChainForSymbol(
        symbol: String,
        selectedExpiry: String?
    ): StockOptionsChainData = withContext(Dispatchers.IO) {
        val nowMs = System.currentTimeMillis()
        val cleanSym = symbol.removeSuffix(".NS").removeSuffix(".BO")
        StockOptionsChainData(
            symbol = symbol,
            nseSymbol = cleanSym,
            isIndex = symbol.startsWith("^"),
            isFnOSupported = false,
            lotSize = null,
            expiryDates = emptyList(),
            selectedExpiry = null,
            underlyingPrice = null,
            pcr = null,
            maxPainStrike = null,
            highestCallOiStrike = null,
            highestPutOiStrike = null,
            atmIv = null,
            callWritingChange = null,
            putWritingChange = null,
            buildupSummary = "Legacy NSE scraping removed (Phase 6.2). Authorized Upstox V3 option chain integration required.",
            strikeRows = emptyList(),
            unusualOiAlerts = emptyList(),
            dataStatus = DataStatus.UNAVAILABLE,
            source = "Upstox V3 Options Chain Required",
            lastUpdatedEpochMs = nowMs,
            statusNote = "Legacy NSE scraping endpoints removed (Phase 6.2). Use Upstox V3 options feed."
        )
    }

    private fun unavailableIndexQuote(
        symbol: String,
        nameEn: String,
        nameHi: String,
        nowMs: Long
    ): IndexQuote = IndexQuote(
        symbol = symbol,
        nameEn = nameEn,
        nameHi = nameHi,
        price = null,
        change = null,
        changePercent = null,
        previousClose = null,
        dayHigh = null,
        dayLow = null,
        dataStatus = DataStatus.UNAVAILABLE,
        source = if (symbol == "^NSEI" || symbol == "^NSEBANK") "Upstox V3 Feed Required" else "Index Feed Unavailable",
        lastUpdatedEpochMs = nowMs
    )

    private fun unavailableMacroQuote(spec: MacroSpec, nowMs: Long): MacroQuote = MacroQuote(
        id = spec.id,
        symbol = spec.symbol,
        labelEn = spec.labelEn,
        labelHi = spec.labelHi,
        unit = spec.unit,
        price = null,
        changePercent = null,
        dataStatus = DataStatus.UNAVAILABLE,
        source = "Global Macro Feed Unavailable",
        lastUpdatedEpochMs = nowMs
    )

    private fun unavailableDerivatives(indexName: String, nowMs: Long, note: String) = DerivativesChainSnapshot(
        indexName = indexName,
        futuresOi = null,
        futuresOiChangePct = null,
        pcr = null,
        maxPainStrike = null,
        highestCallOiStrike = null,
        highestPutOiStrike = null,
        callWritingChange = null,
        putWritingChange = null,
        dataStatus = DataStatus.UNAVAILABLE,
        source = "Upstox V3 Feed Required",
        lastUpdatedEpochMs = nowMs,
        statusNote = note
    )

    private fun curatedUsAndIndexList(): List<GlobalSearchSuggestion> = listOf(
        GlobalSearchSuggestion("^NSEI", "NIFTY 50", "NIFTY 50 Index (India)", "NSE", "INDEX", GlobalMarketRegion.INDEX_ETF, "₹", upstoxInstrumentKey = "NSE_INDEX|Nifty 50"),
        GlobalSearchSuggestion("^NSEBANK", "BANK NIFTY", "NIFTY Bank Index (India)", "NSE", "INDEX", GlobalMarketRegion.INDEX_ETF, "₹", upstoxInstrumentKey = "NSE_INDEX|Nifty Bank"),
        GlobalSearchSuggestion("^BSESN", "SENSEX", "BSE SENSEX 30 Index", "BSE", "INDEX", GlobalMarketRegion.INDEX_ETF, "₹", upstoxInstrumentKey = "BSE_INDEX|SENSEX"),
        GlobalSearchSuggestion("^CNXFIN", "FINNIFTY", "NIFTY Financial Services", "NSE", "INDEX", GlobalMarketRegion.INDEX_ETF, "₹", upstoxInstrumentKey = "NSE_INDEX|Nifty Fin Service"),
        GlobalSearchSuggestion("^NSEMDCP50", "MIDCAP NIFTY", "NIFTY Midcap Select", "NSE", "INDEX", GlobalMarketRegion.INDEX_ETF, "₹", upstoxInstrumentKey = "NSE_INDEX|NIFTY MID SELECT"),
        GlobalSearchSuggestion("NVDA", "NVDA", "NVIDIA Corporation", "NASDAQ", "EQUITY", GlobalMarketRegion.US, "$"),
        GlobalSearchSuggestion("AAPL", "AAPL", "Apple Inc.", "NASDAQ", "EQUITY", GlobalMarketRegion.US, "$"),
        GlobalSearchSuggestion("MSFT", "MSFT", "Microsoft Corporation", "NASDAQ", "EQUITY", GlobalMarketRegion.US, "$"),
        GlobalSearchSuggestion("TSLA", "TSLA", "Tesla, Inc.", "NASDAQ", "EQUITY", GlobalMarketRegion.US, "$"),
        GlobalSearchSuggestion("AMZN", "AMZN", "Amazon.com, Inc.", "NASDAQ", "EQUITY", GlobalMarketRegion.US, "$"),
        GlobalSearchSuggestion("GOOGL", "GOOGL", "Alphabet Inc.", "NASDAQ", "EQUITY", GlobalMarketRegion.US, "$"),
        GlobalSearchSuggestion("META", "META", "Meta Platforms, Inc.", "NASDAQ", "EQUITY", GlobalMarketRegion.US, "$"),
        GlobalSearchSuggestion("AMD", "AMD", "Advanced Micro Devices", "NASDAQ", "EQUITY", GlobalMarketRegion.US, "$"),
        GlobalSearchSuggestion("SPY", "SPY", "SPDR S&P 500 ETF Trust", "NYSE Arca", "ETF", GlobalMarketRegion.INDEX_ETF, "$"),
        GlobalSearchSuggestion("QQQ", "QQQ", "Invesco QQQ Trust (Nasdaq 100)", "NASDAQ", "ETF", GlobalMarketRegion.INDEX_ETF, "$"),
        GlobalSearchSuggestion("NIFTYBEES.NS", "NIFTYBEES", "Nippon India ETF Nifty 50 BeES", "NSE", "ETF", GlobalMarketRegion.INDEX_ETF, "₹")
    )

    private fun curatedUsAndIndexSuggestions(query: String): List<GlobalSearchSuggestion> {
        val q = query.trim().lowercase(Locale.US)
        val curated = curatedUsAndIndexList()
        if (q.isBlank()) {
            val featured = setOf("^NSEI", "^NSEBANK", "^BSESN", "NVDA", "AAPL", "MSFT", "TSLA")
            return curated.filter { it.symbol in featured }
        }
        return curated.filter {
            it.shortSymbol.lowercase(Locale.US).contains(q) ||
                it.companyName.lowercase(Locale.US).contains(q) ||
                it.symbol.lowercase(Locale.US).contains(q) ||
                (it.upstoxInstrumentKey?.lowercase(Locale.US)?.contains(q) == true)
        }
    }

    private fun searchLocalCuratedSymbols(query: String): List<GlobalSearchSuggestion> {
        val q = query.lowercase(Locale.US)
        val curatedUsAndIndices = curatedUsAndIndexList()
        val nseStocks = NseUniverseRegistry.allStocks.map { meta ->
            GlobalSearchSuggestion(
                symbol = meta.symbol,
                shortSymbol = meta.shortSymbol,
                companyName = meta.name,
                exchange = "NSE",
                quoteType = "EQUITY",
                region = GlobalMarketRegion.INDIA,
                currencySymbol = "₹"
            )
        }
        val pool = curatedUsAndIndices + nseStocks
        if (q.isBlank()) {
            val featuredSymbols = setOf(
                "^NSEI", "^NSEBANK", "^BSESN", "RELIANCE.NS", "HDFCBANK.NS", "ICICIBANK.NS",
                "SBIN.NS", "INFY.NS", "TCS.NS", "NVDA", "AAPL", "MSFT", "TSLA"
            )
            return pool.filter { it.symbol in featuredSymbols }
        }
        return pool.filter {
            it.shortSymbol.lowercase(Locale.US).contains(q) ||
                it.companyName.lowercase(Locale.US).contains(q) ||
                it.symbol.lowercase(Locale.US).contains(q)
        }.take(20)
    }

    private data class MacroSpec(
        val id: String,
        val symbol: String,
        val labelEn: String,
        val labelHi: String,
        val unit: String
    )

    companion object {
        private const val TAG = "FreeMarketProvider"

        private val INDEX_SPECS = listOf(
            Triple("^NSEI", "Nifty 50", "निफ्टी 50"),
            Triple("^BSESN", "Sensex 30", "सेंसेक्स 30"),
            Triple("^NSEBANK", "Bank Nifty", "बैंक निफ्टी"),
            Triple("^CNXFIN", "FINNIFTY", "फिननिफ्टी"),
            Triple("^NSEMDCP50", "MIDCAP NIFTY", "मिडकैप निफ्टी"),
            Triple("^CRSLDX", "Nifty 500", "निफ्टी 500"),
            Triple("^CNX100", "Nifty 100", "निफ्टी 100"),
            Triple("^CNX200", "Nifty 200", "निफ्टी 200"),
            Triple("^NSMIDCP", "Nifty Next 50", "निफ्टी नेक्स्ट 50"),
            Triple("^CNXMID", "Nifty Midcap 100", "निफ्टी मिडकैप 100"),
            Triple("^CNXSMALLCAP", "Nifty Smallcap 100", "निफ्टी स्मॉलकैप 100"),
            Triple("^CNXIT", "Nifty IT", "निफ्टी आईटी")
        )

        private val MACRO_SPECS = listOf(
            MacroSpec("DXY", "DX-Y.NYB", "US Dollar Index (DXY)", "डॉलर इंडेक्स (DXY)", ""),
            MacroSpec("USDINR", "USDINR=X", "USD / INR", "डॉलर / रुपया", "₹"),
            MacroSpec("BRENT", "BZ=F", "Brent Crude Oil", "ब्रेंट कच्चा तेल", "$"),
            MacroSpec("GOLD", "GC=F", "Gold Futures", "सोना (Gold)", "$"),
            MacroSpec("SILVER", "SI=F", "Silver Futures", "चांदी (Silver)", "$"),
            MacroSpec("INDIAVIX", "^INDIAVIX", "India VIX", "इंडिया VIX", ""),
            MacroSpec("NASDAQ", "^IXIC", "Nasdaq Composite", "नैस्डैक (US)", ""),
            MacroSpec("SP500", "^GSPC", "S&P 500 (US)", "एस एंड पी 500 (US)", ""),
            MacroSpec("DOW", "^DJI", "Dow Jones (US)", "डाओ जोन्स (US)", ""),
            MacroSpec("UST10Y", "^TNX", "US 10Y Treasury Yield", "US 10Y यील्ड", "%"),
            MacroSpec("NIKKEI", "^N225", "Nikkei 225 (Japan)", "निक्केई 225 (जापान)", ""),
            MacroSpec("HANGSENG", "^HSI", "Hang Seng (HK)", "हैंग सेंग (HK)", "")
        )

        fun defaultMarketHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }
}

/**
 * Configurable adapter placeholder for Upstox / Zerodha Kite / Angel One real-time tick feeds
 * when a trader configures BROKER_API_KEY in AI Studio Secrets.
 */
class ConfigurableBrokerAdapter : MarketDataProvider {
    override val providerName: String = "Broker Real-Time Feed Adapter (Upstox / Kite / Angel One)"
    override val requiresCredentials: Boolean = true

    private val freeProvider = FreePublicMarketDataProvider()

    override fun isConfigured(): Boolean {
        return BuildConfig.BROKER_API_KEY.isNotBlank() && BuildConfig.BROKER_API_KEY != "UNSET"
    }

    override suspend fun fetchFullMarketSnapshot(): MarketFeedBundle {
        val bundle = freeProvider.fetchFullMarketSnapshot()
        return bundle.copy(
            activeProviderName = if (isConfigured()) {
                "Broker Key Configured + Public NSE Fallback"
            } else {
                freeProvider.providerName
            }
        )
    }

    override suspend fun fetchCoreIndicesAndMacros(): CoreMarketStageBundle = freeProvider.fetchCoreIndicesAndMacros()

    override suspend fun fetchCoreBreadthStocks(): Map<String, StockQuote> = freeProvider.fetchCoreBreadthStocks()

    override suspend fun fetchRemainingStocks(excludeSymbols: Set<String>): Map<String, StockQuote> =
        freeProvider.fetchRemainingStocks(excludeSymbols)

    override suspend fun fetchNseDirectBundlePublic(): NseDirectPublicBundle = freeProvider.fetchNseDirectBundlePublic()

    override suspend fun fetchQuickQuotes(symbols: List<String>): Map<String, QuickLiveQuote> =
        freeProvider.fetchQuickQuotes(symbols)

    override suspend fun fetchStockTimeframeBars(symbol: String, timeframe: ChartTimeframe): ParsedStockTimeframe? {
        return freeProvider.fetchStockTimeframeBars(symbol, timeframe)
    }

    override suspend fun searchGlobalSymbols(query: String): List<GlobalSearchSuggestion> {
        return freeProvider.searchGlobalSymbols(query)
    }

    override suspend fun fetchOptionsChainForSymbol(symbol: String, selectedExpiry: String?): StockOptionsChainData? {
        return freeProvider.fetchOptionsChainForSymbol(symbol, selectedExpiry)
    }
}
