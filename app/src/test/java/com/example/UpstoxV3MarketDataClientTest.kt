package com.example

import com.example.data.remote.upstox.InMemoryUpstoxTokenStorage
import com.example.data.remote.upstox.UpstoxConnectionState
import com.example.data.remote.upstox.UpstoxInstrumentMapping
import com.example.data.remote.upstox.UpstoxProtobufDecoder
import com.example.data.remote.upstox.UpstoxProtobufTestHelper
import com.example.data.remote.upstox.UpstoxTick
import com.example.data.remote.upstox.UpstoxV3MarketDataClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for Upstox V3 live market data integration client.
 * Uses strictly MOCK data only for testing state management, token verification,
 * protobuf decoding, and data structures without attempting any real broker network calls.
 */
class UpstoxV3MarketDataClientTest {

    @Test
    fun testUnconfiguredTokenReturnsUnconfiguredState() {
        val storage = InMemoryUpstoxTokenStorage()
        val client = UpstoxV3MarketDataClient(tokenStorage = storage)
        assertFalse(client.isConfigured())
        assertEquals(UpstoxConnectionState.DISCONNECTED, client.connectionState.value)
        assertTrue(client.latestTicks.value.isEmpty())
        assertEquals(0L, client.lastTickTimestampMs.value)
    }

    @Test
    fun testConfiguredTokenPassesValidation() {
        val storage = InMemoryUpstoxTokenStorage(initialToken = "mock_valid_analytics_token_12345")
        val client = UpstoxV3MarketDataClient(tokenStorage = storage)
        assertTrue(client.isConfigured())
    }

    @Test
    fun testDisconnectResetsState() {
        val storage = InMemoryUpstoxTokenStorage()
        val client = UpstoxV3MarketDataClient(tokenStorage = storage)
        client.disconnect()
        assertEquals(UpstoxConnectionState.DISCONNECTED, client.connectionState.value)
    }

    @Test
    fun testMockTickDataStructureValidation() {
        val now = System.currentTimeMillis()
        val mockTick = UpstoxTick(
            instrumentKey = UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_50,
            ltp = 24500.50,
            volume = 5000000L,
            timestampEpochMs = now,
            bid = 24500.25,
            ask = 24500.75,
            openInterest = 12000000L
        )
        assertEquals(UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_50, mockTick.instrumentKey)
        assertEquals(24500.50, mockTick.ltp, 0.001)
        assertEquals(5000000L, mockTick.volume)
        assertEquals(now, mockTick.timestampEpochMs)
        assertNotNull(mockTick.openInterest)
    }

    @Test
    fun testProtobufLtpcDecoder() {
        val now = 1717200000000L
        val encodedBytes = UpstoxProtobufTestHelper.encodeLtpcResponse(
            instrumentKey = UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_50,
            ltp = 24535.75,
            ltt = now,
            cp = 24480.00
        )
        val decodedTicks = UpstoxProtobufDecoder.decodeFeedResponse(encodedBytes)
        assertEquals(1, decodedTicks.size)
        val tick = decodedTicks.first()
        assertEquals(UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_50, tick.instrumentKey)
        assertEquals(24535.75, tick.ltp, 0.001)
        assertEquals(now, tick.timestampEpochMs)
        assertEquals(24480.00, tick.closePrice ?: 0.0, 0.001)
    }

    @Test
    fun testProtobufIndexFullFeedDecoder() {
        val now = 1717200000000L
        val encodedBytes = UpstoxProtobufTestHelper.encodeIndexFullFeedResponse(
            instrumentKey = UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_BANK,
            ltp = 52340.20,
            ltt = now,
            cp = 52100.00
        )
        val decodedTicks = UpstoxProtobufDecoder.decodeFeedResponse(encodedBytes)
        assertEquals(1, decodedTicks.size)
        val tick = decodedTicks.first()
        assertEquals(UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_BANK, tick.instrumentKey)
        assertEquals(52340.20, tick.ltp, 0.001)
        assertEquals(now, tick.timestampEpochMs)
    }

    @Test
    fun testInstrumentMappingCorrectness() {
        assertEquals("^NSEI", UpstoxInstrumentMapping.toAppSymbol(UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_50))
        assertEquals("^NSEBANK", UpstoxInstrumentMapping.toAppSymbol(UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_BANK))
        assertEquals(UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_50, UpstoxInstrumentMapping.toUpstoxKey("^NSEI"))
        assertEquals(UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_BANK, UpstoxInstrumentMapping.toUpstoxKey("^NSEBANK"))
    }

    @Test
    fun testSaveReplaceAndClearTokenLifecycle() {
        val storage = InMemoryUpstoxTokenStorage()
        assertFalse(storage.isTokenConfigured())
        assertEquals(null, storage.getAnalyticsToken())

        // Save token (also strips accidental "Bearer " prefix)
        assertTrue(storage.saveAnalyticsToken("Bearer mock_token_v1"))
        assertTrue(storage.isTokenConfigured())
        assertEquals("mock_token_v1", storage.getAnalyticsToken())

        // Replace token
        assertTrue(storage.saveAnalyticsToken("  mock_token_v2  "))
        assertTrue(storage.isTokenConfigured())
        assertEquals("mock_token_v2", storage.getAnalyticsToken())

        // Reject token with embedded newlines or whitespace
        assertFalse(storage.saveAnalyticsToken("bad\ntoken"))
        assertEquals("mock_token_v2", storage.getAnalyticsToken())

        // Clear token
        assertTrue(storage.clearAnalyticsToken())
        assertFalse(storage.isTokenConfigured())
        assertEquals(null, storage.getAnalyticsToken())
    }

    @Test
    fun testUnconfiguredClientDoesNotConnect() {
        val storage = InMemoryUpstoxTokenStorage()
        val client = UpstoxV3MarketDataClient(tokenStorage = storage)
        client.connect()
        assertEquals(UpstoxConnectionState.DISCONNECTED, client.connectionState.value)
        assertFalse(client.isConfigured())
    }

    @Test
    fun testBuildConfigDoesNotContainUpstoxAnalyticsToken() {
        val fieldNames = BuildConfig::class.java.declaredFields.map { it.name }
        assertFalse(
            "UPSTOX_ANALYTICS_TOKEN must never be compiled into BuildConfig",
            fieldNames.contains("UPSTOX_ANALYTICS_TOKEN")
        )
    }
}
