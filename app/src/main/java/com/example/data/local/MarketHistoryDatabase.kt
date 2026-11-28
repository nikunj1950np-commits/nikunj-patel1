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

@Dao
interface MarketHistoryDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBreadthSnapshot(snapshot: BreadthSnapshotEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSectorSnapshots(snapshots: List<SectorSnapshotEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertNewsImpact(record: NewsImpactHistoryEntity)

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
}

@Database(
    entities = [
        BreadthSnapshotEntity::class,
        SectorSnapshotEntity::class,
        NewsImpactHistoryEntity::class
    ],
    version = 1,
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
