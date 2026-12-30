package com.example.data.remote.upstox

import com.example.domain.engine.MarketSessionEngine
import com.example.domain.engine.OhlcvBar
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Distinguishes locally aggregated WebSocket tick candles from official exchange OHLC candles.
 */
enum class CandleOrigin(val labelEn: String, val labelHi: String) {
    LOCALLY_AGGREGATED_UPSTOX_TICKS(
        "Locally Aggregated (Upstox V3 Ticks)",
        "लोकल एग्रीगेटेड (Upstox V3 टिक्स)"
    ),
    OFFICIAL_EXCHANGE_OHLC(
        "Official Exchange OHLC",
        "आधिकारिक एक्सचेंज OHLC"
    )
}

/**
 * Coverage and integrity state for a locally aggregated tick candle series.
 */
enum class CandleSeriesStatus(val labelEn: String, val labelHi: String) {
    UNAVAILABLE("UNAVAILABLE", "अनुपलब्ध"),
    FORMING("FORMING", "बन रही है"),
    LIVE_COMPLETE("LIVE", "लाइव"),
    INCOMPLETE("INCOMPLETE", "अपूर्ण"),
    STALE("STALE", "पुराना डेटा"),
    DISCONNECTED("DISCONNECTED", "डिस्कनेक्टेड"),
    MARKET_CLOSED("MARKET CLOSED", "बाजार बंद")
}

enum class TickRejectionReason {
    UNSUPPORTED_INSTRUMENT,
    INVALID_LTP,
    INVALID_OR_MISSING_TIMESTAMP,
    FUTURE_TIMESTAMP,
    OUTSIDE_MARKET_HOURS,
    OUT_OF_ORDER_TICK,
    DUPLICATE_TICK
}

data class TickIngestionResult(
    val accepted: Boolean,
    val rejectionReason: TickRejectionReason? = null
)

/**
 * Timestamp-aligned IST OHLC candle built strictly from validated Upstox V3 WebSocket ticks.
 * Volume is kept null (and [isVolumeAvailable] = false) when reliable index volume is absent.
 */
data class AggregatedUpstoxCandle(
    val instrumentKey: String,
    val timeframeMinutes: Int,
    val bucketStartEpochMs: Long,
    val bucketEndEpochMs: Long,
    val open: Double,
    val high: Double,
    val low: Double,
    val close: Double,
    val lastTickTimestampEpochMs: Long,
    val tickCount: Int,
    val volume: Long? = null,
    val isVolumeAvailable: Boolean = false,
    val isClosed: Boolean = false,
    val isIncomplete: Boolean = false,
    val incompleteReason: String? = null,
    val origin: CandleOrigin = CandleOrigin.LOCALLY_AGGREGATED_UPSTOX_TICKS
) {
    fun toOhlcvBar(): OhlcvBar = OhlcvBar(
        timestampSec = bucketStartEpochMs / 1000L,
        open = open,
        high = high,
        low = low,
        close = close,
        volume = if (isVolumeAvailable) (volume ?: 0L) else 0L
    )
}

/**
 * Immutable snapshot for an (instrumentKey, timeframeMinutes) series.
 */
data class AggregatedTimeframeSnapshot(
    val instrumentKey: String,
    val timeframeMinutes: Int,
    val completedCandles: List<AggregatedUpstoxCandle> = emptyList(),
    val formingCandle: AggregatedUpstoxCandle? = null,
    val status: CandleSeriesStatus = CandleSeriesStatus.UNAVAILABLE,
    val hasIncompleteCandlesInRecentWindow: Boolean = false,
    val hasMissingIntervalsInRecentWindow: Boolean = false,
    val lastTickTimestampEpochMs: Long = 0L,
    val origin: CandleOrigin = CandleOrigin.LOCALLY_AGGREGATED_UPSTOX_TICKS
) {
    val validCompletedCandles: List<AggregatedUpstoxCandle>
        get() = completedCandles.filter { it.isClosed && !it.isIncomplete }

    val lastClosedCandle: AggregatedUpstoxCandle?
        get() = completedCandles.lastOrNull()

    val isVolumeAvailable: Boolean
        get() = completedCandles.any { it.isVolumeAvailable } || (formingCandle?.isVolumeAvailable == true)

    val incompleteCount: Int
        get() = completedCandles.count { it.isIncomplete } + (if (formingCandle?.isIncomplete == true) 1 else 0)
}

/**
 * Production-grade, read-only IST tick-to-candle aggregation engine for Upstox V3 WebSocket feeds.
 *
 * Supported core index instruments:
 * - NSE_INDEX|Nifty 50
 * - NSE_INDEX|Nifty Bank
 * - BSE_INDEX|SENSEX
 *
 * Guarantees:
 * - Aligns buckets strictly to Asia/Kolkata (IST) 3-minute and 15-minute market intervals (09:15–15:30 IST).
 * - Never substitutes System.currentTimeMillis() for missing feed/exchange timestamps.
 * - Never fabricates volume for spot index ticks where exchange volume is absent.
 * - Rejects invalid LTP, out-of-order ticks, duplicate ticks, future timestamps, and out-of-hours ticks.
 * - Marks active candles incomplete on WebSocket disconnect, mid-interval joins, or intra-candle tick gaps.
 * - Never silently fills missing intervals after reconnection.
 * - Explicitly distinguishes locally aggregated tick candles from official exchange OHLC.
 */
class UpstoxCandleAggregator(
    private val maxIntraCandleGapMs: Long = DEFAULT_MAX_INTRA_CANDLE_GAP_MS,
    private val maxFutureSkewMs: Long = DEFAULT_MAX_FUTURE_SKEW_MS,
    private val maxCandlesRetained: Int = DEFAULT_MAX_CANDLES_RETAINED
) {
    private val lock = Any()

    private class MutableBucket(
        val instrumentKey: String,
        val timeframeMinutes: Int,
        val bucketStartMs: Long,
        val bucketEndMs: Long,
        val open: Double,
        var high: Double,
        var low: Double,
        var close: Double,
        var lastTickMs: Long,
        var tickCount: Int,
        var isVolumeAvailable: Boolean,
        var accumulatedVolume: Long,
        var lastObservedCumulativeVol: Long,
        var isIncomplete: Boolean,
        var incompleteReason: String?
    ) {
        fun toImmutable(isClosed: Boolean): AggregatedUpstoxCandle = AggregatedUpstoxCandle(
            instrumentKey = instrumentKey,
            timeframeMinutes = timeframeMinutes,
            bucketStartEpochMs = bucketStartMs,
            bucketEndEpochMs = bucketEndMs,
            open = open,
            high = high,
            low = low,
            close = close,
            lastTickTimestampEpochMs = lastTickMs,
            tickCount = tickCount,
            volume = if (isVolumeAvailable) accumulatedVolume else null,
            isVolumeAvailable = isVolumeAvailable,
            isClosed = isClosed,
            isIncomplete = isIncomplete,
            incompleteReason = incompleteReason,
            origin = CandleOrigin.LOCALLY_AGGREGATED_UPSTOX_TICKS
        )
    }

    private val defaultCoreCandleKeys = setOf(
        UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_50,
        UpstoxInstrumentMapping.UPSTOX_KEY_NIFTY_BANK,
        UpstoxInstrumentMapping.UPSTOX_KEY_SENSEX
    )
    private val defaultCoreTimeframes = listOf(TIMEFRAME_3M, TIMEFRAME_15M)
    private val candleEnabledKeys = LinkedHashSet<String>(defaultCoreCandleKeys)
    private val timeframesByKey = HashMap<String, List<Int>>().apply {
        defaultCoreCandleKeys.forEach { put(it, defaultCoreTimeframes) }
    }

    private val lastAcceptedTickByInstrument = HashMap<String, UpstoxTick>()
    private val completedBySeries = HashMap<Pair<String, Int>, MutableList<AggregatedUpstoxCandle>>()
    private val formingBySeries = HashMap<Pair<String, Int>, MutableBucket>()
    private var isConnected = false
    private var hadDisconnectSinceLastCleanBucket = HashMap<Pair<String, Int>, Boolean>()
    private var lastDisconnectEpochMs: Long = 0L

    private val _acceptedTickCount = MutableStateFlow(0L)
    val acceptedTickCount: StateFlow<Long> = _acceptedTickCount.asStateFlow()

    private val _rejectedTickCount = MutableStateFlow(0L)
    val rejectedTickCount: StateFlow<Long> = _rejectedTickCount.asStateFlow()

    private val _lastRejectionReason = MutableStateFlow<TickRejectionReason?>(null)
    val lastRejectionReason: StateFlow<TickRejectionReason?> = _lastRejectionReason.asStateFlow()

    private val _snapshots = MutableStateFlow<Map<Pair<String, Int>, AggregatedTimeframeSnapshot>>(emptyMap())
    val snapshots: StateFlow<Map<Pair<String, Int>, AggregatedTimeframeSnapshot>> = _snapshots.asStateFlow()

    fun isCandleEnabled(instrumentKey: String): Boolean {
        synchronized(lock) {
            return candleEnabledKeys.contains(instrumentKey)
        }
    }

    fun getCandleEnabledInstruments(): Set<String> {
        synchronized(lock) {
            return candleEnabledKeys.toSet()
        }
    }

    fun enableCandleInstrument(
        instrumentKey: String,
        nowEpochMs: Long = System.currentTimeMillis(),
        instrumentTimeframes: List<Int> = defaultCoreTimeframes
    ) {
        val cleaned = instrumentKey.trim()
        if (cleaned.isEmpty()) return
        val normalizedTfs = instrumentTimeframes.filter { it in setOf(TIMEFRAME_3M, TIMEFRAME_5M, TIMEFRAME_15M) }
            .distinct()
            .ifEmpty { defaultCoreTimeframes }
        synchronized(lock) {
            val added = candleEnabledKeys.add(cleaned)
            val prevTfs = timeframesByKey[cleaned]
            timeframesByKey[cleaned] = normalizedTfs
            if (added || prevTfs != normalizedTfs) {
                publishSnapshotsLocked(nowEpochMs)
            }
        }
    }

    fun disableCandleInstrument(instrumentKey: String, nowEpochMs: Long = System.currentTimeMillis()) {
        val cleaned = instrumentKey.trim()
        if (cleaned in defaultCoreCandleKeys) return
        synchronized(lock) {
            if (candleEnabledKeys.remove(cleaned)) {
                val tfs = timeframesByKey.remove(cleaned) ?: ALL_SUPPORTED_TIMEFRAMES
                (tfs + ALL_SUPPORTED_TIMEFRAMES).distinct().forEach { tf ->
                    formingBySeries.remove(cleaned to tf)
                    completedBySeries.remove(cleaned to tf)
                    hadDisconnectSinceLastCleanBucket.remove(cleaned to tf)
                }
                lastAcceptedTickByInstrument.remove(cleaned)
                publishSnapshotsLocked(nowEpochMs)
            }
        }
    }

    fun setCandleEnabledInstruments(keys: Set<String>, nowEpochMs: Long = System.currentTimeMillis()) {
        synchronized(lock) {
            val target = LinkedHashSet<String>(defaultCoreCandleKeys)
            keys.forEach { k ->
                val cleaned = k.trim()
                if (cleaned.isNotEmpty()) target.add(cleaned)
            }
            val removed = candleEnabledKeys.filter { it !in target }
            candleEnabledKeys.clear()
            candleEnabledKeys.addAll(target)
            target.forEach { k ->
                if (!timeframesByKey.containsKey(k)) {
                    timeframesByKey[k] = defaultCoreTimeframes
                }
            }
            removed.forEach { key ->
                timeframesByKey.remove(key)
                ALL_SUPPORTED_TIMEFRAMES.forEach { tf ->
                    formingBySeries.remove(key to tf)
                    completedBySeries.remove(key to tf)
                    hadDisconnectSinceLastCleanBucket.remove(key to tf)
                }
                lastAcceptedTickByInstrument.remove(key)
            }
            publishSnapshotsLocked(nowEpochMs)
        }
    }

    fun onConnected(nowEpochMs: Long) {
        synchronized(lock) {
            isConnected = true
            // Finalize any old buckets that expired while disconnected without filling missing gaps
            finalizeDueBucketsLocked(nowEpochMs)
            publishSnapshotsLocked(nowEpochMs)
        }
    }

    fun onDisconnected(nowEpochMs: Long) {
        synchronized(lock) {
            isConnected = false
            lastDisconnectEpochMs = nowEpochMs
            formingBySeries.forEach { (seriesKey, bucket) ->
                bucket.isIncomplete = true
                if (bucket.incompleteReason.isNullOrBlank()) {
                    bucket.incompleteReason = "WebSocket disconnected during candle formation"
                }
                hadDisconnectSinceLastCleanBucket[seriesKey] = true
            }
            publishSnapshotsLocked(nowEpochMs)
        }
    }

    fun onTick(tick: UpstoxTick, nowEpochMs: Long = System.currentTimeMillis()): TickIngestionResult {
        synchronized(lock) {
            isConnected = true
            val rejection = validateTickLocked(tick, nowEpochMs)
            if (rejection != null) {
                _rejectedTickCount.value = _rejectedTickCount.value + 1L
                _lastRejectionReason.value = rejection
                // If an end-of-day (>= 15:30 IST) tick arrives on a trading day, close due session candles
                if (rejection == TickRejectionReason.OUTSIDE_MARKET_HOURS && tick.timestampEpochMs >= MIN_VALID_EPOCH_MS) {
                    finalizeDueBucketsLocked(tick.timestampEpochMs)
                    publishSnapshotsLocked(nowEpochMs)
                }
                return TickIngestionResult(accepted = false, rejectionReason = rejection)
            }

            val prevTick = lastAcceptedTickByInstrument[tick.instrumentKey]
            lastAcceptedTickByInstrument[tick.instrumentKey] = tick
            _acceptedTickCount.value = _acceptedTickCount.value + 1L

            val tfs = timeframesByKey[tick.instrumentKey] ?: defaultCoreTimeframes
            for (tfMinutes in tfs) {
                ingestTickForTimeframeLocked(tick, prevTick, tfMinutes)
            }
            publishSnapshotsLocked(nowEpochMs)
            return TickIngestionResult(accepted = true, rejectionReason = null)
        }
    }

    fun finalizeDueCandles(nowEpochMs: Long = System.currentTimeMillis()) {
        synchronized(lock) {
            finalizeDueBucketsLocked(nowEpochMs)
            publishSnapshotsLocked(nowEpochMs)
        }
    }

    /**
     * Seeds official Upstox historical exchange OHLC candles (origin = OFFICIAL_EXCHANGE_OHLC)
     * for indicator warm-up. Deduplicates by bucketStartEpochMs and prevents overwriting live candles.
     */
    fun seedHistoricalCandles(
        instrumentKey: String,
        timeframeMinutes: Int,
        candles: List<AggregatedUpstoxCandle>,
        nowEpochMs: Long = System.currentTimeMillis()
    ) {
        synchronized(lock) {
            val seriesKey = instrumentKey to timeframeMinutes
            val list = completedBySeries.getOrPut(seriesKey) { mutableListOf() }
            val formingStart = formingBySeries[seriesKey]?.bucketStartMs

            val existingIndexMap = HashMap<Long, Int>()
            list.forEachIndexed { idx, existing ->
                existingIndexMap[existing.bucketStartEpochMs] = idx
            }

            for (c in candles) {
                if (c.instrumentKey != instrumentKey ||
                    c.timeframeMinutes != timeframeMinutes ||
                    !c.isClosed ||
                    c.isIncomplete ||
                    c.origin != CandleOrigin.OFFICIAL_EXCHANGE_OHLC ||
                    c.bucketStartEpochMs < MIN_VALID_EPOCH_MS ||
                    c.bucketEndEpochMs <= c.bucketStartEpochMs ||
                    !c.open.isFinite() || !c.high.isFinite() || !c.low.isFinite() || !c.close.isFinite() ||
                    c.open <= 0.0 || c.high <= 0.0 || c.low <= 0.0 || c.close <= 0.0 ||
                    c.high < c.low ||
                    c.bucketStartEpochMs == formingStart
                ) {
                    continue
                }

                val existingIdx = existingIndexMap[c.bucketStartEpochMs]
                if (existingIdx != null) {
                    val existing = list[existingIdx]
                    if (existing.origin == CandleOrigin.LOCALLY_AGGREGATED_UPSTOX_TICKS && existing.isIncomplete) {
                        list[existingIdx] = c
                    }
                } else {
                    list.add(c)
                    existingIndexMap[c.bucketStartEpochMs] = list.lastIndex
                }
            }

            list.sortBy { it.bucketStartEpochMs }
            while (list.size > maxCandlesRetained) {
                list.removeAt(0)
                existingIndexMap.clear()
                list.forEachIndexed { idx, item -> existingIndexMap[item.bucketStartEpochMs] = idx }
            }
            publishSnapshotsLocked(nowEpochMs)
        }
    }

    fun getSnapshot(
        instrumentKey: String,
        timeframeMinutes: Int,
        nowEpochMs: Long = System.currentTimeMillis()
    ): AggregatedTimeframeSnapshot {
        synchronized(lock) {
            return buildSeriesSnapshotLocked(instrumentKey, timeframeMinutes, nowEpochMs)
        }
    }

    fun reset() {
        synchronized(lock) {
            lastAcceptedTickByInstrument.clear()
            completedBySeries.clear()
            formingBySeries.clear()
            hadDisconnectSinceLastCleanBucket.clear()
            isConnected = false
            lastDisconnectEpochMs = 0L
            _acceptedTickCount.value = 0L
            _rejectedTickCount.value = 0L
            _lastRejectionReason.value = null
            _snapshots.value = emptyMap()
        }
    }

    private fun validateTickLocked(tick: UpstoxTick, nowEpochMs: Long): TickRejectionReason? {
        if (!candleEnabledKeys.contains(tick.instrumentKey)) {
            return TickRejectionReason.UNSUPPORTED_INSTRUMENT
        }
        if (!tick.ltp.isFinite() || tick.ltp <= 0.0) {
            return TickRejectionReason.INVALID_LTP
        }
        if (tick.timestampEpochMs < MIN_VALID_EPOCH_MS) {
            return TickRejectionReason.INVALID_OR_MISSING_TIMESTAMP
        }
        if (tick.timestampEpochMs > nowEpochMs + maxFutureSkewMs) {
            return TickRejectionReason.FUTURE_TIMESTAMP
        }
        if (!isInsideNseIntradaySession(tick.timestampEpochMs)) {
            return TickRejectionReason.OUTSIDE_MARKET_HOURS
        }
        val prev = lastAcceptedTickByInstrument[tick.instrumentKey]
        if (prev != null) {
            if (tick.timestampEpochMs < prev.timestampEpochMs) {
                return TickRejectionReason.OUT_OF_ORDER_TICK
            }
            if (tick.timestampEpochMs == prev.timestampEpochMs &&
                tick.ltp == prev.ltp &&
                tick.volume == prev.volume
            ) {
                return TickRejectionReason.DUPLICATE_TICK
            }
        }
        return null
    }

    private fun ingestTickForTimeframeLocked(
        tick: UpstoxTick,
        prevTick: UpstoxTick?,
        timeframeMinutes: Int
    ) {
        val seriesKey = tick.instrumentKey to timeframeMinutes
        val intervalMs = timeframeMinutes * 60_000L
        val bucketStartMs = alignToIstBucketStartMs(tick.timestampEpochMs, timeframeMinutes)
        val bucketEndMs = bucketStartMs + intervalMs

        val currentBucket = formingBySeries[seriesKey]
        if (currentBucket == null) {
            val midIntervalStart = (tick.timestampEpochMs - bucketStartMs) > maxIntraCandleGapMs
            val hadDisconnect = hadDisconnectSinceLastCleanBucket[seriesKey] == true
            val isIncompleteStart = midIntervalStart || hadDisconnect
            val reason = when {
                hadDisconnect && midIntervalStart -> "Reconnected mid-interval — missed opening ticks"
                midIntervalStart -> "Joined mid-interval (${(tick.timestampEpochMs - bucketStartMs) / 1000L}s after open)"
                else -> null
            }
            // Clear disconnect flag once we open a fresh bucket cleanly at boundary, or keep for mid-interval
            if (!midIntervalStart) {
                hadDisconnectSinceLastCleanBucket[seriesKey] = false
            }

            val hasReliableVol = tick.volume > 0L
            formingBySeries[seriesKey] = MutableBucket(
                instrumentKey = tick.instrumentKey,
                timeframeMinutes = timeframeMinutes,
                bucketStartMs = bucketStartMs,
                bucketEndMs = bucketEndMs,
                open = tick.ltp,
                high = tick.ltp,
                low = tick.ltp,
                close = tick.ltp,
                lastTickMs = tick.timestampEpochMs,
                tickCount = 1,
                isVolumeAvailable = hasReliableVol,
                accumulatedVolume = 0L, // first tick cumulative baseline unknown for index/delta
                lastObservedCumulativeVol = tick.volume,
                isIncomplete = isIncompleteStart,
                incompleteReason = reason
            )
            return
        }

        if (bucketStartMs == currentBucket.bucketStartMs) {
            val tickGapMs = tick.timestampEpochMs - currentBucket.lastTickMs
            if (tickGapMs > maxIntraCandleGapMs) {
                currentBucket.isIncomplete = true
                if (currentBucket.incompleteReason.isNullOrBlank()) {
                    currentBucket.incompleteReason = "Intra-candle tick gap (${tickGapMs / 1000L}s)"
                }
            }
            if (tick.ltp > currentBucket.high) currentBucket.high = tick.ltp
            if (tick.ltp < currentBucket.low) currentBucket.low = tick.ltp
            currentBucket.close = tick.ltp
            currentBucket.lastTickMs = tick.timestampEpochMs
            currentBucket.tickCount += 1

            // Never fabricate volume; accumulate positive monotonic deltas only if feed reports volume
            if (tick.volume > 0L) {
                val delta = if (currentBucket.lastObservedCumulativeVol > 0L && tick.volume >= currentBucket.lastObservedCumulativeVol) {
                    tick.volume - currentBucket.lastObservedCumulativeVol
                } else {
                    0L
                }
                if (delta > 0L) {
                    currentBucket.isVolumeAvailable = true
                    currentBucket.accumulatedVolume += delta
                }
                currentBucket.lastObservedCumulativeVol = tick.volume
            }
            return
        }

        if (bucketStartMs > currentBucket.bucketStartMs) {
            // Finalize the prior forming candle without synthesizing missing gap intervals
            val tailGapMs = currentBucket.bucketEndMs - currentBucket.lastTickMs
            if (tailGapMs > maxIntraCandleGapMs) {
                currentBucket.isIncomplete = true
                if (currentBucket.incompleteReason.isNullOrBlank()) {
                    currentBucket.incompleteReason = "Missing closing ticks (${tailGapMs / 1000L}s before close)"
                }
            }
            appendCompletedCandleLocked(seriesKey, currentBucket.toImmutable(isClosed = true))

            val hadDisconnect = hadDisconnectSinceLastCleanBucket[seriesKey] == true
            val midIntervalStart = (tick.timestampEpochMs - bucketStartMs) > maxIntraCandleGapMs
            val isSameDaySkippedInterval = isSameIstDate(currentBucket.bucketStartMs, bucketStartMs) &&
                (bucketStartMs - currentBucket.bucketStartMs) > intervalMs

            val isIncompleteNew = midIntervalStart || (hadDisconnect && midIntervalStart)
            val reason = when {
                hadDisconnect && midIntervalStart -> "Reconnected mid-interval after feed interruption"
                midIntervalStart -> "Started mid-interval (${(tick.timestampEpochMs - bucketStartMs) / 1000L}s after open)"
                isSameDaySkippedInterval && (tick.timestampEpochMs - bucketStartMs) > maxIntraCandleGapMs ->
                    "Started mid-interval after missing candle gap"
                else -> null
            }
            if (!midIntervalStart) {
                hadDisconnectSinceLastCleanBucket[seriesKey] = false
            }

            val prevCumVol = prevTick?.volume ?: 0L
            val deltaVol = if (tick.volume > 0L && prevCumVol > 0L && tick.volume >= prevCumVol) {
                tick.volume - prevCumVol
            } else 0L

            formingBySeries[seriesKey] = MutableBucket(
                instrumentKey = tick.instrumentKey,
                timeframeMinutes = timeframeMinutes,
                bucketStartMs = bucketStartMs,
                bucketEndMs = bucketEndMs,
                open = tick.ltp,
                high = tick.ltp,
                low = tick.ltp,
                close = tick.ltp,
                lastTickMs = tick.timestampEpochMs,
                tickCount = 1,
                isVolumeAvailable = deltaVol > 0L,
                accumulatedVolume = deltaVol,
                lastObservedCumulativeVol = tick.volume,
                isIncomplete = isIncompleteNew,
                incompleteReason = reason
            )
        }
    }

    private fun finalizeDueBucketsLocked(nowEpochMs: Long) {
        val keys = formingBySeries.keys.toList()
        for (seriesKey in keys) {
            val bucket = formingBySeries[seriesKey] ?: continue
            if (nowEpochMs >= bucket.bucketEndMs) {
                val tailGapMs = bucket.bucketEndMs - bucket.lastTickMs
                if (tailGapMs > maxIntraCandleGapMs) {
                    bucket.isIncomplete = true
                    if (bucket.incompleteReason.isNullOrBlank()) {
                        bucket.incompleteReason = "No ticks for ${tailGapMs / 1000L}s before candle close"
                    }
                }
                appendCompletedCandleLocked(seriesKey, bucket.toImmutable(isClosed = true))
                formingBySeries.remove(seriesKey)
            }
        }
    }

    private fun appendCompletedCandleLocked(
        seriesKey: Pair<String, Int>,
        candle: AggregatedUpstoxCandle
    ) {
        val list = completedBySeries.getOrPut(seriesKey) { mutableListOf() }
        list.add(candle)
        if (list.size > maxCandlesRetained) {
            list.removeAt(0)
        }
    }

    private fun publishSnapshotsLocked(nowEpochMs: Long) {
        val map = LinkedHashMap<Pair<String, Int>, AggregatedTimeframeSnapshot>(candleEnabledKeys.size * 2)
        for (key in candleEnabledKeys) {
            val tfs = timeframesByKey[key] ?: defaultCoreTimeframes
            for (tf in tfs) {
                map[key to tf] = buildSeriesSnapshotLocked(key, tf, nowEpochMs)
            }
        }
        _snapshots.value = map
    }

    private fun buildSeriesSnapshotLocked(
        instrumentKey: String,
        timeframeMinutes: Int,
        nowEpochMs: Long
    ): AggregatedTimeframeSnapshot {
        val seriesKey = instrumentKey to timeframeMinutes
        val completed = completedBySeries[seriesKey]?.toList().orEmpty()
        val forming = formingBySeries[seriesKey]?.toImmutable(isClosed = false)
        val lastTick = lastAcceptedTickByInstrument[instrumentKey]?.timestampEpochMs ?: 0L

        val recentWindow = completed.takeLast(EVAL_WINDOW_BARS)
        val hasIncompleteRecent = recentWindow.any { it.isIncomplete }
        val hasGapRecent = hasMissingSameDayIntervals(recentWindow, timeframeMinutes)

        val sessionOpen = MarketSessionEngine.evaluateSession(nowEpochMs).isIndianExchangeOpen &&
            isInsideNseIntradaySession(nowEpochMs)
        val isTickStale = lastTick > 0L && (nowEpochMs - lastTick) > STALE_TICK_THRESHOLD_MS

        val status = when {
            !sessionOpen -> CandleSeriesStatus.MARKET_CLOSED
            !isConnected && (forming != null || completed.isNotEmpty()) -> CandleSeriesStatus.DISCONNECTED
            lastTick == 0L -> CandleSeriesStatus.UNAVAILABLE
            isTickStale -> CandleSeriesStatus.STALE
            hasIncompleteRecent || hasGapRecent || forming?.isIncomplete == true -> CandleSeriesStatus.INCOMPLETE
            completed.isNotEmpty() -> CandleSeriesStatus.LIVE_COMPLETE
            forming != null -> CandleSeriesStatus.FORMING
            else -> CandleSeriesStatus.UNAVAILABLE
        }

        return AggregatedTimeframeSnapshot(
            instrumentKey = instrumentKey,
            timeframeMinutes = timeframeMinutes,
            completedCandles = completed,
            formingCandle = forming,
            status = status,
            hasIncompleteCandlesInRecentWindow = hasIncompleteRecent,
            hasMissingIntervalsInRecentWindow = hasGapRecent,
            lastTickTimestampEpochMs = lastTick,
            origin = CandleOrigin.LOCALLY_AGGREGATED_UPSTOX_TICKS
        )
    }

    companion object {
        const val TIMEFRAME_3M = 3
        const val TIMEFRAME_5M = 5
        const val TIMEFRAME_15M = 15
        val ALL_SUPPORTED_TIMEFRAMES = listOf(TIMEFRAME_3M, TIMEFRAME_5M, TIMEFRAME_15M)
        const val EVAL_WINDOW_BARS = 35
        const val DEFAULT_MAX_INTRA_CANDLE_GAP_MS = 60_000L
        const val DEFAULT_MAX_FUTURE_SKEW_MS = 5_000L
        const val DEFAULT_MAX_CANDLES_RETAINED = 300
        const val STALE_TICK_THRESHOLD_MS = 15_000L
        const val MIN_VALID_EPOCH_MS = 1_577_836_800_000L // 2020-01-01T00:00:00Z in ms

        private val IST_TZ: TimeZone = TimeZone.getTimeZone("Asia/Kolkata")

        fun alignToIstBucketStartMs(timestampEpochMs: Long, intervalMinutes: Int): Long {
            val cal = Calendar.getInstance(IST_TZ).apply {
                timeInMillis = timestampEpochMs
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
                val minute = get(Calendar.MINUTE)
                val alignedMinute = (minute / intervalMinutes) * intervalMinutes
                set(Calendar.MINUTE, alignedMinute)
            }
            return cal.timeInMillis
        }

        fun isInsideNseIntradaySession(timestampEpochMs: Long): Boolean {
            if (timestampEpochMs < MIN_VALID_EPOCH_MS) return false
            val cal = Calendar.getInstance(IST_TZ).apply { timeInMillis = timestampEpochMs }
            if (!MarketSessionEngine.isValidNseTradingDay(cal)) return false
            val minutesOfDay = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
            // [09:15:00 IST, 15:30:00 IST)
            return minutesOfDay in (9 * 60 + 15) until (15 * 60 + 30)
        }

        fun hasMissingSameDayIntervals(
            candles: List<AggregatedUpstoxCandle>,
            timeframeMinutes: Int
        ): Boolean = countMissingSameDayIntervals(candles, timeframeMinutes) > 0

        fun countMissingSameDayIntervals(
            candles: List<AggregatedUpstoxCandle>,
            timeframeMinutes: Int
        ): Int {
            if (candles.size < 2 || timeframeMinutes <= 0) return 0
            val expectedStepMs = timeframeMinutes * 60_000L
            var missing = 0
            for (i in 1 until candles.size) {
                val prev = candles[i - 1]
                val curr = candles[i]
                if (isSameIstDate(prev.bucketStartEpochMs, curr.bucketStartEpochMs)) {
                    val diff = curr.bucketStartEpochMs - prev.bucketStartEpochMs
                    if (diff > expectedStepMs) {
                        missing += ((diff / expectedStepMs).toInt() - 1).coerceAtLeast(1)
                    } else if (diff != expectedStepMs) {
                        missing += 1
                    }
                }
            }
            return missing
        }

        private fun isSameIstDate(aMs: Long, bMs: Long): Boolean {
            val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = IST_TZ }
            return fmt.format(Date(aMs)) == fmt.format(Date(bMs))
        }
    }
}
