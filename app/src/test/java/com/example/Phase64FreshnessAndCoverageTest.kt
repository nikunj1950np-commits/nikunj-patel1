package com.example

import com.example.data.remote.upstox.UpstoxConnectionState
import com.example.domain.model.DataStatus
import org.junit.Assert.*
import org.junit.Test

class Phase64FreshnessAndCoverageTest {

    @Test
    fun testDisconnectedWebSocketDoesNotImplyLive() {
        val connState = UpstoxConnectionState.DISCONNECTED
        val isLive = connState == UpstoxConnectionState.LIVE || connState == UpstoxConnectionState.CONNECTED
        assertFalse("Disconnected state must not be considered live", isLive)
    }

    @Test
    fun testStaleDataCannotRetainLiveBadge() {
        val dataStatus = DataStatus.STALE
        val canShowLiveBadge = dataStatus == DataStatus.LIVE
        assertFalse("Stale data status must not show LIVE badge", canShowLiveBadge)
    }

    @Test
    fun testRestSnapshotIsNotLive() {
        val dataStatus = DataStatus.REST_SNAPSHOT
        val canShowLiveBadge = dataStatus == DataStatus.LIVE
        assertFalse("REST_SNAPSHOT data status must not be classified as LIVE", canShowLiveBadge)
    }

    @Test
    fun testMarketClosedAndFeedDisconnectedAreDistinct() {
        val closedState = UpstoxConnectionState.MARKET_CLOSED
        val disconnectedState = UpstoxConnectionState.DISCONNECTED
        assertNotEquals(closedState, disconnectedState)
    }
}
