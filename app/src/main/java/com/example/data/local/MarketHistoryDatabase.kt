package com.example.data.local

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "breadth_snapshots")
data class BreadthSnapshotEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val universeId: String,
    val dateStr: String,
    val timeLabel: String,
    val timestampEpochMs: Long,
    val trackedCount: Int,
    val advancing: Int,
    val declining: Int,
    val unchanged: Int,
    val adRatio: Double,
    val indexChangePct: Double?,
    val condition: String,
    val dataStatus: String,
    val source: String
)

@Entity(tableName = "sector_snapshots")
data class SectorSnapshotEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val sectorId: String,
    val dateStr: String,
    val timeLabel: String,
    val timestampEpochMs: Long,
    val pctChange: Double,
    val upCount: Int,
    val downCount: Int,
    val unchangedCount: Int,
    val totalVolume: Long,
    val proxyFlowScore: Double,
    val trend: String,
    val strongestSymbol: String,
    val weakestSymbol: String
)

@Entity(tableName = "news_impact_history")
data class NewsImpactHistoryEntity(
    @PrimaryKey val id: String,
    val headline: String,
    val sourceName: String,
    val sourceUrl: String,
    val country: String,
    val dimensionId: String,
    val publishedTimeDisplay: String,
    val eventDate: String,
    val sentiment: String,
    val affectedSectorsCsv: String,
    val affectedStocksCsv: String,
    val summary: String,
    val savedAtEpochMs: Long
)

@Entity(tableName = "fii_dii_history")
data class FiiDiiHistoryEntity(
    @PrimaryKey val dateStr: String,
    val fiiBuyCrore: Double?,
    val fiiSellCrore: Double?,
    val fiiNetCrore: Double?,
    val diiBuyCrore: Double?,
    val diiSellCrore: Double?,
    val diiNetCrore: Double?,
    val dataStatus: String,
    val source: String,
    val recordedAtEpochMs: Long
)

@Entity(tableName = "daily_report_history")
data class DailyReportHistoryEntity(
    @PrimaryKey val id: String,
    val reportDate: String,
    val reportType: String,
    val title: String,
    val overallSentiment: String,
    val confidenceScore: Int,
    val executiveSummary: String,
    val policyHighlightsJoined: String,
    val affectedSectorsJoined: String,
    val watchStocksJoined: String,
    val intradayPlaybook: String,
    val swingPlaybook: String,
    val riskWarningsJoined: String,
    val generatedAtIst: String,
    val dataSourcesJoined: String,
    val missingDataWarningsJoined: String,
    val bullishProb: Int?,
    val bearishProb: Int?,
    val sidewaysProb: Int?,
    val supportResistanceSummary: String,
    val generatedByLabel: String,
    val languageCode: String,
    val savedAtEpochMs: Long
)

@Entity(tableName = "trading_journal_entries")
data class TradingJournalEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val instrument: String,
    val side: String,
    val entryPrice: Double,
    val exitPrice: Double,
    val stopLoss: Double,
    val targetPrice: Double,
    val quantity: Int,
    val profitLossInr: Double,
    val tradeDate: String,
    val strategy: String,
    val tradeReason: String,
    val createdAtEpochMs: Long
)

@Entity(tableName = "smart_market_alerts")
data class SmartAlertEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val instrument: String,
    val displayLabel: String,
    val ruleType: String,
    val thresholdValue: Double?,
    val isEnabled: Boolean,
    val lastTriggeredEpochMs: Long,
    val lastTriggeredSummary: String,
    val createdAtEpochMs: Long
)

@Entity(tableName = "live_monitored_trades")
data class LiveMonitoredTradeEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val symbol: String,
    val displayName: String,
    val action: String,
    val entryPrice: Double,
    val currentPrice: Double,
    val initialStopLoss: Double,
    val trailingStopLoss: Double,
    val target1: Double,
    val target2: Double,
    val target3: Double,
    val unrealizedPnlPoints: Double,
    val unrealizedPnlPct: Double,
    val entryStrengthScore: Int,
    val currentStrengthScore: Int,
    val status: String,
    val statusReason: String,
    val exitPrice: Double?,
    val lastAlertMessage: String,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
    val closedAtEpochMs: Long?
)

@Entity(tableName = "categorized_watchlist")
data class CategorizedWatchlistEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val symbol: String,
    val shortSymbol: String,
    val displayName: String,
    val category: String,
    val sector: String,
    val currencySymbol: String,
    val notes: String,
    val addedAtEpochMs: Long
)

@Entity(tableName = "chart_price_levels")
data class ChartPriceLevelEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val symbol: String,
    val price: Double,
    val label: String,
    val createdAtEpochMs: Long
)

@Dao
interface MarketHistoryDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBreadthSnapshot(snapshot: BreadthSnapshotEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSectorSnapshots(snapshots: List<SectorSnapshotEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertNewsImpact(record: NewsImpactHistoryEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFiiDiiHistory(entry: FiiDiiHistoryEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDailyReportHistory(entry: DailyReportHistoryEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTradingJournalEntry(entry: TradingJournalEntity): Long

    @Query("DELETE FROM trading_journal_entries WHERE id = :id")
    suspend fun deleteTradingJournalEntry(id: Long)

    @Query("SELECT * FROM trading_journal_entries ORDER BY createdAtEpochMs DESC")
    fun observeTradingJournal(): Flow<List<TradingJournalEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSmartAlert(alert: SmartAlertEntity): Long

    @Query("UPDATE smart_market_alerts SET isEnabled = :enabled WHERE id = :id")
    suspend fun updateSmartAlertEnabled(id: Long, enabled: Boolean)

    @Query("UPDATE smart_market_alerts SET lastTriggeredEpochMs = :triggeredMs, lastTriggeredSummary = :summary WHERE id = :id")
    suspend fun markSmartAlertTriggered(id: Long, triggeredMs: Long, summary: String)

    @Query("DELETE FROM smart_market_alerts WHERE id = :id")
    suspend fun deleteSmartAlert(id: Long)

    @Query("SELECT * FROM smart_market_alerts ORDER BY createdAtEpochMs DESC")
    fun observeSmartAlerts(): Flow<List<SmartAlertEntity>>

    @Query("SELECT * FROM breadth_snapshots WHERE universeId = :universeId AND dateStr = :dateStr ORDER BY timestampEpochMs ASC")
    fun observeBreadthForDate(universeId: String, dateStr: String): Flow<List<BreadthSnapshotEntity>>

    @Query("SELECT * FROM breadth_snapshots WHERE universeId = :universeId ORDER BY timestampEpochMs DESC LIMIT 60")
    fun observeRecentBreadth(universeId: String): Flow<List<BreadthSnapshotEntity>>

    @Query("SELECT * FROM breadth_snapshots ORDER BY timestampEpochMs DESC LIMIT 80")
    suspend fun getRecentBreadthSnapshots(): List<BreadthSnapshotEntity>

    @Query("SELECT DISTINCT dateStr FROM breadth_snapshots ORDER BY dateStr DESC LIMIT 14")
    fun observeAvailableBreadthDates(): Flow<List<String>>

    @Query("SELECT * FROM breadth_snapshots WHERE universeId = :universeId AND dateStr != :todayStr ORDER BY timestampEpochMs DESC LIMIT 1")
    suspend fun getPreviousDayLastBreadth(universeId: String, todayStr: String): BreadthSnapshotEntity?

    @Query("SELECT * FROM breadth_snapshots WHERE universeId = :universeId AND dateStr = :todayStr ORDER BY timestampEpochMs ASC LIMIT 1")
    suspend fun getOpeningBreadth(universeId: String, todayStr: String): BreadthSnapshotEntity?

    @Query("SELECT * FROM sector_snapshots WHERE dateStr = :dateStr ORDER BY timestampEpochMs DESC")
    fun observeSectorSnapshotsForDate(dateStr: String): Flow<List<SectorSnapshotEntity>>

    @Query("SELECT * FROM sector_snapshots ORDER BY timestampEpochMs DESC LIMIT 45")
    suspend fun getRecentSectorSnapshots(): List<SectorSnapshotEntity>

    @Query("SELECT * FROM news_impact_history ORDER BY savedAtEpochMs DESC LIMIT 100")
    fun observeNewsImpactHistory(): Flow<List<NewsImpactHistoryEntity>>

    @Query("SELECT * FROM fii_dii_history ORDER BY recordedAtEpochMs DESC LIMIT 30")
    fun observeFiiDiiHistory(): Flow<List<FiiDiiHistoryEntity>>

    @Query("SELECT * FROM daily_report_history ORDER BY savedAtEpochMs DESC LIMIT 40")
    fun observeDailyReportHistory(): Flow<List<DailyReportHistoryEntity>>

    // Live Trade Monitoring CRUD
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLiveMonitoredTrade(trade: LiveMonitoredTradeEntity): Long

    @androidx.room.Update
    suspend fun updateLiveMonitoredTrade(trade: LiveMonitoredTradeEntity)

    @Query("DELETE FROM live_monitored_trades WHERE id = :id")
    suspend fun deleteLiveMonitoredTrade(id: Long)

    @Query("SELECT * FROM live_monitored_trades ORDER BY createdAtEpochMs DESC")
    fun observeLiveMonitoredTrades(): Flow<List<LiveMonitoredTradeEntity>>

    // Multi-Category Watchlist CRUD (Intraday, Swing, Long-Term, US Stocks)
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCategorizedWatchlistItem(item: CategorizedWatchlistEntity): Long

    @Query("DELETE FROM categorized_watchlist WHERE id = :id")
    suspend fun deleteCategorizedWatchlistItem(id: Long)

    @Query("DELETE FROM categorized_watchlist WHERE symbol = :symbol AND category = :category")
    suspend fun deleteCategorizedWatchlistBySymbol(symbol: String, category: String)

    @Query("SELECT * FROM categorized_watchlist ORDER BY addedAtEpochMs DESC")
    fun observeCategorizedWatchlist(): Flow<List<CategorizedWatchlistEntity>>

    // Persisted Chart Horizontal Price Levels per Symbol (Phase 3)
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertChartPriceLevel(level: ChartPriceLevelEntity): Long

    @Query("DELETE FROM chart_price_levels WHERE id = :id")
    suspend fun deleteChartPriceLevel(id: Long)

    @Query("DELETE FROM chart_price_levels WHERE symbol = :symbol")
    suspend fun clearChartPriceLevelsForSymbol(symbol: String)

    @Query("SELECT * FROM chart_price_levels WHERE symbol = :symbol ORDER BY price DESC")
    fun observeChartPriceLevels(symbol: String): Flow<List<ChartPriceLevelEntity>>
}

@Database(
    entities = [
        BreadthSnapshotEntity::class,
        SectorSnapshotEntity::class,
        NewsImpactHistoryEntity::class,
        FiiDiiHistoryEntity::class,
        DailyReportHistoryEntity::class,
        TradingJournalEntity::class,
        SmartAlertEntity::class,
        LiveMonitoredTradeEntity::class,
        CategorizedWatchlistEntity::class,
        ChartPriceLevelEntity::class
    ],
    version = 5,
    exportSchema = false
)
abstract class MarketHistoryDatabase : RoomDatabase() {
    abstract fun marketHistoryDao(): MarketHistoryDao

    companion object {
        @Volatile
        private var INSTANCE: MarketHistoryDatabase? = null

        /**
         * Explicit non-destructive migrations across all schema revisions (v1 -> v5).
         * Preserves existing user data (Trading Journal, Smart Alerts, Live Monitored Trades,
         * Categorized Watchlist, Breadth/Sector/FII-DII/Daily Report history).
         */
        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `fii_dii_history` (
                        `dateStr` TEXT NOT NULL,
                        `fiiBuyCrore` REAL,
                        `fiiSellCrore` REAL,
                        `fiiNetCrore` REAL,
                        `diiBuyCrore` REAL,
                        `diiSellCrore` REAL,
                        `diiNetCrore` REAL,
                        `dataStatus` TEXT NOT NULL,
                        `source` TEXT NOT NULL,
                        `recordedAtEpochMs` INTEGER NOT NULL,
                        PRIMARY KEY(`dateStr`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `daily_report_history` (
                        `id` TEXT NOT NULL,
                        `reportDate` TEXT NOT NULL,
                        `reportType` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `overallSentiment` TEXT NOT NULL,
                        `confidenceScore` INTEGER NOT NULL,
                        `executiveSummary` TEXT NOT NULL,
                        `policyHighlightsJoined` TEXT NOT NULL,
                        `affectedSectorsJoined` TEXT NOT NULL,
                        `watchStocksJoined` TEXT NOT NULL,
                        `intradayPlaybook` TEXT NOT NULL,
                        `swingPlaybook` TEXT NOT NULL,
                        `riskWarningsJoined` TEXT NOT NULL,
                        `generatedAtIst` TEXT NOT NULL,
                        `dataSourcesJoined` TEXT NOT NULL,
                        `missingDataWarningsJoined` TEXT NOT NULL,
                        `bullishProb` INTEGER,
                        `bearishProb` INTEGER,
                        `sidewaysProb` INTEGER,
                        `supportResistanceSummary` TEXT NOT NULL,
                        `generatedByLabel` TEXT NOT NULL,
                        `languageCode` TEXT NOT NULL,
                        `savedAtEpochMs` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `trading_journal_entries` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `instrument` TEXT NOT NULL,
                        `side` TEXT NOT NULL,
                        `entryPrice` REAL NOT NULL,
                        `exitPrice` REAL NOT NULL,
                        `stopLoss` REAL NOT NULL,
                        `targetPrice` REAL NOT NULL,
                        `quantity` INTEGER NOT NULL,
                        `profitLossInr` REAL NOT NULL,
                        `tradeDate` TEXT NOT NULL,
                        `strategy` TEXT NOT NULL,
                        `tradeReason` TEXT NOT NULL,
                        `createdAtEpochMs` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `smart_market_alerts` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `instrument` TEXT NOT NULL,
                        `displayLabel` TEXT NOT NULL,
                        `ruleType` TEXT NOT NULL,
                        `thresholdValue` REAL,
                        `isEnabled` INTEGER NOT NULL,
                        `lastTriggeredEpochMs` INTEGER NOT NULL,
                        `lastTriggeredSummary` TEXT NOT NULL,
                        `createdAtEpochMs` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_3_4: Migration = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `live_monitored_trades` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `symbol` TEXT NOT NULL,
                        `displayName` TEXT NOT NULL,
                        `action` TEXT NOT NULL,
                        `entryPrice` REAL NOT NULL,
                        `currentPrice` REAL NOT NULL,
                        `initialStopLoss` REAL NOT NULL,
                        `trailingStopLoss` REAL NOT NULL,
                        `target1` REAL NOT NULL,
                        `target2` REAL NOT NULL,
                        `target3` REAL NOT NULL,
                        `unrealizedPnlPoints` REAL NOT NULL,
                        `unrealizedPnlPct` REAL NOT NULL,
                        `entryStrengthScore` INTEGER NOT NULL,
                        `currentStrengthScore` INTEGER NOT NULL,
                        `status` TEXT NOT NULL,
                        `statusReason` TEXT NOT NULL,
                        `exitPrice` REAL,
                        `lastAlertMessage` TEXT NOT NULL,
                        `createdAtEpochMs` INTEGER NOT NULL,
                        `updatedAtEpochMs` INTEGER NOT NULL,
                        `closedAtEpochMs` INTEGER
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `categorized_watchlist` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `symbol` TEXT NOT NULL,
                        `shortSymbol` TEXT NOT NULL,
                        `displayName` TEXT NOT NULL,
                        `category` TEXT NOT NULL,
                        `sector` TEXT NOT NULL,
                        `currencySymbol` TEXT NOT NULL,
                        `notes` TEXT NOT NULL,
                        `addedAtEpochMs` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_4_5: Migration = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `chart_price_levels` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `symbol` TEXT NOT NULL,
                        `price` REAL NOT NULL,
                        `label` TEXT NOT NULL,
                        `createdAtEpochMs` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        val ALL_MIGRATIONS: Array<Migration> = arrayOf(
            MIGRATION_1_2,
            MIGRATION_2_3,
            MIGRATION_3_4,
            MIGRATION_4_5
        )

        fun getInstance(context: Context): MarketHistoryDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    MarketHistoryDatabase::class.java,
                    "india_us_watch_history.db"
                )
                    .addMigrations(*ALL_MIGRATIONS)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
