package com.example

import com.example.data.remote.upstox.InMemoryUpstoxTokenStorage
import com.example.data.remote.upstox.UpstoxFeedMode
import com.example.data.remote.upstox.UpstoxMarketQuoteClient
import com.example.data.remote.upstox.UpstoxOptionApiStatus
import com.example.data.remote.upstox.UpstoxOptionChainClient
import com.example.data.remote.upstox.UpstoxProtobufDecoder
import com.example.data.remote.upstox.UpstoxRestHttpResponse
import com.example.data.remote.upstox.UpstoxSubscriptionManager
import com.example.data.remote.upstox.UpstoxSubscriptionPriority
import com.example.domain.engine.NiftyOptionSignalEngine
import com.example.domain.engine.OhlcvBar
import com.example.domain.model.DataStatus
import com.example.domain.model.NiftySignalAction
import com.example.domain.model.OptionBuildupType
import com.example.domain.model.OptionContractCandidate
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Calendar
import java.util.TimeZone
import java.util.concurrent.atomic.AtomicInteger

class Phase2P1PipelineTest {

    private val istTz = TimeZone.getTimeZone("Asia/Kolkata")
    private val nowMs: Long = Calendar.getInstance(istTz).apply {
        set(2026, Calendar.DECEMBER, 2, 11, 30, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    private fun writeVarint(out: ByteArrayOutputStream, value: Long) {
        var v = value
        while ((v and 0x7FL.inv()) != 0L) {
            out.write(((v and 0x7FL) or 0x80L).toInt())
            v = v ushr 7
        }
        out.write((v and 0x7FL).toInt())
    }

    private fun writeTag(out: ByteArrayOutputStream, field: Int, wireType: Int) {
        writeVarint(out, ((field shl 3) or wireType).toLong())
    }

    private fun writeDouble(out: ByteArrayOutputStream, field: Int, value: Double) {
        writeTag(out, field, 1)
        val buf = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putDouble(value).array()
        out.write(buf)
    }

    private fun writeLong(out: ByteArrayOutputStream, field: Int, value: Long) {
        writeTag(out, field, 0)
        writeVarint(out, value)
    }

    private fun writeBytes(out: ByteArrayOutputStream, field: Int, data: ByteArray) {
        writeTag(out, field, 2)
        writeVarint(out, data.size.toLong())
        out.write(data)
    }

    private fun writeString(out: ByteArrayOutputStream, field: Int, s: String) {
        writeBytes(out, field, s.toByteArray(Charsets.UTF_8))
    }

    @Test
    fun ma02_decodesFirstLevelWithGreeksFromFeedField3() {
        val ltpc = ByteArrayOutputStream().apply {
            writeDouble(this, 1, 145.5)
            writeLong(this, 2, nowMs)
            writeLong(this, 3, 75L)
            writeDouble(this, 4, 120.0)
        }.toByteArray()

        val firstDepth = ByteArrayOutputStream().apply {
            writeDouble(this, 2, 145.0) // bidP
            writeDouble(this, 4, 146.0) // askP
        }.toByteArray()

        val greeks = ByteArrayOutputStream().apply {
            writeDouble(this, 1, 0.52)   // delta
            writeDouble(this, 2, -14.2)  // theta
            writeDouble(this, 3, 0.0021) // gamma
            writeDouble(this, 4, 9.4)    // vega
            writeDouble(this, 5, 1.1)    // rho
        }.toByteArray()

        val flwg = ByteArrayOutputStream().apply {
            writeBytes(this, 1, ltpc)
            writeBytes(this, 2, firstDepth)
            writeBytes(this, 3, greeks)
            writeLong(this, 4, 850_000L) // vtt
            writeLong(this, 5, 420_000L) // oi
            writeDouble(this, 6, 15.8)   // iv
        }.toByteArray()

        val feed = ByteArrayOutputStream().apply {
            writeBytes(this, 3, flwg) // Feed.firstLevelWithGreeks = 3
        }.toByteArray()

        val entry = ByteArrayOutputStream().apply {
            writeString(this, 1, "NSE_FO|52145")
            writeBytes(this, 2, feed)
        }.toByteArray()

        val response = ByteArrayOutputStream().apply {
            writeBytes(this, 2, entry)
        }.toByteArray()

        val ticks = UpstoxProtobufDecoder.decodeFeedResponse(response)
        assertEquals(1, ticks.size)
        val t = ticks[0]
        assertEquals("NSE_FO|52145", t.instrumentKey)
        assertEquals(145.5, t.ltp, 0.001)
        assertEquals(850_000L, t.volume)
        assertEquals(420_000L, t.openInterest)
        assertEquals(145.0, t.bid!!, 0.001)
        assertEquals(146.0, t.ask!!, 0.001)
        assertEquals(0.52, t.delta!!, 0.0001)
        assertEquals(-14.2, t.theta!!, 0.001)
        assertEquals(0.0021, t.gamma!!, 0.0001)
        assertEquals(9.4, t.vega!!, 0.001)
        assertEquals(1.1, t.rho!!, 0.001)
        assertEquals(15.8, t.iv!!, 0.001)
    }

    @Test
    fun ma03_subscriptionManagerSupportsOptionGreeksTierAndDiagnostics() {
        val sent = mutableListOf<String>()
        val mgr = UpstoxSubscriptionManager(clock = { nowMs })
        mgr.onWebSocketOpened { payload ->
            sent += payload
            true
        }
        val diff = mgr.subscribeInstruments(
            keys = listOf("NSE_FO|52145", "BSE_FO|81020"),
            mode = UpstoxFeedMode.OPTION_GREEKS,
            priority = UpstoxSubscriptionPriority.TIER_1_ACTIVE_OPTIONS
        )
        assertTrue(diff.dispatchSucceeded)
        assertEquals(2, mgr.diagnostics.value.activeOptionGreeksCount)
        assertTrue(sent.any { it.contains("\"mode\":\"option_greeks\"") && it.contains("NSE_FO|52145") })
    }

    @Test
    fun ma04_expiredOnlyContractsReturnEmptyWithoutFallback() = runTest {
        val storage = InMemoryUpstoxTokenStorage("valid-token")
        val expiredJson = """{"status":"success","data":[{"instrument_key":"NSE_FO|1","exchange":"NSE_FO","trading_symbol":"NIFTY261124000CE","underlying_key":"NSE_INDEX|Nifty 50","expiry":"2026-11-25","strike_price":24000,"instrument_type":"CE","lot_size":75,"tick_size":0.05}]}"""
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(expiredJson.toResponseBody("application/json".toMediaType()))
                .build()
        }.build()

        val client = UpstoxOptionChainClient(
            tokenStorage = storage,
            okHttpClient = http,
            nowProviderMs = { nowMs },
            backoffDelayFn = { _ -> }
        )

        val contracts = client.fetchOptionContracts("NSE_INDEX|Nifty 50")
        assertEquals(UpstoxOptionApiStatus.EMPTY, contracts.apiStatus)
        assertTrue(contracts.availableExpiries.isEmpty())
    }

    @Test
    fun ma01_quoteClientClearCacheInvalidatesCooldown() = runTest {
        val hits = AtomicInteger(0)
        val storage = InMemoryUpstoxTokenStorage("valid-token")
        val sampleJson = """{"status":"success","data":{"NSE_INDEX:Nifty 50":{"instrument_token":"NSE_INDEX|Nifty 50","symbol":"NIFTY","last_price":24500.0,"ohlc":{"open":24400.0,"high":24550.0,"low":24380.0,"close":24420.0},"net_change":80.0,"volume":0}}}"""
        val client = UpstoxMarketQuoteClient(
            tokenStorage = storage,
            cooldownMs = 60_000L,
            clock = { nowMs },
            httpExecutor = { _, _ ->
                hits.incrementAndGet()
                UpstoxRestHttpResponse(200, sampleJson)
            }
        )

        val first = client.fetchFullQuotes(listOf("NSE_INDEX|Nifty 50"))
        assertEquals(1, hits.get())
        assertTrue(!first.usedCooldownCache)

        val second = client.fetchFullQuotes(listOf("NSE_INDEX|Nifty 50"))
        assertEquals(1, hits.get())
        assertTrue(second.usedCooldownCache)

        client.clearCache()
        val third = client.fetchFullQuotes(listOf("NSE_INDEX|Nifty 50"))
        assertEquals(2, hits.get())
        assertTrue(!third.usedCooldownCache)
    }

    @Test
    fun ma16_and_ma18_insufficientCandlesReturnNoTradeAndSlHitEmitsExit() {
        val shortBars = (0 until 5).map { i ->
            OhlcvBar(
                timestampSec = (nowMs / 1000L) - (5 - i) * 180L,
                open = 24000.0 + i,
                high = 24005.0 + i,
                low = 23998.0 + i,
                close = 24002.0 + i,
                volume = 1000L
            )
        }
        val insufficientLive = NiftyOptionSignalEngine.evaluateNiftySignal(
            cmp = 24010.0,
            bars15m = shortBars,
            bars3m = shortBars,
            dataStatus = DataStatus.LIVE,
            lastUpdatedEpochMs = nowMs,
            dataSource = "Test",
            nowEpochMs = nowMs
        )
        assertEquals(NiftySignalAction.NO_TRADE, insufficientLive.action)

        val delayedFeed = NiftyOptionSignalEngine.evaluateNiftySignal(
            cmp = 24010.0,
            bars15m = shortBars,
            bars3m = shortBars,
            dataStatus = DataStatus.DELAYED,
            lastUpdatedEpochMs = nowMs,
            dataSource = "Test",
            nowEpochMs = nowMs
        )
        assertEquals(NiftySignalAction.WAIT, delayedFeed.action)

        val bars15m = (0 until 40).map { i ->
            val p = 24000.0 + i * 8.0
            OhlcvBar((nowMs / 1000L) - (41 - i) * 900L, p, p + 10.0, p - 2.0, p + 8.0, 200_000L)
        }
        val bars3m = (0 until 40).map { i ->
            val p = 24200.0 + i * 4.0
            val v = if (i == 39) 400_000L else 200_000L
            OhlcvBar((nowMs / 1000L) - (41 - i) * 180L, p, p + 6.0, p - 2.0, p + 4.0, v)
        }
        val opt = OptionContractCandidate(
            side = "CE", instrumentKey = "NSE_FO|999", tradingLabel = "NIFTY 24400 CE",
            strikePrice = 24400.0, expiryDate = "2026-12-10", moneyness = "ATM",
            ltp = 120.0, prevClose = 100.0, changePct = 20.0,
            oi = 500_000L, prevOi = 450_000L, changeInOi = 50_000L, volume = 1_000_000L,
            iv = 14.0, bid = 119.5, ask = 120.5, bidQty = 750L, askQty = 750L,
            spreadPct = 0.8, buildup = OptionBuildupType.LONG_BUILDUP,
            delta = 0.5, gamma = 0.002, theta = -10.0, vega = 8.0,
            isLiquid = true, liquidityNote = "Liquid",
            entryZoneLow = 119.0, entryZoneHigh = 121.0, stopLoss = 100.8,
            target1 = 154.55, target2 = 168.0, riskRewardRatio = "1:1.8 / 2.5",
            invalidationLevel = "Spot SL",
            underlyingKey = "NSE_INDEX|Nifty 50",
            lotSize = 25,
            tickSize = 0.05,
            exchangeTimestampMs = nowMs - 1_000L,
            dataStatus = DataStatus.LIVE,
            isMasterVerified = true
        )
        val initial = NiftyOptionSignalEngine.evaluateNiftySignal(
            cmp = 24365.0, bars15m = bars15m, bars3m = bars3m,
            dataStatus = DataStatus.LIVE, lastUpdatedEpochMs = nowMs,
            dataSource = "Test", nowEpochMs = nowMs, selectedOptionCandidate = opt
        )
        assertEquals(NiftySignalAction.BUY_CE, initial.action)

        val reversed3m = (0 until 40).map { i ->
            val p = 24450.0 - i * 8.0
            OhlcvBar((nowMs / 1000L) - (40 - i) * 180L, p, p + 2.0, p - 10.0, p - 8.0, 300_000L)
        }
        val exited = NiftyOptionSignalEngine.evaluateNiftySignal(
            cmp = (initial.spotInvalidationLevel ?: 24300.0) - 10.0,
            bars15m = bars15m, bars3m = reversed3m,
            dataStatus = DataStatus.LIVE, lastUpdatedEpochMs = nowMs + 180_000L,
            dataSource = "Test", nowEpochMs = nowMs + 180_000L,
            previousSignal = initial, selectedOptionCandidate = opt.copy(
                ltp = initial.stopLoss!! - 3.0,
                bid = initial.stopLoss!! - 3.5,
                ask = initial.stopLoss!! - 2.5,
                exchangeTimestampMs = nowMs + 179_000L
            )
        )
        assertEquals(NiftySignalAction.EXIT, exited.action)
        assertNotNull(exited.exitAlertReason)
        assertNull(exited.entryPrice)
    }
}
