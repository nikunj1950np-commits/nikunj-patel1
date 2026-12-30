package com.example.data.remote.upstox

import com.example.data.local.UpstoxInstrumentEntity
import com.example.domain.config.ClockSkew
import com.example.domain.engine.MarketSessionEngine
import com.example.domain.model.DataStatus
import com.squareup.moshi.JsonReader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okio.Buffer
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class UpstoxFuturesOiResult(
    val instrumentKey: String?,
    val tradingSymbol: String?,
    val expiryEpochMs: Long?,
    val futuresOi: Long?,
    val previousOi: Long?,
    val futuresOiChangePct: Double?,
    val lastPrice: Double?,
    val exchangeTimestampMs: Long,
    val dataStatus: DataStatus,
    val authFailed: Boolean = false,
    val rateLimited: Boolean = false,
    val errorMessage: String? = null
)

/**
 * Dynamic Upstox V2 NIFTY 50 Futures OI Client (Factor #6).
 *
 * - Discovers the nearest unexpired NSE_FO NIFTY futures contract dynamically from
 *   the Upstox Instrument Master (never hardcodes an expiry or instrument key).
 * - Fetches live/EOD quote & OI from GET /v2/market-quote/quotes?instrument_key={key}.
 * - Computes OI change % strictly when previous OI is supplied by the exchange;
 *   never fabricates 0% or mock values when missing.
 * - Fails closed as UNAVAILABLE with actionable non-PII messages on missing token,
 *   empty futures master, HTTP 401/403/429, or invalid/stale timestamps.
 */
class UpstoxFuturesOiClient(
    private val tokenStorage: UpstoxTokenStorage,
    private val contractResolver: suspend (nowMs: Long) -> UpstoxInstrumentEntity?,
    private val httpExecutor: suspend (url: String, bearerToken: String) -> UpstoxRestHttpResponse,
    private val clock: () -> Long = { System.currentTimeMillis() }
) {

    suspend fun fetchNearestNiftyFuturesOi(): UpstoxFuturesOiResult = withContext(Dispatchers.IO) {
        val nowMs = clock()
        val token = tokenStorage.getAnalyticsToken()?.trim().orEmpty()
        if (token.isEmpty()) {
            return@withContext unavailable(
                nowMs = nowMs,
                error = "Upstox Analytics Token not configured — connect token in Account & Security."
            )
        }

        val contract = try {
            contractResolver(nowMs)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return@withContext unavailable(
                nowMs = nowMs,
                error = "Failed resolving NIFTY futures contract from Instrument Master: ${e.javaClass.simpleName}."
            )
        }

        if (contract == null || contract.instrumentKey.isBlank()) {
            return@withContext unavailable(
                nowMs = nowMs,
                error = "No unexpired NSE_FO NIFTY futures contract found in Upstox Instrument Master. Sync master in Settings."
            )
        }

        val encodedKey = URLEncoder.encode(contract.instrumentKey, "UTF-8")
        val url = "${UpstoxMarketQuoteClient.OFFICIAL_FULL_QUOTES_URL}?instrument_key=$encodedKey"

        val resp = try {
            httpExecutor(url, token)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return@withContext unavailable(
                instrumentKey = contract.instrumentKey,
                tradingSymbol = contract.tradingSymbol,
                expiryEpochMs = contract.expiry,
                nowMs = nowMs,
                error = "Network error fetching NIFTY futures OI: ${e.message ?: e.javaClass.simpleName}."
            )
        }

        when (resp.code) {
            401 -> return@withContext unavailable(
                instrumentKey = contract.instrumentKey,
                tradingSymbol = contract.tradingSymbol,
                expiryEpochMs = contract.expiry,
                nowMs = nowMs,
                authFailed = true,
                error = "HTTP 401: Upstox token expired or invalid — re-authenticate in Account & Security."
            )
            403 -> return@withContext unavailable(
                instrumentKey = contract.instrumentKey,
                tradingSymbol = contract.tradingSymbol,
                expiryEpochMs = contract.expiry,
                nowMs = nowMs,
                authFailed = true,
                error = "HTTP 403: Upstox scope missing or access forbidden for Market Quote OI."
            )
            429 -> return@withContext unavailable(
                instrumentKey = contract.instrumentKey,
                tradingSymbol = contract.tradingSymbol,
                expiryEpochMs = contract.expiry,
                nowMs = nowMs,
                rateLimited = true,
                error = "HTTP 429: Upstox Market Quote OI rate limit reached."
            )
            !in 200..299 -> return@withContext unavailable(
                instrumentKey = contract.instrumentKey,
                tradingSymbol = contract.tradingSymbol,
                expiryEpochMs = contract.expiry,
                nowMs = nowMs,
                error = "Upstox Market Quote OI returned HTTP ${resp.code}."
            )
        }

        val parsed = parseFuturesQuoteJson(resp.body, contract.instrumentKey, nowMs)
            ?: return@withContext unavailable(
                instrumentKey = contract.instrumentKey,
                tradingSymbol = contract.tradingSymbol,
                expiryEpochMs = contract.expiry,
                nowMs = nowMs,
                error = "Upstox Market Quote returned no valid OI payload for ${contract.tradingSymbol}."
            )

        // Fail closed: a missing or far-future exchange timestamp must not be replaced by "now",
        // because that would make an old OI value look fresh.
        val rawTs = parsed.timestampMs
        if (rawTs <= 0L || rawTs > nowMs + ClockSkew.MAX_FUTURE_SKEW_MS) {
            return@withContext unavailable(
                instrumentKey = contract.instrumentKey,
                tradingSymbol = contract.tradingSymbol,
                expiryEpochMs = contract.expiry,
                nowMs = nowMs,
                error = "Upstox Market Quote timestamp missing or invalid for ${contract.tradingSymbol}."
            )
        }
        val validTs = rawTs
        val isOpen = MarketSessionEngine.evaluateSession(nowMs).isIndianExchangeOpen
        val status = when {
            parsed.oi == null -> DataStatus.UNAVAILABLE
            !isOpen -> DataStatus.EOD
            (nowMs - validTs) <= UpstoxMarketQuoteClient.DEFAULT_REST_STALE_THRESHOLD_MS -> DataStatus.REST_SNAPSHOT
            else -> DataStatus.STALE
        }
        val oiChgPct = if (parsed.oi != null && parsed.prevOi != null && parsed.prevOi > 0L) {
            ((parsed.oi - parsed.prevOi).toDouble() * 100.0) / parsed.prevOi.toDouble()
        } else null

        UpstoxFuturesOiResult(
            instrumentKey = contract.instrumentKey,
            tradingSymbol = contract.tradingSymbol,
            expiryEpochMs = contract.expiry,
            futuresOi = parsed.oi,
            previousOi = parsed.prevOi,
            futuresOiChangePct = oiChgPct,
            lastPrice = parsed.lastPrice,
            exchangeTimestampMs = validTs,
            dataStatus = status,
            errorMessage = if (parsed.oi == null) "Exchange quote missing 'oi' field for ${contract.tradingSymbol}." else null
        )
    }

    internal data class ParsedFuturesQuote(
        val lastPrice: Double?,
        val oi: Long?,
        val prevOi: Long?,
        val timestampMs: Long
    )

    internal fun parseFuturesQuoteJson(
        json: String,
        expectedKey: String,
        fallbackNowMs: Long
    ): ParsedFuturesQuote? {
        if (json.isBlank()) return null
        val reader = JsonReader.of(Buffer().writeUtf8(json))
        var status: String? = null
        var matched: ParsedFuturesQuote? = null
        try {
            reader.beginObject()
            while (reader.hasNext()) {
                when (reader.nextName()) {
                    "status" -> status = readStringOrNull(reader)
                    "data" -> {
                        if (reader.peek() == JsonReader.Token.BEGIN_OBJECT) {
                            reader.beginObject()
                            while (reader.hasNext()) {
                                val entryName = reader.nextName()
                                if (reader.peek() == JsonReader.Token.BEGIN_OBJECT) {
                                    val candidate = readQuoteEntry(reader, entryName, expectedKey)
                                    if (candidate != null) {
                                        matched = candidate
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
        } catch (_: Exception) {
            return null
        }
        if (status != null && !status.equals("success", ignoreCase = true)) return null
        // Keep the exchange timestamp as-is (0 when missing). The caller rejects it, so no fake "now" is used.
        return matched
    }

    private fun readQuoteEntry(
        reader: JsonReader,
        entryName: String,
        expectedKey: String
    ): ParsedFuturesQuote? {
        var instrumentToken = ""
        var lastPrice: Double? = null
        var oi: Long? = null
        var prevOi: Long? = null
        var tsMs = 0L

        reader.beginObject()
        while (reader.hasNext()) {
            when (reader.nextName()) {
                "instrument_token" -> instrumentToken = readStringOrNull(reader).orEmpty()
                "last_price" -> lastPrice = readDoubleOrNull(reader)?.takeIf { it.isFinite() && it > 0.0 }
                "oi" -> oi = readLongOrNull(reader)?.takeIf { it >= 0L }
                "prev_oi", "previous_oi", "open_interest_prev" -> prevOi = readLongOrNull(reader)?.takeIf { it >= 0L }
                "timestamp", "last_trade_time" -> {
                    val raw = readStringOrNull(reader).orEmpty()
                    val parsed = UpstoxMarketQuoteClient.parseUpstoxTimestampMs(raw)
                    if (parsed > 0L && tsMs == 0L) tsMs = parsed
                }
                else -> reader.skipValue()
            }
        }
        reader.endObject()

        val keyMatches = instrumentToken.equals(expectedKey, ignoreCase = true) ||
            entryName.replace(':', '|').equals(expectedKey, ignoreCase = true) ||
            instrumentToken.isBlank()
        if (!keyMatches) return null
        return ParsedFuturesQuote(
            lastPrice = lastPrice,
            oi = oi,
            prevOi = prevOi,
            timestampMs = tsMs
        )
    }

    private fun unavailable(
        instrumentKey: String? = null,
        tradingSymbol: String? = null,
        expiryEpochMs: Long? = null,
        nowMs: Long,
        authFailed: Boolean = false,
        rateLimited: Boolean = false,
        error: String
    ): UpstoxFuturesOiResult = UpstoxFuturesOiResult(
        instrumentKey = instrumentKey,
        tradingSymbol = tradingSymbol,
        expiryEpochMs = expiryEpochMs,
        futuresOi = null,
        previousOi = null,
        futuresOiChangePct = null,
        lastPrice = null,
        exchangeTimestampMs = nowMs,
        dataStatus = DataStatus.UNAVAILABLE,
        authFailed = authFailed,
        rateLimited = rateLimited,
        errorMessage = error
    )

    companion object {
        fun formatExpiryIst(expiryMs: Long): String {
            return SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("Asia/Kolkata")
            }.format(Date(expiryMs))
        }

        private fun readStringOrNull(reader: JsonReader): String? = when (reader.peek()) {
            JsonReader.Token.NULL -> { reader.nextNull<Any>(); null }
            JsonReader.Token.STRING -> reader.nextString()
            JsonReader.Token.NUMBER -> reader.nextString()
            else -> { reader.skipValue(); null }
        }

        private fun readDoubleOrNull(reader: JsonReader): Double? = when (reader.peek()) {
            JsonReader.Token.NULL -> { reader.nextNull<Any>(); null }
            JsonReader.Token.NUMBER -> reader.nextDouble()
            JsonReader.Token.STRING -> reader.nextString().toDoubleOrNull()
            else -> { reader.skipValue(); null }
        }

        private fun readLongOrNull(reader: JsonReader): Long? = when (reader.peek()) {
            JsonReader.Token.NULL -> { reader.nextNull<Any>(); null }
            JsonReader.Token.NUMBER -> reader.nextDouble().toLong()
            JsonReader.Token.STRING -> reader.nextString().toDoubleOrNull()?.toLong()
            else -> { reader.skipValue(); null }
        }
    }
}
