package com.example.domain.model

enum class AppLanguage(val code: String, val label: String) {
    EN("EN", "English"),
    HI("HI", "हिन्दी")
}

enum class NewsCountry(val labelEn: String, val labelHi: String) {
    ALL("All", "सभी"),
    INDIA("India", "भारत"),
    USA("USA", "अमेरिका"),
    GLOBAL("Global", "वैश्विक")
}

enum class NewsSentiment(val labelEn: String, val labelHi: String) {
    POSITIVE("Positive", "सकारात्मक"),
    NEGATIVE("Negative", "नकारात्मक"),
    NEUTRAL("Neutral", "तटस्थ"),
    UNCERTAIN("Uncertain", "अनिश्चित")
}

enum class TrackingDimension(
    val number: Int,
    val id: String,
    val titleEn: String,
    val titleHi: String,
    val defaultCountry: NewsCountry,
    val keywords: List<String>,
    val impactedSectors: List<NseSector>
) {
    INDIAN_GOVT_POLICY(
        1, "INDIAN_GOVT_POLICY", "Indian Government Policies", "भारतीय सरकारी नीतियां",
        NewsCountry.INDIA,
        listOf("cabinet", "modi", "parliament", "budget", "finance ministry", "pib", "pli", "gst", "policy", "centre", "india government"),
        listOf(NseSector.NIFTY_INFRA, NseSector.NIFTY_PSU_BANK, NseSector.NIFTY_ENERGY)
    ),
    US_GOVT_POLICY(
        2, "US_GOVT_POLICY", "US Government Policies", "अमेरिकी सरकारी नीतियां",
        NewsCountry.USA,
        listOf("white house", "congress", "senate", "trump", "biden", "us treasury", "executive order", "washington", "u.s. government"),
        listOf(NseSector.NIFTY_IT, NseSector.NIFTY_PHARMA)
    ),
    INDIA_US_TRADE(
        3, "INDIA_US_TRADE", "India-US Trade Agreements", "भारत-अमेरिका व्यापार समझौते",
        NewsCountry.GLOBAL,
        listOf("india-us", "india us", "bilateral trade", "trade deal", "ustr", "commerce ministry", "export deal", "icET"),
        listOf(NseSector.NIFTY_IT, NseSector.NIFTY_PHARMA, NseSector.NIFTY_DEFENCE, NseSector.NIFTY_AUTO)
    ),
    US_TARIFFS(
        4, "US_TARIFFS", "US Tariffs & Trade Restrictions", "अमेरिकी टैरिफ और व्यापार प्रतिबंध",
        NewsCountry.USA,
        listOf("tariff", "tariffs", "import duty", "trade war", "sanction", "export control", "customs duty", "reciprocal tariff"),
        listOf(NseSector.NIFTY_METAL, NseSector.NIFTY_PHARMA, NseSector.NIFTY_AUTO, NseSector.NIFTY_IT)
    ),
    RBI_POLICY(
        5, "RBI_POLICY", "RBI Monetary Policy", "आरबीआई मौद्रिक नीति",
        NewsCountry.INDIA,
        listOf("rbi", "reserve bank of india", "repo rate", "mpc", "monetary policy", "crr", "liquidity", "governor"),
        listOf(NseSector.NIFTY_BANK, NseSector.NIFTY_FIN_SERVICE, NseSector.NIFTY_REALTY, NseSector.NIFTY_PSU_BANK)
    ),
    US_FED_FOMC(
        6, "US_FED_FOMC", "US Federal Reserve / FOMC", "यूएस फेडरल रिजर्व / FOMC",
        NewsCountry.USA,
        listOf("federal reserve", "fomc", "powell", "fed rate", "rate cut", "rate hike", "fed chair", "treasury yield"),
        listOf(NseSector.NIFTY_IT, NseSector.NIFTY_BANK, NseSector.NIFTY_METAL)
    ),
    US_DOLLAR_INDEX(
        7, "US_DOLLAR_INDEX", "US Dollar Index (DXY)", "यूएस डॉलर इंडेक्स (DXY)",
        NewsCountry.USA,
        listOf("dxy", "dollar index", "greenback", "us dollar", "dollar strengthens", "dollar weakens"),
        listOf(NseSector.NIFTY_IT, NseSector.NIFTY_METAL, NseSector.NIFTY_PHARMA)
    ),
    USD_INR_FX(
        8, "USD_INR_FX", "USD/INR Exchange Rate", "USD/INR विनिमय दर",
        NewsCountry.INDIA,
        listOf("rupee", "usd/inr", "usdinr", "forex", "fx reserves", "currency", "inr"),
        listOf(NseSector.NIFTY_IT, NseSector.NIFTY_PHARMA, NseSector.NIFTY_ENERGY)
    ),
    CRUDE_OPEC(
        9, "CRUDE_OPEC", "Crude Oil & OPEC", "कच्चा तेल और ओपेक",
        NewsCountry.GLOBAL,
        listOf("crude", "brent", "opec", "oil price", "petroleum", "wti", "barrel", "refinery"),
        listOf(NseSector.NIFTY_ENERGY, NseSector.NIFTY_AUTO, NseSector.NIFTY_FMCG)
    ),
    CHINA_POLICY(
        10, "CHINA_POLICY", "China Government Policies", "चीन सरकारी नीतियां",
        NewsCountry.GLOBAL,
        listOf("china", "beijing", "pboc", "yuan", "chinese stimulus", "shanghai", "china steel"),
        listOf(NseSector.NIFTY_METAL, NseSector.NIFTY_PHARMA, NseSector.NIFTY_AUTO)
    ),
    RUSSIA_UKRAINE(
        11, "RUSSIA_UKRAINE", "Russia-Ukraine War", "रूस-यूक्रेन युद्ध",
        NewsCountry.GLOBAL,
        listOf("russia", "ukraine", "kremlin", "kyiv", "moscow", "russian oil", "nato"),
        listOf(NseSector.NIFTY_ENERGY, NseSector.NIFTY_DEFENCE, NseSector.NIFTY_METAL)
    ),
    MIDDLE_EAST(
        12, "MIDDLE_EAST", "Middle East Geopolitics", "मध्य पूर्व भू-राजनीति",
        NewsCountry.GLOBAL,
        listOf("middle east", "israel", "iran", "gaza", "red sea", "strait of hormuz", "saudi", "west asia"),
        listOf(NseSector.NIFTY_ENERGY, NseSector.NIFTY_DEFENCE, NseSector.NIFTY_INFRA)
    ),
    INDIAN_DEFENCE(
        13, "INDIAN_DEFENCE", "Indian Defence Orders", "भारतीय रक्षा ऑर्डर",
        NewsCountry.INDIA,
        listOf("defence", "defense", "drdo", "hal", "bel", "mazagon", "dac", "ministry of defence", "missile", "tejas", "navy"),
        listOf(NseSector.NIFTY_DEFENCE, NseSector.NIFTY_INFRA)
    ),
    US_DEFENCE(
        14, "US_DEFENCE", "US Defence Spending", "अमेरिकी रक्षा बजट",
        NewsCountry.USA,
        listOf("pentagon", "ndaa", "us defense", "us defence", "lockheed", "raytheon", "military aid", "ge aerospace"),
        listOf(NseSector.NIFTY_DEFENCE, NseSector.NIFTY_IT)
    ),
    SEMICONDUCTORS(
        15, "SEMICONDUCTORS", "Semiconductor Policies", "सेमीकंडक्टर नीतियां",
        NewsCountry.GLOBAL,
        listOf("semiconductor", "chip", "chips act", "fab", "nvidia", "tsmc", "micron", "ai chip", "electronics manufacturing"),
        listOf(NseSector.NIFTY_IT, NseSector.NIFTY_AUTO, NseSector.NIFTY_DEFENCE)
    ),
    INDIAN_INFRA(
        16, "INDIAN_INFRA", "Indian Infrastructure Spending", "भारतीय बुनियादी ढांचा व्यय",
        NewsCountry.INDIA,
        listOf("infrastructure", "capex", "highway", "railway", "nhai", "metro", "power grid", "smart city", "port", "gati shakti"),
        listOf(NseSector.NIFTY_INFRA, NseSector.NIFTY_METAL, NseSector.NIFTY_ENERGY)
    ),
    FII_DII_FLOWS(
        17, "FII_DII_FLOWS", "FII/DII Investment Flows", "FII/DII निवेश प्रवाह",
        NewsCountry.INDIA,
        listOf("fii", "fpi", "dii", "foreign institutional", "domestic institutional", "inflow", "outflow", "mutual fund"),
        listOf(NseSector.NIFTY_BANK, NseSector.NIFTY_PRIVATE_BANK, NseSector.NIFTY_FIN_SERVICE)
    ),
    INFLATION_GDP(
        18, "INFLATION_GDP", "Inflation & GDP Data", "मुद्रास्फीति और जीडीपी डेटा",
        NewsCountry.GLOBAL,
        listOf("cpi", "inflation", "gdp", "pmi", "iip", "unemployment", "payroll", "pce", "retail sales", "growth rate"),
        listOf(NseSector.NIFTY_BANK, NseSector.NIFTY_FMCG, NseSector.NIFTY_AUTO, NseSector.NIFTY_REALTY)
    ),
    SEBI_REGULATIONS(
        19, "SEBI_REGULATIONS", "SEBI Regulations", "सेबी नियम और परिपत्र",
        NewsCountry.INDIA,
        listOf("sebi", "securities and exchange board", "f&o", "derivatives", "margin", "ipo norms", "circular", "stock exchange"),
        listOf(NseSector.NIFTY_FIN_SERVICE, NseSector.NIFTY_BANK)
    ),
    CORPORATE_PSU(
        20, "CORPORATE_PSU", "Corporate & PSU Announcements", "कॉर्पोरेट और पीएसयू घोषणाएं",
        NewsCountry.INDIA,
        listOf("psu", "dividend", "earnings", "quarterly", "order win", "disinvestment", "merger", "acquisition", "guidance", "results"),
        listOf(NseSector.NIFTY_PSU_BANK, NseSector.NIFTY_ENERGY, NseSector.NIFTY_INFRA)
    );

    companion object {
        fun classifyHeadline(text: String, sourceCountry: NewsCountry): TrackingDimension {
            val lower = text.lowercase()
            var bestMatch: TrackingDimension? = null
            var bestScore = 0
            for (dim in entries) {
                val score = dim.keywords.count { kw -> lower.contains(kw) }
                if (score > bestScore) {
                    bestScore = score
                    bestMatch = dim
                }
            }
            if (bestMatch != null) return bestMatch
            return when (sourceCountry) {
                NewsCountry.INDIA -> INDIAN_GOVT_POLICY
                NewsCountry.USA -> US_GOVT_POLICY
                else -> INDIA_US_TRADE
            }
        }
    }
}

data class OfficialNewsItem(
    val id: String,
    val title: String,
    val summary: String,
    val sourceName: String,
    val sourceUrl: String,
    val isOfficialVerified: Boolean,
    val country: NewsCountry,
    val dimension: TrackingDimension,
    val publishedTimeDisplay: String,
    val publishedEpochMs: Long,
    val eventDate: String,
    val dataStatus: DataStatus = DataStatus.LIVE,
    val quickSentiment: NewsSentiment = NewsSentiment.NEUTRAL
)

data class NewsImpactAnalysis(
    val newsId: String,
    val headline: String,
    val sourceName: String,
    val sourceUrl: String,
    val dimension: String,
    val sentiment: NewsSentiment,
    val confidenceScore: Int,
    val impactSummary: String,
    val affectedSectors: List<String>,
    val affectedStocks: List<String>,
    val intradayGuidance: String,
    val swingGuidance: String,
    val language: AppLanguage,
    val eventDate: String,
    val disclaimer: String
)

data class DailyMarketReport(
    val reportDate: String,
    val title: String,
    val overallSentiment: NewsSentiment,
    val confidenceScore: Int,
    val executiveSummary: String,
    val indiaUsPolicyHighlights: List<String>,
    val keyAffectedSectors: List<String>,
    val keyWatchStocks: List<String>,
    val intradayPlaybook: String,
    val swingPlaybook: String,
    val riskWarnings: List<String>,
    val language: AppLanguage,
    val reportType: DailyReportType = DailyReportType.INTRADAY,
    val generatedAtIst: String = "",
    val dataSources: List<String> = emptyList(),
    val missingDataWarnings: List<String> = emptyList(),
    val bullishProb: Int? = null,
    val bearishProb: Int? = null,
    val sidewaysProb: Int? = null,
    val supportResistanceSummary: String = "",
    val generatedByLabel: String = "Gemini 3.8 Flash (Firebase AI Logic)"
)
