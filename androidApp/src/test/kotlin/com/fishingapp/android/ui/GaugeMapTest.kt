package com.fishingapp.android.ui

import com.google.gson.JsonParser
import org.junit.Assert.*
import org.junit.Test

class GaugeMapTest {
    @Test fun findsLocationsByCodeOrPartialName() {
        val grape = "GRAPE CREEK BELOW DEWEESE RESERVOIR"
        for (q in listOf("GRABDWCO", "grape creek", "De Weese", "grape reservoir", "Custer")) {
            assertTrue(q, matchesGauge(q, grape, "DWR-GRABDWCO", "Colorado", "CUSTER"))
        }
        assertFalse(matchesGauge("south platte", grape, "DWR-GRABDWCO", "Colorado", "CUSTER"))
        assertTrue(matchesGauge("south platte cheesman", "SOUTH PLATTE RIVER BELOW CHEESMAN RESERVOIR",
            "DWR-PLACHECO", "Colorado", null))
    }

    @Test fun topoTilesUseNationalMapRowThenColumnOrder() {
        val style = JsonParser.parseString(TOPO_STYLE).asJsonObject
        val source = style["sources"].asJsonObject["topo"].asJsonObject
        assertEquals("raster", source["type"].asString)
        assertEquals(256, source["tileSize"].asInt)
        assertTrue(source["tiles"].asJsonArray[0].asString.endsWith("/tile/{z}/{y}/{x}"))
        assertEquals("topo", style["layers"].asJsonArray[1].asJsonObject["source"].asString)
    }
}
