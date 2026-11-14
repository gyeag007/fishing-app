package com.fishingapp.domain

import java.math.BigDecimal
import java.time.Duration
import java.time.Instant
import java.time.LocalDate

enum class ObservationCadence {
    CONTINUOUS,
    DAILY,
}

data class Observation(
    val id: String,
    val seriesId: String,
    val stationId: String = "",
    val measurement: Measurement,
    val value: BigDecimal?,
    val sourceUnit: String,
    val observedAt: Instant,
    val retrievedAt: Instant,
    val cadence: ObservationCadence = ObservationCadence.CONTINUOUS,
    val observationDate: LocalDate? = null,
    val statisticId: String? = null,
    val approvalStatus: String? = null,
    val qualifiers: List<String> = emptyList(),
) {
    init {
        require(id.isNotBlank()) { "Observation id must not be blank" }
        require(seriesId.isNotBlank()) { "Series id must not be blank" }
    }

    fun canonicalValue(): BigDecimal? = value?.let { measurement.toCanonical(it, sourceUnit) }
}

enum class Freshness {
    FRESH,
    STALE,
    MISSING,
    FUTURE,
}

private val STALE_AFTER: Duration = Duration.ofHours(2)

fun classifyFreshness(observation: Observation, now: Instant): Freshness = when {
    observation.value == null -> Freshness.MISSING
    observation.observedAt.isAfter(now) -> Freshness.FUTURE
    Duration.between(observation.observedAt, now) > STALE_AFTER -> Freshness.STALE
    else -> Freshness.FRESH
}
