package com.fishingapp.android.ui

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.fishingapp.domain.UnitSystem

@Composable
fun SettingsScreen(
    unitSystem: UnitSystem,
    notificationPermission: Boolean,
    backendConfigured: Boolean,
    pushConfigured: Boolean,
    mapTilesConfigured: Boolean,
    versionName: String,
    message: String?,
    onUnitSystemChanged: (UnitSystem) -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onOpenPermissionSettings: () -> Unit,
    onDeleteBackendData: () -> Unit,
    onClearLocalData: () -> Unit,
    onClearMessage: () -> Unit,
) {
    var confirmClearLocal by remember { mutableStateOf(false) }
    var confirmDeleteBackend by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {

        SectionCard(title = "Display units") {
            UnitChoice(
                title = "US customary",
                detail = "cfs · feet · °F",
                selected = unitSystem == UnitSystem.US,
                onClick = { onUnitSystemChanged(UnitSystem.US) },
            )
            UnitChoice(
                title = "Metric",
                detail = "m³/s · meters · °C",
                selected = unitSystem == UnitSystem.METRIC,
                onClick = { onUnitSystemChanged(UnitSystem.METRIC) },
            )
            Text(
                "Alert thresholds are stored as physical values; changing display units does not change what they mean.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        SectionCard(title = "Permissions") {
            Text(
                "Location is requested only when you choose Nearby. FishingApp does not request background location or send your coordinates.",
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Notifications", fontWeight = FontWeight.Medium)
                    Text(
                        when {
                            !pushConfigured -> "Push client/backend are not configured; this permission cannot enable delivery yet."
                            notificationPermission -> "Permission granted; delivery is still best-effort."
                            else -> "Permission not granted; alerts cannot notify this device."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (pushConfigured && !notificationPermission) {
                    TextButton(onClick = onRequestNotificationPermission) { Text("Allow") }
                }
            }
            TextButton(onClick = onOpenPermissionSettings) { Text("Open app permission settings") }
        }

        SectionCard(title = "Data and privacy") {
            Text(
                if (backendConfigured) {
                    "Favorites and cached observations stay on this device. No human account, advertising trackers, analytics, or background location are configured. The backend uses an installation credential and stores synced alert data for delivery."
                } else {
                    "Favorites and cached observations stay on this device. No human account, backend sync, advertising trackers, analytics, or background location are configured."
                },
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                if (backendConfigured) {
                    "Alert rules sync only after backend acknowledgement. Station choices can reveal interests and are not anonymous."
                } else {
                    "Alert rules are local drafts and are not synced. Station choices can reveal interests and should not be described as anonymous."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                "Automatic cloud backup is disabled. Clearing local data or uninstalling may remove favorites, readings, and the installation credential; uninstalling does not delete backend data.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (pushConfigured) {
                Text(
                    "Firebase Cloud Messaging receives a device push token. FishingApp stores it encrypted on-device and syncs it for alert delivery when rules are configured. Push delivery is best-effort.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = { confirmDeleteBackend = true }, modifier = Modifier.fillMaxWidth()) {
                Text("Delete my device data")
            }
            Text(
                if (backendConfigured) {
                    "Remote deletion requires connectivity and backend acknowledgement before success is reported."
                } else {
                    "Remote deletion requires backend connectivity and acknowledgement. No backend URL is configured in this build."
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedButton(onClick = { confirmClearLocal = true }, modifier = Modifier.fillMaxWidth()) {
                Text("Clear local data")
            }
        }

        SectionCard(title = "Sources and credits") {
            Text("Water observations: U.S. Geological Survey Water Data API and Colorado Division of Water Resources CDSS REST API.")
            Text(
                if (mapTilesConfigured) "Map renderer: MapLibre Native. Verify the configured tile provider's attribution, terms, caching, and prices before release."
                else "Station overview uses USGS and DWR coordinates with approximate state outlines and town labels. For precise locations, open a station in your maps app.",
            )
            Text(
                if (pushConfigured) "FCM client and backend URL are configured. Server credentials and physical-device delivery still need validation."
                else "Push delivery is not connected in this build; granting notification permission alone does not enable push.",
            )
            Text("USGS and DWR measurements may be provisional, delayed, or revised. Source credit does not imply USGS endorsement.")
            Text("FishingApp is an independent project and is not affiliated with RiverApp or USGS.")
        }

        SectionCard(title = "About") {
            Text("FishingApp · $versionName")
            Text("Conditions are not fishing recommendations or safety guidance.", style = MaterialTheme.typography.bodySmall)
        }

        message?.let {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(it, modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.onPrimaryContainer)
                    TextButton(onClick = onClearMessage) { Text("Dismiss") }
                }
            }
        }
    }

    if (confirmClearLocal) {
        AlertDialog(
            onDismissRequest = { confirmClearLocal = false },
            title = { Text("Clear local data?") },
            text = {
                Text(
                    "This removes saved favorites, cached station readings, local alert copies, pending changes, and the encrypted installation credential from this device. It does not delete remote data. If you have synced alert rules, use Delete my device data first while connected; otherwise those rules may remain on the backend and this device will no longer have credentials to remove them.",
                )
            },
            confirmButton = {
                Button(onClick = {
                    confirmClearLocal = false
                    onClearLocalData()
                }) { Text("Clear local data") }
            },
            dismissButton = { TextButton(onClick = { confirmClearLocal = false }) { Text("Cancel") } },
        )
    }

    if (confirmDeleteBackend) {
        AlertDialog(
            onDismissRequest = { confirmDeleteBackend = false },
            title = { Text("Delete my device data?") },
            text = { Text("The app will report deletion only after the backend confirms it. No backend is configured in this build, so no remote deletion can be completed yet.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDeleteBackend = false
                    onDeleteBackendData()
                }) { Text("Continue") }
            },
            dismissButton = { TextButton(onClick = { confirmDeleteBackend = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun SectionCard(title: String, content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            content()
        }
    }
}

@Composable
private fun UnitChoice(title: String, detail: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Column {
            Text(title, fontWeight = FontWeight.Medium)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
