package com.example.data.ai

import android.util.Log
import com.example.domain.model.AppLanguage
import com.example.domain.model.DailyMarketReport
import com.example.domain.model.IndexQuote
import com.example.domain.model.MacroQuote
import com.example.domain.model.MarketBreadthSummary
import com.example.domain.model.MarketStrengthAssessment
import com.example.domain.model.NewsImpactAnalysis
import com.example.domain.model.NewsSentiment
import com.example.domain.model.OfficialNewsItem
import com.example.domain.model.SectorMetrics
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

/**
 * Gemini 3.8 Flash service via Firebase AI Logic (zero API key required; secured via App Check).
 * Uses strict responseSchema JSON output for reliable trading dashboard rendering.
 */
class GeminiMarketAiService {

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
            "executiveSummary" to Schema.string(description = "3-5 sentence synthesis of Nifty breadth, India-US policy cues, DXY/USDINR/Crude, and sector leadership"),
            "indiaUsPolicyHighlights" to Schema.array(
                items = Schema.string(),
                description = "3-5 key India & US government / central bank takeaways from provided headlines"
            ),
            "keyAffectedSectors" to Schema.array(
                items = Schema.string(),
                description = "3-6 key NSE sectors in focus today"
            ),
            "keyWatchStocks" to Schema.array(
                items = Schema.string(),
                description = "4-8 NSE stock symbols to monitor"
            ),
            "intradayPlaybook" to Schema.string(description = "Actionable intraday trading playbook incorporating breadth/divergence condition"),
            "swingPlaybook" to Schema.string(description = "Actionable 1-3 week swing trading outlook"),
            "riskWarnings" to Schema.array(
                items = Schema.string(),
                description = "2-4 risk factors (tariffs, divergence, crude oil, FOMC/RBI event risk)"
            )
        )
    )

    private val newsImpactModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.8-flash",
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = newsImpactSchema
                temperature = 0.25f
            }
        )
    }

    private val dailyReportModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.8-flash",
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = dailyReportSchema
                temperature = 0.3f
            }
        )
    }

    suspend fun analyzeNewsImpact(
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
                val priceStr = q.price?.let { String.format("%.2f", it) } ?: "Unavailable"
                val pctStr = q.changePercent?.let { String.format("%+.2f%%", it) } ?: "N/A"
                "${q.labelEn}: $priceStr ($pctStr)"
            }
            val niftyStr = niftyQuote?.price?.let {
                "Nifty 50: ${String.format("%.2f", it)} (${String.format("%+.2f%%", niftyQuote.changePercent ?: 0.0)})"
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

            val response = withTimeout(60_000L) {
                newsImpactModel.generateContent(prompt)
            }
            val rawJson = response.text
                ?: return Result.failure(IllegalStateException("Gemini returned an empty response."))

            val json = JSONObject(rawJson)
            val sentiment = NewsSentiment.entries.firstOrNull {
                it.name == json.optString("sentiment", "NEUTRAL").uppercase()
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
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "News impact analysis timed out", e)
            Result.failure(Exception("AI analysis timed out after 60 seconds. Please retry."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "News impact analysis failed", e)
            Result.failure(e)
        }
    }

    suspend fun generateDailyMarketReport(
        indices: List<IndexQuote>,
        macroQuotes: List<MacroQuote>,
        niftyBreadth: MarketBreadthSummary?,
        divergence: MarketStrengthAssessment,
        topSectors: List<SectorMetrics>,
        weakSectors: List<SectorMetrics>,
        topNews: List<OfficialNewsItem>,
        language: AppLanguage
    ): Result<DailyMarketReport> {
        return try {
            val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
            val langInstruction = if (language == AppLanguage.HI) {
                "Write ALL narrative fields (title, executiveSummary, indiaUsPolicyHighlights, intradayPlaybook, swingPlaybook, riskWarnings) in clear professional Hindi (Devanagari). Keep stock symbols in English."
            } else {
                "Write in sharp institutional English for active Indian intraday and swing traders."
            }

            val indicesText = indices.joinToString(" | ") { idx ->
                val p = idx.price?.let { String.format("%.2f", it) } ?: "N/A"
                val c = idx.changePercent?.let { String.format("%+.2f%%", it) } ?: "N/A"
                "${idx.nameEn}: $p ($c) [${idx.dataStatus.labelEn}]"
            }
            val macroText = macroQuotes.joinToString(" | ") { m ->
                val p = m.price?.let { String.format("%.2f", it) } ?: "N/A"
                val c = m.changePercent?.let { String.format("%+.2f%%", it) } ?: "N/A"
                "${m.labelEn}: $p ($c)"
            }
            val breadthText = niftyBreadth?.let {
                "Nifty 50 Breadth: ${it.advancing} UP / ${it.declining} DOWN / ${it.unchanged} UNCH (A/D ${String.format("%.2f", it.adRatio)}). Condition: ${divergence.condition.labelEn} — ${divergence.explanationEn}"
            } ?: "Breadth data currently syncing."

            val strongSecText = topSectors.joinToString(", ") {
                "${it.sector.titleEn} (${String.format("%+.2f%%", it.pctChange)})"
            }
            val weakSecText = weakSectors.joinToString(", ") {
                "${it.sector.titleEn} (${String.format("%+.2f%%", it.pctChange)})"
            }
            val headlinesText = topNews.take(10).joinToString("\n") { n ->
                "- [${n.country.labelEn} | ${n.dimension.titleEn} | ${n.sourceName}] ${n.title}"
            }

            val prompt = """
                Generate a Daily India-US Market Intelligence Report for Indian stock market traders for $today.
                $langInstruction
                STRICT RULES: Never fabricate live prices not present in context. Never promise profits.

                Indices: $indicesText
                Macro (DXY/USDINR/Crude/VIX/S&P500): $macroText
                Market Breadth & Divergence: $breadthText
                Strongest Sectors: $strongSecText
                Weakest Sectors: $weakSecText
                Latest Official & Financial Headlines:
                $headlinesText
            """.trimIndent()

            val response = withTimeout(60_000L) {
                dailyReportModel.generateContent(prompt)
            }
            val rawJson = response.text
                ?: return Result.failure(IllegalStateException("Gemini returned an empty daily report."))

            val json = JSONObject(rawJson)
            val sentiment = NewsSentiment.entries.firstOrNull {
                it.name == json.optString("overallSentiment", "NEUTRAL").uppercase()
            } ?: NewsSentiment.NEUTRAL

            fun readArray(key: String): List<String> {
                val arr = json.optJSONArray(key) ?: return emptyList()
                return (0 until arr.length()).map { arr.getString(it) }
            }

            Result.success(
                DailyMarketReport(
                    reportDate = today,
                    title = json.optString("title", "Daily India-US Market Briefing"),
                    overallSentiment = sentiment,
                    confidenceScore = json.optInt("confidenceScore", 75).coerceIn(0, 100),
                    executiveSummary = json.optString("executiveSummary", ""),
                    indiaUsPolicyHighlights = readArray("indiaUsPolicyHighlights"),
                    keyAffectedSectors = readArray("keyAffectedSectors"),
                    keyWatchStocks = readArray("keyWatchStocks"),
                    intradayPlaybook = json.optString("intradayPlaybook", ""),
                    swingPlaybook = json.optString("swingPlaybook", ""),
                    riskWarnings = readArray("riskWarnings"),
                    language = language
                )
            )
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Daily report generation timed out", e)
            Result.failure(Exception("Daily AI report timed out after 60 seconds. Please retry."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Daily report generation failed", e)
            Result.failure(e)
        }
    }

    companion object {
        private const val TAG = "GeminiMarketAi"
    }
}
