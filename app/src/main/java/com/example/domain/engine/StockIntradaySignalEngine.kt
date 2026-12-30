package com.example.domain.engine

import com.example.domain.model.ChartTimeframe
import com.example.domain.model.DataStatus
import com.example.domain.model.StockIntradayAction
import com.example.domain.model.StockIntradayIndicatorsSnapshot
import com.example.domain.model.StockIntradayScannerFilter
import com.example.domain.model.StockIntradaySignalResult
import com.example.domain.model.TimeframeTrend
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs

/**
 * Phase 5.9: NSE Stock Intraday Signal Engine.
 *
 * Designed as a dedicated, separate module for eligible NSE_EQ equities across 3m, 5m, and 15m candles
 * without requiring WebSocket FULL subscriptions for the entire NSE universe.
 *
 * Rules:
 * - Uses genuine historical + intraday candles (or live WS candles when subscribed).
 * - Never fabricates volume/RVOL (reports null / N/A when unavailable).
 * - Never invents or redistributes the 20 OI/PCR points for equities (stays 0/20 NOT AVAILABLE, max available = 80/100).
 * - Blocks BUY/SELL on REST_SNAPSHOT, HISTORICAL, STALE, DELAYED, EOD, UNAVAILABLE,
 *   unconfirmed forming candles, missing 15m trend alignment, or unfavorable R:R.
 */
object StockIntradaySignalEngine {

    private val IST_TZ: TimeZone = TimeZone.getTimeZone("Asia/Kolkata")
    val SUPPORTED_TIMEFRAMES = listOf(ChartTimeframe.M3, ChartTimeframe.M5, ChartTimeframe.M15)

    fun evaluateStockSignal(
        symbol: String,
        shortSymbol: String,
        stockName: String,
        instrumentKey: String?,
        timeframe: ChartTimeframe = ChartTimeframe.M5,
        bars: List<OhlcvBar>,
        bars15m: List<OhlcvBar> = emptyList(),
        dailyBars: List<OhlcvBar> = emptyList(),
        currentPrice: Double,
        previousClose: Double,
        dayHigh: Double,
        dayLow: Double,
        volume: Long,
        dataStatus: DataStatus,
        source: String,
        dataTimestampEpochMs: Long,
        isLastCandleClosed: Boolean,
        nowEpochMs: Long = System.currentTimeMillis()
    ): StockIntradaySignalResult {
        val tf = if (timeframe in SUPPORTED_TIMEFRAMES) timeframe else ChartTimeframe.M5
        val effectivePrice = currentPrice.takeIf { it > 0.0 } ?: bars.lastOrNull()?.close ?: 0.0
        val effectivePrevClose = previousClose.takeIf { it > 0.0 } ?: bars.firstOrNull()?.open ?: effectivePrice
        val changePct = if (effectivePrevClose > 0.0 && effectivePrice > 0.0) {
            ((effectivePrice - effectivePrevClose) / effectivePrevClose) * 100.0
        } else 0.0

        val closes = bars.map { it.close }
        val ema9 = TechnicalIndicatorEngine.calculateEmaSeries(closes, 9).lastOrNull()?.takeIf { !it.isNaN() }
        val ema21 = TechnicalIndicatorEngine.calculateEmaSeries(closes, 21).lastOrNull()?.takeIf { !it.isNaN() }
        val ema50 = TechnicalIndicatorEngine.calculateEmaSeries(closes, 50).lastOrNull()?.takeIf { !it.isNaN() }
        val ema200 = TechnicalIndicatorEngine.calculateEmaSeries(closes, 200).lastOrNull()?.takeIf { !it.isNaN() }
        val rsi14 = TechnicalIndicatorEngine.calculateRsi(closes, 14)
        val macd = TechnicalIndicatorEngine.calculateMacd(closes)
        val vwap = TechnicalIndicatorEngine.calculateVwap(bars.takeLast(50))
        val supertrend = TechnicalIndicatorEngine.calculateSupertrend(bars, 10, 3.0)
        val supertrendBull = supertrend.isBullish.lastOrNull()
        val supertrendVal = supertrend.values.lastOrNull()?.takeIf { !it.isNaN() }

        val histVols = bars.dropLast(1).map { it.volume }.filter { it > 0L }
        val avgVol20 = histVols.takeLast(20).takeIf { it.isNotEmpty() }?.average()
        val latestBarVol = bars.lastOrNull()?.volume ?: 0L
        val effectiveVol = if (volume > 0L) volume else latestBarVol
        val rvol = if (avgVol20 != null && avgVol20 > 0.0 && effectiveVol > 0L) {
            effectiveVol.toDouble() / avgVol20
        } else null

        val (pdh, pdl) = extractPreviousDayHighLow(dailyBars, bars, nowEpochMs)
        val (intradayHigh, intradayLow) = extractIntradayHighLow(bars, dayHigh, dayLow, nowEpochMs)
        val (supports, resistances) = MarketDecisionEngine.computeSupportResistanceLevels(bars, effectivePrice)
        val nearestSupport = supports.firstOrNull() ?: pdl ?: intradayLow
        val nearestResistance = resistances.firstOrNull() ?: pdh ?: intradayHigh
        val candlePattern = classifyConfirmedCandlePattern(bars)

        val trendCurrent = deriveEmaTrend(ema9, ema21)
        val trend15m = if (tf == ChartTimeframe.M15) {
            trendCurrent
        } else if (bars15m.size >= 21) {
            val c15 = bars15m.map { it.close }
            val e9 = TechnicalIndicatorEngine.calculateEmaSeries(c15, 9).lastOrNull()?.takeIf { !it.isNaN() }
            val e21 = TechnicalIndicatorEngine.calculateEmaSeries(c15, 21).lastOrNull()?.takeIf { !it.isNaN() }
            deriveEmaTrend(e9, e21)
        } else {
            TimeframeTrend.SIDEWAYS
        }

        val indicatorsSnapshot = StockIntradayIndicatorsSnapshot(
            ema9 = ema9,
            ema21 = ema21,
            ema50 = ema50,
            ema200 = ema200,
            rsi14 = rsi14,
            macdLine = macd?.macd,
            macdSignal = macd?.signal,
            macdHistogram = macd?.histogram,
            vwap = vwap,
            relativeVolume = rvol,
            supertrendIsBullish = supertrendBull,
            supertrendValue = supertrendVal,
            prevDayHigh = pdh,
            prevDayLow = pdl,
            intradayHigh = intradayHigh,
            intradayLow = intradayLow,
            nearestSupport = nearestSupport,
            nearestResistance = nearestResistance,
            candlePattern = candlePattern
        )

        val dataValidation = MarketSessionEngine.validateIntradayData(
            dataStatus = dataStatus,
            dataTimestampEpochMs = dataTimestampEpochMs,
            nowEpochMs = nowEpochMs
        )
        val hasEnoughBars = bars.size >= 21 && ema9 != null && ema21 != null && rsi14 != null && macd != null && effectivePrice > 0.0

        val isBullBias = trendCurrent == TimeframeTrend.BULLISH
        val isBearBias = trendCurrent == TimeframeTrend.BEARISH
        val directionIsBuy = isBullBias || (!isBearBias && trend15m == TimeframeTrend.BULLISH)

        val isEmaAligned = (directionIsBuy && ema9 != null && ema21 != null && ema9 > ema21) ||
            (!directionIsBuy && ema9 != null && ema21 != null && ema9 < ema21)
        val isVwapAligned = (directionIsBuy && vwap != null && effectivePrice > vwap) ||
            (!directionIsBuy && vwap != null && effectivePrice < vwap)
        val isAtSrBoundary = (nearestSupport != null && effectivePrice > 0.0 && abs(effectivePrice - nearestSupport) / effectivePrice <= 0.008) ||
            (nearestResistance != null && effectivePrice > 0.0 && abs(effectivePrice - nearestResistance) / effectivePrice <= 0.008) ||
            (pdh != null && effectivePrice >= pdh * 0.998) ||
            (pdl != null && effectivePrice <= pdl * 1.002)

        val scoreBreakdown = TradeQualityScoreEngine.calculateTradeQualityScore(
            isCeDirection = directionIsBuy,
            primaryTrend15m = trend15m,
            isEmaAligned = isEmaAligned,
            isVwapAligned = isVwapAligned,
            pcr = null,
            isOiBullishOrBearish = false, // Strictly 0/20 for equities (NOT AVAILABLE — never redistributed)
            isVolumeAvailable = rvol != null,
            isVolumeAboveAvg = rvol != null && rvol >= 1.35,
            isAtSupportOrResistance = isAtSrBoundary,
            isConfirmedClose = isLastCandleClosed && hasEnoughBars,
            isDataFresh = dataValidation.isValid,
            dataStatus = dataStatus,
            isEquity = true
        )

        val reasons = mutableListOf<String>()
        val blocking = mutableListOf<String>()

        if (!hasEnoughBars || dataStatus == DataStatus.UNAVAILABLE || effectivePrice <= 0.0) {
            blocking += when {
                dataStatus == DataStatus.UNAVAILABLE -> "Feed unavailable — zero fabricated candles or prices."
                effectivePrice <= 0.0 -> "No valid LTP received."
                else -> "Insufficient closed candles (${bars.size}/21) on ${tf.label}."
            }
            return StockIntradaySignalResult(
                symbol = symbol,
                shortSymbol = shortSymbol,
                stockName = stockName,
                instrumentKey = instrumentKey,
                timeframe = tf,
                action = StockIntradayAction.INSUFFICIENT_DATA,
                trendDirection = trendCurrent,
                trend15mDirection = trend15m,
                currentPrice = effectivePrice,
                changePercent = changePct,
                tradeQualityScore = scoreBreakdown,
                availableMaxScore = 80,
                indicators = indicatorsSnapshot,
                entryZoneLow = null,
                entryZoneHigh = null,
                stopLoss = null,
                target1 = null,
                target2 = null,
                riskRewardRatio = "—",
                invalidationLevel = "N/A",
                reasons = emptyList(),
                blockingReasons = blocking,
                dataStatus = dataStatus,
                source = source,
                signalTimestampEpochMs = nowEpochMs,
                dataTimestampEpochMs = dataTimestampEpochMs,
                isCandidateSetup = false
            )
        }

        val atr = bars.takeLast(14).map { it.high - it.low }.takeIf { it.isNotEmpty() }?.average()
            ?: (effectivePrice * 0.008)
        val baseRisk = (atr * 0.9).coerceIn(effectivePrice * 0.0035, effectivePrice * 0.022)

        val bullTechAligned = ema9!! > ema21!! &&
            (vwap == null || effectivePrice > vwap) &&
            rsi14!! in 52.0..76.0 &&
            macd!!.histogram > 0.0 && macd.macd > macd.signal &&
            (supertrendBull != false)
        val bearTechAligned = ema9 < ema21 &&
            (vwap == null || effectivePrice < vwap) &&
            rsi14 in 24.0..48.0 &&
            macd.histogram < 0.0 && macd.macd < macd.signal &&
            (supertrendBull != true)

        val bull15mAligned = trend15m == TimeframeTrend.BULLISH
        val bear15mAligned = trend15m == TimeframeTrend.BEARISH
        val emaDistancePct = if (ema21 > 0.0) abs(effectivePrice - ema21) / ema21 else 0.0
        val overextended = emaDistancePct > 0.022

        var entryLow: Double? = null
        var entryHigh: Double? = null
        var stopLoss: Double? = null
        var target1: Double? = null
        var target2: Double? = null
        var rrRatio = "—"
        var invalidation = "Close inside VWAP/EMA21 consolidation"
        var rrValid = false

        if (bullTechAligned) {
            val slCandidate = nearestSupport?.takeIf { it < effectivePrice && (effectivePrice - it) in (baseRisk * 0.5)..(baseRisk * 1.6) }
                ?: (effectivePrice - baseRisk)
            val risk = (effectivePrice - slCandidate).coerceAtLeast(effectivePrice * 0.002)
            entryLow = effectivePrice - risk * 0.15
            entryHigh = effectivePrice + risk * 0.15
            stopLoss = slCandidate
            target1 = effectivePrice + risk * 1.0 // T1 1:1
            target2 = effectivePrice + risk * 2.0 // T2 1:2
            val rr2 = (target2 - effectivePrice) / risk
            rrValid = rr2 >= 1.8 && !overextended
            rrRatio = String.format(Locale.US, "1 : %.1f", rr2)
            invalidation = "Close below ₹${fmt2(slCandidate)} or VWAP loss"

            reasons += "EMA 9 (${fmt2(ema9)}) > EMA 21 (${fmt2(ema21)}) + 15m ${trend15m.name}."
            if (vwap != null) reasons += "Price above VWAP ₹${fmt2(vwap)}."
            reasons += "RSI 14 ${fmt1(rsi14)} • MACD Hist ${fmtSigned(macd.histogram)}."
            if (rvol != null) reasons += "Relative Volume ${String.format(Locale.US, "%.2fx", rvol)}."
            if (supertrendBull == true) reasons += "Supertrend BULLISH."
        } else if (bearTechAligned) {
            val slCandidate = nearestResistance?.takeIf { it > effectivePrice && (it - effectivePrice) in (baseRisk * 0.5)..(baseRisk * 1.6) }
                ?: (effectivePrice + baseRisk)
            val risk = (slCandidate - effectivePrice).coerceAtLeast(effectivePrice * 0.002)
            entryLow = effectivePrice - risk * 0.15
            entryHigh = effectivePrice + risk * 0.15
            stopLoss = slCandidate
            target1 = effectivePrice - risk * 1.0
            target2 = effectivePrice - risk * 2.0
            val rr2 = (effectivePrice - target2) / risk
            rrValid = rr2 >= 1.8 && !overextended
            rrRatio = String.format(Locale.US, "1 : %.1f", rr2)
            invalidation = "Close above ₹${fmt2(slCandidate)} or VWAP reclaim"

            reasons += "EMA 9 (${fmt2(ema9)}) < EMA 21 (${fmt2(ema21)}) + 15m ${trend15m.name}."
            if (vwap != null) reasons += "Price below VWAP ₹${fmt2(vwap)}."
            reasons += "RSI 14 ${fmt1(rsi14)} • MACD Hist ${fmtSigned(macd.histogram)}."
            if (rvol != null) reasons += "Relative Volume ${String.format(Locale.US, "%.2fx", rvol)}."
            if (supertrendBull == false) reasons += "Supertrend BEARISH."
        } else {
            reasons += "Price ₹${fmt2(effectivePrice)} • EMA9/21 ${trendCurrent.name} • 15m ${trend15m.name} • Pattern: $candlePattern."
        }

        // Strict gating checks before BUY / SELL
        if (!dataValidation.isValid) {
            blocking += "Feed is ${dataValidation.failureReasonEn ?: dataStatus.labelEn} — BUY/SELL requires fresh WS LIVE feed."
        }
        if (!isLastCandleClosed) {
            blocking += "Trailing ${tf.label} candle still forming — wait for confirmed close."
        }
        if (bullTechAligned && !bull15mAligned) {
            blocking += "15m trend ($trend15m) has not confirmed upside."
        }
        if (bearTechAligned && !bear15mAligned) {
            blocking += "15m trend ($trend15m) has not confirmed downside."
        }
        if (overextended) {
            blocking += "Price extended >2.2% from EMA 21 — poor risk/reward entry."
        }
        if (!bullTechAligned && !bearTechAligned) {
            blocking += "EMA 9/21, VWAP, RSI 14, MACD, or Supertrend alignment incomplete."
        }
        if (scoreBreakdown.totalScore < 65 && dataValidation.isValid) {
            blocking += "Trade Quality Score ${scoreBreakdown.totalScore}/80 below 65 threshold."
        }

        val action = when {
            blocking.isEmpty() && bullTechAligned && bull15mAligned && rrValid -> StockIntradayAction.BUY
            blocking.isEmpty() && bearTechAligned && bear15mAligned && rrValid -> StockIntradayAction.SELL
            else -> StockIntradayAction.WAIT
        }

        val isCandidate = (action == StockIntradayAction.BUY || action == StockIntradayAction.SELL) ||
            (scoreBreakdown.totalScore >= 65 && (bullTechAligned || bearTechAligned))

        return StockIntradaySignalResult(
            symbol = symbol,
            shortSymbol = shortSymbol,
            stockName = stockName,
            instrumentKey = instrumentKey,
            timeframe = tf,
            action = action,
            trendDirection = trendCurrent,
            trend15mDirection = trend15m,
            currentPrice = effectivePrice,
            changePercent = changePct,
            tradeQualityScore = scoreBreakdown,
            availableMaxScore = 80,
            indicators = indicatorsSnapshot,
            entryZoneLow = entryLow,
            entryZoneHigh = entryHigh,
            stopLoss = stopLoss,
            target1 = target1,
            target2 = target2,
            riskRewardRatio = rrRatio,
            invalidationLevel = invalidation,
            reasons = reasons,
            blockingReasons = blocking,
            dataStatus = dataStatus,
            source = source,
            signalTimestampEpochMs = nowEpochMs,
            dataTimestampEpochMs = dataTimestampEpochMs,
            isCandidateSetup = isCandidate
        )
    }

    fun filterOpportunities(
        items: List<StockIntradaySignalResult>,
        filter: StockIntradayScannerFilter,
        query: String = ""
    ): List<StockIntradaySignalResult> {
        val q = query.trim()
        val searchFiltered = if (q.isEmpty()) items else {
            items.filter {
                it.symbol.contains(q, ignoreCase = true) ||
                    it.shortSymbol.contains(q, ignoreCase = true) ||
                    it.stockName.contains(q, ignoreCase = true)
            }
        }
        return when (filter) {
            StockIntradayScannerFilter.STRONG_BULLISH -> searchFiltered
                .filter {
                    it.action == StockIntradayAction.BUY ||
                        (it.trendDirection == TimeframeTrend.BULLISH && it.tradeQualityScore.totalScore >= 70)
                }
                .sortedByDescending { it.tradeQualityScore.totalScore }

            StockIntradayScannerFilter.STRONG_BEARISH -> searchFiltered
                .filter {
                    it.action == StockIntradayAction.SELL ||
                        (it.trendDirection == TimeframeTrend.BEARISH && it.tradeQualityScore.totalScore >= 70)
                }
                .sortedByDescending { it.tradeQualityScore.totalScore }

            StockIntradayScannerFilter.MODERATE_SETUPS -> searchFiltered
                .filter { it.tradeQualityScore.classification == TradeQualityClassification.MODERATE_SETUP }
                .sortedByDescending { it.tradeQualityScore.totalScore }

            StockIntradayScannerFilter.TOP_BUY_CANDIDATES -> searchFiltered
                .filter { it.action == StockIntradayAction.BUY || (it.trendDirection == TimeframeTrend.BULLISH && it.isCandidateSetup) }
                .sortedWith(
                    compareByDescending<StockIntradaySignalResult> { it.action == StockIntradayAction.BUY }
                        .thenByDescending { it.tradeQualityScore.totalScore }
                )

            StockIntradayScannerFilter.TOP_SELL_CANDIDATES -> searchFiltered
                .filter { it.action == StockIntradayAction.SELL || (it.trendDirection == TimeframeTrend.BEARISH && it.isCandidateSetup) }
                .sortedWith(
                    compareByDescending<StockIntradaySignalResult> { it.action == StockIntradayAction.SELL }
                        .thenByDescending { it.tradeQualityScore.totalScore }
                )

            StockIntradayScannerFilter.WAIT_INSUFFICIENT -> searchFiltered
                .filter {
                    it.action == StockIntradayAction.WAIT ||
                        it.action == StockIntradayAction.INSUFFICIENT_DATA
                }
                .sortedBy { it.action == StockIntradayAction.INSUFFICIENT_DATA }
        }
    }

    private fun deriveEmaTrend(ema9: Double?, ema21: Double?): TimeframeTrend {
        if (ema9 == null || ema21 == null || ema9.isNaN() || ema21.isNaN() || ema21 <= 0.0) {
            return TimeframeTrend.SIDEWAYS
        }
        val diffRatio = abs(ema9 - ema21) / ema21
        return when {
            diffRatio < 0.0006 -> TimeframeTrend.SIDEWAYS
            ema9 > ema21 -> TimeframeTrend.BULLISH
            else -> TimeframeTrend.BEARISH
        }
    }

    private fun extractPreviousDayHighLow(
        dailyBars: List<OhlcvBar>,
        intradayBars: List<OhlcvBar>,
        nowEpochMs: Long
    ): Pair<Double?, Double?> {
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = IST_TZ }
        val todayKey = fmt.format(Date(nowEpochMs))
        if (dailyBars.isNotEmpty()) {
            val prevDaily = dailyBars.lastOrNull { fmt.format(Date(it.timestampSec * 1000L)) < todayKey }
                ?: dailyBars.dropLast(1).lastOrNull()
            if (prevDaily != null && prevDaily.high > 0.0 && prevDaily.low > 0.0) {
                return prevDaily.high to prevDaily.low
            }
        }
        val priorDayBars = intradayBars.filter { fmt.format(Date(it.timestampSec * 1000L)) < todayKey }
        val lastPriorDay = priorDayBars.lastOrNull()?.let { fmt.format(Date(it.timestampSec * 1000L)) }
            ?: return null to null
        val samePriorBars = priorDayBars.filter { fmt.format(Date(it.timestampSec * 1000L)) == lastPriorDay }
        val pdh = samePriorBars.maxOfOrNull { it.high }
        val pdl = samePriorBars.minOfOrNull { it.low }
        return pdh to pdl
    }

    private fun extractIntradayHighLow(
        intradayBars: List<OhlcvBar>,
        fallbackDayHigh: Double,
        fallbackDayLow: Double,
        nowEpochMs: Long
    ): Pair<Double?, Double?> {
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = IST_TZ }
        val todayKey = fmt.format(Date(nowEpochMs))
        val todayBars = intradayBars.filter { fmt.format(Date(it.timestampSec * 1000L)) == todayKey }
        val high = todayBars.maxOfOrNull { it.high } ?: fallbackDayHigh.takeIf { it > 0.0 }
        val low = todayBars.minOfOrNull { it.low } ?: fallbackDayLow.takeIf { it > 0.0 }
        return high to low
    }

    private fun classifyConfirmedCandlePattern(bars: List<OhlcvBar>): String {
        if (bars.size < 3) return "Insufficient Bars"
        val last = bars.last()
        val prev = bars[bars.size - 2]
        val body = abs(last.close - last.open)
        val range = (last.high - last.low).coerceAtLeast(0.01)
        val upperWick = last.high - maxOf(last.open, last.close)
        val lowerWick = minOf(last.open, last.close) - last.low
        return when {
            last.close > last.open && prev.close < prev.open && last.close >= prev.open && last.open <= prev.close ->
                "Bullish Engulfing"
            last.close < last.open && prev.close > prev.open && last.close <= prev.open && last.open >= prev.close ->
                "Bearish Engulfing"
            lowerWick >= body * 2.0 && upperWick <= body * 0.6 ->
                "Bullish Hammer / Rejection"
            upperWick >= body * 2.0 && lowerWick <= body * 0.6 ->
                "Bearish Shooting Star / Rejection"
            last.high > prev.high && last.low >= prev.low && last.close > prev.high ->
                "Bullish Breakout Close"
            last.low < prev.low && last.high <= prev.high && last.close < prev.low ->
                "Bearish Breakdown Close"
            body / range < 0.2 ->
                "Doji / Indecision"
            else -> "Balanced Structure"
        }
    }

    private fun fmt1(v: Double) = String.format(Locale.US, "%.1f", v)
    private fun fmt2(v: Double) = String.format(Locale.US, "%,.2f", v)
    private fun fmtSigned(v: Double) = String.format(Locale.US, "%+.2f", v)
}
