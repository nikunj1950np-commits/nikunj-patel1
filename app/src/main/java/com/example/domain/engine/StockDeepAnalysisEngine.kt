package com.example.domain.engine

import com.example.domain.model.ChartDiagnosticsTelemetry
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.DataStatus
import com.example.domain.model.OfficialNewsItem
import com.example.domain.model.StockDeepAnalysis
import com.example.domain.model.StockQuote
import com.example.domain.model.StockRecommendation
import com.example.domain.model.TimeframeTrend
import java.util.Locale
import kotlin.math.abs

/**
 * Module 4 & Phase 5.8 Engine: Multi-timeframe NSE & Global Stock Deep Analysis.
 * Computes EMA 9/21/50/200, RSI 14, MACD 12/26/9, VWAP, Bollinger, Supertrend,
 * Volume Breakout, Support/Resistance, Breakout/Breakdown levels, Trade Quality Score,
 * and strict BUY/SELL/WAIT explanations with zero fabricated prices or candles.
 */
object StockDeepAnalysisEngine {

    fun analyzeStock(
        symbol: String,
        fallbackQuote: StockQuote?,
        timeframe: ChartTimeframe,
        bars: List<OhlcvBar>,
        currentPrice: Double,
        previousClose: Double,
        dayHigh: Double,
        dayLow: Double,
        volume: Long,
        dataStatus: DataStatus,
        source: String,
        dataTimestampEpochMs: Long,
        allNews: List<OfficialNewsItem>,
        nowEpochMs: Long = System.currentTimeMillis(),
        openPrice: Double = fallbackQuote?.openPrice ?: bars.lastOrNull()?.open ?: 0.0,
        fiftyTwoWeekHigh: Double? = fallbackQuote?.fiftyTwoWeekHigh,
        fiftyTwoWeekLow: Double? = fallbackQuote?.fiftyTwoWeekLow,
        marketCap: Double? = fallbackQuote?.marketCap,
        currencySymbol: String = fallbackQuote?.currencySymbol ?: if (MarketSessionEngine.isIndianSymbol(symbol)) "₹" else "$",
        exchangeName: String = if (MarketSessionEngine.isIndianSymbol(symbol)) "NSE" else "US",
        displayNameOverride: String? = null,
        sectorPerfPct: Double? = null,
        benchmarkPerfPct: Double? = null,
        globalImpactSummary: String = "",
        instrumentKey: String? = null,
        lastWsTickTimestampMs: Long? = null,
        lastRestSnapshotTimestampMs: Long? = null,
        lastHistoricalCandleTimestampMs: Long? = null,
        historicalApiStatus: String = "NOT_FETCHED",
        historicalCandleCount: Int = bars.size,
        wsSubscriptionStatus: String = "UNSUBSCRIBED",
        candleAggregationStatus: String = "UNAVAILABLE",
        missingCandleCount: Int = 0,
        trend15mDirection: TimeframeTrend? = null,
        isLastCandleConfirmedClosed: Boolean? = null,
        pcr: Double? = null,
        isOiBullishOrBearish: Boolean = false
    ): StockDeepAnalysis {
        val meta = NseUniverseRegistry.bySymbol[symbol]
        val shortSym = meta?.shortSymbol ?: fallbackQuote?.shortSymbol ?: symbol.removeSuffix(".NS").removeSuffix(".BO")
        val name = displayNameOverride?.takeIf { it.isNotBlank() } ?: meta?.name ?: fallbackQuote?.name ?: shortSym
        val isIndian = MarketSessionEngine.isIndianSymbol(symbol)
        val sectorName = meta?.primarySector?.titleEn
            ?: fallbackQuote?.primarySector?.titleEn
            ?: if (isIndian) "NSE Equity / Index" else "Global / US Market"

        val closes = bars.map { it.close }
        val ema9Series = TechnicalIndicatorEngine.calculateEmaSeries(closes, 9)
        val ema21Series = TechnicalIndicatorEngine.calculateEmaSeries(closes, 21)
        val ema50Series = TechnicalIndicatorEngine.calculateEmaSeries(closes, 50)
        val ema200Series = TechnicalIndicatorEngine.calculateEmaSeries(closes, 200)
        val vwapSeries = TechnicalIndicatorEngine.calculateVwapSeries(bars)
        val rsiSeries = TechnicalIndicatorEngine.calculateRsiSeries(closes, 14)
        val macdSeries = TechnicalIndicatorEngine.calculateMacdSeries(closes)
        val bollinger = TechnicalIndicatorEngine.calculateBollingerBands(closes, 20, 2.0)
        val supertrend = TechnicalIndicatorEngine.calculateSupertrend(bars, 10, 3.0)

        val ema9 = ema9Series.lastOrNull()?.takeIf { !it.isNaN() }
        val ema21 = ema21Series.lastOrNull()?.takeIf { !it.isNaN() }
        val prevEma9 = if (ema9Series.size >= 2) ema9Series[ema9Series.size - 2].takeIf { !it.isNaN() } else null
        val prevEma21 = if (ema21Series.size >= 2) ema21Series[ema21Series.size - 2].takeIf { !it.isNaN() } else null

        val rsi14 = TechnicalIndicatorEngine.calculateRsi(closes, 14)
        val macd = TechnicalIndicatorEngine.calculateMacd(closes)
        val vwap = if (timeframe in listOf(ChartTimeframe.M1, ChartTimeframe.M3, ChartTimeframe.M5, ChartTimeframe.M10, ChartTimeframe.M15, ChartTimeframe.M30)) {
            TechnicalIndicatorEngine.calculateVwap(bars.takeLast(50))
        } else {
            TechnicalIndicatorEngine.calculateVwap(bars.takeLast(10))
        }

        val histVols = bars.dropLast(1).map { it.volume }.filter { it > 0L }
        val avgVol20 = histVols.takeLast(20).takeIf { it.isNotEmpty() }?.average()?.toLong()
        val effectiveVol = if (volume > 0L) volume else (bars.lastOrNull()?.volume ?: 0L)
        val rvol = if (avgVol20 != null && avgVol20 > 0L && effectiveVol > 0L) {
            effectiveVol.toDouble() / avgVol20.toDouble()
        } else null
        val isVolBreakout = rvol != null && rvol >= 1.5

        val (supports, resistances) = MarketDecisionEngine.computeSupportResistanceLevels(bars, currentPrice)
        val recentRangeBars = bars.dropLast(1).takeLast(20)
        val breakoutLevel = recentRangeBars.maxOfOrNull { it.high } ?: resistances.firstOrNull()
        val breakdownLevel = recentRangeBars.minOfOrNull { it.low } ?: supports.firstOrNull()

        val priceActionSummary = classifyPriceAction(bars, currentPrice, breakoutLevel, breakdownLevel)

        // Match latest company / sector news from verified feeds
        val relatedNews = allNews.filter { item ->
            val hay = "${item.title} ${item.summary}".lowercase(Locale.US)
            hay.contains(shortSym.lowercase(Locale.US)) ||
                hay.contains(name.substringBefore(" ").lowercase(Locale.US).takeIf { it.length >= 4 } ?: "____") ||
                (meta != null && meta.primarySector in item.dimension.impactedSectors)
        }.take(6)

        val change = currentPrice - previousClose
        val changePct = if (previousClose > 0.0) (change / previousClose) * 100.0 else 0.0

        val reasons = mutableListOf<String>()
        val conflicts = mutableListOf<String>()

        val emaBull = ema9 != null && ema21 != null && ema9 > ema21
        val emaBear = ema9 != null && ema21 != null && ema9 < ema21
        val emaFreshBullCross = emaBull && prevEma9 != null && prevEma21 != null && prevEma9 <= prevEma21
        val emaFreshBearCross = emaBear && prevEma9 != null && prevEma21 != null && prevEma9 >= prevEma21
        val rsiBull = rsi14 != null && rsi14 > 55.0 && rsi14 < 78.0
        val rsiBear = rsi14 != null && rsi14 < 45.0 && rsi14 > 22.0
        val macdBull = macd != null && macd.histogram > 0.0 && macd.macd > macd.signal
        val macdBear = macd != null && macd.histogram < 0.0 && macd.macd < macd.signal
        val vwapBull = vwap != null && currentPrice > vwap
        val vwapBear = vwap != null && currentPrice < vwap
        val brokeResistance = breakoutLevel != null && currentPrice >= breakoutLevel * 0.998
        val brokeSupport = breakdownLevel != null && currentPrice <= breakdownLevel * 1.002

        val atr = bars.takeLast(14).map { it.high - it.low }.takeIf { it.isNotEmpty() }?.average()
            ?: (currentPrice * 0.015)
        val riskUnit = (atr * 0.85).coerceAtLeast(currentPrice * 0.006)

        val isSwingTimeframe = timeframe in listOf(
            ChartTimeframe.H1, ChartTimeframe.H4, ChartTimeframe.D1, ChartTimeframe.W1, ChartTimeframe.MO1
        )
        val dataValidation = if (isSwingTimeframe) {
            MarketSessionEngine.validateSwingData(dataStatus, dataTimestampEpochMs, nowEpochMs)
        } else {
            MarketSessionEngine.validateIntradayData(dataStatus, dataTimestampEpochMs, nowEpochMs)
        }

        val tfMinutes = timeframeIntervalMinutes(timeframe)
        val confirmedClose = isLastCandleConfirmedClosed ?: run {
            val lastBar = bars.lastOrNull() ?: return@run false
            val barStartMs = lastBar.timestampSec * 1000L
            if (barStartMs <= 0L) return@run false
            if (isSwingTimeframe) {
                barStartMs <= nowEpochMs
            } else {
                val closeMs = barStartMs + (tfMinutes * 60_000L)
                closeMs > 0L && closeMs <= nowEpochMs
            }
        }

        val needs15mTrendCheck = !isSwingTimeframe && tfMinutes < 15 && trend15mDirection != null
        val trend15mAllowsBuy = !needs15mTrendCheck || trend15mDirection == TimeframeTrend.BULLISH
        val trend15mAllowsSell = !needs15mTrendCheck || trend15mDirection == TimeframeTrend.BEARISH

        val isBullishConfirmed = dataValidation.isValid &&
            confirmedClose &&
            trend15mAllowsBuy &&
            emaBull && rsiBull && macdBull && vwapBull && (isVolBreakout || brokeResistance || emaFreshBullCross)

        val isBearishConfirmed = dataValidation.isValid &&
            confirmedClose &&
            trend15mAllowsSell &&
            emaBear && rsiBear && macdBear && vwapBear && (isVolBreakout || brokeSupport || emaFreshBearCross)

        val effective15mTrend = trend15mDirection ?: when {
            emaBull -> TimeframeTrend.BULLISH
            emaBear -> TimeframeTrend.BEARISH
            else -> TimeframeTrend.SIDEWAYS
        }
        val atSrLocation = brokeResistance || brokeSupport ||
            supports.any { it > 0.0 && abs(currentPrice - it) / currentPrice <= 0.006 } ||
            resistances.any { it > 0.0 && abs(currentPrice - it) / currentPrice <= 0.006 }

        val isEquity = isEquitySymbol(symbol)
        val tradeQualityScore = TradeQualityScoreEngine.calculateTradeQualityScore(
            isCeDirection = isBullishConfirmed || (!isBearishConfirmed && !emaBear),
            primaryTrend15m = effective15mTrend,
            isEmaAligned = emaBull || emaBear,
            isVwapAligned = (emaBull && vwapBull) || (emaBear && vwapBear),
            pcr = if (isEquity) null else pcr,
            isOiBullishOrBearish = if (isEquity) false else isOiBullishOrBearish, // Equities: OI/PCR unavailable (never invented or redistributed)
            isVolumeAvailable = effectiveVol > 0L && rvol != null,
            isVolumeAboveAvg = isVolBreakout,
            isAtSupportOrResistance = atSrLocation,
            isConfirmedClose = confirmedClose && bars.size >= 21,
            isDataFresh = dataValidation.isValid,
            dataStatus = dataStatus,
            isEquity = isEquity
        )

        val recommendation: StockRecommendation
        var entryLow: Double? = null
        var entryHigh: Double? = null
        var stopLoss: Double? = null
        var target1: Double? = null
        var target2: Double? = null
        var rrText = "—"
        val setupExplanation: String
        var suppressionReason: String? = null
        val eodSwingPrefix = if (dataValidation.isEodSwing) "EOD/SWING Analysis (${timeframe.label}) — " else ""

        if (!dataValidation.isValid) {
            recommendation = StockRecommendation.WAIT
            val blockReason = dataValidation.failureReasonEn ?: dataStatus.labelEn
            val scopeLabel = if (isSwingTimeframe) "Swing/Positional" else "Intraday"
            val requirementNote = if (isSwingTimeframe) {
                "requires verified LIVE or EOD close (≤96h)"
            } else {
                "requires fresh WS LIVE feed (≤15 min)"
            }
            suppressionReason = "$scopeLabel signal suppressed ($blockReason): $requirementNote."
            conflicts += "$scopeLabel signal blocked ($blockReason): $requirementNote."
            reasons += "Signal suppressed ($blockReason) — price $currencySymbol${fmt2(currentPrice)} is monitored between Support $currencySymbol${supports.firstOrNull()?.let { fmt2(it) } ?: "—"} and Resistance $currencySymbol${resistances.firstOrNull()?.let { fmt2(it) } ?: "—"}."
            reasons += "WAIT until $requirementNote before acting on BUY/SELL levels."
            setupExplanation = "$scopeLabel BUY/SELL blocked ($blockReason) on ${timeframe.label} timeframe. $requirementNote."
        } else if (!confirmedClose) {
            recommendation = StockRecommendation.WAIT
            suppressionReason = "Waiting for confirmed closed ${timeframe.label} candle before issuing BUY/SELL."
            conflicts += suppressionReason!!
            reasons += "Current ${timeframe.label} bar is still forming or incomplete; indicator confirmation waits for candle close."
            setupExplanation = "${eodSwingPrefix}Candle close confirmation pending on ${timeframe.label}."
        } else if (isBullishConfirmed) {
            recommendation = StockRecommendation.BUY_BULLISH
            if (dataValidation.isEodSwing) {
                reasons += "EOD/SWING Analysis (${timeframe.label}) — based on verified closing candle data, not live intraday ticks."
            }
            if (needs15mTrendCheck) reasons += "15-minute trend confirms BULLISH structure."
            if (emaFreshBullCross) reasons += "EMA 9 crossed above EMA 21 (${fmt2(ema9!!)} > ${fmt2(ema21!!)})."
            else reasons += "EMA 9 is above EMA 21 (${fmt2(ema9!!)} > ${fmt2(ema21!!)}), confirming uptrend."
            reasons += "RSI 14 is bullish at ${fmt1(rsi14!!)} (above 55 momentum threshold)."
            reasons += "MACD confirms bullish momentum (Histogram ${fmtSigned(macd!!.histogram)})."
            if (vwapBull) reasons += "Price ($currencySymbol${fmt2(currentPrice)}) holds above VWAP ($currencySymbol${fmt2(vwap!!)})."
            if (brokeResistance) reasons += "Price broke above recent resistance $currencySymbol${fmt2(breakoutLevel!!)}."
            if (isVolBreakout) reasons += "Volume breakout active at ${fmt2(rvol!!)}x recent 20-bar average."

            entryLow = currentPrice - riskUnit * 0.15
            entryHigh = currentPrice + riskUnit * 0.15
            stopLoss = (supports.firstOrNull()?.takeIf { it < currentPrice && (currentPrice - it) <= riskUnit * 1.6 }
                ?: (currentPrice - riskUnit))
            val risk = (currentPrice - stopLoss).coerceAtLeast(0.5)
            target1 = currentPrice + risk * 1.5
            target2 = currentPrice + risk * 2.5
            rrText = "1 : 2.0"
            setupExplanation = "${eodSwingPrefix}Bullish multi-indicator confluence on ${timeframe.label} timeframe. Verify live spread before execution; no guaranteed return."
        } else if (isBearishConfirmed) {
            recommendation = StockRecommendation.SELL_BEARISH
            if (dataValidation.isEodSwing) {
                reasons += "EOD/SWING Analysis (${timeframe.label}) — based on verified closing candle data, not live intraday ticks."
            }
            if (needs15mTrendCheck) reasons += "15-minute trend confirms BEARISH structure."
            if (emaFreshBearCross) reasons += "EMA 9 crossed below EMA 21 (${fmt2(ema9!!)} < ${fmt2(ema21!!)})."
            else reasons += "EMA 9 is below EMA 21 (${fmt2(ema9!!)} < ${fmt2(ema21!!)}), confirming downtrend."
            reasons += "RSI 14 shows bearish momentum at ${fmt1(rsi14!!)} (below 45)."
            reasons += "MACD confirms bearish momentum (Histogram ${fmtSigned(macd!!.histogram)})."
            if (vwapBear) reasons += "Price ($currencySymbol${fmt2(currentPrice)}) trades below VWAP ($currencySymbol${fmt2(vwap!!)})."
            if (brokeSupport) reasons += "Price broke below recent support $currencySymbol${fmt2(breakdownLevel!!)}."
            if (isVolBreakout) reasons += "Volume expansion at ${fmt2(rvol!!)}x average supports downside pressure."

            entryLow = currentPrice - riskUnit * 0.15
            entryHigh = currentPrice + riskUnit * 0.15
            stopLoss = (resistances.firstOrNull()?.takeIf { it > currentPrice && (it - currentPrice) <= riskUnit * 1.6 }
                ?: (currentPrice + riskUnit))
            val risk = (stopLoss - currentPrice).coerceAtLeast(0.5)
            target1 = currentPrice - risk * 1.5
            target2 = currentPrice - risk * 2.5
            rrText = "1 : 2.0"
            setupExplanation = "${eodSwingPrefix}Bearish multi-indicator confluence on ${timeframe.label} timeframe. Strict stop-loss discipline required."
        } else {
            recommendation = StockRecommendation.WAIT
            if (ema9 == null || ema21 == null || rsi14 == null || macd == null) {
                conflicts += "Insufficient candle bars on ${timeframe.label} (${bars.size} bars) for complete indicator confirmation."
            } else {
                if (needs15mTrendCheck && emaBull && !trend15mAllowsBuy) {
                    conflicts += "15m higher-timeframe trend (${trend15mDirection?.name}) does not confirm upside breakout."
                }
                if (needs15mTrendCheck && emaBear && !trend15mAllowsSell) {
                    conflicts += "15m higher-timeframe trend (${trend15mDirection?.name}) does not confirm downside breakdown."
                }
                if (emaBull && !rsiBull) conflicts += "EMA 9>21 bullish but RSI (${fmt1(rsi14)}) lacks momentum confirmation."
                if (emaBear && !rsiBear) conflicts += "EMA 9<21 bearish but RSI (${fmt1(rsi14)}) lacks downside confirmation."
                if (emaBull && !macdBull) conflicts += "MACD histogram (${fmtSigned(macd.histogram)}) has not confirmed upside."
                if (emaBear && !macdBear) conflicts += "MACD histogram (${fmtSigned(macd.histogram)}) has not confirmed downside."
                if (!isVolBreakout && !brokeResistance && !brokeSupport) {
                    conflicts += "Volume (${rvol?.let { "${fmt2(it)}x" } ?: "N/A"}) & breakout confirmation missing."
                }
            }
            suppressionReason = conflicts.firstOrNull()
                ?: "Multi-indicator confluence incomplete on ${timeframe.label}."
            if (reasons.isEmpty()) {
                reasons += "Current price $currencySymbol${fmt2(currentPrice)} is between Support $currencySymbol${supports.firstOrNull()?.let { fmt2(it) } ?: "—"} and Resistance $currencySymbol${resistances.firstOrNull()?.let { fmt2(it) } ?: "—"}."
                reasons += "WAIT until EMA 9/21, RSI 14, MACD, VWAP, and Volume align cleanly."
            }
            setupExplanation = "${eodSwingPrefix}Confirmation missing on ${timeframe.label} timeframe. WAIT is preferred over forcing a low-quality setup."
        }

        val rsVsSector = sectorPerfPct?.let { changePct - it }
        val rsVsBenchmark = benchmarkPerfPct?.let { changePct - it }
        val holdingPeriodLabel = if (dataValidation.isEodSwing) {
            "EOD/SWING • ${timeframe.holdingPeriodEn}"
        } else {
            timeframe.holdingPeriodEn
        }
        val indicatorReadiness = if (ema9 != null && ema21 != null && rsi14 != null && macd != null) {
            "READY (${bars.size} bars)"
        } else {
            "INSUFFICIENT (${bars.size} bars)"
        }
        val diagnostics = ChartDiagnosticsTelemetry(
            instrumentKey = instrumentKey,
            historicalApiStatus = historicalApiStatus,
            historicalCandleCount = historicalCandleCount,
            lastHistoricalCandleTimestampMs = lastHistoricalCandleTimestampMs,
            wsSubscriptionStatus = wsSubscriptionStatus,
            lastWsTickTimestampMs = lastWsTickTimestampMs,
            lastRestSnapshotTimestampMs = lastRestSnapshotTimestampMs,
            candleAggregationStatus = candleAggregationStatus,
            missingCandleCount = missingCandleCount,
            indicatorReadiness = indicatorReadiness,
            signalSuppressionReason = suppressionReason,
            dataSourceStatus = dataStatus
        )

        return StockDeepAnalysis(
            symbol = symbol,
            shortSymbol = shortSym,
            name = name,
            sectorName = sectorName,
            timeframe = timeframe,
            currentPrice = currentPrice,
            previousClose = previousClose,
            change = change,
            changePercent = changePct,
            dayHigh = dayHigh,
            dayLow = dayLow,
            volume = effectiveVol,
            avgVolume20 = avgVol20,
            relativeVolume = rvol,
            isVolumeBreakout = isVolBreakout,
            bars = bars,
            ema9Series = ema9Series,
            ema21Series = ema21Series,
            ema9 = ema9,
            ema21 = ema21,
            rsi14 = rsi14,
            macdLine = macd?.macd,
            macdSignal = macd?.signal,
            macdHistogram = macd?.histogram,
            vwap = vwap,
            supports = supports,
            resistances = resistances,
            breakoutLevel = breakoutLevel,
            breakdownLevel = breakdownLevel,
            priceActionSummary = priceActionSummary,
            deliveryDataNote = if (isIndian) {
                "DATA NOT AVAILABLE — NSE security-wise delivery % requires NSE Bhavcopy / authorized broker feed."
            } else {
                "US/Global equity — delivery % is an NSE India metric."
            },
            fiiDiiStockNote = if (isIndian) {
                "DATA NOT AVAILABLE — Stock-level institutional holdings update quarterly via exchange filings."
            } else {
                "Institutional 13F ownership updates quarterly via SEC filings."
            },
            relatedNews = relatedNews,
            recommendation = recommendation,
            reasons = reasons,
            conflictingSignals = conflicts,
            entryZoneLow = entryLow,
            entryZoneHigh = entryHigh,
            stopLoss = stopLoss,
            target1 = target1,
            target2 = target2,
            riskRewardRatio = rrText,
            suggestedHoldingPeriod = holdingPeriodLabel,
            setupExplanation = setupExplanation,
            signalTimestampEpochMs = nowEpochMs,
            dataTimestampEpochMs = dataTimestampEpochMs,
            dataStatus = dataStatus,
            source = source,
            openPrice = openPrice,
            fiftyTwoWeekHigh = fiftyTwoWeekHigh,
            fiftyTwoWeekLow = fiftyTwoWeekLow,
            marketCap = marketCap,
            currencySymbol = currencySymbol,
            exchangeName = exchangeName,
            ema50Series = ema50Series,
            ema200Series = ema200Series,
            vwapSeries = vwapSeries,
            rsiSeries = rsiSeries,
            macdLineSeries = macdSeries.macdLine,
            macdSignalSeries = macdSeries.signalLine,
            macdHistSeries = macdSeries.histogram,
            bbUpperSeries = bollinger.upper,
            bbMidSeries = bollinger.middle,
            bbLowerSeries = bollinger.lower,
            supertrendSeries = supertrend.values,
            supertrendBullishSeries = supertrend.isBullish,
            supertrendIsBullish = supertrend.isBullish.lastOrNull(),
            sectorPerfPct = sectorPerfPct,
            relativeStrengthVsSector = rsVsSector,
            relativeStrengthVsBenchmark = rsVsBenchmark,
            globalImpactSummary = globalImpactSummary,
            instrumentKey = instrumentKey,
            lastWsTickTimestampMs = lastWsTickTimestampMs,
            lastRestSnapshotTimestampMs = lastRestSnapshotTimestampMs,
            lastHistoricalCandleTimestampMs = lastHistoricalCandleTimestampMs,
            tradeQualityScore = tradeQualityScore,
            suppressionReason = suppressionReason,
            chartDiagnostics = diagnostics
        )
    }

    internal fun isEquitySymbol(symbol: String): Boolean {
        val u = symbol.trim().uppercase(Locale.US)
        if (u.isEmpty()) return true
        if (u.startsWith("^") || u.startsWith("NSE_INDEX|") || u.startsWith("BSE_INDEX|")) return false
        if (u.endsWith("=F") || u.endsWith("=X")) return false
        if (u in INDEX_SYMBOLS) return false
        return true
    }

    private val INDEX_SYMBOLS = setOf(
        "NIFTY", "NIFTY 50", "NIFTY50",
        "BANKNIFTY", "BANK NIFTY", "NIFTY BANK",
        "SENSEX", "BSE SENSEX", "FINNIFTY", "MIDCPNIFTY",
        "INDIAVIX", "INDIA VIX"
    )

    private fun timeframeIntervalMinutes(timeframe: ChartTimeframe): Int = when (timeframe) {
        ChartTimeframe.M1 -> 1
        ChartTimeframe.M3 -> 3
        ChartTimeframe.M5 -> 5
        ChartTimeframe.M10 -> 10
        ChartTimeframe.M15 -> 15
        ChartTimeframe.M30 -> 30
        ChartTimeframe.H1 -> 60
        ChartTimeframe.H4 -> 240
        ChartTimeframe.D1 -> 1440
        ChartTimeframe.W1 -> 10080
        ChartTimeframe.MO1 -> 43200
    }

    private fun classifyPriceAction(
        bars: List<OhlcvBar>,
        currentPrice: Double,
        breakoutLevel: Double?,
        breakdownLevel: Double?
    ): String {
        if (bars.size < 5) return "Insufficient candles for structure classification"
        val last = bars.last()
        val prev = bars[bars.size - 2]
        val prev2 = bars[bars.size - 3]
        val body = abs(last.close - last.open)
        val range = (last.high - last.low).coerceAtLeast(0.01)
        val bodyRatio = body / range

        return when {
            breakoutLevel != null && currentPrice > breakoutLevel ->
                "Range Breakout Above ₹${fmt2(breakoutLevel)} (Bullish expansion)"
            breakdownLevel != null && currentPrice < breakdownLevel ->
                "Range Breakdown Below ₹${fmt2(breakdownLevel)} (Bearish expansion)"
            last.close > last.open && prev.close < prev.open && last.close >= prev.open && last.open <= prev.close ->
                "Bullish Engulfing Reversal Candle"
            last.close < last.open && prev.close > prev.open && last.close <= prev.open && last.open >= prev.close ->
                "Bearish Engulfing Reversal Candle"
            last.high > prev.high && prev.high > prev2.high && last.low > prev.low ->
                "Higher Highs & Higher Lows (Bullish Uptrend Structure)"
            last.high < prev.high && prev.high < prev2.high && last.low < prev.low ->
                "Lower Highs & Lower Lows (Bearish Downtrend Structure)"
            bodyRatio < 0.25 ->
                "Doji / Indecision Bar — Wait for Directional Follow-Through"
            else ->
                "Consolidating Inside Key Support/Resistance Range"
        }
    }

    private fun fmt1(v: Double) = String.format(Locale.US, "%.1f", v)
    private fun fmt2(v: Double) = String.format(Locale.US, "%,.2f", v)
    private fun fmtSigned(v: Double) = String.format(Locale.US, "%+.2f", v)
}
