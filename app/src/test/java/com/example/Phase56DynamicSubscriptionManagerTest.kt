package com.example

import com.example.data.remote.upstox.CandleSeriesStatus
import com.example.data.remote.upstox.InMemoryUpstoxTokenStorage
import com.example.data.remote.upstox.TickRejectionReason
import com.example.data.remote.upstox.UpstoxCandleAggregator
import com.example.data.remote.upstox.UpstoxConnectionState
import com.example.data.remote.upstox.UpstoxControlFrameSender
import com.example.data.remote.upstox.UpstoxFeedMode
import com.example.data.remote.upstox.UpstoxInstrumentMapping
import com.example.data.remote.upstox.UpstoxSubscriptionManager
import com.example.data.remote.upstox.UpstoxSubscriptionPriority
import com.example.data.remote.upstox.UpstoxTick
import com.example.data.remote.upstox.UpstoxV3MarketDataClient
import com.example.domain.model.DataStatus
import com.example.ui.viewmodel.MarketTerminalViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

/**
 * Pure-JVM tests for Phase 5.6: Dynamic Upstox V3 WebSocket Subscription Manager,
 * Priority Tiers, Selective Candle Aggregation, Per-Instrument Freshness, and Performance Isolation.
 */
class Phase56DynamicSubscriptionManagerTest {

    private val istTz: TimeZone = TimeZone.getTimeZone("Asia/Kolkata")

    private fun istTimeMs(
        year: Int = 2026,
        month: Int = Calendar.DECEMBER,
        day: Int = 3, // Thursday NSE session
        hour: Int,
        minute: Int,
        second: Int = 0
    ): Long {
        return Calendar.getInstance(istTz).apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, month)
            set(Calendar.DAY_OF_MONTH, day)
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, second)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    @Test
    fun `1 Dynamic subscribe and unsubscribe dispatches official V3 control frames`() {
        val sentFrames = mutableListOf<String>()
        val now = istTimeMs(hour = 10, minute = 15)
        val manager = UpstoxSubscriptionManager(clock = { now })

        val openDiff = manager.onWebSocketOpened(UpstoxControlFrameSender { payload ->
            sentFrames.add(payload)
            true
        })
        assertTrue(openDiff.dispatchSucceeded)
        assertEquals(1, sentFrames.size)
        assertTrue(sentFrames[0].contains("\"method\":\"sub\""))
        assertTrue(sentFrames[0].contains("\"mode\":\"full\""))
        assertTrue(sentFrames[0].contains(UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_50))
        assertTrue(sentFrames[0].contains(UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_BANK))

        sentFrames.clear()
        val relKey = "NSE_EQ|INE002A01018"
        val subDiff = manager.subscribeInstruments(
            keys = listOf(relKey),
            mode = UpstoxFeedMode.LTPC,
            priority = UpstoxSubscriptionPriority.TIER_2_WATCHLIST
        )
        assertEquals(listOf(relKey), subDiff.addedKeys)
        assertEquals(1, sentFrames.size)
        assertTrue(sentFrames[0].contains("\"method\":\"sub\""))
        assertTrue(sentFrames[0].contains("\"mode\":\"ltpc\""))
        assertTrue(sentFrames[0].contains(relKey))
        assertEquals(UpstoxFeedMode.LTPC, manager.getActiveSubscriptions()[relKey])

        sentFrames.clear()
        val unsubDiff = manager.unsubscribeInstruments(listOf(relKey))
        assertEquals(listOf(relKey), unsubDiff.removedKeys)
        assertEquals(1, sentFrames.size)
        assertTrue(sentFrames[0].contains("\"method\":\"unsub\""))
        assertTrue(sentFrames[0].contains(relKey))
        assertFalse(manager.getActiveSubscriptions().containsKey(relKey))
    }

    @Test
    fun `2 Duplicate subscriptions are prevented and identical state sends zero control frames`() {
        val sentFrames = mutableListOf<String>()
        val manager = UpstoxSubscriptionManager(clock = { 1_796_290_000_000L })
        manager.onWebSocketOpened(UpstoxControlFrameSender { sentFrames.add(it); true })
        sentFrames.clear()

        val relKey = "NSE_EQ|INE002A01018"
        val tcsKey = "NSE_EQ|INE467B01029"

        val firstDiff = manager.subscribeInstruments(
            keys = listOf(relKey, relKey, tcsKey),
            mode = UpstoxFeedMode.LTPC,
            priority = UpstoxSubscriptionPriority.TIER_2_WATCHLIST
        )
        assertEquals(2, firstDiff.addedKeys.size)
        assertEquals(1, sentFrames.size)

        sentFrames.clear()
        val secondDiff = manager.subscribeInstruments(
            keys = listOf(relKey, tcsKey),
            mode = UpstoxFeedMode.LTPC,
            priority = UpstoxSubscriptionPriority.TIER_2_WATCHLIST
        )
        assertTrue(secondDiff.addedKeys.isEmpty())
        assertTrue(secondDiff.removedKeys.isEmpty())
        assertTrue(secondDiff.modeChangedKeys.isEmpty())
        assertTrue(sentFrames.isEmpty())
    }

    @Test
    fun `3 Mode transitions use official V3 change_mode when priority upgrades and downgrades`() {
        val sentFrames = mutableListOf<String>()
        val manager = UpstoxSubscriptionManager(clock = { 1_796_290_000_000L })
        manager.onWebSocketOpened(UpstoxControlFrameSender { sentFrames.add(it); true })
        sentFrames.clear()

        val relKey = "NSE_EQ|INE002A01018"
        // Added to watchlist in LTPC mode
        manager.subscribeInstruments(listOf(relKey), UpstoxFeedMode.LTPC, UpstoxSubscriptionPriority.TIER_2_WATCHLIST)
        assertEquals(UpstoxFeedMode.LTPC, manager.getActiveSubscriptions()[relKey])

        // Open active chart -> promotes to FULL mode via change_mode
        sentFrames.clear()
        val upgradeDiff = manager.replacePriorityTierKeys(
            priority = UpstoxSubscriptionPriority.TIER_1_ACTIVE_CHART,
            keys = listOf(relKey),
            mode = UpstoxFeedMode.FULL
        )
        assertEquals(UpstoxFeedMode.LTPC to UpstoxFeedMode.FULL, upgradeDiff.modeChangedKeys[relKey])
        assertEquals(1, sentFrames.size)
        assertTrue(sentFrames[0].contains("\"method\":\"change_mode\""))
        assertTrue(sentFrames[0].contains("\"mode\":\"full\""))
        assertEquals(UpstoxFeedMode.FULL, manager.getActiveSubscriptions()[relKey])

        // Close chart while still in watchlist -> downgrades cleanly back to LTPC
        sentFrames.clear()
        val downgradeDiff = manager.replacePriorityTierKeys(
            priority = UpstoxSubscriptionPriority.TIER_1_ACTIVE_CHART,
            keys = emptyList(),
            mode = UpstoxFeedMode.FULL
        )
        assertEquals(UpstoxFeedMode.FULL to UpstoxFeedMode.LTPC, downgradeDiff.modeChangedKeys[relKey])
        assertTrue(downgradeDiff.removedKeys.isEmpty())
        assertEquals(1, sentFrames.size)
        assertTrue(sentFrames[0].contains("\"method\":\"change_mode\""))
        assertTrue(sentFrames[0].contains("\"mode\":\"ltpc\""))
        assertEquals(UpstoxFeedMode.LTPC, manager.getActiveSubscriptions()[relKey])
    }

    @Test
    fun `4 Priority removal unsubscribes completely only when no remaining tier tracks instrument`() {
        val manager = UpstoxSubscriptionManager(clock = { 1_796_290_000_000L })
        manager.onWebSocketOpened(UpstoxControlFrameSender { true })

        val infyKey = "NSE_EQ|INE009A01021"
        manager.subscribeInstruments(listOf(infyKey), UpstoxFeedMode.LTPC, UpstoxSubscriptionPriority.TIER_2_WATCHLIST)
        manager.replacePriorityTierKeys(UpstoxSubscriptionPriority.TIER_1_ACTIVE_CHART, listOf(infyKey), UpstoxFeedMode.FULL)
        assertEquals(UpstoxFeedMode.FULL, manager.getActiveSubscriptions()[infyKey])

        // Closing chart keeps INFY in LTPC via Watchlist
        manager.replacePriorityTierKeys(UpstoxSubscriptionPriority.TIER_1_ACTIVE_CHART, emptyList(), UpstoxFeedMode.FULL)
        assertEquals(UpstoxFeedMode.LTPC, manager.getActiveSubscriptions()[infyKey])

        // Removing from Watchlist unsubscribes INFY completely while keeping NIFTY 50 & BANK NIFTY
        manager.unsubscribeInstruments(listOf(infyKey), UpstoxSubscriptionPriority.TIER_2_WATCHLIST)
        assertFalse(manager.getActiveSubscriptions().containsKey(infyKey))
        assertTrue(manager.getActiveSubscriptions().containsKey(UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_50))
        assertTrue(manager.getActiveSubscriptions().containsKey(UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_BANK))
    }

    @Test
    fun `5 Instrument key validation rejects internal app symbols and malformed keys`() {
        val sentFrames = mutableListOf<String>()
        val manager = UpstoxSubscriptionManager(clock = { 1_796_290_000_000L })
        manager.onWebSocketOpened(UpstoxControlFrameSender { sentFrames.add(it); true })
        sentFrames.clear()

        val validSensex = UpstoxInstrumentMapping.UPSTOX_KEY_SENSEX
        val validEq = "NSE_EQ|INE002A01018"
        val invalidKeys = listOf("^NSEI", "RELIANCE.NS", "TCS.BO", "   ", "NO_PIPE_KEY", "NSE_EQ|BAD|EXTRA")

        val diff = manager.subscribeInstruments(
            keys = invalidKeys + listOf(validSensex, validEq),
            mode = UpstoxFeedMode.LTPC,
            priority = UpstoxSubscriptionPriority.TIER_2_SEARCH_SELECTED
        )

        assertEquals(2, diff.addedKeys.size)
        assertTrue(diff.addedKeys.contains(validSensex))
        assertTrue(diff.addedKeys.contains(validEq))
        assertFalse(manager.getActiveSubscriptions().containsKey("^NSEI"))
        assertFalse(manager.getActiveSubscriptions().containsKey("RELIANCE.NS"))
        assertTrue(diff.rejectedInvalidKeys.contains("^NSEI"))
        assertTrue(diff.rejectedInvalidKeys.contains("RELIANCE.NS"))
    }

    @Test
    fun `6 Verified Upstox limit constants and priority-aware limit enforcement drop lowest priority first`() {
        assertEquals(1500, UpstoxSubscriptionManager.OFFICIAL_LIMIT_FULL_COMBINED)
        assertEquals(2000, UpstoxSubscriptionManager.OFFICIAL_LIMIT_LTPC_COMBINED)
        assertEquals(5000, UpstoxSubscriptionManager.OFFICIAL_LIMIT_LTPC_INDIVIDUAL)
        assertEquals(2000, UpstoxSubscriptionManager.OFFICIAL_LIMIT_FULL_INDIVIDUAL)
        assertEquals(2, UpstoxSubscriptionManager.OFFICIAL_MAX_WS_CONNECTIONS_STANDARD)

        // Small custom cap manager to deterministically test overflow/downgrade behavior
        val boundedManager = UpstoxSubscriptionManager(
            maxFullKeys = 3,
            maxLtpcKeys = 2,
            maxTotalKeys = 5,
            clock = { 1_796_290_000_000L }
        )
        boundedManager.onWebSocketOpened(UpstoxControlFrameSender { true })

        // Core already occupies 2 FULL slots (NIFTY, BANKNIFTY). Adding 1 active chart fills FULL cap (3).
        val chartKey = "NSE_EQ|INE002A01018"
        boundedManager.replacePriorityTierKeys(UpstoxSubscriptionPriority.TIER_1_ACTIVE_CHART, listOf(chartKey), UpstoxFeedMode.FULL)

        // Adding 3 LTPC watchlist keys exceeds LTPC cap (2) -> 2 accepted, 1 lowest dropped
        val watchKeys = listOf("NSE_EQ|INE009A01021", "NSE_EQ|INE467B01029", "NSE_EQ|INE040A01034")
        val diff = boundedManager.replacePriorityTierKeys(
            priority = UpstoxSubscriptionPriority.TIER_2_WATCHLIST,
            keys = watchKeys,
            mode = UpstoxFeedMode.LTPC
        )

        val diag = boundedManager.getSubscriptionDiagnostics()
        assertEquals(3, diag.activeFullCount)
        assertEquals(2, diag.activeLtpcCount)
        assertEquals(5, diag.activeTotalCount)
        assertEquals(1, diff.droppedOverLimitKeys.size)
        assertTrue(boundedManager.getActiveSubscriptions().containsKey(UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_50))
        assertTrue(boundedManager.getActiveSubscriptions().containsKey(chartKey))
    }

    @Test
    fun `7 Reconnection restores desired subscriptions and handles failed sends safely`() {
        val sentFrames = mutableListOf<String>()
        var shouldSucceed = true
        val manager = UpstoxSubscriptionManager(clock = { 1_796_290_000_000L })

        manager.onWebSocketOpened(UpstoxControlFrameSender {
            sentFrames.add(it)
            shouldSucceed
        })
        manager.subscribeInstruments(
            keys = listOf("NSE_EQ|INE002A01018"),
            mode = UpstoxFeedMode.LTPC,
            priority = UpstoxSubscriptionPriority.TIER_2_WATCHLIST
        )
        assertEquals(3, manager.getActiveSubscriptions().size)

        // Simulate disconnect -> wire active clears, desired remains intact
        manager.onWebSocketClosed()
        assertTrue(manager.getActiveSubscriptions().isEmpty())
        assertEquals(3, manager.getDesiredSubscriptions().size)

        // Simulate failed reconnect send -> active remains empty and error captured safely
        shouldSucceed = false
        sentFrames.clear()
        val failedRestore = manager.onWebSocketOpened()
        assertFalse(failedRestore.dispatchSucceeded)
        assertNotNull(manager.getSubscriptionDiagnostics().lastError)
        assertTrue(manager.getActiveSubscriptions().isEmpty())

        // Simulate healthy reconnect -> full desired state restored cleanly grouped by mode
        shouldSucceed = true
        sentFrames.clear()
        val healthyRestore = manager.restoreSubscriptionsAfterReconnect()
        assertTrue(healthyRestore.dispatchSucceeded)
        assertNull(manager.getSubscriptionDiagnostics().lastError)
        assertEquals(3, manager.getActiveSubscriptions().size)
        assertEquals(UpstoxFeedMode.FULL, manager.getActiveSubscriptions()[UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_50])
        assertEquals(UpstoxFeedMode.LTPC, manager.getActiveSubscriptions()["NSE_EQ|INE002A01018"])
    }

    @Test
    fun `8 Per-symbol freshness ensures quiet or stale stocks never show LIVE when NIFTY ticks are fresh`() {
        val baseMs = istTimeMs(hour = 11, minute = 0, second = 0)
        var clockMs = baseMs
        val client = UpstoxV3MarketDataClient(
            tokenStorage = InMemoryUpstoxTokenStorage(),
            clock = { clockMs }
        )

        val relKey = "NSE_EQ|INE002A01018"
        val tcsKey = "NSE_EQ|INE467B01029"

        // Receive initial ticks for NIFTY and TCS at T=0, nothing for RELIANCE
        client.ingestDecodedTicks(
            ticks = listOf(
                UpstoxTick(UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_50, 24500.0, 0L, baseMs),
                UpstoxTick(tcsKey, 4100.0, 1200L, baseMs)
            ),
            nowMs = baseMs
        )

        // At T+20s: NIFTY gets a fresh tick, TCS stays at T=0 (20s old > 15s), RELIANCE never got a tick
        clockMs = baseMs + 20_000L
        client.ingestDecodedTicks(
            ticks = listOf(
                UpstoxTick(UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_50, 24515.0, 0L, clockMs)
            ),
            nowMs = clockMs
        )

        assertEquals(UpstoxConnectionState.LIVE, client.connectionState.value)
        assertEquals(DataStatus.LIVE, client.getInstrumentDataStatus(UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_50, "^NSEI", clockMs))
        assertEquals(DataStatus.DELAYED, client.getInstrumentDataStatus(tcsKey, "TCS.NS", clockMs))
        assertEquals(DataStatus.UNAVAILABLE, client.getInstrumentDataStatus(relKey, "RELIANCE.NS", clockMs))

        // Verify ViewModel helper agrees strictly per-instrument
        assertEquals(
            DataStatus.UNAVAILABLE,
            MarketTerminalViewModel.computePerInstrumentDataStatus("RELIANCE.NS", null, UpstoxConnectionState.LIVE, clockMs)
        )
        assertEquals(
            DataStatus.DELAYED,
            MarketTerminalViewModel.computePerInstrumentDataStatus("TCS.NS", baseMs, UpstoxConnectionState.LIVE, clockMs)
        )
    }

    @Test
    fun `9 Candle aggregator processes enabled instruments only and ignores plain LTPC equity ticks`() {
        val baseMs = istTimeMs(hour = 10, minute = 0, second = 0)
        val client = UpstoxV3MarketDataClient(
            tokenStorage = InMemoryUpstoxTokenStorage(),
            clock = { baseMs }
        )
        val agg = client.candleAggregator
        val relKey = "NSE_EQ|INE002A01018"

        // NIFTY & BANKNIFTY enabled by default; RELIANCE LTPC not enabled
        assertTrue(agg.isCandleEnabled(UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_50))
        assertTrue(agg.isCandleEnabled(UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_BANK))
        assertFalse(agg.isCandleEnabled(relKey))

        // Direct onTick on aggregator rejects disabled LTPC instrument
        val directResult = agg.onTick(UpstoxTick(relKey, 2950.0, 500L, baseMs), baseMs)
        assertFalse(directResult.accepted)
        assertEquals(TickRejectionReason.UNSUPPORTED_INSTRUMENT, directResult.rejectionReason)

        // Through UpstoxV3MarketDataClient: RELIANCE live LTP IS stored in latestTicks without polluting candle series!
        client.ingestDecodedTicks(
            listOf(
                UpstoxTick(UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_50, 24400.0, 0L, baseMs),
                UpstoxTick(relKey, 2955.0, 750L, baseMs)
            ),
            nowMs = baseMs
        )
        assertEquals(2955.0, client.latestTicks.value[relKey]?.ltp ?: 0.0, 0.001)
        assertEquals(CandleSeriesStatus.FORMING, agg.getSnapshot(UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_50, 3, baseMs).status)
        assertEquals(CandleSeriesStatus.UNAVAILABLE, agg.getSnapshot(relKey, 3, baseMs).status)

        // Explicitly enable active chart instrument -> now builds candles, then disable cleans up
        agg.enableCandleInstrument(relKey, baseMs)
        assertTrue(agg.isCandleEnabled(relKey))
        val chartTickRes = agg.onTick(UpstoxTick(relKey, 2960.0, 900L, baseMs + 5_000L), baseMs + 5_000L)
        assertTrue(chartTickRes.accepted)
        assertEquals(CandleSeriesStatus.FORMING, agg.getSnapshot(relKey, 3, baseMs + 5_000L).status)

        agg.disableCandleInstrument(relKey, baseMs + 6_000L)
        assertFalse(agg.isCandleEnabled(relKey))
        assertEquals(CandleSeriesStatus.UNAVAILABLE, agg.getSnapshot(relKey, 3, baseMs + 6_000L).status)
    }

    @Test
    fun `10 Unrelated stock or BANKNIFTY ticks do not trigger NIFTY option signal evaluation`() {
        val baseMs = istTimeMs(hour = 11, minute = 15, second = 0)
        // Initial evaluation needed when NIFTY state is first seen
        assertTrue(
            MarketTerminalViewModel.shouldEvaluateNiftySignal(
                prevTickTs = -1L,
                currTickTs = baseMs,
                prevLtp = -1.0,
                currLtp = 24500.0,
                prevConnState = null,
                currConnState = UpstoxConnectionState.LIVE,
                prev3mSig = "",
                curr3mSig = "FORMING:0:0:$baseMs",
                prev15mSig = "",
                curr15mSig = "FORMING:0:0:$baseMs"
            )
        )

        // When RELIANCE / SENSEX / BANKNIFTY ticks arrive, NIFTY tick ts, LTP, connState, and NIFTY candles are unchanged -> MUST return false
        assertFalse(
            MarketTerminalViewModel.shouldEvaluateNiftySignal(
                prevTickTs = baseMs,
                currTickTs = baseMs,
                prevLtp = 24500.0,
                currLtp = 24500.0,
                prevConnState = UpstoxConnectionState.LIVE,
                currConnState = UpstoxConnectionState.LIVE,
                prev3mSig = "FORMING:0:0:$baseMs",
                curr3mSig = "FORMING:0:0:$baseMs",
                prev15mSig = "FORMING:0:0:$baseMs",
                curr15mSig = "FORMING:0:0:$baseMs"
            )
        )

        // When actual NIFTY tick updates LTP -> MUST return true
        assertTrue(
            MarketTerminalViewModel.shouldEvaluateNiftySignal(
                prevTickTs = baseMs,
                currTickTs = baseMs + 1_000L,
                prevLtp = 24500.0,
                currLtp = 24508.5,
                prevConnState = UpstoxConnectionState.LIVE,
                currConnState = UpstoxConnectionState.LIVE,
                prev3mSig = "FORMING:0:0:$baseMs",
                curr3mSig = "FORMING:0:0:${baseMs + 1_000L}",
                prev15mSig = "FORMING:0:0:$baseMs",
                curr15mSig = "FORMING:0:0:${baseMs + 1_000L}"
            )
        )
    }

    @Test
    fun `11 Full watchlist, active chart, and background-foreground lifecycle over single shared socket`() {
        val frames = mutableListOf<String>()
        val now = istTimeMs(hour = 10, minute = 30)
        val client = UpstoxV3MarketDataClient(
            tokenStorage = InMemoryUpstoxTokenStorage(),
            clock = { now }
        )
        val mgr = client.subscriptionManager
        mgr.onWebSocketOpened(UpstoxControlFrameSender { frames.add(it); true })

        val rel = "NSE_EQ|INE002A01018"
        val hdfc = "NSE_EQ|INE040A01034"
        val sbin = "NSE_EQ|INE062A01020"

        // 1. User has RELIANCE & HDFCBANK on Watchlist (LTPC)
        mgr.replacePriorityTierKeys(UpstoxSubscriptionPriority.TIER_2_WATCHLIST, listOf(rel, hdfc), UpstoxFeedMode.LTPC)
        // 2. Scanner picks SBIN (LTPC)
        mgr.replacePriorityTierKeys(UpstoxSubscriptionPriority.TIER_2_SCANNER, listOf(sbin), UpstoxFeedMode.LTPC)
        assertEquals(5, client.getActiveSubscriptions().size) // NIFTY, BANKNIFTY, REL, HDFC, SBIN

        // 3. User opens RELIANCE chart -> promoted to FULL + candle enabled
        client.candleAggregator.enableCandleInstrument(rel, now)
        mgr.replacePriorityTierKeys(UpstoxSubscriptionPriority.TIER_1_ACTIVE_CHART, listOf(rel), UpstoxFeedMode.FULL)
        assertEquals(UpstoxFeedMode.FULL, client.getActiveSubscriptions()[rel])
        assertTrue(client.candleAggregator.isCandleEnabled(rel))

        // 4. App moves to background -> non-essential scanner paused; core & watchlist/chart stay consistent
        mgr.replacePriorityTierKeys(UpstoxSubscriptionPriority.TIER_2_SCANNER, emptyList(), UpstoxFeedMode.LTPC)
        assertFalse(client.getActiveSubscriptions().containsKey(sbin))
        assertEquals(UpstoxFeedMode.FULL, client.getActiveSubscriptions()[rel])

        // 5. Close active chart + prune unsubscribed cache when removing HDFCBANK from watchlist
        client.candleAggregator.disableCandleInstrument(rel, now)
        mgr.replacePriorityTierKeys(UpstoxSubscriptionPriority.TIER_1_ACTIVE_CHART, emptyList(), UpstoxFeedMode.FULL)
        assertEquals(UpstoxFeedMode.LTPC, client.getActiveSubscriptions()[rel])

        client.ingestDecodedTicks(listOf(UpstoxTick(hdfc, 1720.0, 200L, now)), now)
        assertTrue(client.latestTicks.value.containsKey(hdfc))
        client.unsubscribeInstruments(listOf(hdfc), UpstoxSubscriptionPriority.TIER_2_WATCHLIST)
        assertFalse(client.latestTicks.value.containsKey(hdfc))
        assertFalse(client.getActiveSubscriptions().containsKey(hdfc))
    }
}
