package com.example

import com.example.data.remote.upstox.InMemoryUpstoxTokenStorage
import com.example.data.remote.upstox.UpstoxConnectionState
import com.example.data.remote.upstox.UpstoxInstrumentMapping
import com.example.data.remote.upstox.UpstoxTick
import com.example.data.remote.upstox.UpstoxV3MarketDataClient
import com.example.domain.engine.MarketSessionEngine
import com.example.domain.model.DataStatus
import com.example.ui.viewmodel.MarketTerminalViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class Bug10CoreCandleWarmupAndTimestampTest {

    private val istTz: TimeZone = TimeZone.getTimeZone("Asia/Kolkata")

    private fun istTimeMs(hour: Int, minute: Int, second: Int = 0): Long {
        return Calendar.getInstance(istTz).apply {
            set(Calendar.YEAR, 2026)
            set(Calendar.MONTH, Calendar.DECEMBER)
            set(Calendar.DAY_OF_MONTH, 3)
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, second)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    @Test
    fun testNiftyTimestampStrictIsolationFromBankNiftyAndGlobalFallback() {
        val clockMs = istTimeMs(11, 30, 0)
        val storage = InMemoryUpstoxTokenStorage("mock_token")
        val client = UpstoxV3MarketDataClient(
            tokenStorage = storage,
            clock = { clockMs }
        )

        // Feed BANK NIFTY tick at current time, but NO NIFTY 50 tick
        client.ingestDecodedTicks(
            listOf(
                UpstoxTick(
                    instrumentKey = UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_BANK,
                    ltp = 52000.0,
                    volume = 1000L,
                    timestampEpochMs = clockMs
                )
            ),
            nowMs = clockMs
        )

        // NIFTY 50 instrument last tick must remain 0L
        assertEquals(0L, client.getInstrumentLastTickMs(UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_50))

        // NIFTY 50 per-instrument data status must be UNAVAILABLE (never fabricated by Bank Nifty tick)
        val niftyStatus = MarketTerminalViewModel.computePerInstrumentDataStatus(
            appSymbol = UpstoxInstrumentMapping.APP_SYMBOL_NIFTY_50,
            tickTimestampMs = client.getInstrumentLastTickMs(UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_50),
            connState = UpstoxConnectionState.LIVE,
            nowMs = clockMs
        )
        assertEquals(DataStatus.UNAVAILABLE, niftyStatus)
    }

    @Test
    fun testFreshNiftyTickYieldsLiveStatus() {
        val clockMs = istTimeMs(11, 30, 0)
        val storage = InMemoryUpstoxTokenStorage("mock_token")
        val client = UpstoxV3MarketDataClient(
            tokenStorage = storage,
            clock = { clockMs }
        )

        // Feed NIFTY 50 tick fresh at clockMs
        client.ingestDecodedTicks(
            listOf(
                UpstoxTick(
                    instrumentKey = UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_50,
                    ltp = 24500.0,
                    volume = 5000L,
                    timestampEpochMs = clockMs
                )
            ),
            nowMs = clockMs
        )

        assertEquals(clockMs, client.getInstrumentLastTickMs(UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_50))
        val niftyStatus = MarketTerminalViewModel.computePerInstrumentDataStatus(
            appSymbol = UpstoxInstrumentMapping.APP_SYMBOL_NIFTY_50,
            tickTimestampMs = client.getInstrumentLastTickMs(UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_50),
            connState = UpstoxConnectionState.LIVE,
            nowMs = clockMs
        )
        assertEquals(DataStatus.LIVE, niftyStatus)
    }
}
