package com.example

import com.example.data.remote.upstox.UpstoxOptionApiStatus
import com.example.data.remote.upstox.UpstoxOptionChainResult
import com.example.data.remote.upstox.UpstoxOptionLegData
import com.example.data.remote.upstox.UpstoxOptionStrikeEntry
import com.example.data.remote.upstox.toDerivativesChainSnapshot
import com.example.domain.config.ClockSkew
import com.example.domain.engine.AdvancedOptionsIntelligenceEngine
import com.example.domain.engine.AdvancedTradingEngine
import com.example.domain.engine.IntradaySuiteEngine
import com.example.domain.engine.MarketDecisionEngine
import com.example.domain.engine.NiftyOptionSignalEngine
import com.example.domain.engine.OhlcvBar
import com.example.domain.engine.OptionActionRecommendation
import com.example.domain.model.BreakoutScannerItem
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.DataStatus
import com.example.domain.model.DerivativesChainSnapshot
import com.example.domain.model.FiiDiiFlowData
import com.example.domain.model.IndexQuote
import com.example.domain.model.IntradayTipAction
import com.example.domain.model.LiveMonitoredTrade
import com.example.domain.model.LiveTradeStatus
import com.example.domain.model.MacroQuote
import com.example.domain.model.OptionBuildupType
import com.example.domain.model.OptionChainStrikeRow
import com.example.domain.model.SectorRotationIntelligence
import com.example.domain.model.SmartAlertItem
import com.example.domain.model.SmartAlertRuleType
import com.example.domain.model.StockTechnicals
import com.example.domain.model.UnusualOiAlert
import com.example.ui.screens.resolveDashboardOptionsTileDisplay
import com.example.ui.viewmodel.MarketTerminalViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

class Bug09DerivativesSafetyTest {

    // Friday 2026-12-04 11:30:00 IST (NSE Open)
    private val openMarketMs: Long = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("Asia/Kolkata")
    }.parse("2026-12-04 11:30:00")!!.time

    // Tuesday 2026-12-08 11:30:00 IST (NSE Open, nearer to 2026-12-10 expiry)
    private val nearerExpiryNowMs: Long = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("Asia/Kolkata")
    }.parse("2026-12-08 11:30:00")!!.time

    private fun makeStrikeRow(
        strike: Double = 24500.0,
        ceOi: Long? = 3_000_000L,
        peOi: Long? = 4_500_000L
    ) = OptionChainStrikeRow(
        strikePrice = strike,
        ceLtp = 145.0,
        ceChange = 12.0,
        ceOi = ceOi,
        ceChangeInOi = -150_000L,
        ceVolume = 120_000L,
        ceIv = 13.5,
        ceBuildup = OptionBuildupType.SHORT_COVERING,
        peLtp = 120.0,
        peChange = -14.0,
        peOi = peOi,
        peChangeInOi = 420_000L,
        peVolume = 180_000L,
        peIv = 14.0,
        peBuildup = OptionBuildupType.SHORT_BUILDUP,
        isAtm = strike == 24500.0
    )

    private fun makeDerivativesSnapshot(
        indexName: String = "NIFTY 50",
        status: DataStatus = DataStatus.LIVE,
        timestampMs: Long = openMarketMs - 30_000L,
        pcr: Double? = 1.38,
        futuresOiChangePct: Double? = 4.5,
        callWritingChange: Long? = -120_000L,
        putWritingChange: Long? = 540_000L,
        source: String = "Upstox V3 Live Derivatives"
    ) = DerivativesChainSnapshot(
        indexName = indexName,
        futuresOi = if (futuresOiChangePct != null) 14_500_000L else null,
        futuresOiChangePct = futuresOiChangePct,
        pcr = pcr,
        maxPainStrike = 24500.0,
        highestCallOiStrike = 24700.0,
        highestPutOiStrike = 24400.0,
        callWritingChange = callWritingChange,
        putWritingChange = putWritingChange,
        dataStatus = status,
        source = source,
        lastUpdatedEpochMs = timestampMs,
        statusNote = "Exp 2026-12-10",
        expiryDate = "2026-12-10",
        underlyingPrice = 24520.0,
        strikeRows = listOf(
            makeStrikeRow(24400.0, ceOi = 2_000_000L, peOi = 4_000_000L),
            makeStrikeRow(24500.0, ceOi = 3_000_000L, peOi = 4_500_000L),
            makeStrikeRow(24600.0, ceOi = 3_500_000L, peOi = 3_200_000L)
        ),
        unusualOiAlerts = listOf(
            UnusualOiAlert(
                indexName = indexName,
                strikePrice = 24500.0,
                side = "PE",
                changeInOi = 420_000L,
                totalOi = 4_500_000L,
                buildup = OptionBuildupType.SHORT_BUILDUP,
                explanation = "Heavy ATM Put writing",
                volume = 180_000L,
                alertType = "OI_SPIKE"
            )
        )
    )

    private fun makeBullDailyBars(startPrice: Double = 23800.0, count: Int = 60): List<OhlcvBar> {
        return (0 until count).map { i ->
            val close = startPrice + i * 12.0
            val tsSec = (openMarketMs / 1000L) - ((count - i) * 86_400L)
            OhlcvBar(
                timestampSec = tsSec,
                open = close - 6.0,
                high = close + 10.0,
                low = close - 8.0,
                close = close,
                volume = 500_000L
            )
        }
    }

    private fun makeBullIntradayBars(count: Int = 45, intervalSec: Long = 300L, startPrice: Double = 24250.0): List<OhlcvBar> {
        val istTz = TimeZone.getTimeZone("Asia/Kolkata")
        val priorFmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply { timeZone = istTz }
        val priorCloseSec = priorFmt.parse("2026-12-03 15:25:00")!!.time / 1000L
        val sessionOpenSec = priorFmt.parse("2026-12-04 09:15:00")!!.time / 1000L

        val sessionBarCount = 27.coerceAtMost(count)
        val priorBarCount = (count - sessionBarCount).coerceAtLeast(0)
        var price = startPrice
        val bars = mutableListOf<OhlcvBar>()

        for (i in 0 until priorBarCount) {
            val pctMove = if (i % 5 == 3) -0.0014 else 0.0014
            val open = price
            val close = open * (1.0 + pctMove)
            val high = maxOf(open, close) + 6.0
            val low = minOf(open, close) - 6.0
            price = close
            bars += OhlcvBar(
                timestampSec = priorCloseSec - (priorBarCount - 1 - i) * intervalSec,
                open = open,
                high = high,
                low = low,
                close = close,
                volume = 200_000L
            )
        }

        val sessionMoves = listOf(
            0.0015, 0.0015, 0.0015, -0.0012, -0.0010, // SH1, SL1
            0.0016, 0.0016, 0.0014, -0.0012, -0.0010, // SH2, SL2
            0.0015, 0.0015, -0.0011, // SH3, SL3
            0.0014, 0.0014, 0.0014, -0.0010, // SH4, SL4
            0.0014, 0.0014, 0.0015, 0.0015, 0.0016, 0.0016, 0.0017, 0.0018, 0.0019, 0.0020
        )
        for (i in 0 until sessionBarCount) {
            val pctMove = sessionMoves[i % sessionMoves.size]
            val open = price
            val close = open * (1.0 + pctMove)
            val high = maxOf(open, close) + if (i == 2 || i == 7 || i == 11 || i == 15) 14.0 else 5.0
            val low = minOf(open, close) - if (i == 4 || i == 9 || i == 12 || i == 16) 14.0 else 5.0
            price = close
            bars += OhlcvBar(
                timestampSec = sessionOpenSec + i * intervalSec,
                open = open,
                high = high,
                low = low,
                close = close,
                volume = if (i >= sessionBarCount - 5) 450_000L else 250_000L
            )
        }
        return bars
    }

    private val bullTechnicals = StockTechnicals(
        vwap = 24450.0,
        ema9 = 24510.0,
        ema21 = 24480.0,
        rsi14 = 66.0,
        macdLine = 22.0,
        macdSignal = 12.0,
        macdHistogram = 10.0,
        relativeVolume = 1.5
    )

    // =========================================================================
    // 1. PCR & MAX PAIN CALCULATION TESTS
    // =========================================================================

    @Test
    fun `calculatePcr returns null when PE OI is missing and never produces zero`() {
        val rows = listOf(
            makeStrikeRow(24500.0, ceOi = 100_000L, peOi = null),
            makeStrikeRow(24600.0, ceOi = 150_000L, peOi = null)
        )
        assertNull(AdvancedOptionsIntelligenceEngine.calculatePcr(rows))
        assertNull(AdvancedOptionsIntelligenceEngine.calculateMaxPain(rows))
    }

    @Test
    fun `calculatePcr returns null when PE OI is zero`() {
        val rows = listOf(
            makeStrikeRow(24500.0, ceOi = 100_000L, peOi = 0L),
            makeStrikeRow(24600.0, ceOi = 150_000L, peOi = 0L)
        )
        assertNull(AdvancedOptionsIntelligenceEngine.calculatePcr(rows))
        assertNull(AdvancedOptionsIntelligenceEngine.calculateMaxPain(rows))
    }

    @Test
    fun `calculatePcr and calculateMaxPain reject negative individual CE or PE OI even when total sum is positive`() {
        val negativeCeRow = listOf(
            makeStrikeRow(24500.0, ceOi = 500_000L, peOi = 700_000L),
            makeStrikeRow(24600.0, ceOi = -10L, peOi = 200_000L)
        )
        assertNull(AdvancedOptionsIntelligenceEngine.calculatePcr(negativeCeRow))
        assertNull(AdvancedOptionsIntelligenceEngine.calculateMaxPain(negativeCeRow))

        val negativePeRow = listOf(
            makeStrikeRow(24500.0, ceOi = 500_000L, peOi = 700_000L),
            makeStrikeRow(24600.0, ceOi = 200_000L, peOi = -1L)
        )
        assertNull(AdvancedOptionsIntelligenceEngine.calculatePcr(negativePeRow))
        assertNull(AdvancedOptionsIntelligenceEngine.calculateMaxPain(negativePeRow))
    }

    @Test
    fun `calculatePcr and calculateMaxPain preserve exact math for valid positive CE and PE OI`() {
        val rows = listOf(
            makeStrikeRow(24000.0, ceOi = 10_000L, peOi = 25_000L),
            makeStrikeRow(24100.0, ceOi = 15_000L, peOi = 30_000L)
        )
        val pcr = AdvancedOptionsIntelligenceEngine.calculatePcr(rows)
        assertNotNull(pcr)
        assertEquals(2.2, pcr!!, 1e-6)

        val maxPain = AdvancedOptionsIntelligenceEngine.calculateMaxPain(rows)
        assertNotNull(maxPain)
        assertTrue(maxPain == 24000.0 || maxPain == 24100.0)
    }

    // =========================================================================
    // 2. ANALYZE OPTIONS INTELLIGENCE: FAIL CLOSED & DETERMINISTIC EXPIRY
    // =========================================================================

    @Test
    fun `analyzeOptionsIntelligence fails closed when status or timestamp is omitted or non-LIVE`() {
        val rows = listOf(makeStrikeRow(24500.0, ceOi = 10_000L, peOi = 40_000L))

        // Omitted status & timestamp defaults to UNAVAILABLE + 0L
        val omittedSummary = AdvancedOptionsIntelligenceEngine.analyzeOptionsIntelligence(
            symbol = "NIFTY",
            spotPrice = 24520.0,
            rows = rows,
            technicals = bullTechnicals,
            expiryDateStr = "2026-12-10",
            nowEpochMs = openMarketMs
        )
        assertNull(omittedSummary.pcr)
        assertNull(omittedSummary.maxPainStrike)
        assertEquals("UNAVAILABLE", omittedSummary.supportZone)
        assertEquals("UNAVAILABLE", omittedSummary.resistanceZone)
        assertEquals(OptionActionRecommendation.WAIT, omittedSummary.recommendation)
        assertEquals(0, omittedSummary.confidenceScore)

        val invalidCases = listOf(
            DataStatus.REST_SNAPSHOT to (openMarketMs - 10_000L),
            DataStatus.DELAYED to (openMarketMs - 10_000L),
            DataStatus.EOD to (openMarketMs - 10_000L),
            DataStatus.STALE to (openMarketMs - 10_000L),
            DataStatus.UNAVAILABLE to (openMarketMs - 10_000L),
            DataStatus.HISTORICAL to (openMarketMs - 10_000L),
            DataStatus.DEMO to (openMarketMs - 10_000L),
            DataStatus.LIVE to 0L,
            DataStatus.LIVE to -500L,
            DataStatus.LIVE to (openMarketMs + 5_000L),
            DataStatus.LIVE to (openMarketMs - (16 * 60_000L))
        )
        for ((status, ts) in invalidCases) {
            val res = AdvancedOptionsIntelligenceEngine.analyzeOptionsIntelligence(
                symbol = "NIFTY",
                spotPrice = 24520.0,
                rows = rows,
                technicals = bullTechnicals,
                expiryDateStr = "2026-12-10",
                dataStatus = status,
                dataTimestampEpochMs = ts,
                nowEpochMs = openMarketMs
            )
            assertNull("PCR must be null for $status @ $ts", res.pcr)
            assertNull("MaxPain must be null for $status @ $ts", res.maxPainStrike)
            assertEquals("Recommendation must be WAIT for $status @ $ts", OptionActionRecommendation.WAIT, res.recommendation)
            assertEquals("Confidence must be 0 for $status @ $ts", 0, res.confidenceScore)
        }
    }

    @Test
    fun `analyzeOptionsIntelligence uses supplied nowEpochMs deterministically for expiry calculation`() {
        val rows = listOf(makeStrikeRow(24500.0, ceOi = 10_000L, peOi = 40_000L))

        val earlierSummary = AdvancedOptionsIntelligenceEngine.analyzeOptionsIntelligence(
            symbol = "NIFTY",
            spotPrice = 24520.0,
            rows = rows,
            technicals = bullTechnicals,
            expiryDateStr = "2026-12-10",
            dataStatus = DataStatus.LIVE,
            dataTimestampEpochMs = openMarketMs - 5_000L,
            nowEpochMs = openMarketMs // 2026-12-04 11:30 IST -> ~6.17 days to 15:30 IST expiry
        )
        val nearerSummary = AdvancedOptionsIntelligenceEngine.analyzeOptionsIntelligence(
            symbol = "NIFTY",
            spotPrice = 24520.0,
            rows = rows,
            technicals = bullTechnicals,
            expiryDateStr = "2026-12-10",
            dataStatus = DataStatus.LIVE,
            dataTimestampEpochMs = nearerExpiryNowMs - 5_000L,
            nowEpochMs = nearerExpiryNowMs // 2026-12-08 11:30 IST -> ~2.17 days to 15:30 IST expiry
        )

        val earlierDays = requireNotNull(earlierSummary.daysToExpiry)
        val nearerDays = requireNotNull(nearerSummary.daysToExpiry)
        assertTrue(earlierDays > 5.5 && earlierDays < 6.5)
        assertTrue(nearerDays > 1.8 && nearerDays < 2.5)
        assertTrue(earlierSummary.expiryRiskNote.startsWith("Standard Expiry"))
        assertTrue(nearerSummary.expiryRiskNote.startsWith("Near Expiry"))
    }

    // =========================================================================
    // 3. MARKET DECISION ENGINE (FACTORS 6, 7, 8, DECISION & OUTLOOK)
    // =========================================================================

    @Test
    fun `MarketDecisionEngine rejects all non-LIVE stale future and missing derivatives in factors 6 7 8 decisions and outlook`() {
        val bars = makeBullDailyBars()
        val indices = mapOf(
            "^NSEI" to IndexQuote("^NSEI", "Nifty 50", "निफ्टी 50", 24520.0, 120.0, 0.49, 24400.0, 24540.0, 24390.0, DataStatus.LIVE, "UPSTOX WS", openMarketMs - 5_000L),
            "^NSEBANK" to IndexQuote("^NSEBANK", "Bank Nifty", "बैंक निफ्टी", 52400.0, 210.0, 0.40, 52190.0, 52440.0, 52150.0, DataStatus.LIVE, "UPSTOX WS", openMarketMs - 5_000L)
        )
        val macro = listOf(
            MacroQuote("INDIAVIX", "^INDIAVIX", "India VIX", "इंडिया VIX", "", 13.5, -2.1, DataStatus.LIVE, "UPSTOX WS", openMarketMs - 5_000L)
        )
        val dailyMap = mapOf("^NSEI" to bars, "^NSEBANK" to bars)
        val liveBaseline = MarketDecisionEngine.computeDecisionSnapshot(
            indices = indices,
            indexDailyBars = dailyMap,
            macroQuotes = macro,
            fiiDiiFlow = FiiDiiFlowData("04-Dec-2026", null, null, null, null, null, null, DataStatus.UNAVAILABLE, "NSE", "Unavailable"),
            niftyDerivatives = makeDerivativesSnapshot("NIFTY 50", DataStatus.LIVE, openMarketMs - 15_000L),
            bankNiftyDerivatives = makeDerivativesSnapshot("BANK NIFTY", DataStatus.LIVE, openMarketMs - 15_000L, pcr = 1.25),
            breadthByUniverse = emptyMap(),
            sectorMetrics = emptyList(),
            officialNews = emptyList(),
            nowEpochMs = openMarketMs
        )
        assertTrue(liveBaseline.factors.first { it.id == "FUTURES_OI" }.isAvailable)
        assertTrue(liveBaseline.factors.first { it.id == "OPTION_CHAIN_PCR" }.isAvailable)
        assertTrue(liveBaseline.factors.first { it.id == "CALL_PUT_WRITING" }.isAvailable)
        assertTrue(liveBaseline.bankNiftyOutlook.contains("PCR 1.25"))

        val invalidCases = listOf(
            DataStatus.REST_SNAPSHOT to (openMarketMs - 15_000L),
            DataStatus.DELAYED to (openMarketMs - 15_000L),
            DataStatus.EOD to (openMarketMs - 15_000L),
            DataStatus.STALE to (openMarketMs - 15_000L),
            DataStatus.UNAVAILABLE to (openMarketMs - 15_000L),
            DataStatus.HISTORICAL to (openMarketMs - 15_000L),
            DataStatus.DEMO to (openMarketMs - 15_000L),
            DataStatus.LIVE to 0L,
            DataStatus.LIVE to (openMarketMs + 5_000L),
            DataStatus.LIVE to (openMarketMs - (16 * 60_000L))
        )

        for ((status, ts) in invalidCases) {
            val snap = MarketDecisionEngine.computeDecisionSnapshot(
                indices = indices,
                indexDailyBars = dailyMap,
                macroQuotes = macro,
                fiiDiiFlow = FiiDiiFlowData("04-Dec-2026", null, null, null, null, null, null, DataStatus.UNAVAILABLE, "NSE", "Unavailable"),
                niftyDerivatives = makeDerivativesSnapshot("NIFTY 50", status, ts),
                bankNiftyDerivatives = makeDerivativesSnapshot("BANK NIFTY", status, ts, pcr = 1.25),
                breadthByUniverse = emptyMap(),
                sectorMetrics = emptyList(),
                officialNews = emptyList(),
                nowEpochMs = openMarketMs
            )
            val f6 = snap.factors.first { it.id == "FUTURES_OI" }
            val f7 = snap.factors.first { it.id == "OPTION_CHAIN_PCR" }
            val f8 = snap.factors.first { it.id == "CALL_PUT_WRITING" }
            assertFalse("Factor #6 must be unavailable for $status @ $ts", f6.isAvailable)
            assertFalse("Factor #7 must be unavailable for $status @ $ts", f7.isAvailable)
            assertFalse("Factor #8 must be unavailable for $status @ $ts", f8.isAvailable)
            assertEquals("DERIVATIVES group excluded when invalid ($status @ $ts)", liveBaseline.availableGroupCount - 1, snap.availableGroupCount)
            assertFalse("Bank Nifty outlook must omit invalid PCR ($status @ $ts)", snap.bankNiftyOutlook.contains("PCR"))
            val niftyDecision = snap.tradingDecisions.first { it.instrument == "NIFTY 50" }
            assertFalse(
                "Trading decision supportingIndicators and optionChainNote must omit invalid PCR ($status @ $ts)",
                niftyDecision.supportingIndicators.any { it.contains("PCR") } || niftyDecision.optionChainNote.contains("1.38")
            )
        }
    }

    // =========================================================================
    // 4. INTRADAY SUITE ENGINE (CONFIRMATIONS, SMART ALERTS, COMMAND CENTER)
    // =========================================================================

    @Test
    fun `IntradaySuiteEngine rejects non-LIVE and stale derivatives in confirmations alerts and command center`() {
        val bars = makeBullDailyBars()
        val indices = mapOf(
            "^NSEI" to IndexQuote("^NSEI", "Nifty 50", "निफ्टी 50", 24520.0, 120.0, 0.49, 24400.0, 24540.0, 24390.0, DataStatus.LIVE, "UPSTOX WS", openMarketMs - 5_000L)
        )
        val liveConf = IntradaySuiteEngine.computeTradeConfirmations(
            indices = indices,
            indexDailyBars = mapOf("^NSEI" to bars),
            macroQuotes = emptyList(),
            niftyDerivatives = makeDerivativesSnapshot("NIFTY 50", DataStatus.LIVE, openMarketMs - 15_000L, pcr = 1.38),
            bankNiftyDerivatives = null,
            breadthByUniverse = emptyMap(),
            nowEpochMs = openMarketMs
        ).first { it.instrument == "NIFTY 50" }
        assertTrue(liveConf.checks.first { it.id == "OI" }.passed)

        val badCases = listOf(
            DataStatus.REST_SNAPSHOT to (openMarketMs - 15_000L),
            DataStatus.DELAYED to (openMarketMs - 15_000L),
            DataStatus.EOD to (openMarketMs - 15_000L),
            DataStatus.STALE to (openMarketMs - 15_000L),
            DataStatus.UNAVAILABLE to (openMarketMs - 15_000L),
            DataStatus.LIVE to 0L,
            DataStatus.LIVE to (openMarketMs + 5_000L),
            DataStatus.LIVE to (openMarketMs - (16 * 60_000L))
        )

        for ((status, ts) in badCases) {
            val badDeriv = makeDerivativesSnapshot("NIFTY 50", status, ts, pcr = 1.38)
            val conf = IntradaySuiteEngine.computeTradeConfirmations(
                indices = indices,
                indexDailyBars = mapOf("^NSEI" to bars),
                macroQuotes = emptyList(),
                niftyDerivatives = badDeriv,
                bankNiftyDerivatives = null,
                breadthByUniverse = emptyMap(),
                nowEpochMs = openMarketMs
            ).first { it.instrument == "NIFTY 50" }

            val oiCheck = conf.checks.first { it.id == "OI" }
            assertFalse("OI check must not pass for $status @ $ts", oiCheck.passed)
            assertEquals("Passed check count must drop without valid derivatives ($status @ $ts)", liveConf.passedCount - 1, conf.passedCount)

            val alerts = IntradaySuiteEngine.evaluateSmartAlerts(
                alerts = listOf(
                    SmartAlertItem(1L, "NIFTY", "NIFTY 50", SmartAlertRuleType.UNUSUAL_OI, null, true, 0L, "", openMarketMs - 60_000L)
                ),
                indices = indices,
                stocks = emptyMap(),
                niftyDerivatives = badDeriv,
                bankNiftyDerivatives = null,
                nowEpochMs = openMarketMs
            )
            assertTrue("UNUSUAL_OI smart alert must not fire on $status @ $ts", alerts.isEmpty())

            val cmd = IntradaySuiteEngine.buildCommandCenterSnapshot(
                indices = indices,
                macroQuotes = emptyList(),
                fiiDiiFlow = null,
                niftyDerivatives = badDeriv,
                breadth = null,
                decision = null,
                sectorRotationIntel = SectorRotationIntelligence(null, emptyList(), emptyList(), emptyList(), "", ""),
                breakoutItems = emptyList<BreakoutScannerItem>(),
                tradeConfirmations = listOf(conf),
                economicEvents = emptyList(),
                nowEpochMs = openMarketMs
            )
            assertEquals("Options OI/PCR: DATA NOT AVAILABLE", cmd.optionsPcrOiText)
        }
    }

    // =========================================================================
    // 5. ADVANCED TRADING ENGINE (TIPS & ACTIVE TRADE MONITORING)
    // =========================================================================

    @Test
    fun `AdvancedTradingEngine evaluateIndexTip gates OI PCR strike and premium on strict LIVE derivatives even with LIVE spot`() {
        val intradayBars = makeBullIntradayBars(count = 45, intervalSec = 300L, startPrice = 24250.0)
        val dailyBars = makeBullDailyBars(startPrice = 23800.0, count = 60)
        val livePrice = intradayBars.last().close * 1.005
        val indices = mapOf(
            "^NSEI" to IndexQuote(
                "^NSEI", "Nifty 50", "निफ्टी 50",
                livePrice, 150.0, 0.62,
                intradayBars.first().open, livePrice * 1.002, intradayBars.minOf { it.low },
                DataStatus.LIVE, "UPSTOX WS", openMarketMs - 5_000L
            )
        )

        val liveTips = AdvancedTradingEngine.generateIntradayTips(
            indices = indices,
            indexDailyBars = mapOf("^NSEI" to dailyBars),
            stockQuotes = emptyMap(),
            breadthByUniverse = emptyMap(),
            niftyDerivatives = makeDerivativesSnapshot("NIFTY 50", DataStatus.LIVE, openMarketMs - 15_000L, pcr = 1.40),
            bankNiftyDerivatives = null,
            nowEpochMs = openMarketMs,
            timeframe = ChartTimeframe.M5,
            intradayBarsBySymbol = mapOf("^NSEI" to intradayBars)
        )
        val liveNiftyTip = liveTips.first { it.symbol == "^NSEI" }
        assertTrue(liveNiftyTip.action == IntradayTipAction.BULLISH_INDEX_BIAS || liveNiftyTip.action == IntradayTipAction.BEARISH_INDEX_BIAS)
        assertTrue(liveNiftyTip.oiPcrSummary.contains("PCR 1.40"))
        assertNull(liveNiftyTip.recommendedStrike)
        assertNull(liveNiftyTip.optionType)
        assertNull(liveNiftyTip.optionPremium)

        val badCases = listOf(
            DataStatus.REST_SNAPSHOT to (openMarketMs - 15_000L),
            DataStatus.DELAYED to (openMarketMs - 15_000L),
            DataStatus.EOD to (openMarketMs - 15_000L),
            DataStatus.STALE to (openMarketMs - 15_000L),
            DataStatus.UNAVAILABLE to (openMarketMs - 15_000L),
            DataStatus.LIVE to 0L,
            DataStatus.LIVE to (openMarketMs + 5_000L),
            DataStatus.LIVE to (openMarketMs - (16 * 60_000L))
        )
        for ((status, ts) in badCases) {
            val badTips = AdvancedTradingEngine.generateIntradayTips(
                indices = indices,
                indexDailyBars = mapOf("^NSEI" to dailyBars),
                stockQuotes = emptyMap(),
                breadthByUniverse = emptyMap(),
                niftyDerivatives = makeDerivativesSnapshot("NIFTY 50", status, ts, pcr = 1.40),
                bankNiftyDerivatives = null,
                nowEpochMs = openMarketMs,
                timeframe = ChartTimeframe.M5,
                intradayBarsBySymbol = mapOf("^NSEI" to intradayBars)
            )
            val tip = badTips.first { it.symbol == "^NSEI" }
            assertFalse("Invalid derivatives ($status @ $ts) must not show PCR value", tip.oiPcrSummary.contains("1.40"))
            assertTrue("Invalid derivatives ($status @ $ts) must mark OI unavailable", tip.oiPcrSummary.contains("unavailable", ignoreCase = true))
            assertNull("Invalid derivatives ($status @ $ts) must clear recommendedStrike", tip.recommendedStrike)
            assertNull("Invalid derivatives ($status @ $ts) must clear optionType", tip.optionType)
            assertNull("Invalid derivatives ($status @ $ts) must clear optionPremium", tip.optionPremium)
            assertFalse(
                "Invalid derivatives ($status @ $ts) must not add PCR/writing confirmations",
                tip.confirmationIndicators.any { it.contains("PCR", ignoreCase = true) || it.contains("Put writing", ignoreCase = true) || it.contains("Call writing", ignoreCase = true) }
            )
        }
    }

    @Test
    fun `AdvancedTradingEngine evaluateActiveTrade ignores invalid derivatives for OI shift alerts even when spot is LIVE`() {
        val trade = LiveMonitoredTrade(
            id = 101L,
            symbol = "^NSEI",
            displayName = "NIFTY 50",
            action = IntradayTipAction.BUY_CE,
            entryPrice = 24500.0,
            currentPrice = 24510.0,
            initialStopLoss = 24400.0,
            trailingStopLoss = 24400.0,
            target1 = 24600.0,
            target2 = 24700.0,
            target3 = 24800.0,
            unrealizedPnlPoints = 10.0,
            unrealizedPnlPct = 0.04,
            entryStrengthScore = 70,
            currentStrengthScore = 70,
            status = LiveTradeStatus.ACTIVE,
            statusReason = "Active",
            exitPrice = null,
            lastAlertMessage = "",
            createdAtEpochMs = openMarketMs - 300_000L,
            updatedAtEpochMs = openMarketMs - 30_000L,
            closedAtEpochMs = null
        )

        // Fresh LIVE bearish PCR (0.65) triggers OI / PCR SHIFT alert and reduces strength by 12
        val liveBearishDeriv = makeDerivativesSnapshot("NIFTY 50", DataStatus.LIVE, openMarketMs - 10_000L, pcr = 0.65)
        val liveRes = AdvancedTradingEngine.evaluateActiveTrade(
            trade = trade,
            livePrice = 24510.0,
            stockQuote = null,
            derivatives = liveBearishDeriv,
            nowEpochMs = openMarketMs,
            dataStatus = DataStatus.LIVE,
            dataTimestampEpochMs = openMarketMs - 5_000L
        )
        assertEquals("OI / PCR SHIFT: NIFTY 50", liveRes.alertEvent?.title)
        assertEquals(58, liveRes.updatedTrade.currentStrengthScore) // 70 + 0 - 12

        // Invalid / non-LIVE / stale / future derivatives must NOT emit OI / PCR SHIFT alert or apply strengthDelta
        val badCases = listOf(
            DataStatus.REST_SNAPSHOT to (openMarketMs - 10_000L),
            DataStatus.DELAYED to (openMarketMs - 10_000L),
            DataStatus.EOD to (openMarketMs - 10_000L),
            DataStatus.STALE to (openMarketMs - 10_000L),
            DataStatus.UNAVAILABLE to (openMarketMs - 10_000L),
            DataStatus.LIVE to 0L,
            DataStatus.LIVE to (openMarketMs + 5_000L),
            DataStatus.LIVE to (openMarketMs - (16 * 60_000L))
        )
        for ((status, ts) in badCases) {
            val res = AdvancedTradingEngine.evaluateActiveTrade(
                trade = trade,
                livePrice = 24510.0,
                stockQuote = null,
                derivatives = makeDerivativesSnapshot("NIFTY 50", status, ts, pcr = 0.65),
                nowEpochMs = openMarketMs,
                dataStatus = DataStatus.LIVE,
                dataTimestampEpochMs = openMarketMs - 5_000L
            )
            assertNull("No OI / PCR SHIFT alert allowed for $status @ $ts", res.alertEvent)
            assertEquals("No strength penalty allowed for $status @ $ts", 70, res.updatedTrade.currentStrengthScore)
        }
    }

    // =========================================================================
    // 6. NIFTY OPTION SIGNAL ENGINE, VIEWMODEL & UPSTOX ADAPTER
    // =========================================================================

    @Test
    fun `NiftyOptionSignalEngine resolveOiPcrInputs blocks explicitPcr bypass and non-LIVE derivatives`() {
        // 1. explicitPcr without derivatives or status/timestamp fails closed
        assertEquals(
            null to false,
            NiftyOptionSignalEngine.resolveOiPcrInputs(
                explicitPcr = 1.45,
                explicitOiAligned = true,
                derivatives = null,
                isCeDirection = true,
                nowEpochMs = openMarketMs
            )
        )

        // 2. explicitPcr with REST_SNAPSHOT/DELAYED/EOD/stale timestamp fails closed
        for (badStatus in listOf(DataStatus.REST_SNAPSHOT, DataStatus.DELAYED, DataStatus.EOD, DataStatus.STALE, DataStatus.UNAVAILABLE)) {
            assertEquals(
                null to false,
                NiftyOptionSignalEngine.resolveOiPcrInputs(
                    explicitPcr = 1.45,
                    explicitOiAligned = true,
                    derivatives = null,
                    isCeDirection = true,
                    nowEpochMs = openMarketMs,
                    explicitDataStatus = badStatus,
                    explicitTimestampEpochMs = openMarketMs - 10_000L
                )
            )
        }

        // 3. Invalid derivatives snapshot cannot be rescued by explicitPcr
        assertEquals(
            null to false,
            NiftyOptionSignalEngine.resolveOiPcrInputs(
                explicitPcr = 1.45,
                explicitOiAligned = true,
                derivatives = makeDerivativesSnapshot("NIFTY 50", DataStatus.REST_SNAPSHOT, openMarketMs - 10_000L),
                isCeDirection = true,
                nowEpochMs = openMarketMs
            )
        )

        // 4. Fresh LIVE derivatives succeeds
        val valid = NiftyOptionSignalEngine.resolveOiPcrInputs(
            explicitPcr = null,
            explicitOiAligned = null,
            derivatives = makeDerivativesSnapshot("NIFTY 50", DataStatus.LIVE, openMarketMs - 30_000L, pcr = 1.38),
            isCeDirection = true,
            nowEpochMs = openMarketMs
        )
        assertEquals(1.38, valid.first ?: 0.0, 1e-6)
        assertTrue(valid.second)
    }

    @Test
    fun `MarketTerminalViewModel sanitizeDerivativesSnapshot clears all non-LIVE stale and future snapshots`() {
        val cases = listOf(
            DataStatus.DELAYED to (openMarketMs - 20_000L),
            DataStatus.EOD to (openMarketMs - 20_000L),
            DataStatus.REST_SNAPSHOT to (openMarketMs - 20_000L),
            DataStatus.STALE to (openMarketMs - 20_000L),
            DataStatus.UNAVAILABLE to (openMarketMs - 20_000L),
            DataStatus.LIVE to 0L,
            DataStatus.LIVE to (openMarketMs + 5_000L),
            DataStatus.LIVE to (openMarketMs - (16 * 60_000L))
        )

        for ((status, ts) in cases) {
            val snap = makeDerivativesSnapshot("NIFTY 50", status, ts, pcr = 1.35)
            val sanitized = MarketTerminalViewModel.sanitizeDerivativesSnapshot(snap, "NIFTY 50", openMarketMs)
            assertNotNull(sanitized)
            assertNull("PCR must be cleared for $status @ $ts", sanitized!!.pcr)
            assertNull("MaxPain must be cleared for $status @ $ts", sanitized.maxPainStrike)
            assertTrue("Strike rows must be cleared for $status @ $ts", sanitized.strikeRows.isEmpty())
            assertTrue("Alerts must be cleared for $status @ $ts", sanitized.unusualOiAlerts.isEmpty())
            if (status == DataStatus.LIVE && ts in 1L..openMarketMs) {
                assertEquals(DataStatus.STALE, sanitized.dataStatus)
            } else if (ts <= 0L || ts > openMarketMs + ClockSkew.MAX_FUTURE_SKEW_MS) {
                assertEquals(DataStatus.UNAVAILABLE, sanitized.dataStatus)
            }
        }

        // Server clock can run slightly ahead of the device (observed ~1.3s): a LIVE timestamp within
        // ClockSkew.MAX_FUTURE_SKEW_MS ahead is real feed data and must be kept, not cleared.
        val skewedLive = makeDerivativesSnapshot("NIFTY 50", DataStatus.LIVE, openMarketMs + 1_000L, pcr = 1.35)
        val skewedSanitized = MarketTerminalViewModel.sanitizeDerivativesSnapshot(skewedLive, "NIFTY 50", openMarketMs)
        assertNotNull(skewedSanitized)
        assertEquals(DataStatus.LIVE, skewedSanitized!!.dataStatus)
        assertEquals(1.35, skewedSanitized.pcr)
    }

    @Test
    fun `UpstoxOptionChainClient toDerivativesChainSnapshot rejects negative OI missing PE OI and invalid timestamps`() {
        val negLeg = UpstoxOptionLegData("K1", 100.0, 95.0, 5.0, 1000L, -5L, null, null, null, null, null, null, null, null, null, null, null, null)
        val posLeg = UpstoxOptionLegData("K2", 100.0, 95.0, 5.0, 1000L, 100_000L, null, null, null, null, null, null, null, null, null, null, null, null)
        val badOiChain = UpstoxOptionChainResult(
            instrumentKey = "NSE_INDEX|Nifty 50",
            expiryDate = "2026-12-10",
            availableExpiries = listOf("2026-12-10"),
            lotSize = 75,
            apiStatus = UpstoxOptionApiStatus.SUCCESS,
            strikes = listOf(
                UpstoxOptionStrikeEntry(24500.0, "2026-12-10", "NSE_INDEX|Nifty 50", 24510.0, null, posLeg, posLeg),
                UpstoxOptionStrikeEntry(24600.0, "2026-12-10", "NSE_INDEX|Nifty 50", 24510.0, null, negLeg, posLeg)
            ),
            underlyingSpotPrice = 24510.0,
            apiReportedPcr = null,
            fetchedAtMs = openMarketMs - 10_000L
        )
        val snapNeg = badOiChain.toDerivativesChainSnapshot("NIFTY 50", openMarketMs)
        assertNull(snapNeg.pcr)
        assertNull(snapNeg.maxPainStrike)
        assertEquals(DataStatus.REST_SNAPSHOT, snapNeg.dataStatus)

        val futureSnap = badOiChain.copy(fetchedAtMs = openMarketMs + 5_000L)
            .toDerivativesChainSnapshot("NIFTY 50", openMarketMs)
        assertEquals(DataStatus.UNAVAILABLE, futureSnap.dataStatus)

        val zeroTsSnap = badOiChain.copy(fetchedAtMs = 0L)
            .toDerivativesChainSnapshot("NIFTY 50", openMarketMs)
        assertEquals(DataStatus.UNAVAILABLE, zeroTsSnap.dataStatus)
    }

    // =========================================================================
    // 7. BUG-11A DASHBOARD PCR/STATUS SYNCHRONIZATION & ENGINE PROPAGATION
    // =========================================================================

    @Test
    fun `BUG11A Dashboard options tile never displays stale or unsanitized PCR alongside non-LIVE status`() {
        // 1. Null derivatives -> UNAVAILABLE + null PCR (no silent fallback to niftyOptionsIntelligence)
        val nullDisplay = resolveDashboardOptionsTileDisplay(niftyDerivatives = null)
        assertEquals(DataStatus.UNAVAILABLE, nullDisplay.status)
        assertNull(nullDisplay.pcr)
        assertNull(nullDisplay.maxPainStrike)

        // 2. Non-LIVE / unsanitized snapshots carrying stale PCR values must clear displayed PCR and MaxPain
        for (badStatus in listOf(
            DataStatus.UNAVAILABLE,
            DataStatus.STALE,
            DataStatus.EOD,
            DataStatus.DELAYED,
            DataStatus.REST_SNAPSHOT,
            DataStatus.HISTORICAL,
            DataStatus.DEMO
        )) {
            val unsanitized = makeDerivativesSnapshot(
                indexName = "NIFTY 50",
                status = badStatus,
                timestampMs = openMarketMs - 30_000L,
                pcr = 290.04
            )
            val display = resolveDashboardOptionsTileDisplay(unsanitized)
            assertEquals(badStatus, display.status)
            assertNull("PCR must be hidden for $badStatus even if snapshot carries old PCR", display.pcr)
            assertNull("MaxPain must be hidden for $badStatus", display.maxPainStrike)
        }

        // 3. LIVE snapshot with invalid timestamp (<= 0L) downgrades to UNAVAILABLE with null PCR
        val invalidTsLive = makeDerivativesSnapshot(
            indexName = "NIFTY 50",
            status = DataStatus.LIVE,
            timestampMs = 0L,
            pcr = 1.42
        )
        val invalidTsDisplay = resolveDashboardOptionsTileDisplay(invalidTsLive)
        assertEquals(DataStatus.UNAVAILABLE, invalidTsDisplay.status)
        assertNull(invalidTsDisplay.pcr)
        assertNull(invalidTsDisplay.maxPainStrike)

        // 4. Legitimate LIVE snapshot preserves both standard and extreme valid chain-wide PCR
        val liveNormal = makeDerivativesSnapshot(
            indexName = "NIFTY 50",
            status = DataStatus.LIVE,
            timestampMs = openMarketMs - 10_000L,
            pcr = 1.42
        )
        val normalDisplay = resolveDashboardOptionsTileDisplay(liveNormal)
        assertEquals(DataStatus.LIVE, normalDisplay.status)
        assertEquals(1.42, normalDisplay.pcr!!, 1e-6)
        assertEquals(24500.0, normalDisplay.maxPainStrike!!, 1e-6)

        val liveExtreme = makeDerivativesSnapshot(
            indexName = "NIFTY 50",
            status = DataStatus.LIVE,
            timestampMs = openMarketMs - 10_000L,
            pcr = 290.04
        )
        val extremeDisplay = resolveDashboardOptionsTileDisplay(liveExtreme)
        assertEquals(DataStatus.LIVE, extremeDisplay.status)
        assertEquals(290.04, extremeDisplay.pcr!!, 1e-6)
    }

    @Test
    fun `BUG11A chain-wide PCR overrides lowest-strike apiReportedPcr and propagates cleanly to decision and trading engines`() {
        val lowCe = UpstoxOptionLegData("CE_24000", 540.0, 500.0, 40.0, 12_000L, 10_000L, 12_000L, -2_000L, 539.0, 75L, 541.0, 75L, 0.85, 0.001, -8.0, 7.0, 14.0, 80.0)
        val lowPe = UpstoxOptionLegData("PE_24000", 12.0, 18.0, -6.0, 190_000L, 2_900_400L, 2_500_000L, 400_400L, 11.8, 150L, 12.2, 150L, -0.15, 0.001, -5.0, 6.0, 14.0, 20.0)
        val atmCe = UpstoxOptionLegData("CE_24500", 155.0, 130.0, 25.0, 250_000L, 3_000_000L, 3_300_000L, -300_000L, 154.5, 300L, 155.5, 300L, 0.54, 0.0012, -13.0, 11.0, 13.5, 52.0)
        val atmPe = UpstoxOptionLegData("PE_24500", 118.0, 140.0, -22.0, 310_000L, 4_000_000L, 3_400_000L, 600_000L, 117.6, 300L, 118.4, 300L, -0.46, 0.0012, -12.5, 10.8, 13.9, 48.0)

        val chainResult = UpstoxOptionChainResult(
            instrumentKey = "NSE_INDEX|Nifty 50",
            expiryDate = "2026-12-10",
            availableExpiries = listOf("2026-12-10"),
            lotSize = 75,
            apiStatus = UpstoxOptionApiStatus.SUCCESS,
            strikes = listOf(
                UpstoxOptionStrikeEntry(24000.0, "2026-12-10", "NSE_INDEX|Nifty 50", 24520.0, 290.04, lowCe, lowPe),
                UpstoxOptionStrikeEntry(24500.0, "2026-12-10", "NSE_INDEX|Nifty 50", 24520.0, 1.33, atmCe, atmPe)
            ),
            underlyingSpotPrice = 24520.0,
            apiReportedPcr = 290.04,
            fetchedAtMs = openMarketMs - 10_000L
        )

        val expectedChainPcr = (2_900_400.0 + 4_000_000.0) / (10_000.0 + 3_000_000.0) // 2.29249...
        val rawSnap = chainResult.toDerivativesChainSnapshot("NIFTY 50", openMarketMs)
        assertEquals(expectedChainPcr, rawSnap.pcr!!, 1e-6)

        // When promoted to LIVE (fresh broker feed), verify downstream engines receive 2.29 (not 290.04)
        val liveDeriv = rawSnap.copy(dataStatus = DataStatus.LIVE)
        val bars = makeBullDailyBars()
        val intradayBars = makeBullIntradayBars()
        val livePrice = intradayBars.last().close * 1.005
        val indices = mapOf(
            "^NSEI" to IndexQuote(
                "^NSEI", "Nifty 50", "निफ्टी 50",
                livePrice, 150.0, 0.62,
                intradayBars.first().open, livePrice * 1.002, intradayBars.minOf { it.low },
                DataStatus.LIVE, "UPSTOX WS", openMarketMs - 5_000L
            )
        )

        val decisionSnap = MarketDecisionEngine.computeDecisionSnapshot(
            indices = indices,
            indexDailyBars = mapOf("^NSEI" to bars),
            macroQuotes = listOf(MacroQuote("INDIAVIX", "^INDIAVIX", "India VIX", "इंडिया VIX", "", 13.5, -2.1, DataStatus.LIVE, "UPSTOX WS", openMarketMs - 5_000L)),
            fiiDiiFlow = FiiDiiFlowData("04-Dec-2026", null, null, null, null, null, null, DataStatus.UNAVAILABLE, "NSE", "Unavailable"),
            niftyDerivatives = liveDeriv,
            bankNiftyDerivatives = null,
            breadthByUniverse = emptyMap(),
            sectorMetrics = emptyList(),
            officialNews = emptyList(),
            nowEpochMs = openMarketMs
        )
        val pcrFactor = decisionSnap.factors.first { it.id == "OPTION_CHAIN_PCR" }
        assertTrue(pcrFactor.isAvailable)
        assertTrue(pcrFactor.currentValue.contains("2.29"))
        assertFalse(pcrFactor.currentValue.contains("290.04"))

        val tips = AdvancedTradingEngine.generateIntradayTips(
            indices = indices,
            indexDailyBars = mapOf("^NSEI" to bars),
            stockQuotes = emptyMap(),
            breadthByUniverse = emptyMap(),
            niftyDerivatives = liveDeriv,
            bankNiftyDerivatives = null,
            nowEpochMs = openMarketMs,
            timeframe = ChartTimeframe.M5,
            intradayBarsBySymbol = mapOf("^NSEI" to intradayBars)
        )
        val tip = tips.first { it.symbol == "^NSEI" }
        assertTrue(tip.oiPcrSummary.contains("2.29"))
        assertFalse(tip.oiPcrSummary.contains("290.04"))

        val resolved = NiftyOptionSignalEngine.resolveOiPcrInputs(
            explicitPcr = null,
            explicitOiAligned = null,
            derivatives = liveDeriv,
            isCeDirection = true,
            nowEpochMs = openMarketMs
        )
        assertEquals(expectedChainPcr, resolved.first!!, 1e-6)
        assertTrue(resolved.second)
    }
}
