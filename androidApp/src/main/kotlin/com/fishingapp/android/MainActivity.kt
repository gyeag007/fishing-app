package com.fishingapp.android

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.fishingapp.android.ui.FishingApp

class MainActivity : ComponentActivity() {
    private var fishingViewModel: FishingViewModel? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val container = (application as FishingApplication).container
        val viewModel = ViewModelProvider(this, FishingViewModelFactory(container))[
            FishingViewModel::class.java
        ]
        fishingViewModel = viewModel

        setContent {
            FishingApp(viewModel)
        }
        handleAlertIntent(intent, viewModel)
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        fishingViewModel?.let { viewModel -> handleAlertIntent(intent, viewModel) }
    }

    private fun handleAlertIntent(intent: android.content.Intent?, viewModel: FishingViewModel) {
        val stationId = intent?.getStringExtra(EXTRA_ALERT_STATION_ID) ?: return
        viewModel.openAlertNotification(
            eventId = intent.getStringExtra(EXTRA_ALERT_EVENT_ID).orEmpty(),
            stationId = stationId,
            stationName = intent.getStringExtra(EXTRA_ALERT_STATION_NAME).orEmpty().ifBlank { stationId },
            stateCode = intent.getStringExtra(EXTRA_ALERT_STATE_CODE).orEmpty(),
            measurementName = intent.getStringExtra(EXTRA_ALERT_MEASUREMENT).orEmpty(),
            direction = intent.getStringExtra(EXTRA_ALERT_DIRECTION).orEmpty(),
            value = intent.getStringExtra(EXTRA_ALERT_VALUE).orEmpty(),
            threshold = intent.getStringExtra(EXTRA_ALERT_THRESHOLD).orEmpty(),
            unit = intent.getStringExtra(EXTRA_ALERT_UNIT).orEmpty(),
            observedAt = intent.getStringExtra(EXTRA_ALERT_OBSERVED_AT).orEmpty(),
        )
        intent.removeExtra(EXTRA_ALERT_STATION_ID)
    }

    companion object {
        const val EXTRA_ALERT_EVENT_ID = "alert-event-id"
        const val EXTRA_ALERT_STATION_ID = "alert-station-id"
        const val EXTRA_ALERT_STATION_NAME = "alert-station-name"
        const val EXTRA_ALERT_STATE_CODE = "alert-state-code"
        const val EXTRA_ALERT_MEASUREMENT = "alert-measurement"
        const val EXTRA_ALERT_DIRECTION = "alert-direction"
        const val EXTRA_ALERT_VALUE = "alert-value"
        const val EXTRA_ALERT_THRESHOLD = "alert-threshold"
        const val EXTRA_ALERT_UNIT = "alert-unit"
        const val EXTRA_ALERT_OBSERVED_AT = "alert-observed-at"
    }
}

private class FishingViewModelFactory(
    private val container: AppContainer,
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (!modelClass.isAssignableFrom(FishingViewModel::class.java)) {
            throw IllegalArgumentException("Unknown ViewModel type: ${modelClass.name}")
        }
        return FishingViewModel(
            repository = container.fishingRepository,
            historyRepository = container.historyRepository,
            preferences = container.preferences,
            backendAlertSync = container.backendAlertSync,
            pushConfigured = container.pushConfigured,
        ) as T
    }
}
