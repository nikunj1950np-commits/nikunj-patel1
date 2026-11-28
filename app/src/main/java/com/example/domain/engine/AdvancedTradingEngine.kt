package com.example.domain.engine

import com.example.domain.model.DataStatus
import com.example.domain.model.DerivativesChainSnapshot
import com.example.domain.model.FactorImpact
import com.example.domain.model.IndexQuote
import com.example.domain.model.IntradayTipAction
import com.example.domain.model.IntradayTipSignal
import com.example.domain.model.LiveMonitoredTrade
import com.example.domain.model.LiveTradeAlertEvent
import com.example.domain.model.LiveTradeHistoryAnalytics
import com.example.domain.model.LiveTradeStatus
import com.example.domain.model.MarketBreadthSummary
import com.example.domain.model.MarketUniverse
import com.example.domain.model.SignalStrengthTier
import com.example.domain.model.StockQuote
import com.example.domain.model.UniverseDetailedBreadth
import java.util.Locale
import kotlin.math.abs

/**
 * Core Quantitative Engine for the Advanced Trading Terminal Upgrade:
 * 1. Multi-Confirmation Intraday Tips Monitoring (NIFTY, BANKNIFTY, SENSEX, FINNIFTY, MIDCAP NIFTY + Liquid F&O Stocks)
 * 2. Live Trade Monitoring (Active P/L, Dynamic Trailing Stop Loss, Exit/Invalidation Alerts, Trade History Analytics)
 * 3. Detailed Market Breadth (% above VWAP/EMA9/EMA21, 52W Highs/Lows, Constituents)
 * 4. Official NSE F&O Symbol & Lot Size Registry
 */
object AdvancedTradingEngine {

    /**
     * Verified NSE F&O indices & major liquid F&O stocks with indicative NSE lot sizes.
     * Used for Options Chain availability checks and strike modal lot display.
     */
    val NSE_FNO_LOT_SIZES: Map<String, Int> = mapOf(
        "NIFTY" to 75,
        "BANKNIFTY" to 30,
        "FINNIFTY" to 65,
        "MIDCPNIFTY" to 120,
        "RELIANCE" to 500,
        "HDFCBANK" to 550,
        "ICICIBANK" to 700,
        "SBIN" to 750,
        "INFY" to 400,
        "TCS" to 175,
        "AXISBANK" to 625,
        "LT" to 150,
        "BHARTIARTL" to 475,
        "TATAMOTORS" to 550,
        "KOTAKBANK" to 400,
        "ITC" to 1600,
        "BAJFINANCE" to 125,
        "MARUTI" to 50,
        "M&M" to 350,
        "SUNPHARMA" to 350,
        "TATASTEEL" to 5500,
        "HCLTECH" to 350,
        "WIPRO" to 3000,
        "NTPC" to 1500,
        "ONGC" to 1925,
        "ADANIPORTS" to 400,
        "ADANIENT" to 300,
        "HAL" to 150,
        "BEL" to 2850,
        "DLF" to 825,
        "TRENT" to 100,
        "BANKBARODA" to 2925,
        "PNB" to 8000,
        "INDUSINDBK" to 500,
        "TECHM" to 600,
        "TITAN" to 175,
        "ULTRACEMCO" to 50,
        "JSWSTEEL" to 675,
        "HINDALCO" to 1400,
        "COALINDIA" to 2100,
        "POWERGRID" to 3600,
        "DRREDDY" to 625,
        "CIPLA" to 325,
        "BAJAJFINSV" to 500,
        "ASIANPAINT" to 250,
        "BHEL" to 2625,
        "IOC" to 4875,
        "BPCL" to 1800
    )

    val TOP_FNO_LIQUID_STOCKS: List<String> = listOf(
        "RELIANCE.NS", "HDFCBANK.NS", "ICICIBANK.NS", "SBIN.NS", "INFY.NS",
        "TCS.NS", "AXISBANK.NS", "LT.NS", "BHARTIARTL.NS", "TATAMOTORS.NS",
        "KOTAKBANK.NS", "BAJFINANCE.NS", "MARUTI.NS", "TATASTEEL.NS", "SUNPHARMA.NS",
        "HAL.NS", "BEL.NS", "DLF.NS", "ADANIPORTS.NS", "HCLTECH.NS"
    )

    fun toNseFnOSymbol(symbol: String): Pair<String, Boolean>? {
        val u = symbol.trim().uppercase(Locale.US)
        return when (u) {
            "^NSEI", "NIFTY", "NIFTY 50", "NIFTY50" -> "NIFTY" to true
            "^NSEBANK", "BANKNIFTY", "BANK NIFTY" -> "BANKNIFTY" to true
            "^CNXFIN", "FINNIFTY", "NIFTY FIN SERVICE" -> "FINNIFTY" to true
            "^NSEMDCP50", "MIDCPNIFTY", "MIDCAP NIFTY" -> "MIDCPNIFTY" to true
            else -> {
                val base = u.removeSuffix(".NS").removeSuffix(".BO")
                if (NSE_FNO_LOT_SIZES.containsKey(base)) base to false else null
            }
        }
    }

    // =========================================================================
    // 2. ADVANCED INTRADAY TIPS MONITORING ENGINE
    // =========================================================================

    fun generateIntradayTips(
        indices: Map<String, IndexQuote>,
        indexDailyBars: Map<String, List<OhlcvBar>>,
        stockQuotes: Map<String, StockQuote>,
        breadthByUniverse: Map<MarketUniverse, MarketBreadthSummary>,
        niftyDerivatives: DerivativesChainSnapshot?,
        bankNiftyDerivatives: DerivativesChainSnapshot?,
        nowEpochMs: Long = System.currentTimeMillis()
    ): List<IntradayTipSignal> {
        val results = mutableListOf<IntradayTipSignal>()

        val monitoredIndices = listOf(
            Triple("^NSEI", "NIFTY 50", niftyDerivatives),
            Triple("^NSEBANK", "BANK NIFTY", bankNiftyDerivatives),
            Triple("^BSESN", "SENSEX", null),
            Triple("^CNXFIN", "FINNIFTY", null),
            Triple("^NSEMDCP50", "MIDCAP NIFTY", null)
        )

        val niftyBreadth = breadthByUniverse[MarketUniverse.NIFTY_50]
        val bankBreadth = breadthByUniverse[MarketUniverse.BANK_NIFTY]
        val sensexBreadth = breadthByUniverse[MarketUniverse.SENSEX_30]

        for ((sym, name, deriv) in monitoredIndices) {
            val idxQuote = indices[sym] ?: continue
            val spot = idxQuote.price ?: continue
            if (spot <= 0.0) continue
            val bars = indexDailyBars[sym].orEmpty()
            val univBreadth = when (sym) {
                "^NSEBANK", "^CNXFIN" -> bankBreadth ?: niftyBreadth
                "^BSESN" -> sensexBreadth ?: niftyBreadth
                else -> niftyBreadth
            }
            results += evaluateIndexTip(
                symbol = sym,
                displayName = name,
                quote = idxQuote,
                bars = bars,
                breadth = univBreadth,
                derivatives = deriv,
                nowEpochMs = nowEpochMs
            )
        }

        // Evaluate liquid F&O stocks
        for (sym in TOP_FNO_LIQUID_STOCKS) {
            val stock = stockQuotes[sym] ?: continue
            results += evaluateStockTip(
                stock = stock,
                marketBreadth = niftyBreadth,
                nowEpochMs = nowEpochMs
            )
        }

        // Prioritize actionable BUY/SELL signals first, then highest strength score
        return results.sortedWith(
            compareByDescending<IntradayTipSignal> { it.action != IntradayTipAction.WAIT }
                .thenByDescending { it.isIndex }
                .thenByDescending { it.strengthScore }
        )
    }

    private fun evaluateIndexTip(
        symbol: String,
        displayName: String,
        quote: IndexQuote,
        bars: List<OhlcvBar>,
        breadth: MarketBreadthSummary?,
        derivatives: DerivativesChainSnapshot?,
        nowEpochMs: Long
    ): IntradayTipSignal {
        val spot = quote.price ?: 0.0
        val prevClose = quote.previousClose ?: spot
        val closes = bars.map { it.close }
        val ema9 = TechnicalIndicatorEngine.calculateEma(closes, 9)
        val ema21 = TechnicalIndicatorEngine.calculateEma(closes, 21)
        val rsi = TechnicalIndicatorEngine.calculateRsi(closes, 14)
        val macd = TechnicalIndicatorEngine.calculateMacd(closes)
        val supertrend = TechnicalIndicatorEngine.calculateSupertrend(bars, 10, 3.0)
        val stBullish = supertrend.isBullish.lastOrNull()
        val stLevel = supertrend.values.lastOrNull()?.takeIf { !it.isNaN() }
        val vwapProxy = TechnicalIndicatorEngine.calculateVwap(bars.takeLast(5))
            ?: if (quote.dayHigh != null && quote.dayLow != null) (quote.dayHigh + quote.dayLow + spot) / 3.0 else null

        val prevBar = if (bars.size >= 2) bars[bars.size - 2] else null
        val pdh = prevBar?.high
        val pdl = prevBar?.low

        val dayHigh = quote.dayHigh ?: spot
        val dayLow = quote.dayLow ?: spot
        val dayMid = (dayHigh + dayLow) / 2.0
        val orbBullish = spot > prevClose && spot >= dayHigh - (dayHigh - dayLow) * 0.25 && dayHigh > dayLow
        val orbBearish = spot < prevClose && spot <= dayLow + (dayHigh - dayLow) * 0.25 && dayHigh > dayLow

        val (supports, resistances) = MarketDecisionEngine.computeSupportResistanceLevels(bars, spot)

        val bullConfirmations = mutableListOf<String>()
        val bearConfirmations = mutableListOf<String>()

        if (ema9 != null && ema21 != null) {
            if (ema9 > ema21) bullConfirmations += "EMA 9 (${fmt2(ema9)}) > EMA 21 (${fmt2(ema21)})"
            else if (ema9 < ema21) bearConfirmations += "EMA 9 (${fmt2(ema9)}) < EMA 21 (${fmt2(ema21)})"
        }
        if (vwapProxy != null) {
            if (spot > vwapProxy) bullConfirmations += "Price above VWAP (${fmt2(vwapProxy)})"
            else if (spot < vwapProxy) bearConfirmations += "Price below VWAP (${fmt2(vwapProxy)})"
        }
        if (rsi != null) {
            if (rsi in 55.0..78.0) bullConfirmations += "RSI 14 bullish momentum (${fmt1(rsi)})"
            else if (rsi in 22.0..45.0) bearConfirmations += "RSI 14 bearish momentum (${fmt1(rsi)})"
        }
        if (macd != null) {
            if (macd.histogram > 0.0 && macd.macd > macd.signal) bullConfirmations += "MACD bullish (${fmtSigned(macd.histogram)})"
            else if (macd.histogram < 0.0 && macd.macd < macd.signal) bearConfirmations += "MACD bearish (${fmtSigned(macd.histogram)})"
        }
        if (stBullish != null && stLevel != null) {
            if (stBullish) bullConfirmations += "Supertrend(10,3) BUY above ${fmt2(stLevel)}"
            else bearConfirmations += "Supertrend(10,3) SELL below ${fmt2(stLevel)}"
        }
        if (pdh != null && spot > pdh) bullConfirmations += "Above Previous Day High (${fmt2(pdh)})"
        if (pdl != null && spot < pdl) bearConfirmations += "Below Previous Day Low (${fmt2(pdl)})"
        if (orbBullish) bullConfirmations += "Opening Range / Upper-Quartile Breakout"
        if (orbBearish) bearConfirmations += "Opening Range / Lower-Quartile Breakdown"

        if (breadth != null && breadth.trackedCount > 0) {
            if (breadth.advancingPct >= 60.0) bullConfirmations += "Market Breadth bullish (${breadth.advancing} UP / ${breadth.declining} DN)"
            else if (breadth.decliningPct >= 60.0) bearConfirmations += "Market Breadth bearish (${breadth.declining} DN / ${breadth.advancing} UP)"
        }
        val pcr = derivatives?.pcr
        val putChg = derivatives?.putWritingChange ?: 0L
        val callChg = derivatives?.callWritingChange ?: 0L
        if (pcr != null) {
            if (pcr >= 1.05 && putChg >= callChg) bullConfirmations += "PCR ${fmt2(pcr)} with stronger Put writing"
            else if (pcr <= 0.85 && callChg > putChg) bearConfirmations += "PCR ${fmt2(pcr)} with aggressive Call writing"
        }

        // Strict multi-confirmation & anti-conflict / anti-sideways rules:
        // Never fire from a single indicator; require >= 4 aligned confirmations & dominant direction.
        val isSideways = abs(quote.changePercent ?: 0.0) < 0.22 && abs(bullConfirmations.size - bearConfirmations.size) <= 1
        val emaVwapBull = (ema9 != null && ema21 != null && ema9 > ema21) && (vwapProxy != null && spot > vwapProxy)
        val emaVwapBear = (ema9 != null && ema21 != null && ema9 < ema21) && (vwapProxy != null && spot < vwapProxy)

        val action: IntradayTipAction
        val confirmations: List<String>
        val conflicts: List<String>
        when {
            !isSideways && emaVwapBull && bullConfirmations.size >= 4 && bullConfirmations.size >= bearConfirmations.size + 2 -> {
                action = IntradayTipAction.BUY_CE
                confirmations = bullConfirmations
                conflicts = bearConfirmations
            }
            !isSideways && emaVwapBear && bearConfirmations.size >= 4 && bearConfirmations.size >= bullConfirmations.size + 2 -> {
                action = IntradayTipAction.BUY_PE
                confirmations = bearConfirmations
                conflicts = bullConfirmations
            }
            else -> {
                action = IntradayTipAction.WAIT
                confirmations = if (bullConfirmations.size >= bearConfirmations.size) bullConfirmations else bearConfirmations
                conflicts = buildList {
                    if (isSideways) add("Sideways/choppy index action (${fmtSigned(quote.changePercent ?: 0.0)}%) — avoiding low-edge trade.")
                    addAll(if (bullConfirmations.size >= bearConfirmations.size) bearConfirmations else bullConfirmations)
                    if (bullConfirmations.size < 4 && bearConfirmations.size < 4) {
                        add("Fewer than 4 multi-indicator confirmations aligned (single-indicator signals blocked).")
                    }
                }
            }
        }

        val atr = bars.takeLast(14).map { it.high - it.low }.takeIf { it.isNotEmpty() }?.average()
            ?: (spot * 0.008)
        val riskUnit = (atr * 0.55).coerceAtLeast(spot * 0.0035)

        val (entryLow, entryHigh, sl, t1, t2, t3, rr) = computeTradeLevels(
            action = action,
            price = spot,
            riskUnit = riskUnit,
            nearestSupport = supports.firstOrNull(),
            nearestResistance = resistances.firstOrNull()
        )

        val strengthScore = computeStrengthScore(action, confirmations.size, conflicts.size)
        val tier = when {
            action != IntradayTipAction.WAIT && strengthScore >= 75 -> SignalStrengthTier.HIGH
            action != IntradayTipAction.WAIT && strengthScore >= 55 -> SignalStrengthTier.MODERATE
            else -> SignalStrengthTier.WEAK
        }

        val stText = if (stLevel != null && stBullish != null) {
            "${if (stBullish) "Bullish" else "Bearish"} (${fmt2(stLevel)})"
        } else "Insufficient bars"

        val orbText = when {
            orbBullish -> "Bullish Breakout (Day H ${fmt2(dayHigh)})"
            orbBearish -> "Bearish Breakdown (Day L ${fmt2(dayLow)})"
            else -> "Inside Range (Mid ${fmt2(dayMid)})"
        }

        val pdhPdlText = if (pdh != null && pdl != null) "PDH ${fmt2(pdh)} | PDL ${fmt2(pdl)}" else "PDH/PDL unavailable"
        val oiText = if (pcr != null) {
            "PCR ${fmt2(pcr)} • MaxPain ${derivatives?.maxPainStrike?.let { fmt0(it) } ?: "—"}"
        } else {
            "NSE F&O OI unavailable (mobile IP / broker feed needed)"
        }

        val cancelList = when (action) {
            IntradayTipAction.BUY_CE -> listOf(
                "Cancel if 5m/15m candle closes below VWAP (${vwapProxy?.let { fmt2(it) } ?: "—"})",
                "Cancel if EMA 9 crosses below EMA 21 or Stop Loss ${sl?.let { fmt2(it) } ?: "—"} breaks",
                "Cancel if Call writing surges sharply above spot resistance"
            )
            IntradayTipAction.BUY_PE -> listOf(
                "Cancel if 5m/15m candle reclaims VWAP (${vwapProxy?.let { fmt2(it) } ?: "—"})",
                "Cancel if EMA 9 crosses above EMA 21 or Stop Loss ${sl?.let { fmt2(it) } ?: "—"} breaks",
                "Cancel if Put writing builds sharply below spot support"
            )
            else -> listOf(
                "Wait for >=4 aligned confirmations (EMA 9/21 + VWAP + RSI + MACD/Supertrend/Breadth)"
            )
        }

        val safeStatus = MarketSessionEngine.sanitizeStatusForSymbol(symbol, quote.dataStatus, nowEpochMs)

        return IntradayTipSignal(
            id = "TIP_${symbol}_${nowEpochMs / 60_000L}",
            symbol = symbol,
            displayName = displayName,
            isIndex = true,
            action = action,
            currentPrice = spot,
            entryZoneLow = entryLow,
            entryZoneHigh = entryHigh,
            stopLoss = sl,
            target1 = t1,
            target2 = t2,
            target3 = t3,
            riskRewardRatio = rr,
            strengthScore = strengthScore,
            strengthTier = tier,
            confirmationIndicators = confirmations,
            conflictingIndicators = conflicts,
            supertrendSummary = stText,
            orbSummary = orbText,
            pdhPdlSummary = pdhPdlText,
            oiPcrSummary = oiText,
            signalTimestampEpochMs = nowEpochMs,
            dataTimestampEpochMs = quote.lastUpdatedEpochMs,
            validityNote = if (action == IntradayTipAction.WAIT) {
                "Monitoring — no valid entry until multi-indicator confluence aligns."
            } else {
                "Valid for current intraday session (until 15:15 IST) while price respects Entry Zone & VWAP."
            },
            cancellationConditions = cancelList,
            dataStatus = safeStatus,
            source = quote.source
        )
    }

    private fun evaluateStockTip(
        stock: StockQuote,
        marketBreadth: MarketBreadthSummary?,
        nowEpochMs: Long
    ): IntradayTipSignal {
        val t = stock.technicals
        val price = stock.price
        val bull = mutableListOf<String>()
        val bear = mutableListOf<String>()

        if (t.ema9 != null && t.ema21 != null) {
            if (t.ema9 > t.ema21) bull += if (t.isEma921BullishCross) "Fresh EMA 9/21 Bullish Crossover" else "EMA 9 > EMA 21"
            else if (t.ema9 < t.ema21) bear += if (t.isEma921BearishCross) "Fresh EMA 9/21 Bearish Crossover" else "EMA 9 < EMA 21"
        }
        if (t.vwap != null) {
            if (price > t.vwap) bull += "Above VWAP (₹${fmt2(t.vwap)})"
            else if (price < t.vwap) bear += "Below VWAP (₹${fmt2(t.vwap)})"
        }
        if (t.rsi14 != null) {
            if (t.rsi14 in 55.0..78.0) bull += "RSI 14 Bullish (${fmt1(t.rsi14)})"
            else if (t.rsi14 in 22.0..45.0) bear += "RSI 14 Bearish (${fmt1(t.rsi14)})"
        }
        if (t.macdLine != null && t.macdSignal != null && t.macdHistogram != null) {
            if (t.macdHistogram > 0.0 && t.macdLine > t.macdSignal) bull += "MACD Bullish (${fmtSigned(t.macdHistogram)})"
            else if (t.macdHistogram < 0.0 && t.macdLine < t.macdSignal) bear += "MACD Bearish (${fmtSigned(t.macdHistogram)})"
        }
        val volBreakout = (t.relativeVolume ?: 0.0) >= 1.35
        if (volBreakout) {
            if (stock.changePercent > 0.4) bull += "Volume Breakout (${fmt2(t.relativeVolume!!)}x avg)"
            else if (stock.changePercent < -0.4) bear += "High-Volume Breakdown (${fmt2(t.relativeVolume!!)}x avg)"
        }
        val range = (stock.dayHigh - stock.dayLow).coerceAtLeast(0.01)
        val posInRange = (price - stock.dayLow) / range
        if (posInRange >= 0.78 && stock.changePercent > 0.5) bull += "Opening Range / Day-High Breakout"
        else if (posInRange <= 0.22 && stock.changePercent < -0.5) bear += "Opening Range / Day-Low Breakdown"

        if (marketBreadth != null && marketBreadth.trackedCount > 0) {
            if (marketBreadth.advancingPct >= 58.0 && stock.changePercent > 0.0) bull += "Aligned with positive Market Breadth"
            else if (marketBreadth.decliningPct >= 58.0 && stock.changePercent < 0.0) bear += "Aligned with negative Market Breadth"
        }

        val isSideways = abs(stock.changePercent) < 0.35 && abs(bull.size - bear.size) <= 1
        val emaVwapBull = (t.ema9 != null && t.ema21 != null && t.ema9 > t.ema21) && (t.vwap != null && price > t.vwap)
        val emaVwapBear = (t.ema9 != null && t.ema21 != null && t.ema9 < t.ema21) && (t.vwap != null && price < t.vwap)

        val action: IntradayTipAction
        val confirmations: List<String>
        val conflicts: List<String>
        when {
            !isSideways && emaVwapBull && bull.size >= 4 && bull.size >= bear.size + 2 -> {
                action = IntradayTipAction.BUY_STOCK
                confirmations = bull
                conflicts = bear
            }
            !isSideways && emaVwapBear && bear.size >= 4 && bear.size >= bull.size + 2 -> {
                action = IntradayTipAction.SELL_STOCK
                confirmations = bear
                conflicts = bull
            }
            else -> {
                action = IntradayTipAction.WAIT
                confirmations = if (bull.size >= bear.size) bull else bear
                conflicts = buildList {
                    if (isSideways) add("Sideways consolidation (${fmtSigned(stock.changePercent)}%) — no forced entry.")
                    addAll(if (bull.size >= bear.size) bear else bull)
                    if (bull.size < 4 && bear.size < 4) add("Requires >=4 confirming indicators.")
                }
            }
        }

        val riskUnit = ((stock.dayHigh - stock.dayLow) * 0.45).coerceAtLeast(price * 0.008)
        val (entryLow, entryHigh, sl, t1, t2, t3, rr) = computeTradeLevels(
            action = action,
            price = price,
            riskUnit = riskUnit,
            nearestSupport = stock.dayLow.takeIf { it > 0.0 && it < price },
            nearestResistance = stock.dayHigh.takeIf { it > price }
        )

        val strengthScore = computeStrengthScore(action, confirmations.size, conflicts.size)
        val tier = when {
            action != IntradayTipAction.WAIT && strengthScore >= 75 -> SignalStrengthTier.HIGH
            action != IntradayTipAction.WAIT && strengthScore >= 55 -> SignalStrengthTier.MODERATE
            else -> SignalStrengthTier.WEAK
        }

        val safeStatus = MarketSessionEngine.sanitizeStatusForSymbol(stock.symbol, stock.dataStatus, nowEpochMs)
        val lot = NSE_FNO_LOT_SIZES[stock.shortSymbol]

        return IntradayTipSignal(
            id = "TIP_${stock.symbol}_${nowEpochMs / 60_000L}",
            symbol = stock.symbol,
            displayName = "${stock.shortSymbol} (${stock.primarySector.shortName})",
            isIndex = false,
            action = action,
            currentPrice = price,
            entryZoneLow = entryLow,
            entryZoneHigh = entryHigh,
            stopLoss = sl,
            target1 = t1,
            target2 = t2,
            target3 = t3,
            riskRewardRatio = rr,
            strengthScore = strengthScore,
            strengthTier = tier,
            confirmationIndicators = confirmations,
            conflictingIndicators = conflicts,
            supertrendSummary = if (emaVwapBull) "Trend Bullish (EMA+VWAP)" else if (emaVwapBear) "Trend Bearish (EMA+VWAP)" else "Neutral",
            orbSummary = "Day H ₹${fmt2(stock.dayHigh)} • Day L ₹${fmt2(stock.dayLow)}",
            pdhPdlSummary = "Prev Close ₹${fmt2(stock.previousClose)}",
            oiPcrSummary = if (lot != null) "NSE F&O Lot: $lot • Tap stock -> Options tab for live chain" else "Cash Equity",
            signalTimestampEpochMs = nowEpochMs,
            dataTimestampEpochMs = stock.lastUpdatedEpochMs,
            validityNote = if (action == IntradayTipAction.WAIT) {
                "WAIT — monitoring for breakout + volume + EMA/VWAP alignment."
            } else {
                "Intraday F&O setup valid until 15:15 IST if price stays aligned with VWAP & Stop Loss."
            },
            cancellationConditions = when (action) {
                IntradayTipAction.BUY_STOCK -> listOf(
                    "Invalidated below VWAP (₹${t.vwap?.let { fmt2(it) } ?: "—"}) or Stop Loss ₹${sl?.let { fmt2(it) } ?: "—"}",
                    "Cancel if EMA 9 reverses below EMA 21 on 5m/15m"
                )
                IntradayTipAction.SELL_STOCK -> listOf(
                    "Invalidated above VWAP (₹${t.vwap?.let { fmt2(it) } ?: "—"}) or Stop Loss ₹${sl?.let { fmt2(it) } ?: "—"}",
                    "Cancel if EMA 9 reverses above EMA 21 on 5m/15m"
                )
                else -> listOf("Wait for clean multi-indicator breakout confirmation.")
            },
            dataStatus = safeStatus,
            source = stock.source
        )
    }

    private data class TradeLevels(
        val entryLow: Double?,
        val entryHigh: Double?,
        val stopLoss: Double?,
        val target1: Double?,
        val target2: Double?,
        val target3: Double?,
        val rr: String
    )

    private fun computeTradeLevels(
        action: IntradayTipAction,
        price: Double,
        riskUnit: Double,
        nearestSupport: Double?,
        nearestResistance: Double?
    ): TradeLevels {
        return when (action) {
            IntradayTipAction.BUY_CE, IntradayTipAction.BUY_STOCK -> {
                val sl = nearestSupport?.takeIf { it < price && (price - it) <= riskUnit * 1.6 && (price - it) >= riskUnit * 0.45 }
                    ?: (price - riskUnit)
                val risk = (price - sl).coerceAtLeast(0.5)
                TradeLevels(
                    entryLow = price - risk * 0.15,
                    entryHigh = price + risk * 0.15,
                    stopLoss = sl,
                    target1 = price + risk * 1.2,
                    target2 = price + risk * 2.0,
                    target3 = price + risk * 3.0,
                    rr = "1 : 2.0 (T3 1:3)"
                )
            }
            IntradayTipAction.BUY_PE, IntradayTipAction.SELL_STOCK -> {
                val sl = nearestResistance?.takeIf { it > price && (it - price) <= riskUnit * 1.6 && (it - price) >= riskUnit * 0.45 }
                    ?: (price + riskUnit)
                val risk = (sl - price).coerceAtLeast(0.5)
                TradeLevels(
                    entryLow = price - risk * 0.15,
                    entryHigh = price + risk * 0.15,
                    stopLoss = sl,
                    target1 = price - risk * 1.2,
                    target2 = price - risk * 2.0,
                    target3 = price - risk * 3.0,
                    rr = "1 : 2.0 (T3 1:3)"
                )
            }
            IntradayTipAction.WAIT -> TradeLevels(null, null, null, null, null, null, "—")
        }
    }

    private fun computeStrengthScore(action: IntradayTipAction, confirmCount: Int, conflictCount: Int): Int {
        if (action == IntradayTipAction.WAIT) {
            return (30 + confirmCount * 7 - conflictCount * 8).coerceIn(10, 49)
        }
        return (48 + confirmCount * 9 - conflictCount * 6).coerceIn(55, 96)
    }

    // =========================================================================
    // 3. LIVE TRADE MONITORING EVALUATOR (P/L, Trailing SL, Real Alerts, Analytics)
    // =========================================================================

    data class LiveTradeEvaluationResult(
        val updatedTrade: LiveMonitoredTrade,
        val alertEvent: LiveTradeAlertEvent?
    )

    fun evaluateActiveTrade(
        trade: LiveMonitoredTrade,
        livePrice: Double?,
        stockQuote: StockQuote?,
        derivatives: DerivativesChainSnapshot?,
        nowEpochMs: Long = System.currentTimeMillis()
    ): LiveTradeEvaluationResult {
        if (!trade.isActive || livePrice == null || livePrice <= 0.0) {
            return LiveTradeEvaluationResult(trade, null)
        }

        val isBull = trade.isBullishDirection
        val pnlPoints = if (isBull) livePrice - trade.entryPrice else trade.entryPrice - livePrice
        val pnlPct = if (trade.entryPrice > 0.0) (pnlPoints / trade.entryPrice) * 100.0 else 0.0

        var newTrailingSl = trade.trailingStopLoss
        var newStatus = trade.status
        var statusReason = trade.statusReason
        var exitPrice = trade.exitPrice
        var closedAt = trade.closedAtEpochMs
        var alertTitle: String? = null
        var alertMsg: String? = null
        var alertSeverity = FactorImpact.NEUTRAL

        // Dynamic Trailing Stop Loss progression:
        // At Target 1 -> move Trailing SL to Entry (breakeven)
        // At Target 2 -> move Trailing SL to Target 1 (lock profit)
        if (isBull) {
            when {
                livePrice <= trade.initialStopLoss -> {
                    newStatus = LiveTradeStatus.STOP_LOSS_HIT
                    exitPrice = livePrice
                    closedAt = nowEpochMs
                    statusReason = "Stop Loss hit at ${fmt2(livePrice)} (SL ${fmt2(trade.initialStopLoss)})."
                    alertTitle = "STOP LOSS HIT: ${trade.displayName}"
                    alertMsg = statusReason
                    alertSeverity = FactorImpact.NEGATIVE
                }
                livePrice <= trade.trailingStopLoss && trade.trailingStopLoss > trade.initialStopLoss -> {
                    newStatus = LiveTradeStatus.TRAILING_SL_HIT
                    exitPrice = livePrice
                    closedAt = nowEpochMs
                    statusReason = "Trailing Stop Loss triggered at ${fmt2(livePrice)} — protected gains."
                    alertTitle = "TRAILING SL EXIT: ${trade.displayName}"
                    alertMsg = statusReason
                    alertSeverity = FactorImpact.NEUTRAL
                }
                livePrice >= trade.target3 -> {
                    newStatus = LiveTradeStatus.TARGET_3_HIT
                    exitPrice = livePrice
                    closedAt = nowEpochMs
                    newTrailingSl = maxOf(newTrailingSl, trade.target2)
                    statusReason = "Target 3 (${fmt2(trade.target3)}) achieved at ${fmt2(livePrice)}!"
                    alertTitle = "TARGET 3 REACHED: ${trade.displayName}"
                    alertMsg = statusReason
                    alertSeverity = FactorImpact.POSITIVE
                }
                livePrice >= trade.target2 && trade.status != LiveTradeStatus.TARGET_2_HIT -> {
                    newStatus = LiveTradeStatus.TARGET_2_HIT
                    newTrailingSl = maxOf(newTrailingSl, trade.target1)
                    statusReason = "Target 2 reached — Trailing SL raised to Target 1 (${fmt2(newTrailingSl)})."
                    alertTitle = "TARGET 2 REACHED: ${trade.displayName}"
                    alertMsg = statusReason
                    alertSeverity = FactorImpact.POSITIVE
                }
                livePrice >= trade.target1 && trade.status == LiveTradeStatus.ACTIVE -> {
                    newStatus = LiveTradeStatus.TARGET_1_HIT
                    newTrailingSl = maxOf(newTrailingSl, trade.entryPrice)
                    statusReason = "Target 1 reached — Trailing SL moved to breakeven (${fmt2(newTrailingSl)})."
                    alertTitle = "TARGET 1 REACHED: ${trade.displayName}"
                    alertMsg = statusReason
                    alertSeverity = FactorImpact.POSITIVE
                }
            }
        } else {
            when {
                livePrice >= trade.initialStopLoss -> {
                    newStatus = LiveTradeStatus.STOP_LOSS_HIT
                    exitPrice = livePrice
                    closedAt = nowEpochMs
                    statusReason = "Stop Loss hit at ${fmt2(livePrice)} (SL ${fmt2(trade.initialStopLoss)})."
                    alertTitle = "STOP LOSS HIT: ${trade.displayName}"
                    alertMsg = statusReason
                    alertSeverity = FactorImpact.NEGATIVE
                }
                livePrice >= trade.trailingStopLoss && trade.trailingStopLoss < trade.initialStopLoss -> {
                    newStatus = LiveTradeStatus.TRAILING_SL_HIT
                    exitPrice = livePrice
                    closedAt = nowEpochMs
                    statusReason = "Trailing Stop Loss triggered at ${fmt2(livePrice)}."
                    alertTitle = "TRAILING SL EXIT: ${trade.displayName}"
                    alertMsg = statusReason
                    alertSeverity = FactorImpact.NEUTRAL
                }
                livePrice <= trade.target3 -> {
                    newStatus = LiveTradeStatus.TARGET_3_HIT
                    exitPrice = livePrice
                    closedAt = nowEpochMs
                    newTrailingSl = minOf(newTrailingSl, trade.target2)
                    statusReason = "Target 3 (${fmt2(trade.target3)}) achieved at ${fmt2(livePrice)}!"
                    alertTitle = "TARGET 3 REACHED: ${trade.displayName}"
                    alertMsg = statusReason
                    alertSeverity = FactorImpact.POSITIVE
                }
                livePrice <= trade.target2 && trade.status != LiveTradeStatus.TARGET_2_HIT -> {
                    newStatus = LiveTradeStatus.TARGET_2_HIT
                    newTrailingSl = minOf(newTrailingSl, trade.target1)
                    statusReason = "Target 2 reached — Trailing SL lowered to Target 1 (${fmt2(newTrailingSl)})."
                    alertTitle = "TARGET 2 REACHED: ${trade.displayName}"
                    alertMsg = statusReason
                    alertSeverity = FactorImpact.POSITIVE
                }
                livePrice <= trade.target1 && trade.status == LiveTradeStatus.ACTIVE -> {
                    newStatus = LiveTradeStatus.TARGET_1_HIT
                    newTrailingSl = minOf(newTrailingSl, trade.entryPrice)
                    statusReason = "Target 1 reached — Trailing SL moved to breakeven (${fmt2(newTrailingSl)})."
                    alertTitle = "TARGET 1 REACHED: ${trade.displayName}"
                    alertMsg = statusReason
                    alertSeverity = FactorImpact.POSITIVE
                }
            }
        }

        // Check live technical invalidation / reversal warnings (EMA flip, VWAP break, Volume surge, OI shift)
        var strengthDelta = 0
        val tech = stockQuote?.technicals
        if (alertMsg == null && tech != null) {
            if (isBull && tech.isEma921BearishCross) {
                strengthDelta -= 25
                alertTitle = "EMA REVERSAL ALERT: ${trade.displayName}"
                alertMsg = "EMA 9 crossed below EMA 21 while long trade active — tighten SL or consider exit."
                alertSeverity = FactorImpact.NEGATIVE
            } else if (!isBull && tech.isEma921BullishCross) {
                strengthDelta -= 25
                alertTitle = "EMA REVERSAL ALERT: ${trade.displayName}"
                alertMsg = "EMA 9 crossed above EMA 21 while short trade active — tighten SL or consider exit."
                alertSeverity = FactorImpact.NEGATIVE
            } else if (isBull && tech.vwap != null && livePrice < tech.vwap && pnlPct < 0.0) {
                strengthDelta -= 15
                alertTitle = "VWAP BREAKDOWN: ${trade.displayName}"
                alertMsg = "Price (${fmt2(livePrice)}) broke below VWAP (${fmt2(tech.vwap)}) — momentum weakening."
                alertSeverity = FactorImpact.NEGATIVE
            } else if (!isBull && tech.vwap != null && livePrice > tech.vwap && pnlPct < 0.0) {
                strengthDelta -= 15
                alertTitle = "VWAP BREAKOUT AGAINST SHORT: ${trade.displayName}"
                alertMsg = "Price (${fmt2(livePrice)}) reclaimed VWAP (${fmt2(tech.vwap)}) — short setup weakening."
                alertSeverity = FactorImpact.NEGATIVE
            } else if ((tech.relativeVolume ?: 0.0) >= 2.0) {
                strengthDelta += if (pnlPct >= 0.0) 10 else -12
                alertTitle = "VOLUME SPIKE: ${trade.displayName}"
                alertMsg = "Volume spiked to ${fmt2(tech.relativeVolume!!)}x average at ${fmt2(livePrice)}."
                alertSeverity = if (pnlPct >= 0.0) FactorImpact.POSITIVE else FactorImpact.NEGATIVE
            }
        }

        if (alertMsg == null && derivatives?.pcr != null) {
            val pcr = derivatives.pcr
            if (isBull && pcr < 0.78) {
                strengthDelta -= 12
                alertTitle = "OI / PCR SHIFT: ${trade.displayName}"
                alertMsg = "PCR dropped to ${fmt2(pcr)} (heavy Call writing) — monitor long position closely."
                alertSeverity = FactorImpact.NEGATIVE
            } else if (!isBull && pcr > 1.22) {
                strengthDelta -= 12
                alertTitle = "OI / PCR SHIFT: ${trade.displayName}"
                alertMsg = "PCR jumped to ${fmt2(pcr)} (strong Put writing) — monitor short position closely."
                alertSeverity = FactorImpact.NEGATIVE
            }
        }

        val updatedStrength = (trade.entryStrengthScore + (pnlPct * 5).toInt() + strengthDelta).coerceIn(10, 99)
        val alertEvent = if (alertTitle != null && alertMsg != null && alertMsg != trade.lastAlertMessage) {
            LiveTradeAlertEvent(
                tradeId = trade.id,
                symbol = trade.symbol,
                displayName = trade.displayName,
                title = alertTitle,
                message = alertMsg,
                severity = alertSeverity,
                timestampEpochMs = nowEpochMs
            )
        } else null

        val updated = trade.copy(
            currentPrice = livePrice,
            trailingStopLoss = newTrailingSl,
            unrealizedPnlPoints = pnlPoints,
            unrealizedPnlPct = pnlPct,
            currentStrengthScore = updatedStrength,
            status = newStatus,
            statusReason = statusReason,
            exitPrice = exitPrice,
            lastAlertMessage = alertMsg ?: trade.lastAlertMessage,
            updatedAtEpochMs = nowEpochMs,
            closedAtEpochMs = closedAt
        )
        return LiveTradeEvaluationResult(updated, alertEvent)
    }

    fun computeLiveTradeHistoryAnalytics(trades: List<LiveMonitoredTrade>): LiveTradeHistoryAnalytics {
        val active = trades.filter { it.isActive }
        val completed = trades.filter { !it.isActive }.sortedBy { it.closedAtEpochMs ?: it.updatedAtEpochMs }
        if (completed.isEmpty()) {
            return LiveTradeHistoryAnalytics(
                activeCount = active.size,
                completedCount = 0,
                winningCount = 0,
                losingCount = 0,
                winRatePct = 0.0,
                averageRiskReward = null,
                maxDrawdownPct = 0.0,
                totalRealizedPct = 0.0
            )
        }
        val wins = completed.count { it.unrealizedPnlPct > 0.0 }
        val losses = completed.count { it.unrealizedPnlPct < 0.0 }
        val winRate = (wins.toDouble() / completed.size.toDouble()) * 100.0

        val rMultiples = completed.mapNotNull { t ->
            val risk = abs(t.entryPrice - t.initialStopLoss)
            if (risk > 0.0) t.unrealizedPnlPoints / risk else null
        }
        val avgRR = rMultiples.takeIf { it.isNotEmpty() }?.average()

        var equity = 0.0
        var peak = 0.0
        var maxDd = 0.0
        for (t in completed) {
            equity += t.unrealizedPnlPct
            if (equity > peak) peak = equity
            val dd = peak - equity
            if (dd > maxDd) maxDd = dd
        }

        return LiveTradeHistoryAnalytics(
            activeCount = active.size,
            completedCount = completed.size,
            winningCount = wins,
            losingCount = losses,
            winRatePct = winRate,
            averageRiskReward = avgRR,
            maxDrawdownPct = maxDd,
            totalRealizedPct = equity
        )
    }

    // =========================================================================
    // 4. DETAILED BREADTH CALCULATOR (NIFTY 50, BANK NIFTY, SENSEX)
    // =========================================================================

    fun computeDetailedUniverseBreadth(
        universe: MarketUniverse,
        allStockQuotes: Map<String, StockQuote>
    ): UniverseDetailedBreadth {
        val constituents = NseUniverseRegistry.symbolsForUniverse(universe)
            .distinct()
            .mapNotNull { allStockQuotes[it] }
            .sortedByDescending { it.changePercent }

        val total = constituents.size
        var adv = 0
        var dec = 0
        var unch = 0
        var vwapValid = 0
        var aboveVwap = 0
        var ema9Valid = 0
        var aboveEma9 = 0
        var ema21Valid = 0
        var aboveEma21 = 0
        var ema20Valid = 0
        var aboveEma20 = 0
        var ema50Valid = 0
        var aboveEma50 = 0
        var ema200Valid = 0
        var aboveEma200 = 0
        var new52Highs = 0
        var new52Lows = 0
        var maxTimestamp = 0L

        for (q in constituents) {
            if (q.lastUpdatedEpochMs > maxTimestamp) maxTimestamp = q.lastUpdatedEpochMs
            when {
                q.changePercent > 0.05 -> adv++
                q.changePercent < -0.05 -> dec++
                else -> unch++
            }
            q.technicals.vwap?.let { v ->
                vwapValid++
                if (q.price > v) aboveVwap++
            }
            q.technicals.ema9?.let { e9 ->
                ema9Valid++
                if (q.price > e9) aboveEma9++
            }
            q.technicals.ema20?.let { e20 ->
                ema20Valid++
                if (q.price > e20) aboveEma20++
            }
            q.technicals.ema21?.let { e21 ->
                ema21Valid++
                if (q.price > e21) aboveEma21++
            }
            q.technicals.ema50?.let { e50 ->
                ema50Valid++
                if (q.price > e50) aboveEma50++
            }
            q.technicals.ema200?.let { e200 ->
                ema200Valid++
                if (q.price > e200) aboveEma200++
            }
            q.fiftyTwoWeekHigh?.let { h52 ->
                if (h52 > 0.0 && (q.dayHigh >= h52 * 0.995 || q.price >= h52 * 0.995)) new52Highs++
            }
            q.fiftyTwoWeekLow?.let { l52 ->
                if (l52 > 0.0 && (q.dayLow <= l52 * 1.005 || q.price <= l52 * 1.005)) new52Lows++
            }
        }

        val adRatio = when {
            dec == 0 && adv > 0 -> adv.toDouble()
            dec == 0 -> 1.0
            else -> adv.toDouble() / dec.toDouble()
        }

        return UniverseDetailedBreadth(
            universe = universe,
            totalTracked = total,
            advancing = adv,
            declining = dec,
            unchanged = unch,
            adRatio = adRatio,
            pctAboveVwap = if (vwapValid > 0) (aboveVwap * 100.0 / vwapValid) else null,
            pctAboveEma9 = if (ema9Valid > 0) (aboveEma9 * 100.0 / ema9Valid) else null,
            pctAboveEma21 = if (ema21Valid > 0) (aboveEma21 * 100.0 / ema21Valid) else null,
            new52WeekHighs = new52Highs,
            new52WeekLows = new52Lows,
            isBullishBreadth = adv >= dec,
            strongestStocks = constituents.take(5),
            weakestStocks = constituents.takeLast(5).reversed(),
            constituents = constituents,
            pctAboveEma20 = if (ema20Valid > 0) (aboveEma20 * 100.0 / ema20Valid) else null,
            pctAboveEma50 = if (ema50Valid > 0) (aboveEma50 * 100.0 / ema50Valid) else null,
            pctAboveEma200 = if (ema200Valid > 0) (aboveEma200 * 100.0 / ema200Valid) else null,
            lastUpdatedEpochMs = maxTimestamp
        )
    }

    private fun fmt0(v: Double) = String.format(Locale.US, "%,.0f", v)
    private fun fmt1(v: Double) = String.format(Locale.US, "%.1f", v)
    private fun fmt2(v: Double) = String.format(Locale.US, "%,.2f", v)
    private fun fmtSigned(v: Double) = String.format(Locale.US, "%+.2f", v)
}
