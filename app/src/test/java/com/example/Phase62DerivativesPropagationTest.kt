package com.example

import com.example.data.remote.FreePublicMarketDataProvider
import com.example.domain.engine.AdvancedTradingEngine
import com.example.domain.engine.IntradaySuiteEngine
import com.example.domain.engine.MarketDecisionEngine
import com.example.domain.engine.OhlcvBar
import com.example.domain.engine.OptionActionRecommendation
import com.example.domain.model.DataStatus
import com.example.domain.model.DerivativesChainSnapshot
import com.example.domain.model.FiiDiiFlowData
import com.example.domain.model.IndexQuote
import com.example.domain.model.IntradayTipAction
import com.example.domain.model.MacroQuote
import com.example.domain.model.MarketUniverse
import com.example.domain.model.OptionBuildupType
import com.example.domain.model.OptionChainStrikeRow
import com.example.domain.model.SmartAlertItem
import com.example.domain.model.SmartAlertRuleType
import com.example.domain.model.UnusualOiAlert
import com.example.ui.viewmodel.MarketTerminalViewModel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

class Phase62DerivativesPropagationTest {

    // Open IST session timestamp: Friday 2026-12-04 11:30:00 IST
    private val openMarketMs: Long = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("Asia/Kolkata")
    }.parse("2026-12-04 11:30:00")!!.time

    private val closedMarketMs: Long = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("Asia/Kolkata")
    }.parse("2026-12-05 11:30:00")!!.time // Saturday

    private fun makeLiveDerivativesSnapshot(
        indexName: String = "NIFTY 50",
        fetchedAtMs: Long = openMarketMs - 15_000L,
        status: DataStatus = DataStatus.LIVE,
        source: String = "Upstox V3 Live Derivatives",
        pcr: Double = 1.32,
        spot: Double = 24510.0
    ): DerivativesChainSnapshot {
        val strikeRows = listOf(24400.0, 24500.0, 24600.0).map { strike ->
            OptionChainStrikeRow(
                strikePrice = strike,
                ceLtp = 140.0,
                ceChange = 12.0,
                ceOi = 3_200_000L,
                ceChangeInOi = -150_000L,
                ceVolume = 120_000L,
                ceIv = 13.5,
                ceBuildup = OptionBuildupType.SHORT_COVERING,
                peLtp = 120.0,
                peChange = -14.0,
                peOi = 4_800_000L,
                peChangeInOi = 420_000L,
                peVolume = 180_000L,
                peIv = 14.0,
                peBuildup = OptionBuildupType.SHORT_BUILDUP,
                isAtm = strike == 24500.0
            )
        }
        return DerivativesChainSnapshot(
            indexName = indexName,
            futuresOi = null,
            futuresOiChangePct = null,
            pcr = pcr,
            maxPainStrike = 24500.0,
            highestCallOiStrike = 24600.0,
            highestPutOiStrike = 24400.0,
            callWritingChange = 120_000L,
            putWritingChange = 480_000L,
            dataStatus = status,
            source = source,
            lastUpdatedEpochMs = fetchedAtMs,
            statusNote = "3 strikes parsed for Exp 2026-12-10",
            expiryDate = "2026-12-10",
            underlyingPrice = spot,
            strikeRows = strikeRows,
            unusualOiAlerts = listOf(
                UnusualOiAlert(
                    indexName = indexName,
                    strikePrice = 24500.0,
                    side = "PE",
                    changeInOi = 420_000L,
                    totalOi = 4_800_000L,
                    buildup = OptionBuildupType.SHORT_BUILDUP,
                    explanation = "Put OI spike near ATM",
                    volume = 180_000L,
                    alertType = "OI_SPIKE"
                )
            )
        )
    }

    private fun makeDailyBars(startPrice: Double = 24200.0, count: Int = 35): List<OhlcvBar> {
        return (0 until count).map { i ->
            val close = startPrice + i * 10.0
            val tsSec = (openMarketMs / 1000L) - ((count - i) * 86_400L)
            OhlcvBar(
                timestampSec = tsSec,
                open = close - 5.0,
                high = close + 8.0,
                low = close - 8.0,
                close = close,
                volume = 0L
            )
        }
    }

    @Test
    fun `BUG02 fresh LIVE derivatives snapshot is never overwritten by UNAVAILABLE legacy stub`() = runBlocking {
        val legacyStub = FreePublicMarketDataProvider().fetchNseDirectBundlePublic().niftyDerivatives
        assertEquals(DataStatus.UNAVAILABLE, legacyStub.dataStatus)

        val freshExisting = makeLiveDerivativesSnapshot(
            indexName = "NIFTY 50",
            fetchedAtMs = openMarketMs - 20_000L,
            status = DataStatus.LIVE
        )

        val resolved = MarketTerminalViewModel.resolveEffectiveDerivativesSnapshot(
            indexName = "NIFTY 50",
            incomingUpstox = legacyStub, // UNAVAILABLE stub from buildMergedFeedBundle
            existingSnapshot = freshExisting,
            fallbackStub = legacyStub,
            nowEpochMs = openMarketMs
        )

        assertNotNull(resolved)
        assertEquals(DataStatus.LIVE, resolved!!.dataStatus)
        assertEquals(1.32, resolved.pcr ?: 0.0, 0.001)
        assertEquals(480_000L, resolved.putWritingChange)
        assertFalse(resolved.strikeRows.isEmpty())
    }

    @Test
    fun `BUG02 order-of-execution propagates fresh LIVE derivatives into DecisionEngine Suite Alerts Tips and Summary while rejecting REST_SNAPSHOT`() = runBlocking {
        val legacyBundle = FreePublicMarketDataProvider().fetchNseDirectBundlePublic()
        val freshNifty = makeLiveDerivativesSnapshot("NIFTY 50", fetchedAtMs = openMarketMs - 10_000L, pcr = 1.34, spot = 24520.0)
        val freshBank = makeLiveDerivativesSnapshot("BANK NIFTY", fetchedAtMs = openMarketMs - 10_000L, pcr = 1.18, spot = 52400.0)

        // Reproduce old bug: using legacy UNAVAILABLE stub gives unavailable PCR & Writing factors
        val oldOrderDecision = MarketDecisionEngine.computeDecisionSnapshot(
            indices = mapOf(
                "^NSEI" to IndexQuote("^NSEI", "Nifty 50", "निफ्टी 50", 24520.0, 110.0, 0.45, 24410.0, 24540.0, 24400.0, DataStatus.LIVE, "UPSTOX WS", openMarketMs - 5_000L)
            ),
            indexDailyBars = mapOf("^NSEI" to makeDailyBars()),
            macroQuotes = emptyList(),
            fiiDiiFlow = legacyBundle.fiiDiiFlow,
            niftyDerivatives = legacyBundle.niftyDerivatives,
            bankNiftyDerivatives = legacyBundle.bankNiftyDerivatives,
            breadthByUniverse = emptyMap(),
            sectorMetrics = emptyList(),
            officialNews = emptyList(),
            nowEpochMs = openMarketMs
        )
        assertFalse(oldOrderDecision.factors.first { it.id == "OPTION_CHAIN_PCR" }.isAvailable)
        assertFalse(oldOrderDecision.factors.first { it.id == "CALL_PUT_WRITING" }.isAvailable)

        // New fixed order: resolve fresh LIVE derivatives BEFORE downstream engine evaluation
        val resolvedNifty = MarketTerminalViewModel.resolveEffectiveDerivativesSnapshot(
            indexName = "NIFTY 50",
            incomingUpstox = freshNifty,
            existingSnapshot = null,
            fallbackStub = legacyBundle.niftyDerivatives,
            nowEpochMs = openMarketMs
        )
        val resolvedBank = MarketTerminalViewModel.resolveEffectiveDerivativesSnapshot(
            indexName = "BANK NIFTY",
            incomingUpstox = freshBank,
            existingSnapshot = null,
            fallbackStub = legacyBundle.bankNiftyDerivatives,
            nowEpochMs = openMarketMs
        )

        val indices = mapOf(
            "^NSEI" to IndexQuote("^NSEI", "Nifty 50", "निफ्टी 50", 24520.0, 110.0, 0.45, 24410.0, 24540.0, 24400.0, DataStatus.LIVE, "UPSTOX WS", openMarketMs - 5_000L),
            "^NSEBANK" to IndexQuote("^NSEBANK", "Bank Nifty", "बैंक निफ्टी", 52400.0, 220.0, 0.42, 52180.0, 52450.0, 52100.0, DataStatus.LIVE, "UPSTOX WS", openMarketMs - 5_000L)
        )
        val bars = mapOf(
            "^NSEI" to makeDailyBars(24200.0),
            "^NSEBANK" to makeDailyBars(52000.0)
        )

        val fixedDecision = MarketDecisionEngine.computeDecisionSnapshot(
            indices = indices,
            indexDailyBars = bars,
            macroQuotes = listOf(
                MacroQuote("INDIAVIX", "^INDIAVIX", "India VIX", "इंडिया VIX", "", 13.5, -2.1, DataStatus.LIVE, "UPSTOX WS", openMarketMs - 5_000L)
            ),
            fiiDiiFlow = FiiDiiFlowData("04-Dec-2026", null, null, null, null, null, null, DataStatus.UNAVAILABLE, "Upstox", "Unavailable"),
            niftyDerivatives = resolvedNifty,
            bankNiftyDerivatives = resolvedBank,
            breadthByUniverse = emptyMap(),
            sectorMetrics = emptyList(),
            officialNews = emptyList(),
            nowEpochMs = openMarketMs
        )
        val pcrFactor = fixedDecision.factors.first { it.id == "OPTION_CHAIN_PCR" }
        val writeFactor = fixedDecision.factors.first { it.id == "CALL_PUT_WRITING" }
        assertTrue(pcrFactor.isAvailable)
        assertEquals(DataStatus.LIVE, pcrFactor.dataStatus)
        assertTrue(pcrFactor.currentValue.contains("1.34"))
        assertTrue(writeFactor.isAvailable)
        assertEquals(DataStatus.LIVE, writeFactor.dataStatus)

        // IntradaySuiteEngine trade confirmations receive PCR cleanly for LIVE derivatives
        val confirmations = IntradaySuiteEngine.computeTradeConfirmations(
            indices = indices,
            indexDailyBars = bars,
            macroQuotes = emptyList(),
            niftyDerivatives = resolvedNifty,
            bankNiftyDerivatives = resolvedBank,
            breadthByUniverse = emptyMap(),
            nowEpochMs = openMarketMs
        )
        val niftyOiCheck = confirmations.first { it.instrument == "NIFTY 50" }.checks.first { it.id == "OI" }
        assertTrue(niftyOiCheck.valueText.contains("1.34"))
        // BANK NIFTY is out of blueprint scope (FeatureFlags.bankNiftyOptionsEnabled = false): no confirmation card.
        assertTrue(confirmations.none { it.instrument == "BANK NIFTY" })

        // IntradaySuiteEngine Smart Alerts receive unusual OI alerts for LIVE derivatives
        val alerts = listOf(
            SmartAlertItem(1L, "NIFTY", "NIFTY 50", SmartAlertRuleType.UNUSUAL_OI, null, true, 0L, "", openMarketMs - 60_000L)
        )
        val triggered = IntradaySuiteEngine.evaluateSmartAlerts(
            alerts = alerts,
            indices = indices,
            stocks = emptyMap(),
            niftyDerivatives = resolvedNifty,
            bankNiftyDerivatives = resolvedBank,
            nowEpochMs = openMarketMs
        )
        assertEquals(1, triggered.size)
        assertTrue(triggered.first().message.replace(",", "").contains("24500"))

        // AdvancedTradingEngine.generateIntradayTips receives PCR context for LIVE derivatives
        val tips = AdvancedTradingEngine.generateIntradayTips(
            indices = indices,
            indexDailyBars = bars,
            stockQuotes = emptyMap(),
            breadthByUniverse = emptyMap(),
            niftyDerivatives = resolvedNifty,
            bankNiftyDerivatives = resolvedBank,
            nowEpochMs = openMarketMs
        )
        val niftyTip = tips.first { it.symbol == "^NSEI" }
        assertTrue(niftyTip.oiPcrSummary.contains("1.34"))

        // Options summary matches index spot cleanly for LIVE derivatives
        val summary = MarketTerminalViewModel.computeOptionsSummaryForDerivatives(
            niftyDerivatives = resolvedNifty,
            bankNiftyDerivatives = resolvedBank,
            finniftyDerivatives = null,
            indices = indices,
            stockQuotes = emptyMap(),
            nowEpochMs = openMarketMs
        )
        assertNotNull(summary)
        assertEquals("NIFTY 50", summary!!.symbol)
        assertEquals(24520.0, summary.spotPrice, 0.001)
        assertEquals(1.5, summary.pcr ?: 0.0, 0.001)

        // BUG-09 strictness: REST_SNAPSHOT derivatives must NOT pass downstream intraday gates
        val restSnapNifty = makeLiveDerivativesSnapshot(
            indexName = "NIFTY 50",
            fetchedAtMs = openMarketMs - 10_000L,
            status = DataStatus.REST_SNAPSHOT,
            source = "Upstox V2 Option Chain (REST Snapshot)",
            pcr = 1.34,
            spot = 24520.0
        )
        val restDecision = MarketDecisionEngine.computeDecisionSnapshot(
            indices = indices,
            indexDailyBars = bars,
            macroQuotes = emptyList(),
            fiiDiiFlow = FiiDiiFlowData("04-Dec-2026", null, null, null, null, null, null, DataStatus.UNAVAILABLE, "Upstox", "Unavailable"),
            niftyDerivatives = restSnapNifty,
            bankNiftyDerivatives = null,
            breadthByUniverse = emptyMap(),
            sectorMetrics = emptyList(),
            officialNews = emptyList(),
            nowEpochMs = openMarketMs
        )
        assertFalse(restDecision.factors.first { it.id == "OPTION_CHAIN_PCR" }.isAvailable)
        assertFalse(restDecision.factors.first { it.id == "CALL_PUT_WRITING" }.isAvailable)
        assertNull(
            MarketTerminalViewModel.computeOptionsSummaryForDerivatives(
                niftyDerivatives = restSnapNifty,
                bankNiftyDerivatives = null,
                finniftyDerivatives = null,
                indices = indices,
                stockQuotes = emptyMap(),
                nowEpochMs = openMarketMs
            )
        )
    }

    @Test
    fun `BUG02 stale non-LIVE and mismatched symbol snapshots are cleared and never treated as LIVE`() {
        // 1. REST snapshot mislabeled LIVE during open session must stay REST_SNAPSHOT and be cleared
        val mislabeledLiveRest = makeLiveDerivativesSnapshot(
            indexName = "NIFTY 50",
            fetchedAtMs = openMarketMs - 30_000L,
            status = DataStatus.LIVE,
            source = "Upstox V2 Option Chain (REST Snapshot)"
        )
        val sanitizedFresh = MarketTerminalViewModel.sanitizeDerivativesSnapshot(
            snapshot = mislabeledLiveRest,
            expectedIndexName = "NIFTY 50",
            nowEpochMs = openMarketMs
        )
        assertNotNull(sanitizedFresh)
        assertEquals(DataStatus.REST_SNAPSHOT, sanitizedFresh!!.dataStatus)
        assertNull(sanitizedFresh.pcr)
        assertTrue(sanitizedFresh.strikeRows.isEmpty())

        // 2. Existing LIVE snapshot older than 15 minutes (16m old) transitions to STALE with cleared OI/PCR/rows
        val agedExisting = makeLiveDerivativesSnapshot(
            indexName = "NIFTY 50",
            fetchedAtMs = openMarketMs - (16 * 60_000L),
            status = DataStatus.LIVE
        )
        val resolvedStale = MarketTerminalViewModel.resolveEffectiveDerivativesSnapshot(
            indexName = "NIFTY 50",
            incomingUpstox = null,
            existingSnapshot = agedExisting,
            fallbackStub = null,
            nowEpochMs = openMarketMs
        )
        assertNotNull(resolvedStale)
        assertEquals(DataStatus.STALE, resolvedStale!!.dataStatus)
        assertNull(resolvedStale.pcr)
        assertNull(resolvedStale.callWritingChange)
        assertNull(resolvedStale.putWritingChange)
        assertTrue(resolvedStale.strikeRows.isEmpty())
        assertTrue(resolvedStale.unusualOiAlerts.isEmpty())

        // Downstream DecisionEngine & options summary do not treat STALE snapshot as available
        val decisionWithStale = MarketDecisionEngine.computeDecisionSnapshot(
            indices = emptyMap(),
            indexDailyBars = emptyMap(),
            macroQuotes = emptyList(),
            fiiDiiFlow = FiiDiiFlowData("04-Dec-2026", null, null, null, null, null, null, DataStatus.UNAVAILABLE, "Upstox", "Unavailable"),
            niftyDerivatives = resolvedStale,
            bankNiftyDerivatives = null,
            breadthByUniverse = emptyMap(),
            sectorMetrics = emptyList(),
            officialNews = emptyList(),
            nowEpochMs = openMarketMs
        )
        val pcrFactor = decisionWithStale.factors.first { it.id == "OPTION_CHAIN_PCR" }
        assertFalse(pcrFactor.isAvailable)
        assertEquals(DataStatus.STALE, pcrFactor.dataStatus)

        val summaryFromStale = MarketTerminalViewModel.computeOptionsSummaryForDerivatives(
            niftyDerivatives = resolvedStale,
            bankNiftyDerivatives = null,
            finniftyDerivatives = null,
            indices = emptyMap(),
            stockQuotes = emptyMap(),
            nowEpochMs = openMarketMs
        )
        assertNull(summaryFromStale)

        // 3. Mismatched symbol snapshot cannot leak into NIFTY 50
        val bankSnapshot = makeLiveDerivativesSnapshot("BANK NIFTY", fetchedAtMs = openMarketMs - 10_000L)
        assertNull(
            MarketTerminalViewModel.sanitizeDerivativesSnapshot(
                snapshot = bankSnapshot,
                expectedIndexName = "NIFTY 50",
                nowEpochMs = openMarketMs
            )
        )

        // 4. Closed market marks closing REST snapshot as EOD and clears intraday OI/PCR
        val eodSnap = MarketTerminalViewModel.sanitizeDerivativesSnapshot(
            snapshot = makeLiveDerivativesSnapshot(
                "NIFTY 50",
                fetchedAtMs = closedMarketMs - 30_000L,
                status = DataStatus.REST_SNAPSHOT,
                source = "Upstox V2 Option Chain (REST Snapshot)"
            ),
            expectedIndexName = "NIFTY 50",
            nowEpochMs = closedMarketMs
        )
        assertEquals(DataStatus.EOD, eodSnap?.dataStatus)
        assertNull(eodSnap?.pcr)
        assertTrue(eodSnap?.strikeRows?.isEmpty() == true)

        // 5. Completely unavailable feed retains honest UNAVAILABLE status
        val unavailableStub = DerivativesChainSnapshot(
            indexName = "NIFTY 50",
            futuresOi = null,
            futuresOiChangePct = null,
            pcr = null,
            maxPainStrike = null,
            highestCallOiStrike = null,
            highestPutOiStrike = null,
            callWritingChange = null,
            putWritingChange = null,
            dataStatus = DataStatus.UNAVAILABLE,
            source = "Upstox V2 Option Chain",
            lastUpdatedEpochMs = openMarketMs,
            statusNote = "Token unconfigured"
        )
        val resolvedUnavail = MarketTerminalViewModel.resolveEffectiveDerivativesSnapshot(
            indexName = "NIFTY 50",
            incomingUpstox = null,
            existingSnapshot = null,
            fallbackStub = unavailableStub,
            nowEpochMs = openMarketMs
        )
        assertEquals(DataStatus.UNAVAILABLE, resolvedUnavail?.dataStatus)
        assertNull(resolvedUnavail?.pcr)
    }
}
