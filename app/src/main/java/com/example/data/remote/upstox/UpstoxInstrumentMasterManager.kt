package com.example.data.remote.upstox

import com.example.data.local.UpstoxInstrumentDao
import com.example.data.local.UpstoxInstrumentEntity
import com.example.data.local.UpstoxSyncMetadataEntity
import com.example.domain.model.GlobalMarketRegion
import com.example.domain.model.GlobalSearchSuggestion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.io.InputStream
import java.util.Locale
import java.util.concurrent.TimeUnit

data class UpstoxRegistrySyncState(
    val isSyncing: Boolean = false,
    val lastSyncedEpochMs: Long = 0L,
    val totalCount: Int = 0,
    val nseEqCount: Int = 0,
    val nseIndexCount: Int = 0,
    val bseIndexCount: Int = 0,
    val bseEqCount: Int = 0,
    val lastError: String? = null,
    val statusNote: String = "Instrument master not synced yet",
    val confirmedIndexKeys: Map<String, String> = emptyMap()
)

sealed interface UpstoxMasterSyncResult {
    data class Synced(
        val totalCount: Int,
        val nseEqCount: Int,
        val nseIndexCount: Int,
        val bseIndexCount: Int,
        val bseEqCount: Int,
        val syncedEpochMs: Long
    ) : UpstoxMasterSyncResult

    data class SkippedFresh(
        val existingCount: Int,
        val lastSyncedEpochMs: Long
    ) : UpstoxMasterSyncResult

    data class FailedPreserved(
        val errorMessage: String,
        val preservedCount: Int
    ) : UpstoxMasterSyncResult
}

/**
 * Coordinates controlled download, streaming parse, validation, atomic Room replacement,
 * index key resolution, and fast local search for the Upstox NSE + BSE instrument master.
 */
class UpstoxInstrumentMasterManager(
    private val dao: UpstoxInstrumentDao,
    private val httpClient: OkHttpClient = defaultMasterHttpClient(),
    private val nseMasterUrl: String = UPSTOX_NSE_MASTER_URL,
    private val bseMasterUrl: String = UPSTOX_BSE_MASTER_URL,
    private val syncStalenessMs: Long = DEFAULT_SYNC_STALENESS_MS,
    private val minValidInstruments: Int = 1,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val streamFetcher: (suspend (url: String) -> InputStream)? = null
) {

    private val syncMutex = Mutex()

    private val _syncState = MutableStateFlow(UpstoxRegistrySyncState())
    val syncState: StateFlow<UpstoxRegistrySyncState> = _syncState.asStateFlow()

    fun observeMetadata(): Flow<UpstoxSyncMetadataEntity?> = dao.observeSyncMetadata()

    suspend fun refreshSyncStateFromDb() = withContext(Dispatchers.IO) {
        val meta = dao.getSyncMetadata()
        val total = dao.getTotalCount()
        val confirmed = if (total > 0) {
            UpstoxInstrumentMapping.resolveConfirmedIndexKeys(dao.getAllIndices())
        } else {
            emptyMap()
        }
        if (meta != null && total > 0) {
            _syncState.update {
                it.copy(
                    lastSyncedEpochMs = meta.lastSyncedEpochMs,
                    totalCount = total,
                    nseEqCount = meta.nseEqCount,
                    nseIndexCount = meta.nseIndexCount,
                    bseIndexCount = meta.bseIndexCount,
                    bseEqCount = meta.bseEqCount,
                    statusNote = meta.statusNote,
                    confirmedIndexKeys = confirmed
                )
            }
        } else if (total > 0) {
            val nseEq = dao.getCountBySegment(UpstoxInstrumentMasterParser.SEGMENT_NSE_EQ)
            val nseIdx = dao.getCountBySegment(UpstoxInstrumentMasterParser.SEGMENT_NSE_INDEX)
            val bseIdx = dao.getCountBySegment(UpstoxInstrumentMasterParser.SEGMENT_BSE_INDEX)
            val bseEq = dao.getCountBySegment(UpstoxInstrumentMasterParser.SEGMENT_BSE_EQ)
            val lastMs = dao.getLastSyncedEpochMs() ?: 0L
            _syncState.update {
                it.copy(
                    lastSyncedEpochMs = lastMs,
                    totalCount = total,
                    nseEqCount = nseEq,
                    nseIndexCount = nseIdx,
                    bseIndexCount = bseIdx,
                    bseEqCount = bseEq,
                    statusNote = "Loaded $total local Upstox instruments",
                    confirmedIndexKeys = confirmed
                )
            }
        }
    }

    suspend fun shouldAutoSync(nowMs: Long = clock()): Boolean = withContext(Dispatchers.IO) {
        val existingCount = dao.getTotalCount()
        if (existingCount <= 0) return@withContext true
        val lastSync = dao.getSyncMetadata()?.lastSyncedEpochMs ?: dao.getLastSyncedEpochMs() ?: 0L
        lastSync <= 0L || (nowMs - lastSync) >= syncStalenessMs
    }

    /**
     * Downloads and updates the local instrument registry when empty/stale or [force] == true.
     * Preserves all previously stored instruments untouched if any network/parse/validation step fails.
     */
    suspend fun syncIfNeeded(
        force: Boolean = false,
        includeIndexOptions: Boolean = false
    ): UpstoxMasterSyncResult = withContext(Dispatchers.IO) {
        syncMutex.withLock {
            val nowMs = clock()
            val existingCount = dao.getTotalCount()
            val existingMeta = dao.getSyncMetadata()
            val existingLastSync = existingMeta?.lastSyncedEpochMs ?: dao.getLastSyncedEpochMs() ?: 0L

            if (!force && existingCount > 0 && existingLastSync > 0L && (nowMs - existingLastSync) < syncStalenessMs) {
                refreshSyncStateFromDb()
                return@withLock UpstoxMasterSyncResult.SkippedFresh(
                    existingCount = existingCount,
                    lastSyncedEpochMs = existingLastSync
                )
            }

            _syncState.update {
                it.copy(
                    isSyncing = true,
                    lastError = null,
                    statusNote = "Downloading & streaming Upstox NSE/BSE instrument master..."
                )
            }

            return@withLock try {
                val merged = LinkedHashMap<String, UpstoxInstrumentEntity>(8192)
                var totalScanned = 0
                var duplicateSkipped = 0
                var skippedInvalid = 0

                val nseResult = fetchAndParseMaster(nseMasterUrl, nowMs, includeFnO = includeIndexOptions)
                totalScanned += nseResult.stats.totalScanned
                duplicateSkipped += nseResult.stats.duplicateSkippedCount
                skippedInvalid += nseResult.stats.skippedInvalidCount
                nseResult.instruments.forEach { entity ->
                    if (includeIndexOptions && isDisallowedFnOEntity(entity)) return@forEach
                    if (merged.containsKey(entity.instrumentKey)) {
                        duplicateSkipped++
                    } else {
                        merged[entity.instrumentKey] = entity
                    }
                }

                val bseResult = fetchAndParseMaster(bseMasterUrl, nowMs, includeFnO = includeIndexOptions)
                totalScanned += bseResult.stats.totalScanned
                duplicateSkipped += bseResult.stats.duplicateSkippedCount
                skippedInvalid += bseResult.stats.skippedInvalidCount
                bseResult.instruments.forEach { entity ->
                    if (includeIndexOptions && isDisallowedFnOEntity(entity)) return@forEach
                    if (merged.containsKey(entity.instrumentKey)) {
                        duplicateSkipped++
                    } else {
                        merged[entity.instrumentKey] = entity
                    }
                }

                val validList = merged.values.toList()
                if (validList.size < minValidInstruments) {
                    throw IOException(
                        "Parsed ${validList.size} valid instruments (below threshold $minValidInstruments); keeping existing registry."
                    )
                }

                var nseEqCount = 0
                var nseIndexCount = 0
                var bseIndexCount = 0
                var bseEqCount = 0
                validList.forEach { item ->
                    when (item.segment) {
                        UpstoxInstrumentMasterParser.SEGMENT_NSE_EQ -> nseEqCount++
                        UpstoxInstrumentMasterParser.SEGMENT_NSE_INDEX -> nseIndexCount++
                        UpstoxInstrumentMasterParser.SEGMENT_BSE_INDEX -> bseIndexCount++
                        UpstoxInstrumentMasterParser.SEGMENT_BSE_EQ -> bseEqCount++
                    }
                }

                val note = "Synced ${validList.size} instruments (NSE EQ: $nseEqCount, NSE IDX: $nseIndexCount, BSE IDX: $bseIndexCount, BSE EQ: $bseEqCount)"
                val metadata = UpstoxSyncMetadataEntity(
                    id = "DEFAULT",
                    lastSyncedEpochMs = nowMs,
                    totalCount = validList.size,
                    nseEqCount = nseEqCount,
                    nseIndexCount = nseIndexCount,
                    bseIndexCount = bseIndexCount,
                    bseEqCount = bseEqCount,
                    statusNote = note
                )

                // Atomic swap inside Room @Transaction — only executed after BOTH masters succeeded
                dao.replaceRegistryAtomically(validList, metadata)

                val confirmed = UpstoxInstrumentMapping.resolveConfirmedIndexKeys(
                    validList.filter {
                        it.segment == UpstoxInstrumentMasterParser.SEGMENT_NSE_INDEX ||
                            it.segment == UpstoxInstrumentMasterParser.SEGMENT_BSE_INDEX
                    }
                )

                _syncState.update {
                    it.copy(
                        isSyncing = false,
                        lastSyncedEpochMs = nowMs,
                        totalCount = validList.size,
                        nseEqCount = nseEqCount,
                        nseIndexCount = nseIndexCount,
                        bseIndexCount = bseIndexCount,
                        bseEqCount = bseEqCount,
                        lastError = null,
                        statusNote = note,
                        confirmedIndexKeys = confirmed
                    )
                }

                UpstoxMasterSyncResult.Synced(
                    totalCount = validList.size,
                    nseEqCount = nseEqCount,
                    nseIndexCount = nseIndexCount,
                    bseIndexCount = bseIndexCount,
                    bseEqCount = bseEqCount,
                    syncedEpochMs = nowMs
                )
            } catch (e: Exception) {
                val safeMsg = e.localizedMessage?.take(180) ?: "Upstox instrument master sync failed"
                val preserved = dao.getTotalCount()
                _syncState.update {
                    it.copy(
                        isSyncing = false,
                        lastError = safeMsg,
                        totalCount = preserved,
                        statusNote = if (preserved > 0) {
                            "Sync failed ($safeMsg). Preserved $preserved cached instruments."
                        } else {
                            "Sync failed: $safeMsg"
                        }
                    )
                }
                UpstoxMasterSyncResult.FailedPreserved(
                    errorMessage = safeMsg,
                    preservedCount = preserved
                )
            }
        }
    }

    private fun isDisallowedFnOEntity(entity: UpstoxInstrumentEntity): Boolean {
        val seg = entity.segment
        if (seg != UpstoxInstrumentMasterParser.SEGMENT_NSE_FO &&
            seg != UpstoxInstrumentMasterParser.SEGMENT_BSE_FO
        ) return false
        val type = entity.instrumentType.uppercase(Locale.US)
        val sym = entity.tradingSymbol.uppercase(Locale.US)
        val nm = entity.name.uppercase(Locale.US)
        val isAllowedNifty = (sym.startsWith("NIFTY") &&
            !sym.startsWith("NIFTYNXT") &&
            !sym.startsWith("NIFTYMID") &&
            !sym.startsWith("NIFTYFIN") &&
            !sym.startsWith("NIFTYBANK")) || nm == "NIFTY"
        val isAllowedSensex = sym.startsWith("SENSEX") || nm == "SENSEX"
        // Allow NIFTY 50 & SENSEX CE/PE options plus NIFTY 50 current-month FUTIDX/FUT for Factor #6 OI only.
        if (type == "CE" || type == "PE") {
            return !(isAllowedNifty || isAllowedSensex)
        }
        if ((type == "FUTIDX" || type == "FUT") && seg == UpstoxInstrumentMasterParser.SEGMENT_NSE_FO) {
            return !isAllowedNifty
        }
        return true
    }

    private suspend fun fetchAndParseMaster(
        url: String,
        syncedEpochMs: Long,
        includeFnO: Boolean = false
    ): UpstoxInstrumentMasterParser.ParseResult {
        val customStream = streamFetcher?.invoke(url)
        if (customStream != null) {
            customStream.use { stream ->
                return UpstoxInstrumentMasterParser.parseGzipStream(
                    stream,
                    syncedEpochMs = syncedEpochMs,
                    includeFnO = includeFnO
                )
            }
        }
        val req = Request.Builder()
            .url(url)
            .header("Accept", "application/json, application/gzip, */*")
            .build()
        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IOException("HTTP ${resp.code} downloading Upstox master")
            }
            val body = resp.body ?: throw IOException("Empty Upstox master response")
            return body.byteStream().use { stream ->
                UpstoxInstrumentMasterParser.parseGzipStream(
                    stream,
                    syncedEpochMs = syncedEpochMs,
                    includeFnO = includeFnO
                )
            }
        }
    }

    suspend fun searchLocalSuggestions(query: String, limit: Int = 30): List<GlobalSearchSuggestion> =
        withContext(Dispatchers.IO) {
            val trimmed = query.trim()
            val entities = if (trimmed.isBlank()) {
                dao.getFeaturedInstruments(limit)
            } else {
                dao.searchInstruments(
                    rawQuery = trimmed,
                    prefixPattern = "$trimmed%",
                    containsPattern = "%$trimmed%",
                    limit = limit
                )
            }
            entities.map { entity ->
                val appSymbol = UpstoxInstrumentMapping.toAppSymbol(entity.instrumentKey)
                    ?: when (entity.segment) {
                        UpstoxInstrumentMasterParser.SEGMENT_NSE_EQ -> "${entity.tradingSymbol}.NS"
                        UpstoxInstrumentMasterParser.SEGMENT_BSE_EQ -> "${entity.tradingSymbol}.BO"
                        else -> entity.instrumentKey
                    }
                val isIndex = entity.segment == UpstoxInstrumentMasterParser.SEGMENT_NSE_INDEX ||
                    entity.segment == UpstoxInstrumentMasterParser.SEGMENT_BSE_INDEX
                val isEtf = entity.instrumentType.equals("ETF", ignoreCase = true)
                GlobalSearchSuggestion(
                    symbol = appSymbol,
                    shortSymbol = entity.tradingSymbol,
                    companyName = entity.name,
                    exchange = entity.exchange,
                    quoteType = entity.instrumentType,
                    region = if (isIndex || isEtf) GlobalMarketRegion.INDEX_ETF else GlobalMarketRegion.INDIA,
                    currencySymbol = "₹",
                    isin = entity.isin,
                    upstoxInstrumentKey = entity.instrumentKey
                )
            }
        }

    suspend fun resolveByIsin(isin: String): UpstoxInstrumentEntity? = withContext(Dispatchers.IO) {
        val cleaned = isin.trim().uppercase(Locale.US)
        if (cleaned.isEmpty()) return@withContext null
        dao.findByIsin(cleaned).firstOrNull()
    }

    suspend fun resolveByAppOrTradingSymbol(symbol: String): UpstoxInstrumentEntity? = withContext(Dispatchers.IO) {
        val cleaned = symbol.trim()
        if (cleaned.isEmpty()) return@withContext null
        val mappedIndexKey = UpstoxInstrumentMapping.toUpstoxKey(cleaned)
        if (mappedIndexKey != null) {
            dao.getByInstrumentKey(mappedIndexKey)?.let { return@withContext it }
        }
        if (cleaned.contains('|')) {
            dao.getByInstrumentKey(cleaned)?.let { return@withContext it }
        }
        val bare = cleaned.removeSuffix(".NS").removeSuffix(".BO")
        dao.findByTradingSymbol(bare).firstOrNull()
    }

    suspend fun resolveConfirmedIndexKey(indexAliasOrSymbol: String): String? = withContext(Dispatchers.IO) {
        val allIndices = dao.getAllIndices()
        UpstoxInstrumentMapping.resolveConfirmedIndexKey(indexAliasOrSymbol, allIndices)
    }

    /**
     * Resolves a collection of app symbols (e.g., "RELIANCE.NS", "^NSEI") to their
     * Room-verified [UpstoxInstrumentEntity] records using chunked batch SQL queries.
     */
    suspend fun resolveBatchForAppSymbols(appSymbols: Collection<String>): Map<String, UpstoxInstrumentEntity> =
        withContext(Dispatchers.IO) {
            val resolved = LinkedHashMap<String, UpstoxInstrumentEntity>(appSymbols.size)
            val cleaned = appSymbols.asSequence().map { it.trim() }.filter { it.isNotEmpty() }.distinct().toList()
            if (cleaned.isEmpty()) return@withContext emptyMap()

            val allIndices = dao.getAllIndices()
            val equityLookup = LinkedHashMap<String, MutableList<String>>()

            for (sym in cleaned) {
                val idxKey = UpstoxInstrumentMapping.resolveConfirmedIndexKey(sym, allIndices)
                if (idxKey != null && idxKey.contains('|')) {
                    val matchedIdx = allIndices.firstOrNull { it.instrumentKey.equals(idxKey, ignoreCase = true) }
                    if (matchedIdx != null) {
                        resolved[sym] = matchedIdx
                        continue
                    }
                }
                if (sym.contains('|')) {
                    dao.getByInstrumentKey(sym)?.let {
                        resolved[sym] = it
                        continue
                    }
                }
                val bare = sym.removeSuffix(".NS").removeSuffix(".BO").trim().uppercase(Locale.US)
                if (bare.isNotEmpty()) {
                    equityLookup.getOrPut(bare) { mutableListOf() }.add(sym)
                }
            }

            if (equityLookup.isNotEmpty()) {
                equityLookup.keys.toList().chunked(250).forEach { chunk ->
                    val entities = dao.findNseEquitiesBySymbols(chunk)
                    for (entity in entities) {
                        val matchingApps = equityLookup[entity.tradingSymbol.trim().uppercase(Locale.US)]
                        matchingApps?.forEach { appSym ->
                            if (!resolved.containsKey(appSym)) {
                                resolved[appSym] = entity
                            }
                        }
                    }
                }
            }
            resolved
        }

    suspend fun getNseEquityKeyMap(limit: Int = 2000): Map<String, UpstoxInstrumentEntity> =
        withContext(Dispatchers.IO) {
            dao.getNseEquities(limit).associateBy { "${it.tradingSymbol.uppercase(Locale.US)}.NS" }
        }

    /**
     * Dynamically resolves the nearest unexpired NSE_FO NIFTY 50 futures contract
     * using IST 15:30 market-close rollover. Never hardcodes an expiry date or key.
     */
    suspend fun resolveNearestNiftyFutures(nowMs: Long = clock()): UpstoxInstrumentEntity? =
        withContext(Dispatchers.IO) {
            val cal = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("Asia/Kolkata")).apply {
                timeInMillis = nowMs
            }
            val minuteOfDay = cal.get(java.util.Calendar.HOUR_OF_DAY) * 60 + cal.get(java.util.Calendar.MINUTE)
            val afterClose = minuteOfDay >= (15 * 60 + 30)
            cal.set(java.util.Calendar.HOUR_OF_DAY, 0)
            cal.set(java.util.Calendar.MINUTE, 0)
            cal.set(java.util.Calendar.SECOND, 0)
            cal.set(java.util.Calendar.MILLISECOND, 0)
            if (afterClose) {
                cal.add(java.util.Calendar.DAY_OF_MONTH, 1)
            }
            val minExpiryEpochMs = cal.timeInMillis
            dao.findNiftyIndexFutures(minExpiryEpochMs).firstOrNull()
        }

    companion object {
        const val UPSTOX_NSE_MASTER_URL =
            "https://assets.upstox.com/market-quote/instruments/exchange/NSE.json.gz"
        const val UPSTOX_BSE_MASTER_URL =
            "https://assets.upstox.com/market-quote/instruments/exchange/BSE.json.gz"
        const val DEFAULT_SYNC_STALENESS_MS = 24L * 60L * 60L * 1000L

        fun defaultMasterHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }
}
