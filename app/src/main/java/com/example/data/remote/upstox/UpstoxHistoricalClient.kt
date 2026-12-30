package com.example.data.remote.upstox

import android.util.Log
import com.example.domain.engine.MarketSessionEngine
import com.example.domain.engine.OhlcvBar
import com.example.domain.model.ChartTimeframe
import com.squareup.moshi.JsonReader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okio.Buffer
import java.io.IOException
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume

enum class UpstoxHistoricalApiStatus(val label: String) {
    SUCCESS("SUCCESS"),
    EMPTY("EMPTY"),
    UNCONFIGURED("TOKEN_MISSING"),
    UNSUPPORTED_TIMEFRAME("UNSUPPORTED_TIMEFRAME"),
    UNAUTHORIZED("UNAUTHORIZED"),
    RATE_LIMITED("RATE_LIMITED"),
    HTTP_ERROR("HTTP_ERROR"),
    NETWORK_ERROR("NETWORK_ERROR")
}

data class UpstoxDateChunk(
    val fromDate: String,
    val toDate: String
)

data class UpstoxTimeframeQuerySpec(
    val unit: String,
    val interval: Int,
    val bucketMinutes: Int,
    val lookbackDays: Int,
    val maxChunkDays: Int,
    val includeIntradayEndpoint: Boolean,
    val supportsLowerTfFallback: Boolean
)

data class UpstoxCandleFetchResult(
    val instrumentKey: String,
    val timeframe: ChartTimeframe,
    val apiStatus: UpstoxHistoricalApiStatus,
    val candles: List<AggregatedUpstoxCandle>,
    val bars: List<OhlcvBar>,
    val fetchedAtMs: Long,
    val historicalCandleCount: Int,
    val intradayCandleCount: Int,
    val lastHistoricalCandleTimestampMs: Long?,
    val missingIntervalCount: Int,
    val usedLowerTimeframeAggregation: Boolean = false,
    val fromCache: Boolean = false,
    val authFailed: Boolean = false,
    val rateLimited: Boolean = false,
    val errorMessage: String? = null
)

/**
 * Production-ready Upstox V3 Historical & Intraday Candle API Client.
 *
 * Official Upstox V3 Documentation:
 * - Historical: GET /v3/historical-candle/{instrument_key}/{unit}/{interval}/{to_date}/{from_date}
 * - Intraday:   GET /v3/historical-candle/intraday/{instrument_key}/{unit}/{interval}
 *
 * Supported V3 units & intervals:
 * - minutes: 1..300 (3m, 5m, 10m, 15m, 30m supported; 1m->3m/15m IST fallback aggregation included)
 * - hours:   1..5   (1h, 4h supported)
 * - days:    1      (1D Daily supported)
 * - weeks:   1      (1W Weekly supported)
 * - months:  1      (1M Monthly supported)
 *
 * Guarantees:
 * - Pure-JVM Moshi JsonReader streaming parsing (zero org.json dependency).
 * - Validates HTTP response, API status == "success", and strict OHLC constraints (>0, finite, high>=low, open/close in range).
 * - Never fabricates missing interval gap candles; counts missing intervals transparently.
 * - Handles 401/403 (immediate stop), 429 (bounded exponential backoff), bounded LRU cache, and in-flight deduplication.
 * - Never logs or exposes the Analytics Token.
 */
class UpstoxHistoricalClient(
    private val tokenStorage: UpstoxTokenStorage,
    private val okHttpClient: OkHttpClient = OkHttpClient(),
    private val nowProviderMs: () -> Long = { System.currentTimeMillis() },
    private val backoffDelayFn: suspend (Long) -> Unit = { ms -> delay(ms) }
) {

    private data class CachedFetchEntry(
        val cachedAtMs: Long,
        val result: UpstoxCandleFetchResult
    )

    private data class InFlightRequestKey(
        val cacheKey: String,
        val cacheGeneration: Long
    )

    private val cacheLock = Any()
    private var cacheGeneration: Long = 0L
    private val lruCache = object : LinkedHashMap<String, CachedFetchEntry>(MAX_CACHE_ENTRIES, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CachedFetchEntry>?): Boolean {
            return size > MAX_CACHE_ENTRIES
        }
    }
    private val inFlightRequests = ConcurrentHashMap<InFlightRequestKey, CompletableDeferred<UpstoxCandleFetchResult>>()

    fun currentCacheGeneration(): Long = synchronized(cacheLock) { cacheGeneration }

    fun clearCache() {
        synchronized(cacheLock) {
            cacheGeneration++
            lruCache.clear()
        }
    }

    fun invalidateCacheForInstrument(instrumentKey: String) {
        synchronized(cacheLock) {
            val keysToRemove = lruCache.keys.filter { it.startsWith("$instrumentKey|") }
            keysToRemove.forEach { lruCache.remove(it) }
        }
    }

    /**
     * Synchronous legacy-compatible historical fetch for 3m, 5m, 15m, 60m, and 1D bootstrap paths.
     */
    fun fetchHistoricalCandles(
        instrumentKey: String,
        timeframeMinutes: Int,
        toDate: String, // format "yyyy-MM-dd"
        fromDate: String? = null
    ): List<AggregatedUpstoxCandle> {
        val token = tokenStorage.getAnalyticsToken()
        if (token.isNullOrBlank()) {
            safeLogW("Upstox Analytics Token unconfigured. Historical candle fetch skipped.")
            return emptyList()
        }

        val (unit, interval, bucketMinutes) = when (timeframeMinutes) {
            1 -> Triple("minutes", 1, 1)
            3 -> Triple("minutes", 3, 3)
            5 -> Triple("minutes", 5, 5)
            10 -> Triple("minutes", 10, 10)
            15 -> Triple("minutes", 15, 15)
            30 -> Triple("minutes", 30, 30)
            60 -> Triple("hours", 1, 60)
            240 -> Triple("hours", 4, 240)
            1440 -> Triple("days", 1, 1440)
            else -> {
                safeLogW("Invalid historical timeframe interval: $timeframeMinutes minutes.")
                return emptyList()
            }
        }

        val istFmt = newIstDateFormat("yyyy-MM-dd")
        val nowMs = nowProviderMs()
        val resolvedToDate = if (toDate.isBlank()) istFmt.format(Date(nowMs)) else toDate
        val resolvedFromDate = if (fromDate.isNullOrBlank()) {
            shiftDateDays(resolvedToDate, -30)
        } else {
            fromDate
        }

        val outcome = executeSingleHistoricalRequest(
            token = token,
            instrumentKey = instrumentKey,
            unit = unit,
            interval = interval,
            bucketMinutes = bucketMinutes,
            toDate = resolvedToDate,
            fromDate = resolvedFromDate,
            nowMs = nowMs
        )
        return outcome.candles
    }

    /**
     * Phase 5.8 suspended chart candle fetch:
     * Combines V3 Historical + today's V3 Intraday session candles with chunking,
     * 1m -> 3m/15m fallback IST aggregation, in-flight deduplication, LRU caching, and rate-limit handling.
     */
    suspend fun fetchStockChartCandles(
        instrumentKey: String,
        timeframe: ChartTimeframe,
        forceRefresh: Boolean = false,
        expectedCacheGeneration: Long? = null
    ): UpstoxCandleFetchResult = withContext(Dispatchers.IO) {
        val nowMs = nowProviderMs()
        val spec = timeframeSpec(timeframe)
        if (!UpstoxSubscriptionManager.isValidUpstoxInstrumentKey(instrumentKey)) {
            return@withContext UpstoxCandleFetchResult(
                instrumentKey = instrumentKey,
                timeframe = timeframe,
                apiStatus = UpstoxHistoricalApiStatus.HTTP_ERROR,
                candles = emptyList(),
                bars = emptyList(),
                fetchedAtMs = nowMs,
                historicalCandleCount = 0,
                intradayCandleCount = 0,
                lastHistoricalCandleTimestampMs = null,
                missingIntervalCount = 0,
                errorMessage = "Invalid Upstox instrument key: $instrumentKey"
            )
        }

        val (token, requestCacheGen) = synchronized(cacheLock) {
            val capturedGen = cacheGeneration
            if (expectedCacheGeneration != null && capturedGen != expectedCacheGeneration) {
                return@withContext UpstoxCandleFetchResult(
                    instrumentKey = instrumentKey,
                    timeframe = timeframe,
                    apiStatus = UpstoxHistoricalApiStatus.UNCONFIGURED,
                    candles = emptyList(),
                    bars = emptyList(),
                    fetchedAtMs = nowMs,
                    historicalCandleCount = 0,
                    intradayCandleCount = 0,
                    lastHistoricalCandleTimestampMs = null,
                    missingIntervalCount = 0,
                    errorMessage = "Session changed before historical fetch started"
                )
            }
            val capturedToken = tokenStorage.getAnalyticsToken()
            if (capturedToken.isNullOrBlank()) {
                return@withContext UpstoxCandleFetchResult(
                    instrumentKey = instrumentKey,
                    timeframe = timeframe,
                    apiStatus = UpstoxHistoricalApiStatus.UNCONFIGURED,
                    candles = emptyList(),
                    bars = emptyList(),
                    fetchedAtMs = nowMs,
                    historicalCandleCount = 0,
                    intradayCandleCount = 0,
                    lastHistoricalCandleTimestampMs = null,
                    missingIntervalCount = 0,
                    errorMessage = "Upstox Analytics Token not configured"
                )
            }
            capturedToken to capturedGen
        }

        val istDateFmt = newIstDateFormat("yyyy-MM-dd")
        val toDate = istDateFmt.format(Date(nowMs))
        val fromDate = shiftDateDays(toDate, -spec.lookbackDays)
        val cacheKey = "$instrumentKey|${timeframe.id}|$toDate|$fromDate"
        val isMarketOpen = MarketSessionEngine.evaluateSession(nowMs).isIndianExchangeOpen
        val ttlMs = if (spec.includeIntradayEndpoint && isMarketOpen) {
            INTRADAY_CACHE_TTL_MS
        } else {
            SWING_CACHE_TTL_MS
        }

        synchronized(cacheLock) {
            if (cacheGeneration == requestCacheGen && !forceRefresh) {
                val cached = lruCache[cacheKey]
                if (cached != null && (nowMs - cached.cachedAtMs) <= ttlMs) {
                    return@withContext cached.result.copy(fromCache = true)
                }
            }
        }

        // In-flight deduplication scoped per (cacheKey, cacheGeneration) so old requests never collide with new sessions
        val inFlightKey = InFlightRequestKey(cacheKey, requestCacheGen)
        val newDeferred = CompletableDeferred<UpstoxCandleFetchResult>()
        val existingDeferred = inFlightRequests.putIfAbsent(inFlightKey, newDeferred)
        if (existingDeferred != null) {
            return@withContext existingDeferred.await()
        }

        try {
            currentCoroutineContext().ensureActive()
            val fetched = executeFullChartFetch(
                token = token,
                instrumentKey = instrumentKey,
                timeframe = timeframe,
                spec = spec,
                fromDate = fromDate,
                toDate = toDate,
                nowMs = nowMs
            )
            currentCoroutineContext().ensureActive()
            if (fetched.apiStatus == UpstoxHistoricalApiStatus.SUCCESS || fetched.candles.isNotEmpty()) {
                synchronized(cacheLock) {
                    if (cacheGeneration == requestCacheGen && tokenStorage.getAnalyticsToken() == token) {
                        lruCache[cacheKey] = CachedFetchEntry(nowMs, fetched)
                    }
                }
            }
            newDeferred.complete(fetched)
            fetched
        } catch (e: CancellationException) {
            newDeferred.cancel(e)
            throw e
        } catch (t: Throwable) {
            val errRes = UpstoxCandleFetchResult(
                instrumentKey = instrumentKey,
                timeframe = timeframe,
                apiStatus = UpstoxHistoricalApiStatus.NETWORK_ERROR,
                candles = emptyList(),
                bars = emptyList(),
                fetchedAtMs = nowMs,
                historicalCandleCount = 0,
                intradayCandleCount = 0,
                lastHistoricalCandleTimestampMs = null,
                missingIntervalCount = 0,
                errorMessage = t.message ?: "Historical request failed"
            )
            newDeferred.complete(errRes)
            errRes
        } finally {
            inFlightRequests.remove(inFlightKey, newDeferred)
        }
    }

    private suspend fun executeFullChartFetch(
        token: String,
        instrumentKey: String,
        timeframe: ChartTimeframe,
        spec: UpstoxTimeframeQuerySpec,
        fromDate: String,
        toDate: String,
        nowMs: Long
    ): UpstoxCandleFetchResult {
        val chunks = buildDateChunks(fromDate, toDate, spec.maxChunkDays)
        val mergedByBucket = LinkedHashMap<Long, AggregatedUpstoxCandle>()
        var histCount = 0
        var intradayCount = 0
        var authFailed = false
        var rateLimited = false
        var lastError: String? = null
        var anyHttpSuccess = false
        var usedFallbackAgg = false

        // 1. Historical chunks
        for (chunk in chunks) {
            currentCoroutineContext().ensureActive()
            val outcome = executeRequestWithRateLimitRetry(
                token = token,
                url = buildHistoricalUrl(instrumentKey, spec.unit, spec.interval, chunk.toDate, chunk.fromDate),
                instrumentKey = instrumentKey,
                bucketMinutes = spec.bucketMinutes,
                nowMs = nowMs,
                isIntradaySession = false
            )
            if (outcome.authFailed) {
                authFailed = true
                lastError = outcome.errorMessage
                break
            }
            if (outcome.rateLimited) {
                rateLimited = true
                lastError = outcome.errorMessage
                break
            }
            if (outcome.httpSuccess) {
                anyHttpSuccess = true
                histCount += outcome.candles.size
                outcome.candles.forEach { c ->
                    mergedByBucket[c.bucketStartEpochMs] = c
                }
            } else if (!outcome.errorMessage.isNullOrBlank()) {
                lastError = outcome.errorMessage
            }
        }

        // 2. Today's Intraday session endpoint (if applicable and not auth/rate blocked)
        if (!authFailed && !rateLimited && spec.includeIntradayEndpoint) {
            currentCoroutineContext().ensureActive()
            val intradayOutcome = executeRequestWithRateLimitRetry(
                token = token,
                url = buildIntradayUrl(instrumentKey, spec.unit, spec.interval),
                instrumentKey = instrumentKey,
                bucketMinutes = spec.bucketMinutes,
                nowMs = nowMs,
                isIntradaySession = true
            )
            if (intradayOutcome.authFailed) {
                authFailed = true
                lastError = intradayOutcome.errorMessage
            } else if (intradayOutcome.rateLimited) {
                rateLimited = true
                lastError = intradayOutcome.errorMessage
            } else if (intradayOutcome.httpSuccess) {
                anyHttpSuccess = true
                intradayCount += intradayOutcome.candles.size
                intradayOutcome.candles.forEach { c ->
                    // Today's intraday candle overrides same-bucket if newer
                    val prev = mergedByBucket[c.bucketStartEpochMs]
                    if (prev == null || c.lastTickTimestampEpochMs >= prev.lastTickTimestampEpochMs) {
                        mergedByBucket[c.bucketStartEpochMs] = c
                    }
                }
            } else if (lastError.isNullOrBlank() && !intradayOutcome.errorMessage.isNullOrBlank()) {
                lastError = intradayOutcome.errorMessage
            }
        }

        // 3. Fallback: aggregate 1-minute V3 candles cleanly in IST if direct 3m/15m/10m yielded 0 bars
        if (!authFailed && !rateLimited && mergedByBucket.isEmpty() && spec.supportsLowerTfFallback && spec.bucketMinutes in listOf(3, 5, 10, 15, 30)) {
            currentCoroutineContext().ensureActive()
            val fallback1mList = mutableListOf<AggregatedUpstoxCandle>()
            val recentFrom = shiftDateDays(toDate, -minOf(spec.lookbackDays, 7))
            val hist1m = executeRequestWithRateLimitRetry(
                token = token,
                url = buildHistoricalUrl(instrumentKey, "minutes", 1, toDate, recentFrom),
                instrumentKey = instrumentKey,
                bucketMinutes = 1,
                nowMs = nowMs,
                isIntradaySession = false
            )
            if (hist1m.authFailed) {
                authFailed = true
                lastError = hist1m.errorMessage
            } else if (hist1m.rateLimited) {
                rateLimited = true
                lastError = hist1m.errorMessage
            } else {
                if (hist1m.httpSuccess) anyHttpSuccess = true
                fallback1mList += hist1m.candles
                currentCoroutineContext().ensureActive()
                val intra1m = executeRequestWithRateLimitRetry(
                    token = token,
                    url = buildIntradayUrl(instrumentKey, "minutes", 1),
                    instrumentKey = instrumentKey,
                    bucketMinutes = 1,
                    nowMs = nowMs,
                    isIntradaySession = true
                )
                if (intra1m.httpSuccess) {
                    anyHttpSuccess = true
                    fallback1mList += intra1m.candles
                }

                if (fallback1mList.isNotEmpty()) {
                    val aggregated = aggregateLowerTimeframeToIstInterval(
                        instrumentKey = instrumentKey,
                        sourceCandles = fallback1mList,
                        targetMinutes = spec.bucketMinutes,
                        nowMs = nowMs
                    )
                    if (aggregated.isNotEmpty()) {
                        usedFallbackAgg = true
                        aggregated.forEach { c -> mergedByBucket[c.bucketStartEpochMs] = c }
                        histCount = aggregated.size
                    }
                }
            }
        }

        val sortedCandles = mergedByBucket.values.sortedBy { it.bucketStartEpochMs }
        val bars = sortedCandles.map { it.toOhlcvBar() }
        val lastCandleTs = sortedCandles.lastOrNull()?.bucketStartEpochMs
        val missingGaps = if (spec.bucketMinutes < 60) {
            countMissingSameDayIntervals(sortedCandles, spec.bucketMinutes)
        } else {
            0
        }

        val apiStatus = when {
            authFailed -> UpstoxHistoricalApiStatus.UNAUTHORIZED
            rateLimited && sortedCandles.isEmpty() -> UpstoxHistoricalApiStatus.RATE_LIMITED
            sortedCandles.isNotEmpty() -> UpstoxHistoricalApiStatus.SUCCESS
            anyHttpSuccess -> UpstoxHistoricalApiStatus.EMPTY
            lastError?.contains("HTTP", ignoreCase = true) == true -> UpstoxHistoricalApiStatus.HTTP_ERROR
            else -> UpstoxHistoricalApiStatus.NETWORK_ERROR
        }

        return UpstoxCandleFetchResult(
            instrumentKey = instrumentKey,
            timeframe = timeframe,
            apiStatus = apiStatus,
            candles = sortedCandles,
            bars = bars,
            fetchedAtMs = nowMs,
            historicalCandleCount = histCount,
            intradayCandleCount = intradayCount,
            lastHistoricalCandleTimestampMs = lastCandleTs,
            missingIntervalCount = missingGaps,
            usedLowerTimeframeAggregation = usedFallbackAgg,
            fromCache = false,
            authFailed = authFailed,
            rateLimited = rateLimited,
            errorMessage = lastError
        )
    }

    private data class SingleHttpOutcome(
        val httpSuccess: Boolean,
        val candles: List<AggregatedUpstoxCandle>,
        val authFailed: Boolean = false,
        val rateLimited: Boolean = false,
        val errorMessage: String? = null
    )

    private suspend fun executeRequestWithRateLimitRetry(
        token: String,
        url: String,
        instrumentKey: String,
        bucketMinutes: Int,
        nowMs: Long,
        isIntradaySession: Boolean
    ): SingleHttpOutcome {
        val backoffs = listOf(450L, 950L)
        var attempt = 0
        while (true) {
            currentCoroutineContext().ensureActive()
            val outcome = executeHttpGetCancellable(
                token = token,
                url = url,
                instrumentKey = instrumentKey,
                bucketMinutes = bucketMinutes,
                nowMs = nowMs,
                isIntradaySession = isIntradaySession
            )
            if (outcome.authFailed || !outcome.rateLimited || attempt >= backoffs.size) {
                return outcome
            }
            backoffDelayFn(backoffs[attempt])
            attempt++
        }
    }

    private fun executeSingleHistoricalRequest(
        token: String,
        instrumentKey: String,
        unit: String,
        interval: Int,
        bucketMinutes: Int,
        toDate: String,
        fromDate: String,
        nowMs: Long
    ): SingleHttpOutcome {
        val url = buildHistoricalUrl(instrumentKey, unit, interval, toDate, fromDate)
        return executeHttpGet(
            token = token,
            url = url,
            instrumentKey = instrumentKey,
            bucketMinutes = bucketMinutes,
            nowMs = nowMs,
            isIntradaySession = false
        )
    }

    private suspend fun executeHttpGetCancellable(
        token: String,
        url: String,
        instrumentKey: String,
        bucketMinutes: Int,
        nowMs: Long,
        isIntradaySession: Boolean
    ): SingleHttpOutcome = suspendCancellableCoroutine { cont ->
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $token")
            .header("Accept", "application/json")
            .build()

        val call = okHttpClient.newCall(request)
        cont.invokeOnCancellation {
            call.cancel()
        }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (!cont.isActive) return
                safeLogE("Exception fetching Upstox V3 candles (${e::class.java.simpleName}): ${e.message}")
                cont.resume(
                    SingleHttpOutcome(
                        httpSuccess = false,
                        candles = emptyList(),
                        errorMessage = "${e::class.java.simpleName}: ${e.message ?: "Network error"}"
                    )
                )
            }

            override fun onResponse(call: Call, response: Response) {
                response.use { res ->
                    if (!cont.isActive) return
                    val outcome = try {
                        parseHttpResponse(
                            response = res,
                            instrumentKey = instrumentKey,
                            bucketMinutes = bucketMinutes,
                            nowMs = nowMs,
                            isIntradaySession = isIntradaySession
                        )
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        safeLogE("Exception parsing Upstox V3 candles (${e::class.java.simpleName}): ${e.message}")
                        SingleHttpOutcome(
                            httpSuccess = false,
                            candles = emptyList(),
                            errorMessage = "${e::class.java.simpleName}: ${e.message ?: "Network error"}"
                        )
                    }
                    if (cont.isActive) {
                        cont.resume(outcome)
                    }
                }
            }
        })
    }

    private fun executeHttpGet(
        token: String,
        url: String,
        instrumentKey: String,
        bucketMinutes: Int,
        nowMs: Long,
        isIntradaySession: Boolean
    ): SingleHttpOutcome {
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $token")
            .header("Accept", "application/json")
            .build()

        return try {
            okHttpClient.newCall(request).execute().use { response ->
                parseHttpResponse(
                    response = response,
                    instrumentKey = instrumentKey,
                    bucketMinutes = bucketMinutes,
                    nowMs = nowMs,
                    isIntradaySession = isIntradaySession
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            safeLogE("Exception fetching Upstox V3 candles (${e::class.java.simpleName}): ${e.message}")
            SingleHttpOutcome(
                httpSuccess = false,
                candles = emptyList(),
                errorMessage = "${e::class.java.simpleName}: ${e.message ?: "Network error"}"
            )
        }
    }

    private fun parseHttpResponse(
        response: Response,
        instrumentKey: String,
        bucketMinutes: Int,
        nowMs: Long,
        isIntradaySession: Boolean
    ): SingleHttpOutcome {
        val code = response.code
        if (code == 401 || code == 403) {
            safeLogE("Upstox V3 Historical API unauthorized (HTTP $code). Check Analytics Token.")
            return SingleHttpOutcome(
                httpSuccess = false,
                candles = emptyList(),
                authFailed = true,
                errorMessage = "HTTP $code Unauthorized"
            )
        }
        if (code == 429) {
            safeLogW("Upstox V3 Historical API rate limited (HTTP 429).")
            return SingleHttpOutcome(
                httpSuccess = false,
                candles = emptyList(),
                rateLimited = true,
                errorMessage = "HTTP 429 Rate limited"
            )
        }
        if (!response.isSuccessful) {
            safeLogE("Failed to fetch Upstox V3 candles: HTTP $code")
            return SingleHttpOutcome(
                httpSuccess = false,
                candles = emptyList(),
                errorMessage = "HTTP $code error"
            )
        }
        val bodyStr = response.body?.string().orEmpty()
        val parsed = parseHistoricalResponse(
            jsonStr = bodyStr,
            instrumentKey = instrumentKey,
            timeframeMinutes = bucketMinutes,
            nowMs = nowMs,
            markTrailingOpenIntradayBar = isIntradaySession
        )
        return SingleHttpOutcome(
            httpSuccess = true,
            candles = parsed
        )
    }

    internal fun parseHistoricalResponse(
        jsonStr: String,
        instrumentKey: String,
        timeframeMinutes: Int,
        nowMs: Long = Long.MAX_VALUE,
        markTrailingOpenIntradayBar: Boolean = false
    ): List<AggregatedUpstoxCandle> {
        if (jsonStr.isBlank()) return emptyList()
        val candles = mutableListOf<AggregatedUpstoxCandle>()
        val istTz = TimeZone.getTimeZone("Asia/Kolkata")
        val isoFmt = newIstDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX")
        val isoNoTzFmt = newIstDateFormat("yyyy-MM-dd'T'HH:mm:ss")
        val altFmt = newIstDateFormat("yyyy-MM-dd HH:mm:ss")
        val dateOnlyFmt = newIstDateFormat("yyyy-MM-dd")

        try {
            val buffer = Buffer().writeUtf8(jsonStr)
            JsonReader.of(buffer).use { reader ->
                var apiStatus = ""
                val rawCandles = mutableListOf<AggregatedUpstoxCandle>()
                val seenStarts = HashSet<Long>()

                if (reader.peek() != JsonReader.Token.BEGIN_OBJECT) return emptyList()
                reader.beginObject()
                while (reader.hasNext()) {
                    when (reader.nextName()) {
                        "status" -> {
                            apiStatus = if (reader.peek() == JsonReader.Token.STRING) {
                                reader.nextString().lowercase(Locale.US)
                            } else {
                                reader.skipValue(); ""
                            }
                        }
                        "data" -> {
                            if (reader.peek() == JsonReader.Token.BEGIN_OBJECT) {
                                reader.beginObject()
                                while (reader.hasNext()) {
                                    if (reader.nextName() == "candles" && reader.peek() == JsonReader.Token.BEGIN_ARRAY) {
                                        reader.beginArray()
                                        while (reader.hasNext()) {
                                            if (reader.peek() != JsonReader.Token.BEGIN_ARRAY) {
                                                reader.skipValue()
                                                continue
                                            }
                                            val c = readCandleArray(
                                                reader = reader,
                                                instrumentKey = instrumentKey,
                                                timeframeMinutes = timeframeMinutes,
                                                isoFmt = isoFmt,
                                                isoNoTzFmt = isoNoTzFmt,
                                                altFmt = altFmt,
                                                dateOnlyFmt = dateOnlyFmt,
                                                nowMs = nowMs,
                                                markTrailingOpenIntradayBar = markTrailingOpenIntradayBar
                                            )
                                            if (c != null && seenStarts.add(c.bucketStartEpochMs)) {
                                                rawCandles.add(c)
                                            }
                                        }
                                        reader.endArray()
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

                if (apiStatus.isNotBlank() && apiStatus != "success") {
                    safeLogW("Upstox historical API returned non-success status: $apiStatus")
                    return emptyList()
                }
                candles.addAll(rawCandles)
            }
        } catch (e: Exception) {
            safeLogE("Failed to parse Upstox V3 historical JSON (${e::class.java.simpleName}): ${e.message}")
            return emptyList()
        }

        return candles.sortedBy { it.bucketStartEpochMs }
    }

    private fun readCandleArray(
        reader: JsonReader,
        instrumentKey: String,
        timeframeMinutes: Int,
        isoFmt: SimpleDateFormat,
        isoNoTzFmt: SimpleDateFormat,
        altFmt: SimpleDateFormat,
        dateOnlyFmt: SimpleDateFormat,
        nowMs: Long,
        markTrailingOpenIntradayBar: Boolean
    ): AggregatedUpstoxCandle? {
        var timeStr = ""
        var open = Double.NaN
        var high = Double.NaN
        var low = Double.NaN
        var close = Double.NaN
        var volume = 0L
        var index = 0

        reader.beginArray()
        while (reader.hasNext()) {
            when (index) {
                0 -> timeStr = if (reader.peek() == JsonReader.Token.STRING) reader.nextString() else { reader.skipValue(); "" }
                1 -> open = readJsonDouble(reader)
                2 -> high = readJsonDouble(reader)
                3 -> low = readJsonDouble(reader)
                4 -> close = readJsonDouble(reader)
                5 -> volume = readJsonLong(reader)
                else -> reader.skipValue()
            }
            index++
        }
        reader.endArray()

        if (index < 5 || timeStr.isBlank()) return null
        return createValidCandle(
            instrumentKey = instrumentKey,
            timeframeMinutes = timeframeMinutes,
            timeStr = timeStr,
            open = open,
            high = high,
            low = low,
            close = close,
            volume = volume,
            isoFmt = isoFmt,
            isoNoTzFmt = isoNoTzFmt,
            altFmt = altFmt,
            dateOnlyFmt = dateOnlyFmt,
            nowMs = nowMs,
            markTrailingOpenIntradayBar = markTrailingOpenIntradayBar
        )
    }

    private fun readJsonDouble(reader: JsonReader): Double {
        return when (reader.peek()) {
            JsonReader.Token.NUMBER -> reader.nextDouble()
            JsonReader.Token.STRING -> reader.nextString().toDoubleOrNull() ?: Double.NaN
            else -> {
                reader.skipValue()
                Double.NaN
            }
        }
    }

    private fun readJsonLong(reader: JsonReader): Long {
        return when (reader.peek()) {
            JsonReader.Token.NUMBER -> reader.nextDouble().toLong().coerceAtLeast(0L)
            JsonReader.Token.STRING -> reader.nextString().toDoubleOrNull()?.toLong()?.coerceAtLeast(0L) ?: 0L
            else -> {
                reader.skipValue()
                0L
            }
        }
    }

    private fun createValidCandle(
        instrumentKey: String,
        timeframeMinutes: Int,
        timeStr: String,
        open: Double,
        high: Double,
        low: Double,
        close: Double,
        volume: Long,
        isoFmt: SimpleDateFormat,
        isoNoTzFmt: SimpleDateFormat,
        altFmt: SimpleDateFormat,
        dateOnlyFmt: SimpleDateFormat,
        nowMs: Long,
        markTrailingOpenIntradayBar: Boolean
    ): AggregatedUpstoxCandle? {
        val epochMs = parseTimestamp(timeStr, isoFmt, isoNoTzFmt, altFmt, dateOnlyFmt)
        if (epochMs <= 0L) return null
        if (!open.isFinite() || open <= 0.0) return null
        if (!high.isFinite() || high <= 0.0) return null
        if (!low.isFinite() || low <= 0.0) return null
        if (!close.isFinite() || close <= 0.0) return null
        if (high < low || open > high || open < low || close > high || close < low) {
            return null
        }

        val intervalMs = timeframeMinutes * 60_000L
        // For sub-hour intraday intervals (<60m), align strictly to IST bucket boundaries.
        // For >= 60m (1h/4h/1D/1W/1M), preserve exact exchange bucket start timestamp (e.g. 09:15 IST).
        val bucketStart = if (timeframeMinutes < 60) {
            UpstoxCandleAggregator.alignToIstBucketStartMs(epochMs, timeframeMinutes)
        } else {
            (epochMs / 1000L) * 1000L
        }
        val bucketEnd = bucketStart + intervalMs
        val isOpenForming = markTrailingOpenIntradayBar && timeframeMinutes < 1440 && nowMs < bucketEnd

        return AggregatedUpstoxCandle(
            instrumentKey = instrumentKey,
            timeframeMinutes = timeframeMinutes,
            bucketStartEpochMs = bucketStart,
            bucketEndEpochMs = bucketEnd,
            open = open,
            high = high,
            low = low,
            close = close,
            lastTickTimestampEpochMs = if (isOpenForming) nowMs else bucketEnd,
            tickCount = 1,
            volume = if (volume > 0L) volume else null,
            isVolumeAvailable = volume > 0L,
            isClosed = !isOpenForming,
            isIncomplete = false,
            origin = CandleOrigin.OFFICIAL_EXCHANGE_OHLC
        )
    }

    private fun parseTimestamp(
        str: String,
        isoFmt: SimpleDateFormat,
        isoNoTzFmt: SimpleDateFormat,
        altFmt: SimpleDateFormat,
        dateOnlyFmt: SimpleDateFormat
    ): Long {
        val cleaned = str.trim()
        listOf(isoFmt, isoNoTzFmt, altFmt, dateOnlyFmt).forEach { fmt ->
            try {
                val d = fmt.parse(cleaned)
                if (d != null) return d.time
            } catch (_: Exception) {}
        }
        return cleaned.toLongOrNull() ?: 0L
    }

    private fun safeLogW(msg: String) {
        try { Log.w(TAG, msg) } catch (_: Throwable) {}
    }

    private fun safeLogE(msg: String) {
        try { Log.e(TAG, msg) } catch (_: Throwable) {}
    }

    companion object {
        private const val TAG = "UpstoxHistoricalClient"
        private const val MAX_CACHE_ENTRIES = 64
        const val INTRADAY_CACHE_TTL_MS = 45_000L
        const val SWING_CACHE_TTL_MS = 600_000L

        private val IST_TZ: TimeZone = TimeZone.getTimeZone("Asia/Kolkata")

        private fun newIstDateFormat(pattern: String): SimpleDateFormat =
            SimpleDateFormat(pattern, Locale.US).apply { timeZone = IST_TZ }

        fun timeframeSpec(timeframe: ChartTimeframe): UpstoxTimeframeQuerySpec = when (timeframe) {
            ChartTimeframe.M1 -> UpstoxTimeframeQuerySpec("minutes", 1, 1, lookbackDays = 5, maxChunkDays = 5, includeIntradayEndpoint = true, supportsLowerTfFallback = false)
            ChartTimeframe.M3 -> UpstoxTimeframeQuerySpec("minutes", 3, 3, lookbackDays = 10, maxChunkDays = 15, includeIntradayEndpoint = true, supportsLowerTfFallback = true)
            ChartTimeframe.M5 -> UpstoxTimeframeQuerySpec("minutes", 5, 5, lookbackDays = 14, maxChunkDays = 20, includeIntradayEndpoint = true, supportsLowerTfFallback = true)
            ChartTimeframe.M10 -> UpstoxTimeframeQuerySpec("minutes", 10, 10, lookbackDays = 21, maxChunkDays = 25, includeIntradayEndpoint = true, supportsLowerTfFallback = true)
            ChartTimeframe.M15 -> UpstoxTimeframeQuerySpec("minutes", 15, 15, lookbackDays = 30, maxChunkDays = 30, includeIntradayEndpoint = true, supportsLowerTfFallback = true)
            ChartTimeframe.M30 -> UpstoxTimeframeQuerySpec("minutes", 30, 30, lookbackDays = 45, maxChunkDays = 30, includeIntradayEndpoint = true, supportsLowerTfFallback = true)
            ChartTimeframe.H1 -> UpstoxTimeframeQuerySpec("hours", 1, 60, lookbackDays = 90, maxChunkDays = 45, includeIntradayEndpoint = true, supportsLowerTfFallback = false)
            ChartTimeframe.H4 -> UpstoxTimeframeQuerySpec("hours", 4, 240, lookbackDays = 180, maxChunkDays = 90, includeIntradayEndpoint = true, supportsLowerTfFallback = false)
            ChartTimeframe.D1 -> UpstoxTimeframeQuerySpec("days", 1, 1440, lookbackDays = 365, maxChunkDays = 365, includeIntradayEndpoint = true, supportsLowerTfFallback = false)
            ChartTimeframe.W1 -> UpstoxTimeframeQuerySpec("weeks", 1, 10080, lookbackDays = 365 * 3, maxChunkDays = 365 * 3, includeIntradayEndpoint = false, supportsLowerTfFallback = false)
            ChartTimeframe.MO1 -> UpstoxTimeframeQuerySpec("months", 1, 43200, lookbackDays = 365 * 6, maxChunkDays = 365 * 6, includeIntradayEndpoint = false, supportsLowerTfFallback = false)
        }

        fun buildHistoricalUrl(
            instrumentKey: String,
            unit: String,
            interval: Int,
            toDate: String,
            fromDate: String
        ): String {
            val encodedKey = encodeInstrumentKey(instrumentKey)
            return "https://api.upstox.com/v3/historical-candle/$encodedKey/$unit/$interval/$toDate/$fromDate"
        }

        fun buildIntradayUrl(
            instrumentKey: String,
            unit: String,
            interval: Int
        ): String {
            val encodedKey = encodeInstrumentKey(instrumentKey)
            return "https://api.upstox.com/v3/historical-candle/intraday/$encodedKey/$unit/$interval"
        }

        fun encodeInstrumentKey(instrumentKey: String): String {
            return try {
                URLEncoder.encode(instrumentKey, "UTF-8").replace("+", "%20")
            } catch (_: Exception) {
                instrumentKey.replace(" ", "%20").replace("|", "%7C")
            }
        }

        fun shiftDateDays(baseDateStr: String, deltaDays: Int): String {
            val fmt = newIstDateFormat("yyyy-MM-dd")
            val cal = Calendar.getInstance(IST_TZ)
            val parsed = try { fmt.parse(baseDateStr) } catch (_: Exception) { null }
            if (parsed != null) cal.time = parsed
            cal.add(Calendar.DAY_OF_YEAR, deltaDays)
            return fmt.format(cal.time)
        }

        fun buildDateChunks(
            fromDate: String,
            toDate: String,
            maxChunkDays: Int
        ): List<UpstoxDateChunk> {
            if (maxChunkDays <= 0) return listOf(UpstoxDateChunk(fromDate, toDate))
            val fmt = newIstDateFormat("yyyy-MM-dd")
            val fromParsed = try { fmt.parse(fromDate) } catch (_: Exception) { null } ?: return listOf(UpstoxDateChunk(fromDate, toDate))
            val toParsed = try { fmt.parse(toDate) } catch (_: Exception) { null } ?: return listOf(UpstoxDateChunk(fromDate, toDate))
            if (fromParsed.after(toParsed)) return emptyList()

            val chunks = mutableListOf<UpstoxDateChunk>()
            val cursor = Calendar.getInstance(IST_TZ).apply { time = fromParsed }
            val endCal = Calendar.getInstance(IST_TZ).apply { time = toParsed }
            while (!cursor.after(endCal)) {
                val chunkStart = fmt.format(cursor.time)
                val chunkEndCal = (cursor.clone() as Calendar).apply {
                    add(Calendar.DAY_OF_YEAR, maxChunkDays - 1)
                }
                if (chunkEndCal.after(endCal)) {
                    chunkEndCal.time = endCal.time
                }
                val chunkEnd = fmt.format(chunkEndCal.time)
                chunks.add(UpstoxDateChunk(chunkStart, chunkEnd))
                cursor.time = chunkEndCal.time
                cursor.add(Calendar.DAY_OF_YEAR, 1)
            }
            return chunks
        }

        /**
         * Aggregates validated lower-timeframe (e.g., 1m) OHLCV candles cleanly into IST [targetMinutes] buckets.
         * Never fills missing gap intervals with dummy candles. Marks incomplete if fewer than expected bars or still forming.
         */
        fun aggregateLowerTimeframeToIstInterval(
            instrumentKey: String,
            sourceCandles: List<AggregatedUpstoxCandle>,
            targetMinutes: Int,
            nowMs: Long
        ): List<AggregatedUpstoxCandle> {
            if (sourceCandles.isEmpty() || targetMinutes <= 1) return sourceCandles
            val deduped = sourceCandles
                .filter { it.instrumentKey == instrumentKey }
                .associateBy { it.bucketStartEpochMs }
                .values
                .sortedBy { it.bucketStartEpochMs }

            val targetIntervalMs = targetMinutes * 60_000L
            val grouped = LinkedHashMap<Long, MutableList<AggregatedUpstoxCandle>>()
            for (c in deduped) {
                val targetStart = UpstoxCandleAggregator.alignToIstBucketStartMs(c.bucketStartEpochMs, targetMinutes)
                grouped.getOrPut(targetStart) { mutableListOf() }.add(c)
            }

            return grouped.entries.map { (bucketStart, group) ->
                val sorted = group.sortedBy { it.bucketStartEpochMs }
                val bucketEnd = bucketStart + targetIntervalMs
                val volAvailable = sorted.any { it.isVolumeAvailable }
                val volSum = if (volAvailable) sorted.sumOf { it.volume ?: 0L } else null
                val isClosed = bucketEnd <= nowMs
                val isPartial = sorted.size < targetMinutes
                AggregatedUpstoxCandle(
                    instrumentKey = instrumentKey,
                    timeframeMinutes = targetMinutes,
                    bucketStartEpochMs = bucketStart,
                    bucketEndEpochMs = bucketEnd,
                    open = sorted.first().open,
                    high = sorted.maxOf { it.high },
                    low = sorted.minOf { it.low },
                    close = sorted.last().close,
                    lastTickTimestampEpochMs = sorted.maxOf { it.lastTickTimestampEpochMs },
                    tickCount = sorted.sumOf { it.tickCount },
                    volume = volSum,
                    isVolumeAvailable = volAvailable,
                    isClosed = isClosed,
                    isIncomplete = isPartial && isClosed,
                    incompleteReason = if (isPartial && isClosed) "Partial 1m sub-candle coverage (${sorted.size}/$targetMinutes)" else null,
                    origin = CandleOrigin.OFFICIAL_EXCHANGE_OHLC
                )
            }.sortedBy { it.bucketStartEpochMs }
        }

        fun countMissingSameDayIntervals(
            candles: List<AggregatedUpstoxCandle>,
            timeframeMinutes: Int
        ): Int {
            if (candles.size < 2 || timeframeMinutes <= 0) return 0
            val fmt = newIstDateFormat("yyyy-MM-dd")
            val stepMs = timeframeMinutes * 60_000L
            var missing = 0
            for (i in 1 until candles.size) {
                val prev = candles[i - 1]
                val curr = candles[i]
                if (fmt.format(Date(prev.bucketStartEpochMs)) == fmt.format(Date(curr.bucketStartEpochMs))) {
                    val diff = curr.bucketStartEpochMs - prev.bucketStartEpochMs
                    if (diff > stepMs) {
                        missing += ((diff / stepMs) - 1L).toInt().coerceAtLeast(0)
                    }
                }
            }
            return missing
        }
    }
}
