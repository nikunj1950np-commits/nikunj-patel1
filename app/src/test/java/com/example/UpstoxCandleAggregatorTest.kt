package com.example

import com.example.data.remote.upstox.CandleOrigin
import com.example.data.remote.upstox.CandleSeriesStatus
import com.example.data.remote.upstox.InMemoryUpstoxTokenStorage
import com.example.data.remote.upstox.ProtobufWriter
import com.example.data.remote.upstox.TickRejectionReason
import com.example.data.remote.upstox.UpstoxCandleAggregator
import com.example.data.remote.upstox.UpstoxConnectionState
import com.example.data.remote.upstox.UpstoxHistoricalClient
import com.example.data.remote.upstox.UpstoxInstrumentMapping
import com.example.data.remote.upstox.UpstoxProtobufDecoder
import com.example.data.remote.upstox.UpstoxProtobufTestHelper
import com.example.data.remote.upstox.UpstoxTick
import com.example.data.remote.upstox.UpstoxV3MarketDataClient
import com.example.domain.engine.NiftyOptionSignalEngine
import com.example.domain.model.DataStatus
import com.example.domain.model.NiftySignalAction
import com.example.domain.model.NiftySignalTier
import com.example.domain.model.OptionBuildupType
import com.example.domain.model.OptionContractCandidate
import com.example.domain.model.TimeframeTrend
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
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
import java.util.Calendar
import java.util.TimeZone

/**
 * Comprehensive unit & integration test suite for Phase 4.4 & 4.5:
 * Upstox Live Tick-to-Candle Aggregation Engine & Historical Bootstrap.
 */
class UpstoxCandleAggregatorTest {

    private val istTz: TimeZone = TimeZone.getTimeZone("Asia/Kolkata")
    private val niftyKey = UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_50
    private val bankNiftyKey = UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_BANK

    private fun istTimeMs(
        year: Int = 2026,
        month: Int = Calendar.DECEMBER,
        day: Int = 3,
        hour: Int,
        minute: Int,
        second: Int = 0,
        millis: Int = 0
    ): Long {
        return Calendar.getInstance(istTz).apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, month)
            set(Calendar.DAY_OF_MONTH, day)
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, second)
            set(Calendar.MILLISECOND, millis)
        }.timeInMillis
    }

    private fun tick(
        key: String = niftyKey,
        ltp: Double,
        tsMs: Long,
        volume: Long = 0L
    ): UpstoxTick = UpstoxTick(
        instrumentKey = key,
        ltp = ltp,
        volume = volume,
        timestampEpochMs = tsMs
    )

    // -----------------------------------------------------------------
    // 1. 3-minute candle aggregation
    // -----------------------------------------------------------------
    @Test
    fun test3MinuteCandleAggregationFromTicks() {
        val aggregator = UpstoxCandleAggregator()
        val t0 = istTimeMs(hour = 9, minute = 15, second = 5)
        val t1 = istTimeMs(hour = 9, minute = 15, second = 50)
        val t2 = istTimeMs(hour = 9, minute = 16, second = 35)
        val t3 = istTimeMs(hour = 9, minute = 17, second = 25)
        val tNextBucket = istTimeMs(hour = 9, minute = 18, second = 5)

        assertTrue(aggregator.onTick(tick(ltp = 24500.0, tsMs = t0), t0).accepted)
        assertTrue(aggregator.onTick(tick(ltp = 24522.5, tsMs = t1), t1).accepted)
        assertTrue(aggregator.onTick(tick(ltp = 24489.0, tsMs = t2), t2).accepted)
        assertTrue(aggregator.onTick(tick(ltp = 24514.25, tsMs = t3), t3).accepted)

        val formingSnap = aggregator.getSnapshot(niftyKey, UpstoxCandleAggregator.TIMEFRAME_3M, t3)
        assertEquals(0, formingSnap.completedCandles.size)
        assertEquals(CandleSeriesStatus.FORMING, formingSnap.status)
        assertNotNull(formingSnap.formingCandle)
        assertEquals(4, formingSnap.formingCandle!!.tickCount)

        // Crossing 09:18:00 closes the 09:15–09:18 3m candle and opens 09:18–09:21
        assertTrue(aggregator.onTick(tick(ltp = 24516.0, tsMs = tNextBucket), tNextBucket).accepted)
        val closedSnap = aggregator.getSnapshot(niftyKey, UpstoxCandleAggregator.TIMEFRAME_3M, tNextBucket)
        assertEquals(1, closedSnap.completedCandles.size)
        assertEquals(CandleSeriesStatus.LIVE_COMPLETE, closedSnap.status)

        val c0 = closedSnap.completedCandles.first()
        assertTrue(c0.isClosed)
        assertFalse(c0.isIncomplete)
        assertEquals(istTimeMs(hour = 9, minute = 15, second = 0), c0.bucketStartEpochMs)
        assertEquals(istTimeMs(hour = 9, minute = 18, second = 0), c0.bucketEndEpochMs)
        assertEquals(24500.0, c0.open, 0.0001)
        assertEquals(24522.5, c0.high, 0.0001)
        assertEquals(24489.0, c0.low, 0.0001)
        assertEquals(24514.25, c0.close, 0.0001)
        assertEquals(t3, c0.lastTickTimestampEpochMs)
    }

    // -----------------------------------------------------------------
    // 2. 15-minute candle aggregation
    // -----------------------------------------------------------------
    @Test
    fun test15MinuteCandleAggregationAlongside3MinuteCandles() {
        val aggregator = UpstoxCandleAggregator()
        var price = 24400.0
        var lastTs = 0L

        // Feed ticks every 30s across [09:15:00 .. 09:29:30] -> 1 full 15m candle & 5 x 3m candles
        val start = istTimeMs(hour = 9, minute = 15, second = 0)
        for (step in 0 until 30) {
            val ts = start + step * 30_000L
            price += 1.5
            lastTs = ts
            assertTrue(aggregator.onTick(tick(ltp = price, tsMs = ts), ts).accepted)
        }

        // Before 09:30:00, 15m candle is still forming while 4 of 5 3m candles have already closed
        val pre0930 = aggregator.getSnapshot(niftyKey, UpstoxCandleAggregator.TIMEFRAME_15M, lastTs)
        assertEquals(0, pre0930.completedCandles.size)
        assertNotNull(pre0930.formingCandle)

        // Feed 09:30:00 tick to close the first 15m candle and 5th 3m candle
        val t0930 = istTimeMs(hour = 9, minute = 30, second = 0)
        assertTrue(aggregator.onTick(tick(ltp = 24460.0, tsMs = t0930), t0930).accepted)

        val snap15m = aggregator.getSnapshot(niftyKey, UpstoxCandleAggregator.TIMEFRAME_15M, t0930)
        val snap3m = aggregator.getSnapshot(niftyKey, UpstoxCandleAggregator.TIMEFRAME_3M, t0930)

        assertEquals(1, snap15m.completedCandles.size)
        assertEquals(5, snap3m.completedCandles.size)
        val first15m = snap15m.completedCandles.first()
        assertEquals(istTimeMs(hour = 9, minute = 15, second = 0), first15m.bucketStartEpochMs)
        assertEquals(istTimeMs(hour = 9, minute = 30, second = 0), first15m.bucketEndEpochMs)
        assertEquals(24401.5, first15m.open, 0.0001)
        assertEquals(price, first15m.close, 0.0001)
        assertEquals(30, first15m.tickCount)
        assertFalse(first15m.isIncomplete)
    }

    // -----------------------------------------------------------------
    // 3. IST candle boundaries
    // -----------------------------------------------------------------
    @Test
    fun testIstMarketAndIntervalBoundaries() {
        val aggregator = UpstoxCandleAggregator()

        // 09:14:59 IST -> pre-market -> rejected
        val preOpen = istTimeMs(hour = 9, minute = 14, second = 59)
        val preRes = aggregator.onTick(tick(ltp = 24500.0, tsMs = preOpen), preOpen)
        assertFalse(preRes.accepted)
        assertEquals(TickRejectionReason.OUTSIDE_MARKET_HOURS, preRes.rejectionReason)

        // 09:15:00 -> aligns to 09:15 for both 3m & 15m
        val open0915 = istTimeMs(hour = 9, minute = 15, second = 0)
        assertEquals(open0915, UpstoxCandleAggregator.alignToIstBucketStartMs(istTimeMs(hour = 9, minute = 17, second = 59), 3))
        assertEquals(open0915, UpstoxCandleAggregator.alignToIstBucketStartMs(istTimeMs(hour = 9, minute = 29, second = 59), 15))
        assertEquals(
            istTimeMs(hour = 9, minute = 18, second = 0),
            UpstoxCandleAggregator.alignToIstBucketStartMs(istTimeMs(hour = 9, minute = 18, second = 0), 3)
        )

        // Last regular session candle [15:27, 15:30) and post-market cutoff at 15:30:00 IST
        val t1527 = istTimeMs(hour = 15, minute = 27, second = 5)
        val t1529 = istTimeMs(hour = 15, minute = 29, second = 30)
        assertTrue(aggregator.onTick(tick(ltp = 24610.0, tsMs = t1527), t1527).accepted)
        assertTrue(aggregator.onTick(tick(ltp = 24615.0, tsMs = t1529), t1529).accepted)

        val t1530 = istTimeMs(hour = 15, minute = 30, second = 0)
        val closeRes = aggregator.onTick(tick(ltp = 24620.0, tsMs = t1530), t1530)
        assertFalse(closeRes.accepted)
        assertEquals(TickRejectionReason.OUTSIDE_MARKET_HOURS, closeRes.rejectionReason)

        // Closing tick >= 15:30 closes the due 15:27 candle without opening a 15:30 bucket
        val endSnap3m = aggregator.getSnapshot(niftyKey, UpstoxCandleAggregator.TIMEFRAME_3M, t1530)
        assertEquals(CandleSeriesStatus.MARKET_CLOSED, endSnap3m.status)
        assertNull(endSnap3m.formingCandle)
        assertEquals(1, endSnap3m.completedCandles.size)
        assertEquals(istTimeMs(hour = 15, minute = 27, second = 0), endSnap3m.completedCandles.first().bucketStartEpochMs)
    }

    // -----------------------------------------------------------------
    // 4. OHLC calculations, explicit origin, and non-fabricated volume
    // -----------------------------------------------------------------
    @Test
    fun testOhlcCalculationsNoFabricatedVolumeAndExplicitOrigin() {
        val aggregator = UpstoxCandleAggregator()
        val t0 = istTimeMs(hour = 10, minute = 0, second = 0)
        val t1 = istTimeMs(hour = 10, minute = 0, second = 40)
        val t2 = istTimeMs(hour = 10, minute = 1, second = 20)
        val t3 = istTimeMs(hour = 10, minute = 2, second = 0)
        val tClose = istTimeMs(hour = 10, minute = 3, second = 0)

        aggregator.onTick(tick(bankNiftyKey, ltp = 52100.0, tsMs = t0, volume = 0L), t0)
        aggregator.onTick(tick(bankNiftyKey, ltp = 52240.5, tsMs = t1, volume = 0L), t1)
        aggregator.onTick(tick(bankNiftyKey, ltp = 51985.25, tsMs = t2, volume = 0L), t2)
        aggregator.onTick(tick(bankNiftyKey, ltp = 52175.75, tsMs = t3, volume = 0L), t3)
        aggregator.onTick(tick(bankNiftyKey, ltp = 52180.0, tsMs = tClose, volume = 0L), tClose)

        val snap = aggregator.getSnapshot(bankNiftyKey, UpstoxCandleAggregator.TIMEFRAME_3M, tClose)
        val candle = snap.completedCandles.first()

        assertEquals(52100.0, candle.open, 0.0001)
        assertEquals(52240.5, candle.high, 0.0001)
        assertEquals(51985.25, candle.low, 0.0001)
        assertEquals(52175.75, candle.close, 0.0001)
        assertEquals(t3, candle.lastTickTimestampEpochMs)
        assertNull("Spot index volume must remain null when absent", candle.volume)
        assertFalse("isVolumeAvailable must be false when index volume is absent", candle.isVolumeAvailable)
        assertEquals(CandleOrigin.LOCALLY_AGGREGATED_UPSTOX_TICKS, candle.origin)
        assertFalse(candle.origin == CandleOrigin.OFFICIAL_EXCHANGE_OHLC)
    }

    // -----------------------------------------------------------------
    // 5. Duplicate ticks rejected
    // -----------------------------------------------------------------
    @Test
    fun testDuplicateTicksAreRejected() {
        val aggregator = UpstoxCandleAggregator()
        val ts = istTimeMs(hour = 10, minute = 15, second = 10)
        val first = aggregator.onTick(tick(ltp = 24500.0, tsMs = ts, volume = 0L), ts)
        val duplicate = aggregator.onTick(tick(ltp = 24500.0, tsMs = ts, volume = 0L), ts + 500L)

        assertTrue(first.accepted)
        assertFalse(duplicate.accepted)
        assertEquals(TickRejectionReason.DUPLICATE_TICK, duplicate.rejectionReason)
        assertEquals(1L, aggregator.acceptedTickCount.value)
        assertEquals(1L, aggregator.rejectedTickCount.value)
        assertEquals(1, aggregator.getSnapshot(niftyKey, 3, ts + 500L).formingCandle?.tickCount)
    }

    // -----------------------------------------------------------------
    // 6. Out-of-order ticks rejected
    // -----------------------------------------------------------------
    @Test
    fun testOutOfOrderTicksAreRejected() {
        val aggregator = UpstoxCandleAggregator()
        val tLater = istTimeMs(hour = 10, minute = 30, second = 25)
        val tEarlier = istTimeMs(hour = 10, minute = 30, second = 15)

        assertTrue(aggregator.onTick(tick(ltp = 24550.0, tsMs = tLater), tLater).accepted)
        val outOfOrder = aggregator.onTick(tick(ltp = 24400.0, tsMs = tEarlier), tLater + 1000L)

        assertFalse(outOfOrder.accepted)
        assertEquals(TickRejectionReason.OUT_OF_ORDER_TICK, outOfOrder.rejectionReason)
        val forming = aggregator.getSnapshot(niftyKey, 3, tLater + 1000L).formingCandle!!
        assertEquals(24550.0, forming.low, 0.0001)
        assertEquals(1, forming.tickCount)
    }

    // -----------------------------------------------------------------
    // 7. Invalid timestamps & LTP rejected + No System.currentTimeMillis() fallback
    // -----------------------------------------------------------------
    @Test
    fun testInvalidTimestampsInvalidLtpAndNoClockFallbackInDecoder() {
        val aggregator = UpstoxCandleAggregator()
        val now = istTimeMs(hour = 11, minute = 0, second = 0)

        // Invalid LTP
        assertEquals(TickRejectionReason.INVALID_LTP, aggregator.onTick(tick(ltp = 0.0, tsMs = now), now).rejectionReason)
        assertEquals(TickRejectionReason.INVALID_LTP, aggregator.onTick(tick(ltp = -24000.0, tsMs = now), now).rejectionReason)
        assertEquals(TickRejectionReason.INVALID_LTP, aggregator.onTick(tick(ltp = Double.NaN, tsMs = now), now).rejectionReason)
        assertEquals(TickRejectionReason.INVALID_LTP, aggregator.onTick(tick(ltp = Double.POSITIVE_INFINITY, tsMs = now), now).rejectionReason)

        // Missing or invalid/low epoch timestamps (e.g. seconds instead of ms)
        assertEquals(TickRejectionReason.INVALID_OR_MISSING_TIMESTAMP, aggregator.onTick(tick(ltp = 24500.0, tsMs = 0L), now).rejectionReason)
        assertEquals(TickRejectionReason.INVALID_OR_MISSING_TIMESTAMP, aggregator.onTick(tick(ltp = 24500.0, tsMs = 1_717_200_000L), now).rejectionReason)

        // Future timestamp (> now + 5s skew)
        assertEquals(TickRejectionReason.FUTURE_TIMESTAMP, aggregator.onTick(tick(ltp = 24500.0, tsMs = now + 20_000L), now).rejectionReason)

        // Protobuf packet WITHOUT LTT, IndexFullFeed.timestamp, or FeedResponse.current_ts
        val ltpcNoTs = ProtobufWriter().apply { writeDouble(1, 24510.0) }.toByteArray()
        val feedMsg = ProtobufWriter().apply { writeMessage(1, ltpcNoTs) }.toByteArray()
        val mapEntry = ProtobufWriter().apply {
            writeString(1, niftyKey)
            writeMessage(2, feedMsg)
        }.toByteArray()
        val responseBytes = ProtobufWriter().apply {
            writeVarint(1, 1L)
            writeMessage(2, mapEntry)
        }.toByteArray()

        val decoded = UpstoxProtobufDecoder.decodeFeedResponse(responseBytes)
        assertEquals(1, decoded.size)
        assertEquals("Decoder must NOT fabricate System.currentTimeMillis()", 0L, decoded.first().timestampEpochMs)

        // Client must reject binary packet whose decoded tick lacks timestamp
        val client = UpstoxV3MarketDataClient(
            tokenStorage = InMemoryUpstoxTokenStorage("mock_token"),
            clock = { now }
        )
        client.processBinaryBytes(responseBytes, now)
        assertEquals(0L, client.decodedTickCount.value)
        assertTrue(client.latestTicks.value.isEmpty())
        assertEquals(0L, client.candleAggregator.acceptedTickCount.value)
    }

    // -----------------------------------------------------------------
    // 8. WebSocket disconnect during candle formation marks incomplete
    // -----------------------------------------------------------------
    @Test
    fun testWebSocketDisconnectMarksActiveFormingCandleIncomplete() {
        val aggregator = UpstoxCandleAggregator()
        val t0 = istTimeMs(hour = 11, minute = 15, second = 0)
        val t1 = istTimeMs(hour = 11, minute = 15, second = 25)
        val tDisconnect = istTimeMs(hour = 11, minute = 15, second = 45)
        val tNextBucket = istTimeMs(hour = 11, minute = 18, second = 0)

        aggregator.onTick(tick(ltp = 24500.0, tsMs = t0), t0)
        aggregator.onTick(tick(ltp = 24510.0, tsMs = t1), t1)
        aggregator.onDisconnected(tDisconnect)

        val disconnectedSnap = aggregator.getSnapshot(niftyKey, 3, tDisconnect)
        assertEquals(CandleSeriesStatus.DISCONNECTED, disconnectedSnap.status)
        assertTrue(disconnectedSnap.formingCandle?.isIncomplete == true)

        // When stream reconnects at next bucket, the disconnected candle closes as INCOMPLETE
        aggregator.onConnected(tNextBucket)
        aggregator.onTick(tick(ltp = 24520.0, tsMs = tNextBucket), tNextBucket)
        val snapAfter = aggregator.getSnapshot(niftyKey, 3, tNextBucket)
        assertEquals(1, snapAfter.completedCandles.size)
        assertTrue(snapAfter.completedCandles.first().isIncomplete)
        assertTrue(snapAfter.validCompletedCandles.isEmpty())
        assertTrue(snapAfter.hasIncompleteCandlesInRecentWindow)
        assertEquals(CandleSeriesStatus.INCOMPLETE, snapAfter.status)
    }

    // -----------------------------------------------------------------
    // 9. Reconnection after missing intervals does NOT fill gaps
    // -----------------------------------------------------------------
    @Test
    fun testReconnectionAfterMissingIntervalsNeverSynthesizesGapBars() {
        val aggregator = UpstoxCandleAggregator()

        // Complete 09:15–09:18 cleanly
        aggregator.onTick(tick(ltp = 24400.0, tsMs = istTimeMs(hour = 9, minute = 15, second = 0)), istTimeMs(hour = 9, minute = 15, second = 0))
        aggregator.onTick(tick(ltp = 24405.0, tsMs = istTimeMs(hour = 9, minute = 16, second = 0)), istTimeMs(hour = 9, minute = 16, second = 0))
        aggregator.onTick(tick(ltp = 24410.0, tsMs = istTimeMs(hour = 9, minute = 17, second = 0)), istTimeMs(hour = 9, minute = 17, second = 0))
        aggregator.onTick(tick(ltp = 24412.0, tsMs = istTimeMs(hour = 9, minute = 17, second = 50)), istTimeMs(hour = 9, minute = 17, second = 50))
        aggregator.onTick(tick(ltp = 24415.0, tsMs = istTimeMs(hour = 9, minute = 18, second = 0)), istTimeMs(hour = 9, minute = 18, second = 0))

        // Disconnect across 09:21 and 09:24 intervals
        aggregator.onDisconnected(istTimeMs(hour = 9, minute = 18, second = 20))

        // Reconnect mid-interval at 09:28:30 and advance to 09:30:00
        val tRejoin = istTimeMs(hour = 9, minute = 28, second = 30)
        aggregator.onConnected(tRejoin)
        aggregator.onTick(tick(ltp = 24450.0, tsMs = tRejoin), tRejoin)
        val t0930 = istTimeMs(hour = 9, minute = 30, second = 0)
        aggregator.onTick(tick(ltp = 24460.0, tsMs = t0930), t0930)

        val snap = aggregator.getSnapshot(niftyKey, 3, t0930)
        // Expected closed buckets: 09:15 (clean), 09:18 (incomplete disconnect), 09:27 (incomplete mid-interval rejoin).
        // 09:21 and 09:24 MUST NOT exist!
        val starts = snap.completedCandles.map { it.bucketStartEpochMs }
        assertFalse(starts.contains(istTimeMs(hour = 9, minute = 21, second = 0)))
        assertFalse(starts.contains(istTimeMs(hour = 9, minute = 24, second = 0)))
        assertEquals(3, snap.completedCandles.size)
        assertTrue(snap.hasMissingIntervalsInRecentWindow)
        assertTrue(snap.hasIncompleteCandlesInRecentWindow)
        assertEquals(CandleSeriesStatus.INCOMPLETE, snap.status)
    }

    // -----------------------------------------------------------------
    // 10. Incomplete candle rejection in Signal Engine
    // -----------------------------------------------------------------
    @Test
    fun testIncompleteTickCandlesBlockSignalGeneration() {
        val aggregator = UpstoxCandleAggregator()
        // Populate 2 days of bullish ticks, injecting one disconnect gap near the end of day 2
        val lastTs = feedTwoDayBullishSeries(aggregator, injectDisconnectGap = true)

        val snap15m = aggregator.getSnapshot(niftyKey, 15, lastTs)
        val snap3m = aggregator.getSnapshot(niftyKey, 3, lastTs)
        assertTrue(snap3m.hasIncompleteCandlesInRecentWindow)

        val signal = NiftyOptionSignalEngine.evaluateFromUpstoxCandles(
            cmp = snap3m.completedCandles.last().close,
            connectionState = UpstoxConnectionState.LIVE,
            snapshot15m = snap15m,
            snapshot3m = snap3m,
            lastTickTimestampMs = lastTs,
            nowEpochMs = lastTs
        )

        assertEquals(NiftySignalAction.NO_TRADE, signal.action)
        assertFalse(signal.isLiveFreshData)
        assertTrue(
            "Signal must report incomplete/gapped 3m candles",
            signal.invalidationReasons.any { it.contains("Incomplete", ignoreCase = true) }
        )
    }

    // -----------------------------------------------------------------
    // 11. Stale data & Client Connection States (LIVE, STALE, MARKET_CLOSED, UNAUTHORIZED)
    // -----------------------------------------------------------------
    @Test
    fun testClientStatesLiveStaleMarketClosedAndUnauthorized() {
        var virtualClock = istTimeMs(hour = 10, minute = 30, second = 0)
        val storage = InMemoryUpstoxTokenStorage("mock_valid_token")
        val client = UpstoxV3MarketDataClient(
            tokenStorage = storage,
            tickStaleThresholdMs = 15_000L,
            clock = { virtualClock }
        )

        val packet = UpstoxProtobufTestHelper.encodeIndexFullFeedResponse(
            instrumentKey = niftyKey,
            ltp = 24600.0,
            ltt = virtualClock,
            cp = 24500.0
        )
        client.processBinaryBytes(packet, virtualClock)

        assertEquals(UpstoxConnectionState.LIVE, client.connectionState.value)
        assertEquals(1L, client.decodedTickCount.value)
        assertEquals(0L, client.getTickAgeSeconds(virtualClock))

        // Advance clock by 20s (>15s threshold) inside NSE market hours -> STALE
        virtualClock += 20_000L
        client.refreshFreshnessState(virtualClock)
        assertEquals(UpstoxConnectionState.STALE, client.connectionState.value)
        assertEquals(20L, client.getTickAgeSeconds(virtualClock))

        // Verify STALE state blocks signals in Signal Engine
        val staleSignal = NiftyOptionSignalEngine.evaluateFromUpstoxCandles(
            cmp = 24600.0,
            connectionState = client.connectionState.value,
            snapshot15m = client.candleAggregator.getSnapshot(niftyKey, 15, virtualClock),
            snapshot3m = client.candleAggregator.getSnapshot(niftyKey, 3, virtualClock),
            lastTickTimestampMs = client.lastTickTimestampMs.value,
            nowEpochMs = virtualClock
        )
        assertEquals(NiftySignalAction.WAIT, staleSignal.action)
        assertFalse(staleSignal.isLiveFreshData)

        // Advance clock past 15:30 IST -> MARKET_CLOSED
        virtualClock = istTimeMs(hour = 15, minute = 35, second = 0)
        client.refreshFreshnessState(virtualClock)
        assertEquals(UpstoxConnectionState.MARKET_CLOSED, client.connectionState.value)

        // Test HTTP 401 authorization rejection -> UNAUTHORIZED
        val unauthorizedHttp = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(401)
                    .message("Unauthorized")
                    .body("""{"status":"error"}""".toResponseBody("application/json".toMediaType()))
                    .build()
            })
            .build()

        val authClient = UpstoxV3MarketDataClient(
            tokenStorage = InMemoryUpstoxTokenStorage("expired_mock_token"),
            okHttpClient = unauthorizedHttp,
            clock = { istTimeMs(hour = 10, minute = 30, second = 0) }
        )
        authClient.connect()
        // Poll briefly for IO coroutine to process mocked synchronous HTTP 401 response
        val deadline = System.currentTimeMillis() + 3000L
        while (authClient.connectionState.value != UpstoxConnectionState.UNAUTHORIZED &&
            System.currentTimeMillis() < deadline
        ) {
            Thread.sleep(20L)
        }
        assertEquals(UpstoxConnectionState.UNAUTHORIZED, authClient.connectionState.value)
    }

    // -----------------------------------------------------------------
    // 12. No Delayed Fallback Marked LIVE & Unsupported Symbol Guard
    // -----------------------------------------------------------------
    @Test
    fun testDelayedFallbackNeverMarkedLiveAndUnsupportedSymbolsRejected() {
        val aggregator = UpstoxCandleAggregator()
        val now = istTimeMs(hour = 11, minute = 30, second = 0)
        val unsupportedRes = aggregator.onTick(tick(key = "^NSEI", ltp = 24500.0, tsMs = now), now)
        assertFalse(unsupportedRes.accepted)
        assertEquals(TickRejectionReason.UNSUPPORTED_INSTRUMENT, unsupportedRes.rejectionReason)

        val result = NiftyOptionSignalEngine.evaluateNiftySignal(
            cmp = 24500.0,
            bars15m = emptyList(),
            bars3m = emptyList(),
            dataStatus = DataStatus.DELAYED,
            lastUpdatedEpochMs = now,
            dataSource = "Delayed Public Feed",
            nowEpochMs = now
        )
        assertFalse(result.isLiveFreshData)
        assertFalse(result.dataStatus == DataStatus.LIVE)
        assertEquals(NiftySignalAction.WAIT, result.action)
    }

    // -----------------------------------------------------------------
    // 13. End-to-End Upstox Ticks -> Aggregator -> NiftyOptionSignalEngine
    // -----------------------------------------------------------------
    @Test
    fun testEndToEndUpstoxTicksToSignalEngineProducesBuyCeWithoutFabricatedVolume() {
        var virtualClock = istTimeMs(year = 2026, month = Calendar.DECEMBER, day = 2, hour = 9, minute = 15, second = 0)
        val client = UpstoxV3MarketDataClient(
            tokenStorage = InMemoryUpstoxTokenStorage("mock_token"),
            clock = { virtualClock }
        )

        val lastTickMs = feedTwoDayBullishSeries(
            aggregator = client.candleAggregator,
            injectDisconnectGap = false,
            onEmitTick = { tickObj ->
                virtualClock = tickObj.timestampEpochMs
                val bytes = UpstoxProtobufTestHelper.encodeIndexFullFeedResponse(
                    instrumentKey = tickObj.instrumentKey,
                    ltp = tickObj.ltp,
                    ltt = tickObj.timestampEpochMs,
                    cp = 24000.0
                )
                client.processBinaryBytes(bytes, virtualClock)
            }
        )

        assertEquals(UpstoxConnectionState.LIVE, client.connectionState.value)
        assertTrue(client.decodedTickCount.value > 300L)

        val snap15m = client.candleAggregator.getSnapshot(niftyKey, 15, lastTickMs)
        val snap3m = client.candleAggregator.getSnapshot(niftyKey, 3, lastTickMs)

        assertTrue("Expected >= 35 clean 15m candles, got ${snap15m.completedCandles.size}", snap15m.completedCandles.size >= 35)
        assertTrue("Expected >= 35 clean 3m candles, got ${snap3m.completedCandles.size}", snap3m.completedCandles.size >= 35)
        assertFalse(snap15m.hasIncompleteCandlesInRecentWindow)
        assertFalse(snap3m.hasIncompleteCandlesInRecentWindow)
        assertFalse(snap15m.hasMissingIntervalsInRecentWindow)
        assertFalse(snap3m.hasMissingIntervalsInRecentWindow)
        assertFalse("Index volume must NOT be fabricated", snap3m.isVolumeAvailable)

        val cmp = client.latestTicks.value[niftyKey]?.ltp ?: 0.0
        val ceCandidate = OptionContractCandidate(
            side = "CE", instrumentKey = "NSE_FO|E2E_CE", tradingLabel = "NIFTY 24400 CE",
            strikePrice = 24400.0, expiryDate = "2026-12-10", moneyness = "ATM",
            ltp = 120.0, prevClose = 100.0, changePct = 20.0,
            oi = 500_000L, prevOi = 450_000L, changeInOi = 50_000L, volume = 1_000_000L,
            iv = 14.0, bid = 119.5, ask = 120.5, bidQty = 750L, askQty = 750L,
            spreadPct = 0.8, buildup = OptionBuildupType.LONG_BUILDUP,
            delta = 0.52, gamma = 0.002, theta = -10.0, vega = 8.0,
            isLiquid = true, liquidityNote = "Liquid",
            entryZoneLow = 119.0, entryZoneHigh = 121.0, stopLoss = 100.8,
            target1 = 154.55, target2 = 168.0, riskRewardRatio = "1:1.8 / 2.5",
            invalidationLevel = "Spot SL",
            underlyingKey = "NSE_INDEX|Nifty 50",
            lotSize = 25,
            tickSize = 0.05,
            exchangeTimestampMs = lastTickMs - 1_000L,
            dataStatus = DataStatus.LIVE,
            isMasterVerified = true
        )
        val signal = NiftyOptionSignalEngine.evaluateFromUpstoxCandles(
            cmp = cmp,
            change = cmp - 24000.0,
            changePercent = ((cmp - 24000.0) / 24000.0) * 100.0,
            connectionState = client.connectionState.value,
            snapshot15m = snap15m,
            snapshot3m = snap3m,
            lastTickTimestampMs = client.lastTickTimestampMs.value,
            nowEpochMs = lastTickMs,
            selectedOptionCandidate = ceCandidate
        )

        assertTrue(signal.isLiveFreshData)
        assertEquals(DataStatus.LIVE, signal.dataStatus)
        assertEquals(TimeframeTrend.BULLISH, signal.primaryTrend15m)
        assertEquals(NiftySignalAction.BUY_CE, signal.action)
        assertEquals(NiftySignalTier.STRONG_BUY, signal.tier)
        assertEquals(0, signal.indicatorBreakdown.volumeScore)
        assertFalse(signal.indicatorBreakdown.isVolumeAvailable)
        assertNull(signal.indicatorBreakdown.volume3m)
        assertEquals(CandleOrigin.LOCALLY_AGGREGATED_UPSTOX_TICKS.labelEn, signal.candleOriginLabel)
        assertTrue(signal.dataSource.contains("UPSTOX V3"))
        assertTrue(signal.isPremiumBasedLevels)
        assertNotNull(signal.entryPrice)
        assertNotNull(signal.stopLoss)
        assertNotNull(signal.target1)
        assertNotNull(signal.target2)
        assertNotNull(signal.trailingStop)
        val risk = signal.entryPrice!! - signal.stopLoss!!
        assertEquals(120.5, signal.entryPrice, 0.05)
        assertEquals(signal.entryPrice + 1.8 * risk, signal.target1!!, 0.2)
        assertEquals(signal.entryPrice + 2.5 * risk, signal.target2!!, 0.2)
    }

    /**
     * Emits synthetic 30-second Upstox index ticks across 2 valid consecutive NSE trading days:
     * - Day 1: 2026-12-02 (Wed) 09:15:00 – 15:29:30 IST -> 25 clean 15m + 125 clean 3m candles
     * - Day 2: 2026-12-03 (Thu) 09:15:00 – 12:15:00 IST -> 12 clean 15m + 60 clean 3m candles
     * Total = 37 closed 15m candles & 185 closed 3m candles.
     */
    private fun feedTwoDayBullishSeries(
        aggregator: UpstoxCandleAggregator,
        injectDisconnectGap: Boolean,
        onEmitTick: ((UpstoxTick) -> Unit)? = null
    ): Long {
        var price = 24000.0
        var lastTs = 0L

        fun emit(tsMs: Long, ltp: Double) {
            val t = tick(key = niftyKey, ltp = ltp, tsMs = tsMs, volume = 0L)
            if (onEmitTick != null) {
                onEmitTick(t)
            } else {
                aggregator.onTick(t, tsMs)
            }
            lastTs = tsMs
        }

        // Day 1: Wed 2026-12-02 [09:15:00 .. 15:29:30] -> 750 ticks (30s interval)
        val day1Start = istTimeMs(year = 2026, month = Calendar.DECEMBER, day = 2, hour = 9, minute = 15, second = 0)
        for (i in 0 until 750) {
            val ts = day1Start + i * 30_000L
            price += 0.65
            emit(ts, price)
        }

        // Day 2: Thu 2026-12-03 [09:15:00 .. 12:14:30] -> 360 ticks (30s interval)
        val day2Start = istTimeMs(year = 2026, month = Calendar.DECEMBER, day = 3, hour = 9, minute = 15, second = 0)
        for (i in 0 until 360) {
            val ts = day2Start + i * 30_000L
            if (injectDisconnectGap && i == 345) {
                aggregator.onDisconnected(ts)
            }
            price += 0.85
            emit(ts, price)
        }

        // Open 12:15:00 bucket cleanly so the 12:00..12:15 (15m) & 12:12..12:15 (3m) candles finalize
        val closeTickTs = istTimeMs(year = 2026, month = Calendar.DECEMBER, day = 3, hour = 12, minute = 15, second = 0)
        price += 1.0
        emit(closeTickTs, price)
        return lastTs
    }

    @Test
    fun testHistoricalBootstrapWith35OrMoreClosedCandles() {
        val aggregator = UpstoxCandleAggregator()
        val client = UpstoxHistoricalClient(InMemoryUpstoxTokenStorage("mock_token"))
        val mockHistoricalJson = buildMockHistoricalCandleJson(count = 40, timeframeMinutes = 15)

        val parsedCandles = client.parseHistoricalResponse(mockHistoricalJson, niftyKey, 15)
        assertEquals(40, parsedCandles.size)
        assertTrue(parsedCandles.all { it.origin == CandleOrigin.OFFICIAL_EXCHANGE_OHLC && it.isClosed })

        aggregator.seedHistoricalCandles(niftyKey, 15, parsedCandles)
        val snap = aggregator.getSnapshot(niftyKey, 15, istTimeMs(hour = 12, minute = 0, second = 0))
        assertEquals(40, snap.completedCandles.size)
        assertTrue(snap.completedCandles.all { it.origin == CandleOrigin.OFFICIAL_EXCHANGE_OHLC })
    }

    @Test
    fun testHistoricalToLiveTransitionAndContinuity() {
        val aggregator = UpstoxCandleAggregator()
        val client = UpstoxHistoricalClient(InMemoryUpstoxTokenStorage("mock_token"))
        val mockHistoricalJson = buildMockHistoricalCandleJson(count = 35, timeframeMinutes = 3)
        val historicalCandles = client.parseHistoricalResponse(mockHistoricalJson, niftyKey, 3)

        aggregator.seedHistoricalCandles(niftyKey, 3, historicalCandles)
        assertEquals(35, aggregator.getSnapshot(niftyKey, 3, istTimeMs(hour = 11, minute = 0, second = 0)).completedCandles.size)

        val lastHistCandle = historicalCandles.last()
        val liveTickTime = lastHistCandle.bucketEndEpochMs + 30_000L
        aggregator.onConnected(liveTickTime)
        val liveRes = aggregator.onTick(tick(niftyKey, ltp = 24800.0, tsMs = liveTickTime), liveTickTime)
        assertTrue(liveRes.accepted)

        val snap = aggregator.getSnapshot(niftyKey, 3, liveTickTime)
        assertEquals(35, snap.completedCandles.size)
        assertEquals(CandleOrigin.OFFICIAL_EXCHANGE_OHLC, snap.completedCandles.first().origin)
        assertNotNull(snap.formingCandle)
        assertEquals(CandleOrigin.LOCALLY_AGGREGATED_UPSTOX_TICKS, snap.formingCandle!!.origin)
    }

    @Test
    fun testHistoricalDataNeverLabelledLive() {
        val client = UpstoxHistoricalClient(InMemoryUpstoxTokenStorage("mock_token"))
        val mockJson = buildMockHistoricalCandleJson(count = 5, timeframeMinutes = 15)
        val candles = client.parseHistoricalResponse(mockJson, niftyKey, 15)

        for (c in candles) {
            assertEquals(CandleOrigin.OFFICIAL_EXCHANGE_OHLC, c.origin)
            assertFalse(c.origin == CandleOrigin.LOCALLY_AGGREGATED_UPSTOX_TICKS)
        }
    }

    private fun buildMockHistoricalCandleJson(count: Int, timeframeMinutes: Int): String {
        val startMs = istTimeMs(year = 2026, month = Calendar.DECEMBER, day = 1, hour = 9, minute = 15, second = 0)
        val stepMs = timeframeMinutes * 60_000L
        var p = 24000.0
        val sb = StringBuilder()
        sb.append("{\"status\":\"success\",\"data\":{\"candles\":[")

        for (i in 0 until count) {
            val bucketStart = startMs + (i * stepMs)
            val timeStr = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("Asia/Kolkata")
            }.format(java.util.Date(bucketStart))

            p += 5.0
            if (i > 0) sb.append(",")
            sb.append("[\"$timeStr\",$p,${p + 4.0},${p - 3.0},${p + 2.0},100000,0]")
        }
        sb.append("]}}")
        return sb.toString()
    }

    @Test
    fun testV3HistoricalEndpointUrlConstructionFor3mAnd15m() {
        var requestedUrl = ""
        val interceptor = okhttp3.Interceptor { chain ->
            requestedUrl = chain.request().url.toString()
            okhttp3.Response.Builder()
                .request(chain.request())
                .protocol(okhttp3.Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(okhttp3.ResponseBody.create("application/json".toMediaType(), buildMockHistoricalCandleJson(5, 3)))
                .build()
        }
        val httpClient = OkHttpClient.Builder().addInterceptor(interceptor).build()
        val client = UpstoxHistoricalClient(InMemoryUpstoxTokenStorage("mock_token"), httpClient)

        client.fetchHistoricalCandles(niftyKey, 3, "2026-12-03", "2026-11-01")
        assertTrue("URL must point to official V3 3-minute endpoint", requestedUrl.contains("/v3/historical-candle/NSE_INDEX%7CNifty%2050/minutes/3/2026-12-03/2026-11-01"))

        client.fetchHistoricalCandles(niftyKey, 15, "2026-12-03", "2026-11-01")
        assertTrue("URL must point to official V3 15-minute endpoint", requestedUrl.contains("/v3/historical-candle/NSE_INDEX%7CNifty%2050/minutes/15/2026-12-03/2026-11-01"))
    }

    @Test
    fun testV3HistoricalHttp401UnauthorizedHandling() {
        val interceptor = okhttp3.Interceptor { chain ->
            okhttp3.Response.Builder()
                .request(chain.request())
                .protocol(okhttp3.Protocol.HTTP_1_1)
                .code(401)
                .message("Unauthorized")
                .body(okhttp3.ResponseBody.create("application/json".toMediaType(), """{"status":"error"}"""))
                .build()
        }
        val httpClient = OkHttpClient.Builder().addInterceptor(interceptor).build()
        val client = UpstoxHistoricalClient(InMemoryUpstoxTokenStorage("expired_token"), httpClient)

        val candles = client.fetchHistoricalCandles(niftyKey, 15, "2026-12-03")
        assertTrue("HTTP 401 must return empty list safely without throwing", candles.isEmpty())
    }

    @Test
    fun testV3HistoricalEmptyAndInvalidIntervalHandling() {
        val interceptor = okhttp3.Interceptor { chain ->
            okhttp3.Response.Builder()
                .request(chain.request())
                .protocol(okhttp3.Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(okhttp3.ResponseBody.create("application/json".toMediaType(), """{"status":"success","data":{"candles":[]}}"""))
                .build()
        }
        val httpClient = OkHttpClient.Builder().addInterceptor(interceptor).build()
        val client = UpstoxHistoricalClient(InMemoryUpstoxTokenStorage("mock_token"), httpClient)

        val emptyCandles = client.fetchHistoricalCandles(niftyKey, 15, "2026-12-03")
        assertTrue(emptyCandles.isEmpty())

        val invalidIntervalCandles = client.fetchHistoricalCandles(niftyKey, 5, "2026-12-03")
        assertTrue("Invalid interval must return empty list", invalidIntervalCandles.isEmpty())
    }

    @Test
    fun testV3HistoricalBootstrapWith35PlusClosedCandles() {
        val interceptor = okhttp3.Interceptor { chain ->
            okhttp3.Response.Builder()
                .request(chain.request())
                .protocol(okhttp3.Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(okhttp3.ResponseBody.create("application/json".toMediaType(), buildMockHistoricalCandleJson(38, 15)))
                .build()
        }
        val httpClient = OkHttpClient.Builder().addInterceptor(interceptor).build()
        val client = UpstoxHistoricalClient(InMemoryUpstoxTokenStorage("mock_token"), httpClient)

        val candles = client.fetchHistoricalCandles(niftyKey, 15, "2026-12-03")
        assertEquals(38, candles.size)
        assertTrue(candles.all { it.isClosed && it.origin == CandleOrigin.OFFICIAL_EXCHANGE_OHLC })
    }

    @Test
    fun testOfficialOhlcHealingReplacesIncompleteLocalCandleAndPreservesCleanAndForming() {
        val aggregator = UpstoxCandleAggregator()
        val t0 = istTimeMs(hour = 9, minute = 15, second = 0)
        val t1 = istTimeMs(hour = 9, minute = 18, second = 0)

        // Force an incomplete local candle at t0
        aggregator.onTick(tick(niftyKey, ltp = 24000.0, tsMs = t0 + 30_000L), t0 + 30_000L)
        aggregator.onDisconnected(t0 + 60_000L)
        aggregator.onConnected(t1)
        aggregator.onTick(tick(niftyKey, ltp = 24050.0, tsMs = t1), t1)

        val snapBefore = aggregator.getSnapshot(niftyKey, 3, t1)
        assertEquals(1, snapBefore.completedCandles.size)
        assertTrue(snapBefore.completedCandles.first().isIncomplete)

        val officialCandle = com.example.data.remote.upstox.AggregatedUpstoxCandle(
            instrumentKey = niftyKey,
            timeframeMinutes = 3,
            bucketStartEpochMs = t0,
            bucketEndEpochMs = t1,
            open = 24000.0,
            high = 24100.0,
            low = 23950.0,
            close = 24080.0,
            lastTickTimestampEpochMs = t1 - 1000L,
            tickCount = 15,
            isClosed = true,
            isIncomplete = false,
            origin = CandleOrigin.OFFICIAL_EXCHANGE_OHLC
        )

        aggregator.seedHistoricalCandles(niftyKey, 3, listOf(officialCandle))

        val snapAfter = aggregator.getSnapshot(niftyKey, 3, t1)
        assertEquals(1, snapAfter.completedCandles.size)
        val healed = snapAfter.completedCandles.first()
        assertFalse(healed.isIncomplete)
        assertEquals(CandleOrigin.OFFICIAL_EXCHANGE_OHLC, healed.origin)
        assertEquals(24080.0, healed.close, 0.0001)
    }

    @Test
    fun testHistoricalWarmupPlusLiveTicksReachesLiveCompleteWithout35LiveCandles() {
        val aggregator = UpstoxCandleAggregator()
        val client = UpstoxHistoricalClient(InMemoryUpstoxTokenStorage("mock_token"))
        val mockJson = buildMockHistoricalCandleJson(count = 35, timeframeMinutes = 3)
        val histCandles = client.parseHistoricalResponse(mockJson, niftyKey, 3)

        aggregator.seedHistoricalCandles(niftyKey, 3, histCandles)
        val snapHist = aggregator.getSnapshot(niftyKey, 3, istTimeMs(hour = 11, minute = 0, second = 0))
        assertEquals(35, snapHist.completedCandles.size)

        val liveTs = histCandles.last().bucketEndEpochMs + 10_000L
        aggregator.onConnected(liveTs)
        aggregator.onTick(tick(niftyKey, ltp = 26000.0, tsMs = liveTs), liveTs)

        val snapLive = aggregator.getSnapshot(niftyKey, 3, liveTs)
        assertEquals(35, snapLive.completedCandles.size)
        assertEquals(CandleSeriesStatus.LIVE_COMPLETE, snapLive.status)
    }
}
