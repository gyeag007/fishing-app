package com.fishingapp.backend.storage

import com.fishingapp.domain.AlertDirection
import com.fishingapp.domain.AlertEvent
import com.fishingapp.domain.Measurement
import com.fishingapp.domain.Observation
import java.math.BigDecimal
import java.time.Instant
import java.util.UUID

data class InstallationRecord(
    val id: UUID,
    val credentialHash: String,
    val createdAt: Instant,
)

data class AlertRuleInput(
    val id: UUID?,
    val stationId: String,
    val stationName: String,
    val stateCode: String,
    val seriesId: String,
    val measurement: Measurement,
    val direction: AlertDirection,
    val thresholdCanonical: BigDecimal,
    val enabled: Boolean,
)

data class AlertRuleRecord(
    val id: UUID,
    val installationId: UUID,
    val stationId: String,
    val stationName: String,
    val stateCode: String,
    val seriesId: String,
    val measurement: Measurement,
    val direction: AlertDirection,
    val thresholdCanonical: BigDecimal,
    val enabled: Boolean,
    val revision: Long,
    val syncedAt: Instant,
)

data class SeriesTarget(
    val seriesId: String,
    val stationId: String,
    val stateCode: String,
    val parameterCode: String,
)

data class PollGroup(val stateCode: String, val parameterCode: String)

data class NotificationDelivery(
    val event: AlertEvent,
    val installationId: UUID,
    val pushToken: String,
    val stationName: String,
    val stateCode: String,
)

enum class DeliveryStatus {
    PENDING,
    SENT,
    NO_TOKEN,
    NO_SENDER,
    INVALID_TOKEN,
    RETRY,
    FAILED,
}

interface AlertRepository {
    val canStorePushTokens: Boolean
    suspend fun createInstallation(credentialHash: String, createdAt: Instant): InstallationRecord
    suspend fun findInstallation(credentialHash: String): InstallationRecord?
    suspend fun listRules(installationId: UUID): List<AlertRuleRecord>
    suspend fun createRule(installationId: UUID, input: AlertRuleInput, now: Instant): AlertRuleRecord
    suspend fun updateRule(installationId: UUID, ruleId: UUID, input: AlertRuleInput, now: Instant): AlertRuleRecord?
    suspend fun deleteRule(installationId: UUID, ruleId: UUID): Boolean
    suspend fun updatePushToken(installationId: UUID, token: String, now: Instant): Boolean
    suspend fun deletePushToken(installationId: UUID, now: Instant): Boolean
    suspend fun deleteInstallation(installationId: UUID): Boolean
    suspend fun enabledSeriesTargets(limit: Int): List<SeriesTarget>
    suspend fun enabledPollGroups(): List<PollGroup>
    suspend fun evaluateObservation(observation: Observation, now: Instant): List<NotificationDelivery>
    suspend fun pendingDeliveries(limit: Int): List<NotificationDelivery>
    suspend fun markDelivery(eventId: String, status: DeliveryStatus, deliveredAt: Instant? = null)
    suspend fun removePushToken(installationId: UUID, now: Instant)
}

object InstallationCredentials {
    private val random = java.security.SecureRandom()

    fun issue(): String {
        val bytes = ByteArray(32)
        random.nextBytes(bytes)
        return java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    fun hash(token: String): String = java.security.MessageDigest.getInstance("SHA-256")
        .digest(token.toByteArray(Charsets.UTF_8))
        .joinToString(separator = "") { byte -> "%02x".format(byte) }
}
