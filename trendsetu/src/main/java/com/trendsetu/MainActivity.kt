package com.trendsetu

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.os.Bundle
import android.view.HapticFeedbackConstants
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.example.domain.engine.TechnicalIndicatorEngine
import com.example.domain.engine.TrendSetuPaper
import com.example.domain.engine.TrendSetuSignalEngine
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs

private val Up = Color(0xFF2ECC8F)
private val Down = Color(0xFFE5575C)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Intraday use: the screen stays on while the app is open.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val model = TrendStore.get(this)
        setContent { MaterialTheme(colorScheme = darkColorScheme()) { App(model) } }
    }
}

private fun money(value: Double) = "%.1f".format(Locale.US, value)

@Composable
private fun App(model: TrendStore) {
    val state by model.state.collectAsStateWithLifecycle()
    var tab by remember { mutableIntStateOf(0) }
    var pick by remember { mutableStateOf<Pair<Int, String>?>(null) }
    pick?.let { (strike, side) -> BuyDialog(state, model, strike, side) { pick = null } }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                model.refresh()
                delay(30_000)
            }
        }
    }
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                model.refreshQuote()
                delay(3_000)
            }
        }
    }
    val view = LocalView.current
    val signal = state.result?.signal
    LaunchedEffect(signal) {
        if (signal == TrendSetuSignalEngine.Signal.BUY_CE || signal == TrendSetuSignalEngine.Signal.BUY_PE) {
            view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        }
    }
    Scaffold(bottomBar = {
        NavigationBar {
            listOf("Signal", "Option Chain", "Trades", "Settings").forEachIndexed { i, label ->
                NavigationBarItem(selected = tab == i, onClick = { tab = i }, icon = {}, label = { Text(label) })
            }
        }
    }) { padding ->
        LazyColumn(Modifier.padding(padding).padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item { Text("TrendSetu  |  intraday", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 8.dp)) }
            item { MarketSwitch(state, model) }
            item { PriceHeader(state.market, state.quote) }
            state.message?.let { item { Text(it) } }
            when (tab) {
                0 -> item { SignalTab(state, model) }
                1 -> chainTab(state) { strike, side -> pick = strike to side }
                2 -> {
                    if (state.trades.any { it.exit == null }) item { TradeCard(state, model) }
                    tradesTab(state)
                }
                else -> item { SettingsTab(state, model) }
            }
        }
    }
}

@Composable
private fun MarketSwitch(state: UiState, model: TrendStore) {
    val scope = rememberCoroutineScope()
    val locked = state.trades.any { it.exit == null }
    Column {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Market.values().forEach { market ->
                FilterChip(
                    selected = state.market == market,
                    enabled = !locked || state.market == market,
                    onClick = {
                        scope.launch {
                            model.setMarket(market)
                            model.refreshQuote()
                            model.refresh()
                        }
                    },
                    label = { Text(market.name) }
                )
            }
        }
        if (locked) Text("Index badalne ke liye pehle khula paper trade band karein.", style = MaterialTheme.typography.labelSmall)
        if (state.market == Market.SENSEX) Text("SENSEX par ye rules test nahi hue.", style = MaterialTheme.typography.labelSmall, color = Down)
    }
}

@Composable
private fun PriceHeader(market: Market, quote: Quote?) {
    if (quote == null) {
        Text("${market.name} price: -")
        return
    }
    val change = quote.previousClose?.let { quote.price - it }
    val now = System.currentTimeMillis()
    val open = istFormat("HHmm", now) in "0915".."1529" && istFormat("EEE", now) !in listOf("Sat", "Sun")
    Column {
        Text(
            "${market.name} ${money(quote.price)}" + (change?.let { "  (${if (it >= 0) "+" else ""}${money(it)})" } ?: ""),
            color = if ((change ?: 0.0) >= 0) Up else Down,
            style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold
        )
        Text(
            (if (open) "Live" else "Market band, aakhri price") + " | " + istFormat("HH:mm:ss", quote.fetchedAtMs),
            style = MaterialTheme.typography.labelSmall
        )
    }
}

@Composable
private fun SignalTab(state: UiState, model: TrendStore) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            "PAPER ONLY. Backtest (Jul-Dec 2026) me ghaata: capital -15.5%. Asli paisa mat lagao.",
            color = Down, style = MaterialTheme.typography.bodySmall
        )
        state.result?.let { r ->
            val color = when (r.signal) {
                TrendSetuSignalEngine.Signal.BUY_CE -> Up
                TrendSetuSignalEngine.Signal.BUY_PE -> Down
                else -> MaterialTheme.colorScheme.onSurface
            }
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Text(r.signal.name.replace('_', ' '), color = color, style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
                    Text((r.reasons + r.warnings).joinToString("\n"))
                }
            }
        }
        if (state.updatedAtMs > 0) Text("Update: " + istFormat("dd MMM HH:mm:ss", state.updatedAtMs), style = MaterialTheme.typography.labelSmall)
        OrbCard(state, model)
        AlertCard(state)
        TradeCard(state, model)
        if (state.bars.isNotEmpty()) Chart(state)
    }
}

@Composable
private fun TradeCard(state: UiState, model: TrendStore) {
    val open = state.trades.lastOrNull { it.exit == null }
    if (open != null) {
        val ltp = state.openChain.premium(open.strike, open.side)
        val stop = TrendSetuSignalEngine.stopLoss(open.entry)
        val target = TrendSetuSignalEngine.target(open.entry)
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Khula paper trade: ${open.strike} ${open.side} @ ${money(open.entry)}")
                Text("SL ${money(stop)} | Target ${money(target)} | Abhi ${ltp?.let { money(it) } ?: "-"}")
                val alert = when {
                    ltp == null -> null
                    ltp <= stop -> "STOP-LOSS lag gaya, exit karo"
                    ltp >= target -> "TARGET aa gaya, exit karo"
                    istFormat("HHmm", System.currentTimeMillis()) >= "1510" -> "3:10 ho gaya, exit karo"
                    else -> null
                }
                alert?.let { Text(it, color = Down, fontWeight = FontWeight.Bold) }
                Button(onClick = { ltp?.let { model.exitTrade(open, it) } }, enabled = ltp != null) { Text("Paper exit") }
                if (ltp == null) Button(onClick = { model.removeTrade(open) }) { Text("Ye trade hatao") }
            }
        }
        return
    }
    val r = state.result ?: return
    val side = when (r.signal) {
        TrendSetuSignalEngine.Signal.BUY_CE -> "CE"
        TrendSetuSignalEngine.Signal.BUY_PE -> "PE"
        else -> return
    }
    val strike = r.atmStrike ?: return
    val chain = state.chain ?: return
    val ltp = chain.premium(strike, side)
    val lot = state.lotSize
    if (ltp == null || lot == null) {
        Text("Option price taaza nahi hai.")
        return
    }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("$strike $side @ ${money(ltp)} (expiry ${chain.expiry})")
            Text("SL ${money(TrendSetuSignalEngine.stopLoss(ltp))} | Target ${money(TrendSetuSignalEngine.target(ltp))}")
            Button(onClick = {
                model.addTrade(TrendSetuPaper.Position(istFormat("yyyy-MM-dd", System.currentTimeMillis()), side, strike, chain.expiry, ltp, lot, null, "SCORE", state.market.name))
            }) { Text("Paper trade likho (1 lot)") }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.chainTab(state: UiState, onPick: (Int, String) -> Unit) {
    val chain = state.chain
    if (chain == null) {
        item { Text("Option chain abhi nahi mili.") }
        return
    }
    val atm = chain.rows.minByOrNull { abs(it.strike - chain.spot) }?.strike
    val center = chain.rows.indexOfFirst { it.strike == atm }
    val near = chain.rows.subList(maxOf(0, center - 8), minOf(chain.rows.size, center + 9))
    item { Text("Expiry ${chain.expiry} | Spot ${money(chain.spot)} | ${istFormat("HH:mm:ss", chain.fetchedAtMs)}") }
    item { Text("Paper buy ke liye CE price ya PE price dabao.", style = MaterialTheme.typography.bodySmall) }
    item { ChainRow("CE OI (chg)", "CE price", "Strike", "PE price", "PE OI (chg)", false) }
    items(near, key = { it.strike }) { s ->
        ChainRow(
            "${lakh(s.ceOi)} (${lakh(s.ceOiChange)})", s.ceLtp?.let { money(it) } ?: "-", "${s.strike}",
            s.peLtp?.let { money(it) } ?: "-", "${lakh(s.peOi)} (${lakh(s.peOiChange)})", s.strike == atm,
            { onPick(s.strike, "CE") }, { onPick(s.strike, "PE") }
        )
    }
}

private fun lakh(value: Long) = "%.1fL".format(Locale.US, value / 100_000.0)

@Composable
private fun ChainRow(
    a: String, b: String, c: String, d: String, e: String, atm: Boolean,
    onCe: (() -> Unit)? = null, onPe: (() -> Unit)? = null
) {
    val background = if (atm) MaterialTheme.colorScheme.primaryContainer else Color.Transparent
    Row(Modifier.fillMaxWidth().background(background).padding(vertical = 4.dp)) {
        listOf(a to 1.4f, b to 1f, c to 1f, d to 1f, e to 1.4f).forEachIndexed { i, (text, weight) ->
            val tap = when (i) {
                1 -> onCe
                3 -> onPe
                else -> null
            }
            val cell = if (tap != null) Modifier.weight(weight).clickable(onClick = tap).padding(vertical = 10.dp) else Modifier.weight(weight)
            Text(text, cell, textAlign = TextAlign.Center, style = MaterialTheme.typography.labelSmall)
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.tradesTab(state: UiState) {
    val closed = state.trades.filter { it.exit != null }
    val wins = closed.count { TrendSetuPaper.netPnl(it) > 0 }
    item { Text("${closed.size} trades, $wins jeet, net Rs ${money(closed.sumOf { TrendSetuPaper.netPnl(it) })}") }
    item { ShareButton(closed) }
    items(closed.reversed()) { p ->
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(10.dp)) {
                Text("${p.date}  ${p.index} ${p.strike} ${p.side}  ${p.tag}")
                Text(
                    "${money(p.entry)} -> ${money(p.exit ?: 0.0)}   Rs ${money(TrendSetuPaper.netPnl(p))}",
                    color = if (TrendSetuPaper.netPnl(p) > 0) Up else Down
                )
            }
        }
    }
}

@Composable
private fun ShareButton(closed: List<TrendSetuPaper.Position>) {
    val context = LocalContext.current
    Button(enabled = closed.isNotEmpty(), onClick = {
        val csv = "Date,Side,Strike,Expiry,Entry,Exit,Quantity,Net,Type,Index\n" + closed.joinToString("\n") {
            "${it.date},${it.side},${it.strike},${it.expiry},${it.entry},${it.exit},${it.quantity},${TrendSetuPaper.netPnl(it)},${it.tag},${it.index}"
        }
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, csv)
        context.startActivity(Intent.createChooser(send, "Journal share karein"))
    }) { Text("Journal share (CSV)") }
}

@Composable
private fun SettingsTab(state: UiState, model: TrendStore) {
    var token by remember { mutableStateOf("") }
    var failed by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(if (state.hasToken) "Upstox token saved hai." else "Upstox Analytics Token daalein.")
        OutlinedTextField(
            value = token, onValueChange = { token = it }, label = { Text("Analytics Token") },
            visualTransformation = PasswordVisualTransformation(), singleLine = true, modifier = Modifier.fillMaxWidth()
        )
        Button(enabled = token.isNotBlank(), onClick = {
            failed = !model.saveToken(token)
            if (!failed) token = ""
        }) { Text("Save") }
        if (failed) Text("Token save nahi hua. Poora token dobara paste karein.", color = Down)
        if (state.hasToken) Button(onClick = { model.clearToken() }) { Text("Token hatao") }
        Text("Token phone me encrypted rehta hai. App sirf data padhta hai, order nahi lagata.", style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun BuyDialog(state: UiState, model: TrendStore, strike: Int, side: String, close: () -> Unit) {
    val chain = state.chain
    val ltp = chain.premium(strike, side)
    val lot = state.lotSize
    val busy = state.trades.any { it.exit == null }
    val ready = !busy && chain != null && ltp != null && lot != null
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Paper buy: $strike $side") },
        text = {
            Text(
                when {
                    busy -> "Pehle khula paper trade exit karo."
                    ltp == null || lot == null -> "Taaza price nahi hai. Market time me try karo."
                    else -> "1 lot ($lot) @ ${money(ltp)} = Rs ${money(ltp * lot)}\nSL ${money(TrendSetuSignalEngine.stopLoss(ltp))} | Target ${money(TrendSetuSignalEngine.target(ltp))}\nAsli order nahi lagega."
                }
            )
        },
        confirmButton = {
            TextButton(enabled = ready, onClick = {
                if (chain != null && ltp != null && lot != null) {
                    val today = istFormat("yyyy-MM-dd", System.currentTimeMillis())
                    model.addTrade(TrendSetuPaper.Position(today, side, strike, chain.expiry, ltp, lot, null, "MANUAL", state.market.name))
                }
                close()
            }) { Text("Buy (paper)") }
        },
        dismissButton = { TextButton(onClick = close) { Text("Cancel") } }
    )
}

@Composable
private fun OrbCard(state: UiState, model: TrendStore) {
    val range = state.range ?: return
    val today = istFormat("yyyy-MM-dd", System.currentTimeMillis())
    // Levels from an earlier day are not shown.
    if (state.updatedAtMs == 0L || istFormat("yyyy-MM-dd", state.updatedAtMs) != today) return
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Opening range: ${money(range.low)} - ${money(range.high)}", fontWeight = FontWeight.Bold)
            val orb = state.breakout
            if (orb == null) {
                Text("Breakout abhi nahi (9:30 se 11:30).")
            } else {
                Text(
                    "${orb.side} breakout ${istFormat("HH:mm", orb.closedAtSec * 1000)} par: entry ${money(orb.close)}, SL ${money(orb.stop)}, target ${money(orb.target)}",
                    color = if (orb.side == "CE") Up else Down
                )
                val chain = state.chain
                val strike = (Math.round(orb.close / state.market.strikeStep) * state.market.strikeStep).toInt()
                val ltp = chain.premium(strike, orb.side)
                val lot = state.lotSize
                val taken = state.trades.any { it.exit == null || (it.date == today && it.tag == "ORB" && it.index == state.market.name) }
                val fresh = System.currentTimeMillis() / 1000 - orb.closedAtSec < 600
                if (fresh && !taken && chain != null && ltp != null && lot != null) {
                    Button(onClick = {
                        model.addTrade(TrendSetuPaper.Position(today, orb.side, strike, chain.expiry, ltp, lot, null, "ORB", state.market.name))
                    }) { Text("ORB paper trade: $strike ${orb.side} @ ${money(ltp)}") }
                }
            }
            Text("Sirf practice. Test me ORB ne paisa nahi kamaya.", style = MaterialTheme.typography.bodySmall, color = Down)
        }
    }
}

@Composable
private fun AlertCard(state: UiState) {
    val context = LocalContext.current
    var enabled by remember { mutableStateOf(AlertService.isEnabled(context)) }
    var denied by remember { mutableStateOf(false) }
    fun turnOn() {
        AlertService.setEnabled(context, true)
        enabled = true
        denied = false
        AlertService.startIfDue(context)
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) turnOn() else denied = true
    }
    // Opening the app on a market day restarts the alerts.
    LaunchedEffect(state.hasToken) { if (state.hasToken) AlertService.startIfDue(context) }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(if (enabled) "Alert CHALU" else "Alert band", fontWeight = FontWeight.Bold)
            Text("BUY CE/PE, stop-loss, target aur 3:10 par notification. Har market din app ek baar kholein.", style = MaterialTheme.typography.bodySmall)
            Button(onClick = {
                if (enabled) {
                    AlertService.stop(context)
                    enabled = false
                } else if (Build.VERSION.SDK_INT >= 33 &&
                    context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                ) {
                    permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    turnOn()
                }
            }) { Text(if (enabled) "Alert band karo" else "Alert chalu karo") }
            if (enabled) {
                Button(onClick = { AlertService.test(context) }) { Text("Test alert") }
                Button(onClick = {
                    context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")))
                }) { Text("Battery setting (Unrestricted karein)") }
            }
            if (denied) Text("Notification ki permission nahi mili. Phone settings me TrendSetu ko allow karein.", color = Down)
        }
    }
}

/** Last 75 five minute candles with EMA 9, EMA 21, CPR, R1, S1 and today's signals. */
@Composable
private fun Chart(state: UiState) {
    val bars = state.bars.takeLast(75)
    val closes = state.bars.map { it.close }
    val ema9 = TechnicalIndicatorEngine.calculateEmaSeries(closes, 9).takeLast(bars.size)
    val ema21 = TechnicalIndicatorEngine.calculateEmaSeries(closes, 21).takeLast(bars.size)
    val high = bars.maxOf { it.high }
    val low = bars.minOf { it.low }
    Canvas(Modifier.fillMaxWidth().height(260.dp)) {
        val step = size.width / bars.size
        val range = (high - low).coerceAtLeast(1.0)
        val pad = 14.dp.toPx()
        fun y(price: Double) = (pad + (high - price) / range * (size.height - 2 * pad)).toFloat()
        state.range?.let { o ->
            listOf(o.high, o.low).filter { it in low..high }
                .forEach { drawLine(Color.White, Offset(0f, y(it)), Offset(size.width, y(it)), strokeWidth = 2f) }
        }
        state.levels?.let { lv ->
            listOf(lv.cprTop to Color.Gray, lv.cprBottom to Color.Gray, lv.r1 to Down, lv.s1 to Up)
                .filter { it.first in low..high }
                .forEach { (price, color) -> drawLine(color.copy(alpha = 0.6f), Offset(0f, y(price)), Offset(size.width, y(price))) }
        }
        bars.forEachIndexed { i, b ->
            val x = step * i + step / 2
            val color = if (b.close >= b.open) Up else Down
            drawLine(color, Offset(x, y(b.high)), Offset(x, y(b.low)))
            val top = y(maxOf(b.open, b.close))
            drawRect(color, Offset(x - step * 0.35f, top), Size(step * 0.7f, (y(minOf(b.open, b.close)) - top).coerceAtLeast(1f)))
            state.markers.filter { it.barTime >= b.timestampSec && it.barTime < b.timestampSec + 300 }.forEach { m ->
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
        listOf(ema9 to Color(0xFF42A5F5), ema21 to Color(0xFFFFB300)).forEach { (series, color) ->
            for (i in 1 until series.size) {
                if (series[i - 1].isFinite() && series[i].isFinite()) {
                    drawLine(color, Offset(step * (i - 1) + step / 2, y(series[i - 1])), Offset(step * i + step / 2, y(series[i])), strokeWidth = 3f)
                }
            }
        }
    }
    Text("Neela EMA 9, peela EMA 21, safed opening range. Hara teer BUY CE, gulabi teer BUY PE.", style = MaterialTheme.typography.labelSmall)
}
