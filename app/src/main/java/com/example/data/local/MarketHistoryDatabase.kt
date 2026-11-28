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
        CategorizedWatchlistEntity::class
    ],
    version = 4,
    exportSchema = false
)
abstract class MarketHistoryDatabase : RoomDatabase() {
    abstract fun marketHistoryDao(): MarketHistoryDao

    companion object {
        @Volatile
        private var INSTANCE: MarketHistoryDatabase? = null

        fun getInstance(context: Context): MarketHistoryDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    MarketHistoryDatabase::class.java,
                    "india_us_watch_history.db"
                ).fallbackToDestructiveMigration().build().also { INSTANCE = it }
            }
        }
    }
}
