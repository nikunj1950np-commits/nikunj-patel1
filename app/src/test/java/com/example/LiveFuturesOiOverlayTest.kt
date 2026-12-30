package com.example

import com.example.data.remote.upstox.LIVE_FUTURES_TICK_MAX_AGE_MS
import com.example.data.remote.upstox.LiveFuturesOi
import com.example.data.remote.upstox.UpstoxTick
import com.example.data.remote.upstox.liveFuturesOiFromTick
import com.example.data.remote.upstox.withLiveFuturesOi
import com.example.domain.model.DataStatus
import com.example.domain.model.DerivativesChainSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

class LiveFuturesOiOverlayTest {

    private val nowMs: Long = Instant.parse("2026-12-29T04:30:00Z").toEpochMilli() // 10:00 IST, market open
    private val futuresKey = "NSE_FO|35000"

    private fun tick(ts: Long, oi: Long? = 1_100_000L) = UpstoxTick(
        instrumentKey = futuresKey,
        ltp = 24_500.0,
        volume = 10_000L,
        timestampEpochMs = ts,
        openInterest = oi
    )

    private fun snapshot(status: DataStatus, lastUpdated: Long) = DerivativesChainSnapshot(
        indexName = "NIFTY 50",
        futuresOi = null,
        futuresOiChangePct = null,
        pcr = 1.1,
        maxPainStrike = 24_500.0,
        highestCallOiStrike = 24_600.0,
        highestPutOiStrike = 24_400.0,
        callWritingChange = null,
        putWritingChange = null,
        dataStatus = status,
        source = "Upstox V3 Live Derivatives (WS FULL)",
        lastUpdatedEpochMs = lastUpdated,
        statusNote = "test"
    )

    @Test
    fun `fresh tick gives current OI and change percent against previous OI`() {
        val live = liveFuturesOiFromTick(tick(nowMs - 1_000L), 1_000_000L, nowMs, isMarketOpen = true)
        assertEquals(1_100_000L, live?.futuresOi)
        assertEquals(10.0, live?.futuresOiChangePct ?: Double.NaN, 1e-9)
        assertEquals(nowMs - 1_000L, live?.tickTimestampMs)
    }

    @Test
    fun `market closed returns null`() {
        assertNull(liveFuturesOiFromTick(tick(nowMs - 1_000L), 1_000_000L, nowMs, isMarketOpen = false))
    }

    @Test
    fun `missing tick returns null`() {
        assertNull(liveFuturesOiFromTick(null, 1_000_000L, nowMs, isMarketOpen = true))
    }

    @Test
    fun `stale tick returns null`() {
        val stale = tick(nowMs - LIVE_FUTURES_TICK_MAX_AGE_MS - 1L)
        assertNull(liveFuturesOiFromTick(stale, 1_000_000L, nowMs, isMarketOpen = true))
    }

    @Test
    fun `tick beyond clock-skew tolerance is rejected but small skew is accepted`() {
        assertNull(liveFuturesOiFromTick(tick(nowMs + 5_000L), 1_000_000L, nowMs, isMarketOpen = true))
        assertEquals(
            1_100_000L,
            liveFuturesOiFromTick(tick(nowMs + 2_000L), 1_000_000L, nowMs, isMarketOpen = true)?.futuresOi
        )
    }

    @Test
    fun `tick without open interest returns null`() {
        assertNull(liveFuturesOiFromTick(tick(nowMs - 1_000L, oi = null), 1_000_000L, nowMs, isMarketOpen = true))
    }

    @Test
    fun `missing or zero previous OI returns null`() {
        assertNull(liveFuturesOiFromTick(tick(nowMs - 1_000L), null, nowMs, isMarketOpen = true))
        assertNull(liveFuturesOiFromTick(tick(nowMs - 1_000L), 0L, nowMs, isMarketOpen = true))
    }

    @Test
    fun `live snapshot takes futures OI and the older of the two timestamps`() {
        val option = nowMs - 10_000L
        val futures = LiveFuturesOi(futuresOi = 1_100_000L, futuresOiChangePct = 10.0, tickTimestampMs = nowMs - 1_000L)
        val merged = snapshot(DataStatus.LIVE, option).withLiveFuturesOi(futures)
        assertEquals(1_100_000L, merged.futuresOi)
        assertEquals(10.0, merged.futuresOiChangePct ?: Double.NaN, 1e-9)
        assertEquals(option, merged.lastUpdatedEpochMs)
        assertEquals(DataStatus.LIVE, merged.dataStatus)
    }

    @Test
    fun `futures tick older than the option chain pulls the timestamp back`() {
        val option = nowMs - 1_000L
        val futures = LiveFuturesOi(futuresOi = 1_100_000L, futuresOiChangePct = 10.0, tickTimestampMs = nowMs - 20_000L)
        assertEquals(nowMs - 20_000L, snapshot(DataStatus.LIVE, option).withLiveFuturesOi(futures).lastUpdatedEpochMs)
    }

    @Test
    fun `REST snapshot never takes futures OI`() {
        val futures = LiveFuturesOi(futuresOi = 1_100_000L, futuresOiChangePct = 10.0, tickTimestampMs = nowMs - 1_000L)
        val rest = snapshot(DataStatus.REST_SNAPSHOT, nowMs - 1_000L)
        val merged = rest.withLiveFuturesOi(futures)
        assertNull(merged.futuresOi)
        assertNull(merged.futuresOiChangePct)
        assertEquals(rest, merged)
    }

    @Test
    fun `null live value leaves the LIVE snapshot unchanged`() {
        val live = snapshot(DataStatus.LIVE, nowMs - 1_000L)
        assertEquals(live, live.withLiveFuturesOi(null))
    }
}
