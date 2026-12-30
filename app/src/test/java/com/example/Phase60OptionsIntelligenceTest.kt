package com.example

import com.example.data.remote.upstox.AggregatedTimeframeSnapshot
import com.example.data.remote.upstox.AggregatedUpstoxCandle
import com.example.data.remote.upstox.CandleOrigin
import com.example.data.remote.upstox.CandleSeriesStatus
import com.example.data.remote.upstox.InMemoryUpstoxTokenStorage
import com.example.data.remote.upstox.UpstoxOptionApiStatus
import com.example.data.remote.upstox.UpstoxOptionChainClient
import com.example.data.remote.upstox.UpstoxOptionChainResult
import com.example.data.remote.upstox.UpstoxOptionLegData
import com.example.data.remote.upstox.UpstoxOptionStrikeEntry
import com.example.data.remote.upstox.toDerivativesChainSnapshot
import com.example.domain.engine.AdvancedOptionsIntelligenceEngine
import com.example.domain.engine.NiftyBankNiftyOptionsEngine
import com.example.domain.engine.TradeQualityClassification
import com.example.domain.engine.TradeQualityScoreEngine
import com.example.domain.model.DataStatus
import com.example.domain.model.OptionBuildupType
import com.example.domain.model.OptionMarketDirection
import com.example.domain.model.OptionSetupAction
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.atomic.AtomicInteger

class Phase60OptionsIntelligenceTest {

    // Clean weekday open-market IST timestamp: Friday 2026-12-04 11:30:00 IST
    private val openMarketMs: Long = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("Asia/Kolkata")
    }.parse("2026-12-04 11:30:00")!!.time

    private fun buildMockClient(handler: (String) -> Pair<Int, String>): OkHttpClient {
        return OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                val (code, body) = handler(req.url.toString())
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message(if (code == 200) "OK" else "ERR")
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            })
            .build()
    }

    private fun makeTrendingSpotSnapshot(
        instrumentKey: String,
        tfMinutes: Int,
        startPrice: Double,
        stepPerBar: Double,
        count: Int = 35
    ): AggregatedTimeframeSnapshot {
        val intervalMs = tfMinutes * 60_000L
        val baseStart = openMarketMs - (count + 1) * intervalMs
        val candles = (0 until count).map { i ->
            val close = startPrice + i * stepPerBar
            val prev = if (i == 0) startPrice else close - stepPerBar
            val start = baseStart + i * intervalMs
            AggregatedUpstoxCandle(
                instrumentKey = instrumentKey,
                timeframeMinutes = tfMinutes,
                bucketStartEpochMs = start,
                bucketEndEpochMs = start + intervalMs,
                open = prev,
                high = maxOf(prev, close) + 4.0,
                low = minOf(prev, close) - 4.0,
                close = close,
                volume = 10_000L,
                tickCount = 5,
                lastTickTimestampEpochMs = start + intervalMs - 1_000L,
                isClosed = true,
                isIncomplete = false,
                origin = CandleOrigin.LOCALLY_AGGREGATED_UPSTOX_TICKS
            )
        }
        return AggregatedTimeframeSnapshot(
            instrumentKey = instrumentKey,
            timeframeMinutes = tfMinutes,
            completedCandles = candles,
            formingCandle = null,
            status = CandleSeriesStatus.LIVE_COMPLETE,
            hasIncompleteCandlesInRecentWindow = false,
            hasMissingIntervalsInRecentWindow = false,
            lastTickTimestampEpochMs = candles.last().lastTickTimestampEpochMs,
            origin = CandleOrigin.LOCALLY_AGGREGATED_UPSTOX_TICKS
        )
    }

    @Test
    fun `upstox v2 contract and chain client parses strikes greeks and preserves missing prev_oi as null`() = runBlocking {
        val tokenStorage = InMemoryUpstoxTokenStorage("test-token-options")
        val client = UpstoxOptionChainClient(
            tokenStorage = tokenStorage,
            okHttpClient = buildMockClient { url ->
                if (url.contains("/v2/option/contract")) {
                    200 to """
                        {
                          "status": "success",
                          "data": [
                            {
                              "instrument_key": "NSE_FO|43101",
                              "exchange": "NSE",
                              "trading_symbol": "NIFTY26DEC24500CE",
                              "underlying_key": "NSE_INDEX|Nifty 50",
                              "expiry": "2026-12-10",
                              "strike_price": 24500.0,
                              "instrument_type": "CE",
                              "lot_size": 75,
                              "tick_size": 0.05
                            }
                          ]
                        }
                    """.trimIndent()
                } else {
                    200 to """
                        {
                          "status": "success",
                          "data": [
                            {
                              "expiry": "2026-12-10",
                              "pcr": 1.32,
                              "strike_price": 24500.0,
                              "underlying_key": "NSE_INDEX|Nifty 50",
                              "underlying_spot_price": 24510.25,
                              "call_options": {
                                "instrument_key": "NSE_FO|43101",
                                "market_data": {
                                  "ltp": 145.5,
                                  "volume": 250000,
                                  "oi": 4500000,
                                  "close_price": 130.0,
                                  "bid_price": 145.1,
                                  "bid_qty": 150,
                                  "ask_price": 145.8,
                                  "ask_qty": 225,
                                  "prev_oi": 4800000
                                },
                                "option_greeks": {
                                  "delta": 0.52,
                                  "gamma": 0.0012,
                                  "theta": -14.5,
                                  "vega": 11.2,
                                  "iv": 13.4
                                }
                              },
                              "put_options": {
                                "instrument_key": "NSE_FO|43102",
                                "market_data": {
                                  "ltp": 122.0,
                                  "volume": 310000,
                                  "oi": 5940000,
                                  "close_price": 140.0,
                                  "bid_price": 121.6,
                                  "bid_qty": 300,
                                  "ask_price": 122.4,
                                  "ask_qty": 300
                                },
                                "option_greeks": {
                                  "delta": -0.48,
                                  "gamma": 0.0012,
                                  "theta": -13.8,
                                  "vega": 11.1,
                                  "iv": 13.8
                                }
                              }
                            }
                          ]
                        }
                    """.trimIndent()
                }
            },
            nowProviderMs = { openMarketMs },
            backoffDelayFn = {}
        )

        val chain = client.fetchOptionChain("NSE_INDEX|Nifty 50")
        assertEquals(UpstoxOptionApiStatus.SUCCESS, chain.apiStatus)
        assertEquals("2026-12-10", chain.expiryDate)
        assertEquals(75, chain.lotSize)
        assertEquals(1, chain.strikes.size)

        val row = chain.strikes.first()
        val ce = row.callOption!!
        val pe = row.putOption!!
        assertEquals("NSE_FO|43101", ce.instrumentKey)
        assertEquals(-300_000L, ce.changeInOi)
        assertEquals(0.52, ce.delta!!, 0.001)
        assertEquals(13.4, ce.iv!!, 0.001)
        // Put option omitted prev_oi: must stay null rather than conflating missing prev_oi with 0!
        assertNull(pe.prevOi)
        assertNull(pe.changeInOi)
    }

    @Test
    fun `option chain client handles 401 immediately and retries 429 with backoff`() = runBlocking {
        val tokenStorage = InMemoryUpstoxTokenStorage("test-token-options")
        val calls401 = AtomicInteger(0)
        val c401 = UpstoxOptionChainClient(
            tokenStorage = tokenStorage,
            okHttpClient = buildMockClient {
                calls401.incrementAndGet()
                401 to """{"status":"error"}"""
            },
            nowProviderMs = { openMarketMs },
            backoffDelayFn = {}
        )
        val r401 = c401.fetchOptionChain("NSE_INDEX|Nifty 50")
        assertEquals(UpstoxOptionApiStatus.UNAUTHORIZED, r401.apiStatus)
        assertTrue(r401.authFailed)
        assertEquals(1, calls401.get())

        val calls429 = AtomicInteger(0)
        val c429 = UpstoxOptionChainClient(
            tokenStorage = tokenStorage,
            okHttpClient = buildMockClient { url ->
                val n = calls429.incrementAndGet()
                if (n == 1) {
                    429 to """{"status":"error"}"""
                } else {
                    200 to """{"status":"success","data":[{"instrument_key":"NSE_FO|1","expiry":"2026-12-10","strike_price":24500,"lot_size":75}]}"""
                }
            },
            nowProviderMs = { openMarketMs },
            backoffDelayFn = {}
        )
        val contractsRes = c429.fetchOptionContracts("NSE_INDEX|Nifty 50")
        assertEquals(UpstoxOptionApiStatus.SUCCESS, contractsRes.apiStatus)
        assertEquals(2, calls429.get())
    }

    @Test
    fun `high PCR alone without underlying 15m and 3m alignment never triggers BUY_CE_CANDIDATE`() {
        val strikes = listOf(
            UpstoxOptionStrikeEntry(
                strikePrice = 24500.0,
                expiry = "2026-12-10",
                underlyingKey = "NSE_INDEX|Nifty 50",
                underlyingSpotPrice = 24505.0,
                pcr = 1.65,
                callOption = UpstoxOptionLegData(
                    instrumentKey = "NSE_FO|43101",
                    ltp = 140.0,
                    closePrice = 135.0,
                    priceChange = 5.0,
                    volume = 100_000L,
                    oi = 3_000_000L,
                    prevOi = 3_200_000L,
                    changeInOi = -200_000L,
                    bidPrice = 139.5,
                    bidQty = 150L,
                    askPrice = 140.5,
                    askQty = 150L,
                    delta = 0.5,
                    gamma = 0.001,
                    theta = -12.0,
                    vega = 10.0,
                    iv = 13.5,
                    pop = 50.0
                ),
                putOption = UpstoxOptionLegData(
                    instrumentKey = "NSE_FO|43102",
                    ltp = 130.0,
                    closePrice = 145.0,
                    priceChange = -15.0,
                    volume = 150_000L,
                    oi = 5_000_000L,
                    prevOi = 4_500_000L,
                    changeInOi = 500_000L,
                    bidPrice = 129.5,
                    bidQty = 150L,
                    askPrice = 130.5,
                    askQty = 150L,
                    delta = -0.5,
                    gamma = 0.001,
                    theta = -12.0,
                    vega = 10.0,
                    iv = 13.8,
                    pop = 50.0
                )
            )
        )
        val chainRes = UpstoxOptionChainResult(
            instrumentKey = "NSE_INDEX|Nifty 50",
            expiryDate = "2026-12-10",
            availableExpiries = listOf("2026-12-10"),
            lotSize = 75,
            apiStatus = UpstoxOptionApiStatus.SUCCESS,
            strikes = strikes,
            underlyingSpotPrice = 24505.0,
            apiReportedPcr = 1.65,
            fetchedAtMs = openMarketMs - 5_000L
        )

        // Bearish / conflicting underlying spot trend despite high PCR 1.65
        val bear15m = makeTrendingSpotSnapshot("NSE_INDEX|Nifty 50", 15, 24650.0, -4.0)
        val bear3m = makeTrendingSpotSnapshot("NSE_INDEX|Nifty 50", 3, 24600.0, -2.5)

        val analysis = NiftyBankNiftyOptionsEngine.evaluateOptionsIntelligence(
            indexName = "NIFTY 50",
            instrumentKey = "NSE_INDEX|Nifty 50",
            chainResult = chainRes,
            spotPriceOverride = 24505.0,
            spotDataStatus = DataStatus.LIVE,
            snapshot15m = bear15m,
            snapshot3m = bear3m,
            nowEpochMs = openMarketMs
        )

        assertFalse(analysis.marketDirection == OptionMarketDirection.BULLISH_BIAS)
        assertEquals(OptionSetupAction.WAIT_NO_TRADE, analysis.setupAction)
    }

    @Test
    fun `aligned bullish NIFTY spot candles and fresh liquid chain produce BUY_CE_CANDIDATE with actual contract key and LTP`() {
        val strikes = listOf(24400.0, 24500.0, 24600.0).map { strike ->
            UpstoxOptionStrikeEntry(
                strikePrice = strike,
                expiry = "2026-12-10",
                underlyingKey = "NSE_INDEX|Nifty 50",
                underlyingSpotPrice = 24510.0,
                pcr = 1.38,
                callOption = UpstoxOptionLegData(
                    instrumentKey = "NSE_FO|CE_${strike.toInt()}",
                    ltp = 155.0 + (24500.0 - strike) * 0.5,
                    closePrice = 130.0 + (24500.0 - strike) * 0.5,
                    priceChange = 25.0,
                    volume = 180_000L,
                    oi = 3_200_000L,
                    prevOi = 3_500_000L,
                    changeInOi = -300_000L, // Short Covering
                    bidPrice = 154.5 + (24500.0 - strike) * 0.5,
                    bidQty = 300L,
                    askPrice = 155.5 + (24500.0 - strike) * 0.5,
                    askQty = 300L,
                    delta = 0.54,
                    gamma = 0.0012,
                    theta = -13.0,
                    vega = 11.0,
                    iv = 13.5,
                    pop = 52.0
                ),
                putOption = UpstoxOptionLegData(
                    instrumentKey = "NSE_FO|PE_${strike.toInt()}",
                    ltp = 118.0,
                    closePrice = 142.0,
                    priceChange = -24.0,
                    volume = 220_000L,
                    oi = 4_900_000L,
                    prevOi = 4_200_000L,
                    changeInOi = 700_000L, // Put Short Buildup
                    bidPrice = 117.5,
                    bidQty = 300L,
                    askPrice = 118.4,
                    askQty = 300L,
                    delta = -0.46,
                    gamma = 0.0012,
                    theta = -12.5,
                    vega = 10.8,
                    iv = 13.9,
                    pop = 48.0
                )
            )
        }
        val chainRes = UpstoxOptionChainResult(
            instrumentKey = "NSE_INDEX|Nifty 50",
            expiryDate = "2026-12-10",
            availableExpiries = listOf("2026-12-10"),
            lotSize = 75,
            apiStatus = UpstoxOptionApiStatus.SUCCESS,
            strikes = strikes,
            underlyingSpotPrice = 24510.0,
            apiReportedPcr = 1.38,
            fetchedAtMs = openMarketMs - 10_000L
        )
        val bull15m = makeTrendingSpotSnapshot("NSE_INDEX|Nifty 50", 15, 24350.0, 5.0)
        val bull3m = makeTrendingSpotSnapshot("NSE_INDEX|Nifty 50", 3, 24420.0, 3.0)

        val analysis = NiftyBankNiftyOptionsEngine.evaluateOptionsIntelligence(
            indexName = "NIFTY 50",
            instrumentKey = "NSE_INDEX|Nifty 50",
            chainResult = chainRes,
            spotPriceOverride = 24510.0,
            spotDataStatus = DataStatus.LIVE,
            snapshot15m = bull15m,
            snapshot3m = bull3m,
            nowEpochMs = openMarketMs
        )

        assertEquals(OptionMarketDirection.BULLISH_BIAS, analysis.marketDirection)
        assertEquals(OptionSetupAction.BUY_CE_CANDIDATE, analysis.setupAction)
        // BUG-01 requirement: option-chain source metadata must stay REST_SNAPSHOT, never relabeled LIVE
        assertEquals(DataStatus.REST_SNAPSHOT, analysis.dataStatus)
        assertEquals(DataStatus.REST_SNAPSHOT, analysis.diagnostics.dataStatus)
        assertEquals(DataStatus.LIVE, analysis.diagnostics.spotDataStatus)
        assertEquals(OptionBuildupType.SHORT_COVERING, analysis.dominantCeBuildup)
        assertEquals(OptionBuildupType.SHORT_BUILDUP, analysis.dominantPeBuildup)
        assertNotNull(analysis.recommendedCandidate)
        assertEquals("NSE_FO|CE_24500", analysis.recommendedCandidate?.instrumentKey)
        assertEquals(155.0, analysis.recommendedCandidate?.ltp ?: 0.0, 0.001)
        assertTrue(analysis.tradeQualityScore.totalScore >= 65)

        // Same chain on expiry day shows explicit Expiry Day Theta warning
        val expiryDayStr = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("Asia/Kolkata")
        }.format(Date(openMarketMs))
        val expiryRes = NiftyBankNiftyOptionsEngine.evaluateOptionsIntelligence(
            indexName = "NIFTY 50",
            instrumentKey = "NSE_INDEX|Nifty 50",
            chainResult = chainRes.copy(expiryDate = expiryDayStr),
            spotPriceOverride = 24510.0,
            spotDataStatus = DataStatus.LIVE,
            snapshot15m = bull15m,
            snapshot3m = bull3m,
            nowEpochMs = openMarketMs
        )
        assertTrue(expiryRes.isExpiryDay)
        assertNotNull(expiryRes.expiryThetaWarning)
    }

    @Test
    fun `unconfigured or closed feed safely falls back to WAIT_NO_TRADE with zero fabricated prices`() {
        val unavailable = NiftyBankNiftyOptionsEngine.evaluateOptionsIntelligence(
            indexName = "BANK NIFTY",
            instrumentKey = "NSE_INDEX|Nifty Bank",
            chainResult = null,
            spotPriceOverride = null,
            spotDataStatus = DataStatus.UNAVAILABLE,
            nowEpochMs = openMarketMs
        )
        assertEquals(OptionMarketDirection.NO_CLEAR_DIRECTION, unavailable.marketDirection)
        assertEquals(OptionSetupAction.WAIT_NO_TRADE, unavailable.setupAction)
        assertNull(unavailable.recommendedCandidate)
        assertNull(unavailable.pcr)
        assertTrue(unavailable.strikeRows.isEmpty())
    }

    @Test
    fun `BUG01 regression stale chain over 120s or non-LIVE spot forces zero score and WAIT_NO_TRADE`() {
        val strikes = listOf(24400.0, 24500.0, 24600.0).map { strike ->
            UpstoxOptionStrikeEntry(
                strikePrice = strike,
                expiry = "2026-12-10",
                underlyingKey = "NSE_INDEX|Nifty 50",
                underlyingSpotPrice = 24510.0,
                pcr = 1.38,
                callOption = UpstoxOptionLegData(
                    instrumentKey = "NSE_FO|CE_${strike.toInt()}",
                    ltp = 155.0,
                    closePrice = 130.0,
                    priceChange = 25.0,
                    volume = 180_000L,
                    oi = 3_200_000L,
                    prevOi = 3_500_000L,
                    changeInOi = -300_000L,
                    bidPrice = 154.5,
                    bidQty = 300L,
                    askPrice = 155.5,
                    askQty = 300L,
                    delta = 0.54,
                    gamma = 0.0012,
                    theta = -13.0,
                    vega = 11.0,
                    iv = 13.5,
                    pop = 52.0
                ),
                putOption = UpstoxOptionLegData(
                    instrumentKey = "NSE_FO|PE_${strike.toInt()}",
                    ltp = 118.0,
                    closePrice = 142.0,
                    priceChange = -24.0,
                    volume = 220_000L,
                    oi = 4_900_000L,
                    prevOi = 4_200_000L,
                    changeInOi = 700_000L,
                    bidPrice = 117.5,
                    bidQty = 300L,
                    askPrice = 118.4,
                    askQty = 300L,
                    delta = -0.46,
                    gamma = 0.0012,
                    theta = -12.5,
                    vega = 10.8,
                    iv = 13.9,
                    pop = 48.0
                )
            )
        }
        val bull15m = makeTrendingSpotSnapshot("NSE_INDEX|Nifty 50", 15, 24350.0, 5.0)
        val bull3m = makeTrendingSpotSnapshot("NSE_INDEX|Nifty 50", 3, 24420.0, 3.0)

        // 1. Option chain older than 120s (121s old) even with LIVE spot -> DELAYED + score 0 + WAIT_NO_TRADE
        val staleChain = UpstoxOptionChainResult(
            instrumentKey = "NSE_INDEX|Nifty 50",
            expiryDate = "2026-12-10",
            availableExpiries = listOf("2026-12-10"),
            lotSize = 75,
            apiStatus = UpstoxOptionApiStatus.SUCCESS,
            strikes = strikes,
            underlyingSpotPrice = 24510.0,
            apiReportedPcr = 1.38,
            fetchedAtMs = openMarketMs - 121_000L
        )
        val staleRes = NiftyBankNiftyOptionsEngine.evaluateOptionsIntelligence(
            indexName = "NIFTY 50",
            instrumentKey = "NSE_INDEX|Nifty 50",
            chainResult = staleChain,
            spotPriceOverride = 24510.0,
            spotDataStatus = DataStatus.LIVE,
            snapshot15m = bull15m,
            snapshot3m = bull3m,
            nowEpochMs = openMarketMs
        )
        assertEquals(DataStatus.DELAYED, staleRes.dataStatus)
        assertEquals(0, staleRes.tradeQualityScore.totalScore)
        assertEquals(OptionSetupAction.WAIT_NO_TRADE, staleRes.setupAction)

        // 2. Spot feed DELAYED (even with fresh 10s chain) -> REST_SNAPSHOT metadata preserved, score 0, WAIT_NO_TRADE
        val freshChain = staleChain.copy(fetchedAtMs = openMarketMs - 10_000L)
        val delayedSpotRes = NiftyBankNiftyOptionsEngine.evaluateOptionsIntelligence(
            indexName = "NIFTY 50",
            instrumentKey = "NSE_INDEX|Nifty 50",
            chainResult = freshChain,
            spotPriceOverride = 24510.0,
            spotDataStatus = DataStatus.DELAYED,
            snapshot15m = bull15m,
            snapshot3m = bull3m,
            nowEpochMs = openMarketMs
        )
        assertEquals(DataStatus.REST_SNAPSHOT, delayedSpotRes.dataStatus)
        assertEquals(0, delayedSpotRes.tradeQualityScore.totalScore)
        assertEquals(OptionSetupAction.WAIT_NO_TRADE, delayedSpotRes.setupAction)

        // 3. Default TradeQualityScoreEngine caller with REST_SNAPSHOT still zeroes out score
        val blockedRestScore = TradeQualityScoreEngine.calculateTradeQualityScore(
            isCeDirection = true,
            primaryTrend15m = com.example.domain.model.TimeframeTrend.BULLISH,
            isEmaAligned = true,
            isVwapAligned = true,
            pcr = 1.38,
            isOiBullishOrBearish = true,
            isVolumeAvailable = true,
            isVolumeAboveAvg = true,
            isAtSupportOrResistance = true,
            isConfirmedClose = true,
            isDataFresh = true,
            dataStatus = DataStatus.REST_SNAPSHOT
        )
        assertEquals(0, blockedRestScore.totalScore)
        assertEquals(TradeQualityClassification.AVOID_WAIT, blockedRestScore.classification)
    }

    @Test
    fun `BUG11A lowest strike per-strike pcr 290_04 never overrides complete chain-wide PCR`() = runBlocking {
        val tokenStorage = InMemoryUpstoxTokenStorage("test-token-pcr-1")
        val client = UpstoxOptionChainClient(
            tokenStorage = tokenStorage,
            okHttpClient = buildMockClient { url ->
                if (url.contains("/v2/option/contract")) {
                    200 to """
                        {
                          "status": "success",
                          "data": [
                            {
                              "instrument_key": "NSE_FO|43101",
                              "exchange": "NSE",
                              "trading_symbol": "NIFTY26DEC24500CE",
                              "underlying_key": "NSE_INDEX|Nifty 50",
                              "expiry": "2026-12-10",
                              "strike_price": 24500.0,
                              "instrument_type": "CE",
                              "lot_size": 75,
                              "tick_size": 0.05
                            }
                          ]
                        }
                    """.trimIndent()
                } else {
                    // Strike 24000 has extreme per-strike pcr=290.04, while strikes 24500 and 25000 make
                    // total valid Put OI = 2,900,400 + 4,000,000 + 2,500,000 = 9,400,400
                    // total valid Call OI = 10,000 + 3,000,000 + 3,600,000 = 6,610,000
                    // true chain-wide PCR = 9,400,400 / 6,610,000 ~= 1.422148
                    200 to """
                        {
                          "status": "success",
                          "data": [
                            {
                              "expiry": "2026-12-10",
                              "pcr": 290.04,
                              "strike_price": 24000.0,
                              "underlying_key": "NSE_INDEX|Nifty 50",
                              "underlying_spot_price": 24510.0,
                              "call_options": {
                                "instrument_key": "NSE_FO|CE_24000",
                                "market_data": { "ltp": 540.0, "volume": 12000, "oi": 10000, "close_price": 500.0, "bid_price": 539.0, "bid_qty": 75, "ask_price": 541.0, "ask_qty": 75 }
                              },
                              "put_options": {
                                "instrument_key": "NSE_FO|PE_24000",
                                "market_data": { "ltp": 12.0, "volume": 190000, "oi": 2900400, "close_price": 18.0, "bid_price": 11.8, "bid_qty": 150, "ask_price": 12.2, "ask_qty": 150 }
                              }
                            },
                            {
                              "expiry": "2026-12-10",
                              "pcr": 1.33,
                              "strike_price": 24500.0,
                              "underlying_key": "NSE_INDEX|Nifty 50",
                              "underlying_spot_price": 24510.0,
                              "call_options": {
                                "instrument_key": "NSE_FO|CE_24500",
                                "market_data": { "ltp": 155.0, "volume": 250000, "oi": 3000000, "close_price": 130.0, "bid_price": 154.5, "bid_qty": 300, "ask_price": 155.5, "ask_qty": 300, "prev_oi": 3300000 }
                              },
                              "put_options": {
                                "instrument_key": "NSE_FO|PE_24500",
                                "market_data": { "ltp": 118.0, "volume": 310000, "oi": 4000000, "close_price": 140.0, "bid_price": 117.6, "bid_qty": 300, "ask_price": 118.4, "ask_qty": 300, "prev_oi": 3500000 }
                              }
                            },
                            {
                              "expiry": "2026-12-10",
                              "pcr": 0.69,
                              "strike_price": 25000.0,
                              "underlying_key": "NSE_INDEX|Nifty 50",
                              "underlying_spot_price": 24510.0,
                              "call_options": {
                                "instrument_key": "NSE_FO|CE_25000",
                                "market_data": { "ltp": 25.0, "volume": 280000, "oi": 3600000, "close_price": 32.0, "bid_price": 24.8, "bid_qty": 300, "ask_price": 25.2, "ask_qty": 300 }
                              },
                              "put_options": {
                                "instrument_key": "NSE_FO|PE_25000",
                                "market_data": { "ltp": 495.0, "volume": 90000, "oi": 2500000, "close_price": 520.0, "bid_price": 494.0, "bid_qty": 150, "ask_price": 496.0, "ask_qty": 150 }
                              }
                            }
                          ]
                        }
                    """.trimIndent()
                }
            },
            nowProviderMs = { openMarketMs - 5_000L },
            backoffDelayFn = {}
        )

        val chain = client.fetchOptionChain("NSE_INDEX|Nifty 50")
        assertNull(chain.apiReportedPcr)

        val expectedPcr = (2_900_400.0 + 4_000_000.0 + 2_500_000.0) / (10_000.0 + 3_000_000.0 + 3_600_000.0)
        val snapshot = chain.toDerivativesChainSnapshot("NIFTY 50", openMarketMs)
        val snapPcr = requireNotNull(snapshot.pcr)
        assertEquals(expectedPcr, snapPcr, 1e-6)
        assertFalse(snapPcr > 10.0)

        // Verify engine propagation uses chain-wide PCR, never lowest-strike 290.04
        val bull15m = makeTrendingSpotSnapshot("NSE_INDEX|Nifty 50", 15, 24350.0, 5.0)
        val bull3m = makeTrendingSpotSnapshot("NSE_INDEX|Nifty 50", 3, 24420.0, 3.0)
        val analysis = NiftyBankNiftyOptionsEngine.evaluateOptionsIntelligence(
            indexName = "NIFTY 50",
            instrumentKey = "NSE_INDEX|Nifty 50",
            chainResult = chain,
            spotPriceOverride = 24510.0,
            spotDataStatus = DataStatus.LIVE,
            snapshot15m = bull15m,
            snapshot3m = bull3m,
            nowEpochMs = openMarketMs
        )
        assertNotNull(analysis.pcr)
        assertEquals(expectedPcr, analysis.pcr!!, 1e-6)
        assertEquals(OptionSetupAction.BUY_CE_CANDIDATE, analysis.setupAction)
    }

    @Test
    fun `BUG11A zero total Call OI or invalid OI returns null PCR even if per-strike or apiReportedPcr present`() {
        val zeroCeLeg = UpstoxOptionLegData("K1", 100.0, 95.0, 5.0, 1000L, 0L, null, null, null, null, null, null, null, null, null, null, null, null)
        val peLeg = UpstoxOptionLegData("K2", 100.0, 95.0, 5.0, 1000L, 500_000L, null, null, null, null, null, null, null, null, null, null, null, null)
        val zeroCallChain = UpstoxOptionChainResult(
            instrumentKey = "NSE_INDEX|Nifty 50",
            expiryDate = "2026-12-10",
            availableExpiries = listOf("2026-12-10"),
            lotSize = 75,
            apiStatus = UpstoxOptionApiStatus.SUCCESS,
            strikes = listOf(
                UpstoxOptionStrikeEntry(24400.0, "2026-12-10", "NSE_INDEX|Nifty 50", 24510.0, 290.04, zeroCeLeg, peLeg),
                UpstoxOptionStrikeEntry(24500.0, "2026-12-10", "NSE_INDEX|Nifty 50", 24510.0, 1.50, zeroCeLeg, peLeg)
            ),
            underlyingSpotPrice = 24510.0,
            apiReportedPcr = 290.04,
            fetchedAtMs = openMarketMs - 5_000L
        )
        val zeroCallSnap = zeroCallChain.toDerivativesChainSnapshot("NIFTY 50", openMarketMs)
        assertNull(zeroCallSnap.pcr)

        val missingCallChain = zeroCallChain.copy(
            strikes = listOf(
                UpstoxOptionStrikeEntry(24500.0, "2026-12-10", "NSE_INDEX|Nifty 50", 24510.0, 290.04, null, peLeg)
            )
        )
        assertNull(missingCallChain.toDerivativesChainSnapshot("NIFTY 50", openMarketMs).pcr)

        val negCeLeg = zeroCeLeg.copy(oi = -25L)
        val negChain = zeroCallChain.copy(
            strikes = listOf(
                UpstoxOptionStrikeEntry(24400.0, "2026-12-10", "NSE_INDEX|Nifty 50", 24510.0, 290.04, peLeg, peLeg),
                UpstoxOptionStrikeEntry(24500.0, "2026-12-10", "NSE_INDEX|Nifty 50", 24510.0, 1.50, negCeLeg, peLeg)
            )
        )
        assertNull(negChain.toDerivativesChainSnapshot("NIFTY 50", openMarketMs).pcr)
    }

    @Test
    fun `BUG11A genuine extreme chain-wide PCR from complete chain totals is preserved without artificial cap`() = runBlocking {
        val tokenStorage = InMemoryUpstoxTokenStorage("test-token-pcr-extreme")
        val client = UpstoxOptionChainClient(
            tokenStorage = tokenStorage,
            okHttpClient = buildMockClient { url ->
                if (url.contains("/v2/option/contract")) {
                    200 to """{"status":"success","data":[{"instrument_key":"NSE_FO|43101","expiry":"2026-12-10","strike_price":24500.0,"lot_size":75}]}"""
                } else {
                    // Complete chain total Put OI = 2,900,400 + 2,900,400 = 5,800,800
                    // Complete chain total Call OI = 10,000 + 10,000 = 20,000
                    // True chain-wide PCR = 290.04
                    200 to """
                        {
                          "status": "success",
                          "data": [
                            {
                              "expiry": "2026-12-10",
                              "strike_price": 24400.0,
                              "underlying_key": "NSE_INDEX|Nifty 50",
                              "underlying_spot_price": 24510.0,
                              "call_options": { "instrument_key": "NSE_FO|CE_24400", "market_data": { "ltp": 210.0, "oi": 10000 } },
                              "put_options": { "instrument_key": "NSE_FO|PE_24400", "market_data": { "ltp": 60.0, "oi": 2900400 } }
                            },
                            {
                              "expiry": "2026-12-10",
                              "strike_price": 24500.0,
                              "underlying_key": "NSE_INDEX|Nifty 50",
                              "underlying_spot_price": 24510.0,
                              "call_options": { "instrument_key": "NSE_FO|CE_24500", "market_data": { "ltp": 140.0, "oi": 10000 } },
                              "put_options": { "instrument_key": "NSE_FO|PE_24500", "market_data": { "ltp": 120.0, "oi": 2900400 } }
                            }
                          ]
                        }
                    """.trimIndent()
                }
            },
            nowProviderMs = { openMarketMs - 5_000L },
            backoffDelayFn = {}
        )
        val chain = client.fetchOptionChain("NSE_INDEX|Nifty 50")
        val snap = chain.toDerivativesChainSnapshot("NIFTY 50", openMarketMs)
        assertNotNull(snap.pcr)
        assertEquals(290.04, snap.pcr!!, 1e-6)
        assertEquals(290.04, AdvancedOptionsIntelligenceEngine.calculatePcr(snap.strikeRows)!!, 1e-6)
    }
}
