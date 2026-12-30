package com.example.data.remote.iifl

import com.example.domain.engine.OhlcvBar
import com.example.domain.model.DataStatus
import com.squareup.moshi.JsonClass

/**
 * Strictly READ-ONLY IIFL integration models aligned with IIFL Capital / IIFL Markets
 * OpenAPI v1 schemas (`marketquotes`, `historicaldata`, `marketdepth`, `openinterest`, `contractfiles`)
 * proxied through the user's private backend server.
 *
 * Policy Guard:
 * - Zero order-placement, order-modify, order-cancel, or margin/execution models exist here.
 * - Zero IIFL credentials (`appKey`, `appSecret`, `checkSum`, `userSession`) exist on Android.
 */

enum class IiflConnectionState(val label: String) {
    UNCONFIGURED("NOT CONFIGURED"),
    CHECKING("CONNECTING"),
    CONNECTED("CONNECTED"),
    DEGRADED("PARTIAL / DELAYED"),
    AUTH_EXPIRED("SERVER SESSION EXPIRED"),
    ERROR("API / NETWORK ERROR")
}

enum class IiflExchangeSegment(val wireCode: String, val contractFileName: String) {
    NSE_EQUITY("NSEEQ", "NSEEQ"),
    NSE_FNO("NSEFO", "NSEFO"),
    BSE_EQUITY("BSEEQ", "BSEEQ"),
    BSE_FNO("BSEFO", "BSEFO"),
    INDICES("INDICES", "INDICES"),
    NSE_CURRENCY("NSECURR", "NSECURR"),
    MCX_COMMODITY("MCXCOMM", "MCXCOMM")
}

data class IiflIntegrationTelemetry(
    val connectionState: IiflConnectionState = IiflConnectionState.UNCONFIGURED,
    val backendBaseUrl: String = "",
    val useIiflFeedWhenConfigured: Boolean = false,
    val iiflSessionActiveOnServer: Boolean = false,
    val lastUpdatedEpochMs: Long = 0L,
    val lastErrorMessage: String? = null,
    val lastEndpointCalled: String? = null,
    val loadedContractCount: Int = 0,
    val ordersSupported: Boolean = false
)

sealed interface IiflResult<out T> {
    data class Success<T>(
        val data: T,
        val fetchedAtEpochMs: Long,
        val isStaleOrDelayed: Boolean = false
    ) : IiflResult<T>

    data class Unconfigured(val reason: String) : IiflResult<Nothing>
    data class Error(
        val message: String,
        val httpCode: Int? = null,
        val isAuthExpired: Boolean = false
    ) : IiflResult<Nothing>
}

// ============================================================================
// 1. Backend Health & Read-Only Session Status
// ============================================================================

@JsonClass(generateAdapter = true)
data class IiflBackendHealthResponse(
    val status: String? = null,
    val mode: String? = null,
    val iiflSessionActive: Boolean? = null,
    val ordersDisabled: Boolean? = null,
    val serverTimeEpochMs: Long? = null,
    val upstreamEnvironment: String? = null,
    val message: String? = null
)

// ============================================================================
// 2. Market Quotes (`marketquotes`)
// ============================================================================

@JsonClass(generateAdapter = true)
data class IiflInstrumentRef(
    val exchangeSegment: String,
    val exchangeInstrumentID: String,
    val tradingSymbol: String? = null
)

@JsonClass(generateAdapter = true)
data class IiflMarketQuotesRequest(
    val instruments: List<IiflInstrumentRef>
)

@JsonClass(generateAdapter = true)
data class IiflMarketQuoteDto(
    val exchangeSegment: String? = null,
    val exchangeInstrumentID: String? = null,
    val tradingSymbol: String? = null,
    val lastTradedPrice: Double? = null,
    val lastTradedQuantity: Long? = null,
    val lastTradedTime: String? = null,
    val volume: Long? = null,
    val totalBuyQuantity: Long? = null,
    val totalSellQuantity: Long? = null,
    val openPrice: Double? = null,
    val highPrice: Double? = null,
    val lowPrice: Double? = null,
    val closePrice: Double? = null,
    val netChange: Double? = null,
    val percentChange: Double? = null,
    val openInterest: Long? = null,
    val averageTradedPrice: Double? = null
)

@JsonClass(generateAdapter = true)
data class IiflMarketQuotesEnvelope(
    val type: String? = null,
    val code: Int? = null,
    val message: String? = null,
    val status: String? = null,
    val data: List<IiflMarketQuoteDto>? = null,
    val serverTimestampEpochMs: Long? = null
)

data class IiflMarketQuoteRecord(
    val exchangeSegment: String,
    val exchangeInstrumentId: String,
    val tradingSymbol: String,
    val lastTradedPrice: Double,
    val previousClose: Double,
    val openPrice: Double,
    val highPrice: Double,
    val lowPrice: Double,
    val volume: Long,
    val netChange: Double,
    val percentChange: Double,
    val openInterest: Long?,
    val lastTradedTimeRaw: String?,
    val lastUpdatedEpochMs: Long,
    val dataStatus: DataStatus
)

// ============================================================================
// 3. Historical Data (`historicaldata`)
// ============================================================================

@JsonClass(generateAdapter = true)
data class IiflHistoricalDataRequest(
    val exchangeSegment: String,
    val exchangeInstrumentID: String,
    val interval: String,
    val fromDate: String,
    val toDate: String
)

@JsonClass(generateAdapter = true)
data class IiflCandleObjectDto(
    val timestamp: String? = null,
    val epochSeconds: Long? = null,
    val open: Double? = null,
    val high: Double? = null,
    val low: Double? = null,
    val close: Double? = null,
    val volume: Long? = null,
    val openInterest: Long? = null
)

@JsonClass(generateAdapter = true)
data class IiflHistoricalDataPayloadDto(
    val candles: List<List<Any>>? = null,
    val bars: List<IiflCandleObjectDto>? = null
)

@JsonClass(generateAdapter = true)
data class IiflHistoricalDataEnvelope(
    val type: String? = null,
    val code: Int? = null,
    val message: String? = null,
    val status: String? = null,
    val data: IiflHistoricalDataPayloadDto? = null,
    val serverTimestampEpochMs: Long? = null
)

data class IiflHistoricalSeries(
    val exchangeSegment: String,
    val exchangeInstrumentId: String,
    val interval: String,
    val bars: List<OhlcvBar>,
    val lastUpdatedEpochMs: Long
)

// ============================================================================
// 4. Market Depth (`marketdepth`)
// ============================================================================

@JsonClass(generateAdapter = true)
data class IiflMarketDepthRequest(
    val exchangeSegment: String,
    val exchangeInstrumentID: String,
    val tradingSymbol: String? = null
)

@JsonClass(generateAdapter = true)
data class IiflDepthOrderLevelDto(
    val price: Double? = null,
    val quantity: Long? = null,
    val numberOfOrders: Int? = null
)

@JsonClass(generateAdapter = true)
data class IiflMarketDepthDto(
    val exchangeSegment: String? = null,
    val exchangeInstrumentID: String? = null,
    val tradingSymbol: String? = null,
    val bids: List<IiflDepthOrderLevelDto>? = null,
    val asks: List<IiflDepthOrderLevelDto>? = null,
    val totalBuyQuantity: Long? = null,
    val totalSellQuantity: Long? = null,
    val lastTradedTime: String? = null
)

@JsonClass(generateAdapter = true)
data class IiflMarketDepthEnvelope(
    val type: String? = null,
    val code: Int? = null,
    val message: String? = null,
    val status: String? = null,
    val data: IiflMarketDepthDto? = null,
    val serverTimestampEpochMs: Long? = null
)

data class IiflDepthLevel(
    val price: Double,
    val quantity: Long,
    val numberOfOrders: Int
)

data class IiflMarketDepthSnapshot(
    val exchangeSegment: String,
    val exchangeInstrumentId: String,
    val tradingSymbol: String,
    val bids: List<IiflDepthLevel>,
    val asks: List<IiflDepthLevel>,
    val totalBuyQuantity: Long,
    val totalSellQuantity: Long,
    val lastUpdatedEpochMs: Long,
    val dataStatus: DataStatus
)

// ============================================================================
// 5. Open Interest (`openinterest`)
// ============================================================================

@JsonClass(generateAdapter = true)
data class IiflOpenInterestRequest(
    val instruments: List<IiflInstrumentRef>
)

@JsonClass(generateAdapter = true)
data class IiflOpenInterestDto(
    val exchangeSegment: String? = null,
    val exchangeInstrumentID: String? = null,
    val tradingSymbol: String? = null,
    val expiryDate: String? = null,
    val strikePrice: Double? = null,
    val optionType: String? = null,
    val openInterest: Long? = null,
    val changeInOpenInterest: Long? = null,
    val previousOpenInterest: Long? = null,
    val volume: Long? = null,
    val impliedVolatility: Double? = null,
    val lastTradedPrice: Double? = null,
    val underlyingPrice: Double? = null,
    val lastTradedTime: String? = null
)

@JsonClass(generateAdapter = true)
data class IiflOpenInterestEnvelope(
    val type: String? = null,
    val code: Int? = null,
    val message: String? = null,
    val status: String? = null,
    val data: List<IiflOpenInterestDto>? = null,
    val serverTimestampEpochMs: Long? = null
)

data class IiflOpenInterestRecord(
    val exchangeSegment: String,
    val exchangeInstrumentId: String,
    val tradingSymbol: String,
    val expiryDate: String?,
    val strikePrice: Double?,
    val optionType: String?,
    val openInterest: Long,
    val changeInOpenInterest: Long?,
    val previousOpenInterest: Long?,
    val volume: Long?,
    val impliedVolatility: Double?,
    val lastTradedPrice: Double?,
    val underlyingPrice: Double?,
    val lastUpdatedEpochMs: Long,
    val dataStatus: DataStatus
)

// ============================================================================
// 6. Instrument Master / Contract Files (`contractfiles`)
// ============================================================================

@JsonClass(generateAdapter = true)
data class IiflInstrumentContractDto(
    val exchangeSegment: String? = null,
    val exchangeInstrumentID: String? = null,
    val instrumentToken: String? = null,
    val tradingSymbol: String? = null,
    val formattedInsName: String? = null,
    val companyName: String? = null,
    val series: String? = null,
    val expiryDate: String? = null,
    val strikePrice: Double? = null,
    val optionType: String? = null,
    val lotSize: Int? = null,
    val tickSize: Double? = null,
    val isin: String? = null
)

@JsonClass(generateAdapter = true)
data class IiflInstrumentMasterEnvelope(
    val type: String? = null,
    val code: Int? = null,
    val message: String? = null,
    val status: String? = null,
    val segment: String? = null,
    val contracts: List<IiflInstrumentContractDto>? = null,
    val data: List<IiflInstrumentContractDto>? = null,
    val serverTimestampEpochMs: Long? = null
)

data class IiflInstrumentContract(
    val exchangeSegment: String,
    val exchangeInstrumentId: String,
    val tradingSymbol: String,
    val displayName: String,
    val series: String?,
    val expiryDate: String?,
    val strikePrice: Double?,
    val optionType: String?,
    val lotSize: Int?,
    val tickSize: Double?,
    val isin: String?
)
