package com.example.data.remote.upstox

import com.squareup.moshi.JsonReader
import okio.buffer
import okio.source
import java.io.InputStream
import java.util.zip.GZIPInputStream

/**
 * Streams an Upstox instrument master (gzipped JSON array) and keeps only futures rows
 * for one segment. Unknown or malformed rows are skipped, never guessed.
 */
object UpstoxFuturesMasterParser {

    fun parseFutures(gzipStream: InputStream, segment: String): List<UpstoxFuturesRow> {
        val out = ArrayList<UpstoxFuturesRow>()
        GZIPInputStream(gzipStream).use { gz ->
            JsonReader.of(gz.source().buffer()).use { reader ->
                reader.beginArray()
                while (reader.hasNext()) {
                    readRow(reader, segment)?.let { out += it }
                }
                reader.endArray()
            }
        }
        return out
    }

    private fun readRow(reader: JsonReader, segment: String): UpstoxFuturesRow? {
        var key: String? = null
        var symbol: String? = null
        var seg: String? = null
        var type: String? = null
        var expiry: Long? = null
        reader.beginObject()
        while (reader.hasNext()) {
            when (reader.nextName()) {
                "instrument_key" -> key = reader.nextStringOrNull()
                "trading_symbol" -> symbol = reader.nextStringOrNull()
                "segment" -> seg = reader.nextStringOrNull()
                "instrument_type" -> type = reader.nextStringOrNull()
                "expiry" -> expiry = readExpiryMs(reader)
                else -> reader.skipValue()
            }
        }
        reader.endObject()
        if (seg != segment || type?.uppercase() != "FUT") return null
        if (key.isNullOrBlank() || !key.contains('|') || symbol.isNullOrBlank() || expiry == null) return null
        return UpstoxFuturesRow(instrumentKey = key, tradingSymbol = symbol, expiryEpochMs = expiry)
    }

    private fun JsonReader.nextStringOrNull(): String? =
        if (peek() == JsonReader.Token.NULL) { nextNull<Any>(); null } else nextString()

    private fun readExpiryMs(reader: JsonReader): Long? = when (reader.peek()) {
        JsonReader.Token.NUMBER -> normalizeToEpochMs(reader.nextDouble().toLong())
        JsonReader.Token.STRING -> reader.nextString().toLongOrNull()?.let { normalizeToEpochMs(it) }
        else -> { reader.skipValue(); null }
    }

    /** Values below 1e11 are epoch seconds (valid up to year 5138 in ms); convert them to milliseconds. */
    internal fun normalizeToEpochMs(raw: Long): Long? {
        if (raw <= 0L) return null
        return if (raw < 100_000_000_000L) raw * 1000L else raw
    }
}
