package com.fishingapp.android

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.core.content.edit
import com.fishingapp.android.data.BackendAlertSync
import com.fishingapp.android.data.BackendDeletionResult
import com.fishingapp.android.data.FishingRepository
import com.fishingapp.android.data.LocalAlertRuleEntity
import com.fishingapp.android.data.StationCard
import com.fishingapp.domain.AlertDirection
import com.fishingapp.domain.HistoryLoadResult
import com.fishingapp.domain.HistoryOrigin
import com.fishingapp.domain.HistoryQuery
import com.fishingapp.domain.HistoryRange
import com.fishingapp.domain.LaunchState
import com.fishingapp.domain.Measurement
import com.fishingapp.domain.Observation
import com.fishingapp.domain.ObservationCadence
import com.fishingapp.domain.ObservationHistoryRepository
import com.fishingapp.domain.Station
import com.fishingapp.domain.UnitSystem
import java.math.BigDecimal
import java.time.Instant
import java.util.UUID
import java.util.concurrent.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class AppTab(val title: String) {
    EXPLORE("Explore"),
    FAVORITES("Favorites"),
    ALERTS("Alerts"),
    SETTINGS("Settings"),
}

data class ExploreUiState(
    val state: LaunchState = LaunchState.COLORADO,
    val query: String = "",
    val stations: List<StationCard> = emptyList(),
    val isLoading: Boolean = false,
    val isOfflineCache: Boolean = false,
    val mapMode: Boolean = false,
    val nearbyMode: Boolean = false,
    val error: String? = null,
    val warning: String? = null,
)

data class StationDetailUiState(
    val station: StationCard,
    val selectedMeasurement: Measurement,
    val selectedSeriesId: String? = null,
    val selectedRange: HistoryRange = HistoryRange.HOURS_24,
    val history: List<Observation> = emptyList(),
    val historyComplete: Boolean = true,
    val historyLoading: Boolean = false,
    val historyEmpty: Boolean = false,
    val historyUnavailable: String? = null,
    val historyError: String? = null,
    val historyWarning: String? = null,
    val historyOrigin: HistoryOrigin? = null,
    val statisticId: String? = null,
    val nextPageToken: String? = null,
    val alertNotification: AlertNotificationContext? = null,
)

data class AlertNotificationContext(
    val eventId: String,
    val stationName: String,
    val measurement: Measurement?,
    val direction: String,
    val value: String,
    val threshold: String,
    val unit: String,
    val observedAt: Instant?,
)

data class AlertEditorRequest(
    val stationId: String? = null,
    val measurement: Measurement? = null,
    val ruleId: String? = null,
    val seriesId: String? = null,
)

class FishingViewModel(
    private val repository: FishingRepository,
    private val historyRepository: ObservationHistoryRepository,
    private val preferences: android.content.SharedPreferences,
    private val backendAlertSync: BackendAlertSync,
    val pushConfigured: Boolean,
) : ViewModel() {
    private val _selectedTab = MutableStateFlow(AppTab.EXPLORE)
    val selectedTab: StateFlow<AppTab> = _selectedTab.asStateFlow()

    private val _explore = MutableStateFlow(ExploreUiState())
    val explore: StateFlow<ExploreUiState> = _explore.asStateFlow()

    private val _favorites = MutableStateFlow<List<StationCard>>(emptyList())
    val favorites: StateFlow<List<StationCard>> = _favorites.asStateFlow()

    private val _alerts = MutableStateFlow<List<LocalAlertRuleEntity>>(emptyList())
    val alerts: StateFlow<List<LocalAlertRuleEntity>> = _alerts.asStateFlow()

    private val _detail = MutableStateFlow<StationDetailUiState?>(null)
    val detail: StateFlow<StationDetailUiState?> = _detail.asStateFlow()

    private val _editorRequest = MutableStateFlow<AlertEditorRequest?>(null)
    val editorRequest: StateFlow<AlertEditorRequest?> = _editorRequest.asStateFlow()

    private val _unitSystem = MutableStateFlow(readUnitSystem())
    val unitSystem: StateFlow<UnitSystem> = _unitSystem.asStateFlow()

    private val _now = MutableStateFlow(Instant.now())
    val now: StateFlow<Instant> = _now.asStateFlow()

    private val _notificationPermission = MutableStateFlow(false)
    val notificationPermission: StateFlow<Boolean> = _notificationPermission.asStateFlow()

    private val _settingsMessage = MutableStateFlow<String?>(null)
    val settingsMessage: StateFlow<String?> = _settingsMessage.asStateFlow()

    private val _alertSyncWarning = MutableStateFlow<String?>(null)
    val alertSyncWarning: StateFlow<String?> = _alertSyncWarning.asStateFlow()

    private var historyJob: Job? = null
    private var refreshJob: Job? = null

    init {
        refreshLiveStations()
        reloadFavorites()
        reloadAlerts()
        viewModelScope.launch {
            while (isActive) {
                delay(30_000)
                _now.value = Instant.now()
            }
        }
    }

    fun selectTab(tab: AppTab) {
        _selectedTab.value = tab
        when (tab) {
            AppTab.FAVORITES -> reloadFavorites()
            AppTab.ALERTS -> reloadAlerts()
            else -> Unit
        }
    }

    fun selectState(state: LaunchState) {
        if (_explore.value.state.code == state.code) return
        _explore.update { it.copy(state = state, query = "", nearbyMode = false) }
        refreshLiveStations()
    }

    fun updateSearch(query: String) {
        _explore.update { it.copy(query = query) }
    }

    fun setMapMode(enabled: Boolean) {
        _explore.update { it.copy(mapMode = enabled) }
    }

    fun refreshLiveStations() {
        val selectedState = _explore.value.state
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            _explore.update { it.copy(isLoading = true, error = null, warning = null, isOfflineCache = false) }
            try {
                val result = repository.refreshLiveStations(selectedState)
                if (_explore.value.state.code != selectedState.code) return@launch
                _explore.update {
                    it.copy(
                        isLoading = false,
                        stations = result.stations,
                        isOfflineCache = false,
                        error = null,
                        warning = buildList {
                            if (result.failedProviders.isNotEmpty()) {
                                add("Could not refresh ${result.failedProviders.joinToString()}. Cached readings may be shown.")
                            }
                            if (result.failedMeasurements.isNotEmpty()) {
                                add("Some USGS measurements did not respond (${result.failedMeasurements.joinToString { it.name.lowercase() }}).")
                            }
                        }.joinToString(" ").ifBlank { null },
                    )
                }
                reloadFavorites()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (_explore.value.state.code != selectedState.code) return@launch
                val cached = try {
                    repository.cachedStations(selectedState)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    emptyList()
                }
                _explore.update {
                    it.copy(
                        isLoading = false,
                        stations = cached,
                        isOfflineCache = cached.isNotEmpty(),
                        error = if (cached.isEmpty()) {
                            "Could not load river stations. Check your connection and try again."
                        } else {
                            null
                        },
                        warning = if (cached.isNotEmpty()) {
                            "Offline: showing previously loaded stations and readings. Check each observation time for age."
                        } else {
                            null
                        },
                    )
                }
            }
        }
    }

    fun openStation(station: Station) {
        historyJob?.cancel()
        viewModelScope.launch {
            val saved = repository.station(station.id)
            val card = saved ?: StationCard(
                snapshot = com.fishingapp.domain.StationSnapshot(station, emptyList()),
                isFavorite = false,
            )
            val availableMeasurements = card.snapshot.observations
                .filter { it.value != null && it.cadence == ObservationCadence.CONTINUOUS }
                .map(Observation::measurement)
                .distinct()
            val firstMeasurement = availableMeasurements.firstOrNull() ?: Measurement.DISCHARGE
            val firstSeriesId = card.snapshot.observations
                .filter { it.measurement == firstMeasurement && it.value != null && it.cadence == ObservationCadence.CONTINUOUS }
                .maxByOrNull(Observation::observedAt)
                ?.seriesId
            _detail.value = StationDetailUiState(
                station = card,
                selectedMeasurement = firstMeasurement,
                selectedSeriesId = firstSeriesId,
            )
            _selectedTab.value = AppTab.EXPLORE
            if (availableMeasurements.isNotEmpty()) loadHistory()
        }
    }

    fun openAlertNotification(
        eventId: String,
        stationId: String,
        stationName: String,
        stateCode: String,
        measurementName: String,
        direction: String,
        value: String,
        threshold: String,
        unit: String,
        observedAt: String,
    ) {
        val measurement = Measurement.entries.firstOrNull { it.name == measurementName }
        val eventTime = observedAt.takeIf(String::isNotBlank)?.let { text ->
            runCatching { Instant.parse(text) }.getOrNull()
        }
        val context = AlertNotificationContext(
            eventId = eventId,
            stationName = stationName,
            measurement = measurement,
            direction = direction,
            value = value,
            threshold = threshold,
            unit = unit,
            observedAt = eventTime,
        )
        _selectedTab.value = AppTab.EXPLORE
        historyJob?.cancel()
        viewModelScope.launch {
            var stationCard = repository.station(stationId)
            val launchState = LaunchState.fromCode(stateCode)
            if (stationCard == null && launchState != null) {
                _explore.update {
                    it.copy(
                        state = launchState,
                        query = stationId,
                        isLoading = true,
                        warning = "Opened alert ${eventTime?.let(::formatEventTime) ?: "from an earlier time"}; loading station details.",
                    )
                }
                try {
                    val refreshed = repository.refreshLiveStations(launchState)
                    _explore.update {
                        it.copy(
                            stations = refreshed.stations,
                            isLoading = false,
                            isOfflineCache = false,
                            error = null,
                        )
                    }
                    reloadFavorites()
                    stationCard = repository.station(stationId)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    _explore.update { it.copy(isLoading = false) }
                }
            }

            if (stationCard != null) {
                val availableMeasurements = stationCard!!.snapshot.observations
                    .filter { it.value != null && it.cadence == ObservationCadence.CONTINUOUS }
                    .map(Observation::measurement)
                    .distinct()
                val selectedMeasurement = measurement?.takeIf { it in availableMeasurements }
                    ?: availableMeasurements.firstOrNull()
                    ?: measurement
                    ?: Measurement.DISCHARGE
                val selectedSeriesId = stationCard!!.snapshot.observations
                    .filter {
                        it.measurement == selectedMeasurement &&
                            it.value != null &&
                            it.cadence == ObservationCadence.CONTINUOUS
                    }
                    .maxByOrNull(Observation::observedAt)
                    ?.seriesId
                _detail.value = StationDetailUiState(
                    station = stationCard!!,
                    selectedMeasurement = selectedMeasurement,
                    selectedSeriesId = selectedSeriesId,
                    alertNotification = context,
                )
                if (availableMeasurements.isNotEmpty()) loadHistory()
            } else {
                _detail.value = null
                _explore.update {
                    it.copy(
                        isLoading = false,
                        query = stationId,
                        warning = "Alert event for $stationName: $value $unit, $direction $threshold $unit, observed ${eventTime?.let(::formatEventTime) ?: "at an earlier time"}. Station details are not cached; search again when connected.",
                    )
                }
            }
        }
    }

    private fun formatEventTime(instant: Instant): String = instant.toString()

    fun closeStation() {
        historyJob?.cancel()
        _detail.value = null
    }

    fun selectMeasurement(measurement: Measurement) {
        val detail = _detail.value ?: return
        val seriesId = detail.station.snapshot.observations
            .filter { it.measurement == measurement && it.value != null && it.cadence == ObservationCadence.CONTINUOUS }
            .maxByOrNull(Observation::observedAt)
            ?.seriesId
        _detail.value = detail.copy(
            selectedMeasurement = measurement,
            selectedSeriesId = seriesId,
            history = emptyList(),
            historyEmpty = false,
            historyError = null,
            historyUnavailable = null,
            nextPageToken = null,
        )
        loadHistory()
    }

    fun selectSeries(seriesId: String) {
        val detail = _detail.value ?: return
        if (detail.selectedSeriesId == seriesId) return
        _detail.value = detail.copy(
            selectedSeriesId = seriesId,
            history = emptyList(),
            historyEmpty = false,
            historyError = null,
            historyUnavailable = null,
            nextPageToken = null,
        )
        loadHistory()
    }

    fun selectHistoryRange(range: HistoryRange) {
        _detail.update { detail ->
            detail?.copy(
                selectedRange = range,
                history = emptyList(),
                historyEmpty = false,
                historyError = null,
                historyUnavailable = null,
                historyWarning = null,
                nextPageToken = null,
            )
        }
        loadHistory()
    }

    fun loadHistory() {
        val detail = _detail.value ?: return
        val observation = detail.station.snapshot.observations
            .firstOrNull { it.measurement == detail.selectedMeasurement && it.seriesId == detail.selectedSeriesId }
        if (observation == null) {
            _detail.update {
                it?.copy(
                    historyLoading = false,
                    historyUnavailable = "No supported current series is available for this measurement.",
                )
            }
            return
        }
        val query = HistoryQuery(
            seriesId = observation.seriesId,
            measurement = detail.selectedMeasurement,
            range = detail.selectedRange,
            stationId = detail.station.snapshot.station.id,
            requestedAt = Instant.now(),
        )
        historyJob?.cancel()
        historyJob = viewModelScope.launch {
            _detail.update { it?.copy(historyLoading = true, historyError = null, historyUnavailable = null) }
            applyHistoryResult(query, pageToken = null, accumulated = emptyList())
        }
    }

    fun loadMoreHistory() {
        val detail = _detail.value ?: return
        val token = detail.nextPageToken ?: return
        val observation = detail.station.snapshot.observations
            .firstOrNull { it.measurement == detail.selectedMeasurement && it.seriesId == detail.selectedSeriesId }
            ?: return
        val query = HistoryQuery(
            seriesId = observation.seriesId,
            measurement = detail.selectedMeasurement,
            range = detail.selectedRange,
            stationId = detail.station.snapshot.station.id,
            requestedAt = Instant.now(),
        )
        historyJob?.cancel()
        historyJob = viewModelScope.launch {
            _detail.update { it?.copy(historyLoading = true, historyError = null) }
            applyHistoryResult(query, token, detail.history)
        }
    }

    private suspend fun applyHistoryResult(
        query: HistoryQuery,
        pageToken: String?,
        accumulated: List<Observation>,
    ) {
        when (val result = historyRepository.loadPage(query, pageToken)) {
            is HistoryLoadResult.Available -> {
                val combined = (accumulated + result.page.observations)
                    .distinctBy(Observation::id)
                    .sortedBy(Observation::observedAt)
                _detail.update {
                    it?.copy(
                        history = combined,
                        historyComplete = result.page.isComplete,
                        historyLoading = false,
                        historyEmpty = combined.isEmpty(),
                        historyUnavailable = null,
                        historyError = null,
                        historyWarning = result.warning,
                        historyOrigin = result.origin,
                        statisticId = result.page.statisticId,
                        nextPageToken = result.page.nextPageToken,
                    )
                }
            }

            is HistoryLoadResult.NoObservations -> _detail.update {
                it?.copy(
                    history = emptyList(),
                    historyComplete = true,
                    historyLoading = false,
                    historyEmpty = true,
                    historyUnavailable = null,
                    historyError = null,
                    nextPageToken = null,
                )
            }

            is HistoryLoadResult.Unavailable -> _detail.update {
                it?.copy(historyLoading = false, historyUnavailable = result.reason, nextPageToken = null)
            }

            is HistoryLoadResult.Failed -> _detail.update {
                it?.copy(historyLoading = false, historyError = result.reason, nextPageToken = null)
            }
        }
    }

    fun toggleFavorite(card: StationCard) {
        viewModelScope.launch {
            val station = card.snapshot.station
            repository.toggleFavorite(station, card.isFavorite)
            reloadFavorites()
            _explore.update { state ->
                state.copy(stations = state.stations.map { row ->
                    if (row.snapshot.station.id == station.id) row.copy(isFavorite = !card.isFavorite) else row
                })
            }
            _detail.update { detail ->
                detail?.takeIf { it.station.snapshot.station.id == station.id }
                    ?.let { it.copy(station = it.station.copy(isFavorite = !card.isFavorite)) }
            }
        }
    }

    fun reloadFavorites() {
        viewModelScope.launch {
            _favorites.value = try {
                repository.favoriteStations()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                emptyList()
            }
        }
    }

    fun beginAlert(
        stationId: String? = null,
        measurement: Measurement? = null,
        ruleId: String? = null,
        seriesId: String? = null,
    ) {
        _editorRequest.value = AlertEditorRequest(stationId, measurement, ruleId, seriesId)
        _selectedTab.value = AppTab.ALERTS
        reloadAlerts()
    }

    fun closeAlertEditor() {
        _editorRequest.value = null
    }

    suspend fun saveAlert(
        request: AlertEditorRequest,
        stationId: String,
        measurement: Measurement,
        direction: AlertDirection,
        displayedThreshold: BigDecimal,
        preserveCanonicalThreshold: Boolean,
    ): String? {
        if (stationId.startsWith("DWR-")) return "DWR alert delivery is not configured."
        val card = findStationCard(stationId) ?: return "Load this station before creating an alert."
        val candidates = card.snapshot.observations.filter {
            it.measurement == measurement && it.cadence == ObservationCadence.CONTINUOUS && it.value != null
        }
        val measurementObservation = request.seriesId?.let { seriesId -> candidates.firstOrNull { it.seriesId == seriesId } }
            ?: candidates.maxByOrNull(Observation::observedAt)
            ?: return "Alerts are only available for a supported measurement series."
        val existing = request.ruleId?.let { id -> _alerts.value.firstOrNull { it.id == id } }
        val threshold = if (
            preserveCanonicalThreshold &&
            existing?.parameterCode == measurement.parameterCode
        ) {
            runCatching { BigDecimal(existing.thresholdCanonical) }.getOrElse {
                return "The saved threshold is invalid and cannot be edited safely."
            }
        } else {
            try {
                measurement.fromDisplay(displayedThreshold, _unitSystem.value)
            } catch (_: IllegalArgumentException) {
                return "The threshold unit is not supported for this measurement."
            }
        }
        val rule = LocalAlertRuleEntity(
            id = existing?.id ?: UUID.randomUUID().toString(),
            stationId = stationId,
            seriesId = measurementObservation.seriesId,
            parameterCode = measurement.parameterCode,
            direction = direction.name,
            thresholdCanonical = threshold.toPlainString(),
            enabled = existing?.enabled ?: true,
            revision = (existing?.revision ?: 0) + 1,
            syncStatus = "PENDING",
            modifiedAtEpochMillis = System.currentTimeMillis(),
            serverRevision = existing?.serverRevision ?: 0,
        )
        repository.saveAlertRule(rule)
        _editorRequest.value = null
        backendAlertSync.resumeSync()
        val syncResult = backendAlertSync.syncPendingAlerts()
        _alertSyncWarning.value = syncResult.warning
        _alerts.value = repository.alertRules()
        return null
    }

    fun toggleAlert(rule: LocalAlertRuleEntity) {
        viewModelScope.launch {
            repository.saveAlertRule(
                rule.copy(
                    enabled = !rule.enabled,
                    revision = rule.revision + 1,
                    syncStatus = "PENDING",
                    modifiedAtEpochMillis = System.currentTimeMillis(),
                ),
            )
            backendAlertSync.resumeSync()
            val syncResult = backendAlertSync.syncPendingAlerts()
            _alertSyncWarning.value = syncResult.warning
            _alerts.value = repository.alertRules()
        }
    }

    fun deleteAlert(rule: LocalAlertRuleEntity) {
        viewModelScope.launch {
            repository.deleteAlertRule(rule.id)
            val syncResult = backendAlertSync.syncPendingAlerts()
            _alertSyncWarning.value = syncResult.warning
            _alerts.value = repository.alertRules()
        }
    }

    fun reloadAlerts() {
        viewModelScope.launch {
            val syncResult = backendAlertSync.syncPendingAlerts()
            _alertSyncWarning.value = syncResult.warning
            _alerts.value = try {
                repository.alertRules()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                emptyList()
            }
        }
    }

    private suspend fun findStationCard(stationId: String): StationCard? {
        _detail.value?.station?.takeIf { it.snapshot.station.id == stationId }?.let { return it }
        _explore.value.stations.firstOrNull { it.snapshot.station.id == stationId }?.let { return it }
        _favorites.value.firstOrNull { it.snapshot.station.id == stationId }?.let { return it }
        return repository.station(stationId)
    }

    fun setUnitSystem(system: UnitSystem) {
        _unitSystem.value = system
        preferences.edit { putString(UNIT_SYSTEM_KEY, system.name) }
    }

    private fun readUnitSystem(): UnitSystem = runCatching {
        UnitSystem.valueOf(preferences.getString(UNIT_SYSTEM_KEY, UnitSystem.US.name) ?: UnitSystem.US.name)
    }.getOrDefault(UnitSystem.US)

    fun setNotificationPermission(granted: Boolean) {
        _notificationPermission.value = granted
    }

    fun clearLocalData() {
        viewModelScope.launch {
            repository.clearLocalData()
            backendAlertSync.clearLocalCredentials()
            _favorites.value = emptyList()
            _alerts.value = emptyList()
            _explore.update { it.copy(stations = emptyList(), isOfflineCache = false) }
            _detail.value = null
            preferences.edit { clear() }
            _unitSystem.value = UnitSystem.US
            _settingsMessage.value = "Local favorites, cached readings, alert copies, and pending changes were cleared. Synced backend data was not deleted."
        }
    }

    fun deleteBackendData() {
        viewModelScope.launch {
            _settingsMessage.value = when (backendAlertSync.deleteMyDeviceData()) {
                BackendDeletionResult.ACKNOWLEDGED -> "The backend acknowledged device-data deletion. Local favorites and cached readings remain separate."
                BackendDeletionResult.NOT_CONFIGURED -> "No backend is configured, so no remote deletion was sent or claimed."
                BackendDeletionResult.CREDENTIAL_UNAVAILABLE -> "No installation credential is available; remote deletion could not be confirmed."
                BackendDeletionResult.FAILED -> "Backend deletion was not acknowledged. Remote data may still exist."
            }
            _alerts.value = repository.alertRules()
        }
    }

    fun clearSettingsMessage() {
        _settingsMessage.value = null
    }

    fun showNearby(latitude: Double, longitude: Double) {
        _explore.update { state ->
            state.copy(
                nearbyMode = true,
                stations = state.stations.sortedBy { card ->
                    distanceMeters(latitude, longitude, card.snapshot.station.latitude, card.snapshot.station.longitude)
                },
            )
        }
    }

    fun clearNearby() {
        _explore.update { it.copy(nearbyMode = false) }
        refreshLiveStations()
    }

    private fun distanceMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val earthRadiusMeters = 6_371_000.0
        val latDelta = Math.toRadians(lat2 - lat1)
        val lonDelta = Math.toRadians(lon2 - lon1)
        val a = kotlin.math.sin(latDelta / 2) * kotlin.math.sin(latDelta / 2) +
            kotlin.math.cos(Math.toRadians(lat1)) * kotlin.math.cos(Math.toRadians(lat2)) *
            kotlin.math.sin(lonDelta / 2) * kotlin.math.sin(lonDelta / 2)
        return 2 * earthRadiusMeters * kotlin.math.atan2(kotlin.math.sqrt(a), kotlin.math.sqrt(1 - a))
    }

    private companion object {
        const val UNIT_SYSTEM_KEY = "unit-system"
    }
}
