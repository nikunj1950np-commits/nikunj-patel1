package com.example

import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.data.local.MarketHistoryDatabase
import com.example.data.local.UpstoxInstrumentDao
import com.example.data.local.UpstoxInstrumentEntity
import com.example.data.local.UpstoxSyncMetadataEntity
import com.example.data.remote.FreePublicMarketDataProvider
import com.example.data.remote.upstox.UpstoxInstrumentMapping
import com.example.data.remote.upstox.UpstoxInstrumentMasterManager
import com.example.data.remote.upstox.UpstoxInstrumentMasterParser
import com.example.data.remote.upstox.UpstoxMasterSyncResult
import com.example.domain.model.GlobalMarketRegion
import com.squareup.moshi.JsonDataException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.lang.reflect.Proxy
import java.util.Locale
import java.util.zip.GZIPOutputStream

class Phase55UpstoxInstrumentMasterTest {

    private fun gzipBytes(jsonText: String): ByteArray {
        val baos = ByteArrayOutputStream()
        GZIPOutputStream(baos).use { gz ->
            gz.write(jsonText.toByteArray(Charsets.UTF_8))
        }
        return baos.toByteArray()
    }

    private class FakeUpstoxInstrumentDao : UpstoxInstrumentDao {
        private val store = LinkedHashMap<String, UpstoxInstrumentEntity>()
        private val metaFlow = MutableStateFlow<UpstoxSyncMetadataEntity?>(null)
        var atomicReplaceCount = 0

        override suspend fun getByInstrumentKey(instrumentKey: String): UpstoxInstrumentEntity? =
            store[instrumentKey]

        override suspend fun findByIsin(isin: String): List<UpstoxInstrumentEntity> =
            store.values
                .filter { it.isin.equals(isin, ignoreCase = true) }
                .sortedBy { if (it.segment == "NSE_EQ") 0 else 1 }
                .take(10)

        override suspend fun findByTradingSymbol(symbol: String): List<UpstoxInstrumentEntity> =
            store.values
                .filter { it.tradingSymbol.equals(symbol, ignoreCase = true) }
                .sortedBy {
                    when (it.segment) {
                        "NSE_EQ" -> 0
                        "NSE_INDEX" -> 1
                        "BSE_INDEX" -> 2
                        else -> 3
                    }
                }
                .take(10)

        override suspend fun getAllIndices(): List<UpstoxInstrumentEntity> =
            store.values.filter { it.segment == "NSE_INDEX" || it.segment == "BSE_INDEX" }

        override suspend fun findNseEquitiesBySymbols(symbols: List<String>): List<UpstoxInstrumentEntity> {
            val upperSet = symbols.map { it.uppercase(Locale.US) }.toSet()
            return store.values.filter {
                it.segment == "NSE_EQ" && upperSet.contains(it.tradingSymbol.uppercase(Locale.US))
            }
        }

        override suspend fun findNiftyIndexFutures(minExpiryEpochMs: Long): List<UpstoxInstrumentEntity> =
            store.values.filter {
                it.segment == "NSE_FO" &&
                    (it.instrumentType.equals("FUTIDX", true) || it.instrumentType.equals("FUT", true)) &&
                    (it.expiry ?: 0L) >= minExpiryEpochMs &&
                    it.tradingSymbol.uppercase(Locale.US).startsWith("NIFTY") &&
                    !it.tradingSymbol.uppercase(Locale.US).startsWith("NIFTYNXT") &&
                    !it.tradingSymbol.uppercase(Locale.US).startsWith("NIFTYMID") &&
                    !it.tradingSymbol.uppercase(Locale.US).startsWith("NIFTYFIN") &&
                    !it.tradingSymbol.uppercase(Locale.US).startsWith("NIFTYBANK")
            }.sortedBy { it.expiry ?: Long.MAX_VALUE }.take(5)

        override suspend fun getNseEquities(limit: Int): List<UpstoxInstrumentEntity> =
            store.values
                .filter { it.segment == "NSE_EQ" }
                .sortedBy { it.tradingSymbol }
                .take(limit)

        override suspend fun searchInstruments(
            rawQuery: String,
            prefixPattern: String,
            containsPattern: String,
            limit: Int
        ): List<UpstoxInstrumentEntity> {
            val q = rawQuery.trim().uppercase(Locale.US)
            return store.values
                .filter { entity ->
                    entity.tradingSymbol.uppercase(Locale.US).contains(q) ||
                        entity.name.uppercase(Locale.US).contains(q) ||
                        entity.instrumentKey.uppercase(Locale.US).contains(q) ||
                        (entity.isin?.uppercase(Locale.US)?.contains(q) == true)
                }
                .sortedWith(
                    compareBy<UpstoxInstrumentEntity>(
                        {
                            val sym = it.tradingSymbol.uppercase(Locale.US)
                            when {
                                sym == q -> 0
                                sym.startsWith(q) -> 1
                                it.segment == "NSE_INDEX" || it.segment == "BSE_INDEX" -> 2
                                it.segment == "NSE_EQ" -> 3
                                else -> 4
                            }
                        },
                        { it.tradingSymbol.length },
                        { it.tradingSymbol }
                    )
                )
                .take(limit)
        }

        override suspend fun getFeaturedInstruments(limit: Int): List<UpstoxInstrumentEntity> =
            store.values
                .filter { it.segment in setOf("NSE_INDEX", "BSE_INDEX", "NSE_EQ") }
                .sortedWith(
                    compareBy(
                        { if (it.segment == "NSE_INDEX" || it.segment == "BSE_INDEX") 0 else 1 },
                        { it.tradingSymbol }
                    )
                )
                .take(limit)

        override suspend fun getTotalCount(): Int = store.size

        override suspend fun getCountBySegment(segment: String): Int =
            store.values.count { it.segment == segment }

        override suspend fun getLastSyncedEpochMs(): Long? =
            store.values.maxOfOrNull { it.lastSyncedEpochMs }

        override fun observeSyncMetadata(): Flow<UpstoxSyncMetadataEntity?> = metaFlow

        override suspend fun getSyncMetadata(): UpstoxSyncMetadataEntity? = metaFlow.value

        override suspend fun insertBatch(items: List<UpstoxInstrumentEntity>) {
            items.forEach { store[it.instrumentKey] = it }
        }

        override suspend fun upsertSyncMetadata(metadata: UpstoxSyncMetadataEntity) {
            metaFlow.value = metadata
        }

        override suspend fun deleteAllInstruments() {
            store.clear()
        }

        override suspend fun replaceRegistryAtomically(
            instruments: List<UpstoxInstrumentEntity>,
            metadata: UpstoxSyncMetadataEntity
        ) {
            atomicReplaceCount++
            super.replaceRegistryAtomically(instruments, metadata)
        }
    }

    @Test
    fun gzipStreamingParser_parsesNseAndBseMasterRecordsWithFieldExtraction() {
        val sampleJson = """
            [
              {
                "segment": "NSE_INDEX",
                "name": "Nifty 50",
                "exchange": "NSE",
                "instrument_type": "INDEX",
                "instrument_key": "NSE_INDEX|Nifty 50",
                "trading_symbol": "Nifty 50",
                "lot_size": 75,
                "tick_size": 0.05
              },
              {
                "segment": "NSE_EQ",
                "name": "RELIANCE INDUSTRIES LTD",
                "exchange": "NSE",
                "isin": "INE002A01018",
                "instrument_type": "EQ",
                "instrument_key": "NSE_EQ|INE002A01018",
                "trading_symbol": "RELIANCE",
                "lot_size": 1,
                "freeze_quantity": 100000
              },
              {
                "segment": "BSE_INDEX",
                "name": "SENSEX",
                "exchange": "BSE",
                "instrument_type": "INDEX",
                "instrument_key": "BSE_INDEX|SENSEX",
                "trading_symbol": "SENSEX"
              },
              {
                "segment": "BSE_EQ",
                "name": "TATA ELXSI LTD",
                "exchange": "BSE",
                "isin": "INE670A01012",
                "instrument_type": "A",
                "instrument_key": "BSE_EQ|INE670A01012",
                "trading_symbol": "TATAELXSI"
              }
            ]
        """.trimIndent()

        val gzBytes = gzipBytes(sampleJson)
        val result = UpstoxInstrumentMasterParser.parseGzipStream(
            compressedStream = ByteArrayInputStream(gzBytes),
            syncedEpochMs = 1_700_000_000_000L
        )

        assertEquals(4, result.stats.totalScanned)
        assertEquals(4, result.stats.acceptedCount)
        assertEquals(1, result.stats.nseIndexCount)
        assertEquals(1, result.stats.nseEqCount)
        assertEquals(1, result.stats.bseIndexCount)
        assertEquals(1, result.stats.bseEqCount)

        val rel = result.instruments.first { it.instrumentKey == "NSE_EQ|INE002A01018" }
        assertEquals("RELIANCE", rel.tradingSymbol)
        assertEquals("INE002A01018", rel.isin)
        assertEquals("RELIANCE INDUSTRIES LTD", rel.name)
        assertEquals("NSE", rel.exchange)
        assertEquals("EQ", rel.instrumentType)
        assertNull(rel.expiry)
        assertNull(rel.strikePrice)
    }

    @Test
    fun instrumentTypeFiltering_excludesUnsupportedSegmentsByDefaultAndParsesFnoWhenEnabled() {
        val sampleJson = """
            [
              {"segment":"NSE_EQ","name":"HDFC BANK","exchange":"NSE","isin":"INE040A01034","instrument_type":"EQ","instrument_key":"NSE_EQ|INE040A01034","trading_symbol":"HDFCBANK"},
              {"segment":"NSE_EQ","name":"GOVT BOND","exchange":"NSE","isin":"IN0020200001","instrument_type":"GS","instrument_key":"NSE_EQ|IN0020200001","trading_symbol":"726GS2033"},
              {"segment":"NSE_FO","name":"NIFTY 24000 CE","exchange":"NSE","instrument_type":"CE","instrument_key":"NSE_FO|45001","trading_symbol":"NIFTY24000CE","expiry":1767263400000,"strike_price":24000.0},
              {"segment":"MCX_FO","name":"GOLD FUT","exchange":"MCX","instrument_type":"FUTCOM","instrument_key":"MCX_FO|99999","trading_symbol":"GOLDM"}
            ]
        """.trimIndent()

        val defaultFiltered = UpstoxInstrumentMasterParser.parseGzipStream(
            ByteArrayInputStream(gzipBytes(sampleJson)),
            syncedEpochMs = 100L,
            includeFnO = false
        )
        assertEquals(1, defaultFiltered.stats.acceptedCount)
        assertEquals(3, defaultFiltered.stats.skippedUnsupportedCount)
        assertEquals("NSE_EQ|INE040A01034", defaultFiltered.instruments.single().instrumentKey)

        val withFnO = UpstoxInstrumentMasterParser.parseGzipStream(
            ByteArrayInputStream(gzipBytes(sampleJson)),
            syncedEpochMs = 100L,
            includeFnO = true
        )
        assertEquals(2, withFnO.stats.acceptedCount)
        val ce = withFnO.instruments.first { it.instrumentKey == "NSE_FO|45001" }
        assertEquals(1767263400000L, ce.expiry)
        assertEquals(24000.0, ce.strikePrice!!, 0.001)
    }

    @Test
    fun indexKeyResolution_resolvesOnlyConfirmedMasterKeysAndPreservesDefaultWsSet() {
        val masterIndices = listOf(
            UpstoxInstrumentEntity("NSE_INDEX|Nifty 50", "Nifty 50", "NSE", "NSE_INDEX", "INDEX", null, "Nifty 50", null, null, 1L),
            UpstoxInstrumentEntity("NSE_INDEX|Nifty Bank", "Nifty Bank", "NSE", "NSE_INDEX", "INDEX", null, "Nifty Bank", null, null, 1L),
            UpstoxInstrumentEntity("BSE_INDEX|SENSEX", "SENSEX", "BSE", "BSE_INDEX", "INDEX", null, "SENSEX", null, null, 1L),
            UpstoxInstrumentEntity("NSE_INDEX|Nifty Fin Service", "Nifty Fin Service", "NSE", "NSE_INDEX", "INDEX", null, "Nifty Fin Service", null, null, 1L),
            UpstoxInstrumentEntity("NSE_INDEX|India VIX", "India VIX", "NSE", "NSE_INDEX", "INDEX", null, "India VIX", null, null, 1L)
        )

        assertEquals("NSE_INDEX|Nifty 50", UpstoxInstrumentMapping.resolveConfirmedIndexKey("^NSEI", masterIndices))
        assertEquals("NSE_INDEX|Nifty Bank", UpstoxInstrumentMapping.resolveConfirmedIndexKey("BANK NIFTY", masterIndices))
        assertEquals("BSE_INDEX|SENSEX", UpstoxInstrumentMapping.resolveConfirmedIndexKey("^BSESN", masterIndices))
        assertEquals("NSE_INDEX|Nifty Fin Service", UpstoxInstrumentMapping.resolveConfirmedIndexKey("FINNIFTY", masterIndices))
        assertEquals("NSE_INDEX|India VIX", UpstoxInstrumentMapping.resolveConfirmedIndexKey("INDIA VIX", masterIndices))

        // Unconfirmed index NOT in master must resolve to null (never guess)
        assertNull(UpstoxInstrumentMapping.resolveConfirmedIndexKey("MIDCPNIFTY", masterIndices))

        // Existing WebSocket default subscription invariant remains strictly NIFTY 50 + BANK NIFTY
        assertEquals(
            setOf("NSE_INDEX|Nifty 50", "NSE_INDEX|Nifty Bank"),
            UpstoxInstrumentMapping.OFFICIAL_DEFAULT_SUBSCRIPTIONS
        )
    }

    @Test
    fun duplicateAndInvalidRecords_handledSafelyWithoutAbortingValidRows() {
        val mixedJson = """
            [
              {"segment":"NSE_EQ","name":"INFOSYS LTD","exchange":"NSE","isin":"INE009A01021","instrument_type":"EQ","instrument_key":"NSE_EQ|INE009A01021","trading_symbol":"INFY"},
              {"segment":"NSE_EQ","name":"INFOSYS DUPLICATE","exchange":"NSE","isin":"INE009A01021","instrument_type":"EQ","instrument_key":"NSE_EQ|INE009A01021","trading_symbol":"INFY"},
              {"segment":"NSE_EQ","name":"MISSING PIPE KEY","exchange":"NSE","instrument_type":"EQ","instrument_key":"INVALID_KEY","trading_symbol":"BAD1"},
              {"segment":"NSE_EQ","name":"EMPTY SYMBOL","exchange":"NSE","instrument_type":"EQ","instrument_key":"NSE_EQ|INE000000000","trading_symbol":""},
              {"segment":"NSE_FO","name":"NEGATIVE STRIKE","exchange":"NSE","instrument_type":"CE","instrument_key":"NSE_FO|111","trading_symbol":"BADSTRIKE","strike_price":-50.0},
              "unexpected_string_entry",
              {"segment":"NSE_EQ","name":"TATA CONSULTANCY SERVICES","exchange":"NSE","isin":"INE467B01029","instrument_type":"EQ","instrument_key":"NSE_EQ|INE467B01029","trading_symbol":"TCS"}
            ]
        """.trimIndent()

        val result = UpstoxInstrumentMasterParser.parseGzipStream(
            ByteArrayInputStream(gzipBytes(mixedJson)),
            syncedEpochMs = 500L,
            includeFnO = true
        )
        assertEquals(2, result.stats.acceptedCount)
        assertEquals(1, result.stats.duplicateSkippedCount)
        assertEquals(4, result.stats.skippedInvalidCount)
    }

    @Test(expected = JsonDataException::class)
    fun nonArrayRootJson_throwsExceptionToProtectAtomicSwap() {
        val invalidRoot = """{"error":"unexpected object"}"""
        UpstoxInstrumentMasterParser.parseGzipStream(
            ByteArrayInputStream(gzipBytes(invalidRoot)),
            syncedEpochMs = 1L
        )
    }

    @Test
    fun isinMappingAndFailedSync_preservesPreviousValidDatabase() = runBlocking {
        val fakeDao = FakeUpstoxInstrumentDao()
        var currentNow = 10_000_000L
        var shouldFailNetwork = false

        val nseJson = """
            [
              {"segment":"NSE_INDEX","name":"Nifty 50","exchange":"NSE","instrument_type":"INDEX","instrument_key":"NSE_INDEX|Nifty 50","trading_symbol":"Nifty 50"},
              {"segment":"NSE_EQ","name":"RELIANCE INDUSTRIES LTD","exchange":"NSE","isin":"INE002A01018","instrument_type":"EQ","instrument_key":"NSE_EQ|INE002A01018","trading_symbol":"RELIANCE"},
              {"segment":"NSE_EQ","name":"DIXON TECHNOLOGIES (INDIA) LTD","exchange":"NSE","isin":"INE935N01020","instrument_type":"EQ","instrument_key":"NSE_EQ|INE935N01020","trading_symbol":"DIXON"}
            ]
        """.trimIndent()
        val bseJson = """
            [
              {"segment":"BSE_INDEX","name":"SENSEX","exchange":"BSE","instrument_type":"INDEX","instrument_key":"BSE_INDEX|SENSEX","trading_symbol":"SENSEX"},
              {"segment":"BSE_EQ","name":"RELIANCE INDUSTRIES LTD","exchange":"BSE","isin":"INE002A01018","instrument_type":"EQ","instrument_key":"BSE_EQ|INE002A01018","trading_symbol":"RELIANCE"}
            ]
        """.trimIndent()

        val manager = UpstoxInstrumentMasterManager(
            dao = fakeDao,
            clock = { currentNow },
            streamFetcher = { url ->
                if (shouldFailNetwork) throw IOException("Simulated offline network")
                if (url.contains("NSE.json.gz")) ByteArrayInputStream(gzipBytes(nseJson))
                else ByteArrayInputStream(gzipBytes(bseJson))
            }
        )

        // Initial controlled sync
        val firstResult = manager.syncIfNeeded(force = false)
        assertTrue(firstResult is UpstoxMasterSyncResult.Synced)
        assertEquals(5, fakeDao.getTotalCount())
        assertEquals(1, fakeDao.atomicReplaceCount)

        // ISIN mapping prefers NSE_EQ when present on both NSE and BSE
        val isinResolved = manager.resolveByIsin("INE002A01018")
        assertNotNull(isinResolved)
        assertEquals("NSE_EQ|INE002A01018", isinResolved?.instrumentKey)
        assertEquals("RELIANCE", isinResolved?.tradingSymbol)

        // Controlled sync policy skips redundant download when fresh
        currentNow += 60_000L
        assertFalse(manager.shouldAutoSync(currentNow))
        val skippedResult = manager.syncIfNeeded(force = false)
        assertTrue(skippedResult is UpstoxMasterSyncResult.SkippedFresh)
        assertEquals(1, fakeDao.atomicReplaceCount)

        // Forced sync that fails offline preserves all 5 previous instruments intact
        shouldFailNetwork = true
        val failedResult = manager.syncIfNeeded(force = true)
        assertTrue(failedResult is UpstoxMasterSyncResult.FailedPreserved)
        assertEquals(5, (failedResult as UpstoxMasterSyncResult.FailedPreserved).preservedCount)
        assertEquals(5, fakeDao.getTotalCount())
        assertNotNull(manager.resolveByIsin("INE935N01020"))
    }

    @Test
    fun roomMigration5To6_createsExpectedTablesAndIndicesWithoutDroppingExistingTables() {
        assertEquals(5, MarketHistoryDatabase.MIGRATION_5_6.startVersion)
        assertEquals(6, MarketHistoryDatabase.MIGRATION_5_6.endVersion)
        assertTrue(MarketHistoryDatabase.ALL_MIGRATIONS.contains(MarketHistoryDatabase.MIGRATION_5_6))

        val executedSql = mutableListOf<String>()
        val proxyDb = Proxy.newProxyInstance(
            SupportSQLiteDatabase::class.java.classLoader,
            arrayOf(SupportSQLiteDatabase::class.java)
        ) { _, method, args ->
            if (method.name == "execSQL" && args != null && args.isNotEmpty()) {
                executedSql.add(args[0].toString())
            }
            null
        } as SupportSQLiteDatabase

        MarketHistoryDatabase.MIGRATION_5_6.migrate(proxyDb)

        val joined = executedSql.joinToString("\n")
        assertTrue(joined.contains("CREATE TABLE IF NOT EXISTS `upstox_instruments`"))
        assertTrue(joined.contains("CREATE TABLE IF NOT EXISTS `upstox_sync_metadata`"))
        assertTrue(joined.contains("`instrumentKey` TEXT NOT NULL"))
        assertTrue(joined.contains("`isin` TEXT"))
        assertTrue(joined.contains("`expiry` INTEGER"))
        assertTrue(joined.contains("`strikePrice` REAL"))
        assertTrue(joined.contains("`index_upstox_instruments_tradingSymbol`"))
        assertTrue(joined.contains("`index_upstox_instruments_isin`"))
        assertTrue(joined.contains("`index_upstox_instruments_segment`"))
        assertTrue(joined.contains("`index_upstox_instruments_name`"))
        assertFalse(joined.uppercase(Locale.US).contains("DROP TABLE"))
    }

    @Test
    fun fullRegistrySearch_exceedsOld116LimitAndFindsBySymbolNameKeyAndIsin() = runBlocking {
        val fakeDao = FakeUpstoxInstrumentDao()

        // Generate 550 NSE equities (far beyond the old 116-stock curated cap) + indices
        val nseArray = buildString {
            append("[")
            append("""{"segment":"NSE_INDEX","name":"Nifty 50","exchange":"NSE","instrument_type":"INDEX","instrument_key":"NSE_INDEX|Nifty 50","trading_symbol":"Nifty 50"},""")
            append("""{"segment":"NSE_INDEX","name":"Nifty Bank","exchange":"NSE","instrument_type":"INDEX","instrument_key":"NSE_INDEX|Nifty Bank","trading_symbol":"Nifty Bank"},""")
            for (i in 1..550) {
                val sym = if (i == 420) "ZENTEC" else "NSEEQ$i"
                val name = if (i == 420) "ZEN TECHNOLOGIES LIMITED" else "TEST INDIA EQUITY CORP $i LTD"
                val isin = if (i == 420) "INE251B01027" else String.format(Locale.US, "INE000A%05d", i)
                append("""{"segment":"NSE_EQ","name":"$name","exchange":"NSE","isin":"$isin","instrument_type":"EQ","instrument_key":"NSE_EQ|$isin","trading_symbol":"$sym"}""")
                if (i < 550) append(",")
            }
            append("]")
        }
        val bseArray = """
            [
              {"segment":"BSE_INDEX","name":"SENSEX","exchange":"BSE","instrument_type":"INDEX","instrument_key":"BSE_INDEX|SENSEX","trading_symbol":"SENSEX"}
            ]
        """.trimIndent()

        val manager = UpstoxInstrumentMasterManager(
            dao = fakeDao,
            streamFetcher = { url ->
                if (url.contains("NSE.json.gz")) ByteArrayInputStream(gzipBytes(nseArray))
                else ByteArrayInputStream(gzipBytes(bseArray))
            }
        )
        val syncRes = manager.syncIfNeeded(force = true)
        assertTrue(syncRes is UpstoxMasterSyncResult.Synced)
        assertEquals(553, fakeDao.getTotalCount())

        val provider = FreePublicMarketDataProvider(upstoxInstrumentManager = manager)

        // 1. Search by trading symbol beyond old 116 cap
        val bySym = provider.searchGlobalSymbols("ZENTEC")
        assertTrue(bySym.any { it.symbol == "ZENTEC.NS" && it.isin == "INE251B01027" })

        // 2. Search by company name
        val byName = provider.searchGlobalSymbols("ZEN TECHNOLOGIES")
        assertTrue(byName.any { it.shortSymbol == "ZENTEC" && it.upstoxInstrumentKey == "NSE_EQ|INE251B01027" })

        // 3. Search by ISIN
        val byIsin = provider.searchGlobalSymbols("INE251B01027")
        assertEquals(1, byIsin.count { it.symbol == "ZENTEC.NS" })

        // 4. Search by full Upstox instrument_key
        val byKey = provider.searchGlobalSymbols("BSE_INDEX|SENSEX")
        assertTrue(byKey.any { it.symbol == "^BSESN" && it.region == GlobalMarketRegion.INDEX_ETF })

        // 5. Existing US stocks remain searchable and deduplicated
        val usRes = provider.searchGlobalSymbols("NVDA")
        assertTrue(usRes.any { it.symbol == "NVDA" && it.region == GlobalMarketRegion.US })
    }
}
