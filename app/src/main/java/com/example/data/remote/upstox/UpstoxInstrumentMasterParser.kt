package com.example.data.remote.upstox

import com.example.data.local.UpstoxInstrumentEntity
import com.squareup.moshi.JsonDataException
import com.squareup.moshi.JsonReader
import okio.buffer
import okio.source
import java.io.IOException
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.zip.GZIPInputStream

/**
 * Streaming GZIP + JsonReader parser for official Upstox exchange instrument master files:
 * - https://assets.upstox.com/market-quote/instruments/exchange/NSE.json.gz
 * - https://assets.upstox.com/market-quote/instruments/exchange/BSE.json.gz
 *
 * Memory safety invariant:
 * Streams objects sequentially from [GZIPInputStream] using [JsonReader];
 * never loads the full compressed archive, uncompressed JSON text, or a full JSONArray into memory.
 */
object UpstoxInstrumentMasterParser {

    const val SEGMENT_NSE_EQ = "NSE_EQ"
    const val SEGMENT_NSE_INDEX = "NSE_INDEX"
    const val SEGMENT_BSE_INDEX = "BSE_INDEX"
    const val SEGMENT_BSE_EQ = "BSE_EQ"
    const val SEGMENT_NSE_FO = "NSE_FO"
    const val SEGMENT_BSE_FO = "BSE_FO"

    val SUPPORTED_NSE_EQ_TYPES: Set<String> = setOf("EQ", "BE", "SM", "ST", "ETF")
    val SUPPORTED_BSE_EQ_TYPES: Set<String> = setOf("EQ", "A", "B", "T", "M", "MT", "X", "XT", "ETF")
    val SUPPORTED_INDEX_TYPES: Set<String> = setOf("INDEX", "SPOT")
    val SUPPORTED_FO_TYPES: Set<String> = setOf("FUTIDX", "FUTSTK", "CE", "PE", "OPTIDX", "OPTSTK")

    data class ParseStats(
        val totalScanned: Int,
        val acceptedCount: Int,
        val skippedUnsupportedCount: Int,
        val skippedInvalidCount: Int,
        val duplicateSkippedCount: Int,
        val nseEqCount: Int,
        val nseIndexCount: Int,
        val bseIndexCount: Int,
        val bseEqCount: Int
    )

    data class ParseResult(
        val instruments: List<UpstoxInstrumentEntity>,
        val stats: ParseStats
    )

    /**
     * Parses a GZIP-compressed Upstox JSON instrument master stream using streaming [GZIPInputStream]
     * and [JsonReader]. Deduplicates accepted records by `instrumentKey`.
     */
    @Throws(IOException::class, JsonDataException::class)
    fun parseGzipStream(
        compressedStream: InputStream,
        syncedEpochMs: Long,
        includeFnO: Boolean = false
    ): ParseResult {
        GZIPInputStream(compressedStream, 16 * 1024).use { gzip ->
            return parseJsonStream(
                jsonStream = gzip,
                syncedEpochMs = syncedEpochMs,
                includeFnO = includeFnO
            )
        }
    }

    /**
     * Streams a plain JSON array stream object-by-object via [JsonReader].
     */
    @Throws(IOException::class, JsonDataException::class)
    fun parseJsonStream(
        jsonStream: InputStream,
        syncedEpochMs: Long,
        includeFnO: Boolean = false
    ): ParseResult {
        val deduped = LinkedHashMap<String, UpstoxInstrumentEntity>(4096)
        var totalScanned = 0
        var skippedUnsupported = 0
        var skippedInvalid = 0
        var duplicateSkipped = 0

        val isoFormatter = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("Asia/Kolkata")
            isLenient = false
        }

        val bufferedSource = jsonStream.source().buffer()
        JsonReader.of(bufferedSource).use { reader ->
            reader.isLenient = true
            if (reader.peek() != JsonReader.Token.BEGIN_ARRAY) {
                throw JsonDataException("Expected top-level JSON array in Upstox instrument master, found ${reader.peek()}")
            }
            reader.beginArray()
            while (reader.hasNext()) {
                if (reader.peek() != JsonReader.Token.BEGIN_OBJECT) {
                    reader.skipValue()
                    skippedInvalid++
                    totalScanned++
                    continue
                }
                totalScanned++
                val parsed = readSingleInstrument(
                    reader = reader,
                    syncedEpochMs = syncedEpochMs,
                    includeFnO = includeFnO,
                    isoFormatter = isoFormatter
                )
                when (parsed) {
                    is ReadOutcome.Accepted -> {
                        if (deduped.containsKey(parsed.entity.instrumentKey)) {
                            duplicateSkipped++
                        } else {
                            deduped[parsed.entity.instrumentKey] = parsed.entity
                        }
                    }
                    ReadOutcome.Unsupported -> skippedUnsupported++
                    ReadOutcome.Invalid -> skippedInvalid++
                }
            }
            reader.endArray()
        }

        var nseEq = 0
        var nseIndex = 0
        var bseIndex = 0
        var bseEq = 0
        deduped.values.forEach { entity ->
            when (entity.segment) {
                SEGMENT_NSE_EQ -> nseEq++
                SEGMENT_NSE_INDEX -> nseIndex++
                SEGMENT_BSE_INDEX -> bseIndex++
                SEGMENT_BSE_EQ -> bseEq++
            }
        }

        return ParseResult(
            instruments = deduped.values.toList(),
            stats = ParseStats(
                totalScanned = totalScanned,
                acceptedCount = deduped.size,
                skippedUnsupportedCount = skippedUnsupported,
                skippedInvalidCount = skippedInvalid,
                duplicateSkippedCount = duplicateSkipped,
                nseEqCount = nseEq,
                nseIndexCount = nseIndex,
                bseIndexCount = bseIndex,
                bseEqCount = bseEq
            )
        )
    }

    private sealed interface ReadOutcome {
        data class Accepted(val entity: UpstoxInstrumentEntity) : ReadOutcome
        data object Unsupported : ReadOutcome
        data object Invalid : ReadOutcome
    }

    private fun readSingleInstrument(
        reader: JsonReader,
        syncedEpochMs: Long,
        includeFnO: Boolean,
        isoFormatter: SimpleDateFormat
    ): ReadOutcome {
        var instrumentKey: String? = null
        var tradingSymbol: String? = null
        var exchange: String? = null
        var segment: String? = null
        var instrumentType: String? = null
        var isin: String? = null
        var name: String? = null
        var shortName: String? = null
        var expiry: Long? = null
        var strikePrice: Double? = null
        var malformedField = false

        reader.beginObject()
        while (reader.hasNext()) {
            when (reader.nextName()) {
                "instrument_key" -> instrumentKey = readNullableString(reader)?.trim()
                "trading_symbol" -> tradingSymbol = readNullableString(reader)?.trim()
                "exchange" -> exchange = readNullableString(reader)?.trim()?.uppercase(Locale.US)
                "segment" -> segment = readNullableString(reader)?.trim()?.uppercase(Locale.US)
                "instrument_type" -> instrumentType = readNullableString(reader)?.trim()?.uppercase(Locale.US)
                "isin" -> isin = readNullableString(reader)?.trim()?.takeIf { it.isNotEmpty() }
                "name" -> name = readNullableString(reader)?.trim()
                "short_name" -> shortName = readNullableString(reader)?.trim()
                "expiry" -> expiry = readNullableExpiry(reader, isoFormatter)
                "strike_price" -> {
                    val parsedStrike = readNullableDouble(reader)
                    if (parsedStrike != null && parsedStrike < 0.0) {
                        malformedField = true
                    } else {
                        strikePrice = parsedStrike
                    }
                }
                else -> reader.skipValue()
            }
        }
        reader.endObject()

        if (malformedField) return ReadOutcome.Invalid

        val key = instrumentKey?.takeIf { it.isNotBlank() && it.contains('|') } ?: return ReadOutcome.Invalid
        val sym = tradingSymbol?.takeIf { it.isNotBlank() } ?: return ReadOutcome.Invalid
        val seg = segment?.takeIf { it.isNotBlank() } ?: return ReadOutcome.Invalid
        val exch = exchange?.takeIf { it.isNotBlank() } ?: inferExchangeFromSegment(seg) ?: return ReadOutcome.Invalid
        val type = instrumentType?.takeIf { it.isNotBlank() } ?: return ReadOutcome.Invalid

        if (!isSupportedInstrument(segment = seg, instrumentType = type, includeFnO = includeFnO)) {
            return ReadOutcome.Unsupported
        }

        val resolvedName = name?.takeIf { it.isNotBlank() }
            ?: shortName?.takeIf { it.isNotBlank() }
            ?: sym

        val normalizedStrike = if (seg == SEGMENT_NSE_FO || seg == SEGMENT_BSE_FO) {
            strikePrice?.takeIf { it > 0.0 }
        } else {
            null
        }
        val normalizedExpiry = if (seg == SEGMENT_NSE_FO || seg == SEGMENT_BSE_FO) {
            expiry?.takeIf { it > 0L }
        } else {
            null
        }

        return ReadOutcome.Accepted(
            UpstoxInstrumentEntity(
                instrumentKey = key,
                tradingSymbol = sym,
                exchange = exch,
                segment = seg,
                instrumentType = type,
                isin = isin,
                name = resolvedName,
                expiry = normalizedExpiry,
                strikePrice = normalizedStrike,
                lastSyncedEpochMs = syncedEpochMs
            )
        )
    }

    fun isSupportedInstrument(
        segment: String,
        instrumentType: String,
        includeFnO: Boolean = false
    ): Boolean {
        val seg = segment.trim().uppercase(Locale.US)
        val type = instrumentType.trim().uppercase(Locale.US)
        return when (seg) {
            SEGMENT_NSE_INDEX, SEGMENT_BSE_INDEX -> type in SUPPORTED_INDEX_TYPES
            SEGMENT_NSE_EQ -> type in SUPPORTED_NSE_EQ_TYPES
            SEGMENT_BSE_EQ -> type in SUPPORTED_BSE_EQ_TYPES
            SEGMENT_NSE_FO, SEGMENT_BSE_FO -> includeFnO && type in SUPPORTED_FO_TYPES
            else -> false
        }
    }

    private fun inferExchangeFromSegment(segment: String): String? {
        return when {
            segment.startsWith("NSE") -> "NSE"
            segment.startsWith("BSE") -> "BSE"
            else -> null
        }
    }

    private fun readNullableString(reader: JsonReader): String? {
        return when (reader.peek()) {
            JsonReader.Token.NULL -> {
                reader.nextNull<Any>()
                null
            }
            JsonReader.Token.STRING -> reader.nextString()
            JsonReader.Token.NUMBER -> reader.nextString()
            else -> {
                reader.skipValue()
                null
            }
        }
    }

    private fun readNullableDouble(reader: JsonReader): Double? {
        return when (reader.peek()) {
            JsonReader.Token.NULL -> {
                reader.nextNull<Any>()
                null
            }
            JsonReader.Token.NUMBER -> reader.nextDouble().takeIf { !it.isNaN() && !it.isInfinite() }
            JsonReader.Token.STRING -> reader.nextString().trim().toDoubleOrNull()
            else -> {
                reader.skipValue()
                null
            }
        }
    }

    private fun readNullableExpiry(reader: JsonReader, isoFormatter: SimpleDateFormat): Long? {
        return when (reader.peek()) {
            JsonReader.Token.NULL -> {
                reader.nextNull<Any>()
                null
            }
            JsonReader.Token.NUMBER -> {
                val value = runCatching { reader.nextLong() }.getOrElse {
                    reader.nextDouble().toLong()
                }
                value.takeIf { it > 0L }
            }
            JsonReader.Token.STRING -> {
                val raw = reader.nextString().trim()
                if (raw.isEmpty()) return null
                raw.toLongOrNull()?.takeIf { it > 0L }
                    ?: runCatching { isoFormatter.parse(raw)?.time }.getOrNull()?.takeIf { it > 0L }
            }
            else -> {
                reader.skipValue()
                null
            }
        }
    }
}
