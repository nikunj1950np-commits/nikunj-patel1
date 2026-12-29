package com.example.domain.config

/**
 * Tolerance for clock skew between the device and feed timestamps.
 *
 * Feed timestamps (Upstox tick, quote and option-chain times) come from the server clock, which can run
 * ahead of the phone clock. A live tick was observed about 1.3 s ahead of the device, and strict
 * "timestamp > now" checks rejected it, so the signal engine and factors showed UNAVAILABLE while the feed was LIVE.
 *
 * A timestamp up to [MAX_FUTURE_SKEW_MS] ahead is accepted. The value is kept well below 5 s on purpose:
 * the safety tests treat a timestamp 5 s ahead as "future" and must keep rejecting it, so anything
 * further ahead than this tolerance is still rejected and the fail-closed rule is unchanged.
 */
object ClockSkew {
    const val MAX_FUTURE_SKEW_MS: Long = 3_000L
}
