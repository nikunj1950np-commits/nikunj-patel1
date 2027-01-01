package com.trendsetu

import android.content.Context
import com.example.data.remote.upstox.EncryptedUpstoxTokenStorage
import com.example.domain.engine.OhlcvBar
import com.example.domain.engine.TrendSetuAlerts
import com.example.domain.engine.TrendSetuPaper
import com.example.domain.engine.TrendSetuSignalEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException

data class Marker(val barTime: Long, val call: Boolean)

data class UiState(
    val market: Market = Market.NIFTY,
    val hasToken: Boolean = false,
    val message: String? = "Data aa raha hai...",
    val result: TrendSetuSignalEngine.Result? = null,
    val bars: List<OhlcvBar> = emptyList(),
    val levels: TrendSetuSignalEngine.Levels? = null,
    val markers: List<Marker> = emptyList(),
    val chain: Chain? = null,
    val openChain: Chain? = null,
    val lotSize: Int? = null,
    val trades: List<TrendSetuPaper.Position> = emptyList(),
    val updatedAtMs: Long = 0,
    val quote: Quote? = null,
    val range: TrendSetuSignalEngine.OpeningRange? = null,
    val breakout: TrendSetuAlerts.Breakout? = null
)

/** A price is usable only during market hours and if it was fetched in the last 90 seconds. */
internal fun Chain?.premium(strike: Int, side: String): Double? {
    if (this == null) return null
    val now = System.currentTimeMillis()
    if (now - fetchedAtMs > 90_000 || istFormat("HHmm", now) !in "0915".."1529") return null
    val row = rows.firstOrNull { it.strike == strike } ?: return null
    return if (side == "CE") row.ceLtp else row.peLtp
}

/** One shared copy of the data, used by the screen and by the alert service. */
class TrendStore private constructor(app: Context) {
    companion object {
        @Volatile private var instance: TrendStore? = null
        fun get(context: Context): TrendStore = instance ?: synchronized(this) {
            instance ?: TrendStore(context.applicationContext).also { instance = it }
        }
    }

    private val storage = EncryptedUpstoxTokenStorage(app)
    private val api = UpstoxApi { storage.getAnalyticsToken() }
    private val prefs = app.getSharedPreferences("trendsetu_paper", Context.MODE_PRIVATE)
    private val lock = Mutex()
    private val mutable = MutableStateFlow(
        UiState(
            market = Market.values().firstOrNull { it.name == prefs.getString("market", null) } ?: Market.NIFTY,
            hasToken = storage.isTokenConfigured(), trades = load(prefs.getString("trades", null)))
    )
    val state = mutable.asStateFlow()

    private val futures = HashMap<Market, Pair<String, Long>>()
    private val pastCandles = HashMap<String, List<OhlcvBar>>()
    private val contracts = HashMap<Market, Contracts>()
    private var cacheDay = ""

    fun saveToken(token: String): Boolean {
        val saved = storage.saveAnalyticsToken(token)
        mutable.update { it.copy(hasToken = storage.isTokenConfigured()) }
        return saved
    }

    fun clearToken() {
        storage.clearAnalyticsToken()
        mutable.update { it.copy(hasToken = false, result = null, bars = emptyList(), chain = null, openChain = null) }
    }

    /** Switching is blocked while a paper trade is open, so its price and alerts keep working. */
    suspend fun setMarket(market: Market) = lock.withLock {
        if (state.value.market == market || state.value.trades.any { it.exit == null }) return@withLock
        prefs.edit().putString("market", market.name).apply()
        mutable.update {
            UiState(market = market, hasToken = it.hasToken, trades = it.trades)
        }
    }

    fun addTrade(position: TrendSetuPaper.Position) = store(state.value.trades + position)

    fun exitTrade(position: TrendSetuPaper.Position, price: Double) =
        store(state.value.trades.map { if (it === position) it.copy(exit = price) else it })

    fun removeTrade(position: TrendSetuPaper.Position) = store(state.value.trades.filter { it !== position })

    private fun store(trades: List<TrendSetuPaper.Position>) {
        mutable.update { it.copy(trades = trades) }
        prefs.edit().putString("trades", save(trades)).apply()
    }

    suspend fun refresh() = lock.withLock {
        if (!storage.isTokenConfigured()) {
            mutable.update { it.copy(hasToken = false, message = "Settings me Upstox Analytics Token daalein.") }
            return@withLock
        }
        // The screen and the alert service both poll; one fetch serves both.
        if (state.value.message == null && System.currentTimeMillis() - state.value.updatedAtMs < 20_000) return@withLock
        try {
            withContext(Dispatchers.IO) { fetch() }
        } catch (e: IOException) {
            // Old prices must not stay on screen as a signal.
            mutable.update { it.copy(message = "Data nahi mila: ${e.message}", result = null, chain = null, openChain = null) }
        } catch (e: JSONException) {
            mutable.update { it.copy(message = "Upstox ka jawab samajh nahi aaya.", result = null, chain = null, openChain = null) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            mutable.update { it.copy(message = "Data padhne me dikkat: ${e.javaClass.simpleName}", result = null, chain = null, openChain = null) }
        }
    }

    /** Latest NIFTY price only, cheap enough to poll every few seconds while the screen is open. */
    suspend fun refreshQuote() {
        if (!storage.isTokenConfigured()) return
        val market = state.value.market
        val quote = try {
            withContext(Dispatchers.IO) { api.quote(market) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null // An old price is dropped instead of being shown as live.
        }
        mutable.update { if (it.market == market) it.copy(quote = quote) else it }
    }

    private fun candles(key: String, minutes: Int, days: Int, now: Long): List<OhlcvBar> {
        val past = pastCandles.getOrPut("$key|$minutes") { api.history(key, "minutes", minutes, days, now) }
        return (past + api.today(key, minutes)).associateBy { it.timestampSec }.values.sortedBy { it.timestampSec }
    }

    private fun fetch() {
        val market = state.value.market
        val now = System.currentTimeMillis()
        val today = istFormat("yyyy-MM-dd", now)
        if (today != cacheDay) {
            pastCandles.clear()
            contracts.clear()
            futures.clear()
            cacheDay = today
        }
        val fut = futures[market]?.takeIf { it.second >= now } ?: api.future(market, now).also { futures[market] = it }
        val info = contracts[market] ?: api.contracts(market, today).also { contracts[market] = it }
        val expiry = info.expiries.firstOrNull() ?: throw IOException("Option expiry nahi mili")

        val spot3 = candles(market.key, 3, 7, now)
        val spot5 = candles(market.key, 5, 14, now)
        val spot15 = candles(market.key, 15, 28, now)
        val fut5 = candles(fut.first, 5, 14, now)
        val daily = pastCandles.getOrPut("${market.key}|day") { api.history(market.key, "days", 1, 20, now) }
            .sortedBy { it.timestampSec }
        val previousBar = daily.lastOrNull { istFormat("yyyy-MM-dd", it.timestampSec * 1000) < today }
            ?: throw IOException("Pichhle din ka data nahi mila")
        val previous = TrendSetuSignalEngine.PreviousDay(previousBar.high, previousBar.low, previousBar.close)

        val chain = api.chain(market, expiry)
        val open = state.value.trades.lastOrNull { it.exit == null }
        val openChain = when {
            open == null -> null
            open.expiry == expiry -> chain
            open.expiry >= today -> api.chain(market, open.expiry)
            else -> null
        }

        fun evaluate(at: Long, count: Int, pnl: Double) = TrendSetuSignalEngine.evaluate(
            spot3, spot5, spot15, fut5, previous, at, count, pnl, expiry == today, strikeStep = market.strikeStep
        )
        val markers = mutableListOf<Marker>()
        var last: TrendSetuSignalEngine.Signal? = null
        for (bar in spot3) {
            val closeAt = bar.timestampSec + 180
            if (istFormat("yyyy-MM-dd", bar.timestampSec * 1000) != today || closeAt > now / 1000) continue
            val signal = evaluate(closeAt, 0, 0.0).signal
            val call = signal == TrendSetuSignalEngine.Signal.BUY_CE
            if ((call || signal == TrendSetuSignalEngine.Signal.BUY_PE) && signal != last) {
                markers += Marker(bar.timestampSec, call)
            }
            last = signal
        }
        val stats = TrendSetuPaper.dayStats(state.value.trades.filter { it.tag != "MANUAL" }, today)
        mutable.update {
            it.copy(
                hasToken = true, message = null,
                result = evaluate(now / 1000, stats.first, stats.second),
                bars = spot5, levels = TrendSetuSignalEngine.levels(previous), markers = markers,
                range = TrendSetuSignalEngine.openingRange(spot5, now / 1000),
                breakout = TrendSetuAlerts.breakout(spot5, now / 1000),
                chain = chain, openChain = openChain, lotSize = info.lotSize, updatedAtMs = now
            )
        }
    }

    private fun save(list: List<TrendSetuPaper.Position>): String = JSONArray().apply {
        list.forEach { p ->
            put(JSONObject().apply {
                put("date", p.date); put("side", p.side); put("strike", p.strike); put("expiry", p.expiry)
                put("entry", p.entry); put("quantity", p.quantity); p.exit?.let { put("exit", it) }; put("tag", p.tag); put("index", p.index)
            })
        }
    }.toString()

    private fun load(raw: String?): List<TrendSetuPaper.Position> = try {
        val array = JSONArray(raw ?: "[]")
        (0 until array.length()).map { i ->
            val o = array.getJSONObject(i)
            TrendSetuPaper.Position(
                o.getString("date"), o.getString("side"), o.getInt("strike"), o.getString("expiry"),
                o.getDouble("entry"), o.getInt("quantity"), if (o.has("exit")) o.getDouble("exit") else null,
                o.optString("tag", "SCORE"), o.optString("index", "NIFTY")
            )
        }
    } catch (e: JSONException) {
        emptyList()
    }
}
