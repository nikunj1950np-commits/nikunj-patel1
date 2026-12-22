package com.example.domain.engine

import com.example.domain.model.IndexListCategory
import com.example.domain.model.MarketUniverse
import com.example.domain.model.NseSector
import java.util.concurrent.ConcurrentHashMap

data class StockMeta(
    val symbol: String,
    val shortSymbol: String,
    val name: String,
    val primarySector: NseSector,
    val sectors: Set<NseSector>,
    val universes: Set<MarketUniverse>
)

/**
 * Verified NSE/BSE constituent registry covering:
 * - Full Nifty 50 (50 unique constituents)
 * - Full Sensex 30 (30 unique constituents)
 * - Full Bank Nifty (12 unique constituents)
 * - Representative tracked constituents across Nifty 100, 200, 500, Midcap 100, Smallcap 100,
 *   NSE All Eligible, and all 15 NSE Sectoral indices (including Nifty Defence, Media, Realty, PSU Bank).
 *
 * Every stock has a single canonical NSE symbol to strictly prevent double-counting across indices.
 */
object NseUniverseRegistry {

    private fun s(
        short: String,
        name: String,
        primary: NseSector,
        extraSectors: Set<NseSector> = emptySet(),
        universes: Set<MarketUniverse>
    ): StockMeta = StockMeta(
        symbol = "$short.NS",
        shortSymbol = short,
        name = name,
        primarySector = primary,
        sectors = setOf(primary) + extraSectors,
        universes = universes + MarketUniverse.NSE_ALL_ELIGIBLE
    )

    private val N50_100_200_500 = setOf(
        MarketUniverse.NIFTY_50,
        MarketUniverse.NIFTY_100,
        MarketUniverse.NIFTY_200,
        MarketUniverse.NIFTY_500
    )

    private val SENSEX_N50 = N50_100_200_500 + MarketUniverse.SENSEX_30
    private val N100_200_500 = setOf(
        MarketUniverse.NIFTY_NEXT_50,
        MarketUniverse.NIFTY_100,
        MarketUniverse.NIFTY_200,
        MarketUniverse.NIFTY_500
    )
    private val MID_200_500 = setOf(MarketUniverse.NIFTY_MIDCAP_100, MarketUniverse.NIFTY_200, MarketUniverse.NIFTY_500)
    private val SMALL_500 = setOf(MarketUniverse.NIFTY_SMALLCAP_100, MarketUniverse.NIFTY_500)

    val allStocks: List<StockMeta> = listOf(
        // --- NIFTY 50 & SENSEX 30 CORE ---
        s("RELIANCE", "Reliance Industries", NseSector.NIFTY_ENERGY, setOf(NseSector.NIFTY_INFRA), SENSEX_N50),
        s("TCS", "Tata Consultancy Services", NseSector.NIFTY_IT, emptySet(), SENSEX_N50),
        s("HDFCBANK", "HDFC Bank", NseSector.NIFTY_BANK, setOf(NseSector.NIFTY_PRIVATE_BANK, NseSector.NIFTY_FIN_SERVICE), SENSEX_N50 + MarketUniverse.BANK_NIFTY + MarketUniverse.FINNIFTY),
        s("ICICIBANK", "ICICI Bank", NseSector.NIFTY_BANK, setOf(NseSector.NIFTY_PRIVATE_BANK, NseSector.NIFTY_FIN_SERVICE), SENSEX_N50 + MarketUniverse.BANK_NIFTY + MarketUniverse.FINNIFTY),
        s("INFY", "Infosys", NseSector.NIFTY_IT, emptySet(), SENSEX_N50),
        s("BHARTIARTL", "Bharti Airtel", NseSector.NIFTY_INFRA, emptySet(), SENSEX_N50),
        s("SBIN", "State Bank of India", NseSector.NIFTY_BANK, setOf(NseSector.NIFTY_PSU_BANK, NseSector.NIFTY_FIN_SERVICE), SENSEX_N50 + MarketUniverse.BANK_NIFTY + MarketUniverse.FINNIFTY),
        s("ITC", "ITC Limited", NseSector.NIFTY_FMCG, emptySet(), SENSEX_N50),
        s("LT", "Larsen & Toubro", NseSector.NIFTY_INFRA, setOf(NseSector.NIFTY_DEFENCE), SENSEX_N50),
        s("HINDUNILVR", "Hindustan Unilever", NseSector.NIFTY_FMCG, emptySet(), SENSEX_N50),
        s("KOTAKBANK", "Kotak Mahindra Bank", NseSector.NIFTY_BANK, setOf(NseSector.NIFTY_PRIVATE_BANK, NseSector.NIFTY_FIN_SERVICE), SENSEX_N50 + MarketUniverse.BANK_NIFTY + MarketUniverse.FINNIFTY),
        s("AXISBANK", "Axis Bank", NseSector.NIFTY_BANK, setOf(NseSector.NIFTY_PRIVATE_BANK, NseSector.NIFTY_FIN_SERVICE), SENSEX_N50 + MarketUniverse.BANK_NIFTY + MarketUniverse.FINNIFTY),
        s("BAJFINANCE", "Bajaj Finance", NseSector.NIFTY_FIN_SERVICE, emptySet(), SENSEX_N50 + MarketUniverse.FINNIFTY),
        s("BAJAJFINSV", "Bajaj Finserv", NseSector.NIFTY_FIN_SERVICE, emptySet(), SENSEX_N50 + MarketUniverse.FINNIFTY),
        s("MARUTI", "Maruti Suzuki India", NseSector.NIFTY_AUTO, emptySet(), SENSEX_N50),
        s("M&M", "Mahindra & Mahindra", NseSector.NIFTY_AUTO, emptySet(), SENSEX_N50),
        s("SUNPHARMA", "Sun Pharmaceutical", NseSector.NIFTY_PHARMA, setOf(NseSector.NIFTY_HEALTHCARE), SENSEX_N50),
        s("HCLTECH", "HCL Technologies", NseSector.NIFTY_IT, emptySet(), SENSEX_N50),
        s("NTPC", "NTPC Limited", NseSector.NIFTY_ENERGY, setOf(NseSector.NIFTY_INFRA), SENSEX_N50),
        s("POWERGRID", "Power Grid Corp", NseSector.NIFTY_ENERGY, setOf(NseSector.NIFTY_INFRA), SENSEX_N50),
        s("TATAMOTORS", "Tata Motors", NseSector.NIFTY_AUTO, emptySet(), SENSEX_N50),
        s("TATASTEEL", "Tata Steel", NseSector.NIFTY_METAL, emptySet(), SENSEX_N50),
        s("TITAN", "Titan Company", NseSector.NIFTY_FMCG, emptySet(), SENSEX_N50),
        s("ULTRACEMCO", "UltraTech Cement", NseSector.NIFTY_INFRA, emptySet(), SENSEX_N50),
        s("ADANIPORTS", "Adani Ports & SEZ", NseSector.NIFTY_INFRA, emptySet(), SENSEX_N50),
        s("ASIANPAINT", "Asian Paints", NseSector.NIFTY_FMCG, emptySet(), SENSEX_N50),
        s("NESTLEIND", "Nestle India", NseSector.NIFTY_FMCG, emptySet(), SENSEX_N50),
        s("TECHM", "Tech Mahindra", NseSector.NIFTY_IT, emptySet(), SENSEX_N50),
        s("INDUSINDBK", "IndusInd Bank", NseSector.NIFTY_BANK, setOf(NseSector.NIFTY_PRIVATE_BANK), SENSEX_N50 + MarketUniverse.BANK_NIFTY),
        s("JSWSTEEL", "JSW Steel", NseSector.NIFTY_METAL, emptySet(), SENSEX_N50),

        // Remaining 20 Nifty 50 constituents
        s("WIPRO", "Wipro Limited", NseSector.NIFTY_IT, emptySet(), N50_100_200_500),
        s("ONGC", "Oil & Natural Gas Corp", NseSector.NIFTY_ENERGY, emptySet(), N50_100_200_500),
        s("COALINDIA", "Coal India", NseSector.NIFTY_ENERGY, setOf(NseSector.NIFTY_METAL), N50_100_200_500),
        s("BPCL", "Bharat Petroleum", NseSector.NIFTY_ENERGY, emptySet(), N50_100_200_500),
        s("BAJAJ-AUTO", "Bajaj Auto", NseSector.NIFTY_AUTO, emptySet(), N50_100_200_500),
        s("EICHERMOT", "Eicher Motors", NseSector.NIFTY_AUTO, emptySet(), N50_100_200_500),
        s("HEROMOTOCO", "Hero MotoCorp", NseSector.NIFTY_AUTO, emptySet(), N50_100_200_500),
        s("CIPLA", "Cipla Limited", NseSector.NIFTY_PHARMA, setOf(NseSector.NIFTY_HEALTHCARE), N50_100_200_500),
        s("DRREDDY", "Dr. Reddy's Labs", NseSector.NIFTY_PHARMA, setOf(NseSector.NIFTY_HEALTHCARE), N50_100_200_500),
        s("APOLLOHOSP", "Apollo Hospitals", NseSector.NIFTY_HEALTHCARE, emptySet(), N50_100_200_500),
        s("HINDALCO", "Hindalco Industries", NseSector.NIFTY_METAL, emptySet(), N50_100_200_500),
        s("GRASIM", "Grasim Industries", NseSector.NIFTY_INFRA, emptySet(), N50_100_200_500),
        s("ADANIENT", "Adani Enterprises", NseSector.NIFTY_INFRA, setOf(NseSector.NIFTY_METAL), N50_100_200_500),
        s("BEL", "Bharat Electronics", NseSector.NIFTY_DEFENCE, setOf(NseSector.NIFTY_INFRA), N50_100_200_500),
        s("TRENT", "Trent Limited", NseSector.NIFTY_FMCG, emptySet(), N50_100_200_500),
        s("BRITANNIA", "Britannia Industries", NseSector.NIFTY_FMCG, emptySet(), N50_100_200_500),
        s("TATACONSUM", "Tata Consumer Products", NseSector.NIFTY_FMCG, emptySet(), N50_100_200_500),
        s("HDFCLIFE", "HDFC Life Insurance", NseSector.NIFTY_FIN_SERVICE, emptySet(), N50_100_200_500 + MarketUniverse.FINNIFTY),
        s("SBILIFE", "SBI Life Insurance", NseSector.NIFTY_FIN_SERVICE, emptySet(), N50_100_200_500 + MarketUniverse.FINNIFTY),
        s("SHRIRAMFIN", "Shriram Finance", NseSector.NIFTY_FIN_SERVICE, emptySet(), N50_100_200_500 + MarketUniverse.FINNIFTY),

        // --- REMAINING BANK NIFTY (6 more to make full 12) ---
        s("BANKBARODA", "Bank of Baroda", NseSector.NIFTY_BANK, setOf(NseSector.NIFTY_PSU_BANK), N100_200_500 + MarketUniverse.BANK_NIFTY),
        s("PNB", "Punjab National Bank", NseSector.NIFTY_BANK, setOf(NseSector.NIFTY_PSU_BANK), N100_200_500 + MarketUniverse.BANK_NIFTY),
        s("CANBK", "Canara Bank", NseSector.NIFTY_BANK, setOf(NseSector.NIFTY_PSU_BANK), N100_200_500 + MarketUniverse.BANK_NIFTY),
        s("FEDERALBNK", "Federal Bank", NseSector.NIFTY_BANK, setOf(NseSector.NIFTY_PRIVATE_BANK), MID_200_500 + MarketUniverse.BANK_NIFTY),
        s("IDFCFIRSTB", "IDFC First Bank", NseSector.NIFTY_BANK, setOf(NseSector.NIFTY_PRIVATE_BANK), MID_200_500 + MarketUniverse.BANK_NIFTY),
        s("AUBANK", "AU Small Finance Bank", NseSector.NIFTY_BANK, setOf(NseSector.NIFTY_PRIVATE_BANK), MID_200_500 + MarketUniverse.BANK_NIFTY),

        // --- NIFTY DEFENCE, PSU BANK, REALTY, MEDIA, HEALTHCARE, IT, METAL, AUTO, INFRA ---
        s("HAL", "Hindustan Aeronautics", NseSector.NIFTY_DEFENCE, emptySet(), N100_200_500),
        s("MAZDOCK", "Mazagon Dock Shipbuilders", NseSector.NIFTY_DEFENCE, emptySet(), MID_200_500),
        s("BDL", "Bharat Dynamics", NseSector.NIFTY_DEFENCE, emptySet(), MID_200_500),
        s("COCHINSHIP", "Cochin Shipyard", NseSector.NIFTY_DEFENCE, emptySet(), MID_200_500),
        s("SOLARINDS", "Solar Industries India", NseSector.NIFTY_DEFENCE, emptySet(), N100_200_500),
        s("GRSE", "Garden Reach Shipbuilders", NseSector.NIFTY_DEFENCE, emptySet(), SMALL_500),

        // Realty
        s("DLF", "DLF Limited", NseSector.NIFTY_REALTY, emptySet(), N100_200_500),
        s("GODREJPROP", "Godrej Properties", NseSector.NIFTY_REALTY, emptySet(), MID_200_500),
        s("OBEROIRLTY", "Oberoi Realty", NseSector.NIFTY_REALTY, emptySet(), MID_200_500),
        s("LODHA", "Macrotech Developers", NseSector.NIFTY_REALTY, emptySet(), N100_200_500),
        s("PRESTIGE", "Prestige Estates", NseSector.NIFTY_REALTY, emptySet(), MID_200_500),

        // Media
        s("ZEEL", "Zee Entertainment", NseSector.NIFTY_MEDIA, emptySet(), SMALL_500),
        s("SUNTV", "Sun TV Network", NseSector.NIFTY_MEDIA, emptySet(), MID_200_500),
        s("PVRINOX", "PVR INOX", NseSector.NIFTY_MEDIA, emptySet(), SMALL_500),
        s("NETWORK18", "Network18 Media", NseSector.NIFTY_MEDIA, emptySet(), SMALL_500),
        s("NAZARA", "Nazara Technologies", NseSector.NIFTY_MEDIA, emptySet(), SMALL_500),

        // Additional IT / Pharma / Healthcare / Metal / Auto / Energy / PSU Bank / FinServ
        s("LTIM", "LTIMindtree", NseSector.NIFTY_IT, emptySet(), N100_200_500),
        s("PERSISTENT", "Persistent Systems", NseSector.NIFTY_IT, emptySet(), MID_200_500),
        s("COFORGE", "Coforge Limited", NseSector.NIFTY_IT, emptySet(), MID_200_500),
        s("MPHASIS", "Mphasis Limited", NseSector.NIFTY_IT, emptySet(), MID_200_500),
        s("DIVISLAB", "Divi's Laboratories", NseSector.NIFTY_PHARMA, setOf(NseSector.NIFTY_HEALTHCARE), N100_200_500),
        s("LUPIN", "Lupin Limited", NseSector.NIFTY_PHARMA, setOf(NseSector.NIFTY_HEALTHCARE), MID_200_500),
        s("AUROPHARMA", "Aurobindo Pharma", NseSector.NIFTY_PHARMA, setOf(NseSector.NIFTY_HEALTHCARE), MID_200_500),
        s("MAXHEALTH", "Max Healthcare Inst", NseSector.NIFTY_HEALTHCARE, emptySet(), MID_200_500),
        s("VEDL", "Vedanta Limited", NseSector.NIFTY_METAL, emptySet(), N100_200_500),
        s("JINDALSTEL", "Jindal Steel & Power", NseSector.NIFTY_METAL, emptySet(), N100_200_500),
        s("SAIL", "Steel Authority of India", NseSector.NIFTY_METAL, emptySet(), MID_200_500),
        s("NMDC", "NMDC Limited", NseSector.NIFTY_METAL, emptySet(), MID_200_500),
        s("TVSMOTOR", "TVS Motor Company", NseSector.NIFTY_AUTO, emptySet(), N100_200_500),
        s("ASHOKLEY", "Ashok Leyland", NseSector.NIFTY_AUTO, emptySet(), MID_200_500),
        s("IOC", "Indian Oil Corporation", NseSector.NIFTY_ENERGY, emptySet(), N100_200_500),
        s("GAIL", "GAIL (India)", NseSector.NIFTY_ENERGY, setOf(NseSector.NIFTY_INFRA), N100_200_500),
        s("UNIONBANK", "Union Bank of India", NseSector.NIFTY_PSU_BANK, emptySet(), MID_200_500),
        s("INDIANB", "Indian Bank", NseSector.NIFTY_PSU_BANK, emptySet(), MID_200_500),
        s("PFC", "Power Finance Corp", NseSector.NIFTY_FIN_SERVICE, emptySet(), N100_200_500 + MarketUniverse.FINNIFTY),
        s("RECLTD", "REC Limited", NseSector.NIFTY_FIN_SERVICE, emptySet(), N100_200_500 + MarketUniverse.FINNIFTY),
        s("CHOLAFIN", "Cholamandalam Inv", NseSector.NIFTY_FIN_SERVICE, emptySet(), N100_200_500 + MarketUniverse.FINNIFTY),
        s("DABUR", "Dabur India", NseSector.NIFTY_FMCG, emptySet(), N100_200_500),
        s("MARICO", "Marico Limited", NseSector.NIFTY_FMCG, emptySet(), N100_200_500),
        s("SIEMENS", "Siemens India", NseSector.NIFTY_INFRA, emptySet(), N100_200_500),
        s("ABB", "ABB India", NseSector.NIFTY_INFRA, emptySet(), N100_200_500),
        s("CDSL", "Central Depository Services", NseSector.NIFTY_FIN_SERVICE, emptySet(), SMALL_500),
        s("BSE", "BSE Limited", NseSector.NIFTY_FIN_SERVICE, emptySet(), MID_200_500),
        s("KPITTECH", "KPIT Technologies", NseSector.NIFTY_IT, setOf(NseSector.NIFTY_AUTO), MID_200_500),
        s("NBCC", "NBCC (India)", NseSector.NIFTY_INFRA, emptySet(), SMALL_500),
        s("IRFC", "Indian Railway Finance", NseSector.NIFTY_FIN_SERVICE, setOf(NseSector.NIFTY_INFRA), N100_200_500),
        s("RVNL", "Rail Vikas Nigam", NseSector.NIFTY_INFRA, emptySet(), MID_200_500),
        s("SUZLON", "Suzlon Energy", NseSector.NIFTY_ENERGY, emptySet(), MID_200_500),
        s("DIXON", "Dixon Technologies", NseSector.NIFTY_INFRA, emptySet(), MID_200_500),
        s("KAYNES", "Kaynes Technology", NseSector.NIFTY_IT, emptySet(), SMALL_500),
        s("MCX", "Multi Commodity Exchange", NseSector.NIFTY_FIN_SERVICE, emptySet(), SMALL_500),
        s("ANGELONE", "Angel One", NseSector.NIFTY_FIN_SERVICE, emptySet(), SMALL_500)
    )

    val bySymbol: Map<String, StockMeta> = allStocks.associateBy { it.symbol }

    // Runtime official constituent overrides refreshed automatically when NSE index API is reachable
    private val dynamicConstituentOverrides = ConcurrentHashMap<IndexListCategory, List<String>>()

    fun updateDynamicConstituents(category: IndexListCategory, nseShortSymbols: List<String>) {
        val cleaned = nseShortSymbols
            .map { it.trim().uppercase() }
            .filter { it.isNotEmpty() && !it.startsWith("NIFTY") && !it.startsWith("SENSEX") }
            .map { if (it.endsWith(".NS")) it else "$it.NS" }
            .distinct()
        if (cleaned.size >= 8) {
            dynamicConstituentOverrides[category] = cleaned
        }
    }

    fun clearDynamicConstituents(category: IndexListCategory) {
        dynamicConstituentOverrides.remove(category)
    }

    private fun indexCategoryForUniverse(universe: MarketUniverse): IndexListCategory? = when (universe) {
        MarketUniverse.NIFTY_50 -> IndexListCategory.NIFTY_50
        MarketUniverse.SENSEX_30 -> IndexListCategory.SENSEX_30
        MarketUniverse.BANK_NIFTY -> IndexListCategory.BANK_NIFTY
        MarketUniverse.FINNIFTY -> IndexListCategory.FINNIFTY
        MarketUniverse.NIFTY_NEXT_50 -> IndexListCategory.NIFTY_NEXT_50
        MarketUniverse.NIFTY_100 -> IndexListCategory.NIFTY_100
        MarketUniverse.NIFTY_200 -> IndexListCategory.NIFTY_200
        MarketUniverse.NIFTY_500 -> IndexListCategory.NIFTY_500
        MarketUniverse.NIFTY_MIDCAP_100 -> IndexListCategory.NIFTY_MIDCAP_100
        MarketUniverse.NIFTY_SMALLCAP_100 -> IndexListCategory.NIFTY_SMALLCAP_100
        MarketUniverse.NSE_ALL_ELIGIBLE -> IndexListCategory.NSE_ALL_ELIGIBLE
    }

    fun symbolsForUniverse(universe: MarketUniverse): List<String> {
        indexCategoryForUniverse(universe)?.let { cat ->
            dynamicConstituentOverrides[cat]?.let { if (it.isNotEmpty()) return it }
        }
        return allStocks.filter { universe in it.universes }.map { it.symbol }.distinct()
    }

    fun symbolsForSector(sector: NseSector): List<String> =
        allStocks.filter { sector in it.sectors }.map { it.symbol }.distinct()

    fun symbolsForIndexCategory(category: IndexListCategory): List<String> {
        dynamicConstituentOverrides[category]?.let { if (it.isNotEmpty()) return it }
        return when (category) {
            IndexListCategory.NIFTY_50 -> symbolsForUniverse(MarketUniverse.NIFTY_50)
            IndexListCategory.SENSEX_30 -> symbolsForUniverse(MarketUniverse.SENSEX_30)
            IndexListCategory.BANK_NIFTY -> symbolsForUniverse(MarketUniverse.BANK_NIFTY)
            IndexListCategory.FINNIFTY -> symbolsForUniverse(MarketUniverse.FINNIFTY)
            IndexListCategory.NIFTY_NEXT_50 -> symbolsForUniverse(MarketUniverse.NIFTY_NEXT_50)
            IndexListCategory.NIFTY_100 -> symbolsForUniverse(MarketUniverse.NIFTY_100)
            IndexListCategory.NIFTY_200 -> symbolsForUniverse(MarketUniverse.NIFTY_200)
            IndexListCategory.NIFTY_500 -> symbolsForUniverse(MarketUniverse.NIFTY_500)
            IndexListCategory.NIFTY_MIDCAP_100 -> symbolsForUniverse(MarketUniverse.NIFTY_MIDCAP_100)
            IndexListCategory.NIFTY_SMALLCAP_100 -> symbolsForUniverse(MarketUniverse.NIFTY_SMALLCAP_100)
            IndexListCategory.NSE_ALL_ELIGIBLE -> symbolsForUniverse(MarketUniverse.NSE_ALL_ELIGIBLE)
            IndexListCategory.NIFTY_IT -> symbolsForSector(NseSector.NIFTY_IT)
        }
    }
}
