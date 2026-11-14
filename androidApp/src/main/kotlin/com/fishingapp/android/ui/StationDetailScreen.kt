package com.fishingapp.android.ui

import android.content.Intent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.AddAlert
import androidx.compose.material.icons.outlined.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.core.net.toUri
import com.fishingapp.android.FishingViewModel
import com.fishingapp.android.StationDetailUiState
import com.fishingapp.domain.HistoryRange
import com.fishingapp.domain.Measurement
import com.fishingapp.domain.Observation
import com.fishingapp.domain.ObservationCadence
import com.fishingapp.domain.UnitSystem
import java.math.BigDecimal
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun StationDetailScreen(
    detail: StationDetailUiState,
    viewModel: FishingViewModel,
    now: Instant,
    unitSystem: UnitSystem,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val station = detail.station.snapshot.station
    val supported = detail.station.snapshot.observations
        .filter { it.value != null && it.cadence == ObservationCadence.CONTINUOUS }
        .map(Observation::measurement)
        .distinct()
    val seriesChoices = detail.station.snapshot.observations
        .filter {
            it.measurement == detail.selectedMeasurement &&
                it.value != null &&
                it.cadence == ObservationCadence.CONTINUOUS
        }
        .distinctBy(Observation::seriesId)
        .sortedByDescending(Observation::observedAt)

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        StationHeader(detail.station.snapshot)

        detail.alertNotification?.let { event ->
            val measurementLabel = event.measurement?.let(::measurementTitle) ?: "Measurement"
            val eventTimeLabel = event.observedAt?.let(::formatTimestamp) ?: "time unavailable"
            DataNotice(
                "Opened alert ${event.eventId} for $measurementLabel: ${event.value} ${event.unit}, ${event.direction} ${event.threshold} ${event.unit}, observed $eventTimeLabel. Readings below are the latest available and may be newer than this notification.",
            )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = { viewModel.toggleFavorite(detail.station) }) {
                Icon(
                    if (detail.station.isFavorite) Icons.Outlined.Favorite else Icons.Outlined.FavoriteBorder,
                    contentDescription = null,
                )
                Text(if (detail.station.isFavorite) " Saved" else " Save station")
            }
            if (supported.isNotEmpty()) {
                Button(onClick = {
                    viewModel.beginAlert(
                        stationId = station.id,
                        measurement = detail.selectedMeasurement,
                        seriesId = detail.selectedSeriesId,
                    )
                }) {
                    Icon(Icons.Outlined.AddAlert, contentDescription = null)
                    Text(" Alert")
                }
            }
        }

        DataNotice(
            "USGS observations can be delayed or revised. They do not establish fishing suitability, access, or safety.",
        )

        Text("Current measurements", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        Measurement.entries.forEach { measurement ->
            val observation = detail.station.snapshot.observations
                .filter { it.measurement == measurement }
                .maxByOrNull(Observation::observedAt)
            MeasurementValueCard(observation, measurement, now, unitSystem)
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("History", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.weight(1f))
            Text(
                if (detail.selectedRange.cadence == ObservationCadence.DAILY) "Daily mean" else "Instantaneous observations",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (supported.isNotEmpty()) {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                supported.forEach { measurement ->
                    FilterChip(
                        selected = detail.selectedMeasurement == measurement,
                        onClick = { viewModel.selectMeasurement(measurement) },
                        label = { Text(measurementTitle(measurement)) },
                    )
                }
            }
            if (seriesChoices.size > 1) {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    seriesChoices.forEach { observation ->
                        FilterChip(
                            selected = detail.selectedSeriesId == observation.seriesId,
                            onClick = { viewModel.selectSeries(observation.seriesId) },
                            label = { Text("Series ${observation.seriesId.take(8)}") },
                        )
                    }
                }
            } else {
                detail.selectedSeriesId?.let { seriesId ->
                    Text(
                        "USGS time-series ID: $seriesId",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                HistoryRange.entries.forEach { range ->
                    FilterChip(
                        selected = detail.selectedRange == range,
                        onClick = { viewModel.selectHistoryRange(range) },
                        label = { Text(rangeLabel(range)) },
                    )
                }
            }

            when {
                detail.historyLoading && detail.history.isEmpty() -> {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                        Text("  Loading history…", style = MaterialTheme.typography.bodyMedium)
                    }
                }

                detail.historyUnavailable != null -> DataNotice(detail.historyUnavailable)
                detail.historyError != null -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(detail.historyError, color = MaterialTheme.colorScheme.error)
                    OutlinedButton(onClick = viewModel::loadHistory) { Text("Retry history") }
                }

                detail.historyEmpty -> {
                    Text(
                        if (detail.nextPageToken == null) "No observations are available for this range."
                        else "No observations were returned on this page; more history can be requested.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (detail.nextPageToken != null) {
                        OutlinedButton(onClick = viewModel::loadMoreHistory) { Text("Load next page") }
                    }
                }

                detail.history.isNotEmpty() -> {
                    detail.historyWarning?.let { DataNotice("Offline cached history · $it") }
                    detail.historyOrigin?.let { origin ->
                        if (origin.name == "CACHE") {
                            val cacheLabel = "Showing cached history from ${formatTimestamp(detail.history.minOf(Observation::retrievedAt))}."
                            DataNotice(
                                if (detail.historyComplete) cacheLabel
                                else "$cacheLabel This cached record is partial; reconnect to continue paging.",
                            )
                        }
                    }
                    ObservationChart(
                        observations = detail.history,
                        measurement = detail.selectedMeasurement,
                        unitSystem = unitSystem,
                        statisticId = detail.statisticId,
                    )
                    val start = detail.history.minOfOrNull(Observation::observedAt)
                    val end = detail.history.maxOfOrNull(Observation::observedAt)
                    if (start != null && end != null) {
                        Text(
                            "Loaded interval: ${detail.history.minByOrNull(Observation::observedAt)?.let(::formatObservationTime) ?: formatTimestamp(start)} – ${detail.history.maxByOrNull(Observation::observedAt)?.let(::formatObservationTime) ?: formatTimestamp(end)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (detail.historyLoading) {
                        CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                    } else if (detail.nextPageToken != null) {
                        OutlinedButton(onClick = viewModel::loadMoreHistory) { Text("Load more history") }
                    } else if (!detail.historyComplete) {
                        OutlinedButton(onClick = viewModel::loadHistory) { Text("Reconnect and refresh history") }
                    }
                }
            }
        } else {
            DataNotice("This station has no supported current measurement series for a chart or alert.")
        }

        Text("Data source", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        OutlinedButton(
            onClick = {
                runCatching {
                    context.startActivity(Intent(Intent.ACTION_VIEW, station.sourceUrl.toUri()))
                }
            },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("U.S. Geological Survey station page")
            Spacer(Modifier.weight(1f))
            Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = "Open USGS source")
        }
        Text(
            "Source: U.S. Geological Survey. Provisional readings may be revised. This app is not affiliated with or endorsed by USGS.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun ObservationChart(
    observations: List<Observation>,
    measurement: Measurement,
    unitSystem: UnitSystem,
    statisticId: String?,
) {
    val points = observations.mapNotNull { observation ->
        val value = observation.value ?: return@mapNotNull null
        val canonical = runCatching { measurement.toCanonical(value, observation.sourceUnit) }.getOrNull()
            ?: return@mapNotNull null
        observation.observedAt to canonical.toDouble()
    }.sortedBy { it.first }
    val description = buildString {
        append("${points.size} ${if (statisticId == "00003") "daily mean" else "instantaneous"} observations.")
        append(" Points are not connected, so missing intervals remain visible.")
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(Modifier.padding(12.dp)) {
            if (points.isEmpty()) {
                Text("No numeric observations to chart.", style = MaterialTheme.typography.bodyMedium)
            } else {
                val canonicalMin = points.minOf { it.second }
                val canonicalMax = points.maxOf { it.second }
                val displayMin = measurement.toDisplay(BigDecimal.valueOf(canonicalMin), unitSystem)
                val displayMax = measurement.toDisplay(BigDecimal.valueOf(canonicalMax), unitSystem)
                val gridColor = MaterialTheme.colorScheme.outlineVariant
                val markerColor = MaterialTheme.colorScheme.primary
                val axisColor = MaterialTheme.colorScheme.outline
                Text(
                    "${displayMin.value.stripTrailingZeros().toPlainString()} – ${displayMax.value.stripTrailingZeros().toPlainString()} ${displayMax.unit}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(190.dp)
                        .semantics { contentDescription = description },
                ) {
                    val left = 12.dp.toPx()
                    val right = size.width - 12.dp.toPx()
                    val top = 12.dp.toPx()
                    val bottom = size.height - 12.dp.toPx()
                    val spanX = (right - left).coerceAtLeast(1f)
                    val spanY = (bottom - top).coerceAtLeast(1f)
                    val firstTime = points.first().first.toEpochMilli().toDouble()
                    val timeSpan = (points.last().first.toEpochMilli().toDouble() - firstTime).coerceAtLeast(1.0)
                    val valueSpan = (canonicalMax - canonicalMin).takeIf { it > 0.0 } ?: 1.0
                    repeat(4) { index ->
                        val y = top + spanY * index / 3f
                        drawLine(gridColor, Offset(left, y), Offset(right, y), strokeWidth = 1.dp.toPx())
                    }
                    points.forEach { (instant, value) ->
                        val x = left + (((instant.toEpochMilli().toDouble() - firstTime) / timeSpan) * spanX).toFloat()
                        val y = bottom - (((value - canonicalMin) / valueSpan) * spanY).toFloat()
                        drawCircle(markerColor, radius = 3.3.dp.toPx(), center = Offset(x, y))
                    }
                    drawLine(
                        axisColor,
                        Offset(left, bottom),
                        Offset(right, bottom),
                        strokeWidth = 1.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    val firstObservation = observations.minByOrNull(Observation::observedAt)
                    val lastObservation = observations.maxByOrNull(Observation::observedAt)
                    Text(firstObservation?.let(::formatObservationTime) ?: formatShortDate(points.first().first), style = MaterialTheme.typography.labelSmall)
                    Text(lastObservation?.let(::formatObservationTime) ?: formatShortDate(points.last().first), style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

private fun rangeLabel(range: HistoryRange): String = when (range) {
    HistoryRange.HOURS_24 -> "24h"
    HistoryRange.DAYS_7 -> "7d"
    HistoryRange.DAYS_30 -> "30d"
    HistoryRange.YEAR_1 -> "1y"
    HistoryRange.YEARS_2 -> "2y"
    HistoryRange.MAX -> "Max"
}

private fun formatShortDate(instant: Instant): String =
    DateTimeFormatter.ofPattern("MMM d")
        .withZone(ZoneId.systemDefault())
        .format(instant)
