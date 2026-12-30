package com.example.data.remote

import com.example.data.local.UpstoxInstrumentEntity
import com.example.data.remote.upstox.InMemoryUpstoxTokenStorage
import com.example.data.remote.upstox.UpstoxFuturesOiClient
import com.example.data.remote.upstox.UpstoxMarketQuoteClient
import com.example.data.remote.upstox.UpstoxOptionApiStatus
import com.example.data.remote.upstox.UpstoxOptionChainClient
import com.example.data.remote.upstox.UpstoxRestHttpResponse
import com.example.domain.engine.MarketAnalyticsEngine
import com.example.domain.engine.MarketDecisionEngine
import com.example.domain.model.DataStatus
import com.example.domain.model.DerivativesChainSnapshot
import com.example.domain.model.MarketUniverse
import kotlinx.coroutines.runBlocking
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
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.atomic.AtomicInteger

class AllFifteenFactorsRepairTest {

    private fun istMs(dateTime: String): Long {
        return SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("Asia/Kolkata")
        }.parse(dateTime)!!.time
    }

    private fun mockHttpClient(handler: (String) -> Pair<Int, String>): OkHttpClient {
        return OkHttpClient.Builder()
            .addInterceptor { chain ->
                val (code, body) = handler(chain.request().url.toString())
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message(if (code in 200..299) "OK" else "ERR")
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()
    }

    private fun sampleNiftyFutEntity(expiryMs: Long): UpstoxInstrumentEntity = UpstoxInstrumentEntity(
        instrumentKey = "NSE_FO|NIFTY26DECFUT",
        tradingSymbol = "NIFTY26DECFUT",
        exchange = "NSE_FO",
        segment = "NSE_FO",
        instrumentType = "FUTIDX",
        isin = null,
        name = "NIFTY",
        expiry = expiryMs,
        strikePrice = 0.0,
        lastSyncedEpochMs = expiryMs - 86_400_000L
    )

    // ------------------------------------------------------------------
    // 1. Factor #6: UpstoxFuturesOiClient dynamic discovery & error codes
    // ------------------------------------------------------------------
    @Test
    fun `futures OI client resolves nearest contract parses OI and fails closed on missing token 401 403`() = runBlocking {
        val nowMs = istMs("2026-12-24 10:15")
        val expiryMs = istMs("2026-12-31 15:30")
        val contract = sampleNiftyFutEntity(expiryMs)

        // Missing token -> UNAVAILABLE
        val unconfigured = UpstoxFuturesOiClient(
            tokenStorage = InMemoryUpstoxTokenStorage(null),
            contractResolver = { contract },
            httpExecutor = { _, _ -> error("HTTP must not be called without token") },
            clock = { nowMs }
        ).fetchNearestNiftyFuturesOi()
        assertEquals(DataStatus.UNAVAILABLE, unconfigured.dataStatus)
        assertNull(unconfigured.futuresOi)
        assertTrue(unconfigured.errorMessage!!.contains("Token not configured"))

        // Valid REST response during open market -> REST_SNAPSHOT (never LIVE)
        val okClient = UpstoxFuturesOiClient(
            tokenStorage = InMemoryUpstoxTokenStorage("valid-token"),
            contractResolver = { contract },
            httpExecutor = { url, _ ->
                assertTrue(url.contains("NSE_FO%7CNIFTY26DECFUT"))
                UpstoxRestHttpResponse(
                    200,
                    """
                    {
                      "status": "success",
                      "data": {
                        "NSE_FO:NIFTY26DECFUT": {
                          "instrument_token": "NSE_FO|NIFTY26DECFUT",
                          "last_price": 24560.5,
                          "oi": 11000000,
                          "prev_oi": 10000000,
                          "timestamp": "2026-12-24T10:14:30+05:30"
                        }
                      }
                    }
                    """.trimIndent()
                )
            },
            clock = { nowMs }
        )
        val okRes = okClient.fetchNearestNiftyFuturesOi()
        assertEquals(DataStatus.REST_SNAPSHOT, okRes.dataStatus)
        assertEquals(11_000_000L, okRes.futuresOi)
        assertEquals(10_000_000L, okRes.previousOi)
        assertEquals(10.0, okRes.futuresOiChangePct!!, 0.001)
        assertEquals(24560.5, okRes.lastPrice!!, 0.001)

        // HTTP 401 vs 403 exact messages
        val r401 = UpstoxFuturesOiClient(
            tokenStorage = InMemoryUpstoxTokenStorage("expired"),
            contractResolver = { contract },
            httpExecutor = { _, _ -> UpstoxRestHttpResponse(401, "{}") },
            clock = { nowMs }
        ).fetchNearestNiftyFuturesOi()
        assertEquals(DataStatus.UNAVAILABLE, r401.dataStatus)
        assertTrue(r401.authFailed)
        assertTrue(r401.errorMessage!!.contains("HTTP 401"))

        val r403 = UpstoxFuturesOiClient(
            tokenStorage = InMemoryUpstoxTokenStorage("scoped"),
            contractResolver = { contract },
            httpExecutor = { _, _ -> UpstoxRestHttpResponse(403, "{}") },
            clock = { nowMs }
        ).fetchNearestNiftyFuturesOi()
        assertEquals(DataStatus.UNAVAILABLE, r403.dataStatus)
        assertTrue(r403.authFailed)
        assertTrue(r403.errorMessage!!.contains("HTTP 403"))
    }

    // ------------------------------------------------------------------
    // 2. Factors #7 & #8: IST 15:30 rollover + REST_SNAPSHOT/EOD display
    // ------------------------------------------------------------------
    @Test
    fun `option chain rolls over expiry after 15_30 IST and factors 6 to 8 show honest REST values while withheld`() = runBlocking {
        val afterCloseMs = istMs("2026-12-24 15:35")
        val beforeCloseMs = istMs("2026-12-24 15:25")
        val storage = InMemoryUpstoxTokenStorage("dummy-token")
        val payload = """
            {
              "status": "success",
              "data": [
                {"instrument_key":"NSE_FO|1","expiry":"2026-12-24","strike_price":24500,"lot_size":75},
                {"instrument_key":"NSE_FO|2","expiry":"2026-12-31","strike_price":24500,"lot_size":75}
              ]
            }
        """.trimIndent()

        val beforeClose = UpstoxOptionChainClient(
            tokenStorage = storage,
            okHttpClient = mockHttpClient { 200 to payload },
            nowProviderMs = { beforeCloseMs },
            backoffDelayFn = {}
        ).fetchOptionContracts("NSE_INDEX|Nifty 50")
        assertEquals(listOf("2026-12-24", "2026-12-31"), beforeClose.availableExpiries)

        val afterClose = UpstoxOptionChainClient(
            tokenStorage = storage,
            okHttpClient = mockHttpClient { 200 to payload },
            nowProviderMs = { afterCloseMs },
            backoffDelayFn = {}
        ).fetchOptionContracts("NSE_INDEX|Nifty 50")
        assertEquals(UpstoxOptionApiStatus.SUCCESS, afterClose.apiStatus)
        assertEquals(listOf("2026-12-31"), afterClose.availableExpiries)

        // DecisionEngine displays exact REST_SNAPSHOT values while keeping isAvailable = false
        val openMs = istMs("2026-12-24 10:15")
        val deriv = DerivativesChainSnapshot(
            indexName = "NIFTY 50",
            futuresOi = 11_000_000L,
            futuresOiChangePct = 4.25,
            pcr = 1.18,
            maxPainStrike = 24500.0,
            highestCallOiStrike = 24600.0,
            highestPutOiStrike = 24400.0,
            callWritingChange = 150_000L,
            putWritingChange = 290_000L,
            dataStatus = DataStatus.REST_SNAPSHOT,
            source = "Upstox V2 Option Chain (REST Snapshot)",
            lastUpdatedEpochMs = openMs - 10_000L,
            statusNote = "42 strikes parsed for Exp 2026-12-31."
        )
        val snap = MarketDecisionEngine.computeDecisionSnapshot(
            indices = emptyMap(),
            indexDailyBars = emptyMap(),
            macroQuotes = emptyList(),
            fiiDiiFlow = null,
            niftyDerivatives = deriv,
            bankNiftyDerivatives = null,
            breadthByUniverse = emptyMap(),
            sectorMetrics = emptyList(),
            officialNews = emptyList(),
            nowEpochMs = openMs
        )
        val f6 = snap.factors.first { it.id == "FUTURES_OI" }
        val f7 = snap.factors.first { it.id == "OPTION_CHAIN_PCR" }
        val f8 = snap.factors.first { it.id == "CALL_PUT_WRITING" }
        assertFalse(f6.isAvailable)
        assertFalse(f7.isAvailable)
        assertFalse(f8.isAvailable)
        assertTrue(f6.currentValue.contains("11000000") && f6.currentValue.contains("REST_SNAPSHOT"))
        assertTrue(f7.currentValue.contains("1.18") && f7.currentValue.contains("24,500"))
        assertTrue(f8.currentValue.contains("150000") && f8.currentValue.contains("290000"))
    }

    // ------------------------------------------------------------------
    // 3. Factor #9: Batched chunking + X/Y coverage diagnostic
    // ------------------------------------------------------------------
    @Test
    fun `breadth chunks over 500 keys and surfaces X over Y coverage when below threshold`() = runBlocking {
        val nowMs = istMs("2026-12-24 10:15")
        val batchSizes = mutableListOf<Int>()
        val keys = (1..520).map { "NSE_EQ|INE${it.toString().padStart(6, '0')}" }
        val client = UpstoxMarketQuoteClient(
            tokenStorage = InMemoryUpstoxTokenStorage("token"),
            clock = { nowMs },
            httpExecutor = { url, _ ->
                val count = url.substringAfter("instrument_key=").split("%2C", ",").size
                batchSizes += count
                UpstoxRestHttpResponse(200, """{"status":"success","data":{}}""")
            }
        )
        client.fetchFullQuotes(keys)
        assertEquals(listOf(500, 20), batchSizes)

        val partialBreadth = MarketAnalyticsEngine.computeUniverseBreadth(
            universe = MarketUniverse.NIFTY_50,
            deduplicatedQuotes = emptyMap(),
            indexQuotes = emptyMap(),
            nowEpochMs = nowMs
        )
        assertEquals(0, partialBreadth.trackedCount)
        assertTrue(partialBreadth.coverageNote.contains("0/50"))
    }

    // ------------------------------------------------------------------
    // 4. Factors #1/#2 (FII/DII) & #3/#4/#11/#12 (Macro) authorized feeds
    // ------------------------------------------------------------------
    @Test
    fun `authorized FII DII and macro feeds parse valid payloads and fail closed on unconfigured 401 403`() = runBlocking {
        val nowMs = istMs("2026-12-24 16:00")

        // Unconfigured FII/DII
        val uncfgFii = DefaultFiiDiiDataSource(configProvider = { AuthorizedFiiDiiConfig() })
            .fetchFiiDiiFlow(nowMs)
        assertEquals(DataStatus.UNAVAILABLE, uncfgFii.dataStatus)
        assertEquals(DefaultFiiDiiDataSource.UNCONFIGURED_FII_DII_MESSAGE, uncfgFii.statusNote)

        // Valid authorized FII/DII -> EOD (never LIVE)
        val okFii = DefaultFiiDiiDataSource(
            configProvider = {
                AuthorizedFiiDiiConfig(
                    endpointUrl = "https://api.example-licensed.in/fii-dii",
                    apiKey = "secret-key"
                )
            },
            httpExecutor = { _, headers ->
                assertEquals("Bearer secret-key", headers["Authorization"])
                AuthorizedFeedHttpResponse(
                    200,
                    """{"date":"2026-12-24","fii_buy_cr":12500.5,"fii_sell_cr":11200.0,"dii_buy_cr":9800.0,"dii_sell_cr":9100.0,"timestamp":"2026-12-24T15:45:00+05:30"}"""
                )
            }
        ).fetchFiiDiiFlow(nowMs)
        assertEquals(DataStatus.EOD, okFii.dataStatus)
        assertEquals(1300.5, okFii.fiiNetCrore!!, 0.001)
        assertEquals(700.0, okFii.diiNetCrore!!, 0.001)
        assertTrue(okFii.lastUpdatedEpochMs in 1L..nowMs)

        // FII/DII 401
        val fii401 = DefaultFiiDiiDataSource(
            configProvider = {
                AuthorizedFiiDiiConfig(endpointUrl = "https://api.example-licensed.in/fii-dii", apiKey = "bad")
            },
            httpExecutor = { _, _ -> AuthorizedFeedHttpResponse(401, "{}") }
        ).fetchFiiDiiFlow(nowMs)
        assertEquals(DataStatus.UNAVAILABLE, fii401.dataStatus)
        assertTrue(fii401.statusNote.contains("HTTP 401"))

        // Unconfigured Macro
        val uncfgMacro = DefaultMacroFeedDataSource(configProvider = { AuthorizedMacroConfig() })
            .fetchMacroQuotes(nowMs)
        assertEquals(7, uncfgMacro.quotes.size)
        assertTrue(uncfgMacro.quotes.all { it.dataStatus == DataStatus.UNAVAILABLE })
        assertTrue(uncfgMacro.errorSummary!!.contains("API key required"))

        // Valid authorized Macro -> REST_SNAPSHOT / EOD (never LIVE)
        val okMacro = DefaultMacroFeedDataSource(
            configProvider = {
                AuthorizedMacroConfig(endpointUrl = "https://api.example-macro.com/quotes", apiKey = "macro-key")
            },
            httpExecutor = { _, _ ->
                AuthorizedFeedHttpResponse(
                    200,
                    """
                    {
                      "quotes": {
                        "GIFTNIFTY": {"price": 24610.0, "change_pct": 0.42, "timestamp": "2026-12-24T15:50:00+05:30"},
                        "NASDAQ": {"price": 19850.0, "change_pct": 0.75, "timestamp": "2026-12-24T10:15:00Z"},
                        "SP500": {"price": 6020.0, "change_pct": 0.51, "timestamp": "2026-12-24T10:15:00Z"},
                        "DOW": {"price": 43200.0, "change_pct": 0.25, "timestamp": "2026-12-24T10:15:00Z"},
                        "USDINR": {"price": 84.85, "change_pct": -0.12, "timestamp": "2026-12-24T10:15:00Z"},
                        "BRENT": {"price": 73.40, "change_pct": -0.80, "timestamp": "2026-12-24T10:15:00Z"},
                        "UST10Y": {"price": 4.42, "change_pct": 0.45, "timestamp": "2026-12-24T10:15:00Z"}
                      }
                    }
                    """.trimIndent()
                )
            }
        ).fetchMacroQuotes(nowMs)
        assertNull(okMacro.errorSummary)
        assertEquals(7, okMacro.quotes.size)
        assertTrue(okMacro.quotes.none { it.dataStatus == DataStatus.LIVE })
        assertTrue(okMacro.quotes.all { it.price != null && it.lastUpdatedEpochMs in 1L..nowMs })

        // Macro 403
        val macro403 = DefaultMacroFeedDataSource(
            configProvider = {
                AuthorizedMacroConfig(endpointUrl = "https://api.example-macro.com/quotes", apiKey = "forbidden")
            },
            httpExecutor = { _, _ -> AuthorizedFeedHttpResponse(403, "{}") }
        ).fetchMacroQuotes(nowMs)
        assertTrue(macro403.errorSummary!!.contains("HTTP 403"))

        // ------------------------------------------------------------------
        // 5. Summary count alignment across all 15 factors
        // ------------------------------------------------------------------
        val snap = MarketDecisionEngine.computeDecisionSnapshot(
            indices = emptyMap(),
            indexDailyBars = emptyMap(),
            macroQuotes = okMacro.quotes,
            fiiDiiFlow = okFii,
            niftyDerivatives = null,
            bankNiftyDerivatives = null,
            breadthByUniverse = emptyMap(),
            sectorMetrics = emptyList(),
            officialNews = emptyList(),
            nowEpochMs = nowMs
        )
        assertEquals(15, snap.factors.size)
        // Expected active: #1 FII, #2 DII, #3 GIFTNIFTY, #4 US_MARKETS, #11 USDINR, #12 CRUDE/UST10Y = 6 factors
        assertEquals(6, snap.factors.count { it.isAvailable })
        // Groups active: INSTITUTIONAL_FLOW, GLOBAL_EQUITIES, MACRO_FX_CRUDE = 3 groups (<4 => insufficient)
        assertEquals(3, snap.availableGroupCount)
        assertTrue(snap.isInsufficientData)
        assertNotNull(snap.missingDataWarnings)
        assertEquals(9, snap.missingDataWarnings.size)
    }

    @Test
    fun `official news service reports per-feed HTTP errors without hiding them`() = runBlocking {
        val service = OfficialNewsRssService(
            httpClient = mockHttpClient { url ->
                if (url.contains("pib.gov.in")) 403 to "Forbidden" else 503 to "Unavailable"
            }
        )
        val res = service.fetchAllOfficialNews()
        assertEquals(0, res.activeSourceCount)
        assertTrue(res.items.isEmpty())
        val summary = res.errorSummary!!
        assertTrue(summary.contains("HTTP 403"))
        assertTrue(summary.contains("HTTP 503"))
    }
}
