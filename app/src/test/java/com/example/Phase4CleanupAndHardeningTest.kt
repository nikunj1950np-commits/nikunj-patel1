package com.example

import com.example.data.remote.KiteFeedReadinessAdapter
import com.example.data.remote.UpstoxFeedReadinessAdapter
import com.example.data.remote.UsMarketFeedReadinessAdapter
import com.example.domain.engine.MarketSessionEngine
import com.example.domain.model.MarketSessionPhase
import com.example.domain.model.NiftySignalAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

class Phase4CleanupAndHardeningTest {

    @Test
    fun ma11MarketSessionCloseBoundaryIsStrictlyBefore1530Ist() {
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("Asia/Kolkata")
        }
        val at1529 = fmt.parse("2026-12-04 15:29:00")!!.time
        val at1530 = fmt.parse("2026-12-04 15:30:00")!!.time

        val status1529 = MarketSessionEngine.evaluateSession(at1529)
        val status1530 = MarketSessionEngine.evaluateSession(at1530)

        assertTrue("15:29 IST must be LIVE_MARKET", status1529.isIndianExchangeOpen)
        assertEquals(MarketSessionPhase.LIVE_MARKET, status1529.phase)
        assertFalse("15:30 IST must be closed to match UpstoxCandleAggregator [09:15, 15:30)", status1530.isIndianExchangeOpen)
        assertEquals(MarketSessionPhase.POST_MARKET, status1530.phase)
    }

    @Test
    fun ma13NoOpReadinessAdaptersNeverReportConfiguredAndForbidOrders() {
        val upstoxStub = UpstoxFeedReadinessAdapter()
        val kiteStub = KiteFeedReadinessAdapter()
        val usStub = UsMarketFeedReadinessAdapter()

        assertFalse("No-op Upstox stub must not claim configured", upstoxStub.isConfigured())
        assertFalse("No-op Kite stub must not claim configured", kiteStub.isConfigured())
        assertFalse("No-op US stub must not claim configured", usStub.isConfigured())
        assertFalse(upstoxStub.capabilities.ordersSupported)
        assertFalse(kiteStub.capabilities.ordersSupported)
        assertFalse(usStub.ordersSupported)
    }

    @Test
    fun optionBuyingScopeContainsNoShortSellingActions() {
        val allowed = setOf(
            NiftySignalAction.BUY_CE,
            NiftySignalAction.BUY_PE,
            NiftySignalAction.HOLD,
            NiftySignalAction.EXIT,
            NiftySignalAction.WAIT,
            NiftySignalAction.NO_TRADE
        )
        assertEquals(allowed, NiftySignalAction.entries.toSet())
    }
}
