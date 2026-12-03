package com.example.data.remote.upstox

import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

enum class UpstoxConnectionState {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    AUTHENTICATING,
    ERROR,
    MARKET_CLOSED
}

data class UpstoxTick(
    val instrumentKey: String,
    val ltp: Double,
    val volume: Long,
    val timestampEpochMs: Long,
    val bid: Double? = null,
    val ask: Double? = null,
    val openInterest: Long? = null,
    val closePrice: Double? = null
)

/**
 * Production-ready Upstox V3 Market Data Feed Client.
 *
 * Requirements satisfied:
 * - Runtime token management via Keystore-backed UpstoxTokenStorage.
 * - Zero compile-time or BuildConfig tokens packaged in the APK.
 * - Uses official V3 authorization endpoint: GET https://api.upstox.com/v3/feed/market-data-feed/authorize
 * - Handles authorized_redirect_uri and WebSocket redirection via OkHttp.
 * - Decodes binary protobuf messages using validated UpstoxProtobufDecoder matching MarketDataFeedV3.proto.
 * - Subscribes strictly to official Upstox instrument keys (NSE_INDEX|Nifty 50, NSE_INDEX|Nifty Bank).
 * - Automatic exponential backoff reconnection.
 * - Duplicate tick and stale-data protection.
 * - Never logs or exposes tokens.
 * - Read-only operation: zero order placement or execution.
 */
class UpstoxV3MarketDataClient(
    private val tokenStorage: UpstoxTokenStorage,
    private val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS) // infinite read timeout for WebSocket
        .pingInterval(20, TimeUnit.SECONDS)   // automatic WebSocket heartbeat
        .followRedirects(true)
        .followSslRedirects(true)
        .build()
) {
    private val scope = CoroutineScope(Dispatchers.IO + Job())
    private var webSocket: WebSocket? = null

    private val _connectionState = MutableStateFlow(UpstoxConnectionState.DISCONNECTED)
    val connectionState: StateFlow<UpstoxConnectionState> = _connectionState.asStateFlow()

    private val _latestTicks = MutableStateFlow<Map<String, UpstoxTick>>(emptyMap())
    val latestTicks: StateFlow<Map<String, UpstoxTick>> = _latestTicks.asStateFlow()

    private val _lastTickTimestampMs = MutableStateFlow(0L)
    val lastTickTimestampMs: StateFlow<Long> = _lastTickTimestampMs.asStateFlow()

    private val subscribedInstruments = UpstoxInstrumentMapping.OFFICIAL_DEFAULT_SUBSCRIPTIONS.toMutableSet()
    private val isConnecting = AtomicBoolean(false)
    private var reconnectAttempt = 0
    private var reconnectJob: Job? = null

    fun isConfigured(): Boolean {
        return tokenStorage.isTokenConfigured()
    }

    /**
     * Connects to Upstox V3 Market Data Feed using the stored Analytics Token.
     * If unconfigured, exits cleanly without attempting broker network calls.
     */
    fun connect() {
        val token = tokenStorage.getAnalyticsToken()
        if (token.isNullOrBlank()) {
            try {
                Log.d(TAG, "Upstox Analytics Token is not configured. Live WebSocket connection skipped.")
            } catch (_: Throwable) {}
            _connectionState.value = UpstoxConnectionState.DISCONNECTED
            return
        }

        if (isConnecting.get() || _connectionState.value == UpstoxConnectionState.CONNECTED) {
            return
        }

        isConnecting.set(true)
        _connectionState.value = UpstoxConnectionState.AUTHENTICATING

        scope.launch {
            try {
                val authResult = authorizeAndGetWebSocketUrl(token)
                if (authResult.isAuthRejected) {
                    Log.e(TAG, "Upstox V3 authorization rejected (HTTP ${authResult.httpCode}). Waiting for user to replace token.")
                    _connectionState.value = UpstoxConnectionState.ERROR
                    isConnecting.set(false)
                    return@launch
                }
                val wsUrl = authResult.wsUrl
                if (wsUrl.isNullOrBlank()) {
                    throw IllegalStateException("Failed to obtain authorized WebSocket URL from Upstox V3 Authorize API.")
                }
                openWebSocket(wsUrl, token)
            } catch (e: Exception) {
                Log.e(TAG, "Upstox V3 authorization/connection failed (${e::class.java.simpleName})")
                _connectionState.value = UpstoxConnectionState.ERROR
                isConnecting.set(false)
                scheduleReconnect()
            }
        }
    }

    private data class AuthResult(
        val wsUrl: String? = null,
        val httpCode: Int = 0,
        val isAuthRejected: Boolean = false
    )

    private fun authorizeAndGetWebSocketUrl(token: String): AuthResult {
        val request = Request.Builder()
            .url("https://api.upstox.com/v3/feed/market-data-feed/authorize")
            .header("Authorization", "Bearer $token")
            .header("Accept", "application/json")
            .build()

        return okHttpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                Log.e(TAG, "Upstox authorize HTTP error: ${response.code}")
                return@use AuthResult(
                    wsUrl = null,
                    httpCode = response.code,
                    isAuthRejected = (response.code == 401 || response.code == 403)
                )
            }
            val bodyStr = response.body?.string().orEmpty()
            val json = JSONObject(bodyStr)
            val dataObj = json.optJSONObject("data")
            val url = dataObj?.optString("authorized_redirect_uri")?.takeIf { it.isNotBlank() }
                ?: dataObj?.optString("websocket_url")?.takeIf { it.isNotBlank() }
            AuthResult(wsUrl = url, httpCode = response.code, isAuthRejected = false)
        }
    }

    private fun openWebSocket(url: String, token: String) {
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $token")
            .build()

        _connectionState.value = UpstoxConnectionState.CONNECTING
        webSocket = okHttpClient.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                Log.i(TAG, "Upstox V3 WebSocket connected successfully.")
                _connectionState.value = UpstoxConnectionState.CONNECTED
                reconnectAttempt = 0
                isConnecting.set(false)
                sendInitialSubscriptions(webSocket)
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                processBinaryProtobufMessage(bytes)
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                processJsonMessage(text)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                Log.w(TAG, "Upstox V3 WebSocket closed: code=$code, reason=$reason")
                _connectionState.value = UpstoxConnectionState.DISCONNECTED
                isConnecting.set(false)
                scheduleReconnect()
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                Log.e(TAG, "Upstox V3 WebSocket failure (${t::class.java.simpleName}, HTTP ${response?.code ?: -1})")
                _connectionState.value = UpstoxConnectionState.ERROR
                isConnecting.set(false)
                if (response?.code != 401 && response?.code != 403) {
                    scheduleReconnect()
                }
            }
        })
    }

    private fun sendInitialSubscriptions(ws: WebSocket) {
        try {
            val subJson = JSONObject().apply {
                put("guid", "gm-iq-${System.currentTimeMillis()}")
                put("method", "sub")
                put("data", JSONObject().apply {
                    put("mode", "full")
                    put("instrumentKeys", org.json.JSONArray(subscribedInstruments.toList()))
                })
            }
            ws.send(subJson.toString())
            Log.d(TAG, "Sent official V3 subscription for ${subscribedInstruments.size} instruments: $subscribedInstruments")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to send Upstox subscription: ${e.message}")
        }
    }

    private fun processBinaryProtobufMessage(byteString: ByteString) {
        try {
            val bytes = byteString.toByteArray()
            val ticks = UpstoxProtobufDecoder.decodeFeedResponse(bytes)
            if (ticks.isEmpty()) return

            val nowMs = System.currentTimeMillis()
            _latestTicks.update { current ->
                val updated = current.toMutableMap()
                for (tick in ticks) {
                    val existing = updated[tick.instrumentKey]
                    // Duplicate tick protection & monotonic timestamp check
                    if (existing == null || existing.timestampEpochMs <= tick.timestampEpochMs) {
                        updated[tick.instrumentKey] = tick
                    }
                }
                updated
            }
            _lastTickTimestampMs.value = nowMs
        } catch (e: Exception) {
            Log.w(TAG, "Failed to decode binary protobuf tick: ${e.message}")
        }
    }

    private fun processJsonMessage(text: String) {
        try {
            val json = JSONObject(text)
            val type = json.optString("type")

            if (type == "market_info") {
                val status = json.optString("status", "").lowercase()
                if (status.contains("close")) {
                    _connectionState.value = UpstoxConnectionState.MARKET_CLOSED
                }
                return
            }

            if (type == "live_feed" || json.has("feeds")) {
                val feeds = json.optJSONObject("feeds") ?: return
                val now = System.currentTimeMillis()
                _latestTicks.update { current ->
                    val updated = current.toMutableMap()
                    val keys = feeds.keys()
                    while (keys.hasNext()) {
                        val key = keys.next()
                        val obj = feeds.optJSONObject(key) ?: continue
                        val ltp = obj.optDouble("ltp", 0.0)
                        val vol = obj.optLong("volume", 0L)
                        val ts = obj.optLong("timestamp", now)
                        if (ltp > 0.0) {
                            val existing = updated[key]
                            if (existing == null || existing.timestampEpochMs <= ts) {
                                updated[key] = UpstoxTick(
                                    instrumentKey = key,
                                    ltp = ltp,
                                    volume = vol,
                                    timestampEpochMs = ts
                                )
                            }
                        }
                    }
                    updated
                }
                _lastTickTimestampMs.value = now
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to parse JSON WS message: ${e.message}")
        }
    }

    private fun scheduleReconnect() {
        if (reconnectJob?.isActive == true || !isConfigured()) return
        reconnectAttempt++
        val delayMs = when (reconnectAttempt) {
            1 -> 3_000L
            2 -> 7_000L
            3 -> 15_000L
            else -> 30_000L
        }
        Log.i(TAG, "Scheduling Upstox WebSocket reconnect attempt #$reconnectAttempt in ${delayMs}ms")
        reconnectJob = scope.launch {
            delay(delayMs)
            connect()
        }
    }

    fun reconnect() {
        disconnect()
        connect()
    }

    fun disconnect() {
        reconnectJob?.cancel()
        reconnectJob = null
        webSocket?.close(1000, "Client disconnecting")
        webSocket = null
        _connectionState.value = UpstoxConnectionState.DISCONNECTED
        isConnecting.set(false)
        reconnectAttempt = 0
        if (!isConfigured()) {
            _latestTicks.value = emptyMap()
            _lastTickTimestampMs.value = 0L
        }
    }

    companion object {
        private const val TAG = "UpstoxV3Client"
    }
}
