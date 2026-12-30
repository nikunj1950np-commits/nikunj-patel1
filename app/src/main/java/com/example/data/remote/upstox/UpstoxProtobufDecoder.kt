package com.example.data.remote.upstox

import android.util.Log
import java.io.ByteArrayOutputStream

/**
 * Validated Protocol Buffer wire-format decoder and encoder for the official
 * Upstox MarketDataFeedV3.proto schema.
 *
 * References official Upstox MarketDataFeedV3.proto:
 * - FeedResponse (Type type = 1; map<string, Feed> feeds = 2; int64 current_ts = 3;)
 * - Feed (oneof: ltpc = 1; full_feed = 2; option_greeks = 3;)
 * - LTPC (double ltp = 1; int64 ltt = 2; int64 ltq = 3; double cp = 4;)
 * - FullFeed (MarketFullFeed market_ff = 1; IndexFullFeed index_ff = 2;)
 * - IndexFullFeed (LTPC ltpc = 1; MarketOHLC market_ohlc = 2; int64 timestamp = 3;)
 * - MarketFullFeed (LTPC ltpc = 1; MarketLevel market_level = 2; MarketOHLC market_ohlc = 3;
 *                   int64 timestamp = 4; int64 total_quantity_traded = 5; int64 open_interest = 6;)
 */
object UpstoxProtobufDecoder {

    private const val TAG = "UpstoxProtobufDecoder"

    fun decodeFeedResponse(bytes: ByteArray): List<UpstoxTick> {
        if (bytes.isEmpty()) return emptyList()
        val rawTicks = mutableListOf<UpstoxTick>()
        var feedCurrentTs = 0L
        val reader = ProtobufReader(bytes)

        try {
            while (reader.hasMore()) {
                val tag = reader.readVarint()
                val fieldNum = (tag ushr 3).toInt()
                val wireType = (tag and 0x07L).toInt()

                when (fieldNum) {
                    1 -> { // Type type (enum, varint)
                        reader.skipField(wireType)
                    }
                    2 -> { // map<string, Feed> feeds
                        if (wireType == 2) {
                            val mapEntryReader = reader.readSubReader()
                            val tick = decodeFeedMapEntry(mapEntryReader)
                            if (tick != null) {
                                rawTicks.add(tick)
                            }
                        } else {
                            reader.skipField(wireType)
                        }
                    }
                    3 -> { // int64 current_ts
                        if (wireType == 0) {
                            val ts = reader.readVarint()
                            if (ts > 0L) feedCurrentTs = ts
                        } else {
                            reader.skipField(wireType)
                        }
                    }
                    else -> reader.skipField(wireType)
                }
            }
        } catch (e: Exception) {
            try {
                Log.w(TAG, "Error decoding Upstox FeedResponse protobuf binary: ${e.message}")
            } catch (_: Throwable) {}
        }

        // Only use FeedResponse.current_ts when per-feed LTT/timestamp is absent; never use System.currentTimeMillis()
        return rawTicks.map { tick ->
            if (tick.timestampEpochMs <= 0L && feedCurrentTs > 0L) {
                tick.copy(timestampEpochMs = feedCurrentTs)
            } else {
                tick
            }
        }
    }

    private fun decodeFeedMapEntry(reader: ProtobufReader): UpstoxTick? {
        var key = ""
        var parsedTick: UpstoxTick? = null

        while (reader.hasMore()) {
            val tag = reader.readVarint()
            val fieldNum = (tag ushr 3).toInt()
            val wireType = (tag and 0x07L).toInt()

            when (fieldNum) {
                1 -> { // map key: instrumentKey (string)
                    if (wireType == 2) {
                        key = reader.readString()
                    } else reader.skipField(wireType)
                }
                2 -> { // map value: Feed message
                    if (wireType == 2) {
                        val feedReader = reader.readSubReader()
                        parsedTick = decodeFeedMessage(feedReader, key)
                    } else reader.skipField(wireType)
                }
                else -> reader.skipField(wireType)
            }
        }

        return parsedTick?.copy(instrumentKey = key.ifBlank { parsedTick.instrumentKey })
    }

    private fun decodeFeedMessage(reader: ProtobufReader, key: String): UpstoxTick? {
        var result: UpstoxTick? = null

        while (reader.hasMore()) {
            val tag = reader.readVarint()
            val fieldNum = (tag ushr 3).toInt()
            val wireType = (tag and 0x07L).toInt()

            when (fieldNum) {
                1 -> { // LTPC ltpc
                    if (wireType == 2) {
                        val ltpc = decodeLtpc(reader.readSubReader())
                        result = UpstoxTick(
                            instrumentKey = key,
                            ltp = ltpc.ltp,
                            volume = ltpc.ltq,
                            timestampEpochMs = if (ltpc.ltt > 0L) ltpc.ltt else 0L,
                            closePrice = ltpc.cp
                        )
                    } else reader.skipField(wireType)
                }
                2 -> { // FullFeed full_feed
                    if (wireType == 2) {
                        val ffReader = reader.readSubReader()
                        result = decodeFullFeed(ffReader, key)
                    } else reader.skipField(wireType)
                }
                3 -> { // FirstLevelWithGreeks first_level_with_greeks
                    if (wireType == 2) {
                        result = decodeFirstLevelWithGreeks(reader.readSubReader(), key)
                    } else reader.skipField(wireType)
                }
                else -> reader.skipField(wireType)
            }
        }
        return result
    }

    private fun decodeFullFeed(reader: ProtobufReader, key: String): UpstoxTick? {
        var tick: UpstoxTick? = null

        while (reader.hasMore()) {
            val tag = reader.readVarint()
            val fieldNum = (tag ushr 3).toInt()
            val wireType = (tag and 0x07L).toInt()

            when (fieldNum) {
                1 -> { // MarketFullFeed market_ff
                    if (wireType == 2) {
                        tick = decodeMarketFullFeed(reader.readSubReader(), key)
                    } else reader.skipField(wireType)
                }
                2 -> { // IndexFullFeed index_ff
                    if (wireType == 2) {
                        tick = decodeIndexFullFeed(reader.readSubReader(), key)
                    } else reader.skipField(wireType)
                }
                else -> reader.skipField(wireType)
            }
        }
        return tick
    }

    private fun decodeIndexFullFeed(reader: ProtobufReader, key: String): UpstoxTick {
        var ltpc = ParsedLtpc()
        var timestamp = 0L

        while (reader.hasMore()) {
            val tag = reader.readVarint()
            val fieldNum = (tag ushr 3).toInt()
            val wireType = (tag and 0x07L).toInt()

            when (fieldNum) {
                1 -> { // LTPC ltpc
                    if (wireType == 2) {
                        ltpc = decodeLtpc(reader.readSubReader())
                    } else reader.skipField(wireType)
                }
                3 -> { // int64 timestamp
                    if (wireType == 0) {
                        timestamp = reader.readVarint()
                    } else reader.skipField(wireType)
                }
                else -> reader.skipField(wireType)
            }
        }

        val effectiveTs = when {
            ltpc.ltt > 0L -> ltpc.ltt
            timestamp > 0L -> timestamp
            else -> 0L
        }

        return UpstoxTick(
            instrumentKey = key,
            ltp = ltpc.ltp,
            volume = ltpc.ltq,
            timestampEpochMs = effectiveTs,
            closePrice = ltpc.cp
        )
    }

    private fun decodeMarketFullFeed(reader: ProtobufReader, key: String): UpstoxTick {
        var ltpc = ParsedLtpc()
        var timestamp = 0L
        var totalQty = 0L
        var openInterest = 0L
        var bestBid: Double? = null
        var bestAsk: Double? = null
        var greeks: ParsedGreeks? = null

        while (reader.hasMore()) {
            val tag = reader.readVarint()
            val fieldNum = (tag ushr 3).toInt()
            val wireType = (tag and 0x07L).toInt()

            when (fieldNum) {
                1 -> { // LTPC ltpc
                    if (wireType == 2) {
                        ltpc = decodeLtpc(reader.readSubReader())
                    } else reader.skipField(wireType)
                }
                2 -> { // MarketLevel market_level
                    if (wireType == 2) {
                        val (b, a) = decodeMarketLevel(reader.readSubReader())
                        bestBid = b
                        bestAsk = a
                    } else reader.skipField(wireType)
                }
                3 -> { // OptionGreeks in V3 MarketFullFeed (wire-type safe; MarketOHLC uses wireType 2 subfields and yields nulls)
                    if (wireType == 2) {
                        val parsed = decodeOptionGreeks(reader.readSubReader())
                        if (parsed.hasAnyValue()) greeks = parsed
                    } else reader.skipField(wireType)
                }
                4 -> { // int64 timestamp
                    if (wireType == 0) timestamp = reader.readVarint()
                    else reader.skipField(wireType)
                }
                5 -> { // int64 total_quantity_traded
                    if (wireType == 0) totalQty = reader.readVarint()
                    else reader.skipField(wireType)
                }
                6 -> { // int64 open_interest
                    if (wireType == 0) openInterest = reader.readVarint()
                    else reader.skipField(wireType)
                }
                else -> reader.skipField(wireType)
            }
        }

        val effectiveTs = when {
            ltpc.ltt > 0L -> ltpc.ltt
            timestamp > 0L -> timestamp
            else -> 0L
        }

        return UpstoxTick(
            instrumentKey = key,
            ltp = ltpc.ltp,
            volume = if (totalQty > 0L) totalQty else ltpc.ltq,
            timestampEpochMs = effectiveTs,
            bid = bestBid,
            ask = bestAsk,
            openInterest = if (openInterest > 0L) openInterest else null,
            closePrice = ltpc.cp,
            delta = greeks?.delta,
            gamma = greeks?.gamma,
            theta = greeks?.theta,
            vega = greeks?.vega,
            rho = greeks?.rho,
            iv = greeks?.iv
        )
    }

    private data class ParsedGreeks(
        val delta: Double? = null,
        val theta: Double? = null,
        val gamma: Double? = null,
        val vega: Double? = null,
        val rho: Double? = null,
        val iv: Double? = null
    ) {
        fun hasAnyValue(): Boolean =
            delta != null || theta != null || gamma != null || vega != null || rho != null || iv != null
    }

    private fun decodeFirstLevelWithGreeks(reader: ProtobufReader, key: String): UpstoxTick {
        var ltpc = ParsedLtpc()
        var bestBid: Double? = null
        var bestAsk: Double? = null
        var greeks = ParsedGreeks()
        var vtt = 0L
        var oi = 0L
        var topLevelIv: Double? = null

        while (reader.hasMore()) {
            val tag = reader.readVarint()
            val fieldNum = (tag ushr 3).toInt()
            val wireType = (tag and 0x07L).toInt()

            when (fieldNum) {
                1 -> { // LTPC ltpc
                    if (wireType == 2) ltpc = decodeLtpc(reader.readSubReader())
                    else reader.skipField(wireType)
                }
                2 -> { // Quote firstDepth
                    if (wireType == 2) {
                        val (b, a) = decodeFirstDepthQuote(reader.readSubReader())
                        bestBid = b
                        bestAsk = a
                    } else reader.skipField(wireType)
                }
                3 -> { // OptionGreeks optionGreeks
                    if (wireType == 2) greeks = decodeOptionGreeks(reader.readSubReader())
                    else reader.skipField(wireType)
                }
                4 -> { // int64 vtt (volume traded today)
                    if (wireType == 0) vtt = reader.readVarint()
                    else reader.skipField(wireType)
                }
                5 -> { // int64 oi (open interest)
                    if (wireType == 0) oi = reader.readVarint()
                    else reader.skipField(wireType)
                }
                6 -> { // double iv
                    if (wireType == 1) topLevelIv = reader.readDouble().takeIf { it.isFinite() && it >= 0.0 }
                    else reader.skipField(wireType)
                }
                else -> reader.skipField(wireType)
            }
        }

        return UpstoxTick(
            instrumentKey = key,
            ltp = ltpc.ltp,
            volume = if (vtt > 0L) vtt else ltpc.ltq,
            timestampEpochMs = if (ltpc.ltt > 0L) ltpc.ltt else 0L,
            bid = bestBid,
            ask = bestAsk,
            openInterest = if (oi > 0L) oi else null,
            closePrice = ltpc.cp,
            delta = greeks.delta,
            gamma = greeks.gamma,
            theta = greeks.theta,
            vega = greeks.vega,
            rho = greeks.rho,
            iv = topLevelIv ?: greeks.iv
        )
    }

    private fun decodeOptionGreeks(reader: ProtobufReader): ParsedGreeks {
        var delta: Double? = null
        var theta: Double? = null
        var gamma: Double? = null
        var vega: Double? = null
        var rho: Double? = null
        var iv: Double? = null

        while (reader.hasMore()) {
            val tag = reader.readVarint()
            val fieldNum = (tag ushr 3).toInt()
            val wireType = (tag and 0x07L).toInt()

            when (fieldNum) {
                1 -> if (wireType == 1) delta = reader.readDouble().takeIf { it.isFinite() } else reader.skipField(wireType)
                2 -> if (wireType == 1) theta = reader.readDouble().takeIf { it.isFinite() } else reader.skipField(wireType)
                3 -> if (wireType == 1) gamma = reader.readDouble().takeIf { it.isFinite() } else reader.skipField(wireType)
                4 -> if (wireType == 1) vega = reader.readDouble().takeIf { it.isFinite() } else reader.skipField(wireType)
                5 -> if (wireType == 1) rho = reader.readDouble().takeIf { it.isFinite() } else reader.skipField(wireType)
                6 -> if (wireType == 1) iv = reader.readDouble().takeIf { it.isFinite() && it >= 0.0 } else reader.skipField(wireType)
                else -> reader.skipField(wireType)
            }
        }
        return ParsedGreeks(delta = delta, theta = theta, gamma = gamma, vega = vega, rho = rho, iv = iv)
    }

    private fun decodeFirstDepthQuote(reader: ProtobufReader): Pair<Double?, Double?> {
        var bidP: Double? = null
        var askP: Double? = null
        while (reader.hasMore()) {
            val tag = reader.readVarint()
            val fieldNum = (tag ushr 3).toInt()
            val wireType = (tag and 0x07L).toInt()
            when (fieldNum) {
                2 -> if (wireType == 1) bidP = reader.readDouble().takeIf { it.isFinite() && it > 0.0 } else reader.skipField(wireType)
                4 -> if (wireType == 1) askP = reader.readDouble().takeIf { it.isFinite() && it > 0.0 } else reader.skipField(wireType)
                else -> reader.skipField(wireType)
            }
        }
        return bidP to askP
    }

    private data class ParsedLtpc(
        val ltp: Double = 0.0,
        val ltt: Long = 0L,
        val ltq: Long = 0L,
        val cp: Double? = null
    )

    private fun decodeLtpc(reader: ProtobufReader): ParsedLtpc {
        var ltp = 0.0
        var ltt = 0L
        var ltq = 0L
        var cp: Double? = null

        while (reader.hasMore()) {
            val tag = reader.readVarint()
            val fieldNum = (tag ushr 3).toInt()
            val wireType = (tag and 0x07L).toInt()

            when (fieldNum) {
                1 -> { // double ltp (wire type 1)
                    if (wireType == 1) ltp = reader.readDouble()
                    else reader.skipField(wireType)
                }
                2 -> { // int64 ltt (wire type 0)
                    if (wireType == 0) ltt = reader.readVarint()
                    else reader.skipField(wireType)
                }
                3 -> { // int64 ltq (wire type 0)
                    if (wireType == 0) ltq = reader.readVarint()
                    else reader.skipField(wireType)
                }
                4 -> { // double cp (wire type 1)
                    if (wireType == 1) cp = reader.readDouble()
                    else reader.skipField(wireType)
                }
                else -> reader.skipField(wireType)
            }
        }
        return ParsedLtpc(ltp, ltt, ltq, cp)
    }

    private fun decodeMarketLevel(reader: ProtobufReader): Pair<Double?, Double?> {
        var bestBid: Double? = null
        var bestAsk: Double? = null

        while (reader.hasMore()) {
            val tag = reader.readVarint()
            val fieldNum = (tag ushr 3).toInt()
            val wireType = (tag and 0x07L).toInt()

            when (fieldNum) {
                1 -> { // repeated Quote bid
                    if (wireType == 2 && bestBid == null) {
                        bestBid = decodeQuotePrice(reader.readSubReader())
                    } else reader.skipField(wireType)
                }
                2 -> { // repeated Quote ask
                    if (wireType == 2 && bestAsk == null) {
                        bestAsk = decodeQuotePrice(reader.readSubReader())
                    } else reader.skipField(wireType)
                }
                else -> reader.skipField(wireType)
            }
        }
        return bestBid to bestAsk
    }

    private fun decodeQuotePrice(reader: ProtobufReader): Double? {
        var price: Double? = null
        while (reader.hasMore()) {
            val tag = reader.readVarint()
            val fieldNum = (tag ushr 3).toInt()
            val wireType = (tag and 0x07L).toInt()

            when (fieldNum) {
                2 -> { // double price
                    if (wireType == 1) price = reader.readDouble()
                    else reader.skipField(wireType)
                }
                else -> reader.skipField(wireType)
            }
        }
        return price
    }
}

/**
 * Low-level binary Protocol Buffer wire-format stream reader.
 */
class ProtobufReader(
    private val buffer: ByteArray,
    private val start: Int = 0,
    private val end: Int = buffer.size
) {
    private var pos = start

    fun hasMore(): Boolean = pos < end

    fun readVarint(): Long {
        var result = 0L
        var shift = 0
        while (pos < end && shift < 64) {
            val b = buffer[pos++].toLong()
            result = result or ((b and 0x7FL) shl shift)
            if ((b and 0x80L) == 0L) {
                return result
            }
            shift += 7
        }
        return result
    }

    fun readFixed64(): Long {
        if (pos + 8 > end) throw IndexOutOfBoundsException("Buffer underflow reading fixed64")
        var result = 0L
        for (i in 0..7) {
            result = result or ((buffer[pos++].toLong() and 0xFFL) shl (i * 8))
        }
        return result
    }

    fun readDouble(): Double = Double.fromBits(readFixed64())

    fun readBytes(): ByteArray {
        val len = readVarint().toInt()
        if (pos + len > end) throw IndexOutOfBoundsException("Buffer underflow reading bytes length $len")
        val bytes = buffer.copyOfRange(pos, pos + len)
        pos += len
        return bytes
    }

    fun readString(): String {
        val bytes = readBytes()
        return String(bytes, Charsets.UTF_8)
    }

    fun readSubReader(): ProtobufReader {
        val len = readVarint().toInt()
        if (pos + len > end) throw IndexOutOfBoundsException("Buffer underflow reading sub-reader length $len")
        val sub = ProtobufReader(buffer, pos, pos + len)
        pos += len
        return sub
    }

    fun skipField(wireType: Int) {
        when (wireType) {
            0 -> readVarint()
            1 -> { pos = (pos + 8).coerceAtMost(end) }
            2 -> {
                val len = readVarint().toInt()
                pos = (pos + len).coerceAtMost(end)
            }
            5 -> { pos = (pos + 4).coerceAtMost(end) }
            else -> { pos = end }
        }
    }
}

/**
 * Helper to encode official schema-compatible protobuf test messages for unit tests.
 */
object UpstoxProtobufTestHelper {

    fun encodeLtpcResponse(instrumentKey: String, ltp: Double, ltt: Long, cp: Double): ByteArray {
        // LTPC message
        val ltpcWriter = ProtobufWriter()
        ltpcWriter.writeDouble(1, ltp)
        ltpcWriter.writeVarint(2, ltt)
        ltpcWriter.writeVarint(3, 100L) // ltq
        ltpcWriter.writeDouble(4, cp)

        // Feed message
        val feedWriter = ProtobufWriter()
        feedWriter.writeMessage(1, ltpcWriter.toByteArray()) // field 1 = ltpc

        // Map entry message: key = 1, value = 2
        val mapWriter = ProtobufWriter()
        mapWriter.writeString(1, instrumentKey)
        mapWriter.writeMessage(2, feedWriter.toByteArray())

        // FeedResponse message: type = 1, feeds = 2, current_ts = 3
        val responseWriter = ProtobufWriter()
        responseWriter.writeVarint(1, 1L) // live_feed
        responseWriter.writeMessage(2, mapWriter.toByteArray())
        responseWriter.writeVarint(3, ltt)

        return responseWriter.toByteArray()
    }

    fun encodeIndexFullFeedResponse(instrumentKey: String, ltp: Double, ltt: Long, cp: Double): ByteArray {
        // LTPC inside IndexFullFeed
        val ltpcWriter = ProtobufWriter()
        ltpcWriter.writeDouble(1, ltp)
        ltpcWriter.writeVarint(2, ltt)
        ltpcWriter.writeDouble(4, cp)

        // IndexFullFeed message
        val indexFfWriter = ProtobufWriter()
        indexFfWriter.writeMessage(1, ltpcWriter.toByteArray())
        indexFfWriter.writeVarint(3, ltt)

        // FullFeed message
        val fullFeedWriter = ProtobufWriter()
        fullFeedWriter.writeMessage(2, indexFfWriter.toByteArray()) // field 2 = index_ff

        // Feed message
        val feedWriter = ProtobufWriter()
        feedWriter.writeMessage(2, fullFeedWriter.toByteArray()) // field 2 = full_feed

        // Map entry message
        val mapWriter = ProtobufWriter()
        mapWriter.writeString(1, instrumentKey)
        mapWriter.writeMessage(2, feedWriter.toByteArray())

        // FeedResponse
        val responseWriter = ProtobufWriter()
        responseWriter.writeVarint(1, 1L)
        responseWriter.writeMessage(2, mapWriter.toByteArray())
        responseWriter.writeVarint(3, ltt)

        return responseWriter.toByteArray()
    }
}

/**
 * Binary protobuf message writer for test vector generation.
 */
class ProtobufWriter {
    private val baos = ByteArrayOutputStream()

    fun writeTag(fieldNumber: Int, wireType: Int) {
        writeVarintRaw(((fieldNumber shl 3) or wireType).toLong())
    }

    fun writeVarint(fieldNumber: Int, value: Long) {
        writeTag(fieldNumber, 0)
        writeVarintRaw(value)
    }

    fun writeVarintRaw(value: Long) {
        var v = value
        while ((v and 0x7FL.inv()) != 0L) {
            baos.write(((v and 0x7F) or 0x80).toInt())
            v = v ushr 7
        }
        baos.write((v and 0x7F).toInt())
    }

    fun writeDouble(fieldNumber: Int, value: Double) {
        writeTag(fieldNumber, 1)
        val bits = value.toBits()
        for (i in 0..7) {
            baos.write(((bits ushr (i * 8)) and 0xFF).toInt())
        }
    }

    fun writeString(fieldNumber: Int, value: String) {
        val b = value.toByteArray(Charsets.UTF_8)
        writeTag(fieldNumber, 2)
        writeVarintRaw(b.size.toLong())
        baos.write(b)
    }

    fun writeMessage(fieldNumber: Int, messageBytes: ByteArray) {
        writeTag(fieldNumber, 2)
        writeVarintRaw(messageBytes.size.toLong())
        baos.write(messageBytes)
    }

    fun toByteArray(): ByteArray = baos.toByteArray()
}
