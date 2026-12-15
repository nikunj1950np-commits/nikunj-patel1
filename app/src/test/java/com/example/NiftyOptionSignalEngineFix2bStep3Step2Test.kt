package com.example

import com.example.domain.engine.NiftyOptionSignalEngine
import com.example.domain.engine.OhlcvBar
import com.example.domain.model.DataStatus
import com.example.domain.model.NiftySignalAction
import com.example.domain.model.TimeframeTrend
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NiftyOptionSignalEngineFix2bStep3Step2Test {

    private val nowMs = 1_700_022_600_000L // 15-Nov-2023, 10:00 AM IST
    private val nowSec = nowMs / 1000L

    private fun generateClosedBars(count: Int, startPrice: Double, step: Double, intervalSec: Long = 180L): List<OhlcvBar> {
        val bars = mutableListOf<OhlcvBar>()
        val firstStart = nowSec - 7200L - (count.toLong() * intervalSec)
        var current = startPrice
        for (i in 0 until count) {
            val open = current
            val close = current + step
            val high = maxOf(open, close) + 2.0
            val low = minOf(open, close) - 2.0
            bars.add(
                OhlcvBar(
                    timestampSec = firstStart + i * intervalSec,
                    open = open,
                    high = high,
                    low = low,
                    close = close,
                    volume = 150_000L
                )
            )
            current = close
        }
        return bars
    }

    @Test
    fun testInvalidOhlcAndNegativeVolumeRejected() {
        val baseBars = generateClosedBars(40, 24000.0, 2.0, 180L)
        val invalidBar = OhlcvBar(
            timestampSec = nowSec - 3600L,
            open = 24100.0,
            high = 24050.0, // Invalid: high < open/close
            low = 24090.0,
            close = 24110.0,
            volume = 100_000L
        )
        val negativeVolBar = OhlcvBar(
            timestampSec = nowSec - 3500L,
            open = 24100.0,
            high = 24150.0,
            low = 24090.0,
            close = 24110.0,
            volume = -100L // Invalid negative volume
        )

        val res1 = NiftyOptionSignalEngine.evaluateNiftySignal(
            cmp = 24200.0,
            bars15m = generateClosedBars(40, 24000.0, 5.0, 900L),
            bars3m = baseBars + invalidBar,
            dataStatus = DataStatus.LIVE,
            lastUpdatedEpochMs = nowMs,
            dataSource = "Test",
            nowEpochMs = nowMs
        )
        assertEquals(NiftySignalAction.NO_TRADE, res1.action)
        assertTrue(res1.invalidationReasons.any { it.contains("Invalid") || it.contains("Insufficient") })

        val res2 = NiftyOptionSignalEngine.evaluateNiftySignal(
            cmp = 24200.0,
            bars15m = generateClosedBars(40, 24000.0, 5.0, 900L),
            bars3m = baseBars + negativeVolBar,
            dataStatus = DataStatus.LIVE,
            lastUpdatedEpochMs = nowMs,
            dataSource = "Test",
            nowEpochMs = nowMs
        )
        assertEquals(NiftySignalAction.NO_TRADE, res2.action)
    }

    @Test
    fun testLegitimateZeroVolumeUnavailableSemantics() {
        val bars15m = generateClosedBars(40, 24000.0, 5.0, 900L)
        val bars3m = generateClosedBars(40, 24200.0, 2.0, 180L).map {
            it.copy(volume = 0L)
        }

        val res = NiftyOptionSignalEngine.evaluateNiftySignal(
            cmp = 24300.0,
            bars15m = bars15m,
            bars3m = bars3m,
            dataStatus = DataStatus.LIVE,
            lastUpdatedEpochMs = nowMs,
            dataSource = "Test Spot Index",
            nowEpochMs = nowMs,
            isVolumeAvailable = false
        )
        assertFalse(res.indicatorBreakdown.isVolumeAvailable)
    }

    @Test
    fun testDuplicateAndOutOfOrderTimestampsRejected() {
        val bars15m = generateClosedBars(40, 24000.0, 5.0, 900L)
        val normal3m = generateClosedBars(38, 24200.0, 2.0, 180L)
        // Duplicate timestamp
        val dupBar = normal3m.last().copy()
        val outOfOrderBar = normal3m.last().copy(timestampSec = normal3m.last().timestampSec - 300L)

        val res1 = NiftyOptionSignalEngine.evaluateNiftySignal(
            cmp = 24300.0,
            bars15m = bars15m,
            bars3m = normal3m + dupBar,
            dataStatus = DataStatus.LIVE,
            lastUpdatedEpochMs = nowMs,
            dataSource = "Test",
            nowEpochMs = nowMs
        )
        assertEquals(NiftySignalAction.NO_TRADE, res1.action)

        val res2 = NiftyOptionSignalEngine.evaluateNiftySignal(
            cmp = 24300.0,
            bars15m = bars15m,
            bars3m = normal3m + outOfOrderBar,
            dataStatus = DataStatus.LIVE,
            lastUpdatedEpochMs = nowMs,
            dataSource = "Test",
            nowEpochMs = nowMs
        )
        assertEquals(NiftySignalAction.NO_TRADE, res2.action)
    }

    @Test
    fun testFutureAndFormingCandlesExcluded() {
        val bars15m = generateClosedBars(40, 24000.0, 5.0, 900L)
        val closed3m = generateClosedBars(38, 24200.0, 2.0, 180L)
        // Future candle
        val futureBar = OhlcvBar(
            timestampSec = nowSec + 3600L,
            open = 24300.0, high = 24350.0, low = 24290.0, close = 24320.0, volume = 100_000L
        )
        // Forming candle (ends after nowSec)
        val formingBar = OhlcvBar(
            timestampSec = nowSec - 60L,
            open = 24300.0, high = 24350.0, low = 24290.0, close = 24320.0, volume = 100_000L
        )

        val res = NiftyOptionSignalEngine.evaluateNiftySignal(
            cmp = 24300.0,
            bars15m = bars15m,
            bars3m = closed3m + futureBar + formingBar,
            dataStatus = DataStatus.LIVE,
            lastUpdatedEpochMs = nowMs,
            dataSource = "Test",
            nowEpochMs = nowMs
        )
        assertEquals(NiftySignalAction.NO_TRADE, res.action)
    }

    @Test
    fun testAbnormalGapsBlockDirectionalSignals() {
        val bars15m = generateClosedBars(40, 24000.0, 5.0, 900L)
        val normal3m = generateClosedBars(39, 24200.0, 2.0, 180L)
        // Insert abnormal 30-minute gap inside active session
        val gappedBar = OhlcvBar(
            timestampSec = normal3m.last().timestampSec + 1800L,
            open = 24300.0, high = 24350.0, low = 24290.0, close = 24320.0, volume = 100_000L
        )

        val res = NiftyOptionSignalEngine.evaluateNiftySignal(
            cmp = 24300.0,
            bars15m = bars15m,
            bars3m = normal3m + gappedBar,
            dataStatus = DataStatus.LIVE,
            lastUpdatedEpochMs = nowMs,
            dataSource = "Test",
            nowEpochMs = nowMs
        )
        assertEquals(NiftySignalAction.NO_TRADE, res.action)
    }

    @Test
    fun testInsufficientValidClosedBarsFailsClosed() {
        val shortBars = generateClosedBars(10, 24000.0, 2.0, 180L)

        val res = NiftyOptionSignalEngine.evaluateNiftySignal(
            cmp = 24100.0,
            bars15m = shortBars,
            bars3m = shortBars,
            dataStatus = DataStatus.LIVE,
            lastUpdatedEpochMs = nowMs,
            dataSource = "Test",
            nowEpochMs = nowMs
        )
        assertEquals(NiftySignalAction.NO_TRADE, res.action)
        assertTrue(res.invalidationReasons.any { it.contains("Insufficient valid closed candle series") })
    }
}
