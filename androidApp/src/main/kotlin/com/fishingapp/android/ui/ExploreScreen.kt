package com.fishingapp.android.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.fishingapp.android.BuildConfig
import com.fishingapp.android.ExploreUiState
import com.fishingapp.android.FishingViewModel
import com.fishingapp.android.data.StationCard
import com.fishingapp.domain.LaunchState
import com.fishingapp.domain.Measurement
import com.fishingapp.domain.UnitSystem
import java.time.Instant

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExploreScreen(
    viewModel: FishingViewModel,
    state: ExploreUiState,
    now: Instant,
    unitSystem: UnitSystem,
    locationNotice: String?,
    onNearbyClick: () -> Unit,
    onDismissLocation: () -> Unit,
    onStationClick: (StationCard) -> Unit,
) {
    val focus = LocalFocusManager.current
    val list = rememberLazyListState()
    val colors = MaterialTheme.colorScheme
    var previewId by rememberSaveable(state.state.code) { mutableStateOf<String?>(null) }
    var metric by rememberSaveable { mutableStateOf<Measurement?>(null) }
    var dwrOnly by rememberSaveable(state.state.code) { mutableStateOf(false) }
    var overview by rememberSaveable { mutableStateOf(false) }
    val colorado = state.state == LaunchState.COLORADO
    val query = state.query.trim()
    val sourceCount = state.stations.count { it.snapshot.station.state == state.state && it.snapshot.station.id.startsWith("DWR-") }
    val filtered = remember(state.stations, state.state, state.isOfflineCache, query, metric, now, dwrOnly) {
        state.stations.filter { card ->
            val site = card.snapshot.station
            val readings = card.snapshot.observations
            site.state.code == state.state.code &&
                (!dwrOnly || site.id.startsWith("DWR-")) &&
                (state.isOfflineCache || card.snapshot.hasFreshMeasurement(now) ||
                    site.id.startsWith("DWR-")) &&
                (metric == null || readings.any { sample ->
                    sample.measurement == metric && sample.value != null &&
                        (state.isOfflineCache || site.id.startsWith("DWR-") || com.fishingapp.domain.classifyFreshness(sample, now) ==
                            com.fishingapp.domain.Freshness.FRESH)
                }) &&
                matchesGauge(query, site.name, site.id, site.state.displayName, site.countyName)
        }
    }
    fun resetList() {
        previewId = null
        list.requestScrollToItem(0)
    }

    Column(Modifier.fillMaxSize()) {
        Surface(color = colors.surface) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
                TextField(
                    value = state.query,
                    onValueChange = { viewModel.updateSearch(it); resetList() },
                    placeholder = { Text("Search rivers, stations or IDs", maxLines = 1) },
                    singleLine = true,
                    leadingIcon = { Icon(Icons.Outlined.Search, "Search stations") },
                    trailingIcon = {
                        if (state.query.isNotEmpty()) {
                            IconButton(onClick = { viewModel.updateSearch(""); resetList() }) {
                                Icon(Icons.Outlined.Clear, "Clear search")
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(24.dp),
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = colors.surfaceVariant,
                        unfocusedContainerColor = colors.surfaceVariant,
                        focusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                        unfocusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                    ),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
                )
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    LaunchState.ALL.forEach { region ->
                        FilterChip(
                            selected = state.state == region,
                            onClick = {
                                focus.clearFocus()
                                onDismissLocation()
                                viewModel.selectState(region)
                                resetList()
                            },
                            label = { Text(region.displayName) },
                        )
                    }
                    if (colorado) {
                        FilterChip(
                            selected = dwrOnly,
                            onClick = { dwrOnly = !dwrOnly; resetList() },
                            label = { Text(if (state.isLoading && sourceCount == 0) "DWR …" else "DWR $sourceCount") },
                        )
                    }
                    FilterChip(
                        selected = state.nearbyMode,
                        enabled = !state.isLoading,
                        onClick = {
                            focus.clearFocus()
                            viewModel.setMapMode(false)
                            resetList()
                            onNearbyClick()
                        },
                        leadingIcon = { Icon(Icons.Outlined.MyLocation, null, Modifier.size(16.dp)) },
                        label = { Text(if (state.nearbyMode) "Nearest first ×" else "Nearby") },
                    )
                }
            }
        }
        if (state.isLoading) LinearProgressIndicator(Modifier.fillMaxWidth())
        state.warning?.let { DataNotice(it, Modifier.padding(8.dp)) }
        locationNotice?.let {
            Row(Modifier.padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(it, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                IconButton(onClick = onDismissLocation) { Icon(Icons.Outlined.Clear, "Dismiss") }
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val mode = when {
                state.isOfflineCache -> "cached gauges"
                dwrOnly -> "DWR gauges"
                colorado -> "gauges"
                else -> "USGS gauges"
            }
            Text("${filtered.size} $mode", Modifier.weight(1f),
                style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant)
            Box {
                var expanded by remember { mutableStateOf(false) }
                TextButton(onClick = { expanded = true }) {
                    Text((metric?.let(::measurementTitle) ?: "All readings") + " ▾")
                }
                DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                    (listOf<Measurement?>(null) + Measurement.entries).forEach { type ->
                        DropdownMenuItem(
                            text = { Text(type?.let(::measurementTitle) ?: "All readings") },
                            onClick = { metric = type; expanded = false; resetList() },
                        )
                    }
                }
            }
        }
        when {
            state.error != null -> EmptyState(
                "Stations unavailable", state.error, "Try again", viewModel::refreshLiveStations,
            )
            state.isLoading && filtered.isEmpty() -> LoadingState("Loading river stations…")
            filtered.isEmpty() -> {
                val restricted = query.isNotEmpty() || metric != null || dwrOnly
                EmptyState(
                    if (restricted) "No matching stations" else "No recent readings",
                    if (restricted) "Try another river, ID or measurement in ${state.state.displayName}."
                    else "No supported observations are available in this region.",
                    if (restricted) "Clear filters" else "Refresh",
                ) {
                    if (restricted) { viewModel.updateSearch(""); metric = null; dwrOnly = false; resetList() }
                    else viewModel.refreshLiveStations()
                }
            }
            state.mapMode -> key(state.state.code) {
                if (overview) {
                    Box(Modifier.fillMaxSize()) {
                    StationOverview(
                        cards = filtered, region = state.state, metric = metric, units = unitSystem, now = now,
                        onPreview = { previewId = it.snapshot.station.id },
                    )
                    FilledTonalButton(onClick = { overview = false },
                        modifier = Modifier.align(Alignment.TopEnd).padding(8.dp)) { Text("Topo map") }
                    }
                } else {
                    MapLibreStationMap(
                        cards = filtered, styleUrl = BuildConfig.MAP_STYLE_URL, modifier = Modifier.fillMaxSize(),
                        onStationPreview = { previewId = it.snapshot.station.id },
                        onMapUnavailable = { overview = true },
                    )
                }
            }
            else -> LazyColumn(
                state = list,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 14.dp),
                verticalArrangement = Arrangement.spacedBy(9.dp),
            ) {
                items(filtered, key = { it.snapshot.station.id }) { card ->
                    StationCardRow(card, now, unitSystem, { onStationClick(card) }, { viewModel.toggleFavorite(card) })
                }
                item {
                    Text("Provisional readings may change. A dash means no reading is available.",
                        style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                }
            }
        }
    }

    if (state.mapMode && previewId != null) {
        filtered.find { it.snapshot.station.id == previewId }?.let { card ->
            ModalBottomSheet(onDismissRequest = { previewId = null }) {
                Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                    fun open() { previewId = null; onStationClick(card) }
                    StationCardRow(card, now, unitSystem, ::open, { viewModel.toggleFavorite(card) })
                    Button(onClick = ::open, modifier = Modifier.fillMaxWidth()) { Text("View station history") }
                }
            }
        }
    }
}

@Composable
fun LoadingState(label: String) {
    Column(Modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterHorizontally) {
        CircularProgressIndicator()
        Spacer(Modifier.height(12.dp))
        Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun EmptyState(title: String, body: String, action: String?, onAction: (() -> Unit)?) {
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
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

// Allow searches such as "south platte cheesman" or "De Weese" across fields.
internal fun matchesGauge(query: String, name: String, id: String, state: String, county: String?): Boolean {
    if (query.isBlank()) return true
    val haystack = "$name $id $state ${county.orEmpty()}".lowercase()
    return query.lowercase().split(Regex("\\s+")).all { it in haystack }
}
