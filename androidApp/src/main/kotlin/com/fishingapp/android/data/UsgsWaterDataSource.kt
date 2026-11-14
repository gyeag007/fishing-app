package com.fishingapp.android.data

import com.fishingapp.domain.HistoryDataSource
import com.fishingapp.domain.HistoryPage
import com.fishingapp.domain.HistoryQuery
import com.fishingapp.domain.HistoryRange
import com.fishingapp.domain.HistorySourceResult
import com.fishingapp.domain.LaunchState
import com.fishingapp.domain.Measurement
import com.fishingapp.domain.Observation
import com.fishingapp.domain.ObservationCadence
import com.fishingapp.domain.Station
import com.google.gson.JsonObject
import java.io.IOException
import java.math.BigDecimal
import java.net.URI
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.concurrent.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

data class LiveWaterSnapshot(
    val stations: List<Station>,
    val observations: List<Observation>,
    val failedParameters: Set<Measurement>,
    val retrievedAt: Instant,
)

class UsgsWaterDataSource(
    private val service: UsgsService,
    private val now: () -> Instant = Instant::now,
) : HistoryDataSource {
    suspend fun loadLiveSnapshot(state: LaunchState): LiveWaterSnapshot {
        val retrievedAt = now()
        val locationPage = parseUsgsPage(responseBody(service.locations(state.code)))
        val locationFeatures = fetchNextPages(locationPage)
        val stations = locationFeatures.mapNotNull(::parseStation)
            .filter { it.state.code == state.code }
        val stationIds = stations.mapTo(HashSet(), Station::id)

        val results = coroutineScope {
            Measurement.entries.map { measurement ->
                async {
                    try {
                        measurement to fetchLatest(state, measurement, retrievedAt)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        measurement to null
                    }
                }
            }.awaitAll()
        }
        val failed = results.filter { it.second == null }.mapTo(LinkedHashSet()) { it.first }
        val observations = results.flatMap { it.second.orEmpty() }
            .filter { it.stationId in stationIds }

        return LiveWaterSnapshot(stations, observations, failed, retrievedAt)
    }

    override suspend fun loadPage(query: HistoryQuery, pageToken: String?): HistorySourceResult {
        val expectedStatistic = when (query.range.cadence) {
            ObservationCadence.CONTINUOUS -> INSTANTANEOUS_STATISTIC
            ObservationCadence.DAILY -> DAILY_MEAN_STATISTIC
        }

        val dataSeriesId = if (pageToken != null) {
            requireTrustedNextLink(pageToken)
            null
        } else {
            if (query.stationId.isBlank()) {
                return HistorySourceResult.Unavailable("Station identity is required to find this history series.")
            }
            findSeries(query, expectedStatistic)
                ?: return HistorySourceResult.Unavailable(
                    if (query.range.cadence == ObservationCadence.DAILY) {
                        "Daily mean history is not available for this station and measurement."
                    } else {
                        "Continuous history is not available for this station and measurement."
                    },
                )
        }

        val response = if (pageToken != null) {
            service.followPage(pageToken)
        } else {
            val interval = formatInterval(query)
            when (query.range.cadence) {
                ObservationCadence.CONTINUOUS -> service.continuous(requireNotNull(dataSeriesId), interval)
                ObservationCadence.DAILY -> service.daily(requireNotNull(dataSeriesId), interval)
            }
        }
        val page = parseUsgsPage(responseBody(response))
        val retrievedAt = now()
        val observations = page.features.mapNotNull { feature ->
            parseObservation(
                feature = feature,
                fallbackSeriesId = dataSeriesId ?: query.seriesId,
                fallbackStationId = query.stationId,
                cadence = query.range.cadence,
                retrievedAt = retrievedAt,
            )
        }
        if (observations.isEmpty() && page.nextPageUrl == null) {
            return HistorySourceResult.NoObservations(retrievedAt)
        }

        return HistorySourceResult.Page(
            HistoryPage(
                observations = observations,
                statisticId = expectedStatistic,
                nextPageToken = page.nextPageUrl?.also(::requireTrustedNextLink),
                retrievedAt = retrievedAt,
            ),
        )
    }

    private suspend fun fetchLatest(
        state: LaunchState,
        measurement: Measurement,
        retrievedAt: Instant,
    ): List<Observation> {
        val first = parseUsgsPage(responseBody(service.latest(state.code, parameterCode = measurement.parameterCode)))
        val features = fetchNextPages(first)
        return features.mapNotNull { feature ->
            parseObservation(
                feature = feature,
                fallbackSeriesId = "",
                fallbackStationId = "",
                cadence = ObservationCadence.CONTINUOUS,
                retrievedAt = retrievedAt,
            )
        }.filter { it.measurement == measurement && it.statisticId == INSTANTANEOUS_STATISTIC }
    }

    private suspend fun findSeries(query: HistoryQuery, statisticId: String): String? {
        if (query.range.cadence == ObservationCadence.CONTINUOUS && query.seriesId.isNotBlank()) {
            return query.seriesId
        }
        val first = parseUsgsPage(
            responseBody(service.seriesMetadata(query.stationId, query.measurement.parameterCode)),
        )
        val candidates = fetchNextPages(first)
            .filter { feature -> feature.nestedObject("properties")?.string("statistic_id") == statisticId }
        val selected = candidates.firstOrNull { it.nestedObject("properties")?.string("primary") == "Primary" }
            ?: candidates.firstOrNull()
        return selected?.let { feature ->
            feature.nestedObject("properties")?.string("id") ?: feature.string("id")
        }
    }

    private suspend fun fetchNextPages(first: UsgsPage): List<JsonObject> {
        val features = ArrayList<JsonObject>(first.features)
        var next = first.nextPageUrl
        val visited = HashSet<String>()
        var pageCount = 1
        while (next != null) {
            requireTrustedNextLink(next)
            if (!visited.add(next)) throw IOException("USGS pagination repeated a next link")
            if (pageCount >= MAX_PAGES) throw IOException("USGS pagination exceeded its safety limit")
            val page = parseUsgsPage(responseBody(service.followPage(next)))
            features.addAll(page.features)
            next = page.nextPageUrl
            pageCount += 1
        }
        return features
    }

    private fun parseStation(feature: JsonObject): Station? {
        val properties = feature.nestedObject("properties") ?: return null
        val id = properties.string("id") ?: feature.string("id") ?: return null
        val stateCode = properties.string("state_code") ?: return null
        val state = LaunchState.fromCode(stateCode) ?: return null
        val coordinates = feature.nestedObject("geometry")
            ?.get("coordinates")
            ?.takeIf { it.isJsonArray }
            ?.asJsonArray
            ?: return null
        if (coordinates.size() < 2) return null
        val longitude = coordinates[0].asDouble
        val latitude = coordinates[1].asDouble
        val number = properties.string("monitoring_location_number") ?: id.removePrefix("USGS-")

        return runCatching {
            Station(
                id = id,
                name = properties.string("monitoring_location_name")?.trim().orEmpty()
                    .ifBlank { number },
                state = state,
                countyName = properties.string("county_name"),
                latitude = latitude,
                longitude = longitude,
                sourceUrl = "https://waterdata.usgs.gov/monitoring-location/$number/",
            )
        }.getOrNull()
    }

    private fun parseObservation(
        feature: JsonObject,
        fallbackSeriesId: String,
        fallbackStationId: String,
        cadence: ObservationCadence,
        retrievedAt: Instant,
    ): Observation? {
        val properties = feature.nestedObject("properties") ?: return null
        val parameterCode = properties.string("parameter_code") ?: return null
        val measurement = Measurement.entries.firstOrNull { it.parameterCode == parameterCode } ?: return null
        val seriesId = properties.string("time_series_id")
            ?: properties.string("id")
            ?: fallbackSeriesId
        if (seriesId.isBlank()) return null
        val stationId = properties.string("monitoring_location_id") ?: fallbackStationId
        if (stationId.isBlank()) return null
        val sourceTime = properties.string("time") ?: return null
        val observationDate = if (cadence == ObservationCadence.DAILY) {
            runCatching { LocalDate.parse(sourceTime) }.getOrNull()
                ?: runCatching { Instant.parse(sourceTime).atZone(ZoneOffset.UTC).toLocalDate() }.getOrNull()
        } else {
            null
        }
        val observedAt = if (cadence == ObservationCadence.DAILY) {
            observationDate?.atStartOfDay(ZoneOffset.UTC)?.toInstant()
        } else {
            runCatching { Instant.parse(sourceTime) }.getOrNull()
        } ?: return null
        val rawValue = properties.valueAsString("value")
        val value = rawValue?.let { runCatching { BigDecimal(it) }.getOrNull() }
        val qualifier = properties.get("qualifier")
        val qualifiers = when {
            qualifier == null || qualifier.isJsonNull -> emptyList()
            qualifier.isJsonArray -> qualifier.asJsonArray.mapNotNull {
                if (it.isJsonNull) null else runCatching { it.asString }.getOrNull()
            }
            qualifier.isJsonPrimitive -> listOfNotNull(runCatching { qualifier.asString }.getOrNull())
            else -> emptyList()
        }
        val id = feature.string("id") ?: "${seriesId}@${observedAt}"

        return Observation(
            id = id,
            seriesId = seriesId,
            stationId = stationId,
            measurement = measurement,
            value = value,
            sourceUnit = properties.string("unit_of_measure").orEmpty(),
            observedAt = observedAt,
            retrievedAt = retrievedAt,
            cadence = cadence,
            observationDate = observationDate,
            statisticId = properties.string("statistic_id"),
            approvalStatus = properties.string("approval_status"),
            qualifiers = qualifiers,
        )
    }

    private fun formatInterval(query: HistoryQuery): String? {
        val start = query.intervalStart ?: return null
        return if (query.range.cadence == ObservationCadence.DAILY) {
            "${start.atZone(ZoneOffset.UTC).toLocalDate()}/${query.intervalEnd.atZone(ZoneOffset.UTC).toLocalDate()}"
        } else {
            "${DateTimeFormatter.ISO_INSTANT.format(start)}/${DateTimeFormatter.ISO_INSTANT.format(query.intervalEnd)}"
        }
    }

    private fun requireTrustedNextLink(url: String) {
        val uri = runCatching { URI(url) }.getOrElse { throw IOException("USGS returned an invalid pagination link") }
        if (uri.scheme != "https" || uri.host != "api.waterdata.usgs.gov" || !uri.path.startsWith("/ogcapi/v1/")) {
            throw IOException("USGS returned a pagination link outside its official API")
        }
    }

    private companion object {
        const val INSTANTANEOUS_STATISTIC = "00011"
        const val DAILY_MEAN_STATISTIC = "00003"
        const val MAX_PAGES = 100
    }
}
