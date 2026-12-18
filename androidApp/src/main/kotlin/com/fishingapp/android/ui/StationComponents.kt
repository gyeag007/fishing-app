package com.fishingapp.android.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.sp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fishingapp.android.data.StationCard
import com.fishingapp.domain.Freshness
import com.fishingapp.domain.Measurement
import com.fishingapp.domain.Observation
import com.fishingapp.domain.StationSnapshot
import com.fishingapp.domain.UnitSystem
import com.fishingapp.domain.classifyFreshness
import java.math.BigDecimal
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun StationCardRow(
    card: StationCard,
    now: Instant,
    unitSystem: UnitSystem,
    onClick: () -> Unit,
    onFavoriteClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val station = card.snapshot.station
    val colors = MaterialTheme.colorScheme
    Card(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = colors.surface),
        shape = RoundedCornerShape(14.dp),
    ) {
        Column(Modifier.padding(start = 14.dp, end = 10.dp, top = 10.dp, bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        station.name, style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        "${station.state.displayName}  ·  ${if (station.id.startsWith("DWR-")) "DWR" else "USGS"}  ·  ${station.id.removePrefix("DWR-")}",
                        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onFavoriteClick) {
                    Icon(
                        if (card.isFavorite) Icons.Filled.Star else Icons.Outlined.StarOutline,
                        if (card.isFavorite) "Remove ${station.name} from favorites" else "Save ${station.name}",
                        tint = if (card.isFavorite) Sun else colors.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.height(9.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Measurement.entries.forEach { type ->
                    val sample = card.snapshot.observations.filter { it.measurement == type }
                        .maxByOrNull { it.observedAt }
                    GaugeCell(type, sample, now, unitSystem, Modifier.weight(1f))
                }
            }
        }
    }
}

internal fun Observation.reading(units: UnitSystem) = runCatching {
    canonicalValue()?.let { measurement.toDisplay(it, units) }
}.getOrNull()

internal fun BigDecimal.compact(): String {
    val rounded = setScale(2, java.math.RoundingMode.HALF_UP)
    return if (rounded.signum() == 0 && signum() != 0) {
        round(java.math.MathContext(2)).stripTrailingZeros().toPlainString()
    } else rounded.stripTrailingZeros().toPlainString()
}

@Composable
internal fun GaugeCell(
    type: Measurement,
    sample: Observation?,
    now: Instant,
    units: UnitSystem,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    val fresh = sample?.let { classifyFreshness(it, now) }
    val display = sample?.reading(units)
    val accent = if (selected) colors.onPrimary else colors.primary
    val caption = if (selected) colors.onPrimary else colors.onSurfaceVariant
    Column(
        modifier.background(if (selected) colors.primary else colors.surfaceVariant, RoundedCornerShape(9.dp))
            .padding(horizontal = 7.dp, vertical = 7.dp),
    ) {
        Text(
            if (type == Measurement.WATER_TEMPERATURE) "Water temp" else measurementTitle(type),
            style = MaterialTheme.typography.labelMedium, color = caption,
        )
        Text(
            buildAnnotatedString {
                append(display?.value?.compact() ?: "—")
                if (display != null) withStyle(SpanStyle(fontSize = 12.sp, fontWeight = FontWeight.Normal)) {
                    append(" ${display.unit}")
                }
            },
            style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = accent,
        )
        Text(
            when {
                sample == null -> "No data"
                display == null -> "Unavailable"
                fresh == Freshness.FUTURE -> "Check time"
                fresh == Freshness.STALE -> "Stale · ${ageLabel(sample.observedAt, now)}"
                else -> ageLabel(sample.observedAt, now)
            },
            color = if (!selected && fresh == Freshness.STALE) colors.tertiary else caption,
            style = MaterialTheme.typography.labelSmall,
        )
    }
}

@Composable
fun MeasurementValueCard(
    observation: Observation?,
    measurement: Measurement,
    now: Instant,
    unitSystem: UnitSystem,
) {
    val title = when (measurement) {
        Measurement.DISCHARGE -> "Flow"
        Measurement.GAGE_HEIGHT -> "Water level"
        Measurement.WATER_TEMPERATURE -> "Water temperature"
    }
    val freshness = observation?.let { classifyFreshness(it, now) }
    val display = observation?.value?.let { value ->
        runCatching { measurement.toDisplay(measurement.toCanonical(value, observation.sourceUnit), unitSystem) }
            .getOrNull()
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(7.dp))
            Text(
                text = when {
                    observation == null -> "Not measured"
                    freshness == Freshness.MISSING -> "No reading available"
                    display == null -> "Unsupported unit"
                    else -> "${display.value.compact()} ${display.unit}"
                },
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(5.dp))
            if (observation != null) {
                Text(
                    "Observed ${formatObservationTime(observation)} · loaded ${formatTimestamp(observation.retrievedAt)} · ${freshnessLabel(freshness!!, observation, now)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val qualifiers = listOfNotNull(observation.approvalStatus, observation.qualifiers.takeIf { it.isNotEmpty() }?.joinToString())
                if (qualifiers.isNotEmpty()) {
                    Text(
                        qualifiers.joinToString(" · "),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.tertiary,
                    )
                }
            } else {
                Text("This station does not currently report this measurement.", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
fun DataNotice(text: String, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
    ) {
        Text(
            text,
            modifier = Modifier.padding(14.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
        )
    }
}

@Composable
fun StationHeader(snapshot: StationSnapshot) {
    Column {
        Text(snapshot.station.name, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(4.dp))
        Text(
            "${snapshot.station.state.displayName} · ${snapshot.station.id}",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        snapshot.station.countyName?.let { county ->
            Text(county, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

fun formatTimestamp(instant: Instant): String =
    DateTimeFormatter.ofPattern("MMM d, h:mm a")
        .withZone(ZoneId.systemDefault())
        .format(instant)

fun formatObservationTime(observation: Observation): String = observation.observationDate
    ?.let { formatObservationDate(it) }
    ?: formatTimestamp(observation.observedAt)

private fun formatObservationDate(date: LocalDate): String =
    DateTimeFormatter.ofPattern("MMM d, yyyy").format(date)

fun ageLabel(observedAt: Instant, now: Instant): String {
    val seconds = Duration.between(observedAt, now).seconds.coerceAtLeast(0)
    return when {
        seconds < 60 -> "<1 min ago"
        seconds < 3_600 -> "${seconds / 60} min ago"
        seconds < 86_400 -> "${seconds / 3_600} hr ago"
        seconds < 172_800 -> "1 day ago"
        else -> "${seconds / 86_400} days ago"
    }
}

fun freshnessLabel(freshness: Freshness, observation: Observation, now: Instant): String = when (freshness) {
    Freshness.FRESH -> "Fresh"
    Freshness.STALE -> "Stale · ${ageLabel(observation.observedAt, now)}"
    Freshness.MISSING -> "Missing"
    Freshness.FUTURE -> "Observation time is in the future"
}

fun measurementTitle(measurement: Measurement): String = when (measurement) {
    Measurement.DISCHARGE -> "Flow"
    Measurement.GAGE_HEIGHT -> "Level"
    Measurement.WATER_TEMPERATURE -> "Temperature"
}
