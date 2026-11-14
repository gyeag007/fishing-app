package com.fishingapp.backend.api

import com.fishingapp.backend.storage.AlertRepository
import com.fishingapp.backend.storage.AlertRuleInput
import com.fishingapp.backend.storage.AlertRuleRecord
import com.fishingapp.backend.storage.InstallationCredentials
import com.fishingapp.domain.AlertDirection
import com.fishingapp.domain.Measurement
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.call
import io.ktor.server.application.install
import io.ktor.server.auth.Authentication
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.bearer
import io.ktor.server.auth.principal
import io.ktor.server.plugins.BadRequestException
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.route
import io.ktor.server.routing.routing
import java.math.BigDecimal
import java.time.Instant
import java.util.UUID
import java.util.concurrent.CancellationException
import kotlinx.serialization.json.Json

private data class InstallationPrincipal(val installationId: UUID)

fun Application.configureHttpApi(repository: AlertRepository) {
    install(ContentNegotiation) {
        json(Json {
            encodeDefaults = true
            ignoreUnknownKeys = true
        })
    }
    install(StatusPages) {
        exception<BadRequestException> { call, _ ->
            call.respond(HttpStatusCode.BadRequest, ApiError("Request body is invalid."))
        }
        exception<Exception> { call, cause ->
            if (cause is CancellationException) throw cause
            call.respond(HttpStatusCode.InternalServerError, ApiError("The request could not be completed."))
        }
    }
    install(Authentication) {
        bearer("installation") {
            realm = "FishingApp installation"
            authenticate { credential ->
                repository.findInstallation(InstallationCredentials.hash(credential.token))
                    ?.let { InstallationPrincipal(it.id) }
            }
        }
    }

    routing {
        get("/v1/health") {
            call.respond(HealthResponse("ok"))
        }

        post("/v1/installations") {
            val credential = InstallationCredentials.issue()
            val installation = repository.createInstallation(
                credentialHash = InstallationCredentials.hash(credential),
                createdAt = Instant.now(),
            )
            call.respond(
                HttpStatusCode.Created,
                InstallationResponse(
                    installationId = installation.id.toString(),
                    credential = credential,
                    createdAt = installation.createdAt.toString(),
                ),
            )
        }

        authenticate("installation") {
            route("/v1/alerts") {
                get {
                    val principal = call.installationPrincipal()
                    call.respond(repository.listRules(principal.installationId).map(AlertRuleRecord::toResponse))
                }

                post {
                    val principal = call.installationPrincipal()
                    val input = call.receive<AlertRuleRequest>().toInput()
                    val created = repository.createRule(principal.installationId, input, Instant.now())
                    call.respond(HttpStatusCode.Created, created.toResponse())
                }

                put("/{ruleId}") {
                    val principal = call.installationPrincipal()
                    val ruleId = call.parameters["ruleId"].asUuidOrBadRequest()
                    val input = call.receive<AlertRuleRequest>().toInput()
                    val updated = repository.updateRule(principal.installationId, ruleId, input, Instant.now())
                    if (updated == null) {
                        call.respond(HttpStatusCode.NotFound, ApiError("Alert rule not found."))
                    } else {
                        call.respond(updated.toResponse())
                    }
                }

                delete("/{ruleId}") {
                    val principal = call.installationPrincipal()
                    val ruleId = call.parameters["ruleId"].asUuidOrBadRequest()
                    if (repository.deleteRule(principal.installationId, ruleId)) {
                        call.respond(HttpStatusCode.NoContent)
                    } else {
                        call.respond(HttpStatusCode.NotFound, ApiError("Alert rule not found."))
                    }
                }
            }

            route("/v1/installations/me") {
                put("/push-token") {
                    val principal = call.installationPrincipal()
                    if (!repository.canStorePushTokens) {
                        call.respond(HttpStatusCode.ServiceUnavailable, ApiError("Push token storage is not configured."))
                        return@put
                    }
                    val token = call.receive<PushTokenRequest>().token
                    if (token.isBlank() || token.length > MAX_PUSH_TOKEN_LENGTH) {
                        call.respond(HttpStatusCode.BadRequest, ApiError("Push token is invalid."))
                    } else if (repository.updatePushToken(principal.installationId, token, Instant.now())) {
                        call.respond(HttpStatusCode.NoContent)
                    } else {
                        call.respond(HttpStatusCode.NotFound, ApiError("Installation not found."))
                    }
                }

                delete("/push-token") {
                    val principal = call.installationPrincipal()
                    if (repository.deletePushToken(principal.installationId, Instant.now())) {
                        call.respond(HttpStatusCode.NoContent)
                    } else {
                        call.respond(HttpStatusCode.NotFound, ApiError("Installation not found."))
                    }
                }

                delete {
                    val principal = call.installationPrincipal()
                    if (repository.deleteInstallation(principal.installationId)) {
                        call.respond(HttpStatusCode.NoContent)
                    } else {
                        call.respond(HttpStatusCode.NotFound, ApiError("Installation not found."))
                    }
                }
            }
        }
    }
}

private suspend fun ApplicationCall.installationPrincipal(): InstallationPrincipal =
    principal<InstallationPrincipal>() ?: throw BadRequestException("Installation principal is missing")

private fun AlertRuleRequest.toInput(): AlertRuleInput {
    if (stationId.length > 64 || !stationId.startsWith("USGS-")) {
        throw BadRequestException("Station id is invalid")
    }
    if (stateCode !in setOf("08", "56")) throw BadRequestException("State is outside the launch region")
    if (stationName.isBlank() || stationName.length > 200) throw BadRequestException("Station name is invalid")
    if (seriesId.isBlank() || seriesId.length > 128) throw BadRequestException("Series id is invalid")
    if (thresholdCanonical.length > 64) throw BadRequestException("Threshold is invalid")

    val measurement = Measurement.entries.firstOrNull { it.parameterCode == parameterCode }
        ?: throw BadRequestException("Measurement is not supported")
    val direction = runCatching { AlertDirection.valueOf(this.direction.uppercase()) }
        .getOrNull() ?: throw BadRequestException("Alert direction must be above or below")
    val threshold = thresholdCanonical.toBigDecimalOrNull()
        ?: throw BadRequestException("Threshold must be numeric")
    if (threshold.precision() > 32 || threshold.scale() !in -12..12) {
        throw BadRequestException("Threshold precision is outside supported limits")
    }

    return AlertRuleInput(
        id = id?.asUuidOrBadRequest(),
        stationId = stationId,
        stationName = stationName.trim(),
        stateCode = stateCode,
        seriesId = seriesId,
        measurement = measurement,
        direction = direction,
        thresholdCanonical = threshold,
        enabled = enabled,
    )
}

private fun AlertRuleRecord.toResponse() = AlertRuleResponse(
    id = id.toString(),
    stationId = stationId,
    stationName = stationName,
    stateCode = stateCode,
    seriesId = seriesId,
    parameterCode = measurement.parameterCode,
    direction = direction.name,
    thresholdCanonical = thresholdCanonical.stripTrailingZeros().toPlainString(),
    enabled = enabled,
    revision = revision,
    syncedAt = syncedAt.toString(),
)

private fun String?.asUuidOrBadRequest(): UUID =
    this?.let { runCatching { UUID.fromString(it) }.getOrNull() }
        ?: throw BadRequestException("Alert rule id is invalid")

private const val MAX_PUSH_TOKEN_LENGTH = 4096
