package com.fishingapp.domain

import java.math.BigDecimal
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class ThresholdAlertEvaluatorTest {
    private val evaluator = ThresholdAlertEvaluator()
    private val start = Instant.parse("2026-11-13T12:00:00Z")
    private val rule = AlertRule(
        id = "rule-1",
        seriesId = "series-1",
        measurement = Measurement.DISCHARGE,
        direction = AlertDirection.ABOVE,
        thresholdCanonical = BigDecimal("2"),
        revision = 1,
    )

    @Test
    fun `saving a rule already beyond its threshold establishes a silent baseline`() {
        val result = evaluator.evaluate(
            rule,
            AlertEvaluationState.empty(),
            observation("first", "2.5", start),
            start,
        )

        assertNull(result.event)
        assertEquals(true, result.state.isBeyondThreshold)
    }

    @Test
    fun `crossing above notifies once and a fresh return to threshold rearms`() {
        val baseline = evaluator.evaluate(
            rule,
            AlertEvaluationState.empty(),
            observation("baseline", "1.9", start),
            start,
        )
        val crossing = evaluator.evaluate(
            rule,
            baseline.state,
            observation("crossing", "2.1", start.plusSeconds(900)),
            start.plusSeconds(900),
        )
        val repeat = evaluator.evaluate(
            rule,
            crossing.state,
            observation("repeat", "2.4", start.plusSeconds(1_800)),
            start.plusSeconds(1_800),
        )
        val equality = evaluator.evaluate(
            rule,
            repeat.state,
            observation("equality", "2.0", start.plusSeconds(2_700)),
            start.plusSeconds(2_700),
        )
        val recrossing = evaluator.evaluate(
            rule,
            equality.state,
            observation("recrossing", "2.01", start.plusSeconds(3_600)),
            start.plusSeconds(3_600),
        )

        assertNotNull(crossing.event)
        assertNull(repeat.event)
        assertNull(equality.event)
        assertNotNull(recrossing.event)
    }

    @Test
    fun `the first fresh observation after a stale gap becomes a new silent baseline`() {
        val baseline = evaluator.evaluate(
            rule,
            AlertEvaluationState.empty(),
            observation("baseline", "1.5", start),
            start,
        )
        val recovered = evaluator.evaluate(
            rule,
            baseline.state,
            observation("recovery", "2.5", start.plusSeconds(2 * 60 * 60 + 1)),
            start.plusSeconds(2 * 60 * 60 + 1),
        )

        assertNull(recovered.event)
        assertEquals(true, recovered.state.isBeyondThreshold)
    }

    @Test
    fun `daily summaries cannot trigger live alerts`() {
        val result = evaluator.evaluate(
            rule,
            AlertEvaluationState.empty(),
            observation("daily", "2.5", start, cadence = ObservationCadence.DAILY),
            start,
        )

        assertNull(result.event)
        assertEquals(false, result.accepted)
    }

    @Test
    fun `a duplicate observation cannot emit the same crossing again`() {
        val baseline = evaluator.evaluate(
            rule,
            AlertEvaluationState.empty(),
            observation("baseline", "1.5", start),
            start,
        )
        val crossing = evaluator.evaluate(
            rule,
            baseline.state,
            observation("crossing", "2.5", start.plusSeconds(900)),
            start.plusSeconds(900),
        )
        val duplicate = evaluator.evaluate(
            rule,
            crossing.state,
            observation("crossing", "2.5", start.plusSeconds(900)),
            start.plusSeconds(1_800),
        )

        assertNotNull(crossing.event)
        assertNull(duplicate.event)
        assertEquals(false, duplicate.accepted)
    }

    @Test
    fun `below rules use strict comparisons and equality rearms the rule`() {
        val belowRule = rule.copy(direction = AlertDirection.BELOW)
        val baseline = evaluator.evaluate(
            belowRule,
            AlertEvaluationState.empty(),
            observation("baseline-below", "2.1", start),
            start,
        )
        val crossing = evaluator.evaluate(
            belowRule,
            baseline.state,
            observation("below-crossing", "1.9", start.plusSeconds(900)),
            start.plusSeconds(900),
        )
        val equality = evaluator.evaluate(
            belowRule,
            crossing.state,
            observation("below-equality", "2.0", start.plusSeconds(1_800)),
            start.plusSeconds(1_800),
        )
        val recrossing = evaluator.evaluate(
            belowRule,
            equality.state,
            observation("below-recrossing", "1.99", start.plusSeconds(2_700)),
            start.plusSeconds(2_700),
        )

        assertNotNull(crossing.event)
        assertNull(equality.event)
        assertNotNull(recrossing.event)
    }

    @Test
    fun `out of order observations do not rewind a crossing baseline`() {
        val baseline = evaluator.evaluate(
            rule,
            AlertEvaluationState.empty(),
            observation("ordered-baseline", "1.5", start),
            start,
        )
        val crossing = evaluator.evaluate(
            rule,
            baseline.state,
            observation("ordered-crossing", "2.5", start.plusSeconds(900)),
            start.plusSeconds(900),
        )
        val old = evaluator.evaluate(
            rule,
            crossing.state,
            observation("old-reading", "1.0", start.plusSeconds(600)),
            start.plusSeconds(1_000),
        )
        val stillBeyond = evaluator.evaluate(
            rule,
            old.state,
            observation("still-beyond", "2.6", start.plusSeconds(1_200)),
            start.plusSeconds(1_200),
        )

        assertNotNull(crossing.event)
        assertEquals(false, old.accepted)
        assertNull(stillBeyond.event)
    }

    @Test
    fun `editing a rule establishes a new silent baseline`() {
        val baseline = evaluator.evaluate(
            rule,
            AlertEvaluationState.empty(),
            observation("edit-baseline", "1.5", start),
            start,
        )
        val editedRule = rule.copy(thresholdCanonical = BigDecimal("1.4"), revision = 2)
        val afterEdit = evaluator.evaluate(
            editedRule,
            baseline.state,
            observation("edited-state", "1.5", start.plusSeconds(900)),
            start.plusSeconds(900),
        )
        val repeated = evaluator.evaluate(
            editedRule,
            afterEdit.state,
            observation("edited-repeat", "1.6", start.plusSeconds(1_800)),
            start.plusSeconds(1_800),
        )
        val rearmed = evaluator.evaluate(
            editedRule,
            repeated.state,
            observation("edited-rearm", "1.2", start.plusSeconds(2_700)),
            start.plusSeconds(2_700),
        )
        val crossing = evaluator.evaluate(
            editedRule,
            rearmed.state,
            observation("edited-crossing", "1.5", start.plusSeconds(3_600)),
            start.plusSeconds(3_600),
        )

        assertNull(afterEdit.event)
        assertNull(repeated.event)
        assertNull(rearmed.event)
        assertNotNull(crossing.event)
    }

    @Test
    fun `a paused rule does not accept observations`() {
        val pausedRule = rule.copy(enabled = false)
        val result = evaluator.evaluate(
            pausedRule,
            AlertEvaluationState.empty(),
            observation("paused-observation", "2.5", start),
            start,
        )

        assertEquals(false, result.accepted)
        assertEquals(AlertEvaluationState.empty(), result.state)
        assertNull(result.event)
    }

    private fun observation(
        id: String,
        value: String,
        observedAt: Instant,
        cadence: ObservationCadence = ObservationCadence.CONTINUOUS,
    ) = Observation(
        id = id,
        seriesId = rule.seriesId,
        measurement = Measurement.DISCHARGE,
        value = BigDecimal(value),
        sourceUnit = "m^3/s",
        observedAt = observedAt,
        retrievedAt = observedAt.plusSeconds(1),
        cadence = cadence,
    )
}
