package com.fishingapp.android.ui

import com.fishingapp.domain.Measurement
import com.fishingapp.domain.Observation
import com.fishingapp.domain.ObservationCadence
import com.fishingapp.domain.UnitSystem
import java.math.BigDecimal
import java.time.Instant
import org.junit.Assert.*
import org.junit.Test

class HydrographTest {
    private val level = Measurement.GAGE_HEIGHT

    private fun sample(minute: Long, value: String? = "2.5") = Observation(
        id = minute.toString(), seriesId = "gauge", measurement = level,
        value = value?.toBigDecimal(), sourceUnit = "ft",
        observedAt = Instant.EPOCH.plusSeconds(minute * 60), retrievedAt = Instant.EPOCH,
    )

    @Test fun elapsedTimeAndScrubbingRespectOutages() {
        val graph = hydrograph(
            listOf(sample(120, "4"), sample(0), sample(15, "3"), sample(30)),
            level, UnitSystem.US,
        )!!
        assertEquals(listOf(false, true, true, false), graph.points.map { it.connected })
        assertEquals(0.25f, graph.points[2].x, 0.0001f)
        assertEquals(0, graph.nearest(-0.1f))
        assertEquals(2, graph.nearest(0.35f))
        assertEquals(3, graph.nearest(1.1f))
        assertEquals(0f, graph.points.last().y, 0f)
        assertEquals("4", graph.high.compact())
    }

    @Test fun badUnitsAndMissingValuesAreBreaks() {
        val history = listOf(sample(0), sample(15, null), sample(30), sample(45).copy(sourceUnit = "?"), sample(60))
        val graph = hydrograph(history, level, UnitSystem.US)!!
        assertEquals(3, graph.points.size)
        assertTrue(graph.points.none { it.connected })
        assertNull(hydrograph(listOf(sample(1, null)), level, UnitSystem.US))
        assertNull(hydrograph(history, Measurement.DISCHARGE, UnitSystem.US))
    }

    @Test fun missingDaysAndSeriesChangesStaySeparate() {
        val history = listOf(sample(0), sample(1440), sample(4320), sample(5760).copy(seriesId = "other"))
            .map { it.copy(cadence = ObservationCadence.DAILY) }
        val points = hydrograph(history, level, UnitSystem.METRIC)!!.points
        assertEquals(listOf(false, true, false, false), points.map { it.connected })
    }

    @Test fun oneReadingIsCenteredAndUnitsAreConverted() {
        val graph = hydrograph(listOf(sample(0)), level, UnitSystem.METRIC)!!
        assertEquals(0.5f, graph.points.single().x, 0f)
        assertEquals(0.5f, graph.points.single().y, 0f)
        assertEquals("m", graph.unit)
        assertEquals(0, graph.high.compareTo(BigDecimal("0.762")))
        assertEquals("0.0001", BigDecimal("0.0001").compact())
        assertEquals("0", BigDecimal.ZERO.compact())
    }
}
