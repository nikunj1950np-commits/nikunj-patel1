package com.example.data.remote.upstox

/**
 * Contract for server-side Upstox OAuth2 authorization-code token exchange.
 *
 * BACKEND REQUIRED:
 * Exchanging an Upstox authorization `code` for an access token requires the app's
 * `client_secret`, which must NEVER be bundled in the Android APK, `.env`, or `BuildConfig`.
 * Implement this interface against your authenticated HTTPS backend endpoint once provisioned.
 *
 * Do NOT add a fake or client-side secret-holding implementation.
 */
interface UpstoxTokenExchangeBackend {

    data class TokenExchangeResult(
        val accessToken: String,
        val expiresAtEpochMs: Long? = null
    )

    /**
     * Exchanges a short-lived OAuth2 [authorizationCode] on a trusted server.
     * Throws [UnsupportedOperationException] when no backend is configured.
     */
    suspend fun exchangeAuthorizationCode(
        authorizationCode: String,
        redirectUri: String
    ): Result<TokenExchangeResult>
}
