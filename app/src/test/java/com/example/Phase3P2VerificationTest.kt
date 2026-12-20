package com.example

import com.example.data.remote.upstox.UpstoxOptionApiStatus
import com.example.data.remote.upstox.UpstoxOptionChainResult
import com.example.data.remote.upstox.UpstoxOptionLegData
import com.example.data.remote.upstox.UpstoxOptionStrikeEntry
import com.example.domain.engine.BacktestValidationEngine
import com.example.domain.engine.MarketDecisionEngine
import com.example.domain.engine.NiftyBankNiftyOptionsEngine
import com.example.domain.engine.NiftyOptionSignalEngine
import com.example.domain.engine.OhlcvBar
import com.example.domain.engine.TechnicalIndicatorEngine
import com.example.domain.model.DataStatus
import com.example.domain.model.IndexQuote
import com.example.domain.model.NiftySignalAction
import com.example.util.BreakingNewsNotifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class Phase3P2VerificationTest {

    @Test
    fun ma21FlatRsiReturns50AndBreakoutRequiresGenuineBreak() {
        val flatCloses = List(20) { 24000.0 }
        val flatRsi = TechnicalIndicatorEngine.calculateRsi(flatCloses, 14)
        assertEquals(50.0, flatRsi!!, 1e-6)

        val risingCloses = (0 until 20).map { 24000.0 + it * 10.0 }
        val risingRsi = TechnicalIndicatorEngine.calculateRsi(risingCloses, 14)
        assertEquals(100.0, risingRsi!!, 1e-6)

        // Zero-volume VWAP series must emit NaN rather than fabricating typical price
        val zeroVolBars = (0 until 5).map { i ->
            OhlcvBar(timestampSec = 1700000000L + i * 300L, open = 100.0, high = 101.0, low = 99.0, close = 100.0, volume = 0L)
        }
        val vwapSeries = TechnicalIndicatorEngine.calculateVwapSeries(zeroVolBars)
        assertTrue(vwapSeries.all { it.isNaN() })

        // Close slightly BELOW rangeHigh (99.97% of 100.0 = 99.97) must NOT trigger breakout
        val nearHighBars = (0 until 15).map { i ->
            OhlcvBar(timestampSec = 1700000000L + i * 300L, open = 98.0, high = 100.0, low = 96.0, close = 98.5, volume = 1000L)
        } + OhlcvBar(
            timestampSec = 1700000000L + 15 * 300L,
            open = 99.5,
            high = 99.99,
            low = 99.4,
            close = 99.97,
            volume = 1000L
        )
        val pa = TechnicalIndicatorEngine.analyzePriceActionPatterns(nearHighBars, currentPrice = 99.97)
        assertFalse("Close below rangeHigh must not be flagged as breakout", pa.isBreakout)
        assertFalse("Close well above rangeLow must not be flagged as breakdown", pa.isBreakdown)
    }

    @Test
    fun ma20SensexOptionCandidateRetainsSensexLabel() {
        val strikeEntry = UpstoxOptionStrikeEntry(
            strikePrice = 80000.0,
            expiry = "2026-12-24",
            underlyingKey = "BSE_INDEX|SENSEX",
            underlyingSpotPrice = 80000.0,
            pcr = 1.0,
            callOption = UpstoxOptionLegData(
                instrumentKey = "BSE_FO|12345",
                ltp = 250.0,
                closePrice = 240.0,
                priceChange = 10.0,
                volume = 12000L,
                oi = 50000L,
                prevOi = 45000L,
                changeInOi = 5000L,
                bidPrice = 249.0,
                bidQty = 50L,
                askPrice = 251.0,
                askQty = 50L,
                delta = 0.52,
                gamma = 0.001,
                theta = -12.0,
                vega = 18.0,
                iv = 14.5,
                pop = null
            ),
            putOption = null
        )
        val chainResult = UpstoxOptionChainResult(
            instrumentKey = "BSE_INDEX|SENSEX",
            expiryDate = "2026-12-24",
            availableExpiries = listOf("2026-12-24"),
            lotSize = 20,
            apiStatus = UpstoxOptionApiStatus.SUCCESS,
            strikes = listOf(strikeEntry),
            underlyingSpotPrice = 80000.0,
            apiReportedPcr = 1.0,
            fetchedAtMs = 1700000000000L
        )
        val analysis = NiftyBankNiftyOptionsEngine.evaluateOptionsIntelligence(
            indexName = "SENSEX",
            instrumentKey = "BSE_INDEX|SENSEX",
            chainResult = chainResult,
            spotPriceOverride = 80000.0,
            spotDataStatus = DataStatus.LIVE,
            nowEpochMs = 1700000000000L
        )
        assertTrue(analysis.ceCandidates.isNotEmpty())
        assertTrue(
            "Expected SENSEX label, got ${analysis.ceCandidates.first().tradingLabel}",
            analysis.ceCandidates.first().tradingLabel.startsWith("SENSEX ")
        )
    }

    @Test
    fun ma23BacktestInsufficientBarMessageAndAccuracyAlignment() {
        val shortBars = (0 until 20).map { i ->
            OhlcvBar(timestampSec = 1700000000L + i * 86400L, open = 100.0, high = 101.0, low = 99.0, close = 100.0, volume = 1000L)
        }
        val shortResult = BacktestValidationEngine.runOutOfSampleBacktest("NIFTY 50", shortBars)
        assertFalse(shortResult.hasSufficientValidationData)
        assertTrue("Expected minimum 66 bars message", shortResult.methodologyNote.contains("66"))

        // Accelerating uptrend ensures EMA9 > EMA21, RSI > 54, and MACD histogram > 0 strictly out-of-sample
        val trendBars = (0 until 90).map { i ->
            val base = 20000.0 + i * 120.0 + i * i * 3.0
            OhlcvBar(timestampSec = 1700000000L + i * 86400L, open = base - 20.0, high = base + 30.0, low = base - 30.0, close = base, volume = 100000L)
        }
        val result = BacktestValidationEngine.runOutOfSampleBacktest("NIFTY 50", trendBars)
        assertTrue(result.hasSufficientValidationData)
        val bullAcc = result.bullishAccuracyPct ?: 0.0
        assertEquals(100.0, bullAcc, 1e-6)
    }

    @Test
    fun ma07BreakingNewsNotifierGeneratesDistinctDefaultIds() {
        val id1 = BreakingNewsNotifier.nextNotificationId()
        val id2 = BreakingNewsNotifier.nextNotificationId()
        assertNotEquals(id1, id2)
    }

    @Test
    fun ma19SignalLabelsOmitVwapWhenVolumeUnavailable() {
        val cal = Calendar.getInstance(TimeZone.getTimeZone("Asia/Kolkata")).apply {
            set(2023, Calendar.NOVEMBER, 15, 10, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val nowMs = cal.timeInMillis
        val nowSec = nowMs / 1000L
        val bars15m = (0 until 40).map { i ->
            val c = 24000.0 + i * 10.0
            OhlcvBar(timestampSec = nowSec - (40 - i) * 900L, open = c - 3.0, high = c + 4.0, low = c - 4.0, close = c, volume = 0L)
        }
        val bars3m = (0 until 40).map { i ->
            val c = 24250.0 + i * 4.0
            OhlcvBar(timestampSec = nowSec - (40 - i) * 180L, open = c - 1.5, high = c + 2.0, low = c - 2.0, close = c, volume = 0L)
        }
        val result = NiftyOptionSignalEngine.evaluateNiftySignal(
            cmp = 24410.0,
            bars15m = bars15m,
            bars3m = bars3m,
            dataStatus = DataStatus.LIVE,
            lastUpdatedEpochMs = nowMs,
            dataSource = "Upstox V3 Market Feed",
            nowEpochMs = nowMs,
            isVolumeAvailable = false
        )
        assertTrue(
            "When volume is unavailable, confirmation should label Avg Typical Price instead of claiming VWAP",
            result.confirmations.any { it.contains("Avg Typical Price") }
        )
        assertTrue(
            "When fewer than 50 15m bars exist, confirmation should mark EMA 50/200 pending",
            result.confirmations.any { it.contains("pending") }
        )
        // Without option candidate, MA-15 still safely blocks BUY -> WAIT
        assertEquals(NiftySignalAction.WAIT, result.action)
    }

    @Test
    fun ma22DecisionFactors14And15AreHonestWithoutVolume() {
        val cal = Calendar.getInstance(TimeZone.getTimeZone("Asia/Kolkata")).apply {
            set(2023, Calendar.NOVEMBER, 15, 10, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val nowMs = cal.timeInMillis
        val nowSec = nowMs / 1000L
        val bars = (0 until 45).map { i ->
            val c = 24000.0 + i * 25.0
            OhlcvBar(timestampSec = nowSec - (45 - i) * 86400L, open = c - 10.0, high = c + 15.0, low = c - 15.0, close = c, volume = 0L)
        }
        val niftyQuote = IndexQuote(
            symbol = "^NSEI",
            nameEn = "NIFTY 50",
            nameHi = "निफ्टी 50",
            price = 25150.0,
            change = 150.0,
            changePercent = 0.6,
            previousClose = 25000.0,
            dayHigh = 25200.0,
            dayLow = 25000.0,
            dataStatus = DataStatus.LIVE,
            source = "Upstox V3 Market Feed",
            lastUpdatedEpochMs = nowMs
        )
        val snap = MarketDecisionEngine.computeDecisionSnapshot(
            indices = mapOf("^NSEI" to niftyQuote),
            indexDailyBars = mapOf("^NSEI" to bars),
            macroQuotes = emptyList(),
            fiiDiiFlow = null,
            niftyDerivatives = null,
            bankNiftyDerivatives = null,
            breadthByUniverse = emptyMap(),
            sectorMetrics = emptyList(),
            officialNews = emptyList(),
            nowEpochMs = nowMs
        )
        val f14 = snap.factors.first { it.number == 14 }
        val f15 = snap.factors.first { it.number == 15 }
        assertTrue(f14.isAvailable)
        assertTrue("Factor 14 must note missing index VWAP volume", f14.detailNote.contains("VWAP omitted"))
        assertTrue(f15.isAvailable)
        assertTrue("Factor 15 must show ATR14 from real candles", f15.previousValue.contains("ATR14"))
    }
}
