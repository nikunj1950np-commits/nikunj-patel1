package com.example.domain.engine

import com.example.domain.model.BreakoutFilterType
import com.example.domain.model.BreakoutScannerItem
import com.example.domain.model.CommandCenterSnapshot
import com.example.domain.model.CommandCenterStatus
import com.example.domain.model.ConfirmationCheckItem
import com.example.domain.model.DataStatus
import com.example.domain.model.DerivativesChainSnapshot
import com.example.domain.model.EconomicCalendarEvent
import com.example.domain.model.EconomicImpactLevel
import com.example.domain.model.FactorImpact
import com.example.domain.model.FiiDiiFlowData
import com.example.domain.model.IndexQuote
import com.example.domain.model.MacroQuote
import com.example.domain.model.MarketBreadthSummary
import com.example.domain.model.MarketDecisionSnapshot
import com.example.domain.model.MarketUniverse
import com.example.domain.model.NewsCountry
import com.example.domain.model.NewsSentiment
import com.example.domain.model.OfficialNewsItem
import com.example.domain.model.OptionBuildupType
import com.example.domain.model.OptionDecisionAction
import com.example.domain.model.SectorMetrics
import com.example.domain.model.SectorRelativeStrengthItem
import com.example.domain.model.SectorRotationIntelligence
import com.example.domain.model.SmartAlertItem
import com.example.domain.model.SmartAlertRuleType
import com.example.domain.model.StockQuote
import com.example.domain.model.StopLossCalcResult
import com.example.domain.model.StrategyPerformanceStat
import com.example.domain.model.TrackingDimension
import com.example.domain.model.TradeConfirmationResult
import com.example.domain.model.TradeConfirmationStage
import com.example.domain.model.TradingJournalAnalytics
import com.example.domain.model.TradingJournalItem
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.floor

/**
 * Pure Kotlin quantitative & analytical engine powering GLOBALMARKET IQ Modules 11–19:
 * - Module 11: 3-Stage AI Trade Confirmation Engine (WAIT / SETUP FORMING / CONFIRMED)
 * - Module 12: Options Chain Buildup Classifier (Long/Short Buildup, Unwinding, Covering)
 * - Module 13: Live Breakout & Breakdown Scanner across tracked NSE universe
 * - Module 14: Sector Rotation Relative Strength vs NIFTY 50 & Top/Bottom 3 AI Reasoning
 * - Module 15: Smart Stop Loss, Target & Position Sizing Calculator using real volatility/levels
 * - Module 16: Economic Calendar & News Impact AI (RBI, Fed, CPI, GDP, Jobs, Govt, Earnings)
 * - Module 17: AI Trading Journal Analytics, Max Drawdown & Repeated Mistake Detector
 * - Module 18: Smart Price & Technical Alert Evaluator with duplicate-alert cooldown guard
 * - Module 19: Unified Intraday AI Market Command Center Aggregator
 */
object IntradaySuiteEngine {

    // =========================================================================
    // MODULE 11: 3-Stage AI Trade Confirmation Engine
    // =========================================================================

    fun computeTradeConfirmations(
        indices: Map<String, IndexQuote>,
        indexDailyBars: Map<String, List<OhlcvBar>>,
        macroQuotes: List<MacroQuote>,
        niftyDerivatives: DerivativesChainSnapshot?,
        bankNiftyDerivatives: DerivativesChainSnapshot?,
        breadthByUniverse: Map<MarketUniverse, MarketBreadthSummary>,
        nowEpochMs: Long = System.currentTimeMillis()
    ): List<TradeConfirmationResult> {
        val vix = macroQuotes.firstOrNull { it.id == "INDIAVIX" }
        val bankNiftyInScope = com.example.domain.config.FeatureFlags.bankNiftyOptionsEnabled
        return buildList {
            add(evaluateInstrumentConfirmation(
                instrument = "NIFTY 50",
                quote = indices["^NSEI"],
                bars = indexDailyBars["^NSEI"].orEmpty(),
                derivatives = niftyDerivatives,
                breadth = breadthByUniverse[MarketUniverse.NIFTY_50],
                vix = vix,
                nowEpochMs = nowEpochMs
            ))
            // BANK NIFTY is out of blueprint scope; it is computed only when the feature flag is on.
            if (bankNiftyInScope) {
                add(evaluateInstrumentConfirmation(
                    instrument = "BANK NIFTY",
                    quote = indices["^NSEBANK"],
                    bars = indexDailyBars["^NSEBANK"].orEmpty(),
                    derivatives = bankNiftyDerivatives,
                    breadth = breadthByUniverse[MarketUniverse.BANK_NIFTY],
                    vix = vix,
                    nowEpochMs = nowEpochMs
                ))
            }
            add(evaluateInstrumentConfirmation(
                instrument = "SENSEX",
                quote = indices["^BSESN"],
                bars = indexDailyBars["^BSESN"].orEmpty(),
                derivatives = null,
                breadth = breadthByUniverse[MarketUniverse.SENSEX_30],
                vix = vix,
                nowEpochMs = nowEpochMs
            ))
        }
    }

    private fun evaluateInstrumentConfirmation(
        instrument: String,
        quote: IndexQuote?,
        bars: List<OhlcvBar>,
        derivatives: DerivativesChainSnapshot?,
        breadth: MarketBreadthSummary?,
        vix: MacroQuote?,
        nowEpochMs: Long
    ): TradeConfirmationResult {
        val spot = quote?.price
        val status = quote?.dataStatus ?: DataStatus.UNAVAILABLE
        val dataTs = quote?.lastUpdatedEpochMs ?: 0L
        val closes = bars.map { it.close }
        val ema9 = TechnicalIndicatorEngine.calculateEma(closes, 9)
        val ema21 = TechnicalIndicatorEngine.calculateEma(closes, 21)
        val rsi14 = TechnicalIndicatorEngine.calculateRsi(closes, 14)
        val macd = TechnicalIndicatorEngine.calculateMacd(closes)
        val vwap = TechnicalIndicatorEngine.calculateVwap(bars.takeLast(5))
            ?: bars.lastOrNull()?.let { (it.high + it.low + it.close) / 3.0 }
        val (supports, resistances) = MarketDecisionEngine.computeSupportResistanceLevels(bars, spot)
        val lastBar = bars.lastOrNull()
        val prevVolAvg = bars.dropLast(1).map { it.volume }.filter { it > 0L }.takeLast(20)
            .takeIf { it.isNotEmpty() }?.average()
        val rvol = if (lastBar != null && lastBar.volume > 0L && prevVolAvg != null && prevVolAvg > 0.0) {
            lastBar.volume.toDouble() / prevVolAvg
        } else null

        val checks = mutableListOf<ConfirmationCheckItem>()

        // 1. EMA 9/21 Crossover / Alignment
        val emaBias = when {
            ema9 == null || ema21 == null -> FactorImpact.NEUTRAL
            ema9 > ema21 -> FactorImpact.POSITIVE
            ema9 < ema21 -> FactorImpact.NEGATIVE
            else -> FactorImpact.NEUTRAL
        }
        checks += ConfirmationCheckItem(
            id = "EMA", label = "EMA 9 / 21",
            valueText = if (ema9 != null && ema21 != null) "${fmt0(ema9)} vs ${fmt0(ema21)}" else "N/A",
            bias = emaBias, passed = emaBias != FactorImpact.NEUTRAL
        )

        // 2. VWAP Alignment
        val vwapBias = when {
            spot == null || vwap == null -> FactorImpact.NEUTRAL
            spot > vwap -> FactorImpact.POSITIVE
            spot < vwap -> FactorImpact.NEGATIVE
            else -> FactorImpact.NEUTRAL
        }
        checks += ConfirmationCheckItem(
            id = "VWAP", label = "VWAP / Anchor",
            valueText = vwap?.let { fmt0(it) } ?: "N/A",
            bias = vwapBias, passed = vwapBias != FactorImpact.NEUTRAL
        )

        // 3. RSI 14 Momentum
        val rsiBias = when {
            rsi14 == null -> FactorImpact.NEUTRAL
            rsi14 in 55.0..78.0 -> FactorImpact.POSITIVE
            rsi14 in 22.0..45.0 -> FactorImpact.NEGATIVE
            else -> FactorImpact.NEUTRAL
        }
        checks += ConfirmationCheckItem(
            id = "RSI", label = "RSI 14",
            valueText = rsi14?.let { fmt1(it) } ?: "N/A",
            bias = rsiBias, passed = rsiBias != FactorImpact.NEUTRAL
        )

        // 4. MACD Momentum
        val macdBias = when {
            macd == null -> FactorImpact.NEUTRAL
            macd.histogram > 0.0 && macd.macd > macd.signal -> FactorImpact.POSITIVE
            macd.histogram < 0.0 && macd.macd < macd.signal -> FactorImpact.NEGATIVE
            else -> FactorImpact.NEUTRAL
        }
        checks += ConfirmationCheckItem(
            id = "MACD", label = "MACD (12,26,9)",
            valueText = macd?.let { "Hist ${fmtSigned(it.histogram)}" } ?: "N/A",
            bias = macdBias, passed = macdBias != FactorImpact.NEUTRAL
        )

        // 5. Candle Closing Confirmation
        val candleBias = when {
            lastBar == null -> FactorImpact.NEUTRAL
            lastBar.close > lastBar.open && (quote?.changePercent ?: 0.0) > 0.15 -> FactorImpact.POSITIVE
            lastBar.close < lastBar.open && (quote?.changePercent ?: 0.0) < -0.15 -> FactorImpact.NEGATIVE
            else -> FactorImpact.NEUTRAL
        }
        checks += ConfirmationCheckItem(
            id = "CANDLE", label = "Candle Close",
            valueText = quote?.changePercent?.let { fmtSignedPct(it) } ?: "N/A",
            bias = candleBias, passed = candleBias != FactorImpact.NEUTRAL
        )

        // 6. Volume Breakout (or Strong Breadth Participation if index volume is 0)
        val volBias = when {
            rvol != null && rvol >= 1.25 && candleBias == FactorImpact.POSITIVE -> FactorImpact.POSITIVE
            rvol != null && rvol >= 1.25 && candleBias == FactorImpact.NEGATIVE -> FactorImpact.NEGATIVE
            breadth != null && breadth.trackedCount > 0 && breadth.advancingPct >= 62.0 -> FactorImpact.POSITIVE
            breadth != null && breadth.trackedCount > 0 && breadth.decliningPct >= 62.0 -> FactorImpact.NEGATIVE
            else -> FactorImpact.NEUTRAL
        }
        checks += ConfirmationCheckItem(
            id = "VOLUME", label = "Volume / Flow",
            valueText = rvol?.let { "${fmt2(it)}x avg" } ?: (breadth?.let { "${fmt0(it.advancingPct)}% UP" } ?: "N/A"),
            bias = volBias, passed = volBias != FactorImpact.NEUTRAL
        )

        // 7. Support / Resistance Structure
        val srBias = when {
            spot == null || supports.isEmpty() || resistances.isEmpty() -> FactorImpact.NEUTRAL
            spot >= resistances.first() * 0.996 -> FactorImpact.POSITIVE
            spot <= supports.first() * 1.004 -> FactorImpact.NEGATIVE
            spot > supports.first() && (quote?.changePercent ?: 0.0) > 0.25 -> FactorImpact.POSITIVE
            spot < resistances.first() && (quote?.changePercent ?: 0.0) < -0.25 -> FactorImpact.NEGATIVE
            else -> FactorImpact.NEUTRAL
        }
        checks += ConfirmationCheckItem(
            id = "SR", label = "Support / Res",
            valueText = if (supports.isNotEmpty() && resistances.isNotEmpty()) {
                "S ${fmt0(supports.first())} / R ${fmt0(resistances.first())}"
            } else "N/A",
            bias = srBias, passed = srBias != FactorImpact.NEUTRAL
        )

        // 8. Options OI / PCR (strictly fresh LIVE intraday derivatives only)
        val validDerivatives = validatedLiveDerivatives(derivatives, nowEpochMs)
        val pcr = validDerivatives?.pcr
        val oiBias = when {
            pcr == null -> FactorImpact.NEUTRAL
            pcr >= 1.05 -> FactorImpact.POSITIVE
            pcr <= 0.85 -> FactorImpact.NEGATIVE
            else -> FactorImpact.NEUTRAL
        }
        checks += ConfirmationCheckItem(
            id = "OI", label = "Options OI / PCR",
            valueText = pcr?.let { "PCR ${fmt2(it)}" } ?: "DATA NOT AVAILABLE",
            bias = oiBias, passed = oiBias != FactorImpact.NEUTRAL
        )

        // 9. Market Breadth
        // Same availability rule as Factor 9: withheld breadth (coverage below threshold, UNAVAILABLE or STALE)
        // must not vote in the confirmation matrix.
        val breadthUsable = breadth != null && breadth.trackedCount > 0 &&
            breadth.dataStatus != DataStatus.UNAVAILABLE && breadth.dataStatus != DataStatus.STALE
        val breadthBias = when {
            !breadthUsable -> FactorImpact.NEUTRAL
            breadth.advancingPct >= 58.0 -> FactorImpact.POSITIVE
            breadth.decliningPct >= 58.0 -> FactorImpact.NEGATIVE
            else -> FactorImpact.NEUTRAL
        }
        checks += ConfirmationCheckItem(
            id = "BREADTH", label = "Market Breadth",
            valueText = when {
                breadth == null || breadth.trackedCount == 0 -> "N/A"
                breadthUsable -> "${breadth.advancing}↑ / ${breadth.declining}↓ (${breadth.trackedCount}/${breadth.officialCount} tracked)"
                else -> "Coverage ${breadth.trackedCount}/${breadth.officialCount} — withheld"
            },
            bias = breadthBias, passed = breadthBias != FactorImpact.NEUTRAL
        )

        // 10. India VIX Regime (calm/cooling favors clean trend; spike > 20 flags caution)
        val vixVal = vix?.price
        val vixChg = vix?.changePercent
        val vixSafe = vixVal != null && vixVal < 20.0
        val vixBias = when {
            vixVal == null -> FactorImpact.NEUTRAL
            vixVal < 16.0 && (vixChg ?: 0.0) <= 2.0 -> FactorImpact.POSITIVE
            vixVal >= 19.0 || (vixChg ?: 0.0) >= 6.0 -> FactorImpact.NEGATIVE
            else -> FactorImpact.NEUTRAL
        }
        checks += ConfirmationCheckItem(
            id = "VIX", label = "India VIX",
            valueText = vixVal?.let { "${fmt2(it)} (${fmtSignedPct(vixChg)})" } ?: "N/A",
            bias = vixBias, passed = vixSafe
        )

        val bullVotes = checks.count { it.bias == FactorImpact.POSITIVE }
        val bearVotes = checks.count { it.bias == FactorImpact.NEGATIVE }
        val coreBull = emaBias == FactorImpact.POSITIVE && rsiBias == FactorImpact.POSITIVE && macdBias == FactorImpact.POSITIVE
        val coreBear = emaBias == FactorImpact.NEGATIVE && rsiBias == FactorImpact.NEGATIVE && macdBias == FactorImpact.NEGATIVE

        val dataValidation = MarketSessionEngine.validateIntradayData(status, dataTs, nowEpochMs)
        val isFreshLive = dataValidation.isValid
        val isHardBlocked = spot == null ||
            dataValidation.failure == MarketSessionEngine.DataFreshnessFailure.UNAVAILABLE ||
            dataValidation.failure == MarketSessionEngine.DataFreshnessFailure.MISSING_TIMESTAMP ||
            dataValidation.failure == MarketSessionEngine.DataFreshnessFailure.FUTURE_TIMESTAMP

        // Never confirm on a single indicator OR on delayed/stale/unavailable/invalid-timestamp feeds
        val stage: TradeConfirmationStage
        val action: OptionDecisionAction
        val passedCount: Int

        when {
            isHardBlocked -> {
                stage = TradeConfirmationStage.WAIT
                action = OptionDecisionAction.WAIT
                passedCount = 0
            }
            isFreshLive && coreBull && bullVotes >= 6 && bearVotes <= 1 && vixSafe -> {
                stage = TradeConfirmationStage.CONFIRMED
                action = OptionDecisionAction.BUY_CE
                passedCount = bullVotes
            }
            isFreshLive && coreBear && bearVotes >= 6 && bullVotes <= 1 -> {
                stage = TradeConfirmationStage.CONFIRMED
                action = OptionDecisionAction.BUY_PE
                passedCount = bearVotes
            }
            (bullVotes >= 4 && bullVotes > bearVotes + 1) || (bearVotes >= 4 && bearVotes > bullVotes + 1) -> {
                // Multi-indicator alignment forming, OR delayed/EOD/stale feed preventing LIVE confirmation
                stage = TradeConfirmationStage.SETUP_FORMING
                action = OptionDecisionAction.WAIT
                passedCount = maxOf(bullVotes, bearVotes)
            }
            else -> {
                stage = TradeConfirmationStage.WAIT
                action = OptionDecisionAction.WAIT
                passedCount = maxOf(bullVotes, bearVotes)
            }
        }

        val atr = bars.takeLast(14).map { it.high - it.low }.takeIf { it.isNotEmpty() }?.average()
            ?: ((spot ?: 0.0) * 0.008)
        val slDist = (atr * 0.65).coerceAtLeast((spot ?: 0.0) * 0.0035)

        var entryLow: Double? = null
        var entryHigh: Double? = null
        var stopLoss: Double? = null
        var target1: Double? = null
        var target2: Double? = null
        var rr = "—"

        if (spot != null && stage == TradeConfirmationStage.CONFIRMED) {
            entryLow = spot - slDist * 0.15
            entryHigh = spot + slDist * 0.15
            if (action == OptionDecisionAction.BUY_CE) {
                stopLoss = spot - slDist
                target1 = spot + slDist * 1.5
                target2 = spot + slDist * 2.5
            } else {
                stopLoss = spot + slDist
                target1 = spot - slDist * 1.5
                target2 = spot - slDist * 2.5
            }
            rr = "1 : 2.0"
        }

        val (summaryEn, summaryHi) = when (stage) {
            TradeConfirmationStage.CONFIRMED -> {
                "${action.labelEn} CONFIRMED ($passedCount/10 factors aligned on LIVE feed). Verify live option premium & spread before execution." to
                    "${action.labelHi} कन्फर्म ($passedCount/10 कारक लाइव डेटा पर मेल खाते हैं)।"
            }
            TradeConfirmationStage.SETUP_FORMING -> {
                val sideHint = trendSideHint(emaBias, macdBias, vwapBias)
                val delayNote = if (!isFreshLive) {
                    " Blocked: ${dataValidation.failureReasonEn ?: status.labelEn} — LIVE feed (≤15 min) required before entry."
                } else {
                    " Awaiting remaining confluence checks."
                }
                "${if (sideHint == "Mixed") "Mixed trend" else "$sideHint trend"} — SETUP FORMING ($passedCount/10 factors aligned).$delayNote Action remains WAIT." to
                    "सेटअप बन रहा है ($passedCount/10 कारक)। ${dataValidation.failureReasonHi ?: "पूरी लाइव पुष्टि"} तक WAIT करें।"
            }
            TradeConfirmationStage.WAIT -> {
                val blockPrefix = if (!isFreshLive) "${dataValidation.failureReasonEn ?: "LIVE DATA REQUIRED"} — " else ""
                "WAIT — ${blockPrefix}No multi-indicator live edge ($bullVotes bullish vs $bearVotes bearish). Single-indicator or non-LIVE entries are blocked." to
                    "WAIT — ${dataValidation.failureReasonHi ?: "पर्याप्त मल्टी-इंडिकेटर पुष्टि नहीं"}। अभी ट्रेड से बचें।"
            }
        }

        return TradeConfirmationResult(
            instrument = instrument,
            spotPrice = spot,
            stage = stage,
            action = action,
            passedCount = passedCount,
            totalChecks = checks.size,
            checks = checks,
            entryZoneLow = entryLow,
            entryZoneHigh = entryHigh,
            stopLoss = stopLoss,
            target1 = target1,
            target2 = target2,
            riskRewardRatio = rr,
            summaryEn = summaryEn,
            summaryHi = summaryHi,
            dataStatus = status,
            signalTimestampEpochMs = nowEpochMs,
            dataTimestampEpochMs = dataTs
        )
    }

    // =========================================================================
    // MODULE 12: Options Chain Buildup Classification Helper
    // =========================================================================

    /**
     * Direction label for the SETUP FORMING header. Derived from the trend
     * indicators (EMA 9/21, MACD histogram, price vs VWAP), not from the total
     * vote count, so the header never says "Bullish" while the trend indicators
     * are bearish. Conflicting trend indicators are reported as "Mixed".
     */
    internal fun trendSideHint(
        emaBias: FactorImpact,
        macdBias: FactorImpact,
        vwapBias: FactorImpact,
    ): String {
        val bull = listOf(emaBias, macdBias, vwapBias).count { it == FactorImpact.POSITIVE }
        val bear = listOf(emaBias, macdBias, vwapBias).count { it == FactorImpact.NEGATIVE }
        return when {
            bull > bear -> "Bullish"
            bear > bull -> "Bearish"
            else -> "Mixed"
        }
    }

    fun classifyOptionBuildup(priceChange: Double?, changeInOi: Long?): OptionBuildupType {
        if (priceChange == null || changeInOi == null) return OptionBuildupType.NEUTRAL
        return when {
            priceChange > 0.0 && changeInOi > 0L -> OptionBuildupType.LONG_BUILDUP
            priceChange < 0.0 && changeInOi > 0L -> OptionBuildupType.SHORT_BUILDUP
            priceChange < 0.0 && changeInOi < 0L -> OptionBuildupType.LONG_UNWINDING
            priceChange > 0.0 && changeInOi < 0L -> OptionBuildupType.SHORT_COVERING
            else -> OptionBuildupType.NEUTRAL
        }
    }

    // =========================================================================
    // MODULE 13: Live Breakout & Breakdown Scanner (All Tracked NSE Universe)
    // =========================================================================

    fun scanBreakoutsAndBreakdowns(
        stocks: Collection<StockQuote>,
        filter: BreakoutFilterType = BreakoutFilterType.ALL,
        query: String = "",
        nowEpochMs: Long = System.currentTimeMillis()
    ): List<BreakoutScannerItem> {
        val items = stocks.mapNotNull { stock ->
            if (stock.price <= 0.0) return@mapNotNull null
            val dataValidation = MarketSessionEngine.validateIntradayData(
                dataStatus = stock.dataStatus,
                dataTimestampEpochMs = stock.lastUpdatedEpochMs,
                nowEpochMs = nowEpochMs
            )
            if (!dataValidation.isValid) return@mapNotNull null

            val tech = stock.technicals
            val triggers = mutableListOf<String>()
            var bullPoints = 0
            var bearPoints = 0
            var isBreakout = false
            var isBreakdown = false
            val isHighVolume = (tech.relativeVolume ?: 0.0) >= 1.5

            // Resistance Breakout (price near/above day high with strong positive move)
            val nearHigh = stock.dayHigh > 0.0 && stock.price >= stock.dayHigh * 0.994 && stock.changePercent >= 1.2
            if (nearHigh) {
                triggers += "Resistance Breakout"
                bullPoints += 2
                isBreakout = true
            }
            // Support Breakdown (price near/below day low with strong negative move)
            val nearLow = stock.dayLow > 0.0 && stock.price <= stock.dayLow * 1.006 && stock.changePercent <= -1.2
            if (nearLow) {
                triggers += "Support Breakdown"
                bearPoints += 2
                isBreakdown = true
            }
            // Volume Breakout / Unusual Volume
            if ((tech.relativeVolume ?: 0.0) >= 2.0) {
                triggers += "Unusual Volume (${fmt2(tech.relativeVolume!!)}x)"
                if (stock.changePercent >= 0) bullPoints += 2 else bearPoints += 2
            } else if (isHighVolume) {
                triggers += "Volume Breakout (${fmt2(tech.relativeVolume!!)}x)"
                if (stock.changePercent >= 0) bullPoints += 1 else bearPoints += 1
            }
            // EMA Crossover
            if (tech.isEma921BullishCross) {
                triggers += "EMA 9/21 Bull Cross"
                bullPoints += 2
                isBreakout = true
            } else if (tech.isEma921BearishCross) {
                triggers += "EMA 9/21 Bear Cross"
                bearPoints += 2
                isBreakdown = true
            }
            // VWAP Breakout
            val vwap = tech.vwap
            if (vwap != null && vwap > 0.0) {
                if (stock.price > vwap * 1.004 && stock.changePercent >= 0.7) {
                    triggers += "VWAP Breakout"
                    bullPoints += 1
                } else if (stock.price < vwap * 0.996 && stock.changePercent <= -0.7) {
                    triggers += "Below VWAP Breakdown"
                    bearPoints += 1
                }
            }
            // RSI Momentum
            val rsi = tech.rsi14
            if (rsi != null) {
                if (rsi in 60.0..78.0) {
                    triggers += "RSI Bull Momentum (${fmt1(rsi)})"
                    bullPoints += 1
                } else if (rsi in 22.0..40.0) {
                    triggers += "RSI Bear Momentum (${fmt1(rsi)})"
                    bearPoints += 1
                }
            }
            // Price Momentum
            if (stock.changePercent >= 2.2) {
                triggers += "Strong Price Momentum (${fmtSignedPct(stock.changePercent)})"
                bullPoints += 1
                isBreakout = true
            } else if (stock.changePercent <= -2.2) {
                triggers += "Downside Momentum (${fmtSignedPct(stock.changePercent)})"
                bearPoints += 1
                isBreakdown = true
            }

            if (triggers.isEmpty()) return@mapNotNull null

            val direction = when {
                bullPoints > bearPoints -> FactorImpact.POSITIVE
                bearPoints > bullPoints -> FactorImpact.NEGATIVE
                else -> FactorImpact.NEUTRAL
            }
            BreakoutScannerItem(
                quote = stock,
                direction = direction,
                triggers = triggers,
                isBreakout = isBreakout,
                isBreakdown = isBreakdown,
                isHighVolume = isHighVolume,
                triggerScore = maxOf(bullPoints, bearPoints)
            )
        }

        val cleanedQuery = query.trim().lowercase(Locale.US)
        return items
            .filter { item ->
                val matchesFilter = when (filter) {
                    BreakoutFilterType.ALL -> true
                    BreakoutFilterType.BULLISH -> item.direction == FactorImpact.POSITIVE
                    BreakoutFilterType.BEARISH -> item.direction == FactorImpact.NEGATIVE
                    BreakoutFilterType.HIGH_VOLUME -> item.isHighVolume
                    BreakoutFilterType.BREAKOUT -> item.isBreakout
                    BreakoutFilterType.BREAKDOWN -> item.isBreakdown
                }
                val matchesQuery = cleanedQuery.isEmpty() ||
                    item.quote.shortSymbol.lowercase(Locale.US).contains(cleanedQuery) ||
                    item.quote.name.lowercase(Locale.US).contains(cleanedQuery) ||
                    item.quote.primarySector.titleEn.lowercase(Locale.US).contains(cleanedQuery)
                matchesFilter && matchesQuery
            }
            .sortedWith(
                compareByDescending<BreakoutScannerItem> { it.triggerScore }
                    .thenByDescending { abs(it.quote.changePercent) }
            )
    }

    // =========================================================================
    // MODULE 14: Sector Rotation Intelligence (Relative Strength vs NIFTY 50)
    // =========================================================================

    fun computeSectorRotationIntelligence(
        sectorMetrics: List<SectorMetrics>,
        niftyQuote: IndexQuote?
    ): SectorRotationIntelligence {
        val niftyPct = niftyQuote?.changePercent
        val benchmark = niftyPct ?: 0.0
        // Sectors without enough data are excluded, so a missing 0% never ranks as a real sector move.
        val ranked = sectorMetrics.filter { it.hasSufficientData }.map { sec ->
            val rs = sec.pctChange - benchmark
            val topStr = sec.strongestStock?.let { "${it.shortSymbol} (${fmtSignedPct(it.changePercent)})" } ?: "—"
            val weakStr = sec.weakestStock?.let { "${it.shortSymbol} (${fmtSignedPct(it.changePercent)})" } ?: "—"
            val reasonEn = if (rs >= 0) {
                "Outperforming Nifty 50 by ${fmtSignedPct(rs)} (${sec.upCount}↑/${sec.downCount}↓), led by $topStr."
            } else {
                "Lagging Nifty 50 by ${fmtSignedPct(rs)} (${sec.upCount}↑/${sec.downCount}↓), dragged by $weakStr."
            }
            val reasonHi = if (rs >= 0) {
                "निफ्टी 50 से ${fmtSignedPct(rs)} बेहतर प्रदर्शन (${sec.upCount}↑/${sec.downCount}↓), लीडर: $topStr।"
            } else {
                "निफ्टी 50 से ${fmtSignedPct(rs)} कमजोर (${sec.upCount}↑/${sec.downCount}↓), दबाव: $weakStr।"
            }
            SectorRelativeStrengthItem(
                metrics = sec,
                relativeStrengthVsNifty = rs,
                reasonEn = reasonEn,
                reasonHi = reasonHi
            )
        }.sortedByDescending { it.relativeStrengthVsNifty }

        val strong3 = ranked.take(3)
        val weak3 = ranked.takeLast(3).reversed()
        val strongNames = strong3.joinToString(", ") { "${it.metrics.sector.shortName} (${fmtSignedPct(it.metrics.pctChange)})" }
        val weakNames = weak3.joinToString(", ") { "${it.metrics.sector.shortName} (${fmtSignedPct(it.metrics.pctChange)})" }

        return SectorRotationIntelligence(
            niftyChangePct = niftyPct,
            rankedSectors = ranked,
            strongestThree = strong3,
            weakestThree = weak3,
            aiSummaryEn = if (ranked.isEmpty()) {
                "Awaiting sector constituent telemetry to compute Relative Strength vs Nifty 50."
            } else {
                "Capital rotation favors $strongNames while relative weakness persists in $weakNames."
            },
            aiSummaryHi = if (ranked.isEmpty()) {
                "सेक्टर रिलेटिव स्ट्रेंथ की गणना के लिए डेटा लोड हो रहा है।"
            } else {
                "पूंजी रोटेशन $strongNames में मजबूत है, जबकि $weakNames में कमजोरी है।"
            }
        )
    }

    // =========================================================================
    // MODULE 15: Smart Stop Loss, Target & Position Size Calculator
    // =========================================================================

    fun calculateSmartStopLossAndTarget(
        symbolLabel: String,
        isLong: Boolean,
        capitalInr: Double,
        riskPercent: Double,
        entryPrice: Double,
        customStopLoss: Double? = null,
        stockQuote: StockQuote? = null
    ): StopLossCalcResult? {
        if (capitalInr <= 0.0 || riskPercent <= 0.0 || entryPrice <= 0.0) return null
        val boundedRiskPct = riskPercent.coerceIn(0.1, 20.0)
        val riskAmount = capitalInr * (boundedRiskPct / 100.0)

        // Use real volatility (intraday high-low range) & VWAP/EMA 21 support/resistance when available
        val techBasis: String
        val stopLoss: Double = if (customStopLoss != null && customStopLoss > 0.0 &&
            ((isLong && customStopLoss < entryPrice) || (!isLong && customStopLoss > entryPrice))
        ) {
            techBasis = "Custom user Stop Loss applied."
            customStopLoss
        } else if (stockQuote != null && stockQuote.dayHigh > stockQuote.dayLow) {
            val sessionRange = (stockQuote.dayHigh - stockQuote.dayLow).coerceAtLeast(entryPrice * 0.008)
            val volDist = (sessionRange * 0.65).coerceIn(entryPrice * 0.006, entryPrice * 0.045)
            val techAnchor = if (isLong) {
                listOfNotNull(stockQuote.dayLow, stockQuote.technicals.vwap, stockQuote.technicals.ema21)
                    .filter { it < entryPrice && (entryPrice - it) in (entryPrice * 0.004)..(entryPrice * 0.04) }
                    .maxOrNull()
            } else {
                listOfNotNull(stockQuote.dayHigh, stockQuote.technicals.vwap, stockQuote.technicals.ema21)
                    .filter { it > entryPrice && (it - entryPrice) in (entryPrice * 0.004)..(entryPrice * 0.04) }
                    .minOrNull()
            }
            if (techAnchor != null) {
                val buffer = entryPrice * 0.002
                techBasis = "Anchored to live ${stockQuote.shortSymbol} technical level (Day H/L, VWAP/EMA 21) + 0.2% buffer."
                if (isLong) (techAnchor - buffer).coerceAtLeast(entryPrice * 0.90) else techAnchor + buffer
            } else {
                techBasis = "Calculated from ${stockQuote.shortSymbol} live session volatility range (${fmt2(sessionRange)})."
                if (isLong) entryPrice - volDist else entryPrice + volDist
            }
        } else {
            val defaultVolDist = entryPrice * 0.015 // 1.5% volatility fallback when no stock selected
            techBasis = "Standard 1.5% volatility stop applied (select a tracked NSE stock for live ATR/VWAP level)."
            if (isLong) entryPrice - defaultVolDist else entryPrice + defaultVolDist
        }

        val perUnitRisk = abs(entryPrice - stopLoss).coerceAtLeast(0.05)
        val rawQty = floor(riskAmount / perUnitRisk).toInt().coerceAtLeast(0)
        val maxAffordableQty = floor(capitalInr / entryPrice).toInt().coerceAtLeast(0)
        val qty = minOf(rawQty, maxAffordableQty)

        val target1 = if (isLong) entryPrice + perUnitRisk * 1.5 else (entryPrice - perUnitRisk * 1.5).coerceAtLeast(0.05)
        val target2 = if (isLong) entryPrice + perUnitRisk * 2.5 else (entryPrice - perUnitRisk * 2.5).coerceAtLeast(0.05)

        val reward1 = abs(target1 - entryPrice) * qty
        val reward2 = abs(target2 - entryPrice) * qty

        return StopLossCalcResult(
            symbolLabel = symbolLabel.ifBlank { "Custom Trade" },
            isLong = isLong,
            capitalInr = capitalInr,
            riskPercent = boundedRiskPct,
            entryPrice = entryPrice,
            stopLoss = stopLoss,
            target1 = target1,
            target2 = target2,
            riskAmountInr = perUnitRisk * qty,
            perUnitRiskInr = perUnitRisk,
            positionQuantity = qty,
            capitalRequiredInr = entryPrice * qty,
            potentialReward1Inr = reward1,
            potentialReward2Inr = reward2,
            riskReward1Text = "1 : 1.5",
            riskReward2Text = "1 : 2.5",
            technicalBasisNote = techBasis
        )
    }

    // =========================================================================
    // MODULE 16: Economic Calendar & News Impact AI (India & US Official Events)
    // =========================================================================

    const val NEWS_LIVE_MAX_AGE_MS = 60L * 60L * 1000L
    const val NEWS_DELAYED_MAX_AGE_MS = 24L * 60L * 60L * 1000L
    const val NEWS_EOD_MAX_AGE_MS = 96L * 60L * 60L * 1000L

    fun classifyNewsStatus(
        rawStatus: DataStatus,
        publishedEpochMs: Long,
        nowEpochMs: Long = System.currentTimeMillis()
    ): DataStatus {
        if (rawStatus == DataStatus.UNAVAILABLE || rawStatus == DataStatus.HISTORICAL || rawStatus == DataStatus.DEMO) {
            return rawStatus
        }
        if (publishedEpochMs <= 0L || publishedEpochMs > nowEpochMs) {
            return DataStatus.UNAVAILABLE
        }
        val ageMs = nowEpochMs - publishedEpochMs
        val ageStatus = when {
            ageMs <= NEWS_LIVE_MAX_AGE_MS -> DataStatus.LIVE
            ageMs <= NEWS_DELAYED_MAX_AGE_MS -> DataStatus.DELAYED
            ageMs <= NEWS_EOD_MAX_AGE_MS -> DataStatus.EOD
            else -> DataStatus.STALE
        }
        return when {
            rawStatus == DataStatus.STALE -> DataStatus.STALE
            rawStatus == DataStatus.EOD && ageStatus != DataStatus.STALE -> DataStatus.EOD
            rawStatus == DataStatus.DELAYED && (ageStatus == DataStatus.LIVE || ageStatus == DataStatus.DELAYED) -> DataStatus.DELAYED
            rawStatus == DataStatus.REST_SNAPSHOT && ageStatus == DataStatus.LIVE -> DataStatus.REST_SNAPSHOT
            else -> ageStatus
        }
    }

    fun buildEconomicCalendar(
        officialNews: List<OfficialNewsItem>,
        macroQuotes: List<MacroQuote>,
        nowEpochMs: Long = System.currentTimeMillis()
    ): List<EconomicCalendarEvent> {
        fun matchNews(vararg keywords: String, dim: TrackingDimension? = null): OfficialNewsItem? {
            val matches = officialNews.filter { item ->
                val hay = "${item.title} ${item.summary}".lowercase(Locale.US)
                (dim != null && item.dimension == dim) || keywords.any { hay.contains(it) }
            }
            return matches.firstOrNull { it.publishedEpochMs in 1L..nowEpochMs } ?: matches.firstOrNull()
        }

        fun resolveEventFreshness(
            item: OfficialNewsItem?,
            fallbackSchedule: String,
            liveLabel: String,
            recentLabel: String,
            priorLabel: String,
            staleLabel: String,
            snapshotLabel: String,
            unmatchedLabel: String
        ): Triple<DataStatus, String, String> {
            if (item == null) {
                return Triple(DataStatus.UNAVAILABLE, fallbackSchedule, unmatchedLabel)
            }
            val status = classifyNewsStatus(item.dataStatus, item.publishedEpochMs, nowEpochMs)
            val displayTime = if (item.publishedEpochMs in 1L..nowEpochMs) {
                item.publishedTimeDisplay
                    .takeIf { it.isNotBlank() && !it.equals("Date unavailable", ignoreCase = true) }
                    ?: fallbackSchedule
            } else {
                "Timestamp unavailable"
            }
            val actualLabel = when (status) {
                DataStatus.LIVE -> liveLabel
                DataStatus.REST_SNAPSHOT -> snapshotLabel
                DataStatus.DELAYED -> recentLabel
                DataStatus.EOD, DataStatus.HISTORICAL -> priorLabel
                DataStatus.STALE -> staleLabel
                DataStatus.UNAVAILABLE, DataStatus.DEMO -> "UNVERIFIED TIMESTAMP"
            }
            return Triple(status, displayTime, actualLabel)
        }

        val rbiNews = matchNews("rbi", "repo", "mpc", "monetary policy", dim = TrackingDimension.RBI_POLICY)
        val fedNews = matchNews("federal reserve", "fomc", "powell", "fed rate", dim = TrackingDimension.US_FED_FOMC)
        val cpiNews = matchNews("cpi", "inflation", "wpi", "consumer price", dim = TrackingDimension.INFLATION_GDP)
        val gdpNews = matchNews("gdp", "growth", "iip", "pmi", dim = TrackingDimension.INFLATION_GDP)
        val jobsNews = matchNews("payroll", "employment", "unemployment", "jobless", dim = TrackingDimension.INFLATION_GDP)
        val govtNews = matchNews("cabinet", "budget", "ministry", "pli", "tariff", dim = TrackingDimension.INDIAN_GOVT_POLICY)
        val corpNews = matchNews("earnings", "quarter", "results", "sebi", "profit", dim = TrackingDimension.CORPORATE_PSU)

        val dxy = macroQuotes.firstOrNull { it.id == "DXY" }
        val usdinr = macroQuotes.firstOrNull { it.id == "USDINR" }
        val crude = macroQuotes.firstOrNull { it.id == "BRENT" }

        val (rbiStatus, rbiTime, rbiActual) = resolveEventFreshness(
            item = rbiNews,
            fallbackSchedule = "Bi-Monthly Schedule • 10:00 AM IST",
            liveLabel = "LIVE UPDATE",
            recentLabel = "RECENT UPDATE",
            priorLabel = "PRIOR RELEASE",
            staleLabel = "STALE UPDATE",
            snapshotLabel = "SNAPSHOT UPDATE",
            unmatchedLabel = "Awaiting Next Release"
        )
        val (fedStatus, fedTime, fedActual) = resolveEventFreshness(
            item = fedNews,
            fallbackSchedule = "FOMC Schedule • 11:30 PM IST",
            liveLabel = "LIVE UPDATE",
            recentLabel = "RECENT UPDATE",
            priorLabel = "PRIOR RELEASE",
            staleLabel = "STALE UPDATE",
            snapshotLabel = "SNAPSHOT UPDATE",
            unmatchedLabel = "Awaiting Next Release"
        )
        val (cpiStatus, cpiTime, cpiActual) = resolveEventFreshness(
            item = cpiNews,
            fallbackSchedule = "Monthly 12th–15th • 5:30 PM / 6:00 PM IST",
            liveLabel = "LIVE UPDATE",
            recentLabel = "RECENT UPDATE",
            priorLabel = "PRIOR RELEASE",
            staleLabel = "STALE UPDATE",
            snapshotLabel = "SNAPSHOT UPDATE",
            unmatchedLabel = "Awaiting Official Release"
        )
        val (gdpStatus, gdpTime, gdpActual) = resolveEventFreshness(
            item = gdpNews,
            fallbackSchedule = "Quarterly • 4:00 PM IST",
            liveLabel = "LIVE UPDATE",
            recentLabel = "RECENT UPDATE",
            priorLabel = "PRIOR RELEASE",
            staleLabel = "STALE UPDATE",
            snapshotLabel = "SNAPSHOT UPDATE",
            unmatchedLabel = "Awaiting Next Release"
        )
        val (jobsStatus, jobsTime, jobsActual) = resolveEventFreshness(
            item = jobsNews,
            fallbackSchedule = "1st Friday Monthly • 6:00 PM IST",
            liveLabel = "LIVE UPDATE",
            recentLabel = "RECENT UPDATE",
            priorLabel = "PRIOR RELEASE",
            staleLabel = "STALE UPDATE",
            snapshotLabel = "SNAPSHOT UPDATE",
            unmatchedLabel = "Awaiting Next Release"
        )
        val (govtStatus, govtTime, govtActual) = resolveEventFreshness(
            item = govtNews,
            fallbackSchedule = "Continuous Official Press Feed",
            liveLabel = "LIVE RELEASE",
            recentLabel = "RECENT RELEASE",
            priorLabel = "PRIOR RELEASE",
            staleLabel = "STALE RELEASE",
            snapshotLabel = "SNAPSHOT RELEASE",
            unmatchedLabel = "Monitoring Feeds"
        )
        val (corpStatus, corpTime, corpActual) = resolveEventFreshness(
            item = corpNews,
            fallbackSchedule = "Quarterly Earnings Window (IST)",
            liveLabel = "LIVE FILING",
            recentLabel = "RECENT FILING",
            priorLabel = "PRIOR FILING",
            staleLabel = "STALE FILING",
            snapshotLabel = "SNAPSHOT FILING",
            unmatchedLabel = "Monitoring SEBI/Exchange"
        )

        return listOf(
            EconomicCalendarEvent(
                id = "rbi_mpc",
                title = "RBI Monetary Policy (Repo Rate & Liquidity Stance)",
                country = NewsCountry.INDIA,
                category = "RBI Policy",
                dateTimeIst = rbiTime,
                previousValue = "Official RBI Release",
                forecastValue = "Check RBI Press Calendar",
                actualValue = rbiActual,
                impactLevel = EconomicImpactLevel.HIGH,
                aiInterpretation = if (rbiNews != null && rbiStatus != DataStatus.UNAVAILABLE) {
                    "Latest RBI headline (${rbiNews.quickSentiment.labelEn}): directly drives Bank Nifty, PSU Banks, NBFCs & Realty."
                } else {
                    "Repo rate & CRR guidance are primary catalysts for Bank Nifty, Financial Services, and Auto credit demand."
                },
                linkedHeadline = rbiNews?.title,
                sourceName = rbiNews?.sourceName ?: "Reserve Bank of India (RBI)",
                sourceUrl = rbiNews?.sourceUrl ?: "https://www.rbi.org.in/",
                dataStatus = rbiStatus
            ),
            EconomicCalendarEvent(
                id = "us_fomc",
                title = "US Federal Reserve (FOMC Rate Decision & Statement)",
                country = NewsCountry.USA,
                category = "Federal Reserve",
                dateTimeIst = fedTime,
                previousValue = dxy?.price?.let { "DXY ${fmt2(it)}" } ?: "Official Fed Release",
                forecastValue = "Check Federal Reserve Calendar",
                actualValue = fedActual,
                impactLevel = EconomicImpactLevel.HIGH,
                aiInterpretation = if (fedNews != null && fedStatus != DataStatus.UNAVAILABLE) {
                    "Latest Fed release (${fedNews.quickSentiment.labelEn}): impacts US yields, USD/INR, FII flows & Nifty IT opening gap."
                } else {
                    "Hawkish Fed lifts DXY & pressures FII inflows; dovish Fed boosts Nasdaq, Nifty IT & emerging-market risk appetite."
                },
                linkedHeadline = fedNews?.title,
                sourceName = fedNews?.sourceName ?: "Federal Reserve (US)",
                sourceUrl = fedNews?.sourceUrl ?: "https://www.federalreserve.gov/",
                dataStatus = fedStatus
            ),
            EconomicCalendarEvent(
                id = "india_us_cpi",
                title = "India & US CPI / Inflation Print",
                country = NewsCountry.GLOBAL,
                category = "CPI / Inflation",
                dateTimeIst = cpiTime,
                previousValue = crude?.price?.let { "Brent $${fmt2(it)}" } ?: "MoSPI / BLS Official",
                forecastValue = "Official Consensus Only",
                actualValue = cpiActual,
                impactLevel = EconomicImpactLevel.HIGH,
                aiInterpretation = "Cooler CPI supports RBI/Fed rate-cut expectations (bullish Banks, Auto, IT). Hotter CPI raises yields and pressures multiples.",
                linkedHeadline = cpiNews?.title,
                sourceName = cpiNews?.sourceName ?: "PIB / MoSPI / US BLS",
                sourceUrl = cpiNews?.sourceUrl ?: "https://pib.gov.in/",
                dataStatus = cpiStatus
            ),
            EconomicCalendarEvent(
                id = "india_gdp",
                title = "India GDP Growth & Core Output Data",
                country = NewsCountry.INDIA,
                category = "GDP",
                dateTimeIst = gdpTime,
                previousValue = "MoSPI Official Archive",
                forecastValue = "Awaiting Official Estimate",
                actualValue = gdpActual,
                impactLevel = EconomicImpactLevel.HIGH,
                aiInterpretation = "Stronger real GDP expansion lifts Capital Goods, Infrastructure, Banking credit growth, and domestic institutional confidence.",
                linkedHeadline = gdpNews?.title,
                sourceName = gdpNews?.sourceName ?: "PIB / MoSPI India",
                sourceUrl = gdpNews?.sourceUrl ?: "https://pib.gov.in/",
                dataStatus = gdpStatus
            ),
            EconomicCalendarEvent(
                id = "us_jobs",
                title = "US Non-Farm Payrolls & Employment Report",
                country = NewsCountry.USA,
                category = "Employment",
                dateTimeIst = jobsTime,
                previousValue = usdinr?.price?.let { "USD/INR ₹${fmt2(it)}" } ?: "US BLS Official",
                forecastValue = "Check BLS Release Schedule",
                actualValue = jobsActual,
                impactLevel = EconomicImpactLevel.MEDIUM,
                aiInterpretation = "Resilient US labor data with cooling wages supports soft-landing rallies in Nasdaq & Nifty IT exports.",
                linkedHeadline = jobsNews?.title,
                sourceName = jobsNews?.sourceName ?: "US Labor / Fed Feed",
                sourceUrl = jobsNews?.sourceUrl ?: "https://www.bls.gov/",
                dataStatus = jobsStatus
            ),
            EconomicCalendarEvent(
                id = "govt_policy",
                title = "India & US Government Policy, Budget & Trade Announcements",
                country = NewsCountry.GLOBAL,
                category = "Government Policy",
                dateTimeIst = govtTime,
                previousValue = "PIB & White House",
                forecastValue = "Event-Driven",
                actualValue = govtActual,
                impactLevel = EconomicImpactLevel.MEDIUM,
                aiInterpretation = "Capex, Defence, PLI, and US tariff updates move Defence, Infra, Metals, Pharma, and IT exporters sharply.",
                linkedHeadline = govtNews?.title,
                sourceName = govtNews?.sourceName ?: "PIB / White House",
                sourceUrl = govtNews?.sourceUrl ?: "https://pib.gov.in/",
                dataStatus = govtStatus
            ),
            EconomicCalendarEvent(
                id = "corp_earnings",
                title = "NSE / BSE Corporate Earnings & SEBI Regulatory Filings",
                country = NewsCountry.INDIA,
                category = "Corporate Earnings",
                dateTimeIst = corpTime,
                previousValue = "Exchange Filings",
                forecastValue = "Verify Official NSE/BSE Filing",
                actualValue = corpActual,
                impactLevel = EconomicImpactLevel.MEDIUM,
                aiInterpretation = "Index-heavyweight earnings (HDFC Bank, Reliance, TCS, Infosys, ICICI Bank) dictate Nifty 50 & Bank Nifty leadership.",
                linkedHeadline = corpNews?.title,
                sourceName = corpNews?.sourceName ?: "SEBI / NSE Corporate",
                sourceUrl = corpNews?.sourceUrl ?: "https://www.sebi.gov.in/",
                dataStatus = corpStatus
            )
        )
    }

    // =========================================================================
    // MODULE 17: AI Trading Journal Analytics & Mistake Pattern Detector
    // =========================================================================

    fun analyzeTradingJournal(entries: List<TradingJournalItem>): TradingJournalAnalytics {
        if (entries.isEmpty()) {
            return TradingJournalAnalytics(
                totalTrades = 0,
                winningTrades = 0,
                losingTrades = 0,
                breakEvenTrades = 0,
                winRatePct = 0.0,
                totalPnlInr = 0.0,
                averageProfitInr = 0.0,
                averageLossInr = 0.0,
                averageRiskReward = null,
                maxDrawdownInr = 0.0,
                strategyPerformance = emptyList(),
                detectedMistakes = emptyList(),
                coachingRecommendations = listOf(
                    "Log your executed trades with Entry, Exit, Stop Loss, Target & Strategy to unlock AI mistake detection."
                )
            )
        }

        val wins = entries.filter { it.profitLossInr > 0.0 }
        val losses = entries.filter { it.profitLossInr < 0.0 }
        val flat = entries.size - wins.size - losses.size
        val winRate = (wins.size.toDouble() / entries.size.toDouble()) * 100.0
        val totalPnl = entries.sumOf { it.profitLossInr }
        val avgWin = wins.map { it.profitLossInr }.takeIf { it.isNotEmpty() }?.average() ?: 0.0
        val avgLoss = losses.map { abs(it.profitLossInr) }.takeIf { it.isNotEmpty() }?.average() ?: 0.0
        val rrList = entries.mapNotNull { it.achievedRR }
        val avgRR = rrList.takeIf { it.isNotEmpty() }?.average()
            ?: if (avgLoss > 0.0 && avgWin > 0.0) avgWin / avgLoss else null

        // Chronological equity curve max drawdown
        val chronological = entries.sortedBy { it.createdAtEpochMs }
        var equity = 0.0
        var peak = 0.0
        var maxDd = 0.0
        for (t in chronological) {
            equity += t.profitLossInr
            if (equity > peak) peak = equity
            val dd = peak - equity
            if (dd > maxDd) maxDd = dd
        }

        val stratStats = entries
            .groupBy { it.strategy.ifBlank { "Discretionary" } }
            .map { (strat, list) ->
                val sWins = list.count { it.profitLossInr > 0.0 }
                val sPnl = list.sumOf { it.profitLossInr }
                StrategyPerformanceStat(
                    strategy = strat,
                    totalTrades = list.size,
                    winRatePct = (sWins.toDouble() / list.size.toDouble()) * 100.0,
                    netPnlInr = sPnl,
                    avgPnlInr = sPnl / list.size.toDouble()
                )
            }
            .sortedByDescending { it.netPnlInr }

        val mistakes = mutableListOf<String>()
        val coaching = mutableListOf<String>()

        if (avgLoss > avgWin && losses.isNotEmpty() && wins.isNotEmpty()) {
            mistakes += "Poor Risk/Reward Skew: Avg Loss (₹${fmt0(avgLoss)}) exceeds Avg Win (₹${fmt0(avgWin)})."
            coaching += "Use Module 15 Stop Loss Calculator to enforce minimum 1:1.5 Risk/Reward before entry."
        }
        val slViolationCount = losses.count { t ->
            t.stopLoss > 0.0 && abs(t.exitPrice - t.entryPrice) > abs(t.entryPrice - t.stopLoss) * 1.25
        }
        if (slViolationCount > 0) {
            mistakes += "Stop-Loss Discipline Breach: $slViolationCount losing trade(s) exited significantly past planned Stop Loss."
            coaching += "Place hard system stop-loss orders immediately after entry to prevent oversized drawdowns."
        }
        val missingReasonCount = entries.count { it.tradeReason.trim().length < 6 }
        if (missingReasonCount >= 2) {
            mistakes += "Impulse / Undocumented Entries: $missingReasonCount trades lack a clear setup reason."
            coaching += "Require 3-stage Trade Confirmation (EMA + VWAP + RSI + MACD + Volume) before entering."
        }
        val worstStrat = stratStats.lastOrNull()
        if (worstStrat != null && worstStrat.totalTrades >= 2 && worstStrat.netPnlInr < 0.0) {
            mistakes += "Underperforming Strategy: '${worstStrat.strategy}' has ${fmt1(worstStrat.winRatePct)}% win rate (Net ₹${fmtSigned(worstStrat.netPnlInr)})."
            coaching += "Pause or size down '${worstStrat.strategy}' until setup criteria are refined."
        }
        if (mistakes.isEmpty()) {
            coaching += "Healthy risk discipline across logged trades. Keep tracking stop-loss adherence and top-performing strategies."
        }

        return TradingJournalAnalytics(
            totalTrades = entries.size,
            winningTrades = wins.size,
            losingTrades = losses.size,
            breakEvenTrades = flat,
            winRatePct = winRate,
            totalPnlInr = totalPnl,
            averageProfitInr = avgWin,
            averageLossInr = avgLoss,
            averageRiskReward = avgRR,
            maxDrawdownInr = maxDd,
            strategyPerformance = stratStats,
            detectedMistakes = mistakes,
            coachingRecommendations = coaching
        )
    }

    // =========================================================================
    // MODULE 18: Smart Price & Technical Alert Evaluator (Duplicate Suppression)
    // =========================================================================

    private const val ALERT_COOLDOWN_MS = 30L * 60L * 1000L // 30 min duplicate-notification guard

    data class TriggeredSmartAlert(
        val alert: SmartAlertItem,
        val title: String,
        val message: String
    )

    fun evaluateSmartAlerts(
        alerts: List<SmartAlertItem>,
        indices: Map<String, IndexQuote>,
        stocks: Map<String, StockQuote>,
        niftyDerivatives: DerivativesChainSnapshot?,
        bankNiftyDerivatives: DerivativesChainSnapshot?,
        nowEpochMs: Long = System.currentTimeMillis(),
        indexDailyBars: Map<String, List<OhlcvBar>> = emptyMap(),
        breadthByUniverse: Map<MarketUniverse, MarketBreadthSummary> = emptyMap()
    ): List<TriggeredSmartAlert> {
        val triggered = mutableListOf<TriggeredSmartAlert>()
        for (alert in alerts) {
            if (!alert.isEnabled) continue
            // Duplicate prevention: skip if triggered within last 30 minutes
            if (alert.lastTriggeredEpochMs > 0L && (nowEpochMs - alert.lastTriggeredEpochMs) < ALERT_COOLDOWN_MS) {
                continue
            }
            val stock = stocks[alert.instrument] ?: stocks["${alert.instrument.removeSuffix(".NS")}.NS"]
            val indexSymbol = when (alert.instrument.uppercase(Locale.US)) {
                "NIFTY", "NIFTY 50", "^NSEI" -> "^NSEI"
                "BANKNIFTY", "BANK NIFTY", "^NSEBANK" -> "^NSEBANK"
                "FINNIFTY", "FIN NIFTY", "^CNXFIN" -> "^CNXFIN"
                "SENSEX", "SENSEX 30", "^BSESN" -> "^BSESN"
                else -> null
            }
            val indexQuote = indexSymbol?.let { indices[it] }
            val currentPrice = stock?.price ?: indexQuote?.price
            val tech = stock?.technicals
            val threshold = alert.thresholdValue
            val idxBars = indexSymbol?.let { indexDailyBars[it] }.orEmpty()
            val idxHistSeries = if (tech == null && idxBars.size >= 35) {
                TechnicalIndicatorEngine.calculateMacdSeries(idxBars.map { it.close }).histogram
            } else emptyList()
            val idxCurrHist = idxHistSeries.lastOrNull()?.takeIf { !it.isNaN() }
            val idxPrevHist = if (idxHistSeries.size >= 2) idxHistSeries[idxHistSeries.size - 2].takeIf { !it.isNaN() } else null

            val hitMessage: String? = when (alert.ruleType) {
                SmartAlertRuleType.PRICE_ABOVE ->
                    if (currentPrice != null && threshold != null && currentPrice >= threshold) {
                        "${alert.displayLabel} crossed above ₹${fmt2(threshold)} (Current ₹${fmt2(currentPrice)})."
                    } else null

                SmartAlertRuleType.PRICE_BELOW ->
                    if (currentPrice != null && threshold != null && currentPrice <= threshold) {
                        "${alert.displayLabel} dropped below ₹${fmt2(threshold)} (Current ₹${fmt2(currentPrice)})."
                    } else null

                SmartAlertRuleType.EMA_BULL_CROSS ->
                    if (tech?.isEma921BullishCross == true) {
                        "${alert.displayLabel} triggered EMA 9/21 Bullish Crossover at ₹${fmt2(currentPrice ?: 0.0)}."
                    } else null

                SmartAlertRuleType.EMA_BEAR_CROSS ->
                    if (tech?.isEma921BearishCross == true) {
                        "${alert.displayLabel} triggered EMA 9/21 Bearish Crossover at ₹${fmt2(currentPrice ?: 0.0)}."
                    } else null

                SmartAlertRuleType.VWAP_CROSS ->
                    if (tech?.isCrossingVwap == true) {
                        "${alert.displayLabel} crossing intraday VWAP (₹${fmt2(tech.vwap ?: 0.0)})."
                    } else null

                SmartAlertRuleType.RSI_ABOVE ->
                    if (tech?.rsi14 != null && threshold != null && tech.rsi14 >= threshold) {
                        "${alert.displayLabel} RSI 14 reached ${fmt1(tech.rsi14)} (threshold ${fmt1(threshold)})."
                    } else null

                SmartAlertRuleType.RSI_BELOW ->
                    if (tech?.rsi14 != null && threshold != null && tech.rsi14 <= threshold) {
                        "${alert.displayLabel} RSI 14 dropped to ${fmt1(tech.rsi14)} (threshold ${fmt1(threshold)})."
                    } else null

                SmartAlertRuleType.MACD_BULL_CROSS -> {
                    val stockCross = tech?.isMacdBullishCross == true
                    val indexCross = idxPrevHist != null && idxCurrHist != null && idxPrevHist <= 0.0 && idxCurrHist > 0.0
                    if (stockCross || indexCross) {
                        "${alert.displayLabel} triggered MACD Bullish Crossover (price ₹${fmt2(currentPrice ?: 0.0)})."
                    } else null
                }

                SmartAlertRuleType.MACD_BEAR_CROSS -> {
                    val stockCross = tech?.isMacdBearishCross == true
                    val indexCross = idxPrevHist != null && idxCurrHist != null && idxPrevHist >= 0.0 && idxCurrHist < 0.0
                    if (stockCross || indexCross) {
                        "${alert.displayLabel} triggered MACD Bearish Crossover (price ₹${fmt2(currentPrice ?: 0.0)})."
                    } else null
                }

                SmartAlertRuleType.VOLUME_BREAKOUT ->
                    if ((tech?.relativeVolume ?: 0.0) >= 1.5) {
                        "${alert.displayLabel} Volume Breakout active at ${fmt2(tech!!.relativeVolume!!)}x average."
                    } else null

                SmartAlertRuleType.RESISTANCE_BREAKOUT ->
                    if (stock != null && stock.dayHigh > 0 && stock.price >= stock.dayHigh * 0.995 && stock.changePercent >= 1.2) {
                        "${alert.displayLabel} breaking session resistance ₹${fmt2(stock.dayHigh)} (${fmtSignedPct(stock.changePercent)})."
                    } else null

                SmartAlertRuleType.SUPPORT_BREAKDOWN ->
                    if (stock != null && stock.dayLow > 0 && stock.price <= stock.dayLow * 1.005 && stock.changePercent <= -1.2) {
                        "${alert.displayLabel} breaking session support ₹${fmt2(stock.dayLow)} (${fmtSignedPct(stock.changePercent)})."
                    } else null

                SmartAlertRuleType.UNUSUAL_OI -> {
                    val targetDeriv = if (alert.instrument.contains("BANK", ignoreCase = true)) {
                        validatedLiveDerivatives(bankNiftyDerivatives, nowEpochMs)
                    } else {
                        validatedLiveDerivatives(niftyDerivatives, nowEpochMs)
                    }
                    val oiList = targetDeriv?.unusualOiAlerts.orEmpty()
                    oiList.firstOrNull()?.let { oi ->
                        "Unusual ${oi.indexName} ${fmt0(oi.strikePrice)} ${oi.side} OI spike (${oi.buildup.labelEn}): ${oi.explanation}"
                    }
                }

                SmartAlertRuleType.BREADTH_REVERSAL -> {
                    val targetUniverse = when {
                        alert.instrument.contains("BANK", ignoreCase = true) -> MarketUniverse.BANK_NIFTY
                        alert.instrument.contains("SENSEX", ignoreCase = true) -> MarketUniverse.SENSEX_30
                        alert.instrument.contains("FIN", ignoreCase = true) -> MarketUniverse.FINNIFTY
                        else -> MarketUniverse.NIFTY_50
                    }
                    val b = breadthByUniverse[targetUniverse]
                    when {
                        b == null || b.trackedCount < 10 -> null
                        b.advancingPct >= 65.0 && (b.indexChangePercent ?: 0.0) <= 0.0 ->
                            "${targetUniverse.titleEn} Bullish Breadth Divergence/Reversal: ${b.advancing}↑/${b.declining}↓ (${fmt1(b.advancingPct)}% advancing)."
                        b.decliningPct >= 65.0 && (b.indexChangePercent ?: 0.0) >= 0.0 ->
                            "${targetUniverse.titleEn} Bearish Breadth Divergence/Reversal: ${b.declining}↓/${b.advancing}↑ (${fmt1(b.decliningPct)}% declining)."
                        b.advancingPct >= 75.0 || b.decliningPct >= 75.0 ->
                            "${targetUniverse.titleEn} Strong Breadth Thrust: ${b.advancing}↑ / ${b.declining}↓ (A/D ${fmt2(b.adRatio)})."
                        else -> null
                    }
                }
            }

            if (hitMessage != null) {
                triggered += TriggeredSmartAlert(
                    alert = alert,
                    title = "GLOBALMARKET IQ Alert: ${alert.displayLabel}",
                    message = hitMessage
                )
            }
        }
        return triggered
    }

    // =========================================================================
    // MODULE 19: Intraday AI Market Command Center Aggregator
    // =========================================================================

    fun buildCommandCenterSnapshot(
        indices: Map<String, IndexQuote>,
        macroQuotes: List<MacroQuote>,
        fiiDiiFlow: FiiDiiFlowData?,
        niftyDerivatives: DerivativesChainSnapshot?,
        breadth: MarketBreadthSummary?,
        decision: MarketDecisionSnapshot?,
        sectorRotationIntel: SectorRotationIntelligence,
        breakoutItems: List<BreakoutScannerItem>,
        tradeConfirmations: List<TradeConfirmationResult>,
        economicEvents: List<EconomicCalendarEvent>,
        nowEpochMs: Long = System.currentTimeMillis()
    ): CommandCenterSnapshot {
        val vix = macroQuotes.firstOrNull { it.id == "INDIAVIX" }
        val vixVal = vix?.price
        val hasConfirmed = tradeConfirmations.any { it.stage == TradeConfirmationStage.CONFIRMED }

        val (status, expEn, expHi) = when {
            vixVal != null && (vixVal >= 18.5 || (vix.changePercent ?: 0.0) >= 6.5) -> Triple(
                CommandCenterStatus.HIGH_VOLATILITY,
                "India VIX elevated at ${fmt2(vixVal)} — use smaller position sizes and strict stop losses.",
                "इंडिया VIX ${fmt2(vixVal)} पर ऊंचा है — छोटे पोजीशन साइज और सख्त स्टॉप लॉस रखें।"
            )
            decision == null || decision.isInsufficientData -> Triple(
                CommandCenterStatus.WAIT_FOR_CONFIRMATION,
                "Insufficient live multi-factor alignment — wait for cleaner confirmation.",
                "पर्याप्त लाइव डेटा पुष्टि नहीं — स्पष्ट सिग्नल की प्रतीक्षा करें।"
            )
            decision.bullishProbability >= 55 && (hasConfirmed || decision.conflictingIndicators.isEmpty()) -> Triple(
                CommandCenterStatus.BULLISH,
                "Bullish probability leads at ${decision.bullishProbability}% with supportive breadth & trend.",
                "तेजी की संभावना ${decision.bullishProbability}% के साथ मजबूत है।"
            )
            decision.bearishProbability >= 55 && (hasConfirmed || decision.conflictingIndicators.isEmpty()) -> Triple(
                CommandCenterStatus.BEARISH,
                "Bearish probability leads at ${decision.bearishProbability}% — avoid catching falling knives.",
                "मंदी की संभावना ${decision.bearishProbability}% के साथ हावी है।"
            )
            decision.sidewaysProbability >= 38 -> Triple(
                CommandCenterStatus.SIDEWAYS,
                "Rangebound / Sideways probability at ${decision.sidewaysProbability}% — avoid option buying chop.",
                "बाजार दायरे में (${decision.sidewaysProbability}%) — चॉपी मूव में सावधान रहें।"
            )
            else -> Triple(
                CommandCenterStatus.WAIT_FOR_CONFIRMATION,
                "Mixed indicator cues — wait for 3-stage Trade Confirmation before entering.",
                "मिश्रित संकेत — एंट्री से पहले 3-स्टेज पुष्टि की प्रतीक्षा करें।"
            )
        }

        fun formatIdxTrend(q: IndexQuote?, label: String): String {
            if (q?.price == null) return "$label: UNAVAILABLE"
            val dir = when {
                (q.changePercent ?: 0.0) > 0.2 -> "BULLISH ▲"
                (q.changePercent ?: 0.0) < -0.2 -> "BEARISH ▼"
                else -> "SIDEWAYS ▬"
            }
            return "${fmt2(q.price)} (${fmtSignedPct(q.changePercent)}) • $dir"
        }

        val fiiText = when {
            fiiDiiFlow?.fiiNetCrore == null && fiiDiiFlow?.diiNetCrore == null -> "DATA NOT AVAILABLE (NSE EOD)"
            else -> "FII ₹${fmtSigned(fiiDiiFlow.fiiNetCrore ?: 0.0)} Cr | DII ₹${fmtSigned(fiiDiiFlow.diiNetCrore ?: 0.0)} Cr (${fiiDiiFlow.dataStatus.labelEn})"
        }
        val validNiftyDeriv = validatedLiveDerivatives(niftyDerivatives, nowEpochMs)
        val pcrText = if (validNiftyDeriv?.pcr != null) {
            "Nifty PCR ${fmt2(validNiftyDeriv.pcr)} | Max Pain ${validNiftyDeriv.maxPainStrike?.let { fmt0(it) } ?: "—"}"
        } else {
            "Options OI/PCR: DATA NOT AVAILABLE"
        }
        val breadthText = if (breadth != null && breadth.trackedCount > 0) {
            "Nifty 50: ${breadth.advancing} UP / ${breadth.declining} DN (A/D ${fmt2(breadth.adRatio)})"
        } else {
            "Breadth syncing..."
        }

        val sdf = SimpleDateFormat("dd MMM, hh:mm a 'IST'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("Asia/Kolkata")
        }

        return CommandCenterSnapshot(
            status = status,
            statusExplanationEn = expEn,
            statusExplanationHi = expHi,
            niftyTrendText = formatIdxTrend(indices["^NSEI"], "NIFTY 50"),
            bankNiftyTrendText = formatIdxTrend(indices["^NSEBANK"], "BANK NIFTY"),
            sensexTrendText = formatIdxTrend(indices["^BSESN"], "SENSEX"),
            vixValueText = vixVal?.let { "${fmt2(it)} (${fmtSignedPct(vix.changePercent)})" } ?: "DATA NOT AVAILABLE",
            fiiDiiSentimentText = fiiText,
            optionsPcrOiText = pcrText,
            breadthSummaryText = breadthText,
            strongestSectors = sectorRotationIntel.strongestThree,
            weakestSectors = sectorRotationIntel.weakestThree,
            topBreakoutStocks = breakoutItems.take(6),
            activeConfirmations = tradeConfirmations,
            upcomingEvents = economicEvents.take(4),
            generatedAtIst = sdf.format(Date(nowEpochMs))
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
    private fun fmtSigned(v: Double) = String.format(Locale.US, "%+,.2f", v)
    private fun fmtSignedPct(v: Double?) = if (v == null) "—" else String.format(Locale.US, "%+.2f%%", v)
}
