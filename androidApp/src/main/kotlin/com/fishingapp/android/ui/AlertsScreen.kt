package com.fishingapp.android.ui

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.fishingapp.android.AlertEditorRequest
import com.fishingapp.android.FishingViewModel
import com.fishingapp.android.data.LocalAlertRuleEntity
import com.fishingapp.android.data.StationCard
import com.fishingapp.domain.AlertDirection
import com.fishingapp.domain.Measurement
import com.fishingapp.domain.Observation
import com.fishingapp.domain.ObservationCadence
import com.fishingapp.domain.UnitSystem
import java.math.BigDecimal
import kotlinx.coroutines.launch

@Composable
fun AlertsScreen(
    rules: List<LocalAlertRuleEntity>,
    syncWarning: String?,
    stationOptions: List<StationCard>,
    editorRequest: AlertEditorRequest?,
    unitSystem: UnitSystem,
    notificationPermission: Boolean,
    pushConfigured: Boolean,
    backendConfigured: Boolean,
    viewModel: FishingViewModel,
    onRequestNotificationPermission: () -> Unit,
) {
    var deleteCandidate by remember { mutableStateOf<LocalAlertRuleEntity?>(null) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("River alerts", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text("${rules.size} rules · Threshold crossings", style = MaterialTheme.typography.bodySmall)
                }
                Button(onClick = { viewModel.beginAlert() }) {
                    Icon(Icons.Outlined.Add, contentDescription = null)
                    Text(" New")
                }
            }
        }
        item {
            DataNotice(
                when {
                    !backendConfigured -> "Saved on this device only. Alerts stay inactive until a server syncs them."
                    !pushConfigured -> "Rules can sync, but this build cannot receive push notifications."
                    !notificationPermission -> "Allow notifications to receive alerts on this device."
                    else -> "Only synced rules can send alerts. Delivery may be delayed. Stale readings are excluded."
                },
            )
            if (pushConfigured && !notificationPermission) {
                TextButton(onClick = onRequestNotificationPermission) { Text("Allow notifications") }
            }
        }
        syncWarning?.let { warning -> item { DataNotice(warning) } }
        if (rules.isEmpty()) {
            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("No alerts yet", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text("Choose a station, then set a threshold for flow, level or water temperature.")
                        OutlinedButton(onClick = { viewModel.closeStation(); viewModel.selectTab(com.fishingapp.android.AppTab.EXPLORE) }) {
                            Text("Browse stations")
                        }
                    }
                }
            }
        }
        items(rules, key = LocalAlertRuleEntity::id) { rule ->
            val station = stationOptions.firstOrNull { it.snapshot.station.id == rule.stationId }
            AlertRuleCard(
                rule = rule,
                stationName = station?.snapshot?.station?.name ?: rule.stationId,
                unitSystem = unitSystem,
                notificationPermission = notificationPermission,
                pushConfigured = pushConfigured,
                onToggle = { viewModel.toggleAlert(rule) },
                onEdit = {
                    viewModel.beginAlert(
                        stationId = rule.stationId,
                        measurement = Measurement.entries.firstOrNull { it.parameterCode == rule.parameterCode },
                        ruleId = rule.id,
                        seriesId = rule.seriesId,
                    )
                },
                onDelete = { deleteCandidate = rule },
            )
        }
    }

    editorRequest?.let { request ->
        AlertEditorDialog(
            request = request,
            rules = rules,
            stationOptions = stationOptions,
            unitSystem = unitSystem,
            onDismiss = viewModel::closeAlertEditor,
            onSave = { editRequest, stationId, measurement, direction, threshold, preserveCanonical ->
                if (pushConfigured) onRequestNotificationPermission()
                viewModel.saveAlert(editRequest, stationId, measurement, direction, threshold, preserveCanonical)
            },
        )
    }

    deleteCandidate?.let { rule ->
        AlertDialog(
            onDismissRequest = { deleteCandidate = null },
            title = { Text("Delete alert rule?") },
            text = { Text("Deleting this rule is separate from removing its station favorite.") },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.deleteAlert(rule)
                    deleteCandidate = null
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { deleteCandidate = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun AlertRuleCard(
    rule: LocalAlertRuleEntity,
    stationName: String,
    unitSystem: UnitSystem,
    notificationPermission: Boolean,
    pushConfigured: Boolean,
    onToggle: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val measurement = Measurement.entries.firstOrNull { it.parameterCode == rule.parameterCode }
    val direction = runCatching { AlertDirection.valueOf(rule.direction) }.getOrDefault(AlertDirection.ABOVE)
    val displayThreshold = measurement?.let { item ->
        runCatching { item.toDisplay(BigDecimal(rule.thresholdCanonical), unitSystem) }.getOrNull()
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stationName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        "${measurement?.let(::measurementTitle) ?: "Measurement"} · ${direction.name.lowercase()} ${displayThreshold?.let { "${it.value.stripTrailingZeros().toPlainString()} ${it.unit}" } ?: "threshold unavailable"}",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                TextButton(onClick = onToggle) {
                    Icon(if (rule.enabled) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, contentDescription = null)
                    Text(if (rule.enabled) "Pause" else "Resume")
                }
            }
            Text(
                if (rule.syncStatus == "SYNCED") "Synced · ${if (rule.enabled) "enabled on backend" else "paused"} · delivery not guaranteed"
                else "Not synced · not active${if (rule.enabled) "" else " · paused"}",
                style = MaterialTheme.typography.labelMedium,
                color = if (rule.syncStatus == "SYNCED") MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary,
            )
            Text(
                when {
                    !pushConfigured -> "Push token registration is unavailable; no notification will be delivered."
                    !notificationPermission -> "Notifications cannot be delivered until permission is granted."
                    else -> "Push delivery is best-effort and may be delayed or unavailable."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                IconButton(onClick = onEdit) {
                    Icon(Icons.Outlined.Edit, contentDescription = "Edit alert for $stationName")
                }
                IconButton(onClick = onDelete) {
                    Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete alert for $stationName")
                }
            }
        }
    }
}

@Composable
private fun AlertEditorDialog(
    request: AlertEditorRequest,
    rules: List<LocalAlertRuleEntity>,
    stationOptions: List<StationCard>,
    unitSystem: UnitSystem,
    onDismiss: () -> Unit,
    onSave: suspend (AlertEditorRequest, String, Measurement, AlertDirection, BigDecimal, Boolean) -> String?,
) {
    val editingRule = request.ruleId?.let { id -> rules.firstOrNull { it.id == id } }
    var stationId by remember(request) { mutableStateOf(request.stationId ?: editingRule?.stationId ?: stationOptions.firstOrNull()?.snapshot?.station?.id.orEmpty()) }
    val station = stationOptions.firstOrNull { it.snapshot.station.id == stationId }
    val supportedMeasurements = station?.snapshot?.observations
        ?.filter { it.value != null && it.cadence == ObservationCadence.CONTINUOUS }
        ?.map(Observation::measurement)
        ?.distinct()
        .orEmpty()
    var measurement by remember(request, stationId) {
        mutableStateOf(
            request.measurement?.takeIf { it in supportedMeasurements }
                ?: supportedMeasurements.firstOrNull { it.parameterCode == editingRule?.parameterCode }
                ?: supportedMeasurements.firstOrNull()
                ?: Measurement.DISCHARGE,
        )
    }
    val supportedSeries = station?.snapshot?.observations
        ?.filter { it.measurement == measurement && it.value != null && it.cadence == ObservationCadence.CONTINUOUS }
        ?.distinctBy(Observation::seriesId)
        ?.sortedByDescending(Observation::observedAt)
        .orEmpty()
    var seriesId by remember(request, stationId, measurement) {
        val preferred = request.seriesId ?: editingRule?.seriesId
        mutableStateOf(supportedSeries.firstOrNull { it.seriesId == preferred }?.seriesId
            ?: supportedSeries.firstOrNull()?.seriesId.orEmpty())
    }
    var direction by remember(request) {
        mutableStateOf(runCatching { AlertDirection.valueOf(editingRule?.direction.orEmpty()) }.getOrDefault(AlertDirection.ABOVE))
    }
    var threshold by remember(request, unitSystem) {
        val canonical = editingRule?.thresholdCanonical?.let { runCatching { BigDecimal(it) }.getOrNull() }
        mutableStateOf(
            canonical?.let { measurement.toDisplay(it, unitSystem).value.stripTrailingZeros().toPlainString() }.orEmpty(),
        )
    }
    var stationMenu by remember { mutableStateOf(false) }
    var measurementMenu by remember { mutableStateOf(false) }
    var seriesMenu by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    var thresholdEdited by remember(request) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (editingRule == null) "New threshold alert" else "Edit threshold alert") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (stationOptions.isEmpty()) {
                    Text("Load or save a station with a current supported measurement before creating an alert.")
                } else {
                    Text("Station", style = MaterialTheme.typography.labelLarge)
                    Column {
                        OutlinedButton(onClick = { stationMenu = true }, modifier = Modifier.fillMaxWidth()) {
                            Text(station?.snapshot?.station?.name ?: "Choose station")
                        }
                        DropdownMenu(expanded = stationMenu, onDismissRequest = { stationMenu = false }) {
                            stationOptions.filterNot { it.snapshot.station.id.startsWith("DWR-") }.forEach { option ->
                                DropdownMenuItem(
                                    text = { Text(option.snapshot.station.name) },
                                    onClick = {
                                        if (stationId != option.snapshot.station.id) {
                                            threshold = ""
                                            thresholdEdited = true
                                            stationId = option.snapshot.station.id
                                        }
                                        stationMenu = false
                                        error = null
                                    },
                                )
                            }
                        }
                    }

                    Text("Measurement", style = MaterialTheme.typography.labelLarge)
                    Column {
                        OutlinedButton(
                            onClick = { measurementMenu = true },
                            enabled = supportedMeasurements.isNotEmpty(),
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(measurementTitle(measurement)) }
                        DropdownMenu(expanded = measurementMenu, onDismissRequest = { measurementMenu = false }) {
                            supportedMeasurements.forEach { item ->
                                DropdownMenuItem(
                                    text = { Text(measurementTitle(item)) },
                                    onClick = {
                                        measurement = item
                                        threshold = ""
                                        thresholdEdited = true
                                        measurementMenu = false
                                    },
                                )
                            }
                        }
                    }

                    if (supportedSeries.size > 1) {
                        Text("Time series", style = MaterialTheme.typography.labelLarge)
                        Column {
                            OutlinedButton(onClick = { seriesMenu = true }, modifier = Modifier.fillMaxWidth()) {
                                Text("USGS series ${seriesId.take(8)}")
                            }
                            DropdownMenu(expanded = seriesMenu, onDismissRequest = { seriesMenu = false }) {
                                supportedSeries.forEach { observation ->
                                    DropdownMenuItem(
                                        text = { Text("${observation.seriesId.take(8)} · ${observation.sourceUnit}") },
                                        onClick = { seriesId = observation.seriesId; seriesMenu = false },
                                    )
                                }
                            }
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AlertDirection.entries.forEach { item ->
                            FilterChip(
                                selected = direction == item,
                                onClick = { direction = item },
                                label = { Text(if (item == AlertDirection.ABOVE) "Above" else "Below") },
                            )
                        }
                    }

                    supportedSeries.firstOrNull { it.seriesId == seriesId }?.let { observation ->
                        observation.reading(unitSystem)?.let { reading ->
                            Text(
                                "Last reading  ${reading.value.compact()} ${reading.unit} · ${formatObservationTime(observation)}",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                    val thresholdUnit = measurement.toDisplay(BigDecimal.ZERO, unitSystem).unit
                    OutlinedTextField(
                        value = threshold,
                        onValueChange = { threshold = it; error = null; thresholdEdited = true },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Threshold ($thresholdUnit)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    )
                    Text(
                        "A first fresh reading establishes the baseline. Equality is not beyond the threshold. No immediate notification is sent if the station is already beyond it.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (error != null) Text(error!!, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !saving && stationOptions.isNotEmpty() && supportedMeasurements.isNotEmpty(),
                onClick = {
                    val selectedThreshold = threshold.toBigDecimalOrNull()
                    if (selectedThreshold == null) {
                        error = "Enter a valid numeric threshold."
                    } else {
                        saving = true
                        scope.launch {
                            error = onSave(
                                request.copy(seriesId = seriesId),
                                stationId,
                                measurement,
                                direction,
                                selectedThreshold,
                                !thresholdEdited,
                            )
                            saving = false
                        }
                    }
                },
            ) { Text(if (saving) "Saving…" else "Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
