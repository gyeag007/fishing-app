package com.fishingapp.domain

import java.math.BigDecimal
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals

class ObservationFreshnessTest {
    private val now = Instant.parse("2026-11-13T12:00:00Z")

    @Test
    fun `an observation exactly two hours old is still fresh`() {
        val observation = observation(
            value = BigDecimal("2.4"),
            observedAt = now.minusSeconds(2 * 60 * 60),
        )

        assertEquals(Freshness.FRESH, classifyFreshness(observation, now))
    }

    @Test
    fun `an observation older than two hours is stale`() {
        val observation = observation(
            value = BigDecimal("2.4"),
            observedAt = now.minusSeconds(2 * 60 * 60).minusNanos(1),
        )

        assertEquals(Freshness.STALE, classifyFreshness(observation, now))
    }

    @Test
    fun `a missing value is not treated as zero`() {
        val observation = observation(value = null, observedAt = now)

        assertEquals(Freshness.MISSING, classifyFreshness(observation, now))
    }

    @Test
    fun `a future-dated observation is not considered fresh`() {
        val observation = observation(value = BigDecimal("2.4"), observedAt = now.plusSeconds(1))

        assertEquals(Freshness.FUTURE, classifyFreshness(observation, now))
    }

    private fun observation(value: BigDecimal?, observedAt: Instant) = Observation(
        id = "obs-1",
        seriesId = "series-1",
        measurement = Measurement.DISCHARGE,
        value = value,
        sourceUnit = "m^3/s",
        observedAt = observedAt,
        retrievedAt = now,
    )
}
