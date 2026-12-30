package com.example.data.remote.upstox

import com.example.domain.model.DataStatus
import com.squareup.moshi.JsonReader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.Buffer
import java.io.IOException
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/**
 * Snapshot quote returned by Upstox official Market Quote REST API (/v2/market-quote/quotes).
 */
data class UpstoxRestQuote(
    val instrumentKey: String,
    val tradingSymbol: String,
    val lastPrice: Double,
    val openPrice: Double,
    val highPrice: Double,
    val lowPrice: Double,
    val previousClose: Double,
    val netChange: Double,
    val changePercent: Double,
    val volume: Long,
    val averagePrice: Double = 0.0,
    val oi: Double = 0.0,
    val feedTimestampMs: Long,
    val fetchedAtMs: Long
)

data class UpstoxRestHttpResponse(
    val code: Int,
    val body: String
)

data class UpstoxBatchQuoteFetchResult(
    val quotesByKey: Map<String, UpstoxRestQuote>,
    val requestedKeyCount: Int,
    val batchCount: Int,
    val succeededBatches: Int,
    val failedBatches: Int,
    val fetchedAtMs: Long,
    val partialFailure: Boolean = false,
    val authFailed: Boolean = false,
    val rateLimited: Boolean = false,
    val usedCooldownCache: Boolean = false,
    val errorMessage: String? = null
)

/**
 * Client for official Upstox Full Market Quote REST API:
 *   GET https://api.upstox.com/v2/market-quote/quotes?instrument_key=...
 *
 * Verified official specification constraints:
 * - Maximum 500 comma-separated instrument keys per request.
 * - Rate limits: 50 req/sec, 500 req/min, 2,000 req/30 min.
 * - Requires Bearer Analytics or Access Token (read from [UpstoxTokenStorage] when provided).
 * - Never logs, prints, or exposes the user's token.
 * - Uses Moshi [JsonReader] + [Buffer] for pure-JVM testability without org.json.
 */
class UpstoxMarketQuoteClient(
    private val tokenStorage: UpstoxTokenStorage? = null,
    private val httpClient: OkHttpClient = defaultRestHttpClient(),
    private val baseUrl: String = OFFICIAL_FULL_QUOTES_URL,
    private val maxKeysPerRequest: Int = OFFICIAL_MAX_KEYS_PER_REQUEST,
    private val cooldownMs: Long = DEFAULT_COOLDOWN_MS,
    private val maxRetries: Int = 2,
    private val retryBackoffBaseMs: Long = 800L,
    private val interBatchSpacingMs: Long = 60L,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val sleeper: suspend (Long) -> Unit = { ms -> delay(ms) },
    private val httpExecutor: (suspend (url: String, bearerToken: String) -> UpstoxRestHttpResponse)? = null
) {

    private val cacheLock = Any()
    private var cacheGeneration: Long = 0L

    @Volatile
    private var lastFetchAtMs: Long = 0L

    @Volatile
    private var lastRequestedSignature: String = ""

    @Volatile
    private var cachedQuotes: Map<String, UpstoxRestQuote> = emptyMap()

    @Volatile
    private var lastBatchSummary: String = "No REST quote batches fetched yet"

    fun getLastBatchSummary(): String = lastBatchSummary

    fun clearCache() {
        synchronized(cacheLock) {
            cacheGeneration++
            lastFetchAtMs = 0L
            lastRequestedSignature = ""
            cachedQuotes = emptyMap()
        }
    }

    suspend fun fetchFullQuotes(
        instrumentKeys: Collection<String>,
        overrideToken: String? = null,
        bypassCooldown: Boolean = false
    ): UpstoxBatchQuoteFetchResult = withContext(Dispatchers.IO) {
        val capturedGeneration = synchronized(cacheLock) { cacheGeneration }
        val nowMs = clock()
        val token = (overrideToken ?: tokenStorage?.getAnalyticsToken()).orEmpty().trim()
        val cleanedKeys = instrumentKeys
            .asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && it.contains('|') }
            .distinct()
            .toList()

        if (cleanedKeys.isEmpty()) {
            return@withContext UpstoxBatchQuoteFetchResult(
                quotesByKey = emptyMap(),
                requestedKeyCount = 0,
                batchCount = 0,
                succeededBatches = 0,
                failedBatches = 0,
                fetchedAtMs = nowMs,
                errorMessage = "No valid Upstox instrument keys requested"
            )
        }

        if (token.isEmpty()) {
            return@withContext UpstoxBatchQuoteFetchResult(
                quotesByKey = emptyMap(),
                requestedKeyCount = cleanedKeys.size,
                batchCount = 0,
                succeededBatches = 0,
                failedBatches = 0,
                fetchedAtMs = nowMs,
                authFailed = true,
                errorMessage = "Upstox Analytics Token not configured"
            )
        }

        val signature = cleanedKeys.sorted().joinToString(",")
        if (!bypassCooldown && cooldownMs > 0L) {
            val cachedHit = synchronized(cacheLock) {
                if (lastFetchAtMs > 0L &&
                    (nowMs - lastFetchAtMs) in 0 until cooldownMs &&
                    signature == lastRequestedSignature &&
                    cachedQuotes.isNotEmpty()
                ) {
                    cachedQuotes to lastFetchAtMs
                } else null
            }
            if (cachedHit != null) {
                return@withContext UpstoxBatchQuoteFetchResult(
                    quotesByKey = cachedHit.first,
                    requestedKeyCount = cleanedKeys.size,
                    batchCount = 0,
                    succeededBatches = 0,
                    failedBatches = 0,
                    fetchedAtMs = cachedHit.second,
                    usedCooldownCache = true
                )
            }
        }

        val effectiveBatchSize = maxKeysPerRequest.coerceIn(1, OFFICIAL_MAX_KEYS_PER_REQUEST)
        val batches = cleanedKeys.chunked(effectiveBatchSize)
        val mergedQuotes = LinkedHashMap<String, UpstoxRestQuote>(cleanedKeys.size)

        var succeeded = 0
        var failed = 0
        var authFailed = false
        var rateLimited = false
        var firstError: String? = null

        for ((index, batch) in batches.withIndex()) {
            if (index > 0 && interBatchSpacingMs > 0L) {
                sleeper(interBatchSpacingMs)
            }

            val batchOutcome = executeBatchWithRetry(batch, token)
            if (batchOutcome.authFailed) {
                authFailed = true
                failed += (batches.size - index)
                if (firstError == null) firstError = batchOutcome.errorMessage
                break
            }
            if (batchOutcome.rateLimited) {
                rateLimited = true
            }
            if (batchOutcome.quotes != null) {
                succeeded++
                batchOutcome.quotes.forEach { (key, quote) ->
                    val existing = mergedQuotes[key]
                    if (existing == null || quote.feedTimestampMs >= existing.feedTimestampMs) {
                        mergedQuotes[key] = quote
                    }
                }
            } else {
                failed++
                if (firstError == null) firstError = batchOutcome.errorMessage
            }
        }

        val completedAtMs = clock()
        if (mergedQuotes.isNotEmpty()) {
            val tokenStillValid = overrideToken != null || !tokenStorage?.getAnalyticsToken().isNullOrBlank()
            synchronized(cacheLock) {
                if (cacheGeneration == capturedGeneration && tokenStillValid) {
                    lastFetchAtMs = completedAtMs
                    lastRequestedSignature = signature
                    cachedQuotes = mergedQuotes.toMap()
                }
            }
        }

        val partialFailure = succeeded > 0 && failed > 0
        lastBatchSummary = buildString {
            append("REST batches: $succeeded/${batches.size} ok")
            append(", quotes=${mergedQuotes.size}/${cleanedKeys.size}")
            if (authFailed) append(" (AUTH 401/403)")
            else if (rateLimited) append(" (RATE LIMITED)")
            else if (partialFailure) append(" (PARTIAL)")
        }

        UpstoxBatchQuoteFetchResult(
            quotesByKey = mergedQuotes,
            requestedKeyCount = cleanedKeys.size,
            batchCount = batches.size,
            succeededBatches = succeeded,
            failedBatches = failed,
            fetchedAtMs = completedAtMs,
            partialFailure = partialFailure,
            authFailed = authFailed,
            rateLimited = rateLimited,
            usedCooldownCache = false,
            errorMessage = firstError
        )
    }

    private data class SingleBatchOutcome(
        val quotes: Map<String, UpstoxRestQuote>? = null,
        val authFailed: Boolean = false,
        val rateLimited: Boolean = false,
        val errorMessage: String? = null
    )

    private suspend fun executeBatchWithRetry(
        batchKeys: List<String>,
        bearerToken: String
    ): SingleBatchOutcome {
        val url = buildRequestUrl(baseUrl, batchKeys)
        var attempt = 0
        var sawRateLimit = false

        while (true) {
            val response = try {
                if (httpExecutor != null) {
                    httpExecutor.invoke(url, bearerToken)
                } else {
                    executeOkHttpGet(url, bearerToken)
                }
            } catch (e: IOException) {
                if (attempt < maxRetries) {
                    attempt++
                    sleeper(retryBackoffBaseMs * (1L shl (attempt - 1)))
                    continue
                }
                return SingleBatchOutcome(
                    rateLimited = sawRateLimit,
                    errorMessage = "Network error fetching Upstox REST quotes: ${e.message ?: "IO failure"}"
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return SingleBatchOutcome(
                    rateLimited = sawRateLimit,
                    errorMessage = "Unexpected error fetching Upstox REST quotes: ${e.javaClass.simpleName}"
                )
            }

            when (response.code) {
                in 200..299 -> {
                    return try {
                        val parsed = parseFullQuotesJson(
                            json = response.body,
                            requestedKeys = batchKeys,
                            fetchedAtMs = clock()
                        )
                        SingleBatchOutcome(quotes = parsed, rateLimited = sawRateLimit)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        SingleBatchOutcome(
                            rateLimited = sawRateLimit,
                            errorMessage = "Failed parsing Upstox REST quote payload: ${e.message ?: "invalid JSON"}"
                        )
                    }
                }
                401 -> {
                    // Immediate stop on invalid/expired token — never retry or expose token.
                    return SingleBatchOutcome(
                        authFailed = true,
                        errorMessage = "HTTP 401: Upstox Analytics Token expired or invalid — re-authenticate in Account & Security."
                    )
                }
                403 -> {
                    return SingleBatchOutcome(
                        authFailed = true,
                        errorMessage = "HTTP 403: Upstox scope missing or access forbidden for Market Quote."
                    )
                }
                429 -> {
                    sawRateLimit = true
                    if (attempt < maxRetries) {
                        attempt++
                        sleeper(retryBackoffBaseMs * (1L shl attempt))
                        continue
                    }
                    return SingleBatchOutcome(
                        rateLimited = true,
                        errorMessage = "Upstox REST API rate limit reached (HTTP 429)"
                    )
                }
                in 500..599 -> {
                    if (attempt < maxRetries) {
                        attempt++
                        sleeper(retryBackoffBaseMs * (1L shl (attempt - 1)))
                        continue
                    }
                    return SingleBatchOutcome(
                        rateLimited = sawRateLimit,
                        errorMessage = "Upstox REST server error (HTTP ${response.code})"
                    )
                }
                else -> {
                    return SingleBatchOutcome(
                        rateLimited = sawRateLimit,
                        errorMessage = "Upstox REST HTTP ${response.code}"
                    )
                }
            }
        }
    }

    /**
     * Blocking authenticated GET for other Upstox REST clients (for example the futures OI client).
     * Callers must run it on Dispatchers.IO.
     */
    fun executeRawGet(url: String, bearerToken: String): UpstoxRestHttpResponse =
        executeOkHttpGet(url, bearerToken)

    private fun executeOkHttpGet(url: String, bearerToken: String): UpstoxRestHttpResponse {
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $bearerToken")
            .header("Accept", "application/json")
            .get()
            .build()
        httpClient.newCall(request).execute().use { resp ->
            val bodyStr = resp.body?.string().orEmpty()
            return UpstoxRestHttpResponse(code = resp.code, body = bodyStr)
        }
    }

    companion object {
        const val OFFICIAL_FULL_QUOTES_URL = "https://api.upstox.com/v2/market-quote/quotes"
        const val OFFICIAL_LTP_QUOTES_URL_V3 = "https://api.upstox.com/v3/market-quote/ltp"
        const val OFFICIAL_OHLC_QUOTES_URL_V3 = "https://api.upstox.com/v3/market-quote/ohlc"
        const val OFFICIAL_MAX_KEYS_PER_REQUEST = 500
        const val OFFICIAL_RATE_LIMIT_PER_SEC = 50
        const val OFFICIAL_RATE_LIMIT_PER_MIN = 500
        const val OFFICIAL_RATE_LIMIT_PER_30MIN = 2000
        const val DEFAULT_REST_STALE_THRESHOLD_MS = 180_000L
        const val DEFAULT_COOLDOWN_MS = 5_000L

        fun defaultRestHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()

        fun buildRequestUrl(baseUrl: String, keys: List<String>): String {
            val encoded = URLEncoder.encode(keys.joinToString(","), "UTF-8")
            val sep = if (baseUrl.contains('?')) '&' else '?'
            return "$baseUrl${sep}instrument_key=$encoded"
        }

        /**
         * Classifies REST quote freshness strictly:
         * - Outside open session (with valid timestamp) -> [DataStatus.EOD]
         * - During open session & fresh (<= [staleThresholdMs]) -> [DataStatus.REST_SNAPSHOT] (NEVER LIVE)
         * - During open session & old/invalid timestamp -> [DataStatus.STALE]
         */
        fun classifyRestSnapshotStatus(
            snapshotTsMs: Long,
            nowMs: Long,
            isExchangeOpen: Boolean,
            staleThresholdMs: Long = DEFAULT_REST_STALE_THRESHOLD_MS
        ): DataStatus {
            if (!isExchangeOpen) {
                return if (snapshotTsMs > 0L) DataStatus.EOD else DataStatus.UNAVAILABLE
            }
            if (snapshotTsMs <= 0L) return DataStatus.STALE
            if (snapshotTsMs > nowMs + 60_000L) return DataStatus.STALE
            val ageMs = (nowMs - snapshotTsMs).coerceAtLeast(0L)
            return if (ageMs <= staleThresholdMs) DataStatus.REST_SNAPSHOT else DataStatus.STALE
        }

        /**
         * Parses Upstox `/v2/market-quote/quotes` JSON response using Moshi [JsonReader].
         * Note: Top-level `data` map keys look like `"NSE_EQ:RELIANCE"` or `"NSE_INDEX:Nifty 50"`,
         * while the authoritative pipe key lives in each object's `"instrument_token"` field.
         */
        fun parseFullQuotesJson(
            json: String,
            requestedKeys: Collection<String> = emptyList(),
            fetchedAtMs: Long = System.currentTimeMillis()
        ): Map<String, UpstoxRestQuote> {
            if (json.isBlank()) return emptyMap()
            val requestedByUpper = requestedKeys.associateBy { it.uppercase(Locale.US) }
            val result = LinkedHashMap<String, UpstoxRestQuote>()

            val buffer = Buffer().writeUtf8(json)
            val reader = JsonReader.of(buffer)
            reader.isLenient = true

            if (reader.peek() != JsonReader.Token.BEGIN_OBJECT) return emptyMap()
            reader.beginObject()
            while (reader.hasNext()) {
                when (reader.nextName()) {
                    "data" -> {
                        if (reader.peek() == JsonReader.Token.BEGIN_OBJECT) {
                            reader.beginObject()
                            while (reader.hasNext()) {
                                val mapEntryKey = reader.nextName()
                                if (reader.peek() == JsonReader.Token.BEGIN_OBJECT) {
                                    val parsed = readSingleQuoteObject(
                                        reader = reader,
                                        mapEntryKey = mapEntryKey,
                                        requestedByUpper = requestedByUpper,
                                        fetchedAtMs = fetchedAtMs
                                    )
                                    if (parsed != null) {
                                        result[parsed.instrumentKey] = parsed
                                    }
                                } else {
                                    reader.skipValue()
                                }
                            }
                            reader.endObject()
                        } else {
                            reader.skipValue()
                        }
                    }
                    else -> reader.skipValue()
                }
            }
            reader.endObject()
            return result
        }

        private fun readSingleQuoteObject(
            reader: JsonReader,
            mapEntryKey: String,
            requestedByUpper: Map<String, String>,
            fetchedAtMs: Long
        ): UpstoxRestQuote? {
            var instrumentToken = ""
            var symbol = ""
            var lastPrice = 0.0
            var netChange = Double.NaN
            var volume = 0L
            var averagePrice = 0.0
            var oi = 0.0
            var timestampStr = ""
            var lastTradeTimeStr = ""
            var open = 0.0
            var high = 0.0
            var low = 0.0
            var ohlcClose = 0.0

            reader.beginObject()
            while (reader.hasNext()) {
                when (reader.nextName()) {
                    "instrument_token" -> instrumentToken = readNextStringOrEmpty(reader)
                    "symbol" -> symbol = readNextStringOrEmpty(reader)
                    "last_price" -> lastPrice = readNextDoubleOrDefault(reader, 0.0)
                    "net_change" -> netChange = readNextDoubleOrDefault(reader, Double.NaN)
                    "volume" -> volume = readNextLongOrDefault(reader, 0L)
                    "average_price" -> averagePrice = readNextDoubleOrDefault(reader, 0.0)
                    "oi" -> oi = readNextDoubleOrDefault(reader, 0.0)
                    "timestamp" -> timestampStr = readNextStringOrEmpty(reader)
                    "last_trade_time" -> lastTradeTimeStr = readNextStringOrEmpty(reader)
                    "ohlc" -> {
                        if (reader.peek() == JsonReader.Token.BEGIN_OBJECT) {
                            reader.beginObject()
                            while (reader.hasNext()) {
                                when (reader.nextName()) {
                                    "open" -> open = readNextDoubleOrDefault(reader, 0.0)
                                    "high" -> high = readNextDoubleOrDefault(reader, 0.0)
                                    "low" -> low = readNextDoubleOrDefault(reader, 0.0)
                                    "close" -> ohlcClose = readNextDoubleOrDefault(reader, 0.0)
                                    else -> reader.skipValue()
                                }
                            }
                            reader.endObject()
                        } else {
                            reader.skipValue()
                        }
                    }
                    else -> reader.skipValue()
                }
            }
            reader.endObject()

            if (lastPrice <= 0.0 || !lastPrice.isFinite()) return null

            val resolvedKey = when {
                instrumentToken.contains('|') -> {
                    requestedByUpper[instrumentToken.uppercase(Locale.US)] ?: instrumentToken
                }
                mapEntryKey.contains('|') -> {
                    requestedByUpper[mapEntryKey.uppercase(Locale.US)] ?: mapEntryKey
                }
                else -> {
                    val colonPipe = mapEntryKey.replace(':', '|')
                    requestedByUpper[colonPipe.uppercase(Locale.US)]
                        ?: requestedByUpper.values.firstOrNull { reqKey ->
                            symbol.isNotBlank() && reqKey.endsWith("|$symbol", ignoreCase = true)
                        }
                        ?: colonPipe
                }
            }

            val derivedSymbol = when {
                symbol.isNotBlank() -> symbol.trim()
                mapEntryKey.contains(':') -> mapEntryKey.substringAfter(':').trim()
                resolvedKey.contains('|') -> resolvedKey.substringAfter('|').trim()
                else -> mapEntryKey
            }

            // Upstox Full Market Quote: ohlc.close holds reference close; fallback to (lastPrice - netChange).
            val prevClose = when {
                ohlcClose > 0.0 -> ohlcClose
                !netChange.isNaN() && netChange.isFinite() && (lastPrice - netChange) > 0.0 ->
                    lastPrice - netChange
                else -> lastPrice
            }
            val effectiveNetChange = if (!netChange.isNaN() && netChange.isFinite()) {
                // If ohlc.close is present and netChange is near zero while price moved vs prevClose, trust non-zero diff
                if (abs(netChange) < 1e-9 && ohlcClose > 0.0) lastPrice - ohlcClose else netChange
            } else {
                if (prevClose > 0.0) lastPrice - prevClose else 0.0
            }
            val changePct = if (prevClose > 0.0) (effectiveNetChange / prevClose) * 100.0 else 0.0

            val feedTs = parseUpstoxTimestampMs(timestampStr).takeIf { it > 0L }
                ?: parseUpstoxTimestampMs(lastTradeTimeStr).takeIf { it > 0L }
                ?: fetchedAtMs

            return UpstoxRestQuote(
                instrumentKey = resolvedKey,
                tradingSymbol = derivedSymbol,
                lastPrice = lastPrice,
                openPrice = open,
                highPrice = if (high > 0.0) high else lastPrice,
                lowPrice = if (low > 0.0) low else lastPrice,
                previousClose = prevClose,
                netChange = effectiveNetChange,
                changePercent = changePct,
                volume = volume.coerceAtLeast(0L),
                averagePrice = averagePrice,
                oi = oi,
                feedTimestampMs = feedTs,
                fetchedAtMs = fetchedAtMs
            )
        }

        private fun readNextStringOrEmpty(reader: JsonReader): String {
            return when (reader.peek()) {
                JsonReader.Token.STRING -> reader.nextString()
                JsonReader.Token.NUMBER -> reader.nextString()
                JsonReader.Token.NULL -> {
                    reader.nextNull<Any>()
                    ""
                }
                else -> {
                    reader.skipValue()
                    ""
                }
            }
        }

        private fun readNextDoubleOrDefault(reader: JsonReader, default: Double): Double {
            return when (reader.peek()) {
                JsonReader.Token.NUMBER -> reader.nextDouble()
                JsonReader.Token.STRING -> reader.nextString().toDoubleOrNull() ?: default
                JsonReader.Token.NULL -> {
                    reader.nextNull<Any>()
                    default
                }
                else -> {
                    reader.skipValue()
                    default
                }
            }
        }

        private fun readNextLongOrDefault(reader: JsonReader, default: Long): Long {
            return when (reader.peek()) {
                JsonReader.Token.NUMBER -> reader.nextDouble().toLong()
                JsonReader.Token.STRING -> reader.nextString().toDoubleOrNull()?.toLong() ?: default
                JsonReader.Token.NULL -> {
                    reader.nextNull<Any>()
                    default
                }
                else -> {
                    reader.skipValue()
                    default
                }
            }
        }

        fun parseUpstoxTimestampMs(raw: String): Long {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return 0L
            trimmed.toLongOrNull()?.let { numeric ->
                return when {
                    numeric >= 1_000_000_000_000L -> numeric
                    numeric >= 1_000_000_000L -> numeric * 1000L
                    else -> 0L
                }
            }
            val patterns = listOf(
                "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
                "yyyy-MM-dd'T'HH:mm:ssXXX",
                "yyyy-MM-dd'T'HH:mm:ss.SSSX",
                "yyyy-MM-dd'T'HH:mm:ssX",
                "yyyy-MM-dd'T'HH:mm:ss.SSS",
                "yyyy-MM-dd'T'HH:mm:ss",
                "yyyy-MM-dd HH:mm:ss"
            )
            for (pattern in patterns) {
                try {
                    val fmt = SimpleDateFormat(pattern, Locale.US).apply {
                        isLenient = false
                        timeZone = TimeZone.getTimeZone("Asia/Kolkata")
                    }
                    val date = fmt.parse(trimmed)
                    if (date != null) return date.time
                } catch (_: Exception) {
                    // Try next pattern
                }
            }
            return 0L
        }
    }
}
