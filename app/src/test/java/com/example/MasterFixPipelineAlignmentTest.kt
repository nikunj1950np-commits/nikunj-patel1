package com.example

import com.example.data.remote.upstox.InMemoryUpstoxTokenStorage
import com.example.data.remote.upstox.UpstoxOptionApiStatus
import com.example.data.remote.upstox.UpstoxOptionChainClient
import com.example.domain.engine.MarketDecisionEngine
import com.example.domain.engine.OhlcvBar
import com.example.domain.model.DataStatus
import com.example.domain.model.DerivativesChainSnapshot
import com.example.domain.model.IndexQuote
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

class MasterFixPipelineAlignmentTest {

    private fun istMs(dateTime: String): Long {
        return SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("Asia/Kolkata")
        }.parse(dateTime)!!.time
    }

    private fun makeBars(count: Int, lastDayIstMs: Long): List<OhlcvBar> {
        val lastSec = lastDayIstMs / 1000L
        return (0 until count).map { idx ->
            val close = 24000.0 + idx * 12.0
            OhlcvBar(
                timestampSec = lastSec - ((count - 1 - idx) * 86_400L),
                open = close - 15.0,
                high = close + 30.0,
                low = close - 25.0,
                close = close,
                volume = 0L
            )
        }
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

    @Test
    fun `factor 14 and 15 active flags match status and group count for REST_SNAPSHOT vs STALE`() {
        val nowMs = istMs("2026-12-24 09:29")
        val bars = makeBars(45, nowMs - 86_400_000L)

        val restSnap = MarketDecisionEngine.computeDecisionSnapshot(
            indices = mapOf(
                "^NSEI" to IndexQuote(
                    symbol = "^NSEI", nameEn = "Nifty 50", nameHi = "निफ्टी 50",
                    price = 24540.0, change = 80.0, changePercent = 0.33,
                    previousClose = 24460.0, dayHigh = 24560.0, dayLow = 24460.0,
                    dataStatus = DataStatus.REST_SNAPSHOT, source = "Upstox REST",
                    lastUpdatedEpochMs = nowMs - 15_000L
                )
            ),
            indexDailyBars = mapOf("^NSEI" to bars),
            macroQuotes = emptyList(),
            fiiDiiFlow = null,
            niftyDerivatives = null,
            bankNiftyDerivatives = null,
            breadthByUniverse = emptyMap(),
            sectorMetrics = emptyList(),
            officialNews = emptyList(),
            nowEpochMs = nowMs,
            indexDailyBarsStatus = mapOf("^NSEI" to DataStatus.EOD),
            indexDailyBarsUpdatedMs = mapOf("^NSEI" to (nowMs - 86_400_000L))
        )

        val f14Rest = restSnap.factors.first { it.id == "INDEX_TECHNICALS" }
        val f15Rest = restSnap.factors.first { it.id == "PRICE_ACTION_SR" }
        assertTrue(f14Rest.isAvailable)
        assertTrue(f15Rest.isAvailable)
        assertEquals(DataStatus.REST_SNAPSHOT, f14Rest.dataStatus)
        assertEquals(DataStatus.REST_SNAPSHOT, f15Rest.dataStatus)
        assertEquals(1, restSnap.availableGroupCount)
        assertEquals(2, restSnap.factors.count { it.isAvailable })

        val staleSnap = MarketDecisionEngine.computeDecisionSnapshot(
            indices = mapOf(
                "^NSEI" to IndexQuote(
                    symbol = "^NSEI", nameEn = "Nifty 50", nameHi = "निफ्टी 50",
                    price = 24540.0, change = 80.0, changePercent = 0.33,
                    previousClose = 24460.0, dayHigh = 24560.0, dayLow = 24460.0,
                    dataStatus = DataStatus.LIVE, source = "Upstox WS",
                    lastUpdatedEpochMs = nowMs - (20 * 60_000L) // stale > 15m
                )
            ),
            indexDailyBars = mapOf("^NSEI" to bars),
            macroQuotes = emptyList(),
            fiiDiiFlow = null,
            niftyDerivatives = null,
            bankNiftyDerivatives = null,
            breadthByUniverse = emptyMap(),
            sectorMetrics = emptyList(),
            officialNews = emptyList(),
            nowEpochMs = nowMs,
            indexDailyBarsStatus = mapOf("^NSEI" to DataStatus.EOD),
            indexDailyBarsUpdatedMs = mapOf("^NSEI" to (nowMs - 86_400_000L))
        )

        val f14Stale = staleSnap.factors.first { it.id == "INDEX_TECHNICALS" }
        val f15Stale = staleSnap.factors.first { it.id == "PRICE_ACTION_SR" }
        assertEquals(DataStatus.STALE, f14Stale.dataStatus)
        assertEquals(DataStatus.STALE, f15Stale.dataStatus)
        assertFalse(f14Stale.isAvailable)
        assertFalse(f15Stale.isAvailable)
        assertEquals(0, staleSnap.availableGroupCount)
        assertEquals(0, staleSnap.factors.count { it.isAvailable })
    }

    @Test
    fun `factors 6 to 8 keep REST_SNAPSHOT withheld and explain exact blocker`() {
        val nowMs = istMs("2026-12-24 09:29")
        val deriv = DerivativesChainSnapshot(
            indexName = "NIFTY 50",
            futuresOi = null,
            futuresOiChangePct = null,
            pcr = 0.94,
            maxPainStrike = 24500.0,
            highestCallOiStrike = 24600.0,
            highestPutOiStrike = 24400.0,
            callWritingChange = 150000L,
            putWritingChange = 120000L,
            dataStatus = DataStatus.REST_SNAPSHOT,
            source = "Upstox V2 Option Chain (REST Snapshot)",
            lastUpdatedEpochMs = nowMs - 10_000L,
            statusNote = "42 strikes parsed for Exp 2026-12-24."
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
            nowEpochMs = nowMs
        )

        val f6 = snap.factors.first { it.id == "FUTURES_OI" }
        val f7 = snap.factors.first { it.id == "OPTION_CHAIN_PCR" }
        val f8 = snap.factors.first { it.id == "CALL_PUT_WRITING" }

        assertFalse(f6.isAvailable)
        assertFalse(f7.isAvailable)
        assertFalse(f8.isAvailable)
        assertTrue(f6.detailNote.contains("Futures OI feed not wired"))
        assertTrue(f7.detailNote.contains("REST_SNAPSHOT withheld from live scoring"))
        assertTrue(f8.detailNote.contains("REST_SNAPSHOT withheld from live scoring"))
    }

    @Test
    fun `option chain client distinguishes HTTP 401 vs 403 and empty expired list`() = runBlocking {
        val nowMs = istMs("2026-12-24 09:29")
        val storage = InMemoryUpstoxTokenStorage("dummy-token")

        val c401 = UpstoxOptionChainClient(
            tokenStorage = storage,
            okHttpClient = mockHttpClient { 401 to """{"status":"error"}""" },
            nowProviderMs = { nowMs },
            backoffDelayFn = {}
        )
        val r401 = c401.fetchOptionChain("NSE_INDEX|Nifty 50")
        assertEquals(UpstoxOptionApiStatus.UNAUTHORIZED, r401.apiStatus)
        assertTrue(r401.errorMessage!!.contains("HTTP 401"))

        val c403 = UpstoxOptionChainClient(
            tokenStorage = storage,
            okHttpClient = mockHttpClient { 403 to """{"status":"error"}""" },
            nowProviderMs = { nowMs },
            backoffDelayFn = {}
        )
        val r403 = c403.fetchOptionChain("NSE_INDEX|Nifty 50")
        assertEquals(UpstoxOptionApiStatus.UNAUTHORIZED, r403.apiStatus)
        assertTrue(r403.errorMessage!!.contains("HTTP 403"))

        val cExpired = UpstoxOptionChainClient(
            tokenStorage = storage,
            okHttpClient = mockHttpClient {
                200 to """{"status":"success","data":[{"instrument_key":"NSE_FO|1","expiry":"2026-12-17","strike_price":24500,"lot_size":75}]}"""
            },
            nowProviderMs = { nowMs },
            backoffDelayFn = {}
        )
        val rExp = cExpired.fetchOptionContracts("NSE_INDEX|Nifty 50")
        assertEquals(UpstoxOptionApiStatus.EMPTY, rExp.apiStatus)
        assertTrue(rExp.availableExpiries.isEmpty())
        assertTrue(rExp.errorMessage!!.contains("Empty unexpired expiry list"))
        assertTrue(rExp.errorMessage!!.contains("raw expiries: 1"))
    }
}
