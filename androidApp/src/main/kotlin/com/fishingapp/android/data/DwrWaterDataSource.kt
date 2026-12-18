package com.fishingapp.android.data

import com.fishingapp.domain.*
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.http.GET
import retrofit2.http.Query
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

interface DwrService {
    @GET("telemetrystation/")
    suspend fun stations(
        @Query("stationType") type: String = "Stream Gage",
        @Query("stationStatus") status: String = "Active",
        @Query("pageSize") size: Int = 1000,
        @Query("pageIndex") page: Int = 1,
        @Query("format") format: String = "json",
    ): Response<ResponseBody>

    @GET("telemetrytimeseriesraw/")
    suspend fun raw(
        @Query("abbrev") abbrev: String, @Query("parameter") parameter: String,
        @Query("startDate") start: String, @Query("endDate") end: String,
        @Query("pageSize") size: Int = 5000, @Query("pageIndex") page: Int,
        @Query("format") format: String = "json",
    ): Response<ResponseBody>

    @GET("telemetrytimeseriesday/")
    suspend fun daily(
        @Query("abbrev") abbrev: String, @Query("parameter") parameter: String,
        @Query("startDate") start: String, @Query("endDate") end: String,
        @Query("pageSize") size: Int = 5000, @Query("pageIndex") page: Int,
        @Query("format") format: String = "json",
    ): Response<ResponseBody>
}

internal data class DwrPage(val rows: List<JsonObject>, val page: Int, val pages: Int)

internal fun parseDwrPage(body: String): DwrPage {
    val root = JsonParser.parseString(body).asJsonObject
    val rows = root.getAsJsonArray("ResultList")
        ?: throw IOException("DWR response has no result list")
    val page = root.string("PageNumber")?.toIntOrNull() ?: 1
    val pages = root.string("PageCount")?.toIntOrNull() ?: 1
    require(page >= 1 && pages >= 0) { "Invalid DWR pagination" }
    return DwrPage(rows.filter { it.isJsonObject }.map { it.asJsonObject }, page, pages)
}

internal object DwrParser {
    const val PREFIX = "DWR-"
    const val SERIES_PREFIX = "DWR:"
    val zone: ZoneId = ZoneId.of("America/Denver")

    fun measurement(parameter: String): Measurement? = when {
        parameter in setOf("DISCHRG", "DISCHG", "DISCHARG") ||
            parameter.matches(Regex("DISCHRG[1-4]")) -> Measurement.DISCHARGE
        parameter in setOf("GAGE_HT", "GH") ||
            parameter.matches(Regex("GAGE_HT[1-4]")) -> Measurement.GAGE_HEIGHT
        parameter in setOf("WATTEMP", "WATTEMPF", "WTTEMP", "WATTEMPT") ||
            parameter.matches(Regex("WATTEMP[1-4]")) -> Measurement.WATER_TEMPERATURE
        else -> null
    }

    // Raw history often omits the offset. Prefer an explicit offset when provided.
    fun timestamp(text: String): Instant? =
        runCatching { OffsetDateTime.parse(text).toInstant() }.getOrNull()
            ?: runCatching { LocalDateTime.parse(text).atZone(zone).toInstant() }.getOrNull()

    fun station(row: JsonObject): Station? = runCatching {
        val abbrev = row.string("abbrev")?.takeIf { it.matches(Regex("[A-Za-z0-9_-]+")) } ?: return null
        val name = row.string("stationName")?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val lat = row.string("latitude")?.toDoubleOrNull() ?: return null
        val lon = row.string("longitude")?.toDoubleOrNull() ?: return null
        if (lat !in 36.9..41.1 || lon !in -109.2..-102.0) return null
        if (!row.string("stationStatus").equals("Active", true)) return null
        val source = row.string("waterSource")?.trim()?.takeIf { it.isNotBlank() }
        Station(
            id = PREFIX + abbrev,
            name = if (source != null && !name.contains(source, true)) "$name · $source" else name,
            state = LaunchState.COLORADO,
            countyName = row.string("county"),
            latitude = lat, longitude = lon,
            sourceUrl = "https://dwr.state.co.us/Tools/Stations/$abbrev",
        )
    }.getOrNull()

    fun observation(row: JsonObject, retrieved: Instant, daily: Boolean = false, abbrevOverride: String? = null,
                    parameterOverride: String? = null): Observation? {
        val abbrev = abbrevOverride ?: row.string("abbrev") ?: return null
        val parameter = (parameterOverride ?: row.string("parameter"))?.uppercase() ?: return null
        val type = measurement(parameter) ?: return null
        val time = row.string(if (daily) "measDate" else "measDateTime") ?: return null
        val date = if (daily) runCatching { LocalDate.parse(time.take(10)) }.getOrNull() ?: return null else null
        val instant = date?.atStartOfDay(ZoneOffset.UTC)?.toInstant() ?: timestamp(time) ?: return null
        val unit = row.string(if (daily || abbrevOverride != null) "measUnit" else "units") ?: return null
        val value = row.string("measValue")?.toBigDecimalOrNull() ?: return null
        if (runCatching { type.toCanonical(value, unit) }.isFailure) return null
        val series = "$SERIES_PREFIX$abbrev:$parameter"
        return Observation(
            id = "$series@$instant", seriesId = series, stationId = PREFIX + abbrev,
            measurement = type, value = value, sourceUnit = unit, observedAt = instant,
            retrievedAt = retrieved, cadence = if (daily) ObservationCadence.DAILY else ObservationCadence.CONTINUOUS,
            observationDate = date, statisticId = if (daily) "DWR-DAILY" else null,
            approvalStatus = row.string("flagB"),
            qualifiers = listOfNotNull(row.string("flagA")?.takeIf { it.isNotBlank() }?.let { "DWR flag $it" }),
        )
    }
}

class DwrWaterDataSource(private val service: DwrService, private val now: () -> Instant = Instant::now) : HistoryDataSource {
    private fun page(response: Response<ResponseBody>): DwrPage {
        if (!response.isSuccessful) {
            response.errorBody()?.close()
            throw IOException("Colorado DWR request failed with HTTP ${response.code()}")
        }
        return parseDwrPage(response.body()?.use { it.string() } ?: throw IOException("Empty DWR response"))
    }

    suspend fun loadLiveSnapshot(): LiveWaterSnapshot = withContext(Dispatchers.IO) {
        val retrieved = now()
        val rows = mutableListOf<JsonObject>()
        var index = 1
        do {
            val result = page(service.stations(page = index))
            if (result.page != index || result.pages > 100) throw IOException("Invalid DWR station pagination")
            rows.addAll(result.rows)
            index++
        } while (index <= result.pages)
        val stations = rows.mapNotNull(DwrParser::station).distinctBy { it.id }
        if (stations.isEmpty()) throw IOException("No Colorado DWR gauges returned")
        val ids = stations.mapTo(HashSet()) { it.id }
        val observations = rows.mapNotNull { DwrParser.observation(it, retrieved) }.filter { it.stationId in ids }
        LiveWaterSnapshot(stations, observations, emptySet(), retrieved)
    }

    override suspend fun loadPage(query: HistoryQuery, pageToken: String?): HistorySourceResult {
        val parts = query.seriesId.split(":")
        if (parts.size != 3 || parts[0] != "DWR" ||
            !parts[1].matches(Regex("[A-Za-z0-9_-]+")) ||
            DwrParser.measurement(parts[2]) != query.measurement ||
            query.stationId != DwrParser.PREFIX + parts[1]) {
            return HistorySourceResult.Unavailable("Invalid DWR station series.")
        }
        val index = pageToken?.toIntOrNull() ?: if (pageToken == null) 1 else
            return HistorySourceResult.Unavailable("Invalid DWR history page.")
        if (index !in 1..100) return HistorySourceResult.Unavailable("DWR history exceeded the page limit.")
        val daily = query.range.cadence == ObservationCadence.DAILY
        val formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss").withZone(DwrParser.zone)
        val start = query.intervalStart ?: Instant.parse("1900-01-01T00:00:00Z")
        val result = page(if (daily) {
            service.daily(parts[1], parts[2], formatter.format(start), formatter.format(query.intervalEnd), page = index)
        } else {
            service.raw(parts[1], parts[2], formatter.format(start), formatter.format(query.intervalEnd), page = index)
        })
        if (result.page != index) throw IOException("Invalid DWR history pagination")
        val observations = result.rows.mapNotNull { row ->
            if (row.string("abbrev") != parts[1] || row.string("parameter") != parts[2]) null
            else DwrParser.observation(row, now(), daily, parts[1], parts[2])
        }.filter { it.observedAt <= query.intervalEnd && (daily || it.observedAt >= start) }
        val next = if (index < result.pages && index < 100) (index + 1).toString() else null
        if (index < result.pages && next == null) throw IOException("DWR history exceeded the page limit")
        if (observations.isEmpty() && next == null) return HistorySourceResult.NoObservations(now())
        return HistorySourceResult.Page(HistoryPage(observations, if (daily) "DWR-DAILY" else "DWR-RAW", next, now()))
    }

    companion object {
        fun create(): DwrWaterDataSource {
            val client = OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS)
                .readTimeout(40, TimeUnit.SECONDS).callTimeout(60, TimeUnit.SECONDS).build()
            val service = Retrofit.Builder()
                .baseUrl("https://dwr.state.co.us/Rest/GET/api/v2/telemetrystations/")
                .client(client).build().create(DwrService::class.java)
            return DwrWaterDataSource(service)
        }
    }
}

class WaterHistoryRouter(private val usgs: HistoryDataSource, private val dwr: HistoryDataSource) : HistoryDataSource {
    override suspend fun loadPage(query: HistoryQuery, pageToken: String?): HistorySourceResult =
        if (query.seriesId.startsWith(DwrParser.SERIES_PREFIX)) dwr.loadPage(query, pageToken)
        else usgs.loadPage(query, pageToken)
}
