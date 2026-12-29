package com.example.domain.engine

import com.example.domain.config.ClockSkew
import com.example.data.remote.upstox.AggregatedTimeframeSnapshot
import com.example.data.remote.upstox.CandleOrigin
import com.example.data.remote.upstox.CandleSeriesStatus
import com.example.data.remote.upstox.UpstoxConnectionState
import com.example.data.remote.upstox.UpstoxInstrumentMapping
import com.example.domain.config.OptionTradingCostConfig
import com.example.domain.model.DataStatus
import com.example.domain.model.DerivativesChainSnapshot
import com.example.domain.model.NiftyIndicatorBreakdown
import com.example.domain.model.NiftySignalAction
import com.example.domain.model.NiftySignalResult
import com.example.domain.model.NiftySignalTier
import com.example.domain.model.OptionContractCandidate
import com.example.domain.model.TimeframeTrend
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.max
import kotlin.math.round

/**
 * Strict index-to-option-contract specification isolating NIFTY 50 (NSE_FO)
 * and SENSEX (BSE_FO) so keys can never be cross-mapped.
 */
data class IndexOptionEngineSpec(
    val indexName: String,
    val spotAppSymbol: String,
    val spotInstrumentKey: String,
    val expectedOptionExchangePrefix: String,
    val expectedContractToken: String,
    val forbiddenContractTokens: Set<String>,
    val isBse: Boolean
)

/**
 * Advanced Multi-Timeframe NIFTY 50 CE/PE Intraday Option-Buying Signal Engine.
 *
 * Pure staged pipeline (Item 7 refactor):
 * 1. Freshness & Session Validation Stage
 * 2. 15-Minute Primary Trend Stage (closed bars only)
 * 3. 3-Minute Entry Momentum Stage (closed bars only)
 * 4. Weighted Scoring Stage (0–100)
 * 5. Fail-Closed Option Contract Validation & Live Premium Gate Stage
 * 6. Ask-Based Premium Trade Plan & Post-Cost Net R/R Stage
 * 7. Active Position HOLD/EXIT State Machine Stage
 *
 * Strict safety rules:
 * - No BUY_CE / BUY_PE without a verified, LIVE, timestamped option premium from WebSocket.
 * - REST option-chain snapshots can never support a new BUY (only HOLD/EXIT monitoring).
 * - Entry price is Ask (not LTP), rounded to contract tick size.
 * - Index points are never mixed with option premium levels.
 * - Read-only advisory only. Never places automated broker orders.
 */
object NiftyOptionSignalEngine {

    val NIFTY_SPEC = IndexOptionEngineSpec(
        indexName = "NIFTY 50",
        spotAppSymbol = UpstoxInstrumentMapping.APP_SYMBOL_NIFTY_50,
        spotInstrumentKey = UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_50,
        expectedOptionExchangePrefix = "NSE_FO|",
        expectedContractToken = "NIFTY",
        forbiddenContractTokens = setOf("BANKNIFTY", "FINNIFTY", "MIDCPNIFTY", "SENSEX", "BANKEX"),
        isBse = false
    )

    private const val BAR_15M_SECONDS = 900L
    private const val BAR_3M_SECONDS = 180L
    private const val MIN_BARS_REQUIRED = 35
    private const val MAX_15M_CANDLE_LAG_MS = 30L * 60L * 1000L
    private const val MACD_EPSILON = 1e-6

    // Single-place constants delegated from OptionTradingCostConfig
    val OPTION_TICK_MAX_AGE_MS: Long get() = OptionTradingCostConfig.OPTION_TICK_MAX_AGE_MS
    val MAX_OPTION_SPREAD_PCT: Double get() = OptionTradingCostConfig.MAX_OPTION_SPREAD_PCT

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
        explicitCmpStatus: DataStatus? = null,
        selectedOptionCandidate: OptionContractCandidate? = null,
        optionCandidates: List<OptionContractCandidate> = emptyList()
    ): NiftySignalResult {
        return evaluateFromUpstoxCandlesForSpec(
            spec = NIFTY_SPEC,
            cmp = cmp,
            change = change,
            changePercent = changePercent,
            connectionState = connectionState,
            snapshot15m = snapshot15m,
            snapshot3m = snapshot3m,
            lastTickTimestampMs = lastTickTimestampMs,
            nowEpochMs = nowEpochMs,
            previousSignal = previousSignal,
            pcr = pcr,
            isOiBullishOrBearish = isOiBullishOrBearish,
            derivatives = derivatives,
            explicitCmpStatus = explicitCmpStatus,
            selectedOptionCandidate = selectedOptionCandidate,
            optionCandidates = optionCandidates
        )
    }

    internal fun evaluateFromUpstoxCandlesForSpec(
        spec: IndexOptionEngineSpec,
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
        explicitCmpStatus: DataStatus? = null,
        selectedOptionCandidate: OptionContractCandidate? = null,
        optionCandidates: List<OptionContractCandidate> = emptyList()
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

        return evaluateSignalForSpec(
            spec = spec,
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
            isVolumeAvailable = snapshot3m.isVolumeAvailable,
            candleOriginLabel = CandleOrigin.LOCALLY_AGGREGATED_UPSTOX_TICKS.labelEn,
            pcr = pcr,
            isOiBullishOrBearish = isOiBullishOrBearish,
            derivatives = derivatives,
            selectedOptionCandidate = selectedOptionCandidate,
            optionCandidates = optionCandidates
        )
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
        derivatives: DerivativesChainSnapshot? = null,
        selectedOptionCandidate: OptionContractCandidate? = null,
        optionCandidates: List<OptionContractCandidate> = emptyList()
    ): NiftySignalResult {
        return evaluateSignalForSpec(
            spec = NIFTY_SPEC,
            cmp = cmp,
            change = change,
            changePercent = changePercent,
            bars15m = bars15m,
            bars3m = bars3m,
            dataStatus = dataStatus,
            lastUpdatedEpochMs = lastUpdatedEpochMs,
            dataSource = dataSource,
            nowEpochMs = nowEpochMs,
            bars15mDataStatus = bars15mDataStatus,
            bars3mDataStatus = bars3mDataStatus,
            isFromCache = isFromCache,
            previousSignal = previousSignal,
            hasIncomplete15mCandles = hasIncomplete15mCandles,
            hasIncomplete3mCandles = hasIncomplete3mCandles,
            isVolumeAvailable = isVolumeAvailable,
            candleOriginLabel = candleOriginLabel,
            pcr = pcr,
            isOiBullishOrBearish = isOiBullishOrBearish,
            derivatives = derivatives,
            selectedOptionCandidate = selectedOptionCandidate,
            optionCandidates = optionCandidates
        )
    }

    internal fun evaluateSignalForSpec(
        spec: IndexOptionEngineSpec,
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
        derivatives: DerivativesChainSnapshot? = null,
        selectedOptionCandidate: OptionContractCandidate? = null,
        optionCandidates: List<OptionContractCandidate> = emptyList()
    ): NiftySignalResult {
        val confirmations = mutableListOf<String>()
        val invalidationReasons = mutableListOf<String>()

        // Stage 0 & 1: CMP, timestamp, session, freshness, and candle completeness
        val freshness = evaluateFreshnessStage(
            spec = spec,
            cmp = cmp,
            change = change,
            changePercent = changePercent,
            bars15m = bars15m,
            bars3m = bars3m,
            dataStatus = dataStatus,
            bars15mDataStatus = bars15mDataStatus,
            bars3mDataStatus = bars3mDataStatus,
            lastUpdatedEpochMs = lastUpdatedEpochMs,
            nowEpochMs = nowEpochMs,
            dataSource = dataSource,
            isFromCache = isFromCache,
            hasIncomplete15mCandles = hasIncomplete15mCandles,
            hasIncomplete3mCandles = hasIncomplete3mCandles,
            isVolumeAvailable = isVolumeAvailable,
            candleOriginLabel = candleOriginLabel
        )
        if (freshness.blockedResult != null) {
            return freshness.blockedResult
        }
        invalidationReasons += freshness.invalidationReasons

        // Stage 2: 15-minute primary trend (closed bars only)
        val trend15m = evaluatePrimaryTrend15mStage(
            cmp = cmp,
            confirmedBars15m = freshness.confirmedBars15m,
            hasSufficient15m = freshness.hasSufficient15m,
            isVolumeAvailable = isVolumeAvailable
        )
        confirmations += trend15m.confirmations
        invalidationReasons += trend15m.invalidationReasons

        // Stage 3: 3-minute entry/exit momentum (closed bars only)
        val evalBars3m = if (freshness.confirmedBars3m.isNotEmpty()) freshness.confirmedBars3m else bars3m
        val entry3m = evaluateEntry3mStage(
            cmp = cmp,
            evalBars3m = evalBars3m,
            primaryTrend15m = trend15m.primaryTrend15m,
            isVolumeAvailable = isVolumeAvailable,
            isConfirmedClose = freshness.isConfirmedClose
        )
        confirmations += entry3m.confirmations
        invalidationReasons += entry3m.invalidationReasons

        // Stage 4: Weighted signal strength scoring (0–100)
        val scoring = computeSignalScoreStage(
            cmp = cmp,
            evalBars3m = evalBars3m,
            trend15m = trend15m,
            entry3m = entry3m,
            isVolumeAvailable = isVolumeAvailable
        )

        val candidateAction = resolveCandidateAction(
            freshness = freshness,
            entry3m = entry3m,
            totalScore = scoring.totalScore
        )
        val baseEntryStatus = buildBaseEntryStatus(
            action = candidateAction,
            freshness = freshness,
            trend15m = trend15m,
            entry3m = entry3m,
            scoring = scoring,
            isVolumeAvailable = isVolumeAvailable
        )

        // Stage 5, 6 & 7: Option contract selection/validation, ask-based trade plan + costs, HOLD/EXIT machine
        val tradeResult = evaluateContractAndStateMachineStage(
            spec = spec,
            cmp = cmp,
            evalBars3m = evalBars3m,
            baseAction = candidateAction,
            baseEntryStatus = baseEntryStatus,
            scoring = scoring,
            freshness = freshness,
            trend15m = trend15m,
            entry3m = entry3m,
            selectedOptionCandidate = selectedOptionCandidate,
            optionCandidates = optionCandidates,
            previousSignal = previousSignal,
            nowEpochMs = nowEpochMs
        )
        invalidationReasons += tradeResult.invalidationReasons

        val breakdown = NiftyIndicatorBreakdown(
            trend15mScore = scoring.trend15mScore,
            emaAlignmentScore = scoring.emaAlignmentScore,
            vwapScore = scoring.vwapScore,
            rsiScore = scoring.rsiScore,
            macdScore = scoring.macdScore,
            supertrendScore = scoring.supertrendScore,
            volumeScore = scoring.volumeScore,
            marketStructureScore = scoring.marketStructureScore,
            totalScore = scoring.totalScore,
            ema9_15m = trend15m.ema9,
            ema21_15m = trend15m.ema21,
            ema50_15m = trend15m.ema50,
            ema200_15m = trend15m.ema200,
            vwap15m = trend15m.vwap,
            macdLine15m = trend15m.macd?.macd,
            macdSignal15m = trend15m.macd?.signal,
            macdHistogram15m = trend15m.macd?.histogram,
            ema9_3m = entry3m.ema9,
            ema21_3m = entry3m.ema21,
            rsi14_3m = entry3m.rsi14,
            macdLine3m = entry3m.macd?.macd,
            macdSignal3m = entry3m.macd?.signal,
            macdHistogram3m = entry3m.macd?.histogram,
            vwap3m = entry3m.vwap,
            supertrendLevel3m = entry3m.stLevel,
            isSupertrendBullish3m = entry3m.isStBullish,
            volume3m = if (isVolumeAvailable) entry3m.lastVol else null,
            avgVolume20_3m = if (isVolumeAvailable && entry3m.avgVol20 > 0.0) entry3m.avgVol20 else null,
            isConfirmedCandleClose = freshness.isConfirmedClose,
            isVolumeAvailable = isVolumeAvailable
        )

        val indexDataStatus = if (freshness.isLiveFreshData) {
            DataStatus.LIVE
        } else {
            minNonLiveStatus(dataStatus, bars15mDataStatus, bars3mDataStatus)
        }
        val combinedDataStatus = resolveSignalDataStatus(
            indexStatus = indexDataStatus,
            optionStatus = tradeResult.effectiveOptionStatusForBadge
        )

        val (effectivePcr, effectiveOiAligned) = resolveOiPcrInputs(
            explicitPcr = pcr,
            explicitOiAligned = isOiBullishOrBearish,
            derivatives = derivatives,
            isCeDirection = scoring.targetDirectionIsCe,
            nowEpochMs = nowEpochMs,
            expectedIndexName = spec.indexName
        )
        val tradeQuality = TradeQualityScoreEngine.calculateTradeQualityScore(
            isCeDirection = scoring.targetDirectionIsCe,
            primaryTrend15m = trend15m.primaryTrend15m,
            isEmaAligned = if (scoring.targetDirectionIsCe) entry3m.isCeEma else entry3m.isPeEma,
            isVwapAligned = if (scoring.targetDirectionIsCe) entry3m.isCeVwap else entry3m.isPeVwap,
            pcr = effectivePcr,
            isOiBullishOrBearish = effectiveOiAligned,
            isVolumeAvailable = isVolumeAvailable,
            isVolumeAboveAvg = entry3m.isVolAboveAvg,
            isAtSupportOrResistance = scoring.marketStructureScore >= 5,
            isConfirmedClose = freshness.isConfirmedClose,
            isDataFresh = combinedDataStatus == DataStatus.LIVE,
            dataStatus = combinedDataStatus,
            isEquity = false
        )

        return NiftySignalResult(
            cmp = cmp,
            change = change,
            changePercent = changePercent,
            primaryTrend15m = trend15m.primaryTrend15m,
            entryStatus3m = tradeResult.effectiveEntryStatus,
            action = tradeResult.effectiveAction,
            tier = tradeResult.effectiveTier,
            signalStrengthScore = scoring.totalScore,
            entryPrice = tradeResult.entryPrice,
            stopLoss = tradeResult.stopLoss,
            target1 = tradeResult.target1,
            target2 = tradeResult.target2,
            riskRewardRatio = tradeResult.riskRewardRatio,
            trailingStop = tradeResult.trailingStop,
            indicatorBreakdown = breakdown,
            confirmations = confirmations,
            invalidationReasons = invalidationReasons.distinct(),
            dataSource = dataSource,
            lastUpdatedEpochMs = lastUpdatedEpochMs,
            dataStatus = combinedDataStatus,
            isLiveFreshData = freshness.isLiveFreshData && combinedDataStatus == DataStatus.LIVE,
            setupSignature = tradeResult.setupSignature,
            isDuplicateSetup = tradeResult.isDuplicateSetup,
            exitAlertReason = tradeResult.exitAlertReason,
            bars15mTimestampSec = freshness.last15mBar?.timestampSec,
            bars3mTimestampSec = freshness.lastConfirmed3mBar?.timestampSec,
            candleOriginLabel = candleOriginLabel,
            tradeQualityScore = tradeQuality,
            selectedOptionKey = tradeResult.activeOption?.instrumentKey,
            selectedOptionSymbol = tradeResult.activeOption?.tradingLabel,
            selectedOptionStrike = tradeResult.activeOption?.strikePrice,
            selectedOptionExpiry = tradeResult.activeOption?.expiryDate,
            selectedOptionSide = tradeResult.activeOption?.side,
            selectedOptionLtp = tradeResult.activeOption?.ltp,
            selectedOptionSpreadPct = tradeResult.computedSpreadPct ?: tradeResult.activeOption?.spreadPct,
            spotInvalidationLevel = tradeResult.spotInvalidationLevel,
            isPremiumBasedLevels = tradeResult.isPremiumBased
        )
    }

    // -------------------------------------------------------------------------
    // Stage 1: Freshness & Session Validation
    // -------------------------------------------------------------------------
    private data class FreshnessStageResult(
        val blockedResult: NiftySignalResult? = null,
        val confirmedBars15m: List<OhlcvBar> = emptyList(),
        val confirmedBars3m: List<OhlcvBar> = emptyList(),
        val last15mBar: OhlcvBar? = null,
        val lastConfirmed3mBar: OhlcvBar? = null,
        val hasSufficient15m: Boolean = false,
        val hasSufficient3m: Boolean = false,
        val hasIncomplete15mCandles: Boolean = false,
        val hasIncomplete3mCandles: Boolean = false,
        val isConfirmedClose: Boolean = false,
        val isLiveFreshData: Boolean = false,
        val invalidationReasons: List<String> = emptyList()
    )

    private fun evaluateFreshnessStage(
        spec: IndexOptionEngineSpec,
        cmp: Double,
        change: Double,
        changePercent: Double,
        bars15m: List<OhlcvBar>,
        bars3m: List<OhlcvBar>,
        dataStatus: DataStatus,
        bars15mDataStatus: DataStatus,
        bars3mDataStatus: DataStatus,
        lastUpdatedEpochMs: Long,
        nowEpochMs: Long,
        dataSource: String,
        isFromCache: Boolean,
        hasIncomplete15mCandles: Boolean,
        hasIncomplete3mCandles: Boolean,
        isVolumeAvailable: Boolean,
        candleOriginLabel: String?
    ): FreshnessStageResult {
        if (!cmp.isFinite() || cmp <= 0.0) {
            return FreshnessStageResult(
                blockedResult = buildBlockedResult(
                    cmp = 0.0,
                    change = 0.0,
                    changePercent = 0.0,
                    action = NiftySignalAction.NO_TRADE,
                    tier = NiftySignalTier.NO_TRADE,
                    dataStatus = DataStatus.UNAVAILABLE,
                    entryStatus3m = "${spec.indexName} spot price unavailable",
                    invalidationReasons = listOf("Invalid or unavailable ${spec.indexName} spot CMP ($cmp) — live signals blocked."),
                    dataSource = dataSource,
                    lastUpdatedEpochMs = lastUpdatedEpochMs,
                    isVolumeAvailable = isVolumeAvailable,
                    candleOriginLabel = candleOriginLabel
                )
            )
        }

        val isMissingClockOrTickTs = nowEpochMs <= 0L || lastUpdatedEpochMs <= 0L
        val isFutureTickTs = !isMissingClockOrTickTs && lastUpdatedEpochMs > nowEpochMs + ClockSkew.MAX_FUTURE_SKEW_MS
        if (isMissingClockOrTickTs || isFutureTickTs) {
            val reason = if (isFutureTickTs) {
                "Future LIVE feed timestamp ($lastUpdatedEpochMs > $nowEpochMs) rejected — signals blocked."
            } else {
                "Invalid or missing LIVE feed timestamp — signals blocked."
            }
            return FreshnessStageResult(
                blockedResult = buildBlockedResult(
                    cmp = cmp,
                    change = change,
                    changePercent = changePercent,
                    action = NiftySignalAction.NO_TRADE,
                    tier = NiftySignalTier.NO_TRADE,
                    dataStatus = DataStatus.UNAVAILABLE,
                    entryStatus3m = if (isFutureTickTs) {
                        "Future ${spec.indexName} timestamp rejected"
                    } else {
                        "Invalid or missing ${spec.indexName} timestamp"
                    },
                    invalidationReasons = listOf(reason),
                    dataSource = dataSource,
                    lastUpdatedEpochMs = lastUpdatedEpochMs,
                    isVolumeAvailable = isVolumeAvailable,
                    candleOriginLabel = candleOriginLabel
                )
            )
        }

        val reasons = mutableListOf<String>()
        val sessionStatus = MarketSessionEngine.evaluateSession(nowEpochMs)
        val safeCmpStatus = MarketSessionEngine.sanitizeStatusForSymbol(spec.spotAppSymbol, dataStatus, nowEpochMs)
        val safe15mStatus = MarketSessionEngine.sanitizeStatusForSymbol(spec.spotAppSymbol, bars15mDataStatus, nowEpochMs)
        val safe3mStatus = MarketSessionEngine.sanitizeStatusForSymbol(spec.spotAppSymbol, bars3mDataStatus, nowEpochMs)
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
                reasons += "CMP feed status is UNAVAILABLE — Live signals strictly blocked for capital protection."
            }
            if (safe15mStatus == DataStatus.UNAVAILABLE || safe3mStatus == DataStatus.UNAVAILABLE) {
                reasons += "Multi-timeframe candle feed status (15m: $safe15mStatus, 3m: $safe3mStatus) is UNAVAILABLE — Live signals blocked."
            }
            if (hasIncomplete15mCandles) reasons += "Incomplete or gapped 15m tick candles detected — Live signals blocked."
            if (hasIncomplete3mCandles) reasons += "Incomplete or gapped 3m tick candles detected — Confirmed close entry blocked."
            return FreshnessStageResult(
                blockedResult = buildBlockedResult(
                    cmp = cmp,
                    change = change,
                    changePercent = changePercent,
                    action = NiftySignalAction.NO_TRADE,
                    tier = NiftySignalTier.NO_TRADE,
                    dataStatus = DataStatus.UNAVAILABLE,
                    entryStatus3m = "${spec.indexName} feed unavailable",
                    invalidationReasons = reasons.distinct(),
                    dataSource = dataSource,
                    lastUpdatedEpochMs = lastUpdatedEpochMs,
                    isVolumeAvailable = isVolumeAvailable,
                    candleOriginLabel = candleOriginLabel
                )
            )
        }

        val dataAgeMs = (nowEpochMs - lastUpdatedEpochMs).coerceAtLeast(0L)
        val isStaleAge = dataAgeMs > MarketSessionEngine.SIGNAL_MAX_STALENESS_MS
        val isCmpLive = safeCmpStatus == DataStatus.LIVE
        val is15mLive = safe15mStatus == DataStatus.LIVE
        val is3mLive = safe3mStatus == DataStatus.LIVE
        val isSessionOpen = sessionStatus.isIndianExchangeOpen

        if (!isSessionOpen || !isCmpLive || !is15mLive || !is3mLive || isFromCache || isStaleAge || !cmpValidation.isValid) {
            if (!isSessionOpen) reasons += "Market session closed (${sessionStatus.phase.name}) — live intraday signals blocked."
            if (!isCmpLive) reasons += "CMP feed status is $safeCmpStatus — Live signals strictly blocked for capital protection."
            if (!is15mLive || !is3mLive) reasons += "Multi-timeframe candle feed status (15m: $safe15mStatus, 3m: $safe3mStatus) is not LIVE — Live signals blocked."
            if (isFromCache) reasons += "Cached candle snapshot detected — Live signals require fresh non-cached data."
            if (isStaleAge) reasons += "Feed age is ${dataAgeMs / 1000}s (>15m lag) — Live tick stream required."
            if (hasIncomplete15mCandles) reasons += "Incomplete or gapped 15m tick candles detected — Live signals blocked."
            if (hasIncomplete3mCandles) reasons += "Incomplete or gapped 3m tick candles detected — Confirmed close entry blocked."
            val honestStatus = resolveHonestNonLiveStatus(
                safeCmpStatus = safeCmpStatus,
                safe15mStatus = safe15mStatus,
                safe3mStatus = safe3mStatus,
                isSessionOpen = isSessionOpen,
                isStaleAge = isStaleAge,
                isFromCache = isFromCache
            )
            return FreshnessStageResult(
                blockedResult = buildBlockedResult(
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
                    invalidationReasons = reasons.distinct(),
                    dataSource = dataSource,
                    lastUpdatedEpochMs = lastUpdatedEpochMs,
                    isVolumeAvailable = isVolumeAvailable,
                    candleOriginLabel = candleOriginLabel
                )
            )
        }

        if (hasIncomplete15mCandles) reasons += "Incomplete or gapped 15m tick candles detected — Live signals blocked."
        if (hasIncomplete3mCandles) reasons += "Incomplete or gapped 3m tick candles detected — Confirmed close entry blocked."

        val nowSec = nowEpochMs / 1000L
        val valid15m = bars15m.filter { isValidOhlcvBar(it, nowSec) }
        val valid3m = bars3m.filter { isValidOhlcvBar(it, nowSec) }

        val are15mValid = valid15m.size == bars15m.size && isStrictlyIncreasingTimestamps(valid15m) && !hasAbnormalGap(valid15m, BAR_15M_SECONDS)
        val are3mValid = valid3m.size == bars3m.size && isStrictlyIncreasingTimestamps(valid3m) && !hasAbnormalGap(valid3m, BAR_3M_SECONDS)

        if (bars15m.isNotEmpty() && !are15mValid) reasons += "Invalid, gapped, or out-of-order 15m candle data detected."
        if (bars3m.isNotEmpty() && !are3mValid) reasons += "Invalid, gapped, or out-of-order 3m candle data detected."

        val confirmedBars15m = valid15m.filter { (it.timestampSec + BAR_15M_SECONDS) <= nowSec }
        val confirmedBars3m = valid3m.filter { (it.timestampSec + BAR_3M_SECONDS) <= nowSec }
        val lastConfirmed3mBar = confirmedBars3m.lastOrNull()
        val last15mBar = confirmedBars15m.lastOrNull()

        val hasSufficient15m = confirmedBars15m.size >= MIN_BARS_REQUIRED && are15mValid
        val hasSufficient3m = confirmedBars3m.size >= MIN_BARS_REQUIRED && are3mValid
        if (!hasSufficient15m || !hasSufficient3m) {
            reasons += "Insufficient valid closed candle series (15m: ${confirmedBars15m.size}, closed 3m: ${confirmedBars3m.size}, min $MIN_BARS_REQUIRED needed)."
        }

        val last3mCloseMs = lastConfirmed3mBar?.let { (it.timestampSec + BAR_3M_SECONDS) * 1000L } ?: 0L
        val last15mOpenMs = last15mBar?.let { it.timestampSec * 1000L } ?: 0L
        val is3mBarFuture = lastConfirmed3mBar != null && lastConfirmed3mBar.timestampSec * 1000L > nowEpochMs + 60_000L
        val is15mBarFuture = last15mBar != null && last15mOpenMs > nowEpochMs + 60_000L

        val is3mBarFresh = lastConfirmed3mBar != null && !is3mBarFuture &&
            (nowEpochMs - last3mCloseMs).coerceAtLeast(0L) <= MarketSessionEngine.SIGNAL_MAX_STALENESS_MS
        val is15mBarFresh = last15mBar != null && !is15mBarFuture &&
            (nowEpochMs - last15mOpenMs).coerceAtLeast(0L) <= MAX_15M_CANDLE_LAG_MS

        if (lastConfirmed3mBar != null && (!is3mBarFresh || is3mBarFuture)) {
            reasons += "3m candle stream is stale or desynchronized with current clock."
        }
        if (last15mBar != null && (!is15mBarFresh || is15mBarFuture)) {
            reasons += "15m candle stream is stale or desynchronized with current clock."
        }

        val isConfirmedClose = hasSufficient3m && lastConfirmed3mBar != null && !is3mBarFuture &&
            nowSec >= (lastConfirmed3mBar.timestampSec + BAR_3M_SECONDS) && !hasIncomplete3mCandles
        val isLiveFreshData = !hasIncomplete15mCandles && !hasIncomplete3mCandles &&
            is3mBarFresh && is15mBarFresh && are15mValid && are3mValid

        return FreshnessStageResult(
            confirmedBars15m = confirmedBars15m,
            confirmedBars3m = confirmedBars3m,
            last15mBar = last15mBar,
            lastConfirmed3mBar = lastConfirmed3mBar,
            hasSufficient15m = hasSufficient15m,
            hasSufficient3m = hasSufficient3m,
            hasIncomplete15mCandles = hasIncomplete15mCandles,
            hasIncomplete3mCandles = hasIncomplete3mCandles,
            isConfirmedClose = isConfirmedClose,
            isLiveFreshData = isLiveFreshData,
            invalidationReasons = reasons
        )
    }

    // -------------------------------------------------------------------------
    // Stage 2: 15-Minute Primary Trend
    // -------------------------------------------------------------------------
    private data class Trend15mStageResult(
        val primaryTrend15m: TimeframeTrend,
        val ema9: Double?,
        val ema21: Double?,
        val ema50: Double?,
        val ema200: Double?,
        val vwap: Double,
        val macd: TechnicalIndicatorEngine.MacdResult?,
        val isEmaBullish: Boolean,
        val isEmaBearish: Boolean,
        val isPriceAboveVwap: Boolean,
        val isPriceBelowVwap: Boolean,
        val confirmations: List<String>,
        val invalidationReasons: List<String>
    )

    private fun evaluatePrimaryTrend15mStage(
        cmp: Double,
        confirmedBars15m: List<OhlcvBar>,
        hasSufficient15m: Boolean,
        isVolumeAvailable: Boolean
    ): Trend15mStageResult {
        val confirmations = mutableListOf<String>()
        val reasons = mutableListOf<String>()
        val closes15 = confirmedBars15m.map { it.close }
        val ema9 = TechnicalIndicatorEngine.calculateEma(closes15, 9)
        val ema21 = TechnicalIndicatorEngine.calculateEma(closes15, 21)
        val ema50 = TechnicalIndicatorEngine.calculateEma(closes15, 50)
        val ema200 = TechnicalIndicatorEngine.calculateEma(closes15, 200)
        val realVwap = TechnicalIndicatorEngine.calculateVwap(confirmedBars15m)
        val vwap = realVwap
            ?: if (!isVolumeAvailable && confirmedBars15m.isNotEmpty()) {
                confirmedBars15m.map { (it.high + it.low + it.close) / 3.0 }.average()
            } else {
                closes15.lastOrNull() ?: cmp
            }
        val macd = TechnicalIndicatorEngine.calculateMacd(closes15)
        val macdSeries = TechnicalIndicatorEngine.calculateMacdSeries(closes15)
        val prevHist = macdSeries.histogram.dropLast(1).lastOrNull()?.takeIf { !it.isNaN() }
        val currHist = macdSeries.histogram.lastOrNull()?.takeIf { !it.isNaN() }
        val bullCross = prevHist != null && currHist != null && prevHist <= 0.0 && currHist > 0.0
        val bearCross = prevHist != null && currHist != null && prevHist >= 0.0 && currHist < 0.0

        val isEmaBullish = ema9 != null && ema21 != null && ema9 > ema21
        val isEmaBearish = ema9 != null && ema21 != null && ema9 < ema21
        val isPriceAboveVwap = cmp > vwap
        val isPriceBelowVwap = cmp < vwap

        val isEma50_200Bullish = when {
            ema50 != null && ema200 != null -> cmp > ema50 && (ema50 > ema200 || cmp > ema200)
            ema50 != null -> cmp > ema50
            else -> true
        }
        val isEma50_200Bearish = when {
            ema50 != null && ema200 != null -> cmp < ema50 && (ema50 < ema200 || cmp < ema200)
            ema50 != null -> cmp < ema50
            else -> true
        }

        val isMacdBullish = bullCross || (
            macd != null && (
                macd.histogram > MACD_EPSILON ||
                    macd.macd > macd.signal + MACD_EPSILON ||
                    (macd.macd > 0.0 && macd.histogram >= -MACD_EPSILON)
                )
            )
        val isMacdBearish = bearCross || (
            macd != null && (
                macd.histogram < -MACD_EPSILON ||
                    macd.macd < macd.signal - MACD_EPSILON ||
                    (macd.macd < 0.0 && macd.histogram <= MACD_EPSILON)
                )
            )

        val primaryTrend = when {
            hasSufficient15m && isEmaBullish && isPriceAboveVwap && isEma50_200Bullish && isMacdBullish -> TimeframeTrend.BULLISH
            hasSufficient15m && isEmaBearish && isPriceBelowVwap && isEma50_200Bearish && isMacdBearish -> TimeframeTrend.BEARISH
            else -> TimeframeTrend.SIDEWAYS
        }

        val vwapLabel = if (realVwap != null) "VWAP" else "Avg Typical Price (no vol)"
        val emaLongLabel = when {
            ema50 != null && ema200 != null -> "EMA 50/200"
            ema50 != null -> "EMA 50 (EMA200 pending)"
            else -> "EMA 50/200 pending (${confirmedBars15m.size} bars)"
        }
        when (primaryTrend) {
            TimeframeTrend.BULLISH -> confirmations += "15m Primary Trend: BULLISH (EMA 9>21, Above $vwapLabel, $emaLongLabel, MACD+)"
            TimeframeTrend.BEARISH -> confirmations += "15m Primary Trend: BEARISH (EMA 9<21, Below $vwapLabel, $emaLongLabel, MACD-)"
            TimeframeTrend.SIDEWAYS -> reasons += "15m Primary Trend is SIDEWAYS / Mixed — Trend alignment required before entry."
        }

        return Trend15mStageResult(
            primaryTrend15m = primaryTrend,
            ema9 = ema9,
            ema21 = ema21,
            ema50 = ema50,
            ema200 = ema200,
            vwap = vwap,
            macd = macd,
            isEmaBullish = isEmaBullish,
            isEmaBearish = isEmaBearish,
            isPriceAboveVwap = isPriceAboveVwap,
            isPriceBelowVwap = isPriceBelowVwap,
            confirmations = confirmations,
            invalidationReasons = reasons
        )
    }

    // -------------------------------------------------------------------------
    // Stage 3: 3-Minute Entry Momentum
    // -------------------------------------------------------------------------
    private data class Entry3mStageResult(
        val ema9: Double?,
        val ema21: Double?,
        val rsi14: Double?,
        val macd: TechnicalIndicatorEngine.MacdResult?,
        val vwap: Double,
        val isStBullish: Boolean?,
        val stLevel: Double?,
        val lastVol: Long,
        val avgVol20: Double,
        val isVolAboveAvg: Boolean,
        val isCeEma: Boolean,
        val isPeEma: Boolean,
        val isCeRsi: Boolean,
        val isPeRsi: Boolean,
        val isCeMacd: Boolean,
        val isPeMacd: Boolean,
        val isCeVwap: Boolean,
        val isPeVwap: Boolean,
        val isCeSupertrend: Boolean,
        val isPeSupertrend: Boolean,
        val ceEntryConditionsMet: Boolean,
        val peEntryConditionsMet: Boolean,
        val isConflictingTrend: Boolean,
        val confirmations: List<String>,
        val invalidationReasons: List<String>
    )

    private fun evaluateEntry3mStage(
        cmp: Double,
        evalBars3m: List<OhlcvBar>,
        primaryTrend15m: TimeframeTrend,
        isVolumeAvailable: Boolean,
        isConfirmedClose: Boolean
    ): Entry3mStageResult {
        val confirmations = mutableListOf<String>()
        val reasons = mutableListOf<String>()
        val closes3m = evalBars3m.map { it.close }
        val ema9 = TechnicalIndicatorEngine.calculateEma(closes3m, 9)
        val ema21 = TechnicalIndicatorEngine.calculateEma(closes3m, 21)
        val rsi14 = TechnicalIndicatorEngine.calculateRsi(closes3m, 14)
        val macd = TechnicalIndicatorEngine.calculateMacd(closes3m)
        val macdSeries = TechnicalIndicatorEngine.calculateMacdSeries(closes3m)
        val prevHist = macdSeries.histogram.dropLast(1).lastOrNull()?.takeIf { !it.isNaN() }
        val currHist = macdSeries.histogram.lastOrNull()?.takeIf { !it.isNaN() }
        val bullCross = prevHist != null && currHist != null && prevHist <= 0.0 && currHist > 0.0
        val bearCross = prevHist != null && currHist != null && prevHist >= 0.0 && currHist < 0.0

        val realVwap = TechnicalIndicatorEngine.calculateVwap(evalBars3m)
        val vwap = realVwap
            ?: if (!isVolumeAvailable && evalBars3m.isNotEmpty()) {
                evalBars3m.map { (it.high + it.low + it.close) / 3.0 }.average()
            } else {
                closes3m.lastOrNull() ?: cmp
            }
        val st = TechnicalIndicatorEngine.calculateSupertrend(evalBars3m, 10, 3.0)
        val isStBullish = st.isBullish.lastOrNull()
        val stLevel = st.values.lastOrNull()?.takeIf { !it.isNaN() }

        val lastVol = evalBars3m.lastOrNull()?.volume ?: 0L
        val histVols = evalBars3m.dropLast(1).map { it.volume }.filter { it > 0L }
        val avgVol20 = if (histVols.size >= 5) histVols.takeLast(20).average() else 0.0
        val isVolAboveAvg = isVolumeAvailable && lastVol > 0L && avgVol20 > 0.0 && lastVol > avgVol20
        val isVolGateSatisfied = if (isVolumeAvailable) isVolAboveAvg else true

        if (isVolumeAvailable && lastVol <= 0L && evalBars3m.isNotEmpty()) {
            reasons += "3m Volume unavailable (0) — Volume above 20-period average is mandatory."
        } else if (!isVolumeAvailable) {
            confirmations += "Volume: Unavailable (Spot Index Tick Feed — not fabricated)"
        }

        val isCeEma = ema9 != null && ema21 != null && ema9 > ema21
        val isCeRsi = rsi14 != null && rsi14 > 55.0
        val isCeMacd = bullCross || (
            macd != null && (
                macd.histogram > MACD_EPSILON ||
                    macd.macd > macd.signal + MACD_EPSILON ||
                    (macd.macd > 0.0 && macd.histogram >= -MACD_EPSILON)
                )
            )
        val isCeVwap = cmp > vwap
        val isCeSupertrend = isStBullish == true && (stLevel == null || cmp >= stLevel)

        val isPeEma = ema9 != null && ema21 != null && ema9 < ema21
        val isPeRsi = rsi14 != null && rsi14 < 45.0
        val isPeMacd = bearCross || (
            macd != null && (
                macd.histogram < -MACD_EPSILON ||
                    macd.macd < macd.signal - MACD_EPSILON ||
                    (macd.macd < 0.0 && macd.histogram <= MACD_EPSILON)
                )
            )
        val isPeVwap = cmp < vwap
        val isPeSupertrend = isStBullish == false && (stLevel == null || cmp <= stLevel)

        val ceMet = primaryTrend15m == TimeframeTrend.BULLISH &&
            isCeEma && isCeRsi && isCeMacd && isCeVwap && isCeSupertrend &&
            isVolGateSatisfied && isConfirmedClose
        val peMet = primaryTrend15m == TimeframeTrend.BEARISH &&
            isPeEma && isPeRsi && isPeMacd && isPeVwap && isPeSupertrend &&
            isVolGateSatisfied && isConfirmedClose

        if (isCeEma) confirmations += "3m EMA 9 > EMA 21 bullish momentum"
        if (isPeEma) confirmations += "3m EMA 9 < EMA 21 bearish momentum"
        if (isCeRsi) confirmations += "3m RSI 14 (${String.format(Locale.US, "%.1f", rsi14)}) > 55"
        if (isPeRsi) confirmations += "3m RSI 14 (${String.format(Locale.US, "%.1f", rsi14)}) < 45"
        if (isCeMacd) confirmations += if (bullCross) "3m MACD bullish crossover" else "3m MACD positive momentum"
        if (isPeMacd) confirmations += if (bearCross) "3m MACD bearish crossover" else "3m MACD negative momentum"
        if (isCeVwap) confirmations += "Price above 3m VWAP (${String.format(Locale.US, "%.1f", vwap)})"
        if (isPeVwap) confirmations += "Price below 3m VWAP (${String.format(Locale.US, "%.1f", vwap)})"
        if (isCeSupertrend) confirmations += "3m Supertrend BUY active"
        if (isPeSupertrend) confirmations += "3m Supertrend SELL active"
        if (isVolAboveAvg) confirmations += "Volume ($lastVol) > 20MA average (${avgVol20.toLong()})"
        if (isConfirmedClose) confirmations += "Confirmed 3m candle close verified"

        val isConflictingTrend = (primaryTrend15m == TimeframeTrend.BULLISH && isPeEma) ||
            (primaryTrend15m == TimeframeTrend.BEARISH && isCeEma)
        if (isConflictingTrend) {
            reasons += "Conflicting Timeframes: 15m trend does not align with 3m momentum."
        }

        return Entry3mStageResult(
            ema9 = ema9,
            ema21 = ema21,
            rsi14 = rsi14,
            macd = macd,
            vwap = vwap,
            isStBullish = isStBullish,
            stLevel = stLevel,
            lastVol = lastVol,
            avgVol20 = avgVol20,
            isVolAboveAvg = isVolAboveAvg,
            isCeEma = isCeEma,
            isPeEma = isPeEma,
            isCeRsi = isCeRsi,
            isPeRsi = isPeRsi,
            isCeMacd = isCeMacd,
            isPeMacd = isPeMacd,
            isCeVwap = isCeVwap,
            isPeVwap = isPeVwap,
            isCeSupertrend = isCeSupertrend,
            isPeSupertrend = isPeSupertrend,
            ceEntryConditionsMet = ceMet,
            peEntryConditionsMet = peMet,
            isConflictingTrend = isConflictingTrend,
            confirmations = confirmations,
            invalidationReasons = reasons
        )
    }

    // -------------------------------------------------------------------------
    // Stage 4: Weighted Scoring (0–100)
    // -------------------------------------------------------------------------
    private data class ScoringStageResult(
        val targetDirectionIsCe: Boolean,
        val trend15mScore: Int,
        val emaAlignmentScore: Int,
        val vwapScore: Int,
        val rsiScore: Int,
        val macdScore: Int,
        val supertrendScore: Int,
        val volumeScore: Int,
        val marketStructureScore: Int,
        val totalScore: Int
    )

    private fun computeSignalScoreStage(
        cmp: Double,
        evalBars3m: List<OhlcvBar>,
        trend15m: Trend15mStageResult,
        entry3m: Entry3mStageResult,
        isVolumeAvailable: Boolean
    ): ScoringStageResult {
        val targetCe = trend15m.primaryTrend15m == TimeframeTrend.BULLISH ||
            (trend15m.primaryTrend15m == TimeframeTrend.SIDEWAYS && entry3m.isCeEma && entry3m.isCeVwap)

        val trendScore = when {
            targetCe && trend15m.primaryTrend15m == TimeframeTrend.BULLISH -> 25
            !targetCe && trend15m.primaryTrend15m == TimeframeTrend.BEARISH -> 25
            trend15m.primaryTrend15m == TimeframeTrend.SIDEWAYS && (trend15m.isEmaBullish || trend15m.isEmaBearish) -> 12
            else -> 0
        }
        val emaScore = when {
            targetCe && entry3m.isCeEma -> 15
            !targetCe && entry3m.isPeEma -> 15
            else -> 0
        }
        val vwapScore = when {
            targetCe && entry3m.isCeVwap && trend15m.isPriceAboveVwap -> 15
            targetCe && entry3m.isCeVwap -> 10
            !targetCe && entry3m.isPeVwap && trend15m.isPriceBelowVwap -> 15
            !targetCe && entry3m.isPeVwap -> 10
            else -> 0
        }
        val rsi = entry3m.rsi14
        val rsiScore = when {
            targetCe && rsi != null && rsi in 58.0..75.0 -> 10
            targetCe && rsi != null && rsi > 55.0 -> 8
            !targetCe && rsi != null && rsi in 25.0..42.0 -> 10
            !targetCe && rsi != null && rsi < 45.0 -> 8
            else -> 0
        }
        val macdScore = when {
            targetCe && entry3m.isCeMacd -> 10
            !targetCe && entry3m.isPeMacd -> 10
            else -> 0
        }
        val stScore = when {
            targetCe && entry3m.isCeSupertrend -> 10
            !targetCe && entry3m.isPeSupertrend -> 10
            else -> 0
        }
        val volScore = when {
            !isVolumeAvailable -> 0
            entry3m.isVolAboveAvg && entry3m.lastVol >= (entry3m.avgVol20 * 1.25) -> 10
            entry3m.isVolAboveAvg -> 8
            entry3m.lastVol > 0L -> 4
            else -> 0
        }
        val recentBars = evalBars3m.takeLast(6)
        val recentHigh = recentBars.maxOfOrNull { it.high } ?: cmp
        val recentLow = recentBars.minOfOrNull { it.low } ?: cmp
        val structScore = when {
            targetCe && cmp >= (recentHigh - 2.0) -> 5
            !targetCe && cmp <= (recentLow + 2.0) -> 5
            else -> 2
        }
        val total = (trendScore + emaScore + vwapScore + rsiScore + macdScore + stScore + volScore + structScore).coerceIn(0, 100)
        return ScoringStageResult(
            targetDirectionIsCe = targetCe,
            trend15mScore = trendScore,
            emaAlignmentScore = emaScore,
            vwapScore = vwapScore,
            rsiScore = rsiScore,
            macdScore = macdScore,
            supertrendScore = stScore,
            volumeScore = volScore,
            marketStructureScore = structScore,
            totalScore = total
        )
    }

    private fun resolveCandidateAction(
        freshness: FreshnessStageResult,
        entry3m: Entry3mStageResult,
        totalScore: Int
    ): NiftySignalAction = when {
        !freshness.hasSufficient15m || !freshness.hasSufficient3m -> NiftySignalAction.NO_TRADE
        !freshness.isLiveFreshData -> NiftySignalAction.WAIT
        !freshness.isConfirmedClose -> NiftySignalAction.WAIT
        entry3m.isConflictingTrend -> NiftySignalAction.WAIT
        entry3m.ceEntryConditionsMet && totalScore >= 70 -> NiftySignalAction.BUY_CE
        entry3m.peEntryConditionsMet && totalScore >= 70 -> NiftySignalAction.BUY_PE
        totalScore >= 50 -> NiftySignalAction.WAIT
        else -> NiftySignalAction.NO_TRADE
    }

    private fun buildBaseEntryStatus(
        action: NiftySignalAction,
        freshness: FreshnessStageResult,
        trend15m: Trend15mStageResult,
        entry3m: Entry3mStageResult,
        scoring: ScoringStageResult,
        isVolumeAvailable: Boolean
    ): String = when (action) {
        NiftySignalAction.BUY_CE -> "CE Entry Confirmed (15m Bullish + 3m Momentum Aligned)"
        NiftySignalAction.BUY_PE -> "PE Entry Confirmed (15m Bearish + 3m Momentum Aligned)"
        NiftySignalAction.HOLD -> "Hold Active Option Position (Stop/Invalidation Intact)"
        NiftySignalAction.EXIT -> "Exit Active Option Position (Invalidation / SL Hit)"
        NiftySignalAction.WAIT -> when {
            freshness.hasIncomplete3mCandles || freshness.hasIncomplete15mCandles -> "Incomplete Tick Candle Coverage (Entry Blocked)"
            !freshness.isLiveFreshData -> "Waiting for Fresh LIVE 15m & 3m Exchange Feed"
            !freshness.isConfirmedClose -> "Waiting for Confirmed 3m Candle Close"
            entry3m.isConflictingTrend -> "Conflicting Timeframe Trends (15m vs 3m)"
            trend15m.primaryTrend15m == TimeframeTrend.SIDEWAYS -> "15m Primary Trend is Sideways (No Clear Trend)"
            scoring.targetDirectionIsCe && !entry3m.isCeRsi -> "Waiting for 3m RSI > 55 confirmation"
            scoring.targetDirectionIsCe && isVolumeAvailable && !entry3m.isVolAboveAvg -> "Waiting for 3m Volume > 20MA confirmation"
            !scoring.targetDirectionIsCe && !entry3m.isPeRsi -> "Waiting for 3m RSI < 45 confirmation"
            !scoring.targetDirectionIsCe && isVolumeAvailable && !entry3m.isVolAboveAvg -> "Waiting for 3m Volume > 20MA confirmation"
            else -> "Setup Forming — Waiting for Final Multi-Indicator Alignment"
        }
        NiftySignalAction.NO_TRADE -> if (!freshness.hasSufficient15m || !freshness.hasSufficient3m) {
            "Insufficient Candle History (Need $MIN_BARS_REQUIRED closed 15m & 3m bars)"
        } else {
            "No Trade Setup (Score ${scoring.totalScore}/100 Below Threshold)"
        }
    }

    // -------------------------------------------------------------------------
    // Stage 5, 6 & 7: Fail-Closed Contract Selection, Ask-Based Trade Plan & Costs, HOLD/EXIT
    // -------------------------------------------------------------------------
    private data class ContractStateMachineResult(
        val effectiveAction: NiftySignalAction,
        val effectiveTier: NiftySignalTier,
        val effectiveEntryStatus: String,
        val entryPrice: Double? = null,
        val stopLoss: Double? = null,
        val target1: Double? = null,
        val target2: Double? = null,
        val riskRewardRatio: String? = null,
        val trailingStop: Double? = null,
        val spotInvalidationLevel: Double? = null,
        val activeOption: OptionContractCandidate? = null,
        val computedSpreadPct: Double? = null,
        val isPremiumBased: Boolean = false,
        val setupSignature: String,
        val isDuplicateSetup: Boolean = false,
        val exitAlertReason: String? = null,
        val effectiveOptionStatusForBadge: DataStatus? = null,
        val invalidationReasons: List<String> = emptyList()
    )

    private fun evaluateContractAndStateMachineStage(
        spec: IndexOptionEngineSpec,
        cmp: Double,
        evalBars3m: List<OhlcvBar>,
        baseAction: NiftySignalAction,
        baseEntryStatus: String,
        scoring: ScoringStageResult,
        freshness: FreshnessStageResult,
        trend15m: Trend15mStageResult,
        entry3m: Entry3mStageResult,
        selectedOptionCandidate: OptionContractCandidate?,
        optionCandidates: List<OptionContractCandidate>,
        previousSignal: NiftySignalResult?,
        nowEpochMs: Long
    ): ContractStateMachineResult {
        val reasons = mutableListOf<String>()
        val lastBarSec = freshness.lastConfirmed3mBar?.timestampSec ?: (nowEpochMs / 1000L)
        var effectiveAction = baseAction
        var effectiveEntryStatus = baseEntryStatus
        var setupSignature = "$effectiveAction-$lastBarSec"
        var entryPrice: Double? = null
        var stopLoss: Double? = null
        var target1: Double? = null
        var target2: Double? = null
        var riskRewardRatio: String? = null
        var trailingStop: Double? = null
        var spotInvalidationLevel: Double? = null
        var activeOption: OptionContractCandidate? = null
        var computedSpreadPct: Double? = null
        var isPremiumBased = false
        var isDuplicateSetup = false
        var exitAlertReason: String? = null
        var optionStatusForBadge: DataStatus? = null

        val spotAtr = TechnicalIndicatorEngine.calculateAtr(evalBars3m, 14)

        if (effectiveAction == NiftySignalAction.BUY_CE || effectiveAction == NiftySignalAction.BUY_PE) {
            val expectedSide = if (effectiveAction == NiftySignalAction.BUY_CE) "CE" else "PE"
            val candidateToCheck = selectedOptionCandidate
                ?: optionCandidates.firstOrNull { it.side.equals(expectedSide, ignoreCase = true) }

            optionStatusForBadge = candidateToCheck?.dataStatus ?: DataStatus.UNAVAILABLE

            val validation = validateOptionCandidateForEntry(
                candidate = candidateToCheck,
                expectedSide = expectedSide,
                nowEpochMs = nowEpochMs,
                spec = spec
            )
            if (validation.validCandidate == null) {
                reasons += validation.rejectionReason
                effectiveAction = NiftySignalAction.WAIT
                effectiveEntryStatus = if (validation.isPremiumNotLive) {
                    "premium not live"
                } else {
                    "Waiting for valid live $expectedSide option premium"
                }
                setupSignature = "$effectiveAction-$lastBarSec"
            } else {
                val validOption = validation.validCandidate
                val askPrice = validOption.ask!!
                val bidPrice = validOption.bid!!
                val tickSize = validOption.tickSize.takeIf { it.isFinite() && it > 0.0 } ?: 0.05
                val lotSize = validOption.lotSize!!
                computedSpreadPct = validation.computedSpreadPct
                activeOption = validOption
                isPremiumBased = true

                val isExpiryDay = isOptionExpiryToday(validOption.expiryDate, nowEpochMs)
                val stopPct = if (isExpiryDay) 0.22 else 0.16

                val spotBuffer = spotAtr?.let { 1.25 * it } ?: max(cmp * 0.0025, 25.0)
                spotInvalidationLevel = round(
                    (if (expectedSide == "CE") cmp - spotBuffer else cmp + spotBuffer) * 10.0
                ) / 10.0

                val isContinuingSameSetup = previousSignal?.action == effectiveAction &&
                    previousSignal.isPremiumBasedLevels &&
                    previousSignal.selectedOptionKey == validOption.instrumentKey &&
                    previousSignal.entryPrice != null &&
                    previousSignal.stopLoss != null &&
                    validOption.ltp > previousSignal.stopLoss

                if (isContinuingSameSetup) {
                    isDuplicateSetup = true
                    setupSignature = previousSignal!!.setupSignature ?: setupSignature
                    entryPrice = previousSignal.entryPrice
                    stopLoss = previousSignal.stopLoss
                    target1 = previousSignal.target1
                    target2 = previousSignal.target2
                    riskRewardRatio = previousSignal.riskRewardRatio
                    val prevTrail = previousSignal.trailingStop ?: stopLoss!!
                    val riskPts = max((entryPrice ?: askPrice) * stopPct, 2.0)
                    val dynamicTrail = OptionTradingCostConfig.roundToTick((validOption.ltp - riskPts * 0.85).coerceAtLeast(stopLoss!!), tickSize)
                    trailingStop = maxOf(prevTrail, dynamicTrail).coerceAtMost(
                        OptionTradingCostConfig.roundToTick((validOption.ltp - 0.5).coerceAtLeast(tickSize), tickSize)
                    )
                    spotInvalidationLevel = previousSignal.spotInvalidationLevel ?: spotInvalidationLevel
                } else {
                    // Item 4: Entry price MUST be Ask (never LTP), rounded to contract tick size.
                    val plan = computePremiumTradePlan(
                        ask = askPrice,
                        bid = bidPrice,
                        lotSize = lotSize,
                        tickSize = tickSize,
                        isExpiryDay = isExpiryDay,
                        isBse = spec.isBse
                    )
                    if (!plan.costEstimate.meetsMinNetRr) {
                        reasons += "Post-cost net R/R (${fmt2(plan.costEstimate.netRrT1)}) after estimated charges & half-spread slippage is below minimum ${OptionTradingCostConfig.MIN_NET_RISK_REWARD_RATIO} — NO_TRADE."
                        effectiveAction = NiftySignalAction.NO_TRADE
                        effectiveEntryStatus = "No Trade: Net R/R after costs (${fmt2(plan.costEstimate.netRrT1)}) below ${OptionTradingCostConfig.MIN_NET_RISK_REWARD_RATIO}"
                        activeOption = null
                        isPremiumBased = false
                        setupSignature = "$effectiveAction-$lastBarSec"
                    } else {
                        entryPrice = plan.entryPrice
                        stopLoss = plan.stopLoss
                        target1 = plan.target1
                        target2 = plan.target2
                        riskRewardRatio = plan.riskRewardRatio
                        trailingStop = plan.stopLoss
                    }
                }
            }
        } else if (previousSignal != null) {
            // Item 3: HOLD / EXIT may use labelled snapshot when live option feed is unavailable.
            val exitCheck = evaluateExitStateMachine(
                previousSignal = previousSignal,
                cmp = cmp,
                selectedOptionCandidate = selectedOptionCandidate,
                trend15m = trend15m,
                entry3m = entry3m
            )
            if (exitCheck != null) {
                exitAlertReason = exitCheck.exitReason
                reasons += exitCheck.exitReason
                effectiveAction = NiftySignalAction.EXIT
                effectiveEntryStatus = exitCheck.exitReason
                optionStatusForBadge = exitCheck.snapshotStatusUsed
                setupSignature = "$effectiveAction-$lastBarSec"
            } else if (previousSignal.action == NiftySignalAction.BUY_CE || previousSignal.action == NiftySignalAction.BUY_PE || previousSignal.action == NiftySignalAction.HOLD) {
                // Keep monitoring active position as HOLD with labelled snapshot status
                optionStatusForBadge = selectedOptionCandidate?.dataStatus
            }
        }

        // Item 7: STRONG_BUY / BUY tier can NEVER bypass any safety gate!
        val effectiveTier = when {
            (effectiveAction == NiftySignalAction.BUY_CE || effectiveAction == NiftySignalAction.BUY_PE) && scoring.totalScore >= 80 ->
                NiftySignalTier.STRONG_BUY
            effectiveAction == NiftySignalAction.BUY_CE || effectiveAction == NiftySignalAction.BUY_PE ->
                NiftySignalTier.BUY
            effectiveAction == NiftySignalAction.HOLD -> NiftySignalTier.WAIT
            effectiveAction == NiftySignalAction.EXIT -> NiftySignalTier.NO_TRADE
            effectiveAction == NiftySignalAction.WAIT -> NiftySignalTier.WAIT
            else -> NiftySignalTier.NO_TRADE
        }

        return ContractStateMachineResult(
            effectiveAction = effectiveAction,
            effectiveTier = effectiveTier,
            effectiveEntryStatus = effectiveEntryStatus,
            entryPrice = entryPrice,
            stopLoss = stopLoss,
            target1 = target1,
            target2 = target2,
            riskRewardRatio = riskRewardRatio,
            trailingStop = trailingStop,
            spotInvalidationLevel = spotInvalidationLevel,
            activeOption = activeOption,
            computedSpreadPct = computedSpreadPct,
            isPremiumBased = isPremiumBased,
            setupSignature = setupSignature,
            isDuplicateSetup = isDuplicateSetup,
            exitAlertReason = exitAlertReason,
            effectiveOptionStatusForBadge = optionStatusForBadge,
            invalidationReasons = reasons
        )
    }

    internal data class OptionValidationOutcome(
        val validCandidate: OptionContractCandidate? = null,
        val computedSpreadPct: Double? = null,
        val isPremiumNotLive: Boolean = false,
        val rejectionReason: String = ""
    )

    internal fun validateOptionCandidateForEntry(
        candidate: OptionContractCandidate?,
        expectedSide: String,
        nowEpochMs: Long,
        spec: IndexOptionEngineSpec = NIFTY_SPEC
    ): OptionValidationOutcome {
        if (candidate == null) {
            return OptionValidationOutcome(
                rejectionReason = "Actual live $expectedSide option premium unavailable for ${spec.indexName} — BUY blocked."
            )
        }
        if (!candidate.side.equals(expectedSide, ignoreCase = true)) {
            return OptionValidationOutcome(
                rejectionReason = "Selected option side (${candidate.side}) does not match $expectedSide signal."
            )
        }
        val keyUpper = candidate.instrumentKey.trim().uppercase(Locale.US)
        if (keyUpper.isBlank() || !keyUpper.startsWith(spec.expectedOptionExchangePrefix.uppercase(Locale.US))) {
            return OptionValidationOutcome(
                rejectionReason = "Option instrument key (${candidate.instrumentKey}) does not match ${spec.indexName} exchange prefix (${spec.expectedOptionExchangePrefix}) — key mismatch blocked."
            )
        }
        val labelUpper = candidate.tradingLabel.uppercase(Locale.US)
        if (spec.forbiddenContractTokens.any { token -> keyUpper.contains(token) || labelUpper.contains(token) }) {
            return OptionValidationOutcome(
                rejectionReason = "Option contract (${candidate.tradingLabel}) belongs to a different underlying than ${spec.indexName} — key mismatch blocked."
            )
        }
        if (candidate.underlyingKey.isNullOrBlank() || !candidate.underlyingKey.equals(spec.spotInstrumentKey, ignoreCase = false)) {
            return OptionValidationOutcome(
                rejectionReason = "Option underlyingKey (${candidate.underlyingKey ?: "missing"}) does not match ${spec.spotInstrumentKey} — key mismatch blocked."
            )
        }
        if (!candidate.isMasterVerified) {
            return OptionValidationOutcome(
                rejectionReason = "Option contract (${candidate.tradingLabel}) is not verified against the exchange instrument master."
            )
        }
        if (candidate.lotSize == null || candidate.lotSize <= 0) {
            return OptionValidationOutcome(
                rejectionReason = "Option lot size is missing or invalid for ${candidate.tradingLabel}."
            )
        }
        if (!candidate.strikePrice.isFinite() || candidate.strikePrice <= 0.0) {
            return OptionValidationOutcome(
                rejectionReason = "Option strike price is missing or invalid for ${candidate.tradingLabel}."
            )
        }
        if (candidate.expiryDate.isBlank()) {
            return OptionValidationOutcome(
                rejectionReason = "Option expiry date is missing for ${candidate.tradingLabel}."
            )
        }
        val expiryCloseMs = parseExpiryCloseEpochMs(candidate.expiryDate)
            ?: return OptionValidationOutcome(
                rejectionReason = "Selected $expectedSide option expiry (${candidate.expiryDate}) is invalid."
            )
        if (nowEpochMs > expiryCloseMs) {
            return OptionValidationOutcome(
                rejectionReason = "Selected $expectedSide option expiry (${candidate.expiryDate}) is expired."
            )
        }
        if (!candidate.ltp.isFinite() || candidate.ltp <= 0.0) {
            return OptionValidationOutcome(
                rejectionReason = "Selected $expectedSide option LTP is missing or non-positive."
            )
        }
        val bid = candidate.bid
        val ask = candidate.ask
        if (bid == null || !bid.isFinite() || bid <= 0.0) {
            return OptionValidationOutcome(
                rejectionReason = "Selected $expectedSide option Bid is missing or non-positive — fail-closed."
            )
        }
        if (ask == null || !ask.isFinite() || ask <= 0.0 || ask < bid) {
            return OptionValidationOutcome(
                rejectionReason = "Selected $expectedSide option Ask is missing, non-positive, or below Bid — fail-closed."
            )
        }
        val computedSpread = OptionTradingCostConfig.computeSpreadPctFromBidAsk(bid = bid, ask = ask)
            ?: return OptionValidationOutcome(
                rejectionReason = "Unable to compute Bid-Ask spread for $expectedSide option — fail-closed."
            )
        if (!computedSpread.isFinite() || computedSpread > MAX_OPTION_SPREAD_PCT) {
            return OptionValidationOutcome(
                computedSpreadPct = computedSpread,
                rejectionReason = "Selected $expectedSide option Bid-Ask spread (${String.format(Locale.US, "%.2f%%", computedSpread)}) exceeds ${MAX_OPTION_SPREAD_PCT}% limit."
            )
        }
        if (!candidate.isLiquid) {
            return OptionValidationOutcome(
                computedSpreadPct = computedSpread,
                rejectionReason = "Selected $expectedSide option failed liquidity validation (${candidate.liquidityNote})."
            )
        }
        // Item 3: Strict live WebSocket option premium gate for NEW BUY entries.
        val isWsLive = candidate.dataStatus == DataStatus.LIVE
        val tickTs = candidate.exchangeTimestampMs
        val isTickFresh = tickTs > 0L && tickTs <= nowEpochMs + ClockSkew.MAX_FUTURE_SKEW_MS && (nowEpochMs - tickTs) <= OPTION_TICK_MAX_AGE_MS
        if (!isWsLive || !isTickFresh) {
            val detail = when {
                !isWsLive -> "status=${candidate.dataStatus}"
                tickTs <= 0L -> "missing tick timestamp"
                tickTs > nowEpochMs + ClockSkew.MAX_FUTURE_SKEW_MS -> "future tick timestamp rejected"
                else -> "tick age ${(nowEpochMs - tickTs)}ms > ${OPTION_TICK_MAX_AGE_MS}ms"
            }
            return OptionValidationOutcome(
                computedSpreadPct = computedSpread,
                isPremiumNotLive = true,
                rejectionReason = "premium not live ($detail) — REST snapshots and stale ticks cannot support a new BUY."
            )
        }
        return OptionValidationOutcome(
            validCandidate = candidate,
            computedSpreadPct = computedSpread
        )
    }

    internal data class PremiumTradePlan(
        val entryPrice: Double,
        val stopLoss: Double,
        val target1: Double,
        val target2: Double,
        val riskRewardRatio: String,
        val costEstimate: OptionTradingCostConfig.CostAndRrEstimate
    )

    internal fun computePremiumTradePlan(
        ask: Double,
        bid: Double,
        lotSize: Int,
        tickSize: Double,
        isExpiryDay: Boolean,
        isBse: Boolean
    ): PremiumTradePlan {
        val stopPct = if (isExpiryDay) 0.22 else 0.16
        val roundedEntry = OptionTradingCostConfig.roundToTick(ask, tickSize)
        val rawRisk = max(roundedEntry * stopPct, 2.0)
        val roundedSl = OptionTradingCostConfig.roundToTick((roundedEntry - rawRisk).coerceAtLeast(tickSize), tickSize)
        val effectiveRisk = (roundedEntry - roundedSl).coerceAtLeast(tickSize)
        val roundedT1 = OptionTradingCostConfig.roundToTick(roundedEntry + effectiveRisk * 1.8, tickSize)
        val roundedT2 = OptionTradingCostConfig.roundToTick(roundedEntry + effectiveRisk * 2.5, tickSize)

        val costEstimate = OptionTradingCostConfig.estimateRoundTripCostsAndNetRr(
            entryAsk = roundedEntry,
            stopLoss = roundedSl,
            target1 = roundedT1,
            target2 = roundedT2,
            bid = bid,
            ask = ask,
            lotSize = lotSize,
            isBse = isBse
        )

        val rrText = String.format(
            Locale.US,
            "1:%.2f (T1) / 1:%.2f (T2) • Net 1:%.2f",
            costEstimate.grossRrT1,
            costEstimate.grossRrT2,
            costEstimate.netRrT1
        )
        return PremiumTradePlan(
            entryPrice = roundedEntry,
            stopLoss = roundedSl,
            target1 = roundedT1,
            target2 = roundedT2,
            riskRewardRatio = rrText,
            costEstimate = costEstimate
        )
    }

    private data class ExitCheckResult(
        val exitReason: String,
        val snapshotStatusUsed: DataStatus?
    )

    private fun evaluateExitStateMachine(
        previousSignal: NiftySignalResult,
        cmp: Double,
        selectedOptionCandidate: OptionContractCandidate?,
        trend15m: Trend15mStageResult,
        entry3m: Entry3mStageResult
    ): ExitCheckResult? {
        if (previousSignal.action != NiftySignalAction.BUY_CE && previousSignal.action != NiftySignalAction.BUY_PE) {
            return null
        }
        val isCe = previousSignal.action == NiftySignalAction.BUY_CE
        val matchingOpt = selectedOptionCandidate?.takeIf {
            previousSignal.isPremiumBasedLevels &&
                it.instrumentKey == previousSignal.selectedOptionKey &&
                it.ltp.isFinite() && it.ltp > 0.0
        }
        val optLtp = matchingOpt?.ltp
        val snapshotLabel = if (matchingOpt != null && matchingOpt.dataStatus != DataStatus.LIVE) {
            " [${matchingOpt.dataStatus.labelEn}]"
        } else ""
        val premiumSlHit = previousSignal.isPremiumBasedLevels && optLtp != null &&
            previousSignal.stopLoss != null && optLtp <= previousSignal.stopLoss
        val premiumTrailHit = previousSignal.isPremiumBasedLevels && optLtp != null &&
            previousSignal.trailingStop != null && optLtp <= previousSignal.trailingStop
        val spotSlHit = !previousSignal.isPremiumBasedLevels && previousSignal.stopLoss != null &&
            if (isCe) cmp <= previousSignal.stopLoss else cmp >= previousSignal.stopLoss
        val spotTrailHit = !previousSignal.isPremiumBasedLevels && previousSignal.trailingStop != null &&
            if (isCe) cmp < previousSignal.trailingStop else cmp > previousSignal.trailingStop
        val spotInvalidHit = previousSignal.spotInvalidationLevel != null &&
            if (isCe) cmp <= previousSignal.spotInvalidationLevel else cmp >= previousSignal.spotInvalidationLevel
        val momentumFlipped = if (isCe) {
            entry3m.isPeEma || entry3m.isPeMacd || entry3m.isPeSupertrend || trend15m.primaryTrend15m != TimeframeTrend.BULLISH
        } else {
            entry3m.isCeEma || entry3m.isCeMacd || entry3m.isCeSupertrend || trend15m.primaryTrend15m != TimeframeTrend.BEARISH
        }

        if (!(premiumSlHit || premiumTrailHit || spotSlHit || spotTrailHit || spotInvalidHit || momentumFlipped)) {
            return null
        }
        val side = if (isCe) "CE" else "PE"
        val reason = when {
            premiumSlHit -> "EXIT $side: Option premium SL (₹${previousSignal.stopLoss}) hit at ₹$optLtp$snapshotLabel"
            premiumTrailHit -> "EXIT $side: Option trailing SL (₹${previousSignal.trailingStop}) hit at ₹$optLtp$snapshotLabel"
            spotSlHit -> "EXIT $side: Stop Loss (${previousSignal.stopLoss}) hit at $cmp"
            spotTrailHit -> "EXIT $side: Trailing Stop (${previousSignal.trailingStop}) breached"
            spotInvalidHit -> "EXIT $side: Spot invalidation (${previousSignal.spotInvalidationLevel}) breached at $cmp"
            else -> "EXIT $side: Confirmed opposite momentum / 15m-3m setup invalidated"
        }
        return ExitCheckResult(
            exitReason = reason,
            snapshotStatusUsed = matchingOpt?.dataStatus
        )
    }

    internal fun resolveSignalDataStatus(indexStatus: DataStatus, optionStatus: DataStatus?): DataStatus {
        if (optionStatus == null) return indexStatus
        return if (dataStatusRank(optionStatus) < dataStatusRank(indexStatus)) optionStatus else indexStatus
    }

    private fun dataStatusRank(status: DataStatus): Int = when (status) {
        DataStatus.UNAVAILABLE -> 0
        DataStatus.DEMO -> 1
        DataStatus.HISTORICAL -> 2
        DataStatus.EOD -> 3
        DataStatus.STALE -> 4
        DataStatus.DELAYED -> 5
        DataStatus.REST_SNAPSHOT -> 6
        DataStatus.LIVE -> 7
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

    private fun parseExpiryCloseEpochMs(expiryDate: String): Long? {
        if (expiryDate.isBlank()) return null
        return try {
            val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("Asia/Kolkata")
                isLenient = false
            }
            fmt.parse("${expiryDate.trim()} 15:30")?.time
        } catch (_: Exception) {
            null
        }
    }

    private fun isOptionExpiryToday(expiryDate: String, nowEpochMs: Long): Boolean {
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("Asia/Kolkata")
        }
        return fmt.format(Date(nowEpochMs)) == expiryDate.trim()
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
            if (delta > maxAllowedGap && delta < 17L * 3600L) {
                return true
            }
        }
        return false
    }

    private fun fmt2(v: Double): String = String.format(Locale.US, "%.2f", v)
}
