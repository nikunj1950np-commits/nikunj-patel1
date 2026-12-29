package com.example

import com.example.domain.engine.NiftyOptionSignalEngine
import com.example.domain.engine.OhlcvBar
import com.example.domain.model.DataStatus
import com.example.domain.model.NiftySignalAction
import com.example.domain.model.NiftySignalTier
import com.example.domain.model.OptionBuildupType
import com.example.domain.model.OptionContractCandidate
import com.example.domain.model.TimeframeTrend
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verification test suite for Advanced Multi-Timeframe NIFTY 50 CE/PE Intraday Signal Engine.
 * Tests:
 * 1. Data freshness, dual-timeframe LIVE status, and cached/delayed/stale data capital protection guards.
 * 2. 15-Minute primary trend identification (Bullish, Bearish, Sideways).
 * 3. 3-Minute CE Entry condition checks & confirmed candle close enforcement.
 * 4. 3-Minute PE Entry condition checks.
 * 5. Conflicting timeframe handling.
 * 6. Signal strength 8-pillar scoring (0-100) and classification tiers.
 * 7. Stop loss, Target 1 (1:1.5), Target 2 (1:2.0), Trailing Stop, duplicate suppression, and exit alerts.
 */
class NiftyOptionSignalEngineTest {

    private val nowMs = 1_700_022_600_000L
    private val nowSec = nowMs / 1000L

    private fun generateTrendingBarsEndingAt(
        count: Int,
        startPrice: Double,
        step: Double,
        volBase: Long = 100_000L,
        intervalSec: Long = 180L,
        endSec: Long = nowSec,
        boostLastVolume: Boolean = true
    ): List<OhlcvBar> {
        val bars = mutableListOf<OhlcvBar>()
        val firstBarStart = endSec - (count.toLong() * intervalSec)
        var current = startPrice
        for (i in 0 until count) {
            val open = current
            val close = current + step
            val high = maxOf(open, close) + 2.0
            val low = minOf(open, close) - 2.0
            val vol = if (boostLastVolume && i == count - 1) (volBase * 1.5).toLong() else volBase
            bars.add(
                OhlcvBar(
                    timestampSec = firstBarStart + i * intervalSec,
                    open = open,
                    high = high,
                    low = low,
                    close = close,
                    volume = vol
                )
            )
            current = close
        }
        return bars
    }

    private fun sampleOptionCandidate(
        side: String,
        strike: Double = 24400.0,
        ltp: Double = 120.0,
        expiryDate: String = "2023-11-23"
    ): OptionContractCandidate = OptionContractCandidate(
        side = side,
        instrumentKey = "NSE_FO|${side}_${strike.toInt()}",
        tradingLabel = "NIFTY ${strike.toInt()} $side ($expiryDate)",
        strikePrice = strike,
        expiryDate = expiryDate,
        moneyness = "ATM",
        ltp = ltp,
        prevClose = ltp * 0.9,
        changePct = 11.1,
        oi = 500_000L,
        prevOi = 450_000L,
        changeInOi = 50_000L,
        volume = 1_200_000L,
        iv = 14.5,
        bid = ltp - 0.5,
        ask = ltp + 0.5,
        bidQty = 750L,
        askQty = 750L,
        spreadPct = 0.8,
        buildup = OptionBuildupType.LONG_BUILDUP,
        delta = if (side == "CE") 0.52 else -0.52,
        gamma = 0.002,
        theta = -12.0,
        vega = 8.5,
        isLiquid = true,
        liquidityNote = "Liquid",
        entryZoneLow = ltp * 0.99,
        entryZoneHigh = ltp * 1.01,
        stopLoss = ltp * 0.84,
        target1 = ltp * 1.28,
        target2 = ltp * 1.40,
        riskRewardRatio = "1 : 1.8 / 2.5",
        invalidationLevel = "Spot SL",
        underlyingKey = "NSE_INDEX|Nifty 50",
        lotSize = 25,
        tickSize = 0.05,
        exchangeTimestampMs = nowMs - 1_000L,
        dataStatus = DataStatus.LIVE,
        isMasterVerified = true
    )

    @Test
    fun testDelayedFeedBlocksLiveSignals() {
        val bars15m = generateTrendingBarsEndingAt(40, 24000.0, 8.0, intervalSec = 900L)
        val bars3m = generateTrendingBarsEndingAt(40, 24200.0, 4.0, intervalSec = 180L)

        val result = NiftyOptionSignalEngine.evaluateNiftySignal(
            cmp = 24360.0,
            change = 120.0,
            changePercent = 0.50,
            bars15m = bars15m,
            bars3m = bars3m,
            dataStatus = DataStatus.DELAYED,
            lastUpdatedEpochMs = nowMs,
            dataSource = "NSE Public Feed (Delayed)",
            nowEpochMs = nowMs
        )

        assertEquals(NiftySignalAction.WAIT, result.action)
        assertFalse("Live fresh data must be false for DELAYED status", result.isLiveFreshData)
        assertTrue(
            "Invalidation reasons must explain feed status is delayed",
            result.invalidationReasons.any { it.contains("DELAYED") }
        )
    }

    @Test
    fun testDelayedCandleBarsBlockLiveSignalEvenIfCmpLive() {
        val bars15m = generateTrendingBarsEndingAt(40, 24000.0, 8.0, intervalSec = 900L)
        val bars3m = generateTrendingBarsEndingAt(40, 24200.0, 4.0, intervalSec = 180L)

        val result = NiftyOptionSignalEngine.evaluateNiftySignal(
            cmp = 24360.0,
            bars15m = bars15m,
            bars3m = bars3m,
            dataStatus = DataStatus.LIVE,
            lastUpdatedEpochMs = nowMs,
            dataSource = "Upstox V3 + Delayed Candle Feed",
            nowEpochMs = nowMs,
            bars15mDataStatus = DataStatus.DELAYED,
            bars3mDataStatus = DataStatus.DELAYED
        )

        assertEquals(NiftySignalAction.WAIT, result.action)
        assertFalse("isLiveFreshData must be false when candle feeds are DELAYED", result.isLiveFreshData)
        assertTrue(
            "Invalidation reasons must flag non-LIVE candle feeds",
            result.invalidationReasons.any { it.contains("Multi-timeframe candle feed status") }
        )
    }

    @Test
    fun testCachedDataBlocksLiveSignals() {
        val bars15m = generateTrendingBarsEndingAt(40, 24000.0, 8.0, intervalSec = 900L)
        val bars3m = generateTrendingBarsEndingAt(40, 24200.0, 4.0, intervalSec = 180L)

        val result = NiftyOptionSignalEngine.evaluateNiftySignal(
            cmp = 24360.0,
            bars15m = bars15m,
            bars3m = bars3m,
            dataStatus = DataStatus.LIVE,
            lastUpdatedEpochMs = nowMs,
            dataSource = "Upstox V3 Market Feed",
            nowEpochMs = nowMs,
            isFromCache = true
        )

        assertEquals(NiftySignalAction.WAIT, result.action)
        assertFalse("Cached snapshots must never produce live BUY signals", result.isLiveFreshData)
        assertTrue(result.invalidationReasons.any { it.contains("Cached candle snapshot") })
    }

    @Test
    fun testStaleFeedBlocksLiveSignals() {
        val bars15m = generateTrendingBarsEndingAt(40, 24000.0, 8.0, intervalSec = 900L)
        val bars3m = generateTrendingBarsEndingAt(40, 24200.0, 4.0, intervalSec = 180L)
        val staleTimestampMs = nowMs - (20 * 60 * 1000L)

        val result = NiftyOptionSignalEngine.evaluateNiftySignal(
            cmp = 24360.0,
            change = 120.0,
            changePercent = 0.50,
            bars15m = bars15m,
            bars3m = bars3m,
            dataStatus = DataStatus.LIVE,
            lastUpdatedEpochMs = staleTimestampMs,
            dataSource = "Upstox V3 Market Feed",
            nowEpochMs = nowMs
        )

        assertEquals(NiftySignalAction.WAIT, result.action)
        assertFalse("isLiveFreshData must be false when age > 15m", result.isLiveFreshData)
        assertTrue(
            "Invalidation reasons must flag stale feed age",
            result.invalidationReasons.any { it.contains("Feed age") || it.contains("lag") }
        )
    }

    @Test
    fun testIncompleteCandlesReturnNoTrade() {
        val shortBars = generateTrendingBarsEndingAt(10, 24000.0, 5.0)

        val result = NiftyOptionSignalEngine.evaluateNiftySignal(
            cmp = 24050.0,
            bars15m = shortBars,
            bars3m = shortBars,
            dataStatus = DataStatus.LIVE,
            lastUpdatedEpochMs = nowMs,
            dataSource = "Upstox V3 Market Feed",
            nowEpochMs = nowMs
        )

        assertEquals(NiftySignalAction.NO_TRADE, result.action)
        assertTrue(
            "Invalidation reasons must flag insufficient valid closed candle series",
            result.invalidationReasons.any { it.contains("Insufficient valid closed candle series") }
        )
    }

    @Test
    fun testUnclosedFormingCandleCannotTriggerPrematureEntry() {
        // 34 sideways/neutral closed bars + 1 forming bar (started 60s ago) that spikes up
        val bars15m = generateTrendingBarsEndingAt(40, 24000.0, 8.0, intervalSec = 900L)
        val closedPart = generateTrendingBarsEndingAt(
            count = 35,
            startPrice = 24200.0,
            step = -0.5, // slightly bearish/flat closed bars
            volBase = 200_000L,
            intervalSec = 180L,
            endSec = nowSec - 60L,
            boostLastVolume = false
        )
        val formingSpikeBar = OhlcvBar(
            timestampSec = nowSec - 60L, // only 60s into 180s candle -> NOT closed!
            open = 24182.0,
            high = 24380.0,
            low = 24180.0,
            close = 24375.0,
            volume = 900_000L
        )
        val bars3m = closedPart + formingSpikeBar

        val result = NiftyOptionSignalEngine.evaluateNiftySignal(
            cmp = 24375.0,
            bars15m = bars15m,
            bars3m = bars3m,
            dataStatus = DataStatus.LIVE,
            lastUpdatedEpochMs = nowMs,
            dataSource = "Upstox V3 Market Feed",
            nowEpochMs = nowMs
        )

        assertFalse("Unclosed forming bar must not trigger BUY_CE", result.action == NiftySignalAction.BUY_CE)
    }

    @Test
    fun test15mBullishTrendDetection() {
        val bars15m = generateTrendingBarsEndingAt(40, 24000.0, 8.0, intervalSec = 900L)
        val bars3m = generateTrendingBarsEndingAt(40, 24200.0, 4.0, intervalSec = 180L)
        val cmp = 24360.0

        val result = NiftyOptionSignalEngine.evaluateNiftySignal(
            cmp = cmp,
            change = 150.0,
            changePercent = 0.62,
            bars15m = bars15m,
            bars3m = bars3m,
            dataStatus = DataStatus.LIVE,
            lastUpdatedEpochMs = nowMs,
            dataSource = "Upstox V3 Market Feed",
            nowEpochMs = nowMs
        )

        assertEquals(TimeframeTrend.BULLISH, result.primaryTrend15m)
        assertTrue(
            "Confirmations must include 15m BULLISH trend",
            result.confirmations.any { it.contains("15m Primary Trend: BULLISH") }
        )
    }

    @Test
    fun test15mBearishTrendDetection() {
        val bars15m = generateTrendingBarsEndingAt(40, 24500.0, -8.0, intervalSec = 900L)
        val bars3m = generateTrendingBarsEndingAt(40, 24300.0, -4.0, intervalSec = 180L)
        val cmp = 24140.0

        val result = NiftyOptionSignalEngine.evaluateNiftySignal(
            cmp = cmp,
            change = -150.0,
            changePercent = -0.62,
            bars15m = bars15m,
            bars3m = bars3m,
            dataStatus = DataStatus.LIVE,
            lastUpdatedEpochMs = nowMs,
            dataSource = "Upstox V3 Market Feed",
            nowEpochMs = nowMs
        )

        assertEquals(TimeframeTrend.BEARISH, result.primaryTrend15m)
        assertTrue(
            "Confirmations must include 15m BEARISH trend",
            result.confirmations.any { it.contains("15m Primary Trend: BEARISH") }
        )
    }

    @Test
    fun testConfirmedCeEntryAndExitTargets() {
        val bars15m = generateTrendingBarsEndingAt(40, 24000.0, 8.0, intervalSec = 900L)
        val bars3m = generateTrendingBarsEndingAt(40, 24200.0, 4.0, volBase = 200_000L, intervalSec = 180L)
        val cmp = 24365.0

        val ceOption = sampleOptionCandidate(side = "CE", strike = 24350.0, ltp = 120.0)
        val result = NiftyOptionSignalEngine.evaluateNiftySignal(
            cmp = cmp,
            change = 180.0,
            changePercent = 0.75,
            bars15m = bars15m,
            bars3m = bars3m,
            dataStatus = DataStatus.LIVE,
            lastUpdatedEpochMs = nowMs,
            dataSource = "Upstox V3 Market Feed",
            nowEpochMs = nowMs,
            selectedOptionCandidate = ceOption
        )

        assertEquals(TimeframeTrend.BULLISH, result.primaryTrend15m)
        assertEquals(NiftySignalAction.BUY_CE, result.action)
        assertTrue("Levels must be option-premium based", result.isPremiumBasedLevels)
        assertTrue("Tier should be BUY or STRONG_BUY", result.tier == NiftySignalTier.BUY || result.tier == NiftySignalTier.STRONG_BUY)
        assertTrue("Score should be >= 70", result.signalStrengthScore >= 70)

        assertNotNull("Entry price must be computed", result.entryPrice)
        assertNotNull("Stop loss must be computed", result.stopLoss)
        assertNotNull("Target 1 must be computed", result.target1)
        assertNotNull("Target 2 must be computed", result.target2)
        assertNotNull("Trailing stop must be computed", result.trailingStop)
        assertNotNull("Spot invalidation must be preserved separately", result.spotInvalidationLevel)

        val entry = result.entryPrice!!
        val sl = result.stopLoss!!
        val t1 = result.target1!!
        val t2 = result.target2!!

        assertEquals(120.5, entry, 0.05)
        assertTrue("Stop loss ($sl) must be below Entry ($entry)", sl < entry)
        val risk = entry - sl
        assertEquals("Target 1 risk-reward must be 1:1.8", entry + 1.8 * risk, t1, 0.2)
        assertEquals("Target 2 risk-reward must be 1:2.5", entry + 2.5 * risk, t2, 0.2)
        assertTrue("Spot invalidation stays in index scale", result.spotInvalidationLevel!! > 20000.0)
    }

    @Test
    fun testConfirmedPeEntryAndExitTargets() {
        val bars15m = generateTrendingBarsEndingAt(40, 24500.0, -8.0, intervalSec = 900L)
        val bars3m = generateTrendingBarsEndingAt(40, 24300.0, -4.0, volBase = 200_000L, intervalSec = 180L)
        val cmp = 24135.0
        val peOption = sampleOptionCandidate(side = "PE", strike = 24150.0, ltp = 135.0)

        val result = NiftyOptionSignalEngine.evaluateNiftySignal(
            cmp = cmp,
            change = -180.0,
            changePercent = -0.74,
            bars15m = bars15m,
            bars3m = bars3m,
            dataStatus = DataStatus.LIVE,
            lastUpdatedEpochMs = nowMs,
            dataSource = "Upstox V3 Market Feed",
            nowEpochMs = nowMs,
            selectedOptionCandidate = peOption
        )

        assertEquals(TimeframeTrend.BEARISH, result.primaryTrend15m)
        assertEquals(NiftySignalAction.BUY_PE, result.action)
        assertTrue("Levels must be option-premium based", result.isPremiumBasedLevels)
        assertTrue("Tier should be BUY or STRONG_BUY", result.tier == NiftySignalTier.BUY || result.tier == NiftySignalTier.STRONG_BUY)
        assertTrue("Score should be >= 70", result.signalStrengthScore >= 70)

        assertNotNull(result.entryPrice)
        assertNotNull(result.stopLoss)
        assertNotNull(result.target1)
        assertNotNull(result.target2)
        assertNotNull(result.spotInvalidationLevel)

        val entry = result.entryPrice!!
        val sl = result.stopLoss!!
        val t1 = result.target1!!
        val t2 = result.target2!!

        assertEquals(135.5, entry, 0.05)
        // Option buyer buys PE premium -> SL is BELOW entry, targets are ABOVE entry
        assertTrue("Stop loss ($sl) must be below Entry ($entry) for long PE option", sl < entry)
        val risk = entry - sl
        assertEquals("Target 1 risk-reward must be 1:1.8", entry + 1.8 * risk, t1, 0.2)
        assertEquals("Target 2 risk-reward must be 1:2.5", entry + 2.5 * risk, t2, 0.2)
        assertTrue("Spot invalidation stays in index scale", result.spotInvalidationLevel!! > 20000.0)
    }

    @Test
    fun testConflictingTimeframesYieldsWait() {
        val bars15m = generateTrendingBarsEndingAt(40, 24000.0, 8.0, intervalSec = 900L)
        val bars3m = generateTrendingBarsEndingAt(40, 24490.0, -6.0, intervalSec = 180L)
        val cmp = 24250.0

        val result = NiftyOptionSignalEngine.evaluateNiftySignal(
            cmp = cmp,
            change = -50.0,
            changePercent = -0.2,
            bars15m = bars15m,
            bars3m = bars3m,
            dataStatus = DataStatus.LIVE,
            lastUpdatedEpochMs = nowMs,
            dataSource = "Upstox V3 Market Feed",
            nowEpochMs = nowMs
        )

        assertEquals(NiftySignalAction.WAIT, result.action)
        assertTrue(
            "Invalidation reasons must document conflicting timeframes",
            result.invalidationReasons.any { it.contains("Conflicting Timeframes") }
        )
    }

    @Test
    fun testDuplicateSignalSuppressionAndExitOnReversal() {
        val bars15m = generateTrendingBarsEndingAt(40, 24000.0, 8.0, intervalSec = 900L)
        val bars3m = generateTrendingBarsEndingAt(40, 24200.0, 4.0, volBase = 200_000L, intervalSec = 180L)

        val ceOption = sampleOptionCandidate(side = "CE", strike = 24350.0, ltp = 120.0)
        // Initial CE Signal
        val initialSignal = NiftyOptionSignalEngine.evaluateNiftySignal(
            cmp = 24365.0,
            bars15m = bars15m,
            bars3m = bars3m,
            dataStatus = DataStatus.LIVE,
            lastUpdatedEpochMs = nowMs,
            dataSource = "Upstox V3 Market Feed",
            nowEpochMs = nowMs,
            selectedOptionCandidate = ceOption
        )
        assertEquals(NiftySignalAction.BUY_CE, initialSignal.action)
        assertFalse(initialSignal.isDuplicateSetup)

        // Subsequent tick for the same active setup
        val continuedSignal = NiftyOptionSignalEngine.evaluateNiftySignal(
            cmp = 24372.0,
            bars15m = bars15m,
            bars3m = bars3m,
            dataStatus = DataStatus.LIVE,
            lastUpdatedEpochMs = nowMs + 10_000L,
            dataSource = "Upstox V3 Market Feed",
            nowEpochMs = nowMs + 10_000L,
            previousSignal = initialSignal,
            selectedOptionCandidate = ceOption.copy(
                ltp = 122.0,
                bid = 121.5,
                ask = 122.5,
                exchangeTimestampMs = nowMs + 9_000L
            )
        )
        assertEquals(NiftySignalAction.BUY_CE, continuedSignal.action)
        assertTrue("Continued setup must be marked duplicate to suppress repeat alerts", continuedSignal.isDuplicateSetup)
        assertEquals(initialSignal.entryPrice, continuedSignal.entryPrice)
        assertEquals(initialSignal.stopLoss, continuedSignal.stopLoss)
        assertEquals(initialSignal.setupSignature, continuedSignal.setupSignature)

        // Now reverse momentum / breach option SL -> must trigger exitAlertReason
        val reversedBars3m = generateTrendingBarsEndingAt(40, 24450.0, -8.0, volBase = 200_000L, intervalSec = 180L, endSec = nowSec + 180L)
        val exitedSignal = NiftyOptionSignalEngine.evaluateNiftySignal(
            cmp = (initialSignal.spotInvalidationLevel ?: 24300.0) - 5.0,
            bars15m = bars15m,
            bars3m = reversedBars3m,
            dataStatus = DataStatus.LIVE,
            lastUpdatedEpochMs = nowMs + 180_000L,
            dataSource = "Upstox V3 Market Feed",
            nowEpochMs = nowMs + 180_000L,
            previousSignal = initialSignal,
            selectedOptionCandidate = ceOption.copy(
                ltp = initialSignal.stopLoss!! - 2.0,
                bid = initialSignal.stopLoss!! - 2.5,
                ask = initialSignal.stopLoss!! - 1.5,
                exchangeTimestampMs = nowMs + 179_000L
            )
        )
        assertNotNull("Exit alert must trigger when active CE setup reverses or hits SL", exitedSignal.exitAlertReason)
        assertTrue(exitedSignal.exitAlertReason!!.contains("EXIT CE"))
    }

    @Test
    fun testScorePillarsSumConsistency() {
        val bars15m = generateTrendingBarsEndingAt(40, 24000.0, 5.0, intervalSec = 900L)
        val bars3m = generateTrendingBarsEndingAt(40, 24150.0, 3.0, intervalSec = 180L)

        val result = NiftyOptionSignalEngine.evaluateNiftySignal(
            cmp = 24275.0,
            bars15m = bars15m,
            bars3m = bars3m,
            dataStatus = DataStatus.LIVE,
            lastUpdatedEpochMs = nowMs,
            dataSource = "Upstox V3 Market Feed",
            nowEpochMs = nowMs
        )

        val b = result.indicatorBreakdown
        val expectedSum = b.trend15mScore + b.emaAlignmentScore + b.vwapScore + b.rsiScore +
            b.macdScore + b.supertrendScore + b.volumeScore + b.marketStructureScore

        assertEquals("Sum of all 8 score pillars must match totalScore", expectedSum, result.signalStrengthScore)
        assertTrue("Score must be in 0..100 range", result.signalStrengthScore in 0..100)
    }
}
