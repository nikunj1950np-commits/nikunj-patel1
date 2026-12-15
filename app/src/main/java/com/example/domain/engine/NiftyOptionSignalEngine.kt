package com.example.domain.engine

import com.example.data.remote.upstox.AggregatedTimeframeSnapshot
import com.example.data.remote.upstox.CandleOrigin
import com.example.data.remote.upstox.CandleSeriesStatus
import com.example.data.remote.upstox.UpstoxConnectionState
import com.example.domain.model.DataStatus
import com.example.domain.model.DerivativesChainSnapshot
import com.example.domain.model.NiftyIndicatorBreakdown
import com.example.domain.model.NiftySignalAction
import com.example.domain.model.NiftySignalResult
import com.example.domain.model.NiftySignalTier
import com.example.domain.model.TimeframeTrend
import java.util.Locale
import kotlin.math.round

/**
 * Advanced Multi-Timeframe NIFTY 50 CE/PE Intraday Trading Signal Engine.
 *
 * Rules:
 * 1. Primary Trend: 15-minute candles.
 * 2. Entry / Exit: 3-minute candles.
 * 3. Both timeframes must use fresh LIVE market data. Never generate live signals from delayed,
 *    stale, cached or incomplete data.
 * 4. 15-Minute Bullish: EMA 9 > EMA 21, Price > VWAP, EMA 50 & 200 trend confirmation, MACD bullish.
 * 5. 15-Minute Bearish: EMA 9 < EMA 21, Price < VWAP, EMA 50 & 200 trend confirmation, MACD bearish.
 * 6. 3-Minute CE Entry: 15m Bullish + 3m EMA 9 > 21 + RSI > 55 + MACD bullish + Price > VWAP + Supertrend BUY + Vol > 20MA + Confirmed close.
 * 7. 3-Minute PE Entry: 15m Bearish + 3m EMA 9 < 21 + RSI < 45 + MACD bearish + Price < VWAP + Supertrend SELL + Vol > 20MA + Confirmed close.
 * 8. Weighted score (0–100) across 8 pillars (Trend: 25, EMA: 15, VWAP: 15, RSI: 10, MACD: 10, Supertrend: 10, Volume: 10, Structure: 5).
 * 9. Exit engine with Swing / ATR Stop Loss, 1:1.5 T1, 1:2 T2, Trailing Stop via Supertrend/EMA 9,
 *    exit on opposite momentum / setup invalidation, and duplicate setup suppression.
 * 10. Strict safety: Informational signals only. Never place automated orders.
 */
object NiftyOptionSignalEngine {

    private const val BAR_15M_SECONDS = 900L
    private const val BAR_3M_SECONDS = 180L
    private const val MIN_BARS_REQUIRED = 35 // Required for full MACD (26+9) and RSI/Supertrend convergence
    private const val MAX_15M_CANDLE_LAG_MS = 30L * 60L * 1000L
    private const val MACD_EPSILON = 1e-6

    fun evaluateFromUpstoxCandles(
        cmp: Double,
        change: Double = 0.0,
        changePercent: Double = 0.0,
        connectionState: UpstoxConnectionState,
        snapshot15m: AggregatedTimeframeSnapshot,
        snapshot3m: AggregatedTimeframeSnapshot,
        lastTickTimestampMs: Long,
        nowEpochMs: Long = System.currentTimeMillis(),
        previousSignal: NiftySignalResult? = null,
        pcr: Double? = null,
        isOiBullishOrBearish: Boolean? = null,
        derivatives: DerivativesChainSnapshot? = null,
        explicitCmpStatus: DataStatus? = null
    ): NiftySignalResult {
        val baseCmpStatus = when (connectionState) {
            UpstoxConnectionState.LIVE -> DataStatus.LIVE
            UpstoxConnectionState.STALE -> DataStatus.DELAYED
            UpstoxConnectionState.MARKET_CLOSED -> DataStatus.EOD
            UpstoxConnectionState.DISCONNECTED,
            UpstoxConnectionState.CONNECTING,
            UpstoxConnectionState.AUTHENTICATING,
            UpstoxConnectionState.CONNECTED,
            UpstoxConnectionState.UNAUTHORIZED,
            UpstoxConnectionState.ERROR -> DataStatus.UNAVAILABLE
        }
        val cmpStatus = explicitCmpStatus ?: baseCmpStatus

        val status15m = mapCandleSeriesToDataStatus(snapshot15m.status, connectionState)
        val status3m = mapCandleSeriesToDataStatus(snapshot3m.status, connectionState)

        val completed15m = snapshot15m.completedCandles
        val completed3m = snapshot3m.completedCandles

        val hasIncomplete15m = snapshot15m.hasIncompleteCandlesInRecentWindow ||
            snapshot15m.hasMissingIntervalsInRecentWindow ||
            completed15m.takeLast(MIN_BARS_REQUIRED).any { it.isIncomplete }
        val hasIncomplete3m = snapshot3m.hasIncompleteCandlesInRecentWindow ||
            snapshot3m.hasMissingIntervalsInRecentWindow ||
            completed3m.takeLast(MIN_BARS_REQUIRED).any { it.isIncomplete } ||
            (snapshot3m.lastClosedCandle?.isIncomplete == true)

        val volumeAvailable = snapshot3m.isVolumeAvailable

        return evaluateNiftySignal(
            cmp = cmp,
            change = change,
            changePercent = changePercent,
            bars15m = completed15m.map { it.toOhlcvBar() },
            bars3m = completed3m.map { it.toOhlcvBar() },
            dataStatus = cmpStatus,
            lastUpdatedEpochMs = lastTickTimestampMs,
            dataSource = "UPSTOX V3 (${CandleOrigin.LOCALLY_AGGREGATED_UPSTOX_TICKS.labelEn})",
            nowEpochMs = nowEpochMs,
            bars15mDataStatus = status15m,
            bars3mDataStatus = status3m,
            isFromCache = false,
            previousSignal = previousSignal,
            hasIncomplete15mCandles = hasIncomplete15m,
            hasIncomplete3mCandles = hasIncomplete3m,
            isVolumeAvailable = volumeAvailable,
            candleOriginLabel = CandleOrigin.LOCALLY_AGGREGATED_UPSTOX_TICKS.labelEn,
            pcr = pcr,
            isOiBullishOrBearish = isOiBullishOrBearish,
            derivatives = derivatives
        )
    }

    private fun mapCandleSeriesToDataStatus(
        seriesStatus: CandleSeriesStatus,
        connectionState: UpstoxConnectionState
    ): DataStatus {
        if (connectionState == UpstoxConnectionState.MARKET_CLOSED || seriesStatus == CandleSeriesStatus.MARKET_CLOSED) {
            return DataStatus.EOD
        }
        if (connectionState != UpstoxConnectionState.LIVE) {
            return if (connectionState == UpstoxConnectionState.STALE) DataStatus.DELAYED else DataStatus.UNAVAILABLE
        }
        return when (seriesStatus) {
            CandleSeriesStatus.LIVE_COMPLETE -> DataStatus.LIVE
            CandleSeriesStatus.STALE -> DataStatus.DELAYED
            CandleSeriesStatus.MARKET_CLOSED -> DataStatus.EOD
            CandleSeriesStatus.FORMING,
            CandleSeriesStatus.INCOMPLETE,
            CandleSeriesStatus.DISCONNECTED,
            CandleSeriesStatus.UNAVAILABLE -> DataStatus.UNAVAILABLE
        }
    }

    fun evaluateNiftySignal(
        cmp: Double,
        change: Double = 0.0,
        changePercent: Double = 0.0,
        bars15m: List<OhlcvBar>,
        bars3m: List<OhlcvBar>,
        dataStatus: DataStatus,
        lastUpdatedEpochMs: Long,
        dataSource: String,
        nowEpochMs: Long = System.currentTimeMillis(),
        bars15mDataStatus: DataStatus = dataStatus,
        bars3mDataStatus: DataStatus = dataStatus,
        isFromCache: Boolean = false,
        previousSignal: NiftySignalResult? = null,
        hasIncomplete15mCandles: Boolean = false,
        hasIncomplete3mCandles: Boolean = false,
        isVolumeAvailable: Boolean = true,
        candleOriginLabel: String? = null,
        pcr: Double? = null,
        isOiBullishOrBearish: Boolean? = null,
        derivatives: DerivativesChainSnapshot? = null
    ): NiftySignalResult {
        val confirmations = mutableListOf<String>()
        val invalidationReasons = mutableListOf<String>()

        // -------------------------------------------------------------
        // 0. STRICT CMP GUARD (BEFORE ANY INDICATORS, SCORING OR EXITS)
        // -------------------------------------------------------------
        if (!cmp.isFinite() || cmp <= 0.0) {
            return buildBlockedResult(
                cmp = 0.0,
                change = 0.0,
                changePercent = 0.0,
                action = NiftySignalAction.NO_TRADE,
                tier = NiftySignalTier.NO_TRADE,
                dataStatus = DataStatus.UNAVAILABLE,
                entryStatus3m = "NIFTY 50 spot price unavailable",
                invalidationReasons = listOf("Invalid or unavailable NIFTY 50 spot CMP ($cmp) — live signals blocked."),
                dataSource = dataSource,
                lastUpdatedEpochMs = lastUpdatedEpochMs,
                isVolumeAvailable = isVolumeAvailable,
                candleOriginLabel = candleOriginLabel
            )
        }

        // -------------------------------------------------------------
        // 1. DATA FRESHNESS, TIMESTAMP, SESSION & LIVE STATUS CHECKS
        // -------------------------------------------------------------
        val isMissingClockOrTickTs = nowEpochMs <= 0L || lastUpdatedEpochMs <= 0L
        val isFutureTickTs = !isMissingClockOrTickTs && lastUpdatedEpochMs > nowEpochMs
        if (isMissingClockOrTickTs || isFutureTickTs) {
            val reason = if (isFutureTickTs) {
                "Future LIVE feed timestamp ($lastUpdatedEpochMs > $nowEpochMs) rejected — signals blocked."
            } else {
                "Invalid or missing LIVE feed timestamp — signals blocked."
            }
            return buildBlockedResult(
                cmp = cmp,
                change = change,
                changePercent = changePercent,
                action = NiftySignalAction.NO_TRADE,
                tier = NiftySignalTier.NO_TRADE,
                dataStatus = DataStatus.UNAVAILABLE,
                entryStatus3m = if (isFutureTickTs) {
                    "Future NIFTY 50 timestamp rejected"
                } else {
                    "Invalid or missing NIFTY 50 timestamp"
                },
                invalidationReasons = listOf(reason),
                dataSource = dataSource,
                lastUpdatedEpochMs = lastUpdatedEpochMs,
                isVolumeAvailable = isVolumeAvailable,
                candleOriginLabel = candleOriginLabel
            )
        }

        val sessionStatus = MarketSessionEngine.evaluateSession(nowEpochMs)
        val safeCmpStatus = MarketSessionEngine.sanitizeStatusForSymbol("^NSEI", dataStatus, nowEpochMs)
        val safe15mStatus = MarketSessionEngine.sanitizeStatusForSymbol("^NSEI", bars15mDataStatus, nowEpochMs)
        val safe3mStatus = MarketSessionEngine.sanitizeStatusForSymbol("^NSEI", bars3mDataStatus, nowEpochMs)
        val cmpValidation = MarketSessionEngine.validateIntradayData(
            dataStatus = safeCmpStatus,
            dataTimestampEpochMs = lastUpdatedEpochMs,
            nowEpochMs = nowEpochMs
        )

        if (safeCmpStatus == DataStatus.UNAVAILABLE ||
            safe15mStatus == DataStatus.UNAVAILABLE ||
            safe3mStatus == DataStatus.UNAVAILABLE
        ) {
            if (safeCmpStatus == DataStatus.UNAVAILABLE) {
                invalidationReasons += "CMP feed status is UNAVAILABLE — Live signals strictly blocked for capital protection."
            }
            if (safe15mStatus == DataStatus.UNAVAILABLE || safe3mStatus == DataStatus.UNAVAILABLE) {
                invalidationReasons += "Multi-timeframe candle feed status (15m: $safe15mStatus, 3m: $safe3mStatus) is UNAVAILABLE — Live signals blocked."
            }
            return buildBlockedResult(
                cmp = cmp,
                change = change,
                changePercent = changePercent,
                action = NiftySignalAction.NO_TRADE,
                tier = NiftySignalTier.NO_TRADE,
                dataStatus = DataStatus.UNAVAILABLE,
                entryStatus3m = "NIFTY 50 feed unavailable",
                invalidationReasons = invalidationReasons.distinct(),
                dataSource = dataSource,
                lastUpdatedEpochMs = lastUpdatedEpochMs,
                isVolumeAvailable = isVolumeAvailable,
                candleOriginLabel = candleOriginLabel
            )
        }

        val dataAgeMs = (nowEpochMs - lastUpdatedEpochMs).coerceAtLeast(0L)
        val isStaleAge = dataAgeMs > MarketSessionEngine.SIGNAL_MAX_STALENESS_MS
        val isCmpLive = safeCmpStatus == DataStatus.LIVE
        val is15mLive = safe15mStatus == DataStatus.LIVE
        val is3mLive = safe3mStatus == DataStatus.LIVE
        val isSessionOpen = sessionStatus.isIndianExchangeOpen

        if (!isSessionOpen || !isCmpLive || !is15mLive || !is3mLive || isFromCache || isStaleAge || !cmpValidation.isValid) {
            if (!isSessionOpen) {
                invalidationReasons += "Market session closed (${sessionStatus.phase.name}) — live intraday signals blocked."
            }
            if (!isCmpLive) {
                invalidationReasons += "CMP feed status is $safeCmpStatus — Live signals strictly blocked for capital protection."
            }
            if (!is15mLive || !is3mLive) {
                invalidationReasons += "Multi-timeframe candle feed status (15m: $safe15mStatus, 3m: $safe3mStatus) is not LIVE — Live signals blocked."
            }
            if (isFromCache) {
                invalidationReasons += "Cached candle snapshot detected — Live signals require fresh non-cached data."
            }
            if (isStaleAge) {
                invalidationReasons += "Feed age is ${dataAgeMs / 1000}s (>15m lag) — Live tick stream required."
            }
            val honestStatus = resolveHonestNonLiveStatus(
                safeCmpStatus = safeCmpStatus,
                safe15mStatus = safe15mStatus,
                safe3mStatus = safe3mStatus,
                isSessionOpen = isSessionOpen,
                isStaleAge = isStaleAge,
                isFromCache = isFromCache
            )
            return buildBlockedResult(
                cmp = cmp,
                change = change,
                changePercent = changePercent,
                action = NiftySignalAction.WAIT,
                tier = NiftySignalTier.WAIT,
                dataStatus = honestStatus,
                entryStatus3m = when {
                    !isSessionOpen -> "Market closed (${honestStatus.labelEn}) — waiting for live session"
                    isFromCache -> "Cached snapshot detected — waiting for live exchange feed"
                    isStaleAge -> "Stale feed (>15m) — waiting for fresh LIVE tick stream"
                    else -> "Waiting for Fresh LIVE 15m & 3m Exchange Feed"
                },
                invalidationReasons = invalidationReasons.distinct(),
                dataSource = dataSource,
                lastUpdatedEpochMs = lastUpdatedEpochMs,
                isVolumeAvailable = isVolumeAvailable,
                candleOriginLabel = candleOriginLabel
            )
        }

        val isLiveStatus = !hasIncomplete15mCandles && !hasIncomplete3mCandles
        val isFresh = true

        if (hasIncomplete15mCandles) {
            invalidationReasons += "Incomplete or gapped 15m tick candles detected — Live signals blocked."
        }
        if (hasIncomplete3mCandles) {
            invalidationReasons += "Incomplete or gapped 3m tick candles detected — Confirmed close entry blocked."
        }

        // Validate candle completeness & OHLC integrity (Step 3.2)
        val nowSec = nowEpochMs / 1000L
        val valid15m = bars15m.filter { isValidOhlcvBar(it, nowSec) }
        val valid3m = bars3m.filter { isValidOhlcvBar(it, nowSec) }

        val are15mValid = valid15m.size == bars15m.size && isStrictlyIncreasingTimestamps(valid15m) && !hasAbnormalGap(valid15m, BAR_15M_SECONDS)
        val are3mValid = valid3m.size == bars3m.size && isStrictlyIncreasingTimestamps(valid3m) && !hasAbnormalGap(valid3m, BAR_3M_SECONDS)

        if (bars15m.isNotEmpty() && !are15mValid) {
            invalidationReasons += "Invalid, gapped, or out-of-order 15m candle data detected."
        }
        if (bars3m.isNotEmpty() && !are3mValid) {
            invalidationReasons += "Invalid, gapped, or out-of-order 3m candle data detected."
        }

        // Confirmed closed bars (excluding forming candles where nowSec < timestampSec + intervalSec)
        val confirmedBars15m = valid15m.filter { (it.timestampSec + BAR_15M_SECONDS) <= nowSec }
        val confirmedBars3m = valid3m.filter { (it.timestampSec + BAR_3M_SECONDS) <= nowSec }

        val lastConfirmed3mBar = confirmedBars3m.lastOrNull()
        val last15mBar = confirmedBars15m.lastOrNull()

        val hasSufficient15m = confirmedBars15m.size >= MIN_BARS_REQUIRED && are15mValid && !hasIncomplete15mCandles
        val hasSufficient3m = confirmedBars3m.size >= MIN_BARS_REQUIRED && are3mValid && !hasIncomplete3mCandles
        if (!hasSufficient15m || !hasSufficient3m) {
            invalidationReasons += "Insufficient valid closed candle series (15m: ${confirmedBars15m.size}, closed 3m: ${confirmedBars3m.size}, min $MIN_BARS_REQUIRED needed)."
        }

        // Synchronized candle timestamp freshness checks
        val last3mCloseMs = lastConfirmed3mBar?.let { (it.timestampSec + BAR_3M_SECONDS) * 1000L } ?: 0L
        val last15mOpenMs = last15mBar?.let { it.timestampSec * 1000L } ?: 0L
        val is3mBarFuture = lastConfirmed3mBar != null && lastConfirmed3mBar.timestampSec * 1000L > nowEpochMs + 60_000L
        val is15mBarFuture = last15mBar != null && last15mOpenMs > nowEpochMs + 60_000L

        val is3mBarFresh = lastConfirmed3mBar != null && !is3mBarFuture &&
            (nowEpochMs - last3mCloseMs).coerceAtLeast(0L) <= MarketSessionEngine.SIGNAL_MAX_STALENESS_MS
        val is15mBarFresh = last15mBar != null && !is15mBarFuture &&
            (nowEpochMs - last15mOpenMs).coerceAtLeast(0L) <= MAX_15M_CANDLE_LAG_MS

        if (lastConfirmed3mBar != null && (!is3mBarFresh || is3mBarFuture)) {
            invalidationReasons += "3m candle stream is stale or desynchronized with current clock."
        }
        if (last15mBar != null && (!is15mBarFresh || is15mBarFuture)) {
            invalidationReasons += "15m candle stream is stale or desynchronized with current clock."
        }

        val isConfirmedClose = hasSufficient3m && lastConfirmed3mBar != null && !is3mBarFuture &&
            nowSec >= (lastConfirmed3mBar.timestampSec + BAR_3M_SECONDS) && !hasIncomplete3mCandles

        val isLiveFreshData = isLiveStatus && isFresh && is3mBarFresh && is15mBarFresh &&
            are15mBarsValid && are3mBarsValid

        // -------------------------------------------------------------
        // 2. 15-MINUTE PRIMARY TREND CONFIRMATION
        // -------------------------------------------------------------
        val closes15 = bars15m.map { it.close }
        val ema9_15m = TechnicalIndicatorEngine.calculateEma(closes15, 9)
        val ema21_15m = TechnicalIndicatorEngine.calculateEma(closes15, 21)
        val ema50_15m = TechnicalIndicatorEngine.calculateEma(closes15, 50)
        val ema200_15m = TechnicalIndicatorEngine.calculateEma(closes15, 200)
        val vwap15m = TechnicalIndicatorEngine.calculateVwap(bars15m)
            ?: if (!isVolumeAvailable && bars15m.isNotEmpty()) {
                bars15m.map { (it.high + it.low + it.close) / 3.0 }.average()
            } else {
                closes15.lastOrNull() ?: cmp
            }
        val macd15m = TechnicalIndicatorEngine.calculateMacd(closes15)
        val macd15mSeries = TechnicalIndicatorEngine.calculateMacdSeries(closes15)
        val prevHist15 = macd15mSeries.histogram.dropLast(1).lastOrNull()?.takeIf { !it.isNaN() }
        val currHist15 = macd15mSeries.histogram.lastOrNull()?.takeIf { !it.isNaN() }
        val is15mMacdBullCross = prevHist15 != null && currHist15 != null && prevHist15 <= 0.0 && currHist15 > 0.0
        val is15mMacdBearCross = prevHist15 != null && currHist15 != null && prevHist15 >= 0.0 && currHist15 < 0.0

        val is15mEmaBullish = ema9_15m != null && ema21_15m != null && ema9_15m > ema21_15m
        val is15mEmaBearish = ema9_15m != null && ema21_15m != null && ema9_15m < ema21_15m
        val is15mPriceAboveVwap = cmp > vwap15m
        val is15mPriceBelowVwap = cmp < vwap15m

        val is15mEma50_200Bullish = when {
            ema50_15m != null && ema200_15m != null -> cmp > ema50_15m && (ema50_15m > ema200_15m || cmp > ema200_15m)
            ema50_15m != null -> cmp > ema50_15m
            else -> is15mEmaBullish
        }

        val is15mEma50_200Bearish = when {
            ema50_15m != null && ema200_15m != null -> cmp < ema50_15m && (ema50_15m < ema200_15m || cmp < ema200_15m)
            ema50_15m != null -> cmp < ema50_15m
            else -> is15mEmaBearish
        }

        val is15mMacdBullish = is15mMacdBullCross || (
            macd15m != null && (
                macd15m.histogram > MACD_EPSILON ||
                    macd15m.macd > macd15m.signal + MACD_EPSILON ||
                    (macd15m.macd > 0.0 && macd15m.histogram >= -MACD_EPSILON)
                )
            )
        val is15mMacdBearish = is15mMacdBearCross || (
            macd15m != null && (
                macd15m.histogram < -MACD_EPSILON ||
                    macd15m.macd < macd15m.signal - MACD_EPSILON ||
                    (macd15m.macd < 0.0 && macd15m.histogram <= MACD_EPSILON)
                )
            )

        val is15mFullBullish = hasSufficient15m && is15mEmaBullish && is15mPriceAboveVwap && is15mEma50_200Bullish && is15mMacdBullish
        val is15mFullBearish = hasSufficient15m && is15mEmaBearish && is15mPriceBelowVwap && is15mEma50_200Bearish && is15mMacdBearish

        val primaryTrend15m = when {
            is15mFullBullish -> TimeframeTrend.BULLISH
            is15mFullBearish -> TimeframeTrend.BEARISH
            else -> TimeframeTrend.SIDEWAYS
        }

        if (primaryTrend15m == TimeframeTrend.BULLISH) {
            confirmations += "15m Primary Trend: BULLISH (EMA 9>21, Above VWAP, EMA 50/200, MACD+)"
        } else if (primaryTrend15m == TimeframeTrend.BEARISH) {
            confirmations += "15m Primary Trend: BEARISH (EMA 9<21, Below VWAP, EMA 50/200, MACD-)"
        } else {
            invalidationReasons += "15m Primary Trend is SIDEWAYS / Mixed — Trend alignment required before entry."
        }

        // -------------------------------------------------------------
        // 3. 3-MINUTE ENTRY/EXIT ENGINE (ON CONFIRMED CLOSED CANDLES)
        // -------------------------------------------------------------
        val evalBars3m = if (confirmedBars3m.isNotEmpty()) confirmedBars3m else bars3m
        val closes3m = evalBars3m.map { it.close }
        val ema9_3m = TechnicalIndicatorEngine.calculateEma(closes3m, 9)
        val ema21_3m = TechnicalIndicatorEngine.calculateEma(closes3m, 21)
        val rsi14_3m = TechnicalIndicatorEngine.calculateRsi(closes3m, 14)
        val macd3m = TechnicalIndicatorEngine.calculateMacd(closes3m)
        val macd3mSeries = TechnicalIndicatorEngine.calculateMacdSeries(closes3m)
        val prevHist3m = macd3mSeries.histogram.dropLast(1).lastOrNull()?.takeIf { !it.isNaN() }
        val currHist3m = macd3mSeries.histogram.lastOrNull()?.takeIf { !it.isNaN() }
        val is3mMacdBullCross = prevHist3m != null && currHist3m != null && prevHist3m <= 0.0 && currHist3m > 0.0
        val is3mMacdBearCross = prevHist3m != null && currHist3m != null && prevHist3m >= 0.0 && currHist3m < 0.0

        val vwap3m = TechnicalIndicatorEngine.calculateVwap(evalBars3m)
            ?: if (!isVolumeAvailable && evalBars3m.isNotEmpty()) {
                evalBars3m.map { (it.high + it.low + it.close) / 3.0 }.average()
            } else {
                closes3m.lastOrNull() ?: cmp
            }
        val supertrend3m = TechnicalIndicatorEngine.calculateSupertrend(evalBars3m, 10, 3.0)
        val isStBullish3m = supertrend3m.isBullish.lastOrNull()
        val stLevel3m = supertrend3m.values.lastOrNull()?.takeIf { !it.isNaN() }

        val lastVol = evalBars3m.lastOrNull()?.volume ?: 0L
        val histVols = evalBars3m.dropLast(1).map { it.volume }.filter { it > 0L }
        val avgVol20 = if (histVols.size >= 5) histVols.takeLast(20).average() else 0.0
        val isVolAboveAvg = isVolumeAvailable && lastVol > 0L && avgVol20 > 0.0 && lastVol > avgVol20
        val isVolGateSatisfied = if (isVolumeAvailable) isVolAboveAvg else true

        if (isVolumeAvailable && lastVol <= 0L && evalBars3m.isNotEmpty()) {
            invalidationReasons += "3m Volume unavailable (0) — Volume above 20-period average is mandatory."
        } else if (!isVolumeAvailable) {
            confirmations += "Volume: Unavailable (Spot Index Tick Feed — not fabricated)"
        }

        // CE 3m Entry Conditions
        val is3mCeEma = ema9_3m != null && ema21_3m != null && ema9_3m > ema21_3m
        val is3mCeRsi = rsi14_3m != null && rsi14_3m > 55.0
        val is3mCeMacd = is3mMacdBullCross || (
            macd3m != null && (
                macd3m.histogram > MACD_EPSILON ||
                    macd3m.macd > macd3m.signal + MACD_EPSILON ||
                    (macd3m.macd > 0.0 && macd3m.histogram >= -MACD_EPSILON)
                )
            )
        val is3mCeVwap = cmp > vwap3m
        val is3mCeSupertrend = isStBullish3m == true && (stLevel3m == null || cmp >= stLevel3m)

        val ceEntryConditionsMet = primaryTrend15m == TimeframeTrend.BULLISH &&
            is3mCeEma && is3mCeRsi && is3mCeMacd && is3mCeVwap && is3mCeSupertrend &&
            isVolGateSatisfied && isConfirmedClose

        // PE 3m Entry Conditions
        val is3mPeEma = ema9_3m != null && ema21_3m != null && ema9_3m < ema21_3m
        val is3mPeRsi = rsi14_3m != null && rsi14_3m < 45.0
        val is3mPeMacd = is3mMacdBearCross || (
            macd3m != null && (
                macd3m.histogram < -MACD_EPSILON ||
                    macd3m.macd < macd3m.signal - MACD_EPSILON ||
                    (macd3m.macd < 0.0 && macd3m.histogram <= MACD_EPSILON)
                )
            )
        val is3mPeVwap = cmp < vwap3m
        val is3mPeSupertrend = isStBullish3m == false && (stLevel3m == null || cmp <= stLevel3m)

        val peEntryConditionsMet = primaryTrend15m == TimeframeTrend.BEARISH &&
            is3mPeEma && is3mPeRsi && is3mPeMacd && is3mPeVwap && is3mPeSupertrend &&
            isVolGateSatisfied && isConfirmedClose

        // Add granular confirmations
        if (is3mCeEma) confirmations += "3m EMA 9 > EMA 21 bullish momentum"
        if (is3mPeEma) confirmations += "3m EMA 9 < EMA 21 bearish momentum"
        if (is3mCeRsi) confirmations += "3m RSI 14 (${String.format(Locale.US, "%.1f", rsi14_3m)}) > 55"
        if (is3mPeRsi) confirmations += "3m RSI 14 (${String.format(Locale.US, "%.1f", rsi14_3m)}) < 45"
        if (is3mCeMacd) confirmations += if (is3mMacdBullCross) "3m MACD bullish crossover" else "3m MACD positive momentum"
        if (is3mPeMacd) confirmations += if (is3mMacdBearCross) "3m MACD bearish crossover" else "3m MACD negative momentum"
        if (is3mCeVwap) confirmations += "Price above 3m VWAP (${String.format(Locale.US, "%.1f", vwap3m)})"
        if (is3mPeVwap) confirmations += "Price below 3m VWAP (${String.format(Locale.US, "%.1f", vwap3m)})"
        if (is3mCeSupertrend) confirmations += "3m Supertrend BUY active"
        if (is3mPeSupertrend) confirmations += "3m Supertrend SELL active"
        if (isVolAboveAvg) confirmations += "Volume ($lastVol) > 20MA average (${avgVol20.toLong()})"
        if (isConfirmedClose) confirmations += "Confirmed 3m candle close verified"

        // Check for conflicting timeframe trend
        val isConflictingTrend = (primaryTrend15m == TimeframeTrend.BULLISH && is3mPeEma) ||
            (primaryTrend15m == TimeframeTrend.BEARISH && is3mCeEma)
        if (isConflictingTrend) {
            invalidationReasons += "Conflicting Timeframes: 15m trend does not align with 3m momentum."
        }

        // -------------------------------------------------------------
        // 4. SIGNAL STRENGTH SCORING (0–100 Weighted Score)
        // -------------------------------------------------------------
        val targetDirectionIsCe = primaryTrend15m == TimeframeTrend.BULLISH ||
            (primaryTrend15m == TimeframeTrend.SIDEWAYS && is3mCeEma && is3mCeVwap)

        // Pillar 1: 15m Trend (25 pts)
        val trend15mScore = when {
            targetDirectionIsCe && primaryTrend15m == TimeframeTrend.BULLISH -> 25
            !targetDirectionIsCe && primaryTrend15m == TimeframeTrend.BEARISH -> 25
            primaryTrend15m == TimeframeTrend.SIDEWAYS && (is15mEmaBullish || is15mEmaBearish) -> 12
            else -> 0
        }

        // Pillar 2: EMA Alignment (15 pts)
        val emaAlignmentScore = when {
            targetDirectionIsCe && is3mCeEma -> 15
            !targetDirectionIsCe && is3mPeEma -> 15
            else -> 0
        }

        // Pillar 3: VWAP (15 pts)
        val vwapScore = when {
            targetDirectionIsCe && is3mCeVwap && is15mPriceAboveVwap -> 15
            targetDirectionIsCe && is3mCeVwap -> 10
            !targetDirectionIsCe && is3mPeVwap && is15mPriceBelowVwap -> 15
            !targetDirectionIsCe && is3mPeVwap -> 10
            else -> 0
        }

        // Pillar 4: RSI (10 pts)
        val rsiScore = when {
            targetDirectionIsCe && rsi14_3m != null && rsi14_3m in 58.0..75.0 -> 10
            targetDirectionIsCe && rsi14_3m != null && rsi14_3m > 55.0 -> 8
            !targetDirectionIsCe && rsi14_3m != null && rsi14_3m in 25.0..42.0 -> 10
            !targetDirectionIsCe && rsi14_3m != null && rsi14_3m < 45.0 -> 8
            else -> 0
        }

        // Pillar 5: MACD (10 pts)
        val macdScore = when {
            targetDirectionIsCe && is3mCeMacd -> 10
            !targetDirectionIsCe && is3mPeMacd -> 10
            else -> 0
        }

        // Pillar 6: Supertrend (10 pts)
        val supertrendScore = when {
            targetDirectionIsCe && is3mCeSupertrend -> 10
            !targetDirectionIsCe && is3mPeSupertrend -> 10
            else -> 0
        }

        // Pillar 7: Volume (10 pts)
        val volumeScore = when {
            !isVolumeAvailable -> 0
            isVolAboveAvg && lastVol >= (avgVol20 * 1.25) -> 10
            isVolAboveAvg -> 8
            lastVol > 0L -> 4
            else -> 0
        }

        // Pillar 8: Market Structure / Breakout (5 pts)
        val recentBars = evalBars3m.takeLast(6)
        val recentHigh = recentBars.maxOfOrNull { it.high } ?: cmp
        val recentLow = recentBars.minOfOrNull { it.low } ?: cmp
        val marketStructureScore = when {
            targetDirectionIsCe && cmp >= (recentHigh - 2.0) -> 5
            !targetDirectionIsCe && cmp <= (recentLow + 2.0) -> 5
            else -> 2
        }

        val totalScore = (trend15mScore + emaAlignmentScore + vwapScore + rsiScore +
            macdScore + supertrendScore + volumeScore + marketStructureScore).coerceIn(0, 100)

        // Classification
        val tier = when {
            totalScore >= 80 -> NiftySignalTier.STRONG_BUY
            totalScore >= 70 -> NiftySignalTier.BUY
            totalScore >= 50 -> NiftySignalTier.WAIT
            else -> NiftySignalTier.NO_TRADE
        }

        // -------------------------------------------------------------
        // 5. ACTION & MANDATORY SAFETY GUARDS
        // -------------------------------------------------------------
        val action: NiftySignalAction = when {
            !isLiveFreshData -> NiftySignalAction.WAIT
            !hasSufficient15m || !hasSufficient3m -> NiftySignalAction.NO_TRADE
            !isConfirmedClose -> NiftySignalAction.WAIT
            isConflictingTrend -> NiftySignalAction.WAIT
            ceEntryConditionsMet && totalScore >= 70 -> NiftySignalAction.BUY_CE
            peEntryConditionsMet && totalScore >= 70 -> NiftySignalAction.BUY_PE
            totalScore >= 50 -> NiftySignalAction.WAIT
            else -> NiftySignalAction.NO_TRADE
        }

        val entryStatus3m = when (action) {
            NiftySignalAction.BUY_CE -> "CE Entry Confirmed (15m Bullish + 3m Momentum Aligned)"
            NiftySignalAction.BUY_PE -> "PE Entry Confirmed (15m Bearish + 3m Momentum Aligned)"
            NiftySignalAction.WAIT -> when {
                hasIncomplete3mCandles || hasIncomplete15mCandles -> "Incomplete Tick Candle Coverage (Entry Blocked)"
                !isLiveFreshData -> "Waiting for Fresh LIVE 15m & 3m Exchange Feed"
                !isConfirmedClose -> "Waiting for Confirmed 3m Candle Close"
                isConflictingTrend -> "Conflicting Timeframe Trends (15m vs 3m)"
                primaryTrend15m == TimeframeTrend.SIDEWAYS -> "15m Primary Trend is Sideways (No Clear Trend)"
                targetDirectionIsCe && !is3mCeRsi -> "Waiting for 3m RSI > 55 confirmation"
                targetDirectionIsCe && isVolumeAvailable && !isVolAboveAvg -> "Waiting for 3m Volume > 20MA confirmation"
                !targetDirectionIsCe && !is3mPeRsi -> "Waiting for 3m RSI < 45 confirmation"
                !targetDirectionIsCe && isVolumeAvailable && !isVolAboveAvg -> "Waiting for 3m Volume > 20MA confirmation"
                else -> "Setup Forming — Waiting for Final Multi-Indicator Alignment"
            }
            NiftySignalAction.NO_TRADE -> if (!hasSufficient15m || !hasSufficient3m) {
                "Insufficient Candle History (Need $MIN_BARS_REQUIRED closed 15m & 3m bars)"
            } else {
                "No Trade Setup (Score $totalScore/100 Below Threshold)"
            }
        }

        // -------------------------------------------------------------
        // 6. EXIT ENGINE, DUPLICATE PREVENTION & RISK-REWARD (1:1.5 / 1:2)
        // -------------------------------------------------------------
        val atr = TechnicalIndicatorEngine.calculateAtr(evalBars3m, 14) ?: (cmp * 0.0035)
        var entryPrice: Double? = null
        var stopLoss: Double? = null
        var target1: Double? = null
        var target2: Double? = null
        var riskRewardRatio: String? = null
        var trailingStop: Double? = null

        val lastBarSec = lastConfirmed3mBar?.timestampSec ?: (lastUpdatedEpochMs / 1000L)
        var setupSignature = "$action-$lastBarSec"
        var isDuplicateSetup = false
        var exitAlertReason: String? = null

        if (action == NiftySignalAction.BUY_CE) {
            val isContinuingSameCeSetup = previousSignal?.action == NiftySignalAction.BUY_CE &&
                previousSignal.entryPrice != null &&
                previousSignal.stopLoss != null &&
                cmp > previousSignal.stopLoss

            if (isContinuingSameCeSetup) {
                isDuplicateSetup = true
                setupSignature = previousSignal!!.setupSignature ?: setupSignature
                entryPrice = previousSignal.entryPrice
                stopLoss = previousSignal.stopLoss
                target1 = previousSignal.target1
                target2 = previousSignal.target2
                riskRewardRatio = previousSignal.riskRewardRatio
                val liveTrail = round(maxOf(stLevel3m ?: stopLoss!!, ema9_3m ?: stopLoss!!) * 10) / 10.0
                val prevTrail = previousSignal.trailingStop ?: stopLoss!!
                trailingStop = maxOf(prevTrail, liveTrail).coerceAtMost(cmp - 5.0)
            } else {
                entryPrice = round(cmp * 10) / 10.0
                val recentSwingLow = evalBars3m.takeLast(8).minOfOrNull { it.low } ?: (cmp - 20.0)
                val atrStop = cmp - (1.25 * atr)
                val rawSl = minOf(recentSwingLow, atrStop).coerceAtMost(cmp - 12.0)
                stopLoss = round(rawSl * 10) / 10.0
                val risk = (entryPrice - stopLoss).coerceAtLeast(10.0)
                target1 = round((entryPrice + 1.5 * risk) * 10) / 10.0
                target2 = round((entryPrice + 2.0 * risk) * 10) / 10.0
                riskRewardRatio = "1:1.5 (T1) / 1:2.0 (T2)"
                trailingStop = round(maxOf(stLevel3m ?: rawSl, ema9_3m ?: rawSl) * 10) / 10.0
            }
        } else if (action == NiftySignalAction.BUY_PE) {
            val isContinuingSamePeSetup = previousSignal?.action == NiftySignalAction.BUY_PE &&
                previousSignal.entryPrice != null &&
                previousSignal.stopLoss != null &&
                cmp < previousSignal.stopLoss

            if (isContinuingSamePeSetup) {
                isDuplicateSetup = true
                setupSignature = previousSignal!!.setupSignature ?: setupSignature
                entryPrice = previousSignal.entryPrice
                stopLoss = previousSignal.stopLoss
                target1 = previousSignal.target1
                target2 = previousSignal.target2
                riskRewardRatio = previousSignal.riskRewardRatio
                val liveTrail = round(minOf(stLevel3m ?: stopLoss!!, ema9_3m ?: stopLoss!!) * 10) / 10.0
                val prevTrail = previousSignal.trailingStop ?: stopLoss!!
                trailingStop = minOf(prevTrail, liveTrail).coerceAtLeast(cmp + 5.0)
            } else {
                entryPrice = round(cmp * 10) / 10.0
                val recentSwingHigh = evalBars3m.takeLast(8).maxOfOrNull { it.high } ?: (cmp + 20.0)
                val atrStop = cmp + (1.25 * atr)
                val rawSl = maxOf(recentSwingHigh, atrStop).coerceAtLeast(cmp + 12.0)
                stopLoss = round(rawSl * 10) / 10.0
                val risk = (stopLoss - entryPrice).coerceAtLeast(10.0)
                target1 = round((entryPrice - 1.5 * risk) * 10) / 10.0
                target2 = round((entryPrice - 2.0 * risk) * 10) / 10.0
                riskRewardRatio = "1:1.5 (T1) / 1:2.0 (T2)"
                trailingStop = round(minOf(stLevel3m ?: rawSl, ema9_3m ?: rawSl) * 10) / 10.0
            }
        } else if (previousSignal != null) {
            // Check Exit on opposite momentum or setup invalidation
            if (previousSignal.action == NiftySignalAction.BUY_CE) {
                val slHit = previousSignal.stopLoss != null && cmp <= previousSignal.stopLoss
                val trailHit = previousSignal.trailingStop != null && cmp < previousSignal.trailingStop
                val momentumFlipped = is3mPeEma || is3mPeMacd || is3mPeSupertrend || primaryTrend15m != TimeframeTrend.BULLISH
                if (slHit || trailHit || momentumFlipped) {
                    exitAlertReason = when {
                        slHit -> "EXIT CE: Stop Loss (${previousSignal.stopLoss}) hit at $cmp"
                        trailHit -> "EXIT CE: Trailing Stop (${previousSignal.trailingStop}) breached"
                        else -> "EXIT CE: Confirmed opposite momentum / 15m-3m setup invalidated"
                    }
                    invalidationReasons += exitAlertReason
                }
            } else if (previousSignal.action == NiftySignalAction.BUY_PE) {
                val slHit = previousSignal.stopLoss != null && cmp >= previousSignal.stopLoss
                val trailHit = previousSignal.trailingStop != null && cmp > previousSignal.trailingStop
                val momentumFlipped = is3mCeEma || is3mCeMacd || is3mCeSupertrend || primaryTrend15m != TimeframeTrend.BEARISH
                if (slHit || trailHit || momentumFlipped) {
                    exitAlertReason = when {
                        slHit -> "EXIT PE: Stop Loss (${previousSignal.stopLoss}) hit at $cmp"
                        trailHit -> "EXIT PE: Trailing Stop (${previousSignal.trailingStop}) breached"
                        else -> "EXIT PE: Confirmed opposite momentum / 15m-3m setup invalidated"
                    }
                    invalidationReasons += exitAlertReason
                }
            }
        }

        val breakdown = NiftyIndicatorBreakdown(
            trend15mScore = trend15mScore,
            emaAlignmentScore = emaAlignmentScore,
            vwapScore = vwapScore,
            rsiScore = rsiScore,
            macdScore = macdScore,
            supertrendScore = supertrendScore,
            volumeScore = volumeScore,
            marketStructureScore = marketStructureScore,
            totalScore = totalScore,
            ema9_15m = ema9_15m,
            ema21_15m = ema21_15m,
            ema50_15m = ema50_15m,
            ema200_15m = ema200_15m,
            vwap15m = vwap15m,
            macdLine15m = macd15m?.macd,
            macdSignal15m = macd15m?.signal,
            macdHistogram15m = macd15m?.histogram,
            ema9_3m = ema9_3m,
            ema21_3m = ema21_3m,
            rsi14_3m = rsi14_3m,
            macdLine3m = macd3m?.macd,
            macdSignal3m = macd3m?.signal,
            macdHistogram3m = macd3m?.histogram,
            vwap3m = vwap3m,
            supertrendLevel3m = stLevel3m,
            isSupertrendBullish3m = isStBullish3m,
            volume3m = if (isVolumeAvailable) lastVol else null,
            avgVolume20_3m = if (isVolumeAvailable && avgVol20 > 0.0) avgVol20 else null,
            isConfirmedCandleClose = isConfirmedClose,
            isVolumeAvailable = isVolumeAvailable
        )

        val (effectivePcr, effectiveOiAligned) = resolveOiPcrInputs(
            explicitPcr = pcr,
            explicitOiAligned = isOiBullishOrBearish,
            derivatives = derivatives,
            isCeDirection = targetDirectionIsCe,
            nowEpochMs = nowEpochMs,
            expectedIndexName = "NIFTY 50"
        )
        val tradeQuality = TradeQualityScoreEngine.calculateTradeQualityScore(
            isCeDirection = targetDirectionIsCe,
            primaryTrend15m = primaryTrend15m,
            isEmaAligned = if (targetDirectionIsCe) is3mCeEma else is3mPeEma,
            isVwapAligned = if (targetDirectionIsCe) is3mCeVwap else is3mPeVwap,
            pcr = effectivePcr,
            isOiBullishOrBearish = effectiveOiAligned,
            isVolumeAvailable = isVolumeAvailable,
            isVolumeAboveAvg = isVolAboveAvg,
            isAtSupportOrResistance = marketStructureScore >= 5,
            isConfirmedClose = isConfirmedClose,
            isDataFresh = isLiveFreshData,
            dataStatus = if (isLiveFreshData) DataStatus.LIVE else minNonLiveStatus(dataStatus, bars15mDataStatus, bars3mDataStatus),
            isEquity = false
        )

        return NiftySignalResult(
            cmp = cmp,
            change = change,
            changePercent = changePercent,
            primaryTrend15m = primaryTrend15m,
            entryStatus3m = entryStatus3m,
            action = action,
            tier = tier,
            signalStrengthScore = totalScore,
            entryPrice = entryPrice,
            stopLoss = stopLoss,
            target1 = target1,
            target2 = target2,
            riskRewardRatio = riskRewardRatio,
            trailingStop = trailingStop,
            indicatorBreakdown = breakdown,
            confirmations = confirmations,
            invalidationReasons = invalidationReasons.distinct(),
            dataSource = dataSource,
            lastUpdatedEpochMs = lastUpdatedEpochMs,
            dataStatus = if (isLiveFreshData) DataStatus.LIVE else minNonLiveStatus(dataStatus, bars15mDataStatus, bars3mDataStatus),
            isLiveFreshData = isLiveFreshData,
            setupSignature = setupSignature,
            isDuplicateSetup = isDuplicateSetup,
            exitAlertReason = exitAlertReason,
            bars15mTimestampSec = last15mBar?.timestampSec,
            bars3mTimestampSec = lastConfirmed3mBar?.timestampSec,
            candleOriginLabel = candleOriginLabel,
            tradeQualityScore = tradeQuality
        )
    }

    internal fun resolveOiPcrInputs(
        explicitPcr: Double?,
        explicitOiAligned: Boolean?,
        derivatives: DerivativesChainSnapshot?,
        isCeDirection: Boolean,
        nowEpochMs: Long,
        expectedIndexName: String? = "NIFTY 50",
        explicitDataStatus: DataStatus? = null,
        explicitTimestampEpochMs: Long? = null
    ): Pair<Double?, Boolean> {
        if (derivatives != null) {
            if (!expectedIndexName.isNullOrBlank()) {
                val normExpected = normalizeIndexTokenForDeriv(expectedIndexName)
                val normActual = normalizeIndexTokenForDeriv(derivatives.indexName)
                if (normActual.isEmpty() || normActual != normExpected) {
                    return null to false
                }
            }
            if (!MarketSessionEngine.validateIntradayData(
                    dataStatus = derivatives.dataStatus,
                    dataTimestampEpochMs = derivatives.lastUpdatedEpochMs,
                    nowEpochMs = nowEpochMs
                ).isValid
            ) {
                return null to false
            }
            val chainPcr = derivatives.pcr?.takeIf { it.isFinite() && it > 0.0 }
                ?: explicitPcr?.takeIf { it.isFinite() && it > 0.0 }
                ?: return null to false
            val aligned = explicitOiAligned ?: if (isCeDirection) {
                chainPcr >= 1.05 ||
                    ((derivatives.putWritingChange ?: 0L) > (derivatives.callWritingChange ?: 0L) && chainPcr >= 0.90)
            } else {
                chainPcr <= 0.95 ||
                    ((derivatives.callWritingChange ?: 0L) > (derivatives.putWritingChange ?: 0L) && chainPcr <= 1.10)
            }
            return chainPcr to aligned
        }

        // Fail closed when derivatives snapshot is absent: explicitPcr never bypasses LIVE freshness validation.
        val validExplicitPcr = explicitPcr?.takeIf { it.isFinite() && it > 0.0 } ?: return null to false
        if (explicitDataStatus == null || explicitTimestampEpochMs == null) {
            return null to false
        }
        if (!MarketSessionEngine.validateIntradayData(
                dataStatus = explicitDataStatus,
                dataTimestampEpochMs = explicitTimestampEpochMs,
                nowEpochMs = nowEpochMs
            ).isValid
        ) {
            return null to false
        }
        val aligned = explicitOiAligned ?: if (isCeDirection) {
            validExplicitPcr >= 1.05
        } else {
            validExplicitPcr <= 0.95
        }
        return validExplicitPcr to aligned
    }

    private fun normalizeIndexTokenForDeriv(raw: String): String {
        return when (raw.trim().uppercase(Locale.US).replace(" ", "").replace("_", "")) {
            "NIFTY50", "NIFTY", "^NSEI", "NSEINDEX|NIFTY50" -> "NIFTY50"
            "BANKNIFTY", "NIFTYBANK", "^NSEBANK", "NSEINDEX|NIFTYBANK" -> "BANKNIFTY"
            "SENSEX", "BSESENSEX", "SENSEX30", "^BSESN", "BSEINDEX|SENSEX" -> "SENSEX"
            "FINNIFTY", "NIFTYFINSERVICE", "^CNXFIN" -> "FINNIFTY"
            "MIDCPNIFTY", "NIFTYMIDSELECT", "^NSEMDCP50" -> "MIDCPNIFTY"
            else -> raw.trim().uppercase(Locale.US)
        }
    }

    private fun resolveHonestNonLiveStatus(
        safeCmpStatus: DataStatus,
        safe15mStatus: DataStatus,
        safe3mStatus: DataStatus,
        isSessionOpen: Boolean,
        isStaleAge: Boolean,
        isFromCache: Boolean
    ): DataStatus {
        val statuses = listOf(safeCmpStatus, safe15mStatus, safe3mStatus)
        return when {
            DataStatus.UNAVAILABLE in statuses -> DataStatus.UNAVAILABLE
            DataStatus.HISTORICAL in statuses -> DataStatus.HISTORICAL
            DataStatus.DEMO in statuses -> DataStatus.DEMO
            DataStatus.EOD in statuses || !isSessionOpen -> DataStatus.EOD
            DataStatus.STALE in statuses || isStaleAge -> DataStatus.STALE
            DataStatus.DELAYED in statuses -> DataStatus.DELAYED
            DataStatus.REST_SNAPSHOT in statuses -> DataStatus.REST_SNAPSHOT
            isFromCache -> DataStatus.STALE
            else -> DataStatus.DELAYED
        }
    }

    private fun buildBlockedResult(
        cmp: Double,
        change: Double,
        changePercent: Double,
        action: NiftySignalAction,
        tier: NiftySignalTier,
        dataStatus: DataStatus,
        entryStatus3m: String,
        invalidationReasons: List<String>,
        dataSource: String,
        lastUpdatedEpochMs: Long,
        isVolumeAvailable: Boolean,
        candleOriginLabel: String?
    ): NiftySignalResult {
        val breakdown = NiftyIndicatorBreakdown(
            trend15mScore = 0,
            emaAlignmentScore = 0,
            vwapScore = 0,
            rsiScore = 0,
            macdScore = 0,
            supertrendScore = 0,
            volumeScore = 0,
            marketStructureScore = 0,
            totalScore = 0,
            isConfirmedCandleClose = false,
            isVolumeAvailable = isVolumeAvailable
        )
        val tradeQuality = TradeQualityScoreEngine.calculateTradeQualityScore(
            isCeDirection = true,
            primaryTrend15m = TimeframeTrend.SIDEWAYS,
            isEmaAligned = false,
            isVwapAligned = false,
            pcr = null,
            isOiBullishOrBearish = false,
            isVolumeAvailable = isVolumeAvailable,
            isVolumeAboveAvg = false,
            isAtSupportOrResistance = false,
            isConfirmedClose = false,
            isDataFresh = false,
            dataStatus = dataStatus,
            isEquity = false
        )
        val safeTsSec = lastUpdatedEpochMs.coerceAtLeast(0L) / 1000L
        return NiftySignalResult(
            cmp = if (cmp.isFinite() && cmp > 0.0) cmp else 0.0,
            change = if (change.isFinite()) change else 0.0,
            changePercent = if (changePercent.isFinite()) changePercent else 0.0,
            primaryTrend15m = TimeframeTrend.SIDEWAYS,
            entryStatus3m = entryStatus3m,
            action = action,
            tier = tier,
            signalStrengthScore = 0,
            entryPrice = null,
            stopLoss = null,
            target1 = null,
            target2 = null,
            riskRewardRatio = null,
            trailingStop = null,
            indicatorBreakdown = breakdown,
            confirmations = emptyList(),
            invalidationReasons = invalidationReasons,
            dataSource = dataSource,
            lastUpdatedEpochMs = lastUpdatedEpochMs,
            dataStatus = dataStatus,
            isLiveFreshData = false,
            setupSignature = "${action.name}-$safeTsSec",
            isDuplicateSetup = false,
            exitAlertReason = null,
            bars15mTimestampSec = null,
            bars3mTimestampSec = null,
            candleOriginLabel = candleOriginLabel,
            tradeQualityScore = tradeQuality
        )
    }

    private fun minNonLiveStatus(
        cmpStatus: DataStatus,
        s15m: DataStatus,
        s3m: DataStatus
    ): DataStatus {
        val list = listOf(cmpStatus, s15m, s3m)
        return list.firstOrNull { it != DataStatus.LIVE } ?: DataStatus.DELAYED
    }

    private fun isValidOhlcvBar(bar: OhlcvBar, nowSec: Long): Boolean {
        return bar.timestampSec > 0L &&
            bar.timestampSec <= nowSec &&
            bar.open > 0.0 && bar.open.isFinite() &&
            bar.high > 0.0 && bar.high.isFinite() &&
            bar.low > 0.0 && bar.low.isFinite() &&
            bar.close > 0.0 && bar.close.isFinite() &&
            bar.high >= maxOf(bar.open, bar.close) &&
            bar.low <= minOf(bar.open, bar.close) &&
            bar.high >= bar.low &&
            bar.volume >= 0L
    }

    private fun isStrictlyIncreasingTimestamps(bars: List<OhlcvBar>): Boolean {
        for (i in 1 until bars.size) {
            if (bars[i].timestampSec <= bars[i - 1].timestampSec) return false
        }
        return true
    }

    private fun hasAbnormalGap(bars: List<OhlcvBar>, intervalSec: Long): Boolean {
        if (bars.size < 2) return false
        val maxAllowedGap = intervalSec * 5L
        for (i in 1 until bars.size) {
            val delta = bars[i].timestampSec - bars[i - 1].timestampSec
            if (delta <= 0L) return true
            if (delta > maxAllowedGap && delta < 18L * 3600L) {
                return true
            }
        }
        return false
    }
}
