package com.fishingapp.android.ui

import android.content.Intent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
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
import java.time.Instant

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

        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = { viewModel.toggleFavorite(detail.station) }) {
                Icon(
                    if (detail.station.isFavorite) Icons.Filled.Star else Icons.Outlined.StarOutline,
                    contentDescription = null,
                )
                Text(if (detail.station.isFavorite) " Saved" else " Save")
            }
            if (supported.isNotEmpty() && !station.id.startsWith("DWR-")) {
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

        if (station.id.startsWith("DWR-")) {
            DataNotice(if (supported.isEmpty()) "Colorado DWR has no current supported reading for this gauge. Its location is still available."
                else "Colorado DWR · Alerts are unavailable for this gauge.")
        }
        val colors = MaterialTheme.colorScheme
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Measurement.entries.forEach { type ->
                val chosen = type == detail.selectedMeasurement
                val sample = detail.station.snapshot.observations
                    .filter { it.measurement == type && (!chosen || detail.selectedSeriesId == null || it.seriesId == detail.selectedSeriesId) }
                    .maxByOrNull(Observation::observedAt)
                GaugeCell(
                    type, sample, now, unitSystem,
                    modifier = Modifier.weight(1f).selectable(
                        selected = chosen, enabled = type in supported,
                        role = Role.Tab, onClick = { if (!chosen) viewModel.selectMeasurement(type) },
                    ),
                    selected = chosen && type in supported,
                )
            }
        }
        if (supported.isNotEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    measurementTitle(detail.selectedMeasurement),
                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    if (detail.selectedRange.cadence == ObservationCadence.DAILY) {
                        if (station.id.startsWith("DWR-")) "Daily summary" else "Daily mean"
                    } else "Instantaneous",
                    style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant,
                )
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
            }
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                HistoryRange.entries.forEach { range ->
                    FilterChip(
                        selected = detail.selectedRange == range,
                        onClick = { if (detail.selectedRange != range) viewModel.selectHistoryRange(range) },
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

        DataNotice(
            "Source observations can be delayed or revised. They do not establish fishing suitability, access, or safety.",
        )

        Text("Current measurements", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        Measurement.entries.forEach { measurement ->
            val observation = detail.station.snapshot.observations
                .filter { it.measurement == measurement }
                .maxByOrNull(Observation::observedAt)
            MeasurementValueCard(observation, measurement, now, unitSystem)
        }

        detail.selectedSeriesId?.let { seriesId ->
            Text("Series $seriesId", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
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
            Text(if (station.id.startsWith("DWR-")) "Colorado DWR station page" else "U.S. Geological Survey station page")
            Spacer(Modifier.weight(1f))
            Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = "Open source station page")
        }
        OutlinedButton(
            onClick = {
                val position = "${station.latitude},${station.longitude}"
                val label = android.net.Uri.encode(station.name)
                val map = Intent(Intent.ACTION_VIEW, "geo:$position?q=$position($label)".toUri())
                runCatching { context.startActivity(map) }.onFailure {
                    android.widget.Toast.makeText(context, "No maps app available", android.widget.Toast.LENGTH_SHORT).show()
                }
            },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Open gauge location in Maps") }
        Text(
            "Source: ${if (station.id.startsWith("DWR-")) "Colorado Division of Water Resources" else "U.S. Geological Survey"}. Readings may be provisional or revised.",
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
    val graph = remember(observations, measurement, unitSystem) {
        hydrograph(observations, measurement, unitSystem)
    }
    if (graph == null) {
        DataNotice("No measurable values with supported units in this interval.")
        return
    }
    val points = graph.points
    var index by remember(graph) { mutableIntStateOf(points.lastIndex) }
    val sample = points[index]
    val colors = MaterialTheme.colorScheme
    val line = colors.primary
    val kind = when (statisticId) {
        "00003" -> "Daily mean"
        "DWR-DAILY" -> "Daily summary"
        else -> "Instantaneous"
    }
    val time = formatObservationTime(sample.source)
    val reading = "${sample.value.compact()} ${graph.unit}"
    val description = "$kind ${measurementTitle(measurement)}, $time, $reading. " +
        "Low ${graph.low.compact()}, high ${graph.high.compact()} ${graph.unit}. ${points.size} readings."
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = colors.surface),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(reading, color = line, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Text(time, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
                IconButton(onClick = { index-- }, enabled = index > 0) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Previous observation")
                }
                IconButton(onClick = { index++ }, enabled = index < points.lastIndex) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Next observation")
                }
            }
            val inset = with(LocalDensity.current) { 7.dp.toPx() }
            fun inspect(x: Float, width: Int) {
                index = graph.nearest(((x - inset) / (width - 2 * inset).coerceAtLeast(1f)).coerceIn(0f, 1f))
            }
            Canvas(
                Modifier.fillMaxWidth().height(164.dp)
                    .semantics { contentDescription = description }
                    .pointerInput(graph) { detectTapGestures { inspect(it.x, size.width) } }
                    .pointerInput(graph) {
                        detectHorizontalDragGestures(
                            onDragStart = { inspect(it.x, size.width) },
                            onHorizontalDrag = { change, _ -> change.consume(); inspect(change.position.x, size.width) },
                        )
                    },
            ) {
                val width = size.width - 2 * inset
                val height = size.height - 2 * inset
                fun pixel(point: Sample) = Offset(inset + point.x * width, inset + point.y * height)
                repeat(5) { tick ->
                    val y = inset + height * tick / 4
                    drawLine(colors.outlineVariant, Offset(inset, y), Offset(size.width - inset, y))
                }
                val surface = Path()
                val path = Path()
                points.forEachIndexed { i, point ->
                    val p = pixel(point)
                    if (!point.connected) {
                        surface.moveTo(p.x, size.height)
                        surface.lineTo(p.x, p.y)
                        path.moveTo(p.x, p.y)
                    } else {
                        surface.lineTo(p.x, p.y)
                        path.lineTo(p.x, p.y)
                    }
                    if (points.getOrNull(i + 1)?.connected != true) {
                        surface.lineTo(p.x, size.height)
                        surface.close()
                        if (!point.connected) drawCircle(line, 2.dp.toPx(), p)
                    }
                }
                drawPath(surface, Brush.verticalGradient(listOf(line.copy(alpha = 0.25f), line.copy(alpha = 0.02f))))
                drawPath(path, line, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                val selected = pixel(sample)
                drawLine(line.copy(alpha = 0.6f), Offset(selected.x, 0f), Offset(selected.x, size.height), 1.dp.toPx())
                drawCircle(colors.surface, inset, selected)
                drawCircle(line, 4.dp.toPx(), selected)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Low  ${graph.low.compact()} ${graph.unit}", style = MaterialTheme.typography.labelMedium)
                Text("High  ${graph.high.compact()} ${graph.unit}", style = MaterialTheme.typography.labelMedium)
            }
            Text(
                "Tap or drag to inspect · ${points.size} readings",
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
            )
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
