package com.example

import com.example.data.remote.upstox.UpstoxInstrumentMapping
import com.example.domain.config.FeatureFlags
import com.example.domain.config.OptionTradingCostConfig
import com.example.domain.engine.AdvancedTradingEngine
import com.example.domain.engine.NiftyOptionSignalEngine
import com.example.domain.engine.OhlcvBar
import com.example.domain.engine.SensexOptionSignalEngine
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.DataStatus
import com.example.domain.model.IndexQuote
import com.example.domain.model.IntradayTipAction
import com.example.domain.model.NiftySignalAction
import com.example.domain.model.NiftySignalTier
import com.example.domain.model.OptionBuildupType
import com.example.domain.model.OptionContractCandidate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class OptionBuyingSafetyHardeningTest {

    private val istTz = TimeZone.getTimeZone("Asia/Kolkata")
    private val nowMs: Long = Calendar.getInstance(istTz).apply {
        set(2026, Calendar.DECEMBER, 2, 11, 30, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis
    private val nowSec = nowMs / 1000L

    private fun generateBullishBars(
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

    private fun validNiftyCeCandidate(
        ltp: Double = 120.0,
        bid: Double? = 119.5,
        ask: Double? = 120.5,
        spreadPct: Double? = null,
        expiryDate: String = "2026-12-10",
        isLiquid: Boolean = true,
        instrumentKey: String = "NSE_FO|54321",
        tradingLabel: String = "NIFTY 24400 CE ($expiryDate)",
        underlyingKey: String? = UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_50,
        lotSize: Int? = 75,
        tickSize: Double = 0.05,
        exchangeTimestampMs: Long = nowMs - 1_000L,
        dataStatus: DataStatus = DataStatus.LIVE,
        isMasterVerified: Boolean = true
    ): OptionContractCandidate = OptionContractCandidate(
        side = "CE",
        instrumentKey = instrumentKey,
        tradingLabel = tradingLabel,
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
        bid = bid,
        ask = ask,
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
        entryZoneLow = ask,
        entryZoneHigh = ask,
        stopLoss = 100.0,
        target1 = 155.0,
        target2 = 170.0,
        riskRewardRatio = "computed",
        invalidationLevel = "Spot SL",
        underlyingKey = underlyingKey,
        lotSize = lotSize,
        tickSize = tickSize,
        exchangeTimestampMs = exchangeTimestampMs,
        dataStatus = dataStatus,
        isMasterVerified = isMasterVerified
    )

    private fun evalNiftyWithCandidate(candidate: OptionContractCandidate?) =
        NiftyOptionSignalEngine.evaluateNiftySignal(
            cmp = generateBullishBars(45, 24000.0, 10.0, 180L).last().close + 5.0,
            bars15m = generateBullishBars(45, 23900.0, 12.0, 900L),
            bars3m = generateBullishBars(45, 24000.0, 10.0, 180L),
            dataStatus = DataStatus.LIVE,
            lastUpdatedEpochMs = nowMs - 1_000L,
            dataSource = "TEST",
            nowEpochMs = nowMs,
            selectedOptionCandidate = candidate
        )

    @Test
    fun featureFlags_defaultAllOutOfScopeModulesOff() {
        assertFalse(FeatureFlags.bankNiftyOptionsEnabled)
        assertFalse(FeatureFlags.stockScannerEnabled)
        assertFalse(FeatureFlags.stockDeepAnalysisEnabled)
        assertFalse(FeatureFlags.stockIntradaySignalsEnabled)
        assertFalse(FeatureFlags.intradayTipsStockActionsEnabled)
        assertFalse(FeatureFlags.iiflBackendEnabled)
    }

    @Test
    fun nullBid_failsClosedToWaitAndCannotStrongBuy() {
        val result = evalNiftyWithCandidate(validNiftyCeCandidate(bid = null, ask = 120.5))
        assertEquals(NiftySignalAction.WAIT, result.action)
        assertEquals(NiftySignalTier.WAIT, result.tier)
        assertNull(result.entryPrice)
    }

    @Test
    fun nullAsk_failsClosedToWait() {
        val result = evalNiftyWithCandidate(validNiftyCeCandidate(bid = 119.5, ask = null))
        assertEquals(NiftySignalAction.WAIT, result.action)
        assertNull(result.entryPrice)
    }

    @Test
    fun zeroBid_failsClosedToWait() {
        val result = evalNiftyWithCandidate(validNiftyCeCandidate(bid = 0.0, ask = 120.5))
        assertEquals(NiftySignalAction.WAIT, result.action)
        assertNull(result.entryPrice)
    }

    @Test
    fun spreadAboveCap_failsClosedToWait() {
        val result = evalNiftyWithCandidate(validNiftyCeCandidate(ltp = 100.0, bid = 95.0, ask = 105.0))
        assertEquals(NiftySignalAction.WAIT, result.action)
        assertTrue(result.invalidationReasons.any { it.contains("spread", ignoreCase = true) })
    }

    @Test
    fun restOnlyOptionPremium_downgradesToWaitWithPremiumNotLive() {
        val result = evalNiftyWithCandidate(validNiftyCeCandidate(dataStatus = DataStatus.REST_SNAPSHOT))
        assertEquals(NiftySignalAction.WAIT, result.action)
        assertEquals(DataStatus.REST_SNAPSHOT, result.dataStatus)
        assertTrue(result.entryStatus3m.contains("premium not live", ignoreCase = true))
    }

    @Test
    fun staleOptionTick_downgradesToWaitWithPremiumNotLive() {
        val staleTs = nowMs - OptionTradingCostConfig.OPTION_TICK_MAX_AGE_MS - 1L
        val result = evalNiftyWithCandidate(validNiftyCeCandidate(exchangeTimestampMs = staleTs))
        assertEquals(NiftySignalAction.WAIT, result.action)
        assertTrue(result.entryStatus3m.contains("premium not live", ignoreCase = true))
    }

    @Test
    fun expiredContract_failsClosedToWait() {
        val result = evalNiftyWithCandidate(validNiftyCeCandidate(expiryDate = "2026-11-26"))
        assertEquals(NiftySignalAction.WAIT, result.action)
        assertTrue(result.invalidationReasons.any { it.contains("expired", ignoreCase = true) })
    }

    @Test
    fun sensexOptionsUnavailable_returnsNoTradeAndUnavailableStatus() {
        val bars15m = generateBullishBars(45, 78000.0, 40.0, 900L)
        val bars3m = generateBullishBars(45, 79000.0, 30.0, 180L)
        val result = SensexOptionSignalEngine.evaluateSensexSignal(
            cmp = bars3m.last().close + 10.0,
            bars15m = bars15m,
            bars3m = bars3m,
            dataStatus = DataStatus.LIVE,
            lastUpdatedEpochMs = nowMs - 1_000L,
            dataSource = "TEST",
            nowEpochMs = nowMs,
            selectedOptionCandidate = null,
            optionCandidates = emptyList()
        )
        assertEquals(NiftySignalAction.NO_TRADE, result.action)
        assertEquals(DataStatus.UNAVAILABLE, result.dataStatus)
    }

    @Test
    fun niftySensexKeyMismatch_failsClosedToWait() {
        val niftyKeyOnSensex = validNiftyCeCandidate(
            instrumentKey = "NSE_FO|54321",
            tradingLabel = "NIFTY 24400 CE (2026-12-10)",
            underlyingKey = UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_50
        )
        val bars15m = generateBullishBars(45, 78000.0, 40.0, 900L)
        val bars3m = generateBullishBars(45, 79000.0, 30.0, 180L)
        val sensexResult = SensexOptionSignalEngine.evaluateSensexSignal(
            cmp = bars3m.last().close + 10.0,
            bars15m = bars15m,
            bars3m = bars3m,
            dataStatus = DataStatus.LIVE,
            lastUpdatedEpochMs = nowMs - 1_000L,
            dataSource = "TEST",
            nowEpochMs = nowMs,
            selectedOptionCandidate = niftyKeyOnSensex
        )
        assertEquals(NiftySignalAction.WAIT, sensexResult.action)
        assertTrue(sensexResult.invalidationReasons.any { it.contains("mismatch", ignoreCase = true) })

        val sensexKeyOnNifty = validNiftyCeCandidate(
            instrumentKey = "BSE_FO|88888",
            tradingLabel = "SENSEX 79000 CE (2026-12-10)",
            underlyingKey = UpstoxInstrumentMapping.UPSTOX_KEY_SENSEX
        )
        val niftyResult = evalNiftyWithCandidate(sensexKeyOnNifty)
        assertEquals(NiftySignalAction.WAIT, niftyResult.action)
        assertTrue(niftyResult.invalidationReasons.any { it.contains("mismatch", ignoreCase = true) })
    }

    @Test
    fun indexLiveButOptionNotLive_signalDataStatusIsWeakerAndActionWait() {
        val result = evalNiftyWithCandidate(validNiftyCeCandidate(dataStatus = DataStatus.DELAYED))
        assertEquals(NiftySignalAction.WAIT, result.action)
        assertEquals(DataStatus.DELAYED, result.dataStatus)
        assertFalse(result.isLiveFreshData)
    }

    @Test
    fun intradayTip_showsNoCeOrPeLabel_optionB() {
        val bars15m = generateBullishBars(45, 24000.0, 15.0, 900L)
        val lastBar = bars15m.last()
        val indexQuote = IndexQuote(
            symbol = "^NSEI",
            nameEn = "NIFTY 50",
            nameHi = "निफ्टी 50",
            price = lastBar.close + 5.0,
            previousClose = 24000.0,
            change = (lastBar.close + 5.0) - 24000.0,
            changePercent = 1.8,
            dayHigh = lastBar.high + 10.0,
            dayLow = 23990.0,
            lastUpdatedEpochMs = nowMs - 1_000L,
            dataStatus = DataStatus.LIVE,
            source = "TEST"
        )
        val tips = AdvancedTradingEngine.generateIntradayTips(
            indices = mapOf("^NSEI" to indexQuote),
            indexDailyBars = emptyMap(),
            stockQuotes = emptyMap(),
            breadthByUniverse = emptyMap(),
            niftyDerivatives = null,
            bankNiftyDerivatives = null,
            nowEpochMs = nowMs,
            timeframe = ChartTimeframe.M15,
            intradayBarsBySymbol = mapOf("^NSEI" to bars15m)
        )
        assertTrue(tips.isNotEmpty())
        val niftyTip = tips.first { it.symbol == "^NSEI" }
        assertTrue(niftyTip.action != IntradayTipAction.BUY_CE && niftyTip.action != IntradayTipAction.BUY_PE)
        assertNull(niftyTip.recommendedStrike)
        assertNull(niftyTip.optionType)
        assertNull(niftyTip.optionPremium)
        assertFalse(niftyTip.setupType.contains("BUY CE", ignoreCase = true))
        assertFalse(niftyTip.setupType.contains("BUY PE", ignoreCase = true))
    }

    @Test
    fun rrAfterCostsBelowThreshold_returnsNoTrade() {
        // Very low option premium where fixed INR 40 round-trip brokerage dominates lot value -> net R/R < 1.2
        val result = evalNiftyWithCandidate(
            validNiftyCeCandidate(ltp = 10.0, bid = 9.9, ask = 10.1, lotSize = 25)
        )
        assertEquals(NiftySignalAction.NO_TRADE, result.action)
        assertTrue(result.invalidationReasons.any { it.contains("R/R", ignoreCase = true) })
    }

    @Test
    fun entryEqualsAsk_notLtp_andAllGatesPassAllowsBuyCe() {
        val result = evalNiftyWithCandidate(
            validNiftyCeCandidate(ltp = 120.0, bid = 119.5, ask = 121.35, lotSize = 75)
        )
        assertEquals(NiftySignalAction.BUY_CE, result.action)
        assertNotNull(result.entryPrice)
        assertEquals(121.35, result.entryPrice!!, 0.001)
        assertNotNull(result.riskRewardRatio)
        assertFalse(result.riskRewardRatio == "1:1.8 (T1) / 1:2.5 (T2)")
        assertTrue(result.riskRewardRatio!!.contains("Net"))
        assertEquals(DataStatus.LIVE, result.dataStatus)
    }
}
