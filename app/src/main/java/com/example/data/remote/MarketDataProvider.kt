package com.example.data.remote

import android.util.Log
import com.example.BuildConfig
import com.example.domain.engine.IntradaySuiteEngine
import com.example.domain.engine.NseUniverseRegistry
import com.example.domain.engine.OhlcvBar
import com.example.domain.engine.StockMeta
import com.example.domain.engine.TechnicalIndicatorEngine
import com.example.domain.model.ApiConnectionStatus
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.DataStatus
import com.example.domain.model.DerivativesChainSnapshot
import com.example.domain.model.FiiDiiDerivativesData
import com.example.domain.model.FiiDiiFlowData
import com.example.domain.model.IndexListCategory
import com.example.domain.model.IndexQuote
import com.example.domain.model.MacroQuote
import com.example.domain.model.OptionChainStrikeRow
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
    val fiiDiiDerivatives: FiiDiiDerivativesData? = null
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
    val bars: List<OhlcvBar>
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
    suspend fun fetchStockTimeframeBars(symbol: String, timeframe: ChartTimeframe): ParsedStockTimeframe? = null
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

    override suspend fun fetchFullMarketSnapshot(): MarketFeedBundle = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()

        val indexSpecs = listOf(
            Triple("^NSEI", "Nifty 50", "निफ्टी 50"),
            Triple("^BSESN", "Sensex 30", "सेंसेक्स 30"),
            Triple("^NSEBANK", "Bank Nifty", "बैंक निफ्टी"),
            Triple("^CRSLDX", "Nifty 500", "निफ्टी 500"),
            Triple("^CNX100", "Nifty 100", "निफ्टी 100"),
            Triple("^CNX200", "Nifty 200", "निफ्टी 200"),
            Triple("^NSMIDCP", "Nifty Next 50", "निफ्टी नेक्स्ट 50"),
            Triple("^CNXMID", "Nifty Midcap 100", "निफ्टी मिडकैप 100"),
            Triple("^CNXSMALLCAP", "Nifty Smallcap 100", "निफ्टी स्मॉलकैप 100"),
            Triple("^CNXIT", "Nifty IT", "निफ्टी आईटी")
        )

        val macroSpecs = listOf(
            MacroSpec("DXY", "DX-Y.NYB", "US Dollar Index (DXY)", "डॉलर इंडेक्स (DXY)", ""),
            MacroSpec("USDINR", "USDINR=X", "USD / INR", "डॉलर / रुपया", "₹"),
            MacroSpec("BRENT", "BZ=F", "Brent Crude Oil", "ब्रेंट कच्चा तेल", "$"),
            MacroSpec("GOLD", "GC=F", "Gold Futures", "सोना (Gold)", "$"),
            MacroSpec("SILVER", "SI=F", "Silver Futures", "चांदी (Silver)", "$"),
            MacroSpec("INDIAVIX", "^INDIAVIX", "India VIX", "इंडिया VIX", ""),
            MacroSpec("NASDAQ", "^IXIC", "Nasdaq Composite", "नैस्डैक (US)", ""),
            MacroSpec("SP500", "^GSPC", "S&P 500 (US)", "एस एंड पी 500 (US)", ""),
            MacroSpec("DOW", "^DJI", "Dow Jones (US)", "डाओ जोन्स (US)", ""),
            MacroSpec("NIKKEI", "^N225", "Nikkei 225 (Japan)", "निक्केई 225 (जापान)", ""),
            MacroSpec("HANGSENG", "^HSI", "Hang Seng (HK)", "हैंग सेंग (HK)", "")
        )

        val resultBundle = coroutineScope {
            val idxDeferred = indexSpecs.map { (sym, en, hi) ->
                async {
                    // Fetch 1-year daily bars for Nifty 50, Sensex, and Bank Nifty to power
                    // Module 1 Technicals/S&R and Module 8 Out-of-Sample Walk-Forward Backtesting
                    val useOneYear = sym == "^NSEI" || sym == "^BSESN" || sym == "^NSEBANK"
                    sym to fetchIndexQuoteAndBars(sym, en, hi, oneYear = useOneYear)
                }
            }
            val macroDeferred = macroSpecs.map { spec ->
                async { fetchMacroQuote(spec) }
            }
            val stockDeferred = NseUniverseRegistry.allStocks.map { meta ->
                async { fetchStockWithTechnicals(meta) }
            }
            val nseSessionDeferred = async { fetchNseDirectBundle(now) }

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

            val stockResult = stockDeferred.awaitAll().filterNotNull().associateBy { it.symbol }
            val nseDirect = nseSessionDeferred.await()

            NseSyncResult(
                indices = idxMap,
                indexBars = indexBarsMap,
                macroQuotes = macroList,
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
                "Connected: $liveIdxCount/${indexSpecs.size} indices & $fetchedStocks/$totalRequestedStocks unique NSE equities synced."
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
            fiiDiiDerivatives = resultBundle.nseDirect.fiiDiiDerivatives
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
            dataStatus = chart.dataStatus,
            bars = chart.bars
        )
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
            dataStatus = chart.dataStatus,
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
        val dailyChart = fetchYahooChart(meta.symbol, range = "3mo", interval = "1d") ?: return null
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
            dataStatus = dailyChart.dataStatus,
            source = "Yahoo Finance (${dailyChart.exchangeName})",
            lastUpdatedEpochMs = dailyChart.marketTimeMs
        )
    }

    private suspend fun fetchYahooChart(symbol: String, range: String, interval: String): ParsedYahooChart? {
        return semaphore.withPermit {
            for (attempt in 0..1) {
                try {
                    val encoded = URLEncoder.encode(symbol, "UTF-8")
                    val host = if (attempt == 0) "query1.finance.yahoo.com" else "query2.finance.yahoo.com"
                    val url = "https://$host/v8/finance/chart/$encoded?range=$range&interval=$interval&includePrePost=false"
                    val request = Request.Builder()
                        .url(url)
                        .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/126.0 Mobile Safari/537.36")
                        .header("Accept", "application/json")
                        .build()

                    httpClient.newCall(request).execute().use { response ->
                        if (response.code == 429 && attempt == 0) {
                            delay(400L)
                            return@use
                        }
                        if (!response.isSuccessful) return@withPermit null
                        val body = response.body?.string() ?: return@withPermit null
                        return@withPermit parseYahooChartJson(body)
                    }
                } catch (e: Exception) {
                    if (attempt == 1) {
                        Log.w(TAG, "Chart fetch failed for $symbol: ${e.message}")
                    } else {
                        delay(300L)
                    }
                }
            }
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
            bars = bars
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
                fiiDiiDerivatives = fiiDiiDerivatives
            )
        }

        val cookieHeader = cookies.joinToString("; ")
        val fiiDii = fetchOfficialNseFiiDii(cookieHeader, today)
        val niftyChain = fetchNseOptionChain("NIFTY", cookieHeader, nowMs)
        val bankChain = fetchNseOptionChain("BANKNIFTY", cookieHeader, nowMs)
        // Best-effort dynamic constituent sync for NIFTY 50 & NIFTY BANK when NSE allows session
        tryRefreshNseIndexConstituents("NIFTY 50", IndexListCategory.NIFTY_50, cookieHeader)
        tryRefreshNseIndexConstituents("NIFTY BANK", IndexListCategory.BANK_NIFTY, cookieHeader)

        return NseDirectBundle(
            fiiDiiFlow = fiiDii,
            niftyDerivatives = niftyChain,
            bankNiftyDerivatives = bankChain,
            fiiDiiDerivatives = fiiDiiDerivatives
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

                // Identify unusual OI activity (>= 2.5x average absolute strike OI change)
                val avgAbsChg = parsedRows.flatMap { listOf(abs(it.ceChangeInOi ?: 0L), abs(it.peChangeInOi ?: 0L)) }
                    .filter { it > 0L }
                    .takeIf { it.isNotEmpty() }?.average() ?: 0.0
                val unusualAlerts = mutableListOf<UnusualOiAlert>()
                if (avgAbsChg > 0.0) {
                    for (r in focusedRows) {
                        val cChg = r.ceChangeInOi ?: 0L
                        if (abs(cChg) >= avgAbsChg * 2.5) {
                            unusualAlerts += UnusualOiAlert(
                                indexName = indexName,
                                strikePrice = r.strikePrice,
                                side = "CE",
                                changeInOi = cChg,
                                totalOi = r.ceOi ?: 0L,
                                buildup = r.ceBuildup,
                                explanation = if (cChg > 0) "Heavy Call OI addition (${r.ceBuildup.labelEn}) creating active resistance zone."
                                else "Sharp Call OI unwinding (${r.ceBuildup.labelEn}) easing upside resistance."
                            )
                        }
                        val pChg = r.peChangeInOi ?: 0L
                        if (abs(pChg) >= avgAbsChg * 2.5) {
                            unusualAlerts += UnusualOiAlert(
                                indexName = indexName,
                                strikePrice = r.strikePrice,
                                side = "PE",
                                changeInOi = pChg,
                                totalOi = r.peOi ?: 0L,
                                buildup = r.peBuildup,
                                explanation = if (pChg > 0) "Heavy Put OI addition (${r.peBuildup.labelEn}) strengthening downside floor."
                                else "Sharp Put OI unwinding (${r.peBuildup.labelEn}) weakening support."
                            )
                        }
                    }
                }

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
                    strikeRows = focusedRows,
                    unusualOiAlerts = unusualAlerts.sortedByDescending { abs(it.changeInOi) }.take(6)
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
        val bars: List<OhlcvBar>
    )

    private data class NseDirectBundle(
        val fiiDiiFlow: FiiDiiFlowData,
        val niftyDerivatives: DerivativesChainSnapshot,
        val bankNiftyDerivatives: DerivativesChainSnapshot,
        val fiiDiiDerivatives: FiiDiiDerivativesData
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

    override suspend fun fetchStockTimeframeBars(symbol: String, timeframe: ChartTimeframe): ParsedStockTimeframe? {
        return freeProvider.fetchStockTimeframeBars(symbol, timeframe)
    }
}
