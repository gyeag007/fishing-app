package com.fishingapp.android.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ViewList
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.fishingapp.android.BuildConfig
import com.fishingapp.android.FishingViewModel
import com.fishingapp.android.data.StationCard
import com.fishingapp.domain.LaunchState
import com.fishingapp.domain.Measurement
import com.fishingapp.domain.Observation
import com.fishingapp.domain.UnitSystem
import com.fishingapp.domain.classifyFreshness
import java.time.Instant

@Composable
fun ExploreScreen(
    viewModel: FishingViewModel,
    state: com.fishingapp.android.ExploreUiState,
    now: Instant,
    unitSystem: UnitSystem,
    locationNotice: String?,
    onNearbyClick: () -> Unit,
    onStationClick: (StationCard) -> Unit,
) {
    var previewCard by remember { mutableStateOf<StationCard?>(null) }
    val liveOrCached = state.stations.filter { card ->
        state.isOfflineCache || card.snapshot.hasFreshMeasurement(now)
    }
    val filtered = liveOrCached.filter { card ->
        val query = state.query.trim()
        query.isEmpty() || card.snapshot.station.name.contains(query, ignoreCase = true) ||
            card.snapshot.station.id.contains(query, ignoreCase = true) ||
            card.snapshot.station.state.displayName.contains(query, ignoreCase = true)
    }

    Column(Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp),
        ) {
            Text("Explore waters", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text(
                "Live USGS river observations in Colorado and Wyoming",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(14.dp))
            OutlinedTextField(
                value = state.query,
                onValueChange = viewModel::updateSearch,
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text("Station name, river, or ID") },
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                LaunchState.ALL.forEach { region ->
                    FilterChip(
                        selected = state.state.code == region.code,
                        onClick = { viewModel.selectState(region) },
                        label = { Text(if (region == LaunchState.COLORADO) "Colorado" else "Wyoming") },
                    )
                }
                Spacer(Modifier.weight(1f))
                IconButton(
                    onClick = { viewModel.setMapMode(!state.mapMode) },
                    modifier = Modifier.semantics {
                        contentDescription = if (state.mapMode) "Show station list" else "Show station map"
                    },
                ) {
                    Icon(
                        imageVector = if (state.mapMode) Icons.AutoMirrored.Outlined.ViewList else Icons.Outlined.Map,
                        contentDescription = null,
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = onNearbyClick) {
                    Icon(Icons.Outlined.LocationOn, contentDescription = null)
                    Text(" Nearby")
                }
                if (state.nearbyMode) {
                    OutlinedButton(onClick = viewModel::clearNearby) { Text("Clear nearby") }
                }
                if (state.isLoading) {
                    CircularProgressIndicator(modifier = Modifier.padding(start = 8.dp), strokeWidth = 2.dp)
                }
            }
        }

        state.warning?.let { DataNotice(it, Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) }
        locationNotice?.let { DataNotice(it, Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) }

        when {
            state.mapMode -> {
                if (BuildConfig.MAP_STYLE_URL.isBlank()) {
                    MapUnavailablePanel(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(16.dp),
                        onShowList = { viewModel.setMapMode(false) },
                    )
                } else {
                    MapLibreStationMap(
                        cards = filtered,
                        styleUrl = BuildConfig.MAP_STYLE_URL,
                        modifier = Modifier.fillMaxSize(),
                        onStationPreview = { previewCard = it },
                        onMapUnavailable = { viewModel.setMapMode(false) },
                    )
                }
            }

            state.error != null -> EmptyState(
                title = "Stations unavailable",
                body = state.error,
                action = "Try again",
                onAction = viewModel::refreshLiveStations,
            )

            state.isLoading && state.stations.isEmpty() -> LoadingState("Loading USGS stations…")

            filtered.isEmpty() -> EmptyState(
                title = if (state.query.isBlank()) "No fresh stations found" else "No matches",
                body = if (state.query.isBlank()) {
                    "No station currently has a supported observation less than two hours old. Try again later or search by station ID."
                } else {
                    "Try a different station name, river name, or USGS identifier."
                },
                action = if (state.query.isBlank()) "Refresh" else null,
                onAction = viewModel::refreshLiveStations,
            )

            else -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(filtered, key = { it.snapshot.station.id }) { card ->
                    StationCardRow(
                        card = card,
                        now = now,
                        unitSystem = unitSystem,
                        onClick = { onStationClick(card) },
                        onFavoriteClick = { viewModel.toggleFavorite(card) },
                    )
                }
                item {
                    Text(
                        "Source: U.S. Geological Survey · Measurements are observations, not forecasts or safety guidance.",
                        modifier = Modifier.padding(vertical = 12.dp, horizontal = 4.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }

    previewCard?.let { card ->
        StationPreviewDialog(
            card = card,
            now = now,
            unitSystem = unitSystem,
            onDismiss = { previewCard = null },
            onDetails = {
                previewCard = null
                onStationClick(card)
            },
            onFavorite = {
                viewModel.toggleFavorite(card)
                previewCard = null
            },
        )
    }
}

@Composable
private fun StationPreviewDialog(
    card: StationCard,
    now: Instant,
    unitSystem: UnitSystem,
    onDismiss: () -> Unit,
    onDetails: () -> Unit,
    onFavorite: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(card.snapshot.station.name) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Text("${card.snapshot.station.state.displayName} · ${card.snapshot.station.id}")
                card.snapshot.observations
                    .sortedByDescending(Observation::observedAt)
                    .distinctBy(Observation::measurement)
                    .take(3)
                    .forEach { observation ->
                        val display = observation.value?.let { value ->
                            runCatching {
                                observation.measurement.toDisplay(
                                    observation.measurement.toCanonical(value, observation.sourceUnit),
                                    unitSystem,
                                )
                            }.getOrNull()
                        }
                        Text(
                            "${measurementName(observation.measurement)}: ${display?.let { "${it.value.stripTrailingZeros().toPlainString()} ${it.unit}" } ?: "No reading"} · ${freshnessLabel(classifyFreshness(observation, now), observation, now)}",
                        )
                    }
            }
        },
        confirmButton = { Button(onClick = onDetails) { Text("View details") } },
        dismissButton = {
            androidx.compose.foundation.layout.Row {
                TextButton(onClick = onFavorite) { Text(if (card.isFavorite) "Remove favorite" else "Save station") }
                TextButton(onClick = onDismiss) { Text("Close") }
            }
        },
    )
}

private fun measurementName(measurement: Measurement): String = when (measurement) {
    Measurement.DISCHARGE -> "Flow"
    Measurement.GAGE_HEIGHT -> "Water level"
    Measurement.WATER_TEMPERATURE -> "Water temperature"
}

@Composable
fun MapUnavailablePanel(modifier: Modifier = Modifier, onShowList: () -> Unit) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(Icons.Outlined.Map, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(12.dp))
        Text("Map tiles are not configured", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        Text(
            "A licensed map tile provider has not been selected. Station search and the accessible list remain available.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(16.dp))
        Button(onClick = onShowList) { Text("Browse station list") }
    }
}

@Composable
fun LoadingState(label: String) {
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CircularProgressIndicator()
        Spacer(Modifier.height(12.dp))
        Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun EmptyState(title: String, body: String, action: String?, onAction: (() -> Unit)?) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))
        Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (action != null && onAction != null) {
            Spacer(Modifier.height(16.dp))
            Button(onClick = onAction) { Text(action) }
        }
    }
}
