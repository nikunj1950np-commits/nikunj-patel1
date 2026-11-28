package com.example.data.ai

import android.util.Log
import com.example.domain.model.AppLanguage
import com.example.domain.model.DailyMarketReport
import com.example.domain.model.DailyReportType
import com.example.domain.model.DerivativesChainSnapshot
import com.example.domain.model.FiiDiiAiInterpretation
import com.example.domain.model.FiiDiiFlowData
import com.example.domain.model.IndexQuote
import com.example.domain.model.MacroQuote
import com.example.domain.model.MarketBreadthSummary
import com.example.domain.model.MarketDecisionSnapshot
import com.example.domain.model.MarketStrengthAssessment
import com.example.domain.model.NewsImpactAnalysis
import com.example.domain.model.NewsSentiment
import com.example.domain.model.OfficialNewsItem
import com.example.domain.model.SectorMetrics
import com.example.domain.model.StockDeepAnalysis
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.generationConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

interface MarketAiRepository {
    val isPlaceholderMode: Boolean

    suspend fun analyzeNewsImpact(
        news: OfficialNewsItem,
        macroQuotes: List<MacroQuote>,
        niftyQuote: IndexQuote?,
        language: AppLanguage
    ): Result<NewsImpactAnalysis>

    suspend fun generateDailyMarketReport(
        indices: List<IndexQuote>,
        macroQuotes: List<MacroQuote>,
        niftyBreadth: MarketBreadthSummary?,
        divergence: MarketStrengthAssessment,
        topSectors: List<SectorMetrics>,
        weakSectors: List<SectorMetrics>,
        topNews: List<OfficialNewsItem>,
        language: AppLanguage,
        reportType: DailyReportType = DailyReportType.INTRADAY,
        decisionSnapshot: MarketDecisionSnapshot? = null,
        fiiDiiFlow: FiiDiiFlowData? = null,
        niftyDerivatives: DerivativesChainSnapshot? = null,
        bankNiftyDerivatives: DerivativesChainSnapshot? = null
    ): Result<DailyMarketReport>

    suspend fun interpretFiiDii(
        flow: FiiDiiFlowData?,
        weeklyFiiNet: Double?,
        weeklyDiiNet: Double?,
        niftyQuote: IndexQuote?,
        language: AppLanguage
    ): FiiDiiAiInterpretation

    suspend fun explainStockSetup(analysis: StockDeepAnalysis, language: AppLanguage): String
}

/**
 * Gemini 3.8 Flash service via Firebase AI Logic (zero API key required; secured via App Check).
 * Uses strict responseSchema JSON output AND resilient transparent deterministic fallback
 * whenever Firebase AI Logic is unavailable, guaranteeing Daily Market Reports & FII/DII analysis
 * never fail with a dead-end error.
 */
class GeminiMarketAiService : MarketAiRepository {

    override val isPlaceholderMode: Boolean = false

    private val newsImpactSchema = Schema.obj(
        properties = mapOf(
            "sentiment" to Schema.enumeration(
                values = listOf("POSITIVE", "NEGATIVE", "NEUTRAL", "UNCERTAIN"),
                description = "Overall Indian stock market impact sentiment"
            ),
            "confidenceScore" to Schema.integer(description = "Confidence score from 0 to 100"),
            "impactSummary" to Schema.string(description = "Concise 2-4 sentence institutional analysis of how this policy/event affects Indian equities"),
            "affectedSectors" to Schema.array(
                items = Schema.string(),
                description = "Top 2-5 affected Indian NSE sectors (e.g. Nifty IT, Nifty Bank, Nifty Defence)"
            ),
            "affectedStocks" to Schema.array(
                items = Schema.string(),
                description = "Top 3-6 Indian NSE stock symbols with directional tag (e.g. HAL.NS (Positive), TCS.NS (Negative))"
            ),
            "intradayGuidance" to Schema.string(description = "Intraday trading intelligence watchpoints (VWAP, opening gap, volatility risk). Never guarantee profits."),
            "swingGuidance" to Schema.string(description = "Multi-day swing trading thesis and key macro triggers to watch.")
        )
    )

    private val dailyReportSchema = Schema.obj(
        properties = mapOf(
            "title" to Schema.string(description = "Sharp institutional headline for today's India-US market briefing"),
            "overallSentiment" to Schema.enumeration(
                values = listOf("POSITIVE", "NEGATIVE", "NEUTRAL", "UNCERTAIN"),
                description = "Overall session bias for Indian equities"
            ),
            "confidenceScore" to Schema.integer(description = "Confidence score 0-100"),
            "executiveSummary" to Schema.string(description = "4-6 sentence synthesis covering US/Asian markets, GIFT NIFTY, India VIX, FII/DII, F&O, breadth, sectors, Crude, Gold/Silver, USD/INR, and policy news"),
            "indiaUsPolicyHighlights" to Schema.array(
                items = Schema.string(),
                description = "3-5 key India & US government / central bank / corporate takeaways from provided headlines"
            ),
            "keyAffectedSectors" to Schema.array(
                items = Schema.string(),
                description = "3-6 key NSE sectors in focus today"
            ),
            "keyWatchStocks" to Schema.array(
                items = Schema.string(),
                description = "4-8 NSE stock symbols to monitor"
            ),
            "intradayPlaybook" to Schema.string(description = "Actionable intraday trading playbook incorporating breadth/divergence and support/resistance"),
            "swingPlaybook" to Schema.string(description = "Actionable 1-3 week swing trading outlook"),
            "riskWarnings" to Schema.array(
                items = Schema.string(),
                description = "2-4 risk factors (missing/delayed feeds, tariffs, divergence, crude oil, VIX, FOMC/RBI event risk)"
            )
        )
    )

    private val fiiDiiSchema = Schema.obj(
        properties = mapOf(
            "fiiStance" to Schema.string(description = "1-2 sentence interpretation of FII buying/selling stance"),
            "diiStance" to Schema.string(description = "1-2 sentence interpretation of DII support/absorption"),
            "institutionalSentiment" to Schema.string(description = "Concise label and 1-sentence net institutional sentiment"),
            "indexImpactSummary" to Schema.string(description = "2-3 sentence impact on NIFTY 50, BANK NIFTY & SENSEX")
        )
    )

    private val newsImpactModel by lazy {
        Firebase.ai.generativeModel(
            modelName = PRIMARY_MODEL_NAME,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = newsImpactSchema
                temperature = 0.25f
            }
        )
    }

    private val dailyReportModel by lazy {
        Firebase.ai.generativeModel(
            modelName = PRIMARY_MODEL_NAME,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = dailyReportSchema
                temperature = 0.3f
            }
        )
    }

    private val fiiDiiModel by lazy {
        Firebase.ai.generativeModel(
            modelName = PRIMARY_MODEL_NAME,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = fiiDiiSchema
                temperature = 0.25f
            }
        )
    }

    private val stockSetupModel by lazy {
        Firebase.ai.generativeModel(
            modelName = PRIMARY_MODEL_NAME,
            generationConfig = generationConfig {
                temperature = 0.25f
            }
        )
    }

    override suspend fun analyzeNewsImpact(
        news: OfficialNewsItem,
        macroQuotes: List<MacroQuote>,
        niftyQuote: IndexQuote?,
        language: AppLanguage
    ): Result<NewsImpactAnalysis> {
        return try {
            val langInstruction = if (language == AppLanguage.HI) {
                "Respond in clear, professional Hindi (Devanagari script) for impactSummary, intradayGuidance, and swingGuidance. Keep NSE stock tickers and sector names readable."
            } else {
                "Respond in crisp, institutional English suitable for Indian stock market traders."
            }

            val macroContext = macroQuotes.joinToString("; ") { q ->
                val priceStr = q.price?.let { String.format(Locale.US, "%.2f", it) } ?: "Unavailable"
                val pctStr = q.changePercent?.let { String.format(Locale.US, "%+.2f%%", it) } ?: "N/A"
                "${q.labelEn}: $priceStr ($pctStr)"
            }
            val niftyStr = niftyQuote?.price?.let {
                "Nifty 50: ${String.format(Locale.US, "%.2f", it)} (${String.format(Locale.US, "%+.2f%%", niftyQuote.changePercent ?: 0.0)})"
            } ?: "Nifty 50: Unavailable"

            val prompt = """
                You are a senior India-US Global Market Intelligence analyst advising Indian NSE/BSE equity traders.
                $langInstruction
                IMPORTANT: Never fabricate prices. Never guarantee profits. Provide objective risk-aware analysis.

                News Headline: ${news.title}
                Summary: ${news.summary}
                Source: ${news.sourceName} (Official Verified: ${news.isOfficialVerified})
                Country: ${news.country.labelEn}
                Tracking Dimension: ${news.dimension.titleEn}
                Event Date: ${news.eventDate}
                Current Market Telemetry: $niftyStr | $macroContext

                Evaluate the direct and second-order impact on Indian stock market sectors and NSE stocks, plus intraday and swing trading watchpoints.
            """.trimIndent()

            val response = withTimeout(45_000L) {
                newsImpactModel.generateContent(prompt)
            }
            val rawJson = response.text
                ?: return Result.success(buildDeterministicNewsFallback(news, language, "Empty Gemini response"))

            val json = JSONObject(rawJson)
            val sentiment = NewsSentiment.entries.firstOrNull {
                it.name == json.optString("sentiment", "NEUTRAL").uppercase(Locale.US)
            } ?: NewsSentiment.NEUTRAL

            val sectorsArr = json.optJSONArray("affectedSectors")
            val sectors = buildList {
                if (sectorsArr != null) {
                    for (i in 0 until sectorsArr.length()) add(sectorsArr.getString(i))
                }
            }
            val stocksArr = json.optJSONArray("affectedStocks")
            val stocks = buildList {
                if (stocksArr != null) {
                    for (i in 0 until stocksArr.length()) add(stocksArr.getString(i))
                }
            }

            Result.success(
                NewsImpactAnalysis(
                    newsId = news.id,
                    headline = news.title,
                    sourceName = news.sourceName,
                    sourceUrl = news.sourceUrl,
                    dimension = news.dimension.titleEn,
                    sentiment = sentiment,
                    confidenceScore = json.optInt("confidenceScore", 70).coerceIn(0, 100),
                    impactSummary = json.optString("impactSummary", ""),
                    affectedSectors = sectors,
                    affectedStocks = stocks,
                    intradayGuidance = json.optString("intradayGuidance", ""),
                    swingGuidance = json.optString("swingGuidance", ""),
                    language = language,
                    eventDate = news.eventDate,
                    disclaimer = if (language == AppLanguage.HI) {
                        "केवल शैक्षिक बाजार विश्लेषण — निवेश सलाह या मुनाफे की गारंटी नहीं।"
                    } else {
                        "AI market intelligence for educational research only — not investment advice or guaranteed returns."
                    }
                )
            )
        } catch (e: CancellationException) {
            if (e is TimeoutCancellationException) {
                Result.success(buildDeterministicNewsFallback(news, language, "Cloud AI timed out"))
            } else throw e
        } catch (e: Exception) {
            Log.w(TAG, "Gemini news analysis falling back to rule engine: ${e.message}")
            Result.success(buildDeterministicNewsFallback(news, language, e.localizedMessage ?: "Cloud AI unreachable"))
        }
    }

    /**
     * Module 6: Daily AI Market Intelligence Report (Pre-Market, Intraday 30m, Closing).
     * Includes US/Asian markets, GIFT NIFTY, India VIX, FII/DII, F&O, Breadth, Sectors,
     * Crude, Gold & Silver, USD/INR, Policy News, S/R, Probabilities, IST timestamp,
     * Data Sources, and Missing/Delayed Warnings.
     * Primary: Gemini 3.8 Flash via Firebase AI Logic.
     * Resilient fallback: Transparent Quantitative Briefing built strictly from real fetched telemetry.
     */
    override suspend fun generateDailyMarketReport(
        indices: List<IndexQuote>,
        macroQuotes: List<MacroQuote>,
        niftyBreadth: MarketBreadthSummary?,
        divergence: MarketStrengthAssessment,
        topSectors: List<SectorMetrics>,
        weakSectors: List<SectorMetrics>,
        topNews: List<OfficialNewsItem>,
        language: AppLanguage,
        reportType: DailyReportType,
        decisionSnapshot: MarketDecisionSnapshot?,
        fiiDiiFlow: FiiDiiFlowData?,
        niftyDerivatives: DerivativesChainSnapshot?,
        bankNiftyDerivatives: DerivativesChainSnapshot?
    ): Result<DailyMarketReport> {
        val nowMs = System.currentTimeMillis()
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(nowMs))
        val istStamp = formatIstTimestamp(nowMs)

        val dataSources = buildList {
            add("Yahoo Finance Public (NSE/BSE/US/Asia/FX/Commodities)")
            add("Official RSS (PIB, RBI, SEBI, Federal Reserve, White House)")
            if (fiiDiiFlow?.fiiNetCrore != null) add(fiiDiiFlow.source)
            if (niftyDerivatives?.pcr != null) add(niftyDerivatives.source)
        }

        val missingWarnings = buildList {
            if (decisionSnapshot != null) addAll(decisionSnapshot.missingDataWarnings.take(5))
            val unavailableMacros = macroQuotes.filter { it.price == null }.map { it.labelEn }
            if (unavailableMacros.isNotEmpty()) {
                add("Unavailable feeds: ${unavailableMacros.joinToString(", ")}")
            }
            val delayedCount = indices.count { it.dataStatus.name != "LIVE" }
            if (delayedCount > 0) {
                add("Index/equity prices use public delayed/EOD feed (not real-time broker WebSocket ticks).")
            }
        }.distinct()

        val srSummary = buildSupportResistanceSummary(decisionSnapshot)

        val indicesText = indices.joinToString(" | ") { idx ->
            val p = idx.price?.let { String.format(Locale.US, "%.2f", it) } ?: "N/A"
            val c = idx.changePercent?.let { String.format(Locale.US, "%+.2f%%", it) } ?: "N/A"
            "${idx.nameEn}: $p ($c) [${idx.dataStatus.labelEn}]"
        }
        val macroText = macroQuotes.joinToString(" | ") { m ->
            val p = m.price?.let { String.format(Locale.US, "%.2f", it) } ?: "DATA NOT AVAILABLE"
            val c = m.changePercent?.let { String.format(Locale.US, "%+.2f%%", it) } ?: "N/A"
            "${m.labelEn}: $p ($c)"
        }
        val breadthText = niftyBreadth?.let {
            "Nifty 50 Breadth: ${it.advancing} UP / ${it.declining} DOWN / ${it.unchanged} UNCH (A/D ${String.format(Locale.US, "%.2f", it.adRatio)}). Condition: ${divergence.condition.labelEn}"
        } ?: "Breadth data unavailable."
        val fiiText = if (fiiDiiFlow?.fiiNetCrore != null || fiiDiiFlow?.diiNetCrore != null) {
            "FII Net: ₹${fmtSigned(fiiDiiFlow.fiiNetCrore)} Cr | DII Net: ₹${fmtSigned(fiiDiiFlow.diiNetCrore)} Cr (${fiiDiiFlow.dataStatus.labelEn})"
        } else {
            "FII/DII Cash: DATA NOT AVAILABLE"
        }
        val foText = if (niftyDerivatives?.pcr != null) {
            "NIFTY PCR ${fmt2(niftyDerivatives.pcr)} | Max Pain ${niftyDerivatives.maxPainStrike ?: "N/A"} | BankNifty PCR ${bankNiftyDerivatives?.pcr?.let { fmt2(it) } ?: "N/A"}"
        } else {
            "F&O Option Chain / PCR / Max Pain: DATA NOT AVAILABLE"
        }
        val probText = if (decisionSnapshot != null && !decisionSnapshot.isInsufficientData) {
            "Bullish ${decisionSnapshot.bullishProbability}% / Bearish ${decisionSnapshot.bearishProbability}% / Sideways ${decisionSnapshot.sidewaysProbability}%"
        } else {
            "INSUFFICIENT DATA"
        }

        val strongSecText = topSectors.joinToString(", ") {
            "${it.sector.titleEn} (${String.format(Locale.US, "%+.2f%%", it.pctChange)})"
        }
        val weakSecText = weakSectors.joinToString(", ") {
            "${it.sector.titleEn} (${String.format(Locale.US, "%+.2f%%", it.pctChange)})"
        }
        val headlinesText = topNews.take(10).joinToString("\n") { n ->
            "- [${n.country.labelEn} | ${n.dimension.titleEn} | ${n.sourceName}] ${n.title}"
        }

        val langInstruction = if (language == AppLanguage.HI) {
            "Write ALL narrative fields in clear professional Hindi (Devanagari). Keep stock symbols and numeric levels in English."
        } else {
            "Write in sharp institutional English for active Indian intraday and swing traders."
        }

        return try {
            val prompt = """
                Generate a ${reportType.labelEn} (${reportType.scheduleHint}) for Indian stock market traders for $today ($istStamp).
                $langInstruction
                STRICT RULES: Never fabricate live prices, OI, or FII/DII numbers not present in context. Explicitly respect DATA NOT AVAILABLE fields. Never guarantee profits.

                Indices: $indicesText
                US, Asian, Commodities (Crude/Gold/Silver), FX (USD/INR/DXY), India VIX & GIFT NIFTY: $macroText
                FII / DII Activity: $fiiText
                Derivatives / F&O: $foText
                Market Breadth & Divergence: $breadthText
                Weighted Model Probabilities: $probText
                Key Support & Resistance: $srSummary
                Strongest Sectors: $strongSecText
                Weakest Sectors: $weakSecText
                Latest Official & Financial Headlines:
                $headlinesText
            """.trimIndent()

            val response = withTimeout(45_000L) {
                dailyReportModel.generateContent(prompt)
            }
            val rawJson = response.text
                ?: return Result.success(
                    buildDeterministicDailyReportFallback(
                        today = today,
                        istStamp = istStamp,
                        reportType = reportType,
                        indices = indices,
                        macroQuotes = macroQuotes,
                        niftyBreadth = niftyBreadth,
                        divergence = divergence,
                        topSectors = topSectors,
                        weakSectors = weakSectors,
                        topNews = topNews,
                        decisionSnapshot = decisionSnapshot,
                        fiiDiiFlow = fiiDiiFlow,
                        dataSources = dataSources,
                        missingWarnings = missingWarnings,
                        srSummary = srSummary,
                        language = language,
                        fallbackReason = "Empty Gemini response"
                    )
                )

            val json = JSONObject(rawJson)
            val sentiment = NewsSentiment.entries.firstOrNull {
                it.name == json.optString("overallSentiment", "NEUTRAL").uppercase(Locale.US)
            } ?: NewsSentiment.NEUTRAL

            fun readArray(key: String): List<String> {
                val arr = json.optJSONArray(key) ?: return emptyList()
                return (0 until arr.length()).map { arr.getString(it) }
            }

            Result.success(
                DailyMarketReport(
                    reportDate = today,
                    title = json.optString("title", "${reportType.labelEn} — $today"),
                    overallSentiment = sentiment,
                    confidenceScore = json.optInt("confidenceScore", 70).coerceIn(0, 100),
                    executiveSummary = json.optString("executiveSummary", ""),
                    indiaUsPolicyHighlights = readArray("indiaUsPolicyHighlights"),
                    keyAffectedSectors = readArray("keyAffectedSectors"),
                    keyWatchStocks = readArray("keyWatchStocks"),
                    intradayPlaybook = json.optString("intradayPlaybook", ""),
                    swingPlaybook = json.optString("swingPlaybook", ""),
                    riskWarnings = readArray("riskWarnings"),
                    language = language,
                    reportType = reportType,
                    generatedAtIst = istStamp,
                    dataSources = dataSources,
                    missingDataWarnings = missingWarnings,
                    bullishProb = decisionSnapshot?.takeIf { !it.isInsufficientData }?.bullishProbability,
                    bearishProb = decisionSnapshot?.takeIf { !it.isInsufficientData }?.bearishProbability,
                    sidewaysProb = decisionSnapshot?.takeIf { !it.isInsufficientData }?.sidewaysProbability,
                    supportResistanceSummary = srSummary,
                    generatedByLabel = "Gemini 3.8 Flash (Firebase AI Logic)"
                )
            )
        } catch (e: CancellationException) {
            if (e is TimeoutCancellationException) {
                Result.success(
                    buildDeterministicDailyReportFallback(
                        today, istStamp, reportType, indices, macroQuotes, niftyBreadth, divergence,
                        topSectors, weakSectors, topNews, decisionSnapshot, fiiDiiFlow,
                        dataSources, missingWarnings, srSummary, language, "Gemini request timed out"
                    )
                )
            } else throw e
        } catch (e: Exception) {
            Log.w(TAG, "Gemini daily report falling back to deterministic analytical engine: ${e.message}")
            Result.success(
                buildDeterministicDailyReportFallback(
                    today, istStamp, reportType, indices, macroQuotes, niftyBreadth, divergence,
                    topSectors, weakSectors, topNews, decisionSnapshot, fiiDiiFlow,
                    dataSources, missingWarnings, srSummary, language, e.localizedMessage ?: "Firebase AI Logic unavailable"
                )
            )
        }
    }

    /**
     * Module 5: AI Institutional Flow Interpretation (FII/DII).
     */
    override suspend fun interpretFiiDii(
        flow: FiiDiiFlowData?,
        weeklyFiiNet: Double?,
        weeklyDiiNet: Double?,
        niftyQuote: IndexQuote?,
        language: AppLanguage
    ): FiiDiiAiInterpretation {
        val istStamp = formatIstTimestamp(System.currentTimeMillis())
        if (flow?.fiiNetCrore == null && flow?.diiNetCrore == null) {
            return FiiDiiAiInterpretation(
                fiiStance = "DATA NOT AVAILABLE — Official NSE FII cash flow not reachable on current session.",
                diiStance = "DATA NOT AVAILABLE — Official NSE DII cash flow not reachable on current session.",
                institutionalSentiment = "INSUFFICIENT INSTITUTIONAL DATA",
                indexImpactSummary = "Cannot assess institutional absorption without verified NSE EOD cash flow numbers. Tap 'Verify on NSE' for official figures.",
                generatedByLabel = "Data Integrity Guard",
                generatedAtIst = istStamp
            )
        }

        val fallback = buildDeterministicFiiDiiFallback(flow, weeklyFiiNet, weeklyDiiNet, niftyQuote, istStamp, "Quantitative Institutional Engine")
        return try {
            val langNote = if (language == AppLanguage.HI) "Respond in clear Hindi (Devanagari)." else "Respond in crisp English."
            val prompt = """
                Analyze Indian institutional cash market flows for NSE/BSE traders. $langNote
                Never fabricate data or guarantee returns.
                Date: ${flow.dateStr} (${flow.dataStatus.labelEn})
                FII Buy: ${flow.fiiBuyCrore ?: "N/A"} Cr | FII Sell: ${flow.fiiSellCrore ?: "N/A"} Cr | FII Net: ${flow.fiiNetCrore ?: "N/A"} Cr
                DII Buy: ${flow.diiBuyCrore ?: "N/A"} Cr | DII Sell: ${flow.diiSellCrore ?: "N/A"} Cr | DII Net: ${flow.diiNetCrore ?: "N/A"} Cr
                Weekly Accumulated FII Net: ${weeklyFiiNet ?: "N/A"} Cr | Weekly DII Net: ${weeklyDiiNet ?: "N/A"} Cr
                Nifty 50: ${niftyQuote?.price ?: "N/A"} (${niftyQuote?.changePercent ?: "N/A"}%)
            """.trimIndent()

            val response = withTimeout(30_000L) { fiiDiiModel.generateContent(prompt) }
            val json = JSONObject(response.text ?: return fallback)
            FiiDiiAiInterpretation(
                fiiStance = json.optString("fiiStance", fallback.fiiStance),
                diiStance = json.optString("diiStance", fallback.diiStance),
                institutionalSentiment = json.optString("institutionalSentiment", fallback.institutionalSentiment),
                indexImpactSummary = json.optString("indexImpactSummary", fallback.indexImpactSummary),
                generatedByLabel = "Gemini 3.8 Flash (Firebase AI Logic)",
                generatedAtIst = istStamp
            )
        } catch (e: CancellationException) {
            if (e is TimeoutCancellationException) fallback else throw e
        } catch (e: Exception) {
            Log.w(TAG, "FII/DII Gemini interpretation fallback: ${e.message}")
            fallback
        }
    }

    /**
     * Module 4: Optional concise AI commentary on a stock's computed technical setup.
     */
    override suspend fun explainStockSetup(analysis: StockDeepAnalysis, language: AppLanguage): String {
        val fallback = analysis.setupExplanation
        return try {
            val langNote = if (language == AppLanguage.HI) "Write 3 concise sentences in Hindi." else "Write 3 concise institutional sentences in English."
            val prompt = """
                Explain this stock technical setup objectively. $langNote Never invent prices or promise profits.
                Stock: ${analysis.shortSymbol} (${analysis.name}) | Timeframe: ${analysis.timeframe.label}
                Price: ${analysis.currencySymbol}${fmt2(analysis.currentPrice)} (${fmtSigned(analysis.changePercent)}%) | Recommendation: ${analysis.recommendation.labelEn}
                EMA9: ${analysis.ema9?.let { fmt2(it) } ?: "N/A"} | EMA21: ${analysis.ema21?.let { fmt2(it) } ?: "N/A"} | RSI14: ${analysis.rsi14?.let { fmt2(it) } ?: "N/A"} | VWAP: ${analysis.vwap?.let { fmt2(it) } ?: "N/A"}
                Price Action: ${analysis.priceActionSummary}
                Reasons: ${analysis.reasons.joinToString("; ")}
                Conflicts: ${analysis.conflictingSignals.joinToString("; ")}
            """.trimIndent()
            val response = withTimeout(45_000L) { stockSetupModel.generateContent(prompt) }
            response.text?.trim()?.takeIf { it.isNotBlank() } ?: fallback
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Stock setup Gemini timed out after 45s", e)
            fallback
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Stock setup Gemini call failed", e)
            fallback
        }
    }

    private fun buildDeterministicNewsFallback(
        news: OfficialNewsItem,
        language: AppLanguage,
        reason: String
    ): NewsImpactAnalysis {
        val sectors = news.dimension.impactedSectors.map { it.titleEn }
        val isHi = language == AppLanguage.HI
        return NewsImpactAnalysis(
            newsId = news.id,
            headline = news.title,
            sourceName = news.sourceName,
            sourceUrl = news.sourceUrl,
            dimension = news.dimension.titleEn,
            sentiment = news.quickSentiment,
            confidenceScore = 55,
            impactSummary = if (isHi) {
                "स्वचालित नीति-आधारित विश्लेषण ($reason): '${news.dimension.titleHi}' से जुड़ी इस खबर का प्राथमिक प्रभाव ${sectors.joinToString(", ")} सेक्टर पर पड़ सकता है।"
            } else {
                "Rule-based policy analysis (Cloud AI fallback: $reason): This ${news.country.labelEn} headline under '${news.dimension.titleEn}' primarily affects ${sectors.joinToString(", ")}."
            },
            affectedSectors = sectors,
            affectedStocks = emptyList(),
            intradayGuidance = if (isHi) {
                "इंट्राडे में प्रभावित सेक्टर के शेयरों में VWAP और वॉल्यूम ब्रेकआउट की पुष्टि के बाद ही निर्णय लें।"
            } else {
                "Monitor opening reaction, VWAP hold, and relative volume across affected sector leaders before entering intraday setups."
            },
            swingGuidance = if (isHi) {
                "1–3 सप्ताह के स्विंग दृष्टिकोण के लिए RBI/FOMC और आधिकारिक अनुवर्ती घोषणाओं पर नजर रखें।"
            } else {
                "Watch follow-through across daily EMA 9/21 and institutional cash flows over the next 3–5 sessions."
            },
            language = language,
            eventDate = news.eventDate,
            disclaimer = "Quantitative policy-mapping fallback (Cloud AI unavailable). Educational research only — not investment advice."
        )
    }

    private fun buildDeterministicDailyReportFallback(
        today: String,
        istStamp: String,
        reportType: DailyReportType,
        indices: List<IndexQuote>,
        macroQuotes: List<MacroQuote>,
        niftyBreadth: MarketBreadthSummary?,
        divergence: MarketStrengthAssessment,
        topSectors: List<SectorMetrics>,
        weakSectors: List<SectorMetrics>,
        topNews: List<OfficialNewsItem>,
        decisionSnapshot: MarketDecisionSnapshot?,
        fiiDiiFlow: FiiDiiFlowData?,
        dataSources: List<String>,
        missingWarnings: List<String>,
        srSummary: String,
        language: AppLanguage,
        fallbackReason: String
    ): DailyMarketReport {
        val isHi = language == AppLanguage.HI
        val nifty = indices.firstOrNull { it.symbol == "^NSEI" }
        val sensex = indices.firstOrNull { it.symbol == "^BSESN" }
        val bank = indices.firstOrNull { it.symbol == "^NSEBANK" }
        val macroMap = macroQuotes.associateBy { it.id }

        val sentiment = when {
            decisionSnapshot == null || decisionSnapshot.isInsufficientData -> NewsSentiment.UNCERTAIN
            decisionSnapshot.bullishProbability >= 55 -> NewsSentiment.POSITIVE
            decisionSnapshot.bearishProbability >= 55 -> NewsSentiment.NEGATIVE
            else -> NewsSentiment.NEUTRAL
        }

        val usSummary = listOfNotNull(
            macroMap["NASDAQ"]?.changePercent?.let { "Nasdaq ${fmtSigned(it)}%" },
            macroMap["SP500"]?.changePercent?.let { "S&P 500 ${fmtSigned(it)}%" },
            macroMap["DOW"]?.changePercent?.let { "Dow ${fmtSigned(it)}%" }
        ).joinToString(", ").ifBlank { "US data unavailable" }

        val asiaSummary = listOfNotNull(
            macroMap["NIKKEI"]?.changePercent?.let { "Nikkei ${fmtSigned(it)}%" },
            macroMap["HANGSENG"]?.changePercent?.let { "Hang Seng ${fmtSigned(it)}%" }
        ).joinToString(", ").ifBlank { "Asian data unavailable" }

        val commSummary = listOfNotNull(
            macroMap["BRENT"]?.price?.let { "Brent $${fmt2(it)}" },
            macroMap["GOLD"]?.price?.let { "Gold $${fmt2(it)}" },
            macroMap["SILVER"]?.price?.let { "Silver $${fmt2(it)}" },
            macroMap["USDINR"]?.price?.let { "USD/INR ₹${fmt2(it)}" },
            macroMap["INDIAVIX"]?.price?.let { "India VIX ${fmt2(it)}" }
        ).joinToString(" | ").ifBlank { "Macro commodities syncing" }

        val fiiText = if (fiiDiiFlow?.fiiNetCrore != null) {
            "FII Net ₹${fmtSigned(fiiDiiFlow.fiiNetCrore)} Cr / DII Net ₹${fmtSigned(fiiDiiFlow.diiNetCrore)} Cr (${fiiDiiFlow.dataStatus.labelEn})."
        } else {
            "FII/DII official NSE EOD feed currently unavailable."
        }

        val execSummary = buildString {
            append("${reportType.labelEn} ($istStamp): ")
            append("NIFTY 50 at ${nifty?.price?.let { fmt2(it) } ?: "N/A"} (${fmtSigned(nifty?.changePercent)}%), ")
            append("SENSEX at ${sensex?.price?.let { fmt2(it) } ?: "N/A"} (${fmtSigned(sensex?.changePercent)}%), ")
            append("BANK NIFTY at ${bank?.price?.let { fmt2(it) } ?: "N/A"} (${fmtSigned(bank?.changePercent)}%). ")
            append("Global cues — US: $usSummary; Asia: $asiaSummary. ")
            append("Macro & Volatility: $commSummary. ")
            if (niftyBreadth != null && niftyBreadth.trackedCount > 0) {
                append("Nifty 50 Breadth stands at ${niftyBreadth.advancing} UP / ${niftyBreadth.declining} DOWN (A/D ${fmt2(niftyBreadth.adRatio)}). ")
            }
            append(fiiText)
        }

        val highlights = topNews.take(4).map { "[${it.sourceName}] ${it.title}" }
            .ifEmpty { listOf("Official RSS headlines syncing — tap Refresh News to load PIB, RBI, SEBI & Federal Reserve updates.") }

        val strongNames = topSectors.take(3).map { "${it.sector.titleEn} (${fmtSigned(it.pctChange)}%)" }
        val weakNames = weakSectors.takeLast(2).map { "${it.sector.titleEn} (${fmtSigned(it.pctChange)}%)" }
        val watchStocks = topSectors.take(3).mapNotNull { it.strongestStock?.shortSymbol } +
            weakSectors.takeLast(2).mapNotNull { it.weakestStock?.shortSymbol }

        val intradayPlay = buildString {
            append(decisionSnapshot?.expectedNiftyOpeningBias ?: divergence.explanationEn)
            append(" ")
            append(decisionSnapshot?.intradayMarketDirection ?: "")
            if (srSummary.isNotBlank()) append(" Key levels: $srSummary.")
        }

        val swingPlay = if (isHi) {
            "मजबूत सेक्टर (${strongNames.joinToString(", ")}) में डेली EMA 9/21 सपोर्ट पर पुलबैक देखें। कमजोर सेक्टर (${weakNames.joinToString(", ")}) में जोखिम नियंत्रण रखें।"
        } else {
            "Focus relative-strength watchlists in leading sectors (${strongNames.joinToString(", ")}) while avoiding weak breadth laggards (${weakNames.joinToString(", ")}). Confirm daily EMA 9/21 and institutional cash flows."
        }

        val risks = (decisionSnapshot?.marketRisks.orEmpty() + missingWarnings).distinct().take(4)
            .ifEmpty { listOf("Monitor RBI/Fed event risk, crude oil volatility, and delayed data warnings before trading.") }

        return DailyMarketReport(
            reportDate = today,
            title = if (isHi) "${reportType.labelHi} — $today (${decisionSnapshot?.overallSentimentHi ?: divergence.condition.labelHi})"
            else "${reportType.labelEn} — $today (${decisionSnapshot?.overallSentimentEn ?: divergence.condition.labelEn})",
            overallSentiment = sentiment,
            confidenceScore = if (decisionSnapshot != null && !decisionSnapshot.isInsufficientData) {
                maxOf(decisionSnapshot.bullishProbability, decisionSnapshot.bearishProbability, decisionSnapshot.sidewaysProbability)
            } else 0,
            executiveSummary = execSummary,
            indiaUsPolicyHighlights = highlights,
            keyAffectedSectors = (strongNames + weakNames).ifEmpty { listOf("Syncing 15 NSE sectors") },
            keyWatchStocks = watchStocks.distinct().ifEmpty { listOf("RELIANCE", "HDFCBANK", "ICICIBANK", "TCS", "INFY") },
            intradayPlaybook = intradayPlay,
            swingPlaybook = swingPlay,
            riskWarnings = risks,
            language = language,
            reportType = reportType,
            generatedAtIst = istStamp,
            dataSources = dataSources,
            missingDataWarnings = missingWarnings,
            bullishProb = decisionSnapshot?.takeIf { !it.isInsufficientData }?.bullishProbability,
            bearishProb = decisionSnapshot?.takeIf { !it.isInsufficientData }?.bearishProbability,
            sidewaysProb = decisionSnapshot?.takeIf { !it.isInsufficientData }?.sidewaysProbability,
            supportResistanceSummary = srSummary,
            generatedByLabel = "Quantitative Briefing Engine (Gemini Cloud fallback: ${fallbackReason.take(55)})"
        )
    }

    private fun buildDeterministicFiiDiiFallback(
        flow: FiiDiiFlowData,
        weeklyFiiNet: Double?,
        weeklyDiiNet: Double?,
        niftyQuote: IndexQuote?,
        istStamp: String,
        label: String
    ): FiiDiiAiInterpretation {
        val fii = flow.fiiNetCrore ?: 0.0
        val dii = flow.diiNetCrore ?: 0.0
        val combined = fii + dii

        val fiiStance = when {
            fii > 500 -> "FIIs were strong net buyers (+₹${fmt2(fii)} Cr), injecting foreign liquidity into large-cap Indian equities."
            fii < -500 -> "FIIs were aggressive net sellers (₹${fmt2(fii)} Cr), creating supply pressure in heavyweights."
            else -> "FII cash activity was relatively muted (₹${fmtSigned(fii)} Cr), showing selective positioning."
        }
        val diiStance = when {
            dii > 500 -> "DIIs provided firm domestic buying support (+₹${fmt2(dii)} Cr), absorbing market dips."
            dii < -500 -> "DIIs booked profits (₹${fmt2(dii)} Cr), reducing domestic cushion."
            else -> "DII flows were balanced (₹${fmtSigned(dii)} Cr)."
        }
        val sentiment = when {
            fii > 0 && dii > 0 -> "BULLISH INSTITUTIONAL ALIGNMENT (Combined +₹${fmt2(combined)} Cr)"
            fii < 0 && dii > abs(fii) -> "DII ABSORPTION OF FII SELLING (Net +₹${fmt2(combined)} Cr — Range Support)"
            fii < 0 && dii < 0 -> "BEARISH INSTITUTIONAL DISTRIBUTION (Combined ₹${fmt2(combined)} Cr)"
            else -> "MIXED / TUG-OF-WAR INSTITUTIONAL FLOW (Combined ₹${fmtSigned(combined)} Cr)"
        }
        val impact = buildString {
            append("With combined institutional net flow at ₹${fmtSigned(combined)} Cr")
            if (weeklyFiiNet != null && weeklyDiiNet != null) {
                append(" and recent cumulative FII ₹${fmtSigned(weeklyFiiNet)} Cr vs DII ₹${fmtSigned(weeklyDiiNet)} Cr")
            }
            append(", monitor NIFTY 50 (${niftyQuote?.price?.let { fmt2(it) } ?: "N/A"}) & BANK NIFTY support levels for follow-through. ")
            append("Note: NSE cash FII/DII figures are provisional EOD and not intraday ticks.")
        }

        return FiiDiiAiInterpretation(
            fiiStance = fiiStance,
            diiStance = diiStance,
            institutionalSentiment = sentiment,
            indexImpactSummary = impact,
            generatedByLabel = label,
            generatedAtIst = istStamp
        )
    }

    private fun buildSupportResistanceSummary(decision: MarketDecisionSnapshot?): String {
        if (decision == null) return ""
        val nSup = decision.niftySupports.joinToString("/") { String.format(Locale.US, "%.0f", it) }.ifBlank { "—" }
        val nRes = decision.niftyResistances.joinToString("/") { String.format(Locale.US, "%.0f", it) }.ifBlank { "—" }
        val sSup = decision.sensexSupports.joinToString("/") { String.format(Locale.US, "%.0f", it) }.ifBlank { "—" }
        val sRes = decision.sensexResistances.joinToString("/") { String.format(Locale.US, "%.0f", it) }.ifBlank { "—" }
        return "NIFTY Sup: $nSup | Res: $nRes • SENSEX Sup: $sSup | Res: $sRes"
    }

    private fun formatIstTimestamp(epochMs: Long): String {
        val fmt = SimpleDateFormat("dd MMM yyyy, hh:mm a 'IST'", Locale.US)
        fmt.timeZone = TimeZone.getTimeZone("Asia/Kolkata")
        return fmt.format(Date(epochMs))
    }

    private fun abs(v: Double) = kotlin.math.abs(v)
    private fun fmt2(v: Double) = String.format(Locale.US, "%,.2f", v)
    private fun fmtSigned(v: Double?) = if (v == null) "N/A" else String.format(Locale.US, "%+.2f", v)

    internal fun buildPlaceholderNewsAnalysis(
        news: OfficialNewsItem,
        language: AppLanguage
    ): NewsImpactAnalysis {
        val base = buildDeterministicNewsFallback(news, language, "AI features require Firebase")
        val prefix = if (language == AppLanguage.HI) {
            "[सैंपल प्लेसहोल्डर — AI सुविधाओं के लिए Firebase आवश्यक है] "
        } else {
            "[Sample Placeholder — AI features require Firebase] "
        }
        return base.copy(
            impactSummary = "$prefix${base.impactSummary}",
            disclaimer = if (language == AppLanguage.HI) {
                "AI सुविधाओं के लिए Firebase आवश्यक है। वर्तमान में सैंपल प्लेसहोल्डर विश्लेषण दिखाया जा रहा है।"
            } else {
                "AI features require Firebase. Showing sample placeholder response based on sector rules."
            }
        )
    }

    internal fun buildPlaceholderDailyReport(
        indices: List<IndexQuote>,
        macroQuotes: List<MacroQuote>,
        niftyBreadth: MarketBreadthSummary?,
        divergence: MarketStrengthAssessment,
        topSectors: List<SectorMetrics>,
        weakSectors: List<SectorMetrics>,
        topNews: List<OfficialNewsItem>,
        language: AppLanguage,
        reportType: DailyReportType,
        decisionSnapshot: MarketDecisionSnapshot?,
        fiiDiiFlow: FiiDiiFlowData?
    ): DailyMarketReport {
        val nowMs = System.currentTimeMillis()
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(nowMs))
        val istStamp = formatIstTimestamp(nowMs)
        val dataSources = buildList {
            add("Yahoo Finance Public (NSE/BSE/US/Asia/FX/Commodities)")
            add("Official RSS (PIB, RBI, SEBI, Federal Reserve, White House)")
            if (fiiDiiFlow?.fiiNetCrore != null) add(fiiDiiFlow.source)
        }
        val missingWarnings = buildList {
            if (decisionSnapshot != null) addAll(decisionSnapshot.missingDataWarnings.take(5))
            val unavailableMacros = macroQuotes.filter { it.price == null }.map { it.labelEn }
            if (unavailableMacros.isNotEmpty()) {
                add("Unavailable feeds: ${unavailableMacros.joinToString(", ")}")
            }
            add("AI features require Firebase — showing sample placeholder briefing.")
        }.distinct()
        val srSummary = buildSupportResistanceSummary(decisionSnapshot)
        return buildDeterministicDailyReportFallback(
            today = today,
            istStamp = istStamp,
            reportType = reportType,
            indices = indices,
            macroQuotes = macroQuotes,
            niftyBreadth = niftyBreadth,
            divergence = divergence,
            topSectors = topSectors,
            weakSectors = weakSectors,
            topNews = topNews,
            decisionSnapshot = decisionSnapshot,
            fiiDiiFlow = fiiDiiFlow,
            dataSources = dataSources,
            missingWarnings = missingWarnings,
            srSummary = srSummary,
            language = language,
            fallbackReason = "Firebase setup not enabled"
        ).copy(
            generatedByLabel = "Sample Placeholder (AI features require Firebase)"
        )
    }

    internal fun buildPlaceholderFiiDii(
        flow: FiiDiiFlowData?,
        weeklyFiiNet: Double?,
        weeklyDiiNet: Double?,
        niftyQuote: IndexQuote?
    ): FiiDiiAiInterpretation {
        val istStamp = formatIstTimestamp(System.currentTimeMillis())
        if (flow?.fiiNetCrore == null && flow?.diiNetCrore == null) {
            return FiiDiiAiInterpretation(
                fiiStance = "[Sample Placeholder] DATA NOT AVAILABLE — Official NSE FII cash flow not reachable on current session.",
                diiStance = "[Sample Placeholder] DATA NOT AVAILABLE — Official NSE DII cash flow not reachable on current session.",
                institutionalSentiment = "INSUFFICIENT INSTITUTIONAL DATA (Sample Placeholder)",
                indexImpactSummary = "AI features require Firebase. Tap 'Verify on NSE' for official figures.",
                generatedByLabel = "Sample Placeholder (AI features require Firebase)",
                generatedAtIst = istStamp
            )
        }
        return buildDeterministicFiiDiiFallback(
            flow = flow,
            weeklyFiiNet = weeklyFiiNet,
            weeklyDiiNet = weeklyDiiNet,
            niftyQuote = niftyQuote,
            istStamp = istStamp,
            label = "Sample Placeholder (AI features require Firebase)"
        )
    }

    companion object {
        private const val TAG = "GeminiMarketAi"

        /**
         * Verified default Firebase AI Logic Gemini model (zero billing, structured JSON + text).
         * Deprecated 1.5/2.0/2.5 models are strictly avoided.
         */
        const val PRIMARY_MODEL_NAME = "gemini-3.8-flash"
        const val SUPPORTED_FALLBACK_MODEL_NAME = "gemini-3.5-flash-lite"
    }
}

class PlaceholderMarketAiRepository : MarketAiRepository {
    private val helper = GeminiMarketAiService()

    override val isPlaceholderMode: Boolean = true

    override suspend fun analyzeNewsImpact(
        news: OfficialNewsItem,
        macroQuotes: List<MacroQuote>,
        niftyQuote: IndexQuote?,
        language: AppLanguage
    ): Result<NewsImpactAnalysis> = Result.success(helper.buildPlaceholderNewsAnalysis(news, language))

    override suspend fun generateDailyMarketReport(
        indices: List<IndexQuote>,
        macroQuotes: List<MacroQuote>,
        niftyBreadth: MarketBreadthSummary?,
        divergence: MarketStrengthAssessment,
        topSectors: List<SectorMetrics>,
        weakSectors: List<SectorMetrics>,
        topNews: List<OfficialNewsItem>,
        language: AppLanguage,
        reportType: DailyReportType,
        decisionSnapshot: MarketDecisionSnapshot?,
        fiiDiiFlow: FiiDiiFlowData?,
        niftyDerivatives: DerivativesChainSnapshot?,
        bankNiftyDerivatives: DerivativesChainSnapshot?
    ): Result<DailyMarketReport> = Result.success(
        helper.buildPlaceholderDailyReport(
            indices = indices,
            macroQuotes = macroQuotes,
            niftyBreadth = niftyBreadth,
            divergence = divergence,
            topSectors = topSectors,
            weakSectors = weakSectors,
            topNews = topNews,
            language = language,
            reportType = reportType,
            decisionSnapshot = decisionSnapshot,
            fiiDiiFlow = fiiDiiFlow
        )
    )

    override suspend fun interpretFiiDii(
        flow: FiiDiiFlowData?,
        weeklyFiiNet: Double?,
        weeklyDiiNet: Double?,
        niftyQuote: IndexQuote?,
        language: AppLanguage
    ): FiiDiiAiInterpretation = helper.buildPlaceholderFiiDii(flow, weeklyFiiNet, weeklyDiiNet, niftyQuote)

    override suspend fun explainStockSetup(analysis: StockDeepAnalysis, language: AppLanguage): String {
        val prefix = if (language == AppLanguage.HI) {
            "[सैंपल प्लेसहोल्डर — AI सुविधाओं के लिए Firebase आवश्यक है] "
        } else {
            "[Sample Placeholder — AI features require Firebase] "
        }
        return "$prefix${analysis.setupExplanation}"
    }
}
