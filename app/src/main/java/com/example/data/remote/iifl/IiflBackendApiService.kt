package com.example.data.remote.iifl

import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path

/**
 * Strictly READ-ONLY Retrofit contract between the Android app and the user's
 * own private backend proxy server.
 *
 * Security invariants:
 * - Zero direct calls to IIFL (`api.iiflcapital.com` / `ttblaze.iifl.com`).
 * - Zero IIFL credentials, App Secret, checksums, or access tokens sent by Android.
 * - Zero order placement, order modify, order cancel, or execution endpoints exist.
 */
interface IiflBackendApiService {

    @GET("api/v1/iifl/health")
    suspend fun getHealth(): Response<IiflBackendHealthResponse>

    @POST("api/v1/iifl/marketquotes")
    suspend fun fetchMarketQuotes(
        @Body request: IiflMarketQuotesRequest
    ): Response<IiflMarketQuotesEnvelope>

    @POST("api/v1/iifl/historicaldata")
    suspend fun fetchHistoricalData(
        @Body request: IiflHistoricalDataRequest
    ): Response<IiflHistoricalDataEnvelope>

    @POST("api/v1/iifl/marketdepth")
    suspend fun fetchMarketDepth(
        @Body request: IiflMarketDepthRequest
    ): Response<IiflMarketDepthEnvelope>

    @POST("api/v1/iifl/openinterest")
    suspend fun fetchOpenInterest(
        @Body request: IiflOpenInterestRequest
    ): Response<IiflOpenInterestEnvelope>

    /**
     * Supports both backend-normalized JSON contract master envelopes and raw official
     * IIFL CSV contract master payloads (`NSEEQ`, `NSEFO`, `BSEEQ`, `INDICES`, etc.).
     */
    @GET("api/v1/iifl/contractfiles/{segment}")
    suspend fun fetchContractMasterRaw(
        @Path("segment") segment: String
    ): Response<ResponseBody>
}
