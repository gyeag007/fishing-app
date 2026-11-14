package com.fishingapp.domain

import java.math.BigDecimal
import java.time.Duration
import java.time.Instant

enum class AlertDirection {
    ABOVE,
    BELOW,
}

data class AlertRule(
    val id: String,
    val seriesId: String,
    val measurement: Measurement,
    val direction: AlertDirection,
    val thresholdCanonical: BigDecimal,
    val revision: Long,
    val enabled: Boolean = true,
) {
    init {
        require(id.isNotBlank()) { "Alert rule id must not be blank" }
        require(seriesId.isNotBlank()) { "Alert rule series id must not be blank" }
        require(revision > 0) { "Alert rule revision must be positive" }
    }

    fun isBeyond(valueCanonical: BigDecimal): Boolean = when (direction) {
        AlertDirection.ABOVE -> valueCanonical > thresholdCanonical
        AlertDirection.BELOW -> valueCanonical < thresholdCanonical
    }
}

data class AlertEvaluationState(
    val ruleRevision: Long? = null,
    val lastObservationId: String? = null,
    val lastObservationAt: Instant? = null,
    val lastFreshAt: Instant? = null,
    val isBeyondThreshold: Boolean? = null,
) {
    companion object {
        fun empty() = AlertEvaluationState()
    }
}

data class AlertEvent(
    val id: String,
    val ruleId: String,
    val stationId: String,
    val observationId: String,
    val measurement: Measurement,
    val valueCanonical: BigDecimal,
    val thresholdCanonical: BigDecimal,
    val direction: AlertDirection,
    val observedAt: Instant,
)

data class AlertEvaluation(
    val state: AlertEvaluationState,
    val accepted: Boolean,
    val event: AlertEvent? = null,
)

class ThresholdAlertEvaluator {
    fun evaluate(
        rule: AlertRule,
        state: AlertEvaluationState,
        observation: Observation,
        now: Instant,
    ): AlertEvaluation {
        if (!rule.enabled || observation.seriesId != rule.seriesId || observation.measurement != rule.measurement) {
            return AlertEvaluation(state = state, accepted = false)
        }
        if (observation.cadence != ObservationCadence.CONTINUOUS ||
            classifyFreshness(observation, now) != Freshness.FRESH
        ) {
            return AlertEvaluation(state = state, accepted = false)
        }

        val ruleChanged = state.ruleRevision != rule.revision
        val duplicate = observation.id == state.lastObservationId
        val outOfOrder = state.lastObservationAt?.let { !observation.observedAt.isAfter(it) } ?: false
        if (!ruleChanged && (duplicate || outOfOrder)) {
            return AlertEvaluation(state = state, accepted = false)
        }

        val valueCanonical = try {
            observation.canonicalValue() ?: return AlertEvaluation(state = state, accepted = false)
        } catch (_: IllegalArgumentException) {
            return AlertEvaluation(state = state, accepted = false)
        }

        val lastFreshAt = state.lastFreshAt
        val staleGap = lastFreshAt != null && (
            isMoreThanStaleWindow(lastFreshAt, now) ||
                isMoreThanStaleWindow(lastFreshAt, observation.observedAt)
            )
        val baselineReset = ruleChanged || staleGap || state.isBeyondThreshold == null
        val isBeyond = rule.isBeyond(valueCanonical)
        val event = if (!baselineReset && state.isBeyondThreshold == false && isBeyond) {
            AlertEvent(
                id = "${rule.id}:${rule.revision}:${observation.id}",
                ruleId = rule.id,
                stationId = observation.stationId,
                observationId = observation.id,
                measurement = rule.measurement,
                valueCanonical = valueCanonical,
                thresholdCanonical = rule.thresholdCanonical,
                direction = rule.direction,
                observedAt = observation.observedAt,
            )
        } else {
            null
        }

        return AlertEvaluation(
            accepted = true,
            event = event,
            state = AlertEvaluationState(
                ruleRevision = rule.revision,
                lastObservationId = observation.id,
                lastObservationAt = observation.observedAt,
                lastFreshAt = observation.observedAt,
                isBeyondThreshold = isBeyond,
            ),
        )
    }

    private fun isMoreThanStaleWindow(start: Instant, end: Instant): Boolean =
        end.isAfter(start) && Duration.between(start, end) > STALE_AFTER

    private companion object {
        val STALE_AFTER: Duration = Duration.ofHours(2)
    }
}
