package com.fishingapp.domain

import java.math.BigDecimal
import java.math.RoundingMode

enum class UnitSystem {
    US,
    METRIC,
}

data class DisplayMeasurement(
    val value: BigDecimal,
    val unit: String,
)

enum class Measurement(
    val parameterCode: String,
    val canonicalUnit: String,
) {
    DISCHARGE(parameterCode = "00060", canonicalUnit = "m³/s"),
    GAGE_HEIGHT(parameterCode = "00065", canonicalUnit = "m"),
    WATER_TEMPERATURE(parameterCode = "00010", canonicalUnit = "°C"),
    ;

    fun toCanonical(value: BigDecimal, sourceUnit: String): BigDecimal = when (this) {
        DISCHARGE -> when (normalize(sourceUnit)) {
            "ft3/s", "cfs" -> value.multiply(CUBIC_FEET_TO_CUBIC_METERS)
            "m3/s" -> value
            else -> unsupportedUnit(sourceUnit)
        }

        GAGE_HEIGHT -> when (normalize(sourceUnit)) {
            "ft", "feet" -> value.multiply(FEET_TO_METERS)
            "m", "meter", "meters" -> value
            else -> unsupportedUnit(sourceUnit)
        }

        WATER_TEMPERATURE -> when (normalize(sourceUnit)) {
            "degc", "c", "celsius" -> value
            "degf", "f", "fahrenheit" -> value
                .subtract(FAHRENHEIT_OFFSET)
                .multiply(FIVE)
                .divide(NINE, CONVERSION_SCALE, RoundingMode.HALF_UP)
            else -> unsupportedUnit(sourceUnit)
        }
    }

    fun toDisplay(canonicalValue: BigDecimal, unitSystem: UnitSystem): DisplayMeasurement = when (this) {
        DISCHARGE -> if (unitSystem == UnitSystem.US) {
            DisplayMeasurement(
                value = canonicalValue.divide(CUBIC_FEET_TO_CUBIC_METERS, DISPLAY_SCALE, RoundingMode.HALF_UP),
                unit = "cfs",
            )
        } else {
            DisplayMeasurement(canonicalValue, canonicalUnit)
        }

        GAGE_HEIGHT -> if (unitSystem == UnitSystem.US) {
            DisplayMeasurement(
                value = canonicalValue.divide(FEET_TO_METERS, DISPLAY_SCALE, RoundingMode.HALF_UP),
                unit = "ft",
            )
        } else {
            DisplayMeasurement(canonicalValue, canonicalUnit)
        }

        WATER_TEMPERATURE -> if (unitSystem == UnitSystem.US) {
            DisplayMeasurement(
                value = canonicalValue.multiply(NINE)
                    .divide(FIVE, 1, RoundingMode.HALF_UP)
                    .add(FAHRENHEIT_OFFSET),
                unit = "°F",
            )
        } else {
            DisplayMeasurement(canonicalValue, canonicalUnit)
        }
    }

    fun fromDisplay(displayValue: BigDecimal, unitSystem: UnitSystem): BigDecimal = toCanonical(
        displayValue,
        when (this) {
            DISCHARGE -> if (unitSystem == UnitSystem.US) "cfs" else "m^3/s"
            GAGE_HEIGHT -> if (unitSystem == UnitSystem.US) "ft" else "m"
            WATER_TEMPERATURE -> if (unitSystem == UnitSystem.US) "degF" else "degC"
        },
    )

    private fun unsupportedUnit(unit: String): Nothing =
        throw IllegalArgumentException("Unsupported unit '$unit' for parameter $parameterCode")

    private fun normalize(unit: String): String = unit
        .trim()
        .lowercase()
        .replace("³", "3")
        .replace("^", "")
        .replace("°", "")
        .replace(" ", "")

    private companion object {
        val CUBIC_FEET_TO_CUBIC_METERS = BigDecimal("0.028316846592")
        val FEET_TO_METERS = BigDecimal("0.3048")
        val FAHRENHEIT_OFFSET = BigDecimal("32")
        val FIVE = BigDecimal("5")
        val NINE = BigDecimal("9")
        const val CONVERSION_SCALE = 12
        const val DISPLAY_SCALE = 4
    }
}
