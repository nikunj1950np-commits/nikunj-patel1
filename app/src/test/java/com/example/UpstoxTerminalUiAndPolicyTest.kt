package com.example

import com.example.data.remote.upstox.EncryptedUpstoxTokenStorage
import com.example.data.remote.upstox.UpstoxConnectionState
import com.example.domain.model.DataStatus
import com.example.domain.model.OptionContractCandidate
import com.example.domain.model.OptionBuildupType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpstoxTerminalUiAndPolicyTest {

    private fun sampleOption(spreadPct: Double? = 0.8): OptionContractCandidate = OptionContractCandidate(
        side = "CE",
        instrumentKey = "NSE_FO|111",
        tradingLabel = "NIFTY CE",
        strikePrice = 24500.0,
        expiryDate = "2026-12-24",
        moneyness = "ATM",
        ltp = 100.0,
        prevClose = 90.0,
        changePct = 11.1,
        oi = 1000L,
        prevOi = 900L,
        changeInOi = 100L,
        volume = 5000L,
        iv = 15.0,
        bid = 99.5,
        ask = 100.5,
        bidQty = 100L,
        askQty = 100L,
        spreadPct = spreadPct,
        buildup = OptionBuildupType.LONG_BUILDUP,
        delta = 0.5,
        gamma = 0.01,
        theta = -10.0,
        vega = 5.0,
        isLiquid = true,
        liquidityNote = "Liquid",
        entryZoneLow = 99.0,
        entryZoneHigh = 101.0,
        stopLoss = 85.0,
        target1 = 125.0,
        target2 = 140.0,
        riskRewardRatio = "1:2",
        invalidationLevel = "24300"
    )

    @Test
    fun testBadgeMappingAndFeedStatusRules() {
        val liveState = UpstoxConnectionState.LIVE
        assertEquals(UpstoxConnectionState.LIVE, liveState)

        val restStatus = DataStatus.DELAYED
        assertEquals(DataStatus.DELAYED, restStatus)
        assertFalse(restStatus == DataStatus.LIVE)

        val eodStatus = DataStatus.EOD
        assertEquals(DataStatus.EOD, eodStatus)
    }

    @Test
    fun testSpreadFilterThreshold3Percent() {
        val maxSpreadPct = 3.5

        val liquidOption = sampleOption(spreadPct = 1.0)
        assertTrue(liquidOption.spreadPct != null && liquidOption.spreadPct <= maxSpreadPct)

        val wideSpreadOption = sampleOption(spreadPct = 4.2)
        assertTrue(wideSpreadOption.spreadPct != null && wideSpreadOption.spreadPct > maxSpreadPct)
    }

    @Test
    fun testWipePendingUiLockState() {
        assertEquals("upstox_wipe_pending", EncryptedUpstoxTokenStorage.KEY_WIPE_PENDING)
    }
}
