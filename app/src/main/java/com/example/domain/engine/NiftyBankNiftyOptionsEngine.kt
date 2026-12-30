package com.example.domain.engine

import com.example.data.remote.upstox.AggregatedTimeframeSnapshot
import com.example.data.remote.upstox.CandleSeriesStatus
import com.example.data.remote.upstox.UpstoxOptionApiStatus
import com.example.data.remote.upstox.UpstoxOptionChainResult
import com.example.data.remote.upstox.UpstoxOptionLegData
import com.example.data.remote.upstox.UpstoxOptionStrikeEntry
import com.example.data.remote.upstox.toDerivativesChainSnapshot
import com.example.domain.model.DataStatus
import com.example.domain.model.IndexOptionsDiagnostics
import com.example.domain.model.NiftyBankNiftyOptionsAnalysis
import com.example.domain.model.OptionBuildupType
import com.example.domain.model.OptionContractCandidate
import com.example.domain.model.OptionMarketDirection
import com.example.domain.model.OptionSetupAction
import com.example.domain.model.TimeframeTrend
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.round

/**
 * PHASE 6.0: NIFTY 50 & BANK NIFTY Options Intelligence Engine.
 *
 * Strictly advisory / read-only:
 * - Never executes broker orders.
 * - Uses official Upstox V2 Option Chain REST data + genuine Upstox underlying spot/candles.
 * - Never relies on PCR alone or Max Pain alone to determine market direction.
 * - Never fabricates option premiums, OI, prev_oi, or volume.
 * - Explicitly displays Expiry-Day Theta Risk, Bid-Ask Liquidity Check, and blocking reasons.
 */
object NiftyBankNiftyOptionsEngine {

    private const val MAX_CHAIN_FRESHNESS_MS = 120_000L
    private const val MAX_BID_ASK_SPREAD_PCT = 3.5

    fun evaluateOptionsIntelligence(
        indexName: String,
        instrumentKey: String,
        chainResult: UpstoxOptionChainResult?,
        spotPriceOverride: Double? = null,
        spotDataStatus: DataStatus = DataStatus.UNAVAILABLE,
        snapshot15m: AggregatedTimeframeSnapshot? = null,
        snapshot3m: AggregatedTimeframeSnapshot? = null,
        nowEpochMs: Long = System.currentTimeMillis()
    ): NiftyBankNiftyOptionsAnalysis {
        if (chainResult == null ||
            chainResult.apiStatus != UpstoxOptionApiStatus.SUCCESS ||
            chainResult.strikes.isEmpty()
        ) {
            return buildUnavailableAnalysis(
                indexName = indexName,
                instrumentKey = instrumentKey,
                chainResult = chainResult,
                spotPriceOverride = spotPriceOverride,
                spotDataStatus = spotDataStatus,
                nowEpochMs = nowEpochMs
            )
        }

        val spotPrice = spotPriceOverride?.takeIf { it > 0.0 }
            ?: chainResult.underlyingSpotPrice?.takeIf { it > 0.0 }
        val derivSnap = chainResult.toDerivativesChainSnapshot(indexName, nowEpochMs)
        val rows = derivSnap.strikeRows
        val atmStrike = spotPrice?.let { s ->
            chainResult.strikes.minByOrNull { abs(it.strikePrice - s) }?.strikePrice
        } ?: derivSnap.strikeRows.firstOrNull { it.isAtm }?.strikePrice

        var totalCallOi = 0L
        var totalPutOi = 0L
        var hasCallOi = false
        var hasPutOi = false
        var prevOiPresentCount = 0
        var hasExchangeGreeks = false

        chainResult.strikes.forEach { entry ->
            entry.callOption?.let { ce ->
                ce.oi?.let { totalCallOi += it; hasCallOi = true }
                if (ce.changeInOi != null) prevOiPresentCount++
                if (ce.delta != null || ce.theta != null || ce.iv != null) hasExchangeGreeks = true
            }
            entry.putOption?.let { pe ->
                pe.oi?.let { totalPutOi += it; hasPutOi = true }
                if (pe.changeInOi != null) prevOiPresentCount++
                if (pe.delta != null || pe.theta != null || pe.iv != null) hasExchangeGreeks = true
            }
        }

        val pcr = derivSnap.pcr
        val maxPain = derivSnap.maxPainStrike
        val callOiSumOrNull = if (hasCallOi) totalCallOi else null
        val putOiSumOrNull = if (hasPutOi) totalPutOi else null

        // Dominant OI buildup near ATM (±3 strikes)
        val atmIndex = if (atmStrike != null) {
            chainResult.strikes.indexOfFirst { abs(it.strikePrice - atmStrike) < 1e-4 }.takeIf { it >= 0 }
                ?: (chainResult.strikes.size / 2)
        } else {
            chainResult.strikes.size / 2
        }
        val bandStart = (atmIndex - 3).coerceAtLeast(0)
        val bandEnd = (atmIndex + 3).coerceAtMost(chainResult.strikes.lastIndex)
        val atmBand = if (bandStart <= bandEnd) chainResult.strikes.subList(bandStart, bandEnd + 1) else chainResult.strikes

        val dominantCeBuildup = computeDominantBuildup(atmBand.mapNotNull { it.callOption })
        val dominantPeBuildup = computeDominantBuildup(atmBand.mapNotNull { it.putOption })
        val buildupSummary = buildBuildupSummary(dominantCeBuildup, dominantPeBuildup, derivSnap.callWritingChange, derivSnap.putWritingChange)

        // Underlying technical alignment from 15m and 3m candles (genuine Upstox bars only)
        val trend15mEval = evaluateTimeframeTrend(snapshot15m)
        val trend3mEval = evaluateTimeframeTrend(snapshot3m)

        // Expiry / Theta / IV context
        val daysToExpiry = computeDaysToExpiry(chainResult.expiryDate, nowEpochMs)
        val isExpiryDay = daysToExpiry != null && daysToExpiry <= 0.8
        val expiryThetaWarning = when {
            daysToExpiry == null -> null
            daysToExpiry <= 0.8 -> "EXPIRY DAY ALERT: Rapid Theta acceleration & gamma spikes active on ${chainResult.expiryDate}. Prefer liquid ATM/1-step ITM only with strict SL; avoid OTM lottery buys."
            daysToExpiry <= 1.8 -> "Near-Expiry (${String.format(Locale.US, "%.1f", daysToExpiry)}d): Elevated time-decay risk on out-of-the-money strikes."
            else -> null
        }

        val atmRow = chainResult.strikes.getOrNull(atmIndex)
        val atmIvs = listOfNotNull(atmRow?.callOption?.iv, atmRow?.putOption?.iv).filter { it > 0.0 }
        val avgAtmIv = if (atmIvs.isNotEmpty()) atmIvs.average() else null
        val ivContextNote = when {
            avgAtmIv == null -> "ATM Implied Volatility (IV): Unavailable from option chain."
            avgAtmIv >= 22.0 -> "ATM IV ${String.format(Locale.US, "%.1f%%", avgAtmIv)} (Elevated): Option premiums expensive; sharp IV crush risk after event/reversal."
            avgAtmIv <= 11.5 -> "ATM IV ${String.format(Locale.US, "%.1f%%", avgAtmIv)} (Low Volatility): Expect smaller option expansion unless breakout volume expands."
            else -> "ATM IV ${String.format(Locale.US, "%.1f%%", avgAtmIv)} (Balanced Volatility Regime)."
        }

        val marketOpen = MarketSessionEngine.evaluateSession(nowEpochMs).isIndianExchangeOpen
        val hasValidChainTs = chainResult.fetchedAtMs > 0L
        val chainAgeMs = if (hasValidChainTs) (nowEpochMs - chainResult.fetchedAtMs).coerceAtLeast(0L) else Long.MAX_VALUE
        val isChainFresh = marketOpen && hasValidChainTs && chainAgeMs <= MAX_CHAIN_FRESHNESS_MS
        val hasValidSpotPrice = spotPrice != null && spotPrice > 0.0
        val isSpotLive = spotDataStatus == DataStatus.LIVE && hasValidSpotPrice
        val effectiveDataStatus = when {
            !marketOpen -> DataStatus.EOD
            !isChainFresh -> DataStatus.DELAYED
            else -> DataStatus.REST_SNAPSHOT
        }

        // Multi-factor Market Direction (NEVER PCR alone or Max Pain alone)
        val directionAssessment = determineMultiFactorDirection(
            spotPrice = spotPrice,
            trend15m = trend15mEval,
            trend3m = trend3mEval,
            pcr = pcr,
            maxPain = maxPain,
            dominantCeBuildup = dominantCeBuildup,
            dominantPeBuildup = dominantPeBuildup,
            callWriting = derivSnap.callWritingChange,
            putWriting = derivSnap.putWritingChange,
            isMarketOpen = marketOpen,
            isChainFresh = isChainFresh
        )

        val ceCandidates = buildSideCandidates(
            side = "CE",
            indexName = indexName,
            underlyingKey = instrumentKey,
            lotSize = chainResult.lotSize,
            dataStatus = effectiveDataStatus,
            exchangeTimestampMs = chainResult.fetchedAtMs,
            isMasterVerified = chainResult.contractApiStatus == UpstoxOptionApiStatus.SUCCESS,
            strikes = chainResult.strikes,
            atmIndex = atmIndex,
            atmStrike = atmStrike ?: 0.0,
            expiryDate = chainResult.expiryDate,
            spotPrice = spotPrice,
            isExpiryDay = isExpiryDay
        )
        val peCandidates = buildSideCandidates(
            side = "PE",
            indexName = indexName,
            underlyingKey = instrumentKey,
            lotSize = chainResult.lotSize,
            dataStatus = effectiveDataStatus,
            exchangeTimestampMs = chainResult.fetchedAtMs,
            isMasterVerified = chainResult.contractApiStatus == UpstoxOptionApiStatus.SUCCESS,
            strikes = chainResult.strikes,
            atmIndex = atmIndex,
            atmStrike = atmStrike ?: 0.0,
            expiryDate = chainResult.expiryDate,
            spotPrice = spotPrice,
            isExpiryDay = isExpiryDay
        )

        val isBullishDir = directionAssessment.direction == OptionMarketDirection.BULLISH_BIAS
        val isBearishDir = directionAssessment.direction == OptionMarketDirection.BEARISH_BIAS
        val primaryCand = when {
            isBullishDir -> ceCandidates.firstOrNull { it.isLiquid && it.moneyness != "OTM" }
                ?: ceCandidates.firstOrNull { it.isLiquid }
            isBearishDir -> peCandidates.firstOrNull { it.isLiquid && it.moneyness != "OTM" }
                ?: peCandidates.firstOrNull { it.isLiquid }
            else -> null
        }

        val isOiAlignedForDir = when {
            isBullishDir -> (pcr != null && pcr >= 1.05) ||
                dominantPeBuildup == OptionBuildupType.SHORT_BUILDUP ||
                dominantCeBuildup == OptionBuildupType.SHORT_COVERING
            isBearishDir -> (pcr != null && pcr <= 0.95) ||
                dominantCeBuildup == OptionBuildupType.SHORT_BUILDUP ||
                dominantPeBuildup == OptionBuildupType.SHORT_COVERING
            else -> false
        }

        val has3mClosed = snapshot3m != null &&
            snapshot3m.status == CandleSeriesStatus.LIVE_COMPLETE &&
            snapshot3m.lastClosedCandle != null &&
            !(snapshot3m.lastClosedCandle?.isIncomplete ?: true)
        val hasSpotVwapAligned = when {
            isBullishDir -> trend3mEval.aboveVwap == true || trend15mEval.aboveVwap == true
            isBearishDir -> trend3mEval.aboveVwap == false || trend15mEval.aboveVwap == false
            else -> false
        }
        val candleVolumePresent = primaryCand?.volume != null && (primaryCand.volume ?: 0L) > 0L

        val isScoreEligible = marketOpen && isSpotLive && isChainFresh && effectiveDataStatus == DataStatus.REST_SNAPSHOT
        val tradeScore = TradeQualityScoreEngine.calculateTradeQualityScore(
            isCeDirection = !isBearishDir,
            primaryTrend15m = trend15mEval.trend,
            isEmaAligned = if (isBullishDir) trend3mEval.trend == TimeframeTrend.BULLISH else if (isBearishDir) trend3mEval.trend == TimeframeTrend.BEARISH else false,
            isVwapAligned = hasSpotVwapAligned,
            pcr = pcr,
            isOiBullishOrBearish = isOiAlignedForDir,
            isVolumeAvailable = candleVolumePresent,
            isVolumeAboveAvg = false,
            isAtSupportOrResistance = maxPain != null && spotPrice != null,
            isConfirmedClose = has3mClosed,
            isDataFresh = isScoreEligible,
            dataStatus = effectiveDataStatus,
            allowFreshCompositeSnapshot = true
        )

        val blockingReasons = mutableListOf<String>()
        if (!marketOpen) {
            blockingReasons += "Exchange session is CLOSED — actionable live option buys are disabled."
        }
        if (!hasValidSpotPrice) {
            blockingReasons += "Underlying spot price is unavailable (requires valid positive spot LTP)."
        } else if (!isSpotLive) {
            blockingReasons += "Spot WebSocket feed is $spotDataStatus (requires LIVE spot ticks for entry triggers)."
        }
        if (!hasValidChainTs) {
            blockingReasons += "Upstox option chain snapshot timestamp is missing."
        } else if (!isChainFresh) {
            blockingReasons += "Upstox option chain snapshot is older than 120s (${chainAgeMs / 1000}s old)."
        }
        if (directionAssessment.direction == OptionMarketDirection.SIDEWAYS_RANGE_BOUND ||
            directionAssessment.direction == OptionMarketDirection.NO_CLEAR_DIRECTION
        ) {
            blockingReasons += "Market direction is ${directionAssessment.direction.labelEn} — no clean multi-factor directional edge."
        }
        if (snapshot3m == null) {
            blockingReasons += "Missing 3-minute spot candlestick series snapshot."
        } else if (!has3mClosed) {
            blockingReasons += "Awaiting confirmed completed 3-minute spot candle close."
        }
        if (primaryCand == null) {
            blockingReasons += "No liquid ATM/1-step-ITM option contract passed Bid-Ask spread (<=${MAX_BID_ASK_SPREAD_PCT}%) & LTP checks."
        }
        if (tradeScore.totalScore < 65) {
            blockingReasons += "Trade Quality Score ${tradeScore.totalScore}/100 is below 65 threshold."
        }

        val setupAction = if (blockingReasons.isEmpty() && primaryCand != null) {
            if (isBullishDir) OptionSetupAction.BUY_CE_CANDIDATE else OptionSetupAction.BUY_PE_CANDIDATE
        } else {
            OptionSetupAction.WAIT_NO_TRADE
        }

        val warnings = mutableListOf<String>()
        expiryThetaWarning?.let { warnings += it }
        if (prevOiPresentCount == 0) {
            warnings += "Previous OI (prev_oi) unavailable from API response — OI Δ & buildup marked unavailable instead of 0."
        }
        if (!hasExchangeGreeks) {
            warnings += "Exchange option Greeks partially unavailable for some strikes."
        }
        warnings += tradeScore.riskWarnings.take(2)
        warnings += "Advisory Analytics Only: Read-only decision support; no broker orders placed."

        val diagnostics = IndexOptionsDiagnostics(
            instrumentKey = instrumentKey,
            expiryDate = chainResult.expiryDate,
            apiStatus = chainResult.apiStatus.label,
            contractApiStatus = chainResult.contractApiStatus.label,
            strikeCount = chainResult.strikes.size,
            pcrAvailable = pcr != null,
            prevOiAvailableCount = prevOiPresentCount,
            exchangeGreeksAvailable = hasExchangeGreeks,
            lastFetchTimestampMs = chainResult.fetchedAtMs,
            spotDataStatus = spotDataStatus,
            dataStatus = effectiveDataStatus,
            suppressionReason = blockingReasons.firstOrNull()
        )

        return NiftyBankNiftyOptionsAnalysis(
            indexName = indexName,
            instrumentKey = instrumentKey,
            expiryDate = chainResult.expiryDate,
            availableExpiries = chainResult.availableExpiries,
            lotSize = chainResult.lotSize,
            spotPrice = spotPrice,
            atmStrike = atmStrike,
            pcr = pcr,
            maxPainStrike = maxPain,
            totalCallOi = callOiSumOrNull,
            totalPutOi = putOiSumOrNull,
            totalCallOiChange = derivSnap.callWritingChange,
            totalPutOiChange = derivSnap.putWritingChange,
            highestCallOiStrike = derivSnap.highestCallOiStrike,
            highestPutOiStrike = derivSnap.highestPutOiStrike,
            dominantCeBuildup = dominantCeBuildup,
            dominantPeBuildup = dominantPeBuildup,
            buildupSummary = buildupSummary,
            marketDirection = directionAssessment.direction,
            setupAction = setupAction,
            recommendedCandidate = if (setupAction != OptionSetupAction.WAIT_NO_TRADE) primaryCand else null,
            ceCandidates = ceCandidates,
            peCandidates = peCandidates,
            strikeRows = rows,
            tradeQualityScore = tradeScore,
            reasons = directionAssessment.reasons,
            warnings = warnings.distinct(),
            blockingReasons = blockingReasons,
            isExpiryDay = isExpiryDay,
            daysToExpiry = daysToExpiry,
            expiryThetaWarning = expiryThetaWarning,
            ivContextNote = ivContextNote,
            diagnostics = diagnostics,
            dataStatus = effectiveDataStatus,
            source = "Upstox V2 Option Chain + Live Spot (${spotDataStatus.labelEn})",
            lastUpdatedEpochMs = chainResult.fetchedAtMs
        )
    }

    private fun buildUnavailableAnalysis(
        indexName: String,
        instrumentKey: String,
        chainResult: UpstoxOptionChainResult?,
        spotPriceOverride: Double?,
        spotDataStatus: DataStatus,
        nowEpochMs: Long
    ): NiftyBankNiftyOptionsAnalysis {
        val reason = chainResult?.errorMessage
            ?: "Upstox Option Chain not synced yet (requires configured token or active network)."
        val zeroScore = TradeQualityScoreEngine.calculateTradeQualityScore(
            isCeDirection = true,
            primaryTrend15m = TimeframeTrend.SIDEWAYS,
            isEmaAligned = false,
            isVwapAligned = false,
            pcr = null,
            isOiBullishOrBearish = false,
            isVolumeAvailable = false,
            isVolumeAboveAvg = false,
            isAtSupportOrResistance = false,
            isConfirmedClose = false,
            isDataFresh = false,
            dataStatus = DataStatus.UNAVAILABLE
        )
        return NiftyBankNiftyOptionsAnalysis(
            indexName = indexName,
            instrumentKey = instrumentKey,
            expiryDate = chainResult?.expiryDate.orEmpty(),
            availableExpiries = chainResult?.availableExpiries.orEmpty(),
            lotSize = chainResult?.lotSize,
            spotPrice = spotPriceOverride,
            atmStrike = null,
            pcr = null,
            maxPainStrike = null,
            totalCallOi = null,
            totalPutOi = null,
            totalCallOiChange = null,
            totalPutOiChange = null,
            highestCallOiStrike = null,
            highestPutOiStrike = null,
            dominantCeBuildup = OptionBuildupType.NEUTRAL,
            dominantPeBuildup = OptionBuildupType.NEUTRAL,
            buildupSummary = "OI buildup unavailable — Option Chain feed not loaded.",
            marketDirection = OptionMarketDirection.NO_CLEAR_DIRECTION,
            setupAction = OptionSetupAction.WAIT_NO_TRADE,
            recommendedCandidate = null,
            ceCandidates = emptyList(),
            peCandidates = emptyList(),
            strikeRows = emptyList(),
            tradeQualityScore = zeroScore,
            reasons = listOf(reason),
            warnings = listOf("Zero option premiums, OI, or Greeks fabricated while Upstox Option Chain is unavailable."),
            blockingReasons = listOf(reason),
            isExpiryDay = false,
            daysToExpiry = null,
            expiryThetaWarning = null,
            ivContextNote = "IV unavailable (awaiting Upstox Option Chain).",
            diagnostics = IndexOptionsDiagnostics(
                instrumentKey = instrumentKey,
                expiryDate = chainResult?.expiryDate.orEmpty(),
                apiStatus = chainResult?.apiStatus?.label ?: UpstoxOptionApiStatus.EMPTY.label,
                contractApiStatus = chainResult?.contractApiStatus?.label ?: UpstoxOptionApiStatus.EMPTY.label,
                strikeCount = 0,
                pcrAvailable = false,
                prevOiAvailableCount = 0,
                exchangeGreeksAvailable = false,
                lastFetchTimestampMs = chainResult?.fetchedAtMs ?: nowEpochMs,
                spotDataStatus = spotDataStatus,
                dataStatus = DataStatus.UNAVAILABLE,
                suppressionReason = reason
            ),
            dataStatus = DataStatus.UNAVAILABLE,
            source = "Upstox V2 Option Chain",
            lastUpdatedEpochMs = chainResult?.fetchedAtMs ?: nowEpochMs
        )
    }

    private data class TimeframeTrendEval(
        val trend: TimeframeTrend,
        val aboveVwap: Boolean?,
        val rsi14: Double?
    )

    private fun evaluateTimeframeTrend(snapshot: AggregatedTimeframeSnapshot?): TimeframeTrendEval {
        if (snapshot == null || snapshot.completedCandles.size < 25) {
            return TimeframeTrendEval(TimeframeTrend.SIDEWAYS, null, null)
        }
        val bars = snapshot.completedCandles.map { it.toOhlcvBar() }
        val closes = bars.map { it.close }
        val ema9 = TechnicalIndicatorEngine.calculateEmaSeries(closes, 9).lastOrNull()?.takeIf { !it.isNaN() }
        val ema21 = TechnicalIndicatorEngine.calculateEmaSeries(closes, 21).lastOrNull()?.takeIf { !it.isNaN() }
        val rsi = TechnicalIndicatorEngine.calculateRsi(closes, 14)
        val macd = TechnicalIndicatorEngine.calculateMacd(closes)
        val vwap = TechnicalIndicatorEngine.calculateVwap(bars)
        val lastClose = closes.last()
        val aboveVwap = vwap?.let { lastClose > it }

        val trend = when {
            ema9 != null && ema21 != null && ema9 > ema21 &&
                (macd == null || macd.histogram >= 0.0) &&
                (aboveVwap == null || aboveVwap) -> TimeframeTrend.BULLISH
            ema9 != null && ema21 != null && ema9 < ema21 &&
                (macd == null || macd.histogram <= 0.0) &&
                (aboveVwap == null || !aboveVwap) -> TimeframeTrend.BEARISH
            else -> TimeframeTrend.SIDEWAYS
        }
        return TimeframeTrendEval(trend, aboveVwap, rsi)
    }

    private data class MultiFactorDirection(
        val direction: OptionMarketDirection,
        val reasons: List<String>
    )

    /**
     * Strict multi-factor Market Direction:
     * Never trusts PCR alone or Max Pain alone. Combines Spot 15m/3m structure + VWAP + OI buildup + PCR + Max Pain.
     */
    private fun determineMultiFactorDirection(
        spotPrice: Double?,
        trend15m: TimeframeTrendEval,
        trend3m: TimeframeTrendEval,
        pcr: Double?,
        maxPain: Double?,
        dominantCeBuildup: OptionBuildupType,
        dominantPeBuildup: OptionBuildupType,
        callWriting: Long?,
        putWriting: Long?,
        isMarketOpen: Boolean,
        isChainFresh: Boolean
    ): MultiFactorDirection {
        val reasons = mutableListOf<String>()
        var bullPoints = 0
        var bearPoints = 0

        // Factor 1: Underlying 15m trend + VWAP (primary directional anchor)
        if (trend15m.trend == TimeframeTrend.BULLISH) {
            bullPoints += 2
            reasons += "15m underlying trend is BULLISH (EMA 9 > EMA 21)."
        } else if (trend15m.trend == TimeframeTrend.BEARISH) {
            bearPoints += 2
            reasons += "15m underlying trend is BEARISH (EMA 9 < EMA 21)."
        }

        // Factor 2: Underlying 3m entry momentum
        if (trend3m.trend == TimeframeTrend.BULLISH) {
            bullPoints += 1
            reasons += "3m underlying momentum confirms upward structure."
        } else if (trend3m.trend == TimeframeTrend.BEARISH) {
            bearPoints += 1
            reasons += "3m underlying momentum confirms downward structure."
        }

        // Factor 3: OI Buildup & Writing Dominance (supporting, never solo trigger)
        val peShortBuildup = dominantPeBuildup == OptionBuildupType.SHORT_BUILDUP
        val ceShortCovering = dominantCeBuildup == OptionBuildupType.SHORT_COVERING
        val ceShortBuildup = dominantCeBuildup == OptionBuildupType.SHORT_BUILDUP
        val peShortCovering = dominantPeBuildup == OptionBuildupType.SHORT_COVERING
        if (peShortBuildup || ceShortCovering) {
            bullPoints += 1
            reasons += "ATM OI buildup supports upside (${dominantPeBuildup.labelEn} on PE / ${dominantCeBuildup.labelEn} on CE)."
        }
        if (ceShortBuildup || peShortCovering) {
            bearPoints += 1
            reasons += "ATM OI buildup warns of resistance (${dominantCeBuildup.labelEn} on CE / ${dominantPeBuildup.labelEn} on PE)."
        }
        if (putWriting != null && callWriting != null) {
            if (putWriting > callWriting * 1.25 && putWriting > 0L) {
                bullPoints += 1
                reasons += "Put writers adding heavier OI than Call writers."
            } else if (callWriting > putWriting * 1.25 && callWriting > 0L) {
                bearPoints += 1
                reasons += "Call writers adding heavier OI than Put writers."
            }
        }

        // Factor 4: PCR + Max Pain as secondary confluence ONLY (never solo)
        if (pcr != null) {
            if (pcr >= 1.15) {
                bullPoints += 1
                reasons += "PCR ${String.format(Locale.US, "%.2f", pcr)} indicates Put support (used strictly as secondary filter)."
            } else if (pcr <= 0.85) {
                bearPoints += 1
                reasons += "PCR ${String.format(Locale.US, "%.2f", pcr)} indicates Call resistance (used strictly as secondary filter)."
            } else {
                reasons += "PCR ${String.format(Locale.US, "%.2f", pcr)} is neutral (0.85–1.15)."
            }
        }
        if (maxPain != null && spotPrice != null) {
            reasons += "Spot ${fmt0(spotPrice)} vs Max Pain ${fmt0(maxPain)} (expiry gravity reference only)."
        }

        if (!isMarketOpen || !isChainFresh) {
            return MultiFactorDirection(
                direction = OptionMarketDirection.NO_CLEAR_DIRECTION,
                reasons = reasons + "Session closed or chain snapshot stale — direction withheld."
            )
        }

        // Strict guard: PCR/OI alone without underlying 15m/3m directional confirmation MUST NOT emit Bullish/Bearish Bias
        val hasUnderlyingBull = trend15m.trend == TimeframeTrend.BULLISH || trend3m.trend == TimeframeTrend.BULLISH
        val hasUnderlyingBear = trend15m.trend == TimeframeTrend.BEARISH || trend3m.trend == TimeframeTrend.BEARISH

        val dir = when {
            bullPoints >= 3 && hasUnderlyingBull && bearPoints <= 1 -> OptionMarketDirection.BULLISH_BIAS
            bearPoints >= 3 && hasUnderlyingBear && bullPoints <= 1 -> OptionMarketDirection.BEARISH_BIAS
            bullPoints >= 1 && bearPoints >= 1 -> OptionMarketDirection.SIDEWAYS_RANGE_BOUND
            else -> OptionMarketDirection.NO_CLEAR_DIRECTION
        }
        return MultiFactorDirection(dir, reasons)
    }

    private fun computeDominantBuildup(legs: List<UpstoxOptionLegData>): OptionBuildupType {
        val counts = HashMap<OptionBuildupType, Long>()
        legs.forEach { leg ->
            val pChg = leg.priceChange
            val oiChg = leg.changeInOi
            if (pChg != null && oiChg != null) {
                val type = AdvancedOptionsIntelligenceEngine.classifyBuildup(pChg, oiChg)
                if (type != OptionBuildupType.NEUTRAL) {
                    counts[type] = (counts[type] ?: 0L) + abs(oiChg).coerceAtLeast(1L)
                }
            }
        }
        return counts.maxByOrNull { it.value }?.key ?: OptionBuildupType.NEUTRAL
    }

    private fun buildBuildupSummary(
        ceBuildup: OptionBuildupType,
        peBuildup: OptionBuildupType,
        callWriting: Long?,
        putWriting: Long?
    ): String {
        if (ceBuildup == OptionBuildupType.NEUTRAL && peBuildup == OptionBuildupType.NEUTRAL && callWriting == null && putWriting == null) {
            return "ATM OI buildup neutral or prev_oi unavailable."
        }
        return "CE ATM: ${ceBuildup.labelEn} | PE ATM: ${peBuildup.labelEn}"
    }

    private fun buildSideCandidates(
        side: String,
        indexName: String,
        underlyingKey: String,
        lotSize: Int?,
        dataStatus: DataStatus,
        exchangeTimestampMs: Long,
        isMasterVerified: Boolean,
        strikes: List<UpstoxOptionStrikeEntry>,
        atmIndex: Int,
        atmStrike: Double,
        expiryDate: String,
        spotPrice: Double?,
        isExpiryDay: Boolean
    ): List<OptionContractCandidate> {
        val indicesRange = ((atmIndex - 2).coerceAtLeast(0)..(atmIndex + 2).coerceAtMost(strikes.lastIndex))
        val candidates = mutableListOf<OptionContractCandidate>()
        for (i in indicesRange) {
            val s = strikes[i]
            val leg = if (side == "CE") s.callOption else s.putOption
            val ltp = leg?.ltp ?: continue
            if (!ltp.isFinite() || ltp <= 0.0) continue

            val moneyness = when {
                abs(s.strikePrice - atmStrike) < 1e-4 -> "ATM"
                side == "CE" && s.strikePrice < atmStrike -> "ITM"
                side == "PE" && s.strikePrice > atmStrike -> "ITM"
                else -> "OTM"
            }

            // On expiry day, filter out far OTM traps to avoid gamma/theta erosion
            if (isExpiryDay && moneyness == "OTM" && abs(i - atmIndex) > 1) continue

            val spreadPct = com.example.domain.config.OptionTradingCostConfig.computeSpreadPctFromBidAsk(
                bid = leg.bidPrice,
                ask = leg.askPrice
            )

            val hasValidQuotes = spreadPct != null
            val hasLiquidity = ((leg.oi ?: 0L) > 0L || (leg.volume ?: 0L) > 0L) &&
                hasValidQuotes &&
                spreadPct <= MAX_BID_ASK_SPREAD_PCT
            val liquidityNote = when {
                !hasValidQuotes -> "Missing or invalid Bid/Ask quote (fail-closed)"
                spreadPct > MAX_BID_ASK_SPREAD_PCT ->
                    "Wide Bid-Ask spread ${String.format(Locale.US, "%.2f%%", spreadPct)} (Illiquid)"
                (leg.oi ?: 0L) == 0L && (leg.volume ?: 0L) == 0L ->
                    "Zero reported volume & OI"
                else ->
                    "Liquid (Spread ${String.format(Locale.US, "%.2f%%", spreadPct)})"
            }

            // Option premium risk-managed levels anchored strictly to ask price when valid
            val entryAnchor = if (hasValidQuotes && leg.askPrice != null && leg.askPrice > 0.0) leg.askPrice else null
            val stopPct = if (isExpiryDay) 0.22 else 0.16
            val tickSize = 0.05
            val stopLoss: Double?
            val target1: Double?
            val target2: Double?
            val entryLow: Double?
            val entryHigh: Double?
            val rrLabel: String
            if (entryAnchor != null) {
                val roundedEntry = com.example.domain.config.OptionTradingCostConfig.roundToTick(entryAnchor, tickSize)
                val riskPts = max(roundedEntry * stopPct, 2.0)
                val sl = com.example.domain.config.OptionTradingCostConfig.roundToTick((roundedEntry - riskPts).coerceAtLeast(tickSize), tickSize)
                val effectiveRisk = (roundedEntry - sl).coerceAtLeast(tickSize)
                val t1 = com.example.domain.config.OptionTradingCostConfig.roundToTick(roundedEntry + effectiveRisk * 1.8, tickSize)
                val t2 = com.example.domain.config.OptionTradingCostConfig.roundToTick(roundedEntry + effectiveRisk * 2.5, tickSize)
                val rr1 = (t1 - roundedEntry) / effectiveRisk
                val rr2 = (t2 - roundedEntry) / effectiveRisk
                entryLow = roundedEntry
                entryHigh = roundedEntry
                stopLoss = sl
                target1 = t1
                target2 = t2
                rrLabel = String.format(Locale.US, "1:%.2f (T1) / 1:%.2f (T2)", rr1, rr2)
            } else {
                entryLow = null
                entryHigh = null
                stopLoss = null
                target1 = null
                target2 = null
                rrLabel = "N/A (bid/ask missing)"
            }

            val changePct = if (leg.closePrice != null && leg.closePrice > 0.0 && leg.priceChange != null) {
                (leg.priceChange / leg.closePrice) * 100.0
            } else null

            val buildup = if (leg.priceChange != null && leg.changeInOi != null) {
                AdvancedOptionsIntelligenceEngine.classifyBuildup(leg.priceChange, leg.changeInOi)
            } else OptionBuildupType.NEUTRAL

            val invalidation = when {
                stopLoss == null -> "Blocked: valid Bid/Ask quote unavailable"
                spotPrice != null -> {
                    val spotBuffer = max(spotPrice * 0.0025, 25.0)
                    val spotStop = if (side == "CE") spotPrice - spotBuffer else spotPrice + spotBuffer
                    "Exit if Spot breaks ${fmt0(spotStop)} or option SL ₹${fmt2(stopLoss)}"
                }
                else -> "Exit if option closes below ₹${fmt2(stopLoss)}"
            }

            val shortIndex = when {
                indexName.contains("SENSEX", ignoreCase = true) -> "SENSEX"
                indexName.contains("BANK", ignoreCase = true) -> "BANKNIFTY"
                else -> "NIFTY"
            }
            candidates += OptionContractCandidate(
                side = side,
                instrumentKey = leg.instrumentKey,
                tradingLabel = "$shortIndex ${fmt0(s.strikePrice)} $side ($expiryDate)",
                strikePrice = s.strikePrice,
                expiryDate = expiryDate,
                moneyness = moneyness,
                ltp = ltp,
                prevClose = leg.closePrice,
                changePct = changePct,
                oi = leg.oi,
                prevOi = leg.prevOi,
                changeInOi = leg.changeInOi,
                volume = leg.volume,
                iv = leg.iv,
                bid = leg.bidPrice,
                ask = leg.askPrice,
                bidQty = leg.bidQty,
                askQty = leg.askQty,
                spreadPct = spreadPct,
                buildup = buildup,
                delta = leg.delta,
                gamma = leg.gamma,
                theta = leg.theta,
                vega = leg.vega,
                isLiquid = hasLiquidity,
                liquidityNote = liquidityNote,
                entryZoneLow = entryLow,
                entryZoneHigh = entryHigh,
                stopLoss = stopLoss,
                target1 = target1,
                target2 = target2,
                riskRewardRatio = rrLabel,
                invalidationLevel = invalidation,
                underlyingKey = underlyingKey,
                lotSize = lotSize,
                tickSize = tickSize,
                exchangeTimestampMs = exchangeTimestampMs,
                dataStatus = dataStatus,
                isMasterVerified = isMasterVerified
            )
        }
        return candidates.sortedWith(
            compareByDescending<OptionContractCandidate> { it.isLiquid }
                .thenBy { if (it.moneyness == "ATM") 0 else if (it.moneyness == "ITM") 1 else 2 }
                .thenBy { abs(it.strikePrice - atmStrike) }
        )
    }

    private fun computeDaysToExpiry(expiryDate: String, nowMs: Long): Double? {
        if (expiryDate.isBlank()) return null
        return try {
            val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("Asia/Kolkata")
            }
            val expiryClose = fmt.parse("$expiryDate 15:30") ?: return null
            ((expiryClose.time - nowMs).toDouble() / (24.0 * 3600.0 * 1000.0)).coerceAtLeast(0.0)
        } catch (_: Exception) {
            null
        }
    }

    private fun roundTick(value: Double): Double {
        return round(value * 20.0) / 20.0
    }

    private fun fmt0(v: Double) = String.format(Locale.US, "%,.0f", v).replace(",", "")
    private fun fmt2(v: Double) = String.format(Locale.US, "%.2f", v)
}
