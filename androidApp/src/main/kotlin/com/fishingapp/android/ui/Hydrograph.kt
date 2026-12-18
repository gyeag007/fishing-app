package com.fishingapp.android.ui

import com.fishingapp.domain.Measurement
import com.fishingapp.domain.Observation
import com.fishingapp.domain.ObservationCadence
import com.fishingapp.domain.UnitSystem
import java.math.BigDecimal
import java.time.Duration
import kotlin.math.abs

internal data class Sample(
    val source: Observation,
    val value: BigDecimal,
    val x: Float,
    val y: Float,
    val connected: Boolean,
)

internal data class Hydrograph(
    val points: List<Sample>,
    val unit: String,
    val low: BigDecimal,
    val high: BigDecimal,
) {
    fun nearest(x: Float): Int {
        val index = points.binarySearchBy(x) { it.x }
        if (index >= 0) return index
        val right = -index - 1
        if (right == 0) return 0
        if (right == points.size) return points.lastIndex
        return if (abs(points[right].x - x) < abs(points[right - 1].x - x)) right else right - 1
    }
}

// Use elapsed time, never the row index. Preserve missing values as explicit breaks.
// For continuous gauges only connect neighbors within 1.5 times the typical interval,
// capped at 90 minutes. With insufficient evidence keep isolated readings as dots.
internal fun hydrograph(
    history: List<Observation>,
    metric: Measurement,
    units: UnitSystem,
): Hydrograph? {
    val rows = history.filter { it.measurement == metric }.sortedBy { it.observedAt }
    val values = rows.map { it.reading(units) }
    val valid = values.filterNotNull()
    if (valid.isEmpty()) return null
    val low = valid.minOf { it.value }
    val high = valid.maxOf { it.value }
    val height = (high - low).toDouble()
    val start = rows.first().observedAt
    val duration = Duration.between(start, rows.last().observedAt).toMillis()
    val steps = rows.zipWithNext { a, b -> Duration.between(a.observedAt, b.observedAt).seconds }
    val intervals = steps.filter { it > 0 }.sorted()
    val typical = if (intervals.size >= 2) intervals[(intervals.size - 1) / 2] else 0L
    val limit = minOf(5400L, typical + typical / 2)
    val points = rows.mapIndexedNotNull { index, row ->
        val display = values[index] ?: return@mapIndexedNotNull null
        val previous = rows.getOrNull(index - 1)
        val adjacent = previous != null && values[index - 1] != null &&
            previous.seriesId == row.seriesId && previous.cadence == row.cadence &&
            when (row.cadence) {
                ObservationCadence.DAILY -> steps[index - 1] == 86400L
                ObservationCadence.CONTINUOUS -> steps[index - 1] in 1L..limit
            }
        Sample(
            source = row,
            value = display.value,
            x = if (duration == 0L) 0.5f else Duration.between(start, row.observedAt).toMillis().toFloat() / duration,
            y = if (height == 0.0) 0.5f else ((high - display.value).toDouble() / height).toFloat(),
            connected = adjacent,
        )
    }
    return Hydrograph(points, valid.first().unit, low, high)
}
