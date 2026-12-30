package com.example.data.remote.iifl

import android.util.Log
import com.example.BuildConfig
import com.example.domain.engine.MarketSessionEngine
import com.example.domain.engine.OhlcvBar
import com.example.domain.model.DataStatus
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import org.json.JSONObject
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/**
 * Secure Android client repository for the user's private IIFL read-only backend.
 *
 * Security & Compliance guarantees:
 * 1. Stores ONLY the configurable backend base URL (HTTPS enforced) and read-only toggle.
 * 2. Never holds IIFL App Key, App Secret, Client Code, checkSum, or IIFL Bearer token.
 * 3. Never calls IIFL endpoints directly from Android.
 * 4. Strictly read-only (Market Quotes, Historical Data, Market Depth, Open Interest, Contract Master).
 * 5. Never fabricates or returns dummy prices on missing configuration, timeout, or error.
 */
class IiflReadOnlyRepository(
    private val settingsStore: IiflBackendSettingsStore,
    private val baseOkHttpClient: OkHttpClient = defaultSafeOkHttpClient(),
    private val moshi: Moshi = defaultMoshi(),
    private val allowDebugLocalHttp: Boolean = BuildConfig.DEBUG
) {
    private val repoScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _settings = MutableStateFlow(IiflBackendSettings())
    val settings: StateFlow<IiflBackendSettings> = _settings.asStateFlow()

    private val _telemetry = MutableStateFlow(IiflIntegrationTelemetry())
    val telemetry: StateFlow<IiflIntegrationTelemetry> = _telemetry.asStateFlow()

    // Thread-safe in-memory index of synced Contract Master instruments:
    // Key = normalized symbol (e.g. "RELIANCE", "RELIANCE-EQ", "NIFTY")
    private val contractBySymbol = ConcurrentHashMap<String, IiflInstrumentContract>()
    private val contractBySegmentAndId = ConcurrentHashMap<String, IiflInstrumentContract>()

    @Volatile
    private var cachedRetrofitUrl: String? = null

    @Volatile
    private var cachedApiService: IiflBackendApiService? = null

    init {
        repoScope.launch {
            settingsStore.settingsFlow.collect { loaded ->
                _settings.value = loaded
                val validation = IiflBackendUrlValidator.validate(loaded.backendBaseUrl, allowDebugLocalHttp)
                _telemetry.update { current ->
                    when (validation) {
                        IiflBackendUrlValidation.Unconfigured -> current.copy(
                            connectionState = IiflConnectionState.UNCONFIGURED,
                            backendBaseUrl = "",
                            useIiflFeedWhenConfigured = false,
                            iiflSessionActiveOnServer = false,
                            lastErrorMessage = null
                        )
                        is IiflBackendUrlValidation.Invalid -> current.copy(
                            connectionState = IiflConnectionState.ERROR,
                            backendBaseUrl = loaded.backendBaseUrl,
                            useIiflFeedWhenConfigured = loaded.useIiflFeedWhenConfigured,
                            lastErrorMessage = validation.reason
                        )
                        is IiflBackendUrlValidation.Valid -> current.copy(
                            connectionState = if (current.connectionState == IiflConnectionState.UNCONFIGURED) {
                                IiflConnectionState.CHECKING
                            } else current.connectionState,
                            backendBaseUrl = validation.normalizedBaseUrl,
                            useIiflFeedWhenConfigured = loaded.useIiflFeedWhenConfigured
                        )
                    }
                }
            }
        }
    }

    fun isConfiguredAndEnabled(): Boolean {
        val current = _settings.value
        val valid = IiflBackendUrlValidator.validate(current.backendBaseUrl, allowDebugLocalHttp)
        return valid is IiflBackendUrlValidation.Valid && current.useIiflFeedWhenConfigured
    }

    fun isBackendUrlValid(): Boolean {
        return IiflBackendUrlValidator.validate(_settings.value.backendBaseUrl, allowDebugLocalHttp) is IiflBackendUrlValidation.Valid
    }

    suspend fun saveConfiguration(
        rawBaseUrl: String,
        useIiflFeedWhenConfigured: Boolean
    ): IiflBackendUrlValidation {
        val validation = IiflBackendUrlValidator.validate(rawBaseUrl, allowDebugLocalHttp)
        when (validation) {
            is IiflBackendUrlValidation.Invalid -> {
                _telemetry.update {
                    it.copy(
                        connectionState = IiflConnectionState.ERROR,
                        lastErrorMessage = validation.reason
                    )
                }
                return validation
            }
            IiflBackendUrlValidation.Unconfigured -> {
                val cleared = IiflBackendSettings(backendBaseUrl = "", useIiflFeedWhenConfigured = false)
                settingsStore.saveSettings(cleared)
                _settings.value = cleared
                cachedRetrofitUrl = null
                cachedApiService = null
                contractBySymbol.clear()
                contractBySegmentAndId.clear()
                _telemetry.update {
                    IiflIntegrationTelemetry(
                        connectionState = IiflConnectionState.UNCONFIGURED,
                        backendBaseUrl = "",
                        useIiflFeedWhenConfigured = false
                    )
                }
                return validation
            }
            is IiflBackendUrlValidation.Valid -> {
                val updated = IiflBackendSettings(
                    backendBaseUrl = validation.normalizedBaseUrl,
                    useIiflFeedWhenConfigured = useIiflFeedWhenConfigured
                )
                settingsStore.saveSettings(updated)
                _settings.value = updated
                _telemetry.update {
                    it.copy(
                        connectionState = IiflConnectionState.CHECKING,
                        backendBaseUrl = validation.normalizedBaseUrl,
                        useIiflFeedWhenConfigured = useIiflFeedWhenConfigured,
                        lastErrorMessage = null
                    )
                }
                return validation
            }
        }
    }

    suspend fun testBackendConnection(rawOverrideUrl: String? = null): IiflResult<IiflBackendHealthResponse> =
        withContext(Dispatchers.IO) {
            val targetUrl = rawOverrideUrl ?: _settings.value.backendBaseUrl
            val service = resolveServiceOrError(targetUrl, "/api/v1/iifl/health")
                ?: return@withContext unconfiguredOrErrorResult<IiflBackendHealthResponse>(targetUrl)

            _telemetry.update {
                it.copy(
                    connectionState = IiflConnectionState.CHECKING,
                    lastEndpointCalled = "/api/v1/iifl/health"
                )
            }

            try {
                val resp = service.getHealth()
                val now = System.currentTimeMillis()
                if (!resp.isSuccessful) {
                    val err = parseHttpError(resp, "/api/v1/iifl/health")
                    recordError(err, "/api/v1/iifl/health")
                    return@withContext err
                }
                val body = resp.body()
                    ?: return@withContext recordAndReturnError(
                        "Backend /api/v1/iifl/health returned an empty response.",
                        "/api/v1/iifl/health"
                    )

                val sessionActive = body.iiflSessionActive == true
                val newState = when {
                    body.status.equals("ERROR", ignoreCase = true) -> IiflConnectionState.ERROR
                    !sessionActive -> IiflConnectionState.AUTH_EXPIRED
                    else -> IiflConnectionState.CONNECTED
                }
                val msg = when {
                    !sessionActive -> body.message?.takeIf { it.isNotBlank() }
                        ?: "Backend reachable, but server-side IIFL session is not active."
                    else -> null
                }
                _telemetry.update {
                    it.copy(
                        connectionState = newState,
                        iiflSessionActiveOnServer = sessionActive,
                        lastUpdatedEpochMs = body.serverTimeEpochMs ?: now,
                        lastErrorMessage = msg,
                        lastEndpointCalled = "/api/v1/iifl/health"
                    )
                }
                IiflResult.Success(body, fetchedAtEpochMs = body.serverTimeEpochMs ?: now)
            } catch (e: IOException) {
                val errMsg = "Network error reaching IIFL backend: ${e.localizedMessage ?: "Connection failed"}"
                recordAndReturnError(errMsg, "/api/v1/iifl/health")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val errMsg = "Unexpected backend error: ${e.localizedMessage ?: e.javaClass.simpleName}"
                recordAndReturnError(errMsg, "/api/v1/iifl/health")
            }
        }

    suspend fun fetchMarketQuotes(
        instruments: List<IiflInstrumentRef>
    ): IiflResult<List<IiflMarketQuoteRecord>> = withContext(Dispatchers.IO) {
        if (instruments.isEmpty()) {
            return@withContext IiflResult.Error("No IIFL instruments specified for marketquotes.")
        }
        val endpoint = "/api/v1/iifl/marketquotes"
        val service = resolveServiceOrError(_settings.value.backendBaseUrl, endpoint)
            ?: return@withContext unconfiguredOrErrorResult(_settings.value.backendBaseUrl)

        try {
            val resp = service.fetchMarketQuotes(IiflMarketQuotesRequest(instruments))
            val now = System.currentTimeMillis()
            if (!resp.isSuccessful) {
                val err = parseHttpError(resp, endpoint)
                recordError(err, endpoint)
                return@withContext err
            }
            val env = resp.body()
                ?: return@withContext recordAndReturnError("Empty marketquotes payload from backend.", endpoint)
            if (isEnvelopeError(env.type, env.code, env.status)) {
                return@withContext recordAndReturnError(
                    env.message ?: "IIFL marketquotes returned error code ${env.code ?: "unknown"}.",
                    endpoint,
                    httpCode = env.code
                )
            }

            val ts = env.serverTimestampEpochMs ?: now
            val records = env.data.orEmpty().mapNotNull { dto ->
                val ltp = dto.lastTradedPrice ?: return@mapNotNull null
                if (!ltp.isFinite() || ltp <= 0.0) return@mapNotNull null
                val sym = dto.tradingSymbol?.takeIf { it.isNotBlank() }
                    ?: dto.exchangeInstrumentID?.takeIf { it.isNotBlank() }
                    ?: return@mapNotNull null
                val seg = dto.exchangeSegment.orEmpty().ifBlank { IiflExchangeSegment.NSE_EQUITY.wireCode }
                val instId = dto.exchangeInstrumentID.orEmpty()
                val prevClose = dto.closePrice?.takeIf { it > 0.0 }
                    ?: (dto.netChange?.let { ltp - it }?.takeIf { it > 0.0 })
                    ?: ltp
                val netChg = dto.netChange ?: (ltp - prevClose)
                val pctChg = dto.percentChange
                    ?: if (prevClose > 0.0) (netChg / prevClose) * 100.0 else 0.0
                val quoteTimeMs = parseIiflTimestampToEpochMs(dto.lastTradedTime) ?: ts
                val appSymbol = normalizeToAppSymbol(sym, seg)
                val safeStatus = MarketSessionEngine.sanitizeStatusForSymbol(
                    symbol = appSymbol,
                    rawStatus = DataStatus.LIVE,
                    nowEpochMs = now
                )
                IiflMarketQuoteRecord(
                    exchangeSegment = seg,
                    exchangeInstrumentId = instId,
                    tradingSymbol = sym,
                    lastTradedPrice = ltp,
                    previousClose = prevClose,
                    openPrice = dto.openPrice?.takeIf { it > 0.0 } ?: prevClose,
                    highPrice = dto.highPrice?.takeIf { it > 0.0 } ?: ltp,
                    lowPrice = dto.lowPrice?.takeIf { it > 0.0 } ?: ltp,
                    volume = (dto.volume ?: 0L).coerceAtLeast(0L),
                    netChange = netChg,
                    percentChange = pctChg,
                    openInterest = dto.openInterest,
                    lastTradedTimeRaw = dto.lastTradedTime,
                    lastUpdatedEpochMs = quoteTimeMs,
                    dataStatus = safeStatus
                )
            }

            if (records.isEmpty()) {
                return@withContext recordAndReturnError(
                    env.message?.takeIf { it.isNotBlank() } ?: "IIFL marketquotes returned zero valid quote rows.",
                    endpoint
                )
            }

            recordSuccess(ts, endpoint)
            IiflResult.Success(records, fetchedAtEpochMs = ts)
        } catch (e: IOException) {
            recordAndReturnError("Network error on marketquotes: ${e.localizedMessage ?: "Timeout / offline"}", endpoint)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            recordAndReturnError("Failed to parse IIFL marketquotes: ${e.localizedMessage ?: e.javaClass.simpleName}", endpoint)
        }
    }

    suspend fun fetchHistoricalData(
        exchangeSegment: String,
        exchangeInstrumentId: String,
        interval: String,
        fromDate: String,
        toDate: String
    ): IiflResult<IiflHistoricalSeries> = withContext(Dispatchers.IO) {
        val endpoint = "/api/v1/iifl/historicaldata"
        val service = resolveServiceOrError(_settings.value.backendBaseUrl, endpoint)
            ?: return@withContext unconfiguredOrErrorResult(_settings.value.backendBaseUrl)

        try {
            val resp = service.fetchHistoricalData(
                IiflHistoricalDataRequest(
                    exchangeSegment = exchangeSegment,
                    exchangeInstrumentID = exchangeInstrumentId,
                    interval = interval,
                    fromDate = fromDate,
                    toDate = toDate
                )
            )
            val now = System.currentTimeMillis()
            if (!resp.isSuccessful) {
                val err = parseHttpError(resp, endpoint)
                recordError(err, endpoint)
                return@withContext err
            }
            val env = resp.body()
                ?: return@withContext recordAndReturnError("Empty historicaldata payload from backend.", endpoint)
            if (isEnvelopeError(env.type, env.code, env.status)) {
                return@withContext recordAndReturnError(
                    env.message ?: "IIFL historicaldata returned error code ${env.code ?: "unknown"}.",
                    endpoint,
                    httpCode = env.code
                )
            }

            val bars = parseHistoricalCandles(env.data)
            if (bars.isEmpty()) {
                return@withContext recordAndReturnError(
                    "IIFL historicaldata returned zero valid OHLCV candles for $exchangeSegment:$exchangeInstrumentId.",
                    endpoint
                )
            }
            val ts = env.serverTimestampEpochMs ?: now
            recordSuccess(ts, endpoint)
            IiflResult.Success(
                IiflHistoricalSeries(
                    exchangeSegment = exchangeSegment,
                    exchangeInstrumentId = exchangeInstrumentId,
                    interval = interval,
                    bars = bars,
                    lastUpdatedEpochMs = ts
                ),
                fetchedAtEpochMs = ts
            )
        } catch (e: IOException) {
            recordAndReturnError("Network error on historicaldata: ${e.localizedMessage ?: "Timeout / offline"}", endpoint)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            recordAndReturnError("Failed to parse IIFL historicaldata: ${e.localizedMessage ?: e.javaClass.simpleName}", endpoint)
        }
    }

    suspend fun fetchMarketDepth(
        exchangeSegment: String,
        exchangeInstrumentId: String,
        tradingSymbol: String? = null
    ): IiflResult<IiflMarketDepthSnapshot> = withContext(Dispatchers.IO) {
        val endpoint = "/api/v1/iifl/marketdepth"
        val service = resolveServiceOrError(_settings.value.backendBaseUrl, endpoint)
            ?: return@withContext unconfiguredOrErrorResult(_settings.value.backendBaseUrl)

        try {
            val resp = service.fetchMarketDepth(
                IiflMarketDepthRequest(
                    exchangeSegment = exchangeSegment,
                    exchangeInstrumentID = exchangeInstrumentId,
                    tradingSymbol = tradingSymbol
                )
            )
            val now = System.currentTimeMillis()
            if (!resp.isSuccessful) {
                val err = parseHttpError(resp, endpoint)
                recordError(err, endpoint)
                return@withContext err
            }
            val env = resp.body()
                ?: return@withContext recordAndReturnError("Empty marketdepth payload from backend.", endpoint)
            if (isEnvelopeError(env.type, env.code, env.status)) {
                return@withContext recordAndReturnError(
                    env.message ?: "IIFL marketdepth returned error code ${env.code ?: "unknown"}.",
                    endpoint,
                    httpCode = env.code
                )
            }
            val dto = env.data
                ?: return@withContext recordAndReturnError("Missing marketdepth data object in backend response.", endpoint)

            val bids = dto.bids.orEmpty().mapNotNull { row ->
                val price = row.price?.takeIf { it > 0.0 } ?: return@mapNotNull null
                val qty = row.quantity?.takeIf { it >= 0L } ?: 0L
                IiflDepthLevel(price = price, quantity = qty, numberOfOrders = row.numberOfOrders ?: 0)
            }
            val asks = dto.asks.orEmpty().mapNotNull { row ->
                val price = row.price?.takeIf { it > 0.0 } ?: return@mapNotNull null
                val qty = row.quantity?.takeIf { it >= 0L } ?: 0L
                IiflDepthLevel(price = price, quantity = qty, numberOfOrders = row.numberOfOrders ?: 0)
            }
            if (bids.isEmpty() && asks.isEmpty()) {
                return@withContext recordAndReturnError(
                    "IIFL marketdepth returned no active bid/ask book levels.",
                    endpoint
                )
            }

            val ts = parseIiflTimestampToEpochMs(dto.lastTradedTime) ?: env.serverTimestampEpochMs ?: now
            val sym = dto.tradingSymbol?.takeIf { it.isNotBlank() } ?: tradingSymbol ?: exchangeInstrumentId
            val seg = dto.exchangeSegment?.takeIf { it.isNotBlank() } ?: exchangeSegment
            val snapshot = IiflMarketDepthSnapshot(
                exchangeSegment = seg,
                exchangeInstrumentId = dto.exchangeInstrumentID ?: exchangeInstrumentId,
                tradingSymbol = sym,
                bids = bids,
                asks = asks,
                totalBuyQuantity = dto.totalBuyQuantity ?: bids.sumOf { it.quantity },
                totalSellQuantity = dto.totalSellQuantity ?: asks.sumOf { it.quantity },
                lastUpdatedEpochMs = ts,
                dataStatus = MarketSessionEngine.sanitizeStatusForSymbol(
                    normalizeToAppSymbol(sym, seg),
                    DataStatus.LIVE,
                    now
                )
            )
            recordSuccess(ts, endpoint)
            IiflResult.Success(snapshot, fetchedAtEpochMs = ts)
        } catch (e: IOException) {
            recordAndReturnError("Network error on marketdepth: ${e.localizedMessage ?: "Timeout / offline"}", endpoint)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            recordAndReturnError("Failed to parse IIFL marketdepth: ${e.localizedMessage ?: e.javaClass.simpleName}", endpoint)
        }
    }

    suspend fun fetchOpenInterest(
        instruments: List<IiflInstrumentRef>
    ): IiflResult<List<IiflOpenInterestRecord>> = withContext(Dispatchers.IO) {
        if (instruments.isEmpty()) {
            return@withContext IiflResult.Error("No derivative instruments specified for openinterest.")
        }
        val endpoint = "/api/v1/iifl/openinterest"
        val service = resolveServiceOrError(_settings.value.backendBaseUrl, endpoint)
            ?: return@withContext unconfiguredOrErrorResult(_settings.value.backendBaseUrl)

        try {
            val resp = service.fetchOpenInterest(IiflOpenInterestRequest(instruments))
            val now = System.currentTimeMillis()
            if (!resp.isSuccessful) {
                val err = parseHttpError(resp, endpoint)
                recordError(err, endpoint)
                return@withContext err
            }
            val env = resp.body()
                ?: return@withContext recordAndReturnError("Empty openinterest payload from backend.", endpoint)
            if (isEnvelopeError(env.type, env.code, env.status)) {
                return@withContext recordAndReturnError(
                    env.message ?: "IIFL openinterest returned error code ${env.code ?: "unknown"}.",
                    endpoint,
                    httpCode = env.code
                )
            }

            val ts = env.serverTimestampEpochMs ?: now
            val rows = env.data.orEmpty().mapNotNull { dto ->
                val oi = dto.openInterest ?: return@mapNotNull null
                val seg = dto.exchangeSegment.orEmpty().ifBlank { IiflExchangeSegment.NSE_FNO.wireCode }
                val id = dto.exchangeInstrumentID.orEmpty()
                val sym = dto.tradingSymbol?.takeIf { it.isNotBlank() } ?: id
                if (sym.isBlank()) return@mapNotNull null
                val recordTime = parseIiflTimestampToEpochMs(dto.lastTradedTime) ?: ts
                IiflOpenInterestRecord(
                    exchangeSegment = seg,
                    exchangeInstrumentId = id,
                    tradingSymbol = sym,
                    expiryDate = dto.expiryDate,
                    strikePrice = dto.strikePrice,
                    optionType = dto.optionType,
                    openInterest = oi,
                    changeInOpenInterest = dto.changeInOpenInterest
                        ?: dto.previousOpenInterest?.let { prev -> oi - prev },
                    previousOpenInterest = dto.previousOpenInterest,
                    volume = dto.volume,
                    impliedVolatility = dto.impliedVolatility,
                    lastTradedPrice = dto.lastTradedPrice,
                    underlyingPrice = dto.underlyingPrice,
                    lastUpdatedEpochMs = recordTime,
                    dataStatus = MarketSessionEngine.sanitizeStatusForSymbol(
                        normalizeToAppSymbol(sym, seg),
                        DataStatus.LIVE,
                        now
                    )
                )
            }

            if (rows.isEmpty()) {
                return@withContext recordAndReturnError(
                    "IIFL openinterest returned zero valid Open Interest records.",
                    endpoint
                )
            }
            recordSuccess(ts, endpoint)
            IiflResult.Success(rows, fetchedAtEpochMs = ts)
        } catch (e: IOException) {
            recordAndReturnError("Network error on openinterest: ${e.localizedMessage ?: "Timeout / offline"}", endpoint)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            recordAndReturnError("Failed to parse IIFL openinterest: ${e.localizedMessage ?: e.javaClass.simpleName}", endpoint)
        }
    }

    suspend fun fetchInstrumentMaster(
        segment: IiflExchangeSegment
    ): IiflResult<List<IiflInstrumentContract>> = withContext(Dispatchers.IO) {
        val endpoint = "/api/v1/iifl/contractfiles/${segment.contractFileName}"
        val service = resolveServiceOrError(_settings.value.backendBaseUrl, endpoint)
            ?: return@withContext unconfiguredOrErrorResult(_settings.value.backendBaseUrl)

        try {
            val resp = service.fetchContractMasterRaw(segment.contractFileName)
            val now = System.currentTimeMillis()
            if (!resp.isSuccessful) {
                val err = parseHttpError(resp, endpoint)
                recordError(err, endpoint)
                return@withContext err
            }
            val rawText = resp.body()?.string().orEmpty()
            if (rawText.isBlank()) {
                return@withContext recordAndReturnError("Contract file $endpoint returned empty body.", endpoint)
            }

            val parsed = parseContractMasterBody(rawText, segment.wireCode)
            if (parsed.isEmpty()) {
                return@withContext recordAndReturnError(
                    "Contract file $endpoint parsed zero valid instruments.",
                    endpoint
                )
            }

            cacheContracts(parsed)
            recordSuccess(now, endpoint)
            IiflResult.Success(parsed, fetchedAtEpochMs = now)
        } catch (e: IOException) {
            recordAndReturnError("Network error fetching contract master: ${e.localizedMessage ?: "Timeout"}", endpoint)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            recordAndReturnError("Failed to parse contract master: ${e.localizedMessage ?: e.javaClass.simpleName}", endpoint)
        }
    }

    fun resolveInstrumentForAppSymbol(appSymbol: String): IiflInstrumentContract? {
        val cleaned = appSymbol.trim()
            .removeSuffix(".NS")
            .removeSuffix(".BO")
            .uppercase(Locale.US)
        if (cleaned.isEmpty()) return null
        return contractBySymbol[cleaned]
            ?: contractBySymbol["$cleaned-EQ"]
            ?: contractBySymbol[appSymbol.trim().uppercase(Locale.US)]
    }

    fun findContractsByUnderlying(underlyingShortSymbol: String, segment: String = "NSEFO"): List<IiflInstrumentContract> {
        val needle = underlyingShortSymbol.trim().uppercase(Locale.US)
        if (needle.isEmpty()) return emptyList()
        return contractBySegmentAndId.values.filter { c ->
            c.exchangeSegment.equals(segment, ignoreCase = true) &&
                (c.tradingSymbol.uppercase(Locale.US).startsWith(needle) ||
                    c.displayName.uppercase(Locale.US).startsWith(needle))
        }
    }

    fun cachedContractCount(): Int = contractBySegmentAndId.size

    private fun cacheContracts(contracts: List<IiflInstrumentContract>) {
        contracts.forEach { c ->
            val segKey = "${c.exchangeSegment.uppercase(Locale.US)}:${c.exchangeInstrumentId}"
            contractBySegmentAndId[segKey] = c
            val symUpper = c.tradingSymbol.trim().uppercase(Locale.US)
            contractBySymbol[symUpper] = c
            if (symUpper.endsWith("-EQ")) {
                contractBySymbol.putIfAbsent(symUpper.removeSuffix("-EQ"), c)
            }
        }
        _telemetry.update { it.copy(loadedContractCount = contractBySegmentAndId.size) }
    }

    private fun parseContractMasterBody(rawBody: String, fallbackSegment: String): List<IiflInstrumentContract> {
        val trimmed = rawBody.trimStart()
        return if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
            parseContractMasterJson(trimmed, fallbackSegment)
        } else {
            parseContractMasterCsv(rawBody, fallbackSegment)
        }
    }

    private fun parseContractMasterJson(rawJson: String, fallbackSegment: String): List<IiflInstrumentContract> {
        if (rawJson.startsWith("{")) {
            val adapter = moshi.adapter(IiflInstrumentMasterEnvelope::class.java)
            val env = adapter.fromJson(rawJson)
            val list = env?.contracts ?: env?.data ?: emptyList()
            return list.mapNotNull { dto -> dto.toDomainContract(fallbackSegment) }
        }
        val listType = com.squareup.moshi.Types.newParameterizedType(
            List::class.java,
            IiflInstrumentContractDto::class.java
        )
        val adapter = moshi.adapter<List<IiflInstrumentContractDto>>(listType)
        return adapter.fromJson(rawJson).orEmpty().mapNotNull { dto -> dto.toDomainContract(fallbackSegment) }
    }

    private fun IiflInstrumentContractDto.toDomainContract(fallbackSegment: String): IiflInstrumentContract? {
        val id = (exchangeInstrumentID ?: instrumentToken)?.trim().orEmpty()
        val sym = tradingSymbol?.trim().orEmpty()
        if (id.isBlank() || sym.isBlank()) return null
        return IiflInstrumentContract(
            exchangeSegment = exchangeSegment?.takeIf { it.isNotBlank() } ?: fallbackSegment,
            exchangeInstrumentId = id,
            tradingSymbol = sym,
            displayName = companyName?.takeIf { it.isNotBlank() }
                ?: formattedInsName?.takeIf { it.isNotBlank() }
                ?: sym,
            series = series,
            expiryDate = expiryDate,
            strikePrice = strikePrice,
            optionType = optionType,
            lotSize = lotSize,
            tickSize = tickSize,
            isin = isin
        )
    }

    private fun parseContractMasterCsv(csvText: String, fallbackSegment: String): List<IiflInstrumentContract> {
        val lines = csvText.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        if (lines.size < 2) return emptyList()
        val header = splitCsvRow(lines.first()).map { it.lowercase(Locale.US).replace("_", "").replace(" ", "") }
        fun idxOf(vararg aliases: String): Int = aliases.firstNotNullOfOrNull { a ->
            header.indexOf(a).takeIf { it >= 0 }
        } ?: -1

        val segIdx = idxOf("exchangesegment", "exch", "segment")
        val idIdx = idxOf("exchangeinstrumentid", "instrumentid", "instrumenttoken", "scripcode", "token")
        val symIdx = idxOf("tradingsymbol", "symbol", "scripname")
        val nameIdx = idxOf("companyname", "formattedinsname", "name", "fullname")
        val seriesIdx = idxOf("series")
        val expIdx = idxOf("expirydate", "expiry")
        val strikeIdx = idxOf("strikeprice", "strike")
        val optIdx = idxOf("optiontype", "opttype")
        val lotIdx = idxOf("lotsize", "lot")
        val tickIdx = idxOf("ticksize")
        val isinIdx = idxOf("isin")

        if (idIdx < 0 || symIdx < 0) return emptyList()

        return lines.drop(1).mapNotNull { line ->
            val cols = splitCsvRow(line)
            val id = cols.getOrNull(idIdx)?.trim().orEmpty()
            val sym = cols.getOrNull(symIdx)?.trim().orEmpty()
            if (id.isBlank() || sym.isBlank()) return@mapNotNull null
            IiflInstrumentContract(
                exchangeSegment = cols.getOrNull(segIdx)?.trim()?.takeIf { it.isNotBlank() } ?: fallbackSegment,
                exchangeInstrumentId = id,
                tradingSymbol = sym,
                displayName = cols.getOrNull(nameIdx)?.trim()?.takeIf { it.isNotBlank() } ?: sym,
                series = cols.getOrNull(seriesIdx)?.trim()?.takeIf { it.isNotBlank() },
                expiryDate = cols.getOrNull(expIdx)?.trim()?.takeIf { it.isNotBlank() },
                strikePrice = cols.getOrNull(strikeIdx)?.trim()?.toDoubleOrNull()?.takeIf { it > 0.0 },
                optionType = cols.getOrNull(optIdx)?.trim()?.takeIf { it.isNotBlank() },
                lotSize = cols.getOrNull(lotIdx)?.trim()?.toIntOrNull()?.takeIf { it > 0 },
                tickSize = cols.getOrNull(tickIdx)?.trim()?.toDoubleOrNull()?.takeIf { it > 0.0 },
                isin = cols.getOrNull(isinIdx)?.trim()?.takeIf { it.isNotBlank() }
            )
        }
    }

    private fun parseHistoricalCandles(payload: IiflHistoricalDataPayloadDto?): List<OhlcvBar> {
        if (payload == null) return emptyList()

        val objectBars = payload.bars.orEmpty().mapNotNull { dto ->
            val c = dto.close ?: return@mapNotNull null
            val o = dto.open ?: c
            val h = dto.high ?: maxOf(o, c)
            val l = dto.low ?: minOf(o, c)
            val v = (dto.volume ?: 0L).coerceAtLeast(0L)
            val epochSec = dto.epochSeconds
                ?: parseIiflTimestampToEpochMs(dto.timestamp)?.div(1000L)
                ?: return@mapNotNull null
            if (!c.isFinite() || c <= 0.0) return@mapNotNull null
            OhlcvBar(epochSec, o, h, l, c, v)
        }
        if (objectBars.isNotEmpty()) return objectBars.sortedBy { it.timestampSec }

        val arrayBars = payload.candles.orEmpty().mapNotNull { row ->
            if (row.size < 5) return@mapNotNull null
            val epochSec = parseCandleTimeCellToEpochSec(row[0]) ?: return@mapNotNull null
            val o = (row[1] as? Number)?.toDouble() ?: row[1].toString().toDoubleOrNull() ?: return@mapNotNull null
            val h = (row[2] as? Number)?.toDouble() ?: row[2].toString().toDoubleOrNull() ?: return@mapNotNull null
            val l = (row[3] as? Number)?.toDouble() ?: row[3].toString().toDoubleOrNull() ?: return@mapNotNull null
            val c = (row[4] as? Number)?.toDouble() ?: row[4].toString().toDoubleOrNull() ?: return@mapNotNull null
            val v = if (row.size >= 6) {
                (row[5] as? Number)?.toLong() ?: row[5].toString().toDoubleOrNull()?.toLong() ?: 0L
            } else 0L
            if (!c.isFinite() || c <= 0.0) return@mapNotNull null
            OhlcvBar(epochSec, o, h, l, c, v.coerceAtLeast(0L))
        }
        return arrayBars.sortedBy { it.timestampSec }
    }

    private fun resolveServiceOrError(
        rawUrl: String,
        endpoint: String
    ): IiflBackendApiService? {
        return when (val v = IiflBackendUrlValidator.validate(rawUrl, allowDebugLocalHttp)) {
            IiflBackendUrlValidation.Unconfigured -> {
                _telemetry.update {
                    it.copy(
                        connectionState = IiflConnectionState.UNCONFIGURED,
                        lastErrorMessage = null,
                        lastEndpointCalled = endpoint
                    )
                }
                null
            }
            is IiflBackendUrlValidation.Invalid -> {
                _telemetry.update {
                    it.copy(
                        connectionState = IiflConnectionState.ERROR,
                        lastErrorMessage = v.reason,
                        lastEndpointCalled = endpoint
                    )
                }
                null
            }
            is IiflBackendUrlValidation.Valid -> getOrCreateApiService(v.normalizedBaseUrl)
        }
    }

    private fun <T> unconfiguredOrErrorResult(rawUrl: String): IiflResult<T> {
        return when (val v = IiflBackendUrlValidator.validate(rawUrl, allowDebugLocalHttp)) {
            IiflBackendUrlValidation.Unconfigured ->
                IiflResult.Unconfigured("IIFL backend base URL is not configured yet.")
            is IiflBackendUrlValidation.Invalid ->
                IiflResult.Error(v.reason)
            is IiflBackendUrlValidation.Valid ->
                IiflResult.Error("Unable to initialize Retrofit client for ${v.normalizedBaseUrl}.")
        }
    }

    @Synchronized
    private fun getOrCreateApiService(normalizedBaseUrl: String): IiflBackendApiService {
        val existing = cachedApiService
        if (existing != null && cachedRetrofitUrl == normalizedBaseUrl) {
            return existing
        }
        val retrofit = Retrofit.Builder()
            .baseUrl(normalizedBaseUrl)
            .client(baseOkHttpClient)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
        val created = retrofit.create(IiflBackendApiService::class.java)
        cachedRetrofitUrl = normalizedBaseUrl
        cachedApiService = created
        return created
    }

    private fun parseHttpError(resp: Response<*>, endpoint: String): IiflResult.Error {
        val code = resp.code()
        val rawErr = try {
            resp.errorBody()?.string().orEmpty()
        } catch (_: Exception) {
            ""
        }
        val extractedMessage = extractErrorMessage(rawErr)
        val isAuthExpired = code == 401 || code == 403
        val friendly = when (code) {
            401, 403 -> extractedMessage ?: "Backend/IIFL session expired or unauthorized (HTTP $code). Refresh IIFL session on your backend server."
            404 -> extractedMessage ?: "Endpoint $endpoint not found on configured backend (HTTP 404)."
            429 -> extractedMessage ?: "Rate limit exceeded on backend or IIFL API (HTTP 429)."
            502, 503, 504 -> extractedMessage ?: "Backend gateway could not reach upstream IIFL API (HTTP $code)."
            else -> extractedMessage ?: "Backend API error HTTP $code on $endpoint."
        }
        return IiflResult.Error(message = friendly, httpCode = code, isAuthExpired = isAuthExpired)
    }

    private fun extractErrorMessage(rawJson: String): String? {
        if (rawJson.isBlank()) return null
        return try {
            val obj = JSONObject(rawJson)
            obj.optString("message").takeIf { it.isNotBlank() }
                ?: obj.optString("error").takeIf { it.isNotBlank() }
                ?: obj.optString("detail").takeIf { it.isNotBlank() }
        } catch (_: Exception) {
            rawJson.take(180).trim().takeIf { it.isNotBlank() }
        }
    }

    private fun recordError(err: IiflResult.Error, endpoint: String) {
        _telemetry.update {
            it.copy(
                connectionState = if (err.isAuthExpired) IiflConnectionState.AUTH_EXPIRED else IiflConnectionState.ERROR,
                iiflSessionActiveOnServer = if (err.isAuthExpired) false else it.iiflSessionActiveOnServer,
                lastErrorMessage = err.message,
                lastEndpointCalled = endpoint
            )
        }
    }

    private fun recordAndReturnError(message: String, endpoint: String, httpCode: Int? = null): IiflResult.Error {
        val err = IiflResult.Error(
            message = message,
            httpCode = httpCode,
            isAuthExpired = httpCode == 401 || httpCode == 403
        )
        recordError(err, endpoint)
        return err
    }

    private fun recordSuccess(epochMs: Long, endpoint: String) {
        _telemetry.update {
            it.copy(
                connectionState = IiflConnectionState.CONNECTED,
                iiflSessionActiveOnServer = true,
                lastUpdatedEpochMs = epochMs,
                lastErrorMessage = null,
                lastEndpointCalled = endpoint
            )
        }
    }

    private fun isEnvelopeError(type: String?, code: Int?, status: String?): Boolean {
        if (type.equals("error", ignoreCase = true) || status.equals("error", ignoreCase = true)) return true
        if (code != null && code >= 400) return true
        return false
    }

    companion object {
        private const val TAG = "IiflReadOnlyRepo"

        fun defaultMoshi(): Moshi = Moshi.Builder()
            .addLast(KotlinJsonAdapterFactory())
            .build()

        fun defaultSafeOkHttpClient(): OkHttpClient {
            val builder = OkHttpClient.Builder()
                .connectTimeout(12, TimeUnit.SECONDS)
                .readTimeout(20, TimeUnit.SECONDS)
                .writeTimeout(15, TimeUnit.SECONDS)
                .followRedirects(false)
                .addInterceptor { chain ->
                    val cleaned = chain.request().newBuilder()
                        .header("Accept", "application/json")
                        .header("X-Client-Mode", "READ_ONLY")
                        .header("X-Orders-Supported", "false")
                        .build()
                    chain.proceed(cleaned)
                }

            if (BuildConfig.DEBUG) {
                val logger = HttpLoggingInterceptor { msg -> Log.d(TAG, msg) }.apply {
                    level = HttpLoggingInterceptor.Level.BASIC
                    redactHeader("Authorization")
                    redactHeader("Cookie")
                    redactHeader("X-Api-Key")
                }
                builder.addInterceptor(logger)
            }
            return builder.build()
        }

        fun normalizeToAppSymbol(tradingSymbol: String, exchangeSegment: String): String {
            val raw = tradingSymbol.trim().uppercase(Locale.US)
            if (raw.startsWith("^") || raw.endsWith(".NS") || raw.endsWith(".BO")) return raw
            return when (exchangeSegment.uppercase(Locale.US)) {
                "BSEEQ", "BSECM" -> "${raw.removeSuffix("-EQ")}.BO"
                "INDICES" -> when {
                    raw.contains("BANK") -> "^NSEBANK"
                    raw.contains("SENSEX") -> "^BSESN"
                    raw.contains("FIN") -> "^CNXFIN"
                    raw.contains("NIFTY") -> "^NSEI"
                    else -> raw
                }
                else -> "${raw.removeSuffix("-EQ")}.NS"
            }
        }

        fun parseCandleTimeCellToEpochSec(raw: Any?): Long? {
            if (raw == null) return null
            if (raw is Number) {
                val n = raw.toLong()
                return if (abs(n) > 10_000_000_000L) n / 1000L else n
            }
            val s = raw.toString().trim()
            s.toLongOrNull()?.let { n ->
                return if (abs(n) > 10_000_000_000L) n / 1000L else n
            }
            return parseIiflTimestampToEpochMs(s)?.div(1000L)
        }

        fun parseIiflTimestampToEpochMs(raw: String?): Long? {
            val s = raw?.trim().orEmpty()
            if (s.isEmpty()) return null
            s.toLongOrNull()?.let { num ->
                return if (abs(num) > 10_000_000_000L) num else num * 1000L
            }
            val patterns = listOf(
                "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
                "yyyy-MM-dd'T'HH:mm:ssXXX",
                "yyyy-MM-dd'T'HH:mm:ss",
                "yyyy-MM-dd HH:mm:ss",
                "dd-MM-yyyy HH:mm:ss",
                "dd MMM yyyy HH:mm:ss"
            )
            val istTz = TimeZone.getTimeZone("Asia/Kolkata")
            for (pattern in patterns) {
                try {
                    val sdf = SimpleDateFormat(pattern, Locale.US)
                    if (!pattern.contains("XXX")) sdf.timeZone = istTz
                    val d = sdf.parse(s)
                    if (d != null) return d.time
                } catch (_: Exception) {
                }
            }
            return null
        }

        private fun splitCsvRow(line: String): List<String> {
            val out = mutableListOf<String>()
            val sb = StringBuilder()
            var inQuotes = false
            for (ch in line) {
                when {
                    ch == '"' -> inQuotes = !inQuotes
                    ch == ',' && !inQuotes -> {
                        out += sb.toString()
                        sb.clear()
                    }
                    else -> sb.append(ch)
                }
            }
            out += sb.toString()
            return out
        }
    }
}
