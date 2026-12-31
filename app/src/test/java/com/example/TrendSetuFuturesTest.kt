package com.example

import com.example.data.remote.upstox.TrendSetuFutures
import com.example.data.remote.upstox.UpstoxFuturesRow
import org.junit.Assert.assertEquals
import org.junit.Test

class TrendSetuFuturesTest {
    @Test
    fun picksNearestUnexpiredNiftyOnly() {
        val rows = listOf(
            UpstoxFuturesRow("NSE_FO|1", "NIFTY FUT 29 DEC 26", 100),
            UpstoxFuturesRow("NSE_FO|2", "NIFTY FUT 23 FEB 27", 400),
            UpstoxFuturesRow("NSE_FO|3", "NIFTY FUT 26 JAN 27", 300),
            UpstoxFuturesRow("NSE_FO|4", "BANKNIFTY FUT 26 JAN 27", 250),
            UpstoxFuturesRow("NSE_FO|5", "NIFTYNXT50 FUT 26 JAN 27", 250)
        )
        assertEquals("NSE_FO|3", TrendSetuFutures.nearest(rows, 200)?.instrumentKey)
    }
}
