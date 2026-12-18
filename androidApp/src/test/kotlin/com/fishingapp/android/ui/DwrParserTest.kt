package com.fishingapp.android.data

import com.fishingapp.domain.Measurement
import com.fishingapp.domain.ObservationCadence
import com.google.gson.JsonParser
import java.time.Instant
import org.junit.Assert.*
import org.junit.Test

class DwrParserTest {
    private val now = Instant.parse("2026-12-18T05:45:00Z")
    private val grape = JsonParser.parseString("""{
        "abbrev":"GRABDWCO","stationName":"GRAPE CREEK BELOW DEWEESE RESERVOIR",
        "waterSource":"GRAPE CREEK","county":"CUSTER","stationStatus":"Active",
        "latitude":38.210047,"longitude":-105.448526,"parameter":"DISCHRG",
        "measDateTime":"2026-12-17T22:15:00-07:00","measValue":11.3,"units":"CFS","flagA":"U"
    }""").asJsonObject

    @Test fun grapeCreekIsDiscoverableAndUsesActualObservationTime() {
        val station = DwrParser.station(grape)!!
        assertEquals("DWR-GRABDWCO", station.id)
        assertTrue(station.sourceUrl.endsWith("/GRABDWCO"))
        val reading = DwrParser.observation(grape, now)!!
        assertEquals(Measurement.DISCHARGE, reading.measurement)
        assertEquals("DWR:GRABDWCO:DISCHRG", reading.seriesId)
        assertEquals(Instant.parse("2026-12-18T05:15:00Z"), reading.observedAt)
        assertEquals("11.3", reading.value.toString())
    }

    @Test fun rawAndDailyDatesAreHandledSeparately() {
        val raw = JsonParser.parseString("""{"abbrev":"PLADENCO","parameter":"DISCHRG","measDateTime":"2026-12-17T10:15:00","measValue":100,"measUnit":"cfs"}""").asJsonObject
        val reading = DwrParser.observation(raw, now, abbrevOverride = "PLADENCO")!!
        assertEquals(Instant.parse("2026-12-17T17:15:00Z"), reading.observedAt)
        val daily = JsonParser.parseString("""{"abbrev":"PLADENCO","parameter":"DISCHRG","measDate":"2026-12-17T00:00:00","measValue":99,"measUnit":"cfs"}""").asJsonObject
        val summary = DwrParser.observation(daily, now, true, "PLADENCO")!!
        assertEquals(ObservationCadence.DAILY, summary.cadence)
        assertEquals("DWR-DAILY", summary.statisticId)
    }

    @Test fun unsupportedAndMissingDataNeverBecomeZero() {
        val copy = grape.deepCopy()
        copy.addProperty("parameter", "STORAGE")
        assertNull(DwrParser.observation(copy, now))
        copy.addProperty("parameter", "DISCHRG")
        copy.addProperty("units", "unknown")
        assertNull(DwrParser.observation(copy, now))
        copy.addProperty("units", "cfs")
        copy.add("measValue", null)
        assertNull(DwrParser.observation(copy, now))
        copy.addProperty("stationStatus", "Inactive")
        assertNull(DwrParser.station(copy))
    }

    @Test fun paginationAndNumberedChannelsRemainDistinct() {
        val page = parseDwrPage("""{"PageNumber":1,"PageCount":2,"ResultList":[]}""")
        assertEquals(2, page.pages)
        assertEquals(Measurement.DISCHARGE, DwrParser.measurement("DISCHRG1"))
        assertEquals(Measurement.GAGE_HEIGHT, DwrParser.measurement("GAGE_HT2"))
    }
}
