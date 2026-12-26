package com.example.data.remote

import android.util.Log
import android.util.Xml
import com.example.domain.model.DataStatus
import com.example.domain.model.NewsCountry
import com.example.domain.model.NewsSentiment
import com.example.domain.model.OfficialNewsItem
import com.example.domain.model.TrackingDimension
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.xmlpull.v1.XmlPullParser
import java.io.StringReader
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit

data class NewsFeedResult(
    val items: List<OfficialNewsItem>,
    val activeSourceCount: Int,
    val totalSourceCount: Int,
    val errorSummary: String?
)

/**
 * Fetches live verified official RSS/Atom feeds from India & US Government institutions,
 * central banks, market regulators, and financial wires — zero API key required.
 */
class OfficialNewsRssService(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()
) {
    internal data class FeedSpec(
        val name: String,
        val url: String,
        val country: NewsCountry,
        val isOfficialVerified: Boolean,
        val defaultDimension: TrackingDimension? = null
    )

    private val feedSpecs = listOf(
        // Verified Official Government & Central Bank Feeds
        FeedSpec(
            name = "PIB India (Official Govt)",
            url = "https://pib.gov.in/RssMain.aspx?ModId=6&Lang=1&Regid=3",
            country = NewsCountry.INDIA,
            isOfficialVerified = true,
            defaultDimension = TrackingDimension.INDIAN_GOVT_POLICY
        ),
        FeedSpec(
            name = "Reserve Bank of India (Official)",
            url = "https://www.rbi.org.in/pressreleases_rss.xml",
            country = NewsCountry.INDIA,
            isOfficialVerified = true,
            defaultDimension = TrackingDimension.RBI_POLICY
        ),
        FeedSpec(
            name = "SEBI India (Official Regulator)",
            url = "https://www.sebi.gov.in/sebirss.xml",
            country = NewsCountry.INDIA,
            isOfficialVerified = true,
            defaultDimension = TrackingDimension.SEBI_REGULATIONS
        ),
        FeedSpec(
            name = "US Federal Reserve (Official)",
            url = "https://www.federalreserve.gov/feeds/press_all.xml",
            country = NewsCountry.USA,
            isOfficialVerified = true,
            defaultDimension = TrackingDimension.US_FED_FOMC
        ),
        FeedSpec(
            name = "The White House (Official US)",
            url = "https://www.whitehouse.gov/feed/",
            country = NewsCountry.USA,
            isOfficialVerified = true,
            defaultDimension = TrackingDimension.US_GOVT_POLICY
        ),
        // Verified Financial & Geopolitical Market Feeds
        FeedSpec(
            name = "Economic Times Markets",
            url = "https://economictimes.indiatimes.com/markets/rssfeeds/1977021501.cms",
            country = NewsCountry.INDIA,
            isOfficialVerified = false
        ),
        FeedSpec(
            name = "India-US Trade & Tariffs Desk",
            url = "https://news.google.com/rss/search?q=India+US+trade+tariffs+OR+RBI+OR+FOMC+OR+semiconductor+OR+defence+order&hl=en-IN&gl=IN&ceid=IN:en",
            country = NewsCountry.GLOBAL,
            isOfficialVerified = false
        ),
        FeedSpec(
            name = "Global Macro, Crude & Geopolitics",
            url = "https://news.google.com/rss/search?q=OPEC+crude+oil+OR+Middle+East+oil+OR+China+stimulus+OR+Russia+Ukraine+India+market&hl=en-IN&gl=IN&ceid=IN:en",
            country = NewsCountry.GLOBAL,
            isOfficialVerified = false
        )
    )

    private data class SingleFeedOutcome(
        val items: List<OfficialNewsItem>,
        val error: String? = null
    )

    suspend fun fetchAllOfficialNews(): NewsFeedResult = withContext(Dispatchers.IO) {
        val perFeed = coroutineScope {
            feedSpecs.map { spec ->
                async { fetchSingleFeed(spec) }
            }.awaitAll()
        }
        val activeSources = perFeed.count { it.items.isNotEmpty() }
        val errors = perFeed.mapNotNull { it.error }
        val merged = perFeed.flatMap { it.items }
            .distinctBy { it.title.lowercase().take(70) }
            .sortedByDescending { it.publishedEpochMs }

        val err = when {
            merged.isEmpty() && errors.isNotEmpty() ->
                "Official RSS feeds unavailable: ${errors.take(4).joinToString("; ")}"
            merged.isEmpty() ->
                "Could not reach live official RSS feeds. Check network connectivity and refresh."
            errors.isNotEmpty() ->
                "${errors.size}/${feedSpecs.size} feeds reported errors: ${errors.take(3).joinToString("; ")}"
            else -> null
        }

        NewsFeedResult(
            items = merged,
            activeSourceCount = activeSources,
            totalSourceCount = feedSpecs.size,
            errorSummary = err
        )
    }

    private fun fetchSingleFeed(spec: FeedSpec): SingleFeedOutcome {
        return try {
            val req = Request.Builder()
                .url(spec.url)
                .header("User-Agent", "IndiaUSWatch/2.0 (Android Market Intelligence)")
                .header("Accept", "application/rss+xml, application/xml, text/xml")
                .build()

            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return SingleFeedOutcome(emptyList(), "${spec.name}: HTTP ${resp.code}")
                }
                val xml = resp.body?.string()
                    ?: return SingleFeedOutcome(emptyList(), "${spec.name}: empty body")
                val parsed = parseRssOrAtom(xml, spec)
                SingleFeedOutcome(
                    items = parsed,
                    error = if (parsed.isEmpty()) "${spec.name}: 0 valid items" else null
                )
            }
        } catch (e: Exception) {
            safeLogW("RSS feed failed for ${spec.name}: ${e.message}")
            SingleFeedOutcome(emptyList(), "${spec.name}: ${e.javaClass.simpleName}")
        }
    }

    private fun safeLogW(msg: String) {
        try {
            Log.w(TAG, msg)
        } catch (_: Throwable) {
            // Pure JVM unit test safety
        }
    }

    internal fun parseRssOrAtom(xml: String, spec: FeedSpec): List<OfficialNewsItem> {
        val items = mutableListOf<OfficialNewsItem>()
        try {
            val parser = Xml.newPullParser()
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
            parser.setInput(StringReader(xml))

            var eventType = parser.eventType
            var inItem = false
            var title = ""
            var link = ""
            var description = ""
            var pubDate = ""

            while (eventType != XmlPullParser.END_DOCUMENT && items.size < 14) {
                when (eventType) {
                    XmlPullParser.START_TAG -> {
                        val tag = parser.name.lowercase()
                        if (tag == "item" || tag == "entry") {
                            inItem = true
                            title = ""
                            link = ""
                            description = ""
                            pubDate = ""
                        } else if (inItem) {
                            when (tag) {
                                "title" -> title = readSafeText(parser)
                                "link" -> {
                                    val href = parser.getAttributeValue(null, "href")
                                    link = if (!href.isNullOrBlank()) href else readSafeText(parser)
                                }
                                "description", "summary", "content" -> {
                                    if (description.isBlank()) description = stripHtml(readSafeText(parser))
                                }
                                "pubdate", "published", "updated", "dc:date" -> {
                                    if (pubDate.isBlank()) pubDate = readSafeText(parser)
                                }
                            }
                        }
                    }
                    XmlPullParser.END_TAG -> {
                        val tag = parser.name.lowercase()
                        if ((tag == "item" || tag == "entry") && inItem) {
                            inItem = false
                            val cleanTitle = stripHtml(title).trim()
                            val cleanLink = link.trim()
                            if (cleanTitle.isNotBlank() && cleanLink.startsWith("http")) {
                                val rawNowMs = System.currentTimeMillis()
                                val epochMs = parseDateEpoch(pubDate)
                                val eventDate = formatDateOnly(epochMs)
                                val displayTime = formatDisplayTime(epochMs)
                                val combined = "$cleanTitle $description"
                                val dimension = if (spec.defaultDimension != null &&
                                    TrackingDimension.classifyHeadline(combined, spec.country) == TrackingDimension.INDIAN_GOVT_POLICY &&
                                    spec.isOfficialVerified
                                ) {
                                    spec.defaultDimension
                                } else {
                                    TrackingDimension.classifyHeadline(combined, spec.country)
                                }
                                val quickSentiment = inferQuickSentiment(combined)
                                val country = inferCountry(combined, spec.country)
                                val itemStatus = com.example.domain.engine.IntradaySuiteEngine.classifyNewsStatus(
                                    rawStatus = DataStatus.LIVE,
                                    publishedEpochMs = epochMs,
                                    nowEpochMs = rawNowMs
                                )
                                items.add(
                                    OfficialNewsItem(
                                        id = "${spec.name.hashCode()}_${cleanTitle.hashCode()}",
                                        title = cleanTitle,
                                        summary = description.take(280).ifBlank { cleanTitle },
                                        sourceName = spec.name,
                                        sourceUrl = cleanLink,
                                        isOfficialVerified = spec.isOfficialVerified,
                                        country = country,
                                        dimension = dimension,
                                        publishedTimeDisplay = displayTime,
                                        publishedEpochMs = epochMs,
                                        eventDate = eventDate,
                                        dataStatus = itemStatus,
                                        quickSentiment = quickSentiment
                                    )
                                )
                            }
                        }
                    }
                }
                eventType = parser.next()
            }
        } catch (e: Exception) {
            Log.w(TAG, "XML parse warning for ${spec.name}: ${e.message}")
        }
        return items
    }

    private fun readSafeText(parser: XmlPullParser): String {
        return try {
            if (parser.next() == XmlPullParser.TEXT) parser.text.orEmpty() else ""
        } catch (_: Exception) {
            ""
        }
    }

    private fun stripHtml(raw: String): String {
        return raw.replace(Regex("<[^>]*>"), " ")
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&nbsp;", " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    internal fun parseDateEpoch(raw: String): Long {
        if (raw.isBlank()) return 0L
        val formats = listOf(
            "EEE, dd MMM yyyy HH:mm:ss Z",
            "EEE, dd MMM yyyy HH:mm:ss zzz",
            "yyyy-MM-dd'T'HH:mm:ss'Z'",
            "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
            "yyyy-MM-dd'T'HH:mm:ssXXX",
            "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
            "dd MMM yyyy HH:mm:ss Z",
            "yyyy-MM-dd HH:mm:ss"
        )
        for (fmt in formats) {
            try {
                val sdf = SimpleDateFormat(fmt, Locale.US)
                sdf.timeZone = TimeZone.getTimeZone("UTC")
                val parsed = sdf.parse(raw.trim())
                if (parsed != null && parsed.time > 0L) return parsed.time
            } catch (_: Exception) {
            }
        }
        return 0L
    }

    internal fun formatDateOnly(epochMs: Long): String {
        if (epochMs <= 0L) return ""
        val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        return sdf.format(Date(epochMs))
    }

    internal fun formatDisplayTime(epochMs: Long): String {
        if (epochMs <= 0L) return "Date unavailable"
        val sdf = SimpleDateFormat("dd MMM, hh:mm a", Locale.US)
        return sdf.format(Date(epochMs))
    }

    private fun inferCountry(text: String, fallback: NewsCountry): NewsCountry {
        val lower = text.lowercase()
        val hasIndia = lower.contains("india") || lower.contains("rbi") || lower.contains("sebi") ||
            lower.contains("nifty") || lower.contains("mumbai") || lower.contains("delhi") || lower.contains("rupee")
        val hasUs = lower.contains("u.s.") || lower.contains("us ") || lower.contains("fed ") ||
            lower.contains("fomc") || lower.contains("white house") || lower.contains("washington") || lower.contains("tariff")
        return when {
            hasIndia && hasUs -> NewsCountry.GLOBAL
            hasIndia -> NewsCountry.INDIA
            hasUs -> NewsCountry.USA
            else -> fallback
        }
    }

    private fun inferQuickSentiment(text: String): NewsSentiment {
        val lower = text.lowercase()
        val posWords = listOf("boost", "growth", "approval", "order win", "rate cut", "surge", "agreement", "stimulus", "inflow", "expansion", "strong", "record", "deal")
        val negWords = listOf("tariff", "sanction", "war", "strike", "hike", "slump", "outflow", "inflation rises", "ban", "restriction", "conflict", "deficit", "crackdown")
        val pos = posWords.count { lower.contains(it) }
        val neg = negWords.count { lower.contains(it) }
        return when {
            pos > neg && pos > 0 -> NewsSentiment.POSITIVE
            neg > pos && neg > 0 -> NewsSentiment.NEGATIVE
            pos > 0 && neg > 0 -> NewsSentiment.UNCERTAIN
            else -> NewsSentiment.NEUTRAL
        }
    }

    companion object {
        private const val TAG = "OfficialNewsRss"
    }
}
