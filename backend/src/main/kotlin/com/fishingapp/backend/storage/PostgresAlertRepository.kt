package com.fishingapp.backend.storage

import com.fishingapp.domain.AlertDirection
import com.fishingapp.domain.AlertEvaluationState
import com.fishingapp.domain.AlertEvent
import com.fishingapp.domain.AlertRule
import com.fishingapp.domain.Measurement
import com.fishingapp.domain.Observation
import com.fishingapp.domain.ThresholdAlertEvaluator
import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import java.math.BigDecimal
import java.sql.Connection
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.sql.Timestamp
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.flywaydb.core.Flyway

class PostgresAlertRepository private constructor(
    private val dataSource: HikariDataSource,
    private val pushTokenProtector: PushTokenProtector?,
    private val evaluator: ThresholdAlertEvaluator = ThresholdAlertEvaluator(),
) : AlertRepository, AutoCloseable {
    override val canStorePushTokens: Boolean get() = pushTokenProtector != null

    override suspend fun createInstallation(credentialHash: String, createdAt: Instant): InstallationRecord =
        withContext(Dispatchers.IO) {
            dataSource.connection.use { connection ->
                connection.prepareStatement(
                    """
                    INSERT INTO installations (id, credential_hash, created_at, updated_at)
                    VALUES (?, ?, ?, ?)
                    RETURNING id, credential_hash, created_at
                    """.trimIndent(),
                ).use { statement ->
                    statement.setObject(1, UUID.randomUUID())
                    statement.setString(2, credentialHash)
                    statement.setTimestamp(3, Timestamp.from(createdAt))
                    statement.setTimestamp(4, Timestamp.from(createdAt))
                    statement.executeQuery().use { result ->
                        check(result.next()) { "Installation insert returned no row" }
                        result.toInstallation()
                    }
                }
            }
        }

    override suspend fun findInstallation(credentialHash: String): InstallationRecord? = withContext(Dispatchers.IO) {
        dataSource.connection.use { connection ->
            connection.prepareStatement(
                "SELECT id, credential_hash, created_at FROM installations WHERE credential_hash = ?",
            ).use { statement ->
                statement.setString(1, credentialHash)
                statement.executeQuery().use { result -> if (result.next()) result.toInstallation() else null }
            }
        }
    }

    override suspend fun listRules(installationId: UUID): List<AlertRuleRecord> = withContext(Dispatchers.IO) {
        dataSource.connection.use { connection ->
            connection.prepareStatement(
                """
                SELECT id, installation_id, station_id, station_name, state_code, series_id, parameter_code,
                       direction, threshold_canonical, enabled, revision, updated_at
                FROM alert_rules
                WHERE installation_id = ?
                ORDER BY updated_at DESC, id
                """.trimIndent(),
            ).use { statement ->
                statement.setObject(1, installationId)
                statement.executeQuery().use { result -> result.collectRules() }
            }
        }
    }

    override suspend fun createRule(
        installationId: UUID,
        input: AlertRuleInput,
        now: Instant,
    ): AlertRuleRecord = withContext(Dispatchers.IO) {
        dataSource.connection.use { connection ->
            connection.prepareStatement(
                """
                INSERT INTO alert_rules (
                    id, installation_id, station_id, station_name, state_code, series_id, parameter_code,
                    direction, threshold_canonical, enabled, revision, created_at, updated_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 1, ?, ?)
                ON CONFLICT (id) DO UPDATE SET
                    station_id = EXCLUDED.station_id,
                    station_name = EXCLUDED.station_name,
                    state_code = EXCLUDED.state_code,
                    series_id = EXCLUDED.series_id,
                    parameter_code = EXCLUDED.parameter_code,
                    direction = EXCLUDED.direction,
                    threshold_canonical = EXCLUDED.threshold_canonical,
                    enabled = EXCLUDED.enabled,
                    revision = alert_rules.revision + 1,
                    evaluation_rule_revision = NULL,
                    last_observation_id = NULL,
                    last_observation_at = NULL,
                    last_fresh_at = NULL,
                    is_beyond_threshold = NULL,
                    updated_at = EXCLUDED.updated_at
                WHERE alert_rules.installation_id = EXCLUDED.installation_id
                RETURNING id, installation_id, station_id, station_name, series_id, parameter_code,
                          state_code, direction, threshold_canonical, enabled, revision, updated_at
                """.trimIndent(),
            ).use { statement ->
                statement.setObject(1, input.id ?: UUID.randomUUID())
                statement.setObject(2, installationId)
                statement.setString(3, input.stationId)
                statement.setString(4, input.stationName)
                statement.setString(5, input.stateCode)
                statement.setString(6, input.seriesId)
                statement.setString(7, input.measurement.parameterCode)
                statement.setString(8, input.direction.name)
                statement.setBigDecimal(9, input.thresholdCanonical)
                statement.setBoolean(10, input.enabled)
                statement.setTimestamp(11, Timestamp.from(now))
                statement.setTimestamp(12, Timestamp.from(now))
                statement.executeQuery().use { result ->
                    check(result.next()) { "Alert rule insert returned no row" }
                    result.toRule()
                }
            }
        }
    }

    override suspend fun updateRule(
        installationId: UUID,
        ruleId: UUID,
        input: AlertRuleInput,
        now: Instant,
    ): AlertRuleRecord? = withContext(Dispatchers.IO) {
        dataSource.connection.use { connection ->
            connection.prepareStatement(
                """
                UPDATE alert_rules
                SET station_id = ?, station_name = ?, state_code = ?, series_id = ?, parameter_code = ?,
                    direction = ?, threshold_canonical = ?, enabled = ?, revision = revision + 1,
                    evaluation_rule_revision = NULL, last_observation_id = NULL,
                    last_observation_at = NULL, last_fresh_at = NULL, is_beyond_threshold = NULL,
                    updated_at = ?
                WHERE installation_id = ? AND id = ?
                RETURNING id, installation_id, station_id, station_name, state_code, series_id, parameter_code,
                          direction, threshold_canonical, enabled, revision, updated_at
                """.trimIndent(),
            ).use { statement ->
                statement.setString(1, input.stationId)
                statement.setString(2, input.stationName)
                statement.setString(3, input.stateCode)
                statement.setString(4, input.seriesId)
                statement.setString(5, input.measurement.parameterCode)
                statement.setString(6, input.direction.name)
                statement.setBigDecimal(7, input.thresholdCanonical)
                statement.setBoolean(8, input.enabled)
                statement.setTimestamp(9, Timestamp.from(now))
                statement.setObject(10, installationId)
                statement.setObject(11, ruleId)
                statement.executeQuery().use { result -> if (result.next()) result.toRule() else null }
            }
        }
    }

    override suspend fun deleteRule(installationId: UUID, ruleId: UUID): Boolean = withContext(Dispatchers.IO) {
        dataSource.connection.use { connection ->
            connection.prepareStatement("DELETE FROM alert_rules WHERE installation_id = ? AND id = ?").use { statement ->
                statement.setObject(1, installationId)
                statement.setObject(2, ruleId)
                statement.executeUpdate() == 1
            }
        }
    }

    override suspend fun updatePushToken(installationId: UUID, token: String, now: Instant): Boolean =
        withContext(Dispatchers.IO) {
            val protector = pushTokenProtector ?: return@withContext false
            val protected = protector.protect(token, installationId.toString())
            dataSource.connection.use { connection ->
                connection.prepareStatement(
                    "UPDATE installations SET push_token_ciphertext = ?, push_token_nonce = ?, updated_at = ? WHERE id = ?",
                ).use { statement ->
                    statement.setString(1, protected.ciphertext)
                    statement.setString(2, protected.nonce)
                    statement.setTimestamp(3, Timestamp.from(now))
                    statement.setObject(4, installationId)
                    statement.executeUpdate() == 1
                }
            }
        }

    override suspend fun deletePushToken(installationId: UUID, now: Instant): Boolean =
        withContext(Dispatchers.IO) {
            dataSource.connection.use { connection ->
                connection.prepareStatement(
                    "UPDATE installations SET push_token_ciphertext = NULL, push_token_nonce = NULL, updated_at = ? WHERE id = ?",
                ).use { statement ->
                    statement.setTimestamp(1, Timestamp.from(now))
                    statement.setObject(2, installationId)
                    statement.executeUpdate() == 1
                }
            }
        }

    override suspend fun deleteInstallation(installationId: UUID): Boolean = withContext(Dispatchers.IO) {
        dataSource.connection.use { connection ->
            connection.prepareStatement("DELETE FROM installations WHERE id = ?").use { statement ->
                statement.setObject(1, installationId)
                statement.executeUpdate() == 1
            }
        }
    }

    override suspend fun enabledSeriesTargets(limit: Int): List<SeriesTarget> = withContext(Dispatchers.IO) {
        dataSource.connection.use { connection ->
            connection.prepareStatement(
                "SELECT DISTINCT series_id, station_id, state_code, parameter_code FROM alert_rules WHERE enabled = TRUE ORDER BY series_id LIMIT ?",
            ).use { statement ->
                statement.setInt(1, limit.coerceIn(1, MAX_POLL_SERIES))
                statement.executeQuery().use { result ->
                    buildList {
                        while (result.next()) {
                            add(
                                SeriesTarget(
                                    seriesId = result.getString("series_id"),
                                    stationId = result.getString("station_id"),
                                    stateCode = result.getString("state_code").trim(),
                                    parameterCode = result.getString("parameter_code").trim(),
                                ),
                            )
                        }
                    }
                }
            }
        }
    }

    override suspend fun enabledPollGroups(): List<PollGroup> = withContext(Dispatchers.IO) {
        dataSource.connection.use { connection ->
            connection.prepareStatement(
                "SELECT DISTINCT state_code, parameter_code FROM alert_rules WHERE enabled = TRUE ORDER BY state_code, parameter_code",
            ).use { statement ->
                statement.executeQuery().use { result ->
                    buildList {
                        while (result.next()) {
                            add(PollGroup(result.getString("state_code").trim(), result.getString("parameter_code").trim()))
                        }
                    }
                }
            }
        }
    }

    override suspend fun evaluateObservation(observation: Observation, now: Instant): List<NotificationDelivery> =
        withContext(Dispatchers.IO) {
            dataSource.connection.use { connection ->
                connection.autoCommit = false
                try {
                    val deliveries = mutableListOf<NotificationDelivery>()
                    connection.prepareStatement(
                        """
                        SELECT r.id, r.installation_id, r.station_id, r.station_name, r.state_code, r.series_id,
                               r.parameter_code, r.direction, r.threshold_canonical, r.enabled, r.revision, r.updated_at,
                               r.evaluation_rule_revision, r.last_observation_id, r.last_observation_at,
                               r.last_fresh_at, r.is_beyond_threshold,
                               i.push_token_ciphertext, i.push_token_nonce
                        FROM alert_rules r
                        JOIN installations i ON i.id = r.installation_id
                        WHERE r.series_id = ? AND r.enabled = TRUE
                        FOR UPDATE OF r
                        """.trimIndent(),
                    ).use { statement ->
                        statement.setString(1, observation.seriesId)
                        statement.executeQuery().use { result ->
                            while (result.next()) {
                                val rule = result.toRule()
                                val state = result.toEvaluationState()
                                val evaluated = evaluator.evaluate(
                                    rule = AlertRule(
                                        id = rule.id.toString(),
                                        seriesId = rule.seriesId,
                                        measurement = rule.measurement,
                                        direction = rule.direction,
                                        thresholdCanonical = rule.thresholdCanonical,
                                        revision = rule.revision,
                                        enabled = rule.enabled,
                                    ),
                                    state = state,
                                    observation = observation,
                                    now = now,
                                )
                                if (!evaluated.accepted) continue
                                updateEvaluationState(connection, rule.id, evaluated.state)
                                val event = evaluated.event ?: continue
                                val encryptedToken = result.getString("push_token_ciphertext")
                                val tokenNonce = result.getString("push_token_nonce")
                                val pushToken = if (encryptedToken != null && tokenNonce != null) {
                                    val protector = pushTokenProtector
                                        ?: throw IllegalStateException("Push token encryption key is not configured")
                                    protector.reveal(ProtectedPushToken(encryptedToken, tokenNonce), rule.installationId.toString())
                                } else {
                                    null
                                }
                                val status = if (pushToken.isNullOrBlank()) DeliveryStatus.NO_TOKEN else DeliveryStatus.PENDING
                                if (insertEvent(connection, rule, event, status, now) && !pushToken.isNullOrBlank()) {
                                    deliveries += NotificationDelivery(
                                        event = event,
                                        installationId = rule.installationId,
                                        pushToken = pushToken,
                                        stationName = rule.stationName,
                                        stateCode = rule.stateCode,
                                    )
                                }
                            }
                        }
                    }
                    connection.commit()
                    deliveries
                } catch (exception: Exception) {
                    connection.rollback()
                    throw exception
                }
            }
        }

    override suspend fun pendingDeliveries(limit: Int): List<NotificationDelivery> = withContext(Dispatchers.IO) {
        dataSource.connection.use { connection ->
            connection.prepareStatement(
                """
                SELECT e.event_id, e.installation_id, e.rule_id, e.station_id, e.observation_id, e.measurement_code,
                       e.value_canonical, e.threshold_canonical, e.direction, e.observed_at,
                        r.station_name, r.state_code, i.push_token_ciphertext, i.push_token_nonce
                FROM alert_events e
                JOIN alert_rules r ON r.id = e.rule_id
                JOIN installations i ON i.id = e.installation_id
                WHERE e.delivery_status IN ('PENDING', 'RETRY') AND i.push_token_ciphertext IS NOT NULL
                ORDER BY e.created_at
                LIMIT ?
                """.trimIndent(),
            ).use { statement ->
                statement.setInt(1, limit.coerceIn(1, MAX_PENDING_DELIVERIES))
                statement.executeQuery().use { result ->
                    buildList {
                        while (result.next()) {
                            val measurement = Measurement.entries.firstOrNull {
                                it.parameterCode == result.getString("measurement_code").trim()
                            } ?: continue
                            val event = AlertEvent(
                                id = result.getString("event_id"),
                                ruleId = result.getObject("rule_id", UUID::class.java).toString(),
                                stationId = result.getString("station_id"),
                                observationId = result.getString("observation_id"),
                                measurement = measurement,
                                valueCanonical = result.getBigDecimal("value_canonical"),
                                thresholdCanonical = result.getBigDecimal("threshold_canonical"),
                                direction = AlertDirection.valueOf(result.getString("direction")),
                                observedAt = result.getTimestamp("observed_at").toInstant(),
                            )
                            val installationId = result.getObject("installation_id", UUID::class.java)
                            val encryptedToken = result.getString("push_token_ciphertext") ?: continue
                            val nonce = result.getString("push_token_nonce") ?: continue
                            val protector = pushTokenProtector
                                ?: throw IllegalStateException("Push token encryption key is not configured")
                            val token = protector.reveal(ProtectedPushToken(encryptedToken, nonce), installationId.toString())
                            add(
                                NotificationDelivery(
                                    event = event,
                                    installationId = installationId,
                                    pushToken = token,
                                    stationName = result.getString("station_name"),
                                    stateCode = result.getString("state_code").trim(),
                                ),
                            )
                        }
                    }
                }
            }
        }
    }

    override suspend fun markDelivery(eventId: String, status: DeliveryStatus, deliveredAt: Instant?) =
        withContext(Dispatchers.IO) {
            dataSource.connection.use { connection ->
                connection.prepareStatement(
                    "UPDATE alert_events SET delivery_status = ?, delivered_at = ? WHERE event_id = ?",
                ).use { statement ->
                    statement.setString(1, status.databaseValue)
                    statement.setTimestamp(2, deliveredAt?.let(Timestamp::from))
                    statement.setString(3, eventId)
                    statement.executeUpdate()
                }
            }
            Unit
        }

    override suspend fun removePushToken(installationId: UUID, now: Instant) = withContext(Dispatchers.IO) {
        dataSource.connection.use { connection ->
            connection.autoCommit = false
            try {
                connection.prepareStatement(
                    "UPDATE installations SET push_token_ciphertext = NULL, push_token_nonce = NULL, updated_at = ? WHERE id = ?",
                ).use { statement ->
                    statement.setTimestamp(1, Timestamp.from(now))
                    statement.setObject(2, installationId)
                    statement.executeUpdate()
                }
                connection.prepareStatement(
                    "UPDATE alert_events SET delivery_status = 'INVALID_TOKEN' WHERE installation_id = ? AND delivery_status IN ('PENDING', 'RETRY')",
                ).use { statement ->
                    statement.setObject(1, installationId)
                    statement.executeUpdate()
                }
                connection.commit()
            } catch (exception: Exception) {
                connection.rollback()
                throw exception
            }
        }
    }

    override fun close() {
        dataSource.close()
    }

    private fun updateEvaluationState(connection: Connection, ruleId: UUID, state: AlertEvaluationState) {
        connection.prepareStatement(
            """
            UPDATE alert_rules
            SET evaluation_rule_revision = ?, last_observation_id = ?, last_observation_at = ?,
                last_fresh_at = ?, is_beyond_threshold = ?
            WHERE id = ?
            """.trimIndent(),
        ).use { statement ->
            statement.setNullableLong(1, state.ruleRevision)
            statement.setString(2, state.lastObservationId)
            statement.setNullableInstant(3, state.lastObservationAt)
            statement.setNullableInstant(4, state.lastFreshAt)
            val beyondThreshold = state.isBeyondThreshold
            if (beyondThreshold == null) statement.setNull(5, java.sql.Types.BOOLEAN)
            else statement.setBoolean(5, beyondThreshold)
            statement.setObject(6, ruleId)
            statement.executeUpdate()
        }
    }

    private fun insertEvent(
        connection: Connection,
        rule: AlertRuleRecord,
        event: AlertEvent,
        status: DeliveryStatus,
        now: Instant,
    ): Boolean = connection.prepareStatement(
        """
        INSERT INTO alert_events (
            event_id, installation_id, rule_id, observation_id, measurement_code, value_canonical,
            station_id, threshold_canonical, direction, observed_at, delivery_status, created_at
        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
        ON CONFLICT (event_id) DO NOTHING
        """.trimIndent(),
    ).use { statement ->
        statement.setString(1, event.id)
        statement.setObject(2, rule.installationId)
        statement.setObject(3, rule.id)
        statement.setString(4, event.observationId)
        statement.setString(5, event.measurement.parameterCode)
        statement.setBigDecimal(6, event.valueCanonical)
        statement.setString(7, event.stationId)
        statement.setBigDecimal(8, event.thresholdCanonical)
        statement.setString(9, event.direction.name)
        statement.setTimestamp(10, Timestamp.from(event.observedAt))
        statement.setString(11, status.databaseValue)
        statement.setTimestamp(12, Timestamp.from(now))
        statement.executeUpdate() == 1
    }

    private fun ResultSet.toInstallation() = InstallationRecord(
        id = getObject("id", UUID::class.java),
        credentialHash = getString("credential_hash"),
        createdAt = getTimestamp("created_at").toInstant(),
    )

    private fun ResultSet.toRule() = AlertRuleRecord(
        id = getObject("id", UUID::class.java),
        installationId = getObject("installation_id", UUID::class.java),
        stationId = getString("station_id"),
        stationName = getString("station_name"),
        stateCode = getString("state_code").trim(),
        seriesId = getString("series_id"),
        measurement = Measurement.entries.first { it.parameterCode == getString("parameter_code").trim() },
        direction = AlertDirection.valueOf(getString("direction")),
        thresholdCanonical = getBigDecimal("threshold_canonical"),
        enabled = getBoolean("enabled"),
        revision = getLong("revision"),
        syncedAt = getTimestamp("updated_at").toInstant(),
    )

    private fun ResultSet.toEvaluationState() = AlertEvaluationState(
        ruleRevision = getLong("evaluation_rule_revision").let { if (wasNull()) null else it },
        lastObservationId = getString("last_observation_id"),
        lastObservationAt = getTimestamp("last_observation_at")?.toInstant(),
        lastFreshAt = getTimestamp("last_fresh_at")?.toInstant(),
        isBeyondThreshold = getObject("is_beyond_threshold") as? Boolean,
    )

    private fun ResultSet.collectRules(): List<AlertRuleRecord> = buildList {
        while (next()) add(toRule())
    }

    private fun PreparedStatement.setNullableInstant(index: Int, instant: Instant?) {
        if (instant == null) setNull(index, java.sql.Types.TIMESTAMP_WITH_TIMEZONE)
        else setTimestamp(index, Timestamp.from(instant))
    }

    private fun PreparedStatement.setNullableLong(index: Int, value: Long?) {
        if (value == null) setNull(index, java.sql.Types.BIGINT) else setLong(index, value)
    }

    companion object {
        fun fromEnvironment(): PostgresAlertRepository {
            val jdbcUrl = System.getenv("DATABASE_URL")
                ?: error("DATABASE_URL must be set before starting the backend")
            val username = System.getenv("DATABASE_USER")
                ?: error("DATABASE_USER must be set before starting the backend")
            val password = System.getenv("DATABASE_PASSWORD")
                ?: error("DATABASE_PASSWORD must be set before starting the backend")
            val pushTokenProtector = AesGcmPushTokenProtector.fromEnvironment()
            val dataSource = HikariDataSource(HikariConfig().apply {
                this.jdbcUrl = jdbcUrl
                this.username = username
                this.password = password
                maximumPoolSize = 8
                connectionTimeout = 10_000
                poolName = "fishingapp-db"
            })
            try {
                Flyway.configure()
                    .dataSource(dataSource)
                    .locations("classpath:db/migration")
                    .load()
                    .migrate()
            } catch (exception: Exception) {
                dataSource.close()
                throw IllegalStateException("Database migration failed", exception)
            }
            return PostgresAlertRepository(
                dataSource = dataSource,
                pushTokenProtector = pushTokenProtector,
            )
        }
    }
}

private val DeliveryStatus.databaseValue: String
    get() = when (this) {
        DeliveryStatus.PENDING -> "PENDING"
        DeliveryStatus.SENT -> "SENT"
        DeliveryStatus.NO_TOKEN -> "NO_TOKEN"
        DeliveryStatus.NO_SENDER -> "NO_SENDER"
        DeliveryStatus.INVALID_TOKEN -> "INVALID_TOKEN"
        DeliveryStatus.RETRY -> "RETRY"
        DeliveryStatus.FAILED -> "FAILED"
    }

private const val MAX_POLL_SERIES = 5_000
private const val MAX_PENDING_DELIVERIES = 500
