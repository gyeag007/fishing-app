package com.fishingapp.backend.api

import com.fishingapp.backend.storage.AlertRepository
import com.fishingapp.backend.storage.AlertRuleInput
import com.fishingapp.backend.storage.AlertRuleRecord
import com.fishingapp.backend.storage.DeliveryStatus
import com.fishingapp.backend.storage.InstallationCredentials
import com.fishingapp.backend.storage.InstallationRecord
import com.fishingapp.backend.storage.NotificationDelivery
import com.fishingapp.backend.storage.PollGroup
import com.fishingapp.backend.storage.SeriesTarget
import com.fishingapp.domain.AlertDirection
import com.fishingapp.domain.AlertEvent
import com.fishingapp.domain.Measurement
import com.fishingapp.domain.Observation
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.testApplication
import java.math.BigDecimal
import java.time.Instant
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class InstallationIsolationTest {
    @Test
    fun `unauthenticated alert requests are rejected`() = testApplication {
        application { configureHttpApi(FakeAlertRepository()) }

        val response = client.get("/v1/alerts")

        assertEquals(HttpStatusCode.Unauthorized, response.status)
    }

    @Test
    fun `one installation cannot read update or delete another installation alert`() = testApplication {
        val repository = FakeAlertRepository()
        val installationA = repository.createInstallation(InstallationCredentials.hash("credential-a"), NOW)
        val installationB = repository.createInstallation(InstallationCredentials.hash("credential-b"), NOW)
        application { configureHttpApi(repository) }

        val createResponse = client.post("/v1/alerts") {
            header(HttpHeaders.Authorization, "Bearer credential-a")
            contentType(ContentType.Application.Json)
            setBody(
                """{"stationId":"USGS-09147500","stationName":"Gunnison River","stateCode":"08","seriesId":"series-flow","parameterCode":"00060","direction":"ABOVE","thresholdCanonical":"2.5"}""",
            )
        }
        assertEquals(HttpStatusCode.Created, createResponse.status)
        val ruleId = Json.parseToJsonElement(createResponse.bodyAsText()).jsonObject.getValue("id").jsonPrimitive.content

        val bList = client.get("/v1/alerts") {
            header(HttpHeaders.Authorization, "Bearer credential-b")
        }
        assertEquals(HttpStatusCode.OK, bList.status)
        assertEquals("[]", bList.bodyAsText())

        val crossInstallUpdate = client.put("/v1/alerts/$ruleId") {
            header(HttpHeaders.Authorization, "Bearer credential-b")
            contentType(ContentType.Application.Json)
            setBody(
                """{"stationId":"USGS-09147500","stationName":"Changed by another device","stateCode":"08","seriesId":"series-flow","parameterCode":"00060","direction":"BELOW","thresholdCanonical":"1"}""",
            )
        }
        val crossInstallDelete = client.delete("/v1/alerts/$ruleId") {
            header(HttpHeaders.Authorization, "Bearer credential-b")
        }
        assertEquals(HttpStatusCode.NotFound, crossInstallUpdate.status)
        assertEquals(HttpStatusCode.NotFound, crossInstallDelete.status)

        val aList = client.get("/v1/alerts") {
            header(HttpHeaders.Authorization, "Bearer credential-a")
        }
        assertEquals(HttpStatusCode.OK, aList.status)
        assertTrue(aList.bodyAsText().contains(ruleId))
        assertTrue(repository.rules.values.single().installationId == installationA.id)
        assertTrue(installationB.id != installationA.id)
    }

    @Test
    fun `deleting an installation acknowledges deletion and invalidates its credential`() = testApplication {
        val repository = FakeAlertRepository()
        repository.createInstallation(InstallationCredentials.hash("credential-a"), NOW)
        application { configureHttpApi(repository) }

        val deletion = client.delete("/v1/installations/me") {
            header(HttpHeaders.Authorization, "Bearer credential-a")
        }
        val laterRequest = client.get("/v1/alerts") {
            header(HttpHeaders.Authorization, "Bearer credential-a")
        }

        assertEquals(HttpStatusCode.NoContent, deletion.status)
        assertEquals(HttpStatusCode.Unauthorized, laterRequest.status)
    }

    private class FakeAlertRepository : AlertRepository {
        val installations = linkedMapOf<UUID, InstallationRecord>()
        val rules = linkedMapOf<UUID, AlertRuleRecord>()
        override val canStorePushTokens = true

        override suspend fun createInstallation(credentialHash: String, createdAt: Instant): InstallationRecord {
            val installation = InstallationRecord(UUID.randomUUID(), credentialHash, createdAt)
            installations[installation.id] = installation
            return installation
        }

        override suspend fun findInstallation(credentialHash: String): InstallationRecord? =
            installations.values.firstOrNull { it.credentialHash == credentialHash }

        override suspend fun listRules(installationId: UUID): List<AlertRuleRecord> =
            rules.values.filter { it.installationId == installationId }

        override suspend fun createRule(
            installationId: UUID,
            input: AlertRuleInput,
            now: Instant,
        ): AlertRuleRecord = AlertRuleRecord(
            id = input.id ?: UUID.randomUUID(),
            installationId = installationId,
            stationId = input.stationId,
            stationName = input.stationName,
            stateCode = input.stateCode,
            seriesId = input.seriesId,
            measurement = input.measurement,
            direction = input.direction,
            thresholdCanonical = input.thresholdCanonical,
            enabled = input.enabled,
            revision = 1,
            syncedAt = now,
        ).also { rules[it.id] = it }

        override suspend fun updateRule(
            installationId: UUID,
            ruleId: UUID,
            input: AlertRuleInput,
            now: Instant,
        ): AlertRuleRecord? {
            val current = rules[ruleId]?.takeIf { it.installationId == installationId } ?: return null
            return current.copy(
                stationId = input.stationId,
                stationName = input.stationName,
                stateCode = input.stateCode,
                seriesId = input.seriesId,
                measurement = input.measurement,
                direction = input.direction,
                thresholdCanonical = input.thresholdCanonical,
                enabled = input.enabled,
                revision = current.revision + 1,
                syncedAt = now,
            ).also { rules[ruleId] = it }
        }

        override suspend fun deleteRule(installationId: UUID, ruleId: UUID): Boolean {
            val current = rules[ruleId] ?: return false
            if (current.installationId != installationId) return false
            rules.remove(ruleId)
            return true
        }

        override suspend fun updatePushToken(installationId: UUID, token: String, now: Instant): Boolean {
            return installations.containsKey(installationId)
        }

        override suspend fun deletePushToken(installationId: UUID, now: Instant): Boolean {
            return installations.containsKey(installationId)
        }

        override suspend fun deleteInstallation(installationId: UUID): Boolean {
            if (installations.remove(installationId) == null) return false
            rules.entries.removeAll { it.value.installationId == installationId }
            return true
        }

        override suspend fun enabledSeriesTargets(limit: Int): List<SeriesTarget> = emptyList()
        override suspend fun enabledPollGroups(): List<PollGroup> = emptyList()
        override suspend fun evaluateObservation(observation: Observation, now: Instant): List<NotificationDelivery> = emptyList()
        override suspend fun pendingDeliveries(limit: Int): List<NotificationDelivery> = emptyList()
        override suspend fun markDelivery(eventId: String, status: DeliveryStatus, deliveredAt: Instant?) = Unit
        override suspend fun removePushToken(installationId: UUID, now: Instant) = Unit
    }

    private companion object {
        val NOW: Instant = Instant.parse("2026-11-13T12:00:00Z")
    }
}
