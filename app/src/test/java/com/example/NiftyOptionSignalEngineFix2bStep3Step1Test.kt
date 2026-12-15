package com.example

import com.example.domain.engine.NiftyOptionSignalEngine
import com.example.domain.engine.OhlcvBar
import com.example.domain.model.DataStatus
import com.example.domain.model.NiftySignalAction
import com.example.domain.model.NiftySignalTier
import com.example.domain.model.TimeframeTrend
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NiftyOptionSignalEngineFix2bStep3Step1Test {

    private val nowMs = 1_700_022_600_000L // 15-Nov-2023, 10:00 AM IST (Valid live session)
    private val nowSec = nowMs / 1000L

    private fun generateBars(count: Int, startPrice: Double, step: Double, intervalSec: Long = 180L): List<OhlcvBar> {
        val bars = mutableListOf<OhlcvBar>()
        val firstStart = nowSec - (count.toLong() * intervalSec)
        var current = startPrice
        for (i in 0 until count) {
            val open = current
            val close = current + step
            bars.add(
                OhlcvBar(
                    timestampSec = firstStart + i * intervalSec,
                    open = open,
                    high = maxOf(open, close) + 2.0,
                    low = minOf(open, close) - 2.0,
                    close = close,
                    volume = 150_000L
                )
            )
            current = close
        }
        return bars
    }

    @Test
    fun testInvalidCmpFailsClosedNoTradeUnavailable() {
        val bars15m = generateBars(40, 24000.0, 5.0, 900L)
        val bars3m = generateBars(40, 24200.0, 2.0, 180L)

        val invalidCmps = listOf(0.0, -24000.0, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)
        for (cmp in invalidCmps) {
            val res = NiftyOptionSignalEngine.evaluateNiftySignal(
                cmp = cmp,
                bars15m = bars15m,
                bars3m = bars3m,
                dataStatus = DataStatus.LIVE,
                lastUpdatedEpochMs = nowMs,
                dataSource = "Test",
                nowEpochMs = nowMs
            )
            assertEquals("CMP $cmp must yield NO_TRADE", NiftySignalAction.NO_TRADE, res.action)
            assertEquals("CMP $cmp must yield UNAVAILABLE status", DataStatus.UNAVAILABLE, res.dataStatus)
            assertEquals("Score must be 0", 0, res.signalStrengthScore)
            assertNull("Entry price must be null", res.entryPrice)
            assertNull("Stop loss must be null", res.stopLoss)
            assertNull("Target 1 must be null", res.target1)
            assertNull("Target 2 must be null", res.target2)
            assertNull("Exit alert must be null", res.exitAlertReason)
            assertTrue("Confirmations must be empty", res.confirmations.isEmpty())
        }
    }

    @Test
    fun testInvalidOrMissingTimestampFailsClosedNoTrade() {
        val bars15m = generateBars(40, 24000.0, 5.0, 900L)
        val bars3m = generateBars(40, 24200.0, 2.0, 180L)

        val invalidTimestamps = listOf(0L, -1000L, nowMs + 120_000L) // 0, negative, or 2 minutes in future
        for (ts in invalidTimestamps) {
            val res = NiftyOptionSignalEngine.evaluateNiftySignal(
                cmp = 24300.0,
                bars15m = bars15m,
                bars3m = bars3m,
                dataStatus = DataStatus.LIVE,
                lastUpdatedEpochMs = ts,
                dataSource = "Test",
                nowEpochMs = nowMs
            )
            assertEquals("Timestamp $ts must yield NO_TRADE", NiftySignalAction.NO_TRADE, res.action)
            assertEquals("Timestamp $ts must yield UNAVAILABLE status", DataStatus.UNAVAILABLE, res.dataStatus)
            assertEquals("Score must be 0", 0, res.signalStrengthScore)
            assertNull(res.entryPrice)
            assertNull(res.stopLoss)
            assertNull(res.exitAlertReason)
            assertTrue(res.confirmations.isEmpty())
        }
    }

    @Test
    fun testDelayedStaleEodCachedYieldsWaitWithHonestStatus() {
        val bars15m = generateBars(40, 24000.0, 5.0, 900L)
        val bars3m = generateBars(40, 24200.0, 2.0, 180L)

        val statuses = listOf(DataStatus.DELAYED, DataStatus.STALE, DataStatus.EOD)
        for (st in statuses) {
            val res = NiftyOptionSignalEngine.evaluateNiftySignal(
                cmp = 24300.0,
                bars15m = bars15m,
                bars3m = bars3m,
                dataStatus = st,
                lastUpdatedEpochMs = nowMs,
                dataSource = "Test",
                nowEpochMs = nowMs
            )
            assertEquals("Status $st must yield WAIT action", NiftySignalAction.WAIT, res.action)
            assertEquals("Status $st must preserve honest status", st, res.dataStatus)
            assertFalse("isLiveFreshData must be false", res.isLiveFreshData)
            assertEquals("Score must be 0", 0, res.signalStrengthScore)
            assertNull(res.entryPrice)
            assertNull(res.stopLoss)
            assertNull(res.exitAlertReason)
            assertTrue(res.confirmations.isEmpty())
        }

        // Test cached separately via isFromCache = true
        val cachedRes = NiftyOptionSignalEngine.evaluateNiftySignal(
            cmp = 24300.0,
            bars15m = bars15m,
            bars3m = bars3m,
            dataStatus = DataStatus.LIVE,
            lastUpdatedEpochMs = nowMs,
            dataSource = "Test",
            nowEpochMs = nowMs,
            isFromCache = true
        )
        assertEquals(NiftySignalAction.WAIT, cachedRes.action)
        assertFalse(cachedRes.isLiveFreshData)
        assertEquals(0, cachedRes.signalStrengthScore)
        assertNull(cachedRes.entryPrice)
    }

    @Test
    fun testValidLiveSessionSucceedsNormalEvaluation() {
        val bars15m = generateBars(40, 24000.0, 8.0, 900L)
        val bars3m = generateBars(40, 24200.0, 4.0, 180L)

        val res = NiftyOptionSignalEngine.evaluateNiftySignal(
            cmp = 24360.0,
            change = 120.0,
            changePercent = 0.5,
            bars15m = bars15m,
            bars3m = bars3m,
            dataStatus = DataStatus.LIVE,
            lastUpdatedEpochMs = nowMs,
            dataSource = "Upstox V3",
            nowEpochMs = nowMs
        )
        assertTrue("Valid live session should produce fresh data", res.isLiveFreshData)
        assertEquals(DataStatus.LIVE, res.dataStatus)
    }
}
