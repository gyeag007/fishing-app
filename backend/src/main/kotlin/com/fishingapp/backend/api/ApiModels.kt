package com.fishingapp.backend.api

import kotlinx.serialization.Serializable

@Serializable
data class InstallationResponse(
    val installationId: String,
    val credential: String,
    val createdAt: String,
)

@Serializable
data class AlertRuleRequest(
    val id: String? = null,
    val stationId: String,
    val stationName: String,
    val stateCode: String,
    val seriesId: String,
    val parameterCode: String,
    val direction: String,
    val thresholdCanonical: String,
    val enabled: Boolean = true,
)

@Serializable
data class AlertRuleResponse(
    val id: String,
    val stationId: String,
    val stationName: String,
    val stateCode: String,
    val seriesId: String,
    val parameterCode: String,
    val direction: String,
    val thresholdCanonical: String,
    val enabled: Boolean,
    val revision: Long,
    val syncedAt: String,
)

@Serializable
data class PushTokenRequest(val token: String)

@Serializable
data class ApiError(val message: String)

@Serializable
data class HealthResponse(val status: String)
