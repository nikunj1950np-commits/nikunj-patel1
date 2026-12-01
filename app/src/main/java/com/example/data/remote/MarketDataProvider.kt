package com.example.data.remote

import android.util.Log
import com.example.BuildConfig
import com.example.domain.engine.AdvancedTradingEngine
import com.example.domain.engine.IntradaySuiteEngine
import com.example.domain.engine.MarketSessionEngine
import com.example.domain.engine.NseUniverseRegistry
import com.example.domain.engine.OhlcvBar
import com.example.domain.engine.OptionsAnalyticsEngine
import com.example.domain.engine.StockMeta
import com.example.domain.engine.TechnicalIndicatorEngine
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
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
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
 * Primary zero-budget adapter backed by Yahoo Finance public v8 chart endpoints
 * (NSE/BSE/US/Asia/Commodities/FX/VIX) and official NSE public JSON checks
 * (FII/DII, Option Chain, Index Constituents) with transparent UNAVAILABLE fallback
 * when NSE Akamai WAF blocks mobile IPs. NEVER fabricates prices, OI, or FII/DII numbers.
 */
class FreePublicMarketDataProvider(
    private val httpClient: OkHttpClient = defaultMarketHttpClient()
) : MarketDataProvider {

    override val providerName: String = "Yahoo Finance Public NSE/BSE/Global + NSE Official Check"
    override val requiresCredentials: Boolean = false
    override fun isConfigured(): Boolean = true

    private val semaphore = Semaphore(10)

    override suspend fun fetchCoreIndicesAndMacros(): CoreMarketStageBundle = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        coroutineScope {
            val idxDeferred = INDEX_SPECS.map { (sym, en, hi) ->
                async {
                    val useOneYear = sym in setOf("^NSEI", "^BSESN", "^NSEBANK", "^CNXFIN", "^NSEMDCP50")
                    sym to fetchIndexQuoteAndBars(sym, en, hi, oneYear = useOneYear)
                }
            }
            val macroDeferred = MACRO_SPECS.map { spec ->
                async { fetchMacroQuote(spec) }
            }
            val idxPairs = idxDeferred.awaitAll()
            val idxMap = idxPairs.associate { (sym, pair) -> sym to pair.first }
            val indexBarsMap = idxPairs.mapNotNull { (sym, pair) ->
                pair.second.takeIf { it.isNotEmpty() }?.let { sym to it }
            }.toMap()

            val macroList = macroDeferred.awaitAll() + MacroQuote(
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
                indexDailyBars = indexBarsMap,
                macroQuotes = macroList,
                lastSyncEpochMs = now
            )
        }
    }

    override suspend fun fetchCoreBreadthStocks(): Map<String, StockQuote> = withContext(Dispatchers.IO) {
        val coreSymbols = (
            NseUniverseRegistry.symbolsForUniverse(MarketUniverse.NIFTY_50) +
                NseUniverseRegistry.symbolsForUniverse(MarketUniverse.BANK_NIFTY) +
                NseUniverseRegistry.symbolsForUniverse(MarketUniverse.FINNIFTY) +
                NseUniverseRegistry.symbolsForUniverse(MarketUniverse.SENSEX_30)
            ).toSet()
        val metas = NseUniverseRegistry.allStocks.filter { it.symbol in coreSymbols }
        coroutineScope {
            metas.map { meta -> async { fetchStockWithTechnicals(meta) } }
                .awaitAll()
                .filterNotNull()
                .associateBy { it.symbol }
        }
    }

    override suspend fun fetchRemainingStocks(excludeSymbols: Set<String>): Map<String, StockQuote> = withContext(Dispatchers.IO) {
        val metas = NseUniverseRegistry.allStocks.filter { it.symbol !in excludeSymbols }
        coroutineScope {
            metas.map { meta -> async { fetchStockWithTechnicals(meta) } }
                .awaitAll()
                .filterNotNull()
                .associateBy { it.symbol }
        }
    }

    override suspend fun fetchNseDirectBundlePublic(): NseDirectPublicBundle = withContext(Dispatchers.IO) {
        val nseDirect = fetchNseDirectBundle(System.currentTimeMillis())
        NseDirectPublicBundle(
            fiiDiiFlow = nseDirect.fiiDiiFlow,
            niftyDerivatives = nseDirect.niftyDerivatives,
            bankNiftyDerivatives = nseDirect.bankNiftyDerivatives,
            fiiDiiDerivatives = nseDirect.fiiDiiDerivatives,
            finniftyDerivatives = nseDirect.finniftyDerivatives
        )
    }

    /**
     * Lightweight quote poller strictly for active monitored trades (capped to 12 symbols per tick).
     * Sanitizes DataStatus via MarketSessionEngine so delayed/closed feeds are NEVER labeled LIVE.
     */
    override suspend fun fetchQuickQuotes(symbols: List<String>): Map<String, QuickLiveQuote> = withContext(Dispatchers.IO) {
        val unique = symbols.map { it.trim() }.filter { it.isNotBlank() }.distinct().take(12)
        if (unique.isEmpty()) return@withContext emptyMap()
        val now = System.currentTimeMillis()
        coroutineScope {
            unique.map { sym ->
                async {
                    val chart = fetchYahooChart(sym, range = "1d", interval = "5m")
                        ?: fetchYahooChart(sym, range = "5d", interval = "1d")
                        ?: return@async null
                    if (chart.regularMarketPrice <= 0.0) return@async null
                    // Yahoo public chart feeds are delayed/EOD — never mark as LIVE
                    val rawStatus = if (chart.dataStatus == DataStatus.LIVE) DataStatus.DELAYED else chart.dataStatus
                    val safeStatus = MarketSessionEngine.sanitizeStatusForSymbol(sym, rawStatus, now)
                    sym to QuickLiveQuote(
                        symbol = sym,
                        price = chart.regularMarketPrice,
                        previousClose = chart.previousClose,
                        dayHigh = chart.dayHigh,
                        dayLow = chart.dayLow,
                        volume = chart.regularMarketVolume,
                        marketTimeMs = chart.marketTimeMs,
                        dataStatus = safeStatus,
                        source = "Yahoo Finance (${chart.exchangeName})"
                    )
                }
            }.awaitAll().filterNotNull().toMap()
        }
    }

    override suspend fun fetchFullMarketSnapshot(): MarketFeedBundle = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()

        val resultBundle = coroutineScope {
            val coreDeferred = async { fetchCoreIndicesAndMacros() }
            val stockDeferred = NseUniverseRegistry.allStocks.map { meta ->
                async { fetchStockWithTechnicals(meta) }
            }
            val nseSessionDeferred = async { fetchNseDirectBundle(now) }

            val core = coreDeferred.await()
            val stockResult = stockDeferred.awaitAll().filterNotNull().associateBy { it.symbol }
            val nseDirect = nseSessionDeferred.await()

            NseSyncResult(
                indices = core.indices,
                indexBars = core.indexDailyBars,
                macroQuotes = core.macroQuotes,
                stocks = stockResult,
                nseDirect = nseDirect
            )
        }

        val liveIdxCount = resultBundle.indices.values.count { it.price != null }
        val totalRequestedStocks = NseUniverseRegistry.allStocks.size
        val fetchedStocks = resultBundle.stocks.size

        val connectionStatus = when {
            liveIdxCount == 0 && fetchedStocks == 0 -> ApiConnectionStatus.OFFLINE
            fetchedStocks < totalRequestedStocks / 2 || liveIdxCount < 3 -> ApiConnectionStatus.PARTIAL
            else -> ApiConnectionStatus.CONNECTED
        }

        val statusDetail = when (connectionStatus) {
            ApiConnectionStatus.CONNECTED ->
                "Connected: $liveIdxCount/${INDEX_SPECS.size} indices & $fetchedStocks/$totalRequestedStocks unique NSE equities synced."
            ApiConnectionStatus.PARTIAL ->
                "Partial feed: $liveIdxCount indices & $fetchedStocks/$totalRequestedStocks equities loaded. Some symbols temporarily throttled."
            ApiConnectionStatus.OFFLINE ->
                "Unable to reach market data API. Check internet connection and tap Refresh. No fabricated prices shown."
            ApiConnectionStatus.SYNCING -> "Syncing..."
        }

        MarketFeedBundle(
            indices = resultBundle.indices,
            macroQuotes = resultBundle.macroQuotes,
            stockQuotes = resultBundle.stocks,
            fiiDiiFlow = resultBundle.nseDirect.fiiDiiFlow,
            connectionStatus = connectionStatus,
            activeProviderName = providerName,
            lastSyncEpochMs = now,
            statusDetail = statusDetail,
            indexDailyBars = resultBundle.indexBars,
            niftyDerivatives = resultBundle.nseDirect.niftyDerivatives,
            bankNiftyDerivatives = resultBundle.nseDirect.bankNiftyDerivatives,
            fiiDiiDerivatives = resultBundle.nseDirect.fiiDiiDerivatives,
            finniftyDerivatives = resultBundle.nseDirect.finniftyDerivatives
        )
    }

    override suspend fun fetchStockTimeframeBars(
        symbol: String,
        timeframe: ChartTimeframe
    ): ParsedStockTimeframe? = withContext(Dispatchers.IO) {
        val chart = fetchYahooChart(
            symbol = symbol,
            range = timeframe.yahooRange,
            interval = timeframe.yahooInterval
        ) ?: return@withContext null

        val resampled = if (timeframe.resampleGroupSize > 1) {
            TechnicalIndicatorEngine.resampleBars(chart.bars, timeframe.resampleGroupSize)
        } else {
            chart.bars
        }

        val safeStatus = MarketSessionEngine.sanitizeStatusForSymbol(symbol, chart.dataStatus)

        ParsedStockTimeframe(
            symbol = symbol,
            timeframe = timeframe,
            regularMarketPrice = chart.regularMarketPrice,
            previousClose = chart.previousClose,
            dayHigh = chart.dayHigh,
            dayLow = chart.dayLow,
            regularMarketVolume = chart.regularMarketVolume,
            marketTimeMs = chart.marketTimeMs,
            exchangeName = chart.exchangeName,
            dataStatus = safeStatus,
            bars = resampled,
            openPrice = chart.openPrice,
            fiftyTwoWeekHigh = chart.fiftyTwoWeekHigh,
            fiftyTwoWeekLow = chart.fiftyTwoWeekLow,
            marketCap = chart.marketCap,
            currencySymbol = chart.currencySymbol,
            displayName = chart.displayName
        )
    }

    /**
     * Global Stock Search connecting to Yahoo Finance public Search API (v1/finance/search)
     * merged with local curated NSE + US quick-index registry for instant autocomplete.
     */
    override suspend fun searchGlobalSymbols(query: String): List<GlobalSearchSuggestion> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        val localMatches = searchLocalCuratedSymbols(trimmed)
        if (trimmed.length < 2) return@withContext localMatches

        val remoteMatches = mutableListOf<GlobalSearchSuggestion>()
        try {
            val encoded = URLEncoder.encode(trimmed, "UTF-8")
            val url = "https://query1.finance.yahoo.com/v1/finance/search?q=$encoded&quotesCount=16&newsCount=0"
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/126.0 Mobile Safari/537.36")
                .header("Accept", "application/json")
                .build()

            httpClient.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val body = resp.body?.string().orEmpty()
                    val root = JSONObject(body)
                    val quotes = root.optJSONArray("quotes")
                    if (quotes != null) {
                        for (i in 0 until quotes.length()) {
                            val obj = quotes.getJSONObject(i)
                            val sym = obj.optString("symbol", "").trim()
                            if (sym.isBlank()) continue
                            val qType = obj.optString("quoteType", "EQUITY").uppercase(Locale.US)
                            if (qType !in setOf("EQUITY", "ETF", "INDEX", "MUTUALFUND")) continue
                            val exch = obj.optString("exchDisp", obj.optString("exchange", "")).trim()
                            val name = obj.optString("longname", obj.optString("shortname", sym)).trim()
                            val isInd = MarketSessionEngine.isIndianSymbol(sym) ||
                                exch.contains("NSE", true) || exch.contains("BSE", true) || exch.contains("Bombay", true)
                            val isIdxOrEtf = qType == "INDEX" || qType == "ETF"
                            val region = when {
                                isIdxOrEtf -> GlobalMarketRegion.INDEX_ETF
                                isInd -> GlobalMarketRegion.INDIA
                                else -> GlobalMarketRegion.US
                            }
                            remoteMatches += GlobalSearchSuggestion(
                                symbol = sym,
                                shortSymbol = sym.removeSuffix(".NS").removeSuffix(".BO"),
                                companyName = name,
                                exchange = exch.ifBlank { if (isInd) "NSE" else "US" },
                                quoteType = qType,
                                region = region,
                                currencySymbol = if (isInd) "₹" else "$"
                            )
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Global search API unavailable for '$trimmed': ${e.message}")
        }

        val combined = LinkedHashMap<String, GlobalSearchSuggestion>()
        localMatches.forEach { combined[it.symbol.uppercase(Locale.US)] = it }
        remoteMatches.forEach { combined.putIfAbsent(it.symbol.uppercase(Locale.US), it) }
        combined.values.take(25)
    }

    /**
     * Fetches full live NSE Options Chain for any supported Indian F&O equity or index
     * (`option-chain-equities` or `option-chain-indices`) with all available expiries,
     * Bid/Ask/Qty, IV, OI, ChgOI, Volume, ITM/ATM/OTM, PCR, and Max Pain.
     * NEVER fabricates option chain rows if NSE blocks mobile IP.
     */
    override suspend fun fetchOptionsChainForSymbol(
        symbol: String,
        selectedExpiry: String?
    ): StockOptionsChainData = withContext(Dispatchers.IO) {
        val nowMs = System.currentTimeMillis()
        val fnoPair = AdvancedTradingEngine.toNseFnOSymbol(symbol)
            ?: return@withContext StockOptionsChainData(
                symbol = symbol,
                nseSymbol = symbol.removeSuffix(".NS").removeSuffix(".BO"),
                isIndex = false,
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
                buildupSummary = "Options chain is available for NSE F&O stocks and Indian indices (NIFTY, BANKNIFTY, FINNIFTY, MIDCPNIFTY).",
                strikeRows = emptyList(),
                unusualOiAlerts = emptyList(),
                dataStatus = DataStatus.UNAVAILABLE,
                source = "NSE F&O Eligibility Registry",
                lastUpdatedEpochMs = nowMs,
                statusNote = "This instrument is not in the active NSE F&O derivatives list."
            )

        val (nseSym, isIndex) = fnoPair
        val lotSize = AdvancedTradingEngine.NSE_FNO_LOT_SIZES[nseSym]
        val cookieHeader = acquireNseCookieHeader()
        if (cookieHeader.isNullOrBlank()) {
            return@withContext unavailableStockOptionsChain(
                symbol = symbol,
                nseSym = nseSym,
                isIndex = isIndex,
                lotSize = lotSize,
                nowMs = nowMs,
                note = "DATA UNAVAILABLE — NSE session cookie restricted on mobile IP. Verify on nseindia.com/option-chain or connect broker F&O API."
            )
        }

        val endpoint = if (isIndex) {
            "https://www.nseindia.com/api/option-chain-indices?symbol=${URLEncoder.encode(nseSym, "UTF-8")}"
        } else {
            "https://www.nseindia.com/api/option-chain-equities?symbol=${URLEncoder.encode(nseSym, "UTF-8")}"
        }

        return@withContext try {
            val req = Request.Builder()
                .url(endpoint)
                .header("User-Agent", NSE_USER_AGENT)
                .header("Accept", "application/json")
                .header("Referer", "https://www.nseindia.com/option-chain")
                .header("Cookie", cookieHeader)
                .build()

            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext unavailableStockOptionsChain(
                        symbol, nseSym, isIndex, lotSize, nowMs,
                        "DATA UNAVAILABLE — NSE Option Chain HTTP ${resp.code}. No simulated option rows shown."
                    )
                }
                val body = resp.body?.string().orEmpty()
                parseFullNseOptionsChainJson(
                    body = body,
                    symbol = symbol,
                    nseSym = nseSym,
                    isIndex = isIndex,
                    lotSize = lotSize,
                    requestedExpiry = selectedExpiry,
                    nowMs = nowMs
                )
            }
        } catch (e: Exception) {
            Log.w(TAG, "Options chain fetch failed for $nseSym: ${e.message}")
            unavailableStockOptionsChain(
                symbol, nseSym, isIndex, lotSize, nowMs,
                "DATA UNAVAILABLE — NSE Option Chain request blocked or timed out. Connect broker F&O feed for real-time ticks."
            )
        }
    }

    private suspend fun fetchIndexQuoteAndBars(
        symbol: String,
        nameEn: String,
        nameHi: String,
        oneYear: Boolean
    ): Pair<IndexQuote, List<OhlcvBar>> {
        val chart = fetchYahooChart(
            symbol = symbol,
            range = if (oneYear) "1y" else "5d",
            interval = "1d"
        )
        val now = System.currentTimeMillis()
        if (chart == null) {
            return IndexQuote(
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
                source = "Yahoo Finance (NSE/BSE)",
                lastUpdatedEpochMs = now
            ) to emptyList()
        }
        val change = chart.regularMarketPrice - chart.previousClose
        val pct = if (chart.previousClose > 0.0) (change / chart.previousClose) * 100.0 else 0.0
        val safeStatus = MarketSessionEngine.sanitizeStatusForSymbol(symbol, chart.dataStatus, now)
        val quote = IndexQuote(
            symbol = symbol,
            nameEn = nameEn,
            nameHi = nameHi,
            price = chart.regularMarketPrice,
            change = change,
            changePercent = pct,
            previousClose = chart.previousClose,
            dayHigh = chart.dayHigh,
            dayLow = chart.dayLow,
            dataStatus = safeStatus,
            source = "Yahoo Finance (${chart.exchangeName})",
            lastUpdatedEpochMs = chart.marketTimeMs
        )
        return quote to chart.bars
    }

    private suspend fun fetchMacroQuote(spec: MacroSpec): MacroQuote {
        val chart = fetchYahooChart(spec.symbol, range = "5d", interval = "1d")
        val now = System.currentTimeMillis()
        if (chart == null) {
            return MacroQuote(
                id = spec.id,
                symbol = spec.symbol,
                labelEn = spec.labelEn,
                labelHi = spec.labelHi,
                unit = spec.unit,
                price = null,
                changePercent = null,
                dataStatus = DataStatus.UNAVAILABLE,
                source = "Yahoo Finance Global",
                lastUpdatedEpochMs = now
            )
        }
        val pct = if (chart.previousClose > 0.0) {
            ((chart.regularMarketPrice - chart.previousClose) / chart.previousClose) * 100.0
        } else 0.0
        return MacroQuote(
            id = spec.id,
            symbol = spec.symbol,
            labelEn = spec.labelEn,
            labelHi = spec.labelHi,
            unit = spec.unit,
            price = chart.regularMarketPrice,
            changePercent = pct,
            dataStatus = chart.dataStatus,
            source = "Yahoo Finance (${chart.exchangeName})",
            lastUpdatedEpochMs = chart.marketTimeMs
        )
    }

    private suspend fun fetchStockWithTechnicals(meta: StockMeta): StockQuote? {
        val dailyChart = fetchYahooChart(meta.symbol, range = "1y", interval = "1d") ?: return null
        val intradayBars = if (meta.shortSymbol in HIGH_PRIORITY_INTRADAY_SET) {
            fetchYahooChart(meta.symbol, range = "1d", interval = "5m")?.bars ?: emptyList()
        } else {
            emptyList()
        }

        val price = dailyChart.regularMarketPrice
        val prevClose = dailyChart.previousClose
        if (price <= 0.0 || prevClose <= 0.0) return null

        val change = price - prevClose
        val pct = (change / prevClose) * 100.0
        val volume = dailyChart.regularMarketVolume

        val technicals = TechnicalIndicatorEngine.computeTechnicals(
            intradayBars = intradayBars,
            dailyBars = dailyChart.bars,
            currentPrice = price,
            currentVolume = volume
        )

        val safeStatus = MarketSessionEngine.sanitizeStatusForSymbol(meta.symbol, dailyChart.dataStatus)

        return StockQuote(
            symbol = meta.symbol,
            shortSymbol = meta.shortSymbol,
            name = meta.name,
            primarySector = meta.primarySector,
            sectors = meta.sectors,
            price = price,
            previousClose = prevClose,
            change = change,
            changePercent = pct,
            volume = volume,
            dayHigh = dailyChart.dayHigh,
            dayLow = dailyChart.dayLow,
            technicals = technicals,
            dataStatus = safeStatus,
            source = "Yahoo Finance (${dailyChart.exchangeName})",
            lastUpdatedEpochMs = dailyChart.marketTimeMs,
            openPrice = dailyChart.openPrice,
            fiftyTwoWeekHigh = dailyChart.fiftyTwoWeekHigh,
            fiftyTwoWeekLow = dailyChart.fiftyTwoWeekLow,
            marketCap = dailyChart.marketCap,
            currencySymbol = dailyChart.currencySymbol
        )
    }

    private suspend fun fetchYahooChart(symbol: String, range: String, interval: String): ParsedYahooChart? {
        return semaphore.withPermit {
            for (attempt in 0..2) {
                try {
                    val encoded = URLEncoder.encode(symbol, "UTF-8")
                    val host = if (attempt % 2 == 0) "query1.finance.yahoo.com" else "query2.finance.yahoo.com"
                    val url = "https://$host/v8/finance/chart/$encoded?range=$range&interval=$interval&includePrePost=false"
                    val request = Request.Builder()
                        .url(url)
                        .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/126.0 Mobile Safari/537.36")
                        .header("Accept", "application/json")
                        .build()

                    httpClient.newCall(request).execute().use { response ->
                        if ((response.code == 429 || response.code == 403 || response.code >= 500) && attempt < 2) {
                            val retryAfterHeader = response.header("Retry-After")
                            val backoffMs = parseRetryAfterHeader(retryAfterHeader) ?: (1000L * (attempt + 1) * (attempt + 1))
                            delay(backoffMs)
                            return@use
                        }
                        if (!response.isSuccessful) return@withPermit null
                        val body = response.body?.string() ?: return@withPermit null
                        return@withPermit parseYahooChartJson(body)
                    }
                } catch (e: Exception) {
                    if (attempt == 2) {
                        Log.w(TAG, "Chart fetch failed for $symbol: ${e.message}")
                    } else {
                        delay(500L * (attempt + 1))
                    }
                }
            }
            null
        }
    }

    private fun parseRetryAfterHeader(headerValue: String?): Long? {
        if (headerValue.isNullOrBlank()) return null
        return headerValue.toLongOrNull()?.let { it * 1000L } ?: try {
            val fmt = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", Locale.US)
            val date = fmt.parse(headerValue)
            if (date != null) (date.time - System.currentTimeMillis()).coerceAtLeast(0L) else null
        } catch (_: Exception) {
            null
        }
    }

    private fun parseYahooChartJson(body: String): ParsedYahooChart? {
        val root = JSONObject(body)
        val chartObj = root.optJSONObject("chart") ?: return null
        val results = chartObj.optJSONArray("result") ?: return null
        if (results.length() == 0) return null
        val result0 = results.getJSONObject(0)
        val meta = result0.optJSONObject("meta") ?: return null

        val regularPrice = meta.optDouble("regularMarketPrice", Double.NaN)
        if (regularPrice.isNaN() || regularPrice <= 0.0) return null

        val chartPrevClose = meta.optDouble("chartPreviousClose", Double.NaN)
        val prevCloseMeta = meta.optDouble("previousClose", Double.NaN)

        val timestamps = result0.optJSONArray("timestamp")
        val quoteArr = result0.optJSONObject("indicators")
            ?.optJSONArray("quote")
            ?.optJSONObject(0)

        val bars = mutableListOf<OhlcvBar>()
        if (timestamps != null && quoteArr != null) {
            val opens = quoteArr.optJSONArray("open")
            val highs = quoteArr.optJSONArray("high")
            val lows = quoteArr.optJSONArray("low")
            val closes = quoteArr.optJSONArray("close")
            val volumes = quoteArr.optJSONArray("volume")
            val len = timestamps.length()
            for (i in 0 until len) {
                val c = closes?.optDouble(i, Double.NaN) ?: Double.NaN
                if (c.isNaN() || c <= 0.0) continue
                val o = opens?.optDouble(i, c)?.takeIf { !it.isNaN() } ?: c
                val h = highs?.optDouble(i, c)?.takeIf { !it.isNaN() } ?: c
                val l = lows?.optDouble(i, c)?.takeIf { !it.isNaN() } ?: c
                val v = volumes?.optLong(i, 0L) ?: 0L
                bars.add(OhlcvBar(timestamps.optLong(i, 0L), o, h, l, c, v))
            }
        }

        val previousClose = when {
            !prevCloseMeta.isNaN() && prevCloseMeta > 0.0 -> prevCloseMeta
            bars.size >= 2 -> bars[bars.size - 2].close
            !chartPrevClose.isNaN() && chartPrevClose > 0.0 -> chartPrevClose
            else -> regularPrice
        }

        val dayHigh = meta.optDouble("regularMarketDayHigh", Double.NaN)
            .takeIf { !it.isNaN() && it > 0.0 }
            ?: bars.lastOrNull()?.high ?: regularPrice
        val dayLow = meta.optDouble("regularMarketDayLow", Double.NaN)
            .takeIf { !it.isNaN() && it > 0.0 }
            ?: bars.lastOrNull()?.low ?: regularPrice
        val openPrice = meta.optDouble("regularMarketOpen", Double.NaN)
            .takeIf { !it.isNaN() && it > 0.0 }
            ?: bars.lastOrNull()?.open ?: previousClose
        val fiftyTwoHigh = meta.optDouble("fiftyTwoWeekHigh", Double.NaN).takeIf { !it.isNaN() && it > 0.0 }
        val fiftyTwoLow = meta.optDouble("fiftyTwoWeekLow", Double.NaN).takeIf { !it.isNaN() && it > 0.0 }
        val marketCap = meta.optDouble("marketCap", Double.NaN).takeIf { !it.isNaN() && it > 0.0 }
        val currencyCode = meta.optString("currency", "INR").uppercase(Locale.US)
        val currencySymbol = when (currencyCode) {
            "INR" -> "₹"
            "USD" -> "$"
            "EUR" -> "€"
            "GBP" -> "£"
            "JPY" -> "¥"
            "HKD" -> "HK$"
            else -> "$currencyCode "
        }
        val displayName = meta.optString("longName", meta.optString("shortName", "")).takeIf { it.isNotBlank() }

        val volume = meta.optLong("regularMarketVolume", -1L)
            .takeIf { it >= 0L }
            ?: bars.lastOrNull()?.volume ?: 0L

        val marketTimeSec = meta.optLong("regularMarketTime", 0L)
        val marketTimeMs = if (marketTimeSec > 0L) marketTimeSec * 1000L else System.currentTimeMillis()
        val exchangeName = meta.optString("exchangeName", "NSE")
        val ageMs = System.currentTimeMillis() - marketTimeMs
        val dataDelayMin = meta.optInt("exchangeDataDelayedBy", 15)

        val status = when {
            ageMs > 6L * 60L * 60L * 1000L -> DataStatus.EOD
            dataDelayMin == 0 && ageMs <= 5L * 60L * 1000L -> DataStatus.LIVE
            else -> DataStatus.DELAYED
        }

        return ParsedYahooChart(
            regularMarketPrice = regularPrice,
            previousClose = previousClose,
            dayHigh = dayHigh,
            dayLow = dayLow,
            regularMarketVolume = volume,
            marketTimeMs = marketTimeMs,
            exchangeName = exchangeName,
            dataStatus = status,
            bars = bars,
            openPrice = openPrice,
            fiftyTwoWeekHigh = fiftyTwoHigh,
            fiftyTwoWeekLow = fiftyTwoLow,
            marketCap = marketCap,
            currencySymbol = currencySymbol,
            displayName = displayName
        )
    }

    /**
     * Acquires an official NSE session cookie once per sync and attempts:
     * 1. Official NSE FII/DII cash market JSON (`fiidiiTradeReact`)
     * 2. Official NSE Option Chain (`option-chain-indices` for NIFTY & BANKNIFTY)
     * 3. Dynamic index constituent refresh (`equity-stockIndices?index=NIFTY%2050`)
     * If NSE Akamai WAF blocks mobile client IP, every field returns honest UNAVAILABLE — NEVER fake numbers.
     */
    private fun fetchNseDirectBundle(nowMs: Long): NseDirectBundle {
        val today = SimpleDateFormat("dd-MMM-yyyy", Locale.US).format(Date(nowMs))
        val fiiDiiDerivatives = FiiDiiDerivativesData(
            indexFuturesLong = null,
            indexFuturesShort = null,
            fiiOptionsSummary = "DATA NOT AVAILABLE — Participant-wise Index Futures Long/Short & Options OI requires NSE EOD CSV / authorized derivatives subscription.",
            dataStatus = DataStatus.UNAVAILABLE,
            source = "NSE Participant-Wise OI Report",
            statusNote = "No fabricated F&O institutional numbers are shown. Verify on nseindia.com/all-reports-derivatives."
        )

        val cookies = mutableListOf<String>()
        try {
            val initReq = Request.Builder()
                .url("https://www.nseindia.com/")
                .header("User-Agent", NSE_USER_AGENT)
                .header("Accept", "text/html,application/xhtml+xml")
                .header("Accept-Language", "en-US,en;q=0.9")
                .build()

            httpClient.newCall(initReq).execute().use { resp ->
                resp.headers("Set-Cookie").forEach { cookie ->
                    cookies.add(cookie.substringBefore(";"))
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "NSE homepage session check blocked/failed: ${e.message}")
        }

        if (cookies.isEmpty()) {
            return NseDirectBundle(
                fiiDiiFlow = unavailableFiiDii(
                    today,
                    "Official NSE session cookie restricted on mobile IP. Verify on nseindia.com or connect broker feed."
                ),
                niftyDerivatives = unavailableDerivatives("NIFTY", nowMs, "NSE Option Chain session restricted on mobile IP. Connect broker F&O feed for live OI/PCR."),
                bankNiftyDerivatives = unavailableDerivatives("BANKNIFTY", nowMs, "NSE Option Chain session restricted on mobile IP."),
                fiiDiiDerivatives = fiiDiiDerivatives,
                finniftyDerivatives = unavailableDerivatives("FINNIFTY", nowMs, "NSE Option Chain session restricted on mobile IP.")
            )
        }

        val cookieHeader = cookies.joinToString("; ")
        val fiiDii = fetchOfficialNseFiiDii(cookieHeader, today)
        val niftyChain = fetchNseOptionChain("NIFTY", cookieHeader, nowMs)
        val bankChain = fetchNseOptionChain("BANKNIFTY", cookieHeader, nowMs)
        val finniftyChain = fetchNseOptionChain("FINNIFTY", cookieHeader, nowMs)
        // Best-effort dynamic constituent sync for NIFTY 50 & NIFTY BANK when NSE allows session
        tryRefreshNseIndexConstituents("NIFTY 50", IndexListCategory.NIFTY_50, cookieHeader)
        tryRefreshNseIndexConstituents("NIFTY BANK", IndexListCategory.BANK_NIFTY, cookieHeader)

        return NseDirectBundle(
            fiiDiiFlow = fiiDii,
            niftyDerivatives = niftyChain,
            bankNiftyDerivatives = bankChain,
            fiiDiiDerivatives = fiiDiiDerivatives,
            finniftyDerivatives = finniftyChain
        )
    }

    private fun fetchOfficialNseFiiDii(cookieHeader: String, today: String): FiiDiiFlowData {
        return try {
            val apiReq = Request.Builder()
                .url("https://www.nseindia.com/api/fiidiiTradeReact")
                .header("User-Agent", NSE_USER_AGENT)
                .header("Accept", "application/json")
                .header("Referer", "https://www.nseindia.com/reports/fii-dii")
                .header("Cookie", cookieHeader)
                .build()

            httpClient.newCall(apiReq).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return unavailableFiiDii(today, "NSE FII/DII API returned HTTP ${resp.code}. No demo values substituted.")
                }
                val body = resp.body?.string().orEmpty()
                val arr = JSONArray(body)
                var fiiBuy: Double? = null
                var fiiSell: Double? = null
                var fiiNet: Double? = null
                var diiBuy: Double? = null
                var diiSell: Double? = null
                var diiNet: Double? = null
                var dateLabel = today

                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val cat = obj.optString("category", "").uppercase(Locale.US)
                    dateLabel = obj.optString("date", dateLabel)
                    val buy = obj.optString("buyValue").replace(",", "").toDoubleOrNull()
                    val sell = obj.optString("sellValue").replace(",", "").toDoubleOrNull()
                    val net = obj.optString("netValue").replace(",", "").toDoubleOrNull()
                    if (cat.contains("FII") || cat.contains("FPI")) {
                        fiiBuy = buy; fiiSell = sell; fiiNet = net
                    } else if (cat.contains("DII")) {
                        diiBuy = buy; diiSell = sell; diiNet = net
                    }
                }

                if (fiiNet == null && diiNet == null) {
                    return unavailableFiiDii(today, "NSE FII/DII payload empty for current session.")
                }

                FiiDiiFlowData(
                    dateStr = dateLabel,
                    fiiBuyCrore = fiiBuy,
                    fiiSellCrore = fiiSell,
                    fiiNetCrore = fiiNet,
                    diiBuyCrore = diiBuy,
                    diiSellCrore = diiSell,
                    diiNetCrore = diiNet,
                    dataStatus = DataStatus.EOD,
                    source = "NSE India Official (fiidiiTradeReact)",
                    statusNote = "Provisional EOD cash segment institutional activity (₹ Crore)."
                )
            }
        } catch (e: Exception) {
            Log.w(TAG, "Official NSE FII/DII fetch unavailable: ${e.message}")
            unavailableFiiDii(
                today,
                "NSE FII/DII direct endpoint blocked/rate-limited. Tap 'Verify on NSE' or add broker API key in Secrets."
            )
        }
    }

    private fun fetchNseOptionChain(indexName: String, cookieHeader: String, nowMs: Long): DerivativesChainSnapshot {
        return try {
            val req = Request.Builder()
                .url("https://www.nseindia.com/api/option-chain-indices?symbol=$indexName")
                .header("User-Agent", NSE_USER_AGENT)
                .header("Accept", "application/json")
                .header("Referer", "https://www.nseindia.com/option-chain")
                .header("Cookie", cookieHeader)
                .build()

            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return unavailableDerivatives(indexName, nowMs, "NSE Option Chain HTTP ${resp.code}. Requires authorized broker/NSE feed.")
                }
                val body = resp.body?.string().orEmpty()
                val root = JSONObject(body)
                val filtered = root.optJSONObject("filtered") ?: return unavailableDerivatives(indexName, nowMs, "Option chain payload incomplete.")
                val ceTotOi = filtered.optJSONObject("CE")?.optLong("totOI", 0L) ?: 0L
                val peTotOi = filtered.optJSONObject("PE")?.optLong("totOI", 0L) ?: 0L
                val pcr = if (ceTotOi > 0L) peTotOi.toDouble() / ceTotOi.toDouble() else null

                val records = root.optJSONObject("records")
                val underlyingValue = records?.optDouble("underlyingValue", Double.NaN)?.takeIf { !it.isNaN() }
                val expiryDate = records?.optJSONArray("expiryDates")?.optString(0)?.takeIf { it.isNotBlank() }

                val dataArr = filtered.optJSONArray("data")
                var maxCallOi = -1L
                var maxCallStrike: Double? = null
                var maxPutOi = -1L
                var maxPutStrike: Double? = null
                var totalCallChgOi = 0L
                var totalPutChgOi = 0L
                val strikeOiPairs = mutableListOf<Triple<Double, Long, Long>>() // strike, ceOi, peOi
                val parsedRows = mutableListOf<OptionChainStrikeRow>()

                if (dataArr != null) {
                    for (i in 0 until dataArr.length()) {
                        val row = dataArr.getJSONObject(i)
                        val strike = row.optDouble("strikePrice", Double.NaN)
                        if (strike.isNaN()) continue
                        val ce = row.optJSONObject("CE")
                        val pe = row.optJSONObject("PE")
                        val cOi = ce?.optLong("openInterest", 0L) ?: 0L
                        val pOi = pe?.optLong("openInterest", 0L) ?: 0L
                        val cChgOi = ce?.optLong("changeinOpenInterest", 0L) ?: 0L
                        val pChgOi = pe?.optLong("changeinOpenInterest", 0L) ?: 0L
                        val cLtp = ce?.optDouble("lastPrice", Double.NaN)?.takeIf { !it.isNaN() }
                        val pLtp = pe?.optDouble("lastPrice", Double.NaN)?.takeIf { !it.isNaN() }
                        val cChg = ce?.optDouble("change", Double.NaN)?.takeIf { !it.isNaN() }
                        val pChg = pe?.optDouble("change", Double.NaN)?.takeIf { !it.isNaN() }
                        val cVol = ce?.optLong("totalTradedVolume", 0L)
                        val pVol = pe?.optLong("totalTradedVolume", 0L)
                        val cIv = ce?.optDouble("impliedVolatility", Double.NaN)?.takeIf { !it.isNaN() && it > 0.0 }
                        val pIv = pe?.optDouble("impliedVolatility", Double.NaN)?.takeIf { !it.isNaN() && it > 0.0 }

                        totalCallChgOi += cChgOi
                        totalPutChgOi += pChgOi
                        if (cOi > maxCallOi) {
                            maxCallOi = cOi; maxCallStrike = strike
                        }
                        if (pOi > maxPutOi) {
                            maxPutOi = pOi; maxPutStrike = strike
                        }
                        strikeOiPairs += Triple(strike, cOi, pOi)
                        parsedRows += OptionChainStrikeRow(
                            strikePrice = strike,
                            ceLtp = cLtp,
                            ceChange = cChg,
                            ceOi = cOi,
                            ceChangeInOi = cChgOi,
                            ceVolume = cVol,
                            ceIv = cIv,
                            ceBuildup = IntradaySuiteEngine.classifyOptionBuildup(cChg, cChgOi),
                            peLtp = pLtp,
                            peChange = pChg,
                            peOi = pOi,
                            peChangeInOi = pChgOi,
                            peVolume = pVol,
                            peIv = pIv,
                            peBuildup = IntradaySuiteEngine.classifyOptionBuildup(pChg, pChgOi)
                        )
                    }
                }

                // Focus display rows around ATM (±10 strikes) while keeping full chain for Max Pain & Unusual OI
                val atmStrike = underlyingValue?.let { u ->
                    parsedRows.minByOrNull { abs(it.strikePrice - u) }?.strikePrice
                }
                val atmIdx = parsedRows.indexOfFirst { it.strikePrice == atmStrike }
                val focusedRows = if (atmIdx >= 0) {
                    val from = (atmIdx - 8).coerceAtLeast(0)
                    val to = (atmIdx + 9).coerceAtMost(parsedRows.size)
                    parsedRows.subList(from, to).map { r -> r.copy(isAtm = r.strikePrice == atmStrike) }
                } else {
                    parsedRows.take(17)
                }

                val enrichedFocusedRows = OptionsAnalyticsEngine.attachCalculatedGreeks(
                    rows = focusedRows,
                    spotPrice = underlyingValue,
                    expiryDateStr = expiryDate,
                    nowEpochMs = nowMs
                )

                val unusualAlerts = OptionsAnalyticsEngine.detectUnusualOiAndVolumeSpikes(
                    indexOrSymbolName = indexName,
                    allRows = parsedRows,
                    candidateRows = enrichedFocusedRows
                )

                // Real Max Pain calculation across listed expiry strikes
                val maxPain = strikeOiPairs.takeIf { it.isNotEmpty() }?.minByOrNull { (expiryStrike, _, _) ->
                    strikeOiPairs.sumOf { (s, cOi, pOi) ->
                        val callLoss = if (expiryStrike > s) (expiryStrike - s) * cOi else 0.0
                        val putLoss = if (s > expiryStrike) (s - expiryStrike) * pOi else 0.0
                        callLoss + putLoss
                    }
                }?.first

                DerivativesChainSnapshot(
                    indexName = indexName,
                    futuresOi = null, // Futures OI comes from NSE futures quote endpoint / broker feed
                    futuresOiChangePct = null,
                    pcr = pcr,
                    maxPainStrike = maxPain,
                    highestCallOiStrike = maxCallStrike,
                    highestPutOiStrike = maxPutStrike,
                    callWritingChange = totalCallChgOi,
                    putWritingChange = totalPutChgOi,
                    dataStatus = if (pcr != null) DataStatus.DELAYED else DataStatus.UNAVAILABLE,
                    source = "NSE India Official Option Chain",
                    lastUpdatedEpochMs = nowMs,
                    statusNote = "Computed from NSE nearest-expiry option chain (3–5 min exchange delay).",
                    expiryDate = expiryDate,
                    underlyingPrice = underlyingValue,
                    strikeRows = enrichedFocusedRows,
                    unusualOiAlerts = unusualAlerts.take(6)
                )
            }
        } catch (e: Exception) {
            Log.w(TAG, "Option chain $indexName unavailable: ${e.message}")
            unavailableDerivatives(indexName, nowMs, "NSE Option Chain blocked/unavailable. Connect broker F&O feed.")
        }
    }

    private fun tryRefreshNseIndexConstituents(
        nseIndexParam: String,
        category: IndexListCategory,
        cookieHeader: String
    ) {
        try {
            val encoded = URLEncoder.encode(nseIndexParam, "UTF-8").replace("+", "%20")
            val req = Request.Builder()
                .url("https://www.nseindia.com/api/equity-stockIndices?index=$encoded")
                .header("User-Agent", NSE_USER_AGENT)
                .header("Accept", "application/json")
                .header("Referer", "https://www.nseindia.com/market-data/live-equity-market")
                .header("Cookie", cookieHeader)
                .build()

            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return
                val root = JSONObject(resp.body?.string().orEmpty())
                val arr = root.optJSONArray("data") ?: return
                val symbols = mutableListOf<String>()
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val sym = obj.optString("symbol", "")
                    if (sym.isNotBlank() && !sym.equals(nseIndexParam, ignoreCase = true)) {
                        symbols += "$sym.NS"
                    }
                }
                if (symbols.size >= 10) {
                    NseUniverseRegistry.updateDynamicConstituents(category, symbols)
                }
            }
        } catch (_: Exception) {
            // Silently retain verified built-in constituent list
        }
    }

    private fun unavailableFiiDii(dateStr: String, note: String) = FiiDiiFlowData(
        dateStr = dateStr,
        fiiBuyCrore = null,
        fiiSellCrore = null,
        fiiNetCrore = null,
        diiBuyCrore = null,
        diiSellCrore = null,
        diiNetCrore = null,
        dataStatus = DataStatus.UNAVAILABLE,
        source = "NSE India Official (Direct Check)",
        statusNote = note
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
        source = "NSE Derivatives Official Check",
        lastUpdatedEpochMs = nowMs,
        statusNote = note
    )

    private fun acquireNseCookieHeader(): String? {
        val cookies = mutableListOf<String>()
        try {
            val initReq = Request.Builder()
                .url("https://www.nseindia.com/")
                .header("User-Agent", NSE_USER_AGENT)
                .header("Accept", "text/html,application/xhtml+xml")
                .header("Accept-Language", "en-US,en;q=0.9")
                .build()
            httpClient.newCall(initReq).execute().use { resp ->
                resp.headers("Set-Cookie").forEach { cookie ->
                    cookies.add(cookie.substringBefore(";"))
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "NSE cookie check failed: ${e.message}")
        }
        return cookies.takeIf { it.isNotEmpty() }?.joinToString("; ")
    }

    private fun unavailableStockOptionsChain(
        symbol: String,
        nseSym: String,
        isIndex: Boolean,
        lotSize: Int?,
        nowMs: Long,
        note: String
    ) = StockOptionsChainData(
        symbol = symbol,
        nseSymbol = nseSym,
        isIndex = isIndex,
        isFnOSupported = true,
        lotSize = lotSize,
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
        buildupSummary = note,
        strikeRows = emptyList(),
        unusualOiAlerts = emptyList(),
        dataStatus = DataStatus.UNAVAILABLE,
        source = "NSE India Official Option Chain",
        lastUpdatedEpochMs = nowMs,
        statusNote = note
    )

    private fun searchLocalCuratedSymbols(query: String): List<GlobalSearchSuggestion> {
        val q = query.lowercase(Locale.US)
        val curatedUsAndIndices = listOf(
            GlobalSearchSuggestion("^NSEI", "NIFTY 50", "NIFTY 50 Index (India)", "NSE", "INDEX", GlobalMarketRegion.INDEX_ETF, "₹"),
            GlobalSearchSuggestion("^NSEBANK", "BANK NIFTY", "NIFTY Bank Index (India)", "NSE", "INDEX", GlobalMarketRegion.INDEX_ETF, "₹"),
            GlobalSearchSuggestion("^BSESN", "SENSEX", "BSE SENSEX 30 Index", "BSE", "INDEX", GlobalMarketRegion.INDEX_ETF, "₹"),
            GlobalSearchSuggestion("^CNXFIN", "FINNIFTY", "NIFTY Financial Services", "NSE", "INDEX", GlobalMarketRegion.INDEX_ETF, "₹"),
            GlobalSearchSuggestion("^NSEMDCP50", "MIDCAP NIFTY", "NIFTY Midcap Select", "NSE", "INDEX", GlobalMarketRegion.INDEX_ETF, "₹"),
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
        }.take(16)
    }

    private data class MacroSpec(
        val id: String,
        val symbol: String,
        val labelEn: String,
        val labelHi: String,
        val unit: String
    )

    private data class ParsedYahooChart(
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

    private data class NseDirectBundle(
        val fiiDiiFlow: FiiDiiFlowData,
        val niftyDerivatives: DerivativesChainSnapshot,
        val bankNiftyDerivatives: DerivativesChainSnapshot,
        val fiiDiiDerivatives: FiiDiiDerivativesData,
        val finniftyDerivatives: DerivativesChainSnapshot? = null
    )

    private data class NseSyncResult(
        val indices: Map<String, IndexQuote>,
        val indexBars: Map<String, List<OhlcvBar>>,
        val macroQuotes: List<MacroQuote>,
        val stocks: Map<String, StockQuote>,
        val nseDirect: NseDirectBundle
    )

    companion object {
        private const val TAG = "FreeMarketProvider"
        private const val NSE_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/126.0 Safari/537.36"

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

        private val HIGH_PRIORITY_INTRADAY_SET = setOf(
            "RELIANCE", "TCS", "HDFCBANK", "ICICIBANK", "INFY", "SBIN", "BHARTIARTL", "ITC",
            "LT", "KOTAKBANK", "AXISBANK", "BAJFINANCE", "MARUTI", "M&M", "SUNPHARMA",
            "TATAMOTORS", "TATASTEEL", "HAL", "BEL", "MAZDOCK", "DLF", "NTPC", "ONGC",
            "HCLTECH", "WIPRO", "TRENT", "ADANIPORTS", "ADANIENT", "BANKBARODA", "PNB"
        )

        fun defaultMarketHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()

        /**
         * Pure testable parser for official NSE Option Chain JSON (both equity & index endpoints).
         * Supports multiple expiry selection, Bid/Ask/Qty, ITM/ATM/OTM classification, ATM IV, PCR & Max Pain.
         */
        fun parseFullNseOptionsChainJson(
            body: String,
            symbol: String,
            nseSym: String,
            isIndex: Boolean,
            lotSize: Int?,
            requestedExpiry: String?,
            nowMs: Long = System.currentTimeMillis()
        ): StockOptionsChainData {
            val root = JSONObject(body)
            val records = root.optJSONObject("records")
            val expiryArr = records?.optJSONArray("expiryDates")
            val expiryDates = buildList {
                if (expiryArr != null) {
                    for (i in 0 until expiryArr.length()) {
                        val e = expiryArr.optString(i, "").trim()
                        if (e.isNotBlank()) add(e)
                    }
                }
            }
            val activeExpiry = requestedExpiry?.takeIf { it in expiryDates } ?: expiryDates.firstOrNull()
            val underlying = records?.optDouble("underlyingValue", Double.NaN)?.takeIf { !it.isNaN() && it > 0.0 }

            val allRecordsData = records?.optJSONArray("data")
            val filteredFallback = root.optJSONObject("filtered")?.optJSONArray("data")
            val sourceArr = if (allRecordsData != null && activeExpiry != null) allRecordsData else filteredFallback

            var totalCeOi = 0L
            var totalPeOi = 0L
            var totalCeChgOi = 0L
            var totalPeChgOi = 0L
            var maxCallOi = -1L
            var maxCallStrike: Double? = null
            var maxPutOi = -1L
            var maxPutStrike: Double? = null
            val strikeOiPairs = mutableListOf<Triple<Double, Long, Long>>()
            val parsedRows = mutableListOf<OptionChainStrikeRow>()

            if (sourceArr != null) {
                for (i in 0 until sourceArr.length()) {
                    val row = sourceArr.getJSONObject(i)
                    val rowExp = row.optString("expiryDate", "")
                    if (activeExpiry != null && rowExp.isNotBlank() && rowExp != activeExpiry) continue
                    val strike = row.optDouble("strikePrice", Double.NaN)
                    if (strike.isNaN()) continue
                    val ce = row.optJSONObject("CE")
                    val pe = row.optJSONObject("PE")
                    val cOi = ce?.optLong("openInterest", 0L) ?: 0L
                    val pOi = pe?.optLong("openInterest", 0L) ?: 0L
                    val cChgOi = ce?.optLong("changeinOpenInterest", 0L) ?: 0L
                    val pChgOi = pe?.optLong("changeinOpenInterest", 0L) ?: 0L
                    val cLtp = ce?.optDouble("lastPrice", Double.NaN)?.takeIf { !it.isNaN() }
                    val pLtp = pe?.optDouble("lastPrice", Double.NaN)?.takeIf { !it.isNaN() }
                    val cChg = ce?.optDouble("change", Double.NaN)?.takeIf { !it.isNaN() }
                    val pChg = pe?.optDouble("change", Double.NaN)?.takeIf { !it.isNaN() }
                    val cVol = ce?.optLong("totalTradedVolume", 0L)
                    val pVol = pe?.optLong("totalTradedVolume", 0L)
                    val cIv = ce?.optDouble("impliedVolatility", Double.NaN)?.takeIf { !it.isNaN() && it > 0.0 }
                    val pIv = pe?.optDouble("impliedVolatility", Double.NaN)?.takeIf { !it.isNaN() && it > 0.0 }
                    val cBid = ce?.optDouble("bidprice", Double.NaN)?.takeIf { !it.isNaN() && it > 0.0 }
                    val cAsk = ce?.optDouble("askPrice", Double.NaN)?.takeIf { !it.isNaN() && it > 0.0 }
                    val cBidQty = ce?.optLong("bidQty", 0L)?.takeIf { it > 0L }
                    val cAskQty = ce?.optLong("askQty", 0L)?.takeIf { it > 0L }
                    val pBid = pe?.optDouble("bidprice", Double.NaN)?.takeIf { !it.isNaN() && it > 0.0 }
                    val pAsk = pe?.optDouble("askPrice", Double.NaN)?.takeIf { !it.isNaN() && it > 0.0 }
                    val pBidQty = pe?.optLong("bidQty", 0L)?.takeIf { it > 0L }
                    val pAskQty = pe?.optLong("askQty", 0L)?.takeIf { it > 0L }

                    totalCeOi += cOi
                    totalPeOi += pOi
                    totalCeChgOi += cChgOi
                    totalPeChgOi += pChgOi
                    if (cOi > maxCallOi) { maxCallOi = cOi; maxCallStrike = strike }
                    if (pOi > maxPutOi) { maxPutOi = pOi; maxPutStrike = strike }
                    strikeOiPairs += Triple(strike, cOi, pOi)

                    parsedRows += OptionChainStrikeRow(
                        strikePrice = strike,
                        ceLtp = cLtp,
                        ceChange = cChg,
                        ceOi = cOi,
                        ceChangeInOi = cChgOi,
                        ceVolume = cVol,
                        ceIv = cIv,
                        ceBuildup = IntradaySuiteEngine.classifyOptionBuildup(cChg, cChgOi),
                        peLtp = pLtp,
                        peChange = pChg,
                        peOi = pOi,
                        peChangeInOi = pChgOi,
                        peVolume = pVol,
                        peIv = pIv,
                        peBuildup = IntradaySuiteEngine.classifyOptionBuildup(pChg, pChgOi),
                        ceBid = cBid,
                        ceAsk = cAsk,
                        ceBidQty = cBidQty,
                        ceAskQty = cAskQty,
                        peBid = pBid,
                        peAsk = pAsk,
                        peBidQty = pBidQty,
                        peAskQty = pAskQty
                    )
                }
            }

            val sortedRows = parsedRows.sortedBy { it.strikePrice }
            val atmStrike = underlying?.let { u -> sortedRows.minByOrNull { abs(it.strikePrice - u) }?.strikePrice }
            val taggedRows = sortedRows.map { r ->
                val isAtm = atmStrike != null && r.strikePrice == atmStrike
                val ceTag = when {
                    isAtm -> "ATM"
                    underlying != null && r.strikePrice < underlying -> "ITM"
                    underlying != null -> "OTM"
                    else -> ""
                }
                val peTag = when {
                    isAtm -> "ATM"
                    underlying != null && r.strikePrice > underlying -> "ITM"
                    underlying != null -> "OTM"
                    else -> ""
                }
                r.copy(isAtm = isAtm, ceMoneyness = ceTag, peMoneyness = peTag)
            }

            val atmIdx = taggedRows.indexOfFirst { it.isAtm }
            val focusedRows = if (atmIdx >= 0) {
                taggedRows.subList((atmIdx - 9).coerceAtLeast(0), (atmIdx + 10).coerceAtMost(taggedRows.size))
            } else {
                taggedRows.take(20)
            }

            val atmRow = taggedRows.firstOrNull { it.isAtm }
            val atmIv = listOfNotNull(atmRow?.ceIv, atmRow?.peIv).takeIf { it.isNotEmpty() }?.average()
            val pcr = if (totalCeOi > 0L) totalPeOi.toDouble() / totalCeOi.toDouble() else null
            val maxPain = strikeOiPairs.takeIf { it.isNotEmpty() }?.minByOrNull { (expStrike, _, _) ->
                strikeOiPairs.sumOf { (s, cOi, pOi) ->
                    val callLoss = if (expStrike > s) (expStrike - s) * cOi else 0.0
                    val putLoss = if (s > expStrike) (s - expStrike) * pOi else 0.0
                    callLoss + putLoss
                }
            }?.first

            val buildupSummary = when {
                pcr == null -> "No active option OI rows returned for selected expiry."
                pcr >= 1.15 && totalPeChgOi > totalCeChgOi -> "Bullish Support — Put Writing dominates Call Writing (PCR ${String.format(Locale.US, "%.2f", pcr)})."
                pcr <= 0.85 && totalCeChgOi > totalPeChgOi -> "Bearish Resistance — Call Writing dominates Put Writing (PCR ${String.format(Locale.US, "%.2f", pcr)})."
                else -> "Balanced Positioning — Watch Max Pain ${maxPain?.let { String.format(Locale.US, "%,.0f", it) } ?: "—"} & ATM OI shifts."
            }

            val enrichedFocusedRows = OptionsAnalyticsEngine.attachCalculatedGreeks(
                rows = focusedRows,
                spotPrice = underlying,
                expiryDateStr = activeExpiry,
                nowEpochMs = nowMs
            )

            val detectedAlerts = OptionsAnalyticsEngine.detectUnusualOiAndVolumeSpikes(
                indexOrSymbolName = nseSym,
                allRows = taggedRows,
                candidateRows = enrichedFocusedRows
            )

            val status = MarketSessionEngine.sanitizeStatusForSymbol(
                symbol = symbol,
                rawStatus = if (enrichedFocusedRows.isNotEmpty()) DataStatus.DELAYED else DataStatus.UNAVAILABLE,
                nowEpochMs = nowMs
            )

            return StockOptionsChainData(
                symbol = symbol,
                nseSymbol = nseSym,
                isIndex = isIndex,
                isFnOSupported = true,
                lotSize = lotSize,
                expiryDates = expiryDates,
                selectedExpiry = activeExpiry,
                underlyingPrice = underlying,
                pcr = pcr,
                maxPainStrike = maxPain,
                highestCallOiStrike = maxCallStrike,
                highestPutOiStrike = maxPutStrike,
                atmIv = atmIv,
                callWritingChange = totalCeChgOi,
                putWritingChange = totalPeChgOi,
                buildupSummary = buildupSummary,
                strikeRows = enrichedFocusedRows,
                unusualOiAlerts = detectedAlerts,
                dataStatus = status,
                source = "NSE India Official Option Chain",
                lastUpdatedEpochMs = nowMs,
                statusNote = "NSE Option Chain for expiry ${activeExpiry ?: "Nearest"} (3–5 min exchange delay)."
            )
        }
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
