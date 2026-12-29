package com.example.domain.engine

import com.example.data.remote.upstox.UpstoxMarketQuoteClient
import com.example.domain.model.DataStatus
import com.example.domain.model.IndexQuote
import com.example.domain.model.IntradaySignal
import com.example.domain.model.MarketBreadthSummary
import com.example.domain.model.MarketCondition
import com.example.domain.model.MarketStrengthAssessment
import com.example.domain.model.MarketUniverse
import com.example.domain.model.NseSector
import com.example.domain.model.SectorMetrics
import com.example.domain.model.SectorRotationSummary
import com.example.domain.model.SectorTrend
import com.example.domain.model.SignalAction
import com.example.domain.model.StockFilterType
import com.example.domain.model.StockQuote
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.roundToInt

object MarketAnalyticsEngine {

    /**
     * Computes market breadth strictly over unique deduplicated constituents of each universe.
     */
    fun computeUniverseBreadth(
        universe: MarketUniverse,
        deduplicatedQuotes: Map<String, StockQuote>,
        indexQuotes: Map<String, IndexQuote>,
        nowEpochMs: Long = System.currentTimeMillis()
    ): MarketBreadthSummary {
        val uniqueSymbols = NseUniverseRegistry.symbolsForUniverse(universe)
        val officialCount = universe.officialConstituentCount

        // Filter quotes strictly ensuring price > 0, not unavailable, and fresh within signal staleness (15m) or verified EOD
        val rawQuotes = if (universe == MarketUniverse.NSE_ALL_ELIGIBLE && deduplicatedQuotes.size > uniqueSymbols.size) {
            deduplicatedQuotes.values.filter {
                it.price > 0.0 && it.dataStatus != DataStatus.UNAVAILABLE &&
                    (it.symbol.endsWith(".NS", ignoreCase = true) || uniqueSymbols.contains(it.symbol))
            }
        } else {
            uniqueSymbols.mapNotNull { sym -> deduplicatedQuotes[sym] }
        }

        val sessionStatus = MarketSessionEngine.evaluateSession(nowEpochMs)
        val isMarketOpen = sessionStatus.isIndianExchangeOpen

        val validQuotes = rawQuotes.filter { isFreshBreadthQuote(it, isMarketOpen, nowEpochMs) }
        val hasStaleQuotes = rawQuotes.any { isStaleOrExpiredBreadthQuote(it, isMarketOpen, nowEpochMs) }

        val minCoveragePct = when (universe) {
            MarketUniverse.NIFTY_50 -> 90.0
            MarketUniverse.NIFTY_500 -> 80.0
            else -> 75.0
        }

        val total = validQuotes.size
        val computedOfficial = if (universe == MarketUniverse.NSE_ALL_ELIGIBLE && uniqueSymbols.isNotEmpty()) {
            maxOf(officialCount, total)
        } else {
            officialCount
        }
        val missingCount = (computedOfficial - total).coerceAtLeast(0)
        val coveragePct = if (computedOfficial > 0) ((total * 100.0) / computedOfficial).coerceIn(0.0, 100.0) else 0.0
        val isSufficientCoverage = coveragePct >= minCoveragePct

        var up = 0
        var down = 0
        var unchanged = 0
        for (q in validQuotes) {
            when {
                q.changePercent > 0.02 -> up++
                q.changePercent < -0.02 -> down++
                else -> unchanged++
            }
        }
        val advPct = if (total > 0) (up * 100.0) / total else 0.0
        val decPct = if (total > 0) (down * 100.0) / total else 0.0
        val adRatio = when {
            down > 0 -> up.toDouble() / down.toDouble()
            up > 0 -> up.toDouble()
            else -> 0.0
        }

        val (strengthEn, strengthHi) = when {
            total == 0 -> "No Feed" to "डेटा उपलब्ध नहीं"
            advPct >= 70.0 -> "Strong Bullish" to "मजबूत तेजी"
            advPct >= 55.0 -> "Moderately Bullish" to "सकारात्मक रुझान"
            decPct >= 70.0 -> "Strong Bearish" to "मजबूत मंदी"
            decPct >= 55.0 -> "Moderately Bearish" to "नकारात्मक रुझान"
            else -> "Balanced / Choppy" to "संतुलित / उतार-चढ़ाव"
        }

        val indexQuote = universe.indexSymbol?.let { indexQuotes[it] }

        val status = when {
            !isMarketOpen -> {
                if (validQuotes.isNotEmpty() && isSufficientCoverage && validQuotes.all { it.dataStatus == DataStatus.EOD }) {
                    DataStatus.EOD
                } else if (validQuotes.isEmpty() && hasStaleQuotes) {
                    DataStatus.STALE
                } else {
                    DataStatus.UNAVAILABLE
                }
            }
            validQuotes.isEmpty() -> {
                if (hasStaleQuotes) DataStatus.STALE else DataStatus.UNAVAILABLE
            }
            !isSufficientCoverage -> DataStatus.UNAVAILABLE
            validQuotes.all { it.dataStatus == DataStatus.LIVE } -> DataStatus.LIVE
            else -> DataStatus.REST_SNAPSHOT
        }

        val distinctSources = validQuotes.map { it.source }.distinct()
        val source = when {
            validQuotes.isEmpty() -> indexQuote?.source ?: "Market Feed Adapter"
            distinctSources.size == 1 -> distinctSources.first()
            else -> "UPSTOX V3 + REST"
        }
        val updatedMs = validQuotes.maxOfOrNull { it.lastUpdatedEpochMs }
            ?: indexQuote?.lastUpdatedEpochMs
            ?: 0L

        val covPctStr = String.format(java.util.Locale.US, "%.0f%%", coveragePct)
        val coverageNote = if (total == 0) {
            "0/$computedOfficial constituents available (0%) • Missing: $computedOfficial"
        } else if (isSufficientCoverage) {
            "Coverage $total/$computedOfficial ($covPctStr >= threshold ${minCoveragePct.toInt()}%) • $source"
        } else {
            "Insufficient Coverage $total/$computedOfficial ($covPctStr < threshold ${minCoveragePct.toInt()}%) • $source"
        }

        return MarketBreadthSummary(
            universe = universe,
            trackedCount = total,
            officialCount = computedOfficial,
            advancing = up,
            declining = down,
            unchanged = unchanged,
            adRatio = adRatio,
            advancingPct = advPct,
            decliningPct = decPct,
            indexChangePercent = indexQuote?.changePercent,
            overallStrengthEn = strengthEn,
            overallStrengthHi = strengthHi,
            dataStatus = status,
            source = source,
            lastUpdatedEpochMs = updatedMs,
            coverageNote = coverageNote,
            missingCount = missingCount,
            coveragePct = coveragePct,
            isCompleteCoverage = isSufficientCoverage
        )
    }

    /**
     * Exact Market Strength & Divergence Engine rules:
     * - BULLISH: Nifty positive AND > 65% tracked stocks advancing
     * - BEARISH: Nifty negative AND > 65% tracked stocks declining
     * - DIVERGENCE: (Nifty positive AND > 60% declining) OR (Nifty negative AND > 60% advancing)
     * - NEUTRAL: otherwise
     */
    fun assessMarketStrengthAndDivergence(
        niftyChangePct: Double?,
        breadth: MarketBreadthSummary
    ): MarketStrengthAssessment {
        if (niftyChangePct == null || breadth.trackedCount == 0) {
            return MarketStrengthAssessment(
                condition = MarketCondition.NEUTRAL,
                headlineEn = "Awaiting Verified Index & Breadth Telemetry",
                headlineHi = "सत्यापित इंडेक्स और ब्रेड्थ डेटा की प्रतीक्षा",
                explanationEn = "Insufficient live or closing data to evaluate market divergence safely.",
                explanationHi = "बाजार विचलन का मूल्यांकन करने के लिए पर्याप्त सत्यापित डेटा उपलब्ध नहीं है।",
                niftyChangePct = niftyChangePct,
                advancingPct = breadth.advancingPct,
                decliningPct = breadth.decliningPct,
                trackedStocksCount = breadth.trackedCount
            )
        }

        val adv = breadth.advancingPct
        val dec = breadth.decliningPct
        val niftyStr = String.format(Locale.US, "%+.2f%%", niftyChangePct)
        val advStr = String.format(Locale.US, "%.1f%%", adv)
        val decStr = String.format(Locale.US, "%.1f%%", dec)

        return when {
            niftyChangePct > 0.0 && dec > 60.0 -> MarketStrengthAssessment(
                condition = MarketCondition.DIVERGENCE,
                headlineEn = "BEARISH BREADTH DIVERGENCE",
                headlineHi = "बेयरिश ब्रेड्थ विचलन चेतावनी",
                explanationEn = "Nifty 50 is positive ($niftyStr) while $decStr of tracked stocks are declining. Narrow index-heavyweight rally warns of fragile upside.",
                explanationHi = "निफ्टी 50 सकारात्मक ($niftyStr) है लेकिन $decStr ट्रैक किए गए शेयर गिर रहे हैं। यह संकीर्ण तेजी कमजोरी का संकेत दे सकती है।",
                niftyChangePct = niftyChangePct,
                advancingPct = adv,
                decliningPct = dec,
                trackedStocksCount = breadth.trackedCount
            )

            niftyChangePct < 0.0 && adv > 60.0 -> MarketStrengthAssessment(
                condition = MarketCondition.DIVERGENCE,
                headlineEn = "BULLISH BREADTH DIVERGENCE",
                headlineHi = "बुलिश ब्रेड्थ विचलन चेतावनी",
                explanationEn = "Nifty 50 is negative ($niftyStr) while $advStr of tracked stocks are advancing. Broader market accumulation suggests potential index reversal.",
                explanationHi = "निफ्टी 50 नकारात्मक ($niftyStr) है लेकिन $advStr ट्रैक किए गए शेयर बढ़ रहे हैं। व्यापक बाजार में खरीदारी संभावित रिकवरी दर्शाती है।",
                niftyChangePct = niftyChangePct,
                advancingPct = adv,
                decliningPct = dec,
                trackedStocksCount = breadth.trackedCount
            )

            niftyChangePct > 0.0 && adv > 65.0 -> MarketStrengthAssessment(
                condition = MarketCondition.BULLISH,
                headlineEn = "BROAD BULLISH MOMENTUM",
                headlineHi = "व्यापक तेजी का माहौल",
                explanationEn = "Nifty 50 ($niftyStr) is backed by $advStr advancing stocks. Broad participation confirms bullish intraday structure.",
                explanationHi = "निफ्टी 50 ($niftyStr) को $advStr बढ़ते शेयरों का समर्थन है। व्यापक भागीदारी मजबूत तेजी की पुष्टि करती है।",
                niftyChangePct = niftyChangePct,
                advancingPct = adv,
                decliningPct = dec,
                trackedStocksCount = breadth.trackedCount
            )

            niftyChangePct < 0.0 && dec > 65.0 -> MarketStrengthAssessment(
                condition = MarketCondition.BEARISH,
                headlineEn = "BROAD BEARISH PRESSURE",
                headlineHi = "व्यापक मंदी का दबाव",
                explanationEn = "Nifty 50 ($niftyStr) is accompanied by $decStr declining stocks. Broad selling pressure favors defensive or short setups.",
                explanationHi = "निफ्टी 50 ($niftyStr) के साथ $decStr शेयर गिर रहे हैं। व्यापक बिकवाली का दबाव सतर्कता का संकेत देता है।",
                niftyChangePct = niftyChangePct,
                advancingPct = adv,
                decliningPct = dec,
                trackedStocksCount = breadth.trackedCount
            )

            else -> MarketStrengthAssessment(
                condition = MarketCondition.NEUTRAL,
                headlineEn = "MIXED / NEUTRAL BREADTH",
                headlineHi = "मिश्रित / तटस्थ बाजार दिशा",
                explanationEn = "Nifty 50 ($niftyStr) with $advStr UP vs $decStr DOWN shows stock-specific rotation rather than a one-sided directional wave.",
                explanationHi = "निफ्टी 50 ($niftyStr) में $advStr तेजी बनाम $decStr गिरावट है। स्पष्ट दिशा के बिना सेक्टर-आधारित रोटेशन चल रहा है।",
                niftyChangePct = niftyChangePct,
                advancingPct = adv,
                decliningPct = dec,
                trackedStocksCount = breadth.trackedCount
            )
        }
    }

    /**
     * Computes all 15 NSE sectors sorted strongest to weakest.
     */
    fun computeSectorScanner(
        deduplicatedQuotes: Map<String, StockQuote>,
        previousSectorPctMap: Map<NseSector, Double> = emptyMap(),
        nowEpochMs: Long = System.currentTimeMillis()
    ): List<SectorMetrics> {
        val sessionStatus = MarketSessionEngine.evaluateSession(nowEpochMs)
        val isMarketOpen = sessionStatus.isIndianExchangeOpen

        return NseSector.entries.map { sector ->
            val symbols = NseUniverseRegistry.symbolsForSector(sector)
            val officialSize = symbols.size
            val rawQuotes = symbols.mapNotNull { sym -> deduplicatedQuotes[sym] }

            val quotes = rawQuotes.filter { isFreshBreadthQuote(it, isMarketOpen, nowEpochMs) }

            val coveragePct = if (officialSize > 0) (quotes.size * 100.0) / officialSize else 0.0
            val isSufficientSectorCoverage = coveragePct >= 85.0 && quotes.isNotEmpty()

            val up = if (isSufficientSectorCoverage) quotes.count { it.changePercent > 0.02 } else 0
            val down = if (isSufficientSectorCoverage) quotes.count { it.changePercent < -0.02 } else 0
            val unch = if (isSufficientSectorCoverage) quotes.size - up - down else 0
            val avgPct = if (isSufficientSectorCoverage) quotes.map { it.changePercent }.average() else 0.0
            val totalVol = if (isSufficientSectorCoverage) quotes.sumOf { it.volume } else 0L
            val strongest = if (isSufficientSectorCoverage) quotes.maxByOrNull { it.changePercent } else null
            val weakest = if (isSufficientSectorCoverage) quotes.minByOrNull { it.changePercent } else null
            val trend = when {
                !isSufficientSectorCoverage -> SectorTrend.NEUTRAL
                avgPct >= 0.35 && up >= down -> SectorTrend.BULLISH
                avgPct <= -0.35 && down >= up -> SectorTrend.BEARISH
                else -> SectorTrend.NEUTRAL
            }
            val breadthFactor = if (isSufficientSectorCoverage && quotes.isNotEmpty()) {
                (up - down).toDouble() / quotes.size.toDouble()
            } else 0.0
            val volWeight = ln(max(totalVol.toDouble(), 1.0)) / 15.0
            val proxyFlow = (avgPct * 1.4 + breadthFactor * 2.0) * volWeight
            val prevPct = previousSectorPctMap[sector] ?: avgPct
            val delta = avgPct - prevPct

            SectorMetrics(
                sector = sector,
                totalConstituents = quotes.size,
                upCount = up,
                downCount = down,
                unchangedCount = unch,
                pctChange = avgPct,
                totalVolume = totalVol,
                strongestStock = strongest,
                weakestStock = weakest,
                trend = trend,
                proxyMoneyFlowScore = proxyFlow,
                strengthDeltaFromPrev = delta,
                hasSufficientData = isSufficientSectorCoverage
            )
        }.sortedByDescending { it.pctChange }
    }

    fun computeSectorRotation(
        sortedSectors: List<SectorMetrics>,
        openingLeaderSector: NseSector? = null
    ): SectorRotationSummary {
        val active = sortedSectors.filter { it.totalConstituents > 0 }
        val strongestFive = active.take(5)
        val weakestFive = active.takeLast(5).reversed()
        val gaining = active.filter { it.strengthDeltaFromPrev > 0.05 }
            .sortedByDescending { it.strengthDeltaFromPrev }
            .take(4)
            .ifEmpty { active.take(3) }
        val losing = active.filter { it.strengthDeltaFromPrev < -0.05 }
            .sortedBy { it.strengthDeltaFromPrev }
            .take(4)
            .ifEmpty { active.takeLast(3).reversed() }

        val currentLeader = strongestFive.firstOrNull()?.sector
        val leadershipEn = when {
            currentLeader == null -> "Awaiting live sector feed for leadership tracking."
            openingLeaderSector != null && openingLeaderSector != currentLeader ->
                "Session leadership rotated from ${openingLeaderSector.titleEn} to ${currentLeader.titleEn}."
            else ->
                "${currentLeader.titleEn} leads current session relative strength (${String.format(Locale.US, "%+.2f%%", strongestFive.first().pctChange)})."
        }
        val leadershipHi = when {
            currentLeader == null -> "सेक्टर लीडरशिप ट्रैकिंग के लिए डेटा की प्रतीक्षा है।"
            openingLeaderSector != null && openingLeaderSector != currentLeader ->
                "सत्र नेतृत्व ${openingLeaderSector.titleHi} से बदलकर ${currentLeader.titleHi} पर आ गया है।"
            else ->
                "${currentLeader.titleHi} वर्तमान सत्र में सबसे मजबूत सेक्टर है (${String.format(Locale.US, "%+.2f%%", strongestFive.first().pctChange)})।"
        }

        return SectorRotationSummary(
            strongestFive = strongestFive,
            weakestFive = weakestFive,
            gainingStrength = gaining,
            losingStrength = losing,
            leadershipChangeNoteEn = leadershipEn,
            leadershipChangeNoteHi = leadershipHi
        )
    }

    fun filterStocks(
        stocks: List<StockQuote>,
        filter: StockFilterType,
        query: String = ""
    ): List<StockQuote> {
        val validStocks = stocks.filter { it.price > 0.0 && it.dataStatus != DataStatus.UNAVAILABLE }
        val searched = if (query.isBlank()) {
            validStocks
        } else {
            val q = query.trim().lowercase()
            validStocks.filter {
                it.shortSymbol.lowercase().contains(q) ||
                    it.name.lowercase().contains(q) ||
                    it.primarySector.titleEn.lowercase().contains(q)
            }
        }
        return when (filter) {
            StockFilterType.ALL -> searched.sortedByDescending { abs(it.changePercent) }
            StockFilterType.TOP_20_GAINERS -> searched.sortedByDescending { it.changePercent }.take(20)
            StockFilterType.TOP_20_LOSERS -> searched.sortedBy { it.changePercent }.take(20)
            StockFilterType.HIGHEST_VOLUME -> searched.filter { it.volume > 0L }.sortedByDescending { it.volume }.take(25)
            StockFilterType.STRONG_BULLISH -> searched.filter {
                it.changePercent >= 1.0 &&
                    it.technicals.vwap != null && it.price >= it.technicals.vwap &&
                    it.technicals.rsi14 != null && it.technicals.rsi14 >= 55.0
            }.sortedByDescending { it.changePercent }
            StockFilterType.STRONG_BEARISH -> searched.filter {
                it.changePercent <= -1.0 &&
                    it.technicals.vwap != null && it.price <= it.technicals.vwap &&
                    it.technicals.rsi14 != null && it.technicals.rsi14 <= 45.0
            }.sortedBy { it.changePercent }
            StockFilterType.CROSSING_VWAP -> searched.filter { it.technicals.isCrossingVwap }
                .sortedByDescending { abs(it.changePercent) }
            StockFilterType.EMA_BULLISH_CROSS -> searched.filter {
                it.technicals.isEma921BullishCross ||
                    (it.technicals.ema9 != null && it.technicals.ema21 != null &&
                        it.technicals.ema9 > it.technicals.ema21 && it.changePercent > 0.5)
            }.sortedByDescending { it.technicals.isEma921BullishCross }
            StockFilterType.EMA_BEARISH_CROSS -> searched.filter {
                it.technicals.isEma921BearishCross ||
                    (it.technicals.ema9 != null && it.technicals.ema21 != null &&
                        it.technicals.ema9 < it.technicals.ema21 && it.changePercent < -0.5)
            }.sortedByDescending { it.technicals.isEma921BearishCross }
        }
    }

    /**
     * Generates intraday trading intelligence strictly respecting the unified Intraday Data Validation Policy.
     * NEVER generates BUY/SELL from UNAVAILABLE, DELAYED, EOD, HISTORICAL, stale (>15 min),
     * missing-timestamp, or future-timestamp data.
     */
    fun generateIntradaySignals(
        stocks: List<StockQuote>,
        assessment: MarketStrengthAssessment,
        sectorMap: Map<NseSector, SectorMetrics>,
        nowEpochMs: Long = System.currentTimeMillis()
    ): List<IntradaySignal> {
        return stocks.mapNotNull { stock ->
            val tech = stock.technicals
            val sectorMetrics = sectorMap[stock.primarySector]
            if (!tech.isComplete || stock.price <= 0.0) {
                return@mapNotNull null
            }

            val dataValidation = MarketSessionEngine.validateIntradayData(
                dataStatus = stock.dataStatus,
                dataTimestampEpochMs = stock.lastUpdatedEpochMs,
                nowEpochMs = nowEpochMs
            )
            if (!dataValidation.isValid) {
                val blockReasonEn = dataValidation.failureReasonEn ?: "LIVE DATA UNAVAILABLE"
                val blockReasonHi = dataValidation.failureReasonHi ?: "लाइव डेटा अनुपलब्ध"
                return@mapNotNull IntradaySignal(
                    symbol = stock.symbol,
                    shortSymbol = stock.shortSymbol,
                    stockName = stock.name,
                    sectorName = stock.primarySector.titleEn,
                    action = SignalAction.WAIT,
                    currentPrice = stock.price,
                    entryZoneLow = null,
                    entryZoneHigh = null,
                    stopLoss = null,
                    target1 = null,
                    target2 = null,
                    riskRewardRatio = "N/A",
                    supportingIndicators = listOf("Blocked: $blockReasonEn (LIVE ≤15m required)"),
                    confidenceScore = 0,
                    explanationEn = "$blockReasonEn — intraday BUY/SELL blocked until fresh LIVE quote (≤15 min) is available.",
                    explanationHi = "$blockReasonHi — लाइव (≤15 मिनट) डेटा उपलब्ध होने तक इंट्राडे BUY/SELL रोका गया है।",
                    timestampEpochMs = stock.lastUpdatedEpochMs,
                    dataStatus = stock.dataStatus
                )
            }

            var bullScore = 0
            var bearScore = 0
            val reasons = mutableListOf<String>()

            // 1. Price vs VWAP
            val vwap = tech.vwap!!
            if (stock.price > vwap) {
                bullScore += 18
                reasons.add("Above VWAP (₹${String.format(Locale.US, "%.1f", vwap)})")
            } else {
                bearScore += 18
                reasons.add("Below VWAP (₹${String.format(Locale.US, "%.1f", vwap)})")
            }

            // 2. EMA 9 vs EMA 21
            val ema9 = tech.ema9!!
            val ema21 = tech.ema21!!
            if (ema9 > ema21) {
                bullScore += if (tech.isEma921BullishCross) 24 else 16
                reasons.add(if (tech.isEma921BullishCross) "EMA 9/21 Bullish Crossover" else "EMA 9 > EMA 21")
            } else {
                bearScore += if (tech.isEma921BearishCross) 24 else 16
                reasons.add(if (tech.isEma921BearishCross) "EMA 9/21 Bearish Crossover" else "EMA 9 < EMA 21")
            }

            // 3. RSI 14 momentum zone
            val rsi = tech.rsi14!!
            when {
                rsi in 55.0..74.0 -> {
                    bullScore += 16
                    reasons.add("RSI ${rsi.roundToInt()} Bullish Momentum")
                }
                rsi in 26.0..45.0 -> {
                    bearScore += 16
                    reasons.add("RSI ${rsi.roundToInt()} Bearish Momentum")
                }
                rsi > 74.0 -> reasons.add("RSI ${rsi.roundToInt()} Overbought Caution")
                rsi < 26.0 -> reasons.add("RSI ${rsi.roundToInt()} Oversold Caution")
            }

            // 4. MACD Histogram
            val hist = tech.macdHistogram ?: 0.0
            if (hist > 0) {
                bullScore += 14
                reasons.add("MACD Positive")
            } else if (hist < 0) {
                bearScore += 14
                reasons.add("MACD Negative")
            }

            // 5. Relative Volume Breakout
            val rvol = tech.relativeVolume ?: 1.0
            if (rvol >= 1.3) {
                if (stock.changePercent > 0) bullScore += 14 else if (stock.changePercent < 0) bearScore += 14
                reasons.add("Volume Breakout (${String.format(Locale.US, "%.1fx", rvol)} RVOL)")
            }

            // 6. Sector & Market Breadth Alignment
            if (sectorMetrics != null) {
                if (sectorMetrics.trend == SectorTrend.BULLISH) {
                    bullScore += 10
                    reasons.add("${sectorMetrics.sector.shortName} Sector Bullish")
                } else if (sectorMetrics.trend == SectorTrend.BEARISH) {
                    bearScore += 10
                    reasons.add("${sectorMetrics.sector.shortName} Sector Bearish")
                }
            }
            when (assessment.condition) {
                MarketCondition.BULLISH -> bullScore += 8
                MarketCondition.BEARISH -> bearScore += 8
                MarketCondition.DIVERGENCE -> {
                    // Penalize aggression during divergence
                    bullScore -= 10
                    bearScore -= 10
                    reasons.add("Breadth Divergence Caution")
                }
                MarketCondition.NEUTRAL -> Unit
            }

            // Safety gate: never emit live BUY/SELL when market is closed/HISTORICAL unless labeled wait or high-conviction review
            val dayRange = max(stock.dayHigh - stock.dayLow, stock.price * 0.012)
            val riskUnit = (dayRange * 0.45).coerceIn(stock.price * 0.006, stock.price * 0.025)

            val (action, score, entryLow, entryHigh, sl, t1, t2, explEn, explHi) = when {
                bullScore >= 66 && stock.changePercent > 0.2 -> {
                    val eLow = stock.price * 0.998
                    val eHigh = stock.price * 1.002
                    val stop = stock.price - riskUnit
                    val targ1 = stock.price + riskUnit * 1.5
                    val targ2 = stock.price + riskUnit * 2.5
                    SignalPack(
                        SignalAction.BUY,
                        bullScore.coerceIn(55, 92),
                        eLow, eHigh, stop, targ1, targ2,
                        "Bullish confluence across VWAP, EMA 9/21, momentum & sector trend. Risk-managed setup; not a profit guarantee.",
                        "VWAP, EMA 9/21, मोमेंटम और सेक्टर ट्रेंड में तेजी का संगम। जोखिम प्रबंधन आवश्यक है; मुनाफे की कोई गारंटी नहीं।"
                    )
                }
                bearScore >= 66 && stock.changePercent < -0.2 -> {
                    val eLow = stock.price * 0.998
                    val eHigh = stock.price * 1.002
                    val stop = stock.price + riskUnit
                    val targ1 = stock.price - riskUnit * 1.5
                    val targ2 = stock.price - riskUnit * 2.5
                    SignalPack(
                        SignalAction.SELL,
                        bearScore.coerceIn(55, 92),
                        eLow, eHigh, stop, targ1, targ2,
                        "Bearish confluence below VWAP with weak EMA/MACD & sector drag. Risk-managed setup; not a profit guarantee.",
                        "VWAP के नीचे कमजोर EMA/MACD और सेक्टर दबाव के साथ मंदी का संगम। मुनाफे की कोई गारंटी नहीं।"
                    )
                }
                else -> SignalPack(
                    SignalAction.WAIT,
                    max(bullScore, bearScore).coerceIn(30, 62),
                    null, null, null, null, null,
                    "Mixed indicators or divergence caution. Wait for cleaner VWAP/volume confirmation.",
                    "संकेतक मिश्रित हैं या विचलन चेतावनी सक्रिय है। स्पष्ट VWAP/वॉल्यूम पुष्टि की प्रतीक्षा करें।"
                )
            }

            IntradaySignal(
                symbol = stock.symbol,
                shortSymbol = stock.shortSymbol,
                stockName = stock.name,
                sectorName = stock.primarySector.titleEn,
                action = action,
                currentPrice = stock.price,
                entryZoneLow = entryLow,
                entryZoneHigh = entryHigh,
                stopLoss = sl,
                target1 = t1,
                target2 = t2,
                riskRewardRatio = if (action == SignalAction.WAIT) "N/A" else "1:2.0",
                supportingIndicators = reasons.take(5),
                confidenceScore = score,
                explanationEn = explEn,
                explanationHi = explHi,
                timestampEpochMs = stock.lastUpdatedEpochMs,
                dataStatus = stock.dataStatus
            )
        }.sortedWith(
            compareBy<IntradaySignal> {
                when (it.action) {
                    SignalAction.BUY -> 0
                    SignalAction.SELL -> 1
                    SignalAction.WAIT -> 2
                }
            }.thenByDescending { it.confidenceScore }
        )
    }

    private fun isFreshBreadthQuote(
        q: StockQuote,
        isMarketOpen: Boolean,
        nowEpochMs: Long
    ): Boolean {
        if (!q.price.isFinite() || q.price <= 0.0 || !q.changePercent.isFinite()) return false
        if (q.lastUpdatedEpochMs <= 0L) return false
        val age = nowEpochMs - q.lastUpdatedEpochMs
        if (age < 0L) return false

        return if (isMarketOpen) {
            when (q.dataStatus) {
                DataStatus.LIVE -> age <= MarketSessionEngine.SIGNAL_MAX_STALENESS_MS
                DataStatus.REST_SNAPSHOT -> age <= UpstoxMarketQuoteClient.DEFAULT_REST_STALE_THRESHOLD_MS
                DataStatus.STALE,
                DataStatus.DELAYED,
                DataStatus.EOD,
                DataStatus.HISTORICAL,
                DataStatus.DEMO,
                DataStatus.UNAVAILABLE -> false
            }
        } else {
            when (q.dataStatus) {
                DataStatus.EOD,
                DataStatus.LIVE,
                DataStatus.REST_SNAPSHOT -> age <= MarketSessionEngine.SWING_MAX_STALENESS_MS
                DataStatus.STALE,
                DataStatus.DELAYED,
                DataStatus.HISTORICAL,
                DataStatus.DEMO,
                DataStatus.UNAVAILABLE -> false
            }
        }
    }

    private fun isStaleOrExpiredBreadthQuote(
        q: StockQuote,
        isMarketOpen: Boolean,
        nowEpochMs: Long
    ): Boolean {
        if (!q.price.isFinite() || q.price <= 0.0 || !q.changePercent.isFinite()) return false
        if (q.lastUpdatedEpochMs <= 0L) return false
        val age = nowEpochMs - q.lastUpdatedEpochMs
        if (age < 0L) return false
        return if (isMarketOpen) {
            q.dataStatus == DataStatus.STALE ||
                (q.dataStatus == DataStatus.LIVE && age > MarketSessionEngine.SIGNAL_MAX_STALENESS_MS) ||
                (q.dataStatus == DataStatus.REST_SNAPSHOT && age > UpstoxMarketQuoteClient.DEFAULT_REST_STALE_THRESHOLD_MS)
        } else {
            q.dataStatus == DataStatus.STALE ||
                ((q.dataStatus == DataStatus.EOD || q.dataStatus == DataStatus.LIVE || q.dataStatus == DataStatus.REST_SNAPSHOT) &&
                    age > MarketSessionEngine.SWING_MAX_STALENESS_MS)
        }
    }

    private data class SignalPack(
        val action: SignalAction,
        val score: Int,
        val entryLow: Double?,
        val entryHigh: Double?,
        val sl: Double?,
        val t1: Double?,
        val t2: Double?,
        val explEn: String,
        val explHi: String
    )
}
