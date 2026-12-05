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
 * Primary zero-budget adapter providing official NSE public JSON checks
 * (FII/DII, Option Chain, Index Constituents) and local curated symbol search,
 * with transparent UNAVAILABLE fallback when an endpoint is restricted.
 * Real-time NIFTY 50 / BANK NIFTY index prices and candles come from Upstox V3 WebSocket.
 * NEVER fabricates prices, OI, or FII/DII numbers.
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
     * Legacy public delayed quote fallback has been removed.
     * Active trade quotes require an authorized broker feed (e.g. Upstox V3 or IIFL Read-Only).
     */
    override suspend fun fetchQuickQuotes(symbols: List<String>): Map<String, QuickLiveQuote> = emptyMap()

    override suspend fun fetchFullMarketSnapshot(): MarketFeedBundle = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val core = fetchCoreIndicesAndMacros()
        val nseDirect = fetchNseDirectBundle(now)

        val nseAvail = nseDirect.niftyDerivatives.pcr != null || nseDirect.fiiDiiFlow.fiiNetCrore != null
        val connectionStatus = if (nseAvail) ApiConnectionStatus.PARTIAL else ApiConnectionStatus.OFFLINE
        val statusDetail = if (nseAvail) {
            "Official NSE F&O/FII checks active. Connect Upstox V3 for real-time index ticks."
        } else {
            "Upstox V3 handles live NIFTY/BANKNIFTY ticks; equity/macro REST feed requires authorized broker backend."
        }

        MarketFeedBundle(
            indices = core.indices,
            macroQuotes = core.macroQuotes,
            stockQuotes = emptyMap(),
            fiiDiiFlow = nseDirect.fiiDiiFlow,
            connectionStatus = connectionStatus,
            activeProviderName = providerName,
            lastSyncEpochMs = now,
            statusDetail = statusDetail,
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

    /**
     * Searches the local Room-backed Upstox NSE/BSE instrument master (by symbol, company name,
     * Upstox instrument_key, or ISIN) merged with curated US/Index/ETF suggestions.
     * Falls back to curated symbols only when the local instrument master has not synced yet.
     */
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

    private data class NseDirectBundle(
        val fiiDiiFlow: FiiDiiFlowData,
        val niftyDerivatives: DerivativesChainSnapshot,
        val bankNiftyDerivatives: DerivativesChainSnapshot,
        val fiiDiiDerivatives: FiiDiiDerivativesData,
        val finniftyDerivatives: DerivativesChainSnapshot? = null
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
