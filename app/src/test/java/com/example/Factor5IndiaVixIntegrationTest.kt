package com.example

import com.example.data.remote.upstox.UpstoxInstrumentMapping
import com.example.data.remote.upstox.UpstoxRestQuote
import com.example.data.remote.upstox.UpstoxTick
import com.example.data.remote.upstox.UpstoxConnectionState
import com.example.domain.engine.MarketDecisionEngine
import com.example.domain.engine.MarketSessionEngine
import com.example.domain.model.DataStatus
import com.example.domain.model.IndexQuote
import com.example.domain.model.MacroQuote
import com.example.ui.screens.resolveDashboardIndiaVixDisplay
import com.example.ui.viewmodel.MarketTerminalViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class Factor5IndiaVixIntegrationTest {

    private fun istMs(year: Int = 2026, month: Int = Calendar.DECEMBER, day: Int = 16, hour: Int, minute: Int): Long {
        val cal = Calendar.getInstance(TimeZone.getTimeZone("Asia/Kolkata"))
        cal.set(year, month, day, hour, minute, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    private val openMarketMs: Long = istMs(hour = 11, minute = 30)
    private val closedMarketMs: Long = istMs(hour = 17, minute = 0)

    private fun stubUnavailableMacro(): List<MacroQuote> = listOf(
        MacroQuote(
            id = "INDIAVIX",
            symbol = "^INDIAVIX",
            labelEn = "India VIX",
            labelHi = "इंडिया VIX",
            unit = "",
            price = null,
            changePercent = null,
            dataStatus = DataStatus.UNAVAILABLE,
            source = "Global Macro Feed Unavailable",
            lastUpdatedEpochMs = openMarketMs
        )
    )

    private fun vixIndex(
        price: Double? = 14.25,
        changePct: Double? = -3.40,
        status: DataStatus = DataStatus.LIVE,
        source: String = "UPSTOX V3",
        ts: Long = openMarketMs - 5_000L
    ): IndexQuote = IndexQuote(
        symbol = "^INDIAVIX",
        nameEn = "India VIX",
        nameHi = "इंडिया VIX",
        price = price,
        change = price?.let { -0.50 },
        changePercent = changePct,
        previousClose = price?.let { it + 0.50 },
        dayHigh = price,
        dayLow = price,
        dataStatus = status,
        source = source,
        lastUpdatedEpochMs = ts
    )

    private fun factor5From(
        indices: Map<String, IndexQuote>,
        macros: List<MacroQuote> = stubUnavailableMacro(),
        nowMs: Long = openMarketMs
    ) = MarketDecisionEngine.computeDecisionSnapshot(
        indices = indices,
        indexDailyBars = emptyMap(),
        macroQuotes = macros,
        fiiDiiFlow = null,
        niftyDerivatives = null,
        bankNiftyDerivatives = null,
        breadthByUniverse = emptyMap(),
        sectorMetrics = emptyList(),
        officialNews = emptyList(),
        nowEpochMs = nowMs
    ).factors.first { it.id == "INDIA_VIX" }

    @Test
    fun `1_genuine LIVE India VIX in indices reaches Factor 5 with exact timestamp and overrides macro stub`() {
        val tickTs = openMarketMs - 4_000L
        val factor5 = factor5From(
            indices = mapOf("^INDIAVIX" to vixIndex(price = 14.25, changePct = -3.40, status = DataStatus.LIVE, source = "UPSTOX V3", ts = tickTs)),
            macros = stubUnavailableMacro(),
            nowMs = openMarketMs
        )

        assertTrue(factor5.isAvailable)
        assertEquals(DataStatus.LIVE, factor5.dataStatus)
        assertEquals(tickTs, factor5.lastUpdatedEpochMs)
        assertEquals("UPSTOX V3", factor5.dataSource)
        assertTrue(factor5.currentValue.contains("14.25"))
        assertTrue(factor5.currentValue.contains("-3.40%"))
    }

    @Test
    fun `2_REST_SNAPSHOT remains REST_SNAPSHOT and is never promoted to LIVE`() {
        val restTs = openMarketMs - 45_000L
        val factor5 = factor5From(
            indices = mapOf("^INDIAVIX" to vixIndex(price = 15.10, changePct = 2.10, status = DataStatus.REST_SNAPSHOT, source = "UPSTOX REST", ts = restTs)),
            nowMs = openMarketMs
        )

        assertTrue(factor5.isAvailable)
        assertEquals(DataStatus.REST_SNAPSHOT, factor5.dataStatus)
        assertNotEquals(DataStatus.LIVE, factor5.dataStatus)
        assertEquals(restTs, factor5.lastUpdatedEpochMs)
        assertTrue(factor5.currentValue.contains("15.10"))
    }

    @Test
    fun `3_EOD remains EOD and is never promoted to LIVE`() {
        val eodTs = closedMarketMs - 60 * 60_000L
        val factor5 = factor5From(
            indices = mapOf("^INDIAVIX" to vixIndex(price = 13.80, changePct = -1.20, status = DataStatus.EOD, source = "UPSTOX REST", ts = eodTs)),
            nowMs = closedMarketMs
        )

        assertTrue(factor5.isAvailable)
        assertEquals(DataStatus.EOD, factor5.dataStatus)
        assertNotEquals(DataStatus.LIVE, factor5.dataStatus)
        assertEquals(eodTs, factor5.lastUpdatedEpochMs)
        assertTrue(factor5.currentValue.contains("13.80"))
    }

    @Test
    fun `4_DELAYED remains DELAYED and is never promoted to LIVE`() {
        val delayedTs = openMarketMs - 40_000L
        val factor5 = factor5From(
            indices = mapOf("^INDIAVIX" to vixIndex(price = 16.40, changePct = 4.50, status = DataStatus.DELAYED, source = "UPSTOX V3", ts = delayedTs)),
            nowMs = openMarketMs
        )

        assertTrue(factor5.isAvailable)
        assertEquals(DataStatus.DELAYED, factor5.dataStatus)
        assertNotEquals(DataStatus.LIVE, factor5.dataStatus)
        assertEquals(delayedTs, factor5.lastUpdatedEpochMs)
        assertTrue(factor5.currentValue.contains("16.40"))
    }

    @Test
    fun `5_STALE and expired quotes are not displayed as LIVE and produce unavailable Factor 5`() {
        val staleFlagFactor = factor5From(
            indices = mapOf("^INDIAVIX" to vixIndex(price = 14.00, changePct = 0.50, status = DataStatus.STALE, ts = openMarketMs - 10_000L)),
            nowMs = openMarketMs
        )
        assertFalse(staleFlagFactor.isAvailable)
        assertEquals(DataStatus.STALE, staleFlagFactor.dataStatus)
        assertEquals("DATA NOT AVAILABLE", staleFlagFactor.currentValue)

        val expiredLiveTs = openMarketMs - MarketSessionEngine.SIGNAL_MAX_STALENESS_MS - 1_000L
        val expiredLiveFactor = factor5From(
            indices = mapOf("^INDIAVIX" to vixIndex(price = 14.00, changePct = 0.50, status = DataStatus.LIVE, ts = expiredLiveTs)),
            nowMs = openMarketMs
        )
        assertFalse(expiredLiveFactor.isAvailable)
        assertEquals(DataStatus.STALE, expiredLiveFactor.dataStatus)
        assertEquals("DATA NOT AVAILABLE", expiredLiveFactor.currentValue)

        val expiredRestTs = openMarketMs - 181_000L
        val expiredRestFactor = factor5From(
            indices = mapOf("^INDIAVIX" to vixIndex(price = 14.00, changePct = 0.50, status = DataStatus.REST_SNAPSHOT, source = "UPSTOX REST", ts = expiredRestTs)),
            nowMs = openMarketMs
        )
        assertFalse(expiredRestFactor.isAvailable)
        assertEquals(DataStatus.STALE, expiredRestFactor.dataStatus)
        assertEquals("DATA NOT AVAILABLE", expiredRestFactor.currentValue)
    }

    @Test
    fun `6_UNAVAILABLE and 7_null quote remain UNAVAILABLE`() {
        val unavailFactor = factor5From(
            indices = mapOf("^INDIAVIX" to vixIndex(price = 14.00, changePct = 0.50, status = DataStatus.UNAVAILABLE, ts = openMarketMs - 5_000L)),
            nowMs = openMarketMs
        )
        assertFalse(unavailFactor.isAvailable)
        assertEquals(DataStatus.UNAVAILABLE, unavailFactor.dataStatus)
        assertEquals("DATA NOT AVAILABLE", unavailFactor.currentValue)
        assertEquals(0L, unavailFactor.lastUpdatedEpochMs)

        val nullFactor = factor5From(indices = emptyMap(), macros = emptyList(), nowMs = openMarketMs)
        assertFalse(nullFactor.isAvailable)
        assertEquals(DataStatus.UNAVAILABLE, nullFactor.dataStatus)
        assertEquals("DATA NOT AVAILABLE", nullFactor.currentValue)
        assertEquals(0L, nullFactor.lastUpdatedEpochMs)
    }

    @Test
    fun `8_missing_zero and 9_future timestamps are rejected as UNAVAILABLE`() {
        val zeroTsFactor = factor5From(
            indices = mapOf("^INDIAVIX" to vixIndex(price = 14.20, status = DataStatus.LIVE, ts = 0L)),
            nowMs = openMarketMs
        )
        assertFalse(zeroTsFactor.isAvailable)
        assertEquals(DataStatus.UNAVAILABLE, zeroTsFactor.dataStatus)
        assertEquals("DATA NOT AVAILABLE", zeroTsFactor.currentValue)
        assertEquals(0L, zeroTsFactor.lastUpdatedEpochMs)

        val futureTsFactor = factor5From(
            indices = mapOf("^INDIAVIX" to vixIndex(price = 14.20, status = DataStatus.LIVE, ts = openMarketMs + 5_000L)),
            nowMs = openMarketMs
        )
        assertFalse(futureTsFactor.isAvailable)
        assertEquals(DataStatus.UNAVAILABLE, futureTsFactor.dataStatus)
        assertEquals("DATA NOT AVAILABLE", futureTsFactor.currentValue)
        assertEquals(0L, futureTsFactor.lastUpdatedEpochMs)
    }

    @Test
    fun `invalid existing index quote does not silently fall back to older valid macro quote`() {
        val olderValidMacro = listOf(
            MacroQuote(
                id = "INDIAVIX",
                symbol = "^INDIAVIX",
                labelEn = "India VIX",
                labelHi = "इंडिया VIX",
                unit = "",
                price = 13.50,
                changePercent = -2.0,
                dataStatus = DataStatus.LIVE,
                source = "OLD MACRO",
                lastUpdatedEpochMs = openMarketMs - 30_000L
            )
        )
        val staleIndex = mapOf("^INDIAVIX" to vixIndex(price = 19.0, status = DataStatus.STALE, ts = openMarketMs - 20_000L))

        val factor5 = factor5From(indices = staleIndex, macros = olderValidMacro, nowMs = openMarketMs)
        assertFalse(factor5.isAvailable)
        assertEquals(DataStatus.STALE, factor5.dataStatus)
        assertEquals("DATA NOT AVAILABLE", factor5.currentValue)

        val dashVix = resolveDashboardIndiaVixDisplay(indices = staleIndex, macroQuotes = olderValidMacro, nowEpochMs = openMarketMs)
        assertFalse(dashVix.isAvailable)
        assertEquals(DataStatus.STALE, dashVix.status)
        assertNull(dashVix.price)

        val summary = MarketTerminalViewModel.buildGlobalImpactSummary(
            symbol = "^NSEI",
            macros = olderValidMacro,
            niftyQuote = null,
            indiaVixQuote = staleIndex["^INDIAVIX"],
            nowMs = openMarketMs
        )
        assertFalse("Invalid index quote must suppress India VIX in Global Impact Summary", summary.contains("India VIX"))
    }

    @Test
    fun `10_Dashboard Factor 5 and Global Impact Summary resolve consistent authoritative India VIX`() {
        val restTs = openMarketMs - 25_000L
        val vixQuote = vixIndex(price = 17.65, changePct = 5.10, status = DataStatus.REST_SNAPSHOT, source = "UPSTOX REST", ts = restTs)
        val indices = mapOf("^INDIAVIX" to vixQuote)
        val syncedMacros = MarketTerminalViewModel.syncIndiaVixMacroFromIndices(stubUnavailableMacro(), indices)

        val factor5 = factor5From(indices = indices, macros = syncedMacros, nowMs = openMarketMs)
        val dash = resolveDashboardIndiaVixDisplay(indices = indices, macroQuotes = syncedMacros, nowEpochMs = openMarketMs)
        val impact = MarketTerminalViewModel.buildGlobalImpactSummary(
            symbol = "RELIANCE.NS",
            macros = syncedMacros,
            niftyQuote = null,
            indiaVixQuote = indices["^INDIAVIX"],
            nowMs = openMarketMs
        )

        assertTrue(factor5.isAvailable)
        assertTrue(dash.isAvailable)
        assertEquals(DataStatus.REST_SNAPSHOT, factor5.dataStatus)
        assertEquals(DataStatus.REST_SNAPSHOT, dash.status)
        assertEquals(restTs, factor5.lastUpdatedEpochMs)
        assertEquals(restTs, dash.lastUpdatedEpochMs)
        assertEquals(17.65, dash.price ?: 0.0, 1e-6)
        assertTrue(factor5.currentValue.contains("17.65"))
        assertTrue(impact.contains("India VIX 17.65"))
    }

    @Test
    fun `11_WebSocket tick and status degradation propagate cleanly across indices macros Factor 5 and Dashboard`() {
        val tickTs = openMarketMs - 2_000L
        val wsIndices = MarketTerminalViewModel.overlayUpstoxTicksIntoIndices(
            indices = emptyMap(),
            ticks = mapOf(
                UpstoxInstrumentMapping.UPSTOX_KEY_INDIA_VIX to UpstoxTick(
                    instrumentKey = UpstoxInstrumentMapping.UPSTOX_KEY_INDIA_VIX,
                    ltp = 12.90,
                    volume = 0L,
                    timestampEpochMs = tickTs,
                    closePrice = 13.50
                )
            ),
            connState = UpstoxConnectionState.LIVE,
            nowMs = openMarketMs
        )
        val syncedMacros = MarketTerminalViewModel.syncIndiaVixMacroFromIndices(stubUnavailableMacro(), wsIndices)

        val initialDecision = MarketDecisionEngine.computeDecisionSnapshot(
            indices = emptyMap(),
            indexDailyBars = emptyMap(),
            macroQuotes = stubUnavailableMacro(),
            fiiDiiFlow = null,
            niftyDerivatives = null,
            bankNiftyDerivatives = null,
            breadthByUniverse = emptyMap(),
            sectorMetrics = emptyList(),
            officialNews = emptyList(),
            nowEpochMs = openMarketMs
        )
        assertFalse(initialDecision.factors.first { it.id == "INDIA_VIX" }.isAvailable)

        val liveDecision = MarketDecisionEngine.refreshIndiaVixDecisionFactor(
            snapshot = initialDecision,
            indices = wsIndices,
            macroQuotes = syncedMacros,
            nowEpochMs = openMarketMs
        )!!
        val liveFactor5 = liveDecision.factors.first { it.id == "INDIA_VIX" }
        assertTrue(liveFactor5.isAvailable)
        assertEquals(DataStatus.LIVE, liveFactor5.dataStatus)
        assertEquals(tickTs, liveFactor5.lastUpdatedEpochMs)
        assertTrue(liveFactor5.currentValue.contains("12.90"))

        // When WS degrades to STALE -> DELAYED, Factor 5 must not stay LIVE
        val degradedIndices = MarketTerminalViewModel.syncUpstoxIndicesStatus(
            indices = wsIndices,
            connState = UpstoxConnectionState.STALE,
            nowMs = openMarketMs + 20_000L
        )
        val degradedMacros = MarketTerminalViewModel.syncIndiaVixMacroFromIndices(syncedMacros, degradedIndices)
        val degradedDecision = MarketDecisionEngine.refreshIndiaVixDecisionFactor(
            snapshot = liveDecision,
            indices = degradedIndices,
            macroQuotes = degradedMacros,
            nowEpochMs = openMarketMs + 20_000L
        )!!
        val degradedFactor5 = degradedDecision.factors.first { it.id == "INDIA_VIX" }
        assertEquals(DataStatus.DELAYED, degradedFactor5.dataStatus)
        assertNotEquals(DataStatus.LIVE, degradedFactor5.dataStatus)

        // When WS disconnects -> UNAVAILABLE, Factor 5 must become UNAVAILABLE
        val disconnIndices = MarketTerminalViewModel.syncUpstoxIndicesStatus(
            indices = wsIndices,
            connState = UpstoxConnectionState.DISCONNECTED,
            nowMs = openMarketMs + 25_000L
        )
        val disconnMacros = MarketTerminalViewModel.syncIndiaVixMacroFromIndices(degradedMacros, disconnIndices)
        val disconnDecision = MarketDecisionEngine.refreshIndiaVixDecisionFactor(
            snapshot = degradedDecision,
            indices = disconnIndices,
            macroQuotes = disconnMacros,
            nowEpochMs = openMarketMs + 25_000L
        )!!
        val disconnFactor5 = disconnDecision.factors.first { it.id == "INDIA_VIX" }
        assertFalse(disconnFactor5.isAvailable)
        assertEquals(DataStatus.UNAVAILABLE, disconnFactor5.dataStatus)
        assertEquals("DATA NOT AVAILABLE", disconnFactor5.currentValue)
    }

    @Test
    fun `12_REST polling merge and freshness sync preserve REST_SNAPSHOT without LIVE promotion`() {
        val restTs = openMarketMs - 30_000L
        val restQuote = UpstoxRestQuote(
            instrumentKey = UpstoxInstrumentMapping.UPSTOX_KEY_INDIA_VIX,
            tradingSymbol = "India VIX",
            lastPrice = 15.80,
            openPrice = 15.20,
            highPrice = 16.00,
            lowPrice = 15.10,
            previousClose = 15.00,
            netChange = 0.80,
            changePercent = 5.3333,
            volume = 0L,
            averagePrice = 0.0,
            oi = 0.0,
            feedTimestampMs = restTs,
            fetchedAtMs = openMarketMs
        )
        val restIndices = MarketTerminalViewModel.mergeUpstoxRestQuotesIntoIndices(
            existingIndices = emptyMap(),
            restQuotes = mapOf(UpstoxInstrumentMapping.UPSTOX_KEY_INDIA_VIX to restQuote),
            keyToAppSymbol = mapOf(UpstoxInstrumentMapping.UPSTOX_KEY_INDIA_VIX to UpstoxInstrumentMapping.APP_SYMBOL_INDIA_VIX),
            isExchangeOpen = true,
            nowMs = openMarketMs
        )
        // Even when WS connectionState is LIVE, REST source for ^INDIAVIX must NOT be promoted to LIVE
        val syncedRestIndices = MarketTerminalViewModel.syncUpstoxIndicesStatus(
            indices = restIndices,
            connState = UpstoxConnectionState.LIVE,
            nowMs = openMarketMs + 10_000L
        )
        val syncedRestMacros = MarketTerminalViewModel.syncIndiaVixMacroFromIndices(stubUnavailableMacro(), syncedRestIndices)
        val restFactor5 = factor5From(indices = syncedRestIndices, macros = syncedRestMacros, nowMs = openMarketMs + 10_000L)

        assertTrue(restFactor5.isAvailable)
        assertEquals(DataStatus.REST_SNAPSHOT, restFactor5.dataStatus)
        assertNotEquals(DataStatus.LIVE, restFactor5.dataStatus)
        assertEquals(restTs, restFactor5.lastUpdatedEpochMs)
        assertTrue(restFactor5.currentValue.contains("15.80"))

        // After REST threshold (> 180s), REST India VIX degrades to STALE and is rejected by Factor 5
        val staleRestIndices = MarketTerminalViewModel.syncUpstoxIndicesStatus(
            indices = syncedRestIndices,
            connState = UpstoxConnectionState.LIVE,
            nowMs = restTs + 190_000L
        )
        val staleRestMacros = MarketTerminalViewModel.syncIndiaVixMacroFromIndices(syncedRestMacros, staleRestIndices)
        val staleRestFactor5 = factor5From(indices = staleRestIndices, macros = staleRestMacros, nowMs = restTs + 190_000L)

        assertFalse(staleRestFactor5.isAvailable)
        assertEquals(DataStatus.STALE, staleRestFactor5.dataStatus)
        assertEquals("DATA NOT AVAILABLE", staleRestFactor5.currentValue)
    }
}
