package com.example

import com.example.data.remote.upstox.EncryptedUpstoxTokenStorage
import com.example.data.remote.upstox.UpstoxInstrumentMapping
import com.example.data.remote.upstox.UpstoxProtobufTestHelper
import com.example.data.remote.upstox.UpstoxTokenStorage
import com.example.data.remote.upstox.UpstoxV3MarketDataClient
import com.example.domain.engine.NiftyOptionSignalEngine
import com.example.domain.engine.OhlcvBar
import com.example.domain.model.DataStatus
import com.example.domain.model.NiftySignalAction
import com.example.domain.model.OptionBuildupType
import com.example.domain.model.OptionContractCandidate
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class Phase1P0SecurityAndPremiumTest {

    private val istTz = TimeZone.getTimeZone("Asia/Kolkata")
    private val nowMs: Long = Calendar.getInstance(istTz).apply {
        set(2026, Calendar.DECEMBER, 2, 11, 30, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis
    private val nowSec = nowMs / 1000L

    private fun generateTrendingBars(
        count: Int,
        startPrice: Double,
        step: Double,
        intervalSec: Long,
        volBase: Long = 200_000L
    ): List<OhlcvBar> {
        val list = mutableListOf<OhlcvBar>()
        var price = startPrice
        val firstStart = nowSec - (count.toLong() * intervalSec) - intervalSec
        for (i in 0 until count) {
            val open = price
            val close = price + step
            val vol = if (i == count - 1) volBase * 2L else volBase
            list += OhlcvBar(
                timestampSec = firstStart + i * intervalSec,
                open = open,
                high = maxOf(open, close) + 2.0,
                low = minOf(open, close) - 2.0,
                close = close,
                volume = vol
            )
            price = close
        }
        return list
    }

    private fun sampleCeOption(
        ltp: Double = 120.0,
        expiryDate: String = "2026-12-10",
        isLiquid: Boolean = true,
        spreadPct: Double? = 0.8
    ): OptionContractCandidate = OptionContractCandidate(
        side = "CE",
        instrumentKey = "NSE_FO|12345",
        tradingLabel = "NIFTY 24400 CE ($expiryDate)",
        strikePrice = 24400.0,
        expiryDate = expiryDate,
        moneyness = "ATM",
        ltp = ltp,
        prevClose = 100.0,
        changePct = 20.0,
        oi = 500_000L,
        prevOi = 450_000L,
        changeInOi = 50_000L,
        volume = 1_200_000L,
        iv = 14.5,
        bid = if (spreadPct != null) ltp * (1.0 - spreadPct / 200.0) else ltp - 0.5,
        ask = if (spreadPct != null) ltp * (1.0 + spreadPct / 200.0) else ltp + 0.5,
        bidQty = 750L,
        askQty = 750L,
        spreadPct = spreadPct,
        buildup = OptionBuildupType.LONG_BUILDUP,
        delta = 0.52,
        gamma = 0.002,
        theta = -12.0,
        vega = 8.5,
        isLiquid = isLiquid,
        liquidityNote = if (isLiquid) "Liquid" else "Illiquid",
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
    fun bug12bD5_disconnectAndClearSessionWipesTicksEvenWhenStorageStillConfigured() {
        val stubbornStorage = object : UpstoxTokenStorage {
            private val flow = MutableStateFlow(true)
            override val isConfiguredFlow: Flow<Boolean> = flow.asStateFlow()
            override fun getAnalyticsToken(): String = "still-present-token"
            override fun saveAnalyticsToken(token: String): Boolean = true
            override fun clearAnalyticsToken(): Boolean = false // Simulated clear failure
            override fun isTokenConfigured(): Boolean = true // Still reports true
            override fun isClearPendingOrFailed(): Boolean = true
        }

        val client = UpstoxV3MarketDataClient(
            tokenStorage = stubbornStorage,
            clock = { nowMs }
        )
        val packet = UpstoxProtobufTestHelper.encodeIndexFullFeedResponse(
            instrumentKey = UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_50,
            ltp = 24500.0,
            ltt = nowMs,
            cp = 24400.0
        )
        client.processBinaryBytes(packet, nowMs)
        assertTrue(client.latestTicks.value.isNotEmpty())
        assertTrue(client.lastTickTimestampMs.value > 0L)

        // Normal disconnect keeps cache when token still configured,
        // explicit disconnectAndClearSession MUST always wipe caches and aggregator.
        client.disconnectAndClearSession()

        assertTrue(client.latestTicks.value.isEmpty())
        assertEquals(0L, client.lastTickTimestampMs.value)
        assertEquals(0L, client.decodedTickCount.value)
        assertEquals(0, client.candleAggregator.getSnapshot(UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_50, 3, nowMs).completedCandles.size)
    }

    @Test
    fun ma15_missingOptionPremiumBlocksBuyAndNeverUsesSpotPoints() {
        val bars15m = generateTrendingBars(40, 24000.0, 8.0, 900L)
        val bars3m = generateTrendingBars(40, 24200.0, 4.0, 180L)

        val result = NiftyOptionSignalEngine.evaluateNiftySignal(
            cmp = 24365.0,
            bars15m = bars15m,
            bars3m = bars3m,
            dataStatus = DataStatus.LIVE,
            lastUpdatedEpochMs = nowMs,
            dataSource = "Test",
            nowEpochMs = nowMs,
            selectedOptionCandidate = null
        )

        assertEquals(NiftySignalAction.WAIT, result.action)
        assertFalse(result.isPremiumBasedLevels)
        assertNull(result.entryPrice)
        assertNull(result.stopLoss)
        assertNull(result.target1)
        assertNull(result.target2)
        assertTrue(result.invalidationReasons.any { it.contains("option premium unavailable", ignoreCase = true) })
    }

    @Test
    fun ma15_expiredOrIlliquidOrWideSpreadOptionBlocksBuy() {
        val bars15m = generateTrendingBars(40, 24000.0, 8.0, 900L)
        val bars3m = generateTrendingBars(40, 24200.0, 4.0, 180L)

        val expired = NiftyOptionSignalEngine.evaluateNiftySignal(
            cmp = 24365.0, bars15m = bars15m, bars3m = bars3m,
            dataStatus = DataStatus.LIVE, lastUpdatedEpochMs = nowMs, dataSource = "Test", nowEpochMs = nowMs,
            selectedOptionCandidate = sampleCeOption(expiryDate = "2026-12-01")
        )
        assertEquals(NiftySignalAction.WAIT, expired.action)

        val wideSpread = NiftyOptionSignalEngine.evaluateNiftySignal(
            cmp = 24365.0, bars15m = bars15m, bars3m = bars3m,
            dataStatus = DataStatus.LIVE, lastUpdatedEpochMs = nowMs, dataSource = "Test", nowEpochMs = nowMs,
            selectedOptionCandidate = sampleCeOption(spreadPct = 5.2)
        )
        assertEquals(NiftySignalAction.WAIT, wideSpread.action)

        val illiquid = NiftyOptionSignalEngine.evaluateNiftySignal(
            cmp = 24365.0, bars15m = bars15m, bars3m = bars3m,
            dataStatus = DataStatus.LIVE, lastUpdatedEpochMs = nowMs, dataSource = "Test", nowEpochMs = nowMs,
            selectedOptionCandidate = sampleCeOption(isLiquid = false)
        )
        assertEquals(NiftySignalAction.WAIT, illiquid.action)
    }

    @Test
    fun ma15_validLiquidOptionUsesPremiumBasedEntrySlTargetsAndSpotInvalidationSeparate() {
        val bars15m = generateTrendingBars(40, 24000.0, 8.0, 900L)
        val bars3m = generateTrendingBars(40, 24200.0, 4.0, 180L)

        val result = NiftyOptionSignalEngine.evaluateNiftySignal(
            cmp = 24365.0,
            bars15m = bars15m,
            bars3m = bars3m,
            dataStatus = DataStatus.LIVE,
            lastUpdatedEpochMs = nowMs,
            dataSource = "Test",
            nowEpochMs = nowMs,
            selectedOptionCandidate = sampleCeOption(ltp = 120.0, expiryDate = "2026-12-10")
        )

        assertEquals(NiftySignalAction.BUY_CE, result.action)
        assertTrue(result.isPremiumBasedLevels)
        assertEquals("NSE_FO|12345", result.selectedOptionKey)
        assertEquals(120.5, result.entryPrice!!, 0.05) // Entry at Ask (120.0 * 1.004 = 120.48 -> rounded to 120.50)
        val risk = result.entryPrice - result.stopLoss!!
        assertEquals(result.entryPrice * 0.84, result.stopLoss, 0.1) // 16% risk from ask
        assertEquals(result.entryPrice + 1.8 * risk, result.target1!!, 0.15) // 1.8R
        assertEquals(result.entryPrice + 2.5 * risk, result.target2!!, 0.15) // 2.5R
        assertNotNull(result.spotInvalidationLevel)
        assertTrue("Spot invalidation stays in spot scale", result.spotInvalidationLevel!! > 20000.0)
        assertTrue("Entry must be option premium, NOT spot index", result.entryPrice < 500.0)
    }

    @Test
    fun bug12bD5_wipePendingKeyNameIsDefined() {
        assertEquals("upstox_wipe_pending", EncryptedUpstoxTokenStorage.KEY_WIPE_PENDING)
    }
}
