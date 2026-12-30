package com.example.domain.engine

import com.example.data.remote.upstox.AggregatedTimeframeSnapshot
import com.example.data.remote.upstox.UpstoxConnectionState
import com.example.data.remote.upstox.UpstoxInstrumentMapping
import com.example.domain.model.DataStatus
import com.example.domain.model.DerivativesChainSnapshot
import com.example.domain.model.NiftyIndicatorBreakdown
import com.example.domain.model.NiftySignalAction
import com.example.domain.model.NiftySignalResult
import com.example.domain.model.NiftySignalTier
import com.example.domain.model.OptionContractCandidate
import com.example.domain.model.TimeframeTrend

/**
 * Advanced Multi-Timeframe BSE SENSEX CE/PE Intraday Option-Buying Signal Engine.
 *
 * Mirrors [NiftyOptionSignalEngine] with strict BSE isolation:
 * - Spot key: BSE_INDEX|SENSEX (^BSESN)
 * - Option contracts: BSE_FO| only (expiry & lot size from instrument master)
 * - Strictly rejects any NSE_FO / NIFTY / BANKNIFTY key mismatch.
 * - Returns DataStatus.UNAVAILABLE / NO_TRADE when SENSEX option data is unavailable.
 */
object SensexOptionSignalEngine {

    val SENSEX_SPEC = IndexOptionEngineSpec(
        indexName = "SENSEX",
        spotAppSymbol = UpstoxInstrumentMapping.APP_SYMBOL_SENSEX,
        spotInstrumentKey = UpstoxInstrumentMapping.UPSTOX_KEY_SENSEX,
        expectedOptionExchangePrefix = "BSE_FO|",
        expectedContractToken = "SENSEX",
        forbiddenContractTokens = setOf("NIFTY", "BANKNIFTY", "FINNIFTY", "MIDCPNIFTY"),
        isBse = true
    )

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
        if (selectedOptionCandidate == null && optionCandidates.isEmpty()) {
            return buildUnavailableSensexOptionResult(
                cmp = cmp,
                change = change,
                changePercent = changePercent,
                lastTickTimestampMs = lastTickTimestampMs,
                reason = "SENSEX (BSE_FO) option chain/contract data unavailable — BUY blocked (never mapped to NIFTY)."
            )
        }
        return NiftyOptionSignalEngine.evaluateFromUpstoxCandlesForSpec(
            spec = SENSEX_SPEC,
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

    fun evaluateSensexSignal(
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
        if (selectedOptionCandidate == null && optionCandidates.isEmpty()) {
            return buildUnavailableSensexOptionResult(
                cmp = cmp,
                change = change,
                changePercent = changePercent,
                lastTickTimestampMs = lastUpdatedEpochMs,
                dataSource = dataSource,
                reason = "SENSEX (BSE_FO) option chain/contract data unavailable — BUY blocked (never mapped to NIFTY)."
            )
        }
        return NiftyOptionSignalEngine.evaluateSignalForSpec(
            spec = SENSEX_SPEC,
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

    private fun buildUnavailableSensexOptionResult(
        cmp: Double,
        change: Double,
        changePercent: Double,
        lastTickTimestampMs: Long,
        dataSource: String = "BSE_FO (Upstox V2/V3)",
        reason: String
    ): NiftySignalResult {
        val safeTsSec = lastTickTimestampMs.coerceAtLeast(0L) / 1000L
        return NiftySignalResult(
            cmp = if (cmp.isFinite() && cmp > 0.0) cmp else 0.0,
            change = if (change.isFinite()) change else 0.0,
            changePercent = if (changePercent.isFinite()) changePercent else 0.0,
            primaryTrend15m = TimeframeTrend.SIDEWAYS,
            entryStatus3m = "SENSEX option data UNAVAILABLE",
            action = NiftySignalAction.NO_TRADE,
            tier = NiftySignalTier.NO_TRADE,
            signalStrengthScore = 0,
            entryPrice = null,
            stopLoss = null,
            target1 = null,
            target2 = null,
            riskRewardRatio = null,
            trailingStop = null,
            indicatorBreakdown = NiftyIndicatorBreakdown(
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
                isVolumeAvailable = false
            ),
            confirmations = emptyList(),
            invalidationReasons = listOf(reason),
            dataSource = dataSource,
            lastUpdatedEpochMs = lastTickTimestampMs,
            dataStatus = DataStatus.UNAVAILABLE,
            isLiveFreshData = false,
            setupSignature = "NO_TRADE-$safeTsSec",
            isDuplicateSetup = false,
            exitAlertReason = null,
            bars15mTimestampSec = null,
            bars3mTimestampSec = null,
            candleOriginLabel = null,
            tradeQualityScore = null
        )
    }
}
