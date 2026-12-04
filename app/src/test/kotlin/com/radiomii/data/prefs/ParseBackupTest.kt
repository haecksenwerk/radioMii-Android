package com.radiomii.data.prefs

import com.radiomii.domain.model.Station
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// Unit tests for the validation of imported backup files.
class ParseBackupTest {

    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

    private fun station(id: String, url: String = "https://stream.example.com/$id") =
        Station(stationuuid = id, name = id, url = url)

    private fun encode(data: FavoritesData) = json.encodeToString(FavoritesData.serializer(), data)

    @Test
    fun `rejects files that are not a backup`() {
        listOf("{}", """{"foo": 1}""", """{"stations": 5}""", "42", "not json", "[{}]").forEach {
            assertTrue(it, runCatching { parseBackup(json, it) }.isFailure)
        }
    }

    @Test
    fun `accepts an exported empty backup`() {
        assertTrue(parseBackup(json, encode(FavoritesData())).data.stations.isEmpty())
    }

    @Test
    fun `exports carry the format version`() {
        assertTrue(""""version":$FAVORITES_FORMAT_VERSION""" in encode(FavoritesData()))
    }

    @Test
    fun `accepts a backup from before versioning`() {
        val result = parseBackup(json, """{"stations": [{"stationuuid": "a", "url": "http://x"}]}""")
        assertEquals(listOf("a"), result.data.stations.map { it.stationuuid })
    }

    @Test
    fun `rejects a backup from a newer app version`() {
        val newer = """{"version": ${FAVORITES_FORMAT_VERSION + 1}, "stations": []}"""
        assertTrue(runCatching { parseBackup(json, newer) }.exceptionOrNull() is NewerBackupVersionException)
    }

    @Test
    fun `accepts the legacy station list`() {
        val result = parseBackup(json, """[{"stationuuid": "a", "url": "http://x"}]""")
        assertEquals(listOf("a"), result.data.stations.map { it.stationuuid })
    }

    @Test
    fun `drops unusable and duplicate stations`() {
        val data = FavoritesData(
            stations = listOf(station("a"), station("a"), station(""), station("b", url = "file:///x")),
        )
        val result = parseBackup(json, encode(data))
        assertEquals(listOf("a"), result.data.stations.map { it.stationuuid })
        assertEquals(3, result.dropped)
    }

    @Test
    fun `enforces limits and cleans filters`() {
        val data = FavoritesData(
            stations = (1..501).map { station("s$it") },
            filters = listOf("Rock", "rock", " ") + (1..40).map { "f$it" },
            filterMap = mapOf("s1" to listOf("ROCK", "unknown"), "gone" to listOf("Rock")),
        )
        val result = parseBackup(json, encode(data))
        assertEquals(500, result.data.stations.size)
        assertEquals(31, result.data.filters.size)
        assertEquals(mapOf("s1" to listOf("Rock")), result.data.filterMap)
        assertEquals(1, result.dropped)
    }
}
