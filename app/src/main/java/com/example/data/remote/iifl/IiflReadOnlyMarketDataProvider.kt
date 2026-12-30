package com.example.data.remote.iifl

import com.example.data.remote.CoreMarketStageBundle
import com.example.data.remote.FreePublicMarketDataProvider
import com.example.data.remote.MarketDataProvider
import com.example.data.remote.MarketFeedBundle
import com.example.data.remote.NseDirectPublicBundle
import com.example.data.remote.ParsedStockTimeframe
import com.example.data.remote.QuickLiveQuote
import com.example.data.remote.upstox.UpstoxInstrumentMasterManager
import com.example.domain.engine.MarketSessionEngine
import com.example.domain.engine.NseUniverseRegistry
import com.example.domain.engine.TechnicalIndicatorEngine
import com.example.domain.model.ApiConnectionStatus
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.DataStatus
import com.example.domain.model.GlobalSearchSuggestion
import com.example.domain.model.IndexQuote
import com.example.domain.model.StockOptionsChainData
import com.example.domain.model.StockQuote
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Clean read-only MarketDataProvider adapter connecting GLOBALMARKET IQ to the user's
 * private IIFL backend proxy when configured & enabled, while preserving existing
 * public global/US/macro/news feeds and honest UNAVAILABLE fallbacks.
 *
 * Guarantees:
 * - Never fabricates prices, depth, or Open Interest if the IIFL backend returns an error.
 * - Never stores secrets or places orders (`ordersSupported = false`).
 */
class IiflReadOnlyMarketDataProvider(
    private val iiflRepository: IiflReadOnlyRepository,
    private val upstoxInstrumentManager: UpstoxInstrumentMasterManager? = null,
    private val fallbackPublicProvider: FreePublicMarketDataProvider = FreePublicMarketDataProvider(
        upstoxInstrumentManager = upstoxInstrumentManager
    )
) : MarketDataProvider {

    override val providerName: String
        get() = if (iiflRepository.isConfiguredAndEnabled()) {
            "IIFL Read-Only Backend + Global Macro Public Feed"
        } else {
            fallbackPublicProvider.providerName
        }

    override val requiresCredentials: Boolean = false

    override fun isConfigured(): Boolean = iiflRepository.isConfiguredAndEnabled()

    override suspend fun fetchCoreIndicesAndMacros(): CoreMarketStageBundle? = withContext(Dispatchers.IO) {
        if (!iiflRepository.isConfiguredAndEnabled()) {
            return@withContext fallbackPublicProvider.fetchCoreIndicesAndMacros()
        }
        // Keep US / Commodity / FX / VIX macros & index historical curves intact via public feed
        val publicStage = fallbackPublicProvider.fetchCoreIndicesAndMacros()
        ensureContractMasterLoaded()

        val indexRefs = INDEX_APP_SYMBOLS.mapNotNull { appSym ->
            val contract = iiflRepository.resolveInstrumentForAppSymbol(appSym)
            IiflInstrumentRef(
                exchangeSegment = contract?.exchangeSegment ?: IiflExchangeSegment.INDICES.wireCode,
                exchangeInstrumentID = contract?.exchangeInstrumentId.orEmpty(),
                tradingSymbol = contract?.tradingSymbol ?: appSym.removePrefix("^")
            )
        }
        val quoteResult = iiflRepository.fetchMarketQuotes(indexRefs)
        if (quoteResult !is IiflResult.Success) {
            // Preserve US/global macros, but never relabel failed IIFL Indian index quotes as LIVE
            return@withContext publicStage
        }

        val updatedIndices = publicStage.indices.toMutableMap()
        quoteResult.data.forEach { rec ->
            val appSym = IiflReadOnlyRepository.normalizeToAppSymbol(rec.tradingSymbol, rec.exchangeSegment)
            val existing = updatedIndices[appSym]
            if (existing != null) {
                updatedIndices[appSym] = existing.copy(
                    price = rec.lastTradedPrice,
                    change = rec.netChange,
                    changePercent = rec.percentChange,
                    previousClose = rec.previousClose,
                    dayHigh = rec.highPrice,
                    dayLow = rec.lowPrice,
                    dataStatus = rec.dataStatus,
                    source = "IIFL Read-Only Backend (${rec.exchangeSegment})",
                    lastUpdatedEpochMs = rec.lastUpdatedEpochMs
                )
            }
        }
        publicStage.copy(
            indices = updatedIndices,
            lastSyncEpochMs = quoteResult.fetchedAtEpochMs
        )
    }

    override suspend fun fetchCoreBreadthStocks(): Map<String, StockQuote> = withContext(Dispatchers.IO) {
        if (!iiflRepository.isConfiguredAndEnabled()) {
            return@withContext fallbackPublicProvider.fetchCoreBreadthStocks()
        }
        // Obtain baseline technical bar history from existing pipeline, then overlay real IIFL quotes when present
        val baseline = fallbackPublicProvider.fetchCoreBreadthStocks()
        overlayIiflStockQuotes(baseline)
    }

    override suspend fun fetchRemainingStocks(excludeSymbols: Set<String>): Map<String, StockQuote> = withContext(Dispatchers.IO) {
        if (!iiflRepository.isConfiguredAndEnabled()) {
            return@withContext fallbackPublicProvider.fetchRemainingStocks(excludeSymbols)
        }
        val baseline = fallbackPublicProvider.fetchRemainingStocks(excludeSymbols)
        overlayIiflStockQuotes(baseline)
    }

    override suspend fun fetchNseDirectBundlePublic(): NseDirectPublicBundle? =
        fallbackPublicProvider.fetchNseDirectBundlePublic()

    override suspend fun fetchQuickQuotes(symbols: List<String>): Map<String, QuickLiveQuote> = withContext(Dispatchers.IO) {
        if (!iiflRepository.isConfiguredAndEnabled()) {
            return@withContext fallbackPublicProvider.fetchQuickQuotes(symbols)
        }
        val (indianSymbols, nonIndianSymbols) = symbols.partition { MarketSessionEngine.isIndianSymbol(it) }
        val result = mutableMapOf<String, QuickLiveQuote>()

        if (indianSymbols.isNotEmpty()) {
            ensureContractMasterLoaded()
            val refs = indianSymbols.map { appSym ->
                val contract = iiflRepository.resolveInstrumentForAppSymbol(appSym)
                IiflInstrumentRef(
                    exchangeSegment = contract?.exchangeSegment
                        ?: if (appSym.endsWith(".BO")) IiflExchangeSegment.BSE_EQUITY.wireCode else IiflExchangeSegment.NSE_EQUITY.wireCode,
                    exchangeInstrumentID = contract?.exchangeInstrumentId.orEmpty(),
                    tradingSymbol = contract?.tradingSymbol ?: appSym.removeSuffix(".NS").removeSuffix(".BO")
                )
            }
            when (val iiflResp = iiflRepository.fetchMarketQuotes(refs)) {
                is IiflResult.Success -> {
                    iiflResp.data.forEach { rec ->
                        val appSym = matchOriginalAppSymbol(rec, indianSymbols)
                            ?: IiflReadOnlyRepository.normalizeToAppSymbol(rec.tradingSymbol, rec.exchangeSegment)
                        result[appSym] = QuickLiveQuote(
                            symbol = appSym,
                            price = rec.lastTradedPrice,
                            previousClose = rec.previousClose,
                            dayHigh = rec.highPrice,
                            dayLow = rec.lowPrice,
                            volume = rec.volume,
                            marketTimeMs = rec.lastUpdatedEpochMs,
                            dataStatus = rec.dataStatus,
                            source = "IIFL Read-Only Backend (${rec.exchangeSegment})"
                        )
                    }
                }
                is IiflResult.Error, is IiflResult.Unconfigured -> {
                    // Strictly do not emit fabricated quotes when configured IIFL backend errors
                }
            }
        }

        if (nonIndianSymbols.isNotEmpty()) {
            result.putAll(fallbackPublicProvider.fetchQuickQuotes(nonIndianSymbols))
        }
        result
    }

    override suspend fun fetchFullMarketSnapshot(): MarketFeedBundle = withContext(Dispatchers.IO) {
        if (!iiflRepository.isConfiguredAndEnabled()) {
            return@withContext fallbackPublicProvider.fetchFullMarketSnapshot()
        }
        val core = fetchCoreIndicesAndMacros() ?: fallbackPublicProvider.fetchCoreIndicesAndMacros()
        val coreStocks = fetchCoreBreadthStocks()
        val remaining = fetchRemainingStocks(coreStocks.keys)
        val nseDirect = fetchNseDirectBundlePublic()
        val stocks = coreStocks + remaining
        val telemetry = iiflRepository.telemetry.value

        val connStatus = when {
            telemetry.connectionState == IiflConnectionState.AUTH_EXPIRED ||
                telemetry.connectionState == IiflConnectionState.ERROR -> {
                if (stocks.isNotEmpty()) ApiConnectionStatus.PARTIAL else ApiConnectionStatus.OFFLINE
            }
            stocks.isNotEmpty() -> ApiConnectionStatus.CONNECTED
            else -> ApiConnectionStatus.OFFLINE
        }
        val detail = telemetry.lastErrorMessage?.let { err ->
            "IIFL Backend notice: $err"
        } ?: "IIFL Read-Only Backend connected: ${stocks.size} equities synced."

        MarketFeedBundle(
            indices = core.indices,
            macroQuotes = core.macroQuotes,
            stockQuotes = stocks,
            fiiDiiFlow = nseDirect!!.fiiDiiFlow,
            connectionStatus = connStatus,
            activeProviderName = providerName,
            lastSyncEpochMs = telemetry.lastUpdatedEpochMs.takeIf { it > 0L } ?: System.currentTimeMillis(),
            statusDetail = detail,
            indexDailyBars = core.indexDailyBars,
            niftyDerivatives = nseDirect.niftyDerivatives,
            bankNiftyDerivatives = nseDirect.bankNiftyDerivatives,
            fiiDiiDerivatives = nseDirect.fiiDiiDerivatives,
            finniftyDerivatives = nseDirect.finniftyDerivatives
        )
    }

    override suspend fun fetchStockTimeframeBars(
        symbol: String,
        timeframe: ChartTimeframe
    ): ParsedStockTimeframe? = withContext(Dispatchers.IO) {
        if (!iiflRepository.isConfiguredAndEnabled() || !MarketSessionEngine.isIndianSymbol(symbol)) {
            return@withContext fallbackPublicProvider.fetchStockTimeframeBars(symbol, timeframe)
        }
        ensureContractMasterLoaded()
        val contract = iiflRepository.resolveInstrumentForAppSymbol(symbol)
        val segment = contract?.exchangeSegment
            ?: if (symbol.endsWith(".BO")) IiflExchangeSegment.BSE_EQUITY.wireCode else IiflExchangeSegment.NSE_EQUITY.wireCode
        val instId = contract?.exchangeInstrumentId
            ?.takeIf { it.isNotBlank() }
            ?: symbol.removeSuffix(".NS").removeSuffix(".BO")

        val nowMs = System.currentTimeMillis()
        val (fromDate, toDate) = formatIiflDateRange(timeframe, nowMs)
        val intervalParam = mapChartTimeframeToIiflInterval(timeframe)

        val histResult = iiflRepository.fetchHistoricalData(
            exchangeSegment = segment,
            exchangeInstrumentId = instId,
            interval = intervalParam,
            fromDate = fromDate,
            toDate = toDate
        )
        if (histResult !is IiflResult.Success) {
            return@withContext null
        }

        val rawBars = histResult.data.bars
        val bars = if (timeframe.resampleGroupSize > 1) {
            TechnicalIndicatorEngine.resampleBars(rawBars, timeframe.resampleGroupSize)
        } else {
            rawBars
        }
        val quoteResult = iiflRepository.fetchMarketQuotes(
            listOf(
                IiflInstrumentRef(
                    exchangeSegment = segment,
                    exchangeInstrumentID = instId,
                    tradingSymbol = contract?.tradingSymbol ?: symbol.removeSuffix(".NS").removeSuffix(".BO")
                )
            )
        )
        val quote = (quoteResult as? IiflResult.Success)?.data?.firstOrNull()
        val lastBar = bars.lastOrNull() ?: return@withContext null
        val prevClose = quote?.previousClose
            ?: bars.getOrNull((bars.size - 2).coerceAtLeast(0))?.close
            ?: lastBar.close
        val price = quote?.lastTradedPrice ?: lastBar.close
        val status = quote?.dataStatus
            ?: MarketSessionEngine.sanitizeStatusForSymbol(symbol, DataStatus.HISTORICAL, nowMs)

        ParsedStockTimeframe(
            symbol = symbol,
            timeframe = timeframe,
            regularMarketPrice = price,
            previousClose = prevClose,
            dayHigh = quote?.highPrice ?: lastBar.high,
            dayLow = quote?.lowPrice ?: lastBar.low,
            regularMarketVolume = quote?.volume ?: lastBar.volume,
            marketTimeMs = quote?.lastUpdatedEpochMs ?: histResult.fetchedAtEpochMs,
            exchangeName = "IIFL ($segment)",
            dataStatus = status,
            bars = bars,
            openPrice = quote?.openPrice ?: lastBar.open,
            currencySymbol = "₹",
            displayName = contract?.displayName ?: NseUniverseRegistry.bySymbol[symbol]?.name
        )
    }

    override suspend fun searchGlobalSymbols(query: String): List<GlobalSearchSuggestion> =
        fallbackPublicProvider.searchGlobalSymbols(query)

    override suspend fun fetchOptionsChainForSymbol(
        symbol: String,
        selectedExpiry: String?
    ): StockOptionsChainData? = fallbackPublicProvider.fetchOptionsChainForSymbol(symbol, selectedExpiry)

    suspend fun fetchMarketDepthForSymbol(appSymbol: String): IiflResult<IiflMarketDepthSnapshot> {
        ensureContractMasterLoaded()
        val contract = iiflRepository.resolveInstrumentForAppSymbol(appSymbol)
        val seg = contract?.exchangeSegment
            ?: if (appSymbol.endsWith(".BO")) IiflExchangeSegment.BSE_EQUITY.wireCode else IiflExchangeSegment.NSE_EQUITY.wireCode
        val id = contract?.exchangeInstrumentId.orEmpty()
        val sym = contract?.tradingSymbol ?: appSymbol.removeSuffix(".NS").removeSuffix(".BO")
        return iiflRepository.fetchMarketDepth(seg, id, sym)
    }

    suspend fun fetchOpenInterestForSymbol(appSymbol: String): IiflResult<List<IiflOpenInterestRecord>> {
        if (iiflRepository.cachedContractCount() == 0) {
            iiflRepository.fetchInstrumentMaster(IiflExchangeSegment.NSE_FNO)
        }
        val shortSym = appSymbol.trim().removeSuffix(".NS").removeSuffix(".BO")
        val fnoContracts = iiflRepository.findContractsByUnderlying(shortSym, IiflExchangeSegment.NSE_FNO.wireCode)
            .take(30)
        val refs = if (fnoContracts.isNotEmpty()) {
            fnoContracts.map { c ->
                IiflInstrumentRef(c.exchangeSegment, c.exchangeInstrumentId, c.tradingSymbol)
            }
        } else {
            listOf(
                IiflInstrumentRef(
                    exchangeSegment = IiflExchangeSegment.NSE_FNO.wireCode,
                    exchangeInstrumentID = "",
                    tradingSymbol = shortSym
                )
            )
        }
        return iiflRepository.fetchOpenInterest(refs)
    }

    private suspend fun ensureContractMasterLoaded() {
        if (iiflRepository.cachedContractCount() == 0) {
            iiflRepository.fetchInstrumentMaster(IiflExchangeSegment.NSE_EQUITY)
        }
    }

    private suspend fun overlayIiflStockQuotes(baseMap: Map<String, StockQuote>): Map<String, StockQuote> {
        if (baseMap.isEmpty()) return baseMap
        ensureContractMasterLoaded()
        val chunks = baseMap.keys.chunked(50)
        val mutable = baseMap.toMutableMap()
        chunks.forEach { batch ->
            val refs = batch.map { appSym ->
                val contract = iiflRepository.resolveInstrumentForAppSymbol(appSym)
                IiflInstrumentRef(
                    exchangeSegment = contract?.exchangeSegment ?: IiflExchangeSegment.NSE_EQUITY.wireCode,
                    exchangeInstrumentID = contract?.exchangeInstrumentId.orEmpty(),
                    tradingSymbol = contract?.tradingSymbol ?: appSym.removeSuffix(".NS").removeSuffix(".BO")
                )
            }
            val resp = iiflRepository.fetchMarketQuotes(refs)
            if (resp is IiflResult.Success) {
                resp.data.forEach { rec ->
                    val appSym = matchOriginalAppSymbol(rec, batch) ?: return@forEach
                    val existing = mutable[appSym] ?: return@forEach
                    mutable[appSym] = existing.copy(
                        price = rec.lastTradedPrice,
                        previousClose = rec.previousClose,
                        change = rec.netChange,
                        changePercent = rec.percentChange,
                        volume = rec.volume.coerceAtLeast(existing.volume),
                        dayHigh = rec.highPrice,
                        dayLow = rec.lowPrice,
                        openPrice = rec.openPrice,
                        dataStatus = rec.dataStatus,
                        source = "IIFL Read-Only Backend (${rec.exchangeSegment})",
                        lastUpdatedEpochMs = rec.lastUpdatedEpochMs
                    )
                }
            }
        }
        return mutable
    }

    private fun matchOriginalAppSymbol(rec: IiflMarketQuoteRecord, candidates: List<String>): String? {
        val raw = rec.tradingSymbol.uppercase(Locale.US).removeSuffix("-EQ")
        return candidates.firstOrNull { cand ->
            val cClean = cand.uppercase(Locale.US).removeSuffix(".NS").removeSuffix(".BO")
            cClean == raw
        }
    }

    companion object {
        private val INDEX_APP_SYMBOLS = listOf("^NSEI", "^BSESN", "^NSEBANK", "^CNXFIN")

        fun mapChartTimeframeToIiflInterval(timeframe: ChartTimeframe): String = when (timeframe) {
            ChartTimeframe.M1, ChartTimeframe.M3 -> "1m"
            ChartTimeframe.M5, ChartTimeframe.M10 -> "5m"
            ChartTimeframe.M15 -> "15m"
            ChartTimeframe.M30 -> "30m"
            ChartTimeframe.H1, ChartTimeframe.H4 -> "60m"
            ChartTimeframe.D1, ChartTimeframe.W1, ChartTimeframe.MO1 -> "1d"
        }

        fun formatIiflDateRange(timeframe: ChartTimeframe, nowMs: Long): Pair<String, String> {
            val lookbackDays = when (timeframe) {
                ChartTimeframe.M1, ChartTimeframe.M3 -> 3L
                ChartTimeframe.M5, ChartTimeframe.M10, ChartTimeframe.M15, ChartTimeframe.M30 -> 14L
                ChartTimeframe.H1, ChartTimeframe.H4 -> 60L
                ChartTimeframe.D1 -> 365L
                ChartTimeframe.W1 -> 365L * 2L
                ChartTimeframe.MO1 -> 365L * 5L
            }
            val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("Asia/Kolkata")
            }
            val fromMs = nowMs - lookbackDays * 24L * 60L * 60L * 1000L
            return fmt.format(Date(fromMs)) to fmt.format(Date(nowMs))
        }
    }
}
