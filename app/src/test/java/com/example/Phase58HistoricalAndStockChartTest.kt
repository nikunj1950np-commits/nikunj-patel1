package com.example

import com.example.data.remote.upstox.AggregatedUpstoxCandle
import com.example.data.remote.upstox.CandleOrigin
import com.example.data.remote.upstox.InMemoryUpstoxTokenStorage
import com.example.data.remote.upstox.UpstoxCandleAggregator
import com.example.data.remote.upstox.UpstoxHistoricalApiStatus
import com.example.data.remote.upstox.UpstoxHistoricalClient
import com.example.data.remote.upstox.UpstoxTick
import com.example.domain.engine.OhlcvBar
import com.example.domain.engine.StockDeepAnalysisEngine
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.DataStatus
import com.example.domain.model.StockRecommendation
import com.example.domain.model.TimeframeTrend
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.Call
import okhttp3.EventListener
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
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class Phase58HistoricalAndStockChartTest {

    // Friday 2026-12-04 11:30:00 IST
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

    @Test
    fun `v3 historical and intraday candles parse cleanly and count missing intervals without fabricating gaps`() = runBlocking {
        val tokenStorage = InMemoryUpstoxTokenStorage("test-token-123")
        val client = UpstoxHistoricalClient(
            tokenStorage = tokenStorage,
            okHttpClient = buildMockClient { url ->
                if (url.contains("/v3/historical-candle/intraday/")) {
                    // Gap between 09:30 and 09:40 (missing 09:35 candle)
                    200 to """
                        {
                          "status": "success",
                          "data": {
                            "candles": [
                              ["2026-12-04T09:40:00+05:30", 2955.0, 2962.0, 2952.0, 2960.0, 12500, 0],
                              ["2026-12-04T09:30:00+05:30", 2945.0, 2952.0, 2944.0, 2950.0, 11000, 0]
                            ]
                          }
                        }
                    """.trimIndent()
                } else {
                    200 to """
                        {
                          "status": "success",
                          "data": {
                            "candles": [
                              ["2026-12-03T15:25:00+05:30", 2935.0, 2942.0, 2932.0, 2940.0, 18000, 0]
                            ]
                          }
                        }
                    """.trimIndent()
                }
            },
            nowProviderMs = { openMarketMs },
            backoffDelayFn = {}
        )

        val res = client.fetchStockChartCandles("NSE_EQ|INE002A01018", ChartTimeframe.M5)
        assertEquals(UpstoxHistoricalApiStatus.SUCCESS, res.apiStatus)
        assertEquals(3, res.candles.size)
        assertTrue(res.bars.zipWithNext().all { (a, b) -> a.timestampSec < b.timestampSec })
        assertTrue("Expected missing 09:35 interval to be counted without fabricating a candle", res.missingIntervalCount >= 1)
    }

    @Test
    fun `m3 falls back to 1m aggregation in IST buckets when direct 3m returns empty`() = runBlocking {
        val tokenStorage = InMemoryUpstoxTokenStorage("test-token-123")
        val client = UpstoxHistoricalClient(
            tokenStorage = tokenStorage,
            okHttpClient = buildMockClient { url ->
                if (url.contains("/minutes/3")) {
                    200 to """{"status":"success","data":{"candles":[]}}"""
                } else if (url.contains("/minutes/1")) {
                    // Six 1-minute candles forming two clean 3m IST buckets: 09:15..09:17 and 09:18..09:20
                    200 to """
                        {
                          "status": "success",
                          "data": {
                            "candles": [
                              ["2026-12-04T09:15:00+05:30", 100.0, 102.0, 99.0, 101.0, 100, 0],
                              ["2026-12-04T09:16:00+05:30", 101.0, 105.0, 100.5, 104.0, 150, 0],
                              ["2026-12-04T09:17:00+05:30", 104.0, 104.5, 102.0, 103.0, 200, 0],
                              ["2026-12-04T09:18:00+05:30", 103.0, 106.0, 102.5, 105.0, 250, 0],
                              ["2026-12-04T09:19:00+05:30", 105.0, 107.0, 104.0, 106.0, 300, 0],
                              ["2026-12-04T09:20:00+05:30", 106.0, 108.0, 105.5, 107.5, 350, 0]
                            ]
                          }
                        }
                    """.trimIndent()
                } else {
                    200 to """{"status":"success","data":{"candles":[]}}"""
                }
            },
            nowProviderMs = { openMarketMs },
            backoffDelayFn = {}
        )

        val res = client.fetchStockChartCandles("NSE_EQ|INE002A01018", ChartTimeframe.M3)
        assertEquals(UpstoxHistoricalApiStatus.SUCCESS, res.apiStatus)
        assertTrue(res.usedLowerTimeframeAggregation)
        assertEquals(2, res.candles.size)
        val first = res.candles[0]
        assertEquals(100.0, first.open, 0.001)
        assertEquals(105.0, first.high, 0.001)
        assertEquals(99.0, first.low, 0.001)
        assertEquals(103.0, first.close, 0.001)
        assertEquals(450L, first.volume ?: 0L)
    }

    @Test
    fun `401 stops immediately without retry while 429 retries with bounded backoff`() = runBlocking {
        val tokenStorage = InMemoryUpstoxTokenStorage("test-token-123")
        val calls401 = AtomicInteger(0)
        val c401 = UpstoxHistoricalClient(
            tokenStorage = tokenStorage,
            okHttpClient = buildMockClient {
                calls401.incrementAndGet()
                401 to """{"status":"error"}"""
            },
            nowProviderMs = { openMarketMs },
            backoffDelayFn = {}
        )
        val r401 = c401.fetchStockChartCandles("NSE_EQ|INE002A01018", ChartTimeframe.D1)
        assertEquals(UpstoxHistoricalApiStatus.UNAUTHORIZED, r401.apiStatus)
        assertTrue(r401.authFailed)
        assertEquals(1, calls401.get())

        val calls429 = AtomicInteger(0)
        val c429 = UpstoxHistoricalClient(
            tokenStorage = tokenStorage,
            okHttpClient = buildMockClient { url ->
                val count = calls429.incrementAndGet()
                if (count == 1) {
                    429 to """{"status":"error"}"""
                } else if (url.contains("/days/1/")) {
                    200 to """{"status":"success","data":{"candles":[["2026-12-03T00:00:00+05:30",100.0,105.0,98.0,103.0,1000,0]]}}"""
                } else {
                    200 to """{"status":"success","data":{"candles":[]}}"""
                }
            },
            nowProviderMs = { openMarketMs },
            backoffDelayFn = {}
        )
        val r429 = c429.fetchStockChartCandles("NSE_EQ|INE002A01018", ChartTimeframe.D1)
        assertEquals(UpstoxHistoricalApiStatus.SUCCESS, r429.apiStatus)
        assertTrue("Expected retry after 429, calls=${calls429.get()}", calls429.get() >= 2)
    }

    @Test
    fun `candle aggregator maintains 3m 5m 15m per instrument and clears stale stock cleanly`() {
        val agg = UpstoxCandleAggregator()
        val key = "NSE_EQ|INE002A01018"
        // 09:30:00 IST on 2026-12-04
        val startIstMs = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("Asia/Kolkata")
        }.parse("2026-12-04 09:30:00")!!.time
        agg.enableCandleInstrument(key, nowEpochMs = startIstMs, instrumentTimeframes = listOf(3, 5, 15))

        val seed3m = (0 until 5).map { idx ->
            val start = startIstMs + idx * 180_000L
            AggregatedUpstoxCandle(
                instrumentKey = key,
                timeframeMinutes = 3,
                bucketStartEpochMs = start,
                bucketEndEpochMs = start + 180_000L,
                open = 100.0 + idx,
                high = 102.0 + idx,
                low = 99.0 + idx,
                close = 101.0 + idx,
                volume = 1000L,
                tickCount = 1,
                lastTickTimestampEpochMs = start + 179_000L,
                isClosed = true,
                isIncomplete = false,
                origin = CandleOrigin.OFFICIAL_EXCHANGE_OHLC
            )
        }
        agg.seedHistoricalCandles(key, 3, seed3m, nowEpochMs = startIstMs + 950_000L)
        assertEquals(5, agg.getSnapshot(key, 3, startIstMs + 950_000L).completedCandles.size)

        // Feed live tick at 09:45:10 IST into active 5m bucket
        val tickTs = startIstMs + 910_000L
        agg.onTick(
            UpstoxTick(
                instrumentKey = key,
                ltp = 110.0,
                volume = 2000L,
                timestampEpochMs = tickTs,
                closePrice = 100.0
            ),
            nowEpochMs = tickTs + 1_000L
        )
        assertNotNull(agg.getSnapshot(key, 5, tickTs + 1_000L).formingCandle)

        agg.disableCandleInstrument(key, tickTs + 2_000L)
        assertEquals(0, agg.getSnapshot(key, 3, tickTs + 2_000L).completedCandles.size)
        assertNull(agg.getSnapshot(key, 5, tickTs + 2_000L).formingCandle)
    }

    @Test
    fun `stock deep analysis blocks live signals on REST_SNAPSHOT or HISTORICAL and preserves 0 of 20 OI PCR`() {
        val baseEpochSec = (openMarketMs / 1000L) - 45 * 300L
        var running = 1000.0
        val bars = (0 until 45).map { idx ->
            val step = when {
                idx < 18 -> if (idx % 2 == 0) 0.4 else -0.4
                idx % 3 == 1 -> -2.5
                else -> 3.0
            }
            val open = running
            running += step
            val close = running
            val high = maxOf(open, close) + 1.5
            val low = minOf(open, close) - 1.5
            OhlcvBar(
                timestampSec = baseEpochSec + idx * 300L,
                open = open,
                high = high,
                low = low,
                close = close,
                volume = if (idx == 44) 45_000L else 12_000L
            )
        }
        val lastClose = bars.last().close

        val restBlocked = StockDeepAnalysisEngine.analyzeStock(
            symbol = "RELIANCE.NS",
            fallbackQuote = null,
            timeframe = ChartTimeframe.M5,
            bars = bars,
            currentPrice = lastClose,
            previousClose = 995.0,
            dayHigh = lastClose + 2.0,
            dayLow = 995.0,
            volume = 250_000L,
            dataStatus = DataStatus.REST_SNAPSHOT,
            source = "Upstox V3",
            dataTimestampEpochMs = openMarketMs,
            allNews = emptyList(),
            nowEpochMs = openMarketMs,
            instrumentKey = "NSE_EQ|INE002A01018",
            trend15mDirection = TimeframeTrend.BULLISH,
            isLastCandleConfirmedClosed = true
        )
        assertEquals(StockRecommendation.WAIT, restBlocked.recommendation)
        assertNotNull(restBlocked.suppressionReason)
        assertEquals(0, restBlocked.tradeQualityScore?.oiPcrScore)

        val liveAllowed = StockDeepAnalysisEngine.analyzeStock(
            symbol = "RELIANCE.NS",
            fallbackQuote = null,
            timeframe = ChartTimeframe.M5,
            bars = bars,
            currentPrice = lastClose,
            previousClose = 995.0,
            dayHigh = lastClose + 2.0,
            dayLow = 995.0,
            volume = 250_000L,
            dataStatus = DataStatus.LIVE,
            source = "Upstox V3",
            dataTimestampEpochMs = openMarketMs,
            allNews = emptyList(),
            nowEpochMs = openMarketMs,
            instrumentKey = "NSE_EQ|INE002A01018",
            historicalApiStatus = "SUCCESS",
            historicalCandleCount = 45,
            wsSubscriptionStatus = "SUBSCRIBED_FULL",
            candleAggregationStatus = "LIVE_COMPLETE",
            trend15mDirection = TimeframeTrend.BULLISH,
            isLastCandleConfirmedClosed = true
        )
        assertEquals(StockRecommendation.BUY_BULLISH, liveAllowed.recommendation)
        assertNull(liveAllowed.suppressionReason)
        assertEquals(0, liveAllowed.tradeQualityScore?.oiPcrScore)
        assertEquals("NSE_EQ|INE002A01018", liveAllowed.chartDiagnostics?.instrumentKey)
        assertTrue(
            liveAllowed.tradeQualityScore?.riskWarnings.orEmpty().any {
                it.contains("0/20") || it.contains("NOT AVAILABLE", ignoreCase = true)
            }
        )
    }

    @Test
    fun `BUG-12B old HTTP response cannot repopulate cleared historical cache`() = runBlocking {
        val oldEntered = CountDownLatch(1)
        val releaseOld = CountDownLatch(1)
        val requestNumber = AtomicInteger(0)

        val http = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val n = requestNumber.incrementAndGet()
                if (n == 1) {
                    oldEntered.countDown()
                    releaseOld.await(3, TimeUnit.SECONDS)
                }
                val close = if (n == 1) 101.0 else 202.0
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(
                        """{"status":"success","data":{"candles":[["2026-12-03T00:00:00+05:30",100.0,210.0,98.0,$close,1000,0]]}}"""
                            .toResponseBody("application/json".toMediaType())
                    )
                    .build()
            }
            .build()

        val tokenStorage = InMemoryUpstoxTokenStorage("token-session-1")
        val client = UpstoxHistoricalClient(
            tokenStorage = tokenStorage,
            okHttpClient = http,
            nowProviderMs = { openMarketMs },
            backoffDelayFn = {}
        )

        val oldJob = async(Dispatchers.IO) {
            client.fetchStockChartCandles("NSE_EQ|INE002A01018", ChartTimeframe.D1, forceRefresh = false)
        }
        assertTrue("Expected old HTTP request to enter interceptor", oldEntered.await(3, TimeUnit.SECONDS))

        // Clear cache while old request is in flight, then allow old request to return HTTP 200
        client.clearCache()
        releaseOld.countDown()
        val oldRes = withTimeout(3_000L) { oldJob.await() }
        assertEquals(UpstoxHistoricalApiStatus.SUCCESS, oldRes.apiStatus)

        // Subsequent non-forced fetch MUST miss the cache (old response did not repopulate it)
        val nextRes = client.fetchStockChartCandles("NSE_EQ|INE002A01018", ChartTimeframe.D1, forceRefresh = false)
        assertEquals(UpstoxHistoricalApiStatus.SUCCESS, nextRes.apiStatus)
        assertFalse("Old HTTP response must not repopulate cleared cache", nextRes.fromCache)
        assertEquals(202.0, nextRes.candles.single().close, 0.001)
    }

    @Test
    fun `BUG-12B old HTTP response cannot delete or overwrite new-session cache entry`() = runBlocking {
        val oldEntered = CountDownLatch(1)
        val releaseOld = CountDownLatch(1)
        val reqNum = AtomicInteger(0)

        val http = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val n = reqNum.incrementAndGet()
                val close = if (n == 1) {
                    oldEntered.countDown()
                    releaseOld.await(3, TimeUnit.SECONDS)
                    111.0
                } else {
                    222.0
                }
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(
                        """{"status":"success","data":{"candles":[["2026-12-03T00:00:00+05:30",100.0,250.0,98.0,$close,1000,0]]}}"""
                            .toResponseBody("application/json".toMediaType())
                    )
                    .build()
            }
            .build()

        val tokenStorage = InMemoryUpstoxTokenStorage("token-1")
        val client = UpstoxHistoricalClient(
            tokenStorage = tokenStorage,
            okHttpClient = http,
            nowProviderMs = { openMarketMs },
            backoffDelayFn = {}
        )

        val oldJob = async(Dispatchers.IO) {
            client.fetchStockChartCandles("NSE_EQ|INE002A01018", ChartTimeframe.D1, forceRefresh = false)
        }
        assertTrue(oldEntered.await(3, TimeUnit.SECONDS))

        // Transition to a new session: clearCache() + save new token + populate new-session cache entry
        client.clearCache()
        tokenStorage.saveAnalyticsToken("token-2")
        val newRes = client.fetchStockChartCandles("NSE_EQ|INE002A01018", ChartTimeframe.D1, forceRefresh = false)
        assertEquals(UpstoxHistoricalApiStatus.SUCCESS, newRes.apiStatus)
        assertFalse(newRes.fromCache)
        assertEquals(222.0, newRes.candles.single().close, 0.001)

        // Now let the old HTTP 200 response complete AFTER the new-session entry is already cached
        releaseOld.countDown()
        withTimeout(3_000L) { oldJob.await() }
        val reqCountBeforeCachedRead = reqNum.get()
        assertTrue("Expected both old and new session HTTP requests to have executed", reqCountBeforeCachedRead >= 2)

        // New-session cache entry must still be present and untouched (0 additional HTTP requests)
        val cachedAfterOld = client.fetchStockChartCandles("NSE_EQ|INE002A01018", ChartTimeframe.D1, forceRefresh = false)
        assertTrue("New-session cache entry must survive old response completion", cachedAfterOld.fromCache)
        assertEquals(222.0, cachedAfterOld.candles.single().close, 0.001)
        assertEquals(reqCountBeforeCachedRead, reqNum.get())
    }

    @Test
    fun `BUG-12B CancellationException propagates and triggers OkHttp Call cancel`() = runBlocking {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val callCanceledEvent = CountDownLatch(1)
        val wasCanceled = AtomicBoolean(false)

        val http = OkHttpClient.Builder()
            .eventListenerFactory {
                object : EventListener() {
                    override fun canceled(call: Call) {
                        wasCanceled.set(true)
                        callCanceledEvent.countDown()
                    }
                }
            }
            .addInterceptor { chain ->
                entered.countDown()
                try {
                    release.await(3, TimeUnit.SECONDS)
                } catch (_: InterruptedException) {
                    // Return valid response if interrupted to verify CancellationException still wins
                }
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(
                        """{"status":"success","data":{"candles":[["2026-12-03T00:00:00+05:30",100.0,105.0,98.0,103.0,1000,0]]}}"""
                            .toResponseBody("application/json".toMediaType())
                    )
                    .build()
            }
            .build()

        val tokenStorage = InMemoryUpstoxTokenStorage("token-cancel")
        val client = UpstoxHistoricalClient(
            tokenStorage = tokenStorage,
            okHttpClient = http,
            nowProviderMs = { openMarketMs },
            backoffDelayFn = {}
        )

        var caughtCancellation: CancellationException? = null
        val job = async(Dispatchers.IO) {
            try {
                client.fetchStockChartCandles("NSE_EQ|INE002A01018", ChartTimeframe.D1, forceRefresh = false)
            } catch (e: CancellationException) {
                caughtCancellation = e
                throw e
            }
        }
        assertTrue(entered.await(3, TimeUnit.SECONDS))

        job.cancel()
        assertTrue("Expected OkHttp Call.cancel() to fire on coroutine cancellation", callCanceledEvent.await(3, TimeUnit.SECONDS))
        assertTrue(wasCanceled.get())
        release.countDown()

        var thrownOnAwait: Throwable? = null
        try {
            withTimeout(3_000L) { job.await() }
        } catch (t: Throwable) {
            thrownOnAwait = t
        }
        assertTrue("Expected CancellationException to propagate, got: $thrownOnAwait", thrownOnAwait is CancellationException)
        assertNotNull("Expected fetchStockChartCandles itself to throw CancellationException (not NETWORK_ERROR)", caughtCancellation)
    }
}
