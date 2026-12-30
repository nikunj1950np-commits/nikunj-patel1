package com.example

import com.example.domain.engine.AdvancedTradingEngine
import com.example.domain.engine.MarketSessionEngine
import com.example.domain.model.DataStatus
import com.example.domain.model.IntradayTipAction
import com.example.domain.model.LiveMonitoredTrade
import com.example.domain.model.LiveTradeStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

class Bug08TradeEvaluationSafetyTest {

    private val nowMs: Long = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("Asia/Kolkata")
    }.parse("2026-12-04 11:30:00")!!.time

    private fun sampleActiveTrade() = LiveMonitoredTrade(
        id = 1L,
        symbol = "^NSEI",
        displayName = "NIFTY 50",
        action = IntradayTipAction.BUY_CE,
        entryPrice = 24500.0,
        currentPrice = 24500.0,
        initialStopLoss = 24400.0,
        trailingStopLoss = 24400.0,
        target1 = 24650.0,
        target2 = 24800.0,
        target3 = 24950.0,
        unrealizedPnlPoints = 0.0,
        unrealizedPnlPct = 0.0,
        entryStrengthScore = 80,
        currentStrengthScore = 80,
        status = LiveTradeStatus.ACTIVE,
        statusReason = "Active",
        exitPrice = null,
        lastAlertMessage = "",
        createdAtEpochMs = nowMs - 60_000L,
        updatedAtEpochMs = nowMs - 60_000L,
        closedAtEpochMs = null
    )

    @Test
    fun `1 LIVE fresh quote successfully evaluates target and stop loss hits`() {
        val trade = sampleActiveTrade()

        // Fresh LIVE quote at Target 1 (24650) with timestamp 30s ago
        val t1Res = AdvancedTradingEngine.evaluateActiveTrade(
            trade = trade,
            livePrice = 24660.0,
            stockQuote = null,
            derivatives = null,
            nowEpochMs = nowMs,
            dataStatus = DataStatus.LIVE,
            dataTimestampEpochMs = nowMs - 30_000L
        )
        assertEquals(LiveTradeStatus.TARGET_1_HIT, t1Res.updatedTrade.status)
        assertTrue(t1Res.updatedTrade.isActive)

        // Fresh LIVE quote hitting initial stop loss (23990)
        val slRes = AdvancedTradingEngine.evaluateActiveTrade(
            trade = trade,
            livePrice = 23990.0,
            stockQuote = null,
            derivatives = null,
            nowEpochMs = nowMs,
            dataStatus = DataStatus.LIVE,
            dataTimestampEpochMs = nowMs - 10_000L
        )
        assertEquals(LiveTradeStatus.STOP_LOSS_HIT, slRes.updatedTrade.status)
        assertFalse(slRes.updatedTrade.isActive)
    }

    @Test
    fun `2 DELAYED EOD STALE REST_SNAPSHOT and UNAVAILABLE quotes prevent trade exit`() {
        val trade = sampleActiveTrade()
        val nonLiveStatuses = listOf(
            DataStatus.DELAYED,
            DataStatus.EOD,
            DataStatus.STALE,
            DataStatus.REST_SNAPSHOT,
            DataStatus.UNAVAILABLE
        )

        for (status in nonLiveStatuses) {
            // Price is past target 3 (25000), which would normally trigger TARGET_3_HIT
            val res = AdvancedTradingEngine.evaluateActiveTrade(
                trade = trade,
                livePrice = 25000.0,
                stockQuote = null,
                derivatives = null,
                nowEpochMs = nowMs,
                dataStatus = status,
                dataTimestampEpochMs = nowMs - 30_000L
            )
            assertEquals("Status $status must not trigger exit", LiveTradeStatus.ACTIVE, res.updatedTrade.status)
            assertTrue("Trade must remain active under status $status", res.updatedTrade.isActive)
            assertNull(res.alertEvent)
        }
    }

    @Test
    fun `3 missing zero stale and future timestamps prevent trade exit`() {
        val trade = sampleActiveTrade()

        val invalidTimestamps = listOf(
            0L, // missing
            -100L, // negative
            nowMs - (20 * 60 * 1000L), // stale (>15m)
            nowMs + 60_000L // future
        )

        for (ts in invalidTimestamps) {
            val res = AdvancedTradingEngine.evaluateActiveTrade(
                trade = trade,
                livePrice = 23900.0, // past stop loss
                stockQuote = null,
                derivatives = null,
                nowEpochMs = nowMs,
                dataStatus = DataStatus.LIVE,
                dataTimestampEpochMs = ts
            )
            assertEquals("Timestamp $ts must not trigger stop loss exit", LiveTradeStatus.ACTIVE, res.updatedTrade.status)
            assertTrue("Trade must remain active with timestamp $ts", res.updatedTrade.isActive)
        }
    }

    @Test
    fun `4 market closed and disconnected states prevent false trade exits`() {
        val trade = sampleActiveTrade()

        // Disconnected or closed feed passing REST_SNAPSHOT or EOD with old timestamp
        val res = AdvancedTradingEngine.evaluateActiveTrade(
            trade = trade,
            livePrice = 23500.0, // crash price
            stockQuote = null,
            derivatives = null,
            nowEpochMs = nowMs,
            dataStatus = DataStatus.REST_SNAPSHOT,
            dataTimestampEpochMs = nowMs - 2 * 60 * 60 * 1000L
        )
        assertEquals(LiveTradeStatus.ACTIVE, res.updatedTrade.status)
        assertTrue(res.updatedTrade.isActive)
        assertNull(res.updatedTrade.exitPrice)
    }
}
