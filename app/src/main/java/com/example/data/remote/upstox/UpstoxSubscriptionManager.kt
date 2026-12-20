package com.example.data.remote.upstox

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.EnumMap

enum class UpstoxFeedMode(val wireValue: String, val priorityWeight: Int) {
    LTPC("ltpc", 1),
    OPTION_GREEKS("option_greeks", 2),
    FULL("full", 3)
}

enum class UpstoxSubscriptionPriority(val rank: Int) {
    TIER_1_CORE_INDEX(100),
    TIER_1_ACTIVE_CHART(90),
    TIER_1_ACTIVE_OPTIONS(85),
    TIER_1_ACTIVE_TRADE(80),
    TIER_2_WATCHLIST(60),
    TIER_2_SEARCH_SELECTED(50),
    TIER_2_SCANNER(40),
    TIER_2_BREADTH(30)
}

data class UpstoxSubscriptionDiff(
    val addedKeys: List<String> = emptyList(),
    val removedKeys: List<String> = emptyList(),
    val modeChangedKeys: Map<String, Pair<UpstoxFeedMode, UpstoxFeedMode>> = emptyMap(),
    val rejectedInvalidKeys: List<String> = emptyList(),
    val droppedOverLimitKeys: List<String> = emptyList(),
    val dispatchedPayloads: List<String> = emptyList(),
    val dispatchSucceeded: Boolean = true
)

data class UpstoxSubscriptionDiagnostics(
    val activeTotalCount: Int = 0,
    val activeFullCount: Int = 0,
    val activeLtpcCount: Int = 0,
    val activeOptionGreeksCount: Int = 0,
    val desiredTotalCount: Int = 0,
    val droppedOverLimitCount: Int = 0,
    val rejectedInvalidCount: Int = 0,
    val maxFullLimit: Int = UpstoxSubscriptionManager.OFFICIAL_LIMIT_FULL_COMBINED,
    val maxLtpcLimit: Int = UpstoxSubscriptionManager.OFFICIAL_LIMIT_LTPC_COMBINED,
    val maxTotalLimit: Int = UpstoxSubscriptionManager.OFFICIAL_LIMIT_LTPC_COMBINED,
    val maxConnectionsStandard: Int = UpstoxSubscriptionManager.OFFICIAL_MAX_WS_CONNECTIONS_STANDARD,
    val activeByKey: Map<String, UpstoxFeedMode> = emptyMap(),
    val tierCounts: Map<UpstoxSubscriptionPriority, Int> = emptyMap(),
    val lastDiffSummary: String = "No subscription changes dispatched yet",
    val lastError: String? = null,
    val lastUpdatedEpochMs: Long = 0L
)

fun interface UpstoxControlFrameSender {
    fun sendControlFrame(jsonPayload: String): Boolean
}

/**
 * Thread-safe dynamic Upstox V3 WebSocket Subscription Manager.
 *
 * Verified Upstox V3 Market Data Feed Protocol & Limits:
 * - Single shared WebSocket connection (Upstox Standard allows max 2 concurrent connections).
 * - Individual caps: LTPC = 5,000 keys, Full = 2,000 keys, Option Greeks = 3,000 keys, Full D30 = 50 keys.
 * - Combined caps (mixed modes on one connection): LTPC = 2,000 keys, Full = 1,500 keys.
 * - Official wire methods: "sub", "unsub", "change_mode" carrying guid + data.mode + data.instrumentKeys.
 * - Diff-only updates: sends only additions, removals, and mode transitions; prevents duplicate subs.
 */
class UpstoxSubscriptionManager(
    private val maxFullKeys: Int = OFFICIAL_LIMIT_FULL_COMBINED,
    private val maxLtpcKeys: Int = OFFICIAL_LIMIT_LTPC_COMBINED,
    private val maxTotalKeys: Int = OFFICIAL_LIMIT_LTPC_COMBINED,
    private val maxKeysPerFrame: Int = DEFAULT_BATCH_SIZE,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private var sender: UpstoxControlFrameSender? = null,
    private val initialCoreKeys: Set<String> = UpstoxInstrumentMapping.OFFICIAL_DEFAULT_SUBSCRIPTIONS
) {
    private val lock = Any()

    // Desired subscription interests stored per priority tier so removing/closing a chart
    // cleanly steps down to LTPC if still in watchlist instead of dropping the symbol.
    private val tierInterests =
        EnumMap<UpstoxSubscriptionPriority, LinkedHashMap<String, UpstoxFeedMode>>(UpstoxSubscriptionPriority::class.java)

    // Last server-dispatched active subscriptions over the current open WebSocket session
    private val wireActive = LinkedHashMap<String, UpstoxFeedMode>()

    private var lastRejectedKeys: List<String> = emptyList()
    private var lastDroppedOverLimit: List<String> = emptyList()
    private var lastDiffSummary: String = "Initialized (0 active)"
    private var lastError: String? = null
    private var guidSeq: Long = 0L
    private var isSocketOpen: Boolean = false

    private val _diagnostics = MutableStateFlow(
        UpstoxSubscriptionDiagnostics(
            maxFullLimit = maxFullKeys,
            maxLtpcLimit = maxLtpcKeys,
            maxTotalLimit = maxTotalKeys
        )
    )
    val diagnostics: StateFlow<UpstoxSubscriptionDiagnostics> = _diagnostics.asStateFlow()

    init {
        UpstoxSubscriptionPriority.entries.forEach { p ->
            tierInterests[p] = LinkedHashMap()
        }
        // Seed core Tier 1 defaults (NIFTY 50 & BANK NIFTY by default; extended with SENSEX via ensureCoreIndexSubscriptions)
        tierInterests[UpstoxSubscriptionPriority.TIER_1_CORE_INDEX]?.apply {
            initialCoreKeys.forEach { rawKey ->
                val cleaned = rawKey.trim()
                if (isValidUpstoxInstrumentKey(cleaned)) {
                    put(cleaned, UpstoxFeedMode.FULL)
                }
            }
        }
        publishDiagnosticsLocked(emptyList(), emptyList(), clock())
    }

    /**
     * Ensures Tier-1 core benchmark index keys (e.g. NIFTY 50, BANK NIFTY, SENSEX) are registered
     * without dropping previously added core keys and dispatches only the delta if the socket is open.
     */
    fun ensureCoreIndexSubscriptions(
        keys: Collection<String> = UpstoxInstrumentMapping.OFFICIAL_CORE_INDEX_SUBSCRIPTIONS,
        mode: UpstoxFeedMode = UpstoxFeedMode.FULL
    ): UpstoxSubscriptionDiff {
        return subscribeInstruments(
            keys = keys,
            mode = mode,
            priority = UpstoxSubscriptionPriority.TIER_1_CORE_INDEX
        )
    }

    fun attachSender(frameSender: UpstoxControlFrameSender?) {
        synchronized(lock) {
            sender = frameSender
        }
    }

    fun onWebSocketOpened(frameSender: UpstoxControlFrameSender? = sender): UpstoxSubscriptionDiff {
        synchronized(lock) {
            if (frameSender != null) {
                sender = frameSender
            }
            isSocketOpen = true
            return restoreSubscriptionsAfterReconnectLocked()
        }
    }

    fun onWebSocketClosed() {
        synchronized(lock) {
            isSocketOpen = false
            wireActive.clear()
            publishDiagnosticsLocked(lastRejectedKeys, lastDroppedOverLimit, clock())
        }
    }

    /**
     * Adds or updates [keys] in [priority] with [mode], deduplicates, enforces Upstox limits,
     * and dispatches only the difference over the shared WebSocket.
     */
    fun subscribeInstruments(
        keys: Collection<String>,
        mode: UpstoxFeedMode,
        priority: UpstoxSubscriptionPriority
    ): UpstoxSubscriptionDiff {
        synchronized(lock) {
            val validKeys = LinkedHashSet<String>(keys.size)
            val rejected = mutableListOf<String>()
            keys.forEach { raw ->
                val cleaned = raw.trim()
                if (isValidUpstoxInstrumentKey(cleaned)) {
                    validKeys.add(cleaned)
                } else if (cleaned.isNotEmpty()) {
                    rejected.add(cleaned)
                }
            }
            lastRejectedKeys = rejected
            val bucket = tierInterests.getOrPut(priority) { LinkedHashMap() }
            validKeys.forEach { key ->
                bucket[key] = mode
            }
            return reconcileAndDispatchLocked(extraRejected = rejected)
        }
    }

    /**
     * Replaces all keys tracked by a single [priority] tier (ideal for Watchlist / Scanner / Breadth updates),
     * automatically unsubscribing removed items if no other tier references them.
     */
    fun replacePriorityTierKeys(
        priority: UpstoxSubscriptionPriority,
        keys: Collection<String>,
        mode: UpstoxFeedMode
    ): UpstoxSubscriptionDiff {
        synchronized(lock) {
            val validKeys = LinkedHashSet<String>(keys.size)
            val rejected = mutableListOf<String>()
            keys.forEach { raw ->
                val cleaned = raw.trim()
                if (isValidUpstoxInstrumentKey(cleaned)) {
                    validKeys.add(cleaned)
                } else if (cleaned.isNotEmpty()) {
                    rejected.add(cleaned)
                }
            }
            lastRejectedKeys = rejected
            val bucket = tierInterests.getOrPut(priority) { LinkedHashMap() }
            bucket.clear()
            validKeys.forEach { key ->
                bucket[key] = mode
            }
            return reconcileAndDispatchLocked(extraRejected = rejected)
        }
    }

    /**
     * Removes [keys] from [priority], or from all priorities if [priority] == null,
     * and dispatches minimal `unsub` / `change_mode` diffs.
     */
    fun unsubscribeInstruments(
        keys: Collection<String>,
        priority: UpstoxSubscriptionPriority? = null
    ): UpstoxSubscriptionDiff {
        synchronized(lock) {
            val cleanedKeys = keys.mapNotNull { raw ->
                raw.trim().takeIf { it.isNotEmpty() }
            }.toSet()
            if (cleanedKeys.isEmpty()) return UpstoxSubscriptionDiff()

            if (priority != null) {
                val bucket = tierInterests[priority]
                cleanedKeys.forEach { bucket?.remove(it) }
            } else {
                tierInterests.values.forEach { bucket ->
                    cleanedKeys.forEach { bucket.remove(it) }
                }
            }
            return reconcileAndDispatchLocked()
        }
    }

    /**
     * Re-evaluates all active priority tiers, enforces Upstox limits, and dispatches any diff.
     */
    fun updateSubscriptionPriority(): UpstoxSubscriptionDiff {
        synchronized(lock) {
            return reconcileAndDispatchLocked()
        }
    }

    /**
     * Restores all desired subscriptions after WebSocket reconnect.
     */
    fun restoreSubscriptionsAfterReconnect(): UpstoxSubscriptionDiff {
        synchronized(lock) {
            return restoreSubscriptionsAfterReconnectLocked()
        }
    }

    fun getActiveSubscriptions(): Map<String, UpstoxFeedMode> {
        synchronized(lock) {
            return LinkedHashMap(wireActive)
        }
    }

    fun getDesiredSubscriptions(): Map<String, UpstoxFeedMode> {
        synchronized(lock) {
            return computeResolvedTargetsLocked().resolvedByKey
        }
    }

    fun hasDesiredSubscription(instrumentKey: String): Boolean {
        val cleaned = instrumentKey.trim()
        synchronized(lock) {
            return computeResolvedTargetsLocked().resolvedByKey.containsKey(cleaned)
        }
    }

    fun getSubscriptionDiagnostics(): UpstoxSubscriptionDiagnostics {
        synchronized(lock) {
            return _diagnostics.value
        }
    }

    fun resetNonCoreSubscriptions() {
        synchronized(lock) {
            UpstoxSubscriptionPriority.entries.forEach { p ->
                if (p != UpstoxSubscriptionPriority.TIER_1_CORE_INDEX) {
                    tierInterests[p]?.clear()
                }
            }
            reconcileAndDispatchLocked()
        }
    }

    private fun restoreSubscriptionsAfterReconnectLocked(): UpstoxSubscriptionDiff {
        wireActive.clear()
        return reconcileAndDispatchLocked()
    }

    private data class ResolvedTargets(
        val resolvedByKey: LinkedHashMap<String, UpstoxFeedMode>,
        val droppedOverLimit: List<String>
    )

    private fun computeResolvedTargetsLocked(): ResolvedTargets {
        // Merge every key by its highest active priority tier (preserving insertion order within tiers)
        data class KeyEntry(
            val key: String,
            val mode: UpstoxFeedMode,
            val priorityRank: Int
        )

        val merged = LinkedHashMap<String, KeyEntry>()
        val orderedTiers = UpstoxSubscriptionPriority.entries.sortedByDescending { it.rank }
        for (tier in orderedTiers) {
            val bucket = tierInterests[tier] ?: continue
            for ((key, mode) in bucket) {
                val existing = merged[key]
                if (existing == null) {
                    merged[key] = KeyEntry(key, mode, tier.rank)
                } else if (mode.priorityWeight > existing.mode.priorityWeight && tier.rank >= existing.priorityRank) {
                    merged[key] = KeyEntry(key, mode, tier.rank)
                }
            }
        }

        val sortedCandidates = merged.values.sortedWith(
            compareByDescending<KeyEntry> { it.priorityRank }
                .thenByDescending { it.mode.priorityWeight }
        )

        val resolved = LinkedHashMap<String, UpstoxFeedMode>()
        val dropped = mutableListOf<String>()
        var fullCount = 0
        var ltpcCount = 0
        var optionGreeksCount = 0

        for (candidate in sortedCandidates) {
            if (resolved.size >= maxTotalKeys) {
                dropped.add(candidate.key)
                continue
            }
            when (candidate.mode) {
                UpstoxFeedMode.FULL -> {
                    if (fullCount < maxFullKeys) {
                        resolved[candidate.key] = UpstoxFeedMode.FULL
                        fullCount++
                    } else if (ltpcCount < maxLtpcKeys) {
                        // Overflow FULL slots safely downgrade to LTPC before dropping
                        resolved[candidate.key] = UpstoxFeedMode.LTPC
                        ltpcCount++
                    } else {
                        dropped.add(candidate.key)
                    }
                }
                UpstoxFeedMode.OPTION_GREEKS -> {
                    if (optionGreeksCount < OFFICIAL_LIMIT_OPTION_GREEKS_COMBINED) {
                        resolved[candidate.key] = UpstoxFeedMode.OPTION_GREEKS
                        optionGreeksCount++
                    } else if (ltpcCount < maxLtpcKeys) {
                        resolved[candidate.key] = UpstoxFeedMode.LTPC
                        ltpcCount++
                    } else {
                        dropped.add(candidate.key)
                    }
                }
                UpstoxFeedMode.LTPC -> {
                    if (ltpcCount < maxLtpcKeys) {
                        resolved[candidate.key] = UpstoxFeedMode.LTPC
                        ltpcCount++
                    } else {
                        dropped.add(candidate.key)
                    }
                }
            }
        }

        return ResolvedTargets(resolved, dropped)
    }

    private fun reconcileAndDispatchLocked(
        extraRejected: List<String> = emptyList()
    ): UpstoxSubscriptionDiff {
        val nowMs = clock()
        val targets = computeResolvedTargetsLocked()
        lastDroppedOverLimit = targets.droppedOverLimit

        val desired = targets.resolvedByKey
        val toRemove = wireActive.keys.filter { !desired.containsKey(it) }
        val toAddByMode = EnumMap<UpstoxFeedMode, MutableList<String>>(UpstoxFeedMode::class.java)
        val toChangeByMode = EnumMap<UpstoxFeedMode, MutableList<String>>(UpstoxFeedMode::class.java)
        val modeChangedMap = LinkedHashMap<String, Pair<UpstoxFeedMode, UpstoxFeedMode>>()

        for ((key, desiredMode) in desired) {
            val activeMode = wireActive[key]
            if (activeMode == null) {
                toAddByMode.getOrPut(desiredMode) { mutableListOf() }.add(key)
            } else if (activeMode != desiredMode) {
                toChangeByMode.getOrPut(desiredMode) { mutableListOf() }.add(key)
                modeChangedMap[key] = activeMode to desiredMode
            }
        }

        val addedAll = toAddByMode.values.flatten()
        if (toRemove.isEmpty() && addedAll.isEmpty() && modeChangedMap.isEmpty()) {
            publishDiagnosticsLocked(extraRejected, targets.droppedOverLimit, nowMs)
            return UpstoxSubscriptionDiff(
                rejectedInvalidKeys = extraRejected,
                droppedOverLimitKeys = targets.droppedOverLimit,
                dispatchSucceeded = true
            )
        }

        val payloads = mutableListOf<String>()
        val activeSender = sender
        var allSucceeded = isSocketOpen && activeSender != null

        if (isSocketOpen && activeSender != null) {
            // 1. Unsubscribe stale keys first so mode/limit headroom frees up cleanly
            if (toRemove.isNotEmpty()) {
                for (chunk in toRemove.chunked(maxKeysPerFrame)) {
                    val json = buildControlMessage("unsub", null, chunk)
                    payloads.add(json)
                    if (safeSend(activeSender, json)) {
                        chunk.forEach { wireActive.remove(it) }
                    } else {
                        allSucceeded = false
                    }
                }
            }

            // 2. Apply mode upgrades/downgrades via official V3 change_mode
            for ((targetMode, keys) in toChangeByMode) {
                if (keys.isEmpty()) continue
                for (chunk in keys.chunked(maxKeysPerFrame)) {
                    val json = buildControlMessage("change_mode", targetMode, chunk)
                    payloads.add(json)
                    if (safeSend(activeSender, json)) {
                        chunk.forEach { wireActive[it] = targetMode }
                    } else {
                        allSucceeded = false
                    }
                }
            }

            // 3. Subscribe new keys grouped by mode
            for ((targetMode, keys) in toAddByMode) {
                if (keys.isEmpty()) continue
                for (chunk in keys.chunked(maxKeysPerFrame)) {
                    val json = buildControlMessage("sub", targetMode, chunk)
                    payloads.add(json)
                    if (safeSend(activeSender, json)) {
                        chunk.forEach { wireActive[it] = targetMode }
                    } else {
                        allSucceeded = false
                    }
                }
            }
        } else {
            lastError = if (!isSocketOpen) {
                "WebSocket not open; ${desired.size} desired subscriptions queued for reconnect"
            } else {
                "No active WebSocket sender attached"
            }
        }

        if (allSucceeded) {
            lastError = null
        } else if (isSocketOpen && activeSender != null) {
            lastError = "Failed to dispatch one or more Upstox V3 control frames"
        }

        lastDiffSummary = "+${addedAll.size} sub, -${toRemove.size} unsub, ~${modeChangedMap.size} modeChg"
        publishDiagnosticsLocked(extraRejected, targets.droppedOverLimit, nowMs)

        return UpstoxSubscriptionDiff(
            addedKeys = addedAll,
            removedKeys = toRemove,
            modeChangedKeys = modeChangedMap,
            rejectedInvalidKeys = extraRejected,
            droppedOverLimitKeys = targets.droppedOverLimit,
            dispatchedPayloads = payloads,
            dispatchSucceeded = allSucceeded
        )
    }

    private fun safeSend(frameSender: UpstoxControlFrameSender, json: String): Boolean {
        return try {
            frameSender.sendControlFrame(json)
        } catch (e: Exception) {
            lastError = "${e.javaClass.simpleName}: ${e.message?.take(80)}"
            false
        }
    }

    private fun buildControlMessage(
        method: String,
        mode: UpstoxFeedMode?,
        instrumentKeys: List<String>
    ): String {
        guidSeq += 1L
        val guid = "gmiq-${clock()}-$guidSeq"
        return buildString(128 + instrumentKeys.size * 28) {
            append("{\"guid\":\"").append(escapeJson(guid)).append("\",")
            append("\"method\":\"").append(escapeJson(method)).append("\",")
            append("\"data\":{")
            if (mode != null) {
                append("\"mode\":\"").append(escapeJson(mode.wireValue)).append("\",")
            }
            append("\"instrumentKeys\":[")
            instrumentKeys.forEachIndexed { idx, key ->
                if (idx > 0) append(',')
                append('"').append(escapeJson(key)).append('"')
            }
            append("]}}")
        }
    }

    private fun escapeJson(raw: String): String {
        val sb = StringBuilder(raw.length + 4)
        for (ch in raw) {
            when (ch) {
                '\\' -> sb.append("\\\\")
                '"' -> sb.append("\\\"")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    private fun publishDiagnosticsLocked(
        rejected: List<String>,
        dropped: List<String>,
        nowMs: Long
    ) {
        val desired = computeResolvedTargetsLocked().resolvedByKey
        val fullActive = wireActive.values.count { it == UpstoxFeedMode.FULL }
        val ltpcActive = wireActive.values.count { it == UpstoxFeedMode.LTPC }
        val optionGreeksActive = wireActive.values.count { it == UpstoxFeedMode.OPTION_GREEKS }
        val tierMap = EnumMap<UpstoxSubscriptionPriority, Int>(UpstoxSubscriptionPriority::class.java)
        UpstoxSubscriptionPriority.entries.forEach { p ->
            tierMap[p] = tierInterests[p]?.size ?: 0
        }
        _diagnostics.value = UpstoxSubscriptionDiagnostics(
            activeTotalCount = wireActive.size,
            activeFullCount = fullActive,
            activeLtpcCount = ltpcActive,
            activeOptionGreeksCount = optionGreeksActive,
            desiredTotalCount = desired.size,
            droppedOverLimitCount = dropped.size,
            rejectedInvalidCount = rejected.size,
            maxFullLimit = maxFullKeys,
            maxLtpcLimit = maxLtpcKeys,
            maxTotalLimit = maxTotalKeys,
            maxConnectionsStandard = OFFICIAL_MAX_WS_CONNECTIONS_STANDARD,
            activeByKey = LinkedHashMap(wireActive),
            tierCounts = tierMap,
            lastDiffSummary = lastDiffSummary,
            lastError = lastError,
            lastUpdatedEpochMs = nowMs
        )
    }

    companion object {
        // Official verified Upstox V3 Market Data Feed WebSocket limits
        const val OFFICIAL_MAX_WS_CONNECTIONS_STANDARD = 2
        const val OFFICIAL_MAX_WS_CONNECTIONS_PLUS = 5
        const val OFFICIAL_LIMIT_LTPC_INDIVIDUAL = 5_000
        const val OFFICIAL_LIMIT_LTPC_COMBINED = 2_000
        const val OFFICIAL_LIMIT_FULL_INDIVIDUAL = 2_000
        const val OFFICIAL_LIMIT_FULL_COMBINED = 1_500
        const val OFFICIAL_LIMIT_OPTION_GREEKS_INDIVIDUAL = 3_000
        const val OFFICIAL_LIMIT_OPTION_GREEKS_COMBINED = 2_000
        const val OFFICIAL_LIMIT_FULL_D30 = 50
        const val DEFAULT_BATCH_SIZE = 500

        private val KEY_PATTERN = Regex("^[A-Z0-9_]+\\|[^|\\r\\n]+$")

        fun isValidUpstoxInstrumentKey(rawKey: String): Boolean {
            val trimmed = rawKey.trim()
            if (trimmed.isEmpty() || trimmed.length > 96) return false
            if (trimmed.startsWith("^") || trimmed.endsWith(".NS") || trimmed.endsWith(".BO")) return false
            return KEY_PATTERN.matches(trimmed)
        }
    }
}
