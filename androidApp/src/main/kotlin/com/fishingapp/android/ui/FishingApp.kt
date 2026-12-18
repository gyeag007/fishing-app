package com.fishingapp.android.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.outlined.Waves
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fishingapp.android.AppTab
import com.fishingapp.android.BuildConfig
import com.fishingapp.android.FishingViewModel
import com.fishingapp.android.data.StationCard

@Composable
@OptIn(ExperimentalMaterial3Api::class)
fun FishingApp(viewModel: FishingViewModel) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val selectedTab by viewModel.selectedTab.collectAsStateWithLifecycle()
    val explore by viewModel.explore.collectAsStateWithLifecycle()
    val favorites by viewModel.favorites.collectAsStateWithLifecycle()
    val alerts by viewModel.alerts.collectAsStateWithLifecycle()
    val alertSyncWarning by viewModel.alertSyncWarning.collectAsStateWithLifecycle()
    val detail by viewModel.detail.collectAsStateWithLifecycle()
    val editorRequest by viewModel.editorRequest.collectAsStateWithLifecycle()
    val unitSystem by viewModel.unitSystem.collectAsStateWithLifecycle()
    val now by viewModel.now.collectAsStateWithLifecycle()
    val notificationPermission by viewModel.notificationPermission.collectAsStateWithLifecycle()
    val settingsMessage by viewModel.settingsMessage.collectAsStateWithLifecycle()
    var locationNotice by remember { mutableStateOf<String?>(null) }
    val showingStationDetail = detail != null && selectedTab == AppTab.EXPLORE

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted -> viewModel.setNotificationPermission(granted) }
    val locationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { results ->
        if (results.values.any { it }) {
            requestNearbyLocation(context, viewModel) { message -> locationNotice = message }
        } else {
            locationNotice = "Location permission was not granted. Search and manual browsing still work."
        }
    }

    fun requestNotifications() {
        if (Build.VERSION.SDK_INT >= 33 && !hasNotificationPermission(context)) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            viewModel.setNotificationPermission(true)
        }
    }

    fun requestNearby() {
        if (hasLocationPermission(context)) {
            requestNearbyLocation(context, viewModel) { message -> locationNotice = message }
        } else {
            locationPermissionLauncher.launch(
                arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION),
            )
        }
    }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.setNotificationPermission(hasNotificationPermission(context))
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(Unit) {
        viewModel.setNotificationPermission(hasNotificationPermission(context))
    }

    val screens = rememberSaveableStateHolder()
    var fromFavorites by rememberSaveable { mutableStateOf(false) }
    fun closeDetail() {
        viewModel.closeStation()
        if (fromFavorites && detail?.alertNotification == null) viewModel.selectTab(AppTab.FAVORITES)
        fromFavorites = false
    }
    BackHandler(enabled = showingStationDetail) { closeDetail() }
    val mapSelected = selectedTab == AppTab.EXPLORE && explore.mapMode
    FishingTheme {
        Scaffold(
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = RiverBlue,
                        titleContentColor = Color.White,
                        navigationIconContentColor = Color.White,
                        actionIconContentColor = Color.White,
                    ),
                    title = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (!showingStationDetail) {
                                Icon(Icons.Outlined.Waves, contentDescription = null)
                                Spacer(Modifier.width(10.dp))
                            }
                            Text(
                                when {
                                    showingStationDetail -> "Station details"
                                    mapSelected -> "Station map"
                                    selectedTab == AppTab.EXPLORE -> "River Gauges"
                                    else -> selectedTab.title
                                },
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    },
                    navigationIcon = {
                        if (showingStationDetail) {
                            IconButton(onClick = ::closeDetail) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back to stations")
                            }
                        }
                    },
                    actions = {
                        if (!showingStationDetail && selectedTab == AppTab.EXPLORE) {
                            IconButton(
                                enabled = !explore.isLoading,
                                onClick = {
                                    locationNotice = null
                                    if (explore.nearbyMode) viewModel.clearNearby()
                                    else viewModel.refreshLiveStations()
                                },
                            ) { Icon(Icons.Outlined.Refresh, "Refresh stations") }
                        }
                    },
                )
            },
            bottomBar = {
                if (!showingStationDetail) {
                    NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                        // Both discovery tabs share one search, state and set of observations.
                        listOf(
                            Triple(AppTab.EXPLORE, "Explore", Icons.Outlined.Explore),
                            Triple(AppTab.EXPLORE, "Map", Icons.Outlined.Map),
                            Triple(AppTab.FAVORITES, "Favorites", Icons.Outlined.StarOutline),
                            Triple(AppTab.ALERTS, "Alerts", Icons.Outlined.NotificationsActive),
                            Triple(AppTab.SETTINGS, "Settings", Icons.Outlined.Settings),
                        ).forEach { (tab, title, icon) ->
                            val map = title == "Map"
                            NavigationBarItem(
                                selected = tab == selectedTab && mapSelected == map,
                                onClick = {
                                    if (detail != null) viewModel.closeStation()
                                    fromFavorites = false
                                    if (tab == AppTab.EXPLORE) viewModel.setMapMode(map)
                                    viewModel.selectTab(tab)
                                },
                                icon = { Icon(icon, null) },
                                label = { Text(title, maxLines = 1, style = MaterialTheme.typography.labelSmall) },
                            )
                        }
                    }
                }
            },
        ) { innerPadding ->
            if (showingStationDetail) {
                StationDetailScreen(
                    detail = detail!!,
                    viewModel = viewModel,
                    now = now,
                    unitSystem = unitSystem,
                    modifier = Modifier.padding(innerPadding),
                )
            } else {
                Box(Modifier.padding(innerPadding)) {
                    screens.SaveableStateProvider(selectedTab.name) {
                        when (selectedTab) {
                            AppTab.EXPLORE -> ExploreScreen(
                                viewModel = viewModel,
                                state = explore,
                                now = now,
                                unitSystem = unitSystem,
                                locationNotice = locationNotice,
                                onNearbyClick = {
                                    locationNotice = null
                                    if (explore.nearbyMode) viewModel.clearNearby() else requestNearby()
                                },
                                onDismissLocation = { locationNotice = null },
                                onStationClick = { card -> viewModel.openStation(card.snapshot.station) },
                            )

                            AppTab.FAVORITES -> FavoritesScreen(
                                favorites = favorites,
                                viewModel = viewModel,
                                now = now,
                                unitSystem = unitSystem,
                                onStationClick = { card ->
                                    fromFavorites = true
                                    viewModel.openStation(card.snapshot.station)
                                },
                                onExplore = {
                                    viewModel.setMapMode(false)
                                    viewModel.selectTab(AppTab.EXPLORE)
                                },
                            )

                            AppTab.ALERTS -> AlertsScreen(
                                rules = alerts,
                                syncWarning = alertSyncWarning,
                                stationOptions = stationOptions(explore.stations, favorites, detail?.station),
                                editorRequest = editorRequest,
                                unitSystem = unitSystem,
                                notificationPermission = notificationPermission,
                                pushConfigured = viewModel.pushConfigured,
                                backendConfigured = BuildConfig.BACKEND_URL.isNotBlank(),
                                viewModel = viewModel,
                                onRequestNotificationPermission = ::requestNotifications,
                            )

                            AppTab.SETTINGS -> SettingsScreen(
                                unitSystem = unitSystem,
                                notificationPermission = notificationPermission,
                                backendConfigured = BuildConfig.BACKEND_URL.isNotBlank(),
                                pushConfigured = viewModel.pushConfigured,
                                mapTilesConfigured = BuildConfig.MAP_STYLE_URL.isNotBlank(),
                                versionName = appVersion(context),
                                message = settingsMessage,
                                onUnitSystemChanged = viewModel::setUnitSystem,
                                onRequestNotificationPermission = ::requestNotifications,
                                onOpenPermissionSettings = {
                                    context.startActivity(
                                        Intent(
                                            android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                            Uri.fromParts("package", context.packageName, null),
                                        ),
                                    )
                                },
                                onDeleteBackendData = viewModel::deleteBackendData,
                                onClearLocalData = viewModel::clearLocalData,
                                onClearMessage = viewModel::clearSettingsMessage,
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun stationOptions(
    live: List<StationCard>,
    favorites: List<StationCard>,
    currentDetail: StationCard?,
): List<StationCard> = (live + favorites + listOfNotNull(currentDetail))
    .distinctBy { it.snapshot.station.id }

private fun hasNotificationPermission(context: Context): Boolean =
    Build.VERSION.SDK_INT < 33 || context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

private fun hasLocationPermission(context: Context): Boolean =
    context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
        context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

private fun requestNearbyLocation(
    context: Context,
    viewModel: FishingViewModel,
    onNotice: (String) -> Unit,
) {
    val manager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    val provider = listOf(LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER)
        .firstOrNull { name -> runCatching { manager.isProviderEnabled(name) }.getOrDefault(false) }
    if (provider == null) {
        onNotice("No location provider is available. Search and manual browsing still work.")
        return
    }

    if (Build.VERSION.SDK_INT >= 30) {
        try {
            manager.getCurrentLocation(provider, null, context.mainExecutor) { location ->
                applyNearbyLocation(location, viewModel, onNotice)
            }
        } catch (_: SecurityException) {
            onNotice("Location permission is unavailable. Search and manual browsing still work.")
        }
    } else {
        val location = try {
            manager.getLastKnownLocation(provider)
        } catch (_: SecurityException) {
            null
        }
        applyNearbyLocation(location, viewModel, onNotice)
    }
}

private fun applyNearbyLocation(
    location: Location?,
    viewModel: FishingViewModel,
    onNotice: (String) -> Unit,
) {
    if (location == null) {
        onNotice("Your location is not available right now. Search and manual browsing still work.")
    } else {
        viewModel.showNearby(location.latitude, location.longitude)
        onNotice("Sorted by distance on this device.")
    }
}

@Suppress("DEPRECATION")
private fun appVersion(context: Context): String = runCatching {
    context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "0.1.0"
}.getOrDefault("0.1.0")
