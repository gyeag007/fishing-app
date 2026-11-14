package com.fishingapp.domain

import java.math.BigDecimal
import java.time.Instant
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class ObservationHistoryRepositoryTest {
    private val query = HistoryQuery(
        seriesId = "series-1",
        measurement = Measurement.DISCHARGE,
        range = HistoryRange.DAYS_7,
    )
    private val fetchedAt = Instant.parse("2026-11-13T12:00:00Z")
    private val first = observation("first", "2026-11-13T10:00:00Z")
    private val later = observation("later", "2026-11-13T12:00:00Z")

    @Test
    fun `a history page preserves real observation gaps and pagination`() = runBlocking {
        val cache = FakeHistoryCache()
        val repository = ObservationHistoryRepository(
            source = FakeHistorySource(
                HistorySourceResult.Page(
                    HistoryPage(
                        observations = listOf(later, first),
                        statisticId = "00011",
                        nextPageToken = "cursor-2",
                        retrievedAt = fetchedAt,
                    ),
                ),
            ),
            cache = cache,
        )

        val result = repository.loadPage(query)

        val available = assertIs<HistoryLoadResult.Available>(result)
        assertEquals(listOf(first, later), available.page.observations)
        assertEquals("cursor-2", available.page.nextPageToken)
        assertEquals(1, cache.savedPages.size)
    }

    @Test
    fun `an explicit empty source response is not reported as a fetch failure`() = runBlocking {
        val repository = ObservationHistoryRepository(
            source = FakeHistorySource(HistorySourceResult.NoObservations(fetchedAt)),
            cache = FakeHistoryCache(),
        )

        assertIs<HistoryLoadResult.NoObservations>(repository.loadPage(query))
    }

    @Test
    fun `an empty cursor page remains pageable rather than becoming no observations`() = runBlocking {
        val repository = ObservationHistoryRepository(
            source = FakeHistorySource(
                HistorySourceResult.Page(
                    HistoryPage(
                        observations = emptyList(),
                        statisticId = "00003",
                        nextPageToken = "cursor-next",
                        retrievedAt = fetchedAt,
                    ),
                ),
            ),
            cache = FakeHistoryCache(),
        )

        val result = assertIs<HistoryLoadResult.Available>(repository.loadPage(query.copy(range = HistoryRange.YEAR_1)))

        assertEquals("cursor-next", result.page.nextPageToken)
        assertEquals(emptyList(), result.page.observations)
    }

    @Test
    fun `missing daily source series is distinct from an empty history response`() = runBlocking {
        val repository = ObservationHistoryRepository(
            source = FakeHistorySource(HistorySourceResult.Unavailable("Daily mean series unavailable")),
            cache = FakeHistoryCache(),
        )

        val result = assertIs<HistoryLoadResult.Unavailable>(repository.loadPage(query.copy(range = HistoryRange.YEAR_1)))

        assertEquals("Daily mean series unavailable", result.reason)
    }

    @Test
    fun `short chart ranges use continuous data and long ranges use daily summaries`() {
        assertEquals(ObservationCadence.CONTINUOUS, HistoryRange.HOURS_24.cadence)
        assertEquals(ObservationCadence.CONTINUOUS, HistoryRange.DAYS_7.cadence)
        assertEquals(ObservationCadence.CONTINUOUS, HistoryRange.DAYS_30.cadence)
        assertEquals(ObservationCadence.DAILY, HistoryRange.YEAR_1.cadence)
        assertEquals(ObservationCadence.DAILY, HistoryRange.YEARS_2.cadence)
        assertEquals(ObservationCadence.DAILY, HistoryRange.MAX.cadence)
    }

    @Test
    fun `a network failure returns cached readings with an offline warning`() = runBlocking {
        val cached = CachedHistory(
            observations = listOf(first, later),
            statisticId = "00011",
            loadedAt = fetchedAt.minusSeconds(600),
            hasMore = true,
        )
        val repository = ObservationHistoryRepository(
            source = FakeHistorySource(IllegalStateException("USGS unavailable")),
            cache = FakeHistoryCache(cached),
        )

        val result = assertIs<HistoryLoadResult.Available>(repository.loadPage(query))

        assertEquals(HistoryOrigin.CACHE, result.origin)
        assertEquals(listOf(first, later), result.page.observations)
        assertEquals(false, result.page.isComplete)
        assertEquals("USGS unavailable", result.warning)
    }

    @Test
    fun `a fetch failure without cached readings remains a failure`() = runBlocking {
        val repository = ObservationHistoryRepository(
            source = FakeHistorySource(IllegalStateException("USGS unavailable")),
            cache = FakeHistoryCache(),
        )

        val result = assertIs<HistoryLoadResult.Failed>(repository.loadPage(query))

        assertEquals("USGS unavailable", result.reason)
    }

    private fun observation(id: String, time: String) = Observation(
        id = id,
        seriesId = query.seriesId,
        measurement = query.measurement,
        value = BigDecimal("1.5"),
        sourceUnit = "m^3/s",
        observedAt = Instant.parse(time),
        retrievedAt = fetchedAt,
    )

    private class FakeHistorySource(private val result: Any) : HistoryDataSource {
        override suspend fun loadPage(query: HistoryQuery, pageToken: String?): HistorySourceResult {
            if (result is Exception) throw result
            return result as HistorySourceResult
        }
    }

    private class FakeHistoryCache(
        private val cached: CachedHistory? = null,
    ) : HistoryCache {
        val savedPages = mutableListOf<HistoryPage>()

        override suspend fun get(query: HistoryQuery): CachedHistory? = cached

        override suspend fun save(query: HistoryQuery, page: HistoryPage) {
            savedPages += page
        }
    }
}
