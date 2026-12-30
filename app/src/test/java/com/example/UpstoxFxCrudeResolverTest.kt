package com.example

import com.example.data.remote.upstox.UpstoxContractQuote
import com.example.data.remote.upstox.UpstoxFuturesRow
import com.example.data.remote.upstox.UpstoxFxCrudeResolver
import com.example.domain.model.DataStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UpstoxFxCrudeResolverTest {

    private val now = 1_767_000_000_000L
    private val day = 86_400_000L

    private fun row(sym: String, expiry: Long) = UpstoxFuturesRow("KEY|$sym", sym, expiry)

    @Test
    fun pickFrontMonthChoosesNearestFutureForPrefix() {
        val rows = listOf(
            row("USDINR26JANFUT", now + 20 * day),
            row("USDINR26FEBFUT", now + 50 * day),
            row("CRUDEOIL26JANFUT", now + 5 * day),
            row("USDINR25DECFUT", now - day)
        )
        assertEquals("USDINR26JANFUT", UpstoxFxCrudeResolver.pickFrontMonth(rows, "USDINR", now)?.tradingSymbol)
        assertEquals("CRUDEOIL26JANFUT", UpstoxFxCrudeResolver.pickFrontMonth(rows, "CRUDEOIL", now)?.tradingSymbol)
    }

    @Test
    fun pickFrontMonthIgnoresOptionsAndExpiredContracts() {
        val rows = listOf(
            row("USDINR26JANCE90", now + day),
            row("USDINR25DECFUT", now - day)
        )
        assertNull(UpstoxFxCrudeResolver.pickFrontMonth(rows, "USDINR", now))
    }

    @Test
    fun liveQuoteMapsToLiveMacroWithChange() {
        val q = UpstoxFxCrudeResolver.toMacroQuote(
            "USDINR", "USDINR", "USD / INR", "डॉलर / रुपया", "₹",
            UpstoxContractQuote(ltp = 90.5, previousClose = 90.0, tickTimestampMs = now - 5_000),
            nowMs = now, isMarketOpen = true, sourceLabel = "Upstox FUT"
        )
        assertEquals(DataStatus.LIVE, q.dataStatus)
        assertEquals(90.5, q.price!!, 0.0001)
        assertEquals(0.5556, q.changePercent!!, 0.001)
    }

    @Test
    fun failsClosedWhenMarketClosedStaleOrMissing() {
        val closed = UpstoxFxCrudeResolver.toMacroQuote(
            "BRENT", "BRENT", "Crude", "", "$",
            UpstoxContractQuote(90.0, 89.0, now - 1_000), now, false, "Upstox MCX"
        )
        assertEquals(DataStatus.UNAVAILABLE, closed.dataStatus)

        val stale = UpstoxFxCrudeResolver.toMacroQuote(
            "BRENT", "BRENT", "Crude", "", "$",
            UpstoxContractQuote(90.0, 89.0, now - 10 * 60_000), now, true, "Upstox MCX"
        )
        assertEquals(DataStatus.UNAVAILABLE, stale.dataStatus)

        val missing = UpstoxFxCrudeResolver.toMacroQuote(
            "BRENT", "BRENT", "Crude", "", "$", null, now, true, "Upstox MCX"
        )
        assertEquals(DataStatus.UNAVAILABLE, missing.dataStatus)
        assertNull(missing.price)
    }

    @Test
    fun futureTickStampIsRejected() {
        val q = UpstoxFxCrudeResolver.toMacroQuote(
            "USDINR", "USDINR", "USD / INR", "", "₹",
            UpstoxContractQuote(90.0, 90.0, now + 60_000), now, true, "Upstox FUT"
        )
        assertEquals(DataStatus.UNAVAILABLE, q.dataStatus)
    }

    @Test
    fun restSnapshotDuringMarketHoursIsRestNotLive() {
        val q = UpstoxFxCrudeResolver.toMacroQuote(
            "BRENT", "BRENT", "Crude", "", "$",
            UpstoxContractQuote(90.0, 89.0, now - 1_000, isRestSnapshot = true), now, true, "Upstox MCX"
        )
        assertEquals(DataStatus.REST_SNAPSHOT, q.dataStatus)
        assertEquals(90.0, q.price!!, 0.0001)
    }
}
