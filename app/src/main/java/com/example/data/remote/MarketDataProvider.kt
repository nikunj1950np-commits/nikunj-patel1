package com.example.data.remote

import android.util.Log
import com.example.BuildConfig
import com.example.domain.engine.NseUniverseRegistry
import com.example.domain.engine.OhlcvBar
import com.example.domain.engine.StockMeta
import com.example.domain.engine.TechnicalIndicatorEngine
import com.example.domain.model.ApiConnectionStatus
import com.example.domain.model.DataStatus
import com.example.domain.model.FiiDiiFlowData
import com.example.domain.model.IndexQuote
import com.example.domain.model.MacroQuote
import com.example.domain.model.StockQuote
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

data class MarketFeedBundle(
    val indices: Map<String, IndexQuote>,
    val macroQuotes: List<MacroQuote>,
    val stockQuotes: Map<String, StockQuote>,
    val fiiDiiFlow: FiiDiiFlowData,
    val connectionStatus: ApiConnectionStatus,
    val activeProviderName: String,
    val lastSyncEpochMs: Long,
    val statusDetail: String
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
}

/**
 * Primary zero-budget adapter backed by Yahoo Finance public v8 chart endpoints (NSE/BSE/Global FX/Crude)
 * and official NSE public FII/DII JSON check (with transparent UNAVAILABLE fallback if NSE blocks bots).
 * NEVER fabricates prices or stock counts.
 */
class FreePublicMarketDataProvider(
    private val httpClient: OkHttpClient = defaultMarketHttpClient()
) : MarketDataProvider {

    override val providerName: String = "Yahoo Finance Public NSE/BSE + NSE FII/DII Check"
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
            Triple("^CNXMID", "Nifty Midcap 100", "निफ्टी मिडकैप 100"),
            Triple("^CNXSMALLCAP", "Nifty Smallcap 100", "निफ्टी स्मॉलकैप 100")
        )

        val macroSpecs = listOf(
            MacroSpec("DXY", "DX-Y.NYB", "US Dollar Index (DXY)", "डॉलर इंडेक्स (DXY)", ""),
            MacroSpec("USDINR", "USDINR=X", "USD / INR", "डॉलर / रुपया", "₹"),
            MacroSpec("BRENT", "BZ=F", "Brent Crude Oil", "ब्रेंट कच्चा तेल", "$"),
            MacroSpec("INDIAVIX", "^INDIAVIX", "India VIX", "इंडिया VIX", ""),
            MacroSpec("SP500", "^GSPC", "S&P 500 (US)", "एस एंड पी 500 (US)", "")
        )

        val (indicesMap, macroList, stocksMap, fiiDii) = coroutineScope {
            val idxDeferred = indexSpecs.map { (sym, en, hi) ->
                async {
                    sym to fetchIndexQuote(sym, en, hi)
                }
            }
            val macroDeferred = macroSpecs.map { spec ->
                async { fetchMacroQuote(spec) }
            }
            val stockDeferred = NseUniverseRegistry.allStocks.map { meta ->
                async { fetchStockWithTechnicals(meta) }
            }
            val fiiDiiDeferred = async { fetchOfficialNseFiiDii() }

            val idxResult = idxDeferred.awaitAll().toMap()
            val macroResult = macroDeferred.awaitAll()
            val stockResult = stockDeferred.awaitAll().filterNotNull().associateBy { it.symbol }
            val fiiResult = fiiDiiDeferred.await()

            Quad(idxResult, macroResult, stockResult, fiiResult)
        }

        val liveIdxCount = indicesMap.values.count { it.price != null }
        val totalRequestedStocks = NseUniverseRegistry.allStocks.size
        val fetchedStocks = stocksMap.size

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
            indices = indicesMap,
            macroQuotes = macroList,
            stockQuotes = stocksMap,
            fiiDiiFlow = fiiDii,
            connectionStatus = connectionStatus,
            activeProviderName = providerName,
            lastSyncEpochMs = now,
            statusDetail = statusDetail
        )
    }

    private suspend fun fetchIndexQuote(symbol: String, nameEn: String, nameHi: String): IndexQuote {
        val chart = fetchYahooChart(symbol, range = "5d", interval = "1d")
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
            )
        }
        val change = chart.regularMarketPrice - chart.previousClose
        val pct = if (chart.previousClose > 0.0) (change / chart.previousClose) * 100.0 else 0.0
        return IndexQuote(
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
        // Fetch 3mo daily candles for true EMA 9, EMA 21, RSI 14, MACD(12,26,9) & 20-day avg volume
        // Plus intraday 15m bars (5d) when available for intraday VWAP!
        // To keep mobile latency crisp across 105 stocks, fetch 3mo daily in 1 fast call per stock
        // and use 5d/15m on top Nifty 50 / Bank Nifty / Defence stocks for exact intraday VWAP.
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
            try {
                val encoded = URLEncoder.encode(symbol, "UTF-8")
                val url = "https://query1.finance.yahoo.com/v8/finance/chart/$encoded?range=$range&interval=$interval&includePrePost=false"
                val request = Request.Builder()
                    .url(url)
                    .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/126.0 Mobile Safari/537.36")
                    .header("Accept", "application/json")
                    .build()

                httpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@withPermit null
                    val body = response.body?.string() ?: return@withPermit null
                    parseYahooChartJson(body)
                }
            } catch (e: Exception) {
                Log.w(TAG, "Chart fetch failed for $symbol: ${e.message}")
                null
            }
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

        // Compute true previous session close (second-to-last daily bar when range is multi-month)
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
            ageMs > 6L * 60L * 60L * 1000L -> DataStatus.HISTORICAL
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
     * Attempts official NSE India public FII/DII JSON endpoint.
     * If NSE Akamai WAF blocks mobile client session, returns transparent UNAVAILABLE
     * status — NEVER fabricates FII/DII crores.
     */
    private fun fetchOfficialNseFiiDii(): FiiDiiFlowData {
        val today = SimpleDateFormat("dd-MMM-yyyy", Locale.US).format(Date())
        return try {
            val initReq = Request.Builder()
                .url("https://www.nseindia.com/")
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/126.0 Safari/537.36")
                .header("Accept", "text/html,application/xhtml+xml")
                .header("Accept-Language", "en-US,en;q=0.9")
                .build()

            val cookies = mutableListOf<String>()
            httpClient.newCall(initReq).execute().use { resp ->
                resp.headers("Set-Cookie").forEach { cookie ->
                    cookies.add(cookie.substringBefore(";"))
                }
            }

            if (cookies.isEmpty()) {
                return unavailableFiiDii(today, "Official NSE session cookie restricted on mobile IP. Verify on nseindia.com or connect broker feed.")
            }

            val apiReq = Request.Builder()
                .url("https://www.nseindia.com/api/fiidiiTradeReact")
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/126.0 Safari/537.36")
                .header("Accept", "application/json")
                .header("Referer", "https://www.nseindia.com/reports/fii-dii")
                .header("Cookie", cookies.joinToString("; "))
                .build()

            httpClient.newCall(apiReq).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return unavailableFiiDii(today, "NSE FII/DII API returned HTTP ${resp.code}. No demo values substituted.")
                }
                val body = resp.body?.string().orEmpty()
                val arr = org.json.JSONArray(body)
                var fiiBuy: Double? = null
                var fiiSell: Double? = null
                var fiiNet: Double? = null
                var diiBuy: Double? = null
                var diiSell: Double? = null
                var diiNet: Double? = null
                var dateLabel = today

                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val cat = obj.optString("category", "").uppercase()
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
                    dataStatus = DataStatus.HISTORICAL,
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

    private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

    companion object {
        private const val TAG = "FreeMarketProvider"

        // Top 30 highest-liquidity Nifty/Bank/Defence equities fetch 5-minute intraday candles for exact VWAP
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

    override fun isConfigured(): Boolean {
        return BuildConfig.BROKER_API_KEY.isNotBlank() && BuildConfig.BROKER_API_KEY != "UNSET"
    }

    override suspend fun fetchFullMarketSnapshot(): MarketFeedBundle {
        // Falls back cleanly to FreePublicMarketDataProvider while reporting adapter readiness
        val freeProvider = FreePublicMarketDataProvider()
        val bundle = freeProvider.fetchFullMarketSnapshot()
        return bundle.copy(
            activeProviderName = if (isConfigured()) {
                "Broker Key Configured + Public NSE Fallback"
            } else {
                freeProvider.providerName
            }
        )
    }
}
