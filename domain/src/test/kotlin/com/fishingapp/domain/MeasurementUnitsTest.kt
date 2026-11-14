package com.fishingapp.domain

import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals

class MeasurementUnitsTest {
    @Test
    fun `discharge converts from USGS cubic feet per second into canonical metric units`() {
        val canonical = Measurement.DISCHARGE.toCanonical(BigDecimal("100"), "ft^3/s")

        assertEquals(0, canonical.compareTo(BigDecimal("2.8316846592")))
    }

    @Test
    fun `changing temperature display units preserves the Celsius observation`() {
        val fahrenheit = Measurement.WATER_TEMPERATURE.toDisplay(
            canonicalValue = BigDecimal("0"),
            unitSystem = UnitSystem.US,
        )
        val celsius = Measurement.WATER_TEMPERATURE.toDisplay(
            canonicalValue = BigDecimal("0"),
            unitSystem = UnitSystem.METRIC,
        )

        assertEquals(BigDecimal("32.0"), fahrenheit.value)
        assertEquals(BigDecimal("0"), celsius.value)
        assertEquals("°F", fahrenheit.unit)
        assertEquals("°C", celsius.unit)
    }

    @Test
    fun `a threshold entered in Fahrenheit keeps its physical meaning when units change`() {
        val canonical = Measurement.WATER_TEMPERATURE.fromDisplay(BigDecimal("68"), UnitSystem.US)
        val metric = Measurement.WATER_TEMPERATURE.toDisplay(canonical, UnitSystem.METRIC)
        val us = Measurement.WATER_TEMPERATURE.toDisplay(canonical, UnitSystem.US)

        assertEquals(BigDecimal("20.000000000000"), canonical)
        assertEquals(BigDecimal("20.000000000000"), metric.value)
        assertEquals(BigDecimal("68.0"), us.value)
    }
}
