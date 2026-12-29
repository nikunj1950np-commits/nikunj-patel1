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
        timeframe: ChartTimeframe? = ChartTimeframe.M15,
        intradayBarsBySymbol: Map<String, List<OhlcvBar>> = emptyMap(),
        scannerSetups: List<ScannerSetupResult> = emptyList()
    ): List<IntradayTipSignal> {
        val results = mutableListOf<IntradayTipSignal>()

        val monitoredIndices = buildList {
            add(Triple("^NSEI", "NIFTY 50", niftyDerivatives))
            add(Triple("^BSESN", "SENSEX", null))
            if (com.example.domain.config.FeatureFlags.bankNiftyOptionsEnabled) {
                add(Triple("^NSEBANK", "BANK NIFTY", bankNiftyDerivatives))
                add(Triple("^CNXFIN", "FINNIFTY", null))
                add(Triple("^NSEMDCP50", "MIDCAP NIFTY", null))
            }
        }

        val niftyBreadth = breadthByUniverse[MarketUniverse.NIFTY_50]
        val bankBreadth = breadthByUniverse[MarketUniverse.BANK_NIFTY]
        val sensexBreadth = breadthByUniverse[MarketUniverse.SENSEX_30]
        val scannerBySymbol = scannerSetups.associateBy { it.symbol }
        val tfMinutes = resolveTimeframeMinutes(timeframe)
        val tfLabel = timeframe?.label ?: "UNSUPPORTED"

        for ((sym, name, deriv) in monitoredIndices) {
            val idxQuote = indices[sym] ?: continue
            val intradayBars = intradayBarsBySymbol[sym].orEmpty()
            val barValidation = validateBarsForTimeframe(intradayBars, tfMinutes, tfLabel, nowEpochMs)
            val univBreadth = when (sym) {
                "^NSEBANK", "^CNXFIN" -> bankBreadth ?: niftyBreadth
                "^BSESN" -> sensexBreadth ?: niftyBreadth
                else -> niftyBreadth
            }
            results += evaluateIndexTip(
                symbol = sym,
                displayName = name,
                quote = idxQuote,
                confirmedBars = barValidation.confirmedBars,
                breadth = univBreadth,
                derivatives = deriv,
                nowEpochMs = nowEpochMs,
                timeframeLabel = tfLabel,
                timeframeMinutes = tfMinutes,
                barValidation = barValidation
            )
        }

        if (com.example.domain.config.FeatureFlags.intradayTipsStockActionsEnabled) {
            // Evaluate all supported NSE stocks & scan Top 5 Bullish + Top 5 Bearish opportunities
            val evaluatedStockMap = mutableMapOf<String, IntradayTipSignal>()
            for ((sym, stock) in stockQuotes) {
                val intradayBars = intradayBarsBySymbol[sym].orEmpty()
                val barValidation = validateBarsForTimeframe(intradayBars, tfMinutes, tfLabel, nowEpochMs)
                evaluatedStockMap[sym] = evaluateStockTip(
                    stock = stock,
                    marketBreadth = niftyBreadth,
                    nowEpochMs = nowEpochMs,
                    confirmedBars = barValidation.confirmedBars,
                    timeframeLabel = tfLabel,
                    timeframeMinutes = tfMinutes,
                    barValidation = barValidation,
                    scannerSetup = scannerBySymbol[sym]
                )
            }
            for (sym in TOP_FNO_LIQUID_STOCKS) {
                val stock = stockQuotes[sym]
                if (stock != null && !evaluatedStockMap.containsKey(sym)) {
                    val intradayBars = intradayBarsBySymbol[sym].orEmpty()
                    val barValidation = validateBarsForTimeframe(intradayBars, tfMinutes, tfLabel, nowEpochMs)
                    evaluatedStockMap[sym] = evaluateStockTip(
                        stock = stock,
                        marketBreadth = niftyBreadth,
                        nowEpochMs = nowEpochMs,
                        confirmedBars = barValidation.confirmedBars,
                        timeframeLabel = tfLabel,
                        timeframeMinutes = tfMinutes,
                        barValidation = barValidation,
                        scannerSetup = scannerBySymbol[sym]
                    )
                }
            }

            val allEvaluatedStocks = evaluatedStockMap.values.toList()
            if (allEvaluatedStocks.size <= 10) {
                results.addAll(allEvaluatedStocks)
            } else {
                val bullishStockTips = allEvaluatedStocks
                    .filter {
                        it.action == IntradayTipAction.BUY_STOCK ||
                            (it.action != IntradayTipAction.SELL_STOCK &&
                                it.confirmationIndicators.isNotEmpty() &&
                                it.confirmationIndicators.size >= it.conflictingIndicators.size)
                    }
                    .sortedByDescending { it.strengthScore }
                    .take(5)

                val bearishStockTips = allEvaluatedStocks
                    .filter { it.action == IntradayTipAction.SELL_STOCK }
                    .sortedByDescending { it.strengthScore }
                    .take(5)

                val selectedStocks = (bullishStockTips + bearishStockTips).distinctBy { it.symbol }
                results.addAll(selectedStocks)
            }
        }

        // Prioritize directional bias / actionable signals first, then indices, then highest strength score
        return results.sortedWith(
            compareByDescending<IntradayTipSignal> {
                it.action == IntradayTipAction.BULLISH_INDEX_BIAS ||
                    it.action == IntradayTipAction.BEARISH_INDEX_BIAS ||
                    it.action == IntradayTipAction.BUY_CE ||
                    it.action == IntradayTipAction.BUY_PE ||
                    it.action == IntradayTipAction.BUY_STOCK ||
                    it.action == IntradayTipAction.SELL_STOCK
            }
                .thenByDescending { it.isIndex }
                .thenByDescending { it.strengthScore }
        )
    }

    internal fun resolveTimeframeMinutes(timeframe: ChartTimeframe?): Int? = when (timeframe) {
        ChartTimeframe.M1 -> 1
        ChartTimeframe.M3 -> 3
        ChartTimeframe.M5 -> 5
        ChartTimeframe.M10 -> 10
        ChartTimeframe.M15 -> 15
        ChartTimeframe.M30 -> 30
        ChartTimeframe.H1 -> 60
        ChartTimeframe.H4 -> 240
        ChartTimeframe.D1 -> 1440
        ChartTimeframe.W1 -> null
        ChartTimeframe.MO1 -> null
        null -> null
    }

    @androidx.annotation.VisibleForTesting
    internal fun validateBarsForTimeframe(
        intradayBars: List<OhlcvBar>,
        timeframeMinutes: Int?,
        timeframeLabel: String,
        nowEpochMs: Long
    ): TechnicalIndicatorEngine.BarValidationResult {
        if (timeframeMinutes == null || timeframeMinutes <= 0) {
            return TechnicalIndicatorEngine.BarValidationResult(
                isValid = false,
                confirmedBars = emptyList(),
                failureCode = "UNSUPPORTED_TIMEFRAME",
                failureReason = "Unsupported timeframe ($timeframeLabel) — fails closed."
            )
        }
        return TechnicalIndicatorEngine.validateIntradayBarSeries(intradayBars, timeframeMinutes, nowEpochMs)
    }

    private fun filterCurrentIstSessionClosedBars(
        confirmedBars: List<OhlcvBar>,
        timeframeMinutes: Int,
        nowEpochMs: Long
    ): List<OhlcvBar> {
        if (confirmedBars.isEmpty() || nowEpochMs <= 0L || timeframeMinutes <= 0) return emptyList()
        if (timeframeMinutes.toLong() > Long.MAX_VALUE / 60_000L) return emptyList()
        val istTz = java.util.TimeZone.getTimeZone("Asia/Kolkata")
        val targetCal = java.util.Calendar.getInstance(istTz).apply { timeInMillis = nowEpochMs }
        val sessionOpenMs = (targetCal.clone() as java.util.Calendar).apply {
            set(java.util.Calendar.HOUR_OF_DAY, 9)
            set(java.util.Calendar.MINUTE, 15)
            set(java.util.Calendar.SECOND, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }.timeInMillis
        val sessionCloseMs = (targetCal.clone() as java.util.Calendar).apply {
            set(java.util.Calendar.HOUR_OF_DAY, 15)
            set(java.util.Calendar.MINUTE, 30)
            set(java.util.Calendar.SECOND, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }.timeInMillis
        val timeframeMs = timeframeMinutes.toLong() * 60_000L
        val maxSafeTimestampSec = (Long.MAX_VALUE - timeframeMs) / 1000L
        return confirmedBars.filter { bar ->
            if (bar.timestampSec <= 0L || bar.timestampSec > maxSafeTimestampSec) return@filter false
            val barStartMs = bar.timestampSec * 1000L
            val barEndMs = barStartMs + timeframeMs
            barStartMs >= sessionOpenMs && barEndMs <= sessionCloseMs && barEndMs <= nowEpochMs
        }
    }

    private fun computeGenuineSessionVwap(
        confirmedBars: List<OhlcvBar>,
        timeframeMinutes: Int?,
        nowEpochMs: Long
    ): Double? {
        if (timeframeMinutes == null || timeframeMinutes <= 0) return null
        val sessionBars = filterCurrentIstSessionClosedBars(confirmedBars, timeframeMinutes, nowEpochMs)
        if (sessionBars.isEmpty() || sessionBars.none { it.volume > 0L }) return null
        return TechnicalIndicatorEngine.calculateVwap(sessionBars)?.takeIf { it.isFinite() && it > 0.0 }
    }

    private data class MacdRegimeEvaluation(
        val isIntegrityValid: Boolean,
        val macd: Double?,
        val signal: Double?,
        val histogram: Double?,
        val isConfirmedBullish: Boolean,
        val isConfirmedBearish: Boolean,
        val isRecoveryBelowZero: Boolean,
        val isRecoveryAboveZero: Boolean
    )

    private fun evaluateMacdRegime(closes: List<Double>): MacdRegimeEvaluation {
        val macdSeries = TechnicalIndicatorEngine.calculateMacdSeries(closes)
        if (!TechnicalIndicatorEngine.validateMacdSeriesIntegrity(closes, macdSeries)) {
            return MacdRegimeEvaluation(false, null, null, null, false, false, false, false)
        }
        val lastMacd = macdSeries.macdLine.lastOrNull()?.takeIf { it.isFinite() }
        val lastSignal = macdSeries.signalLine.lastOrNull()?.takeIf { it.isFinite() }
        val lastHist = macdSeries.histogram.lastOrNull()?.takeIf { it.isFinite() }
        if (lastMacd == null || lastSignal == null || lastHist == null) {
            return MacdRegimeEvaluation(false, null, null, null, false, false, false, false)
        }
        val bullCross = lastHist > 0.0 && lastMacd > lastSignal
        val bearCross = lastHist < 0.0 && lastMacd < lastSignal
        return MacdRegimeEvaluation(
            isIntegrityValid = true,
            macd = lastMacd,
            signal = lastSignal,
            histogram = lastHist,
            isConfirmedBullish = lastMacd > 0.0 && bullCross,
            isConfirmedBearish = lastMacd < 0.0 && bearCross,
            isRecoveryBelowZero = lastMacd <= 0.0 && bullCross,
            isRecoveryAboveZero = lastMacd >= 0.0 && bearCross
        )
    }

    private fun formatStructureBlockReason(
        structureResult: TechnicalIndicatorEngine.MarketStructureResult,
        timeframeMinutes: Int?,
        availableSessionBars: Int = structureResult.sessionBarCount
    ): String {
        val required = timeframeMinutes?.let { TechnicalIndicatorEngine.minStructureBarsForTimeframe(it) }
        val tfTag = timeframeMinutes?.let { "${it}m" } ?: "tf"
        val displayCount = maxOf(structureResult.sessionBarCount, availableSessionBars)
        val countTag = if (required != null) {
            " ($displayCount/$required current-session $tfTag bars since 09:15 IST)"
        } else ""
        return "Market Structure ${structureResult.state.name} [${structureResult.reason}]$countTag"
    }

    private fun evaluateIndexTip(
        symbol: String,
        displayName: String,
        quote: IndexQuote,
        confirmedBars: List<OhlcvBar>,
        breadth: MarketBreadthSummary?,
        derivatives: DerivativesChainSnapshot?,
        nowEpochMs: Long,
        timeframeLabel: String,
        timeframeMinutes: Int?,
        barValidation: TechnicalIndicatorEngine.BarValidationResult
    ): IntradayTipSignal {
        val rawSpot = quote.price
        val spot = rawSpot ?: 0.0
        val hasValidSpot = rawSpot != null && rawSpot.isFinite() && rawSpot > 0.0
        val prevClose = quote.previousClose ?: spot

        val barsValid = barValidation.isValid && confirmedBars.isNotEmpty() && timeframeMinutes != null
        val closes = if (barsValid) confirmedBars.map { it.close } else emptyList()
        val lastClosedClose = if (barsValid) confirmedBars.lastOrNull()?.close?.takeIf { it.isFinite() && it > 0.0 } else null

        val ema9 = if (barsValid) TechnicalIndicatorEngine.calculateEma(closes, 9)?.takeIf { it.isFinite() } else null
        val ema21 = if (barsValid) TechnicalIndicatorEngine.calculateEma(closes, 21)?.takeIf { it.isFinite() } else null
        val ema50 = if (barsValid) TechnicalIndicatorEngine.calculateEma(closes, 50)?.takeIf { it.isFinite() } else null
        val ema200 = if (barsValid) TechnicalIndicatorEngine.calculateEma(closes, 200)?.takeIf { it.isFinite() } else null
        val rsi = if (barsValid) TechnicalIndicatorEngine.calculateRsi(closes, 14)?.takeIf { it.isFinite() } else null
        val macdEval = if (barsValid) evaluateMacdRegime(closes) else MacdRegimeEvaluation(false, null, null, null, false, false, false, false)
        val atr14 = if (barsValid) TechnicalIndicatorEngine.calculateAtr(confirmedBars, 14)?.takeIf { it.isFinite() && it > 0.0 } else null
        val atrPct = if (atr14 != null && hasValidSpot) (atr14 / spot) * 100.0 else null
        val supertrend = if (barsValid) TechnicalIndicatorEngine.calculateSupertrend(confirmedBars, 10, 3.0) else null
        val stBullish = supertrend?.isBullish?.lastOrNull()
        val stLevel = supertrend?.values?.lastOrNull()?.takeIf { it.isFinite() && !it.isNaN() }
        val genuineSessionVwap = if (barsValid) computeGenuineSessionVwap(confirmedBars, timeframeMinutes, nowEpochMs) else null

        val structureResult = if (barsValid) {
            TechnicalIndicatorEngine.classifyMarketStructureWithResult(confirmedBars, timeframeMinutes, nowEpochMs)
        } else {
            TechnicalIndicatorEngine.MarketStructureResult(
                state = TechnicalIndicatorEngine.MarketStructureState.MIXED_OR_UNCONFIRMED,
                reason = barValidation.failureCode ?: "INTRADAY_BARS_INVALID",
                sessionBarCount = 0,
                swingHighCount = 0,
                swingLowCount = 0
            )
        }

        val histVols = if (barsValid) confirmedBars.dropLast(1).map { it.volume }.filter { it > 0L } else emptyList()
        val lastBarVol = if (barsValid) (confirmedBars.lastOrNull()?.volume ?: 0L) else 0L
        val rvol = if (barsValid && lastBarVol > 0L && histVols.isNotEmpty()) {
            TechnicalIndicatorEngine.calculateRelativeVolume(lastBarVol, histVols)
        } else null

        val prevBar = if (barsValid && confirmedBars.size >= 2) confirmedBars[confirmedBars.size - 2] else null
        val pdh = prevBar?.high
        val pdl = prevBar?.low

        val dayHigh = quote.dayHigh ?: spot
        val dayLow = quote.dayLow ?: spot
        val dayMid = (dayHigh + dayLow) / 2.0
        val orbBullish = hasValidSpot && spot > prevClose && spot >= dayHigh - (dayHigh - dayLow) * 0.25 && dayHigh > dayLow
        val orbBearish = hasValidSpot && spot < prevClose && spot <= dayLow + (dayHigh - dayLow) * 0.25 && dayHigh > dayLow

        val (supports, resistances) = if (barsValid && hasValidSpot) {
            MarketDecisionEngine.computeSupportResistanceLevels(confirmedBars, spot)
        } else {
            emptyList<Double>() to emptyList<Double>()
        }
        val priceAction = if (barsValid && hasValidSpot) {
            TechnicalIndicatorEngine.analyzePriceActionPatterns(confirmedBars, spot, supports, resistances)
        } else {
            TechnicalIndicatorEngine.PriceActionAnalysis(
                patternName = "Unvalidated Data",
                isBreakout = false,
                isBreakdown = false,
                isBullishRetest = false,
                isBearishRetest = false,
                isFalseBreakout = false,
                isFalseBreakdown = false,
                summary = "Intraday bar validation incomplete"
            )
        }

        // Strict data-freshness safety check: NEVER issue live BUY/SELL when feed is delayed, closed, stale, missing, future, or unavailable
        val safeStatus = MarketSessionEngine.sanitizeStatusForSymbol(symbol, quote.dataStatus, nowEpochMs)
        val dataValidation = MarketSessionEngine.validateIntradayData(safeStatus, quote.lastUpdatedEpochMs, nowEpochMs)
        val isFreshLive = dataValidation.isValid
        val blockReason = dataValidation.failureReasonEn ?: safeStatus.labelEn
        val effectiveStatus = if (!hasValidSpot) DataStatus.UNAVAILABLE else safeStatus

        val validDerivatives = validatedLiveDerivatives(derivatives, nowEpochMs)

        // Integrate Options Intelligence Engine strictly when verified bars, fresh spot & fresh LIVE option chain rows exist
        val optionsIntel = if (barsValid && isFreshLive && hasValidSpot && validDerivatives != null && validDerivatives.strikeRows.isNotEmpty()) {
            AdvancedOptionsIntelligenceEngine.analyzeOptionsIntelligence(
                symbol = displayName,
                spotPrice = spot,
                rows = validDerivatives.strikeRows,
                technicals = StockTechnicals(
                    vwap = genuineSessionVwap,
                    ema9 = ema9,
                    ema21 = ema21,
                    rsi14 = rsi,
                    macdLine = macdEval.macd,
                    macdSignal = macdEval.signal,
                    macdHistogram = macdEval.histogram,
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

        val hasSyncedPrices = hasValidSpot && lastClosedClose != null
        val emaVwapBull = hasSyncedPrices &&
            ema9 != null && ema21 != null &&
            genuineSessionVwap != null &&
            lastClosedClose > ema21 && spot > ema21 && ema9 > ema21 &&
            lastClosedClose > genuineSessionVwap && spot > genuineSessionVwap
        val emaVwapBear = hasSyncedPrices &&
            ema9 != null && ema21 != null &&
            genuineSessionVwap != null &&
            lastClosedClose < ema21 && spot < ema21 && ema9 < ema21 &&
            lastClosedClose < genuineSessionVwap && spot < genuineSessionVwap

        val bullConfirmations = mutableListOf<String>()
        val bearConfirmations = mutableListOf<String>()

        if (barsValid && hasSyncedPrices) {
            if (structureResult.state == TechnicalIndicatorEngine.MarketStructureState.HIGHER_HIGH_HIGHER_LOW) {
                bullConfirmations += "Market Structure HH/HL (${structureResult.swingHighCount} SH / ${structureResult.swingLowCount} SL, ${structureResult.sessionBarCount} bars)"
            } else if (structureResult.state == TechnicalIndicatorEngine.MarketStructureState.LOWER_HIGH_LOWER_LOW) {
                bearConfirmations += "Market Structure LH/LL (${structureResult.swingHighCount} SH / ${structureResult.swingLowCount} SL, ${structureResult.sessionBarCount} bars)"
            }

            if (ema9 != null && ema21 != null) {
                if (ema9 > ema21 && lastClosedClose > ema21 && spot > ema21) {
                    bullConfirmations += "EMA 9 (${fmt2(ema9)}) > EMA 21 (${fmt2(ema21)})"
                } else if (ema9 < ema21 && lastClosedClose < ema21 && spot < ema21) {
                    bearConfirmations += "EMA 9 (${fmt2(ema9)}) < EMA 21 (${fmt2(ema21)})"
                }
            }
            if (ema50 != null) {
                if (spot > ema50 && lastClosedClose > ema50 && (ema21 == null || ema21 >= ema50)) {
                    bullConfirmations += "Above EMA 50 (${fmt2(ema50)})"
                } else if (spot < ema50 && lastClosedClose < ema50 && (ema21 == null || ema21 <= ema50)) {
                    bearConfirmations += "Below EMA 50 (${fmt2(ema50)})"
                }
            }
            if (ema200 != null) {
                if (spot > ema200 && lastClosedClose > ema200) bullConfirmations += "Long trend > EMA 200 (${fmt2(ema200)})"
                else if (spot < ema200 && lastClosedClose < ema200) bearConfirmations += "Long trend < EMA 200 (${fmt2(ema200)})"
            }
            if (genuineSessionVwap != null) {
                if (lastClosedClose > genuineSessionVwap && spot > genuineSessionVwap) {
                    bullConfirmations += "Price & Close above Session VWAP (${fmt2(genuineSessionVwap)})"
                } else if (lastClosedClose < genuineSessionVwap && spot < genuineSessionVwap) {
                    bearConfirmations += "Price & Close below Session VWAP (${fmt2(genuineSessionVwap)})"
                }
            }
            if (rsi != null) {
                if (rsi in 55.0..78.0) bullConfirmations += "RSI 14 bullish momentum (${fmt1(rsi)})"
                else if (rsi in 22.0..45.0) bearConfirmations += "RSI 14 bearish momentum (${fmt1(rsi)})"
            }
            if (macdEval.isIntegrityValid && macdEval.histogram != null) {
                if (macdEval.isConfirmedBullish) {
                    bullConfirmations += "MACD bullish regime (${fmtSigned(macdEval.histogram)})"
                } else if (macdEval.isConfirmedBearish) {
                    bearConfirmations += "MACD bearish regime (${fmtSigned(macdEval.histogram)})"
                }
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
        }

        val lowAtrChop = atrPct != null && atrPct < 0.035 && abs(quote.changePercent ?: 0.0) < 0.20
        val isSideways = lowAtrChop || (abs(quote.changePercent ?: 0.0) < 0.22 && abs(bullConfirmations.size - bearConfirmations.size) <= 1)

        val bullBlockedByStructure = structureResult.state == TechnicalIndicatorEngine.MarketStructureState.LOWER_HIGH_LOWER_LOW
        val bearBlockedByStructure = structureResult.state == TechnicalIndicatorEngine.MarketStructureState.HIGHER_HIGH_HIGHER_LOW
        val bullBlockedByMacd = macdEval.isConfirmedBearish
        val bearBlockedByMacd = macdEval.isConfirmedBullish

        val action: IntradayTipAction
        val confirmations: List<String>
        val conflicts = mutableListOf<String>()
        var primaryGateReason = ""

        // Strict ordered gates:
        // 1. Bar validation & freshness -> 2. Market structure -> 3. MACD integrity & conflict
        // -> 4. Genuine VWAP & EMA21 alignment -> 5. Sideways/false-breakout/confluence
        when {
            !hasValidSpot -> {
                action = IntradayTipAction.NO_TRADE
                confirmations = emptyList()
                primaryGateReason = if (rawSpot == null) {
                    "UNAVAILABLE: Index spot price is missing (null)"
                } else {
                    "UNAVAILABLE: Invalid or non-positive spot price"
                }
                conflicts += "$primaryGateReason — live trade signals disabled."
            }
            safeStatus == DataStatus.UNAVAILABLE ||
                dataValidation.failure == MarketSessionEngine.DataFreshnessFailure.MISSING_TIMESTAMP ||
                dataValidation.failure == MarketSessionEngine.DataFreshnessFailure.FUTURE_TIMESTAMP -> {
                action = IntradayTipAction.NO_TRADE
                confirmations = emptyList()
                primaryGateReason = blockReason
                conflicts += "$blockReason — live trade signals disabled for safety."
            }
            !barValidation.isValid && (
                barValidation.failureCode == "INVALID_OHLC_DATA" ||
                    barValidation.failureCode == "UNSUPPORTED_TIMEFRAME"
                ) -> {
                action = IntradayTipAction.NO_TRADE
                confirmations = emptyList()
                primaryGateReason = "Intraday Validation [${barValidation.failureCode}]: ${barValidation.failureReason ?: "Invalid bars"}"
                conflicts += primaryGateReason
            }
            !isFreshLive -> {
                action = IntradayTipAction.WAIT
                confirmations = emptyList()
                primaryGateReason = blockReason
                conflicts += "$blockReason — live BUY/SELL blocked until fresh LIVE data (≤15m) is available."
                if (!barValidation.isValid) {
                    conflicts += "Intraday Validation [${barValidation.failureCode ?: "UNKNOWN"}]: ${barValidation.failureReason ?: "Invalid bars"}"
                }
            }
            !barValidation.isValid -> {
                action = if (barValidation.failureCode == "INTRADAY_BARS_MISSING") {
                    IntradayTipAction.NO_TRADE
                } else {
                    IntradayTipAction.WAIT
                }
                confirmations = emptyList()
                primaryGateReason = "Intraday Validation [${barValidation.failureCode ?: "UNKNOWN"}]: ${barValidation.failureReason ?: "Invalid bars"}"
                conflicts += primaryGateReason
            }
            structureResult.state == TechnicalIndicatorEngine.MarketStructureState.MIXED_OR_UNCONFIRMED -> {
                val sessionCount = timeframeMinutes?.let { filterCurrentIstSessionClosedBars(confirmedBars, it, nowEpochMs).size } ?: 0
                action = if (structureResult.reason.startsWith("UNSUPPORTED_STRUCTURE_TIMEFRAME")) {
                    IntradayTipAction.NO_TRADE
                } else {
                    IntradayTipAction.WAIT
                }
                confirmations = emptyList()
                primaryGateReason = formatStructureBlockReason(structureResult, timeframeMinutes, sessionCount)
                conflicts += "$primaryGateReason — directional entries blocked."
            }
            !macdEval.isIntegrityValid -> {
                action = IntradayTipAction.WAIT
                confirmations = emptyList()
                primaryGateReason = "MACD integrity check failed or insufficient converged warmup"
                conflicts += "$primaryGateReason — directional entries blocked."
            }
            genuineSessionVwap == null -> {
                action = IntradayTipAction.WAIT
                confirmations = emptyList()
                primaryGateReason = "VWAP UNAVAILABLE (requires current-session >=09:15 IST candles with positive volume)"
                conflicts += "$primaryGateReason — directional entries blocked."
            }
            ema9 == null || ema21 == null || lastClosedClose == null -> {
                action = IntradayTipAction.WAIT
                confirmations = emptyList()
                primaryGateReason = "EMA 9/21 or confirmed close unavailable on validated intraday series"
                conflicts += "$primaryGateReason — directional entries blocked."
            }
            !isSideways && !priceAction.isFalseBreakout && emaVwapBull &&
                !bullBlockedByStructure && !bullBlockedByMacd &&
                bullConfirmations.size >= 4 && bullConfirmations.size >= bearConfirmations.size + 2 -> {
                // Option (b): Index-directional commentary ONLY — no CE/PE label, no strike, no option levels.
                action = IntradayTipAction.BULLISH_INDEX_BIAS
                confirmations = bullConfirmations
                conflicts += bearConfirmations
                if (macdEval.isRecoveryBelowZero && macdEval.macd != null) {
                    conflicts += "Caution: MACD below zero (${fmtSigned(macdEval.macd)}) — bullish recovery not full zero-line regime."
                }
            }
            !isSideways && !priceAction.isFalseBreakdown && emaVwapBear &&
                !bearBlockedByStructure && !bearBlockedByMacd &&
                bearConfirmations.size >= 4 && bearConfirmations.size >= bullConfirmations.size + 2 -> {
                // Option (b): Index-directional commentary ONLY — no CE/PE label, no strike, no option levels.
                action = IntradayTipAction.BEARISH_INDEX_BIAS
                confirmations = bearConfirmations
                conflicts += bullConfirmations
                if (macdEval.isRecoveryAboveZero && macdEval.macd != null) {
                    conflicts += "Caution: MACD above zero (${fmtSigned(macdEval.macd)}) — bearish recovery not full zero-line regime."
                }
            }
            else -> {
                action = if (priceAction.isFalseBreakout || priceAction.isFalseBreakdown) IntradayTipAction.NO_TRADE else IntradayTipAction.WAIT
                confirmations = emptyList()
                if (bullBlockedByStructure) conflicts += "Market Structure LOWER_HIGH_LOWER_LOW blocks bullish bias."
                if (bearBlockedByStructure) conflicts += "Market Structure HIGHER_HIGH_HIGHER_LOW blocks bearish bias."
                if (bullBlockedByMacd) conflicts += "Confirmed Bearish MACD regime blocks bullish bias."
                if (bearBlockedByMacd) conflicts += "Confirmed Bullish MACD regime blocks bearish bias."
                if (macdEval.isRecoveryBelowZero && macdEval.macd != null) {
                    conflicts += "MACD bullish recovery below zero (${fmtSigned(macdEval.macd)}) is not a confirmed bullish regime."
                }
                if (macdEval.isRecoveryAboveZero && macdEval.macd != null) {
                    conflicts += "MACD bearish recovery above zero (${fmtSigned(macdEval.macd)}) is not a confirmed bearish regime."
                }
                if (!emaVwapBull && !emaVwapBear) {
                    conflicts += "Confirmed close, live spot, EMA 9/21 and genuine session VWAP are not synchronized."
                }
                if (priceAction.isFalseBreakout) conflicts += "Bull Trap / False Breakout detected — avoid chasing upside."
                if (priceAction.isFalseBreakdown) conflicts += "Bear Trap / False Breakdown detected — avoid chasing downside."
                if (isSideways) conflicts += "Sideways/low-ATR chop (${fmtSigned(quote.changePercent ?: 0.0)}%) — avoiding low-edge trade."
                if (bullConfirmations.size < 4 && bearConfirmations.size < 4) {
                    conflicts += "Fewer than 4 multi-indicator confirmations aligned."
                }
                primaryGateReason = conflicts.firstOrNull() ?: "Multi-gate confluence not aligned"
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
        val isDirectionalBias = action == IntradayTipAction.BULLISH_INDEX_BIAS || action == IntradayTipAction.BEARISH_INDEX_BIAS
        val tier = when {
            isDirectionalBias && strengthScore >= 75 -> SignalStrengthTier.HIGH
            isDirectionalBias && strengthScore >= 55 -> SignalStrengthTier.MODERATE
            else -> SignalStrengthTier.WEAK
        }

        val isActionableIndexSignal = isDirectionalBias
        val stText = when {
            !hasValidSpot || !barsValid || !isFreshLive -> "Unavailable / Blocked"
            action == IntradayTipAction.WAIT || action == IntradayTipAction.NO_TRADE -> "Unavailable / Blocked"
            stLevel != null && stBullish != null && isActionableIndexSignal ->
                "${if (stBullish) "Bullish" else "Bearish"} (${fmt2(stLevel)})"
            else -> "Insufficient bars"
        }

        val orbText = when {
            !hasValidSpot || !barsValid || !isFreshLive -> "Unavailable / Blocked"
            !isActionableIndexSignal -> "Blocked — Inside Range / Unconfirmed (Mid ${fmt2(dayMid)})"
            orbBullish -> "Bullish Breakout (Day H ${fmt2(dayHigh)})"
            orbBearish -> "Bearish Breakdown (Day L ${fmt2(dayLow)})"
            else -> "Inside Range (Mid ${fmt2(dayMid)})"
        }

        val pdhPdlText = if (pdh != null && pdl != null) "PDH ${fmt2(pdh)} | PDL ${fmt2(pdl)}" else "PDH/PDL unavailable"
        val pcr = validDerivatives?.pcr
        val oiText = if (pcr != null) {
            "PCR ${fmt2(pcr)} • MaxPain ${validDerivatives.maxPainStrike?.let { fmt0(it) } ?: "—"}" +
                (optionsIntel?.expiryRiskNote?.let { " • $it" } ?: "")
        } else {
            "NSE F&O OI unavailable (live verified feed required)"
        }

        val cancelList = when (action) {
            IntradayTipAction.BULLISH_INDEX_BIAS -> listOf(
                "Bias invalidates if candle closes below Session VWAP (${genuineSessionVwap?.let { fmt2(it) } ?: "—"})",
                "Bias weakens if EMA 9 crosses below EMA 21 or market structure breaks lower",
                "Commentary only — use the verified NIFTY/SENSEX Options Engine for any CE/PE levels."
            )
            IntradayTipAction.BEARISH_INDEX_BIAS -> listOf(
                "Bias invalidates if candle reclaims Session VWAP (${genuineSessionVwap?.let { fmt2(it) } ?: "—"})",
                "Bias weakens if EMA 9 crosses above EMA 21 or market structure breaks higher",
                "Commentary only — use the verified NIFTY/SENSEX Options Engine for any CE/PE levels."
            )
            else -> listOf(
                if (!isFreshLive) "Do not take live trade ($blockReason — fresh LIVE feed required)."
                else "Blocked: $primaryGateReason"
            )
        }

        // Option (b): Never attach strike, option type, expiry, or premium to index-point commentary.
        val recStrike: Double? = null
        val optType: String? = null
        val optExpiry: String? = null
        val optPremium: Double? = null

        val trendText = when (action) {
            IntradayTipAction.BULLISH_INDEX_BIAS ->
                if (ema50 != null && ema9 != null && ema21 != null && ema9 > ema21 && spot > ema50) {
                    "Strong Bullish Index Bias (HH/HL • Above EMA 50 & Session VWAP)"
                } else {
                    "Bullish Index Bias (HH/HL • Session VWAP & EMA 9 > 21)"
                }
            IntradayTipAction.BEARISH_INDEX_BIAS ->
                if (ema50 != null && ema9 != null && ema21 != null && ema9 < ema21 && spot < ema50) {
                    "Strong Bearish Index Bias (LH/LL • Below EMA 50 & Session VWAP)"
                } else {
                    "Bearish Index Bias (LH/LL • Below Session VWAP & EMA 9 < 21)"
                }
            IntradayTipAction.NO_TRADE -> "No Trade — Blocked ($primaryGateReason)"
            IntradayTipAction.WAIT -> "Neutral / Blocked ($primaryGateReason)"
            else -> "Neutral / Range-Bound"
        }

        val entryCond = when (action) {
            IntradayTipAction.BULLISH_INDEX_BIAS ->
                "Index directional commentary only (above Session VWAP ${genuineSessionVwap?.let { fmt2(it) } ?: "—"} & EMA 21). No CE/PE strike or option entry levels here."
            IntradayTipAction.BEARISH_INDEX_BIAS ->
                "Index directional commentary only (below Session VWAP ${genuineSessionVwap?.let { fmt2(it) } ?: "—"} & EMA 21). No CE/PE strike or option entry levels here."
            else ->
                if (!isFreshLive) "Entry blocked ($blockReason): requires fresh LIVE feed (≤15m)."
                else "Entry blocked: $primaryGateReason"
        }

        val snapshotLine = buildString {
            append("EMA9 ${ema9?.let { fmt2(it) } ?: "—"} • EMA21 ${ema21?.let { fmt2(it) } ?: "—"}")
            if (ema50 != null) append(" • EMA50 ${fmt2(ema50)}")
            if (ema200 != null) append(" • EMA200 ${fmt2(ema200)}")
            append(" • ${genuineSessionVwap?.let { "VWAP ${fmt2(it)}" } ?: "VWAP UNAVAILABLE"}")
            append(" • RSI ${rsi?.let { fmt1(it) } ?: "—"}")
            append(" • ${macdEval.histogram?.let { "MACD ${fmtSigned(it)}" } ?: "MACD UNAVAILABLE"}")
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
                !hasValidSpot -> "NO TRADE — $primaryGateReason."
                !barValidation.isValid -> "Blocked ($primaryGateReason)."
                !isFreshLive -> "Safety Hold ($blockReason) — live intraday BUY/SELL suppressed until fresh LIVE quote (≤15m)."
                action == IntradayTipAction.NO_TRADE -> "No Trade — $primaryGateReason."
                action == IntradayTipAction.WAIT -> "WAIT — $primaryGateReason."
                else -> "Valid for current intraday session (until 15:15 IST) while price respects Entry Zone & Session VWAP."
            },
            cancellationConditions = cancelList,
            dataStatus = effectiveStatus,
            source = quote.source,
            timeframe = timeframeLabel,
            setupType = when (action) {
                IntradayTipAction.BULLISH_INDEX_BIAS -> if (priceAction.isBullishRetest) "Breakout Retest • Index Commentary" else "Bullish Index Directional Commentary"
                IntradayTipAction.BEARISH_INDEX_BIAS -> if (priceAction.isBearishRetest) "Breakdown Retest • Index Commentary" else "Bearish Index Directional Commentary"
                IntradayTipAction.WAIT -> "Waiting ($primaryGateReason)"
                IntradayTipAction.NO_TRADE -> if (priceAction.isFalseBreakout || priceAction.isFalseBreakdown) priceAction.patternName else "No Trade / Validation Blocked"
                else -> "Index Commentary"
            },
            recommendedStrike = recStrike,
            optionType = optType,
            optionExpiry = optExpiry,
            optionPremium = optPremium,
            trendSummary = trendText,
            entryConfirmationCondition = entryCond,
            indicatorSnapshotSummary = snapshotLine,
            supportResistanceSummary = srText,
            candlePatternSummary = when {
                !hasValidSpot -> "Unavailable (spot price missing or invalid)."
                !isFreshLive -> "Unavailable / Stale ($blockReason — fresh LIVE feed required)."
                !barsValid -> "Unavailable (${barValidation.failureCode ?: "INTRADAY_BARS_INVALID"})."
                !isActionableIndexSignal -> "Pattern unavailable — signal blocked"
                else -> priceAction.summary
            },
            isDataDelayedOrStale = !isFreshLive
        )
    }

    @androidx.annotation.VisibleForTesting
    internal fun evaluateStockTip(
        stock: StockQuote,
        marketBreadth: MarketBreadthSummary?,
        nowEpochMs: Long,
        confirmedBars: List<OhlcvBar>,
        timeframeLabel: String,
        timeframeMinutes: Int?,
        barValidation: TechnicalIndicatorEngine.BarValidationResult,
        scannerSetup: ScannerSetupResult? = null
    ): IntradayTipSignal {
        val price = stock.price
        val hasValidSpot = price.isFinite() && price > 0.0
        val barsValid = barValidation.isValid && confirmedBars.isNotEmpty() && timeframeMinutes != null
        val closes = if (barsValid) confirmedBars.map { it.close } else emptyList()
        val lastClosedClose = if (barsValid) confirmedBars.lastOrNull()?.close?.takeIf { it.isFinite() && it > 0.0 } else null

        // Strictly validated intraday indicators — NEVER fall back to daily/precomputed stock.technicals
        val ema9 = if (barsValid) TechnicalIndicatorEngine.calculateEma(closes, 9)?.takeIf { it.isFinite() } else null
        val ema21 = if (barsValid) TechnicalIndicatorEngine.calculateEma(closes, 21)?.takeIf { it.isFinite() } else null
        val ema50 = if (barsValid) TechnicalIndicatorEngine.calculateEma(closes, 50)?.takeIf { it.isFinite() } else null
        val ema200 = if (barsValid) TechnicalIndicatorEngine.calculateEma(closes, 200)?.takeIf { it.isFinite() } else null
        val rsi14 = if (barsValid) TechnicalIndicatorEngine.calculateRsi(closes, 14)?.takeIf { it.isFinite() } else null
        val macdEval = if (barsValid) evaluateMacdRegime(closes) else MacdRegimeEvaluation(false, null, null, null, false, false, false, false)
        val genuineSessionVwap = if (barsValid) computeGenuineSessionVwap(confirmedBars, timeframeMinutes, nowEpochMs) else null
        val atr14 = if (barsValid) TechnicalIndicatorEngine.calculateAtr(confirmedBars, 14)?.takeIf { it.isFinite() && it > 0.0 } else null
        val atrPct = if (atr14 != null && hasValidSpot) (atr14 / price) * 100.0 else null
        val supertrend = if (barsValid) TechnicalIndicatorEngine.calculateSupertrend(confirmedBars, 10, 3.0) else null
        val stBullish = supertrend?.isBullish?.lastOrNull()
        val stLevel = supertrend?.values?.lastOrNull()?.takeIf { it.isFinite() && !it.isNaN() }

        val structureResult = if (barsValid) {
            TechnicalIndicatorEngine.classifyMarketStructureWithResult(confirmedBars, timeframeMinutes, nowEpochMs)
        } else {
            TechnicalIndicatorEngine.MarketStructureResult(
                state = TechnicalIndicatorEngine.MarketStructureState.MIXED_OR_UNCONFIRMED,
                reason = barValidation.failureCode ?: "INTRADAY_BARS_INVALID",
                sessionBarCount = 0,
                swingHighCount = 0,
                swingLowCount = 0
            )
        }

        val rvol = if (barsValid) {
            val histVols = confirmedBars.dropLast(1).map { it.volume }.filter { it > 0L }
            val lastVol = confirmedBars.lastOrNull()?.volume ?: 0L
            if (lastVol > 0L && histVols.isNotEmpty()) {
                TechnicalIndicatorEngine.calculateRelativeVolume(lastVol, histVols)
            } else {
                null
            }
        } else {
            null
        }

        val (supports, resistances) = if (barsValid && hasValidSpot) {
            MarketDecisionEngine.computeSupportResistanceLevels(confirmedBars, price)
        } else {
            emptyList<Double>() to emptyList<Double>()
        }
        val priceAction = if (barsValid && hasValidSpot) {
            TechnicalIndicatorEngine.analyzePriceActionPatterns(confirmedBars, price, supports, resistances)
        } else {
            TechnicalIndicatorEngine.PriceActionAnalysis(
                patternName = "Unvalidated Data",
                isBreakout = false,
                isBreakdown = false,
                isBullishRetest = false,
                isBearishRetest = false,
                isFalseBreakout = false,
                isFalseBreakdown = false,
                summary = "Intraday bar validation incomplete"
            )
        }

        val ema9Series = if (barsValid) TechnicalIndicatorEngine.calculateEmaSeries(closes, 9) else emptyList()
        val ema21Series = if (barsValid) TechnicalIndicatorEngine.calculateEmaSeries(closes, 21) else emptyList()
        val prevEma9 = if (ema9Series.size >= 2) ema9Series[ema9Series.size - 2].takeIf { it.isFinite() && !it.isNaN() } else null
        val prevEma21 = if (ema21Series.size >= 2) ema21Series[ema21Series.size - 2].takeIf { it.isFinite() && !it.isNaN() } else null
        val freshEmaBullCross = barsValid && ema9 != null && ema21 != null && prevEma9 != null && prevEma21 != null &&
            prevEma9 <= prevEma21 && ema9 > ema21
        val freshEmaBearCross = barsValid && ema9 != null && ema21 != null && prevEma9 != null && prevEma21 != null &&
            prevEma9 >= prevEma21 && ema9 < ema21

        val safeStatus = MarketSessionEngine.sanitizeStatusForSymbol(stock.symbol, stock.dataStatus, nowEpochMs)
        val dataValidation = MarketSessionEngine.validateIntradayData(safeStatus, stock.lastUpdatedEpochMs, nowEpochMs)
        val isFreshLive = dataValidation.isValid
        val blockReason = dataValidation.failureReasonEn ?: safeStatus.labelEn

        val hasSyncedPrices = hasValidSpot && lastClosedClose != null
        val emaVwapBull = hasSyncedPrices &&
            ema9 != null && ema21 != null &&
            genuineSessionVwap != null &&
            lastClosedClose > ema21 && price > ema21 && ema9 > ema21 &&
            lastClosedClose > genuineSessionVwap && price > genuineSessionVwap
        val emaVwapBear = hasSyncedPrices &&
            ema9 != null && ema21 != null &&
            genuineSessionVwap != null &&
            lastClosedClose < ema21 && price < ema21 && ema9 < ema21 &&
            lastClosedClose < genuineSessionVwap && price < genuineSessionVwap

        val bull = mutableListOf<String>()
        val bear = mutableListOf<String>()
        val volBreakout = barsValid && (rvol ?: 0.0) >= 1.35
        val range = (stock.dayHigh - stock.dayLow).coerceAtLeast(0.01)
        val posInRange = (price - stock.dayLow) / range

        if (barsValid && hasSyncedPrices) {
            if (structureResult.state == TechnicalIndicatorEngine.MarketStructureState.HIGHER_HIGH_HIGHER_LOW) {
                bull += "Market Structure HH/HL (${structureResult.swingHighCount} SH / ${structureResult.swingLowCount} SL, ${structureResult.sessionBarCount} bars)"
            } else if (structureResult.state == TechnicalIndicatorEngine.MarketStructureState.LOWER_HIGH_LOWER_LOW) {
                bear += "Market Structure LH/LL (${structureResult.swingHighCount} SH / ${structureResult.swingLowCount} SL, ${structureResult.sessionBarCount} bars)"
            }

            if (ema9 != null && ema21 != null) {
                if (ema9 > ema21 && lastClosedClose > ema21 && price > ema21) {
                    bull += if (freshEmaBullCross) "Fresh EMA 9/21 Bullish Crossover" else "EMA 9 > EMA 21"
                } else if (ema9 < ema21 && lastClosedClose < ema21 && price < ema21) {
                    bear += if (freshEmaBearCross) "Fresh EMA 9/21 Bearish Crossover" else "EMA 9 < EMA 21"
                }
            }
            if (ema50 != null) {
                if (price > ema50 && lastClosedClose > ema50) bull += "Above EMA 50 (₹${fmt2(ema50)})"
                else if (price < ema50 && lastClosedClose < ema50) bear += "Below EMA 50 (₹${fmt2(ema50)})"
            }
            if (ema200 != null) {
                if (price > ema200 && lastClosedClose > ema200) bull += "Above EMA 200 (₹${fmt2(ema200)})"
                else if (price < ema200 && lastClosedClose < ema200) bear += "Below EMA 200 (₹${fmt2(ema200)})"
            }
            if (genuineSessionVwap != null) {
                if (lastClosedClose > genuineSessionVwap && price > genuineSessionVwap) {
                    bull += "Above Session VWAP (₹${fmt2(genuineSessionVwap)})"
                } else if (lastClosedClose < genuineSessionVwap && price < genuineSessionVwap) {
                    bear += "Below Session VWAP (₹${fmt2(genuineSessionVwap)})"
                }
            }
            if (rsi14 != null) {
                if (rsi14 in 55.0..78.0) bull += "RSI 14 Bullish (${fmt1(rsi14)})"
                else if (rsi14 in 22.0..45.0) bear += "RSI 14 Bearish (${fmt1(rsi14)})"
            }
            if (macdEval.isIntegrityValid && macdEval.histogram != null) {
                if (macdEval.isConfirmedBullish) bull += "MACD Bullish Regime (${fmtSigned(macdEval.histogram)})"
                else if (macdEval.isConfirmedBearish) bear += "MACD Bearish Regime (${fmtSigned(macdEval.histogram)})"
            }
            if (volBreakout) {
                if (stock.changePercent > 0.4) bull += "Volume Breakout (${fmt2(rvol!!)}x avg)"
                else if (stock.changePercent < -0.4) bear += "High-Volume Breakdown (${fmt2(rvol!!)}x avg)"
            }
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
        }

        val lowAtrChop = atrPct != null && atrPct < 0.04 && abs(stock.changePercent) < 0.25
        val isSideways = lowAtrChop || (abs(stock.changePercent) < 0.35 && abs(bull.size - bear.size) <= 1)

        val bullBlockedByStructure = structureResult.state == TechnicalIndicatorEngine.MarketStructureState.LOWER_HIGH_LOWER_LOW
        val bearBlockedByStructure = structureResult.state == TechnicalIndicatorEngine.MarketStructureState.HIGHER_HIGH_HIGHER_LOW
        val bullBlockedByMacd = macdEval.isConfirmedBearish
        val bearBlockedByMacd = macdEval.isConfirmedBullish

        val action: IntradayTipAction
        val confirmations: List<String>
        val conflicts = mutableListOf<String>()
        var primaryGateReason = ""

        when {
            !hasValidSpot -> {
                action = IntradayTipAction.NO_TRADE
                confirmations = emptyList()
                primaryGateReason = "Invalid or non-positive stock price"
                conflicts += "$primaryGateReason — trade signal suppressed."
            }
            safeStatus == DataStatus.UNAVAILABLE ||
                dataValidation.failure == MarketSessionEngine.DataFreshnessFailure.MISSING_TIMESTAMP ||
                dataValidation.failure == MarketSessionEngine.DataFreshnessFailure.FUTURE_TIMESTAMP -> {
                action = IntradayTipAction.NO_TRADE
                confirmations = emptyList()
                primaryGateReason = blockReason
                conflicts += "$blockReason — trade signal suppressed for safety."
            }
            !barValidation.isValid && (
                barValidation.failureCode == "INVALID_OHLC_DATA" ||
                    barValidation.failureCode == "UNSUPPORTED_TIMEFRAME"
                ) -> {
                action = IntradayTipAction.NO_TRADE
                confirmations = emptyList()
                primaryGateReason = "Intraday Validation [${barValidation.failureCode}]: ${barValidation.failureReason ?: "Invalid bars"}"
                conflicts += primaryGateReason
            }
            !isFreshLive -> {
                action = IntradayTipAction.WAIT
                confirmations = emptyList()
                primaryGateReason = blockReason
                conflicts += "$blockReason — live BUY/SELL blocked until fresh LIVE data (≤15m)."
                if (!barValidation.isValid) {
                    conflicts += "Intraday Validation [${barValidation.failureCode ?: "UNKNOWN"}]: ${barValidation.failureReason ?: "Invalid bars"}"
                }
            }
            !barValidation.isValid -> {
                action = if (barValidation.failureCode == "INTRADAY_BARS_MISSING") {
                    IntradayTipAction.NO_TRADE
                } else {
                    IntradayTipAction.WAIT
                }
                confirmations = emptyList()
                primaryGateReason = "Intraday Validation [${barValidation.failureCode ?: "UNKNOWN"}]: ${barValidation.failureReason ?: "Invalid bars"}"
                conflicts += primaryGateReason
            }
            structureResult.state == TechnicalIndicatorEngine.MarketStructureState.MIXED_OR_UNCONFIRMED -> {
                val sessionCount = timeframeMinutes?.let { filterCurrentIstSessionClosedBars(confirmedBars, it, nowEpochMs).size } ?: 0
                action = if (structureResult.reason.startsWith("UNSUPPORTED_STRUCTURE_TIMEFRAME")) {
                    IntradayTipAction.NO_TRADE
                } else {
                    IntradayTipAction.WAIT
                }
                confirmations = emptyList()
                primaryGateReason = formatStructureBlockReason(structureResult, timeframeMinutes, sessionCount)
                conflicts += "$primaryGateReason — directional entries blocked."
            }
            !macdEval.isIntegrityValid -> {
                action = IntradayTipAction.WAIT
                confirmations = emptyList()
                primaryGateReason = "MACD integrity check failed or insufficient converged warmup"
                conflicts += "$primaryGateReason — directional entries blocked."
            }
            genuineSessionVwap == null -> {
                action = IntradayTipAction.WAIT
                confirmations = emptyList()
                primaryGateReason = "VWAP UNAVAILABLE (requires current-session >=09:15 IST candles with positive volume)"
                conflicts += "$primaryGateReason — directional entries blocked."
            }
            ema9 == null || ema21 == null || lastClosedClose == null -> {
                action = IntradayTipAction.WAIT
                confirmations = emptyList()
                primaryGateReason = "EMA 9/21 or confirmed close unavailable on validated intraday series"
                conflicts += "$primaryGateReason — directional entries blocked."
            }
            !isSideways && !priceAction.isFalseBreakout && emaVwapBull &&
                !bullBlockedByStructure && !bullBlockedByMacd &&
                bull.size >= 4 && bull.size >= bear.size + 2 -> {
                action = IntradayTipAction.BUY_STOCK
                confirmations = bull
                conflicts += bear
                if (macdEval.isRecoveryBelowZero && macdEval.macd != null) {
                    conflicts += "Caution: MACD below zero (${fmtSigned(macdEval.macd)}) — bullish recovery not full zero-line regime."
                }
            }
            !isSideways && !priceAction.isFalseBreakdown && emaVwapBear &&
                !bearBlockedByStructure && !bearBlockedByMacd &&
                bear.size >= 4 && bear.size >= bull.size + 2 -> {
                action = IntradayTipAction.SELL_STOCK
                confirmations = bear
                conflicts += bull
                if (macdEval.isRecoveryAboveZero && macdEval.macd != null) {
                    conflicts += "Caution: MACD above zero (${fmtSigned(macdEval.macd)}) — bearish recovery not full zero-line regime."
                }
            }
            else -> {
                action = if (priceAction.isFalseBreakout || priceAction.isFalseBreakdown) IntradayTipAction.NO_TRADE else IntradayTipAction.WAIT
                confirmations = emptyList()
                if (bullBlockedByStructure) conflicts += "Market Structure LOWER_HIGH_LOWER_LOW blocks BUY_STOCK."
                if (bearBlockedByStructure) conflicts += "Market Structure HIGHER_HIGH_HIGHER_LOW blocks SELL_STOCK."
                if (bullBlockedByMacd) conflicts += "Confirmed Bearish MACD regime blocks BUY_STOCK."
                if (bearBlockedByMacd) conflicts += "Confirmed Bullish MACD regime blocks SELL_STOCK."
                if (macdEval.isRecoveryBelowZero && macdEval.macd != null) {
                    conflicts += "MACD bullish recovery below zero (${fmtSigned(macdEval.macd)}) is not a confirmed bullish regime."
                }
                if (macdEval.isRecoveryAboveZero && macdEval.macd != null) {
                    conflicts += "MACD bearish recovery above zero (${fmtSigned(macdEval.macd)}) is not a confirmed bearish regime."
                }
                if (!emaVwapBull && !emaVwapBear) {
                    conflicts += "Confirmed close, live price, EMA 9/21 and genuine session VWAP are not synchronized."
                }
                if (priceAction.isFalseBreakout) conflicts += "False Breakout (Bull Trap) detected — avoid chasing."
                if (priceAction.isFalseBreakdown) conflicts += "False Breakdown (Bear Trap) detected — avoid chasing."
                if (isSideways) conflicts += "Sideways consolidation (${fmtSigned(stock.changePercent)}%) — no forced entry."
                if (bull.size < 4 && bear.size < 4) conflicts += "Requires >=4 confirming indicators."
                primaryGateReason = conflicts.firstOrNull() ?: "Multi-gate confluence not aligned"
            }
        }

        val atrRisk = atr14?.let { it * 1.15 } ?: ((stock.dayHigh - stock.dayLow).coerceAtLeast(0.0) * 0.45)
        val riskUnit = atrRisk.coerceAtLeast(if (hasValidSpot) price * 0.008 else 1.0)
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

        val setupType = when (action) {
            IntradayTipAction.BUY_STOCK -> when {
                priceAction.isBullishRetest -> "Breakout & Bullish Retest"
                posInRange >= 0.78 && stock.changePercent > 0.5 -> "Opening Range Breakout (ORB)"
                volBreakout && stock.changePercent > 0.4 -> "Volume Expansion Breakout"
                freshEmaBullCross -> "EMA 9/21 Bullish Crossover"
                else -> "VWAP & EMA Trend Continuation"
            }
            IntradayTipAction.SELL_STOCK -> when {
                priceAction.isBearishRetest -> "Breakdown & Bearish Retest"
                posInRange <= 0.22 && stock.changePercent < -0.5 -> "Opening Range Breakdown (ORB)"
                volBreakout && stock.changePercent < -0.4 -> "High-Volume Breakdown"
                freshEmaBearCross -> "EMA 9/21 Bearish Crossover"
                else -> "VWAP & EMA Breakdown Continuation"
            }
            IntradayTipAction.NO_TRADE -> when {
                priceAction.isFalseBreakout -> "False Breakout (Bull Trap)"
                priceAction.isFalseBreakdown -> "False Breakdown (Bear Trap)"
                else -> "No Trade / Validation Blocked"
            }
            else -> "Waiting ($primaryGateReason)"
        }

        val trendText = when (action) {
            IntradayTipAction.BUY_STOCK ->
                if (ema50 != null && ema9 != null && ema21 != null && ema9 > ema21 && price > ema50) {
                    "Strong Bullish (HH/HL • Above EMA 9/21/50 & Session VWAP)"
                } else {
                    "Bullish (HH/HL • Above Session VWAP & EMA 9>21)"
                }
            IntradayTipAction.SELL_STOCK ->
                if (ema50 != null && ema9 != null && ema21 != null && ema9 < ema21 && price < ema50) {
                    "Strong Bearish (LH/LL • Below EMA 9/21/50 & Session VWAP)"
                } else {
                    "Bearish (LH/LL • Below Session VWAP & EMA 9<21)"
                }
            IntradayTipAction.NO_TRADE -> "No Trade — Blocked ($primaryGateReason)"
            IntradayTipAction.WAIT -> "Neutral / Blocked ($primaryGateReason)"
            else -> "Neutral / Consolidating"
        }

        val isActionableStockSignal = action == IntradayTipAction.BUY_STOCK || action == IntradayTipAction.SELL_STOCK
        val stText = when {
            !hasValidSpot || !barsValid || !isFreshLive -> "Unavailable / Blocked"
            action == IntradayTipAction.WAIT || action == IntradayTipAction.NO_TRADE -> "Unavailable / Blocked"
            stLevel != null && stBullish != null && isActionableStockSignal ->
                "${if (stBullish) "Bullish" else "Bearish"} (₹${fmt2(stLevel)})"
            else -> "Insufficient bars"
        }

        val entryCond = when (action) {
            IntradayTipAction.BUY_STOCK ->
                "Enter ₹${entryLow?.let { fmt2(it) } ?: fmt2(price)}–${entryHigh?.let { fmt2(it) } ?: fmt2(price)} on $timeframeLabel close above Session VWAP (₹${genuineSessionVwap?.let { fmt2(it) } ?: "—"}) with volume."
            IntradayTipAction.SELL_STOCK ->
                "Enter ₹${entryLow?.let { fmt2(it) } ?: fmt2(price)}–${entryHigh?.let { fmt2(it) } ?: fmt2(price)} on $timeframeLabel close below Session VWAP (₹${genuineSessionVwap?.let { fmt2(it) } ?: "—"}) with supply."
            else ->
                if (!isFreshLive) "Entry blocked ($blockReason): requires fresh LIVE feed (≤15m)."
                else "Entry blocked: $primaryGateReason"
        }

        val snapshotLine = buildString {
            append("EMA9 ${ema9?.let { fmt2(it) } ?: "—"} • EMA21 ${ema21?.let { fmt2(it) } ?: "—"}")
            if (ema50 != null) append(" • EMA50 ${fmt2(ema50)}")
            if (ema200 != null) append(" • EMA200 ${fmt2(ema200)}")
            append(" • ${genuineSessionVwap?.let { "VWAP ₹${fmt2(it)}" } ?: "VWAP UNAVAILABLE"}")
            append(" • RSI ${rsi14?.let { fmt1(it) } ?: "—"}")
            append(" • ${macdEval.histogram?.let { "MACD ${fmtSigned(it)}" } ?: "MACD UNAVAILABLE"}")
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
            supertrendSummary = stText,
            orbSummary = "Day H ₹${fmt2(stock.dayHigh)} • Day L ₹${fmt2(stock.dayLow)}",
            pdhPdlSummary = "Prev Close ₹${fmt2(stock.previousClose)}",
            oiPcrSummary = if (lot != null) "NSE F&O Lot: $lot • Tap Chart & Options for chain" else "Cash Equity",
            signalTimestampEpochMs = nowEpochMs,
            dataTimestampEpochMs = stock.lastUpdatedEpochMs,
            validityNote = when {
                !hasValidSpot -> "NO TRADE — $primaryGateReason."
                !barValidation.isValid -> "Blocked ($primaryGateReason)."
                !isFreshLive -> "Safety Hold ($blockReason) — live BUY/SELL suppressed until fresh LIVE quote (≤15m)."
                action == IntradayTipAction.NO_TRADE -> "NO TRADE — $primaryGateReason."
                action == IntradayTipAction.WAIT -> "WAIT — $primaryGateReason."
                else -> "Intraday setup valid until 15:15 IST if price stays aligned with Session VWAP & Stop Loss."
            },
            cancellationConditions = when (action) {
                IntradayTipAction.BUY_STOCK -> listOf(
                    "Invalidate below Session VWAP (₹${genuineSessionVwap?.let { fmt2(it) } ?: "—"}) or Stop Loss ₹${sl?.let { fmt2(it) } ?: "—"}",
                    "Cancel if EMA 9 reverses below EMA 21 on $timeframeLabel"
                )
                IntradayTipAction.SELL_STOCK -> listOf(
                    "Invalidate above Session VWAP (₹${genuineSessionVwap?.let { fmt2(it) } ?: "—"}) or Stop Loss ₹${sl?.let { fmt2(it) } ?: "—"}",
                    "Cancel if EMA 9 reverses above EMA 21 on $timeframeLabel"
                )
                else -> listOf(
                    if (!isFreshLive) "Live signals blocked ($blockReason)."
                    else "Blocked: $primaryGateReason"
                )
            },
            dataStatus = safeStatus,
            source = stock.source,
            timeframe = timeframeLabel,
            setupType = setupType,
            trendSummary = trendText,
            entryConfirmationCondition = entryCond,
            indicatorSnapshotSummary = snapshotLine,
            supportResistanceSummary = srText,
            candlePatternSummary = when {
                !hasValidSpot -> "Unavailable (spot price missing or invalid)."
                !isFreshLive -> "Unavailable / Stale ($blockReason — fresh LIVE feed required)."
                !barsValid -> "Unavailable (${barValidation.failureCode ?: "INTRADAY_BARS_INVALID"})."
                !isActionableStockSignal -> "Pattern unavailable — signal blocked"
                else -> priceAction.summary
            },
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
            IntradayTipAction.WAIT,
            IntradayTipAction.NO_TRADE,
            IntradayTipAction.BULLISH_INDEX_BIAS,
            IntradayTipAction.BEARISH_INDEX_BIAS -> TradeLevels(null, null, null, null, null, null, "—")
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
            isSufficientCoverage = officialCount > 0 &&
                constituents.size * 100.0 / officialCount >= when (universe) {
                    MarketUniverse.NIFTY_50 -> 90.0
                    MarketUniverse.NIFTY_500 -> 80.0
                    else -> 75.0
                },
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
