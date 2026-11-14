package com.fishingapp.backend.alerts

import com.fishingapp.backend.notifications.PushGateway
import com.fishingapp.backend.notifications.PushSendResult
import com.fishingapp.backend.storage.AlertRepository
import com.fishingapp.backend.storage.DeliveryStatus
import com.fishingapp.backend.storage.PollGroup
import com.fishingapp.backend.storage.SeriesTarget
import com.fishingapp.domain.Measurement
import com.fishingapp.domain.Observation
import com.fishingapp.domain.ObservationCadence
import com.google.gson.JsonElement
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.IOException
import java.math.BigDecimal
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.time.Instant
import java.util.concurrent.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class PollCycleSummary(
    val requestedGroups: Int,
    val acceptedObservations: Int,
    val failedGroups: Int,
    val attemptedPushes: Int,
)

class AlertPollingWorker(
    private val repository: AlertRepository,
    private val pushGateway: PushGateway,
    private val apiKey: String? = null,
    private val client: HttpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(10))
        .build(),
    private val now: () -> Instant = Instant::now,
    private val wait: suspend (Duration) -> Unit = { duration -> delay(duration.toMillis()) },
) {
    suspend fun runForever() {
        while (currentCoroutineContext().isActive) {
            try {
                runOnce()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Do not log observations, installation credentials, or push tokens.
            }
            wait(POLL_INTERVAL)
        }
    }

    suspend fun runOnce(): PollCycleSummary {
        val targets = repository.enabledSeriesTargets(MAX_SERIES_PER_CYCLE)
        val targetsByGroup = targets.groupBy { PollGroup(it.stateCode, it.parameterCode) }
        var acceptedObservations = 0
        var failedGroups = 0

        for ((group, seriesTargets) in targetsByGroup) {
            try {
                val targetIds = seriesTargets.mapTo(HashSet(), SeriesTarget::seriesId)
                val observations = fetchGroup(group)
                for (observation in observations) {
                    if (observation.seriesId !in targetIds) continue
                    repository.evaluateObservation(observation, now())
                    acceptedObservations += 1
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                failedGroups += 1
            }
        }

        val pending = repository.pendingDeliveries(MAX_PUSHES_PER_CYCLE)
        for (delivery in pending) {
            val status = if (!pushGateway.isConfigured) {
                DeliveryStatus.NO_SENDER
            } else {
                when (pushGateway.send(delivery)) {
                    PushSendResult.SENT -> DeliveryStatus.SENT
                    PushSendResult.INVALID_TOKEN -> {
                        repository.removePushToken(delivery.installationId, now())
                        DeliveryStatus.INVALID_TOKEN
                    }
                    PushSendResult.RETRY -> DeliveryStatus.RETRY
                    PushSendResult.FAILED -> DeliveryStatus.FAILED
                    PushSendResult.NOT_CONFIGURED -> DeliveryStatus.NO_SENDER
                }
            }
            repository.markDelivery(
                eventId = delivery.event.id,
                status = status,
                deliveredAt = if (status == DeliveryStatus.SENT) now() else null,
            )
        }

        return PollCycleSummary(
            requestedGroups = targetsByGroup.size,
            acceptedObservations = acceptedObservations,
            failedGroups = failedGroups,
            attemptedPushes = pending.size,
        )
    }

    private suspend fun fetchGroup(group: PollGroup): List<Observation> {
        if (group.stateCode !in ALLOWED_STATES) throw IOException("Unsupported launch state")
        val measurement = Measurement.entries.firstOrNull { it.parameterCode == group.parameterCode }
            ?: throw IOException("Unsupported measurement parameter")
        var url = "$USGS_ROOT/collections/latest-continuous/items" +
            "?state_code=${group.stateCode}&agency_code=USGS&site_type_code=ST" +
            "&parameter_code=${group.parameterCode}&statistic_id=$INSTANTANEOUS_STATISTIC&limit=5000&f=json"
        val observations = ArrayList<Observation>()
        val visited = HashSet<String>()

        repeat(MAX_PAGES) { pageNumber ->
            requireTrustedUrl(url)
            if (!visited.add(url)) throw IOException("USGS pagination repeated a next link")
            val root = JsonParser.parseString(request(url)).asJsonObject
            val features = root.get("features")
                ?.takeIf { it.isJsonArray }
                ?.asJsonArray
                ?: JsonArray()
            val retrievedAt = now()
            features.forEach { element ->
                if (!element.isJsonObject) return@forEach
                parseObservation(element.asJsonObject, measurement, retrievedAt)?.let(observations::add)
            }

            val next = root.get("links")
                ?.takeIf { it.isJsonArray }
                ?.asJsonArray
                ?.asSequence()
                ?.filter { it.isJsonObject }
                ?.map { it.asJsonObject }
                ?.firstOrNull { it.string("rel") == "next" }
                ?.string("href")
            if (next == null) return observations
            url = next
            if (pageNumber == MAX_PAGES - 1) throw IOException("USGS pagination exceeded its safety limit")
        }
        return observations
    }

    private suspend fun request(url: String): String {
        var lastFailure: Exception? = null
        repeat(MAX_ATTEMPTS) { attempt ->
            try {
                val requestBuilder = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(30))
                    .header("Accept", "application/geo+json")
                    .header("User-Agent", "FishingApp-backend/0.1.0")
                apiKey?.takeIf(String::isNotBlank)?.let { requestBuilder.header("X-Api-Key", it) }
                val response = withContext(Dispatchers.IO) {
                    client.send(requestBuilder.GET().build(), HttpResponse.BodyHandlers.ofString())
                }
                if (response.statusCode() in 200..299) return response.body()
                if (response.statusCode() == 429 || response.statusCode() >= 500) {
                    lastFailure = IOException("USGS returned HTTP ${response.statusCode()}")
                    if (attempt < MAX_ATTEMPTS - 1) {
                        val retryAfterSeconds = response.headers().firstValue("Retry-After")
                            .orElse(null)
                            ?.toLongOrNull()
                            ?.coerceIn(0, MAX_RETRY_AFTER_SECONDS)
                        val delayFor = retryAfterSeconds?.let(Duration::ofSeconds)
                            ?: Duration.ofMillis(INITIAL_BACKOFF_MILLIS * (1L shl attempt))
                        wait(delayFor)
                        return@repeat
                    }
                }
                throw IOException("USGS request failed with HTTP ${response.statusCode()}")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (exception: Exception) {
                lastFailure = exception
                if (attempt < MAX_ATTEMPTS - 1) {
                    wait(Duration.ofMillis(INITIAL_BACKOFF_MILLIS * (1L shl attempt)))
                }
            }
        }
        throw IOException("USGS request failed after bounded retries", lastFailure)
    }

    private fun parseObservation(feature: JsonObject, measurement: Measurement, retrievedAt: Instant): Observation? {
        val properties = feature.get("properties")?.takeIf { it.isJsonObject }?.asJsonObject ?: return null
        val seriesId = properties.string("time_series_id") ?: return null
        val stationId = properties.string("monitoring_location_id") ?: return null
        val time = properties.string("time")?.let { text -> runCatching { Instant.parse(text) }.getOrNull() } ?: return null
        val value = properties.string("value")?.let { runCatching { BigDecimal(it) }.getOrNull() }
        val statisticId = properties.string("statistic_id")
        if (properties.string("parameter_code") != measurement.parameterCode || statisticId != INSTANTANEOUS_STATISTIC) {
            return null
        }
        val qualifiers = properties.get("qualifier")
            ?.takeIf { it.isJsonArray }
            ?.asJsonArray
            ?.mapNotNull { element -> if (element.isJsonNull) null else runCatching { element.asString }.getOrNull() }
            .orEmpty()

        return Observation(
            id = feature.string("id") ?: "$seriesId@$time",
            seriesId = seriesId,
            stationId = stationId,
            measurement = measurement,
            value = value,
            sourceUnit = properties.string("unit_of_measure").orEmpty(),
            observedAt = time,
            retrievedAt = retrievedAt,
            cadence = ObservationCadence.CONTINUOUS,
            statisticId = statisticId,
            approvalStatus = properties.string("approval_status"),
            qualifiers = qualifiers,
        )
    }

    private fun requireTrustedUrl(url: String) {
        val uri = runCatching { URI(url) }.getOrElse { throw IOException("USGS returned an invalid pagination link") }
        if (uri.scheme != "https" || uri.host != "api.waterdata.usgs.gov" || !uri.path.startsWith("/ogcapi/v1/")) {
            throw IOException("USGS returned a pagination link outside its official API")
        }
    }

    companion object {
        private const val USGS_ROOT = "https://api.waterdata.usgs.gov/ogcapi/v1"
        private const val INSTANTANEOUS_STATISTIC = "00011"
        private val ALLOWED_STATES = setOf("08", "56")
        private const val MAX_PAGES = 100
        private const val MAX_ATTEMPTS = 3
        private const val INITIAL_BACKOFF_MILLIS = 500L
        private const val MAX_RETRY_AFTER_SECONDS = 60L
        private const val MAX_SERIES_PER_CYCLE = 5_000
        private const val MAX_PUSHES_PER_CYCLE = 500
        val POLL_INTERVAL: Duration = Duration.ofMinutes(15)
    }
}

private fun JsonObject.string(key: String): String? = get(key)
    ?.takeUnless { element -> element.isJsonNull }
    ?.let { element -> runCatching { element.asString }.getOrNull() }
