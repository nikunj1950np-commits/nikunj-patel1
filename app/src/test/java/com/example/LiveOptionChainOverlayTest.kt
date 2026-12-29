package com.example

import com.example.data.remote.upstox.LIVE_OPTION_CHAIN_SOURCE
import com.example.data.remote.upstox.UpstoxOptionApiStatus
import com.example.data.remote.upstox.UpstoxOptionChainResult
import com.example.data.remote.upstox.UpstoxOptionLegData
import com.example.data.remote.upstox.UpstoxOptionStrikeEntry
import com.example.data.remote.upstox.UpstoxTick
import com.example.data.remote.upstox.toDerivativesChainSnapshotWithLiveTicks
import com.example.domain.model.DataStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class LiveOptionChainOverlayTest {

    private val openMarketMs = ZonedDateTime.of(2026, 12, 29, 10, 15, 0, 0, ZoneId.of("Asia/Kolkata"))
        .toInstant().toEpochMilli()

    private fun leg(key: String, prevOi: Long?) = UpstoxOptionLegData(
        instrumentKey = key,
        ltp = 100.0,
        closePrice = 95.0,
        priceChange = 5.0,
        volume = 1_000L,
        oi = 1L,
        prevOi = prevOi,
        changeInOi = null,
        bidPrice = null,
        bidQty = null,
        askPrice = null,
        askQty = null,
        delta = null,
        gamma = null,
        theta = null,
        vega = null,
        iv = null,
        pop = null
    )

    private fun chain(strikeCount: Int, fetchedAtMs: Long = openMarketMs - 5_000L) = UpstoxOptionChainResult(
        instrumentKey = "NSE_INDEX|Nifty 50",
        expiryDate = "2026-12-31",
        availableExpiries = listOf("2026-12-31"),
        lotSize = 75,
        apiStatus = UpstoxOptionApiStatus.SUCCESS,
        strikes = (0 until strikeCount).map { i ->
            UpstoxOptionStrikeEntry(
                strikePrice = 24_000.0 + i * 50,
                expiry = "2026-12-31",
                underlyingKey = "NSE_INDEX|Nifty 50",
                underlyingSpotPrice = 24_100.0,
                pcr = null,
                callOption = leg("NSE_FO|CE$i", prevOi = 90L),
                putOption = leg("NSE_FO|PE$i", prevOi = 140L)
            )
        },
        underlyingSpotPrice = 24_100.0,
        apiReportedPcr = null,
        fetchedAtMs = fetchedAtMs
    )

    private fun tick(key: String, oi: Long, ts: Long) = UpstoxTick(
        instrumentKey = key,
        ltp = 110.0,
        volume = 500L,
        timestampEpochMs = ts,
        openInterest = oi
    )

    /** Fresh ticks for every CE (oi 100) and PE (oi 150) leg of [strikeCount] strikes. */
    private fun allLegTicks(strikeCount: Int, ts: Long): Map<String, UpstoxTick> {
        val map = mutableMapOf<String, UpstoxTick>()
        for (i in 0 until strikeCount) {
            map["NSE_FO|CE$i"] = tick("NSE_FO|CE$i", oi = 100L, ts = ts)
            map["NSE_FO|PE$i"] = tick("NSE_FO|PE$i", oi = 150L, ts = ts)
        }
        return map
    }

    @Test
    fun `full fresh coverage is LIVE, uses tick OI and oldest tick timestamp`() {
        val ticks = allLegTicks(10, ts = openMarketMs - 2_000L)
        val snap = chain(10).toDerivativesChainSnapshotWithLiveTicks("NIFTY 50", ticks, openMarketMs)

        assertEquals(DataStatus.LIVE, snap.dataStatus)
        assertEquals(LIVE_OPTION_CHAIN_SOURCE, snap.source)
        assertEquals(openMarketMs - 2_000L, snap.lastUpdatedEpochMs)
        // Put OI 150 per strike vs call OI 100 per strike -> PCR 1.5 (tick OI, not REST OI of 1)
        assertEquals(1.5, snap.pcr!!, 0.01)
    }

    @Test
    fun `partial coverage below 90 percent stays REST and is not LIVE`() {
        // Only the first 4 strikes (8 of 20 legs = 40%) have fresh ticks
        val ticks = allLegTicks(4, ts = openMarketMs - 2_000L)
        val snap = chain(10).toDerivativesChainSnapshotWithLiveTicks("NIFTY 50", ticks, openMarketMs)

        assertNotEquals(DataStatus.LIVE, snap.dataStatus)
        assertNotEquals(LIVE_OPTION_CHAIN_SOURCE, snap.source)
    }

    @Test
    fun `stale ticks older than the max age are not counted as LIVE`() {
        val ticks = allLegTicks(10, ts = openMarketMs - 300_000L)
        val snap = chain(10).toDerivativesChainSnapshotWithLiveTicks("NIFTY 50", ticks, openMarketMs)

        assertNotEquals(DataStatus.LIVE, snap.dataStatus)
    }

    @Test
    fun `ticks far in the future are ignored and not LIVE`() {
        val ticks = allLegTicks(10, ts = openMarketMs + 30_000L)
        val snap = chain(10).toDerivativesChainSnapshotWithLiveTicks("NIFTY 50", ticks, openMarketMs)

        assertNotEquals(DataStatus.LIVE, snap.dataStatus)
    }

    @Test
    fun `closed market is never LIVE even with fresh ticks`() {
        val closedMs = ZonedDateTime.of(2026, 12, 29, 20, 0, 0, 0, ZoneId.of("Asia/Kolkata"))
            .toInstant().toEpochMilli()
        val ticks = allLegTicks(10, ts = closedMs - 2_000L)
        val snap = chain(10, fetchedAtMs = closedMs - 5_000L)
            .toDerivativesChainSnapshotWithLiveTicks("NIFTY 50", ticks, closedMs)

        assertNotEquals(DataStatus.LIVE, snap.dataStatus)
    }
}
