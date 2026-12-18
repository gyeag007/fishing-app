package com.fishingapp.android.data

import androidx.room3.withWriteTransaction
import com.fishingapp.domain.CachedHistory
import com.fishingapp.domain.HistoryCache
import com.fishingapp.domain.HistoryPage
import com.fishingapp.domain.HistoryQuery
import com.fishingapp.domain.LaunchState
import com.fishingapp.domain.Measurement
import com.fishingapp.domain.Observation
import com.fishingapp.domain.ObservationCadence
import com.fishingapp.domain.Station
import com.fishingapp.domain.StationSnapshot
import com.google.gson.Gson
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

data class StationCard(
    val snapshot: StationSnapshot,
    val isFavorite: Boolean,
)

data class StationRefreshResult(
    val stations: List<StationCard>,
    val failedMeasurements: Set<Measurement>,
    val retrievedAt: Instant,
    val failedProviders: Set<String> = emptySet(),
)

class FishingRepository(
    private val database: LocalDatabase,
    private val waterDataSource: UsgsWaterDataSource,
    private val dwr: DwrWaterDataSource,
    private val now: () -> Instant = Instant::now,
) {
    private val stations = database.stationDao()
    private val observations = database.observationDao()
    private val gson = Gson()

    suspend fun refreshLiveStations(state: LaunchState): StationRefreshResult {
        val (usgsResult, dwrResult) = coroutineScope {
            val usgs = async { providerResult { waterDataSource.loadLiveSnapshot(state) } }
            val colorado = async {
                if (state == LaunchState.COLORADO) providerResult { dwr.loadLiveSnapshot() }
                else Result.success(null)
            }
            usgs.await() to colorado.await()
        }
        val failures = buildSet {
            if (usgsResult.isFailure) add("USGS")
            if (dwrResult.isFailure) add("Colorado DWR")
        }
        if (usgsResult.isFailure && (state != LaunchState.COLORADO || dwrResult.isFailure)) {
            throw java.io.IOException("River data sources are unavailable")
        }
        val snapshots = listOfNotNull(usgsResult.getOrNull(), dwrResult.getOrNull())
        val live = LiveWaterSnapshot(
            snapshots.flatMap { it.stations }, snapshots.flatMap { it.observations },
            snapshots.flatMap { it.failedParameters }.toSet(), now(),
        )
        database.withWriteTransaction {
            stations.upsert(live.stations.map { it.toEntity() })
            observations.upsert(live.observations.map { it.toEntity() })
            live.observations.distinctBy(Observation::seriesId).forEach { observation ->
                observations.keepLatestForSeries(observation.seriesId, observation.id)
            }
        }

        val freshByStation = live.observations
            .filter { observation ->
                val freshness = com.fishingapp.domain.classifyFreshness(observation, live.retrievedAt)
                observation.value != null && (freshness == com.fishingapp.domain.Freshness.FRESH ||
                    (observation.stationId.startsWith(DwrParser.PREFIX) && freshness == com.fishingapp.domain.Freshness.STALE))
            }
            .groupBy(Observation::stationId)
            .mapValues { (_, readings) -> latestPerSeries(readings) }
        val favoriteIds = stations.favoriteIds().toSet()
        val cards = live.stations.mapNotNull { station ->
            // An active DWR site can have seasonal gaps. Keep its location searchable.
            val fresh = freshByStation[station.id]
                ?: if (station.id.startsWith(DwrParser.PREFIX)) emptyList() else return@mapNotNull null
            StationCard(StationSnapshot(station, fresh), station.id in favoriteIds)
        }.sortedBy { it.snapshot.station.name.lowercase() }

        // Preserve cached stations from a temporarily unavailable provider with their original timestamps.
        val cached = if (failures.isEmpty()) emptyList() else cachedStations(state).filter { card ->
            val provider = if (card.snapshot.station.id.startsWith(DwrParser.PREFIX)) "Colorado DWR" else "USGS"
            provider in failures
        }
        return StationRefreshResult((cards + cached).distinctBy { it.snapshot.station.id }
            .sortedBy { it.snapshot.station.name.lowercase() }, live.failedParameters, live.retrievedAt, failures)
    }

    suspend fun cachedStations(state: LaunchState): List<StationCard> {
        val stationRows = stations.byState(state.code)
        return cardsFor(stationRows)
    }

    suspend fun favoriteStations(): List<StationCard> = cardsFor(stations.favorites())

    suspend fun station(stationId: String): StationCard? {
        val entity = stations.byId(stationId) ?: return null
        return cardsFor(listOf(entity)).firstOrNull()
    }

    suspend fun toggleFavorite(station: Station, currentlyFavorite: Boolean) {
        if (currentlyFavorite) {
            stations.removeFavorite(station.id)
        } else {
            stations.upsert(listOf(station.toEntity()))
            stations.saveFavorite(FavoriteEntity(station.id, now().toEpochMilli()))
        }
    }

    suspend fun saveAlertRule(rule: LocalAlertRuleEntity) = database.alertRuleDao().save(rule)

    suspend fun alertRules(): List<LocalAlertRuleEntity> = database.alertRuleDao().all()

    suspend fun deleteAlertRule(id: String) {
        val rule = database.alertRuleDao().byId(id) ?: return
        database.withWriteTransaction {
            if (rule.serverRevision > 0) {
                database.pendingAlertDeletionDao().save(
                    PendingAlertDeletionEntity(ruleId = id, queuedAtEpochMillis = now().toEpochMilli()),
                )
            }
            database.alertRuleDao().delete(id)
        }
    }

    suspend fun pendingAlertDeletions(): List<PendingAlertDeletionEntity> = database.pendingAlertDeletionDao().all()

    suspend fun acknowledgeAlertDeletion(ruleId: String) = database.pendingAlertDeletionDao().remove(ruleId)

    suspend fun markAlertSynced(ruleId: String, serverRevision: Long) {
        val existing = database.alertRuleDao().byId(ruleId) ?: return
        database.alertRuleDao().save(
            existing.copy(syncStatus = "SYNCED", serverRevision = serverRevision),
        )
    }

    suspend fun markAllAlertsPending() {
        database.withWriteTransaction {
            database.alertRuleDao().all().forEach { rule ->
                database.alertRuleDao().save(
                    rule.copy(syncStatus = "PENDING", serverRevision = 0),
                )
            }
            database.pendingAlertDeletionDao().clear()
        }
    }

    suspend fun clearLocalData() {
        database.withWriteTransaction {
            stations.clearFavorites()
            stations.clearStations()
            observations.clear()
            database.alertRuleDao().clear()
            database.pendingAlertDeletionDao().clear()
            database.historyCacheDao().clearObservations()
            database.historyCacheDao().clearMetadata()
        }
    }

    private suspend fun cardsFor(rows: List<StationEntity>): List<StationCard> {
        if (rows.isEmpty()) return emptyList()
        val ids = rows.map(StationEntity::id)
        val observationsByStation = ids.chunked(500)
            .flatMap { chunk -> observations.forStations(chunk) }
            .mapNotNull { it.toDomain() }
            .groupBy(Observation::stationId)
            .mapValues { (_, readings) -> latestPerSeries(readings) }
        val favoriteIds = stations.favoriteIds().toSet()
        return rows.map { row ->
            StationCard(
                snapshot = StationSnapshot(
                    station = row.toDomain(),
                    observations = observationsByStation[row.id].orEmpty(),
                ),
                isFavorite = row.id in favoriteIds,
            )
        }
    }

    private fun Station.toEntity() = StationEntity(
        id = id,
        name = name,
        stateCode = state.code,
        stateName = state.displayName,
        countyName = countyName,
        latitude = latitude,
        longitude = longitude,
        sourceUrl = sourceUrl,
    )

    private fun latestPerSeries(readings: List<Observation>): List<Observation> = readings
        .groupBy(Observation::seriesId)
        .values
        .mapNotNull { seriesReadings ->
            seriesReadings.maxWithOrNull(
                compareBy<Observation> { it.observedAt }
                    .thenBy { it.retrievedAt },
            )
        }

    private fun StationEntity.toDomain() = Station(
        id = id,
        name = name,
        state = LaunchState(stateCode, stateName),
        countyName = countyName,
        latitude = latitude,
        longitude = longitude,
        sourceUrl = sourceUrl,
    )

    private fun Observation.toEntity() = ObservationEntity(
        id = id,
        stationId = stationId,
        seriesId = seriesId,
        parameterCode = measurement.parameterCode,
        value = value?.toPlainString(),
        sourceUnit = sourceUnit,
        observedAt = observedAt.toString(),
        observationDate = observationDate?.toString(),
        retrievedAt = retrievedAt.toString(),
        cadence = cadence.name,
        approvalStatus = approvalStatus,
        qualifiersJson = gson.toJson(qualifiers),
        statisticId = statisticId.orEmpty(),
    )

    private fun ObservationEntity.toDomain(): Observation? {
        val measurement = Measurement.entries.firstOrNull { it.parameterCode == parameterCode } ?: return null
        val observedAt = runCatching { Instant.parse(observedAt) }.getOrNull() ?: return null
        val retrievedAt = runCatching { Instant.parse(retrievedAt) }.getOrNull() ?: return null
        val cadence = runCatching { ObservationCadence.valueOf(cadence) }.getOrNull()
            ?: ObservationCadence.CONTINUOUS
        val qualifiers = runCatching { gson.fromJson(qualifiersJson, Array<String>::class.java)?.toList() }
            .getOrNull()
            .orEmpty()
        return Observation(
            id = id,
            seriesId = seriesId,
            stationId = stationId,
            measurement = measurement,
            value = value?.let { runCatching { BigDecimal(it) }.getOrNull() },
            sourceUnit = sourceUnit,
            observedAt = observedAt,
            retrievedAt = retrievedAt,
            cadence = cadence,
            observationDate = observationDate?.let { runCatching { LocalDate.parse(it) }.getOrNull() },
            statisticId = statisticId.ifBlank { null },
            approvalStatus = approvalStatus,
            qualifiers = qualifiers,
        )
    }
}

class RoomHistoryCache(
    private val database: LocalDatabase,
    private val gson: Gson = Gson(),
) : HistoryCache {
    private val cache = database.historyCacheDao()

    override suspend fun get(query: HistoryQuery): CachedHistory? {
        val rangeKey = query.range.name
        val metadata = cache.metadata(query.seriesId, rangeKey) ?: return null
        val rows = cache.observations(query.seriesId, rangeKey)
        val values = rows.mapNotNull { row ->
            val measurement = Measurement.entries.firstOrNull { it.parameterCode == row.parameterCode } ?: return@mapNotNull null
            val observedAt = runCatching { Instant.parse(row.observedAt) }.getOrNull() ?: return@mapNotNull null
            val retrievedAt = runCatching { Instant.parse(row.retrievedAt) }.getOrNull() ?: return@mapNotNull null
            val cadence = runCatching { ObservationCadence.valueOf(row.cadence) }.getOrNull()
                ?: query.range.cadence
            val qualifiers = runCatching { gson.fromJson(row.qualifiersJson, Array<String>::class.java)?.toList() }
                .getOrNull()
                .orEmpty()
            Observation(
                id = row.observationId,
                seriesId = row.observationSeriesId,
                stationId = row.stationId,
                measurement = measurement,
                value = row.value?.let { runCatching { BigDecimal(it) }.getOrNull() },
                sourceUnit = row.sourceUnit,
                observedAt = observedAt,
                observationDate = row.observationDate?.let { runCatching { LocalDate.parse(it) }.getOrNull() },
                retrievedAt = retrievedAt,
                cadence = cadence,
                statisticId = row.statisticId,
                approvalStatus = row.approvalStatus,
                qualifiers = qualifiers,
            )
        }
        val loadedAt = runCatching { Instant.parse(metadata.loadedAt) }.getOrNull() ?: return null
        return CachedHistory(values, metadata.statisticId, loadedAt, metadata.hasMore)
    }

    override suspend fun save(query: HistoryQuery, page: HistoryPage) {
        val rangeKey = query.range.name
        cache.saveObservations(
            page.observations.map { observation ->
                HistoryObservationEntity(
                    seriesId = query.seriesId,
                    rangeKey = rangeKey,
                    observationId = observation.id,
                    observationSeriesId = observation.seriesId,
                    stationId = observation.stationId,
                    parameterCode = observation.measurement.parameterCode,
                    value = observation.value?.toPlainString(),
                    sourceUnit = observation.sourceUnit,
                    observedAt = observation.observedAt.toString(),
                    observationDate = observation.observationDate?.toString(),
                    retrievedAt = observation.retrievedAt.toString(),
                    cadence = observation.cadence.name,
                    statisticId = observation.statisticId ?: page.statisticId,
                    approvalStatus = observation.approvalStatus,
                    qualifiersJson = gson.toJson(observation.qualifiers),
                )
            },
        )
        cache.saveMetadata(
            HistoryCacheMetadataEntity(
                seriesId = query.seriesId,
                rangeKey = rangeKey,
                statisticId = page.statisticId,
                loadedAt = page.retrievedAt.toString(),
                hasMore = page.nextPageToken != null,
            ),
        )
    }
}

private suspend fun <T> providerResult(block: suspend () -> T): Result<T> = try {
    Result.success(block())
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (error: Exception) {
    Result.failure(error)
}
