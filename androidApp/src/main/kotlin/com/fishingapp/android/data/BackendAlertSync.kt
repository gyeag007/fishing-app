package com.fishingapp.android.data

import com.fishingapp.android.BuildConfig
import com.google.gson.annotations.SerializedName
import android.content.SharedPreferences
import androidx.core.content.edit
import java.io.IOException
import java.net.URI
import java.util.concurrent.CancellationException
import okhttp3.OkHttpClient
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class InstallationResponseDto(
    @SerializedName("installationId") val installationId: String,
    val credential: String,
    val createdAt: String,
)

data class AlertRuleSyncRequest(
    val id: String,
    val stationId: String,
    val stationName: String,
    val stateCode: String,
    val seriesId: String,
    val parameterCode: String,
    val direction: String,
    val thresholdCanonical: String,
    val enabled: Boolean,
)

data class AlertRuleSyncResponse(
    val id: String,
    val revision: Long,
    val syncedAt: String,
)

data class PushTokenSyncRequest(val token: String)

interface BackendService {
    @POST("v1/installations")
    suspend fun createInstallation(): Response<InstallationResponseDto>

    @POST("v1/alerts")
    suspend fun createAlert(
        @Header("Authorization") authorization: String,
        @Body request: AlertRuleSyncRequest,
    ): Response<AlertRuleSyncResponse>

    @PUT("v1/alerts/{ruleId}")
    suspend fun updateAlert(
        @Header("Authorization") authorization: String,
        @Path("ruleId") ruleId: String,
        @Body request: AlertRuleSyncRequest,
    ): Response<AlertRuleSyncResponse>

    @DELETE("v1/alerts/{ruleId}")
    suspend fun deleteAlert(
        @Header("Authorization") authorization: String,
        @Path("ruleId") ruleId: String,
    ): Response<ResponseBody>

    @DELETE("v1/installations/me")
    suspend fun deleteInstallation(
        @Header("Authorization") authorization: String,
    ): Response<ResponseBody>

    @PUT("v1/installations/me/push-token")
    suspend fun updatePushToken(
        @Header("Authorization") authorization: String,
        @Body request: PushTokenSyncRequest,
    ): Response<ResponseBody>

    @DELETE("v1/installations/me/push-token")
    suspend fun deletePushToken(
        @Header("Authorization") authorization: String,
    ): Response<ResponseBody>
}

data class AlertSyncResult(
    val configured: Boolean,
    val syncedCount: Int = 0,
    val warning: String? = null,
)

enum class BackendDeletionResult {
    ACKNOWLEDGED,
    NOT_CONFIGURED,
    CREDENTIAL_UNAVAILABLE,
    FAILED,
}

class BackendAlertSync(
    private val backendUrl: String,
    private val credentialStore: InstallationCredentialStore,
    private val repository: FishingRepository,
    private val preferences: SharedPreferences,
) {
    private val configured = backendUrl.isNotBlank()
    val isConfigured: Boolean get() = configured
    private val service: BackendService? = if (configured) createService(backendUrl) else null
    private val syncMutex = Mutex()

    suspend fun syncPendingAlerts(): AlertSyncResult = syncMutex.withLock {
        syncPendingAlertsLocked()
    }

    private suspend fun syncPendingAlertsLocked(): AlertSyncResult {
        if (!configured) {
            val hasPending = repository.pendingAlertDeletions().isNotEmpty() ||
                repository.alertRules().any { it.syncStatus != "SYNCED" }
            return AlertSyncResult(
                configured = false,
                warning = if (hasPending) "Alert changes are local only; no backend URL is configured, so these rules are not active." else null,
            )
        }
        if (preferences.getBoolean(SYNC_PAUSED_KEY, false)) {
            return AlertSyncResult(true, warning = "Backend sync is paused after device-data deletion. Edit or create a rule to resume.")
        }
        return try {
            val api = requireNotNull(service)
            val pendingDeletions = repository.pendingAlertDeletions()
            val localRules = repository.alertRules()
            val pendingRules = localRules.filter { it.syncStatus != "SYNCED" }
            val storedPushToken = credentialStore.readPushToken()
            val needsPushTokenSync = storedPushToken != null && localRules.any { it.serverRevision > 0 }
            if (pendingDeletions.isEmpty() && pendingRules.isEmpty() && !needsPushTokenSync) {
                return AlertSyncResult(configured = true)
            }
            val token = installationCredential(api)
            val authorization = "Bearer $token"
            var synced = 0

            for (deletion in pendingDeletions) {
                val response = api.deleteAlert(authorization, deletion.ruleId)
                if (response.isSuccessful || response.code() == 404) {
                    response.body()?.close()
                    repository.acknowledgeAlertDeletion(deletion.ruleId)
                } else {
                    response.errorBody()?.close()
                    return AlertSyncResult(true, synced, "Alert deletion is still waiting for backend confirmation.")
                }
            }

            for (rule in pendingRules) {
                val station = repository.station(rule.stationId)?.snapshot?.station
                    ?: return AlertSyncResult(true, synced, "A station needed by an alert could not be loaded for sync.")
                val request = AlertRuleSyncRequest(
                    id = rule.id,
                    stationId = station.id,
                    stationName = station.name,
                    stateCode = station.state.code,
                    seriesId = rule.seriesId,
                    parameterCode = rule.parameterCode,
                    direction = rule.direction,
                    thresholdCanonical = rule.thresholdCanonical,
                    enabled = rule.enabled,
                )
                val response = if (rule.serverRevision == 0L) {
                    api.createAlert(authorization, request)
                } else {
                    api.updateAlert(authorization, rule.id, request)
                }
                val body = response.body()
                if (!response.isSuccessful || body == null) {
                    response.errorBody()?.close()
                    return AlertSyncResult(true, synced, "An alert is still pending backend acknowledgement.")
                }
                repository.markAlertSynced(rule.id, body.revision)
                synced += 1
            }

            val remainingRules = repository.alertRules()
            val serverHasRules = remainingRules.any { it.serverRevision > 0 }
            val pushToken = credentialStore.readPushToken()
            if (pushToken != null && serverHasRules) {
                val response = api.updatePushToken(authorization, PushTokenSyncRequest(pushToken))
                if (!response.isSuccessful) {
                    response.errorBody()?.close()
                    return AlertSyncResult(
                        configured = true,
                        syncedCount = synced,
                        warning = "Alert rules are synced, but push-token registration was not acknowledged.",
                    )
                }
                response.body()?.close()
            } else if (!serverHasRules && pendingDeletions.isNotEmpty()) {
                val response = api.deletePushToken(authorization)
                if (!response.isSuccessful) {
                    response.errorBody()?.close()
                    return AlertSyncResult(
                        configured = true,
                        syncedCount = synced,
                        warning = "Alert rules were removed, but push-token deletion was not acknowledged.",
                    )
                }
                response.body()?.close()
            }

            AlertSyncResult(configured = true, syncedCount = synced)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            AlertSyncResult(configured = true, warning = "Backend unavailable; local alert changes remain pending.")
        }
    }

    suspend fun deleteMyDeviceData(): BackendDeletionResult = syncMutex.withLock {
        deleteMyDeviceDataLocked()
    }

    private suspend fun deleteMyDeviceDataLocked(): BackendDeletionResult {
        if (!configured) return BackendDeletionResult.NOT_CONFIGURED
        val token = try {
            credentialStore.read()
        } catch (_: Exception) {
            return BackendDeletionResult.CREDENTIAL_UNAVAILABLE
        } ?: return BackendDeletionResult.CREDENTIAL_UNAVAILABLE

        return try {
            val response = requireNotNull(service).deleteInstallation("Bearer $token")
            if (response.isSuccessful) {
                response.body()?.close()
                credentialStore.clear()
                repository.markAllAlertsPending()
                preferences.edit { putBoolean(SYNC_PAUSED_KEY, true) }
                BackendDeletionResult.ACKNOWLEDGED
            } else {
                response.errorBody()?.close()
                BackendDeletionResult.FAILED
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            BackendDeletionResult.FAILED
        }
    }

    fun resumeSync() {
        preferences.edit { remove(SYNC_PAUSED_KEY) }
    }

    fun clearLocalCredentials() {
        credentialStore.clear()
    }

    suspend fun onPushTokenRefreshed(token: String): AlertSyncResult = syncMutex.withLock {
        if (preferences.getBoolean(SYNC_PAUSED_KEY, false)) {
            return@withLock AlertSyncResult(configured, warning = "Push-token sync is paused after device-data deletion.")
        }
        try {
            credentialStore.savePushToken(token)
            val rules = repository.alertRules()
            if (rules.none { it.syncStatus != "SYNCED" || it.serverRevision > 0 }) {
                return@withLock AlertSyncResult(configured)
            }
            syncPendingAlertsLocked()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            AlertSyncResult(configured, warning = "Push-token registration could not be stored or synced.")
        }
    }

    private suspend fun installationCredential(api: BackendService): String {
        credentialStore.read()?.let { return it }
        val response = api.createInstallation()
        if (!response.isSuccessful) {
            response.errorBody()?.close()
            throw IOException("Backend installation registration failed")
        }
        val credential = response.body()?.credential
            ?: throw IOException("Backend omitted the installation credential")
        credentialStore.save(credential)
        return credential
    }

    private fun createService(url: String): BackendService {
        val normalized = if (url.endsWith('/')) url else "$url/"
        val uri = URI(normalized)
        require(uri.scheme == "https" || (BuildConfig.DEBUG && uri.scheme == "http")) {
            "Backend URL must use HTTPS outside debug builds"
        }
        require(uri.userInfo == null) { "Backend URL must not contain credentials" }
        return Retrofit.Builder()
            .baseUrl(normalized)
            .client(
                OkHttpClient.Builder()
                    .connectTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
                    .readTimeout(20, java.util.concurrent.TimeUnit.SECONDS)
                    .build(),
            )
            .addConverterFactory(GsonConverterFactory.create())
            .build()
            .create(BackendService::class.java)
    }

    private companion object {
        const val SYNC_PAUSED_KEY = "backend-alert-sync-paused"
    }
}
