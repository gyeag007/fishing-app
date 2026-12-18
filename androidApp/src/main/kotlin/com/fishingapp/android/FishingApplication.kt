package com.fishingapp.android

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.SharedPreferences
import com.fishingapp.android.data.FishingRepository
import com.fishingapp.android.data.BackendAlertSync
import com.fishingapp.android.data.InstallationCredentialStore
import com.fishingapp.android.data.LocalDatabase
import com.fishingapp.android.data.RoomHistoryCache
import com.fishingapp.android.data.UsgsServiceFactory
import com.fishingapp.android.data.UsgsWaterDataSource
import com.fishingapp.android.data.DwrWaterDataSource
import com.fishingapp.android.data.WaterHistoryRouter
import com.fishingapp.domain.ObservationHistoryRepository
import org.maplibre.android.MapLibre
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

data class AppContainer(
    val fishingRepository: FishingRepository,
    val historyRepository: ObservationHistoryRepository,
    val preferences: SharedPreferences,
    val backendAlertSync: BackendAlertSync,
    val credentialStore: InstallationCredentialStore,
    val pushConfigured: Boolean,
)

class FishingApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        MapLibre.getInstance(this)

        val database = LocalDatabase.open(this)
        val waterDataSource = UsgsWaterDataSource(UsgsServiceFactory.create())
        val dwr = DwrWaterDataSource.create()
        val fishingRepository = FishingRepository(database, waterDataSource, dwr)
        val credentialStore = InstallationCredentialStore(this)
        val preferences = getSharedPreferences("fishing-app-settings", MODE_PRIVATE)
        val backendAlertSync = BackendAlertSync(
            backendUrl = BuildConfig.BACKEND_URL,
            credentialStore = credentialStore,
            repository = fishingRepository,
            preferences = preferences,
        )
        val firebaseApp = if (BuildConfig.BACKEND_URL.isNotBlank()) initializeFirebase() else null
        container = AppContainer(
            fishingRepository = fishingRepository,
            historyRepository = ObservationHistoryRepository(
                source = WaterHistoryRouter(waterDataSource, dwr),
                cache = RoomHistoryCache(database),
            ),
            preferences = preferences,
            backendAlertSync = backendAlertSync,
            credentialStore = credentialStore,
            pushConfigured = firebaseApp != null,
        )
        if (firebaseApp != null) {
            createNotificationChannel()
            currentFcmTokenTask().addOnSuccessListener(::onPushTokenRefreshed)
        }
    }

    fun onPushTokenRefreshed(token: String) {
        if (!::container.isInitialized) return
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            container.backendAlertSync.onPushTokenRefreshed(token)
        }
    }

    private fun initializeFirebase(): FirebaseApp? {
        if (BuildConfig.FIREBASE_APP_ID.isBlank() || BuildConfig.FIREBASE_API_KEY.isBlank() ||
            BuildConfig.FIREBASE_PROJECT_ID.isBlank() || BuildConfig.FIREBASE_SENDER_ID.isBlank()
        ) return null

        return try {
            FirebaseApp.getApps(this).firstOrNull { it.name == FirebaseApp.DEFAULT_APP_NAME }
                ?: FirebaseApp.initializeApp(
                    this,
                    FirebaseOptions.Builder()
                        .setApplicationId(BuildConfig.FIREBASE_APP_ID)
                        .setApiKey(BuildConfig.FIREBASE_API_KEY)
                        .setProjectId(BuildConfig.FIREBASE_PROJECT_ID)
                        .setGcmSenderId(BuildConfig.FIREBASE_SENDER_ID)
                        .build(),
                )
        } catch (_: Exception) {
            null
        }
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            NOTIFICATION_CHANNEL_ID,
            "River threshold alerts",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "Best-effort alerts when a fresh USGS observation crosses your threshold"
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    @Suppress("DEPRECATION")
    private fun currentFcmTokenTask() = FirebaseMessaging.getInstance().token

    companion object {
        const val NOTIFICATION_CHANNEL_ID = "fishingapp-alerts"
    }
}
