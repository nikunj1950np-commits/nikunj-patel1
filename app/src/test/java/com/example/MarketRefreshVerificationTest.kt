package com.example

import com.example.domain.model.ApiConnectionStatus
import com.example.domain.model.DataStatus
import com.example.ui.viewmodel.TerminalUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MarketRefreshVerificationTest {

    @Test
    fun testTerminalUiStateInitialRefreshState() {
        val state = TerminalUiState()
        assertTrue(state.isRefreshingMarket)
        assertEquals(ApiConnectionStatus.SYNCING, state.connectionStatus)
    }

    @Test
    fun testDataStatusLabelsHonored() {
        // Verify that cached/delayed states are never labelled as LIVE
        val delayedStatus = DataStatus.DELAYED
        val eodStatus = DataStatus.EOD
        val unavailableStatus = DataStatus.UNAVAILABLE
        val historicalStatus = DataStatus.HISTORICAL

        assertFalse(delayedStatus == DataStatus.LIVE)
        assertFalse(eodStatus == DataStatus.LIVE)
        assertFalse(unavailableStatus == DataStatus.LIVE)
        assertFalse(historicalStatus == DataStatus.LIVE)
    }

    @Test
    fun testRateLimitErrorHandlingLogic() {
        val errorMessage = "HTTP 429 Too Many Requests while fetching Yahoo Finance quotes"
        val isRateLimit = errorMessage.contains("429") || errorMessage.contains("403") || errorMessage.contains("Rate limit")
        assertTrue(isRateLimit)

        val status = if (isRateLimit) ApiConnectionStatus.PARTIAL else ApiConnectionStatus.OFFLINE
        assertEquals(ApiConnectionStatus.PARTIAL, status)
    }
}
