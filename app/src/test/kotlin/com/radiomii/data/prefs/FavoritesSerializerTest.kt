package com.radiomii.data.prefs

import androidx.datastore.core.CorruptionException
import com.radiomii.domain.model.Station
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

// Unit tests for FavoritesSerializer — roundtrip, corruption detection, and forward-compatibility.
class FavoritesSerializerTest {

    private fun station(id: String, name: String = "Station $id") = Station(
        stationuuid = id,
        name = name,
        url = "https://stream.example.com/$id",
        urlResolved = "https://stream.example.com/$id",
    )

    private suspend fun assertCorrupt(bytes: ByteArray) {
        val failure = runCatching { FavoritesSerializer.readFrom(ByteArrayInputStream(bytes)) }
        assertTrue(failure.exceptionOrNull() is CorruptionException)
    }

    @Test
    fun `roundtrip preserves stations`() = runTest {
        val data = FavoritesData(
            stations = listOf(station("a"), station("b")),
        )
        val bytes = ByteArrayOutputStream().also { FavoritesSerializer.writeTo(data, it) }.toByteArray()
        val restored = FavoritesSerializer.readFrom(ByteArrayInputStream(bytes))
        assertEquals(data.stations, restored.stations)
    }

    @Test
    fun `roundtrip preserves filters`() = runTest {
        val data = FavoritesData(
            stations = listOf(station("a")),
            filters = listOf("Rock", "Jazz"),
        )
        val bytes = ByteArrayOutputStream().also { FavoritesSerializer.writeTo(data, it) }.toByteArray()
        val restored = FavoritesSerializer.readFrom(ByteArrayInputStream(bytes))
        assertEquals(data.filters, restored.filters)
    }

    @Test
    fun `roundtrip preserves filterMap`() = runTest {
        val data = FavoritesData(
            stations = listOf(station("a")),
            filters = listOf("Rock"),
            filterMap = mapOf("a" to listOf("Rock")),
        )
        val bytes = ByteArrayOutputStream().also { FavoritesSerializer.writeTo(data, it) }.toByteArray()
        val restored = FavoritesSerializer.readFrom(ByteArrayInputStream(bytes))
        assertEquals(data.filterMap, restored.filterMap)
    }

    @Test
    fun `roundtrip with empty data`() = runTest {
        val data = FavoritesData()
        val bytes = ByteArrayOutputStream().also { FavoritesSerializer.writeTo(data, it) }.toByteArray()
        val restored = FavoritesSerializer.readFrom(ByteArrayInputStream(bytes))
        assertEquals(data, restored)
    }

    @Test
    fun `readFrom throws CorruptionException for empty input`() = runTest {
        assertCorrupt(ByteArray(0))
    }

    @Test
    fun `readFrom throws CorruptionException for corrupted JSON`() = runTest {
        assertCorrupt("{ this is not valid json !!!".toByteArray())
    }

    @Test
    fun `readFrom throws CorruptionException for non-JSON binary data`() = runTest {
        assertCorrupt(byteArrayOf(0x00, 0xFF.toByte(), 0x42, 0x13))
    }

    @Test
    fun `readFrom ignores unknown fields in JSON`() = runTest {
        val json = """
            {
                "stations": [],
                "filters": [],
                "filterMap": {},
                "futureField": "some value",
                "anotherNewField": 42
            }
        """.trimIndent().toByteArray()
        val result = FavoritesSerializer.readFrom(ByteArrayInputStream(json))
        assertEquals(FavoritesData(), result)
    }

    @Test
    fun `readFrom ignores unknown fields inside station objects`() = runTest {
        val json = """
            {
                "stations": [{
                    "stationuuid": "x1",
                    "name": "Test",
                    "url": "http://x",
                    "newStationField": true
                }],
                "filters": [],
                "filterMap": {}
            }
        """.trimIndent().toByteArray()
        val result = FavoritesSerializer.readFrom(ByteArrayInputStream(json))
        assertEquals(1, result.stations.size)
        assertEquals("x1", result.stations[0].stationuuid)
        assertEquals("Test", result.stations[0].name)
    }

    @Test
    fun `defaultValue has empty collections`() {
        val default = FavoritesSerializer.defaultValue
        assertTrue(default.stations.isEmpty())
        assertTrue(default.filters.isEmpty())
        assertTrue(default.filterMap.isEmpty())
    }
}

