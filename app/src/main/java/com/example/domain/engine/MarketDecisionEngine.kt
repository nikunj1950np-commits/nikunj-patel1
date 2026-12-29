package com.example.domain.engine

import com.example.domain.config.ClockSkew
import com.example.domain.model.DataStatus
import com.example.domain.model.DerivativesChainSnapshot
import com.example.domain.model.FactorImpact
import com.example.domain.model.FiiDiiFlowData
import com.example.domain.model.IndexQuote
import com.example.domain.model.MacroQuote
import com.example.domain.model.MarketBreadthSummary
import com.example.domain.model.MarketDecisionSnapshot
import com.example.domain.model.MarketFactorItem
import com.example.domain.model.MarketUniverse
import com.example.domain.model.MovementDirection
import com.example.domain.model.NewsSentiment
import com.example.domain.model.OfficialNewsItem
import com.example.domain.model.OptionDecisionAction
import com.example.domain.model.SectorMetrics
import com.example.domain.model.TradingDecisionSignal
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Module 1 & Module 2 Engine:
 * - Tracks all 15 Indian & Global market factors with source, timestamp, status & impact.
 * - Uses a transparent, de-correlated grouped weighted model so correlated indicators
 *   (e.g. Breadth + Sectors, or EMA + RSI + MACD) are NOT double-counted as independent evidence.
 * - Guarantees Bullish + Bearish + Sideways == 100%, or emits INSUFFICIENT DATA when too few
 *   independent groups have verified real data.
 * - Generates strict BUY CE / BUY PE / WAIT decisions for NIFTY 50, BANK NIFTY & SENSEX,
 *   never inventing option premiums/strikes and defaulting to WAIT whenever data is delayed,
 *   unavailable, sideways, or indicators conflict.
 */
object MarketDecisionEngine {

    // De-correlated factor group weights (sum = 1.0 across independent evidence buckets)
    private val GROUP_WEIGHTS = mapOf(
        "INSTITUTIONAL_FLOW" to 0.16,  // Factors 1, 2 (FII + DII cash)
        "GLOBAL_EQUITIES" to 0.14,     // Factors 3, 4 (GIFT NIFTY + US Nasdaq/S&P/Dow)
        "VOLATILITY" to 0.08,          // Factor 5 (India VIX)
        "DERIVATIVES" to 0.14,         // Factors 6, 7, 8 (Futures OI, Option Chain/PCR/Max Pain, Call/Put Writing)
        "MARKET_BREADTH" to 0.16,      // Factors 9, 10 (Nifty/Sensex/500 Breadth + Sector Breadth)
        "MACRO_FX_CRUDE" to 0.10,      // Factors 11, 12 (USD/INR + Crude Oil)
        "POLICY_NEWS" to 0.08,         // Factor 13 (India & US govt/economic/corporate news)
        "INDEX_TECHNICALS" to 0.14     // Factors 14, 15 (EMA 9/21, RSI 14, MACD, VWAP, Price Action/Vol)
    )

    private const val MIN_INDEPENDENT_GROUPS_REQUIRED = 4

    fun computeDecisionSnapshot(
        indices: Map<String, IndexQuote>,
        indexDailyBars: Map<String, List<OhlcvBar>>,
        macroQuotes: List<MacroQuote>,
        fiiDiiFlow: FiiDiiFlowData?,
        niftyDerivatives: DerivativesChainSnapshot?,
        bankNiftyDerivatives: DerivativesChainSnapshot?,
        breadthByUniverse: Map<MarketUniverse, MarketBreadthSummary>,
        sectorMetrics: List<SectorMetrics>,
        officialNews: List<OfficialNewsItem>,
        nowEpochMs: Long = System.currentTimeMillis(),
        indexDailyBarsStatus: Map<String, DataStatus> = emptyMap(),
        indexDailyBarsUpdatedMs: Map<String, Long> = emptyMap()
    ): MarketDecisionSnapshot {
        val macroById = macroQuotes.associateBy { it.id }
        val resolvedVix = resolveAuthoritativeIndiaVix(
            indices = indices,
            macroById = macroById,
            nowEpochMs = nowEpochMs
        )
        val nifty = indices["^NSEI"]
        val bankNifty = indices["^NSEBANK"]
        val sensex = indices["^BSESN"]
        val niftyBars = indexDailyBars["^NSEI"].orEmpty()
        val bankBars = indexDailyBars["^NSEBANK"].orEmpty()
        val sensexBars = indexDailyBars["^BSESN"].orEmpty()

        val niftyTech = computeIndexTechnicals(nifty, niftyBars)
        val bankTech = computeIndexTechnicals(bankNifty, bankBars)
        val sensexTech = computeIndexTechnicals(sensex, sensexBars)

        val niftyLevels = computeSupportResistanceLevels(niftyBars, nifty?.price)
        val sensexLevels = computeSupportResistanceLevels(sensexBars, sensex?.price)
        val bankLevels = computeSupportResistanceLevels(bankBars, bankNifty?.price)

        val factors = buildFifteenFactors(
            fiiDiiFlow = fiiDiiFlow,
            macroById = macroById,
            resolvedVix = resolvedVix,
            niftyDerivatives = niftyDerivatives,
            bankNiftyDerivatives = bankNiftyDerivatives,
            breadthByUniverse = breadthByUniverse,
            sectorMetrics = sectorMetrics,
            officialNews = officialNews,
            niftyQuote = nifty,
            niftyBars = niftyBars,
            niftyTech = niftyTech,
            niftyLevels = niftyLevels,
            nowEpochMs = nowEpochMs,
            indexDailyBarsStatus = indexDailyBarsStatus,
            indexDailyBarsUpdatedMs = indexDailyBarsUpdatedMs
        )

        // De-correlated group aggregation: average available factors within each group first
        val groupScores = mutableMapOf<String, Double>()
        for ((groupId, _) in GROUP_WEIGHTS) {
            val avail = factors.filter { it.groupId == groupId && it.isAvailable }
            if (avail.isNotEmpty()) {
                groupScores[groupId] = avail.map { it.normalizedScore }.average().coerceIn(-1.0, 1.0)
            }
        }

        val availableGroups = groupScores.size
        val isInsufficient = availableGroups < MIN_INDEPENDENT_GROUPS_REQUIRED

        val (bullishProb, bearishProb, sidewaysProb) = if (isInsufficient) {
            Triple(0, 0, 0)
        } else {
            computeCalibratedProbabilities(groupScores)
        }

        val missingWarnings = factors
            .filter { !it.isAvailable }
            .map { "#${it.number} ${it.titleEn}: DATA NOT AVAILABLE (${it.detailNote})" }

        val bullishReasons = factors
            .filter { it.isAvailable && it.impact == FactorImpact.POSITIVE }
            .sortedByDescending { it.normalizedScore }
            .take(5)
            .map { "${it.titleEn}: ${it.currentValue} (${it.detailNote})" }

        val bearishReasons = factors
            .filter { it.isAvailable && it.impact == FactorImpact.NEGATIVE }
            .sortedBy { it.normalizedScore }
            .take(5)
            .map { "${it.titleEn}: ${it.currentValue} (${it.detailNote})" }

        val conflicting = buildList {
            if (bullishReasons.isNotEmpty() && bearishReasons.isNotEmpty()) {
                add("Bullish signals (${bullishReasons.size}) conflict with bearish pressure (${bearishReasons.size}).")
            }
            val niftyPct = nifty?.changePercent
            val n50Breadth = breadthByUniverse[MarketUniverse.NIFTY_50]
            if (niftyPct != null && n50Breadth != null && n50Breadth.trackedCount > 0) {
                if (niftyPct > 0.1 && n50Breadth.decliningPct >= 55.0) {
                    add("Index-Breadth Divergence: Nifty +${fmt2(niftyPct)}% while ${fmt1(n50Breadth.decliningPct)}% constituents decline.")
                } else if (niftyPct < -0.1 && n50Breadth.advancingPct >= 55.0) {
                    add("Index-Breadth Divergence: Nifty ${fmt2(niftyPct)}% while ${fmt1(n50Breadth.advancingPct)}% constituents advance.")
                }
            }
            val vix = if (resolvedVix.isAvailable) resolvedVix.price else null
            if (vix != null && vix >= 18.0) {
                add("Elevated India VIX (${fmt2(vix)}) increases intraday whipsaw and option-premium risk.")
            }
        }

        val risks = buildList {
            if (missingWarnings.isNotEmpty()) {
                add("${missingWarnings.size} of 15 factors currently unavailable or EOD-only; exercise position-size discipline.")
            }
            val crudePct = macroById["BRENT"]?.changePercent
            if (crudePct != null && crudePct >= 1.5) {
                add("Brent Crude surge (+${fmt2(crudePct)}%) creates inflation & margin headwind for Indian equities.")
            }
            val usdinrPct = macroById["USDINR"]?.changePercent
            if (usdinrPct != null && usdinrPct >= 0.35) {
                add("USD/INR weakening (+${fmt2(usdinrPct)}%) can trigger FII outflow pressure.")
            }
            val vix = if (resolvedVix.isAvailable) resolvedVix.price else null
            if (vix != null && vix >= 16.0) {
                add("India VIX at ${fmt2(vix)} signals wider intraday stop-loss swings.")
            }
            if (isEmpty()) {
                add("Monitor RBI/Fed announcements, US session handover, and institutional cash flows for sudden regime shifts.")
            }
        }

        val (sentimentEn, sentimentHi) = when {
            isInsufficient -> "INSUFFICIENT DATA" to "अपर्याप्त डेटा"
            bullishProb >= 55 -> "BULLISH BIAS ($bullishProb%)" to "तेजी का रुझान ($bullishProb%)"
            bearishProb >= 55 -> "BEARISH BIAS ($bearishProb%)" to "मंदी का रुझान ($bearishProb%)"
            else -> "SIDEWAYS / RANGEBOUND ($sidewaysProb%)" to "साइडवेज़ / दायरे में ($sidewaysProb%)"
        }

        val usAvg = listOfNotNull(
            macroById["NASDAQ"]?.changePercent,
            macroById["SP500"]?.changePercent,
            macroById["DOW"]?.changePercent
        ).takeIf { it.isNotEmpty() }?.average()

        val openingBias = when {
            isInsufficient -> "INSUFFICIENT DATA — verify global & GIFT NIFTY feeds before opening bell."
            usAvg != null && usAvg > 0.6 -> "Positive / Gap-Up Watch (US markets avg +${fmt2(usAvg)}%; confirm against GIFT NIFTY)."
            usAvg != null && usAvg < -0.6 -> "Negative / Gap-Down Watch (US markets avg ${fmt2(usAvg)}%; confirm against GIFT NIFTY)."
            bullishProb > bearishProb + 12 -> "Mildly Positive Opening Bias (watch first 15m opening range breakout)."
            bearishProb > bullishProb + 12 -> "Mildly Negative Opening Bias (watch opening low hold vs breakdown)."
            else -> "Flat / Two-Way Opening Bias (wait for opening 15m range resolution)."
        }

        val intradayDir = when {
            isInsufficient -> "INSUFFICIENT DATA — WAIT"
            bullishProb >= 58 && conflicting.isEmpty() -> "Upward Trend Continuation on Pullbacks"
            bearishProb >= 58 && conflicting.isEmpty() -> "Downward Pressure / Sell-on-Rise Structure"
            else -> "Choppy / Mean-Reverting Intraday Range — Prefer Confirmation"
        }

        val bankOutlook = buildIndexOutlook("BANK NIFTY", bankNifty, bankTech, bankNiftyDerivatives, nowEpochMs)
        val sensexOutlook = buildIndexOutlook("SENSEX", sensex, sensexTech, null, nowEpochMs)

        // Module 2: AI Trading Decisions for NIFTY 50 & SENSEX (Scope Lock)
        val tradingDecisions = listOf(
            buildTradingDecision(
                instrument = "NIFTY 50",
                quote = nifty,
                bars = niftyBars,
                tech = niftyTech,
                levels = niftyLevels,
                derivatives = niftyDerivatives,
                breadth = breadthByUniverse[MarketUniverse.NIFTY_50],
                bullishProb = bullishProb,
                bearishProb = bearishProb,
                isInsufficientData = isInsufficient,
                nowEpochMs = nowEpochMs
            ),
            buildTradingDecision(
                instrument = "SENSEX",
                quote = sensex,
                bars = sensexBars,
                tech = sensexTech,
                levels = sensexLevels,
                derivatives = null,
                breadth = breadthByUniverse[MarketUniverse.SENSEX_30],
                bullishProb = bullishProb,
                bearishProb = bearishProb,
                isInsufficientData = isInsufficient,
                nowEpochMs = nowEpochMs
            )
        )

        return MarketDecisionSnapshot(
            isInsufficientData = isInsufficient,
            availableGroupCount = availableGroups,
            totalGroupCount = GROUP_WEIGHTS.size,
            bullishProbability = bullishProb,
            bearishProbability = bearishProb,
            sidewaysProbability = sidewaysProb,
            overallSentimentEn = sentimentEn,
            overallSentimentHi = sentimentHi,
            expectedNiftyOpeningBias = openingBias,
            intradayMarketDirection = intradayDir,
            bankNiftyOutlook = bankOutlook,
            sensexOutlook = sensexOutlook,
            strongestThreeSectors = sectorMetrics.filter { it.totalConstituents > 0 }.take(3),
            weakestThreeSectors = sectorMetrics.filter { it.totalConstituents > 0 }.takeLast(3).reversed(),
            niftySupports = niftyLevels.first,
            niftyResistances = niftyLevels.second,
            sensexSupports = sensexLevels.first,
            sensexResistances = sensexLevels.second,
            bullishReasons = bullishReasons,
            bearishReasons = bearishReasons,
            conflictingIndicators = conflicting,
            marketRisks = risks,
            factors = factors,
            tradingDecisions = tradingDecisions,
            missingDataWarnings = missingWarnings,
            generatedAtIst = formatIstNow(nowEpochMs),
            lastUpdatedEpochMs = nowEpochMs
        )
    }

    private fun buildFifteenFactors(
        fiiDiiFlow: FiiDiiFlowData?,
        macroById: Map<String, MacroQuote>,
        resolvedVix: ResolvedIndiaVix,
        niftyDerivatives: DerivativesChainSnapshot?,
        bankNiftyDerivatives: DerivativesChainSnapshot?,
        breadthByUniverse: Map<MarketUniverse, MarketBreadthSummary>,
        sectorMetrics: List<SectorMetrics>,
        officialNews: List<OfficialNewsItem>,
        niftyQuote: IndexQuote?,
        niftyBars: List<OhlcvBar>,
        niftyTech: IndexTechSummary,
        niftyLevels: Pair<List<Double>, List<Double>>,
        nowEpochMs: Long,
        indexDailyBarsStatus: Map<String, DataStatus> = emptyMap(),
        indexDailyBarsUpdatedMs: Map<String, Long> = emptyMap()
    ): List<MarketFactorItem> {
        val list = mutableListOf<MarketFactorItem>()

        // 1. FII/FPI Cash Market Buying & Selling
        val fiiNet = fiiDiiFlow?.fiiNetCrore
        val fiiAvail = fiiNet != null && fiiDiiFlow?.dataStatus != DataStatus.UNAVAILABLE
        val fiiStatus = if (!fiiAvail) {
            DataStatus.UNAVAILABLE
        } else {
            fiiDiiFlow?.dataStatus?.takeIf { it != DataStatus.LIVE } ?: DataStatus.EOD
        }
        val fiiUpdatedMs = if (fiiAvail) {
            fiiDiiFlow?.lastUpdatedEpochMs?.takeIf { it in 1L..(nowEpochMs + ClockSkew.MAX_FUTURE_SKEW_MS) } ?: 0L
        } else 0L
        list += MarketFactorItem(
            number = 1, id = "FII_CASH",
            titleEn = "FII / FPI Cash Flow", titleHi = "FII / FPI कैश प्रवाह",
            groupId = "INSTITUTIONAL_FLOW",
            currentValue = if (fiiAvail) "Net ₹${fmtSigned(fiiNet)} Cr" else "DATA NOT AVAILABLE",
            previousValue = if (fiiAvail) {
                fiiDiiFlow?.fiiBuyCrore?.let { "Buy ₹${fmt0(it)} / Sell ₹${fmt0(fiiDiiFlow.fiiSellCrore ?: 0.0)}" } ?: "—"
            } else "—",
            direction = when {
                !fiiAvail -> MovementDirection.UNKNOWN
                fiiNet!! > 100 -> MovementDirection.UP
                fiiNet < -100 -> MovementDirection.DOWN
                else -> MovementDirection.FLAT
            },
            dataSource = fiiDiiFlow?.source ?: "NSE India Official",
            lastUpdatedEpochMs = fiiUpdatedMs,
            dataStatus = fiiStatus,
            impact = when {
                !fiiAvail -> FactorImpact.NEUTRAL
                fiiNet!! > 250 -> FactorImpact.POSITIVE
                fiiNet < -250 -> FactorImpact.NEGATIVE
                else -> FactorImpact.NEUTRAL
            },
            normalizedScore = if (fiiAvail) (fiiNet!! / 2500.0).coerceIn(-1.0, 1.0) else 0.0,
            isAvailable = fiiAvail,
            detailNote = fiiDiiFlow?.statusNote ?: "Provisional EOD NSE institutional flow unavailable."
        )

        // 2. DII Cash Market Buying & Selling
        val diiNet = fiiDiiFlow?.diiNetCrore
        val diiAvail = diiNet != null && fiiDiiFlow?.dataStatus != DataStatus.UNAVAILABLE
        val diiStatus = if (!diiAvail) {
            DataStatus.UNAVAILABLE
        } else {
            fiiDiiFlow?.dataStatus?.takeIf { it != DataStatus.LIVE } ?: DataStatus.EOD
        }
        val diiUpdatedMs = if (diiAvail) {
            fiiDiiFlow?.lastUpdatedEpochMs?.takeIf { it in 1L..(nowEpochMs + ClockSkew.MAX_FUTURE_SKEW_MS) } ?: 0L
        } else 0L
        list += MarketFactorItem(
            number = 2, id = "DII_CASH",
            titleEn = "DII Cash Flow", titleHi = "DII कैश प्रवाह",
            groupId = "INSTITUTIONAL_FLOW",
            currentValue = if (diiAvail) "Net ₹${fmtSigned(diiNet)} Cr" else "DATA NOT AVAILABLE",
            previousValue = if (diiAvail) {
                fiiDiiFlow?.diiBuyCrore?.let { "Buy ₹${fmt0(it)} / Sell ₹${fmt0(fiiDiiFlow.diiSellCrore ?: 0.0)}" } ?: "—"
            } else "—",
            direction = when {
                !diiAvail -> MovementDirection.UNKNOWN
                diiNet!! > 100 -> MovementDirection.UP
                diiNet < -100 -> MovementDirection.DOWN
                else -> MovementDirection.FLAT
            },
            dataSource = fiiDiiFlow?.source ?: "NSE India Official",
            lastUpdatedEpochMs = diiUpdatedMs,
            dataStatus = diiStatus,
            impact = when {
                !diiAvail -> FactorImpact.NEUTRAL
                diiNet!! > 250 -> FactorImpact.POSITIVE
                diiNet < -250 -> FactorImpact.NEGATIVE
                else -> FactorImpact.NEUTRAL
            },
            normalizedScore = if (diiAvail) (diiNet!! / 2500.0).coerceIn(-1.0, 1.0) else 0.0,
            isAvailable = diiAvail,
            detailNote = if (diiAvail) "Domestic institutional cash absorption (EOD)." else (fiiDiiFlow?.statusNote ?: "NSE EOD cash flow unavailable.")
        )

        // 3. GIFT NIFTY
        val gift = macroById["GIFTNIFTY"]
        val giftStatus = gift?.dataStatus ?: DataStatus.UNAVAILABLE
        val giftAvail = gift?.price != null &&
            giftStatus != DataStatus.UNAVAILABLE &&
            giftStatus != DataStatus.STALE
        list += MarketFactorItem(
            number = 3, id = "GIFT_NIFTY",
            titleEn = "GIFT NIFTY Movement", titleHi = "GIFT निफ्टी चाल",
            groupId = "GLOBAL_EQUITIES",
            currentValue = if (giftAvail) "${fmt2(gift!!.price!!)} (${fmtSignedPct(gift.changePercent)})" else "DATA NOT AVAILABLE",
            previousValue = "NSE IX / GIFT City",
            direction = if (giftAvail) directionFromPct(gift?.changePercent) else MovementDirection.UNKNOWN,
            dataSource = gift?.source ?: "NSE IX (Requires authorized feed)",
            lastUpdatedEpochMs = gift?.lastUpdatedEpochMs ?: 0L,
            dataStatus = giftStatus,
            impact = if (giftAvail) impactFromPct(gift?.changePercent, 0.25) else FactorImpact.NEUTRAL,
            normalizedScore = if (giftAvail) gift?.changePercent?.let { (it / 1.5).coerceIn(-1.0, 1.0) } ?: 0.0 else 0.0,
            isAvailable = giftAvail,
            detailNote = when {
                giftAvail -> "Offshore Nifty futures cue."
                giftStatus == DataStatus.STALE -> "GIFT NIFTY quote is stale — withheld from scoring."
                else -> "Authorized NSE IX / broker feed required for live GIFT NIFTY."
            }
        )

        // 4. US Markets: Nasdaq, S&P 500, Dow Jones
        val nasdaq = macroById["NASDAQ"]
        val sp500 = macroById["SP500"]
        val dow = macroById["DOW"]
        val activeUsQuotes = listOfNotNull(nasdaq, sp500, dow).filter {
            it.dataStatus != DataStatus.UNAVAILABLE && it.dataStatus != DataStatus.STALE
        }
        val activeNasdaq = nasdaq?.takeIf { it.dataStatus != DataStatus.UNAVAILABLE && it.dataStatus != DataStatus.STALE }
        val activeSp500 = sp500?.takeIf { it.dataStatus != DataStatus.UNAVAILABLE && it.dataStatus != DataStatus.STALE }
        val activeDow = dow?.takeIf { it.dataStatus != DataStatus.UNAVAILABLE && it.dataStatus != DataStatus.STALE }
        val usPcts = listOfNotNull(activeNasdaq?.changePercent, activeSp500?.changePercent, activeDow?.changePercent)
        val usAvg = usPcts.takeIf { it.isNotEmpty() }?.average()
        val usDisplay = buildList {
            activeNasdaq?.changePercent?.let { add("NDQ ${fmtSignedPct(it)}") }
            activeSp500?.changePercent?.let { add("S&P ${fmtSignedPct(it)}") }
            activeDow?.changePercent?.let { add("DOW ${fmtSignedPct(it)}") }
        }.joinToString(" | ").ifBlank { "DATA NOT AVAILABLE" }
        val usStatus = activeSp500?.dataStatus
            ?: activeUsQuotes.firstOrNull()?.dataStatus
            ?: sp500?.dataStatus
            ?: nasdaq?.dataStatus
            ?: dow?.dataStatus
            ?: DataStatus.UNAVAILABLE
        list += MarketFactorItem(
            number = 4, id = "US_MARKETS",
            titleEn = "US Markets (Nasdaq / S&P 500 / Dow)", titleHi = "अमेरिकी बाजार (Nasdaq / S&P / Dow)",
            groupId = "GLOBAL_EQUITIES",
            currentValue = usDisplay,
            previousValue = usAvg?.let { "Composite ${fmtSignedPct(it)}" } ?: "—",
            direction = directionFromPct(usAvg),
            dataSource = activeSp500?.source ?: activeUsQuotes.firstOrNull()?.source ?: sp500?.source ?: "Global Macro Feed Unavailable",
            lastUpdatedEpochMs = activeSp500?.lastUpdatedEpochMs ?: activeUsQuotes.firstOrNull()?.lastUpdatedEpochMs ?: sp500?.lastUpdatedEpochMs ?: 0L,
            dataStatus = usStatus,
            impact = impactFromPct(usAvg, 0.30),
            normalizedScore = usAvg?.let { (it / 1.8).coerceIn(-1.0, 1.0) } ?: 0.0,
            isAvailable = usAvg != null,
            detailNote = if (usAvg != null) {
                "US equity risk-on/risk-off cue for Nifty IT & FII flows."
            } else {
                "US equity quotes unavailable or stale — withheld from scoring."
            }
        )

        // 5. India VIX (rising VIX = negative/risk-off for equities)
        list += buildIndiaVixFactor(resolvedVix)

        // 6. NIFTY 50 Futures OI (Long/Short Buildup & Covering/Unwinding)
        val niftyDerivValidation = niftyDerivatives?.let {
            MarketSessionEngine.validateIntradayData(
                dataStatus = it.dataStatus,
                dataTimestampEpochMs = it.lastUpdatedEpochMs,
                nowEpochMs = nowEpochMs
            )
        }
        val activeNiftyDeriv = if (niftyDerivValidation?.isValid == true) niftyDerivatives else null
        val (invalidNiftyStatus, invalidNiftyTs) = invalidDerivativesStatusAndTs(niftyDerivatives, niftyDerivValidation)

        val futSourceDeriv = if (activeNiftyDeriv?.futuresOi != null) activeNiftyDeriv else null
        val futOi = futSourceDeriv?.futuresOi
        val futOiChg = futSourceDeriv?.futuresOiChangePct
        val niftyChg = niftyQuote?.changePercent
        val (futImpact, futScore, futNote) = when {
            futOi == null -> Triple(
                FactorImpact.NEUTRAL,
                0.0,
                when {
                    niftyDerivatives?.dataStatus == DataStatus.REST_SNAPSHOT && niftyDerivatives.futuresOi == null ->
                        "NIFTY 50 Futures OI feed not wired (Upstox Option Chain returns options only). ${niftyDerivatives.statusNote}"
                    niftyDerivatives?.dataStatus == DataStatus.REST_SNAPSHOT ->
                        "REST_SNAPSHOT withheld from live scoring (requires LIVE WS feed ≤15m). ${niftyDerivatives.statusNote}"
                    niftyDerivatives != null && niftyDerivatives.futuresOi == null && niftyDerivatives.pcr != null ->
                        "NIFTY 50 Futures OI feed not wired (options chain present without futures OI)."
                    else ->
                        niftyDerivValidation?.failureReasonEn?.let { "$it — requires LIVE Upstox F&O feed (≤15m)." }
                            ?: niftyDerivatives?.statusNote
                            ?: "Requires Upstox F&O / Broker WebSocket feed."
                }
            )
            futOiChg != null && niftyChg != null && niftyChg > 0.15 && futOiChg > 1.0 ->
                Triple(FactorImpact.POSITIVE, 0.65, "Long Buildup (Price UP + OI UP)")
            futOiChg != null && niftyChg != null && niftyChg < -0.15 && futOiChg > 1.0 ->
                Triple(FactorImpact.NEGATIVE, -0.65, "Short Buildup (Price DOWN + OI UP)")
            futOiChg != null && niftyChg != null && niftyChg > 0.15 && futOiChg < -1.0 ->
                Triple(FactorImpact.POSITIVE, 0.30, "Short Covering (Price UP + OI DOWN)")
            futOiChg != null && niftyChg != null && niftyChg < -0.15 && futOiChg < -1.0 ->
                Triple(FactorImpact.NEGATIVE, -0.30, "Long Unwinding (Price DOWN + OI DOWN)")
            else -> Triple(FactorImpact.NEUTRAL, 0.0, futSourceDeriv?.statusNote ?: "Neutral Futures OI positioning.")
        }
        val restOrEodDeriv = niftyDerivatives?.takeIf {
            it.dataStatus == DataStatus.REST_SNAPSHOT || it.dataStatus == DataStatus.EOD
        }
        val futDisplayValue = when {
            futOi != null -> "OI $futOi (${fmtSignedPct(futOiChg)})"
            restOrEodDeriv?.futuresOi != null ->
                "OI ${restOrEodDeriv.futuresOi} (${fmtSignedPct(restOrEodDeriv.futuresOiChangePct)}) (${restOrEodDeriv.dataStatus.name})"
            else -> "DATA NOT AVAILABLE"
        }
        list += MarketFactorItem(
            number = 6, id = "FUTURES_OI",
            titleEn = "NIFTY 50 Futures OI", titleHi = "निफ्टी 50 फ्यूचर्स OI",
            groupId = "DERIVATIVES",
            currentValue = futDisplayValue,
            previousValue = "—",
            direction = directionFromPct(futOiChg),
            dataSource = futSourceDeriv?.source ?: niftyDerivatives?.source ?: "Upstox V2 Derivatives",
            lastUpdatedEpochMs = futSourceDeriv?.lastUpdatedEpochMs ?: invalidNiftyTs,
            dataStatus = futSourceDeriv?.dataStatus ?: invalidNiftyStatus,
            impact = futImpact,
            normalizedScore = futScore,
            isAvailable = futOi != null,
            detailNote = futNote
        )

        // 7. NIFTY 50 Option Chain, PCR & Max Pain
        val pcr = activeNiftyDeriv?.pcr
        val maxPain = activeNiftyDeriv?.maxPainStrike
        val pcrScore = pcr?.let {
            when {
                it in 1.05..1.45 -> 0.7
                it > 1.55 -> -0.25 // overbought
                it < 0.75 -> -0.75
                else -> 0.0
            }
        } ?: 0.0
        val pcrDisplayValue = when {
            pcr != null -> "PCR ${fmt2(pcr)} | Max Pain ${maxPain?.let { fmt0(it) } ?: "—"}"
            restOrEodDeriv?.pcr != null ->
                "PCR ${fmt2(restOrEodDeriv.pcr)} | Max Pain ${restOrEodDeriv.maxPainStrike?.let { fmt0(it) } ?: "—"} (${restOrEodDeriv.dataStatus.name})"
            else -> "DATA NOT AVAILABLE"
        }
        list += MarketFactorItem(
            number = 7, id = "OPTION_CHAIN_PCR",
            titleEn = "Option Chain, PCR & Max Pain", titleHi = "ऑप्शन चेन, PCR और मैक्स पेन",
            groupId = "DERIVATIVES",
            currentValue = pcrDisplayValue,
            previousValue = "—",
            direction = when {
                pcr == null -> MovementDirection.UNKNOWN
                pcr > 1.05 -> MovementDirection.UP
                pcr < 0.85 -> MovementDirection.DOWN
                else -> MovementDirection.FLAT
            },
            dataSource = activeNiftyDeriv?.source ?: niftyDerivatives?.source ?: "Upstox V2 Option Chain",
            lastUpdatedEpochMs = if (pcr != null) activeNiftyDeriv.lastUpdatedEpochMs else invalidNiftyTs,
            dataStatus = if (pcr != null) activeNiftyDeriv.dataStatus else invalidNiftyStatus,
            impact = when {
                pcr == null -> FactorImpact.NEUTRAL
                pcr in 1.05..1.45 -> FactorImpact.POSITIVE
                pcr < 0.8 -> FactorImpact.NEGATIVE
                else -> FactorImpact.NEUTRAL
            },
            normalizedScore = pcrScore,
            isAvailable = pcr != null,
            detailNote = if (pcr != null) {
                activeNiftyDeriv.statusNote
            } else {
                when {
                    niftyDerivatives?.dataStatus == DataStatus.REST_SNAPSHOT ->
                        "REST_SNAPSHOT withheld from live scoring (requires LIVE WS feed ≤15m). ${niftyDerivatives.statusNote}"
                    else ->
                        niftyDerivValidation?.failureReasonEn?.let { "$it — requires fresh LIVE option chain (≤15m)." }
                            ?: niftyDerivatives?.statusNote
                            ?: "Upstox Option Chain unavailable or token required."
                }
            }
        )

        // 8. Call Writing & Put Writing
        val callWrite = activeNiftyDeriv?.callWritingChange
        val putWrite = activeNiftyDeriv?.putWritingChange
        val writingAvail = callWrite != null && putWrite != null
        val writingScore = if (writingAvail) {
            val diff = (putWrite!! - callWrite!!).toDouble()
            val denom = (abs(putWrite) + abs(callWrite)).coerceAtLeast(1L).toDouble()
            (diff / denom).coerceIn(-1.0, 1.0)
        } else 0.0
        val writingDisplayValue = when {
            writingAvail -> "CE Δ$callWrite | PE Δ$putWrite"
            restOrEodDeriv?.callWritingChange != null && restOrEodDeriv.putWritingChange != null ->
                "CE Δ${restOrEodDeriv.callWritingChange} | PE Δ${restOrEodDeriv.putWritingChange} (${restOrEodDeriv.dataStatus.name})"
            else -> "DATA NOT AVAILABLE"
        }
        list += MarketFactorItem(
            number = 8, id = "CALL_PUT_WRITING",
            titleEn = "Call Writing vs Put Writing", titleHi = "कॉल राइटिंग बनाम पुट राइटिंग",
            groupId = "DERIVATIVES",
            currentValue = writingDisplayValue,
            previousValue = if (writingAvail) {
                activeNiftyDeriv?.highestCallOiStrike?.let { "Res ${fmt0(it)} / Sup ${fmt0(activeNiftyDeriv.highestPutOiStrike ?: 0.0)}" } ?: "—"
            } else "—",
            direction = when {
                !writingAvail -> MovementDirection.UNKNOWN
                writingScore > 0.15 -> MovementDirection.UP
                writingScore < -0.15 -> MovementDirection.DOWN
                else -> MovementDirection.FLAT
            },
            dataSource = activeNiftyDeriv?.source ?: niftyDerivatives?.source ?: "Upstox V2 Option Chain",
            lastUpdatedEpochMs = if (writingAvail) activeNiftyDeriv!!.lastUpdatedEpochMs else invalidNiftyTs,
            dataStatus = if (writingAvail) activeNiftyDeriv!!.dataStatus else invalidNiftyStatus,
            impact = when {
                !writingAvail -> FactorImpact.NEUTRAL
                writingScore > 0.2 -> FactorImpact.POSITIVE
                writingScore < -0.2 -> FactorImpact.NEGATIVE
                else -> FactorImpact.NEUTRAL
            },
            normalizedScore = writingScore,
            isAvailable = writingAvail,
            detailNote = if (writingAvail) {
                "Stronger Put writing signals floor support; Call writing caps upside."
            } else {
                when {
                    niftyDerivatives?.dataStatus == DataStatus.REST_SNAPSHOT ->
                        "REST_SNAPSHOT withheld from live scoring (requires LIVE WS feed ≤15m). ${niftyDerivatives.statusNote}"
                    else ->
                        niftyDerivValidation?.failureReasonEn?.let { "$it — requires fresh LIVE option chain (≤15m)." }
                            ?: niftyDerivatives?.statusNote
                            ?: "Requires fresh Upstox Option Chain feed."
                }
            }
        )

        // 9. NIFTY 50, SENSEX & NIFTY 500 Market Breadth
        val b50 = breadthByUniverse[MarketUniverse.NIFTY_50]
        val bS = breadthByUniverse[MarketUniverse.SENSEX_30]
        val b500 = breadthByUniverse[MarketUniverse.NIFTY_500]
        val b50Status = b50?.dataStatus ?: DataStatus.UNAVAILABLE
        val breadthAvail = b50 != null && b50.trackedCount > 0 &&
            b50Status != DataStatus.UNAVAILABLE && b50Status != DataStatus.STALE
        val breadthScore = if (breadthAvail) {
            ((b50!!.advancingPct - b50.decliningPct) / 60.0).coerceIn(-1.0, 1.0)
        } else 0.0
        val breadthDisplayValue = when {
            breadthAvail -> "N50 ${b50!!.advancing}↑/${b50.declining}↓ | S30 ${bS?.advancing ?: 0}↑/${bS?.declining ?: 0}↓"
            b50 != null && b50.trackedCount > 0 ->
                "Coverage ${b50.trackedCount}/${b50.officialCount} (${fmt1(b50.coveragePct)}%)"
            else -> "DATA NOT AVAILABLE"
        }
        list += MarketFactorItem(
            number = 9, id = "MARKET_BREADTH",
            titleEn = "NIFTY 50, SENSEX & NIFTY 500 Breadth", titleHi = "निफ्टी 50, सेंसेक्स और 500 ब्रेड्थ",
            groupId = "MARKET_BREADTH",
            currentValue = breadthDisplayValue,
            previousValue = b500?.takeIf { it.trackedCount > 0 }?.let { "N500 A/D ${fmt2(it.adRatio)} (${fmt1(it.advancingPct)}% UP)" } ?: "—",
            direction = when {
                !breadthAvail -> MovementDirection.UNKNOWN
                b50!!.advancingPct >= 55 -> MovementDirection.UP
                b50.decliningPct >= 55 -> MovementDirection.DOWN
                else -> MovementDirection.FLAT
            },
            dataSource = b50?.source ?: "NSE Breadth Feed Unavailable",
            lastUpdatedEpochMs = b50?.lastUpdatedEpochMs ?: 0L,
            dataStatus = b50Status,
            impact = when {
                !breadthAvail -> FactorImpact.NEUTRAL
                b50!!.advancingPct >= 60 -> FactorImpact.POSITIVE
                b50.decliningPct >= 60 -> FactorImpact.NEGATIVE
                else -> FactorImpact.NEUTRAL
            },
            normalizedScore = breadthScore,
            isAvailable = breadthAvail,
            detailNote = if (breadthAvail) {
                "Broad participation validates index sustainability."
            } else {
                b50?.coverageNote?.ifBlank { null } ?: "Breadth coverage incomplete, stale, or unavailable — withheld from scoring."
            }
        )

        // 10. Sector-wise Advancing & Declining Stocks
        val activeSectors = sectorMetrics.filter { it.totalConstituents > 0 }
        val secAvail = activeSectors.isNotEmpty()
        val upSectors = activeSectors.count { it.pctChange > 0.1 }
        val dnSectors = activeSectors.count { it.pctChange < -0.1 }
        val secScore = if (secAvail) {
            ((upSectors - dnSectors).toDouble() / activeSectors.size.coerceAtLeast(1)).coerceIn(-1.0, 1.0)
        } else 0.0
        val sectorSampleQuotes = activeSectors.flatMap { listOfNotNull(it.strongestStock, it.weakestStock) }
        val sectorUpdatedMs = if (!secAvail) {
            0L
        } else {
            sectorSampleQuotes.mapNotNull { it.lastUpdatedEpochMs.takeIf { ts -> ts in 1L..(nowEpochMs + ClockSkew.MAX_FUTURE_SKEW_MS) } }.maxOrNull()
                ?: b50?.lastUpdatedEpochMs?.takeIf { it in 1L..(nowEpochMs + ClockSkew.MAX_FUTURE_SKEW_MS) }
                ?: 0L
        }
        val sectorStatus = if (!secAvail) {
            DataStatus.UNAVAILABLE
        } else if (sectorSampleQuotes.isNotEmpty()) {
            val effectiveStatuses = sectorSampleQuotes.map { q ->
                val sanitized = MarketSessionEngine.sanitizeStatusForSymbol(q.symbol, q.dataStatus, nowEpochMs)
                if (sanitized == DataStatus.LIVE &&
                    (q.lastUpdatedEpochMs <= 0L || q.lastUpdatedEpochMs > nowEpochMs || (nowEpochMs - q.lastUpdatedEpochMs) > MarketSessionEngine.SIGNAL_MAX_STALENESS_MS)
                ) {
                    DataStatus.STALE
                } else {
                    sanitized
                }
            }
            when {
                effectiveStatuses.all { it == DataStatus.LIVE } -> DataStatus.LIVE
                effectiveStatuses.any { it == DataStatus.REST_SNAPSHOT || it == DataStatus.LIVE } -> DataStatus.REST_SNAPSHOT
                effectiveStatuses.all { it == DataStatus.EOD } -> DataStatus.EOD
                effectiveStatuses.any { it == DataStatus.STALE } -> DataStatus.STALE
                effectiveStatuses.any { it == DataStatus.DELAYED } -> DataStatus.DELAYED
                else -> effectiveStatuses.first()
            }
        } else if (b50 != null && b50.trackedCount > 0) {
            val sanitizedBreadth = MarketSessionEngine.sanitizeStatusForSymbol("^NSEI", b50.dataStatus, nowEpochMs)
            if (sanitizedBreadth == DataStatus.LIVE &&
                (b50.lastUpdatedEpochMs <= 0L || b50.lastUpdatedEpochMs > nowEpochMs || (nowEpochMs - b50.lastUpdatedEpochMs) > MarketSessionEngine.SIGNAL_MAX_STALENESS_MS)
            ) {
                DataStatus.STALE
            } else sanitizedBreadth
        } else {
            DataStatus.DELAYED
        }
        val secActiveEvidence = secAvail &&
            sectorStatus != DataStatus.UNAVAILABLE &&
            sectorStatus != DataStatus.STALE
        list += MarketFactorItem(
            number = 10, id = "SECTOR_BREADTH",
            titleEn = "15-Sector Advancing vs Declining", titleHi = "15-सेक्टर बढ़त बनाम गिरावट",
            groupId = "MARKET_BREADTH",
            currentValue = if (secActiveEvidence) "$upSectors Bullish / $dnSectors Bearish Sectors" else "DATA NOT AVAILABLE",
            previousValue = activeSectors.firstOrNull()?.takeIf { secActiveEvidence }?.let { "Lead: ${it.sector.shortName} (${fmtSignedPct(it.pctChange)})" } ?: "—",
            direction = when {
                !secActiveEvidence -> MovementDirection.UNKNOWN
                upSectors > dnSectors + 2 -> MovementDirection.UP
                dnSectors > upSectors + 2 -> MovementDirection.DOWN
                else -> MovementDirection.FLAT
            },
            dataSource = if (secActiveEvidence) "NSE 15-Sector Scanner" else "NSE 15-Sector Scanner Unavailable",
            lastUpdatedEpochMs = sectorUpdatedMs,
            dataStatus = sectorStatus,
            impact = when {
                !secActiveEvidence -> FactorImpact.NEUTRAL
                upSectors >= 10 -> FactorImpact.POSITIVE
                dnSectors >= 10 -> FactorImpact.NEGATIVE
                else -> FactorImpact.NEUTRAL
            },
            normalizedScore = if (secActiveEvidence) secScore else 0.0,
            isAvailable = secActiveEvidence,
            detailNote = if (secActiveEvidence) {
                "Grouped with Market Breadth to avoid double-counting correlated stock moves."
            } else {
                "Sector breadth quotes are unavailable or stale — withheld from scoring."
            }
        )

        // 11. USD/INR Exchange Rate (rising USD/INR = weaker Rupee = mild negative for Indian market)
        val usdinr = macroById["USDINR"]
        val usdinrStatus = usdinr?.dataStatus ?: DataStatus.UNAVAILABLE
        val usdinrAvail = usdinr?.price != null &&
            usdinrStatus != DataStatus.UNAVAILABLE &&
            usdinrStatus != DataStatus.STALE
        list += MarketFactorItem(
            number = 11, id = "USD_INR",
            titleEn = "USD / INR Exchange Rate", titleHi = "USD / INR विनिमय दर",
            groupId = "MACRO_FX_CRUDE",
            currentValue = if (usdinrAvail) "₹${fmt2(usdinr!!.price!!)} (${fmtSignedPct(usdinr.changePercent)})" else "DATA NOT AVAILABLE",
            previousValue = "Stronger INR supports FIIs",
            direction = if (usdinrAvail) directionFromPct(usdinr?.changePercent) else MovementDirection.UNKNOWN,
            dataSource = usdinr?.source ?: "FX Feed Unavailable",
            lastUpdatedEpochMs = usdinr?.lastUpdatedEpochMs ?: 0L,
            dataStatus = usdinrStatus,
            impact = when {
                !usdinrAvail || usdinr?.changePercent == null -> FactorImpact.NEUTRAL
                usdinr.changePercent > 0.25 -> FactorImpact.NEGATIVE
                usdinr.changePercent < -0.25 -> FactorImpact.POSITIVE
                else -> FactorImpact.NEUTRAL
            },
            normalizedScore = if (usdinrAvail) usdinr?.changePercent?.let { (-it / 0.8).coerceIn(-1.0, 1.0) } ?: 0.0 else 0.0,
            isAvailable = usdinrAvail,
            detailNote = if (usdinrAvail) {
                "Rapid Rupee depreciation pressures FII flows while benefiting IT exporters."
            } else {
                "USD/INR feed unavailable or stale — withheld from scoring."
            }
        )

        // 12. Crude Oil (Brent) & US 10Y Yield — sharp spike is negative for India
        val crude = macroById["BRENT"]
        val ust10y = macroById["UST10Y"]
        val crudeActive = crude?.takeIf {
            it.price != null && it.dataStatus != DataStatus.UNAVAILABLE && it.dataStatus != DataStatus.STALE
        }
        val ust10yActive = ust10y?.takeIf {
            it.price != null && it.dataStatus != DataStatus.UNAVAILABLE && it.dataStatus != DataStatus.STALE
        }
        val crudeAvail = crudeActive != null || ust10yActive != null
        val crudeDisplay = buildList {
            crudeActive?.price?.let { add("$${fmt2(it)} (${fmtSignedPct(crudeActive.changePercent)})") }
            ust10yActive?.price?.let { add("US10Y ${fmt2(it)}%") }
        }.joinToString(" | ").ifBlank { "DATA NOT AVAILABLE" }
        list += MarketFactorItem(
            number = 12, id = "CRUDE_OIL",
            titleEn = "Brent Crude Oil & US 10Y Yield", titleHi = "ब्रेंट कच्चा तेल व US 10Y यील्ड",
            groupId = "MACRO_FX_CRUDE",
            currentValue = crudeDisplay,
            previousValue = "India net oil importer & FII rate cue",
            direction = directionFromPct(crudeActive?.changePercent),
            dataSource = crudeActive?.source ?: ust10yActive?.source ?: crude?.source ?: ust10y?.source ?: "Commodities Feed Unavailable",
            lastUpdatedEpochMs = crudeActive?.lastUpdatedEpochMs ?: ust10yActive?.lastUpdatedEpochMs ?: crude?.lastUpdatedEpochMs ?: ust10y?.lastUpdatedEpochMs ?: 0L,
            dataStatus = crudeActive?.dataStatus ?: ust10yActive?.dataStatus ?: crude?.dataStatus ?: ust10y?.dataStatus ?: DataStatus.UNAVAILABLE,
            impact = when {
                !crudeAvail || (crudeActive?.changePercent == null && ust10yActive?.changePercent == null) -> FactorImpact.NEUTRAL
                (crudeActive?.changePercent ?: 0.0) > 1.2 || (ust10yActive?.changePercent ?: 0.0) > 2.0 -> FactorImpact.NEGATIVE
                (crudeActive?.changePercent ?: 0.0) < -1.2 -> FactorImpact.POSITIVE
                else -> FactorImpact.NEUTRAL
            },
            normalizedScore = if (crudeAvail) crudeActive?.changePercent?.let { (-it / 3.0).coerceIn(-1.0, 1.0) } ?: 0.0 else 0.0,
            isAvailable = crudeAvail,
            detailNote = if (crudeAvail) {
                "Lower crude eases Indian inflation & fiscal deficit; rising US 10Y Treasury yields can pressure EM FII flows."
            } else {
                "Crude/US 10Y feeds unavailable or stale — withheld from scoring."
            }
        )

        // 13. India & US Economic, Government & Corporate News
        val classifiedNews = officialNews.map { item ->
            item to IntradaySuiteEngine.classifyNewsStatus(item.dataStatus, item.publishedEpochMs, nowEpochMs)
        }
        val datedValidNews = classifiedNews.filter { (_, status) -> status != DataStatus.UNAVAILABLE && status != DataStatus.DEMO }
        val usableNews = datedValidNews.filter { (_, status) -> status != DataStatus.STALE }
        val newsAvail = usableNews.isNotEmpty()
        val latestDatedEntry = datedValidNews.maxByOrNull { (item, _) -> item.publishedEpochMs }
        val newsUpdatedMs = latestDatedEntry?.first?.publishedEpochMs?.takeIf { it in 1L..(nowEpochMs + ClockSkew.MAX_FUTURE_SKEW_MS) } ?: 0L
        val newsStatus = when {
            usableNews.isNotEmpty() -> usableNews.maxByOrNull { (item, _) -> item.publishedEpochMs }!!.second
            datedValidNews.isNotEmpty() -> latestDatedEntry!!.second
            else -> DataStatus.UNAVAILABLE
        }
        val posNews = usableNews.count { (item, _) -> item.quickSentiment == NewsSentiment.POSITIVE }
        val negNews = usableNews.count { (item, _) -> item.quickSentiment == NewsSentiment.NEGATIVE }
        val newsScore = if (newsAvail) {
            ((posNews - negNews).toDouble() / (posNews + negNews + 4).toDouble()).coerceIn(-1.0, 1.0)
        } else 0.0
        list += MarketFactorItem(
            number = 13, id = "INDIA_US_NEWS",
            titleEn = "India & US Govt / Macro News", titleHi = "भारत-अमेरिका नीति व समाचार",
            groupId = "POLICY_NEWS",
            currentValue = when {
                newsAvail -> "${usableNews.size} headlines ($posNews+ / $negNews-)"
                datedValidNews.isNotEmpty() -> "STALE (${datedValidNews.size} items >96h)"
                else -> "DATA NOT AVAILABLE"
            },
            previousValue = "PIB, RBI, SEBI, Fed, White House",
            direction = when {
                !newsAvail -> MovementDirection.UNKNOWN
                posNews > negNews + 1 -> MovementDirection.UP
                negNews > posNews + 1 -> MovementDirection.DOWN
                else -> MovementDirection.FLAT
            },
            dataSource = if (newsAvail || datedValidNews.isNotEmpty()) {
                "Official RSS Feeds (PIB/RBI/SEBI/Fed)"
            } else "Official RSS Feeds Unavailable",
            lastUpdatedEpochMs = newsUpdatedMs,
            dataStatus = newsStatus,
            impact = when {
                !newsAvail -> FactorImpact.NEUTRAL
                newsScore > 0.18 -> FactorImpact.POSITIVE
                newsScore < -0.18 -> FactorImpact.NEGATIVE
                else -> FactorImpact.NEUTRAL
            },
            normalizedScore = newsScore,
            isAvailable = newsAvail,
            detailNote = when {
                newsAvail -> "Verified official & macro headline sentiment balance."
                datedValidNews.isNotEmpty() -> "Latest RSS headlines exceed 96h freshness limit."
                else -> "Official RSS headlines missing or contain invalid timestamps."
            }
        )

        // Common Spot & D1 Historical Bar Freshness Inspection for Factors #14 & #15
        val quoteValid = niftyQuote?.price != null && niftyQuote.dataStatus != DataStatus.UNAVAILABLE
        val quoteUpdatedMs = if (quoteValid) {
            niftyQuote?.lastUpdatedEpochMs?.takeIf { it in 1L..(nowEpochMs + ClockSkew.MAX_FUTURE_SKEW_MS) } ?: 0L
        } else 0L
        val sanitizedQuoteStatus = if (!quoteValid) {
            DataStatus.UNAVAILABLE
        } else {
            val sanitized = MarketSessionEngine.sanitizeStatusForSymbol("^NSEI", niftyQuote!!.dataStatus, nowEpochMs)
            if (sanitized == DataStatus.LIVE &&
                (quoteUpdatedMs <= 0L || (nowEpochMs - quoteUpdatedMs) > MarketSessionEngine.SIGNAL_MAX_STALENESS_MS)
            ) {
                DataStatus.STALE
            } else {
                sanitized
            }
        }
        val barExplicitStatus = indexDailyBarsStatus["^NSEI"]
        val barDerivedTsMs = niftyBars.lastOrNull()?.timestampSec?.let { ts -> if (ts > 0L) ts * 1000L else 0L } ?: 0L
        val barsUpdatedMs = indexDailyBarsUpdatedMs["^NSEI"]?.takeIf { it in 1L..(nowEpochMs + ClockSkew.MAX_FUTURE_SKEW_MS) }
            ?: barDerivedTsMs.takeIf { it in 1L..(nowEpochMs + ClockSkew.MAX_FUTURE_SKEW_MS) }
            ?: 0L
        val barsWithinSwingWindow = barsUpdatedMs in 1L..(nowEpochMs + ClockSkew.MAX_FUTURE_SKEW_MS) &&
            (nowEpochMs - barsUpdatedMs) <= MarketSessionEngine.SWING_MAX_STALENESS_MS &&
            barExplicitStatus != DataStatus.STALE &&
            barExplicitStatus != DataStatus.UNAVAILABLE

        fun resolveIndexBarBackedStatusAndTs(): Triple<DataStatus, Long, String> {
            return if (quoteValid) {
                val effectiveStatus = if (!barsWithinSwingWindow) {
                    barExplicitStatus?.takeIf { it == DataStatus.STALE } ?: DataStatus.HISTORICAL
                } else {
                    sanitizedQuoteStatus
                }
                val effectiveTs = quoteUpdatedMs.takeIf { it > 0L } ?: barsUpdatedMs
                Triple(effectiveStatus, effectiveTs, "${niftyQuote!!.source} + Upstox D1")
            } else {
                val effectiveStatus = barExplicitStatus?.takeIf { it != DataStatus.LIVE }
                    ?: when {
                        barsUpdatedMs in 1L..(nowEpochMs + ClockSkew.MAX_FUTURE_SKEW_MS) && (nowEpochMs - barsUpdatedMs) <= MarketSessionEngine.SWING_MAX_STALENESS_MS -> DataStatus.EOD
                        barsUpdatedMs > 0L -> DataStatus.HISTORICAL
                        else -> DataStatus.UNAVAILABLE
                    }
                Triple(effectiveStatus, barsUpdatedMs, "Upstox V3 D1 Candles")
            }
        }

        // 14. EMA 9, EMA 21, RSI 14, MACD & VWAP (on NIFTY 50)
        val techComplete = niftyTech.isComplete
        val (techStatus, techUpdatedMs, techSource) = if (techComplete) {
            resolveIndexBarBackedStatusAndTs()
        } else {
            Triple(DataStatus.UNAVAILABLE, 0L, "Upstox V3 D1 Candles Unavailable")
        }
        val techAvail = techComplete &&
            techStatus != DataStatus.UNAVAILABLE &&
            techStatus != DataStatus.STALE
        val techScore = if (techAvail) computeTechScore(niftyQuote?.price, niftyTech) else 0.0
        val hasNiftyVolume = niftyBars.any { it.volume > 0L }
        val niftyVwap = if (techAvail && hasNiftyVolume) TechnicalIndicatorEngine.calculateVwap(niftyBars.takeLast(10)) else null
        list += MarketFactorItem(
            number = 14, id = "INDEX_TECHNICALS",
            titleEn = if (niftyVwap != null) "EMA 9/21, RSI 14, MACD & VWAP" else "EMA 9/21, RSI 14 & MACD (no vol VWAP)",
            titleHi = if (niftyVwap != null) "EMA 9/21, RSI 14, MACD व VWAP" else "EMA 9/21, RSI 14 व MACD (VWAP उपलब्ध नहीं)",
            groupId = "INDEX_TECHNICALS",
            currentValue = if (techAvail) {
                buildString {
                    append("EMA9 ${fmt0(niftyTech.ema9!!)} / EMA21 ${fmt0(niftyTech.ema21!!)} | RSI ${fmt1(niftyTech.rsi14!!)}")
                    if (niftyVwap != null) append(" | VWAP ${fmt0(niftyVwap)}")
                }
            } else "DATA NOT AVAILABLE",
            previousValue = if (techAvail) {
                niftyTech.macdHistogram?.let { "MACD Hist ${fmtSigned(it)}" } ?: "—"
            } else "—",
            direction = when {
                !techAvail -> MovementDirection.UNKNOWN
                techScore > 0.2 -> MovementDirection.UP
                techScore < -0.2 -> MovementDirection.DOWN
                else -> MovementDirection.FLAT
            },
            dataSource = techSource,
            lastUpdatedEpochMs = techUpdatedMs,
            dataStatus = techStatus,
            impact = when {
                !techAvail -> FactorImpact.NEUTRAL
                techScore > 0.25 -> FactorImpact.POSITIVE
                techScore < -0.25 -> FactorImpact.NEGATIVE
                else -> FactorImpact.NEUTRAL
            },
            normalizedScore = techScore,
            isAvailable = techAvail,
            detailNote = if (techAvail) {
                if (niftyVwap != null) {
                    "Composite trend & momentum alignment across EMA, RSI, MACD & volume-weighted VWAP."
                } else {
                    "Composite trend & momentum alignment across EMA, RSI & MACD. Index volume unavailable — VWAP omitted."
                }
            } else {
                "Requires >= 35 verified Upstox D1 index candles for EMA 9/21, RSI 14 & MACD."
            }
        )

        // 15. Volume Breakout, Price Action, Support & Resistance
        val paBaseValid = quoteValid && niftyLevels.first.isNotEmpty() && niftyLevels.second.isNotEmpty()
        val (paStatus, paUpdatedMs, paSource) = if (paBaseValid) {
            resolveIndexBarBackedStatusAndTs()
        } else {
            Triple(DataStatus.UNAVAILABLE, 0L, "Upstox V3 D1 Candles Unavailable")
        }
        val paAvail = paBaseValid &&
            paStatus != DataStatus.UNAVAILABLE &&
            paStatus != DataStatus.STALE
        val paAnalysis = if (paAvail) {
            TechnicalIndicatorEngine.analyzePriceActionPatterns(
                bars = niftyBars,
                currentPrice = niftyQuote!!.price!!,
                supports = niftyLevels.first,
                resistances = niftyLevels.second
            )
        } else null
        val niftyAtr14 = if (paAvail) TechnicalIndicatorEngine.calculateAtr(niftyBars, 14) else null
        val paScore = if (paAvail) {
            val price = niftyQuote!!.price!!
            val sup = niftyLevels.first.first()
            val res = niftyLevels.second.first()
            val span = (res - sup).coerceAtLeast(1.0)
            val posInRange = ((price - sup) / span).coerceIn(0.0, 1.0)
            val baseRangeScore = (posInRange - 0.5) * 1.2
            val patternBonus = when {
                paAnalysis?.isBreakout == true || paAnalysis?.isBullishRetest == true -> 0.25
                paAnalysis?.isBreakdown == true || paAnalysis?.isBearishRetest == true -> -0.25
                else -> 0.0
            }
            (baseRangeScore + patternBonus).coerceIn(-1.0, 1.0)
        } else 0.0
        list += MarketFactorItem(
            number = 15, id = "PRICE_ACTION_SR",
            titleEn = if (hasNiftyVolume) "Volume, Price Action, Support & Resistance" else "Price Action, Support & Resistance (no vol)",
            titleHi = if (hasNiftyVolume) "वॉल्यूम, प्राइस एक्शन, सपोर्ट व रेजिस्टेंस" else "प्राइस एक्शन, सपोर्ट व रेजिस्टेंस (वॉल्यूम नहीं)",
            groupId = "INDEX_TECHNICALS",
            currentValue = if (paAvail) {
                val patTag = paAnalysis?.patternName?.let { " | $it" } ?: ""
                "S1 ${fmt0(niftyLevels.first.first())} | R1 ${fmt0(niftyLevels.second.first())}$patTag"
            } else "DATA NOT AVAILABLE",
            previousValue = if (paAvail) {
                val hl = niftyBars.lastOrNull()?.let { "Day H/L ${fmt0(it.high)}/${fmt0(it.low)}" } ?: "—"
                val atrTxt = niftyAtr14?.let { " • ATR14 ${fmt0(it)}" } ?: ""
                "$hl$atrTxt"
            } else "—",
            direction = if (paAvail) directionFromPct(niftyQuote?.changePercent) else MovementDirection.UNKNOWN,
            dataSource = paSource,
            lastUpdatedEpochMs = paUpdatedMs,
            dataStatus = paStatus,
            impact = when {
                !paAvail -> FactorImpact.NEUTRAL
                paScore > 0.25 -> FactorImpact.POSITIVE
                paScore < -0.25 -> FactorImpact.NEGATIVE
                else -> FactorImpact.NEUTRAL
            },
            normalizedScore = paScore,
            isAvailable = paAvail,
            detailNote = if (paAvail) {
                val volNote = if (hasNiftyVolume) "Real candle volume included." else "Index volume unavailable — price action & S/R only."
                "${paAnalysis?.summary ?: "Price action & S/R computed."} $volNote"
            } else {
                "Requires live/closing Nifty 50 price and >= 5 Upstox D1 index candles for Support/Resistance."
            }
        )

        return list
    }

    private fun computeCalibratedProbabilities(groupScores: Map<String, Double>): Triple<Int, Int, Int> {
        var weightedSum = 0.0
        var totalWeight = 0.0
        var positiveWeight = 0.0
        var negativeWeight = 0.0

        for ((groupId, score) in groupScores) {
            val w = GROUP_WEIGHTS[groupId] ?: 0.1
            weightedSum += score * w
            totalWeight += w
            if (score > 0.12) positiveWeight += w
            else if (score < -0.12) negativeWeight += w
        }

        val composite = if (totalWeight > 0.0) (weightedSum / totalWeight).coerceIn(-1.0, 1.0) else 0.0
        // Measure disagreement across independent groups to boost sideways probability honestly
        val conflictRatio = if (totalWeight > 0.0) {
            (minOf(positiveWeight, negativeWeight) * 2.0 / totalWeight).coerceIn(0.0, 1.0)
        } else 1.0

        val rawSideways = (0.14 + (1.0 - abs(composite)) * 0.28 + conflictRatio * 0.28).coerceIn(0.10, 0.72)
        val directionalPool = 1.0 - rawSideways
        val bullShare = ((composite + 1.0) / 2.0).coerceIn(0.08, 0.92)

        val bull = (directionalPool * bullShare * 100.0).roundToInt().coerceIn(5, 85)
        val bear = (directionalPool * (1.0 - bullShare) * 100.0).roundToInt().coerceIn(5, 85)
        val sideways = (100 - bull - bear).coerceAtLeast(0)
        // Rebalance strictly to total == 100
        val adjustedBull = if (bull + bear + sideways != 100) 100 - bear - sideways else bull
        return Triple(adjustedBull, bear, sideways)
    }

    /**
     * Module 2: Strict AI Trading Decision Engine (BUY CE / BUY PE / WAIT).
     * Never invents option premiums/strikes. Defaults to WAIT whenever data is delayed/EOD/unavailable,
     * indicators conflict, market is sideways, volume/breakout is unconfirmed, or R:R < 1.5.
     */
    private fun buildTradingDecision(
        instrument: String,
        quote: IndexQuote?,
        bars: List<OhlcvBar>,
        tech: IndexTechSummary,
        levels: Pair<List<Double>, List<Double>>,
        derivatives: DerivativesChainSnapshot?,
        breadth: MarketBreadthSummary?,
        bullishProb: Int,
        bearishProb: Int,
        isInsufficientData: Boolean,
        nowEpochMs: Long
    ): TradingDecisionSignal {
        val spot = quote?.price
        val status = quote?.dataStatus ?: DataStatus.UNAVAILABLE
        val dataTs = quote?.lastUpdatedEpochMs ?: 0L
        val supports = mutableListOf<String>()
        val conflicts = mutableListOf<String>()

        val validDeriv = validatedLiveDerivatives(derivatives, nowEpochMs)

        if (isInsufficientData || spot == null || !tech.isComplete) {
            return TradingDecisionSignal(
                instrument = instrument,
                spotPrice = spot,
                action = OptionDecisionAction.WAIT,
                entryConditions = listOf("Await live spot & full EMA 9/21, RSI 14, MACD confirmation"),
                entryZoneLow = null, entryZoneHigh = null, stopLoss = null, target1 = null, target2 = null,
                riskRewardRatio = "—",
                reasonEn = "WAIT: Required technical or market telemetry is unavailable.",
                reasonHi = "WAIT: आवश्यक तकनीकी या मार्केट डेटा उपलब्ध नहीं है।",
                supportingIndicators = emptyList(),
                conflictingIndicators = listOf("Incomplete/Unavailable real-time feed"),
                signalTimestampEpochMs = nowEpochMs,
                dataTimestampEpochMs = dataTs,
                dataStatus = status,
                optionChainNote = validDeriv?.statusNote ?: "Option chain: DATA NOT AVAILABLE (no premiums invented)."
            )
        }

        val emaBull = tech.ema9!! > tech.ema21!!
        val emaBear = tech.ema9 < tech.ema21
        val rsiBull = tech.rsi14!! > 55.0
        val rsiBear = tech.rsi14 < 45.0
        val macdBull = (tech.macdHistogram ?: 0.0) > 0.0 && (tech.macdLine ?: 0.0) > (tech.macdSignal ?: 0.0)
        val macdBear = (tech.macdHistogram ?: 0.0) < 0.0 && (tech.macdLine ?: 0.0) < (tech.macdSignal ?: 0.0)
        val priceBull = (quote.changePercent ?: 0.0) > 0.20 && spot > tech.ema9
        val priceBear = (quote.changePercent ?: 0.0) < -0.20 && spot < tech.ema9
        val volConfirmed = (tech.relativeVolume ?: 0.0) >= 1.05 || (breadth != null && breadth.trackedCount > 0 && (breadth.advancingPct >= 60.0 || breadth.decliningPct >= 60.0))

        if (emaBull) supports += "EMA 9 (${fmt0(tech.ema9)}) > EMA 21 (${fmt0(tech.ema21)})"
        if (emaBear) supports += "EMA 9 (${fmt0(tech.ema9)}) < EMA 21 (${fmt0(tech.ema21)})"
        if (rsiBull) supports += "RSI 14 Bullish (${fmt1(tech.rsi14)})"
        if (rsiBear) supports += "RSI 14 Bearish (${fmt1(tech.rsi14)})"
        if (macdBull) supports += "MACD Positive (${fmtSigned(tech.macdHistogram)})"
        if (macdBear) supports += "MACD Negative (${fmtSigned(tech.macdHistogram)})"

        // Option chain check (strictly LIVE intraday derivatives only)
        val pcr = validDeriv?.pcr
        if (pcr != null) {
            if (pcr >= 1.05) supports += "Option PCR Bullish (${fmt2(pcr)})"
            else if (pcr <= 0.85) supports += "Option PCR Bearish (${fmt2(pcr)})"
            else conflicts += "Option PCR Neutral (${fmt2(pcr)})"
        }

        val dataValidation = MarketSessionEngine.validateIntradayData(status, dataTs, nowEpochMs)
        val isFreshLive = dataValidation.isValid

        // Strict guard: NEVER emit active BUY CE/PE on delayed/stale/EOD/unavailable/invalid-timestamp feeds
        if (!isFreshLive) {
            conflicts += "${dataValidation.failureReasonEn ?: "LIVE DATA UNAVAILABLE"} — live BUY CE/PE blocked until fresh LIVE quote (≤15 min)"
        }
        if (!volConfirmed) {
            conflicts += "Volume / Breadth breakout confirmation missing"
        }
        if (emaBull && (rsiBear || macdBear)) conflicts += "EMA bullish conflicts with RSI/MACD momentum"
        if (emaBear && (rsiBull || macdBull)) conflicts += "EMA bearish conflicts with RSI/MACD momentum"

        val atrApprox = bars.takeLast(14).map { it.high - it.low }.takeIf { it.isNotEmpty() }?.average()
            ?: (spot * 0.008)
        val slDist = (atrApprox * 0.65).coerceAtLeast(spot * 0.0035)

        val bullishConfirmed = isFreshLive &&
            emaBull && rsiBull && macdBull && priceBull && volConfirmed &&
            bullishProb >= 55 && (pcr == null || pcr >= 0.95) && conflicts.isEmpty()

        val bearishConfirmed = isFreshLive &&
            emaBear && rsiBear && macdBear && priceBear && volConfirmed &&
            bearishProb >= 55 && (pcr == null || pcr <= 1.05) && conflicts.isEmpty()

        return when {
            bullishConfirmed -> {
                val entryLow = spot - slDist * 0.15
                val entryHigh = spot + slDist * 0.15
                val sl = (levels.first.firstOrNull()?.takeIf { it < spot && (spot - it) <= slDist * 1.5 } ?: (spot - slDist))
                val risk = (spot - sl).coerceAtLeast(1.0)
                val t1 = spot + risk * 1.5
                val t2 = spot + risk * 2.5
                TradingDecisionSignal(
                    instrument = instrument,
                    spotPrice = spot,
                    action = OptionDecisionAction.BUY_CE,
                    entryConditions = listOf(
                        "Spot holding above EMA 9 (${fmt0(tech.ema9)}) & breakout zone",
                        "Confirm live ATM/ITM Call spread & liquidity on broker terminal"
                    ),
                    entryZoneLow = entryLow,
                    entryZoneHigh = entryHigh,
                    stopLoss = sl,
                    target1 = t1,
                    target2 = t2,
                    riskRewardRatio = "1 : 2.0",
                    reasonEn = "BUY CE (Spot Reference): Bullish EMA 9>21, RSI ${fmt1(tech.rsi14)}, MACD positive, breadth/volume confirmed. Option strike & premium must be verified live on broker.",
                    reasonHi = "BUY CE (स्पॉट संदर्भ): तेजी का EMA 9>21, RSI ${fmt1(tech.rsi14)}, MACD व वॉल्यूम पुष्टि। ऑप्शन प्रीमियम ब्रोकर पर लाइव जांचें।",
                    supportingIndicators = supports,
                    conflictingIndicators = emptyList(),
                    signalTimestampEpochMs = nowEpochMs,
                    dataTimestampEpochMs = dataTs,
                    dataStatus = status,
                    optionChainNote = validDeriv?.statusNote ?: "Spot-based levels only — option premiums & strikes are never fabricated."
                )
            }

            bearishConfirmed -> {
                val entryLow = spot - slDist * 0.15
                val entryHigh = spot + slDist * 0.15
                val sl = (levels.second.firstOrNull()?.takeIf { it > spot && (it - spot) <= slDist * 1.5 } ?: (spot + slDist))
                val risk = (sl - spot).coerceAtLeast(1.0)
                val t1 = spot - risk * 1.5
                val t2 = spot - risk * 2.5
                TradingDecisionSignal(
                    instrument = instrument,
                    spotPrice = spot,
                    action = OptionDecisionAction.BUY_PE,
                    entryConditions = listOf(
                        "Spot sustaining below EMA 9 (${fmt0(tech.ema9)}) & breakdown zone",
                        "Confirm live ATM/ITM Put spread & liquidity on broker terminal"
                    ),
                    entryZoneLow = entryLow,
                    entryZoneHigh = entryHigh,
                    stopLoss = sl,
                    target1 = t1,
                    target2 = t2,
                    riskRewardRatio = "1 : 2.0",
                    reasonEn = "BUY PE (Spot Reference): Bearish EMA 9<21, RSI ${fmt1(tech.rsi14)}, MACD negative, breadth/volume confirmed. Option strike & premium must be verified live on broker.",
                    reasonHi = "BUY PE (स्पॉट संदर्भ): मंदी का EMA 9<21, RSI ${fmt1(tech.rsi14)}, MACD व वॉल्यूम पुष्टि। ऑप्शन प्रीमियम ब्रोकर पर लाइव जांचें।",
                    supportingIndicators = supports,
                    conflictingIndicators = emptyList(),
                    signalTimestampEpochMs = nowEpochMs,
                    dataTimestampEpochMs = dataTs,
                    dataStatus = status,
                    optionChainNote = validDeriv?.statusNote ?: "Spot-based levels only — option premiums & strikes are never fabricated."
                )
            }

            else -> {
                val waitReasonEn = buildString {
                    append("WAIT preferred: ")
                    if (!isFreshLive) {
                        append("${dataValidation.failureReasonEn ?: status.labelEn} (live tick confirmation required for options). ")
                    }
                    if (!emaBull && !emaBear) append("EMA trend flat. ")
                    if (!volConfirmed) append("Volume/breadth breakout unconfirmed. ")
                    if (conflicts.isEmpty()) append("Full trend + momentum + breakout confluence not yet met.")
                }.trim()
                val waitReasonHi = if (!isFreshLive) {
                    "WAIT: ${dataValidation.failureReasonHi ?: status.labelHi} — ऑप्शन एंट्री के लिए लाइव कन्फर्मेशन आवश्यक है।"
                } else {
                    "WAIT: इंडिकेटर में स्पष्ट कन्फर्मेशन नहीं है या बाजार साइडवेज़ है।"
                }
                TradingDecisionSignal(
                    instrument = instrument,
                    spotPrice = spot,
                    action = OptionDecisionAction.WAIT,
                    entryConditions = listOf(
                        "Wait for LIVE tick confirmation + EMA 9/21, RSI, MACD & Volume alignment",
                        "Key Spot Support: ${levels.first.firstOrNull()?.let { fmt0(it) } ?: "—"} | Resistance: ${levels.second.firstOrNull()?.let { fmt0(it) } ?: "—"}"
                    ),
                    entryZoneLow = null,
                    entryZoneHigh = null,
                    stopLoss = null,
                    target1 = null,
                    target2 = null,
                    riskRewardRatio = "—",
                    reasonEn = waitReasonEn,
                    reasonHi = waitReasonHi,
                    supportingIndicators = supports,
                    conflictingIndicators = conflicts.ifEmpty { listOf("Sideways / unconfirmed breakout") },
                    signalTimestampEpochMs = nowEpochMs,
                    dataTimestampEpochMs = dataTs,
                    dataStatus = status,
                    optionChainNote = validDeriv?.statusNote ?: "No option premiums or strikes invented. Connect live broker WebSocket for real-time F&O triggers."
                )
            }
        }
    }

    internal data class IndexTechSummary(
        val ema9: Double?,
        val ema21: Double?,
        val rsi14: Double?,
        val macdLine: Double?,
        val macdSignal: Double?,
        val macdHistogram: Double?,
        val relativeVolume: Double?
    ) {
        val isComplete: Boolean get() = ema9 != null && ema21 != null && rsi14 != null && macdLine != null
    }

    internal fun computeIndexTechnicals(quote: IndexQuote?, bars: List<OhlcvBar>): IndexTechSummary {
        if (bars.size < 35) {
            return IndexTechSummary(null, null, null, null, null, null, null)
        }
        val closes = bars.map { it.close }
        val ema9 = TechnicalIndicatorEngine.calculateEma(closes, 9)
        val ema21 = TechnicalIndicatorEngine.calculateEma(closes, 21)
        val rsi = TechnicalIndicatorEngine.calculateRsi(closes, 14)
        val macd = TechnicalIndicatorEngine.calculateMacd(closes)
        val lastVol = bars.lastOrNull()?.volume ?: 0L
        val rvol = TechnicalIndicatorEngine.calculateRelativeVolume(lastVol, bars.dropLast(1).map { it.volume })
        return IndexTechSummary(ema9, ema21, rsi, macd?.macd, macd?.signal, macd?.histogram, rvol)
    }

    fun computeSupportResistanceLevels(bars: List<OhlcvBar>, currentPrice: Double?): Pair<List<Double>, List<Double>> {
        if (bars.size < 5 || currentPrice == null) return emptyList<Double>() to emptyList()
        val recent = bars.takeLast(30)
        val last = recent.last()
        val pivot = (last.high + last.low + last.close) / 3.0
        val r1 = 2.0 * pivot - last.low
        val s1 = 2.0 * pivot - last.high
        val swingHigh = recent.maxOf { it.high }
        val swingLow = recent.minOf { it.low }

        val supports = listOf(s1, swingLow, pivot)
            .filter { it < currentPrice }
            .distinctBy { it.roundToInt() }
            .sortedDescending()
            .take(3)
            .ifEmpty { listOf(swingLow) }

        val resistances = listOf(r1, swingHigh, pivot)
            .filter { it > currentPrice }
            .distinctBy { it.roundToInt() }
            .sorted()
            .take(3)
            .ifEmpty { listOf(swingHigh) }

        return supports to resistances
    }

    private fun computeTechScore(price: Double?, tech: IndexTechSummary): Double {
        if (!tech.isComplete || price == null) return 0.0
        var score = 0.0
        if (tech.ema9!! > tech.ema21!!) score += 0.35 else score -= 0.35
        if (price > tech.ema9) score += 0.15 else score -= 0.15
        score += when {
            tech.rsi14!! >= 60.0 -> 0.25
            tech.rsi14 <= 40.0 -> -0.25
            tech.rsi14 >= 53.0 -> 0.12
            tech.rsi14 <= 47.0 -> -0.12
            else -> 0.0
        }
        score += if ((tech.macdHistogram ?: 0.0) > 0.0) 0.25 else -0.25
        return score.coerceIn(-1.0, 1.0)
    }

    private fun validatedLiveDerivatives(
        derivatives: DerivativesChainSnapshot?,
        nowEpochMs: Long
    ): DerivativesChainSnapshot? {
        if (derivatives == null) return null
        val validation = MarketSessionEngine.validateIntradayData(
            dataStatus = derivatives.dataStatus,
            dataTimestampEpochMs = derivatives.lastUpdatedEpochMs,
            nowEpochMs = nowEpochMs
        )
        return if (validation.isValid) derivatives else null
    }

    private fun invalidDerivativesStatusAndTs(
        derivatives: DerivativesChainSnapshot?,
        validation: MarketSessionEngine.DataValidationResult?
    ): Pair<DataStatus, Long> {
        if (derivatives == null || validation == null) return DataStatus.UNAVAILABLE to 0L
        return when (validation.failure) {
            MarketSessionEngine.DataFreshnessFailure.UNAVAILABLE,
            MarketSessionEngine.DataFreshnessFailure.MISSING_TIMESTAMP,
            MarketSessionEngine.DataFreshnessFailure.FUTURE_TIMESTAMP -> DataStatus.UNAVAILABLE to 0L
            MarketSessionEngine.DataFreshnessFailure.STALE -> DataStatus.STALE to derivatives.lastUpdatedEpochMs
            else -> derivatives.dataStatus to derivatives.lastUpdatedEpochMs
        }
    }

    private fun buildIndexOutlook(
        name: String,
        quote: IndexQuote?,
        tech: IndexTechSummary,
        deriv: DerivativesChainSnapshot?,
        nowEpochMs: Long = System.currentTimeMillis()
    ): String {
        val price = quote?.price ?: return "$name: DATA NOT AVAILABLE"
        val pct = quote.changePercent ?: 0.0
        val trend = when {
            tech.ema9 != null && tech.ema21 != null && tech.ema9 > tech.ema21 && (tech.rsi14 ?: 50.0) > 52 -> "Constructive / Bullish Structure"
            tech.ema9 != null && tech.ema21 != null && tech.ema9 < tech.ema21 && (tech.rsi14 ?: 50.0) < 48 -> "Weak / Bearish Pressure"
            else -> "Neutral / Rangebound"
        }
        val validDeriv = validatedLiveDerivatives(deriv, nowEpochMs)
        val pcrTxt = validDeriv?.pcr?.let { " • PCR ${fmt2(it)}" } ?: ""
        return "${fmt0(price)} (${fmtSignedPct(pct)}) — $trend$pcrTxt"
    }

    private fun directionFromPct(pct: Double?): MovementDirection = when {
        pct == null -> MovementDirection.UNKNOWN
        pct > 0.05 -> MovementDirection.UP
        pct < -0.05 -> MovementDirection.DOWN
        else -> MovementDirection.FLAT
    }

    private fun impactFromPct(pct: Double?, threshold: Double): FactorImpact = when {
        pct == null -> FactorImpact.NEUTRAL
        pct >= threshold -> FactorImpact.POSITIVE
        pct <= -threshold -> FactorImpact.NEGATIVE
        else -> FactorImpact.NEUTRAL
    }

    private const val INDIA_VIX_INDEX_SYMBOL = "^INDIAVIX"
    private const val INDIA_VIX_MACRO_ID = "INDIAVIX"
    private const val INDIA_VIX_REST_MAX_AGE_MS = 180_000L

    internal data class ResolvedIndiaVix(
        val price: Double?,
        val changePercent: Double?,
        val dataStatus: DataStatus,
        val source: String,
        val lastUpdatedEpochMs: Long,
        val isAvailable: Boolean,
        val detailNote: String
    )

    internal fun resolveAuthoritativeIndiaVix(
        indices: Map<String, IndexQuote>,
        macroById: Map<String, MacroQuote>,
        nowEpochMs: Long = System.currentTimeMillis()
    ): ResolvedIndiaVix {
        val idxVix = indices[INDIA_VIX_INDEX_SYMBOL]
        // Rule: indices["^INDIAVIX"] is authoritative; if present (even if invalid/stale), never fall back to an older macro quote.
        val rawPrice: Double?
        val rawPct: Double?
        val rawStatus: DataStatus
        val rawSource: String
        val rawTs: Long
        if (idxVix != null) {
            rawPrice = idxVix.price
            rawPct = idxVix.changePercent
            rawStatus = idxVix.dataStatus
            rawSource = idxVix.source
            rawTs = idxVix.lastUpdatedEpochMs
        } else {
            val macroVix = macroById[INDIA_VIX_MACRO_ID]
                ?: return ResolvedIndiaVix(
                    price = null,
                    changePercent = null,
                    dataStatus = DataStatus.UNAVAILABLE,
                    source = "NSE / VIX Feed Unavailable",
                    lastUpdatedEpochMs = 0L,
                    isAvailable = false,
                    detailNote = "India VIX feed unavailable."
                )
            rawPrice = macroVix.price
            rawPct = macroVix.changePercent
            rawStatus = macroVix.dataStatus
            rawSource = macroVix.source
            rawTs = macroVix.lastUpdatedEpochMs
        }

        val validPrice = rawPrice?.takeIf { it.isFinite() && it > 0.0 }
        val validPct = rawPct?.takeIf { it.isFinite() }
        val effectiveSource = rawSource.ifBlank { "NSE / VIX Feed Unavailable" }

        if (rawStatus == DataStatus.UNAVAILABLE || rawStatus == DataStatus.DEMO || validPrice == null) {
            return ResolvedIndiaVix(
                price = null,
                changePercent = null,
                dataStatus = DataStatus.UNAVAILABLE,
                source = effectiveSource,
                lastUpdatedEpochMs = 0L,
                isAvailable = false,
                detailNote = "India VIX quote unavailable."
            )
        }

        if (rawTs <= 0L || rawTs > nowEpochMs + ClockSkew.MAX_FUTURE_SKEW_MS) {
            return ResolvedIndiaVix(
                price = null,
                changePercent = null,
                dataStatus = DataStatus.UNAVAILABLE,
                source = effectiveSource,
                lastUpdatedEpochMs = 0L,
                isAvailable = false,
                detailNote = "India VIX timestamp missing or invalid — marked UNAVAILABLE for safety."
            )
        }

        val ageMs = (nowEpochMs - rawTs).coerceAtLeast(0L)
        val isExpiredForStatus = when (rawStatus) {
            DataStatus.STALE -> true
            DataStatus.LIVE -> ageMs > MarketSessionEngine.SIGNAL_MAX_STALENESS_MS
            DataStatus.REST_SNAPSHOT -> ageMs > INDIA_VIX_REST_MAX_AGE_MS
            DataStatus.EOD -> ageMs > MarketSessionEngine.SWING_MAX_STALENESS_MS
            DataStatus.DELAYED, DataStatus.HISTORICAL -> ageMs > MarketSessionEngine.SWING_MAX_STALENESS_MS
            DataStatus.UNAVAILABLE, DataStatus.DEMO -> true
        }
        if (isExpiredForStatus) {
            return ResolvedIndiaVix(
                price = null,
                changePercent = null,
                dataStatus = DataStatus.STALE,
                source = effectiveSource,
                lastUpdatedEpochMs = rawTs,
                isAvailable = false,
                detailNote = "India VIX quote is stale (${ageMs / 1000L}s old) — withheld from Factor #5."
            )
        }

        return ResolvedIndiaVix(
            price = validPrice,
            changePercent = validPct,
            dataStatus = rawStatus,
            source = effectiveSource,
            lastUpdatedEpochMs = rawTs,
            isAvailable = true,
            detailNote = "Falling VIX supports trend stability; spiking VIX signals hedging fear."
        )
    }

    internal fun buildIndiaVixFactor(vix: ResolvedIndiaVix): MarketFactorItem {
        val vixScore = if (vix.isAvailable && vix.price != null) {
            val pct = vix.changePercent ?: 0.0
            val levelPenalty = if (vix.price > 18.0) -0.35 else if (vix.price < 13.0) 0.2 else 0.0
            ((-pct / 8.0) + levelPenalty).coerceIn(-1.0, 1.0)
        } else {
            0.0
        }
        val impact = when {
            !vix.isAvailable || vix.price == null -> FactorImpact.NEUTRAL
            (vix.changePercent ?: 0.0) > 4.0 || vix.price > 18.5 -> FactorImpact.NEGATIVE
            (vix.changePercent ?: 0.0) < -3.0 && vix.price < 15.0 -> FactorImpact.POSITIVE
            else -> FactorImpact.NEUTRAL
        }
        return MarketFactorItem(
            number = 5,
            id = "INDIA_VIX",
            titleEn = "India VIX (Volatility)",
            titleHi = "इंडिया VIX (अस्थिरता)",
            groupId = "VOLATILITY",
            currentValue = if (vix.isAvailable && vix.price != null) {
                "${fmt2(vix.price)} (${fmtSignedPct(vix.changePercent)})"
            } else {
                "DATA NOT AVAILABLE"
            },
            previousValue = "Calm <14 | Elevated >18",
            direction = if (vix.isAvailable) directionFromPct(vix.changePercent) else MovementDirection.UNKNOWN,
            dataSource = vix.source,
            lastUpdatedEpochMs = vix.lastUpdatedEpochMs,
            dataStatus = vix.dataStatus,
            impact = impact,
            normalizedScore = vixScore,
            isAvailable = vix.isAvailable,
            detailNote = vix.detailNote
        )
    }

    internal fun refreshIndiaVixDecisionFactor(
        snapshot: MarketDecisionSnapshot?,
        indices: Map<String, IndexQuote>,
        macroQuotes: List<MacroQuote>,
        nowEpochMs: Long
    ): MarketDecisionSnapshot? {
        if (snapshot == null || snapshot.factors.isEmpty()) return snapshot
        val resolvedVix = resolveAuthoritativeIndiaVix(
            indices = indices,
            macroById = macroQuotes.associateBy { it.id },
            nowEpochMs = nowEpochMs
        )
        val newFactor = buildIndiaVixFactor(resolvedVix)
        val existingIdx = snapshot.factors.indexOfFirst { it.id == "INDIA_VIX" }
        if (existingIdx < 0) return snapshot
        val prevFactor = snapshot.factors[existingIdx]
        if (prevFactor == newFactor) return snapshot

        val updatedFactors = snapshot.factors.toMutableList().apply { set(existingIdx, newFactor) }
        val groupScores = mutableMapOf<String, Double>()
        for ((groupId, _) in GROUP_WEIGHTS) {
            val avail = updatedFactors.filter { it.groupId == groupId && it.isAvailable }
            if (avail.isNotEmpty()) {
                groupScores[groupId] = avail.map { it.normalizedScore }.average().coerceIn(-1.0, 1.0)
            }
        }
        val availableGroups = groupScores.size
        val isInsufficient = availableGroups < MIN_INDEPENDENT_GROUPS_REQUIRED
        val (bullishProb, bearishProb, sidewaysProb) = if (isInsufficient) {
            Triple(0, 0, 0)
        } else {
            computeCalibratedProbabilities(groupScores)
        }
        val updatedMissingWarnings = updatedFactors
            .filter { !it.isAvailable }
            .map { "#${it.number} ${it.titleEn}: DATA NOT AVAILABLE (${it.detailNote})" }
        val updatedBullishReasons = updatedFactors
            .filter { it.isAvailable && it.impact == FactorImpact.POSITIVE }
            .sortedByDescending { it.normalizedScore }
            .take(5)
            .map { "${it.titleEn}: ${it.currentValue} (${it.detailNote})" }
        val updatedBearishReasons = updatedFactors
            .filter { it.isAvailable && it.impact == FactorImpact.NEGATIVE }
            .sortedBy { it.normalizedScore }
            .take(5)
            .map { "${it.titleEn}: ${it.currentValue} (${it.detailNote})" }

        return snapshot.copy(
            isInsufficientData = isInsufficient,
            availableGroupCount = availableGroups,
            bullishProbability = bullishProb,
            bearishProbability = bearishProb,
            sidewaysProbability = sidewaysProb,
            factors = updatedFactors,
            bullishReasons = updatedBullishReasons,
            bearishReasons = updatedBearishReasons,
            missingDataWarnings = updatedMissingWarnings,
            generatedAtIst = formatIstNow(nowEpochMs),
            lastUpdatedEpochMs = nowEpochMs
        )
    }

    private fun formatIstNow(epochMs: Long): String {
        val fmt = SimpleDateFormat("dd MMM yyyy, hh:mm a 'IST'", Locale.US)
        fmt.timeZone = TimeZone.getTimeZone("Asia/Kolkata")
        return fmt.format(Date(epochMs))
    }

    private fun fmt0(v: Double) = String.format(Locale.US, "%,.0f", v)
    private fun fmt1(v: Double) = String.format(Locale.US, "%.1f", v)
    private fun fmt2(v: Double) = String.format(Locale.US, "%,.2f", v)
    private fun fmtSigned(v: Double?) = if (v == null) "—" else String.format(Locale.US, "%+,.2f", v)
    private fun fmtSignedPct(v: Double?) = if (v == null) "—" else String.format(Locale.US, "%+.2f%%", v)
}
