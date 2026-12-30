package com.example.domain.model

enum class DataStatus(val labelEn: String, val labelHi: String) {
    LIVE("LIVE", "लाइव"),
    REST_SNAPSHOT("REST SNAPSHOT", "REST स्नैपशॉट"),
    STALE("STALE", "पुराना डेटा"),
    DELAYED("DELAYED", "विलंबित"),
    EOD("EOD", "ईओडी"),
    HISTORICAL("HISTORICAL", "ऐतिहासिक"),
    DEMO("DEMO", "डेमो"),
    UNAVAILABLE("UNAVAILABLE", "अनुपलब्ध")
}

enum class ApiConnectionStatus(val labelEn: String, val labelHi: String) {
    CONNECTED("CONNECTED", "जुड़ा हुआ"),
    PARTIAL("PARTIAL FEED", "आंशिक डेटा"),
    OFFLINE("OFFLINE / ERROR", "ऑफ़लाइन / त्रुटि"),
    SYNCING("SYNCING", "सिंक हो रहा है")
}

enum class MarketUniverse(
    val id: String,
    val titleEn: String,
    val titleHi: String,
    val indexSymbol: String?,
    val officialConstituentCount: Int
) {
    NIFTY_50("NIFTY_50", "Nifty 50", "निफ्टी 50", "^NSEI", 50),
    SENSEX_30("SENSEX_30", "Sensex 30", "सेंसेक्स 30", "^BSESN", 30),
    BANK_NIFTY("BANK_NIFTY", "Bank Nifty", "बैंक निफ्टी", "^NSEBANK", 12),
    FINNIFTY("FINNIFTY", "FinNifty", "फिननिफ्टी", "^CNXFIN", 20),
    NIFTY_NEXT_50("NIFTY_NEXT_50", "Nifty Next 50", "निफ्टी नेक्स्ट 50", "^NSMIDCP", 50),
    NIFTY_100("NIFTY_100", "Nifty 100", "निफ्टी 100", "^CNX100", 100),
    NIFTY_200("NIFTY_200", "Nifty 200", "निफ्टी 200", "^CNX200", 200),
    NIFTY_500("NIFTY_500", "Nifty 500", "निफ्टी 500", "^CRSLDX", 500),
    NIFTY_MIDCAP_100("NIFTY_MIDCAP_100", "Nifty Midcap 100", "निफ्टी मिडकैप 100", "^CNXMID", 100),
    NIFTY_SMALLCAP_100("NIFTY_SMALLCAP_100", "Nifty Smallcap 100", "निफ्टी स्मॉलकैप 100", "^CNXSMALLCAP", 100),
    NSE_ALL_ELIGIBLE("NSE_ALL_ELIGIBLE", "NSE All Listed Eligible", "एनएसई सभी सूचीबद्ध शेयर", null, 2000)
}

enum class NseSector(
    val id: String,
    val titleEn: String,
    val titleHi: String,
    val shortName: String
) {
    NIFTY_BANK("NIFTY_BANK", "Nifty Bank", "निफ्टी बैंक", "Bank"),
    NIFTY_IT("NIFTY_IT", "Nifty IT", "निफ्टी आईटी", "IT"),
    NIFTY_AUTO("NIFTY_AUTO", "Nifty Auto", "निफ्टी ऑटो", "Auto"),
    NIFTY_PHARMA("NIFTY_PHARMA", "Nifty Pharma", "निफ्टी फार्मा", "Pharma"),
    NIFTY_METAL("NIFTY_METAL", "Nifty Metal", "निफ्टी मेटल", "Metal"),
    NIFTY_FMCG("NIFTY_FMCG", "Nifty FMCG", "निफ्टी एफएमसीजी", "FMCG"),
    NIFTY_REALTY("NIFTY_REALTY", "Nifty Realty", "निफ्टी रियल्टी", "Realty"),
    NIFTY_ENERGY("NIFTY_ENERGY", "Nifty Energy", "निफ्टी एनर्जी", "Energy"),
    NIFTY_FIN_SERVICE("NIFTY_FIN_SERVICE", "Nifty Financial Services", "निफ्टी फाइनेंशियल", "FinServ"),
    NIFTY_MEDIA("NIFTY_MEDIA", "Nifty Media", "निफ्टी मीडिया", "Media"),
    NIFTY_PSU_BANK("NIFTY_PSU_BANK", "Nifty PSU Bank", "निफ्टी पीएसयू बैंक", "PSU Bank"),
    NIFTY_PRIVATE_BANK("NIFTY_PRIVATE_BANK", "Nifty Private Bank", "निफ्टी प्राइवेट बैंक", "Pvt Bank"),
    NIFTY_HEALTHCARE("NIFTY_HEALTHCARE", "Nifty Healthcare", "निफ्टी हेल्थकेयर", "Health"),
    NIFTY_INFRA("NIFTY_INFRA", "Nifty Infrastructure", "निफ्टी इन्फ्रास्ट्रक्चर", "Infra"),
    NIFTY_DEFENCE("NIFTY_DEFENCE", "Nifty Defence", "निफ्टी डिफेंस", "Defence")
}

enum class SectorTrend(val labelEn: String, val labelHi: String) {
    BULLISH("Bullish", "तेजी"),
    BEARISH("Bearish", "मंदी"),
    NEUTRAL("Neutral", "तटस्थ")
}

enum class MarketCondition(val labelEn: String, val labelHi: String) {
    BULLISH("BULLISH", "तेजी (बुलिश)"),
    BEARISH("BEARISH", "मंदी (बेयरिश)"),
    DIVERGENCE("DIVERGENCE ALERT", "विचलन चेतावनी"),
    NEUTRAL("NEUTRAL", "तटस्थ (न्यूट्रल)")
}

enum class SignalAction(val labelEn: String, val labelHi: String) {
    BUY("POTENTIAL BUY", "संभावित खरीदारी"),
    SELL("POTENTIAL SELL", "संभावित बिकवाली"),
    WAIT("WAIT", "प्रतीक्षा करें")
}

enum class StockFilterType(val labelEn: String, val labelHi: String) {
    ALL("All Tracked", "सभी शेयर"),
    TOP_20_GAINERS("Top 20 Gainers", "टॉप 20 बढ़त"),
    TOP_20_LOSERS("Top 20 Losers", "टॉप 20 गिरावट"),
    HIGHEST_VOLUME("Highest Volume", "अधिकतम वॉल्यूम"),
    STRONG_BULLISH("Strong Bullish", "मजबूत तेजी"),
    STRONG_BEARISH("Strong Bearish", "मजबूत मंदी"),
    CROSSING_VWAP("Crossing VWAP", "VWAP क्रॉसओवर"),
    EMA_BULLISH_CROSS("EMA 9/21 Bullish", "EMA 9/21 तेजी क्रॉस"),
    EMA_BEARISH_CROSS("EMA 9/21 Bearish", "EMA 9/21 मंदी क्रॉस")
}

data class IndexQuote(
    val symbol: String,
    val nameEn: String,
    val nameHi: String,
    val price: Double?,
    val change: Double?,
    val changePercent: Double?,
    val previousClose: Double?,
    val dayHigh: Double?,
    val dayLow: Double?,
    val dataStatus: DataStatus,
    val source: String,
    val lastUpdatedEpochMs: Long
)

data class MacroQuote(
    val id: String,
    val symbol: String,
    val labelEn: String,
    val labelHi: String,
    val unit: String,
    val price: Double?,
    val changePercent: Double?,
    val dataStatus: DataStatus,
    val source: String,
    val lastUpdatedEpochMs: Long
)

data class StockTechnicals(
    val vwap: Double?,
    val ema9: Double?,
    val ema21: Double?,
    val rsi14: Double?,
    val macdLine: Double?,
    val macdSignal: Double?,
    val macdHistogram: Double?,
    val relativeVolume: Double?,
    val isCrossingVwap: Boolean = false,
    val isEma921BullishCross: Boolean = false,
    val isEma921BearishCross: Boolean = false,
    val ema20: Double? = null,
    val ema50: Double? = null,
    val ema200: Double? = null,
    val isMacdBullishCross: Boolean = false,
    val isMacdBearishCross: Boolean = false
) {
    val isComplete: Boolean
        get() = vwap != null && ema9 != null && ema21 != null && rsi14 != null && macdLine != null
}

data class StockQuote(
    val symbol: String,
    val shortSymbol: String,
    val name: String,
    val primarySector: NseSector,
    val sectors: Set<NseSector>,
    val price: Double,
    val previousClose: Double,
    val change: Double,
    val changePercent: Double,
    val volume: Long,
    val dayHigh: Double,
    val dayLow: Double,
    val technicals: StockTechnicals,
    val dataStatus: DataStatus,
    val source: String,
    val lastUpdatedEpochMs: Long,
    val openPrice: Double = 0.0,
    val fiftyTwoWeekHigh: Double? = null,
    val fiftyTwoWeekLow: Double? = null,
    val marketCap: Double? = null,
    val currencySymbol: String = "₹"
)

data class MarketBreadthSummary(
    val universe: MarketUniverse,
    val trackedCount: Int,
    val officialCount: Int,
    val advancing: Int,
    val declining: Int,
    val unchanged: Int,
    val adRatio: Double,
    val advancingPct: Double,
    val decliningPct: Double,
    val indexChangePercent: Double?,
    val overallStrengthEn: String,
    val overallStrengthHi: String,
    val dataStatus: DataStatus,
    val source: String,
    val lastUpdatedEpochMs: Long,
    val coverageNote: String,
    val missingCount: Int = (officialCount - trackedCount).coerceAtLeast(0),
    val coveragePct: Double = if (officialCount > 0) ((trackedCount * 100.0) / officialCount).coerceIn(0.0, 100.0) else 0.0,
    val isCompleteCoverage: Boolean = officialCount > 0 && trackedCount >= officialCount
)

data class MarketStrengthAssessment(
    val condition: MarketCondition,
    val headlineEn: String,
    val headlineHi: String,
    val explanationEn: String,
    val explanationHi: String,
    val niftyChangePct: Double?,
    val advancingPct: Double,
    val decliningPct: Double,
    val trackedStocksCount: Int
)

data class SectorMetrics(
    val sector: NseSector,
    val totalConstituents: Int,
    val upCount: Int,
    val downCount: Int,
    val unchangedCount: Int,
    val pctChange: Double,
    val totalVolume: Long,
    val strongestStock: StockQuote?,
    val weakestStock: StockQuote?,
    val trend: SectorTrend,
    val proxyMoneyFlowScore: Double,
    val strengthDeltaFromPrev: Double = 0.0,
    /** False when constituent coverage is too low. pctChange is then not meaningful, so the UI shows N/A. */
    val hasSufficientData: Boolean = true
)

data class SectorRotationSummary(
    val strongestFive: List<SectorMetrics>,
    val weakestFive: List<SectorMetrics>,
    val gainingStrength: List<SectorMetrics>,
    val losingStrength: List<SectorMetrics>,
    val leadershipChangeNoteEn: String,
    val leadershipChangeNoteHi: String,
    val proxyDisclaimerEn: String = "Proxy based on constituent price × volume action (not verified institutional flow).",
    val proxyDisclaimerHi: String = "कीमत और वॉल्यूम आधारित प्रॉक्सी संकेत (सत्यापित संस्थागत प्रवाह नहीं)।"
)

data class IntradaySignal(
    val symbol: String,
    val shortSymbol: String,
    val stockName: String,
    val sectorName: String,
    val action: SignalAction,
    val currentPrice: Double,
    val entryZoneLow: Double?,
    val entryZoneHigh: Double?,
    val stopLoss: Double?,
    val target1: Double?,
    val target2: Double?,
    val riskRewardRatio: String,
    val supportingIndicators: List<String>,
    val confidenceScore: Int,
    val explanationEn: String,
    val explanationHi: String,
    val timestampEpochMs: Long,
    val dataStatus: DataStatus
)

data class FiiDiiFlowData(
    val dateStr: String,
    val fiiBuyCrore: Double?,
    val fiiSellCrore: Double?,
    val fiiNetCrore: Double?,
    val diiBuyCrore: Double?,
    val diiSellCrore: Double?,
    val diiNetCrore: Double?,
    val dataStatus: DataStatus,
    val source: String,
    val statusNote: String,
    val lastUpdatedEpochMs: Long = 0L
)

data class HistoricalBreadthPoint(
    val label: String,
    val timestampEpochMs: Long,
    val advancing: Int,
    val declining: Int,
    val unchanged: Int,
    val adRatio: Double,
    val indexChangePct: Double?
)
