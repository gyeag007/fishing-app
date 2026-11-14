package com.fishingapp.domain

data class LaunchState(
    val code: String,
    val displayName: String,
) {
    companion object {
        val COLORADO = LaunchState("08", "Colorado")
        val WYOMING = LaunchState("56", "Wyoming")
        val ALL = listOf(COLORADO, WYOMING)

        fun fromCode(code: String): LaunchState? = ALL.find { it.code == code }
    }
}

data class Station(
    val id: String,
    val name: String,
    val state: LaunchState,
    val countyName: String?,
    val latitude: Double,
    val longitude: Double,
    val sourceUrl: String,
) {
    init {
        require(id.isNotBlank()) { "Station id must not be blank" }
        require(name.isNotBlank()) { "Station name must not be blank" }
        require(latitude in -90.0..90.0) { "Latitude is outside its valid range" }
        require(longitude in -180.0..180.0) { "Longitude is outside its valid range" }
    }
}

data class StationSnapshot(
    val station: Station,
    val observations: List<Observation>,
) {
    fun hasFreshMeasurement(now: java.time.Instant): Boolean = observations.any {
        it.value != null && classifyFreshness(it, now) == Freshness.FRESH
    }
}
