package com.example.domain.engine

import com.example.domain.model.ChartTimeframe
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
import com.example.domain.model.StockTechnicals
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
    // 2. ADVANCED INTRADAY TIPS MONITORING ENGINE (Chart-Based Multi-Timeframe)
    // =========================================================================

    fun generateIntradayTips(
        indices: Map<String, IndexQuote>,
        indexDailyBars: Map<String, List<OhlcvBar>>,
        stockQuotes: Map<String, StockQuote>,
        breadthByUniverse: Map<MarketUniverse, MarketBreadthSummary>,
        niftyDerivatives: DerivativesChainSnapshot?,
        bankNiftyDerivatives: DerivativesChainSnapshot?,
        nowEpochMs: Long = System.currentTimeMillis(),
        timeframe: ChartTimeframe = ChartTimeframe.M15,
        intradayBarsBySymbol: Map<String, List<OhlcvBar>> = emptyMap(),
        scannerSetups: List<ScannerSetupResult> = emptyList()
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
        val scannerBySymbol = scannerSetups.associateBy { it.symbol }

        for ((sym, name, deriv) in monitoredIndices) {
            val idxQuote = indices[sym] ?: continue
            val spot = idxQuote.price ?: continue
            if (spot <= 0.0) continue
            val intradayBars = intradayBarsBySymbol[sym]?.takeIf { it.size >= 15 }
            val bars = intradayBars ?: indexDailyBars[sym].orEmpty()
            val tfLabel = if (intradayBars != null) timeframe.label else if (bars.isNotEmpty()) "${timeframe.label} (Daily Context)" else timeframe.label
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
                nowEpochMs = nowEpochMs,
                timeframeLabel = tfLabel
            )
        }

        // Evaluate all supported NSE stocks & scan Top 5 Bullish + Top 5 Bearish opportunities
        val evaluatedStockMap = mutableMapOf<String, IntradayTipSignal>()
        for ((sym, stock) in stockQuotes) {
            evaluatedStockMap[sym] = evaluateStockTip(
                stock = stock,
                marketBreadth = niftyBreadth,
                nowEpochMs = nowEpochMs,
                intradayBars = intradayBarsBySymbol[sym].orEmpty(),
                timeframe = timeframe,
                scannerSetup = scannerBySymbol[sym]
            )
        }
        for (sym in TOP_FNO_LIQUID_STOCKS) {
            val stock = stockQuotes[sym]
            if (stock != null && !evaluatedStockMap.containsKey(sym)) {
                evaluatedStockMap[sym] = evaluateStockTip(
                    stock = stock,
                    marketBreadth = niftyBreadth,
                    nowEpochMs = nowEpochMs,
                    intradayBars = intradayBarsBySymbol[sym].orEmpty(),
                    timeframe = timeframe,
                    scannerSetup = scannerBySymbol[sym]
                )
            }
        }

        val allEvaluatedStocks = evaluatedStockMap.values.toList()
        if (allEvaluatedStocks.size <= 10) {
            results.addAll(allEvaluatedStocks)
        } else {
            val bullishStockTips = allEvaluatedStocks
                .filter { it.action == IntradayTipAction.BUY_STOCK || (it.action != IntradayTipAction.SELL_STOCK && it.confirmationIndicators.size >= it.conflictingIndicators.size) }
                .sortedByDescending { it.strengthScore }
                .take(5)

            val bearishStockTips = allEvaluatedStocks
                .filter { it.action == IntradayTipAction.SELL_STOCK || (it.action != IntradayTipAction.BUY_STOCK && it.conflictingIndicators.size > it.confirmationIndicators.size) }
                .sortedByDescending { it.strengthScore }
                .take(5)

            val selectedStocks = (bullishStockTips + bearishStockTips).distinctBy { it.symbol }
            results.addAll(selectedStocks)
        }

        // Prioritize actionable BUY/SELL signals first, then indices, then highest strength score
        return results.sortedWith(
            compareByDescending<IntradayTipSignal> {
                it.action == IntradayTipAction.BUY_CE ||
                    it.action == IntradayTipAction.BUY_PE ||
                    it.action == IntradayTipAction.BUY_STOCK ||
                    it.action == IntradayTipAction.SELL_STOCK
            }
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
        nowEpochMs: Long,
        timeframeLabel: String
    ): IntradayTipSignal {
        val spot = quote.price ?: 0.0
        val prevClose = quote.previousClose ?: spot
        val closes = bars.map { it.close }
        val ema9 = TechnicalIndicatorEngine.calculateEma(closes, 9)
        val ema21 = TechnicalIndicatorEngine.calculateEma(closes, 21)
        val ema50 = TechnicalIndicatorEngine.calculateEma(closes, 50)
        val ema200 = TechnicalIndicatorEngine.calculateEma(closes, 200)
        val rsi = TechnicalIndicatorEngine.calculateRsi(closes, 14)
        val macd = TechnicalIndicatorEngine.calculateMacd(closes)
        val atr14 = TechnicalIndicatorEngine.calculateAtr(bars, 14)
        val atrPct = if (atr14 != null && spot > 0.0) (atr14 / spot) * 100.0 else null
        val supertrend = TechnicalIndicatorEngine.calculateSupertrend(bars, 10, 3.0)
        val stBullish = supertrend.isBullish.lastOrNull()
        val stLevel = supertrend.values.lastOrNull()?.takeIf { !it.isNaN() }
        val vwapProxy = TechnicalIndicatorEngine.calculateVwap(bars.takeLast(60))
            ?: if (quote.dayHigh != null && quote.dayLow != null) (quote.dayHigh + quote.dayLow + spot) / 3.0 else null

        val histVols = bars.dropLast(1).map { it.volume }.filter { it > 0L }
        val lastBarVol = bars.lastOrNull()?.volume ?: 0L
        val rvol = if (lastBarVol > 0L && histVols.isNotEmpty()) {
            TechnicalIndicatorEngine.calculateRelativeVolume(lastBarVol, histVols)
        } else null

        val prevBar = if (bars.size >= 2) bars[bars.size - 2] else null
        val pdh = prevBar?.high
        val pdl = prevBar?.low

        val dayHigh = quote.dayHigh ?: spot
        val dayLow = quote.dayLow ?: spot
        val dayMid = (dayHigh + dayLow) / 2.0
        val orbBullish = spot > prevClose && spot >= dayHigh - (dayHigh - dayLow) * 0.25 && dayHigh > dayLow
        val orbBearish = spot < prevClose && spot <= dayLow + (dayHigh - dayLow) * 0.25 && dayHigh > dayLow

        val (supports, resistances) = MarketDecisionEngine.computeSupportResistanceLevels(bars, spot)
        val priceAction = TechnicalIndicatorEngine.analyzePriceActionPatterns(bars, spot, supports, resistances)

        val validDerivatives = validatedLiveDerivatives(derivatives, nowEpochMs)

        // Integrate Options Intelligence Engine strictly when verified fresh LIVE option chain rows exist
        val optionsIntel = if (validDerivatives != null && validDerivatives.strikeRows.isNotEmpty()) {
            AdvancedOptionsIntelligenceEngine.analyzeOptionsIntelligence(
                symbol = displayName,
                spotPrice = spot,
                rows = validDerivatives.strikeRows,
                technicals = StockTechnicals(
                    vwap = vwapProxy,
                    ema9 = ema9,
                    ema21 = ema21,
                    rsi14 = rsi,
                    macdLine = macd?.macd,
                    macdSignal = macd?.signal,
                    macdHistogram = macd?.histogram,
                    relativeVolume = rvol,
                    ema50 = ema50,
                    ema200 = ema200
                ),
                expiryDateStr = validDerivatives.expiryDate,
                dataStatus = validDerivatives.dataStatus,
                dataTimestampEpochMs = validDerivatives.lastUpdatedEpochMs,
                nowEpochMs = nowEpochMs
            )
        } else null

        val bullConfirmations = mutableListOf<String>()
        val bearConfirmations = mutableListOf<String>()

        if (ema9 != null && ema21 != null) {
            if (ema9 > ema21) bullConfirmations += "EMA 9 (${fmt2(ema9)}) > EMA 21 (${fmt2(ema21)})"
            else if (ema9 < ema21) bearConfirmations += "EMA 9 (${fmt2(ema9)}) < EMA 21 (${fmt2(ema21)})"
        }
        if (ema50 != null) {
            if (spot > ema50 && (ema21 == null || ema21 >= ema50)) bullConfirmations += "Above EMA 50 (${fmt2(ema50)})"
            else if (spot < ema50 && (ema21 == null || ema21 <= ema50)) bearConfirmations += "Below EMA 50 (${fmt2(ema50)})"
        }
        if (ema200 != null) {
            if (spot > ema200) bullConfirmations += "Long trend > EMA 200 (${fmt2(ema200)})"
            else if (spot < ema200) bearConfirmations += "Long trend < EMA 200 (${fmt2(ema200)})"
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
        if (rvol != null && rvol >= 1.3) {
            if ((quote.changePercent ?: 0.0) >= 0.0) bullConfirmations += "Volume expansion (${fmt2(rvol)}x avg)"
            else bearConfirmations += "High-volume supply (${fmt2(rvol)}x avg)"
        }
        if (priceAction.isBreakout || priceAction.isBullishRetest) {
            bullConfirmations += priceAction.patternName
        } else if (priceAction.isBreakdown || priceAction.isBearishRetest) {
            bearConfirmations += priceAction.patternName
        }
        if (pdh != null && spot > pdh) bullConfirmations += "Above Previous High (${fmt2(pdh)})"
        if (pdl != null && spot < pdl) bearConfirmations += "Below Previous Low (${fmt2(pdl)})"
        if (orbBullish) bullConfirmations += "Opening Range / Upper-Quartile Breakout"
        if (orbBearish) bearConfirmations += "Opening Range / Lower-Quartile Breakdown"

        if (breadth != null && breadth.trackedCount > 0) {
            if (breadth.advancingPct >= 60.0) bullConfirmations += "Market Breadth bullish (${breadth.advancing} UP / ${breadth.declining} DN)"
            else if (breadth.decliningPct >= 60.0) bearConfirmations += "Market Breadth bearish (${breadth.declining} DN / ${breadth.advancing} UP)"
        }
        val pcr = validDerivatives?.pcr
        val putChg = validDerivatives?.putWritingChange ?: 0L
        val callChg = validDerivatives?.callWritingChange ?: 0L
        if (pcr != null) {
            if (pcr >= 1.05 && putChg >= callChg) bullConfirmations += "PCR ${fmt2(pcr)} with stronger Put writing"
            else if (pcr <= 0.85 && callChg > putChg) bearConfirmations += "PCR ${fmt2(pcr)} with aggressive Call writing"
        }
        if (optionsIntel != null) {
            if (optionsIntel.recommendation == OptionActionRecommendation.BUY_CE) {
                bullConfirmations += "Options Intelligence BUY CE (${optionsIntel.confidenceScore}%)"
            } else if (optionsIntel.recommendation == OptionActionRecommendation.BUY_PE) {
                bearConfirmations += "Options Intelligence BUY PE (${optionsIntel.confidenceScore}%)"
            }
        }

        // Strict data-freshness safety check: NEVER issue live BUY/SELL when feed is delayed, closed, stale, missing, future, or unavailable
        val safeStatus = MarketSessionEngine.sanitizeStatusForSymbol(symbol, quote.dataStatus, nowEpochMs)
        val dataValidation = MarketSessionEngine.validateIntradayData(safeStatus, quote.lastUpdatedEpochMs, nowEpochMs)
        val isFreshLive = dataValidation.isValid
        val blockReason = dataValidation.failureReasonEn ?: safeStatus.labelEn

        // Strict multi-confirmation & anti-conflict / anti-sideways / anti-false-breakout rules
        val lowAtrChop = atrPct != null && atrPct < 0.035 && abs(quote.changePercent ?: 0.0) < 0.20
        val isSideways = lowAtrChop || (abs(quote.changePercent ?: 0.0) < 0.22 && abs(bullConfirmations.size - bearConfirmations.size) <= 1)
        val emaVwapBull = (ema9 != null && ema21 != null && ema9 > ema21) && (vwapProxy != null && spot > vwapProxy)
        val emaVwapBear = (ema9 != null && ema21 != null && ema9 < ema21) && (vwapProxy != null && spot < vwapProxy)

        var action: IntradayTipAction
        val confirmations: List<String>
        val conflicts = mutableListOf<String>()

        when {
            safeStatus == DataStatus.UNAVAILABLE ||
                dataValidation.failure == MarketSessionEngine.DataFreshnessFailure.MISSING_TIMESTAMP ||
                dataValidation.failure == MarketSessionEngine.DataFreshnessFailure.FUTURE_TIMESTAMP -> {
                action = IntradayTipAction.NO_TRADE
                confirmations = emptyList()
                conflicts += "$blockReason — live trade signals disabled for safety."
            }
            !isFreshLive -> {
                action = IntradayTipAction.WAIT
                confirmations = if (bullConfirmations.size >= bearConfirmations.size) bullConfirmations else bearConfirmations
                conflicts += "$blockReason — live BUY/SELL blocked until fresh LIVE data (≤15m) is available."
                conflicts += if (bullConfirmations.size >= bearConfirmations.size) bearConfirmations else bullConfirmations
            }
            !isSideways && !priceAction.isFalseBreakout && emaVwapBull &&
                bullConfirmations.size >= 4 && bullConfirmations.size >= bearConfirmations.size + 2 -> {
                action = IntradayTipAction.BUY_CE
                confirmations = bullConfirmations
                conflicts += bearConfirmations
            }
            !isSideways && !priceAction.isFalseBreakdown && emaVwapBear &&
                bearConfirmations.size >= 4 && bearConfirmations.size >= bullConfirmations.size + 2 -> {
                action = IntradayTipAction.BUY_PE
                confirmations = bearConfirmations
                conflicts += bullConfirmations
            }
            else -> {
                action = if (priceAction.isFalseBreakout || priceAction.isFalseBreakdown) IntradayTipAction.NO_TRADE else IntradayTipAction.WAIT
                confirmations = if (bullConfirmations.size >= bearConfirmations.size) bullConfirmations else bearConfirmations
                if (priceAction.isFalseBreakout) conflicts += "Bull Trap / False Breakout detected — avoid chasing upside."
                if (priceAction.isFalseBreakdown) conflicts += "Bear Trap / False Breakdown detected — avoid chasing downside."
                if (isSideways) conflicts += "Sideways/low-ATR chop (${fmtSigned(quote.changePercent ?: 0.0)}%) — avoiding low-edge trade."
                conflicts += if (bullConfirmations.size >= bearConfirmations.size) bearConfirmations else bullConfirmations
                if (bullConfirmations.size < 4 && bearConfirmations.size < 4) {
                    conflicts += "Fewer than 4 multi-indicator confirmations aligned (single-indicator signals blocked)."
                }
            }
        }

        val atrForRisk = atr14 ?: (spot * 0.008)
        val riskUnit = (atrForRisk * 0.85).coerceAtLeast(spot * 0.0035)

        val (entryLow, entryHigh, sl, t1, t2, t3, rr) = computeTradeLevels(
            action = action,
            price = spot,
            riskUnit = riskUnit,
            nearestSupport = supports.firstOrNull(),
            nearestResistance = resistances.firstOrNull()
        )

        val strengthScore = computeStrengthScore(action, confirmations.size, conflicts.size)
        val tier = when {
            (action == IntradayTipAction.BUY_CE || action == IntradayTipAction.BUY_PE) && strengthScore >= 75 -> SignalStrengthTier.HIGH
            (action == IntradayTipAction.BUY_CE || action == IntradayTipAction.BUY_PE) && strengthScore >= 55 -> SignalStrengthTier.MODERATE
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
            "PCR ${fmt2(pcr)} • MaxPain ${validDerivatives?.maxPainStrike?.let { fmt0(it) } ?: "—"}" +
                (optionsIntel?.expiryRiskNote?.let { " • $it" } ?: "")
        } else {
            "NSE F&O OI unavailable (live verified feed required)"
        }

        val cancelList = when (action) {
            IntradayTipAction.BUY_CE -> listOf(
                "Invalidate if candle closes below VWAP (${vwapProxy?.let { fmt2(it) } ?: "—"}) or Stop Loss ${sl?.let { fmt2(it) } ?: "—"}",
                "Cancel if EMA 9 crosses below EMA 21 or false breakout trap develops",
                "Cancel if Call writing surges sharply above spot resistance"
            )
            IntradayTipAction.BUY_PE -> listOf(
                "Invalidate if candle reclaims VWAP (${vwapProxy?.let { fmt2(it) } ?: "—"}) or Stop Loss ${sl?.let { fmt2(it) } ?: "—"}",
                "Cancel if EMA 9 crosses above EMA 21 or false breakdown reverses",
                "Cancel if Put writing builds sharply below spot support"
            )
            else -> listOf(
                if (!isFreshLive) "Do not take live trade ($blockReason — fresh LIVE feed required)."
                else "Wait for >=4 aligned confirmations (EMA 9/21/50 + VWAP + RSI + MACD/Supertrend/Structure)"
            )
        }

        // Only attach verified ATM CE/PE strike & premium when BUY_CE/BUY_PE AND real chain exists
        var recStrike: Double? = null
        var optType: String? = null
        var optExpiry: String? = null
        var optPremium: Double? = null

        if ((action == IntradayTipAction.BUY_CE || action == IntradayTipAction.BUY_PE) &&
            validDerivatives != null && validDerivatives.strikeRows.isNotEmpty()
        ) {
            val atmRow = validDerivatives.strikeRows.minByOrNull { abs(it.strikePrice - spot) }
            if (atmRow != null) {
                val ltp = if (action == IntradayTipAction.BUY_CE) atmRow.ceLtp else atmRow.peLtp
                if (ltp != null && ltp > 0.0) {
                    recStrike = atmRow.strikePrice
                    optExpiry = validDerivatives.expiryDate
                    optType = if (action == IntradayTipAction.BUY_CE) "CE" else "PE"
                    optPremium = ltp
                }
            }
        }

        val trendText = when {
            ema9 != null && ema21 != null && ema50 != null && ema9 > ema21 && spot > ema50 ->
                "Strong Bullish (Price > EMA 50 & EMA 9 > 21)"
            ema9 != null && ema21 != null && ema50 != null && ema9 < ema21 && spot < ema50 ->
                "Strong Bearish (Price < EMA 50 & EMA 9 < 21)"
            emaVwapBull -> "Bullish Intraday (Above VWAP & EMA 9 > 21)"
            emaVwapBear -> "Bearish Intraday (Below VWAP & EMA 9 < 21)"
            else -> "Neutral / Range-Bound"
        }

        val entryCond = when (action) {
            IntradayTipAction.BUY_CE ->
                "Enter inside ₹${entryLow?.let { fmt2(it) } ?: fmt2(spot)}–${entryHigh?.let { fmt2(it) } ?: fmt2(spot)} on candle hold above VWAP (${vwapProxy?.let { fmt2(it) } ?: "—"}) & EMA 9."
            IntradayTipAction.BUY_PE ->
                "Enter inside ₹${entryLow?.let { fmt2(it) } ?: fmt2(spot)}–${entryHigh?.let { fmt2(it) } ?: fmt2(spot)} on candle hold below VWAP (${vwapProxy?.let { fmt2(it) } ?: "—"}) & EMA 9."
            else ->
                if (!isFreshLive) "Entry blocked ($blockReason): requires fresh LIVE feed (≤15m)."
                else "Wait for breakout/retest candle close aligned with EMA 9/21, VWAP, RSI 14 & MACD."
        }

        val snapshotLine = buildString {
            append("EMA9 ${ema9?.let { fmt2(it) } ?: "—"} • EMA21 ${ema21?.let { fmt2(it) } ?: "—"}")
            if (ema50 != null) append(" • EMA50 ${fmt2(ema50)}")
            if (ema200 != null) append(" • EMA200 ${fmt2(ema200)}")
            append(" • VWAP ${vwapProxy?.let { fmt2(it) } ?: "—"}")
            append(" • RSI ${rsi?.let { fmt1(it) } ?: "—"}")
            append(" • MACD ${macd?.let { fmtSigned(it.histogram) } ?: "—"}")
            append(" • ATR ${atr14?.let { fmt2(it) } ?: "—"}")
            if (rvol != null) append(" • RVOL ${fmt2(rvol)}x")
        }

        val srText = "S: ${supports.take(2).joinToString(" / ") { fmt2(it) }.ifBlank { fmt2(dayLow) }} | " +
            "R: ${resistances.take(2).joinToString(" / ") { fmt2(it) }.ifBlank { fmt2(dayHigh) }}"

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
            validityNote = when {
                !isFreshLive -> "Safety Hold ($blockReason) — live intraday BUY/SELL suppressed until fresh LIVE quote (≤15m)."
                action == IntradayTipAction.NO_TRADE -> "No Trade — false breakout trap or unavailable data detected."
                action == IntradayTipAction.WAIT -> "Monitoring — no valid entry until multi-indicator confluence aligns."
                else -> "Valid for current intraday session (until 15:15 IST) while price respects Entry Zone & VWAP."
            },
            cancellationConditions = cancelList,
            dataStatus = safeStatus,
            source = quote.source,
            timeframe = timeframeLabel,
            setupType = when (action) {
                IntradayTipAction.BUY_CE -> if (priceAction.isBullishRetest) "Breakout Retest • BUY CE" else "Bullish Index Options Momentum"
                IntradayTipAction.BUY_PE -> if (priceAction.isBearishRetest) "Breakdown Retest • BUY PE" else "Bearish Index Options Momentum"
                IntradayTipAction.WAIT -> "Waiting for Multi-Indicator Alignment"
                IntradayTipAction.NO_TRADE -> if (priceAction.isFalseBreakout || priceAction.isFalseBreakdown) priceAction.patternName else "No Trade / Unavailable"
                else -> "Index Strategy"
            },
            recommendedStrike = recStrike,
            optionType = optType,
            optionExpiry = optExpiry,
            optionPremium = optPremium,
            trendSummary = trendText,
            entryConfirmationCondition = entryCond,
            indicatorSnapshotSummary = snapshotLine,
            supportResistanceSummary = srText,
            candlePatternSummary = priceAction.summary,
            isDataDelayedOrStale = !isFreshLive
        )
    }

    private fun evaluateStockTip(
        stock: StockQuote,
        marketBreadth: MarketBreadthSummary?,
        nowEpochMs: Long,
        intradayBars: List<OhlcvBar> = emptyList(),
        timeframe: ChartTimeframe = ChartTimeframe.M15,
        scannerSetup: ScannerSetupResult? = null
    ): IntradayTipSignal {
        val price = stock.price
        val hasChartBars = intradayBars.size >= 15
        val closes = intradayBars.map { it.close }

        val ema9 = if (hasChartBars) TechnicalIndicatorEngine.calculateEma(closes, 9) else stock.technicals.ema9
        val ema21 = if (hasChartBars) TechnicalIndicatorEngine.calculateEma(closes, 21) else stock.technicals.ema21
        val ema50 = if (hasChartBars) TechnicalIndicatorEngine.calculateEma(closes, 50) else stock.technicals.ema50
        val ema200 = if (hasChartBars) TechnicalIndicatorEngine.calculateEma(closes, 200) else stock.technicals.ema200
        val rsi14 = if (hasChartBars) TechnicalIndicatorEngine.calculateRsi(closes, 14) else stock.technicals.rsi14
        val macd = if (hasChartBars) TechnicalIndicatorEngine.calculateMacd(closes) else {
            val mLine = stock.technicals.macdLine
            val mSig = stock.technicals.macdSignal
            val mHist = stock.technicals.macdHistogram
            if (mLine != null && mSig != null && mHist != null) TechnicalIndicatorEngine.MacdResult(mLine, mSig, mHist) else null
        }
        val vwap = if (hasChartBars) {
            TechnicalIndicatorEngine.calculateVwap(intradayBars.takeLast(60)) ?: stock.technicals.vwap
        } else {
            stock.technicals.vwap
        }
        val atr14 = if (hasChartBars) TechnicalIndicatorEngine.calculateAtr(intradayBars, 14) else null
        val atrPct = if (atr14 != null && price > 0.0) (atr14 / price) * 100.0 else null

        val rvol = if (hasChartBars) {
            val histVols = intradayBars.dropLast(1).map { it.volume }.filter { it > 0L }
            val lastVol = intradayBars.lastOrNull()?.volume ?: 0L
            if (lastVol > 0L && histVols.isNotEmpty()) {
                TechnicalIndicatorEngine.calculateRelativeVolume(lastVol, histVols) ?: stock.technicals.relativeVolume
            } else {
                stock.technicals.relativeVolume
            }
        } else {
            stock.technicals.relativeVolume
        }

        val (supports, resistances) = if (hasChartBars) {
            MarketDecisionEngine.computeSupportResistanceLevels(intradayBars, price)
        } else {
            listOfNotNull(stock.dayLow.takeIf { it > 0.0 && it < price }) to
                listOfNotNull(stock.dayHigh.takeIf { it > price })
        }
        val priceAction = if (hasChartBars) {
            TechnicalIndicatorEngine.analyzePriceActionPatterns(intradayBars, price, supports, resistances)
        } else {
            TechnicalIndicatorEngine.PriceActionAnalysis(
                patternName = "Intraday Range Action",
                isBreakout = false,
                isBreakdown = false,
                isBullishRetest = false,
                isBearishRetest = false,
                isFalseBreakout = false,
                isFalseBreakdown = false,
                summary = "Day H ₹${fmt2(stock.dayHigh)} • L ₹${fmt2(stock.dayLow)}"
            )
        }

        val ema9Series = if (hasChartBars) TechnicalIndicatorEngine.calculateEmaSeries(closes, 9) else emptyList()
        val ema21Series = if (hasChartBars) TechnicalIndicatorEngine.calculateEmaSeries(closes, 21) else emptyList()
        val prevEma9 = if (ema9Series.size >= 2) ema9Series[ema9Series.size - 2].takeIf { !it.isNaN() } else null
        val prevEma21 = if (ema21Series.size >= 2) ema21Series[ema21Series.size - 2].takeIf { !it.isNaN() } else null
        val freshEmaBullCross = if (hasChartBars && ema9 != null && ema21 != null && prevEma9 != null && prevEma21 != null) {
            prevEma9 <= prevEma21 && ema9 > ema21
        } else {
            stock.technicals.isEma921BullishCross
        }
        val freshEmaBearCross = if (hasChartBars && ema9 != null && ema21 != null && prevEma9 != null && prevEma21 != null) {
            prevEma9 >= prevEma21 && ema9 < ema21
        } else {
            stock.technicals.isEma921BearishCross
        }

        val bull = mutableListOf<String>()
        val bear = mutableListOf<String>()

        if (ema9 != null && ema21 != null) {
            if (ema9 > ema21) bull += if (freshEmaBullCross) "Fresh EMA 9/21 Bullish Crossover" else "EMA 9 > EMA 21"
            else if (ema9 < ema21) bear += if (freshEmaBearCross) "Fresh EMA 9/21 Bearish Crossover" else "EMA 9 < EMA 21"
        }
        if (ema50 != null) {
            if (price > ema50) bull += "Above EMA 50 (₹${fmt2(ema50)})"
            else if (price < ema50) bear += "Below EMA 50 (₹${fmt2(ema50)})"
        }
        if (ema200 != null) {
            if (price > ema200) bull += "Above EMA 200 (₹${fmt2(ema200)})"
            else if (price < ema200) bear += "Below EMA 200 (₹${fmt2(ema200)})"
        }
        if (vwap != null) {
            if (price > vwap) bull += "Above VWAP (₹${fmt2(vwap)})"
            else if (price < vwap) bear += "Below VWAP (₹${fmt2(vwap)})"
        }
        if (rsi14 != null) {
            if (rsi14 in 55.0..78.0) bull += "RSI 14 Bullish (${fmt1(rsi14)})"
            else if (rsi14 in 22.0..45.0) bear += "RSI 14 Bearish (${fmt1(rsi14)})"
        }
        if (macd != null) {
            if (macd.histogram > 0.0 && macd.macd > macd.signal) bull += "MACD Bullish (${fmtSigned(macd.histogram)})"
            else if (macd.histogram < 0.0 && macd.macd < macd.signal) bear += "MACD Bearish (${fmtSigned(macd.histogram)})"
        }
        val volBreakout = (rvol ?: 0.0) >= 1.35
        if (volBreakout) {
            if (stock.changePercent > 0.4) bull += "Volume Breakout (${fmt2(rvol!!)}x avg)"
            else if (stock.changePercent < -0.4) bear += "High-Volume Breakdown (${fmt2(rvol!!)}x avg)"
        }
        val range = (stock.dayHigh - stock.dayLow).coerceAtLeast(0.01)
        val posInRange = (price - stock.dayLow) / range
        if (posInRange >= 0.78 && stock.changePercent > 0.5) bull += "Opening Range / Day-High Breakout"
        else if (posInRange <= 0.22 && stock.changePercent < -0.5) bear += "Opening Range / Day-Low Breakdown"

        if (priceAction.isBreakout || priceAction.isBullishRetest) {
            bull += priceAction.patternName
        } else if (priceAction.isBreakdown || priceAction.isBearishRetest) {
            bear += priceAction.patternName
        }

        if (scannerSetup != null) {
            if (scannerSetup.bias == SetupBias.BULLISH) bull += "Scanner Confluence (${scannerSetup.confirmationScore}/100)"
            else if (scannerSetup.bias == SetupBias.BEARISH) bear += "Scanner Confluence (${scannerSetup.confirmationScore}/100)"
        }

        if (marketBreadth != null && marketBreadth.trackedCount > 0) {
            if (marketBreadth.advancingPct >= 58.0 && stock.changePercent > 0.0) bull += "Aligned with positive Market Breadth"
            else if (marketBreadth.decliningPct >= 58.0 && stock.changePercent < 0.0) bear += "Aligned with negative Market Breadth"
        }

        val safeStatus = MarketSessionEngine.sanitizeStatusForSymbol(stock.symbol, stock.dataStatus, nowEpochMs)
        val dataValidation = MarketSessionEngine.validateIntradayData(safeStatus, stock.lastUpdatedEpochMs, nowEpochMs)
        val isFreshLive = dataValidation.isValid
        val blockReason = dataValidation.failureReasonEn ?: safeStatus.labelEn

        val lowAtrChop = atrPct != null && atrPct < 0.04 && abs(stock.changePercent) < 0.25
        val isSideways = lowAtrChop || (abs(stock.changePercent) < 0.35 && abs(bull.size - bear.size) <= 1)
        val emaVwapBull = (ema9 != null && ema21 != null && ema9 > ema21) && (vwap != null && price > vwap)
        val emaVwapBear = (ema9 != null && ema21 != null && ema9 < ema21) && (vwap != null && price < vwap)

        val action: IntradayTipAction
        val confirmations: List<String>
        val conflicts = mutableListOf<String>()
        when {
            safeStatus == DataStatus.UNAVAILABLE ||
                dataValidation.failure == MarketSessionEngine.DataFreshnessFailure.MISSING_TIMESTAMP ||
                dataValidation.failure == MarketSessionEngine.DataFreshnessFailure.FUTURE_TIMESTAMP -> {
                action = IntradayTipAction.NO_TRADE
                confirmations = emptyList()
                conflicts += "$blockReason — trade signal suppressed for safety."
            }
            !isFreshLive -> {
                action = IntradayTipAction.WAIT
                confirmations = if (bull.size >= bear.size) bull else bear
                conflicts += "$blockReason — live BUY/SELL blocked until fresh LIVE data (≤15m)."
                conflicts += if (bull.size >= bear.size) bear else bull
            }
            !isSideways && !priceAction.isFalseBreakout && emaVwapBull && bull.size >= 4 && bull.size >= bear.size + 2 -> {
                action = IntradayTipAction.BUY_STOCK
                confirmations = bull
                conflicts += bear
            }
            !isSideways && !priceAction.isFalseBreakdown && emaVwapBear && bear.size >= 4 && bear.size >= bull.size + 2 -> {
                action = IntradayTipAction.SELL_STOCK
                confirmations = bear
                conflicts += bull
            }
            else -> {
                action = if (priceAction.isFalseBreakout || priceAction.isFalseBreakdown) IntradayTipAction.NO_TRADE else IntradayTipAction.WAIT
                confirmations = if (bull.size >= bear.size) bull else bear
                if (priceAction.isFalseBreakout) conflicts += "False Breakout (Bull Trap) detected — avoid chasing."
                if (priceAction.isFalseBreakdown) conflicts += "False Breakdown (Bear Trap) detected — avoid chasing."
                if (isSideways) conflicts += "Sideways consolidation (${fmtSigned(stock.changePercent)}%) — no forced entry."
                conflicts += if (bull.size >= bear.size) bear else bull
                if (bull.size < 4 && bear.size < 4) conflicts += "Requires >=4 confirming indicators."
            }
        }

        val atrRisk = atr14?.let { it * 1.15 } ?: ((stock.dayHigh - stock.dayLow) * 0.45)
        val riskUnit = atrRisk.coerceAtLeast(price * 0.008)
        val (entryLow, entryHigh, sl, t1, t2, t3, rr) = computeTradeLevels(
            action = action,
            price = price,
            riskUnit = riskUnit,
            nearestSupport = supports.firstOrNull(),
            nearestResistance = resistances.firstOrNull()
        )

        val strengthScore = computeStrengthScore(action, confirmations.size, conflicts.size)
        val tier = when {
            (action == IntradayTipAction.BUY_STOCK || action == IntradayTipAction.SELL_STOCK) && strengthScore >= 75 -> SignalStrengthTier.HIGH
            (action == IntradayTipAction.BUY_STOCK || action == IntradayTipAction.SELL_STOCK) && strengthScore >= 55 -> SignalStrengthTier.MODERATE
            else -> SignalStrengthTier.WEAK
        }

        val lot = NSE_FNO_LOT_SIZES[stock.shortSymbol]

        val setupType = when {
            priceAction.isFalseBreakout -> "False Breakout (Bull Trap)"
            priceAction.isFalseBreakdown -> "False Breakdown (Bear Trap)"
            priceAction.isBullishRetest -> "Breakout & Bullish Retest"
            priceAction.isBearishRetest -> "Breakdown & Bearish Retest"
            posInRange >= 0.78 && stock.changePercent > 0.5 -> "Opening Range Breakout (ORB)"
            posInRange <= 0.22 && stock.changePercent < -0.5 -> "Opening Range Breakdown (ORB)"
            volBreakout && stock.changePercent > 0.4 -> "Volume Expansion Breakout"
            volBreakout && stock.changePercent < -0.4 -> "High-Volume Breakdown"
            freshEmaBullCross -> "EMA 9/21 Bullish Crossover"
            freshEmaBearCross -> "EMA 9/21 Bearish Crossover"
            emaVwapBull -> "VWAP & EMA Trend Continuation"
            emaVwapBear -> "VWAP & EMA Breakdown Continuation"
            isSideways -> "Sideways Consolidation"
            else -> "Chart-Based Multi-Indicator Confluence"
        }

        val trendText = when {
            ema9 != null && ema21 != null && ema50 != null && ema9 > ema21 && price > ema50 ->
                "Strong Bullish (Above EMA 9/21/50)"
            ema9 != null && ema21 != null && ema50 != null && ema9 < ema21 && price < ema50 ->
                "Strong Bearish (Below EMA 9/21/50)"
            emaVwapBull -> "Bullish (Above VWAP & EMA 9>21)"
            emaVwapBear -> "Bearish (Below VWAP & EMA 9<21)"
            else -> "Neutral / Consolidating"
        }

        val entryCond = when (action) {
            IntradayTipAction.BUY_STOCK ->
                "Enter ₹${entryLow?.let { fmt2(it) } ?: fmt2(price)}–${entryHigh?.let { fmt2(it) } ?: fmt2(price)} on ${timeframe.label} close above VWAP (₹${vwap?.let { fmt2(it) } ?: "—"}) with volume."
            IntradayTipAction.SELL_STOCK ->
                "Enter ₹${entryLow?.let { fmt2(it) } ?: fmt2(price)}–${entryHigh?.let { fmt2(it) } ?: fmt2(price)} on ${timeframe.label} close below VWAP (₹${vwap?.let { fmt2(it) } ?: "—"}) with supply."
            else ->
                if (!isFreshLive) "Entry blocked ($blockReason): requires fresh LIVE feed (≤15m)."
                else "Wait for >=4 chart confirmations (${timeframe.label} EMA 9/21 + VWAP + RSI + MACD + Volume/Structure)."
        }

        val snapshotLine = buildString {
            append("EMA9 ${ema9?.let { fmt2(it) } ?: "—"} • EMA21 ${ema21?.let { fmt2(it) } ?: "—"}")
            if (ema50 != null) append(" • EMA50 ${fmt2(ema50)}")
            if (ema200 != null) append(" • EMA200 ${fmt2(ema200)}")
            append(" • VWAP ${vwap?.let { fmt2(it) } ?: "—"}")
            append(" • RSI ${rsi14?.let { fmt1(it) } ?: "—"}")
            append(" • MACD ${macd?.let { fmtSigned(it.histogram) } ?: "—"}")
            if (atr14 != null) append(" • ATR ${fmt2(atr14)}")
            if (rvol != null) append(" • RVOL ${fmt2(rvol)}x")
        }

        val srText = "S: ${supports.take(2).joinToString(" / ") { "₹${fmt2(it)}" }.ifBlank { "₹${fmt2(stock.dayLow)}" }} | " +
            "R: ${resistances.take(2).joinToString(" / ") { "₹${fmt2(it)}" }.ifBlank { "₹${fmt2(stock.dayHigh)}" }}"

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
            supertrendSummary = trendText,
            orbSummary = "Day H ₹${fmt2(stock.dayHigh)} • Day L ₹${fmt2(stock.dayLow)}",
            pdhPdlSummary = "Prev Close ₹${fmt2(stock.previousClose)}",
            oiPcrSummary = if (lot != null) "NSE F&O Lot: $lot • Tap Chart & Options for chain" else "Cash Equity",
            signalTimestampEpochMs = nowEpochMs,
            dataTimestampEpochMs = stock.lastUpdatedEpochMs,
            validityNote = when {
                !isFreshLive -> "Safety Hold ($blockReason) — live BUY/SELL suppressed until fresh LIVE quote (≤15m)."
                action == IntradayTipAction.NO_TRADE -> "NO TRADE — false breakout/breakdown trap or missing data."
                action == IntradayTipAction.WAIT -> "WAIT — monitoring for breakout + volume + EMA/VWAP alignment."
                else -> "Intraday F&O setup valid until 15:15 IST if price stays aligned with VWAP & Stop Loss."
            },
            cancellationConditions = when (action) {
                IntradayTipAction.BUY_STOCK -> listOf(
                    "Invalidate below VWAP (₹${vwap?.let { fmt2(it) } ?: "—"}) or Stop Loss ₹${sl?.let { fmt2(it) } ?: "—"}",
                    "Cancel if EMA 9 reverses below EMA 21 on ${timeframe.label}"
                )
                IntradayTipAction.SELL_STOCK -> listOf(
                    "Invalidate above VWAP (₹${vwap?.let { fmt2(it) } ?: "—"}) or Stop Loss ₹${sl?.let { fmt2(it) } ?: "—"}",
                    "Cancel if EMA 9 reverses above EMA 21 on ${timeframe.label}"
                )
                else -> listOf(
                    if (!isFreshLive) "Live signals blocked ($blockReason)."
                    else "Wait for clean multi-indicator breakout confirmation."
                )
            },
            dataStatus = safeStatus,
            source = stock.source,
            timeframe = timeframe.label,
            setupType = setupType,
            trendSummary = trendText,
            entryConfirmationCondition = entryCond,
            indicatorSnapshotSummary = snapshotLine,
            supportResistanceSummary = srText,
            candlePatternSummary = priceAction.summary,
            isDataDelayedOrStale = !isFreshLive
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
            IntradayTipAction.WAIT, IntradayTipAction.NO_TRADE -> TradeLevels(null, null, null, null, null, null, "—")
        }
    }

    private fun computeStrengthScore(action: IntradayTipAction, confirmCount: Int, conflictCount: Int): Int {
        if (action == IntradayTipAction.WAIT || action == IntradayTipAction.NO_TRADE) {
            return (30 + confirmCount * 7 - conflictCount * 8).coerceIn(10, 49)
        }
        return (48 + confirmCount * 9 - conflictCount * 6).coerceIn(55, 96)
    }

    /**
     * Evaluates an active actionable IntradayTipSignal against a fresh live price to trigger
     * informational notifications when Entry Zone, Stop Loss, Target 1, Target 2, or Target 3 is reached.
     * Returns null for WAIT/NO_TRADE or non-positive prices. Never places broker orders.
     */
    fun evaluateTipSignalMilestone(
        tip: IntradayTipSignal,
        livePrice: Double?,
        nowEpochMs: Long = System.currentTimeMillis()
    ): Pair<String, LiveTradeAlertEvent>? {
        if (livePrice == null || livePrice <= 0.0 || tip.isDataDelayedOrStale) return null
        val isBull = tip.action == IntradayTipAction.BUY_CE || tip.action == IntradayTipAction.BUY_STOCK
        val isBear = tip.action == IntradayTipAction.BUY_PE || tip.action == IntradayTipAction.SELL_STOCK
        if (!isBull && !isBear) return null

        val sl = tip.stopLoss ?: return null
        val t1 = tip.target1
        val t2 = tip.target2
        val t3 = tip.target3
        val eLow = tip.entryZoneLow
        val eHigh = tip.entryZoneHigh

        val (milestoneKey, title, msg, severity) = when {
            isBull && livePrice <= sl -> Quad(
                "SL",
                "SL HIT: ${tip.displayName}",
                "${tip.action.labelEn} Stop Loss ₹${fmt2(sl)} breached at ₹${fmt2(livePrice)}.",
                FactorImpact.NEGATIVE
            )
            isBear && livePrice >= sl -> Quad(
                "SL",
                "SL HIT: ${tip.displayName}",
                "${tip.action.labelEn} Stop Loss ₹${fmt2(sl)} breached at ₹${fmt2(livePrice)}.",
                FactorImpact.NEGATIVE
            )
            isBull && t3 != null && livePrice >= t3 -> Quad(
                "T3",
                "TARGET 3 REACHED: ${tip.displayName}",
                "Price ₹${fmt2(livePrice)} hit Target 3 (₹${fmt2(t3)}).",
                FactorImpact.POSITIVE
            )
            isBear && t3 != null && livePrice <= t3 -> Quad(
                "T3",
                "TARGET 3 REACHED: ${tip.displayName}",
                "Price ₹${fmt2(livePrice)} hit Target 3 (₹${fmt2(t3)}).",
                FactorImpact.POSITIVE
            )
            isBull && t2 != null && livePrice >= t2 -> Quad(
                "T2",
                "TARGET 2 REACHED: ${tip.displayName}",
                "Price ₹${fmt2(livePrice)} hit Target 2 (₹${fmt2(t2)}).",
                FactorImpact.POSITIVE
            )
            isBear && t2 != null && livePrice <= t2 -> Quad(
                "T2",
                "TARGET 2 REACHED: ${tip.displayName}",
                "Price ₹${fmt2(livePrice)} hit Target 2 (₹${fmt2(t2)}).",
                FactorImpact.POSITIVE
            )
            isBull && t1 != null && livePrice >= t1 -> Quad(
                "T1",
                "TARGET 1 REACHED: ${tip.displayName}",
                "Price ₹${fmt2(livePrice)} hit Target 1 (₹${fmt2(t1)}).",
                FactorImpact.POSITIVE
            )
            isBear && t1 != null && livePrice <= t1 -> Quad(
                "T1",
                "TARGET 1 REACHED: ${tip.displayName}",
                "Price ₹${fmt2(livePrice)} hit Target 1 (₹${fmt2(t1)}).",
                FactorImpact.POSITIVE
            )
            eLow != null && eHigh != null && livePrice in eLow..eHigh -> Quad(
                "ENTRY",
                "ENTRY REACHED: ${tip.displayName}",
                "Price ₹${fmt2(livePrice)} is inside ${tip.action.labelEn} Entry Zone (₹${fmt2(eLow)}–₹${fmt2(eHigh)}).",
                FactorImpact.NEUTRAL
            )
            else -> return null
        }

        return milestoneKey to LiveTradeAlertEvent(
            tradeId = tip.symbol.hashCode().toLong(),
            symbol = tip.symbol,
            displayName = tip.displayName,
            title = title,
            message = msg,
            severity = severity,
            timestampEpochMs = nowEpochMs
        )
    }

    private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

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
        nowEpochMs: Long = System.currentTimeMillis(),
        dataStatus: DataStatus = DataStatus.LIVE,
        dataTimestampEpochMs: Long = nowEpochMs
    ): LiveTradeEvaluationResult {
        if (!trade.isActive || livePrice == null || livePrice <= 0.0) {
            return LiveTradeEvaluationResult(trade, null)
        }

        val dataValidation = MarketSessionEngine.validateIntradayData(dataStatus, dataTimestampEpochMs, nowEpochMs)
        val isFreshLive = dataValidation.isValid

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
        if (isFreshLive) {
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

        val validDerivatives = validatedLiveDerivatives(derivatives, nowEpochMs)
        if (alertMsg == null && validDerivatives?.pcr != null) {
            val pcr = validDerivatives.pcr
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
        val universeSymbols = NseUniverseRegistry.symbolsForUniverse(universe).distinct()
        val constituents = if (universe == MarketUniverse.NSE_ALL_ELIGIBLE && allStockQuotes.size > universeSymbols.size) {
            allStockQuotes.values.filter {
                it.price > 0.0 && it.dataStatus != DataStatus.UNAVAILABLE &&
                    (it.symbol.endsWith(".NS", ignoreCase = true) || universeSymbols.contains(it.symbol))
            }
        } else {
            universeSymbols.mapNotNull { sym ->
                allStockQuotes[sym]?.takeIf { it.price > 0.0 && it.dataStatus != DataStatus.UNAVAILABLE }
            }
        }.sortedByDescending { it.changePercent }

        val total = constituents.size
        val officialCount = if (universe == MarketUniverse.NSE_ALL_ELIGIBLE) {
            maxOf(universe.officialConstituentCount, total)
        } else {
            universe.officialConstituentCount
        }
        val missingCount = (officialCount - total).coerceAtLeast(0)
        val coveragePct = if (officialCount > 0) ((total * 100.0) / officialCount).coerceIn(0.0, 100.0) else 0.0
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

        val isComplete = officialCount > 0 && missingCount == 0
        val status = when {
            constituents.isEmpty() -> DataStatus.UNAVAILABLE
            isComplete && constituents.all { it.dataStatus == DataStatus.LIVE } -> DataStatus.LIVE
            constituents.any { it.dataStatus == DataStatus.REST_SNAPSHOT || it.dataStatus == DataStatus.LIVE } ->
                DataStatus.REST_SNAPSHOT
            constituents.all { it.dataStatus == DataStatus.EOD } -> DataStatus.EOD
            constituents.any { it.dataStatus == DataStatus.STALE } -> DataStatus.STALE
            constituents.any { it.dataStatus == DataStatus.DELAYED } -> DataStatus.DELAYED
            else -> constituents.first().dataStatus
        }
        val sources = constituents.map { it.source }.distinct()
        val source = when {
            sources.isEmpty() -> "Market Feed Adapter"
            sources.size == 1 -> sources.first()
            sources.any { it.contains("UPSTOX V3", ignoreCase = true) } &&
                sources.any { it.contains("UPSTOX REST", ignoreCase = true) } -> "UPSTOX V3 + REST"
            else -> sources.first()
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
            lastUpdatedEpochMs = maxTimestamp,
            officialCount = officialCount,
            missingCount = missingCount,
            coveragePct = coveragePct,
            dataStatus = status,
            source = source
        )
    }

    private fun validatedLiveDerivatives(
        derivatives: DerivativesChainSnapshot?,
        nowEpochMs: Long
    ): DerivativesChainSnapshot? {
        if (derivatives == null) return null
        return if (
            MarketSessionEngine.validateIntradayData(
                dataStatus = derivatives.dataStatus,
                dataTimestampEpochMs = derivatives.lastUpdatedEpochMs,
                nowEpochMs = nowEpochMs
            ).isValid
        ) derivatives else null
    }

    private fun fmt0(v: Double) = String.format(Locale.US, "%,.0f", v)
    private fun fmt1(v: Double) = String.format(Locale.US, "%.1f", v)
    private fun fmt2(v: Double) = String.format(Locale.US, "%,.2f", v)
    private fun fmtSigned(v: Double) = String.format(Locale.US, "%+.2f", v)
}
