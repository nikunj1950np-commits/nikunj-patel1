package com.example.data.remote.upstox

import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

/**
 * Nearest NIFTY 50 futures contract for TrendSetu, read straight from the Upstox NSE master.
 * The app's instrument database does not store futures.
 */
object TrendSetuFutures {

    fun nearest(rows: List<UpstoxFuturesRow>, nowMs: Long): UpstoxFuturesRow? = rows
        // "NIFTY " with the space leaves out NIFTYNXT50, BANKNIFTY, FINNIFTY and MIDCPNIFTY.
        .filter { it.tradingSymbol.startsWith("NIFTY ") && it.expiryEpochMs >= nowMs }
        .minByOrNull { it.expiryEpochMs }

    /** Blocking download; call on an IO thread. */
    fun download(client: OkHttpClient): List<UpstoxFuturesRow> {
        val request = Request.Builder().url(UpstoxInstrumentMasterManager.UPSTOX_NSE_MASTER_URL).build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            val body = response.body ?: throw IOException("Empty instrument master")
            return UpstoxFuturesMasterParser.parseFutures(body.byteStream(), "NSE_FO")
        }
    }
}
