package com.fishingapp.domain

import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.util.concurrent.CancellationException

enum class HistoryRange(
    val duration: Duration?,
    val cadence: ObservationCadence,
) {
    HOURS_24(Duration.ofHours(24), ObservationCadence.CONTINUOUS),
    DAYS_7(Duration.ofDays(7), ObservationCadence.CONTINUOUS),
    DAYS_30(Duration.ofDays(30), ObservationCadence.CONTINUOUS),
    YEAR_1(Duration.ofDays(365), ObservationCadence.DAILY),
    YEARS_2(Duration.ofDays(730), ObservationCadence.DAILY),
    MAX(null, ObservationCadence.DAILY),
}

data class HistoryQuery(
    val seriesId: String,
    val measurement: Measurement,
    val range: HistoryRange,
    val stationId: String = "",
    val requestedAt: Instant = Instant.now(),
) {
    init {
        require(seriesId.isNotBlank()) { "Series id must not be blank" }
    }

    val intervalEnd: Instant get() = requestedAt
    val intervalStart: Instant?
        get() = when (range) {
            HistoryRange.YEAR_1 -> requestedAt.atZone(ZoneOffset.UTC).minusYears(1).toInstant()
            HistoryRange.YEARS_2 -> requestedAt.atZone(ZoneOffset.UTC).minusYears(2).toInstant()
            else -> range.duration?.let(requestedAt::minus)
        }
}

data class HistoryPage(
    val observations: List<Observation>,
    val statisticId: String,
    val nextPageToken: String?,
    val retrievedAt: Instant,
    val isComplete: Boolean = nextPageToken == null,
)

data class CachedHistory(
    val observations: List<Observation>,
    val statisticId: String,
    val loadedAt: Instant,
    val hasMore: Boolean = false,
)

sealed interface HistorySourceResult {
    data class Page(val page: HistoryPage) : HistorySourceResult
    data class NoObservations(val retrievedAt: Instant) : HistorySourceResult
    data class Unavailable(val reason: String) : HistorySourceResult
}

interface HistoryDataSource {
    suspend fun loadPage(query: HistoryQuery, pageToken: String?): HistorySourceResult
}

interface HistoryCache {
    suspend fun get(query: HistoryQuery): CachedHistory?
    suspend fun save(query: HistoryQuery, page: HistoryPage)
}

enum class HistoryOrigin {
    NETWORK,
    CACHE,
}

sealed interface HistoryLoadResult {
    data class Available(
        val page: HistoryPage,
        val origin: HistoryOrigin,
        val warning: String? = null,
    ) : HistoryLoadResult

    data class NoObservations(val retrievedAt: Instant) : HistoryLoadResult
    data class Unavailable(val reason: String) : HistoryLoadResult
    data class Failed(val reason: String) : HistoryLoadResult
}

class ObservationHistoryRepository(
    private val source: HistoryDataSource,
    private val cache: HistoryCache,
) {
    suspend fun loadPage(query: HistoryQuery, pageToken: String? = null): HistoryLoadResult = try {
        when (val result = source.loadPage(query, pageToken)) {
            is HistorySourceResult.Page -> {
                val page = result.page.copy(
                    observations = result.page.observations
                        .distinctBy(Observation::id)
                        .sortedBy(Observation::observedAt),
                )
                try {
                    cache.save(query, page)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // A cache write must not turn a successful network response into a failure.
                }
                if (page.observations.isEmpty() && page.nextPageToken == null) {
                    HistoryLoadResult.NoObservations(page.retrievedAt)
                } else {
                    HistoryLoadResult.Available(page, HistoryOrigin.NETWORK)
                }
            }

            is HistorySourceResult.NoObservations -> HistoryLoadResult.NoObservations(result.retrievedAt)
            is HistorySourceResult.Unavailable -> HistoryLoadResult.Unavailable(result.reason)
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (exception: Exception) {
        val cached = try {
            cache.get(query)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
        if (cached != null && cached.observations.isNotEmpty()) {
            val page = HistoryPage(
                observations = cached.observations.distinctBy(Observation::id).sortedBy(Observation::observedAt),
                statisticId = cached.statisticId,
                nextPageToken = null,
                retrievedAt = cached.loadedAt,
                isComplete = !cached.hasMore,
            )
            HistoryLoadResult.Available(
                page = page,
                origin = HistoryOrigin.CACHE,
                warning = exception.message ?: "History could not be refreshed",
            )
        } else {
            HistoryLoadResult.Failed(exception.message ?: "History could not be loaded")
        }
    }
}
