package com.example

import com.example.data.remote.upstox.UpstoxConnectionState
import com.example.data.remote.upstox.UpstoxMarketQuoteClient
import com.example.data.remote.upstox.UpstoxRestHttpResponse
import com.example.data.remote.upstox.UpstoxRestQuote
import com.example.domain.engine.AdvancedMarketScannerEngine
import com.example.domain.engine.AdvancedTradingEngine
import com.example.domain.engine.IntradaySuiteEngine
import com.example.domain.engine.MarketAnalyticsEngine
import com.example.domain.engine.MarketSessionEngine
import com.example.domain.engine.NseUniverseRegistry
import com.example.domain.engine.SetupBias
import com.example.domain.model.DataStatus
import com.example.domain.model.IndexQuote
import com.example.domain.model.MarketUniverse
import com.example.domain.model.NseSector
import com.example.domain.model.SignalAction
import com.example.domain.model.StockFilterType
import com.example.domain.model.StockQuote
import com.example.domain.model.StockTechnicals
import com.example.ui.viewmodel.MarketTerminalViewModel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class Phase57UpstoxRestBreadthScannerTest {

    @Test
    fun `upstox rest json parser extracts colon-keyed entries matched by instrument_token`() {
        val sampleJson = """
            {
              "status": "success",
              "data": {
                "NSE_EQ:RELIANCE": {
                  "instrument_token": "NSE_EQ|INE002A01018",
                  "symbol": "RELIANCE",
                  "last_price": 2950.50,
                  "volume": 5432100,
                  "average_price": 2942.10,
                  "net_change": 45.50,
                  "oi": 0,
                  "timestamp": "2026-12-04T11:15:30+05:30",
                  "last_trade_time": "1796363130000",
                  "ohlc": {
                    "open": 2910.00,
                    "high": 2962.00,
                    "low": 2905.00,
                    "close": 2905.00
                  }
                },
                "NSE_INDEX:Nifty 50": {
                  "instrument_token": "NSE_INDEX|Nifty 50",
                  "symbol": "Nifty 50",
                  "last_price": 24820.25,
                  "volume": 0,
                  "net_change": 120.25,
                  "timestamp": "2026-12-04T11:15:31+05:30",
                  "ohlc": {
                    "open": 24720.0,
                    "high": 24850.0,
                    "low": 24700.0,
                    "close": 24700.0
                  }
                }
              }
            }
        """.trimIndent()

        val parsed = UpstoxMarketQuoteClient.parseFullQuotesJson(
            json = sampleJson,
            requestedKeys = listOf("NSE_EQ|INE002A01018", "NSE_INDEX|Nifty 50"),
            fetchedAtMs = 1_796_363_135_000L
        )

        assertEquals(2, parsed.size)
        val rel = parsed["NSE_EQ|INE002A01018"]!!
        assertEquals("RELIANCE", rel.tradingSymbol)
        assertEquals(2950.50, rel.lastPrice, 0.001)
        assertEquals(2905.00, rel.previousClose, 0.001)
        assertEquals(45.50, rel.netChange, 0.001)
        assertEquals(5432100L, rel.volume)
        assertTrue(rel.changePercent > 1.5)
        assertTrue(rel.feedTimestampMs > 0L)

        val nifty = parsed["NSE_INDEX|Nifty 50"]!!
        assertEquals(24820.25, nifty.lastPrice, 0.001)
        assertEquals(24700.0, nifty.previousClose, 0.001)
    }

    @Test
    fun `upstox rest client splits 1250 keys into batches of max 500 keys`() = runBlocking {
        val batchSizes = mutableListOf<Int>()
        val client = UpstoxMarketQuoteClient(
            cooldownMs = 0L,
            interBatchSpacingMs = 0L,
            sleeper = {},
            httpExecutor = { url, _ ->
                val rawParam = url.substringAfter("instrument_key=")
                val decoded = java.net.URLDecoder.decode(rawParam, "UTF-8")
                val keys = decoded.split(",").filter { it.isNotBlank() }
                batchSizes.add(keys.size)
                UpstoxRestHttpResponse(200, """{"status":"success","data":{}}""")
            }
        )

        val keys = (1..1250).map { "NSE_EQ|INE${it.toString().padStart(9, '0')}" }
        val result = client.fetchFullQuotes(keys, overrideToken = "secret-test-token-value")

        assertEquals(3, result.batchCount)
        assertEquals(3, result.succeededBatches)
        assertEquals(0, result.failedBatches)
        assertEquals(listOf(500, 500, 250), batchSizes)
        assertTrue(batchSizes.all { it <= UpstoxMarketQuoteClient.OFFICIAL_MAX_KEYS_PER_REQUEST })
    }

    @Test
    fun `partial batch failure preserves successful batch quotes and sets partialFailure flag`() = runBlocking {
        var callCount = 0
        val client = UpstoxMarketQuoteClient(
            maxKeysPerRequest = 2,
            cooldownMs = 0L,
            maxRetries = 0,
            interBatchSpacingMs = 0L,
            sleeper = {},
            httpExecutor = { _, _ ->
                callCount++
                if (callCount == 1) {
                    UpstoxRestHttpResponse(
                        200,
                        """
                        {
                          "status":"success",
                          "data":{
                            "NSE_EQ:TCS":{
                              "instrument_token":"NSE_EQ|INE467B01029",
                              "symbol":"TCS",
                              "last_price":4120.0,
                              "volume":1200000,
                              "net_change":20.0,
                              "timestamp":"1796363130000",
                              "ohlc":{"open":4100.0,"high":4130.0,"low":4090.0,"close":4100.0}
                            }
                          }
                        }
                        """.trimIndent()
                    )
                } else {
                    throw IOException("Simulated timeout on batch 2")
                }
            }
        )

        val res = client.fetchFullQuotes(
            listOf("NSE_EQ|INE467B01029", "NSE_EQ|INE002A01018", "NSE_EQ|INE009A01021"),
            overrideToken = "dummy-bearer-token"
        )

        assertEquals(2, res.batchCount)
        assertEquals(1, res.succeededBatches)
        assertEquals(1, res.failedBatches)
        assertTrue(res.partialFailure)
        assertEquals(1, res.quotesByKey.size)
        assertEquals(4120.0, res.quotesByKey["NSE_EQ|INE467B01029"]?.lastPrice ?: 0.0, 0.01)
    }

    @Test
    fun `http 429 triggers exponential backoff and http 401 stops immediately without exposing token`() = runBlocking {
        val secretToken = "SUPER_SECRET_UPSTOX_JWT_999"
        val sleepDurations = mutableListOf<Long>()
        var attempts429 = 0
        val rateClient = UpstoxMarketQuoteClient(
            cooldownMs = 0L,
            maxRetries = 2,
            retryBackoffBaseMs = 500L,
            sleeper = { ms -> sleepDurations.add(ms) },
            httpExecutor = { _, _ ->
                attempts429++
                if (attempts429 <= 2) {
                    UpstoxRestHttpResponse(429, """{"status":"error"}""")
                } else {
                    UpstoxRestHttpResponse(
                        200,
                        """{"status":"success","data":{"NSE_EQ:INFY":{"instrument_token":"NSE_EQ|INE009A01021","symbol":"INFY","last_price":1850.0,"volume":500000,"timestamp":"1796363130000","ohlc":{"open":1840.0,"high":1855.0,"low":1835.0,"close":1840.0}}}}"""
                    )
                }
            }
        )
        val res429 = rateClient.fetchFullQuotes(listOf("NSE_EQ|INE009A01021"), overrideToken = secretToken)
        assertEquals(3, attempts429)
        assertTrue(res429.rateLimited)
        assertEquals(listOf(1000L, 2000L), sleepDurations)
        assertEquals(1850.0, res429.quotesByKey["NSE_EQ|INE009A01021"]?.lastPrice ?: 0.0, 0.01)

        var attempts401 = 0
        val authClient = UpstoxMarketQuoteClient(
            cooldownMs = 0L,
            maxRetries = 2,
            sleeper = {},
            httpExecutor = { _, _ ->
                attempts401++
                UpstoxRestHttpResponse(401, """{"status":"error"}""")
            }
        )
        val res401 = authClient.fetchFullQuotes(
            listOf("NSE_EQ|INE009A01021", "NSE_EQ|INE002A01018"),
            overrideToken = secretToken
        )
        assertEquals(1, attempts401)
        assertTrue(res401.authFailed)
        assertFalse((res401.errorMessage ?: "").contains(secretToken))
    }

    @Test
    fun `rest snapshot status classifies REST_SNAPSHOT, STALE, and EOD cleanly and never returns LIVE`() {
        val now = 1_796_363_200_000L
        assertEquals(
            DataStatus.REST_SNAPSHOT,
            UpstoxMarketQuoteClient.classifyRestSnapshotStatus(now - 30_000L, now, isExchangeOpen = true)
        )
        assertEquals(
            DataStatus.STALE,
            UpstoxMarketQuoteClient.classifyRestSnapshotStatus(now - 300_000L, now, isExchangeOpen = true)
        )
        assertEquals(
            DataStatus.EOD,
            UpstoxMarketQuoteClient.classifyRestSnapshotStatus(now - 30_000L, now, isExchangeOpen = false)
        )
        assertNotEquals(
            DataStatus.LIVE,
            UpstoxMarketQuoteClient.classifyRestSnapshotStatus(now, now, isExchangeOpen = true)
        )
    }

    @Test
    fun `live websocket UPSTOX V3 quote is never overwritten or downgraded by REST snapshot`() {
        val now = 1_796_363_200_000L
        val wsStock = StockQuote(
            symbol = "RELIANCE.NS",
            shortSymbol = "RELIANCE",
            name = "Reliance Industries",
            primarySector = NseSector.NIFTY_ENERGY,
            sectors = setOf(NseSector.NIFTY_ENERGY),
            price = 2975.0,
            previousClose = 2900.0,
            change = 75.0,
            changePercent = 2.58,
            volume = 7_500_000L,
            dayHigh = 2980.0,
            dayLow = 2910.0,
            technicals = StockTechnicals(null, null, null, null, null, null, null, null),
            dataStatus = DataStatus.LIVE,
            source = "UPSTOX V3",
            lastUpdatedEpochMs = now - 2_000L
        )
        val restQuote = UpstoxRestQuote(
            instrumentKey = "NSE_EQ|INE002A01018",
            tradingSymbol = "RELIANCE",
            lastPrice = 2960.0,
            openPrice = 2910.0,
            highPrice = 2965.0,
            lowPrice = 2905.0,
            previousClose = 2900.0,
            netChange = 60.0,
            changePercent = 2.07,
            volume = 7_000_000L,
            feedTimestampMs = now,
            fetchedAtMs = now
        )

        val mergedStocks = MarketTerminalViewModel.mergeUpstoxRestQuotesIntoStocks(
            existingStocks = mapOf("RELIANCE.NS" to wsStock),
            restQuotes = mapOf("NSE_EQ|INE002A01018" to restQuote),
            keyToAppSymbol = mapOf("NSE_EQ|INE002A01018" to "RELIANCE.NS"),
            isExchangeOpen = true,
            nowMs = now
        )

        assertEquals(DataStatus.LIVE, mergedStocks["RELIANCE.NS"]?.dataStatus)
        assertEquals("UPSTOX V3", mergedStocks["RELIANCE.NS"]?.source)
        assertEquals(2975.0, mergedStocks["RELIANCE.NS"]?.price ?: 0.0, 0.001)

        val wsIndex = IndexQuote(
            symbol = "^NSEI",
            nameEn = "Nifty 50",
            nameHi = "निफ्टी 50",
            price = 24910.0,
            change = 210.0,
            changePercent = 0.85,
            previousClose = 24700.0,
            dayHigh = 24920.0,
            dayLow = 24750.0,
            dataStatus = DataStatus.LIVE,
            source = "UPSTOX V3",
            lastUpdatedEpochMs = now - 1_000L
        )
        val restIndex = restQuote.copy(instrumentKey = "NSE_INDEX|Nifty 50", tradingSymbol = "Nifty 50", lastPrice = 24880.0)
        val mergedIndices = MarketTerminalViewModel.mergeUpstoxRestQuotesIntoIndices(
            existingIndices = mapOf("^NSEI" to wsIndex),
            restQuotes = mapOf("NSE_INDEX|Nifty 50" to restIndex),
            isExchangeOpen = true,
            nowMs = now
        )
        assertEquals(DataStatus.LIVE, mergedIndices["^NSEI"]?.dataStatus)
        assertEquals(24910.0, mergedIndices["^NSEI"]?.price ?: 0.0, 0.001)
    }

    @Test
    fun `out-of-order older REST snapshot never overwrites newer REST quote`() {
        val now = 1_796_363_200_000L
        val newerQuote = StockQuote(
            symbol = "TCS.NS",
            shortSymbol = "TCS",
            name = "Tata Consultancy Services",
            primarySector = NseSector.NIFTY_IT,
            sectors = setOf(NseSector.NIFTY_IT),
            price = 4150.0,
            previousClose = 4100.0,
            change = 50.0,
            changePercent = 1.22,
            volume = 2_000_000L,
            dayHigh = 4160.0,
            dayLow = 4095.0,
            technicals = StockTechnicals(null, null, null, null, null, null, null, null),
            dataStatus = DataStatus.REST_SNAPSHOT,
            source = "UPSTOX REST",
            lastUpdatedEpochMs = now - 10_000L
        )
        val olderRest = UpstoxRestQuote(
            instrumentKey = "NSE_EQ|INE467B01029",
            tradingSymbol = "TCS",
            lastPrice = 4110.0,
            openPrice = 4100.0,
            highPrice = 4125.0,
            lowPrice = 4090.0,
            previousClose = 4100.0,
            netChange = 10.0,
            changePercent = 0.24,
            volume = 1_500_000L,
            feedTimestampMs = now - 60_000L,
            fetchedAtMs = now
        )

        val merged = MarketTerminalViewModel.mergeUpstoxRestQuotesIntoStocks(
            existingStocks = mapOf("TCS.NS" to newerQuote),
            restQuotes = mapOf("NSE_EQ|INE467B01029" to olderRest),
            keyToAppSymbol = mapOf("NSE_EQ|INE467B01029" to "TCS.NS"),
            isExchangeOpen = true,
            nowMs = now
        )

        assertEquals(4150.0, merged["TCS.NS"]?.price ?: 0.0, 0.001)
        assertEquals(now - 10_000L, merged["TCS.NS"]?.lastUpdatedEpochMs)
    }

    @Test
    fun `breadth computes coverage percentage and missingCount accurately and incomplete breadth is never LIVE`() {
        val now = 1_796_363_200_000L
        val niftySymbols = NseUniverseRegistry.symbolsForUniverse(MarketUniverse.NIFTY_50)
        // Populate only 30 of 50 with LIVE status -> incomplete breadth MUST NOT be labeled LIVE
        val partialLiveQuotes = niftySymbols.take(30).associateWith { sym ->
            buildQuote(sym, changePct = 1.2, status = DataStatus.LIVE, source = "UPSTOX V3", ts = now)
        }

        val breadth = MarketAnalyticsEngine.computeUniverseBreadth(
            universe = MarketUniverse.NIFTY_50,
            deduplicatedQuotes = partialLiveQuotes,
            indexQuotes = emptyMap(),
            nowEpochMs = now
        )
        assertEquals(30, breadth.trackedCount)
        assertEquals(50, breadth.officialCount)
        assertEquals(20, breadth.missingCount)
        assertEquals(60.0, breadth.coveragePct, 0.01)
        assertFalse(breadth.isCompleteCoverage)
        assertNotEquals(DataStatus.LIVE, breadth.dataStatus)

        // Full 50/50 REST_SNAPSHOT breadth -> MUST be REST_SNAPSHOT, never LIVE
        val fullRestQuotes = niftySymbols.associateWith { sym ->
            buildQuote(sym, changePct = 0.8, status = DataStatus.REST_SNAPSHOT, source = "UPSTOX REST", ts = now)
        }
        val fullRestBreadth = MarketAnalyticsEngine.computeUniverseBreadth(
            universe = MarketUniverse.NIFTY_50,
            deduplicatedQuotes = fullRestQuotes,
            indexQuotes = emptyMap(),
            nowEpochMs = now
        )
        assertEquals(50, fullRestBreadth.trackedCount)
        assertEquals(0, fullRestBreadth.missingCount)
        assertEquals(DataStatus.REST_SNAPSHOT, fullRestBreadth.dataStatus)

        val detailed = AdvancedTradingEngine.computeDetailedUniverseBreadth(MarketUniverse.NIFTY_50, partialLiveQuotes)
        assertEquals(30, detailed.totalTracked)
        assertEquals(20, detailed.missingCount)
        assertNotEquals(DataStatus.LIVE, detailed.dataStatus)
    }

    @Test
    fun `missing and unavailable stocks are never counted as unchanged in breadth calculation`() {
        val now = 1_796_363_200_000L
        val bankSymbols = NseUniverseRegistry.symbolsForUniverse(MarketUniverse.BANK_NIFTY)
        val quotes = LinkedHashMap<String, StockQuote>()
        // 5 advancing, 3 declining, 4 UNAVAILABLE / missing
        bankSymbols.take(5).forEach { quotes[it] = buildQuote(it, 1.5, DataStatus.REST_SNAPSHOT, "UPSTOX REST", now) }
        bankSymbols.drop(5).take(3).forEach { quotes[it] = buildQuote(it, -1.1, DataStatus.REST_SNAPSHOT, "UPSTOX REST", now) }
        bankSymbols.drop(8).take(2).forEach {
            quotes[it] = buildQuote(it, 0.0, DataStatus.UNAVAILABLE, "UPSTOX REST", 0L, price = 0.0)
        }

        val breadth = MarketAnalyticsEngine.computeUniverseBreadth(MarketUniverse.BANK_NIFTY, quotes, emptyMap(), nowEpochMs = now)
        assertEquals(8, breadth.trackedCount)
        assertEquals(5, breadth.advancing)
        assertEquals(3, breadth.declining)
        assertEquals(0, breadth.unchanged)
        assertEquals(breadth.officialCount - 8, breadth.missingCount)
    }

    @Test
    fun `stock filters exclude unavailable and zero-price stocks from gainers losers and volume`() {
        val now = 1_796_363_200_000L
        val validGainer = buildQuote("RELIANCE.NS", 3.5, DataStatus.REST_SNAPSHOT, "UPSTOX REST", now, price = 2950.0, volume = 5_000_000L)
        val validLoser = buildQuote("TCS.NS", -2.1, DataStatus.REST_SNAPSHOT, "UPSTOX REST", now, price = 4100.0, volume = 2_000_000L)
        val unavailable = buildQuote("INFY.NS", 9.9, DataStatus.UNAVAILABLE, "NONE", 0L, price = 0.0, volume = 99_000_000L)

        val list = listOf(validGainer, validLoser, unavailable)
        val gainers = MarketAnalyticsEngine.filterStocks(list, StockFilterType.TOP_20_GAINERS)
        val losers = MarketAnalyticsEngine.filterStocks(list, StockFilterType.TOP_20_LOSERS)
        val highestVol = MarketAnalyticsEngine.filterStocks(list, StockFilterType.HIGHEST_VOLUME)

        assertEquals(listOf("RELIANCE.NS", "TCS.NS"), gainers.map { it.symbol })
        assertEquals(listOf("TCS.NS", "RELIANCE.NS"), losers.map { it.symbol })
        assertEquals(listOf("RELIANCE.NS", "TCS.NS"), highestVol.map { it.symbol })
    }

    @Test
    fun `missing technical indicators and non-LIVE REST snapshots are cleanly suppressed or blocked without fabrication`() {
        val now = 1_796_363_200_000L
        val noIndicatorsRest = buildQuote("RELIANCE.NS", 3.5, DataStatus.REST_SNAPSHOT, "UPSTOX REST", now, withCompleteTech = false)
        val completeRest = buildQuote("TCS.NS", 3.1, DataStatus.REST_SNAPSHOT, "UPSTOX REST", now, withCompleteTech = true)

        // Technical filter suppresses stocks lacking VWAP/RSI without fabricating values
        assertTrue(MarketAnalyticsEngine.filterStocks(listOf(noIndicatorsRest), StockFilterType.STRONG_BULLISH).isEmpty())

        // Intraday signal policy blocks actionable BUY/SELL on REST_SNAPSHOT
        val validateRest = MarketSessionEngine.validateIntradayData(DataStatus.REST_SNAPSHOT, now, now)
        assertFalse(validateRest.isValid)
        assertEquals(MarketSessionEngine.DataFreshnessFailure.REST_SNAPSHOT, validateRest.failure)

        val breadth = MarketAnalyticsEngine.computeUniverseBreadth(MarketUniverse.NIFTY_50, mapOf("TCS.NS" to completeRest), emptyMap(), nowEpochMs = now)
        val assess = MarketAnalyticsEngine.assessMarketStrengthAndDivergence(0.8, breadth)
        val sectors = MarketAnalyticsEngine.computeSectorScanner(mapOf("TCS.NS" to completeRest), nowEpochMs = now).associateBy { it.sector }

        val signals = MarketAnalyticsEngine.generateIntradaySignals(listOf(noIndicatorsRest, completeRest), assess, sectors, now)
        assertEquals(1, signals.size)
        assertEquals(SignalAction.WAIT, signals.first().action)

        val setups = AdvancedMarketScannerEngine.scanIntraday(listOf(noIndicatorsRest, completeRest), nowEpochMs = now)
        assertTrue(setups.all { it.bias == SetupBias.WAIT })

        // Breakout scanner also blocks REST_SNAPSHOT (LIVE <=15m required)
        assertTrue(IntradaySuiteEngine.scanBreakoutsAndBreakdowns(listOf(completeRest), nowEpochMs = now).isEmpty())
    }

    @Test
    fun `syncUpstoxStocksStatus ages REST snapshots to STALE while preserving WS DELAYED contract`() {
        val now = 1_796_363_200_000L // Friday 2026-12-04 11:16:40 IST (NSE open)
        val oldRest = buildQuote("RELIANCE.NS", 1.1, DataStatus.REST_SNAPSHOT, "UPSTOX REST", now - 250_000L)
        val oldWs = buildQuote("TCS.NS", 0.9, DataStatus.LIVE, "UPSTOX V3", now - 60_000L)

        val synced = MarketTerminalViewModel.syncUpstoxStocksStatus(
            stocks = mapOf("RELIANCE.NS" to oldRest, "TCS.NS" to oldWs),
            connState = UpstoxConnectionState.LIVE,
            nowMs = now
        )
        assertEquals(DataStatus.STALE, synced["RELIANCE.NS"]?.dataStatus)
        assertEquals(DataStatus.DELAYED, synced["TCS.NS"]?.dataStatus)
    }

    private fun buildQuote(
        symbol: String,
        changePct: Double,
        status: DataStatus,
        source: String,
        ts: Long,
        price: Double = 1000.0 * (1.0 + changePct / 100.0),
        volume: Long = 1_000_000L,
        withCompleteTech: Boolean = false
    ): StockQuote {
        val meta = NseUniverseRegistry.bySymbol[symbol]
        val tech = if (withCompleteTech) {
            StockTechnicals(
                vwap = price * 0.99,
                ema9 = price * 0.995,
                ema21 = price * 0.985,
                rsi14 = 64.0,
                macdLine = 4.2,
                macdSignal = 2.5,
                macdHistogram = 1.7,
                relativeVolume = 1.8
            )
        } else {
            StockTechnicals(null, null, null, null, null, null, null, null)
        }
        return StockQuote(
            symbol = symbol,
            shortSymbol = meta?.shortSymbol ?: symbol.removeSuffix(".NS"),
            name = meta?.name ?: symbol,
            primarySector = meta?.primarySector ?: NseSector.NIFTY_IT,
            sectors = meta?.sectors ?: setOf(NseSector.NIFTY_IT),
            price = price,
            previousClose = 1000.0,
            change = price - 1000.0,
            changePercent = changePct,
            volume = volume,
            dayHigh = price * 1.01,
            dayLow = price * 0.99,
            technicals = tech,
            dataStatus = status,
            source = source,
            lastUpdatedEpochMs = ts
        )
    }
}
