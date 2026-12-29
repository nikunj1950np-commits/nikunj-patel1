package com.example.domain.config

/**
 * Tolerance for clock skew between the device and feed timestamps.
 *
 * Feed timestamps (Upstox tick, quote and option-chain times) come from the server clock, which can run
 * slightly ahead of the phone clock. Rejecting any timestamp even a few hundred milliseconds ahead of the
 * device made live data look missing or stale. A timestamp up to [MAX_FUTURE_SKEW_MS] ahead is accepted;
 * anything further ahead is still rejected, so the fail-closed rule is unchanged.
 */
object ClockSkew {
    const val MAX_FUTURE_SKEW_MS: Long = 5_000L
}
