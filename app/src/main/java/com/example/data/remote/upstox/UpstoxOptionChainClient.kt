package com.example.data.remote.upstox

import android.util.Log
import com.example.domain.engine.AdvancedOptionsIntelligenceEngine
import com.example.domain.engine.MarketSessionEngine
import com.example.domain.model.DataStatus
import com.example.domain.model.DerivativesChainSnapshot
import com.example.domain.model.OptionBuildupType
import com.example.domain.model.OptionChainStrikeRow
import com.example.domain.model.OptionGreeks
import com.example.domain.model.UnusualOiAlert
import com.squareup.moshi.JsonReader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.Buffer
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

enum class UpstoxOptionApiStatus(val label: String) {
    SUCCESS("SUCCESS"),
    EMPTY("EMPTY"),
    UNCONFIGURED("TOKEN_MISSING"),
    UNAUTHORIZED("UNAUTHORIZED"),
    RATE_LIMITED("RATE_LIMITED"),
    HTTP_ERROR("HTTP_ERROR"),
    NETWORK_ERROR("NETWORK_ERROR")
}

data class UpstoxOptionContractMetadata(
    val instrumentKey: String,
    val exchange: String,
    val tradingSymbol: String,
    val underlyingKey: String,
    val expiry: String,
    val strikePrice: Double,
    val instrumentType: String, // "CE" or "PE"
    val lotSize: Int,
    val tickSize: Double
)

data class UpstoxOptionContractsResult(
    val instrumentKey: String,
    val apiStatus: UpstoxOptionApiStatus,
    val contracts: List<UpstoxOptionContractMetadata>,
    val availableExpiries: List<String>,
    val lotSize: Int?,
    val fetchedAtMs: Long,
    val authFailed: Boolean = false,
    val rateLimited: Boolean = false,
    val errorMessage: String? = null
)

data class UpstoxOptionLegData(
    val instrumentKey: String,
    val ltp: Double?,
    val closePrice: Double?,
    val priceChange: Double?,
    val volume: Long?,
    val oi: Long?,
    val prevOi: Long?,
    val changeInOi: Long?,
    val bidPrice: Double?,
    val bidQty: Long?,
    val askPrice: Double?,
    val askQty: Long?,
    val delta: Double?,
    val gamma: Double?,
    val theta: Double?,
    val vega: Double?,
    val iv: Double?,
    val pop: Double?
)

data class UpstoxOptionStrikeEntry(
    val strikePrice: Double,
    val expiry: String,
    val underlyingKey: String,
    val underlyingSpotPrice: Double?,
    val pcr: Double?,
    val callOption: UpstoxOptionLegData?,
    val putOption: UpstoxOptionLegData?
)

data class UpstoxOptionChainResult(
    val instrumentKey: String,
    val expiryDate: String,
    val availableExpiries: List<String>,
    val lotSize: Int?,
    val apiStatus: UpstoxOptionApiStatus,
    val contractApiStatus: UpstoxOptionApiStatus = UpstoxOptionApiStatus.SUCCESS,
    val strikes: List<UpstoxOptionStrikeEntry>,
    val underlyingSpotPrice: Double?,
    val apiReportedPcr: Double?,
    val fetchedAtMs: Long,
    val fromCache: Boolean = false,
    val authFailed: Boolean = false,
    val rateLimited: Boolean = false,
    val errorMessage: String? = null
)

/**
 * Official Upstox V2 Option Contract & Option Chain REST Client.
 *
 * Official Upstox API endpoints:
 * - Option Contracts: GET https://api.upstox.com/v2/option/contract?instrument_key={key}[&expiry_date={yyyy-MM-dd}]
 * - Put/Call Option Chain: GET https://api.upstox.com/v2/option/chain?instrument_key={key}&expiry_date={yyyy-MM-dd}
 *
 * Guarantees:
 * - Pure-JVM Moshi JsonReader streaming parsing (no org.json dependency).
 * - Preserves missing/null prev_oi strictly as null changeInOi (never conflates unavailable with 0).
 * - Preserves exchange-provided Greeks (delta, gamma, theta, vega, iv) without inventing unavailable fields.
 * - Handles 401/403 immediate stop, 429 bounded exponential backoff, short TTL cache, and in-flight dedup.
 * - Never logs or exposes the Analytics Token.
 */
class UpstoxOptionChainClient(
    private val tokenStorage: UpstoxTokenStorage,
    private val okHttpClient: OkHttpClient = OkHttpClient(),
    private val nowProviderMs: () -> Long = { System.currentTimeMillis() },
    private val backoffDelayFn: suspend (Long) -> Unit = { ms -> delay(ms) }
) {

    private data class CachedContractsEntry(
        val cachedAtMs: Long,
        val result: UpstoxOptionContractsResult
    )

    private data class CachedChainEntry(
        val cachedAtMs: Long,
        val result: UpstoxOptionChainResult
    )

    private val cacheLock = Any()
    private var cacheGeneration: Long = 0L
    private val contractsCache = HashMap<String, CachedContractsEntry>()
    private val chainCache = object : LinkedHashMap<String, CachedChainEntry>(MAX_CHAIN_CACHE_ENTRIES, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CachedChainEntry>?): Boolean {
            return size > MAX_CHAIN_CACHE_ENTRIES
        }
    }
    private val inFlightChainRequests = ConcurrentHashMap<String, CompletableDeferred<UpstoxOptionChainResult>>()

    fun clearCache() {
        synchronized(cacheLock) {
            cacheGeneration++
            contractsCache.clear()
            chainCache.clear()
        }
        inFlightChainRequests.clear()
    }

    suspend fun fetchOptionContracts(
        instrumentKey: String,
        expiryDate: String? = null,
        forceRefresh: Boolean = false
    ): UpstoxOptionContractsResult = withContext(Dispatchers.IO) {
        val capturedGeneration = synchronized(cacheLock) { cacheGeneration }
        val token = tokenStorage.getAnalyticsToken()
        val nowMs = nowProviderMs()
        if (token.isNullOrBlank()) {
            return@withContext UpstoxOptionContractsResult(
                instrumentKey = instrumentKey,
                apiStatus = UpstoxOptionApiStatus.UNCONFIGURED,
                contracts = emptyList(),
                availableExpiries = emptyList(),
                lotSize = null,
                fetchedAtMs = nowMs,
                errorMessage = "Upstox Analytics Token is not configured."
            )
        }

        val cacheKey = "$instrumentKey|${expiryDate.orEmpty()}"
        if (!forceRefresh) {
            synchronized(cacheLock) {
                contractsCache[cacheKey]?.let { entry ->
                    if (nowMs - entry.cachedAtMs <= CONTRACTS_CACHE_TTL_MS) {
                        return@withContext entry.result
                    }
                }
            }
        }

        val encodedKey = URLEncoder.encode(instrumentKey, "UTF-8")
        val url = buildString {
            append(BASE_URL)
            append("/option/contract?instrument_key=")
            append(encodedKey)
            if (!expiryDate.isNullOrBlank()) {
                append("&expiry_date=")
                append(URLEncoder.encode(expiryDate.trim(), "UTF-8"))
            }
        }

        val exec = executeGetWithRetry(url, token)
        if (exec.status != UpstoxOptionApiStatus.SUCCESS || exec.bodyBytes == null) {
            return@withContext UpstoxOptionContractsResult(
                instrumentKey = instrumentKey,
                apiStatus = exec.status,
                contracts = emptyList(),
                availableExpiries = emptyList(),
                lotSize = null,
                fetchedAtMs = nowProviderMs(),
                authFailed = exec.status == UpstoxOptionApiStatus.UNAUTHORIZED,
                rateLimited = exec.status == UpstoxOptionApiStatus.RATE_LIMITED,
                errorMessage = exec.errorMessage
            )
        }

        val contracts = parseContractsPayload(exec.bodyBytes)
        val todayIst = istDateFormat().format(Date(nowMs))
        val expiryCutoffIst = istExpiryCutoffDate(nowMs)
        val allExpiries = contracts.map { it.expiry }.filter { it.isNotBlank() }.distinct().sorted()
        // MA-04: Never fall back to expired contracts when no active/upcoming expiry exists.
        // At/after 15:30 IST market close, roll over to the next unexpired expiry date.
        val upcomingExpiries = allExpiries.filter { it >= expiryCutoffIst }
        val lotSize = contracts.firstOrNull { it.lotSize > 0 }?.lotSize

        val result = UpstoxOptionContractsResult(
            instrumentKey = instrumentKey,
            apiStatus = if (contracts.isEmpty() || upcomingExpiries.isEmpty()) UpstoxOptionApiStatus.EMPTY else UpstoxOptionApiStatus.SUCCESS,
            contracts = contracts,
            availableExpiries = upcomingExpiries,
            lotSize = lotSize,
            fetchedAtMs = nowProviderMs(),
            errorMessage = when {
                contracts.isEmpty() -> "HTTP 200 empty option contracts list returned for $instrumentKey."
                upcomingExpiries.isEmpty() -> "Empty unexpired expiry list for $instrumentKey (raw expiries: ${allExpiries.size}, today IST: $todayIst)."
                else -> null
            }
        )

        if (contracts.isNotEmpty() && upcomingExpiries.isNotEmpty()) {
            synchronized(cacheLock) {
                if (cacheGeneration == capturedGeneration && !tokenStorage.getAnalyticsToken().isNullOrBlank()) {
                    contractsCache[cacheKey] = CachedContractsEntry(result.fetchedAtMs, result)
                }
            }
        }
        result
    }

    suspend fun fetchOptionChain(
        instrumentKey: String,
        expiryDate: String? = null,
        forceRefresh: Boolean = false
    ): UpstoxOptionChainResult = withContext(Dispatchers.IO) {
        val capturedGeneration = synchronized(cacheLock) { cacheGeneration }
        val token = tokenStorage.getAnalyticsToken()
        val nowMs = nowProviderMs()
        if (token.isNullOrBlank()) {
            return@withContext UpstoxOptionChainResult(
                instrumentKey = instrumentKey,
                expiryDate = expiryDate.orEmpty(),
                availableExpiries = emptyList(),
                lotSize = null,
                apiStatus = UpstoxOptionApiStatus.UNCONFIGURED,
                contractApiStatus = UpstoxOptionApiStatus.UNCONFIGURED,
                strikes = emptyList(),
                underlyingSpotPrice = null,
                apiReportedPcr = null,
                fetchedAtMs = nowMs,
                errorMessage = "Upstox Analytics Token is not configured."
            )
        }

        val contractsRes = fetchOptionContracts(instrumentKey = instrumentKey, forceRefresh = forceRefresh)
        if (contractsRes.authFailed) {
            return@withContext UpstoxOptionChainResult(
                instrumentKey = instrumentKey,
                expiryDate = expiryDate.orEmpty(),
                availableExpiries = emptyList(),
                lotSize = null,
                apiStatus = UpstoxOptionApiStatus.UNAUTHORIZED,
                contractApiStatus = contractsRes.apiStatus,
                strikes = emptyList(),
                underlyingSpotPrice = null,
                apiReportedPcr = null,
                fetchedAtMs = nowProviderMs(),
                authFailed = true,
                errorMessage = contractsRes.errorMessage
            )
        }

        val expiryCutoffIst = istExpiryCutoffDate(nowMs)
        // MA-04: Only accept a caller-specified expiry if it is unexpired AND verified in availableExpiries.
        val resolvedExpiry = expiryDate?.trim()?.takeIf {
            it.isNotBlank() && it >= expiryCutoffIst && it in contractsRes.availableExpiries
        } ?: contractsRes.availableExpiries.firstOrNull().orEmpty()

        if (resolvedExpiry.isBlank()) {
            return@withContext UpstoxOptionChainResult(
                instrumentKey = instrumentKey,
                expiryDate = "",
                availableExpiries = emptyList(),
                lotSize = contractsRes.lotSize,
                apiStatus = if (contractsRes.apiStatus == UpstoxOptionApiStatus.SUCCESS) {
                    UpstoxOptionApiStatus.EMPTY
                } else {
                    contractsRes.apiStatus
                },
                contractApiStatus = contractsRes.apiStatus,
                strikes = emptyList(),
                underlyingSpotPrice = null,
                apiReportedPcr = null,
                fetchedAtMs = nowProviderMs(),
                rateLimited = contractsRes.rateLimited,
                errorMessage = contractsRes.errorMessage ?: "No valid option expiry available for $instrumentKey."
            )
        }

        val chainCacheKey = "$instrumentKey|$resolvedExpiry"
        val marketOpen = MarketSessionEngine.evaluateSession(nowMs).isIndianExchangeOpen
        val ttlMs = if (marketOpen) OPEN_CHAIN_CACHE_TTL_MS else CLOSED_CHAIN_CACHE_TTL_MS

        if (!forceRefresh) {
            synchronized(cacheLock) {
                chainCache[chainCacheKey]?.let { entry ->
                    if (nowMs - entry.cachedAtMs <= ttlMs) {
                        return@withContext entry.result.copy(
                            fromCache = true,
                            availableExpiries = contractsRes.availableExpiries,
                            lotSize = contractsRes.lotSize ?: entry.result.lotSize
                        )
                    }
                }
            }
        }

        val ownDeferred = CompletableDeferred<UpstoxOptionChainResult>()
        val existingDeferred = inFlightChainRequests.putIfAbsent(chainCacheKey, ownDeferred)
        if (existingDeferred != null) {
            return@withContext existingDeferred.await()
        }

        try {
            val encodedKey = URLEncoder.encode(instrumentKey, "UTF-8")
            val encodedExpiry = URLEncoder.encode(resolvedExpiry, "UTF-8")
            val url = "$BASE_URL/option/chain?instrument_key=$encodedKey&expiry_date=$encodedExpiry"

            val exec = executeGetWithRetry(url, token)
            val completedAt = nowProviderMs()
            val finalResult = if (exec.status != UpstoxOptionApiStatus.SUCCESS || exec.bodyBytes == null) {
                UpstoxOptionChainResult(
                    instrumentKey = instrumentKey,
                    expiryDate = resolvedExpiry,
                    availableExpiries = contractsRes.availableExpiries,
                    lotSize = contractsRes.lotSize,
                    apiStatus = exec.status,
                    contractApiStatus = contractsRes.apiStatus,
                    strikes = emptyList(),
                    underlyingSpotPrice = null,
                    apiReportedPcr = null,
                    fetchedAtMs = completedAt,
                    authFailed = exec.status == UpstoxOptionApiStatus.UNAUTHORIZED,
                    rateLimited = exec.status == UpstoxOptionApiStatus.RATE_LIMITED,
                    errorMessage = exec.errorMessage
                )
            } else {
                val parsedStrikes = parseChainPayload(exec.bodyBytes).sortedBy { it.strikePrice }
                val spot = parsedStrikes.firstNotNullOfOrNull { it.underlyingSpotPrice }
                val status = if (parsedStrikes.isEmpty()) UpstoxOptionApiStatus.EMPTY else UpstoxOptionApiStatus.SUCCESS

                UpstoxOptionChainResult(
                    instrumentKey = instrumentKey,
                    expiryDate = resolvedExpiry,
                    availableExpiries = contractsRes.availableExpiries,
                    lotSize = contractsRes.lotSize,
                    apiStatus = status,
                    contractApiStatus = contractsRes.apiStatus,
                    strikes = parsedStrikes,
                    underlyingSpotPrice = spot,
                    // Upstox option chain JSON reports "pcr" per strike entry, not chain-wide;
                    // chain-wide PCR must always be calculated from total valid Put OI / total valid Call OI.
                    apiReportedPcr = null,
                    fetchedAtMs = completedAt,
                    errorMessage = if (parsedStrikes.isEmpty()) "Upstox option chain returned 0 strikes for $instrumentKey ($resolvedExpiry)." else null
                )
            }

            if (finalResult.apiStatus == UpstoxOptionApiStatus.SUCCESS && finalResult.strikes.isNotEmpty()) {
                synchronized(cacheLock) {
                    if (cacheGeneration == capturedGeneration && !tokenStorage.getAnalyticsToken().isNullOrBlank()) {
                        chainCache[chainCacheKey] = CachedChainEntry(completedAt, finalResult)
                    }
                }
            }
            ownDeferred.complete(finalResult)
            finalResult
        } catch (t: Throwable) {
            ownDeferred.completeExceptionally(t)
            throw t
        } finally {
            inFlightChainRequests.remove(chainCacheKey, ownDeferred)
        }
    }

    private data class HttpExecResult(
        val status: UpstoxOptionApiStatus,
        val bodyBytes: ByteArray? = null,
        val errorMessage: String? = null
    )

    private suspend fun executeGetWithRetry(url: String, token: String): HttpExecResult {
        var attempt = 0
        while (attempt <= MAX_RATE_LIMIT_RETRIES) {
            try {
                val request = Request.Builder()
                    .url(url)
                    .get()
                    .addHeader("Accept", "application/json")
                    .addHeader("Authorization", "Bearer $token")
                    .build()

                okHttpClient.newCall(request).execute().use { response ->
                    val code = response.code
                    if (code == 401) {
                        return HttpExecResult(
                            status = UpstoxOptionApiStatus.UNAUTHORIZED,
                            errorMessage = "HTTP 401: Upstox token expired or invalid — re-authenticate in Account & Security."
                        )
                    }
                    if (code == 403) {
                        return HttpExecResult(
                            status = UpstoxOptionApiStatus.UNAUTHORIZED,
                            errorMessage = "HTTP 403: Upstox scope missing or access forbidden — verify Analytics Token permissions."
                        )
                    }
                    if (code == 429) {
                        if (attempt < MAX_RATE_LIMIT_RETRIES) {
                            val waitMs = 1_000L * (1 shl attempt)
                            backoffDelayFn(waitMs)
                            attempt++
                            return@use
                        }
                        return HttpExecResult(
                            status = UpstoxOptionApiStatus.RATE_LIMITED,
                            errorMessage = "Upstox option API rate limited (HTTP 429)."
                        )
                    }
                    if (!response.isSuccessful) {
                        return HttpExecResult(
                            status = UpstoxOptionApiStatus.HTTP_ERROR,
                            errorMessage = "Upstox option API returned HTTP $code."
                        )
                    }
                    val bytes = response.body?.bytes()
                    if (bytes == null || bytes.isEmpty()) {
                        return HttpExecResult(
                            status = UpstoxOptionApiStatus.EMPTY,
                            errorMessage = "Empty Upstox option API response."
                        )
                    }
                    return HttpExecResult(
                        status = UpstoxOptionApiStatus.SUCCESS,
                        bodyBytes = bytes
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                safeLogW("Upstox option chain request failed: ${e.message}")
                return HttpExecResult(
                    status = UpstoxOptionApiStatus.NETWORK_ERROR,
                    errorMessage = "Network error fetching Upstox option data: ${e.message}"
                )
            }
        }
        return HttpExecResult(
            status = UpstoxOptionApiStatus.RATE_LIMITED,
            errorMessage = "Upstox option API rate limited after retries."
        )
    }

    internal fun parseContractsPayload(jsonBytes: ByteArray): List<UpstoxOptionContractMetadata> {
        val contracts = mutableListOf<UpstoxOptionContractMetadata>()
        val buffer = Buffer().write(jsonBytes)
        val reader = JsonReader.of(buffer)
        var status: String? = null
        try {
            reader.beginObject()
            while (reader.hasNext()) {
                when (reader.nextName()) {
                    "status" -> status = reader.nextStringOrNull()
                    "data" -> {
                        if (reader.peek() == JsonReader.Token.BEGIN_ARRAY) {
                            reader.beginArray()
                            while (reader.hasNext()) {
                                if (reader.peek() == JsonReader.Token.BEGIN_OBJECT) {
                                    readContractObject(reader)?.let { contracts += it }
                                } else {
                                    reader.skipValue()
                                }
                            }
                            reader.endArray()
                        } else {
                            reader.skipValue()
                        }
                    }
                    else -> reader.skipValue()
                }
            }
            reader.endObject()
        } catch (e: Exception) {
            safeLogW("Upstox option contract JSON parse error: ${e.message}")
            return emptyList()
        }
        if (status != null && !status.equals("success", ignoreCase = true)) {
            return emptyList()
        }
        return contracts
    }

    private fun readContractObject(reader: JsonReader): UpstoxOptionContractMetadata? {
        var instrumentKey = ""
        var exchange = ""
        var tradingSymbol = ""
        var underlyingKey = ""
        var expiry = ""
        var strikePrice = 0.0
        var instrumentType = ""
        var lotSize = 0
        var tickSize = 0.05

        reader.beginObject()
        while (reader.hasNext()) {
            when (reader.nextName()) {
                "instrument_key" -> instrumentKey = reader.nextStringOrNull().orEmpty()
                "exchange" -> exchange = reader.nextStringOrNull().orEmpty()
                "trading_symbol" -> tradingSymbol = reader.nextStringOrNull().orEmpty()
                "underlying_key" -> underlyingKey = reader.nextStringOrNull().orEmpty()
                "expiry" -> expiry = reader.nextStringOrNull().orEmpty()
                "strike_price" -> strikePrice = reader.nextDoubleOrNull() ?: 0.0
                "instrument_type" -> instrumentType = reader.nextStringOrNull().orEmpty()
                "lot_size" -> lotSize = reader.nextLongOrNull()?.toInt() ?: 0
                "tick_size" -> tickSize = reader.nextDoubleOrNull() ?: 0.05
                else -> reader.skipValue()
            }
        }
        reader.endObject()

        if (instrumentKey.isBlank() || expiry.isBlank() || strikePrice <= 0.0) return null
        return UpstoxOptionContractMetadata(
            instrumentKey = instrumentKey,
            exchange = exchange,
            tradingSymbol = tradingSymbol,
            underlyingKey = underlyingKey,
            expiry = expiry,
            strikePrice = strikePrice,
            instrumentType = instrumentType.uppercase(Locale.US),
            lotSize = lotSize,
            tickSize = tickSize
        )
    }

    internal fun parseChainPayload(jsonBytes: ByteArray): List<UpstoxOptionStrikeEntry> {
        val strikes = mutableListOf<UpstoxOptionStrikeEntry>()
        val buffer = Buffer().write(jsonBytes)
        val reader = JsonReader.of(buffer)
        var status: String? = null
        try {
            reader.beginObject()
            while (reader.hasNext()) {
                when (reader.nextName()) {
                    "status" -> status = reader.nextStringOrNull()
                    "data" -> {
                        if (reader.peek() == JsonReader.Token.BEGIN_ARRAY) {
                            reader.beginArray()
                            while (reader.hasNext()) {
                                if (reader.peek() == JsonReader.Token.BEGIN_OBJECT) {
                                    readStrikeObject(reader)?.let { strikes += it }
                                } else {
                                    reader.skipValue()
                                }
                            }
                            reader.endArray()
                        } else {
                            reader.skipValue()
                        }
                    }
                    else -> reader.skipValue()
                }
            }
            reader.endObject()
        } catch (e: Exception) {
            safeLogW("Upstox option chain JSON parse error: ${e.message}")
            return emptyList()
        }
        if (status != null && !status.equals("success", ignoreCase = true)) {
            return emptyList()
        }
        return strikes
    }

    private fun readStrikeObject(reader: JsonReader): UpstoxOptionStrikeEntry? {
        var expiry = ""
        var pcr: Double? = null
        var strikePrice = 0.0
        var underlyingKey = ""
        var underlyingSpotPrice: Double? = null
        var callOption: UpstoxOptionLegData? = null
        var putOption: UpstoxOptionLegData? = null

        reader.beginObject()
        while (reader.hasNext()) {
            when (reader.nextName()) {
                "expiry" -> expiry = reader.nextStringOrNull().orEmpty()
                "pcr" -> pcr = reader.nextDoubleOrNull()?.takeIf { it.isFinite() && it > 0.0 }
                "strike_price" -> strikePrice = reader.nextDoubleOrNull() ?: 0.0
                "underlying_key" -> underlyingKey = reader.nextStringOrNull().orEmpty()
                "underlying_spot_price" -> underlyingSpotPrice = reader.nextDoubleOrNull()?.takeIf { it.isFinite() && it > 0.0 }
                "call_options" -> {
                    if (reader.peek() == JsonReader.Token.BEGIN_OBJECT) {
                        callOption = readOptionLegObject(reader)
                    } else {
                        reader.skipValue()
                    }
                }
                "put_options" -> {
                    if (reader.peek() == JsonReader.Token.BEGIN_OBJECT) {
                        putOption = readOptionLegObject(reader)
                    } else {
                        reader.skipValue()
                    }
                }
                else -> reader.skipValue()
            }
        }
        reader.endObject()

        if (strikePrice <= 0.0) return null
        return UpstoxOptionStrikeEntry(
            strikePrice = strikePrice,
            expiry = expiry,
            underlyingKey = underlyingKey,
            underlyingSpotPrice = underlyingSpotPrice,
            pcr = pcr,
            callOption = callOption,
            putOption = putOption
        )
    }

    private fun readOptionLegObject(reader: JsonReader): UpstoxOptionLegData? {
        var instrumentKey = ""
        var ltp: Double? = null
        var closePrice: Double? = null
        var volume: Long? = null
        var oi: Long? = null
        var prevOi: Long? = null
        var bidPrice: Double? = null
        var bidQty: Long? = null
        var askPrice: Double? = null
        var askQty: Long? = null
        var delta: Double? = null
        var gamma: Double? = null
        var theta: Double? = null
        var vega: Double? = null
        var iv: Double? = null
        var pop: Double? = null

        reader.beginObject()
        while (reader.hasNext()) {
            when (reader.nextName()) {
                "instrument_key" -> instrumentKey = reader.nextStringOrNull().orEmpty()
                "market_data" -> {
                    if (reader.peek() == JsonReader.Token.BEGIN_OBJECT) {
                        reader.beginObject()
                        while (reader.hasNext()) {
                            when (reader.nextName()) {
                                "ltp" -> ltp = reader.nextDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 }
                                "close_price" -> closePrice = reader.nextDoubleOrNull()?.takeIf { it.isFinite() && it > 0.0 }
                                "volume" -> volume = reader.nextLongOrNull()?.takeIf { it >= 0L }
                                "oi" -> oi = reader.nextLongOrNull()?.takeIf { it >= 0L }
                                "prev_oi" -> prevOi = reader.nextLongOrNull()?.takeIf { it >= 0L }
                                "bid_price" -> bidPrice = reader.nextDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 }
                                "bid_qty" -> bidQty = reader.nextLongOrNull()?.takeIf { it >= 0L }
                                "ask_price" -> askPrice = reader.nextDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 }
                                "ask_qty" -> askQty = reader.nextLongOrNull()?.takeIf { it >= 0L }
                                else -> reader.skipValue()
                            }
                        }
                        reader.endObject()
                    } else {
                        reader.skipValue()
                    }
                }
                "option_greeks" -> {
                    if (reader.peek() == JsonReader.Token.BEGIN_OBJECT) {
                        reader.beginObject()
                        while (reader.hasNext()) {
                            when (reader.nextName()) {
                                "delta" -> delta = reader.nextDoubleOrNull()?.takeIf { it.isFinite() }
                                "gamma" -> gamma = reader.nextDoubleOrNull()?.takeIf { it.isFinite() }
                                "theta" -> theta = reader.nextDoubleOrNull()?.takeIf { it.isFinite() }
                                "vega" -> vega = reader.nextDoubleOrNull()?.takeIf { it.isFinite() }
                                "iv" -> iv = reader.nextDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 }
                                "pop" -> pop = reader.nextDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 }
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

        if (instrumentKey.isBlank()) return null
        val priceChange = if (ltp != null && closePrice != null && closePrice > 0.0) {
            ltp - closePrice
        } else null
        // Strict rule: never conflate missing prev_oi with 0. Only compute changeInOi when both oi and prevOi are present.
        val changeInOi = if (oi != null && prevOi != null) {
            oi - prevOi
        } else null

        return UpstoxOptionLegData(
            instrumentKey = instrumentKey,
            ltp = ltp,
            closePrice = closePrice,
            priceChange = priceChange,
            volume = volume,
            oi = oi,
            prevOi = prevOi,
            changeInOi = changeInOi,
            bidPrice = bidPrice,
            bidQty = bidQty,
            askPrice = askPrice,
            askQty = askQty,
            delta = delta,
            gamma = gamma,
            theta = theta,
            vega = vega,
            iv = iv,
            pop = pop
        )
    }

    companion object {
        private const val TAG = "UpstoxOptionChainClient"
        private const val BASE_URL = "https://api.upstox.com/v2"
        private const val MAX_CHAIN_CACHE_ENTRIES = 16
        private const val CONTRACTS_CACHE_TTL_MS = 10L * 60L * 1000L // 10 minutes
        private const val OPEN_CHAIN_CACHE_TTL_MS = 15_000L
        private const val CLOSED_CHAIN_CACHE_TTL_MS = 300_000L
        private const val MAX_RATE_LIMIT_RETRIES = 2

        private fun istDateFormat(): SimpleDateFormat {
            return SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("Asia/Kolkata")
            }
        }

        internal fun istExpiryCutoffDate(nowMs: Long): String {
            val cal = Calendar.getInstance(TimeZone.getTimeZone("Asia/Kolkata")).apply {
                timeInMillis = nowMs
            }
            val minuteOfDay = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
            if (minuteOfDay >= 15 * 60 + 30) {
                cal.add(Calendar.DAY_OF_YEAR, 1)
            }
            return istDateFormat().format(cal.time)
        }

        private fun safeLogW(msg: String) {
            try {
                Log.w(TAG, msg)
            } catch (_: Throwable) {
                // Pure JVM unit test safety
            }
        }
    }
}

private fun JsonReader.nextStringOrNull(): String? {
    return if (peek() == JsonReader.Token.NULL) {
        nextNull<Any>()
        null
    } else {
        nextString()
    }
}

private fun JsonReader.nextDoubleOrNull(): Double? {
    return when (peek()) {
        JsonReader.Token.NULL -> {
            nextNull<Any>()
            null
        }
        JsonReader.Token.NUMBER -> nextDouble()
        JsonReader.Token.STRING -> nextString().toDoubleOrNull()
        else -> {
            skipValue()
            null
        }
    }
}

private fun JsonReader.nextLongOrNull(): Long? {
    return when (peek()) {
        JsonReader.Token.NULL -> {
            nextNull<Any>()
            null
        }
        JsonReader.Token.NUMBER -> nextDouble().toLong()
        JsonReader.Token.STRING -> nextString().toDoubleOrNull()?.toLong()
        else -> {
            skipValue()
            null
        }
    }
}

/**
 * Converts an Upstox V2 Option Chain snapshot into the app's shared [DerivativesChainSnapshot]
 * so existing multi-factor Trade Confirmation, Market Decision Maker, and Diagnostics Section 4
 * leverage verified Upstox Option Chain OI/PCR/Max Pain data seamlessly.
 */
fun UpstoxOptionChainResult.toDerivativesChainSnapshot(
    indexName: String,
    nowMs: Long = System.currentTimeMillis()
): DerivativesChainSnapshot {
    if (apiStatus != UpstoxOptionApiStatus.SUCCESS || strikes.isEmpty()) {
        return DerivativesChainSnapshot(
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
            source = "Upstox V2 Option Chain",
            lastUpdatedEpochMs = fetchedAtMs,
            statusNote = errorMessage ?: "Upstox Option Chain unavailable ($apiStatus).",
            expiryDate = expiryDate.ifBlank { null },
            underlyingPrice = underlyingSpotPrice
        )
    }

    val spot = underlyingSpotPrice ?: strikes[strikes.size / 2].strikePrice
    val atmStrike = strikes.minByOrNull { abs(it.strikePrice - spot) }?.strikePrice ?: spot

    var totalCallOi = 0L
    var totalPutOi = 0L
    var callWritingSum = 0L
    var putWritingSum = 0L
    var hasCallOiChg = false
    var hasPutOiChg = false
    var maxCallOi = -1L
    var maxCallStrike: Double? = null
    var maxPutOi = -1L
    var maxPutStrike: Double? = null

    val rows = strikes.map { s ->
        val ce = s.callOption
        val pe = s.putOption
        val ceOi = ce?.oi
        val peOi = pe?.oi
        if (ceOi != null) {
            totalCallOi += ceOi
            if (ceOi > maxCallOi) {
                maxCallOi = ceOi
                maxCallStrike = s.strikePrice
            }
        }
        if (peOi != null) {
            totalPutOi += peOi
            if (peOi > maxPutOi) {
                maxPutOi = peOi
                maxPutStrike = s.strikePrice
            }
        }
        if (ce?.changeInOi != null) {
            callWritingSum += ce.changeInOi
            hasCallOiChg = true
        }
        if (pe?.changeInOi != null) {
            putWritingSum += pe.changeInOi
            hasPutOiChg = true
        }

        val ceBuildup = if (ce?.priceChange != null && ce.changeInOi != null) {
            AdvancedOptionsIntelligenceEngine.classifyBuildup(ce.priceChange, ce.changeInOi)
        } else OptionBuildupType.NEUTRAL
        val peBuildup = if (pe?.priceChange != null && pe.changeInOi != null) {
            AdvancedOptionsIntelligenceEngine.classifyBuildup(pe.priceChange, pe.changeInOi)
        } else OptionBuildupType.NEUTRAL

        val ceMoneyness = when {
            abs(s.strikePrice - atmStrike) < 1e-4 -> "ATM"
            s.strikePrice < atmStrike -> "ITM"
            else -> "OTM"
        }
        val peMoneyness = when {
            abs(s.strikePrice - atmStrike) < 1e-4 -> "ATM"
            s.strikePrice > atmStrike -> "ITM"
            else -> "OTM"
        }

        val ceGreeks = if (ce?.delta != null || ce?.theta != null || ce?.gamma != null || ce?.vega != null) {
            OptionGreeks(
                delta = ce.delta ?: 0.0,
                gamma = ce.gamma ?: 0.0,
                thetaPerDay = ce.theta ?: 0.0,
                vegaPer1PctIv = ce.vega ?: 0.0,
                isCalculated = false,
                sourceLabel = "Exchange Provided (Upstox V2 Option Greeks)"
            )
        } else null

        val peGreeks = if (pe?.delta != null || pe?.theta != null || pe?.gamma != null || pe?.vega != null) {
            OptionGreeks(
                delta = pe.delta ?: 0.0,
                gamma = pe.gamma ?: 0.0,
                thetaPerDay = pe.theta ?: 0.0,
                vegaPer1PctIv = pe.vega ?: 0.0,
                isCalculated = false,
                sourceLabel = "Exchange Provided (Upstox V2 Option Greeks)"
            )
        } else null

        OptionChainStrikeRow(
            strikePrice = s.strikePrice,
            ceLtp = ce?.ltp,
            ceChange = ce?.priceChange,
            ceOi = ce?.oi,
            ceChangeInOi = ce?.changeInOi,
            ceVolume = ce?.volume,
            ceIv = ce?.iv,
            ceBuildup = ceBuildup,
            peLtp = pe?.ltp,
            peChange = pe?.priceChange,
            peOi = pe?.oi,
            peChangeInOi = pe?.changeInOi,
            peVolume = pe?.volume,
            peIv = pe?.iv,
            peBuildup = peBuildup,
            isAtm = abs(s.strikePrice - atmStrike) < 1e-4,
            ceBid = ce?.bidPrice,
            ceAsk = ce?.askPrice,
            ceBidQty = ce?.bidQty,
            ceAskQty = ce?.askQty,
            peBid = pe?.bidPrice,
            peAsk = pe?.askPrice,
            peBidQty = pe?.bidQty,
            peAskQty = pe?.askQty,
            ceMoneyness = ceMoneyness,
            peMoneyness = peMoneyness,
            ceGreeks = ceGreeks,
            peGreeks = peGreeks
        )
    }

    val pcr = AdvancedOptionsIntelligenceEngine.calculatePcr(rows)
    val maxPain = if (rows.isNotEmpty()) AdvancedOptionsIntelligenceEngine.calculateMaxPain(rows) else null

    val isMarketOpen = MarketSessionEngine.evaluateSession(nowMs).isIndianExchangeOpen
    val status = when {
        fetchedAtMs <= 0L || fetchedAtMs > nowMs -> DataStatus.UNAVAILABLE
        !isMarketOpen -> DataStatus.EOD
        (nowMs - fetchedAtMs) <= 120_000L -> DataStatus.REST_SNAPSHOT
        else -> DataStatus.DELAYED
    }

    val unusual = mutableListOf<UnusualOiAlert>()
    val validChanges = rows.flatMap { listOfNotNull(it.ceChangeInOi?.let { abs(it) }, it.peChangeInOi?.let { abs(it) }) }
    val avgOiChg = if (validChanges.isNotEmpty()) validChanges.average() else 0.0
    if (avgOiChg > 0.0) {
        rows.forEach { r ->
            val ceChg = r.ceChangeInOi
            if (ceChg != null && abs(ceChg) >= avgOiChg * 2.5 && (r.ceOi ?: 0L) > 0L) {
                unusual += UnusualOiAlert(
                    indexName = indexName,
                    strikePrice = r.strikePrice,
                    side = "CE",
                    changeInOi = ceChg,
                    totalOi = r.ceOi ?: 0L,
                    buildup = r.ceBuildup,
                    explanation = "Call OI Δ >=2.5x chain average near ${String.format(Locale.US, "%.0f", r.strikePrice)}.",
                    volume = r.ceVolume,
                    alertType = "OI_SPIKE"
                )
            }
            val peChg = r.peChangeInOi
            if (peChg != null && abs(peChg) >= avgOiChg * 2.5 && (r.peOi ?: 0L) > 0L) {
                unusual += UnusualOiAlert(
                    indexName = indexName,
                    strikePrice = r.strikePrice,
                    side = "PE",
                    changeInOi = peChg,
                    totalOi = r.peOi ?: 0L,
                    buildup = r.peBuildup,
                    explanation = "Put OI Δ >=2.5x chain average near ${String.format(Locale.US, "%.0f", r.strikePrice)}.",
                    volume = r.peVolume,
                    alertType = "OI_SPIKE"
                )
            }
        }
    }

    return DerivativesChainSnapshot(
        indexName = indexName,
        futuresOi = null,
        futuresOiChangePct = null,
        pcr = pcr,
        maxPainStrike = maxPain,
        highestCallOiStrike = maxCallStrike,
        highestPutOiStrike = maxPutStrike,
        callWritingChange = if (hasCallOiChg) callWritingSum else null,
        putWritingChange = if (hasPutOiChg) putWritingSum else null,
        dataStatus = status,
        source = "Upstox V2 Option Chain (REST Snapshot)",
        lastUpdatedEpochMs = fetchedAtMs,
        statusNote = "${rows.size} strikes parsed for Exp $expiryDate (Exchange-provided Greeks & OI).",
        expiryDate = expiryDate,
        underlyingPrice = spot,
        strikeRows = rows,
        unusualOiAlerts = unusual.sortedByDescending { abs(it.changeInOi) }.take(8)
    )
}
