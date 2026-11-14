package com.fishingapp.android.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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
    Card(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(Modifier.padding(start = 16.dp, top = 14.dp, end = 8.dp, bottom = 14.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = card.snapshot.station.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = "${card.snapshot.station.state.displayName} · ${card.snapshot.station.id}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(
                    onClick = onFavoriteClick,
                    modifier = Modifier.semantics {
                        contentDescription = if (card.isFavorite) {
                            "Remove ${card.snapshot.station.name} from favorites"
                        } else {
                            "Add ${card.snapshot.station.name} to favorites"
                        }
                    },
                ) {
                    Icon(
                        imageVector = if (card.isFavorite) Icons.Outlined.Favorite else Icons.Outlined.FavoriteBorder,
                        contentDescription = null,
                        tint = if (card.isFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (card.snapshot.observations.isEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text("No cached readings", style = MaterialTheme.typography.bodySmall)
            } else {
                Spacer(Modifier.height(10.dp))
                Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    card.snapshot.observations
                        .sortedByDescending(Observation::observedAt)
                        .distinctBy(Observation::measurement)
                        .sortedBy { it.measurement.ordinal }
                        .take(3)
                        .forEach { observation ->
                            ReadingLine(observation, now, unitSystem)
                        }
                }
            }
        }
    }
}

@Composable
private fun ReadingLine(observation: Observation, now: Instant, unitSystem: UnitSystem) {
    val freshness = classifyFreshness(observation, now)
    val reading = observation.value?.let { value ->
        runCatching { observation.measurement.toDisplay(observation.measurement.toCanonical(value, observation.sourceUnit), unitSystem) }
            .getOrNull()
    }
    val label = when (observation.measurement) {
        Measurement.DISCHARGE -> "Flow"
        Measurement.GAGE_HEIGHT -> "Level"
        Measurement.WATER_TEMPERATURE -> "Temperature"
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = label,
            modifier = Modifier.width(88.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = when {
                freshness == Freshness.MISSING -> "Unavailable"
                reading == null -> "Unit unavailable"
                else -> "${reading.value.stripTrailingZeros().toPlainString()} ${reading.unit}"
            },
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
        )
        Spacer(Modifier.weight(1f))
        Text(
            text = when (freshness) {
                Freshness.FRESH -> "Fresh"
                Freshness.STALE -> "Stale · ${ageLabel(observation.observedAt, now)}"
                Freshness.MISSING -> "Missing"
                Freshness.FUTURE -> "Time unavailable"
            },
            style = MaterialTheme.typography.labelSmall,
            color = if (freshness == Freshness.FRESH) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    Text(
        "Observed ${formatObservationTime(observation)} · loaded ${formatTimestamp(observation.retrievedAt)}",
        modifier = Modifier.padding(start = 88.dp),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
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
                    else -> "${display.value.stripTrailingZeros().toPlainString()} ${display.unit}"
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
