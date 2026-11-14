package com.fishingapp.android.data

import android.content.Context
import androidx.room3.Dao
import androidx.room3.Database
import androidx.room3.Entity
import androidx.room3.Index
import androidx.room3.ColumnInfo
import androidx.room3.PrimaryKey
import androidx.room3.Query
import androidx.room3.Room
import androidx.room3.RoomDatabase
import androidx.room3.Upsert
import androidx.room3.migration.Migration
import androidx.sqlite.driver.AndroidSQLiteDriver
import androidx.sqlite.execSQL
import androidx.sqlite.SQLiteConnection

@Entity(tableName = "stations")
data class StationEntity(
    @PrimaryKey val id: String,
    val name: String,
    val stateCode: String,
    val stateName: String,
    val countyName: String?,
    val latitude: Double,
    val longitude: Double,
    val sourceUrl: String,
)

@Entity(tableName = "favorites")
data class FavoriteEntity(
    @PrimaryKey val stationId: String,
    val savedAtEpochMillis: Long,
)

@Entity(
    tableName = "observations",
    indices = [Index("stationId"), Index("seriesId"), Index("observedAt")],
)
data class ObservationEntity(
    @PrimaryKey val id: String,
    val stationId: String,
    val seriesId: String,
    val parameterCode: String,
    val value: String?,
    val sourceUnit: String,
    val observedAt: String,
    val observationDate: String?,
    val retrievedAt: String,
    val cadence: String,
    val approvalStatus: String?,
    val qualifiersJson: String,
    val statisticId: String,
)

@Entity(tableName = "local_alert_rules", indices = [Index("stationId"), Index("seriesId")])
data class LocalAlertRuleEntity(
    @PrimaryKey val id: String,
    val stationId: String,
    val seriesId: String,
    val parameterCode: String,
    val direction: String,
    val thresholdCanonical: String,
    val enabled: Boolean,
    val revision: Long,
    val syncStatus: String,
    val modifiedAtEpochMillis: Long,
    val serverRevision: Long = 0,
)

@Entity(tableName = "pending_alert_deletions")
data class PendingAlertDeletionEntity(
    @PrimaryKey val ruleId: String,
    val queuedAtEpochMillis: Long,
)

@Entity(tableName = "history_cache_metadata", primaryKeys = ["seriesId", "rangeKey"])
data class HistoryCacheMetadataEntity(
    val seriesId: String,
    val rangeKey: String,
    val statisticId: String,
    val loadedAt: String,
    @ColumnInfo(defaultValue = "1") val hasMore: Boolean = true,
)

@Entity(
    tableName = "history_observations",
    primaryKeys = ["seriesId", "rangeKey", "observationId"],
    indices = [Index("observationId")],
)
data class HistoryObservationEntity(
    val seriesId: String,
    val rangeKey: String,
    val observationId: String,
    val observationSeriesId: String,
    val stationId: String,
    val parameterCode: String,
    val value: String?,
    val sourceUnit: String,
    val observedAt: String,
    val observationDate: String?,
    val retrievedAt: String,
    val cadence: String,
    val statisticId: String,
    val approvalStatus: String?,
    val qualifiersJson: String,
)

@Dao
interface StationDao {
    @Upsert
    suspend fun upsert(stations: List<StationEntity>)

    @Query("SELECT * FROM stations WHERE stateCode = :stateCode ORDER BY name COLLATE NOCASE")
    suspend fun byState(stateCode: String): List<StationEntity>

    @Query("SELECT stations.* FROM stations INNER JOIN favorites ON favorites.stationId = stations.id ORDER BY favorites.savedAtEpochMillis DESC")
    suspend fun favorites(): List<StationEntity>

    @Query("SELECT * FROM stations WHERE id = :stationId LIMIT 1")
    suspend fun byId(stationId: String): StationEntity?

    @Upsert
    suspend fun saveFavorite(favorite: FavoriteEntity)

    @Query("DELETE FROM favorites WHERE stationId = :stationId")
    suspend fun removeFavorite(stationId: String)

    @Query("DELETE FROM stations")
    suspend fun clearStations()

    @Query("DELETE FROM favorites")
    suspend fun clearFavorites()

    @Query("SELECT EXISTS(SELECT 1 FROM favorites WHERE stationId = :stationId)")
    suspend fun isFavorite(stationId: String): Boolean

    @Query("SELECT stationId FROM favorites")
    suspend fun favoriteIds(): List<String>
}

@Dao
interface ObservationDao {
    @Upsert
    suspend fun upsert(observations: List<ObservationEntity>)

    @Query("SELECT * FROM observations WHERE stationId = :stationId ORDER BY observedAt DESC")
    suspend fun forStation(stationId: String): List<ObservationEntity>

    @Query("SELECT * FROM observations WHERE seriesId = :seriesId ORDER BY observedAt DESC LIMIT :limit")
    suspend fun latestForSeries(seriesId: String, limit: Int): List<ObservationEntity>

    @Query("SELECT * FROM observations WHERE stationId IN (:stationIds) ORDER BY observedAt DESC")
    suspend fun forStations(stationIds: List<String>): List<ObservationEntity>

    @Query("DELETE FROM observations WHERE seriesId = :seriesId AND id != :latestId")
    suspend fun keepLatestForSeries(seriesId: String, latestId: String)

    @Query("DELETE FROM observations")
    suspend fun clear()
}

@Dao
interface HistoryCacheDao {
    @Query("SELECT * FROM history_cache_metadata WHERE seriesId = :seriesId AND rangeKey = :rangeKey LIMIT 1")
    suspend fun metadata(seriesId: String, rangeKey: String): HistoryCacheMetadataEntity?

    @Query("SELECT * FROM history_observations WHERE seriesId = :seriesId AND rangeKey = :rangeKey ORDER BY observedAt")
    suspend fun observations(seriesId: String, rangeKey: String): List<HistoryObservationEntity>

    @Upsert
    suspend fun saveMetadata(metadata: HistoryCacheMetadataEntity)

    @Upsert
    suspend fun saveObservations(observations: List<HistoryObservationEntity>)

    @Query("DELETE FROM history_observations")
    suspend fun clearObservations()

    @Query("DELETE FROM history_cache_metadata")
    suspend fun clearMetadata()
}

@Dao
interface LocalAlertRuleDao {
    @Query("SELECT * FROM local_alert_rules ORDER BY modifiedAtEpochMillis DESC")
    suspend fun all(): List<LocalAlertRuleEntity>

    @Query("SELECT * FROM local_alert_rules WHERE id = :id LIMIT 1")
    suspend fun byId(id: String): LocalAlertRuleEntity?

    @Upsert
    suspend fun save(rule: LocalAlertRuleEntity)

    @Query("DELETE FROM local_alert_rules WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM local_alert_rules")
    suspend fun clear()
}

@Dao
interface PendingAlertDeletionDao {
    @Query("SELECT * FROM pending_alert_deletions ORDER BY queuedAtEpochMillis")
    suspend fun all(): List<PendingAlertDeletionEntity>

    @Upsert
    suspend fun save(deletion: PendingAlertDeletionEntity)

    @Query("DELETE FROM pending_alert_deletions WHERE ruleId = :ruleId")
    suspend fun remove(ruleId: String)

    @Query("DELETE FROM pending_alert_deletions")
    suspend fun clear()
}

@Database(
    entities = [
        StationEntity::class,
        FavoriteEntity::class,
        ObservationEntity::class,
        LocalAlertRuleEntity::class,
        PendingAlertDeletionEntity::class,
        HistoryCacheMetadataEntity::class,
        HistoryObservationEntity::class,
    ],
    version = 3,
    exportSchema = true,
)
abstract class LocalDatabase : RoomDatabase() {
    abstract fun stationDao(): StationDao
    abstract fun observationDao(): ObservationDao
    abstract fun alertRuleDao(): LocalAlertRuleDao
    abstract fun pendingAlertDeletionDao(): PendingAlertDeletionDao
    abstract fun historyCacheDao(): HistoryCacheDao

    companion object {
        fun open(context: Context): LocalDatabase = Room
            .databaseBuilder<LocalDatabase>(context.applicationContext, "fishing-app.db")
            .setDriver(AndroidSQLiteDriver())
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
            .build()

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override suspend fun migrate(connection: SQLiteConnection) {
                connection.execSQL("ALTER TABLE observations ADD COLUMN observationDate TEXT")
                connection.execSQL("ALTER TABLE history_observations ADD COLUMN observationDate TEXT")
            }
        }

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override suspend fun migrate(connection: SQLiteConnection) {
                connection.execSQL("ALTER TABLE history_cache_metadata ADD COLUMN hasMore INTEGER NOT NULL DEFAULT 1")
            }
        }
    }
}
