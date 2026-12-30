package com.example

import com.example.data.remote.FreePublicMarketDataProvider
import com.example.data.remote.upstox.InMemoryUpstoxTokenStorage
import com.example.data.remote.upstox.UpstoxConnectionState
import com.example.data.remote.upstox.UpstoxInstrumentMapping
import com.example.data.remote.upstox.UpstoxProtobufTestHelper
import com.example.data.remote.upstox.UpstoxTick
import com.example.data.remote.upstox.UpstoxV3MarketDataClient
import com.example.domain.engine.NiftyOptionSignalEngine
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.DataStatus
import com.example.domain.model.IndexQuote
import com.example.domain.model.NiftySignalAction
import com.example.ui.viewmodel.MarketTerminalViewModel
import com.example.ui.viewmodel.TerminalUiState
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

/**
 * Pure-JVM tests for Phase 5.2: Complete Yahoo Finance Removal & Upstox V3 Priority / Honest Status Rules.
 */
class Phase52YahooRemovalAndUpstoxPriorityTest {

    private val istTz: TimeZone = TimeZone.getTimeZone("Asia/Kolkata")

    private fun istTimeMs(
        year: Int = 2026,
        month: Int = Calendar.DECEMBER,
        day: Int = 3, // Thursday trading session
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
    fun `FreePublicMarketDataProvider never uses Yahoo sources and returns UNAVAILABLE when feed absent`() = runBlocking {
        val provider = FreePublicMarketDataProvider()
        assertFalse(provider.providerName.contains("Yahoo", ignoreCase = true))
        assertTrue(provider.providerName.contains("Upstox", ignoreCase = true))

        val core = provider.fetchCoreIndicesAndMacros()
        assertTrue(core.indices.isNotEmpty())
        core.indices.values.forEach { quote ->
            assertEquals(DataStatus.UNAVAILABLE, quote.dataStatus)
            assertNull(quote.price)
            assertFalse("Source must not reference Yahoo: ${quote.source}", quote.source.contains("Yahoo", ignoreCase = true))
        }
        core.macroQuotes.forEach { macro ->
            assertEquals(DataStatus.UNAVAILABLE, macro.dataStatus)
            assertNull(macro.price)
            assertFalse("Macro source must not reference Yahoo: ${macro.source}", macro.source.contains("Yahoo", ignoreCase = true))
        }

        assertTrue(provider.fetchCoreBreadthStocks().isEmpty())
        assertTrue(provider.fetchRemainingStocks(emptySet()).isEmpty())
        assertTrue(provider.fetchQuickQuotes(listOf("RELIANCE.NS", "^NSEI")).isEmpty())
        assertNull(provider.fetchStockTimeframeBars("RELIANCE.NS", ChartTimeframe.M15))

        val searchResults = provider.searchGlobalSymbols("RELIANCE")
        assertTrue(searchResults.any { it.symbol == "RELIANCE.NS" })
    }

    @Test
    fun `TerminalUiState defaults are honest and free of Yahoo references`() {
        val defaults = TerminalUiState()
        assertFalse(defaults.providerName.contains("Yahoo", ignoreCase = true))
        assertFalse(defaults.statusDetail.contains("Yahoo", ignoreCase = true))
        assertEquals(UpstoxConnectionState.DISCONNECTED, defaults.upstoxConnectionState)
        assertFalse(defaults.upstoxTokenConfigured)
        assertEquals(0L, defaults.upstoxDecodedTickCount)
        assertEquals(0L, defaults.upstoxLastTickMs)
    }

    @Test
    fun `Upstox overlay creates and updates NIFTY 50 and BANK NIFTY quotes even from empty indices map`() {
        val nowMs = istTimeMs(hour = 11, minute = 10, second = 5)
        val niftyTick = UpstoxTick(
            instrumentKey = UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_50,
            ltp = 24785.50,
            volume = 0L,
            timestampEpochMs = nowMs,
            closePrice = 24650.0
        )
        val bankNiftyTick = UpstoxTick(
            instrumentKey = UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_BANK,
            ltp = 52410.25,
            volume = 0L,
            timestampEpochMs = nowMs,
            closePrice = 52100.0
        )
        val ticks = mapOf(
            UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_50 to niftyTick,
            UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_BANK to bankNiftyTick
        )

        val overlaid = MarketTerminalViewModel.overlayUpstoxTicksIntoIndices(
            indices = emptyMap(),
            ticks = ticks,
            connState = UpstoxConnectionState.LIVE,
            nowMs = nowMs
        )

        val nifty = overlaid["^NSEI"]
        assertNotNull(nifty)
        assertEquals(24785.50, nifty!!.price!!, 0.001)
        assertEquals("UPSTOX V3", nifty.source)
        assertEquals(DataStatus.LIVE, nifty.dataStatus)
        assertEquals(135.50, nifty.change!!, 0.001)

        val bankNifty = overlaid["^NSEBANK"]
        assertNotNull(bankNifty)
        assertEquals(52410.25, bankNifty!!.price!!, 0.001)
        assertEquals("UPSTOX V3", bankNifty.source)
        assertEquals(DataStatus.LIVE, bankNifty.dataStatus)
    }

    @Test
    fun `UNAVAILABLE provider overlay does not overwrite fresh Upstox live ticks`() {
        val t1 = istTimeMs(hour = 11, minute = 20, second = 0)
        val t2 = t1 + 2_000L
        val liveTick = UpstoxTick(
            instrumentKey = UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_50,
            ltp = 24820.75,
            volume = 0L,
            timestampEpochMs = t1,
            closePrice = 24700.0
        )

        val unavailableStage = mapOf(
            "^NSEI" to IndexQuote(
                symbol = "^NSEI",
                nameEn = "Nifty 50",
                nameHi = "निफ्टी 50",
                price = null,
                change = null,
                changePercent = null,
                previousClose = null,
                dayHigh = null,
                dayLow = null,
                dataStatus = DataStatus.UNAVAILABLE,
                source = "Upstox V3 Feed Required",
                lastUpdatedEpochMs = t2
            )
        )

        val overlaid = MarketTerminalViewModel.overlayUpstoxTicksIntoIndices(
            indices = unavailableStage,
            ticks = mapOf(UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_50 to liveTick),
            connState = UpstoxConnectionState.LIVE,
            nowMs = t2
        )

        val nifty = overlaid["^NSEI"]!!
        assertEquals(24820.75, nifty.price!!, 0.001)
        assertEquals(DataStatus.LIVE, nifty.dataStatus)
        assertEquals("UPSTOX V3", nifty.source)
    }

    @Test
    fun `Stale, disconnected, unauthorized, and market closed states immediately strip LIVE label`() {
        val nowMs = istTimeMs(hour = 12, minute = 0, second = 0)
        val liveMap = MarketTerminalViewModel.overlayUpstoxTicksIntoIndices(
            indices = emptyMap(),
            ticks = mapOf(
                UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_50 to UpstoxTick(
                    instrumentKey = UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_50,
                    ltp = 24800.0,
                    volume = 0L,
                    timestampEpochMs = nowMs
                )
            ),
            connState = UpstoxConnectionState.LIVE,
            nowMs = nowMs
        )
        assertEquals(DataStatus.LIVE, liveMap["^NSEI"]?.dataStatus)

        val staleMap = MarketTerminalViewModel.syncUpstoxIndicesStatus(
            indices = liveMap,
            connState = UpstoxConnectionState.STALE,
            nowMs = nowMs + 25_000L
        )
        assertEquals(DataStatus.DELAYED, staleMap["^NSEI"]?.dataStatus)

        val disconnectedMap = MarketTerminalViewModel.syncUpstoxIndicesStatus(
            indices = liveMap,
            connState = UpstoxConnectionState.DISCONNECTED,
            nowMs = nowMs + 25_000L
        )
        assertEquals(DataStatus.UNAVAILABLE, disconnectedMap["^NSEI"]?.dataStatus)

        val unauthMap = MarketTerminalViewModel.syncUpstoxIndicesStatus(
            indices = liveMap,
            connState = UpstoxConnectionState.UNAUTHORIZED,
            nowMs = nowMs + 25_000L
        )
        assertEquals(DataStatus.UNAVAILABLE, unauthMap["^NSEI"]?.dataStatus)

        val closedMap = MarketTerminalViewModel.syncUpstoxIndicesStatus(
            indices = liveMap,
            connState = UpstoxConnectionState.MARKET_CLOSED,
            nowMs = istTimeMs(hour = 16, minute = 0, second = 0)
        )
        assertEquals(DataStatus.EOD, closedMap["^NSEI"]?.dataStatus)
    }

    @Test
    fun `Out-of-order older Upstox tick never overwrites newer Upstox LTP`() {
        val newerMs = istTimeMs(hour = 13, minute = 5, second = 30)
        val olderMs = newerMs - 10_000L
        val target = mutableMapOf(
            "^NSEI" to IndexQuote(
                symbol = "^NSEI",
                nameEn = "Nifty 50",
                nameHi = "निफ्टी 50",
                price = 24910.0,
                change = 110.0,
                changePercent = 0.44,
                previousClose = 24800.0,
                dayHigh = null,
                dayLow = null,
                dataStatus = DataStatus.LIVE,
                source = "UPSTOX V3",
                lastUpdatedEpochMs = newerMs
            )
        )

        MarketTerminalViewModel.upsertUpstoxIndexQuote(
            target = target,
            appSymbol = "^NSEI",
            nameEn = "Nifty 50",
            nameHi = "निफ्टी 50",
            tick = UpstoxTick(
                instrumentKey = UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_50,
                ltp = 24750.0,
                volume = 0L,
                timestampEpochMs = olderMs
            ),
            connState = UpstoxConnectionState.LIVE,
            nowMs = newerMs
        )

        assertEquals(24910.0, target["^NSEI"]!!.price!!, 0.001)
        assertEquals(newerMs, target["^NSEI"]!!.lastUpdatedEpochMs)
    }

    @Test
    fun `Upstox client tick ingestion drives LIVE to STALE to DISCONNECTED telemetry and blocks stale signals`() {
        var nowMs = istTimeMs(hour = 10, minute = 45, second = 0)
        val client = UpstoxV3MarketDataClient(
            tokenStorage = InMemoryUpstoxTokenStorage("runtime_test_token"),
            tickStaleThresholdMs = 15_000L,
            clock = { nowMs }
        )
        val packet = UpstoxProtobufTestHelper.encodeIndexFullFeedResponse(
            instrumentKey = UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_50,
            ltp = 24650.0,
            ltt = nowMs,
            cp = 24500.0
        )

        client.processBinaryBytes(packet, nowMs)
        assertEquals(UpstoxConnectionState.LIVE, client.connectionState.value)
        assertEquals(1L, client.decodedTickCount.value)
        assertEquals(0L, client.getTickAgeSeconds(nowMs))

        nowMs += 20_000L
        client.refreshFreshnessState(nowMs)
        assertEquals(UpstoxConnectionState.STALE, client.connectionState.value)
        assertEquals(20L, client.getTickAgeSeconds(nowMs))

        val staleSignal = NiftyOptionSignalEngine.evaluateFromUpstoxCandles(
            cmp = 24650.0,
            connectionState = client.connectionState.value,
            snapshot15m = client.candleAggregator.getSnapshot(UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_50, 15, nowMs),
            snapshot3m = client.candleAggregator.getSnapshot(UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_50, 3, nowMs),
            lastTickTimestampMs = client.lastTickTimestampMs.value,
            nowEpochMs = nowMs
        )
        assertEquals(NiftySignalAction.WAIT, staleSignal.action)
        assertFalse(staleSignal.isLiveFreshData)

        client.disconnect()
        assertEquals(UpstoxConnectionState.DISCONNECTED, client.connectionState.value)
    }
}
