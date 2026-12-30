package com.example.data.remote

import com.example.domain.engine.MarketSessionEngine
import com.example.domain.model.DataStatus
import com.example.domain.model.FiiDiiFlowData
import com.example.domain.model.MacroQuote
import com.squareup.moshi.JsonReader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.Buffer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit

data class AuthorizedFeedHttpResponse(
    val code: Int,
    val body: String
)

/**
 * Configuration slot for an authorized, licensed FII/DII EOD institutional flow API (Factors #1 & #2).
 * Zero credentials are hardcoded; values are supplied at runtime via user Settings / BuildConfig.
 * NSE HTML scraping remains strictly disabled for Phase 6.2 compliance.
 */
data class AuthorizedFiiDiiConfig(
    val endpointUrl: String? = null,
    val apiKey: String? = null,
    val headerName: String = "Authorization",
    val useBearerPrefix: Boolean = true,
    val sourceLabel: String = "Authorized FII/DII EOD Feed"
) {
    val isConfigured: Boolean
        get() = !endpointUrl.isNullOrBlank() && endpointUrl.trim().startsWith("https://") && !apiKey.isNullOrBlank()
}

interface FiiDiiDataSource {
    suspend fun fetchFiiDiiFlow(nowMs: Long = System.currentTimeMillis()): FiiDiiFlowData
}

/**
 * Configuration slot for an authorized, licensed macro & global equity feed (Factors #3, #4, #11, #12).
 * Supports normalized JSON for GIFTNIFTY, NASDAQ, SP500, DOW, USDINR, BRENT, and UST10Y.
 * Never fabricates ticks or labels REST/EOD responses as LIVE.
 */
data class AuthorizedMacroConfig(
    val endpointUrl: String? = null,
    val apiKey: String? = null,
    val headerName: String = "Authorization",
    val useBearerPrefix: Boolean = true,
    val sourceLabel: String = "Authorized Macro Feed"
) {
    val isConfigured: Boolean
        get() = !endpointUrl.isNullOrBlank() && endpointUrl.trim().startsWith("https://") && !apiKey.isNullOrBlank()
}

data class MacroFeedBatchResult(
    val quotes: List<MacroQuote>,
    val errorSummary: String?
)

interface MacroFeedDataSource {
    suspend fun fetchMacroQuotes(nowMs: Long = System.currentTimeMillis()): MacroFeedBatchResult
}

/**
 * Default strict FII/DII EOD client backed by an injectable HTTP executor.
 * Fails closed as [DataStatus.UNAVAILABLE] when unconfigured, unauthorized, rate-limited,
 * or returning invalid/future timestamps.
 */
class DefaultFiiDiiDataSource(
    private val configProvider: () -> AuthorizedFiiDiiConfig,
    private val httpExecutor: suspend (url: String, headers: Map<String, String>) -> AuthorizedFeedHttpResponse = defaultOkHttpExecutor(),
    private val clock: () -> Long = { System.currentTimeMillis() }
) : FiiDiiDataSource {

    override suspend fun fetchFiiDiiFlow(nowMs: Long): FiiDiiFlowData = withContext(Dispatchers.IO) {
        val effectiveNow = if (nowMs > 0L) nowMs else clock()
        val config = configProvider()
        if (!config.isConfigured) {
            return@withContext unavailableFiiDii(
                source = config.sourceLabel,
                note = UNCONFIGURED_FII_DII_MESSAGE
            )
        }

        val url = config.endpointUrl!!.trim()
        val headers = buildAuthHeaders(config.apiKey!!, config.headerName, config.useBearerPrefix)

        val resp = try {
            httpExecutor(url, headers)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return@withContext unavailableFiiDii(
                source = config.sourceLabel,
                note = "Network error contacting authorized FII/DII feed: ${e.javaClass.simpleName}."
            )
        }

        when (resp.code) {
            401 -> return@withContext unavailableFiiDii(
                source = config.sourceLabel,
                note = "HTTP 401: Authorized FII/DII feed key rejected or expired."
            )
            403 -> return@withContext unavailableFiiDii(
                source = config.sourceLabel,
                note = "HTTP 403: Authorized FII/DII feed access forbidden."
            )
            429 -> return@withContext unavailableFiiDii(
                source = config.sourceLabel,
                note = "HTTP 429: Authorized FII/DII feed rate limit reached."
            )
            !in 200..299 -> return@withContext unavailableFiiDii(
                source = config.sourceLabel,
                note = "HTTP ${resp.code}: Authorized FII/DII feed returned an error."
            )
        }

        parseFiiDiiJson(resp.body, config.sourceLabel, effectiveNow)
            ?: unavailableFiiDii(
                source = config.sourceLabel,
                note = "Authorized FII/DII feed returned invalid or incomplete JSON payload."
            )
    }

    internal fun parseFiiDiiJson(
        json: String,
        sourceLabel: String,
        nowMs: Long
    ): FiiDiiFlowData? {
        if (json.isBlank()) return null
        val reader = JsonReader.of(Buffer().writeUtf8(json))
        var dateStr: String? = null
        var fiiBuy: Double? = null
        var fiiSell: Double? = null
        var fiiNet: Double? = null
        var diiBuy: Double? = null
        var diiSell: Double? = null
        var diiNet: Double? = null
        var tsMs = 0L

        fun readFields(r: JsonReader) {
            r.beginObject()
            while (r.hasNext()) {
                when (r.nextName()) {
                    "data" -> {
                        if (r.peek() == JsonReader.Token.BEGIN_OBJECT) {
                            readFields(r)
                        } else {
                            r.skipValue()
                        }
                    }
                    "date", "dateStr", "trade_date" -> dateStr = readStringOrNull(r)
                    "fii_buy_cr", "fiiBuyCrore", "fii_buy" -> fiiBuy = readFiniteDoubleOrNull(r)
                    "fii_sell_cr", "fiiSellCrore", "fii_sell" -> fiiSell = readFiniteDoubleOrNull(r)
                    "fii_net_cr", "fiiNetCrore", "fii_net" -> fiiNet = readFiniteDoubleOrNull(r)
                    "dii_buy_cr", "diiBuyCrore", "dii_buy" -> diiBuy = readFiniteDoubleOrNull(r)
                    "dii_sell_cr", "diiSellCrore", "dii_sell" -> diiSell = readFiniteDoubleOrNull(r)
                    "dii_net_cr", "diiNetCrore", "dii_net" -> diiNet = readFiniteDoubleOrNull(r)
                    "timestamp", "updated_at", "lastUpdatedEpochMs" -> {
                        val parsed = readTimestampMs(r)
                        if (parsed > 0L) tsMs = parsed
                    }
                    else -> r.skipValue()
                }
            }
            r.endObject()
        }

        return try {
            readFields(reader)
            val resolvedFiiNet = fiiNet ?: if (fiiBuy != null && fiiSell != null) fiiBuy!! - fiiSell!! else null
            val resolvedDiiNet = diiNet ?: if (diiBuy != null && diiSell != null) diiBuy!! - diiSell!! else null
            if (resolvedFiiNet == null && resolvedDiiNet == null) return null
            val validTs = when {
                tsMs in 1L..nowMs -> tsMs
                tsMs > nowMs -> return null // Reject future timestamps
                else -> parseDateOnlyIstMs(dateStr)?.takeIf { it in 1L..nowMs } ?: return null
            }
            val displayDate = dateStr?.takeIf { it.isNotBlank() } ?: formatDateIst(validTs)
            FiiDiiFlowData(
                dateStr = displayDate,
                fiiBuyCrore = fiiBuy,
                fiiSellCrore = fiiSell,
                fiiNetCrore = resolvedFiiNet,
                diiBuyCrore = diiBuy,
                diiSellCrore = diiSell,
                diiNetCrore = resolvedDiiNet,
                dataStatus = DataStatus.EOD,
                source = sourceLabel,
                statusNote = "Verified EOD institutional cash flow ($displayDate).",
                lastUpdatedEpochMs = validTs
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun unavailableFiiDii(source: String, note: String): FiiDiiFlowData = FiiDiiFlowData(
        dateStr = "",
        fiiBuyCrore = null,
        fiiSellCrore = null,
        fiiNetCrore = null,
        diiBuyCrore = null,
        diiSellCrore = null,
        diiNetCrore = null,
        dataStatus = DataStatus.UNAVAILABLE,
        source = source,
        statusNote = note,
        lastUpdatedEpochMs = 0L
    )

    companion object {
        const val UNCONFIGURED_FII_DII_MESSAGE =
            "Connect authorized FII/DII EOD feed in Settings (NSE scraping disabled)."
    }
}

/**
 * Default strict Macro Feed client backed by an injectable HTTP executor.
 * Covers Factor #3 (GIFTNIFTY), Factor #4 (NASDAQ, SP500, DOW), Factor #11 (USDINR),
 * and Factor #12 (BRENT, UST10Y). Never labels REST responses as LIVE.
 */
class DefaultMacroFeedDataSource(
    private val configProvider: () -> AuthorizedMacroConfig,
    private val httpExecutor: suspend (url: String, headers: Map<String, String>) -> AuthorizedFeedHttpResponse = defaultOkHttpExecutor(),
    private val clock: () -> Long = { System.currentTimeMillis() }
) : MacroFeedDataSource {

    override suspend fun fetchMacroQuotes(nowMs: Long): MacroFeedBatchResult = withContext(Dispatchers.IO) {
        val effectiveNow = if (nowMs > 0L) nowMs else clock()
        val config = configProvider()
        if (!config.isConfigured) {
            return@withContext MacroFeedBatchResult(
                quotes = SUPPORTED_SPECS.map { unavailableQuote(it, UNCONFIGURED_MACRO_MESSAGE) },
                errorSummary = UNCONFIGURED_MACRO_MESSAGE
            )
        }

        val url = config.endpointUrl!!.trim()
        val headers = buildAuthHeaders(config.apiKey!!, config.headerName, config.useBearerPrefix)

        val resp = try {
            httpExecutor(url, headers)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val msg = "Network error contacting authorized macro feed: ${e.javaClass.simpleName}."
            return@withContext MacroFeedBatchResult(
                quotes = SUPPORTED_SPECS.map { unavailableQuote(it, msg) },
                errorSummary = msg
            )
        }

        when (resp.code) {
            401 -> {
                val msg = "HTTP 401: Authorized macro feed API key rejected or expired."
                return@withContext MacroFeedBatchResult(SUPPORTED_SPECS.map { unavailableQuote(it, msg) }, msg)
            }
            403 -> {
                val msg = "HTTP 403: Authorized macro feed access forbidden."
                return@withContext MacroFeedBatchResult(SUPPORTED_SPECS.map { unavailableQuote(it, msg) }, msg)
            }
            429 -> {
                val msg = "HTTP 429: Authorized macro feed rate limit reached."
                return@withContext MacroFeedBatchResult(SUPPORTED_SPECS.map { unavailableQuote(it, msg) }, msg)
            }
            !in 200..299 -> {
                val msg = "HTTP ${resp.code}: Authorized macro feed returned an error."
                return@withContext MacroFeedBatchResult(SUPPORTED_SPECS.map { unavailableQuote(it, msg) }, msg)
            }
        }

        val parsed = parseMacroJson(resp.body, config.sourceLabel, effectiveNow)
        if (parsed.isEmpty()) {
            val msg = "Authorized macro feed returned no valid quotes."
            return@withContext MacroFeedBatchResult(
                quotes = SUPPORTED_SPECS.map { unavailableQuote(it, msg) },
                errorSummary = msg
            )
        }

        val merged = SUPPORTED_SPECS.map { spec ->
            parsed[spec.id] ?: unavailableQuote(spec, "Symbol ${spec.id} omitted by authorized macro feed.")
        }
        MacroFeedBatchResult(quotes = merged, errorSummary = null)
    }

    internal fun parseMacroJson(
        json: String,
        sourceLabel: String,
        nowMs: Long
    ): Map<String, MacroQuote> {
        if (json.isBlank()) return emptyMap()
        val result = linkedMapOf<String, MacroQuote>()
        val specById = SUPPORTED_SPECS.associateBy { it.id }

        fun readQuoteObj(r: JsonReader, mapKeyId: String? = null) {
            var id = mapKeyId.orEmpty()
            var price: Double? = null
            var changePct: Double? = null
            var tsMs = 0L
            var isEodHint = false

            r.beginObject()
            while (r.hasNext()) {
                when (r.nextName()) {
                    "id", "symbol" -> {
                        val raw = readStringOrNull(r).orEmpty().trim().uppercase(Locale.US)
                        if (id.isBlank()) id = normalizeMacroId(raw)
                    }
                    "price", "last_price", "close" -> price = readFiniteDoubleOrNull(r)?.takeIf { it > 0.0 }
                    "change_pct", "changePercent", "pct_change" -> changePct = readFiniteDoubleOrNull(r)
                    "timestamp", "updated_at", "lastUpdatedEpochMs" -> {
                        val parsed = readTimestampMs(r)
                        if (parsed > 0L) tsMs = parsed
                    }
                    "data_status", "status" -> {
                        val s = readStringOrNull(r).orEmpty().uppercase(Locale.US)
                        if (s == "EOD") isEodHint = true
                    }
                    else -> r.skipValue()
                }
            }
            r.endObject()

            val spec = specById[normalizeMacroId(id)] ?: return
            if (price == null || tsMs <= 0L || tsMs > nowMs) return

            val ageMs = nowMs - tsMs
            val isStale = ageMs > MAX_MACRO_FRESHNESS_MS
            val status = when {
                isStale -> DataStatus.STALE
                isEodHint -> DataStatus.EOD
                spec.id == "GIFTNIFTY" && !MarketSessionEngine.evaluateSession(nowMs).isIndianExchangeOpen -> DataStatus.EOD
                else -> DataStatus.REST_SNAPSHOT
            }
            result[spec.id] = MacroQuote(
                id = spec.id,
                symbol = spec.symbol,
                labelEn = spec.labelEn,
                labelHi = spec.labelHi,
                unit = spec.unit,
                price = price,
                changePercent = changePct,
                dataStatus = status,
                source = sourceLabel,
                lastUpdatedEpochMs = tsMs
            )
        }

        try {
            val reader = JsonReader.of(Buffer().writeUtf8(json))
            when (reader.peek()) {
                JsonReader.Token.BEGIN_ARRAY -> {
                    reader.beginArray()
                    while (reader.hasNext()) {
                        if (reader.peek() == JsonReader.Token.BEGIN_OBJECT) {
                            readQuoteObj(reader)
                        } else reader.skipValue()
                    }
                    reader.endArray()
                }
                JsonReader.Token.BEGIN_OBJECT -> {
                    reader.beginObject()
                    while (reader.hasNext()) {
                        val key = reader.nextName()
                        when {
                            key == "data" || key == "quotes" -> {
                                when (reader.peek()) {
                                    JsonReader.Token.BEGIN_ARRAY -> {
                                        reader.beginArray()
                                        while (reader.hasNext()) {
                                            if (reader.peek() == JsonReader.Token.BEGIN_OBJECT) {
                                                readQuoteObj(reader)
                                            } else reader.skipValue()
                                        }
                                        reader.endArray()
                                    }
                                    JsonReader.Token.BEGIN_OBJECT -> {
                                        reader.beginObject()
                                        while (reader.hasNext()) {
                                            val nestedKey = reader.nextName()
                                            if (reader.peek() == JsonReader.Token.BEGIN_OBJECT) {
                                                readQuoteObj(reader, normalizeMacroId(nestedKey))
                                            } else reader.skipValue()
                                        }
                                        reader.endObject()
                                    }
                                    else -> reader.skipValue()
                                }
                            }
                            reader.peek() == JsonReader.Token.BEGIN_OBJECT -> {
                                readQuoteObj(reader, normalizeMacroId(key))
                            }
                            else -> reader.skipValue()
                        }
                    }
                    reader.endObject()
                }
                else -> {}
            }
        } catch (_: Exception) {
            return emptyMap()
        }
        return result
    }

    internal data class MacroSpec(
        val id: String,
        val symbol: String,
        val labelEn: String,
        val labelHi: String,
        val unit: String
    )

    private fun unavailableQuote(spec: MacroSpec, reason: String): MacroQuote = MacroQuote(
        id = spec.id,
        symbol = spec.symbol,
        labelEn = spec.labelEn,
        labelHi = spec.labelHi,
        unit = spec.unit,
        price = null,
        changePercent = null,
        dataStatus = DataStatus.UNAVAILABLE,
        source = reason,
        lastUpdatedEpochMs = 0L
    )

    private fun normalizeMacroId(raw: String): String = when (raw.uppercase(Locale.US)) {
        "GIFTNIFTY", "GIFT_NIFTY", "^GIFTNIFTY" -> "GIFTNIFTY"
        "NASDAQ", "^IXIC", "NDQ", "IXIC" -> "NASDAQ"
        "SP500", "S&P500", "^GSPC", "SPX", "GSPC" -> "SP500"
        "DOW", "DJI", "^DJI", "DOWJONES" -> "DOW"
        "USDINR", "USD/INR", "INR=X" -> "USDINR"
        "BRENT", "BZ=F", "UKOIL", "BRENT_CRUDE" -> "BRENT"
        "UST10Y", "US10Y", "^TNX", "TNX" -> "UST10Y"
        else -> raw.uppercase(Locale.US)
    }

    companion object {
        const val UNCONFIGURED_MACRO_MESSAGE =
            "API key required (configure authorized macro feed)"
        const val MAX_MACRO_FRESHNESS_MS = 24L * 60L * 60L * 1000L // 24h for macro/EOD quotes

        internal val SUPPORTED_SPECS = listOf(
            MacroSpec("GIFTNIFTY", "GIFTNIFTY", "GIFT NIFTY", "GIFT निफ्टी", "pts"),
            MacroSpec("NASDAQ", "^IXIC", "Nasdaq Composite", "नैस्डैक", "pts"),
            MacroSpec("SP500", "^GSPC", "S&P 500", "एसएंडपी 500", "pts"),
            MacroSpec("DOW", "^DJI", "Dow Jones", "डाउ जोन्स", "pts"),
            MacroSpec("USDINR", "USDINR", "USD / INR", "USD / INR", "₹"),
            MacroSpec("BRENT", "BRENT", "Brent Crude", "ब्रेंट कच्चा तेल", "$"),
            MacroSpec("UST10Y", "US10Y", "US 10Y Yield", "US 10Y यील्ड", "%")
        )
    }
}

private fun buildAuthHeaders(
    apiKey: String,
    headerName: String,
    useBearerPrefix: Boolean
): Map<String, String> {
    val cleanKey = apiKey.trim()
    val value = if (useBearerPrefix && headerName.equals("Authorization", ignoreCase = true) && !cleanKey.startsWith("Bearer ", ignoreCase = true)) {
        "Bearer $cleanKey"
    } else {
        cleanKey
    }
    return mapOf(
        "Accept" to "application/json",
        headerName.trim().ifEmpty { "Authorization" } to value
    )
}

private fun defaultOkHttpExecutor(): suspend (String, Map<String, String>) -> AuthorizedFeedHttpResponse {
    val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .followRedirects(false)
        .build()
    return { url, headers ->
        val reqBuilder = Request.Builder().url(url).get()
        headers.forEach { (k, v) -> reqBuilder.addHeader(k, v) }
        client.newCall(reqBuilder.build()).execute().use { resp ->
            AuthorizedFeedHttpResponse(
                code = resp.code,
                body = resp.body?.string().orEmpty()
            )
        }
    }
}

private fun readStringOrNull(reader: JsonReader): String? = when (reader.peek()) {
    JsonReader.Token.NULL -> { reader.nextNull<Any>(); null }
    JsonReader.Token.STRING -> reader.nextString()
    JsonReader.Token.NUMBER -> reader.nextString()
    else -> { reader.skipValue(); null }
}

private fun readFiniteDoubleOrNull(reader: JsonReader): Double? = when (reader.peek()) {
    JsonReader.Token.NULL -> { reader.nextNull<Any>(); null }
    JsonReader.Token.NUMBER -> reader.nextDouble().takeIf { it.isFinite() }
    JsonReader.Token.STRING -> reader.nextString().replace(",", "").toDoubleOrNull()?.takeIf { it.isFinite() }
    else -> { reader.skipValue(); null }
}

private fun readTimestampMs(reader: JsonReader): Long {
    return when (reader.peek()) {
        JsonReader.Token.NULL -> { reader.nextNull<Any>(); 0L }
        JsonReader.Token.NUMBER -> {
            val raw = reader.nextDouble().toLong()
            if (raw in 1_000_000_000L..9_999_999_999L) raw * 1000L else raw
        }
        JsonReader.Token.STRING -> {
            val raw = reader.nextString().trim()
            raw.toLongOrNull()?.let { n ->
                if (n in 1_000_000_000L..9_999_999_999L) n * 1000L else n
            } ?: parseIsoTimestampMs(raw)
        }
        else -> { reader.skipValue(); 0L }
    }
}

private fun parseIsoTimestampMs(raw: String): Long {
    val formats = listOf(
        "yyyy-MM-dd'T'HH:mm:ssXXX",
        "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
        "yyyy-MM-dd'T'HH:mm:ss'Z'",
        "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
        "yyyy-MM-dd HH:mm:ss"
    )
    for (fmt in formats) {
        try {
            val sdf = SimpleDateFormat(fmt, Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
                isLenient = false
            }
            val parsed = sdf.parse(raw)
            if (parsed != null && parsed.time > 0L) return parsed.time
        } catch (_: Exception) {
        }
    }
    return 0L
}

private fun parseDateOnlyIstMs(raw: String?): Long? {
    if (raw.isNullOrBlank()) return null
    val formats = listOf("yyyy-MM-dd", "dd-MMM-yyyy", "dd/MM/yyyy")
    for (fmt in formats) {
        try {
            val sdf = SimpleDateFormat(fmt, Locale.US).apply {
                timeZone = TimeZone.getTimeZone("Asia/Kolkata")
                isLenient = false
            }
            val parsed = sdf.parse(raw.trim())
            if (parsed != null && parsed.time > 0L) return parsed.time
        } catch (_: Exception) {
        }
    }
    return null
}

private fun formatDateIst(epochMs: Long): String {
    return SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("Asia/Kolkata")
    }.format(Date(epochMs))
}
