package com.example.ui.screens

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.example.data.remote.upstox.EncryptedUpstoxTokenStorage
import com.example.data.remote.upstox.TrendSetuFutures
import com.example.data.remote.upstox.UpstoxFuturesRow
import com.example.data.remote.upstox.UpstoxHistoricalClient
import com.example.data.remote.upstox.UpstoxInstrumentMasterManager
import com.example.data.remote.upstox.UpstoxInstrumentMapping
import com.example.domain.engine.OhlcvBar
import com.example.domain.engine.TechnicalIndicatorEngine
import com.example.domain.engine.TrendSetuPaper
import com.example.domain.engine.TrendSetuSignalEngine
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.DataStatus
import com.example.domain.model.NiftyBankNiftyOptionsAnalysis
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

private data class Marker(val barTime: Long, val call: Boolean)

private data class TrendSetuView(
    val message: String? = null,
    val result: TrendSetuSignalEngine.Result? = null,
    val bars: List<OhlcvBar> = emptyList(),
    val levels: TrendSetuSignalEngine.Levels? = null,
    val markers: List<Marker> = emptyList()
)

private fun istDate(ms: Long): String = SimpleDateFormat("yyyy-MM-dd", Locale.US)
    .apply { timeZone = TimeZone.getTimeZone("Asia/Kolkata") }
    .format(Date(ms))

/** TrendSetu signal, 5 min chart and paper journal. Advisory only. */
@Composable
fun TrendSetuSection(chain: NiftyBankNiftyOptionsAnalysis?, onRefreshChain: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val prefs = remember { context.getSharedPreferences("trendsetu_paper", Context.MODE_PRIVATE) }
    var trades by remember { mutableStateOf(loadPositions(prefs.getString("trades", null))) }
    var view by remember { mutableStateOf(TrendSetuView(message = "Data aa raha hai...")) }
    val latestChain by rememberUpdatedState(chain)
    val latestTrades by rememberUpdatedState(trades)
    val refreshChain by rememberUpdatedState(onRefreshChain)
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    LaunchedEffect(lifecycle) {
        val storage = EncryptedUpstoxTokenStorage(context)
        val client = UpstoxHistoricalClient(tokenStorage = storage)
        val masterClient = UpstoxInstrumentMasterManager.defaultMasterHttpClient()
        var futures: List<UpstoxFuturesRow> = emptyList()
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                refreshChain()
                if (TrendSetuFutures.nearest(futures, System.currentTimeMillis()) == null) {
                    futures = try {
                        withContext(Dispatchers.IO) { TrendSetuFutures.download(masterClient) }
                    } catch (e: IOException) {
                        emptyList()
                    }
                }
                view = load(
                    storage.isTokenConfigured(), client,
                    TrendSetuFutures.nearest(futures, System.currentTimeMillis()), latestChain, latestTrades
                )
                delay(60_000L)
            }
        }
    }

    fun save(next: List<TrendSetuPaper.Position>) {
        trades = next
        prefs.edit().putString("trades", savePositions(next)).apply()
    }

    val now = System.currentTimeMillis()
    val today = istDate(now)
    val open = trades.lastOrNull { it.exit == null }
    val chainFresh = chain != null &&
        (chain.dataStatus == DataStatus.LIVE || chain.dataStatus == DataStatus.REST_SNAPSHOT) &&
        now - chain.lastUpdatedEpochMs <= 120_000L &&
        chain.expiryDate == chain.availableExpiries.minOrNull()

    fun premium(strike: Int, side: String, expiry: String): Double? {
        if (!chainFresh || chain?.expiryDate != expiry) return null
        val row = chain.strikeRows.firstOrNull { it.strikePrice.toInt() == strike } ?: return null
        return (if (side == "CE") row.ceLtp else row.peLtp)?.takeIf { it > 0 }
    }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("TrendSetu: PAPER ONLY", fontWeight = FontWeight.Bold)
            Text(
                "Backtest (Jul-Dec 2026) me ghaata: capital -15.5%. Is signal par asli paisa mat lagao.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
            view.message?.let { Text(it) }
            view.result?.let { r ->
                Text(r.signal.name.replace('_', ' '), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text((r.reasons + r.warnings).joinToString("\n"), style = MaterialTheme.typography.bodySmall)
            }
            if (view.bars.isNotEmpty()) TrendSetuChart(view)

            if (open != null) {
                val ltp = premium(open.strike, open.side, open.expiry)
                Text(
                    "Paper trade khula hai: ${open.strike} ${open.side} @ ${open.entry}. " +
                        "SL %.1f, target %.1f, abhi %s".format(
                            Locale.US,
                            TrendSetuSignalEngine.stopLoss(open.entry),
                            TrendSetuSignalEngine.target(open.entry),
                            ltp?.toString() ?: "price nahi mila"
                        )
                )
                Button(onClick = { if (ltp != null) save(trades.map { if (it === open) it.copy(exit = ltp) else it }) }, enabled = ltp != null) {
                    Text("Paper exit")
                }
                if (ltp == null) {
                    Button(onClick = { save(trades.filter { it !== open }) }) { Text("Ye trade hatao") }
                }
            } else {
                val r = view.result
                val strike = r?.atmStrike
                val side = when (r?.signal) {
                    TrendSetuSignalEngine.Signal.BUY_CE -> "CE"
                    TrendSetuSignalEngine.Signal.BUY_PE -> "PE"
                    else -> null
                }
                if (side != null && strike != null && chain != null) {
                    val ltp = premium(strike, side, chain.expiryDate)
                    val lot = chain.lotSize
                    if (ltp != null && lot != null) {
                        Text(
                            "$strike $side @ $ltp | SL %.1f | target %.1f".format(
                                Locale.US, TrendSetuSignalEngine.stopLoss(ltp), TrendSetuSignalEngine.target(ltp)
                            )
                        )
                        Button(onClick = {
                            save(trades + TrendSetuPaper.Position(today, side, strike, chain.expiryDate, ltp, lot))
                        }) { Text("Paper trade likho (1 lot)") }
                    } else {
                        Text("Option price taaza nahi hai. Nearest expiry chunkar refresh karein.")
                    }
                }
            }
            val closed = trades.filter { it.exit != null }
            Text(
                "Paper record: ${closed.size} trades, net Rs %.0f".format(Locale.US, closed.sumOf { TrendSetuPaper.netPnl(it) }),
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}

private suspend fun load(
    hasToken: Boolean,
    client: UpstoxHistoricalClient,
    future: UpstoxFuturesRow?,
    chain: NiftyBankNiftyOptionsAnalysis?,
    trades: List<TrendSetuPaper.Position>
): TrendSetuView {
    if (!hasToken) return TrendSetuView(message = "Settings me Upstox Analytics Token daalein.")
    if (future == null) {
        return TrendSetuView(message = "NIFTY futures ki list download nahi hui. Internet check karein; 1 minute me dobara koshish hogi.")
    }
    val spotKey = UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_50
    suspend fun bars(key: String, tf: ChartTimeframe) = client.fetchStockChartCandles(key, tf, forceRefresh = true).bars
    val spot3 = bars(spotKey, ChartTimeframe.M3)
    val spot5 = bars(spotKey, ChartTimeframe.M5)
    val spot15 = bars(spotKey, ChartTimeframe.M15)
    val fut5 = bars(future.instrumentKey, ChartTimeframe.M5)
    val daily = bars(spotKey, ChartTimeframe.D1)
    val nowMs = System.currentTimeMillis()
    val today = istDate(nowMs)
    val previousBar = daily.lastOrNull { istDate(it.timestampSec * 1000) < today }
    if (spot5.isEmpty() || previousBar == null) {
        return TrendSetuView(message = "Candle data nahi mila. Internet aur token check karein.")
    }
    val previous = TrendSetuSignalEngine.PreviousDay(previousBar.high, previousBar.low, previousBar.close)
    val expiry = chain?.availableExpiries?.minOrNull()

    return withContext(Dispatchers.Default) {
        fun evaluate(at: Long, count: Int, pnl: Double) = TrendSetuSignalEngine.evaluate(
            spot3, spot5, spot15, fut5, previous, at, count, pnl, expiry == today
        )
        val markers = mutableListOf<Marker>()
        var lastSignal: TrendSetuSignalEngine.Signal? = null
        // Where BUY first appeared on each run of today's closed 3 min candles.
        for (bar in spot3) {
            val closeAt = bar.timestampSec + 180
            if (istDate(bar.timestampSec * 1000) != today || closeAt > nowMs / 1000) continue
            val signal = evaluate(closeAt, 0, 0.0).signal
            val call = signal == TrendSetuSignalEngine.Signal.BUY_CE
            if ((call || signal == TrendSetuSignalEngine.Signal.BUY_PE) && signal != lastSignal) {
                markers += Marker(bar.timestampSec, call)
            }
            lastSignal = signal
        }
        val stats = TrendSetuPaper.dayStats(trades, today)
        TrendSetuView(
            message = if (expiry == null) "Expiry ki jaankari nahi mili, isliye naya signal nahi." else null,
            result = if (expiry == null) null else evaluate(nowMs / 1000, stats.first, stats.second),
            bars = spot5,
            levels = TrendSetuSignalEngine.levels(previous),
            markers = if (expiry == null) emptyList() else markers
        )
    }
}

/** Last 75 five minute candles with EMA 9, EMA 21, CPR, R1, S1 and today's signals. */
@Composable
private fun TrendSetuChart(view: TrendSetuView) {
    val bars = view.bars.takeLast(75)
    val closes = view.bars.map { it.close }
    val ema9 = TechnicalIndicatorEngine.calculateEmaSeries(closes, 9).takeLast(bars.size)
    val ema21 = TechnicalIndicatorEngine.calculateEmaSeries(closes, 21).takeLast(bars.size)
    val high = bars.maxOf { it.high }
    val low = bars.minOf { it.low }
    val gridColor = MaterialTheme.colorScheme.onSurfaceVariant
    Canvas(modifier = Modifier.fillMaxWidth().height(220.dp)) {
        val step = size.width / bars.size
        val range = (high - low).coerceAtLeast(1.0)
        val pad = 14.dp.toPx()
        fun y(price: Double) = (pad + (high - price) / range * (size.height - 2 * pad)).toFloat()
        view.levels?.let { lv ->
            listOf(lv.cprTop to gridColor, lv.cprBottom to gridColor, lv.r1 to Color.Red, lv.s1 to Color.Green)
                .filter { it.first in low..high }
                .forEach { (price, color) -> drawLine(color.copy(alpha = 0.5f), Offset(0f, y(price)), Offset(size.width, y(price))) }
        }
        bars.forEachIndexed { i, b ->
            val x = step * i + step / 2
            val color = if (b.close >= b.open) Color(0xFF2E9E5B) else Color(0xFFD64545)
            drawLine(color, Offset(x, y(b.high)), Offset(x, y(b.low)))
            val top = y(maxOf(b.open, b.close))
            drawRect(color, Offset(x - step * 0.35f, top), Size(step * 0.7f, (y(minOf(b.open, b.close)) - top).coerceAtLeast(1f)))
            view.markers.filter { it.barTime >= b.timestampSec && it.barTime < b.timestampSec + 300 }.forEach { m ->
                val tip = if (m.call) y(b.low) + 3f else y(b.high) - 3f
                val base = if (m.call) tip + pad * 0.8f else tip - pad * 0.8f
                val arrow = Path().apply {
                    moveTo(x, tip)
                    lineTo(x - pad * 0.45f, base)
                    lineTo(x + pad * 0.45f, base)
                    close()
                }
                drawPath(arrow, if (m.call) Color.Green else Color.Magenta)
            }
        }
        listOf(ema9 to Color(0xFF1E88E5), ema21 to Color(0xFFFFA000)).forEach { (series, color) ->
            for (i in 1 until series.size) {
                if (series[i - 1].isFinite() && series[i].isFinite()) {
                    drawLine(color, Offset(step * (i - 1) + step / 2, y(series[i - 1])), Offset(step * i + step / 2, y(series[i])), strokeWidth = 2f)
                }
            }
        }
    }
    Text("Neela EMA 9, narangi EMA 21. Hara teer BUY CE, gulabi teer BUY PE.", style = MaterialTheme.typography.labelSmall)
}

private fun savePositions(list: List<TrendSetuPaper.Position>): String = JSONArray().apply {
    list.forEach { p ->
        put(JSONObject().apply {
            put("date", p.date); put("side", p.side); put("strike", p.strike); put("expiry", p.expiry)
            put("entry", p.entry); put("quantity", p.quantity); p.exit?.let { put("exit", it) }
        })
    }
}.toString()

private fun loadPositions(raw: String?): List<TrendSetuPaper.Position> = try {
    val array = JSONArray(raw ?: "[]")
    (0 until array.length()).map { i ->
        val o = array.getJSONObject(i)
        TrendSetuPaper.Position(
            o.getString("date"), o.getString("side"), o.getInt("strike"), o.getString("expiry"),
            o.getDouble("entry"), o.getInt("quantity"), if (o.has("exit")) o.getDouble("exit") else null
        )
    }
} catch (e: org.json.JSONException) {
    emptyList()
}
