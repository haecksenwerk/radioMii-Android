package com.radiomii.data.prefs

import androidx.datastore.core.DataStoreFactory
import com.radiomii.domain.model.Station
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

// Pure JVM unit tests for FavoritesDataStore.
@OptIn(ExperimentalCoroutinesApi::class)
class FavoritesDataStoreTest {

    private lateinit var testScope: TestScope
    private lateinit var tempFile: File
    private lateinit var store: FavoritesDataStore

    private fun station(id: String, name: String = "Station $id") = Station(
        stationuuid = id,
        name = name,
        url = "https://stream.example.com/$id",
        urlResolved = "https://stream.example.com/$id",
    )

    @Before
    fun setUp() {
        testScope = TestScope(UnconfinedTestDispatcher())
        // DataStore expects a missing file for "no data yet"; an empty one counts as corrupt.
        tempFile = File.createTempFile("favorites_test_", ".json").also {
            it.delete()
            it.deleteOnExit()
        }

        val dataStore = DataStoreFactory.create(
            serializer = FavoritesSerializer,
            scope = testScope.backgroundScope,
            produceFile = { tempFile },
        )
        store = FavoritesDataStore(dataStore)
    }

    @After
    fun tearDown() {
        tempFile.delete()
    }

    @Test
    fun `addFavorite stores station and returns true`() = testScope.runTest {
        val s = station("aaa")
        assertTrue(store.addFavorite(s))
        assertEquals(listOf(s), store.favoritesFlow.first())
    }

    @Test
    fun `addFavorite with duplicate is idempotent and returns true`() = testScope.runTest {
        val s = station("bbb")
        store.addFavorite(s)
        assertTrue(store.addFavorite(s))
        assertEquals(1, store.favoritesFlow.first().size)
    }

    @Test
    fun `addFavorite preserves insertion order`() = testScope.runTest {
        val ids = listOf("z1", "a2", "m3")
        ids.forEach { store.addFavorite(station(it)) }
        assertEquals(ids, store.favoritesFlow.first().map { it.stationuuid })
    }

    @Test
    fun `removeFavorite removes station by uuid`() = testScope.runTest {
        store.addFavorite(station("c1"))
        store.addFavorite(station("c2"))
        store.removeFavorite("c1")
        val uuids = store.favoritesFlow.first().map { it.stationuuid }
        assertFalse("c1" in uuids)
        assertTrue("c2" in uuids)
    }

    @Test
    fun `removeFavorite also cleans up filterMap`() = testScope.runTest {
        store.addFavorite(station("d1"))
        store.createFilter("Rock")
        store.toggleStationFilter("d1", "Rock")
        store.removeFavorite("d1")
        assertNull(store.filterMapFlow.first()["d1"])
    }

    @Test
    fun `removeFavorite on non-existent uuid is a no-op`() = testScope.runTest {
        store.addFavorite(station("e1"))
        store.removeFavorite("non-existent")
        assertEquals(1, store.favoritesFlow.first().size)
    }

    @Test
    fun `updateFavicon replaces favicon for matching station`() = testScope.runTest {
        store.addFavorite(station("f1"))
        store.updateFavicon("f1", "https://example.com/icon.png")
        assertEquals("https://example.com/icon.png", store.favoritesFlow.first().first().favicon)
    }

    @Test
    fun `updateFavicon does not mutate other stations`() = testScope.runTest {
        store.addFavorite(station("g1"))
        store.addFavorite(station("g2"))
        store.updateFavicon("g1", "https://example.com/icon.png")
        assertEquals("", store.favoritesFlow.first().first { it.stationuuid == "g2" }.favicon)
    }

    @Test
    fun `createFilter adds a new filter and returns true`() = testScope.runTest {
        assertTrue(store.createFilter("Jazz"))
        assertTrue("Jazz" in store.filtersFlow.first())
    }

    @Test
    fun `createFilter with duplicate name returns false`() = testScope.runTest {
        store.createFilter("Pop")
        assertFalse(store.createFilter("Pop"))
        assertEquals(1, store.filtersFlow.first().count { it == "Pop" })
    }

    @Test
    fun `createFilter is case-insensitive for duplicates`() = testScope.runTest {
        store.createFilter("Rock")
        assertFalse(store.createFilter("ROCK"))
    }

    @Test
    fun `deleteFilter removes filter and cleans filterMap`() = testScope.runTest {
        store.addFavorite(station("h1"))
        store.createFilter("Metal")
        store.toggleStationFilter("h1", "Metal")
        store.deleteFilter("Metal")
        assertFalse("Metal" in store.filtersFlow.first())
        assertNull(store.filterMapFlow.first()["h1"])
    }

    @Test
    fun `reorderFavorites puts all stations in the given order`() = testScope.runTest {
        listOf("a", "b", "c").forEach { store.addFavorite(station(it)) }
        store.reorderFavorites(listOf("c", "a", "b"))
        assertEquals(listOf("c", "a", "b"), store.favoritesFlow.first().map { it.stationuuid })
    }

    @Test
    fun `reorderFavorites of a subset keeps the other stations in place`() = testScope.runTest {
        listOf("a", "x", "b", "y", "c").forEach { store.addFavorite(station(it)) }
        // A filter group with a, b and c, shown and dragged without x and y.
        store.reorderFavorites(listOf("c", "b", "a"))
        assertEquals(listOf("c", "x", "b", "y", "a"), store.favoritesFlow.first().map { it.stationuuid })
    }

    @Test
    fun `reorderFavorites keeps stored data and ignores unknown or removed stations`() = testScope.runTest {
        listOf("a", "b").forEach { store.addFavorite(station(it)) }
        store.updateStationName("a", "Renamed")
        // The UI list may be older than the store and mention a station removed meanwhile.
        store.reorderFavorites(listOf("gone", "b", "a"))
        val stations = store.favoritesFlow.first()
        assertEquals(listOf("b", "a"), stations.map { it.stationuuid })
        assertEquals("Renamed", stations.last().customName)
    }

    @Test
    fun `reorderFavorites drops duplicate stations from earlier imports`() = testScope.runTest {
        // Written before the store reads the file, as an old import could have left it.
        tempFile.outputStream().use {
            FavoritesSerializer.writeTo(FavoritesData(stations = listOf(station("a"), station("b"), station("a"))), it)
        }
        store.reorderFavorites(listOf("b", "a"))
        assertEquals(listOf("b", "a"), store.favoritesFlow.first().map { it.stationuuid })
    }

    @Test
    fun `reorderFilters persists new order`() = testScope.runTest {
        store.createFilter("A")
        store.createFilter("B")
        store.createFilter("C")
        store.reorderFilters(listOf("C", "A", "B"))
        assertEquals(listOf("C", "A", "B"), store.filtersFlow.first())
    }

    @Test
    fun `toggleStationFilter adds assignment on first call`() = testScope.runTest {
        store.addFavorite(station("i1"))
        store.createFilter("Indie")
        store.toggleStationFilter("i1", "Indie")
        assertTrue("Indie" in (store.filterMapFlow.first()["i1"] ?: emptyList()))
    }

    @Test
    fun `toggleStationFilter removes assignment on second call`() = testScope.runTest {
        store.addFavorite(station("j1"))
        store.createFilter("Soul")
        store.toggleStationFilter("j1", "Soul")
        store.toggleStationFilter("j1", "Soul")
        assertNull(store.filterMapFlow.first()["j1"])
    }

    @Test
    fun `clearAll with alsoFilters=true resets everything`() = testScope.runTest {
        store.addFavorite(station("k1"))
        store.createFilter("Blues")
        store.clearAll(alsoFilters = true)
        assertTrue(store.favoritesFlow.first().isEmpty())
        assertTrue(store.filtersFlow.first().isEmpty())
        assertTrue(store.filterMapFlow.first().isEmpty())
    }

    @Test
    fun `clearAll with alsoFilters=false keeps filters`() = testScope.runTest {
        store.addFavorite(station("l1"))
        store.createFilter("Country")
        store.clearAll(alsoFilters = false)
        assertTrue(store.favoritesFlow.first().isEmpty())
        assertTrue("Country" in store.filtersFlow.first())
    }

    @Test
    fun `replaceAll fully replaces stored data`() = testScope.runTest {
        store.addFavorite(station("m1"))
        val replacement = FavoritesData(
            stations = listOf(station("n1"), station("n2")),
            filters = listOf("Reggae"),
            filterMap = mapOf("n1" to listOf("Reggae")),
        )
        store.replaceAll(replacement)
        val snapshot = store.getSnapshot()
        assertEquals(replacement, snapshot)
    }

    @Test
    fun `mergeAll adds new stations and skips existing uuids`() = testScope.runTest {
        store.addFavorite(station("m1"))
        store.addFavorite(station("m2"))

        val result = store.mergeAll(
            FavoritesData(stations = listOf(station("m2", "Renamed"), station("m3"))),
        )

        assertEquals(1, result.added)
        assertEquals(1, result.skipped)
        val stations = store.favoritesFlow.first()
        assertEquals(listOf("m1", "m2", "m3"), stations.map { it.stationuuid })
        // The existing entry is kept as-is, not overwritten by the imported one
        assertEquals("Station m2", stations.first { it.stationuuid == "m2" }.name)
    }

    @Test
    fun `mergeAll takes over filters and assignments of added stations`() = testScope.runTest {
        store.createFilter("Rock")
        store.addFavorite(station("f1"))
        store.toggleStationFilter("f1", "Rock")

        store.mergeAll(
            FavoritesData(
                stations = listOf(station("f1"), station("f2")),
                filters = listOf("rock", "Jazz"),
                filterMap = mapOf("f1" to listOf("Jazz"), "f2" to listOf("Jazz")),
            ),
        )

        // "rock" is a case-insensitive duplicate, "Jazz" is new
        assertEquals(listOf("Rock", "Jazz"), store.filtersFlow.first())
        val filterMap = store.filterMapFlow.first()
        assertEquals(listOf("Rock"), filterMap["f1"])
        assertEquals(listOf("Jazz"), filterMap["f2"])
    }

    @Test
    fun `mergeAll assigns imported stations using the existing filter spelling`() = testScope.runTest {
        store.createFilter("Rock")

        store.mergeAll(
            FavoritesData(
                stations = listOf(station("g1")),
                filters = listOf("rock"),
                filterMap = mapOf("g1" to listOf("rock")),
            ),
        )

        assertEquals(listOf("Rock"), store.filterMapFlow.first()["g1"])
    }
}
