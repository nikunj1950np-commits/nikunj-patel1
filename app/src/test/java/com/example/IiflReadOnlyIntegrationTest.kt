package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import com.example.data.remote.iifl.IiflBackendApiService
import com.example.data.remote.iifl.IiflBackendSettings
import com.example.data.remote.iifl.IiflBackendUrlValidation
import com.example.data.remote.iifl.IiflBackendUrlValidator
import com.example.data.remote.iifl.IiflConnectionState
import com.example.data.remote.iifl.IiflExchangeSegment
import com.example.data.remote.iifl.IiflInstrumentRef
import com.example.data.remote.iifl.IiflIntegrationTelemetry
import com.example.data.remote.IiflReadOnlyBackendAdapter
import com.example.data.remote.iifl.IiflReadOnlyMarketDataProvider
import com.example.data.remote.iifl.IiflReadOnlyRepository
import com.example.data.remote.iifl.IiflResult
import com.example.data.remote.iifl.InMemoryIiflBackendSettingsStore
import com.example.domain.model.ChartTimeframe
import com.example.ui.screens.WatchlistAndSettingsScreen
import com.example.ui.theme.IndiaUsWatchTheme
import com.example.ui.viewmodel.AsyncPanelState
import com.example.ui.viewmodel.TerminalUiState
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class IiflReadOnlyIntegrationTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun urlValidator_rejectsDirectIiflDomainsAndCleartextRemoteHttp_andNormalizesHttps() {
        assertTrue(IiflBackendUrlValidator.validate("") is IiflBackendUrlValidation.Unconfigured)

        val directCapital = IiflBackendUrlValidator.validate("https://api.iiflcapital.com/v1")
        assertTrue(directCapital is IiflBackendUrlValidation.Invalid)

        val directXts = IiflBackendUrlValidator.validate("https://ttblaze.iifl.com")
        assertTrue(directXts is IiflBackendUrlValidation.Invalid)

        val cleartextRemote = IiflBackendUrlValidator.validate("http://my-vps.example.com", allowDebugLocalHttp = true)
        assertTrue(cleartextRemote is IiflBackendUrlValidation.Invalid)

        val embeddedCreds = IiflBackendUrlValidator.validate("https://user:secret@proxy.example.com")
        assertTrue(embeddedCreds is IiflBackendUrlValidation.Invalid)

        val valid = IiflBackendUrlValidator.validate("https://iifl-proxy.example.com/gw")
        assertTrue(valid is IiflBackendUrlValidation.Valid)
        assertEquals("https://iifl-proxy.example.com/gw/", (valid as IiflBackendUrlValidation.Valid).normalizedBaseUrl)
    }

    @Test
    fun readOnlyPolicyGuard_neverExposesOrdersOrSecretsInApiServiceOrAdapter() {
        val adapter = IiflReadOnlyBackendAdapter()
        assertFalse(adapter.capabilities.ordersSupported)

        val methodNames = IiflBackendApiService::class.java.declaredMethods.map { it.name.lowercase() }
        val forbidden = listOf("order", "place", "modify", "cancel", "trade", "margin", "login", "secret", "checksum")
        methodNames.forEach { name ->
            assertTrue(
                "Method '$name' violates read-only no-order/no-auth-secret policy",
                forbidden.none { kw -> name.contains(kw) }
            )
        }
    }

    @Test
    fun repository_parsesAllFiveReadOnlyIiflEndpoints_andDoesNotSendSecrets() = runBlocking {
        val seenHeaders = mutableMapOf<String, String?>()
        val fakeClient = createInterceptedClient { req ->
            seenHeaders["Authorization"] = req.header("Authorization")
            seenHeaders["X-Client-Mode"] = req.header("X-Client-Mode")
            val path = req.url.encodedPath
            when {
                path.endsWith("/api/v1/iifl/health") -> jsonResponse(
                    req, 200,
                    """{"status":"OK","mode":"READ_ONLY","iiflSessionActive":true,"ordersDisabled":true,"serverTimeEpochMs":1764240000000}"""
                )
                path.endsWith("/api/v1/iifl/contractfiles/NSEEQ") -> csvResponse(
                    req, 200,
                    "exchangeSegment,exchangeInstrumentID,tradingSymbol,companyName,series,lotSize,tickSize,isin\n" +
                        "NSEEQ,2885,RELIANCE-EQ,Reliance Industries Ltd,EQ,1,0.05,INE002A01018\n"
                )
                path.endsWith("/api/v1/iifl/marketquotes") -> jsonResponse(
                    req, 200,
                    """{"type":"success","code":200,"serverTimestampEpochMs":1764240100000,"data":[{"exchangeSegment":"NSEEQ","exchangeInstrumentID":"2885","tradingSymbol":"RELIANCE-EQ","lastTradedPrice":2950.5,"volume":1250000,"openPrice":2920.0,"highPrice":2962.0,"lowPrice":2915.0,"closePrice":2930.0,"netChange":20.5,"percentChange":0.70}]}"""
                )
                path.endsWith("/api/v1/iifl/historicaldata") -> jsonResponse(
                    req, 200,
                    """{"type":"success","code":200,"serverTimestampEpochMs":1764240200000,"data":{"candles":[["2026-11-28T09:15:00",2920.0,2935.0,2918.0,2930.0,45000],["2026-11-28T09:30:00",2930.0,2955.0,2928.0,2950.5,62000]]}}"""
                )
                path.endsWith("/api/v1/iifl/marketdepth") -> jsonResponse(
                    req, 200,
                    """{"type":"success","code":200,"serverTimestampEpochMs":1764240300000,"data":{"exchangeSegment":"NSEEQ","exchangeInstrumentID":"2885","tradingSymbol":"RELIANCE-EQ","totalBuyQuantity":5400,"totalSellQuantity":4100,"bids":[{"price":2950.45,"quantity":400,"numberOfOrders":3}],"asks":[{"price":2950.55,"quantity":250,"numberOfOrders":2}]}}"""
                )
                path.endsWith("/api/v1/iifl/openinterest") -> jsonResponse(
                    req, 200,
                    """{"type":"success","code":200,"serverTimestampEpochMs":1764240400000,"data":[{"exchangeSegment":"NSEFO","exchangeInstrumentID":"54321","tradingSymbol":"RELIANCE26NOV3000CE","expiryDate":"2026-11-26","strikePrice":3000.0,"optionType":"CE","openInterest":1850000,"changeInOpenInterest":125000,"previousOpenInterest":1725000,"volume":920000}]}"""
                )
                else -> jsonResponse(req, 404, """{"message":"Not found"}""")
            }
        }

        val store = InMemoryIiflBackendSettingsStore(
            IiflBackendSettings(
                backendBaseUrl = "https://private-iifl-proxy.example.com/",
                useIiflFeedWhenConfigured = true
            )
        )
        val repo = IiflReadOnlyRepository(settingsStore = store, baseOkHttpClient = fakeClient)
        kotlinx.coroutines.delay(50L)

        val health = repo.testBackendConnection()
        assertTrue(health is IiflResult.Success)
        assertNull("Android must NEVER send Authorization token to IIFL directly", seenHeaders["Authorization"])
        assertEquals("READ_ONLY", seenHeaders["X-Client-Mode"])

        val contracts = repo.fetchInstrumentMaster(IiflExchangeSegment.NSE_EQUITY)
        assertTrue(contracts is IiflResult.Success)
        assertEquals("2885", repo.resolveInstrumentForAppSymbol("RELIANCE.NS")?.exchangeInstrumentId)

        val quotes = repo.fetchMarketQuotes(listOf(IiflInstrumentRef("NSEEQ", "2885", "RELIANCE-EQ")))
        assertTrue(quotes is IiflResult.Success)
        assertEquals(2950.5, (quotes as IiflResult.Success).data.first().lastTradedPrice, 0.001)

        val hist = repo.fetchHistoricalData("NSEEQ", "2885", "15m", "2026-11-27", "2026-11-28")
        assertTrue(hist is IiflResult.Success)
        assertEquals(2, (hist as IiflResult.Success).data.bars.size)

        val depth = repo.fetchMarketDepth("NSEEQ", "2885", "RELIANCE-EQ")
        assertTrue(depth is IiflResult.Success)
        assertEquals(2950.45, (depth as IiflResult.Success).data.bids.first().price, 0.001)

        val oi = repo.fetchOpenInterest(listOf(IiflInstrumentRef("NSEFO", "54321", "RELIANCE26NOV3000CE")))
        assertTrue(oi is IiflResult.Success)
        assertEquals(1850000L, (oi as IiflResult.Success).data.first().openInterest)
        assertEquals(125000L, oi.data.first().changeInOpenInterest)

        val adapter = IiflReadOnlyMarketDataProvider(repo)
        val bars = adapter.fetchStockTimeframeBars("RELIANCE.NS", ChartTimeframe.M15)
        assertEquals("IIFL (NSEEQ)", bars?.exchangeName)
        assertEquals(IiflConnectionState.CONNECTED, repo.telemetry.value.connectionState)
    }

    @Test
    fun repository_surfacesAuthExpiredErrorWithoutReturningDummyPrices() = runBlocking {
        val fakeClient = createInterceptedClient { req ->
            jsonResponse(req, 401, """{"message":"Server IIFL session token expired"}""")
        }
        val store = InMemoryIiflBackendSettingsStore(
            IiflBackendSettings(
                backendBaseUrl = "https://private-iifl-proxy.example.com/",
                useIiflFeedWhenConfigured = true
            )
        )
        val repo = IiflReadOnlyRepository(settingsStore = store, baseOkHttpClient = fakeClient)
        kotlinx.coroutines.delay(50L)

        val quoteRes = repo.fetchMarketQuotes(listOf(IiflInstrumentRef("NSEEQ", "2885", "RELIANCE-EQ")))
        assertTrue(quoteRes is IiflResult.Error)
        assertTrue((quoteRes as IiflResult.Error).isAuthExpired)
        assertEquals(IiflConnectionState.AUTH_EXPIRED, repo.telemetry.value.connectionState)
        assertTrue(repo.telemetry.value.lastErrorMessage?.contains("expired", ignoreCase = true) == true)
    }

    @Test
    fun settingsScreen_displaysIiflBackendStatusTimestampAndApiErrors() {
        val tele = IiflIntegrationTelemetry(
            connectionState = IiflConnectionState.ERROR,
            backendBaseUrl = "https://private-iifl-proxy.example.com/",
            useIiflFeedWhenConfigured = true,
            lastUpdatedEpochMs = 1764240000000L,
            lastErrorMessage = "HTTP 502 reaching upstream IIFL",
            loadedContractCount = 120
        )
        composeRule.setContent {
            IndiaUsWatchTheme {
                WatchlistAndSettingsScreen(
                    state = TerminalUiState(iiflTelemetry = tele),
                    watchlistState = AsyncPanelState.Idle,
                    savedReportsState = AsyncPanelState.Idle,
                    isSignedIn = false,
                    userEmail = null,
                    onAddWatchlistSymbol = { _, _, _, _, _, _ -> },
                    onUpdateWatchlistItem = { _, _, _, _, _ -> },
                    onRemoveWatchlistItem = {},
                    onDeleteSavedReport = {},
                    onToggleLanguage = {},
                    onUpdateAlertSettings = { _, _ -> },
                    onSendTestAlert = {},
                    onSignInSuccess = {},
                    onSignOut = {},
                    iiflSettings = IiflBackendSettings("https://private-iifl-proxy.example.com/", true)
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings_list").performScrollToNode(hasTestTag("iifl_backend_config_card"))
        composeRule.onNodeWithTag("iifl_backend_config_card", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithTag("iifl_connection_status_label", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("iifl_last_update_label", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("iifl_error_message_label", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("API Error: HTTP 502 reaching upstream IIFL", substring = true, useUnmergedTree = true).assertIsDisplayed()
    }

    private fun createInterceptedClient(handler: (okhttp3.Request) -> Response): OkHttpClient {
        return OkHttpClient.Builder()
            .addInterceptor { chain ->
                val cleaned = chain.request().newBuilder()
                    .header("Accept", "application/json")
                    .header("X-Client-Mode", "READ_ONLY")
                    .build()
                chain.proceed(cleaned)
            }
            .addInterceptor(Interceptor { chain -> handler(chain.request()) })
            .build()
    }

    private fun jsonResponse(req: okhttp3.Request, code: Int, json: String): Response =
        Response.Builder()
            .request(req)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(if (code in 200..299) "OK" else "Error")
            .body(json.toResponseBody("application/json; charset=utf-8".toMediaType()))
            .build()

    private fun csvResponse(req: okhttp3.Request, code: Int, csv: String): Response =
        Response.Builder()
            .request(req)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message("OK")
            .body(csv.toResponseBody("text/csv; charset=utf-8".toMediaType()))
            .build()
}
