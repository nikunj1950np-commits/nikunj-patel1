package com.trendsetu

import android.util.JsonReader
import android.util.JsonToken
import com.example.domain.engine.OhlcvBar
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream

private const val MASTER_URL = "https://assets.upstox.com/market-quote/instruments/exchange/"

/** The index names double as the futures symbol prefix. */
enum class Market(val key: String, val exchange: String, val strikeStep: Int) {
    NIFTY("NSE_INDEX|Nifty 50", "NSE", 50),
    SENSEX("BSE_INDEX|SENSEX", "BSE", 100)
}

fun istFormat(pattern: String, ms: Long): String = SimpleDateFormat(pattern, Locale.US)
    .apply { timeZone = TimeZone.getTimeZone("Asia/Kolkata") }
    .format(Date(ms))

data class Strike(
    val strike: Int,
    val ceLtp: Double?,
    val ceOi: Long,
    val ceOiChange: Long,
    val peLtp: Double?,
    val peOi: Long,
    val peOiChange: Long
)

data class Chain(val expiry: String, val spot: Double, val rows: List<Strike>, val fetchedAtMs: Long)

data class Quote(val price: Double, val previousClose: Double?, val fetchedAtMs: Long)

data class Contracts(val expiries: List<String>, val lotSize: Int?)

/** Read-only Upstox market data. There is no order call in this app. */
class UpstoxApi(private val token: () -> String?) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .build()

    private fun data(url: String): Any {
        val request = Request.Builder().url(url)
            .header("Authorization", "Bearer ${token().orEmpty()}")
            .header("Accept", "application/json")
            .build()
        client.newCall(request).execute().use { response ->
            if (response.code == 401 || response.code == 403) throw IOException("Token galat ya expire hai")
            if (!response.isSuccessful) throw IOException("Upstox HTTP ${response.code}")
            return JSONObject(response.body?.string().orEmpty()).get("data")
        }
    }

    private fun encoded(key: String) = URLEncoder.encode(key, "UTF-8").replace("+", "%20")

    private fun candles(url: String): List<OhlcvBar> {
        val rows = (data(url) as JSONObject).getJSONArray("candles")
        val format = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.US)
        return (0 until rows.length()).map { i ->
            val c = rows.getJSONArray(i)
            OhlcvBar(
                format.parse(c.getString(0))!!.time / 1000,
                c.getDouble(1), c.getDouble(2), c.getDouble(3), c.getDouble(4), c.optLong(5)
            )
        }
    }

    fun history(key: String, unit: String, interval: Int, days: Int, nowMs: Long): List<OhlcvBar> {
        val to = istFormat("yyyy-MM-dd", nowMs)
        val from = istFormat("yyyy-MM-dd", nowMs - days * 86_400_000L)
        return candles("https://api.upstox.com/v3/historical-candle/${encoded(key)}/$unit/$interval/$to/$from")
    }

    fun today(key: String, minutes: Int): List<OhlcvBar> =
        candles("https://api.upstox.com/v3/historical-candle/intraday/${encoded(key)}/minutes/$minutes")

    fun quote(market: Market): Quote {
        val url = "https://api.upstox.com/v3/market-quote/ltp".toHttpUrl().newBuilder()
            .addQueryParameter("instrument_key", market.key).build()
        val rows = data(url.toString()) as JSONObject
        val row = rows.getJSONObject(rows.keys().next())
        return Quote(row.getDouble("last_price"), row.optDouble("cp").takeIf { it > 0 }, System.currentTimeMillis())
    }

    fun contracts(market: Market, todayIst: String): Contracts {
        val url = "https://api.upstox.com/v2/option/contract".toHttpUrl().newBuilder()
            .addQueryParameter("instrument_key", market.key).build()
        val rows = data(url.toString()) as org.json.JSONArray
        val all = (0 until rows.length()).map { rows.getJSONObject(it) }
        return Contracts(
            all.map { it.getString("expiry") }.filter { it >= todayIst }.distinct().sorted(),
            all.firstOrNull { it.optInt("lot_size") > 0 }?.optInt("lot_size")
        )
    }

    fun chain(market: Market, expiry: String): Chain {
        val url = "https://api.upstox.com/v2/option/chain".toHttpUrl().newBuilder()
            .addQueryParameter("instrument_key", market.key)
            .addQueryParameter("expiry_date", expiry).build()
        val rows = data(url.toString()) as org.json.JSONArray
        var spot = 0.0
        val strikes = (0 until rows.length()).map { i ->
            val row = rows.getJSONObject(i)
            spot = row.optDouble("underlying_spot_price", spot)
            val ce = row.optJSONObject("call_options")?.optJSONObject("market_data") ?: JSONObject()
            val pe = row.optJSONObject("put_options")?.optJSONObject("market_data") ?: JSONObject()
            Strike(
                row.getDouble("strike_price").toInt(),
                ce.optDouble("ltp").takeIf { it > 0 }, ce.optLong("oi"), ce.optLong("oi") - ce.optLong("prev_oi"),
                pe.optDouble("ltp").takeIf { it > 0 }, pe.optLong("oi"), pe.optLong("oi") - pe.optLong("prev_oi")
            )
        }.sortedBy { it.strike }
        return Chain(expiry, spot, strikes, System.currentTimeMillis())
    }

    /** Instrument key of the nearest future of the index, from the public instrument master. */
    fun future(market: Market, nowMs: Long): Pair<String, Long> {
        client.newCall(Request.Builder().url("$MASTER_URL${market.exchange}.json.gz").build()).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Instrument list HTTP ${response.code}")
            var best: Pair<String, Long>? = null
            val stream = GZIPInputStream(response.body!!.byteStream())
            JsonReader(stream.reader()).use { reader ->
                reader.beginArray()
                while (reader.hasNext()) {
                    var key = ""
                    var symbol = ""
                    var segment = ""
                    var type = ""
                    var expiry = 0L
                    reader.beginObject()
                    while (reader.hasNext()) {
                        val name = reader.nextName()
                        if (reader.peek() == JsonToken.NULL) {
                            reader.skipValue()
                        } else when (name) {
                            "instrument_key" -> key = reader.nextString()
                            "trading_symbol" -> symbol = reader.nextString()
                            "segment" -> segment = reader.nextString()
                            "instrument_type" -> type = reader.nextString()
                            "expiry" -> expiry = reader.nextLong()
                            else -> reader.skipValue()
                        }
                    }
                    reader.endObject()
                    if (segment == "${market.exchange}_FO" && type == "FUT" && symbol.startsWith("${market.name} ") &&
                        expiry >= nowMs && expiry < (best?.second ?: Long.MAX_VALUE)
                    ) best = key to expiry
                }
                reader.endArray()
            }
            return best ?: throw IOException("${market.name} future nahi mila")
        }
    }
}
