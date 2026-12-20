package com.example.data.remote.upstox

import android.util.Log
import com.example.domain.engine.MarketSessionEngine
import com.example.domain.model.DataStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import com.squareup.moshi.JsonReader
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.Buffer
import okio.ByteString
import okio.ByteString.Companion.encodeUtf8
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

enum class UpstoxConnectionState {
    DISCONNECTED,
    CONNECTING,
    AUTHENTICATING,
    CONNECTED,
    LIVE,
    STALE,
    UNAUTHORIZED,
    MARKET_CLOSED,
    ERROR
}

data class UpstoxTick(
    val instrumentKey: String,
    val ltp: Double,
    val volume: Long,
    val timestampEpochMs: Long,
    val bid: Double? = null,
    val ask: Double? = null,
    val openInterest: Long? = null,
    val closePrice: Double? = null,
    val delta: Double? = null,
    val gamma: Double? = null,
    val theta: Double? = null,
    val vega: Double? = null,
    val rho: Double? = null,
    val iv: Double? = null
)

/**
 * Production-ready Upstox V3 Market Data Feed Client.
 *
 * Guarantees:
 * - Single shared WebSocket connection (never opens separate sockets per stock).
 * - Runtime token management via Keystore-backed [UpstoxTokenStorage].
 * - Zero compile-time or BuildConfig tokens packaged in the APK.
 * - Uses official V3 authorization endpoint: GET https://api.upstox.com/v3/feed/market-data-feed/authorize
 * - Dispatches official V3 control frames (`sub`, `unsub`, `change_mode`) as binary UTF-8 WebSocket messages
 *   through [subscriptionManager] enforcing Upstox limits and sending only subscription diffs.
 * - Decodes binary protobuf messages via [UpstoxProtobufDecoder].
 * - Maintains strict per-instrument last tick timestamps and freshness separate from overall WS health.
 * - Feeds [candleAggregator] ONLY for explicitly candle-enabled instruments (never all LTPC stocks).
 * - Never logs or exposes tokens; read-only operation (zero orders).
 */
class UpstoxV3MarketDataClient(
    private val tokenStorage: UpstoxTokenStorage,
    private val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS) // infinite read timeout for WebSocket
        .pingInterval(20, TimeUnit.SECONDS)   // automatic WebSocket heartbeat
        .followRedirects(true)
        .followSslRedirects(true)
        .build(),
    val candleAggregator: UpstoxCandleAggregator = UpstoxCandleAggregator(),
    private val tickStaleThresholdMs: Long = UpstoxCandleAggregator.STALE_TICK_THRESHOLD_MS,
    private val clock: () -> Long = { System.currentTimeMillis() },
    val subscriptionManager: UpstoxSubscriptionManager = UpstoxSubscriptionManager(clock = clock),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val callFactory: Call.Factory = okHttpClient,
    private val webSocketFactory: WebSocket.Factory = okHttpClient
) {
    private val scopeJob = SupervisorJob()
    private val scope = CoroutineScope(ioDispatcher + scopeJob)
    private val isShutdown = AtomicBoolean(false)
    private val socketLock = Any()
    private val connectionGeneration = AtomicLong(0L)
    @Volatile
    private var activeWebSocket: WebSocket? = null
    private val activeAuthCall = AtomicReference<Call?>(null)
    private var connectJob: Job? = null

    internal val isScopeActive: Boolean
        get() = scopeJob.isActive

    internal fun isShutdownRequested(): Boolean = isShutdown.get()

    internal fun currentConnectionGeneration(): Long = connectionGeneration.get()

    internal fun openWebSocketForTest(url: String, token: String) {
        openWebSocket(url, token)
    }

    fun shutdown() {
        isShutdown.set(true)
        disconnectInternal(isShuttingDown = true)
        scopeJob.cancel()
        scope.cancel()
    }

    private val _connectionState = MutableStateFlow(UpstoxConnectionState.DISCONNECTED)
    val connectionState: StateFlow<UpstoxConnectionState> = _connectionState.asStateFlow()

    // Concurrent maps avoid O(N) full-map copies per individual tick during multi-feed bursts
    private val liveTicksCache = ConcurrentHashMap<String, UpstoxTick>()
    private val perInstrumentTickTimestamps = ConcurrentHashMap<String, Long>()

    private val _latestTicks = MutableStateFlow<Map<String, UpstoxTick>>(emptyMap())
    val latestTicks: StateFlow<Map<String, UpstoxTick>> = _latestTicks.asStateFlow()

    private val _perInstrumentLastTickMs = MutableStateFlow<Map<String, Long>>(emptyMap())
    val perInstrumentLastTickMs: StateFlow<Map<String, Long>> = _perInstrumentLastTickMs.asStateFlow()

    private val _lastTickTimestampMs = MutableStateFlow(0L)
    val lastTickTimestampMs: StateFlow<Long> = _lastTickTimestampMs.asStateFlow()

    private val _decodedTickCount = MutableStateFlow(0L)
    val decodedTickCount: StateFlow<Long> = _decodedTickCount.asStateFlow()

    private val _reconnectAttempts = MutableStateFlow(0)
    val reconnectAttempts: StateFlow<Int> = _reconnectAttempts.asStateFlow()

    private val _lastConnectionError = MutableStateFlow<String?>(null)
    val lastConnectionError: StateFlow<String?> = _lastConnectionError.asStateFlow()

    private val isConnecting = AtomicBoolean(false)
    private var reconnectAttempt = 0
    private var reconnectJob: Job? = null

    fun isConfigured(): Boolean {
        return tokenStorage.isTokenConfigured() && !tokenStorage.isClearPendingOrFailed()
    }

    // Delegation helpers for dynamic subscription control over the single shared socket
    fun subscribeInstruments(
        keys: Collection<String>,
        mode: UpstoxFeedMode,
        priority: UpstoxSubscriptionPriority
    ): UpstoxSubscriptionDiff {
        if (isShutdown.get()) {
            return UpstoxSubscriptionDiff(dispatchSucceeded = false)
        }
        return subscriptionManager.subscribeInstruments(keys, mode, priority)
    }

    fun unsubscribeInstruments(
        keys: Collection<String>,
        priority: UpstoxSubscriptionPriority? = null
    ): UpstoxSubscriptionDiff {
        if (isShutdown.get()) {
            return UpstoxSubscriptionDiff(dispatchSucceeded = false)
        }
        val diff = subscriptionManager.unsubscribeInstruments(keys, priority)
        if (diff.removedKeys.isNotEmpty()) {
            var pruned = false
            diff.removedKeys.forEach { removedKey ->
                if (liveTicksCache.remove(removedKey) != null) pruned = true
                if (perInstrumentTickTimestamps.remove(removedKey) != null) pruned = true
            }
            if (pruned) {
                _latestTicks.value = HashMap(liveTicksCache)
                _perInstrumentLastTickMs.value = HashMap(perInstrumentTickTimestamps)
            }
        }
        return diff
    }

    fun updateSubscriptionPriority(): UpstoxSubscriptionDiff {
        if (isShutdown.get()) {
            return UpstoxSubscriptionDiff(dispatchSucceeded = false)
        }
        return subscriptionManager.updateSubscriptionPriority()
    }

    fun restoreSubscriptionsAfterReconnect(): UpstoxSubscriptionDiff {
        if (isShutdown.get()) {
            return UpstoxSubscriptionDiff(dispatchSucceeded = false)
        }
        return subscriptionManager.restoreSubscriptionsAfterReconnect()
    }

    fun getActiveSubscriptions(): Map<String, UpstoxFeedMode> {
        return subscriptionManager.getActiveSubscriptions()
    }

    fun getSubscriptionDiagnostics(): UpstoxSubscriptionDiagnostics {
        return subscriptionManager.getSubscriptionDiagnostics()
    }

    /**
     * Connects to Upstox V3 Market Data Feed using the stored Analytics Token.
     * If unconfigured, exits cleanly without attempting broker network calls.
     */
    fun connect() {
        val attemptGeneration: Long
        val rawToken = tokenStorage.getAnalyticsToken()
        if (rawToken.isNullOrBlank()) {
            synchronized(socketLock) {
                if (isShutdown.get() || !scopeJob.isActive) {
                    isConnecting.set(false)
                    return
                }
                safeLogD("Upstox Analytics Token is not configured. Live WebSocket connection skipped.")
                _connectionState.value = UpstoxConnectionState.DISCONNECTED
                isConnecting.set(false)
            }
            return
        }
        val token: String = rawToken
        synchronized(socketLock) {
            if (isShutdown.get() || !scopeJob.isActive) {
                isConnecting.set(false)
                return
            }

            val current = _connectionState.value
            if (!isConnecting.compareAndSet(false, true)) {
                return
            }
            if (connectJob?.isActive == true ||
                current == UpstoxConnectionState.CONNECTED ||
                current == UpstoxConnectionState.LIVE
            ) {
                isConnecting.set(false)
                return
            }
            attemptGeneration = connectionGeneration.incrementAndGet()
            _connectionState.value = UpstoxConnectionState.AUTHENTICATING
        }

        connectJob = scope.launch {
            try {
                if (isShutdown.get() || !scopeJob.isActive || connectionGeneration.get() != attemptGeneration) {
                    isConnecting.compareAndSet(true, false)
                    if (isShutdown.get()) {
                        _connectionState.value = UpstoxConnectionState.DISCONNECTED
                    }
                    return@launch
                }

                val authResult = authorizeAndGetWebSocketUrl(token, attemptGeneration)

                if (isShutdown.get() || !scopeJob.isActive || connectionGeneration.get() != attemptGeneration) {
                    isConnecting.compareAndSet(true, false)
                    if (isShutdown.get()) {
                        _connectionState.value = UpstoxConnectionState.DISCONNECTED
                    }
                    return@launch
                }

                if (authResult.isAuthRejected) {
                    safeLogE("Upstox V3 authorization rejected (HTTP ${authResult.httpCode}). Waiting for user to replace token.")
                    _connectionState.value = UpstoxConnectionState.UNAUTHORIZED
                    isConnecting.set(false)
                    return@launch
                }

                val wsUrl = authResult.wsUrl
                if (wsUrl.isNullOrBlank()) {
                    throw IllegalStateException("Failed to obtain authorized WebSocket URL from Upstox V3 Authorize API.")
                }

                openWebSocket(wsUrl, token, expectedGeneration = attemptGeneration)
            } catch (e: CancellationException) {
                isConnecting.compareAndSet(true, false)
                if (isShutdown.get() || connectionGeneration.get() != attemptGeneration) {
                    _connectionState.value = UpstoxConnectionState.DISCONNECTED
                }
                throw e
            } catch (e: Exception) {
                isConnecting.compareAndSet(true, false)
                if (isShutdown.get() || !scopeJob.isActive || connectionGeneration.get() != attemptGeneration) {
                    if (isShutdown.get()) {
                        _connectionState.value = UpstoxConnectionState.DISCONNECTED
                    }
                    return@launch
                }
                safeLogE("Upstox V3 authorization/connection failed (${e::class.java.simpleName})")
                _connectionState.value = UpstoxConnectionState.ERROR
                _lastConnectionError.value = "${e.javaClass.simpleName}: ${e.message?.take(80)}"
                scheduleReconnect()
            }
        }
    }

    private data class AuthResult(
        val wsUrl: String? = null,
        val httpCode: Int = 0,
        val isAuthRejected: Boolean = false
    )

    private fun authorizeAndGetWebSocketUrl(token: String, expectedGeneration: Long): AuthResult {
        if (isShutdown.get() || !scopeJob.isActive || connectionGeneration.get() != expectedGeneration) {
            throw CancellationException("Client disconnected or shut down prior to authorization")
        }
        val request = Request.Builder()
            .url("https://api.upstox.com/v3/feed/market-data-feed/authorize")
            .header("Authorization", "Bearer $token")
            .header("Accept", "application/json")
            .build()

        val call = callFactory.newCall(request)
        activeAuthCall.set(call)
        try {
            if (isShutdown.get() || !scopeJob.isActive || connectionGeneration.get() != expectedGeneration) {
                call.cancel()
                throw CancellationException("Client shut down during authorization setup")
            }
            return call.execute().use { response ->
                if (isShutdown.get() || !scopeJob.isActive || connectionGeneration.get() != expectedGeneration) {
                    throw CancellationException("Client shut down during authorization response")
                }
                if (!response.isSuccessful) {
                    safeLogE("Upstox authorize HTTP error: ${response.code}")
                    return@use AuthResult(
                        wsUrl = null,
                        httpCode = response.code,
                        isAuthRejected = (response.code == 401 || response.code == 403)
                    )
                }
                val bodyStr = response.body?.string().orEmpty()
                val url = parseAuthorizedWsUrl(bodyStr)
                AuthResult(wsUrl = url, httpCode = response.code, isAuthRejected = false)
            }
        } finally {
            activeAuthCall.compareAndSet(call, null)
        }
    }

    private fun parseAuthorizedWsUrl(bodyStr: String): String? {
        if (bodyStr.isBlank()) return null
        return try {
            var redirectUri: String? = null
            var websocketUrl: String? = null
            JsonReader.of(Buffer().writeUtf8(bodyStr)).use { reader ->
                if (reader.peek() != JsonReader.Token.BEGIN_OBJECT) return null
                reader.beginObject()
                while (reader.hasNext()) {
                    when (reader.nextName()) {
                        "data" -> {
                            if (reader.peek() == JsonReader.Token.BEGIN_OBJECT) {
                                reader.beginObject()
                                while (reader.hasNext()) {
                                    when (reader.nextName()) {
                                        "authorized_redirect_uri" -> {
                                            redirectUri = if (reader.peek() == JsonReader.Token.STRING) {
                                                reader.nextString().takeIf { it.isNotBlank() }
                                            } else {
                                                reader.skipValue(); null
                                            }
                                        }
                                        "websocket_url" -> {
                                            websocketUrl = if (reader.peek() == JsonReader.Token.STRING) {
                                                reader.nextString().takeIf { it.isNotBlank() }
                                            } else {
                                                reader.skipValue(); null
                                            }
                                        }
                                        else -> reader.skipValue()
                                    }
                                }
                                reader.endObject()
                            } else {
                                reader.skipValue()
                            }
                        }
                        else -> reader.skipValue()
                    }
                }
                reader.endObject()
            }
            redirectUri ?: websocketUrl
        } catch (_: Exception) {
            null
        }
    }

    private fun isCurrentSocket(ws: WebSocket, listenerGeneration: Long): Boolean {
        synchronized(socketLock) {
            return !isShutdown.get() &&
                connectionGeneration.get() == listenerGeneration &&
                (activeWebSocket == null || activeWebSocket === ws)
        }
    }

    private fun openWebSocket(url: String, token: String, expectedGeneration: Long? = null) {
        var previousSocket: WebSocket? = null
        val myGeneration: Long
        synchronized(socketLock) {
            if (isShutdown.get() || !scopeJob.isActive) {
                isConnecting.set(false)
                _connectionState.value = UpstoxConnectionState.DISCONNECTED
                return
            }
            if (expectedGeneration != null && connectionGeneration.get() != expectedGeneration) {
                isConnecting.set(false)
                return
            }
            myGeneration = connectionGeneration.incrementAndGet()
            previousSocket = activeWebSocket
            activeWebSocket = null
            _connectionState.value = UpstoxConnectionState.CONNECTING
        }
        previousSocket?.close(1000, "Superseded by new connection")

        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $token")
            .build()

        val clientSocket = webSocketFactory.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(ws: WebSocket, response: Response) {
                synchronized(socketLock) {
                    if (isShutdown.get() ||
                        connectionGeneration.get() != myGeneration ||
                        (activeWebSocket != null && activeWebSocket !== ws)
                    ) {
                        return
                    }
                    if (activeWebSocket == null) {
                        activeWebSocket = ws
                    }
                    val nowMs = clock()
                    safeLogI("Upstox V3 WebSocket connected successfully.")
                    _connectionState.value = if (UpstoxCandleAggregator.isInsideNseIntradaySession(nowMs)) {
                        UpstoxConnectionState.CONNECTED
                    } else {
                        UpstoxConnectionState.MARKET_CLOSED
                    }
                    reconnectAttempt = 0
                    _reconnectAttempts.value = 0
                    isConnecting.set(false)
                    candleAggregator.onConnected(nowMs)
                    val frameSender = UpstoxControlFrameSender { jsonPayload ->
                        ws.send(jsonPayload.encodeUtf8())
                    }
                    subscriptionManager.onWebSocketOpened(frameSender)
                }
            }

            override fun onMessage(ws: WebSocket, bytes: ByteString) {
                if (!isCurrentSocket(ws, myGeneration)) return
                processBinaryProtobufMessage(bytes)
            }

            override fun onMessage(ws: WebSocket, text: String) {
                if (!isCurrentSocket(ws, myGeneration)) return
                processJsonMessage(text)
            }

            override fun onClosed(ws: WebSocket, code: Int, reason: String) {
                synchronized(socketLock) {
                    if (isShutdown.get() ||
                        connectionGeneration.get() != myGeneration ||
                        (activeWebSocket != null && activeWebSocket !== ws)
                    ) {
                        return
                    }
                    if (activeWebSocket === ws) {
                        activeWebSocket = null
                    }
                    val nowMs = clock()
                    safeLogW("Upstox V3 WebSocket closed: code=$code, reason=$reason")
                    _connectionState.value = UpstoxConnectionState.DISCONNECTED
                    isConnecting.set(false)
                    subscriptionManager.onWebSocketClosed()
                    candleAggregator.onDisconnected(nowMs)
                    scheduleReconnect()
                }
            }

            override fun onFailure(ws: WebSocket, t: Throwable, response: Response?) {
                synchronized(socketLock) {
                    if (isShutdown.get() ||
                        connectionGeneration.get() != myGeneration ||
                        (activeWebSocket != null && activeWebSocket !== ws)
                    ) {
                        return
                    }
                    if (activeWebSocket === ws) {
                        activeWebSocket = null
                    }
                    val nowMs = clock()
                    val httpCode = response?.code ?: -1
                    safeLogE("Upstox V3 WebSocket failure (${t::class.java.simpleName}, HTTP $httpCode)")
                    _lastConnectionError.value = "${t.javaClass.simpleName} (HTTP $httpCode): ${t.message?.take(80)}"
                    val isUnauthorized = httpCode == 401 || httpCode == 403
                    _connectionState.value = if (isUnauthorized) {
                        UpstoxConnectionState.UNAUTHORIZED
                    } else {
                        UpstoxConnectionState.DISCONNECTED
                    }
                    isConnecting.set(false)
                    subscriptionManager.onWebSocketClosed()
                    candleAggregator.onDisconnected(nowMs)
                    if (!isUnauthorized) {
                        scheduleReconnect()
                    }
                }
            }
        })

        var shouldCloseOrphan = false
        synchronized(socketLock) {
            if (!isShutdown.get() && connectionGeneration.get() == myGeneration) {
                activeWebSocket = clientSocket
            } else {
                shouldCloseOrphan = true
            }
        }
        if (shouldCloseOrphan) {
            clientSocket.close(1000, "Stale or shut down WebSocket")
        }
    }

    private fun processBinaryProtobufMessage(byteString: ByteString) {
        processBinaryBytes(byteString.toByteArray(), clock())
    }

    /**
     * Decodes a MarketDataFeedV3 binary protobuf message and ingests validated ticks into
     * per-instrument freshness tracking, [_latestTicks], and selective [candleAggregator].
     */
    fun processBinaryBytes(bytes: ByteArray, nowMs: Long = clock()) {
        try {
            val ticks = UpstoxProtobufDecoder.decodeFeedResponse(bytes)
            if (ticks.isEmpty()) return
            ingestDecodedTicks(ticks, nowMs)
        } catch (e: Exception) {
            safeLogW("Failed to decode binary protobuf tick: ${e.message}")
        }
    }

    private fun processJsonMessage(text: String) {
        try {
            val nowMs = clock()
            val json = JSONObject(text)
            val type = json.optString("type")

            if (type == "market_info") {
                val status = json.optString("status", "").lowercase()
                if (status.contains("close")) {
                    _connectionState.value = UpstoxConnectionState.MARKET_CLOSED
                    candleAggregator.finalizeDueCandles(nowMs)
                }
                return
            }

            if (type == "live_feed" || json.has("feeds")) {
                val feeds = json.optJSONObject("feeds") ?: return
                val feedTs = json.optLong("current_ts", json.optLong("currentTs", 0L))
                val parsedTicks = mutableListOf<UpstoxTick>()
                val keys = feeds.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val obj = feeds.optJSONObject(key) ?: continue
                    val ltp = obj.optDouble("ltp", 0.0)
                    val vol = obj.optLong("volume", 0L)
                    // Never fabricate System.currentTimeMillis() when timestamp is absent
                    val ts = obj.optLong("timestamp", obj.optLong("ltt", feedTs))
                    parsedTicks.add(
                        UpstoxTick(
                            instrumentKey = key,
                            ltp = ltp,
                            volume = vol,
                            timestampEpochMs = ts
                        )
                    )
                }
                if (parsedTicks.isNotEmpty()) {
                    ingestDecodedTicks(parsedTicks, nowMs)
                }
            }
        } catch (e: Exception) {
            safeLogW("Failed to parse JSON WS message: ${e.message}")
        }
    }

    /**
     * Validates decoded ticks, guards against invalid LTP, missing/future timestamps,
     * duplicate/out-of-order ticks, updates per-instrument freshness & [UpstoxConnectionState],
     * and forwards ticks to [candleAggregator] ONLY for candle-enabled instruments.
     */
    fun ingestDecodedTicks(ticks: List<UpstoxTick>, nowMs: Long = clock()) {
        if (isShutdown.get() || ticks.isEmpty()) return
        var acceptedAnyLive = false
        var sawMarketClosedTick = false
        var newestAcceptedTickTs = _lastTickTimestampMs.value
        var acceptedIncrement = 0L

        for (tick in ticks) {
            if (!tick.ltp.isFinite() || tick.ltp <= 0.0) continue
            if (tick.timestampEpochMs < UpstoxCandleAggregator.MIN_VALID_EPOCH_MS) continue
            if (tick.timestampEpochMs > nowMs + UpstoxCandleAggregator.DEFAULT_MAX_FUTURE_SKEW_MS) continue

            val existing = liveTicksCache[tick.instrumentKey]
            if (existing != null) {
                if (tick.timestampEpochMs < existing.timestampEpochMs) continue
                if (tick.timestampEpochMs == existing.timestampEpochMs &&
                    tick.ltp == existing.ltp &&
                    tick.volume == existing.volume
                ) {
                    continue
                }
            }

            val candleEnabled = candleAggregator.isCandleEnabled(tick.instrumentKey)
            val insideMarketHours = UpstoxCandleAggregator.isInsideNseIntradaySession(tick.timestampEpochMs)

            if (insideMarketHours) {
                if (candleEnabled) {
                    val aggResult = candleAggregator.onTick(tick, nowMs)
                    if (!aggResult.accepted) continue
                }
                liveTicksCache[tick.instrumentKey] = tick
                perInstrumentTickTimestamps[tick.instrumentKey] = tick.timestampEpochMs
                acceptedIncrement += 1L
                newestAcceptedTickTs = maxOf(newestAcceptedTickTs, tick.timestampEpochMs)
                if ((nowMs - tick.timestampEpochMs) <= tickStaleThresholdMs) {
                    acceptedAnyLive = true
                }
            } else {
                if (candleEnabled) {
                    candleAggregator.onTick(tick, nowMs)
                }
                liveTicksCache[tick.instrumentKey] = tick
                perInstrumentTickTimestamps[tick.instrumentKey] = tick.timestampEpochMs
                acceptedIncrement += 1L
                newestAcceptedTickTs = maxOf(newestAcceptedTickTs, tick.timestampEpochMs)
                sawMarketClosedTick = true
            }
        }

        if (acceptedIncrement > 0L) {
            _latestTicks.value = HashMap(liveTicksCache)
            _perInstrumentLastTickMs.value = HashMap(perInstrumentTickTimestamps)
            _decodedTickCount.value = _decodedTickCount.value + acceptedIncrement
            _lastTickTimestampMs.value = newestAcceptedTickTs
            _lastConnectionError.value = null // clear transient error upon valid tick ingestion
        }

        when {
            acceptedAnyLive -> _connectionState.value = UpstoxConnectionState.LIVE
            sawMarketClosedTick && !UpstoxCandleAggregator.isInsideNseIntradaySession(nowMs) ->
                _connectionState.value = UpstoxConnectionState.MARKET_CLOSED
            _lastTickTimestampMs.value > 0L && (nowMs - _lastTickTimestampMs.value) > tickStaleThresholdMs &&
                UpstoxCandleAggregator.isInsideNseIntradaySession(nowMs) ->
                _connectionState.value = UpstoxConnectionState.STALE
        }
    }

    /**
     * Returns the last genuine tick timestamp for a specific [instrumentKey] (0L if none received).
     */
    fun getInstrumentLastTickMs(instrumentKey: String): Long {
        return perInstrumentTickTimestamps[instrumentKey] ?: 0L
    }

    /**
     * Returns per-instrument tick age in milliseconds, or null if that instrument never received a tick.
     */
    fun getInstrumentTickAgeMs(instrumentKey: String, nowMs: Long = clock()): Long? {
        val last = perInstrumentTickTimestamps[instrumentKey] ?: return null
        if (last <= 0L) return null
        return (nowMs - last).coerceAtLeast(0L)
    }

    /**
     * Evaluates freshness strictly for [instrumentKey] using ITS OWN last tick timestamp.
     * A quiet instrument is NEVER marked LIVE simply because another instrument is receiving ticks.
     */
    fun getInstrumentDataStatus(
        instrumentKey: String,
        appSymbol: String,
        nowMs: Long = clock()
    ): DataStatus {
        val sessionOpen = UpstoxCandleAggregator.isInsideNseIntradaySession(nowMs)
        if (!sessionOpen) {
            return MarketSessionEngine.sanitizeStatusForSymbol(appSymbol, DataStatus.EOD, nowMs)
        }
        val conn = _connectionState.value
        if (conn == UpstoxConnectionState.DISCONNECTED ||
            conn == UpstoxConnectionState.CONNECTING ||
            conn == UpstoxConnectionState.AUTHENTICATING ||
            conn == UpstoxConnectionState.UNAUTHORIZED ||
            conn == UpstoxConnectionState.ERROR
        ) {
            return DataStatus.UNAVAILABLE
        }
        val instLastMs = perInstrumentTickTimestamps[instrumentKey] ?: 0L
        if (instLastMs <= 0L) {
            return DataStatus.UNAVAILABLE
        }
        val ageMs = (nowMs - instLastMs).coerceAtLeast(0L)
        val rawStatus = if (ageMs <= tickStaleThresholdMs) DataStatus.LIVE else DataStatus.DELAYED
        return MarketSessionEngine.sanitizeStatusForSymbol(appSymbol, rawStatus, nowMs)
    }

    /**
     * Evaluates WebSocket tick staleness and market session state transitions (e.g. LIVE -> STALE or MARKET_CLOSED)
     * and closes any completed candle buckets whose end boundary has elapsed.
     */
    fun refreshFreshnessState(nowMs: Long = clock()) {
        if (isShutdown.get()) return
        candleAggregator.finalizeDueCandles(nowMs)
        val state = _connectionState.value
        val lastTick = _lastTickTimestampMs.value
        val sessionOpen = UpstoxCandleAggregator.isInsideNseIntradaySession(nowMs)

        if (!sessionOpen) {
            if (state == UpstoxConnectionState.CONNECTED ||
                state == UpstoxConnectionState.LIVE ||
                state == UpstoxConnectionState.STALE
            ) {
                _connectionState.value = UpstoxConnectionState.MARKET_CLOSED
            }
            return
        }

        if (state == UpstoxConnectionState.LIVE &&
            lastTick > 0L &&
            (nowMs - lastTick) > tickStaleThresholdMs
        ) {
            _connectionState.value = UpstoxConnectionState.STALE
        } else if (state == UpstoxConnectionState.MARKET_CLOSED && activeWebSocket != null) {
            _connectionState.value = if (lastTick > 0L && (nowMs - lastTick) <= tickStaleThresholdMs) {
                UpstoxConnectionState.LIVE
            } else {
                UpstoxConnectionState.CONNECTED
            }
        }
    }

    fun getTickAgeSeconds(nowMs: Long = clock()): Long? {
        val last = _lastTickTimestampMs.value
        if (last <= 0L) return null
        return ((nowMs - last) / 1000L).coerceAtLeast(0L)
    }

    private fun scheduleReconnect() {
        if (isShutdown.get() || !scopeJob.isActive || reconnectJob?.isActive == true || !isConfigured()) return
        reconnectAttempt++
        _reconnectAttempts.value = reconnectAttempt
        val delayMs = when (reconnectAttempt) {
            1 -> 3_000L
            2 -> 7_000L
            3 -> 15_000L
            else -> 30_000L
        }
        safeLogI("Scheduling Upstox WebSocket reconnect attempt #$reconnectAttempt in ${delayMs}ms")
        reconnectJob = scope.launch {
            delay(delayMs)
            if (isShutdown.get() || !scopeJob.isActive) return@launch
            connect()
        }
    }

    fun reconnect() {
        if (isShutdown.get() || !scopeJob.isActive) return
        disconnect()
        connect()
    }

    fun disconnect() {
        disconnectInternal(isShuttingDown = false, wipeSessionState = false)
    }

    fun disconnectAndClearSession() {
        disconnectInternal(isShuttingDown = false, wipeSessionState = true)
    }

    private fun disconnectInternal(isShuttingDown: Boolean, wipeSessionState: Boolean = false) {
        val nowMs = clock()
        var socketToClose: WebSocket?
        val authCallToCancel = activeAuthCall.getAndSet(null)
        synchronized(socketLock) {
            connectionGeneration.incrementAndGet()
            reconnectJob?.cancel()
            reconnectJob = null
            connectJob?.cancel()
            connectJob = null
            socketToClose = activeWebSocket
            activeWebSocket = null
            _connectionState.value = UpstoxConnectionState.DISCONNECTED
            isConnecting.set(false)
            reconnectAttempt = 0
            _reconnectAttempts.value = 0
        }
        authCallToCancel?.cancel()
        socketToClose?.close(1000, if (isShuttingDown) "Client shut down" else "Client disconnecting")
        subscriptionManager.onWebSocketClosed()
        candleAggregator.onDisconnected(nowMs)
        if (isShuttingDown || wipeSessionState || !isConfigured()) {
            liveTicksCache.clear()
            perInstrumentTickTimestamps.clear()
            _latestTicks.value = emptyMap()
            _perInstrumentLastTickMs.value = emptyMap()
            _lastTickTimestampMs.value = 0L
            _decodedTickCount.value = 0L
            _lastConnectionError.value = null
            candleAggregator.reset()
        }
    }

    private fun safeLogD(msg: String) {
        try { Log.d(TAG, msg) } catch (_: Throwable) {}
    }

    private fun safeLogI(msg: String) {
        try { Log.i(TAG, msg) } catch (_: Throwable) {}
    }

    private fun safeLogW(msg: String) {
        try { Log.w(TAG, msg) } catch (_: Throwable) {}
    }

    private fun safeLogE(msg: String) {
        try { Log.e(TAG, msg) } catch (_: Throwable) {}
    }

    companion object {
        private const val TAG = "UpstoxV3Client"
    }
}
